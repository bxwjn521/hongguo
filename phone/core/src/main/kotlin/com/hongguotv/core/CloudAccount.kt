// SPDX-License-Identifier: GPL-3.0-only
// Account endpoint shapes referenced from charlie901208/HGTV feat/phone-login, 2026-10-21.
package com.hongguotv.core

// 账户云端数据访问：封装账户相关请求与返回数据。

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.MultipartBody
import org.json.JSONArray
import org.json.JSONObject

data class AccountCredentials(
    val cookie: String,
    val deviceId: String = "",
    val installId: String = "",
    val device: Map<String, String> = emptyMap(),
) {
    fun toJson() =
        JSONObject()
            .put("cookie", cookie)
            .put("deviceId", deviceId)
            .put("installId", installId)
            .put("device", JSONObject(device))
            .toString()

    override fun toString() = "AccountCredentials([redacted])"

    companion object {
        fun fromJson(value: String): AccountCredentials {
            val json = JSONObject(value)
            val device = json.optJSONObject("device") ?: JSONObject()
            return AccountCredentials(
                json.getString("cookie"),
                json.str("deviceId"),
                json.str("installId"),
                device.keys().asSequence().associateWith { device.getString(it) },
            )
        }
    }
}

internal object AccountCredentialsParser {
    fun parseHeader(value: String) = AccountCredentials(value)
}

data class CloudProfile(val id: String, val nickname: String, val avatar: String = "")

/**
 * 会话有效，但这个手机号还没有红果阅读业务账号（`biz_user_id` 为空）。
 *
 * 2026-11-03 实机：三个手机号里两个老账号可登录，一个新的号短信登录成功、会话也拿到了，
 * 但 `/reading/user/info/v1/` 返回的 `biz_user_id` 为空——该号从未在红果 App 侧建立账号资料。
 * 与客户端登录链路无关，提示应先到官方 App 登录一次。
 */
class AccountNotProvisionedException :
    IOException("该手机号还没有红果账号资料，请先用官方红果 App 登录一次再回来试（或改用扫码）")

data class CloudProgress(
    val series: Series,
    val episodeId: String,
    val episodeIndex: Int,
    val position: Long,
    val duration: Long,
    val updatedAt: Long,
    val episodeCount: Int = 0,
)

internal class EmptyAccountResponseException(val detail: String) :
    IOException("账号接口返回空响应，请稍后重试")

internal fun cloudResponse(response: okhttp3.Response): String {
    if (!response.isSuccessful) throw IOException("账号请求失败（HTTP ${response.code}）")
    val body = response.body ?: throw IOException("账号接口响应为空")
    val limit = 2 * 1024 * 1024L
    if (body.contentLength() > limit) throw IOException("账号接口响应过大")
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    val input = body.byteStream()
    while (out.size() <= limit) {
        val n = input.read(buffer)
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    val bytes = out.toByteArray()
    if (bytes.size > limit) throw IOException("账号接口响应过大")
    val text = String(bytes, Charsets.UTF_8)
    if (text.isBlank()) {
        val protocol = if (response.protocol == okhttp3.Protocol.HTTP_2) "h2" else "h1"
        throw EmptyAccountResponseException("HTTP ${response.code}/${bytes.size}B/$protocol")
    }
    return text
}

data class CloudFavorite(val series: Series, val collectedAt: Long)

data class CloudReservation(
    val series: Series,
    val online: Boolean,
    val publishAt: Long,
    val publishText: String = "",
    val itemId: String = "",
)

/** 与官方一致的预约上线日期格式：同年显示「MM月dd日」，跨年显示「yyyy年MM月dd日」。 */
fun formatExpectedOnlineDate(publishAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
    if (publishAtMillis <= 0L) return ""
    val nowYear = Calendar.getInstance().apply { timeInMillis = nowMillis }.get(Calendar.YEAR)
    val targetYear = Calendar.getInstance().apply { timeInMillis = publishAtMillis }.get(Calendar.YEAR)
    val pattern = if (nowYear == targetYear) "MM月dd日" else "yyyy年MM月dd日"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(publishAtMillis))
}

class CloudAccountClient(private val http: OkHttpClient) {
    fun registerDevice(): DeviceRegister.Registered? {
        return http.newCall(DeviceRegister.request(VendorConstants.device)).execute().use {
            DeviceRegister.parse(cloudResponse(it), it.headers("Set-Cookie"))
        }
    }

    private fun json(
        credentials: AccountCredentials,
        path: String,
        params: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        gzip: Boolean = false,
        host: String = "api5-normal-sinfonlinea.fqnovel.com",
        allowEmptyResponse: Boolean = false,
    ): JSONObject {
        val device =
            VendorConstants.device.toMutableMap().apply {
                putAll(credentials.device)
                put("device_id", credentials.deviceId)
                put("iid", credentials.installId)
                for (key in
                    listOf(
                        "version_code",
                        "manifest_version_code",
                        "update_version_code",
                        "pv_player",
                    )) put(key, if (body != null) "73932" else "72232")
                put("version_name", if (body != null) "7.3.9.32" else "7.2.2.32")
            }
        val wireBody =
            if (gzip && body != null)
                java.io
                    .ByteArrayOutputStream()
                    .apply { java.util.zip.GZIPOutputStream(this).use { it.write(body) } }
                    .toByteArray()
            else body
        val signed =
            Signer(device = device)
                .sign("https://$host$path", device + params, wireBody)
        val request = Request.Builder().url(signed.url).header("Cookie", credentials.cookie)
        signed.headers.forEach { (k, v) -> request.header(k, v) }
        if (wireBody != null)
            request.post(wireBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (gzip) request.header("Content-Encoding", "gzip")
        val transport =
            if (path == "/reading/bookapi/bookshelf/video/update/v1/")
                http.newBuilder().retryOnConnectionFailure(false).build()
            else http
        return transport.newCall(request.build()).execute().use { response ->
            val text = try {
                cloudResponse(response)
            } catch (error: EmptyAccountResponseException) {
                if (allowEmptyResponse) return@use JSONObject().put("code", 0)
                // 只暴露固定阶段与传输结果，不携带请求地址、账号、Cookie 或设备身份。
                val stage = when (path) {
                    "/reading/user/info/v1/" -> "账号资料"
                    "/reading/bookapi/read_progress/list/v1/" -> "云端历史列表"
                    "/reading/bookapi/multi-detail/v1/" -> "云端剧集资料"
                    else -> "账号"
                }
                throw IOException("${stage}接口返回空响应（${error.detail}），可刷新重试；持续失败可尝试重新登录")
            }
            val json = JSONObject(text)
            val code = json.optInt("code", -1)
            if (code != 0) throw IOException("账号接口不可用（错误码 $code），请重新登录或稍后重试")
            json
        }
    }

    fun profile(credentials: AccountCredentials): CloudProfile {
        val data =
            json(credentials, "/reading/user/info/v1/").optJSONObject("data")
                ?: throw IOException("账号资料为空")
        val id = data.str("biz_user_id")
        if (id.isBlank()) throw AccountNotProvisionedException()
        val avatar = cleanUrl(
            data.str("user_avatar")
                .ifBlank { data.str("expand_user_avatar") }
                .ifBlank { data.str("avatar_url") }
                .ifBlank { data.str("avatar") }
        )
        return CloudProfile(id, data.str("user_name").ifBlank { "红果用户" }, avatar)
    }

    fun history(credentials: AccountCredentials): List<CloudProgress> {
        var recordsReadable = false
        var progressReadable = false
        val fromRecords = runCatching {
            val raw =
                json(
                    credentials,
                    "/reading/bookapi/read_history/list/v1/",
                    mapOf(
                        "book_type" to "2",
                        "limit" to "0",
                        "offset" to "0",
                        "last_min_read_timestamp_ms" to "0",
                        "full_field" to "true",
                        "is_first_load" to "true",
                        "query_soft_deleted" to "false",
                    ),
                )
            val data = raw.optJSONObject("data")
            val rows = data?.optJSONArray("data_list")
                ?: data?.optJSONArray("video_data")
                ?: raw.optJSONArray("data_list")
                ?: raw.optJSONArray("video_data")
                ?: return@runCatching emptyList()
            recordsReadable = true
            parseHistoryRecords(rows)
        }.getOrDefault(emptyList())
        val fromProgress = runCatching {
            val data =
                json(
                    credentials,
                    "/reading/bookapi/read_progress/list/v1/",
                    mapOf("book_types" to "2", "limit" to "50"),
                )
            progressReadable = true
            val rows =
                data.optJSONArray("video_data")
                    ?: data.optJSONObject("data")?.optJSONArray("video_data")
                    ?: return@runCatching emptyList()
            parseProgress(rows)
        }.getOrDefault(emptyList())
        if (!recordsReadable && !progressReadable) {
            throw IOException("云端历史暂时无法读取，请稍后重试")
        }
        // 官方删除观看记录只会从 read_history 软删除，read_progress 可能残留旧进度；
        // read_history 可读时以它为准，仅在对应记录仍存在时用 read_progress 覆盖进度，避免已删记录复活。
        val recordIds = fromRecords.map { it.series.id }.toSet()
        val effectiveProgress = if (recordsReadable) fromProgress.filter { it.series.id in recordIds } else fromProgress
        val progress = (fromRecords + effectiveProgress)
            .groupBy { it.series.id }
            .mapNotNull { (_, list) -> list.maxByOrNull { it.updatedAt } }
            .sortedByDescending { it.updatedAt }
        if (progress.isEmpty()) return emptyList()
        val detailRows = mutableListOf<JSONObject>()
        // read_history 已带剧名/封面/集数，只有进度接口兜底条目缺少标题或封面时才补查多本详情，
        // 避免每次启动对数百条历史发起几十批多本详情请求拖慢首页首开。
        val needDetail = progress
            .filter { it.series.title.isBlank() || it.series.cover.isBlank() }
            .map { it.series.id }
            .distinct()
        for (batch in needDetail.chunked(20)) {
            val rows = runCatching {
                json(
                    credentials,
                    "/reading/bookapi/multi-detail/v1/",
                    mapOf("book_id" to batch.joinToString(","), "book_type" to "2"),
                ).optJSONArray("data")
            }.getOrNull() ?: continue
            rows.objects().forEach { detailRows.add(it) }
        }
        val series =
            detailRows.associate { row ->
                val id = row.str("book_id").ifEmpty { row.str("series_id") }
                id to
                    Series(
                        id,
                        row.str("book_name").ifEmpty { row.str("series_title") },
                        cleanUrl(row.str("thumb_url").ifEmpty { row.str("series_cover") }),
                        row.str("abstract").ifEmpty { row.str("series_intro") },
                        episodeBadge(row),
                        "",
                        OfficialBadge.extract(row),
                    )
            }
        return progress.map {
            val known = it.series
            val detail = series[known.id]
            val merged =
                if (detail == null) {
                    var out = if (known.title.isBlank()) known.copy(title = "剧集 ${known.id}") else known
                    if (out.badge.isBlank() && it.episodeCount > 0) {
                        out = out.copy(badge = "全 ${it.episodeCount} 集")
                    }
                    out
                } else {
                    detail.copy(
                        title = detail.title.ifBlank { known.title }.ifBlank { "剧集 ${known.id}" },
                        cover = detail.cover.ifBlank { known.cover },
                    )
                }
            it.copy(series = merged)
        }
    }

    private fun parseHistoryRecords(rows: JSONArray): List<CloudProgress> =
        rows.objects().mapNotNull { row ->
            if (row.optBoolean("is_delete", false) || row.optBoolean("is_deleted", false) ||
                row.optInt("is_delete", 0) == 1 || row.optInt("delete_status", 0) == 1
            ) return@mapNotNull null
            val id = row.str("book_id_str").ifEmpty { row.str("book_id") }.ifEmpty { row.str("series_id") }
            val episode = row.str("vid").ifEmpty { row.str("item_id") }
            if (!id.matches(Regex("[0-9]{1,30}")) || !episode.matches(Regex("[0-9]{1,30}"))) return@mapNotNull null
            val title = row.str("series_title").ifEmpty { row.str("book_name") }
            val cover = cleanUrl(row.str("series_cover_url").ifEmpty { row.str("thumb_url") }.ifEmpty { row.str("cover") })
            val stamp = row.optLong("read_timestamp_ms").takeIf { it > 0 }
                ?: row.optLong("last_watch_time").let { if (it in 1..9999999999L) it * 1000 else it }
            val index = row.optInt("vid_index", 0)
            val position = row.optLong("current_play_position").takeIf { it > 0 }
                ?: row.optLong("current_play_time").coerceAtLeast(0)
            val duration = row.optLong("duration").takeIf { it > 0 }
                ?: row.optLong("current_total_time").coerceAtLeast(0)
            val episodeCount = row.optInt("episode_cnt").let { if (it > 0) it else row.optInt("episode_count").coerceAtLeast(0) }
            CloudProgress(
                Series(id, title, cover, badge = if (episodeCount > 0) "全 $episodeCount 集" else ""),
                episode,
                (if (index > 0) index - 1 else 0).coerceAtLeast(0),
                position,
                duration,
                stamp.coerceAtLeast(0),
                episodeCount,
            )
        }

    /** Read-only video shelf. Protocol reference: charlie901208/HGTV AccountParser.favorites. */
    fun favorites(credentials: AccountCredentials): List<CloudFavorite> =
        parseFavorites(json(credentials, "/reading/bookapi/bookshelf/video/info/v1/"))

    /**
     * Video shelf only (novel bookshelf/add can acknowledge without changing video favorites).
     * Protocol reference: HGTV videoShelf public request model. No automatic retry: callers must
     * read the shelf back before reporting success.
     */
    fun setFavorite(credentials: AccountCredentials, seriesId: String, add: Boolean) {
        require(seriesId.matches(Regex("[0-9]{1,30}"))) { "剧集编号无效" }
        val entry =
            JSONObject()
                .put("book_id", seriesId)
                .put("book_type", 2)
                .put("modify_time", System.currentTimeMillis())
                .put("video_shelf_operate_type", if (add) 0 else 1)
        if (!add) entry.put("group_name", "")
        val body =
            JSONObject()
                .put("is_cancelled", false)
                .put("update_bookshelf_video_list", JSONArray().put(entry))
        if (add)
            body.put(
                "shark_extra",
                JSONObject()
                    .put("enter_from", "MainFragmentActivity")
                    .put("previous_page", "")
                    .put("page_list", "MainFragmentActivity")
                    .put("is_active_behavior", "true")
                    .put("inactive_type", "0"),
            )
        json(
            credentials,
            "/reading/bookapi/bookshelf/video/update/v1/",
            body = body.toString().toByteArray(),
        )
    }

    /** 读取当前账号点过赞的短剧编号（分页拉取，最多 20 页）。 */
    fun likes(credentials: AccountCredentials): Set<String> {
        val ids = linkedSetOf<String>()
        var offset = 0
        var pages = 0
        while (pages < 20) {
            val raw =
                json(
                    credentials,
                    "/reading/ugc/action/mget/v",
                    mapOf(
                        "object_type_list" to "6,15,10",
                        "action_type" to "3",
                        "offset" to offset.toString(),
                        "count" to "100",
                    ),
                    host = "api5-normal-lq.fqnovel.com",
                )
            val data = raw.optJSONObject("data") ?: break
            val rows = data.optJSONArray("mixed_data_list") ?: JSONArray()
            for (i in 0 until rows.length()) {
                val video = rows.optJSONObject(i)?.optJSONObject("video_data") ?: continue
                val detail = video.optJSONObject("video_detail") ?: JSONObject()
                val sid =
                    detail.str("series_id_str").ifBlank { video.str("series_id") }
                        .ifBlank { detail.str("series_id") }
                if (sid.matches(Regex("[0-9]{1,30}"))) ids.add(sid)
            }
            if (!data.optBoolean("has_more", false)) break
            val next = data.optLong("next_offset", -1L)
            if (next <= offset) break
            offset = next.toInt()
            pages++
        }
        return ids
    }

    /** 剧集点赞/取消点赞。 */
    fun setSeriesLike(credentials: AccountCredentials, seriesId: String, liked: Boolean) {
        require(seriesId.matches(Regex("[0-9]{1,30}"))) { "短剧编号无效" }
        val body =
            JSONObject()
                .put("action_type", if (liked) 3 else 4)
                .put("object_type", 6)
                .put("object_id", seriesId)
                .put("book_id", seriesId)
                .put("video_id", seriesId)
                .put("action_category", 0)
                .put("action_reason_remark", "")
                .put("has_aigc_content", false)
                .put("modify_count", 1)
                .put(
                    "business_param",
                    JSONObject().put(
                        "shark_param",
                        JSONObject()
                            .put("enter_from", "ShortSeriesDetailActivity")
                            .put("previous_page", "MainFragmentActivity")
                            .put("page_list", "MainFragmentActivity,ShortSeriesDetailActivity"),
                    ),
                )
        json(
            credentials,
            "/novel/articleapi/do_action/v1/",
            body = body.toString().toByteArray(),
        )
    }

    /**
     * Protocol reference: charlie901208/HGTV feat/phone-login, accountReserves. Keep the two
     * upstream categories separate; an unpublished series is never playable. The upstream
     * pagination contract is unverified, so expose only this requested batch.
     */
    /** 批量查询剧集详情，返回已可播放（有集数）的在线剧集，用于纠正预约状态滞后。 */
    fun onlineSeriesByIds(credentials: AccountCredentials, ids: Collection<String>): Map<String, Series> {
        val clean = ids.map { it.trim() }.filter { it.matches(Regex("[0-9]{1,30}")) }.distinct()
        if (clean.isEmpty()) return emptyMap()
        val out = linkedMapOf<String, Series>()
        for (batch in clean.chunked(20)) {
            val raw = runCatching {
                json(
                    credentials,
                    "/reading/bookapi/multi-detail/v1/",
                    mapOf("book_id" to batch.joinToString(","), "book_type" to "2"),
                )
            }.getOrNull() ?: continue
            val rows = raw.optJSONArray("data") ?: continue
            rows.objects().forEach { row ->
                val id = row.str("book_id").ifEmpty { row.str("series_id") }
                val title = row.str("book_name").ifEmpty { row.str("series_title") }.ifEmpty { row.str("title") }
                if (!id.matches(Regex("[0-9]{1,30}")) || title.isBlank()) return@forEach
                val badge = episodeBadge(row)
                if (badge.isBlank()) return@forEach
                out[id] = Series(
                    id,
                    title,
                    cleanUrl(row.str("thumb_url").ifEmpty { row.str("series_cover") }),
                    row.str("abstract").ifEmpty { row.str("series_intro") },
                    badge,
                    "",
                    OfficialBadge.extract(row),
                )
            }
        }
        return out
    }

    fun reservations(credentials: AccountCredentials, online: Boolean): List<CloudReservation> {
        val merged = mutableListOf<CloudReservation>()
        var offset = 0
        var hasMore = false
        var sessionId = ""
        for (page in 0 until 10) {
            // 对齐官方 App GetUserSubscribeListRequest：已上线/未上线分别请求 is_online，
            // subscribe_offset 固定为 0，version=1，翻页携带服务端 session_id。
            val params = linkedMapOf(
                "offset" to offset.toString(),
                "limit" to "20",
                "is_online" to online.toString(),
                "tab_type" to "13",
                "subscribe_order_type" to "0",
                "swipe_type" to "0",
                "need_calendar_schema" to "false",
                "subscribe_offset" to "0",
                "version" to "1",
            )
            if (sessionId.isNotBlank()) params["session_id"] = sessionId
            val raw =
                json(
                    credentials,
                    "/reading/user/subscribe/list/v1/",
                    params,
                    host = "api5-normal-lq.fqnovel.com",
                )
            val pageRows = parseReservations(raw, online)
            merged.addAll(pageRows)
            val data = raw.optJSONObject("data")
            val nextSession = data?.str("session_id").orEmpty().trim()
            if (nextSession.isNotBlank()) sessionId = nextSession
            hasMore = data?.optBoolean("has_more", false) ?: raw.optBoolean("has_more", false)
            val next = data?.optInt("next_offset", -1) ?: raw.optInt("next_offset", -1)
            if (!hasMore || next <= offset) break
            offset = next
        }
        val rows = merged.distinctBy { it.series.id }
        if (rows.isEmpty()) return rows
        return rows
        if (!online) return rows
        val missing =
            rows.filter { EpisodeSummary.total(it.series.badge) == 0 }.map { it.series.id }
        if (missing.isEmpty()) return rows
        // Optional batch metadata: its failure must not hide a valid reservation list.
        val totals =
            runCatching {
                    json(
                            credentials,
                            "/reading/bookapi/multi-detail/v1/",
                            mapOf("book_id" to missing.joinToString(","), "book_type" to "2"),
                        )
                        .optJSONArray("data")
                        ?.objects()
                        .orEmpty()
                        .associate { it.str("book_id") to episodeBadge(it) }
                }
                .getOrDefault(emptyMap())
        return rows.map { row ->
            totals[row.series.id]
                ?.takeIf { it.isNotBlank() }
                ?.let { row.copy(series = row.series.copy(badge = it)) } ?: row
        }
    }

    /**
     * SearchUncoverSubscribeRequest fields come from the official RPC model. code=0 only
     * acknowledges the write; account-list confirmation is a separate operation.
     */
    fun reserve(credentials: AccountCredentials, work: RelatedWork, reserved: Boolean = true) {
        require(work.upcoming && work.series.id.matches(Regex("[0-9]{1,19}")))
        val id = work.series.id.toLongOrNull() ?: throw IllegalArgumentException("预约编号无效")
        val body =
            JSONObject()
                .put("item_id", id)
                .put("item_type", 3)
                .put("op_type", if (reserved) 1 else 2)
                .put("subscribe_source", 0)
                .toString()
                .toByteArray()
        json(credentials, "/reading/bookapi/search/uncover_subscribe/v1/", body = body, gzip = true)
    }

    /** 官方预约列表取消接口；item_id 是预约条目 ID（不是播放剧集 series_id）。 */
    fun cancelSubscriptions(credentials: AccountCredentials, itemIds: Collection<String>, online: Boolean = true) {
        val ids = itemIds.map { it.trim() }.filter { it.matches(Regex("[0-9]{1,30}")) }.distinct()
        require(ids.isNotEmpty()) { "预约编号无效" }
        val body =
            JSONObject()
                .put("item_id", JSONArray(ids))
                .put("is_online", online)
                .put("tab_type", 13)
                .toString()
                .toByteArray()
        json(
            credentials,
            "/reading/user/subscribe/delete/v1/",
            body = body,
            gzip = true,
            host = "api5-normal-lq.fqnovel.com",
        )
    }

    fun upload(credentials: AccountCredentials, progress: CloudProgress, episodeCount: Int) {
        require(
            progress.series.id.matches(Regex("[0-9]{1,30}")) &&
                progress.episodeId.matches(Regex("[0-9]{1,30}"))
        )
        val entry =
            JSONObject()
                .put("book_id", progress.series.id)
                .put("item_id", progress.episodeId)
                .put("vid_index", progress.episodeIndex + 1)
                .put("current_play_time", progress.position.coerceAtLeast(0))
                .put("current_total_time", progress.duration.coerceAtLeast(0))
                .put("episode_count", episodeCount)
                .put("read_timestamp_ms", progress.updatedAt)
                .put("book_type", 2)
                .put(
                    "progress_rate",
                    if (progress.duration > 0)
                        (progress.position.toDouble() / progress.duration)
                            .coerceIn(0.0, 1.0)
                            .toString()
                    else "0",
                )
                .put("player_cumulative_total_duration", progress.position.coerceAtLeast(0))
        val body =
            JSONObject()
                .put("books", JSONArray().put(entry))
                .put("write_mode", 1)
                .toString()
                .toByteArray()
        json(credentials, "/reading/bookapi/read_progress/upload/v1/", body = body)
    }

    /**
     * 真实删除红果云端观看历史（read_history/update 软删除），与 NAS/网页端共用同一协议。
     * entries 提供已知的集数/进度信息；extraSeriesIds 为只有剧集编号的兜底条目。
     */
    fun deleteHistory(
        credentials: AccountCredentials,
        entries: List<CloudProgress>,
        extraSeriesIds: Collection<String> = emptyList(),
    ) {
        val now = System.currentTimeMillis()
        val rows = JSONArray()
        val seen = mutableSetOf<String>()
        fun addRow(seriesIdRaw: String, episodeIdRaw: String, vidIndex: Int, positionMs: Long, readMs: Long) {
            val sid = seriesIdRaw.trim()
            if (!sid.matches(Regex("[0-9]{1,30}")) || sid.none { it in '1'..'9' } || !seen.add(sid)) return
            val vid = episodeIdRaw.trim().takeIf { it.matches(Regex("[0-9]{1,30}")) && it.any { ch -> ch in '1'..'9' } } ?: "0"
            val playMs = positionMs.coerceAtLeast(0L)
            rows.put(
                JSONObject()
                    .put("book_id", sid.toLongOrNull() ?: sid)
                    .put("book_type", 2)
                    .put("vid", vid.toLongOrNull() ?: vid)
                    .put("vid_index", vidIndex.coerceAtLeast(0))
                    .put("current_play_position", playMs)
                    .put("player_accumulate_total_time", playMs)
                    .put("read_timestamp_ms", readMs.takeIf { it > 0L } ?: now)
                    .put("update_timestamp_ms", now)
                    .put("is_delete", true)
                    .put("use_soft_delete", true)
            )
        }
        for (item in entries) {
            addRow(
                item.series.id,
                item.episodeId,
                if (item.episodeCount > 0 || item.episodeIndex >= 0) item.episodeIndex + 1 else 0,
                item.position,
                item.updatedAt,
            )
        }
        for (id in extraSeriesIds) addRow(id, "0", 0, 0L, now)
        if (rows.length() == 0) throw IOException("请选择要删除的历史记录")
        val body = JSONObject().put("update_datas", rows).toString().toByteArray()
        json(
            credentials,
            "/reading/bookapi/read_history/update/v1/",
            body = body,
            allowEmptyResponse = true,
        )
    }

    /** 上传评论图片，返回 web_uri / 尺寸信息。 */
    fun uploadCommentImage(credentials: AccountCredentials, file: File, fileName: String, mime: String): JSONObject {
        val device =
            VendorConstants.device.toMutableMap().apply {
                putAll(credentials.device)
                put("device_id", credentials.deviceId.ifBlank { get("device_id").orEmpty() })
                put("iid", credentials.installId.ifBlank { get("iid").orEmpty() })
                for (key in listOf("version_code", "manifest_version_code", "update_version_code", "pv_player")) put(key, "73532")
                put("version_name", "7.3.5.32")
            }
        val signed = Signer(device = device).sign("https://api5-normal-sinfonlinea.fqnovel.com/reading/reader/upload/picture/", device + mapOf("need_encrypt" to "0"))
        val part = MultipartBody.Part.createFormData("picture", fileName, file.asRequestBody(mime.toMediaType()))
        val request = Request.Builder()
            .url(signed.url)
            .header("Cookie", credentials.cookie)
        signed.headers.forEach { (k, v) -> if (!k.equals("Content-Type", true)) request.header(k, v) }
        request.post(MultipartBody.Builder().setType(MultipartBody.FORM).addPart(part).build())
        return http.newCall(request.build()).execute().use { response ->
            val text = cloudResponse(response)
            val root = JSONObject(text)
            val code = root.optInt("code", -1)
            if (code != 0) throw IOException("图片上传失败（错误码 $code）")
            val data = root.opt("data")
            val webUri = when (data) {
                is String -> data
                is JSONObject -> data.str("web_uri").ifBlank { data.str("uri") }
                else -> ""
            }
            if (webUri.isBlank()) throw IOException("图片上传未返回地址")
            JSONObject().put("web_uri", webUri)
        }
    }

    companion object {
        private fun episodeBadge(row: JSONObject): String {
            val count =
                listOf("episode_cnt", "episode_count", "drama_chapter_number")
                    .map { row.optInt(it) }
                    .firstOrNull { it > 0 } ?: 0
            return if (count > 0) "全 $count 集" else ""
        }

        fun parseFavorites(raw: JSONObject): List<CloudFavorite> {
            val data = raw.optJSONObject("data") ?: throw IOException("账户收藏数据格式已变化")
            if (!data.has("video_shelf_info")) throw IOException("账户收藏列表格式已变化")
            val rows =
                if (data.isNull("video_shelf_info")) JSONArray()
                else data.optJSONArray("video_shelf_info") ?: throw IOException("账户收藏列表格式已变化")
            val result =
                rows.objects().mapNotNull { row ->
                    val video = row.optJSONObject("video_data") ?: row
                    val id =
                        video
                            .str("series_id")
                            .ifBlank { row.str("series_id") }
                            .ifBlank { row.str("book_id") }
                    val title =
                        row.str("series_title")
                            .ifBlank { video.str("title") }
                            .ifBlank { row.str("book_name") }
                    if (!id.matches(Regex("[0-9]{1,30}")) || title.isBlank()) return@mapNotNull null
                    val cover =
                        row.str("series_cover_url")
                            .ifBlank { video.str("cover") }
                            .ifBlank { video.str("cover_url") }
                            .ifBlank { video.str("thumb_url") }
                            .ifBlank { row.str("thumb_url") }
                    val count =
                        video.optInt(
                            "episode_cnt",
                            video.optInt("episode_count", row.optInt("episode_cnt")),
                        )
                    val tags =
                        runCatching {
                                JSONArray(row.str("category_schema"))
                                    .objects()
                                    .map { it.str("name") }
                                    .filter(String::isNotBlank)
                                    .take(5)
                                    .joinToString(" · ")
                            }
                            .getOrDefault("")
                            .ifBlank { video.str("category") }
                    val stamp =
                        row.optLong("collect_time").coerceAtLeast(0).let {
                            if (it in 1..9999999999L) it * 1000 else it
                        }
                    CloudFavorite(
                        Series(
                            id,
                            title,
                            cleanUrl(cover),
                            row.str("series_intro")
                                .ifBlank { video.str("video_desc") }
                                .ifBlank { row.str("abstract") },
                            if (count > 0) "全 $count 集" else "",
                            tags,
                            OfficialBadge.extract(video, row),
                        ),
                        stamp,
                    )
                }
            if (rows.length() > 0 && result.isEmpty()) throw IOException("账户收藏条目格式已变化")
            return result.sortedByDescending { it.collectedAt }.distinctBy { it.series.id }
        }

        fun parseReservations(raw: JSONObject, online: Boolean): List<CloudReservation> {
            val data = raw.optJSONObject("data") ?: throw IOException("预约数据格式已变化，请稍后重试")
            // A null list is the upstream's empty category; missing/non-array data is an error.
            if (!data.has("subscribe_items")) throw IOException("预约列表格式已变化，请稍后重试")
            val rows =
                if (data.isNull("subscribe_items")) JSONArray()
                else data.optJSONArray("subscribe_items") ?: throw IOException("预约列表格式已变化，请稍后重试")
            val result =
                rows
                    .objects()
                    .mapNotNull { row ->
                        val video =
                            row.optJSONObject("subscribe_data")
                                ?: row.optJSONObject("video_data")
                                ?: row
                        val videoDetail = video.optJSONObject("video_detail")
                        val seriesId =
                            video
                                .str("series_id")
                                .ifBlank { videoDetail?.str("series_id").orEmpty() }
                                .ifBlank { row.str("series_id") }
                                .ifBlank { row.str("book_id") }
                        // Unpublished entries use a flat reservation item, without a playable
                        // series ID.
                        // Namespace that key so it can never be mistaken for a playback ID.
                        val id =
                            if (seriesId.matches(Regex("[0-9]{1,30}"))) seriesId
                            else if (
                                !online &&
                                    video === row &&
                                    row.str("item_id").matches(Regex("[0-9]{1,30}"))
                            )
                                "reservation:" + row.str("item_id")
                            else return@mapNotNull null
                        val title =
                            row.str("series_title")
                                .ifBlank { video.str("title") }
                                .ifBlank { videoDetail?.str("title").orEmpty() }
                                .ifBlank { video.str("book_name") }
                                .ifBlank { row.str("name") }
                        if (title.isBlank()) return@mapNotNull null
                        // 官方 App 直接信任 is_online 对应 tab 返回的 subscribe_items，
                        // 不再按条目里的 is_online 字段做客户端二次过滤。
                        val cover =
                            row.str("series_cover_url")
                                .ifBlank { video.str("cover") }
                                .ifBlank { videoDetail?.str("cover").orEmpty() }
                                .ifBlank { video.str("cover_url") }
                                .ifBlank { video.str("thumb_url") }
                        // 未上线预约的时间在 expected_publish_time；已上线条目用 schedule_publish_time。
                        val scheduleRaw =
                            row.optLong("schedule_publish_time")
                                .coerceAtLeast(0)
                                .takeIf { it > 0 }
                                ?: video.optLong("schedule_publish_time").coerceAtLeast(0)
                        val expectedRaw =
                            row.optLong("expected_publish_time")
                                .coerceAtLeast(0)
                                .takeIf { it > 0 }
                                ?: video.optLong("expected_publish_time").coerceAtLeast(0)
                        val stampRaw =
                            if (online) scheduleRaw.takeIf { it > 0 } ?: expectedRaw
                            else expectedRaw.takeIf { it > 0 } ?: scheduleRaw
                        val stamp = stampRaw.let { if (it in 1..9999999999L) it * 1000 else it }
                        val series =
                            Series(
                                id,
                                title,
                                cleanUrl(cover),
                                video
                                    .str("video_desc")
                                    .ifBlank { row.str("abstract") }
                                    .ifBlank { row.str("item_desc") },
                                if (online)
                                    episodeBadge(video)
                                        .ifBlank { videoDetail?.let { episodeBadge(it) }.orEmpty() }
                                        .ifBlank { episodeBadge(row) }
                                        .ifBlank { "已上线" }
                                else "待上线",
                                video.str("category"),
                                OfficialBadge.extract(video, videoDetail, row)
                                    .ifBlank { OfficialBadge.recommendText(video, videoDetail, row) },
                            )
                        CloudReservation(
                            series,
                            online,
                            stamp,
                            row.str("expected_rec_text"),
                            row.str("item_id").ifBlank { row.str("item_id_str") },
                        )
                    }
                    .distinctBy { it.series.id }
            if (rows.length() > 0 && result.isEmpty()) throw IOException("预约条目格式已变化，请稍后重试")
            return result
        }

        fun parseProgress(rows: JSONArray): List<CloudProgress> =
            rows
                .objects()
                .mapNotNull { row ->
                    val id = row.str("series_id").ifEmpty { row.str("book_id") }
                    val episode = row.str("vid")
                    if (!id.matches(Regex("[0-9]{1,30}")) || !episode.matches(Regex("[0-9]{1,30}")))
                        return@mapNotNull null
                    val stamp =
                        row.optLong("last_watch_time").let {
                            if (it in 1..9999999999L) it * 1000 else it
                        }
                    CloudProgress(
                        Series(id, ""),
                        episode,
                        (row.optInt("vid_index", 1) - 1).coerceAtLeast(0),
                        row.optLong("current_play_time").coerceAtLeast(0),
                        row.optLong("current_total_time").coerceAtLeast(0),
                        stamp,
                        row.optInt("episode_count").coerceAtLeast(0),
                    )
                }
                .distinctBy { it.series.id }
                .sortedByDescending { it.updatedAt }
    }
}
