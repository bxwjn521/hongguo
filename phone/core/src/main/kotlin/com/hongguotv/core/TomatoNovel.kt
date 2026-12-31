// SPDX-License-Identifier: GPL-3.0-only
// 番茄小说（番茄账号 / 原著）客户端：账号资料、短剧原著映射、目录、正文、书架、消息。
package com.hongguotv.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

class TomatoNovelException(message: String, val code: Int? = null) : IOException(message)

data class TomatoProfile(
    val userId: String,
    val nickname: String = "",
    val avatar: String = "",
)

data class TomatoShelfEntry(val bookId: String, val addShelfTime: Long = 0L)

data class TomatoBook(
    val id: String,
    val title: String,
    val author: String = "",
    val cover: String = "",
    val abstract: String = "",
    val chapterCount: Int = 0,
    val firstChapterId: String = "",
    val tags: String = "",
    val creationStatus: String = "",
    val updateStatus: String = "",
    val updateStop: String = "",
    val lastPublishTime: Long = 0L,
    val lastChapterTitle: String = "",
    val unreadChapters: Int = -1,
    val addShelfTime: Long = 0L,
    val lastReadTime: Long = 0L,
    val readChapterOrder: Int = 0,
    val readChapterTitle: String = "",
    val readSource: String = "",
    val score: String = "",
    val readCount: Int = 0,
    val readCountText: String = "",
    val wordCount: Int = 0,
    val keepUpdateDays: Int = 0,
    val category: String = "",
    val pureCategoryTags: String = "",
    val highQualityTags: String = "",
    val authorAvatar: String = "",
    val rankReason: String = "",
)

data class TomatoReadingProgress(
    val chapterOrder: Int,
    val readAtMs: Long = 0L,
    val chapterTitle: String = "",
)

data class TomatoHistoryInfo(
    val title: String = "",
    val readAtMs: Long = 0L,
    val cover: String = "",
    val readSource: String = "",
)

data class TomatoHistoryItem(
    val bookId: String,
    val title: String = "",
    val cover: String = "",
    val readAtMs: Long = 0L,
    val readSource: String = "",
)

data class TomatoHistoryPage(
    val items: List<TomatoHistoryItem> = emptyList(),
    val nextOffset: Int = 0,
    val hasMore: Boolean = false,
)

data class TomatoChapter(val itemId: String, val title: String, val version: String = "")

data class TomatoDirectory(val book: TomatoBook, val chapters: List<TomatoChapter>)

data class TomatoUnread(
    val comment: Int = 0,
    val mention: Int = 0,
    val reply: Int = 0,
    val like: Int = 0,
    val authorNotice: Int = 0,
    val notification: Int = 0,
    val total: Int = 0,
)

data class TomatoMessage(
    val id: String,
    val type: Int,
    val senderName: String,
    val senderAvatar: String,
    val action: String,
    val quote: String,
    val bookTitle: String,
    val bookId: String,
    val groupId: String,
    val commentId: String,
    val createdAt: Long,
    val unread: Boolean,
    val images: List<String> = emptyList(),
    val quoteImages: List<String> = emptyList(),
    val chapterId: String = "",
    val paraIndex: Int = -1,
    val focusCommentId: String = "",
)

data class TomatoMessagePage(
    val items: List<TomatoMessage>,
    val hasMore: Boolean,
    val nextCursor: String,
)

data class TomatoEmoticonImage(
    val id: String,
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val name: String = "",
)

data class TomatoUploadedImage(
    val url: String,
    val width: Int,
    val height: Int,
    val format: String = "jpeg",
)

data class TomatoBookReview(
    val id: String,
    val userName: String,
    val userAvatar: String,
    val content: String,
    val score: Int,
    val readDurationSeconds: Int,
    val diggCount: Int,
    val replyCount: Int,
    val createdAt: Long,
)

data class TomatoBookReviews(
    val scoreCount: Long,
    val commentCount: Long,
    val items: List<TomatoBookReview>,
)

data class TomatoChapterContent(val title: String, val paragraphs: List<String>)

data class TomatoRankVideo(
    val seriesId: String,
    val vid: String = "",
    val title: String = "",
    val cover: String = "",
    val subtitle: String = "",
)

data class TomatoRankBoard(
    val algo: Int,
    val name: String,
    val strategy: Boolean = false,
)

data class TomatoRankLandingPage(
    val boards: List<TomatoRankBoard> = emptyList(),
    val selectedAlgo: Int = 0,
    val books: List<TomatoBook> = emptyList(),
    val videos: List<TomatoRankVideo> = emptyList(),
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val sessionId: String = "",
    val cellName: String = "",
    val cellAlias: String = "",
)

data class TomatoBookstoreFeedPage(
    val books: List<TomatoBook> = emptyList(),
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val sessionId: String = "",
)

data class TomatoCategoryTab(
    val id: Int,
    val name: String,
)

data class TomatoCategoryAtom(
    val categoryId: Long,
    val name: String,
    val landingUrl: String = "",
    val style: String = "0",
    val genreType: Int = 0,
    val queryGender: Int = 0,
)

data class TomatoCategoryCell(
    val name: String,
    val abstractText: String = "",
    val showType: Int = 1,
    val atoms: List<TomatoCategoryAtom> = emptyList(),
)

data class TomatoCategoryTabData(
    val tabId: Int,
    val tabName: String = "",
    val hideSideBar: Boolean = false,
    val newCategoryType: Int = 0,
    val cells: List<TomatoCategoryCell> = emptyList(),
)

data class TomatoCategoryFrontPage(
    val defaultTab: Int = 1,
    val tabs: List<TomatoCategoryTab> = emptyList(),
    val tabData: TomatoCategoryTabData? = null,
)

data class TomatoCategorySelectorItem(
    val id: String,
    val showName: String,
    val value: String = "",
    val defaultSelected: Boolean = false,
)

data class TomatoCategorySelectorRow(
    val rowName: String,
    val items: List<TomatoCategorySelectorItem> = emptyList(),
)

data class TomatoCategoryVideo(
    val vid: String,
    val seriesId: String = "",
    val title: String = "",
    val cover: String = "",
    val subTitle: String = "",
    val recText: String = "",
    val score: String = "",
    val desc: String = "",
    val episodeCnt: Int = 0,
)

data class TomatoCategoryLandingPage(
    val categoryName: String = "",
    val categoryDesc: String = "",
    val selectors: List<TomatoCategorySelectorRow> = emptyList(),
    val books: List<TomatoBook> = emptyList(),
    val videos: List<TomatoCategoryVideo> = emptyList(),
    val isVideoStyle: Boolean = false,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
)

data class TomatoParagraphReply(
    val id: String,
    val userName: String,
    val userAvatar: String,
    val content: String,
    val images: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val replyToName: String = "",
    val subReplies: List<TomatoParagraphReply> = emptyList(),
)

data class TomatoParagraphReplies(
    val items: List<TomatoParagraphReply> = emptyList(),
    val count: Int = 0,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
)

data class TomatoParagraphComment(
    val id: String,
    val userName: String,
    val userAvatar: String,
    val content: String,
    val diggCount: Int,
    val replyCount: Int,
    val createdAt: Long,
    val images: List<String> = emptyList(),
    val replies: List<TomatoParagraphReply> = emptyList(),
    val groupId: String = "",
    val serviceId: Int = 1,
)

data class TomatoParagraphComments(
    val items: List<TomatoParagraphComment>,
    val paraContent: String,
    val hasMore: Boolean,
    val count: Int,
    val groupId: String = "",
)

data class TomatoFontType(
    val id: Int,
    val title: String,
    val fileSize: String = "",
    val fileUrl: String = "",
    val fontPic: String = "",
    val regularFileName: String = "",
    val regularName: String = "",
    val fontFamily: String = "",
)

data class TomatoAdaptationVersion(
    val videoVersionId: String,
    val title: String,
    val cover: String,
    val subTitles: List<String>,
)

data class TomatoAdaptationOther(
    val videoSeriesId: String,
    val title: String,
    val subTitle: String,
    val contentType: String = "",
)

data class TomatoAdaptation(
    val videoVersionId: String = "",
    val versions: List<TomatoAdaptationVersion> = emptyList(),
    val others: List<TomatoAdaptationOther> = emptyList(),
) {
    val isEmpty: Boolean get() = versions.isEmpty() && others.isEmpty()
}

private data class TomatoAid(
    val aid: String,
    val appName: String,
    val versionCode: String,
    val versionName: String,
    val deviceType: String,
    val deviceBrand: String,
    val resolution: String,
    val dpi: String,
    val os: String,
    val osApi: String,
    val osVersion: String,
    val userAgent: String,
)

private val CONTENT_HOSTS =
    listOf(
        "api5-normal-sinfonlinea.fqnovel.com",
        "api5-normal-sinfonlineb.fqnovel.com",
        "api5-normal-sinfonlinec.fqnovel.com",
        "api5-normal-hl.fqnovel.com",
        "api5-normal-lf.fqnovel.com",
    )

private val AID_1967 =
    TomatoAid(
        aid = "1967",
        appName = "novelread",
        versionCode = "75132",
        versionName = "7.5.1.32",
        deviceType = "25098PN5AC",
        deviceBrand = "Xiaomi",
        resolution = "1220*2712",
        dpi = "440",
        os = "16",
        osApi = "36",
        osVersion = "16",
        userAgent =
            "com.dragon.read/75132 (Linux; U; Android 16; zh_CN; 25098PN5AC; Build/BP2A.250605.031.A3)",
    )

private val AID_8662 =
    TomatoAid(
        aid = "8662",
        appName = "novelread",
        versionCode = "74332",
        versionName = "7.4.3.32",
        deviceType = "25053RT47C",
        deviceBrand = "Redmi",
        resolution = "1280*2772",
        dpi = "520",
        os = "16",
        osApi = "36",
        osVersion = "16",
        userAgent =
            "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)",
    )

private val AID_8662_DETAIL =
    TomatoAid(
        aid = "8662",
        appName = "novelread",
        versionCode = "75132",
        versionName = "7.5.1.32",
        deviceType = "25098PN5AC",
        deviceBrand = "Xiaomi",
        resolution = "1220*2712",
        dpi = "440",
        os = "16",
        osApi = "36",
        osVersion = "16",
        userAgent =
            "com.dragon.read/75132 (Linux; U; Android 16; zh_CN; 25098PN5AC; Build/BP2A.250605.031.A3)",
    )

private const val OFFICIAL_UA =
    "com.dragon.read/75132 (Linux; U; Android 12; zh_CN_#Hans; SM-S9260; Build/V417IR;tt-ok/3.12.13.20)"

// 完本榜服务端分桶：App 当前设备标识下 offset 分页会返回重复内容/不生效，
// 使用已验证可分页的设备标识（仍为番茄 AID_1967 匿名榜单请求）。
private const val RANK_ALT_IID = "3515565227957899"
private const val RANK_ALT_DEVICE_ID = "3515565227953803"
private const val RANK_ALT_CDID = "77a872d0-8fee-43df-a747-978976d1f31f"

/** 与 MetasecSigner 黑盒初始化配置一致的官方设备参数（1967 / SM-S9260 / 7.5.1.32）。 */
private val OFFICIAL_DEVICE_VALUES =
    linkedMapOf(
        "device_platform" to "android",
        "os" to "android",
        "ssmix" to "a",
        "cdid" to "5441b3f7-2cb4-4096-a836-e5e4ae3d6225",
        "channel" to "xiaomi_1967_64",
        "aid" to "1967",
        "app_name" to "novelapp",
        "version_code" to "75132",
        "version_name" to "7.5.1.32",
        "manifest_version_code" to "75132",
        "update_version_code" to "75132",
        "resolution" to "1080*1920",
        "dpi" to "240",
        "device_type" to "SM-S9260",
        "device_brand" to "Samsung",
        "language" to "zh",
        "os_api" to "32",
        "os_version" to "12",
        "ac" to "wifi",
        "normal_session_cnt_in_day" to "8",
        "is_64_runtime" to "true",
        "is_64_device" to "true",
        "gender" to "2",
        "cold_start_session_cnt_in_day" to "4",
        "host_abi" to "arm64-v8a",
        "dragon_device_type" to "phone",
        "sys_mini_window" to "0",
        "pv_player" to "75132",
        "app_mini_window" to "0",
        "is_x86_device" to "true",
        "compliance_status" to "0",
        "har_status" to "0",
        "charging" to "0",
        "is_power_save_mode" to "0",
        "app_dark_mode" to "0",
        "screen_brightness" to "102",
        "battery_pct" to "98",
        "down_speed" to "60000",
        "sys_dark_mode" to "0",
        "need_personal_recommend" to "1",
        "player_so_load" to "1",
        "font_scale" to "100",
        "is_android_pad_screen" to "1",
        "network_type" to "4",
        "rom_version" to "V417IR release-keys",
        "current_volume" to "100",
        "iid" to "2530402903864489",
        "device_id" to "2530402903860393",
        "klink_egdi" to "AAI97nyKeljR1j0Z82gKelAQ-k0QQ2F_yGc6WvNXdW0DwVnRo_2cmSC7",
    )

/** 番茄侧的匿名设备身份，配合番茄账号 Cookie 使用。 */
data class TomatoDevice(
    val deviceId: String,
    val installId: String,
    val cdid: String,
) {
    fun toJson() =
        JSONObject()
            .put("device_id", deviceId)
            .put("install_id", installId)
            .put("cdid", cdid)
            .toString()

    companion object {
        fun create(): TomatoDevice {
            val random = java.security.SecureRandom()
            fun number(): String {
                val first = 1 + random.nextInt(9)
                val rest = buildString { repeat(18) { append(random.nextInt(10)) } }
                return "$first$rest"
            }
            return TomatoDevice(number(), number(), UUID.randomUUID().toString())
        }

        fun fromJson(value: String): TomatoDevice? =
            runCatching {
                val json = JSONObject(value)
                val deviceId = json.optString("device_id")
                val installId = json.optString("install_id")
                if (deviceId.isBlank() || installId.isBlank()) return null
                val cdid = json.optString("cdid").ifBlank { UUID.randomUUID().toString() }
                TomatoDevice(deviceId, installId, cdid)
            }.getOrNull()
    }
}

data class TomatoSession(
    val cookie: String,
    val profile: TomatoProfile,
    val device: TomatoDevice,
) {
    fun toJson() =
        JSONObject()
            .put("cookie", cookie)
            .put("userId", profile.userId)
            .put("nickname", profile.nickname)
            .put("avatar", profile.avatar)
            .put("device", device.toJson())
            .toString()

    override fun toString() = "TomatoSession([redacted])"

    companion object {
        fun fromJson(value: String): TomatoSession? =
            runCatching {
                val json = JSONObject(value)
                val cookie = json.optString("cookie")
                val userId = json.optString("userId")
                if (cookie.isBlank() || userId.isBlank()) return null
                val device =
                    TomatoDevice.fromJson(json.optString("device"))
                        ?: TomatoDevice.create()
                TomatoSession(
                    cookie,
                    TomatoProfile(userId, json.optString("nickname"), json.optString("avatar")),
                    device,
                )
            }.getOrNull()
    }
}

private val ADAPTATION_PLAN_PATH_TEMPLATE =
    "/reading/bookapi/plan/v:version/?scene=10&from=adaptation_panel&book_id=__BOOK_ID__&new_search_middle_page=false&bookstore_tab_type=0&query_history_removed=false&user_is_login=0&bookstore_tab=0&search_middle_page_version=0&pad_column_detail=0&hot_word_exchange=false&limit=0&offset=0&total_chapter_num=0&current_chapter_num=0&last_consume_interval=0&last_search_page_interval=0&last_book_consume_time=0&client_req_scene=7&post_id=0&is_horizontal_screen=false&reader_single_col_from_ip_strategy=false&effective_inspire_time=0&category_id=0&device_platform=android&os=android&ssmix=a&_rticket=__RTICKET__&cdid=5441b3f7-2cb4-4096-a836-e5e4ae3d6225&channel=xiaomi_1967_64&aid=1967&app_name=novelapp&version_code=75132&version_name=7.5.1.32&manifest_version_code=75132&update_version_code=75132&resolution=1080*1920&dpi=240&device_type=SM-S9260&device_brand=Samsung&language=zh&os_api=32&os_version=12&ac=wifi&normal_session_cnt_in_day=8&is_64_runtime=true&is_64_device=true&gender=2&cold_start_session_cnt_in_day=4&host_abi=arm64-v8a&dragon_device_type=phone&sys_mini_window=0&pv_player=75132&app_mini_window=0&normal_session_id=944f9fec-6b73-42cd-af63-dded1390e617%231&is_x86_device=true&compliance_status=0&har_status=0&cold_start_session_id=3d16745e-7b91-4363-9159-2e047a1f1927&cold_start_session_cnt_in_life=4&charging=0&normal_session_cnt_in_life=8&is_power_save_mode=0&app_dark_mode=0&screen_brightness=102&battery_pct=98&down_speed=60000&sys_dark_mode=0&need_personal_recommend=1&player_so_load=1&font_scale=100&is_android_pad_screen=1&network_type=4&rom_version=V417IR+release-keys&current_volume=100&iid=2530402903864489&device_id=2530402903860393&klink_egdi=AAI97nyKeljR1j0Z82gKelAQ-k0QQ2F_yGc6WvNXdW0DwVnRo_2cmSC7"

class TomatoNovelClient(
    private val http: OkHttpClient,
    private val playbackSession: PlaybackDeviceSession = PlaybackDeviceSession.shared,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val webUa =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"

    private fun deviceMap(device: TomatoDevice, aid: TomatoAid, extra: Map<String, String> = emptyMap()) =
        linkedMapOf(
            "iid" to device.installId,
            "device_id" to device.deviceId,
            "cdid" to device.cdid,
            "ac" to "wifi",
            "channel" to "update_64",
            "aid" to aid.aid,
            "app_name" to aid.appName,
            "version_code" to aid.versionCode,
            "version_name" to aid.versionName,
            "manifest_version_code" to aid.versionCode,
            "update_version_code" to aid.versionCode,
            "pv_player" to aid.versionCode,
            "device_platform" to "android",
            "os" to "android",
            "ssmix" to "a",
            "device_type" to aid.deviceType,
            "device_brand" to aid.deviceBrand,
            "language" to "zh",
            "os_api" to aid.osApi,
            "os_version" to aid.osVersion,
            "resolution" to aid.resolution,
            "dpi" to aid.dpi,
            "host_abi" to "arm64-v8a",
            "dragon_device_type" to "phone",
            "compliance_status" to "0",
            "need_personal_recommend" to "1",
            "player_so_load" to "1",
            "is_android_pad_screen" to "0",
        ).apply { putAll(extra) }

    private fun signedGet(
        host: String,
        path: String,
        session: TomatoSession,
        aid: TomatoAid,
        params: Map<String, String> = emptyMap(),
        omitIid: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject {
        val cookie = session.cookie
        if (cookie.isBlank()) throw TomatoNovelException("请先登录番茄账号")
        val values = deviceMap(session.device, aid, params).also { if (omitIid) it.remove("iid") }
        val signed = Signer(device = values).sign("https://$host$path", values)
        // 番茄榜单新接口带网页登录态 Cookie 会被服务端降级分页（has_more=false、offset 失效、内容重复），
        // 官方榜单本身支持匿名访问，这里榜单请求不带 Cookie，仍使用番茄 AID_1967 官方身份与 UA。
        val anonymousRank = path.contains("bookmall/cell/change/v1")
        val builder =
            Request.Builder()
                .url(signed.url)
                .header("User-Agent", aid.userAgent)
                .header("x-ss-dp", aid.aid)
                .apply { if (!anonymousRank) header("Cookie", cookie) }
                .apply { signed.headers.forEach { (k, v) -> if (!k.equals("User-Agent", ignoreCase = true)) header(k, v) } }
                .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
                .get()
        val request = builder.build()
        return executeJson(request)
    }

    private fun signedPost(
        host: String,
        path: String,
        session: TomatoSession,
        aid: TomatoAid,
        body: ByteArray,
        params: Map<String, String> = emptyMap(),
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject {
        val cookie = session.cookie
        if (cookie.isBlank()) throw TomatoNovelException("请先登录番茄账号")
        val values = deviceMap(session.device, aid, params)
        val signed = Signer(device = values).sign("https://$host$path", values, body)
        val request =
            Request.Builder()
                .url(signed.url)
                .header("User-Agent", aid.userAgent)
                .header("x-ss-dp", aid.aid)
                .header("Cookie", cookie)
                .apply { signed.headers.forEach { (k, v) -> if (!k.equals("User-Agent", ignoreCase = true)) header(k, v) } }
                .apply { extraHeaders.forEach { (k, v) -> header(k, v) } }
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        return executeJson(request)
    }

    private fun signedGetWithFallback(
        hosts: List<String>,
        path: String,
        session: TomatoSession,
        aid: TomatoAid,
        params: Map<String, String> = emptyMap(),
        omitIid: Boolean = false,
    ): JSONObject {
        var last: Exception? = null
        for (host in hosts) {
            try {
                return signedGet(host, path, session, aid, params, omitIid)
            } catch (error: TomatoNovelException) {
                last = error
            } catch (error: java.io.IOException) {
                last = error
            }
        }
        throw last ?: TomatoNovelException("番茄接口暂不可用")
    }

    private fun signedPostWithFallback(
        hosts: List<String>,
        path: String,
        session: TomatoSession,
        aid: TomatoAid,
        body: ByteArray,
    ): JSONObject {
        var last: Exception? = null
        for (host in hosts) {
            try {
                return signedPost(host, path, session, aid, body)
            } catch (error: TomatoNovelException) {
                last = error
            } catch (error: java.io.IOException) {
                last = error
            }
        }
        throw last ?: TomatoNovelException("番茄接口暂不可用")
    }

    private fun executeJson(request: Request): JSONObject {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw TomatoNovelException("番茄接口请求失败（HTTP ${response.code}）")
            }
            if (text.isBlank()) {
                throw TomatoNovelException("番茄接口返回空响应（HTTP ${response.code}，${request.url.encodedPath}）")
            }
            val json = runCatching { JSONObject(text) }.getOrElse {
                throw TomatoNovelException("番茄接口返回格式异常")
            }
            val code = json.optInt("code", json.optInt("Code", 0))
            if (code != 0) {
                val message =
                    json.optString("message")
                        .ifBlank { json.optString("Message") }
                        .ifBlank { "错误码 $code" }
                throw TomatoNovelException("番茄接口不可用：$message（$code）", code)
            }
            return json
        }
    }

    /** 用网页登录 Cookie 查询番茄账号资料。 */
    fun webProfile(cookie: String): TomatoProfile {
        if (cookie.isBlank()) throw TomatoNovelException("番茄登录态为空")
        val url =
            "https://fanqienovel.com/passport/account/info/v2/?" +
                "aid=2503&passport_jssdk_version=3.4.10&passport_jssdk_type=normal" +
                "&account_sdk_source=web&is_from_ttaccountsdk=1&language=zh"
        val request =
            Request.Builder()
                .url(url)
                .header("User-Agent", webUa)
                .header("Referer", "https://fanqienovel.com/")
                .header("Cookie", cookie)
                .get()
                .build()
        val json = executeJson(request)
        val data = json.optJSONObject("data") ?: throw TomatoNovelException("番茄账号资料为空")
        if (data.optBoolean("is_visitor_account", false)) {
            throw TomatoNovelException("番茄登录态尚未生效，请重新登录")
        }
        val userId =
            data.optString("user_id_str").ifBlank { data.opt("user_id")?.toString().orEmpty() }
        if (userId.isBlank() || userId == "0") throw TomatoNovelException("番茄账号编号为空")
        val avatar =
            data.optString("avatar_url")
                .ifBlank { data.optString("expand_user_avatar") }
                .ifBlank { data.optString("user_avatar") }
        val name =
            data.optString("name")
                .ifBlank { data.optString("screen_name") }
                .ifBlank { "番茄用户${userId.takeLast(4)}" }
        return TomatoProfile(userId, name, avatar)
    }

    /**
     * 番茄阅读业务资料（真实昵称与头像）。
     * 网页 passport 返回的 `name/avatar_url` 是通行证默认值（“番茄+用户ID”和默认头像），
     * 阅读侧资料需从 `aid=1967 /reading/user/info/v1/` 获取。
     */
    fun readingProfile(session: TomatoSession): TomatoProfile {
        val json =
            signedGet(
                "api5-normal-lq.fqnovel.com",
                "/reading/user/info/v1/",
                session,
                AID_1967,
            )
        val data = json.optJSONObject("data") ?: return session.profile
        val name = data.optString("user_name").trim()
        val avatar =
            data.optString("expand_avatar_url")
                .ifBlank { data.optString("avatar_url") }
                .ifBlank { data.optString("user_avatar") }
                .replaceFirst(Regex("^http://"), "https://")
        return session.profile.copy(
            nickname = name.ifBlank { session.profile.nickname },
            avatar = avatar,
        )
    }

    /**
     * 短剧 → 原著映射。主字段必须使用 `data.video_relate_book.book_info.book_id`（字符串精确）。
     */
    fun relatedBookId(seriesId: String): String? {
        require(seriesId.matches(Regex("[0-9]{1,30}")))
        val identity = playbackSession.profile(http)
        val now = clock()
        val ts = (now / 1000).toString()
        val values =
            linkedMapOf(
                "aid" to "8662",
                "app_name" to "novelread",
                "version_code" to "74532",
                "version_name" to "7.4.5.32",
                "update_version_code" to "74532",
                "manifest_version_code" to "74532",
                "os" to "android",
                "ssmix" to "a",
                "channel" to "update_64",
                "device_platform" to "android",
                "device_type" to identity.values["device_type"].orEmpty().ifBlank { "25053RT47C" },
                "device_brand" to identity.values["device_brand"].orEmpty().ifBlank { "Redmi" },
                "os_version" to identity.values["os_version"].orEmpty().ifBlank { "16" },
                "os_api" to identity.values["os_api"].orEmpty().ifBlank { "36" },
                "ac" to "wifi",
                "language" to "zh",
                "host_abi" to "arm64-v8a",
                "iid" to identity.values["iid"].orEmpty(),
                "cdid" to identity.values["cdid"].orEmpty(),
                "device_id" to identity.values["device_id"].orEmpty(),
                "ts" to ts,
                "_rticket" to now.toString(),
            )
        val payload =
            JSONObject()
                .put("series_id", seriesId)
                .put(
                    "biz_param",
                    JSONObject()
                        .put("caller_scene", "single_col")
                        .put("detail_page_version", 0)
                        .put("from_video_id", "")
                        .put("need_all_video_definition", false)
                        .put("need_mp4_align", false)
                        .put("source", 4)
                        .put("video_id_type", 1),
                )
                .toString()
                .toByteArray(Charsets.UTF_8)
        val body = gzip(payload)
        val query = Signer.encode(values)
        val signature =
            PlayerSignature()
                .headers(query, body, identity.values["device_id"].orEmpty(), now)
        val request =
            Request.Builder()
                .url("https://api5-normal-sinfonlineb.fqnovel.com/novel/player/video_detail/v1/?$query")
                .header(
                    "User-Agent",
                    "com.phoenix.read/74532 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)",
                )
                .header("Accept", "application/json; charset=utf-8,application/x-protobuf")
                .header("sdk-version", "2")
                .header("x-xs-from-web", "0")
                .header("x-ss-dp", "8662")
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Content-Encoding", "gzip")
                .apply { signature.forEach { (k, v) -> header(k, v) } }
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        val json = executeJson(request)
        val data = json.optJSONObject("data") ?: return null
        val relate = data.optJSONObject("video_relate_book") ?: return null
        val info =
            when (val raw = relate.opt("book_info")) {
                is JSONObject -> raw
                is JSONArray -> raw.optJSONObject(0)
                else -> null
            } ?: return null
        val bookId = info.opt("book_id")?.toString()?.trim().orEmpty()
        return bookId.takeIf { it.matches(Regex("[0-9]{1,30}")) }
    }

    /** 校验原著存在性与可读性，返回书籍信息与完整目录。 */
    fun directory(session: TomatoSession, bookId: String): TomatoDirectory {
        require(bookId.matches(Regex("[0-9]{1,30}")))
        val json =
            signedGetWithFallback(
                CONTENT_HOSTS,
                "/reading/bookapi/directory/all_items/v/",
                session,
                AID_8662,
                mapOf("book_id" to bookId, "need_version" to "true"),
            )
        val data = json.optJSONObject("data") ?: throw TomatoNovelException("原著目录为空")
        val info = data.optJSONObject("book_info") ?: throw TomatoNovelException("原著信息不存在")
        val rows = data.optJSONArray("item_data_list") ?: throw TomatoNovelException("原著目录为空")
        val chapters =
            (0 until rows.length()).mapNotNull { i ->
                val row = rows.optJSONObject(i) ?: return@mapNotNull null
                val itemId = row.opt("item_id")?.toString()?.trim().orEmpty()
                if (!itemId.matches(Regex("[0-9]{1,30}"))) return@mapNotNull null
                val title = row.optString("title").trim().ifBlank { "第${chaptersOf(rows, i)}章" }
                TomatoChapter(itemId, title, row.optString("version").trim())
            }
        if (chapters.isEmpty()) throw TomatoNovelException("原著暂无可读章节")
        val title =
            info.optString("book_name")
                .ifBlank { info.optString("original_book_name") }
                .ifBlank { info.optString("book_short_name") }
        val author =
            info.optString("author")
                .ifBlank { info.optJSONObject("author_info")?.optString("user_name").orEmpty() }
        val cover =
            info.optString("thumb_url")
                .ifBlank { info.optString("expander_thumb_url") }
                .ifBlank { info.optString("detail_page_thumb_url") }
                .ifBlank { info.optString("bookshelf_thumb_url") }
        val count =
            info.optString("serial_count").toIntOrNull()
                ?: info.optInt("chapter_count", chapters.size)
        val first =
            info.optString("first_chapter_item_id")
                .ifBlank { chapters.first().itemId }
        return TomatoDirectory(
            TomatoBook(
                id = bookId,
                title = title.ifBlank { "番茄原著" },
                author = author,
                cover = cover,
                abstract = info.optString("abstract"),
                chapterCount = count.coerceAtLeast(chapters.size),
                firstChapterId = first,
                tags = info.optString("tags"),
                creationStatus = info.opt("creation_status")?.toString().orEmpty(),
                updateStatus = info.opt("update_status")?.toString().orEmpty(),
                updateStop = info.opt("update_stop")?.toString().orEmpty(),
                lastPublishTime =
                    info.opt("last_publish_time")?.toString()?.toLongOrNull()
                        ?: info.optLong("last_publish_time", 0L),
                lastChapterTitle = info.optString("last_chapter_title"),
                score = info.opt("score")?.toString().orEmpty(),
                readCount = info.optInt("read_count", 0),
                readCountText = info.optString("read_cnt_text"),
                wordCount = info.optInt("word_number", 0),
                keepUpdateDays = info.optString("keep_update_days").toIntOrNull() ?: info.optInt("keep_update_days", 0),
                category = info.optString("category"),
                pureCategoryTags = info.optString("pure_category_tags"),
                highQualityTags = info.optString("high_quality_tags"),
                authorAvatar = info.optString("avatar_url").ifBlank { info.optJSONObject("author_info")?.optString("user_avatar").orEmpty() },
            ),
            chapters,
        )
    }

    private fun chaptersOf(rows: JSONArray, index: Int) = index + 1

    /** 批量获取书籍详情（书架展示用）；提供 [signHeaders] 时优先走黑盒官方签名请求。 */
    fun books(
        session: TomatoSession,
        ids: List<String>,
        signHeaders: ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? = null,
    ): List<TomatoBook> {
        val out = mutableListOf<TomatoBook>()
        for (batch in ids.filter { it.matches(Regex("[0-9]{1,30}")) }.distinct().chunked(20)) {
            val params = mapOf("book_id" to batch.joinToString(","), "book_type" to "0")
            var json: JSONObject? = null
            var lastErr: Exception? = null
            if (signHeaders != null) {
                runCatching {
                    signedGetOfficial(
                        "api5-normal-sinfonlineb.fqnovel.com",
                        "/reading/bookapi/multi-detail/v1/",
                        session,
                        AID_1967,
                        params,
                        signHeaders,
                    )
                }.onSuccess { json = it }.onFailure { lastErr = it as? Exception }
            }
            if (json == null) {
                for (aid in listOf(AID_8662, AID_1967)) {
                    try {
                        json =
                            signedGetWithFallback(
                                CONTENT_HOSTS,
                                "/reading/bookapi/multi-detail/v1/",
                                session,
                                aid,
                                params,
                            )
                        break
                    } catch (e: Exception) {
                        lastErr = e
                    }
                }
            }
            if (json == null) throw lastErr ?: TomatoNovelException("番茄接口暂不可用")
            val rows = json.optJSONArray("data") ?: continue
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val id = row.opt("book_id")?.toString()?.trim().orEmpty()
                if (id.isBlank()) continue
                val title =
                    row.optString("book_name")
                        .ifBlank { row.optString("original_book_name") }
                        .ifBlank { "番茄原著" }
                val cover =
                    row.optString("thumb_url")
                        .ifBlank { row.optString("expander_thumb_url") }
                        .ifBlank { row.optString("detail_page_thumb_url") }
                        .ifBlank { row.optString("bookshelf_thumb_url") }
                out +=
                    TomatoBook(
                        id = id,
                        title = title,
                        author = row.optString("author"),
                        cover = cover,
                        abstract = row.optString("abstract"),
                        chapterCount =
                            row.optString("serial_count").toIntOrNull()
                                ?: row.optInt("word_number", 0),
                        firstChapterId = row.optString("first_chapter_item_id"),
                        tags = row.optString("tags"),
                        creationStatus = row.opt("creation_status")?.toString().orEmpty(),
                        updateStatus = row.opt("update_status")?.toString().orEmpty(),
                        updateStop = row.opt("update_stop")?.toString().orEmpty(),
                        lastPublishTime =
                            row.opt("last_publish_time")?.toString()?.toLongOrNull()
                                ?: row.optLong("last_publish_time", 0L),
                        lastChapterTitle = row.optString("last_chapter_title"),
                        score = row.opt("score")?.toString().orEmpty(),
                        readCount = row.optInt("read_count", 0),
                        readCountText = row.optString("read_cnt_text"),
                        wordCount = row.optInt("word_number", 0),
                        keepUpdateDays = row.optString("keep_update_days").toIntOrNull() ?: row.optInt("keep_update_days", 0),
                        category = row.optString("category"),
                        pureCategoryTags = row.optString("pure_category_tags"),
                        highQualityTags = row.optString("high_quality_tags"),
                        authorAvatar = row.optString("avatar_url").ifBlank { row.optJSONObject("author_info")?.optString("user_avatar").orEmpty() },
                    )
            }
        }
        return out
    }

    /** 书籍详情（阅读页首页使用：含作者头像、评分、阅读人数、字数等）。 */
    fun bookDetail(session: TomatoSession, bookId: String): TomatoBook {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        val json =
            runCatching {
                signedGet(
                    "api5-normal-sinfonlinea.fqnovel.com",
                    "/reading/bookapi/detail/v",
                    session,
                    AID_8662_DETAIL,
                    mapOf("book_id" to bookId),
                    extraHeaders =
                        mapOf(
                            "Accept" to "application/json; charset=utf-8",
                            "x-tt-request-tag" to "t=0;n=0",
                            "passport-sdk-version" to "50561",
                            "sdk-version" to "2",
                            "x-xs-from-web" to "0",
                        ),
                )
            }.getOrNull()
        val row = json?.optJSONObject("data")
        if (row == null) {
            return TomatoBook(id = bookId, title = "", authorAvatar = webAuthorAvatar(bookId))
        }
        val authorInfo = row.optJSONObject("author_info")
        return TomatoBook(
            id = bookId,
            title = row.optString("book_name").ifBlank { row.optString("original_book_name").ifBlank { "番茄原著" } },
            author = row.optString("author").ifBlank { authorInfo?.optString("user_name").orEmpty() },
            cover =
                row.optString("thumb_url")
                    .ifBlank { row.optString("expander_thumb_url") }
                    .ifBlank { row.optString("detail_page_thumb_url") }
                    .ifBlank { row.optString("bookshelf_thumb_url") },
            abstract = row.optString("abstract"),
            chapterCount = row.optString("serial_count").toIntOrNull() ?: row.optInt("word_number", 0),
            firstChapterId = row.optString("first_chapter_item_id"),
            tags = row.optString("tags"),
            creationStatus = row.opt("creation_status")?.toString().orEmpty(),
            updateStatus = row.opt("update_status")?.toString().orEmpty(),
            updateStop = row.opt("update_stop")?.toString().orEmpty(),
            lastPublishTime = row.opt("last_publish_time")?.toString()?.toLongOrNull() ?: row.optLong("last_publish_time", 0L),
            lastChapterTitle = row.optString("last_chapter_title"),
            score = row.opt("score")?.toString().orEmpty(),
            readCount = row.optInt("read_count", 0),
            readCountText = row.optString("read_cnt_text"),
            wordCount = row.optInt("word_number", 0),
            keepUpdateDays = row.optString("keep_update_days").toIntOrNull() ?: row.optInt("keep_update_days", 0),
            category = row.optString("category"),
            pureCategoryTags = row.optString("pure_category_tags"),
            highQualityTags = row.optString("high_quality_tags"),
            authorAvatar =
                authorInfo?.optString("user_avatar").orEmpty().ifBlank { row.optString("avatar_url") }
                    .ifBlank { webAuthorAvatar(bookId) },
        )
    }

    /** 阅读页首页作者头像兜底：从番茄公开书籍页提取作者真实头像。 */
    private fun webAuthorAvatar(bookId: String): String {
        return runCatching {
            val request =
                Request.Builder()
                    .url("https://fanqienovel.com/page/$bookId")
                    .header("User-Agent", webUa)
                    .header("Referer", "https://fanqienovel.com/")
                    .get()
                    .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return ""
                val html = response.body?.string().orEmpty()
                val match = Regex("\"avatarUri\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(html)
                match?.groupValues?.getOrNull(1)
                    .orEmpty()
                    .replace("\\u002F", "/")
                    .replace("\\/", "/")
            }
        }.getOrDefault("")
    }

    /** 阅读页首页热门书评 + 点评人数。 */
    fun bookReviews(session: TomatoSession, bookId: String, count: Int = 3): TomatoBookReviews {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/ugc/novel_comment/book/v/",
                session,
                AID_8662,
                mapOf(
                    "book_id" to bookId,
                    "offset" to "0",
                    "count" to count.coerceIn(1, 20).toString(),
                    "sort" to "hot",
                ),
            )
        val data = json.optJSONObject("data") ?: return TomatoBookReviews(0L, 0L, emptyList())
        val rows = data.optJSONArray("comment") ?: JSONArray()
        val items = mutableListOf<TomatoBookReview>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val user = row.optJSONObject("user_info")
            val content = runCatching { Jsoup.parse(row.optString("text")).text() }.getOrDefault("").trim()
            if (content.isBlank()) continue
            val rawTime = row.optString("create_timestamp").toLongOrNull() ?: row.optLong("create_timestamp", 0L)
            items +=
                TomatoBookReview(
                    id = row.optString("comment_id"),
                    userName = user?.optString("user_name").orEmpty().ifBlank { "番茄用户" },
                    userAvatar = user?.optString("user_avatar").orEmpty().ifBlank { user?.optString("expand_user_avatar").orEmpty() },
                    content = content,
                    score = row.optString("score").toIntOrNull() ?: row.optInt("score", 0),
                    readDurationSeconds = row.optInt("read_duration", 0),
                    diggCount = row.optInt("digg_count", 0),
                    replyCount = row.optInt("reply_count", 0),
                    createdAt = if (rawTime in 1..9_999_999_999L) rawTime * 1000 else rawTime,
                )
        }
        return TomatoBookReviews(
            scoreCount = data.optLong("score_cnt", 0L),
            commentCount = data.optLong("comment_cnt", 0L),
            items = items,
        )
    }

    /** 番茄账号书架条目（编号 + 加入书架时间，按书架顺序）。 */
    fun shelfEntries(session: TomatoSession): List<TomatoShelfEntry> {
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/bookapi/bookshelf/list/v",
                session,
                AID_1967,
            )
        val data = json.optJSONObject("data") ?: return emptyList()
        val rows =
            data.optJSONArray("book_shelf_info_all")
                ?: data.optJSONArray("book_shelf_info")
                ?: return emptyList()
        val out = mutableListOf<TomatoShelfEntry>()
        val seen = mutableSetOf<String>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val id = row.opt("book_id")?.toString()?.trim().orEmpty()
            if (!id.matches(Regex("[0-9]{1,30}")) || id in seen) continue
            seen += id
            val added =
                row.opt("add_shelf_time")?.toString()?.toLongOrNull()
                    ?: row.optLong("add_shelf_time", 0L)
            out += TomatoShelfEntry(id, added)
        }
        return out
    }

    /** 番茄账号书架中的书籍编号（按书架顺序）。 */
    fun shelfIds(session: TomatoSession): List<String> = shelfEntries(session).map { it.bookId }

    /** 番茄账号短剧收藏（当前账号可能为空）。 */
    fun videoFavorites(session: TomatoSession): List<String> {
        val json =
            runCatching {
                signedGet(
                    "api5-normal-sinfonlinea.fqnovel.com",
                    "/reading/bookapi/bookshelf/video/list/v1/",
                    session,
                    AID_1967,
                )
            }.getOrNull() ?: return emptyList()
        val data = json.optJSONObject("data") ?: return emptyList()
        val rows = data.optJSONArray("data_list") ?: data.optJSONArray("items") ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val id =
                row.opt("series_id")?.toString()
                    ?: row.opt("book_id")?.toString()
                    ?: continue
            if (id.isNotBlank()) out += id
        }
        return out
    }

    fun shelfContains(session: TomatoSession, bookId: String): Boolean {
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/bookapi/bookshelf/check/v",
                session,
                AID_1967,
                mapOf("book_id" to bookId),
            )
        val data = json.opt("data")
        return data == true || data?.toString() == "1"
    }

    /** 加入番茄书架（写操作：会真实修改番茄账号书架）。 */
    fun addToShelf(session: TomatoSession, bookIds: List<String>) {
        val ids = bookIds.distinct().filter { it.matches(Regex("[0-9]{1,30}")) }
        if (ids.isEmpty()) throw TomatoNovelException("请选择要加入书架的书籍")
        val body =
            JSONObject()
                .put("book_id", JSONArray(ids))
                .put("add_book_source", 0)
                .toString()
                .toByteArray(Charsets.UTF_8)
        signedPost(
            "api5-normal-sinfonlinea.fqnovel.com",
            "/reading/bookapi/bookshelf/add/v",
            session,
            AID_1967,
            body,
        )
    }

    /** 从番茄书架移除书籍（写操作：会真实修改番茄账号书架）。 */
    fun removeFromShelf(session: TomatoSession, bookIds: List<String>) {
        val ids = bookIds.distinct().filter { it.matches(Regex("[0-9]{1,30}")) }
        if (ids.isEmpty()) throw TomatoNovelException("请选择要移出书架的书籍")
        val body =
            JSONObject()
                .put("book_id", JSONArray(ids))
                .toString()
                .toByteArray(Charsets.UTF_8)
        signedPost(
            "api5-normal-sinfonlinea.fqnovel.com",
            "/reading/bookapi/bookshelf/delete/v",
            session,
            AID_1967,
            body,
        )
    }

    /**
     * 阅读进度：bookId -> 已读到第几章（`real_chapter_order`，从 1 开始）。
     * 未出现在返回列表中的书视为尚未阅读。
     */
    fun readProgress(session: TomatoSession): Map<String, TomatoReadingProgress> {
        val json =
            signedGetWithFallback(
                CONTENT_HOSTS,
                "/reading/bookapi/read_progress/list/v1/",
                session,
                AID_1967,
                mapOf("book_type" to "0", "limit" to "200", "offset" to "0"),
            )
        val rows = mutableListOf<JSONObject>()
        when (val data = json.opt("data")) {
            is JSONArray -> {
                for (i in 0 until data.length()) data.optJSONObject(i)?.let { rows += it }
            }
            is JSONObject -> {
                val keys = data.keys()
                while (keys.hasNext()) data.optJSONObject(keys.next())?.let { rows += it }
            }
        }
        val result = mutableMapOf<String, TomatoReadingProgress>()
        val timeByBook = mutableMapOf<String, Long>()
        for (row in rows) {
            val bookId = row.opt("book_id")?.toString()?.trim().orEmpty()
            if (!bookId.matches(Regex("[0-9]{1,30}"))) continue
            val order =
                row.opt("real_chapter_order")?.toString()?.toIntOrNull()
                    ?: row.optInt("real_chapter_order", 0)
            if (order <= 0) continue
            val ts =
                row.opt("read_timestamp_ms")?.toString()?.toLongOrNull()
                    ?: row.optLong("read_timestamp_ms", 0L)
            if (ts >= (timeByBook[bookId] ?: Long.MIN_VALUE)) {
                timeByBook[bookId] = ts
                result[bookId] =
                    TomatoReadingProgress(order, ts, row.optString("title"))
            }
        }
        return result
    }

    /** 阅读历史（番茄 read_history 接口）。一次只取一页，[nextOffset] 用于下滑加载更多。 */
    fun historyPage(session: TomatoSession, offset: Int = 0, limit: Int = 40): TomatoHistoryPage {
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/bookapi/read_history/list/v1/",
                session,
                AID_1967,
                mapOf(
                    "book_type" to "0",
                    "limit" to limit.toString(),
                    "offset" to offset.toString(),
                    "full_field" to "true",
                    "is_first_load" to (offset == 0).toString(),
                    "last_min_read_timestamp_ms" to "0",
                    "query_soft_deleted" to "false",
                ),
            )
        val data = json.optJSONObject("data") ?: return TomatoHistoryPage(emptyList(), offset, false)
        val rows = data.optJSONArray("data_list") ?: return TomatoHistoryPage(emptyList(), offset, false)
        val items = mutableListOf<TomatoHistoryItem>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val bookId =
                row.optString("book_id_str").ifBlank {
                    row.opt("book_id")?.toString().orEmpty()
                }.trim()
            if (!bookId.matches(Regex("[0-9]{1,30}"))) continue
            var ts =
                row.opt("read_timestamp_ms")?.toString()?.toLongOrNull()
                    ?: row.optLong("read_timestamp_ms", 0L)
            if (ts in 1..9_999_999_999L) ts *= 1000
            val cover =
                row.optString("thumb_url")
                    .ifBlank { row.optString("audio_thumb_uri") }
                    .trim()
            items +=
                TomatoHistoryItem(
                    bookId = bookId,
                    title = row.optString("book_name").trim(),
                    cover = cover,
                    readAtMs = ts,
                    readSource = row.optString("read_source").trim(),
                )
        }
        val hasMore = data.optBoolean("has_more", false)
        val next =
            data.opt("next_offset")?.toString()?.toIntOrNull()
                ?: (offset + rows.length())
        return TomatoHistoryPage(
            items = items,
            nextOffset = next,
            hasMore = hasMore && rows.length() > 0 && next > offset,
        )
    }

    /** 阅读历史里各书最后一次阅读时间与显示书名（官包书架标题取这里的历史书名）。 */
    fun readHistory(session: TomatoSession): Map<String, TomatoHistoryInfo> {
        val result = mutableMapOf<String, TomatoHistoryInfo>()
        val page = historyPage(session, 0, 200)
        for (item in page.items) {
            val old = result[item.bookId]
            if (old == null || item.readAtMs > old.readAtMs) {
                result[item.bookId] =
                    TomatoHistoryInfo(
                        title = item.title.ifBlank { old?.title.orEmpty() },
                        readAtMs = item.readAtMs,
                        cover = item.cover.ifBlank { old?.cover.orEmpty() },
                        readSource = item.readSource.ifBlank { old?.readSource.orEmpty() },
                    )
            } else if (old.title.isBlank() && item.title.isNotBlank()) {
                result[item.bookId] = old.copy(title = item.title)
            }
        }
        return result
    }

    fun readHistoryTimes(session: TomatoSession): Map<String, Long> =
        readHistory(session).mapValues { it.value.readAtMs }

    fun unread(session: TomatoSession): TomatoUnread {
        val json =
            signedGet(
                "api5-normal-lq.fqnovel.com",
                "/reading/msgapi/getnewmsggroupcount/v",
                session,
                AID_1967,
                mapOf(
                    "skip_cache" to "false",
                    "im_merchant_msg_count" to "0",
                    "im_conversation_msg_count" to "0",
                    "is_pull_notifications" to "false",
                    "im_show_count" to "true",
                    "msg_group_list_type" to "2",
                ),
            )
        val data = json.optJSONObject("data") ?: return TomatoUnread()
        fun count(key: String) = data.optString(key).toIntOrNull() ?: data.optInt(key, 0)
        val comment = count("comment_and_at_me_count")
        val mention = count("mention_count")
        val reply = count("im_reply_count")
        val like = count("im_digg_count")
        val author = count("author_notice_count")
        val notification = count("notification_count")
        val total =
            listOf(comment, mention, reply, like, author, notification, count("interactivation_count"))
                .sum()
        return TomatoUnread(comment, mention, reply, like, author, notification, total)
    }

    fun messages(session: TomatoSession, groupType: Int, cursor: String = ""): TomatoMessagePage {
        val json =
            signedGet(
                "api5-normal-lq.fqnovel.com",
                "/reading/msgapi/get_ugc_message/v",
                session,
                AID_1967,
                mapOf(
                    "msg_group_type" to groupType.toString(),
                    "count" to "20",
                    "cursor" to cursor.ifBlank { "0" },
                    "before_session_read_max_msg_id" to "0",
                ),
            )
        val data = json.optJSONObject("data") ?: return TomatoMessagePage(emptyList(), false, "")
        val rows = data.optJSONArray("messages") ?: return TomatoMessagePage(emptyList(), false, "")
        val items = mutableListOf<TomatoMessage>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val content = row.optJSONObject("ugc_msg_content")?.optJSONObject("content")
            val origin = row.optJSONObject("ugc_msg_content")?.optJSONObject("origin_content")
            val sender = row.optJSONObject("msg_sender")?.optJSONObject("base_info")
            val expand = row.optJSONObject("msg_expand")
            val extra = row.optJSONObject("extra")
            val jump = expand?.optJSONObject("msg_jump_tag")
            val contentSchema = content?.optString("schema").orEmpty()
            val originSchema = origin?.optString("schema").orEmpty()
            val jumpSchema = jump?.optString("uri").orEmpty()
            val schema = contentSchema.ifBlank { originSchema }
            val commentId =
                extra?.opt("comment_id")?.toString().orEmpty().trim()
                    .ifBlank { extractCommentId(contentSchema) }
                    .ifBlank { extractCommentId(originSchema) }
                    .ifBlank { extractCommentId(jumpSchema) }
            val chapterId =
                listOf(contentSchema, originSchema, jumpSchema)
                    .map { schemaQueryParam(it, "chapterId") }
                    .firstOrNull { it.matches(Regex("[0-9]{1,30}")) }
                    .orEmpty()
            val paraIndex =
                listOf(contentSchema, originSchema, jumpSchema)
                    .map { parseStartContainerIndex(it) }
                    .firstOrNull { it >= 0 } ?: -1
            val focusCommentId =
                listOf(contentSchema, originSchema, jumpSchema)
                    .map { extractFocusCommentId(it) }
                    .firstOrNull { it.isNotBlank() }.orEmpty()
            val rawTime = row.optString("create_time").toLongOrNull() ?: row.optLong("create_time", 0L)
            items +=
                TomatoMessage(
                    id = row.opt("msg_id")?.toString().orEmpty(),
                    type = row.optInt("msg_type", 0),
                    senderName = sender?.optString("user_name").orEmpty().ifBlank { "番茄用户" },
                    senderAvatar =
                        sender?.optString("user_avatar").orEmpty()
                            .ifBlank { sender?.optString("expand_user_avatar").orEmpty() },
                    action = cleanQuoted(content?.optString("body").orEmpty()),
                    quote = cleanQuoted(origin?.optString("body").orEmpty()),
                    images = parseMessageImages(content),
                    quoteImages = parseMessageImages(origin),
                    bookTitle = jump?.optString("text").orEmpty(),
                    bookId = extra?.opt("book_id")?.toString().orEmpty(),
                    groupId = extra?.opt("group_id")?.toString().orEmpty(),
                    commentId = commentId,
                    createdAt = if (rawTime in 1..9_999_999_999L) rawTime * 1000 else rawTime,
                    unread = row.optBoolean("is_unread_message", false),
                    chapterId = chapterId,
                    paraIndex = paraIndex,
                    focusCommentId = focusCommentId,
                )
        }
        return TomatoMessagePage(
            items,
            data.optBoolean("has_more", false),
            data.opt("next_max_msg_id")?.toString().orEmpty(),
        )
    }

    /** 申请正文密钥并读取/解密一章正文。 */
    fun chapterContent(session: TomatoSession, bookId: String, itemId: String): TomatoChapterContent {
        require(bookId.matches(Regex("[0-9]{1,30}")))
        require(itemId.matches(Regex("[0-9]{1,30}")))
        val keyHex = registerKey(session)
        val html = fetchChapterHtml(session, bookId, itemId, keyHex)
            ?: run {
                // 密钥可能过期：重新申请后再试一次
                val refreshed = registerKey(session, force = true)
                fetchChapterHtml(session, bookId, itemId, refreshed)
            }
            ?: throw TomatoNovelException("本章暂不可读，可能为付费章节或已下架")
        val doc = Jsoup.parse(html)
        val title = doc.selectFirst("h1")?.text()?.trim().orEmpty().ifBlank { "正文" }
        val bodyParagraphs = mutableListOf<String>()
        doc.select("article p, article h1, article h2, p, h1").forEach { element ->
            val text = element.text().trim()
            if (text.isNotEmpty() && text != title && bodyParagraphs.lastOrNull() != text) bodyParagraphs += text
        }
        if (bodyParagraphs.isEmpty()) {
            val fallback = doc.body()?.text()?.trim().orEmpty()
            if (fallback.isNotEmpty() && fallback != title) bodyParagraphs += fallback
        }
        if (bodyParagraphs.isEmpty()) throw TomatoNovelException("本章正文为空")
        // 官方正文段落之前包含章节标题，段评段落下标以此为基准对齐。
        val paragraphs = mutableListOf<String>()
        if (title.isNotBlank() && title != "正文") paragraphs += title
        paragraphs += bodyParagraphs
        return TomatoChapterContent(title, paragraphs)
    }

    /** 搜索官方/第三方表情包（搜索接口逻辑对齐官包）。 */
    fun searchEmoticons(session: TomatoSession, keyword: String, offset: Int = 0): List<TomatoEmoticonImage> =
        fetchEmoticonList(session, "1", keyword.trim(), offset, 20)

    /** 当前账号收藏的表情包（心形收藏）。 */
    fun favouriteEmoticons(session: TomatoSession, offset: Int = 0): List<TomatoEmoticonImage> =
        fetchEmoticonList(session, "4", "", offset, 99)

    private fun fetchEmoticonList(
        session: TomatoSession,
        searchType: String,
        keyword: String,
        offset: Int,
        count: Int,
    ): List<TomatoEmoticonImage> {
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/ugc/comment/emoticon/v/",
                session,
                AID_8662,
                mapOf(
                    "keyword" to keyword,
                    "offset" to offset.coerceAtLeast(0).toString(),
                    "count" to count.toString(),
                    "search_type" to searchType,
                ),
            )
        val rows = json.optJSONObject("data")?.optJSONArray("info_list") ?: return emptyList()
        val out = mutableListOf<TomatoEmoticonImage>()
        for (i in 0 until rows.length()) {
            val item = rows.optJSONObject(i) ?: continue
            val url =
                listOf("web_uri", "web_url", "expand_web_url")
                    .map { item.optString(it).trim() }
                    .firstOrNull { it.startsWith("http") }
                    ?: continue
            out +=
                TomatoEmoticonImage(
                    id = item.optString("id"),
                    url = url,
                    width = item.optInt("width", 0),
                    height = item.optInt("height", 0),
                    name = item.optString("image_name"),
                )
        }
        return out
    }

    /** 上传评论/回复图片，返回可供回复接口 image_data 使用的地址。 */
    fun uploadCommentPicture(
        session: TomatoSession,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        width: Int,
        height: Int,
        signHeaders: ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? = null,
    ): TomatoUploadedImage {
        if (bytes.isEmpty()) throw TomatoNovelException("图片为空")
        val cookie = session.cookie
        if (cookie.isBlank()) throw TomatoNovelException("请先登录番茄账号")
        val boundary = "----HongguoBoundary" + System.currentTimeMillis()
        val safeMime = mimeType.ifBlank { "image/jpeg" }
        val safeName = fileName.ifBlank { "image.jpg" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val head =
            "--$boundary\r\nContent-Disposition: form-data; name=\"picture\"; filename=\"$safeName\"\r\nContent-Type: $safeMime\r\n\r\n"
                .toByteArray(Charsets.UTF_8)
        val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val body = head + bytes + tail
        val request =
            if (signHeaders != null) {
                // 番茄小说官方身份（aid=1967 + 黑盒签名）上传，避免图片落在红果身份下无法查看。
                val now = clock()
                val values = linkedMapOf<String, String>()
                values.putAll(OFFICIAL_DEVICE_VALUES)
                values["_rticket"] = now.toString()
                val query = values.entries.joinToString("&") { (k, v) -> "${uriEncode(k)}=${uriEncode(v)}" }
                val url = "https://api5-normal-sinfonlinea.fqnovel.com/reading/reader/upload/picture/?$query"
                val contentType = "multipart/form-data; boundary=$boundary"
                val base =
                    mutableListOf(
                        "User-Agent" to OFFICIAL_UA,
                        "x-ss-dp" to "1967",
                        "Accept" to "application/json; charset=utf-8,application/x-protobuf",
                        "X-Xs-From-Web" to "0",
                        "Content-Type" to contentType,
                        "X-SS-REQ-TICKET" to now.toString(),
                        "x-reading-request" to "$now-${(now % 100000000).toInt().coerceAtLeast(1)}",
                        "x-vc-bdturing-sdk-version" to "4.0.3.cn",
                        "sdk-version" to "2",
                        "passport-sdk-version" to "5051455",
                        "lc" to "101",
                        "x-tt-store-region" to "cn-nm",
                        "x-tt-store-region-src" to "did",
                        "Cookie" to cookie,
                    )
                val signed = signHeaders(url, base) ?: throw TomatoNovelException("请求签名失败")
                val builder = Request.Builder().url(url)
                base.forEach { (k, v) -> builder.header(k, v) }
                signed.forEach { (k, v) -> builder.header(k, v) }
                builder.post(body.toRequestBody(contentType.toMediaType())).build()
            } else {
                val values = deviceMap(session.device, AID_8662, mapOf("need_encrypt" to "0"))
                val signed = Signer(device = values).sign("https://api5-normal-sinfonlinea.fqnovel.com/reading/reader/upload/picture/", values, body)
                Request.Builder()
                    .url(signed.url)
                    .header("User-Agent", AID_8662.userAgent)
                    .header("x-ss-dp", AID_8662.aid)
                    .header("Cookie", cookie)
                    .header("Content-Type", "multipart/form-data; boundary=$boundary")
                    .apply { signed.headers.forEach { (k, v) -> if (!k.equals("User-Agent", ignoreCase = true)) header(k, v) } }
                    .post(body.toRequestBody("multipart/form-data; boundary=$boundary".toMediaType()))
                    .build()
            }
        val json = executeJson(request)
        val dataUrl = json.optString("data").trim()
        val uri = json.optString("web_uri").trim()
        val url = dataUrl.ifBlank { uri }
        if (url.isBlank()) throw TomatoNovelException("图片上传失败")
        val fmt =
            when {
                safeMime.contains("png") -> "png"
                else -> "jpeg"
            }
        return TomatoUploadedImage(url = url, width = width.coerceAtLeast(1), height = height.coerceAtLeast(1), format = fmt)
    }

    /** 回复消息对应的评论（写操作：会真实提交到番茄账号）。 */
    fun replyToComment(
        session: TomatoSession,
        bookId: String,
        groupId: String,
        commentId: String,
        text: String,
        images: List<TomatoUploadedImage> = emptyList(),
    ) {
        val trimmed = text.trim()
        if ((trimmed.isEmpty() && images.isEmpty()) || trimmed.length > 500) {
            throw TomatoNovelException("回复需为 1–500 字")
        }
        val targetGroup = groupId.ifBlank { bookId }
        require(targetGroup.matches(Regex("[0-9]{1,30}"))) { "回复目标无效" }
        require(commentId.matches(Regex("[0-9]{1,30}"))) { "回复对象无效" }
        val payloadObj =
            JSONObject()
                .put("aid", 8662)
                .put("group_id", targetGroup)
                .put("group_type", 30)
                .put("data_type", 4)
                .put("commit_source", 9)
                .put("text", trimmed)
                .put("reply_to_comment_id", commentId)
                .put(
                    "business_param",
                    JSONObject()
                        .put("book_id", bookId)
                        .put("ignore_urge_rule", false)
                        .put("text_feature", JSONObject())
                        .put("has_aigc_content", false)
                        .put("offset", 0)
                        .put("log_extra", JSONObject()),
                )
        if (images.isNotEmpty()) {
            val arr = JSONArray()
            images.forEach { img ->
                arr.put(
                    JSONObject()
                        .put("web_uri", img.url)
                        .put("width", img.width)
                        .put("height", img.height)
                        .put("format", img.format)
                        .put("is_animated", false)
                )
            }
            payloadObj.put("image_data", arr)
        }
        val payload = payloadObj.toString().toByteArray(Charsets.UTF_8)
        signedPost(
            "api5-normal-sinfonlinea.fqnovel.com",
            "/novel/commentapi/reply/add/v1/",
            session,
            AID_8662,
            payload,
            extraHeaders = mapOf("comment-source" to "4", "server-channel" to "18"),
        )
    }

    // ---------- 书城（番茄官方接口） ----------

    private fun bookstoreGet(
        session: TomatoSession,
        path: String,
        params: Map<String, String> = emptyMap(),
        userAgent: String? = null,
    ): JSONObject =
        signedGet(
            "api5-normal-sinfonlineb.fqnovel.com",
            path,
            session,
            AID_1967,
            params,
            extraHeaders = if (userAgent != null) mapOf("User-Agent" to userAgent) else emptyMap(),
        )

    private fun parseBookstoreBook(obj: JSONObject?): TomatoBook? {
        if (obj == null) return null
        val rawBookId = obj.opt("book_id")?.toString()?.trim().orEmpty()
        val rawBookName = obj.optString("book_name").trim()
        // 猜你喜欢等推荐流里会混入活动/专题/合集等卡片（只有 id/name，没有 book_id/book_name），
        // 这类不是书籍，不能按书籍解析，否则会显示成无海报的空卡片。
        if (rawBookId.isBlank() && rawBookName.isBlank()) return null
        val id = rawBookId.ifBlank { obj.opt("id")?.toString()?.trim().orEmpty() }
        if (!id.matches(Regex("[0-9]{1,30}"))) return null
        val title = rawBookName.ifBlank { obj.optString("title") }.ifBlank { obj.optString("name") }
        if (title.isBlank()) return null
        val cover =
            listOf("thumb_url", "expand_thumb_url", "expand_thumb_url", "cover", "cover_url", "book_cover")
                .map { obj.optString(it).trim() }
                .firstOrNull { it.startsWith("http") }
                .orEmpty()
        val reasonArr = obj.optJSONArray("landing_rank_list_recommend_reason_list")
        val rankReason =
            if (reasonArr != null) {
                (0 until reasonArr.length())
                    .mapNotNull { reasonArr.optJSONObject(it)?.optString("content")?.trim()?.takeIf { c -> c.isNotEmpty() } }
                    .joinToString(" · ")
            } else {
                ""
            }
        return TomatoBook(
            id = id,
            title = title,
            author = obj.optString("author"),
            cover = cover,
            abstract =
                obj.optString("abstract")
                    .ifBlank { obj.optString("book_abstract_v2") }
                    .ifBlank { obj.optString("description") },
            chapterCount = obj.optString("serial_count").toIntOrNull() ?: obj.optInt("word_number", 0),
            firstChapterId = obj.optString("first_chapter_item_id"),
            tags = obj.optString("tags"),
            creationStatus = obj.opt("creation_status")?.toString().orEmpty(),
            score = obj.opt("score")?.toString().orEmpty(),
            readCount = obj.optString("read_count").toIntOrNull() ?: obj.optInt("read_count", 0),
            readCountText = obj.optString("read_cnt_text").ifBlank { obj.optString("sub_info") },
            wordCount = obj.optString("word_number").toIntOrNull() ?: obj.optInt("word_number", 0),
            category = obj.optString("category"),
            pureCategoryTags = obj.optString("pure_category_tags"),
            rankReason = rankReason,
            lastChapterTitle = obj.optString("last_chapter_title"),
        )
    }

    private fun parseBookArray(arr: JSONArray?): List<TomatoBook> {
        if (arr == null) return emptyList()
        val out = mutableListOf<TomatoBook>()
        for (i in 0 until arr.length()) {
            parseBookstoreBook(arr.optJSONObject(i))?.let { out += it }
        }
        return out
    }

    private fun collectBooksDeep(node: Any?, out: MutableList<TomatoBook>, seen: MutableSet<String>, limit: Int = 40) {
        if (out.size >= limit) return
        when (node) {
            is JSONObject -> {
                parseBookstoreBook(node)?.let { b ->
                    if (seen.add(b.id)) out += b
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < limit) {
                    collectBooksDeep(node.opt(keys.next()), out, seen, limit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= limit) break
                    collectBooksDeep(node.opt(i), out, seen, limit)
                }
            }
        }
    }

    /** 番茄书城首页：榜单 tabs + 高分佳作 + 猜你喜欢。返回 section 名称 -> 书籍列表。 */
    fun bookstoreHomeSections(session: TomatoSession): Map<String, List<TomatoBook>> {
        val json = bookstoreGet(session, "/reading/bookapi/bookmall/homepage/v")
        val data = json.optJSONArray("data") ?: return emptyMap()
        val out = linkedMapOf<String, List<TomatoBook>>()
        for (i in 0 until data.length()) {
            val cell = data.optJSONObject(i) ?: continue
            val name = cell.optString("cell_name")
            if (name == "排行榜") {
                val subs = cell.optJSONArray("cell_data")
                if (subs != null) {
                    for (j in 0 until subs.length()) {
                        val sub = subs.optJSONObject(j) ?: continue
                        val subName = sub.optString("cell_name")
                        val books = parseBookArray(sub.optJSONArray("book_data"))
                        if (subName.isNotBlank() && books.isNotEmpty()) out[subName] = books
                    }
                }
            } else if (name.isNotBlank()) {
                val books = parseBookArray(cell.optJSONArray("book_data"))
                if (books.isNotEmpty()) out[name] = books
            }
        }
        return out
    }

    /** 猜你喜欢信息流单元 id（用于无限推荐分页）。 */
    fun bookstoreFeedCellId(session: TomatoSession): String {
        val json = runCatching { bookstoreGet(session, "/reading/bookapi/bookmall/homepage/v") }.getOrNull() ?: return ""
        val data = json.optJSONArray("data") ?: return ""
        for (i in 0 until data.length()) {
            val cell = data.optJSONObject(i) ?: continue
            if (cell.optString("cell_name") == "猜你喜欢") {
                val id = cell.opt("cell_id")?.toString()?.trim().orEmpty()
                if (id.matches(Regex("[0-9]{1,30}"))) return id
            }
        }
        return ""
    }

    /**
     * 个人推荐信息流分页（番茄接口，带登录 Cookie 按账号推荐）。
     * 对齐官包 GetBookMallCellChangeRequest：EXCHANGE(0) + LoadMore(2) + limit=10 + session_id，
     * 续页时带上服务端返回的 session_id，才能一直往下刷。
     */
    fun bookstoreFeedPage(
        session: TomatoSession,
        cellId: String,
        offset: Int,
        sessionId: String = "",
    ): TomatoBookstoreFeedPage {
        val id = cellId.ifBlank { "6771300653491814414" }
        val params =
            linkedMapOf(
                "cell_id" to id,
                "offset" to offset.coerceAtLeast(0).toString(),
                "limit" to "10",
                "change_type" to "0",
                "client_req_type" to "2",
                // 官包书城「推荐」Tab 的无限流参数：tab_type=2(recommend)、show_type=125(猜你喜欢)
                "tab_type" to "2",
                "show_type" to "125",
            )
        if (sessionId.isNotBlank()) params["session_id"] = sessionId
        val json =
            bookstoreGet(
                session,
                "/reading/bookapi/bookmall/cell/change/v",
                params,
            )
        val data = json.optJSONObject("data") ?: return TomatoBookstoreFeedPage()
        val cell = data.optJSONObject("cell_view")
        val books = mutableListOf<TomatoBook>()
        collectBooksDeep(cell, books, mutableSetOf(), limit = 60)
        val next = data.opt("next_offset")?.toString()?.toIntOrNull() ?: (offset + books.size)
        return TomatoBookstoreFeedPage(
            books = books,
            hasMore = data.optBoolean("has_more", false),
            nextOffset = next,
            sessionId = data.optString("session_id"),
        )
    }

    /** 番茄书城专题书单（今日必读/重磅推荐/爆款红文/新书抢鲜等）。 */
    fun bookstoreExtraSections(session: TomatoSession): Map<String, List<TomatoBook>> {
        val json = runCatching { bookstoreGet(session, "/reading/bookapi/bookstore/homepage/v") }.getOrNull() ?: return emptyMap()
        val data = json.optJSONArray("data") ?: return emptyMap()
        val out = linkedMapOf<String, List<TomatoBook>>()
        for (i in 0 until data.length()) {
            val cell = data.optJSONObject(i) ?: continue
            val name = cell.optString("cell_name")
            if (name.isBlank()) continue
            val books = mutableListOf<TomatoBook>()
            collectBooksDeep(cell.opt("data"), books, mutableSetOf())
            if (books.isNotEmpty()) out[name] = books
        }
        return out
    }

    /** 巅峰榜（书籍榜）。 */
    fun bookstorePeakBooks(session: TomatoSession): List<TomatoBook> {
        val json =
            runCatching {
                bookstoreGet(
                    session,
                    "/reading/bookapi/bookmall/cell/change/v",
                    mapOf("cell_id" to "6976949710728724511", "offset" to "0"),
                )
            }.getOrNull() ?: return emptyList()
        val cell = json.optJSONObject("data")?.optJSONObject("cell_view") ?: return emptyList()
        return parseBookArray(cell.optJSONArray("book_data"))
    }

    /** 漫剧榜/短剧榜视频列表（番茄榜单结果；点击时用红果对应海报与播放接口）。 */
    fun bookstoreDramaVideos(session: TomatoSession): List<TomatoRankVideo> {
        val out = mutableListOf<TomatoRankVideo>()
        val seen = mutableSetOf<String>()
        // 漫剧榜优先走官方新版榜单接口（genre_tab=5 / algo_type=550），官包返回完整 100 条，
        // 避免旧 cell 接口只给 8 条导致首页漫剧榜凑不齐 12 条。
        runCatching { rankLandingV1(session, 5, 550, 0, 12) }.getOrNull()?.videos?.forEach { video ->
            val key = video.seriesId.ifBlank { video.vid }
            if (key.isNotBlank() && seen.add(key)) out += video
        }
        if (out.size >= 16) return out.take(16)
        fun parseVideos(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val sid = row.opt("series_id")?.toString()?.trim().orEmpty()
                val vid = row.opt("vid")?.toString()?.trim().orEmpty()
                val title = row.optString("title").trim()
                val cover = row.optString("cover").trim().ifBlank { row.optString("cover_url").trim() }
                if (sid.matches(Regex("[0-9]{1,30}")) || vid.matches(Regex("[0-9]{1,30}"))) {
                    val key = sid.ifBlank { vid }
                    if (seen.add(key)) out += TomatoRankVideo(seriesId = sid, vid = vid, title = title, cover = cover)
                }
            }
        }
        for (cellId in listOf("7555071017211658302", "7264555733889318971")) {
            val json =
                runCatching {
                    bookstoreGet(
                        session,
                        "/reading/bookapi/bookmall/cell/change/v",
                        mapOf("cell_id" to cellId),
                    )
                }.getOrNull() ?: continue
            parseVideos(json.optJSONObject("data")?.optJSONObject("cell_view")?.optJSONArray("video_data"))
        }
        if (out.size < 16) {
            val json =
                runCatching {
                    bookstoreGet(
                        session,
                        "/reading/bookapi/search/tab/v",
                        mapOf(
                            "query" to "短剧",
                            "offset" to "0",
                            "count" to "20",
                            "tab_name" to "store",
                            "bookstore_tab" to "2",
                            "user_is_login" to "1",
                            "bookshelf_search_plan" to "4",
                            "search_source" to "1",
                            "use_correct" to "true",
                        ),
                    )
                }.getOrNull()
            val tabs = json?.optJSONArray("search_tabs")
            if (tabs != null) {
                for (i in 0 until tabs.length()) {
                    if (out.size >= 16) break
                    val tab = tabs.optJSONObject(i) ?: continue
                    val rows = tab.optJSONArray("data") ?: continue
                    for (j in 0 until rows.length()) {
                        if (out.size >= 16) break
                        val cell = rows.optJSONObject(j) ?: continue
                        parseVideos(cell.optJSONArray("video_data"))
                    }
                }
            }
        }
        return out.take(16)
    }

    /**
     * 排行榜落地页（对齐官包 BookMallRankLandingDelegate）：
     * cell_id=7098235271900037133，change_type=4(RANKLISTINIT) 初始化榜单配置 + 首屏列表，
     * change_type=0(EXCHANGE) 分页；algo_type 选择左侧榜单，tab_type 选择顶部分类。
     */
    fun rankLanding(
        session: TomatoSession,
        tabType: Int,
        algoType: Int = 0,
        offset: Int = 0,
        limit: Int = 16,
        changeType: Int = 4,
        sessionId: String = "",
    ): TomatoRankLandingPage {
        val params =
            linkedMapOf(
                "cell_id" to "7098235271900037133",
                "offset" to offset.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 50).toString(),
                "change_type" to changeType.toString(),
                "tab_type" to tabType.toString(),
                "client_req_type" to if (changeType == 4) "4" else "2",
            )
        if (algoType > 0) params["algo_type"] = algoType.toString()
        if (sessionId.isNotBlank()) params["session_id"] = sessionId
        val json =
            bookstoreGet(
                session,
                "/reading/bookapi/bookmall/cell/change/v",
                params,
            )
        val data = json.optJSONObject("data") ?: return TomatoRankLandingPage()
        val cell = data.optJSONObject("cell_view") ?: return TomatoRankLandingPage()
        val boards = mutableListOf<TomatoRankBoard>()
        val algoList = cell.optJSONObject("rank_with_category_data")?.optJSONArray("rank_algo_list")
        if (algoList != null) {
            for (i in 0 until algoList.length()) {
                val row = algoList.optJSONObject(i) ?: continue
                val algo = row.optString("rank_algo").toIntOrNull() ?: row.optInt("rank_algo", 0)
                val name = row.optString("rank_name").trim()
                if (algo > 0 && name.isNotBlank()) {
                    boards += TomatoRankBoard(algo, name, row.optBoolean("is_strategy_rank_list", false))
                }
            }
        }
        val books = mutableListOf<TomatoBook>()
        collectBooksDeep(cell, books, mutableSetOf(), limit = 60)
        val videos = mutableListOf<TomatoRankVideo>()
        val seenVideo = mutableSetOf<String>()
        fun collectVideos(node: Any?) {
            when (node) {
                is JSONObject -> {
                    for (key in listOf("video_data", "videos")) {
                        val arr = node.optJSONArray(key) ?: continue
                        for (i in 0 until arr.length()) {
                            val row = arr.optJSONObject(i) ?: continue
                            val sid = row.opt("series_id")?.toString()?.trim().orEmpty()
                            val vid = row.opt("vid")?.toString()?.trim().orEmpty()
                            val title = row.optString("title").trim()
                            val cover = row.optString("cover").trim().ifBlank { row.optString("cover_url").trim() }
                            if (sid.matches(Regex("[0-9]{1,30}")) || vid.matches(Regex("[0-9]{1,30}"))) {
                                val key = sid.ifBlank { vid }
                                val subtitle = row.optString("rec_text").trim().ifBlank { row.optString("card_tips").trim() }
                                if (seenVideo.add(key)) videos += TomatoRankVideo(seriesId = sid, vid = vid, title = title, cover = cover, subtitle = subtitle)
                            }
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val v = node.opt(keys.next())
                        if (v is JSONObject || v is JSONArray) collectVideos(v)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val v = node.opt(i)
                        if (v is JSONObject || v is JSONArray) collectVideos(v)
                    }
                }
            }
        }
        collectVideos(cell)
        val count = if (books.isNotEmpty()) books.size else if (videos.isNotEmpty()) videos.size else 0
        val rawNext = data.opt("next_offset")?.toString()?.toIntOrNull() ?: 0
        val next = if (rawNext > offset) rawNext else offset + count.coerceAtLeast(1)
        return TomatoRankLandingPage(
            boards = boards,
            selectedAlgo = cell.optString("algo").toIntOrNull() ?: cell.optInt("algo", 0),
            books = books,
            videos = videos,
            hasMore = data.optBoolean("has_more", false),
            nextOffset = next,
            sessionId = data.optString("session_id"),
            cellName = cell.optString("cell_name"),
        )
    }

    /**
     * 新版排行榜页（对齐官包 7.5.1 榜单页）：
     * GET /reading/bookapi/bookmall/cell/change/v1/
     * genre_tab 选择顶部分类（小说=2 / 短剧=4 / 漫剧=5 / 短篇=7），algo_type 选择左侧榜单，
     * change_type=1(LANDPAGE)、client_req_type=4、limit=12。返回 cell_view.cell_data 中每项 video/book。
     */
    fun rankLandingV1(
        session: TomatoSession,
        genreTab: Int,
        algoType: Int,
        offset: Int = 0,
        limit: Int = 12,
        sessionId: String = "",
    ): TomatoRankLandingPage {
        val params =
            linkedMapOf(
                "cell_id" to "7098235271900037133",
                "change_type" to "1",
                "offset" to offset.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 50).toString(),
                "tab_type" to "2",
                "client_req_type" to if (offset > 0) "2" else "4",
                "algo_type" to algoType.toString(),
                "genre_tab" to genreTab.toString(),
                "rank_sub_info_id" to genreTab.toString(),
                "rank_sub_info_type" to "0",
                "rank_list_style_type" to "0",
                "list_type" to "daily",
                "cell_gender" to "2",
                "gender_list_type" to "1",
                "list_gender" to "1",
                "book_type" to "0",
                "genre_tab_list" to "2,3,4,5,6,7",
                "genre_tab_name_list" to "小说,出版,短剧,漫剧,听书,短篇",
                "main_algo_type" to "101,100,108,208,111,207,109,102,200,188,205",
                "main_algo_name" to "推荐榜,完本榜,新书榜,书荒榜,阅读榜,书友榜,追更榜,黑马榜,巅峰榜,礼物榜,作者榜",
                "support_gender_list" to "true",
                "web_page_key" to "common-rank-list-v1",
                "web_page_version_code" to "1",
            )
        if (genreTab == 2 && algoType == 100) {
            params["iid"] = RANK_ALT_IID
            params["device_id"] = RANK_ALT_DEVICE_ID
            params["cdid"] = RANK_ALT_CDID
        }
        if (genreTab == 7) {
            // 短篇榜单按设备个性化：使用官方 App 的请求设备参数，保证条目与官包一致。
            params["iid"] = "2530402903864489"
            params["device_id"] = "2530402903860393"
            params["cdid"] = "5441b3f7-2cb4-4096-a836-e5e4ae3d6225"
            params["app_name"] = "novelapp"
            params["channel"] = "xiaomi_1967_64"
            params["device_type"] = "SM-S9260"
            params["device_brand"] = "Samsung"
            params["os_api"] = "32"
            params["os_version"] = "12"
            params["resolution"] = "1920*1080"
            params["dpi"] = "240"
            params["is_android_pad_screen"] = "1"
            params["is_x86_device"] = "true"
            params["is_64_runtime"] = "true"
            params["is_64_device"] = "true"
        }
        if (sessionId.isNotBlank()) params["session_id"] = sessionId
        val json =
            bookstoreGet(
                session,
                "/reading/bookapi/bookmall/cell/change/v1/",
                params,
                userAgent = if (genreTab == 7) OFFICIAL_UA else null,
            )
        val data = json.optJSONObject("data") ?: return TomatoRankLandingPage()
        val cell = data.optJSONObject("cell_view") ?: return TomatoRankLandingPage()
        val books = mutableListOf<TomatoBook>()
        collectBooksDeep(cell, books, mutableSetOf(), limit = 100)
        val videos = mutableListOf<TomatoRankVideo>()
        val seenVideo = mutableSetOf<String>()
        fun collectVideos(node: Any?) {
            when (node) {
                is JSONObject -> {
                    for (key in listOf("video_data", "videos")) {
                        val arr = node.optJSONArray(key) ?: continue
                        for (i in 0 until arr.length()) {
                            val row = arr.optJSONObject(i) ?: continue
                            val sid = row.opt("series_id")?.toString()?.trim().orEmpty()
                            val vid = row.opt("vid")?.toString()?.trim().orEmpty()
                            val title = row.optString("title").trim()
                            val cover = row.optString("cover").trim().ifBlank { row.optString("cover_url").trim() }
                            val subtitle = row.optString("rec_text").trim().ifBlank { row.optString("card_tips").trim() }
                            if (sid.matches(Regex("[0-9]{1,30}")) || vid.matches(Regex("[0-9]{1,30}"))) {
                                val key = sid.ifBlank { vid }
                                if (seenVideo.add(key)) {
                                    videos += TomatoRankVideo(seriesId = sid, vid = vid, title = title, cover = cover, subtitle = subtitle)
                                }
                            }
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val v = node.opt(keys.next())
                        if (v is JSONObject || v is JSONArray) collectVideos(v)
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        val v = node.opt(i)
                        if (v is JSONObject || v is JSONArray) collectVideos(v)
                    }
                }
            }
        }
        collectVideos(cell)
        val count = if (books.isNotEmpty()) books.size else videos.size
        val rawNext = data.opt("next_offset")?.toString()?.toIntOrNull() ?: 0
        // 小说榜分页对齐官包：首屏 30 条，之后按 offset=30/50/70/90、每页 20 条加载到 100 条。
        // 漫剧/短剧一次返回完整榜单（100 条），不走分页。
        val pagedNovel = genreTab == 2
        val next =
            if (pagedNovel) {
                if (offset == 0) {
                    if (rawNext > 0) rawNext else count.coerceAtLeast(1)
                } else {
                    offset + 20
                }
            } else {
                if (rawNext > offset) rawNext else offset + count.coerceAtLeast(1)
            }
        val hasMore =
            if (pagedNovel) {
                count > 0 && (offset + count) < 100
            } else {
                data.optBoolean("has_more", false)
            }
        return TomatoRankLandingPage(
            selectedAlgo = cell.optString("algo").toIntOrNull() ?: cell.optInt("algo", 0),
            books = books,
            videos = videos,
            hasMore = hasMore,
            nextOffset = next,
            sessionId = data.optString("session_id"),
            cellName = cell.optString("cell_name"),
            cellAlias = cell.optString("cell_alias"),
        )
    }

    private fun categoryQueryInt(url: String, key: String): Int {
        val m = Regex("[?&]${Regex.escape(key)}=([^&#]+)").find(url) ?: return 0
        return m.groupValues[1].toIntOrNull() ?: 0
    }

    private fun parseCategoryTabData(obj: JSONObject?): TomatoCategoryTabData? {
        if (obj == null) return null
        val tabId = obj.opt("category_tab")?.toString()?.toIntOrNull() ?: 0
        val cells = mutableListOf<TomatoCategoryCell>()
        val arr = obj.optJSONArray("cell_data")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val cell = arr.optJSONObject(i) ?: continue
                val atoms = mutableListOf<TomatoCategoryAtom>()
                val atomArr = cell.optJSONArray("atom_data")
                if (atomArr != null) {
                    for (j in 0 until atomArr.length()) {
                        val atom = atomArr.optJSONObject(j) ?: continue
                        val cat = atom.optJSONObject("category_data") ?: continue
                        val id = cat.opt("category_id")?.toString()?.toLongOrNull() ?: continue
                        val name = cat.optString("name").trim()
                        if (name.isBlank()) continue
                        val url = cat.optString("category_landpage_url")
                        atoms +=
                            TomatoCategoryAtom(
                                categoryId = id,
                                name = name,
                                landingUrl = url,
                                style = cat.opt("style")?.toString().orEmpty().ifBlank { "0" },
                                genreType = categoryQueryInt(url, "genreType"),
                                queryGender = categoryQueryInt(url, "gender"),
                            )
                    }
                }
                val cellName = cell.optString("cell_name").trim()
                if (cellName.isNotBlank() && atoms.isNotEmpty()) {
                    cells +=
                        TomatoCategoryCell(
                            name = cellName,
                            abstractText = cell.optString("cell_abstract"),
                            showType = cell.optInt("show_type", 1),
                            atoms = atoms,
                        )
                }
            }
        }
        return TomatoCategoryTabData(
            tabId = tabId,
            tabName = obj.optString("tab_name"),
            hideSideBar = obj.optBoolean("hide_side_bar", false),
            newCategoryType = obj.opt("new_category_type")?.toString()?.toIntOrNull() ?: 0,
            cells = cells,
        )
    }

    private fun parseCategoryTabs(obj: JSONObject?): List<TomatoCategoryTab> {
        if (obj == null) return emptyList()
        val out = mutableListOf<TomatoCategoryTab>()
        val list = obj.optJSONArray("tab_list")
        if (list != null) {
            for (i in 0 until list.length()) {
                val row = list.optJSONObject(i) ?: continue
                val id = row.opt("category_tab")?.toString()?.toIntOrNull() ?: continue
                val name = row.optString("tab_name").trim()
                if (name.isNotBlank()) out += TomatoCategoryTab(id, name)
            }
        }
        if (out.isEmpty()) {
            val names = obj.optJSONArray("tab_name_list")
            val ids = obj.optJSONArray("tab_type_list")
            if (names != null && ids != null) {
                val n = minOf(names.length(), ids.length())
                for (i in 0 until n) {
                    val id = ids.opt(i)?.toString()?.toIntOrNull() ?: continue
                    val name = names.optString(i).trim()
                    if (name.isNotBlank()) out += TomatoCategoryTab(id, name)
                }
            }
        }
        return out
    }

    /** 书城分类页首页：顶部频道 + 当前频道左侧/右侧分类标签，对齐官包 new_category/front/v。 */
    fun categoryFrontPage(
        session: TomatoSession,
        tabId: Int = -1,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
    ): TomatoCategoryFrontPage {
        val params =
            linkedMapOf(
                "need_hot" to "0",
                "category_tab_v2" to "0",
                "last_choose_tab_v2" to "0",
                "source" to "",
                "distinct_style" to "1",
                "new_category_tab" to tabId.toString(),
                "category_new_page_715" to "0",
            )
        val json =
            signedOfficialRequest(
                "api5-normal-sinfonlineb.fqnovel.com",
                "/reading/bookapi/new_category/front/v:version/",
                session,
                params,
                signHeaders,
                includeCookie = false,
            )
        val data = json.optJSONObject("data") ?: return TomatoCategoryFrontPage()
        val config = data.optJSONObject("category_tab_config")
        val tabs = parseCategoryTabs(config)
        val defaultTab =
            config?.opt("default_tab")?.toString()?.toIntOrNull()
                ?: tabs.firstOrNull()?.id
                ?: 1
        val tabData = parseCategoryTabData(data.optJSONObject("category_tab_data"))
        return TomatoCategoryFrontPage(defaultTab = defaultTab, tabs = tabs, tabData = tabData)
    }

    /** 分类标签落地页（分类搜索结果）：筛选行 + 书籍列表，对齐官包 new_category/landing/v。 */
    fun categoryLandingPage(
        session: TomatoSession,
        categoryId: Long,
        genreType: Int,
        queryGender: Int,
        categoryType: Int,
        selectedItems: String?,
        offset: Int,
        clientReqType: Int,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
    ): TomatoCategoryLandingPage {
        val params =
            linkedMapOf(
                "offset" to offset.coerceAtLeast(0).toString(),
                "genre_type" to genreType.toString(),
                "category_type" to categoryType.toString(),
                "is_merged_landing_page" to "false",
                "source" to "front_category",
                "category_id" to categoryId.toString(),
                "category_new_page_715" to "0",
                "limit" to "10",
                "page_version" to "2",
                "selected_item_from_front_page" to "",
                "front_page_selected_category" to "",
                "no_need_all_tag" to "false",
                "query_gender" to queryGender.toString(),
                "client_req_type" to clientReqType.toString(),
            )
        if (!selectedItems.isNullOrBlank()) params["selected_items"] = selectedItems
        val json =
            signedOfficialRequest(
                "api5-normal-sinfonlineb.fqnovel.com",
                "/reading/bookapi/new_category/landing/v",
                session,
                params,
                signHeaders,
                includeCookie = false,
            )
        val data = json.optJSONObject("data") ?: return TomatoCategoryLandingPage()
        val selectors = mutableListOf<TomatoCategorySelectorRow>()
        val rows = data.optJSONObject("selector")?.optJSONArray("rows")
        if (rows != null) {
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                val items = mutableListOf<TomatoCategorySelectorItem>()
                val arr = row.optJSONArray("items")
                if (arr != null) {
                    for (j in 0 until arr.length()) {
                        val item = arr.optJSONObject(j) ?: continue
                        val id = item.optString("selector_item_id").trim()
                        val showName = item.optString("show_name").trim().ifBlank { item.optString("value") }
                        if (id.isNotBlank() && showName.isNotBlank()) {
                            items +=
                                TomatoCategorySelectorItem(
                                    id = id,
                                    showName = showName,
                                    value = item.optString("value"),
                                    defaultSelected = item.optBoolean("is_default_selected", false),
                                )
                        }
                    }
                }
                val rowName = row.optString("row_name").trim().ifBlank { "筛选${i + 1}" }
                if (items.isNotEmpty()) selectors += TomatoCategorySelectorRow(rowName, items)
            }
        }
        val orderedSelectors =
            selectors.sortedBy { row ->
                if (row.rowName == "分类" || row.items.any { it.id.startsWith("cate_") }) 0 else 1
            }
        val categoryObj = data.optJSONObject("category")
        val descObj = data.optJSONObject("category_desc")
        val desc =
            descObj?.optString("desc").orEmpty().trim().ifBlank {
                val cdesc = categoryObj?.optString("description").orEmpty().trim()
                if (cdesc.isNotBlank() && !Regex("^描述\\d+$").matches(cdesc)) cdesc else ""
            }
        val books = parseBookArray(data.optJSONArray("book_info"))
        val videos = mutableListOf<TomatoCategoryVideo>()
        val videoRows = data.optJSONArray("video_info")
        if (videoRows != null) {
            for (i in 0 until videoRows.length()) {
                val row = videoRows.optJSONObject(i) ?: continue
                val vid = row.opt("vid")?.toString()?.trim().orEmpty()
                val seriesId = row.opt("series_id")?.toString()?.trim().orEmpty().ifBlank { vid }
                val title = row.optString("title").trim()
                if (title.isBlank()) continue
                val subTitle =
                    run {
                        val list = row.optJSONArray("sub_title_list")
                        if (list != null && list.length() > 0) {
                            (0 until list.length())
                                .mapNotNull { idx ->
                                    list.optJSONObject(idx)?.optString("content")?.trim()?.takeIf { it.isNotBlank() }
                                }
                                .joinToString(" · ")
                        } else {
                            ""
                        }
                    }.ifBlank {
                        row.optString("sub_title").trim().replace("·", " · ")
                    }
                videos +=
                    TomatoCategoryVideo(
                        vid = vid,
                        seriesId = seriesId,
                        title = title,
                        cover = row.optString("cover").trim(),
                        subTitle = subTitle,
                        recText = row.optString("rec_text").trim(),
                        score = row.opt("score")?.toString().orEmpty().trim(),
                        desc = row.optString("video_desc"),
                        episodeCnt = row.optString("episode_cnt").toIntOrNull() ?: row.optInt("episode_cnt", 0),
                    )
            }
        }
        val isVideoStyle = data.optInt("style", 0) == 2 || videos.isNotEmpty()
        val hasMore = data.optBoolean("has_more", false) && (books.isNotEmpty() || videos.isNotEmpty())
        val nextOffset =
            data.opt("offset")?.toString()?.toIntOrNull()?.takeIf { it > offset }
                ?: (offset + maxOf(books.size, videos.size))
        return TomatoCategoryLandingPage(
            categoryName = categoryObj?.optString("name").orEmpty().ifBlank { descObj?.optString("name").orEmpty() },
            categoryDesc = desc,
            selectors = orderedSelectors,
            books = books,
            videos = videos,
            isVideoStyle = isVideoStyle,
            hasMore = hasMore,
            nextOffset = nextOffset,
        )
    }

    /** 番茄书城分类列表（id -> 名称）。 */
    fun bookstoreCategories(session: TomatoSession): List<Pair<Int, String>> {
        val json = runCatching { bookstoreGet(session, "/reading/bookapi/category/list/v") }.getOrNull() ?: return emptyList()
        val data = json.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<Pair<Int, String>>()
        for (i in 0 until data.length()) {
            val row = data.optJSONObject(i) ?: continue
            val name = row.optString("name").trim()
            if (name.isNotBlank()) out += (row.optInt("id", i + 1) to name)
        }
        return out
    }

    /** 番茄书籍搜索（search/tab/v 的综合/小说结果里的书籍单元格）。 */
    fun searchBooks(session: TomatoSession, query: String, offset: Int = 0): List<TomatoBook> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val json =
            bookstoreGet(
                session,
                "/reading/bookapi/search/tab/v",
                mapOf(
                    "query" to q,
                    "offset" to offset.coerceAtLeast(0).toString(),
                    "count" to "10",
                    "tab_name" to "store",
                    "bookstore_tab" to "2",
                    "user_is_login" to "1",
                    "bookshelf_search_plan" to "4",
                    "search_source" to "1",
                    "use_correct" to "true",
                ),
            )
        val tabs = json.optJSONArray("search_tabs") ?: return emptyList()
        var target: JSONObject? = null
        for (i in 0 until tabs.length()) {
            val t = tabs.optJSONObject(i) ?: continue
            if (t.optInt("tab_type") == 1 && (t.optJSONArray("data")?.length() ?: 0) > 0) {
                target = t
                break
            }
        }
        if (target == null) {
            for (i in 0 until tabs.length()) {
                val t = tabs.optJSONObject(i) ?: continue
                if (t.optInt("tab_type") == 11) {
                    target = t
                    break
                }
            }
        }
        if (target == null && tabs.length() > 0) target = tabs.optJSONObject(0)
        val rows = target?.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<TomatoBook>()
        val seen = mutableSetOf<String>()
        for (i in 0 until rows.length()) {
            val cell = rows.optJSONObject(i) ?: continue
            val books = parseBookArray(cell.optJSONArray("book_data"))
            if (books.isNotEmpty()) {
                books.forEach { if (seen.add(it.id)) out += it }
                continue
            }
            // 有些书籍单元格没有 book_data，给 book_id + 高亮标题，补一个最小书本对象。
            val id = cell.opt("book_id")?.toString()?.trim().orEmpty()
            val title =
                cell.optJSONObject("search_high_light")?.optJSONObject("title")?.optString("text").orEmpty().trim()
            if (id.matches(Regex("[0-9]{1,30}")) && title.isNotBlank() && seen.add(id)) {
                out += TomatoBook(id = id, title = title)
            }
        }
        return out
    }

    /** 发布段评（写操作：会真实提交到番茄账号）。返回新评论编号（如有）。 */
    fun publishParagraphComment(
        session: TomatoSession,
        bookId: String,
        itemId: String,
        paragraphIndex: Int,
        paragraphText: String,
        text: String,
        itemVersion: String = "1",
        images: List<TomatoUploadedImage> = emptyList(),
        groupId: String = "",
        signHeaders: ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? = null,
    ): String? {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        require(itemId.matches(Regex("[0-9]{1,30}"))) { "章节编号无效" }
        if (paragraphIndex < 0) throw TomatoNovelException("段落位置无效")
        val rawText = text.trim()
        if ((rawText.isEmpty() && images.isEmpty()) || rawText.length > 500) throw TomatoNovelException("段评需为 1–500 字")
        // 官方接口要求文本非空；纯图片段评用一个零宽字符占位，避免服务端报“评论文本为空”。
        val trimmed = if (rawText.isEmpty() && images.isNotEmpty()) "\u200B" else rawText
        val content = paragraphText.trim()
        val pos =
            JSONObject()
                .put("start_para_index", paragraphIndex)
                .put("end_para_index", paragraphIndex)
                .put("start_word_pos", 0)
                .put("end_word_pos", content.length.coerceAtLeast(1))
                .put("start_media_index", 0)
                .put("end_media_index", 0)
        val payload =
            JSONObject()
                .put("group_id", groupId.ifBlank { itemId })
                .put("book_id", bookId)
                .put("service_id", 1)
                .put("comment_type", 0)
                .put("text", trimmed)
                .put("para_content", content)
                .put("item_version", itemVersion.ifBlank { "1" })
                .put("comment_pos", pos)
        if (images.isNotEmpty()) {
            val arr = JSONArray()
            images.forEach { img ->
                arr.put(
                    JSONObject()
                        .put("web_uri", img.url)
                        .put("width", img.width)
                        .put("height", img.height)
                        .put("format", img.format)
                        .put("is_animated", false),
                )
            }
            payload.put("image_data", arr)
        }
        val json =
            if (signHeaders != null) {
                // 使用番茄小说官方设备参数（1967）+ 黑盒签名 + gzip/X-SS-STUB 提交，身份与官方 App 一致。
                signedOfficialRequest(
                    "api5-normal-sinfonlinea.fqnovel.com",
                    "/reading/ugc/novel_comment/add/v",
                    session,
                    emptyMap(),
                    signHeaders,
                    bodyJson = payload,
                )
            } else {
                signedPost(
                    "api5-normal-sinfonlinea.fqnovel.com",
                    "/reading/ugc/novel_comment/add/v",
                    session,
                    AID_8662,
                    payload.toString().toByteArray(Charsets.UTF_8),
                    extraHeaders =
                        mapOf(
                            "Accept" to "application/json; charset=utf-8",
                            "x-tt-request-tag" to "t=0;n=0",
                            "passport-sdk-version" to "50561",
                            "sdk-version" to "2",
                            "x-xs-from-web" to "0",
                        ),
                )
            }
        return json.optJSONObject("data")?.optString("comment_id").orEmpty().ifBlank { null }
    }

    /** 本章各段落段评数量：paraIndex -> 段评数。 */
    fun paragraphCommentCounts(
        session: TomatoSession,
        bookId: String,
        itemId: String,
        itemVersion: String,
    ): Map<Int, Int> {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        require(itemId.matches(Regex("[0-9]{1,30}"))) { "章节编号无效" }
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/ugc/idea/list/v",
                session,
                AID_8662,
                mapOf("book_id" to bookId, "item_id" to itemId, "item_version" to itemVersion),
            )
        val data = json.optJSONObject("data")?.optJSONObject("idea_data") ?: return emptyMap()
        val out = mutableMapOf<Int, Int>()
        val keys = data.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val index = key.toIntOrNull() ?: continue
            val count = data.optJSONObject(key)?.optInt("idea_count", 0) ?: 0
            if (count > 0) out[index] = count
        }
        return out
    }

    /** 指定段落的段评列表。 */
    fun paragraphComments(
        session: TomatoSession,
        bookId: String,
        itemId: String,
        itemVersion: String,
        paraIndex: Int,
        offset: Int = 0,
        count: Int = 20,
    ): TomatoParagraphComments {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        require(itemId.matches(Regex("[0-9]{1,30}"))) { "章节编号无效" }
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/ugc/idea/comment_list/v",
                session,
                AID_1967,
                mapOf(
                    "book_id" to bookId,
                    "item_id" to itemId,
                    "item_version" to itemVersion,
                    "para_index" to paraIndex.coerceAtLeast(0).toString(),
                    "offset" to offset.coerceAtLeast(0).toString(),
                    "count" to count.coerceIn(1, 50).toString(),
                ),
            )
        val data = json.optJSONObject("data") ?: return TomatoParagraphComments(emptyList(), "", false, 0)
        val rows = data.optJSONArray("comments") ?: JSONArray()
        val items = mutableListOf<TomatoParagraphComment>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val user = row.optJSONObject("user_info")
            val content = cleanQuoted(row.optString("text"))
            if (content.isBlank()) continue
            val rawTime = row.optString("create_timestamp").toLongOrNull() ?: row.optLong("create_timestamp", 0L)
            items +=
                TomatoParagraphComment(
                    id = row.optString("comment_id"),
                    userName = user?.optString("user_name").orEmpty().ifBlank { "番茄用户" },
                    userAvatar =
                        user?.optString("user_avatar").orEmpty()
                            .ifBlank { user?.optString("expand_user_avatar").orEmpty() },
                    content = content,
                    diggCount = row.optString("digg_count").toIntOrNull() ?: row.optInt("digg_count", 0),
                    replyCount = row.optString("reply_count").toIntOrNull() ?: row.optInt("reply_count", 0),
                    createdAt = if (rawTime in 1..9_999_999_999L) rawTime * 1000 else rawTime,
                    images = parseCommentImages(row),
                    replies = parseParagraphReplies(row),
                    groupId = row.opt("group_id")?.toString().orEmpty(),
                    serviceId = row.optString("service_id").toIntOrNull() ?: row.optInt("service_id", 1),
                )
        }
        var groupId = data.optString("group_id").trim()
        if (groupId.isBlank()) groupId = items.firstOrNull()?.groupId.orEmpty()
        if (groupId.isBlank()) {
            val bar = data.optJSONArray("scroll_bar")
            if (bar != null) {
                for (i in 0 until bar.length()) {
                    val schema = bar.optJSONObject(i)?.optString("schema").orEmpty()
                    val m = Regex("groupId=(\\d+)").find(schema)
                    if (m != null) {
                        groupId = m.groupValues[1]
                        break
                    }
                }
            }
        }
        return TomatoParagraphComments(
            items = items,
            paraContent = cleanQuoted(data.optString("para_src_content")),
            hasMore = data.optBoolean("has_more", false),
            count = data.optString("count").toIntOrNull() ?: data.optInt("count", items.size),
            groupId = groupId,
        )
    }

    /** 段评评论附带的图片列表（兼容 image_list / images / addition_comment 等结构）。 */
    private fun parseCommentImages(row: JSONObject): List<String> {
        val out = mutableListOf<String>()
        fun add(raw: String) {
            val u = raw.trim()
            if ((u.startsWith("http://") || u.startsWith("https://")) && u !in out) out += u
        }
        fun fromArray(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                when (val item = arr.opt(i)) {
                    is String -> add(item)
                    is JSONObject -> {
                        listOf("url", "web_url", "web_uri", "expand_web_url", "uri", "origin_url")
                            .forEach { key -> add(item.optString(key)) }
                    }
                }
            }
        }
        fromArray(row.optJSONArray("image_list"))
        fromArray(row.optJSONArray("images"))
        fromArray(row.optJSONArray("comment_images"))
        fromArray(row.optJSONArray("image_url"))
        fromArray(row.optJSONArray("expand_image_url"))
        fromArray(row.optJSONArray("image_data"))
        add(row.optString("image_url"))
        add(row.optString("expand_image_url"))
        listOf("addition_comment", "addition").forEach { key ->
            val obj = row.optJSONObject(key) ?: return@forEach
            fromArray(obj.optJSONArray("image_list"))
            fromArray(obj.optJSONArray("images"))
            fromArray(obj.optJSONArray("comment_images"))
            fromArray(obj.optJSONArray("image_url"))
            fromArray(obj.optJSONArray("expand_image_url"))
        }
        return out
    }

    /** 解析单条回复（NovelReply，兼容 user_info / reply_to_user_info / sub_reply / 图片字段）。 */
    private fun parseNovelReply(item: JSONObject): TomatoParagraphReply? {
        val user = item.optJSONObject("user_info") ?: item.optJSONObject("user")
        val content = cleanQuoted(item.optString("text").ifBlank { item.optString("content") })
        if (content.isBlank()) return null
        val rawTime = item.optString("create_timestamp").toLongOrNull() ?: item.optLong("create_timestamp", 0L)
        val toName = item.optJSONObject("reply_to_user_info")?.optString("user_name").orEmpty().trim()
        val subs = mutableListOf<TomatoParagraphReply>()
        val subArr = item.optJSONArray("sub_reply")
        if (subArr != null) {
            for (i in 0 until subArr.length()) {
                val sub = subArr.optJSONObject(i) ?: continue
                parseNovelReply(sub)?.let { subs += it }
            }
        }
        return TomatoParagraphReply(
            id =
                item.optString("reply_id").ifBlank {
                    item.optString("comment_id").ifBlank { item.optString("id") }
                },
            userName = user?.optString("user_name").orEmpty().ifBlank { "番茄用户" },
            userAvatar =
                user?.optString("user_avatar").orEmpty()
                    .ifBlank { user?.optString("expand_user_avatar").orEmpty() },
            content = content,
            images = parseCommentImages(item),
            createdAt = if (rawTime in 1..9_999_999_999L) rawTime * 1000 else rawTime,
            replyToName = toName,
            subReplies = subs,
        )
    }

    /** 段评评论的回复列表（兼容 reply_list / reply_comments / preview_reply_list）。 */
    private fun parseParagraphReplies(row: JSONObject): List<TomatoParagraphReply> {
        val arr =
            row.optJSONArray("reply_list")
                ?: row.optJSONArray("reply_comments")
                ?: row.optJSONArray("preview_reply_list")
                ?: return emptyList()
        val out = mutableListOf<TomatoParagraphReply>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseNovelReply(item)?.let { out += it }
        }
        return out
    }

    /** 段评评论回复列表接口（/reading/ugc/reply/item_detail/v）。 */
    fun paragraphReplies(
        session: TomatoSession,
        bookId: String,
        commentId: String,
        groupId: String,
        serviceId: Int = 1,
        offset: Int = 0,
        count: Int = 20,
    ): TomatoParagraphReplies {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        val params =
            linkedMapOf(
                "book_id" to bookId,
                "comment_id" to commentId,
                "offset" to offset.coerceAtLeast(0).toString(),
                "count" to count.coerceIn(1, 50).toString(),
            )
        if (groupId.isNotBlank()) params["group_id"] = groupId
        params["service_id"] = serviceId.toString()
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/ugc/reply/item_detail/v",
                session,
                AID_1967,
                params,
            )
        val data = json.optJSONObject("data") ?: return TomatoParagraphReplies()
        val arr = data.optJSONArray("reply_list") ?: JSONArray()
        val items = mutableListOf<TomatoParagraphReply>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseNovelReply(item)?.let { items += it }
        }
        val next =
            data.optString("next_offset").toIntOrNull()
                ?: data.optInt("next_offset", offset + items.size)
        return TomatoParagraphReplies(
            items = items,
            count = data.optString("count").toIntOrNull() ?: data.optInt("count", items.size),
            hasMore = data.optBoolean("has_more", false),
            nextOffset = next,
        )
    }

    /** 原包在线字体列表。 */
    fun fontTypes(session: TomatoSession): List<TomatoFontType> {
        val json =
            signedGet(
                "api5-normal-sinfonlinea.fqnovel.com",
                "/reading/reader/font/get_font_types/v",
                session,
                AID_8662,
            )
        val rows = json.optJSONArray("data") ?: return emptyList()
        val out = mutableListOf<TomatoFontType>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            out +=
                TomatoFontType(
                    id = row.optInt("reader_font_id", 0),
                    title = row.optString("font_title"),
                    fileSize = row.optString("file_size"),
                    fileUrl = row.optString("file_url"),
                    fontPic = row.optString("font_pic"),
                    regularFileName = row.optString("regular_file_name"),
                    regularName = row.optString("regular_name"),
                    fontFamily = row.optString("font_family"),
                )
        }
        return out
    }

    /**
     * 走黑盒官方签名（X-Perseus 等）的请求；签名后不再改动 URL 与请求头。
     * 设备参数/UA/头须与 MetasecSigner 初始化配置一致（1967 / SM-S9260 / 7.5.1.32），
     * 否则服务端会返回 HTTP 200 空响应。
     */
    private fun signedOfficialRequest(
        host: String,
        path: String,
        session: TomatoSession,
        params: Map<String, String>,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
        bodyJson: JSONObject? = null,
        includeCookie: Boolean = true,
    ): JSONObject {
        val cookie = session.cookie
        if (includeCookie && cookie.isBlank()) throw TomatoNovelException("请先登录番茄账号")
        val now = clock()
        val values = linkedMapOf<String, String>()
        values += params
        values.putAll(OFFICIAL_DEVICE_VALUES)
        values["_rticket"] = now.toString()
        val query = values.entries.joinToString("&") { (k, v) -> "${uriEncode(k)}=${uriEncode(v)}" }
        val url = "https://$host$path?$query"
        val rawBody = bodyJson?.toString()?.toByteArray(Charsets.UTF_8)
        val gzBody = rawBody?.let { gzip(it) }
        val base =
            mutableListOf(
                "User-Agent" to OFFICIAL_UA,
                "x-ss-dp" to "1967",
                "Accept" to "application/json; charset=utf-8,application/x-protobuf",
                "X-Xs-From-Web" to "0",
                "Content-Type" to "application/json; charset=utf-8",
                "X-SS-REQ-TICKET" to now.toString(),
                "x-reading-request" to "$now-${(now % 100000000).toInt().coerceAtLeast(1)}",
                "x-vc-bdturing-sdk-version" to "4.0.3.cn",
                "sdk-version" to "2",
                "passport-sdk-version" to "5051455",
                "lc" to "101",
                "x-tt-store-region" to "cn-nm",
                "x-tt-store-region-src" to "did",
            )
        if (includeCookie) {
            base += "Cookie" to cookie
        }
        if (gzBody != null) {
            base += "Content-Encoding" to "gzip"
            base += "X-SS-STUB" to md5Upper(gzBody)
        }
        val signed = signHeaders(url, base) ?: throw TomatoNovelException("请求签名失败")
        val builder = Request.Builder().url(url)
        base.forEach { (k, v) -> builder.header(k, v) }
        signed.forEach { (k, v) -> builder.header(k, v) }
        if (gzBody != null) {
            builder.post(gzBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
        } else {
            builder.get()
        }
        return executeJson(builder.build())
    }

    /** 官方云端阅读进度解析结果。 */
    data class CloudProgress(val chapterIndex: Int, val pageProgressRate: Float, val readAtMs: Long)

    /** 解析 read_progress/get 响应；云端没有该书进度时返回 null。 */
    fun parseCloudProgress(json: JSONObject?): CloudProgress? {
        if (json == null) return null
        val data = json.optJSONArray("data") ?: return null
        val row = data.optJSONObject(0) ?: return null
        val order =
            row.optString("real_chapter_order").toIntOrNull()
                ?: row.optInt("real_chapter_order", 0)
        if (order <= 0) return null
        val ts =
            row.optString("read_timestamp_ms").toLongOrNull()
                ?: row.optLong("read_timestamp_ms", 0L)
        val rate =
            row.optString("page_progress_rate").toFloatOrNull()
                ?: row.optDouble("page_progress_rate", 0.0).toFloat()
        return CloudProgress(order - 1, rate.coerceIn(0f, 1f), ts)
    }

    private fun signedGetOfficial(
        host: String,
        path: String,
        session: TomatoSession,
        aid: TomatoAid,
        params: Map<String, String>,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
    ): JSONObject = signedOfficialRequest(host, path, session, params, signHeaders)

    private fun uriEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20").replace("%7E", "~")

    private fun md5Upper(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("MD5").digest(bytes)
        return digest.joinToString("") { "%02X".format(it) }
    }

    /** 官方单书进度详情（read_progress/get）。 */
    fun readingProgressDetail(
        session: TomatoSession,
        bookId: String,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
    ): JSONObject {
        val idValue: Any = bookId.toLongOrNull() ?: bookId
        val body =
            JSONObject().put(
                "book_ids",
                JSONObject().put("1", JSONArray()).put("0", JSONArray().put(idValue)),
            )
        return signedOfficialRequest(
            "api5-normal-sinfonlineb.fqnovel.com",
            "/reading/bookapi/read_progress/get/v",
            session,
            emptyMap(),
            signHeaders,
            bodyJson = body,
        )
    }

    /** 上传阅读进度（read_progress/upload），让官方与本地互相同步。 */
    fun uploadReadingProgress(
        session: TomatoSession,
        bookId: String,
        chapterItemId: String,
        chapterIndex: Int,
        totalChapters: Int,
        paragraphIndex: Int,
        paragraphCount: Int,
        readAtMs: Long,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
    ): JSONObject {
        val total = totalChapters.coerceAtLeast(1)
        val progressRate = ((chapterIndex + 1).toDouble() / total).toString()
        val pageRate =
            if (paragraphCount > 0) {
                ((paragraphIndex + 1).toDouble() / paragraphCount).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
        val itemProgress = pageRate * 100.0
        val containerIndex = 10000
        val book =
            JSONObject()
                .put("book_id", bookId)
                .put("book_type", 0)
                .put("channel_id", 0)
                .put("check_timestamp", false)
                .put("cur_channel_id", 0)
                .put("current_play_time", 0)
                .put("genre_type", 0)
                .put("is_local_book", false)
                .put("item_id", chapterItemId)
                .put("item_progress_rate", itemProgress.toString())
                .put("listen_and_read", false)
                .put("page_index", 0)
                .put("page_progress_rate", pageRate)
                .put("paragraph_id", containerIndex.toString())
                .put("paragraph_offset", 0)
                .put(
                    "progress_pos_info_v2",
                    JSONObject()
                        .put("start_container_index", containerIndex)
                        .put("start_element_index", 0)
                        .put("start_element_offset", 0),
                )
                .put("progress_rate", progressRate)
                .put("progress_type", 0)
                .put("read_timestamp_ms", readAtMs)
                .put("tone_id", -1)
        val body = JSONObject().put("books", JSONArray().put(book))
        return signedOfficialRequest(
            "api5-normal-sinfonlineb.fqnovel.com",
            "/reading/bookapi/read_progress/upload/v",
            session,
            emptyMap(),
            signHeaders,
            bodyJson = body,
        )
    }

    /** 阅读页「改编剧场」：官方 plan/v:version 面板，X-Perseus 等签名头由调用方黑盒生成。 */
    fun adaptationPanel(
        session: TomatoSession,
        bookId: String,
        signHeaders: (String, List<Pair<String, String>>) -> List<Pair<String, String>>?,
    ): TomatoAdaptation {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        val host = "api5-normal-sinfonlineb.fqnovel.com"
        val now = clock()
        val path =
            ADAPTATION_PLAN_PATH_TEMPLATE
                .replace("__BOOK_ID__", bookId)
                .replace("__RTICKET__", now.toString())
        val url = "https://$host$path"
        val base =
            mutableListOf(
                "X-Xs-From-Web" to "0",
                "Content-Type" to "application/json; charset=utf-8",
                "X-SS-REQ-TICKET" to now.toString(),
                "x-vc-bdturing-sdk-version" to "4.0.3.cn",
                "sdk-version" to "2",
                "passport-sdk-version" to "5051455",
                "lc" to "101",
                "x-tt-store-region" to "cn-nm",
                "x-tt-store-region-src" to "did",
                "User-Agent" to
                    "com.dragon.read/75132 (Linux; U; Android 12; zh_CN_#Hans; SM-S9260; Build/V417IR;tt-ok/3.12.13.20)",
                "Cookie" to session.cookie,
            )
        val signed = signHeaders(url, base) ?: throw TomatoNovelException("请求签名失败")
        val builder = Request.Builder().url(url)
        base.forEach { (k, v) -> builder.header(k, v) }
        signed.forEach { (k, v) -> builder.header(k, v) }
        return parseAdaptationPanel(executeJson(builder.get().build()))
    }

    private fun parseAdaptationPanel(json: JSONObject): TomatoAdaptation {
        fun cleanText(raw: String): String =
            runCatching { Jsoup.parse(raw).text() }.getOrDefault(raw).trim()
        fun typeLabel(raw: Int): String =
            when (raw) {
                1, 2, 7, 1002 -> "短剧"
                1004, 1007 -> "漫剧"
                5, 1014 -> "电影"
                6 -> "电视剧"
                else -> "剧集"
            }
        data class VideoRow(
            val seriesId: String,
            val vid: String,
            val title: String,
            val cover: String,
            val episodeCount: Int,
            val contentType: Int,
        )
        val versions = mutableListOf<TomatoAdaptationVersion>()
        val others = mutableListOf<TomatoAdaptationOther>()
        val seenVersions = linkedSetOf<String>()
        val seenOthers = linkedSetOf<String>()
        fun addVersion(v: VideoRow) {
            if (v.seriesId in seenOthers) return
            if (!seenVersions.add(v.seriesId)) return
            versions +=
                TomatoAdaptationVersion(
                    videoVersionId = v.seriesId,
                    title = v.title,
                    cover = v.cover,
                    subTitles = listOf(if (v.episodeCount > 0) "共${v.episodeCount}集" else ""),
                )
        }
        fun addOther(v: VideoRow) {
            if (v.seriesId in seenVersions || !seenOthers.add(v.seriesId)) return
            val label = typeLabel(v.contentType)
            others +=
                TomatoAdaptationOther(
                    videoSeriesId = v.seriesId,
                    title = v.title,
                    subTitle = label + if (v.episodeCount > 0) " · 共${v.episodeCount}集" else "",
                    contentType = label,
                )
        }
        fun walk(node: JSONObject, group: String) {
            val name = node.optString("cell_name")
            val g =
                when {
                    name.contains("系列剧") -> "version"
                    name.contains("其他改编") || name.contains("其他版本") -> "other"
                    else -> group
                }
            val arr = node.optJSONArray("video_data")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val v = arr.optJSONObject(i) ?: continue
                    val detail = v.optJSONObject("video_detail")
                    val sid = v.optString("series_id").ifBlank { detail?.optString("series_id").orEmpty() }.trim()
                    if (!sid.matches(Regex("[0-9]{6,30}"))) continue
                    val title = v.optString("title").ifBlank { detail?.optString("series_title").orEmpty() }.trim()
                    if (title.contains("真人讲书") || title.contains("真人听书") || title.contains("讲书") || title.contains("听书")) continue
                    val cover = v.optString("cover").ifBlank { detail?.optString("series_cover").orEmpty() }.trim()
                    val ep = v.optInt("episode_cnt", 0).let { if (it > 0) it else detail?.optInt("episode_cnt", 0) ?: 0 }
                    val ct = v.optInt("content_type", 0).let { if (it > 0) it else detail?.optInt("content_type", 0) ?: 0 }
                    if (ct == 1003) continue
                    val row = VideoRow(sid, v.optString("vid").trim(), cleanText(title), cover, ep, ct)
                    if (g == "other") addOther(row) else addVersion(row)
                }
            }
            val children = node.optJSONArray("cell_data")
            if (children != null) {
                for (i in 0 until children.length()) {
                    children.optJSONObject(i)?.let { walk(it, g) }
                }
            }
        }
        val data = json.optJSONArray("data")
        if (data != null) {
            for (i in 0 until data.length()) data.optJSONObject(i)?.let { walk(it, "") }
        }
        return TomatoAdaptation(
            videoVersionId = versions.firstOrNull()?.videoVersionId.orEmpty(),
            versions = versions,
            others = others,
        )
    }

    /** 阅读页「改编剧场」：通过搜索接口获取相关改编剧集（只取剧集，不含真人讲书）。 */
    fun relatedVideo(
        session: TomatoSession,
        bookId: String,
        videoVersionId: String = "",
        query: String = "",
    ): TomatoAdaptation {
        require(bookId.matches(Regex("[0-9]{1,30}"))) { "书籍编号无效" }
        val keyword = query.trim().ifBlank { videoVersionId.trim() }
        if (keyword.isBlank()) return TomatoAdaptation()
        val json =
            runCatching {
                signedGet(
                    "api5-normal-sinfonlineb.fqnovel.com",
                    "/reading/bookapi/search/tab/v",
                    session,
                    AID_8662,
                    mapOf(
                        "query" to keyword,
                        "offset" to "0",
                        "count" to "0",
                        "tab_name" to "store",
                        "bookstore_tab" to "2",
                        "user_is_login" to "0",
                        "bookshelf_search_plan" to "4",
                        "search_source" to "1",
                        "use_correct" to "true",
                    ),
                )
            }.getOrNull() ?: return TomatoAdaptation()
        val tabs = json.optJSONArray("search_tabs") ?: return TomatoAdaptation()
        var tab: JSONObject? = null
        for (i in 0 until tabs.length()) {
            val t = tabs.optJSONObject(i) ?: continue
            if (tab == null || t.optInt("tab_type", 0) == 11) {
                tab = t
                if (t.optInt("tab_type", 0) == 11) break
            }
        }
        val rows = tab?.optJSONArray("data") ?: return TomatoAdaptation()
        fun cleanText(raw: String): String =
            runCatching { Jsoup.parse(raw).text() }.getOrDefault(raw).trim()

        fun typeLabel(raw: Int): String =
            when (raw) {
                1, 2, 7, 1002 -> "短剧"
                1004, 1007 -> "漫剧"
                5, 1014 -> "电影"
                6 -> "电视剧"
                else -> "剧集"
            }

        data class VideoRow(
            val seriesId: String,
            val vid: String,
            val title: String,
            val cover: String,
            val episodeCount: Int,
            val contentType: Int,
        )

        fun parseVideoRows(holder: JSONObject): List<VideoRow> {
            val out = mutableListOf<VideoRow>()
            val arr = holder.optJSONArray("video_data") ?: return out
            for (i in 0 until arr.length()) {
                val v = arr.optJSONObject(i) ?: continue
                val detail = v.optJSONObject("video_detail")
                val sid = v.optString("series_id").ifBlank { detail?.optString("series_id").orEmpty() }.trim()
                if (!sid.matches(Regex("[0-9]{6,30}"))) continue
                val title =
                    v.optString("title").ifBlank { detail?.optString("series_title").orEmpty() }.trim()
                if (title.contains("真人讲书") || title.contains("真人听书") || title.contains("讲书") || title.contains("听书")) continue
                val cover =
                    v.optString("cover").ifBlank { detail?.optString("series_cover").orEmpty() }.trim()
                val ep =
                    v.optInt("episode_cnt", 0).let { if (it > 0) it else detail?.optInt("episode_cnt", 0) ?: 0 }
                val ct =
                    v.optInt("content_type", 0).let { if (it > 0) it else detail?.optInt("content_type", 0) ?: 0 }
                if (ct == 1003) continue
                out += VideoRow(sid, v.optString("vid").trim(), cleanText(title), cover, ep, ct)
            }
            return out
        }

        val versions = mutableListOf<TomatoAdaptationVersion>()
        val others = mutableListOf<TomatoAdaptationOther>()
        val seenVersions = linkedSetOf<String>()
        val seenOthers = linkedSetOf<String>()

        fun addVersion(v: VideoRow) {
            if (seenOthers.remove(v.seriesId)) {
                // 如果先被放到其他改编，后续系列剧命中则改归系列剧
            }
            if (!seenVersions.add(v.seriesId)) return
            versions +=
                TomatoAdaptationVersion(
                    videoVersionId = v.seriesId,
                    title = v.title,
                    cover = v.cover,
                    subTitles = listOf(if (v.episodeCount > 0) "共${v.episodeCount}集" else ""),
                )
        }

        fun addOther(v: VideoRow) {
            if (v.seriesId in seenVersions || !seenOthers.add(v.seriesId)) return
            val label = typeLabel(v.contentType)
            others +=
                TomatoAdaptationOther(
                    videoSeriesId = v.seriesId,
                    title = v.title,
                    subTitle = label + if (v.episodeCount > 0) " · 共${v.episodeCount}集" else "",
                    contentType = label,
                )
        }

        fun collectCells(holder: JSONObject, group: String) {
            val lynx = holder.optString("lynx_data").trim()
            if (lynx.startsWith("{")) {
                val parsed = runCatching { JSONObject(lynx) }.getOrNull()
                if (parsed != null) {
                    val g =
                        when {
                            parsed.optString("cell_name").contains("系列剧") -> "版本"
                            parsed.optString("cell_name").contains("其他") -> "其他"
                            else -> group
                        }
                    collectCells(parsed, g)
                }
            }
            val cellData = holder.optJSONArray("cell_data")
            if (cellData != null) {
                for (j in 0 until cellData.length()) {
                    val child = cellData.optJSONObject(j) ?: continue
                    val childGroup =
                        when {
                            child.optString("cell_name").contains("系列剧") -> "版本"
                            child.optString("cell_name").contains("其他") -> "其他"
                            else -> group
                        }
                    collectCells(child, childGroup)
                }
            }
            val rowsHere = parseVideoRows(holder)
            if (rowsHere.isNotEmpty()) {
                when (group) {
                    "版本" -> rowsHere.forEach(::addVersion)
                    "其他" -> rowsHere.forEach(::addOther)
                    else -> rowsHere.forEach(::addVersion)
                }
            }
        }

        // 搜索综合结果中，系列剧/其他版本 cell 与命中的作品绑定；首个匹配标题的 369 cell 是第 1 季。
        val keywordNorm = keyword.lowercase().replace(" ", "")
        for (i in 0 until rows.length()) {
            val cell = rows.optJSONObject(i) ?: continue
            val name = cell.optString("cell_name")
            val showType = cell.optInt("show_type", 0)
            when {
                name.contains("系列剧") -> collectCells(cell, "版本")
                name.contains("其他版本") || name.contains("其他改编") -> collectCells(cell, "其他")
                showType == 369 -> {
                    val direct = parseVideoRows(cell)
                    val first = direct.firstOrNull() ?: continue
                    val titleNorm = first.title.lowercase().replace(" ", "")
                    val highlight = cell.optJSONObject("search_high_light")
                    val aliasNorm =
                        highlight?.optJSONObject("alias_name")?.optString("text").orEmpty().lowercase().replace(" ", "")
                    val tiedToQuery =
                        titleNorm == keywordNorm || titleNorm.contains(keywordNorm) || keywordNorm.contains(titleNorm) ||
                            aliasNorm == keywordNorm || aliasNorm.contains(keywordNorm) || keywordNorm.contains(aliasNorm)
                    if (tiedToQuery) addVersion(first)
                }
            }
        }
        // 其他版本 cell 里可能附带原著的 book_data（含 book_id），已由上面 group 处理 natural 过滤。
        return TomatoAdaptation(
            videoVersionId = versions.firstOrNull()?.videoVersionId.orEmpty(),
            versions = versions,
            others = others,
        )
    }

    private fun fetchChapterHtml(
        session: TomatoSession,
        bookId: String,
        itemId: String,
        keyHex: String,
    ): String? {
        val json =
            signedGetWithFallback(
                CONTENT_HOSTS,
                "/reading/reader/full/v/",
                session,
                AID_8662,
                mapOf(
                    "book_id" to bookId,
                    "item_id" to itemId,
                    "key_register_ts" to "0",
                    "req_type" to "0",
                    "novel_text_type" to "0",
                    "unlock_mode" to "0",
                ),
                omitIid = true,
            )
        val data = json.optJSONObject("data") ?: return null
        val content = data.optString("content")
        if (content.isBlank() || content == "Invalid") return null
        return runCatching { decryptContent(content, keyHex) }.getOrNull()
    }

    private var cachedKeyHex: String? = null
    private var cachedKeyIdentity: String? = null
    private var cachedKeyAt: Long = 0L

    private fun registerKey(session: TomatoSession, force: Boolean = false): String {
        val userId = session.profile.userId
        val deviceId = session.device.deviceId
        val identity = "$userId:$deviceId"
        val now = clock()
        if (!force) {
            val cached = cachedKeyHex
            if (cached != null && cachedKeyIdentity == identity && now - cachedKeyAt < 30 * 60_000L) return cached
        }
        val content = encryptKeyContent(deviceId, userId)
        val body =
            JSONObject()
                .put("content", content)
                .put("keyver", 1)
                .toString()
                .toByteArray(Charsets.UTF_8)
        val json =
            signedPostWithFallback(
                CONTENT_HOSTS,
                "/reading/crypt/registerkey",
                session,
                AID_8662,
                body,
            )
        val data = json.optJSONObject("data") ?: throw TomatoNovelException("正文密钥为空")
        val key = data.optString("key")
        if (key.isBlank()) throw TomatoNovelException("正文密钥为空")
        val decrypted = decryptKey(key)
        cachedKeyHex = decrypted
        cachedKeyIdentity = identity
        cachedKeyAt = now
        return decrypted
    }

    private fun encryptKeyContent(deviceId: String, userId: String): String {
        val iv = UUID.randomUUID().toString().replace("-", "").take(16).toByteArray(Charsets.UTF_8)
        val plain = ByteArrayOutputStream()
        plain.write(le64(deviceId))
        plain.write(le64(userId))
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(CONTENT_KEY, "AES"),
            IvParameterSpec(iv),
        )
        val encrypted = cipher.doFinal(plain.toByteArray())
        return Base64.getEncoder().encodeToString(iv + encrypted)
    }

    private fun decryptKey(value: String): String {
        val raw = Base64.getDecoder().decode(value)
        if (raw.size <= 16) throw TomatoNovelException("正文密钥格式异常")
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(CONTENT_KEY, "AES"), IvParameterSpec(raw.copyOfRange(0, 16)))
        val plain = cipher.doFinal(raw, 16, raw.size - 16)
        if (plain.size < 16) throw TomatoNovelException("正文密钥长度异常")
        return plain.copyOfRange(0, 16).joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    private fun decryptContent(content: String, keyHex: String): String {
        val raw = Base64.getDecoder().decode(content)
        if (raw.size <= 16) throw TomatoNovelException("正文密文格式异常")
        val key = keyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(raw.copyOfRange(0, 16)))
        var bytes = cipher.doFinal(raw, 16, raw.size - 16)
        if (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
            bytes = GZIPInputStream(bytes.inputStream()).use { it.readBytes() }
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun le64(value: String): ByteArray {
        val number = value.toLongOrNull() ?: 0L
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(number).array()
    }

    private fun gzip(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(data) }
        return out.toByteArray()
    }

    private fun extractCommentId(schema: String): String {
        if (schema.isBlank()) return ""
        val decoded = runCatching { java.net.URLDecoder.decode(schema, "UTF-8") }.getOrDefault(schema)
        val patterns =
            listOf(
                Regex("""[?&]commentId=([0-9]+)"""),
                Regex(""""commentId"\s*:\s*"?([0-9]+)"""),
                Regex("""comment_id=([0-9]+)"""),
            )
        for (pattern in patterns) {
            val match = pattern.find(decoded) ?: pattern.find(schema)
            if (match != null) return match.groupValues[1]
        }
        return ""
    }

    /** 从 sslocal 跳转 schema 的查询参数中取值（已 URL 解码）。 */
    private fun schemaQueryParam(schema: String, key: String): String {
        if (schema.isBlank()) return ""
        val query = schema.substringAfter('?', "").substringBefore('#')
        if (query.isBlank()) return ""
        val raw =
            query.split('&').firstOrNull { it.startsWith("$key=") || it.startsWith("$key%3D", ignoreCase = true) }
                ?.substringAfter('=')
                .orEmpty()
        return runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim()
    }

    /** 从 openParaCommentDialogParams 提取需要聚焦的评论/回复 id（优先 replyId）。 */
    private fun extractFocusCommentId(schema: String): String {
        if (schema.isBlank()) return ""
        val params = schemaQueryParam(schema, "openParaCommentDialogParams")
        if (params.isNotBlank()) {
            val fromJson =
                runCatching {
                    val obj = JSONObject(params)
                    val replyId = obj.optString("replyId").trim()
                    if (replyId.matches(Regex("[0-9]{1,30}"))) replyId else obj.optString("commentId").trim()
                }.getOrDefault("")
            if (fromJson.isNotBlank()) return fromJson
        }
        val decoded = runCatching { java.net.URLDecoder.decode(schema, "UTF-8") }.getOrDefault(schema)
        val replyMatch = Regex(""""replyId"\s*:\s*"?([0-9]+)""").find(decoded)
        if (replyMatch != null) return replyMatch.groupValues[1]
        return extractCommentId(schema)
    }

    /** 解析 schema 中 positionInfoV2.start_container_index（段评段落下标）。 */
    private fun parseStartContainerIndex(schema: String): Int {
        val raw = schemaQueryParam(schema, "positionInfoV2")
        if (raw.isBlank()) return -1
        return runCatching { JSONObject(raw).optInt("start_container_index", -1) }.getOrDefault(-1)
    }

    private fun cleanQuoted(value: String): String =
        value.trim().removeSurrounding("\"").replace("\\\"", "\"").replace("\\n", "\n")

    private fun parseMessageImages(obj: JSONObject?): List<String> {
        val ext = obj?.optJSONArray("body_ext") ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until ext.length()) {
            val node = ext.optJSONObject(i) ?: continue
            if (node.optInt("text_type", 0) != 8) continue
            val img = node.optJSONObject("image_data") ?: continue
            val url =
                listOf("web_uri", "web_url", "expand_web_url")
                    .map { img.optString(it).trim() }
                    .firstOrNull { it.startsWith("http") }
            if (!url.isNullOrBlank() && url !in out) out += url
        }
        return out
    }

    companion object {
        private val CONTENT_KEY =
            byteArrayOf(
                0xac.toByte(), 0x25, 0xc6.toByte(), 0x7d, 0xdd.toByte(), 0x8f.toByte(),
                0x38, 0xc1.toByte(), 0xb3.toByte(), 0x7a, 0x23, 0x48, 0x82.toByte(), 0x8e.toByte(),
                0x22, 0x2e,
            )
    }
}
