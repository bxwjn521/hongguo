package com.xiaobu.hongguo.tv

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.hongguotv.core.AppCommentPages
import com.hongguotv.core.CatalogPage as CoreCatalogPage
import com.hongguotv.core.DiscoveryCursor
import com.hongguotv.core.DiscoverySelection
import com.hongguotv.core.DramaCategory
import com.hongguotv.core.PhoneLogin
import com.hongguotv.core.PlaybackDeviceSession
import com.hongguotv.core.RankPersonItem as CoreRankPersonItem
import com.hongguotv.core.RankingMeta as CoreRankingMeta
import com.hongguotv.core.RecommendationCursor
import com.hongguotv.core.RecommendationFeed
import com.hongguotv.core.Series as CoreSeries
import com.hongguotv.core.TimedComments
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
    val updatedAt: Long = 0L,
    val publishAt: Long = 0L,
    val reservationItemId: String = ""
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
    val kind: String,
    val userId: String = "",
)

data class PersonPage(val people: List<RankPerson>, val hasMore: Boolean)

data class RelatedSeason(
    val seriesId: String,
    val title: String,
    val cover: String,
    val episodeCount: Int,
    val seasonIndex: Int,
    val seasonLabel: String,
    val upcoming: Boolean,
    val reservedCountText: String = "",
    val isSameSeries: Boolean = false
)

data class RelatedSeasonResult(
    val currentSeasonIndex: Int = 0,
    val currentSeasonLabel: String = "",
    val items: List<RelatedSeason> = emptyList()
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
    @Volatile
    private var lastCloudUploadAt: Long = 0L
    @Volatile
    private var lastOpenHistoryKey: String = ""
    @Volatile
    private var lastOpenHistoryAt: Long = 0L
    private val watchedExecutor = Executors.newSingleThreadExecutor()
    private val watchedPending = AtomicBoolean(false)
    private class TvFeedSlot {
        var cursor: RecommendationCursor = RecommendationCursor()
        var nextPage: Int = 1
        var lastPage: Int = 0
        var lastResult: CoreCatalogPage? = null
        var feed: RecommendationFeed? = null
        var accountKey: String = ""
    }
    private val feedLock = Any()
    private val feedSlots = mutableMapOf<String, TvFeedSlot>()
    private val filterLock = Any()
    private val filterCursors = mutableMapOf<String, DiscoveryCursor?>()

    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun setDeviceId(id: String) {
        deviceId = id.trim()
    }

    fun setDeviceName(name: String) {
        deviceName = name.trim()
    }

    fun setAccountToken(token: String) {
        // TV 已改为直连红果账号，不再使用 NAS 账号 token；保留方法兼容旧调用。
        accountToken = token.trim()
    }

    fun setAccountNickname(nickname: String) {
        accountNickname = nickname.trim()
    }

    /** 登录、退出或切换账号后，丢弃旧的推荐流游标与账号会话。 */
    fun resetFeeds() {
        synchronized(feedLock) { feedSlots.clear() }
        TvLocalStore.clearAllFeedSlots()
    }

    private fun currentFeedAccountKey(): String =
        TVAccountManager.currentCredentials()?.cookie.orEmpty()

    fun hasAccountToken(): Boolean = TVAccountManager.signedIn

    private fun okhttp3.Request.Builder.withClientHeaders(): okhttp3.Request.Builder {
        if (deviceId.isNotBlank()) header("X-Device-Id", deviceId)
        if (deviceName.isNotBlank()) header("X-Device-Name", encodeUrl(deviceName))
        header("X-Client-Type", "android")
        if (accountNickname.isNotBlank()) header("X-User-Nickname", encodeUrl(accountNickname))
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
        if (TVAccountManager.signedIn) scheduleWatchedSync()
    }

    /** 已看集合仍然同步到 NAS（按红果用户 ID 自动建配置），历史记录不经过 NAS。 */
    fun scheduleWatchedSync() {
        val url = baseUrl
        if (url.isBlank()) return
        val profile = TVAccountManager.profile ?: return
        val userId = profile.id.trim()
        if (userId.isBlank()) return
        if (!watchedPending.compareAndSet(false, true)) return
        watchedExecutor.execute {
            try {
                val seriesJson = JSONObject()
                TvLocalStore.snapshotWatchedForUser(userId).forEach { (sid, indexes) ->
                    val arr = JSONArray()
                    indexes.forEach { arr.put(it) }
                    seriesJson.put(sid, arr)
                }
                val payload = JSONObject()
                    .put("user_id", userId)
                    .put("nickname", profile.nickname)
                    .put("series", seriesJson)
                val builder = Request.Builder()
                    .url("$url/api/watched/sync")
                    .header("X-Device-Id", deviceId)
                    .header("X-Device-Name", encodeUrl(deviceName))
                    .header("X-Client-Type", "android")
                    .header("Content-Type", "application/json; charset=utf-8")
                if (profile.nickname.isNotBlank()) builder.header("X-User-Nickname", encodeUrl(profile.nickname))
                val request = builder.post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val text = response.body?.string().orEmpty()
                    val json = runCatching { JSONObject(text) }.getOrNull() ?: return@use
                    if (!json.optBoolean("success", false)) return@use
                    if (json.optString("user_id").trim().let { it.isNotBlank() && it != userId }) return@use
                    val remoteObj = json.optJSONObject("series") ?: return@use
                    val remote = mutableMapOf<String, List<Int>>()
                    val keys = remoteObj.keys()
                    while (keys.hasNext()) {
                        val sid = keys.next()
                        val arr = remoteObj.optJSONArray(sid) ?: continue
                        val list = mutableListOf<Int>()
                        for (i in 0 until arr.length()) {
                            val v = arr.optInt(i, 0)
                            if (v > 0) list.add(v)
                        }
                        if (list.isNotEmpty()) remote[sid] = list
                    }
                    TvLocalStore.mergeWatchedForUser(userId, remote)
                }
            } catch (_: Exception) {
            } finally {
                watchedPending.set(false)
            }
        }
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

    private fun parseCoreImages(obj: JSONObject): List<CommentImage> {
        val arr = obj.optJSONArray("images") ?: return emptyList()
        val list = mutableListOf<CommentImage>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isNotBlank()) list.add(CommentImage(url, o.optInt("width", 0), o.optInt("height", 0)))
        }
        return list
    }

    private fun parseCoreComment(obj: JSONObject): CommentItem? {
        val content = obj.optString("content").trim()
        val images = parseCoreImages(obj)
        if (content.isBlank() && images.isEmpty()) return null
        val previews = mutableListOf<CommentItem>()
        obj.optJSONArray("previewReplies")?.let { arr ->
            for (i in 0 until minOf(arr.length(), 3)) {
                arr.optJSONObject(i)?.let(::parseCoreComment)?.let { previews.add(it) }
            }
        }
        return CommentItem(
            commentId = obj.optString("id"),
            author = obj.optString("author").ifBlank { "红果用户" },
            avatar = obj.optString("avatar"),
            content = content,
            images = images,
            createdAt = obj.optLong("created", 0L),
            likes = obj.optLong("likes", 0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            replyCount = obj.optLong("replyCount", 0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            replyToUser = obj.optString("replyToUser"),
            isAiBot = obj.optBoolean("isAiBot", false),
            liked = obj.optBoolean("liked", false),
            previewReplies = previews,
        )
    }

    private fun parseCoreCommentPage(json: JSONObject): CommentPage {
        val items = mutableListOf<CommentItem>()
        json.optJSONArray("items")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(::parseCoreComment)?.let { items.add(it) }
            }
        }
        return CommentPage(
            items = items,
            nextCursor = json.optString("nextCursor"),
            hasMore = json.optBoolean("hasMore", false),
            total = json.optInt("total", items.size),
        )
    }

    suspend fun getComments(seriesId: String, vid: String, cursor: String = "", limit: Int = 30): CommentPage = runBlockingIo {
        val json = AppCommentPages().read(seriesId, vid, cursor, false, TVAccountManager.currentCredentials())
        parseCoreCommentPage(json)
    }

    suspend fun getCommentReplies(
        seriesId: String,
        vid: String,
        commentId: String,
        cursor: String = "",
        limit: Int = 20
    ): CommentPage = runBlockingIo {
        val json = AppCommentPages().readReplies(seriesId, vid, commentId, cursor, false, TVAccountManager.currentCredentials())
        parseCoreCommentPage(json)
    }

    suspend fun getDanmaku(seriesId: String, vid: String, durationMs: Long = 0L): DanmakuResult = runBlockingIo {
        val duration = durationMs.takeIf { it in 1..86_400_000L } ?: 3_600_000L
        val all = linkedMapOf<String, DanmakuItem>()
        var start = 0L
        var guard = 0
        while (guard++ < 20) {
            val result = TimedComments(TvCore.repository.http).read(seriesId, vid, start, duration, "")
            val arr = result.optJSONArray("items") ?: break
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val text = o.optString("text").trim()
                val timeMs = o.optLong("timeMS", -1L)
                if (text.isBlank() || timeMs < 0L) continue
                val key = o.optString("id").ifBlank { "$timeMs|$text" }
                all[key] = DanmakuItem(time = timeMs / 1000.0, text = text)
            }
            val next = result.optLong("nextMS", 0L)
            val hasMore = result.optBoolean("hasMore", false)
            if (!hasMore || next <= start || next >= duration) break
            start = next
        }
        DanmakuResult(success = true, items = all.values.sortedBy { it.time }, notice = "")
    }

    suspend fun getPrefetchNext(): Int = 2

    suspend fun prefetchHome(vids: List<String>, quality: String = "auto", hevc: Boolean = true) {
        // TV 直连红果播放，预取由核心播放器按需完成，无 NAS 预取接口。
    }

    fun cancelHomeFlowPrefetch() {
    }

    suspend fun prefetchMedia(vid: String, quality: String = "auto", hevc: Boolean = true) {
        if (!vid.matches(Regex("[0-9]{1,30}"))) return
        withContext(Dispatchers.IO) {
            runCatching { TvPlayback.preload(vid, quality) }
        }
    }

    suspend fun prefetchEpisode(vid: String, quality: String = "auto", hevc: Boolean = true) {
        prefetchMedia(vid, quality, hevc)
    }

    fun avatarProxyUrl(avatar: String): String {
        // 头像直接使用红果返回的地址，不再依赖 NAS 代理。
        return avatar.trim()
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
        val info = TVAccountManager.accountInfo()
        return (TVAccountManager.signedIn && info != null) to info
    }

    suspend fun startQrLogin(): QrLoginStart = runBlockingIo {
        val session = TVAccountManager.startQrLogin()
        QrLoginStart(
            loginId = session.loginId,
            image = "data:image/png;base64," + android.util.Base64.encodeToString(session.image, android.util.Base64.NO_WRAP),
            expiresIn = session.expiresIn,
        )
    }

    suspend fun pollQrLogin(loginId: String): QrLoginPoll = runBlockingIo {
        val poll = TVAccountManager.pollQrLogin(loginId)
        when (poll.status) {
            "error" -> throw ApiException(poll.error.ifBlank { "扫码登录失败，请重试" })
            "signed-in" -> QrLoginPoll(status = "signed-in", token = poll.account?.id.orEmpty(), account = poll.account)
            else -> QrLoginPoll(status = poll.status)
        }
    }

    suspend fun cancelLogin(loginId: String): Boolean = runBlockingIo {
        TVAccountManager.cancelQrLogin()
        true
    }

    suspend fun logoutAccount(): Boolean = runBlockingIo {
        TVAccountManager.logout()
        true
    }

    suspend fun sendSmsCode(mobile: String): PhoneLogin.Sent = runBlockingIo {
        TVAccountManager.sendSmsCode(mobile)
    }

    suspend fun verifySmsLogin(code: String): AccountInfo = runBlockingIo {
        val p = TVAccountManager.verifySmsLogin(code)
        AccountInfo(id = p.id, nickname = p.nickname.ifBlank { "红果用户" }, avatar = p.avatar)
    }

    private fun parseCoreTags(raw: String): List<String> =
        raw.split('·', ',', '，', '/')
            .map { it.trim() }
            .filter { it.isNotBlank() }

    private fun coreEpisodeCount(badge: String): Int =
        Regex("(?:全|共)\\s*(\\d+)\\s*集").find(badge)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun coreSeriesToDrama(s: CoreSeries, updatedAt: Long = 0L): Drama {
        val local = TvLocalStore.historyFor(s.id)
        return Drama(
            seriesId = s.id,
            title = s.title,
            cover = s.cover,
            episodeCount = coreEpisodeCount(s.badge),
            description = s.description,
            tags = parseCoreTags(s.tags),
            badge = s.officialBadge.trim().takeIf { it.isNotBlank() },
            badgeColor = null,
            watchedIndex = local?.episodeIndex ?: 0,
            updatedAt = updatedAt.takeIf { it > 0L } ?: (local?.updatedAt ?: 0L),
        )
    }

    private fun corePersonToTv(item: CoreRankPersonItem): RankPerson =
        RankPerson(
            actorId = item.actorId,
            name = item.name,
            avatar = item.avatar,
            rank = item.rank,
            score = item.score,
            intro = item.intro,
            subTitles = item.subTitles,
            kind = item.kind,
            userId = item.userId,
        )

    private fun coreCatalogToTv(page: CoreCatalogPage): CatalogPage =
        CatalogPage(page.items.map { coreSeriesToDrama(it) }, page.hasMore)

    suspend fun getAccountFavorites(): List<Drama> = runBlockingIo {
        if (!TVAccountManager.signedIn) throw ApiException("请先登录红果账号")
        TVAccountManager.favorites().map { coreSeriesToDrama(it.series, it.collectedAt) }
    }

    suspend fun getAccountHistory(): List<Drama> {
        if (!TVAccountManager.signedIn) return emptyList()
        val hist = TVAccountManager.refreshCloudHistory(force = true)
        return hist.map { cp ->
            val existing = TvLocalStore.historyFor(cp.series.id)
            Drama(
                seriesId = cp.series.id,
                title = cp.series.title.ifBlank { existing?.title.orEmpty() },
                cover = cp.series.cover.ifBlank { existing?.cover.orEmpty() },
                episodeCount = cp.episodeCount.takeIf { it > 0 } ?: coreEpisodeCount(cp.series.badge),
                description = cp.series.description,
                tags = parseCoreTags(cp.series.tags),
                badge = cp.series.officialBadge.trim().takeIf { it.isNotBlank() },
                badgeColor = null,
                watchedIndex = cp.episodeIndex + 1,
                updatedAt = cp.updatedAt,
            )
        }
    }

    suspend fun syncLocalHistoryToAccount() {
        // 历史已改为 TV 本机存储 + 直连红果云端，不再向 NAS 迁移/同步本机历史。
    }

    suspend fun toggleAccountFavorite(seriesId: String, favorite: Boolean): Boolean = runBlockingIo {
        if (!TVAccountManager.signedIn) throw ApiException("请先登录红果账号")
        TVAccountManager.setFavorite(seriesId, favorite)
        favorite
    }

    suspend fun getAccountLikes(): Set<String> = runBlockingIo {
        if (!TVAccountManager.signedIn) return@runBlockingIo emptySet()
        TVAccountManager.likes()
    }

    suspend fun toggleAccountLike(seriesId: String, liked: Boolean): Boolean = runBlockingIo {
        if (!TVAccountManager.signedIn) throw ApiException("请先登录红果账号")
        TVAccountManager.setSeriesLike(seriesId, liked)
        liked
    }

    suspend fun getReservations(online: Boolean): List<Drama> = runBlockingIo {
        if (!TVAccountManager.signedIn) return@runBlockingIo emptyList()
        TVAccountManager.reservations(online).map {
            coreSeriesToDrama(it.series).copy(
                updatedAt = it.publishAt,
                publishAt = if (it.online) 0L else it.publishAt,
                reservationItemId = if (it.online) it.itemId else "",
            )
        }
    }

    suspend fun toggleReservation(seriesId: String, reserved: Boolean): Boolean = runBlockingIo {
        if (!TVAccountManager.signedIn) throw ApiException("请先登录红果账号")
        TVAccountManager.reserve(seriesId, reserved)
        reserved
    }

    /** 取消已上线预约：使用官方预约列表取消接口，item_id 为预约条目 ID。 */
    suspend fun cancelReservationItem(itemId: String, online: Boolean = true): Boolean = runBlockingIo {
        if (!TVAccountManager.signedIn) throw ApiException("请先登录红果账号")
        TVAccountManager.cancelReservations(listOf(itemId), online)
        true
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

    private fun resetFeedSlot(slot: TvFeedSlot) {
        slot.cursor = RecommendationCursor()
        slot.nextPage = 1
        slot.lastPage = 0
        slot.lastResult = null
        slot.feed = null
    }

    private fun feedSlotScope(accountKey: String): String =
        if (accountKey.isBlank()) "guest" else Integer.toHexString(accountKey.hashCode())

    private fun restoreFeedSlot(slot: TvFeedSlot, category: String, accountKey: String) {
        val saved = TvLocalStore.loadFeedSlot(category, feedSlotScope(accountKey)) ?: return
        val cursor = RecommendationCursor()
        if (cursor.restore(saved.first, saved.second)) {
            slot.cursor = cursor
            slot.nextPage = saved.second.coerceAtLeast(1)
            slot.lastPage = 0
            slot.lastResult = null
            slot.feed = null
            ensureFeedSlot(slot, category)
        }
    }

    private fun persistFeedSlot(slot: TvFeedSlot, category: String, accountKey: String) {
        runCatching {
            TvLocalStore.saveFeedSlot(category, feedSlotScope(accountKey), slot.cursor.snapshot(), slot.nextPage)
        }
    }

    private fun ensureFeedSlot(slot: TvFeedSlot, category: String) {
        if (slot.feed != null) return
        val categoryType = when (category) {
            "real-drama" -> DramaCategory.REAL
            "ai-drama" -> DramaCategory.AI
            "comic-drama" -> DramaCategory.COMIC
            else -> null
        }
        slot.feed = RecommendationFeed(
            http = TvCore.repository.http,
            account = TVAccountManager.currentCredentials(),
            cursor = slot.cursor,
            category = categoryType,
            playbackSession = PlaybackDeviceSession.shared,
        )
    }

    /** 首页自动流卡片稳定展示后上报曝光过滤统计（真实云端行为反馈，失败静默）。 */
    fun reportFlowImpression(category: String, seriesId: String) {
        val safeCategory = when (category) {
            "real-drama", "ai-drama", "recommend" -> category
            else -> return
        }
        val id = seriesId.trim()
        if (!id.matches(Regex("[0-9]{1,24}"))) return
        val slot = synchronized(feedLock) { feedSlots[safeCategory] } ?: return
        val feed: RecommendationFeed
        val impression = synchronized(slot) {
            val taken = slot.cursor.takeImpression(id) ?: return
            if (slot.feed == null) ensureFeedSlot(slot, safeCategory)
            feed = slot.feed ?: return
            taken
        }
        prefetchScope.launch { runCatching { feed.reportImpressions(listOf(impression)) } }
    }

    /** 取指定页（页码为 1 起步）。游标失效或页码回退时重置并从第 1 页补齐，任何情况下不把分页异常抛给界面。 */
    suspend fun getCatalog(category: String, page: Int): CatalogPage = runBlockingIo {
        val safePage = page.coerceIn(1, 100)
        val slot = synchronized(feedLock) { feedSlots.getOrPut(category) { TvFeedSlot() } }
        synchronized(slot) {
            val accountKey = currentFeedAccountKey()
            if (slot.accountKey != accountKey) {
                resetFeedSlot(slot)
                slot.accountKey = accountKey
            }
            // 进程重启后恢复上次持久化的推荐游标，从上次页码继续而不是重新开新会话
            if (slot.feed == null && safePage > 1) {
                restoreFeedSlot(slot, category, accountKey)
            }
            if (safePage <= 1) {
                resetFeedSlot(slot)
            } else if (slot.feed != null && safePage == slot.lastPage && slot.lastResult != null) {
                return@runBlockingIo coreCatalogToTv(slot.lastResult!!)
            } else if (slot.feed != null && safePage != slot.nextPage) {
                resetFeedSlot(slot)
            }
            ensureFeedSlot(slot, category)
            var attempt = 0
            while (true) {
                try {
                    var cursorPage = if (slot.nextPage == 1) 1 else slot.nextPage
                    // 重置后若请求的是后面的页，从第 1 页开始补拉到目标页
                    if (cursorPage == 1 && safePage > 1) cursorPage = 1
                    var result: CoreCatalogPage? = null
                    while (cursorPage <= safePage) {
                        result = slot.feed!!.page(cursorPage)
                        slot.nextPage = cursorPage + 1
                        slot.lastPage = cursorPage
                        slot.lastResult = result
                        cursorPage++
                    }
                    persistFeedSlot(slot, category, accountKey)
                    return@runBlockingIo coreCatalogToTv(result!!)
                } catch (e: Exception) {
                    val msg = e.message.orEmpty()
                    if (attempt++ == 0 && (msg.contains("推荐已刷新") || msg.contains("重新获取") || msg.contains("推荐续页"))) {
                        resetFeedSlot(slot)
                        ensureFeedSlot(slot, category)
                        continue
                    }
                    throw e
                }
            }
            @Suppress("UNREACHABLE_CODE")
            coreCatalogToTv(CoreCatalogPage(emptyList(), false))
        }
    }

    suspend fun search(keyword: String, page: Int): CatalogPage = runBlockingIo {
        coreCatalogToTv(TvCore.repository.searchAll(keyword, page, null))
    }

    suspend fun searchSuggest(keyword: String): List<String> = runBlockingIo {
        TvCore.repository.searchSuggestions(keyword)
    }

    suspend fun getSearchHistory(): List<String> = TvLocalStore.searchHistory()

    suspend fun updateSearchHistory(action: String, keyword: String = ""): List<String> =
        TvLocalStore.updateSearchHistory(action, keyword)

    suspend fun getRankingMeta(): RankingMeta = runBlockingIo {
        val meta: CoreRankingMeta = TvCore.repository.rankingMeta()
        RankingMeta(
            meta.groups.map { g ->
                RankingGroup(
                    id = g.id,
                    label = g.label,
                    boards = g.boards.map { b ->
                        RankingBoard(
                            id = b.id,
                            label = b.label,
                            genders = b.genders.map { GenderOption(it.id, it.label) }
                        )
                    }
                )
            }
        )
    }

    suspend fun getRankings(group: String, board: String, gender: String = "", page: Int = 1): CatalogPage = runBlockingIo {
        val result = TvCore.repository.rankingPage(group, board, gender, page)
        CatalogPage(result.dramas.map { coreSeriesToDrama(it) }, result.hasMore && result.dramas.isNotEmpty())
    }

    suspend fun getPersonRankings(group: String, board: String, gender: String = "", page: Int = 1): PersonPage = runBlockingIo {
        val result = TvCore.repository.rankingPage(group, board, gender, page)
        PersonPage(result.people.map { corePersonToTv(it) }, result.hasMore && result.people.isNotEmpty())
    }

    suspend fun getPersonWorks(person: RankPerson): List<Drama> = runBlockingIo {
        val works = if (person.kind == "character") {
            TvCore.repository.characterWorks(person.userId.ifBlank { person.actorId })
        } else {
            TvCore.repository.actorWorks(person.actorId)
        }
        works.map { coreSeriesToDrama(it) }
    }

    private fun buildDiscoverySelection(filters: Map<String, List<String>>): DiscoverySelection {
        val values = mutableMapOf<String, String>()
        val multi = mutableMapOf<String, List<String>>()
        for ((type, raw) in filters) {
            if (type !in DiscoverySelection.labels) continue
            val valid = raw.map { it.trim() }.filter { it.matches(Regex("[a-zA-Z0-9_-]{1,80}")) }
            if (valid.isEmpty()) continue
            if (type in DiscoverySelection.MULTI_TYPES) multi[type] = valid.take(30)
            else values[type] = valid.first()
        }
        return runCatching { DiscoverySelection(values, multi) }.getOrDefault(DiscoverySelection())
    }

    private fun filterKey(selection: DiscoverySelection): String =
        selection.values.toSortedMap().entries.joinToString(",") { "${it.key}=${it.value}" } + "|" +
            selection.multiValues.toSortedMap().entries.joinToString(",") { (k, list) -> "$k=${list.sorted().joinToString("&")}" }

    suspend fun getFilterPage(genre: String = "short_play", page: Int = 1): FilterPage =
        getFilterPage(if (genre.isBlank()) emptyMap() else mapOf("genre" to listOf(genre)), page)

    suspend fun getFilterPage(filters: Map<String, List<String>>, page: Int = 1): FilterPage = runBlockingIo {
        val selection = buildDiscoverySelection(filters)
        val key = filterKey(selection)
        val result = synchronized(filterLock) {
            val cursor = if (page <= 1) null else filterCursors[key]
            val response = TvCore.repository.filteredDiscovery(selection, cursor)
            filterCursors[key] = response.next
            response
        }
        FilterPage(
            results = result.items.map { coreSeriesToDrama(it) },
            hasMore = result.next != null,
            rows = result.groups.map { g ->
                SelectorRow(
                    type = g.type,
                    label = g.label,
                    items = g.options.map { SelectorItem(it.id, it.label) }
                )
            }
        )
    }

    suspend fun getSeriesDetail(seriesId: String, initial: Drama? = null): SeriesDetail {
        TvSeriesPrefetchCache.take(seriesId)?.let { return it }
        if (TVAccountManager.signedIn) {
            withTimeoutOrNull(2500L) { TVAccountManager.refreshCloudHistory() }
        }
        val core = withContext(Dispatchers.IO) {
            val seed = if (initial != null) {
                CoreSeries(
                    id = seriesId,
                    title = initial.title,
                    cover = initial.cover,
                    description = initial.description,
                    badge = initial.badge.orEmpty(),
                    tags = initial.tags.joinToString(" · "),
                )
            } else CoreSeries(seriesId, "")
            runCatching { TvCore.repository.detail(seed) }.getOrNull()
        } ?: throw ApiException("剧集详情加载失败，请稍后重试")
        val episodes = core.episodes.mapIndexed { i, vid -> Episode(vid = vid, index = i + 1, title = "第${i + 1}集") }
        val localHistory = TvLocalStore.historyFor(seriesId)
        val localWatched = TvLocalStore.watchedFor(seriesId)
        scheduleWatchedSync()
        return SeriesDetail(
            seriesId = seriesId,
            title = core.series.title.ifBlank { initial?.title.orEmpty() },
            cover = core.series.cover.ifBlank { initial?.cover.orEmpty() },
            intro = core.series.description.ifBlank { initial?.description.orEmpty() },
            total = episodes.size.coerceAtLeast(coreEpisodeCount(core.series.badge)),
            tags = parseCoreTags(core.series.tags).ifEmpty { initial?.tags.orEmpty() },
            badge = core.series.officialBadge.trim().ifBlank { initial?.badge.orEmpty().trim() }.takeIf { it.isNotBlank() },
            badgeColor = initial?.badgeColor,
            episodes = episodes,
            savedEpisodeIndex = localHistory?.episodeIndex?.takeIf { it > 0 } ?: 0,
            savedPositionSec = localHistory?.positionSec ?: 0.0,
            savedWatchedIndexes = localWatched,
            likeCount = core.likeCount,
            favoriteCount = core.favoriteCount
        )
    }

    suspend fun getRelatedSeasons(seriesId: String): RelatedSeasonResult = runBlockingIo {
        val info = TvCore.repository.relatedInfo(seriesId)
        RelatedSeasonResult(
            currentSeasonIndex = info.currentSeasonIndex,
            currentSeasonLabel = info.currentSeasonLabel,
            items = info.rows.map { work ->
                RelatedSeason(
                    seriesId = work.series.id,
                    title = work.series.title,
                    cover = work.series.cover,
                    episodeCount = coreEpisodeCount(work.series.badge),
                    seasonIndex = work.seasonIndex,
                    seasonLabel = work.season,
                    upcoming = work.upcoming,
                    reservedCountText = work.reservedCountText,
                    isSameSeries = work.isSameSeries,
                )
            }
        )
    }

    suspend fun getUpcomingPublishAt(seriesId: String): Long = runBlockingIo {
        TvCore.repository.schedulePublishAt(seriesId)
    }

    /**
     * 进入播放页/切换剧集时立即写入并上报一次历史记录（不依赖是否已产生播放进度），
     * 与手机端 recordOpenedHistory 保持一致；首页自动流画布不会调用此方法。
     */
    suspend fun recordOpenedHistory(
        seriesId: String,
        seriesTitle: String,
        cover: String,
        episodeIndex: Int,
        vid: String,
        positionSec: Double = 0.0,
        episodeCount: Int = 0,
        watchedIndexes: Collection<Int>? = null,
    ): Boolean = runBlockingIo {
        if (seriesId.isBlank()) return@runBlockingIo false
        val idx = episodeIndex.coerceAtLeast(1)
        val pos = positionSec.coerceAtLeast(0.0)
        val now = System.currentTimeMillis()
        TvLocalStore.recordHistory(
            seriesId = seriesId,
            title = seriesTitle,
            cover = cover,
            episodeIndex = idx,
            positionSec = pos,
            episodeCount = episodeCount.coerceAtLeast(0),
            updatedAt = now,
        )
        if (watchedIndexes != null) {
            if (TvLocalStore.setWatched(seriesId, watchedIndexes)) scheduleWatchedSync()
        }
        if (!vid.matches(Regex("[0-9]{1,30}"))) return@runBlockingIo true
        val key = "$seriesId:$idx:$pos"
        if (key == lastOpenHistoryKey && now - lastOpenHistoryAt < 1500L) return@runBlockingIo true
        lastOpenHistoryKey = key
        lastOpenHistoryAt = now
        if (TVAccountManager.signedIn) {
            TVAccountManager.uploadProgress(
                seriesId = seriesId,
                seriesTitle = seriesTitle,
                cover = cover,
                vid = vid,
                episodeIndex0 = idx - 1,
                positionMs = (pos * 1000.0).toLong(),
                durationMs = 0L,
                episodeCount = episodeCount.coerceAtLeast(0),
            )
        }
        true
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
        watchedIndexes: Collection<Int>? = null,
        autoFlow: Boolean = false,
    ): Boolean = runBlockingIo {
        // 首页自动流画布（对应手机端 playContext == HOME）不写历史、不上报；只有进入播放页后才记录/上报。
        if (autoFlow) return@runBlockingIo true
        val now = System.currentTimeMillis()
        val idx = episodeIndex.coerceAtLeast(1)
        val pos = positionSec.coerceAtLeast(0.0)
        // 与手机端一致：第一集尚无进度时不写入（打开播放页时已由 recordOpenedHistory 记录）。
        if (pos <= 0.0 && idx <= 1) return@runBlockingIo true
        TvLocalStore.recordHistory(
            seriesId = seriesId,
            title = seriesTitle,
            cover = cover,
            episodeIndex = idx,
            positionSec = pos,
            episodeCount = episodeCount.coerceAtLeast(0),
            updatedAt = now,
        )
        TvLocalStore.recordEpisodeProgress(seriesId, idx, pos, durationSec)
        if (watchedIndexes != null) {
            if (TvLocalStore.setWatched(seriesId, watchedIndexes)) scheduleWatchedSync()
        }
        if (TVAccountManager.signedIn && vid.matches(Regex("[0-9]{1,30}")) && now - lastCloudUploadAt > 10_000L) {
            lastCloudUploadAt = now
            TVAccountManager.uploadProgress(
                seriesId = seriesId,
                seriesTitle = seriesTitle,
                cover = cover,
                vid = vid,
                episodeIndex0 = idx - 1,
                positionMs = (pos * 1000.0).toLong(),
                durationMs = (durationSec.coerceAtLeast(0.0) * 1000.0).toLong(),
                episodeCount = episodeCount.coerceAtLeast(0),
            )
        }
        true
    }

    suspend fun deleteHistory(ids: Collection<String>): Boolean = runBlockingIo {
        TVAccountManager.deleteHistoryBlocking(ids)
    }

    suspend fun getHistory(): List<Drama> =
        TvLocalStore.historyList().map { h ->
            Drama(
                seriesId = h.seriesId,
                title = h.title,
                cover = h.cover,
                episodeCount = h.episodeCount,
                description = "",
                tags = emptyList(),
                badge = null,
                badgeColor = null,
                watchedIndex = h.episodeIndex,
                updatedAt = h.updatedAt,
            )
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

    suspend fun getFavorites(): List<Drama> =
        if (TVAccountManager.signedIn) getAccountFavorites() else emptyList()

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
    val related = runCatching { ApiClient.getRelatedSeasons(current.seriesId) }.getOrNull() ?: return null
    val next = findNextSeason(related, current.seriesId) ?: return null
    return runCatching { ApiClient.getSeriesDetail(next.seriesId) }.getOrNull()
}

// 上一季/下一季/同系列判断完全按官方相关作品接口返回的 tag_info.text、season_index，
// 当前剧季号由相关作品接口同系列其它季反向确认（relatedInfo 已处理），不再用剧名猜。
internal fun findNextSeason(related: RelatedSeasonResult, currentId: String = ""): RelatedSeason? {
    val currentSeason = related.currentSeasonIndex
    if (currentSeason <= 0) return null
    val target = currentSeason + 1
    return related.items.firstOrNull { item ->
        item.isSameSeries && !item.upcoming && item.seriesId.isNotBlank() &&
            (currentId.isBlank() || item.seriesId != currentId) &&
            item.seasonIndex == target
    }
}

internal fun relatedSeasonNumber(item: RelatedSeason): Int {
    if (!item.isSameSeries) return Int.MAX_VALUE
    return item.seasonIndex.takeIf { it > 0 } ?: Int.MAX_VALUE
}

internal fun findUpcomingNextSeason(related: RelatedSeasonResult, currentId: String = ""): RelatedSeason? {
    val currentSeason = related.currentSeasonIndex
    if (currentSeason <= 0) return null
    val candidates = related.items.filter { item ->
        item.isSameSeries && item.upcoming && item.seriesId.isNotBlank() &&
            (currentId.isBlank() || item.seriesId != currentId) &&
            item.seasonIndex > currentSeason
    }
    val next = candidates.minByOrNull { it.seasonIndex } ?: return null
    val hasOnline = related.items.any { item ->
        item.isSameSeries && !item.upcoming && item.seriesId.isNotBlank() &&
            (currentId.isBlank() || item.seriesId != currentId) &&
            item.seasonIndex == next.seasonIndex
    }
    return if (hasOnline) null else next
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
