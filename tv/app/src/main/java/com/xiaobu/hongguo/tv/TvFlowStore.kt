package com.xiaobu.hongguo.tv

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class SavedFlowState(
    val history: List<Drama>,
    val historyIndex: Int,
    val pending: List<Drama>,
    val seenIds: List<String>,
    val nextPage: Int,
    val hasMore: Boolean,
    val allowSwiped: Boolean,
    val currentSeriesId: String,
    val currentEpisodeIndex: Int,
    val currentPositionMs: Long,
)

/** TV 首页无限流（真人/AI/推荐）的本地持久化：队列、当前剧、游标页码与当前集进度。 */
class TvFlowStore(context: Context) {
    companion object {
        const val PROGRESS_TTL_MS = 10 * 60 * 1000L
    }

    private val prefs = context.applicationContext.getSharedPreferences("hongguo_tv_flow_state_v1", Context.MODE_PRIVATE)

    private fun flowKey(category: String, scope: String) = "flow_${category}_${scope}"
    private fun progressKey(category: String, scope: String) = "progress_${category}_${scope}"

    fun clear(category: String, scope: String) {
        prefs.edit().remove(flowKey(category, scope)).remove(progressKey(category, scope)).apply()
    }

    private fun progressTimestamp(category: String, scope: String): Long = runCatching {
        val raw = prefs.getString(progressKey(category, scope), null) ?: return 0L
        JSONObject(raw).optLong("updatedAt", 0L)
    }.getOrDefault(0L)

    fun loadFlow(category: String, scope: String): SavedFlowState? = runCatching {
        val raw = prefs.getString(flowKey(category, scope), null) ?: return null
        val o = JSONObject(raw)
        val flowUpdatedAt = o.optLong("updatedAt", 0L)
        val latest = maxOf(flowUpdatedAt, progressTimestamp(category, scope))
        // 首页无限流（真人/AI/推荐）播放进度记录只保留 10 分钟，超时删除
        if (latest <= 0L || System.currentTimeMillis() - latest > PROGRESS_TTL_MS) {
            clear(category, scope)
            return null
        }
        val history = parseDramas(o.optJSONArray("history"))
        if (history.isEmpty()) return null
        val idx = o.optInt("historyIndex", 0).coerceIn(0, history.lastIndex)
        val pending = parseDramas(o.optJSONArray("pending"))
        val seen = mutableListOf<String>()
        o.optJSONArray("seenIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank()) seen.add(id)
            }
        }
        val currentSeriesId = o.optString("currentSeriesId").ifBlank { history.getOrNull(idx)?.seriesId.orEmpty() }
        val progress = loadProgress(category, scope, currentSeriesId)
        val episode = progress?.first ?: o.optInt("currentEpisodeIndex", 1).coerceAtLeast(1)
        val position = progress?.second ?: o.optLong("currentPositionMs", 0L).coerceAtLeast(0L)
        SavedFlowState(
            history = history,
            historyIndex = idx,
            pending = pending,
            seenIds = seen,
            nextPage = o.optInt("nextPage", 1).coerceAtLeast(1),
            hasMore = o.optBoolean("hasMore", true),
            allowSwiped = o.optBoolean("allowSwiped", false),
            currentSeriesId = currentSeriesId,
            currentEpisodeIndex = episode,
            currentPositionMs = position,
        )
    }.getOrNull()

    fun saveFlow(category: String, scope: String, state: SavedFlowState) {
        runCatching {
            val maxHistory = 120
            val start = if (state.history.size > maxHistory) {
                (state.historyIndex - 30).coerceIn(0, state.history.size - maxHistory)
            } else 0
            val savedHistory = state.history.subList(start, minOf(state.history.size, start + maxHistory)).toList()
            val savedIndex = (state.historyIndex - start).coerceIn(0, (savedHistory.size - 1).coerceAtLeast(0))
            val savedPending = state.pending.take(120)
            val obj = JSONObject()
                .put("history", dramasToJson(savedHistory))
                .put("historyIndex", savedIndex)
                .put("pending", dramasToJson(savedPending))
                .put("seenIds", JSONArray(state.seenIds.takeLast(1000)))
                .put("nextPage", state.nextPage.coerceAtLeast(1))
                .put("hasMore", state.hasMore)
                .put("allowSwiped", state.allowSwiped)
                .put("currentSeriesId", state.currentSeriesId)
                .put("currentEpisodeIndex", state.currentEpisodeIndex.coerceAtLeast(1))
                .put("currentPositionMs", state.currentPositionMs.coerceAtLeast(0L))
                .put("updatedAt", System.currentTimeMillis())
            prefs.edit().putString(flowKey(category, scope), obj.toString()).apply()
        }
    }

    fun loadProgress(category: String, scope: String, seriesId: String): Pair<Int, Long>? = runCatching {
        val raw = prefs.getString(progressKey(category, scope), null) ?: return null
        val o = JSONObject(raw)
        val updatedAt = o.optLong("updatedAt", 0L)
        if (updatedAt <= 0L || System.currentTimeMillis() - updatedAt > PROGRESS_TTL_MS) {
            prefs.edit().remove(progressKey(category, scope)).apply()
            return null
        }
        if (o.optString("seriesId") != seriesId) return null
        val episode = o.optInt("episodeIndex", 1).coerceAtLeast(1)
        val position = o.optLong("positionMs", 0L).coerceAtLeast(0L)
        episode to position
    }.getOrNull()

    fun saveProgress(category: String, scope: String, seriesId: String, episodeIndex: Int, positionMs: Long) {
        if (seriesId.isBlank()) return
        runCatching {
            val obj = JSONObject()
                .put("seriesId", seriesId)
                .put("episodeIndex", episodeIndex.coerceAtLeast(1))
                .put("positionMs", positionMs.coerceAtLeast(0L))
                .put("updatedAt", System.currentTimeMillis())
            prefs.edit().putString(progressKey(category, scope), obj.toString()).apply()
        }
    }

    private fun dramasToJson(list: List<Drama>): JSONArray {
        val arr = JSONArray()
        for (d in list) {
            arr.put(
                JSONObject()
                    .put("seriesId", d.seriesId)
                    .put("title", d.title)
                    .put("cover", d.cover)
                    .put("episodeCount", d.episodeCount)
                    .put("description", d.description)
                    .put("tags", JSONArray(d.tags))
                    .put("badge", d.badge ?: JSONObject.NULL)
                    .put("badgeColor", d.badgeColor ?: JSONObject.NULL)
                    .put("watchedIndex", d.watchedIndex)
                    .put("updatedAt", d.updatedAt)
                    .put("publishAt", d.publishAt)
                    .put("reservationItemId", d.reservationItemId)
            )
        }
        return arr
    }

    private fun parseDramas(arr: JSONArray?): List<Drama> {
        if (arr == null) return emptyList()
        val out = ArrayList<Drama>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("seriesId").trim()
            if (id.isBlank()) continue
            val tags = mutableListOf<String>()
            o.optJSONArray("tags")?.let { t -> for (k in 0 until t.length()) t.optString(k)?.takeIf { it.isNotBlank() }?.let(tags::add) }
            out.add(
                Drama(
                    seriesId = id,
                    title = o.optString("title"),
                    cover = o.optString("cover"),
                    episodeCount = o.optInt("episodeCount", 0),
                    description = o.optString("description"),
                    tags = tags,
                    badge = if (o.isNull("badge")) null else o.optString("badge"),
                    badgeColor = if (o.isNull("badgeColor")) null else o.optString("badgeColor"),
                    watchedIndex = o.optInt("watchedIndex", 0),
                    updatedAt = o.optLong("updatedAt", 0L),
                    publishAt = o.optLong("publishAt", 0L),
                    reservationItemId = o.optString("reservationItemId"),
                )
            )
        }
        return out
    }
}
