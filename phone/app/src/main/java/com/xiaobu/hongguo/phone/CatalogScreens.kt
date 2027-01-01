package com.xiaobu.hongguo.phone

import com.hongguotv.core.PlaybackDeviceSession
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import com.hongguotv.core.QrAuthorizeInfo
import com.journeyapps.barcodescanner.ScanOptions
import com.journeyapps.barcodescanner.ScanContract
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.pm.PackageManager
import android.Manifest
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.Image
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguotv.core.ActorRank
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.ContentType
import com.hongguotv.core.Detail
import com.hongguotv.core.DramaCategory
import com.hongguotv.core.DiscoveryCursor
import com.hongguotv.core.DiscoveryGroup
import com.hongguotv.core.DiscoverySelection
import com.hongguotv.core.DramaTopic
import com.hongguotv.core.RelatedWork
import com.hongguotv.core.RelatedWorks
import com.hongguotv.core.RankBoard
import com.hongguotv.core.RankingBoardOption
import com.hongguotv.core.RankingGroupOption
import com.hongguotv.core.RankingMeta
import com.hongguotv.core.RankPersonItem
import com.hongguotv.core.RankSnapshot
import com.hongguotv.core.Series
import com.hongguotv.core.formatCount
import com.hongguotv.core.formatExpectedOnlineDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val HOT_POSTER_TAGS = listOf("新剧", "热播", "独播", "首播", "爆款", "高分", "完结", "推荐", "必看", "重磅", "热搜", "飙升", "人气")

private fun posterLabelText(series: Series): String {
    if (series.officialBadge.isNotBlank()) return series.officialBadge
    val rawBadge = series.badge.trim()
    val epRegex = Regex("""(全|更新到)?\s*(\d+)\s*集""")
    if (rawBadge.isNotBlank() && epRegex.find(rawBadge) == null) return rawBadge
    return series.tags.split("·")
        .map { it.trim() }
        .firstOrNull { t -> t.isNotBlank() && epRegex.find(t) == null && HOT_POSTER_TAGS.any { t.contains(it) } }
        .orEmpty()
}

@Composable
fun SeriesCoverCard(series: Series, modifier: Modifier = Modifier, cornerText: String = "", onClick: () -> Unit) {
    val rawBadge = series.badge.trim()
    val epRegex = Regex("""(全|更新到)?\s*(\d+)\s*集""")
    val epMatch = epRegex.find(rawBadge) ?: epRegex.find(series.tags)
    val totalText = epMatch?.let { m ->
        val prefix = m.groupValues[1].ifBlank { "全" }
        "$prefix${m.groupValues[2]}集"
    }.orEmpty()
    val labelText = posterLabelText(series)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .background(Color(0xFF1F2230))
        ) {
            AsyncImage(
                model = series.cover,
                contentDescription = series.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            if (labelText.isNotBlank()) {
                Text(
                    labelText,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (labelText.contains("新剧") || labelText.contains("今日上新")) Color(0xFF00AE83) else Accent)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            if (cornerText.isNotBlank()) {
                Text(
                    cornerText,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            if (totalText.isNotBlank()) {
                Text(
                    totalText,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
        }
        Column(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(
                series.title,
                color = TextMain,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 17.sp
            )
        }
    }
}

@Composable
private fun PageTopSpacer() {
    Spacer(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .height(14.dp)
    )
}

@Composable
private fun ScreenHeader(title: String) {
    PageTopSpacer()
}

@Composable
private fun ChipRow(items: List<Pair<String, Boolean>>, onSelect: (Int) -> Unit) {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items.size) { index ->
            val (label, selected) = items[index]
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (selected) Color.White else CardBg)
                    .clickable { onSelect(index) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    label,
                    color = if (selected) Color(0xFF14161D) else TextSub,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun RankScreen(repository: ContentRepository, onOpenDetail: (Series, List<Series>) -> Unit, onOpenSearch: () -> Unit, embedded: Boolean = false) {
    var meta by remember { mutableStateOf<RankingMeta?>(null) }
    var group by remember { mutableStateOf("all") }
    var board by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("") }
    val dramas = remember { mutableStateListOf<Series>() }
    val people = remember { mutableStateListOf<RankPersonItem>() }
    var page by remember { mutableStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var metaLoading by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var metaError by remember { mutableStateOf<String?>(null) }
    var selectedPerson by remember { mutableStateOf<RankPersonItem?>(null) }
    var metaRetry by remember { mutableStateOf(0) }
    var pageRetry by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val showBackToTop by remember {
        derivedStateOf { (dramas.isNotEmpty() || people.isNotEmpty()) && gridState.firstVisibleItemIndex >= 10 }
    }

    LaunchedEffect(metaRetry) {
        metaLoading = true
        metaError = null
        try {
            val m = withContext(Dispatchers.IO) { repository.rankingMeta() }
            meta = m
            val firstGroup = m.groups.firstOrNull()
            if (firstGroup != null) {
                group = firstGroup.id
                val firstBoard = firstGroup.boards.firstOrNull()
                board = firstBoard?.id.orEmpty()
                gender = firstBoard?.genders?.firstOrNull()?.id.orEmpty()
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            android.util.Log.i("HGPHONE", "Rank meta error: ${e.javaClass.name}: ${e.message}")
            metaError = friendlyError(e)
        } finally {
            metaLoading = false
        }
    }

    suspend fun loadPage(reset: Boolean) {
        if (reset) {
            loading = true
        } else {
            if (loading || loadingMore || !hasMore) return
            loadingMore = true
        }
        val target = if (reset) 1 else page + 1
        error = null
        try {
            val result = withContext(Dispatchers.IO) { repository.rankingPage(group, board, gender, target) }
            if (reset) {
                dramas.clear()
                people.clear()
            }
            val existingDrama = dramas.map { it.id }.toSet()
            dramas.addAll(result.dramas.filter { it.id !in existingDrama })
            val existingPeople = people.map { it.actorId }.toSet()
            people.addAll(result.people.filter { it.actorId !in existingPeople })
            page = target
            hasMore = result.hasMore && (result.dramas.isNotEmpty() || result.people.isNotEmpty())
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            android.util.Log.i("HGPHONE", "Rank page error group=$group board=$board gender=$gender: ${e.javaClass.name}: ${e.message}")
            error = friendlyError(e)
            hasMore = false
        } finally {
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(gridState) {
        androidx.compose.runtime.snapshotFlow {
            gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        }.collect { last ->
            val total = if (people.isNotEmpty()) people.size else dramas.size
            if (total > 0 && last >= total - 4 && hasMore && !loading && !loadingMore) {
                loadPage(false)
            }
        }
    }

    LaunchedEffect(group, board, gender, pageRetry) {
        if (board.isBlank()) return@LaunchedEffect
        page = 1
        hasMore = false
        dramas.clear()
        people.clear()
        loadPage(true)
    }

    val m = meta
    val currentGroup = m?.groups?.firstOrNull { it.id == group } ?: m?.groups?.firstOrNull()
    val currentBoard = currentGroup?.boards?.firstOrNull { it.id == board } ?: currentGroup?.boards?.firstOrNull()
    val genders = currentBoard?.genders.orEmpty()

    Column(Modifier.fillMaxSize().background(AppBg)) {
        if (!embedded) ScreenHeader("榜单")
        if (m != null && m.groups.isNotEmpty()) {
            ChipRow(m.groups.map { it.label to (it.id == group) }) { index ->
                val g = m.groups[index]
                group = g.id
                val firstBoard = g.boards.firstOrNull()
                board = firstBoard?.id.orEmpty()
                gender = firstBoard?.genders?.firstOrNull()?.id.orEmpty()
            }
        }
        if (currentGroup != null && currentGroup.boards.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ChipRow(currentGroup.boards.map { it.label to (it.id == board) }) { index ->
                val b = currentGroup.boards[index]
                board = b.id
                gender = b.genders.firstOrNull()?.id.orEmpty()
            }
        }
        if (genders.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ChipRow(genders.map { it.label to (it.id == gender) }) { index ->
                gender = genders[index].id
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxSize()) {
            if (metaLoading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
            } else if (m == null || m.groups.isEmpty()) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(metaError ?: "暂无榜单内容", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    PillButton("重试") { metaRetry++ }
                }
            } else if (dramas.isEmpty() && people.isEmpty()) {
                if (loading) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
                else {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(error ?: "暂无榜单内容", color = TextSub, fontSize = 14.sp)
                        Spacer(Modifier.height(10.dp))
                        PillButton("重试") { pageRetry++ }
                    }
                }
            } else if (people.isNotEmpty()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(2),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(people, key = { it.actorId }) { person ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(CardBg)
                                .clickable { selectedPerson = person }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(999.dp)).background(Color(0xFF2A2E3E)),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = person.avatar,
                                    contentDescription = person.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (person.rank <= 3) {
                                    Text(
                                        "#${person.rank}",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Accent)
                                            .padding(horizontal = 4.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(person.name, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("#${person.rank}" + if (person.score.isNotBlank()) " · ${person.score}" else "", color = TextSub, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (person.intro.isNotBlank()) {
                                    Text(person.intro, color = TextDim, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (hasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                if (hasMore || loadingMore) CircularProgressIndicator(Modifier.size(24.dp), color = Accent)
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(dramas.size, key = { dramas[it].id }) { idx ->
                        val series = dramas[idx]
                        SeriesCoverCard(series, Modifier.fillMaxWidth()) {
                            onOpenDetail(series, dramas.toList())
                        }
                    }
                    if (hasMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                if (hasMore || loadingMore) CircularProgressIndicator(Modifier.size(24.dp), color = Accent)
                            }
                        }
                    }
                }
            }
            BackToTopFloatingButton(
                visible = showBackToTop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp),
                onClick = { scope.launch { gridState.animateScrollToItem(0) } }
            )
        }
    }

    val person = selectedPerson
    if (person != null) {
        ActorWorksDialog(person, repository, onDismiss = { selectedPerson = null }) { series, queue ->
            selectedPerson = null
            onOpenDetail(series, queue)
        }
    }
}

@Composable
private fun ActorWorksDialog(
    actor: RankPersonItem,
    repository: ContentRepository,
    onDismiss: () -> Unit,
    onOpenDetail: (Series, List<Series>) -> Unit,
) {
    val works = remember { mutableStateListOf<Series>() }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val worksGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val worksScope = rememberCoroutineScope()
    val showWorksBackToTop by remember { derivedStateOf { worksGridState.firstVisibleItemIndex >= 10 } }
    LaunchedEffect(actor.actorId, actor.kind, actor.userId) {
        loading = true
        works.clear()
        val result = runCatching {
            withContext(Dispatchers.IO) {
                if (actor.kind == "character") {
                    repository.characterWorks(actor.userId.ifBlank { actor.actorId })
                } else {
                    repository.actorWorks(actor.actorId)
                }
            }
        }
        result.onSuccess { works.addAll(it) }.onFailure { error = friendlyError(it) }
        loading = false
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(CardBg)
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(actor.name, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    "关闭",
                    color = TextSub,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(AppBgSoft)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            if (actor.intro.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(actor.intro, color = TextSub, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            if (loading) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp), color = Accent)
                }
            } else if (works.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text(error ?: "暂无参演作品", color = TextSub, fontSize = 13.sp)
                }
            } else {
                Box(Modifier.fillMaxWidth()) {
                    LazyVerticalGrid(
                        state = worksGridState,
                        columns = GridCells.Fixed(3),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)
                    ) {
                        items(works, key = { it.id }) { series ->
                            SeriesCoverCard(series, Modifier.fillMaxWidth()) { onOpenDetail(series, works.toList()) }
                        }
                    }
                    BackToTopFloatingButton(
                        visible = showWorksBackToTop,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        onClick = { worksScope.launch { worksGridState.animateScrollToItem(0) } }
                    )
                }
            }
        }
    }
}

@Composable
fun FilterScreen(repository: ContentRepository, onOpenDetail: (Series, List<Series>) -> Unit, onOpenSearch: () -> Unit, embedded: Boolean = false) {
    var selection by remember {
        mutableStateOf(DiscoverySelection())
    }
    var groups by remember { mutableStateOf<List<DiscoveryGroup>>(emptyList()) }
    val items = remember { mutableStateListOf<Series>() }
    var nextCursor by remember { mutableStateOf<DiscoveryCursor?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val showBackToTop by remember {
        derivedStateOf { items.isNotEmpty() && gridState.firstVisibleItemIndex >= 10 }
    }

    suspend fun load(reset: Boolean, overrideSelection: DiscoverySelection? = null) {
        if (loading) return
        loading = true
        error = null
        try {
            val sel = overrideSelection ?: selection
            val cursor = if (reset) null else nextCursor
            val result = withContext(Dispatchers.IO) { repository.filteredDiscovery(sel, cursor) }
            if (reset && result.groups.isNotEmpty()) {
                groups = result.groups
                // 默认选中每行第一个选项：有「全部」的行保持全部，无「全部」的行选中第一项
                var defaults = sel
                for (g in result.groups) {
                    val showsAll = g.type != "sort" && g.label != "推荐"
                    if (!showsAll && defaults.selected(g.type).isEmpty() && g.options.isNotEmpty()) {
                        defaults = defaults.choose(g.type, g.options.first().id)
                    }
                }
                if (defaults != sel) {
                    selection = defaults
                    return@load
                }
                items.clear()
            } else if (reset) {
                items.clear()
            }
            val existing = items.map { it.id }.toSet()
            items.addAll(result.items.filter { it.id !in existing })
            nextCursor = result.next
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = friendlyError(e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(selection) { load(true) }
    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = info.totalItemsCount
            val canLoad = nextCursor != null && !loading && error == null
            Triple(last, total, canLoad)
        }.collect { (last, total, canLoad) ->
            if (canLoad && total > 0 && last >= total - 5) load(false)
        }
    }

    Column(Modifier.fillMaxSize().background(AppBg)) {
        if (!embedded) ScreenHeader("筛选")
        Box(Modifier.fillMaxSize()) {
            if (items.isEmpty() && loading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
            } else if (items.isEmpty()) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error ?: "当前筛选条件下暂无短剧", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    PillButton("重试") { scope.launch { load(true) } }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            groups.forEach { group ->
                                val selectedIds = selection.selected(group.type)
                                Column(Modifier.fillMaxWidth()) {
                                    Text(
                                        group.label,
                                        color = TextSub,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        if (group.type != "sort" && group.label != "推荐") {
                                            item {
                                                val all = selectedIds.isEmpty()
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(if (all) Color.White else CardBg)
                                                        .clickable {
                                                            selection = if (group.type == "genre") selection.choose(group.type, "")
                                                            else {
                                                                var s = selection
                                                                selectedIds.forEach { s = if (group.type in DiscoverySelection.MULTI_TYPES) s.toggleMulti(group.type, it) else s.choose(group.type, "") }
                                                                s
                                                            }
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                                ) {
                                                    Text("全部", color = if (all) Color(0xFF14161D) else TextSub, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                        items(group.options.size) { idx ->
                                            val option = group.options[idx]
                                            val selected = option.id in selectedIds
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(if (selected) Color.White else CardBg)
                                                    .clickable {
                                                        selection = if (group.type in DiscoverySelection.MULTI_TYPES) {
                                                            selection.toggleMulti(group.type, option.id)
                                                        } else {
                                                            selection.choose(group.type, option.id)
                                                        }
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    option.label,
                                                    color = if (selected) Color(0xFF14161D) else TextSub,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    items(items, key = { it.id }) { series ->
                        SeriesCoverCard(series, Modifier.fillMaxWidth()) { onOpenDetail(series, items.toList()) }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            if (loading) CircularProgressIndicator(Modifier.size(24.dp), color = Accent)
                            else if (error != null) Text(error ?: "", color = TextSub, fontSize = 13.sp)
                        }
                    }
                }
            }
            BackToTopFloatingButton(
                visible = showBackToTop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp),
                onClick = { scope.launch { gridState.animateScrollToItem(0) } }
            )
        }
    }
}

@Composable
fun SeriesScreen(repository: ContentRepository, onOpenDetail: (Series, List<Series>) -> Unit, onOpenSearch: () -> Unit) {
    var tab by remember { mutableStateOf(0) }
    var dragTotal by remember { mutableStateOf(0f) }
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    Column(Modifier.fillMaxSize().background(AppBg)) {
        PageTopSpacer()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("榜单", "筛选").forEachIndexed { index, label ->
                val selected = tab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) Color.White else CardBg)
                        .clickable { tab = index }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (selected) Color(0xFF14161D) else TextSub,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragTotal += dragAmount
                        },
                        onDragEnd = {
                            if (kotlin.math.abs(dragTotal) >= threshold) tab = 1 - tab
                            dragTotal = 0f
                        },
                        onDragCancel = { dragTotal = 0f }
                    )
                }
        ) {
            if (tab == 0) {
                RankScreen(repository, onOpenDetail, onOpenSearch, embedded = true)
            } else {
                FilterScreen(repository, onOpenDetail, onOpenSearch, embedded = true)
            }
        }
    }
}

@Composable
fun NovelPlaceholderScreen() {
    Box(
        modifier = Modifier.fillMaxSize().background(AppBg),
        contentAlignment = Alignment.Center,
    ) {
        Text("小说功能即将开放", color = TextSub, fontSize = 15.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MineScreen(player: PhonePlayer, onOpenDetail: (Series, List<Series>) -> Unit, onOpenSearch: () -> Unit) {
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0) { 5 }
    var reserveTab by remember { mutableStateOf(0) }
    var historyRefreshing by remember { mutableStateOf(false) }
    var reservationRefreshing by remember { mutableStateOf(false) }
    fun refreshReservations() {
        if (reservationRefreshing) return
        reservationRefreshing = true
        AccountManager.refreshReservations { reservationRefreshing = false }
    }
    fun refreshHistory() {
        if (historyRefreshing) return
        historyRefreshing = true
        scope.launch {
            try {
                if (AccountManager.signedIn) {
                    kotlinx.coroutines.withTimeoutOrNull(6000L) {
                        AccountManager.refreshCloudHistory(force = true)
                    }
                } else {
                    delay(350)
                }
            } finally {
                historyRefreshing = false
            }
        }
    }
    var historySelecting by remember { mutableStateOf(false) }
    var selectedHistory by remember { mutableStateOf(setOf<String>()) }
    var reserveSelecting by remember { mutableStateOf(false) }
    var selectedReserve by remember { mutableStateOf(setOf<String>()) }
    var favoriteSelecting by remember { mutableStateOf(false) }
    var selectedFavorites by remember { mutableStateOf(setOf<String>()) }
    val labels = listOf("历史", "预约", "收藏", "设置")
    fun isOnlineReservation(entry: SavedDrama): Boolean =
        !entry.series.id.startsWith("reservation:") && entry.series.badge != "待上线"
    // 早期从短剧搜索列表进入播放时未保存海报，这里对历史中缺海报的条目做一次详情回填。
    val attemptedCoverFixes = remember { mutableSetOf<String>() }
    val missingHistoryCoverIds = LocalStore.history.filter { it.series.cover.isBlank() }.map { it.series.id }
    LaunchedEffect(missingHistoryCoverIds) {
        if (missingHistoryCoverIds.isEmpty()) return@LaunchedEffect
        for (id in missingHistoryCoverIds.take(30)) {
            if (!attemptedCoverFixes.add(id)) continue
            val entry = LocalStore.historyFor(id) ?: continue
            if (entry.series.cover.isNotBlank()) continue
            val cached = player.cachedDetail(id)?.series?.takeIf { it.cover.isNotBlank() }
            val resolved =
                cached ?: withContext(Dispatchers.IO) {
                    runCatching { player.repository.detail(entry.series) }.getOrNull()?.series
                        ?.takeIf { it.cover.isNotBlank() }
                }
            if (resolved != null) {
                LocalStore.touchSeries(
                    resolved.copy(
                        id = id,
                        title = entry.series.title.ifBlank { resolved.title },
                        officialBadge = "",
                    )
                )
            }
        }
    }
    val currentPage = pagerState.currentPage
    val tab = when (currentPage) { 0 -> 0; 1, 2 -> 1; 3 -> 2; else -> 3 }
    val activeReserve = if (currentPage == 2) 1 else if (currentPage == 1) 0 else reserveTab
    LaunchedEffect(currentPage) {
        if (currentPage == 1) reserveTab = 0 else if (currentPage == 2) reserveTab = 1
        historySelecting = false
        selectedHistory = emptySet()
        reserveSelecting = false
        selectedReserve = emptySet()
        favoriteSelecting = false
        selectedFavorites = emptySet()
    }
    BackHandler(enabled = historySelecting || reserveSelecting || favoriteSelecting) {
        historySelecting = false
        selectedHistory = emptySet()
        reserveSelecting = false
        selectedReserve = emptySet()
        favoriteSelecting = false
        selectedFavorites = emptySet()
    }
    var showLogin by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var scannedContent by remember { mutableStateOf<String?>(null) }
    var scanLoading by remember { mutableStateOf(false) }
    var scanInfo by remember { mutableStateOf<QrAuthorizeInfo?>(null) }
    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (!contents.isNullOrBlank()) scannedContent = contents
    }
    fun launchScan() {
        val opts = ScanOptions()
            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt("扫描红果登录二维码")
            .setBeepEnabled(false)
            .setOrientationLocked(true)
        scanLauncher.launch(opts)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchScan()
        else android.widget.Toast.makeText(context, "需要相机权限才能扫码", android.widget.Toast.LENGTH_SHORT).show()
    }
    fun startQrScan() {
        if (!AccountManager.signedIn) {
            android.widget.Toast.makeText(context, "请先登录当前红果账号，再扫码授权其他红果登录", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchScan()
        } else {
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }
    LaunchedEffect(scannedContent) {
        val content = scannedContent ?: return@LaunchedEffect
        scanLoading = true
        val result = runCatching {
            withContext(Dispatchers.IO) { AccountManager.prepareQrAuthorize(content) }
        }
        scanLoading = false
        result.onSuccess { scanInfo = it }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                android.widget.Toast.makeText(context, it.message ?: "二维码识别失败", android.widget.Toast.LENGTH_LONG).show()
            }
        scannedContent = null
    }
    val nickname = if (AccountManager.signedIn) {
        AccountManager.profile?.nickname?.ifBlank { "红果账号" } ?: "红果账号"
    } else ""
    val avatar = AccountManager.profile?.avatar.orEmpty()
    Column(Modifier.fillMaxSize().background(AppBg)) {
        PageTopSpacer()
        if (!AccountManager.signedIn) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.app_icon),
                    contentDescription = "红果",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showLogin = true }
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    "登录",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Accent)
                        .clickable { showLogin = true }
                        .padding(horizontal = 18.dp, vertical = 8.dp)
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(AppBgSoft),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatar.isNotBlank()) {
                        AsyncImage(
                            model = avatar,
                            contentDescription = nickname,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            nickname.take(1),
                            color = TextSub,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nickname,
                        color = TextMain,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "扫码",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Accent)
                            .clickable { startQrScan() }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "退出登录",
                    color = TextSub,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(CardBg)
                        .clickable { showLogoutConfirm = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        if (showLogin) {
            AccountLoginDialog(onDismiss = { showLogin = false })
        }
        if (scanLoading) {
            androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .padding(horizontal = 28.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(12.dp))
                    Text("正在识别二维码…", color = TextMain, fontSize = 14.sp)
                }
            }
        }
        val info = scanInfo
        if (info != null) {
            QrAuthorizeDialog(
                info = info,
                nickname = nickname,
                onDismiss = { scanInfo = null },
                onConfirmed = { scanInfo = null }
            )
        }
        if (showLogoutConfirm) {
            androidx.compose.ui.window.Dialog(onDismissRequest = { showLogoutConfirm = false }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(CardBg)
                        .padding(20.dp)
                ) {
                    Text("退出登录", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text("确定退出当前红果账号吗？", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(AppBgSoft)
                                .clickable { showLogoutConfirm = false },
                            contentAlignment = Alignment.Center
                        ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Accent)
                                .clickable {
                                    showLogoutConfirm = false
                                    AccountManager.logout()
                                },
                            contentAlignment = Alignment.Center
                        ) { Text("退出登录", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
        ChipRow(labels.mapIndexed { i, l -> l to (i == tab) }) { i ->
            val target = when (i) {
                0 -> 0
                1 -> if (reserveTab == 1) 2 else 1
                2 -> 3
                else -> 4
            }
            scope.launch { pagerState.animateScrollToPage(target) }
        }
        if (tab == 1) {
            val subLabels = listOf("已上线", "未上线")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                subLabels.forEachIndexed { i, label ->
                    val selected = i == activeReserve
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) Color.White else CardBg)
                            .clickable { scope.launch { pagerState.animateScrollToPage(if (i == 0) 1 else 2) } },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = if (selected) Color(0xFF14161D) else TextSub,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxSize()) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            val pageItems = when (page) {
                0 -> LocalStore.history
                1 -> LocalStore.reservations.filter { isOnlineReservation(it) }
                2 -> LocalStore.reservations.filter { !isOnlineReservation(it) }
                else -> LocalStore.favorites
            }
            if (page == 4) {
                MineSettingsPage(player)
            } else {
                val pageContent: @Composable () -> Unit = {
                val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                val showPageBackToTop by remember {
                    derivedStateOf { page in 0..3 && pageItems.isNotEmpty() && gridState.firstVisibleItemIndex >= 10 }
                }
                if (pageItems.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(
                                if (page == 0 || page == 1 || page == 2) Modifier.verticalScroll(rememberScrollState())
                                else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyText = when (page) {
                            0 -> "暂无历史记录"
                            1 -> "暂无已上线预约"
                            2 -> "暂无未上线预约"
                            else -> "暂无收藏记录"
                        }
                        Text(emptyText, color = TextSub, fontSize = 14.sp)
                    }
                } else {
                Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 84.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(pageItems, key = { it.series.id }) { entry ->
                        val expectedOnlineDate = if (page == 2) formatExpectedOnlineDate(entry.publishAt) else ""
                        val subtitle = when (page) {
                            0 -> "看到第 ${entry.episodeIndex + 1} 集"
                            1 -> "已上线"
                            2 -> if (expectedOnlineDate.isNotBlank()) "预计 ${expectedOnlineDate}上线" else "未上线"
                            else -> "已收藏"
                        }
                        val rawBadge = entry.series.badge.trim()
                        val epRegex = Regex("""(全|更新到)?\s*(\d+)\s*集""")
                        val epMatch = epRegex.find(rawBadge) ?: epRegex.find(entry.series.tags)
                        val totalText = epMatch?.let { m ->
                            val prefix = m.groupValues[1].ifBlank { "全" }
                            "$prefix${m.groupValues[2]}集"
                        }.orEmpty()
                        // 账号接口没有下发官方角标时就不显示，不再额外补查
                        val labelText = entry.series.officialBadge
                        val historyPage = page == 0
                        val reservPage = page == 1 || page == 2
                        val favoritePage = page == 3
                        val selecting = when {
                            historyPage -> historySelecting
                            reservPage -> reserveSelecting
                            favoritePage -> favoriteSelecting
                            else -> false
                        }
                        val selected = when {
                            historyPage -> entry.series.id in selectedHistory
                            reservPage -> entry.series.id in selectedReserve
                            favoritePage -> entry.series.id in selectedFavorites
                            else -> false
                        }
                        val cardModifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(CardBg)
                        val interactiveModifier = if (historyPage || reservPage || favoritePage) {
                            cardModifier.pointerInput(page, selecting, selected, entry.series.id) {
                                detectTapGestures(
                                    onTap = {
                                        if (selecting) {
                                            when {
                                                historyPage -> {
                                                    selectedHistory =
                                                        if (selected) selectedHistory - entry.series.id else selectedHistory + entry.series.id
                                                }
                                                reservPage -> {
                                                    selectedReserve = if (selected) selectedReserve - entry.series.id else selectedReserve + entry.series.id
                                                }
                                                else -> {
                                                    selectedFavorites = if (selected) selectedFavorites - entry.series.id else selectedFavorites + entry.series.id
                                                }
                                            }
                                        } else if (page != 2) {
                                            // 未上线预约海报仅支持长按进入选择模式，普通点击不做反应
                                            onOpenDetail(entry.series, pageItems.map { it.series })
                                        }
                                    },
                                    onLongPress = {
                                        when {
                                            historyPage -> {
                                                historySelecting = true
                                                selectedHistory = selectedHistory + entry.series.id
                                            }
                                            reservPage -> {
                                                reserveSelecting = true
                                                selectedReserve = selectedReserve + entry.series.id
                                            }
                                            else -> {
                                                favoriteSelecting = true
                                                selectedFavorites = selectedFavorites + entry.series.id
                                            }
                                        }
                                    }
                                )
                            }
                        } else {
                            cardModifier.clickable { onOpenDetail(entry.series, pageItems.map { it.series }) }
                        }
                        Column(modifier = interactiveModifier) {
                            Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF1F2230))) {
                                AsyncImage(
                                    model = entry.series.cover,
                                    contentDescription = entry.series.title,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (labelText.isNotBlank()) {
                                    Text(
                                        labelText,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (labelText.contains("新剧") || labelText.contains("今日上新")) Color(0xFF00AE83) else Accent)
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                                if (totalText.isNotBlank()) {
                                    Text(
                                        totalText,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xAA000000))
                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                                if (selecting) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(if (selected) Color(0x66000000) else Color(0x22000000)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(if (selected) Accent else Color(0x66000000))
                                                .border(1.5.dp, Color.White, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) Text("✓", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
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
                                    subtitle,
                                    color = if (expectedOnlineDate.isNotBlank()) Color(0xFFFFE14D) else TextSub,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                BackToTopFloatingButton(
                    visible = showPageBackToTop,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 16.dp, bottom = 100.dp),
                    onClick = { scope.launch { gridState.animateScrollToItem(0) } }
                )
                }
                }
                }
                if (page == 0 || page == 1 || page == 2) {
                    val pageRefreshing = if (page == 0) historyRefreshing else reservationRefreshing
                    val pageRefresh: () -> Unit = if (page == 0) ({ refreshHistory() }) else ({ refreshReservations() })
                    AppPullToRefreshBox(
                        isRefreshing = pageRefreshing,
                        onRefresh = pageRefresh,
                        indicatorTopPadding = 16.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .then(rememberUpSwipeRefreshModifier(pageRefreshing, pageRefresh))
                    ) {
                        pageContent()
                    }
                } else {
                    pageContent()
                }
            }
        }
        val selectingHistory = currentPage == 0 && historySelecting
        val selectingFavorites = currentPage == 3 && favoriteSelecting
        val selectingReservations = (currentPage == 1 || currentPage == 2) && reserveSelecting
        if (selectingHistory || selectingFavorites || selectingReservations) {
            val selectableIds = when {
                selectingHistory -> LocalStore.history.map { it.series.id }.toSet()
                selectingFavorites -> LocalStore.favorites.map { it.series.id }.toSet()
                else -> {
                    when (currentPage) {
                        1 -> LocalStore.reservations.filter { isOnlineReservation(it) }
                        2 -> LocalStore.reservations.filter { !isOnlineReservation(it) }
                        else -> emptyList()
                    }.map { it.series.id }.toSet()
                }
            }
            val selectedCount = when {
                selectingHistory -> selectedHistory.size
                selectingFavorites -> selectedFavorites.size
                else -> selectedReserve.size
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 78.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF21B1D27))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("已选 $selectedCount", color = TextSub, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF2A2E3A))
                        .clickable {
                            when {
                                selectingHistory -> selectedHistory = selectableIds
                                selectingFavorites -> selectedFavorites = selectableIds
                                else -> selectedReserve = selectableIds
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) { Text("全选", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF2A2E3A))
                        .clickable {
                            when {
                                selectingHistory -> {
                                    historySelecting = false
                                    selectedHistory = emptySet()
                                }
                                selectingFavorites -> {
                                    favoriteSelecting = false
                                    selectedFavorites = emptySet()
                                }
                                else -> {
                                    reserveSelecting = false
                                    selectedReserve = emptySet()
                                }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) { Text("取消", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Accent)
                        .clickable {
                            when {
                                selectingHistory -> {
                                    val ids = selectedHistory
                                    if (ids.isEmpty()) {
                                        historySelecting = false
                                        selectedHistory = emptySet()
                                    } else {
                                        AccountManager.deleteHistory(ids) { ok, err ->
                                            if (ok) {
                                                historySelecting = false
                                                selectedHistory = emptySet()
                                            } else {
                                                android.widget.Toast.makeText(
                                                    context,
                                                    err ?: "删除历史失败，请稍后重试",
                                                    android.widget.Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    }
                                }
                                selectingFavorites -> {
                                    val ids = selectedFavorites
                                    if (ids.isNotEmpty()) {
                                        ids.forEach { id ->
                                            val entry = LocalStore.favorites.firstOrNull { it.series.id == id }
                                            if (entry != null) {
                                                LocalStore.toggleFavorite(entry.series)
                                                AccountManager.onFavoriteChanged(entry.series, false)
                                            }
                                        }
                                    }
                                    favoriteSelecting = false
                                    selectedFavorites = emptySet()
                                }
                                else -> {
                                    val ids = selectedReserve
                                    val entries = ids.mapNotNull { id ->
                                        LocalStore.reservations.firstOrNull { it.series.id == id }?.let { it.series.id to it }
                                    }
                                    if (entries.isEmpty()) {
                                        reserveSelecting = false
                                        selectedReserve = emptySet()
                                    } else {
                                        var pendingCount = entries.size
                                        val errors = mutableListOf<String>()
                                        entries.forEach { pair ->
                                            val id = pair.first
                                            val entry = pair.second
                                            AccountManager.cancelReservation(
                                                entry.series,
                                                entry.reservationItemId,
                                                isOnlineReservationEntry(entry)
                                            ) { ok, err ->
                                                if (ok) {
                                                    LocalStore.removeReservation(id)
                                                    selectedReserve = selectedReserve - id
                                                } else {
                                                    errors.add(err ?: "取消预约失败，请稍后重试")
                                                }
                                                pendingCount -= 1
                                                if (pendingCount <= 0) {
                                                    if (errors.isEmpty()) {
                                                        reserveSelecting = false
                                                        selectedReserve = emptySet()
                                                    } else {
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            errors.first(),
                                                            android.widget.Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        when {
                            selectingHistory -> "删除记录"
                            selectingFavorites -> "取消收藏"
                            else -> "取消预约"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        }
    }
}

@Composable
fun SearchScreen(
    repository: ContentRepository,
    onBack: () -> Unit,
    onOpenDetail: (Series, List<Series>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    val items = remember { mutableStateListOf<Series>() }
    val suggestions = remember { mutableStateListOf<String>() }
    var page by remember { mutableStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val showBackToTop by remember {
        derivedStateOf { items.isNotEmpty() && gridState.firstVisibleItemIndex >= 10 }
    }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    suspend fun runSearch(keyword: String, reset: Boolean) {
        val clean = keyword.trim()
        if (clean.isBlank() || loading) return
        loading = true
        error = null
        submitted = clean
        try {
            val target = if (reset) 1 else page + 1
            val result = withContext(Dispatchers.IO) {
                repository.searchAll(clean, target, null)
            }
            if (reset) items.clear()
            val existing = items.map { it.id }.toSet()
            items.addAll(result.items.filter { it.id !in existing })
            page = target
            hasMore = result.hasMore && result.items.isNotEmpty()
            searched = true
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = friendlyError(e)
            searched = true
        } finally {
            loading = false
        }
    }

    fun submit(keyword: String) {
        val clean = keyword.trim()
        if (clean.isBlank()) return
        query = clean
        LocalStore.addSearchHistory(clean)
        focusManager.clearFocus()
        scope.launch { runSearch(clean, true) }
    }

    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            val total = info.totalItemsCount
            val canLoad = hasMore && !loading && error == null && searched && submitted.isNotBlank()
            Triple(last, total, canLoad)
        }.collect { (last, total, canLoad) ->
            if (canLoad && total > 0 && last >= total - 5) runSearch(submitted, false)
        }
    }
    // 输入联想（与 TV 端一致）
    LaunchedEffect(query) {
        val kw = query.trim()
        if (kw.isEmpty()) {
            suggestions.clear()
            return@LaunchedEffect
        }
        delay(300)
        runCatching { withContext(Dispatchers.IO) { repository.searchSuggestions(kw) } }
            .onSuccess { list ->
                if (query.trim() == kw) {
                    suggestions.clear()
                    suggestions.addAll(list.take(8))
                }
            }
    }

    Column(Modifier.fillMaxSize().background(AppBg)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 34.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "返回",
                color = TextMain,
                fontSize = 15.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(CardBg)
                    .clickable(onClick = onBack)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(CardBg)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) Text("搜剧名、演员、主角", color = TextDim, fontSize = 14.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    singleLine = true,
                    textStyle = TextStyle(color = TextMain, fontSize = 15.sp),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit(query) }),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(8.dp))
            PillButton("搜索") { submit(query) }
        }

        if (suggestions.isNotEmpty()) {
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                items(suggestions.size) { index ->
                    val word = suggestions[index]
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable { submit(word) }
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Text(word, color = TextMain, fontSize = 13.sp)
                    }
                }
            }
        }

        if (!searched && query.isBlank() && LocalStore.searchHistory.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("最近搜索", color = TextSub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(
                    "清空",
                    color = TextDim,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { LocalStore.clearSearchHistory() }.padding(4.dp)
                )
            }
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                items(LocalStore.searchHistory.toList()) { word ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable { submit(word) }
                            .padding(horizontal = 13.dp, vertical = 7.dp)
                    ) {
                        Text(word, color = TextMain, fontSize = 13.sp)
                    }
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            if (loading && items.isEmpty()) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
            } else if (items.isEmpty()) {
                if (searched) {
                    Text(
                        error ?: "未找到相关短剧或演员作品",
                        color = TextSub,
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    Text("输入关键词，可搜索剧名、演员、主角", color = TextDim, fontSize = 14.sp, modifier = Modifier.align(Alignment.Center))
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(items, key = { it.id }) { series ->
                        SeriesCoverCard(series, Modifier.fillMaxWidth()) { onOpenDetail(series, items.toList()) }
                    }
                    if (hasMore || loading) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                if (loading) CircularProgressIndicator(Modifier.size(24.dp), color = Accent)
                            }
                        }
                    }
                }
            }
            BackToTopFloatingButton(
                visible = showBackToTop,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 28.dp),
                onClick = { scope.launch { gridState.animateScrollToItem(0) } }
            )
        }
    }
}

@Composable
fun DetailScreen(
    series: Series,
    repository: ContentRepository,
    player: PhonePlayer,
    onBack: () -> Unit,
    onOpenSeries: (Series) -> Unit,
    onPlay: (Series, Detail, Int) -> Unit,
) {
    val context = LocalContext.current
    var detail by remember { mutableStateOf<Detail?>(null) }
    var related by remember { mutableStateOf<List<RelatedWork>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(series.id, retry) {
        loading = true
        error = null
        WatchSyncManager.scheduleSync()
        try {
            val d = player.cachedDetail(series.id) ?: withContext(Dispatchers.IO) { repository.detail(series) }
            detail = d
            player.rememberDetail(d.series, d)
            LocalStore.touchSeries(d.series)
            kotlinx.coroutines.withTimeoutOrNull(2500L) { AccountManager.refreshCloudHistory() }
            val resumeIdx = LocalStore.historyFor(series.id)?.episodeIndex?.coerceIn(0, (d.episodes.size - 1).coerceAtLeast(0)) ?: 0
            if (d.episodes.isNotEmpty()) player.prefetchEpisode(d.series, d, resumeIdx)
            val relatedInfo = runCatching {
                withContext(Dispatchers.IO) { repository.relatedInfo(series.id) }
            }.getOrNull()
            related = RelatedWorks.ordered(
                d.series,
                relatedInfo?.rows.orEmpty(),
                relatedInfo?.currentSeasonIndex ?: 0,
            )
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = friendlyError(e)
        } finally {
            loading = false
        }
    }

    val d = detail
    val display = d?.series ?: series
    val history = LocalStore.historyFor(series.id)
    val watchedSet = LocalStore.watchedFor(series.id)
    val favorite = LocalStore.isFavorite(series.id)
    val reserved = LocalStore.isReserved(series.id)
    var likeCount by remember(series.id) { mutableStateOf(0L) }
    var favoriteCount by remember(series.id) { mutableStateOf(0L) }
    LaunchedEffect(series.id, d?.likeCount) { likeCount = d?.likeCount ?: 0L }
    LaunchedEffect(series.id, d?.favoriteCount) { favoriteCount = d?.favoriteCount ?: 0L }
    val liked = series.id in AccountManager.likedIds

    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize().background(AppBg)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 34.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "返回",
                        color = TextMain,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable(onClick = onBack)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        display.title,
                        color = TextMain,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    AsyncImage(
                        model = display.cover,
                        contentDescription = display.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(112.dp)
                            .height(150.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF1F2230))
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(display.title, color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        if (display.tags.isNotBlank()) {
                            Text(display.tags, color = TextSub, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (d != null) {
                            Spacer(Modifier.height(4.dp))
                            Text("共 ${d.episodes.size} 集", color = TextSub, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton(
                                text = if (favoriteCount > 0) formatCount(favoriteCount) else "收藏",
                                leading = { FavoriteActionIcon(favorite, 18.dp) },
                            ) {
                                val was = LocalStore.isFavorite(display.id)
                                val target = !was
                                LocalStore.toggleFavorite(display)
                                favoriteCount = (favoriteCount + if (target) 1L else -1L).coerceAtLeast(0L)
                                AccountManager.onFavoriteChanged(display, target)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(CardBg)
                                    .clickable {
                                        if (!AccountManager.signedIn) {
                                            android.widget.Toast.makeText(context, "请先登录", android.widget.Toast.LENGTH_SHORT).show()
                                        } else {
                                            val target = !liked
                                            likeCount = (likeCount + if (target) 1L else -1L).coerceAtLeast(0L)
                                            AccountManager.toggleSeriesLike(display.id, target) { ok, msg ->
                                                if (!ok) {
                                                    likeCount = (likeCount + if (target) -1L else 1L).coerceAtLeast(0L)
                                                    android.widget.Toast.makeText(context, msg ?: "点赞保存失败", android.widget.Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    LikeActionIcon(liked, 18.dp)
                                    Text(if (likeCount > 0) formatCount(likeCount) else "点赞", color = TextMain, fontSize = 14.sp)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(CardBg)
                                    .clickable {
                                        val was = LocalStore.isReserved(display.id)
                                        if (was) {
                                            val entry = LocalStore.reservationFor(display.id)
                                            AccountManager.cancelReservation(
                                                display,
                                                entry?.reservationItemId.orEmpty(),
                                                entry?.let { isOnlineReservationEntry(it) } ?: false
                                            ) { ok, err ->
                                                if (ok) {
                                                    LocalStore.removeReservation(display.id)
                                                } else {
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        err ?: "取消预约失败，请稍后重试",
                                                        android.widget.Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        } else {
                                            LocalStore.toggleReservation(display)
                                            AccountManager.onReserve(display, true)
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                Text(if (reserved) "已预约" else "预约", color = TextMain, fontSize = 14.sp)
                            }
                        }
                    }
                }
                if (display.description.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        display.description,
                        color = TextSub,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height(16.dp))
                if (d != null && d.episodes.isNotEmpty()) {
                    val resumeIdx = history?.episodeIndex?.coerceIn(0, d.episodes.lastIndex) ?: -1
                    if (resumeIdx >= 0) {
                        PillButton("继续播放第 ${resumeIdx + 1} 集") {
                            onPlay(display, d, resumeIdx)
                        }
                    } else {
                        PillButton("播放第 1 集") { onPlay(display, d, 0) }
                    }
                } else if (loading) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = Accent)
                } else if (error != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(error ?: "", color = TextSub, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                        PillButton("重试") { retry++ }
                    }
                }
                if (related.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text("相关作品 / 系列", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(related.size) { idx ->
                            val work = related[idx]
                            Column(
                                modifier = Modifier
                                    .width(88.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CardBg)
                                    .clickable { onOpenSeries(work.series) }
                            ) {
                                Box(Modifier.width(88.dp).height(116.dp).background(Color(0xFF1F2230))) {
                                    AsyncImage(
                                        model = work.series.cover,
                                        contentDescription = work.series.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Text(
                                    work.series.title,
                                    color = TextMain,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                )
                                if (work.label.isNotBlank()) {
                                    Text(
                                        work.label,
                                        color = TextSub,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("选集", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
            }
        }
        if (d != null) {
            items(d.episodes.size) { idx ->
                val active = history?.episodeIndex == idx
                val watched = !active && (idx + 1) in watchedSet
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) Color.White else CardBg)
                        .clickable { onPlay(display, d, idx) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "${idx + 1}",
                        color = if (active) Color(0xFF14161D) else if (watched) Color(0xFF7D838D) else TextMain,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
private fun QrAuthorizeDialog(
    info: QrAuthorizeInfo,
    nickname: String,
    onDismiss: () -> Unit,
    onConfirmed: () -> Unit,
) {
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(CardBg)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("确认授权登录", color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            if (info.icon.isNotBlank()) {
                AsyncImage(
                    model = info.icon,
                    contentDescription = info.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppBgSoft)
                )
                Spacer(Modifier.height(10.dp))
            }
            Text(
                info.title.ifBlank { "其他红果设备" },
                color = TextMain,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (info.desc.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(info.desc, color = TextSub, fontSize = 12.sp)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "确认后对方将使用当前红果账号登录：$nickname",
                color = TextSub,
                fontSize = 13.sp
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error ?: "", color = Color(0xFFFF98A9), fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppBgSoft)
                        .clickable(enabled = !busy, onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (busy) AppBgSoft else Accent)
                        .clickable(enabled = !busy) {
                            busy = true
                            error = null
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) { AccountManager.confirmQrAuthorize(info) }
                                }
                                busy = false
                                result.onSuccess {
                                    android.widget.Toast.makeText(
                                        appContext,
                                        "已授权，对方设备登录成功",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                    onConfirmed()
                                }.onFailure {
                                    error = it.message ?: "授权失败，请重试"
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Text(if (busy) "授权中…" else "确认登录", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun AccountLoginDialog(onDismiss: () -> Unit) {
    var mobile by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var logging by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(CardBg)
                .padding(20.dp)
        ) {
            Text("红果账号登录", color = TextMain, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("本机直接请求红果接口，不经过 NAS 服务端", color = TextSub, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (mobile.isEmpty()) Text("手机号（含国家码，如 13800138000）", color = TextDim, fontSize = 13.sp)
                BasicTextField(
                    value = mobile,
                    onValueChange = { mobile = it.filter { ch -> ch.isDigit() || ch == '+' }.take(20) },
                    singleLine = true,
                    textStyle = TextStyle(color = TextMain, fontSize = 15.sp),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (code.isEmpty()) Text("短信验证码", color = TextDim, fontSize = 13.sp)
                    BasicTextField(
                        value = code,
                        onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
                        singleLine = true,
                        textStyle = TextStyle(color = TextMain, fontSize = 15.sp),
                        cursorBrush = SolidColor(Accent),
                        keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (sending) AppBgSoft else Accent)
                        .clickable(enabled = !sending && mobile.length >= 6) {
                            sending = true
                            error = null
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) { AccountManager.sendCode(mobile) }
                                }
                                sending = false
                                result.onSuccess {
                                    hint = "验证码已发送至 ${it.maskedMobile}（${it.retrySeconds} 秒后可重发）"
                                }.onFailure {
                                    error = it.message ?: "验证码发送失败"
                                }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 11.dp)
                ) {
                    Text(if (sending) "发送中" else "发送验证码", color = Color.White, fontSize = 12.sp)
                }
            }
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(hint, color = TextSub, fontSize = 12.sp)
            }
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error ?: "", color = Color(0xFFFF98A9), fontSize = 12.sp)
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AppBgSoft)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (logging || code.length < 4) AppBgSoft else Accent)
                        .clickable(enabled = !logging && code.length >= 4) {
                            logging = true
                            error = null
                            scope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) { AccountManager.verifyAndLogin(code) }
                                }
                                logging = false
                                result.onSuccess { onDismiss() }.onFailure {
                                    error = it.message ?: "登录失败"
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Text(if (logging) "登录中…" else "登录", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000).toInt()
    val m = totalSec / 60
    val s = totalSec % 60
    return "%02d:%02d".format(m, s)
}

@Composable
internal fun rememberUpSwipeRefreshModifier(refreshing: Boolean, onRefresh: () -> Unit): Modifier {
    val density = LocalDensity.current
    val threshold = with(density) { 72.dp.toPx() }
    var accumulated by remember { mutableStateOf(0f) }
    val refreshingState = androidx.compose.runtime.rememberUpdatedState(refreshing)
    val onRefreshState = androidx.compose.runtime.rememberUpdatedState(onRefresh)
    val connection = remember(threshold) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPostScroll(
                consumed: androidx.compose.ui.geometry.Offset,
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput &&
                    available.y < 0f && !refreshingState.value
                ) {
                    accumulated += -available.y
                    if (accumulated >= threshold) {
                        accumulated = 0f
                        onRefreshState.value()
                    }
                } else if (available.y > 0f) {
                    accumulated = 0f
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource
            ): androidx.compose.ui.geometry.Offset {
                if (available.y > 0f) accumulated = 0f
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    return Modifier.nestedScroll(connection)
}

@Composable
internal fun BackToTopFloatingButton(visible: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)) +
            androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(160), initialScale = 0.85f),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) +
            androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(120), targetScale = 0.85f)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .shadow(10.dp, CircleShape)
                .clip(CircleShape)
                .background(Color(0xE0181B23))
                .border(1.dp, Color(0x29FFFFFF), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
                val w = size.width
                val h = size.height
                val stroke = 2.1.dp.toPx()
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.50f, h * 0.88f)
                    lineTo(w * 0.50f, h * 0.16f)
                    moveTo(w * 0.18f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.82f, h * 0.48f)
                }
                drawPath(
                    path,
                    color = Color.White,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = stroke,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                        join = androidx.compose.ui.graphics.StrokeJoin.Round
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorTopPadding: androidx.compose.ui.unit.Dp = 0.dp,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    val state = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = modifier,
        indicator = {
            androidx.compose.material3.pulltorefresh.PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = indicatorTopPadding),
                color = Accent
            )
        },
        content = content
    )
}

private fun isOnlineReservationEntry(entry: SavedDrama): Boolean =
    !entry.series.id.startsWith("reservation:") && entry.series.badge != "待上线"
