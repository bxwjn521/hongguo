package com.xiaobu.hongguo.tablet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.Detail
import com.hongguotv.core.PlaybackDeviceSession
import com.hongguotv.core.Series
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject

enum class DownloadEpisodeState { PENDING, DOWNLOADING, DONE, FAILED }

data class DownloadEpisode(
    val order: Int, // 1-based，对应 S01E01
    val vid: String,
    val state: DownloadEpisodeState = DownloadEpisodeState.PENDING,
    val progress: Float = 0f,
    val error: String? = null,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
)

data class DownloadTask(
    val id: String,
    val series: Series,
    val season: Int,
    val folderName: String,
    val episodes: List<DownloadEpisode>,
    val createdAt: Long,
    val paused: Boolean = false,
    val completedAt: Long = 0L,
)

/**
 * 本地下载管理器：整季下载到应用私有目录，进程级协程在后台继续下载；
 * 重启后保留已完成的集数，未完成/半成品集数重新下载。
 */
object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val saveExecutor = Executors.newSingleThreadExecutor()
    private var initialized = false
    private lateinit var appContext: Context
    private lateinit var downloadsDir: File
    private lateinit var stateFile: File
    private val repository by lazy { ContentRepository(playbackSession = PlaybackDeviceSession.shared) }
    private val recentSources = PlaybackSourceCache()
    private val mutableTasks = mutableListOf<DownloadTask>()
    private val mutableCached = mutableListOf<DownloadTask>()
    private val jobs = mutableMapOf<String, Job>()
    private val claimedOrders = mutableSetOf<String>()
    // 全局并行下载最多 3 条分集同时下载（不管有多少任务，最多 3 条实际下载）
    private val downloadPermits = Semaphore(3)
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    var tasks by mutableStateOf<List<DownloadTask>>(emptyList())
        private set
    var cached by mutableStateOf<List<DownloadTask>>(emptyList())
        private set

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            initialized = true
            appContext = context.applicationContext
            AppSettings.init(appContext)
            downloadsDir = File(appContext.filesDir, "downloads").apply { mkdirs() }
            stateFile = File(downloadsDir, "download_state.json")
            loadLocked()
        }
        registerNetworkCallback()
        publish()
        synchronized(lock) {
            // 进程重启后自动恢复未暂停任务
            mutableTasks.toList().forEach { task ->
                if (!task.paused) scheduleTaskLocked(task.id)
            }
        }
    }

    private fun publish() {
        val t: List<DownloadTask>
        val c: List<DownloadTask>
        synchronized(lock) {
            t = mutableTasks.map { it.copy(episodes = it.episodes.map { ep -> ep.copy() }) }
            c = mutableCached.map { it.copy(episodes = it.episodes.map { ep -> ep.copy() }) }
        }
        mainHandler.post {
            tasks = t
            cached = c
        }
    }

    private fun saveAsync() {
        val payload = synchronized(lock) {
            JSONObject()
                .put("tasks", JSONArray().apply { mutableTasks.forEach { put(taskToJson(it)) } })
                .put("cached", JSONArray().apply { mutableCached.forEach { put(taskToJson(it)) } })
                .toString()
        }
        saveExecutor.execute {
            runCatching {
                val tmp = File(stateFile.parentFile, stateFile.name + ".tmp")
                tmp.writeText(payload)
                if (stateFile.exists()) stateFile.delete()
                if (!tmp.renameTo(stateFile)) stateFile.writeText(payload)
            }
        }
    }

    private fun taskToJson(task: DownloadTask): JSONObject =
        JSONObject()
            .put("id", task.id)
            .put("series", task.series.toJson())
            .put("season", task.season)
            .put("folderName", task.folderName)
            .put("createdAt", task.createdAt)
            .put("paused", task.paused)
            .put("completedAt", task.completedAt)
            .put("episodes", JSONArray().apply {
                task.episodes.forEach { ep ->
                    put(
                        JSONObject()
                            .put("order", ep.order)
                            .put("vid", ep.vid)
                            .put("state", ep.state.name)
                            .put("error", ep.error ?: "")
                            .put("totalBytes", ep.totalBytes)
                    )
                }
            })

    private fun taskFromJson(o: JSONObject): DownloadTask? {
        return runCatching {
            val seriesObj = o.optJSONObject("series") ?: return null
            val series = Series.fromJson(seriesObj)
            val season = o.optInt("season", 1).coerceAtLeast(1)
            val folderName = o.optString("folderName").ifBlank { safeSegment(baseSeriesTitle(series.title)) }
            val arr = o.optJSONArray("episodes") ?: JSONArray()
            val episodes = (0 until arr.length()).mapNotNull { i ->
                val e = arr.optJSONObject(i) ?: return@mapNotNull null
                val order = e.optInt("order", i + 1).coerceAtLeast(1)
                val vid = e.optString("vid")
                if (vid.isBlank()) return@mapNotNull null
                val stateName = e.optString("state")
                val done = stateName == DownloadEpisodeState.DONE.name
                DownloadEpisode(
                    order = order,
                    vid = vid,
                    state = if (done) DownloadEpisodeState.DONE else DownloadEpisodeState.PENDING,
                    progress = if (done) 1f else 0f,
                    error = null,
                    totalBytes = e.optLong("totalBytes", 0L),
                    downloadedBytes = 0L,
                )
            }
            if (episodes.isEmpty()) return null
            DownloadTask(
                id = o.optString("id").ifBlank { "${series.id}-S%02d".format(season) },
                series = series,
                season = season,
                folderName = folderName.ifBlank { safeSegment(series.title).ifBlank { series.id } },
                episodes = episodes,
                createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                paused = o.optBoolean("paused", false),
                completedAt = o.optLong("completedAt", 0L),
            )
        }.getOrNull()
    }

    private fun loadLocked() {
        mutableTasks.clear()
        mutableCached.clear()
        runCatching {
            if (!stateFile.exists()) return
            val root = JSONObject(stateFile.readText())
            root.optJSONArray("tasks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val task = arr.optJSONObject(i)?.let { taskFromJson(it) } ?: continue
                    // 核对已完成文件，不存在则重新下载
                    val fixed = task.copy(episodes = task.episodes.map { ep ->
                        val file = fileFor(task, ep.order)
                        if (ep.state == DownloadEpisodeState.DONE && file.exists()) {
                            val len = file.length()
                            ep.copy(
                                progress = 1f,
                                totalBytes = maxOf(ep.totalBytes, len),
                                downloadedBytes = len,
                            )
                        } else {
                            ep.copy(state = DownloadEpisodeState.PENDING, progress = 0f, downloadedBytes = 0L)
                        }
                    })
                    mutableTasks.add(fixed)
                }
            }
            root.optJSONArray("cached")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val task = arr.optJSONObject(i)?.let { taskFromJson(it) } ?: continue
                    val allExist = task.episodes.isNotEmpty() && task.episodes.all { fileFor(task, it.order).exists() }
                    if (allExist) {
                        mutableCached.add(task.copy(episodes = task.episodes.map { ep ->
                            val len = fileFor(task, ep.order).length()
                            ep.copy(
                                state = DownloadEpisodeState.DONE,
                                progress = 1f,
                                totalBytes = maxOf(ep.totalBytes, len),
                                downloadedBytes = len,
                            )
                        }))
                    }
                }
            }
        }
        // 清理残留：删除未被任何任务/已缓存引用的目录、分集文件及所有半成品 .part
        runCatching {
            val all = mutableTasks + mutableCached
            val keepFiles = all.flatMap { task ->
                task.episodes.map { fileFor(task, it.order).absolutePath }
            }.toSet()
            val keepFolders = all.map { it.folderName }.toSet()
            val keepSeasons = all.map { it.folderName to "S%02d".format(it.season) }.toSet()
            downloadsDir.listFiles()?.forEach { top ->
                if (top.isFile) {
                    if (!top.name.startsWith("download_state")) top.delete()
                } else {
                    if (top.name !in keepFolders) {
                        top.deleteRecursively()
                    } else {
                        top.listFiles()?.forEach { seasonDir ->
                            if (seasonDir.isDirectory) {
                                if ((top.name to seasonDir.name) !in keepSeasons) {
                                    seasonDir.deleteRecursively()
                                } else {
                                    seasonDir.listFiles()?.forEach { f ->
                                        if (f.isFile && (f.name.endsWith(".part") || f.absolutePath !in keepFiles)) f.delete()
                                    }
                                }
                            } else if (seasonDir.name.endsWith(".part")) {
                                seasonDir.delete()
                            }
                        }
                    }
                }
            }
        }
    }

    fun parseSeason(title: String): Int {
        val match = Regex("第\\s*([0-9零〇一二两三四五六七八九十百]+)\\s*季").find(title) ?: return 1
        return chineseNumber(match.groupValues[1]) ?: 1
    }

    private fun baseSeriesTitle(title: String): String =
        title.replace(Regex("第\\s*[0-9零〇一二两三四五六七八九十百]+\\s*季\\s*(?:完结篇|完結篇)?\\s*$"), "").trim().ifBlank { title.trim() }

    private fun safeSegment(raw: String): String {
        val cleaned = raw.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim('.', ' ')
        return cleaned.take(60).ifBlank { "短剧" }
    }

    private fun chineseNumber(raw: String): Int? {
        raw.trim().toIntOrNull()?.let { return it }
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3,
            '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        val t = raw.trim()
        if (t.length == 1) return digits[t[0]]
        if (t.startsWith("十")) return 10 + (digits[t.getOrNull(1)] ?: 0)
        if (t.length == 2 && t[1] == '十') return (digits[t[0]] ?: return null) * 10
        if (t.length == 3 && t[1] == '十') return (digits[t[0]] ?: return null) * 10 + (digits[t[2]] ?: 0)
        return null
    }

    fun seasonDir(folderName: String, season: Int): File =
        File(File(downloadsDir, folderName), "S%02d".format(season))

    fun fileFor(task: DownloadTask, order: Int): File =
        File(seasonDir(task.folderName, task.season), "S%02dE%02d.mp4".format(task.season, order))

    fun enqueue(series: Series, detail: Detail): String {
        if (!::downloadsDir.isInitialized) return "下载未初始化"
        if (detail.episodes.isEmpty()) return "暂无可下载剧集"
        val season = parseSeason(series.title)
        var folderName: String
        var already: Boolean
        synchronized(lock) {
            already = mutableTasks.any { it.series.id == series.id } || mutableCached.any { it.series.id == series.id }
            if (already) return ""
            val base = safeSegment(baseSeriesTitle(series.title)).ifBlank { safeSegment(series.id) }
            folderName = base
            val usedByOther = (mutableTasks + mutableCached).any {
                it.folderName == folderName && it.season == season && it.series.id != series.id
            }
            if (usedByOther) folderName = "${base.take(48)}_${series.id.takeLast(4)}"
        }
        val task = DownloadTask(
            id = "${series.id}-S%02d".format(season),
            series = series,
            season = season,
            folderName = folderName,
            episodes = detail.episodes.mapIndexed { idx, vid ->
                DownloadEpisode(order = idx + 1, vid = vid)
            },
            createdAt = System.currentTimeMillis(),
            paused = false,
        )
        synchronized(lock) {
            if (mutableTasks.any { it.id == task.id } || mutableCached.any { it.id == task.id }) return ""
            mutableTasks.add(task)
            scheduleTaskLocked(task.id)
        }
        publish()
        saveAsync()
        return "已加入下载"
    }

    fun isDownloadingOrCached(seriesId: String): Boolean =
        synchronized(lock) { mutableTasks.any { it.series.id == seriesId } || mutableCached.any { it.series.id == seriesId } }

    fun isCached(seriesId: String): Boolean =
        synchronized(lock) { mutableCached.any { it.series.id == seriesId } }

    fun isQueued(seriesId: String): Boolean =
        synchronized(lock) { mutableTasks.any { it.series.id == seriesId } }

    fun cachedDetail(seriesId: String): Detail? {
        val task = synchronized(lock) { mutableCached.firstOrNull { it.series.id == seriesId } } ?: return null
        val eps = task.episodes.sortedBy { it.order }.map { it.vid }
        if (eps.isEmpty()) return null
        return Detail(task.series, eps)
    }

    fun localFile(seriesId: String, episodeIndex: Int): File? {
        val task = synchronized(lock) { mutableCached.firstOrNull { it.series.id == seriesId } } ?: return null
        val order = episodeIndex + 1
        val ep = task.episodes.firstOrNull { it.order == order } ?: return null
        val file = fileFor(task, ep.order)
        return file.takeIf { it.exists() }
    }

    private fun registerNetworkCallback() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { onNetworkPolicyChanged() }
            override fun onLost(network: Network) { onNetworkPolicyChanged() }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                onNetworkPolicyChanged()
            }
        }
        runCatching { cm.registerNetworkCallback(NetworkRequest.Builder().build(), callback) }
        networkCallback = callback
    }

    private fun canDownloadNow(): Boolean {
        if (AppSettings.allowMobileDownload) return true
        val cm = connectivityManager ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /** 设置变化或网络切换时调用：不允许移动数据时挂起，连上 WiFi 后自动继续。 */
    fun onNetworkPolicyChanged() {
        if (canDownloadNow()) {
            val ids = synchronized(lock) {
                mutableTasks.filter { task ->
                    !task.paused && task.episodes.any { it.state == DownloadEpisodeState.PENDING }
                }.map { it.id }
            }
            if (ids.isNotEmpty()) {
                synchronized(lock) { ids.forEach { scheduleTaskLocked(it) } }
            }
        } else {
            val changed = synchronized(lock) {
                var any = false
                for (i in mutableTasks.indices) {
                    val task = mutableTasks[i]
                    if (task.paused) continue
                    val hasWork = task.episodes.any {
                        it.state == DownloadEpisodeState.PENDING || it.state == DownloadEpisodeState.DOWNLOADING
                    }
                    if (!hasWork) continue
                    val hadJob = jobs.remove(task.id)?.also { it.cancel() } != null
                    val reset = task.episodes.any { it.state == DownloadEpisodeState.DOWNLOADING }
                    if (reset) {
                        mutableTasks[i] = task.copy(episodes = task.episodes.map { ep ->
                            if (ep.state == DownloadEpisodeState.DOWNLOADING) {
                                ep.copy(state = DownloadEpisodeState.PENDING, progress = 0f, error = null, downloadedBytes = 0L)
                            } else ep
                        })
                    }
                    if (hadJob || reset) any = true
                }
                any
            }
            if (changed) {
                publish()
                saveAsync()
            }
        }
    }

    private fun scheduleTaskLocked(taskId: String) {
        if (jobs[taskId]?.isActive == true) return
        if (!canDownloadNow()) return
        val task = mutableTasks.firstOrNull { it.id == taskId } ?: return
        if (task.paused) return
        if (task.episodes.none { it.state == DownloadEpisodeState.PENDING }) return
        val job = scope.launch { runTask(taskId) }
        jobs[taskId] = job
    }

    private suspend fun runTask(taskId: String) {
        coroutineScope {
            repeat(3) {
                launch { workerLoop(taskId) }
            }
        }
        finishTask(taskId)
    }

    private suspend fun workerLoop(taskId: String) {
        while (true) {
            val order = claimNextPending(taskId) ?: return
            try {
                downloadEpisodeWithRetries(taskId, order)
            } finally {
                synchronized(lock) { claimedOrders.remove("$taskId:$order") }
            }
        }
    }

    private fun claimNextPending(taskId: String): Int? {
        if (!canDownloadNow()) return null
        return synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return null
            val task = mutableTasks[idx]
            if (task.paused) return null
            // 只做内部预占，分集界面仍保持“等待”，等拿到全局下载名额后才标记为下载中
            val ep = task.episodes.firstOrNull {
                it.state == DownloadEpisodeState.PENDING && "$taskId:${it.order}" !in claimedOrders
            } ?: return null
            claimedOrders.add("$taskId:${ep.order}")
            ep.order
        }
    }

    private suspend fun downloadEpisodeWithRetries(taskId: String, order: Int) {
        var retries = 0
        while (true) {
            val cancelled = try {
                downloadPermits.withPermit {
                    downloadEpisode(taskId, order)
                }
                false
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                true
            }
            if (!cancelled) return
            val paused = synchronized(lock) {
                mutableTasks.firstOrNull { it.id == taskId }?.paused ?: true
            }
            if (paused) {
                markEpisode(taskId, order, DownloadEpisodeState.PENDING, 0f, null)
                return
            }
            if (retries >= 3) {
                markEpisode(taskId, order, DownloadEpisodeState.FAILED, 0f, "下载失败，已重试3次", downloadedBytes = 0L)
                saveAsync()
                return
            }
            retries++
            markEpisode(taskId, order, DownloadEpisodeState.DOWNLOADING, 0f, "重试中($retries/3)", downloadedBytes = 0L)
            delay(600L * retries)
        }
    }

    private suspend fun downloadEpisode(taskId: String, order: Int) {
        val task = synchronized(lock) { mutableTasks.firstOrNull { it.id == taskId } } ?: return
        val ep = task.episodes.firstOrNull { it.order == order } ?: return
        if (ep.state == DownloadEpisodeState.DONE) return
        markEpisode(taskId, order, DownloadEpisodeState.DOWNLOADING, 0f, null)
        val finalFile = fileFor(task, order)
        val dir = finalFile.parentFile ?: throw IOException("目录无效")
        dir.mkdirs()
        val partFile = File(dir, finalFile.name + "." + System.nanoTime() + ".part")
        partFile.delete()
        var lastPublish = 0L
        try {
            val opened = openDownloadStream(ep.vid)
            opened.use { stream ->
                val video = stream.video
                val total = video.total
                if (total <= 0L) throw IOException("无法获取视频大小")
                updateEpisodeProgress(taskId, order, 0f, 0L, total)
                FileOutputStream(partFile).use { out ->
                    var pos = 0L
                    while (pos < total) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        val want = minOf(256L * 1024L, total - pos).toInt()
                        val bytes = video.read(pos, want)
                        if (bytes.isEmpty()) break
                        out.write(bytes)
                        pos += bytes.size
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastPublish >= 220L) {
                            lastPublish = now
                            updateEpisodeProgress(taskId, order, pos.toFloat() / total.toFloat(), pos, total)
                        }
                    }
                    out.flush()
                    if (pos != total) throw IOException("下载不完整")
                }
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) throw IOException("保存失败")
            markEpisode(
                taskId, order, DownloadEpisodeState.DONE, 1f, null,
                totalBytes = finalFile.length(), downloadedBytes = finalFile.length()
            )
            saveAsync()
        } catch (c: CancellationException) {
            partFile.delete()
            throw c
        } catch (e: Exception) {
            partFile.delete()
            throw e
        }
    }

    private suspend fun openDownloadStream(vid: String): OpenedStream {
        val result = openStream(
            http = repository.http,
            repository = repository,
            id = vid,
            maxQuality = 1080,
            supportsRendition = { true },
            recentSources = recentSources,
            initialBytes = 64 * 1024,
            speculative = false,
            allowQualityFallback = true,
            preferFullHd = false,
        ) { true }
        return result ?: throw IOException("没有可下载的片源")
    }

    private fun updateEpisodeProgress(taskId: String, order: Int, progress: Float, downloadedBytes: Long, totalBytes: Long = -1L) {
        synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            val task = mutableTasks[idx]
            val epIdx = task.episodes.indexOfFirst { it.order == order }
            if (epIdx < 0) return
            val eps = task.episodes.toMutableList()
            val old = eps[epIdx]
            eps[epIdx] = old.copy(
                state = DownloadEpisodeState.DOWNLOADING,
                progress = progress.coerceIn(0f, 1f),
                downloadedBytes = downloadedBytes,
                totalBytes = if (totalBytes >= 0L) totalBytes else old.totalBytes,
            )
            mutableTasks[idx] = task.copy(episodes = eps)
        }
        publish()
    }

    private fun markEpisode(
        taskId: String,
        order: Int,
        state: DownloadEpisodeState,
        progress: Float,
        error: String?,
        totalBytes: Long = -1L,
        downloadedBytes: Long = -1L,
    ) {
        synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            val task = mutableTasks[idx]
            val epIdx = task.episodes.indexOfFirst { it.order == order }
            if (epIdx < 0) return
            val eps = task.episodes.toMutableList()
            val old = eps[epIdx]
            eps[epIdx] = old.copy(
                state = state,
                progress = progress.coerceIn(0f, 1f),
                error = error,
                totalBytes = if (totalBytes >= 0L) totalBytes else old.totalBytes,
                downloadedBytes = if (downloadedBytes >= 0L) downloadedBytes else old.downloadedBytes,
            )
            mutableTasks[idx] = task.copy(episodes = eps)
        }
        publish()
    }

    private fun finishTask(taskId: String) {
        var moved = false
        synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx >= 0) {
                val task = mutableTasks[idx]
                if (task.episodes.isNotEmpty() && task.episodes.all { it.state == DownloadEpisodeState.DONE }) {
                    mutableTasks.removeAt(idx)
                    mutableCached.add(task.copy(completedAt = System.currentTimeMillis()))
                    moved = true
                }
            }
        }
        publish()
        if (moved) saveAsync()
    }

    fun pauseTask(taskId: String) {
        synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            val task = mutableTasks[idx]
            mutableTasks[idx] = task.copy(
                paused = true,
                episodes = task.episodes.map { ep ->
                    if (ep.state == DownloadEpisodeState.DOWNLOADING) ep.copy(state = DownloadEpisodeState.PENDING, progress = 0f, error = null, downloadedBytes = 0L) else ep
                }
            )
            jobs.remove(taskId)?.cancel()
        }
        publish()
        saveAsync()
    }

    fun startTask(taskId: String) {
        synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            val task = mutableTasks[idx]
            mutableTasks[idx] = task.copy(
                paused = false,
                episodes = task.episodes.map { ep ->
                    if (ep.state == DownloadEpisodeState.FAILED) ep.copy(state = DownloadEpisodeState.PENDING, progress = 0f, error = null, downloadedBytes = 0L) else ep
                }
            )
            scheduleTaskLocked(taskId)
        }
        publish()
        saveAsync()
    }

    fun deleteTask(taskId: String) {
        val task = synchronized(lock) {
            val idx = mutableTasks.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            jobs.remove(taskId)?.cancel()
            mutableTasks.removeAt(idx)
        }
        runCatching { seasonDir(task.folderName, task.season).deleteRecursively() }
        runCatching {
            val parent = File(downloadsDir, task.folderName)
            if (parent.exists() && parent.list().isNullOrEmpty()) parent.delete()
        }
        publish()
        saveAsync()
    }

    fun deleteTasks(ids: Set<String>) {
        ids.forEach { deleteTask(it) }
    }

    fun deleteCached(taskId: String) {
        val task = synchronized(lock) {
            val idx = mutableCached.indexOfFirst { it.id == taskId }
            if (idx < 0) return
            mutableCached.removeAt(idx)
        }
        runCatching { seasonDir(task.folderName, task.season).deleteRecursively() }
        runCatching {
            val parent = File(downloadsDir, task.folderName)
            if (parent.exists() && parent.list().isNullOrEmpty()) parent.delete()
        }
        publish()
        saveAsync()
    }

    fun deleteCachedTasks(ids: Set<String>) {
        ids.forEach { deleteCached(it) }
    }

    fun pauseAll() {
        val ids = synchronized(lock) { mutableTasks.map { it.id } }
        ids.forEach { pauseTask(it) }
    }

    fun startAll() {
        val ids = synchronized(lock) {
            mutableTasks.map { it.id }.filter { id ->
                mutableTasks.firstOrNull { it.id == id }?.let { t ->
                    t.paused || t.episodes.any { it.state == DownloadEpisodeState.FAILED || it.state == DownloadEpisodeState.PENDING }
                } == true
            }
        }
        ids.forEach { startTask(it) }
    }

    fun taskDownloadedBytes(task: DownloadTask): Long {
        return task.episodes.sumOf { ep ->
            when (ep.state) {
                DownloadEpisodeState.DONE -> ep.downloadedBytes.takeIf { it > 0L }
                    ?: runCatching { fileFor(task, ep.order).length() }.getOrDefault(0L)
                DownloadEpisodeState.DOWNLOADING -> ep.downloadedBytes
                else -> 0L
            }
        }
    }

    fun taskTotalBytes(task: DownloadTask): Long {
        val episodes = task.episodes
        if (episodes.isEmpty()) return 0L
        val known = episodes.filter { it.totalBytes > 0L }
        if (known.size == episodes.size) return known.sumOf { it.totalBytes }
        if (known.isNotEmpty()) {
            // 尚未全部探测完总大小时，用已知分集的平均值估算总大小
            val avg = known.sumOf { it.totalBytes }.toDouble() / known.size.toDouble()
            return (avg * episodes.size.toDouble()).toLong()
        }
        return 0L
    }

    fun cachedTotalBytes(task: DownloadTask): Long {
        val fileSum = task.episodes.sumOf { ep ->
            runCatching { fileFor(task, ep.order).length() }.getOrDefault(0L)
        }
        return if (fileSum > 0L) fileSum else taskTotalBytes(task)
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0B"
        val b = bytes.toDouble()
        fun trim(v: Double): String {
            val s = if (v >= 100.0) String.format(java.util.Locale.US, "%.0f", v)
            else String.format(java.util.Locale.US, "%.1f", v)
            return if (s.endsWith(".0")) s.dropLast(2) else s
        }
        return when {
            b >= 1024.0 * 1024.0 * 1024.0 -> trim(b / (1024.0 * 1024.0 * 1024.0)) + "GB"
            b >= 1024.0 * 1024.0 -> trim(b / (1024.0 * 1024.0)) + "MB"
            b >= 1024.0 -> trim(b / 1024.0) + "KB"
            else -> "${bytes}B"
        }
    }

    fun taskProgress(task: DownloadTask): Float {
        if (task.episodes.isEmpty()) return 0f
        return task.episodes.sumOf { ep ->
            when (ep.state) {
                DownloadEpisodeState.DONE -> 1.0
                DownloadEpisodeState.DOWNLOADING -> ep.progress.toDouble()
                else -> 0.0
            }
        }.toFloat() / task.episodes.size.toFloat()
    }

    fun isTaskActive(task: DownloadTask): Boolean =
        !task.paused && task.episodes.any { it.state == DownloadEpisodeState.PENDING || it.state == DownloadEpisodeState.DOWNLOADING }
}
