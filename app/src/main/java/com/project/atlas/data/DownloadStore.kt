package com.project.atlas.data

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

enum class DownloadStatus {
    PENDING, RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED;

    companion object {
        fun fromString(raw: String?): DownloadStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING

        fun fromManagerStatus(dmStatus: Int): DownloadStatus = when (dmStatus) {
            DownloadManager.STATUS_PENDING -> PENDING
            DownloadManager.STATUS_RUNNING -> RUNNING
            DownloadManager.STATUS_PAUSED -> PAUSED
            DownloadManager.STATUS_SUCCESSFUL -> COMPLETED
            DownloadManager.STATUS_FAILED -> FAILED
            else -> PENDING
        }
    }
}

data class DownloadRecord(
    val id: Long,
    val filename: String,
    val url: String,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long = -1L,
    val status: DownloadStatus = DownloadStatus.PENDING,
    val timestamp: Long = System.currentTimeMillis(),
    val downloadedBytes: Long = 0L,
    val localUri: String = ""
)

object DownloadStore {
    private const val PREF = "atlas_downloads"
    private const val KEY_LIST = "records"
    private const val MAX_RECORDS = 200

    private var cache: MutableList<DownloadRecord>? = null

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun dm(ctx: Context): DownloadManager? =
        ctx.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager

    @Synchronized
    private fun load(ctx: Context): MutableList<DownloadRecord> {
        cache?.let { return it }
        val out = mutableListOf<DownloadRecord>()
        val arr = runCatching { JSONArray(prefs(ctx).getString(KEY_LIST, "[]") ?: "[]") }.getOrNull()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "").trim()
                if (url.isBlank()) continue
                out.add(
                    DownloadRecord(
                        id = o.optLong("id", -1L),
                        filename = o.optString("filename", "download").ifBlank { "download" },
                        url = url,
                        mimeType = o.optString("mimeType", "application/octet-stream"),
                        sizeBytes = o.optLong("sizeBytes", -1L),
                        status = DownloadStatus.fromString(o.optString("status")),
                        timestamp = o.optLong("timestamp", 0L),
                        downloadedBytes = o.optLong("downloadedBytes", 0L),
                        localUri = o.optString("localUri", "")
                    )
                )
            }
        }
        cache = out
        return out
    }

    private fun save(ctx: Context, list: List<DownloadRecord>) {
        val arr = JSONArray()
        for (r in list) {
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("filename", r.filename)
                put("url", r.url)
                put("mimeType", r.mimeType)
                put("sizeBytes", r.sizeBytes)
                put("status", r.status.name)
                put("timestamp", r.timestamp)
                put("downloadedBytes", r.downloadedBytes)
                put("localUri", r.localUri)
            })
        }
        prefs(ctx).edit().putString(KEY_LIST, arr.toString()).apply()
    }

    @Synchronized
    fun record(ctx: Context, record: DownloadRecord) {
        val list = load(ctx)
        list.removeAll { it.id == record.id && record.id > 0L }
        list.add(0, record)
        if (list.size > MAX_RECORDS) list.subList(MAX_RECORDS, list.size).clear()
        save(ctx, list)
    }

    @Synchronized
    fun updateProgress(
        ctx: Context,
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        status: DownloadStatus,
        localUri: String? = null,
        mimeType: String? = null,
        filename: String? = null
    ) {
        val list = load(ctx)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        val cur = list[idx]
        list[idx] = cur.copy(
            filename = filename?.takeIf { it.isNotBlank() } ?: cur.filename,
            downloadedBytes = downloadedBytes,
            sizeBytes = if (totalBytes > 0L) totalBytes else cur.sizeBytes,
            status = status,
            localUri = localUri ?: cur.localUri,
            mimeType = mimeType ?: cur.mimeType
        )
        save(ctx, list)
    }

    @Synchronized
    fun list(ctx: Context): List<DownloadRecord> {
        val list = load(ctx)
        val manager = dm(ctx)
        if (manager != null) {
            var changed = false
            for (i in list.indices) {
                val r = list[i]
                // Downloads feitos pelo AtlasDownloader já têm progresso próprio e timestamp como ID
                if (r.id <= 0L || r.id >= 1_000_000_000_000L) continue
                if (r.status == DownloadStatus.COMPLETED || r.status == DownloadStatus.CANCELLED || r.status == DownloadStatus.FAILED) continue
                runCatching {
                    val q = DownloadManager.Query().setFilterById(r.id)
                    manager.query(q)?.use { c ->
                        if (c.moveToFirst()) {
                            val stIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                            val szIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                            val dlIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                            val st = if (stIdx >= 0) DownloadStatus.fromManagerStatus(c.getInt(stIdx)) else r.status
                            val sz = if (szIdx >= 0) c.getLong(szIdx) else r.sizeBytes
                            val dl = if (dlIdx >= 0) c.getLong(dlIdx) else r.downloadedBytes
                            if (st != r.status || sz != r.sizeBytes || dl != r.downloadedBytes) {
                                list[i] = r.copy(status = st, sizeBytes = sz, downloadedBytes = dl)
                                changed = true
                            }
                        }
                    }
                }
            }
            if (changed) save(ctx, list)
        }
        return list.toList()
    }

    fun resolveUri(ctx: Context, record: DownloadRecord): Uri? {
        if (record.localUri.isNotBlank()) {
            return runCatching { Uri.parse(record.localUri) }.getOrNull()
        }
        if (record.id > 0L && record.id < 1_000_000_000_000L) {
            return runCatching { dm(ctx)?.getUriForDownloadedFile(record.id) }.getOrNull()
        }
        return null
    }

    fun open(ctx: Context, record: DownloadRecord): Boolean {
        val uri = resolveUri(ctx, record) ?: return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, record.mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun delete(ctx: Context, record: DownloadRecord) {
        delete(ctx, record, deleteFile = true)
    }

    @Synchronized
    fun delete(ctx: Context, record: DownloadRecord, deleteFile: Boolean) {
        if (deleteFile) {
            if (record.localUri.startsWith("content://")) {
                runCatching { ctx.contentResolver.delete(Uri.parse(record.localUri), null, null) }
            } else if (record.id > 0L && record.id < 1_000_000_000_000L) {
                runCatching { dm(ctx)?.remove(record.id) }
            }
        }
        val list = load(ctx)
        if (list.removeAll { it.id == record.id && it.timestamp == record.timestamp }) {
            save(ctx, list)
        }
    }

    @Synchronized
    fun clearAll(ctx: Context) {
        cache = mutableListOf()
        save(ctx, emptyList())
    }

    fun invalidateCache() {
        cache = null
    }
}
