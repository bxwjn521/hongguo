package com.xiaobu.hongguo.tablet

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hongguotv.core.AppCommentPages
import com.hongguotv.core.Detail
import com.hongguotv.core.Series
import com.hongguotv.core.formatCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun isLandscapeWindow(): Boolean {
    val cfg = LocalConfiguration.current
    return cfg.screenWidthDp > cfg.screenHeightDp
}

/**
 * 竖屏保持手机端原列数，横屏使用平板列数。
 */
@Composable
internal fun adaptiveGridColumns(portrait: Int, landscape: Int): Int {
    return if (isLandscapeWindow()) landscape else portrait
}

/**
 * 平板横屏首页：左侧保留竖屏上下滑视频流，右侧展示当前短剧信息与选集。
 */
@Composable
internal fun LandscapeHomeScreen(
    homeState: HomeFeedState,
    player: PhonePlayer,
    tab: FeedTab,
    onTabChanged: (FeedTab) -> Unit,
    onOpenSearch: () -> Unit,
    onPlay: (Series, Detail, Int) -> Unit,
    reservationSelected: Boolean = false,
    onReservationSelected: (Boolean) -> Unit = {},
    onOpenReservation: (Series) -> Unit = {},
    commentsFor: Series?,
    onCommentsForChange: (Series?) -> Unit,
    onOpenPlayDrag: (Float) -> Unit = {},
    onOpenPlayDragEnd: (Float, Float) -> Unit = { _, _ -> },
    onOpenPlayDragCancel: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = commentsFor != null) { onCommentsForChange(null) }
    LaunchedEffect(commentsFor != null) {
        player.loopCurrentEpisode = commentsFor != null
    }
    // 评论面板打开时切换短剧，右侧评论跟随当前剧集刷新
    LaunchedEffect(commentsFor != null, player.currentSeries?.id) {
        if (commentsFor != null) {
            val current = player.currentSeries
            if (current != null && current.id != commentsFor?.id) {
                onCommentsForChange(current)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { player.loopCurrentEpisode = false }
    }
    BoxWithConstraints(modifier.fillMaxSize().background(AppBg)) {
        val feedWidth = minOf(
            (maxHeight * 0.72f).coerceIn(420.dp, 560.dp),
            maxWidth * 0.55f
        )
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.width(feedWidth).fillMaxHeight().background(Color.Black)) {
                HomeFeedScreen(
                    homeState = homeState,
                    player = player,
                    tab = tab,
                    onTabChanged = onTabChanged,
                    onOpenSearch = onOpenSearch,
                    onPlay = onPlay,
                    onCommentOpenChanged = {},
                    // 横屏首页自动播放画布不提供左滑进入播放页
                    onOpenPlayDrag = {},
                    onOpenPlayDragEnd = { _, _ -> },
                    onOpenPlayDragCancel = {},
                    reservationSelected = reservationSelected,
                    onReservationSelected = onReservationSelected,
                    onOpenReservation = onOpenReservation,
                    modifier = Modifier.fillMaxSize(),
                    landscapePane = true,
                    onOpenSideComments = { series ->
                        // 再次点击评论按钮关闭评论；打开其他剧集则切换目标
                        onCommentsForChange(if (commentsFor?.id == series.id) null else series)
                    }
                )
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(BorderColor))
            Box(Modifier.weight(1f).fillMaxHeight().background(AppBg)) {
                val commentSeries = commentsFor
                if (commentSeries != null) {
                    LandscapeHomeCommentsPanel(
                        homeState = homeState,
                        player = player,
                        series = commentSeries,
                        onClose = { onCommentsForChange(null) }
                    )
                } else {
                    LandscapeHomeInfoPanel(
                        homeState = homeState,
                        player = player,
                        onPlay = onPlay,
                        onOpenComments = { onCommentsForChange(it) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LandscapeHomeCommentsPanel(
    homeState: HomeFeedState,
    player: PhonePlayer,
    series: Series,
    onClose: () -> Unit,
) {
    var total by remember(series.id) { mutableStateOf(0L) }
    var composerActive by remember(series.id) { mutableStateOf(false) }
    var emojiOpen by remember(series.id) { mutableStateOf(false) }
    val collapseTick by remember(series.id) { mutableIntStateOf(0) }
    val vid = homeState.hintFor(series.id)?.episodeId
        ?: if (player.currentSeries?.id == series.id) player.currentVid else ""
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBg)
            .padding(horizontal = 20.dp, vertical = 20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                if (total > 0) "${formatCount(total)}条评论" else "无评论",
                color = TextMain,
                fontSize = 18.sp,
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
        Spacer(Modifier.height(10.dp))
        key(series.id) {
            CommentPanel(
                player = player,
                modifier = Modifier.fillMaxWidth().weight(1f),
                seriesIdOverride = series.id,
                vidOverride = vid,
                seriesLevel = true,
                onTotalChanged = { total = it },
                onComposerActiveChanged = { composerActive = it },
                onEmojiOpenChanged = { emojiOpen = it },
                collapseTick = collapseTick,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LandscapeHomeInfoPanel(
    homeState: HomeFeedState,
    player: PhonePlayer,
    onPlay: (Series, Detail, Int) -> Unit,
    onOpenComments: (Series) -> Unit,
) {
    val context = LocalContext.current
    val series = player.currentSeries
    val currentDetail = player.currentDetail?.takeIf { it.series.id == series?.id }
    var loadedDetail by remember(series?.id) { mutableStateOf<Detail?>(null) }
    LaunchedEffect(series?.id, currentDetail?.episodes?.size) {
        val s = series ?: return@LaunchedEffect
        kotlinx.coroutines.withTimeoutOrNull(1500L) { AccountManager.refreshCloudHistory() }
        val known = currentDetail
        if (known != null && known.episodes.size > 1) {
            loadedDetail = known
            return@LaunchedEffect
        }
        if (known != null) loadedDetail = known
        val cached = player.cachedDetail(s.id)
        if (cached != null && cached.episodes.isNotEmpty()) {
            loadedDetail = cached
            return@LaunchedEffect
        }
        val fetched = runCatching { homeState.detail(s) }.getOrNull()
        if (fetched != null && fetched.episodes.isNotEmpty()) loadedDetail = fetched
    }
    val detail = loadedDetail?.takeIf { it.series.id == series?.id } ?: currentDetail
    var likeCount by remember(series?.id) { mutableStateOf(0L) }
    var favoriteCount by remember(series?.id) { mutableStateOf(0L) }
    LaunchedEffect(series?.id, detail?.likeCount) { likeCount = detail?.likeCount ?: 0L }
    LaunchedEffect(series?.id, detail?.favoriteCount) { favoriteCount = detail?.favoriteCount ?: 0L }
    var commentTotal by remember(series?.id) { mutableStateOf(0L) }
    LaunchedEffect(series?.id, detail?.episodes?.firstOrNull()) {
        val target = series ?: return@LaunchedEffect
        val firstVid = homeState.hintFor(target.id)?.episodeId
            ?.takeIf { it.matches(Regex("[0-9]{1,30}")) }
            ?: detail?.episodes?.firstOrNull()
            ?: runCatching { homeState.detail(target).episodes.firstOrNull() }.getOrNull()
            ?: return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) { AppCommentPages().read(target.id, firstVid, "", true) }
        }.onSuccess { data ->
            commentTotal = data.optLong("total", 0L)
        }
    }
    val historyIndex = series?.let { s ->
        LocalStore.historyFor(s.id)?.episodeIndex?.coerceIn(0, ((detail?.episodes?.size ?: 1) - 1).coerceAtLeast(0))
    } ?: 0
    val selectedIndex = if (series != null && player.currentSeries?.id == series.id && detail != null) {
        player.currentEpisodeIndex.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
    } else historyIndex
    val watchedSet = if (series != null) LocalStore.watchedFor(series.id) else emptySet()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.dp, vertical = 26.dp)
    ) {
        if (series == null) {
            Box(Modifier.fillMaxWidth().height(280.dp), contentAlignment = Alignment.Center) {
                Text("正在加载推荐内容…", color = TextSub, fontSize = 14.sp)
            }
            return@Column
        }

        val fav = LocalStore.isFavorite(series.id)
        Row(Modifier.fillMaxWidth()) {
            AsyncImage(
                model = series.cover,
                contentDescription = series.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .width(132.dp)
                    .height(176.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF1F2230))
            )
            Spacer(Modifier.width(20.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    series.title,
                    color = TextMain,
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                val meta = listOf(
                    series.tags.trim(),
                    series.badge.trim(),
                    series.officialBadge.trim()
                ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, color = TextSub, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                }
                val total = detail?.episodes?.size ?: 0
                Text(
                    if (total > 0) "第 ${selectedIndex + 1} 集 / 共 $total 集" else "选集加载中…",
                    color = TextSub,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canPlay = detail != null && detail.episodes.isNotEmpty()
                    PillButton(if (canPlay) "播放第${selectedIndex + 1}集" else "加载中…") {
                        val d = detail
                        if (canPlay && d != null) {
                            onPlay(series, d, selectedIndex.coerceIn(0, (d.episodes.size - 1).coerceAtLeast(0)))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (player.danmakuEnabled) Color(0xFF00AE83) else CardBg)
                            .clickable { player.updateDanmakuEnabled(!player.danmakuEnabled) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            if (player.danmakuEnabled) "弹幕 开" else "弹幕 关",
                            color = if (player.danmakuEnabled) Color.White else TextSub,
                            fontSize = 13.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable { onOpenComments(series) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Text(
                            if (commentTotal > 0) "评论 ${formatCount(commentTotal)}" else "无评论",
                            color = TextMain,
                            fontSize = 13.sp
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable {
                                if (!AccountManager.signedIn) {
                                    Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                                } else {
                                    val target = !fav
                                    LocalStore.toggleFavorite(series)
                                    favoriteCount = (favoriteCount + if (target) 1L else -1L).coerceAtLeast(0L)
                                    AccountManager.onFavoriteChanged(series, target)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FavoriteActionIcon(fav, 18.dp)
                            Text(
                                if (favoriteCount > 0) formatCount(favoriteCount) else "收藏",
                                color = if (fav) Color(0xFFFFC107) else TextMain,
                                fontSize = 13.sp
                            )
                        }
                    }
                    val liked = series.id in AccountManager.likedIds
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable {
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
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            LikeActionIcon(liked, 18.dp)
                            Text(
                                if (likeCount > 0) formatCount(likeCount) else "点赞",
                                color = if (liked) Color(0xFFFF3B30) else TextMain,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        if (series.description.isNotBlank()) {
            Spacer(Modifier.height(24.dp))
            Text("简介", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                series.description,
                color = TextSub,
                fontSize = 14.sp,
                lineHeight = 22.sp
            )
        }

        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("选集", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(
                if (detail != null) "共 ${detail.episodes.size} 集" else "",
                color = TextDim,
                fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(12.dp))
        if (detail != null && detail.episodes.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                detail.episodes.forEachIndexed { idx, _ ->
                    val active = series.id == player.currentSeries?.id && idx == player.currentEpisodeIndex
                    val watched = !active && (idx + 1) in watchedSet
                    Box(
                        modifier = Modifier
                            .widthIn(min = 48.dp)
                            .height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) Color(0xFF3A2B22) else CardBg)
                            .clickable { onPlay(series, detail, idx) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "${idx + 1}",
                            color = if (active) Color(0xFFE8A87C) else if (watched) Color(0xFF7D838D) else Color.White,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        } else {
            Text("正在加载选集…", color = TextDim, fontSize = 13.sp)
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "在左侧上下滑动可切换下一部短剧，点击播放按钮进入播放页。",
            color = TextDim,
            fontSize = 12.sp
        )
    }
}
