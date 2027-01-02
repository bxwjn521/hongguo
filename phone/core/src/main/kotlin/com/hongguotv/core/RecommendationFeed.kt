// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

// 推荐流接口适配：处理推荐请求、分页游标和内容结果。

import java.io.IOException
import java.util.UUID
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private const val RECENT_IMPR_LIMIT = 30
private const val MAX_REC_FILTER_RECORDS = 20
private const val REC_FILTER_QUERY_BYTES = 4 * 1024

/** Pagination cursor; only bounded, account/source-scoped snapshots are used for cold starts. */
class RecommendationCursor
constructor(
    @Volatile internal var session: String = "",
    @Volatile internal var offset: Int = 0,
) {
    internal val seen = linkedSetOf<String>()
    /** 真人/AI 单列流的过滤标识（官方以 recommend_group_id 作为 filter_ids）。 */
    internal val seenGroups = linkedSetOf<String>()
    /** 本次推荐轮次的会话 UUID，官方用于串联曝光与请求。 */
    @Volatile internal var sessionUuid: String = UUID.randomUUID().toString().lowercase()
    /** 最近展示过的 recommend_group_id，作为 recent_impr_gid 回传服务端。 */
    internal val recentImprGids = linkedSetOf<String>()
    /** 本会话服务端下发的 rec_filter_info 记录，原样回传给后续翻页。 */
    internal val pendingRecFilterInfo = linkedSetOf<String>()
    /** 已返回但尚未展示的卡片曝光元数据；仅内存，不落盘。 */
    private val pendingImpressions = linkedMapOf<String, RecommendationImpression>()
    internal var expectedPage = 1
    internal var lastPage = 0
    internal var lastResult: CatalogPage? = null
    internal data class CellFlow(val cellId: String, val planId: String, val versionTag: String)
    @Volatile internal var cellFlow: CellFlow? = null
    internal var needsBootstrap = false
    @Volatile internal var unsignedFallback = false
    @Volatile internal var signedProfile: PlaybackDeviceSession.Profile? = null

    internal fun restartServer() {
        session = ""
        offset = 0
        cellFlow = null
        needsBootstrap = false
        synchronized(pendingRecFilterInfo) { pendingRecFilterInfo.clear() }
    }

    internal fun rememberGroups(ids: Collection<String>) {
        val clean = ids.mapNotNull { raw ->
            val id = raw.trim()
            if (id.matches(Regex("[1-9][0-9]{0,29}"))) id else null
        }
        if (clean.isEmpty()) return
        synchronized(seenGroups) {
            seenGroups.addAll(clean)
            while (seenGroups.size > 540) seenGroups.remove(seenGroups.first())
        }
    }

    /** 官方翻页过滤标识：优先使用卡片 recommend_group_id，缺失时回退到作品 ID。 */
    internal fun filterIds(): List<String> {
        val groups = synchronized(seenGroups) { seenGroups.toList() }
        return (groups + seenIds().toList()).distinct()
    }

    internal fun registerImpressions(impressions: Collection<RecommendationImpression>) {
        if (impressions.isEmpty()) return
        synchronized(pendingImpressions) {
            for (item in impressions) pendingImpressions[item.seriesId] = item
            while (pendingImpressions.size > 540) pendingImpressions.remove(pendingImpressions.keys.first())
        }
    }

    /** 卡片真正展示给用户后取走其曝光元数据；同一张卡片只计一次曝光。 */
    fun takeImpression(seriesId: String): RecommendationImpression? {
        val impression = synchronized(pendingImpressions) { pendingImpressions.remove(seriesId) } ?: return null
        if (impression.groupId.isNotBlank()) {
            synchronized(recentImprGids) {
                recentImprGids.remove(impression.groupId)
                recentImprGids.add(impression.groupId)
                while (recentImprGids.size > RECENT_IMPR_LIMIT) recentImprGids.remove(recentImprGids.first())
            }
        }
        return impression
    }

    internal fun recentGids(): List<String> = synchronized(recentImprGids) { recentImprGids.toList() }

    internal fun recFilterRecords(): List<String> = synchronized(pendingRecFilterInfo) { pendingRecFilterInfo.toList() }

    internal fun updateRecFilters(records: Collection<String>, replace: Boolean) {
        val clean = records.map { it.trim() }.filter { it.isNotEmpty() }
        synchronized(pendingRecFilterInfo) {
            if (replace) pendingRecFilterInfo.clear()
            for (record in clean) {
                pendingRecFilterInfo.remove(record)
                pendingRecFilterInfo.add(record)
            }
            while (pendingRecFilterInfo.size > MAX_REC_FILTER_RECORDS) pendingRecFilterInfo.remove(pendingRecFilterInfo.first())
        }
    }

    fun nextBatch(restartSession: Boolean = false) =
        RecommendationCursor(if (restartSession) "" else session, if (restartSession) 0 else offset)
            .also {
                it.remember(seenIds())
                it.rememberGroups(seenGroups.toList())
                if (!restartSession) {
                    it.cellFlow = cellFlow
                    it.needsBootstrap = needsBootstrap
                    it.unsignedFallback = unsignedFallback
                    it.signedProfile = signedProfile
                    it.sessionUuid = sessionUuid
                    synchronized(recentImprGids) { it.recentImprGids.addAll(recentImprGids) }
                    synchronized(pendingRecFilterInfo) { it.pendingRecFilterInfo.addAll(pendingRecFilterInfo) }
                    synchronized(pendingImpressions) { it.pendingImpressions.putAll(pendingImpressions) }
                }
            }

    // UI 展示记录与后台分页共用集合；单独锁集合，不能让 UI 等待 page() 的网络锁。
    internal fun seenIds(): Set<String> = synchronized(seen) { seen.toSet() }

    internal fun remember(ids: Collection<String>) {
        synchronized(seen) {
            seen.addAll(ids)
            while (seen.size > 540) seen.remove(seen.first())
        }
    }

    /**
     * 冷启动续刷用的最小快照：分页会话、offset 与最近看过的 ID。不含任何凭据。
     *
     * 同进程可继续使用原服务端会话；跨进程或换注册身份后重读入口，
     * 保留最近去重记录，避免重新播放同一批冷启动作品。
     */
    fun snapshot(): String =
        JSONObject()
            .put("schema", 2)
            .put("unsignedFallback", unsignedFallback)
            .put("cellFlow", cellFlow?.let {
                JSONObject().put("cellId", it.cellId).put("planId", it.planId).put("versionTag", it.versionTag)
            })
            .put("session", session)
            .put("offset", offset)
            .put("expectedPage", expectedPage)
            .put("seen", JSONArray(seenIds().toList()))
            .put("seenGroups", JSONArray(seenGroups.toList()))
            .put("recentImprGids", JSONArray(recentGids()))
            .put("pendingRecFilterInfo", JSONArray(recFilterRecords()))
            .toString()

    /** 新推荐会话开始时，用本地已划过/已展示集合预热 seen，作为 filter_ids 传给服务端减少重复拉取。 */
    fun seedSeenIfEmpty(ids: Collection<String>) {
        val clean = ids.mapNotNull { raw ->
            val id = raw.trim()
            if (id.matches(Regex("[0-9]{1,30}"))) id else null
        }
        if (clean.isEmpty()) return
        synchronized(seen) {
            if (seen.isNotEmpty()) return
        }
        remember(clean.takeLast(500))
    }

    /** 记录一部已在首页展示过的作品；冷启动时用它跳过重复内容。 */
    fun markSeen(id: String) {
        if (id.isBlank() || id.length > 32) return
        remember(listOf(id))
    }

    /** 是否已经刷出进度（有服务端会话或非零 offset）；用于判断要不要接着上次继续。 */
    val hasProgress: Boolean
        get() = session.isNotEmpty() || offset > 0

    /** 恢复 [snapshot]；resumePage 用于兼容旧快照缺少 expectedPage 的情况。 */
    fun restore(value: String, resumePage: Int = 0): Boolean {
        val saved = runCatching { JSONObject(value) }.getOrNull() ?: return false
        val savedSession = saved.optString("session")
        val savedOffset = saved.optInt("offset", 0)
        if (savedSession.length > 4096 || savedOffset !in 0..1_000_000 ||
            savedSession.any { it == '\r' || it == '\n' || it == '\u0000' }) return false
        val savedFlow = saved.optJSONObject("cellFlow")
        val flow = savedFlow?.let {
            val cellId = it.optString("cellId")
            val planId = it.optString("planId")
            val versionTag = it.optString("versionTag")
            if (!cellId.matches(Regex("[1-9][0-9]{0,29}")) ||
                !planId.matches(Regex("[1-9][0-9]{0,29}")) ||
                versionTag.length > 4096 || versionTag.any { ch -> ch == '\r' || ch == '\n' || ch == '\u0000' }) return false
            CellFlow(cellId, planId, versionTag)
        }
        session = savedSession
        offset = savedOffset
        cellFlow = flow
        signedProfile = null
        unsignedFallback = saved.optBoolean("unsignedFallback", false)
        val savedExpectedPage = saved.optInt("expectedPage", 0).takeIf { it in 1..1_000_000 }
        val fallbackPage = resumePage.takeIf { it in 1..1_000_000 } ?: 1
        expectedPage = savedExpectedPage ?: fallbackPage
        lastPage = 0
        lastResult = null
        // 旧快照没有单列续刷信息，重新读取入口元数据但保留去重，不能一直沿用错误分页。
        needsBootstrap = saved.optInt("schema", 1) < 2 && hasProgress
        synchronized(seen) {
            seen.clear()
            saved.optJSONArray("seen")?.let { rows ->
                for (i in 0 until minOf(rows.length(), 540)) {
                    rows.optString(i).takeIf(String::isNotBlank)?.let { seen += it }
                }
            }
        }
        synchronized(seenGroups) {
            seenGroups.clear()
            saved.optJSONArray("seenGroups")?.let { rows ->
                for (i in 0 until minOf(rows.length(), 540)) {
                    rows.optString(i).takeIf { it.matches(Regex("[1-9][0-9]{0,29}")) }?.let { seenGroups += it }
                }
            }
        }
        synchronized(recentImprGids) {
            recentImprGids.clear()
            saved.optJSONArray("recentImprGids")?.let { rows ->
                for (i in 0 until minOf(rows.length(), RECENT_IMPR_LIMIT)) {
                    rows.optString(i).takeIf { it.matches(Regex("[1-9][0-9]{0,29}")) }?.let { recentImprGids += it }
                }
            }
        }
        synchronized(pendingRecFilterInfo) {
            pendingRecFilterInfo.clear()
            saved.optJSONArray("pendingRecFilterInfo")?.let { rows ->
                for (i in 0 until minOf(rows.length(), MAX_REC_FILTER_RECORDS)) {
                    val record = rows.optString(i).trim()
                    if (record.isNotEmpty() && record.length <= REC_FILTER_QUERY_BYTES) {
                        pendingRecFilterInfo.remove(record)
                        pendingRecFilterInfo.add(record)
                    }
                }
            }
        }
        synchronized(pendingImpressions) { pendingImpressions.clear() }
        return true
    }

    /**
     * A local starter page, with no persisted server session. The next read starts a new server
     * session at offset zero and filters these already-displayed IDs as usual.
     */
    @Synchronized
    fun restoreStarter(page: CatalogPage): Boolean {
        if (
            expectedPage != 1 ||
                lastPage != 0 ||
                offset != 0 ||
                session.isNotBlank() ||
                seenIds().isNotEmpty() ||
                page.items.isEmpty()
        )
            return false
        remember(page.items.map { it.id })
        lastResult = page
        lastPage = 1
        expectedPage = 2
        return true
    }
}

/** 有效推荐批次耗尽或连续重复，需要用户主动重新获取当前来源。 */
class NoNewRecommendationsException(val rememberedCount: Int = 0) : IOException("推荐接口未返回新作品，请稍后再试")

/** 官方推荐卡片的曝光统计元数据，仅内存用于曝光上报与推荐过滤回传，不落盘。 */
data class RecommendationImpression(
    val seriesId: String,
    val groupId: String,
    val recommendInfo: String,
    val contentType: Int = 1,
    val showType: Int = 407,
)

/** Official App feed, not the public website's sorted category list. */
class RecommendationFeed(
    private val http: OkHttpClient,
    private val account: AccountCredentials? = null,
    private val cursor: RecommendationCursor = RecommendationCursor(),
    private val category: DramaCategory? = null,
    private val playbackSession: PlaybackDeviceSession? = null,
    /** 番茄账号 Cookie：非空时使用番茄账号身份请求官方无限流（仅推荐标签使用）。 */
    private val tomatoCookie: String? = null,
    private val tomatoDevice: TomatoDevice? = null,
) {
    private val accountHttp =
        http.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build()

    // 真人/AI/推荐三个首页无限流统一使用官方 App 的单元续刷协议（tab/v1 + cell/change/v1）；
    // 漫剧不在首页无限流内，保持原有分类接口。
    private val useCellFlow = category != DramaCategory.COMIC
    private val feedTabType = when (category) {
        DramaCategory.REAL -> "39"
        else -> "16"
    }
    private val feedContentType: Int? = when (category) {
        DramaCategory.REAL -> 1
        DramaCategory.AI -> 1004
        else -> null
    }

    fun page(page: Int): CatalogPage =
        synchronized(cursor) {
            require(page in 1..100)
            if (page == cursor.lastPage) return@synchronized checkNotNull(cursor.lastResult)
            if (page != cursor.expectedPage) throw IOException("推荐已刷新，请重新获取")
            if (useCellFlow && cursor.needsBootstrap) cursor.restartServer()
            // 旧版真人/AI 分类分页游标切换为单元续刷协议时，重置旧 offset/session，保留已展示集合
            if (useCellFlow && cursor.cellFlow == null && (cursor.offset != 0 || cursor.session.isNotEmpty())) {
                cursor.session = ""
                cursor.offset = 0
            }
            repeat(3) { attempt ->
                val tomato = category == null && !tomatoCookie.isNullOrBlank()
                // 登录账号优先使用账号自身设备身份（与网页端/官方账号请求一致）以启用个性化推荐
                val accountIdentity = account?.let { creds ->
                    val deviceId = creds.deviceId.trim().ifBlank { creds.device["device_id"].orEmpty().trim() }
                    val installId = creds.installId.trim().ifBlank { creds.device["iid"].orEmpty().trim() }
                    val cdid = creds.device["cdid"].orEmpty().trim()
                    if (deviceId.matches(Regex("[1-9][0-9]{0,29}")) && installId.matches(Regex("[1-9][0-9]{0,29}"))) {
                        buildMap<String, String> {
                            put("device_id", deviceId)
                            put("iid", installId)
                            if (cdid.isNotBlank()) put("cdid", cdid)
                        }
                    } else null
                }
                val useAccountIdentity = !tomato && useCellFlow && !cursor.unsignedFallback &&
                    account != null && account.cookie.isNotBlank() && accountIdentity != null
                val signed = !tomato && useCellFlow && !cursor.unsignedFallback &&
                    (useAccountIdentity || playbackSession != null)
                val identity = if (signed && !useAccountIdentity) {
                    RequestScope.ensureActive()
                    playbackSession!!.profile(accountHttp).also {
                        RequestScope.ensureActive()
                        // 服务端分页会话随注册身份使用；换身份或进程恢复后重读入口，保留去重。
                        if (cursor.signedProfile !== it && cursor.hasProgress) cursor.restartServer()
                        cursor.signedProfile = it
                    }
                } else null
                val requestVersion = if (signed) "74332" else "73532"
                val params =
                    linkedMapOf(
                            "aid" to "8662",
                            "app_name" to "novelread",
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
                        )
                        .apply {
                            account?.let {
                                val allowed =
                                    setOf(
                                        "channel",
                                        "device_platform",
                                        "os",
                                        "ssmix",
                                        "device_type",
                                        "device_brand",
                                        "language",
                                        "os_api",
                                        "os_version",
                                        "resolution",
                                        "dpi",
                                        "ac",
                                    )
                                putAll(it.device.filterKeys { key -> key in allowed })
                                // 登录后不再带 device_id/iid：2026-11-03 实测带账号 Cookie 时
                                // 再塞登录用的固定设备号，feed 直接回 `110 ILLEGAL_ACCESS`；
                                // 只带 Cookie 返回 `0 SUCCESS`。设备身份由会话自身体现。
                            }
                            if (useAccountIdentity) accountIdentity?.let { putAll(it) }
                            val loggedIn =
                                if (tomato) !tomatoCookie.isNullOrBlank()
                                else account?.cookie?.isNotBlank() == true
                            put("user_is_login", if (loggedIn) "1" else "0")
                            if (useCellFlow) put("need_personal_recommend", "1")
                            put("version_code", requestVersion)
                            put("version_name", if (signed) "7.4.3.32" else "7.3.5.32")
                            put("manifest_version_code", requestVersion)
                            put("update_version_code", requestVersion)
                            put("tab_type", feedTabType)
                            put("bottom_tab_type", "7")
                            put("landing_bottom_tab_type", "7")
                            put("offset", cursor.offset.toString())
                            put("client_req_type", if (cursor.offset == 0) "1" else "2")
                            put("_rticket", System.currentTimeMillis().toString())
                            if (cursor.session.isNotEmpty()) put("session_id", cursor.session)
                        }
                // 主域之外再备两个可用的同族域名：110 一类校验/限流错误换路比反复打同一节点更容易
                // 逃出去（与播放接口的换路策略一致）。
                val host = FEED_HOSTS[attempt % FEED_HOSTS.size]
                val flow = if (useCellFlow) cursor.cellFlow else null
                val request =
                    if (useCellFlow) {
                        // 官方单列首屏允许无限流时，后续改走单元续刷接口，而非继续递增 tab 的 offset。
                        val path = if (flow == null) "/reading/bookapi/bookmall/tab/v1/"
                            else "/reading/bookapi/bookmall/cell/change/v1/"
                        if (flow != null) {
                            params["cell_id"] = flow.cellId
                            params["plan_id"] = flow.planId
                            params["version_tag"] = flow.versionTag
                            params["client_template"] = "7"
                            params["change_type"] = "0"
                            params["client_req_type"] = "2"
                        } else if (category == null) {
                            // 官方推荐入口声明单列模板，真人/AI 入口可以省略。
                            params["client_template"] = "7"
                        }
                        if (!tomato) {
                            if (cursor.sessionUuid.isNotBlank()) params["session_uuid"] = cursor.sessionUuid
                            val filterIds = selectFilterIds(cursor.filterIds())
                            if (filterIds.isNotEmpty()) params["filter_ids"] = filterIds.joinToString(",")
                            val recentGids = cursor.recentGids().takeLast(RECENT_IMPR_LIMIT)
                            if (recentGids.isNotEmpty()) params["recent_impr_gid"] = recentGids.joinToString(",")
                            val records = boundedRecFilters(cursor.recFilterRecords())
                            if (records.isNotEmpty()) {
                                params["rec_filter_info_list"] = records.joinToString(",", "[", "]")
                            }
                        }
                        if (tomato) {
                            val tomatoParams = params.toMutableMap().apply {
                                put("aid", "8662")
                                put("app_name", "novelread")
                                put("channel", "update_64")
                                put("version_code", "75132")
                                put("version_name", "7.5.1.32")
                                put("manifest_version_code", "75132")
                                put("update_version_code", "75132")
                                put("pv_player", "75132")
                                put("device_type", "25098PN5AC")
                                put("device_brand", "Xiaomi")
                                put("resolution", "1220*2712")
                                put("dpi", "440")
                                put("os_api", "36")
                                put("os_version", "16")
                                put("is_android_pad_screen", "0")
                                put("host_abi", "arm64-v8a")
                                put("dragon_device_type", "phone")
                                put("compliance_status", "0")
                                put("need_personal_recommend", "1")
                                put("player_so_load", "1")
                                tomatoDevice?.let { dev ->
                                    put("iid", dev.installId)
                                    put("device_id", dev.deviceId)
                                    put("cdid", dev.cdid)
                                }
                            }
                            val signedReq = Signer(device = tomatoParams).sign("$host$path", tomatoParams)
                            Request.Builder()
                                .url(signedReq.url)
                                .apply {
                                    signedReq.headers.forEach { (key, value) ->
                                        if (!key.equals("User-Agent", ignoreCase = true)) header(key, value)
                                    }
                                }
                        } else {
                            val url = "$host$path".toHttpUrl().newBuilder()
                            params.forEach { (key, value) -> url.addQueryParameter(key, value) }
                            Request.Builder().url(url.build())
                        }
                    } else {
                        val genre =
                            if (category == DramaCategory.COMIC) "comic_series" else "short_play"
                        val selector = JSONObject().put("genre", JSONArray().put(genre))
                        listOf(
                                "sort",
                                "gender",
                                "category_dim_theme",
                                "category_dim_role",
                                "category_dim_epoch",
                                "online_time",
                                "creation_status",
                            )
                            .forEach { selector.put(it, JSONArray()) }
                        val body =
                            JSONObject()
                                .put(
                                    "req_scene",
                                    if (category == DramaCategory.COMIC) "comic_series"
                                    else "default",
                                )
                                .put("offset", cursor.offset)
                                .put("limit", 24)
                                .put("req_type", "only_content")
                                .put("need_selector_panel", false)
                                .put("client_req_type", if (cursor.offset == 0) 3 else 2)
                                .put("session_id", cursor.session)
                                .put("filter_ids", cursor.seenIds().joinToString(","))
                                .put("select_items", selector)
                                .toString()
                                .toByteArray()
                        val device = VendorConstants.device + params
                        val query =
                            params.filterKeys {
                                it !in
                                    setOf(
                                        "tab_type",
                                        "bottom_tab_type",
                                        "landing_bottom_tab_type",
                                        "offset",
                                        "client_req_type",
                                        "session_id",
                                    )
                            }
                        val signed =
                            Signer(device = device)
                                .sign(
                                    "$host/reading/distribution/category/landpage/v/",
                                    query,
                                    body,
                                )
                        Request.Builder()
                            .url(signed.url)
                            .post(
                                body.toRequestBody("application/json; charset=utf-8".toMediaType())
                            )
                            .apply { signed.headers.forEach { (key, value) -> header(key, value) } }
                    }
                request
                    .header(
                        "User-Agent",
                        if (tomato) TOMATO_FEED_UA
                        else "com.dragon.read/73532 (Linux; U; Android 16; zh_CN; 25053RT47C)",
                    )
                    .header("Accept", "application/json")
                    .header("X-XS-From-Web", "0")
                    .header("Sdk-Version", "2")
                if (tomato) {
                    request.header("x-ss-dp", "8662")
                    request.header("Cookie", tomatoCookie!!)
                }
                account?.cookie?.takeIf { it.isNotBlank() }?.let { request.header("Cookie", it) }
                if (identity != null) {
                    RequestScope.ensureActive()
                    val values = identity.values + params + mapOf("pv_player" to "74332")
                    val base = request.build().url.newBuilder().query(null).build().toString()
                    val signature = identity.recommendationSigner(System::currentTimeMillis, values)
                        .signPlayback(base, values)
                    request.url(signature.url)
                    signature.headers.forEach { (key, value) -> request.header(key, value) }
                    request.header("User-Agent", "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)")
                    request.header("Cookie", account?.cookie?.takeIf { it.isNotBlank() } ?: identity.cookie)
                } else if (useAccountIdentity && account != null) {
                    RequestScope.ensureActive()
                    val values = params + mapOf("pv_player" to "74332")
                    val base = request.build().url.newBuilder().query(null).build().toString()
                    val signature = Signer(device = values).signPlayback(base, values)
                    request.url(signature.url)
                    signature.headers.forEach { (key, value) -> request.header(key, value) }
                    request.header("User-Agent", "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)")
                    request.header("Cookie", account.cookie)
                }
                val result =
                    try {
                        RequestScope.execute(accountHttp.newCall(request.build())) { response ->
                            JSONObject(feedResponse(response))
                        }
                    } catch (problem: Exception) {
                        // 账号身份签名被拒绝（空响应/HTTP 异常/非 JSON）时退回仅 Cookie 的旧路径重试一次
                        if (signed && !cursor.unsignedFallback &&
                            problem !is java.net.UnknownHostException &&
                            problem !is java.net.SocketTimeoutException &&
                            problem !is java.io.InterruptedIOException
                        ) {
                            cursor.unsignedFallback = true
                            cursor.restartServer()
                            return@repeat
                        }
                        throw problem
                    }
                val parsed =
                    runCatching {
                        when {
                            !useCellFlow -> parseCategory(result)
                            flow != null -> parseCell(result, feedTabType, feedContentType)
                            else -> parse(result, feedTabType, feedContentType)
                        }
                    }
                        .getOrElse { problem ->
                            // 110 一类错误多来自服务端判定旧分页会话不合法的限流/校验：丢掉旧
                            // session 与 offset 从头拉一次，否则用户只能等下次刷新才恢复。
                            val code = result.optInt("code", -1)
                            // 账号推荐历史上存在设备校验 110；仅对此明确拒绝保留原 Cookie 只读兼容路径。
                            if (signed && code == 110) {
                                cursor.unsignedFallback = true
                                cursor.restartServer()
                                return@repeat
                            }
                            if (code != 0 && cursor.session.isNotEmpty() && problem is IOException) {
                                cursor.restartServer()
                                return@repeat
                            }
                            throw problem
                        }
                val nextSession = parsed.second.ifBlank { cursor.session }
                val discoveredFlow = if (useCellFlow && flow == null) cellFlow(result, feedTabType) else null
                cursor.offset = when {
                    flow != null -> {
                        val next = result.getJSONObject("data").optLong("next_offset", -1)
                        if (next <= cursor.offset || next > 1_000_000)
                            throw IOException("推荐续页游标未前进，请重新获取")
                        next.toInt()
                    }
                    discoveredFlow != null -> 0
                    !useCellFlow -> result.getJSONObject("data").optInt("next_offset", cursor.offset + parsed.first.items.size)
                    else -> cursor.offset + maxOf(1, rawVideoCount(result, feedTabType))
                }
                cursor.session = nextSession
                if (discoveredFlow != null) cursor.cellFlow = discoveredFlow
                val seen = cursor.seenIds()
                val fresh = parsed.first.copy(items = parsed.first.items.filter { it.id !in seen })
                cursor.remember(parsed.first.items.map { it.id })
                if (useCellFlow) {
                    // 官方曝光过滤环回：本页有有效内容时换成新响应中的 rec_filter_info；
                    // 空页保留上一轮记录，供续刷继续带上。
                    val received = extractRecFilterInfo(result, flow != null, feedTabType)
                    cursor.updateRecFilters(received, replace = parsed.first.items.isNotEmpty())
                    val freshIds = fresh.items.map { it.id }.toSet()
                    if (freshIds.isNotEmpty()) {
                        val impressions = extractImpressions(result, flow != null, feedTabType, feedContentType)
                            .filter { it.seriesId in freshIds }
                        cursor.registerImpressions(impressions)
                        cursor.rememberGroups(impressions.map { it.groupId })
                    }
                }
                // 游标已经按对应协议推进，整页重复时继续读取下一批，不重复请求同一偏移。
                if (fresh.items.isEmpty()) return@repeat
                cursor.expectedPage = page + 1
                cursor.lastPage = page
                cursor.lastResult = fresh
                return@synchronized fresh
            }
            throw NoNewRecommendationsException(cursor.seenIds().size)
        }

    /**
     * 上报官方单列推荐曝光过滤统计（POST /reading/distribution/recommend_stat/report/v1/，scene=1 FilterImpression）。
     * 尽力而为：调用方在后台线程执行，任何异常静默忽略，绝不阻塞推荐展示。
     */
    fun reportImpressions(impressions: List<RecommendationImpression>): Boolean {
        if (impressions.isEmpty()) return false
        val distinct = impressions
            .filter { it.groupId.matches(NUMERIC_ID) }
            .distinctBy { it.groupId }
        if (distinct.isEmpty()) return false
        return try {
            val tomato = category == null && !tomatoCookie.isNullOrBlank()
            var reportedAny = false
            for (chunk in distinct.chunked(REPORT_BATCH_SIZE)) {
                val now = System.currentTimeMillis()
                val statData = JSONArray()
                for (item in chunk) {
                    statData.put(
                        JSONObject()
                            .put("recommend_info", item.recommendInfo)
                            .put("group_id", item.groupId)
                            .put("candidate_data_type", CANDIDATE_VIDEO_SERIES)
                            .put("content_type", item.contentType)
                            .put("show_type", item.showType)
                            .put("stat_item_type", STAT_ITEM_SERIES_VIDEO)
                            .put("client_time", now)
                    )
                }
                val body = JSONObject().put("scene", STAT_SCENE_FILTER_IMPRESSION).put("stat_data", statData)
                    .toString().toByteArray(Charsets.UTF_8)
                val base = "$REPORT_STAT_HOST$REPORT_STAT_PATH"

                val params = linkedMapOf(
                    "aid" to "8662", "app_name" to "novelread", "channel" to "update_64",
                    "device_platform" to "android", "os" to "android", "ssmix" to "a",
                    "device_type" to "25053RT47C", "device_brand" to "Redmi", "language" to "zh",
                    "os_api" to "36", "os_version" to "16", "resolution" to "1280*2772",
                    "dpi" to "520", "ac" to "wifi",
                )
                val request = if (tomato) {
                    val tomatoParams = params.toMutableMap().apply {
                        putAll(
                            linkedMapOf(
                                "version_code" to "75132", "version_name" to "7.5.1.32",
                                "manifest_version_code" to "75132", "update_version_code" to "75132",
                                "pv_player" to "75132", "device_type" to "25098PN5AC",
                                "device_brand" to "Xiaomi", "resolution" to "1220*2712", "dpi" to "440",
                                "is_android_pad_screen" to "0", "host_abi" to "arm64-v8a",
                                "dragon_device_type" to "phone", "compliance_status" to "0",
                                "need_personal_recommend" to "1", "player_so_load" to "1",
                                "user_is_login" to "1",
                            )
                        )
                        tomatoDevice?.let { dev ->
                            put("iid", dev.installId)
                            put("device_id", dev.deviceId)
                            put("cdid", dev.cdid)
                        }
                    }
                    val signed = Signer(device = tomatoParams).sign(base, tomatoParams, body)
                    Request.Builder().url(signed.url)
                        .header("User-Agent", TOMATO_FEED_UA)
                        .header("Cookie", tomatoCookie!!)
                        .header("Accept", "application/json")
                        .header("X-XS-From-Web", "0")
                        .header("Sdk-Version", "2")
                        .header("x-ss-dp", "8662")
                        .apply { signed.headers.forEach { (k, v) -> header(k, v) } }
                        .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                } else {
                    val accountIdentity = accountDeviceIdentity()
                    val useAccountIdentity = !cursor.unsignedFallback && account != null && account.cookie.isNotBlank() && accountIdentity != null
                    if (account != null) {
                        params.putAll(account.device.filterKeys { key -> key in FEED_DEVICE_KEYS })
                        params["user_is_login"] = if (account.cookie.isNotBlank()) "1" else "0"
                    } else {
                        params["user_is_login"] = "0"
                    }
                    params.putAll(
                        linkedMapOf(
                            "version_code" to "74332", "version_name" to "7.4.3.32",
                            "manifest_version_code" to "74332", "update_version_code" to "74332",
                            "pv_player" to "74332",
                        )
                    )
                    if (useAccountIdentity) {
                        params.putAll(accountIdentity!!)
                        val signed = Signer(device = params).signPlayback(base, params, body, now)
                        Request.Builder().url(signed.url)
                            .header("Cookie", account!!.cookie)
                            .header("Accept", "application/json")
                            .header("X-XS-From-Web", "0")
                            .header("Sdk-Version", "2")
                            .apply { signed.headers.forEach { (k, v) -> header(k, v) } }
                            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                            .build()
                    } else {
                        val session = playbackSession
                        if (session == null) return false
                        RequestScope.ensureActive()
                        val identity = session.profile(accountHttp)
                        params["device_id"] = identity.values["device_id"].orEmpty()
                        params["iid"] = identity.values["iid"].orEmpty()
                        params["cdid"] = identity.values["cdid"].orEmpty()
                        val values = identity.values + params
                        val signed = identity.recommendationSigner({ now }, values).signPlayback(base, values, body, now)
                        Request.Builder().url(signed.url)
                            .header("Cookie", account?.cookie?.takeIf { it.isNotBlank() } ?: identity.cookie)
                            .header("User-Agent", "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)")
                            .header("Accept", "application/json")
                            .header("X-XS-From-Web", "0")
                            .header("Sdk-Version", "2")
                            .apply { signed.headers.forEach { (k, v) -> header(k, v) } }
                            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                            .build()
                    }
                }
                val ok = runCatching {
                    RequestScope.execute(accountHttp.newCall(request)) { response ->
                        val text = response.body?.string().orEmpty()
                        val code = runCatching { JSONObject(text).optInt("code", -1) }.getOrDefault(-1)
                        val ok = response.isSuccessful && code == 0
                        if (!ok) println("[RecommendationStat] http=${response.code} code=$code ${text.take(160)}")
                        ok
                    }
                }.getOrDefault(false)
                if (ok) reportedAny = true
            }
            reportedAny
        } catch (cancelled: Exception) {
            false
        }
    }

    private fun accountDeviceIdentity(): Map<String, String>? =
        account?.let { creds ->
            val deviceId = creds.deviceId.trim().ifBlank { creds.device["device_id"].orEmpty().trim() }
            val installId = creds.installId.trim().ifBlank { creds.device["iid"].orEmpty().trim() }
            val cdid = creds.device["cdid"].orEmpty().trim()
            if (deviceId.matches(Regex("[1-9][0-9]{0,29}")) && installId.matches(Regex("[1-9][0-9]{0,29}"))) {
                buildMap<String, String> {
                    put("device_id", deviceId)
                    put("iid", installId)
                    if (cdid.isNotBlank()) put("cdid", cdid)
                }
            } else null
        }

    companion object {
        private const val REPORT_STAT_HOST = "https://api5-normal-sinfonlinea.fqnovel.com"
        private const val REPORT_STAT_PATH = "/reading/distribution/recommend_stat/report/v1/"
        private const val STAT_SCENE_FILTER_IMPRESSION = 1
        private const val CANDIDATE_VIDEO_SERIES = 9
        private const val STAT_ITEM_SERIES_VIDEO = 1
        private const val REPORT_BATCH_SIZE = 30
        private const val FILTER_LIMIT = 540
        private val NUMERIC_ID = Regex("[1-9][0-9]{0,29}")
        private val FEED_DEVICE_KEYS = setOf(
            "channel", "device_platform", "os", "ssmix", "device_type", "device_brand",
            "language", "os_api", "os_version", "resolution", "dpi", "ac",
        )

        internal fun selectFilterIds(filterIds: List<String>, limit: Int = FILTER_LIMIT): List<String> {
            if (limit <= 0) return emptyList()
            val cleaned = filterIds.filter { it.matches(NUMERIC_ID) }.distinct()
            if (cleaned.size <= limit) return cleaned
            val headCount = limit / 2
            return cleaned.take(headCount) + cleaned.takeLast(limit - headCount)
        }

        private fun boundedRecFilters(records: Collection<String>): List<String> {
            var remaining = REC_FILTER_QUERY_BYTES - 6
            val newest = linkedSetOf<String>()
            for (record in records.toList().asReversed()) {
                if (record.length > remaining || record in newest) continue
                val bytes = record.toByteArray(Charsets.UTF_8).fold(0) { size, byte ->
                    val c = byte.toInt().toChar()
                    size + if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.") 1 else 3
                }
                if (bytes > remaining) continue
                newest.add(record)
                remaining -= bytes + 3
                if (newest.size == MAX_REC_FILTER_RECORDS || remaining <= 0) break
            }
            return newest.toList().asReversed()
        }

        private fun rows(value: Any?): List<JSONObject> {
            val out = ArrayList<JSONObject>()
            when (value) {
                is JSONObject -> out.add(value)
                is JSONArray -> for (i in 0 until value.length()) value.optJSONObject(i)?.let { out.add(it) }
            }
            return out
        }

        private fun entries(node: JSONObject, key: String): List<JSONObject> = rows(node.opt(key))

        private fun entryTab(result: JSONObject, expectedTabType: String): JSONObject? =
            entries(result.optJSONObject("data") ?: JSONObject(), "tab_item")
                .firstOrNull { it.optString("tab_type").trim() == expectedTabType }

        private fun filterRecord(node: JSONObject): JSONObject? =
            node.optJSONObject("rec_filter_info")
                ?: node.optJSONObject("cell_extra_data")?.optJSONObject("rec_filter_info")

        private fun numericId(vararg values: Any?): String? {
            for (raw in values) {
                if (raw == null || raw === JSONObject.NULL) continue
                val text = raw.toString().trim()
                if (text.matches(NUMERIC_ID)) return text
            }
            return null
        }

        private fun cards(cell: JSONObject): List<JSONObject> =
            if (cell.has("cell_data")) entries(cell, "cell_data") else listOf(cell)

        internal fun extractRecFilterInfo(
            result: JSONObject,
            cell: Boolean,
            expectedTabType: String = "16",
        ): List<String> = buildList {
            val data = result.optJSONObject("data") ?: return@buildList
            val section = if (cell) data.optJSONObject("cell_view") else entryTab(result, expectedTabType)
            val queue = ArrayDeque<JSONObject>()
            section?.let(queue::addLast)
            val seen = linkedSetOf<String>()
            while (queue.isNotEmpty()) {
                val node = queue.removeFirst()
                filterRecord(node)?.let { record -> seen.add(record.toString()) }
                entries(node, "cell_data").forEach(queue::addLast)
                entries(node, "video_data").forEach(queue::addLast)
                node.optJSONObject("video_detail")?.let(queue::addLast)
            }
            addAll(seen)
        }

        internal fun extractImpressions(
            result: JSONObject,
            cell: Boolean,
            expectedTabType: String = "16",
            expectedContentType: Int? = null,
        ): List<RecommendationImpression> {
            val data = result.optJSONObject("data") ?: return emptyList()
            val rootCells = if (cell) {
                data.optJSONObject("cell_view")?.let { listOf(it) } ?: emptyList()
            } else {
                entryTab(result, expectedTabType)?.let { entries(it, "cell_data") } ?: emptyList()
            }
            val out = ArrayList<RecommendationImpression>()
            val seen = linkedSetOf<String>()
            val isRecommend = expectedTabType == "16" && expectedContentType == null
            for (cellObj in rootCells) {
                val cellShowType = cellObj.optInt("show_type", 0)
                for (cardObj in cards(cellObj)) {
                    val showType = cardObj.optInt("show_type", cellShowType).takeIf { it > 0 } ?: 407
                    val cardRecord = filterRecord(cardObj)
                    val cardInfo = cardObj.optString("recommend_info").trim()
                    for (videoObj in entries(cardObj, "video_data")) {
                        val detail = videoObj.optJSONObject("video_detail") ?: JSONObject()
                        val id = numericId(
                            detail.opt("series_id"), videoObj.opt("series_id"),
                            detail.opt("book_id"), videoObj.opt("book_id"),
                        ) ?: continue
                        val row = if (detail.length() > 0) detail else videoObj
                        val rawType = row.opt("content_type") ?: videoObj.opt("content_type")
                        val contentType = when (rawType) {
                            is Number -> rawType.toInt()
                            is String -> rawType.toIntOrNull() ?: 1
                            else -> 1
                        }.takeIf { it > 0 } ?: 1
                        if (expectedContentType != null && contentType != expectedContentType) continue
                        if (!seen.add(id)) continue
                        val record = filterRecord(videoObj) ?: filterRecord(detail) ?: cardRecord
                        val groupId = numericId(
                            videoObj.opt("recommend_group_id"),
                            detail.opt("recommend_group_id"),
                            record?.opt("rec_group_id"),
                        ) ?: id.takeIf { isRecommend }
                        if (groupId == null) continue
                        val recInfo = videoObj.optString("recommend_info").trim()
                            .ifBlank { detail.optString("recommend_info").trim() }
                            .ifBlank { cardInfo }
                        out.add(RecommendationImpression(id, groupId, recInfo, contentType, showType))
                    }
                }
            }
            return out
        }

        /**
         * The signed-in mall tab is personalized and far larger than account payloads; the strict 2
         * MiB account reader must not gate this feed.
         */
        private const val FEED_RESPONSE_LIMIT = 16 * 1024 * 1024L

        private const val TOMATO_FEED_UA =
            "com.phoenix.read/75132 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)"

        /** 推荐可用的同族域名；首选项沿用原来的 fqnovel 端点。 */
        private val FEED_HOSTS =
            listOf(
                "https://api5-normal-sinfonlinea.fqnovel.com",
                "https://api5-normal-hl.fqnovel.com",
                "https://api5-normal-lf.fqnovel.com",
            )

        internal fun feedResponse(response: okhttp3.Response): String {
            if (!response.isSuccessful) throw IOException("推荐请求失败（HTTP ${response.code}）")
            val body = response.body ?: throw IOException("推荐接口响应为空")
            if (body.contentLength() > FEED_RESPONSE_LIMIT) throw IOException("推荐接口响应过大")
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            val input = body.byteStream()
            while (out.size() <= FEED_RESPONSE_LIMIT) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            val bytes = out.toByteArray()
            if (bytes.size > FEED_RESPONSE_LIMIT) throw IOException("推荐接口响应过大")
            val text = String(bytes, Charsets.UTF_8)
            if (text.isBlank()) throw IOException("推荐接口返回空响应，请稍后重试")
            return text
        }

        /** 只接受服务端明确启用且标识完整的单列续刷上下文。 */
        private fun cellFlow(result: JSONObject, expectedTabType: String = "16"): RecommendationCursor.CellFlow? {
            val tab = result.optJSONObject("data")?.optJSONArray("tab_item")?.objects()
                ?.firstOrNull { it.str("tab_type") == expectedTabType } ?: return null
            if (!tab.optBoolean("bottom_unlimited") || tab.optInt("client_template", -1) != 7) return null
            val cellId = tab.optJSONArray("cell_data")?.optJSONObject(0)?.let {
                it.str("cell_id_str").ifBlank { it.str("cell_id") }
            }.orEmpty()
            val planId = tab.str("bookstore_id")
            val version = tab.str("version_tag")
            if (!cellId.matches(Regex("[1-9][0-9]{0,29}")) ||
                !planId.matches(Regex("[1-9][0-9]{0,29}")) || version.length > 4096 ||
                version.any { it == '\r' || it == '\n' || it == '\u0000' }) return null
            return RecommendationCursor.CellFlow(cellId, planId, version)
        }

        /** 将单元续刷响应归一化成现有卡片结构，首集核验与本地去重保持一致。 */
        internal fun parseCell(
            result: JSONObject,
            expectedTabType: String = "16",
            expectedContentType: Int? = null,
        ): Pair<CatalogPage, String> {
            if (result.optInt("code", -1) != 0)
                throw IOException("推荐续刷暂不可用（错误码 ${result.optInt("code", -1)}）")
            val data = result.optJSONObject("data") ?: throw IOException("推荐续刷数据格式已变化")
            val view = data.optJSONObject("cell_view") ?: throw IOException("推荐续刷单元缺失")
            val cell = if (view.has("cell_data")) view else JSONObject().put("cell_data", JSONArray().put(view))
            val tab = JSONObject().put("tab_type", expectedTabType.toIntOrNull() ?: 16).put("session_id", data.str("session_id"))
                .put("cell_data", JSONArray().put(cell))
            val normalized = JSONObject().put("code", 0)
                .put("data", JSONObject().put("tab_item", JSONArray().put(tab)))
            // 单列响应的 has_more=false 仍可能带来新作品，由去重和最多三批尝试共同收敛。
            return parse(normalized, expectedTabType, expectedContentType)
        }

        internal fun parseCategory(result: JSONObject): Pair<CatalogPage, String> {
            if (result.optInt("code", -1) != 0)
                throw IOException("分类推荐暂不可用（错误码 ${result.optInt("code",-1)}）")
            val data = result.optJSONObject("data") ?: throw IOException("分类推荐数据格式已变化")
            val rows = data.optJSONArray("video_data")?.objects() ?: throw IOException("分类推荐列表缺失")
            // Normalize the known video_data card shapes through the same parser.
            val tab =
                JSONObject()
                    .put("tab_type", 16)
                    .put("session_id", data.str("session_id"))
                    .put(
                        "cell_data",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put(
                                        "cell_data",
                                        JSONArray()
                                            .put(JSONObject().put("video_data", JSONArray(rows))),
                                    )
                            ),
                    )
            val normalized =
                JSONObject()
                    .put("code", 0)
                    .put("data", JSONObject().put("tab_item", JSONArray().put(tab)))
            val parsed = parse(normalized)
            return parsed.first.copy(hasMore = data.optBoolean("has_more", true)) to parsed.second
        }

        /** 一次响应里实际下发的视频条数，用于推进服务端的按条 offset。 */
        internal fun rawVideoCount(result: JSONObject, expectedTabType: String = "16"): Int {
            val tab =
                result.optJSONObject("data")?.optJSONArray("tab_item")?.objects()
                    ?.firstOrNull { it.str("tab_type") == expectedTabType } ?: return 0
            val cells = tab.optJSONArray("cell_data") ?: return 0
            var count = 0
            for (i in 0 until cells.length()) {
                val inner = cells.optJSONObject(i)?.optJSONArray("cell_data") ?: continue
                for (k in 0 until inner.length()) {
                    count += inner.optJSONObject(k)?.optJSONArray("video_data")?.length() ?: 0
                }
            }
            return count
        }

        internal fun parse(
            result: JSONObject,
            expectedTabType: String = "16",
            expectedContentType: Int? = null,
        ): Pair<CatalogPage, String> {
            if (result.optInt("code", -1) != 0)
                throw IOException("推荐暂不可用（错误码 ${result.optInt("code",-1)}），请稍后刷新")
            val tab =
                result.optJSONObject("data")?.optJSONArray("tab_item")?.objects()?.firstOrNull {
                    it.str("tab_type") == expectedTabType
                } ?: throw IOException("推荐数据格式已变化")
            val session = tab.str("session_id")
            if (session.length > 4096 || session.any { it == '\r' || it == '\n' || it == '\u0000' })
                throw IOException("推荐分页标记无效")
            val rows =
                tab.optJSONArray("cell_data")?.objects().orEmpty().flatMap { cell ->
                    cell.optJSONArray("cell_data")?.objects().orEmpty().flatMap { card ->
                        card.optJSONArray("video_data")?.objects().orEmpty().mapNotNull { outer ->
                            val detail = outer.optJSONObject("video_detail") ?: outer
                            if (expectedContentType != null) {
                                val rawType = detail.opt("content_type") ?: outer.opt("content_type")
                                val contentType = when (rawType) {
                                    is Number -> rawType.toInt()
                                    is String -> rawType.toIntOrNull() ?: 0
                                    else -> 0
                                }
                                if (contentType != expectedContentType) return@mapNotNull null
                            }
                            val badge = OfficialBadge.extract(outer, detail)
                            if (badge.isNotBlank()) detail.put("officialBadgeHint", badge)
                            detail
                        }
                    }
                }
            val items =
                rows
                    .mapNotNull { row ->
                        val id = row.str("series_id").ifBlank { row.str("book_id") }
                        val title =
                            row.str("series_title")
                                .ifBlank { row.str("book_name") }
                                .ifBlank { row.str("title") }
                        if (!id.matches(Regex("[0-9]{1,24}")) || title.isBlank()) null
                        else
                            Series(
                                id,
                                title,
                                cleanUrl(row.str("series_cover").ifBlank { row.str("cover") }),
                                row.str("series_intro").ifBlank { row.str("video_desc") },
                                row.optInt("episode_cnt")
                                    .takeIf { it > 0 }
                                    ?.let { "共 $it 集" }
                                    .orEmpty(),
                                "",
                                OfficialBadge.extract(row),
                            )
                    }
                    .distinctBy { it.id }
            if (items.isEmpty()) throw IOException("推荐未返回可播放的剧集，请刷新重试")
            val hints =
                rows
                    .mapNotNull { row ->
                        val id = row.str("series_id").ifBlank { row.str("book_id") }
                        val first =
                            row.str("first_vid").ifBlank {
                                row.optJSONArray("video_list")
                                    ?.objects()
                                    ?.firstOrNull { it.optInt("vid_index") == 1 }
                                    ?.str("vid")
                                    .orEmpty()
                            }
                        val count = row.optInt("episode_cnt")
                        if (
                            id in items.map { it.id } &&
                                first.matches(Regex("[0-9]{1,30}")) &&
                                count > 0
                        )
                            id to TrialHint(first, count)
                        else null
                    }
                    .toMap()
            // Live offsets 0,1,2 return new cards despite false/missing has_more and
            // bottom_unlimited. This feed is not a category paginator. The caller stops
            // on duplicate-only batches and bounds each browse session to 100 pages.
            return CatalogPage(items, true, trialHints = hints) to session
        }
    }
}
