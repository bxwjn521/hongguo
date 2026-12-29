// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import org.json.JSONArray
import org.json.JSONObject

/** 官方海报角标（新剧 / 热播 / 红果首发等），由接口 tag_info / cover_tag_info_list / recommend_reason_list 下发。 */
object OfficialBadge {
    fun extract(vararg roots: JSONObject?): String {
        for (root in roots) {
            if (root == null) continue
            val text = firstFrom(root)
            if (text.isNotBlank()) return text
            val detail = root.optJSONObject("video_detail")
            if (detail != null) {
                val dText = firstFrom(detail)
                if (dText.isNotBlank()) return dText
            }
        }
        return ""
    }

    private fun firstFrom(obj: JSONObject): String {
        obj.optString("officialBadgeHint").takeIf { it.isNotBlank() }?.let { return it }
        tagText(obj.opt("tag_info"))?.let { return it }
        for (key in listOf("cover_tag_info_list", "tag_info_list")) {
            val arr = obj.optJSONArray(key) ?: continue
            for (i in 0 until arr.length()) {
                tagText(arr.opt(i))?.let { return it }
            }
        }
        val reasonRaw = obj.opt("recommend_reason_list") ?: return ""
        val reason = maybeJson(reasonRaw)
        if (reason is JSONArray) {
            for (i in 0 until reason.length()) {
                val item = reason.opt(i)
                val tag = if (item is JSONObject) item.opt("tag_info") ?: item else item
                tagText(tag)?.let { return it }
            }
        } else if (reason is JSONObject) {
            val item = reason.opt("tag_info") ?: reason
            tagText(item)?.let { return it }
        }
        return ""
    }

    private fun tagText(value: Any?): String? {
        val obj = maybeJson(value) as? JSONObject ?: return null
        val text = clean(obj.optString("text").ifBlank { obj.optString("content") })
        if (text.isBlank() || text.length > 16 || text.all { it.isDigit() }) return null
        return text
    }

    private fun maybeJson(value: Any?): Any? {
        if (value !is String) return value
        val text = value.trim()
        if (text.isEmpty() || (text[0] != '{' && text[0] != '[')) return value
        return runCatching { JSONObject(text) }.getOrNull()
            ?: runCatching { JSONArray(text) }.getOrNull()
            ?: null
    }

    private fun clean(value: String): String =
        value.replace(Regex("<[^>]*>"), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
}
