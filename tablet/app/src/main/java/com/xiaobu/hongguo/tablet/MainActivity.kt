package com.xiaobu.hongguo.tablet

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
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import coil.compose.AsyncImage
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

sealed interface PhoneScreen {
    data object Home : PhoneScreen
    data object Local : PhoneScreen
    data object Rank : PhoneScreen
    data object Filter : PhoneScreen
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
            context.getSharedPreferences("hongguo_tablet_device", Context.MODE_PRIVATE)
        )
        AccountManager.init(context)
        CodecCapabilities.init(context)
        ContentRepository.deviceStore = PreferencesPlayerDeviceStore(
            context.getSharedPreferences("hongguo_phone_device", Context.MODE_PRIVATE)
        )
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

    var screen by remember { mutableStateOf<PhoneScreen>(if (debugScreen == "rank") PhoneScreen.Rank else PhoneScreen.Home) }
    var returnScreen by remember { mutableStateOf<PhoneScreen>(PhoneScreen.Home) }
    var homeTab by remember { mutableStateOf(runCatching { FeedTab.valueOf(AppSettings.homeTab) }.getOrDefault(FeedTab.RECOMMEND)) }
    var homeReservationSelected by remember { mutableStateOf(false) }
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
    var homeCommentsFor by remember { mutableStateOf<Series?>(null) }
    val homeCommentsOpen = homeCommentsFor != null
    var returnToSearch by remember { mutableStateOf(false) }
    var openingPlayer by remember { mutableStateOf(false) }
    val activity = remember(context) { context as? Activity }
    val orientationTracker = remember { PhysicalOrientationTracker(context) }
    DisposableEffect(Unit) {
        runCatching { orientationTracker.enable() }
        onDispose { runCatching { orientationTracker.disable() } }
    }
    val windowConfig = LocalConfiguration.current
    val windowLandscape = windowConfig.screenWidthDp > windowConfig.screenHeightDp
    // 平板开屏按打开软件时的系统横竖屏状态固定选图
    val splashLandscape = remember { windowConfig.screenWidthDp > windowConfig.screenHeightDp }
    var splashVisible by remember { mutableStateOf(debugScreen == null) }
    // 每次启动后台静默检查更新：只有检查成功且发现新版本才提示，失败不打扰且不阻塞其他功能
    LaunchedEffect(Unit) {
        val info = AppUpdateManager.checkForUpdate(context).getOrNull()
        if (info != null) startupUpdate = info
    }
    LaunchedEffect(player.playing, player.currentSeries?.id, screen, splashVisible) {
        if (splashVisible && screen is PhoneScreen.Home && player.playing &&
            player.playContext == PlayContext.HOME && player.currentSeries != null
        ) {
            splashVisible = false
        }
    }
    LaunchedEffect(splashVisible) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = splashVisible
        controller.isAppearanceLightNavigationBars = splashVisible
    }
    // 播放页四个方向按钮切换后锁定目标方向，不跟随系统方向变化，退出播放页后恢复
    var manualOrientation by remember { mutableStateOf<Int?>(null) }
    var manualBaseRotation by remember { mutableStateOf(0) }
    val manualOrientationActive = manualOrientation != null && screen is PhoneScreen.Player
    LaunchedEffect(screen) {
        if (screen !is PhoneScreen.Player) manualOrientation = null
    }
    var orientationOverride by remember { mutableStateOf<Boolean?>(null) }
    val landscapeLayout = if (manualOrientationActive) {
        manualOrientation == 1 || manualOrientation == 3
    } else (orientationOverride ?: windowLandscape)
    LaunchedEffect(windowLandscape, orientationOverride) {
        if (orientationOverride != null && windowLandscape == orientationOverride) {
            orientationOverride = null
        }
    }
    LaunchedEffect(windowLandscape, orientationOverride, screen) {
        if (screen !is PhoneScreen.Player && orientationOverride == null) {
            orientationTracker.updateFallback(windowLandscape)
        }
    }
    val widthPx = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.toPx() }
    // 左右进出播放页：跟手拖动偏移与收尾动画（0 表示静止）
    var homeDragX by remember { mutableFloatStateOf(0f) }   // 首页左滑时为负
    var playerDragX by remember { mutableFloatStateOf(0f) } // 播放页右滑时为正
    var pendingPlayer by remember { mutableStateOf<PhoneScreen.Player?>(null) }
    var dragAnimJob by remember { mutableStateOf<Job?>(null) }
    val isMainScreen = screen is PhoneScreen.Home || screen is PhoneScreen.Local ||
        screen is PhoneScreen.Rank || screen is PhoneScreen.Filter || screen is PhoneScreen.Mine

    fun exitPlayer() {
        player.saveProgress()
        manualOrientation = null
        // 退出播放页按当前物理方向回到横屏版或竖屏版，不受播放页强制横屏影响
        val physicalLandscape = orientationTracker.isLandscape
        orientationOverride = physicalLandscape
        runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR }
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
        manualOrientation = null
        homeCommentsFor = null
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
        manualOrientation = null
        homeCommentsFor = null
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
            player.rememberDetail(series, detail)
            val playQueue = queue.toList()
            if (fixedList) {
                player.setPlayQueue({ playQueue }, series.id)
            } else {
                // 历史/预约/搜索/收藏/相关剧集/小说改编/本地缓存等来源：下一部从推荐列表第一条开始
                player.useRecommendQueue("")
            }
            returnScreen = entry
            returnToSearch = fromSearch
            val hist = LocalStore.historyFor(series.id)
            val idx = hist?.episodeIndex?.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0)) ?: 0
            val pos = if (hist?.episodeIndex == idx) hist.positionMs else 0L
            player.recordOpenedHistory(series, detail, idx, pos)
            screen = PhoneScreen.Player(series, detail, idx)
        }
    }

    fun switchMain(target: PhoneScreen) {
        // 离开首页时仅暂停播放，返回首页后继续播放（由首页画布可见性逻辑处理）
        manualOrientation = null
        homeCommentsFor = null
        screen = target
    }

    BackHandler(enabled = showSearch || screen is PhoneScreen.Player) {
        when {
            showSearch -> showSearch = false
            screen is PhoneScreen.Player -> if (landscapeLayout || manualOrientationActive) exitPlayer() else exitPlayerAnimated()
        }
    }

    RotatableOrientationFrame(
        active = manualOrientationActive,
        targetRotation = manualOrientation ?: 0,
        baseRotation = manualBaseRotation,
        baseConfig = windowConfig
    ) {
    Box(Modifier.fillMaxSize().background(AppBg)) {
        // 播放页右滑时，底层同时渲染主页跟手滑入
        if (screen is PhoneScreen.Player && playerDragX > 0f) {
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
                    onCommentOpenChanged = {},
                    onOpenPlayDrag = { startHomeDrag(it) },
                    onOpenPlayDragEnd = { dx, v -> endHomeDrag(dx, v) },
                    onOpenPlayDragCancel = { cancelHomeDrag() },
                    modifier = Modifier.fillMaxSize(),
                    preview = true
                )
                if (!landscapeLayout) {
                    BottomNav(
                        current = PhoneScreen.Home,
                        onSelect = { switchMain(it) },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }
        }

        val mainContentModifier = if (landscapeLayout && isMainScreen) {
            Modifier.fillMaxSize().padding(start = 96.dp)
        } else {
            Modifier.fillMaxSize()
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
            modifier = mainContentModifier,
            transitionSpec = {
                val from = initialState
                val to = targetState
                val betweenHomeAndPlayer =
                    (from is PhoneScreen.Home && to is PhoneScreen.Player) ||
                        (from is PhoneScreen.Player && to is PhoneScreen.Home)
                if (betweenHomeAndPlayer) {
                    if (landscapeLayout) fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                    else EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                }
            },
            label = "screenTransition"
        ) { current ->
            when (current) {
            PhoneScreen.Home -> if (landscapeLayout) {
                LandscapeHomeScreen(
                    homeState = homeState,
                    player = player,
                    tab = homeTab,
                    onTabChanged = { homeTab = it; AppSettings.updateHomeTab(it.name) },
                    onOpenSearch = { homeCommentsFor = null; showSearch = true },
                    onPlay = { series, detail, index -> openPlayerAnimated(series, detail, index) },
                    reservationSelected = homeReservationSelected,
                    onReservationSelected = { homeReservationSelected = it },
                    onOpenReservation = { series -> openSeries(series) },
                    commentsFor = homeCommentsFor,
                    onCommentsForChange = { homeCommentsFor = it },
                    onOpenPlayDrag = { startHomeDrag(it) },
                    onOpenPlayDragEnd = { dx, v -> endHomeDrag(dx, v) },
                    onOpenPlayDragCancel = { cancelHomeDrag() },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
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
                    onCommentOpenChanged = {},
                    initialCommentsFor = homeCommentsFor,
                    onCommentsForChanged = { homeCommentsFor = it },
                    onOpenPlayDrag = { startHomeDrag(it) },
                    onOpenPlayDragEnd = { dx, v -> endHomeDrag(dx, v) },
                    onOpenPlayDragCancel = { cancelHomeDrag() },
                    modifier = Modifier.fillMaxSize()
                )
            }
            PhoneScreen.Local -> LocalScreen(
                onOpenCached = { series, queue -> openSeries(series, queue) }
            )
            PhoneScreen.Rank -> RankScreen(
                repository = repository,
                onOpenDetail = { series, queue -> openSeries(series, queue, fixedList = true) },
                onOpenSearch = { showSearch = true }
            )
            PhoneScreen.Filter -> FilterScreen(
                repository = repository,
                onOpenDetail = { series, queue -> openSeries(series, queue, fixedList = true) },
                onOpenSearch = { showSearch = true }
            )
            PhoneScreen.Mine -> MineScreen(
                player = player,
                onOpenDetail = { series, queue -> openSeries(series, queue) },
                onOpenSearch = { showSearch = true }
            )
            is PhoneScreen.Player -> PlayerEntry(
                screen = current,
                player = player,
                tabletLandscape = landscapeLayout,
                manualOrientation = manualOrientationActive,
                onBack = { if (landscapeLayout || manualOrientationActive) exitPlayer() else exitPlayerAnimated() },
                onSwitchOrientation = { target ->
                    manualBaseRotation = activity?.windowManager?.defaultDisplay?.rotation ?: 0
                    manualOrientation = target
                    runCatching { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED }
                }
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
                    tabletLandscape = landscapeLayout,
                    manualOrientation = false,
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

        if (isMainScreen && !showSearch && !openingPlayer) {
            if (landscapeLayout) {
                LandscapeNavRail(
                    current = screen,
                    onSelect = { switchMain(it) },
                    onOpenSearch = { homeCommentsFor = null; showSearch = true },
                    onCloseComments = { homeCommentsFor = null },
                    modifier = Modifier.align(Alignment.CenterStart)
                )
            } else if (!homeCommentsOpen) {
                BottomNav(
                    current = screen,
                    onSelect = { switchMain(it) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer {
                            translationX = if (screen is PhoneScreen.Home) homeDragX else 0f
                        }
                )
            }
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
                    painter = painterResource(
                        if (splashLandscape) R.drawable.splash_landscape else R.drawable.splash_portrait
                    ),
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
private fun RotatableOrientationFrame(
    active: Boolean,
    targetRotation: Int,
    baseRotation: Int,
    baseConfig: Configuration,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val targetPortrait = targetRotation == 0 || targetRotation == 2
        val frameWidth = if (targetPortrait) {
            minOf(baseConfig.screenWidthDp, baseConfig.screenHeightDp)
        } else {
            maxOf(baseConfig.screenWidthDp, baseConfig.screenHeightDp)
        }
        val frameHeight = if (targetPortrait) {
            maxOf(baseConfig.screenWidthDp, baseConfig.screenHeightDp)
        } else {
            minOf(baseConfig.screenWidthDp, baseConfig.screenHeightDp)
        }
        val targetConfig = remember(baseConfig, targetRotation) {
            Configuration(baseConfig).apply {
                orientation = if (targetPortrait) Configuration.ORIENTATION_PORTRAIT
                else Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = frameWidth
                screenHeightDp = frameHeight
            }
        }
        val angle = when (((targetRotation - baseRotation) % 4 + 4) % 4) {
            0 -> 0f
            1 -> 90f
            2 -> 180f
            else -> -90f
        }
        val currentPortrait = baseConfig.screenHeightDp >= baseConfig.screenWidthDp
        val swapSize = targetPortrait != currentPortrait
        val frameModifier = if (active) {
            (if (swapSize) Modifier.requiredSize(width = maxHeight, height = maxWidth)
            else Modifier.fillMaxSize())
                .align(Alignment.Center)
                .graphicsLayer { rotationZ = angle }
        } else {
            Modifier.fillMaxSize()
        }
        Box(frameModifier) {
            CompositionLocalProvider(LocalConfiguration provides if (active) targetConfig else baseConfig) {
                content()
            }
        }
    }
}

@Composable
private fun PlayerEntry(
    screen: PhoneScreen.Player,
    player: PhonePlayer,
    tabletLandscape: Boolean = false,
    manualOrientation: Boolean = false,
    onBack: () -> Unit,
    onSwitchOrientation: (Int) -> Unit = {},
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
        onBack = onBack,
        tabletLandscape = tabletLandscape,
        manualOrientation = manualOrientation,
        onSwitchOrientation = onSwitchOrientation
    )
}

@Composable
private fun BottomNav(
    current: PhoneScreen,
    onSelect: (PhoneScreen) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        "首页" to PhoneScreen.Home,
        "本地" to PhoneScreen.Local,
        "榜单" to PhoneScreen.Rank,
        "筛选" to PhoneScreen.Filter,
        "我的" to PhoneScreen.Mine,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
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
                    .clickable { if (!selected) onSelect(target) }
                    .padding(horizontal = 18.dp, vertical = 4.dp)
            ) {
                TabletNavIcon(target = target, color = if (selected) Accent else TextDim)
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
private fun LandscapeNavRail(
    current: PhoneScreen,
    onSelect: (PhoneScreen) -> Unit,
    onOpenSearch: () -> Unit,
    onCloseComments: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val items = listOf(
        "首页" to PhoneScreen.Home,
        "本地" to PhoneScreen.Local,
        "榜单" to PhoneScreen.Rank,
        "筛选" to PhoneScreen.Filter,
        "我的" to PhoneScreen.Mine,
    )
    Column(
        modifier = modifier
            .width(96.dp)
            .fillMaxHeight()
            .background(AppBgSoft)
            .clickable { onCloseComments() }
            .padding(top = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val signedIn = AccountManager.signedIn
        val avatar = AccountManager.profile?.avatar.orEmpty()
        if (signedIn && avatar.isNotBlank()) {
            AsyncImage(
                model = avatar,
                contentDescription = "账户头像",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(AppBg)
            )
        } else {
            Image(
                painter = painterResource(R.drawable.app_icon),
                contentDescription = "红果",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
        }
        Spacer(Modifier.height(28.dp))
        // 搜索入口：位于首页前面
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSearch)
                .padding(vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(CardBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "搜索",
                    tint = TextMain,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "搜索",
                color = TextSub,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal
            )
        }
        items.forEach { (label, target) ->
            val selected = current::class == target::class
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(target) }
                    .padding(vertical = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) AccentSoft else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    TabletNavIcon(
                        target = target,
                        color = if (selected) Accent else TextDim,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    label,
                    color = if (selected) Accent else TextSub,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
private fun TabletNavIcon(
    target: PhoneScreen,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(22.dp)) {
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
                // 首页：房屋
                val roof = Path().apply {
                    moveTo(w * 0.10f, h * 0.46f)
                    lineTo(w * 0.50f, h * 0.12f)
                    lineTo(w * 0.90f, h * 0.46f)
                }
                drawPath(roof, color, style = stroke)
                val house = Path().apply {
                    moveTo(w * 0.20f, h * 0.42f)
                    lineTo(w * 0.20f, h * 0.86f)
                    lineTo(w * 0.80f, h * 0.86f)
                    lineTo(w * 0.80f, h * 0.42f)
                }
                drawPath(house, color, style = stroke)
                drawRoundRect(
                    color,
                    topLeft = p(0.42f, 0.60f),
                    size = Size(w * 0.16f, h * 0.26f),
                    cornerRadius = CornerRadius(w * 0.05f, h * 0.05f),
                    style = stroke,
                )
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
            PhoneScreen.Rank -> {
                // 榜单：柱状排行 + 基线
                val ratios = listOf(0.34f to 0.50f, 0.50f to 0.32f, 0.66f to 0.14f)
                ratios.forEach { (x, top) ->
                    drawRoundRect(
                        color,
                        topLeft = p(x, top),
                        size = Size(w * 0.18f, h * (0.84f - top)),
                        cornerRadius = CornerRadius(w * 0.05f, h * 0.05f),
                        style = stroke,
                    )
                }
                drawLine(color, p(0.10f, 0.86f), p(0.90f, 0.86f), stroke.width, cap = StrokeCap.Round)
            }
            PhoneScreen.Filter -> {
                // 筛选：两条滑杆 + 圆形滑块
                drawLine(color, p(0.10f, 0.34f), p(0.90f, 0.34f), stroke.width, cap = StrokeCap.Round)
                drawLine(color, p(0.10f, 0.68f), p(0.90f, 0.68f), stroke.width, cap = StrokeCap.Round)
                drawCircle(color, radius = w * 0.11f, center = p(0.34f, 0.34f), style = stroke)
                drawCircle(color, radius = w * 0.11f, center = p(0.66f, 0.68f), style = stroke)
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
