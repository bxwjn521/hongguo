// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Shared transport for read/write comment APIs. */
internal class CommentTransport(
    private val playbackSession: PlaybackDeviceSession? = null,
    private val http: OkHttpClient =
        OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).followRedirects(false)
            .dns(EgressPreference.dns).build(),
) {
    private val signature = CommentSignature()

    fun read(
        episode: String,
        payload: JSONObject,
        source: Int,
        channel: Int,
        credentials: AccountCredentials? = null,
    ): JSONObject =
        if (credentials != null) executeSignedWrite("comment/list/$episode", payload, source, channel, credentials)
        else execute("comment/list/$episode", payload, source, channel, null)

    fun readReplies(
        commentId: String,
        payload: JSONObject,
        credentials: AccountCredentials? = null,
    ): JSONObject =
        if (credentials != null) executeSignedWrite("reply/list/$commentId", payload, 504, 18, credentials)
        else execute("reply/list/$commentId", payload, 504, 18, null)

    fun write(
        path: String,
        payload: JSONObject,
        credentials: AccountCredentials,
        source: Int = 4,
        channel: Int = 18,
    ): JSONObject = execute(path, payload, source, channel, credentials)

    fun digg(
        credentials: AccountCredentials,
        bookId: String,
        commentId: String,
        digg: Boolean,
        targetType: Int = 1,
        serviceId: Int = 2,
    ): JSONObject {
        val actionPayload =
            JSONObject()
                .put("aid", 8662)
                .put("object_id", commentId)
                .put("object_type", if (targetType == 2) 8 else 2)
                .put("action_type", if (digg) 3 else 4)
                .put("comment_type", serviceId)
                .put("business_param", JSONObject().put("book_id", bookId))
        val result = executeSignedWrite("comment/do_action", actionPayload, 4, 18, credentials)
        val code = result.optInt("code", -1)
        if (code != 0) {
            val msg = result.optString("message").ifBlank { result.optString("msg") }
            throw IOException(if (msg.isBlank()) "点赞失败（错误码 $code）" else msg)
        }
        return result
    }

    private fun diggLegacy(
        credentials: AccountCredentials,
        bookId: String,
        commentId: String,
        digg: Boolean,
        targetType: Int,
        serviceId: Int,
    ): JSONObject {
        val body =
            JSONObject()
                .put("book_id", bookId)
                .put("comment_id", commentId)
                .put("service_id", serviceId.toString())
                .put("target_type", targetType.toString())
                .put("digg_type", if (digg) "1" else "3")
                .toString()
                .toByteArray(Charsets.UTF_8)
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
                    )) put(key, "73932")
                put("version_name", "7.3.9.32")
            }
        val signed =
            Signer(device = device)
                .sign(
                    "https://api5-normal-sinfonlinea.fqnovel.com/reading/ugc/novel_comment/digg/v1/",
                    device,
                    body,
                )
        val request =
            Request.Builder()
                .url(signed.url)
                .header("Cookie", credentials.cookie)
                .apply { signed.headers.forEach { (k, v) -> header(k, v) } }
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        return RequestScope.execute(http.newCall(request)) { response ->
            if (!response.isSuccessful) throw IOException("点赞失败（HTTP ${response.code}）")
            val text = response.body?.string().orEmpty()
            val json = if (text.isBlank()) JSONObject() else JSONObject(text)
            val code = json.optInt("code", -1)
            if (code != 0) {
                throw IOException(json.optString("message").ifBlank { "点赞失败（错误码 $code）" })
            }
            json
        }
    }

    private fun execute(
        path: String,
        payload: JSONObject,
        source: Int,
        channel: Int,
        credentials: AccountCredentials?,
    ): JSONObject {
        if (credentials != null) return executeSignedWrite(path, payload, source, channel, credentials)
        val query =
            linkedMapOf(
                "aid" to "8662",
                "app_name" to "novelread",
                "version_code" to "73532",
                "version_name" to "7.3.5.32",
                "manifest_version_code" to "73532",
                "update_version_code" to "73532",
                "channel" to "update_64",
                "device_platform" to "android",
                "os" to "android",
                "ssmix" to "a",
                "device_type" to "25053RT47C",
                "device_brand" to "Redmi",
                "language" to "zh",
                "os_api" to "36",
                "os_version" to "16",
                "resolution" to "1280*2772",
                "dpi" to "520",
                "ac" to "wifi",
                "device_id" to (credentials?.device?.get("device_id")?.takeIf { it.isNotBlank() }
                    ?: credentials?.deviceId?.takeIf { it.isNotBlank() } ?: "7397450988462912345"),
                "iid" to (credentials?.device?.get("iid")?.takeIf { it.isNotBlank() }
                    ?: credentials?.installId?.takeIf { it.isNotBlank() } ?: "7397450988462912346"),
                "_rticket" to System.currentTimeMillis().toString(),
            )
        val encoded =
            query.toSortedMap().entries.joinToString("&") { (k, v) ->
                "$k=${URLEncoder.encode(v,"UTF-8")}"
            }
        val body = payload.toString().toByteArray(Charsets.UTF_8)
        val base = "https://api5-normal-sinfonlinea.fqnovel.com/novel/commentapi/$path/v1/"
        val request =
            Request.Builder()
                .url("$base?$encoded")
                .header(
                    "User-Agent",
                    "com.phoenix.read/73532 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3; Cronet/TTNetVersion:04657795 2026-01-23 QuicVersion:c67e9834 2025-09-08)",
                )
                .header("Accept", "application/json")
                .header("X-XS-From-Web", "0")
                .header("Sdk-Version", "2")
                .header("Comment-Source", source.toString())
                .header("Server-Channel", channel.toString())
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (credentials != null) {
            request.header("Cookie", credentials.cookie)
            signature.headers(encoded).forEach { (k, v) -> request.header(k, v) }
        } else if (playbackSession == null) {
            signature.headers(encoded).forEach { (k, v) -> request.header(k, v) }
        } else {
            // 时间轴弹幕复用匿名注册会话和完整推荐版本签名，不能使用固定占位设备标识。
            val identity = playbackSession.profile(http)
            val values = identity.values + mapOf(
                "aid" to "8662", "version_code" to "74332", "version_name" to "7.4.3.32",
                "manifest_version_code" to "74332", "update_version_code" to "74332", "pv_player" to "74332",
            )
            val signed = identity.recommendationSigner(System::currentTimeMillis, values).signPlayback(base, values, body)
            request.url(signed.url)
            signed.headers.forEach { (k, v) -> request.header(k, v) }
            request.header("Cookie", identity.cookie)
            request.header("User-Agent", "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)")
        }
        return RequestScope.execute(http.newCall(request.build())) { response ->
            if (!response.isSuccessful) throw IOException("评论读取失败（HTTP ${response.code}）")
            val bytes =
                response.body?.byteStream()?.let { readCommentBytes(it, 2 * 1024 * 1024) }
                    ?: throw IOException("评论响应为空")
            if (bytes.size > 2 * 1024 * 1024) throw IOException("评论响应过大")
            JSONObject(String(bytes, Charsets.UTF_8))
        }
    }

    /** 写请求使用官方 App 新版 v5 播放签名环境，避免旧签名被服务端判定为无社区功能。 */
    private fun executeSignedWrite(
        path: String,
        payload: JSONObject,
        source: Int,
        channel: Int,
        credentials: AccountCredentials,
    ): JSONObject {
        val profile = VendorConstants.device.toMutableMap().apply {
            putAll(credentials.device)
            put("device_id", credentials.deviceId.ifBlank { get("device_id").orEmpty() })
            put("iid", credentials.installId.ifBlank { get("iid").orEmpty() })
            put("aid", "8662")
            put("app_name", "novelread")
            put("version_code", "74332")
            put("version_name", "7.4.3.32")
            put("manifest_version_code", "74332")
            put("update_version_code", "74332")
            put("pv_player", "74332")
        }
        val body = payload.toString().toByteArray(Charsets.UTF_8)
        val base = "https://api5-normal-sinfonlineb.fqnovel.com/novel/commentapi/$path/v1/"
        val now = System.currentTimeMillis()
        val signed = Signer(device = profile, mobileV5 = true)
            .signPlayback(base, profile, body, now)
        val query = signed.url.substringAfter('?', "")
        val headers = linkedMapOf<String, String>()
        signed.headers.forEach { (k, v) -> headers[k.lowercase()] = v }
        PlayerSignature().headers(query, body, profile.getValue("device_id"), now)
            .forEach { (k, v) -> headers[k.lowercase()] = v }
        headers["user-agent"] =
            "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)"
        headers["accept"] = "application/json"
        headers["content-type"] = "application/json; charset=utf-8"
        headers["x-xs-from-web"] = "0"
        headers["sdk-version"] = "2"
        headers["cookie"] = credentials.cookie
        val builder = Request.Builder().url(signed.url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        builder.post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        return RequestScope.execute(http.newCall(builder.build())) { response ->
            if (!response.isSuccessful) {
                val errText = runCatching { response.body?.string() }.getOrNull().orEmpty().take(400)
                throw IOException("评论请求失败（HTTP ${response.code}）$errText")
            }
            val bytes =
                response.body?.byteStream()?.let { readCommentBytes(it, 2 * 1024 * 1024) }
                    ?: throw IOException("评论响应为空")
            if (bytes.size > 2 * 1024 * 1024) throw IOException("评论响应过大")
            JSONObject(String(bytes, Charsets.UTF_8))
        }
    }

}
