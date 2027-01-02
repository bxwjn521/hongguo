package com.xiaobu.hongguo.tablet

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hongguotv.core.CloudReservation
import com.hongguotv.core.Series
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

data class SavedDrama(
    val series: Series,
    val addedAt: Long,
    val episodeIndex: Int = 0,
    val positionMs: Long = 0L,
    val publishAt: Long = 0L,
    val reservationItemId: String = "",
)

object LocalStore {
    private const val PREFS = "hongguo_phone_local_v1"
    private var prefs: SharedPreferences? = null
    private var loaded = false
    private val saveExecutor = Executors.newSingleThreadExecutor()
    private val saveLock = Any()
    private var saveRunning = false
    private var savePending = false
    private var pendingFavorites: List<SavedDrama> = emptyList()
    private var pendingReservations: List<SavedDrama> = emptyList()
    private var pendingHistory: List<SavedDrama> = emptyList()
    private var pendingWatched: String = "{}"
    private var pendingEpisodeProgress: String = "{}"
    private val episodeProgress = LinkedHashMap<String, Long>()
    private var watchedData by mutableStateOf<Map<String, Map<String, Set<Int>>>>(emptyMap())
    private var pendingDeletedHistory: Set<String> = emptySet()
    private val deletedHistoryIds = mutableSetOf<String>()

    val favorites = mutableStateListOf<SavedDrama>()
    val reservations = mutableStateListOf<SavedDrama>()
    val history = mutableStateListOf<SavedDrama>()
    val searchHistory = mutableStateListOf<String>()

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        favorites.addAll(parseList(p.getString("favorites", "[]").orEmpty()))
        reservations.addAll(parseList(p.getString("reservations", "[]").orEmpty()))
        val loadedHistory = parseList(p.getString("history", "[]").orEmpty())
        val cleanedHistory = loadedHistory.map { entry ->
            // 历史接口不提供官方角标，清理之前旧版本补查留下的角标
            if (entry.series.officialBadge.isNotBlank()) entry.copy(series = entry.series.copy(officialBadge = "")) else entry
        }
        history.addAll(cleanedHistory)
        watchedData = parseWatched(p.getString("watched_sets_v1", "{}").orEmpty())
        episodeProgress.clear()
        episodeProgress.putAll(parseEpisodeProgress(p.getString("episode_progress_v1", "{}").orEmpty()))
        p.getStringSet("deleted_history_ids", emptySet())?.let { deletedHistoryIds.addAll(it) }
        if (cleanedHistory != loadedHistory) save()
        runCatching {
            val arr = JSONArray(p.getString("search_history", "[]").orEmpty())
            for (i in 0 until arr.length()) {
                val kw = arr.optString(i).trim()
                if (kw.isNotBlank()) searchHistory.add(kw)
            }
        }
    }

    private fun parseList(raw: String): List<SavedDrama> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val s = o.optJSONObject("series") ?: return@mapNotNull null
            val id = s.optString("id")
            val title = s.optString("title")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            SavedDrama(
                Series(
                    id = id,
                    title = title,
                    cover = s.optString("cover"),
                    description = s.optString("description"),
                    badge = s.optString("badge"),
                    tags = s.optString("tags"),
                    officialBadge = s.optString("officialBadge"),
                ),
                addedAt = o.optLong("addedAt", 0L),
                episodeIndex = o.optInt("episodeIndex", 0),
                positionMs = o.optLong("positionMs", 0L),
                publishAt = o.optLong("publishAt", 0L),
                reservationItemId = o.optString("reservationItemId", ""),
            )
        }
    }.getOrDefault(emptyList())

    private fun encode(list: List<SavedDrama>): String {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject()
                    .put("series", d.series.toJson())
                    .put("addedAt", d.addedAt)
                    .put("episodeIndex", d.episodeIndex)
                    .put("positionMs", d.positionMs)
                    .put("publishAt", d.publishAt)
                    .put("reservationItemId", d.reservationItemId)
            )
        }
        return arr.toString()
    }

    private fun save() {
        val p = prefs ?: return
        synchronized(saveLock) {
            // 只做引用快照（很轻），JSON 序列化和写盘放到后台线程合并执行，避免历史很多时卡主线程
            pendingFavorites = favorites.toList()
            pendingReservations = reservations.toList()
            pendingHistory = history.toList()
            pendingWatched = encodeWatched(watchedData)
            pendingEpisodeProgress = encodeEpisodeProgress(episodeProgress)
            pendingDeletedHistory = deletedHistoryIds.toSet()
            if (saveRunning) {
                savePending = true
                return
            }
            saveRunning = true
        }
        saveExecutor.execute { flushSave(p) }
    }

    private fun flushSave(p: SharedPreferences) {
        while (true) {
            val fav: List<SavedDrama>
            val res: List<SavedDrama>
            val hist: List<SavedDrama>
            val watchedText: String
            val episodeText: String
            val deletedHist: Set<String>
            synchronized(saveLock) {
                fav = pendingFavorites
                res = pendingReservations
                hist = pendingHistory
                watchedText = pendingWatched
                episodeText = pendingEpisodeProgress
                deletedHist = pendingDeletedHistory
                savePending = false
            }
            val favText = encode(fav)
            val resText = encode(res)
            val histText = encode(hist)
            p.edit()
                .putString("favorites", favText)
                .putString("reservations", resText)
                .putString("history", histText)
                .putString("watched_sets_v1", watchedText)
                .putString("episode_progress_v1", episodeText)
                .putStringSet("deleted_history_ids", deletedHist)
                .apply()
            synchronized(saveLock) {
                if (!savePending) {
                    saveRunning = false
                    return
                }
            }
        }
    }

    fun isFavorite(id: String) = favorites.any { it.series.id == id }
    fun isReserved(id: String) = reservations.any { it.series.id == id }
    fun reservationFor(id: String): SavedDrama? = reservations.firstOrNull { it.series.id == id }

    fun toggleFavorite(series: Series) {
        val idx = favorites.indexOfFirst { it.series.id == series.id }
        if (idx >= 0) favorites.removeAt(idx) else favorites.add(0, SavedDrama(series, System.currentTimeMillis()))
        save()
    }

    fun toggleReservation(series: Series) {
        val idx = reservations.indexOfFirst { it.series.id == series.id }
        if (idx >= 0) reservations.removeAt(idx) else reservations.add(0, SavedDrama(series, System.currentTimeMillis()))
        save()
    }

    fun touchSeries(series: Series) {
        var changed = false
        for (list in listOf(favorites, reservations, history)) {
            val idx = list.indexOfFirst { it.series.id == series.id }
            if (idx >= 0 && list[idx].series != series) {
                list[idx] = list[idx].copy(series = series)
                changed = true
            }
        }
        if (changed) save()
    }

    fun recordHistory(series: Series, episodeIndex: Int, positionMs: Long) {
        val idx = history.indexOfFirst { it.series.id == series.id }
        val cleanSeries = if (series.officialBadge.isNotBlank()) series.copy(officialBadge = "") else series
        val item = SavedDrama(cleanSeries, System.currentTimeMillis(), episodeIndex, positionMs.coerceAtLeast(0L))
        if (idx >= 0) history.removeAt(idx)
        history.add(0, item)
        deletedHistoryIds.remove(series.id)
        while (history.size > 1000) history.removeAt(history.lastIndex)
        save()
    }

    fun historyFor(id: String): SavedDrama? = history.firstOrNull { it.series.id == id }

    /** 按集记录本机播放进度：切换上下集/选集后回到看过的剧集时从上次进度续播。 */
    fun recordEpisodeProgress(seriesId: String, episodeIndex: Int, positionMs: Long, durationMs: Long) {
        val sid = seriesId.trim()
        if (sid.isBlank() || episodeIndex < 0) return
        val pos = positionMs.coerceAtLeast(0L)
        if (pos <= 0L) return
        val key = "$sid:$episodeIndex"
        val finished = durationMs > 0L && (pos >= durationMs - 2000L || pos.toDouble() / durationMs >= 0.98)
        if (finished) {
            if (episodeProgress.remove(key) != null) save()
            return
        }
        if (episodeProgress[key] == pos) return
        episodeProgress.remove(key)
        episodeProgress[key] = pos
        while (episodeProgress.size > 2000) {
            val firstKey = episodeProgress.keys.firstOrNull() ?: break
            episodeProgress.remove(firstKey)
        }
        save()
    }

    fun episodeProgressMs(seriesId: String, episodeIndex: Int): Long {
        val sid = seriesId.trim()
        if (sid.isBlank() || episodeIndex < 0) return 0L
        return episodeProgress["$sid:$episodeIndex"] ?: 0L
    }

    fun clearEpisodeProgress(seriesId: String, episodeIndex: Int) {
        val sid = seriesId.trim()
        if (sid.isBlank() || episodeIndex < 0) return
        if (episodeProgress.remove("$sid:$episodeIndex") != null) save()
    }

    private fun removeEpisodeProgressForSeries(ids: Collection<String>) {
        val targets = ids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (targets.isEmpty() || episodeProgress.isEmpty()) return
        val removed = episodeProgress.keys.removeAll { key -> targets.any { prefix -> key.startsWith("$prefix:") } }
        if (removed) save()
    }

    private fun encodeEpisodeProgress(map: Map<String, Long>): String {
        if (map.isEmpty()) return "{}"
        val obj = JSONObject()
        for ((key, value) in map) obj.put(key, value)
        return obj.toString()
    }

    private fun parseEpisodeProgress(raw: String): Map<String, Long> = runCatching {
        val obj = JSONObject(raw)
        val out = LinkedHashMap<String, Long>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.optLong(key, 0L)
            if (value > 0L) out[key] = value
        }
        out
    }.getOrDefault(emptyMap())

    fun removeHistory(id: String) = removeHistory(listOf(id))

    fun removeHistory(ids: Collection<String>) {
        val targets = ids.filter { it.isNotBlank() }.toSet()
        if (targets.isEmpty()) return
        val removed = history.removeAll { it.series.id in targets }
        val tombstoned = deletedHistoryIds.addAll(targets)
        if (removed || tombstoned) save()
        removeEpisodeProgressForSeries(targets)
    }

    fun clearHistory() {
        if (history.isEmpty()) return
        val ids = history.map { it.series.id }
        deletedHistoryIds.addAll(ids)
        history.clear()
        save()
        removeEpisodeProgressForSeries(ids)
    }

    fun mergeCloud(favoritesIn: List<Series>, reservationsIn: List<CloudReservation>, historyIn: List<com.hongguotv.core.CloudProgress>) {
        val now = System.currentTimeMillis()
        for (s in favoritesIn.reversed()) {
            val idx = favorites.indexOfFirst { it.series.id == s.id }
            if (idx >= 0) favorites[idx] = favorites[idx].copy(series = s) else favorites.add(0, SavedDrama(s, now))
        }
        mergeReservationsInternal(reservationsIn)
        mergeCloudHistoryInternal(historyIn)
        save()
    }

    private fun mergeReservationsInternal(reservationsIn: List<CloudReservation>) {
        val now = System.currentTimeMillis()
        // 同一部剧同时出现在“未上线/已上线”列表时，以已上线记录为准，避免旧未上线记录覆盖新状态。
        val deduped = LinkedHashMap<String, CloudReservation>()
        for (r in reservationsIn) {
            val existing = deduped[r.series.id]
            if (existing == null || (!existing.online && r.online)) deduped[r.series.id] = r
        }
        // 未上线平铺预约条目（reservation:<item_id>）上线后，清理旧占位条目。
        val onlineItemIds = reservationsIn.asSequence()
            .filter { it.online }
            .map { it.itemId.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (onlineItemIds.isNotEmpty()) {
            reservations.removeAll { entry ->
                entry.series.id.startsWith("reservation:") &&
                    entry.series.id.removePrefix("reservation:").trim() in onlineItemIds
            }
        }
        for (r in deduped.values.toList().reversed()) {
            var s = r.series
            // 预约列表接口只带“热度”或不带角标；已通过搜索补全的官方角标（新剧/红果首发等）不要被覆盖。
            if (r.online && (s.officialBadge.isBlank() || isRecommendHeatBadge(s.officialBadge))) {
                val old = reservations.firstOrNull { it.series.id == s.id }?.series?.officialBadge?.trim().orEmpty()
                if (old.isNotBlank() && old != "预告" && !isRecommendHeatBadge(old)) {
                    s = s.copy(officialBadge = old)
                }
            }
            val publishAt = if (r.online) 0L else r.publishAt
            val reservationItemId = if (r.online) r.itemId else ""
            val idx = reservations.indexOfFirst { it.series.id == s.id }
            if (idx >= 0) reservations[idx] = reservations[idx].copy(
                series = s,
                publishAt = publishAt,
                reservationItemId = reservationItemId,
            ) else reservations.add(0, SavedDrama(s, now, publishAt = publishAt, reservationItemId = reservationItemId))
        }
    }

    private fun isRecommendHeatBadge(text: String): Boolean =
        Regex("""^[0-9]+(\.[0-9]+)?[万亿]?热度$""").matches(text.trim())

    fun updateReservationSeries(series: Series) {
        val idx = reservations.indexOfFirst { it.series.id == series.id }
        if (idx >= 0 && reservations[idx].series != series) {
            reservations[idx] = reservations[idx].copy(series = series)
            save()
        }
    }

    /** 只刷新预约列表，不覆盖收藏/历史；用于「预约」标签和自动取消预约前的校验。 */
    fun mergeReservations(reservationsIn: List<CloudReservation>) {
        mergeReservationsInternal(reservationsIn)
        save()
    }

    fun removeReservation(seriesId: String) {
        val removed = reservations.removeAll { it.series.id == seriesId }
        if (removed) save()
    }

    /** 在线预约列表是服务端权威数据：已取消（包括自动取消）的在线预约需要从本机移除。 */
    fun pruneOnlineReservations(onlineIds: Set<String>) {
        val removed = reservations.removeAll {
            it.reservationItemId.isNotBlank() && it.series.id !in onlineIds
        }
        if (removed) save()
    }

    /** 合并云端历史（只在新于本机记录时覆盖）；用于跨端续播前刷新最新进度。 */
    fun mergeCloudHistory(historyIn: List<com.hongguotv.core.CloudProgress>) {
        mergeCloudHistoryInternal(historyIn)
        // 云端历史是账号历史的最终依据：云端已删除且本机较早的记录同步移除（保留最近 60 秒刚写入、可能还在上传的记录）
        val cloudIds = historyIn.map { it.series.id }.toSet()
        val cutoff = System.currentTimeMillis() - 60_000L
        val removedIds = history.filter { it.series.id !in cloudIds && it.addedAt < cutoff && it.series.id !in deletedHistoryIds }
            .map { it.series.id }
        history.removeAll { it.series.id !in cloudIds && it.addedAt < cutoff && it.series.id !in deletedHistoryIds }
        save()
        removeEpisodeProgressForSeries(removedIds)
    }

    private fun mergeCloudHistoryInternal(historyIn: List<com.hongguotv.core.CloudProgress>) {
        if (historyIn.isEmpty()) return
        for (h in historyIn) {
            if (h.series.id in deletedHistoryIds) continue
            val idx = history.indexOfFirst { it.series.id == h.series.id }
            // 云端记录只有比本机更新时才覆盖，避免用旧云端进度盖掉尚未上传的新进度
            if (idx >= 0 && history[idx].addedAt >= h.updatedAt) {
                val cur = history[idx]
                if (cur.series.cover.isBlank() && h.series.cover.isNotBlank()) {
                    history[idx] = cur.copy(series = cur.series.copy(cover = h.series.cover))
                }
                continue
            }
            if (idx >= 0) history.removeAt(idx)
            val cleanSeries = if (h.series.officialBadge.isNotBlank()) h.series.copy(officialBadge = "") else h.series
            history.add(SavedDrama(cleanSeries, h.updatedAt, h.episodeIndex, h.position))
        }
        while (history.size > 1000) history.removeAt(history.lastIndex)
        val sorted = history.sortedByDescending { it.addedAt }
        if (sorted.indices.any { sorted[it] != history[it] }) {
            history.clear()
            history.addAll(sorted)
        }
    }


    // ===== 多端共享已看集合（独立于历史记录存储，集中按红果用户 ID / 未登录空间隔离） =====

    fun currentWatchedOwner(): String {
        val id = AccountManager.profile?.id?.trim().orEmpty()
        return if (id.isNotBlank()) "user:$id" else "anon"
    }

    fun watchedFor(seriesId: String): Set<Int> {
        val data = watchedData
        return data[currentWatchedOwner()]?.get(seriesId) ?: emptySet()
    }

    fun isEpisodeWatched(seriesId: String, episodeNumber: Int): Boolean =
        episodeNumber > 0 && episodeNumber in watchedFor(seriesId)

    fun markWatched(seriesId: String, episodeNumber: Int): Boolean {
        if (seriesId.isBlank() || episodeNumber <= 0) return false
        val owner = currentWatchedOwner()
        val ownerMap = watchedData[owner].orEmpty()
        val current = ownerMap[seriesId].orEmpty()
        if (episodeNumber in current) return false
        val updatedOwner = ownerMap.toMutableMap()
        updatedOwner[seriesId] = current + episodeNumber
        watchedData = watchedData + (owner to updatedOwner)
        save()
        return true
    }

    fun snapshotWatchedForUser(userId: String): Map<String, List<Int>> {
        val key = "user:${userId.trim()}"
        if (key == "user:") return emptyMap()
        return watchedData[key].orEmpty().mapValues { it.value.sorted() }
    }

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
        save()
        return true
    }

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
        save()
        return true
    }

    /** 旧历史记录没有集合：一次性只把当前续播集视为已看。 */
    fun ensureWatchedMigration() {
        val p = prefs ?: return
        if (p.getBoolean("watched_migrated_v1", false)) return
        val owner = currentWatchedOwner()
        val ownerMap = watchedData[owner].orEmpty().toMutableMap()
        var changed = false
        for (entry in history.toList()) {
            val sid = entry.series.id
            val ep = entry.episodeIndex + 1
            if (sid.isBlank() || ep <= 0) continue
            val current = ownerMap[sid].orEmpty()
            if (ep !in current) {
                ownerMap[sid] = current + ep
                changed = true
            }
        }
        if (changed) {
            watchedData = watchedData + (owner to ownerMap)
            save()
        }
        p.edit().putBoolean("watched_migrated_v1", true).apply()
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

    private fun encodeWatched(data: Map<String, Map<String, Set<Int>>>): String {
        val root = JSONObject()
        for ((owner, seriesMap) in data) {
            val obj = JSONObject()
            for ((sid, set) in seriesMap) {
                if (set.isEmpty()) continue
                val arr = JSONArray()
                set.sorted().forEach { arr.put(it) }
                obj.put(sid, arr)
            }
            if (obj.length() > 0) root.put(owner, obj)
        }
        return root.toString()
    }

    fun addSearchHistory(keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        searchHistory.remove(kw)
        searchHistory.add(0, kw)
        while (searchHistory.size > 10) searchHistory.removeAt(searchHistory.lastIndex)
        val arr = JSONArray()
        searchHistory.forEach { arr.put(it) }
        prefs?.edit()?.putString("search_history", arr.toString())?.apply()
    }

    fun removeSearchHistory(keyword: String) {
        searchHistory.remove(keyword)
        val arr = JSONArray()
        searchHistory.forEach { arr.put(it) }
        prefs?.edit()?.putString("search_history", arr.toString())?.apply()
    }

    fun clearSearchHistory() {
        searchHistory.clear()
        prefs?.edit()?.putString("search_history", "[]")?.apply()
    }
}
