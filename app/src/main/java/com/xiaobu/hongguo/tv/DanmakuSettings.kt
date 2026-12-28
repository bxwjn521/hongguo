package com.xiaobu.hongguo.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject

/**
 * 全局弹幕设置：任意播放位置修改后全局生效，仅本地持久化。
 */
object DanmakuSettings {
    private const val PREFS_NAME = "hongguo_tv_prefs"
    private const val KEY_ENABLED = "danmaku_enabled"
    private const val KEY_ROWS = "danmaku_rows"
    private const val KEY_SPEED = "danmaku_speed"
    private const val KEY_OPACITY = "danmaku_opacity"
    private const val KEY_FONT_SIZE = "danmaku_font_size"
    private const val KEY_SCROLL_SECONDS = "danmaku_scroll_seconds"
    private const val MIN_ROWS = 1
    private const val MAX_ROWS = 5
    private val VALID_SPEEDS = listOf("fast", "medium", "slow")
    private const val MIN_FONT_SIZE = 12
    private const val MAX_FONT_SIZE = 48
    private const val DEFAULT_FONT_SIZE = 30
    private const val MIN_SCROLL_SECONDS = 3
    private const val MAX_SCROLL_SECONDS = 60
    private const val DEFAULT_SCROLL_SECONDS = 16

    private var appContext: Context? = null

    var enabled by mutableStateOf(true)
        private set
    var rows by mutableIntStateOf(3)
        private set
    var speed by mutableStateOf("medium")
        private set
    var opacity by mutableFloatStateOf(0.8f)
        private set
    var fontSize by mutableIntStateOf(DEFAULT_FONT_SIZE)
        private set
    var scrollSeconds by mutableIntStateOf(DEFAULT_SCROLL_SECONDS)
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        enabled = prefs.getBoolean(KEY_ENABLED, enabled)
        rows = prefs.getInt(KEY_ROWS, rows).coerceIn(MIN_ROWS, MAX_ROWS)
        speed = prefs.getString(KEY_SPEED, speed).orEmpty().let { if (it in VALID_SPEEDS) it else speed }
        opacity = prefs.getFloat(KEY_OPACITY, opacity).coerceIn(0.01f, 1f)
        fontSize = prefs.getInt(KEY_FONT_SIZE, fontSize).coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
        scrollSeconds = prefs.getInt(KEY_SCROLL_SECONDS, secondsForSpeed(speed)).coerceIn(MIN_SCROLL_SECONDS, MAX_SCROLL_SECONDS)
    }

    fun updateEnabled(value: Boolean) {
        enabled = value
        save { putBoolean(KEY_ENABLED, value) }
        push(JSONObject().put("danmakuEnabled", value))
    }

    fun updateRows(value: Int) {
        rows = value.coerceIn(MIN_ROWS, MAX_ROWS)
        save { putInt(KEY_ROWS, rows) }
        push(JSONObject().put("danmakuRows", rows))
    }

    fun updateSpeed(value: String) {
        if (value !in VALID_SPEEDS) return
        speed = value
        scrollSeconds = secondsForSpeed(value)
        save {
            putString(KEY_SPEED, value)
            putInt(KEY_SCROLL_SECONDS, scrollSeconds)
        }
        push(JSONObject().put("danmakuSpeed", value).put("danmakuScrollSeconds", scrollSeconds))
    }

    fun updateScrollSeconds(value: Int) {
        scrollSeconds = value.coerceIn(MIN_SCROLL_SECONDS, MAX_SCROLL_SECONDS)
        speed = when {
            scrollSeconds <= 12 -> "fast"
            scrollSeconds >= 20 -> "slow"
            else -> "medium"
        }
        save {
            putInt(KEY_SCROLL_SECONDS, scrollSeconds)
            putString(KEY_SPEED, speed)
        }
        push(JSONObject().put("danmakuScrollSeconds", scrollSeconds).put("danmakuSpeed", speed))
    }

    private fun secondsForSpeed(value: String): Int = when (value) {
        "fast" -> 12
        "slow" -> 20
        else -> 16
    }

    fun updateOpacity(value: Float) {
        opacity = value.coerceIn(0.01f, 1f)
        save { putFloat(KEY_OPACITY, opacity) }
        push(JSONObject().put("danmakuOpacity", opacity.toDouble()))
    }

    fun updateFontSize(value: Int) {
        fontSize = value.coerceIn(MIN_FONT_SIZE, MAX_FONT_SIZE)
        save { putInt(KEY_FONT_SIZE, fontSize) }
        push(JSONObject().put("danmakuFontSize", fontSize))
    }

    // 首次使用且本地没有保存过弹幕设置时，采用服务端偏好里的全局弹幕设置
    private fun save(block: android.content.SharedPreferences.Editor.() -> Unit) {
        runCatching {
            val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
            prefs.edit().apply(block).apply()
        }
    }

    private fun push(updates: JSONObject) {
        // 设置仅保存在本机，不上传服务端
    }
}
