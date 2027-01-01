package com.xiaobu.hongguo.tv

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.hongguotv.core.Rendition
import com.hongguotv.core.RemoteVideo
import java.io.Closeable
import java.io.IOException

/** TV 端直连红果播放：解析官方视频模型并用 RemoteVideo/VideoDataSource 本地解密播放。 */
object TvPlayback {
    class OpenedStream(
        val video: RemoteVideo,
        val rendition: Rendition?,
        val vid: String,
        val qualityKey: String,
    ) : Closeable {
        override fun close() = runCatching { video.close() }.let { }
    }

    @Volatile private var current: OpenedStream? = null

    private val preloaded = object : LinkedHashMap<String, OpenedStream>(4, 0.75f, true) {}
    private val preloading = mutableSetOf<String>()

    /** 预加载某一集的可播流（含首段缓冲），切换时直接命中，避免切集/切部时等待网络。 */
    fun preload(vid: String, quality: String = "auto") {
        require(vid.matches(Regex("[0-9]{1,30}"))) { "剧集编号无效" }
        val key = "$vid#${qualityKey(quality)}"
        synchronized(preloaded) {
            if (preloaded.containsKey(key)) return
            if (current?.vid == vid && current?.qualityKey == qualityKey(quality)) return
            if (!preloading.add(key)) return
        }
        try {
            val stream = open(vid, quality)
            runCatching { stream.video.warm(1024 * 1024) }
            synchronized(preloaded) {
                preloading.remove(key)
                val cur = current
                if (cur?.vid == stream.vid && cur?.qualityKey == stream.qualityKey) {
                    stream.close()
                    return
                }
                preloaded[key] = stream
                while (preloaded.size > 4) {
                    val firstKey = preloaded.keys.first()
                    preloaded.remove(firstKey)?.close()
                }
            }
        } catch (e: Exception) {
            synchronized(preloaded) { preloading.remove(key) }
            throw e
        }
    }

    private fun maxQualityOf(quality: String): Int = when (quality.trim().uppercase()) {
        "480P", "480" -> 480
        "720P", "720" -> 720
        "1080P", "1080" -> 1080
        "540P", "540" -> 540
        "360P", "360" -> 360
        else -> 1080
    }

    fun open(vid: String, quality: String = "auto"): OpenedStream {
        require(vid.matches(Regex("[0-9]{1,30}"))) { "剧集编号无效" }
        val cacheKey = "$vid#${qualityKey(quality)}"
        synchronized(preloaded) {
            preloaded.remove(cacheKey)?.let { return it }
        }
        val repo = TvCore.repository
        val maxQuality = maxQualityOf(quality)
        val acceptable: (Rendition) -> Boolean = { it.quality <= maxQuality && CodecCapabilities.supports(it) }

        fun tryCandidates(ladder: com.hongguotv.core.StreamLadder): OpenedStream? {
            var lastError: Exception? = null
            val candidates = ladder.playbackOrder(maxQuality) { CodecCapabilities.supports(it) }
            for (rendition in candidates) {
                val video = RemoteVideo(repo.http, rendition.toStreamInfo())
                try {
                    video.prepare(256 * 1024)
                    val track = video.trackInfo()
                    if (track == null || CodecCapabilities.supports(track)) {
                        return OpenedStream(video, rendition, vid, qualityKey(quality))
                    }
                    video.close()
                } catch (error: Exception) {
                    video.close()
                    lastError = error
                }
            }
            if (lastError != null) throw lastError
            return null
        }

        val ladder = repo.streamLadderWithCompatibility(
            vid,
            acceptable = acceptable,
            preferredQuality = 1080.takeIf { maxQuality == 1080 && quality != "auto" },
        )
        tryCandidates(ladder)?.let { return it }
        val fallback = repo.decoderFallbackLadder(vid, acceptable)
        if (fallback != null) tryCandidates(fallback)?.let { return it }
        throw IOException("本集没有符合当前清晰度的可播放片源，可尝试其他集数或清晰度")
    }

    fun qualityKey(quality: String): String {
        val q = quality.trim().uppercase()
        return when (q) {
            "480P", "480" -> "480P"
            "720P", "720" -> "720P"
            "1080P", "1080" -> "1080P"
            "540P", "540" -> "540P"
            "360P", "360" -> "360P"
            else -> "AUTO"
        }
    }

    @OptIn(UnstableApi::class)
    fun mediaSource(stream: OpenedStream): MediaSource =
        playbackSourceFactory { VideoDataSource(stream.video) }
            .createMediaSource(
                MediaItem.Builder()
                    .setMediaId("${stream.vid}#${stream.qualityKey}")
                    .setUri("hongguotv://episode/${stream.vid}")
                    .setMimeType(MimeTypes.VIDEO_MP4)
                    .build()
            )

    /** 替换当前播放流；返回旧流由调用方在 setMediaSource 之后关闭。 */
    @Synchronized
    fun swapCurrent(next: OpenedStream): OpenedStream? {
        val old = current
        current = next
        return old
    }

    @Synchronized
    fun release() {
        val old = current
        current = null
        old?.close()
        synchronized(preloaded) {
            preloaded.values.forEach { runCatching { it.close() } }
            preloaded.clear()
            preloading.clear()
        }
    }

    fun closeCurrentIfMatches(stream: OpenedStream) {
        val old = synchronized(this) {
            if (current === stream) {
                current = null
                stream
            } else null
        }
        old?.close()
    }
}
