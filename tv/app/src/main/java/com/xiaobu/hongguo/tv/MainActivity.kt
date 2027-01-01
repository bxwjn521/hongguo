package com.xiaobu.hongguo.tv

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlinx.coroutines.launch

sealed interface AppScreen {
    data object Connect : AppScreen
    data object Home : AppScreen
    data class Detail(val drama: Drama) : AppScreen
    data class Player(val detail: SeriesDetail, val episodeIndex: Int, val fromCanvas: Boolean = false) : AppScreen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            HongguoTvTheme {
                AppRoot()
            }
        }
    }
}

private const val PREFS_NAME = "hongguo_tv_prefs"
private const val KEY_HOST = "host"
private const val KEY_PORT = "port"
private const val KEY_SCHEME = "scheme"
private const val KEY_BASE_URL = "base_url"
private const val KEY_DEVICE_ID = "device_id"
private const val KEY_ACCOUNT_TOKEN = "account_token"
private const val KEY_HOME_TAB = "home_tab"
private val DEVICE_ID_RE = Regex("^[A-Za-z0-9_-]{8,64}$")

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val appScope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    remember {
        val stored = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
        val id = if (DEVICE_ID_RE.matches(stored)) stored else {
            "HG-ANDROID-${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}"
        }
        if (id != stored) prefs.edit().putString(KEY_DEVICE_ID, id).apply()
        TvCore.init(context)
        TVAccountManager.init(context)
        ReservationCenter.init(context)
        ApiClient.setDeviceId(id)
        val model = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .ifBlank { "Android TV" }
        ApiClient.setDeviceName(model)
        id
    }
    val bandwidthMeter = remember {
        TrackingBandwidthMeter(DefaultBandwidthMeter.Builder(context).build())
    }
    val exoPlayer = remember {
        PlaybackSettings.init(context)
        DanmakuSettings.init(context)
        DisplaySettings.init(context)
        ExoPlayer.Builder(context).setBandwidthMeter(bandwidthMeter).build().also {
            PlaybackSettings.attach(it)
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose {
            TvPlayback.release()
            PlaybackSettings.detach(exoPlayer)
            exoPlayer.release()
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumePlaybackOnForeground by remember { mutableStateOf(false) }
    var startupUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var resumeAfterUpdateDialog by remember { mutableStateOf(false) }
    var wasBackgrounded by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    wasBackgrounded = true
                    // 切到后台立即暂停播放，并记住切走前是否处于播放状态
                    val shouldResume = exoPlayer.playWhenReady || exoPlayer.isPlaying
                    if (shouldResume) {
                        runCatching { exoPlayer.pause() }
                        exoPlayer.playWhenReady = false
                    }
                    resumePlaybackOnForeground = shouldResume
                }
                Lifecycle.Event.ON_RESUME -> {
                    appScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { AppUpdateManager.cleanupUpdateApks(context) } }
                    if (TVAccountManager.signedIn) {
                        appScope.launch { runCatching { ReservationCenter.retryPendingOnly() } }
                    }
                    if (wasBackgrounded) {
                        wasBackgrounded = false
                        appScope.launch {
                            val info = AppUpdateManager.checkForUpdate(context).getOrNull()
                            if (info != null) startupUpdate = info
                        }
                    }
                    if (resumePlaybackOnForeground) {
                        resumePlaybackOnForeground = false
                        runCatching {
                            exoPlayer.playWhenReady = true
                            exoPlayer.play()
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    var screen by remember { mutableStateOf<AppScreen?>(null) }
    var homeFirstVideoReady by remember { mutableStateOf(false) }
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                homeFirstVideoReady = true
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }
    var homeTab by remember {
        mutableStateOf(runCatching { HomeTab.valueOf(prefs.getString(KEY_HOME_TAB, "").orEmpty()) }.getOrDefault(HomeTab.RECOMMEND))
    }
    var playerBackTarget by remember { mutableStateOf<AppScreen>(AppScreen.Home) }
    var pendingRestore by remember { mutableStateOf<PlaybackSnapshot?>(null) }
    var pendingSearchRestore by remember { mutableStateOf<SearchSession?>(null) }
    var pendingPosterRestore by remember { mutableStateOf<PosterReturnInfo?>(null) }
    var account by remember { mutableStateOf<AccountInfo?>(null) }
    var savedHost by remember { mutableStateOf(prefs.getString(KEY_HOST, "").orEmpty()) }
    var savedPort by remember { mutableStateOf(prefs.getString(KEY_PORT, "").orEmpty()) }
    var savedScheme by remember {
        mutableStateOf(
            prefs.getString(KEY_SCHEME, "").orEmpty().ifBlank {
                if (prefs.getString(KEY_BASE_URL, "").orEmpty().startsWith("https://", ignoreCase = true)) {
                    "https://"
                } else {
                    "http://"
                }
            }
        )
    }
    var initialError by remember { mutableStateOf("") }
    var checkingSaved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val info = AppUpdateManager.checkForUpdate(context).getOrNull()
        if (info != null) startupUpdate = info
    }
    LaunchedEffect(Unit) {
        com.hongguotv.core.AppLogReporter.onAppLaunch()
    }
    LaunchedEffect(TVAccountManager.signedIn) {
        if (TVAccountManager.signedIn) runCatching { ReservationCenter.refresh(force = true) }
    }

    PlayerPlayQueue.configureRecommend { anchorId -> TvRecommendQueue.next(anchorId) }

    LaunchedEffect(Unit) {
        // TV 直连红果官方接口，NAS 连接仅用于已看集合同步与在线设备上报，不再阻塞启动。
        val savedBase = prefs.getString(KEY_BASE_URL, "").orEmpty()
        if (savedBase.isNotBlank()) {
            ApiClient.setBaseUrl(savedBase)
            screen = AppScreen.Home
            // 后台解析公网入口 302 跳转后的最终地址；失败也继续使用已保存地址或离线模式
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { ApiClient.testConnection(savedBase).getOrNull() }.getOrNull()
            }
            result?.let { connection ->
                val resolved = connection.resolvedBaseUrl.takeIf { it.isNotBlank() } ?: savedBase
                ApiClient.setBaseUrl(resolved)
            }
        } else {
            screen = AppScreen.Home
        }
    }

    LaunchedEffect(account) {
        ApiClient.setAccountNickname(account?.nickname.orEmpty())
    }

    // 离开主页进入详情/连接页时暂停画布播放；返回主页后由 HomeScreen 恢复
    LaunchedEffect(screen) {
        if (screen is AppScreen.Detail || screen == AppScreen.Connect) {
            runCatching { exoPlayer.pause() }
        }
    }

    // 进入主页时恢复已保存的红果账号登录态（TV 本机直连红果账号，不再使用 NAS 账号 token）
    LaunchedEffect(screen, TVAccountManager.profile) {
        if (screen == AppScreen.Home && account == null) {
            TVAccountManager.accountInfo()?.let { account = it }
        }
    }

    val splashVisible = !homeFirstVideoReady && screen != AppScreen.Connect
    // 打开更新弹窗时暂停播放，关闭后恢复
    LaunchedEffect(startupUpdate != null, splashVisible) {
        val dialogVisible = startupUpdate != null && !splashVisible
        if (dialogVisible) {
            resumeAfterUpdateDialog = false
            while (true) {
                if (exoPlayer.playWhenReady || exoPlayer.isPlaying) {
                    resumeAfterUpdateDialog = true
                    runCatching { exoPlayer.pause() }
                    exoPlayer.playWhenReady = false
                }
                kotlinx.coroutines.delay(100)
            }
        } else if (resumeAfterUpdateDialog) {
            resumeAfterUpdateDialog = false
            runCatching {
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
    when (val current = screen) {
        null -> StartupLoading(checking = checkingSaved)
        AppScreen.Connect -> ConnectionScreen(
            initialScheme = savedScheme,
            initialHost = savedHost,
            initialPort = savedPort,
            initialError = initialError,
            onConnected = { scheme, host, port, baseUrl, resolvedBaseUrl ->
                savedScheme = scheme
                savedHost = host
                savedPort = port
                initialError = ""
                prefs.edit()
                    .putString(KEY_SCHEME, scheme)
                    .putString(KEY_HOST, host)
                    .putString(KEY_PORT, port)
                    .putString(KEY_BASE_URL, baseUrl)
                    .apply()
                ApiClient.setBaseUrl(resolvedBaseUrl)
                screen = AppScreen.Home
            },
            onSkip = { screen = AppScreen.Home }
        )
        AppScreen.Home -> HomeScreen(
            initialTab = homeTab,
            onTabChanged = { homeTab = it; prefs.edit().putString(KEY_HOME_TAB, it.name).apply() },
            onOpenDetail = { drama -> screen = AppScreen.Detail(drama) },
            onPlay = { detail, episodeIndex ->
                playerBackTarget = AppScreen.Home
                screen = AppScreen.Player(detail, episodeIndex, fromCanvas = false)
            },
            onCanvasPlay = { detail, episodeIndex ->
                playerBackTarget = AppScreen.Home
                screen = AppScreen.Player(detail, episodeIndex, fromCanvas = true)
            },
            exoPlayer = exoPlayer,
            bandwidthMeter = bandwidthMeter,
            restoreSnapshot = pendingRestore,
            onRestoreConsumed = { pendingRestore = null },
            restoreSearchSession = pendingSearchRestore,
            onRestoreSearchConsumed = { pendingSearchRestore = null },
            onSearchPlaySession = { session -> pendingSearchRestore = session },
            restorePosterInfo = pendingPosterRestore,
            onPosterRestoreConsumed = { pendingPosterRestore = null },
            onPosterPlayState = { info -> pendingPosterRestore = info },
            signedInAccount = account,
            onLoginSuccess = { _, info ->
                ApiClient.resetFeeds()
                ReservationCenter.clearForAccountChange()
                account = info
                appScope.launch { runCatching { ReservationCenter.refresh(force = true) } }
            },
            onLogout = {
                ApiClient.resetFeeds()
                ReservationCenter.clearForAccountChange()
                account = null
            },
            onEditServer = {
                runCatching { exoPlayer.pause() }
                initialError = ""
                screen = AppScreen.Connect
            }
        )
        is AppScreen.Detail -> DetailScreen(
            initial = current.drama,
            onBack = { screen = AppScreen.Home },
            onPlay = { detail, episodeIndex ->
                playerBackTarget = current
                screen = AppScreen.Player(detail, episodeIndex, fromCanvas = false)
            }
        )
        is AppScreen.Player -> PlayerScreen(
            detail = current.detail,
            initialEpisodeIndex = current.episodeIndex,
            resumeExisting = current.fromCanvas,
            signedIn = account != null,
            exoPlayer = exoPlayer,
            bandwidthMeter = bandwidthMeter,
            onBack = { detail, episodeIndex, positionMs, playing ->
                val backEpisode = detail.episodes.firstOrNull { it.index == episodeIndex }
                val backDurationSec = exoPlayer.duration.takeIf { it > 0L }?.toDouble()?.div(1000.0) ?: 0.0
                if (backEpisode != null && positionMs > 0L) {
                    val watchedSnapshot = TvLocalStore.watchedFor(detail.seriesId) + episodeIndex
                    appScope.launch {
                        runCatching {
                            ApiClient.saveProgress(
                                seriesId = detail.seriesId,
                                seriesTitle = detail.title,
                                cover = detail.cover,
                                episodeIndex = backEpisode.index,
                                vid = backEpisode.vid,
                                positionSec = positionMs / 1000.0,
                                durationSec = backDurationSec,
                                episodeCount = detail.total,
                                watchedIndexes = watchedSnapshot,
                            )
                        }
                    }
                }
                if (current.fromCanvas) {
                    pendingRestore = PlaybackSnapshot(detail, episodeIndex, positionMs, playing)
                } else {
                    runCatching {
                        exoPlayer.pause()
                        exoPlayer.stop()
                        exoPlayer.clearMediaItems()
                    }
                }
                screen = playerBackTarget
            }
        )
    }
    if (splashVisible) {
        Image(
            painter = painterResource(R.drawable.splash_landscape),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
    startupUpdate?.let { info ->
        if (!splashVisible) {
            AppUpdateDialog(initialUpdate = info, onDismiss = { startupUpdate = null })
        }
    }
    }
}

@Composable
private fun StartupLoading(checking: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBg),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Accent)
            Spacer(Modifier.height(16.dp))
            Text(
                if (checking) "正在连接 NAS 服务..." else "正在启动...",
                color = TextSub,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
