package com.xiaobu.hongguo.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private fun decodeQrImage(dataUrl: String): Bitmap? = runCatching {
    val raw = if (dataUrl.contains("base64,")) dataUrl.substringAfter("base64,") else dataUrl
    val bytes = Base64.decode(raw, Base64.DEFAULT)
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()

@Composable
fun LoginDialog(
    onDismiss: () -> Unit,
    onSignedIn: (String, AccountInfo) -> Unit
) {
    val scope = rememberCoroutineScope()
    var loginId by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("loading") }
    var errorMessage by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }
    var starting by remember { mutableStateOf(false) }
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(refreshTick) {
        starting = true
        status = "loading"
        errorMessage = ""
        loginId = ""
        qrBitmap = null
        val result = runCatching { ApiClient.startQrLogin() }
        val started = result.getOrNull()
        if (started == null) {
            status = "error"
            errorMessage = result.exceptionOrNull()?.message ?: "获取二维码失败，请稍后重试"
        } else {
            loginId = started.loginId
            val bitmap = decodeQrImage(started.image)
            qrBitmap = bitmap
            if (bitmap == null) {
                status = "error"
                errorMessage = "二维码图片解析失败，请刷新重试"
            } else {
                status = "pending"
            }
        }
        starting = false
    }

    LaunchedEffect(loginId) {
        val id = loginId
        if (id.isBlank()) return@LaunchedEffect
        var failures = 0
        while (isActive) {
            delay(2500)
            val result = runCatching { ApiClient.pollQrLogin(id) }
            val poll = result.getOrNull()
            if (poll == null) {
                failures += 1
                if (failures >= 5) {
                    status = "error"
                    errorMessage = result.exceptionOrNull()?.message ?: "查询扫码状态失败，请重试"
                    break
                }
                continue
            }
            failures = 0
            when (poll.status) {
                "signed-in" -> {
                    val token = poll.token
                    val account = poll.account
                    if (token.isNotBlank() && account != null) {
                        status = "signed-in"
                        onSignedIn(token, account)
                    } else {
                        status = "error"
                        errorMessage = "登录信息不完整，请刷新二维码重试"
                    }
                    break
                }
                "expired" -> {
                    status = "expired"
                    errorMessage = "二维码已过期，请刷新后重试"
                    break
                }
                "cancelled" -> {
                    status = "cancelled"
                    errorMessage = "扫码已取消，请刷新二维码"
                    break
                }
                "pending" -> Unit
                else -> Unit
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { closeFocus.requestFocus() }
    }

    fun closeDialog() {
        if (loginId.isNotBlank()) {
            val id = loginId
            scope.launch { ApiClient.cancelLogin(id) }
        }
        onDismiss()
    }

    fun refreshQr() {
        if (loginId.isNotBlank()) {
            val id = loginId
            scope.launch { ApiClient.cancelLogin(id) }
        }
        refreshTick++
    }

    Dialog(
        onDismissRequest = { closeDialog() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .width(640.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(20.dp))
                .padding(24.dp)
        ) {
            Text("红果账号登录", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(
                    modifier = Modifier
                        .size(230.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    val bitmap = qrBitmap
                    if (bitmap != null && status != "expired" && status != "cancelled" && status != "error") {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "登录二维码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp)
                        )
                    } else if (starting || status == "loading") {
                        CircularProgressIndicator(color = Accent)
                    } else {
                        Text(
                            if (status == "expired") "二维码已过期" else "二维码不可用",
                            color = Color(0xFF333333),
                            fontSize = 16.sp
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("请使用红果 App 扫码登录", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "打开红果 App，扫描左侧二维码并在手机上确认登录。\n登录后收藏、预约、历史等会绑定当前红果账号。",
                        color = TextSub,
                        fontSize = 14.sp,
                        lineHeight = 21.sp
                    )
                    Text(
                        when {
                            status == "pending" -> "等待扫码…"
                            status == "loading" -> "正在获取二维码…"
                            status == "signed-in" -> "登录成功"
                            errorMessage.isNotBlank() -> errorMessage
                            else -> ""
                        },
                        color = if (status == "signed-in") Color(0xFF7EE787) else if (errorMessage.isNotBlank()) Color(0xFFFF98A9) else TextSub,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccountDialogButton(
                    label = "关闭",
                    focusRequester = closeFocus,
                    onClick = { closeDialog() }
                )
                AccountDialogButton(
                    label = "刷新二维码",
                    onClick = { refreshQr() }
                )
            }
        }
    }
}

@Composable
fun AccountInfoDialog(
    account: AccountInfo,
    onDismiss: () -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var loggingOut by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val closeFocus = remember { FocusRequester() }
    val confirmCancelFocus = remember { FocusRequester() }

    fun performLogout() {
        if (loggingOut) return
        loggingOut = true
        scope.launch {
            runCatching { ApiClient.logoutAccount() }
            loggingOut = false
            onLogout()
            onDismiss()
        }
    }

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { closeFocus.requestFocus() }
    }
    LaunchedEffect(showLogoutConfirm) {
        if (showLogoutConfirm) {
            delay(120)
            runCatching { confirmCancelFocus.requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = { if (!loggingOut) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        if (showLogoutConfirm) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardBg)
                    .border(1.dp, BorderColor, RoundedCornerShape(20.dp))
                    .padding(24.dp)
            ) {
                Text("退出登录", color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("确定退出当前红果账号吗？", color = TextSub, fontSize = 15.sp, lineHeight = 22.sp)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccountDialogButton(
                        label = "取消",
                        focusRequester = confirmCancelFocus,
                        onClick = { if (!loggingOut) showLogoutConfirm = false }
                    )
                    AccountDialogButton(
                        label = if (loggingOut) "正在退出…" else "退出登录",
                        onClick = { performLogout() }
                    )
                }
            }
        } else Column(
            modifier = Modifier
                .width(480.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(20.dp))
                .padding(24.dp)
        ) {
            Text("红果账号", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (account.avatar.isNotBlank()) {
                    AsyncImage(
                        model = ApiClient.avatarProxyUrl(account.avatar),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        placeholder = painterResource(id = R.drawable.app_icon),
                        error = painterResource(id = R.drawable.app_icon),
                        fallback = painterResource(id = R.drawable.app_icon),
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.app_icon),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        account.nickname.ifBlank { "红果用户" },
                        color = TextMain,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (account.id.isNotBlank()) {
                        Text("账号 ID：${account.id}", color = TextSub, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "已登录红果账号，收藏、预约、观看历史和搜索历史将绑定当前账号。",
                color = TextSub,
                fontSize = 14.sp,
                lineHeight = 21.sp
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccountDialogButton(
                    label = "关闭",
                    focusRequester = closeFocus,
                    onClick = onDismiss
                )
                AccountDialogButton(
                    label = "退出登录",
                    onClick = { if (!loggingOut) showLogoutConfirm = true }
                )
            }
        }
    }
}

@Composable
private fun AccountDialogButton(
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var base = modifier
    if (focusRequester != null) base = base.focusRequester(focusRequester)
    Box(
        modifier = base
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) CardBgHover else AppBgSoft)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = TextMain, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
