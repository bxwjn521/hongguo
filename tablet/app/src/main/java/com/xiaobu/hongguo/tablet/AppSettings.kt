package com.xiaobu.hongguo.tablet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 应用级设置：下载流量策略、首页推荐来源等。 */
object AppSettings {
    private const val PREFS = "hongguo_app_settings_v1"
    private const val KEY_DOWNLOAD_MOBILE = "download_mobile_data"
    private const val KEY_PERSONALIZED_FEED = "personalized_feed"
    private var prefs: SharedPreferences? = null
    private var loaded = false

    /** 是否允许使用移动数据下载；关闭后仅在 WiFi 下下载，连上 WiFi 自动继续。 */
    var allowMobileDownload by mutableStateOf(true)
        private set

    /** 首页 AI / 真人 / 推荐三个标签是否使用登录账号的个性化推荐流。 */
    var personalizedFeed by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        allowMobileDownload = p.getBoolean(KEY_DOWNLOAD_MOBILE, true)
        personalizedFeed = p.getBoolean(KEY_PERSONALIZED_FEED, true)
    }

    fun updateAllowMobileDownload(enabled: Boolean) {
        if (allowMobileDownload == enabled) return
        allowMobileDownload = enabled
        prefs?.edit()?.putBoolean(KEY_DOWNLOAD_MOBILE, enabled)?.apply()
    }

    fun updatePersonalizedFeed(enabled: Boolean) {
        if (personalizedFeed == enabled) return
        personalizedFeed = enabled
        prefs?.edit()?.putBoolean(KEY_PERSONALIZED_FEED, enabled)?.apply()
    }
}
