package com.project.atlas.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object WallpaperManager {
    private const val FILE_NAME = "home_wallpaper.jpg"
    private const val MAX_CACHE_BYTES = 8 * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private var lastMetaKey: String? = null
    private var lastMeta: LoadedWallpaper? = null

    data class LoadedWallpaper(
        val bitmap: Bitmap,
        val isDarkBackground: Boolean,
        val scrimAlpha: Int
    )

    private fun file(ctx: Context): File = File(ctx.applicationContext.filesDir, FILE_NAME)

    fun hasWallpaper(ctx: Context): Boolean = file(ctx).exists()

    fun saveFromUri(ctx: Context, uri: Uri): Boolean = runCatching {
        val target = file(ctx)
        val tmp = File(target.parentFile, "$FILE_NAME.tmp")
        val dm = ctx.resources.displayMetrics
        val decoded = decodeSampled(ctx, uri, dm.widthPixels.coerceAtLeast(720), dm.heightPixels.coerceAtLeast(1280))
            ?: return false
        FileOutputStream(tmp).use { out ->
            decoded.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        if (target.exists()) target.delete()
        tmp.renameTo(target)
        cache.evictAll()
        true
    }.getOrDefault(false)

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
        cache.evictAll()
    }

    fun load(ctx: Context): LoadedWallpaper? {
        val f = file(ctx)
        if (!f.exists()) return null
        val key = "${f.absolutePath}_${f.lastModified()}"
        val cachedMeta = lastMeta
        if (key == lastMetaKey && cachedMeta != null && !cachedMeta.bitmap.isRecycled && cache.get(key) != null) {
            return cachedMeta
        }
        val bmp = cache.get(key) ?: run {
            val dm = ctx.resources.displayMetrics
            val decoded = decodeSampledFile(f, dm.widthPixels.coerceAtLeast(720), dm.heightPixels.coerceAtLeast(1280))
                ?: return null
            cache.put(key, decoded)
            decoded
        }
        val lum = averageLuminance(bmp)
        val isDark = lum < 0.55f
        val scrimAlpha = ((0.22f + lum * 0.42f).coerceIn(0.22f, 0.60f) * 255).roundToInt()
        return LoadedWallpaper(bmp, isDark, scrimAlpha).also {
            lastMetaKey = key
            lastMeta = it
        }
    }

    fun evict() {
        cache.evictAll()
    }

    private fun averageLuminance(bmp: Bitmap): Float {
        val scaled = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        var sum = 0.0
        val count = 24 * 24
        for (y in 0 until 24) {
            for (x in 0 until 24) {
                val c = scaled.getPixel(x, y)
                val r = Color.red(c) / 255.0
                val g = Color.green(c) / 255.0
                val b = Color.blue(c) / 255.0
                sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
            }
        }
        if (scaled !== bmp) scaled.recycle()
        return (sum / count).toFloat()
    }

    private fun decodeSampled(ctx: Context, uri: Uri, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, reqW, reqH)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun decodeSampledFile(f: File, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, reqW, reqH)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(f.absolutePath, opts)
    }

    private fun calculateInSampleSize(opts: BitmapFactory.Options, reqW: Int, reqH: Int): Int {
        val (h, w) = opts.outHeight to opts.outWidth
        var sample = 1
        if (h > reqH || w > reqW) {
            val halfH = h / 2
            val halfW = w / 2
            while (halfH / sample >= reqH && halfW / sample >= reqW) {
                sample *= 2
            }
        }
        return max(1, sample)
    }
}
