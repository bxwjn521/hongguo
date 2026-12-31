package com.xiaobu.hongguo.phone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hongguotv.core.PlaybackDeviceSession
import com.hongguotv.core.TomatoBook
import com.hongguotv.core.TomatoBookstoreFeedPage
import com.hongguotv.core.TomatoChapterContent
import com.hongguotv.core.TomatoDevice
import com.hongguotv.core.TomatoDirectory
import com.hongguotv.core.TomatoMessagePage
import com.hongguotv.core.TomatoNovelClient
import com.hongguotv.core.TomatoProfile
import com.hongguotv.core.TomatoSession
import com.hongguotv.core.TomatoRankVideo
import com.hongguotv.core.TomatoUnread
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

private class TomatoSecureStore(context: Context) {
    private val prefs = context.getSharedPreferences("hongguo_phone_tomato_secure", Context.MODE_PRIVATE)
    private val alias = "hongguo.phone.tomato.v1"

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

    fun read(): TomatoSession? {
        val raw = prefs.getString("session", null) ?: return null
        return runCatching {
            val plain = AccountCipher.decrypt(Base64.decode(raw, Base64.NO_WRAP), key(), false)
            TomatoSession.fromJson(String(plain, Charsets.UTF_8))
        }.getOrNull()
    }

    fun save(session: TomatoSession) {
        val raw = AccountCipher.encrypt(session.toJson().toByteArray(Charsets.UTF_8), key(), false)
        prefs.edit().putString("session", Base64.encodeToString(raw, Base64.NO_WRAP)).commit()
    }

    fun clear() {
        prefs.edit().remove("session").commit()
    }
}

data class BookstorePreload(
    val homeSections: Map<String, List<TomatoBook>> = emptyMap(),
    val extraSections: Map<String, List<TomatoBook>> = emptyMap(),
    val peakBooks: List<TomatoBook> = emptyList(),
    val dramaVideos: List<TomatoRankVideo> = emptyList(),
    val categories: List<Pair<Int, String>> = emptyList(),
    val feedCellId: String = "",
    val feedPage: TomatoBookstoreFeedPage = TomatoBookstoreFeedPage(),
)

data class BookDownloadProgress(
    val running: Boolean,
    val done: Int,
    val total: Int,
    val failed: Int,
    val message: String = "",
)

/** 番茄账号（aid=1967/8662）本地会话与原著阅读数据访问。 */
object TomatoAccountManager {
    private var store: TomatoSecureStore? = null
    private var appContext: Context? = null
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    private val client by lazy { TomatoNovelClient(http, PlaybackDeviceSession.shared) }

    @Volatile private var session: TomatoSession? = null
    @Volatile private var device: TomatoDevice? = null

    var signedIn by mutableStateOf(false)
        private set
    var profile by mutableStateOf<TomatoProfile?>(null)
        private set
    var statusMessage by mutableStateOf("")
        private set

    private val relatedIds = ConcurrentHashMap<String, String>()
    private val directories = ConcurrentHashMap<String, TomatoDirectory>()
    private val contents = ConcurrentHashMap<String, TomatoChapterContent>()
    private var shelfCache: List<TomatoBook>? = null
    @Volatile private var bookstorePreload: BookstorePreload? = null
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val downloadListeners = ConcurrentHashMap<String, (BookDownloadProgress) -> Unit>()
    private val latestDownloadProgress = ConcurrentHashMap<String, BookDownloadProgress>()
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    fun init(context: Context) {
        if (store != null) return
        appContext = context.applicationContext
        store = TomatoSecureStore(context.applicationContext)
        val saved = store?.read()
        if (saved != null) {
            session = saved
            device = saved.device
            profile = saved.profile
            signedIn = true
            syncCookieFromWebView()
            // 后台刷新阅读侧真实昵称与头像；失败保留本地会话，由接口请求再报错提示重新登录。
            Thread {
                runCatching { client.readingProfile(saved) }.onSuccess { fresh ->
                    val current = session
                    if (current != null && current.cookie == saved.cookie) {
                        val updated = current.copy(profile = fresh)
                        session = updated
                        store?.save(updated)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (session?.profile?.userId == fresh.userId) profile = fresh
                        }
                    }
                }
            }.start()
        }
    }

    fun currentSession(): TomatoSession? = session

    /** WebView 登录后部分会话 Cookie 可能稍晚落盘；同步一次当前 WebView Cookie，避免内容接口缺 Cookie。 */
    fun syncCookieFromWebView() {
        val current = session ?: return
        val cookie =
            runCatching {
                android.webkit.CookieManager.getInstance().getCookie("https://fanqienovel.com")
            }.getOrNull().orEmpty().trim()
        if (cookie.isBlank() || cookie == current.cookie) return
        val updated = current.copy(cookie = cookie)
        session = updated
        store?.save(updated)
    }

    /** 用网页登录得到的新 Cookie 验证并保存番茄会话。 */
    suspend fun loginWithCookie(cookie: String): TomatoProfile = withContext(Dispatchers.IO) {
        val clean = cookie.trim()
        if (clean.isBlank()) throw IllegalStateException("未获取到番茄登录 Cookie")
        val baseProfile = client.webProfile(clean)
        val currentDevice = device ?: TomatoDevice.create()
        val baseSession = TomatoSession(clean, baseProfile, currentDevice)
        val fresh = runCatching { client.readingProfile(baseSession) }.getOrElse { baseProfile }
        val next = baseSession.copy(profile = fresh)
        session = next
        device = currentDevice
        store?.save(next)
        directories.clear()
        shelfCache = null
        bookstorePreload = null
        progressCache = emptyMap()
        progressAt = 0L
        withContext(Dispatchers.Main) {
            profile = fresh
            signedIn = true
            statusMessage = ""
        }
        preloadBookstoreAndShelfAsync()
        fresh
    }

    fun logout() {
        session = null
        profile = null
        signedIn = false
        statusMessage = ""
        store?.clear()
        relatedIds.clear()
        directories.clear()
        contents.clear()
        shelfCache = null
        bookstorePreload = null
        progressCache = emptyMap()
        progressAt = 0L
    }

    private fun requireSession(): TomatoSession =
        session ?: throw IllegalStateException("请先登录番茄账号")

    /** 短剧映射到的番茄原著 ID（仅映射，不保证可读）。 */
    suspend fun relatedBookId(seriesId: String): String? = withContext(Dispatchers.IO) {
        relatedIds[seriesId]?.let { return@withContext it }
        val id = client.relatedBookId(seriesId) ?: return@withContext null
        relatedIds[seriesId] = id
        id
    }

    /** 映射 + 目录校验；查不到/不可读返回 null（界面降级隐藏入口）。 */
    suspend fun resolveRelatedBook(seriesId: String): TomatoBook? = withContext(Dispatchers.IO) {
        val bookId = relatedBookId(seriesId) ?: return@withContext null
        val book = runCatching { directoryInternal(bookId).book }.getOrNull() ?: return@withContext null
        shelfCache?.firstOrNull { it.id == book.id } ?: book
    }

    suspend fun directory(bookId: String): TomatoDirectory = withContext(Dispatchers.IO) {
        directoryInternal(bookId)
    }

    private fun directoryInternal(bookId: String): TomatoDirectory {
        directories[bookId]?.let { return it }
        val result = client.directory(requireSession(), bookId)
        directories[bookId] = result
        return result
    }

    suspend fun chapterContent(bookId: String, itemId: String): TomatoChapterContent =
        withContext(Dispatchers.IO) {
            val cacheKey = "$bookId:$itemId"
            contents[cacheKey]?.let { return@withContext it }
            readChapterFromDisk(bookId, itemId)?.let {
                contents[cacheKey] = it
                return@withContext it
            }
            val result = client.chapterContent(requireSession(), bookId, itemId)
            if (contents.size > 40) contents.clear()
            contents[cacheKey] = result
            result
        }

    private fun bookCacheDir(bookId: String): File? {
        val ctx = appContext ?: return null
        return File(File(ctx.filesDir, "book_cache"), bookId)
    }

    private fun saveChapterToDisk(bookId: String, itemId: String, content: TomatoChapterContent) {
        val dir = bookCacheDir(bookId) ?: return
        runCatching {
            dir.mkdirs()
            val obj =
                JSONObject()
                    .put("title", content.title)
                    .put("paragraphs", JSONArray(content.paragraphs))
            val target = File(dir, "$itemId.json")
            val tmp = File(dir, "$itemId.tmp")
            tmp.writeText(obj.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(obj.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun readChapterFromDisk(bookId: String, itemId: String): TomatoChapterContent? {
        val file = File(bookCacheDir(bookId) ?: return null, "$itemId.json")
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            val obj = JSONObject(file.readText(Charsets.UTF_8))
            val arr = obj.optJSONArray("paragraphs") ?: JSONArray()
            val paragraphs = mutableListOf<String>()
            for (i in 0 until arr.length()) paragraphs += arr.optString(i)
            TomatoChapterContent(obj.optString("title"), paragraphs)
        }.getOrNull()
    }

    private fun deleteBookCache(bookIds: List<String>) {
        bookIds.forEach { id ->
            contents.keys.removeIf { it.startsWith("$id:") }
            bookCacheDir(id)?.deleteRecursively()
            latestDownloadProgress.remove(id)
            downloadJobs.remove(id)?.cancel()
        }
    }

    /** 当前下载进度（无记录返回 null）。 */
    fun downloadProgress(bookId: String): BookDownloadProgress? = latestDownloadProgress[bookId]

    /** 注册下载进度监听，返回当前进度；监听回调在主线程触发。 */
    fun addDownloadListener(bookId: String, listener: (BookDownloadProgress) -> Unit): BookDownloadProgress? {
        downloadListeners[bookId] = listener
        return latestDownloadProgress[bookId]
    }

    fun removeDownloadListener(bookId: String) {
        downloadListeners.remove(bookId)
    }

    /**
     * 下载本书全部章节到本地缓存。
     * 参考官包：先校验并自动加入书架，再串行逐章拉取（每章间隔约 120ms，失败最多重试 3 次），
     * 不做高并发并行请求，避免触发风控。已下载的章节会跳过，保证最终全部章节都在本地。
     */
    fun startDownloadBook(bookId: String) {
        if (downloadJobs[bookId]?.isActive == true) return
        val ctx = appContext ?: return
        fun emit(p: BookDownloadProgress) {
            latestDownloadProgress[bookId] = p
            mainHandler.post { downloadListeners[bookId]?.invoke(p) }
        }
        val job =
            downloadScope.launch {
                var done = 0
                var total = 0
                var failed = 0
                try {
                    emit(BookDownloadProgress(true, 0, 0, 0, "准备下载"))
                    requireSession()
                    if (!runCatching { shelfContains(bookId) }.getOrDefault(false)) {
                        runCatching { addToShelf(bookId) }
                    }
                    val dir = directory(bookId)
                    val chapters = dir.chapters
                    total = chapters.size
                    val dirFile = bookCacheDir(bookId) ?: throw IllegalStateException("无法创建缓存目录")
                    dirFile.mkdirs()
                    emit(BookDownloadProgress(true, 0, total, 0, "正在下载"))
                    for (ch in chapters) {
                        val file = File(dirFile, "${ch.itemId}.json")
                        if (file.exists() && file.length() > 0L) {
                            done++
                            emit(BookDownloadProgress(true, done, total, failed, "正在下载"))
                            continue
                        }
                        var ok = false
                        for (attempt in 0 until 3) {
                            val r = runCatching { client.chapterContent(requireSession(), bookId, ch.itemId) }
                            if (r.isSuccess) {
                                saveChapterToDisk(bookId, ch.itemId, r.getOrThrow())
                                contents["$bookId:${ch.itemId}"] = r.getOrThrow()
                                ok = true
                                break
                            }
                            delay(800L * (attempt + 1))
                        }
                        if (!ok) failed++
                        done++
                        emit(BookDownloadProgress(true, done, total, failed, "正在下载"))
                        // 串行请求，每章间隔 120ms，避免并发过多触发风控。
                        delay(120L)
                    }
                    emit(
                        BookDownloadProgress(
                            false,
                            done,
                            total,
                            failed,
                            if (failed > 0) "部分章节下载失败（$failed 章）" else "下载完成",
                        ),
                    )
                } catch (e: Exception) {
                    emit(BookDownloadProgress(false, done, total, failed, e.message ?: "下载失败"))
                } finally {
                    downloadJobs.remove(bookId)
                }
            }
        downloadJobs[bookId] = job
    }

    fun cachedBookstorePreload(): BookstorePreload? = bookstorePreload

    /** 启动后后台异步拉取书城与书架信息并写入缓存，不阻塞主线程和首页推荐播放。 */
    fun preloadBookstoreAndShelfAsync() {
        val active = session ?: return
        downloadScope.launch {
            coroutineScope {
                val shelf = async { runCatching { shelfBooks(false) } }
                val home = async { runCatching { client.bookstoreHomeSections(active) } }
                val extra = async { runCatching { client.bookstoreExtraSections(active) } }
                val peak = async { runCatching { client.bookstorePeakBooks(active) } }
                val drama = async { runCatching { client.bookstoreDramaVideos(active) } }
                val cats = async { runCatching { client.bookstoreCategories(active) } }
                val cell = async { runCatching { client.bookstoreFeedCellId(active) } }
                val cellId = cell.await().getOrNull().orEmpty()
                val feed = async {
                    runCatching {
                        client.bookstoreFeedPage(active, cellId.ifBlank { "6771300653491814414" }, 0, "")
                    }.getOrNull()
                }
                val feedPage = feed.await()
                val homeV = home.await()
                val extraV = extra.await()
                val peakV = peak.await()
                val dramaV = drama.await()
                val catsV = cats.await()
                shelf.await()
                if (session?.cookie != active.cookie) return@coroutineScope
                if (homeV.isSuccess || extraV.isSuccess || peakV.isSuccess || dramaV.isSuccess || feedPage != null) {
                    bookstorePreload =
                        BookstorePreload(
                            homeSections = homeV.getOrDefault(emptyMap()),
                            extraSections = extraV.getOrDefault(emptyMap()),
                            peakBooks = peakV.getOrDefault(emptyList()),
                            dramaVideos = dramaV.getOrDefault(emptyList()),
                            categories = catsV.getOrDefault(emptyList()),
                            feedCellId = cellId,
                            feedPage = feedPage ?: TomatoBookstoreFeedPage(),
                        )
                }
            }
        }
    }

    suspend fun shelfBooks(force: Boolean = false): List<TomatoBook> = withContext(Dispatchers.IO) {
        if (!force) shelfCache?.let { return@withContext it }
        val active = requireSession()
        val entries = client.shelfEntries(active)
        val addedMap = entries.associate { it.bookId to it.addShelfTime }
        val context = appContext
        val books =
            client.books(active, entries.map { it.bookId }) { url, headers ->
                context?.let { MetasecSigner.sign(it, url, headers) }
            }
        val progress = runCatching { client.readProgress(active) }.getOrDefault(emptyMap())
        val history = runCatching { client.readHistory(active) }.getOrDefault(emptyMap())
        val merged =
            books.map { book ->
                val p = progress[book.id]
                val h = history[book.id]
                val unread =
                    when {
                        book.chapterCount <= 0 -> -1
                        p != null -> (book.chapterCount - p.chapterOrder).coerceAtLeast(0)
                        else -> book.chapterCount
                    }
                val lastRead = maxOf(p?.readAtMs ?: 0L, h?.readAtMs ?: 0L)
                book.copy(
                    title = h?.title?.takeIf { it.isNotBlank() } ?: book.title,
                    unreadChapters = unread,
                    addShelfTime = addedMap[book.id] ?: 0L,
                    lastReadTime = lastRead,
                    readChapterOrder = p?.chapterOrder ?: 0,
                )
            }
        val sorted =
            merged.sortedWith(
                compareByDescending<TomatoBook> { it.lastReadTime }
                    .thenByDescending { it.addShelfTime }
            )
        shelfCache = sorted
        sorted
    }

    fun cachedShelfContains(bookId: String): Boolean? =
        shelfCache?.let { list -> list.any { it.id == bookId } }

    private var progressAt: Long = 0L
    private var progressCache: Map<String, com.hongguotv.core.TomatoReadingProgress> = emptyMap()

    /** 阅读历史分页（每次只拉一页，下滑时继续）。 */
    suspend fun historyPage(offset: Int, limit: Int = 40): Pair<List<TomatoBook>, Int?> =
        withContext(Dispatchers.IO) {
            val active = requireSession()
            val page = client.historyPage(active, offset, limit)
            val now = System.currentTimeMillis()
            if (progressCache.isEmpty() || now - progressAt > 5 * 60_000L) {
                progressCache = runCatching { client.readProgress(active) }.getOrDefault(emptyMap())
                progressAt = now
            }
            val seen = mutableSetOf<String>()
            val books =
                page.items.mapNotNull { item ->
                    if (!seen.add(item.bookId)) return@mapNotNull null
                    val p = progressCache[item.bookId]
                    TomatoBook(
                        id = item.bookId,
                        title = item.title.ifBlank { "番茄原著" },
                        cover = item.cover,
                        lastReadTime = item.readAtMs,
                        readChapterOrder = p?.chapterOrder ?: 0,
                        readChapterTitle = p?.chapterTitle.orEmpty(),
                        readSource = item.readSource,
                    )
                }
            books to (if (page.hasMore) page.nextOffset else null)
        }

    suspend fun shelfContains(bookId: String): Boolean = withContext(Dispatchers.IO) {
        client.shelfContains(requireSession(), bookId)
    }

    suspend fun addToShelf(bookId: String): Unit = withContext(Dispatchers.IO) {
        client.addToShelf(requireSession(), listOf(bookId))
        shelfCache = null
    }

    suspend fun videoFavorites(): List<String> = withContext(Dispatchers.IO) {
        client.videoFavorites(requireSession())
    }

    suspend fun removeFromShelf(bookIds: List<String>): Unit = withContext(Dispatchers.IO) {
        val ids = bookIds.distinct().filter { it.matches(Regex("[0-9]{1,30}")) }
        if (ids.isEmpty()) throw IllegalStateException("请选择要移出书架的书籍")
        client.removeFromShelf(requireSession(), ids)
        shelfCache = shelfCache?.filterNot { it.id in ids }
        // 移出书架时自动删除已下载的章节缓存。
        deleteBookCache(ids)
    }

    suspend fun unread(): TomatoUnread = withContext(Dispatchers.IO) {
        client.unread(requireSession())
    }

    suspend fun messages(groupType: Int, cursor: String = ""): TomatoMessagePage =
        withContext(Dispatchers.IO) { client.messages(requireSession(), groupType, cursor) }

    suspend fun bookDetail(bookId: String): TomatoBook =
        withContext(Dispatchers.IO) { client.bookDetail(requireSession(), bookId) }

    suspend fun bookReviews(bookId: String, count: Int = 3): com.hongguotv.core.TomatoBookReviews =
        withContext(Dispatchers.IO) { client.bookReviews(requireSession(), bookId, count) }

    // ---------- 书城（番茄官方接口） ----------

    suspend fun bookstoreHomeSections(): Map<String, List<TomatoBook>> =
        withContext(Dispatchers.IO) { client.bookstoreHomeSections(requireSession()) }

    suspend fun bookstoreFeedCellId(): String =
        withContext(Dispatchers.IO) { client.bookstoreFeedCellId(requireSession()) }

    suspend fun bookstoreFeedPage(cellId: String, offset: Int, sessionId: String = ""): com.hongguotv.core.TomatoBookstoreFeedPage =
        withContext(Dispatchers.IO) { client.bookstoreFeedPage(requireSession(), cellId, offset, sessionId) }

    suspend fun bookstoreExtraSections(): Map<String, List<TomatoBook>> =
        withContext(Dispatchers.IO) { client.bookstoreExtraSections(requireSession()) }

    suspend fun bookstorePeakBooks(): List<TomatoBook> =
        withContext(Dispatchers.IO) { client.bookstorePeakBooks(requireSession()) }

    suspend fun bookstoreDramaVideos(): List<com.hongguotv.core.TomatoRankVideo> =
        withContext(Dispatchers.IO) { client.bookstoreDramaVideos(requireSession()) }

    suspend fun rankLandingV1(
        genreTab: Int,
        algoType: Int,
        offset: Int = 0,
        limit: Int = 12,
        sessionId: String = "",
    ): com.hongguotv.core.TomatoRankLandingPage =
        withContext(Dispatchers.IO) {
            client.rankLandingV1(requireSession(), genreTab, algoType, offset, limit, sessionId)
        }

    suspend fun rankLanding(
        tabType: Int,
        algoType: Int = 0,
        offset: Int = 0,
        limit: Int = 16,
        changeType: Int = 4,
        sessionId: String = "",
    ): com.hongguotv.core.TomatoRankLandingPage =
        withContext(Dispatchers.IO) {
            client.rankLanding(requireSession(), tabType, algoType, offset, limit, changeType, sessionId)
        }

    suspend fun bookstoreCategories(): List<Pair<Int, String>> =
        withContext(Dispatchers.IO) { client.bookstoreCategories(requireSession()) }

    suspend fun categoryFrontPage(tabId: Int = -1): com.hongguotv.core.TomatoCategoryFrontPage =
        withContext(Dispatchers.IO) {
            val context = appContext ?: throw IllegalStateException("应用上下文未初始化")
            client.categoryFrontPage(requireSession(), tabId) { url, headers ->
                MetasecSigner.sign(context, url, headers)
            }
        }

    suspend fun categoryLandingPage(
        categoryId: Long,
        genreType: Int,
        queryGender: Int,
        categoryType: Int,
        selectedItems: String?,
        offset: Int,
        clientReqType: Int,
    ): com.hongguotv.core.TomatoCategoryLandingPage =
        withContext(Dispatchers.IO) {
            val context = appContext ?: throw IllegalStateException("应用上下文未初始化")
            client.categoryLandingPage(
                requireSession(),
                categoryId,
                genreType,
                queryGender,
                categoryType,
                selectedItems,
                offset,
                clientReqType,
            ) { url, headers ->
                MetasecSigner.sign(context, url, headers)
            }
        }

    suspend fun searchBooks(query: String, offset: Int = 0): List<TomatoBook> =
        withContext(Dispatchers.IO) { client.searchBooks(requireSession(), query, offset) }

    suspend fun replyToComment(
        bookId: String,
        groupId: String,
        commentId: String,
        text: String,
        images: List<com.hongguotv.core.TomatoUploadedImage> = emptyList(),
    ) = withContext(Dispatchers.IO) {
        client.replyToComment(requireSession(), bookId, groupId, commentId, text, images)
    }

    suspend fun publishParagraphComment(
        bookId: String,
        itemId: String,
        paragraphIndex: Int,
        paragraphText: String,
        text: String,
        itemVersion: String = "1",
        images: List<com.hongguotv.core.TomatoUploadedImage> = emptyList(),
        groupId: String = "",
    ): String? =
        withContext(Dispatchers.IO) {
            val context = appContext
            val signHeaders: ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? =
                context?.let { ctx -> { url, headers -> MetasecSigner.sign(ctx, url, headers) } }
            client.publishParagraphComment(
                requireSession(),
                bookId,
                itemId,
                paragraphIndex,
                paragraphText,
                text,
                itemVersion,
                images,
                groupId,
                signHeaders,
            )
        }

    suspend fun paragraphCommentCounts(bookId: String, itemId: String, itemVersion: String): Map<Int, Int> =
        withContext(Dispatchers.IO) { client.paragraphCommentCounts(requireSession(), bookId, itemId, itemVersion) }

    suspend fun paragraphComments(
        bookId: String,
        itemId: String,
        itemVersion: String,
        paraIndex: Int,
        offset: Int = 0,
        count: Int = 20,
    ): com.hongguotv.core.TomatoParagraphComments =
        withContext(Dispatchers.IO) {
            client.paragraphComments(requireSession(), bookId, itemId, itemVersion, paraIndex, offset, count)
        }

    suspend fun paragraphReplies(
        bookId: String,
        commentId: String,
        groupId: String,
        serviceId: Int = 1,
        offset: Int = 0,
        count: Int = 20,
    ): com.hongguotv.core.TomatoParagraphReplies =
        withContext(Dispatchers.IO) {
            client.paragraphReplies(requireSession(), bookId, commentId, groupId, serviceId, offset, count)
        }

    /** 重新拉取番茄阅读侧账号资料（昵称/头像），段评顶部头像使用。 */
    suspend fun refreshProfile(): TomatoProfile? = withContext(Dispatchers.IO) {
        val current = session ?: return@withContext null
        val fresh = runCatching { client.readingProfile(current) }.getOrNull() ?: return@withContext null
        val updated = current.copy(profile = fresh)
        session = updated
        store?.save(updated)
        withContext(Dispatchers.Main) {
            if (session?.profile?.userId == fresh.userId) profile = fresh
        }
        fresh
    }

    suspend fun fontTypes(): List<com.hongguotv.core.TomatoFontType> =
        withContext(Dispatchers.IO) { client.fontTypes(requireSession()) }

    suspend fun relatedVideo(
        bookId: String,
        videoVersionId: String = "",
        query: String = "",
    ): com.hongguotv.core.TomatoAdaptation =
        withContext(Dispatchers.IO) {
            val current = requireSession()
            val context = appContext
            if (context != null) {
                val official =
                    runCatching {
                        client.adaptationPanel(current, bookId) { url, headers ->
                            MetasecSigner.sign(context, url, headers)
                        }
                    }.getOrNull()
                if (official != null && !official.isEmpty) return@withContext official
            }
            client.relatedVideo(current, bookId, videoVersionId, query)
        }

    suspend fun searchEmoticons(keyword: String, offset: Int = 0): List<com.hongguotv.core.TomatoEmoticonImage> =
        withContext(Dispatchers.IO) { client.searchEmoticons(requireSession(), keyword, offset) }

    suspend fun favouriteEmoticons(offset: Int = 0): List<com.hongguotv.core.TomatoEmoticonImage> =
        withContext(Dispatchers.IO) { client.favouriteEmoticons(requireSession(), offset) }

    suspend fun uploadCommentPicture(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        width: Int,
        height: Int,
    ): com.hongguotv.core.TomatoUploadedImage =
        withContext(Dispatchers.IO) {
            val context = appContext
            val signHeaders: ((String, List<Pair<String, String>>) -> List<Pair<String, String>>?)? =
                context?.let { ctx -> { url, headers -> MetasecSigner.sign(ctx, url, headers) } }
            client.uploadCommentPicture(requireSession(), bytes, fileName, mimeType, width, height, signHeaders)
        }

    private fun readingPrefs() =
        appContext?.getSharedPreferences("hongguo_phone_tomato_reading", Context.MODE_PRIVATE)

    fun hasReadingProgress(bookId: String): Boolean =
        readingPrefs()?.contains("chapter_$bookId") ?: false

    fun readingProgress(bookId: String): Int =
        readingPrefs()?.getInt("chapter_$bookId", 0) ?: 0

    fun readingParagraphProgress(bookId: String): Int =
        readingPrefs()?.getInt("para_$bookId", 0) ?: 0

    fun readingProgressTimestamp(bookId: String): Long =
        readingPrefs()?.getLong("ts_$bookId", 0L) ?: 0L

    fun saveReadingProgress(bookId: String, index: Int, paragraph: Int = 0, atMs: Long = System.currentTimeMillis()) {
        readingPrefs()?.edit()
            ?.putInt("chapter_$bookId", index.coerceAtLeast(0))
            ?.putInt("para_$bookId", paragraph.coerceAtLeast(0))
            ?.putLong("ts_$bookId", atMs)
            ?.apply()
    }

    /** 官方单书阅读进度详情（read_progress/get）。 */
    suspend fun readingProgressDetail(bookId: String): org.json.JSONObject? = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext null
        runCatching {
            client.readingProgressDetail(requireSession(), bookId) { url, headers ->
                MetasecSigner.sign(context, url, headers)
            }
        }.getOrNull()
    }

    /** 官方云端该书的阅读进度（章节 + 章节内比例 + 时间戳）；无记录返回 null。 */
    suspend fun cloudReadingProgress(bookId: String): TomatoNovelClient.CloudProgress? =
        withContext(Dispatchers.IO) {
            val json = readingProgressDetail(bookId) ?: return@withContext null
            client.parseCloudProgress(json)
        }

    /** 上传阅读进度到番茄账号（read_progress/upload）。 */
    suspend fun uploadReadingProgress(
        bookId: String,
        chapterItemId: String,
        chapterIndex: Int,
        totalChapters: Int,
        paragraphIndex: Int,
        paragraphCount: Int,
    ): Boolean = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext false
        runCatching {
            client.uploadReadingProgress(
                requireSession(),
                bookId,
                chapterItemId,
                chapterIndex,
                totalChapters,
                paragraphIndex,
                paragraphCount,
                System.currentTimeMillis(),
            ) { url, headers ->
                MetasecSigner.sign(context, url, headers)
            }
        }.isSuccess
    }

    /** 番茄云端阅读进度（1-based 章节序号转 0-based），本地无记录时用于续读。 */
    suspend fun remoteReadingProgress(bookId: String): Int? = withContext(Dispatchers.IO) {
        val active = requireSession()
        val now = System.currentTimeMillis()
        if (progressCache.isEmpty() || now - progressAt > 5 * 60_000L) {
            progressCache = runCatching { client.readProgress(active) }.getOrDefault(emptyMap())
            progressAt = now
        }
        val order = progressCache[bookId]?.chapterOrder ?: return@withContext null
        if (order <= 0) null else order - 1
    }
}
