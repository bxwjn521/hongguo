package com.xiaobu.hongguo.phone

import kotlinx.coroutines.Job
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.animation.core.animate
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.AnimatedContent
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.exoplayer.ExoPlayer
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.Detail
import com.hongguotv.core.PlaybackDeviceSession
import com.hongguotv.core.Series
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.Toast

val LocalBottomNavHeight = compositionLocalOf { 0.dp }

object MainBottomNavState {
    var hidden by mutableStateOf(false)
}

val LocalContentRepository = compositionLocalOf<ContentRepository?> { null }
val LocalPhonePlayer = compositionLocalOf<PhonePlayer?> { null }

sealed interface PhoneScreen {
    data object Home : PhoneScreen
    data object Local : PhoneScreen
    data object Novel : PhoneScreen
    data object Catalog : PhoneScreen
    data object Shelf : PhoneScreen
    data object Mine : PhoneScreen
    data class Player(val series: Series, val detail: com.hongguotv.core.Detail, val episodeIndex: Int) : PhoneScreen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val debugScreen = intent?.getStringExtra("screen")
        setContent {
            HongguoPhoneTheme {
                PhoneApp(debugScreen)
            }
        }
    }
}

@Composable
private fun PhoneApp(debugScreen: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    remember {
        LocalStore.init(context)
        AppSettings.init(context)
        SwipedSeriesStore.init(context)
        FeedCache.init(context)
        HomeProgressStore.init(context)
        ContentRepository.deviceStore = PreferencesPlayerDeviceStore(
            context.getSharedPreferences("hongguo_phone_device", Context.MODE_PRIVATE)
        )
        AccountManager.init(context)
        TomatoAccountManager.init(context)
        CodecCapabilities.init(context)
        DownloadManager.init(context)
    }
    val repository = remember { ContentRepository(playbackSession = PlaybackDeviceSession.shared) }
    val homeState = remember { HomeFeedState(repository) }
    var lastPersonalizedFeed by remember { mutableStateOf(AppSettings.personalizedFeed) }
    LaunchedEffect(AppSettings.personalizedFeed) {
        if (lastPersonalizedFeed != AppSettings.personalizedFeed) {
            lastPersonalizedFeed = AppSettings.personalizedFeed
            FeedTab.entries.forEach { homeState.refresh(it) }
        }
    }
    var lastRecommendSource by remember { mutableStateOf(AppSettings.recommendSource) }
    LaunchedEffect(AppSettings.recommendSource) {
        if (lastRecommendSource != AppSettings.recommendSource) {
            lastRecommendSource = AppSettings.recommendSource
            // 推荐流来源只影响首页「推荐」标签，AI / 真人标签保持不变。
            homeState.refresh(FeedTab.RECOMMEND)
        }
    }
    val accountKey = if (AccountManager.signedIn) {
        AccountManager.currentCredentials()?.cookie.orEmpty().ifBlank { "signed" }
    } else {
        "guest"
    }
    var lastAccountKey by remember { mutableStateOf(accountKey) }
    LaunchedEffect(accountKey) {
        if (lastAccountKey != accountKey) {
            lastAccountKey = accountKey
            // 登录、退出或切换账号后，丢弃旧会话游标并按新账号重新加载三个推荐流。
            FeedTab.entries.forEach { homeState.refresh(it) }
        }
    }
    val tomatoAccountKey = if (AppSettings.recommendSource == RecommendSource.TOMATO) {
        if (TomatoAccountManager.signedIn) {
            TomatoAccountManager.currentSession()?.cookie.orEmpty().ifBlank { "signed" }
        } else {
            "guest"
        }
    } else {
        ""
    }
    var lastTomatoAccountKey by remember { mutableStateOf(tomatoAccountKey) }
    LaunchedEffect(tomatoAccountKey) {
        if (lastTomatoAccountKey != tomatoAccountKey) {
            lastTomatoAccountKey = tomatoAccountKey
            homeState.refresh(FeedTab.RECOMMEND)
        }
    }
    val player = remember {
        PhonePlayer(
            context,
            repository,
            ExoPlayer.Builder(context).build().also { it.setHandleAudioBecomingNoisy(true) },
            scope,
        )
    }

    player.configureRecommendQueue { anchorId ->
        nextSeriesInFeed(homeState, FeedTab.RECOMMEND, anchorId)
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    // 播放期间禁止系统自动锁屏；暂停或停止播放后恢复系统自动锁屏行为。
    LaunchedEffect(player.playing) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        if (player.playing) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeOnForeground by remember { mutableStateOf(false) }
    var appInForeground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var startupUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var resumeAfterUpdateDialog by remember { mutableStateOf(false) }
    LaunchedEffect(startupUpdate != null) {
        if (startupUpdate != null) {
            resumeAfterUpdateDialog = false
            while (true) {
                if (player.playing) {
                    resumeAfterUpdateDialog = true
                    player.pauseForBackground()
                }
                delay(100)
            }
        } else if (resumeAfterUpdateDialog) {
            resumeAfterUpdateDialog = false
            player.resumeFromBackground()
        }
    }
    var wasBackgrounded by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    appInForeground = false
                    wasBackgrounded = true
                    resumeOnForeground = player.pauseForBackground()
                }
                Lifecycle.Event.ON_RESUME -> {
                    appInForeground = true
                    player.syncStateFromActive()
                    if (resumeOnForeground) {
                        resumeOnForeground = false
                        player.resumeFromBackground()
                    }
                    scope.launch(Dispatchers.IO) { runCatching { AppUpdateManager.cleanupUpdateApks(context) } }
                    if (wasBackgrounded) {
                        wasBackgrounded = false
                        scope.launch {
                            val info = AppUpdateManager.checkForUpdate(context).getOrNull()
                            if (info != null) startupUpdate = info
                        }
                    }
                    scope.launch {
                        kotlinx.coroutines.withTimeoutOrNull(2500L) { AccountManager.refreshCloudHistory() }
                    }
                    WatchSyncManager.scheduleSync()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 连接 NAS 后在 App 前台每 5 秒上报一次在线设备信息（串号、设备名、红果昵称和当前播放内容）
    LaunchedEffect(appInForeground) {
        if (!appInForeground) return@LaunchedEffect
        var beats = 0
        while (appInForeground) {
            NasPresenceReporter.report(player)
            if (beats % 6 == 0) WatchSyncManager.scheduleSync()
            beats++
            delay(5000)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(250)
            player.tick()
        }
    }

    LaunchedEffect(Unit) {
        WatchSyncManager.scheduleSync()
        com.hongguotv.core.AppLogReporter.onAppLaunch()
    }

    var screen by remember { mutableStateOf<PhoneScreen>(if (debugScreen == "rank") PhoneScreen.Catalog else PhoneScreen.Home) }
    var returnScreen by remember { mutableStateOf<PhoneScreen>(PhoneScreen.Home) }
    var homeTab by remember { mutableStateOf(runCatching { FeedTab.valueOf(AppSettings.homeTab) }.getOrDefault(FeedTab.RECOMMEND)) }
    var homeReservationSelected by remember { mutableStateOf(false) }
    var homeAutoPlayEnabled by remember { mutableStateOf(true) }
    var showSearch by remember { mutableStateOf(false) }
    // 首页自动播放画布不可见时（打开搜索、切换其他标签/页面）暂停视频，返回首页后继续播放
    var resumeOnCanvasHidden by remember { mutableStateOf(false) }
    LaunchedEffect(screen, showSearch) {
        if (screen is PhoneScreen.Player) {
            resumeOnCanvasHidden = false
            return@LaunchedEffect
        }
        val canvasVisible = screen is PhoneScreen.Home && !showSearch
        if (canvasVisible) {
            if (resumeOnCanvasHidden) {
                resumeOnCanvasHidden = false
                player.resumeFromBackground()
            }
        } else if (player.playContext == PlayContext.HOME) {
            if (player.pauseForBackground()) resumeOnCanvasHidden = true
        }
    }
    var homeCommentsOpen by remember { mutableStateOf(false) }
    var returnToSearch by remember { mutableStateOf(false) }
    var openingPlayer by remember { mutableStateOf(false) }
    // 启动开屏：保持覆盖，直到首页第一个视频开始播放
    var splashVisible by remember { mutableStateOf(debugScreen == null) }
    var bottomNavHeight by remember { mutableStateOf(0.dp) }
    // 每次启动后台静默检查更新：只有检查成功且发现新版本才提示，失败不打扰且不阻塞其他功能
    LaunchedEffect(Unit) {
        val info = AppUpdateManager.checkForUpdate(context).getOrNull()
        if (info != null) startupUpdate = info
    }
    // 启动后在后台异步预热番茄书城与书架数据，不阻塞首页推荐短剧自动播放。
    LaunchedEffect(Unit) {
        TomatoAccountManager.preloadBookstoreAndShelfAsync()
    }
    // 启动后后台异步预热剧集页的榜单与筛选首屏数据，不阻塞首页起播。
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { repository.warmRankingAndFilter() } }
    }
    LaunchedEffect(player.playing, player.loading, player.error, player.currentSeries?.id, screen, splashVisible) {
        if (splashVisible && screen is PhoneScreen.Home &&
            player.playContext == PlayContext.HOME && player.currentSeries != null &&
            (!player.loading || player.error != null)
        ) {
            splashVisible = false
        }
    }
    LaunchedEffect(splashVisible) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = splashVisible
        controller.isAppearanceLightNavigationBars = splashVisible
    }
    val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    // 左右进出播放页：跟手拖动偏移与收尾动画（0 表示静止）
    var homeDragX by remember { mutableFloatStateOf(0f) }   // 首页左滑时为负
    var playerDragX by remember { mutableFloatStateOf(0f) } // 播放页右滑时为正
    var pendingPlayer by remember { mutableStateOf<PhoneScreen.Player?>(null) }
    var dragAnimJob by remember { mutableStateOf<Job?>(null) }

    fun exitPlayer() {
        player.saveProgress()
        val target = returnScreen
        if (target !is PhoneScreen.Home || returnToSearch) {
            player.stop()
        }
        screen = target
        if (returnToSearch) {
            returnToSearch = false
            showSearch = true
        }
    }

    fun cancelDragAnim() {
        dragAnimJob?.cancel()
        dragAnimJob = null
    }

    fun startHomeDrag(dx: Float) {
        if (screen !is PhoneScreen.Home || showSearch || openingPlayer || homeCommentsOpen) {
            homeDragX = 0f
            return
        }
        val neg = dx.coerceAtMost(0f)
        if (neg < 0f && pendingPlayer == null) {
            val sNow = player.currentSeries
            val dNow = player.currentDetail
            if (sNow != null && dNow != null && dNow.episodes.isNotEmpty()) {
                pendingPlayer = PhoneScreen.Player(
                    sNow, dNow,
                    player.currentEpisodeIndex.coerceIn(0, dNow.episodes.size - 1)
                )
            }
        }
        cancelDragAnim()
        homeDragX = neg.coerceIn(-widthPx, 0f)
    }

    fun endHomeDrag(totalDx: Float, velocity: Float) {
        if (screen !is PhoneScreen.Home) return
        val cur = homeDragX
        val shouldOpen = cur < 0f && pendingPlayer != null &&
            (-cur >= widthPx * 0.22f || velocity <= -2000f)
        cancelDragAnim()
        if (shouldOpen) {
            dragAnimJob = scope.launch {
                animate(cur, -widthPx, animationSpec = tween(180, easing = FastOutSlowInEasing)) { v, _ ->
                    homeDragX = v
                }
                val target = pendingPlayer
                if (target != null) {
                    val feedTab = homeTab
                    player.setDynamicQueue({ anchorId -> nextSeriesInFeed(homeState, feedTab, anchorId) }, target.series.id)
                    returnScreen = PhoneScreen.Home
                    returnToSearch = false
                    screen = target
                }
                pendingPlayer = null
                homeDragX = 0f
            }
        } else {
            dragAnimJob = scope.launch {
                animate(cur, 0f, animationSpec = tween(180, easing = FastOutSlowInEasing)) { v, _ ->
                    homeDragX = v
                }
                homeDragX = 0f
                pendingPlayer = null
                player.playContext = PlayContext.HOME
            }
        }
    }

    fun cancelHomeDrag() {
        val cur = homeDragX
        if (cur == 0f) {
            pendingPlayer = null
            return
        }
        cancelDragAnim()
        dragAnimJob = scope.launch {
            animate(cur, 0f, animationSpec = tween(180, easing = FastOutSlowInEasing)) { v, _ ->
                homeDragX = v
            }
            homeDragX = 0f
            pendingPlayer = null
            player.playContext = PlayContext.HOME
        }
    }

    fun openPlayerAnimated(series: Series, detail: Detail, index: Int) {
        val feedTab = homeTab
        player.setDynamicQueue({ anchorId -> nextSeriesInFeed(homeState, feedTab, anchorId) }, series.id)
        val target = PhoneScreen.Player(series, detail, index)
        if (screen !is PhoneScreen.Home) {
            returnScreen = PhoneScreen.Home
            returnToSearch = false
            screen = target
            return
        }
        cancelDragAnim()
        pendingPlayer = target
        dragAnimJob = scope.launch {
            animate(homeDragX, -widthPx, animationSpec = tween(280, easing = FastOutSlowInEasing)) { v, _ ->
                homeDragX = v
            }
            returnScreen = PhoneScreen.Home
            returnToSearch = false
            screen = target
            pendingPlayer = null
            homeDragX = 0f
        }
    }

    fun exitPlayerAnimated() {
        if (screen !is PhoneScreen.Player) return
        cancelDragAnim()
        val start = playerDragX.coerceAtLeast(0f)
        dragAnimJob = scope.launch {
            animate(start, widthPx, animationSpec = tween(220, easing = FastOutSlowInEasing)) { v, _ ->
                playerDragX = v
            }
            playerDragX = 0f
            exitPlayer()
        }
    }

    DisposableEffect(screen) {
        if (screen is PhoneScreen.Home) {
            player.onHomeEpisodeEnded = { series, detail, nextIndex ->
                if (screen is PhoneScreen.Home) {
                    openPlayerAnimated(series, detail, nextIndex)
                    true
                } else {
                    false
                }
            }
        } else {
            player.onHomeEpisodeEnded = null
        }
        onDispose { }
    }

    fun openSeries(
        series: Series,
        queue: List<Series> = emptyList(),
        fromSearch: Boolean = false,
        fixedList: Boolean = false,
    ) {
        if (openingPlayer || screen is PhoneScreen.Player) return
        openingPlayer = true
        val entry = screen
        if (fromSearch) showSearch = false
        scope.launch {
            val cloudRefresh = async {
                kotlinx.coroutines.withTimeoutOrNull(2500L) { AccountManager.refreshCloudHistory() }
            }
            val detail = DownloadManager.cachedDetail(series.id)
                ?: player.cachedDetail(series.id)
                ?: runCatching {
                    withContext(Dispatchers.IO) { repository.detail(series) }
                }.getOrNull()
            cloudRefresh.await()
            openingPlayer = false
            if (detail == null || detail.episodes.isEmpty()) {
                Toast.makeText(context, "剧集加载失败，请稍后重试", Toast.LENGTH_SHORT).show()
                if (fromSearch) showSearch = true
                return@launch
            }
            // 从分类/短剧列表进入时可能没有传海报，用详情里的完整剧集信息补齐，
            // 同时回填本地历史/收藏里同一部剧缺失的海报。
            val resolvedSeries =
                series.copy(
                    title = series.title.ifBlank { detail.series.title },
                    cover = series.cover.ifBlank { detail.series.cover },
                    description = series.description.ifBlank { detail.series.description },
                    badge = series.badge.ifBlank { detail.series.badge },
                    tags = series.tags.ifBlank { detail.series.tags },
                    officialBadge = "",
                )
            val resolvedDetail = if (detail.series == resolvedSeries) detail else detail.copy(series = resolvedSeries)
            player.rememberDetail(resolvedSeries, resolvedDetail)
            LocalStore.touchSeries(resolvedSeries)
            val playQueue = queue.toList()
            if (fixedList) {
                player.setPlayQueue({ playQueue }, resolvedSeries.id)
            } else {
                // 历史/预约/搜索/收藏/相关剧集/小说改编/本地缓存等来源：下一部从推荐列表第一条开始
                player.useRecommendQueue("")
            }
            returnScreen = entry
            returnToSearch = fromSearch
            val hist = LocalStore.historyFor(resolvedSeries.id)
            val idx = hist?.episodeIndex?.coerceIn(0, (resolvedDetail.episodes.size - 1).coerceAtLeast(0)) ?: 0
            val pos = if (hist?.episodeIndex == idx) hist.positionMs else 0L
            player.recordOpenedHistory(resolvedSeries, resolvedDetail, idx, pos)
            screen = PhoneScreen.Player(resolvedSeries, resolvedDetail, idx)
        }
    }

    fun switchMain(target: PhoneScreen) {
        // 未登录番茄账号时，书城与书架（番茄相关页面）不切换，仅提示先登录。
        if ((target == PhoneScreen.Novel || target == PhoneScreen.Shelf) && !TomatoAccountManager.signedIn) {
            Toast.makeText(context, "请先登录番茄账号", Toast.LENGTH_SHORT).show()
            return
        }
        // 离开首页时仅暂停播放，返回首页后继续播放（由首页画布可见性逻辑处理）
        screen = target
    }

    BackHandler(enabled = showSearch || screen is PhoneScreen.Player) {
        when {
            showSearch -> showSearch = false
            screen is PhoneScreen.Player -> exitPlayerAnimated()
        }
    }

    val isMain = screen is PhoneScreen.Home || screen is PhoneScreen.Local || screen is PhoneScreen.Novel ||
        screen is PhoneScreen.Catalog || screen is PhoneScreen.Shelf || screen is PhoneScreen.Mine
    val bottomNavVisible = isMain && !showSearch && !homeCommentsOpen && !MainBottomNavState.hidden
    CompositionLocalProvider(
        LocalBottomNavHeight provides if (bottomNavVisible) bottomNavHeight else 0.dp,
        LocalContentRepository provides repository,
        LocalPhonePlayer provides player,
    ) {
    Box(Modifier.fillMaxSize().background(AppBg)) {
        // 播放页右滑时，底层同时渲染主页跟手滑入（仅返回首页时显示首页）
        if (screen is PhoneScreen.Player && playerDragX > 0f && returnScreen is PhoneScreen.Home) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = playerDragX - widthPx }) {
                HomeFeedScreen(
                    homeState = homeState,
                    player = player,
                    tab = homeTab,
                    onTabChanged = { homeTab = it; AppSettings.updateHomeTab(it.name) },
                    onOpenSearch = { showSearch = true },
                    onPlay = { series, detail, index -> openPlayerAnimated(series, detail, index) },
                    reservationSelected = homeReservationSelected,
                    onReservationSelected = { homeReservationSelected = it },
                    onOpenReservation = { series -> openSeries(series) },
                    onCommentOpenChanged = { homeCommentsOpen = it },
                    autoPlayEnabled = homeAutoPlayEnabled,
                    onAutoPlayEnabled = { homeAutoPlayEnabled = it },
                    onOpenPlayDrag = { startHomeDrag(it) },
                    onOpenPlayDragEnd = { dx, v -> endHomeDrag(dx, v) },
                    onOpenPlayDragCancel = { cancelHomeDrag() },
                    modifier = Modifier.fillMaxSize(),
                    preview = true
                )
                BottomNav(
                    current = PhoneScreen.Home,
                    onSelect = { switchMain(it) },
                    onHeightChange = { bottomNavHeight = it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        }

        // 书城页面保持组合：从分类短剧搜索列表进入播放页后，返回时保留落地页/筛选/滚动位置
        if (screen is PhoneScreen.Novel || (screen is PhoneScreen.Player && returnScreen is PhoneScreen.Novel)) {
            Box(Modifier.fillMaxSize()) {
                TomatoBookstoreScreen(
                    onOpenHongguoSeries = { seriesId, title, cover ->
                        openSeries(Series(seriesId, title.ifBlank { "漫剧" }, cover = cover))
                    },
                )
            }
        }

        Box(Modifier.fillMaxSize().graphicsLayer {
            translationX = when {
                screen is PhoneScreen.Home -> homeDragX
                screen is PhoneScreen.Player -> playerDragX
                else -> 0f
            }
        }) {
        AnimatedContent(
            targetState = screen,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val from = initialState
                val to = targetState
                val betweenHomeAndPlayer =
                    (from is PhoneScreen.Home && to is PhoneScreen.Player) ||
                        (from is PhoneScreen.Player && to is PhoneScreen.Home)
                if (betweenHomeAndPlayer) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                }
            },
            label = "screenTransition"
        ) { current ->
            when (current) {
            PhoneScreen.Home -> HomeFeedScreen(
                homeState = homeState,
                player = player,
                tab = homeTab,
                onTabChanged = { homeTab = it; AppSettings.updateHomeTab(it.name) },
                onOpenSearch = { showSearch = true },
                onPlay = { series, detail, index -> openPlayerAnimated(series, detail, index) },
                reservationSelected = homeReservationSelected,
                onReservationSelected = { homeReservationSelected = it },
                onOpenReservation = { series -> openSeries(series) },
                onCommentOpenChanged = { homeCommentsOpen = it },
                autoPlayEnabled = homeAutoPlayEnabled,
                onAutoPlayEnabled = { homeAutoPlayEnabled = it },
                onOpenPlayDrag = { startHomeDrag(it) },
                onOpenPlayDragEnd = { dx, v -> endHomeDrag(dx, v) },
                onOpenPlayDragCancel = { cancelHomeDrag() },
                modifier = Modifier.fillMaxSize()
            )
            PhoneScreen.Local -> LocalScreen(
                onOpenCached = { series, queue -> openSeries(series, queue) }
            )
            PhoneScreen.Novel -> Box(Modifier.fillMaxSize()) {}
            PhoneScreen.Catalog -> SeriesScreen(
                repository = repository,
                onOpenDetail = { series, queue -> openSeries(series, queue, fixedList = true) },
                onOpenSearch = { showSearch = true }
            )
            PhoneScreen.Shelf -> TomatoLibraryScreen()
            PhoneScreen.Mine -> MineScreen(
                player = player,
                onOpenDetail = { series, queue -> openSeries(series, queue) },
                onOpenSearch = { showSearch = true }
            )
            is PhoneScreen.Player -> PlayerEntry(
                screen = current,
                player = player,
                onBack = { exitPlayerAnimated() },
            )
            }
        }
        }

        // 首页左滑时，播放页从右侧跟手滑入
        if (screen is PhoneScreen.Home && pendingPlayer != null && homeDragX < 0f) {
            val target = pendingPlayer!!
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = widthPx + homeDragX }) {
                PlayerEntry(
                    screen = target,
                    player = player,
                    onBack = {},
                )
            }
        }

        if (showSearch) {
            SearchScreen(
                repository = repository,
                onBack = { showSearch = false },
                onOpenDetail = { series, queue -> openSeries(series, queue, fromSearch = true) }
            )
        }

        if (openingPlayer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Accent)
            }
        }

        if (bottomNavVisible) {
            BottomNav(
                current = screen,
                onSelect = { switchMain(it) },
                onHeightChange = { bottomNavHeight = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer {
                        translationX = if (screen is PhoneScreen.Home) homeDragX else 0f
                    }
            )
        }

        if (splashVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(100f)
                    .background(Color(0xFFF7F5F2))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
            ) {
                Image(
                    painter = painterResource(R.drawable.splash_portrait),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        startupUpdate?.let { info ->
            AppUpdateDialog(initialUpdate = info, onDismiss = { startupUpdate = null })
        }
    }
    }
}

@Composable
private fun PlayerEntry(
    screen: PhoneScreen.Player,
    player: PhonePlayer,
    onBack: () -> Unit,
) {
    LaunchedEffect(screen) {
        val hist = LocalStore.historyFor(screen.series.id)
        val idx = screen.episodeIndex.coerceIn(0, (screen.detail.episodes.size - 1).coerceAtLeast(0))
        val episodePos = LocalStore.episodeProgressMs(screen.series.id, idx)
        val lastIndex = screen.detail.episodes.lastIndex
        // 最后一集已播完（按集进度已清除）时从 0 重播，避免刚进去就触发下一部
        val pos = if (idx == lastIndex) {
            episodePos
        } else if (episodePos > 0L) {
            episodePos
        } else if (hist?.episodeIndex == idx) {
            hist.positionMs
        } else {
            0L
        }
        player.recordOpenedHistory(screen.series, screen.detail, idx, pos)
        if (player.currentSeries?.id != screen.series.id || player.currentVid != screen.detail.episodes.getOrNull(screen.episodeIndex)) {
            player.play(screen.series, screen.detail, idx, pos, autoPlay = true)
        }
    }
    PlayerScreen(
        player = player,
        onBack = onBack
    )
}

@Composable
private fun BottomNav(
    current: PhoneScreen,
    onSelect: (PhoneScreen) -> Unit,
    modifier: Modifier = Modifier,
    onHeightChange: (Dp) -> Unit = {},
) {
    val navDensity = LocalDensity.current
    val items = listOf(
        "推荐" to PhoneScreen.Home,
        "剧集" to PhoneScreen.Catalog,
        "本地" to PhoneScreen.Local,
        "书城" to PhoneScreen.Novel,
        "书架" to PhoneScreen.Shelf,
        "我的" to PhoneScreen.Mine,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { onHeightChange(with(navDensity) { it.height.toDp() }) }
            .background(AppBgSoft)
            .navigationBarsPadding()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (label, target) ->
            val selected = current::class == target::class
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .clickable { if (!selected) onSelect(target) }
                    .padding(vertical = 4.dp)
            ) {
                BottomNavIcon(target = target, color = if (selected) Accent else TextDim)
                Text(
                    label,
                    color = if (selected) Accent else TextSub,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun BottomNavIcon(target: PhoneScreen, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(
            width = 1.7.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        fun p(x: Float, y: Float) = Offset(w * x, h * y)
        when (target) {
            PhoneScreen.Home -> {
                // 推荐：主星芒 + 小星芒
                val big = Path().apply {
                    moveTo(w * 0.44f, h * 0.10f)
                    quadraticBezierTo(w * 0.47f, h * 0.42f, w * 0.80f, h * 0.46f)
                    quadraticBezierTo(w * 0.47f, h * 0.50f, w * 0.44f, h * 0.84f)
                    quadraticBezierTo(w * 0.41f, h * 0.50f, w * 0.08f, h * 0.46f)
                    quadraticBezierTo(w * 0.41f, h * 0.42f, w * 0.44f, h * 0.10f)
                    close()
                }
                drawPath(big, color, style = stroke)
                drawCircle(color, radius = w * 0.055f, center = p(0.82f, 0.20f))
            }
            PhoneScreen.Catalog -> {
                // 剧集：胶片框 + 播放三角
                drawRoundRect(
                    color,
                    topLeft = p(0.08f, 0.16f),
                    size = Size(w * 0.84f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.16f, h * 0.16f),
                    style = stroke,
                )
                val play = Path().apply {
                    moveTo(w * 0.40f, h * 0.35f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.40f, h * 0.65f)
                    close()
                }
                drawPath(play, color, style = stroke)
            }
            PhoneScreen.Local -> {
                // 本地：下载箭头 + 托盘
                drawLine(color, p(0.50f, 0.14f), p(0.50f, 0.62f), stroke.width, cap = StrokeCap.Round)
                val head = Path().apply {
                    moveTo(w * 0.30f, h * 0.44f)
                    lineTo(w * 0.50f, h * 0.64f)
                    lineTo(w * 0.70f, h * 0.44f)
                }
                drawPath(head, color, style = stroke)
                val tray = Path().apply {
                    moveTo(w * 0.16f, h * 0.68f)
                    lineTo(w * 0.16f, h * 0.84f)
                    lineTo(w * 0.84f, h * 0.84f)
                    lineTo(w * 0.84f, h * 0.68f)
                }
                drawPath(tray, color, style = stroke)
            }
            PhoneScreen.Novel -> {
                // 书城：翻开的书
                val left = Path().apply {
                    moveTo(w * 0.50f, h * 0.28f)
                    quadraticBezierTo(w * 0.32f, h * 0.18f, w * 0.10f, h * 0.22f)
                    lineTo(w * 0.10f, h * 0.78f)
                    quadraticBezierTo(w * 0.32f, h * 0.74f, w * 0.50f, h * 0.84f)
                }
                val right = Path().apply {
                    moveTo(w * 0.50f, h * 0.28f)
                    quadraticBezierTo(w * 0.68f, h * 0.18f, w * 0.90f, h * 0.22f)
                    lineTo(w * 0.90f, h * 0.78f)
                    quadraticBezierTo(w * 0.68f, h * 0.74f, w * 0.50f, h * 0.84f)
                }
                drawPath(left, color, style = stroke)
                drawPath(right, color, style = stroke)
                drawLine(color, p(0.50f, 0.28f), p(0.50f, 0.84f), stroke.width, cap = StrokeCap.Round)
            }
            PhoneScreen.Shelf -> {
                // 书架：三本竖立的书
                drawRoundRect(
                    color,
                    topLeft = p(0.12f, 0.16f),
                    size = Size(w * 0.20f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.06f, h * 0.06f),
                    style = stroke,
                )
                drawRoundRect(
                    color,
                    topLeft = p(0.40f, 0.22f),
                    size = Size(w * 0.20f, h * 0.62f),
                    cornerRadius = CornerRadius(w * 0.06f, h * 0.06f),
                    style = stroke,
                )
                val lean = Path().apply {
                    moveTo(w * 0.72f, h * 0.22f)
                    lineTo(w * 0.86f, h * 0.26f)
                    lineTo(w * 0.80f, h * 0.84f)
                    lineTo(w * 0.66f, h * 0.80f)
                    close()
                }
                drawPath(lean, color, style = stroke)
            }
            else -> {
                // 我的：头像 + 肩部
                drawCircle(color, radius = w * 0.17f, center = p(0.50f, 0.32f), style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.16f, h * 0.86f)
                    quadraticBezierTo(w * 0.22f, h * 0.58f, w * 0.50f, h * 0.58f)
                    quadraticBezierTo(w * 0.78f, h * 0.58f, w * 0.84f, h * 0.86f)
                }
                drawPath(body, color, style = stroke)
            }
        }
    }
}
