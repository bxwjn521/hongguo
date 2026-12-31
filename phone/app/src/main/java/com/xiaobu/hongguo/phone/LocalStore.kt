package com.xiaobu.hongguo.phone

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import com.hongguotv.core.Series
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

data class SavedDrama(
    val series: Series,
    val addedAt: Long,
    val episodeIndex: Int = 0,
    val positionMs: Long = 0L,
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
            val deletedHist: Set<String>
            synchronized(saveLock) {
                fav = pendingFavorites
                res = pendingReservations
                hist = pendingHistory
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

    fun removeHistory(id: String) = removeHistory(listOf(id))

    fun removeHistory(ids: Collection<String>) {
        val targets = ids.filter { it.isNotBlank() }.toSet()
        if (targets.isEmpty()) return
        val removed = history.removeAll { it.series.id in targets }
        val tombstoned = deletedHistoryIds.addAll(targets)
        if (removed || tombstoned) save()
    }

    fun clearHistory() {
        if (history.isEmpty()) return
        deletedHistoryIds.addAll(history.map { it.series.id })
        history.clear()
        save()
    }

    fun mergeCloud(favoritesIn: List<Series>, reservationsIn: List<Series>, historyIn: List<com.hongguotv.core.CloudProgress>) {
        val now = System.currentTimeMillis()
        for (s in favoritesIn.reversed()) {
            val idx = favorites.indexOfFirst { it.series.id == s.id }
            if (idx >= 0) favorites[idx] = favorites[idx].copy(series = s) else favorites.add(0, SavedDrama(s, now))
        }
        for (s in reservationsIn.reversed()) {
            val idx = reservations.indexOfFirst { it.series.id == s.id }
            if (idx >= 0) reservations[idx] = reservations[idx].copy(series = s) else reservations.add(0, SavedDrama(s, now))
        }
        mergeCloudHistoryInternal(historyIn)
        save()
    }

    /** 合并云端历史（只在新于本机记录时覆盖）；用于跨端续播前刷新最新进度。 */
    fun mergeCloudHistory(historyIn: List<com.hongguotv.core.CloudProgress>) {
        mergeCloudHistoryInternal(historyIn)
        save()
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
