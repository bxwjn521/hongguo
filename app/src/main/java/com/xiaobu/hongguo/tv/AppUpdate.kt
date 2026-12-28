package com.xiaobu.hongguo.tv

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val sha256: String,
    val notes: String
)

object AppUpdateManager {
    private const val REPO = "bxwjn521/hongguo"
    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun localVersion(context: Context): Pair<Int, String> {
        return runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
            code to (info.versionName ?: "")
        }.getOrDefault(0 to "")
    }

    suspend fun fetchLatest(): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(API_LATEST)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "HongguoTv")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            val release = client.newCall(request).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val msg = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
                    throw ApiException(msg.ifBlank { "检查更新失败 (HTTP ${resp.code})" })
                }
                JSONObject(text)
            }
            val assets = release.optJSONArray("assets")
            var manifestUrl = ""
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    if (a.optString("name") == "latest.json") {
                        manifestUrl = a.optString("browser_download_url")
                        break
                    }
                }
            }
            if (manifestUrl.isBlank()) throw ApiException("最新版本缺少更新清单")
            val manifestReq = Request.Builder()
                .url(manifestUrl)
                .header("User-Agent", "HongguoTv")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            val manifestText = client.newCall(manifestReq).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException("读取更新清单失败 (HTTP ${resp.code})")
                resp.body?.string().orEmpty()
            }
            val json = JSONObject(manifestText)
            val versionName = json.optString("version").ifBlank {
                release.optString("tag_name").removePrefix("v")
            }
            val versionCode = json.optInt("versionCode", 0)
            val apkUrl = json.optString("apkUrl").ifBlank {
                var url = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        if (a.optString("name").endsWith(".apk")) {
                            url = a.optString("browser_download_url")
                            break
                        }
                    }
                }
                url
            }
            if (apkUrl.isBlank()) throw ApiException("最新版本缺少安装包")
            UpdateInfo(
                versionName = versionName,
                versionCode = versionCode,
                apkUrl = apkUrl,
                sha256 = json.optString("sha256"),
                notes = json.optString("notes").ifBlank { release.optString("body") }
            )
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: suspend (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.filesDir, "updates").apply { mkdirs() }
            val safeVersion = info.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
            val target = File(dir, "hongguo-tv-$safeVersion.apk")
            val part = File(dir, "$safeVersion.apk.part")
            if (part.exists()) part.delete()
            val request = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", "HongguoTv")
                .get()
                .build()
            downloadClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException("下载安装包失败 (HTTP ${resp.code})")
                val body = resp.body ?: throw ApiException("下载安装包失败")
                val total = body.contentLength()
                var downloaded = 0L
                var lastPercent = -1
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                    }
                }
            }
            if (info.sha256.isNotBlank()) {
                val actual = sha256(part)
                if (!actual.equals(info.sha256.trim(), ignoreCase = true)) {
                    part.delete()
                    throw ApiException("安装包校验失败，请重试")
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            target
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun installApk(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("apk", uri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        return true
    }
}

private sealed interface UpdateUiState {
    data object Checking : UpdateUiState
    data object Latest : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateUiState
    data class Installing(val versionName: String) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@Composable
fun AppUpdateDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (localCode, localName) = remember { AppUpdateManager.localVersion(context) }
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Checking) }
    var actionTick by remember { mutableIntStateOf(0) }
    val primaryFocus = remember { FocusRequester() }

    fun checkForUpdate() {
        scope.launch {
            state = UpdateUiState.Checking
            val result = AppUpdateManager.fetchLatest()
            result.onSuccess { info ->
                state = if (info.versionCode > 0 && info.versionCode > localCode) {
                    UpdateUiState.Available(info)
                } else {
                    UpdateUiState.Latest
                }
            }.onFailure { err ->
                state = UpdateUiState.Error(err.message ?: "检查更新失败")
            }
        }
    }

    fun startUpdate(info: UpdateInfo) {
        scope.launch {
            state = UpdateUiState.Downloading(info, 0)
            var lastUiUpdate = 0L
            val result = AppUpdateManager.downloadApk(context, info) { percent ->
                val now = System.currentTimeMillis()
                if (percent >= 100 || now - lastUiUpdate >= 120) {
                    lastUiUpdate = now
                    withContext(Dispatchers.Main) {
                        state = UpdateUiState.Downloading(info, percent)
                    }
                }
            }
            result.onSuccess { file ->
                val started = runCatching { AppUpdateManager.installApk(context, file) }.getOrElse { err ->
                    state = UpdateUiState.Error(err.message ?: "安装失败")
                    return@onSuccess
                }
                if (started) {
                    state = UpdateUiState.Installing(info.versionName)
                } else {
                    state = UpdateUiState.Error("请允许红果安装未知应用，返回后再次点击更新")
                }
            }.onFailure { err ->
                state = UpdateUiState.Error(err.message ?: "下载安装包失败")
            }
        }
    }

    LaunchedEffect(Unit) { checkForUpdate() }
    LaunchedEffect(state, actionTick) {
        if (state is UpdateUiState.Available || state is UpdateUiState.Latest || state is UpdateUiState.Error) {
            delay(100)
            runCatching { primaryFocus.requestFocus() }
        }
    }

    Dialog(onDismissRequest = { if (state !is UpdateUiState.Downloading) onDismiss() }) {
        Column(
            modifier = Modifier
                .width(560.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(22.dp))
                .padding(28.dp)
        ) {
            Text("检查更新", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            when (val s = state) {
                UpdateUiState.Checking -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Accent, strokeWidth = 2.5.dp)
                        Text("正在检查更新...", color = TextMain, fontSize = 17.sp)
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogCloseButton(label = "取消", onClick = onDismiss)
                    }
                }
                UpdateUiState.Latest -> {
                    Text("当前已是最新版本", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("当前版本：v${localName.ifBlank { localCode.toString() }}", color = TextSub, fontSize = 15.sp)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(label = "关闭", primary = true, modifier = Modifier.focusRequester(primaryFocus), onClick = onDismiss)
                    }
                }
                is UpdateUiState.Available -> {
                    Text("发现新版本 v${s.info.versionName}", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (s.info.notes.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(s.info.notes.take(600), color = TextSub, fontSize = 15.sp, lineHeight = 22.sp)
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(
                            label = "立即更新",
                            primary = true,
                            modifier = Modifier.focusRequester(primaryFocus),
                            onClick = { startUpdate(s.info) }
                        )
                        UpdateDialogCloseButton(label = "取消", onClick = onDismiss)
                    }
                }
                is UpdateUiState.Downloading -> {
                    Text("正在下载新版本 v${s.info.versionName}", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { s.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = Accent,
                        trackColor = Color(0x33FFFFFF)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("${s.percent}%", color = TextSub, fontSize = 15.sp)
                }
                is UpdateUiState.Installing -> {
                    Text("新版本 v${s.versionName} 已下载", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("正在打开系统安装界面，请按提示完成安装。", color = TextSub, fontSize = 15.sp)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(label = "关闭", primary = true, modifier = Modifier.focusRequester(primaryFocus), onClick = onDismiss)
                    }
                }
                is UpdateUiState.Error -> {
                    Text(s.message, color = Color(0xFFFF98A9), fontSize = 16.sp, lineHeight = 23.sp)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(
                            label = "重试",
                            primary = true,
                            modifier = Modifier.focusRequester(primaryFocus),
                            onClick = { checkForUpdate() }
                        )
                        UpdateDialogCloseButton(label = "关闭", onClick = onDismiss)
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateDialogCloseButton(label: String, onClick: () -> Unit) {
    UpdateDialogButton(label = label, primary = false, onClick = onClick)
}

@Composable
private fun UpdateDialogButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    primary && focused -> Accent
                    primary -> Accent
                    focused -> CardBgHover
                    else -> Color(0xFF272B38)
                }
            )
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
