package com.xiaobu.hongguo.tv

import android.content.Context
import android.content.SharedPreferences
import com.hongguotv.core.CloudProgress
import org.json.JSONArray
import org.json.JSONObject

/** TV 本机历史与已看集合存储：历史不再写 NAS，已看集合仍可按红果账号同步到 NAS。 */
object TvLocalStore {
    data class LocalHistory(
        val seriesId: String,
        val title: String,
        val cover: String,
        val episodeIndex: Int,
        val positionSec: Double,
        val episodeCount: Int,
        val updatedAt: Long,
    )

    private const val PREFS = "hongguo_tv_local_v1"
    private var prefs: SharedPreferences? = null
    private val history = mutableListOf<LocalHistory>()
    private val episodeProgress = LinkedHashMap<String, Double>()
    private var watchedData: Map<String, Map<String, Set<Int>>> = emptyMap()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        history.clear()
        history.addAll(parseHistory(p.getString("history", "[]").orEmpty()))
        episodeProgress.clear()
        episodeProgress.putAll(parseEpisodeProgress(p.getString("episode_progress_v1", "{}").orEmpty()))
        watchedData = parseWatched(p.getString("watched_sets_v1", "{}").orEmpty())
    }

    @Synchronized
    fun recordHistory(
        seriesId: String,
        title: String,
        cover: String,
        episodeIndex: Int,
        positionSec: Double,
        episodeCount: Int,
        updatedAt: Long = System.currentTimeMillis(),
    ) {
        val sid = seriesId.trim()
        if (sid.isBlank()) return
        val idx = episodeIndex.coerceAtLeast(1)
        val pos = positionSec.coerceAtLeast(0.0)
        history.removeAll { it.seriesId == sid }
        history.add(
            0,
            LocalHistory(
                sid,
                title.trim(),
                cover.trim(),
                idx,
                pos,
                episodeCount.coerceAtLeast(0),
                updatedAt,
            ),
        )
        while (history.size > 500) history.removeAt(history.lastIndex)
        persistHistory()
    }

    @Synchronized
    fun historyFor(seriesId: String): LocalHistory? =
        history.firstOrNull { it.seriesId == seriesId.trim() }

    /** 按集记录播放进度（本地），用于切回该集时续播。 */
    @Synchronized
    fun recordEpisodeProgress(seriesId: String, episodeIndex: Int, positionSec: Double, durationSec: Double) {
        val sid = seriesId.trim()
        if (sid.isBlank() || episodeIndex <= 0) return
        val key = "$sid:$episodeIndex"
        val pos = positionSec.coerceAtLeast(0.0)
        if (pos <= 0.0) return
        // 已播放到片尾视为看完，切回该集时从头播放
        val finished = durationSec > 0.0 && (pos >= durationSec - 2.0 || pos / durationSec >= 0.98)
        if (finished) {
            if (episodeProgress.remove(key) != null) persistEpisodeProgress()
            return
        }
        val old = episodeProgress[key]
        if (old != null && kotlin.math.abs(old - pos) < 0.5) return
        episodeProgress.remove(key)
        episodeProgress[key] = pos
        while (episodeProgress.size > 2000) {
            val firstKey = episodeProgress.keys.firstOrNull() ?: break
            episodeProgress.remove(firstKey)
        }
        persistEpisodeProgress()
    }

    @Synchronized
    fun episodeProgressSec(seriesId: String, episodeIndex: Int): Double {
        val sid = seriesId.trim()
        if (sid.isBlank() || episodeIndex <= 0) return 0.0
        return episodeProgress["$sid:$episodeIndex"] ?: 0.0
    }

    @Synchronized
    fun clearEpisodeProgress(seriesId: String, episodeIndex: Int) {
        val sid = seriesId.trim()
        if (sid.isBlank() || episodeIndex <= 0) return
        if (episodeProgress.remove("$sid:$episodeIndex") != null) persistEpisodeProgress()
    }

    @Synchronized
    private fun removeEpisodeProgressForSeries(seriesIds: Collection<String>) {
        val targets = seriesIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (targets.isEmpty() || episodeProgress.isEmpty()) return
        val removed = episodeProgress.keys.removeAll { key ->
            targets.any { prefix -> key.startsWith("$prefix:") }
        }
        if (removed) persistEpisodeProgress()
    }

    private fun persistEpisodeProgress() {
        val obj = JSONObject()
        for ((key, value) in episodeProgress) obj.put(key, value)
        prefs?.edit()?.putString("episode_progress_v1", obj.toString())?.apply()
    }

    private fun parseEpisodeProgress(raw: String): Map<String, Double> = runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, Double>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optDouble(key, 0.0)
            if (value > 0.0 && !value.isNaN()) out[key] = value
        }
        out
    }.getOrDefault(emptyMap())

    @Synchronized
    fun historyList(): List<LocalHistory> = history.sortedByDescending { it.updatedAt }

    /** 持久化官方推荐流分页游标（每个分类+账号隔离），供重启后继续上次分页。 */
    @Synchronized
    fun saveFeedSlot(category: String, scope: String, snapshot: String, nextPage: Int) {
        if (snapshot.isBlank()) return
        val obj = JSONObject()
            .put("snapshot", snapshot)
            .put("nextPage", nextPage.coerceAtLeast(1))
        prefs?.edit()?.putString("feed_slot_${category}_${scope}", obj.toString())?.apply()
    }

    @Synchronized
    fun loadFeedSlot(category: String, scope: String): Pair<String, Int>? = runCatching {
        val raw = prefs?.getString("feed_slot_${category}_${scope}", null) ?: return null
        val obj = JSONObject(raw)
        val snapshot = obj.optString("snapshot")
        if (snapshot.isBlank()) return null
        snapshot to obj.optInt("nextPage", 1).coerceAtLeast(1)
    }.getOrNull()

    @Synchronized
    fun clearFeedSlot(category: String, scope: String) {
        prefs?.edit()?.remove("feed_slot_${category}_${scope}")?.apply()
    }

    @Synchronized
    fun clearAllFeedSlots() {
        val p = prefs ?: return
        val keys = p.all.keys.filter { it.startsWith("feed_slot_") }
        if (keys.isEmpty()) return
        val editor = p.edit()
        keys.forEach { editor.remove(it) }
        editor.apply()
    }

    @Synchronized
    fun removeHistory(seriesIds: Collection<String>) {
        val targets = seriesIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (targets.isEmpty()) return
        val removed = history.removeAll { it.seriesId in targets }
        if (removed) persistHistory()
        removeEpisodeProgressForSeries(targets)
    }

    @Synchronized
    fun mergeCloudHistory(items: List<CloudProgress>): Boolean {
        var changed = false
        for (item in items) {
            val sid = item.series.id.trim()
            if (sid.isBlank()) continue
            val existing = history.firstOrNull { it.seriesId == sid }
            if (existing != null && existing.updatedAt >= item.updatedAt) continue
            history.removeAll { it.seriesId == sid }
            val episodeCount = maxOf(item.episodeCount, item.series.let { epCountFromBadge(it.badge) })
            history.add(
                0,
                LocalHistory(
                    sid,
                    item.series.title.trim().ifBlank { existing?.title.orEmpty() },
                    item.series.cover.trim().ifBlank { existing?.cover.orEmpty() },
                    item.episodeIndex + 1,
                    item.position / 1000.0,
                    episodeCount,
                    item.updatedAt,
                ),
            )
            changed = true
        }
        // 云端历史为账号历史最终依据：云端已删除且本机较早的记录同步移除（保留最近 60 秒刚写入、可能还在上传的记录）
        val cloudIds = items.map { it.series.id }.toSet()
        val cutoff = System.currentTimeMillis() - 60_000L
        val removed = history.removeAll { it.seriesId !in cloudIds && it.updatedAt < cutoff }
        if (changed || removed) {
            history.sortByDescending { it.updatedAt }
            while (history.size > 500) history.removeAt(history.lastIndex)
            persistHistory()
        }
        return changed || removed
    }

    @Synchronized
    fun clearHistory() {
        if (history.isEmpty()) return
        val ids = history.map { it.seriesId }
        history.clear()
        persistHistory()
        removeEpisodeProgressForSeries(ids)
    }

    private fun epCountFromBadge(badge: String): Int =
        Regex("全\\s*(\\d+)\\s*集").find(badge)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun persistHistory() {
        val arr = JSONArray()
        for (item in history) {
            arr.put(
                JSONObject()
                    .put("series_id", item.seriesId)
                    .put("series_title", item.title)
                    .put("cover", item.cover)
                    .put("episode_index", item.episodeIndex)
                    .put("position_sec", item.positionSec)
                    .put("episode_count", item.episodeCount)
                    .put("updated_at", item.updatedAt)
            )
        }
        prefs?.edit()?.putString("history", arr.toString())?.apply()
    }

    private fun parseHistory(raw: String): List<LocalHistory> = runCatching {
        val arr = JSONArray(raw)
        val list = mutableListOf<LocalHistory>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sid = o.optString("series_id").trim()
            if (sid.isBlank()) continue
            list.add(
                LocalHistory(
                    sid,
                    o.optString("series_title"),
                    o.optString("cover"),
                    o.optInt("episode_index", 1).coerceAtLeast(1),
                    o.optDouble("position_sec", 0.0).coerceAtLeast(0.0),
                    o.optInt("episode_count", 0).coerceAtLeast(0),
                    o.optLong("updated_at", 0L),
                )
            )
        }
        list
    }.getOrDefault(emptyList())

    // ===== 已看集合（按红果用户 ID / 未登录空间隔离） =====

    fun currentOwner(): String {
        val id = TVAccountManager.profile?.id?.trim().orEmpty()
        return if (id.isNotBlank()) "user:$id" else "anon"
    }

    @Synchronized
    fun watchedFor(seriesId: String): Set<Int> =
        watchedData[currentOwner()]?.get(seriesId) ?: emptySet()

    @Synchronized
    fun setWatched(seriesId: String, indexes: Collection<Int>): Boolean {
        val sid = seriesId.trim()
        if (sid.isBlank()) return false
        val clean = indexes.filter { it > 0 }.toSet()
        if (clean.isEmpty()) return false
        val owner = currentOwner()
        val ownerMap = watchedData[owner].orEmpty().toMutableMap()
        val current = ownerMap[sid].orEmpty()
        val merged = current + clean
        if (merged == current) return false
        ownerMap[sid] = merged
        watchedData = watchedData + (owner to ownerMap)
        persistWatched()
        return true
    }

    @Synchronized
    fun snapshotWatchedForUser(userId: String): Map<String, List<Int>> {
        val key = "user:${userId.trim()}"
        if (key == "user:") return emptyMap()
        return watchedData[key].orEmpty().mapValues { it.value.sorted() }
    }

    @Synchronized
    fun mergeWatchedForUser(userId: String, incoming: Map<String, Collection<Int>>): Boolean {
        val key = "user:${userId.trim()}"
        if (key == "user:" || incoming.isEmpty()) return false
        val ownerMap = watchedData[key].orEmpty().toMutableMap()
        var changed = false
        for ((sid, indexes) in incoming) {
            if (sid.isBlank()) continue
            val valid = indexes.filter { it > 0 }
            if (valid.isEmpty()) continue
            val current = ownerMap[sid].orEmpty()
            val merged = current + valid
            if (merged != current) {
                ownerMap[sid] = merged
                changed = true
            }
        }
        if (!changed) return false
        watchedData = watchedData + (key to ownerMap)
        persistWatched()
        return true
    }

    @Synchronized
    fun mergeAnonymousWatchedIntoUser(userId: String): Boolean {
        val key = "user:${userId.trim()}"
        if (key == "user:") return false
        val anonMap = watchedData["anon"].orEmpty()
        if (anonMap.isEmpty()) return false
        val userMap = watchedData[key].orEmpty().toMutableMap()
        for ((sid, set) in anonMap) {
            userMap[sid] = userMap[sid].orEmpty() + set
        }
        watchedData = (watchedData - "anon") + (key to userMap)
        persistWatched()
        return true
    }


    @Synchronized
    fun searchHistory(): List<String> = prefs?.getString("search_history", "[]")
        ?.let { raw -> runCatching { org.json.JSONArray(raw) }.getOrNull()?.let { arr ->
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).trim().takeIf { it.isNotEmpty() } }
        } } ?: emptyList()

    @Synchronized
    fun updateSearchHistory(action: String, keyword: String = ""): List<String> {
        val kw = keyword.trim()
        val current = searchHistory().toMutableList()
        val next = when (action) {
            "add" -> if (kw.isBlank()) current else listOf(kw) + current.filter { it != kw }
            "remove" -> if (kw.isBlank()) current else current.filter { it != kw }
            "clear" -> mutableListOf()
            else -> current
        }.take(10)
        val arr = JSONArray()
        next.forEach { arr.put(it) }
        prefs?.edit()?.putString("search_history", arr.toString())?.apply()
        return next
    }

    private fun persistWatched() {
        val root = JSONObject()
        for ((owner, seriesMap) in watchedData) {
            val ownerObj = JSONObject()
            for ((sid, set) in seriesMap) {
                val arr = JSONArray()
                set.sorted().forEach { arr.put(it) }
                ownerObj.put(sid, arr)
            }
            root.put(owner, ownerObj)
        }
        prefs?.edit()?.putString("watched_sets_v1", root.toString())?.apply()
    }

    private fun parseWatched(raw: String): Map<String, Map<String, Set<Int>>> = runCatching {
        val root = JSONObject(raw)
        val result = mutableMapOf<String, Map<String, Set<Int>>>()
        val owners = root.keys()
        while (owners.hasNext()) {
            val owner = owners.next()
            val obj = root.optJSONObject(owner) ?: continue
            val seriesMap = mutableMapOf<String, Set<Int>>()
            val ids = obj.keys()
            while (ids.hasNext()) {
                val sid = ids.next()
                val arr = obj.optJSONArray(sid) ?: continue
                val set = mutableSetOf<Int>()
                for (i in 0 until arr.length()) {
                    val n = arr.optInt(i, 0)
                    if (n > 0) set.add(n)
                }
                if (set.isNotEmpty() && sid.isNotBlank()) seriesMap[sid] = set
            }
            if (seriesMap.isNotEmpty()) result[owner] = seriesMap
        }
        result
    }.getOrDefault(emptyMap())
}
