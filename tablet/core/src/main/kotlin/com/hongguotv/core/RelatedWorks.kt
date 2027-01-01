// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.io.IOException
import org.json.JSONObject

/**
 * [season] is display text: Hongguo's own `tag_info.text`, or 「第N季」 synthesised from `season_index`
 * when the tag is missing. [rawTag] keeps the tag exactly as Hongguo sent it (empty when missing).
 * [isSameSeries] / [seasonIndex] are derived only from the related-work API fields:
 * a 「第N季」 tag (or a blank tag with positive `season_index`) marks another season of the same work;
 * 「同IP」 rows are other works sharing the IP and never count as a season.
 */
data class RelatedWork(
    val series: Series,
    val season: String,
    val upcoming: Boolean,
    val seasonIndex: Int = 0,
    val rawTag: String = "",
    val reservedCountText: String = "",
    val isSameSeries: Boolean = false,
    val groupKey: String = "",
) {
    val label
        get() =
            listOf(season, if (upcoming) "待上线 · 预约" else "已上线")
                .filter { it.isNotBlank() }
                .joinToString(" · ")
}

/** Current work's own season mark, resolved from Hongguo's related-work rows (not from its title). */
data class RelatedSeasonMark(val seasonIndex: Int = 0, val seasonLabel: String = "")

/** Related works of one series with the current work's season mark taken from the API fields. */
data class RelatedResult(
    val currentSeasonIndex: Int = 0,
    val currentSeasonLabel: String = "",
    val rows: List<RelatedWork> = emptyList(),
)

/**
 * Reading plan's related-work cell. Season and same-series detection uses only the API fields
 * (`tag_info.text` and `season_index`); only short-drama types are actionable.
 */
object RelatedWorks {
    private val seasonTag = Regex("^第\\s*([0-9零〇一二两三四五六七八九十百]+)\\s*季$")

    private fun seasonNumber(value: String): Int? {
        value.toIntOrNull()?.let { return it.takeIf { n -> n > 0 } }
        val digits = "零一二三四五六七八九"
        var total = 0
        var digit = 0
        for (c in value) when (c) {
            '十', '百' -> { total += maxOf(1, digit) * if (c == '十') 10 else 100; digit = 0 }
            '两' -> digit = 2
            '〇' -> digit = 0
            else -> { digit = digits.indexOf(c); if (digit < 0) return null }
        }
        return (total + digit).takeIf { it > 0 }
    }

    /**
     * Reads the official season mark from one related-work row. Returns null for 「同IP」,
     * missing tags or conflicting fields so callers never guess a season from the title.
     */
    fun parseSeasonMark(rawTag: String, rawSeasonIndex: Int): RelatedSeasonMark? {
        val tag = rawTag.trim()
        val rawIndex = rawSeasonIndex.takeIf { it > 0 } ?: 0
        if (tag.contains("同IP", ignoreCase = true)) return null
        val tagged = seasonTag.find(tag)?.let { seasonNumber(it.groupValues[1]) }
        if (tagged != null) {
            if (rawIndex > 0 && rawIndex != tagged) return null
            return RelatedSeasonMark(tagged, tag)
        }
        if (tag.isEmpty() && rawIndex > 0) {
            return RelatedSeasonMark(rawIndex, "第${rawIndex}季")
        }
        return null
    }

    /** Same-series works first, ordered by API season index; other works («同IP») keep API order. */
    fun ordered(current: Series, rows: List<RelatedWork>, currentSeasonIndex: Int = 0): List<RelatedWork> =
        rows.filter { it.series.id != current.id }.sortedWith(
            compareBy<RelatedWork> { if (it.isSameSeries) 0 else 1 }
                .thenBy { if (it.isSameSeries) it.seasonIndex.takeIf { n -> n > 0 } ?: Int.MAX_VALUE else Int.MAX_VALUE }
                .thenBy { if (it.upcoming) 1 else 0 }
        )

    /** Next playable season marked by the API (`isSameSeries` + seasonIndex == current + 1). */
    fun nextSeason(current: Series, rows: List<RelatedWork>, currentSeasonIndex: Int = 0): RelatedWork? {
        if (currentSeasonIndex <= 0) return null
        val target = currentSeasonIndex + 1
        return rows.firstOrNull { row ->
            row.isSameSeries && !row.upcoming && row.series.id != current.id && row.seasonIndex == target
        }
    }

    /** Compatibility alias: season matching no longer guesses from titles. */
    fun strictNextSeason(current: Series, rows: List<RelatedWork>, currentSeasonIndex: Int = 0): RelatedWork? =
        nextSeason(current, rows, currentSeasonIndex)

    /** Compatibility wrapper used by suspend callers; season is still read only from API fields. */
    suspend fun nextSeasonSuspend(
        current: Series,
        rows: List<RelatedWork>,
        relatedOf: suspend (String) -> List<RelatedWork>,
        currentSeasonIndex: Int = 0,
    ): RelatedWork? = nextSeason(current, rows, currentSeasonIndex)

    /** Next work in the same-series/related order (never guesses a season). */
    fun nextSeries(current: Series, rows: List<RelatedWork>, currentSeasonIndex: Int = 0): RelatedWork? =
        ordered(current, rows, currentSeasonIndex).firstOrNull { row ->
            !row.upcoming && row.series.id != current.id
        }

    /**
     * Upcoming next season marked by the API (`isSameSeries` + upcoming + seasonIndex > current).
     * If that season already has a playable entry, returns null so the online next-season logic runs.
     */
    fun nextUpcomingSeason(current: Series, rows: List<RelatedWork>, currentSeasonIndex: Int = 0): RelatedWork? {
        if (currentSeasonIndex <= 0) return null
        val candidates = rows.filter { row ->
            row.series.id != current.id && row.upcoming && row.isSameSeries && row.seasonIndex > currentSeasonIndex
        }
        val next = candidates.minByOrNull { it.seasonIndex } ?: return null
        val hasOnline = rows.any { row ->
            !row.upcoming && row.series.id != current.id && row.isSameSeries && row.seasonIndex == next.seasonIndex
        }
        return if (hasOnline) null else next
    }

    /** 解析未上线剧详情里的 schedule_publish_time（渠道 -> 秒/毫秒时间戳的 JSON）。返回毫秒时间戳，0 表示未知。 */
    fun parseSchedulePublishTime(raw: String?): Long {
        val text = raw?.trim().orEmpty()
        if (text.isBlank() || text == "null" || text == "{}") return 0L
        val values = mutableListOf<Long>()
        val obj = runCatching { JSONObject(text) }.getOrNull()
        if (obj != null) {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val value = obj.opt(keys.next())
                val number = when (value) {
                    is Number -> value.toLong()
                    is String -> value.trim().toLongOrNull() ?: value.trim().toDoubleOrNull()?.toLong()
                    else -> null
                }
                if (number != null && number > 0L) values.add(number)
            }
        } else {
            val number = text.toLongOrNull() ?: text.toDoubleOrNull()?.toLong()
            if (number != null && number > 0L) values.add(number)
        }
        val stamp = values.maxOrNull() ?: return 0L
        return if (stamp in 1..9_999_999_999L) stamp * 1000L else stamp
    }

    private fun reservedCountFrom(row: JSONObject): String {
        val list = row.optJSONArray("sub_title_list") ?: return ""
        for (i in 0 until list.length()) {
            val content = list.optJSONObject(i)?.str("content")?.trim().orEmpty()
            if (content.contains("人已预约") || content.contains("已预约")) return content
        }
        return ""
    }

    fun parse(raw: String, currentId: String): List<RelatedWork> {
        val root = JSONObject(raw)
        if (root.optInt("code", -1) != 0) throw IOException("相关作品接口暂不可用")
        val cells = root.optJSONArray("data") ?: throw IOException("相关作品数据格式已变化")
        return cells
            .objects()
            .filter { it.optInt("show_type") == 547 || it.str("cell_name") == "相关作品" }
            .flatMap { cell -> cell.optJSONArray("video_data")?.objects().orEmpty() }
            .mapNotNull { row ->
                val id = row.str("series_id")
                val title = row.str("title")
                val type = row.optInt("content_type")
                if (
                    id == currentId ||
                        !id.matches(Regex("[0-9]{1,30}")) ||
                        title.isBlank() ||
                        type !in listOf(1004, 1007)
                )
                    return@mapNotNull null
                val upcoming = type == 1007
                if (!upcoming && (row.optBoolean("disable_play") || row.optInt("episode_cnt") <= 0))
                    return@mapNotNull null
                val rawTag = row.optJSONObject("tag_info")?.str("text").orEmpty().trim()
                val rawIndex = row.optInt("season_index").coerceAtLeast(0)
                val mark = parseSeasonMark(rawTag, rawIndex)
                val season = mark?.seasonLabel
                    ?: rawTag.ifBlank { if (rawIndex > 0) "第${rawIndex}季" else "" }
                RelatedWork(
                    Series(
                        id,
                        title,
                        cleanUrl(row.str("cover")),
                        row.str("video_desc"),
                        if (upcoming) "待上线" else "全 ${row.optInt("episode_cnt")} 集",
                    ),
                    season,
                    upcoming,
                    mark?.seasonIndex ?: rawIndex,
                    rawTag,
                    if (upcoming) reservedCountFrom(row) else "",
                    mark != null,
                )
            }
            .distinctBy { it.series.id }
            .sortedWith(compareBy<RelatedWork> {
                if (it.isSameSeries) it.seasonIndex.takeIf { n -> n > 0 } ?: Int.MAX_VALUE else Int.MAX_VALUE
            })
    }
}
