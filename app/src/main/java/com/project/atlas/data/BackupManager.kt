package com.project.atlas.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

data class WebDavConfig(val serverUrl: String, val username: String, val password: String)
data class BackupResult(val ok: Boolean, val message: String, val httpCode: Int = 0)

object BackupManager {
    private const val SCHEMA_VERSION = 1
    private const val MAX_BACKUP_BYTES = 5 * 1024 * 1024
    private const val STORE_PREF = "atlas_store"

    private val EXCLUDED_PREF_KEYS = setOf("pending_cache_clear", "webdav_password", "webdav_username", "webdav_url")
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun buildBackupJson(ctx: Context): JSONObject {
        val store = ctx.getSharedPreferences(STORE_PREF, Context.MODE_PRIVATE)
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val settingsObj = JSONObject()
        for ((k, v) in defaultPrefs.all) {
            if (k in EXCLUDED_PREF_KEYS || v == null) continue
            when (v) {
                is Boolean, is Int, is Long, is Float, is Double, is String -> settingsObj.put(k, v)
                is Set<*> -> settingsObj.put(k, JSONArray(v.filterIsInstance<String>()))
            }
        }
        return JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("bookmarks", safeJsonArray(store.getString("bookmarks", "[]")))
            put("shortcuts", safeJsonArray(store.getString("shortcuts", "[]")))
            put("siteOverrides", SiteSettingsStore.exportJson(ctx))
            put("userscripts", UserScriptStore.exportJson(ctx))
            put("settings", settingsObj)
        }
    }

    fun applyBackupJson(ctx: Context, raw: String): BackupResult {
        if (raw.toByteArray(StandardCharsets.UTF_8).size > MAX_BACKUP_BYTES) {
            return BackupResult(false, "Backup excede o limite de 5 MB")
        }
        return try {
            val root = JSONObject(raw)
            val version = root.optInt("schemaVersion", 0)
            if (version <= 0 || version > SCHEMA_VERSION) {
                return BackupResult(false, "Versao de backup invalida: $version")
            }
            val edit = ctx.getSharedPreferences(STORE_PREF, Context.MODE_PRIVATE).edit()
            root.optJSONArray("bookmarks")?.let { edit.putString("bookmarks", it.toString()) }
            root.optJSONArray("shortcuts")?.let {
                edit.putString("shortcuts", it.toString())
                edit.putBoolean("shortcuts_seeded", true)
            }
            edit.apply()
            Store.invalidateCache()

            root.optJSONObject("siteOverrides")?.let { SiteSettingsStore.importJson(ctx, it) }
            root.optJSONArray("userscripts")?.let { UserScriptStore.importJson(ctx, it) }
            root.optJSONObject("settings")?.let { s ->
                val pe = PreferenceManager.getDefaultSharedPreferences(ctx).edit()
                val keys = s.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k in EXCLUDED_PREF_KEYS) continue
                    when (val v = s.get(k)) {
                        is Boolean -> pe.putBoolean(k, v)
                        is Int -> pe.putInt(k, v)
                        is Long -> pe.putLong(k, v)
                        is Double -> pe.putString(k, v.toString())
                        is String -> pe.putString(k, v)
                        is JSONArray -> {
                            val set = mutableSetOf<String>()
                            for (i in 0 until v.length()) v.optString(i)?.takeIf { it.isNotBlank() }?.let(set::add)
                            pe.putStringSet(k, set)
                        }
                    }
                }
                pe.apply()
            }
            BackupResult(true, "Backup restaurado com sucesso")
        } catch (e: Exception) {
            BackupResult(false, "JSON invalido: ${e.message ?: "erro"}")
        }
    }

    fun exportToUriAsync(ctx: Context, uri: Uri, onDone: (BackupResult) -> Unit) {
        val appCtx = ctx.applicationContext
        ioExecutor.execute {
            val res = try {
                val payload = buildBackupJson(appCtx).toString(2).toByteArray(StandardCharsets.UTF_8)
                appCtx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(payload) }
                    ?: throw IllegalStateException("Nao foi possivel abrir o destino")
                BackupResult(true, "Backup salvo (${payload.size} bytes)")
            } catch (e: Exception) {
                BackupResult(false, "Falha ao exportar: ${e.message ?: "erro"}")
            }
            mainHandler.post { onDone(res) }
        }
    }

    fun importFromUriAsync(ctx: Context, uri: Uri, onDone: (BackupResult) -> Unit) {
        val appCtx = ctx.applicationContext
        ioExecutor.execute {
            val res = try {
                val bytes = appCtx.contentResolver.openInputStream(uri)?.use { readCapped(it) }
                    ?: throw IllegalStateException("Nao foi possivel abrir o arquivo")
                applyBackupJson(appCtx, String(bytes, StandardCharsets.UTF_8))
            } catch (e: Exception) {
                BackupResult(false, "Falha ao importar: ${e.message ?: "erro"}")
            }
            mainHandler.post { onDone(res) }
        }
    }

    fun webDavUploadAsync(ctx: Context, config: WebDavConfig, onDone: (BackupResult) -> Unit) {
        val appCtx = ctx.applicationContext
        ioExecutor.execute {
            val body = buildBackupJson(appCtx).toString(2).toByteArray(StandardCharsets.UTF_8)
            val res = executeWebDav(config, "PUT", body).first
            mainHandler.post { onDone(res) }
        }
    }

    fun webDavDownloadAsync(ctx: Context, config: WebDavConfig, onDone: (BackupResult) -> Unit) {
        val appCtx = ctx.applicationContext
        ioExecutor.execute {
            val (status, bytes) = executeWebDav(config, "GET", null)
            val finalRes = if (!status.ok || bytes == null) status else applyBackupJson(appCtx, String(bytes, StandardCharsets.UTF_8))
            mainHandler.post { onDone(finalRes) }
        }
    }

    private fun executeWebDav(config: WebDavConfig, method: String, body: ByteArray?): Pair<BackupResult, ByteArray?> {
        val urlStr = config.serverUrl.trim()
        if (!urlStr.startsWith("https://", ignoreCase = true)) {
            return BackupResult(false, "WebDAV exige HTTPS") to null
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                useCaches = false
                val auth = "${config.username}:${config.password}".toByteArray(StandardCharsets.UTF_8)
                setRequestProperty("Authorization", "Basic " + Base64.encodeToString(auth, Base64.NO_WRAP))
                if (body != null) {
                    doOutput = true
                    setFixedLengthStreamingMode(body.size)
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (body != null) conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val ok = code in 200..299
            val data = if (ok && method == "GET") conn.inputStream.use { readCapped(it) } else null
            BackupResult(ok, if (ok) "WebDAV $method OK ($code)" else "WebDAV erro ($code)", code) to data
        } catch (e: Exception) {
            BackupResult(false, "Erro WebDAV: ${e.message ?: "rede"}") to null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readCapped(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BACKUP_BYTES) throw IllegalStateException("Arquivo maior que 5 MB")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun safeJsonArray(raw: String?): JSONArray =
        runCatching { JSONArray(raw ?: "[]") }.getOrDefault(JSONArray())
}
