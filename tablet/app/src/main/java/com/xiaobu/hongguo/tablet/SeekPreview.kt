package com.xiaobu.hongguo.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import com.hongguotv.core.VideoThumbs
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 对齐官包 FullScreenSeekPreviewView：读取 video_ref.big_thumbs 雪碧图并按网格裁切单帧。 */
internal object SeekPreviewLoader {
    private const val MAX_CACHE_BYTES = 100L * 1024 * 1024
    private val sheetCache = object : LruCache<String, Bitmap>(2) {}
    private val cellCache = object : LruCache<String, Bitmap>(32) {}
    private val lock = Any()

    fun thumbIndex(thumbs: VideoThumbs, progress: Float): Int {
        val total = thumbs.imgNum.coerceAtLeast(1)
        val maxIndex = (total - 1).coerceAtLeast(0)
        return (progress.coerceIn(0f, 1f) * maxIndex).toInt().coerceIn(0, maxIndex)
    }

    fun prefetch(context: Context, thumbs: VideoThumbs) {
        pruneCache(context)
        for (url in thumbs.imgUrls.take(12)) {
            runCatching { sheetFile(context, url) }
        }
    }

    fun pruneCache(context: Context) {
        synchronized(lock) { pruneLocked(context) }
    }

    private fun pruneLocked(context: Context, keep: File? = null) {
        val dir = File(context.cacheDir, "seek_thumbs")
        if (!dir.isDirectory) return
        val files =
            dir.listFiles()
                ?.filter { it.isFile && (it.name.endsWith(".img") || it.name.endsWith(".tmp")) }
                ?.sortedBy { it.lastModified() }
                ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= MAX_CACHE_BYTES) break
            if (file == keep) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    fun loadCell(context: Context, thumbs: VideoThumbs, index: Int): Bitmap? {
        val total = thumbs.imgNum.coerceAtLeast(1)
        val idx = index.coerceIn(0, total - 1)
        val cols = thumbs.imgXLen.coerceAtLeast(1)
        val rows = thumbs.imgYLen.coerceAtLeast(1)
        val perSheet = (cols * rows).coerceAtLeast(1)
        val sheetIndex = idx / perSheet
        val url = thumbs.imgUrls.getOrNull(sheetIndex)
            ?: thumbs.imgUrls.lastOrNull()
            ?: return null
        val cell = idx % perSheet
        val cacheKey = "${url.substringBefore('?')}:$cell"
        cellCache.get(cacheKey)?.let { return it }
        val sheet = synchronized(lock) {
            sheetCache.get(url) ?: runCatching {
                val file = sheetFile(context, url)
                decodeSheet(file)
            }.getOrNull()?.also { sheetCache.put(url, it) }
        } ?: return null
        val cellW = thumbs.imgXSize.coerceAtLeast(1)
        val cellH = thumbs.imgYSize.coerceAtLeast(1)
        val left = (cell % cols) * cellW
        val top = ((cell / cols) % rows) * cellH
        if (left < 0 || top < 0 || left + cellW > sheet.width || top + cellH > sheet.height) return null
        return runCatching {
            Bitmap.createBitmap(sheet, left, top, cellW, cellH).also { cellCache.put(cacheKey, it) }
        }.getOrNull()
    }

    private fun sheetFile(context: Context, url: String): File {
        val dir = File(context.cacheDir, "seek_thumbs").apply { mkdirs() }
        val name = url.substringBefore('?').hashCode().toUInt().toString(16)
        val target = File(dir, "$name.img")
        if (target.exists() && target.length() > 0L) return target
        synchronized(lock) {
            if (target.exists() && target.length() > 0L) return target
            val temp = File(dir, "$name.tmp")
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
                conn.inputStream.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                pruneLocked(context, keep = target)
            } finally {
                conn.disconnect()
            }
            return target
        }
    }

    private fun decodeSheet(file: File): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()?.let { return it }
        }
        return BitmapFactory.decodeFile(file.absolutePath)
    }

}
/** 本地缓存剧集拖动进度时，用 MediaMetadataRetriever 从本地 MP4 取帧生成缩略图（不走云端）。 */
internal object LocalSeekPreviewLoader {
    private val cache = object : LruCache<String, Bitmap>(24) {}
    private val lock = Any()
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverPath: String? = null

    fun frame(path: String, timeMs: Long): Bitmap? {
        val bucketMs = (timeMs.coerceAtLeast(0L) / 1000L) * 1000L
        val key = "$path:$bucketMs"
        cache.get(key)?.let { return it }
        synchronized(lock) {
            cache.get(key)?.let { return it }
            val r = try {
                if (retriever == null || retrieverPath != path) {
                    runCatching { retriever?.release() }
                    val nr = MediaMetadataRetriever()
                    nr.setDataSource(path)
                    retriever = nr
                    retrieverPath = path
                    nr
                } else retriever!!
            } catch (_: Exception) {
                return null
            }
            val raw = runCatching {
                r.getFrameAtTime(bucketMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }.getOrNull() ?: return null
            val scaled = runCatching {
                val maxSide = 240
                val scale = minOf(maxSide.toFloat() / raw.width.coerceAtLeast(1),
                    (maxSide * 0.75f) / raw.height.coerceAtLeast(1), 1f)
                if (scale >= 1f) raw
                else Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            }.getOrDefault(raw)
            cache.put(key, scaled)
            if (scaled !== raw) runCatching { raw.recycle() }
            return scaled
        }
    }
}

/** 判断缩略图中心区域是否偏亮，用于暂停播放按钮自动选择深灰/浅白背景。 */
internal fun isLightFrame(bitmap: Bitmap): Boolean {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return false
    val x0 = (w * 0.28f).toInt().coerceIn(0, w - 1)
    val x1 = (w * 0.72f).toInt().coerceAtLeast(x0 + 1).coerceAtMost(w)
    val y0 = (h * 0.28f).toInt().coerceIn(0, h - 1)
    val y1 = (h * 0.72f).toInt().coerceAtLeast(y0 + 1).coerceAtMost(h)
    val step = (minOf(x1 - x0, y1 - y0) / 24).coerceAtLeast(1)
    var sum = 0.0
    var count = 0
    var y = y0
    while (y < y1) {
        var x = x0
        while (x < x1) {
            val px = bitmap.getPixel(x, y)
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            sum += 0.299 * r + 0.587 * g + 0.114 * b
            count++
            x += step
        }
        y += step
    }
    return count > 0 && sum / count > 150.0
}

/** 暂停时读取当前进度对应视频帧，True 表示背景偏亮，应使用深灰底播放按钮。 */
@Composable
internal fun rememberPlayButtonLightBackground(player: PhonePlayer, paused: Boolean): Boolean {
    val context = LocalContext.current
    var light by remember { mutableStateOf(false) }
    val thumbs = player.currentThumbs
    val vid = player.currentVid
    val duration = player.durationMs
    LaunchedEffect(paused, vid, thumbs, duration) {
        if (!paused) return@LaunchedEffect
        if (thumbs == null || duration <= 0L) {
            light = false
            return@LaunchedEffect
        }
        val fraction = (player.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
        val index = SeekPreviewLoader.thumbIndex(thumbs, fraction)
        val bmp = withContext(Dispatchers.IO) {
            runCatching { SeekPreviewLoader.loadCell(context, thumbs, index) }.getOrNull()
        }
        light = bmp?.let { isLightFrame(it) } ?: false
    }
    return light
}
