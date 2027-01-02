package com.xiaobu.hongguo.tablet

import android.content.Context
import android.os.Looper
import android.os.Handler
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hongguotv.core.AccountCredentials
import com.hongguotv.core.AccountDeviceIdentity
import com.hongguotv.core.AppCommentPages
import com.hongguotv.core.CloudAccountClient
import com.hongguotv.core.CloudProgress
import com.hongguotv.core.CloudProfile
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.PhoneLogin
import com.hongguotv.core.RelatedWork
import com.hongguotv.core.QrAuthorizeInfo
import com.hongguotv.core.QrAuthorizer
import com.hongguotv.core.Series
import java.io.File
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

private class LocalAccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("hongguo_phone_account_secure", Context.MODE_PRIVATE)
    private val alias = "hongguo.phone.account.v1"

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

/** 红果账号本地直连：手机端直接与红果接口通信，不经过 NAS 服务端。 */
object AccountManager {
    private var store: LocalAccountStore? = null
    private var profileCache: android.content.SharedPreferences? = null
    private var pendingCancelPrefs: android.content.SharedPreferences? = null
    private var reservationBadgePrefs: android.content.SharedPreferences? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }
    private val cloud by lazy { CloudAccountClient(http) }
    private val retryGate = PhoneLogin.RetryGate { android.os.SystemClock.elapsedRealtime() }
    private var currentLogin: PhoneLogin? = null
    @Volatile
    private var credentials: AccountCredentials? = null
    private val cloudHistoryMutex = Mutex()
    @Volatile
    private var cachedCloudHistory: List<CloudProgress> = emptyList()
    @Volatile
    private var cloudHistorySyncedAt = 0L

    var signedIn by mutableStateOf(false)
        private set
    var likedIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var profile by mutableStateOf<CloudProfile?>(null)
        private set
    var statusMessage by mutableStateOf("")
        private set
    var syncing by mutableStateOf(false)
        private set

    fun currentCredentials(): AccountCredentials? = credentials

    private fun accountStorageKey(): String =
        profile?.id.orEmpty().trim().ifBlank { credentials?.cookie.orEmpty() }

    private fun loadPendingCancels(key: String): MutableMap<String, String> {
        val out = linkedMapOf<String, String>()
        val raw = pendingCancelPrefs?.getString("pending_$key", null) ?: return out
        runCatching {
            val obj = org.json.JSONObject(raw)
            obj.keys().forEach { seriesId ->
                val itemId = obj.optString(seriesId).trim()
                if (itemId.matches(Regex("[0-9]{1,30}"))) out[seriesId] = itemId
            }
        }
        return out
    }

    private fun savePendingCancels(key: String, pending: Map<String, String>) {
        runCatching {
            pendingCancelPrefs?.edit()?.putString("pending_$key", org.json.JSONObject(pending).toString())?.apply()
        }
    }

    var reservationsRefreshing by mutableStateOf(false)
        private set

    /** 首页「预约」标签海报：剧集 ID 和顺序严格来自官方已上线预约接口。 */
    var onlineReservationSeries by mutableStateOf<List<Series>>(emptyList())
        private set

    private fun isRecommendHeatBadge(text: String): Boolean =
        Regex("""^[0-9]+(\.[0-9]+)?[万亿]?热度$""").matches(text.trim())

    private fun reservationBadgeCheckedRecently(id: String): Boolean {
        val at = reservationBadgePrefs?.getLong("checked_$id", 0L) ?: 0L
        return at > 0L && System.currentTimeMillis() - at < 12 * 60 * 60 * 1000L
    }

    private fun markReservationBadgeChecked(ids: Collection<String>) {
        val prefs = reservationBadgePrefs ?: return
        val now = System.currentTimeMillis()
        val edit = prefs.edit()
        for (id in ids) edit.putLong("checked_$id", now)
        edit.apply()
    }

    /** 只请求官方已上线预约接口；返回的剧集 ID 即首页预约海报的唯一来源。 */
    fun refreshOnlineReservations(onDone: (() -> Unit)? = null) {
        val creds = credentials
        if (creds == null || reservationsRefreshing) {
            onDone?.invoke()
            return
        }
        reservationsRefreshing = true
        executor.execute {
            val loaded = runCatching { cloud.reservations(creds, true) }.getOrNull()
            if (loaded == null) {
                Handler(Looper.getMainLooper()).post {
                    reservationsRefreshing = false
                    onDone?.invoke()
                }
                return@execute
            }
            Handler(Looper.getMainLooper()).post {
                if (credentials == creds) {
                    LocalStore.mergeReservations(loaded)
                    LocalStore.pruneOnlineReservations(loaded.map { it.series.id }.toSet())
                    val current = loaded.mapNotNull { row ->
                        LocalStore.reservations.firstOrNull { it.series.id == row.series.id }?.series
                    }
                    onlineReservationSeries = current
                    // 已上线接口不带“新剧/红果首发”等 tag_info；按官方已上线 ID 精确匹配搜索补全官方角标。
                    val pending = current.filter { series ->
                        (series.officialBadge.isBlank() || isRecommendHeatBadge(series.officialBadge)) &&
                            !reservationBadgeCheckedRecently(series.id)
                    }
                    if (pending.isNotEmpty()) {
                        val pool = Executors.newFixedThreadPool(minOf(4, pending.size))
                        try {
                            for (series in pending) {
                                val title = series.title.trim()
                                if (title.isBlank()) {
                                    markReservationBadgeChecked(listOf(series.id))
                                    continue
                                }
                                pool.submit {
                                    val badge = runCatching {
                                        ContentRepository(http).officialBadgeForSeries(title, series.id)
                                    }.getOrDefault("")
                                    markReservationBadgeChecked(listOf(series.id))
                                    if (badge.isNotBlank()) {
                                        Handler(Looper.getMainLooper()).post {
                                            if (credentials == creds) {
                                                val next = onlineReservationSeries.map { item ->
                                                    if (item.id == series.id) item.copy(officialBadge = badge) else item
                                                }
                                                onlineReservationSeries = next
                                                next.firstOrNull { it.id == series.id }?.let {
                                                    LocalStore.updateReservationSeries(it)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } finally {
                            pool.shutdown()
                        }
                    }
                }
                reservationsRefreshing = false
                onDone?.invoke()
            }
        }
    }

    /** 手动刷新已上线/未上线预约列表（只合并预约，不动收藏和历史）。 */
    fun refreshReservations(onDone: (() -> Unit)? = null) {
        val creds = credentials
        if (creds == null || reservationsRefreshing) {
            onDone?.invoke()
            return
        }
        reservationsRefreshing = true
        val key = accountStorageKey()
        executor.execute {
            var anyOk = false
            var onlineOk = false
            var onlineIds: Set<String> = emptySet()
            val merged = mutableListOf<com.hongguotv.core.CloudReservation>()
            runCatching { cloud.reservations(creds, false) }.onSuccess {
                anyOk = true
                merged += it
            }
            runCatching { cloud.reservations(creds, true) }.onSuccess {
                anyOk = true
                onlineOk = true
                merged += it
                onlineIds = it.map { row -> row.series.id }.toSet()
            }
            if (!anyOk) {
                Handler(Looper.getMainLooper()).post {
                    reservationsRefreshing = false
                    onDone?.invoke()
                }
                return@execute
            }
            Handler(Looper.getMainLooper()).post {
                if (credentials == creds) {
                    LocalStore.mergeReservations(merged)
                    if (onlineOk) {
                        LocalStore.pruneOnlineReservations(onlineIds)
                        onlineReservationSeries = merged.asSequence()
                            .filter { it.online }
                            .mapNotNull { row -> LocalStore.reservations.firstOrNull { it.series.id == row.series.id }?.series }
                            .distinctBy { it.id }
                            .toList()
                    }
                }
                reservationsRefreshing = false
                onDone?.invoke()
            }
            retryPendingReservationCancels(creds, key, merged)
        }
    }

    private fun retryPendingReservationCancels(
        creds: AccountCredentials,
        key: String,
        reservations: List<com.hongguotv.core.CloudReservation>,
    ) {
        val pending = loadPendingCancels(key)
        if (pending.isEmpty()) return
        val onlineBySeries = reservations.filter { it.online }.associateBy { it.series.id }
        val remaining = pending.toMutableMap()
        for ((seriesId, itemId) in pending) {
            val online = onlineBySeries[seriesId]
            if (online == null) {
                remaining.remove(seriesId)
                Handler(Looper.getMainLooper()).post {
                    if (credentials == creds) LocalStore.removeReservation(seriesId)
                }
                continue
            }
            val targetId = online.itemId.takeIf { it.isNotBlank() } ?: itemId
            if (runCatching { cloud.cancelSubscriptions(creds, listOf(targetId), true) }.isSuccess) {
                remaining.remove(seriesId)
                Handler(Looper.getMainLooper()).post {
                    if (credentials == creds) LocalStore.removeReservation(seriesId)
                }
            }
        }
        if (remaining.size != pending.size) savePendingCancels(key, remaining)
    }

    /** 已上线预约剧播完最后一集：后台取消预约；失败则保留条目并写入待重试队列。 */
    fun autoCancelOnlineReservation(seriesId: String) {
        val creds = credentials ?: return
        val id = seriesId.trim()
        if (!id.matches(Regex("[0-9]{1,30}"))) return
        val key = accountStorageKey()
        val localItemId = LocalStore.reservations
            .firstOrNull { it.series.id == id && it.reservationItemId.isNotBlank() }
            ?.reservationItemId.orEmpty()
        executor.execute {
            try {
                var itemId = localItemId
                if (itemId.isBlank()) {
                    val online = runCatching { cloud.reservations(creds, true) }.getOrNull().orEmpty()
                    itemId = online.firstOrNull { it.series.id == id }?.itemId.orEmpty()
                }
                if (itemId.isBlank()) return@execute
                val ok = runCatching { cloud.cancelSubscriptions(creds, listOf(itemId), true) }.isSuccess
                Handler(Looper.getMainLooper()).post {
                    if (credentials != creds) return@post
                    if (ok) {
                        LocalStore.removeReservation(id)
                        val pending = loadPendingCancels(key)
                        if (pending.remove(id) != null) savePendingCancels(key, pending)
                    } else {
                        val pending = loadPendingCancels(key)
                        pending[id] = itemId
                        savePendingCancels(key, pending)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun withDeviceIdentity(creds: AccountCredentials): AccountCredentials =
        AccountDeviceIdentity.apply(creds, http)

    fun init(context: Context) {
        if (store != null) return
        val appContext = context.applicationContext
        store = LocalAccountStore(appContext)
        profileCache = appContext.getSharedPreferences("hongguo_account_profile_cache_v1", Context.MODE_PRIVATE)
        pendingCancelPrefs = appContext.getSharedPreferences("hongguo_account_pending_reserve_cancel_v1", Context.MODE_PRIVATE)
        reservationBadgePrefs = appContext.getSharedPreferences("hongguo_reservation_badge_checked_v1", Context.MODE_PRIVATE)
        val saved = store?.read()
        val upgradedSaved = saved?.let { AccountDeviceIdentity.applyCached(it) }
        if (saved != null && upgradedSaved != null && upgradedSaved != saved) {
            store?.save(upgradedSaved)
        }
        val savedWithDevice = upgradedSaved ?: saved
        val cachedProfile = readCachedProfile()
        if (savedWithDevice != null) {
            credentials = savedWithDevice
            profile = cachedProfile
            signedIn = true
            // 先用缓存的账号资料恢复已看集合同步上下文，避免启动后把账号数据误记到未登录空间
            LocalStore.ensureWatchedMigration()
            if (cachedProfile != null && cachedProfile.id.isNotBlank()) {
                LocalStore.mergeAnonymousWatchedIntoUser(cachedProfile.id)
                WatchSyncManager.scheduleSync()
            }
            executor.execute {
                val active = withDeviceIdentity(savedWithDevice)
                if (active != savedWithDevice && credentials == savedWithDevice) {
                    credentials = active
                    store?.save(active)
                }
                runCatching { cloud.profile(active) }.onSuccess { p ->
                    Handler(Looper.getMainLooper()).post {
                        profile = p
                        saveCachedProfile(p)
                        LocalStore.ensureWatchedMigration()
                        if (p.id.isNotBlank()) LocalStore.mergeAnonymousWatchedIntoUser(p.id)
                        WatchSyncManager.scheduleSync()
                    }
                }
                // 历史 / 收藏 / 预约同步放在后台延后执行，不抢占首页推荐流首屏请求
                runCatching { Thread.sleep(2500) }
                runCatching { syncCloudToLocal(active) }
            }
        } else {
            LocalStore.ensureWatchedMigration()
        }
    }

    private fun readCachedProfile(): CloudProfile? {
        val p = profileCache ?: return null
        val id = p.getString("id", "").orEmpty().trim()
        val nickname = p.getString("nickname", "").orEmpty()
        if (id.isBlank()) return null
        return CloudProfile(id, nickname.ifBlank { "红果用户" }, p.getString("avatar", "").orEmpty())
    }

    private fun saveCachedProfile(profile: CloudProfile?) {
        val p = profileCache ?: return
        if (profile == null) {
            p.edit().clear().apply()
        } else {
            p.edit()
                .putString("id", profile.id)
                .putString("nickname", profile.nickname)
                .putString("avatar", profile.avatar)
                .apply()
        }
    }

    /** 发送短信验证码（阻塞调用，请在 IO 线程执行）。 */
    fun sendCode(mobile: String): PhoneLogin.Sent {
        val login = PhoneLogin(http, retryGate)
        currentLogin = login
        return login.send(mobile.trim())
    }

    /** 扫描其他红果登录二维码，解析来源与授权参数（阻塞调用，请在 IO 线程执行）。 */
    fun prepareQrAuthorize(scannedContent: String): QrAuthorizeInfo {
        val creds = credentials ?: throw IllegalStateException("请先登录当前红果账号，再扫码授权其他红果登录")
        return QrAuthorizer(http).prepare(creds, scannedContent)
    }

    /** 确认授权对方设备登录当前账号（阻塞调用）。 */
    fun confirmQrAuthorize(info: QrAuthorizeInfo) {
        val creds = credentials ?: throw IllegalStateException("请先登录当前红果账号")
        QrAuthorizer(http).confirm(creds, info)
    }

    /** 验证码登录并同步云端数据（阻塞调用，请在 IO 线程执行）。 */
    fun verifyAndLogin(code: String): CloudProfile {
        val login = currentLogin ?: throw IllegalStateException("请先获取验证码")
        val creds = withDeviceIdentity(login.verify(code.trim()))
        val p = cloud.profile(creds)
        credentials = creds
        store?.save(creds)
        signedIn = true
        profile = p
        saveCachedProfile(p)
        statusMessage = ""
        cachedCloudHistory = emptyList()
        cloudHistorySyncedAt = 0L
        likedIds = emptySet()
        // 未登录期间积攒的本地历史在登录后直接删除，不与云端历史合并；
        // 未登录期间记录的已看集合则并入当前红果账号，并触发 NAS 同步
        Handler(Looper.getMainLooper()).post {
            LocalStore.ensureWatchedMigration()
            LocalStore.clearHistory()
            if (p.id.isNotBlank()) LocalStore.mergeAnonymousWatchedIntoUser(p.id)
            WatchSyncManager.scheduleSync()
        }
        runCatching { syncCloudToLocal(creds) }
        currentLogin = null
        return p
    }

    private fun syncCloudToLocal(creds: AccountCredentials) {
        syncing = true
        try {
            val fav = runCatching { cloud.favorites(creds) }.getOrNull().orEmpty().map { it.series }
            val res = runCatching { cloud.reservations(creds, false) }.getOrNull().orEmpty() +
                runCatching { cloud.reservations(creds, true) }.getOrNull().orEmpty()
            val histResult = runCatching { cloud.history(creds) }
            val hist = histResult.getOrNull().orEmpty()
            if (histResult.isSuccess) {
                cachedCloudHistory = hist
                cloudHistorySyncedAt = android.os.SystemClock.elapsedRealtime()
            }
            val likes = runCatching { cloud.likes(creds) }.getOrNull()
            // LocalStore 使用 Compose SnapshotStateList，必须在主线程合并，避免后台同步与首页读取并发导致
            // ConcurrentModificationException 闪退
            Handler(Looper.getMainLooper()).post {
                if (likes != null && credentials == creds) likedIds = likes
                LocalStore.mergeCloud(fav, res, hist)
            }
        } finally {
            syncing = false
        }
    }

    fun logout() {
        credentials = null
        profile = null
        saveCachedProfile(null)
        signedIn = false
        statusMessage = ""
        cachedCloudHistory = emptyList()
        cloudHistorySyncedAt = 0L
        likedIds = emptySet()
        onlineReservationSeries = emptyList()
        store?.clear()
    }

    /**
     * 拉取云端观看历史并合并到本机（只在新于本机记录时覆盖），返回云端历史列表。
     * 用于同一账号跨端续播：其它端更新云端进度后，本机打开剧集能直接定位到对应集数。
     */
    suspend fun refreshCloudHistory(force: Boolean = false): List<CloudProgress> {
        credentials ?: return emptyList()
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && cloudHistorySyncedAt != 0L && now - cloudHistorySyncedAt < 10_000L) return cachedCloudHistory
        return cloudHistoryMutex.withLock {
            val active = credentials ?: return@withLock emptyList()
            val now2 = android.os.SystemClock.elapsedRealtime()
            if (!force && cloudHistorySyncedAt != 0L && now2 - cloudHistorySyncedAt < 10_000L) return@withLock cachedCloudHistory
            val hist = withContext(Dispatchers.IO) {
                runCatching { cloud.history(active) }.getOrNull()
            } ?: return@withLock cachedCloudHistory
            if (credentials != active) return@withLock cachedCloudHistory
            withContext(Dispatchers.Main) {
                LocalStore.mergeCloudHistory(hist)
            }
            cachedCloudHistory = hist
            cloudHistorySyncedAt = android.os.SystemClock.elapsedRealtime()
            hist
        }
    }

    /**
     * 删除观看历史：已登录时必须先在红果云端真实删除并回读确认，再删除本机记录；
     * 未登录时历史仅在本机，直接删除本机记录。
     */
    fun deleteHistory(ids: Collection<String>, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        val targets = ids.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (targets.isEmpty()) {
            onDone(true, null)
            return
        }
        val creds = credentials
        if (creds == null) {
            Handler(Looper.getMainLooper()).post {
                LocalStore.removeHistory(targets)
                onDone(true, null)
            }
            return
        }
        executor.execute {
            val result = runCatching {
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
                val still = after.filter { it.series.id in targets }
                    .map { it.series.title.ifBlank { it.series.id } }
                if (still.isNotEmpty()) {
                    throw java.io.IOException("云端历史删除未生效：${still.joinToString("、")}")
                }
                after
            }
            Handler(Looper.getMainLooper()).post {
                result.onSuccess { after ->
                    if (credentials != creds) {
                        onDone(false, "账号已切换，请重试")
                        return@post
                    }
                    LocalStore.removeHistory(targets)
                    cachedCloudHistory = after
                    cloudHistorySyncedAt = android.os.SystemClock.elapsedRealtime()
                    LocalStore.mergeCloudHistory(after)
                    onDone(true, null)
                }.onFailure { err ->
                    onDone(false, err.message ?: "删除历史失败，请稍后重试")
                }
            }
        }
    }

    fun onFavoriteChanged(series: Series, add: Boolean) {
        val creds = credentials ?: return
        executor.execute { runCatching { cloud.setFavorite(creds, series.id, add) } }
    }

    fun toggleSeriesLike(seriesId: String, liked: Boolean, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        val creds = credentials
        if (creds == null) {
            onDone(false, "请先登录")
            return
        }
        likedIds = if (liked) likedIds + seriesId else likedIds - seriesId
        executor.execute {
            val result = runCatching { cloud.setSeriesLike(creds, seriesId, liked) }
            Handler(Looper.getMainLooper()).post {
                if (result.isFailure) {
                    if (credentials == creds) likedIds = if (liked) likedIds - seriesId else likedIds + seriesId
                    onDone(false, result.exceptionOrNull()?.message ?: "点赞保存失败")
                } else {
                    onDone(true, null)
                }
            }
        }
    }

    fun onReserve(series: Series, reserved: Boolean = true) {
        val creds = credentials ?: return
        executor.execute {
            runCatching {
                cloud.reserve(creds, RelatedWork(series, "", true), reserved)
            }
        }
    }

    /** 预约未上线剧：官方接口确认成功后再由调用方更新本地。 */
    fun reserveReservation(series: Series, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        val creds = credentials
        if (creds == null) {
            onDone(false, "请先登录红果账号")
            return
        }
        executor.execute {
            val result = runCatching { cloud.reserve(creds, RelatedWork(series, "", true), true) }
            Handler(Looper.getMainLooper()).post {
                if (credentials != creds) return@post
                result.onSuccess { onDone(true, null) }
                    .onFailure { onDone(false, it.message ?: "预约失败，请稍后重试") }
            }
        }
    }

    /**
     * 取消预约：已上线走官方预约列表取消接口（预约条目 ID + is_online=true），
     * 未上线走官方预约开关接口；接口确认成功后才由调用方更新本地，失败保留原状态并提示。
     */
    fun cancelReservation(
        series: Series,
        reservationItemId: String = "",
        online: Boolean = false,
        onDone: (Boolean, String?) -> Unit = { _, _ -> },
    ) {
        val creds = credentials
        if (creds == null) {
            onDone(false, "请先登录红果账号")
            return
        }
        val hintId = reservationItemId.trim()
        executor.execute {
            var localOnly = false
            val result = runCatching {
                if (online || hintId.isNotBlank()) {
                    var targetId = hintId
                    if (targetId.isBlank()) {
                        targetId = cloud.reservations(creds, true)
                            .firstOrNull { it.series.id == series.id }
                            ?.itemId
                            .orEmpty()
                            .trim()
                    }
                    if (targetId.isBlank()) {
                        // 官方在线列表暂时没有（本地按可播状态纠正出的预约）：尝试按官方未上线记录取消
                        val offline = runCatching {
                            cloud.reservations(creds, false).firstOrNull { it.series.id == series.id }
                        }.getOrNull()
                        if (offline != null) {
                            val offId = offline.itemId.trim()
                            if (offId.isNotBlank()) {
                                cloud.cancelSubscriptions(creds, listOf(offId), false)
                            } else {
                                cloud.reserve(creds, RelatedWork(series, "", true), false)
                            }
                        } else {
                            // 官方两处列表均无记录（如本地纠正出的测试/残留条目）：只清理本地，不再提示未找到预约记录
                            localOnly = true
                        }
                    } else {
                        cloud.cancelSubscriptions(creds, listOf(targetId), true)
                    }
                } else if (series.id.startsWith("reservation:")) {
                    // 没有可播放剧集 ID 的未上线预约条目：按预约条目 ID + is_online=false 官方取消
                    val targetId = series.id.removePrefix("reservation:").trim()
                    if (!targetId.matches(Regex("[0-9]{1,30}"))) throw IllegalStateException("预约编号无效")
                    cloud.cancelSubscriptions(creds, listOf(targetId), false)
                } else {
                    cloud.reserve(creds, RelatedWork(series, "", true), false)
                }
            }
            Handler(Looper.getMainLooper()).post {
                if (credentials != creds) return@post
                result.onSuccess {
                    if (localOnly) LocalStore.removeReservation(series.id)
                    onDone(true, null)
                }.onFailure { onDone(false, it.message ?: "取消预约失败，请稍后重试") }
            }
        }
    }

    fun setCommentLike(
        seriesId: String,
        commentId: String,
        liked: Boolean,
        targetType: Int = 1,
        serviceId: Int = 2,
    ): org.json.JSONObject {
        val creds = credentials ?: throw IllegalStateException("请先登录")
        return com.hongguotv.core.AppCommentPages().setLike(
            creds, seriesId, commentId, liked, targetType, serviceId,
        )
    }

    fun uploadCommentImage(file: File, fileName: String, mime: String): org.json.JSONObject {
        val creds = credentials ?: throw IllegalStateException("请先登录后再发送图片")
        return cloud.uploadCommentImage(creds, file, fileName, mime)
    }

    fun readComments(
        seriesId: String,
        episodeId: String,
        cursor: String,
        seriesLevel: Boolean,
    ): org.json.JSONObject =
        AppCommentPages().read(seriesId, episodeId, cursor, seriesLevel, credentials)

    fun readReplies(
        seriesId: String,
        episodeId: String,
        commentId: String,
        cursor: String,
        seriesLevel: Boolean,
    ): org.json.JSONObject {
        val creds = credentials
        if (creds != null) {
            runCatching {
                return AppCommentPages().readReplies(seriesId, episodeId, commentId, cursor, seriesLevel, creds)
            }
        }
        return AppCommentPages().readReplies(seriesId, episodeId, commentId, cursor, seriesLevel, null)
    }

    fun postComment(
        seriesId: String,
        episodeId: String,
        text: String,
        images: List<org.json.JSONObject>,
        seriesLevel: Boolean,
        score: Int = 0,
        commentId: String = "",
    ): org.json.JSONObject {
        val creds = credentials ?: throw IllegalStateException("请先登录后再评论")
        if (seriesLevel && commentId.isNotBlank()) {
            return AppCommentPages().updateComment(
                creds, seriesId, episodeId, commentId, text, images, seriesLevel, score,
            )
        }
        return AppCommentPages().addComment(creds, seriesId, episodeId, text, images, seriesLevel, score)
    }

    fun postReply(
        seriesId: String,
        episodeId: String,
        text: String,
        images: List<org.json.JSONObject>,
        seriesLevel: Boolean,
        replyToCommentId: String,
        replyToReplyId: String = "",
        replyToUserId: String = "",
        parentReplyId: String = "",
    ): org.json.JSONObject {
        val creds = credentials ?: throw IllegalStateException("请先登录后再回复")
        return AppCommentPages().addReply(
            creds, seriesId, episodeId, text, images, seriesLevel,
            replyToCommentId, replyToReplyId, replyToUserId, parentReplyId,
        )
    }

    fun uploadProgress(series: Series, episodeId: String, episodeIndex: Int, position: Long, duration: Long, episodeCount: Int) {
        val creds = credentials ?: return
        executor.execute {
            runCatching {
                cloud.upload(
                    creds,
                    CloudProgress(
                        series = series,
                        episodeId = episodeId,
                        episodeIndex = episodeIndex,
                        position = position.coerceAtLeast(0L),
                        duration = duration.coerceAtLeast(0L),
                        updatedAt = System.currentTimeMillis(),
                        episodeCount = episodeCount,
                    ),
                    episodeCount,
                )
            }
        }
    }
}
