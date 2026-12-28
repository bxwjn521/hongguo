package com.xiaobu.hongguo.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

internal data class LanInputAddress(val address: String, val label: String)

internal object LanInputAddresses {
    fun privateV4(addresses: List<InetAddress>): List<String> =
        addresses
            .filter {
                it is Inet4Address &&
                    it.isSiteLocalAddress &&
                    !it.isLoopbackAddress &&
                    !it.isLinkLocalAddress &&
                    !it.isAnyLocalAddress
            }
            .mapNotNull { it.hostAddress }
            .distinct()

    fun find(connectivity: ConnectivityManager?): List<LanInputAddress> {
        if (connectivity != null) {
            val active = runCatching { connectivity.activeNetwork }.getOrNull()
            val networks = runCatching { connectivity.allNetworks?.toList().orEmpty() }.getOrDefault(emptyList())
            val rows = networks
                .sortedBy { if (it == active) 0 else 1 }
                .flatMap { network ->
                    val caps = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull()
                        ?: return@flatMap emptyList()
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@flatMap emptyList()
                    val label = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "网线网络"
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                        else -> return@flatMap emptyList()
                    }
                    val addresses = runCatching {
                        connectivity.getLinkProperties(network)?.linkAddresses?.map { it.address }.orEmpty()
                    }.getOrDefault(emptyList())
                    privateV4(addresses).map { LanInputAddress(it, label) }
                }
            if (rows.isNotEmpty()) return rows.distinctBy { it.address }
        }
        // 部分电视固件在 VPN 为默认网络时会隐藏底层网络信息，退回到按网卡名枚举。
        val interfaces = runCatching {
            val enumeration = NetworkInterface.getNetworkInterfaces() ?: return@runCatching emptyList()
            generateSequence { if (enumeration.hasMoreElements()) enumeration.nextElement() else null }.toList()
        }.getOrDefault(emptyList())
        return interfaces
            .filter { iface ->
                runCatching { iface.isUp }.getOrDefault(false) &&
                    !runCatching { iface.isLoopback }.getOrDefault(true) &&
                    Regex("^(wlan|wifi|wlp|eth|en)[0-9a-z_.-]*$").matches(iface.name)
            }
            .flatMap { iface ->
                val addresses = runCatching {
                    val enumeration = iface.inetAddresses
                    generateSequence { if (enumeration.hasMoreElements()) enumeration.nextElement() else null }.toList()
                }.getOrDefault(emptyList())
                privateV4(addresses).map { LanInputAddress(it, iface.name) }
            }
            .distinctBy { it.address }
    }
}

/**
 * 电视端临时局域网输入页：搜索页打开期间手机可连续提交多个剧名，退出搜索页即失效。
 */
class PhoneInputServer(
    address: String,
    private val onQuery: (String) -> Unit,
    private val onConnected: () -> Unit = {},
) : Closeable {
    private val stopped = AtomicBoolean(false)
    private val localAddress =
        InetAddress.getByName(address)
            .also { require(it.isLoopbackAddress || it.isSiteLocalAddress) }
            .hostAddress
    private val listener =
        ServerSocket(0, 4, InetAddress.getByName(localAddress)).apply { soTimeout = 500 }
    private val token =
        ByteArray(16)
            .also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val host = "$localAddress:${listener.localPort}"
    val url = "http://$host/$token"
    private val formHtml =
        """<form method="post" action="/$token/submit"><input name="query" maxlength="80" placeholder="输入剧名或关键词" autocomplete="off" autofocus><button>发送到电视</button></form>"""
    private val thread = Thread({ serve() }, "hongguo-tv-phone-input").apply { isDaemon = true }

    init {
        thread.start()
    }

    override fun close() {
        stopped.set(true)
        runCatching { listener.close() }
    }

    private fun serve() {
        try {
            while (!stopped.get()) {
                val client = try {
                    listener.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                client.use { socket ->
                    socket.soTimeout = 2000
                    try {
                        handle(socket)
                    } catch (_: Exception) {
                        // 丢弃格式错误或中断的请求
                    }
                }
            }
        } catch (_: Exception) {
            // close() 会中断 accept()
        } finally {
            close()
        }
    }

    private fun line(input: InputStream, max: Int): String {
        val out = ByteArrayOutputStream()
        while (out.size() < max) {
            val next = input.read()
            if (next < 0) throw java.io.EOFException()
            if (next == 10) return out.toString("US-ASCII").trimEnd('\r')
            out.write(next)
        }
        throw java.io.IOException("Header too large")
    }

    private fun handle(socket: Socket) {
        if (!socket.inetAddress.let { it.isLoopbackAddress || it.isSiteLocalAddress }) return
        val input = socket.getInputStream().buffered()
        val request = line(input, 1024).split(' ')
        if (request.size != 3) return
        val headers = mutableMapOf<String, String>()
        var bytes = 0
        while (true) {
            val next = line(input, 4096)
            bytes += next.length + 2
            if (bytes > 8192) return respond(socket, 431, "请求过大")
            if (next.isEmpty()) break
            val at = next.indexOf(':')
            if (at <= 0) return respond(socket, 400, "请求格式错误")
            val key = next.substring(0, at).lowercase(Locale.ROOT)
            if (headers.put(key, next.substring(at + 1).trim()) != null) {
                return respond(socket, 400, "重复请求头")
            }
        }
        if (stopped.get()) {
            return respond(socket, 410, "手机输入已关闭，请在电视上重新打开")
        }
        if (headers["host"] != host || request[1] !in listOf("/$token", "/$token/submit")) {
            return respond(socket, 404, "页面不存在")
        }
        if (request[0] == "GET" && request[1] == "/$token") {
            onConnected()
            return respond(
                socket,
                200,
                """<h1>在电视上搜索</h1><p>输入剧名或关键词，电视会搜索全部短剧。同一个页面可以连续输入多次。</p>$formHtml<p>只要电视停留在搜索页面，这个页面一直有效，可随时推送；退出搜索页后失效。</p>""",
            )
        }
        if (request[0] != "POST" || request[1] != "/$token/submit") {
            return respond(socket, 405, "不支持的操作")
        }
        if (headers["origin"] != null && headers["origin"] != "http://$host") {
            return respond(socket, 403, "来源不匹配")
        }
        if (
            headers.containsKey("transfer-encoding") ||
            headers["content-type"]?.substringBefore(';') != "application/x-www-form-urlencoded"
        ) {
            return respond(socket, 400, "请求格式错误")
        }
        val length = headers["content-length"]?.toIntOrNull()?.takeIf { it in 1..4096 }
            ?: return respond(socket, 413, "输入内容过长")
        val body = ByteArray(length)
        var offset = 0
        while (offset < body.size) {
            val n = input.read(body, offset, body.size - offset)
            if (n < 0) return
            offset += n
        }
        val fields = String(body, Charsets.UTF_8).split('&').map { it.split('=', limit = 2) }
        if (fields.size != 1 || fields[0].getOrNull(0) != "query") {
            return respond(socket, 400, "请求字段不匹配")
        }
        val query = runCatching { URLDecoder.decode(fields[0].getOrNull(1).orEmpty(), "UTF-8").trim() }.getOrNull()
        if (query.isNullOrBlank() || query.length > 80 || query.any { it.isISOControl() }) {
            return respond(socket, 400, "请输入 1—80 个字符")
        }
        if (stopped.get()) {
            return respond(socket, 410, "手机输入已关闭")
        }
        respond(
            socket,
            200,
            """<h1>已发送到电视</h1><p>已发送「${escapeHtml(query)}」，可以继续输入下一个关键词。</p>$formHtml<p>只要电视停留在搜索页面，这个页面一直有效，可随时推送；退出搜索页后失效。</p>""",
        )
        onQuery(query)
    }

    private fun escapeHtml(value: String): String =
        value.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")

    private fun respond(socket: Socket, code: Int, message: String) {
        val body =
            """<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>红果 TV · 手机输入</title><style>body{font:18px sans-serif;background:#10131b;color:#f4f5f8;max-width:500px;margin:40px auto;padding:20px}input,button{box-sizing:border-box;width:100%;font:inherit;padding:16px;margin:10px 0;border-radius:8px}button{background:#ff3355;color:white;border:0}p{line-height:1.6}</style></head><body>$message</body></html>"""
                .toByteArray(Charsets.UTF_8)
        val header =
            "HTTP/1.1 $code Response\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\nCache-Control: no-store\r\nReferrer-Policy: same-origin\r\nX-Content-Type-Options: nosniff\r\nContent-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n\r\n"
        socket.getOutputStream().apply {
            write(header.toByteArray(Charsets.US_ASCII))
            write(body)
            flush()
        }
    }
}

fun makeQrBitmap(content: String, size: Int = 480): Bitmap? =
    runCatching {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { i ->
            if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }.getOrNull()
