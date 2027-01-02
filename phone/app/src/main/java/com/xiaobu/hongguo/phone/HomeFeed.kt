package com.xiaobu.hongguo.phone

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.animation.core.animateFloatAsState
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguotv.core.AppCommentPages
import com.hongguotv.core.RecommendationImpression
import com.hongguotv.core.TimedComments
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.Detail
import com.hongguotv.core.DramaCategory
import com.hongguotv.core.PlaybackDeviceSession
import com.hongguotv.core.RecommendationCursor
import com.hongguotv.core.RecommendationFeed
import com.hongguotv.core.Series
import com.hongguotv.core.TrialHint
import com.hongguotv.core.TomatoBook
import com.hongguotv.core.formatCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONArray
import java.util.concurrent.Executors
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class FeedTab(val label: String, val category: DramaCategory?) {
    REAL("真人", DramaCategory.REAL),
    AI("AI", DramaCategory.AI),
    RECOMMEND("推荐", null),
}

class FeedTabState {
    val items = mutableStateListOf<Series>()
    val pending = mutableListOf<Series>()
    val seenIds = mutableSetOf<String>()
    var cursor by mutableStateOf(RecommendationCursor())
    var nextPage by mutableStateOf(1)
    var hasMore by mutableStateOf(true)
    var loading by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    internal var generation: Int = 0
    // 各标签最近停留的页、剧集与播放进度，切换回来时直接续播而不重新从头加载
    var lastPage: Int = 0
    var lastSeriesId: String = ""
    var lastEpisodeIndex: Int = 0
    var lastPositionMs: Long = 0L
    var hasSession: Boolean = false
    var updatedAt: Long = 0L
}

class HomeFeedState(private val repository: ContentRepository) {
    val tabs = mapOf(
        FeedTab.REAL to FeedTabState(),
        FeedTab.AI to FeedTabState(),
        FeedTab.RECOMMEND to FeedTabState(),
    )
    private val details = mutableMapOf<String, Detail>()
    private val hints = mutableMapOf<String, TrialHint>()
    private val reportExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "home-feed-report").apply { isDaemon = true }
    }

    fun state(tab: FeedTab) = tabs.getValue(tab)

    private fun recommendationFeed(tab: FeedTab, st: FeedTabState): RecommendationFeed {
        val useTomatoSource =
            tab == FeedTab.RECOMMEND && AppSettings.recommendSource == RecommendSource.TOMATO
        val tomatoSession =
            if (useTomatoSource && AppSettings.personalizedFeed) TomatoAccountManager.currentSession() else null
        val tomatoFeed = tomatoSession != null && tomatoSession.cookie.isNotBlank()
        return RecommendationFeed(
            repository.http,
            if (AppSettings.personalizedFeed && !tomatoFeed) AccountManager.currentCredentials() else null,
            st.cursor,
            tab.category,
            playbackSession = if (tomatoFeed) null else PlaybackDeviceSession.shared,
            tomatoCookie = if (tomatoFeed) tomatoSession?.cookie else null,
            tomatoDevice = if (tomatoFeed) tomatoSession?.device else null,
        )
    }

    /** 卡片稳定展示后上报官方曝光过滤统计，并更新 recent_impr_gid 供后续翻页回传。 */
    fun reportVisibleCard(tab: FeedTab, seriesId: String) {
        val st = state(tab)
        val impression: RecommendationImpression = st.cursor.takeImpression(seriesId) ?: return
        val feed = recommendationFeed(tab, st)
        reportExecutor.execute { runCatching { feed.reportImpressions(listOf(impression)) } }
    }

    /** 推荐标签的红果/番茄来源与登录账号使用独立缓存，避免切换来源/账号后串用分页快照。 */
    private fun cacheKey(tab: FeedTab): String {
        val tomato = tab == FeedTab.RECOMMEND && AppSettings.recommendSource == RecommendSource.TOMATO
        val base = if (tomato) "RECOMMEND_TOMATO" else tab.name
        val cookie = if (tomato) TomatoAccountManager.currentSession()?.cookie.orEmpty() else AccountManager.currentCredentials()?.cookie.orEmpty()
        val scope = if (cookie.isBlank()) "guest" else Integer.toHexString(cookie.hashCode())
        return "$base:$scope"
    }

    fun hintFor(seriesId: String): TrialHint? = hints[seriesId]

    /** 当前播放器里装着哪个首页标签的视频；切到其他标签时保持该标签的播放器会话。 */
    var playerTab: FeedTab? = null

    fun homeProgress(tab: FeedTab, seriesId: String): HomeProgress? =
        HomeProgressStore.get(cacheKey(tab), seriesId)

    /** 按剧记录首页临时播放进度（10 分钟过期），首页上滑切走后再次滑回可续播。 */
    fun recordHomeProgress(tab: FeedTab, seriesId: String, episodeIndex: Int, positionMs: Long) {
        HomeProgressStore.record(cacheKey(tab), seriesId, episodeIndex, positionMs)
    }

    fun updateSession(tab: FeedTab, seriesId: String, episodeIndex: Int, positionMs: Long) {
        val st = state(tab)
        st.lastSeriesId = seriesId
        st.lastEpisodeIndex = episodeIndex
        st.lastPositionMs = positionMs.coerceAtLeast(0L)
        st.hasSession = true
        st.updatedAt = System.currentTimeMillis()
        recordHomeProgress(tab, seriesId, episodeIndex, positionMs.coerceAtLeast(0L))
        playerTab = tab
        if (st.items.isNotEmpty()) saveCache(tab)
    }

    /** 首页无限流播放进度记录超过 10 分钟未更新则删除并重置该标签，下次重新加载。 */
    fun expireIfStale(tab: FeedTab): Boolean {
        val st = state(tab)
        val updatedAt = st.updatedAt
        if (updatedAt <= 0L || System.currentTimeMillis() - updatedAt <= FeedCache.PROGRESS_TTL_MS) return false
        st.generation++
        st.loading = false
        st.cursor = RecommendationCursor()
        st.items.clear()
        st.pending.clear()
        st.seenIds.clear()
        st.nextPage = 1
        st.hasMore = true
        st.loaded = false
        st.error = null
        st.lastPage = 0
        st.lastSeriesId = ""
        st.lastEpisodeIndex = 0
        st.lastPositionMs = 0L
        st.hasSession = false
        st.updatedAt = 0L
        if (playerTab == tab) playerTab = null
        FeedCache.clear(cacheKey(tab))
        HomeProgressStore.clearScope(cacheKey(tab))
        return true
    }

    fun savePlaybackSession(tab: FeedTab, player: PhonePlayer) {
        val st = state(tab)
        val series = player.currentSeries ?: return
        if (st.items.none { it.id == series.id } && st.lastSeriesId != series.id) return
        val pos = runCatching { player.smoothPositionMs() }.getOrDefault(player.positionMs).coerceAtLeast(0L)
        updateSession(tab, series.id, player.currentEpisodeIndex, pos)
    }

    suspend fun ensureLoaded(tab: FeedTab) {
        val st = state(tab)
        if (st.loaded || st.items.isNotEmpty()) return
        if (st.loading) {
            // 若上一轮加载来自被销毁的转场预览组合而被取消，再次进入首页时要等它结束后自动补拉，
            // 否则会留下 loading=false / loaded=false / items 为空，界面永久停在“正在加载…”。
            val deadline = System.currentTimeMillis() + 18_000L
            while (st.loading && System.currentTimeMillis() < deadline) delay(50)
            if (st.loaded || st.items.isNotEmpty()) return
            if (st.loading) return
        }
        // 恢复上次未刷完的队列与停留位置：不再把缓存剧集标记为已刷后跳到新一批，
        // 而是从上次的队列位置继续，后续翻页沿用游标快照。
        val cached = FeedCache.load(cacheKey(tab))
        if (cached != null && cached.items.isNotEmpty()) {
            cached.hints.forEach { (id, hint) -> hints[id] = hint }
            st.items.addAll(cached.items)
            st.lastPage = cached.lastPage.coerceIn(0, (cached.items.size - 1).coerceAtLeast(0))
            st.lastSeriesId = cached.lastSeriesId
            st.lastEpisodeIndex = cached.lastEpisodeIndex
            st.lastPositionMs = cached.lastPositionMs
            st.hasSession = cached.hasSession && cached.lastSeriesId.isNotBlank()
            st.updatedAt = cached.updatedAt
            val cursorRestored = cached.cursor.isNotBlank() && st.cursor.restore(cached.cursor, cached.nextPage)
            if (cursorRestored) {
                st.nextPage = cached.nextPage.coerceAtLeast(1)
                st.hasMore = cached.hasMore
            } else {
                st.cursor = RecommendationCursor()
                st.nextPage = 1
                st.hasMore = true
            }
            st.loaded = true
            st.loading = false
            return
        }
        loadNext(tab, startupOnly = true)
    }

    private fun saveCache(tab: FeedTab) {
        val st = state(tab)
        if (st.items.isEmpty()) return
        val currentSeriesIndex = st.items.indexOfFirst { it.id == st.lastSeriesId }
        val currentIndex = if (currentSeriesIndex >= 0) currentSeriesIndex else st.lastPage.coerceIn(0, (st.items.size - 1).coerceAtLeast(0))
        val maxItems = 120
        val start = if (st.items.size <= maxItems) 0 else (currentIndex - 20).coerceIn(0, st.items.size - maxItems)
        val end = minOf(st.items.size, start + maxItems)
        val savedItems = st.items.subList(start, end).toList()
        val savedLastPage = (currentIndex - start).coerceIn(0, (savedItems.size - 1).coerceAtLeast(0))
        val now = System.currentTimeMillis()
        st.updatedAt = now
        FeedCache.save(
            key = cacheKey(tab),
            items = savedItems,
            cursor = st.cursor.snapshot(),
            nextPage = st.nextPage,
            hasMore = st.hasMore,
            hints = hints,
            lastPage = savedLastPage,
            lastSeriesId = st.lastSeriesId,
            lastEpisodeIndex = st.lastEpisodeIndex,
            lastPositionMs = st.lastPositionMs,
            hasSession = st.hasSession,
            updatedAt = now,
        )
    }

    suspend fun refresh(tab: FeedTab) {
        val st = state(tab)
        // 账号切换或设置变化时，作废仍在途的旧请求并立即以新身份重新拉取。
        st.generation++
        st.loading = false
        st.cursor = RecommendationCursor()
        st.items.clear()
        st.pending.clear()
        st.seenIds.clear()
        st.nextPage = 1
        st.hasMore = true
        st.loaded = false
        st.error = null
        st.lastPage = 0
        st.lastSeriesId = ""
        st.lastEpisodeIndex = 0
        st.lastPositionMs = 0L
        st.hasSession = false
        st.updatedAt = 0L
        if (playerTab == tab) playerTab = null
        FeedCache.clear(cacheKey(tab))
        HomeProgressStore.clearScope(cacheKey(tab))
        loadNext(tab)
    }

    /** 加载一页并过滤已刷过短剧；整页都被过滤时继续翻页，直到找到未刷过的条目。 */
    suspend fun loadNext(tab: FeedTab, startupOnly: Boolean = false, retried: Boolean = false) {
        val st = state(tab)
        if (st.loading) return
        st.loading = true
        val generation = st.generation
        st.error = null
        try {
            var attempts = 0
            // 过期重置/续页时最多翻两页过滤已划过内容，避免大量已划过记录把首页卡在加载中
            val maxAttempts = 2
            var fallbackItems: List<Series> = emptyList()
            while (attempts < maxAttempts) {
                attempts++
                if (!st.hasMore || st.nextPage > 100) {
                    st.cursor = RecommendationCursor()
                    st.nextPage = 1
                    st.hasMore = true
                }
                // 新会话先从本地已划过集合预热 filter_ids，避免官方首批重复返回旧剧导致连续翻页很慢
                st.cursor.seedSeenIfEmpty(SwipedSeriesStore.recentIds(540))
                val page = withContext(Dispatchers.IO) {
                    recommendationFeed(tab, st).page(st.nextPage)
                }
                if (generation != st.generation) return
                page.trialHints.forEach { (sid, hint) -> hints[sid] = hint }
                st.nextPage += 1
                st.hasMore = page.hasMore && page.items.isNotEmpty()
                val existing = st.items.map { it.id }.toSet()
                val notExisting = page.items.filter { it.id !in existing }
                if (fallbackItems.isEmpty() && notExisting.isNotEmpty()) fallbackItems = notExisting
                // 首页推荐流（真人/AI/推荐）优先过滤已划过/已看过的剧；若服务端持续只回已划过内容，
                // 在列表为空时用本次返回内容兜底，避免首页一直停在“正在加载…”
                val fresh = notExisting.filter { !SwipedSeriesStore.isSwiped(it.id) }
                if (fresh.isNotEmpty()) {
                    st.items.addAll(fresh)
                    break
                }
            }
            if (generation != st.generation) return
            if (st.items.isEmpty() && fallbackItems.isNotEmpty()) {
                st.items.addAll(fallbackItems)
            }
            st.loaded = true
            if (st.items.isEmpty()) st.error = "推荐加载失败，请稍后重试"
            else saveCache(tab)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (generation != st.generation) return
            val msg = e.message.orEmpty()
            if (msg.contains("推荐已刷新") || msg.contains("重新获取")) {
                st.cursor = RecommendationCursor()
                st.nextPage = 1
                st.hasMore = true
                if (!retried) {
                    // 旧游标对应的服务端推荐会话已失效时，自动换新会话重拉一次，不把错误页停在首屏
                    st.loading = false
                    st.error = null
                    loadNext(tab, startupOnly = startupOnly, retried = true)
                    return
                }
            }
            println("[HomeFeed] loadNext failed tab=${tab.name}: ${e.javaClass.simpleName}: ${e.message}")
            st.error = friendlyError(e)
            st.loaded = true
        } finally {
            if (generation == st.generation) st.loading = false
        }
    }

    /** 后续预取候选（最多 count 部，过滤已刷但只用于预取，不消费 pending）。 */
    fun upcoming(tab: FeedTab, count: Int, excludeId: String): List<Series> {
        val st = state(tab)
        val out = mutableListOf<Series>()
        val seen = mutableSetOf<String>()
        val pool = st.pending + st.items
        for (item in pool) {
            val id = item.id
            if (id.isBlank() || id == excludeId || !seen.add(id)) continue
            if (st.items.any { it.id == id }) continue
            if (SwipedSeriesStore.isSwiped(id)) continue
            out.add(item)
            if (out.size >= count) break
        }
        // pending 不够时补充尚未展示的原始页? 当前页剩余都在 pending 中
        return out
    }

    suspend fun detail(series: Series): Detail {
        details[series.id]?.let { return it }
        val d = withContext(Dispatchers.IO) { repository.detail(series) }
        details[series.id] = d
        return d
    }
}

/** 从首页某个列表（真人/AI/推荐）取下一部：anchor 为空表示从列表第一条开始；到页尾自动续拉下一页。 */
suspend fun nextSeriesInFeed(homeState: HomeFeedState, tab: FeedTab, anchorId: String): Series? {
    homeState.ensureLoaded(tab)
    val st = homeState.state(tab)
    if (st.items.isEmpty()) return null
    if (anchorId.isBlank()) return st.items.firstOrNull()
    var idx = st.items.indexOfFirst { it.id == anchorId }
    if (idx < 0) return st.items.firstOrNull()
    var guard = 0
    while (idx + 1 >= st.items.size && st.hasMore && guard++ < 3) {
        val before = st.items.size
        homeState.loadNext(tab)
        if (st.items.size == before) break
        idx = st.items.indexOfFirst { it.id == anchorId }
        if (idx < 0) return st.items.firstOrNull()
    }
    return st.items.getOrNull(idx + 1)?.takeIf { it.id != anchorId }
}

fun friendlyError(e: Throwable): String {
    val msg = e.message.orEmpty()
    return when {
        msg.isBlank() -> "加载失败，请检查网络后重试"
        msg.contains("HTTP") -> "网络请求失败，请稍后重试"
        else -> msg.take(60)
    }
}

@Composable
fun HomeFeedScreen(
    homeState: HomeFeedState,
    player: PhonePlayer,
    tab: FeedTab,
    onTabChanged: (FeedTab) -> Unit,
    onOpenSearch: () -> Unit,
    onPlay: (Series, Detail, Int) -> Unit,
    onCommentOpenChanged: (Boolean) -> Unit,
    autoPlayEnabled: Boolean = true,
    onAutoPlayEnabled: (Boolean) -> Unit = {},
    onOpenPlayDrag: (Float) -> Unit = {},
    onOpenPlayDragEnd: (Float, Float) -> Unit = { _, _ -> },
    onOpenPlayDragCancel: () -> Unit = {},
    reservationSelected: Boolean = false,
    onReservationSelected: (Boolean) -> Unit = {},
    onOpenReservation: (Series) -> Unit = {},
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    if (reservationSelected) {
        ReservationHomeTabPage(
            onTabChanged = { next -> onReservationSelected(false); onTabChanged(next) },
            onOpenSearch = onOpenSearch,
            onOpenReservation = onOpenReservation,
            modifier = modifier,
        )
        return
    }
    var commentsFor by remember { mutableStateOf<Series?>(null) }
    val autoPlayEnabledState = rememberUpdatedState(autoPlayEnabled)
    var commentTotal by remember { mutableStateOf(0L) }
    var commentComposerActive by remember { mutableStateOf(false) }
    var commentCollapseTick by remember { mutableStateOf(0) }
    var commentEmojiOpen by remember { mutableStateOf(false) }
    var commentPanelHeightPx by remember { mutableIntStateOf(0) }
    var novelDetailBook by remember { mutableStateOf<TomatoBook?>(null) }
    var novelPanelHeightPx by remember { mutableIntStateOf(0) }
    var novelReaderBook by remember { mutableStateOf<TomatoBook?>(null) }
    var homeRootWidthPx by remember { mutableIntStateOf(0) }
    var homeRootHeightPx by remember { mutableIntStateOf(0) }
    var panelBarDragging by remember { mutableStateOf(false) }
    var panelBarDragValue by remember { mutableFloatStateOf(0f) }
    var tabsBottomPx by remember { mutableStateOf(0f) }
    val commentCounts = remember { mutableStateMapOf<String, Long>() }
    val scope = rememberCoroutineScope()
    val st = homeState.state(tab)
    LaunchedEffect(Unit) {
        // 从播放页/后台回到首页时同步一次播放器真实状态并重绑视频画面
        player.syncStateFromActive()
        kotlinx.coroutines.delay(80)
        player.syncStateFromActive()
        player.rebindActiveVideoSurface()
    }
    if (!preview) {
        LaunchedEffect(tab) {
            homeState.expireIfStale(tab)
            homeState.ensureLoaded(tab)
        }
        // 队列为空（TTL 重置/重新加载）时暂停旧播放器，避免黑屏“正在加载…”下仍有声音
        LaunchedEffect(st.items.isEmpty()) {
            if (st.items.isEmpty()) player.pausePlayback()
        }
    }
    // 启动后在后台并行预加载其余标签，切换到真人 / AI / 推荐时直接用已有数据，不阻塞首屏
    if (!preview) {
        LaunchedEffect(Unit) {
            FeedTab.entries.forEach { item ->
                if (item != tab) launch { homeState.ensureLoaded(item) }
            }
        }
    }
    // 离开当前标签（切标签/进入预约页/离开首页）前保存播放会话，回来时继续播放
    androidx.compose.runtime.DisposableEffect(tab) {
        onDispose { if (!preview) homeState.savePlaybackSession(tab, player) }
    }
    // 切到后台/退到桌面时也保存当前位置，下次打开从该剧该进度继续
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, tab) {
        val observer = LifecycleEventObserver { _, event ->
            if (!preview && (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP)) {
                if (homeState.playerTab == tab) homeState.savePlaybackSession(tab, player)
            }
        }
        if (!preview) lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { if (!preview) lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(commentsFor != null) {
        val open = commentsFor != null
        player.loopCurrentEpisode = open
        onCommentOpenChanged(open)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            player.loopCurrentEpisode = false
            onCommentOpenChanged(false)
            player.onHomeRequestNextSeries = null
        }
    }
    BackHandler(enabled = commentsFor != null) { commentsFor = null }
    val commentsOpen = commentsFor != null
    val novelOpen = novelDetailBook != null
    val panelOpen = commentsOpen || novelOpen
    val homeCfg = LocalConfiguration.current
    val homeDensity = LocalDensity.current
    val homeScreenWpx = with(homeDensity) { homeCfg.screenWidthDp.dp.toPx() }
    val homeScreenHpx = with(homeDensity) { homeCfg.screenHeightDp.dp.toPx() }
    val homeAspect = player.currentVideoRatio() ?: (9f / 16f)
    val homeHorizontalVideo = homeAspect > 1.05f
    val novelNavPx = with(homeDensity) { LocalBottomNavHeight.current.toPx() }
    val homePanelPx =
        when {
            commentsOpen -> if (commentPanelHeightPx > 0) commentPanelHeightPx.toFloat() else homeScreenHpx * 0.60f
            novelOpen ->
                (if (novelPanelHeightPx > 0) novelPanelHeightPx.toFloat() else homeScreenHpx * 0.60f) + novelNavPx
            else -> 0f
        }
    val homeTopAreaPx = (homeScreenHpx - homePanelPx).coerceAtLeast(homeScreenHpx * 0.12f)
    val homeTargetScale = if (panelOpen && !homeHorizontalVideo) {
        ((homeTopAreaPx * 0.90f) / homeScreenHpx).coerceIn(0.18f, 0.8f)
    } else 1f
    val homeTargetTransY = if (panelOpen && !homeHorizontalVideo) {
        homeTopAreaPx / 2f - homeScreenHpx / 2f
    } else 0f
    val feedScale by animateFloatAsState(homeTargetScale, label = "feedShrink")
    val feedTransY by animateFloatAsState(homeTargetTransY, label = "feedShrinkY")
    val homeCommentBottomPad = if (panelOpen && homeHorizontalVideo) {
        with(homeDensity) { homePanelPx.toDp() }
    } else 0.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged {
                homeRootWidthPx = it.width
                homeRootHeightPx = it.height
            }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = feedScale
                    scaleX = s
                    scaleY = s
                    translationY = feedTransY
                }
        ) {
        if (st.items.isEmpty()) {
            if (st.loading || !st.loaded) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(12.dp))
                    Text("正在加载…", color = TextSub, fontSize = 14.sp)
                }
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(st.error ?: "暂无内容", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    PillButton("重试") { scope.launch { homeState.refresh(tab) } }
                }
            }
        } else {
            key(tab) {
            val activeSeriesId = player.currentSeries?.id
            val initialPage = remember(tab, st.items.size, activeSeriesId, st.lastSeriesId, st.lastPage) {
                val activeIndex = if (homeState.playerTab == tab && !activeSeriesId.isNullOrBlank()) {
                    st.items.indexOfFirst { it.id == activeSeriesId }
                } else {
                    -1
                }
                if (activeIndex >= 0) {
                    activeIndex
                } else {
                    val lastIndex = if (st.lastSeriesId.isNotBlank()) {
                        st.items.indexOfFirst { it.id == st.lastSeriesId }
                    } else {
                        -1
                    }
                    if (lastIndex >= 0) {
                        lastIndex
                    } else {
                        st.lastPage.coerceIn(0, (st.items.size - 1).coerceAtLeast(0))
                    }
                }
            }
            val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { st.items.size })
            // 首页播放期间每秒记录当前剧的临时进度，滑走再滑回可续播（不写历史、不触发推荐请求）。
            LaunchedEffect(tab, pagerState) {
                while (isActive) {
                    delay(1000)
                    val series = homeState.state(tab).items.getOrNull(pagerState.currentPage) ?: continue
                    if (player.playContext == PlayContext.HOME &&
                        player.currentSeries?.id == series.id && player.currentVid.isNotBlank()
                    ) {
                        val pos = runCatching { player.smoothPositionMs() }.getOrDefault(player.positionMs).coerceAtLeast(0L)
                        homeState.recordHomeProgress(tab, series.id, player.currentEpisodeIndex, pos)
                    }
                }
            }
            // 卡片稳定展示 300ms 后上报曝光；预取但未展示的卡片不计曝光。
            LaunchedEffect(tab, pagerState) {
                snapshotFlow { pagerState.currentPage to pagerState.isScrollInProgress }
                    .collectLatest { (page, scrolling) ->
                        if (scrolling) return@collectLatest
                        delay(300)
                        homeState.state(tab).items.getOrNull(page)?.let { homeState.reportVisibleCard(tab, it.id) }
                    }
            }
            // 对齐 TV 自动播放流：当前季最后一集播完且无下一季时，自动滑到首页下一部作品
            LaunchedEffect(tab, pagerState, st.items.size) {
                player.onHomeRequestNextSeries = {
                    val nextPage = pagerState.currentPage + 1
                    if (nextPage < st.items.size) {
                        scope.launch { pagerState.animateScrollToPage(nextPage) }
                        true
                    } else {
                        scope.launch { homeState.loadNext(tab) }
                        false
                    }
                }
            }
            // 当前剧集评论数（有评论时按钮显示数量，无评论显示“评论”）
            val currentForComments = st.items.getOrNull(pagerState.currentPage)
            LaunchedEffect(tab, pagerState.currentPage, currentForComments?.id) {
                val target = currentForComments ?: return@LaunchedEffect
                if (commentCounts.containsKey(target.id)) return@LaunchedEffect
                // AI 等推荐流可能没有首集试看提示，回退到剧集详情取首集 ID，否则评论数无法加载
                val firstVid = homeState.hintFor(target.id)?.episodeId
                    ?.takeIf { it.matches(Regex("[0-9]{1,30}")) }
                    ?: runCatching { homeState.detail(target).episodes.firstOrNull() }.getOrNull()
                    ?: return@LaunchedEffect
                runCatching {
                    withContext(Dispatchers.IO) { AppCommentPages().read(target.id, firstVid, "", true) }
                }.onSuccess { data ->
                    commentCounts[target.id] = data.optLong("total", 0L)
                }
            }
            // 首页需要为后续最多 15 部作品预取，列表不足时提前翻页补全
            // 持续提前补页：当前页后至少保持约 10 部缓冲，快速连滑也不会撞到列表末尾
            LaunchedEffect(tab, pagerState) {
                while (isActive) {
                    val now = homeState.state(tab)
                    if (now.items.isNotEmpty() && !now.loading &&
                        now.items.size <= pagerState.currentPage + 20) {
                        homeState.loadNext(tab)
                        delay(if (now.error != null) 800 else 100)
                    } else {
                        delay(100)
                    }
                }
            }
            // 后续最多 3 部：用卡片首集 vid 立即预取视频并记住，同时并行补详情
            LaunchedEffect(tab, pagerState.currentPage, st.items.size) {
                player.playContext = PlayContext.HOME
                val start = pagerState.currentPage + 1
                player.homeUpcomingProvider = {
                    if (start in st.items.indices) st.items.drop(start).take(3) else emptyList()
                }
                st.items.drop(start).take(3).forEach { upcoming ->
                    val hint = homeState.hintFor(upcoming.id)
                    if (hint != null) {
                        player.rememberHint(upcoming, hint.episodeId)
                        player.prefetchHint(upcoming, hint.episodeId)
                    }
                    scope.launch {
                        runCatching {
                            if (player.cachedDetail(upcoming.id) == null) {
                                val d = homeState.detail(upcoming)
                                player.rememberDetail(upcoming, d)
                            }
                        }
                    }
                }
                // 上一部同样提前预取（详情 + 上次观看集数片源），向上滑回上一部时无需重新取链接
                val previous = st.items.getOrNull(pagerState.currentPage - 1)
                if (previous != null && previous.id != player.currentSeries?.id) {
                    val hint = homeState.hintFor(previous.id)
                    if (hint != null) {
                        player.rememberHint(previous, hint.episodeId)
                        player.prefetchHint(previous, hint.episodeId)
                    }
                    scope.launch {
                        runCatching {
                            val detail = player.cachedDetail(previous.id) ?: runCatching { homeState.detail(previous) }.getOrNull()?.also {
                                player.rememberDetail(previous, it)
                            }
                            if (detail != null) {
                                val hist = LocalStore.historyFor(previous.id)
                                val idx = (hist?.episodeIndex ?: 0).coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
                                player.prefetchEpisode(previous, detail, idx)
                            }
                        }
                    }
                }
            }
            // 普通滑动立即起播；快速连滑时合并中间页；推荐卡片带首集 vid 时不等详情直接秒开
            LaunchedEffect(tab, pagerState) {
                var lastChangeAt = 0L
                var lastPageSeen = -1
                snapshotFlow { pagerState.currentPage to st.items.getOrNull(pagerState.currentPage)?.id }
                    .collectLatest { (page, _) ->
                    val series = st.items.getOrNull(page) ?: return@collectLatest
                    val now = System.nanoTime() / 1_000_000L
                    val pageChanged = page != lastPageSeen
                    val rapid = pageChanged && lastPageSeen != -1 && now - lastChangeAt < 180L
                    if (pageChanged) {
                        lastChangeAt = now
                        lastPageSeen = page
                    }
                    st.lastPage = page
                    if (rapid) delay(120)
                    if (pageChanged) SwipedSeriesStore.markSwiped(series.id)
                    player.playContext = PlayContext.HOME
                    // 从播放页返回/切回原标签：播放器仍保留该剧时直接继续播放，不重新加载
                    if (player.currentSeries?.id == series.id && player.currentVid.isNotBlank()) {
                        homeState.playerTab = tab
                        if (!player.playing && !player.loading && player.error == null && autoPlayEnabledState.value) {
                            player.resumePlaybackIfPaused()
                        }
                        return@collectLatest
                    }
                    // 离开上一部前先保存它当前的集数与播放位置，滑回来时按剧恢复
                    val previousSeriesId = player.currentSeries?.id
                    if (!previousSeriesId.isNullOrBlank() && player.currentVid.isNotBlank() &&
                        (st.items.any { it.id == previousSeriesId } || homeState.playerTab == tab)
                    ) {
                        val previousPos = runCatching { player.smoothPositionMs() }
                            .getOrDefault(player.positionMs).coerceAtLeast(0L)
                        homeState.recordHomeProgress(tab, previousSeriesId, player.currentEpisodeIndex, previousPos)
                    }
                    // 首页按剧保存的进度优先；其次兼容旧的当前会话/历史进度
                    val savedProgress = homeState.homeProgress(tab, series.id)
                    // 切回之前停留过的标签：从该标签上次的剧集与进度继续播放
                    val sessionMatch = st.hasSession && st.lastSeriesId == series.id
                    // 云端历史在后台刷新，不阻塞首屏推荐短剧起播。
                    scope.launch { runCatching { AccountManager.refreshCloudHistory() } }
                    val hist = LocalStore.historyFor(series.id)
                    val cached = player.cachedDetail(series.id)
                    if (cached != null) {
                        val targetIdx = savedProgress?.episodeIndex ?: if (sessionMatch) st.lastEpisodeIndex else (hist?.episodeIndex ?: 0)
                        val idx = targetIdx.coerceIn(0, (cached.episodes.size - 1).coerceAtLeast(0))
                        val lastIndex = cached.episodes.lastIndex
                        val episodePos = LocalStore.episodeProgressMs(series.id, idx)
                        val pos = if (savedProgress != null) savedProgress.positionMs.coerceAtLeast(0L) else if (idx == lastIndex) episodePos else when {
                            sessionMatch -> if (st.lastPositionMs > 0L) st.lastPositionMs else if (idx == (hist?.episodeIndex ?: -1)) hist?.positionMs ?: 0L else 0L
                            idx == (hist?.episodeIndex ?: -1) -> hist?.positionMs ?: 0L
                            else -> 0L
                        }
                        homeState.updateSession(tab, series.id, idx, pos)
                        player.play(series, cached, idx, pos, autoPlay = autoPlayEnabledState.value)
                    } else {
                        val hint = homeState.hintFor(series.id)
                        val canHintPlay = hint != null && (
                            if (savedProgress != null) savedProgress.episodeIndex == 0
                            else if (sessionMatch) st.lastEpisodeIndex == 0
                            else (hist == null || hist.episodeIndex == 0)
                        )
                        if (canHintPlay && hint != null) {
                            player.rememberHint(series, hint.episodeId)
                            val placeholder = Detail(series, listOf(hint.episodeId))
                            val pos = if (savedProgress != null) savedProgress.positionMs.coerceAtLeast(0L)
                            else LocalStore.episodeProgressMs(series.id, 0)
                            homeState.updateSession(tab, series.id, 0, pos)
                            player.play(series, placeholder, 0, pos, autoPlay = autoPlayEnabledState.value)
                            scope.launch {
                                runCatching { homeState.detail(series) }.onSuccess { full ->
                                    player.rememberDetail(series, full)
                                    player.updateCurrentDetail(series, full)
                                }
                            }
                        } else {
                            val detail = try { homeState.detail(series) } catch (_: Exception) { null } ?: return@collectLatest
                            player.rememberDetail(series, detail)
                            val targetIdx = savedProgress?.episodeIndex ?: if (sessionMatch) st.lastEpisodeIndex else (hist?.episodeIndex ?: 0)
                            val idx = targetIdx.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
                            val lastIndex = detail.episodes.lastIndex
                            val episodePos = LocalStore.episodeProgressMs(series.id, idx)
                            val pos = if (savedProgress != null) savedProgress.positionMs.coerceAtLeast(0L) else if (idx == lastIndex) episodePos else when {
                                sessionMatch -> if (st.lastPositionMs > 0L) st.lastPositionMs else if (idx == (hist?.episodeIndex ?: -1)) hist?.positionMs ?: 0L else 0L
                                idx == (hist?.episodeIndex ?: -1) -> hist?.positionMs ?: 0L
                                else -> 0L
                            }
                            homeState.updateSession(tab, series.id, idx, pos)
                            player.play(series, detail, idx, pos, autoPlay = autoPlayEnabledState.value)
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = homeCommentBottomPad)
            ) {
            VerticalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1
            ) { page ->
                val series = st.items.getOrNull(page)
                if (series != null && (!panelOpen || page == pagerState.currentPage)) {
                    FeedPageOverlay(
                        series = series,
                        isCurrent = page == pagerState.currentPage,
                        player = player,
                        showOverlay = !panelOpen,
                        horizontalTopCanvas = panelOpen && homeHorizontalVideo,
                        onRetry = { scope.launch { homeState.refresh(tab) } },
                        onOpenPlay = {
                            scope.launch {
                                val detail = runCatching { homeState.detail(series) }.getOrNull()
                                    ?: player.currentDetail?.takeIf { player.currentSeries?.id == series.id }
                                    ?: return@launch
                                val idx = if (player.currentSeries?.id == series.id) {
                                    player.currentEpisodeIndex.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
                                } else 0
                                onPlay(series, detail, idx)
                            }
                        },
                        commentCount = commentCounts[series.id] ?: 0L,
                        onOpenComments = {
                            commentTotal = commentCounts[series.id] ?: 0L
                            commentComposerActive = false
                            commentsFor = series
                        },
                        onOpenNovel = { book ->
                            novelPanelHeightPx = 0
                            novelDetailBook = book
                        },
                        onOpenPlayDrag = onOpenPlayDrag,
                        onOpenPlayDragEnd = onOpenPlayDragEnd,
                        onOpenPlayDragCancel = onOpenPlayDragCancel,
                        danmakuTopInsetPx = tabsBottomPx,
                        onUserStartPlayback = { onAutoPlayEnabled(true) },
                    )
                }
            }
            }
            }
        }
        }

        // 主页竖屏打开评论时，画布缩放/收窄后进度条固定显示在画布下方
        if (panelOpen && homeRootWidthPx > 0 && homeRootHeightPx > 0) {
            val od = LocalDensity.current
            val rw = homeRootWidthPx.toFloat()
            val rh = homeRootHeightPx.toFloat()
            val canvasW = rw
            val canvasH = (rh - if (homeHorizontalVideo) homePanelPx else 0f).coerceAtLeast(1f)
            val containerAspect = canvasW / canvasH
            val videoAspect = homeAspect
            val forceFillX = videoAspect >= 1.666f
            val cropLoss = 1f - containerAspect / videoAspect
            val threshold = if (videoAspect < 1f) 0.30f else 0.17f
            val fillHeight = !forceFillX && videoAspect >= containerAspect && cropLoss <= threshold
            val dispH = if (fillHeight) canvasH else minOf(canvasH, canvasW / videoAspect)
            val dispW = if (fillHeight) canvasW else dispH * videoAspect
            val shiftFraction = if (homeHorizontalVideo) -0.10f else 0f
            val shiftY = if (videoAspect > 1.05f) -canvasH * shiftFraction else 0f
            val videoLeft = (canvasW - dispW) / 2f
            val videoTop = (canvasH - dispH) / 2f + shiftY
            val scale = if (homeHorizontalVideo) 1f else feedScale
            val transY = if (homeHorizontalVideo) 0f else feedTransY
            val centerX = rw / 2f
            val centerY = rh / 2f
            val finalLeft = centerX + (videoLeft - centerX) * scale
            val finalRight = centerX + (videoLeft + dispW - centerX) * scale
            val finalBottom = centerY + (videoTop + dispH - centerY) * scale + transY
            val minBarWidth = with(od) { 120.dp.toPx() }
            val barWidth = (finalRight - finalLeft).coerceAtLeast(minBarWidth).coerceAtMost(rw)
            val barLeft = finalLeft.coerceIn(0f, (rw - barWidth).coerceAtLeast(0f))
            val barHalfH = with(od) { 16.dp.toPx() }
            val barGap = with(od) { 12.dp.toPx() }
            val maxTop = (rh - homePanelPx - with(od) { 44.dp.toPx() }).coerceAtLeast(0f)
            val barTop = (finalBottom + barGap - barHalfH).coerceIn(0f, maxTop)
            PanelVideoProgressBar(
                player = player,
                dragging = panelBarDragging,
                dragValue = panelBarDragValue,
                onDraggingChange = { panelBarDragging = it },
                onDragValueChange = { panelBarDragValue = it },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = with(od) { barLeft.toDp() }, y = with(od) { barTop.toDp() })
                    .width(with(od) { barWidth.toDp() })
                    .zIndex(6f)
            )
        }

        if (!panelOpen) {
        // 顶部栏目切换
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 47.dp)
                .onGloballyPositioned { coords -> tabsBottomPx = coords.boundsInRoot().bottom },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FeedTab.entries.forEach { item ->
                val selected = item == tab
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) Color.White else Color(0xCC4A4A4E))
                        .clickable {
                            if (item != tab) {
                                homeState.savePlaybackSession(tab, player)
                                player.pausePlayback()
                                onTabChanged(item)
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 7.dp)
                ) {
                    Text(
                        item.label,
                        color = if (selected) Color(0xFF14161D) else Color.White,
                        fontSize = 16.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC4A4A4E))
                    .clickable {
                        homeState.savePlaybackSession(tab, player)
                        player.pausePlayback()
                        onReservationSelected(true)
                    }
                    .padding(horizontal = 18.dp, vertical = 7.dp)
            ) {
                Text("预约", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 44.dp, end = 14.dp)
                .size(40.dp)
                .clickable(onClick = onOpenSearch),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "搜索",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
        }

        val commentTarget = commentsFor
        if (commentTarget != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                    if (commentComposerActive) commentCollapseTick++ else commentsFor = null
                }
            )
            // 首页评论始终按剧集评论加载，不随当前播放到第几集变化
            val commentVid = homeState.hintFor(commentTarget.id)?.episodeId
                ?: if (player.currentSeries?.id == commentTarget.id) player.currentVid else ""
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
                    .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .background(Color(0xFF17171A))
                    .clickable { }
                    .onSizeChanged { commentPanelHeightPx = it.height }
                    .padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = 4.dp)
            ) {
                Box(Modifier.fillMaxWidth().height(36.dp)) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable { commentsFor = null },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(Modifier.size(24.dp)) {
                            val w = size.width
                            val h = size.height
                            val p = Path().apply {
                                moveTo(w * 0.24f, h * 0.38f)
                                lineTo(w * 0.50f, h * 0.64f)
                                lineTo(w * 0.76f, h * 0.38f)
                            }
                            drawPath(p, Color.White, style = Stroke(width = w * 0.085f))
                        }
                    }
                    Text(
                        if (commentTotal > 0) "${formatCount(commentTotal)}条评论" else "无评论",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                CommentPanel(
                    player = player,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    seriesIdOverride = commentTarget.id,
                    vidOverride = commentVid,
                    seriesLevel = true,
                    onTotalChanged = {
                        commentTotal = it
                        commentCounts[commentTarget.id] = it
                    },
                    onComposerActiveChanged = { commentComposerActive = it },
                    onEmojiOpenChanged = { commentEmojiOpen = it },
                    collapseTick = commentCollapseTick,
                )
            }
        }
        novelDetailBook?.let { book ->
            TomatoBookDetailSheet(
                book = book,
                onDismiss = {
                    novelDetailBook = null
                    novelPanelHeightPx = 0
                },
                onRead = { target ->
                    novelDetailBook = null
                    novelPanelHeightPx = 0
                    novelReaderBook = target
                },
                onDeleted = {},
                onHeightChanged = { novelPanelHeightPx = it },
            )
        }
    }
    novelReaderBook?.let { book ->
        NovelReaderDialog(
            book = book,
            onDismiss = { novelReaderBook = null },
        )
    }
}

@Composable
private fun PageVideoSurface(series: Series, player: PhonePlayer, portraitShiftFraction: Float = 0.12f) {
    // 本页首次拿到对应播放器后固定绑定到本页视图，直到页面销毁；
    // 预准备引擎升级为 active 后仍是同一个 ExoPlayer，不会触发 setVideoTextureView 重绑造成闪帧。
    val holder = remember(series.id) { arrayOfNulls<androidx.media3.exoplayer.ExoPlayer>(1) }
    val desired = when {
        // 加载/缓冲期间也保持绑定当前播放器画面，避免只有声音没有画面
        player.currentSeries?.id == series.id -> player.exo
        player.standbySeriesIdState == series.id -> player.standbyExo
        else -> null
    }
    // 有新的直播放器时更新绑定（来回滑动回到旧页也能重新接到 active，避免画面冻在旧帧）；
    // 滑走的旧页拿不到直播放器时保留最后绑定的画面，并冻结尺寸不再跟随播放器变化。
    if (desired != null) holder[0] = desired
    holder[0]?.let { exo ->
        androidx.compose.runtime.key(exo) {
            VideoSurface(exo, Modifier.fillMaxSize(), live = desired != null, portraitShiftFraction = portraitShiftFraction)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedPageOverlay(
    series: Series,
    isCurrent: Boolean,
    player: PhonePlayer,
    showOverlay: Boolean,
    horizontalTopCanvas: Boolean = false,
    commentCount: Long = 0L,
    onRetry: () -> Unit,
    onOpenPlay: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenNovel: (TomatoBook) -> Unit = {},
    onOpenPlayDrag: (Float) -> Unit = {},
    onOpenPlayDragEnd: (Float, Float) -> Unit = { _, _ -> },
    onOpenPlayDragCancel: () -> Unit = {},
    danmakuTopInsetPx: Float = 0f,
    onUserStartPlayback: () -> Unit = {},
) {
    var descExpanded by remember(series.id) { mutableStateOf(false) }
    var novelBook by remember(series.id) { mutableStateOf<com.hongguotv.core.TomatoBook?>(null) }
    var novelBookId by remember(series.id) { mutableStateOf<String?>(null) }
    var novelResolveTick by remember(series.id) { mutableIntStateOf(0) }
    var showTomatoLogin by remember(series.id) { mutableStateOf(false) }
    var openNovelAfterLogin by remember(series.id) { mutableStateOf(false) }
    LaunchedEffect(series.id, isCurrent, showOverlay, TomatoAccountManager.signedIn, novelResolveTick) {
        if (!isCurrent || !showOverlay) return@LaunchedEffect
        if (TomatoAccountManager.signedIn) {
            val book =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.resolveRelatedBook(series.id) }.getOrNull()
                }
            novelBook = book
            novelBookId = book?.id
            if (book != null && openNovelAfterLogin) {
                openNovelAfterLogin = false
                onOpenNovel(book)
            } else if (book == null) {
                openNovelAfterLogin = false
            }
        } else {
            val id =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.relatedBookId(series.id) }.getOrNull()
                }
            novelBookId = id
            novelBook = null
        }
    }
    var fastForwarding by remember(series.id) { mutableStateOf(false) }
    var dragging by remember(series.id) { mutableStateOf(false) }
    var dragValue by remember(series.id) { mutableFloatStateOf(0f) }
    var viewWidth by remember(series.id) { mutableStateOf(0) }
    var viewHeight by remember(series.id) { mutableStateOf(0) }
    var seekThumb by remember(series.id) { mutableStateOf<Bitmap?>(null) }
    var longPressActive by remember(series.id) { mutableStateOf(false) }
    val playBtnLight = rememberPlayButtonLightBackground(
        player,
        paused = isCurrent && !player.playing && !player.loading && player.error == null
    )
    var danmakuComposing by remember(series.id) { mutableStateOf(false) }
    var danmakuDraft by remember(series.id) { mutableStateOf("") }
    var danmakuSending by remember(series.id) { mutableStateOf(false) }
    val danmakuFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    BackHandler(enabled = isCurrent && danmakuComposing) {
        danmakuComposing = false
        runCatching { keyboard?.hide() }
    }
    LaunchedEffect(danmakuComposing) {
        if (danmakuComposing) {
            delay(80)
            runCatching { danmakuFocus.requestFocus() }
            runCatching { keyboard?.show() }
        }
    }
    // 系统收起键盘时同步收起弹幕输入框，弹幕按钮立即恢复显示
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
    val context = LocalContext.current
    val danmakuItems = remember { mutableStateListOf<DanmakuItem>() }
    LaunchedEffect(isCurrent, player.currentVid, player.durationMs) {
        danmakuItems.clear()
        if (!isCurrent) return@LaunchedEffect
        val vid = player.currentVid
        val currentSeries = player.currentSeries
        val duration = player.durationMs
        if (vid.isBlank() || currentSeries == null || duration <= 0L || duration > 86_400_000L) return@LaunchedEffect
        val loaded = runCatching {
            withContext(Dispatchers.IO) {
                TimedComments(player.repository.http).read(currentSeries.id, vid, 0L, duration, "")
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
    val currentThumbs = player.currentThumbs
    LaunchedEffect(player.currentVid, currentThumbs) {
        if (!isCurrent) return@LaunchedEffect
        val thumbs = currentThumbs ?: return@LaunchedEffect
        withContext(Dispatchers.IO) { SeekPreviewLoader.prefetch(context, thumbs) }
    }
    LaunchedEffect(player.currentVid, currentThumbs) {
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
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewWidth = it.width; viewHeight = it.height }
            .pointerInput(series.id, isCurrent, showOverlay) {
                if (!isCurrent || !showOverlay) return@pointerInput
                var totalX = 0f
                var startTime = 0L
                detectHorizontalDragGestures(
                    onDragStart = {
                        totalX = 0f
                        startTime = android.os.SystemClock.uptimeMillis()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        totalX += dragAmount
                        // 首页左滑进入播放页：跟手移动，右滑不响应；长按拖动进度时不触发
                        if (!longPressActive && !dragging && totalX < 0f) {
                            onOpenPlayDrag(totalX)
                        }
                    },
                    onDragEnd = {
                        val dt = (android.os.SystemClock.uptimeMillis() - startTime).coerceAtLeast(1L)
                        val velocity = totalX / dt * 1000f
                        if (!longPressActive && !dragging && totalX < 0f) {
                            onOpenPlayDragEnd(totalX, velocity)
                        } else {
                            onOpenPlayDragCancel()
                        }
                    },
                    onDragCancel = { onOpenPlayDragCancel() }
                )
            }
            .pointerInput(series.id, isCurrent, showOverlay) {
                if (!isCurrent || !showOverlay) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val early = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: return@withTimeoutOrNull 2
                            if (!change.pressed) return@withTimeoutOrNull 0
                            val dx = kotlin.math.abs(change.position.x - down.position.x)
                            val dy = kotlin.math.abs(change.position.y - down.position.y)
                            if (dx > viewConfiguration.touchSlop || dy > viewConfiguration.touchSlop) {
                                return@withTimeoutOrNull 1
                            }
                        }
                        1
                    }
                    if (early != null) return@awaitEachGesture
                    longPressActive = true
                    // 长按：临时 3 倍速快进；上滑/下滑锁定/解锁倍速；横向拖动进度条
                    fastForwarding = true
                    player.beginFastForward(3f)
                    var speedHandled = false
                    var scrubbing = false
                    val startX = down.position.x
                    val startY = down.position.y
                    val basePos = player.positionMs
                    var scrubPos = basePos
                    if (viewWidth <= 0) viewWidth = 1
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            break
                        }
                        val dx = change.position.x - startX
                        val dy = change.position.y - startY
                        if (!speedHandled && !scrubbing &&
                            kotlin.math.abs(dy) > viewConfiguration.touchSlop &&
                            kotlin.math.abs(dy) > kotlin.math.abs(dx)
                        ) {
                            speedHandled = true
                            fastForwarding = false
                            player.endFastForward()
                            if (dy < 0f) {
                                player.setRate(2f)
                                Toast.makeText(context, "已锁定 2.0 倍速", Toast.LENGTH_SHORT).show()
                            } else {
                                player.setRate(1f)
                                Toast.makeText(context, "已恢复 1.0 倍速", Toast.LENGTH_SHORT).show()
                            }
                        }
                        if (!speedHandled && !scrubbing &&
                            kotlin.math.abs(dx) > viewConfiguration.touchSlop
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
                            val target = (basePos + (dx / viewWidth.toFloat() * total)).toLong()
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
                    longPressActive = false
                }
            }
            .clickable {
                if (isCurrent && showOverlay) {
                    if (!player.playing && !player.loading) onUserStartPlayback()
                    player.togglePlay()
                }
            }
    ) {
        // 每页自己持有并固定绑定一个播放器的视频视图：切页不拆挂/不重绑 TextureView（对齐官包）
        PageVideoSurface(series, player, portraitShiftFraction = if (horizontalTopCanvas) -0.10f else 0.12f)
        if (fastForwarding) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 96.dp)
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
        if (isCurrent && showOverlay && player.danmakuEnabled && danmakuItems.isNotEmpty() &&
            !player.loading && player.error == null) {
            DanmakuOverlay(
                player,
                danmakuItems,
                topInsetPx = if (danmakuTopInsetPx > 0f) danmakuTopInsetPx + 5f else null
            )
        }
        if (isCurrent && showOverlay) {
            if (player.loading && !player.playing) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Accent)
            } else if (player.error != null) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(player.error ?: "加载失败", color = Color.White, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    PillButton("重试") { onRetry() }
                }
            }
        }
        // 暂停按钮始终位于实际视频画布中心，并随画布缩放/移动（包括评论面板缩放与横竖屏裁切）
        if (isCurrent && !player.loading && player.error == null && !player.playing &&
            viewWidth > 0 && viewHeight > 0
        ) {
            val btnDensity = LocalDensity.current
            val vw = viewWidth.toFloat()
            val vh = viewHeight.toFloat()
            val aspect = player.currentVideoRatio() ?: (9f / 16f)
            val containerAspect = vw / vh
            val forceFillX = aspect >= 1.666f
            val cropLoss = 1f - containerAspect / aspect
            val threshold = if (aspect < 1f) 0.30f else 0.17f
            val fillHeight = !forceFillX && aspect >= containerAspect && cropLoss <= threshold
            val shiftFraction = if (horizontalTopCanvas) -0.10f else 0.12f
            val dispW: Float
            val dispH: Float
            val shiftYPx: Float
            if (fillHeight) {
                dispW = vw
                dispH = vh
                shiftYPx = 0f
            } else {
                val fit = minOf(vw / aspect, vh)
                dispW = aspect * fit
                dispH = fit
                shiftYPx = if (aspect > 1.05f) -vh * shiftFraction else 0f
            }
            val buttonDp = (minOf(dispW, dispH) / btnDensity.density * 0.32f)
                .coerceIn(52f, 121f)
            val offsetY = with(btnDensity) { shiftYPx.toDp() }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = offsetY)
                    .size(buttonDp.dp)
                    .clip(CircleShape)
                    .background(if (playBtnLight) Color(0xCC2A2A2E) else Color(0xE6F2F2F2)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "▶",
                    color = if (playBtnLight) Color.White else Color(0xFF1B1B1E),
                    fontSize = (buttonDp * 53f / 121f).sp
                )
            }
        }
        val overlayDetail = player.currentDetail?.takeIf { it.series.id == series.id } ?: player.cachedDetail(series.id)
        var likeCount by remember(series.id) { mutableStateOf(0L) }
        var favoriteCount by remember(series.id) { mutableStateOf(0L) }
        LaunchedEffect(series.id, overlayDetail?.likeCount) { likeCount = overlayDetail?.likeCount ?: 0L }
        LaunchedEffect(series.id, overlayDetail?.favoriteCount) { favoriteCount = overlayDetail?.favoriteCount ?: 0L }
        if (showOverlay) {
            // 右下角竖排操作按钮（参考官包样式）：播放 / 评论 / 收藏 / 点赞
            val fav = LocalStore.isFavorite(series.id)
            val liked = series.id in AccountManager.likedIds
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 8.dp, bottom = 112.dp)
                    .zIndex(2f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FeedActionButton("播放", onClick = onOpenPlay) { PlayActionIcon() }
                FeedActionButton(if (commentCount > 0) formatCount(commentCount) else "无评论", onClick = onOpenComments) { CommentActionIcon() }
                FeedActionButton(if (favoriteCount > 0) formatCount(favoriteCount) else "收藏", onClick = {
                    if (!AccountManager.signedIn) {
                        Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                    } else {
                        val target = !fav
                        LocalStore.toggleFavorite(series)
                        favoriteCount = (favoriteCount + if (target) 1L else -1L).coerceAtLeast(0L)
                        AccountManager.onFavoriteChanged(series, target)
                    }
                }) { FavoriteActionIcon(fav) }
                FeedActionButton(if (likeCount > 0) formatCount(likeCount) else "点赞", onClick = {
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
                }) { LikeActionIcon(liked) }
            }
            // 底部信息与操作
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 64.dp, bottom = 104.dp, top = 80.dp)
            ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isCurrent && player.danmakuEnabled && !danmakuComposing) {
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
                if (novelBook != null || novelBookId != null) {
                    FeedActionButton("原著", onClick = {
                        if (TomatoAccountManager.signedIn) {
                            val book = novelBook
                            if (book != null) {
                                onOpenNovel(book)
                            } else {
                                novelResolveTick++
                            }
                        } else {
                            Toast.makeText(context, "请先登录番茄账号", Toast.LENGTH_SHORT).show()
                        }
                    }) { NovelActionIcon() }
                    Spacer(Modifier.height(2.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).clickable { onOpenPlay() }) {
                        val d = player.currentDetail
                        val epText = if (isCurrent && player.currentSeries?.id == series.id && d != null) {
                            "第 ${player.currentEpisodeIndex + 1} 集 / 共 ${d.episodes.size} 集"
                        } else if (series.tags.isNotBlank()) series.tags else "短剧"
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
                if (series.description.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xE6FFFFFF))
                            .clickable { descExpanded = !descExpanded }
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    ) {
                        Text(
                            series.description,
                            color = Color(0xFF14161D),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            maxLines = if (descExpanded) Int.MAX_VALUE else 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            }
        }
        if (isCurrent && showOverlay) {
            val maxValue = if (player.durationMs > 0L) player.durationMs.toFloat() else 1f
            val currentValue = if (dragging) dragValue.coerceIn(0f, maxValue) else player.positionMs.toFloat().coerceIn(0f, maxValue)
            val fraction = if (maxValue > 0f) (currentValue / maxValue).coerceIn(0f, 1f) else 0f
            if (dragging && (currentThumbs != null || seekThumb != null)) {
                val aspect = currentThumbs?.let {
                    it.imgXSize.toFloat() / it.imgYSize.coerceAtLeast(1).toFloat()
                } ?: (9f / 16f)
                val previewH = 150.dp
                val previewW = (previewH * aspect).coerceIn(80.dp, 140.dp)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 108.dp)
                        .width(previewW)
                        .zIndex(3f),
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
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 86.dp)
                    .height(34.dp)
                    .zIndex(2f)
                    .pointerInput(series.id, isCurrent, showOverlay) {
                        if (!isCurrent || !showOverlay) return@pointerInput
                        detectDragGestures(
                            onDragStart = { pos ->
                                val max = player.durationMs.coerceAtLeast(1L).toFloat()
                                dragging = true
                                dragValue = (pos.x / size.width.coerceAtLeast(1) * max).coerceIn(0f, max)
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val max = player.durationMs.coerceAtLeast(1L).toFloat()
                                dragValue = (change.position.x / size.width.coerceAtLeast(1) * max).coerceIn(0f, max)
                            },
                            onDragEnd = {
                                dragging = false
                                player.seekTo(dragValue.toLong())
                            },
                            onDragCancel = { dragging = false }
                        )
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
                    if (dragging) {
                        val cx = progressW.coerceIn(0f, size.width)
                        val cy = top + barH / 2f
                        drawCircle(Color(0x44FFFFFF), radius = 12.dp.toPx(), center = Offset(cx, cy))
                        drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(cx, cy))
                    }
                }
            }
        }
        if (isCurrent && danmakuComposing) {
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
                    .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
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
                            val currentSeries = player.currentSeries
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
    if (showTomatoLogin) {
        TomatoLoginDialog(
            onDismiss = { showTomatoLogin = false },
            onSuccess = { novelResolveTick++ },
        )
    }
}

@Composable
internal fun FeedActionButton(
    label: String,
    onClick: () -> Unit,
    scale: Float = 1f,
    icon: @Composable () -> Unit,
) {
    val d = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(d.density * scale, d.fontScale)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 3.dp, vertical = 2.dp)
        ) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.height(1.dp))
            Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun PlayActionIcon() {
    Canvas(Modifier.size(32.dp)) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.30f, h * 0.18f)
            lineTo(w * 0.82f, h * 0.50f)
            lineTo(w * 0.30f, h * 0.82f)
            close()
        }
        drawPath(p, Color.White)
    }
}

@Composable
internal fun NovelActionIcon(iconSize: androidx.compose.ui.unit.Dp = 32.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.075f, join = StrokeJoin.Round, cap = StrokeCap.Round)
        val left = Path().apply {
            moveTo(w * 0.50f, h * 0.26f)
            lineTo(w * 0.16f, h * 0.18f)
            lineTo(w * 0.10f, h * 0.22f)
            lineTo(w * 0.10f, h * 0.76f)
            lineTo(w * 0.16f, h * 0.80f)
            lineTo(w * 0.50f, h * 0.88f)
            close()
        }
        val right = Path().apply {
            moveTo(w * 0.50f, h * 0.26f)
            lineTo(w * 0.84f, h * 0.18f)
            lineTo(w * 0.90f, h * 0.22f)
            lineTo(w * 0.90f, h * 0.76f)
            lineTo(w * 0.84f, h * 0.80f)
            lineTo(w * 0.50f, h * 0.88f)
            close()
        }
        drawPath(left, Color.White)
        drawPath(right, Color.White)
        drawLine(Color(0xFF151821), Offset(w * 0.50f, h * 0.25f), Offset(w * 0.50f, h * 0.90f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
    }
}

@Composable
internal fun CommentActionIcon() {
    Canvas(Modifier.size(34.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.07f, h * 0.10f),
            size = Size(w * 0.86f, h * 0.64f),
            cornerRadius = CornerRadius(w * 0.28f, w * 0.28f)
        )
        val tail = Path().apply {
            moveTo(w * 0.28f, h * 0.66f)
            lineTo(w * 0.18f, h * 0.92f)
            lineTo(w * 0.46f, h * 0.70f)
            close()
        }
        drawPath(tail, Color.White)
        val dot = Color(0xFF151821)
        drawCircle(dot, radius = w * 0.06f, center = Offset(w * 0.32f, h * 0.42f))
        drawCircle(dot, radius = w * 0.06f, center = Offset(w * 0.50f, h * 0.42f))
        drawCircle(dot, radius = w * 0.06f, center = Offset(w * 0.68f, h * 0.42f))
    }
}

internal fun starOutlinePath(w: Float, h: Float): Path {
    val cx = w * 0.5f
    val cy = h * 0.5f
    val outer = minOf(w, h) * 0.48f
    val inner = outer * 0.42f
    return Path().apply {
        for (i in 0 until 10) {
            val angle = (-90.0 + i * 36.0) * Math.PI / 180.0
            val radius = if (i % 2 == 0) outer else inner
            val x = cx + (radius * Math.cos(angle)).toFloat()
            val y = cy + (radius * Math.sin(angle)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

internal fun heartOutlinePath(w: Float, h: Float): Path = Path().apply {
    moveTo(w * 0.50f, h * 0.86f)
    cubicTo(w * 0.10f, h * 0.58f, w * 0.06f, h * 0.34f, w * 0.22f, h * 0.20f)
    cubicTo(w * 0.34f, h * 0.10f, w * 0.46f, h * 0.16f, w * 0.50f, h * 0.28f)
    cubicTo(w * 0.54f, h * 0.16f, w * 0.66f, h * 0.10f, w * 0.78f, h * 0.20f)
    cubicTo(w * 0.94f, h * 0.34f, w * 0.90f, h * 0.58f, w * 0.50f, h * 0.86f)
    close()
}

@Composable
internal fun FavoriteActionIcon(filled: Boolean, iconSize: Dp = 34.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val p = starOutlinePath(w, h)
        if (filled) {
            drawPath(p, Color(0xFFFFC107))
        } else {
            drawPath(p, Color.White, style = Stroke(width = w * 0.075f, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun LikeActionIcon(filled: Boolean, iconSize: Dp = 34.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val p = heartOutlinePath(w, h)
        if (filled) {
            drawPath(p, Color(0xFFFF3B30))
        } else {
            drawPath(p, Color.White, style = Stroke(width = w * 0.075f, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun PillButton(
    text: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (leading != null) leading()
            Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ActionChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xAA000000))
            .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(text, color = Color.White, fontSize = 12.sp)
    }
}




@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReservationHomeTabPage(
    onTabChanged: (FeedTab) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenReservation: (Series) -> Unit,
    modifier: Modifier = Modifier,
) {
    val signedIn = AccountManager.signedIn
    val online = LocalStore.reservations.filter { isOnlineReservedEntry(it) }
    val refreshing = AccountManager.reservationsRefreshing
    val scope = rememberCoroutineScope()
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val showBackToTop by remember {
        derivedStateOf { online.isNotEmpty() && gridState.firstVisibleItemIndex >= 10 }
    }
    val refreshAction = {
        if (AccountManager.signedIn && !AccountManager.reservationsRefreshing) {
            AccountManager.refreshReservations()
        }
    }
    Box(modifier = modifier.fillMaxSize().background(AppBg)) {
        Row(
            modifier = Modifier
                .zIndex(2f)
                .align(Alignment.TopCenter)
                .padding(top = 47.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FeedTab.entries.forEach { item ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xCC4A4A4E))
                        .clickable { onTabChanged(item) }
                        .padding(horizontal = 18.dp, vertical = 7.dp)
                ) {
                    Text(item.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White)
                    .padding(horizontal = 18.dp, vertical = 7.dp)
            ) {
                Text("预约", color = Color(0xFF14161D), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(
            modifier = Modifier
                .zIndex(2f)
                .align(Alignment.TopEnd)
                .padding(top = 44.dp, end = 14.dp)
                .size(40.dp)
                .clickable(onClick = onOpenSearch),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = "搜索",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }
        when {
            !signedIn -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("请先登录", color = TextSub, fontSize = 15.sp)
            }
            else -> AppPullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = refreshAction,
                indicatorTopPadding = 90.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .then(rememberUpSwipeRefreshModifier(refreshing, refreshAction))
            ) {
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 100.dp, bottom = 84.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(online, key = { it.series.id }) { entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardBg)
                                    .clickable { onOpenReservation(entry.series) }
                            ) {
                                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF1F2230))) {
                                    AsyncImage(
                                        model = entry.series.cover,
                                        contentDescription = entry.series.title,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Column(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp, vertical = 4.dp)) {
                                    Text(
                                        entry.series.title,
                                        color = TextMain,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        "已上线",
                                        color = Color(0xFFFFE14D),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (online.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(top = 100.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("暂时没有已上线", color = TextSub, fontSize = 15.sp)
                        }
                    }
                    BackToTopFloatingButton(
                        visible = showBackToTop,
                        modifier = Modifier
                            .zIndex(2f)
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 100.dp),
                        onClick = { scope.launch { gridState.animateScrollToItem(0) } }
                    )
                }
            }
        }
    }
}

private fun isOnlineReservedEntry(entry: SavedDrama): Boolean =
    entry.reservationItemId.isNotBlank() ||
        (!entry.series.id.startsWith("reservation:") && entry.series.badge != "待上线")
