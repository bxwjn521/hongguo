package com.xiaobu.hongguo.tablet

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val apkUrl: String,
    val sha256: String,
    val notes: String,
)

object AppUpdateManager {
    private const val REPO = "bxwjn521/hongguo"
    private const val APP_TAG_PREFIX = "tablet-v"
    private const val PLATFORM_LABEL = "平板端"
    private const val PLATFORM_KEYWORD = "tablet"
    private const val MANIFEST_NAME = "Hongguo-Tablet-update.json"
    private const val APK_PREFIX = "hongguo-tablet-"
    private const val USER_AGENT = "HongguoTablet-Updater"
    private const val RELEASES_API = "https://api.github.com/repos/$REPO/releases?per_page=100"
    private const val RELEASES_ATOM_URL = "https://github.com/$REPO/releases.atom"
    private const val RELEASES_DOWNLOAD = "https://github.com/$REPO/releases/download"
    private val TAG_PATTERN = Regex("^$APP_TAG_PREFIX\\d", RegexOption.IGNORE_CASE)

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.MINUTES)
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

    private fun httpGet(url: String): Pair<Int, String> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        client.newCall(request).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    private fun parseAtomReleases(xml: String): JSONArray {
        val releases = JSONArray()
        val entryRe = Regex("<entry>([\\s\\S]*?)</entry>")
        val linkRe = Regex("<link[^>]+href=\"([^\"]+)\"")
        val titleRe = Regex("<title>([\\s\\S]*?)</title>")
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
            releases.put(item)
        }
        return releases
    }

    private fun fetchReleases(): JSONArray {
        var apiError: Exception? = null
        try {
            val (code, body) = httpGet("$RELEASES_API&t=${System.currentTimeMillis()}")
            if (code in 200..299) return JSONArray(body)
            apiError = IOException("检查更新失败 (HTTP $code)")
        } catch (error: Exception) {
            apiError = error
        }
        // GitHub API 匿名限流时改用 Releases Atom 订阅（不消耗 API 配额）。
        val (code, body) = httpGet("$RELEASES_ATOM_URL?t=${System.currentTimeMillis()}")
        if (code !in 200..299) throw IOException("检查更新失败 (HTTP $code)", apiError)
        return parseAtomReleases(body)
    }

    private fun numericParts(value: String): List<Int> =
        Regex("\\d+").findAll(value).map { it.value.toIntOrNull() ?: 0 }.toList()

    private fun numericPartsGreater(a: List<Int>, b: List<Int>): Boolean {
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun versionGreater(remote: String, local: String): Boolean =
        numericPartsGreater(numericParts(remote), numericParts(local))

    private fun versionFromTag(tag: String): String {
        val trimmed = tag.trim()
        return if (trimmed.startsWith(APP_TAG_PREFIX, ignoreCase = true)) {
            trimmed.substring(APP_TAG_PREFIX.length)
        } else {
            trimmed.substringAfter("-v", "")
        }
    }

    private fun versionFromAsset(name: String): String =
        Regex("v(\\d+\\.\\d+\\.\\d+)", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)
            ?: Regex("(\\d+\\.\\d+\\.\\d+)").find(name)?.groupValues?.get(1).orEmpty()

    private fun isManifestAsset(name: String): Boolean =
        name.equals(MANIFEST_NAME, ignoreCase = true) ||
            (name.endsWith(".json", ignoreCase = true) &&
                !name.equals("latest.json", ignoreCase = true) &&
                (name.contains(PLATFORM_LABEL) || name.contains(PLATFORM_KEYWORD, ignoreCase = true)))

    private fun isApkAsset(name: String): Boolean =
        name.endsWith(".apk", ignoreCase = true) &&
            (name.contains(PLATFORM_LABEL) || name.contains(PLATFORM_KEYWORD, ignoreCase = true))

    private fun releaseHasPlatformAsset(release: JSONObject): Boolean {
        val assets = release.optJSONArray("assets") ?: return false
        for (i in 0 until assets.length()) {
            val name = assets.optJSONObject(i)?.optString("name")?.trim().orEmpty()
            if (isManifestAsset(name) || isApkAsset(name)) return true
        }
        return false
    }

    private fun isCandidateRelease(release: JSONObject): Boolean {
        val tag = release.optString("tag_name").trim()
        if (TAG_PATTERN.containsMatchIn(tag)) return true
        val assets = release.optJSONArray("assets")
        if (assets != null) return releaseHasPlatformAsset(release)
        // Atom 回退没有资产列表：按合并 Release 的标题或端标记筛选。
        val name = release.optString("name").trim()
        return name.contains(PLATFORM_LABEL) || name.contains(PLATFORM_KEYWORD, ignoreCase = true) || name.contains("多端")
    }

    private fun defaultApkUrl(tag: String, version: String): String =
        if (TAG_PATTERN.containsMatchIn(tag)) {
            "$RELEASES_DOWNLOAD/${Uri.encode(tag)}/$APK_PREFIX$version.apk"
        } else {
            "$RELEASES_DOWNLOAD/${Uri.encode(tag)}/Hongguo-Tablet-v$version.apk"
        }

    private fun parseManifest(text: String, tag: String, release: JSONObject): UpdateInfo {
        val json = JSONObject(text)
        val version = json.optString("version").trim().ifBlank { versionFromTag(tag) }
        val versionCode = json.optInt("versionCode", 0)
        val apkUrl = json.optString("apkUrl").trim().ifBlank { defaultApkUrl(tag, version) }
        val sha256 = json.optString("sha256").trim()
        val notes = json.optString("notes").ifBlank { release.optString("body") }.take(600)
        require(version.isNotBlank() && version.matches(Regex("[0-9][0-9A-Za-z.+-]{0,63}"))) { "更新信息格式无效" }
        require(apkUrl.startsWith("https://")) { "更新信息格式无效" }
        return UpdateInfo(version, versionCode, apkUrl, sha256, notes)
    }

    private fun downloadManifest(url: String, tag: String, release: JSONObject): UpdateInfo? {
        val (code, body) = httpGet("$url?t=${System.currentTimeMillis()}")
        if (code !in 200..299) return null
        return runCatching { parseManifest(body, tag, release) }.getOrNull()
    }

    private fun resolveRelease(release: JSONObject): UpdateInfo? {
        val tag = release.optString("tag_name").trim()
        if (tag.isBlank()) return null
        val assets = release.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                if (!isManifestAsset(name)) continue
                val url = asset.optString("browser_download_url").trim()
                if (url.startsWith("https://")) {
                    downloadManifest(url, tag, release)?.let { return it }
                }
            }
            if (TAG_PATTERN.containsMatchIn(tag)) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name").trim() != "latest.json") continue
                    val url = asset.optString("browser_download_url").trim()
                    if (url.startsWith("https://")) {
                        downloadManifest(url, tag, release)?.let { return it }
                    }
                }
            }
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                if (!isApkAsset(name)) continue
                val url = asset.optString("browser_download_url").trim()
                val version = versionFromAsset(name)
                if (!url.startsWith("https://") || version.isBlank()) continue
                return UpdateInfo(
                    versionName = version,
                    versionCode = 0,
                    apkUrl = url,
                    sha256 = "",
                    notes = release.optString("body").take(600),
                )
            }
        }
        // Atom 回退没有资产列表时，按约定读取本端更新清单。
        val manifestUrl = "$RELEASES_DOWNLOAD/${Uri.encode(tag)}/${Uri.encode(MANIFEST_NAME)}"
        downloadManifest(manifestUrl, tag, release)?.let { return it }
        if (TAG_PATTERN.containsMatchIn(tag)) {
            val legacyUrl = "$RELEASES_DOWNLOAD/${Uri.encode(tag)}/latest.json"
            downloadManifest(legacyUrl, tag, release)?.let { return it }
        }
        return null
    }

    /** 检查更新：成功且存在新版本时返回更新信息，已是最新返回 null；失败返回 Result.failure。 */
    suspend fun checkForUpdate(context: Context): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val releases = fetchReleases()
            val (localCode, localName) = localVersion(context)
            for (i in 0 until releases.length()) {
                val release = releases.optJSONObject(i) ?: continue
                if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) continue
                if (!isCandidateRelease(release)) continue
                val info = resolveRelease(release) ?: continue
                return@runCatching if (info.versionCode > localCode || versionGreater(info.versionName, localName)) info else null
            }
            null
        }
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
        onProgress: suspend (Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            cleanupUpdateApks(context)
            val dir = File(context.filesDir, "updates").apply { mkdirs() }
            val safeVersion = info.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
            val target = File(dir, "$APK_PREFIX$safeVersion.apk")
            val part = File(dir, "$safeVersion.apk.part")
            if (part.exists()) part.delete()
            val request = Request.Builder()
                .url(info.apkUrl)
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            downloadClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("下载安装包失败 (HTTP ${resp.code})")
                val body = resp.body ?: throw IOException("下载安装包失败")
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
                    throw IOException("安装包校验失败，请重试")
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            onProgress(100)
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
            if (launchInstaller()) return true
            val detailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchSettings(detailsIntent)) return false
            val securityIntent = Intent(Settings.ACTION_SECURITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launchSettings(securityIntent)) return false
            throw IOException("当前设备没有安装未知应用设置页，请在系统设置中允许安装应用后重试")
        }
        if (!launchInstaller()) {
            throw IOException("无法打开系统安装界面，请检查设备是否允许安装应用")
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
    data class Error(val message: String, val checkFailed: Boolean = false) : UpdateUiState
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

    fun checkForUpdate() {
        scope.launch {
            state = UpdateUiState.Checking
            AppUpdateManager.checkForUpdate(context)
                .onSuccess { info ->
                    state = if (info != null) UpdateUiState.Available(info) else UpdateUiState.Latest
                }
                .onFailure { err ->
                    state = UpdateUiState.Error(err.message ?: "检查更新失败", checkFailed = true)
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

    Dialog(onDismissRequest = { if (state !is UpdateUiState.Downloading) onDismiss() }) {
        BoxWithConstraints {
            val cardMaxHeight = maxHeight * 0.86f
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = cardMaxHeight)
                    .clip(RoundedCornerShape(20.dp))
                    .background(CardBg)
                    .padding(22.dp)
            ) {
            Text("检查更新", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            when (val s = state) {
                UpdateUiState.Checking -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Accent, strokeWidth = 2.5.dp)
                        Text("正在检查更新...", color = TextMain, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(label = "取消", primary = false, onClick = onDismiss)
                    }
                }
                UpdateUiState.Latest -> {
                    Text("当前已是最新版本", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("当前版本：v${localName.ifBlank { localCode.toString() }}", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(label = "关闭", primary = true, onClick = onDismiss)
                    }
                }
                is UpdateUiState.Available -> {
                    Text("发现新版本 v${s.info.versionName}", color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    if (s.info.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(s.info.notes.take(600), color = TextSub, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(
                            label = "立即更新",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = { startUpdate(s.info) }
                        )
                        UpdateDialogButton(
                            label = "取消",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                    }
                }
                is UpdateUiState.Downloading -> {
                    Text("正在下载新版本 v${s.info.versionName}", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { s.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = Accent,
                        trackColor = Color(0x33FFFFFF)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("${s.percent}%", color = TextSub, fontSize = 14.sp)
                }
                is UpdateUiState.Installing -> {
                    Text("新版本 v${s.versionName} 已下载", color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("正在打开系统安装界面，请按提示完成安装。", color = TextSub, fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(label = "关闭", primary = true, onClick = onDismiss)
                    }
                }
                is UpdateUiState.Error -> {
                    Text(if (s.checkFailed) "检查更新失败" else "更新失败", color = Color(0xFFFF98A9), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(s.message, color = TextSub, fontSize = 14.sp, lineHeight = 20.sp)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        UpdateDialogButton(
                            label = "重试",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = { checkForUpdate() }
                        )
                        UpdateDialogButton(
                            label = "关闭",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            onClick = onDismiss
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun UpdateDialogButton(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (primary) Accent else Color(0xFF2A2E3A))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
