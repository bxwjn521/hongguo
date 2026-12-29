package com.xiaobu.hongguo.tv

/**
 * 播放页来源列表：当前季最后一集播完且没有下一季时，自动播放来源列表里的下一部作品。
 * 队列只在主线程读写（Compose 点击事件和 PlayerScreen 的 LaunchedEffect）。
 */
object PlayerPlayQueue {
    private var provider: (() -> List<Drama>)? = null
    private var anchorId: String = ""

    fun set(listProvider: (() -> List<Drama>)?, anchorId: String) {
        provider = listProvider
        this.anchorId = anchorId
    }

    fun clear() {
        provider = null
        anchorId = ""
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

    fun advanceTo(seriesId: String) {
        anchorId = seriesId
    }
}
