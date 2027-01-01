package com.xiaobu.hongguo.tv

import android.app.Activity
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.hongguotv.core.formatExpectedOnlineDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HomeTab(val label: String) {
    MINE("我的"),
    RANK("榜单"),
    FILTER("筛选"),
    REAL("真人"),
    AI("AI"),
    RECOMMEND("推荐"),
    RESERVATION("预约")
}

private enum class MineSubTab(val label: String) { HISTORY("历史"), RESERVATION("预约"), FAVORITE("收藏") }

private class FocusRestoreController {
    var restore: (() -> Boolean)? = null
}

data class PosterReturnInfo(
    val mineSub: String = "HISTORY",
    val reservationOnline: Boolean = true,
    val rankGroup: String = "all",
    val rankBoard: String = "ranklist_hot_play_sc",
    val rankGender: String = "",
    val filterSelections: Map<String, Set<String>> = emptyMap(),
    val seriesId: String = "",
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
    val gridSnapshot: GridStateSnapshot? = null
)

@Composable
fun HomeScreen(
    onOpenDetail: (Drama) -> Unit,
    onPlay: (SeriesDetail, Int) -> Unit,
    onCanvasPlay: (SeriesDetail, Int) -> Unit,
    onEditServer: () -> Unit,
    exoPlayer: ExoPlayer,
    bandwidthMeter: BandwidthMeter? = null,
    restoreSnapshot: PlaybackSnapshot? = null,
    onRestoreConsumed: () -> Unit = {},
    restoreSearchSession: SearchSession? = null,
    onRestoreSearchConsumed: () -> Unit = {},
    onSearchPlaySession: (SearchSession) -> Unit = {},
    restorePosterInfo: PosterReturnInfo? = null,
    onPosterRestoreConsumed: () -> Unit = {},
    onPosterPlayState: (PosterReturnInfo) -> Unit = {},
    signedInAccount: AccountInfo? = null,
    onLoginSuccess: (String, AccountInfo) -> Unit = { _, _ -> },
    onLogout: () -> Unit = {},
    initialTab: HomeTab = HomeTab.RECOMMEND,
    onTabChanged: (HomeTab) -> Unit = {}
) {
    var tab by remember { mutableStateOf(initialTab) }
    var initialRestore by remember { mutableStateOf(restoreSnapshot) }
    val initialSearchRestore = remember { restoreSearchSession }
    var showSearch by remember { mutableStateOf(initialSearchRestore != null) }
    var searchSeed by remember { mutableStateOf(initialSearchRestore?.keyword.orEmpty()) }
    var activeSearchSession by remember { mutableStateOf(initialSearchRestore) }
    val initialPosterRestore = remember { restorePosterInfo }
    var activePosterRestore by remember { mutableStateOf(initialPosterRestore) }
    LaunchedEffect(Unit) {
        if (initialSearchRestore != null) onRestoreSearchConsumed()
    }
    LaunchedEffect(Unit) {
        if (initialPosterRestore != null) {
            onPosterRestoreConsumed()
            kotlinx.coroutines.delay(1600)
            if (activePosterRestore === initialPosterRestore) activePosterRestore = null
        }
    }
    var searchReturnTick by remember { mutableStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showLoginDialog by remember { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }
    val isAutoTab = tab == HomeTab.REAL || tab == HomeTab.AI || tab == HomeTab.RECOMMEND
    val tabFocusRequesters = remember { HomeTab.entries.associateWith { FocusRequester() } }
    val autoFlowFocusRequester = remember { FocusRequester() }
    val mineFirstFocusRequester = remember { FocusRequester() }
    val rankFirstFocusRequester = remember { FocusRequester() }
    val filterFirstFocusRequester = remember { FocusRequester() }
    val reservationFirstFocusRequester = remember { FocusRequester() }
    val rankFocusController = remember { FocusRestoreController() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val autoTabs = remember { listOf(HomeTab.REAL, HomeTab.AI, HomeTab.RECOMMEND) }
    // 当前 ExoPlayer 里实际装着哪个自动播放标签的片源；切到非播放标签时保持不动，切回可直接续播
    var autoOwner by remember { mutableStateOf<HomeTab?>(null) }
    val homeAccountKey = signedInAccount?.id ?: "anon"
    remember(homeAccountKey) {
        // 切换账号/退出登录时立即清空首页标签缓存，避免新账号首帧串用旧账号数据
        TvHomeCache.reset(homeAccountKey)
        homeAccountKey
    }
    LaunchedEffect(signedInAccount?.id) {
        autoOwner = null
        // 与手机/平板端一致：登录成功后不合并未登录历史；仅同步当前账号自己的本机历史并清理无账号本地历史
        if (signedInAccount != null) {
            withContext(Dispatchers.IO) { runCatching { ApiClient.syncLocalHistoryToAccount() } }
        }
    }
    LaunchedEffect(tab, signedInAccount?.id) {
        if (tab == HomeTab.REAL || tab == HomeTab.AI || tab == HomeTab.RECOMMEND) autoOwner = tab
    }
    var exitHintVisible by remember { mutableStateOf(false) }
    var lastRootBackAt by remember { mutableStateOf(0L) }
    var directPlayLoading by remember { mutableStateOf(false) }
    var directPlayError by remember { mutableStateOf("") }
    var contentFocused by remember { mutableStateOf(false) }
    var canvasFocused by remember { mutableStateOf(false) }
    var focusedTab by remember { mutableStateOf<HomeTab?>(null) }
    // 非自动播放标签统一在屏幕正中央显示加载圈（与自动播放画布一致）
    var contentLoading by remember { mutableStateOf(false) }

    fun focusTab(target: HomeTab) {
        runCatching { tabFocusRequesters[target]?.requestFocus() }
    }

    fun focusCurrentTab() {
        focusTab(tab)
    }

    LaunchedEffect(Unit) {
        // 冷启动/返回主页时窗口焦点可能还没就绪；自动播放标签默认聚焦到画布
        val initialIsAuto = initialTab == HomeTab.REAL || initialTab == HomeTab.AI || initialTab == HomeTab.RECOMMEND
        if (initialIsAuto) {
            repeat(20) {
                kotlinx.coroutines.delay(150)
                if (showSearch || canvasFocused) return@LaunchedEffect
                runCatching { autoFlowFocusRequester.requestFocus() }
            }
        } else {
            repeat(20) {
                kotlinx.coroutines.delay(150)
                if (showSearch || focusedTab != null) return@LaunchedEffect
                runCatching { tabFocusRequesters[initialTab]?.requestFocus() }
            }
        }
    }

    fun playDrama(drama: Drama) {
        if (directPlayLoading) return
        directPlayLoading = true
        directPlayError = ""
        scope.launch {
            try {
                val detail = ApiClient.getSeriesDetail(drama.seriesId, drama)
                val target = detail.episodes.firstOrNull { it.index == detail.savedEpisodeIndex }
                    ?: detail.episodes.firstOrNull()
                if (target == null) {
                    directPlayError = "暂无可播放分集"
                    onPosterRestoreConsumed()
                } else {
                    onPlay(detail, target.index)
                }
            } catch (e: Exception) {
                directPlayError = e.message ?: "加载播放信息失败"
                onPosterRestoreConsumed()
            } finally {
                directPlayLoading = false
            }
        }
    }

    // 从搜索结果进入播放：保持搜索页覆盖直到详情加载完成并跳转播放页，避免闪现主页。
    fun playDramaFromSearch(drama: Drama, session: SearchSession) {
        if (directPlayLoading) return
        directPlayLoading = true
        directPlayError = ""
        scope.launch {
            try {
                val detail = ApiClient.getSeriesDetail(drama.seriesId, drama)
                val target = detail.episodes.firstOrNull { it.index == detail.savedEpisodeIndex }
                    ?: detail.episodes.firstOrNull()
                if (target == null) {
                    directPlayError = "暂无可播放分集"
                } else {
                    onSearchPlaySession(session)
                    PlayerPlayQueue.useRecommend("")
                    onPlay(detail, target.index)
                }
            } catch (e: Exception) {
                directPlayError = e.message ?: "加载播放信息失败"
            } finally {
                directPlayLoading = false
            }
        }
    }

    LaunchedEffect(directPlayError) {
        if (directPlayError.isNotBlank()) {
            kotlinx.coroutines.delay(2500)
            directPlayError = ""
        }
    }

    fun handleRootBack() {
        val now = System.currentTimeMillis()
        if (now - lastRootBackAt <= 2000L) {
            exitHintVisible = false
            // 连按返回键切到后台而不退出；Activity 进入后台时由生命周期统一暂停播放，回前台按需恢复。
            (context as? Activity)?.moveTaskToBack(true)
        } else {
            lastRootBackAt = now
            exitHintVisible = true
        }
    }

    LaunchedEffect(exitHintVisible) {
        if (exitHintVisible) {
            kotlinx.coroutines.delay(2000)
            exitHintVisible = false
        }
    }

    fun openSearch(seed: String? = null) {
        val session = SearchSession()
        if (!seed.isNullOrBlank()) {
            session.keyword = seed
            session.submitted = seed
        }
        activeSearchSession = session
        searchSeed = seed.orEmpty()
        showSearch = true
    }

    fun closeSearch() {
        if (directPlayLoading) return
        // 先把焦点同步还给原卡片，再移除搜索页，避免焦点先落到账户入口再跳回卡片
        val restored = runCatching { rankFocusController.restore?.invoke() == true }.getOrDefault(false)
        showSearch = false
        activeSearchSession = null
        searchSeed = ""
        if (restored) return
        searchReturnTick++
        // 从搜索页返回：默认切到推荐标签并聚焦推荐下的自动播放画布
        tab = HomeTab.RECOMMEND
        onTabChanged(HomeTab.RECOMMEND)
        contentLoading = false
        scope.launch {
            repeat(20) {
                if (tab != HomeTab.RECOMMEND || showSearch) return@launch
                if (canvasFocused) return@launch
                runCatching { autoFlowFocusRequester.requestFocus() }
                kotlinx.coroutines.delay(100)
            }
        }
    }

    // 首页自动播放画布不可见时（打开搜索/设置/登录/更新弹窗、切换到其他标签）暂停；
    // 恢复可见后由各自标签页从暂停位置继续播放，不重新加载。
    val queuedTab = tab
    val canvasVisible = isAutoTab && !showSearch && !showSettings && !showUpdateDialog && !showLoginDialog && !showAccountDialog
    LaunchedEffect(canvasVisible, queuedTab, isAutoTab) {
        if (!canvasVisible || !isAutoTab) {
            runCatching { exoPlayer.pause() }
        }
    }
    LaunchedEffect(tab) {
        if (!isAutoTab) canvasFocused = false
    }

    BackHandler(enabled = !showSearch) { handleRootBack() }
    BackHandler(enabled = showSearch) { closeSearch() }
    // 非自动播放标签：焦点在内容区且未触发列表回顶时，返回键回到当前对应的顶部标签
    BackHandler(enabled = !showSearch && !isAutoTab && contentFocused) { focusCurrentTab() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF11131A), AppBg, Color(0xFF0C0D12))
                )
            )
    ) {
        // 播放器视图全程常驻，避免切入自动播放标签时挂载 AndroidView 抢走焦点
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    visibility = View.VISIBLE
                }
            },
            update = { view ->
                view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )
        // 三个自动播放标签常驻组合，切换标签只暂停/继续或恢复各自进度，不销毁重建、不重新拉取
        key(signedInAccount?.id ?: "") {
            autoTabs.forEach { autoTab ->
                key(autoTab) {
                    val tabActive = tab == autoTab
                    AutoFlowTabContent(
                        tab = autoTab,
                        modifier = Modifier.fillMaxSize(),
                        focusRequester = autoFlowFocusRequester,
                        exoPlayer = exoPlayer,
                        restoreSnapshot = if (autoTab == initialTab) initialRestore else null,
                        onRestoreConsumed = {
                            if (autoTab == initialTab) {
                                initialRestore = null
                                onRestoreConsumed()
                            }
                        },
                        onCanvasFocusChanged = { focused -> if (tab == autoTab) canvasFocused = focused },
                        onOpenDetail = onOpenDetail,
                        onPlay = onCanvasPlay,
                        signedIn = signedInAccount != null,
                        accountScope = signedInAccount?.id ?: "anon",
                        onRequestTopBarFocus = { focusCurrentTab() },
                        searchOpen = showSearch,
                        paused = !canvasVisible || !tabActive,
                        active = tabActive,
                        ownsPlayer = autoOwner == autoTab
                    )
                }
            }
        }
        if (!isAutoTab) {
            // 先让顶部标签和页面背景完成切换，下一帧再挂载页面内容，避免点击后停留在原标签
            var nonAutoContentReady by remember(tab, signedInAccount?.id) { mutableStateOf(false) }
            LaunchedEffect(tab, signedInAccount?.id) {
                androidx.compose.runtime.withFrameNanos { }
                nonAutoContentReady = true
            }
            key(signedInAccount?.id ?: "") {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF11131A), AppBg, Color(0xFF0C0D12))
                        )
                    )
            ) {
                Spacer(Modifier.height(86.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp)
                        .padding(top = 4.dp)
                        .onFocusChanged { contentFocused = it.hasFocus }
                        .focusProperties { canFocus = false }
                        .focusTarget()
                ) {
                    if (nonAutoContentReady) {
                        when (tab) {
                            HomeTab.MINE -> MineTabContent(
                                onPosterPlay = { drama, info -> onPosterPlayState(info); playDrama(drama) },
                                signedIn = signedInAccount != null,
                                restoreInfo = activePosterRestore,
                                onLoadingChanged = { contentLoading = it },
                                firstFocusRequester = mineFirstFocusRequester,
                                onUpToTab = { focusTab(HomeTab.MINE) }
                            )
                            HomeTab.RANK -> RankingsTabContent(
                                onPosterPlay = { drama, info -> onPosterPlayState(info); playDrama(drama) },
                                restoreInfo = activePosterRestore,
                                onLoadingChanged = { contentLoading = it },
                                searchReturnTick = searchReturnTick,
                                focusRestoreController = rankFocusController,
                                firstFocusRequester = rankFirstFocusRequester,
                                onUpToTab = { focusTab(HomeTab.RANK) }
                            )
                            HomeTab.FILTER -> FiltersTabContent(
                                onPosterPlay = { drama, info -> onPosterPlayState(info); playDrama(drama) },
                                restoreInfo = activePosterRestore,
                                onLoadingChanged = { contentLoading = it },
                                firstFocusRequester = filterFirstFocusRequester,
                                onUpToTab = { focusTab(HomeTab.FILTER) }
                            )
                            HomeTab.RESERVATION -> ReservationHomeTabContent(
                                signedIn = signedInAccount != null,
                                onOpenDetail = onOpenDetail,
                                onLoadingChanged = { contentLoading = it },
                                firstFocusRequester = reservationFirstFocusRequester,
                                onUpToTab = { focusTab(HomeTab.RESERVATION) }
                            )
                            else -> Unit
                        }
                    }
                }
            }
            }
        }

        if (isAutoTab) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(104.dp)
                    .background(
                        Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))
                    )
            )
        }
        Box(modifier = Modifier.align(Alignment.TopCenter)) {
            TopBar(
                selected = tab,
                onSelect = { next ->
                    val nextIsAuto = next == HomeTab.REAL || next == HomeTab.AI || next == HomeTab.RECOMMEND
                    tab = next
                    onTabChanged(next)
                    // 预约标签先用缓存/页面自身状态立即渲染，不使用全屏加载遮罩阻塞切换
                    contentLoading = !nextIsAuto && next != HomeTab.RESERVATION
                },
                onSearch = { openSearch() },
                onSettings = { showSettings = true },
                account = signedInAccount,
                onAccount = {
                    if (signedInAccount != null) showAccountDialog = true else showLoginDialog = true
                },
                tabFocusRequesters = tabFocusRequesters,
                onTabFocused = { focusedTab = it },
                onDownToContent = { target ->
                    when (target) {
                        HomeTab.MINE -> runCatching { mineFirstFocusRequester.requestFocus() }
                        HomeTab.RANK -> runCatching { rankFirstFocusRequester.requestFocus() }
                        HomeTab.FILTER -> runCatching { filterFirstFocusRequester.requestFocus() }
                        HomeTab.RESERVATION -> runCatching { reservationFirstFocusRequester.requestFocus() }
                        else -> runCatching { autoFlowFocusRequester.requestFocus() }
                    }
                }
            )
        }

        if (isAutoTab) {
            AutoFlowStatusOverlay(bandwidthMeter = bandwidthMeter)
        }

        if (!isAutoTab && contentLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Accent)
            }
        }

        if (showSearch) {
            val searchSession = remember(activeSearchSession) { activeSearchSession ?: SearchSession() }
            SearchScreen(
                session = searchSession,
                initialQuery = searchSeed,
                onBack = { closeSearch() },
                onOpenDetail = { drama -> playDramaFromSearch(drama, searchSession) }
            )
        }

        if (directPlayLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = Accent)
            }
        }
        if (directPlayError.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 72.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC000000))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 26.dp, vertical = 12.dp)
            ) {
                Text(directPlayError, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (exitHintVisible) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 72.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC000000))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 26.dp, vertical = 12.dp)
            ) {
                Text("再按一次切到后台", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            onDismiss = { showSettings = false },
            onEditServer = { showSettings = false; onEditServer() },
            onCheckUpdate = { showSettings = false; showUpdateDialog = true }
        )
    }
    if (showUpdateDialog) {
        AppUpdateDialog(onDismiss = { showUpdateDialog = false })
    }
    if (showLoginDialog) {
        LoginDialog(
            onDismiss = { showLoginDialog = false },
            onSignedIn = { token, info ->
                showLoginDialog = false
                onLoginSuccess(token, info)
            }
        )
    }
    if (showAccountDialog && signedInAccount != null) {
        AccountInfoDialog(
            account = signedInAccount,
            onDismiss = { showAccountDialog = false },
            onLogout = {
                showAccountDialog = false
                onLogout()
            }
        )
    }
}

@Composable
private fun AutoFlowStatusOverlay(bandwidthMeter: BandwidthMeter?) {
    val showClock = DisplaySettings.showClock
    val showNetSpeed = DisplaySettings.showNetSpeed
    if (!showClock && !showNetSpeed) return
    var clockText by remember { mutableStateOf("") }
    val netSpeedMb = rememberNetworkSpeedMb(bandwidthMeter)
    LaunchedEffect(Unit) {
        while (true) {
            clockText = runCatching {
                java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
                    .format(java.util.Date())
            }.getOrDefault("")
            kotlinx.coroutines.delay(500)
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        if (showClock) {
            Text(
                text = clockText,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 72.dp, end = 28.dp),
                style = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 1f), 3f))
            )
        }
        if (showNetSpeed) {
            Text(
                text = String.format(java.util.Locale.US, "%.2f MB/s", netSpeedMb),
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 28.dp, bottom = 18.dp),
                style = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 1f), 3f))
            )
        }
    }
}

@Composable
private fun TopBar(
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    account: AccountInfo? = null,
    onAccount: () -> Unit,
    tabFocusRequesters: Map<HomeTab, FocusRequester>,
    onTabFocused: (HomeTab) -> Unit = {},
    onDownToContent: ((HomeTab) -> Unit)? = null
) {
    val showAccount = DisplaySettings.showAccount
    val accountFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val slots = remember(tabFocusRequesters) {
        buildList {
            add(accountFocus)
            HomeTab.entries.forEach { add(tabFocusRequesters[it] ?: FocusRequester()) }
            add(searchFocus)
            add(settingsFocus)
        }
    }
    fun cycleFrom(fromIndex: Int, direction: Int) {
        val count = slots.size
        if (count <= 0) return
        var index = fromIndex.coerceIn(0, count - 1)
        repeat(count) {
            index = (index + direction + count) % count
            val ok = runCatching { slots[index].requestFocus() }.getOrDefault(false)
            if (ok) return
        }
    }
    fun handleTopBarKey(fromIndex: Int, event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (event.key == Key.DirectionDown) {
            if (event.type == KeyEventType.KeyDown) {
                onDownToContent?.invoke(selected)
            }
            return true
        }
        if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) return false
        if (event.type == KeyEventType.KeyDown) {
            cycleFrom(fromIndex, if (event.key == Key.DirectionLeft) -1 else 1)
        }
        return true
    }
    val searchIndex = 1 + HomeTab.entries.size
    val settingsIndex = searchIndex + 1
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(86.dp)
            .padding(horizontal = 28.dp)
    ) {
        if (showAccount) {
            AccountPill(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .focusRequester(accountFocus)
                    .onPreviewKeyEvent { event -> handleTopBarKey(0, event) },
                account = account,
                onClick = onAccount
            )
        }
        NavTabs(
            selected = selected,
            onSelect = onSelect,
            modifier = Modifier.align(Alignment.Center),
            tabFocusRequesters = tabFocusRequesters,
            onTabFocused = onTabFocused,
            onDownToContent = onDownToContent,
            onCycleTab = { tab, direction ->
                cycleFrom(1 + tab.ordinal, direction)
                true
            }
        )
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TopIconButton(
                icon = { Icon(Icons.Default.Search, contentDescription = "搜索", tint = TextMain) },
                onClick = onSearch,
                modifier = Modifier
                    .focusRequester(searchFocus)
                    .onPreviewKeyEvent { event -> handleTopBarKey(searchIndex, event) }
            )
            TopIconButton(
                icon = { Icon(Icons.Default.Settings, contentDescription = "设置", tint = TextMain) },
                onClick = onSettings,
                modifier = Modifier
                    .focusRequester(settingsFocus)
                    .onPreviewKeyEvent { event -> handleTopBarKey(settingsIndex, event) }
            )
        }
    }
}

@Composable
private fun AccountPill(modifier: Modifier = Modifier, account: AccountInfo? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .height(46.dp)
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(999.dp))
            .background(CardBg)
            .border(
                if (focused) 2.5.dp else 1.dp,
                if (focused) Color.White else BorderColor,
                RoundedCornerShape(999.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (account?.avatar?.isNotBlank() == true) {
            AsyncImage(
                model = ApiClient.avatarProxyUrl(account.avatar),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                placeholder = painterResource(id = R.drawable.app_icon),
                error = painterResource(id = R.drawable.app_icon),
                fallback = painterResource(id = R.drawable.app_icon),
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.app_icon),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            account?.nickname?.ifBlank { "红果用户" } ?: "登录",
            color = TextMain,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 130.dp)
        )
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun NavTabs(
    selected: HomeTab,
    onSelect: (HomeTab) -> Unit,
    modifier: Modifier = Modifier,
    tabFocusRequesters: Map<HomeTab, FocusRequester> = emptyMap(),
    onTabFocused: (HomeTab) -> Unit = {},
    onDownToContent: ((HomeTab) -> Unit)? = null,
    onCycleTab: ((HomeTab, Int) -> Boolean)? = null
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x9914171F))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HomeTab.entries.forEach { tab ->
            val requester = tabFocusRequesters[tab]
            var tabModifier = if (requester != null) Modifier.focusRequester(requester) else Modifier
            if (onCycleTab != null) {
                tabModifier = tabModifier.onPreviewKeyEvent { event ->
                    if (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) {
                        if (event.type == KeyEventType.KeyDown) {
                            onCycleTab(tab, if (event.key == Key.DirectionLeft) -1 else 1)
                        }
                        true
                    } else {
                        false
                    }
                }
            }
            NavTabButton(
                label = tab.label,
                selected = selected == tab,
                modifier = tabModifier,
                onFocused = {
                    onTabFocused(tab)
                    if (selected != tab) onSelect(tab)
                },
                onDownToContent = onDownToContent?.let { callback -> { callback(tab) } },
                onClick = { onSelect(tab) }
            )
        }
    }
}

@Composable
private fun NavTabButton(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    onDownToContent: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .onFocusChanged { if (it.isFocused) onFocused() }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && onDownToContent != null) {
                    onDownToContent()
                    true
                } else {
                    false
                }
            }
            .graphicsLayer {
                val s = when {
                    focused -> 1.07f
                    selected -> 1.0f
                    else -> 1f
                }
                scaleX = s; scaleY = s
            }
            .height(38.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(
                when {
                    focused -> Color(0x44FFFFFF)
                    selected -> Color(0x33FFFFFF)
                    else -> Color.Transparent
                }
            )
            .border(
                width = when {
                    focused -> 2.5.dp
                    selected -> 1.5.dp
                    else -> 0.dp
                },
                color = when {
                    focused -> Color.White
                    selected -> Color(0xCCFFFFFF)
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(999.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 19.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected || focused) Color.White else TextSub,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun TopIconButton(icon: @Composable () -> Unit, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .size(46.dp)
            .graphicsLayer {
                val s = if (focused) 1.08f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(13.dp))
            .background(if (focused) CardBgHover else CardBg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(13.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        icon()
    }
}

@Composable
private fun CatalogTabContent(
    key: String,
    category: String,
    onOpenDetail: (Drama) -> Unit
) {
    PagedPosterGrid(
        key = key,
        loadPage = { page -> ApiClient.getCatalog(category, page) },
        onOpenDetail = onOpenDetail,
        emptyText = "暂无短剧内容"
    )
}

private fun parseCssColor(value: String?): Color? {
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

@Composable
internal fun PagedPosterGrid(
    key: Any,
    loadPage: suspend (Int) -> CatalogPage,
    cacheKey: String? = null,
    onOpenDetail: (Drama) -> Unit,
    emptyText: String = "暂无内容",
    onReturnedToTop: (() -> Unit)? = null,
    columns: GridCells = GridCells.Fixed(6),
    columnsCount: Int = 6,
    firstItemFocusRequester: FocusRequester? = null,
    onFirstItemReady: (() -> Unit)? = null,
    onFirstColumnLeft: (() -> Unit)? = null,
    onFirstItemFocusChanged: ((Boolean) -> Unit)? = null,
    trapGridFocus: Boolean = false,
    focusFirstTick: Int = 0,
    onUpFromTop: (() -> Unit)? = null,
    restore: GridStateSnapshot? = null,
    onBeforeOpen: ((GridStateSnapshot) -> Unit)? = null,
    showLoadingIndicator: Boolean = true,
    onLoadingChanged: ((Boolean) -> Unit)? = null
) {
    val cached = cacheKey?.let { TvHomeCache.posterGrids[it] }
    val restored = restore != null && restore.items.isNotEmpty()
    var items by remember(key) { mutableStateOf(restore?.items ?: cached?.items ?: emptyList()) }
    var page by remember(key) { mutableStateOf(restore?.page ?: cached?.page ?: 0) }
    var hasMore by remember(key) {
        mutableStateOf(
            when {
                restored -> restore?.hasMore ?: false
                cached != null -> cached.hasMore
                else -> true
            }
        )
    }
    var loading by remember(key) { mutableStateOf(!restored && cached == null) }
    var loadingMore by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val gridState = remember(key) {
        LazyGridState(
            restore?.firstVisibleIndex ?: cached?.scrollIndex ?: 0,
            restore?.firstVisibleOffset ?: cached?.scrollOffset ?: 0
        )
    }
    val itemFocusRequesters = remember(key) { mutableMapOf<String, FocusRequester>() }
    var currentFocusedSeriesId by remember(key) { mutableStateOf("") }

    fun persistPosterCache() {
        val ck = cacheKey ?: return
        TvHomeCache.posterGrids[ck] = CachedPosterGridState(
            items = items,
            page = page,
            hasMore = hasMore,
            scrollIndex = gridState.firstVisibleItemIndex,
            scrollOffset = gridState.firstVisibleItemScrollOffset,
            updatedAt = System.currentTimeMillis()
        )
    }

    DisposableEffect(key, cacheKey) {
        onDispose { persistPosterCache() }
    }

    GridBackToTopOnBack(gridState, onReturnedToTop)

    LaunchedEffect(loading) {
        onLoadingChanged?.invoke(loading)
    }

    LaunchedEffect(items.isNotEmpty()) {
        if (items.isNotEmpty()) {
            kotlinx.coroutines.delay(70)
            onFirstItemReady?.invoke()
        }
    }

    // 从播放页返回搜索页时，把焦点恢复到进入播放前点击的那张海报
    LaunchedEffect(key, restore?.focusedSeriesId, items.isNotEmpty()) {
        val targetId = restore?.focusedSeriesId.orEmpty()
        if (!restored || targetId.isBlank() || items.isEmpty()) return@LaunchedEffect
        val targetIndex = items.indexOfFirst { it.seriesId == targetId }
        if (targetIndex < 0) return@LaunchedEffect
        repeat(15) {
            if (currentFocusedSeriesId == targetId) return@LaunchedEffect
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                runCatching { gridState.scrollToItem(targetIndex) }
                kotlinx.coroutines.delay(60)
            }
            val requester = if (targetIndex == 0 && firstItemFocusRequester != null) {
                firstItemFocusRequester
            } else {
                itemFocusRequesters.getOrPut(targetId) { FocusRequester() }
            }
            runCatching { requester.requestFocus() }
            kotlinx.coroutines.delay(90)
        }
    }

    LaunchedEffect(key, focusFirstTick, items.isNotEmpty()) {
        if (focusFirstTick <= 0 || items.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(40)
        val firstId = items.first().seriesId
        repeat(15) {
            runCatching { gridState.scrollToItem(0) }
            kotlinx.coroutines.delay(30)
            val requester = firstItemFocusRequester
                ?: itemFocusRequesters.getOrPut(firstId) { FocusRequester() }
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            kotlinx.coroutines.delay(50)
        }
    }

    LaunchedEffect(key) {
        if (restored) {
            loading = false
            persistPosterCache()
            return@LaunchedEffect
        }
        if (cached != null) {
            loading = false
            error = null
            if (TvHomeCache.isFresh(cached.updatedAt)) return@LaunchedEffect
            // 有缓存时先展示旧内容，后台静默刷新；失败保留缓存不打断用户
            try {
                var p = 1
                var more = true
                val collected = mutableListOf<Drama>()
                var attempts = 0
                while (more && collected.size < 18 && attempts < 6) {
                    attempts += 1
                    val result = loadPage(p)
                    collected.addAll(result.results)
                    more = result.hasMore && result.results.isNotEmpty()
                    p += 1
                    if (result.results.isEmpty()) break
                }
                val merged = collected.distinctBy { it.seriesId }
                if (merged.isNotEmpty()) {
                    items = merged
                    page = (p - 1).coerceAtLeast(1)
                    hasMore = more
                }
                error = null
                persistPosterCache()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            var p = 1
            var more = true
            val collected = mutableListOf<Drama>()
            var attempts = 0
            while (more && collected.size < 18 && attempts < 6) {
                attempts += 1
                val result = loadPage(p)
                collected.addAll(result.results)
                more = result.hasMore && result.results.isNotEmpty()
                p += 1
                if (result.results.isEmpty()) break
            }
            items = collected.distinctBy { it.seriesId }
            page = (p - 1).coerceAtLeast(1)
            hasMore = more
            persistPosterCache()
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
            items = emptyList()
            hasMore = false
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        if (loadingMore || loading || !hasMore) return
        loadingMore = true
        scope.launch {
            try {
                val next = page + 1
                val result = loadPage(next)
                val merged = (items + result.results).distinctBy { it.seriesId }
                items = merged
                page = next
                hasMore = result.hasMore && result.results.isNotEmpty()
                persistPosterCache()
            } catch (e: Exception) {
                error = e.message ?: "加载更多失败"
            } finally {
                loadingMore = false
            }
        }
    }

    when {
        loading -> if (showLoadingIndicator) {
            CenterState { CircularProgressIndicator(color = Accent) }
        } else {
            Box(Modifier.fillMaxSize())
        }
        error != null -> CenterState {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("加载失败", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(error ?: "", color = TextSub, fontSize = 15.sp, textAlign = TextAlign.Center)
            }
        }
        items.isEmpty() -> CenterState {
            Text(emptyText, color = TextSub, fontSize = 20.sp)
        }
        else -> LazyVerticalGrid(
            state = gridState,
            columns = columns,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            itemsIndexed(items, key = { _, drama -> drama.seriesId }) { index, drama ->
                var cardModifier: Modifier = Modifier
                val cardRequester = if (index == 0 && firstItemFocusRequester != null) {
                    firstItemFocusRequester
                } else {
                    itemFocusRequesters.getOrPut(drama.seriesId) { FocusRequester() }
                }
                cardModifier = cardModifier.focusRequester(cardRequester)
                cardModifier = cardModifier.onFocusChanged {
                    if (it.isFocused) currentFocusedSeriesId = drama.seriesId
                }
                if (index == 0 && onFirstItemFocusChanged != null) {
                    cardModifier = cardModifier.onFocusChanged { onFirstItemFocusChanged(it.isFocused) }
                }
                if (onUpFromTop != null && columnsCount > 0) {
                    cardModifier = cardModifier.onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionUp && index < columnsCount
                        ) {
                            onUpFromTop()
                            true
                        } else {
                            false
                        }
                    }
                }
                if (trapGridFocus && columnsCount > 0) {
                    cardModifier = cardModifier.onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionLeft -> {
                                if (index % columnsCount == 0) {
                                    onFirstColumnLeft?.invoke()
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.DirectionRight -> {
                                (index % columnsCount == columnsCount - 1 || index == items.lastIndex)
                            }
                            Key.DirectionUp -> index < columnsCount
                            Key.DirectionDown -> index + columnsCount >= items.size
                            else -> false
                        }
                    }
                } else if (columnsCount > 0 && index % columnsCount == 0 && onFirstColumnLeft != null) {
                    cardModifier = cardModifier.onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionLeft) {
                            onFirstColumnLeft()
                            true
                        } else {
                            false
                        }
                    }
                }
                PosterCard(
                    drama = drama,
                    modifier = cardModifier,
                    onClick = {
                        onBeforeOpen?.invoke(
                            GridStateSnapshot(
                                items = items,
                                page = page,
                                hasMore = hasMore,
                                focusedSeriesId = drama.seriesId,
                                firstVisibleIndex = gridState.firstVisibleItemIndex,
                                firstVisibleOffset = gridState.firstVisibleItemScrollOffset
                            )
                        )
                        PlayerPlayQueue.set({ items }, drama.seriesId)
                        onOpenDetail(drama)
                    }
                )
                if (index == items.lastIndex && hasMore && !loadingMore) {
                    LaunchedEffect(items.size) { loadMore() }
                }
            }
        }
    }
}

@Composable
private fun StaticPosterGrid(
    dramas: List<Drama>,
    loading: Boolean,
    error: String?,
    emptyText: String,
    onOpenDetail: (Drama) -> Unit,
    onReturnedToTop: (() -> Unit)? = null,
    showLoadingIndicator: Boolean = true,
    restoreSeriesId: String? = null,
    onBeforeOpen: ((String, Int, Int) -> Unit)? = null,
    selectionMode: Boolean = false,
    selectedIds: Set<String> = emptySet(),
    firstFocusRequester: FocusRequester? = null,
    onUpToTab: (() -> Unit)? = null,
    onUpFromTop: (() -> Unit)? = null,
    focusFirstTick: Int = 0,
    focusSeriesId: String? = null,
    focusRequestTick: Int = 0
) {
    val scope = rememberCoroutineScope()
    val cols = 6
    val gap = 18.dp
    val titleAreaHeight = 56.dp
    val slotFocus = remember { List(60) { FocusRequester() } }
    var windowStartRow by remember { mutableStateOf(0) }
    var visibleRows by remember { mutableStateOf(2) }
    var focusedPos by remember { mutableStateOf(-1) }
    var pendingFirstFocus by remember { mutableStateOf(false) }

    fun focusPosterAt(targetPos: Int) {
        if (dramas.isEmpty()) return
        val pos = targetPos.coerceIn(0, dramas.lastIndex)
        val targetRow = pos / cols
        val rows = visibleRows.coerceAtLeast(1)
        val currentFirstRow = windowStartRow
        var firstRow = currentFirstRow
        val relativeRow = targetRow - currentFirstRow
        if (relativeRow < 0) {
            firstRow = targetRow
        } else if (relativeRow >= rows) {
            firstRow = targetRow - (rows - 1)
        }
        val totalRows = (dramas.size + cols - 1) / cols
        firstRow = firstRow.coerceIn(0, (totalRows - 1).coerceAtLeast(0))
        if (firstRow != windowStartRow) windowStartRow = firstRow
        focusedPos = pos
        val slot = ((targetRow - firstRow) * cols + (pos % cols)).coerceIn(0, slotFocus.lastIndex)
        if (runCatching { slotFocus[slot].requestFocus() }.isSuccess) return
        scope.launch {
            kotlinx.coroutines.delay(30)
            repeat(12) {
                if (runCatching { slotFocus[slot].requestFocus() }.isSuccess) return@launch
                kotlinx.coroutines.delay(40)
            }
        }
    }

    // 上下切换：焦点格子位置保持不动，直接替换窗口行内容（与选集按钮一致，不做滚动动画）
    fun shiftWindowByRow(direction: Int, currentPos: Int) {
        if (dramas.isEmpty() || currentPos !in dramas.indices) return
        val rows = visibleRows.coerceAtLeast(1)
        val focusRow = (currentPos / cols - windowStartRow).coerceIn(0, rows - 1)
        val col = currentPos % cols
        val totalRows = (dramas.size + cols - 1) / cols
        val targetRow = currentPos / cols + direction
        if (targetRow !in 0 until totalRows) return
        val maxStart = (totalRows - 1 - focusRow).coerceAtLeast(0)
        val newStart = (windowStartRow + direction).coerceIn(0, maxStart)
        if (newStart == windowStartRow) return
        val rowStart = (newStart + focusRow) * cols
        if (rowStart > dramas.lastIndex) return
        val rowEnd = minOf(rowStart + cols, dramas.size) - 1
        val newPos = (rowStart + col).coerceAtMost(rowEnd)
        windowStartRow = newStart
        focusedPos = newPos
        val slot = focusRow * cols + (newPos % cols)
        if (runCatching { slotFocus[slot].requestFocus() }.isFailure) {
            scope.launch {
                kotlinx.coroutines.delay(20)
                runCatching { slotFocus[slot].requestFocus() }
            }
        }
    }

    LaunchedEffect(dramas.size) {
        if (dramas.isEmpty()) {
            windowStartRow = 0
            focusedPos = -1
            return@LaunchedEffect
        }
        val totalRows = (dramas.size + cols - 1) / cols
        val maxStart = (totalRows - 1).coerceAtLeast(0)
        if (windowStartRow > maxStart) windowStartRow = maxStart
        if (focusedPos > dramas.lastIndex) focusedPos = dramas.lastIndex
    }

    LaunchedEffect(focusFirstTick) {
        if (focusFirstTick > 0) pendingFirstFocus = true
    }

    LaunchedEffect(focusFirstTick, dramas.size, loading) {
        if (!pendingFirstFocus || loading || dramas.isEmpty()) return@LaunchedEffect
        pendingFirstFocus = false
        windowStartRow = 0
        kotlinx.coroutines.delay(40)
        focusPosterAt(0)
    }

    LaunchedEffect(dramas.size, restoreSeriesId) {
        val target = restoreSeriesId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (dramas.isEmpty()) return@LaunchedEffect
        val idx = dramas.indexOfFirst { it.seriesId == target }
        if (idx < 0) return@LaunchedEffect
        kotlinx.coroutines.delay(80)
        focusPosterAt(idx)
    }

    // 取消预约后恢复焦点：等弹窗完全关闭再聚焦到指定海报（上一部剧），并让它显示在第一排
    LaunchedEffect(focusRequestTick) {
        if (focusRequestTick <= 0) return@LaunchedEffect
        val target = focusSeriesId?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        kotlinx.coroutines.delay(160)
        val idx = dramas.indexOfFirst { it.seriesId == target }
        if (idx >= 0) {
            val targetRow = idx / cols
            val totalRows = (dramas.size + cols - 1) / cols
            windowStartRow = targetRow.coerceIn(0, (totalRows - 1).coerceAtLeast(0))
            focusedPos = idx
            kotlinx.coroutines.delay(40)
            focusPosterAt(idx)
        }
    }

    BackHandler(enabled = windowStartRow > 0) {
        windowStartRow = 0
        focusedPos = 0
        onReturnedToTop?.invoke()
    }

    when {
        loading -> if (showLoadingIndicator) {
            CenterState { CircularProgressIndicator(color = Accent) }
        } else {
            Box(Modifier.fillMaxSize())
        }
        error != null -> CenterState { Text(error, color = Color(0xFFFF98A9), fontSize = 18.sp) }
        dramas.isEmpty() -> CenterState { Text(emptyText, color = TextSub, fontSize = 20.sp) }
        else -> BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 14.dp, bottom = 0.dp)
        ) {
            val cellWidth = ((maxWidth - gap * (cols - 1)) / cols).coerceAtLeast(1.dp)
            val cellHeight = cellWidth * 4f / 3f + titleAreaHeight
            val totalRows = (dramas.size + cols - 1) / cols
            val rows = 2.coerceAtMost(totalRows.coerceAtLeast(1))
            LaunchedEffect(rows, totalRows) {
                if (visibleRows != rows) visibleRows = rows
                val maxStart = (totalRows - 1).coerceAtLeast(0)
                if (windowStartRow > maxStart) windowStartRow = maxStart
                if (focusedPos > dramas.lastIndex) focusedPos = dramas.lastIndex
            }
            val startPos = windowStartRow * cols
            val renderRows = minOf(
                rows,
                ((dramas.size - startPos + cols - 1) / cols).coerceAtLeast(1)
            )
            // 不裁剪容器：顶部预留足够空间，确保焦点放大和选中边框不被遮挡
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                for (slotRow in 0 until renderRows) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(cellHeight),
                        horizontalArrangement = Arrangement.spacedBy(gap)
                    ) {
                        for (col in 0 until cols) {
                            val slot = slotRow * cols + col
                            val pos = startPos + slot
                            val drama = dramas.getOrNull(pos)
                            if (drama == null) {
                                Spacer(Modifier.weight(1f).fillMaxHeight())
                            } else {
                                var cardModifier: Modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .focusRequester(slotFocus[slot])
                                if (slot == 0 && firstFocusRequester != null) {
                                    cardModifier = cardModifier.focusRequester(firstFocusRequester)
                                }
                                cardModifier = cardModifier
                                    .onFocusChanged { if (it.isFocused) focusedPos = pos }
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (event.key) {
                                            Key.DirectionLeft -> {
                                                if (pos > 0) focusPosterAt(pos - 1)
                                                true
                                            }
                                            Key.DirectionRight -> {
                                                if (pos < dramas.lastIndex) focusPosterAt(pos + 1)
                                                true
                                            }
                                            Key.DirectionUp -> {
                                                val upHandler = onUpFromTop ?: onUpToTab
                                                val targetRow = pos / cols - 1
                                                if (targetRow < 0) {
                                                    if (upHandler != null) {
                                                        upHandler()
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                } else {
                                                    val focusRow = (pos / cols - windowStartRow).coerceIn(0, visibleRows.coerceAtLeast(1) - 1)
                                                    if (targetRow - focusRow < 0 && windowStartRow == 0) {
                                                        if (upHandler != null) {
                                                            upHandler()
                                                            true
                                                        } else {
                                                            focusedPos = pos
                                                            true
                                                        }
                                                    } else {
                                                        focusedPos = pos
                                                        shiftWindowByRow(-1, pos)
                                                        true
                                                    }
                                                }
                                            }
                                            Key.DirectionDown -> {
                                                val totalRowsNow = (dramas.size + cols - 1) / cols
                                                if (pos / cols + 1 < totalRowsNow) {
                                                    focusedPos = pos
                                                    shiftWindowByRow(1, pos)
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                                PosterCard(
                                    drama = drama,
                                    modifier = cardModifier,
                                    selected = selectionMode && drama.seriesId in selectedIds,
                                    onClick = {
                                        onBeforeOpen?.invoke(drama.seriesId, windowStartRow * cols, 0)
                                        PlayerPlayQueue.useRecommend("")
                                        onOpenDetail(drama)
                                    }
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
fun CenterState(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        content()
    }
}

@Composable
private fun GridBackToTopOnBack(gridState: LazyGridState, onReturnedToTop: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    val canScrollToTop by remember(gridState) {
        derivedStateOf {
            gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0
        }
    }
    BackHandler(enabled = canScrollToTop) {
        scope.launch {
            // 瞬间回到顶部并切换焦点，不做平滑滚动动画
            gridState.scrollToItem(0)
            onReturnedToTop?.invoke()
        }
    }
}

@Composable
fun PosterCard(
    drama: Drama,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = androidx.compose.animation.core.tween(durationMillis = 120),
        label = "posterFocusScale"
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = focusScale; scaleY = focusScale
            }
            .clip(CardShape)
            .background(if (focused) CardBgHover else CardBg)
            .border(
                width = if (focused || selected) 3.dp else 1.dp,
                color = if (focused || selected) Color.White else BorderColor,
                shape = CardShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .background(Color(0xFF12141A))
        ) {
            AsyncImage(
                model = drama.cover,
                contentDescription = drama.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            drama.badge?.takeIf { it.isNotBlank() }?.let { badge ->
                BadgePill(
                    text = badge,
                    color = parseCssColor(drama.badgeColor),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                )
            }
            if (drama.episodeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text("全 ${drama.episodeCount} 集", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (drama.watchedIndex > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Accent)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text("已看至第 ${drama.watchedIndex} 集", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (drama.publishAt > 0L) {
                val publishLabel = "预计 ${formatExpectedOnlineDate(drama.publishAt)}上线"
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                ) {
                    Text(
                        publishLabel,
                        color = Color(0xFFFFE14D),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Accent)
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text("✓ 已选", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 8.dp else 11.dp,
                    vertical = if (compact) 4.dp else 9.dp
                )
        ) {
            Text(
                text = drama.title,
                color = TextMain,
                fontSize = if (compact) 12.sp else 15.sp,
                lineHeight = if (compact) 15.sp else 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (compact) 1 else 2,
                minLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun BadgePill(text: String, color: Color?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color ?: Color(0xFFFF6868))
            .border(1.dp, Color(0xCCFFFFFF), RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
    }
}


/** runCatching 会连协程取消一起吞掉，切标签/切换子标签取消加载时不能被当成接口错误展示。 */
private fun <T> Result<T>.rethrowCancellation(): Result<T> {
    exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
    return this
}

@Composable
private fun MineTabContent(
    onPosterPlay: (Drama, PosterReturnInfo) -> Unit,
    signedIn: Boolean,
    restoreInfo: PosterReturnInfo? = null,
    onLoadingChanged: (Boolean) -> Unit = {},
    firstFocusRequester: FocusRequester,
    onUpToTab: () -> Unit
) {
    var sub by remember {
        mutableStateOf(
            restoreInfo?.mineSub?.let { name -> MineSubTab.entries.firstOrNull { it.name == name } }
                ?: MineSubTab.entries.firstOrNull { it.name == TvHomeCache.mineSub }
                ?: MineSubTab.HISTORY
        )
    }
    var history by remember { mutableStateOf<List<Drama>>(TvHomeCache.mineHistory ?: emptyList()) }
    var loadingHistory by remember { mutableStateOf(TvHomeCache.mineHistory == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var favorites by remember { mutableStateOf<List<Drama>>(TvHomeCache.mineFavorites ?: emptyList()) }
    var loadingFavorites by remember { mutableStateOf(false) }
    var favoriteError by remember { mutableStateOf<String?>(null) }
    var reservations by remember {
        mutableStateOf<List<Drama>>(
            when (restoreInfo?.reservationOnline ?: true) {
                true -> TvHomeCache.mineReservationsOnline ?: emptyList()
                false -> TvHomeCache.mineReservationsOffline ?: emptyList()
            }
        )
    }
    var loadingReservations by remember { mutableStateOf(false) }
    var reservationRefreshing by remember { mutableStateOf(false) }
    var reservationError by remember { mutableStateOf<String?>(null) }
    var reservationOnline by remember { mutableStateOf(restoreInfo?.reservationOnline ?: true) }
    var historyReloadTick by remember { mutableStateOf(0) }
    var historyManageMode by remember { mutableStateOf(false) }
    var selectedHistoryIds by remember { mutableStateOf(setOf<String>()) }
    var historyDeleting by remember { mutableStateOf(false) }
    var historyActionError by remember { mutableStateOf<String?>(null) }
    val historyManageFocus = remember { FocusRequester() }
    val historySelectAllFocus = remember { FocusRequester() }
    val historyDeleteFocus = remember { FocusRequester() }
    val reservationRefreshFocus = remember { FocusRequester() }
    val mineScope = rememberCoroutineScope()
    val reservationOnlineFocus = remember { FocusRequester() }
    val reservationOfflineFocus = remember { FocusRequester() }
    val clickHolder = remember { arrayOfNulls<PosterReturnInfo>(1) }
    var reservationActionDrama by remember { mutableStateOf<Drama?>(null) }
    var reservationActionOnline by remember { mutableStateOf(true) }
    var reservationActionBusy by remember { mutableStateOf(false) }
    var reservationActionError by remember { mutableStateOf<String?>(null) }
    var mineFocusSeriesId by remember { mutableStateOf<String?>(null) }
    var mineFocusTick by remember { mutableStateOf(0) }
    fun cancelMineReservation(drama: Drama, online: Boolean) {
        if (reservationActionBusy) return
        reservationActionBusy = true
        reservationActionError = null
        val id = drama.seriesId
        val beforeList = reservations
        val beforeIndex = beforeList.indexOfFirst { it.seriesId == id }
        val prevSeriesId = if (beforeIndex > 0) beforeList[beforeIndex - 1].seriesId else null
        mineScope.launch {
            val result = if (online) {
                val itemId = drama.reservationItemId.trim().ifBlank {
                    runCatching { ApiClient.getReservations(true) }
                        .rethrowCancellation()
                        .getOrNull()
                        ?.firstOrNull { it.seriesId == id }
                        ?.reservationItemId
                        .orEmpty()
                }.trim()
                if (itemId.isBlank()) {
                    Result.failure<Boolean>(IllegalStateException("未找到预约记录，请刷新后重试"))
                } else {
                    runCatching { ApiClient.cancelReservationItem(itemId, true) }.rethrowCancellation()
                }
            } else if (id.startsWith("reservation:")) {
                val itemId = id.removePrefix("reservation:").trim()
                if (itemId.matches(Regex("[0-9]{1,30}"))) {
                    runCatching { ApiClient.cancelReservationItem(itemId, false) }.rethrowCancellation()
                } else {
                    Result.failure<Boolean>(IllegalStateException("预约编号无效"))
                }
            } else {
                runCatching { ApiClient.toggleReservation(id, false) }.rethrowCancellation()
            }
            reservationActionBusy = false
            result.onSuccess {
                val filtered = reservations.filterNot { it.seriesId == id }
                reservations = filtered
                if (online) {
                    TvHomeCache.mineReservationsOnline = filtered
                    ReservationCenter.removeOnlineLocal(id)
                } else {
                    TvHomeCache.mineReservationsOffline = filtered
                }
                reservationActionDrama = null
                if (prevSeriesId != null) {
                    mineFocusSeriesId = prevSeriesId
                    mineFocusTick += 1
                } else {
                    // 取消的是列表第一部：焦点回到当前「已上线 / 未上线」分类标签
                    mineScope.launch {
                        kotlinx.coroutines.delay(160)
                        runCatching {
                            if (online) reservationOnlineFocus.requestFocus()
                            else reservationOfflineFocus.requestFocus()
                        }
                    }
                }
            }.onFailure { err ->
                reservationActionError = err.message ?: "取消预约失败，请稍后重试"
            }
        }
    }
    val historyRestore = restoreInfo?.takeIf { it.mineSub == "HISTORY" }
    val favoriteRestore = restoreInfo?.takeIf { it.mineSub == "FAVORITE" }
    val reservationRestore = restoreInfo?.takeIf {
        it.mineSub == "RESERVATION" && it.reservationOnline == reservationOnline
    }
    fun makeMineReturnInfo(seriesId: String, scrollIndex: Int, scrollOffset: Int) = PosterReturnInfo(
        mineSub = sub.name,
        reservationOnline = reservationOnline,
        seriesId = seriesId,
        scrollIndex = scrollIndex,
        scrollOffset = scrollOffset
    )
    fun handleMineOpen(drama: Drama) {
        val info = clickHolder[0] ?: makeMineReturnInfo(drama.seriesId, 0, 0)
        clickHolder[0] = null
        onPosterPlay(drama, info)
    }
    fun refreshMineReservations() {
        if (reservationRefreshing || !signedIn) return
        reservationRefreshing = true
        val onlineWanted = reservationOnline
        mineScope.launch {
            runCatching { ApiClient.getReservations(onlineWanted) }
                .rethrowCancellation()
                .onSuccess { list ->
                    if (onlineWanted) TvHomeCache.mineReservationsOnline = list
                    else TvHomeCache.mineReservationsOffline = list
                    if (reservationOnline == onlineWanted) {
                        reservations = list
                        reservationError = null
                    }
                }
                .onFailure { err ->
                    if (reservationOnline == onlineWanted && reservations.isEmpty()) {
                        reservationError = err.message
                    }
                }
            reservationRefreshing = false
        }
    }
    val subTabFocusRequesters = remember { MineSubTab.entries.associateWith { FocusRequester() } }
    var historyPosterFocusTick by remember { mutableStateOf(0) }
    var favoritePosterFocusTick by remember { mutableStateOf(0) }
    var reservationPosterFocusTick by remember { mutableStateOf(0) }
    val lastMineControlKey = remember { arrayOf("") }

    fun focusFirstPosterForSub(target: MineSubTab) {
        when (target) {
            MineSubTab.HISTORY -> historyPosterFocusTick++
            MineSubTab.FAVORITE -> favoritePosterFocusTick++
            MineSubTab.RESERVATION -> reservationPosterFocusTick++
        }
    }

    fun focusLastMineControl() {
        val key = lastMineControlKey[0]
        val requester = when (key) {
            "historyManage" -> historyManageFocus
            "historySelectAll" -> historySelectAllFocus
            "historyDelete" -> historyDeleteFocus
            "resOnline" -> reservationOnlineFocus
            "resOffline" -> reservationOfflineFocus
            "resRefresh" -> reservationRefreshFocus
            "sub:HISTORY" -> subTabFocusRequesters.getValue(MineSubTab.HISTORY)
            "sub:RESERVATION" -> subTabFocusRequesters.getValue(MineSubTab.RESERVATION)
            "sub:FAVORITE" -> subTabFocusRequesters.getValue(MineSubTab.FAVORITE)
            else -> subTabFocusRequesters.getValue(sub)
        }
        if (runCatching { requester.requestFocus() }.isFailure) {
            runCatching { subTabFocusRequesters.getValue(sub).requestFocus() }
        }
    }

    LaunchedEffect(signedIn, historyReloadTick) {
        val cachedHistory = TvHomeCache.mineHistory
        if (cachedHistory != null) {
            history = cachedHistory
            loadingHistory = false
        } else {
            loadingHistory = true
        }
        error = null
        val localResult = runCatching { ApiClient.getHistory() }.rethrowCancellation()
        val localHistory = localResult.getOrNull().orEmpty()
        if (signedIn) {
            // 已登录：先读取云端历史（同时核对本机旧记录），再和本机记录合并（同剧取更新时间较新的）
            runCatching { ApiClient.syncLocalHistoryToAccount() }.rethrowCancellation()
            val cloudResult = runCatching { ApiClient.getAccountHistory() }.rethrowCancellation()
            val cloudHistory = cloudResult.getOrNull()
            if (cloudHistory != null) {
                // 云端历史为准：已在本机但云端已删除的旧记录不再显示（保留最近 60 秒刚写入的本地记录）
                val refreshedLocal = runCatching { ApiClient.getHistory() }.rethrowCancellation().getOrNull().orEmpty()
                val cloudIds = cloudHistory.map { it.seriesId }.toSet()
                val cutoff = System.currentTimeMillis() - 60_000L
                val merged = LinkedHashMap<String, Drama>()
                for (item in cloudHistory) {
                    if (item.seriesId.isBlank()) continue
                    val prev = merged[item.seriesId]
                    if (prev == null || item.updatedAt > prev.updatedAt) merged[item.seriesId] = item
                }
                for (item in refreshedLocal) {
                    if (item.seriesId.isBlank()) continue
                    if (item.seriesId !in cloudIds && item.updatedAt < cutoff) continue
                    val prev = merged[item.seriesId]
                    if (prev == null || item.updatedAt > prev.updatedAt) merged[item.seriesId] = item
                }
                history = merged.values.sortedByDescending { it.updatedAt }
            } else if (localResult.isSuccess) {
                history = localHistory
            } else if (cachedHistory == null) {
                error = cloudResult.exceptionOrNull()?.message ?: localResult.exceptionOrNull()?.message
                history = emptyList()
            }
        } else {
            localResult
                .onSuccess { history = it }
                .onFailure {
                    if (cachedHistory == null) {
                        error = it.message
                        history = emptyList()
                    }
                }
        }
        TvHomeCache.mineHistory = history
        loadingHistory = false
    }

    LaunchedEffect(sub) {
        TvHomeCache.mineSub = sub.name
        if (sub != MineSubTab.HISTORY) {
            historyManageMode = false
            selectedHistoryIds = emptySet()
            historyActionError = null
        }
    }

    LaunchedEffect(sub, signedIn, reservationOnline) {
        if (!signedIn) {
            favorites = emptyList()
            reservations = emptyList()
            loadingFavorites = false
            loadingReservations = false
            return@LaunchedEffect
        }
        when (sub) {
            MineSubTab.FAVORITE -> {
                val cachedFavorites = TvHomeCache.mineFavorites
                if (cachedFavorites != null) {
                    favorites = cachedFavorites
                    loadingFavorites = false
                    favoriteError = null
                } else {
                    loadingFavorites = true
                    favoriteError = null
                }
                runCatching { ApiClient.getAccountFavorites() }
                    .rethrowCancellation()
                    .onSuccess {
                        favorites = it
                        TvHomeCache.mineFavorites = it
                        favoriteError = null
                    }
                    .onFailure {
                        if (cachedFavorites == null) {
                            favoriteError = it.message
                            favorites = emptyList()
                        }
                    }
                loadingFavorites = false
            }
            MineSubTab.RESERVATION -> {
                val cachedReservations =
                    if (reservationOnline) TvHomeCache.mineReservationsOnline else TvHomeCache.mineReservationsOffline
                if (cachedReservations != null) {
                    reservations = cachedReservations
                    loadingReservations = false
                    reservationError = null
                } else {
                    loadingReservations = true
                    reservationError = null
                    reservations = emptyList()
                    runCatching { ApiClient.getReservations(reservationOnline) }
                        .rethrowCancellation()
                        .onSuccess {
                            reservations = it
                            if (reservationOnline) TvHomeCache.mineReservationsOnline = it
                            else TvHomeCache.mineReservationsOffline = it
                            reservationError = null
                        }
                        .onFailure {
                            reservationError = it.message
                            reservations = emptyList()
                        }
                    loadingReservations = false
                }
            }
            else -> Unit
        }
    }

    val anyLoading = loadingHistory ||
        (sub == MineSubTab.FAVORITE && loadingFavorites) ||
        (sub == MineSubTab.RESERVATION && loadingReservations)
    LaunchedEffect(anyLoading) {
        onLoadingChanged(anyLoading)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val tabs = MineSubTab.entries
            tabs.forEachIndexed { index, item ->
                fun focusTab(target: MineSubTab) {
                    runCatching { subTabFocusRequesters[target]?.requestFocus() }
                }
                val prevTab = tabs[(index - 1 + tabs.size) % tabs.size]
                val nextTab = tabs[(index + 1) % tabs.size]
                SubChip(
                    label = item.label,
                    selected = sub == item,
                    modifier = if (item == MineSubTab.HISTORY) {
                        Modifier
                            .focusRequester(firstFocusRequester)
                            .focusRequester(subTabFocusRequesters.getValue(item))
                    } else {
                        Modifier.focusRequester(subTabFocusRequesters.getValue(item))
                    },
                    onUp = onUpToTab,
                    onDown = {
                        when (item) {
                            MineSubTab.HISTORY -> {
                                if (history.isNotEmpty()) {
                                    lastMineControlKey[0] = "historyManage"
                                    runCatching { historyManageFocus.requestFocus() }
                                } else {
                                    lastMineControlKey[0] = "sub:HISTORY"
                                    focusFirstPosterForSub(MineSubTab.HISTORY)
                                }
                            }
                            MineSubTab.RESERVATION -> {
                                // 预约页默认先聚焦到「已上线」
                                reservationOnline = true
                                lastMineControlKey[0] = "resOnline"
                                mineScope.launch {
                                    kotlinx.coroutines.delay(30)
                                    runCatching { reservationOnlineFocus.requestFocus() }
                                }
                            }
                            MineSubTab.FAVORITE -> {
                                lastMineControlKey[0] = "sub:FAVORITE"
                                focusFirstPosterForSub(MineSubTab.FAVORITE)
                            }
                        }
                    },
                    onFocused = {
                        if (sub != item) sub = item
                        lastMineControlKey[0] = "sub:${item.name}"
                    },
                    onLeftEdge = { focusTab(prevTab) },
                    onRightEdge = { focusTab(nextTab) },
                    onClick = { sub = item }
                )
                Spacer(Modifier.width(8.dp))
            }
        }
        if (sub == MineSubTab.HISTORY && history.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                fun focusHistoryTab() {
                    runCatching { subTabFocusRequesters[MineSubTab.HISTORY]?.requestFocus() }
                }
                SubChip(
                    label = if (historyManageMode) "完成" else "管理历史",
                    selected = historyManageMode,
                    modifier = Modifier.focusRequester(historyManageFocus),
                    onUp = { focusHistoryTab() },
                    onDown = {
                        lastMineControlKey[0] = "historyManage"
                        focusFirstPosterForSub(MineSubTab.HISTORY)
                    },
                    onFocused = { lastMineControlKey[0] = "historyManage" },
                    onLeftEdge = { if (historyManageMode) runCatching { historyDeleteFocus.requestFocus() } },
                    onRightEdge = { runCatching { (if (historyManageMode) historySelectAllFocus else historyManageFocus).requestFocus() } },
                    onClick = {
                        if (!historyDeleting) {
                            historyActionError = null
                            historyManageMode = !historyManageMode
                            selectedHistoryIds = emptySet()
                        }
                    }
                )
                if (historyManageMode) {
                    Spacer(Modifier.width(8.dp))
                    val allSelected = history.isNotEmpty() && selectedHistoryIds.size == history.size
                    SubChip(
                        label = "全选",
                        selected = allSelected,
                        modifier = Modifier.focusRequester(historySelectAllFocus),
                        onUp = { focusHistoryTab() },
                        onDown = {
                            lastMineControlKey[0] = "historySelectAll"
                            focusFirstPosterForSub(MineSubTab.HISTORY)
                        },
                        onFocused = { lastMineControlKey[0] = "historySelectAll" },
                        onLeftEdge = { runCatching { historyManageFocus.requestFocus() } },
                        onRightEdge = { runCatching { historyDeleteFocus.requestFocus() } },
                        onClick = {
                            if (!historyDeleting) {
                                selectedHistoryIds = if (allSelected) emptySet() else history.map { it.seriesId }.toSet()
                            }
                        }
                    )
                    Spacer(Modifier.width(8.dp))
                    SubChip(
                        label = if (historyDeleting) "删除中…" else "删除选中 (${selectedHistoryIds.size})",
                        selected = false,
                        modifier = Modifier.focusRequester(historyDeleteFocus),
                        onUp = { focusHistoryTab() },
                        onDown = {
                            lastMineControlKey[0] = "historyDelete"
                            focusFirstPosterForSub(MineSubTab.HISTORY)
                        },
                        onFocused = { lastMineControlKey[0] = "historyDelete" },
                        onLeftEdge = { runCatching { historySelectAllFocus.requestFocus() } },
                        onRightEdge = { runCatching { historyManageFocus.requestFocus() } },
                        onClick = {
                            if (historyDeleting || selectedHistoryIds.isEmpty()) return@SubChip
                            val ids = selectedHistoryIds
                            historyDeleting = true
                            historyActionError = null
                            mineScope.launch {
                                val result = runCatching { ApiClient.deleteHistory(ids) }.rethrowCancellation()
                                historyDeleting = false
                                result.onSuccess {
                                    selectedHistoryIds = emptySet()
                                    historyManageMode = false
                                    historyReloadTick++
                                }.onFailure { err ->
                                    historyActionError = err.message ?: "删除历史失败，请稍后重试"
                                }
                            }
                        }
                    )
                }
            }
            if (!historyActionError.isNullOrBlank()) {
                Text(
                    historyActionError.orEmpty(),
                    color = Color(0xFFFF98A9),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                )
            }
        }
        if (sub == MineSubTab.RESERVATION && signedIn) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubChip(
                        label = "已上线",
                        selected = reservationOnline,
                        modifier = Modifier.focusRequester(reservationOnlineFocus),
                        onUp = { runCatching { subTabFocusRequesters[MineSubTab.RESERVATION]?.requestFocus() } },
                        onDown = {
                            lastMineControlKey[0] = "resOnline"
                            runCatching { reservationRefreshFocus.requestFocus() }
                        },
                        onFocused = {
                            lastMineControlKey[0] = "resOnline"
                            if (!reservationOnline) reservationOnline = true
                        },
                        onLeftEdge = { runCatching { reservationOfflineFocus.requestFocus() } },
                        onRightEdge = { runCatching { reservationOfflineFocus.requestFocus() } },
                        onClick = { reservationOnline = true }
                    )
                    Spacer(Modifier.width(8.dp))
                    SubChip(
                        label = "未上线",
                        selected = !reservationOnline,
                        modifier = Modifier.focusRequester(reservationOfflineFocus),
                        onUp = { runCatching { subTabFocusRequesters[MineSubTab.RESERVATION]?.requestFocus() } },
                        onDown = {
                            lastMineControlKey[0] = "resOffline"
                            runCatching { reservationRefreshFocus.requestFocus() }
                        },
                        onFocused = {
                            lastMineControlKey[0] = "resOffline"
                            if (reservationOnline) reservationOnline = false
                        },
                        onLeftEdge = { runCatching { reservationOnlineFocus.requestFocus() } },
                        onRightEdge = { runCatching { reservationOnlineFocus.requestFocus() } },
                        onClick = { reservationOnline = false }
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SubChip(
                        label = if (reservationRefreshing) "刷新中…" else "刷新",
                        selected = false,
                        modifier = Modifier.focusRequester(reservationRefreshFocus),
                        onUp = {
                            lastMineControlKey[0] = if (reservationOnline) "resOnline" else "resOffline"
                            runCatching {
                                if (reservationOnline) reservationOnlineFocus.requestFocus()
                                else reservationOfflineFocus.requestFocus()
                            }
                        },
                        onDown = {
                            lastMineControlKey[0] = "resRefresh"
                            focusFirstPosterForSub(MineSubTab.RESERVATION)
                        },
                        onFocused = { lastMineControlKey[0] = "resRefresh" },
                        onClick = { refreshMineReservations() }
                    )
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            when (sub) {
                MineSubTab.HISTORY -> StaticPosterGrid(
                    dramas = history,
                    loading = loadingHistory,
                    error = error,
                    emptyText = "暂无观看历史",
                    onOpenDetail = { drama ->
                        if (historyManageMode) {
                            selectedHistoryIds = if (drama.seriesId in selectedHistoryIds) {
                                selectedHistoryIds - drama.seriesId
                            } else {
                                selectedHistoryIds + drama.seriesId
                            }
                        } else {
                            handleMineOpen(drama)
                        }
                    },
                    onReturnedToTop = { runCatching { subTabFocusRequesters[sub]?.requestFocus() } },
                    onUpFromTop = { focusLastMineControl() },
                    focusFirstTick = historyPosterFocusTick,
                    showLoadingIndicator = false,
                    restoreSeriesId = historyRestore?.seriesId,
                    selectionMode = historyManageMode,
                    selectedIds = selectedHistoryIds,
                    onBeforeOpen = { seriesId, scrollIndex, scrollOffset ->
                        clickHolder[0] = makeMineReturnInfo(seriesId, scrollIndex, scrollOffset)
                    }
                )
                MineSubTab.FAVORITE -> {
                    if (!signedIn) {
                        CenterState {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("请先登录", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                Text("登录红果账号后可查看收藏短剧", color = TextSub, fontSize = 16.sp)
                            }
                        }
                    } else {
                        StaticPosterGrid(
                            dramas = favorites,
                            loading = loadingFavorites,
                            error = favoriteError,
                            emptyText = "暂无收藏短剧",
                            onOpenDetail = { drama -> handleMineOpen(drama) },
                            onReturnedToTop = { runCatching { subTabFocusRequesters[sub]?.requestFocus() } },
                            onUpFromTop = { focusLastMineControl() },
                            focusFirstTick = favoritePosterFocusTick,
                            showLoadingIndicator = false,
                            restoreSeriesId = favoriteRestore?.seriesId,
                            onBeforeOpen = { seriesId, scrollIndex, scrollOffset ->
                                clickHolder[0] = makeMineReturnInfo(seriesId, scrollIndex, scrollOffset)
                            }
                        )
                    }
                }
                MineSubTab.RESERVATION -> {
                    if (!signedIn) {
                        CenterState {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("请先登录", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(8.dp))
                                Text("登录红果账号后可查看预约短剧", color = TextSub, fontSize = 16.sp)
                            }
                        }
                    } else {
                        StaticPosterGrid(
                            dramas = reservations,
                            loading = loadingReservations,
                            error = reservationError,
                            emptyText = if (reservationOnline) "暂无已上线预约短剧" else "暂无未上线预约短剧",
                            onOpenDetail = { drama ->
                                reservationActionOnline = reservationOnline
                                reservationActionError = null
                                reservationActionBusy = false
                                reservationActionDrama = drama
                            },
                            onReturnedToTop = { runCatching { subTabFocusRequesters[sub]?.requestFocus() } },
                            onUpFromTop = { focusLastMineControl() },
                            focusFirstTick = reservationPosterFocusTick,
                            showLoadingIndicator = false,
                            restoreSeriesId = reservationRestore?.seriesId,
                            onBeforeOpen = { seriesId, scrollIndex, scrollOffset ->
                                clickHolder[0] = makeMineReturnInfo(seriesId, scrollIndex, scrollOffset)
                            },
                            focusSeriesId = mineFocusSeriesId,
                            focusRequestTick = mineFocusTick
                        )
                    }
                }
            }
        }
    }
    val actionDrama = reservationActionDrama
    if (actionDrama != null) {
        ReservationActionDialog(
            drama = actionDrama,
            online = reservationActionOnline,
            busy = reservationActionBusy,
            error = reservationActionError,
            onDismiss = { if (!reservationActionBusy) reservationActionDrama = null },
            onPlay = if (reservationActionOnline) {
                {
                    reservationActionDrama = null
                    handleMineOpen(actionDrama)
                }
            } else null,
            onCancelReservation = { cancelMineReservation(actionDrama, reservationActionOnline) }
        )
    }
}

@Composable
private fun ReservationHomeTabContent(
    signedIn: Boolean,
    onOpenDetail: (Drama) -> Unit,
    onLoadingChanged: (Boolean) -> Unit,
    firstFocusRequester: FocusRequester,
    onUpToTab: () -> Unit
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(signedIn) {
        if (!signedIn) {
            ReservationCenter.clearForAccountChange()
        } else {
            // 只在从未加载过时做一次初始加载；之后仅手动点击刷新按钮才重新拉取
            ReservationCenter.refresh(force = false)
        }
    }
    val loadingEmpty = signedIn && ReservationCenter.loading && ReservationCenter.online.isEmpty()
    val refreshing = signedIn && ReservationCenter.loading
    LaunchedEffect(Unit) { onLoadingChanged(false) }
    var actionDrama by remember { mutableStateOf<Drama?>(null) }
    var actionBusy by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var topFocusSeriesId by remember { mutableStateOf<String?>(null) }
    var topFocusTick by remember { mutableStateOf(0) }
    var posterFocusTick by remember { mutableStateOf(0) }
    // 预约页框架（刷新按钮/背景）先显示，海报网格在下一帧再异步组合和加载封面
    var postersReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        postersReady = true
    }
    Column(Modifier.fillMaxSize()) {
        if (signedIn) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SubChip(
                    label = if (refreshing) "刷新中…" else "刷新",
                    selected = false,
                    modifier = Modifier.focusRequester(firstFocusRequester),
                    onUp = onUpToTab,
                    onDown = { posterFocusTick++ },
                    onClick = {
                        if (!refreshing) {
                            scope.launch { ReservationCenter.refresh(force = true) }
                        }
                    }
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !signedIn -> CenterState { Text("请先登录", color = TextSub, fontSize = 20.sp) }
                !postersReady -> Box(Modifier.fillMaxSize())
                else -> StaticPosterGrid(
                    dramas = ReservationCenter.online,
                    loading = loadingEmpty,
                    error = ReservationCenter.error?.takeIf { ReservationCenter.online.isEmpty() },
                    emptyText = "暂时没有已上线",
                    onOpenDetail = { drama ->
                        actionError = null
                        actionBusy = false
                        actionDrama = drama
                    },
                    showLoadingIndicator = true,
                    onUpToTab = onUpToTab,
                    onUpFromTop = { runCatching { firstFocusRequester.requestFocus() } },
                    focusFirstTick = posterFocusTick,
                    focusSeriesId = topFocusSeriesId,
                    focusRequestTick = topFocusTick
                )
            }
        }
    }
    val currentAction = actionDrama
    if (currentAction != null) {
        ReservationActionDialog(
            drama = currentAction,
            online = true,
            busy = actionBusy,
            error = actionError,
            onDismiss = { if (!actionBusy) actionDrama = null },
            onPlay = {
                actionDrama = null
                onOpenDetail(currentAction)
            },
            onCancelReservation = {
                if (!actionBusy) {
                    actionBusy = true
                    actionError = null
                    val beforeList = ReservationCenter.online
                    val beforeIndex = beforeList.indexOfFirst { it.seriesId == currentAction.seriesId }
                    val prevSeriesId = if (beforeIndex > 0) beforeList[beforeIndex - 1].seriesId else null
                    scope.launch {
                        val result = ReservationCenter.cancelManualOnline(
                            currentAction.seriesId,
                            currentAction.reservationItemId
                        )
                        actionBusy = false
                        result.onSuccess {
                            actionDrama = null
                            if (prevSeriesId != null) {
                                topFocusSeriesId = prevSeriesId
                                topFocusTick += 1
                            } else {
                                // 取消的是列表第一部：焦点回到顶部「预约」标签
                                scope.launch {
                                    kotlinx.coroutines.delay(160)
                                    onUpToTab()
                                }
                            }
                        }.onFailure { actionError = it.message ?: "取消预约失败，请稍后重试" }
                    }
                }
            }
        )
    }
}

@Composable
private fun ReservationActionDialog(
    drama: Drama,
    online: Boolean,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onPlay: (() -> Unit)?,
    onCancelReservation: () -> Unit
) {
    val defaultFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(80)
        runCatching { defaultFocus.requestFocus() }
    }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .width(460.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(22.dp))
                .padding(28.dp)
        ) {
            Text(
                drama.title,
                color = TextMain,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Text(
                if (online) "请选择播放还是取消预约" else "是否取消预约？",
                color = TextSub,
                fontSize = 15.sp
            )
            if (!error.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = Color(0xFFFF98A9), fontSize = 14.sp)
            }
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (online) {
                    DialogButton(
                        label = if (busy) "处理中…" else "取消预约",
                        primary = false,
                        enabled = !busy,
                        onClick = onCancelReservation
                    )
                    DialogButton(
                        label = "播放",
                        primary = true,
                        modifier = Modifier.focusRequester(defaultFocus),
                        enabled = !busy,
                        onClick = { onPlay?.invoke() }
                    )
                } else {
                    DialogButton(
                        label = if (busy) "取消中…" else "取消预约",
                        primary = false,
                        enabled = !busy,
                        onClick = { if (!busy) onCancelReservation() }
                    )
                    DialogButton(
                        label = "保留预约",
                        primary = true,
                        modifier = Modifier.focusRequester(defaultFocus),
                        enabled = !busy,
                        onClick = { if (!busy) onDismiss() }
                    )
                }
            }
        }
    }
}

@Composable
private fun SubChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    onLeftEdge: (() -> Unit)? = null,
    onRightEdge: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }
    Box(
        modifier = modifier
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.DirectionUp && onUp != null -> { onUp(); true }
                    event.key == Key.DirectionDown && onDown != null -> { onDown(); true }
                    event.key == Key.DirectionLeft && onLeftEdge != null -> { onLeftEdge(); true }
                    event.key == Key.DirectionRight && onRightEdge != null -> { onRightEdge(); true }
                    else -> false
                }
            }
            .graphicsLayer {
                val s = if (focused) 1.06f else 1f
                scaleX = s; scaleY = s
            }
            .clip(ChipShape)
            .background(if (focused) CardBgHover else if (selected) Color(0x33FFFFFF) else Color.Transparent)
            .border(
                width = if (focused) 2.5.dp else if (selected) 1.dp else 0.dp,
                color = if (focused || selected) Color.White else Color.Transparent,
                shape = ChipShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (selected || focused) Color.White else TextSub, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

private fun personFocusKey(person: RankPerson): String = "${person.kind}:${person.actorId}:${person.rank}"

@Composable
private fun RankingsTabContent(
    onPosterPlay: (Drama, PosterReturnInfo) -> Unit,
    restoreInfo: PosterReturnInfo? = null,
    onLoadingChanged: (Boolean) -> Unit = {},
    searchReturnTick: Int,
    focusRestoreController: FocusRestoreController,
    firstFocusRequester: FocusRequester,
    onUpToTab: () -> Unit
) {
    var meta by remember { mutableStateOf<RankingMeta?>(TvHomeCache.rankingMeta) }
    var group by remember {
        mutableStateOf(restoreInfo?.rankGroup?.takeIf { it.isNotBlank() } ?: TvHomeCache.rankingGroup)
    }
    var board by remember {
        mutableStateOf(restoreInfo?.rankBoard?.takeIf { it.isNotBlank() } ?: TvHomeCache.rankingBoard)
    }
    var gender by remember {
        mutableStateOf(
            if (!restoreInfo?.rankGender.isNullOrBlank()) restoreInfo?.rankGender.orEmpty()
            else TvHomeCache.rankingGender
        )
    }
    val pendingRankReturn = remember { arrayOfNulls<PosterReturnInfo>(1) }
    var metaError by remember { mutableStateOf<String?>(null) }
    var selectedPerson by remember { mutableStateOf<RankPerson?>(null) }
    var pendingFocusKey by remember { mutableStateOf<String?>(null) }
    var dialogRestoreTick by remember { mutableStateOf(0) }
    var gridLoading by remember { mutableStateOf(false) }
    val categoryAllFocusRequester = firstFocusRequester
    val groupFocus = remember { mutableMapOf<String, FocusRequester>() }
    val boardFocus = remember { mutableMapOf<String, FocusRequester>() }
    val genderFocus = remember { mutableMapOf<String, FocusRequester>() }
    val rankFirstPosterFocus = remember { FocusRequester() }
    var rankPosterFocusTick by remember { mutableStateOf(0) }
    val lastRankConditionKey = remember { arrayOf("") }

    fun focusFirstRankPoster() {
        rankPosterFocusTick++
    }

    fun focusLastRankCondition() {
        val key = lastRankConditionKey[0]
        val requester = when {
            key.startsWith("group:") -> {
                val id = key.removePrefix("group:")
                if (id == "all") categoryAllFocusRequester
                else groupFocus.getOrPut(id) { FocusRequester() }
            }
            key.startsWith("board:") -> boardFocus.getOrPut(key.removePrefix("board:")) { FocusRequester() }
            key.startsWith("gender:") -> genderFocus.getOrPut(key.removePrefix("gender:")) { FocusRequester() }
            else -> categoryAllFocusRequester
        }
        if (runCatching { requester.requestFocus() }.isFailure) {
            runCatching { categoryAllFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { ApiClient.getRankingMeta() }
            .onSuccess {
                meta = it
                metaError = null
                TvHomeCache.rankingMeta = it
            }
            .onFailure { metaError = if (meta == null) it.message else null }
    }

    LaunchedEffect(group, board, gender) {
        if (group.isNotBlank()) TvHomeCache.rankingGroup = group
        if (board.isNotBlank()) TvHomeCache.rankingBoard = board
        TvHomeCache.rankingGender = gender
    }

    LaunchedEffect(meta) {
        val m = meta ?: return@LaunchedEffect
        val firstGroup = m.groups.firstOrNull { it.id == group } ?: m.groups.firstOrNull() ?: return@LaunchedEffect
        if (group != firstGroup.id) group = firstGroup.id
        val firstBoard = firstGroup.boards.firstOrNull { it.id == board } ?: firstGroup.boards.firstOrNull()
        val firstBoardId = firstBoard?.id.orEmpty()
        if (board != firstBoardId) board = firstBoardId
        val firstGender = firstBoard?.genders?.firstOrNull { it.id == gender }?.id
            ?: firstBoard?.genders?.firstOrNull()?.id.orEmpty()
        if (gender != firstGender) gender = firstGender
    }

    val metaLoading = meta == null && metaError == null
    val anyLoading = metaLoading || gridLoading
    LaunchedEffect(anyLoading) {
        onLoadingChanged(anyLoading)
    }

    val currentGroup = meta?.groups?.firstOrNull { it.id == group }
        ?: meta?.groups?.firstOrNull()
    val currentBoard = currentGroup?.boards?.firstOrNull { it.id == board }
        ?: currentGroup?.boards?.firstOrNull()
    val genders = currentBoard?.genders.orEmpty()
    val isPersonRanking = currentGroup?.id == "character" ||
        currentGroup?.id == "ranklist_celebrity" ||
        currentBoard?.id == "character" ||
        currentBoard?.id == "ranklist_series_actor" ||
        currentBoard?.id == "ranklist_actor_fans"

    Column(Modifier.fillMaxSize()) {
        if (metaError != null) {
            Text("榜单加载失败：$metaError", color = Color(0xFFFF98A9), fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (meta != null) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    Text("分类", color = TextSub, fontSize = 13.sp, modifier = Modifier.padding(end = 2.dp))
                }
                val groups = meta!!.groups
                items(groups, key = { it.id }) { g ->
                    val fr = if (g.id == "all") categoryAllFocusRequester else groupFocus.getOrPut(g.id) { FocusRequester() }
                    val isLast = g.id == groups.lastOrNull()?.id
                    SubChip(
                        label = g.label,
                        selected = currentGroup?.id == g.id,
                        modifier = Modifier.focusRequester(fr),
                        onUp = onUpToTab,
                        onDown = {
                            val targetBoard = currentBoard ?: currentGroup?.boards?.firstOrNull()
                            if (targetBoard != null) {
                                runCatching { boardFocus.getOrPut(targetBoard.id) { FocusRequester() }.requestFocus() }
                            } else {
                                focusFirstRankPoster()
                            }
                        },
                        onFocused = { lastRankConditionKey[0] = "group:${g.id}" },
                        onRightEdge = if (isLast && currentGroup != null) {
                            {
                                currentGroup.boards.firstOrNull()?.let { firstBoard ->
                                    runCatching {
                                        boardFocus.getOrPut(firstBoard.id) { FocusRequester() }.requestFocus()
                                    }
                                }
                            }
                        } else {
                            null
                        },
                        onClick = {
                            group = g.id
                            val nextBoard = g.boards.firstOrNull()
                            board = nextBoard?.id.orEmpty()
                            gender = nextBoard?.genders?.firstOrNull()?.id.orEmpty()
                        }
                    )
                }
            }
            if (currentGroup != null) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item { Text("榜单", color = TextSub, fontSize = 13.sp, modifier = Modifier.padding(end = 2.dp)) }
                    val boards = currentGroup.boards
                    val lastGroup = meta!!.groups.lastOrNull()
                    items(boards, key = { it.id }) { b ->
                        val fr = boardFocus.getOrPut(b.id) { FocusRequester() }
                        val isLast = b.id == boards.lastOrNull()?.id
                        val isFirst = b.id == boards.firstOrNull()?.id
                        SubChip(
                            label = b.label,
                            selected = currentBoard?.id == b.id,
                            modifier = Modifier.focusRequester(fr),
                            onDown = {
                                if (genders.isNotEmpty()) {
                                    val targetKey = if (gender.isNotBlank()) gender else (genders.firstOrNull()?.id ?: "")
                                    runCatching {
                                        genderFocus.getOrPut(targetKey.ifBlank { "all" }) { FocusRequester() }.requestFocus()
                                    }
                                } else {
                                    focusFirstRankPoster()
                                }
                            },
                            onFocused = { lastRankConditionKey[0] = "board:${b.id}" },
                            onLeftEdge = if (isFirst && lastGroup != null) {
                                {
                                    val target = if (lastGroup.id == "all") categoryAllFocusRequester
                                    else groupFocus.getOrPut(lastGroup.id) { FocusRequester() }
                                    runCatching { target.requestFocus() }
                                }
                            } else {
                                null
                            },
                            onRightEdge = if (isLast && genders.isNotEmpty()) {
                                {
                                    val firstKey = genders.first().id.ifBlank { "all" }
                                    runCatching {
                                        genderFocus.getOrPut(firstKey) { FocusRequester() }.requestFocus()
                                    }
                                }
                            } else {
                                null
                            },
                            onClick = { board = b.id; gender = b.genders.firstOrNull()?.id.orEmpty() }
                        )
                    }
                }
            }
            if (genders.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item { Text("频道", color = TextSub, fontSize = 13.sp, modifier = Modifier.padding(end = 2.dp)) }
                    val boards = currentBoard
                    items(genders, key = { it.id.ifBlank { "all" } }) { option ->
                        val key = option.id.ifBlank { "all" }
                        val fr = genderFocus.getOrPut(key) { FocusRequester() }
                        val isFirst = key == genders.first().id.ifBlank { "all" }
                        SubChip(
                            label = option.label,
                            selected = gender == option.id,
                            modifier = Modifier.focusRequester(fr),
                            onDown = { focusFirstRankPoster() },
                            onFocused = { lastRankConditionKey[0] = "gender:$key" },
                            onLeftEdge = if (isFirst && boards != null) {
                                {
                                    runCatching {
                                        boardFocus.getOrPut(boards.id) { FocusRequester() }.requestFocus()
                                    }
                                }
                            } else {
                                null
                            },
                            onClick = { gender = option.id }
                        )
                    }
                }
            }
            Box(Modifier.fillMaxSize()) {
                if (currentGroup != null && currentBoard != null) {
                    if (isPersonRanking) {
                        PagedPersonGrid(
                            key = "person-ranking:${currentGroup.id}:${currentBoard.id}:$gender",
                            cacheKey = "person-ranking:${currentGroup.id}:${currentBoard.id}:$gender",
                            loadPage = { page -> ApiClient.getPersonRankings(currentGroup.id, currentBoard.id, gender, page) },
                            focusRestoreKey = pendingFocusKey,
                            restoreTick = searchReturnTick + dialogRestoreTick,
                            focusRestoreController = focusRestoreController,
                            onRestoreHandled = { pendingFocusKey = null },
                            onReturnedToTop = { runCatching { categoryAllFocusRequester.requestFocus() } },
                            focusFirstTick = rankPosterFocusTick,
                            firstItemFocusRequester = rankFirstPosterFocus,
                            onUpFromTop = { focusLastRankCondition() },
                            showLoadingIndicator = false,
                            onLoadingChanged = { gridLoading = it },
                            onPersonClick = { person ->
                                pendingFocusKey = personFocusKey(person)
                                selectedPerson = person
                            }
                        )
                    } else {
                        val rankingRestoreGrid = restoreInfo?.gridSnapshot?.takeIf {
                            restoreInfo.rankGroup == group &&
                                restoreInfo.rankBoard == board &&
                                restoreInfo.rankGender == gender
                        }
                        PagedPosterGrid(
                            key = "ranking:${currentGroup.id}:${currentBoard.id}:$gender",
                            cacheKey = "ranking:${currentGroup.id}:${currentBoard.id}:$gender",
                            loadPage = { page -> ApiClient.getRankings(currentGroup.id, currentBoard.id, gender, page) },
                            onOpenDetail = { drama ->
                                val info = pendingRankReturn[0] ?: PosterReturnInfo(
                                    rankGroup = currentGroup.id,
                                    rankBoard = currentBoard.id,
                                    rankGender = gender,
                                    seriesId = drama.seriesId
                                )
                                pendingRankReturn[0] = null
                                onPosterPlay(drama, info)
                            },
                            emptyText = "该榜单暂无短剧",
                            onReturnedToTop = { runCatching { categoryAllFocusRequester.requestFocus() } },
                            firstItemFocusRequester = rankFirstPosterFocus,
                            focusFirstTick = rankPosterFocusTick,
                            onUpFromTop = { focusLastRankCondition() },
                            showLoadingIndicator = false,
                            onLoadingChanged = { gridLoading = it },
                            restore = rankingRestoreGrid,
                            onBeforeOpen = { snapshot ->
                                pendingRankReturn[0] = PosterReturnInfo(
                                    rankGroup = currentGroup.id,
                                    rankBoard = currentBoard.id,
                                    rankGender = gender,
                                    seriesId = snapshot.focusedSeriesId,
                                    scrollIndex = snapshot.firstVisibleIndex,
                                    scrollOffset = snapshot.firstVisibleOffset,
                                    gridSnapshot = snapshot
                                )
                            }
                        )
                    }
                }
            }
        }
    }
    selectedPerson?.let { person ->
        PersonInfoDialog(
            person = person,
            onDismiss = {
                pendingFocusKey = personFocusKey(person)
                dialogRestoreTick++
                selectedPerson = null
            },
            onOpenWork = { drama ->
                selectedPerson = null
                PlayerPlayQueue.useRecommend("")
                val info = PosterReturnInfo(
                    rankGroup = currentGroup?.id ?: group,
                    rankBoard = currentBoard?.id ?: board,
                    rankGender = gender,
                    seriesId = drama.seriesId
                )
                onPosterPlay(drama, info)
            }
        )
    }
}

@Composable
private fun PagedPersonGrid(
    key: Any,
    loadPage: suspend (Int) -> PersonPage,
    cacheKey: String? = null,
    focusRestoreKey: String?,
    restoreTick: Int,
    focusRestoreController: FocusRestoreController,
    onRestoreHandled: () -> Unit,
    onReturnedToTop: (() -> Unit)? = null,
    focusFirstTick: Int = 0,
    firstItemFocusRequester: FocusRequester? = null,
    onUpFromTop: (() -> Unit)? = null,
    showLoadingIndicator: Boolean = true,
    onLoadingChanged: ((Boolean) -> Unit)? = null,
    onPersonClick: (RankPerson) -> Unit
) {
    val cached = cacheKey?.let { TvHomeCache.personGrids[it] }
    var people by remember(key) { mutableStateOf<List<RankPerson>>(cached?.people ?: emptyList()) }
    var page by remember(key) { mutableStateOf(cached?.page ?: 0) }
    var hasMore by remember(key) { mutableStateOf(cached?.hasMore ?: true) }
    var loading by remember(key) { mutableStateOf(cached == null) }
    var loadingMore by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val focusRequesters = remember(key) { mutableMapOf<String, FocusRequester>() }
    val gridState = remember(key) {
        LazyGridState(cached?.scrollIndex ?: 0, cached?.scrollOffset ?: 0)
    }

    fun persistPersonCache() {
        val ck = cacheKey ?: return
        TvHomeCache.personGrids[ck] = CachedPersonGridState(
            people = people,
            page = page,
            hasMore = hasMore,
            scrollIndex = gridState.firstVisibleItemIndex,
            scrollOffset = gridState.firstVisibleItemScrollOffset,
            updatedAt = System.currentTimeMillis()
        )
    }

    DisposableEffect(key, cacheKey) {
        onDispose { persistPersonCache() }
    }

    GridBackToTopOnBack(gridState, onReturnedToTop)

    LaunchedEffect(loading) {
        onLoadingChanged?.invoke(loading)
    }

    LaunchedEffect(key, focusFirstTick, people.isNotEmpty()) {
        if (focusFirstTick <= 0 || people.isEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(40)
        repeat(15) {
            runCatching { gridState.scrollToItem(0) }
            kotlinx.coroutines.delay(30)
            val firstKey = personFocusKey(people.first())
            val requester = firstItemFocusRequester
                ?: focusRequesters.getOrPut(firstKey) { FocusRequester() }
            if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
            kotlinx.coroutines.delay(50)
        }
    }

    LaunchedEffect(key) {
        if (cached != null) {
            loading = false
            error = null
            if (TvHomeCache.isFresh(cached.updatedAt)) return@LaunchedEffect
            try {
                val result = loadPage(1)
                if (result.people.isNotEmpty()) {
                    people = result.people
                    page = 1
                    hasMore = result.hasMore
                    persistPersonCache()
                }
                error = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            val result = loadPage(1)
            people = result.people
            page = 1
            hasMore = result.hasMore
            persistPersonCache()
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
            people = emptyList()
            hasMore = false
        } finally {
            loading = false
        }
    }

    androidx.compose.runtime.DisposableEffect(key, focusRestoreKey, focusRestoreController) {
        val targetKey = focusRestoreKey
        if (targetKey != null) {
            focusRestoreController.restore = {
                val requester = focusRequesters[targetKey]
                if (requester != null) {
                    val ok = runCatching { requester.requestFocus() }.isSuccess
                    if (ok) onRestoreHandled()
                    ok
                } else {
                    false
                }
            }
        }
        onDispose {
            focusRestoreController.restore = null
        }
    }

    LaunchedEffect(key, restoreTick, focusRestoreKey) {
        val targetKey = focusRestoreKey ?: return@LaunchedEffect
        if (restoreTick <= 0) return@LaunchedEffect
        kotlinx.coroutines.delay(120)
        runCatching { focusRequesters[targetKey]?.requestFocus() }
        onRestoreHandled()
    }

    fun loadMore() {
        if (loadingMore || loading || !hasMore) return
        loadingMore = true
        scope.launch {
            try {
                val next = page + 1
                val result = loadPage(next)
                people = (people + result.people).distinctBy { it.actorId + it.rank }
                page = next
                hasMore = result.hasMore && result.people.isNotEmpty()
                persistPersonCache()
            } catch (e: Exception) {
                error = e.message ?: "加载更多失败"
            } finally {
                loadingMore = false
            }
        }
    }

    when {
        loading -> if (showLoadingIndicator) {
            CenterState { CircularProgressIndicator(color = Accent) }
        } else {
            Box(Modifier.fillMaxSize())
        }
        error != null -> CenterState { Text(error ?: "", color = Color(0xFFFF98A9), fontSize = 18.sp) }
        people.isEmpty() -> CenterState { Text("该榜单暂无角色或演员", color = TextSub, fontSize = 20.sp) }
        else -> LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(5),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(people, key = { _, p -> personFocusKey(p) }) { index, person ->
                val focusRequester = focusRequesters.getOrPut(personFocusKey(person)) { FocusRequester() }
                var cardModifier = Modifier.focusRequester(focusRequester)
                if (index == 0 && firstItemFocusRequester != null) {
                    cardModifier = cardModifier.focusRequester(firstItemFocusRequester)
                }
                if (onUpFromTop != null && index < 5) {
                    cardModifier = cardModifier.onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                            onUpFromTop()
                            true
                        } else {
                            false
                        }
                    }
                }
                PersonCard(
                    person = person,
                    modifier = cardModifier,
                    onClick = { onPersonClick(person) }
                )
                if (index == people.lastIndex && hasMore && !loadingMore) {
                    LaunchedEffect(people.size) { loadMore() }
                }
            }
        }
    }
}

@Composable
private fun PersonCard(person: RankPerson, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s; scaleY = s
            }
            .clip(CardShape)
            .background(if (focused) CardBgHover else CardBg)
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = CardShape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (person.rank <= 3) Accent else AppBgSoft)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    "TOP ${person.rank}",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(person.score, color = Color(0xFFFFB3C0), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Spacer(Modifier.height(8.dp))
        AsyncImage(
            model = person.avatar,
            contentDescription = person.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(88.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(AppBgSoft)
                .border(2.dp, Color(0x33FFFFFF), RoundedCornerShape(999.dp))
        )
        Spacer(Modifier.height(8.dp))
        Text(
            person.name,
            color = TextMain,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (person.subTitles.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                person.subTitles.take(2).joinToString(" · "),
                color = TextSub,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (person.intro.isNotBlank()) {
            Spacer(Modifier.height(5.dp))
            Text(
                person.intro,
                color = TextDim,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PersonInfoDialog(
    person: RankPerson,
    onDismiss: () -> Unit,
    onOpenWork: (Drama) -> Unit
) {
    var works by remember(person.actorId, person.kind) { mutableStateOf<List<Drama>>(emptyList()) }
    var worksLoading by remember(person.actorId, person.kind) { mutableStateOf(true) }
    var worksError by remember(person.actorId, person.kind) { mutableStateOf<String?>(null) }
    val workFocus = remember(person.actorId, person.kind) { mutableMapOf<String, FocusRequester>() }
    LaunchedEffect(person.actorId, person.kind) {
        worksLoading = true
        worksError = null
        runCatching { ApiClient.getPersonWorks(person) }
            .onSuccess { works = it }
            .onFailure { worksError = it.message ?: "加载参演剧集失败" }
        worksLoading = false
    }
    LaunchedEffect(works) {
        val firstId = works.firstOrNull()?.seriesId ?: return@LaunchedEffect
        kotlinx.coroutines.delay(100)
        runCatching { workFocus[firstId]?.requestFocus() }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(880.dp)
                .height(640.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(24.dp))
                .padding(24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                AsyncImage(
                    model = person.avatar,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(104.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(AppBgSoft)
                        .border(2.dp, Color(0x44FFFFFF), RoundedCornerShape(999.dp))
                )
                Spacer(Modifier.width(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            person.name,
                            color = TextMain,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "TOP ${person.rank}" + if (person.score.isNotBlank()) " · ${person.score}" else "",
                            color = Color(0xFFFFB3C0),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (person.subTitles.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(person.subTitles.joinToString(" · "), color = TextSub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (person.intro.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            person.intro,
                            color = TextSub,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("参演剧集", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    worksLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Accent)
                    }
                    works.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(worksError ?: "暂无参演作品", color = TextSub, fontSize = 16.sp)
                    }
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        itemsIndexed(works, key = { _, drama -> drama.seriesId }) { _, drama ->
                            val focusRequester = workFocus.getOrPut(drama.seriesId) { FocusRequester() }
                            PersonWorkCard(
                                drama = drama,
                                modifier = Modifier.focusRequester(focusRequester),
                                onClick = { onOpenWork(drama) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                DialogButton(label = "关闭", primary = true, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun PersonWorkCard(drama: Drama, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) CardBgHover else AppBgSoft)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .background(Color(0xFF12141A))
        ) {
            AsyncImage(
                model = drama.cover,
                contentDescription = drama.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            if (drama.episodeCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text("全 ${drama.episodeCount} 集", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Text(
            drama.title,
            color = TextMain,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
        )
    }
}

private val MULTI_FILTER_TYPES = setOf("category_dim_role", "category_dim_epoch", "category_dim_art_style")

@Composable
private fun FiltersTabContent(
    onPosterPlay: (Drama, PosterReturnInfo) -> Unit,
    restoreInfo: PosterReturnInfo? = null,
    onLoadingChanged: (Boolean) -> Unit = {},
    firstFocusRequester: FocusRequester,
    onUpToTab: () -> Unit
) {
    val cached = TvHomeCache.filter
    var rows by remember { mutableStateOf<List<SelectorRow>>(cached?.rows ?: emptyList()) }
    var selections by remember {
        mutableStateOf<Map<String, Set<String>>>(
            restoreInfo?.filterSelections?.mapValues { (_, values) -> values.toSet() }
                ?: cached?.selections
                ?: emptyMap()
        )
    }
    var results by remember { mutableStateOf<List<Drama>>(cached?.results ?: emptyList()) }
    var page by remember { mutableStateOf(cached?.page ?: 1) }
    var hasMore by remember { mutableStateOf(cached?.hasMore ?: false) }
    var loading by remember { mutableStateOf(cached == null) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var requestVersion by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val gridState = remember { LazyGridState(cached?.scrollIndex ?: 0, cached?.scrollOffset ?: 0) }
    val itemFocus = remember { mutableMapOf<String, FocusRequester>() }
    val restoreApplied = remember { arrayOf(false) }
    val genreAllFocusRequester = firstFocusRequester
    val filterChipFocus = remember { mutableMapOf<String, FocusRequester>() }
    val lastFilterControlKey = remember { arrayOf("") }

    fun filterRowShowsAll(row: SelectorRow): Boolean = row.type != "sort" && row.label != "推荐"

    fun filterChipRequester(type: String, id: String): FocusRequester =
        if (type == "genre" && id.isEmpty()) genreAllFocusRequester
        else filterChipFocus.getOrPut("$type::$id") { FocusRequester() }

    fun focusRowChip(targetRow: SelectorRow, fallbackFirst: Boolean) {
        val selected = selections[targetRow.type].orEmpty()
        val preferredId = when {
            selected.isNotEmpty() -> targetRow.items.firstOrNull { it.id in selected }?.id
                ?: targetRow.items.firstOrNull()?.id
            filterRowShowsAll(targetRow) -> ""
            else -> (if (fallbackFirst) targetRow.items.firstOrNull() else targetRow.items.lastOrNull())?.id
        } ?: return
        val rowIndex = rows.indexOfFirst { it.type == targetRow.type }
        scope.launch {
            val requester = filterChipRequester(targetRow.type, preferredId)
            // 目标筛选行已在可视区域时直接切焦点，避免每次切换条件都把列表滚动到顶部造成跳动
            if (runCatching { requester.requestFocus() }.isSuccess) return@launch
            if (rowIndex >= 0) {
                runCatching { gridState.scrollToItem(rowIndex) }
                kotlinx.coroutines.delay(40)
            }
            repeat(15) {
                if (runCatching { requester.requestFocus() }.isSuccess) return@launch
                kotlinx.coroutines.delay(40)
            }
        }
    }

    fun focusLastFilterControl() {
        val key = lastFilterControlKey[0]
        if (key.isBlank()) {
            runCatching { genreAllFocusRequester.requestFocus() }
            return
        }
        val type = key.substringBefore("::")
        val id = key.substringAfter("::", "")
        val rowIndex = rows.indexOfFirst { it.type == type }
        scope.launch {
            if (rowIndex >= 0) {
                runCatching { gridState.scrollToItem(rowIndex) }
                kotlinx.coroutines.delay(40)
            }
            val requester = filterChipRequester(type, id)
            repeat(15) {
                if (runCatching { requester.requestFocus() }.isSuccess) return@launch
                kotlinx.coroutines.delay(40)
            }
        }
    }

    fun focusFirstResultPoster() {
        val first = results.firstOrNull() ?: return
        val posterGridIndex = rows.size + (if (error != null) 1 else 0)
        scope.launch {
            runCatching { gridState.scrollToItem(posterGridIndex) }
            kotlinx.coroutines.delay(50)
            val requester = itemFocus.getOrPut(first.seriesId) { FocusRequester() }
            repeat(20) {
                if (runCatching { requester.requestFocus() }.isSuccess) return@launch
                kotlinx.coroutines.delay(50)
            }
        }
    }

    fun persistFilterCache() {
        TvHomeCache.filter = CachedFilterState(
            rows = rows,
            selections = selections.mapValues { it.value.toSet() },
            results = results,
            page = page,
            hasMore = hasMore,
            scrollIndex = gridState.firstVisibleItemIndex,
            scrollOffset = gridState.firstVisibleItemScrollOffset,
            updatedAt = System.currentTimeMillis()
        )
    }

    DisposableEffect(Unit) {
        onDispose { persistFilterCache() }
    }

    GridBackToTopOnBack(gridState, onReturnedToTop = { runCatching { genreAllFocusRequester.requestFocus() } })

    LaunchedEffect(loading) {
        onLoadingChanged(loading)
    }

    fun queryMap(map: Map<String, Set<String>>): Map<String, List<String>> =
        map.mapValues { (_, values) -> values.toList() }

    fun ensureFilterDefaults(current: Map<String, Set<String>>, selectorRows: List<SelectorRow>): Map<String, Set<String>> {
        var next = current
        for (row in selectorRows) {
            val showsAll = row.type != "sort" && row.label != "推荐"
            if (!showsAll && next[row.type].isNullOrEmpty() && row.items.isNotEmpty()) {
                next = next + (row.type to setOf(row.items.first().id))
            }
        }
        return next
    }

    LaunchedEffect(Unit) {
        if (TvHomeCache.filter != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        try {
            val first = ApiClient.getFilterPage(queryMap(selections), 1)
            rows = first.rows
            val seeded = ensureFilterDefaults(selections, first.rows)
            if (seeded != selections) {
                selections = seeded
                val second = ApiClient.getFilterPage(queryMap(seeded), 1)
                results = second.results
                page = 1
                hasMore = second.hasMore
            } else {
                results = first.results
                page = 1
                hasMore = first.hasMore
            }
            error = null
            persistFilterCache()
        } catch (e: Exception) {
            error = e.message ?: "筛选加载失败"
        } finally {
            loading = false
        }
    }

    // 从播放页返回：恢复进入播放前选中的筛选条件、滚动位置与点击的海报焦点
    LaunchedEffect(loading, rows.size, results.size) {
        val info = restoreInfo ?: return@LaunchedEffect
        if (restoreApplied[0] || loading || rows.isEmpty() || results.isEmpty()) return@LaunchedEffect
        restoreApplied[0] = true
        runCatching {
            gridState.scrollToItem(info.scrollIndex.coerceAtLeast(0), info.scrollOffset.coerceAtLeast(0))
        }
        kotlinx.coroutines.delay(70)
        val target = info.seriesId
        if (target.isBlank()) return@LaunchedEffect
        val indexInResults = results.indexOfFirst { it.seriesId == target }
        if (indexInResults < 0) return@LaunchedEffect
        val targetItemIndex = rows.size + indexInResults
        repeat(10) {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == targetItemIndex }) {
                runCatching { gridState.scrollToItem(targetItemIndex) }
                kotlinx.coroutines.delay(50)
            }
            if (runCatching { itemFocus.getOrPut(target) { FocusRequester() }.requestFocus() }.isSuccess) {
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(80)
        }
    }

    fun reload() {
        val version = ++requestVersion
        if (results.isEmpty()) loading = true
        val map = selections
        scope.launch {
            try {
                val result = ApiClient.getFilterPage(queryMap(map), 1)
                if (version == requestVersion) {
                    if (rows.isEmpty() && result.rows.isNotEmpty()) rows = result.rows
                    results = result.results
                    page = 1
                    hasMore = result.hasMore
                    error = null
                    persistFilterCache()
                }
            } catch (e: Exception) {
                if (version == requestVersion) error = e.message ?: "筛选加载失败"
            } finally {
                if (version == requestVersion) loading = false
            }
        }
    }

    fun toggleFilter(type: String, id: String?) {
        val updated = selections.toMutableMap()
        if (id == null) {
            updated.remove(type)
        } else if (type in MULTI_FILTER_TYPES) {
            val current = updated[type]?.toMutableSet() ?: mutableSetOf()
            if (id in current) current.remove(id) else current.add(id)
            if (current.isEmpty()) updated.remove(type) else updated[type] = current
        } else {
            if (updated[type]?.contains(id) == true) updated.remove(type) else updated[type] = setOf(id)
        }
        selections = ensureFilterDefaults(updated, rows)
        reload()
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        loadingMore = true
        val version = requestVersion
        val map = selections
        scope.launch {
            try {
                val nextPage = page + 1
                val result = ApiClient.getFilterPage(queryMap(map), nextPage)
                if (version == requestVersion) {
                    results = (results + result.results).distinctBy { it.seriesId }
                    page = nextPage
                    hasMore = result.hasMore && result.results.isNotEmpty()
                    persistFilterCache()
                }
            } catch (_: Exception) {
            } finally {
                loadingMore = false
            }
        }
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(6),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 2.dp, bottom = 26.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(
            rows,
            key = { _, row -> "filter-row:${row.type}" },
            span = { _, _ -> GridItemSpan(maxLineSpan) }
        ) { rowIndex, row ->
            FilterSelectorRow(
                row = row,
                rowIndex = rowIndex,
                allRows = rows,
                selections = selections,
                selectedIds = selections[row.type].orEmpty(),
                allFocusRequester = if (row.type == "genre") genreAllFocusRequester else null,
                focusMap = filterChipFocus,
                onUpToTab = if (row.type == "genre") onUpToTab else null,
                onFocusRow = { targetRow, fallbackFirst -> focusRowChip(targetRow, fallbackFirst) },
                onDownToPoster = { focusFirstResultPoster() },
                onControlFocused = { key -> lastFilterControlKey[0] = key },
                onSelect = { id -> toggleFilter(row.type, id) }
            )
        }
        if (error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "筛选加载失败：$error",
                    color = Color(0xFFFF98A9),
                    fontSize = 15.sp,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
        if (!loading) {
            if (results.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (rows.isEmpty()) "暂无筛选结果" else "当前筛选条件下暂无短剧",
                            color = TextSub,
                            fontSize = 18.sp
                        )
                    }
                }
            } else {
                itemsIndexed(results, key = { _, drama -> "filter-drama:${drama.seriesId}" }) { index, drama ->
                    val fr = itemFocus.getOrPut(drama.seriesId) { FocusRequester() }
                    var posterModifier = Modifier.focusRequester(fr)
                    if (index < 6) {
                        posterModifier = posterModifier.onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                focusLastFilterControl()
                                true
                            } else {
                                false
                            }
                        }
                    }
                    PosterCard(
                        drama = drama,
                        modifier = posterModifier,
                        onClick = {
                            PlayerPlayQueue.set({ results }, drama.seriesId)
                            onPosterPlay(
                                drama,
                                PosterReturnInfo(
                                    filterSelections = selections.mapValues { it.value.toSet() },
                                    seriesId = drama.seriesId,
                                    scrollIndex = gridState.firstVisibleItemIndex,
                                    scrollOffset = gridState.firstVisibleItemScrollOffset
                                )
                            )
                        }
                    )
                    if (index == results.lastIndex && hasMore && !loadingMore) {
                        LaunchedEffect(results.size) { loadMore() }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSelectorRow(
    row: SelectorRow,
    rowIndex: Int,
    allRows: List<SelectorRow>,
    selections: Map<String, Set<String>>,
    selectedIds: Set<String>,
    allFocusRequester: FocusRequester? = null,
    focusMap: MutableMap<String, FocusRequester>,
    onUpToTab: (() -> Unit)? = null,
    onFocusRow: (SelectorRow, Boolean) -> Unit = { _, _ -> },
    onDownToPoster: () -> Unit = {},
    onControlFocused: (String) -> Unit = {},
    onSelect: (String?) -> Unit
) {
    fun chipRequester(type: String, id: String): FocusRequester =
        if (type == "genre" && id.isEmpty() && allFocusRequester != null) allFocusRequester
        else focusMap.getOrPut("$type::$id") { FocusRequester() }

    fun showsAllChip(targetRow: SelectorRow): Boolean =
        targetRow.type != "sort" && targetRow.label != "推荐"

    val chipBounds = remember { mutableMapOf<String, Rect>() }

    fun hasChipInDirection(myKey: String, down: Boolean): Boolean {
        val mine = chipBounds[myKey] ?: return false
        val prefix = "${row.type}::"
        val threshold = (mine.height * 0.5f).coerceAtLeast(8f)
        return chipBounds.any { (key, bounds) ->
            if (!key.startsWith(prefix) || key == myKey) return@any false
            if (down) bounds.top > mine.top + threshold else bounds.top < mine.top - threshold
        }
    }

    val nextRow = allRows.getOrNull(rowIndex + 1)
    val prevRow = allRows.getOrNull(rowIndex - 1)
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            if (row.type == "genre") "题材" else row.label,
            color = TextSub,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(54.dp).padding(top = 8.dp)
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showsAllChip(row)) {
                val allRequester = allFocusRequester ?: chipRequester(row.type, "")
                val key = "${row.type}::"
                FilterOptionChip(
                    label = "全部",
                    selected = selectedIds.isEmpty(),
                    modifier = Modifier.focusRequester(allRequester),
                    onUp = {
                        if (hasChipInDirection(key, down = false)) {
                            false
                        } else if (prevRow != null) {
                            onFocusRow(prevRow, false)
                            true
                        } else {
                            onUpToTab?.invoke()
                            onUpToTab != null
                        }
                    },
                    onDown = {
                        if (hasChipInDirection(key, down = true)) {
                            false
                        } else if (nextRow != null) {
                            onFocusRow(nextRow, true)
                            true
                        } else {
                            onDownToPoster()
                            true
                        }
                    },
                    onFocused = { onControlFocused(key) },
                    onBounds = { chipBounds[key] = it },
                    onLeftEdge = prevRow?.let { { onFocusRow(it, false) } },
                    onClick = { onSelect(null) }
                )
            }
            row.items.forEachIndexed { itemIndex, item ->
                val isLast = itemIndex == row.items.lastIndex
                val isFirst = itemIndex == 0
                val requester = chipRequester(row.type, item.id)
                val key = "${row.type}::${item.id}"
                FilterOptionChip(
                    label = item.label,
                    selected = item.id in selectedIds,
                    modifier = Modifier.focusRequester(requester),
                    onUp = {
                        if (hasChipInDirection(key, down = false)) {
                            false
                        } else if (prevRow != null) {
                            onFocusRow(prevRow, false)
                            true
                        } else {
                            onUpToTab?.invoke()
                            onUpToTab != null
                        }
                    },
                    onDown = {
                        if (hasChipInDirection(key, down = true)) {
                            false
                        } else if (nextRow != null) {
                            onFocusRow(nextRow, true)
                            true
                        } else {
                            onDownToPoster()
                            true
                        }
                    },
                    onFocused = { onControlFocused(key) },
                    onBounds = { chipBounds[key] = it },
                    onLeftEdge = if (isFirst && prevRow != null) {
                        { onFocusRow(prevRow, false) }
                    } else {
                        null
                    },
                    onRightEdge = if (isLast && nextRow != null) {
                        { onFocusRow(nextRow, true) }
                    } else {
                        null
                    },
                    onClick = { onSelect(item.id) }
                )
            }
        }
    }
}

@Composable
private fun FilterOptionChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onUp: (() -> Boolean)? = null,
    onDown: (() -> Boolean)? = null,
    onFocused: (() -> Unit)? = null,
    onBounds: ((Rect) -> Unit)? = null,
    onLeftEdge: (() -> Unit)? = null,
    onRightEdge: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    LaunchedEffect(focused) {
        if (focused) onFocused?.invoke()
    }
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier = modifier
            .onGloballyPositioned { onBounds?.invoke(it.boundsInRoot()) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    event.key == Key.DirectionUp && onUp != null -> onUp()
                    event.key == Key.DirectionDown && onDown != null -> onDown()
                    event.key == Key.DirectionLeft && onLeftEdge != null -> { onLeftEdge(); true }
                    event.key == Key.DirectionRight && onRightEdge != null -> { onRightEdge(); true }
                    else -> false
                }
            }
            .graphicsLayer {
                val s = if (focused) 1.08f else 1f
                scaleX = s; scaleY = s
            }
            .clip(shape)
            .background(
                when {
                    selected -> Color(0xFF3D404B)
                    focused -> Color(0xFF2D3140)
                    else -> AppBgSoft
                }
            )
            .border(
                width = if (focused) 3.dp else if (selected) 1.5.dp else 1.dp,
                color = if (focused || selected) Color.White else BorderColor,
                shape = shape
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected || focused) Color.White else Color(0xFFE5E7EB),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun SettingsDialog(onDismiss: () -> Unit, onEditServer: () -> Unit, onCheckUpdate: () -> Unit) {
    val showClock = DisplaySettings.showClock
    val showNetSpeed = DisplaySettings.showNetSpeed
    val showHomeIntro = DisplaySettings.showHomeIntro
    val showHomeEpisodeInfo = DisplaySettings.showHomeEpisodeInfo
    val showAccount = DisplaySettings.showAccount
    val danmakuEnabled = DanmakuSettings.enabled
    val playbackRateLabel = PlaybackSettings.playbackRateLabel
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(80)
        runCatching { firstFocus.requestFocus() }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(720.dp)
                .heightIn(max = 470.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(24.dp))
                .padding(24.dp)
        ) {
            Text("设置", color = TextMain, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AppBgSoft)
                        .border(1.dp, BorderColor, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Text("NAS 服务（可选，仅用于已看集合同步和在线设备上报）", color = TextSub, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ApiClient.baseUrl.ifBlank { "未连接 NAS（不影响观看）" },
                        color = TextMain,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        DialogButton(
                            label = "修改服务器",
                            primary = true,
                            modifier = Modifier.focusRequester(firstFocus),
                            onClick = onEditServer
                        )
                        Spacer(Modifier.weight(1f))
                        DialogButton(label = "检查更新", primary = true, onClick = onCheckUpdate)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("播放设置", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlaybackSettings.RATE_OPTIONS.forEach { rate ->
                        PlaybackRateOption(
                            label = "${rate}X",
                            selected = playbackRateLabel == rate,
                            modifier = Modifier.weight(1f),
                            onClick = { PlaybackSettings.setRate(rate) }
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("显示设置", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeSettingToggle(
                            label = "时间",
                            enabled = showClock,
                            modifier = Modifier.weight(1f),
                            onClick = { DisplaySettings.updateShowClock(!showClock) }
                        )
                        HomeSettingToggle(
                            label = "网速",
                            enabled = showNetSpeed,
                            modifier = Modifier.weight(1f),
                            onClick = { DisplaySettings.updateShowNetSpeed(!showNetSpeed) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeSettingToggle(
                            label = "剧名",
                            enabled = showHomeEpisodeInfo,
                            modifier = Modifier.weight(1f),
                            onClick = { DisplaySettings.updateShowHomeEpisodeInfo(!showHomeEpisodeInfo) }
                        )
                        HomeSettingToggle(
                            label = "简介",
                            enabled = showHomeIntro,
                            modifier = Modifier.weight(1f),
                            onClick = { DisplaySettings.updateShowHomeIntro(!showHomeIntro) }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeSettingToggle(
                            label = "弹幕",
                            enabled = danmakuEnabled,
                            modifier = Modifier.weight(1f),
                            onClick = { DanmakuSettings.updateEnabled(!danmakuEnabled) }
                        )
                        HomeSettingToggle(
                            label = "账户",
                            enabled = showAccount,
                            modifier = Modifier.weight(1f),
                            onClick = { DisplaySettings.updateShowAccount(!showAccount) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                DialogButton(label = "关闭", primary = false, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun PlaybackRateOption(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Accent else AppBgSoft)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun HomeSettingToggle(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) CardBgHover else AppBgSoft)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = if (enabled) TextMain else TextSub,
            fontSize = 15.sp,
            fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (enabled) Accent else Color(0x33FFFFFF))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (enabled) "显示" else "隐藏",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun InfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(22.dp))
                .padding(28.dp)
        ) {
            Text(title, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(message, color = TextSub, fontSize = 16.sp, lineHeight = 24.sp)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                DialogButton(label = "知道了", primary = true, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun DialogButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background((if (primary) Accent else AppBgSoft).copy(alpha = if (enabled) 1f else 0.55f))
            .border(
                if (focused) 2.5.dp else 1.dp,
                if (focused) Color.White else BorderColor,
                RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
