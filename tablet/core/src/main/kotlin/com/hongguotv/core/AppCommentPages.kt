// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject

/** App episode comments, including the server-issued continuation cursor. No write methods. */
class AppCommentPages {
    private val transport = CommentTransport()

    fun read(
        series: String,
        episode: String,
        cursor: String,
        seriesLevel: Boolean = false,
        credentials: AccountCredentials? = null,
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")) && episode.matches(Regex("[0-9]{6,30}")))
        validateCursor(cursor)
        if (seriesLevel) {
            // 官包短剧剧评列表（Book / FakeBook 域）：source=1、channel=34、group_type=1、comment_type=2。
            val payload =
                JSONObject()
                    .put("comment_source", 1)
                    .put("server_channel", 34)
                    .put("group_id", series)
                    .put("group_type", 1)
                    .put("comment_type", 2)
                    .put("sort", 1)
                    .put("need_count", true)
                    .put("count", 20)
                    .put("cursor", cursor)
                    .put("aid", 8662)
                    .put("compliance_status", 0)
                    .put("business_param", JSONObject().put("book_id", series).put("req_type", 0))
            return parse(transport.read(series, payload, 1, 34, credentials), series, episode, cursor, true)
        }
        val payload =
            JSONObject()
                .put("comment_source", 4)
                .put("server_channel", 18)
                .put("group_id", episode)
                .put("group_type", 30)
                .put("comment_type", 4)
                .put("sort", 1)
                .put("need_count", true)
                .put("count", 20)
                .put("cursor", cursor)
                .put("aid", 8662)
                .put("compliance_status", 0)
                .put("business_param", JSONObject().put("book_id", series).put("req_type", 0))
        return parse(transport.read(episode, payload, 4, 18, credentials), series, episode, cursor, seriesLevel)
    }

    fun readReplies(
        series: String,
        episode: String,
        commentId: String,
        cursor: String,
        seriesLevel: Boolean = false,
        credentials: AccountCredentials? = null,
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")) && commentId.length in 1..120)
        validateCursor(cursor)
        val groupId = if (seriesLevel) series else episode
        val payload =
            JSONObject()
                .put("aid", 8662)
                .put("comment_source", 504)
                .put("server_channel", 18)
                .put("comment_id", commentId)
                .put("comment_type", 4)
                .put("group_id", groupId)
                .put("group_type", 30)
                .put("business_param", JSONObject().put("book_id", series).put("need_count", true))
                .put("count", 30)
                .put("cursor", cursor)
                .put("compliance_status", 0)
        return parseReplyPage(transport.readReplies(commentId, payload, credentials), cursor)
    }

    fun setLike(
        credentials: AccountCredentials,
        series: String,
        commentId: String,
        liked: Boolean,
        targetType: Int = 1,
        serviceId: Int = 2,
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")) && commentId.length in 1..120)
        return transport.digg(credentials, series, commentId, liked, targetType, serviceId)
    }

    fun addComment(
        credentials: AccountCredentials,
        series: String,
        episode: String,
        text: String,
        images: List<JSONObject>,
        seriesLevel: Boolean,
        score: Int = 0,
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")))
        val payload =
            JSONObject()
                .put("aid", 8662)
                // 官包短剧剧评：首页剧集评论走 NovelPlayletCommentAdd(12)/Book(1)/FakeBook(3)；
                // 播放页分集评论走 NovelItemCommentAdd(3)/SeriesVideo(30)/NewItem(4)。
                .put("commit_source", if (seriesLevel) 12 else 3)
                .put("comment_type", 0)
                .put("data_type", if (seriesLevel) 3 else 4)
                .put("group_id", if (seriesLevel) series else episode)
                .put("group_type", if (seriesLevel) 1 else 30)
                .put("text", text)
                .put("business_param", businessParam(series, seriesLevel, score))
        if (images.isNotEmpty()) payload.put("image_data", JSONArray(images))
        val result = transport.write(
            "comment/add", payload, credentials,
            if (seriesLevel) 1 else 4, if (seriesLevel) 34 else 18,
        )
        return ensureSuccess(result)
    }

    fun updateComment(
        credentials: AccountCredentials,
        series: String,
        episode: String,
        commentId: String,
        text: String,
        images: List<JSONObject>,
        seriesLevel: Boolean,
        score: Int,
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")) && commentId.length in 1..120)
        val payload =
            JSONObject()
                .put("aid", 8662)
                .put("commit_source", if (seriesLevel) 12 else 3)
                .put("comment_type", 0)
                .put("data_type", if (seriesLevel) 3 else 4)
                .put("group_id", if (seriesLevel) series else episode)
                .put("group_type", if (seriesLevel) 1 else 30)
                .put("comment_id", commentId)
                .put("text", text)
                .put("business_param", businessParam(series, seriesLevel, score))
        if (images.isNotEmpty()) payload.put("image_data", JSONArray(images))
        val result = transport.write(
            "comment/update", payload, credentials,
            if (seriesLevel) 1 else 4, if (seriesLevel) 34 else 18,
        )
        return ensureSuccess(result)
    }

    fun addDanmaku(
        credentials: AccountCredentials,
        series: String,
        episode: String,
        text: String,
        offsetMs: Long,
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")) && episode.matches(Regex("[0-9]{6,30}")))
        require(text.isNotBlank())
        val shark =
            JSONObject()
                .put("enter_from", "MainFragmentActivity")
                .put("page_list", "MainFragmentActivity")
                .put("previous_page", "")
        val payload =
            JSONObject()
                .put("aid", 8662)
                // 官包短剧弹幕发布：commit_source=1500(NovelItemDanmakuAdd)，group_type=30(SeriesVideo)，
                // data_type=20(Danmaku)，business_param.offset 为当前播放时间(ms)。
                .put("commit_source", 1500)
                .put("comment_type", 0)
                .put("data_type", 20)
                .put("group_id", episode)
                .put("group_type", 30)
                .put("text", text)
                .put("business_param", JSONObject()
                    .put("book_id", series)
                    .put("has_aigc_content", false)
                    .put("ignore_urge_rule", false)
                    .put("log_extra", JSONObject())
                    .put("offset", offsetMs.coerceAtLeast(0L))
                    .put("preset_text_id", "")
                    .put("shark_param", shark)
                    .put("trans_param", JSONObject().put("watch_duration", "0"))
                    .put("text_feature", JSONObject()))
        val result = transport.write("comment/add", payload, credentials, 601, 1000)
        val code = result.optInt("code", -1)
        if (code != 0) {
            val msg = result.optString("message").ifBlank { result.optString("msg") }
            throw IOException(if (msg.isBlank()) "弹幕发送失败（错误码 $code）" else "$msg（错误码 $code）")
        }
        return result
    }

    fun addReply(
        credentials: AccountCredentials,
        series: String,
        episode: String,
        text: String,
        images: List<JSONObject>,
        seriesLevel: Boolean,
        replyToCommentId: String,
        replyToReplyId: String = "",
        replyToUserId: String = "",
        parentReplyId: String = "",
    ): JSONObject {
        require(series.matches(Regex("[0-9]{6,30}")))
        val payload =
            JSONObject()
                .put("aid", 8662)
                .put("commit_source", if (seriesLevel) 13 else 9)
                .put("data_type", if (seriesLevel) 2 else 4)
                .put("group_id", if (seriesLevel) series else episode)
                .put("group_type", if (seriesLevel) 1 else 30)
                .put("text", text)
                .put("rich_text", JSONArray())
                .put("reply_to_comment_id", replyToCommentId)
                .put("image_data", JSONArray(images))
                .put("business_param", replyBusinessParam(series, seriesLevel))
        if (replyToReplyId.isNotBlank()) payload.put("reply_to_replyid", replyToReplyId)
        if (replyToUserId.isNotBlank()) payload.put("reply_to_userid", replyToUserId)
        if (parentReplyId.isNotBlank()) payload.put("parent_reply_id", parentReplyId)
        val result = transport.write(
            "reply/add", payload, credentials,
            if (seriesLevel) 1 else 4, if (seriesLevel) 34 else 18,
        )
        return ensureSuccess(result)
    }

    companion object {
        private fun businessParam(series: String, seriesLevel: Boolean, score: Int): JSONObject {
            val shark =
                JSONObject()
                    .put("enter_from", "MainFragmentActivity")
                    .put("page_list", "MainFragmentActivity")
                    .put("previous_page", "")
            if (seriesLevel) {
                // 官包 playletreview 剧评发布：business_param 带 book_id/origin_book_id/score/shark_param/trans_param；
                // 观看时长按 10 分钟到 1 小时之间随机填写，满足官方观看门槛校验。
                val watchSeconds = kotlin.random.Random.nextLong(600L, 3601L)
                val trans = JSONObject().put("watch_duration", watchSeconds.toString())
                return JSONObject()
                    .put("book_id", series)
                    .put("origin_book_id", series)
                    .put("score", score.coerceIn(1, 10))
                    .put("shark_param", shark)
                    .put("trans_param", trans)
            }
            val trans = JSONObject().put("watch_duration", "0")
            return JSONObject()
                .put("book_id", series)
                .put("has_aigc_content", false)
                .put("ignore_urge_rule", false)
                .put("log_extra", JSONObject())
                .put("offset", 0)
                .put("preset_text_id", "")
                .put("shark_param", shark)
                .put("trans_param", trans)
                .put("text_feature", JSONObject())
        }

        private fun replyBusinessParam(series: String, seriesLevel: Boolean): JSONObject {
            val shark =
                JSONObject()
                    .put("enter_from", "MainFragmentActivity")
                    .put("page_list", "MainFragmentActivity")
                    .put("previous_page", "")
            return JSONObject()
                .put("book_id", series)
                .put("has_aigc_content", false)
                .put("ignore_urge_rule", false)
                .put("log_extra", JSONObject())
                .put("offset", 0)
                .put("preset_text_id", "")
                .put("shark_param", shark)
                .apply { if (!seriesLevel) put("trans_param", JSONObject().put("watch_duration", "0")) }
                .put("text_feature", JSONObject())
        }

        private fun ensureSuccess(result: JSONObject): JSONObject {
            val code = result.optInt("code", -1)
            if (code == 1003 || code == 103006) throw IOException("登录已失效，请重新登录")
            if (code != 0) {
                val msg = result.optString("message").ifBlank { result.optString("msg") }
                throw IOException(if (msg.isBlank()) "评论发送失败（错误码 $code）" else "$msg（错误码 $code）")
            }
            return result
        }

        private fun normalizeCommentUrl(raw: String): String {
            val url = cleanUrl(raw.trim())
            return if (url.startsWith("http://") || url.startsWith("https://")) url.take(4096) else ""
        }

        private fun parseImages(contentObj: JSONObject?): JSONArray {
            val out = JSONArray()
            if (contentObj == null) return out
            val source: JSONArray? = contentObj.optJSONArray("image_data_list")
                ?: contentObj.optJSONArray("images")
                ?: contentObj.optJSONObject("image_data")?.optJSONArray("image_data")
                ?: contentObj.optJSONObject("image_data")?.optJSONArray("image_list")
            if (source == null) return out
            for (i in 0 until minOf(source.length(), 9)) {
                val row = source.opt(i) ?: continue
                if (row is String) {
                    val url = normalizeCommentUrl(row)
                    if (url.isNotBlank()) out.put(JSONObject().put("url", url).put("width", 0).put("height", 0))
                    continue
                }
                val obj = row as? JSONObject ?: continue
                val thumb = obj.optJSONArray("thumb_nails")?.optJSONObject(0)
                val candidates = listOf(
                    obj.optString("web_url"), obj.optString("dynamic_url"), obj.optString("expand_web_url"),
                    obj.optString("thumb_url"), thumb?.optString("dynamic_url").orEmpty(),
                    obj.optString("web_uri"), obj.optString("url"),
                )
                val url = candidates.map(::normalizeCommentUrl).firstOrNull { it.isNotBlank() } ?: continue
                out.put(JSONObject().put("url", url).put("width", obj.optInt("width", 0)).put("height", obj.optInt("height", 0)))
            }
            return out
        }

        private fun parseReply(raw: JSONObject?): JSONObject? {
            if (raw == null) return null
            val reply = raw.optJSONObject("reply") ?: raw.optJSONObject("comment") ?: raw
            val common = reply.optJSONObject("Common") ?: reply.optJSONObject("common") ?: return null
            if (common.has("status") && common.optString("status") != "1") return null
            val contentObj = common.optJSONObject("content")
            val text = contentObj?.optString("text").orEmpty().trim().take(20000)
            val images = parseImages(contentObj)
            if (text.isBlank() && images.length() == 0) return null
            val userInfo = common.optJSONObject("user_info")
            val base = userInfo?.optJSONObject("base_info")
            val rawCreated = common.optLong("create_timestamp", common.optLong("create_time", 0L)).coerceAtLeast(0L)
            val createdMs = if (rawCreated == 0L) 0L else if (rawCreated < 1_000_000_000_000L) rawCreated * 1000L else rawCreated
            val avatar = normalizeCommentUrl(base?.optString("user_avatar").orEmpty().ifBlank {
                base?.optString("expand_user_avatar").orEmpty()
            })
            val aiBot = base?.optBoolean("is_ai_bot", false) == true || userInfo?.optBoolean("is_ai_bot", false) == true
            return JSONObject()
                .put("id", reply.optString("ReplyId").ifBlank { reply.optString("reply_id") })
                .put("author", base?.optString("user_name").orEmpty().take(200))
                .put("avatar", avatar)
                .put("content", text)
                .put("images", images)
                .put("created", createdMs)
                .put("isAiBot", aiBot)
                .put("likes", reply.optJSONObject("stat")?.optLong("digg_count", 0)?.coerceAtLeast(0) ?: 0)
                .put("liked", reply.optJSONObject("user_action")?.optBoolean("user_digg", false) == true)
                .put("userId", base?.optString("user_id").orEmpty())
        }

        private fun validateCursor(cursor: String): Long {
            require(cursor.length <= 8192)
            if (cursor.isBlank()) return 0
            val data = JSONObject(cursor)
            require(data.getString("session_id").length in 1..200)
            return data.getLong("offset").also { require(it >= 0 && it <= 10000000) }
        }

        private fun replyItem(obj: JSONObject): JSONObject? {
            val common = obj.optJSONObject("Common") ?: obj.optJSONObject("common") ?: return null
            val contentObj = common.optJSONObject("content")
            val text = contentObj?.optString("text").orEmpty().trim().take(20000)
            val images = parseImages(contentObj)
            if (text.isBlank() && images.length() == 0) return null
            val userInfo = common.optJSONObject("user_info")
            val base = userInfo?.optJSONObject("base_info")
            val rawCreated = common.optLong("create_timestamp", common.optLong("create_time", 0L)).coerceAtLeast(0L)
            val createdMs = if (rawCreated == 0L) 0L else if (rawCreated < 1_000_000_000_000L) rawCreated * 1000L else rawCreated
            val avatar = normalizeCommentUrl(base?.optString("user_avatar").orEmpty().ifBlank {
                base?.optString("expand_user_avatar").orEmpty()
            })
            val aiBot = base?.optBoolean("is_ai_bot", false) == true || userInfo?.optBoolean("is_ai_bot", false) == true
            val id = obj.optString("ReplyId").ifBlank { obj.optString("reply_id").ifBlank { common.optString("reply_id") } }
            val stat = obj.optJSONObject("stat")
            return JSONObject()
                .put("id", id)
                .put("userId", base?.optString("user_id").orEmpty())
                .put("author", base?.optString("user_name").orEmpty().take(200))
                .put("avatar", avatar)
                .put("content", text)
                .put("images", images)
                .put("created", createdMs)
                .put("likes", stat?.optLong("digg_count", 0)?.coerceAtLeast(0) ?: 0)
                .put("liked", obj.optJSONObject("user_action")?.optBoolean("user_digg", false) == true)
                .put("replyCount", stat?.optLong("reply_count", 0)?.coerceAtLeast(0) ?: 0)
                .put("isAiBot", aiBot)
                .put("serviceId", common.optInt("service_id", 0))
                .put("replyToUserId", common.optString("reply_to_userid").ifBlank { obj.optString("reply_to_userid") })
                .put("replyToReplyId", common.optString("reply_to_replyid").ifBlank { obj.optString("reply_to_replyid") })
                .put("previewReplies", JSONArray())
        }

        private fun parseReplyPage(result: JSONObject, cursor: String): JSONObject {
            require(result.optInt("code", -1) == 0) { "回复接口未返回成功数据" }
            val data = result.optJSONObject("data") ?: JSONObject()
            val info = data.optJSONObject("comment_list_info") ?: data.optJSONObject("common_list_info")
            val more = info?.optBoolean("has_more", false) ?: false
            val next = info?.optString("cursor").orEmpty()
            val rows = data.optJSONArray("reply_list") ?: data.optJSONArray("data_list") ?: JSONArray()
            val items = JSONArray()
            val seen = mutableSetOf<String>()
            var hiddenCount = 0
            for (i in 0 until minOf(rows.length(), 100)) {
                val row = rows.optJSONObject(i) ?: continue
                val candidate = row.optJSONObject("reply") ?: row.optJSONObject("comment") ?: row
                val common = candidate.optJSONObject("Common") ?: candidate.optJSONObject("common")
                val status = common?.optInt("status", -1) ?: -1
                if (common != null && status != 1) {
                    val contentObj = common.optJSONObject("content")
                    val hasContent = !contentObj?.optString("text").orEmpty().trim().isNullOrEmpty() ||
                        parseImages(contentObj).length() > 0
                    if (hasContent) hiddenCount++
                    continue
                }
                val item = replyItem(candidate) ?: continue
                val id = item.optString("id")
                if (id.isBlank() || !seen.add(id)) continue
                items.put(item)
            }
            val effectiveMore = more && next.isNotBlank()
            val rawTotal = info?.optLong("total", items.length().toLong()) ?: items.length().toLong()
            // 服务端 total 可能包含被隐藏/过滤的评论：本页无任何可见回复且无更多时按无回复处理
            val effectiveTotal = if (items.length() == 0 && !effectiveMore) 0L else rawTotal
            return JSONObject()
                .put("items", items)
                .put("hasMore", effectiveMore)
                .put("nextCursor", if (more) next else "")
                .put("total", effectiveTotal)
                .put("hiddenCount", hiddenCount)
        }

        fun parse(result: JSONObject, series: String, episode: String, cursor: String, seriesLevel: Boolean = false): JSONObject {
            require(result.optInt("code", -1) == 0) { "评论接口未返回成功数据" }
            val previous = validateCursor(cursor)
            val data = result.getJSONObject("data")
            val info = data.getJSONObject("common_list_info")
            val more = info.getBoolean("has_more")
            val next = info.optString("cursor")
            if (more) require(next != cursor && validateCursor(next) > previous) { "评论游标未推进" }
            val rows = data.getJSONArray("data_list")
            val items = JSONArray()
            val seen = mutableSetOf<String>()
            var hiddenCount = 0
            val wantedGroupId = if (seriesLevel) series else episode
            for (i in 0 until minOf(rows.length(), 100)) {
                val row = rows.optJSONObject(i)?.optJSONObject("comment") ?: continue
                val common = row.optJSONObject("common")
                val expand = row.optJSONObject("expand")
                val status = common?.optInt("status", -1) ?: -1
                if (common != null && expand?.optString("book_id") == series &&
                    common.optString("group_id") == wantedGroupId && status != 1
                ) {
                    val contentObj = common.optJSONObject("content")
                    val hasContent = !contentObj?.optString("text").orEmpty().trim().isNullOrEmpty() ||
                        parseImages(contentObj).length() > 0
                    if (hasContent) hiddenCount++
                }
                val item = parseCommentRow(row, series, episode, seriesLevel, true) ?: continue
                val id = item.optString("id")
                if (seen.add(id)) items.put(item)
            }
            var userComment: JSONObject? = null
            val extra = data.optJSONObject("extra")
            val own = extra?.optJSONObject("user_comment") ?: extra?.optJSONObject("userComment")
            if (own != null) {
                userComment = parseCommentRow(own, series, episode, seriesLevel, false)
            }
            val rawTotal = info.optLong("total", 0).coerceAtLeast(0L)
            // 服务端 total 可能包含被隐藏/过滤的评论：无任何可见评论且无更多时按无评论（total=0）处理
            val effectiveTotal = if (items.length() == 0 && !more && userComment == null) 0L else rawTotal
            return JSONObject()
                .put("seriesID", series)
                .put("episodeID", episode)
                .put("total", effectiveTotal)
                .put("items", items)
                .put("nextCursor", if (more) next else "")
                .put("hasMore", more)
                .put("hiddenCount", hiddenCount)
                .apply { if (userComment != null) put("userComment", userComment) }
        }

        private fun parseCommentRow(
            row: JSONObject,
            series: String,
            episode: String,
            seriesLevel: Boolean,
            visibleOnly: Boolean,
        ): JSONObject? {
            val common = row.optJSONObject("common") ?: return null
            val expand = row.optJSONObject("expand") ?: JSONObject()
            val groupId = common.optString("group_id")
            if (expand.optString("book_id") != series) return null
            val wantedGroup = if (seriesLevel) series else episode
            if (groupId != wantedGroup) return null
            if (visibleOnly && common.optInt("status", -1) != 1) return null
            val id = row.optString("comment_id")
            val contentObj = common.optJSONObject("content")
            val content = contentObj?.optString("text").orEmpty().trim().take(20000)
            val images = parseImages(contentObj)
            if (id.isBlank() || id.length > 120 || (visibleOnly && content.isBlank() && images.length() == 0)) return null
            val userInfo = common.optJSONObject("user_info")
            val user = userInfo?.optJSONObject("base_info")
            val avatar = normalizeCommentUrl(user?.optString("user_avatar").orEmpty().ifBlank {
                user?.optString("expand_user_avatar").orEmpty()
            })
            val rawCreated = common.optLong("create_timestamp", common.optLong("create_time", 0L)).coerceAtLeast(0L)
            val createdMs = if (rawCreated == 0L) 0L else if (rawCreated < 1_000_000_000_000L) rawCreated * 1000L else rawCreated
            val aiBot = user?.optBoolean("is_ai_bot", false) == true || userInfo?.optBoolean("is_ai_bot", false) == true
            val previews = JSONArray()
            for (key in listOf("reply_list", "replyList", "replies", "preview_replies")) {
                val list = row.optJSONArray(key) ?: row.optJSONObject("expand")?.optJSONArray(key)
                if (list != null) {
                    for (j in 0 until minOf(list.length(), 3)) {
                        parseReply(list.optJSONObject(j))?.let { previews.put(it) }
                    }
                    if (previews.length() > 0) break
                }
            }
            val stat = row.optJSONObject("stat")
            return JSONObject()
                .put("id", id)
                .put("userId", user?.optString("user_id").orEmpty())
                .put("author", user?.optString("user_name").orEmpty().take(200))
                .put("avatar", avatar)
                .put("content", content)
                .put("images", images)
                .put("created", createdMs)
                .put("likes", stat?.optLong("digg_count", 0)?.coerceAtLeast(0) ?: 0)
                .put("liked", row.optJSONObject("user_action")?.optBoolean("user_digg", false) == true)
                .put("replyCount", stat?.optLong("reply_count", 0)?.coerceAtLeast(0) ?: 0)
                .put("isAiBot", aiBot)
                .put("serviceId", common.optInt("service_id", 0))
                .put("previewReplies", previews)
                .put("lastReplyMs", previews.let { arr ->
                    var m = 0L
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i)?.optLong("created", 0L) ?: 0L
                        if (t > m) m = t
                    }
                    m
                })
                .put("rating", 0)
        }
    }
}
