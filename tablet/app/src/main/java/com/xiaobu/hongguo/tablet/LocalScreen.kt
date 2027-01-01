package com.xiaobu.hongguo.tablet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.hongguotv.core.Series
import kotlinx.coroutines.launch

@Composable
fun LocalScreen(onOpenCached: (Series, List<Series>) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var cachedSelecting by remember { mutableStateOf(false) }
    var selectedCached by remember { mutableStateOf(setOf<String>()) }
    var taskSelecting by remember { mutableStateOf(false) }
    var selectedTasks by remember { mutableStateOf(setOf<String>()) }
    var expandedTaskId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteMessage by remember { mutableStateOf<String?>(null) }
    var pendingDeleteAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun askDelete(message: String, action: () -> Unit) {
        pendingDeleteMessage = message
        pendingDeleteAction = action
    }

    val cachedList = DownloadManager.cached.sortedByDescending { it.createdAt }
    val taskList = DownloadManager.tasks.sortedByDescending { it.createdAt }
    val cachedGridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val cachedScope = androidx.compose.runtime.rememberCoroutineScope()
    val showCachedBackToTop by remember {
        androidx.compose.runtime.derivedStateOf {
            tab == 0 && !cachedSelecting && cachedList.isNotEmpty() && cachedGridState.firstVisibleItemIndex >= 10
        }
    }

    fun clearSelection() {
        cachedSelecting = false
        selectedCached = emptySet()
        taskSelecting = false
        selectedTasks = emptySet()
    }
    // 多选模式下系统返回键/返回手势先退出选择模式，不退出页面/应用
    BackHandler(enabled = cachedSelecting || taskSelecting) { clearSelection() }

    if (pendingDeleteMessage != null) {
        LocalDeleteConfirmDialog(
            message = pendingDeleteMessage ?: "",
            onDismiss = {
                pendingDeleteMessage = null
                pendingDeleteAction = null
            },
            onConfirm = {
                val action = pendingDeleteAction
                pendingDeleteMessage = null
                pendingDeleteAction = null
                action?.invoke()
            }
        )
    }
    val swipeThreshold = with(LocalDensity.current) { 56.dp.toPx() }
    Box(
        Modifier
            .fillMaxSize()
            .background(AppBg)
            .pointerInput(tab, cachedSelecting, taskSelecting) {
                var totalX = 0f
                detectHorizontalDragGestures(
                    onDragStart = { totalX = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        totalX += dragAmount
                        if (kotlin.math.abs(totalX) > 12f) change.consume()
                    },
                    onDragEnd = {
                        if (totalX <= -swipeThreshold && tab == 0) {
                            tab = 1
                            clearSelection()
                        } else if (totalX >= swipeThreshold && tab == 1) {
                            tab = 0
                            clearSelection()
                        }
                    },
                    onDragCancel = { totalX = 0f }
                )
            }
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶部：一分为二平分标签
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 38.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LocalTabChip("已缓存", selected = tab == 0, modifier = Modifier.weight(1f)) {
                    tab = 0
                    clearSelection()
                }
                LocalTabChip("下载中", selected = tab == 1, modifier = Modifier.weight(1f)) {
                    tab = 1
                    clearSelection()
                }
            }

            if (tab == 0) {
                Box(Modifier.fillMaxSize()) {
                    if (cachedList.isEmpty()) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("暂无已缓存剧集", color = TextSub, fontSize = 14.sp)
                            Spacer(Modifier.height(6.dp))
                            Text("下载完成的剧集会显示在这里", color = TextDim, fontSize = 12.sp)
                        }
                    } else {
                        val cachedSeriesQueue = cachedList.map { it.series }
                        LazyVerticalGrid(
                            state = cachedGridState,
                            columns = GridCells.Fixed(adaptiveGridColumns(portrait = 3, landscape = 5)),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp
                            ),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(cachedList, key = { it.id }) { task ->
                                val selected = task.id in selectedCached
                                CachedPosterCard(
                                    task = task,
                                    selected = selected,
                                    selecting = cachedSelecting,
                                    onClick = {
                                        if (cachedSelecting) {
                                            selectedCached = if (selected) selectedCached - task.id else selectedCached + task.id
                                        } else {
                                            onOpenCached(task.series, cachedSeriesQueue)
                                        }
                                    },
                                    onLongClick = {
                                        cachedSelecting = true
                                        selectedCached = selectedCached + task.id
                                    }
                                )
                            }
                        }
                    }
                    BackToTopFloatingButton(
                        visible = showCachedBackToTop,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 100.dp),
                        onClick = { cachedScope.launch { cachedGridState.animateScrollToItem(0) } }
                    )
                    if (cachedSelecting) {
                        LocalSelectionBar(
                            selectedCount = selectedCached.size,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            onSelectAll = { selectedCached = cachedList.map { it.id }.toSet() },
                            onCancel = { clearSelection() },
                            onDelete = {
                                val ids = selectedCached
                                askDelete("确定删除选中的 ${ids.size} 个已缓存剧集吗？\n将同时删除本地文件，删除后无法恢复。") {
                                    DownloadManager.deleteCachedTasks(ids)
                                    clearSelection()
                                }
                            }
                        )
                    }
                }
            } else {
                Box(Modifier.fillMaxSize()) {
                    if (taskList.isEmpty()) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("暂无下载任务", color = TextSub, fontSize = 14.sp)
                            Spacer(Modifier.height(6.dp))
                            Text("在播放页点击下载后会显示在这里", color = TextDim, fontSize = 12.sp)
                        }
                    } else {
                        LazyColumn(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            if (!taskSelecting) {
                                item(key = "task-actions") {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        LocalSmallButton("全部开始") { DownloadManager.startAll() }
                                        Spacer(Modifier.width(8.dp))
                                        LocalSmallButton("全部暂停") { DownloadManager.pauseAll() }
                                    }
                                }
                            }
                            items(taskList, key = { it.id }) { task ->
                                val selected = task.id in selectedTasks
                                DownloadTaskCard(
                                    task = task,
                                    selected = selected,
                                    selecting = taskSelecting,
                                    expanded = expandedTaskId == task.id,
                                    onClickInfo = {
                                        if (taskSelecting) {
                                            selectedTasks = if (selected) selectedTasks - task.id else selectedTasks + task.id
                                        } else {
                                            expandedTaskId = if (expandedTaskId == task.id) null else task.id
                                        }
                                    },
                                    onLongClickInfo = {
                                        taskSelecting = true
                                        selectedTasks = selectedTasks + task.id
                                    },
                                    onDelete = {
                                        askDelete("确定删除《${task.series.title}》第${task.season}季的下载任务吗？\n将停止下载并删除已下载分集和半成品文件。") {
                                            DownloadManager.deleteTask(task.id)
                                            if (expandedTaskId == task.id) expandedTaskId = null
                                        }
                                    },
                                    showActions = !taskSelecting
                                )
                            }
                        }
                    }
                    if (taskSelecting) {
                        LocalSelectionBar(
                            selectedCount = selectedTasks.size,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            onSelectAll = { selectedTasks = taskList.map { it.id }.toSet() },
                            onCancel = { clearSelection() },
                            onDelete = {
                                val ids = selectedTasks
                                askDelete("确定删除选中的 ${ids.size} 个下载任务吗？\n将停止下载并删除全部相关分集文件，删除后无法恢复。") {
                                    DownloadManager.deleteTasks(ids)
                                    if (expandedTaskId in ids) expandedTaskId = null
                                    clearSelection()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalTabChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) Color.White else Color(0xFF2A2E3A))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (selected) Color(0xFF14161D) else TextSub,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun CachedPosterCard(
    task: DownloadTask,
    selected: Boolean,
    selecting: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val series = task.series
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(CardBg)
            .pointerInput(task.id, selecting, selected) {
                detectTapGestures(onTap = { onClick() }, onLongPress = { onLongClick() })
            }
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF1F2230))) {
            AsyncImage(
                model = series.cover,
                contentDescription = series.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            val badge = series.officialBadge.trim()
            if (badge.isNotBlank()) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (badge.contains("新剧") || badge.contains("今日上新")) Color(0xFF00AE83) else Accent)
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            Text(
                "第${task.season}季",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
            Text(
                "共${task.episodes.size}集",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
            Text(
                DownloadManager.formatSize(DownloadManager.cachedTotalBytes(task)),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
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
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (selected) Accent else Color(0x66000000))
                            .border(1.5.dp, Color.White, RoundedCornerShape(999.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) Text("✓", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 5.dp)) {
            Text(
                series.title,
                color = TextMain,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "第${task.season}季 · 共${task.episodes.size}集",
                color = TextSubtle(),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun TextSubtle(): Color = Color(0xFF9AA0AD)

@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    selected: Boolean,
    selecting: Boolean,
    expanded: Boolean,
    onClickInfo: () -> Unit,
    onLongClickInfo: () -> Unit,
    onDelete: () -> Unit,
    showActions: Boolean
) {
    val progress = DownloadManager.taskProgress(task)
    val failedCount = task.episodes.count { it.state == DownloadEpisodeState.FAILED }
    val active = DownloadManager.isTaskActive(task)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0xFF242A3B) else CardBg)
            .border(1.dp, if (selected) Accent else Color(0x22FFFFFF), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(task.id, selecting, selected) {
                        detectTapGestures(onTap = { onClickInfo() }, onLongPress = { onLongClickInfo() })
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(60.dp)
                        .height(80.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1F2230))
                ) {
                    AsyncImage(
                        model = task.series.cover,
                        contentDescription = task.series.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x66000000)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("✓", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text(
                        "第${task.season}季",
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xAA000000))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        task.series.title,
                        color = TextMain,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "第${task.season}季 · 共${task.episodes.size}集" +
                            (if (failedCount > 0) " · $failedCount 集失败" else "") +
                            (if (task.paused) " · 已暂停" else ""),
                        color = if (failedCount > 0) Color(0xFFFF8A8A) else TextSubtle(),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val downloadedBytes = DownloadManager.taskDownloadedBytes(task)
                    val totalBytes = DownloadManager.taskTotalBytes(task)
                    Text(
                        DownloadManager.formatSize(downloadedBytes) + "/" +
                            if (totalBytes > 0L) DownloadManager.formatSize(totalBytes) else "计算中",
                        color = Color(0xFFB9C0D0),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(6.dp))
                    LocalProgressBar(progress = progress, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${(progress * 100).toInt()}% · ${if (expanded) "点击收起" else "点击展开"}",
                        color = TextSubtle(),
                        fontSize = 11.sp
                    )
                }
            }
            if (showActions) {
                Spacer(Modifier.width(6.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LocalSmallButton(if (active) "暂停" else "开始") {
                        if (active) DownloadManager.pauseTask(task.id) else DownloadManager.startTask(task.id)
                    }
                    LocalSmallButton("删除", danger = true, onClick = onDelete)
                }
            }
        }
        if (expanded) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                task.episodes.sortedBy { it.order }.forEach { ep ->
                    val epProgress = when (ep.state) {
                        DownloadEpisodeState.DONE -> 1f
                        DownloadEpisodeState.DOWNLOADING -> ep.progress
                        else -> 0f
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "第${ep.order}集",
                            color = TextSub,
                            fontSize = 12.sp,
                            modifier = Modifier.width(58.dp)
                        )
                        LocalProgressBar(progress = epProgress, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        val stateText = when (ep.state) {
                            DownloadEpisodeState.DONE -> "已完成"
                            DownloadEpisodeState.DOWNLOADING -> "${(ep.progress * 100).toInt()}%"
                            DownloadEpisodeState.FAILED -> "失败"
                            DownloadEpisodeState.PENDING -> ep.error ?: "等待"
                        }
                        Text(
                            stateText,
                            color = when (ep.state) {
                                DownloadEpisodeState.DONE -> Color(0xFF5FE0C0)
                                DownloadEpisodeState.FAILED -> Color(0xFFFF8A8A)
                                DownloadEpisodeState.DOWNLOADING -> TextMain
                                else -> TextDim
                            },
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(64.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(4.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0x33FFFFFF))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(Accent)
        )
    }
}

@Composable
private fun LocalSmallButton(
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    Text(
        label,
        color = if (danger) Color(0xFFFF8A8A) else Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (danger) Color(0x33FF4D4D) else Color(0xFF2A2E3A))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun LocalSelectionBar(
    selectedCount: Int,
    modifier: Modifier = Modifier,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = modifier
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
        LocalSmallButton("全选", onClick = onSelectAll)
        LocalSmallButton("取消", onClick = onCancel)
        LocalSmallButton("删除", danger = true, onClick = onDelete)
    }
}


@Composable
private fun LocalDeleteConfirmDialog(
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF1B1D27))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
                .padding(20.dp)
        ) {
            Text("确认删除", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Text(
                message,
                color = Color(0xFFD5D8E2),
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0xFF2A2E3A))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Text("取消", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0xFFFF4D4D))
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center
                ) {
                    Text("删除", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
