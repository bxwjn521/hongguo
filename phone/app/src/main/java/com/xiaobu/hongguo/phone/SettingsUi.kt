package com.xiaobu.hongguo.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun MineSettingsPage(player: PhonePlayer, modifier: Modifier = Modifier) {
    var showUpdateDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val localVersion = remember { AppUpdateManager.localVersion(context).second.ifBlank { "0.1.0" } }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            SettingsSection("播放设置") {
                SettingsToggleRow(
                    title = "弹幕",
                    subtitle = "控制播放时是否显示弹幕",
                    checked = player.danmakuEnabled,
                    onCheckedChange = { player.updateDanmakuEnabled(it) }
                )
                if (player.danmakuEnabled) {
                    SettingsAdjustRow(
                        "显示行数", "${player.danmakuRows}行", "少", "多",
                        { player.changeDanmakuRows(-1) }, { player.changeDanmakuRows(1) }
                    )
                    SettingsAdjustRow(
                        "字号", "${player.danmakuFontSize}号", "小", "大",
                        { player.changeDanmakuFontSize(-1) }, { player.changeDanmakuFontSize(1) }
                    )
                    SettingsAdjustRow(
                        "滚动速度", "${player.danmakuScrollSeconds}秒", "慢", "快",
                        { player.changeDanmakuSpeed(1) }, { player.changeDanmakuSpeed(-1) }
                    )
                    SettingsAdjustRow(
                        "不透明度", "${Math.round(player.danmakuOpacity * 100)}%", "低", "高",
                        { player.changeDanmakuOpacity(-0.01f) }, { player.changeDanmakuOpacity(0.01f) }
                    )
                }
                SettingsDivider()
                Text("倍速", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f, 3f).chunked(3).forEach { rowRates ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowRates.forEach { rate ->
                            val selected = kotlin.math.abs(player.playbackRate - rate) < 0.01f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Color.White else CardBg)
                                    .clickable { player.setRate(rate) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    settingRateLabel(rate),
                                    color = if (selected) Color(0xFF14161D) else Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                        repeat(3 - rowRates.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            SettingsSection("下载设置") {
                SettingsToggleRow(
                    title = "允许使用移动数据下载",
                    subtitle = "关闭后仅在 WiFi 下下载；未完成的任务在连接 WiFi 后会自动继续下载",
                    checked = AppSettings.allowMobileDownload,
                    onCheckedChange = { enabled ->
                        AppSettings.updateAllowMobileDownload(enabled)
                        DownloadManager.onNetworkPolicyChanged()
                    }
                )
            }

            SettingsSection("首页推荐") {
                SettingsToggleRow(
                    title = "个性化推荐",
                    subtitle = if (AppSettings.personalizedFeed) "使用当前账号的个性化推荐流" else "使用默认推荐流",
                    checked = AppSettings.personalizedFeed,
                    onCheckedChange = { AppSettings.updatePersonalizedFeed(it) }
                )
                Text(
                    "对 AI、真人、推荐三个标签均生效",
                    color = TextDim,
                    fontSize = 12.sp
                )
                SettingsDivider()
                Text("推荐流来源", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsSourceOption(
                        label = RecommendSource.HONGGUO.label,
                        selected = AppSettings.recommendSource == RecommendSource.HONGGUO,
                        enabled = AccountManager.signedIn,
                        modifier = Modifier.weight(1f),
                        onClick = { AppSettings.updateRecommendSource(RecommendSource.HONGGUO) }
                    )
                    SettingsSourceOption(
                        label = RecommendSource.TOMATO.label,
                        selected = AppSettings.recommendSource == RecommendSource.TOMATO,
                        enabled = TomatoAccountManager.signedIn,
                        modifier = Modifier.weight(1f),
                        onClick = { AppSettings.updateRecommendSource(RecommendSource.TOMATO) }
                    )
                }
            }

            TomatoSettingsCard()

            SettingsSection("关于") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "当前版本 v$localVersion",
                        color = TextSub,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "检查更新",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF2A2E3A))
                            .clickable { showUpdateDialog = true }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
    if (showUpdateDialog) {
        AppUpdateDialog(onDismiss = { showUpdateDialog = false })
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CardBg)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SettingsSourceOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = when {
        !enabled -> Color(0xFF242733)
        selected -> Color.White
        else -> Color(0xFF2A2E3A)
    }
    val textColor = when {
        !enabled -> Color(0xFF565C6B)
        selected -> Color(0xFF14161D)
        else -> Color.White
    }
    Box(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = if (selected && enabled) FontWeight.Bold else FontWeight.Normal
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, color = TextSub, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        Spacer(Modifier.widthIn(min = 10.dp))
        Text(
            if (checked) "开启" else "关闭",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (checked) Color(0xFF00AE83) else Color(0xFF2A2E3A))
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun holdRepeatClickModifier(onClick: () -> Unit): Modifier {
    val latestClick = rememberUpdatedState(onClick)
    return Modifier.pointerInput(Unit) {
        detectTapGestures(
            onPress = {
                latestClick.value()
                coroutineScope {
                    val repeatJob = launch {
                        delay(350)
                        while (isActive) {
                            latestClick.value()
                            delay(100)
                        }
                    }
                    try { tryAwaitRelease() } finally { repeatJob.cancel() }
                }
            }
        )
    }
}

@Composable
private fun SettingsAdjustRow(
    label: String,
    value: String,
    minusLabel: String,
    plusLabel: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextSub, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(
            minusLabel,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF2A2E3A))
                .then(holdRepeatClickModifier(onMinus))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        )
        Text(
            value,
            color = TextMain,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 58.dp)
        )
        Text(
            plusLabel,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF2A2E3A))
                .then(holdRepeatClickModifier(onPlus))
                .padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF2C3040)))
}

private fun settingRateLabel(rate: Float): String {
    val text = if (rate % 1f == 0f) String.format(Locale.US, "%.1f", rate)
    else String.format(Locale.US, "%.2f", rate).trimEnd('0').trimEnd('.')
    return "${text}x"
}
