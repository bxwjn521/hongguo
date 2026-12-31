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
private val DEVICE_ID_RE = Regex("^[A-Za-z0-9_-]{8,64}$")

@Composable
private fun AppRoot() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
    remember {
        val stored = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
        val id = if (DEVICE_ID_RE.matches(stored)) stored else {
            "HG-ANDROID-${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}"
        }
        if (id != stored) prefs.edit().putString(KEY_DEVICE_ID, id).apply()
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
            PlaybackSettings.detach(exoPlayer)
            exoPlayer.release()
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumePlaybackOnForeground by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    // 切到后台立即暂停播放，并记住切走前是否处于播放状态
                    val shouldResume = exoPlayer.playWhenReady || exoPlayer.isPlaying
                    if (shouldResume) {
                        runCatching { exoPlayer.pause() }
                        exoPlayer.playWhenReady = false
                    }
                    resumePlaybackOnForeground = shouldResume
                }
                Lifecycle.Event.ON_RESUME -> {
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
    var homeTab by remember { mutableStateOf(HomeTab.RECOMMEND) }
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
        val savedBase = prefs.getString(KEY_BASE_URL, "").orEmpty()
        if (savedBase.isNotBlank()) {
            checkingSaved = true
            val result = ApiClient.testConnection(savedBase)
            checkingSaved = false
            if (result.isSuccess) {
                val resolved = result.getOrNull()?.resolvedBaseUrl?.takeIf { it.isNotBlank() } ?: savedBase
                ApiClient.setBaseUrl(resolved)
                screen = AppScreen.Home
                return@LaunchedEffect
            } else {
                initialError = "上次连接的 NAS 服务无法访问，请检查后重试"
            }
        }
        screen = AppScreen.Connect
    }

    LaunchedEffect(account) {
        ApiClient.setAccountNickname(account?.nickname.orEmpty())
    }

    // 进入主页时恢复已保存的账号登录态
    LaunchedEffect(screen) {
        if (screen == AppScreen.Home) {
            val stored = prefs.getString(KEY_ACCOUNT_TOKEN, "").orEmpty()
            if (account == null && stored.isNotBlank()) {
                ApiClient.setAccountToken(stored)
                val result = runCatching { ApiClient.getAuthMe() }.getOrNull()
                if (result?.first == true && result.second != null) {
                    account = result.second
                } else if (result != null) {
                    ApiClient.setAccountToken("")
                    prefs.edit().putString(KEY_ACCOUNT_TOKEN, "").apply()
                }
            }
        }
    }

    val splashVisible = !homeFirstVideoReady && screen != AppScreen.Connect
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
            }
        )
        AppScreen.Home -> HomeScreen(
            initialTab = homeTab,
            onTabChanged = { homeTab = it },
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
            onLoginSuccess = { token, info ->
                ApiClient.setAccountToken(token)
                prefs.edit().putString(KEY_ACCOUNT_TOKEN, token).apply()
                account = info
            },
            onLogout = {
                ApiClient.setAccountToken("")
                prefs.edit().putString(KEY_ACCOUNT_TOKEN, "").apply()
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
                PlayerPlayQueue.set({ emptyList() }, detail.seriesId)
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
