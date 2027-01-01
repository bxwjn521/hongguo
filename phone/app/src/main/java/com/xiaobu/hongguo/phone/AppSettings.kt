package com.xiaobu.hongguo.phone

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class RecommendSource(val label: String) {
    HONGGUO("红果无限流"),
    TOMATO("番茄无限流"),
}

/** 应用级设置：下载流量策略、首页推荐来源等。 */
object AppSettings {
    private const val PREFS = "hongguo_app_settings_v1"
    private const val KEY_DOWNLOAD_MOBILE = "download_mobile_data"
    private const val KEY_PERSONALIZED_FEED = "personalized_feed"
    private const val KEY_NAS_URL = "nas_url"
    private const val KEY_NAS_RESOLVED_URL = "nas_resolved_url"
    private const val KEY_NAS_DEVICE_ID = "nas_device_id"
    private const val KEY_HOME_TAB = "home_tab"
    private const val KEY_RECOMMEND_SOURCE = "recommend_source"
    private var prefs: SharedPreferences? = null
    private var loaded = false

    /** 上次停留的首页标签，重新打开回到同一个无限流。 */
    var homeTab by mutableStateOf("RECOMMEND")
        private set

    /** 是否允许使用移动数据下载；关闭后仅在 WiFi 下下载，连上 WiFi 自动继续。 */
    var allowMobileDownload by mutableStateOf(true)
        private set

    /** 首页 AI / 真人 / 推荐三个标签是否使用登录账号的个性化推荐流。 */
    var personalizedFeed by mutableStateOf(true)
        private set

    /** 多端已看集合同步：NAS 服务地址（留空表示未启用）。 */
    var nasUrl by mutableStateOf("")
        private set

    /** 连接检查时解析到的最终地址（支持公网域名 302 跳转到 IPv4/IPv6 入口后直接请求）。 */
    var nasResolvedUrl by mutableStateOf("")
        private set

    /** 本机 NAS 设备串号（在线设备上报使用），生成后持久化保存。 */
    var nasDeviceId by mutableStateOf("")
        private set

    /** 本机设备名称（在线设备列表展示使用）。 */
    var nasDeviceName by mutableStateOf("")
        private set

    /** 首页「推荐」标签的无限流来源：红果账号或番茄账号，默认红果。 */
    var recommendSource by mutableStateOf(RecommendSource.HONGGUO)
        private set

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        allowMobileDownload = p.getBoolean(KEY_DOWNLOAD_MOBILE, true)
        personalizedFeed = p.getBoolean(KEY_PERSONALIZED_FEED, true)
        nasUrl = normalizeNasUrl(p.getString(KEY_NAS_URL, "").orEmpty())
        nasResolvedUrl = normalizeNasUrl(p.getString(KEY_NAS_RESOLVED_URL, "").orEmpty())
        val savedId = p.getString(KEY_NAS_DEVICE_ID, "").orEmpty()
        val id = if (Regex("^[A-Za-z0-9_-]{8,64}$").matches(savedId)) savedId else "HG-PHONE-" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        if (id != savedId) p.edit().putString(KEY_NAS_DEVICE_ID, id).apply()
        nasDeviceId = id
        nasDeviceName = listOf(Build.MANUFACTURER.orEmpty(), Build.MODEL.orEmpty())
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" ")
            .ifBlank { "Android 手机" }
        recommendSource = runCatching {
            RecommendSource.valueOf(p.getString(KEY_RECOMMEND_SOURCE, null) ?: RecommendSource.HONGGUO.name)
        }.getOrDefault(RecommendSource.HONGGUO)
        homeTab = p.getString(KEY_HOME_TAB, "RECOMMEND").orEmpty().ifBlank { "RECOMMEND" }
    }

    fun updateAllowMobileDownload(enabled: Boolean) {
        if (allowMobileDownload == enabled) return
        allowMobileDownload = enabled
        prefs?.edit()?.putBoolean(KEY_DOWNLOAD_MOBILE, enabled)?.apply()
    }

    fun updateHomeTab(tab: String) {
        val clean = tab.trim().ifBlank { "RECOMMEND" }
        if (homeTab == clean) return
        homeTab = clean
        prefs?.edit()?.putString(KEY_HOME_TAB, clean)?.apply()
    }

    fun updatePersonalizedFeed(enabled: Boolean) {
        if (personalizedFeed == enabled) return
        personalizedFeed = enabled
        prefs?.edit()?.putBoolean(KEY_PERSONALIZED_FEED, enabled)?.apply()
    }

    fun updateRecommendSource(source: RecommendSource) {
        if (recommendSource == source) return
        recommendSource = source
        prefs?.edit()?.putString(KEY_RECOMMEND_SOURCE, source.name)?.apply()
    }

    fun updateNasUrl(raw: String) {
        val normalized = normalizeNasUrl(raw)
        if (nasUrl == normalized) return
        nasUrl = normalized
        nasResolvedUrl = ""
        prefs?.edit()?.putString(KEY_NAS_URL, normalized)?.putString(KEY_NAS_RESOLVED_URL, "")?.apply()
    }

    fun updateNasEndpoints(raw: String, resolved: String) {
        val normalized = normalizeNasUrl(raw)
        val resolvedNormalized = normalizeNasUrl(resolved)
        val p = prefs
        if (nasUrl != normalized) {
            nasUrl = normalized
            p?.edit()?.putString(KEY_NAS_URL, normalized)?.apply()
        }
        if (nasResolvedUrl != resolvedNormalized) {
            nasResolvedUrl = resolvedNormalized
            p?.edit()?.putString(KEY_NAS_RESOLVED_URL, resolvedNormalized)?.apply()
        }
    }

    fun updateNasResolvedUrl(resolved: String) {
        val normalized = normalizeNasUrl(resolved)
        if (nasResolvedUrl == normalized) return
        nasResolvedUrl = normalized
        prefs?.edit()?.putString(KEY_NAS_RESOLVED_URL, normalized)?.apply()
    }

    fun effectiveNasUrl(): String = nasResolvedUrl.ifBlank { nasUrl }

    fun normalizeNasUrl(raw: String): String {
        var value = raw.trim()
        if (value.isBlank()) return ""
        if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(value)) value = "http://$value"
        return value.trimEnd('/')
    }
}
