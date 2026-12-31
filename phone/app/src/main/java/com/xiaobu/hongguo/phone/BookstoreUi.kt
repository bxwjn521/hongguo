package com.xiaobu.hongguo.phone

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguotv.core.TomatoBook
import com.hongguotv.core.TomatoCategoryAtom
import com.hongguotv.core.TomatoCategoryCell
import com.hongguotv.core.TomatoCategorySelectorRow
import com.hongguotv.core.TomatoCategoryTab
import com.hongguotv.core.TomatoCategoryTabData
import com.hongguotv.core.TomatoCategoryVideo
import com.hongguotv.core.TomatoRankVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BookstoreBg = AppBg
private val BookstoreCard = CardBg
private val BookstoreInk = TextMain
private val BookstoreSub = TextSub
private val BookstoreMuted = TextDim
private val BookstoreAccent = Accent

private val CategoryAccent = Color(0xFFFA7705)
private val CategoryBg = Color(0xFF0E0E0E)
private val CategorySidebarBg = Color(0xFF141414)
private val CategoryChipBg = Color(0xFF1C1C1C)

private val BookstoreTabs = listOf("推荐榜", "漫剧榜", "改编榜", "完本榜", "巅峰榜", "新书榜", "短篇榜")

private fun mergeBooks(vararg lists: List<TomatoBook>): List<TomatoBook> {
    val out = mutableListOf<TomatoBook>()
    val seen = mutableSetOf<String>()
    lists.forEach { list ->
        list.forEach { b ->
            if (seen.add(b.id)) out += b
        }
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TomatoBookstoreScreen(onOpenHongguoSeries: (String, String, String) -> Unit = { _, _, _ -> }) {
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val preload = remember { TomatoAccountManager.cachedBookstorePreload() }
    var loading by remember { mutableStateOf(preload == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var homeSections by remember { mutableStateOf(preload?.homeSections ?: emptyMap()) }
    var extraSections by remember { mutableStateOf(preload?.extraSections ?: emptyMap()) }
    var peakBooks by remember { mutableStateOf(preload?.peakBooks ?: emptyList()) }
    var dramaVideos by remember { mutableStateOf(preload?.dramaVideos ?: emptyList()) }
    var categories by remember { mutableStateOf(preload?.categories ?: emptyList()) }
    var feedCellId by remember { mutableStateOf(preload?.feedCellId.orEmpty()) }
    var feedBooks by remember { mutableStateOf(preload?.feedPage?.books ?: emptyList()) }
    var feedHasMore by remember {
        mutableStateOf(
            preload?.let { it.feedPage.hasMore && it.feedPage.books.isNotEmpty() } ?: true
        )
    }
    var feedNextOffset by remember { mutableIntStateOf(preload?.feedPage?.nextOffset ?: 0) }
    var feedSessionId by remember { mutableStateOf(preload?.feedPage?.sessionId.orEmpty()) }
    var feedLoading by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var categoryTab by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableIntStateOf(0) } // 0 主页面 1 搜索 2 全部榜单 3 分类 4 分类落地页
    DisposableEffect(overlay) {
        MainBottomNavState.hidden = overlay == 2 || overlay == 3 || overlay == 4
        onDispose { MainBottomNavState.hidden = false }
    }
    var allRankTab by remember { mutableIntStateOf(0) }
    var searchText by remember { mutableStateOf("") }
    var searchSubmitted by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<TomatoBook>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchReturnOverlay by remember { mutableIntStateOf(0) }
    var categoryTabs by remember { mutableStateOf<List<TomatoCategoryTab>>(emptyList()) }
    var categoryTabId by remember { mutableIntStateOf(-1) }
    var categoryTabData by remember { mutableStateOf<TomatoCategoryTabData?>(null) }
    var categoryCells by remember { mutableStateOf<List<TomatoCategoryCell>>(emptyList()) }
    var categoryCache by remember { mutableStateOf<Map<Int, TomatoCategoryTabData>>(emptyMap()) }
    var categoryFrontLoading by remember { mutableStateOf(false) }
    var categoryFrontError by remember { mutableStateOf<String?>(null) }
    var categoryFrontSeq by remember { mutableIntStateOf(0) }
    var categorySelectedIndex by remember { mutableIntStateOf(0) }
    val categoryListState = rememberLazyListState()
    var landingCategory by remember { mutableStateOf<TomatoCategoryAtom?>(null) }
    var landingCategoryType by remember { mutableIntStateOf(0) }
    var landingDesc by remember { mutableStateOf("") }
    var landingSelectors by remember { mutableStateOf<List<TomatoCategorySelectorRow>>(emptyList()) }
    var landingSelected by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var landingBooks by remember { mutableStateOf<List<TomatoBook>>(emptyList()) }
    var landingVideos by remember { mutableStateOf<List<TomatoCategoryVideo>>(emptyList()) }
    var landingHasMore by remember { mutableStateOf(false) }
    var landingOffset by remember { mutableIntStateOf(0) }
    var landingLoading by remember { mutableStateOf(false) }
    var landingLoadingMore by remember { mutableStateOf(false) }
    var landingError by remember { mutableStateOf<String?>(null) }
    var landingSeq by remember { mutableIntStateOf(0) }
    var landingFilterDirty by remember { mutableStateOf(false) }
    val landingListState = rememberLazyListState()
    val landingGridState = rememberLazyGridState()
    var rankCategory by remember { mutableStateOf("小说") }
    var rankType by remember { mutableStateOf("推荐榜") }
    var rankChannel by remember { mutableStateOf("总榜") }
    var rankBoards by remember { mutableStateOf<List<com.hongguotv.core.TomatoRankBoard>>(emptyList()) }
    var rankAlgo by remember { mutableIntStateOf(0) }
    var rankApiBooks by remember { mutableStateOf<List<TomatoBook>>(emptyList()) }
    var rankApiVideos by remember { mutableStateOf<List<TomatoRankVideo>>(emptyList()) }
    var rankApiLoading by remember { mutableStateOf(false) }
    var rankLoadingMore by remember { mutableStateOf(false) }
    var rankApiHasMore by remember { mutableStateOf(false) }
    var rankApiNextOffset by remember { mutableIntStateOf(0) }
    var rankApiSession by remember { mutableStateOf("") }
    var rankAlias by remember { mutableStateOf("") }
    var rankExtraBooks by remember { mutableStateOf<List<TomatoBook>>(emptyList()) }
    var rankFeedOffset by remember { mutableIntStateOf(0) }
    var rankFeedSession by remember { mutableStateOf("") }
    var rankFeedLoading by remember { mutableStateOf(false) }
    var rankFeedHasMore by remember { mutableStateOf(true) }
    var readerBook by remember { mutableStateOf<TomatoBook?>(null) }
    var showBackTop by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshSeq by remember { mutableIntStateOf(0) }
    var refreshPool by remember { mutableStateOf<List<TomatoBook>>(emptyList()) }

    fun loadFeedMore(reset: Boolean = false) {
        if (feedLoading || (!reset && !feedHasMore)) return
        scope.launch {
            feedLoading = true
            val offset = if (reset) 0 else feedNextOffset
            val reqSession = if (reset) "" else feedSessionId
            val page =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.bookstoreFeedPage(feedCellId, offset, reqSession) }.getOrNull()
                }
            if (page != null) {
                feedBooks =
                    if (reset) page.books
                    else (feedBooks + page.books).distinctBy { it.id }
                feedHasMore = page.hasMore && page.books.isNotEmpty()
                feedNextOffset = if (page.nextOffset > offset) page.nextOffset else offset + page.books.size
                if (page.sessionId.isNotBlank()) feedSessionId = page.sessionId
            } else if (!reset && offset == 0) {
                feedHasMore = false
            }
            feedLoading = false
        }
    }

    fun refreshAll() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            val page =
                withContext(Dispatchers.IO) {
                    runCatching {
                        TomatoAccountManager.bookstoreFeedPage(feedCellId.ifBlank { "6771300653491814414" }, 0, "")
                    }.getOrNull()
                }
            if (page != null && page.books.isNotEmpty()) {
                refreshPool = page.books
                feedBooks = page.books
                feedHasMore = page.hasMore
                feedNextOffset = if (page.nextOffset > 0) page.nextOffset else page.books.size
                feedSessionId = page.sessionId
                refreshSeq++
            }
            refreshing = false
        }
    }

    LaunchedEffect(reloadTick) {
        if (!TomatoAccountManager.signedIn) {
            loading = false
            error = "请先登录番茄账号"
            return@LaunchedEffect
        }
        val hasContent =
            homeSections.isNotEmpty() || extraSections.isNotEmpty() || peakBooks.isNotEmpty() ||
                dramaVideos.isNotEmpty() || feedBooks.isNotEmpty()
        if (!hasContent) loading = true
        error = null
        val result =
            withContext(Dispatchers.IO) {
                runCatching {
                    coroutineScope {
                        val home = async { runCatching { TomatoAccountManager.bookstoreHomeSections() }.getOrDefault(emptyMap()) }
                        val extra = async { runCatching { TomatoAccountManager.bookstoreExtraSections() }.getOrDefault(emptyMap()) }
                        val peak = async { runCatching { TomatoAccountManager.bookstorePeakBooks() }.getOrDefault(emptyList()) }
                        val drama = async { runCatching { TomatoAccountManager.bookstoreDramaVideos() }.getOrDefault(emptyList()) }
                        val cats = async { runCatching { TomatoAccountManager.bookstoreCategories() }.getOrDefault(emptyList()) }
                        val cellId = async { runCatching { TomatoAccountManager.bookstoreFeedCellId() }.getOrDefault("") }
                        Bundle5(home.await(), extra.await(), peak.await(), drama.await(), cats.await(), cellId.await())
                    }
                }
            }
        result.onSuccess { b ->
            homeSections = b.a
            extraSections = b.b
            peakBooks = b.c
            dramaVideos = b.d
            categories = b.e
            feedCellId = b.f.ifBlank { "6771300653491814414" }
            loading = false
            // 启动预加载已拿到推荐流首页时直接展示，不重复请求第一页。
            if (feedBooks.isEmpty()) loadFeedMore(reset = true)
        }.onFailure {
            loading = false
            if (!hasContent) error = it.message ?: "书城加载失败"
        }
    }

    // 下滑接近底部时加载推荐信息流下一页（持续监听，追加数据后仍能继续触发）
    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            Triple(info.visibleItemsInfo.lastOrNull()?.index ?: -1, info.totalItemsCount, overlay)
        }.collect { (last, total, ov) ->
            if (ov == 0 && total > 0 && !refreshing && last >= total - 8) {
                loadFeedMore()
            }
        }
    }
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex }
            .collect { idx -> showBackTop = idx >= 6 }
    }

    fun rankBooksFor(name: String): List<TomatoBook> {
        fun rotate(list: List<TomatoBook>): List<TomatoBook> {
            if (list.isEmpty()) return list
            val shift = (refreshSeq * 3 + name.hashCode().let { if (it < 0) -it else it }) % list.size
            return list.drop(shift) + list.take(shift)
        }
        // 只使用原包（番茄书城/榜单）下发的榜单数据，不再把无关推荐区块混进榜单。
        val source =
            when (name) {
                "推荐榜" -> homeSections["推荐榜"].orEmpty()
                "改编榜" -> extraSections["重磅推荐"].orEmpty()
                "完本榜" -> homeSections["完本榜"].orEmpty()
                "巅峰榜" -> peakBooks
                "新书榜" -> homeSections["黑马榜"].orEmpty()
                "短篇榜" -> extraSections["小编最爱"].orEmpty()
                "番茄榜" -> homeSections["番茄榜"].orEmpty()
                "黑马榜" -> homeSections["黑马榜"].orEmpty()
                "书友榜" -> homeSections["番茄榜"].orEmpty()
                "追更榜" -> homeSections["推荐榜"].orEmpty()
                "书荒榜" -> extraSections["书荒加油站"].orEmpty()
                "礼物榜" -> extraSections["人气TOP10"].orEmpty()
                "阅读榜" -> homeSections["完本榜"].orEmpty()
                "作者榜" -> extraSections["重磅推荐"].orEmpty()
                else -> homeSections[name].orEmpty()
            }
        // 榜单数据优先取原包对应榜单，不足 16 个时只用原包其他榜单补齐，保持两列八排 16 个并排。
        val officialRankPool =
            mergeBooks(
                rotate(homeSections["推荐榜"].orEmpty()),
                rotate(homeSections["完本榜"].orEmpty()),
                rotate(homeSections["番茄榜"].orEmpty()),
                rotate(homeSections["黑马榜"].orEmpty()),
                rotate(peakBooks),
                rotate(extraSections["重磅推荐"].orEmpty()),
                rotate(extraSections["小编最爱"].orEmpty()),
            )
        return mergeBooks(rotate(source), officialRankPool).take(16)
    }

    fun openSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        searchSubmitted = q
        searchLoading = true
        searchError = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.searchBooks(q, 0) } }
            r.onSuccess { searchResults = it }
                .onFailure {
                    searchResults = emptyList()
                    searchError = it.message ?: "搜索失败"
                }
            searchLoading = false
        }
    }

    fun loadCategoryTab(tabId: Int, force: Boolean = false) {
        if (!force) {
            val cached = categoryCache[tabId]
            if (cached != null) {
                categoryTabId = tabId
                categoryTabData = cached
                categoryCells = cached.cells
                categorySelectedIndex = 0
                categoryFrontError = null
                categoryFrontLoading = false
                scope.launch { categoryListState.scrollToItem(0) }
                return
            }
        }
        categoryFrontSeq++
        val seq = categoryFrontSeq
        categoryTabId = tabId
        categoryFrontLoading = true
        categoryFrontError = null
        categoryCells = emptyList()
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.categoryFrontPage(tabId) } }
            if (seq != categoryFrontSeq) return@launch
            r.onSuccess { page ->
                val visibleTabIds = listOf(1, 0, 6) // 只保留：男生、女生、短剧
                val visibleTabs =
                    page.tabs.filter { it.id in visibleTabIds }.sortedBy { visibleTabIds.indexOf(it.id) }
                if (visibleTabs.isNotEmpty()) {
                    categoryTabs = visibleTabs
                } else if (categoryTabs.isEmpty()) {
                    categoryTabs = listOf(TomatoCategoryTab(1, "男生"), TomatoCategoryTab(0, "女生"), TomatoCategoryTab(6, "短剧"))
                }
                val data = page.tabData
                if (data != null) {
                    val resolvedId = if (tabId < 0) data.tabId else tabId
                    val normalized = if (data.tabId == resolvedId) data else data.copy(tabId = resolvedId)
                    categoryCache = categoryCache + (resolvedId to normalized)
                    categoryTabId = resolvedId
                    categoryTabData = normalized
                    categoryCells = normalized.cells
                    categorySelectedIndex = 0
                    scope.launch { categoryListState.scrollToItem(0) }
                } else {
                    categoryFrontError = "分类数据为空"
                }
                categoryFrontLoading = false
            }.onFailure {
                categoryFrontError = it.message ?: "分类加载失败"
                categoryFrontLoading = false
            }
        }
    }

    fun openCategoryLanding(atom: TomatoCategoryAtom, categoryType: Int) {
        landingCategory = atom
        landingCategoryType = categoryType
        landingDesc = ""
        landingSelectors = emptyList()
        landingSelected = emptyMap()
        landingBooks = emptyList()
        landingVideos = emptyList()
        landingHasMore = false
        landingOffset = 0
        landingError = null
        landingLoadingMore = false
        landingFilterDirty = false
        overlay = 4
        landingSeq++
        val seq = landingSeq
        landingLoading = true
        scope.launch {
            val r =
                withContext(Dispatchers.IO) {
                    runCatching {
                        TomatoAccountManager.categoryLandingPage(
                            categoryId = atom.categoryId,
                            genreType = atom.genreType,
                            queryGender = atom.queryGender,
                            categoryType = categoryType,
                            selectedItems = null,
                            offset = 0,
                            clientReqType = 3,
                        )
                    }
                }
            if (seq != landingSeq) return@launch
            r.onSuccess { page ->
                landingDesc = page.categoryDesc
                landingSelectors = page.selectors
                landingSelected =
                    page.selectors.associate { row ->
                        row.rowName to (row.items.firstOrNull { it.defaultSelected }?.id ?: row.items.firstOrNull()?.id.orEmpty())
                    }
                landingBooks = page.books
                landingVideos = page.videos
                landingHasMore = page.hasMore && (page.books.isNotEmpty() || page.videos.isNotEmpty())
                landingOffset = page.nextOffset
                landingLoading = false
                scope.launch { landingListState.scrollToItem(0) }
                scope.launch { landingGridState.scrollToItem(0) }
            }.onFailure {
                landingError = it.message ?: "分类加载失败"
                landingLoading = false
            }
        }
    }

    fun selectLandingOption(rowName: String, itemId: String) {
        val updated = landingSelected + (rowName to itemId)
        landingSelected = updated
        landingFilterDirty = true
        val atom = landingCategory ?: return
        val selectedItems = updated.values.filter { it.isNotBlank() }.joinToString(",").takeIf { it.isNotBlank() }
        landingSeq++
        val seq = landingSeq
        landingLoading = true
        landingError = null
        landingBooks = emptyList()
        landingVideos = emptyList()
        landingHasMore = false
        landingOffset = 0
        scope.launch {
            val r =
                withContext(Dispatchers.IO) {
                    runCatching {
                        TomatoAccountManager.categoryLandingPage(
                            categoryId = atom.categoryId,
                            genreType = atom.genreType,
                            queryGender = atom.queryGender,
                            categoryType = landingCategoryType,
                            selectedItems = selectedItems,
                            offset = 0,
                            clientReqType = 4,
                        )
                    }
                }
            if (seq != landingSeq) return@launch
            r.onSuccess { page ->
                landingDesc = page.categoryDesc.ifBlank { landingDesc }
                if (page.selectors.isNotEmpty()) landingSelectors = page.selectors
                landingBooks = page.books
                landingVideos = page.videos
                landingHasMore = page.hasMore && (page.books.isNotEmpty() || page.videos.isNotEmpty())
                landingOffset = page.nextOffset
                landingLoading = false
                scope.launch { landingListState.scrollToItem(0) }
                scope.launch { landingGridState.scrollToItem(0) }
            }.onFailure {
                landingError = it.message ?: "分类加载失败"
                landingLoading = false
            }
        }
    }

    fun loadLandingMore() {
        if (landingLoading || landingLoadingMore || !landingHasMore) return
        val atom = landingCategory ?: return
        val selectedItems =
            if (landingFilterDirty) {
                landingSelected.values.filter { it.isNotBlank() }.joinToString(",").takeIf { it.isNotBlank() }
            } else {
                null
            }
        val offset = landingOffset
        val seq = landingSeq
        landingLoadingMore = true
        scope.launch {
            val r =
                withContext(Dispatchers.IO) {
                    runCatching {
                        TomatoAccountManager.categoryLandingPage(
                            categoryId = atom.categoryId,
                            genreType = atom.genreType,
                            queryGender = atom.queryGender,
                            categoryType = landingCategoryType,
                            selectedItems = selectedItems,
                            offset = offset,
                            clientReqType = 2,
                        )
                    }
                }
            if (seq != landingSeq) {
                landingLoadingMore = false
                return@launch
            }
            r.onSuccess { page ->
                landingBooks = (landingBooks + page.books).distinctBy { it.id }
                landingVideos =
                    (landingVideos + page.videos)
                        .distinctBy { it.seriesId.ifBlank { it.vid } }
                landingHasMore = page.hasMore && (page.books.isNotEmpty() || page.videos.isNotEmpty())
                landingOffset =
                    if (page.nextOffset > offset) page.nextOffset
                    else offset + maxOf(page.books.size, page.videos.size)
            }.onFailure {
                landingHasMore = false
            }
            landingLoadingMore = false
        }
    }

    fun loadRankMoreMore() {
        if (rankFeedLoading || !rankFeedHasMore) return
        scope.launch {
            rankFeedLoading = true
            val page =
                withContext(Dispatchers.IO) {
                    runCatching {
                        TomatoAccountManager.bookstoreFeedPage(
                            feedCellId.ifBlank { "6771300653491814414" },
                            rankFeedOffset,
                            rankFeedSession,
                        )
                    }.getOrNull()
                }
            if (page != null) {
                rankExtraBooks = (rankExtraBooks + page.books).distinctBy { it.id }
                rankFeedOffset = if (page.nextOffset > rankFeedOffset) page.nextOffset else rankFeedOffset + page.books.size
                if (page.sessionId.isNotBlank()) rankFeedSession = page.sessionId
                rankFeedHasMore = page.hasMore && page.books.isNotEmpty()
            } else {
                rankFeedHasMore = false
            }
            rankFeedLoading = false
        }
    }

    Box(Modifier.fillMaxSize().background(BookstoreBg)) {
        when (overlay) {
            1 -> {
                // 搜索页
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("‹ 返回", color = BookstoreInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable { overlay = searchReturnOverlay }.padding(horizontal = 8.dp, vertical = 6.dp))
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(999.dp)).background(BookstoreCard).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (searchText.isEmpty()) Text("搜索书名、作者", color = BookstoreMuted, fontSize = 14.sp)
                            BasicTextField(
                                value = searchText,
                                onValueChange = { searchText = it.take(60) },
                                singleLine = true,
                                textStyle = TextStyle(color = BookstoreInk, fontSize = 14.sp),
                                cursorBrush = SolidColor(BookstoreAccent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("搜索", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(BookstoreAccent).clickable { openSearch(searchText) }.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                    when {
                        searchLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = BookstoreAccent, strokeWidth = 2.dp) }
                        searchError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(searchError ?: "搜索失败", color = BookstoreSub, fontSize = 14.sp) }
                        searchSubmitted.isBlank() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("输入关键词搜索番茄书籍", color = BookstoreMuted, fontSize = 13.sp) }
                        searchResults.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("没有找到相关书籍", color = BookstoreMuted, fontSize = 13.sp) }
                        else -> LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(searchResults, key = { _, b -> b.id }) { _, b ->
                                BookstoreBookCard(book = b, rank = -1, onClick = { readerBook = b })
                            }
                        }
                    }
                }
            }
            2 -> {
                // 榜单页：对齐官包书城排行榜落地接口与夜间模式配色
                val categoryTabs = listOf("小说", "漫剧", "短剧", "短篇")
                val tabTypeOf: (String) -> Int = { cat ->
                    when (cat) {
                        "短篇" -> 13
                        else -> 2
                    }
                }
                val novelNewRankNames = setOf("推荐榜", "完本榜", "新书榜", "书友榜", "追更榜", "黑马榜", "礼物榜", "阅读榜")
                val bookBoards =
                    listOf(
                        com.hongguotv.core.TomatoRankBoard(101, "推荐榜"),
                        com.hongguotv.core.TomatoRankBoard(100, "完本榜"),
                        com.hongguotv.core.TomatoRankBoard(108, "新书榜"),
                        com.hongguotv.core.TomatoRankBoard(207, "书友榜"),
                        com.hongguotv.core.TomatoRankBoard(109, "追更榜"),
                        com.hongguotv.core.TomatoRankBoard(102, "黑马榜"),
                        com.hongguotv.core.TomatoRankBoard(200, "巅峰榜"),
                        com.hongguotv.core.TomatoRankBoard(115, "书荒榜"),
                        com.hongguotv.core.TomatoRankBoard(188, "礼物榜"),
                        com.hongguotv.core.TomatoRankBoard(111, "阅读榜"),
                        com.hongguotv.core.TomatoRankBoard(101, "作者榜"),
                    )
                val dramaBoards =
                    listOf(
                        com.hongguotv.core.TomatoRankBoard(550, "推荐榜"),
                        com.hongguotv.core.TomatoRankBoard(552, "热播榜"),
                        com.hongguotv.core.TomatoRankBoard(553, "新剧榜"),
                        com.hongguotv.core.TomatoRankBoard(554, "热搜榜"),
                        com.hongguotv.core.TomatoRankBoard(555, "必看榜"),
                        com.hongguotv.core.TomatoRankBoard(556, "收藏榜"),
                        com.hongguotv.core.TomatoRankBoard(551, "改编榜"),
                    )
                val shortPlayBoards =
                    listOf(
                        com.hongguotv.core.TomatoRankBoard(503, "推荐榜"),
                        com.hongguotv.core.TomatoRankBoard(504, "热播榜"),
                        com.hongguotv.core.TomatoRankBoard(506, "新剧榜"),
                        com.hongguotv.core.TomatoRankBoard(507, "热搜榜"),
                        com.hongguotv.core.TomatoRankBoard(510, "必看榜"),
                        com.hongguotv.core.TomatoRankBoard(511, "收藏榜"),
                        com.hongguotv.core.TomatoRankBoard(509, "改编榜"),
                    )
                val shortStoryBoards =
                    listOf(
                        com.hongguotv.core.TomatoRankBoard(601, "短篇榜"),
                    )
                val rankListState = androidx.compose.foundation.lazy.rememberLazyListState()
                val collapse by remember {
                    derivedStateOf {
                        if (rankListState.firstVisibleItemIndex > 0) 1f
                        else (rankListState.firstVisibleItemScrollOffset / 150f).coerceIn(0f, 1f)
                    }
                }
                val statusBarTop = with(LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
                val navBottom = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
                val headerHeight = (154f - 106f * collapse).dp + statusBarTop
                val titleSize = (27f - 7f * collapse).sp
                val isVideoCategory = rankCategory == "漫剧" || rankCategory == "短剧"
                val coolTheme = rankCategory == "漫剧" && rankType in listOf("推荐榜", "新剧榜", "热搜榜")
                val themeGlow =
                    when {
                        coolTheme -> Color(0xFF173B35)
                        isVideoCategory -> Color(0xFF3E2517)
                        else -> Color(0xFF0E0E0E)
                    }
                val themeAccent =
                    when {
                        coolTheme -> Color(0xFF8FB3A5)
                        isVideoCategory -> Color(0xFFC5A174)
                        else -> Color(0xFF9E723E)
                    }
                val themeTitle =
                    when {
                        coolTheme -> Color(0xFFE6F0EC)
                        isVideoCategory -> Color(0xFFF4EBDD)
                        else -> Color(0xFFFFFFFF)
                    }
                val themeSubtitle =
                    when {
                        coolTheme -> Color(0xB3DDE8E3)
                        isVideoCategory -> Color(0xB3EEE3D2)
                        else -> Color(0x80FFFFFF)
                    }
                val headerTitle =
                    if (isVideoCategory && rankType.isNotBlank()) "${rankCategory}${rankType}"
                    else rankType.ifBlank { rankBoards.firstOrNull()?.name ?: rankCategory }
                val headerSubtitle =
                    rankAlias.ifBlank {
                        if (isVideoCategory && rankType == "推荐榜") "基于番茄观看量/互动及个人兴趣排序"
                        else
                        when (rankType) {
                            "推荐榜" -> "根据阅读热度排行"
                            "完本榜" -> "根据完本好评排行"
                            "新书榜" -> "根据新书热度排行"
                            "人气榜" -> "根据人气热度排行"
                            "巅峰榜" -> "番茄官方巅峰排行"
                            "改编榜" -> "根据改编热度排行"
                            "漫剧榜" -> "根据漫剧播放热度排行"
                            "短剧榜" -> "根据短剧播放热度排行"
                            "爆款榜" -> "根据爆款热度排行"
                            "年度榜" -> "年度好书排行"
                            "短篇榜" -> "根据实时阅读热度排行"
                            else -> "根据阅读热度排行"
                        }
                    }
                val displayVideos: List<TomatoRankVideo> = rankApiVideos
                val displayBooks: List<TomatoBook> = rankApiBooks
                val totalCount = if (displayVideos.isNotEmpty()) displayVideos.size else displayBooks.size

                val rankCache = remember { mutableMapOf<String, com.hongguotv.core.TomatoRankLandingPage>() }
                val lastBoardByCat = remember { mutableMapOf<String, String>() }
                var rankLoadSeq by remember { mutableIntStateOf(0) }
                var currentRankKey by remember { mutableStateOf("") }
                var rankLoadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

                fun rankKeyOf(cat: String, board: com.hongguotv.core.TomatoRankBoard) = "$cat|${board.name}|${board.algo}"

                fun applyRankPage(key: String, page: com.hongguotv.core.TomatoRankLandingPage, replace: Boolean, keepSession: Boolean = false) {
                    var appended = 0
                    if (replace) {
                        rankApiBooks = page.books
                        rankApiVideos = page.videos
                        rankApiSession = page.sessionId
                        rankAlias = page.cellAlias
                    } else {
                        val beforeBooks = rankApiBooks.size
                        val beforeVideos = rankApiVideos.size
                        rankApiBooks = (rankApiBooks + page.books).distinctBy { it.id }
                        rankApiVideos =
                            (rankApiVideos + page.videos)
                                .distinctBy { it.seriesId.ifBlank { it.vid } }
                        appended = (rankApiBooks.size - beforeBooks) + (rankApiVideos.size - beforeVideos)
                        if (!keepSession && page.sessionId.isNotBlank()) rankApiSession = page.sessionId
                        if (page.cellAlias.isNotBlank()) rankAlias = page.cellAlias
                    }
                    rankApiHasMore = if (replace) page.hasMore else page.hasMore && appended > 0
                    rankApiNextOffset = page.nextOffset
                    rankCache[key] =
                        page.copy(
                            books = rankApiBooks,
                            videos = rankApiVideos,
                            hasMore = rankApiHasMore,
                            nextOffset = rankApiNextOffset,
                            sessionId = rankApiSession,
                            cellAlias = rankAlias,
                        )
                }

                fun loadRankBoard(board: com.hongguotv.core.TomatoRankBoard, cat: String = rankCategory) {
                    val isNewRank = cat == "漫剧" || cat == "短剧" || cat == "短篇" || (cat == "小说" && board.name in novelNewRankNames)
                    val genreTab =
                        when (cat) {
                            "漫剧" -> 5
                            "短剧" -> 4
                            "小说" -> 2
                            "短篇" -> 7
                            else -> 0
                        }
                    val key = rankKeyOf(cat, board)
                    rankLoadSeq++
                    val seq = rankLoadSeq
                    currentRankKey = key
                    lastBoardByCat[cat] = board.name
                    rankType = board.name
                    rankAlgo = board.algo
                    rankAlias = ""
                    rankLoadJob?.cancel()
                    rankLoadingMore = false
                    val cached = rankCache[key]
                    if (cached != null) {
                        rankApiLoading = false
                        applyRankPage(key, cached, replace = true)
                        return
                    }
                    rankApiLoading = true
                    rankApiBooks = emptyList()
                    rankApiVideos = emptyList()
                    rankApiHasMore = false
                    rankApiNextOffset = 0
                    rankApiSession = ""
                    rankLoadJob =
                        scope.launch {
                            val page =
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        if (isNewRank) {
                                            TomatoAccountManager.rankLandingV1(
                                                genreTab = genreTab,
                                                algoType = board.algo,
                                                offset = 0,
                                                limit = 12,
                                            )
                                        } else {
                                            TomatoAccountManager.rankLanding(
                                                tabType = tabTypeOf(cat),
                                                algoType = board.algo,
                                                offset = 0,
                                                limit = 16,
                                                changeType = 4,
                                            )
                                        }
                                    }.getOrNull()
                                }
                            if (seq != rankLoadSeq || currentRankKey != key) return@launch
                            if (page != null) {
                                applyRankPage(key, page, replace = true)
                            } else {
                                rankApiBooks = emptyList()
                                rankApiVideos = emptyList()
                                rankApiHasMore = false
                            }
                            rankApiLoading = false
                        }
                }

                fun loadRankInit(cat: String) {
                    val boards =
                        when (cat) {
                            "小说" -> bookBoards
                            "漫剧" -> dramaBoards
                            "短剧" -> shortPlayBoards
                            "短篇" -> shortStoryBoards
                            else -> bookBoards
                        }
                    rankBoards = boards
                    val lastName = lastBoardByCat[cat]
                    val first = boards.firstOrNull { it.name == lastName } ?: boards.firstOrNull() ?: return
                    loadRankBoard(first, cat)
                }

                fun loadRankMoreMore() {
                    if (rankLoadingMore || rankApiLoading || !rankApiHasMore) return
                    val tab = tabTypeOf(rankCategory)
                    val cat = rankCategory
                    val boardName = rankType
                    val isNewRank = cat == "漫剧" || cat == "短剧" || cat == "短篇" || (cat == "小说" && boardName in novelNewRankNames)
                    val genreTab =
                        when (cat) {
                            "漫剧" -> 5
                            "短剧" -> 4
                            "小说" -> 2
                            "短篇" -> 7
                            else -> 0
                        }
                    val algo = rankAlgo
                    val offset = rankApiNextOffset
                    val sid = rankApiSession
                    val key = currentRankKey
                    val seq = rankLoadSeq
                    rankLoadingMore = true
                    scope.launch {
                        val page =
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    if (isNewRank) {
                                        TomatoAccountManager.rankLandingV1(
                                            genreTab = genreTab,
                                            algoType = algo,
                                            offset = offset,
                                            limit = 12,
                                            sessionId = sid,
                                        )
                                    } else {
                                        TomatoAccountManager.rankLanding(
                                            tabType = tab,
                                            algoType = algo,
                                            offset = offset,
                                            limit = 10,
                                            changeType = 0,
                                            sessionId = sid,
                                        )
                                    }
                                }.getOrNull()
                            }
                        if (key != currentRankKey || seq != rankLoadSeq) return@launch
                        if (page != null) {
                            applyRankPage(key, page, replace = false, keepSession = isNewRank)
                        } else {
                            rankApiHasMore = false
                        }
                        rankLoadingMore = false
                    }
                }

                LaunchedEffect(overlay, rankCategory) {
                    if (overlay == 2) loadRankInit(rankCategory)
                }
                LaunchedEffect(rankListState, rankAlgo, rankCategory, rankApiLoading) {
                    snapshotFlow {
                        val info = rankListState.layoutInfo
                        Triple(info.visibleItemsInfo.lastOrNull()?.index ?: -1, info.totalItemsCount, rankApiLoading)
                    }.collect { (last, total, apiLoading) ->
                        if (!apiLoading && rankApiHasMore && total > 0 && last >= total - 4) loadRankMoreMore()
                    }
                }

                Column(Modifier.fillMaxSize().background(Color(0xFF0B0B0B))) {
                    // 可收起头图（对齐官包榜单页主题背景）
                    Box(
                        Modifier.fillMaxWidth().height(headerHeight).clipToBounds(),
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(Color(0xFF0B0B0B))
                            if (themeGlow != Color(0xFF0E0E0E)) {
                                val glowRadius = size.width * 0.60f
                                val glowColors =
                                    listOf(
                                        themeGlow.copy(alpha = 0.95f),
                                        themeGlow.copy(alpha = 0.55f),
                                        themeGlow.copy(alpha = 0.18f),
                                        Color.Transparent,
                                    )
                                drawCircle(
                                    brush = Brush.radialGradient(colors = glowColors, center = Offset(size.width * 0.06f, size.height * 0.10f), radius = glowRadius),
                                    radius = glowRadius,
                                    center = Offset(size.width * 0.06f, size.height * 0.10f),
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(colors = glowColors, center = Offset(size.width * 0.94f, size.height * 0.12f), radius = glowRadius),
                                    radius = glowRadius,
                                    center = Offset(size.width * 0.94f, size.height * 0.12f),
                                )
                                drawRect(
                                    brush = Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF0B0B0B)), startY = size.height * 0.42f, endY = size.height),
                                )
                            }
                        }
                        Canvas(
                            Modifier.align(Alignment.TopStart).padding(start = 18.dp, top = statusBarTop + 10.dp).size(30.dp).clickable { overlay = 0 }.padding(3.dp),
                        ) {
                            val sw = 2.2.dp.toPx()
                            drawLine(Color.White, Offset(size.width * 0.75f, 0f), Offset(size.width * 0.25f, size.height * 0.5f), sw, cap = StrokeCap.Round)
                            drawLine(Color.White, Offset(size.width * 0.25f, size.height * 0.5f), Offset(size.width * 0.75f, size.height), sw, cap = StrokeCap.Round)
                        }
                        Column(
                            Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = statusBarTop + (36f - 20f * collapse).dp)
                                .graphicsLayer {
                                    alpha = (1f - collapse * 1.35f).coerceIn(0f, 1f)
                                    val sc = 1f - 0.12f * collapse
                                    scaleX = sc
                                    scaleY = sc
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BookstoreLaurel(left = true, color = themeAccent)
                                Spacer(Modifier.width(8.dp))
                                Text(headerTitle, color = themeTitle, fontSize = titleSize, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                BookstoreLaurel(left = false, color = themeAccent)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(headerSubtitle, color = themeSubtitle, fontSize = 12.sp)
                        }
                        // 顶部分类标签（位于头图底部）
                        Row(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = (16f + 44f * collapse).dp, end = 16.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(26.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            categoryTabs.forEach { name ->
                                val active = rankCategory == name
                                Box(
                                    Modifier.clickable {
                                        if (rankCategory != name) {
                                            rankCategory = name
                                            scope.launch { rankListState.scrollToItem(0) }
                                        }
                                    }.padding(vertical = 2.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        name,
                                        color = if (active) Color(0xFFFFFFFF) else Color(0xA6FFFFFF),
                                        fontSize = if (active) 20.sp else 18.sp,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Color(0xFF0E0E0E)),
                    ) {
                        // 左侧榜单栏（短篇官方无左侧榜单，直接全宽列表）
                        if (rankCategory != "短篇") {
                            Column(
                                Modifier.width(96.dp).fillMaxSize().background(Color(0xFF1C1C1C)).padding(top = 8.dp, bottom = navBottom + 12.dp),
                            ) {
                                rankBoards.forEach { board ->
                                    val active = rankType == board.name
                                    Box(
                                        Modifier.fillMaxWidth().height(50.dp).clickable {
                                            if (rankType != board.name) {
                                                scope.launch { rankListState.scrollToItem(0) }
                                                loadRankBoard(board)
                                            }
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            board.name,
                                            color = if (active) Color(0xFFFFFFFF) else Color(0x80FFFFFF),
                                            fontSize = if (active) 16.sp else 15.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                        if (rankApiLoading && displayBooks.isEmpty() && displayVideos.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = Color(0xFFFA7705), strokeWidth = 2.dp)
                            }
                        } else {
                            LazyColumn(
                                state = rankListState,
                                modifier = Modifier.weight(1f).fillMaxSize(),
                                contentPadding = PaddingValues(top = 4.dp, bottom = navBottom + 20.dp),
                            ) {
                                if (displayVideos.isNotEmpty()) {
                                    listItemsIndexed(displayVideos, key = { _, v -> v.seriesId.ifBlank { v.vid } }) { idx, v ->
                                        BookstoreRankListRow(
                                            rank = idx + 1,
                                            cover = v.cover,
                                            title = v.title.ifBlank { "漫剧" },
                                            subtitle = v.subtitle.ifBlank { "${if (rankCategory == "短剧") "短剧" else "漫剧"} · 热播中 · 短剧热度" },
                                            onClick = { onOpenHongguoSeries(v.seriesId.ifBlank { v.vid }, v.title, v.cover) },
                                        )
                                    }
                                } else {
                                    listItemsIndexed(displayBooks, key = { _, b -> b.id }) { idx, b ->
                                        val novelV1 = rankCategory == "小说" && rankType in novelNewRankNames
                                        val status = when (b.creationStatus) {
                                            "0" -> if (novelV1) "已完结" else "连载中"
                                            "1" -> if (novelV1) "连载中" else "已完结"
                                            else -> ""
                                        }
                                        val heat =
                                            when {
                                                b.readCount > 0 -> "${com.hongguotv.core.formatCount(b.readCount.toLong())}热度"
                                                b.score.isNotBlank() -> "${b.score}分"
                                                else -> ""
                                            }
                                        val subtitle =
                                            if (rankCategory == "短篇" && b.rankReason.isNotBlank()) b.rankReason
                                            else listOf(b.category, status, heat).filter { it.isNotBlank() }.joinToString(" · ")
                                        BookstoreRankListRow(
                                            rank = idx + 1,
                                            cover = b.cover,
                                            title = b.title,
                                            subtitle = subtitle,
                                            onClick = { readerBook = b },
                                        )
                                    }
                                }
                                if (rankLoadingMore || rankApiHasMore) {
                                    item {
                                        LaunchedEffect(totalCount, rankApiHasMore) {
                                            if (rankApiHasMore && !rankLoadingMore) loadRankMoreMore()
                                        }
                                        Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                            if (rankLoadingMore) CircularProgressIndicator(Modifier.size(20.dp), color = Color(0xFFFA7705), strokeWidth = 2.dp)
                                            else Text("上滑加载更多", color = Color(0x80FFFFFF), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            3 -> {
                // 官方书城分类页：顶部频道 + 左侧分组 + 右侧分类标签宫格
                LaunchedEffect(Unit) {
                    if (categoryCells.isEmpty() && !categoryFrontLoading) loadCategoryTab(-1)
                }
                Column(Modifier.fillMaxSize().background(CategoryBg)) {
                    // 顶栏：返回箭头与「分类」垂直居中对齐，右侧搜索入口移除
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().height(48.dp).padding(start = 4.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clickable { overlay = 0 }, contentAlignment = Alignment.Center) {
                            Canvas(Modifier.size(20.dp)) {
                                val sw = 2.dp.toPx()
                                drawLine(
                                    Color.White,
                                    Offset(size.width * 0.68f, size.height * 0.16f),
                                    Offset(size.width * 0.30f, size.height * 0.50f),
                                    sw,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    Color.White,
                                    Offset(size.width * 0.30f, size.height * 0.50f),
                                    Offset(size.width * 0.68f, size.height * 0.84f),
                                    sw,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        Text(
                            "分类",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 22.sp,
                        )
                    }
                    // 频道子项移到「分类」下方一行，只保留：男生 / 女生 / 短剧
                    Row(
                        Modifier.fillMaxWidth().height(40.dp).horizontalScroll(rememberScrollState())
                            .padding(start = 44.dp, end = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        categoryTabs.forEach { tab ->
                            val active = tab.id == categoryTabId
                            Text(
                                tab.name,
                                color = if (active) Color.White else Color(0xFF8A8A8A),
                                fontSize = 16.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                modifier = Modifier
                                    .clickable { if (categoryTabId != tab.id) loadCategoryTab(tab.id) }
                                    .padding(vertical = 6.dp),
                            )
                        }
                    }
                    Row(Modifier.fillMaxSize()) {
                        val showSidebar = !(categoryTabData?.hideSideBar ?: false) && categoryCells.isNotEmpty()
                        if (showSidebar) {
                            val activeIndex = categorySelectedIndex.coerceIn(0, categoryCells.lastIndex)
                            Column(
                                Modifier.width(88.dp).fillMaxHeight().background(CategorySidebarBg).padding(top = 4.dp),
                            ) {
                                categoryCells.forEachIndexed { index, cell ->
                                    val active = index == activeIndex
                                    Box(
                                        Modifier.fillMaxWidth().height(48.dp).clickable {
                                            if (categorySelectedIndex != index) {
                                                categorySelectedIndex = index
                                                scope.launch { categoryListState.scrollToItem(0) }
                                            }
                                        },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            cell.name,
                                            color = if (active) CategoryAccent else Color(0xB3FFFFFF),
                                            fontSize = 15.sp,
                                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            when {
                                categoryFrontLoading && categoryCells.isEmpty() -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(Modifier.size(24.dp), color = CategoryAccent, strokeWidth = 2.dp)
                                    }
                                }
                                categoryFrontError != null && categoryCells.isEmpty() -> {
                                    Column(
                                        Modifier.fillMaxSize().padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(categoryFrontError ?: "分类加载失败", color = Color(0x99FFFFFF), fontSize = 13.sp)
                                        Spacer(Modifier.height(12.dp))
                                        Text(
                                            "重试",
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(CategoryAccent)
                                                .clickable { loadCategoryTab(if (categoryTabId < 0) -1 else categoryTabId, true) }
                                                .padding(horizontal = 18.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                                categoryCells.isEmpty() -> {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Text("暂无分类", color = Color(0x66FFFFFF), fontSize = 13.sp)
                                    }
                                }
                                else -> {
                                    val visibleCells =
                                        if (showSidebar) {
                                            listOfNotNull(categoryCells.getOrNull(categorySelectedIndex.coerceIn(0, categoryCells.lastIndex)))
                                        } else {
                                            categoryCells
                                        }
                                    val selectedCellName = if (showSidebar) visibleCells.firstOrNull()?.name else null
                                    LaunchedEffect(selectedCellName) {
                                        categoryListState.scrollToItem(0)
                                    }
                                    LazyColumn(
                                        state = categoryListState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 28.dp),
                                    ) {
                                        listItemsIndexed(visibleCells, key = { _, cell -> cell.name }) { _, cell ->
                                            Column(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp)) {
                                                cell.atoms.chunked(3).forEach { rowAtoms ->
                                                    Row(
                                                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    ) {
                                                        rowAtoms.forEach { atom ->
                                                            Box(
                                                                Modifier
                                                                    .weight(1f)
                                                                    .height(34.dp)
                                                                    .clip(RoundedCornerShape(4.dp))
                                                                    .background(CategoryChipBg)
                                                                    .clickable {
                                                                        openCategoryLanding(atom, categoryTabData?.newCategoryType ?: 0)
                                                                    },
                                                                contentAlignment = Alignment.Center,
                                                            ) {
                                                                Text(
                                                                    atom.name,
                                                                    color = Color(0xFFE8E8E8),
                                                                    fontSize = 13.sp,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                        }
                                                        repeat(3 - rowAtoms.size) { Spacer(Modifier.weight(1f)) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            4 -> {
                // 分类标签落地页：分类说明 + 筛选行 + 书籍列表（对齐官包 FanqieSearchActivity 分类结果页）
                Column(Modifier.fillMaxSize().background(CategoryBg)) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(40.dp).clickable { overlay = 3 }, contentAlignment = Alignment.Center) {
                            Canvas(Modifier.size(20.dp)) {
                                val sw = 2.dp.toPx()
                                drawLine(
                                    Color.White,
                                    Offset(size.width * 0.68f, size.height * 0.16f),
                                    Offset(size.width * 0.30f, size.height * 0.50f),
                                    sw,
                                    cap = StrokeCap.Round,
                                )
                                drawLine(
                                    Color.White,
                                    Offset(size.width * 0.30f, size.height * 0.50f),
                                    Offset(size.width * 0.68f, size.height * 0.84f),
                                    sw,
                                    cap = StrokeCap.Round,
                                )
                            }
                        }
                        Row(
                            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(999.dp)).background(CategoryChipBg)
                                .clickable {
                                    searchReturnOverlay = 4
                                    searchText = landingCategory?.name.orEmpty()
                                    overlay = 1
                                }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BookstoreSearchIcon()
                            Spacer(Modifier.width(8.dp))
                            Text(
                                landingCategory?.name.orEmpty(),
                                color = Color.White,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text("×", color = Color(0x99FFFFFF), fontSize = 18.sp)
                        }
                        Text(
                            "搜索",
                            color = CategoryAccent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable {
                                    searchReturnOverlay = 4
                                    searchText = landingCategory?.name.orEmpty()
                                    overlay = 1
                                    if (searchText.isNotBlank()) openSearch(searchText)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                    if (landingDesc.isNotBlank()) {
                        Box(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(8.dp)).background(Color(0xFF173B35)).padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            Text(landingDesc, color = Color(0xFF7ED9B8), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    landingSelectors.forEach { row ->
                        CategorySelectorRow(
                            row = row,
                            selectedId = landingSelected[row.rowName].orEmpty(),
                            onSelect = { itemId -> selectLandingOption(row.rowName, itemId) },
                        )
                    }
                    when {
                        landingLoading && landingBooks.isEmpty() -> {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), color = CategoryAccent, strokeWidth = 2.dp)
                            }
                        }
                        landingError != null && landingBooks.isEmpty() -> {
                            Column(
                                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(landingError ?: "分类加载失败", color = Color(0x99FFFFFF), fontSize = 13.sp)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "重试",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(CategoryAccent)
                                        .clickable { landingCategory?.let { openCategoryLanding(it, landingCategoryType) } }
                                        .padding(horizontal = 18.dp, vertical = 8.dp),
                                )
                            }
                        }
                        landingBooks.isEmpty() && landingVideos.isEmpty() -> {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("暂无符合条件的书籍", color = Color(0x66FFFFFF), fontSize = 13.sp)
                            }
                        }
                        landingVideos.isNotEmpty() -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                state = landingGridState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 24.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                itemsIndexed(landingVideos, key = { _, v -> v.seriesId.ifBlank { v.vid } }) { _, video ->
                                    CategoryLandingVideoCard(video = video, onClick = {
                                        onOpenHongguoSeries(video.seriesId.ifBlank { video.vid }, video.title, video.cover)
                                    })
                                }
                                if (landingHasMore || landingLoadingMore) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        LaunchedEffect(landingVideos.size, landingHasMore) {
                                            if (landingHasMore && !landingLoadingMore) loadLandingMore()
                                        }
                                        Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                            if (landingLoadingMore) {
                                                CircularProgressIndicator(Modifier.size(18.dp), color = CategoryAccent, strokeWidth = 2.dp)
                                            } else {
                                                Text("上滑加载更多", color = Color(0x66FFFFFF), fontSize = 12.sp)
                                            }
                                        }
                                    }
                                } else {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                            Text("没有更多了", color = Color(0x66FFFFFF), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                state = landingListState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                            ) {
                                listItemsIndexed(landingBooks, key = { _, b -> b.id }) { _, book ->
                                    CategoryLandingBookRow(book = book, onClick = { readerBook = book })
                                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0x14FFFFFF)))
                                }
                                if (landingHasMore || landingLoadingMore) {
                                    item {
                                        LaunchedEffect(landingBooks.size, landingHasMore) {
                                            if (landingHasMore && !landingLoadingMore) loadLandingMore()
                                        }
                                        Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                            if (landingLoadingMore) {
                                                CircularProgressIndicator(Modifier.size(18.dp), color = CategoryAccent, strokeWidth = 2.dp)
                                            } else {
                                                Text("上滑加载更多", color = Color(0x66FFFFFF), fontSize = 12.sp)
                                            }
                                        }
                                    }
                                } else {
                                    item {
                                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                            Text("没有更多了", color = Color(0x66FFFFFF), fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                // 书城主页面
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(26.dp), color = BookstoreAccent, strokeWidth = 2.dp) }
                    error != null -> Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(error ?: "书城加载失败", color = BookstoreSub, fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))
                        Text("重试", color = Color.White, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(BookstoreAccent).clickable {
                            error = null
                            loading = true
                            reloadTick++
                        }.padding(horizontal = 18.dp, vertical = 8.dp))
                    }
                    else -> {
                        val tabName = BookstoreTabs.getOrElse(selectedTab) { "推荐榜" }
                        val rankBooks = if (tabName == "漫剧榜") emptyList() else rankBooksFor(tabName)
                        PullToRefreshBox(
                            isRefreshing = refreshing,
                            onRefresh = { refreshAll() },
                            modifier = Modifier.fillMaxSize().statusBarsPadding(),
                        ) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item(span = { GridItemSpan(2) }) {
                                Column(Modifier.fillMaxWidth()) {
                                    // 顶部：搜索框 + 分类（对齐官包：右侧只保留带图标的分类按钮）
                                    Row(
                                        Modifier.fillMaxWidth().padding(top = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(999.dp)).background(BookstoreCard).clickable {
                                                searchReturnOverlay = 0
                                                overlay = 1
                                            }.padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BookstoreSearchIcon()
                                            Spacer(Modifier.width(8.dp))
                                            Text("搜索书名、作者", color = BookstoreMuted, fontSize = 13.sp)
                                        }
                                        Row(
                                            Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(BookstoreCard).clickable { overlay = 2 }.padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BookstoreRankIcon()
                                            Spacer(Modifier.width(5.dp))
                                            Text("榜单", color = BookstoreInk, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        }
                                        Row(
                                            Modifier.height(38.dp).clip(RoundedCornerShape(10.dp)).background(BookstoreCard).clickable { overlay = 3 }.padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BookstoreGridIcon()
                                            Spacer(Modifier.width(5.dp))
                                            Text("分类", color = BookstoreInk, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    // 默认推荐榜单卡片（对齐官包：标题栏 + 两列各 4 本的紧凑榜单）
                                    val panelBooks = if (tabName == "漫剧榜") emptyList() else rankBooks.take(12)
                                    val panelVideos = if (tabName == "漫剧榜") dramaVideos.take(12) else emptyList()
                                    val panelCount = maxOf(panelBooks.size, panelVideos.size)
                                    Column(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BookstoreCard)
                                            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Row(
                                                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                            ) {
                                                BookstoreTabs.forEachIndexed { index, name ->
                                                    val active = selectedTab == index
                                                    Text(
                                                        name,
                                                        color = if (active) BookstoreInk else BookstoreMuted,
                                                        fontSize = 14.sp,
                                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                        maxLines = 1,
                                                        modifier = Modifier.clickable { selectedTab = index }.padding(vertical = 4.dp),
                                                    )
                                                }
                                            }
                                        }
                                        if (panelCount > 0) {
                                            Spacer(Modifier.height(6.dp))
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                (0 until 2).forEach { colIndex ->
                                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                        (0 until 6).forEach { rowIndex ->
                                                            val index = colIndex * 6 + rowIndex
                                                            val book = panelBooks.getOrNull(index)
                                                            val video = panelVideos.getOrNull(index)
                                                            when {
                                                                book != null -> BookstoreRankRow(book = book, rank = index + 1, onClick = { readerBook = book })
                                                                video != null -> BookstoreVideoRankRow(video = video, rank = index + 1) {
                                                                    onOpenHongguoSeries(video.seriesId.ifBlank { video.vid }, video.title, video.cover)
                                                                }
                                                                else -> Box(Modifier.fillMaxWidth().height(72.dp))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                }
                            }
                            itemsIndexed(feedBooks.filter { it.cover.isNotBlank() }, key = { _, b -> "feed_${b.id}" }) { _, b ->
                                BookstoreBookCard(book = b, rank = -1, onClick = { readerBook = b })
                            }
                            if (feedLoading || feedHasMore) {
                                item(span = { GridItemSpan(2) }) {
                                    LaunchedEffect(feedBooks.size, feedHasMore) {
                                        if (feedHasMore && !feedLoading) loadFeedMore()
                                    }
                                    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                        if (feedLoading) CircularProgressIndicator(Modifier.size(18.dp), color = BookstoreAccent, strokeWidth = 2.dp)
                                        else Text("点击加载更多", color = BookstoreMuted, fontSize = 12.sp, modifier = Modifier.clickable { loadFeedMore() }.padding(8.dp))
                                    }
                                }
                            }
                            item(span = { GridItemSpan(2) }) { Spacer(Modifier.height(76.dp)) }
                        }
                        }
                        if (showBackTop) {
                            Box(
                                Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 84.dp).size(44.dp)
                                    .clip(CircleShape).background(BookstoreAccent)
                                    .border(1.dp, Color(0x40FFFFFF), CircleShape)
                                    .clickable { scope.launch { gridState.scrollToItem(0) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Canvas(Modifier.size(22.dp)) {
                                    val w = size.width
                                    val h = size.height
                                    val stroke = 2.2.dp.toPx()
                                    val color = Color.White
                                    // 回到顶部：底部横线 + 向上箭头
                                    drawLine(color, Offset(w * 0.28f, h * 0.84f), Offset(w * 0.72f, h * 0.84f), stroke, cap = StrokeCap.Round)
                                    drawLine(color, Offset(w * 0.50f, h * 0.74f), Offset(w * 0.50f, h * 0.28f), stroke, cap = StrokeCap.Round)
                                    val head = Path().apply {
                                        moveTo(w * 0.26f, h * 0.50f)
                                        lineTo(w * 0.50f, h * 0.26f)
                                        lineTo(w * 0.74f, h * 0.50f)
                                    }
                                    drawPath(head, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    readerBook?.let { book ->
        NovelReaderDialog(book = book, onDismiss = { readerBook = null })
    }
}

private data class Bundle5(
    val a: Map<String, List<TomatoBook>>,
    val b: Map<String, List<TomatoBook>>,
    val c: List<TomatoBook>,
    val d: List<TomatoRankVideo>,
    val e: List<Pair<Int, String>>,
    val f: String,
)

@Composable
private fun BookstoreBookCard(book: TomatoBook, rank: Int, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.74f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF232733))) {
            AsyncImage(
                model = book.cover,
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (rank in 1..16) {
                Box(
                    Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(if (rank <= 3) BookstoreAccent else Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("$rank", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(book.title, color = BookstoreInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
        Spacer(Modifier.height(2.dp))
        Text(
            buildList {
                if (book.author.isNotBlank()) add(book.author)
                if (book.category.isNotBlank()) add(book.category)
                if (book.score.isNotBlank()) add("${book.score}分")
            }.joinToString(" · "),
            color = BookstoreMuted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BookstoreRankRow(book: TomatoBook, rank: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(74.dp).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = book.cover,
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(46.dp).height(62.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF232733)),
        )
        Spacer(Modifier.width(5.dp))
        Text("$rank", color = if (rank <= 3) BookstoreAccent else BookstoreMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(14.dp))
        Spacer(Modifier.width(2.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, color = BookstoreInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            val sub =
                buildList {
                    if (book.category.isNotBlank()) add(book.category)
                    when {
                        book.readCount > 0 -> add("${com.hongguotv.core.formatCount(book.readCount.toLong())}人在读")
                        book.score.isNotBlank() -> add("${book.score}分")
                    }
                }.joinToString(" · ")
            Text(sub, color = BookstoreMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BookstoreVideoRankRow(video: TomatoRankVideo, rank: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(74.dp).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = video.cover,
            contentDescription = video.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(46.dp).height(62.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF232733)),
        )
        Spacer(Modifier.width(5.dp))
        Text("$rank", color = if (rank <= 3) BookstoreAccent else BookstoreMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(14.dp))
        Spacer(Modifier.width(2.dp))
        Column(Modifier.weight(1f)) {
            Text(video.title.ifBlank { "漫剧" }, color = BookstoreInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(video.subtitle.ifBlank { "漫剧" }, color = BookstoreMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BookstoreVideoCard(video: TomatoRankVideo, rank: Int, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.74f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF232733))) {
            AsyncImage(
                model = video.cover,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (rank in 1..16) {
                Box(
                    Modifier.padding(6.dp).clip(RoundedCornerShape(6.dp)).background(if (rank <= 3) BookstoreAccent else Color(0xB3000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text("$rank", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(video.title.ifBlank { "漫剧" }, color = BookstoreInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 17.sp)
        Spacer(Modifier.height(2.dp))
        Text("漫剧", color = BookstoreMuted, fontSize = 11.sp)
    }
}

@Composable
private fun BookstoreSearchIcon() {
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.8.dp.toPx()
        val color = BookstoreSub
        drawCircle(color, radius = w * 0.30f, center = Offset(w * 0.42f, h * 0.42f), style = Stroke(stroke))
        drawLine(color, Offset(w * 0.64f, h * 0.64f), Offset(w * 0.88f, h * 0.88f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun CategorySelectorRow(
    row: TomatoCategorySelectorRow,
    selectedId: String,
    onSelect: (String) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        row.items.forEach { item ->
            val active = item.id == selectedId
            Text(
                item.showName,
                color = if (active) CategoryAccent else Color(0xCCFFFFFF),
                fontSize = 13.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                modifier = Modifier.clickable { onSelect(item.id) }.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CategoryLandingVideoCard(video: TomatoCategoryVideo, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.96f).clip(RoundedCornerShape(6.dp)).background(Color(0xFF232733)),
        ) {
            AsyncImage(
                model = video.cover,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFE8506E)).padding(horizontal = 5.dp, vertical = 2.dp),
            ) {
                Text("短剧", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            if (video.recText.isNotBlank()) {
                Text(
                    video.recText,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            video.title,
            color = TextMain,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (video.subTitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                video.subTitle,
                color = Color(0x80FFFFFF),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CategoryLandingBookRow(book: TomatoBook, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        AsyncImage(
            model = book.cover,
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(58.dp).height(78.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF232733)),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(
                    book.title,
                    color = TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (book.score.isNotBlank()) {
                    Text(
                        if (book.score.endsWith("分")) book.score else "${book.score}分",
                        color = CategoryAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            val abstractText = book.abstract.trim()
            if (abstractText.isNotBlank()) {
                Text(
                    abstractText,
                    color = Color(0xB3FFFFFF),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(5.dp))
            val tagsText =
                book.tags.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(6).joinToString(" · ")
            if (tagsText.isNotBlank()) {
                Text(
                    tagsText,
                    color = Color(0x80FFFFFF),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BookstoreRankIcon() {
    Canvas(Modifier.size(17.dp)) {
        val w = size.width
        val h = size.height
        val color = BookstoreInk
        val sw = 1.7.dp.toPx()
        drawLine(color, Offset(w * 0.14f, h * 0.84f), Offset(w * 0.86f, h * 0.84f), sw, cap = StrokeCap.Round)
        drawRoundRect(color, Offset(w * 0.18f, h * 0.48f), Size(w * 0.18f, h * 0.34f), CornerRadius(w * 0.05f, h * 0.05f), style = Stroke(sw))
        drawRoundRect(color, Offset(w * 0.42f, h * 0.26f), Size(w * 0.18f, h * 0.56f), CornerRadius(w * 0.05f, h * 0.05f), style = Stroke(sw))
        drawRoundRect(color, Offset(w * 0.66f, h * 0.38f), Size(w * 0.18f, h * 0.44f), CornerRadius(w * 0.05f, h * 0.05f), style = Stroke(sw))
    }
}

@Composable
private fun BookstoreGridIcon() {
    Canvas(Modifier.size(17.dp)) {
        val w = size.width
        val h = size.height
        val color = BookstoreInk
        val sw = 1.7.dp.toPx()
        val r = CornerRadius(w * 0.12f, h * 0.12f)
        drawRoundRect(color, Offset(w * 0.10f, h * 0.10f), Size(w * 0.32f, h * 0.32f), r, style = Stroke(sw))
        drawRoundRect(color, Offset(w * 0.58f, h * 0.10f), Size(w * 0.32f, h * 0.32f), r, style = Stroke(sw))
        drawRoundRect(color, Offset(w * 0.10f, h * 0.58f), Size(w * 0.32f, h * 0.32f), r, style = Stroke(sw))
        drawRoundRect(color, Offset(w * 0.58f, h * 0.58f), Size(w * 0.32f, h * 0.32f), r, style = Stroke(sw))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookstoreFilterRow(
    label: String,
    options: List<String>,
    selected: String,
    bordered: Boolean,
    onSelect: (String) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label,
            color = TextSub,
            fontSize = 13.sp,
            modifier = Modifier.width(58.dp).padding(top = 7.dp),
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { option ->
                val active = option == selected
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) Color.White else Color.Transparent)
                        .then(
                            if (!active && bordered) {
                                Modifier.border(1.dp, Color(0xFF2C3040), RoundedCornerShape(8.dp))
                            } else {
                                Modifier
                            }
                        )
                        .clickable { onSelect(option) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        option,
                        color = if (active) Color(0xFF14161D) else TextSub,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun BookstorePosterCard(
    cover: String,
    title: String,
    tag: String,
    corner: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CardBg).clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF1F2230))) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (tag.isNotBlank()) {
                Text(
                    tag,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFFE8506E))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            if (corner.isNotBlank()) {
                Text(
                    corner,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            title,
            color = TextMain,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun BookstoreLaurel(left: Boolean, color: Color = Color(0xFF3A2C1E)) {
    Canvas(Modifier.size(26.dp)) {
        val c = color
        val sw = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        if (left) {
            // 左月桂枝
            val stem = Path().apply {
                moveTo(w * 0.92f, h * 0.92f)
                quadraticBezierTo(w * 0.20f, h * 0.70f, w * 0.30f, h * 0.08f)
            }
            drawPath(stem, c, style = Stroke(sw, cap = StrokeCap.Round))
            for (i in 0..3) {
                val y = h * (0.78f - i * 0.18f)
                val x = w * (0.40f - i * 0.02f)
                drawLine(c, Offset(x, y), Offset(x - w * 0.30f, y - h * 0.06f), sw, cap = StrokeCap.Round)
                drawLine(c, Offset(x + w * 0.06f, y), Offset(x + w * 0.30f, y - h * 0.14f), sw, cap = StrokeCap.Round)
            }
        } else {
            val stem = Path().apply {
                moveTo(w * 0.08f, h * 0.92f)
                quadraticBezierTo(w * 0.80f, h * 0.70f, w * 0.70f, h * 0.08f)
            }
            drawPath(stem, c, style = Stroke(sw, cap = StrokeCap.Round))
            for (i in 0..3) {
                val y = h * (0.78f - i * 0.18f)
                val x = w * (0.60f + i * 0.02f)
                drawLine(c, Offset(x, y), Offset(x + w * 0.30f, y - h * 0.06f), sw, cap = StrokeCap.Round)
                drawLine(c, Offset(x - w * 0.06f, y), Offset(x - w * 0.30f, y - h * 0.14f), sw, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun BookstoreRankListRow(
    rank: Int,
    cover: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$rank",
            color = when (rank) {
                1 -> Color(0xFFBF9D5B)
                2 -> Color(0xFF999699)
                3 -> Color(0xFFB37E59)
                else -> Color(0x99FFFFFF)
            },
            fontSize = 15.sp,
            fontWeight = if (rank <= 3) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.width(28.dp),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.width(2.dp))
        AsyncImage(
            model = cover,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(50.dp).height(64.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF1C1C1C)),
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = Color(0xFFFFFFFF),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                subtitle,
                color = Color(0x80FFFFFF),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
