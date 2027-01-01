// SPDX-License-Identifier: GPL-3.0-only
package com.hongguotv.core

import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPOutputStream
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * 官方 AppLog 行为埋点（POST /service/2/app_log/）。
 *
 * 只发送官方可确认的通用事件：激活/启动（`__activate` + `app_launch`）和起播（`video_play`）。
 * 推荐系统的曝光与过滤反馈另由 RecommendationFeed.reportImpressions / rec_filter_info_list 完成；
 * 播放时长由既有 read_progress/upload 心跳上报。全部尽力而为，任何失败静默忽略。
 */
object AppLogReporter {
    private const val APPLOG_API = "https://log5-applog.fqnovel.com/service/2/app_log/"
    private const val APP_VERSION = "7.4.3.32"
    private const val APP_VERSION_CODE = "74332"
    private const val APP_UA =
        "com.phoenix.read/74332 (Linux; U; Android 16; zh_CN; 25053RT47C; Build/BP2A.250605.031.A3)"

    private val http: OkHttpClient =
        OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).dns(EgressPreference.dns).build()
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hongguo-applog").apply { isDaemon = true }
    }
    private val activated = AtomicBoolean(false)
    private val seq = AtomicLong(0)
    private var lastVideoKey = ""
    private var lastVideoAt = 0L

    /** 设备身份就绪后每进程补发一次激活/启动事件。 */
    fun onAppLaunch() {
        if (!activated.compareAndSet(false, true)) return
        worker.execute {
            val ok = runCatching { report(null) }.getOrDefault(false)
            if (!ok) activated.set(false)
        }
    }

    /** 起播/切集事件；同一条内容 60 秒内去重，避免暂停恢复反复计数。 */
    fun onVideoPlay(seriesId: String, vid: String, episodeIndex: Int, enterFrom: String = "episode") {
        val series = seriesId.trim()
        val item = vid.trim()
        if (!series.matches(Regex("[0-9]{1,30}")) || !item.matches(Regex("[0-9]{1,30}"))) return
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (item == lastVideoKey && now - lastVideoAt < 60_000L) return
            lastVideoKey = item
            lastVideoAt = now
        }
        worker.execute {
            runCatching {
                val events = JSONArray().put(
                    JSONObject().put("time", now).put("event", "video_play")
                        .put(
                            "params",
                            JSONObject()
                                .put("group_id", series)
                                .put("item_id", item)
                                .put("enter_from", enterFrom)
                                .put("position", episodeIndex.coerceAtLeast(1))
                        )
                )
                report(events, now)
            }
        }
    }

    private fun report(events: JSONArray?, now: Long = System.currentTimeMillis()): Boolean {
        val profile = PlaybackDeviceSession.shared.profile(http)
        val deviceId = profile.values["device_id"].orEmpty()
        val installId = profile.values["iid"].orEmpty()
        val cdid = profile.values["cdid"].orEmpty()
        if (!deviceId.matches(Regex("[1-9][0-9]{0,29}")) || !installId.matches(Regex("[1-9][0-9]{0,29}"))) return false

        val header = JSONObject()
            .put("aid", 8662).put("app_id", 8662)
            .put("appver", APP_VERSION).put("app_version", APP_VERSION)
            .put("channel", "update_64")
            .put("device_brand", "Redmi").put("device_model", "25053RT47C")
            .put("device_platform", "android").put("os", "android")
            .put("os_api", 36).put("os_version", "16")
            .put("resolution", "1280x2772")
            .put("language", "zh").put("region", "CN")
            .put("timezone", 8).put("tz_name", "Asia/Shanghai").put("tz_offset", 28800)
            .put("access", "wifi").put("package", "com.phoenix.read")
            .put("version_code", APP_VERSION_CODE)
            .put("device_id", deviceId).put("iid", installId)
            .put("openudid", profile.openudid).put("cdid", cdid)
            .put("sdk_version", "3.7.0-rc.34-fanqie-xiaoshuo").put("sdk_flavor", "china")
        if (profile.deviceToken.isNotBlank()) header.put("ss_app_token", profile.deviceToken)

        val root = JSONObject()
            .put("magic_tag", "ss_app_log")
            .put("header", header)
            .put("events", if (events != null) events else JSONArray().apply {
                put(JSONObject().put("time", now).put("event", "__activate").put("params", JSONObject()))
                put(
                    JSONObject().put("time", now).put("event", "app_launch")
                        .put("params", JSONObject().put("launch_from", "cold").put("duration_ms", 0))
                )
            })
            .put("seq", seq.incrementAndGet())
            .put("_gen_time", now)
        val gzBody = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(root.toString().toByteArray(Charsets.UTF_8)) }
        }.toByteArray()

        val values = linkedMapOf(
            "ac" to "wifi", "aid" to "8662", "app_name" to "novelread", "channel" to "update_64",
            "device_brand" to "Redmi", "device_platform" to "android", "device_type" to "25053RT47C",
            "dpi" to "520", "language" to "zh", "os" to "android", "os_api" to "36",
            "os_version" to "16", "resolution" to "1280*2772", "ssmix" to "a",
            "manifest_version_code" to APP_VERSION_CODE, "update_version_code" to APP_VERSION_CODE,
            "version_code" to APP_VERSION_CODE, "version_name" to APP_VERSION,
            "cdid" to cdid, "openudid" to profile.openudid,
            "device_id" to deviceId, "iid" to installId,
        )
        val signed = Signer(device = values).sign(APPLOG_API, values, gzBody)
        val headers = linkedMapOf<String, String>()
        signed.headers.forEach { (key, value) -> headers[key] = value }
        headers["User-Agent"] = APP_UA
        headers["Accept"] = "application/json; charset=utf-8,application/x-protobuf"
        headers["Content-Type"] = "application/json; charset=utf-8"
        headers["Content-Encoding"] = "gzip"
        headers["X-Tt-Request-Tag"] = "t=0;n=1"
        headers["Lc"] = "102"
        headers["Sdk-Version"] = "2"
        headers["X-SS-DP"] = "8662"
        headers["X-Vc-Bdturing-Sdk-Version"] = "4.0.3.cn"
        headers["X-Tt-Store-Region"] = "cn"
        headers["X-Tt-Store-Region-Src"] = "did"
        val builder = Request.Builder().url(signed.url)
        headers.forEach { (key, value) -> builder.header(key, value) }
        val request = builder
            .post(gzBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            RequestScope.execute(http.newCall(request)) { response ->
                val text = runCatching { response.body?.string() }.getOrNull().orEmpty()
                val ok = response.isSuccessful && text.contains("success", ignoreCase = true)
                if (!ok) println("[HongguoApplog] http=${response.code} ${text.take(200)}")
                ok
            }
        }.getOrDefault(false)
    }
}
