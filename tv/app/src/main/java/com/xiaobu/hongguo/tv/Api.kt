package com.xiaobu.hongguo.tv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Drama(
    val seriesId: String,
    val title: String,
    val cover: String,
    val episodeCount: Int = 0,
    val description: String = "",
    val tags: List<String> = emptyList(),
    val badge: String? = null,
    val badgeColor: String? = null,
    val watchedIndex: Int = 0,
    val updatedAt: Long = 0L
)

data class Episode(
    val vid: String,
    val index: Int,
    val title: String
)

data class SeriesDetail(
    val seriesId: String,
    val title: String,
    val cover: String,
    val intro: String,
    val total: Int,
    val tags: List<String>,
    val badge: String? = null,
    val badgeColor: String? = null,
    val episodes: List<Episode>,
    val savedEpisodeIndex: Int = 0,
    val savedPositionSec: Double = 0.0,
    val savedWatchedIndexes: Set<Int> = emptySet(),
    val likeCount: Long = 0L,
    val favoriteCount: Long = 0L
)

/** 统一的数量显示格式：<1000 整数，1000～9999 保留 1 位小数的 k，>=10000 保留 2 位小数的 万。 */
fun formatCount(count: Long): String {
    val value = count.coerceAtLeast(0L)
    if (value < 1000L) return value.toString()
    if (value < 10000L) {
        val tenths = value / 100L
        val whole = tenths / 10L
        val frac = tenths % 10L
        return if (frac == 0L) "${whole}k" else "${whole}.${frac}k"
    }
    val hundredths = value / 100L
    val whole = hundredths / 100L
    val frac = hundredths % 100L
    val fracText = when {
        frac == 0L -> ""
        frac % 10L == 0L -> ".${frac / 10L}"
        else -> ".${frac.toString().padStart(2, '0')}"
    }
    return "${whole}${fracText}万"
}

private fun optLongFlexible(value: Any?): Long = when (value) {
    is Number -> value.toLong()
    is String -> value.toLongOrNull() ?: value.toDoubleOrNull()?.toLong() ?: 0L
    else -> 0L
}.coerceAtLeast(0L)

data class CatalogPage(
    val results: List<Drama>,
    val hasMore: Boolean
)

data class PlaybackSnapshot(
    val detail: SeriesDetail,
    val episodeIndex: Int,
    val positionMs: Long = 0L,
    val playing: Boolean = true
)

data class BoardOption(val id: String, val label: String)
data class GenderOption(val id: String, val label: String)
data class RankingBoard(val id: String, val label: String, val genders: List<GenderOption>)
data class RankingGroup(val id: String, val label: String, val boards: List<RankingBoard>)
data class RankingMeta(val groups: List<RankingGroup>)

data class SelectorItem(val id: String, val label: String)
data class SelectorRow(val type: String, val label: String, val items: List<SelectorItem>)
data class FilterPage(val results: List<Drama>, val hasMore: Boolean, val rows: List<SelectorRow>)

data class RankPerson(
    val actorId: String,
    val name: String,
    val avatar: String,
    val rank: Int,
    val score: String,
    val intro: String,
    val subTitles: List<String>,
    val kind: String
)

data class PersonPage(val people: List<RankPerson>, val hasMore: Boolean)

data class RelatedSeason(
    val seriesId: String,
    val title: String,
    val cover: String,
    val episodeCount: Int,
    val seasonIndex: Int,
    val seasonLabel: String,
    val upcoming: Boolean
)

data class AccountInfo(
    val id: String,
    val nickname: String,
    val avatar: String = ""
)

data class QrLoginStart(
    val loginId: String,
    val image: String,
    val expiresIn: Int
)

data class QrLoginPoll(
    val status: String,
    val token: String = "",
    val account: AccountInfo? = null
)

data class CommentImage(
    val url: String,
    val width: Int = 0,
    val height: Int = 0
)

data class CommentItem(
    val commentId: String,
    val author: String,
    val avatar: String,
    val content: String,
    val images: List<CommentImage>,
    val createdAt: Long,
    val likes: Int,
    val replyCount: Int,
    val replyToUser: String = "",
    val isAiBot: Boolean = false,
    val liked: Boolean = false,
    val previewReplies: List<CommentItem> = emptyList()
)

data class CommentPage(
    val items: List<CommentItem>,
    val nextCursor: String,
    val hasMore: Boolean,
    val total: Int
)

data class DanmakuItem(
    val time: Double,
    val text: String,
    val color: String = "",
    val mode: String = "",
    val likes: Int = 0
)

data class DanmakuResult(
    val success: Boolean,
    val items: List<DanmakuItem>,
    val notice: String = ""
)

data class ConnectionResult(
    val version: String,
    val resolvedBaseUrl: String
)

class ApiException(message: String) : IOException(message)

object ApiClient {
    @Volatile
    var baseUrl: String = ""
        private set

    @Volatile
    private var deviceId: String = ""
    private var deviceName: String = ""

    @Volatile
    private var accountToken: String = ""

    @Volatile
    private var accountNickname: String = ""

    @Volatile
    private var cachedPrefetchNext: Int? = null

    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun setDeviceId(id: String) {
        deviceId = id.trim()
    }

    fun setDeviceName(name: String) {
        deviceName = name.trim()
    }

    fun setAccountToken(token: String) {
        accountToken = token.trim()
    }

    fun setAccountNickname(nickname: String) {
        accountNickname = nickname.trim()
    }

    fun hasAccountToken(): Boolean = accountToken.isNotBlank()

    private fun okhttp3.Request.Builder.withClientHeaders(): okhttp3.Request.Builder {
        if (deviceId.isNotBlank()) header("X-Device-Id", deviceId)
        if (deviceName.isNotBlank()) header("X-Device-Name", encodeUrl(deviceName))
        header("X-Client-Type", "android")
        if (accountNickname.isNotBlank()) header("X-User-Nickname", encodeUrl(accountNickname))
        if (accountToken.isNotBlank()) header("Authorization", "Bearer $accountToken")
        return this
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    fun setBaseUrl(url: String) {
        baseUrl = url.trim().trimEnd('/')
        cachedPrefetchNext = null
    }

    fun streamUrl(vid: String, nextVid: String? = null, quality: String = "auto"): String {
        val safeQuality = quality.ifBlank { "auto" }
        val base = "$baseUrl/api/stream/$vid?quality=${encodeUrl(safeQuality)}"
        return if (!nextVid.isNullOrBlank()) "$base&next_vid=${encodeUrl(nextVid)}" else base
    }

    private fun parseCommentItem(obj: JSONObject, withPreviews: Boolean): CommentItem? {
        val images = mutableListOf<CommentImage>()
        val imgArray = obj.optJSONArray("images")
        if (imgArray != null) {
            for (j in 0 until imgArray.length()) {
                val image = imgArray.optJSONObject(j) ?: continue
                val url = image.optString("url").trim()
                if (url.isNotBlank()) {
                    images.add(CommentImage(url, image.optInt("width", 0), image.optInt("height", 0)))
                }
            }
        }
        val content = obj.optString("content")
        if (content.isBlank() && images.isEmpty()) return null
        val previews = if (withPreviews) {
            val arr = obj.optJSONArray("preview_replies")
            val list = mutableListOf<CommentItem>()
            if (arr != null) {
                for (k in 0 until arr.length()) {
                    val item = arr.optJSONObject(k) ?: continue
                    parseCommentItem(item, withPreviews = false)?.let { list.add(it) }
                }
            }
            list
        } else {
            emptyList()
        }
        return CommentItem(
            commentId = obj.optString("comment_id"),
            author = obj.optString("author").ifBlank { "红果用户" },
            avatar = obj.optString("avatar"),
            content = content,
            images = images,
            createdAt = obj.optLong("created_at", 0L),
            likes = obj.optInt("likes", 0),
            replyCount = obj.optInt("reply_count", 0),
            replyToUser = obj.optString("reply_to_user"),
            isAiBot = obj.optBoolean("is_ai_bot", false) || obj.optBoolean("isAiBot", false),
            liked = obj.optBoolean("liked", false),
            previewReplies = previews
        )
    }

    private fun parseCommentPage(json: JSONObject): CommentPage {
        val array = json.optJSONArray("items") ?: JSONArray()
        val list = mutableListOf<CommentItem>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseCommentItem(obj, withPreviews = true)?.let { list.add(it) }
        }
        return CommentPage(
            items = list,
            nextCursor = json.optString("nextCursor"),
            hasMore = json.optBoolean("hasMore", false),
            total = json.optInt("total", list.size)
        )
    }

    suspend fun getComments(seriesId: String, vid: String, cursor: String = "", limit: Int = 30): CommentPage {
        val json = getJson(
            "/api/comments?seriesId=${encodeUrl(seriesId)}&vid=${encodeUrl(vid)}&limit=$limit&cursor=${encodeUrl(cursor)}",
            timeoutSeconds = 30
        )
        return parseCommentPage(json)
    }

    suspend fun getCommentReplies(
        seriesId: String,
        vid: String,
        commentId: String,
        cursor: String = "",
        limit: Int = 20
    ): CommentPage {
        val json = getJson(
            "/api/comments/replies?seriesId=${encodeUrl(seriesId)}&vid=${encodeUrl(vid)}&commentId=${encodeUrl(commentId)}&limit=$limit&cursor=${encodeUrl(cursor)}",
            timeoutSeconds = 30
        )
        return parseCommentPage(json)
    }

    suspend fun getDanmaku(seriesId: String, vid: String): DanmakuResult {
        val json = getJson("/api/danmaku/${encodeUrl(seriesId)}/${encodeUrl(vid)}", timeoutSeconds = 30)
        val items = mutableListOf<DanmakuItem>()
        val array = json.optJSONArray("items")
        if (array != null) {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val text = obj.optString("text").trim()
                if (text.isBlank()) continue
                val time = obj.optDouble("time", 0.0).takeIf { it.isFinite() } ?: 0.0
                items.add(
                    DanmakuItem(
                        time = time,
                        text = text,
                        color = obj.optString("color"),
                        mode = obj.optString("mode"),
                        likes = obj.optInt("likes", 0).coerceAtLeast(0)
                    )
                )
            }
        }
        return DanmakuResult(
            success = json.optBoolean("success", true),
            items = items,
            notice = json.optString("notice")
        )
    }

    suspend fun getPrefetchNext(): Int {
        cachedPrefetchNext?.let { return it }
        val value = runCatching {
            getJson("/api/config", timeoutSeconds = 8).optInt("prefetchNext", 2)
        }.getOrNull()
        if (value != null) cachedPrefetchNext = value.coerceIn(0, 6)
        return (value ?: 2).coerceIn(0, 6)
    }

    // 自动播放流首页预取：当前部 + 后续若干部第一集交给服务端提前缓存（对齐网页端 /api/prefetch-home）
    suspend fun prefetchHome(vids: List<String>, quality: String = "auto", hevc: Boolean = true) {
        val array = JSONArray()
        for (vid in vids) if (vid.isNotBlank()) array.put(vid)
        val payload = JSONObject()
            .put("vids", array)
            .put("quality", quality)
            .put("hevc", hevc)
        runCatching { postJson("/api/prefetch-home", payload, timeoutSeconds = 8) }
    }

    fun cancelHomeFlowPrefetch() {
        prefetchScope.launch { prefetchHome(emptyList()) }
    }

    // 播放中预取后续集（对齐网页端 /api/prefetch-media/:vid 与 /api/prefetch/:vid）
    suspend fun prefetchMedia(vid: String, quality: String = "auto", hevc: Boolean = true) {
        if (vid.isBlank()) return
        val query = buildList {
            if (!hevc) add("hevc=0")
            if (quality != "auto") add("quality=${encodeUrl(quality)}")
        }.joinToString("&")
        val suffix = if (query.isBlank()) "" else "?$query"
        runCatching { postJson("/api/prefetch-media/${encodeUrl(vid)}$suffix", null, timeoutSeconds = 8) }
    }

    suspend fun prefetchEpisode(vid: String, quality: String = "auto", hevc: Boolean = true) {
        if (vid.isBlank()) return
        val query = buildList {
            if (!hevc) add("hevc=0")
            if (quality != "auto") add("quality=${encodeUrl(quality)}")
        }.joinToString("&")
        val suffix = if (query.isBlank()) "" else "?$query"
        runCatching { postJson("/api/prefetch/${encodeUrl(vid)}$suffix", null, timeoutSeconds = 8) }
    }

    fun avatarProxyUrl(avatar: String): String {
        val clean = avatar.trim()
        if (clean.isBlank()) return ""
        return "$baseUrl/api/account/avatar?url=${encodeUrl(clean)}"
    }

    suspend fun testConnection(url: String): Result<ConnectionResult> = withContext(Dispatchers.IO) {
        runCatching {
            val target = url.trim().trimEnd('/')
            val request = Request.Builder()
                .url("$target/api/system/version")
                .withClientHeaders()
                .get()
                .build()
            probeClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw ApiException("HTTP ${response.code}")
                val json = runCatching { JSONObject(body) }.getOrNull()
                // 支持入口域名按网络环境 302 跳转（IPv4/IPv6 等），后续请求直接使用跳转后的地址
                val finalUrl = response.request.url
                val resolvedBase = finalUrl.newBuilder()
                    .encodedPath("/")
                    .query(null)
                    .fragment(null)
                    .build()
                    .toString()
                    .trimEnd('/')
                ConnectionResult(
                    version = json?.optString("version").orEmpty().ifBlank { "ok" },
                    resolvedBaseUrl = resolvedBase
                )
            }
        }
    }

    private suspend fun getJson(path: String, timeoutSeconds: Long = 20): JSONObject = runBlockingIo {
        val request = Request.Builder()
            .url(baseUrl + path)
            .withClientHeaders()
            .header("Accept", "application/json")
            .get()
            .build()
        val callClient = if (timeoutSeconds == 20L) client else client.newBuilder()
            .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build()
        callClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(body).optString("error") }.getOrNull()
                    .takeUnless { it.isNullOrBlank() }
                throw ApiException(message ?: "请求失败 (${response.code})")
            }
            if (body.isBlank()) throw ApiException("服务端返回空响应")
            JSONObject(body)
        }
    }

    private suspend fun postJson(path: String, payload: JSONObject? = null, timeoutSeconds: Long = 20): JSONObject = runBlockingIo {
        val bodyText = payload?.toString() ?: "{}"
        val request = Request.Builder()
            .url(baseUrl + path)
            .withClientHeaders()
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .post(bodyText.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        val callClient = if (timeoutSeconds == 20L) client else client.newBuilder()
            .callTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build()
        callClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(body).optString("error") }.getOrNull()
                    .takeUnless { it.isNullOrBlank() }
                throw ApiException(message ?: "请求失败 (${response.code})")
            }
            if (body.isBlank()) JSONObject() else JSONObject(body)
        }
    }

    private fun parseAccountInfo(obj: JSONObject?): AccountInfo? {
        if (obj == null) return null
        val id = obj.optString("id").trim()
        val nickname = obj.optString("nickname").ifBlank { obj.optString("name") }.trim()
        if (id.isBlank() && nickname.isBlank()) return null
        return AccountInfo(
            id = id,
            nickname = nickname.ifBlank { "红果用户" },
            avatar = obj.optString("avatar").trim()
        )
    }

    suspend fun getAuthMe(): Pair<Boolean, AccountInfo?> {
        val json = getJson("/api/auth/me", timeoutSeconds = 10)
        val signedIn = json.optBoolean("signedIn", false)
        return signedIn to parseAccountInfo(json.optJSONObject("account"))
    }

    suspend fun startQrLogin(): QrLoginStart {
        val json = postJson("/api/auth/qr/start", timeoutSeconds = 15)
        val loginId = json.optString("loginId").trim()
        if (loginId.isBlank()) {
            throw ApiException(json.optString("error").ifBlank { "获取登录二维码失败" })
        }
        return QrLoginStart(
            loginId = loginId,
            image = json.optString("image"),
            expiresIn = json.optInt("expiresIn", 180)
        )
    }

    suspend fun pollQrLogin(loginId: String): QrLoginPoll {
        val json = getJson("/api/auth/qr/poll?loginId=${encodeUrl(loginId)}", timeoutSeconds = 12)
        return QrLoginPoll(
            status = json.optString("status"),
            token = json.optString("token"),
            account = parseAccountInfo(json.optJSONObject("account"))
        )
    }

    suspend fun cancelLogin(loginId: String): Boolean =
        runCatching { postJson("/api/auth/cancel", JSONObject().put("loginId", loginId), timeoutSeconds = 8) }.isSuccess

    suspend fun logoutAccount(): Boolean =
        runCatching { postJson("/api/auth/logout", timeoutSeconds = 12) }.isSuccess

    suspend fun getAccountFavorites(): List<Drama> {
        val json = getJson("/api/account/favorites", timeoutSeconds = 30)
        return parseDramaArray(json.optJSONArray("results"))
    }

    suspend fun getAccountHistory(): List<Drama> {
        val json = getJson("/api/account/history?refresh=1", timeoutSeconds = 30)
        return parseDramaArray(json.optJSONArray("results"))
    }

    suspend fun syncLocalHistoryToAccount() {
        postJson("/api/account/history/sync-local", JSONObject(), timeoutSeconds = 30)
    }

    suspend fun toggleAccountFavorite(seriesId: String, favorite: Boolean): Boolean {
        val json = postJson(
            "/api/account/favorites/toggle",
            JSONObject().put("seriesId", seriesId).put("favorite", favorite),
            timeoutSeconds = 20
        )
        if (json.optBoolean("success", true) == false) {
            throw ApiException(json.optString("error").ifBlank { "收藏保存失败" })
        }
        return json.optBoolean("is_favorite", favorite)
    }

    suspend fun getAccountLikes(): Set<String> {
        val json = getJson("/api/account/likes", timeoutSeconds = 30)
        val ids = linkedSetOf<String>()
        val arr = json.optJSONArray("series_ids")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank()) ids.add(id)
            }
        }
        val rows = json.optJSONArray("results")
        if (rows != null) {
            for (i in 0 until rows.length()) {
                val id = rows.optJSONObject(i)?.optString("series_id")?.trim().orEmpty()
                if (id.isNotBlank()) ids.add(id)
            }
        }
        return ids
    }

    suspend fun toggleAccountLike(seriesId: String, liked: Boolean): Boolean {
        val json = postJson(
            "/api/account/likes/toggle",
            JSONObject().put("seriesId", seriesId).put("liked", liked),
            timeoutSeconds = 20
        )
        if (json.optBoolean("success", true) == false) {
            throw ApiException(json.optString("error").ifBlank { if (liked) "点赞保存失败" else "取消点赞失败" })
        }
        return json.optBoolean("is_liked", liked)
    }

    suspend fun getReservations(online: Boolean): List<Drama> {
        val json = getJson("/api/reservations?page=1&online=${if (online) 1 else 0}", timeoutSeconds = 30)
        return parseDramaArray(json.optJSONArray("results"))
    }

    suspend fun toggleReservation(seriesId: String, reserved: Boolean): Boolean {
        val json = postJson(
            "/api/reservations",
            JSONObject().put("seriesId", seriesId).put("reserved", reserved),
            timeoutSeconds = 20
        )
        if (json.optBoolean("success", true) == false) {
            throw ApiException(json.optString("error").ifBlank { if (reserved) "预约失败" else "取消预约失败" })
        }
        return json.optBoolean("reserved", reserved)
    }

    private suspend fun <T> runBlockingIo(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun optNullableString(obj: JSONObject, key: String): String? =
        if (!obj.has(key) || obj.isNull(key)) null else obj.optString(key).takeIf { it.isNotBlank() }

    private fun parseTags(obj: JSONObject): List<String> {
        val array = obj.optJSONArray("tags") ?: return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.opt(i)
            when (value) {
                is String -> if (value.isNotBlank()) result.add(value)
                is JSONObject -> {
                    val text = value.optString("content").ifBlank { value.optString("text") }
                    if (text.isNotBlank()) result.add(text)
                }
            }
        }
        return result
    }

    private fun parseDrama(obj: JSONObject): Drama? {
        val id = obj.optString("series_id").takeIf { it.isNotBlank() } ?: return null
        val title = obj.optString("series_title").ifBlank { obj.optString("title") }.ifBlank { return null }
        return Drama(
            seriesId = id,
            title = title,
            cover = obj.optString("cover"),
            episodeCount = obj.optInt("episode_count", 0),
            description = obj.optString("description").ifBlank { obj.optString("intro") },
            tags = parseTags(obj),
            badge = optNullableString(obj, "official_badge"),
            badgeColor = optNullableString(obj, "official_badge_color"),
            watchedIndex = obj.optInt("episode_index", 0).let { if (it > 0) it else obj.optInt("watched_index", 0) },
            updatedAt = obj.optLong("updated_at", 0L)
        )
    }

    private fun parseDramaArray(array: JSONArray?): List<Drama> {
        if (array == null) return emptyList()
        val list = mutableListOf<Drama>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            parseDrama(obj)?.let { list.add(it) }
        }
        return list
    }

    suspend fun getCatalog(category: String, page: Int): CatalogPage {
        val json = getJson("/api/catalog?category=${encodeUrl(category)}&page=$page")
        return CatalogPage(parseDramaArray(json.optJSONArray("results")), json.optBoolean("hasMore", false))
    }

    suspend fun search(keyword: String, page: Int): CatalogPage {
        val json = getJson("/api/search?keyword=${encodeUrl(keyword)}&page=$page")
        return CatalogPage(parseDramaArray(json.optJSONArray("results")), json.optBoolean("hasMore", false))
    }

    suspend fun searchSuggest(keyword: String): List<String> {
        val json = getJson("/api/search/suggest?keyword=${encodeUrl(keyword)}", timeoutSeconds = 8)
        return parseStringArray(json.optJSONArray("results"))
    }

    suspend fun getSearchHistory(): List<String> {
        val text = getJsonArrayText("/api/search-history")
        val array = runCatching { JSONArray(text) }.getOrNull() ?: JSONArray()
        return parseStringArray(array)
    }

    suspend fun updateSearchHistory(action: String, keyword: String = ""): List<String> = runBlockingIo {
        val payload = JSONObject().put("action", action)
        if (action != "clear") payload.put("keyword", keyword)
        val request = Request.Builder()
            .url("$baseUrl/api/search-history")
            .withClientHeaders()
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(body).optString("error") }.getOrNull()
                    .takeUnless { it.isNullOrBlank() }
                throw ApiException(message ?: "请求失败 (${response.code})")
            }
            val array = runCatching { JSONArray(body) }.getOrNull() ?: JSONArray()
            parseStringArray(array)
        }
    }

    private fun parseStringArray(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i).trim()
            if (value.isNotEmpty()) list.add(value)
        }
        return list
    }

    suspend fun getRankingMeta(): RankingMeta {
        val json = getJson("/api/rankings/meta")
        val groups = mutableListOf<RankingGroup>()
        val groupArray = json.optJSONArray("groups") ?: JSONArray()
        for (i in 0 until groupArray.length()) {
            val g = groupArray.optJSONObject(i) ?: continue
            val boards = mutableListOf<RankingBoard>()
            val boardArray = g.optJSONArray("boards") ?: JSONArray()
            for (j in 0 until boardArray.length()) {
                val b = boardArray.optJSONObject(j) ?: continue
                val genders = mutableListOf<GenderOption>()
                val genderArray = b.optJSONArray("genders") ?: JSONArray()
                for (k in 0 until genderArray.length()) {
                    val gender = genderArray.optJSONObject(k) ?: continue
                    genders.add(GenderOption(gender.optString("id"), gender.optString("label")))
                }
                boards.add(RankingBoard(b.optString("id"), b.optString("label"), genders))
            }
            groups.add(RankingGroup(g.optString("id"), g.optString("label"), boards))
        }
        return RankingMeta(groups)
    }

    suspend fun getRankings(group: String, board: String, gender: String = "", page: Int = 1): CatalogPage {
        val json = getJson(
            "/api/rankings/list?group=${encodeUrl(group)}&board=${encodeUrl(board)}" +
                "&gender=${encodeUrl(gender)}&page=$page"
        )
        return CatalogPage(parseDramaArray(json.optJSONArray("results")), json.optBoolean("hasMore", false))
    }

    suspend fun getPersonRankings(group: String, board: String, gender: String = "", page: Int = 1): PersonPage {
        val json = getJson(
            "/api/rankings/list?group=${encodeUrl(group)}&board=${encodeUrl(board)}" +
                "&gender=${encodeUrl(gender)}&page=$page"
        )
        val people = mutableListOf<RankPerson>()
        val array = json.optJSONArray("actors") ?: JSONArray()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("actor_id").ifBlank { obj.optString("character_id") }
            val name = obj.optString("name")
            if (name.isBlank()) continue
            val subTitles = mutableListOf<String>()
            val subArray = obj.optJSONArray("sub_titles")
            if (subArray != null) {
                for (j in 0 until subArray.length()) {
                    val text = subArray.optString(j)
                    if (text.isNotBlank()) subTitles.add(text)
                }
            }
            people.add(
                RankPerson(
                    actorId = id,
                    name = name,
                    avatar = obj.optString("avatar"),
                    rank = obj.optInt("rank", people.size + 1),
                    score = obj.optString("score"),
                    intro = obj.optString("intro"),
                    subTitles = subTitles,
                    kind = obj.optString("kind").ifBlank { "actor" }
                )
            )
        }
        return PersonPage(people, json.optBoolean("hasMore", false))
    }

    suspend fun getPersonWorks(person: RankPerson): List<Drama> {
        val path = if (person.kind == "character") {
            "/api/characters/${encodeUrl(person.actorId)}/works"
        } else {
            "/api/actors/${encodeUrl(person.actorId)}/works?count=40&offset=0"
        }
        val json = getJson(path, timeoutSeconds = 30)
        return parseDramaArray(json.optJSONArray("works"))
    }

    suspend fun getFilterPage(genre: String = "short_play", page: Int = 1): FilterPage =
        getFilterPage(mapOf("genre" to listOf(genre)), page)

    suspend fun getFilterPage(filters: Map<String, List<String>>, page: Int = 1): FilterPage {
        val parts = mutableListOf("page=$page")
        for ((key, values) in filters) {
            for (value in values) {
                if (value.isNotBlank()) parts.add("${encodeUrl(key)}=${encodeUrl(value)}")
            }
        }
        val json = getJson("/api/filters/list?${parts.joinToString("&")}")
        val rows = mutableListOf<SelectorRow>()
        val rowArray = json.optJSONArray("selectorRows") ?: JSONArray()
        for (i in 0 until rowArray.length()) {
            val row = rowArray.optJSONObject(i) ?: continue
            val items = mutableListOf<SelectorItem>()
            val itemArray = row.optJSONArray("items") ?: JSONArray()
            for (j in 0 until itemArray.length()) {
                val item = itemArray.optJSONObject(j) ?: continue
                items.add(SelectorItem(item.optString("id"), item.optString("label")))
            }
            rows.add(SelectorRow(row.optString("type"), row.optString("label"), items))
        }
        return FilterPage(
            results = parseDramaArray(json.optJSONArray("results")),
            hasMore = json.optBoolean("hasMore", false),
            rows = rows
        )
    }

    suspend fun getSeriesDetail(seriesId: String, initial: Drama? = null): SeriesDetail {
        val json = getJson("/api/series/$seriesId")
        val episodes = mutableListOf<Episode>()
        val episodeArray = json.optJSONArray("episodes") ?: JSONArray()
        for (i in 0 until episodeArray.length()) {
            val ep = episodeArray.optJSONObject(i) ?: continue
            val vid = ep.optString("vid")
            if (vid.isBlank()) continue
            val index = ep.optInt("vid_index", i + 1).let { if (it > 0) it else i + 1 }
            episodes.add(Episode(vid = vid, index = index, title = ep.optString("title").ifBlank { "第${index}集" }))
        }
        episodes.sortBy { it.index }
        val progress = json.optJSONObject("saved_progress")
        val watchedSet = mutableSetOf<Int>()
        progress?.optJSONArray("watched_indexes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val value = arr.optInt(i, 0)
                if (value > 0) watchedSet.add(value)
            }
        }
        val social = json.optJSONObject("social_info")
        val likeCount = optLongFlexible(social?.opt("like_count") ?: json.opt("like_count"))
        val favoriteCount = optLongFlexible(social?.opt("favorite_count") ?: json.opt("favorite_count"))
        return SeriesDetail(
            seriesId = json.optString("series_id").ifBlank { seriesId },
            title = json.optString("series_title").ifBlank { initial?.title.orEmpty() },
            cover = json.optString("cover").ifBlank { initial?.cover.orEmpty() },
            intro = json.optString("intro").ifBlank { json.optString("description").ifBlank { initial?.description.orEmpty() } },
            total = json.optInt("total", 0).let { if (it > 0) it else episodes.size },
            tags = parseTags(json).ifEmpty { initial?.tags.orEmpty() },
            badge = optNullableString(json, "official_badge") ?: initial?.badge,
            badgeColor = optNullableString(json, "official_badge_color") ?: initial?.badgeColor,
            episodes = episodes,
            savedEpisodeIndex = progress?.optInt("episode_index", 0) ?: 0,
            savedPositionSec = progress?.optDouble("position_sec", 0.0) ?: 0.0,
            savedWatchedIndexes = watchedSet,
            likeCount = likeCount,
            favoriteCount = favoriteCount
        )
    }

    suspend fun getRelatedSeasons(seriesId: String): List<RelatedSeason> {
        val json = getJson("/api/series/${encodeUrl(seriesId)}/related")
        val array = json.optJSONArray("results") ?: return emptyList()
        val list = mutableListOf<RelatedSeason>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("series_id")
            val title = obj.optString("series_title")
            if (id.isBlank() || title.isBlank()) continue
            val total = obj.optInt("total", 0).let { if (it > 0) it else obj.optInt("episode_count", 0) }
            list.add(
                RelatedSeason(
                    seriesId = id,
                    title = title,
                    cover = obj.optString("cover"),
                    episodeCount = total,
                    seasonIndex = obj.optInt("season_index", 0),
                    seasonLabel = obj.optString("season_label"),
                    upcoming = obj.optBoolean("upcoming", false)
                )
            )
        }
        return list
    }

    suspend fun saveProgress(
        seriesId: String,
        seriesTitle: String,
        cover: String,
        episodeIndex: Int,
        vid: String,
        positionSec: Double,
        durationSec: Double,
        episodeCount: Int = 0,
        watchedIndexes: Collection<Int>? = null
    ): Boolean = runBlockingIo {
        val payload = JSONObject()
            .put("series_id", seriesId)
            .put("series_title", seriesTitle)
            .put("cover", cover)
            .put("episode_index", episodeIndex)
            .put("vid", vid)
            .put("position_sec", positionSec.coerceAtLeast(0.0))
            .put("duration_sec", durationSec.coerceAtLeast(0.0))
            .put("episode_count", episodeCount.coerceAtLeast(0))
        if (watchedIndexes != null) {
            val arr = JSONArray()
            watchedIndexes.filter { it > 0 }.distinct().sorted().forEach { arr.put(it) }
            payload.put("watched_indexes", arr)
        }
        val bodyText = payload.toString()
        val request = Request.Builder()
            .url("$baseUrl/api/progress")
            .withClientHeaders()
            .header("Content-Type", "application/json")
            .post(bodyText.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            response.isSuccessful
        }
    }

    suspend fun getHistory(): List<Drama> {
        val text = getJsonArrayText("/api/history")
        return parseDramaArray(JSONArray(text))
    }

    suspend fun reportPresence(
        seriesId: String,
        seriesTitle: String,
        episodeIndex: Int,
        episodeCount: Int,
        playing: Boolean
    ) {
        runCatching {
            postJson(
                "/api/presence",
                JSONObject()
                    .put("series_id", seriesId)
                    .put("series_title", seriesTitle)
                    .put("episode_index", episodeIndex)
                    .put("episode_count", episodeCount)
                    .put("playing", playing),
                timeoutSeconds = 6
            )
        }
    }

    suspend fun getFavorites(): List<Drama> {
        val text = getJsonArrayText("/api/favorites")
        return parseDramaArray(JSONArray(text))
    }

    private suspend fun getJsonArrayText(path: String): String = runBlockingIo {
        val request = Request.Builder().url(baseUrl + path).withClientHeaders().get().build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw ApiException("请求失败 (${response.code})")
            body.ifBlank { "[]" }
        }
    }

    private fun encodeUrl(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")
}

internal suspend fun resolveNextSeasonDetail(current: SeriesDetail): SeriesDetail? {
    val related = runCatching { ApiClient.getRelatedSeasons(current.seriesId) }.getOrDefault(emptyList())
    val next = findNextSeason(current.title, related, current.seriesId) ?: return null
    return runCatching { ApiClient.getSeriesDetail(next.seriesId) }.getOrNull()
}

internal fun findNextSeason(currentTitle: String, related: List<RelatedSeason>, currentId: String = ""): RelatedSeason? {
    val currentSeason = parseSeasonInfo(currentTitle).seasonNum.coerceAtLeast(1)
    val target = currentSeason + 1
    val seasonTag = Regex("^第\\s*([0-9零〇一二两三四五六七八九十百]+)\\s*季$")
    val candidates = related.filter { item ->
        if (item.upcoming || item.seriesId.isBlank() || item.title.isBlank()) return@filter false
        if (currentId.isNotBlank() && item.seriesId == currentId) return@filter false
        val label = item.seasonLabel.trim()
        // 同IP等相关作品不是同一部剧的不同季，直接排除
        if (label.contains("同IP", ignoreCase = true)) return@filter false
        val tagSeason = seasonTag.find(label)?.let { parseChineseNumber(it.groupValues[1]) }
        val rawSeason = if (item.seasonIndex > 0) item.seasonIndex else 0
        if (tagSeason != null && rawSeason > 0 && tagSeason != rawSeason) return@filter false
        val seasonNum = tagSeason ?: rawSeason
        if (seasonNum <= 0) return@filter false
        seasonNum == target
    }
    return candidates.singleOrNull()
}

private data class SeasonInfo(
    val baseTitle: String,
    val seasonNum: Int,
    val seasonLabel: String,
    val isExplicit: Boolean
)

private val CHINESE_NUMS = mapOf(
    '零' to 0, '〇' to 0,
    '一' to 1, '壹' to 1,
    '二' to 2, '两' to 2, '兩' to 2, '贰' to 2, '貳' to 2,
    '三' to 3, '叁' to 3, '參' to 3,
    '四' to 4, '肆' to 4,
    '五' to 5, '伍' to 5,
    '六' to 6, '陆' to 6, '陸' to 6,
    '七' to 7, '柒' to 7,
    '八' to 8, '捌' to 8,
    '九' to 9, '玖' to 9,
    '十' to 10, '拾' to 10
)

private val ROMAN_NUMS = mapOf(
    "I" to 1, "II" to 2, "III" to 3, "IV" to 4, "V" to 5,
    "VI" to 6, "VII" to 7, "VIII" to 8, "IX" to 9, "X" to 10
)

private fun isChineseTen(ch: Char): Boolean = ch == '十' || ch == '拾'

private fun parseChineseNumber(raw: String?): Int? {
    if (raw.isNullOrEmpty()) return null
    val str = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC).trim()
    if (str.isEmpty()) return null
    if (Regex("^\\d+$").matches(str)) return str.toIntOrNull()
    val upper = str.uppercase()
    ROMAN_NUMS[upper]?.let { return it }
    if (str == "一百" || str == "壹百") return 100
    if (str.length == 1) CHINESE_NUMS[str[0]]?.let { return it }
    if (str.length == 2) {
        if (isChineseTen(str[0])) {
            val ones = CHINESE_NUMS[str[1]]
            if (ones != null && ones > 0 && ones < 10) return 10 + ones
            return null
        }
        if (isChineseTen(str[1])) {
            val tens = CHINESE_NUMS[str[0]]
            if (tens != null && tens > 0 && tens < 10) return tens * 10
            return null
        }
    }
    if (str.length == 3 && isChineseTen(str[1])) {
        val tens = CHINESE_NUMS[str[0]]
        val ones = CHINESE_NUMS[str[2]]
        if (tens != null && tens > 0 && tens < 10 && ones != null && ones > 0 && ones < 10) {
            return tens * 10 + ones
        }
        return null
    }
    return null
}

private val BASE_TITLE_TRIM_RE = Regex("""^[\s:：·_—–\-~～、,，.。]+|[\s:：·_—–\-~～、,，.。]+$""")

private fun cleanBaseTitle(raw: String?): String {
    if (raw.isNullOrEmpty()) return ""
    var text = raw.trim()
    if (text.length >= 2 && text.startsWith("《") && text.endsWith("》") && !text.substring(1, text.length - 1).contains("》")) {
        text = text.substring(1, text.length - 1).trim()
    }
    return text.replace(BASE_TITLE_TRIM_RE, "").trim()
}

private const val CN_NUM_CHARS = "0-9０-９零〇一二两兩三四五六七八九十百壹贰貳叁參肆伍陆陸柒捌玖拾"
private val BRACKET_WRAPPER_RE = Regex("""^\s*[（(【\[［〔][^）)】\]］〕]+[）)】\]］〕]\s*$""")

private val TIER1_SUFFIX_RE = Regex("""[（(【\[［〔\s:：·_—–\-~～、之]*第\s*([$CN_NUM_CHARS]+)\s*(?:季|部|期|辑)[）)】\]］〕\s]*$""", RegexOption.IGNORE_CASE)
private val TIER1_PREFIX_BRACKET_RE = Regex("""^\s*[（(【\[［〔]\s*第\s*([$CN_NUM_CHARS]+)\s*(?:季|部|期|辑)\s*[）)】\]］〕][\s:：·_—–\-~～、之]*""", RegexOption.IGNORE_CASE)
private val TIER1_PREFIX_RE = Regex("""^\s*第\s*([$CN_NUM_CHARS]+)\s*(?:季(?!度)|部(?![队长门落分署属下位件])|期(?![间末中初限望待刊货])|辑)[\s:：·_—–\-~～、之]*""", RegexOption.IGNORE_CASE)

private val TIER2_SUFFIX_RE = Regex("""[（(【\[［〔\s:：·_—–\-]*(?<![a-zA-Z])(?:Season|S)\s*([0-9０-９]+)[）)】\]］〕\s]*$""", RegexOption.IGNORE_CASE)
private val TIER2_PREFIX_BRACKET_RE = Regex("""^\s*[（(【\[［〔]\s*(?:Season|S)\s*([0-9０-９]+)\s*[）)】\]］〕][\s:：·_—–\-~～、之]*""", RegexOption.IGNORE_CASE)
private val TIER2_PREFIX_RE = Regex("""^\s*(?:Season|S)\s*([0-9０-９]+)(?![a-zA-Z0-9０-９])[\s:：·_—–\-~～、之]*""", RegexOption.IGNORE_CASE)

private val TIER3_PATTERNS = listOf(
    Regex("""[（(【\[［〔]\s*第?\s*([$CN_NUM_CHARS]+)\s*(?:季|部|期|辑)\s*[）)】\]］〕]""", RegexOption.IGNORE_CASE),
    Regex("""[（(【\[［〔]\s*(?:Season|S)\s*([0-9０-９]+)\s*[）)】\]］〕]""", RegexOption.IGNORE_CASE),
    Regex("""第\s*([$CN_NUM_CHARS]+)\s*(?:季(?!度)|部(?![队长门落分署属下位件])|期(?![间末中初限望待刊货])|辑)""", RegexOption.IGNORE_CASE),
    Regex("""(?<![a-zA-Z])(?:Season|S)\s*([0-9０-９]+)(?![a-zA-Z0-9０-９])""", RegexOption.IGNORE_CASE)
)

private val TIER4_SUFFIX_RE = Regex("""[（(【\[［〔\s:：·_—–\-~～、]*([$CN_NUM_CHARS]+)\s*(?:季|部|期|辑)[）)】\]］〕\s]*$""", RegexOption.IGNORE_CASE)
private val TIER4_PREFIX_BRACKET_RE = Regex("""^\s*[（(【\[［〔]\s*([$CN_NUM_CHARS]+)\s*(?:季|部|期|辑)\s*[）)】\]］〕][\s:：·_—–\-~～、之]*""", RegexOption.IGNORE_CASE)
private val TIER4_PREFIX_SEP_RE = Regex("""^\s*([$CN_NUM_CHARS]+)\s*(?:季|部|期|辑)[\s:：·_—–\-~～、]+之?""", RegexOption.IGNORE_CASE)
private val TIER4_PREFIX_ARABIC_RE = Regex("""^\s*([1-9１-９][0-9０-９]?)\s*季(?!度)[\s:：·_—–\-~～、之]*""", RegexOption.IGNORE_CASE)

private val TIER5_BRACKET_RE = Regex("""[（(【\[［〔]\s*([${CN_NUM_CHARS}ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ]+)\s*[）)】\]］〕]\s*$""")
private val TIER5_UNICODE_ROMAN_RE = Regex("""[\s:：·_—–\-]*([ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ])\s*$""")
private val TIER5_ASCII_ROMAN_RE = Regex("""(?<![a-zA-Z0-9])[\s:：·_—–\-]*(II|III|IV|VI|VII|VIII|IX)\s*$""")
private val TIER5_BARE_DIGIT_RE = Regex("""(?<![a-zA-Z0-9０-９.。])[\s:：·_—–\-]*([1-9１-９])\s*$""")
private val TIER5_MID_DIGIT_RE = Regex("""^(.{2,}?)(?<![a-zA-Z0-9０-９.。])[\s]*([1-9１-９])\s*[:：·—–\-]\s*(.+)$""")

private fun makeSeasonResult(base: String, num: Int?): SeasonInfo? {
    if (num != null && num > 0 && num <= 100 && base.isNotEmpty()) {
        return SeasonInfo(baseTitle = base, seasonNum = num, seasonLabel = "第${num}季", isExplicit = true)
    }
    return null
}

private fun parseSeasonInfo(rawTitle: String?): SeasonInfo {
    if (rawTitle.isNullOrBlank()) return SeasonInfo("", 1, "第1季", false)
    val title = rawTitle.trim()

    TIER1_SUFFIX_RE.find(title)?.let { match ->
        makeSeasonResult(cleanBaseTitle(title.substring(0, match.range.first)), parseChineseNumber(match.groupValues[1]))?.let { return it }
    }
    for (re in listOf(TIER1_PREFIX_BRACKET_RE, TIER1_PREFIX_RE)) {
        re.find(title)?.let { match ->
            makeSeasonResult(cleanBaseTitle(title.substring(match.range.last + 1)), parseChineseNumber(match.groupValues[1]))?.let { return it }
        }
    }

    TIER2_SUFFIX_RE.find(title)?.let { match ->
        makeSeasonResult(cleanBaseTitle(title.substring(0, match.range.first)), parseChineseNumber(match.groupValues[1]))?.let { return it }
    }
    for (re in listOf(TIER2_PREFIX_BRACKET_RE, TIER2_PREFIX_RE)) {
        re.find(title)?.let { match ->
            makeSeasonResult(cleanBaseTitle(title.substring(match.range.last + 1)), parseChineseNumber(match.groupValues[1]))?.let { return it }
        }
    }

    for (re in TIER3_PATTERNS) {
        re.find(title)?.let { match ->
            val num = parseChineseNumber(match.groupValues[1])
            val before = title.substring(0, match.range.first)
            val after = title.substring(match.range.last + 1)
            val beforeClean = cleanBaseTitle(before.replace(Regex("之+$"), ""))
            val afterClean = cleanBaseTitle(after.replace(Regex("^之+"), ""))
            val base = if (BRACKET_WRAPPER_RE.matches(before) && afterClean.isNotEmpty()) afterClean else beforeClean.ifEmpty { afterClean }
            makeSeasonResult(base, num)?.let { return it }
        }
    }

    TIER4_SUFFIX_RE.find(title)?.let { match ->
        val rawBefore = title.substring(0, match.range.first)
        if (!Regex("""第\s*$""").containsMatchIn(rawBefore)) {
            makeSeasonResult(cleanBaseTitle(rawBefore), parseChineseNumber(match.groupValues[1]))?.let { return it }
        }
    }
    for (re in listOf(TIER4_PREFIX_BRACKET_RE, TIER4_PREFIX_SEP_RE, TIER4_PREFIX_ARABIC_RE)) {
        re.find(title)?.let { match ->
            makeSeasonResult(cleanBaseTitle(title.substring(match.range.last + 1)), parseChineseNumber(match.groupValues[1]))?.let { return it }
        }
    }

    TIER5_BRACKET_RE.find(title)?.let { match ->
        if (!Regex("^[0０]").containsMatchIn(match.groupValues[1])) {
            val num = parseChineseNumber(match.groupValues[1])
            if (num != null && num >= 1 && num <= 99) {
                makeSeasonResult(cleanBaseTitle(title.substring(0, match.range.first)), num)?.let { return it }
            }
        }
    }
    for (re in listOf(TIER5_UNICODE_ROMAN_RE, TIER5_ASCII_ROMAN_RE, TIER5_BARE_DIGIT_RE)) {
        re.find(title)?.let { match ->
            val base = cleanBaseTitle(title.substring(0, match.range.first))
            if (base.length >= 2) {
                makeSeasonResult(base, parseChineseNumber(match.groupValues[1]))?.let { return it }
            }
        }
    }
    TIER5_MID_DIGIT_RE.find(title)?.let { match ->
        val base = cleanBaseTitle(match.groupValues[1])
        if (base.length >= 2) {
            makeSeasonResult(base, parseChineseNumber(match.groupValues[2]))?.let { return it }
        }
    }

    val cleaned = cleanBaseTitle(title).ifEmpty { title }
    return SeasonInfo(cleaned, 1, "第1季", false)
}

private fun normalizeBaseTitle(title: String?): String {
    if (title.isNullOrEmpty()) return ""
    return java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFKC)
        .trim()
        .lowercase()
        .replace(Regex("[《》]"), "")
        .replace(Regex("[—–]"), "-")
        .replace(Regex("[：:]"), ":")
        .replace(Regex("[，,]"), ",")
        .replace(Regex("[！!]"), "!")
        .replace(Regex("[？?]"), "")
        .replace(Regex("[“”\"']"), "")
        .replace(Regex("\\s+"), "")
}
