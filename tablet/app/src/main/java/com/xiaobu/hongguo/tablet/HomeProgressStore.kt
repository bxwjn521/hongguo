package com.xiaobu.hongguo.tablet

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

data class HomeProgress(
    val episodeIndex: Int,
    val positionMs: Long,
    val updatedAt: Long,
)

/**
 * 首页无限流按剧保存的临时播放进度（每部剧独立记录，10 分钟未更新自动删除）。
 * 与推荐队列、游标、FeedCache、SwipedSeriesStore 和 LocalStore 历史隔离，
 * 保存进度不会改变推荐请求、过滤参数或触发重新加载。
 */
object HomeProgressStore {
    private const val PREFS = "hongguo_tablet_home_progress_v1"
    private const val KEY = "records"
    private const val TTL_MS = 10 * 60 * 1000L
    private const val MAX_PER_SCOPE = 80

    private var prefs: SharedPreferences? = null
    private val records = mutableMapOf<String, MutableMap<String, HomeProgress>>()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        load()
    }

    private fun load() {
        val raw = prefs?.getString(KEY, null) ?: return
        runCatching {
            val root = JSONObject(raw)
            val scopes = root.keys()
            val now = System.currentTimeMillis()
            while (scopes.hasNext()) {
                val scope = scopes.next()
                val obj = root.optJSONObject(scope) ?: continue
                val map = records.getOrPut(scope) { mutableMapOf() }
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val id = keys.next().trim()
                    val row = obj.optJSONObject(id) ?: continue
                    val updatedAt = row.optLong("updatedAt", 0L)
                    if (id.isEmpty() || updatedAt <= 0L || now - updatedAt > TTL_MS) continue
                    map[id] = HomeProgress(
                        row.optInt("episodeIndex", 0).coerceAtLeast(0),
                        row.optLong("positionMs", 0L).coerceAtLeast(0L),
                        updatedAt,
                    )
                }
                if (map.isEmpty()) records.remove(scope)
            }
        }
    }

    private fun save() {
        val p = prefs ?: return
        runCatching {
            val root = JSONObject()
            for ((scope, map) in records) {
                if (map.isEmpty()) continue
                val obj = JSONObject()
                for ((id, item) in map) {
                    obj.put(
                        id,
                        JSONObject()
                            .put("episodeIndex", item.episodeIndex)
                            .put("positionMs", item.positionMs)
                            .put("updatedAt", item.updatedAt),
                    )
                }
                root.put(scope, obj)
            }
            p.edit().putString(KEY, root.toString()).apply()
        }
    }

    @Synchronized
    fun record(scope: String, seriesId: String, episodeIndex: Int, positionMs: Long, now: Long = System.currentTimeMillis()) {
        val id = seriesId.trim()
        if (scope.isBlank() || id.isEmpty() || id.length > 32) return
        val map = records.getOrPut(scope) { mutableMapOf() }
        map.entries.removeAll { now - it.value.updatedAt > TTL_MS }
        map[id] = HomeProgress(episodeIndex.coerceAtLeast(0), positionMs.coerceAtLeast(0L), now)
        if (map.size > MAX_PER_SCOPE) {
            map.entries.sortedBy { it.value.updatedAt }.take(map.size - MAX_PER_SCOPE).forEach { map.remove(it.key) }
        }
        save()
    }

    @Synchronized
    fun get(scope: String, seriesId: String, now: Long = System.currentTimeMillis()): HomeProgress? {
        val map = records[scope] ?: return null
        val id = seriesId.trim()
        val item = map[id] ?: return null
        if (now - item.updatedAt > TTL_MS) {
            map.remove(id)
            if (map.isEmpty()) records.remove(scope)
            save()
            return null
        }
        return item
    }

    @Synchronized
    fun clearScope(scope: String) {
        if (records.remove(scope) != null) save()
    }

    @Synchronized
    fun prune(now: Long = System.currentTimeMillis()) {
        var changed = false
        for ((scope, map) in records) {
            val before = map.size
            map.entries.removeAll { now - it.value.updatedAt > TTL_MS }
            if (map.size != before) changed = true
            if (map.isEmpty()) records.remove(scope)
        }
        if (changed) save()
    }
}
