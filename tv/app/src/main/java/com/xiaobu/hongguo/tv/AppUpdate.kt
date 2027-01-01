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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import org.json.JSONArray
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
    private const val RELEASES_API = "https://api.github.com/repos/$REPO/releases?per_page=100"
    private const val RELEASES_ATOM_URL = "https://github.com/$REPO/releases.atom"
    private val TV_TAG = Regex("^tv-v\\d", RegexOption.IGNORE_CASE)
    private val LEGACY_TAG = Regex("^v\\d")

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

    private fun parseAtomReleases(xml: String): JSONArray {
        val releases = JSONArray()
        val entryRe = Regex("<entry>([\\s\\S]*?)</entry>")
        val linkRe = Regex("<link[^>]+href=\"([^\"]+)\"")
        val titleRe = Regex("<title>([\\s\\S]*?)</title>")
        val updatedRe = Regex("<updated>([^<]+)</updated>")
        val tagRe = Regex("/releases/tag/([^/?#]+)")
        for (entry in entryRe.findAll(xml)) {
            val block = entry.groupValues[1]
            val href = linkRe.find(block)?.groupValues?.get(1)
                ?.replace("&amp;", "&") ?: continue
            val rawTag = tagRe.find(href)?.groupValues?.get(1) ?: continue
            val tag = runCatching { Uri.decode(rawTag) }.getOrDefault(rawTag)
            val item = JSONObject()
                .put("tag_name", tag)
                .put("html_url", href)
            titleRe.find(block)?.groupValues?.get(1)?.let {
                item.put("name", it.replace("&amp;", "&").trim())
            }
            updatedRe.find(block)?.groupValues?.get(1)?.let {
                item.put("published_at", it.trim())
            }
            releases.put(item)
        }
        return releases
    }

    private fun fetchReleases(): JSONArray {
        var apiError: String? = null
        try {
            val request = Request.Builder()
                .url(RELEASES_API + "&t=" + System.currentTimeMillis())
                .header("User-Agent", "HongguoTv")
                .header("Accept", "application/vnd.github+json")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) return JSONArray(body)
                apiError = "检查更新失败 (HTTP ${resp.code})"
            }
        } catch (error: Exception) {
            apiError = error.message ?: "检查更新失败"
        }
        // GitHub API 匿名限流时改用 Releases Atom 订阅（不消耗 API 配额）。
        val atomRequest = Request.Builder()
            .url(RELEASES_ATOM_URL + "?t=" + System.currentTimeMillis())
            .header("User-Agent", "HongguoTv")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        client.newCall(atomRequest).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(apiError ?: "检查更新失败 (HTTP ${resp.code})")
            return parseAtomReleases(body)
        }
    }

    private fun pickTvRelease(releases: JSONArray): JSONObject? {
        for (i in 0 until releases.length()) {
            val release = releases.optJSONObject(i) ?: continue
            if (release.optBoolean("draft", false)) continue
            val tag = release.optString("tag_name").trim()
            if (tag.isBlank() || release.optBoolean("prerelease", false)) continue
            // 单仓库里 TV 端新版本使用 tv-vX.Y.Z；合并 Release 也沿用该 tag。
            if (TV_TAG.containsMatchIn(tag)) return release
            // 合并发布：资产名明确带 TV 端标记。
            val assets = release.optJSONArray("assets")
            if (assets != null) {
                for (j in 0 until assets.length()) {
                    val assetName = assets.optJSONObject(j)?.optString("name")?.trim().orEmpty()
                    if (assetName.endsWith(".apk", ignoreCase = true) &&
                        (assetName.contains("TV端", ignoreCase = true) || assetName.contains("tv", ignoreCase = true))
                    ) return release
                }
            }
            // 兼容单仓库时期的历史 TV 发布（v0.x.y + hongguo-tv-*.apk）。
            if (!LEGACY_TAG.containsMatchIn(tag)) continue
            val name = release.optString("name").trim()
            var isTv = name.startsWith("红果 TV")
            if (!isTv && assets != null) {
                for (j in 0 until assets.length()) {
                    val assetName = assets.optJSONObject(j)?.optString("name").orEmpty()
                    if (assetName.startsWith("hongguo-tv-")) {
                        isTv = true
                        break
                    }
                }
            }
            if (isTv) return release
        }
        return null
    }

    private fun manifestUrl(release: JSONObject): String {
        val assets = release.optJSONArray("assets")
        if (assets != null) {
            // 合并 Release 中优先使用旧版兼容的 latest.json（即 TV 端更新清单）。
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                if (asset.optString("name").trim() == "latest.json") {
                    val direct = asset.optString("browser_download_url").trim()
                    if (direct.isNotBlank()) return direct
                }
            }
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                if (name.endsWith(".json", ignoreCase = true) &&
                    (name.contains("TV端", ignoreCase = true) || name.equals("Hongguo-TV-update.json", ignoreCase = true))
                ) {
                    val direct = asset.optString("browser_download_url").trim()
                    if (direct.isNotBlank()) return direct
                }
            }
        }
        val tag = release.optString("tag_name").trim()
        return "https://github.com/$REPO/releases/download/${Uri.encode(tag)}/latest.json"
    }

    suspend fun fetchLatest(): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val release = pickTvRelease(fetchReleases()) ?: throw ApiException("未找到电视端更新版本")
            val url = manifestUrl(release) + "?t=" + System.currentTimeMillis()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "HongguoTv")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            val text = client.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException("检查更新失败 (HTTP ${resp.code})")
                body
            }
            val json = JSONObject(text)
            val versionName = json.optString("version").trim()
            val versionCode = json.optInt("versionCode", 0)
            val apkUrl = json.optString("apkUrl").trim()
            if (versionName.isBlank() || apkUrl.isBlank()) throw ApiException("更新清单格式无效")
            UpdateInfo(
                versionName = versionName,
                versionCode = versionCode,
                apkUrl = apkUrl,
                sha256 = json.optString("sha256").trim(),
                notes = json.optString("notes")
            )
        }
    }

    /** 后台静默检查更新：只有存在新版本才返回 UpdateInfo，失败不打扰。 */
    suspend fun checkForUpdate(context: Context): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        fetchLatest().map { info ->
            val (localCode, localName) = localVersion(context)
            val newer =
                if (info.versionCode > 0) info.versionCode > localCode
                else versionGreater(info.versionName, localName)
            if (newer) info else null
        }
    }

    private fun versionGreater(remote: String, local: String): Boolean {
        fun parts(v: String) = Regex("\\d+").findAll(v).map { it.value.toIntOrNull() ?: 0 }.toList()
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun cleanupUpdateApks(context: Context) {
        runCatching {
            val dir = File(context.filesDir, "updates")
            if (dir.isDirectory) dir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: UpdateInfo,
        onProgress: suspend (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            cleanupUpdateApks(context)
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
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        fun launchInstaller(): Boolean {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("apk", uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (runCatching { context.startActivity(viewIntent); true }.getOrDefault(false)) return true
            val legacyIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                clipData = ClipData.newRawUri("apk", uri)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return runCatching { context.startActivity(legacyIntent); true }.getOrDefault(false)
        }
        fun launchSettings(intent: Intent): Boolean =
            runCatching { context.startActivity(intent); true }.getOrDefault(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val packageUri = Uri.parse("package:${context.packageName}")
            val unknownSourcesIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchSettings(unknownSourcesIntent)) return false
            // 部分电视/投影没有“安装未知应用”设置页，直接尝试调起系统安装器
            if (launchInstaller()) return true
            val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchSettings(detailsIntent)) return false
            val securityIntent = Intent(Settings.ACTION_SECURITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchSettings(securityIntent)) return false
            throw ApiException("当前设备没有安装未知应用设置页，请在系统设置中允许安装应用后重试")
        }
        if (!launchInstaller()) {
            throw ApiException("无法打开系统安装界面，请检查设备是否允许安装应用")
        }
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
fun AppUpdateDialog(initialUpdate: UpdateInfo? = null, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (localCode, localName) = remember { AppUpdateManager.localVersion(context) }
    var state by remember {
        mutableStateOf<UpdateUiState>(
            if (initialUpdate != null) UpdateUiState.Available(initialUpdate) else UpdateUiState.Checking
        )
    }
    var actionTick by remember { mutableIntStateOf(0) }
    val primaryFocus = remember { FocusRequester() }

    fun checkForUpdate() {
        scope.launch {
            state = UpdateUiState.Checking
            AppUpdateManager.checkForUpdate(context)
                .onSuccess { info ->
                    state = if (info != null) UpdateUiState.Available(info) else UpdateUiState.Latest
                }
                .onFailure { err ->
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

    LaunchedEffect(Unit) {
        if (initialUpdate == null) checkForUpdate()
    }
    LaunchedEffect(state, actionTick) {
        if (state is UpdateUiState.Available || state is UpdateUiState.Latest || state is UpdateUiState.Error) {
            delay(100)
            runCatching { primaryFocus.requestFocus() }
        }
    }

    Dialog(onDismissRequest = { if (state !is UpdateUiState.Downloading) onDismiss() }) {
        BoxWithConstraints {
            val cardMaxHeight = maxHeight * 0.86f
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .heightIn(max = cardMaxHeight)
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
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(s.info.notes.take(600), color = TextSub, fontSize = 15.sp, lineHeight = 22.sp)
                        }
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
