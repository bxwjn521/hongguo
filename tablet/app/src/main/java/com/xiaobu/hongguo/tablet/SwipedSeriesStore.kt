package com.xiaobu.hongguo.tablet

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import org.json.JSONObject

/** 首页自动播放流：本地记录已刷过的短剧，3 天后过期恢复（对齐 TV 端/网页端逻辑）。 */
object SwipedSeriesStore {
    private const val PREFS = "hongguo_phone_swiped_series_v1"
    private const val KEY_MAP = "map"
    private const val TTL_MS = 3L * 24 * 60 * 60 * 1000L
    private var prefs: SharedPreferences? = null
    private val map = mutableMapOf<String, Long>()
    private var loaded = false
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val deferredSave = Runnable {
        ioExecutor.execute {
            val text = synchronized(map) {
                val obj = JSONObject()
                for ((id, expire) in map) obj.put(id, expire)
                obj.toString()
            }
            prefs?.edit()?.putString(KEY_MAP, text)?.apply()
        }
    }

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        load()
    }

    private fun load() {
        val raw = prefs?.getString(KEY_MAP, null) ?: return
        val now = System.currentTimeMillis()
        var changed = false
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val expire = obj.optLong(id, 0L)
                if (id.isNotBlank() && expire > now) map[id] = expire else changed = true
            }
        }.onFailure { changed = true }
        if (changed) save()
    }

    private fun save() {
        // 滑剧时每页都会标记，合并延迟后在后台线程序列化写盘，避免主线程每次拼 861 条 JSON 卡顿
        mainHandler.removeCallbacks(deferredSave)
        mainHandler.postDelayed(deferredSave, 700)
    }

    fun isSwiped(seriesId: String): Boolean {
        val id = seriesId.trim()
        if (id.isEmpty()) return false
        val expire = map[id] ?: return false
        if (expire > System.currentTimeMillis()) return true
        map.remove(id)
        save()
        return false
    }

    fun markSwiped(seriesId: String) {
        val id = seriesId.trim()
        if (id.isEmpty()) return
        map[id] = System.currentTimeMillis() + TTL_MS
        save()
    }

    fun recentIds(limit: Int = 300): List<String> {
        val now = System.currentTimeMillis()
        return synchronized(map) {
            map.entries
                .asSequence()
                .filter { it.value > now }
                .sortedByDescending { it.value }
                .map { it.key }
                .take(limit.coerceAtLeast(1))
                .toList()
        }
    }

    fun clear() {
        synchronized(map) { map.clear() }
        save()
    }
}
