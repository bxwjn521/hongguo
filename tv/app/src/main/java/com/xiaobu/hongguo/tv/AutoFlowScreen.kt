package com.xiaobu.hongguo.tv

import android.content.Context
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

// 自动播放流首页预取：当前部 + 后面最多 3 部（与官包保守预取量/网页端/手机端一致）
private const val HOME_FLOW_PREFETCH_UPCOMING = 3

// 自动播放流：本地记录已刷过的短剧，3 天后过期恢复（与网页端逻辑保持一致）
private const val SWIPED_SERIES_PREFS = "hongguo_swiped_series_v1"
private const val SWIPED_SERIES_MAP_KEY = "map"
private const val SWIPED_SERIES_TTL_MS = 3L * 24 * 60 * 60 * 1000L

private class SwipedSeriesStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(SWIPED_SERIES_PREFS, Context.MODE_PRIVATE)
    private val map = mutableMapOf<String, Long>()

    init {
        load()
    }

    private fun load() {
        val raw = prefs.getString(SWIPED_SERIES_MAP_KEY, null) ?: return
        val now = System.currentTimeMillis()
        var changed = false
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val expire = obj.optLong(id, 0L)
                if (id.isNotBlank() && expire > now) map[id] = expire else changed = true
            }
        }.onFailure { changed = true }
        if (changed) save()
    }

    private fun save() {
        val obj = JSONObject()
        for ((id, expire) in map) obj.put(id, expire)
        prefs.edit().putString(SWIPED_SERIES_MAP_KEY, obj.toString()).apply()
    }

    fun isSwiped(seriesId: String): Boolean {
        val id = seriesId.trim()
        if (id.isEmpty()) return false
        val expire = map[id] ?: return false
        if (expire > System.currentTimeMillis()) return true
        map.remove(id)
        save()
        return false
    }

    fun markSwiped(seriesId: String) {
        val id = seriesId.trim()
        if (id.isEmpty()) return
        map[id] = System.currentTimeMillis() + SWIPED_SERIES_TTL_MS
        save()
    }
}

private data class CanvasProgress(
    val episodeIndex: Int,
    val positionMs: Long,
    val updatedAt: Long = System.currentTimeMillis()
)

private class ArrowHoldState {
    var direction = 0
    var fast = false
    var job: Job? = null
    var wasPlaying = true
    var prevSpeed = 1f
}

@Composable
fun AutoFlowTabContent(
    tab: HomeTab,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester,
    exoPlayer: ExoPlayer,
    restoreSnapshot: PlaybackSnapshot? = null,
    onRestoreConsumed: () -> Unit = {},
    onCanvasFocusChanged: (Boolean) -> Unit = {},
    onOpenDetail: (Drama) -> Unit,
    onPlay: (SeriesDetail, Int) -> Unit,
    signedIn: Boolean = false,
    accountScope: String = "anon",
    onRequestTopBarFocus: () -> Unit,
    searchOpen: Boolean = false,
    paused: Boolean = false,
    active: Boolean = true,
    ownsPlayer: Boolean = true
) {
    val category = when (tab) {
        HomeTab.REAL -> "real-drama"
        HomeTab.AI -> "ai-drama"
        else -> "recommend"
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val swipedStore = remember { SwipedSeriesStore(context) }
    val ownsPlayerState = rememberUpdatedState(ownsPlayer)
    val activeState = rememberUpdatedState(active)
    val pausedState = rememberUpdatedState(paused)
    var canvasFocused by remember { mutableStateOf(false) }

    val flowScope = accountScope.trim().ifBlank { "anon" }
    val flowStore = remember { TvFlowStore(context) }
    val savedFlow = remember(category, flowScope) { flowStore.loadFlow(category, flowScope) }
    val snapshotDrama = restoreSnapshot?.detail?.let { d ->
        Drama(
            seriesId = d.seriesId,
            title = d.title,
            cover = d.cover,
            episodeCount = d.total,
            description = d.intro,
            tags = d.tags,
            badge = d.badge,
            badgeColor = d.badgeColor
        )
    }
    val snapshotSeriesId = snapshotDrama?.seriesId.orEmpty()
    val savedMatchesSnapshot = savedFlow != null && snapshotSeriesId.isNotBlank() &&
        savedFlow.history.any { it.seriesId == snapshotSeriesId }
    val useSavedQueue = savedFlow != null && (snapshotDrama == null || savedMatchesSnapshot)
    val savedCurrent = savedFlow?.takeIf { it.history.isNotEmpty() }?.let { sf ->
        sf.history.getOrNull(sf.historyIndex.coerceIn(0, sf.history.lastIndex))
    }
    val restoredDrama = snapshotDrama ?: savedCurrent
    val initialHistory = when {
        useSavedQueue -> savedFlow!!.history
        snapshotDrama != null -> listOf(snapshotDrama)
        else -> emptyList()
    }
    val initialHistoryIndex = when {
        useSavedQueue -> {
            if (savedMatchesSnapshot) {
                savedFlow!!.history.indexOfFirst { it.seriesId == snapshotSeriesId }.coerceAtLeast(0)
            } else {
                savedFlow!!.historyIndex.coerceIn(0, savedFlow.history.lastIndex)
            }
        }
        snapshotDrama != null -> 0
        else -> -1
    }
    val flowPending = remember(category) {
        mutableListOf<Drama>().apply { if (useSavedQueue) addAll(savedFlow!!.pending) }
    }
    // 从播放页返回/冷启动恢复时把当前剧放回历史，向下滑后再向上滑可返回之前的剧
    val flowHistory = remember(category) {
        mutableListOf<Drama>().apply { addAll(initialHistory) }
    }
    val flowSeenIds = remember(category) {
        mutableSetOf<String>().apply {
            if (useSavedQueue) addAll(savedFlow!!.seenIds)
            if (snapshotSeriesId.isNotBlank()) add(snapshotSeriesId)
            restoredDrama?.seriesId?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
    }
    val flowMutex = remember(category) { Mutex() }
    val flowPageMutex = remember(category) { Mutex() }
    var flowHistoryIndex by remember(category) { mutableStateOf(initialHistoryIndex) }
    var flowNextPage by remember(category) { mutableStateOf(if (useSavedQueue) savedFlow!!.nextPage else 1) }
    var flowHasMore by remember(category) { mutableStateOf(if (useSavedQueue) savedFlow!!.hasMore else true) }
    var flowPendingVersion by remember(category) { mutableIntStateOf(0) }
    var flowAllowSwiped by remember(category) { mutableStateOf(if (useSavedQueue) savedFlow!!.allowSwiped else false) }
    var currentDrama by remember(category) { mutableStateOf<Drama?>(restoredDrama) }
    var loading by remember(category) { mutableStateOf(true) }
    var error by remember(category) { mutableStateOf<String?>(null) }
    var currentEpisodeIndex by remember(category) {
        mutableStateOf(
            restoreSnapshot?.episodeIndex
                ?: savedFlow?.takeIf { it.currentSeriesId == restoredDrama?.seriesId }?.currentEpisodeIndex
                ?: 1
        )
    }
    var currentDetail by remember(category) { mutableStateOf(restoreSnapshot?.detail) }
    var loadingDetail by remember(category) { mutableStateOf(false) }
    var endedTick by remember(category) { mutableIntStateOf(0) }
    var restoredSession by remember(category) { mutableStateOf(restoreSnapshot != null) }

    val arrowHold = remember(category) { ArrowHoldState() }
    val searchOpenState = rememberUpdatedState(searchOpen || paused || !active || !ownsPlayer)
    val canvasProgress = remember(category) {
        mutableMapOf<String, CanvasProgress>().apply {
            if (snapshotDrama == null && useSavedQueue && restoredDrama != null &&
                savedFlow!!.currentSeriesId == restoredDrama.seriesId && savedFlow.currentEpisodeIndex > 0
            ) {
                put(restoredDrama.seriesId, CanvasProgress(savedFlow.currentEpisodeIndex, savedFlow.currentPositionMs))
            }
        }
    }
    fun canvasProgressFor(seriesId: String): CanvasProgress? {
        val item = canvasProgress[seriesId] ?: return null
        if (System.currentTimeMillis() - item.updatedAt > TvFlowStore.PROGRESS_TTL_MS) {
            canvasProgress.remove(seriesId)
            return null
        }
        return item
    }
    val detailCache = remember(category) { mutableMapOf<String, SeriesDetail>() }
    var initialized by remember(category) { mutableStateOf(false) }
    var savedPositionMs by remember(category) {
        mutableStateOf(
            if (snapshotDrama == null && useSavedQueue && savedFlow!!.currentSeriesId == restoredDrama?.seriesId) {
                savedFlow.currentPositionMs.coerceAtLeast(0L)
            } else 0L
        )
    }
    var restoreToken by remember(category) { mutableIntStateOf(0) }
    var restoreJob by remember(category) { mutableStateOf<Job?>(null) }
    var flowUpdatedAt by remember(category) { mutableStateOf(System.currentTimeMillis()) }

    fun persistFlowState() {
        flowUpdatedAt = System.currentTimeMillis()
        if (flowHistory.isEmpty()) return
        val idx = flowHistoryIndex.coerceIn(0, flowHistory.lastIndex)
        val currentSeriesId = currentDetail?.seriesId?.takeIf { it.isNotBlank() }
            ?: currentDrama?.seriesId
            ?: flowHistory.getOrNull(idx)?.seriesId
            ?: return
        val episodeIndex = currentEpisodeIndex.coerceAtLeast(1)
        val positionMs = savedPositionMs.coerceAtLeast(0L)
        flowStore.saveFlow(
            category,
            flowScope,
            SavedFlowState(
                history = flowHistory.toList(),
                historyIndex = idx,
                pending = flowPending.toList(),
                seenIds = flowSeenIds.toList(),
                nextPage = flowNextPage.coerceAtLeast(1),
                hasMore = flowHasMore,
                allowSwiped = flowAllowSwiped,
                currentSeriesId = currentSeriesId,
                currentEpisodeIndex = episodeIndex,
                currentPositionMs = positionMs,
            )
        )
        flowStore.saveProgress(category, flowScope, currentSeriesId, episodeIndex, positionMs)
    }

    fun captureCurrentPosition() {
        val d = currentDetail ?: return
        val ep = d.episodes.firstOrNull { it.index == currentEpisodeIndex } ?: return
        val mediaId = exoPlayer.currentMediaItem?.mediaId.orEmpty()
        val pos = if (mediaId.startsWith("${ep.vid}#")) {
            runCatching { exoPlayer.currentPosition }.getOrDefault(savedPositionMs).coerceAtLeast(0L)
        } else {
            savedPositionMs
        }
        savedPositionMs = pos
        if (pos > 0L) canvasProgress[d.seriesId] = CanvasProgress(currentEpisodeIndex, pos)
    }

    fun restoreCurrentForOwner() {
        val detail = currentDetail ?: return
        val ep = detail.episodes.firstOrNull { it.index == currentEpisodeIndex } ?: return
        restoreJob?.cancel()
        val token = ++restoreToken
        restoreJob = scope.launch {
            loadingDetail = true
            try {
                val opened = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { TvPlayback.open(ep.vid, "auto") }.getOrNull()
                }
                if (opened == null) {
                    if (token == restoreToken && ownsPlayerState.value) error = "播放加载失败，请稍后重试"
                    return@launch
                }
                if (token != restoreToken || !ownsPlayerState.value) {
                    opened.close()
                    return@launch
                }
                val old = TvPlayback.swapCurrent(opened)
                val source = TvPlayback.mediaSource(opened)
                val pos = savedPositionMs.coerceAtLeast(0L)
                if (pos > 0L) exoPlayer.setMediaSource(source, pos) else exoPlayer.setMediaSource(source)
                exoPlayer.prepare()
                PlaybackSettings.apply(exoPlayer)
                error = null
                val shouldPlay = !searchOpenState.value
                exoPlayer.playWhenReady = shouldPlay
                if (shouldPlay) runCatching { exoPlayer.play() }
                runCatching { old?.close() }
            } finally {
                loadingDetail = false
            }
        }
    }

    fun cacheDetail(detail: SeriesDetail) {
        if (detail.seriesId.isBlank()) return
        detailCache[detail.seriesId] = detail
        while (detailCache.size > 24) detailCache.remove(detailCache.keys.first())
    }

    fun preferredEpisodeVidOf(detail: SeriesDetail?): String {
        val d = detail ?: return ""
        val localIdx = canvasProgressFor(d.seriesId)?.episodeIndex
        val savedIdx = d.savedEpisodeIndex.takeIf { it > 0 }
        val targetIdx = localIdx ?: savedIdx ?: d.episodes.firstOrNull()?.index
        return d.episodes.firstOrNull { it.index == targetIdx }?.vid
            ?: firstEpisodeVidOf(d)
    }

    suspend fun persistCanvasProgress(detail: SeriesDetail?, episodeIndex: Int) {
        val d = detail ?: return
        val ep = d.episodes.firstOrNull { it.index == episodeIndex } ?: return
        val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (posMs <= 0L) return
        canvasProgress[d.seriesId] = CanvasProgress(episodeIndex, posMs)
        val durMs = exoPlayer.duration.takeIf { it > 0L } ?: 0L
        runCatching {
            ApiClient.saveProgress(
                seriesId = d.seriesId,
                seriesTitle = d.title,
                cover = d.cover,
                episodeIndex = ep.index,
                vid = ep.vid,
                positionSec = posMs / 1000.0,
                durationSec = durMs / 1000.0,
                episodeCount = d.total,
                autoFlow = true
            )
        }
    }

    suspend fun captureCurrentProgress() {
        persistCanvasProgress(currentDetail, currentEpisodeIndex)
    }

    suspend fun appendFlowPage(allowSwiped: Boolean = false): Boolean = flowPageMutex.withLock {
        if (!flowHasMore) return@withLock false
        var page = flowNextPage
        val result = try {
            ApiClient.getCatalog(category, page)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val msg = e.message.orEmpty()
            if (msg.contains("推荐已刷新") || msg.contains("重新获取")) {
                page = 1
                flowNextPage = 1
                flowHasMore = true
                ApiClient.getCatalog(category, 1)
            } else {
                throw e
            }
        }
        flowNextPage = page + 1
        flowHasMore = result.hasMore
        val results = result.results
        if (results.isEmpty()) flowHasMore = false
        for (item in results) {
            if (item.seriesId.isBlank()) continue
            if (flowSeenIds.contains(item.seriesId)) continue
            if (!allowSwiped && !flowAllowSwiped && swipedStore.isSwiped(item.seriesId)) continue
            flowSeenIds.add(item.seriesId)
            flowPending.add(item)
        }
        if (results.isNotEmpty()) flowPendingVersion++
        flowPending.isNotEmpty()
    }

    fun takeNextFlowCandidateSync(): Drama? {
        while (flowPending.isNotEmpty()) {
            val item = flowPending.removeAt(0)
            if (item.seriesId.isBlank()) continue
            if (!flowAllowSwiped && swipedStore.isSwiped(item.seriesId)) continue
            return item
        }
        return null
    }

    suspend fun takeNextFlowCandidate(): Drama? {
        var guard = 0
        var restarts = 0
        while (guard++ < 120) {
            val item = takeNextFlowCandidateSync()
            if (item != null) return item
            if (!flowHasMore || flowNextPage > 100) {
                if (restarts >= 2) return null
                restarts++
                if (restarts >= 2) flowAllowSwiped = true
                flowNextPage = 1
                flowHasMore = true
                flowSeenIds.clear()
                continue
            }
            appendFlowPage()
        }
        return null
    }

    suspend fun playDramaFromFlow(drama: Drama) {
        // 切换前同步记录当前进度，网络保存放到后台，不阻塞下一部起播
        val prevDetail = currentDetail
        val prevEp = prevDetail?.episodes?.firstOrNull { it.index == currentEpisodeIndex }
        val prevPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        if (prevDetail != null && prevEp != null && prevPosMs > 0L) {
            canvasProgress[prevDetail.seriesId] = CanvasProgress(currentEpisodeIndex, prevPosMs)
            val prevDurMs = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            scope.launch {
                runCatching {
                    ApiClient.saveProgress(
                        seriesId = prevDetail.seriesId,
                        seriesTitle = prevDetail.title,
                        cover = prevDetail.cover,
                        episodeIndex = prevEp.index,
                        vid = prevEp.vid,
                        positionSec = prevPosMs / 1000.0,
                        durationSec = prevDurMs / 1000.0,
                        episodeCount = prevDetail.total,
                        autoFlow = true
                    )
                }
            }
        }
        loadingDetail = true
        try {
            // 预取详情已缓存时不再等待 /api/series，直接切换起播
            val detail = detailCache[drama.seriesId] ?: ApiClient.getSeriesDetail(drama.seriesId, drama).also { cacheDetail(it) }
            currentDrama = drama
            currentDetail = detail
            initialized = true
            val local = canvasProgressFor(drama.seriesId)
            val localEpisode = local?.let { lp -> detail.episodes.firstOrNull { it.index == lp.episodeIndex } }
            val savedEpisode = detail.savedEpisodeIndex.takeIf { it > 0 }
                ?.let { idx -> detail.episodes.firstOrNull { it.index == idx } }
            val targetEpisode = localEpisode ?: savedEpisode ?: detail.episodes.firstOrNull()
            val lastEpisodeIndex = detail.episodes.maxOfOrNull { it.index } ?: 0
            val epStoredSec = targetEpisode?.let { TvLocalStore.episodeProgressSec(detail.seriesId, it.index) } ?: 0.0
            val startPositionMs = when {
                targetEpisode == null -> 0L
                localEpisode != null -> local?.positionMs ?: 0L
                targetEpisode.index == lastEpisodeIndex -> (epStoredSec * 1000.0).toLong()
                savedEpisode != null -> (detail.savedPositionSec * 1000.0).toLong()
                else -> 0L
            }.coerceAtLeast(0L)
            savedPositionMs = startPositionMs
            if (targetEpisode != null) {
                currentEpisodeIndex = targetEpisode.index
                val opened = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { TvPlayback.open(targetEpisode.vid, "auto") }.getOrNull()
                }
                if (opened != null) {
                    val old = TvPlayback.swapCurrent(opened)
                    val source = TvPlayback.mediaSource(opened)
                    if (startPositionMs > 0L) {
                        exoPlayer.setMediaSource(source, startPositionMs)
                    } else {
                        exoPlayer.setMediaSource(source)
                    }
                    exoPlayer.prepare()
                    PlaybackSettings.apply(exoPlayer)
                    exoPlayer.playWhenReady = !searchOpenState.value
                    runCatching { old?.close() }
                } else {
                    error = "播放加载失败，请稍后重试"
                }
            }
        } catch (e: Exception) {
            error = e.message ?: "播放加载失败"
        } finally {
            loadingDetail = false
        }
    }

    suspend fun playNextFlowSeries() {
        val currentId = currentDetail?.seriesId?.takeIf { it.isNotBlank() }
            ?: flowHistory.getOrNull(flowHistoryIndex)?.seriesId.orEmpty()
        if (currentId.isNotBlank()) swipedStore.markSwiped(currentId)
        restoredSession = false
        var next: Drama? = null
        if (flowHistoryIndex >= 0 && flowHistoryIndex < flowHistory.lastIndex) {
            flowHistoryIndex += 1
            next = flowHistory.getOrNull(flowHistoryIndex)
        } else {
            next = takeNextFlowCandidate()
            if (next != null) {
                flowHistory.add(next)
                flowHistoryIndex = flowHistory.lastIndex
            }
        }
        if (next != null) {
            playDramaFromFlow(next)
        } else {
            error = "推荐加载失败，请稍后重试"
        }
    }

    suspend fun playPrevFlowSeries() {
        if (flowHistoryIndex <= 0) return
        flowHistoryIndex -= 1
        val prev = flowHistory.getOrNull(flowHistoryIndex) ?: return
        restoredSession = false
        playDramaFromFlow(prev)
    }

    // 从自动播放画布进入播放页时，把当前画布后续候选列表作为播放页的来源列表：
    // 播放页播完最后一季且无下一季时自动进入列表里的下一部作品。
    fun playInPlayerFromFlow(detail: SeriesDetail, episodeIndex: Int) {
        val anchor = flowHistory.getOrNull(flowHistoryIndex)?.seriesId
            ?.takeIf { it.isNotBlank() }
            ?: currentDrama?.seriesId
            ?: detail.seriesId
        PlayerPlayQueue.set({ flowHistory.toList() + flowPending.toList() }, anchor)
        onPlay(detail, episodeIndex)
    }

    fun playEpisodeInCanvas(detail: SeriesDetail, episode: Episode) {
        currentDetail = detail
        currentEpisodeIndex = episode.index
        savedPositionMs = 0L
        initialized = true
        scope.launch {
            val opened = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { TvPlayback.open(episode.vid, "auto") }.getOrNull()
            } ?: run {
                error = "播放加载失败，请稍后重试"
                return@launch
            }
            val old = TvPlayback.swapCurrent(opened)
            exoPlayer.setMediaSource(TvPlayback.mediaSource(opened))
            exoPlayer.prepare()
            PlaybackSettings.apply(exoPlayer)
            exoPlayer.playWhenReady = !searchOpenState.value
            runCatching { old?.close() }
        }
    }

    if (ownsPlayer) {
        PrefetchNextEpisodesEffect(exoPlayer, currentDetail, currentEpisodeIndex)
    }

    LaunchedEffect(category, currentDetail?.seriesId) {
        currentDetail?.seriesId?.takeIf { it.isNotBlank() }?.let { sid ->
            runCatching { ApiClient.getRelatedSeasons(sid) }
        }
    }

    // 当前剧集稳定展示 300ms 后上报官方曝光过滤统计；预取但未展示的卡片不计曝光。
    LaunchedEffect(category, currentDetail?.seriesId) {
        val sid = currentDetail?.seriesId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        delay(300)
        ApiClient.reportFlowImpression(category, sid)
    }

    LaunchedEffect(category, currentDetail?.seriesId, currentEpisodeIndex, ownsPlayer) {
        if (!ownsPlayer) return@LaunchedEffect
        val d = currentDetail ?: return@LaunchedEffect
        val maxIndex = d.episodes.maxOfOrNull { it.index } ?: return@LaunchedEffect
        if (currentEpisodeIndex < maxIndex) return@LaunchedEffect
        val related = runCatching { ApiClient.getRelatedSeasons(d.seriesId) }.getOrNull() ?: RelatedSeasonResult()
        val nextSeasonItem = findNextSeason(related, d.seriesId)
        if (nextSeasonItem != null) {
            val nextDetail = runCatching { ApiClient.getSeriesDetail(nextSeasonItem.seriesId) }.getOrNull()
            if (nextDetail != null) {
                cacheDetail(nextDetail)
                TvSeriesPrefetchCache.put(nextDetail)
                nextDetail.episodes.firstOrNull()?.vid?.takeIf { it.isNotBlank() }?.let { vid ->
                    runCatching { ApiClient.prefetchMedia(vid, "auto") }
                }
            }
            return@LaunchedEffect
        }
        val upcoming = findUpcomingNextSeason(related, d.seriesId)
        if (upcoming != null) {
            runCatching { ApiClient.getUpcomingPublishAt(upcoming.seriesId) }
            if (signedIn) runCatching { ApiClient.getReservations(false) }
        }
    }

    // 画布播放期间持续记录播放进度（本地内存 + 服务端），供上下滑动返回和首页后续刷到该剧时续播
    LaunchedEffect(category, currentDetail?.seriesId, currentEpisodeIndex) {
        val d = currentDetail ?: return@LaunchedEffect
        val epIdx = currentEpisodeIndex
        val ep = d.episodes.firstOrNull { it.index == epIdx } ?: return@LaunchedEffect
        while (isActive) {
            delay(3000)
            if (!ownsPlayerState.value) continue
            val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (posMs <= 0L) continue
            if (activeState.value) savedPositionMs = posMs
            canvasProgress[d.seriesId] = CanvasProgress(epIdx, posMs)
            flowUpdatedAt = System.currentTimeMillis()
            if (exoPlayer.isPlaying) {
                runCatching { com.hongguotv.core.AppLogReporter.onVideoPlay(d.seriesId, ep.vid, ep.index, "home") }
            }
            flowStore.saveProgress(category, flowScope, d.seriesId, epIdx, posMs)
            val durMs = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            runCatching {
                ApiClient.saveProgress(
                    seriesId = d.seriesId,
                    seriesTitle = d.title,
                    cover = d.cover,
                    episodeIndex = ep.index,
                    vid = ep.vid,
                    positionSec = posMs / 1000.0,
                    durationSec = durMs / 1000.0,
                    episodeCount = d.total,
                    autoFlow = true
                )
            }
            ApiClient.reportPresence(
                seriesId = d.seriesId,
                seriesTitle = d.title,
                episodeIndex = epIdx,
                episodeCount = d.total,
                playing = activeState.value && exoPlayer.isPlaying
            )
            delay(2000)
        }
    }

    // 照搬网页端 scheduleHomeFlowPrefetch：当前部 + 后续最多 5 部（历史回退项 + 待播队列）第一集交给服务端预取
    LaunchedEffect(category, currentDetail?.seriesId, flowHistoryIndex, flowPendingVersion, ownsPlayer) {
        if (!ownsPlayer) return@LaunchedEffect
        val currentId = currentDetail?.seriesId.orEmpty()
        if (currentId.isBlank()) return@LaunchedEffect
        val upcoming = mutableListOf<Drama>()
        val seen = mutableSetOf<String>()
        val historyAfter = flowHistory.drop((flowHistoryIndex + 1).coerceAtLeast(0))
        val historyIds = historyAfter.mapTo(mutableSetOf()) { it.seriesId }
        var fill = 0
        while (historyAfter.size + flowPending.size < HOME_FLOW_PREFETCH_UPCOMING && flowHasMore && fill < 4 && isActive) {
            fill++
            try {
                appendFlowPage()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // 预取失败不中断首页播放，等待下次内容变化再补拉
                break
            }
        }
        val pool = historyAfter + flowPending
        for (item in pool) {
            val id = item.seriesId
            if (id.isBlank() || id == currentId || !seen.add(id)) continue
            if (id !in historyIds && swipedStore.isSwiped(id)) continue
            upcoming.add(item)
            if (upcoming.size >= HOME_FLOW_PREFETCH_UPCOMING) break
        }
        val vids = mutableListOf<String>()
        val currentVid = preferredEpisodeVidOf(currentDetail)
        if (currentVid.isNotBlank()) vids.add(currentVid)
        var nextFlowDetail: SeriesDetail? = null
        if (upcoming.isNotEmpty()) {
            val details = coroutineScope {
                upcoming.map { item ->
                    async { runCatching { ApiClient.getSeriesDetail(item.seriesId, item) }.getOrNull() }
                }.awaitAll()
            }
            if (!isActive) return@LaunchedEffect
            for (detail in details) {
                if (detail != null) cacheDetail(detail)
                val vid = preferredEpisodeVidOf(detail)
                if (vid.isNotBlank() && vid !in vids) vids.add(vid)
            }
            nextFlowDetail = details.firstOrNull { it != null }
        }
        if (vids.isNotEmpty() && isActive) {
            ApiClient.prefetchHome(vids)
            // 真正预加载下一部第一部视频流，避免切换时等待模型/片源
            val nextVid = preferredEpisodeVidOf(nextFlowDetail)
            if (nextVid.isNotBlank()) runCatching { ApiClient.prefetchMedia(nextVid, "auto") }
        }
    }

    LaunchedEffect(searchOpen, paused, active, ownsPlayer) {
        if (ownsPlayer && (searchOpen || paused || !active)) {
            runCatching {
                exoPlayer.pause()
                exoPlayer.playWhenReady = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (restoreSnapshot != null) onRestoreConsumed()
    }

    // 离开自动播放（进入播放页/切换其他标签）时取消首页预取批次（对齐网页端 cancelHomeFlowPrefetch）
    DisposableEffect(Unit) {
        onDispose {
            ApiClient.cancelHomeFlowPrefetch()
        }
    }

    DisposableEffect(exoPlayer, category) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && ownsPlayerState.value) endedTick++
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            arrowHold.job?.cancel()
            arrowHold.job = null
            arrowHold.direction = 0
            exoPlayer.removeListener(listener)
        }
    }

    // 队列/当前剧/页码变化时持久化无限流状态，重新打开从当前位置继续
    LaunchedEffect(
        category, flowScope, flowHistoryIndex, flowPendingVersion, flowNextPage, flowHasMore,
        flowAllowSwiped, flowHistory.size, flowPending.size, currentDrama?.seriesId, currentDetail?.seriesId,
        currentEpisodeIndex
    ) {
        if (flowHistory.isNotEmpty()) persistFlowState()
    }

    // 只有当前持有播放器的自动播放标签才进行首次加载或恢复自己的播放会话；
    // 切到其他标签时这里不会销毁，切回来只需恢复进度继续播放，不重新拉取列表。
    LaunchedEffect(ownsPlayer) {
        restoreJob?.cancel()
        restoreToken++
        if (!ownsPlayer) return@LaunchedEffect
        // 首页无限流（真人/AI/推荐）播放进度记录超过 10 分钟未更新：删除并按新流重新加载
        if (initialized && flowUpdatedAt > 0L &&
            System.currentTimeMillis() - flowUpdatedAt > TvFlowStore.PROGRESS_TTL_MS
        ) {
            flowStore.clear(category, flowScope)
            flowHistory.clear()
            flowHistoryIndex = -1
            flowPending.clear()
            flowPendingVersion++
            flowSeenIds.clear()
            flowNextPage = 1
            flowHasMore = true
            flowAllowSwiped = false
            currentDrama = null
            currentDetail = null
            loading = true
            error = null
            restoredSession = false
            canvasProgress.clear()
            initialized = false
        }
        if (initialized) {
            restoreCurrentForOwner()
            return@LaunchedEffect
        }
        if (restoredSession) {
            initialized = true
            loading = false
            restoreSnapshot?.detail?.seriesId?.takeIf { it.isNotBlank() }?.let { flowSeenIds.add(it) }
            // 返回主页自动播放画布时自动恢复播放（即使刚在播放页暂停过）；搜索页打开时保持暂停
            if (!searchOpenState.value) {
                runCatching {
                    PlaybackSettings.apply(exoPlayer)
                    exoPlayer.playWhenReady = true
                    exoPlayer.play()
                }
            }
            persistFlowState()
            return@LaunchedEffect
        }
        // 冷启动恢复了上次无限流的当前剧：直接从上次剧集/进度继续，不重新从第 1 部拉取
        val restoredDramaNow = currentDrama
        if (restoredDramaNow != null && currentDetail == null) {
            loading = true
            error = null
            try {
                playDramaFromFlow(restoredDramaNow)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
            return@LaunchedEffect
        }
        runCatching { exoPlayer.stop() }
        loading = true
        error = null
        try {
            val first = takeNextFlowCandidate()
            if (first != null) {
                flowHistory.add(first)
                flowHistoryIndex = flowHistory.lastIndex
                persistFlowState()
                playDramaFromFlow(first)
            } else {
                error = "推荐加载失败，请稍后重试"
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    // 离开当前自动播放标签（任何其他标签）时暂停并记下播放位置；不释放、不重新加载。
    DisposableEffect(ownsPlayer) {
        onDispose {
            if (ownsPlayer) {
                captureCurrentPosition()
                persistFlowState()
                restoreToken++
                restoreJob?.cancel()
                restoreJob = null
            }
        }
    }

    // 从其他标签返回且仍是当前片源时，直接从暂停位置继续播放
    LaunchedEffect(active, paused, ownsPlayer, initialized) {
        if (!ownsPlayer || !active || paused || !initialized) return@LaunchedEffect
        val detail = currentDetail ?: return@LaunchedEffect
        val ep = detail.episodes.firstOrNull { it.index == currentEpisodeIndex } ?: return@LaunchedEffect
        val mediaId = exoPlayer.currentMediaItem?.mediaId.orEmpty()
        if (mediaId.startsWith("${ep.vid}#")) {
            runCatching {
                PlaybackSettings.apply(exoPlayer)
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            }
        }
    }

    LaunchedEffect(endedTick) {
        if (endedTick == 0 || !ownsPlayer) return@LaunchedEffect
        val detail = currentDetail ?: return@LaunchedEffect
        // 本集自然播完：清除该集续播进度；若是最后一集则让下次点进来重播最后一集
        TvLocalStore.clearEpisodeProgress(detail.seriesId, currentEpisodeIndex)
        val nextEpisode = detail.episodes.firstOrNull { it.index > currentEpisodeIndex }
        if (nextEpisode != null) {
            // 自动播放页放完一集：自动进入播放页，从下一集继续播放
            playInPlayerFromFlow(detail, nextEpisode.index)
            return@LaunchedEffect
        }
        canvasProgress.remove(detail.seriesId)
        // 当前季最后一集播完：已上线预约剧后台取消预约（失败保留并待重试）
        scope.launch { runCatching { ReservationCenter.cancelOnline(detail.seriesId) } }
        loadingDetail = true
        val related = runCatching { ApiClient.getRelatedSeasons(detail.seriesId) }.getOrNull() ?: RelatedSeasonResult()
        val nextSeasonItem = findNextSeason(related, detail.seriesId)
        val nextSeason = if (nextSeasonItem != null) {
            runCatching { ApiClient.getSeriesDetail(nextSeasonItem.seriesId) }.getOrNull()
        } else null
        val nextSeasonFirst = nextSeason?.episodes?.firstOrNull()
        loadingDetail = false
        if (nextSeason != null && nextSeasonFirst != null) {
            playInPlayerFromFlow(nextSeason, nextSeasonFirst.index)
            return@LaunchedEffect
        }
        // 下一季未上线且已登录：进入播放页并显示下一季预约弹窗（弹窗关闭后按队列进入下一部）
        val upcoming = findUpcomingNextSeason(related, detail.seriesId)
        if (upcoming != null && signedIn) {
            TvPendingUpcoming.set(detail, currentEpisodeIndex)
            playInPlayerFromFlow(detail, currentEpisodeIndex)
            return@LaunchedEffect
        }
        // 没有下一季时再自动播放流里的下一部其他作品
        flowMutex.withLock {
            try {
                playNextFlowSeries()
            } catch (e: Exception) {
                error = e.message ?: "切换短剧失败"
            }
        }
    }

    fun switchSeries(direction: Int) {
        scope.launch {
            flowMutex.withLock {
                try {
                    if (direction > 0) playNextFlowSeries() else playPrevFlowSeries()
                } catch (e: Exception) {
                    error = e.message ?: "切换短剧失败"
                }
            }
        }
    }

    fun releaseArrow(dir: Int) {
        val hold = arrowHold
        if (hold.direction != dir) return
        val wasFast = hold.fast
        hold.job?.cancel()
        hold.job = null
        hold.direction = 0
        hold.fast = false
        if (wasFast) {
            if (dir > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(PlaybackSettings.rateFloat()) }
            } else if (hold.wasPlaying) {
                runCatching { exoPlayer.play() }
            }
        } else {
            if (dir > 0) exoPlayer.seekTo(exoPlayer.currentPosition + 10_000)
            else exoPlayer.seekTo((exoPlayer.currentPosition - 10_000).coerceAtLeast(0))
        }
    }

    fun startArrowHold(dir: Int) {
        val hold = arrowHold
        if (hold.direction == dir) return
        if (hold.direction != 0) releaseArrow(hold.direction)
        hold.direction = dir
        hold.fast = false
        hold.job = scope.launch {
            delay(300)
            if (hold.direction != dir) return@launch
            hold.fast = true
            if (dir > 0) {
                exoPlayer.setPlaybackSpeed(3f)
                if (!exoPlayer.isPlaying) runCatching { exoPlayer.play() }
            } else {
                hold.wasPlaying = exoPlayer.isPlaying
                if (exoPlayer.isPlaying) exoPlayer.pause()
                while (isActive && hold.direction == -1) {
                    val next = (exoPlayer.currentPosition - 300).coerceAtLeast(0)
                    exoPlayer.seekTo(next)
                    if (next <= 0) break
                    delay(100)
                }
            }
        }
    }

    // 搜索页覆盖在主页上时，返回键必须交给搜索页关闭，不能被底层画布截走
    BackHandler(enabled = active && canvasFocused && !searchOpen) { onRequestTopBarFocus() }

    val rootModifier = if (active) {
        modifier
            .fillMaxSize()
            .onFocusChanged {
                canvasFocused = it.hasFocus
                onCanvasFocusChanged(it.hasFocus)
            }
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                val key = event.key
                if (key == Key.DirectionLeft || key == Key.DirectionRight) {
                    val dir = if (key == Key.DirectionLeft) -1 else 1
                    if (event.type == KeyEventType.KeyDown) {
                        startArrowHold(dir)
                        return@onPreviewKeyEvent true
                    }
                    if (event.type == KeyEventType.KeyUp) {
                        releaseArrow(dir)
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (key) {
                    Key.DirectionUp -> { switchSeries(-1); true }
                    Key.DirectionDown -> { switchSeries(1); true }
                    Key.DirectionCenter, Key.Enter -> {
                        val detail = currentDetail
                        if (detail != null) playInPlayerFromFlow(detail, currentEpisodeIndex)
                        true
                    }
                    Key.Spacebar, Key.MediaPlayPause -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        true
                    }
                    Key.Menu -> {
                        onRequestTopBarFocus()
                        true
                    }
                    else -> false
                }
            }
    } else {
        Modifier.fillMaxSize()
    }
    if (!active) {
        Box(modifier = rootModifier)
        return
    }
    Box(modifier = rootModifier) {
        if ((loading || loadingDetail) && currentDetail == null) {
            CenterState { CircularProgressIndicator(color = Accent) }
        }
        if (error != null && currentDetail == null) {
            CenterState {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(error ?: "", color = TextSub, fontSize = 15.sp)
                }
            }
        }

        val drama = currentDrama
        val detail = currentDetail
        if (DisplaySettings.showHomeEpisodeInfo) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, top = 96.dp)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x80FFFAF0))
                        .border(2.dp, Color(0x59FFFFFF), RoundedCornerShape(999.dp))
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        detail?.title ?: drama?.title ?: "加载中...",
                        color = Color(0xFF1C1F24),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val total = detail?.total ?: drama?.episodeCount ?: 0
                    Text(
                        if (total > 0) "第 $currentEpisodeIndex 集 / 共 $total 集" else "第 $currentEpisodeIndex 集",
                        color = Color(0xCC1C1F24),
                        fontSize = 20.sp
                    )
                }
                val badge = detail?.badge ?: drama?.badge
                if (!badge.isNullOrBlank()) {
                    BadgePill(
                        text = badge,
                        color = parseBadgeColor(detail?.badgeColor ?: drama?.badgeColor),
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }

        val intro = detail?.intro?.ifBlank { null } ?: drama?.description.orEmpty()
        if (intro.isNotBlank() && DisplaySettings.showHomeIntro) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 18.dp, bottom = 18.dp)
                    .widthIn(max = 328.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0x80FFFAF0))
                    .border(1.5.dp, Color(0x59FFFFFF), RoundedCornerShape(24.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp)
            ) {
                Text(
                    intro.chunked(15).joinToString("\n"),
                    color = Color(0xFF1C1F24),
                    fontSize = 18.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

private fun firstEpisodeVidOf(detail: SeriesDetail?): String {
    val episodes = detail?.episodes.orEmpty()
    val first = episodes.firstOrNull { it.index == 1 } ?: episodes.firstOrNull()
    return first?.vid.orEmpty()
}

private fun parseBadgeColor(value: String?): Color? {
    if (value.isNullOrBlank()) return null
    val raw = value.trim()
    if (!raw.startsWith("#")) return null
    return try {
        when (raw.length) {
            7 -> Color(android.graphics.Color.parseColor(raw))
            9 -> {
                val r = raw.substring(1, 3).toInt(16)
                val g = raw.substring(3, 5).toInt(16)
                val b = raw.substring(5, 7).toInt(16)
                val a = raw.substring(7, 9).toInt(16)
                if (a < 0x40) null else Color(r, g, b, a)
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}
