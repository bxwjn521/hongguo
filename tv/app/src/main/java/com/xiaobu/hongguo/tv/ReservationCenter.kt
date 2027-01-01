package com.xiaobu.hongguo.tv

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 已上线预约短剧的全局列表，供首页「预约」标签与播放页自动取消预约共用。 */
object ReservationCenter {
    private var prefs: SharedPreferences? = null
    private val mutex = Mutex()
    private var loadedAccountKey: String? = null

    var online by mutableStateOf<List<Drama>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences("hongguo_tv_reservation_center", Context.MODE_PRIVATE)
            restoreCachedForCurrentAccount()
        }
    }

    private fun accountKey(): String {
        if (!TVAccountManager.signedIn) return ""
        val creds = TVAccountManager.currentCredentials() ?: return ""
        val id = TVAccountManager.accountInfo()?.id.orEmpty().trim()
        return id.ifBlank { creds.cookie }
    }

    private fun pendingKey(accountKey: String): String = "pending_cancel_$accountKey"

    private fun onlineCacheKey(accountKey: String): String = "online_cache_$accountKey"

    private fun encodeDrama(drama: Drama): JSONObject = JSONObject().apply {
        put("seriesId", drama.seriesId)
        put("title", drama.title)
        put("cover", drama.cover)
        put("episodeCount", drama.episodeCount)
        put("description", drama.description)
        put("tags", JSONArray(drama.tags))
        put("badge", drama.badge.orEmpty())
        put("badgeColor", drama.badgeColor.orEmpty())
        put("watchedIndex", drama.watchedIndex)
        put("updatedAt", drama.updatedAt)
        put("publishAt", drama.publishAt)
        put("reservationItemId", drama.reservationItemId)
    }

    private fun decodeDrama(obj: JSONObject): Drama {
        val tags = mutableListOf<String>()
        obj.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val tag = arr.optString(i).trim()
                if (tag.isNotBlank()) tags.add(tag)
            }
        }
        return Drama(
            seriesId = obj.optString("seriesId"),
            title = obj.optString("title"),
            cover = obj.optString("cover"),
            episodeCount = obj.optInt("episodeCount"),
            description = obj.optString("description"),
            tags = tags,
            badge = obj.optString("badge").takeIf { it.isNotBlank() },
            badgeColor = obj.optString("badgeColor").takeIf { it.isNotBlank() },
            watchedIndex = obj.optInt("watchedIndex"),
            updatedAt = obj.optLong("updatedAt"),
            publishAt = obj.optLong("publishAt"),
            reservationItemId = obj.optString("reservationItemId"),
        )
    }

    private fun saveOnlineCache(key: String, list: List<Drama>) {
        if (key.isBlank()) return
        runCatching {
            val arr = JSONArray()
            for (drama in list) arr.put(encodeDrama(drama))
            prefs?.edit()?.putString(onlineCacheKey(key), arr.toString())?.apply()
        }
    }

    private fun loadOnlineCache(key: String): List<Drama> {
        if (key.isBlank()) return emptyList()
        return runCatching {
            val raw = prefs?.getString(onlineCacheKey(key), null) ?: return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { decodeDrama(it) }?.takeIf { it.seriesId.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    /** 冷启动时先恢复该账号上次缓存的已上线预约列表，切入预约标签无需等待网络加载。 */
    fun restoreCachedForCurrentAccount() {
        val key = accountKey()
        if (key.isBlank()) return
        val cached = loadOnlineCache(key)
        if (cached.isNotEmpty()) {
            online = cached
            loadedAccountKey = key
        }
    }

    private fun loadPending(accountKey: String): MutableList<String> {
        val raw = prefs?.getStringSet(pendingKey(accountKey), emptySet()).orEmpty()
        return raw.filter { it.matches(Regex("[0-9]{1,30}")) }.toMutableList()
    }

    private fun savePending(accountKey: String, ids: Collection<String>) {
        prefs?.edit()?.putStringSet(pendingKey(accountKey), ids.toSet())?.apply()
    }

    fun clearForAccountChange() {
        loadedAccountKey = null
        online = emptyList()
        error = null
    }

    suspend fun refresh(force: Boolean = false) {
        val key = accountKey()
        if (key.isBlank()) {
            clearForAccountChange()
            return
        }
        if (!force && (loading || loadedAccountKey == key)) return
        mutex.withLock {
            if (key != accountKey()) return
            if (!force && (loading || loadedAccountKey == key)) return
            loading = true
            error = null
            try {
                val list = withContext(Dispatchers.IO) { ApiClient.getReservations(true) }
                if (key != accountKey()) return
                online = list
                loadedAccountKey = key
                saveOnlineCache(key, list)
                retryPendingLocked(key)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (online.isEmpty()) error = e.message ?: "加载预约失败"
            } finally {
                loading = false
            }
        }
    }

    /** 从已上线预约列表及缓存中移除指定剧集（手动取消成功后同步列表用，不发请求）。 */
    fun removeOnlineLocal(seriesId: String) {
        val key = accountKey()
        val filtered = online.filterNot { it.seriesId == seriesId }
        if (filtered.size != online.size) {
            online = filtered
            saveOnlineCache(key, filtered)
        }
        TvHomeCache.mineReservationsOnline =
            TvHomeCache.mineReservationsOnline?.filterNot { it.seriesId == seriesId }
    }

    /** 用户手动取消已上线预约：调用官方取消接口，成功返回并同步本地列表，失败返回错误供弹窗提示。 */
    suspend fun cancelManualOnline(seriesId: String, itemIdHint: String = ""): Result<Unit> {
        val key = accountKey()
        if (key.isBlank()) return Result.failure(IllegalStateException("请先登录红果账号"))
        val validId = Regex("[0-9]{1,30}")
        var itemId = itemIdHint.trim()
        if (!itemId.matches(validId)) {
            itemId = online.firstOrNull { it.seriesId == seriesId }?.reservationItemId?.trim().orEmpty()
        }
        if (!itemId.matches(validId)) {
            refresh(force = true)
            itemId = online.firstOrNull { it.seriesId == seriesId }?.reservationItemId?.trim().orEmpty()
        }
        if (!itemId.matches(validId)) {
            return Result.failure(IllegalStateException("未找到预约记录，请刷新后重试"))
        }
        return try {
            withContext(Dispatchers.IO) { TVAccountManager.cancelReservations(listOf(itemId), true) }
            if (key == accountKey()) {
                removeOnlineLocal(seriesId)
                val pending = loadPending(key)
                if (pending.remove(itemId)) savePending(key, pending)
            }
            Result.success(Unit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 只重试之前失败待取消的预约，不重新拉取预约列表（用于回前台等非手动刷新场景）。 */
    suspend fun retryPendingOnly() {
        val key = accountKey()
        if (key.isBlank()) return
        mutex.withLock {
            if (key != accountKey()) return
            retryPendingLocked(key)
        }
    }

    private suspend fun retryPendingLocked(key: String) {
        val pending = loadPending(key)
        if (pending.isEmpty()) return
        var remaining = pending.toMutableList()
        for (itemId in pending) {
            val ok = withContext(Dispatchers.IO) {
                runCatching { TVAccountManager.cancelReservations(listOf(itemId), true) }.isSuccess
            }
            if (ok) {
                online = online.filterNot { it.reservationItemId == itemId }
                remaining.remove(itemId)
            }
        }
        savePending(key, remaining)
        saveOnlineCache(key, online)
    }

    /** 播放完最后一集时调用；只在已上线预约列表内生效，失败保留条目并写入待重试队列。 */
    suspend fun cancelOnline(seriesId: String) {
        val key = accountKey()
        if (key.isBlank()) return
        if (loadedAccountKey != key) refresh(force = true)
        var item = online.firstOrNull { it.seriesId == seriesId }
        if (item == null) {
            refresh(force = true)
            item = online.firstOrNull { it.seriesId == seriesId }
        }
        item ?: return
        val itemId = item.reservationItemId.trim()
        if (!itemId.matches(Regex("[0-9]{1,30}"))) return
        val ok = withContext(Dispatchers.IO) {
            runCatching { TVAccountManager.cancelReservations(listOf(itemId), true) }.isSuccess
        }
        if (key != accountKey()) return
        if (ok) {
            online = online.filterNot { it.reservationItemId == itemId }
            val remaining = loadPending(key).filterNot { it == itemId }
            savePending(key, remaining)
            saveOnlineCache(key, online)
        } else {
            val pending = loadPending(key)
            if (itemId !in pending) {
                pending.add(itemId)
                savePending(key, pending)
            }
        }
    }
}
