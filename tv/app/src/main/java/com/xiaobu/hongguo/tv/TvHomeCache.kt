package com.xiaobu.hongguo.tv

internal data class CachedPosterGridState(
    val items: List<Drama>,
    val page: Int,
    val hasMore: Boolean,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val updatedAt: Long
)

internal data class CachedPersonGridState(
    val people: List<RankPerson>,
    val page: Int,
    val hasMore: Boolean,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val updatedAt: Long
)

internal data class CachedFilterState(
    val rows: List<SelectorRow>,
    val selections: Map<String, Set<String>>,
    val results: List<Drama>,
    val page: Int,
    val hasMore: Boolean,
    val scrollIndex: Int,
    val scrollOffset: Int,
    val updatedAt: Long
)

/**
 * 首页各非自动播放标签的内存缓存：
 * 切换标签时先用缓存立即渲染，再在后台异步刷新，避免每次切换都整页重新加载。
 */
internal object TvHomeCache {
    private const val FRESH_FOR_MS = 120_000L

    private var accountKey: String = ""

    var rankingMeta: RankingMeta? = null
    var rankingGroup: String = ""
    var rankingBoard: String = ""
    var rankingGender: String = ""

    val posterGrids = mutableMapOf<String, CachedPosterGridState>()
    val personGrids = mutableMapOf<String, CachedPersonGridState>()

    var filter: CachedFilterState? = null

    var mineSub: String = "HISTORY"
    var mineHistory: List<Drama>? = null
    var mineFavorites: List<Drama>? = null
    var mineReservationsOnline: List<Drama>? = null
    var mineReservationsOffline: List<Drama>? = null

    fun reset(newAccountKey: String) {
        if (newAccountKey == accountKey) return
        accountKey = newAccountKey
        rankingMeta = null
        rankingGroup = ""
        rankingBoard = ""
        rankingGender = ""
        posterGrids.clear()
        personGrids.clear()
        filter = null
        mineSub = "HISTORY"
        mineHistory = null
        mineFavorites = null
        mineReservationsOnline = null
        mineReservationsOffline = null
    }

    fun isFresh(updatedAt: Long): Boolean =
        updatedAt > 0L && System.currentTimeMillis() - updatedAt < FRESH_FOR_MS
}
