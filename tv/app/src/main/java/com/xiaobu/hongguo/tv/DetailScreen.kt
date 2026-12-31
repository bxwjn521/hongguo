package com.xiaobu.hongguo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

@Composable
fun DetailScreen(
    initial: Drama,
    onBack: () -> Unit,
    onPlay: (SeriesDetail, Int) -> Unit
) {
    var detail by remember { mutableStateOf<SeriesDetail?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedEpisode by remember { mutableStateOf(1) }
    val playFocus = remember { FocusRequester() }

    BackHandler { onBack() }

    LaunchedEffect(initial.seriesId) {
        loading = true
        runCatching { ApiClient.getSeriesDetail(initial.seriesId, initial) }
            .onSuccess {
                detail = it
                selectedEpisode = it.savedEpisodeIndex.takeIf { idx -> it.episodes.any { ep -> ep.index == idx } }
                    ?: it.episodes.firstOrNull()?.index ?: 1
            }
            .onFailure { error = it.message ?: "剧集详情加载失败" }
        loading = false
    }

    LaunchedEffect(detail != null) {
        if (detail != null) runCatching { playFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF171A24), AppBg, Color(0xFF0B0C10))
                )
            )
    ) {
        when {
            loading -> CenterState { CircularProgressIndicator(color = Accent) }
            error != null || detail == null -> CenterState {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(error ?: "剧集详情为空", color = TextSub, fontSize = 17.sp)
                    Spacer(Modifier.height(18.dp))
                    SimpleActionButton(label = "返回", primary = true, onClick = onBack)
                }
            }
            else -> {
                val data = detail!!
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 38.dp, vertical = 28.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.width(300.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(3f / 4f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF12141A))
                                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
                        ) {
                            AsyncImage(
                                model = data.cover.ifBlank { initial.cover },
                                contentDescription = data.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            data.badge?.takeIf { it.isNotBlank() }?.let { badge ->
                                BadgePill(
                                    text = badge,
                                    color = parseCssColorPublic(data.badgeColor),
                                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(34.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SimpleIconButton(onClick = onBack) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = TextMain)
                            }
                            Spacer(Modifier.width(10.dp))
                            Text("返回", color = TextSub, fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            data.title,
                            color = TextMain,
                            fontSize = 34.sp,
                            lineHeight = 41.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                if (data.total > 0) "全 ${data.total} 集" else "短剧",
                                color = TextSub,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (data.savedEpisodeIndex > 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AccentSoft)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text("上次看到第 ${data.savedEpisodeIndex} 集", color = Color(0xFFFFB3C0), fontSize = 13.sp)
                                }
                            }
                            data.tags.take(4).forEach { tag ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color(0x1AFFFFFF))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(tag, color = TextSub, fontSize = 13.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            data.intro.ifBlank { "暂无简介" },
                            color = TextSub,
                            fontSize = 16.sp,
                            lineHeight = 25.sp,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(20.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            PlayActionButton(
                                label = "立即播放 · 第 $selectedEpisode 集",
                                modifier = Modifier.focusRequester(playFocus),
                                onClick = { onPlay(data, selectedEpisode) }
                            )
                            Text("选集", color = TextSub, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                        Spacer(Modifier.height(14.dp))
                        if (data.episodes.isNotEmpty()) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 62.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(142.dp),
                                contentPadding = PaddingValues(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(data.episodes, key = { it.index }) { ep ->
                                    EpisodeButton(
                                        index = ep.index,
                                        selected = ep.index == selectedEpisode,
                                        watched = ep.index in data.savedWatchedIndexes,
                                        onClick = { onPlay(data, ep.index) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun parseCssColorPublic(value: String?): Color? {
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
private fun PlayActionButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .height(52.dp)
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(14.dp))
            .background(Accent)
            .border(
                width = if (focused) 3.dp else 0.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EpisodeButton(index: Int, selected: Boolean, watched: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .height(38.dp)
            .graphicsLayer {
                val s = if (focused) 1.08f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(9.dp))
            .background(
                when {
                    selected -> Accent
                    focused -> CardBgHover
                    else -> AppBgSoft
                }
            )
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    selected -> Color(0x88FFFFFF)
                    else -> BorderColor
                },
                shape = RoundedCornerShape(9.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(index.toString(), color = if (!selected && watched) Color(0xFF7D838D) else Color.White, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
fun SimpleIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size(42.dp)
            .graphicsLayer {
                val s = if (focused) 1.08f else 1f
                scaleX = s; scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) CardBgHover else CardBg)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
fun SimpleActionButton(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) Accent else AppBgSoft)
            .border(
                if (focused) 2.5.dp else 1.dp,
                if (focused) Color.White else BorderColor,
                RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}
