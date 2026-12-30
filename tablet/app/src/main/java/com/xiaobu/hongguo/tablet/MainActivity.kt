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
import androidx.compose.ui.graphics.Color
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
    val player = remember {
        PhonePlayer(
            context,
            repository,
            ExoPlayer.Builder(context).build().also { it.setHandleAudioBecomingNoisy(true) },
            scope,
        )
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
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    resumeOnForeground = player.pauseForBackground()
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (resumeOnForeground) {
                        resumeOnForeground = false
                        player.resumeFromBackground()
                    }
                    scope.launch {
                        kotlinx.coroutines.withTimeoutOrNull(2500L) { AccountManager.refreshCloudHistory() }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(250)
            player.tick()
        }
    }

    var screen by remember { mutableStateOf<PhoneScreen>(if (debugScreen == "rank") PhoneScreen.Rank else PhoneScreen.Home) }
    var returnScreen by remember { mutableStateOf<PhoneScreen>(PhoneScreen.Home) }
    var homeTab by remember { mutableStateOf(FeedTab.RECOMMEND) }
    var showSearch by remember { mutableStateOf(false) }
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
    var startupUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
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
                    player.setPlayQueue({ homeState.state(homeTab).items.toList() }, target.series.id)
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

    fun startPlayerDrag(dx: Float) {
        if (screen !is PhoneScreen.Player || showSearch) {
            playerDragX = 0f
            return
        }
        cancelDragAnim()
        playerDragX = dx.coerceIn(0f, widthPx)
    }

    fun endPlayerDrag(totalDx: Float, velocity: Float) {
        if (screen !is PhoneScreen.Player) return
        val cur = playerDragX
        val shouldExit = cur > 0f && (cur >= widthPx * 0.22f || velocity >= 2000f)
        cancelDragAnim()
        if (shouldExit) {
            dragAnimJob = scope.launch {
                animate(cur, widthPx, animationSpec = tween(180, easing = FastOutSlowInEasing)) { v, _ ->
                    playerDragX = v
                }
                playerDragX = 0f
                exitPlayer()
            }
        } else {
            dragAnimJob = scope.launch {
                animate(cur, 0f, animationSpec = tween(180, easing = FastOutSlowInEasing)) { v, _ ->
                    playerDragX = v
                }
                playerDragX = 0f
                player.playContext = PlayContext.PLAYER
                player.homeUpcomingProvider = null
            }
        }
    }

    fun cancelPlayerDrag() {
        val cur = playerDragX
        if (cur == 0f) return
        cancelDragAnim()
        dragAnimJob = scope.launch {
            animate(cur, 0f, animationSpec = tween(180, easing = FastOutSlowInEasing)) { v, _ ->
                playerDragX = v
            }
            playerDragX = 0f
            player.playContext = PlayContext.PLAYER
            player.homeUpcomingProvider = null
        }
    }

    fun openPlayerAnimated(series: Series, detail: Detail, index: Int) {
        manualOrientation = null
        homeCommentsFor = null
        player.setPlayQueue({ homeState.state(homeTab).items.toList() }, series.id)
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

    fun openSeries(series: Series, queue: List<Series> = emptyList(), fromSearch: Boolean = false) {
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
            player.setPlayQueue({ playQueue }, series.id)
            returnScreen = entry
            returnToSearch = fromSearch
            val hist = LocalStore.historyFor(series.id)
            val idx = hist?.episodeIndex?.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0)) ?: 0
            screen = PhoneScreen.Player(series, detail, idx)
        }
    }

    fun switchMain(target: PhoneScreen) {
        if (screen is PhoneScreen.Home && target !is PhoneScreen.Home) player.stop()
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
                    onTabChanged = { homeTab = it },
                    onOpenSearch = { showSearch = true },
                    onPlay = { series, detail, index -> openPlayerAnimated(series, detail, index) },
                    onCommentOpenChanged = {},
                    onOpenPlayDrag = { startHomeDrag(it) },
                    onOpenPlayDragEnd = { dx, v -> endHomeDrag(dx, v) },
                    onOpenPlayDragCancel = { cancelHomeDrag() },
                    modifier = Modifier.fillMaxSize()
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
                    onTabChanged = { homeTab = it },
                    onOpenSearch = { homeCommentsFor = null; showSearch = true },
                    onPlay = { series, detail, index -> openPlayerAnimated(series, detail, index) },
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
                    onTabChanged = { homeTab = it },
                    onOpenSearch = { showSearch = true },
                    onPlay = { series, detail, index -> openPlayerAnimated(series, detail, index) },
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
                onOpenDetail = { series, queue -> openSeries(series, queue) },
                onOpenSearch = { showSearch = true }
            )
            PhoneScreen.Filter -> FilterScreen(
                repository = repository,
                onOpenDetail = { series, queue -> openSeries(series, queue) },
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
                },
                onSwipeBackDrag = { startPlayerDrag(it) },
                onSwipeBackEnd = { dx, v -> endPlayerDrag(dx, v) },
                onSwipeBackCancel = { cancelPlayerDrag() }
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
                    onSwipeBackDrag = {},
                    onSwipeBackEnd = { _, _ -> },
                    onSwipeBackCancel = {}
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
    onSwipeBackDrag: (Float) -> Unit = {},
    onSwipeBackEnd: (Float, Float) -> Unit = { _, _ -> onBack() },
    onSwipeBackCancel: () -> Unit = {},
) {
    LaunchedEffect(screen) {
        if (player.currentSeries?.id != screen.series.id || player.currentVid != screen.detail.episodes.getOrNull(screen.episodeIndex)) {
            val hist = LocalStore.historyFor(screen.series.id)
            val idx = screen.episodeIndex.coerceIn(0, (screen.detail.episodes.size - 1).coerceAtLeast(0))
            val pos = if (hist?.episodeIndex == idx) hist.positionMs else 0L
            player.play(screen.series, screen.detail, idx, pos, autoPlay = true)
        }
    }
    PlayerScreen(
        player = player,
        onBack = onBack,
        onSwipeBackDrag = onSwipeBackDrag,
        onSwipeBackEnd = onSwipeBackEnd,
        onSwipeBackCancel = onSwipeBackCancel,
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
                Text(
                    when (target) {
                        PhoneScreen.Home -> "▣"
                        PhoneScreen.Local -> "⇩"
                        PhoneScreen.Rank -> "▤"
                        PhoneScreen.Filter -> "▦"
                        else -> "●"
                    },
                    color = if (selected) Accent else TextDim,
                    fontSize = 18.sp
                )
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
                    Text(
                        when (target) {
                            PhoneScreen.Home -> "▣"
                            PhoneScreen.Local -> "⇩"
                            PhoneScreen.Rank -> "▤"
                            PhoneScreen.Filter -> "▦"
                            else -> "●"
                        },
                        color = if (selected) Accent else TextDim,
                        fontSize = 21.sp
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
