package com.xiaobu.hongguo.tablet

import android.content.Context
import android.content.SharedPreferences
import com.hongguotv.core.Series
import com.hongguotv.core.TrialHint
import org.json.JSONArray
import org.json.JSONObject

data class CachedFeed(
    val items: List<Series>,
    val cursor: String,
    val nextPage: Int,
    val hasMore: Boolean,
    val hints: Map<String, TrialHint>,
    val lastPage: Int = 0,
    val lastSeriesId: String = "",
    val lastEpisodeIndex: Int = 0,
    val lastPositionMs: Long = 0L,
    val hasSession: Boolean = false,
    val updatedAt: Long = 0L,
)

/** 首页推荐队列本地缓存：二次启动直接恢复队列/游标，首部可毫秒级起播。 */
object FeedCache {
    private const val PREFS = "hongguo_phone_feed_cache_v1"
    const val PROGRESS_TTL_MS = 10 * 60 * 1000L
    private var prefs: SharedPreferences? = null
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun save(
        key: String,
        items: List<Series>,
        cursor: String,
        nextPage: Int,
        hasMore: Boolean,
        hints: Map<String, TrialHint>,
        lastPage: Int = 0,
        lastSeriesId: String = "",
        lastEpisodeIndex: Int = 0,
        lastPositionMs: Long = 0L,
        hasSession: Boolean = false,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        val p = prefs ?: return
        runCatching {
            val arr = JSONArray()
            items.forEach { arr.put(it.toJson()) }
            val hintObj = JSONObject()
            items.forEach { s ->
                hints[s.id]?.let { h ->
                    hintObj.put(s.id, JSONObject().put("vid", h.episodeId).put("count", h.episodeCount))
                }
            }
            val obj = JSONObject()
                .put("items", arr)
                .put("cursor", cursor)
                .put("nextPage", nextPage)
                .put("hasMore", hasMore)
                .put("lastPage", lastPage)
                .put("lastSeriesId", lastSeriesId)
                .put("lastEpisodeIndex", lastEpisodeIndex)
                .put("lastPositionMs", lastPositionMs)
                .put("hasSession", hasSession)
                .put("updatedAt", updatedAt)
                .put("hints", hintObj)
            p.edit().putString(key, obj.toString()).apply()
        }
    }

    fun clear(key: String) {
        prefs?.edit()?.remove(key)?.apply()
    }

    fun load(key: String): CachedFeed? {
        val raw = prefs?.getString(key, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val updatedAt = obj.optLong("updatedAt", 0L)
            // 首页无限流（真人/AI/推荐）播放进度记录只保留 10 分钟，超时删除
            if (updatedAt <= 0L || System.currentTimeMillis() - updatedAt > PROGRESS_TTL_MS) {
                prefs?.edit()?.remove(key)?.apply()
                return null
            }
            val arr = obj.optJSONArray("items") ?: return null
            val items = mutableListOf<Series>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { Series.fromJson(it) }?.takeIf { it.id.isNotBlank() && it.title.isNotBlank() }?.let { items.add(it) }
            }
            if (items.isEmpty()) return null
            val hints = mutableMapOf<String, TrialHint>()
            obj.optJSONObject("hints")?.let { h ->
                val keys = h.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val o = h.optJSONObject(id) ?: continue
                    val vid = o.optString("vid")
                    val count = o.optInt("count")
                    if (vid.isNotBlank() && count > 0) hints[id] = TrialHint(vid, count)
                }
            }
            CachedFeed(
                items = items,
                cursor = obj.optString("cursor"),
                nextPage = obj.optInt("nextPage", 1),
                hasMore = obj.optBoolean("hasMore", true),
                hints = hints,
                lastPage = obj.optInt("lastPage", 0),
                lastSeriesId = obj.optString("lastSeriesId"),
                lastEpisodeIndex = obj.optInt("lastEpisodeIndex", 0),
                lastPositionMs = obj.optLong("lastPositionMs", 0L),
                hasSession = obj.optBoolean("hasSession", false),
                updatedAt = updatedAt,
            )
        }.getOrNull()
    }
}
