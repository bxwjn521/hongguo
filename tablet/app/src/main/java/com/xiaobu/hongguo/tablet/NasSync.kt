package com.xiaobu.hongguo.tablet

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** 多端已看集合同步：手机/平板直连红果账号，按红果用户 ID 自动加入 NAS 上的同一配置。 */
object WatchSyncManager {
    private const val CLIENT_TYPE = "tablet"
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val pending = AtomicBoolean(false)
    private val queued = AtomicBoolean(false)
    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    var connected by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var statusText by mutableStateOf("")
        private set
    var lastSyncAt by mutableStateOf(0L)
        private set

    private fun encode(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    private fun Request.Builder.deviceHeaders(): Request.Builder {
        header("X-Device-Id", AppSettings.nasDeviceId)
        header("X-Device-Name", encode(AppSettings.nasDeviceName))
        header("X-Client-Type", CLIENT_TYPE)
        val nickname = AccountManager.profile?.nickname.orEmpty().trim()
        if (nickname.isNotEmpty()) header("X-User-Nickname", encode(nickname))
        return this
    }

    /** 设置页弹窗点击连接：先检查连接成功，再开始同步；全部成功后才保存地址并关闭弹窗。 */
    fun connectAndSync(rawUrl: String, onResult: ((Boolean, String) -> Unit)? = null) {
        val normalized = AppSettings.normalizeNasUrl(rawUrl)
        if (normalized.isBlank()) {
            main.post {
                connected = false
                busy = false
                statusText = "未配置 NAS 地址"
                onResult?.invoke(false, "请输入 NAS 服务地址")
            }
            return
        }
        main.post {
            busy = true
            statusText = "正在连接 NAS..."
        }
        executor.execute {
            val resolved = testConnection(normalized)
            if (resolved == null) {
                main.post {
                    busy = false
                    connected = false
                    statusText = "连接失败，请检查 NAS 地址和网络"
                    onResult?.invoke(false, "连接失败，请检查地址、端口和 NAS 服务是否开启")
                }
                return@execute
            }
            main.post { connected = true }
            if (AccountManager.signedIn && AccountManager.profile != null) {
                val (syncOk, syncError) = doSyncInternal(resolved)
                if (syncOk) {
                    main.post {
                        AppSettings.updateNasEndpoints(normalized, resolved)
                        onResult?.invoke(true, "")
                    }
                } else {
                    main.post {
                        busy = false
                        statusText = "连接成功，但同步失败：$syncError"
                        onResult?.invoke(false, "连接成功，但同步失败：$syncError")
                    }
                }
            } else {
                main.post {
                    busy = false
                    AppSettings.updateNasEndpoints(normalized, resolved)
                    statusText = "连接成功，登录红果账号后自动同步已看集数"
                    onResult?.invoke(true, "")
                }
            }
        }
    }

    /** 启动、回前台、登录、打开新一集时触发；失败静默，下次自动重试。 */
    fun scheduleSync(delayMs: Long = 600) {
        if (AppSettings.nasUrl.isBlank() || !AccountManager.signedIn || AccountManager.profile == null) return
        if (!pending.compareAndSet(false, true)) {
            queued.set(true)
            return
        }
        executor.execute {
            if (delayMs > 0) runCatching { Thread.sleep(delayMs) }
            try {
                syncWithFallback()
            } finally {
                pending.set(false)
                if (queued.getAndSet(false)) scheduleSync(400)
            }
        }
    }

    /** 使用已解析地址同步；若解析地址失效（公网跳转变化/网络切换），重新从输入地址解析并重试一次。 */
    private fun syncWithFallback(): Boolean {
        val original = AppSettings.nasUrl
        val effective = AppSettings.effectiveNasUrl()
        val first = doSyncInternal(effective)
        if (first.first) return true
        val refreshed = testConnection(original) ?: return false
        if (refreshed == effective) return false
        main.post { AppSettings.updateNasResolvedUrl(refreshed) }
        return doSyncInternal(refreshed).first
    }

    fun syncNow() {
        val url = AppSettings.nasUrl
        if (url.isBlank()) {
            main.post { statusText = "请先填写 NAS 地址" }
            return
        }
        if (!AccountManager.signedIn || AccountManager.profile == null) {
            main.post { statusText = "请先登录红果账号" }
            return
        }
        if (!pending.compareAndSet(false, true)) {
            queued.set(true)
            return
        }
        main.post {
            busy = true
            statusText = "正在同步已看集数..."
        }
        executor.execute {
            try {
                syncWithFallback()
            } finally {
                pending.set(false)
                if (queued.getAndSet(false)) scheduleSync(400)
            }
        }
    }

    /** 检查连接并返回跳转解析后的最终服务地址（支持公网域名 302 跳转到 IPv4/IPv6 入口）。 */
    private fun testConnection(url: String): String? = runCatching {
        val request = Request.Builder()
            .url("$url/api/system/version")
            .deviceHeaders()
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val text = response.body?.string().orEmpty()
            if (text.isBlank()) return@use null
            JSONObject(text)
            response.request.url.newBuilder()
                .encodedPath("/")
                .query(null)
                .fragment(null)
                .build()
                .toString()
                .trimEnd('/')
        }
    }.getOrNull()

    private fun doSyncInternal(url: String): Pair<Boolean, String> {
        val profile = AccountManager.profile
        if (!AccountManager.signedIn || profile == null || profile.id.isBlank()) {
            main.post {
                busy = false
                statusText = "登录红果账号后自动同步已看集数"
            }
            return false to "请先登录红果账号"
        }
        val userId = profile.id.trim()
        val snapshot = LocalStore.snapshotWatchedForUser(userId)
        val seriesJson = JSONObject()
        for ((sid, indexes) in snapshot) {
            val arr = JSONArray()
            indexes.forEach { arr.put(it) }
            seriesJson.put(sid, arr)
        }
        val payload = JSONObject()
            .put("user_id", userId)
            .put("nickname", profile.nickname)
            .put("series", seriesJson)
        val request = Request.Builder()
            .url("$url/api/watched/sync")
            .deviceHeaders()
            .header("Content-Type", "application/json; charset=utf-8")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val json = JSONObject(text)
                if (!json.optBoolean("success", false)) {
                    throw IOException(json.optString("error").ifBlank { "同步失败" })
                }
                val returnedUser = json.optString("user_id").trim()
                if (returnedUser.isNotBlank() && returnedUser != userId) {
                    throw IOException("红果账号不一致")
                }
                val remote = parseSeries(json.optJSONObject("series"))
                main.post {
                    LocalStore.mergeWatchedForUser(userId, remote)
                    connected = true
                    busy = false
                    lastSyncAt = System.currentTimeMillis()
                    statusText = "已同步 · " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(lastSyncAt))
                }
                true to ""
            }
        } catch (error: Exception) {
            val message = error.message?.trim().orEmpty().ifBlank { "请检查 NAS 连接" }
            main.post {
                busy = false
                connected = false
                statusText = "同步失败：$message"
            }
            false to message
        }
    }

    private fun parseSeries(obj: JSONObject?): Map<String, List<Int>> {
        if (obj == null) return emptyMap()
        val result = mutableMapOf<String, List<Int>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val sid = keys.next()
            val arr = obj.optJSONArray(sid) ?: continue
            val indexes = mutableListOf<Int>()
            for (i in 0 until arr.length()) {
                val value = arr.optInt(i, 0)
                if (value > 0) indexes.add(value)
            }
            if (indexes.isNotEmpty()) result[sid] = indexes
        }
        return result
    }
}

/** NAS 在线设备上报：携带本机串号/设备名/平台和当前播放信息。 */
object NasPresenceReporter {
    private const val CLIENT_TYPE = "tablet"
    private val executor = Executors.newSingleThreadExecutor()
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun encode(value: String): String =
        URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")

    fun report(player: PhonePlayer) {
        val baseUrl = AppSettings.effectiveNasUrl()
        if (baseUrl.isBlank()) return
        val payload = JSONObject().put("playing", false)
        val nickname = AccountManager.profile?.nickname.orEmpty().trim()
        if (nickname.isNotEmpty()) payload.put("user_nickname", nickname)
        val series = player.currentSeries
        if (series != null) {
            payload.put("series_id", series.id)
            payload.put("series_title", series.title)
            payload.put("episode_index", player.currentEpisodeIndex + 1)
            payload.put("episode_count", player.currentDetail?.episodes?.size ?: 0)
            payload.put("playing", player.playing)
        }
        val builder = Request.Builder()
            .url("$baseUrl/api/presence")
            .header("X-Device-Id", AppSettings.nasDeviceId)
            .header("X-Device-Name", encode(AppSettings.nasDeviceName))
            .header("X-Client-Type", CLIENT_TYPE)
            .header("Content-Type", "application/json; charset=utf-8")
        if (nickname.isNotEmpty()) builder.header("X-User-Nickname", encode(nickname))
        val request = builder.post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        executor.execute {
            runCatching { http.newCall(request).execute().use { it.body?.string() } }
        }
    }
}
