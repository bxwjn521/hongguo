package com.xiaobu.hongguo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class PlayerSidebar { NONE, COMMENTS, RELATED }

private data class ReplyState(
    val open: Boolean = false,
    val loading: Boolean = false,
    val items: List<CommentItem> = emptyList(),
    val nextCursor: String = "",
    val hasMore: Boolean = false
)

private val QUALITY_OPTIONS = listOf(
    "auto" to "自动",
    "1080p" to "1080p",
    "720p" to "720p",
    "540p" to "540p",
    "360p" to "360p"
)

private val SPEED_OPTIONS = listOf("0.75", "1.0", "1.25", "1.5", "2.0", "3.0")

private fun speedToLabel(speed: Float): String {
    val matched = SPEED_OPTIONS.firstOrNull { kotlin.math.abs(it.toFloat() - speed) < 0.01f }
    return matched ?: if (kotlin.math.abs(speed - 1f) < 0.01f) "1.0" else String.format(Locale.US, "%.2f", speed)
}

private fun qualityLabel(value: String): String =
    QUALITY_OPTIONS.firstOrNull { it.first == value }?.second ?: value

private fun formatPlayerTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private fun formatCommentDate(ms: Long): String {
    if (ms <= 0L) return ""
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
    }.getOrDefault("")
}

private fun parseDanmakuColor(value: String): Color {
    val text = value.trim()
    if (!text.startsWith("#")) return Color.White
    return runCatching {
        when (text.length) {
            7 -> Color(android.graphics.Color.parseColor(text))
            9 -> {
                val a = text.substring(1, 3).toInt(16)
                val r = text.substring(3, 5).toInt(16)
                val g = text.substring(5, 7).toInt(16)
                val b = text.substring(7, 9).toInt(16)
                Color(r, g, b, a)
            }
            else -> Color.White
        }
    }.getOrDefault(Color.White)
}

private fun estimateDanmakuWidthDp(text: String): Float {
    var width = 12f
    for (ch in text) {
        width += if (ch.code > 255) 18f else 9f
    }
    return width
}

@Composable
fun PlayerScreen(
    detail: SeriesDetail,
    initialEpisodeIndex: Int,
    exoPlayer: ExoPlayer,
    resumeExisting: Boolean = false,
    signedIn: Boolean = false,
    bandwidthMeter: BandwidthMeter? = null,
    onBack: (SeriesDetail, Int, Long, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var currentDetail by remember { mutableStateOf(detail) }
    var currentEpisodeIndex by remember { mutableIntStateOf(initialEpisodeIndex) }
    val episode = currentDetail.episodes.firstOrNull { it.index == currentEpisodeIndex }
        ?: currentDetail.episodes.firstOrNull()

    var favoriteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var favoriteBusy by remember { mutableStateOf(false) }
    var favoriteTouched by remember { mutableStateOf(false) }

    var controlsVisible by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var rootFocused by remember { mutableStateOf(false) }

    var isPlaying by remember { mutableStateOf(exoPlayer.isPlaying) }
    var isBuffering by remember { mutableStateOf(exoPlayer.playbackState == Player.STATE_BUFFERING) }
    var endedTick by remember { mutableIntStateOf(0) }
    var currentPositionMs by remember { mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember { mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L)) }
    var bufferedPositionMs by remember { mutableLongStateOf(exoPlayer.bufferedPosition.coerceAtLeast(0L)) }
    var videoWidth by remember { mutableIntStateOf(exoPlayer.videoSize.width) }
    var videoHeight by remember { mutableIntStateOf(exoPlayer.videoSize.height) }

    val playbackRateLabel = PlaybackSettings.playbackRateLabel
    var videoQuality by remember { mutableStateOf("auto") }
    var pendingSeekMs by remember {
        mutableLongStateOf(
            if (!resumeExisting &&
                detail.savedEpisodeIndex == initialEpisodeIndex &&
                detail.savedPositionSec > 0.0
            ) {
                (detail.savedPositionSec * 1000.0).toLong()
            } else {
                -1L
            }
        )
    }

    var episodePanelOpen by remember { mutableStateOf(false) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }
    var danmakuPanelOpen by remember { mutableStateOf(false) }
    var settingsPanelOpen by remember { mutableStateOf(false) }
    var sidebarMode by remember { mutableStateOf(PlayerSidebar.NONE) }
    var sidebarRefocusTick by remember { mutableIntStateOf(0) }
    var sidebarHasFocus by remember { mutableStateOf(false) }

    val danmakuEnabled = DanmakuSettings.enabled
    val danmakuRows = DanmakuSettings.rows
    val danmakuSpeed = DanmakuSettings.speed
    val danmakuOpacity = DanmakuSettings.opacity
    val showClock = DisplaySettings.showClock
    val showNetSpeed = DisplaySettings.showNetSpeed
    var danmakuItems by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var hotComments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
    var danmakuNotice by remember { mutableStateOf("") }
    var danmakuLoadedKey by remember { mutableStateOf("") }

    var comments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
    var commentsTotal by remember { mutableIntStateOf(0) }
    var commentCursor by remember { mutableStateOf("") }
    var commentHasMore by remember { mutableStateOf(false) }
    var commentsLoading by remember { mutableStateOf(false) }
    var commentError by remember { mutableStateOf<String?>(null) }
    val replyStates = remember { mutableStateMapOf<String, ReplyState>() }
    var commentsReplyFocused by remember { mutableStateOf(false) }
    var commentsReplyBackTick by remember { mutableIntStateOf(0) }

    var relatedItems by remember { mutableStateOf<List<RelatedSeason>>(emptyList()) }
    var relatedLoading by remember { mutableStateOf(false) }
    var relatedError by remember { mutableStateOf<String?>(null) }
    var reservedSeriesIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reservationBusyId by remember { mutableStateOf("") }

    var clockText by remember { mutableStateOf("") }
    var netSpeedMb by remember { mutableStateOf(0.0) }

    var osdText by remember { mutableStateOf("") }
    var episodeSwitchHint by remember { mutableStateOf("") }
    var relatedSwitchHint by remember { mutableStateOf("") }
    var relatedSwitchHintKey by remember { mutableIntStateOf(0) }
    var fastHoldHint by remember { mutableStateOf("") }
    var arrowHoldDirection by remember { mutableIntStateOf(0) }
    var arrowHoldFast by remember { mutableStateOf(false) }
    var arrowHoldJob by remember { mutableStateOf<Job?>(null) }
    var arrowHoldWasPlaying by remember { mutableStateOf(true) }

    val rootFocus = remember { FocusRequester() }
    val prevFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    val favoriteFocus = remember { FocusRequester() }
    val episodeFocus = remember { FocusRequester() }
    val speedFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val danmakuFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val commentsFocus = remember { FocusRequester() }
    val relatedFocus = remember { FocusRequester() }
    val episodeOptionFocus = remember { mutableMapOf<Int, FocusRequester>() }
    val speedOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val qualityOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val danmakuOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val settingsOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val commentItemFocus = remember { mutableMapOf<String, FocusRequester>() }
    val relatedItemFocus = remember { mutableMapOf<String, FocusRequester>() }
    val episodeGridState = rememberLazyGridState()
    var settingsAnchorX by remember { mutableIntStateOf(0) }
    var speedAnchorX by remember { mutableIntStateOf(0) }
    var qualityAnchorX by remember { mutableIntStateOf(0) }
    var danmakuAnchorX by remember { mutableIntStateOf(0) }

    fun focusAfter(requester: FocusRequester, delayMs: Long = 100) {
        scope.launch {
            delay(delayMs)
            repeat(12) {
                val ok = runCatching { requester.requestFocus() }.getOrDefault(false)
                if (ok) return@launch
                delay(70)
            }
        }
    }

    fun togglePlay() {
        interactionTick++
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun cancelArrowHold(restore: Boolean = true) {
        arrowHoldJob?.cancel()
        arrowHoldJob = null
        if (restore && arrowHoldFast) {
            if (arrowHoldDirection > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(PlaybackSettings.rateFloat()) }
            } else if (arrowHoldDirection < 0 && arrowHoldWasPlaying) {
                runCatching { exoPlayer.play() }
            }
        }
        arrowHoldDirection = 0
        arrowHoldFast = false
        fastHoldHint = ""
    }

    fun releaseArrow(dir: Int) {
        if (arrowHoldDirection != dir) return
        val wasFast = arrowHoldFast
        arrowHoldJob?.cancel()
        arrowHoldJob = null
        if (wasFast) {
            if (dir > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(PlaybackSettings.rateFloat()) }
            } else if (arrowHoldWasPlaying) {
                runCatching { exoPlayer.play() }
            }
        } else {
            if (dir > 0) {
                runCatching { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) }
                episodeSwitchHint = ""
                osdText = "快进 10 秒"
            } else {
                runCatching { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) }
                episodeSwitchHint = ""
                osdText = "快退 10 秒"
            }
        }
        arrowHoldDirection = 0
        arrowHoldFast = false
        fastHoldHint = ""
    }

    fun startArrowHold(dir: Int) {
        if (arrowHoldDirection == dir) return
        if (arrowHoldDirection != 0) releaseArrow(arrowHoldDirection)
        arrowHoldDirection = dir
        arrowHoldFast = false
        arrowHoldJob = scope.launch {
            delay(300)
            if (arrowHoldDirection != dir) return@launch
            arrowHoldFast = true
            if (dir > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(3f) }
                if (!exoPlayer.isPlaying) runCatching { exoPlayer.play() }
                episodeSwitchHint = ""
                fastHoldHint = "3 倍速快放 · 松开恢复"
            } else {
                arrowHoldWasPlaying = exoPlayer.isPlaying
                if (exoPlayer.isPlaying) runCatching { exoPlayer.pause() }
                episodeSwitchHint = ""
                fastHoldHint = "3 倍速快退 · 松开恢复"
                while (isActive && arrowHoldDirection == -1) {
                    val next = (exoPlayer.currentPosition - 300L).coerceAtLeast(0L)
                    runCatching { exoPlayer.seekTo(next) }
                    if (next <= 0L) break
                    delay(100)
                }
            }
        }
    }

    fun showControls(focusDefault: Boolean = true) {
        if (arrowHoldDirection != 0) cancelArrowHold(true)
        controlsVisible = true
        interactionTick++
        if (focusDefault) focusAfter(playPauseFocus, 120)
    }

    fun closePlayer() {
        onBack(
            currentDetail,
            currentEpisodeIndex,
            exoPlayer.currentPosition.coerceAtLeast(0L),
            exoPlayer.playWhenReady
        )
    }

    fun handleBack() {
        if (arrowHoldDirection != 0) cancelArrowHold(true)
        when {
            danmakuPanelOpen -> {
                danmakuPanelOpen = false
                focusAfter(danmakuFocus)
            }
            settingsPanelOpen -> {
                settingsPanelOpen = false
                focusAfter(settingsFocus)
            }
            qualityMenuOpen -> {
                qualityMenuOpen = false
                focusAfter(qualityFocus)
            }
            speedMenuOpen -> {
                speedMenuOpen = false
                focusAfter(speedFocus)
            }
            episodePanelOpen -> {
                episodePanelOpen = false
                focusAfter(episodeFocus)
            }
            sidebarMode != PlayerSidebar.NONE -> {
                val target = if (sidebarMode == PlayerSidebar.COMMENTS) commentsFocus else relatedFocus
                sidebarMode = PlayerSidebar.NONE
                sidebarHasFocus = false
                commentsReplyFocused = false
                // 关闭评论/相关剧集侧边栏后返回到进度条控制栏
                controlsVisible = true
                interactionTick++
                focusAfter(target)
            }
            !controlsVisible -> showControls()
            else -> closePlayer()
        }
    }

    fun showEpisodeSwitchHint(detail: SeriesDetail, index: Int) {
        val total = detail.total.takeIf { it > 0 } ?: detail.episodes.size
        episodeSwitchHint = "${index}集/${total}集"
        osdText = ""
    }

    fun playPreviousEpisode() {
        val prev = currentDetail.episodes.lastOrNull { it.index < currentEpisodeIndex }
        if (prev != null) {
            currentEpisodeIndex = prev.index
            showEpisodeSwitchHint(currentDetail, prev.index)
        }
    }

    fun playNextEpisode() {
        val next = currentDetail.episodes.firstOrNull { it.index > currentEpisodeIndex }
        if (next != null) {
            currentEpisodeIndex = next.index
            showEpisodeSwitchHint(currentDetail, next.index)
            return
        }
        scope.launch {
            val nextSeason = runCatching { resolveNextSeasonDetail(currentDetail) }.getOrNull()
            val first = nextSeason?.episodes?.firstOrNull()
            if (nextSeason != null && first != null) {
                currentDetail = nextSeason
                currentEpisodeIndex = first.index
                showEpisodeSwitchHint(nextSeason, first.index)
            }
        }
    }

    fun toggleFavoriteCurrent() {
        if (favoriteBusy) return
        val seriesId = currentDetail.seriesId
        if (seriesId.isBlank()) return
        if (!signedIn) {
            episodeSwitchHint = ""
            osdText = "请先登录红果账号"
            return
        }
        favoriteTouched = true
        val target = seriesId !in favoriteIds
        // 先立即更新界面，再后台提交服务端；失败则回滚
        favoriteIds = if (target) favoriteIds + seriesId else favoriteIds - seriesId
        episodeSwitchHint = ""
        osdText = if (target) "已收藏" else "已取消收藏"
        favoriteBusy = true
        scope.launch {
            val result = runCatching { ApiClient.toggleAccountFavorite(seriesId, target) }
            favoriteBusy = false
            result.onSuccess { actual ->
                favoriteIds = if (actual) favoriteIds + seriesId else favoriteIds - seriesId
            }.onFailure { err ->
                favoriteIds = if (target) favoriteIds - seriesId else favoriteIds + seriesId
                episodeSwitchHint = ""
                osdText = err.message ?: "收藏保存失败"
            }
        }
    }

    fun selectQuality(quality: String) {
        qualityMenuOpen = false
        if (quality != videoQuality) {
            pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            videoQuality = quality
        }
        focusAfter(qualityFocus)
    }

    fun selectSpeed(rate: String) {
        speedMenuOpen = false
        PlaybackSettings.setRate(rate)
        focusAfter(speedFocus)
    }

    fun loadMoreComments() {
        if (commentsLoading || !commentHasMore) return
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        val cursor = commentCursor
        if (seriesId.isBlank() || vid.isBlank()) return
        scope.launch {
            commentsLoading = true
            runCatching { ApiClient.getComments(seriesId, vid, cursor, 30) }
                .onSuccess { page ->
                    comments = (comments + page.items).distinctBy { it.commentId }
                    commentCursor = page.nextCursor
                    commentHasMore = page.hasMore && page.nextCursor.isNotBlank()
                }
                .onFailure { commentError = it.message ?: "加载更多失败" }
            commentsLoading = false
        }
    }

    fun toggleReplies(comment: CommentItem) {
        val id = comment.commentId
        if (id.isBlank()) return
        val existing = replyStates[id]
        if (existing?.open == true) {
            replyStates[id] = existing.copy(open = false)
            return
        }
        if (existing != null && existing.items.isNotEmpty()) {
            replyStates[id] = existing.copy(open = true)
            return
        }
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        replyStates[id] = ReplyState(open = true, loading = true)
        scope.launch {
            val page = runCatching { ApiClient.getCommentReplies(seriesId, vid, id, "", 20) }.getOrNull()
            val current = replyStates[id] ?: ReplyState(open = true)
            replyStates[id] = if (page != null) {
                ReplyState(
                    open = true,
                    loading = false,
                    items = page.items,
                    nextCursor = page.nextCursor,
                    hasMore = page.hasMore && page.nextCursor.isNotBlank()
                )
            } else {
                current.copy(loading = false)
            }
        }
    }

    fun loadMoreReplies(comment: CommentItem) {
        val id = comment.commentId
        val existing = replyStates[id] ?: return
        if (existing.loading || !existing.hasMore) return
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        replyStates[id] = existing.copy(loading = true)
        scope.launch {
            val page = runCatching {
                ApiClient.getCommentReplies(seriesId, vid, id, existing.nextCursor, 20)
            }.getOrNull()
            val current = replyStates[id] ?: existing
            replyStates[id] = if (page != null) {
                current.copy(
                    loading = false,
                    items = (current.items + page.items).distinctBy { it.commentId },
                    nextCursor = page.nextCursor,
                    hasMore = page.hasMore && page.nextCursor.isNotBlank()
                )
            } else {
                current.copy(loading = false)
            }
        }
    }

    fun toggleRelatedReservation(item: RelatedSeason) {
        val id = item.seriesId.trim()
        if (id.isBlank() || reservationBusyId.isNotBlank()) return
        if (!signedIn) {
            episodeSwitchHint = ""
            osdText = "请先登录红果账号"
            return
        }
        reservationBusyId = id
        val target = id !in reservedSeriesIds
        // 立即更新卡片预约状态，后台提交，失败回滚
        reservedSeriesIds = if (target) reservedSeriesIds + id else reservedSeriesIds - id
        episodeSwitchHint = ""
        osdText = if (target) "预约成功" else "已取消预约"
        scope.launch {
            val result = runCatching { ApiClient.toggleReservation(id, target) }
            reservationBusyId = ""
            result.onSuccess { actual ->
                reservedSeriesIds = if (actual) reservedSeriesIds + id else reservedSeriesIds - id
            }.onFailure { err ->
                reservedSeriesIds = if (target) reservedSeriesIds - id else reservedSeriesIds + id
                episodeSwitchHint = ""
                osdText = err.message ?: "预约操作失败"
            }
        }
    }

    fun openRelated(item: RelatedSeason) {
        val id = item.seriesId.trim()
        if (id.isBlank() || id == currentDetail.seriesId) return
        if (item.upcoming) {
            toggleRelatedReservation(item)
            return
        }
        scope.launch {
            val newDetail = runCatching { ApiClient.getSeriesDetail(id) }.getOrNull() ?: return@launch
            val savedIndex = newDetail.savedEpisodeIndex
            val target = newDetail.episodes.firstOrNull { it.index == savedIndex }
                ?: newDetail.episodes.firstOrNull()
                ?: return@launch
            val savedPosMs = if (target.index == savedIndex && newDetail.savedPositionSec > 0.0) {
                (newDetail.savedPositionSec * 1000.0).toLong()
            } else {
                -1L
            }
            // 选中相关剧集立即在左侧播放；保留相关剧集侧边栏不关闭，焦点留在原卡片
            pendingSeekMs = savedPosMs
            currentDetail = newDetail
            currentEpisodeIndex = target.index
            val total = newDetail.total.takeIf { it > 0 } ?: newDetail.episodes.size
            episodeSwitchHint = ""
            osdText = ""
            relatedSwitchHint = "第 ${target.index} 集 / 共 $total 集"
            relatedSwitchHintKey++
        }
    }

    fun toggleSidebar(mode: PlayerSidebar, fallbackFocus: FocusRequester) {
        episodePanelOpen = false
        speedMenuOpen = false
        qualityMenuOpen = false
        danmakuPanelOpen = false
        settingsPanelOpen = false
        commentsReplyFocused = false
        if (sidebarMode == mode) {
            sidebarMode = PlayerSidebar.NONE
            sidebarHasFocus = false
            controlsVisible = true
            interactionTick++
            focusAfter(fallbackFocus)
        } else {
            sidebarMode = mode
            sidebarHasFocus = false
            // 打开评论或相关剧集时隐藏进度条/控制层
            controlsVisible = false
        }
        interactionTick++
    }

    BackHandler { handleBack() }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) endedTick++
                isBuffering = playbackState == Player.STATE_BUFFERING
                isPlaying = exoPlayer.isPlaying
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                // 倍速由全局 PlaybackSettings 管理；长按 3 倍速等临时速度不覆盖全局设置
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val width = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                if (width > 0 && videoSize.height > 0) {
                    videoWidth = width
                    videoHeight = videoSize.height
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            arrowHoldJob?.cancel()
            arrowHoldJob = null
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(osdText) {
        if (osdText.isNotBlank()) {
            delay(1600)
            osdText = ""
        }
    }

    LaunchedEffect(episodeSwitchHint) {
        val hint = episodeSwitchHint
        if (hint.isNotBlank()) {
            delay(1800)
            if (episodeSwitchHint == hint) episodeSwitchHint = ""
        }
    }

    LaunchedEffect(relatedSwitchHintKey) {
        if (relatedSwitchHintKey == 0) return@LaunchedEffect
        delay(3000)
        if (relatedSwitchHint.isNotBlank()) relatedSwitchHint = ""
    }

    LaunchedEffect(signedIn) {
        favoriteTouched = false
        if (!signedIn) {
            favoriteIds = emptySet()
            return@LaunchedEffect
        }
        val list = runCatching { ApiClient.getAccountFavorites() }.getOrNull()
        if (list != null && !favoriteTouched) {
            favoriteIds = list.map { it.seriesId }.toSet()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (isActive) {
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            val size = exoPlayer.videoSize
            if (size.width > 0 && size.height > 0) {
                val width = (size.width * size.pixelWidthHeightRatio).toInt()
                if (width > 0) {
                    videoWidth = width
                    videoHeight = size.height
                }
            }
            delay(300)
        }
    }

    LaunchedEffect(Unit) {
        val tracker = bandwidthMeter as? TrackingBandwidthMeter
        val samples = ArrayDeque<Pair<Long, Long>>()
        while (isActive) {
            clockText = runCatching { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()) }.getOrDefault("")
            if (tracker != null) {
                // 用真实收到的字节数按约 3 秒滑动窗口计算速度，避免分片突发导致虚高
                val nowNs = System.nanoTime()
                val bytes = tracker.totalBytesReceived
                samples.addLast(nowNs to bytes)
                while (samples.size > 2 && nowNs - samples.first().first > 3_000_000_000L) {
                    samples.removeFirst()
                }
                if (samples.size >= 2) {
                    val (startNs, startBytes) = samples.first()
                    val elapsedSec = (nowNs - startNs) / 1_000_000_000.0
                    val deltaBytes = (bytes - startBytes).coerceAtLeast(0L)
                    netSpeedMb = if (elapsedSec > 0.5) {
                        deltaBytes / elapsedSec / 1024.0 / 1024.0
                    } else {
                        0.0
                    }
                } else {
                    netSpeedMb = 0.0
                }
            } else {
                val bits = runCatching { bandwidthMeter?.bitrateEstimate ?: 0L }.getOrDefault(0L)
                netSpeedMb = if (bits > 0L) bits / 8.0 / 1024.0 / 1024.0 else 0.0
            }
            delay(500)
        }
    }

    LaunchedEffect(endedTick) {
        if (endedTick == 0) return@LaunchedEffect
        // 评论界面打开时本集循环播放，不自动切换下一集
        if (sidebarMode == PlayerSidebar.COMMENTS) {
            runCatching { exoPlayer.seekTo(0L) }
            runCatching { exoPlayer.play() }
            return@LaunchedEffect
        }
        val detailNow = currentDetail
        val nextEpisode = detailNow.episodes.firstOrNull { it.index > currentEpisodeIndex }
        if (nextEpisode != null) {
            currentEpisodeIndex = nextEpisode.index
            return@LaunchedEffect
        }
        val nextSeason = runCatching { resolveNextSeasonDetail(detailNow) }.getOrNull()
        val firstEpisode = nextSeason?.episodes?.firstOrNull()
        if (nextSeason != null && firstEpisode != null) {
            currentDetail = nextSeason
            currentEpisodeIndex = firstEpisode.index
        }
    }

    LaunchedEffect(episode?.vid, videoQuality) {
        if (episode == null) return@LaunchedEffect
        val detailNow = currentDetail
        val nextEpisode = detailNow.episodes.firstOrNull { it.index == episode.index + 1 }
        val targetUrl = ApiClient.streamUrl(
            episode.vid,
            nextVid = if (!resumeExisting) nextEpisode?.vid else null,
            quality = videoQuality
        )
        val currentUri = exoPlayer.currentMediaItem?.localConfiguration?.uri?.toString()
        val sameMedia = resumeExisting && pendingSeekMs < 0L && currentUri == targetUrl
        if (!sameMedia) {
            val startPositionMs = pendingSeekMs
            pendingSeekMs = -1L
            if (startPositionMs >= 0L) {
                exoPlayer.setMediaItem(MediaItem.fromUri(targetUrl), startPositionMs)
            } else {
                exoPlayer.setMediaItem(MediaItem.fromUri(targetUrl))
            }
            exoPlayer.prepare()
            PlaybackSettings.apply(exoPlayer)
            exoPlayer.playWhenReady = true
        }
        while (true) {
            val positionSec = exoPlayer.currentPosition.coerceAtLeast(0L).toDouble() / 1000.0
            val durationSec = exoPlayer.duration.takeIf { it > 0L }?.toDouble()?.div(1000.0) ?: 0.0
            runCatching {
                ApiClient.saveProgress(
                    seriesId = detailNow.seriesId,
                    seriesTitle = detailNow.title,
                    cover = detailNow.cover,
                    episodeIndex = episode.index,
                    vid = episode.vid,
                    positionSec = positionSec,
                    durationSec = durationSec
                )
            }
            delay(5000)
        }
    }

    PrefetchNextEpisodesEffect(exoPlayer, currentDetail, currentEpisodeIndex)

    LaunchedEffect(danmakuEnabled, currentDetail.seriesId, episode?.vid) {
        val vid = episode?.vid.orEmpty()
        val seriesId = currentDetail.seriesId
        if (!danmakuEnabled || seriesId.isBlank() || vid.isBlank()) return@LaunchedEffect
        val key = "$seriesId:$vid"
        if (danmakuLoadedKey == key) return@LaunchedEffect
        danmakuLoadedKey = key
        danmakuNotice = ""
        danmakuItems = emptyList()
        val result = runCatching { ApiClient.getDanmaku(seriesId, vid) }.getOrNull()
        if (currentDetail.seriesId == seriesId && episode?.vid == vid) {
            danmakuItems = result?.items.orEmpty()
            danmakuNotice = result?.notice.orEmpty()
        }
    }

    // 参考网页端：本集热度高的评论也作为弹幕补充到弹幕池（按点赞数与时间排序，均匀铺到整集时长）
    LaunchedEffect(currentDetail.seriesId, episode?.vid) {
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        hotComments = emptyList()
        if (seriesId.isBlank() || vid.isBlank()) return@LaunchedEffect
        val page = runCatching { ApiClient.getComments(seriesId, vid, "", 30) }.getOrNull()
        if (currentDetail.seriesId == seriesId && episode?.vid == vid) {
            hotComments = page?.items.orEmpty()
        }
    }

    val commentDanmakuItems = remember(hotComments, durationMs) {
        buildCommentDanmakuItems(hotComments, durationMs / 1000.0)
    }
    val danmakuPool = remember(danmakuItems, commentDanmakuItems) {
        (danmakuItems + commentDanmakuItems).sortedBy { it.time }
    }

    LaunchedEffect(sidebarMode, currentDetail.seriesId, episode?.vid) {
        if (sidebarMode != PlayerSidebar.COMMENTS) return@LaunchedEffect
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        comments = emptyList()
        commentsTotal = 0
        commentCursor = ""
        commentHasMore = false
        commentError = null
        replyStates.clear()
        if (seriesId.isBlank() || vid.isBlank()) {
            commentError = "暂无评论"
            return@LaunchedEffect
        }
        commentsLoading = true
        runCatching { ApiClient.getComments(seriesId, vid, "", 30) }
            .onSuccess { page ->
                comments = page.items
                commentsTotal = page.total
                commentCursor = page.nextCursor
                commentHasMore = page.hasMore && page.nextCursor.isNotBlank()
            }
            .onFailure { commentError = it.message ?: "评论加载失败" }
        commentsLoading = false
    }

    LaunchedEffect(sidebarMode) {
        if (sidebarMode != PlayerSidebar.RELATED) return@LaunchedEffect
        val detailSnap = currentDetail
        val self = RelatedSeason(
            seriesId = detailSnap.seriesId,
            title = detailSnap.title,
            cover = detailSnap.cover,
            episodeCount = detailSnap.total,
            seasonIndex = 0,
            seasonLabel = "",
            upcoming = false
        )
        relatedItems = listOf(self)
        relatedLoading = true
        relatedError = null
        if (signedIn) {
            scope.launch {
                val list = runCatching { ApiClient.getReservations(false) }.getOrNull()
                if (list != null && sidebarMode == PlayerSidebar.RELATED) {
                    reservedSeriesIds = list.map { it.seriesId }.toSet()
                }
            }
        } else {
            reservedSeriesIds = emptySet()
        }
        val result = runCatching { ApiClient.getRelatedSeasons(detailSnap.seriesId) }
        if (sidebarMode == PlayerSidebar.RELATED) {
            result.onSuccess { list ->
                relatedItems = listOf(self) + list.filter { it.seriesId != self.seriesId }
            }.onFailure { relatedError = it.message }
            relatedLoading = false
        }
    }

    LaunchedEffect(Unit) {
        PlaybackSettings.apply(exoPlayer)
        runCatching { rootFocus.requestFocus() }
    }

    LaunchedEffect(controlsVisible, interactionTick, episodePanelOpen, speedMenuOpen, qualityMenuOpen, danmakuPanelOpen, settingsPanelOpen, sidebarMode) {
        if (controlsVisible && !episodePanelOpen && !speedMenuOpen && !qualityMenuOpen
            && !danmakuPanelOpen && !settingsPanelOpen && sidebarMode == PlayerSidebar.NONE) {
            delay(6000)
            controlsVisible = false
            runCatching { rootFocus.requestFocus() }
        }
    }

    LaunchedEffect(episodePanelOpen, currentEpisodeIndex) {
        if (episodePanelOpen) {
            val episodes = currentDetail.episodes
            val targetPos = episodes.indexOfFirst { it.index == currentEpisodeIndex }.takeIf { it >= 0 } ?: 0
            val targetIndex = episodes.getOrNull(targetPos)?.index ?: currentEpisodeIndex
            delay(80)
            val rowStart = (targetPos / 10) * 10
            runCatching { episodeGridState.scrollToItem(rowStart) }
            delay(70)
            val requester = episodeOptionFocus.getOrPut(targetIndex) { FocusRequester() }
            repeat(10) {
                if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
                delay(60)
            }
        }
    }

    LaunchedEffect(speedMenuOpen) {
        if (speedMenuOpen) {
            delay(100)
            runCatching { speedOptionFocus.getOrPut(playbackRateLabel) { FocusRequester() }.requestFocus() }
        }
    }

    LaunchedEffect(qualityMenuOpen) {
        if (qualityMenuOpen) {
            delay(100)
            runCatching { qualityOptionFocus.getOrPut(videoQuality) { FocusRequester() }.requestFocus() }
        }
    }

    LaunchedEffect(danmakuPanelOpen) {
        if (danmakuPanelOpen) {
            delay(100)
            runCatching { danmakuOptionFocus.getOrPut("toggle") { FocusRequester() }.requestFocus() }
        }
    }

    LaunchedEffect(settingsPanelOpen) {
        if (settingsPanelOpen) {
            delay(100)
            runCatching { settingsOptionFocus.getOrPut("clockToggle") { FocusRequester() }.requestFocus() }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onFocusChanged { rootFocused = it.isFocused }
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val key = event.key
                if (key == Key.Back) {
                    if (event.type == KeyEventType.KeyDown) {
                        if (sidebarMode == PlayerSidebar.COMMENTS && commentsReplyFocused) {
                            commentsReplyBackTick++
                        } else {
                            handleBack()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyUp) {
                    if ((key == Key.DirectionLeft || key == Key.DirectionRight)
                        && !controlsVisible && sidebarMode == PlayerSidebar.NONE
                        && arrowHoldDirection != 0) {
                        val dir = if (key == Key.DirectionLeft) -1 else 1
                        if (dir == arrowHoldDirection) {
                            releaseArrow(dir)
                            return@onPreviewKeyEvent true
                        }
                    }
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interactionTick++
                when (key) {
                    Key.MediaPlayPause -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        true
                    }
                    else -> {
                        if (sidebarMode != PlayerSidebar.NONE && !sidebarHasFocus) {
                            // 侧边栏打开期间焦点必须留在侧边栏内
                            when (event.key) {
                                Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                                    sidebarRefocusTick++
                                    true
                                }
                                Key.DirectionCenter, Key.Enter, Key.Spacebar -> true
                                else -> false
                            }
                        } else if (!controlsVisible && sidebarMode == PlayerSidebar.NONE) {
                            when (key) {
                                Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    true
                                }
                                Key.DirectionLeft -> {
                                    startArrowHold(-1)
                                    true
                                }
                                Key.DirectionRight -> {
                                    startArrowHold(1)
                                    true
                                }
                                Key.DirectionUp -> {
                                    playPreviousEpisode()
                                    true
                                }
                                Key.DirectionDown -> {
                                    playNextEpisode()
                                    true
                                }
                                else -> false
                            }
                        } else if (rootFocused) {
                            when (event.key) {
                                Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                    togglePlay()
                                    true
                                }
                                Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                                    if (sidebarMode == PlayerSidebar.NONE) {
                                        when {
                                            episodePanelOpen -> {
                                                val targetIndex = currentDetail.episodes
                                                    .firstOrNull { it.index == currentEpisodeIndex }?.index
                                                    ?: currentDetail.episodes.firstOrNull()?.index
                                                    ?: currentEpisodeIndex
                                                focusAfter(
                                                    episodeOptionFocus.getOrPut(targetIndex) { FocusRequester() },
                                                    40
                                                )
                                            }
                                            speedMenuOpen -> focusAfter(
                                                speedOptionFocus.getOrPut(playbackRateLabel) { FocusRequester() },
                                                40
                                            )
                                            qualityMenuOpen -> focusAfter(
                                                qualityOptionFocus.getOrPut(videoQuality) { FocusRequester() },
                                                40
                                            )
                                            danmakuPanelOpen -> focusAfter(
                                                danmakuOptionFocus.getOrPut("toggle") { FocusRequester() },
                                                40
                                            )
                                            settingsPanelOpen -> focusAfter(
                                                settingsOptionFocus.getOrPut("clockToggle") { FocusRequester() },
                                                40
                                            )
                                            else -> focusAfter(playPauseFocus, 40)
                                        }
                                    } else {
                                        sidebarRefocusTick++
                                    }
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }
                }
            }
    ) {
        val uiScale = playerUiScale()
        val sidebarOpen = sidebarMode != PlayerSidebar.NONE
        val sidebarWidth = 430.dp
        val videoAreaWidth = if (sidebarOpen) (maxWidth - sidebarWidth).coerceAtLeast(360.dp) else maxWidth
        val compactControls = sidebarOpen
        val controlGap = (if (compactControls) 4f else 8f).let { it * uiScale }.dp
        val controlFontSize = if (compactControls) 11 else 14
        val controlHPad = if (compactControls) 6 else 14
        val controlVPad = if (compactControls) 7 else 8
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(videoAreaWidth)
                .fillMaxHeight()
        ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                }
            },
            update = { view -> view.player = exoPlayer },
            modifier = Modifier.fillMaxSize()
        )

        if (danmakuEnabled && danmakuRows > 0) {
            DanmakuOverlay(
                exoPlayer = exoPlayer,
                items = danmakuPool,
                rows = danmakuRows,
                speed = danmakuSpeed,
                opacity = danmakuOpacity,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 52.dp)
            )
        }

        if (!isPlaying && !isBuffering) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x73000000))
                    .pointerInput(Unit) {
                        detectTapGestures {
                            togglePlay()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▶",
                    color = Color.White,
                    fontSize = 76.sp,
                    style = TextStyle(
                        shadow = Shadow(Color(0xAA000000), Offset(0f, 3f), 8f)
                    )
                )
            }
        }

        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(
                        horizontal = ((if (compactControls) 20f else 40f) * uiScale).dp,
                        vertical = (18f * uiScale).dp
                    )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy((2f * uiScale).dp)
                ) {
                    Text(
                        text = "第 ${episode?.index ?: currentEpisodeIndex} 集 / 共 ${currentDetail.total} 集",
                        color = Color.White,
                        fontSize = (24f * uiScale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = currentDetail.title,
                        color = Color.White,
                        fontSize = (28f * uiScale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height((6f * uiScale).dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((16f * uiScale).dp)
                ) {
                    val playStateText = when {
                        isBuffering -> "缓冲中"
                        isPlaying -> "播放中"
                        else -> "已暂停"
                    }
                    Text(playStateText, color = Color.White, fontSize = (14f * uiScale).sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${formatPlayerTime(currentPositionMs)} / ${formatPlayerTime(durationMs)}",
                        color = Color(0xFFE5E7EB),
                        fontSize = (14f * uiScale).sp
                    )
                    Text(
                        if (videoWidth > 0 && videoHeight > 0) "${videoWidth}×${videoHeight}" else "分辨率 --",
                        color = Color(0xFFE5E7EB),
                        fontSize = (14f * uiScale).sp
                    )
                    Text("${playbackRateLabel}X", color = Color(0xFFE5E7EB), fontSize = (14f * uiScale).sp)
                }
                Spacer(Modifier.height((8f * uiScale).dp))
                PlayerProgressBar(
                    positionMs = currentPositionMs,
                    bufferedMs = bufferedPositionMs,
                    durationMs = durationMs,
                    scale = uiScale
                )
                Spacer(Modifier.height((10f * uiScale).dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 开始/暂停图标在最左边，紧跟上一集/下一集
                        PlayerPlayPauseButton(
                            isPlaying = isPlaying,
                            modifier = Modifier.focusRequester(playPauseFocus),
                            compact = compactControls,
                            onClick = { togglePlay() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "上一集",
                            modifier = Modifier.focusRequester(prevFocus),
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { playPreviousEpisode() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "下一集",
                            modifier = Modifier.focusRequester(nextFocus),
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { playNextEpisode() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerFavoriteButton(
                            favorited = currentDetail.seriesId in favoriteIds,
                            modifier = Modifier.focusRequester(favoriteFocus),
                            compact = compactControls,
                            onClick = { toggleFavoriteCurrent() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "设置",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    settingsAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(settingsFocus),
                            selected = settingsPanelOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !settingsPanelOpen
                                settingsPanelOpen = open
                                episodePanelOpen = false
                                speedMenuOpen = false
                                qualityMenuOpen = false
                                danmakuPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(settingsFocus)
                            }
                        )
                        Spacer(Modifier.weight(1f))
                        PlayerControlButton(
                            label = "选集",
                            modifier = Modifier.focusRequester(episodeFocus),
                            selected = episodePanelOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !episodePanelOpen
                                episodePanelOpen = open
                                speedMenuOpen = false
                                qualityMenuOpen = false
                                danmakuPanelOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(episodeFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "倍速 ${playbackRateLabel}X",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    speedAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(speedFocus),
                            selected = speedMenuOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !speedMenuOpen
                                speedMenuOpen = open
                                episodePanelOpen = false
                                qualityMenuOpen = false
                                danmakuPanelOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(speedFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "清晰度 ${qualityLabel(videoQuality)}",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    qualityAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(qualityFocus),
                            selected = qualityMenuOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !qualityMenuOpen
                                qualityMenuOpen = open
                                episodePanelOpen = false
                                speedMenuOpen = false
                                danmakuPanelOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(qualityFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "弹幕",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    danmakuAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(danmakuFocus),
                            selected = danmakuPanelOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !danmakuPanelOpen
                                danmakuPanelOpen = open
                                episodePanelOpen = false
                                speedMenuOpen = false
                                qualityMenuOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(danmakuFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "评论",
                            modifier = Modifier.focusRequester(commentsFocus),
                            selected = sidebarMode == PlayerSidebar.COMMENTS,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { toggleSidebar(PlayerSidebar.COMMENTS, commentsFocus) }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "相关剧集",
                            modifier = Modifier.focusRequester(relatedFocus),
                            selected = sidebarMode == PlayerSidebar.RELATED,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { toggleSidebar(PlayerSidebar.RELATED, relatedFocus) }
                        )
                    }

                }

                if (episodePanelOpen) {
                    Spacer(Modifier.height((10f * uiScale).dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(10),
                            state = episodeGridState,
                            modifier = Modifier
                                .width(((if (compactControls) 460f else 720f) * uiScale).dp)
                                .height((92f * uiScale).dp),
                            horizontalArrangement = Arrangement.spacedBy((6f * uiScale).dp),
                            verticalArrangement = Arrangement.spacedBy((6f * uiScale).dp)
                        ) {
                            items(
                                count = currentDetail.episodes.size,
                                key = { currentDetail.episodes[it].index }
                            ) { idx ->
                                val ep = currentDetail.episodes[idx]
                                val fr = episodeOptionFocus.getOrPut(ep.index) { FocusRequester() }
                                PlayerControlButton(
                                    label = "${ep.index}",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((40f * uiScale).dp)
                                        .focusRequester(fr),
                                    selected = ep.index == currentEpisodeIndex,
                                    fontSize = 13,
                                    horizontalPadding = 4,
                                    verticalPadding = 2,
                                    onClick = {
                                        if (ep.index != currentEpisodeIndex) currentEpisodeIndex = ep.index
                                        episodePanelOpen = false
                                        focusAfter(episodeFocus)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (controlsVisible) {
        val popupShape = RoundedCornerShape((14f * uiScale).dp)
                        if (speedMenuOpen) {
                            Row(
                                modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(speedAnchorX)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (10f * uiScale).dp, vertical = (8f * uiScale).dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SPEED_OPTIONS.forEachIndexed { index, rate ->
                                    if (index > 0) Spacer(Modifier.width(controlGap))
                                    val fr = speedOptionFocus.getOrPut(rate) { FocusRequester() }
                                    PlayerControlButton(
                                        label = "${rate}X",
                                        modifier = Modifier.focusRequester(fr),
                                        selected = playbackRateLabel == rate,
                                        fontSize = controlFontSize,
                                        horizontalPadding = controlHPad,
                                        verticalPadding = controlVPad,
                                        onClick = { selectSpeed(rate) }
                                    )
                                }
                            }
                        } else if (qualityMenuOpen) {
                            Row(
                                modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(qualityAnchorX)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (10f * uiScale).dp, vertical = (8f * uiScale).dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                QUALITY_OPTIONS.forEachIndexed { index, option ->
                                    if (index > 0) Spacer(Modifier.width(controlGap))
                                    val fr = qualityOptionFocus.getOrPut(option.first) { FocusRequester() }
                                    PlayerControlButton(
                                        label = option.second,
                                        modifier = Modifier.focusRequester(fr),
                                        selected = videoQuality == option.first,
                                        fontSize = controlFontSize,
                                        horizontalPadding = controlHPad,
                                        verticalPadding = controlVPad,
                                        onClick = { selectQuality(option.first) }
                                    )
                                }
                            }
                        } else if (danmakuPanelOpen) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(danmakuAnchorX)
                                    .width((340f * uiScale).dp)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (14f * uiScale).dp, vertical = (12f * uiScale).dp),
                                verticalArrangement = Arrangement.spacedBy((10f * uiScale).dp)
                            ) {
                                Text("弹幕设置", color = Color.White, fontSize = (15f * uiScale).sp, fontWeight = FontWeight.Bold)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("弹幕", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "toggle",
                                        label = if (danmakuEnabled) "已开启" else "已关闭",
                                        selected = danmakuEnabled,
                                        focusMap = danmakuOptionFocus,
                                        onClick = { DanmakuSettings.updateEnabled(!danmakuEnabled) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("显示行数", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    listOf(1, 3, 5).forEach { n ->
                                        DanmakuOptionButton(
                                            key = "rows$n",
                                            label = "${n} 行",
                                            selected = danmakuRows == n,
                                            focusMap = danmakuOptionFocus,
                                            onClick = { DanmakuSettings.updateRows(n) }
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("滚动速度", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    listOf("fast" to "快", "medium" to "中", "slow" to "慢").forEach { (value, label) ->
                                        DanmakuOptionButton(
                                            key = "speed$value",
                                            label = label,
                                            selected = danmakuSpeed == value,
                                            focusMap = danmakuOptionFocus,
                                            onClick = { DanmakuSettings.updateSpeed(value) }
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("不透明度", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "opacityDown",
                                        label = "降低",
                                        focusMap = danmakuOptionFocus,
                                        onClick = { DanmakuSettings.updateOpacity(danmakuOpacity - 0.1f) }
                                    )
                                    Text(
                                        "${Math.round(danmakuOpacity * 100)}%",
                                        color = Color.White,
                                        fontSize = (13f * uiScale).sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width((44f * uiScale).dp)
                                    )
                                    DanmakuOptionButton(
                                        key = "opacityUp",
                                        label = "提高",
                                        focusMap = danmakuOptionFocus,
                                        onClick = { DanmakuSettings.updateOpacity(danmakuOpacity + 0.1f) }
                                    )
                                }
                                if (danmakuNotice.isNotBlank()) {
                                    Text(danmakuNotice, color = Color(0xFFFFB4AB), fontSize = (12f * uiScale).sp)
                                }
                            }
                        } else if (settingsPanelOpen) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(settingsAnchorX)
                                    .width((260f * uiScale).dp)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (14f * uiScale).dp, vertical = (12f * uiScale).dp),
                                verticalArrangement = Arrangement.spacedBy((10f * uiScale).dp)
                            ) {
                                Text("显示设置", color = Color.White, fontSize = (15f * uiScale).sp, fontWeight = FontWeight.Bold)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("时间", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "clockToggle",
                                        label = if (showClock) "显示" else "隐藏",
                                        selected = showClock,
                                        focusMap = settingsOptionFocus,
                                        onClick = { DisplaySettings.updateShowClock(!showClock) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("网速", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "netToggle",
                                        label = if (showNetSpeed) "显示" else "隐藏",
                                        selected = showNetSpeed,
                                        focusMap = settingsOptionFocus,
                                        onClick = { DisplaySettings.updateShowNetSpeed(!showNetSpeed) }
                                    )
                                }
                            }
                        }
        }

        // 右上角时间
        if (showClock) {
            Text(
                text = clockText,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 20.dp),
                style = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 1f), 3f))
            )
        }

        // 右下角网速（MB/s）：打开进度条/控制层或侧边栏时隐藏
        if (showNetSpeed && !controlsVisible && sidebarMode == PlayerSidebar.NONE) {
            Text(
                text = String.format(Locale.US, "%.2f MB/s", netSpeedMb),
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 16.dp, end = 20.dp),
                style = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 1f), 3f))
            )
        }

        val osdHint = fastHoldHint.ifBlank { osdText }
        if (relatedSwitchHint.isNotBlank() && osdHint.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFFFFAF0))
                    .border(2.dp, Color(0x80FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    relatedSwitchHint,
                    color = Color(0xFF1C1F24),
                    fontSize = (24f * uiScale).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        } else if (episodeSwitchHint.isNotBlank() && osdHint.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFFFFAF0))
                    .border(2.dp, Color(0x80FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    episodeSwitchHint,
                    color = Color(0xFF1C1F24),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else if (osdHint.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC1B1D27))
                    .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(osdHint, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        }

        when (sidebarMode) {
            PlayerSidebar.COMMENTS -> PlayerCommentsSidebar(
                modifier = Modifier.align(Alignment.CenterEnd),
                comments = comments,
                total = commentsTotal,
                loading = commentsLoading,
                error = commentError,
                hasMore = commentHasMore,
                replyStates = replyStates,
                focusRequesters = commentItemFocus,
                focusRequestTick = sidebarRefocusTick,
                replyBackTick = commentsReplyBackTick,
                onSidebarFocusChanged = { sidebarHasFocus = it },
                onReplyFocusChanged = { commentsReplyFocused = it },
                onToggleReplies = { toggleReplies(it) },
                onLoadMoreReplies = { loadMoreReplies(it) },
                onLoadMore = { loadMoreComments() }
            )
            PlayerSidebar.RELATED -> PlayerRelatedSidebar(
                modifier = Modifier.align(Alignment.CenterEnd),
                items = relatedItems,
                currentSeriesId = currentDetail.seriesId,
                loading = relatedLoading,
                error = relatedError,
                reservedSeriesIds = reservedSeriesIds,
                reservationBusyId = reservationBusyId,
                focusRequesters = relatedItemFocus,
                focusRequestTick = sidebarRefocusTick,
                onSidebarFocusChanged = { sidebarHasFocus = it },
                onOpen = { openRelated(it) }
            )
            PlayerSidebar.NONE -> Unit
        }
    }
}

// 以模拟器 1920x1080@280dpi（约 1097x617dp）为基准，按屏幕尺寸比例缩放控制栏元素
@Composable
private fun playerUiScale(): Float {
    val cfg = LocalConfiguration.current
    val sw = cfg.screenWidthDp.toFloat().takeIf { it > 0f } ?: 1097f
    val sh = cfg.screenHeightDp.toFloat().takeIf { it > 0f } ?: 617f
    return minOf(sw / 1097f, sh / 617f).coerceIn(0.75f, 2.5f)
}

// 让弹窗水平居中显示在对应按钮上方（靠近屏幕边缘时自动夹紧到屏幕内）
private fun Modifier.anchoredAbove(anchorCenterX: Int): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth)
    )
    val maxX = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
    val x = (anchorCenterX - placeable.width / 2).coerceIn(0, maxX)
    layout(constraints.maxWidth, placeable.height) {
        placeable.place(x, 0)
    }
}

@Composable
private fun PlayerPlayPauseButton(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale = playerUiScale()
    val height = ((if (compact) 36f else 40f) * scale).dp
    val width = ((if (compact) 46f else 56f) * scale).dp
    val iconSize = ((if (compact) 16f else 18f) * scale).dp
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s
                scaleY = s
            }
            .height(height)
            .width(width)
            .clip(RoundedCornerShape((10f * scale).dp))
            .background(if (focused) CardBgHover else Color(0xCC1B1D27))
            .border(
                width = if (focused) (2.5f * scale).dp else 1.dp,
                color = if (focused) Color.White else Color(0x44FFFFFF),
                shape = RoundedCornerShape((10f * scale).dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val w = size.width
            val h = size.height
            if (isPlaying) {
                // 暂停图标：两条竖条
                val barWidth = w * 0.26f
                val radius = CornerRadius(barWidth * 0.25f, barWidth * 0.25f)
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.16f, h * 0.12f),
                    size = Size(barWidth, h * 0.76f),
                    cornerRadius = radius
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.58f, h * 0.12f),
                    size = Size(barWidth, h * 0.76f),
                    cornerRadius = radius
                )
            } else {
                // 播放图标：三角形
                val path = Path().apply {
                    moveTo(w * 0.20f, h * 0.10f)
                    lineTo(w * 0.88f, h * 0.50f)
                    lineTo(w * 0.20f, h * 0.90f)
                    close()
                }
                drawPath(path, Color.White)
            }
        }
    }
}

@Composable
private fun PlayerFavoriteButton(
    favorited: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale = playerUiScale()
    val buttonSize = ((if (compact) 36f else 40f) * scale).dp
    val iconSize = ((if (compact) 18f else 22f) * scale).dp
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s
                scaleY = s
            }
            .size(buttonSize)
            .clip(CircleShape)
            .background(if (focused) CardBgHover else Color(0xCC1B1D27))
            .border(
                width = if (focused) (2.5f * scale).dp else 1.dp,
                color = if (focused) Color.White else Color(0x44FFFFFF),
                shape = CircleShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val w = size.width
            val h = size.height
            val sx = w / 24f
            val sy = h / 24f
            val heart = Path().apply {
                moveTo(12f * sx, 21f * sy)
                cubicTo(9.5f * sx, 18.8f * sy, 2.2f * sx, 13.2f * sy, 2.2f * sx, 8.2f * sy)
                cubicTo(2.2f * sx, 5.2f * sy, 4.5f * sx, 3.0f * sy, 7.4f * sx, 3.0f * sy)
                cubicTo(9.2f * sx, 3.0f * sy, 11.0f * sx, 4.0f * sy, 12f * sx, 5.7f * sy)
                cubicTo(13.0f * sx, 4.0f * sy, 14.8f * sx, 3.0f * sy, 16.6f * sx, 3.0f * sy)
                cubicTo(19.5f * sx, 3.0f * sy, 21.8f * sx, 5.2f * sy, 21.8f * sx, 8.2f * sy)
                cubicTo(21.8f * sx, 13.2f * sy, 14.5f * sx, 18.8f * sy, 12f * sx, 21f * sy)
                close()
            }
            if (favorited) {
                drawPath(heart, Color(0xFFFF2D55))
            } else {
                drawPath(
                    path = heart,
                    color = Color.White,
                    style = Stroke(
                        width = 1.9f * (w / 24f),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }
        }
    }
}

@Composable
private fun PlayerControlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    fontSize: Int = 14,
    horizontalPadding: Int = 14,
    verticalPadding: Int = 8
) {
    val scale = playerUiScale()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape((10f * scale).dp))
            .background(
                when {
                    focused -> CardBgHover
                    selected -> Color(0x55FF3355)
                    else -> Color(0xCC1B1D27)
                }
            )
            .border(
                width = if (focused) (2.5f * scale).dp else 1.dp,
                color = if (focused) Color.White else Color(0x44FFFFFF),
                shape = RoundedCornerShape((10f * scale).dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = (horizontalPadding * scale).dp, vertical = (verticalPadding * scale).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = (fontSize * scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DanmakuOptionButton(
    key: String,
    label: String,
    focusMap: MutableMap<String, FocusRequester>,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val fr = focusMap.getOrPut(key) { FocusRequester() }
    PlayerControlButton(
        label = label,
        modifier = Modifier.focusRequester(fr),
        selected = selected,
        fontSize = 13,
        horizontalPadding = 10,
        verticalPadding = 6,
        onClick = onClick
    )
}

@Composable
private fun PlayerProgressBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    scale: Float = 1f
) {
    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    BoxWithConstraints(modifier = modifier.fillMaxWidth().height((18f * scale).dp)) {
        val trackHeight = (5f * scale).dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x66FFFFFF))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(bufferedFraction)
                .height(trackHeight)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x99FFFFFF))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(trackHeight)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(999.dp))
                .background(Accent)
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = (maxWidth * fraction - (6f * scale).dp).coerceAtLeast(0.dp))
                .size((12f * scale).dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White)
        )
    }
}

private fun buildCommentDanmakuItems(list: List<CommentItem>, durationSec: Double): List<DanmakuItem> {
    val candidates = list.filter { it.content.isNotBlank() }
        .sortedWith(compareByDescending<CommentItem> { it.likes }.thenByDescending { it.createdAt })
        .take(30)
    if (candidates.isEmpty()) return emptyList()
    val span = if (durationSec > 0.0) durationSec else 120.0
    val lastSlot = maxOf(0.5, span - 1.0)
    val count = candidates.size
    return candidates.mapIndexed { index, comment ->
        val ratio = if (count > 1) index.toDouble() / (count - 1) else 0.0
        val time = (0.5 + ratio * maxOf(0.0, lastSlot - 0.5)).let { (it * 1000.0).toLong() / 1000.0 }
        DanmakuItem(
            time = time,
            text = comment.content.replace('\n', ' ').trim(),
            color = "#ffffff",
            mode = "rtl",
            likes = comment.likes.coerceAtLeast(0)
        )
    }
}

private data class PrioritizedDanmaku(val originalIndex: Int, val item: DanmakuItem, val track: Int)

private fun danmakuColorByLikes(likes: Int): Color = when {
    likes >= 500 -> Color(0xFFFF7777)
    likes >= 100 -> Color(0xFFFFAD72)
    likes >= 20 -> Color(0xFFFFD87A)
    likes >= 1 -> Color(0xFFA8DCFF)
    else -> Color.White
}

// 参考网页端 prioritizeDanmakuItems：多轨道防碰撞，高赞弹幕优先上屏
private fun prioritizeDanmaku(
    items: List<DanmakuItem>,
    rows: Int,
    screenWidthDp: Float,
    speed: String
): List<PrioritizedDanmaku> {
    if (items.isEmpty() || rows <= 0) return emptyList()
    data class Candidate(val originalIndex: Int, val item: DanmakuItem, val time: Double, val likes: Int, val width: Float)
    val screenWidth = maxOf(320f, screenWidthDp)
    // 与网页端一致：固定像素速度，快/中/慢分别约 12/16/20 秒穿过一屏宽度
    val speedDpPerSec = screenWidth / when (speed) { "fast" -> 12f; "slow" -> 20f; else -> 16f }
    fun estimateWidth(item: DanmakuItem): Float {
        var w = estimateDanmakuWidthDp(item.text)
        if (item.likes > 0) w += 6f + ("+${item.likes}").length * 8f
        return w
    }
    fun requiredGap(wPrev: Float, wNext: Float): Double {
        return ((maxOf(wPrev, wNext) + 8f) / speedDpPerSec).toDouble()
    }
    val candidates = items.mapIndexed { index, item ->
        Candidate(index, item, item.time, item.likes.coerceAtLeast(0), estimateWidth(item))
    }.sortedWith(
        compareBy<Candidate> { it.time }.thenByDescending { it.likes }.thenBy { it.originalIndex }
    )
    val tracks = Array(rows) { mutableListOf<Candidate>() }
    for (c in candidates) {
        var freeTrack = -1
        var minGap = Double.POSITIVE_INFINITY
        for (k in 0 until rows) {
            val track = tracks[k]
            if (track.isEmpty()) { freeTrack = k; break }
            val prev = track.last()
            val req = requiredGap(prev.width, c.width)
            if (c.time >= prev.time + req) {
                val gap = c.time - (prev.time + req)
                if (gap < minGap) { minGap = gap; freeTrack = k }
            }
        }
        if (freeTrack != -1) {
            tracks[freeTrack].add(c)
            continue
        }
        if (c.likes > 0) {
            var bestTrack = -1
            var minIncumbentLikes = c.likes
            var maxRemainingBlock = Double.NEGATIVE_INFINITY
            for (k in 0 until rows) {
                val track = tracks[k]
                val incumbent = track.last()
                if (incumbent.likes >= c.likes) continue
                var canReplace = true
                if (track.size >= 2) {
                    val prevBefore = track[track.size - 2]
                    if (c.time < prevBefore.time + requiredGap(prevBefore.width, c.width)) canReplace = false
                }
                if (canReplace) {
                    val req = requiredGap(incumbent.width, c.width)
                    val remainingBlock = (incumbent.time + req) - c.time
                    if (incumbent.likes < minIncumbentLikes ||
                        (incumbent.likes == minIncumbentLikes && remainingBlock > maxRemainingBlock)) {
                        minIncumbentLikes = incumbent.likes
                        maxRemainingBlock = remainingBlock
                        bestTrack = k
                    }
                }
            }
            if (bestTrack != -1) {
                val track = tracks[bestTrack]
                track.removeAt(track.lastIndex)
                track.add(c)
            }
        }
    }
    val result = mutableListOf<PrioritizedDanmaku>()
    for (k in 0 until rows) {
        for (c in tracks[k]) result.add(PrioritizedDanmaku(c.originalIndex, c.item, k))
    }
    result.sortBy { it.item.time }
    return result
}

@Composable
private fun DanmakuOverlay(
    exoPlayer: ExoPlayer,
    items: List<DanmakuItem>,
    rows: Int,
    speed: String,
    opacity: Float,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty() || rows <= 0) return
    val spawnTimes = remember { mutableStateMapOf<Int, Double>() }
    var playClockSec by remember { mutableStateOf(0.0) }

    // 弹幕滚动使用独立的现实播放时钟（不乘播放倍速）：倍速只影响视频进度，不影响弹幕移动速度
    LaunchedEffect(exoPlayer, items) {
        spawnTimes.clear()
        playClockSec = 0.0
        var lastWallNs = System.nanoTime()
        var lastVideoSec = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000.0
        while (isActive) {
            delay(33)
            val nowNs = System.nanoTime()
            val realDelta = ((nowNs - lastWallNs) / 1_000_000_000.0).coerceIn(0.0, 0.25)
            lastWallNs = nowNs
            val playing = exoPlayer.isPlaying
            if (playing) playClockSec += realDelta
            val videoSec = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000.0
            val jumped = videoSec < lastVideoSec - 0.5 || kotlin.math.abs(videoSec - lastVideoSec) > 3.0
            if (jumped) {
                spawnTimes.clear()
            } else if (playing) {
                for ((index, item) in items.withIndex()) {
                    if (spawnTimes.containsKey(index)) continue
                    if (item.time > lastVideoSec - 0.08 && item.time <= videoSec + 0.05) {
                        spawnTimes[index] = playClockSec
                    }
                }
            }
            lastVideoSec = videoSec
        }
    }

    val clockNow = playClockSec
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height((rows * 34 + 8).dp)
            .graphicsLayer { alpha = opacity }
    ) {
        val screenWidthDp = maxWidth.value
        // 与网页端一致：所有弹幕使用相同像素速度，长短弹幕横向速度一致，文字越长离屏越晚
        val speedDpPerSec = screenWidthDp / when (speed) { "fast" -> 12f; "slow" -> 20f; else -> 16f }
        val prioritized = remember(items, rows, speed, screenWidthDp) {
            prioritizeDanmaku(items, rows, screenWidthDp, speed)
        }
        prioritized.forEach { entry ->
            val item = entry.item
            val spawn = spawnTimes[entry.originalIndex] ?: return@forEach
            val elapsed = clockNow - spawn
            if (elapsed < 0.0) return@forEach
            var textWidthDp = estimateDanmakuWidthDp(item.text)
            if (item.likes > 0) textWidthDp += 6f + ("+${item.likes}").length * 8f
            val duration = (screenWidthDp + textWidthDp) / speedDpPerSec
            if (elapsed > duration) return@forEach
            val x = (screenWidthDp - elapsed * speedDpPerSec).toFloat()
            val row = entry.track
            Text(
                text = buildAnnotatedString {
                    append(item.text)
                    if (item.likes > 0) {
                        withStyle(
                            SpanStyle(
                                fontSize = 11.sp,
                                baselineShift = BaselineShift.Superscript,
                                fontWeight = FontWeight.Bold
                            )
                        ) {
                            append(" +${item.likes}")
                        }
                    }
                },
                color = danmakuColorByLikes(item.likes),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(
                    shadow = Shadow(Color.Black, Offset(1f, 1f), 2f)
                ),
                modifier = Modifier.offset(x = x.dp, y = (row * 34 + 4).dp)
            )
        }
    }
}

@Composable
private fun PlayerCommentsSidebar(
    modifier: Modifier = Modifier,
    comments: List<CommentItem>,
    total: Int,
    loading: Boolean,
    error: String?,
    hasMore: Boolean,
    replyStates: Map<String, ReplyState>,
    focusRequesters: MutableMap<String, FocusRequester>,
    focusRequestTick: Int,
    replyBackTick: Int = 0,
    onSidebarFocusChanged: (Boolean) -> Unit,
    onReplyFocusChanged: (Boolean) -> Unit = {},
    onToggleReplies: (CommentItem) -> Unit,
    onLoadMoreReplies: (CommentItem) -> Unit,
    onLoadMore: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focusedIndex by remember { mutableStateOf(-1) }
    var lastFocusTick by remember { mutableStateOf(0) }
    val replyFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var focusedReplyKey by remember { mutableStateOf<String?>(null) }
    var focusedReplyParentId by remember { mutableStateOf<String?>(null) }
    var focusedReplyIndex by remember { mutableIntStateOf(-1) }
    var pendingReplyFocusCommentId by remember { mutableStateOf<String?>(null) }

    fun clearReplyFocusState() {
        focusedReplyKey = null
        focusedReplyParentId = null
        focusedReplyIndex = -1
        onReplyFocusChanged(false)
    }

    fun focusReply(parentId: String, reply: CommentItem, replyIndex: Int): Boolean {
        val key = replyFocusKey(parentId, reply, replyIndex)
        val requester = replyFocusRequesters.getOrPut(key) { FocusRequester() }
        return runCatching { requester.requestFocus() }.getOrDefault(false)
    }

    fun focusItem(targetIndex: Int) {
        if (comments.isEmpty()) return
        val index = targetIndex.coerceIn(0, comments.lastIndex)
        val comment = comments[index]
        val requester = focusRequesters.getOrPut(comment.commentId) { FocusRequester() }
        val immediate = runCatching { requester.requestFocus() }.getOrDefault(false)
        if (immediate) {
            focusedIndex = index
            if (index >= comments.size - 2 && hasMore && !loading) onLoadMore()
            return
        }
        scope.launch {
            runCatching { listState.scrollToItem(index) }
            delay(70)
            runCatching { requester.requestFocus() }
            focusedIndex = index
            if (index >= comments.size - 2 && hasMore && !loading) onLoadMore()
        }
    }

    LaunchedEffect(comments.size, loading, focusRequestTick) {
        if (comments.isEmpty() || loading) return@LaunchedEffect
        if (focusedIndex >= 0 && lastFocusTick == focusRequestTick) return@LaunchedEffect
        lastFocusTick = focusRequestTick
        delay(100)
        focusItem(0)
    }

    // 展开回复后焦点移到第一条回复；不主动调用 scrollToItem，尽量保持父评论不自动滚动
    val pendingReplyState = pendingReplyFocusCommentId?.let { replyStates[it] }
    LaunchedEffect(pendingReplyFocusCommentId, pendingReplyState) {
        val parentId = pendingReplyFocusCommentId ?: return@LaunchedEffect
        val state = pendingReplyState ?: return@LaunchedEffect
        if (!state.open) {
            pendingReplyFocusCommentId = null
            return@LaunchedEffect
        }
        val firstReply = state.items.firstOrNull()
        if (firstReply == null) {
            if (!state.loading) pendingReplyFocusCommentId = null
            return@LaunchedEffect
        }
        pendingReplyFocusCommentId = null
        val parentIndex = comments.indexOfFirst { it.commentId == parentId }
        if (parentIndex < 0) return@LaunchedEffect
        var focused = false
        for (attempt in 0 until 10) {
            if (focusReply(parentId, firstReply, 0)) {
                focused = true
                break
            }
            delay(50)
        }
        if (!focused) {
            // 父评论当前不在可见区域时才滚动到父评论，再聚焦第一条回复
            runCatching { listState.scrollToItem(parentIndex) }
            delay(80)
            focusReply(parentId, firstReply, 0)
        }
    }

    // 返回键：从回复返回父评论
    LaunchedEffect(replyBackTick) {
        if (replyBackTick == 0) return@LaunchedEffect
        if (comments.isEmpty()) return@LaunchedEffect
        val index = focusedIndex.coerceIn(0, comments.lastIndex)
        clearReplyFocusState()
        focusItem(index)
    }

    Column(
        modifier = modifier
            .width(430.dp)
            .fillMaxHeight()
            .background(Color(0xF214161D))
            .border(1.dp, Color(0x33FFFFFF))
            .onFocusChanged { onSidebarFocusChanged(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionUp -> {
                        if (comments.isEmpty()) return@onPreviewKeyEvent true
                        val replyParentId = focusedReplyParentId
                        if (focusedReplyKey != null && replyParentId != null) {
                            val state = replyStates[replyParentId]
                            val prevIndex = focusedReplyIndex - 1
                            val prevReply = state?.items?.getOrNull(prevIndex)
                            if (prevReply != null) {
                                focusReply(replyParentId, prevReply, prevIndex)
                            } else {
                                clearReplyFocusState()
                                focusItem(focusedIndex.coerceAtLeast(0))
                            }
                        } else {
                            focusItem(if (focusedIndex <= 0) 0 else focusedIndex - 1)
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (comments.isEmpty()) return@onPreviewKeyEvent true
                        val replyParentId = focusedReplyParentId
                        if (focusedReplyKey != null && replyParentId != null) {
                            val state = replyStates[replyParentId]
                            val nextIndex = focusedReplyIndex + 1
                            val nextReply = state?.items?.getOrNull(nextIndex)
                            if (nextReply != null) {
                                focusReply(replyParentId, nextReply, nextIndex)
                            } else if (focusedIndex < comments.lastIndex) {
                                clearReplyFocusState()
                                focusItem(focusedIndex + 1)
                            } else if (hasMore && !loading) {
                                onLoadMore()
                            }
                        } else if (focusedIndex < 0) {
                            focusItem(0)
                        } else if (focusedIndex >= comments.lastIndex) {
                            if (hasMore && !loading) onLoadMore()
                        } else {
                            focusItem(focusedIndex + 1)
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (total > 0) "评论 ($total)" else "评论",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        when {
            loading && comments.isEmpty() -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("正在加载评论…", color = TextSub, fontSize = 19.sp)
                }
            }
            error != null && comments.isEmpty() -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(error, color = Color(0xFFFF98A9), fontSize = 19.sp)
                }
            }
            comments.isEmpty() -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("暂无评论", color = TextSub, fontSize = 19.sp)
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(comments, key = { _, comment -> comment.commentId }) { index, comment ->
                        val fr = focusRequesters.getOrPut(comment.commentId) { FocusRequester() }
                        val replyState = replyStates[comment.commentId]
                        PlayerCommentCard(
                            comment = comment,
                            replyState = replyState,
                            focusRequester = fr,
                            replyFocusRequesters = replyFocusRequesters,
                            onFocused = {
                                focusedIndex = index
                                clearReplyFocusState()
                            },
                            onReplyFocused = { replyKey, replyIndex ->
                                focusedIndex = index
                                focusedReplyKey = replyKey
                                focusedReplyParentId = comment.commentId
                                focusedReplyIndex = replyIndex
                                onReplyFocusChanged(true)
                            },
                            onToggleReplies = {
                                val willOpen = replyState?.open != true
                                pendingReplyFocusCommentId = if (willOpen) comment.commentId else null
                                if (!willOpen) clearReplyFocusState()
                                onToggleReplies(comment)
                            }
                        )
                    }
                    if (loading && comments.isNotEmpty()) {
                        item(key = "loading_more_comments") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text("正在加载更多评论…", color = TextSub, fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun replyFocusKey(parentId: String, reply: CommentItem, index: Int): String =
    "$parentId:${reply.commentId.ifBlank { "r$index" }}"

@Composable
private fun PlayerCommentCard(
    comment: CommentItem,
    replyState: ReplyState?,
    focusRequester: FocusRequester,
    replyFocusRequesters: MutableMap<String, FocusRequester>,
    onFocused: () -> Unit,
    onReplyFocused: (String, Int) -> Unit,
    onToggleReplies: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hasReplies = comment.replyCount > 0 || !replyState?.items.isNullOrEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) CardBgHover else Color(0xCC1B1D27))
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else Color(0x22FFFFFF),
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        // 父评论本身作为独立焦点目标，回复列表放在它外面，避免嵌套焦点导致返回父评论失败
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = { if (hasReplies) onToggleReplies() }
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (comment.avatar.isNotBlank()) {
                    AsyncImage(
                        model = comment.avatar,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(50))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(50))
                            .background(AppBgSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(comment.author.take(1), color = TextSub, fontSize = 16.sp)
                    }
                }
                Text(comment.author, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(formatCommentDate(comment.createdAt), color = TextDim, fontSize = 15.sp)
                if (comment.likes > 0) {
                    Text("赞 ${comment.likes}", color = TextDim, fontSize = 15.sp)
                }
            }
            if (comment.content.isNotBlank()) {
                Text(comment.content, color = TextMain, fontSize = 18.sp, lineHeight = 26.sp)
            }
            if (comment.images.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    comment.images.take(3).forEach { image ->
                        AsyncImage(
                            model = image.url,
                            contentDescription = "评论图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(220.dp)
                                .height(130.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF222530))
                        )
                    }
                }
            }
            if (hasReplies) {
                Text(
                    text = when {
                        replyState?.open == true -> "收起回复"
                        replyState?.loading == true -> "正在加载回复…"
                        else -> "查看 ${maxOf(comment.replyCount, replyState?.items?.size ?: 0)} 条回复"
                    },
                    color = Color(0xFF7FB2FF),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        if (replyState?.open == true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (replyState.loading) {
                    Text("正在加载回复…", color = TextSub, fontSize = 16.sp)
                }
                replyState.items.forEachIndexed { replyIndex, reply ->
                    val replyKey = replyFocusKey(comment.commentId, reply, replyIndex)
                    val replyFr = replyFocusRequesters.getOrPut(replyKey) { FocusRequester() }
                    var replyFocused by remember(replyKey) { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (replyFocused) Color(0x22FFFFFF) else Color.Transparent)
                            .border(
                                width = if (replyFocused) 2.dp else 0.dp,
                                color = if (replyFocused) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .focusRequester(replyFr)
                            .onFocusChanged { state ->
                                replyFocused = state.isFocused
                                if (state.isFocused) onReplyFocused(replyKey, replyIndex)
                            }
                            .focusable()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(reply.author, color = TextSub, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(formatCommentDate(reply.createdAt), color = TextDim, fontSize = 14.sp)
                        }
                        val replyText = if (reply.replyToUser.isNotBlank()) {
                            "回复 @${reply.replyToUser}：${reply.content}"
                        } else {
                            reply.content
                        }
                        if (replyText.isNotBlank()) {
                            Text(replyText, color = TextMain, fontSize = 17.sp, lineHeight = 24.sp)
                        }
                        if (reply.images.isNotEmpty()) {
                            reply.images.take(2).forEach { image ->
                                AsyncImage(
                                    model = image.url,
                                    contentDescription = "回复图片",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(180.dp)
                                        .height(110.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF222530))
                                )
                            }
                        }
                    }
                }
                if (replyState.hasMore) {
                    Text("还有更多回复", color = TextDim, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun PlayerRelatedSidebar(
    modifier: Modifier = Modifier,
    items: List<RelatedSeason>,
    currentSeriesId: String,
    loading: Boolean,
    error: String?,
    reservedSeriesIds: Set<String>,
    reservationBusyId: String,
    focusRequesters: MutableMap<String, FocusRequester>,
    focusRequestTick: Int,
    onSidebarFocusChanged: (Boolean) -> Unit,
    onOpen: (RelatedSeason) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focusedIndex by remember { mutableStateOf(-1) }
    var lastFocusTick by remember { mutableStateOf(0) }

    fun focusItem(targetIndex: Int) {
        if (items.isEmpty()) return
        val index = targetIndex.coerceIn(0, items.lastIndex)
        val item = items[index]
        val requester = focusRequesters.getOrPut(item.seriesId) { FocusRequester() }
        if (runCatching { requester.requestFocus() }.isSuccess) {
            focusedIndex = index
            return
        }
        scope.launch {
            runCatching { listState.scrollToItem(index) }
            delay(70)
            runCatching { requester.requestFocus() }
            focusedIndex = index
        }
    }

    LaunchedEffect(items.size, loading, focusRequestTick) {
        if (items.isEmpty() || loading) return@LaunchedEffect
        if (focusedIndex >= 0 && lastFocusTick == focusRequestTick) return@LaunchedEffect
        lastFocusTick = focusRequestTick
        delay(100)
        focusItem(0)
    }

    Column(
        modifier = modifier
            .width(430.dp)
            .fillMaxHeight()
            .background(Color(0xF214161D))
            .border(1.dp, Color(0x33FFFFFF))
            .onFocusChanged { onSidebarFocusChanged(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionUp -> {
                        if (items.isEmpty()) return@onPreviewKeyEvent true
                        focusItem(if (focusedIndex <= 0) 0 else focusedIndex - 1)
                        true
                    }
                    Key.DirectionDown -> {
                        if (items.isEmpty()) return@onPreviewKeyEvent true
                        if (focusedIndex < 0) focusItem(0) else focusItem(focusedIndex + 1)
                        true
                    }
                    else -> false
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "相关剧集",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (loading) {
            Text(
                "正在加载相关剧集…",
                color = TextSub,
                fontSize = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (error != null) {
            Text(
                error,
                color = Color(0xFFFF98A9),
                fontSize = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (items.isEmpty() && !loading) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("暂无相关剧集", color = TextSub, fontSize = 19.sp)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(items, key = { _, item -> item.seriesId }) { index, item ->
                    val fr = focusRequesters.getOrPut(item.seriesId) { FocusRequester() }
                    PlayerRelatedCard(
                        item = item,
                        isSelf = item.seriesId == currentSeriesId,
                        reserved = item.seriesId in reservedSeriesIds,
                        reservationBusy = reservationBusyId == item.seriesId,
                        focusRequester = fr,
                        onFocused = { focusedIndex = index },
                        onClick = { onOpen(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerRelatedCard(
    item: RelatedSeason,
    isSelf: Boolean,
    reserved: Boolean,
    reservationBusy: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val clickable = !isSelf && item.seriesId.isNotBlank()
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) CardBgHover else Color(0xCC1B1D27))
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else Color(0x22FFFFFF),
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = { if (clickable) onClick() }
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = item.cover,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(58.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF222530))
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = if (item.upcoming) 84.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    color = TextMain,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = when {
                    isSelf -> "当前播放 · 共 ${item.episodeCount} 集"
                    item.upcoming && item.seasonLabel.isNotBlank() -> "${item.seasonLabel} · 未上线"
                    item.upcoming -> "未上线"
                    item.seasonLabel.isNotBlank() -> "${item.seasonLabel} · 共 ${item.episodeCount} 集"
                    else -> "共 ${item.episodeCount} 集"
                }
                Text(subtitle, color = TextSub, fontSize = 16.sp)
            }
        }
        if (item.upcoming) {
            val label = when {
                reservationBusy -> "处理中..."
                reserved -> "已预约"
                else -> "预约"
            }
            Text(
                text = label,
                color = if (reserved) Color.White else Color(0xFFFFD0D8),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (reserved) Accent else Color(0x33FFFFFF))
                    .border(
                        1.dp,
                        if (reserved) Color(0x66FFFFFF) else Color(0x44FFFFFF),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

/**
 * 播放中预取后续集（对齐网页端 maybePrefetchNextMedia / 接近片尾预取下一集）。
 * 播放页与主页自动播放画布共用。
 */
@Composable
internal fun PrefetchNextEpisodesEffect(
    exoPlayer: ExoPlayer,
    detail: SeriesDetail?,
    currentEpisodeIndex: Int
) {
    val prefetchedVids = remember { mutableSetOf<String>() }
    LaunchedEffect(detail?.seriesId, currentEpisodeIndex) {
        val detailNow = detail ?: return@LaunchedEffect
        val configured = ApiClient.getPrefetchNext()
        val count = if (configured in 1..6) configured else 2
        var lastNearEndAt = 0L
        while (isActive) {
            delay(1000)
            if (!exoPlayer.isPlaying) continue
            val position = exoPlayer.currentPosition.coerceAtLeast(0L)
            val duration = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            val remaining = if (duration > 0L) (duration - position) / 1000.0 else Double.POSITIVE_INFINITY
            val shouldPrefetch = position >= 2000L || (remaining > 0 && remaining <= 45.0)
            if (!shouldPrefetch) continue
            for (offset in 1..count) {
                val next = detailNow.episodes.firstOrNull { it.index == currentEpisodeIndex + offset } ?: continue
                val vid = next.vid
                if (vid.isBlank()) continue
                val key = "${detailNow.seriesId}:$vid"
                if (!prefetchedVids.add(key)) continue
                val ok = runCatching { ApiClient.prefetchMedia(vid) }.isSuccess
                if (!ok) prefetchedVids.remove(key)
            }
            if (remaining > 0 && remaining <= 45.0 && System.currentTimeMillis() - lastNearEndAt >= 20_000L) {
                val next = detailNow.episodes.firstOrNull { it.index == currentEpisodeIndex + 1 }
                if (next?.vid?.isNotBlank() == true) {
                    lastNearEndAt = System.currentTimeMillis()
                    runCatching { ApiClient.prefetchEpisode(next.vid) }
                }
            }
        }
    }
}
