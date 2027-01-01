package com.xiaobu.hongguo.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun MineSettingsPage(player: PhonePlayer, modifier: Modifier = Modifier) {
    var showUpdateDialog by remember { mutableStateOf(false) }
    var resumeAfterUpdateDialog by remember { mutableStateOf(false) }
    LaunchedEffect(showUpdateDialog) {
        if (showUpdateDialog) {
            resumeAfterUpdateDialog = false
            while (true) {
                if (player.playing) {
                    resumeAfterUpdateDialog = true
                    player.pauseForBackground()
                }
                delay(100)
            }
        } else if (resumeAfterUpdateDialog) {
            resumeAfterUpdateDialog = false
            player.resumeFromBackground()
        }
    }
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

            NasSyncSection()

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

@Composable
private fun NasSyncSection() {
    var showDialog by remember { mutableStateOf(false) }
    val busy = WatchSyncManager.busy
    SettingsSection("多端同步") {
        Text(
            "连接 NAS 后，同一红果账号的已看集数会在手机、平板、TV 和网页端同步；打开一集即记为已看，删除历史不会删除已看集合",
            color = TextSub,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("NAS 地址", color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(3.dp))
                Text(
                    AppSettings.nasUrl.ifBlank { "未配置" },
                    color = if (AppSettings.nasUrl.isBlank()) TextSub else Color.White,
                    fontSize = 13.sp,
                    maxLines = 2
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .clickable { showDialog = true }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (AppSettings.nasUrl.isBlank()) "设置地址" else "修改地址",
                    color = Color(0xFF14161D),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (busy || AppSettings.nasUrl.isBlank()) Color(0xFF242733) else Color.White)
                    .clickable(enabled = !busy && AppSettings.nasUrl.isNotBlank()) {
                        WatchSyncManager.syncNow()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (busy) "同步中..." else "立即同步",
                    color = if (busy || AppSettings.nasUrl.isBlank()) Color(0xFF565C6B) else Color(0xFF14161D),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        val statusLine = when {
            AppSettings.nasUrl.isBlank() -> "未配置 NAS 地址"
            busy -> WatchSyncManager.statusText.ifBlank { "正在同步..." }
            WatchSyncManager.statusText.isNotBlank() -> WatchSyncManager.statusText
            WatchSyncManager.connected -> "已连接"
            else -> "已配置 NAS 地址（启动或登录后自动同步）"
        }
        Text(
            statusLine,
            color = if (WatchSyncManager.connected) Color(0xFF00C896) else TextSub,
            fontSize = 12.sp
        )
        val accountText = AccountManager.profile?.let { "当前红果账号：${it.nickname}" }
            ?: "未登录红果账号（登录后自动同步）"
        Text(accountText, color = TextSub, fontSize = 12.sp)
    }
    if (showDialog) {
        NasAddressDialog(
            initialUrl = AppSettings.nasUrl,
            onDismiss = { showDialog = false },
            onConnected = { showDialog = false }
        )
    }
}

private data class NasAddressParts(val scheme: String, val host: String, val port: String)

private fun parseNasAddress(raw: String): NasAddressParts {
    var value = raw.trim()
    var scheme = "http://"
    val lower = value.lowercase()
    if (lower.startsWith("https://")) {
        scheme = "https://"
        value = value.substring(8)
    } else if (lower.startsWith("http://")) {
        scheme = "http://"
        value = value.substring(7)
    }
    value = value.substringBefore("/").trim()
    var host = value
    var port = ""
    if (value.startsWith("[")) {
        val end = value.indexOf(']')
        if (end > 0) {
            host = value.substring(0, end + 1)
            val rest = value.substring(end + 1)
            if (rest.startsWith(":")) port = rest.substring(1)
        }
    } else {
        val idx = value.lastIndexOf(':')
        if (idx > 0 && value.indexOf(':') == idx) {
            val p = value.substring(idx + 1)
            if (p.all { it.isDigit() }) {
                host = value.substring(0, idx)
                port = p
            }
        }
    }
    return NasAddressParts(scheme, host, port)
}

private fun stripNasHost(raw: String): String {
    var value = raw.trim()
    val lower = value.lowercase()
    if (lower.startsWith("https://")) value = value.substring(8)
    else if (lower.startsWith("http://")) value = value.substring(7)
    return value.substringBefore("/").trim().trimEnd('/')
}

private fun buildNasBaseUrl(scheme: String, host: String, port: String): String {
    val safeScheme = if (scheme.lowercase().startsWith("https://")) "https://" else "http://"
    val safeHost = stripNasHost(host)
    val cleanPort = port.trim()
    return if (cleanPort.isEmpty()) "$safeScheme$safeHost" else "$safeScheme$safeHost:$cleanPort"
}

@Composable
private fun NasAddressDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onConnected: () -> Unit
) {
    val initial = remember { parseNasAddress(initialUrl) }
    var scheme by remember { mutableStateOf(initial.scheme) }
    var schemeMenuOpen by remember { mutableStateOf(false) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port) }
    var error by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf(false) }

    fun submit() {
        if (connecting) return
        val hostClean = stripNasHost(host)
        if (hostClean.isBlank()) {
            error = "请输入 NAS 服务地址"
            return
        }
        val portClean = port.trim()
        if (portClean.isNotEmpty()) {
            val number = portClean.toIntOrNull()
            if (number == null || number !in 1..65535) {
                error = "请输入正确的端口，例如 8898，或留空使用协议默认端口"
                return
            }
        }
        error = ""
        connecting = true
        val baseUrl = buildNasBaseUrl(scheme, hostClean, portClean)
        WatchSyncManager.connectAndSync(baseUrl) { ok, message ->
            connecting = false
            if (ok) onConnected() else error = message.ifBlank { "连接失败，请检查地址、端口和 NAS 服务是否开启" }
        }
    }

    Dialog(
        onDismissRequest = { if (!connecting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardBg)
                    .border(1.dp, Color(0xFF2C3040), RoundedCornerShape(20.dp))
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("连接 NAS 服务", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text(
                    "选择协议并填写地址，端口可留空（使用协议默认端口）",
                    color = TextSub,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                Text("服务地址", color = TextSub, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box {
                        Row(
                            modifier = Modifier
                                .height(50.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF20232E))
                                .clickable { schemeMenuOpen = true }
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(scheme, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("▼", color = TextSub, fontSize = 10.sp)
                        }
                        DropdownMenu(
                            expanded = schemeMenuOpen,
                            onDismissRequest = { schemeMenuOpen = false }
                        ) {
                            listOf("http://", "https://").forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option, color = Color.White, fontSize = 13.sp) },
                                    onClick = {
                                        scheme = option
                                        schemeMenuOpen = false
                                        error = ""
                                    }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it; error = "" },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("192.168.1.2 或 nas.example.com", color = TextDim, fontSize = 12.sp) },
                        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.White,
                            unfocusedBorderColor = Color(0xFF2C3040),
                            focusedContainerColor = Color(0xFF20232E),
                            unfocusedContainerColor = Color(0xFF20232E),
                            cursorColor = Color.White
                        )
                    )
                }
                Text("端口", color = TextSub, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                OutlinedTextField(
                    value = port,
                    onValueChange = { value -> port = value.filter { it.isDigit() }; error = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("例如 8898（可留空）", color = TextDim, fontSize = 12.sp) },
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color(0xFF2C3040),
                        focusedContainerColor = Color(0xFF20232E),
                        unfocusedContainerColor = Color(0xFF20232E),
                        cursorColor = Color.White
                    )
                )
                if (error.isNotBlank()) {
                    Text(error, color = Color(0xFFFF98A9), fontSize = 12.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF2A2E3A))
                            .clickable(enabled = !connecting) { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("取消", color = Color.White, fontSize = 13.sp)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1.2f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (connecting) Color(0xFF565C6B) else Color.White)
                            .clickable(enabled = !connecting) { submit() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (connecting) "连接中..." else "连接并同步",
                            color = if (connecting) Color(0xFFE0E0E0) else Color(0xFF14161D),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(
                    "支持局域网和公网地址；公网建议使用 HTTPS；端口留空时使用协议默认端口",
                    color = TextDim,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}
