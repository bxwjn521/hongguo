package com.xiaobu.hongguo.phone

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.activity.compose.BackHandler

import android.graphics.Bitmap
import android.content.pm.ActivityInfo
import android.content.ContextWrapper
import android.content.Context
import android.app.Activity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.compose.animation.core.animateFloatAsState
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.hongguotv.core.AppCommentPages
import com.hongguotv.core.Detail
import com.hongguotv.core.RelatedWork
import com.hongguotv.core.RelatedResult
import com.hongguotv.core.Series
import com.hongguotv.core.formatCount
import com.hongguotv.core.TimedComments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

private enum class PlayerPanel { NONE, EPISODES, RELATED, SETTINGS, SPEED, QUALITY, DANMAKU, COMMENTS }
private enum class LandscapePopup { NONE, SPEED, QUALITY, DANMAKU }

internal data class DanmakuItem(val id: String, val text: String, val timeMs: Long)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    player: PhonePlayer,
    onBack: () -> Unit,
) {
    LaunchedEffect(Unit) {
        player.playContext = PlayContext.PLAYER
        player.homeUpcomingProvider = null
    }
    // 播放当前剧时异步预取相关列表及前 3 部相关剧详情/首集片源；切剧时清理旧预取
    val relatedPrefetchSourceId = player.currentDetail?.series?.id ?: player.currentSeries?.id
    LaunchedEffect(relatedPrefetchSourceId) {
        val sourceId = relatedPrefetchSourceId ?: return@LaunchedEffect
        player.clearRelatedPrefetch()
        delay(700)
        val current = player.currentSeries ?: return@LaunchedEffect
        if (current.id != sourceId) return@LaunchedEffect
        val info = withContext(Dispatchers.IO) { runCatching { player.repository.relatedInfo(sourceId) }.getOrNull() }
            ?: return@LaunchedEffect
        if (player.currentSeries?.id != sourceId) return@LaunchedEffect
        val targets = buildRelatedDisplayWorks(current, info.rows, info.currentSeasonIndex, info.currentSeasonLabel)
            .filter { !it.upcoming && it.series.id != sourceId }
            .map { it.series }
            .take(3)
        player.prefetchRelatedSeries(sourceId, targets)
    }
    var upcomingCardBusy by remember { mutableStateOf(false) }
    var upcomingCardError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(player.upcomingNextSeason?.series?.id) {
        upcomingCardBusy = false
        upcomingCardError = null
        val card = player.upcomingNextSeason ?: return@LaunchedEffect
        delay(10000)
        if (!upcomingCardBusy && player.upcomingNextSeason?.series?.id == card.series.id) {
            // 时限内无操作：自动越过弹窗中间层，直接进入下一部第一集
            player.advancePastUpcomingNextSeason()
        }
    }
    var collapsed by remember { mutableStateOf(false) }
    var landscapeHidden by remember { mutableStateOf(false) }
    var danmakuComposing by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var lockedChromeVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf(PlayerPanel.NONE) }
    var novelBook by remember(player.currentSeries?.id) { mutableStateOf<com.hongguotv.core.TomatoBook?>(null) }
    var novelBookId by remember(player.currentSeries?.id) { mutableStateOf<String?>(null) }
    var novelResolveTick by remember(player.currentSeries?.id) { mutableIntStateOf(0) }
    var showNovelDetail by remember { mutableStateOf(false) }
    var novelReaderBook by remember { mutableStateOf<com.hongguotv.core.TomatoBook?>(null) }
    var showTomatoLogin by remember { mutableStateOf(false) }
    var openNovelAfterLogin by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var episodeSwipeDragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var rootWidth by remember { mutableStateOf(0) }
    var rootHeight by remember { mutableStateOf(0) }
    var fastForwarding by remember { mutableStateOf(false) }
    var seekThumb by remember { mutableStateOf<Bitmap?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = remember(context) { context.findActivity() }
    var rotateMode by remember { mutableIntStateOf(0) } // 0 竖屏，1 左横屏，2 右横屏
    var landscapePopup by remember { mutableStateOf(LandscapePopup.NONE) }
    var showDownloadDialog by remember { mutableStateOf(false) }
    fun openDownloadConfirm() {
        val s = player.currentSeries ?: return
        when {
            DownloadManager.isCached(s.id) -> {
                landscapePopup = LandscapePopup.NONE
                Toast.makeText(context, "该剧已下载到本地，如需重新下载请先在“本地”删除已缓存", Toast.LENGTH_SHORT).show()
            }
            DownloadManager.isQueued(s.id) -> {
                landscapePopup = LandscapePopup.NONE
                Toast.makeText(context, "该剧正在下载中，如需重新下载请先在“本地”删除下载任务", Toast.LENGTH_SHORT).show()
            }
            else -> {
                landscapePopup = LandscapePopup.NONE
                showDownloadDialog = true
            }
        }
    }
    var popupSpeedRect by remember { mutableStateOf<Rect?>(null) }
    var popupQualityRect by remember { mutableStateOf<Rect?>(null) }
    var popupDanmakuRect by remember { mutableStateOf<Rect?>(null) }
    var popupWidth by remember { mutableIntStateOf(0) }
    var popupHeight by remember { mutableIntStateOf(0) }
    var landscapeRelated by remember { mutableStateOf<RelatedResult?>(null) }
    var landscapeRelatedSource by remember { mutableStateOf("") }
    var landscapeRelatedLoading by remember { mutableStateOf(false) }
    var landscapeRelatedError by remember { mutableStateOf<String?>(null) }
    fun exitLandscape() {
        rotateMode = 0
        locked = false
        lockedChromeVisible = true
        landscapeHidden = false
        panel = PlayerPanel.NONE
        landscapePopup = LandscapePopup.NONE
        runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
    fun toggleLandscape(mode: Int) {
        if (rotateMode == mode) {
            exitLandscape()
            return
        }
        rotateMode = mode
        val target = if (mode == 1) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        runCatching { activity?.requestedOrientation = target }
    }
    fun updateSystemBars() {
        val w = activity?.window ?: return
        val controller = WindowCompat.getInsetsController(w, w.decorView)
        if (rotateMode != 0 && landscapeHidden && !(locked && lockedChromeVisible)) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    LaunchedEffect(rotateMode, landscapeHidden, locked, lockedChromeVisible) { updateSystemBars() }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            runCatching {
                val w = activity?.window
                if (w != null) WindowCompat.getInsetsController(w, w.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    val liftDp = with(LocalDensity.current) { 8f.toDp() }
    val verticalVideo = (player.currentVideoRatio() ?: 0.5f) <= 1.05f
    val lift = if (verticalVideo && (rootWidth == 0 || rootWidth <= rootHeight)) liftDp else 0.dp
    val landscapeMode = rotateMode != 0
    val horizontalVideo = (player.currentVideoRatio() ?: (9f / 16f)) > 1.05f
    val horizontalTopPanel = !landscapeMode && horizontalVideo &&
        (panel == PlayerPanel.COMMENTS || panel == PlayerPanel.EPISODES || panel == PlayerPanel.RELATED)
    val chromeHidden = if (landscapeMode) landscapeHidden else collapsed
    LaunchedEffect(rotateMode, landscapeHidden, panel) {
        if (rotateMode == 0 || landscapeHidden || panel != PlayerPanel.NONE) {
            landscapePopup = LandscapePopup.NONE
        }
    }
    // 锁定状态下解锁按钮和系统信息 3 秒无操作自动隐藏
    LaunchedEffect(landscapeMode, locked, lockedChromeVisible, interactionTick) {
        if (!landscapeMode || !locked || !lockedChromeVisible) return@LaunchedEffect
        delay(3000)
        if (landscapeMode && locked && lockedChromeVisible) lockedChromeVisible = false
    }
    // 横屏模式 3 秒无操作自动隐藏元素（弹窗/侧边栏/输入中/拖动进度时不隐藏）
    LaunchedEffect(landscapeMode, landscapeHidden, locked, interactionTick, panel, danmakuComposing, landscapePopup, dragging, showDownloadDialog) {
        if (!landscapeMode || landscapeHidden || locked) return@LaunchedEffect
        if (panel != PlayerPanel.NONE || danmakuComposing || landscapePopup != LandscapePopup.NONE || dragging || showDownloadDialog) {
            return@LaunchedEffect
        }
        delay(3000)
        if (landscapeMode && !landscapeHidden && !locked && panel == PlayerPanel.NONE &&
            !danmakuComposing && landscapePopup == LandscapePopup.NONE && !dragging && !showDownloadDialog
        ) {
            landscapeHidden = true
        }
    }
    LaunchedEffect(landscapeMode, panel, player.currentSeries?.id) {
        if (!landscapeMode || panel != PlayerPanel.RELATED) return@LaunchedEffect
        val s = player.currentSeries ?: return@LaunchedEffect
        if (landscapeRelatedSource != s.id) {
            landscapeRelated = null
            landscapeRelatedSource = ""
        }
        landscapeRelatedLoading = true
        landscapeRelatedError = null
        // 先取主相关列表立即展示，再后台补全季信息和分组
        val base = withContext(Dispatchers.IO) { runCatching { player.repository.relatedBase(s.id) } }
        base.onSuccess {
            if (player.currentSeries?.id == s.id) {
                landscapeRelated = it
                landscapeRelatedSource = s.id
            }
        }
        val result = withContext(Dispatchers.IO) { runCatching { player.repository.relatedInfo(s.id) } }
        result.onSuccess {
            if (player.currentSeries?.id == s.id) {
                landscapeRelated = it
                landscapeRelatedSource = s.id
            }
        }.onFailure {
            if (landscapeRelated == null) landscapeRelatedError = it.message ?: "相关剧集加载失败"
        }
        landscapeRelatedLoading = false
    }
    val currentThumbs = player.currentThumbs
    val localPreviewFile = remember(player.currentSeries?.id, player.currentEpisodeIndex, player.currentVid) {
        val s = player.currentSeries ?: return@remember null
        DownloadManager.localFile(s.id, player.currentEpisodeIndex)
    }
    LaunchedEffect(player.currentVid, currentThumbs) {
        val thumbs = currentThumbs ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { SeekPreviewLoader.prefetch(context, thumbs) }
    }
    LaunchedEffect(player.currentVid, currentThumbs, localPreviewFile?.absolutePath) {
        if (currentThumbs != null) {
            snapshotFlow {
                val thumbs = player.currentThumbs
                val total = player.durationMs
                if (!dragging || thumbs == null || total <= 0L) -1
                else SeekPreviewLoader.thumbIndex(thumbs, (dragValue / total.toFloat()).coerceIn(0f, 1f))
            }.distinctUntilChanged().collectLatest { index ->
                if (index < 0) {
                    seekThumb = null
                    return@collectLatest
                }
                val thumbs = player.currentThumbs ?: return@collectLatest
                seekThumb = withContext(Dispatchers.IO) { SeekPreviewLoader.loadCell(context, thumbs, index) }
            }
        } else if (localPreviewFile != null) {
            // 本地缓存剧集：不走云端缩略图，直接从本地 MP4 取帧
            val path = localPreviewFile.absolutePath
            snapshotFlow {
                val total = player.durationMs
                if (!dragging || total <= 0L) -1L
                else dragValue.coerceIn(0f, total.toFloat()).toLong()
            }.distinctUntilChanged().collectLatest { timeMs ->
                if (timeMs < 0L) {
                    seekThumb = null
                    return@collectLatest
                }
                delay(50)
                seekThumb = withContext(Dispatchers.IO) {
                    LocalSeekPreviewLoader.frame(path, timeMs)
                }
            }
        } else {
            seekThumb = null
        }
    }

    val series = player.currentSeries
    LaunchedEffect(series?.id, TomatoAccountManager.signedIn, novelResolveTick) {
        val sid = series?.id ?: return@LaunchedEffect
        if (TomatoAccountManager.signedIn) {
            val book =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.resolveRelatedBook(sid) }.getOrNull()
                }
            novelBook = book
            novelBookId = book?.id
            if (book != null && openNovelAfterLogin) {
                openNovelAfterLogin = false
                showNovelDetail = true
            } else if (book == null) {
                openNovelAfterLogin = false
            }
        } else {
            val id =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.relatedBookId(sid) }.getOrNull()
                }
            novelBookId = id
            novelBook = null
        }
    }
    fun openNovelFromPlayer() {
        // 横屏模式下点击原著：先退回竖屏，小说详情/阅读页仅支持竖屏
        if (rotateMode != 0) exitLandscape()
        if (TomatoAccountManager.signedIn) {
            val book = novelBook
            if (book != null) {
                showNovelDetail = true
            } else {
                novelResolveTick++
            }
        } else {
            Toast.makeText(context, "请先登录番茄账号", Toast.LENGTH_SHORT).show()
        }
    }
    val novelAvailable = novelBook != null || novelBookId != null
    val detail = player.currentDetail
    val vid = player.currentVid
    val duration = player.durationMs
    // 首页带首集 vid 秒开时可能先拿到只有 1 集的占位详情；进入播放页后补拉完整选集，
    // 避免标题上方集数和选集面板只剩 1 集。
    LaunchedEffect(series?.id, detail?.episodes?.size) {
        val s = series ?: return@LaunchedEffect
        val d = player.currentDetail ?: return@LaunchedEffect
        if (d.episodes.size > 1) return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) { player.repository.detail(s) }
        }.getOrNull()?.takeIf { it.episodes.isNotEmpty() }?.let { full ->
            player.rememberDetail(s, full)
            player.updateCurrentDetail(s, full)
            if (player.currentSeries?.id == s.id && player.currentEpisodeIndex >= full.episodes.size) {
                player.play(s, full, 0, 0L, autoPlay = true)
            }
        }
    }
    var commentTotal by remember { mutableStateOf(0L) }
    var likeCount by remember(series?.id) { mutableStateOf(0L) }
    var favoriteCount by remember(series?.id) { mutableStateOf(0L) }
    LaunchedEffect(series?.id, detail?.likeCount) { likeCount = detail?.likeCount ?: 0L }
    LaunchedEffect(series?.id, detail?.favoriteCount) { favoriteCount = detail?.favoriteCount ?: 0L }
    var commentComposerActive by remember { mutableStateOf(false) }
    var commentCollapseTick by remember { mutableStateOf(0) }
    var commentEmojiOpen by remember { mutableStateOf(false) }
    val playBtnLight = rememberPlayButtonLightBackground(
        player,
        paused = !player.playing && !player.loading && player.error == null
    )
    var danmakuDraft by remember { mutableStateOf("") }
    var danmakuSending by remember { mutableStateOf(false) }
    val danmakuFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(danmakuComposing) {
        if (danmakuComposing) {
            delay(80)
            runCatching { danmakuFocus.requestFocus() }
            runCatching { keyboard?.show() }
        }
    }
    val dmImeVisible = WindowInsets.isImeVisible
    val dmImeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    var dmWasImeVisible by remember { mutableStateOf(false) }
    var dmShownImeBottom by remember { mutableStateOf(0) }
    LaunchedEffect(dmImeBottom, dmImeVisible) {
        if (dmImeBottom > dmShownImeBottom) dmShownImeBottom = dmImeBottom
        val hiding = dmShownImeBottom > 0 &&
            (dmImeBottom < dmShownImeBottom || (dmWasImeVisible && !dmImeVisible))
        if (hiding && danmakuComposing) {
            danmakuComposing = false
            dmShownImeBottom = 0
        }
        if (dmImeBottom == 0) dmShownImeBottom = 0
        dmWasImeVisible = dmImeVisible
    }
    LaunchedEffect(panel) {
        player.loopCurrentEpisode = panel == PlayerPanel.COMMENTS
    }
    BackHandler(enabled = locked || danmakuComposing || panel != PlayerPanel.NONE || collapsed || rotateMode != 0) {
        when {
            // 锁定状态下返回键/手势返回无效
            landscapeMode && locked -> Unit
            danmakuComposing -> {
                danmakuComposing = false
                runCatching { keyboard?.hide() }
            }
            panel == PlayerPanel.COMMENTS -> {
                if (commentComposerActive) commentCollapseTick++ else panel = PlayerPanel.NONE
            }
            panel != PlayerPanel.NONE -> panel = PlayerPanel.NONE
            // 横屏模式下返回键/系统返回手势只退出横屏，不退出播放页回主页
            rotateMode != 0 -> exitLandscape()
            collapsed -> collapsed = false
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { player.loopCurrentEpisode = false }
    }
    var activePanelHeightPx by remember { mutableIntStateOf(0) }
    val cfgNow = LocalConfiguration.current
    val densityNow = LocalDensity.current
    val screenWpx = with(densityNow) { cfgNow.screenWidthDp.dp.toPx() }
    val screenHpx = with(densityNow) { cfgNow.screenHeightDp.dp.toPx() }
    // 缩放/位移以实际根布局尺寸为基准，避免系统栏、刘海或 edge-to-edge 机型上
    // Configuration 尺寸与画布实际尺寸不一致导致画布和进度条整体偏移。
    val layoutWpx = if (rootWidth > 1) rootWidth.toFloat() else screenWpx
    val layoutHpx = if (rootHeight > 1) rootHeight.toFloat() else screenHpx
    val portraitPanelOpen = !landscapeMode &&
        (panel == PlayerPanel.COMMENTS || panel == PlayerPanel.EPISODES || panel == PlayerPanel.RELATED)
    val panelCoverPx = if (activePanelHeightPx > 0) activePanelHeightPx.toFloat() else layoutHpx * 0.55f
    val availableTopPx = if (portraitPanelOpen) {
        (layoutHpx - panelCoverPx).coerceAtLeast(layoutHpx * 0.12f)
    } else layoutHpx
    val nowAspect = player.currentVideoRatio() ?: (9f / 16f)
    val fullDisplayH = minOf(layoutWpx / nowAspect, layoutHpx)
    val targetCommentScale = if (portraitPanelOpen && !horizontalVideo) {
        ((availableTopPx * 0.90f) / fullDisplayH).coerceIn(0.18f, 1f)
    } else 1f
    val targetCommentTransY = if (portraitPanelOpen && !horizontalVideo) {
        availableTopPx / 2f - layoutHpx / 2f
    } else 0f
    val commentScale by animateFloatAsState(targetCommentScale, label = "playerCommentShrink")
    val commentTransY by animateFloatAsState(targetCommentTransY, label = "playerCommentShrinkY")
    LaunchedEffect(series?.id, vid) {
        commentTotal = 0L
        if (series != null && vid.isNotBlank()) {
            runCatching {
                withContext(Dispatchers.IO) { AppCommentPages().read(series.id, vid, "", false) }
            }.onSuccess { commentTotal = it.optLong("total", 0L) }
        }
    }

    val danmakuItems = remember { mutableStateListOf<DanmakuItem>() }
    LaunchedEffect(vid, duration) {
        danmakuItems.clear()
        if (vid.isBlank() || series == null || duration <= 0L || duration > 86_400_000L) return@LaunchedEffect
        val loaded = runCatching {
            withContext(Dispatchers.IO) {
                TimedComments(player.repository.http).read(series.id, vid, 0L, duration, "")
            }
        }.getOrNull() ?: return@LaunchedEffect
        val arr: JSONArray = loaded.optJSONArray("items") ?: return@LaunchedEffect
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val text = o.optString("text")
            val time = o.optLong("timeMS", -1L)
            if (id.isNotBlank() && text.isNotBlank() && time >= 0L) {
                danmakuItems.add(DanmakuItem(id, text, time))
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { rootWidth = it.width; rootHeight = it.height }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.any { it.pressed }
                        val prevPressed = event.changes.any { it.previousPressed }
                        if (pressed != prevPressed) interactionTick++
                    }
                }
            }
            .pointerInput(panel, rotateMode, landscapePopup, locked, landscapeMode) {
                if (panel != PlayerPanel.NONE || landscapePopup != LandscapePopup.NONE) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (down.isConsumed) return@awaitEachGesture
                    val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: return@withTimeoutOrNull 2
                            if (change.isConsumed) return@withTimeoutOrNull 2
                            if (!change.pressed) return@withTimeoutOrNull 0
                            val dx = kotlin.math.abs(change.position.x - down.position.x)
                            val dy = kotlin.math.abs(change.position.y - down.position.y)
                            if (dx > viewConfiguration.touchSlop || dy > viewConfiguration.touchSlop) {
                                return@withTimeoutOrNull 1
                            }
                        }
                        1
                    }
                    if (landscapeMode && locked) {
                        if (early == 0) {
                            lockedChromeVisible = !lockedChromeVisible
                            interactionTick++
                            return@awaitEachGesture
                        }
                        // 锁定状态：保留长按 3 倍速快进与上下滑锁定/解锁倍速，禁用手势切集和拖动进度条。
                        if (early != null) return@awaitEachGesture
                    } else if (early == 0) {
                        if (rotateMode == 0) {
                            player.togglePlay()
                            return@awaitEachGesture
                        }
                        // 横屏模式：双击播放/暂停，单击唤起/隐藏各个元素
                        val doubleTap = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
                            val secondDown = awaitFirstDown(requireUnconsumed = false)
                            if (secondDown.isConsumed) return@withTimeoutOrNull false
                            var valid = true
                            var released = false
                            while (!released) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == secondDown.id }
                                if (ch == null) { valid = false; break }
                                if (!ch.pressed) {
                                    released = true
                                } else {
                                    val dx2 = kotlin.math.abs(ch.position.x - down.position.x)
                                    val dy2 = kotlin.math.abs(ch.position.y - down.position.y)
                                    if (dx2 > viewConfiguration.touchSlop * 2 ||
                                        dy2 > viewConfiguration.touchSlop * 2) {
                                        valid = false
                                        break
                                    }
                                }
                            }
                            valid
                        } == true
                        if (doubleTap) player.togglePlay() else landscapeHidden = !landscapeHidden
                        return@awaitEachGesture
                    }
                    if (early != null) return@awaitEachGesture
                    // 长按：先临时快进；若继续拖动则切换为拖动进度条
                    fastForwarding = true
                    player.beginFastForward(3f)
                    var scrubbing = false
                    var verticalLocked = false
                    var startX = down.position.x
                    var startY = down.position.y
                    val basePos = player.positionMs
                    var scrubPos = basePos
                    if (rootWidth <= 0) rootWidth = 1
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val dxNow = change.position.x - startX
                        val dyNow = change.position.y - startY
                        if (!scrubbing && !verticalLocked &&
                            kotlin.math.abs(dyNow) > viewConfiguration.touchSlop &&
                            kotlin.math.abs(dyNow) > kotlin.math.abs(dxNow)
                        ) {
                            verticalLocked = true
                            fastForwarding = false
                            player.endFastForward()
                            if (dyNow < 0f) {
                                player.setRate(2f)
                                Toast.makeText(context, "已锁定 2.0 倍速", Toast.LENGTH_SHORT).show()
                            } else {
                                player.setRate(1f)
                                Toast.makeText(context, "已恢复 1.0 倍速", Toast.LENGTH_SHORT).show()
                            }
                        }
                        if (!scrubbing && !verticalLocked && !(landscapeMode && locked) &&
                            kotlin.math.abs(dxNow) > viewConfiguration.touchSlop
                        ) {
                            scrubbing = true
                            fastForwarding = false
                            player.endFastForward()
                            dragging = true
                            dragValue = basePos.toFloat()
                            scrubPos = basePos
                        }
                        if (scrubbing) {
                            val total = player.durationMs.coerceAtLeast(1L)
                            val target = (basePos + (dxNow / rootWidth.toFloat() * total)).toLong()
                                .coerceIn(0L, total)
                            scrubPos = target
                            dragValue = target.toFloat()
                        }
                        change.consume()
                    }
                    if (scrubbing) {
                        dragging = false
                        player.seekTo(scrubPos)
                    } else if (fastForwarding) {
                        fastForwarding = false
                        player.endFastForward()
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = commentScale
                    scaleX = s
                    scaleY = s
                    translationY = commentTransY
                }
        ) {
        val sidebarWidthNow = landscapeSidebarWidth()
        val sidebarReserveNow = sidebarWidthNow + 10.dp
        val reserveLeft = landscapeMode && panel == PlayerPanel.RELATED
        val reserveRight = landscapeMode && (panel == PlayerPanel.EPISODES || panel == PlayerPanel.COMMENTS)
        val commentBottomPad = if (horizontalTopPanel) {
            val fallbackPx = layoutHpx * 0.55f
            with(LocalDensity.current) {
                (if (activePanelHeightPx > 0) activePanelHeightPx.toFloat() else fallbackPx).toDp()
            }
        } else 0.dp
        // 当前视频画布矩形：翻页容器只覆盖这块画布，切集时新画面从画布底边进入而不是屏幕底部
        val rectDensity = LocalDensity.current
        val reserveLeftPx = if (reserveLeft) with(rectDensity) { sidebarReserveNow.toPx() } else 0f
        val reserveRightPx = if (reserveRight) with(rectDensity) { sidebarReserveNow.toPx() } else 0f
        val commentBottomPadPx = with(rectDensity) { commentBottomPad.toPx() }
        val canvasWpx = (rootWidth.toFloat() - reserveLeftPx - reserveRightPx).coerceAtLeast(1f)
        val canvasHpx = (rootHeight.toFloat() - commentBottomPadPx).coerceAtLeast(1f)
        val videoAspect = player.currentVideoRatio() ?: (9f / 16f)
        val rectContainerAspect = canvasWpx / canvasHpx
        val videoDispW = if (videoAspect >= rectContainerAspect) canvasWpx else canvasHpx * videoAspect
        val videoDispH = if (videoAspect >= rectContainerAspect) canvasWpx / videoAspect else canvasHpx
        val videoShiftFraction = when {
            horizontalTopPanel -> -0.10f
            landscapeMode -> 0f
            else -> 0.12f
        }
        val videoShiftY = when {
            videoAspect > 1.05f -> -canvasHpx * videoShiftFraction
            canvasWpx <= canvasHpx -> -8f
            else -> 0f
        }
        val videoOffsetX = with(rectDensity) { ((canvasWpx - videoDispW) / 2f).toDp() }
        val videoOffsetY = with(rectDensity) { ((canvasHpx - videoDispH) / 2f + videoShiftY).toDp() }
        val videoRectW = with(rectDensity) { videoDispW.toDp() }
        val videoRectH = with(rectDensity) { videoDispH.toDp() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = if (reserveLeft) sidebarReserveNow else 0.dp,
                    end = if (reserveRight) sidebarReserveNow else 0.dp,
                    bottom = commentBottomPad
                )
        ) {
        val d = detail
        if (d != null && d.episodes.isNotEmpty()) {
            // Pager 按剧集隔离：切到上一部/下一部时以目标集为初始页，避免旧剧页码触发错误切回第一集
            val pagerSeriesId = d.series.id
            val pagerState = key(pagerSeriesId) {
                rememberPagerState(
                    initialPage = player.currentEpisodeIndex.coerceIn(0, d.episodes.lastIndex),
                    pageCount = { d.episodes.size }
                )
            }
            var pagerProgrammaticSync by remember(pagerSeriesId, pagerState) { mutableStateOf(false) }
            LaunchedEffect(player.currentEpisodeIndex, d.episodes.size, pagerState) {
                val target = player.currentEpisodeIndex.coerceIn(0, (d.episodes.size - 1).coerceAtLeast(0))
                if (pagerState.currentPage != target && !pagerState.isScrollInProgress) {
                    pagerProgrammaticSync = true
                    try {
                        pagerState.scrollToPage(target)
                    } finally {
                        pagerProgrammaticSync = false
                    }
                }
            }
            LaunchedEffect(pagerSeriesId, d.episodes.size, pagerState) {
                // 只有松手且翻页停稳后才切集，拖动过程中继续播放当前视频
                snapshotFlow {
                    Triple(
                        pagerState.currentPage,
                        pagerState.isScrollInProgress,
                        episodeSwipeDragging
                    )
                }.collect { (page, scrolling, swipeDragging) ->
                    if (scrolling || swipeDragging || pagerProgrammaticSync) return@collect
                    val dNow = player.currentDetail ?: return@collect
                    val sNow = player.currentSeries ?: return@collect
                    // 忽略旧剧 Pager 的延迟页码事件，避免刚切到上一部又被切回第一集
                    if (sNow.id != pagerSeriesId || dNow.series.id != pagerSeriesId) return@collect
                    if (page in dNow.episodes.indices && page != player.currentEpisodeIndex) {
                        val resumeMs = LocalStore.episodeProgressMs(sNow.id, page)
                        player.play(sNow, dNow, page, resumeMs, true)
                    }
                }
            }
            VerticalPager(
                state = pagerState,
                modifier = Modifier
                    .offset(x = videoOffsetX, y = videoOffsetY)
                    .size(width = videoRectW, height = videoRectH)
                    .clipToBounds(),
                userScrollEnabled = false,
                beyondViewportPageCount = if (rotateMode == 0) 1 else 0
            ) { page ->
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    if (page == player.currentEpisodeIndex) {
                        VideoSurface(player.exo, Modifier.fillMaxSize(), fitContain = true, portraitShiftFraction = 0f, containShift = false)
                    } else if (
                        page == player.currentEpisodeIndex + 1 &&
                        player.standbyExo != null &&
                        player.standbySeriesIdState == player.currentSeries?.id
                    ) {
                        player.standbyExo?.let { VideoSurface(it, Modifier.fillMaxSize(), live = true, fitContain = true, portraitShiftFraction = 0f, containShift = false) }
                    }
                }
            }
            // 覆盖整个画布区域（含画面外空白）的统一切集手势：短距离/快滑即可触发，松手后才切集。
            // 横屏锁定状态下禁用上下滑切集，只能靠自动连播推进。
            if (panel == PlayerPanel.NONE && !(landscapeMode && locked)) {
                val swipeThresholdPx = minOf(videoDispH * 0.10f, with(LocalDensity.current) { 72.dp.toPx() })
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .pointerInput(pagerState, panel, d.episodes.size, videoDispH, swipeThresholdPx, landscapeMode, locked) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val startPage = pagerState.currentPage
                                var dragging = false
                                var total = 0f
                                var lastY = down.position.y
                                var lastTime = down.uptimeMillis
                                var velocity = 0f
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    val dxTotal = change.position.x - down.position.x
                                    val dyTotal = change.position.y - down.position.y
                                    val dy = change.position.y - lastY
                                    val now = change.uptimeMillis
                                    val dt = (now - lastTime).coerceAtLeast(1L)
                                    if (!dragging) {
                                        if (kotlin.math.abs(dxTotal) > viewConfiguration.touchSlop &&
                                            kotlin.math.abs(dxTotal) > kotlin.math.abs(dyTotal)
                                        ) break
                                        if (kotlin.math.abs(dyTotal) > viewConfiguration.touchSlop) {
                                            dragging = true
                                            episodeSwipeDragging = true
                                        }
                                    }
                                    if (dragging) {
                                        if (dy != 0f) {
                                            pagerState.dispatchRawDelta(-dy)
                                            // 累加原始手势位移，避免翻到首/末页后 pager 不消费导致边缘滑动无法识别
                                            total += -dy
                                            velocity = dy / dt * 1000f
                                            lastY = change.position.y
                                            lastTime = now
                                        }
                                        change.consume()
                                    }
                                    if (!change.pressed) break
                                }
                                if (dragging) {
                                    val scrollVelocity = -velocity
                                    val direction = when {
                                        total >= swipeThresholdPx ||
                                            (scrollVelocity >= 350f && total > 0f) -> 1
                                        total <= -swipeThresholdPx ||
                                            (scrollVelocity <= -350f && total < 0f) -> -1
                                        else -> 0
                                    }
                                    if (direction == -1 && startPage == 0) {
                                        // 第一部往回滑：返回上一部的最后一集
                                        episodeSwipeDragging = false
                                        scope.launch { player.playPreviousSeriesLastEpisode() }
                                    } else if (direction == 1 && startPage >= d.episodes.lastIndex) {
                                        // 最后一集向前滑：与自动连播相同逻辑，进入下一季或列表下一部的第一集
                                        episodeSwipeDragging = false
                                        scope.launch { player.playNextAfterLastEpisode() }
                                    } else {
                                        val target = (startPage + direction)
                                            .coerceIn(0, d.episodes.lastIndex)
                                        scope.launch {
                                            try {
                                                pagerState.animateScrollToPage(target)
                                            } finally {
                                                episodeSwipeDragging = false
                                            }
                                        }
                                    }
                                }
                            }
                        }
                )
            }
        } else {
            VideoSurface(player.exo, Modifier.fillMaxSize(), fitContain = true, portraitShiftFraction = when { horizontalTopPanel -> -0.10f; landscapeMode -> 0f; else -> 0.12f })
        }
        }

        // 长按 3 倍速提示不受横屏自动隐藏控制，长按期间始终显示。
        if (fastForwarding) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = (36.dp - lift).coerceAtLeast(0.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x99000000))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("快进 3x", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text("上下滑锁定/解锁倍速", color = Color(0xFFD8D8DC), fontSize = 12.sp)
            }
        }

        // 弹幕是否显示只由弹幕设置和加载状态决定，不随横屏控制元素自动隐藏。
        if (player.danmakuEnabled && danmakuItems.isNotEmpty() && !player.loading && player.error == null) {
            DanmakuOverlay(player, danmakuItems)
        }

        if (!chromeHidden && !dragging && (panel == PlayerPanel.NONE || landscapeMode)) {
        if (player.loading) {
            Column(Modifier.align(Alignment.Center).offset(y = -lift), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Accent)
                Spacer(Modifier.height(10.dp))
                Text("正在取链接并解密…", color = Color.White, fontSize = 13.sp)
            }
        } else if (player.error != null) {
            Column(
                modifier = Modifier.align(Alignment.Center).offset(y = -lift).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(player.error ?: "播放失败", color = Color.White, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                PillButton("重试") {
                    if (series != null && detail != null) {
                        player.play(series, detail, player.currentEpisodeIndex, player.positionMs, autoPlay = true)
                    }
                }
            }
        }

        // 左上角返回按钮（与横屏模式保持同款箭头按钮），后面显示当前第N集
        if (!landscapeMode) {
            val backTopShift = with(LocalDensity.current) { (rootHeight * 0.02f).toDp() }
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 32.dp + backTopShift)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable {
                        player.saveProgress()
                        onBack()
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(30.dp),
                    contentAlignment = Alignment.Center
                ) {
                    LandscapeBackIcon()
                }
                Spacer(Modifier.width(4.dp))
                val epTotal = player.currentDetail?.episodes?.size ?: 0
                val epNo = (player.currentEpisodeIndex + 1)
                    .coerceIn(1, epTotal.coerceAtLeast(1))
                Text(
                    "第${epNo}集",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(end = 6.dp)
                )
            }
        }
        }

        // 暂停时的播放按钮：横屏隐藏所有元素时作为唯一保留的元素
        if (!dragging && !player.playing && !player.loading &&
            player.error == null && ((!landscapeMode && !collapsed) || (landscapeMode && !locked))
        ) {
            // 播放按钮跟随画布变化：按当前画布（含侧边栏缩窄/旋转/上移）的位置和比例同步移动、缩放
            val btnDensity = LocalDensity.current
            val rw = if (rootWidth > 1) rootWidth.toFloat() else 1f
            val rh = if (rootHeight > 1) rootHeight.toFloat() else 1f
            val commentBottomPadPx = with(btnDensity) { commentBottomPad.toPx() }
            val reserveWidthDp = landscapeSidebarWidth() + 10.dp
            val reserveLeftPx = if (landscapeMode && panel == PlayerPanel.RELATED) {
                with(btnDensity) { reserveWidthDp.toPx() }
            } else 0f
            val reserveRightPx = if (landscapeMode && (panel == PlayerPanel.EPISODES || panel == PlayerPanel.COMMENTS)) {
                with(btnDensity) { reserveWidthDp.toPx() }
            } else 0f
            val canvasW = (rw - reserveLeftPx - reserveRightPx).coerceAtLeast(1f)
            val canvasH = (rh - commentBottomPadPx).coerceAtLeast(1f)
            val btnAspect = player.currentVideoRatio() ?: (9f / 16f)
            val containerAspect = canvasW / canvasH
            val dispW = if (btnAspect >= containerAspect) canvasW else canvasH * btnAspect
            val dispH = if (btnAspect >= containerAspect) canvasW / btnAspect else canvasH
            val shiftFraction = when {
                horizontalTopPanel -> -0.10f
                landscapeMode -> 0f
                else -> 0.12f
            }
            val shiftY = when {
                btnAspect > 1.05f -> -canvasH * shiftFraction
                canvasW <= canvasH -> -8f
                else -> 0f
            }
            val centerX = reserveLeftPx + canvasW / 2f
            val centerY = canvasH / 2f + shiftY
            val buttonDp = (minOf(dispW, dispH) / btnDensity.density * 0.32f).coerceIn(52f, 121f)
            val offsetX = with(btnDensity) { (centerX - rw / 2f).toDp() }
            val offsetY = with(btnDensity) { (centerY - rh / 2f).toDp() }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = offsetX, y = offsetY)
                    .size(buttonDp.dp)
                    .clip(CircleShape)
                    .background(if (playBtnLight) Color(0xCC2A2A2E) else Color(0xE6F2F2F2))
                    .clickable { player.togglePlay() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "▶",
                    color = if (playBtnLight) Color.White else Color(0xFF1B1B1E),
                    fontSize = (buttonDp * 53f / 121f).sp
                )
            }
        }

        // 横屏模式：顶部返回 + 剧名，进度条两侧时间，底部操作栏（参考官方横屏布局）
        if (landscapeMode && !landscapeHidden && !dragging && panel == PlayerPanel.NONE && series != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 16.dp, top = 32.dp)
                    .zIndex(3f),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .clickable {
                            player.saveProgress()
                            exitLandscape()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    LandscapeBackIcon()
                }
                Spacer(Modifier.width(2.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            player.saveProgress()
                            exitLandscape()
                        }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            series.title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        val officialTop = series.officialBadge.trim()
                        if (officialTop.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                officialTop,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (officialTop.contains("新剧") || officialTop.contains("今日上新")) Color(0xFF00AE83) else Accent)
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    val dTop = player.currentDetail
                    val epTextTop = if (dTop != null && player.currentSeries?.id == series.id) {
                        "第 ${(player.currentEpisodeIndex + 1).coerceIn(1, dTop.episodes.size.coerceAtLeast(1))} 集 / 共 ${dTop.episodes.size} 集"
                    } else if (series.tags.isNotBlank()) {
                        series.tags
                    } else {
                        "短剧"
                    }
                    Text(
                        epTextTop,
                        color = Color(0xD9FFFFFF),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (novelAvailable) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 88.dp)
                        .zIndex(3f),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x66000000))
                            .clickable { openNovelFromPlayer() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NovelActionIcon(iconSize = 16.dp)
                        Spacer(Modifier.width(4.dp))
                        Text("原著", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (!danmakuComposing) {
                val maxValue = player.durationMs.coerceAtLeast(0L)
                val curValue = player.positionMs.coerceIn(0L, maxValue)
                Text(
                    formatTime(curValue),
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 60.dp)
                        .zIndex(3f)
                )
                Text(
                    formatTime(maxValue),
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 60.dp)
                        .zIndex(3f)
                )
            }

            if (!danmakuComposing) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                        .height(48.dp)
                        .zIndex(3f)
                ) {
                    LandscapeTextButton(
                        "相关剧集",
                        active = panel == PlayerPanel.RELATED,
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        landscapePopup = LandscapePopup.NONE
                        panel = PlayerPanel.RELATED
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .height(36.dp)
                            .width(220.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x55000000))
                            .clickable {
                                landscapePopup = LandscapePopup.NONE
                                if (!AccountManager.signedIn) {
                                    Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                                } else {
                                    danmakuComposing = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("发条友善的弹幕吧", color = Color(0xD9FFFFFF), fontSize = 13.sp, maxLines = 1)
                    }
                    Row(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        LandscapeTextButton(
                            formatRate(player.playbackRate),
                            active = landscapePopup == LandscapePopup.SPEED,
                            modifier = Modifier.onGloballyPositioned { popupSpeedRect = it.boundsInRoot() }
                        ) {
                            landscapePopup = if (landscapePopup == LandscapePopup.SPEED) LandscapePopup.NONE else LandscapePopup.SPEED
                        }
                        LandscapeTextButton(
                            "${player.maxQuality}P",
                            active = landscapePopup == LandscapePopup.QUALITY,
                            modifier = Modifier.onGloballyPositioned { popupQualityRect = it.boundsInRoot() }
                        ) {
                            landscapePopup = if (landscapePopup == LandscapePopup.QUALITY) LandscapePopup.NONE else LandscapePopup.QUALITY
                        }
                        LandscapeTextButton(
                            "下载",
                            active = showDownloadDialog
                        ) { openDownloadConfirm() }
                        LandscapeTextButton(
                            "弹幕设置",
                            active = landscapePopup == LandscapePopup.DANMAKU,
                            modifier = Modifier.onGloballyPositioned { popupDanmakuRect = it.boundsInRoot() }
                        ) {
                            landscapePopup = if (landscapePopup == LandscapePopup.DANMAKU) LandscapePopup.NONE else LandscapePopup.DANMAKU
                        }
                        LandscapeTextButton(
                            "选集",
                            active = panel == PlayerPanel.EPISODES
                        ) {
                            landscapePopup = LandscapePopup.NONE
                            panel = PlayerPanel.EPISODES
                        }
                    }
                }

                if (landscapePopup != LandscapePopup.NONE) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(8f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { landscapePopup = LandscapePopup.NONE }
                    )
                    val anchor = when (landscapePopup) {
                        LandscapePopup.SPEED -> popupSpeedRect
                        LandscapePopup.QUALITY -> popupQualityRect
                        LandscapePopup.DANMAKU -> popupDanmakuRect
                        else -> null
                    }
                    if (anchor != null) {
                        val marginPx = with(LocalDensity.current) { 8.dp.toPx() }
                        val gapPx = with(LocalDensity.current) { 8.dp.toPx() }
                        LandscapePopupCard(
                            popup = landscapePopup,
                            player = player,
                            onDismiss = { landscapePopup = LandscapePopup.NONE },
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset {
                                    val w = popupWidth
                                    val h = popupHeight
                                    val x = (anchor.center.x - w / 2f)
                                        .coerceIn(marginPx, (rootWidth - w - marginPx).coerceAtLeast(marginPx))
                                    val y = (anchor.top - h - gapPx).coerceAtLeast(marginPx)
                                    IntOffset(x.roundToInt(), y.roundToInt())
                                }
                                .onSizeChanged { popupWidth = it.width; popupHeight = it.height }
                                .zIndex(9f)
                        )
                    }
                }
            }
        }

        if (!collapsed && panel == PlayerPanel.NONE && !landscapeMode) {
            // 进度条下方：选集入口 + 设置按钮 + 收起图标按钮
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 8.dp, bottom = 29.dp + lift),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xCC1B1B1E)),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { panel = PlayerPanel.RELATED },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "相关剧集",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(20.dp)
                            .background(Color(0x33FFFFFF))
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { panel = PlayerPanel.EPISODES },
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "选集",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.width(4.dp))
                            ChevronUpIcon()
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { openDownloadConfirm() },
                    contentAlignment = Alignment.Center
                ) { DownloadActionIcon() }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { panel = PlayerPanel.SETTINGS },
                    contentAlignment = Alignment.Center
                ) { SettingsIcon() }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            panel = PlayerPanel.NONE
                            collapsed = true
                        },
                    contentAlignment = Alignment.Center
                ) { CollapseIcon() }
            }
        }

        // 横屏视频画布下方：手动选择左横屏 / 右横屏（不依赖系统水平仪自动旋转）
        val videoRatio = player.currentVideoRatio()
        if (!collapsed && !dragging && panel == PlayerPanel.NONE && !danmakuComposing &&
            rotateMode == 0 && rootWidth > 0 && rootHeight > 0 && rootWidth <= rootHeight &&
            videoRatio != null && videoRatio > 1.05f
        ) {
            val landscapeLayout = rootWidth > rootHeight
            val density = LocalDensity.current
            val containerRatio = rootWidth.toFloat() / rootHeight.toFloat()
            val displayH = if (videoRatio >= containerRatio) rootWidth / videoRatio else rootHeight.toFloat()
            val displayW = if (videoRatio >= containerRatio) rootWidth.toFloat() else rootHeight * videoRatio
            val sideInset = with(density) {
                ((rootWidth - displayW) / 2f).coerceAtLeast(0f).toDp() + 12.dp
            }
            val rowModifier = if (landscapeLayout) {
                // 已横屏时放到上方左右对齐，避开底部控制栏
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, top = 80.dp)
            } else {
                val canvasBottomPx = rootHeight * 0.5f + displayH * 0.5f - rootHeight * 0.12f
                val topDp = with(density) { (canvasBottomPx + 10.dp.toPx()).toDp() }
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = sideInset, end = sideInset, top = topDp)
            }
            Row(
                modifier = rowModifier.zIndex(3f),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                RotateScreenButton("左横屏", clockwise = false, active = rotateMode == 1) { toggleLandscape(1) }
                RotateScreenButton("右横屏", clockwise = true, active = rotateMode == 2) { toggleLandscape(2) }
            }
        }

        // 拖动进度时只保留画布、进度条、游标和缩略图（本地缓存直接从本地视频取帧）
        if (panel == PlayerPanel.NONE && dragging && (currentThumbs != null || seekThumb != null || localPreviewFile != null)) {
            val maxValue = if (player.durationMs > 0L) player.durationMs.toFloat() else 1f
            val currentValue = dragValue.coerceIn(0f, maxValue)
            val aspect = currentThumbs?.let {
                it.imgXSize.toFloat() / it.imgYSize.coerceAtLeast(1).toFloat()
            } ?: (player.currentVideoRatio() ?: (9f / 16f))
            val previewH = 150.dp
            val previewW = (previewH * aspect).coerceIn(80.dp, 140.dp)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = (if (collapsed) 58.dp else 100.dp) + lift)
                    .width(previewW),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "${formatTime(currentValue.toLong())}/${formatTime(player.durationMs)}",
                    color = Color(0xFFD8D8DC),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .width(previewW)
                        .height(previewH)
                        .shadow(
                            elevation = 18.dp,
                            shape = RoundedCornerShape(12.dp),
                            ambientColor = Color.White,
                            spotColor = Color.White,
                            clip = false
                        )
                        .border(2.dp, Color.White, RoundedCornerShape(12.dp))
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF151821)),
                    contentAlignment = Alignment.Center
                ) {
                    seekThumb?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                }
            }
        }

        if ((!chromeHidden || dragging) && panel == PlayerPanel.NONE) {
            val maxValue = if (player.durationMs > 0L) player.durationMs.toFloat() else 1f
            val currentValue = if (dragging) dragValue else player.positionMs.toFloat().coerceIn(0f, maxValue)
            val fraction = if (maxValue > 0f) (currentValue / maxValue).coerceIn(0f, 1f) else 0f
            BoxWithConstraints(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(
                        start = if (landscapeMode) 76.dp else 0.dp,
                        end = if (landscapeMode) 76.dp else 0.dp,
                        bottom = when {
                            !landscapeMode && collapsed -> lift
                            landscapeMode -> 68.dp
                            else -> 78.dp + lift
                        }
                    )
                    // 识别区域向上扩展，视觉进度条位置保持不变
                    .height(64.dp)
                    .pointerInput(landscapeMode, panel, collapsed, landscapeHidden, player.currentVid) {
                        if (panel != PlayerPanel.NONE) return@pointerInput
                        val widthPx = size.width.coerceAtLeast(1)
                        // 点击任意位置（包括已播放部分/游标）立即定位并从点击位置开始拖动，松手后跳转
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val max = player.durationMs.coerceAtLeast(1L).toFloat()
                            down.consume()
                            dragging = true
                            dragValue = (down.position.x / widthPx * max).coerceIn(0f, max)
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                dragValue = (change.position.x / widthPx * max).coerceIn(0f, max)
                                if (!change.pressed) break
                            }
                            if (dragging) {
                                dragging = false
                                player.seekTo(dragValue.toLong())
                            }
                        }
                    }
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val barH = if (dragging) 10.dp.toPx() else 3.dp.toPx()
                    val top = size.height - barH
                    val radius = CornerRadius(barH / 2f, barH / 2f)
                    drawRoundRect(
                        color = Color(0x55FFFFFF),
                        topLeft = Offset(0f, top),
                        size = Size(size.width, barH),
                        cornerRadius = radius
                    )
                    val progressW = size.width * fraction
                    if (progressW > 0f) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(0f, top),
                            size = Size(progressW, barH),
                            cornerRadius = radius
                        )
                    }
                    val cx = progressW.coerceIn(0f, size.width)
                    val cy = top + barH / 2f
                    if (dragging) {
                        drawCircle(Color(0x44FFFFFF), radius = 12.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(cx, cy))
                    } else {
                        drawCircle(Color(0x33000000), radius = 6.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(Color.White, radius = 4.5.dp.toPx(), center = Offset(cx, cy))
                    }
                }
            }
        }

        if (!chromeHidden && !dragging && panel == PlayerPanel.NONE && series != null) {
            val fav = LocalStore.isFavorite(series.id)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(
                        end = if (landscapeMode) 14.dp else 8.dp,
                        bottom = if (landscapeMode) 96.dp else 124.dp + lift
                    )
                    .zIndex(3f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (landscapeMode) {
                    FeedActionButton(
                        if (locked) "已锁定" else "锁定",
                        scale = 0.8f,
                        onClick = {
                            if (locked) {
                                locked = false
                                landscapeHidden = false
                            } else {
                                locked = true
                                landscapeHidden = true
                            }
                            lockedChromeVisible = true
                            interactionTick++
                        }
                    ) { LockActionIcon(locked) }
                }
                FeedActionButton(
                    if (commentTotal > 0) formatCount(commentTotal) else "无评论",
                    scale = if (landscapeMode) 0.8f else 1f,
                    onClick = { panel = PlayerPanel.COMMENTS }
                ) { CommentActionIcon() }
                FeedActionButton(
                    if (favoriteCount > 0) formatCount(favoriteCount) else "收藏",
                    scale = if (landscapeMode) 0.8f else 1f,
                    onClick = {
                        if (!AccountManager.signedIn) {
                            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                        } else {
                            val target = !fav
                            LocalStore.toggleFavorite(series)
                            favoriteCount = (favoriteCount + if (target) 1L else -1L).coerceAtLeast(0L)
                            AccountManager.onFavoriteChanged(series, target)
                        }
                    }
                ) { FavoriteActionIcon(fav) }
                val liked = series.id in AccountManager.likedIds
                FeedActionButton(
                    if (likeCount > 0) formatCount(likeCount) else "点赞",
                    scale = if (landscapeMode) 0.8f else 1f,
                    onClick = {
                        if (!AccountManager.signedIn) {
                            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                        } else {
                            val target = !liked
                            likeCount = (likeCount + if (target) 1L else -1L).coerceAtLeast(0L)
                            AccountManager.toggleSeriesLike(series.id, target) { ok, msg ->
                                if (!ok) {
                                    likeCount = (likeCount + if (target) -1L else 1L).coerceAtLeast(0L)
                                    Toast.makeText(context, msg ?: "点赞保存失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                ) { LikeActionIcon(liked) }
            }
        }

        // 进度条上方左侧：弹幕输入入口（弹幕开启时）+ 剧集标题（与主页一致）
        if (!collapsed && !dragging && panel == PlayerPanel.NONE && series != null && !landscapeMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 64.dp, bottom = 88.dp + lift)
                    .zIndex(2f)
            ) {
                if (player.danmakuEnabled) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xCC1B1B1E))
                            .clickable {
                                if (!AccountManager.signedIn) {
                                    Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                                } else {
                                    danmakuComposing = true
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("弹", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Image(
                            painter = painterResource(R.drawable.ic_hg_edit_pen),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(Color.White),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 8.dp, bottom = 8.dp)
                                .size(11.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (novelAvailable) {
                    FeedActionButton("原著", onClick = { openNovelFromPlayer() }) { NovelActionIcon() }
                    Spacer(Modifier.height(2.dp))
                }
                val d = player.currentDetail
                val epText = if (d != null && player.currentSeries?.id == series.id) {
                    "第 ${(player.currentEpisodeIndex + 1).coerceIn(1, d.episodes.size.coerceAtLeast(1))} 集 / 共 ${d.episodes.size} 集"
                } else if (series.tags.isNotBlank()) {
                    series.tags
                } else {
                    "短剧"
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        epText,
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    val official = series.officialBadge.trim()
                    if (official.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            official,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (official.contains("新剧") || official.contains("今日上新")) Color(0xFF00AE83) else Accent)
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    series.title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (danmakuComposing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(4f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        danmakuComposing = false
                        runCatching { keyboard?.hide() }
                    }
            )
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding()
                    .padding(start = 12.dp, end = 12.dp, bottom = if (landscapeMode) 0.dp else 26.dp + lift)
                    .fillMaxWidth()
                    .zIndex(5f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF5151821))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = danmakuDraft,
                    onValueChange = { danmakuDraft = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.weight(1f).focusRequester(danmakuFocus),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (danmakuDraft.isEmpty()) {
                                Text("发一条弹幕吧", color = Color(0x88FFFFFF), fontSize = 15.sp)
                            }
                            inner()
                        }
                    }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    if (danmakuSending) "发送中" else "发送",
                    color = if (danmakuDraft.isBlank() || danmakuSending) Color(0x88FFFFFF) else Color(0xFFFF6B35),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = danmakuDraft.isNotBlank() && !danmakuSending) {
                            val text = danmakuDraft.trim()
                            val creds = AccountManager.currentCredentials()
                            val currentSeries = series
                            val episode = player.currentVid
                            if (text.isBlank()) return@clickable
                            if (creds == null) {
                                Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                                return@clickable
                            }
                            if (currentSeries == null || episode.isBlank() || danmakuSending) return@clickable
                            val offset = player.positionMs.coerceAtLeast(0L)
                            danmakuSending = true
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        AppCommentPages().addDanmaku(creds, currentSeries.id, episode, text, offset)
                                    }
                                }
                                danmakuSending = false
                                result.onSuccess { res ->
                                    val id = res.optJSONObject("data")
                                        ?.optJSONObject("base_info")
                                        ?.optString("comment_id")
                                        .orEmpty()
                                        .ifBlank { "local-${System.currentTimeMillis()}" }
                                    danmakuItems.add(DanmakuItem(id, text, offset))
                                    danmakuDraft = ""
                                    danmakuComposing = false
                                    runCatching { keyboard?.hide() }
                                    Toast.makeText(context, "弹幕已发送", Toast.LENGTH_SHORT).show()
                                }.onFailure { err ->
                                    println("[HGDm] send fail: " + err.message)
                                    Toast.makeText(context, err.message ?: "弹幕发送失败", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        }

        // 非评论的底部面板移到缩放层之外，只缩小画布，不连带缩小弹窗
        if (!landscapeMode && panel != PlayerPanel.NONE && panel != PlayerPanel.COMMENTS && !collapsed) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { panel = PlayerPanel.NONE }
            )
            PanelContent(
                panel = panel,
                player = player,
                onClose = { panel = PlayerPanel.NONE },
                onPanelChange = { panel = it },
                onCommentTotalChanged = { commentTotal = it },
                onRefreshHistory = { scope.launch { runCatching { AccountManager.refreshCloudHistory() } } },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { activePanelHeightPx = it.height }
            )
        }

        // 播放页评论：参考主页，视频缩到顶部，评论面板从底部弹出，不占满全屏、不加全屏遮罩
        if (!landscapeMode && panel == PlayerPanel.COMMENTS && !collapsed) {
            // 点击上方画布区域收起评论页
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.4f)
                    .clickable {
                        if (commentComposerActive) {
                            commentCollapseTick++
                        } else {
                            panel = PlayerPanel.NONE
                        }
                    }
            )
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(
                        if (commentEmojiOpen) {
                            LocalConfiguration.current.screenHeightDp.dp * 0.60f
                        } else {
                            maxOf(
                                LocalConfiguration.current.screenHeightDp.dp * 0.60f,
                                with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() } + 205.dp
                            )
                        }
                    )
                    .onSizeChanged { activePanelHeightPx = it.height }
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color(0xF5151821))
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (commentTotal > 0) "${formatCount(commentTotal)}条评论" else "无评论",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "关闭",
                        color = TextSub,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable {
                                commentComposerActive = false
                                panel = PlayerPanel.NONE
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
                CommentPanel(
                    player = player,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    onTotalChanged = { commentTotal = it },
                    onComposerActiveChanged = { commentComposerActive = it },
                    onEmojiOpenChanged = { commentEmojiOpen = it },
                    collapseTick = commentCollapseTick
                )
            }
        }

        // 横屏模式侧边栏（参考 TV：评论/选集在右侧、相关剧集在左侧；点击侧边栏外关闭）
        if (landscapeMode && !landscapeHidden && (panel == PlayerPanel.RELATED || panel == PlayerPanel.EPISODES || panel == PlayerPanel.COMMENTS)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(4f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { panel = PlayerPanel.NONE }
            )
        }
        if (landscapeMode && !landscapeHidden) {
            if (panel == PlayerPanel.RELATED) {
                LandscapeRelatedSidebar(
                    info = landscapeRelated,
                    loading = landscapeRelatedLoading,
                    error = landscapeRelatedError,
                    currentSeries = player.currentSeries,
                    currentEpisodeCount = player.currentDetail?.episodes?.size,
                    modifier = Modifier.align(Alignment.CenterStart).zIndex(5f),
                    onOpen = { work ->
                        val target = work.series
                        if (!work.upcoming && target.id != player.currentSeries?.id) {
                            scope.launch {
                                val detail = player.cachedDetail(target.id)
                                    ?: withContext(Dispatchers.IO) {
                                        runCatching { player.repository.detail(target) }.getOrNull()
                                    }
                                if (detail != null && detail.episodes.isNotEmpty()) {
                                    player.rememberDetail(target, detail)
                                    player.useRecommendQueue("")
                                    player.playContext = PlayContext.PLAYER
                                    val hist = LocalStore.historyFor(target.id)
                                    val idx = hist?.episodeIndex
                                        ?.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0)) ?: 0
                                    val episodePos = LocalStore.episodeProgressMs(target.id, idx)
                                    val pos = if (episodePos > 0L) episodePos else if (hist?.episodeIndex == idx) hist.positionMs else 0L
                                    player.play(target, detail, idx, pos, autoPlay = true)
                                    scope.launch { runCatching { AccountManager.refreshCloudHistory() } }
                                } else {
                                    Toast.makeText(context, "剧集加载失败，请稍后重试", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                )
            }
            if (panel == PlayerPanel.EPISODES) {
                LandscapeEpisodesSidebar(
                    player = player,
                    modifier = Modifier.align(Alignment.CenterEnd).zIndex(5f)
                )
            }
            if (panel == PlayerPanel.COMMENTS) {
                LandscapeCommentsSidebar(
                    player = player,
                    commentTotal = commentTotal,
                    onTotalChanged = { commentTotal = it },
                    onComposerActiveChanged = { commentComposerActive = it },
                    onEmojiOpenChanged = { commentEmojiOpen = it },
                    collapseTick = commentCollapseTick,
                    modifier = Modifier.align(Alignment.CenterEnd).zIndex(5f)
                )
            }
        }

        // 横屏锁定状态下只显示锁定按钮，点击后解锁并显示全部元素
        if (landscapeMode && locked && lockedChromeVisible && !dragging) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 96.dp)
                    .zIndex(6f)
            ) {
                FeedActionButton(
                    "解锁",
                    scale = 0.8f,
                    onClick = {
                        locked = false
                        landscapeHidden = false
                        lockedChromeVisible = true
                        interactionTick++
                    }
                ) { LockActionIcon(true) }
            }
        }

        if (showDownloadDialog && series != null) {
            val downloadDetail = player.currentDetail
            if (downloadDetail != null && downloadDetail.episodes.isNotEmpty()) {
                DownloadConfirmDialog(
                    series = series,
                    detail = downloadDetail,
                    onDismiss = { showDownloadDialog = false },
                    onConfirm = {
                        val msg = DownloadManager.enqueue(series, downloadDetail)
                        Toast.makeText(
                            context,
                            if (msg.isBlank()) "该剧已在下载中或已缓存" else msg,
                            Toast.LENGTH_SHORT
                        ).show()
                        showDownloadDialog = false
                    }
                )
            }
        }

        // 收起后只保留画布和右下角收起图标按钮；横屏模式下完全隐藏，什么都不剩
        if (collapsed && !dragging && rotateMode == 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 24.dp + lift)
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        collapsed = false
                    },
                contentAlignment = Alignment.Center
            ) { CollapseIcon() }
        }

        // 评论/选集/相关等弹窗导致画布缩放或收窄时，进度条固定显示在画布下方
        val panelProgressVisible = !collapsed && (
            if (landscapeMode) {
                !landscapeHidden && (panel == PlayerPanel.EPISODES || panel == PlayerPanel.COMMENTS || panel == PlayerPanel.RELATED)
            } else {
                portraitPanelOpen
            }
        )
        if (panelProgressVisible) {
            val od = LocalDensity.current
            val rw = if (rootWidth > 1) rootWidth.toFloat() else screenWpx
            val rh = if (rootHeight > 1) rootHeight.toFloat() else screenHpx
            val overlayAspect = player.currentVideoRatio() ?: (9f / 16f)
            val sideReserve = landscapeSidebarWidth() + 10.dp
            val overlayLeftReserve = if (landscapeMode && panel == PlayerPanel.RELATED) with(od) { sideReserve.toPx() } else 0f
            val overlayRightReserve = if (landscapeMode && (panel == PlayerPanel.EPISODES || panel == PlayerPanel.COMMENTS)) with(od) { sideReserve.toPx() } else 0f
            val portraitPanelHeightPx = if (!landscapeMode && portraitPanelOpen) {
                if (activePanelHeightPx > 0) activePanelHeightPx.toFloat() else rh * 0.55f
            } else 0f
            // 与主画布保持同一套基准：竖版视频的缩放来自整块画布的 graphicsLayer，基准尺寸不能先扣面板高度；
            // 只有横版视频在竖屏弹窗时画布本身被底部 padding 压缩，才需要扣掉面板高度。
            val overlayCanvasW = (rw - overlayLeftReserve - overlayRightReserve).coerceAtLeast(1f)
            val overlayCanvasH = (rh - if (horizontalTopPanel) portraitPanelHeightPx else 0f).coerceAtLeast(1f)
            val overlayContainerAspect = overlayCanvasW / overlayCanvasH
            val overlayDispW = if (overlayAspect >= overlayContainerAspect) overlayCanvasW else overlayCanvasH * overlayAspect
            val overlayDispH = if (overlayAspect >= overlayContainerAspect) overlayCanvasW / overlayAspect else overlayCanvasH
            val overlayShiftFraction = when {
                horizontalTopPanel -> -0.10f
                landscapeMode -> 0f
                else -> 0.12f
            }
            val overlayShiftY = when {
                overlayAspect > 1.05f -> -overlayCanvasH * overlayShiftFraction
                overlayCanvasW <= overlayCanvasH -> -8f
                else -> 0f
            }
            val overlayVideoLeft = overlayLeftReserve + (overlayCanvasW - overlayDispW) / 2f
            val overlayVideoTop = (overlayCanvasH - overlayDispH) / 2f + overlayShiftY
            val overlayScale = if (portraitPanelOpen && !horizontalVideo) commentScale else 1f
            val overlayTransY = if (portraitPanelOpen && !horizontalVideo) commentTransY else 0f
            val overlayCenterX = rw / 2f
            val overlayCenterY = rh / 2f
            val finalLeft = overlayCenterX + (overlayVideoLeft - overlayCenterX) * overlayScale
            val finalRight = overlayCenterX + (overlayVideoLeft + overlayDispW - overlayCenterX) * overlayScale
            val finalBottom = overlayCenterY + (overlayVideoTop + overlayDispH - overlayCenterY) * overlayScale + overlayTransY
            val minBarWidth = with(od) { 120.dp.toPx() }
            val barWidth = (finalRight - finalLeft).coerceAtLeast(minBarWidth).coerceAtMost(rw)
            val barLeft = finalLeft.coerceIn(0f, (rw - barWidth).coerceAtLeast(0f))
            val barHalfH = with(od) { 16.dp.toPx() }
            val barGap = with(od) { 12.dp.toPx() }
            val barHeight = with(od) { 32.dp.toPx() }
            val barTop = if (!landscapeMode && portraitPanelOpen) {
                // 画布与底部弹窗的空隙足够时放在画布下方固定间距处；空隙不足时居中放在空隙里，
                // 保证进度条视觉上位于画布下方而不是压到画布内部。
                val panelTop = (rh - portraitPanelHeightPx).coerceAtLeast(0f)
                val gap = (panelTop - finalBottom).coerceAtLeast(0f)
                val center = when {
                    gap >= barGap + barHalfH -> finalBottom + barGap
                    gap > 0f -> finalBottom + gap / 2f
                    else -> panelTop
                }
                (center - barHalfH).coerceIn(0f, (rh - barHeight).coerceAtLeast(0f))
            } else {
                val maxTop = (rh - with(od) { 44.dp.toPx() }).coerceAtLeast(0f)
                (finalBottom + barGap - barHalfH).coerceIn(0f, maxTop)
            }
            PanelVideoProgressBar(
                player = player,
                dragging = dragging,
                dragValue = dragValue,
                onDraggingChange = { dragging = it },
                onDragValueChange = { dragValue = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = with(od) { barLeft.toDp() }, y = with(od) { barTop.toDp() })
                    .width(with(od) { barWidth.toDp() })
                    .zIndex(6f)
            )
        }
        novelBook?.let { book ->
            if (showNovelDetail) {
                TomatoBookDetailSheet(
                    book = book,
                    onDismiss = { showNovelDetail = false },
                    onRead = { target ->
                        showNovelDetail = false
                        novelReaderBook = target
                    },
                    onDeleted = { novelBookId = null },
                )
            }
        }
        novelReaderBook?.let { book ->
            NovelReaderDialog(
                book = book,
                onDismiss = { novelReaderBook = null },
            )
        }
        if (showTomatoLogin) {
            TomatoLoginDialog(
                onDismiss = { showTomatoLogin = false },
                onSuccess = { novelResolveTick++ },
            )
        }
        val popupSwipeThresholdPx = with(LocalDensity.current) { 56.dp.toPx() }
        player.upcomingNextSeason?.let { card ->
            var cardBounds by remember(card.series.id) { mutableStateOf<Rect?>(null) }
            var overlayBounds by remember(card.series.id) { mutableStateOf<Rect?>(null) }
            BackHandler {
                if (!upcomingCardBusy) {
                    player.dismissUpcomingNextSeason()
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB8000000))
                    .onGloballyPositioned { overlayBounds = it.boundsInRoot() }
                    .pointerInput(card.series.id, upcomingCardBusy, popupSwipeThresholdPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var dragging = false
                            var totalY = 0f
                            var lastY = down.position.y
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                val dy = change.position.y - lastY
                                lastY = change.position.y
                                if (!dragging && kotlin.math.abs(change.position.y - down.position.y) > viewConfiguration.touchSlop) {
                                    dragging = true
                                }
                                if (dragging) {
                                    totalY += dy
                                    change.consume()
                                }
                                if (!change.pressed) {
                                    // 弹窗作为当前部最后一集与下一部之间的中间层：
                                    // 上滑进入下一部，下滑返回当前部最后一集；点外部关闭。
                                    val rect = cardBounds
                                    val rootX = (overlayBounds?.left ?: 0f) + down.position.x
                                    val rootY = (overlayBounds?.top ?: 0f) + down.position.y
                                    val insideCard = rect != null &&
                                        rootX >= rect.left && rootX <= rect.right &&
                                        rootY >= rect.top && rootY <= rect.bottom
                                    if (dragging) {
                                        if (kotlin.math.abs(totalY) >= popupSwipeThresholdPx && !upcomingCardBusy) {
                                            if (totalY < 0f) {
                                                scope.launch { player.advancePastUpcomingNextSeason() }
                                            } else {
                                                player.returnToCurrentLastEpisodeFromUpcoming()
                                            }
                                        }
                                    } else if (!insideCard && !upcomingCardBusy) {
                                        player.dismissUpcomingNextSeason()
                                    }
                                    break
                                }
                            }
                        }
                    }
                    .zIndex(20f),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .widthIn(max = 480.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF171A22))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(20.dp))
                        .onGloballyPositioned { cardBounds = it.boundsInRoot() }
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = card.series.cover,
                        contentDescription = card.series.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(94.dp)
                            .aspectRatio(3f / 4f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF12141A))
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("下一季预告", color = Color(0xFFFFB3C0), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            card.series.title,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (card.seasonLabel.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(card.seasonLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (card.publishAt > 0L) {
                                "预计 ${com.hongguotv.core.formatExpectedOnlineDate(card.publishAt)} 上线"
                            } else {
                                "上线时间待定"
                            },
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 13.sp
                        )
                        if (card.reservedCountText.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(card.reservedCountText, color = Color(0xFFB9C0D0), fontSize = 12.sp)
                        }
                        if (!upcomingCardError.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(upcomingCardError.orEmpty(), color = Color(0xFFFF98A9), fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        val reserved = LocalStore.isReserved(card.series.id)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (reserved) Color(0x33FFFFFF) else Accent)
                                .clickable(enabled = !upcomingCardBusy) {
                                    if (upcomingCardBusy) return@clickable
                                    upcomingCardBusy = true
                                    upcomingCardError = null
                                    if (reserved) {
                                        AccountManager.cancelReservation(card.series, "", false) { ok, err ->
                                            upcomingCardBusy = false
                                            if (ok) {
                                                LocalStore.removeReservation(card.series.id)
                                            } else {
                                                upcomingCardError = err ?: "取消预约失败，请稍后重试"
                                            }
                                        }
                                    } else {
                                        AccountManager.reserveReservation(card.series) { ok, err ->
                                            upcomingCardBusy = false
                                            if (ok) {
                                                if (!LocalStore.isReserved(card.series.id)) {
                                                    LocalStore.toggleReservation(card.series)
                                                }
                                            } else {
                                                upcomingCardError = err ?: "预约失败，请稍后重试"
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                when {
                                    upcomingCardBusy -> "处理中…"
                                    reserved -> "已预约（再点取消）"
                                    else -> "预约下一季"
                                },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}


@Composable
internal fun PanelVideoProgressBar(
    player: PhonePlayer,
    dragging: Boolean,
    dragValue: Float,
    onDraggingChange: (Boolean) -> Unit,
    onDragValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val maxValue = if (player.durationMs > 0L) player.durationMs.toFloat() else 1f
    val currentValue = if (dragging) dragValue else player.positionMs.toFloat().coerceIn(0f, maxValue)
    val fraction = if (maxValue > 0f) (currentValue / maxValue).coerceIn(0f, 1f) else 0f
    Box(
        modifier = modifier
            .height(32.dp)
            .pointerInput(player.currentVid) {
                val widthPx = size.width.coerceAtLeast(1)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val max = player.durationMs.coerceAtLeast(1L).toFloat()
                    var localValue = (down.position.x / widthPx * max).coerceIn(0f, max)
                    down.consume()
                    onDraggingChange(true)
                    onDragValueChange(localValue)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        localValue = (change.position.x / widthPx * max).coerceIn(0f, max)
                        onDragValueChange(localValue)
                        if (!change.pressed) break
                    }
                    onDraggingChange(false)
                    player.seekTo(localValue.toLong())
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val barH = if (dragging) 10.dp.toPx() else 3.dp.toPx()
            val top = (size.height - barH) / 2f
            val radius = CornerRadius(barH / 2f, barH / 2f)
            drawRoundRect(
                color = Color(0x55FFFFFF),
                topLeft = Offset(0f, top),
                size = Size(size.width, barH),
                cornerRadius = radius
            )
            val progressW = size.width * fraction
            if (progressW > 0f) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(0f, top),
                    size = Size(progressW, barH),
                    cornerRadius = radius
                )
            }
            val cx = progressW.coerceIn(0f, size.width)
            val cy = top + barH / 2f
            if (dragging) {
                drawCircle(Color(0x44FFFFFF), radius = 12.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(cx, cy))
            } else {
                drawCircle(Color(0x33000000), radius = 6.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Color.White, radius = 4.5.dp.toPx(), center = Offset(cx, cy))
            }
        }
    }
}

@Composable
private fun SettingsRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        if (value.isNotBlank()) {
            Text(value, color = TextSub, fontSize = 13.sp)
            Spacer(Modifier.width(6.dp))
        }
        Text("›", color = TextSub, fontSize = 18.sp)
    }
}

@Composable
private fun ChevronUpIcon() {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.20f, h * 0.62f)
            lineTo(w * 0.50f, h * 0.34f)
            lineTo(w * 0.80f, h * 0.62f)
        }
        drawPath(p, Color.White, style = Stroke(width = w * 0.13f, cap = StrokeCap.Round))
    }
}

@Composable
private fun SettingsIcon() {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = w * 0.09f
        val rows = listOf(0.25f to 0.36f, 0.50f to 0.66f, 0.75f to 0.44f)
        rows.forEach { (y, knob) ->
            drawLine(Color.White, Offset(w * 0.14f, h * y), Offset(w * 0.86f, h * y), sw, StrokeCap.Round)
            drawCircle(Color(0xFF151821), radius = w * 0.13f, center = Offset(w * knob, h * y))
            drawCircle(Color.White, radius = w * 0.10f, center = Offset(w * knob, h * y), style = Stroke(sw))
        }
    }
}

@Composable
private fun CollapseIcon() {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = w * 0.09f
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.12f, h * 0.12f),
            size = Size(w * 0.76f, h * 0.76f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = Stroke(sw)
        )
        // 右上与左下向中心收起的箭头
        drawLine(Color.White, Offset(w * 0.68f, h * 0.32f), Offset(w * 0.54f, h * 0.46f), sw, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.54f, h * 0.46f), Offset(w * 0.54f, h * 0.35f), sw, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.54f, h * 0.46f), Offset(w * 0.65f, h * 0.46f), sw, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.32f, h * 0.68f), Offset(w * 0.46f, h * 0.54f), sw, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.46f, h * 0.54f), Offset(w * 0.46f, h * 0.65f), sw, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.46f, h * 0.54f), Offset(w * 0.35f, h * 0.54f), sw, StrokeCap.Round)
    }
}

@Composable
private fun holdRepeatClickModifier(onClick: () -> Unit): Modifier {
    val latestClick = rememberUpdatedState(onClick)
    return Modifier.pointerInput(Unit) {
        detectTapGestures(
            onPress = {
                latestClick.value()
                coroutineScope {
                    val repeatJob = launch {
                        delay(350)
                        while (isActive) {
                            latestClick.value()
                            delay(100)
                        }
                    }
                    try { tryAwaitRelease() } finally { repeatJob.cancel() }
                }
            }
        )
    }
}

@Composable
private fun DanmakuAdjustRow(
    label: String,
    value: String,
    leftLabel: String,
    rightLabel: String,
    onLeft: () -> Unit,
    onRight: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextSub, fontSize = 13.sp, modifier = Modifier.width(70.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CardBg)
                .then(holdRepeatClickModifier(onLeft)),
            contentAlignment = Alignment.Center
        ) { Text(leftLabel, color = Color.White, fontSize = 13.sp) }
        Text(
            value,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier.width(64.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CardBg)
                .then(holdRepeatClickModifier(onRight)),
            contentAlignment = Alignment.Center
        ) { Text(rightLabel, color = Color.White, fontSize = 13.sp) }
    }
}

@Composable
private fun CircleControl(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color(0xAA000000))
            .border(1.dp, Color(0x66FFFFFF), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label.take(2), color = Color.White, fontSize = 10.sp)
    }
}

@Composable
private fun ControlText(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

private fun formatRate(rate: Float): String {
    val v = (rate * 100).toInt() / 100f
    return if (v == v.toInt().toFloat()) "${v.toInt()}.0x" else "${v}x"
}

@Composable
internal fun DanmakuOverlay(player: PhonePlayer, items: List<DanmakuItem>, topInsetPx: Float? = null) {
    val posState = remember { mutableLongStateOf(player.positionMs) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos {
                // 弹幕时间轴整体提前 10 秒显示
                val base = if (player.playing) player.smoothPositionMs() else player.positionMs
                posState.longValue = base + 10_000L
            }
        }
    }
    val scrollMs = player.danmakuScrollSeconds.coerceIn(3, 60) * 1000L
    val rows = player.danmakuRows.coerceIn(1, 5)
    val fontSize = player.danmakuFontSize.coerceIn(12, 48)
    val rowHeight = (fontSize * 1.45f + 10f).dp
    val itemSnapshot = items.toList()
    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = player.danmakuOpacity.coerceIn(0.01f, 1f) }
    ) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val topBasePx = topInsetPx ?: with(density) { 64.dp.toPx() }
        val rowHeightPx = with(density) { rowHeight.toPx() }
        // 预先按时间顺序给每条弹幕分配轨道：同轨道前后两条必须至少间隔 30px，
        // 放不下的弹幕当帧跳过，保证任何时刻屏幕上的弹幕都不重叠。
        val lanePlan by remember(itemSnapshot, scrollMs, rows, widthPx, fontSize, density) {
            val gapPx = 30f
            val fontPx = fontSize * density.density * density.fontScale
            val padPx = with(density) { 6.dp.toPx() }
            val freeAt = LongArray(rows) { Long.MIN_VALUE / 2 }
            val planned = ArrayList<Pair<DanmakuItem, Int>>(itemSnapshot.size)
            if (widthPx > 0f) {
                for (item in itemSnapshot.sortedBy { it.timeMs }) {
                    // 保守估算文字宽度（中文按 1.15 倍字高），保证实际间距不小于 30px
                    val textW = item.text.length * fontPx * 1.15f + padPx
                    val gapDurationMs = (scrollMs * ((textW + gapPx) / (widthPx + textW))).toLong()
                    var lane = -1
                    for (i in 0 until rows) {
                        if (item.timeMs >= freeAt[i]) {
                            lane = i
                            break
                        }
                    }
                    if (lane < 0) continue
                    freeAt[lane] = item.timeMs + gapDurationMs
                    planned.add(item to lane)
                }
            }
            mutableStateOf(planned)
        }
        val active by remember(lanePlan, scrollMs) {
            derivedStateOf {
                val p = posState.longValue
                lanePlan.filter { (item, _) -> p >= item.timeMs && p <= item.timeMs + scrollMs }
            }
        }
        active.forEach { (item, lane) ->
            key(item.id) {
                var textWidthPx by remember(item.id) { mutableIntStateOf(0) }
                Text(
                    item.text,
                    color = Color.White,
                    fontSize = fontSize.sp,
                    fontWeight = FontWeight.Bold,
                    softWrap = false,
                    maxLines = 1,
                    modifier = Modifier
                        .wrapContentWidth(unbounded = true)
                        .onSizeChanged { textWidthPx = it.width }
                        .graphicsLayer {
                            val progress = ((posState.longValue - item.timeMs).coerceIn(0L, scrollMs))
                                .toFloat() / scrollMs.toFloat()
                            val travel = widthPx + (if (textWidthPx > 0) textWidthPx.toFloat() else widthPx)
                            translationX = widthPx - travel * progress
                            translationY = topBasePx + rowHeightPx * lane
                        }
                        .background(Color(0x33000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 3.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun PanelContent(
    panel: PlayerPanel,
    player: PhonePlayer,
    onClose: () -> Unit,
    onPanelChange: (PlayerPanel) -> Unit = {},
    onCommentTotalChanged: (Long) -> Unit = {},
    onRefreshHistory: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val context = LocalContext.current
    val panelScope = rememberCoroutineScope()
    var commentTotal by remember { mutableStateOf(0L) }
    var descExpanded by remember(player.currentSeries?.id, panel) { mutableStateOf(false) }
    var relatedWorks by remember(player.currentSeries?.id) { mutableStateOf<RelatedResult?>(null) }
    var relatedLoading by remember(player.currentSeries?.id) { mutableStateOf(false) }
    var relatedError by remember(player.currentSeries?.id) { mutableStateOf<String?>(null) }
    var relatedOpening by remember { mutableStateOf(false) }
    var relatedNovel by remember(player.currentSeries?.id) { mutableStateOf<com.hongguotv.core.TomatoBook?>(null) }
    var relatedBookIdRaw by remember(player.currentSeries?.id) { mutableStateOf<String?>(null) }
    var relatedNovelLoading by remember(player.currentSeries?.id) { mutableStateOf(false) }
    var showNovelDetail by remember { mutableStateOf(false) }
    var novelReaderBook by remember { mutableStateOf<com.hongguotv.core.TomatoBook?>(null) }
    var showTomatoLogin by remember { mutableStateOf(false) }
    LaunchedEffect(panel) { if (panel != PlayerPanel.COMMENTS) commentTotal = 0L }
    LaunchedEffect(panel, player.currentSeries?.id) {
        if (panel != PlayerPanel.RELATED) return@LaunchedEffect
        val s = player.currentSeries ?: return@LaunchedEffect
        if (relatedWorks != null || relatedLoading) return@LaunchedEffect
        relatedLoading = true
        relatedError = null
        // 先取主相关列表立即展示，再后台补全季信息和分组
        val base = withContext(Dispatchers.IO) { runCatching { player.repository.relatedBase(s.id) } }
        base.onSuccess { if (relatedWorks == null) relatedWorks = it }
        val result = withContext(Dispatchers.IO) { runCatching { player.repository.relatedInfo(s.id) } }
        result.onSuccess { relatedWorks = it }
            .onFailure { if (relatedWorks == null) relatedError = it.message ?: "相关剧集加载失败" }
        relatedLoading = false
    }
    LaunchedEffect(panel, player.currentSeries?.id, TomatoAccountManager.signedIn) {
        if (panel != PlayerPanel.EPISODES) return@LaunchedEffect
        val s = player.currentSeries ?: return@LaunchedEffect
        if (relatedNovel != null) return@LaunchedEffect
        if (TomatoAccountManager.signedIn) {
            relatedNovelLoading = true
            val result =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.resolveRelatedBook(s.id) }
                }
            relatedNovel = result.getOrNull()
            if (relatedNovel == null) relatedBookIdRaw = null
            relatedNovelLoading = false
        } else if (relatedBookIdRaw == null) {
            relatedNovelLoading = true
            val id =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.relatedBookId(s.id) }.getOrNull()
                }
            relatedBookIdRaw = id
            relatedNovelLoading = false
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xF5151821))
            .clickable(enabled = false) {}
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        if (panel == PlayerPanel.EPISODES) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x66FFFFFF))
                )
            }
            Spacer(Modifier.height(12.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when (panel) {
                        PlayerPanel.SETTINGS -> "设置"
                        PlayerPanel.SPEED -> "倍速"
                        PlayerPanel.QUALITY -> "清晰度"
                        PlayerPanel.RELATED -> "相关剧集"
                        PlayerPanel.DANMAKU -> "弹幕"
                        PlayerPanel.COMMENTS -> if (commentTotal > 0) "${formatCount(commentTotal)}条评论" else "无评论"
                        else -> ""
                    },
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "关闭",
                    color = TextSub,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(CardBg)
                        .clickable(onClick = onClose)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
        }
        when (panel) {
            PlayerPanel.EPISODES -> {
                val detail = player.currentDetail
                val series = player.currentSeries
                if (detail != null && series != null) {
                    val watchedSet = LocalStore.watchedFor(series.id)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        AsyncImage(
                            model = series.cover,
                            contentDescription = series.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .width(86.dp)
                                .height(116.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CardBg)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                series.title,
                                color = Color.White,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            val badge = series.badge.orEmpty().trim()
                            val statusText = when {
                                badge.contains("完结") || series.tags.contains("完结") -> "已完结"
                                badge.isNotBlank() && !badge.contains("全") -> badge
                                else -> "已完结"
                            }
                            Text(
                                "全${detail.episodes.size}集 · $statusText",
                                color = TextSub,
                                fontSize = 13.sp
                            )
                            if (series.description.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    series.description,
                                    color = TextSub,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    maxLines = if (descExpanded) 8 else 3,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { descExpanded = !descExpanded }
                                )
                            }
                        }
                    }
                    relatedNovel?.let { book ->
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF3A2418))
                                .clickable { showNovelDetail = true }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("原著", color = Color(0xFFFFB07C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                book.title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("免费阅读 ›", color = Color(0xFFFFB07C), fontSize = 12.sp)
                        }
                    }
                    if (relatedNovel == null && !TomatoAccountManager.signedIn && relatedBookIdRaw != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF3A2418))
                                .clickable {
                                    Toast.makeText(context, "请先登录番茄账号", Toast.LENGTH_SHORT).show()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("原著", color = Color(0xFFFFB07C), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "登录番茄账号查看原著",
                                color = Color.White,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text("去登录 ›", color = Color(0xFFFFB07C), fontSize = 12.sp)
                        }
                    } else if (relatedNovel == null && relatedNovelLoading) {
                        Spacer(Modifier.height(8.dp))
                        Text("正在查找原著…", color = TextDim, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    val episodeGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                    LaunchedEffect(detail.series.id, detail.episodes.size, player.currentEpisodeIndex) {
                        if (detail.episodes.isEmpty()) return@LaunchedEffect
                        val idx = player.currentEpisodeIndex.coerceIn(0, detail.episodes.lastIndex)
                        val row = idx / 6
                        val targetRow = (row - 2).coerceAtLeast(0)
                        episodeGridState.scrollToItem((targetRow * 6).coerceAtMost(detail.episodes.lastIndex))
                    }
                    LazyVerticalGrid(
                        state = episodeGridState,
                        columns = GridCells.Fixed(6),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().height(260.dp)
                    ) {
                        items(detail.episodes.size) { idx ->
                            val active = idx == player.currentEpisodeIndex
                            val watched = !active && (idx + 1) in watchedSet
                            Box(
                                modifier = Modifier
                                    .height(42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (active) Color(0xFF3A2B22) else CardBg)
                                    .clickable {
                                        player.play(series, detail, idx, LocalStore.episodeProgressMs(series.id, idx), true)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${idx + 1}",
                                    color = if (active) Color(0xFFE8A87C) else if (watched) Color(0xFF7D838D) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
            PlayerPanel.SETTINGS -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsRow("倍速", formatRate(player.playbackRate)) { onPanelChange(PlayerPanel.SPEED) }
                    SettingsRow("清晰度", "${player.maxQuality}P") { onPanelChange(PlayerPanel.QUALITY) }
                    SettingsRow("弹幕", if (player.danmakuEnabled) "开启" else "关闭") { onPanelChange(PlayerPanel.DANMAKU) }
                }
            }
            PlayerPanel.SPEED -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 2f, 3f).chunked(3).forEach { rowRates ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            rowRates.forEach { rate ->
                                val selected = kotlin.math.abs(player.playbackRate - rate) < 0.01f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) Color.White else CardBg)
                                        .clickable { player.setRate(rate) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        formatRate(rate),
                                        color = if (selected) Color(0xFF14161D) else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                            repeat(3 - rowRates.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            PlayerPanel.QUALITY -> {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(480, 720, 1080).forEach { q ->
                        val selected = player.maxQuality == q
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Color.White else CardBg)
                                .clickable {
                                    onClose()
                                    player.updateMaxQuality(q)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "${q}P",
                                color = if (selected) Color(0xFF14161D) else Color.White,
                                fontSize = 14.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
            PlayerPanel.DANMAKU -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(true to "弹幕开启", false to "弹幕关闭").forEach { (enabled, label) ->
                            val selected = player.danmakuEnabled == enabled
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Color.White else CardBg)
                                    .clickable { player.updateDanmakuEnabled(enabled) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    color = if (selected) Color(0xFF14161D) else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    DanmakuAdjustRow("显示行数", "${player.danmakuRows}行", "少", "多",
                        { player.changeDanmakuRows(-1) }, { player.changeDanmakuRows(1) })
                    DanmakuAdjustRow("字号", "${player.danmakuFontSize}号", "小", "大",
                        { player.changeDanmakuFontSize(-1) }, { player.changeDanmakuFontSize(1) })
                    DanmakuAdjustRow("滚动速度", "${player.danmakuScrollSeconds}秒", "慢", "快",
                        { player.changeDanmakuSpeed(1) }, { player.changeDanmakuSpeed(-1) })
                    DanmakuAdjustRow("不透明度", "${Math.round(player.danmakuOpacity * 100)}%", "低", "高",
                        { player.changeDanmakuOpacity(-0.01f) }, { player.changeDanmakuOpacity(0.01f) })
                }
            }
            PlayerPanel.RELATED -> {
                val info = relatedWorks
                val works = info?.rows
                val currentSeries = player.currentSeries
                val displayWorks = remember(info, currentSeries?.id, currentSeries?.title) {
                    buildRelatedDisplayWorks(
                        currentSeries,
                        works,
                        info?.currentSeasonIndex ?: 0,
                        info?.currentSeasonLabel.orEmpty(),
                    )
                }
                val relatedGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                val showRelatedBackTop by remember {
                    androidx.compose.runtime.derivedStateOf { relatedGridState.firstVisibleItemIndex >= 10 }
                }
                when {
                    works == null && relatedLoading -> Box(
                        modifier = Modifier.fillMaxWidth().height(260.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(Modifier.size(26.dp), color = Accent) }
                    displayWorks.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().height(260.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(relatedError ?: "暂无相关剧集", color = TextSub, fontSize = 13.sp)
                    }
                    else -> Box(Modifier.fillMaxWidth()) {
                    LazyVerticalGrid(
                        state = relatedGridState,
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().height(300.dp)
                    ) {
                        items(displayWorks, key = { it.series.id }) { work ->
                            val target = work.series
                            val isCurrent = target.id == player.currentSeries?.id
                            val reserved = if (work.upcoming) LocalStore.isReserved(target.id) else false
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !relatedOpening) {
                                        if (relatedOpening) return@clickable
                                        if (work.upcoming) {
                                            val was = LocalStore.isReserved(target.id)
                                            if (was) {
                                                AccountManager.cancelReservation(target) { ok, err ->
                                                    if (ok) {
                                                        LocalStore.removeReservation(target.id)
                                                    } else {
                                                        Toast.makeText(context, err ?: "取消预约失败，请稍后重试", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            } else {
                                                LocalStore.toggleReservation(target)
                                                AccountManager.onReserve(target, true)
                                            }
                                            return@clickable
                                        }
                                        if (isCurrent) {
                                            onClose()
                                            return@clickable
                                        }
                                        relatedOpening = true
                                        panelScope.launch {
                                            val detail = player.cachedDetail(target.id)
                                                ?: withContext(Dispatchers.IO) {
                                                    runCatching { player.repository.detail(target) }.getOrNull()
                                                }
                                            relatedOpening = false
                                            if (detail != null && detail.episodes.isNotEmpty()) {
                                                player.rememberDetail(target, detail)
                                                // 手动选择相关剧集后按单剧处理，播完不自动顺着相关剧集/同IP连播
                                                player.useRecommendQueue("")
                                                player.playContext = PlayContext.PLAYER
                                                val hist = LocalStore.historyFor(target.id)
                                                val idx = hist?.episodeIndex
                                                    ?.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0)) ?: 0
                                                val episodePos = LocalStore.episodeProgressMs(target.id, idx)
                                                val pos = if (episodePos > 0L) episodePos else if (hist?.episodeIndex == idx) hist.positionMs else 0L
                                                onClose()
                                                player.play(target, detail, idx, pos, autoPlay = true)
                                                onRefreshHistory()
                                            } else {
                                                Toast.makeText(context, "剧集加载失败，请稍后重试", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(122.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CardBg)
                                        .then(
                                            if (isCurrent) {
                                                Modifier.border(1.5.dp, Color(0xFF00AE83), RoundedCornerShape(8.dp))
                                            } else Modifier
                                        )
                                ) {
                                    AsyncImage(
                                        model = target.cover,
                                        contentDescription = target.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    val topLabel = when {
                                        isCurrent -> "当前播放"
                                        work.upcoming -> "待上线"
                                        else -> ""
                                    }
                                    if (topLabel.isNotBlank()) {
                                        Text(
                                            topLabel,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(if (isCurrent) Color(0xCC00AE83) else Color(0xAA000000))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    val seasonText = relatedSeasonLabel(work, target.title, isCurrent)
                                    if (seasonText.isNotBlank()) {
                                        Text(
                                            seasonText,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xAA000000))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    val episodeText = relatedEpisodeLabel(
                                        target,
                                        isCurrent,
                                        if (isCurrent) player.currentDetail?.episodes?.size else null
                                    )
                                    if (episodeText.isNotBlank()) {
                                        Text(
                                            episodeText,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xAA000000))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (work.upcoming) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color(0x66000000)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                if (reserved) "已预约" else "预约",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(if (reserved) Color(0xCC00AE83) else Accent)
                                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    target.title,
                                    color = if (isCurrent) Color(0xFF5FE0C0) else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    lineHeight = 16.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    BackToTopFloatingButton(
                        visible = showRelatedBackTop,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                        onClick = { panelScope.launch { relatedGridState.animateScrollToItem(0) } }
                    )
                    }
                }
            }
            PlayerPanel.COMMENTS -> {
                CommentPanel(player, onTotalChanged = {
                    commentTotal = it
                    onCommentTotalChanged(it)
                })
            }
            else -> Unit
        }
        Spacer(Modifier.height(10.dp))
    }
    relatedNovel?.let { book ->
        if (showNovelDetail) {
            TomatoBookDetailSheet(
                book = book,
                onDismiss = { showNovelDetail = false },
                onRead = { target ->
                    showNovelDetail = false
                    novelReaderBook = target
                },
                onDeleted = {},
            )
        }
    }
    novelReaderBook?.let { book ->
        NovelReaderDialog(
            book = book,
            onDismiss = { novelReaderBook = null },
            onRequestLogin = {
                novelReaderBook = null
                Toast.makeText(context, "请先登录番茄账号", Toast.LENGTH_SHORT).show()
            },
        )
    }
    if (showTomatoLogin) {
        TomatoLoginDialog(onDismiss = { showTomatoLogin = false })
    }
}


private fun chineseNumToInt(raw: String): Int? {
    raw.trim().toIntOrNull()?.let { return it }
    val digits = mapOf(
        '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3,
        '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9
    )
    val text = raw.trim()
    if (text.length == 1) return digits[text[0]]
    if (text.startsWith("十")) return 10 + (digits[text.getOrNull(1)] ?: 0)
    if (text.length == 2 && text[1] == '十') return (digits[text[0]] ?: return null) * 10
    if (text.length == 3 && text[1] == '十') {
        return (digits[text[0]] ?: return null) * 10 + (digits[text[2]] ?: 0)
    }
    return null
}

private fun relatedSeasonNumber(work: RelatedWork, isCurrent: Boolean): Int? {
    // 季号只认接口字段解析出的 isSameSeries/seasonIndex，不再从剧名猜
    if (!isCurrent && !work.isSameSeries) return null
    return work.seasonIndex.takeIf { it > 0 }
}

private fun relatedSeasonLabel(work: RelatedWork, title: String, isCurrent: Boolean): String {
    if (!isCurrent && !work.isSameSeries && work.groupKey.isBlank()) return ""
    val raw = work.season.trim()
    if (Regex("^第\\s*[0-9零〇一二两三四五六七八九十百]+\\s*季$").matches(raw)) return raw
    if (isCurrent && raw.isNotBlank() && !raw.contains("同IP")) return raw
    val num = work.seasonIndex.takeIf { it > 0 } ?: return ""
    return "第${num}季"
}

private fun relatedEpisodeLabel(series: Series, isCurrent: Boolean, currentCount: Int?): String {
    val badge = series.badge.trim()
    if (badge.contains("待上线")) return ""
    Regex("(?:全|共)\\s*(\\d+)\\s*集").find(badge)?.let { return "共${it.groupValues[1]}集" }
    Regex("(?:更新到?|更至|更)\\s*(\\d+)\\s*集").find(badge)?.let { return "更${it.groupValues[1]}集" }
    Regex("^\\s*(\\d+)\\s*集").find(badge)?.let { return "共${it.groupValues[1]}集" }
    if (isCurrent && currentCount != null && currentCount > 0) return "共${currentCount}集"
    return ""
}


private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun RotateScreenButton(label: String, clockwise: Boolean, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    val bg = if (active) Color(0xF5FFFFFF) else Color(0xCC1B1E27)
    val fg = if (active) Color(0xFF14161D) else Color.White
    Row(
        modifier = Modifier
            .height(38.dp)
            .shadow(if (active) 10.dp else 5.dp, shape, clip = false, ambientColor = Color(0x55000000), spotColor = Color(0x55000000))
            .clip(shape)
            .background(bg)
            .border(1.dp, if (active) Color.White else Color(0x33FFFFFF), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        RotateArrowIcon(clockwise = clockwise, color = if (active) Color(0xFF14161D) else Color(0xFFFFB36B))
        Text(
            label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun RotateArrowIcon(clockwise: Boolean, color: Color) {
    Canvas(Modifier.size(16.dp)) {
        val stroke = 1.7.dp.toPx()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.31f
        val startAngle = if (clockwise) -105f else 105f
        val sweep = if (clockwise) 265f else -265f
        drawArc(
            color = color,
            startAngle = startAngle,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(cx - r, cy - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        val endDeg = startAngle + sweep
        val er = Math.toRadians(endDeg.toDouble())
        val ex = cx + r * kotlin.math.cos(er).toFloat()
        val ey = cy + r * kotlin.math.sin(er).toFloat()
        val tangentDeg = endDeg + if (clockwise) 90f else -90f
        val tr = Math.toRadians(tangentDeg.toDouble())
        val tx = kotlin.math.cos(tr).toFloat()
        val ty = kotlin.math.sin(tr).toFloat()
        val px = -ty
        val py = tx
        val tipLen = 4.2.dp.toPx()
        val baseLen = 1.2.dp.toPx()
        val half = 3.2.dp.toPx()
        val tip = Offset(ex + tx * tipLen, ey + ty * tipLen)
        val b1 = Offset(ex - tx * baseLen + px * half, ey - ty * baseLen + py * half)
        val b2 = Offset(ex - tx * baseLen - px * half, ey - ty * baseLen - py * half)
        val path = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(b1.x, b1.y)
            lineTo(b2.x, b2.y)
            close()
        }
        drawPath(path, color)
    }
}


@Composable
private fun LandscapeTextButton(
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Text(
        label,
        color = Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) Accent else Color(0xFF2A2E3A))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    )
}

@Composable
private fun LandscapePopupCard(
    popup: LandscapePopup,
    player: PhonePlayer,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(10.dp)
    val panelColor = Color(0xF51B1D27)
    val cardWidth = when (popup) {
        LandscapePopup.DANMAKU -> Modifier.width(250.dp)
        LandscapePopup.SPEED, LandscapePopup.QUALITY -> Modifier.width(IntrinsicSize.Max)
        else -> Modifier
    }
    val cardInteraction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .then(cardWidth)
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .background(panelColor)
            .border(1.dp, Color(0x33FFFFFF), shape)
            .clickable(interactionSource = cardInteraction, indication = null) {}
            .padding(if (popup == LandscapePopup.DANMAKU) 12.dp else 4.dp),
        verticalArrangement = Arrangement.spacedBy(if (popup == LandscapePopup.DANMAKU) 10.dp else 2.dp)
    ) {
        when (popup) {
            LandscapePopup.SPEED -> {
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f, 3f).forEach { rate ->
                    val active = kotlin.math.abs(player.playbackRate - rate) < 0.01f
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) Color(0x26FF8A3D) else Color.Transparent)
                            .clickable {
                                player.setRate(rate)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            formatRate(rate),
                            color = if (active) Color(0xFFFF9A4D) else Color.White,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            LandscapePopup.QUALITY -> {
                listOf(480, 720, 1080).forEach { q ->
                    val active = player.maxQuality == q
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (active) Color(0x26FF8A3D) else Color.Transparent)
                            .clickable {
                                player.updateMaxQuality(q)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${q}P",
                            color = if (active) Color(0xFFFF9A4D) else Color.White,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            LandscapePopup.DANMAKU -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "弹幕设置",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (player.danmakuEnabled) "已开启" else "已关闭",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (player.danmakuEnabled) Color(0xCC00AE83) else CardBg)
                            .clickable { player.updateDanmakuEnabled(!player.danmakuEnabled) }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
                DanmakuAdjustRow("显示行数", "${player.danmakuRows}行", "少", "多",
                    { player.changeDanmakuRows(-1) }, { player.changeDanmakuRows(1) })
                DanmakuAdjustRow("字号", "${player.danmakuFontSize}号", "小", "大",
                    { player.changeDanmakuFontSize(-1) }, { player.changeDanmakuFontSize(1) })
                DanmakuAdjustRow("滚动速度", "${player.danmakuScrollSeconds}秒", "慢", "快",
                    { player.changeDanmakuSpeed(1) }, { player.changeDanmakuSpeed(-1) })
                DanmakuAdjustRow("不透明度", "${Math.round(player.danmakuOpacity * 100)}%", "低", "高",
                    { player.changeDanmakuOpacity(-0.01f) }, { player.changeDanmakuOpacity(0.01f) })
            }
            else -> Unit
        }
    }
}


private fun buildRelatedDisplayWorks(
    currentSeries: Series?,
    works: List<RelatedWork>?,
    currentSeasonIndex: Int,
    currentSeasonLabel: String,
): List<RelatedWork> {
    val currentLabel = currentSeasonLabel.ifBlank {
        if (currentSeasonIndex > 0) "第${currentSeasonIndex}季" else ""
    }
    val current = currentSeries?.let {
        RelatedWork(
            it,
            currentLabel,
            false,
            currentSeasonIndex,
            "",
            "",
            isSameSeries = currentSeasonIndex > 0 || currentLabel.isNotBlank(),
        )
    }
    val others = works.orEmpty().filter { it.series.id != current?.series?.id }
    // 同一部剧的不同季（含当前播放项）按接口季号升序排在最前；同IP等相关作品保持接口顺序排后
    val marked = buildList {
        if (current != null && current.isSameSeries) add(current)
        others.filter { it.isSameSeries }.forEach { add(it) }
    }.sortedBy { it.seasonIndex.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }
    val markedIds = marked.mapTo(mutableSetOf()) { it.series.id }
    val unknownCurrent = current?.takeIf { it.series.id !in markedIds }
    return buildList {
        if (unknownCurrent != null) add(unknownCurrent)
        addAll(marked)
        others.filter { it.series.id !in markedIds }.forEach { add(it) }
    }
}

private val landscapeSidebarShape = RoundedCornerShape(18.dp)

@Composable
private fun Modifier.landscapeSidebar(end: Boolean): Modifier {
    val density = LocalDensity.current
    val statusTop = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val navBottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
    val base = this
        .padding(top = statusTop + 6.dp, bottom = navBottom + 6.dp)
        .width(landscapeSidebarWidth())
        .fillMaxHeight()
    val aligned = if (end) base.padding(end = 10.dp) else base.padding(start = 10.dp)
    return aligned
        .clip(landscapeSidebarShape)
        .background(Color(0xF214161D))
        .border(1.dp, Color(0x33FFFFFF), landscapeSidebarShape)
}

@Composable
private fun LandscapeSidebarHeader(title: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LandscapeRelatedSidebar(
    info: RelatedResult?,
    loading: Boolean,
    error: String?,
    currentSeries: Series?,
    currentEpisodeCount: Int?,
    modifier: Modifier = Modifier,
    onOpen: (RelatedWork) -> Unit
) {
    val context = LocalContext.current
    val works = info?.rows
    val displayWorks = remember(info, currentSeries?.id, currentSeries?.title) {
        buildRelatedDisplayWorks(
            currentSeries,
            works,
            info?.currentSeasonIndex ?: 0,
            info?.currentSeasonLabel.orEmpty(),
        )
    }
    Column(modifier = modifier.landscapeSidebar(end = false)) {
        LandscapeSidebarHeader("相关剧集")
        when {
            works == null && loading -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) { CircularProgressIndicator(Modifier.size(24.dp), color = Accent) }
            displayWorks.isEmpty() -> Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) { Text(error ?: "暂无相关剧集", color = TextSub, fontSize = 13.sp) }
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(displayWorks, key = { it.series.id }) { work ->
                    val target = work.series
                    val isCurrent = target.id == currentSeries?.id
                    val reserved = if (work.upcoming) LocalStore.isReserved(target.id) else false
                    val seasonText = relatedSeasonLabel(work, target.title, isCurrent)
                    val episodeText = relatedEpisodeLabel(
                        target,
                        isCurrent,
                        if (isCurrent) currentEpisodeCount else null
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isCurrent) Color(0xCC232733) else Color(0x991B1D27))
                            .border(
                                1.dp,
                                if (isCurrent) Color(0xFF00AE83) else Color(0x22FFFFFF),
                                RoundedCornerShape(10.dp)
                            )
                            .clickable(enabled = !isCurrent) {
                                if (work.upcoming) {
                                    val was = LocalStore.isReserved(target.id)
                                    if (was) {
                                        AccountManager.cancelReservation(target) { ok, err ->
                                            if (ok) {
                                                LocalStore.removeReservation(target.id)
                                            } else {
                                                Toast.makeText(context, err ?: "取消预约失败，请稍后重试", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else {
                                        LocalStore.toggleReservation(target)
                                        AccountManager.onReserve(target, true)
                                    }
                                } else {
                                    onOpen(work)
                                }
                            }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(60.dp)
                                .height(80.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(CardBg)
                        ) {
                            AsyncImage(
                                model = target.cover,
                                contentDescription = target.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (isCurrent) {
                                Text(
                                    "当前播放",
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color(0xCC00AE83))
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                )
                            }
                            if (seasonText.isNotBlank()) {
                                Text(
                                    seasonText,
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color(0xAA000000))
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                )
                            }
                            if (work.upcoming) {
                                Box(
                                    modifier = Modifier.fillMaxSize().background(Color(0x66000000)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("待上线", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            } else if (episodeText.isNotBlank()) {
                                Text(
                                    episodeText,
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(Color(0xAA000000))
                                        .padding(horizontal = 3.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                target.title,
                                color = if (isCurrent) Color(0xFF5FE0C0) else Color.White,
                                fontSize = 13.sp,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val raw = work.rawTag.trim()
                            if (work.upcoming) {
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    if (reserved) "已预约" else "预约",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (reserved) Accent else Color(0x33FFFFFF))
                                        .padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            } else if (!isCurrent && raw.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    raw,
                                    color = TextSub,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeEpisodesSidebar(
    player: PhonePlayer,
    modifier: Modifier = Modifier
) {
    val detail = player.currentDetail
    val series = player.currentSeries
    var descExpanded by remember(series?.id) { mutableStateOf(false) }
    Column(modifier = modifier.landscapeSidebar(end = true)) {
        LandscapeSidebarHeader("选集 (${detail?.episodes?.size ?: 0})")
        if (detail != null && series != null) {
            val watchedSet = LocalStore.watchedFor(series.id)
            // 顶部剧集信息：海报、标题、集数状态与简介，和竖屏播放页选集面板保持一致
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.Top
            ) {
                AsyncImage(
                    model = series.cover,
                    contentDescription = series.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(76.dp)
                        .height(102.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CardBg)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        series.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    val badge = series.badge.trim()
                    val statusText = when {
                        badge.contains("完结") || series.tags.contains("完结") -> "已完结"
                        badge.isNotBlank() && !badge.contains("全") -> badge
                        else -> "已完结"
                    }
                    Text(
                        "全${detail.episodes.size}集 · $statusText",
                        color = TextSub,
                        fontSize = 12.sp
                    )
                    if (series.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            series.description,
                            color = TextSub,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            maxLines = if (descExpanded) 8 else 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { descExpanded = !descExpanded }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            val landscapeEpisodeGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            LaunchedEffect(detail.series.id, detail.episodes.size, player.currentEpisodeIndex) {
                if (detail.episodes.isEmpty()) return@LaunchedEffect
                val idx = player.currentEpisodeIndex.coerceIn(0, detail.episodes.lastIndex)
                val row = idx / 5
                val targetRow = (row - 3).coerceAtLeast(0)
                landscapeEpisodeGridState.scrollToItem((targetRow * 5).coerceAtMost(detail.episodes.lastIndex))
            }
            LazyVerticalGrid(
                state = landscapeEpisodeGridState,
                columns = GridCells.Fixed(5),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                items(detail.episodes.size) { idx ->
                    val active = idx == player.currentEpisodeIndex
                    val watched = !active && (idx + 1) in watchedSet
                    Box(
                        modifier = Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) Color(0xFF3A2B22) else CardBg)
                            .clickable { player.play(series, detail, idx, LocalStore.episodeProgressMs(series.id, idx), true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${idx + 1}",
                            color = if (active) Color(0xFFE8A87C) else if (watched) Color(0xFF7D838D) else Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeCommentsSidebar(
    player: PhonePlayer,
    commentTotal: Long,
    onTotalChanged: (Long) -> Unit,
    onComposerActiveChanged: (Boolean) -> Unit,
    onEmojiOpenChanged: (Boolean) -> Unit,
    collapseTick: Int,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.landscapeSidebar(end = true)) {
        LandscapeSidebarHeader(if (commentTotal > 0) "${formatCount(commentTotal)}条评论" else "无评论")
        CommentPanel(
            player = player,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp),
            onTotalChanged = onTotalChanged,
            onComposerActiveChanged = onComposerActiveChanged,
            onEmojiOpenChanged = onEmojiOpenChanged,
            collapseTick = collapseTick
        )
    }
}


@Composable
private fun LockActionIcon(locked: Boolean) {
    Canvas(Modifier.size(34.dp)) {
        val w = size.width
        val h = size.height
        val color = if (locked) Color(0xFFFF9A4D) else Color.White
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.29f, h * 0.10f),
            size = Size(w * 0.42f, h * 0.44f),
            style = Stroke(width = w * 0.075f, cap = StrokeCap.Round)
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.20f, h * 0.42f),
            size = Size(w * 0.60f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f)
        )
        drawCircle(
            color = Color(0xFF1B1D27),
            radius = w * 0.055f,
            center = Offset(w * 0.50f, h * 0.62f)
        )
    }
}


@Composable
private fun LandscapeBackIcon() {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.13f
        drawLine(Color.White, Offset(w * 0.64f, h * 0.18f), Offset(w * 0.32f, h * 0.50f), stroke, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.32f, h * 0.50f), Offset(w * 0.64f, h * 0.82f), stroke, StrokeCap.Round)
    }
}


@Composable
private fun DownloadActionIcon() {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.095f
        drawLine(Color.White, Offset(w * 0.50f, h * 0.10f), Offset(w * 0.50f, h * 0.64f), stroke, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.29f, h * 0.45f), Offset(w * 0.50f, h * 0.66f), stroke, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.71f, h * 0.45f), Offset(w * 0.50f, h * 0.66f), stroke, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.16f, h * 0.70f), Offset(w * 0.16f, h * 0.86f), stroke, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.16f, h * 0.86f), Offset(w * 0.84f, h * 0.86f), stroke, StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.84f, h * 0.86f), Offset(w * 0.84f, h * 0.70f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun DownloadConfirmDialog(
    series: Series,
    detail: Detail,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val season = DownloadManager.parseSeason(series.title)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF1B1D27))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
                .padding(20.dp)
        ) {
            Text(
                "下载到本地",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "是否下载《${series.title}》第${season}季（共${detail.episodes.size}集）到本地？",
                color = Color(0xFFD5D8E2),
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "将按可获取的最高清晰度下载为 MP4，完成后可在“本地-已缓存”中离线播放。",
                color = Color(0xFF9AA0AD),
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0xFF2A2E3A))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Accent)
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Text("下载", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}


@Composable
private fun landscapeSidebarWidth(): Dp {
    val sw = LocalConfiguration.current.screenWidthDp.toFloat()
    return (sw * 0.38f).coerceIn(260f, 360f).dp
}
