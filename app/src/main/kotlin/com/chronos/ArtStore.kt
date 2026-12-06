package com.chronos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import java.io.File

/** Stores cover art and wallpapers inside the app and hands out downsampled bitmaps. Works fully offline. */
class ArtStore(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "art").apply { mkdirs() }
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 10).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** Copies a picked image into the app, shrunk to [maxPx], and returns its file name (or null if it could not be read). */
    fun import(uri: Uri, baseName: String, maxPx: Int = 1600): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, maxPx) }
        val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        val file = File(dir, "$baseName-${System.currentTimeMillis()}.jpg")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        bmp.recycle()
        file.name
    }.getOrNull()

    fun delete(fileName: String?) {
        if (fileName == null) return
        File(dir, fileName).delete()
    }

    /** A stored image decoded so its longest side is about [maxPx]. */
    fun load(fileName: String, maxPx: Int): Bitmap? {
        val key = "f:$fileName@$maxPx"
        cache.get(key)?.let { return it }
        val f = File(dir, fileName)
        if (!f.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, bounds)
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight, maxPx) }
            BitmapFactory.decodeFile(f.path, opts)
        }.getOrNull()?.also { cache.put(key, it) }
    }

    /** The launcher icon of an installed app. */
    fun icon(packageName: String, px: Int): Bitmap? {
        val key = "i:$packageName@$px"
        cache.get(key)?.let { return it }
        return runCatching {
            val d = ctx.packageManager.getApplicationIcon(packageName)
            val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, px, px)
            d.draw(Canvas(bmp))
            bmp
        }.getOrNull()?.also { cache.put(key, it) }
    }

    private fun sampleFor(w: Int, h: Int, maxPx: Int): Int {
        var s = 1
        while (maxOf(w, h) / (s * 2) >= maxPx) s *= 2
        return s
    }

    // ---- downloaded images -----------------------------------------------------------------------

    /** Stores an already-encoded image (JPEG or PNG) after checking that it really is one. */
    fun saveBytes(baseName: String, bytes: ByteArray): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val file = File(dir, "$baseName-${System.currentTimeMillis()}.jpg")
        return runCatching { file.writeBytes(bytes); file.name }.getOrNull()
    }

    // ---- artwork color ---------------------------------------------------------------------------

    private val colors = HashMap<String, Int>()

    /** A representative, lively color of the artwork (or of the app icon), used to tint backgrounds. Cached. */
    fun dominantColor(fileName: String?, packageName: String?): Int? {
        val key = fileName ?: packageName ?: return null
        colors[key]?.let { return it }
        val bmp = (fileName?.let { load(it, 96) } ?: packageName?.let { icon(it, 96) }) ?: return null
        val small = Bitmap.createScaledBitmap(bmp, 24, 24, true)
        var r = 0.0; var g = 0.0; var b = 0.0; var w = 0.0
        val hsv = FloatArray(3)
        for (y in 0 until 24) for (x in 0 until 24) {
            val px = small.getPixel(x, y)
            if (Color.alpha(px) < 40) continue
            Color.colorToHSV(px, hsv)
            val weight = 0.05 + hsv[1] * hsv[2]              // lively pixels count more than grey ones
            r += Color.red(px) * weight; g += Color.green(px) * weight; b += Color.blue(px) * weight; w += weight
        }
        if (small !== bmp) small.recycle()
        if (w <= 0) return null
        val c = Color.rgb((r / w).toInt(), (g / w).toInt(), (b / w).toInt())
        colors[key] = c
        return c
    }

    private val palettes = HashMap<String, List<Long>>()

    /**
     * The main colors of the artwork (or app icon) as ARGB longs, most prominent first. Lively colors outrank grey ones, and near-duplicates
     * are merged, so the palette generator can choose a good accent from them. Cached.
     */
    fun paletteColors(fileName: String?, packageName: String?, n: Int = 6): List<Long> {
        val key = fileName ?: packageName ?: return emptyList()
        palettes[key]?.let { return it }
        val bmp = (fileName?.let { load(it, 96) } ?: packageName?.let { icon(it, 96) }) ?: return emptyList()
        val small = Bitmap.createScaledBitmap(bmp, 40, 40, true)
        val buckets = HashMap<Int, DoubleArray>()          // 4 bits per channel -> [weight, r, g, b]
        val hsv = FloatArray(3)
        for (y in 0 until 40) for (x in 0 until 40) {
            val px = small.getPixel(x, y)
            if (Color.alpha(px) < 40) continue
            Color.colorToHSV(px, hsv)
            val w = 0.15 + hsv[1] * (0.3 + hsv[2])
            val k = ((Color.red(px) shr 4) shl 8) or ((Color.green(px) shr 4) shl 4) or (Color.blue(px) shr 4)
            val a = buckets.getOrPut(k) { DoubleArray(4) }
            a[0] += w; a[1] += Color.red(px) * w; a[2] += Color.green(px) * w; a[3] += Color.blue(px) * w
        }
        if (small !== bmp) small.recycle()
        val out = ArrayList<Long>()
        val hues = ArrayList<Float>()
        for (a in buckets.values.sortedByDescending { it[0] }) {
            val col = Color.rgb((a[1] / a[0]).toInt(), (a[2] / a[0]).toInt(), (a[3] / a[0]).toInt())
            Color.colorToHSV(col, hsv)
            if (hsv[1] > 0.15f && hues.any { h -> minOf(Math.abs(h - hsv[0]), 360f - Math.abs(h - hsv[0])) < 25f }) continue
            hues += hsv[0]
            out += col.toLong() and 0xFFFFFFFFL
            if (out.size >= n) break
        }
        palettes[key] = out
        return out
    }

    // ---- video and audio -------------------------------------------------------------------------

    private val mediaDir = File(ctx.filesDir, "media").apply { mkdirs() }
    fun mediaFile(name: String): File = File(mediaDir, name)
    fun deleteMedia(name: String?) { if (name != null) File(mediaDir, name).delete() }

    /** Copies a picked file into the app. Returns null when it is larger than [maxBytes] or cannot be read. */
    fun importMedia(uri: Uri, baseName: String, extension: String, maxBytes: Long): String? = runCatching {
        val out = File(mediaDir, "$baseName-${System.currentTimeMillis()}.$extension")
        var total = 0L
        ctx.contentResolver.openInputStream(uri)!!.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    total += n
                    if (total > maxBytes) { out.delete(); return null }
                    o.write(buf, 0, n)
                }
            }
        }
        out.name
    }.getOrNull()

    /** A still frame from a video, shown instead of the video on weaker tiers or when playback is paused. */
    fun makePoster(videoName: String): String? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(File(mediaDir, videoName).path)
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: r.getFrameAtTime(0) ?: return null
            val file = File(dir, "poster-${System.currentTimeMillis()}.jpg")
            file.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            file.name
        } catch (e: Exception) { null } finally { runCatching { r.release() } }
    }
}
