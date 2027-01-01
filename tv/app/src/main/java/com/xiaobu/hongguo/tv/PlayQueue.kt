package com.xiaobu.hongguo.tv

/**
 * 播放页的“下一部”队列：
 * - 固定列表：榜单/筛选等，按列表顺序
 * - 动态列表：首页真人/AI/推荐列表
 * - 推荐列表回落：历史/预约/搜索/收藏/相关剧集等来源，下一部从推荐列表第一条开始
 */
object PlayerPlayQueue {
    private var provider: (() -> List<Drama>)? = null
    private var dynamicProvider: (suspend (String) -> Drama?)? = null
    private var recommendProvider: (suspend (String) -> Drama?)? = null
    private var anchorId: String = ""
    private val history = ArrayDeque<Drama>()
    // 同一播放会话内记住每部剧已经确定的下一部，返回上一部后再前进仍进入同一部
    private val nextCache = mutableMapOf<String, Drama>()

    fun configureRecommend(provider: suspend (String) -> Drama?) {
        recommendProvider = provider
    }

    fun set(listProvider: (() -> List<Drama>)?, anchorId: String) {
        provider = listProvider
        dynamicProvider = null
        this.anchorId = anchorId
        nextCache.clear()
    }

    fun setDynamic(provider: suspend (String) -> Drama?, anchorId: String) {
        this.provider = null
        dynamicProvider = provider
        this.anchorId = anchorId
        nextCache.clear()
    }

    /** 回落推荐列表；anchor 为空表示从推荐列表第一条开始。 */
    fun useRecommend(anchorId: String = "") {
        provider = null
        dynamicProvider = null
        this.anchorId = anchorId
        nextCache.clear()
    }

    fun clear() {
        provider = null
        dynamicProvider = null
        anchorId = ""
        history.clear()
        nextCache.clear()
    }

    fun next(currentId: String): Drama? {
        val list = runCatching { provider?.invoke() }.getOrNull().orEmpty()
        if (list.isEmpty()) return null
        val currentIdx = list.indexOfFirst { it.seriesId == currentId }
        val anchorIdx = list.indexOfFirst { it.seriesId == anchorId }
        val idx = if (currentIdx >= 0) currentIdx else anchorIdx
        if (idx < 0) return null
        return list.drop(idx + 1).firstOrNull { it.seriesId != currentId }
    }

    suspend fun nextSuspend(currentId: String): Drama? {
        nextCache[currentId]?.let { cached ->
            if (cached.seriesId != currentId) return cached
        }
        val computed = when {
            dynamicProvider != null -> dynamicProvider!!.invoke(anchorId)
            provider == null && recommendProvider != null -> recommendProvider!!.invoke(anchorId)
            else -> next(currentId)
        }
        if (computed != null && computed.seriesId != currentId) {
            nextCache[currentId] = computed
        }
        return computed
    }

    fun advanceTo(seriesId: String) {
        anchorId = seriesId
    }

    fun recordHistory(drama: Drama) {
        if (drama.seriesId.isBlank()) return
        if (history.lastOrNull()?.seriesId != drama.seriesId) {
            history.addLast(drama)
            while (history.size > 30) history.removeFirst()
        }
    }

    fun previousHistory(currentId: String): Drama? {
        while (history.isNotEmpty()) {
            val candidate = history.removeLast()
            if (candidate.seriesId != currentId) return candidate
        }
        return null
    }

    fun currentAnchor(): String = anchorId
}

/** TV 预取的下一部/下一季详情缓存（短时间有效，切换时直接命中）。 */
object TvSeriesPrefetchCache {
    private data class Entry(val detail: SeriesDetail, val savedAt: Long)
    private val cache = object : LinkedHashMap<String, Entry>(8, 0.75f, true) {}

    @Synchronized
    fun put(detail: SeriesDetail) {
        if (detail.seriesId.isBlank()) return
        cache[detail.seriesId] = Entry(detail, System.nanoTime())
        while (cache.size > 8) cache.remove(cache.keys.first())
    }

    @Synchronized
    fun take(seriesId: String): SeriesDetail? {
        val entry = cache[seriesId] ?: return null
        cache.remove(seriesId)
        if (System.nanoTime() - entry.savedAt > 90_000_000_000L) return null
        return entry.detail
    }

    @Synchronized
    fun clear() = cache.clear()
}

/** 自动播放画布播完当前季后，把“显示下一季预约弹窗”的意图交给播放页。 */
object TvPendingUpcoming {
    private var detail: SeriesDetail? = null
    private var episodeIndex: Int = 0

    @Synchronized
    fun set(detail: SeriesDetail, episodeIndex: Int) {
        this.detail = detail
        this.episodeIndex = episodeIndex
    }

    @Synchronized
    fun take(seriesId: String): Int? {
        val d = detail ?: return null
        if (d.seriesId != seriesId) return null
        detail = null
        return episodeIndex
    }
}

/** TV 端推荐列表回落队列（独立于首页推荐自动流，避免互相重置游标）。 */
object TvRecommendQueue {
    private val items = mutableListOf<Drama>()
    private val seenIds = mutableSetOf<String>()
    private var page = 1
    private var hasMore = true

    suspend fun next(anchorId: String): Drama? {
        if (items.isEmpty() && hasMore) loadNextPage()
        if (items.isEmpty()) return null
        if (anchorId.isBlank()) return items.firstOrNull()
        var idx = items.indexOfFirst { it.seriesId == anchorId }
        if (idx < 0) return items.firstOrNull()
        var guard = 0
        while (idx + 1 >= items.size && hasMore && guard++ < 3) {
            val before = items.size
            loadNextPage()
            if (items.size == before) break
            idx = items.indexOfFirst { it.seriesId == anchorId }
            if (idx < 0) return items.firstOrNull()
        }
        return items.getOrNull(idx + 1)?.takeIf { it.seriesId != anchorId }
    }

    private suspend fun loadNextPage() {
        if (!hasMore) return
        val result = runCatching { ApiClient.getCatalog("recommend-queue", page) }.getOrNull()
        if (result == null) {
            hasMore = false
            return
        }
        page += 1
        hasMore = result.hasMore && result.results.isNotEmpty()
        result.results.forEach { drama ->
            if (seenIds.add(drama.seriesId)) items.add(drama)
        }
    }
}
