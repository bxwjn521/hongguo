package com.xiaobu.hongguo.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 全局弹幕设置：任意播放位置修改后全局生效，本地持久化并同步到服务端偏好。
 */
object DanmakuSettings {
    private const val PREFS_NAME = "hongguo_tv_prefs"
    private const val KEY_ENABLED = "danmaku_enabled"
    private const val KEY_ROWS = "danmaku_rows"
    private const val KEY_SPEED = "danmaku_speed"
    private const val KEY_OPACITY = "danmaku_opacity"
    private val VALID_ROWS = listOf(1, 3, 5)
    private val VALID_SPEEDS = listOf("fast", "medium", "slow")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var appContext: Context? = null
    private var hasLocalSaved = false

    var enabled by mutableStateOf(true)
        private set
    var rows by mutableIntStateOf(3)
        private set
    var speed by mutableStateOf("medium")
        private set
    var opacity by mutableFloatStateOf(0.8f)
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
        hasLocalSaved = listOf(KEY_ENABLED, KEY_ROWS, KEY_SPEED, KEY_OPACITY).any { prefs.contains(it) }
        enabled = prefs.getBoolean(KEY_ENABLED, enabled)
        rows = prefs.getInt(KEY_ROWS, rows).let { if (it in VALID_ROWS) it else rows }
        speed = prefs.getString(KEY_SPEED, speed).orEmpty().let { if (it in VALID_SPEEDS) it else speed }
        opacity = prefs.getFloat(KEY_OPACITY, opacity).coerceIn(0.1f, 1f)
    }

    fun updateEnabled(value: Boolean) {
        enabled = value
        save { putBoolean(KEY_ENABLED, value) }
        push(JSONObject().put("danmakuEnabled", value))
    }

    fun updateRows(value: Int) {
        if (value !in VALID_ROWS) return
        rows = value
        save { putInt(KEY_ROWS, value) }
        push(JSONObject().put("danmakuRows", value))
    }

    fun updateSpeed(value: String) {
        if (value !in VALID_SPEEDS) return
        speed = value
        save { putString(KEY_SPEED, value) }
        push(JSONObject().put("danmakuSpeed", value))
    }

    fun updateOpacity(value: Float) {
        opacity = value.coerceIn(0.1f, 1f)
        save { putFloat(KEY_OPACITY, opacity) }
        push(JSONObject().put("danmakuOpacity", opacity.toDouble()))
    }

    // 首次使用且本地没有保存过弹幕设置时，采用服务端偏好里的全局弹幕设置
    fun applyFromServer(prefs: JSONObject) {
        if (hasLocalSaved) return
        var changed = false
        if (prefs.has("danmakuEnabled")) {
            enabled = prefs.optBoolean("danmakuEnabled", enabled)
            changed = true
        }
        if (prefs.has("danmakuRows")) {
            val value = prefs.optInt("danmakuRows", rows)
            if (value in VALID_ROWS) {
                rows = value
                changed = true
            }
        }
        if (prefs.has("danmakuSpeed")) {
            val value = prefs.optString("danmakuSpeed")
            if (value in VALID_SPEEDS) {
                speed = value
                changed = true
            }
        }
        if (prefs.has("danmakuOpacity")) {
            val value = prefs.optDouble("danmakuOpacity", opacity.toDouble()).toFloat()
            if (value.isFinite()) {
                opacity = value.coerceIn(0.1f, 1f)
                changed = true
            }
        }
        if (changed) {
            save {
                putBoolean(KEY_ENABLED, enabled)
                putInt(KEY_ROWS, rows)
                putString(KEY_SPEED, speed)
                putFloat(KEY_OPACITY, opacity)
            }
        }
    }

    private fun save(block: android.content.SharedPreferences.Editor.() -> Unit) {
        hasLocalSaved = true
        runCatching {
            val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
            prefs.edit().apply(block).apply()
        }
    }

    private fun push(updates: JSONObject) {
        scope.launch {
            runCatching { ApiClient.savePreferences(updates) }
        }
    }
}
