package com.xiaobu.hongguo.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 全局播放设置：倍速等设置在任意播放位置修改后全局生效，并持久化到本地与服务端偏好。
 */
object PlaybackSettings {
    private const val PREFS_NAME = "hongguo_tv_prefs"
    private const val KEY_PLAYBACK_RATE = "playback_rate"
    private val VALID_RATES = listOf("0.75", "1.0", "1.25", "1.5", "2.0", "3.0")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var playbackRateLabel by mutableStateOf("1.0")
        private set

    private var appContext: Context? = null
    private var player: ExoPlayer? = null
    private var hasLocalSaved = false

    fun rateFloat(): Float = playbackRateLabel.toFloatOrNull() ?: 1f

    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs?.getString(KEY_PLAYBACK_RATE, "1.0").orEmpty().trim()
        hasLocalSaved = prefs?.contains(KEY_PLAYBACK_RATE) == true && saved in VALID_RATES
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

    // 首次启动且本地没有保存过倍速时，采用服务端偏好里的全局倍速；之后以本地全局设置为准
    fun applyFromServer(label: String?) {
        if (hasLocalSaved) return
        val clean = label?.trim().orEmpty()
        if (clean !in VALID_RATES) return
        playbackRateLabel = clean
        saveLocal(clean)
        player?.let { apply(it) }
    }

    fun setRate(label: String) {
        val clean = label.trim()
        if (clean !in VALID_RATES) return
        playbackRateLabel = clean
        saveLocal(clean)
        player?.let { apply(it) }
        scope.launch {
            runCatching {
                ApiClient.savePreferences(JSONObject().put("playbackRate", clean))
            }
        }
    }

    private fun saveLocal(label: String) {
        hasLocalSaved = true
        runCatching {
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putString(KEY_PLAYBACK_RATE, label)
                ?.apply()
        }
    }
}
