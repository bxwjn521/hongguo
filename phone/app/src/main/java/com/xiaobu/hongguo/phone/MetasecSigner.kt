package com.xiaobu.hongguo.phone

import android.content.Context
import android.content.ContextWrapper
import com.bytedance.mobsec.metasec.ml.MS
import ms.bd.c.w3
import java.io.File

/**
 * 把官包里的 libmetasec_ml.so 当黑盒调用：输入请求 URL 与基础请求头，
 * 返回 X-Perseus / X-Gorgon / X-Medusa 等整套签名请求头。
 *
 * 注意：传给 [sign] 的基础请求头必须与最终发出的请求一致（除了签名头本身），
 * 签名完成后不能再修改 URL 或请求头，否则服务端验签会失败。
 */
object MetasecSigner {
    private val LICENSE =
        "q3z+hZi34gBVOw4rv/eL+jFJm+Q+zE3MvJoktte78kS90bdjsJ19O7BIlx7rZaeDs1IyTzv5OWJUsz+ti5BwDxlSY40IvqM5Fg2hiBypFPtx41j/9hRTmMHDmRROO5bzaC3VnQ4gmodPZooZEURlwbD+S6JVHWOgUbqURyaqowOX+rLmF3jTVCYZbmKACygx6jDr04JlDzP759HHq5Jc/qAnu7O0BVw25m2jeXZs6RfJIHQpviq6rEe6n468emw0UujdbPh1vq0k2TnAhgT3px3bZ4cPmtrJkqIzBMp20meMM60H+sQwzNH19SLwYN3wWuCFXmtxS2aosC2pfxjnHHRJNXmLxDxG+2xRoor0aXSTRrQ2"

    private var initialized = false
    private var available = false

    /** 首次调用前需要传入 Context；幂等。 */
    @Synchronized
    fun ensureInitialized(context: Context): Boolean {
        if (initialized) return available
        initialized = true
        val app = context.applicationContext ?: context
        try {
            MS.msDataPath = File(app.filesDir, ".msdata").absolutePath
            System.loadLibrary("metasec_ml")
            val fakeContext = object : ContextWrapper(app) {
                override fun getPackageName(): String = "com.dragon.read"
            }
            // 设置 Context 与上报 host。
            w3.a(0x1000003, 0, 0L, null, fakeContext)
            w3.a(0x2000011, 0, 0L, "https://mssdk3-normal-lf.zijieapi.com", null)
            val config = "[\"1967\",\"\",\"\",\"$LICENSE\",\"v04.10.05.05-bugfix\"," +
                "\"xiaomi_1967_64\",\"2530402903860393\",\"\",\"2530402903864489\",\"\"," +
                "0,-1,99999,\"\",0,[],[]]"
            var ok = false
            for (attempt in 0 until 3) {
                try {
                    val r = w3.a(0x4000001, 0, 0L, config, null)
                    ok = r == true
                } catch (_: Throwable) {
                    ok = false
                }
                if (ok) {
                    // 原生会在初始化期间通过 MS.b 回调下发 y5 句柄，等它落地。
                    for (i in 0 until 50) {
                        if (MS.y5Handle != 0L) break
                        try { Thread.sleep(10) } catch (_: InterruptedException) { break }
                    }
                    if (MS.y5Handle != 0L) break
                }
            }
            available = ok && MS.y5Handle != 0L
        } catch (_: Throwable) {
            available = false
        }
        return available
    }

    /**
     * 为 [url] 和基础请求头 [headers] 生成签名头；失败返回 null。
     * 返回的键值对可直接追加到请求头（不要和已有签名头重复）。
     */
    fun sign(context: Context, url: String, headers: List<Pair<String, String>>): List<Pair<String, String>>? {
        if (!ensureInitialized(context)) return null
        val handle = MS.y5Handle
        if (handle == 0L) return null
        return try {
            val flat = Array(headers.size * 2) { i ->
                if (i % 2 == 0) headers[i / 2].first else headers[i / 2].second
            }
            val raw = w3.a(0x3000001, 0, handle, url, flat) ?: return null
            val arr = raw as? Array<*> ?: return null
            val out = ArrayList<Pair<String, String>>(arr.size / 2)
            var i = 0
            while (i + 1 < arr.size) {
                val k = arr[i]?.toString().orEmpty()
                val v = arr[i + 1]?.toString().orEmpty()
                if (k.isNotEmpty()) out += k to v
                i += 2
            }
            out
        } catch (_: Throwable) {
            null
        }
    }
}
