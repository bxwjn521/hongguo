// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.io.IOException
import java.net.URLDecoder
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

data class QrAuthorizeInfo(
    val token: String,
    val csrfToken: String,
    val csrfTs: String,
    val title: String,
    val desc: String,
    val icon: String,
    val pageUrl: String = "",
    val pageParams: Map<String, String> = emptyMap(),
)

/** 扫一扫授权：扫描其他红果端登录二维码，用当前账号确认授权对方登录。 */
class QrAuthorizer(
    private val http: OkHttpClient =
        OkHttpClient.Builder().callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .followRedirects(false).dns(EgressPreference.dns).build(),
) {
    private val cookieJar = okhttp3.CookieJar.NO_COOKIES

    private fun call(
        credentials: AccountCredentials,
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject {
        val request =
            Request.Builder()
                .url(url)
                .header("Cookie", credentials.cookie)
                .header("User-Agent", UA)
                .header("Referer", "$BASE/")
                .header("Origin", BASE)
                .header("Accept", "application/json, text/javascript")
                .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
                .build()
        return http.newCall(request).execute().use { response ->
            val text = cloudResponse(response)
            JSONObject(text)
        }
    }

    fun prepare(credentials: AccountCredentials, scannedContent: String): QrAuthorizeInfo {
        val pageUrl = decodeScanUrl(scannedContent)
        val token = parseToken(scannedContent)
            ?: throw IOException("未识别到红果登录二维码，请重新扫描")
        val pageParams = parseQuery(pageUrl)
        val url =
            (BASE + "/passport/mobile/scan_qrcode/").toHttpUrl().newBuilder()
                .addQueryParameter("aid", APP_AID)
                .addQueryParameter("token", token)
                .build()
        val reply = call(credentials, url.toString())
        println("[HGQr] prepare page=${pageUrl.take(160)} reply=${reply.toString().take(500)}")
        val data = reply.optJSONObject("data") ?: JSONObject()
        if (reply.optString("message") != "success") {
            val msg = data.optString("description").ifBlank { reply.optString("description") }
            throw IOException(msg.ifBlank { "二维码无效或已过期" })
        }
        val confirmed = data.optString("confirmed_url")
        val query = parseQuery(confirmed)
        val csrfToken = query["csrf_token"].orEmpty()
        val csrfTs = query["csrf_ts"].orEmpty()
        if (csrfToken.isBlank() || csrfTs.isBlank()) {
            throw IOException("二维码授权信息无效，请重新扫描")
        }
        val source = data.optJSONObject("source")
        return QrAuthorizeInfo(
            token = token,
            csrfToken = csrfToken,
            csrfTs = csrfTs,
            title = source?.optString("title").orEmpty().ifBlank { data.optString("title") },
            desc = source?.optString("des").orEmpty().ifBlank { data.optString("des") },
            icon = data.optString("source_icon"),
            pageUrl = pageUrl,
            pageParams = pageParams,
        )
    }

    fun confirm(credentials: AccountCredentials, info: QrAuthorizeInfo) {
        val cookieCsrf = credentials.cookie.split(';')
            .map { it.trim() }
            .firstOrNull { it.startsWith("passport_csrf_token=") }
            ?.substringAfter('=', "")
            ?.takeIf { it.isNotBlank() }
            ?: info.csrfToken
        val e = linkedMapOf(
            "aid" to APP_AID,
            "csrf_token" to info.csrfToken,
            "csrf_ts" to info.csrfTs,
            "token" to info.token,
            "decision" to "0",
        )
        val bodyJson =
            JSONObject()
                .put("aid", APP_AID.toIntOrNull() ?: 8662)
                .put("csrf_token", info.csrfToken)
                .put("csrf_ts", info.csrfTs)
                .put("token", info.token)
                .put("decision", 0)
        println("[HGQr] confirm-params tokenLen=${info.token.length} csrfLen=${info.csrfToken.length} cookieCsrfLen=${cookieCsrf.length} ts=${info.csrfTs}")
        val errors = mutableListOf<String>()
        for (host in listOf("https://reading.snssdk.com", BASE)) {
            val queryUrl = (host + "/passport/mobile/confirm_qrcode/").toHttpUrl().newBuilder()
                .apply { e.forEach { (k, v) -> addQueryParameter(k, v) } }
                .build()
            val request =
                Request.Builder()
                    .url(queryUrl)
                    .header("Cookie", credentials.cookie)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36")
                    .header("Referer", "$BASE/")
                    .header("Origin", host)
                    .header("Accept", "application/json, text/javascript")
                    .header("X-Xs-From-Web", "1")
                    .header("x-tt-passport-csrf-token", cookieCsrf)
                    .header("Content-Type", "application/json")
                    .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            val bodyText = runCatching {
                http.newCall(request).execute().use { cloudResponse(it) }
            }.getOrElse { "ERR ${it.message}" }
            println("[HGQr] confirm $host POST => ${bodyText.take(300)}")
            val reply = runCatching { JSONObject(bodyText) }.getOrNull()
            if (reply != null && isSuccess(reply)) return
            val desc = reply?.optJSONObject("data")?.optString("description").orEmpty()
                .ifBlank { reply?.optString("description").orEmpty() }
                .ifBlank { reply?.optString("message").orEmpty() }
            if (desc.isNotBlank()) errors += desc
        }
        throw IOException(errors.firstOrNull { it != "error" && it != "success" } ?: "授权失败，请重试")
    }

    private fun isSuccess(reply: JSONObject): Boolean {
        val data = reply.optJSONObject("data")
        return reply.optString("message") == "success" ||
            data?.optString("message") == "success" ||
            reply.optInt("code", -1) == 0 ||
            (data != null && data.optInt("code", -1) == 0 && reply.optString("message") != "error")
    }

    private fun parseQuery(url: String): Map<String, String> {
        if (url.isBlank()) return emptyMap()
        var source = url
        if (!source.contains('?')) {
            source = runCatching { URLDecoder.decode(source, "UTF-8") }.getOrDefault(source)
        }
        val query = source.substringAfter('?', "")
        if (query.isBlank()) return emptyMap()
        return query.split('&').mapNotNull { part ->
            if (part.isBlank()) return@mapNotNull null
            val name = part.substringBefore('=')
            val value = URLDecoder.decode(part.substringAfter('=', ""), "UTF-8")
            name to value
        }.toMap()
    }

    companion object {
        const val APP_AID = "8662"
        private const val BASE = "https://hongguoduanju.com"
        private const val UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36"

        internal fun decodeScanUrl(content: String): String {
            var value = content.trim()
            if (value.startsWith("dragon8662://", ignoreCase = true) &&
                value.contains("url=", ignoreCase = true)
            ) {
                val raw = value.substringAfter("url=", "").substringBefore('&')
                value = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
            return value
        }

        fun parseToken(content: String): String? {
            var value = content.trim()
            if (value.isBlank()) return null
            if (value.startsWith("dragon8662://", ignoreCase = true) &&
                value.contains("url=", ignoreCase = true)
            ) {
                val raw = value.substringAfter("url=", "").substringBefore('&')
                value = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
            val tokenRegex = Regex("(?:[?&]|%3F|%26)token=([^&#%\\s]+)")
            val token = tokenRegex.find(value)?.groupValues?.getOrNull(1)
                ?: Regex("(?:[?&]|%3F|%26)token%3D([^&%\\s]+)").find(value)?.groupValues?.getOrNull(1)
            return token?.trim()?.takeIf { it.matches(Regex("[A-Za-z0-9_\\-]{6,128}")) }
        }
    }
}
