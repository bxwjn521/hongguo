package com.xiaobu.hongguo.tablet

import android.content.Context
import android.net.Uri
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.Detail
import com.hongguotv.core.RemoteVideo
import com.hongguotv.core.Series
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

const val PLAYBACK_PREFS = "hongguo_phone_playback_v1"
const val KEY_RATE = "rate"
const val KEY_DANMAKU = "danmaku_enabled"
const val KEY_QUALITY = "max_quality"
const val KEY_DANMAKU_ROWS = "danmaku_rows"
const val KEY_DANMAKU_FONT = "danmaku_font_size"
const val KEY_DANMAKU_SPEED = "danmaku_speed_seconds"
const val KEY_DANMAKU_OPACITY = "danmaku_opacity"

enum class PlayContext { HOME, PLAYER }

data class UpcomingNextSeasonInfo(
    val series: Series,
    val seasonIndex: Int,
    val seasonLabel: String,
    val publishAt: Long,
    val reservedCountText: String,
)

class PhonePlayer(
    private val context: Context,
    val repository: ContentRepository,
    primary: ExoPlayer,
    private val scope: CoroutineScope,
) {
    private var active: ExoPlayer = primary
    var exo by mutableStateOf(primary)
        private set
    private var standby: ExoPlayer? = null
    private var standbyJob: Job? = null
    private var standbyVid: String? = null
    private var standbySeriesId: String? = null
    private var standbyIndex: Int = -1
    private var standbyPosition: Long = 0L
    private var standbyQuality: Int = 0
    private var standbyOpened: OpenedStream? = null
    private var standbyTargetSeriesId: String? = null
    private var standbyTargetIndex: Int = -1
    private var standbySerial = 0
    private var edgePrefetchKey = ""
    private var edgePrefetchJob: Job? = null
    private var edgeTargetKey = ""
    private var edgeTargetSeries: Series? = null
    private var edgeTargetDetail: Detail? = null
    private var prevPrefetchKey = ""
    private var prevPrefetchJob: Job? = null
    private var prevTargetSeries: Series? = null
    private var prevTargetDetail: Detail? = null
    private var prevTargetIndex = -1
    var standbyExo by mutableStateOf<ExoPlayer?>(null)
        private set
    var standbySeriesIdState by mutableStateOf<String?>(null)
        private set
    private val standbySurfaces = mutableMapOf<ExoPlayer, Surface>()
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var playing by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var currentSeries by mutableStateOf<Series?>(null)
        private set
    var currentDetail by mutableStateOf<Detail?>(null)
        private set
    var currentEpisodeIndex by mutableStateOf(0)
        private set
    var currentVid by mutableStateOf("")
        private set
    var currentThumbs by mutableStateOf<com.hongguotv.core.VideoThumbs?>(null)
        private set
    var currentQuality by mutableStateOf("")
        private set
    var playbackRate by mutableFloatStateOf(1f)
        private set
    var danmakuEnabled by mutableStateOf(true)
        private set
    var danmakuRows by mutableStateOf(3)
        private set
    var danmakuFontSize by mutableStateOf(30)
        private set
    var danmakuScrollSeconds by mutableStateOf(16)
        private set
    var danmakuOpacity by mutableStateOf(0.85f)
        private set
    var maxQuality by mutableStateOf(1080)
        private set

    private var openJob: Job? = null
    private var generation = 0
    private var opened: OpenedStream? = null
    private val recentSources = PlaybackSourceCache()
    private var lastSavedAt = 0L
    private var pendingPosition = 0L
    private var pendingAutoPlay = true
    private var lastCloudUploadAt = 0L
    private val prefetchLock = Any()
    private val prefetched = linkedMapOf<String, OpenedStream>()
    private val prefetching = mutableSetOf<String>()
    private val prefetchFailedAt = mutableMapOf<String, Long>()
    private val prefetchingSeries = mutableSetOf<String>()
    private var relatedPrefetchGeneration = 0
    private var relatedPrefetchSourceId = ""
    private val relatedPrefetchJobs = mutableListOf<Job>()
    private val relatedPrefetchSeries = mutableSetOf<String>()
    private val relatedPrefetchVids = mutableSetOf<String>()
    private val seriesDetails = java.util.concurrent.ConcurrentHashMap<String, com.hongguotv.core.Detail>()
    private val seriesHints = java.util.concurrent.ConcurrentHashMap<String, String>()
    var playContext: PlayContext = PlayContext.HOME
    // 评论区展开时循环播放本集，不自动续播、不从首页切到播放页
    var loopCurrentEpisode by mutableStateOf(false)
    var upcomingNextSeason by mutableStateOf<UpcomingNextSeasonInfo?>(null)
        private set
    private var upcomingCardWasPlaying = false
    private var upcomingCardFromEnded = false

    private fun showUpcomingCard(info: UpcomingNextSeasonInfo, fromEnded: Boolean) {
        upcomingNextSeason = info
        upcomingCardFromEnded = fromEnded
        val playingNow = !fromEnded && active.playWhenReady && active.playbackState != Player.STATE_ENDED
        upcomingCardWasPlaying = playingNow
        if (playingNow) {
            runCatching { active.pause() }
            active.playWhenReady = false
        }
    }

    fun dismissUpcomingNextSeason() {
        if (upcomingNextSeason == null) return
        val wasPlaying = upcomingCardWasPlaying
        val fromEnded = upcomingCardFromEnded
        upcomingNextSeason = null
        upcomingCardWasPlaying = false
        upcomingCardFromEnded = false
        if (playContext != PlayContext.PLAYER) return
        if (!fromEnded) {
            // 手动滑动触发：弹窗消失后恢复视频播放；若之前是手动暂停则保持暂停
            if (wasPlaying) {
                runCatching {
                    active.playWhenReady = true
                    active.play()
                }
            }
            return
        }
        // 播完最后一集触发：按原逻辑继续播放下一部
        val current = currentSeries ?: return
        val detailNow = currentDetail
        if (detailNow != null && currentEpisodeIndex < detailNow.episodes.size - 1) return
        scope.launch {
            if (currentSeries?.id != current.id) return@launch
            val nextItem = resolveNextFromQueue(current.id) ?: return@launch
            if (currentSeries?.id == current.id && upcomingNextSeason == null) {
                playQueueAnchorId = nextItem.first.id
                play(nextItem.first, nextItem.second, 0, 0L, autoPlay = true)
            }
        }
    }

    /**
     * 弹窗作为最后一集与下一部之间的中间层：
     * 下滑返回当前部最后一集，只关闭弹窗并恢复原播放状态，不自动切下一部。
     */
    fun returnToCurrentLastEpisodeFromUpcoming() {
        if (upcomingNextSeason == null) return
        val wasPlaying = upcomingCardWasPlaying
        val fromEnded = upcomingCardFromEnded
        upcomingNextSeason = null
        upcomingCardWasPlaying = false
        upcomingCardFromEnded = false
        if (playContext != PlayContext.PLAYER) return
        if (!fromEnded && wasPlaying) {
            runCatching {
                active.playWhenReady = true
                active.play()
            }
        }
        // 播完最后一集触发时保持最后一集结束画面，不自动跳下一部
    }

    /** 弹窗层继续上滑：直接进入来源列表里的下一部，不再重复触发同一个弹窗。 */
    suspend fun advancePastUpcomingNextSeason(): Boolean {
        if (upcomingNextSeason == null) return false
        val current = currentSeries ?: return false
        val detailNow = currentDetail
        if (detailNow != null && currentEpisodeIndex < detailNow.episodes.size - 1) return false
        val wasPlaying = upcomingCardWasPlaying
        upcomingNextSeason = null
        upcomingCardWasPlaying = false
        upcomingCardFromEnded = false
        val nextItem = resolveNextFromQueue(current.id)
        if (nextItem == null) {
            if (wasPlaying && playContext == PlayContext.PLAYER) {
                runCatching {
                    active.playWhenReady = true
                    active.play()
                }
            }
            return false
        }
        playQueueAnchorId = nextItem.first.id
        val resumeMs = LocalStore.episodeProgressMs(nextItem.first.id, 0)
        play(nextItem.first, nextItem.second, 0, resumeMs, autoPlay = true)
        return true
    }
    var homeUpcomingProvider: (() -> List<Series>)? = null
    /** 首页整集播放结束后回调；返回 true 表示已自动进入播放页，否则继续原有自动连播。 */
    var onHomeEpisodeEnded: ((Series, Detail, Int) -> Boolean)? = null
    /** 首页当前季最后一集播完且无下一季时，请求自动切到首页流里的下一部作品（对齐 TV 端）。 */
    var onHomeRequestNextSeries: (() -> Boolean)? = null
    /** 播放页来源列表（榜单/筛选/我的/搜索/首页流）；播完当前季最后一集且无下一季时自动播下一部。 */
    private var playQueueProvider: (() -> List<Series>)? = null
    private var playQueueAnchorId: String = ""
    private var recommendQueueProvider: (suspend (String) -> Series?)? = null
    private var dynamicQueueProvider: (suspend (String) -> Series?)? = null
    private val playedSeriesHistory = ArrayDeque<Series>()
    // 同一播放会话内，每部剧已确定的“下一部”固定下来；返回上一部后再前进仍进入同一部
    private val nextSeriesCache = mutableMapOf<String, Series>()

    /** 配置“推荐列表”动态队列（首页推荐流/番茄推荐源）。 */
    fun configureRecommendQueue(provider: suspend (String) -> Series?) {
        recommendQueueProvider = provider
    }

    /** 来源需要回落到推荐列表：anchor 为空表示从推荐列表第一条开始。 */
    fun useRecommendQueue(anchorId: String = "") {
        playQueueProvider = null
        dynamicQueueProvider = null
        playQueueAnchorId = anchorId
        nextSeriesCache.clear()
    }

    /** 首页真人/AI/推荐标签等动态列表队列。 */
    fun setDynamicQueue(provider: suspend (String) -> Series?, anchorId: String) {
        playQueueProvider = null
        dynamicQueueProvider = provider
        playQueueAnchorId = anchorId
        nextSeriesCache.clear()
    }

    fun setPlayQueue(provider: (() -> List<Series>)?, anchorId: String) {
        playQueueProvider = provider
        dynamicQueueProvider = null
        playQueueAnchorId = anchorId
        nextSeriesCache.clear()
    }

    /** 当前季最后一集之后自动播出的下一季（季号/同系列完全按接口字段识别）。 */
    private suspend fun resolveNextSeason(current: Series): Pair<Series, Detail>? {
        val info = withContext(Dispatchers.IO) {
            runCatching { repository.relatedInfo(current.id) }.getOrNull()
        } ?: return null
        // 只认接口明确标为同一部剧「第N季」/season_index 的下一季，同IP等相关作品不参与
        val nextSeason = com.hongguotv.core.RelatedWorks.strictNextSeason(
            current,
            info.rows,
            info.currentSeasonIndex,
        )?.series ?: return null
        val nextDetail = seriesDetails[nextSeason.id] ?: withContext(Dispatchers.IO) {
            runCatching { repository.detail(nextSeason) }.getOrNull()
        }?.also { if (it.episodes.isNotEmpty()) seriesDetails[nextSeason.id] = it } ?: return null
        if (nextDetail.episodes.isEmpty()) return null
        return nextSeason to nextDetail
    }

    /** 当前季的下一季尚未上线时返回卡片信息（按接口季号识别的同系列下一季）。 */
    private suspend fun resolveUpcomingNextSeason(current: Series): UpcomingNextSeasonInfo? {
        val info = withContext(Dispatchers.IO) {
            runCatching { repository.relatedInfo(current.id) }.getOrNull()
        } ?: return null
        val next = com.hongguotv.core.RelatedWorks.nextUpcomingSeason(
            current,
            info.rows,
            info.currentSeasonIndex,
        ) ?: return null
        val publishAt = withContext(Dispatchers.IO) {
            runCatching { repository.schedulePublishAt(next.series.id) }.getOrDefault(0L)
        }
        val label = next.season.ifBlank {
            if (next.seasonIndex > 0) "第${next.seasonIndex}季" else ""
        }
        return UpcomingNextSeasonInfo(
            series = next.series,
            seasonIndex = next.seasonIndex,
            seasonLabel = label,
            publishAt = publishAt,
            reservedCountText = next.reservedCountText,
        )
    }

    /** 在来源列表里取当前剧之后的下一部（主线程读取，避免与列表状态并发）。 */
    private suspend fun nextSeriesInQueue(currentId: String): Series? {
        nextSeriesCache[currentId]?.let { cached ->
            if (cached.id != currentId) return cached
        }
        val computed: Series? = run {
            dynamicQueueProvider?.let { provider -> return@run provider(playQueueAnchorId) }
            if (playQueueProvider == null) {
                recommendQueueProvider?.let { provider -> return@run provider(playQueueAnchorId) }
            }
            val list = runCatching { playQueueProvider?.invoke() }.getOrNull().orEmpty()
            if (list.isEmpty()) return@run null
            val currentIdx = list.indexOfFirst { it.id == currentId }
            val anchorIdx = list.indexOfFirst { it.id == playQueueAnchorId }
            val idx = if (currentIdx >= 0) currentIdx else anchorIdx
            if (idx < 0) return@run null
            list.drop(idx + 1).firstOrNull { it.id != currentId }
        }
        if (computed != null && computed.id != currentId) nextSeriesCache[currentId] = computed
        return computed
    }

    /** 回退统一按当前播放历史上一部（而不是按来源队列）。 */
    suspend fun playPreviousSeriesLastEpisode() {
        if (currentEpisodeIndex != 0) return
        val current = currentSeries ?: return
        var prev: Series? = null
        while (playedSeriesHistory.isNotEmpty()) {
            val candidate = playedSeriesHistory.removeLast()
            if (candidate.id != current.id) {
                prev = candidate
                break
            }
        }
        val target = prev ?: return
        val detail = seriesDetails[target.id] ?: withContext(Dispatchers.IO) {
            runCatching { repository.detail(target) }.getOrNull()
        }?.also { if (it.episodes.isNotEmpty()) seriesDetails[target.id] = it } ?: return
        if (detail.episodes.isEmpty()) return
        if (currentSeries?.id != current.id) return
        playQueueAnchorId = target.id
        val lastIndex = detail.episodes.lastIndex
        val resumeMs = LocalStore.episodeProgressMs(target.id, lastIndex)
        play(target, detail, lastIndex, resumeMs, autoPlay = true, recordHistory = false)
    }

    private suspend fun resolveNextFromQueue(currentId: String): Pair<Series, Detail>? {
        val next = withContext(Dispatchers.Main.immediate) { nextSeriesInQueue(currentId) } ?: return null
        val nextDetail = seriesDetails[next.id] ?: withContext(Dispatchers.IO) {
            runCatching { repository.detail(next) }.getOrNull()
        }?.also { if (it.episodes.isNotEmpty()) seriesDetails[next.id] = it } ?: return null
        if (nextDetail.episodes.isEmpty()) return null
        return next to nextDetail
    }

    /** 播完/手动滑过最后一集后继续：优先下一季第一集；未上线下一季展示预约卡片；否则来源列表下一部。 */
    suspend fun playNextAfterLastEpisode(): Boolean {
        if (upcomingNextSeason != null) return advancePastUpcomingNextSeason()
        val s = currentSeries ?: return false
        val detailNow = currentDetail ?: return false
        if (detailNow.episodes.isEmpty() || currentEpisodeIndex < detailNow.episodes.size - 1) return false
        val resolved = resolveNextSeason(s)
        if (resolved != null) {
            val resumeMs = LocalStore.episodeProgressMs(resolved.first.id, 0)
            play(resolved.first, resolved.second, 0, resumeMs, autoPlay = true)
            return true
        }
        if (playContext == PlayContext.PLAYER && AccountManager.signedIn) {
            val upcoming = resolveUpcomingNextSeason(s)
            if (upcoming != null) {
                showUpcomingCard(upcoming, fromEnded = active.playbackState == Player.STATE_ENDED)
                return true
            }
        }
        if (playContext == PlayContext.PLAYER) {
            val nextItem = resolveNextFromQueue(s.id) ?: return false
            playQueueAnchorId = nextItem.first.id
            val resumeMs = LocalStore.episodeProgressMs(nextItem.first.id, 0)
            play(nextItem.first, nextItem.second, 0, resumeMs, autoPlay = true)
            return true
        }
        return false
    }

    init {
        val prefs = context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE)
        playbackRate = prefs.getFloat(KEY_RATE, 1f).coerceIn(0.5f, 3f)
        danmakuEnabled = prefs.getBoolean(KEY_DANMAKU, true)
        danmakuRows = prefs.getInt(KEY_DANMAKU_ROWS, 3).coerceIn(1, 5)
        danmakuFontSize = prefs.getInt(KEY_DANMAKU_FONT, 30).coerceIn(12, 48)
        danmakuScrollSeconds = prefs.getInt(KEY_DANMAKU_SPEED, 16).coerceIn(3, 60)
        danmakuOpacity = prefs.getFloat(KEY_DANMAKU_OPACITY, 0.85f).coerceIn(0.01f, 1f)
        maxQuality = prefs.getInt(KEY_QUALITY, 1080).let { if (it in listOf(480, 720, 1080)) it else 1080 }
        attachPlayer(primary)
        primary.setPlaybackSpeed(playbackRate)
    }

    private fun attachPlayer(player: ExoPlayer) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (player !== active) return
                playing = isPlaying
                if (isPlaying) {
                    // 已经有声音/画面在播放时不应停留在加载转圈状态
                    loading = false
                    error = null
                    val cur = currentSeries
                    if (cur != null && currentVid.isNotBlank()) {
                        com.hongguotv.core.AppLogReporter.onVideoPlay(
                            cur.id,
                            currentVid,
                            currentEpisodeIndex + 1,
                            if (playContext == PlayContext.HOME) "home" else "episode",
                        )
                    }
                } else {
                    saveProgress()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player !== active) return
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    loading = false
                    error = null
                }
                if (playbackState == Player.STATE_ENDED) {
                    if (loopCurrentEpisode) {
                        active.seekTo(0L)
                        active.playWhenReady = true
                        return@onPlaybackStateChanged
                    }
                    val d = currentDetail
                    val s = currentSeries
                    val next = currentEpisodeIndex + 1
                    // 本集自然播完：清除该集续播进度，下次切回从头播放
                    if (s != null) LocalStore.clearEpisodeProgress(s.id, currentEpisodeIndex)
                    if (d != null && s != null && next >= d.episodes.size) {
                        // 已上线预约剧播完最后一集：后台取消预约，失败保留条目并等待重试。
                        AccountManager.autoCancelOnlineReservation(s.id)
                    }
                    if (d != null && s != null) {
                        val homeEnded = onHomeEpisodeEnded
                        if (playContext == PlayContext.HOME && homeEnded != null) {
                            if (next < d.episodes.size) {
                                // 对齐 TV 自动播放流：首页放完一集 -> 自动进入播放页从下一集继续
                                if (!homeEnded.invoke(s, d, next)) {
                                    scope.launch { play(s, d, next, 0L, autoPlay = true) }
                                }
                            } else {
                                // 当前季最后一集：优先进入播放页播放同一系列下一季第一集；
                                // 没有下一季时再自动切换首页播放流里的下一部作品（对齐 TV）
                                scope.launch {
                                    val resolved = resolveNextSeason(s)
                                    if (resolved != null) {
                                        val callback = onHomeEpisodeEnded
                                        if (playContext == PlayContext.HOME && callback != null) {
                                            callback.invoke(resolved.first, resolved.second, 0)
                                        } else {
                                            play(resolved.first, resolved.second, 0, 0L, autoPlay = true)
                                        }
                                        return@launch
                                    }
                                    onHomeRequestNextSeries?.invoke()
                                }
                            }
                            return@onPlaybackStateChanged
                        }
                        if (next < d.episodes.size) {
                            val nextResume = if (playContext == PlayContext.PLAYER) LocalStore.episodeProgressMs(s.id, next) else 0L
                            scope.launch { play(s, d, next, nextResume, autoPlay = true) }
                        } else {
                            scope.launch { playNextAfterLastEpisode() }
                        }
                    }
                }
            }

            override fun onPlayerError(playerError: PlaybackException) {
                if (player !== active) return
                loading = false
                error = "播放失败：${playerError.errorCodeName}"
            }
        })
    }

    fun setRate(rate: Float) {
        playbackRate = rate
        active.setPlaybackSpeed(rate)
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_RATE, rate).apply()
    }

    fun updateDanmakuEnabled(enabled: Boolean) {
        danmakuEnabled = enabled
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DANMAKU, enabled).apply()
    }

    fun changeDanmakuRows(delta: Int) {
        danmakuRows = (danmakuRows + delta).coerceIn(1, 5)
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DANMAKU_ROWS, danmakuRows).apply()
    }

    fun changeDanmakuFontSize(delta: Int) {
        danmakuFontSize = (danmakuFontSize + delta).coerceIn(12, 48)
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DANMAKU_FONT, danmakuFontSize).apply()
    }

    fun changeDanmakuSpeed(deltaSeconds: Int) {
        danmakuScrollSeconds = (danmakuScrollSeconds + deltaSeconds).coerceIn(3, 60)
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_DANMAKU_SPEED, danmakuScrollSeconds).apply()
    }

    fun changeDanmakuOpacity(delta: Float) {
        danmakuOpacity = (danmakuOpacity + delta).coerceIn(0.01f, 1f)
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putFloat(KEY_DANMAKU_OPACITY, danmakuOpacity).apply()
    }

    fun updateMaxQuality(quality: Int) {
        maxQuality = quality
        context.getSharedPreferences(PLAYBACK_PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_QUALITY, quality).apply()
        val s = currentSeries
        val d = currentDetail
        if (s != null && d != null && currentEpisodeIndex in d.episodes.indices) {
            play(s, d, currentEpisodeIndex, positionMs, autoPlay = true)
        }
    }

    fun togglePlay() {
        if (active.isPlaying) active.pause() else {
            if (active.playbackState == Player.STATE_ENDED) active.seekTo(0)
            active.play()
        }
    }

    /** 长按临时三倍速快进，不修改用户保存的倍速设置。 */
    fun beginFastForward(speed: Float = 3f) {
        runCatching { active.setPlaybackSpeed(speed.coerceIn(0.5f, 8f)) }
    }

    fun endFastForward() {
        runCatching { active.setPlaybackSpeed(playbackRate) }
    }

    fun seekTo(position: Long) {
        val clamped = position.coerceIn(0L, if (durationMs > 0) durationMs else position.coerceAtLeast(0L))
        active.seekTo(clamped)
        positionMs = clamped
    }

    fun play(
        series: Series,
        detail: Detail,
        episodeIndex: Int,
        positionMs: Long = 0L,
        autoPlay: Boolean = true,
        recordHistory: Boolean = true,
    ) {
        val previousSeries = currentSeries
        if (recordHistory && previousSeries != null && previousSeries.id != series.id) {
            if (playedSeriesHistory.lastOrNull()?.id != previousSeries.id) {
                playedSeriesHistory.addLast(previousSeries)
                while (playedSeriesHistory.size > 30) playedSeriesHistory.removeFirst()
            }
        }
        upcomingNextSeason = null
        upcomingCardWasPlaying = false
        upcomingCardFromEnded = false
        edgePrefetchKey = ""
        edgePrefetchJob?.cancel()
        edgePrefetchJob = null
        edgeTargetKey = ""
        edgeTargetSeries = null
        edgeTargetDetail = null
        prevPrefetchKey = ""
        prevPrefetchJob?.cancel()
        prevPrefetchJob = null
        prevTargetSeries = null
        prevTargetDetail = null
        prevTargetIndex = -1
        val index = episodeIndex.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
        // 切换剧集前保存当前集播放进度：切换回看过的剧集时从上次进度续播
        if (playContext == PlayContext.PLAYER) {
            val prevSeries = currentSeries
            if (prevSeries != null && currentVid.isNotBlank() &&
                (prevSeries.id != series.id || currentEpisodeIndex != index)
            ) {
                val prevPos = runCatching { active.currentPosition }.getOrDefault(positionMs).coerceAtLeast(0L)
                LocalStore.recordEpisodeProgress(prevSeries.id, currentEpisodeIndex, prevPos, durationMs)
            }
        }
        val vid = detail.episodes.getOrNull(index) ?: run {
            error = "该剧暂无可播放剧集"
            return
        }
        if (previousSeries != null && previousSeries.id != series.id) {
            // 切换剧集后清理上一部的相关预取，但保留本次点击目标已预取的片源/详情
            clearRelatedPrefetch(keepSeriesId = series.id, keepVid = vid)
        }
        // 点进已看完的剧：最后一集按集进度已清除时从 0 重播最后一集，不直接进入下一部流程
        val sameEpisode = currentSeries?.id == series.id && currentEpisodeIndex == index && currentVid.isNotBlank()
        var targetPos = positionMs.coerceAtLeast(0L)
        if (!sameEpisode && index == detail.episodes.lastIndex) {
            targetPos = LocalStore.episodeProgressMs(series.id, index).coerceAtLeast(0L)
        }
        // 播放页内切换剧集、选集或从相关推荐打开新短剧时也立即上报历史；
        // 首页信息流自动起播（playContext == HOME）不在这里记，避免刷过即写历史。
        if (playContext == PlayContext.PLAYER) {
            recordOpenedHistory(series, detail, index, targetPos)
        }
        // 已缓存到本地的剧集直接播放本地 MP4
        val localFile = DownloadManager.localFile(series.id, index)
        if (localFile != null && localFile.exists()) {
            cancelStandby()
            generation++
            openJob?.cancel()
            runCatching { active.stop() }
            runCatching { active.clearMediaItems() }
            opened?.close()
            opened = null
            currentThumbs = null
            currentSeries = series
            currentDetail = detail
            seriesDetails[series.id] = detail
            currentEpisodeIndex = index
            currentVid = vid
            pendingPosition = targetPos
            pendingAutoPlay = autoPlay
            error = null
            loading = false
            buffering = false
            this.positionMs = targetPos
            durationMs = 0L
            active.setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(localFile)), targetPos)
            active.volume = 1f
            active.prepare()
            active.setPlaybackSpeed(playbackRate)
            active.playWhenReady = autoPlay
            if (autoPlay) runCatching { active.play() }
            return
        }
        // 已有预准备好的待播引擎（官方同款 prepare 命中）：直接无缝切换
        val preparedPlayer = standby
        if (preparedPlayer != null && standbyVid == vid && standbySeriesId == series.id &&
            standbyIndex == index && standbyQuality == maxQuality && standbyOpened != null
        ) {
            val preparedStart = standbyPosition
            val oldActive = active
            // 取消上一集尚未完成的异步加载，避免旧 openJob 完成后覆盖当前预准备播放器
            generation++
            openJob?.cancel()
            openJob = null
            // 旧页滑出期间保留最后一帧：先静音再暂停并解绑 surface，然后立即释放旧播放器，
            // 保证同时最多两个 ExoPlayer，也不会出现旧播放器音频残留/双声音
            runCatching { oldActive.volume = 0f }
            oldActive.playWhenReady = false
            runCatching { oldActive.pause() }
            runCatching { oldActive.stop() }
            runCatching { oldActive.clearMediaItems() }
            runCatching { oldActive.clearVideoSurface() }
            opened?.close()
            opened = standbyOpened
            streamAspectOf(opened)?.let { LastVideoAspect.put(preparedPlayer, it.first, it.second) }
            currentThumbs = opened?.thumbs
            standbyOpened = null
            active = preparedPlayer
            exo = preparedPlayer
            standbyExo = null
            standbySeriesIdState = null
            standby = null
            runCatching { oldActive.release() }
            standbyVid = null
            standbySeriesId = null
            standbyIndex = -1
            standbyPosition = 0L
            standbyQuality = 0
            standbyTargetSeriesId = null
            standbyTargetIndex = -1
            standbySerial++
            standbyJob?.cancel()
            standbyJob = null
            currentSeries = series
            currentDetail = detail
            seriesDetails[series.id] = detail
            currentEpisodeIndex = index
            currentVid = vid
            pendingPosition = targetPos
            pendingAutoPlay = autoPlay
            error = null
            loading = false
            buffering = false
            this.positionMs = targetPos
            durationMs = 0L
            currentQuality = opened?.rendition?.quality?.let { "${it}P" } ?: currentQuality
            active.volume = 1f
            active.setPlaybackSpeed(playbackRate)
            if (targetPos > 0L && kotlin.math.abs(targetPos - preparedStart) > 1500L) {
                runCatching { active.seekTo(targetPos) }
            }
            active.playWhenReady = autoPlay
            if (autoPlay) runCatching { active.play() }
            synchronized(prefetchLock) { prefetched.remove(vid)?.let { runCatching { it.close() } } }
            scope.launch { kotlinx.coroutines.delay(200); requestStandby() }
            return
        }
        // 没有命中预准备引擎，清理旧 standby 后正常加载
        cancelStandby()
        currentSeries = series
        currentDetail = detail
        seriesDetails[series.id] = detail
        currentEpisodeIndex = index
        currentVid = vid
        currentThumbs = null
        pendingPosition = targetPos
        pendingAutoPlay = autoPlay
        error = null
        loading = true
        this.positionMs = pendingPosition
        durationMs = 0L
        generation++
        val myGen = generation
        openJob?.cancel()
        openJob = scope.launch {
            try {
                val pre = synchronized(prefetchLock) { prefetched.remove(vid) }
                val result = pre ?: withContext(Dispatchers.IO) {
                    openStream(
                        http = repository.http,
                        repository = repository,
                        id = vid,
                        maxQuality = maxQuality,
                        supportsRendition = { CodecCapabilities.supports(it) },
                        recentSources = recentSources,
                        initialBytes = 64 * 1024,
                        speculative = false,
                        allowQualityFallback = true,
                        preferFullHd = false,
                    ) { track -> track == null || CodecCapabilities.supports(track) }
                        ?: throw IOException("没有可播放的片源")
                }
                if (myGen != generation) {
                    result.close()
                    return@launch
                }
                active.stop()
                active.clearMediaItems()
                opened?.close()
                opened = result
                streamAspectOf(result)?.let { LastVideoAspect.put(active, it.first, it.second) }
                currentThumbs = result.thumbs
                currentQuality = result.rendition?.quality?.let { "${it}P" } ?: "自动"
                val mediaSource = playbackSourceFactory { VideoDataSource(result.video) }
                    .createMediaSource(
                        androidx.media3.common.MediaItem.Builder()
                            .setMediaId(vid)
                            .setUri("hongguophone://episode/$vid")
                            .setMimeType(MimeTypes.VIDEO_MP4)
                            .build()
                    )
                active.setMediaSource(mediaSource, pendingPosition)
                active.volume = 1f
                active.playWhenReady = false
                active.prepare()
                active.setPlaybackSpeed(playbackRate)
                active.playWhenReady = pendingAutoPlay
                if (active.playbackState == Player.STATE_READY) loading = false
                scope.launch { kotlinx.coroutines.delay(200); requestStandby() }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (myGen != generation) return@launch
                loading = false
                error = playbackFailureSummary(e)
            }
        }
    }

    private fun cancelStandby() {
        standbySerial++
        standbyJob?.cancel()
        standbyJob = null
        stopStandbyMedia()
    }

    private fun stopStandbyMedia() {
        val p = standby ?: return
        runCatching { p.volume = 0f }
        p.playWhenReady = false
        runCatching { p.pause() }
        runCatching { p.stop() }
        runCatching { p.clearMediaItems() }
        standbyOpened?.close()
        standbyOpened = null
        standbyVid = null
        standbySeriesId = null
        standbyIndex = -1
        standbyPosition = 0L
        standbyQuality = 0
        standbyTargetSeriesId = null
        standbyTargetIndex = -1
        standbyExo = null
        standbySeriesIdState = null
    }

    private fun dummySurfaceFor(player: ExoPlayer): Surface {
        standbySurfaces[player]?.let { return it }
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        standbySurfaces[player] = surface
        return surface
    }

    /** 当前处于本季最后一集时，按规则解析下一季或来源列表下一部，并预读取其第一集。 */
    private fun maybePrefetchEdgeTarget() {
        if (playContext != PlayContext.PLAYER) return
        val series = currentSeries ?: return
        val detail = currentDetail ?: return
        if (detail.episodes.isEmpty() || currentEpisodeIndex < detail.episodes.size - 1) return
        val key = "${series.id}:${currentEpisodeIndex}"
        if (edgePrefetchKey == key) return
        edgePrefetchKey = key
        edgeTargetKey = ""
        edgeTargetSeries = null
        edgeTargetDetail = null
        edgePrefetchJob?.cancel()
        edgePrefetchJob = scope.launch {
            val nextSeason = resolveNextSeason(series)
            val target = nextSeason ?: resolveNextFromQueue(series.id)
            if (target == null) return@launch
            if (edgePrefetchKey != key || currentSeries?.id != series.id) return@launch
            edgeTargetSeries = target.first
            edgeTargetDetail = target.second
            edgeTargetKey = key
            seriesDetails[target.first.id] = target.second
            prefetchEpisode(target.first, target.second, 0)
        }
    }

    /** 当前处于某部第一集且存在上一部时，预读取上一部最后一集，往回滑时可直接无缝切回。 */
    private fun maybePrefetchPreviousEdge() {
        if (playContext != PlayContext.PLAYER) return
        if (currentEpisodeIndex != 0) return
        val series = currentSeries ?: return
        val key = "${series.id}:0"
        if (prevPrefetchKey == key) return
        prevPrefetchKey = key
        prevTargetSeries = null
        prevTargetDetail = null
        prevTargetIndex = -1
        prevPrefetchJob?.cancel()
        prevPrefetchJob = scope.launch {
            val prev = playedSeriesHistory.lastOrNull { it.id != series.id } ?: return@launch
            val prevDetail = seriesDetails[prev.id] ?: withContext(Dispatchers.IO) {
                runCatching { repository.detail(prev) }.getOrNull()
            }?.also { if (it.episodes.isNotEmpty()) seriesDetails[prev.id] = it } ?: return@launch
            if (prevDetail.episodes.isEmpty()) return@launch
            if (prevPrefetchKey != key || currentSeries?.id != series.id || currentEpisodeIndex != 0) return@launch
            val lastIdx = prevDetail.episodes.lastIndex
            prevTargetSeries = prev
            prevTargetDetail = prevDetail
            prevTargetIndex = lastIdx
            prefetchEpisode(prev, prevDetail, lastIdx)
        }
    }

    private fun requestStandby() {
        val series = currentSeries ?: return
        val detail = currentDetail ?: return
        if (DownloadManager.localFile(series.id, currentEpisodeIndex) != null) return
        var targetSeries: Series? = null
        var targetDetail: Detail? = null
        var targetIndex = 0
        var targetStart = 0L
        if (playContext == PlayContext.PLAYER) {
            val prevKey = "${series.id}:0"
            val prevSeries = prevTargetSeries
            val prevDetail = prevTargetDetail
            if (currentEpisodeIndex == 0 && prevPrefetchKey == prevKey &&
                prevSeries != null && prevDetail != null && prevDetail.episodes.isNotEmpty() &&
                prevTargetIndex in prevDetail.episodes.indices
            ) {
                // 第一集优先预准备上一部最后一集，保证往回滑丝滑
                targetSeries = prevSeries
                targetDetail = prevDetail
                targetIndex = prevTargetIndex
                targetStart = 0L
            } else {
                val nextIdx = currentEpisodeIndex + 1
                if (nextIdx in detail.episodes.indices) {
                    targetSeries = series
                    targetDetail = detail
                    targetIndex = nextIdx
                } else {
                    val edgeKey = "${series.id}:${currentEpisodeIndex}"
                    if (edgeTargetKey == edgeKey) {
                        val edgeSeries = edgeTargetSeries
                        val edgeDetail = edgeTargetDetail
                        if (edgeSeries != null && edgeDetail != null && edgeDetail.episodes.isNotEmpty()) {
                            targetSeries = edgeSeries
                            targetDetail = edgeDetail
                            targetIndex = 0
                            targetStart = 0L
                        }
                    }
                }
            }
        } else {
            val upcoming = homeUpcomingProvider?.invoke()?.firstOrNull { it.id != series.id }
            if (upcoming != null) {
                targetSeries = upcoming
                targetDetail = seriesDetails[upcoming.id]
                val hist = LocalStore.historyFor(upcoming.id)
                targetIndex = hist?.episodeIndex ?: 0
                targetStart = hist?.positionMs ?: 0L
            }
            if (targetSeries == null && LocalStore.historyFor(series.id) != null) {
                val nextIdx = currentEpisodeIndex + 1
                if (nextIdx in detail.episodes.indices) {
                    targetSeries = series
                    targetDetail = detail
                    targetIndex = nextIdx
                }
            }
        }
        val ts = targetSeries ?: return
        if (targetDetail != null) {
            targetIndex = targetIndex.coerceIn(0, (targetDetail.episodes.size - 1).coerceAtLeast(0))
        }
        val hintVid = if (targetDetail == null && targetIndex == 0) seriesHints[ts.id] else null
        val knownVid = targetDetail?.episodes?.getOrNull(targetIndex) ?: hintVid
        if (knownVid != null && knownVid == currentVid) return
        if (standbyVid != null && standbySeriesId == ts.id && standbyIndex == targetIndex && standbyQuality == maxQuality) return
        if (standbyJob?.isActive == true && standbyTargetSeriesId == ts.id && standbyTargetIndex == targetIndex) return
        standbySerial++
        val serial = standbySerial
        standbyJob?.cancel()
        stopStandbyMedia()
        standbyTargetSeriesId = ts.id
        standbyTargetIndex = targetIndex
        standbyJob = scope.launch {
            try {
                val hintVidNow = if (targetDetail == null && targetIndex == 0) seriesHints[ts.id] else null
                val d = targetDetail ?: if (hintVidNow == null) withContext(Dispatchers.IO) {
                    runCatching { repository.detail(ts) }.getOrNull()
                }?.also { seriesDetails[ts.id] = it } else null
                val idx = if (d != null) targetIndex.coerceIn(0, (d.episodes.size - 1).coerceAtLeast(0)) else 0
                val vid = d?.episodes?.getOrNull(idx) ?: hintVidNow ?: return@launch
                if (vid == currentVid) return@launch
                val pre = synchronized(prefetchLock) { prefetched.remove(vid) }
                val openedStream = pre ?: withContext(Dispatchers.IO) {
                    openStream(
                        http = repository.http,
                        repository = repository,
                        id = vid,
                        maxQuality = maxQuality,
                        supportsRendition = { CodecCapabilities.supports(it) },
                        recentSources = recentSources,
                        initialBytes = 64 * 1024,
                        speculative = true,
                        allowQualityFallback = true,
                        preferFullHd = false,
                    ) { track -> track == null || CodecCapabilities.supports(track) }
                        ?: throw IOException("没有可播放的片源")
                }
                if (serial != standbySerial) {
                    openedStream.close()
                    return@launch
                }
                withContext(Dispatchers.IO) { runCatching { openedStream.video.warm(2 * 1024 * 1024) } }
                if (serial != standbySerial) {
                    openedStream.close()
                    return@launch
                }
                val p = standby ?: ExoPlayer.Builder(context).build().also {
                    attachPlayer(it)
                    standby = it
                }
                streamAspectOf(openedStream)?.let { LastVideoAspect.put(p, it.first, it.second) }
                // 预准备播放器只做准备，不出声：先静音并关闭自动播放，避免多个播放器同时输出音频
                runCatching { p.volume = 0f }
                p.playWhenReady = false
                runCatching { p.pause() }
                runCatching { p.stop() }
                runCatching { p.clearMediaItems() }
                val mediaSource = playbackSourceFactory { VideoDataSource(openedStream.video) }
                    .createMediaSource(
                        androidx.media3.common.MediaItem.Builder()
                            .setMediaId(vid)
                            .setUri("hongguophone://episode/$vid")
                            .setMimeType(MimeTypes.VIDEO_MP4)
                            .build()
                    )
                p.setMediaSource(mediaSource, targetStart.coerceAtLeast(0L))
                p.setPlaybackSpeed(playbackRate)
                p.playWhenReady = false
                p.prepare()
                p.playWhenReady = false
                standbyOpened = openedStream
                standbyVid = vid
                standbySeriesId = ts.id
                standbyIndex = idx
                standbyPosition = targetStart
                standbyQuality = maxQuality
                standbyExo = p
                standbySeriesIdState = ts.id
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    /** 首页切换标签时暂停当前视频但保留片源与进度，返回该标签时继续播放，不重新加载。 */
    fun pausePlayback() {
        runCatching { active.pause() }
        active.playWhenReady = false
    }

    /** 返回首页/切回前台时按播放器实际状态同步 Compose 状态，避免 loading 卡住。 */
    fun syncStateFromActive() {
        val p = active
        val actuallyPlaying = runCatching { p.isPlaying }.getOrDefault(false)
        val state = runCatching { p.playbackState }.getOrDefault(Player.STATE_IDLE)
        playing = actuallyPlaying
        buffering = state == Player.STATE_BUFFERING
        if (actuallyPlaying || state == Player.STATE_READY) {
            loading = false
            error = null
        }
    }

    /** 重新绑定当前活跃播放器到已挂载的视频视图，避免返回首页后无画面。 */
    fun rebindActiveVideoSurface() {
        VideoSurfaceStack.rebind(exo)
    }

    /** 返回暂停前所在标签时继续播放（仅在播放器仍保留该片源时生效）。 */
    fun resumePlaybackIfPaused(): Boolean {
        if (currentSeries == null || currentVid.isBlank()) return false
        if (active.playbackState == Player.STATE_IDLE || active.playbackState == Player.STATE_ENDED) return false
        if (active.isPlaying || active.playWhenReady) return false
        runCatching {
            active.playWhenReady = true
            active.play()
        }
        return true
    }

    fun pauseForBackground(): Boolean {
        val shouldResume = active.playWhenReady || active.isPlaying
        if (shouldResume) {
            saveProgress()
            runCatching { active.pause() }
            active.playWhenReady = false
        }
        return shouldResume
    }

    fun resumeFromBackground() {
        runCatching {
            active.playWhenReady = true
            active.play()
        }
    }

    fun stop() {
        upcomingNextSeason = null
        upcomingCardWasPlaying = false
        upcomingCardFromEnded = false
        edgePrefetchKey = ""
        edgePrefetchJob?.cancel()
        edgePrefetchJob = null
        edgeTargetKey = ""
        edgeTargetSeries = null
        edgeTargetDetail = null
        prevPrefetchKey = ""
        prevPrefetchJob?.cancel()
        prevPrefetchJob = null
        prevTargetSeries = null
        prevTargetDetail = null
        prevTargetIndex = -1
        generation++
        openJob?.cancel()
        saveProgress()
        cancelStandby()
        active.stop()
        active.clearMediaItems()
        opened?.close()
        opened = null
        currentThumbs = null
        clearPrefetch()
        currentSeries = null
        currentDetail = null
        currentVid = ""
        loading = false
        buffering = false
        playing = false
    }

    /** 当前播放视频宽高比（宽/高），尺寸未就绪时沿用该播放器最近一次有效比例。 */
    fun currentVideoRatio(): Float? {
        val size = active.videoSize
        val w = size.width * size.pixelWidthHeightRatio
        val h = size.height.toFloat()
        if (w > 0f && h > 0f) return w / h
        val fallback = LastVideoAspect.get(active) ?: return null
        return if (fallback.second > 0f) fallback.first / fallback.second else null
    }

    /** 供弹幕等逐帧动画读取的平滑播放位置（毫秒），避免 250ms 状态刷新导致跳动。 */
    fun smoothPositionMs(): Long =
        runCatching { active.currentPosition }.getOrDefault(positionMs).coerceAtLeast(0L)

    fun tick() {
        positionMs = active.currentPosition.coerceAtLeast(0L)
        val d = active.duration
        if (d > 0 && d != androidx.media3.common.C.TIME_UNSET) durationMs = d
        val now = System.currentTimeMillis()
        if (now - lastSavedAt > 2000L) {
            lastSavedAt = now
            saveProgress()
        }
        // 只要正在播放（含缓冲）就持续检查可预取内容，按当前所在页面决定预取范围
        if (active.playWhenReady && !loading && error == null) {
            maybePrefetchForContext()
            maybePrefetchEdgeTarget()
            maybePrefetchPreviousEdge()
            requestStandby()
        }
    }

    private fun maybePrefetchForContext() {
        val series = currentSeries ?: return
        val detail = currentDetail ?: return
        if (DownloadManager.localFile(series.id, currentEpisodeIndex) != null) return
        val nextIdx = currentEpisodeIndex + 1
        if (nextIdx in detail.episodes.indices) {
            prefetchEpisode(series, detail, nextIdx)
        }
        if (playContext == PlayContext.HOME) {
            // 首页：预取后续最多 3 部作品（对齐官包保守预取量）
            homeUpcomingProvider?.invoke()?.take(3)?.forEach { upcoming ->
                prefetchSeriesFirstEpisode(upcoming)
            }
        } else {
            // 播放页：预取下一集和再下一集
            val next2 = currentEpisodeIndex + 2
            if (next2 in detail.episodes.indices) {
                prefetchSeriesDetailThen(series, detail, next2)
                prefetchEpisode(series, detail, next2)
            }
        }
    }

    private fun prefetchSeriesDetailThen(series: Series, detail: com.hongguotv.core.Detail, index: Int) {
        // 同一部剧的详情已在手，直接复用
        seriesDetails[series.id] = detail
        prefetchEpisode(series, detail, index)
    }

    private fun markPrefetching(vid: String): Boolean {
        synchronized(prefetchLock) {
            if (vid in prefetched || vid in prefetching) return false
            if (vid == standbyVid && standbyJob?.isActive == true) return false
            val failedAt = prefetchFailedAt[vid] ?: 0L
            if (System.currentTimeMillis() - failedAt < 8000L) return false
            prefetching.add(vid)
            return true
        }
    }

    fun cachedDetail(id: String): com.hongguotv.core.Detail? = seriesDetails[id]

    fun rememberDetail(series: Series, detail: com.hongguotv.core.Detail) {
        seriesDetails[series.id] = detail
    }

    fun rememberHint(series: Series, vid: String) {
        if (vid.matches(Regex("[0-9]{1,30}"))) seriesHints[series.id] = vid
    }

    fun updateCurrentDetail(series: Series, detail: com.hongguotv.core.Detail) {
        seriesDetails[series.id] = detail
        if (currentSeries?.id != series.id) return
        currentDetail = detail
    }

    fun prefetchHint(series: Series, vid: String) {
        if (!vid.matches(Regex("[0-9]{1,30}"))) return
        if (vid == currentVid && !loading) return
        if (!markPrefetching(vid)) return
        scope.launch { doPrefetchVid(vid) }
    }

    fun prefetchEpisode(series: Series, detail: com.hongguotv.core.Detail, index: Int, relatedGeneration: Int? = null) {
        val vid = detail.episodes.getOrNull(index) ?: return
        if (vid == currentVid && !loading) return
        if (!markPrefetching(vid)) return
        scope.launch { doPrefetchVid(vid, relatedGeneration) }
    }

    /** 切剧或清理时取消上一部剧的相关剧集预取并关闭对应片源缓存。 */
    fun clearRelatedPrefetch(keepSeriesId: String? = null, keepVid: String? = null) {
        relatedPrefetchGeneration++
        relatedPrefetchSourceId = ""
        relatedPrefetchJobs.forEach { runCatching { it.cancel() } }
        relatedPrefetchJobs.clear()
        synchronized(prefetchLock) {
            val vids = relatedPrefetchVids.toList()
            relatedPrefetchVids.clear()
            for (vid in vids) {
                if (keepVid != null && vid == keepVid) {
                    relatedPrefetchVids.add(vid)
                    continue
                }
                prefetched.remove(vid)?.let { runCatching { it.close() } }
                prefetching.remove(vid)
            }
            val keep = if (keepSeriesId != null) setOf(keepSeriesId)
            else setOfNotNull(currentSeries?.id, currentDetail?.series?.id)
            val keptSeries = mutableSetOf<String>()
            for (id in relatedPrefetchSeries) {
                if (id in keep) keptSeries.add(id) else seriesDetails.remove(id)
            }
            relatedPrefetchSeries.clear()
            relatedPrefetchSeries.addAll(keptSeries)
        }
    }

    /** 当前剧播放期间，限量预取相关剧集详情与首集片源；切换剧集后自动清理。 */
    fun prefetchRelatedSeries(sourceId: String, targets: List<com.hongguotv.core.Series>) {
        if (sourceId.isBlank() || currentSeries?.id != sourceId) return
        if (relatedPrefetchSourceId != sourceId) clearRelatedPrefetch()
        if (relatedPrefetchSourceId == sourceId && relatedPrefetchJobs.any { it.isActive }) return
        relatedPrefetchSourceId = sourceId
        val generation = relatedPrefetchGeneration
        val candidates = targets
            .filter { it.id != sourceId && it.id.matches(Regex("[0-9]{1,24}")) }
            .distinctBy { it.id }
            .take(3)
        if (candidates.isEmpty()) return
        val job = scope.launch {
            for (target in candidates) {
                if (generation != relatedPrefetchGeneration || currentSeries?.id != sourceId) break
                val detail = seriesDetails[target.id] ?: withContext(Dispatchers.IO) {
                    runCatching { repository.detail(target) }.getOrNull()
                }?.also { if (it.episodes.isNotEmpty()) seriesDetails[target.id] = it }
                if (detail == null || detail.episodes.isEmpty()) continue
                synchronized(prefetchLock) { relatedPrefetchSeries.add(target.id) }
                val hist = LocalStore.historyFor(target.id)
                val idx = hist?.episodeIndex?.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0)) ?: 0
                val vid = detail.episodes.getOrNull(idx) ?: detail.episodes.firstOrNull() ?: continue
                if (vid == currentVid && !loading) continue
                synchronized(prefetchLock) { relatedPrefetchVids.add(vid) }
                prefetchEpisode(target, detail, idx, generation)
                kotlinx.coroutines.delay(350)
            }
        }
        relatedPrefetchJobs.add(job)
    }

    private fun prefetchSeriesFirstEpisode(series: Series) {
        synchronized(prefetchLock) {
            if (series.id in prefetchingSeries) return
            // 限定并发 2 部，避免一次预取 15 部时抢占当前播放带宽
            if (prefetchingSeries.size >= 2) return
            prefetchingSeries.add(series.id)
        }
        scope.launch {
            try {
                val detail = seriesDetails[series.id] ?: withContext(Dispatchers.IO) {
                    runCatching { repository.detail(series) }.getOrNull()
                }?.also { seriesDetails[series.id] = it }
                if (detail == null) return@launch
                val resumeIdx = LocalStore.historyFor(series.id)?.episodeIndex
                    ?.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0)) ?: 0
                val vid = detail.episodes.getOrNull(resumeIdx) ?: detail.episodes.firstOrNull() ?: return@launch
                if (vid == currentVid && !loading) return@launch
                if (markPrefetching(vid)) doPrefetchVid(vid)
            } finally {
                synchronized(prefetchLock) { prefetchingSeries.remove(series.id) }
            }
        }
    }

    private suspend fun doPrefetchVid(vid: String, relatedGeneration: Int? = null) {
        try {
            val result = withContext(Dispatchers.IO) {
                val openedStream = openStream(
                    http = repository.http,
                    repository = repository,
                    id = vid,
                    maxQuality = maxQuality,
                    supportsRendition = { CodecCapabilities.supports(it) },
                    recentSources = recentSources,
                    initialBytes = 64 * 1024,
                    speculative = true,
                    allowQualityFallback = true,
                    preferFullHd = false,
                ) { track -> track == null || CodecCapabilities.supports(track) }
                    ?: throw IOException("没有可播放的片源")
                openedStream.video.warm(2 * 1024 * 1024)
                if (relatedGeneration != null && relatedGeneration != relatedPrefetchGeneration) {
                    runCatching { openedStream.close() }
                    null
                } else openedStream
            } ?: throw IOException("预取已取消")
            synchronized(prefetchLock) {
                if (relatedGeneration != null && relatedGeneration != relatedPrefetchGeneration) {
                    prefetching.remove(vid)
                    runCatching { result.close() }
                    return
                }
                prefetched[vid] = result
                prefetchFailedAt.remove(vid)
                while (prefetched.size > 8) {
                    val firstKey = prefetched.keys.first()
                    prefetched.remove(firstKey)?.let { runCatching { it.close() } }
                }
                prefetching.remove(vid)
            }
        } catch (_: Exception) {
            synchronized(prefetchLock) {
                prefetching.remove(vid)
                prefetchFailedAt[vid] = System.currentTimeMillis()
            }
        }
    }

    fun clearPrefetch() {
        relatedPrefetchGeneration++
        relatedPrefetchSourceId = ""
        relatedPrefetchJobs.forEach { runCatching { it.cancel() } }
        relatedPrefetchJobs.clear()
        edgePrefetchKey = ""
        edgePrefetchJob?.cancel()
        edgePrefetchJob = null
        edgeTargetKey = ""
        edgeTargetSeries = null
        edgeTargetDetail = null
        prevPrefetchKey = ""
        prevPrefetchJob?.cancel()
        prevPrefetchJob = null
        prevTargetSeries = null
        prevTargetDetail = null
        prevTargetIndex = -1
        synchronized(prefetchLock) {
            prefetched.values.forEach { runCatching { it.close() } }
            prefetched.clear()
            prefetching.clear()
            prefetchingSeries.clear()
            prefetchFailedAt.clear()
            relatedPrefetchVids.clear()
            relatedPrefetchSeries.clear()
        }
    }

    private var lastOpenHistoryKey = ""
    private var lastOpenHistoryAt = 0L

    /**
     * 打开短剧即写入并上报历史记录（不依赖是否已产生播放进度），
     * 让从列表、书城、搜索、播放页相关推荐等入口进入的短剧都出现在历史里。
     */
    fun recordOpenedHistory(series: Series, detail: Detail, episodeIndex: Int, positionMs: Long = 0L) {
        val episodes = detail.episodes
        if (episodes.isEmpty()) return
        val idx = episodeIndex.coerceIn(0, episodes.size - 1)
        val pos = positionMs.coerceAtLeast(0L)
        LocalStore.recordHistory(series, idx, pos)
        if (LocalStore.markWatched(series.id, idx + 1)) {
            WatchSyncManager.scheduleSync()
        }
        val vid = episodes.getOrNull(idx).orEmpty()
        if (!vid.matches(Regex("[0-9]{1,30}"))) return
        val now = System.currentTimeMillis()
        val key = "${series.id}:$idx:$pos"
        if (key == lastOpenHistoryKey && now - lastOpenHistoryAt < 1500L) return
        lastOpenHistoryKey = key
        lastOpenHistoryAt = now
        AccountManager.uploadProgress(series, vid, idx, pos, 0L, episodes.size)
    }

    fun saveProgress() {
        // 首页信息流自动起播（HOME）不写历史、不上报；只有自动进入下一集（切到播放页）时才上报历史。
        if (playContext == PlayContext.HOME) return
        val s = currentSeries ?: return
        val idx = currentEpisodeIndex
        val pos = runCatching { active.currentPosition }.getOrDefault(positionMs).coerceAtLeast(0L)
        if (pos <= 0L && idx == 0) return
        LocalStore.recordHistory(s, idx, pos)
        LocalStore.recordEpisodeProgress(s.id, idx, pos, durationMs)
        val now = System.currentTimeMillis()
        if (now - lastCloudUploadAt > 10_000L) {
            lastCloudUploadAt = now
            val detail = currentDetail
            AccountManager.uploadProgress(
                s,
                detail?.episodes?.getOrNull(idx) ?: currentVid,
                idx,
                pos,
                durationMs,
                detail?.episodes?.size ?: 0,
            )
        }
    }

    fun release() {
        generation++
        openJob?.cancel()
        standbyJob?.cancel()
        saveProgress()
        opened?.close()
        opened = null
        currentThumbs = null
        standbyOpened?.close()
        standbyOpened = null
        runCatching { standby?.release() }
        standby = null
        standbyExo = null
        standbySeriesIdState = null
        runCatching { active.release() }
        standbySurfaces.values.forEach { runCatching { it.release() } }
        standbySurfaces.clear()
    }
}

private fun streamAspectOf(opened: OpenedStream?): Pair<Float, Float>? {
    val track = opened?.track
    if (track != null && track.width > 0 && track.height > 0) {
        return track.width.toFloat() to track.height.toFloat()
    }
    val r = opened?.rendition
    val w = r?.width ?: 0
    val h = r?.height ?: 0
    if (w > 0 && h > 0) return w.toFloat() to h.toFloat()
    return null
}

/** 记住每个 ExoPlayer 最近一次有效视频宽高比；切换分集瞬间 videoSize 尚未就绪时先用它撑住正确比例，避免整屏拉伸。 */
private object LastVideoAspect {
    private val map = java.util.WeakHashMap<ExoPlayer, Pair<Float, Float>>()
    // 快速换集时可能已切到预准备的新 ExoPlayer，单播放器缓存还是空，用最近一次任意播放器的有效比例兜底
    @Volatile private var lastValid: Pair<Float, Float>? = null
    fun get(exo: ExoPlayer): Pair<Float, Float>? =
        synchronized(map) { map[exo] } ?: lastValid
    fun put(exo: ExoPlayer, width: Float, height: Float) {
        if (width > 0f && height > 0f) {
            val ratio = width to height
            lastValid = ratio
            synchronized(map) { map[exo] = ratio }
        }
    }
}

/** 记录每个 ExoPlayer 当前活跃的 TextureView；滑动预览页销毁时自动回绑到上一层页面，避免视频卡在黑帧。 */
internal object VideoSurfaceStack {
    private val stacks = java.util.WeakHashMap<ExoPlayer, ArrayDeque<TextureView>>()

    fun attach(exo: ExoPlayer, view: TextureView) {
        val stack = stacks.getOrPut(exo) { ArrayDeque() }
        stack.remove(view)
        stack.addLast(view)
        runCatching { exo.setVideoTextureView(view) }
    }

    fun detach(exo: ExoPlayer, view: TextureView) {
        val stack = stacks[exo] ?: return
        stack.remove(view)
        while (stack.isNotEmpty() && !stack.last().isAttachedToWindow) stack.removeLast()
        val top = stack.lastOrNull()
        if (top != null) {
            runCatching { exo.setVideoTextureView(top) }
        }
    }

    fun rebind(exo: ExoPlayer) {
        val stack = stacks[exo] ?: return
        while (stack.isNotEmpty() && !stack.last().isAttachedToWindow) stack.removeLast()
        val top = stack.lastOrNull() ?: return
        runCatching { exo.setVideoTextureView(top) }
    }
}

@Composable
fun VideoSurface(
    exo: ExoPlayer,
    modifier: Modifier = Modifier,
    live: Boolean = true,
    fitContain: Boolean = false,
    portraitShiftFraction: Float = 0.12f,
    containShift: Boolean = true,
) {
    // 按播放器实例记住画面尺寸：来回滑动换绑到另一个播放器时不会沿用上一部的比例导致画布高度跳一下
    var videoSize by remember(exo) { mutableStateOf(exo.videoSize) }
    val sizeRef = remember(exo) { arrayOf(exo.videoSize) }
    sizeRef[0] = videoSize
    // 用可变引用保存最新偏移参数，避免布局监听回调捕获旧参数导致打开弹窗后仍按旧方向上移
    val shiftRef = remember(exo) { floatArrayOf(portraitShiftFraction) }
    shiftRef[0] = portraitShiftFraction
    val containShiftRef = remember(exo) { booleanArrayOf(containShift) }
    containShiftRef[0] = containShift
    DisposableEffect(exo, live) {
        if (!live) return@DisposableEffect onDispose {}
        videoSize = exo.videoSize
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                videoSize = size
            }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }
    fun applyTransform(view: TextureView, size: androidx.media3.common.VideoSize) {
        val vw = size.width * size.pixelWidthHeightRatio
        val vh = size.height.toFloat()
        if (vw > 0f && vh > 0f) LastVideoAspect.put(exo, vw, vh)
        if (fitContain) applyContainTransform(view, size, LastVideoAspect.get(exo), shiftRef[0], containShiftRef[0])
        else applyFitTransform(view, size, LastVideoAspect.get(exo), shiftRef[0])
    }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                tag = exo
                VideoSurfaceStack.attach(exo, this)
                addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: android.view.View) {
                        VideoSurfaceStack.attach(exo, this@apply)
                    }
                    override fun onViewDetachedFromWindow(v: android.view.View) {
                        VideoSurfaceStack.detach(exo, this@apply)
                    }
                })
                addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                    applyTransform(view as TextureView, sizeRef[0])
                }
            }
        },
        update = { view ->
            if (view.tag !== exo) {
                val old = view.tag as? ExoPlayer
                if (old != null) VideoSurfaceStack.detach(old, view)
                view.tag = exo
                VideoSurfaceStack.attach(exo, view)
            }
            applyTransform(view, videoSize)
        }
    )
}

// 对齐官包信息流显示策略（rf5/w 的默认配置）：
// - 默认 DisplayMode 4 自适应：视频比容器宽时优先铺满高度裁左右，否则按宽度完整显示
// - 宽高比 >= landscapeRatio(1.666) 的宽屏片源切 ASPECT_FILL_X（按宽度适配）
// - 满屏裁剪超过安全阈值时回退按宽度显示（竖屏视频 0.3，横屏视频 0.17）
private const val DISPLAY_LANDSCAPE_RATIO = 1.666f
private const val MAX_CROP_THRESHOLD = 0.30f
private const val LANDSCAPE_CROP_THRESHOLD = 0.17f

// 播放页使用：完整等比居中显示，不裁切也不拉伸。
private fun applyContainTransform(
    view: TextureView,
    size: androidx.media3.common.VideoSize,
    fallback: Pair<Float, Float>? = null,
    portraitShiftFraction: Float = 0.12f,
    containShift: Boolean = true,
) {
    val viewWidth = view.width.toFloat()
    val viewHeight = view.height.toFloat()
    if (viewWidth <= 0f || viewHeight <= 0f) return
    val measuredWidth = size.width * size.pixelWidthHeightRatio
    val measuredHeight = size.height.toFloat()
    val videoWidth: Float
    val videoHeight: Float
    if (measuredWidth > 0f && measuredHeight > 0f) {
        videoWidth = measuredWidth
        videoHeight = measuredHeight
    } else {
        // 切集瞬间 videoSize 可能还是 0：先沿用上一次正确比例（没有则按竖屏 9:16），不要返回单位矩阵导致满屏拉伸
        val ratio = fallback ?: (9f to 16f)
        videoWidth = ratio.first
        videoHeight = ratio.second
    }
    val fit = minOf(viewWidth / videoWidth, viewHeight / videoHeight)
    val scaleX = videoWidth * fit / viewWidth
    val scaleY = videoHeight * fit / viewHeight
    val matrix = android.graphics.Matrix()
    matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    val portraitLayout = viewWidth <= viewHeight
    if (!containShift) {
        // 调用方已把视图定位到最终画布矩形时不再叠加内部偏移
    } else if (videoWidth > videoHeight) {
        // 由调用方决定横屏视频的垂直偏移：正值上移（普通竖屏 12%），负值下移（顶部画布往弹窗方向挪）
        if (portraitShiftFraction != 0f) matrix.postTranslate(0f, -viewHeight * portraitShiftFraction)
    } else if (portraitLayout) {
        // 竖屏短剧画布整体上移 8px（3px + 5px）
        matrix.postTranslate(0f, -8f)
    }
    view.setTransform(matrix)
}

private fun applyFitTransform(
    view: TextureView,
    size: androidx.media3.common.VideoSize,
    fallback: Pair<Float, Float>? = null,
    portraitShiftFraction: Float = 0.12f,
) {
    val viewWidth = view.width.toFloat()
    val viewHeight = view.height.toFloat()
    if (viewWidth <= 0f || viewHeight <= 0f) return
    val measuredWidth = size.width * size.pixelWidthHeightRatio
    val measuredHeight = size.height.toFloat()
    val videoWidth: Float
    val videoHeight: Float
    if (measuredWidth > 0f && measuredHeight > 0f) {
        videoWidth = measuredWidth
        videoHeight = measuredHeight
    } else {
        // 首页连续切换横屏剧时新播放器尺寸可能还没就绪，先沿用上一部有效比例，避免满屏拉伸
        val ratio = fallback ?: (9f to 16f)
        videoWidth = ratio.first
        videoHeight = ratio.second
    }
    val containerRatio = viewWidth / viewHeight
    val videoRatio = videoWidth / videoHeight
    val matrix = android.graphics.Matrix()

    // FrameLayout.LayoutParams.gravity = CENTER (官包 rf5/w)
    val forceFillX = videoRatio >= DISPLAY_LANDSCAPE_RATIO // FixLandscapeVideoCutOptV731 enable=true
    val fillHeight = !forceFillX && videoRatio >= containerRatio && run {
        val cropLoss = 1f - containerRatio / videoRatio
        val threshold = if (videoHeight > videoWidth) MAX_CROP_THRESHOLD else LANDSCAPE_CROP_THRESHOLD
        val exceedSafeThreshold = cropLoss > threshold
        // 满屏播放超过安全裁剪阈值时回退 DisplayMode 3（按宽度适配）
        !exceedSafeThreshold
    }

    if (fillHeight) {
        // DisplayMode 4 自适应满高：铺满屏幕高度，左右裁切，显示高度固定不跳动
        val fill = viewHeight / videoHeight
        val scaleX = videoWidth * fill / viewWidth
        matrix.setScale(scaleX, 1f, viewWidth / 2f, viewHeight / 2f)
    } else {
        // DisplayMode 1/3：按宽度等比完整显示；横屏剧在竖屏手机中整体上移约 12% 屏高
        val fit = minOf(viewWidth / videoWidth, viewHeight / videoHeight)
        val scaleX = videoWidth * fit / viewWidth
        val scaleY = videoHeight * fit / viewHeight
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
        if (videoWidth > videoHeight && portraitShiftFraction != 0f) {
            matrix.postTranslate(0f, -viewHeight * portraitShiftFraction)
        }
    }
    view.setTransform(matrix)
}
