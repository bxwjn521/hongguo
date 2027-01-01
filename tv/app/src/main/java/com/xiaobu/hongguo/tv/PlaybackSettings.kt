package com.xiaobu.hongguo.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
/**
 * 全局播放设置：倍速等设置在任意播放位置修改后全局生效，仅持久化到本地。
 */
object PlaybackSettings {
    private const val PREFS_NAME = "hongguo_tv_prefs"
    private const val KEY_PLAYBACK_RATE = "playback_rate"
    val RATE_OPTIONS = listOf("0.75", "1.0", "1.25", "1.5", "2.0", "3.0")
    private val VALID_RATES = RATE_OPTIONS

    var playbackRateLabel by mutableStateOf("1.0")
        private set

    private var appContext: Context? = null
    private var player: ExoPlayer? = null

    fun rateFloat(): Float = playbackRateLabel.toFloatOrNull() ?: 1f

    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs?.getString(KEY_PLAYBACK_RATE, "1.0").orEmpty().trim()
        playbackRateLabel = if (saved in VALID_RATES) saved else "1.0"
    }

    fun attach(exoPlayer: ExoPlayer) {
        player = exoPlayer
        apply(exoPlayer)
    }

    fun detach(exoPlayer: ExoPlayer) {
        if (player === exoPlayer) player = null
    }

    fun apply(exoPlayer: ExoPlayer) {
        runCatching { exoPlayer.setPlaybackSpeed(rateFloat()) }
    }

    fun setRate(label: String) {
        val clean = label.trim()
        if (clean !in VALID_RATES) return
        playbackRateLabel = clean
        saveLocal(clean)
        player?.let { apply(it) }
    }

    private fun saveLocal(label: String) {
        runCatching {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_PLAYBACK_RATE, label)
                ?.apply()
        }
    }
}
