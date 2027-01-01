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
        }
    }

    private fun accountKey(): String {
        if (!TVAccountManager.signedIn) return ""
        val creds = TVAccountManager.currentCredentials() ?: return ""
        val id = TVAccountManager.accountInfo()?.id.orEmpty().trim()
        return id.ifBlank { creds.cookie }
    }

    private fun pendingKey(accountKey: String): String = "pending_cancel_$accountKey"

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
                retryPendingLocked(key)
            } catch (e: Exception) {
                if (online.isEmpty()) error = e.message ?: "加载预约失败"
            } finally {
                loading = false
            }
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
        } else {
            val pending = loadPending(key)
            if (itemId !in pending) {
                pending.add(itemId)
                savePending(key, pending)
            }
        }
    }
}
