package com.xiaobu.hongguo.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 播放页显示设置：控制右上角时间、右下角网速是否显示，本地持久化。
 */
object DisplaySettings {
    private const val PREFS_NAME = "hongguo_tv_prefs"
    private const val KEY_SHOW_CLOCK = "show_clock"
    private const val KEY_SHOW_NET_SPEED = "show_net_speed"
    private const val KEY_SHOW_HOME_INTRO = "show_home_intro"
    private const val KEY_SHOW_HOME_EPISODE_INFO = "show_home_episode_info"
    private const val KEY_SHOW_ACCOUNT = "show_account"

    private var appContext: Context? = null

    var showClock by mutableStateOf(true)
        private set
    var showNetSpeed by mutableStateOf(true)
        private set
    var showHomeIntro by mutableStateOf(true)
        private set
    var showHomeEpisodeInfo by mutableStateOf(true)
        private set
    var showAccount by mutableStateOf(true)
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        showClock = prefs.getBoolean(KEY_SHOW_CLOCK, true)
        showNetSpeed = prefs.getBoolean(KEY_SHOW_NET_SPEED, true)
        showHomeIntro = prefs.getBoolean(KEY_SHOW_HOME_INTRO, true)
        showHomeEpisodeInfo = prefs.getBoolean(KEY_SHOW_HOME_EPISODE_INFO, true)
        showAccount = prefs.getBoolean(KEY_SHOW_ACCOUNT, true)
    }

    fun updateShowClock(value: Boolean) {
        showClock = value
        save(KEY_SHOW_CLOCK, value)
    }

    fun updateShowNetSpeed(value: Boolean) {
        showNetSpeed = value
        save(KEY_SHOW_NET_SPEED, value)
    }

    fun updateShowHomeIntro(value: Boolean) {
        showHomeIntro = value
        save(KEY_SHOW_HOME_INTRO, value)
    }

    fun updateShowHomeEpisodeInfo(value: Boolean) {
        showHomeEpisodeInfo = value
        save(KEY_SHOW_HOME_EPISODE_INFO, value)
    }

    fun updateShowAccount(value: Boolean) {
        showAccount = value
        save(KEY_SHOW_ACCOUNT, value)
    }

    private fun save(key: String, value: Boolean) {
        runCatching {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putBoolean(key, value)
                ?.apply()
        }
    }
}
