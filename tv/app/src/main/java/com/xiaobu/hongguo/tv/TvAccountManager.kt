package com.xiaobu.hongguo.tv

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hongguotv.core.AccountCredentials
import com.hongguotv.core.AccountDeviceIdentity
import com.hongguotv.core.CloudAccountClient
import com.hongguotv.core.CloudFavorite
import com.hongguotv.core.CloudProfile
import com.hongguotv.core.CloudProgress
import com.hongguotv.core.CloudReservation
import com.hongguotv.core.PhoneLogin
import com.hongguotv.core.RelatedWork
import com.hongguotv.core.Series
import com.hongguotv.core.WebLogin
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

private class TvAccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("hongguo_tv_account_secure", Context.MODE_PRIVATE)
    private val alias = "hongguo.tv.account.v1"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    fun read(): AccountCredentials? {
        val raw = prefs.getString("session", null) ?: return null
        return runCatching {
            val plain = AccountCipher.decrypt(Base64.decode(raw, Base64.NO_WRAP), key(), false)
            AccountCredentials.fromJson(String(plain, Charsets.UTF_8))
        }.getOrNull()
    }

    fun save(credentials: AccountCredentials) {
        val raw = AccountCipher.encrypt(credentials.toJson().toByteArray(Charsets.UTF_8), key(), false)
        prefs.edit().putString("session", Base64.encodeToString(raw, Base64.NO_WRAP)).commit()
    }

    fun clear() {
        prefs.edit().clear().commit()
    }
}

/** TV 端红果账号本地直连：扫码/短信登录与历史、收藏、预约、点赞等直接请求红果接口，不依赖 NAS 账号代理。 */
object TVAccountManager {
    data class QrSession(val loginId: String, val image: ByteArray, val expiresIn: Int)
    data class QrPoll(val status: String, val account: AccountInfo? = null, val error: String = "")

    private var store: TvAccountStore? = null
    private var profileCache: SharedPreferences? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    private val cloud by lazy { CloudAccountClient(http) }
    private val retryGate = PhoneLogin.RetryGate { SystemClock.elapsedRealtime() }
    @Volatile private var currentSmsLogin: PhoneLogin? = null
    @Volatile private var qrSession: QrSession? = null
    @Volatile private var qrClient: WebLogin? = null
    @Volatile private var credentials: AccountCredentials? = null
    @Volatile private var cachedCloudHistory: List<CloudProgress> = emptyList()
    @Volatile private var cloudHistorySyncedAt = 0L

    var signedIn by mutableStateOf(false)
        private set
    var profile by mutableStateOf<CloudProfile?>(null)
        private set

    fun init(context: Context) {
        if (store != null) return
        val appContext = context.applicationContext
        TvLocalStore.init(appContext)
        store = TvAccountStore(appContext)
        profileCache = appContext.getSharedPreferences("hongguo_tv_account_profile_v1", Context.MODE_PRIVATE)
        val saved = store?.read()
        val upgradedSaved = saved?.let { AccountDeviceIdentity.applyCached(it) }
        if (saved != null && upgradedSaved != null && upgradedSaved != saved) {
            store?.save(upgradedSaved)
        }
        val savedWithDevice = upgradedSaved ?: saved
        val cached = readCachedProfile()
        if (savedWithDevice != null) {
            credentials = savedWithDevice
            profile = cached
            signedIn = true
            if (cached != null && cached.id.isNotBlank()) {
                TvLocalStore.mergeAnonymousWatchedIntoUser(cached.id)
            }
            executor.execute {
                val active = withDeviceIdentity(savedWithDevice)
                if (active != savedWithDevice && credentials == savedWithDevice) {
                    credentials = active
                    store?.save(active)
                }
                runCatching { cloud.profile(active) }.onSuccess { p ->
                    Handler(Looper.getMainLooper()).post {
                        if (credentials != active) return@post
                        profile = p
                        saveCachedProfile(p)
                        if (p.id.isNotBlank()) TvLocalStore.mergeAnonymousWatchedIntoUser(p.id)
                        ApiClient.scheduleWatchedSync()
                    }
                    runCatching { refreshCloudHistoryBlocking(true) }
                }
            }
        }
    }

    fun currentCredentials(): AccountCredentials? = credentials

    fun accountInfo(): AccountInfo? = profile?.let {
        AccountInfo(id = it.id, nickname = it.nickname.ifBlank { "红果用户" }, avatar = it.avatar)
    }

    private fun readCachedProfile(): CloudProfile? {
        val p = profileCache ?: return null
        val id = p.getString("id", "").orEmpty().trim()
        if (id.isBlank()) return null
        return CloudProfile(id, p.getString("nickname", "").orEmpty().ifBlank { "红果用户" }, p.getString("avatar", "").orEmpty())
    }

    private fun saveCachedProfile(profile: CloudProfile?) {
        val p = profileCache ?: return
        if (profile == null) p.edit().clear().apply()
        else p.edit()
            .putString("id", profile.id)
            .putString("nickname", profile.nickname)
            .putString("avatar", profile.avatar)
            .apply()
    }

    /** 手机号短信验证码登录（阻塞调用，请在 IO 线程执行）。 */
    fun sendSmsCode(mobile: String): PhoneLogin.Sent {
        val login = PhoneLogin(http, retryGate)
        currentSmsLogin = login
        return login.send(mobile.trim())
    }

    fun verifySmsLogin(code: String): CloudProfile {
        val login = currentSmsLogin ?: throw IllegalStateException("请先获取验证码")
        val creds = login.verify(code.trim())
        val result = completeLogin(creds)
        currentSmsLogin = null
        return result
    }

    /** 官方扫码登录：获取二维码（阻塞调用）。 */
    fun startQrLogin(): QrSession {
        cancelQrLogin()
        val client = WebLogin(http)
        val qr = client.qr()
        val id = UUID.randomUUID().toString()
        val expiresAt = System.currentTimeMillis() + qr.expiresIn.coerceAtLeast(30) * 1000L
        qrClient = client
        qrSession = QrSession(id, qr.image, qr.expiresIn)
        return QrSession(id, qr.image, qr.expiresIn).also { QrExpiry.set(id, expiresAt) }
    }

    private object QrExpiry {
        @Volatile private var id: String = ""
        @Volatile private var at: Long = 0L
        fun set(value: String, expiresAt: Long) { id = value; at = expiresAt }
        fun matches(value: String): Boolean = id == value && System.currentTimeMillis() < at
        fun clear() { id = ""; at = 0L }
    }

    fun pollQrLogin(loginId: String): QrPoll {
        val client = qrClient ?: return QrPoll("cancelled")
        val session = qrSession
        if (session == null || session.loginId != loginId) return QrPoll("cancelled")
        if (!QrExpiry.matches(loginId)) {
            cancelQrLogin()
            return QrPoll("expired")
        }
        return try {
            val ok = client.poll()
            if (!ok) QrPoll("pending")
            else {
                val creds = withDeviceIdentity(client.credentials())
                val p = completeLogin(creds)
                qrClient = null
                qrSession = null
                QrExpiry.clear()
                QrPoll("signed-in", p.toAccountInfo())
            }
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            if (qrSession?.loginId != loginId || qrClient == null) {
                QrPoll("cancelled")
            } else if (message.contains("过期")) {
                cancelQrLogin()
                QrPoll("expired")
            } else {
                cancelQrLogin()
                QrPoll("error", error = message.ifBlank { "扫码登录失败" })
            }
        }
    }

    fun cancelQrLogin() {
        runCatching { qrClient?.cancel() }
        qrClient = null
        qrSession = null
        QrExpiry.clear()
    }

    /** 官网扫码登录得到的 cookie 不带 App 设备身份，这里补一次匿名设备注册再访问红果账号接口。 */
    private fun withDeviceIdentity(creds: AccountCredentials): AccountCredentials =
        AccountDeviceIdentity.apply(creds, http)

    private fun completeLogin(rawCreds: AccountCredentials): CloudProfile {
        val creds = withDeviceIdentity(rawCreds)
        val p = cloud.profile(creds)
        credentials = creds
        store?.save(creds)
        signedIn = true
        profile = p
        saveCachedProfile(p)
        cachedCloudHistory = emptyList()
        cloudHistorySyncedAt = 0L
        // 与手机/平板一致：未登录期间的无账号历史不并入账号历史；已看集合并入当前账号并同步 NAS
        TvLocalStore.clearHistory()
        if (p.id.isNotBlank()) TvLocalStore.mergeAnonymousWatchedIntoUser(p.id)
        Handler(Looper.getMainLooper()).post {
            ApiClient.scheduleWatchedSync()
        }
        runCatching { refreshCloudHistoryBlocking(true) }
        return p
    }

    private fun CloudProfile.toAccountInfo() =
        AccountInfo(id = id, nickname = nickname.ifBlank { "红果用户" }, avatar = avatar)

    fun logout() {
        credentials = null
        profile = null
        signedIn = false
        store?.clear()
        saveCachedProfile(null)
        cachedCloudHistory = emptyList()
        cloudHistorySyncedAt = 0L
        currentSmsLogin = null
        cancelQrLogin()
    }

    private fun credsOrThrow(): AccountCredentials =
        credentials ?: throw IllegalStateException("请先登录红果账号")

    fun refreshCloudHistoryBlocking(force: Boolean = false): List<CloudProgress> {
        val active = credentials ?: return emptyList()
        val now = SystemClock.elapsedRealtime()
        if (!force && cloudHistorySyncedAt != 0L && now - cloudHistorySyncedAt < 10_000L) return cachedCloudHistory
        val hist = runCatching { cloud.history(active) }.getOrNull() ?: return cachedCloudHistory
        if (credentials !== active) return cachedCloudHistory
        TvLocalStore.mergeCloudHistory(hist)
        cachedCloudHistory = hist
        cloudHistorySyncedAt = SystemClock.elapsedRealtime()
        return hist
    }

    suspend fun refreshCloudHistory(force: Boolean = false): List<CloudProgress> =
        withContext(Dispatchers.IO) { refreshCloudHistoryBlocking(force) }

    /** 删除观看历史：已登录时必须先在红果云端真实删除并回读确认；未登录时仅删除本机记录。 */
    fun deleteHistoryBlocking(ids: Collection<String>): Boolean {
        val targets = ids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (targets.isEmpty()) return true
        val creds = credentials
        if (creds == null) {
            TvLocalStore.removeHistory(targets)
            return true
        }
        val cached = cachedCloudHistory
        val knownIds = cached.map { it.series.id }.toSet()
        val missing = targets.filter { it !in knownIds }
        val fetched = if (missing.isNotEmpty()) {
            runCatching { cloud.history(creds) }.getOrNull().orEmpty()
        } else emptyList()
        val pool = (cached + fetched).associateBy { it.series.id }
        val entries = targets.mapNotNull { pool[it] }
        val extra = targets.filter { it !in pool }
        cloud.deleteHistory(creds, entries, extra)
        val after = runCatching { cloud.history(creds) }.getOrNull()
            ?: throw java.io.IOException("删除后无法确认云端历史，请稍后重试")
        val still = after.filter { it.series.id in targets }.map { it.series.title.ifBlank { it.series.id } }
        if (still.isNotEmpty()) throw java.io.IOException("云端历史删除未生效：${still.joinToString("、")}")
        TvLocalStore.removeHistory(targets)
        cachedCloudHistory = after
        cloudHistorySyncedAt = SystemClock.elapsedRealtime()
        TvLocalStore.mergeCloudHistory(after)
        return true
    }

    suspend fun deleteHistory(ids: Collection<String>): Boolean =
        withContext(Dispatchers.IO) { deleteHistoryBlocking(ids) }

    fun cloudHistory(): List<CloudProgress> = cachedCloudHistory

    fun favorites(): List<CloudFavorite> = cloud.favorites(credsOrThrow())

    fun setFavorite(seriesId: String, add: Boolean) {
        cloud.setFavorite(credsOrThrow(), seriesId, add)
    }

    fun likes(): Set<String> = cloud.likes(credsOrThrow())

    fun setSeriesLike(seriesId: String, liked: Boolean) {
        cloud.setSeriesLike(credsOrThrow(), seriesId, liked)
    }

    fun reservations(online: Boolean): List<CloudReservation> =
        cloud.reservations(credsOrThrow(), online)

    fun reserve(seriesId: String, reserved: Boolean) {
        cloud.reserve(credsOrThrow(), RelatedWork(Series(seriesId, ""), "", true), reserved)
    }

    fun cancelReservations(itemIds: List<String>, online: Boolean = true) {
        cloud.cancelSubscriptions(credsOrThrow(), itemIds, online)
    }

    fun uploadProgress(
        seriesId: String,
        seriesTitle: String,
        cover: String,
        vid: String,
        episodeIndex0: Int,
        positionMs: Long,
        durationMs: Long,
        episodeCount: Int,
    ): Boolean {
        val creds = credentials ?: return false
        return runCatching {
            cloud.upload(
                creds,
                CloudProgress(
                    series = Series(seriesId, seriesTitle, cover),
                    episodeId = vid,
                    episodeIndex = episodeIndex0.coerceAtLeast(0),
                    position = positionMs.coerceAtLeast(0L),
                    duration = durationMs.coerceAtLeast(0L),
                    updatedAt = System.currentTimeMillis(),
                    episodeCount = episodeCount.coerceAtLeast(0),
                ),
                episodeCount.coerceAtLeast(0),
            )
            true
        }.getOrDefault(false)
    }

    /** 供调试/兼容使用：直接读取账号当前凭据（不对外展示内容）。 */
    fun hasSession(): Boolean = credentials != null
}
