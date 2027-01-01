package com.xiaobu.hongguo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class PlayerSidebar { NONE, COMMENTS, RELATED, EPISODES }

private data class ReplyState(
    val open: Boolean = false,
    val loading: Boolean = false,
    val items: List<CommentItem> = emptyList(),
    val nextCursor: String = "",
    val hasMore: Boolean = false
)

private val QUALITY_OPTIONS = listOf(
    "auto" to "自动",
    "1080p" to "1080p",
    "720p" to "720p",
    "540p" to "540p",
    "360p" to "360p"
)

private val SPEED_OPTIONS = listOf("0.75", "1.0", "1.25", "1.5", "2.0", "3.0")

private data class UpcomingNextSeasonCard(
    val seriesId: String,
    val title: String,
    val cover: String,
    val seasonLabel: String,
    val publishAt: Long,
    val reservedCountText: String
)

private fun speedToLabel(speed: Float): String {
    val matched = SPEED_OPTIONS.firstOrNull { kotlin.math.abs(it.toFloat() - speed) < 0.01f }
    return matched ?: if (kotlin.math.abs(speed - 1f) < 0.01f) "1.0" else String.format(Locale.US, "%.2f", speed)
}

private fun qualityLabel(value: String): String =
    QUALITY_OPTIONS.firstOrNull { it.first == value }?.second ?: value

private fun formatPlayerTime(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}

private val COMMENT_EMOJI_MAP = mapOf(
    "笑哭" to "😂", "赞" to "👍", "强" to "👍", "弱" to "👎", "爽" to "😎", "酷" to "😎",
    "捂脸" to "🤦", "打脸" to "🤦", "偷笑" to "🤭", "捂嘴笑" to "🤭", "送心" to "💝",
    "爱心" to "❤️", "心碎" to "💔", "比心" to "❤️", "大笑" to "😆", "笑" to "😄",
    "微笑" to "🙂", "嘿嘿" to "😁", "呲牙" to "😁", "得意" to "😄", "吃瓜" to "🍉",
    "看戏" to "🍉", "鼓掌" to "👏", "吐" to "🤮", "送花" to "💐", "玫瑰" to "🌹",
    "爱慕" to "😍", "色" to "😍", "委屈" to "🥺", "可怜" to "🥺", "飞吻" to "😘",
    "快哭了" to "😢", "流泪" to "😭", "大哭" to "😭", "哭" to "😭", "奸笑" to "😏",
    "机智" to "😏", "没看够" to "🤤", "尬笑" to "😅", "汗" to "😅", "狗头" to "🐶",
    "doge" to "🐶", "666" to "👍", "ok" to "👌", "OK" to "👌", "思考" to "🤔",
    "惊呆" to "😱", "惊恐" to "😱", "发怒" to "😡", "怒" to "😡", "白眼" to "🙄",
    "困" to "😪", "睡" to "😴", "晕" to "😵", "发呆" to "😶", "害羞" to "😊",
    "可爱" to "🥰", "摸头" to "🥰", "哇" to "😮", "抱抱" to "🤗", "握手" to "🤝",
    "加油" to "💪", "胜利" to "✌️", "耶" to "✌️", "打招呼" to "👋", "再见" to "👋",
    "拜拜" to "👋", "感谢" to "🙏", "祈祷" to "🙏", "鞠躬" to "🙇", "灵光一闪" to "💡",
    "蛋糕" to "🎂", "礼物" to "🎁", "红包" to "🧧", "钱" to "💰", "咖啡" to "☕",
    "啤酒" to "🍺", "干杯" to "🍻", "裂开" to "💔", "骷髅" to "💀", "调皮" to "😜",
    "傲慢" to "😤", "哼" to "😤", "衰" to "😩", "火箭" to "🚀", "火" to "🔥",
    "赞赞" to "👍", "棒" to "👍", "厉害" to "👍", "鼓掌鼓掌" to "👏"
)

// 红果官网播放器表情编号表（53 个），图片走官方 CDN，与官网/官方 App 同款
private val COMMENT_OFFICIAL_EMOJI_IDS = mapOf(
    "微笑" to 1, "偷笑" to 2, "笑" to 3, "什么" to 4, "害羞" to 5,
    "爱慕" to 6, "飞吻" to 7, "奸笑" to 8, "尬笑" to 9, "思考" to 10,
    "撇嘴" to 11, "做鬼脸" to 12, "酷" to 13, "翻白眼" to 14, "惊呆" to 15,
    "震惊" to 16, "送心" to 17, "委屈" to 18, "快哭了" to 19, "笑哭" to 20,
    "哭" to 21, "大笑" to 22, "舔屏" to 23, "怒" to 24, "捂脸" to 25,
    "吐" to 26, "恐惧" to 27, "抓狂" to 28, "敬礼" to 29, "石化" to 30,
    "OK" to 31, "赞" to 32, "爱心" to 33, "伤心" to 34, "KISS" to 35,
    "懂了" to 36, "探究" to 37, "重拳出击" to 38, "吃瓜" to 39, "盯" to 40,
    "你细品" to 41, "赶稿中" to 42, "注意" to 43, "饱了" to 44, "码住" to 45,
    "学会了" to 46, "顶帖" to 47, "求爆更" to 48, "求关注" to 49, "爽" to 50,
    "鼓掌" to 51, "没看够" to 52, "送花" to 53
)

private const val COMMENT_OFFICIAL_EMOJI_BASE =
    "https://lf3-static.bytednsdoc.com/obj/eden-cn/ukj-slcvu-oadvyn/ljhwZthlaukjlkulzlp/share/emoji/8662/emoji_dr_"

private val COMMENT_EMOJI_REGEX = Regex("\\[([^\\[\\]]{1,8})\\]")

private fun commentEmojiFallback(key: String): String? =
    COMMENT_EMOJI_MAP[key] ?: COMMENT_EMOJI_MAP[key.lowercase()]

private fun commentEmojiOfficialId(key: String): Int? =
    COMMENT_OFFICIAL_EMOJI_IDS[key] ?: COMMENT_OFFICIAL_EMOJI_IDS[key.uppercase()]

// 用于弹幕等纯文本场景：官方表情图片无法内嵌时回退成 Unicode emoji
private fun parseCommentRichText(text: String): AnnotatedString {
    if (text.isEmpty()) return AnnotatedString("")
    return buildAnnotatedString {
        var last = 0
        for (match in COMMENT_EMOJI_REGEX.findAll(text)) {
            val key = match.groupValues[1]
            val emoji = commentEmojiFallback(key)
            if (emoji == null) continue
            if (match.range.first > last) append(text.substring(last, match.range.first))
            append(emoji)
            last = match.range.last + 1
        }
        if (last < text.length) append(text.substring(last))
    }
}

// 评论区富文本：官方表情按官网 CDN 图片内嵌显示，未知/加载失败回退系统 emoji
@Composable
private fun CommentRichText(
    text: String,
    fontSize: androidx.compose.ui.unit.TextUnit,
    lineHeight: androidx.compose.ui.unit.TextUnit,
    color: Color = TextMain,
    modifier: Modifier = Modifier
) {
    if (text.isEmpty()) return
    val inlineContent = mutableMapOf<String, InlineTextContent>()
    val emojiSize = (fontSize.value * 1.16f).sp
    var emojiIndex = 0
    val annotated = buildAnnotatedString {
        var last = 0
        for (match in COMMENT_EMOJI_REGEX.findAll(text)) {
            val key = match.groupValues[1]
            val officialId = commentEmojiOfficialId(key)
            val fallback = commentEmojiFallback(key)
            if (officialId == null && fallback == null) continue
            if (match.range.first > last) append(text.substring(last, match.range.first))
            if (officialId != null) {
                val id = "hg_emoji_${emojiIndex++}"
                inlineContent[id] = InlineTextContent(
                    Placeholder(
                        width = emojiSize,
                        height = emojiSize,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center
                    )
                ) {
                    SubcomposeAsyncImage(
                        model = "${COMMENT_OFFICIAL_EMOJI_BASE}${officialId}.png",
                        contentDescription = key,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (painter.state is AsyncImagePainter.State.Error) {
                            Text(fallback ?: "[$key]", color = color, fontSize = fontSize)
                        } else {
                            SubcomposeAsyncImageContent()
                        }
                    }
                }
                appendInlineContent(id, fallback ?: "[$key]")
            } else if (fallback != null) {
                withStyle(SpanStyle(fontSize = (fontSize.value * 1.16f).sp)) { append(fallback) }
            }
            last = match.range.last + 1
        }
        if (last < text.length) append(text.substring(last))
    }
    Text(
        text = annotated,
        inlineContent = inlineContent,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        modifier = modifier
    )
}

private fun formatCommentDate(ms: Long): String {
    if (ms <= 0L) return ""
    val diff = (System.currentTimeMillis() - ms).coerceAtLeast(0L)
    when {
        diff < 60_000L -> return "刚刚"
        diff < 3_600_000L -> return "${diff / 60_000L}分钟前"
        diff < 86_400_000L -> return "${diff / 3_600_000L}小时前"
        diff < 172_800_000L -> return "一天前"
        diff < 259_200_000L -> return "两天前"
    }
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))
    }.getOrDefault("")
}

private fun parseDanmakuColor(value: String): Color {
    val text = value.trim()
    if (!text.startsWith("#")) return Color.White
    return runCatching {
        when (text.length) {
            7 -> Color(android.graphics.Color.parseColor(text))
            9 -> {
                val a = text.substring(1, 3).toInt(16)
                val r = text.substring(3, 5).toInt(16)
                val g = text.substring(5, 7).toInt(16)
                val b = text.substring(7, 9).toInt(16)
                Color(r, g, b, a)
            }
            else -> Color.White
        }
    }.getOrDefault(Color.White)
}

private fun estimateDanmakuWidthDp(text: String): Float {
    var width = 12f
    for (ch in text) {
        width += if (ch.code > 255) 18f else 9f
    }
    return width
}

@Composable
fun PlayerScreen(
    detail: SeriesDetail,
    initialEpisodeIndex: Int,
    exoPlayer: ExoPlayer,
    resumeExisting: Boolean = false,
    signedIn: Boolean = false,
    bandwidthMeter: BandwidthMeter? = null,
    onBack: (SeriesDetail, Int, Long, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun episodeResumeMs(seriesId: String, index: Int): Long {
        val sec = TvLocalStore.episodeProgressSec(seriesId, index)
        return if (sec > 0.0) (sec * 1000.0).toLong() else -1L
    }

    var currentDetail by remember { mutableStateOf(detail) }
    var currentEpisodeIndex by remember { mutableIntStateOf(initialEpisodeIndex) }
    // 真实已看集合（1 基集数）；来自 NAS 当前账号集合，打开/切换到某集即加入
    val watchedIndexesState = remember(currentDetail.seriesId) {
        mutableStateOf(currentDetail.savedWatchedIndexes + currentEpisodeIndex)
    }
    val episode = currentDetail.episodes.firstOrNull { it.index == currentEpisodeIndex }
        ?: currentDetail.episodes.firstOrNull()
    LaunchedEffect(currentDetail.seriesId, currentEpisodeIndex) {
        val ep = currentDetail.episodes.firstOrNull { it.index == currentEpisodeIndex } ?: return@LaunchedEffect
        val nextWatched = watchedIndexesState.value + currentEpisodeIndex
        watchedIndexesState.value = nextWatched
        val lastEpisodeIndex = currentDetail.episodes.maxOfOrNull { it.index } ?: 0
        val epProgressSec = TvLocalStore.episodeProgressSec(currentDetail.seriesId, ep.index)
        val savedPos = if (epProgressSec > 0.0) {
            epProgressSec
        } else if (ep.index == lastEpisodeIndex) {
            // 最后一集已播完：按集进度已清除，从 0 重播最后一集
            0.0
        } else if (currentDetail.savedEpisodeIndex == ep.index) {
            currentDetail.savedPositionSec
        } else {
            0.0
        }
        // 进入播放页/切换剧集：立即记录并上报一次历史（与手机端 recordOpenedHistory 一致）
        runCatching {
            ApiClient.recordOpenedHistory(
                seriesId = currentDetail.seriesId,
                seriesTitle = currentDetail.title,
                cover = currentDetail.cover,
                episodeIndex = ep.index,
                vid = ep.vid,
                positionSec = savedPos,
                episodeCount = currentDetail.total,
                watchedIndexes = nextWatched,
            )
        }
    }

    var favoriteIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var favoriteBusy by remember { mutableStateOf(false) }
    var favoriteTouched by remember { mutableStateOf(false) }
    var likedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var likeBusy by remember { mutableStateOf(false) }
    var likeTouched by remember { mutableStateOf(false) }
    var likeCount by remember { mutableStateOf(0L) }
    var favoriteCount by remember { mutableStateOf(0L) }
    LaunchedEffect(currentDetail.seriesId, currentDetail.likeCount) { likeCount = currentDetail.likeCount }
    LaunchedEffect(currentDetail.seriesId, currentDetail.favoriteCount) { favoriteCount = currentDetail.favoriteCount }

    var controlsVisible by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var rootFocused by remember { mutableStateOf(false) }

    var isPlaying by remember { mutableStateOf(exoPlayer.isPlaying) }
    var isBuffering by remember { mutableStateOf(exoPlayer.playbackState == Player.STATE_BUFFERING) }
    var endedTick by remember { mutableIntStateOf(0) }
    var currentPositionMs by remember { mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember { mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L)) }
    var bufferedPositionMs by remember { mutableLongStateOf(exoPlayer.bufferedPosition.coerceAtLeast(0L)) }
    var videoWidth by remember { mutableIntStateOf(exoPlayer.videoSize.width) }
    var videoHeight by remember { mutableIntStateOf(exoPlayer.videoSize.height) }

    val playbackRateLabel = PlaybackSettings.playbackRateLabel
    var videoQuality by remember { mutableStateOf("auto") }
    var pendingSeekMs by remember {
        mutableLongStateOf(
            if (resumeExisting) {
                -1L
            } else {
                val episodeMs = episodeResumeMs(detail.seriesId, initialEpisodeIndex)
                val lastIndex = detail.episodes.maxOfOrNull { it.index } ?: 0
                if (episodeMs > 0L) {
                    episodeMs
                } else if (initialEpisodeIndex == lastIndex) {
                    // 已看完的最后一集：从 0 重播最后一集，避免刚进入就触发下一部
                    -1L
                } else if (detail.savedEpisodeIndex == initialEpisodeIndex && detail.savedPositionSec > 0.0) {
                    (detail.savedPositionSec * 1000.0).toLong()
                } else {
                    -1L
                }
            }
        )
    }

    var speedMenuOpen by remember { mutableStateOf(false) }
    var qualityMenuOpen by remember { mutableStateOf(false) }
    var danmakuPanelOpen by remember { mutableStateOf(false) }
    var settingsPanelOpen by remember { mutableStateOf(false) }
    var sidebarMode by remember { mutableStateOf(PlayerSidebar.NONE) }
    var sidebarRefocusTick by remember { mutableIntStateOf(0) }
    var sidebarHasFocus by remember { mutableStateOf(false) }

    val danmakuEnabled = DanmakuSettings.enabled
    val danmakuRows = DanmakuSettings.rows
    val danmakuScrollSeconds = DanmakuSettings.scrollSeconds
    val danmakuOpacity = DanmakuSettings.opacity
    val danmakuFontSize = DanmakuSettings.fontSize
    val showClock = DisplaySettings.showClock
    val showNetSpeed = DisplaySettings.showNetSpeed
    var danmakuItems by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var hotComments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
    var danmakuNotice by remember { mutableStateOf("") }
    var danmakuLoadedKey by remember { mutableStateOf("") }

    var comments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
    var commentsTotal by remember { mutableIntStateOf(0) }
    var commentCursor by remember { mutableStateOf("") }
    var commentHasMore by remember { mutableStateOf(false) }
    var commentsLoading by remember { mutableStateOf(false) }
    var commentError by remember { mutableStateOf<String?>(null) }
    val replyStates = remember { mutableStateMapOf<String, ReplyState>() }
    var commentsReplyFocused by remember { mutableStateOf(false) }
    var commentsReplyBackTick by remember { mutableIntStateOf(0) }

    var relatedItems by remember { mutableStateOf<List<RelatedSeason>>(emptyList()) }
    var relatedLoading by remember { mutableStateOf(false) }
    var relatedError by remember { mutableStateOf<String?>(null) }
    var reservedSeriesIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reservationBusyId by remember { mutableStateOf("") }
    var upcomingNextSeason by remember { mutableStateOf<UpcomingNextSeasonCard?>(null) }
    var upcomingCardBusy by remember { mutableStateOf(false) }
    var upcomingCardError by remember { mutableStateOf<String?>(null) }
    var upcomingCardFromEnded by remember { mutableStateOf(true) }
    var upcomingCardWasPlaying by remember { mutableStateOf(false) }
    val upcomingCardFocus = remember { FocusRequester() }
    val pendingUpcomingStart = remember { TvPendingUpcoming.take(detail.seriesId) }
    var suppressInitialPlay by remember { mutableStateOf(pendingUpcomingStart != null) }

    var clockText by remember { mutableStateOf("") }
    var netSpeedMb by remember { mutableStateOf(0.0) }

    var osdText by remember { mutableStateOf("") }
    var episodeSwitchHint by remember { mutableStateOf("") }
    var relatedSwitchHint by remember { mutableStateOf("") }
    var relatedSwitchHintKey by remember { mutableIntStateOf(0) }
    var autoNextEpisodeHint by remember { mutableStateOf("") }
    var autoNextEpisodeHintKey by remember { mutableIntStateOf(0) }
    var fastHoldHint by remember { mutableStateOf("") }
    var arrowHoldDirection by remember { mutableIntStateOf(0) }
    var arrowHoldFast by remember { mutableStateOf(false) }
    var arrowHoldJob by remember { mutableStateOf<Job?>(null) }
    var arrowHoldWasPlaying by remember { mutableStateOf(true) }

    val rootFocus = remember { FocusRequester() }
    val progressFocus = remember { FocusRequester() }
    val prevFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    val favoriteFocus = remember { FocusRequester() }
    val likeFocus = remember { FocusRequester() }
    val episodeFocus = remember { FocusRequester() }
    val speedFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }
    val danmakuFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val commentsFocus = remember { FocusRequester() }
    val relatedFocus = remember { FocusRequester() }
    var focusedControlIndex by remember { mutableIntStateOf(0) }
    val controlFocusLoop = listOf(
        playPauseFocus, prevFocus, nextFocus, favoriteFocus, likeFocus, settingsFocus,
        episodeFocus, speedFocus, qualityFocus, danmakuFocus, commentsFocus, relatedFocus
    )
    val episodeSlotFocus = remember { List(200) { FocusRequester() } }
    var episodeWindowStart by remember { mutableIntStateOf(0) }
    var episodeVisibleRows by remember { mutableIntStateOf(6) }
    var focusedEpisodeSlot by remember { mutableIntStateOf(-1) }
    val speedOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val qualityOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val danmakuOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    var focusedDanmakuKey by remember { mutableStateOf("toggle") }
    val danmakuPanelRows = listOf(
        listOf("toggle"),
        listOf("rowsLess", "rowsMore"),
        listOf("fontSmall", "fontBig"),
        listOf("speedSlow", "speedFast"),
        listOf("opacityDown", "opacityUp")
    )
    fun moveDanmakuFocus(key: Key) {
        var rowIndex = 0
        var colIndex = 0
        danmakuPanelRows.forEachIndexed { r, row ->
            val c = row.indexOf(focusedDanmakuKey)
            if (c >= 0) {
                rowIndex = r
                colIndex = c
            }
        }
        var targetRow = rowIndex
        var targetCol = colIndex
        when (key) {
            Key.DirectionUp -> {
                if (rowIndex <= 0) return
                targetRow = rowIndex - 1
                val targetRowSize = danmakuPanelRows[targetRow].size
                targetCol = if (targetRowSize == 1) 0 else colIndex.coerceIn(0, targetRowSize - 1)
            }
            Key.DirectionDown -> {
                if (rowIndex >= danmakuPanelRows.lastIndex) return
                targetRow = rowIndex + 1
                val targetRowSize = danmakuPanelRows[targetRow].size
                targetCol = if (targetRowSize == 1) 0 else colIndex.coerceIn(0, targetRowSize - 1)
            }
            Key.DirectionLeft -> {
                if (colIndex <= 0) return
                targetCol = colIndex - 1
            }
            Key.DirectionRight -> {
                if (colIndex >= danmakuPanelRows[rowIndex].lastIndex) return
                targetCol = colIndex + 1
            }
            else -> return
        }
        val targetKey = danmakuPanelRows[targetRow][targetCol]
        focusedDanmakuKey = targetKey
        val requester = danmakuOptionFocus.getOrPut(targetKey) { FocusRequester() }
        if (runCatching { requester.requestFocus() }.isFailure) {
            scope.launch {
                delay(30)
                runCatching { requester.requestFocus() }
            }
        }
    }
    val settingsOptionFocus = remember { mutableMapOf<String, FocusRequester>() }
    val commentItemFocus = remember { mutableMapOf<String, FocusRequester>() }
    val relatedItemFocus = remember { mutableMapOf<String, FocusRequester>() }
    var settingsAnchorX by remember { mutableIntStateOf(0) }
    var speedAnchorX by remember { mutableIntStateOf(0) }
    var qualityAnchorX by remember { mutableIntStateOf(0) }
    var danmakuAnchorX by remember { mutableIntStateOf(0) }

    fun focusAfter(requester: FocusRequester, delayMs: Long = 100) {
        scope.launch {
            delay(delayMs)
            repeat(12) {
                val ok = runCatching { requester.requestFocus() }.getOrDefault(false)
                if (ok) return@launch
                delay(70)
            }
        }
    }

    fun focusEpisodeAt(targetPos: Int) {
        val episodes = currentDetail.episodes
        if (episodes.isEmpty()) return
        val cols = 5
        val visibleRows = episodeVisibleRows.coerceAtLeast(1)
        val pos = targetPos.coerceIn(0, episodes.lastIndex)
        val targetRow = pos / cols
        val totalRows = (episodes.size + cols - 1) / cols
        val currentFirstRow = episodeWindowStart / cols
        var firstRow = currentFirstRow
        val relativeRow = targetRow - currentFirstRow
        if (relativeRow < 0) {
            firstRow = targetRow
        } else if (relativeRow >= visibleRows) {
            firstRow = targetRow - (visibleRows - 1)
        }
        firstRow = firstRow.coerceIn(0, (totalRows - visibleRows).coerceAtLeast(0))
        val slotRow = (targetRow - firstRow).coerceIn(0, visibleRows - 1)
        val slot = slotRow * cols + (pos % cols)
        val newStart = firstRow * cols
        if (newStart != episodeWindowStart) {
            // 固定格子位置，直接替换窗口里的集数内容，不滑动
            episodeWindowStart = newStart
        }
        val requester = episodeSlotFocus[slot]
        if (runCatching { requester.requestFocus() }.isSuccess) return
        scope.launch {
            delay(40)
            repeat(16) {
                if (runCatching { requester.requestFocus() }.isSuccess) return@launch
                delay(40)
            }
        }
    }

    fun togglePlay() {
        interactionTick++
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun cancelArrowHold(restore: Boolean = true) {
        arrowHoldJob?.cancel()
        arrowHoldJob = null
        if (restore && arrowHoldFast) {
            if (arrowHoldDirection > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(PlaybackSettings.rateFloat()) }
            } else if (arrowHoldDirection < 0 && arrowHoldWasPlaying) {
                runCatching { exoPlayer.play() }
            }
        }
        arrowHoldDirection = 0
        arrowHoldFast = false
        fastHoldHint = ""
    }

    fun releaseArrow(dir: Int) {
        if (arrowHoldDirection != dir) return
        val wasFast = arrowHoldFast
        arrowHoldJob?.cancel()
        arrowHoldJob = null
        if (wasFast) {
            if (dir > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(PlaybackSettings.rateFloat()) }
            } else if (arrowHoldWasPlaying) {
                runCatching { exoPlayer.play() }
            }
        } else {
            if (dir > 0) {
                runCatching { exoPlayer.seekTo(exoPlayer.currentPosition + 10_000L) }
                episodeSwitchHint = ""
                osdText = "快进 10 秒"
            } else {
                runCatching { exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)) }
                episodeSwitchHint = ""
                osdText = "快退 10 秒"
            }
        }
        arrowHoldDirection = 0
        arrowHoldFast = false
        fastHoldHint = ""
    }

    fun startArrowHold(dir: Int) {
        if (arrowHoldDirection == dir) return
        if (arrowHoldDirection != 0) releaseArrow(arrowHoldDirection)
        arrowHoldDirection = dir
        arrowHoldFast = false
        arrowHoldJob = scope.launch {
            delay(300)
            if (arrowHoldDirection != dir) return@launch
            arrowHoldFast = true
            if (dir > 0) {
                runCatching { exoPlayer.setPlaybackSpeed(3f) }
                if (!exoPlayer.isPlaying) runCatching { exoPlayer.play() }
                episodeSwitchHint = ""
                fastHoldHint = "3 倍速快放 · 松开恢复"
            } else {
                arrowHoldWasPlaying = exoPlayer.isPlaying
                if (exoPlayer.isPlaying) runCatching { exoPlayer.pause() }
                episodeSwitchHint = ""
                fastHoldHint = "3 倍速快退 · 松开恢复"
                while (isActive && arrowHoldDirection == -1) {
                    val next = (exoPlayer.currentPosition - 300L).coerceAtLeast(0L)
                    runCatching { exoPlayer.seekTo(next) }
                    if (next <= 0L) break
                    delay(100)
                }
            }
        }
    }

    fun showControls(focusDefault: Boolean = true) {
        if (arrowHoldDirection != 0) cancelArrowHold(true)
        controlsVisible = true
        interactionTick++
        if (focusDefault) focusAfter(playPauseFocus, 120)
    }

    fun closePlayer() {
        onBack(
            currentDetail,
            currentEpisodeIndex,
            exoPlayer.currentPosition.coerceAtLeast(0L),
            exoPlayer.playWhenReady
        )
    }

    fun handleBack() {
        if (arrowHoldDirection != 0) cancelArrowHold(true)
        when {
            danmakuPanelOpen -> {
                danmakuPanelOpen = false
                focusAfter(danmakuFocus)
            }
            settingsPanelOpen -> {
                settingsPanelOpen = false
                focusAfter(settingsFocus)
            }
            qualityMenuOpen -> {
                qualityMenuOpen = false
                focusAfter(qualityFocus)
            }
            speedMenuOpen -> {
                speedMenuOpen = false
                focusAfter(speedFocus)
            }
            sidebarMode != PlayerSidebar.NONE -> {
                val target = when (sidebarMode) {
                    PlayerSidebar.COMMENTS -> commentsFocus
                    PlayerSidebar.RELATED -> relatedFocus
                    PlayerSidebar.EPISODES -> episodeFocus
                    PlayerSidebar.NONE -> rootFocus
                }
                sidebarMode = PlayerSidebar.NONE
                sidebarHasFocus = false
                commentsReplyFocused = false
                // 关闭评论/相关剧集侧边栏后返回到进度条控制栏
                controlsVisible = true
                interactionTick++
                focusAfter(target)
            }
            !controlsVisible -> showControls()
            else -> closePlayer()
        }
    }

    fun showEpisodeSwitchHint(detail: SeriesDetail, index: Int) {
        val total = detail.total.takeIf { it > 0 } ?: detail.episodes.size
        episodeSwitchHint = "${index}集/${total}集"
        osdText = ""
    }

    fun showAutoNextEpisodeHint(detail: SeriesDetail, index: Int) {
        val total = detail.total.takeIf { it > 0 } ?: detail.episodes.size
        episodeSwitchHint = ""
        relatedSwitchHint = ""
        osdText = ""
        autoNextEpisodeHint = "第 $index 集 / 共 $total 集"
        autoNextEpisodeHintKey++
    }

    fun recordPlayedSeriesHistory() {
        val d = currentDetail
        if (d.seriesId.isBlank()) return
        PlayerPlayQueue.recordHistory(
            Drama(
                seriesId = d.seriesId,
                title = d.title,
                cover = d.cover,
                episodeCount = d.total,
                description = d.intro,
                tags = d.tags,
                badge = d.badge,
                badgeColor = d.badgeColor,
            )
        )
    }

    suspend fun showUpcomingNextCard(
        detailNow: SeriesDetail,
        related: RelatedSeasonResult,
        fromEnded: Boolean,
    ): Boolean {
        val upcomingSeason = findUpcomingNextSeason(related, detailNow.seriesId) ?: return false
        if (!signedIn) return false
        val playingNow = !fromEnded && (exoPlayer.isPlaying || exoPlayer.playWhenReady)
        upcomingCardWasPlaying = playingNow
        // 弹窗出现时始终暂停视频（手动切到最后一集触发时关闭弹窗再按原状态恢复）
        runCatching { exoPlayer.pause() }
        exoPlayer.playWhenReady = false
        upcomingCardFromEnded = fromEnded
        val publishAt = runCatching { ApiClient.getUpcomingPublishAt(upcomingSeason.seriesId) }.getOrDefault(0L)
        upcomingCardError = null
        upcomingCardBusy = false
        upcomingNextSeason = UpcomingNextSeasonCard(
            seriesId = upcomingSeason.seriesId,
            title = upcomingSeason.title,
            cover = upcomingSeason.cover,
            seasonLabel = upcomingSeason.seasonLabel.ifBlank {
                if (upcomingSeason.seasonIndex > 0) "第${upcomingSeason.seasonIndex}季" else ""
            },
            publishAt = publishAt,
            reservedCountText = upcomingSeason.reservedCountText
        )
        scope.launch {
            val list = runCatching { ApiClient.getReservations(false) }.getOrNull()
            if (list != null && upcomingNextSeason?.seriesId == upcomingSeason.seriesId) {
                reservedSeriesIds = reservedSeriesIds + list.map { it.seriesId }
            }
        }
        return true
    }

    suspend fun nextSeriesFromPlayQueue(currentId: String): Pair<SeriesDetail, Episode>? {
        val nextDrama = PlayerPlayQueue.nextSuspend(currentId) ?: return null
        val detail = runCatching { ApiClient.getSeriesDetail(nextDrama.seriesId, nextDrama) }.getOrNull()
            ?: return null
        val first = detail.episodes.firstOrNull() ?: return null
        if (currentDetail.seriesId != nextDrama.seriesId) recordPlayedSeriesHistory()
        PlayerPlayQueue.advanceTo(nextDrama.seriesId)
        return detail to first
    }

    fun playPreviousEpisode() {
        val prev = currentDetail.episodes.lastOrNull { it.index < currentEpisodeIndex }
        if (prev != null) {
            pendingSeekMs = episodeResumeMs(currentDetail.seriesId, prev.index)
            currentEpisodeIndex = prev.index
            showEpisodeSwitchHint(currentDetail, prev.index)
            return
        }
        // 第一集继续向前：按当前播放历史返回上一部最后一集
        val currentId = currentDetail.seriesId
        scope.launch {
            val target = PlayerPlayQueue.previousHistory(currentId) ?: return@launch
            val newDetail = runCatching { ApiClient.getSeriesDetail(target.seriesId, target) }.getOrNull()
                ?: return@launch
            val last = newDetail.episodes.lastOrNull() ?: return@launch
            if (currentDetail.seriesId != currentId) return@launch
            pendingSeekMs = episodeResumeMs(newDetail.seriesId, last.index)
            currentDetail = newDetail
            currentEpisodeIndex = last.index
            showEpisodeSwitchHint(newDetail, last.index)
        }
    }

    fun playNextEpisode() {
        val next = currentDetail.episodes.firstOrNull { it.index > currentEpisodeIndex }
        if (next != null) {
            pendingSeekMs = episodeResumeMs(currentDetail.seriesId, next.index)
            currentEpisodeIndex = next.index
            showEpisodeSwitchHint(currentDetail, next.index)
            return
        }
        scope.launch {
            val detailNow = currentDetail
            val related = runCatching { ApiClient.getRelatedSeasons(detailNow.seriesId) }.getOrNull() ?: RelatedSeasonResult()
            val nextSeasonItem = findNextSeason(related, detailNow.seriesId)
            if (nextSeasonItem != null) {
                val nextSeason = runCatching { ApiClient.getSeriesDetail(nextSeasonItem.seriesId) }.getOrNull()
                val first = nextSeason?.episodes?.firstOrNull()
                if (nextSeason != null && first != null) {
                    if (currentDetail.seriesId != nextSeason.seriesId) recordPlayedSeriesHistory()
                    pendingSeekMs = episodeResumeMs(nextSeason.seriesId, first.index)
                    currentDetail = nextSeason
                    currentEpisodeIndex = first.index
                    showEpisodeSwitchHint(nextSeason, first.index)
                    return@launch
                }
            }
            if (showUpcomingNextCard(detailNow, related, fromEnded = false)) return@launch
            val nextItem = nextSeriesFromPlayQueue(detailNow.seriesId) ?: return@launch
            pendingSeekMs = episodeResumeMs(nextItem.first.seriesId, nextItem.second.index)
            currentDetail = nextItem.first
            currentEpisodeIndex = nextItem.second.index
            showEpisodeSwitchHint(nextItem.first, nextItem.second.index)
        }
    }

    fun toggleFavoriteCurrent() {
        if (favoriteBusy) return
        val seriesId = currentDetail.seriesId
        if (seriesId.isBlank()) return
        if (!signedIn) {
            episodeSwitchHint = ""
            osdText = "请先登录红果账号"
            return
        }
        favoriteTouched = true
        val target = seriesId !in favoriteIds
        val beforeCount = favoriteCount
        // 先立即更新界面，再后台提交服务端；失败则回滚
        favoriteIds = if (target) favoriteIds + seriesId else favoriteIds - seriesId
        favoriteCount = (favoriteCount + if (target) 1L else -1L).coerceAtLeast(0L)
        episodeSwitchHint = ""
        osdText = if (target) "已收藏" else "已取消收藏"
        favoriteBusy = true
        scope.launch {
            val result = runCatching { ApiClient.toggleAccountFavorite(seriesId, target) }
            favoriteBusy = false
            result.onSuccess { actual ->
                if (actual != target) {
                    favoriteIds = if (actual) favoriteIds + seriesId else favoriteIds - seriesId
                    favoriteCount = (beforeCount + if (actual) 1L else -1L).coerceAtLeast(0L)
                }
            }.onFailure { err ->
                favoriteIds = if (target) favoriteIds - seriesId else favoriteIds + seriesId
                favoriteCount = beforeCount
                episodeSwitchHint = ""
                osdText = err.message ?: "收藏保存失败"
            }
        }
    }

    fun toggleLikeCurrent() {
        if (likeBusy) return
        val seriesId = currentDetail.seriesId
        if (seriesId.isBlank()) return
        if (!signedIn) {
            episodeSwitchHint = ""
            osdText = "请先登录红果账号"
            return
        }
        likeTouched = true
        val target = seriesId !in likedIds
        val beforeCount = likeCount
        likedIds = if (target) likedIds + seriesId else likedIds - seriesId
        likeCount = (likeCount + if (target) 1L else -1L).coerceAtLeast(0L)
        episodeSwitchHint = ""
        osdText = if (target) "已点赞" else "已取消点赞"
        likeBusy = true
        scope.launch {
            val result = runCatching { ApiClient.toggleAccountLike(seriesId, target) }
            likeBusy = false
            result.onSuccess { actual ->
                if (actual != target) {
                    likedIds = if (actual) likedIds + seriesId else likedIds - seriesId
                    likeCount = (beforeCount + if (actual) 1L else -1L).coerceAtLeast(0L)
                }
            }.onFailure { err ->
                likedIds = if (target) likedIds - seriesId else likedIds + seriesId
                likeCount = beforeCount
                episodeSwitchHint = ""
                osdText = err.message ?: "点赞保存失败"
            }
        }
    }

    fun selectQuality(quality: String) {
        qualityMenuOpen = false
        if (quality != videoQuality) {
            pendingSeekMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            videoQuality = quality
        }
        focusAfter(qualityFocus)
    }

    fun selectSpeed(rate: String) {
        speedMenuOpen = false
        PlaybackSettings.setRate(rate)
        focusAfter(speedFocus)
    }

    fun loadMoreComments() {
        if (commentsLoading || !commentHasMore) return
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        val cursor = commentCursor
        if (seriesId.isBlank() || vid.isBlank()) return
        scope.launch {
            commentsLoading = true
            runCatching { ApiClient.getComments(seriesId, vid, cursor, 30) }
                .onSuccess { page ->
                    comments = (comments + page.items).distinctBy { it.commentId }
                    commentCursor = page.nextCursor
                    commentHasMore = page.hasMore && page.nextCursor.isNotBlank()
                }
                .onFailure { commentError = it.message ?: "加载更多失败" }
            commentsLoading = false
        }
    }

    fun mergeAndSortReplies(comment: CommentItem, extra: List<CommentItem>): List<CommentItem> {
        val merged = mutableListOf<CommentItem>()
        val seen = mutableSetOf<String>()
        for (item in comment.previewReplies + extra) {
            val key = item.commentId.ifBlank { "${item.author}|${item.createdAt}|${item.content}" }
            if (seen.add(key)) merged.add(item)
        }
        return merged.sortedBy { it.createdAt }
    }

    fun toggleReplies(comment: CommentItem) {
        val id = comment.commentId
        if (id.isBlank()) return
        val existing = replyStates[id]
        if (existing?.open == true) {
            replyStates[id] = existing.copy(open = false)
            return
        }
        if (existing != null && existing.items.isNotEmpty()) {
            replyStates[id] = existing.copy(open = true)
            return
        }
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        val previews = comment.previewReplies.sortedBy { it.createdAt }
        replyStates[id] = ReplyState(open = true, loading = true, items = previews)
        scope.launch {
            val page = runCatching { ApiClient.getCommentReplies(seriesId, vid, id, "", 20) }.getOrNull()
            val current = replyStates[id] ?: ReplyState(open = true)
            replyStates[id] = if (page != null) {
                ReplyState(
                    open = true,
                    loading = false,
                    items = mergeAndSortReplies(comment, page.items),
                    nextCursor = page.nextCursor,
                    hasMore = page.hasMore && page.nextCursor.isNotBlank()
                )
            } else {
                current.copy(loading = false)
            }
        }
    }

    fun loadMoreReplies(comment: CommentItem) {
        val id = comment.commentId
        val existing = replyStates[id] ?: return
        if (existing.loading || !existing.hasMore) return
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        replyStates[id] = existing.copy(loading = true)
        scope.launch {
            val page = runCatching {
                ApiClient.getCommentReplies(seriesId, vid, id, existing.nextCursor, 20)
            }.getOrNull()
            val current = replyStates[id] ?: existing
            replyStates[id] = if (page != null) {
                current.copy(
                    loading = false,
                    items = mergeAndSortReplies(comment, current.items + page.items),
                    nextCursor = page.nextCursor,
                    hasMore = page.hasMore && page.nextCursor.isNotBlank()
                )
            } else {
                current.copy(loading = false)
            }
        }
    }

    fun toggleRelatedReservation(item: RelatedSeason) {
        val id = item.seriesId.trim()
        if (id.isBlank() || reservationBusyId.isNotBlank()) return
        if (!signedIn) {
            episodeSwitchHint = ""
            osdText = "请先登录红果账号"
            return
        }
        reservationBusyId = id
        val target = id !in reservedSeriesIds
        // 立即更新卡片预约状态，后台提交，失败回滚
        reservedSeriesIds = if (target) reservedSeriesIds + id else reservedSeriesIds - id
        episodeSwitchHint = ""
        osdText = if (target) "预约成功" else "已取消预约"
        scope.launch {
            val result = runCatching { ApiClient.toggleReservation(id, target) }
            reservationBusyId = ""
            result.onSuccess { actual ->
                reservedSeriesIds = if (actual) reservedSeriesIds + id else reservedSeriesIds - id
            }.onFailure { err ->
                reservedSeriesIds = if (target) reservedSeriesIds - id else reservedSeriesIds + id
                episodeSwitchHint = ""
                osdText = err.message ?: "预约操作失败"
            }
        }
    }

    fun toggleUpcomingCardReservation() {
        val card = upcomingNextSeason ?: return
        if (upcomingCardBusy) return
        if (!signedIn) {
            upcomingCardError = "请先登录红果账号"
            return
        }
        val id = card.seriesId.trim()
        if (id.isBlank()) return
        upcomingCardBusy = true
        upcomingCardError = null
        val target = id !in reservedSeriesIds
        scope.launch {
            val result = runCatching { ApiClient.toggleReservation(id, target) }
            upcomingCardBusy = false
            result.onSuccess {
                reservedSeriesIds = if (target) reservedSeriesIds + id else reservedSeriesIds - id
                TvHomeCache.mineReservationsOffline = null
            }.onFailure { err ->
                upcomingCardError = err.message ?: "预约操作失败，请稍后重试"
            }
        }
    }

    // 弹窗中间层：上键返回当前部最后一集（不自动跳下一部）
    fun returnToCurrentLastEpisodeFromUpcoming() {
        if (upcomingCardBusy || upcomingNextSeason == null) return
        val wasPlaying = upcomingCardWasPlaying
        upcomingNextSeason = null
        upcomingCardError = null
        upcomingCardFromEnded = true
        upcomingCardWasPlaying = false
        runCatching { rootFocus.requestFocus() }
        if (wasPlaying) {
            runCatching {
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            }
        }
    }

    // 弹窗中间层：下键越过弹窗进入下一部第一集
    suspend fun advancePastUpcomingCardToNextSeries() {
        if (upcomingCardBusy || upcomingNextSeason == null) return
        val detailNow = currentDetail
        val wasPlaying = upcomingCardWasPlaying
        upcomingNextSeason = null
        upcomingCardError = null
        upcomingCardFromEnded = true
        upcomingCardWasPlaying = false
        runCatching { rootFocus.requestFocus() }
        if (detailNow.episodes.any { it.index > currentEpisodeIndex }) return
        val nextItem = nextSeriesFromPlayQueue(detailNow.seriesId)
        if (nextItem != null) {
            if (currentDetail.seriesId == detailNow.seriesId) {
                pendingSeekMs = episodeResumeMs(nextItem.first.seriesId, nextItem.second.index)
                currentDetail = nextItem.first
                currentEpisodeIndex = nextItem.second.index
                showAutoNextEpisodeHint(nextItem.first, nextItem.second.index)
            }
            return
        }
        if (wasPlaying) {
            runCatching {
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            }
        }
        osdText = "当前已是最后一部"
    }

    // 关闭下一季预约弹窗（返回键/点击弹窗外/10 秒自动关闭）
    fun closeUpcomingNextCard() {
        if (upcomingCardBusy) return
        val hadCard = upcomingNextSeason != null
        val fromEnded = upcomingCardFromEnded
        val wasPlaying = upcomingCardWasPlaying
        upcomingNextSeason = null
        upcomingCardError = null
        upcomingCardFromEnded = true
        upcomingCardWasPlaying = false
        runCatching { rootFocus.requestFocus() }
        if (!hadCard) return
        if (!fromEnded) {
            // 手动切到最后一集再触发弹窗：关闭后恢复当前集播放；之前是暂停则保持暂停
            if (wasPlaying) {
                runCatching {
                    exoPlayer.playWhenReady = true
                    exoPlayer.play()
                }
            }
            return
        }
        val detailNow = currentDetail
        if (detailNow.episodes.any { it.index > currentEpisodeIndex }) return
        scope.launch {
            if (currentDetail.seriesId != detailNow.seriesId) return@launch
            val nextItem = nextSeriesFromPlayQueue(detailNow.seriesId) ?: return@launch
            if (currentDetail.seriesId == detailNow.seriesId) {
                pendingSeekMs = episodeResumeMs(nextItem.first.seriesId, nextItem.second.index)
                currentDetail = nextItem.first
                currentEpisodeIndex = nextItem.second.index
                showAutoNextEpisodeHint(nextItem.first, nextItem.second.index)
            }
        }
    }

    fun openRelated(item: RelatedSeason) {
        val id = item.seriesId.trim()
        if (id.isBlank() || id == currentDetail.seriesId) return
        if (item.upcoming) {
            toggleRelatedReservation(item)
            return
        }
        scope.launch {
            val newDetail = runCatching { ApiClient.getSeriesDetail(id) }.getOrNull() ?: return@launch
            val savedIndex = newDetail.savedEpisodeIndex
            val target = newDetail.episodes.firstOrNull { it.index == savedIndex }
                ?: newDetail.episodes.firstOrNull()
                ?: return@launch
            val savedPosMs = if (target.index == savedIndex && newDetail.savedPositionSec > 0.0) {
                (newDetail.savedPositionSec * 1000.0).toLong()
            } else {
                -1L
            }
            // 选中相关剧集立即在左侧播放；保留相关剧集侧边栏不关闭，焦点留在原卡片
            pendingSeekMs = if (savedPosMs > 0L) savedPosMs else episodeResumeMs(newDetail.seriesId, target.index)
            PlayerPlayQueue.useRecommend("")
            if (currentDetail.seriesId != newDetail.seriesId) recordPlayedSeriesHistory()
            currentDetail = newDetail
            currentEpisodeIndex = target.index
            val total = newDetail.total.takeIf { it > 0 } ?: newDetail.episodes.size
            episodeSwitchHint = ""
            osdText = ""
            relatedSwitchHint = "第 ${target.index} 集 / 共 $total 集"
            relatedSwitchHintKey++
        }
    }

    fun toggleSidebar(mode: PlayerSidebar, fallbackFocus: FocusRequester) {
        speedMenuOpen = false
        qualityMenuOpen = false
        danmakuPanelOpen = false
        settingsPanelOpen = false
        commentsReplyFocused = false
        if (sidebarMode == mode) {
            sidebarMode = PlayerSidebar.NONE
            sidebarHasFocus = false
            controlsVisible = true
            interactionTick++
            focusAfter(fallbackFocus)
        } else {
            sidebarMode = mode
            sidebarHasFocus = false
            // 打开评论或相关剧集时隐藏进度条/控制层
            controlsVisible = false
        }
        interactionTick++
    }

    LaunchedEffect(currentDetail.seriesId, currentEpisodeIndex, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        val ep = currentDetail.episodes.firstOrNull { it.index == currentEpisodeIndex } ?: return@LaunchedEffect
        runCatching {
            com.hongguotv.core.AppLogReporter.onVideoPlay(
                currentDetail.seriesId, ep.vid, ep.index, "episode",
            )
        }
    }

    BackHandler { handleBack() }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) endedTick++
                isBuffering = playbackState == Player.STATE_BUFFERING
                isPlaying = exoPlayer.isPlaying
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                // 倍速由全局 PlaybackSettings 管理；长按 3 倍速等临时速度不覆盖全局设置
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val width = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                if (width > 0 && videoSize.height > 0) {
                    videoWidth = width
                    videoHeight = videoSize.height
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            arrowHoldJob?.cancel()
            arrowHoldJob = null
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(osdText) {
        if (osdText.isNotBlank()) {
            delay(1600)
            osdText = ""
        }
    }

    LaunchedEffect(episodeSwitchHint) {
        val hint = episodeSwitchHint
        if (hint.isNotBlank()) {
            delay(1800)
            if (episodeSwitchHint == hint) episodeSwitchHint = ""
        }
    }

    LaunchedEffect(relatedSwitchHintKey) {
        if (relatedSwitchHintKey == 0) return@LaunchedEffect
        delay(3000)
        if (relatedSwitchHint.isNotBlank()) relatedSwitchHint = ""
    }

    LaunchedEffect(autoNextEpisodeHintKey) {
        if (autoNextEpisodeHintKey == 0) return@LaunchedEffect
        delay(1500)
        if (autoNextEpisodeHint.isNotBlank()) autoNextEpisodeHint = ""
    }

    LaunchedEffect(signedIn) {
        favoriteTouched = false
        likeTouched = false
        if (!signedIn) {
            favoriteIds = emptySet()
            likedIds = emptySet()
            return@LaunchedEffect
        }
        val list = runCatching { ApiClient.getAccountFavorites() }.getOrNull()
        if (list != null && !favoriteTouched) {
            favoriteIds = list.map { it.seriesId }.toSet()
        }
        val likes = runCatching { ApiClient.getAccountLikes() }.getOrNull()
        if (likes != null && !likeTouched) {
            likedIds = likes
        }
    }

    LaunchedEffect(exoPlayer) {
        while (isActive) {
            currentPositionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            bufferedPositionMs = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            val size = exoPlayer.videoSize
            if (size.width > 0 && size.height > 0) {
                val width = (size.width * size.pixelWidthHeightRatio).toInt()
                if (width > 0) {
                    videoWidth = width
                    videoHeight = size.height
                }
            }
            delay(300)
        }
    }

    LaunchedEffect(Unit) {
        val tracker = bandwidthMeter as? TrackingBandwidthMeter
        val samples = ArrayDeque<Pair<Long, Long>>()
        while (isActive) {
            clockText = runCatching { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()) }.getOrDefault("")
            if (tracker != null) {
                // 用真实收到的字节数按约 3 秒滑动窗口计算速度，避免分片突发导致虚高
                val nowNs = System.nanoTime()
                val bytes = tracker.totalBytesReceived
                samples.addLast(nowNs to bytes)
                while (samples.size > 2 && nowNs - samples.first().first > 3_000_000_000L) {
                    samples.removeFirst()
                }
                if (samples.size >= 2) {
                    val (startNs, startBytes) = samples.first()
                    val elapsedSec = (nowNs - startNs) / 1_000_000_000.0
                    val deltaBytes = (bytes - startBytes).coerceAtLeast(0L)
                    netSpeedMb = if (elapsedSec > 0.5) {
                        deltaBytes / elapsedSec / 1024.0 / 1024.0
                    } else {
                        0.0
                    }
                } else {
                    netSpeedMb = 0.0
                }
            } else {
                val bits = runCatching { bandwidthMeter?.bitrateEstimate ?: 0L }.getOrDefault(0L)
                netSpeedMb = if (bits > 0L) bits / 8.0 / 1024.0 / 1024.0 else 0.0
            }
            delay(500)
        }
    }

    LaunchedEffect(endedTick) {
        if (endedTick == 0) return@LaunchedEffect
        // 评论界面打开时本集循环播放，不自动切换下一集
        if (sidebarMode == PlayerSidebar.COMMENTS) {
            runCatching { exoPlayer.seekTo(0L) }
            runCatching { exoPlayer.play() }
            return@LaunchedEffect
        }
        val detailNow = currentDetail
        TvLocalStore.clearEpisodeProgress(detailNow.seriesId, currentEpisodeIndex)
        val nextEpisode = detailNow.episodes.firstOrNull { it.index > currentEpisodeIndex }
        if (nextEpisode != null) {
            pendingSeekMs = episodeResumeMs(detailNow.seriesId, nextEpisode.index)
            currentEpisodeIndex = nextEpisode.index
            showAutoNextEpisodeHint(detailNow, nextEpisode.index)
            return@LaunchedEffect
        }
        // 当前剧最后一集播完：如果它是已上线预约剧，后台取消预约（失败保留并待重试）。
        scope.launch { runCatching { ReservationCenter.cancelOnline(detailNow.seriesId) } }
        val related = runCatching { ApiClient.getRelatedSeasons(detailNow.seriesId) }.getOrNull() ?: RelatedSeasonResult()
        val nextSeasonItem = findNextSeason(related, detailNow.seriesId)
        if (nextSeasonItem != null) {
            val nextDetail = runCatching { ApiClient.getSeriesDetail(nextSeasonItem.seriesId) }.getOrNull()
            val firstEpisode = nextDetail?.episodes?.firstOrNull()
            if (nextDetail != null && firstEpisode != null) {
                if (currentDetail.seriesId != nextDetail.seriesId) recordPlayedSeriesHistory()
                pendingSeekMs = episodeResumeMs(nextDetail.seriesId, firstEpisode.index)
                currentDetail = nextDetail
                currentEpisodeIndex = firstEpisode.index
                showAutoNextEpisodeHint(nextDetail, firstEpisode.index)
                return@LaunchedEffect
            }
        }
        // 下一季未上线：显示下一季预约卡片（只有已登录才展示）
        if (showUpcomingNextCard(detailNow, related, fromEnded = true)) return@LaunchedEffect
        // 当前季最后一集且没有下一季：自动播放来源列表里的下一部作品
        val nextItem = nextSeriesFromPlayQueue(detailNow.seriesId)
        if (nextItem != null) {
            pendingSeekMs = episodeResumeMs(nextItem.first.seriesId, nextItem.second.index)
            currentDetail = nextItem.first
            currentEpisodeIndex = nextItem.second.index
            showAutoNextEpisodeHint(nextItem.first, nextItem.second.index)
        }
    }

    LaunchedEffect(currentDetail.seriesId, currentEpisodeIndex) {
        upcomingNextSeason = null
        upcomingCardError = null
        upcomingCardBusy = false
    }

    LaunchedEffect(upcomingNextSeason?.seriesId) {
        val card = upcomingNextSeason ?: return@LaunchedEffect
        kotlinx.coroutines.delay(80)
        for (attempt in 0 until 30) {
            if (runCatching { upcomingCardFocus.requestFocus() }.isSuccess) break
            kotlinx.coroutines.delay(50)
        }
        kotlinx.coroutines.delay(9900)
        if (!upcomingCardBusy && upcomingNextSeason?.seriesId == card.seriesId) {
            // 时限内无操作：自动越过弹窗中间层，进入下一部第一集
            advancePastUpcomingCardToNextSeries()
        }
    }

    LaunchedEffect(pendingUpcomingStart) {
        if (pendingUpcomingStart == null) return@LaunchedEffect
        val related = runCatching { ApiClient.getRelatedSeasons(detail.seriesId) }.getOrNull() ?: RelatedSeasonResult()
        if (!showUpcomingNextCard(detail, related, fromEnded = true)) {
            suppressInitialPlay = false
            runCatching {
                exoPlayer.playWhenReady = true
                exoPlayer.play()
            }
        }
    }

    // 进入某部剧即后台预取相关作品（分组接口较慢），切到最后一集时秒开弹窗/下一季判断
    LaunchedEffect(currentDetail.seriesId) {
        runCatching { ApiClient.getRelatedSeasons(currentDetail.seriesId) }
    }

    // 最后一集提前解析下一季/预约/下一部并预加载详情与首集视频流
    LaunchedEffect(currentDetail.seriesId, currentEpisodeIndex, videoQuality, signedIn) {
        val detailNow = currentDetail
        val maxIndex = detailNow.episodes.maxOfOrNull { it.index } ?: return@LaunchedEffect
        if (currentEpisodeIndex < maxIndex) return@LaunchedEffect
        val related = runCatching { ApiClient.getRelatedSeasons(detailNow.seriesId) }.getOrNull() ?: RelatedSeasonResult()
        val nextSeasonItem = findNextSeason(related, detailNow.seriesId)
        if (nextSeasonItem != null) {
            val nextDetail = runCatching { ApiClient.getSeriesDetail(nextSeasonItem.seriesId) }.getOrNull()
            if (nextDetail != null) {
                TvSeriesPrefetchCache.put(nextDetail)
                nextDetail.episodes.firstOrNull()?.vid?.takeIf { it.isNotBlank() }?.let { vid ->
                    runCatching { ApiClient.prefetchMedia(vid, videoQuality) }
                }
            }
            return@LaunchedEffect
        }
        val upcoming = findUpcomingNextSeason(related, detailNow.seriesId)
        if (upcoming != null) {
            runCatching { ApiClient.getUpcomingPublishAt(upcoming.seriesId) }
            if (signedIn) runCatching { ApiClient.getReservations(false) }
        }
        val nextDrama = runCatching { PlayerPlayQueue.nextSuspend(detailNow.seriesId) }.getOrNull() ?: return@LaunchedEffect
        val nextDetail = runCatching { ApiClient.getSeriesDetail(nextDrama.seriesId, nextDrama) }.getOrNull() ?: return@LaunchedEffect
        TvSeriesPrefetchCache.put(nextDetail)
        nextDetail.episodes.firstOrNull()?.vid?.takeIf { it.isNotBlank() }?.let { vid ->
            runCatching { ApiClient.prefetchMedia(vid, videoQuality) }
        }
    }

    LaunchedEffect(episode?.vid, videoQuality) {
        if (episode == null) return@LaunchedEffect
        val detailNow = currentDetail
        val mediaId = "${episode.vid}#${TvPlayback.qualityKey(videoQuality)}"
        val sameMedia = resumeExisting && pendingSeekMs < 0L && exoPlayer.currentMediaItem?.mediaId == mediaId
        if (!sameMedia) {
            val startPositionMs = pendingSeekMs
            pendingSeekMs = -1L
            val opened = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { TvPlayback.open(episode.vid, videoQuality) }.getOrNull()
            }
            if (opened != null) {
                val old = TvPlayback.swapCurrent(opened)
                val source = TvPlayback.mediaSource(opened)
                if (startPositionMs > 0L) {
                    exoPlayer.setMediaSource(source, startPositionMs)
                } else {
                    exoPlayer.setMediaSource(source)
                }
                exoPlayer.prepare()
                PlaybackSettings.apply(exoPlayer)
                val shouldAutoPlay = !suppressInitialPlay
                suppressInitialPlay = false
                exoPlayer.playWhenReady = shouldAutoPlay
                runCatching { old?.close() }
            }
        }
        while (true) {
            val positionSec = exoPlayer.currentPosition.coerceAtLeast(0L).toDouble() / 1000.0
            val durationSec = exoPlayer.duration.takeIf { it > 0L }?.toDouble()?.div(1000.0) ?: 0.0
            val watchedForSave = if (detailNow.seriesId == currentDetail.seriesId) {
                watchedIndexesState.value.toList()
            } else {
                null
            }
            runCatching {
                ApiClient.saveProgress(
                    seriesId = detailNow.seriesId,
                    seriesTitle = detailNow.title,
                    cover = detailNow.cover,
                    episodeIndex = episode.index,
                    vid = episode.vid,
                    positionSec = positionSec,
                    durationSec = durationSec,
                    episodeCount = detailNow.total,
                    watchedIndexes = watchedForSave
                )
            }
            ApiClient.reportPresence(
                seriesId = detailNow.seriesId,
                seriesTitle = detailNow.title,
                episodeIndex = episode.index,
                episodeCount = detailNow.total,
                playing = exoPlayer.isPlaying
            )
            delay(5000)
        }
    }

    PrefetchNextEpisodesEffect(exoPlayer, currentDetail, currentEpisodeIndex, videoQuality)

    LaunchedEffect(danmakuEnabled, currentDetail.seriesId, episode?.vid) {
        val vid = episode?.vid.orEmpty()
        val seriesId = currentDetail.seriesId
        if (!danmakuEnabled || seriesId.isBlank() || vid.isBlank()) return@LaunchedEffect
        val key = "$seriesId:$vid"
        if (danmakuLoadedKey == key) return@LaunchedEffect
        danmakuLoadedKey = key
        danmakuNotice = ""
        danmakuItems = emptyList()
        val result = runCatching { ApiClient.getDanmaku(seriesId, vid, durationMs) }.getOrNull()
        if (currentDetail.seriesId == seriesId && episode?.vid == vid) {
            danmakuItems = result?.items.orEmpty()
            danmakuNotice = result?.notice.orEmpty()
        }
    }

    // 参考网页端：本集热度高的评论也作为弹幕补充到弹幕池（按点赞数与时间排序，均匀铺到整集时长）
    LaunchedEffect(currentDetail.seriesId, episode?.vid) {
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        hotComments = emptyList()
        if (seriesId.isBlank() || vid.isBlank()) return@LaunchedEffect
        val page = runCatching { ApiClient.getComments(seriesId, vid, "", 30) }.getOrNull()
        if (currentDetail.seriesId == seriesId && episode?.vid == vid) {
            hotComments = page?.items.orEmpty()
            commentsTotal = page?.total ?: 0
        }
    }

    val commentDanmakuItems = remember(hotComments, durationMs) {
        buildCommentDanmakuItems(hotComments, durationMs / 1000.0)
    }
    val danmakuPool = remember(danmakuItems, commentDanmakuItems) {
        (danmakuItems + commentDanmakuItems).sortedBy { it.time }
    }

    LaunchedEffect(sidebarMode, currentDetail.seriesId, episode?.vid) {
        if (sidebarMode != PlayerSidebar.COMMENTS) return@LaunchedEffect
        val seriesId = currentDetail.seriesId
        val vid = episode?.vid.orEmpty()
        comments = emptyList()
        commentsTotal = 0
        commentCursor = ""
        commentHasMore = false
        commentError = null
        replyStates.clear()
        if (seriesId.isBlank() || vid.isBlank()) {
            commentError = "无评论"
            return@LaunchedEffect
        }
        commentsLoading = true
        runCatching { ApiClient.getComments(seriesId, vid, "", 30) }
            .onSuccess { page ->
                comments = page.items
                commentsTotal = page.total
                commentCursor = page.nextCursor
                commentHasMore = page.hasMore && page.nextCursor.isNotBlank()
            }
            .onFailure { commentError = it.message ?: "评论加载失败" }
        commentsLoading = false
    }

    LaunchedEffect(sidebarMode) {
        if (sidebarMode != PlayerSidebar.RELATED) return@LaunchedEffect
        val detailSnap = currentDetail
        val self = RelatedSeason(
            seriesId = detailSnap.seriesId,
            title = detailSnap.title,
            cover = detailSnap.cover,
            episodeCount = detailSnap.total,
            seasonIndex = 0,
            seasonLabel = "",
            upcoming = false
        )
        relatedItems = listOf(self)
        relatedLoading = true
        relatedError = null
        if (signedIn) {
            scope.launch {
                val list = runCatching { ApiClient.getReservations(false) }.getOrNull()
                if (list != null && sidebarMode == PlayerSidebar.RELATED) {
                    reservedSeriesIds = list.map { it.seriesId }.toSet()
                }
            }
        } else {
            reservedSeriesIds = emptySet()
        }
        val result = runCatching { ApiClient.getRelatedSeasons(detailSnap.seriesId) }
        if (sidebarMode == PlayerSidebar.RELATED) {
            result.onSuccess { related ->
                val current = self.copy(
                    seasonIndex = related.currentSeasonIndex,
                    seasonLabel = related.currentSeasonLabel,
                    isSameSeries = related.currentSeasonIndex > 0 || related.currentSeasonLabel.isNotBlank(),
                )
                val others = related.items.filter { it.seriesId != self.seriesId }
                val marked = buildList {
                    if (current.isSameSeries) add(current)
                    others.filter { it.isSameSeries }.forEach { add(it) }
                }.sortedBy { it.seasonIndex.takeIf { n -> n > 0 } ?: Int.MAX_VALUE }
                val markedIds = marked.mapTo(mutableSetOf()) { it.seriesId }
                val unknownCurrent = current.takeIf { it.seriesId !in markedIds }
                relatedItems = buildList {
                    if (unknownCurrent != null) add(unknownCurrent)
                    addAll(marked)
                    others.filter { it.seriesId !in markedIds }.forEach { add(it) }
                }
            }.onFailure { relatedError = it.message }
            relatedLoading = false
        }
    }

    LaunchedEffect(Unit) {
        PlaybackSettings.apply(exoPlayer)
        runCatching { rootFocus.requestFocus() }
    }

    LaunchedEffect(controlsVisible, interactionTick, speedMenuOpen, qualityMenuOpen, danmakuPanelOpen, settingsPanelOpen, sidebarMode) {
        if (controlsVisible && !speedMenuOpen && !qualityMenuOpen
            && !danmakuPanelOpen && !settingsPanelOpen && sidebarMode == PlayerSidebar.NONE) {
            delay(6000)
            controlsVisible = false
            runCatching { rootFocus.requestFocus() }
        }
    }

    LaunchedEffect(sidebarMode, episodeVisibleRows, currentDetail.seriesId, currentEpisodeIndex) {
        if (sidebarMode == PlayerSidebar.EPISODES) {
            val cols = 5
            val visibleRows = episodeVisibleRows.coerceAtLeast(1)
            val episodes = currentDetail.episodes
            if (episodes.isEmpty()) return@LaunchedEffect
            val targetPos = episodes.indexOfFirst { it.index == currentEpisodeIndex }.takeIf { it >= 0 } ?: 0
            val targetRow = targetPos / cols
            val totalRows = (episodes.size + cols - 1) / cols
            val firstRow = (targetRow - (visibleRows - 1) / 2).coerceIn(0, (totalRows - visibleRows).coerceAtLeast(0))
            episodeWindowStart = firstRow * cols
            val slot = ((targetRow - firstRow) * cols + (targetPos % cols)).coerceIn(0, episodeSlotFocus.lastIndex)
            focusedEpisodeSlot = slot
            delay(80)
            repeat(30) {
                if (runCatching { episodeSlotFocus[slot].requestFocus() }.isSuccess) return@LaunchedEffect
                delay(50)
            }
        }
    }

    LaunchedEffect(sidebarRefocusTick) {
        if (sidebarMode == PlayerSidebar.EPISODES && sidebarRefocusTick > 0 && !sidebarHasFocus) {
            val targetPos = currentDetail.episodes.indexOfFirst { it.index == currentEpisodeIndex }.takeIf { it >= 0 } ?: 0
            focusEpisodeAt(targetPos)
        }
    }

    LaunchedEffect(speedMenuOpen) {
        if (speedMenuOpen) {
            delay(100)
            runCatching { speedOptionFocus.getOrPut(playbackRateLabel) { FocusRequester() }.requestFocus() }
        }
    }

    LaunchedEffect(qualityMenuOpen) {
        if (qualityMenuOpen) {
            delay(100)
            runCatching { qualityOptionFocus.getOrPut(videoQuality) { FocusRequester() }.requestFocus() }
        }
    }

    LaunchedEffect(danmakuPanelOpen) {
        if (danmakuPanelOpen) {
            focusedDanmakuKey = "toggle"
            delay(80)
            val requester = danmakuOptionFocus.getOrPut("toggle") { FocusRequester() }
            repeat(20) {
                if (runCatching { requester.requestFocus() }.isSuccess) return@LaunchedEffect
                delay(50)
            }
        }
    }

    LaunchedEffect(settingsPanelOpen) {
        if (settingsPanelOpen) {
            delay(100)
            runCatching { settingsOptionFocus.getOrPut("clockToggle") { FocusRequester() }.requestFocus() }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onFocusChanged { rootFocused = it.isFocused }
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val key = event.key
                if (upcomingNextSeason != null) {
                    // 预约弹窗显示期间：按键由弹窗接管，避免根节点把确认键当成播放/暂停或把返回键当成退出播放
                    if (event.type == KeyEventType.KeyDown) {
                        when (key) {
                            Key.Back -> if (!upcomingCardBusy) closeUpcomingNextCard()
                            Key.DirectionUp -> returnToCurrentLastEpisodeFromUpcoming()
                            Key.DirectionDown -> {
                                if (!upcomingCardBusy) scope.launch { advancePastUpcomingCardToNextSeries() }
                            }
                            Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                if (!upcomingCardBusy) toggleUpcomingCardReservation()
                            }
                            else -> Unit
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (key == Key.Back) {
                    if (event.type == KeyEventType.KeyDown) {
                        if (sidebarMode == PlayerSidebar.COMMENTS && commentsReplyFocused) {
                            commentsReplyBackTick++
                        } else {
                            handleBack()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (event.type == KeyEventType.KeyUp) {
                    if ((key == Key.DirectionLeft || key == Key.DirectionRight)
                        && !controlsVisible && sidebarMode == PlayerSidebar.NONE
                        && arrowHoldDirection != 0) {
                        val dir = if (key == Key.DirectionLeft) -1 else 1
                        if (dir == arrowHoldDirection) {
                            releaseArrow(dir)
                            return@onPreviewKeyEvent true
                        }
                    }
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interactionTick++
                when (key) {
                    Key.MediaPlayPause -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        true
                    }
                    else -> {
                        if (sidebarMode != PlayerSidebar.NONE && !sidebarHasFocus) {
                            // 侧边栏打开期间焦点必须留在侧边栏内
                            when (event.key) {
                                Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                                    sidebarRefocusTick++
                                    true
                                }
                                Key.DirectionCenter, Key.Enter, Key.Spacebar -> true
                                else -> false
                            }
                        } else if (!controlsVisible && sidebarMode == PlayerSidebar.NONE) {
                            when (key) {
                                Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    true
                                }
                                Key.DirectionLeft -> {
                                    startArrowHold(-1)
                                    true
                                }
                                Key.DirectionRight -> {
                                    startArrowHold(1)
                                    true
                                }
                                Key.DirectionUp -> {
                                    playPreviousEpisode()
                                    true
                                }
                                Key.DirectionDown -> {
                                    playNextEpisode()
                                    true
                                }
                                else -> false
                            }
                        } else if (rootFocused) {
                            when (event.key) {
                                Key.DirectionCenter, Key.Enter, Key.Spacebar -> {
                                    togglePlay()
                                    true
                                }
                                Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                                    if (sidebarMode == PlayerSidebar.NONE) {
                                        when {
                                            speedMenuOpen -> focusAfter(
                                                speedOptionFocus.getOrPut(playbackRateLabel) { FocusRequester() },
                                                40
                                            )
                                            qualityMenuOpen -> focusAfter(
                                                qualityOptionFocus.getOrPut(videoQuality) { FocusRequester() },
                                                40
                                            )
                                            danmakuPanelOpen -> {
                                                focusedDanmakuKey = "toggle"
                                                focusAfter(danmakuOptionFocus.getOrPut("toggle") { FocusRequester() }, 40)
                                            }
                                            settingsPanelOpen -> focusAfter(
                                                settingsOptionFocus.getOrPut("clockToggle") { FocusRequester() },
                                                40
                                            )
                                            else -> focusAfter(playPauseFocus, 40)
                                        }
                                    } else {
                                        sidebarRefocusTick++
                                    }
                                    true
                                }
                                else -> false
                            }
                        } else {
                            false
                        }
                    }
                }
            }
    ) {
        val uiScale = playerUiScale()
        val sidebarOpen = sidebarMode != PlayerSidebar.NONE
        val sidebarWidth = 430.dp
        val landscapeVideo = videoWidth > 0 && videoHeight > 0 && videoWidth > videoHeight
        val videoSidebarGap = if (sidebarOpen && landscapeVideo) 16.dp else 0.dp
        val videoAreaWidth = if (sidebarOpen) {
            (maxWidth - sidebarWidth - videoSidebarGap).coerceAtLeast(360.dp)
        } else {
            maxWidth
        }
        val compactControls = sidebarOpen
        val controlGap = (if (compactControls) 4f else 8f).let { it * uiScale }.dp
        val controlFontSize = if (compactControls) 11 else 14
        val controlHPad = if (compactControls) 6 else 14
        val controlVPad = if (compactControls) 7 else 8
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(videoAreaWidth)
                .fillMaxHeight()
        ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    keepScreenOn = true
                }
            },
            update = { view -> view.player = exoPlayer },
            modifier = Modifier.fillMaxSize()
        )

        if (danmakuEnabled && danmakuRows > 0) {
            DanmakuOverlay(
                exoPlayer = exoPlayer,
                items = danmakuPool,
                rows = danmakuRows,
                speedSeconds = danmakuScrollSeconds,
                opacity = danmakuOpacity,
                fontSize = danmakuFontSize,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 52.dp)
            )
        }

        if (!isPlaying && !isBuffering) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x73000000))
                    .pointerInput(Unit) {
                        detectTapGestures {
                            togglePlay()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▶",
                    color = Color.White,
                    fontSize = 76.sp,
                    style = TextStyle(
                        shadow = Shadow(Color(0xAA000000), Offset(0f, 3f), 8f)
                    )
                )
            }
        }

        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000))))
                    .padding(
                        horizontal = ((if (compactControls) 20f else 40f) * uiScale).dp,
                        vertical = (18f * uiScale).dp
                    )
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy((2f * uiScale).dp)
                ) {
                    Text(
                        text = "第 ${episode?.index ?: currentEpisodeIndex} 集 / 共 ${currentDetail.total} 集",
                        color = Color.White,
                        fontSize = (24f * uiScale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = currentDetail.title,
                        color = Color.White,
                        fontSize = (28f * uiScale).sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.height((6f * uiScale).dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy((16f * uiScale).dp)
                ) {
                    val playStateText = when {
                        isBuffering -> "缓冲中"
                        isPlaying -> "播放中"
                        else -> "已暂停"
                    }
                    Text(playStateText, color = Color.White, fontSize = (14f * uiScale).sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${formatPlayerTime(currentPositionMs)} / ${formatPlayerTime(durationMs)}",
                        color = Color(0xFFE5E7EB),
                        fontSize = (14f * uiScale).sp
                    )
                    Text(
                        if (videoWidth > 0 && videoHeight > 0) "${videoWidth}×${videoHeight}" else "分辨率 --",
                        color = Color(0xFFE5E7EB),
                        fontSize = (14f * uiScale).sp
                    )
                    Text("${playbackRateLabel}X", color = Color(0xFFE5E7EB), fontSize = (14f * uiScale).sp)
                }
                Spacer(Modifier.height((8f * uiScale).dp))
                PlayerProgressBar(
                    positionMs = currentPositionMs,
                    bufferedMs = bufferedPositionMs,
                    durationMs = durationMs,
                    scale = uiScale,
                    focusRequester = progressFocus,
                    onSeekBy = { deltaMs ->
                        val duration = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                        val target = (exoPlayer.currentPosition + deltaMs)
                            .coerceAtLeast(0L)
                            .coerceAtMost(duration)
                        runCatching { exoPlayer.seekTo(target) }
                        currentPositionMs = target
                    }
                )
                Spacer(Modifier.height((10f * uiScale).dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                if (event.key != Key.DirectionLeft && event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                                val count = controlFocusLoop.size
                                val index = focusedControlIndex.coerceIn(0, count - 1)
                                val nextIndex = if (event.key == Key.DirectionLeft) {
                                    (index - 1 + count) % count
                                } else {
                                    (index + 1) % count
                                }
                                runCatching { controlFocusLoop[nextIndex].requestFocus() }
                                true
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 开始/暂停图标在最左边，紧跟上一集/下一集
                        PlayerPlayPauseButton(
                            isPlaying = isPlaying,
                            modifier = Modifier
                                .focusRequester(playPauseFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 0 },
                            compact = compactControls,
                            onClick = { togglePlay() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "上一集",
                            modifier = Modifier
                                .focusRequester(prevFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 1 },
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { playPreviousEpisode() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "下一集",
                            modifier = Modifier
                                .focusRequester(nextFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 2 },
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { playNextEpisode() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerFavoriteButton(
                            favorited = currentDetail.seriesId in favoriteIds,
                            count = favoriteCount,
                            modifier = Modifier
                                .focusRequester(favoriteFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 3 },
                            compact = compactControls,
                            onClick = { toggleFavoriteCurrent() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerLikeButton(
                            liked = currentDetail.seriesId in likedIds,
                            count = likeCount,
                            modifier = Modifier
                                .focusRequester(likeFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 4 },
                            compact = compactControls,
                            onClick = { toggleLikeCurrent() }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "设置",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    settingsAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(settingsFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 5 },
                            selected = settingsPanelOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !settingsPanelOpen
                                settingsPanelOpen = open
                                speedMenuOpen = false
                                qualityMenuOpen = false
                                danmakuPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(settingsFocus)
                            }
                        )
                        Spacer(Modifier.weight(1f))
                        PlayerControlButton(
                            label = "选集",
                            modifier = Modifier
                                .focusRequester(episodeFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 6 },
                            selected = sidebarMode == PlayerSidebar.EPISODES,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { toggleSidebar(PlayerSidebar.EPISODES, episodeFocus) }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "倍速 ${playbackRateLabel}X",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    speedAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(speedFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 7 },
                            selected = speedMenuOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !speedMenuOpen
                                speedMenuOpen = open
                                qualityMenuOpen = false
                                danmakuPanelOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(speedFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "清晰度 ${qualityLabel(videoQuality)}",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    qualityAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(qualityFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 8 },
                            selected = qualityMenuOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !qualityMenuOpen
                                qualityMenuOpen = open
                                speedMenuOpen = false
                                danmakuPanelOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(qualityFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "弹幕",
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    danmakuAnchorX = (coords.positionInRoot().x + coords.size.width / 2f).roundToInt()
                                }
                                .focusRequester(danmakuFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 9 },
                            selected = danmakuPanelOpen,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = {
                                val open = !danmakuPanelOpen
                                danmakuPanelOpen = open
                                speedMenuOpen = false
                                qualityMenuOpen = false
                                settingsPanelOpen = false
                                interactionTick++
                                if (!open) focusAfter(danmakuFocus)
                            }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = if (commentsTotal > 0) "评论" else "无评论",
                            modifier = Modifier
                                .focusRequester(commentsFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 10 },
                            selected = sidebarMode == PlayerSidebar.COMMENTS,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { toggleSidebar(PlayerSidebar.COMMENTS, commentsFocus) }
                        )
                        Spacer(Modifier.width(controlGap))
                        PlayerControlButton(
                            label = "相关剧集",
                            modifier = Modifier
                                .focusRequester(relatedFocus)
                                .onFocusChanged { if (it.isFocused) focusedControlIndex = 11 },
                            selected = sidebarMode == PlayerSidebar.RELATED,
                            fontSize = controlFontSize,
                            horizontalPadding = controlHPad,
                            verticalPadding = controlVPad,
                            onClick = { toggleSidebar(PlayerSidebar.RELATED, relatedFocus) }
                        )
                    }

                }


            }
        }

        if (controlsVisible) {
        val popupShape = RoundedCornerShape((14f * uiScale).dp)
                        if (speedMenuOpen) {
                            Row(
                                modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(speedAnchorX)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (10f * uiScale).dp, vertical = (8f * uiScale).dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SPEED_OPTIONS.forEachIndexed { index, rate ->
                                    if (index > 0) Spacer(Modifier.width(controlGap))
                                    val fr = speedOptionFocus.getOrPut(rate) { FocusRequester() }
                                    PlayerControlButton(
                                        label = "${rate}X",
                                        modifier = Modifier.focusRequester(fr),
                                        selected = playbackRateLabel == rate,
                                        fontSize = controlFontSize,
                                        horizontalPadding = controlHPad,
                                        verticalPadding = controlVPad,
                                        onClick = { selectSpeed(rate) }
                                    )
                                }
                            }
                        } else if (qualityMenuOpen) {
                            Row(
                                modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(qualityAnchorX)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (10f * uiScale).dp, vertical = (8f * uiScale).dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                QUALITY_OPTIONS.forEachIndexed { index, option ->
                                    if (index > 0) Spacer(Modifier.width(controlGap))
                                    val fr = qualityOptionFocus.getOrPut(option.first) { FocusRequester() }
                                    PlayerControlButton(
                                        label = option.second,
                                        modifier = Modifier.focusRequester(fr),
                                        selected = videoQuality == option.first,
                                        fontSize = controlFontSize,
                                        horizontalPadding = controlHPad,
                                        verticalPadding = controlVPad,
                                        onClick = { selectQuality(option.first) }
                                    )
                                }
                            }
                        } else if (danmakuPanelOpen) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(danmakuAnchorX)
                                    .width((340f * uiScale).dp)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (14f * uiScale).dp, vertical = (12f * uiScale).dp)
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (event.key) {
                                            Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                                                moveDanmakuFocus(event.key)
                                                true
                                            }
                                            else -> false
                                        }
                                    },
                                verticalArrangement = Arrangement.spacedBy((10f * uiScale).dp)
                            ) {
                                Text("弹幕设置", color = Color.White, fontSize = (15f * uiScale).sp, fontWeight = FontWeight.Bold)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("弹幕", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "toggle",
                                        label = if (danmakuEnabled) "已开启" else "已关闭",
                                        selected = danmakuEnabled,
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "toggle" },
                                        onClick = { DanmakuSettings.updateEnabled(!danmakuEnabled) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("显示行数", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "rowsLess",
                                        label = "少",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "rowsLess" },
                                        onClick = { DanmakuSettings.updateRows(danmakuRows - 1) }
                                    )
                                    Text(
                                        "${danmakuRows}行",
                                        color = Color.White,
                                        fontSize = (13f * uiScale).sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width((44f * uiScale).dp)
                                    )
                                    DanmakuOptionButton(
                                        key = "rowsMore",
                                        label = "多",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "rowsMore" },
                                        onClick = { DanmakuSettings.updateRows(danmakuRows + 1) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("字号", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "fontSmall",
                                        label = "小",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "fontSmall" },
                                        onClick = { DanmakuSettings.updateFontSize(danmakuFontSize - 1) }
                                    )
                                    Text(
                                        "${danmakuFontSize}号",
                                        color = Color.White,
                                        fontSize = (13f * uiScale).sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width((44f * uiScale).dp)
                                    )
                                    DanmakuOptionButton(
                                        key = "fontBig",
                                        label = "大",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "fontBig" },
                                        onClick = { DanmakuSettings.updateFontSize(danmakuFontSize + 1) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("滚动速度", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "speedSlow",
                                        label = "慢",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "speedSlow" },
                                        onClick = { DanmakuSettings.updateScrollSeconds(danmakuScrollSeconds + 1) }
                                    )
                                    Text(
                                        "${danmakuScrollSeconds}秒",
                                        color = Color.White,
                                        fontSize = (13f * uiScale).sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width((44f * uiScale).dp)
                                    )
                                    DanmakuOptionButton(
                                        key = "speedFast",
                                        label = "快",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "speedFast" },
                                        onClick = { DanmakuSettings.updateScrollSeconds(danmakuScrollSeconds - 1) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("不透明度", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "opacityDown",
                                        label = "低",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "opacityDown" },
                                        onClick = { DanmakuSettings.updateOpacity(danmakuOpacity - 0.01f) }
                                    )
                                    Text(
                                        "${Math.round(danmakuOpacity * 100)}%",
                                        color = Color.White,
                                        fontSize = (13f * uiScale).sp,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.width((44f * uiScale).dp)
                                    )
                                    DanmakuOptionButton(
                                        key = "opacityUp",
                                        label = "高",
                                        focusMap = danmakuOptionFocus,
                                        onFocused = { focusedDanmakuKey = "opacityUp" },
                                        onClick = { DanmakuSettings.updateOpacity(danmakuOpacity + 0.01f) }
                                    )
                                }
                                if (danmakuNotice.isNotBlank()) {
                                    Text(danmakuNotice, color = Color(0xFFFFB4AB), fontSize = (12f * uiScale).sp)
                                }
                            }
                        } else if (settingsPanelOpen) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = ((if (compactControls) 62f else 66f) * uiScale).dp)
                                    .anchoredAbove(settingsAnchorX)
                                    .width((260f * uiScale).dp)
                                    .shadow((14f * uiScale).dp, popupShape)
                                    .clip(popupShape)
                                    .background(Color(0xF21B1D27))
                                    .border(1.dp, Color(0x55FFFFFF), popupShape)
                                    .padding(horizontal = (14f * uiScale).dp, vertical = (12f * uiScale).dp),
                                verticalArrangement = Arrangement.spacedBy((10f * uiScale).dp)
                            ) {
                                Text("显示设置", color = Color.White, fontSize = (15f * uiScale).sp, fontWeight = FontWeight.Bold)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("时间", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "clockToggle",
                                        label = if (showClock) "显示" else "隐藏",
                                        selected = showClock,
                                        focusMap = settingsOptionFocus,
                                        onClick = { DisplaySettings.updateShowClock(!showClock) }
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy((8f * uiScale).dp)
                                ) {
                                    Text("网速", color = TextSub, fontSize = (13f * uiScale).sp, modifier = Modifier.width((64f * uiScale).dp))
                                    DanmakuOptionButton(
                                        key = "netToggle",
                                        label = if (showNetSpeed) "显示" else "隐藏",
                                        selected = showNetSpeed,
                                        focusMap = settingsOptionFocus,
                                        onClick = { DisplaySettings.updateShowNetSpeed(!showNetSpeed) }
                                    )
                                }
                            }
                        }
        }

        // 右上角时间
        if (showClock) {
            Text(
                text = clockText,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 20.dp),
                style = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 1f), 3f))
            )
        }

        // 右下角网速（MB/s）：打开进度条/控制层或侧边栏时隐藏
        if (showNetSpeed && !controlsVisible && sidebarMode == PlayerSidebar.NONE) {
            Text(
                text = String.format(Locale.US, "%.2f MB/s", netSpeedMb),
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 16.dp, end = 20.dp),
                style = TextStyle(shadow = Shadow(Color(0xAA000000), Offset(0f, 1f), 3f))
            )
        }

        val osdHint = fastHoldHint.ifBlank { osdText }
        if (autoNextEpisodeHint.isNotBlank() && osdHint.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFFFFAF0))
                    .border(2.dp, Color(0x80FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    autoNextEpisodeHint,
                    color = Color(0xFF1C1F24),
                    fontSize = (24f * uiScale).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        } else if (relatedSwitchHint.isNotBlank() && osdHint.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFFFFAF0))
                    .border(2.dp, Color(0x80FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    relatedSwitchHint,
                    color = Color(0xFF1C1F24),
                    fontSize = (24f * uiScale).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        } else if (episodeSwitchHint.isNotBlank() && osdHint.isBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFFFFFAF0))
                    .border(2.dp, Color(0x80FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                Text(
                    episodeSwitchHint,
                    color = Color(0xFF1C1F24),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        } else if (osdHint.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 28.dp, top = 18.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC1B1D27))
                    .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(osdHint, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        }

        when (sidebarMode) {
            PlayerSidebar.COMMENTS -> PlayerCommentsSidebar(
                modifier = Modifier.align(Alignment.CenterEnd),
                comments = comments,
                total = commentsTotal,
                loading = commentsLoading,
                error = commentError,
                hasMore = commentHasMore,
                replyStates = replyStates,
                focusRequesters = commentItemFocus,
                focusRequestTick = sidebarRefocusTick,
                replyBackTick = commentsReplyBackTick,
                onSidebarFocusChanged = { sidebarHasFocus = it },
                onReplyFocusChanged = { commentsReplyFocused = it },
                onToggleReplies = { toggleReplies(it) },
                onLoadMoreReplies = { loadMoreReplies(it) },
                onLoadMore = { loadMoreComments() }
            )
            PlayerSidebar.RELATED -> PlayerRelatedSidebar(
                modifier = Modifier.align(Alignment.CenterEnd),
                items = relatedItems,
                currentSeriesId = currentDetail.seriesId,
                loading = relatedLoading,
                error = relatedError,
                reservedSeriesIds = reservedSeriesIds,
                reservationBusyId = reservationBusyId,
                focusRequesters = relatedItemFocus,
                focusRequestTick = sidebarRefocusTick,
                onSidebarFocusChanged = { sidebarHasFocus = it },
                onOpen = { openRelated(it) }
            )
            PlayerSidebar.EPISODES -> Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(430.dp)
                    .fillMaxHeight()
                    .padding(top = 14.dp, bottom = 14.dp, end = 10.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xF214161D))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
                    .onFocusChanged { sidebarHasFocus = it.hasFocus }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "选集 (${currentDetail.total.takeIf { it > 0 } ?: currentDetail.episodes.size})",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val cols = 5
                        val gap = 6.dp
                        val cellHeight = 72.dp
                        val visibleRows = ((maxHeight.value + gap.value) / (cellHeight.value + gap.value))
                            .toInt()
                            .coerceAtLeast(1)
                        LaunchedEffect(visibleRows) {
                            if (episodeVisibleRows != visibleRows) episodeVisibleRows = visibleRows
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(gap)
                        ) {
                            for (slotRow in 0 until visibleRows) {
                                Row(
                                    modifier = Modifier
                                        .zIndex(if (focusedEpisodeSlot >= 0 && focusedEpisodeSlot / cols == slotRow) 1f else 0f)
                                        .fillMaxWidth()
                                        .height(cellHeight),
                                    horizontalArrangement = Arrangement.spacedBy(gap)
                                ) {
                                    for (col in 0 until cols) {
                                        val slot = slotRow * cols + col
                                        val pos = episodeWindowStart + slot
                                        val ep = currentDetail.episodes.getOrNull(pos)
                                        if (ep == null) {
                                            Spacer(Modifier.weight(1f).fillMaxHeight())
                                        } else {
                                            EpisodeButton(
                                                label = "${ep.index}",
                                                selected = ep.index == currentEpisodeIndex,
                                                watched = ep.index in watchedIndexesState.value,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .focusRequester(episodeSlotFocus[slot])
                                                    .onPreviewKeyEvent { event ->
                                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                        val targetPos = when (event.key) {
                                                            Key.DirectionLeft -> pos - 1
                                                            Key.DirectionRight -> pos + 1
                                                            Key.DirectionUp -> pos - cols
                                                            Key.DirectionDown -> pos + cols
                                                            else -> return@onPreviewKeyEvent false
                                                        }
                                                        if (targetPos !in currentDetail.episodes.indices) {
                                                            return@onPreviewKeyEvent true
                                                        }
                                                        focusEpisodeAt(targetPos)
                                                        true
                                                    },
                                                fontSize = 16,
                                                onFocused = { focusedEpisodeSlot = slot },
                                                onClick = {
                                                    if (ep.index != currentEpisodeIndex) {
                                                        pendingSeekMs = episodeResumeMs(currentDetail.seriesId, ep.index)
                                                        currentEpisodeIndex = ep.index
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PlayerSidebar.NONE -> Unit
        }

        val card = upcomingNextSeason
        if (card != null) {
            BackHandler {
                if (!upcomingCardBusy) closeUpcomingNextCard()
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB8000000))
                    .pointerInput(Unit) {
                        detectTapGestures {
                            if (!upcomingCardBusy && upcomingNextSeason != null) closeUpcomingNextCard()
                        }
                    }
                    .zIndex(20f),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier
                        .width(640.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xF214161D))
                        .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = card.cover,
                        contentDescription = card.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(140.dp)
                            .aspectRatio(3f / 4f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF12141A))
                    )
                    Spacer(Modifier.width(22.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "下一季预告",
                            color = Color(0xFFFFB3C0),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = card.title,
                            color = Color.White,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (card.seasonLabel.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(card.seasonLabel, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (card.publishAt > 0L) {
                                "预计 ${com.hongguotv.core.formatExpectedOnlineDate(card.publishAt)} 上线"
                            } else {
                                "上线时间待定"
                            },
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (card.reservedCountText.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(card.reservedCountText, color = Color(0xFFB9C0D0), fontSize = 14.sp)
                        }
                        if (!upcomingCardError.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(upcomingCardError.orEmpty(), color = Color(0xFFFF98A9), fontSize = 14.sp)
                        }
                        Spacer(Modifier.height(14.dp))
                        val reserved = card.seriesId in reservedSeriesIds
                        UpcomingCardButton(
                            label = when {
                                upcomingCardBusy -> "处理中…"
                                reserved -> "已预约（再点取消）"
                                else -> "预约下一季"
                            },
                            selected = reserved,
                            enabled = !upcomingCardBusy,
                            modifier = Modifier.focusRequester(upcomingCardFocus),
                            onClick = { toggleUpcomingCardReservation() }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("上键返回最后一集 · 下键进入下一部 · 返回键关闭", color = Color(0x99FFFFFF), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingCardButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0x33FFFFFF) else Accent)
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else Color(0x33FFFFFF),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

// 以模拟器 1920x1080@280dpi（约 1097x617dp）为基准，按屏幕尺寸比例缩放控制栏元素
@Composable
private fun playerUiScale(): Float {
    val cfg = LocalConfiguration.current
    val sw = cfg.screenWidthDp.toFloat().takeIf { it > 0f } ?: 1097f
    val sh = cfg.screenHeightDp.toFloat().takeIf { it > 0f } ?: 617f
    return minOf(sw / 1097f, sh / 617f).coerceIn(0.75f, 2.5f)
}

// 让弹窗水平居中显示在对应按钮上方（靠近屏幕边缘时自动夹紧到屏幕内）
private fun Modifier.anchoredAbove(anchorCenterX: Int): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(
        constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth)
    )
    val maxX = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
    val x = (anchorCenterX - placeable.width / 2).coerceIn(0, maxX)
    layout(constraints.maxWidth, placeable.height) {
        placeable.place(x, 0)
    }
}

@Composable
private fun PlayerPlayPauseButton(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale = playerUiScale()
    val height = ((if (compact) 36f else 40f) * scale).dp
    val width = ((if (compact) 46f else 56f) * scale).dp
    val iconSize = ((if (compact) 16f else 18f) * scale).dp
    Box(
        modifier = modifier
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s
                scaleY = s
            }
            .height(height)
            .width(width)
            .clip(RoundedCornerShape((10f * scale).dp))
            .background(if (focused) CardBgHover else Color(0xCC1B1D27))
            .border(
                width = if (focused) (2.5f * scale).dp else 1.dp,
                color = if (focused) Color.White else Color(0x44FFFFFF),
                shape = RoundedCornerShape((10f * scale).dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val w = size.width
            val h = size.height
            if (isPlaying) {
                // 暂停图标：两条竖条
                val barWidth = w * 0.26f
                val radius = CornerRadius(barWidth * 0.25f, barWidth * 0.25f)
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.16f, h * 0.12f),
                    size = Size(barWidth, h * 0.76f),
                    cornerRadius = radius
                )
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(w * 0.58f, h * 0.12f),
                    size = Size(barWidth, h * 0.76f),
                    cornerRadius = radius
                )
            } else {
                // 播放图标：三角形
                val path = Path().apply {
                    moveTo(w * 0.20f, h * 0.10f)
                    lineTo(w * 0.88f, h * 0.50f)
                    lineTo(w * 0.20f, h * 0.90f)
                    close()
                }
                drawPath(path, Color.White)
            }
        }
    }
}

@Composable
private fun PlayerFavoriteButton(
    favorited: Boolean,
    count: Long,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale = playerUiScale()
    val buttonSize = ((if (compact) 36f else 40f) * scale).dp
    val iconSize = ((if (compact) 18f else 22f) * scale).dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((2f * scale).dp)
    ) {
        Box(
            modifier = modifier
                .graphicsLayer {
                    val s = if (focused) 1.05f else 1f
                    scaleX = s
                    scaleY = s
                }
                .size(buttonSize)
                .clip(CircleShape)
                .background(if (focused) CardBgHover else Color(0xCC1B1D27))
                .border(
                    width = if (focused) (2.5f * scale).dp else 1.dp,
                    color = if (focused) Color.White else Color(0x44FFFFFF),
                    shape = CircleShape
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(iconSize)) {
                val w = size.width
                val h = size.height
                val sx = w / 24f
                val sy = h / 24f
                val star = Path().apply {
                    for (i in 0 until 10) {
                        val angle = Math.toRadians(-90.0 + i * 36.0)
                        val radius = if (i % 2 == 0) 10.2 else 4.4
                        val x = (12.0 + radius * kotlin.math.cos(angle)) * sx
                        val y = (12.6 + radius * kotlin.math.sin(angle)) * sy
                        if (i == 0) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
                    }
                    close()
                }
                if (favorited) {
                    drawPath(star, Color(0xFFFFC107))
                } else {
                    drawPath(
                        path = star,
                        color = Color.White,
                        style = Stroke(
                            width = 1.9f * sx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }
        Text(
            if (count > 0L) formatCount(count) else "收藏",
            color = if (favorited) Color(0xFFFFC107) else Color.White,
            fontSize = ((if (compact) 10f else 12f) * scale).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun PlayerLikeButton(
    liked: Boolean,
    count: Long,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale = playerUiScale()
    val buttonSize = ((if (compact) 36f else 40f) * scale).dp
    val iconSize = ((if (compact) 18f else 22f) * scale).dp
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy((2f * scale).dp)
    ) {
        Box(
            modifier = modifier
                .graphicsLayer {
                    val s = if (focused) 1.05f else 1f
                    scaleX = s
                    scaleY = s
                }
                .size(buttonSize)
                .clip(CircleShape)
                .background(if (focused) CardBgHover else Color(0xCC1B1D27))
                .border(
                    width = if (focused) (2.5f * scale).dp else 1.dp,
                    color = if (focused) Color.White else Color(0x44FFFFFF),
                    shape = CircleShape
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(iconSize)) {
                val w = size.width
                val h = size.height
                val sx = w / 24f
                val sy = h / 24f
                val heart = Path().apply {
                    moveTo(12f * sx, 21f * sy)
                    cubicTo(9.5f * sx, 18.8f * sy, 2.2f * sx, 13.2f * sy, 2.2f * sx, 8.2f * sy)
                    cubicTo(2.2f * sx, 5.2f * sy, 4.5f * sx, 3.0f * sy, 7.4f * sx, 3.0f * sy)
                    cubicTo(9.2f * sx, 3.0f * sy, 11.0f * sx, 4.0f * sy, 12f * sx, 5.7f * sy)
                    cubicTo(13.0f * sx, 4.0f * sy, 14.8f * sx, 3.0f * sy, 16.6f * sx, 3.0f * sy)
                    cubicTo(19.5f * sx, 3.0f * sy, 21.8f * sx, 5.2f * sy, 21.8f * sx, 8.2f * sy)
                    cubicTo(21.8f * sx, 13.2f * sy, 14.5f * sx, 18.8f * sy, 12f * sx, 21f * sy)
                    close()
                }
                if (liked) {
                    drawPath(heart, Color(0xFFFF3B30))
                } else {
                    drawPath(
                        path = heart,
                        color = Color.White,
                        style = Stroke(
                            width = 1.9f * sx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }
            }
        }
        Text(
            if (count > 0L) formatCount(count) else "点赞",
            color = if (liked) Color(0xFFFF3B30) else Color.White,
            fontSize = ((if (compact) 10f else 12f) * scale).sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun EpisodeButton(
    label: String,
    selected: Boolean,
    watched: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: Int = 16,
    onFocused: () -> Unit = {}
) {
    val scale = playerUiScale()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape((12f * scale).dp)
    Box(
        modifier = modifier
            .zIndex(if (focused) 2f else 0f)
            .graphicsLayer {
                val s = if (focused) 1.2f else 1f
                scaleX = s
                scaleY = s
            }
            .then(
                if (focused) {
                    Modifier.shadow(
                        elevation = (14f * scale).dp,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.White,
                        spotColor = Color.White
                    )
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(
                when {
                    selected -> Color.White
                    focused -> CardBgHover
                    else -> Color(0xCC1B1D27)
                }
            )
            .border(
                width = if (focused) (3f * scale).dp else if (selected) (1.5f * scale).dp else 1.dp,
                color = if (focused || selected) Color.White else Color(0x44FFFFFF),
                shape = shape
            )
            .onFocusChanged { if (it.isFocused) onFocused() }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = (4 * scale).dp, vertical = (4 * scale).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color(0xFF14161D) else if (watched) Color(0xFF7D838D) else Color.White,
            fontSize = (fontSize * scale).sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun PlayerControlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    fontSize: Int = 14,
    horizontalPadding: Int = 14,
    verticalPadding: Int = 8,
    repeatOnHold: Boolean = false
) {
    val scale = playerUiScale()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val repeatScope = rememberCoroutineScope()
    val latestClick by rememberUpdatedState(onClick)
    var repeatJob by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) {
        onDispose { repeatJob?.cancel() }
    }
    Box(
        modifier = modifier
            .then(
                if (repeatOnHold) {
                    Modifier
                        .onFocusChanged {
                            if (!it.isFocused) {
                                repeatJob?.cancel()
                                repeatJob = null
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            val isCenter = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.Spacebar
                            if (!isCenter) return@onPreviewKeyEvent false
                            when (event.type) {
                                KeyEventType.KeyDown -> {
                                    if (repeatJob == null) {
                                        latestClick()
                                        repeatJob = repeatScope.launch {
                                            delay(350)
                                            while (isActive) {
                                                latestClick()
                                                delay(100)
                                            }
                                        }
                                    }
                                    true
                                }
                                KeyEventType.KeyUp -> {
                                    repeatJob?.cancel()
                                    repeatJob = null
                                    true
                                }
                                else -> false
                            }
                        }
                } else {
                    Modifier
                }
            )
            .graphicsLayer {
                val s = if (focused) 1.05f else 1f
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape((10f * scale).dp))
            .background(
                when {
                    focused -> CardBgHover
                    selected -> Color(0x55FF3355)
                    else -> Color(0xCC1B1D27)
                }
            )
            .border(
                width = if (focused) (2.5f * scale).dp else 1.dp,
                color = if (focused) Color.White else Color(0x44FFFFFF),
                shape = RoundedCornerShape((10f * scale).dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = (horizontalPadding * scale).dp, vertical = (verticalPadding * scale).dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = (fontSize * scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DanmakuOptionButton(
    key: String,
    label: String,
    focusMap: MutableMap<String, FocusRequester>,
    selected: Boolean = false,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val fr = focusMap.getOrPut(key) { FocusRequester() }
    PlayerControlButton(
        label = label,
        modifier = Modifier
            .focusRequester(fr)
            .then(
                if (onFocused != null) Modifier.onFocusChanged { if (it.isFocused) onFocused() } else Modifier
            ),
        selected = selected,
        fontSize = 13,
        horizontalPadding = 10,
        verticalPadding = 6,
        repeatOnHold = true,
        onClick = onClick
    )
}

@Composable
private fun PlayerProgressBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    scale: Float = 1f,
    focusRequester: FocusRequester? = null,
    onSeekBy: ((Long) -> Unit)? = null
) {
    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (durationMs > 0L) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    var focused by remember { mutableStateOf(false) }
    var barModifier = modifier
        .fillMaxWidth()
        .height((18f * scale).dp)
    if (focusRequester != null && onSeekBy != null) {
        barModifier = barModifier
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) {
                    if (event.type == KeyEventType.KeyDown) {
                        onSeekBy(if (event.key == Key.DirectionLeft) -10_000L else 10_000L)
                    }
                    true
                } else {
                    false
                }
            }
    }
    BoxWithConstraints(modifier = barModifier) {
        val trackHeight = (5f * scale).dp
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x66FFFFFF))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(bufferedFraction)
                .height(trackHeight)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x99FFFFFF))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(trackHeight)
                .align(Alignment.CenterStart)
                .clip(RoundedCornerShape(999.dp))
                .background(Accent)
        )
        val thumbOuterSize = if (focused) (28f * scale).dp else (12f * scale).dp
        val thumbInnerSize = (12f * scale).dp
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(
                    x = (maxWidth * fraction - thumbOuterSize / 2)
                        .coerceIn(0.dp, (maxWidth - thumbOuterSize).coerceAtLeast(0.dp))
                )
                .size(thumbOuterSize)
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color(0x33FFFFFF) else Color.Transparent)
                .border(
                    width = if (focused) (2f * scale).dp else 0.dp,
                    color = if (focused) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(999.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(thumbInnerSize)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White)
            )
        }
    }
}

private fun buildCommentDanmakuItems(list: List<CommentItem>, durationSec: Double): List<DanmakuItem> {
    val candidates = list.filter { it.content.isNotBlank() }
        .sortedWith(compareByDescending<CommentItem> { it.likes }.thenByDescending { it.createdAt })
        .take(30)
    if (candidates.isEmpty()) return emptyList()
    val span = if (durationSec > 0.0) durationSec else 120.0
    val lastSlot = maxOf(0.5, span - 1.0)
    val count = candidates.size
    return candidates.mapIndexed { index, comment ->
        val ratio = if (count > 1) index.toDouble() / (count - 1) else 0.0
        val time = (0.5 + ratio * maxOf(0.0, lastSlot - 0.5)).let { (it * 1000.0).toLong() / 1000.0 }
        DanmakuItem(
            time = time,
            text = parseCommentRichText(comment.content).text.replace('\n', ' ').trim(),
            color = "#ffffff",
            mode = "rtl",
            likes = comment.likes.coerceAtLeast(0)
        )
    }
}

private data class PrioritizedDanmaku(val originalIndex: Int, val item: DanmakuItem, val track: Int)

private fun danmakuColorByLikes(likes: Int): Color = when {
    likes >= 500 -> Color(0xFFFF7777)
    likes >= 100 -> Color(0xFFFFAD72)
    likes >= 20 -> Color(0xFFFFD87A)
    likes >= 1 -> Color(0xFFA8DCFF)
    else -> Color.White
}

private fun danmakuRenderWidthDp(item: DanmakuItem, fontSizeSp: Float, fontScale: Float): Float {
    val ratio = (fontSizeSp / 17f).coerceIn(0.6f, 2f)
    var w = estimateDanmakuWidthDp(item.text) * fontScale * ratio
    if (item.likes > 0) w += (6f + ("+${item.likes}").length * 8f) * ratio
    return w
}

// 参考网页端 prioritizeDanmakuItems：多轨道防碰撞，高赞弹幕优先上屏
private fun prioritizeDanmaku(
    items: List<DanmakuItem>,
    rows: Int,
    screenWidthDp: Float,
    speedSeconds: Int,
    fontScale: Float = 1f,
    fontSizeSp: Float = 17f
): List<PrioritizedDanmaku> {
    if (items.isEmpty() || rows <= 0) return emptyList()
    data class Candidate(val originalIndex: Int, val item: DanmakuItem, val time: Double, val likes: Int, val width: Float)
    val screenWidth = maxOf(320f, screenWidthDp)
    // 所有弹幕使用相同速度，speedSeconds 表示穿过一屏宽度所需秒数（越小越快）
    val speedDpPerSec = screenWidth / speedSeconds.coerceIn(3, 60).toFloat()
    fun estimateWidth(item: DanmakuItem): Float = danmakuRenderWidthDp(item, fontSizeSp, fontScale)
    fun requiredGap(wPrev: Float, wNext: Float): Double {
        return ((maxOf(wPrev, wNext) + 12f) / speedDpPerSec).toDouble()
    }
    val candidates = items.mapIndexed { index, item ->
        Candidate(index, item, item.time, item.likes.coerceAtLeast(0), estimateWidth(item))
    }.sortedWith(
        compareBy<Candidate> { it.time }.thenByDescending { it.likes }.thenBy { it.originalIndex }
    )
    val tracks = Array(rows) { mutableListOf<Candidate>() }
    for (c in candidates) {
        var freeTrack = -1
        var minGap = Double.POSITIVE_INFINITY
        for (k in 0 until rows) {
            val track = tracks[k]
            if (track.isEmpty()) { freeTrack = k; break }
            val prev = track.last()
            val req = requiredGap(prev.width, c.width)
            if (c.time >= prev.time + req) {
                val gap = c.time - (prev.time + req)
                if (gap < minGap) { minGap = gap; freeTrack = k }
            }
        }
        if (freeTrack != -1) {
            tracks[freeTrack].add(c)
            continue
        }
        if (c.likes > 0) {
            var bestTrack = -1
            var minIncumbentLikes = c.likes
            var maxRemainingBlock = Double.NEGATIVE_INFINITY
            for (k in 0 until rows) {
                val track = tracks[k]
                val incumbent = track.last()
                if (incumbent.likes >= c.likes) continue
                var canReplace = true
                if (track.size >= 2) {
                    val prevBefore = track[track.size - 2]
                    if (c.time < prevBefore.time + requiredGap(prevBefore.width, c.width)) canReplace = false
                }
                if (canReplace) {
                    val req = requiredGap(incumbent.width, c.width)
                    val remainingBlock = (incumbent.time + req) - c.time
                    if (incumbent.likes < minIncumbentLikes ||
                        (incumbent.likes == minIncumbentLikes && remainingBlock > maxRemainingBlock)) {
                        minIncumbentLikes = incumbent.likes
                        maxRemainingBlock = remainingBlock
                        bestTrack = k
                    }
                }
            }
            if (bestTrack != -1) {
                val track = tracks[bestTrack]
                track.removeAt(track.lastIndex)
                track.add(c)
            }
        }
    }
    val result = mutableListOf<PrioritizedDanmaku>()
    for (k in 0 until rows) {
        for (c in tracks[k]) result.add(PrioritizedDanmaku(c.originalIndex, c.item, k))
    }
    result.sortBy { it.item.time }
    return result
}

@Composable
private fun DanmakuOverlay(
    exoPlayer: ExoPlayer,
    items: List<DanmakuItem>,
    rows: Int,
    speedSeconds: Int = 16,
    opacity: Float,
    fontSize: Int = 30,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty() || rows <= 0) return
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(0.8f)
    val fontSizeSp = fontSize.toFloat()
    // 行高随系统字号与弹幕字号缩放，避免大字号时上下两排文字互相遮挡
    val rowHeightDp = maxOf(34f, fontSizeSp * fontScale * 1.45f + 10f)
    val spawnClock = remember { mutableStateMapOf<Int, Double>() }
    val spawnDistanceDp = remember { mutableStateMapOf<Int, Float>() }
    val spawnTrack = remember { mutableStateMapOf<Int, Int>() }
    val skipped = remember { mutableStateMapOf<Int, Boolean>() }
    var playClockSec by remember { mutableStateOf(0.0) }
    var playDistanceDp by remember { mutableStateOf(0f) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height((rows * rowHeightDp + 8f).dp)
            .graphicsLayer { alpha = opacity }
    ) {
        val screenWidthDp = maxWidth.value
        val speedDpPerSec = screenWidthDp / speedSeconds.coerceIn(3, 60).toFloat()
        val latestSpeedDpPerSec by rememberUpdatedState(speedDpPerSec)
        val planned = remember(items, rows, speedSeconds, screenWidthDp, fontScale, fontSize) {
            prioritizeDanmaku(items, rows, screenWidthDp, speedSeconds, fontScale, fontSizeSp)
        }
        val plannedSet = remember(planned) { planned.map { it.originalIndex }.toSet() }
        val latestFontSizeSp by rememberUpdatedState(fontSizeSp)
        val latestPlannedSet by rememberUpdatedState(plannedSet)
        val lastSpawnClock = remember(rows) { DoubleArray(rows) { Double.NEGATIVE_INFINITY } }
        val lastSpawnWidth = remember(rows) { FloatArray(rows) { 0f } }

        // 弹幕滚动使用独立的现实播放时钟（不乘播放倍速）：倍速只影响视频进度，不影响弹幕移动速度
        // 调整字号不重启此循环，已经出现的弹幕会原地同步缩放大小
        LaunchedEffect(exoPlayer, items, rows, screenWidthDp, fontScale) {
            spawnClock.clear()
            spawnDistanceDp.clear()
            spawnTrack.clear()
            skipped.clear()
            playClockSec = 0.0
            playDistanceDp = 0f
            lastSpawnClock.fill(Double.NEGATIVE_INFINITY)
            lastSpawnWidth.fill(0f)
            var lastWallNs = System.nanoTime()
            var lastVideoSec = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000.0
            while (isActive) {
                delay(33)
                val nowNs = System.nanoTime()
                val realDelta = ((nowNs - lastWallNs) / 1_000_000_000.0).coerceIn(0.0, 0.25)
                lastWallNs = nowNs
                val playing = exoPlayer.isPlaying
                if (playing) {
                    playClockSec += realDelta
                    playDistanceDp += realDelta.toFloat() * latestSpeedDpPerSec
                }
                val videoSec = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000.0
                val jumped = videoSec < lastVideoSec - 0.5 || kotlin.math.abs(videoSec - lastVideoSec) > 3.0
                if (jumped) {
                    spawnClock.clear()
                    spawnDistanceDp.clear()
                    spawnTrack.clear()
                    skipped.clear()
                    playDistanceDp = 0f
                    lastSpawnClock.fill(Double.NEGATIVE_INFINITY)
                    lastSpawnWidth.fill(0f)
                } else if (playing) {
                    val due = mutableListOf<Pair<Int, DanmakuItem>>()
                    for ((index, item) in items.withIndex()) {
                        if (spawnClock.containsKey(index) || skipped.containsKey(index)) continue
                        if (index !in latestPlannedSet) {
                            skipped[index] = true
                            continue
                        }
                        if (item.time > lastVideoSec - 0.08 && item.time <= videoSec + 0.05) {
                            due.add(index to item)
                        }
                    }
                    if (due.isNotEmpty()) {
                        // 同一帧到期的弹幕高赞优先，逐条检查轨道实际占用情况，宁可不显示也不重叠
                        due.sortWith(
                            compareByDescending<Pair<Int, DanmakuItem>> { it.second.likes }
                                .thenBy { it.second.time }
                                .thenBy { it.first }
                        )
                        for ((index, item) in due) {
                            val width = danmakuRenderWidthDp(item, latestFontSizeSp, fontScale)
                            var chosen = -1
                            var bestFree = Double.NEGATIVE_INFINITY
                            for (k in 0 until rows) {
                                if (lastSpawnClock[k] == Double.NEGATIVE_INFINITY) {
                                    chosen = k
                                    break
                                }
                                val elapsed = playClockSec - lastSpawnClock[k]
                                val required = ((lastSpawnWidth[k] + 12f) / latestSpeedDpPerSec).toDouble()
                                if (elapsed >= required && elapsed - required > bestFree) {
                                    bestFree = elapsed - required
                                    chosen = k
                                }
                            }
                            if (chosen >= 0) {
                                spawnClock[index] = playClockSec
                                spawnDistanceDp[index] = playDistanceDp
                                spawnTrack[index] = chosen
                                lastSpawnClock[chosen] = playClockSec
                                lastSpawnWidth[chosen] = width
                            } else {
                                skipped[index] = true
                            }
                        }
                    }
                }
                lastVideoSec = videoSec
            }
        }

        val distanceNow = playDistanceDp
        spawnDistanceDp.entries.toList().forEach { (index, spawnDistance) ->
            val item = items.getOrNull(index) ?: return@forEach
            val track = spawnTrack[index] ?: return@forEach
            val textWidthDp = danmakuRenderWidthDp(item, fontSizeSp, fontScale)
            val x = screenWidthDp - (distanceNow - spawnDistance)
            if (x < -(textWidthDp + 40f)) return@forEach
            Text(
                text = buildAnnotatedString {
                    append(item.text)
                    if (item.likes > 0) {
                        withStyle(
                            SpanStyle(
                                fontSize = (fontSizeSp * 0.65f).sp,
                                baselineShift = BaselineShift.Superscript,
                                fontWeight = FontWeight.Bold
                            )
                        ) {
                            append(" +${item.likes}")
                        }
                    }
                },
                color = danmakuColorByLikes(item.likes),
                fontSize = fontSizeSp.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                style = TextStyle(
                    shadow = Shadow(Color.Black, Offset(1f, 1f), 2f)
                ),
                modifier = Modifier.offset(x = x.dp, y = (track * rowHeightDp + 4f).dp)
            )
        }
    }
}

@Composable
private fun PlayerCommentsSidebar(
    modifier: Modifier = Modifier,
    comments: List<CommentItem>,
    total: Int,
    loading: Boolean,
    error: String?,
    hasMore: Boolean,
    replyStates: Map<String, ReplyState>,
    focusRequesters: MutableMap<String, FocusRequester>,
    focusRequestTick: Int,
    replyBackTick: Int = 0,
    onSidebarFocusChanged: (Boolean) -> Unit,
    onReplyFocusChanged: (Boolean) -> Unit = {},
    onToggleReplies: (CommentItem) -> Unit,
    onLoadMoreReplies: (CommentItem) -> Unit,
    onLoadMore: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focusedIndex by remember { mutableStateOf(-1) }
    var lastFocusTick by remember { mutableStateOf(0) }
    val replyFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var focusedReplyKey by remember { mutableStateOf<String?>(null) }
    var focusedReplyParentId by remember { mutableStateOf<String?>(null) }
    var focusedReplyIndex by remember { mutableIntStateOf(-1) }
    var pendingReplyFocusCommentId by remember { mutableStateOf<String?>(null) }
    var pendingExpandScrollIndex by remember { mutableIntStateOf(-1) }
    var pendingExpandScrollOffset by remember { mutableIntStateOf(0) }

    fun clearReplyFocusState() {
        focusedReplyKey = null
        focusedReplyParentId = null
        focusedReplyIndex = -1
        onReplyFocusChanged(false)
    }

    fun focusReply(parentId: String, reply: CommentItem, replyIndex: Int): Boolean {
        val key = replyFocusKey(parentId, reply, replyIndex)
        val requester = replyFocusRequesters.getOrPut(key) { FocusRequester() }
        return runCatching { requester.requestFocus() }.getOrDefault(false)
    }

    fun focusItem(targetIndex: Int) {
        if (comments.isEmpty()) return
        val index = targetIndex.coerceIn(0, comments.lastIndex)
        val comment = comments[index]
        val requester = focusRequesters.getOrPut(comment.commentId) { FocusRequester() }
        val immediate = runCatching { requester.requestFocus() }.getOrDefault(false)
        if (immediate) {
            focusedIndex = index
            if (index >= comments.size - 2 && hasMore && !loading) onLoadMore()
            return
        }
        scope.launch {
            runCatching { listState.scrollToItem(index) }
            delay(70)
            runCatching { requester.requestFocus() }
            focusedIndex = index
            if (index >= comments.size - 2 && hasMore && !loading) onLoadMore()
        }
    }

    LaunchedEffect(comments.size, loading, focusRequestTick) {
        if (comments.isEmpty() || loading) return@LaunchedEffect
        if (focusedIndex >= 0 && lastFocusTick == focusRequestTick) return@LaunchedEffect
        lastFocusTick = focusRequestTick
        delay(100)
        focusItem(0)
    }

    // 展开回复后焦点移到第一条回复；不主动调用 scrollToItem，尽量保持父评论不自动滚动
    val pendingReplyState = pendingReplyFocusCommentId?.let { replyStates[it] }
    LaunchedEffect(pendingReplyFocusCommentId, pendingReplyState) {
        val parentId = pendingReplyFocusCommentId ?: return@LaunchedEffect
        val state = pendingReplyState ?: return@LaunchedEffect
        if (!state.open) {
            pendingReplyFocusCommentId = null
            return@LaunchedEffect
        }
        val firstReply = state.items.firstOrNull()
        if (firstReply == null) {
            if (!state.loading) pendingReplyFocusCommentId = null
            return@LaunchedEffect
        }
        pendingReplyFocusCommentId = null
        val keepIndex = pendingExpandScrollIndex
        val keepOffset = pendingExpandScrollOffset
        pendingExpandScrollIndex = -1
        pendingExpandScrollOffset = 0
        for (attempt in 0 until 10) {
            if (focusReply(parentId, firstReply, 0)) break
            delay(50)
        }
        // 展开回复后焦点移到第一条回复，但保持列表滚动位置不变，只让父评论向下展开
        if (keepIndex >= 0) {
            delay(40)
            runCatching { listState.scrollToItem(keepIndex, keepOffset) }
            delay(40)
            if (listState.firstVisibleItemIndex != keepIndex ||
                listState.firstVisibleItemScrollOffset != keepOffset) {
                runCatching { listState.scrollToItem(keepIndex, keepOffset) }
            }
        }
    }

    // 返回键：从回复返回父评论
    LaunchedEffect(replyBackTick) {
        if (replyBackTick == 0) return@LaunchedEffect
        if (comments.isEmpty()) return@LaunchedEffect
        val index = focusedIndex.coerceIn(0, comments.lastIndex)
        clearReplyFocusState()
        focusItem(index)
    }

    Column(
        modifier = modifier
            .width(430.dp)
            .fillMaxHeight()
            .padding(top = 14.dp, bottom = 14.dp, end = 10.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xF214161D))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
            .onFocusChanged { onSidebarFocusChanged(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionUp -> {
                        if (comments.isEmpty()) return@onPreviewKeyEvent true
                        val replyParentId = focusedReplyParentId
                        if (focusedReplyKey != null && replyParentId != null) {
                            val state = replyStates[replyParentId]
                            val prevIndex = focusedReplyIndex - 1
                            val prevReply = state?.items?.getOrNull(prevIndex)
                            if (prevReply != null) {
                                focusReply(replyParentId, prevReply, prevIndex)
                            } else {
                                clearReplyFocusState()
                                focusItem(focusedIndex.coerceAtLeast(0))
                            }
                        } else {
                            focusItem(if (focusedIndex <= 0) 0 else focusedIndex - 1)
                        }
                        true
                    }
                    Key.DirectionDown -> {
                        if (comments.isEmpty()) return@onPreviewKeyEvent true
                        val replyParentId = focusedReplyParentId
                        if (focusedReplyKey != null && replyParentId != null) {
                            val state = replyStates[replyParentId]
                            val nextIndex = focusedReplyIndex + 1
                            val nextReply = state?.items?.getOrNull(nextIndex)
                            if (nextReply != null) {
                                focusReply(replyParentId, nextReply, nextIndex)
                            } else if (focusedIndex < comments.lastIndex) {
                                clearReplyFocusState()
                                focusItem(focusedIndex + 1)
                            } else if (hasMore && !loading) {
                                onLoadMore()
                            }
                        } else if (focusedIndex < 0) {
                            focusItem(0)
                        } else if (focusedIndex >= comments.lastIndex) {
                            if (hasMore && !loading) onLoadMore()
                        } else {
                            focusItem(focusedIndex + 1)
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (total > 0) "评论 (${formatCount(total.toLong())})" else "无评论",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        when {
            loading && comments.isEmpty() -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("正在加载评论…", color = TextSub, fontSize = 19.sp)
                }
            }
            error != null && comments.isEmpty() -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(error, color = Color(0xFFFF98A9), fontSize = 19.sp)
                }
            }
            comments.isEmpty() -> {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("无评论", color = TextSub, fontSize = 19.sp)
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(comments, key = { _, comment -> comment.commentId }) { index, comment ->
                        val fr = focusRequesters.getOrPut(comment.commentId) { FocusRequester() }
                        val replyState = replyStates[comment.commentId]
                        PlayerCommentCard(
                            comment = comment,
                            replyState = replyState,
                            focusRequester = fr,
                            replyFocusRequesters = replyFocusRequesters,
                            onFocused = {
                                focusedIndex = index
                                clearReplyFocusState()
                            },
                            onReplyFocused = { replyKey, replyIndex ->
                                focusedIndex = index
                                focusedReplyKey = replyKey
                                focusedReplyParentId = comment.commentId
                                focusedReplyIndex = replyIndex
                                onReplyFocusChanged(true)
                            },
                            onToggleReplies = {
                                val willOpen = replyState?.open != true
                                if (willOpen) {
                                    pendingExpandScrollIndex = listState.firstVisibleItemIndex
                                    pendingExpandScrollOffset = listState.firstVisibleItemScrollOffset
                                } else {
                                    pendingExpandScrollIndex = -1
                                    pendingExpandScrollOffset = 0
                                }
                                pendingReplyFocusCommentId = if (willOpen) comment.commentId else null
                                if (!willOpen) clearReplyFocusState()
                                onToggleReplies(comment)
                            }
                        )
                    }
                    if (loading && comments.isNotEmpty()) {
                        item(key = "loading_more_comments") {
                            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text("正在加载更多评论…", color = TextSub, fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun replyFocusKey(parentId: String, reply: CommentItem, index: Int): String =
    "$parentId:${reply.commentId.ifBlank { "r$index" }}"

@Composable
private fun CommentAiBadge() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xFF2C6BED))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("AI", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun CommentImagesGrid(
    images: List<CommentImage>,
    maxCount: Int,
    cellSize: androidx.compose.ui.unit.Dp,
    contentDescription: String
) {
    val rows = images.filter { it.url.isNotBlank() }.take(maxCount).chunked(3)
    if (rows.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { rowImages ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowImages.forEach { image ->
                    AsyncImage(
                        model = image.url,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(cellSize)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF222530))
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentAvatar(
    url: String,
    name: String,
    size: androidx.compose.ui.unit.Dp = 26.dp,
    fontSize: androidx.compose.ui.unit.TextUnit = 16.sp
) {
    if (url.isNotBlank()) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(50))
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(50))
                .background(AppBgSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(name.take(1).ifBlank { "红" }, color = TextSub, fontSize = fontSize)
        }
    }
}

@Composable
private fun CommentPreviewReplies(previews: List<CommentItem>) {
    if (previews.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        previews.take(2).forEach { preview ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0x1A7FB2FF))
                    .border(1.dp, Color(0x337FB2FF), RoundedCornerShape(8.dp))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                CommentAvatar(preview.avatar, preview.author, size = 24.dp, fontSize = 15.sp)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            preview.author.ifBlank { "红果用户" },
                            color = Color(0xFF9CC4FF),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (preview.isAiBot) CommentAiBadge()
                        Text(formatCommentDate(preview.createdAt), color = TextDim, fontSize = 14.sp)
                    }
                    if (preview.content.isNotBlank()) {
                        CommentRichText(preview.content, fontSize = 17.sp, lineHeight = 24.sp)
                    }
                    if (preview.images.isNotEmpty()) {
                        CommentImagesGrid(preview.images, maxCount = 4, cellSize = 84.dp, contentDescription = "回复图片")
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentLikeHeart(liked: Boolean, iconSize: Dp = 16.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val heart = Path().apply {
            moveTo(w * 0.50f, h * 0.86f)
            cubicTo(w * 0.10f, h * 0.58f, w * 0.06f, h * 0.34f, w * 0.22f, h * 0.20f)
            cubicTo(w * 0.34f, h * 0.10f, w * 0.46f, h * 0.16f, w * 0.50f, h * 0.28f)
            cubicTo(w * 0.54f, h * 0.16f, w * 0.66f, h * 0.10f, w * 0.78f, h * 0.20f)
            cubicTo(w * 0.94f, h * 0.34f, w * 0.90f, h * 0.58f, w * 0.50f, h * 0.86f)
            close()
        }
        if (liked) {
            drawPath(heart, Color(0xFFFF3B30))
        } else {
            drawPath(heart, Color(0xFFB8B8BE), style = Stroke(width = w * 0.075f, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun PlayerCommentCard(
    comment: CommentItem,
    replyState: ReplyState?,
    focusRequester: FocusRequester,
    replyFocusRequesters: MutableMap<String, FocusRequester>,
    onFocused: () -> Unit,
    onReplyFocused: (String, Int) -> Unit,
    onToggleReplies: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hasReplies = comment.replyCount > 0 || comment.previewReplies.isNotEmpty() || !replyState?.items.isNullOrEmpty()
    val replyTotal = maxOf(
        comment.replyCount,
        comment.previewReplies.size,
        replyState?.items?.size ?: 0
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) CardBgHover else Color(0xCC1B1D27))
            .border(
                width = if (focused) 2.5.dp else 1.dp,
                color = if (focused) Color.White else Color(0x22FFFFFF),
                shape = RoundedCornerShape(10.dp)
            )
    ) {
        // 父评论本身作为独立焦点目标，回复列表放在它外面，避免嵌套焦点导致返回父评论失败
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = { if (hasReplies) onToggleReplies() }
                )
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CommentAvatar(comment.avatar, comment.author)
                Text(comment.author, color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (comment.isAiBot) CommentAiBadge()
                Text(formatCommentDate(comment.createdAt), color = TextDim, fontSize = 15.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CommentLikeHeart(comment.liked, 16.dp)
                    Text(
                        if (comment.likes > 0) formatCount(comment.likes.toLong()) else "点赞",
                        color = if (comment.liked) Color(0xFFFF3B30) else TextDim,
                        fontSize = 15.sp
                    )
                }
            }
            if (comment.content.isNotBlank()) {
                CommentRichText(comment.content, fontSize = 18.sp, lineHeight = 26.sp)
            }
            if (comment.images.isNotEmpty()) {
                CommentImagesGrid(comment.images, maxCount = 9, cellSize = 116.dp, contentDescription = "评论图片")
            }
            if (hasReplies) {
                Text(
                    text = when {
                        replyState?.open == true -> "收起回复"
                        replyState?.loading == true -> "正在加载回复…"
                        else -> "查看 ${replyTotal} 条回复"
                    },
                    color = Color(0xFF7FB2FF),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            // 官方评论列表会内嵌 AI 自动回复（如小果），未展开回复时直接显示，不用展开翻找
            if (replyState?.open != true) {
                CommentPreviewReplies(comment.previewReplies)
            }
        }
        if (replyState?.open == true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (replyState.loading) {
                    Text("正在加载回复…", color = TextSub, fontSize = 16.sp)
                }
                replyState.items.forEachIndexed { replyIndex, reply ->
                    val replyKey = replyFocusKey(comment.commentId, reply, replyIndex)
                    val replyFr = replyFocusRequesters.getOrPut(replyKey) { FocusRequester() }
                    var replyFocused by remember(replyKey) { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    replyFocused -> Color(0x22FFFFFF)
                                    reply.isAiBot -> Color(0x1A7FB2FF)
                                    else -> Color.Transparent
                                }
                            )
                            .border(
                                width = if (replyFocused) 2.dp else if (reply.isAiBot) 1.dp else 0.dp,
                                color = when {
                                    replyFocused -> Color.White
                                    reply.isAiBot -> Color(0x337FB2FF)
                                    else -> Color.Transparent
                                },
                                shape = RoundedCornerShape(8.dp)
                            )
                            .focusRequester(replyFr)
                            .onFocusChanged { state ->
                                replyFocused = state.isFocused
                                if (state.isFocused) onReplyFocused(replyKey, replyIndex)
                            }
                            .focusable()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            CommentAvatar(reply.avatar, reply.author, size = 24.dp, fontSize = 15.sp)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        reply.author,
                                        color = if (reply.isAiBot) Color(0xFF9CC4FF) else TextSub,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    if (reply.isAiBot) CommentAiBadge()
                                    Text(formatCommentDate(reply.createdAt), color = TextDim, fontSize = 14.sp)
                                }
                                val replyText = if (reply.replyToUser.isNotBlank()) {
                                    "回复 @${reply.replyToUser}：${reply.content}"
                                } else {
                                    reply.content
                                }
                                if (replyText.isNotBlank()) {
                                    CommentRichText(replyText, fontSize = 17.sp, lineHeight = 24.sp)
                                }
                                if (reply.images.isNotEmpty()) {
                                    CommentImagesGrid(reply.images, maxCount = 9, cellSize = 92.dp, contentDescription = "回复图片")
                                }
                            }
                        }
                    }
                }
                if (replyState.hasMore) {
                    Text("还有更多回复", color = TextDim, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun PlayerRelatedSidebar(
    modifier: Modifier = Modifier,
    items: List<RelatedSeason>,
    currentSeriesId: String,
    loading: Boolean,
    error: String?,
    reservedSeriesIds: Set<String>,
    reservationBusyId: String,
    focusRequesters: MutableMap<String, FocusRequester>,
    focusRequestTick: Int,
    onSidebarFocusChanged: (Boolean) -> Unit,
    onOpen: (RelatedSeason) -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focusedIndex by remember { mutableStateOf(-1) }
    var lastFocusTick by remember { mutableStateOf(0) }

    fun focusItem(targetIndex: Int) {
        if (items.isEmpty()) return
        val index = targetIndex.coerceIn(0, items.lastIndex)
        val item = items[index]
        val requester = focusRequesters.getOrPut(item.seriesId) { FocusRequester() }
        if (runCatching { requester.requestFocus() }.isSuccess) {
            focusedIndex = index
            return
        }
        scope.launch {
            runCatching { listState.scrollToItem(index) }
            delay(70)
            runCatching { requester.requestFocus() }
            focusedIndex = index
        }
    }

    LaunchedEffect(items.size, loading, focusRequestTick) {
        if (items.isEmpty() || loading) return@LaunchedEffect
        if (focusedIndex >= 0 && lastFocusTick == focusRequestTick) return@LaunchedEffect
        lastFocusTick = focusRequestTick
        delay(100)
        focusItem(0)
    }

    Column(
        modifier = modifier
            .width(430.dp)
            .fillMaxHeight()
            .padding(top = 14.dp, bottom = 14.dp, end = 10.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xF214161D))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(24.dp))
            .onFocusChanged { onSidebarFocusChanged(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft, Key.DirectionRight -> true
                    Key.DirectionUp -> {
                        if (items.isEmpty()) return@onPreviewKeyEvent true
                        focusItem(if (focusedIndex <= 0) 0 else focusedIndex - 1)
                        true
                    }
                    Key.DirectionDown -> {
                        if (items.isEmpty()) return@onPreviewKeyEvent true
                        if (focusedIndex < 0) focusItem(0) else focusItem(focusedIndex + 1)
                        true
                    }
                    else -> false
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "相关剧集",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (loading) {
            Text(
                "正在加载相关剧集…",
                color = TextSub,
                fontSize = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (error != null) {
            Text(
                error,
                color = Color(0xFFFF98A9),
                fontSize = 16.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (items.isEmpty() && !loading) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("暂无相关剧集", color = TextSub, fontSize = 19.sp)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(items, key = { _, item -> item.seriesId }) { index, item ->
                    val fr = focusRequesters.getOrPut(item.seriesId) { FocusRequester() }
                    PlayerRelatedCard(
                        item = item,
                        isSelf = item.seriesId == currentSeriesId,
                        reserved = item.seriesId in reservedSeriesIds,
                        reservationBusy = reservationBusyId == item.seriesId,
                        focusRequester = fr,
                        onFocused = { focusedIndex = index },
                        onClick = { onOpen(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerRelatedCard(
    item: RelatedSeason,
    isSelf: Boolean,
    reserved: Boolean,
    reservationBusy: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val clickable = !isSelf && item.seriesId.isNotBlank()
    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) CardBgHover else Color(0xCC1B1D27))
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else Color(0x22FFFFFF),
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = { if (clickable) onClick() }
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AsyncImage(
                model = item.cover,
                contentDescription = item.title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .width(58.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF222530))
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = if (item.upcoming) 84.dp else 0.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.title,
                    color = TextMain,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = when {
                    isSelf -> "当前播放 · 共 ${item.episodeCount} 集"
                    item.upcoming && item.seasonLabel.isNotBlank() -> "${item.seasonLabel} · 未上线"
                    item.upcoming -> "未上线"
                    item.seasonLabel.isNotBlank() -> "${item.seasonLabel} · 共 ${item.episodeCount} 集"
                    else -> "共 ${item.episodeCount} 集"
                }
                Text(subtitle, color = TextSub, fontSize = 16.sp)
            }
        }
        if (item.upcoming) {
            val label = when {
                reservationBusy -> "处理中..."
                reserved -> "已预约"
                else -> "预约"
            }
            Text(
                text = label,
                color = if (reserved) Color.White else Color(0xFFFFD0D8),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (reserved) Accent else Color(0x33FFFFFF))
                    .border(
                        1.dp,
                        if (reserved) Color(0x66FFFFFF) else Color(0x44FFFFFF),
                        RoundedCornerShape(999.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

/**
 * 播放中预取后续集（对齐网页端 maybePrefetchNextMedia / 接近片尾预取下一集）。
 * 播放页与主页自动播放画布共用。
 */
@Composable
internal fun PrefetchNextEpisodesEffect(
    exoPlayer: ExoPlayer,
    detail: SeriesDetail?,
    currentEpisodeIndex: Int,
    quality: String = "auto"
) {
    val prefetchedVids = remember { mutableSetOf<String>() }
    LaunchedEffect(detail?.seriesId, currentEpisodeIndex) {
        val detailNow = detail ?: return@LaunchedEffect
        val configured = ApiClient.getPrefetchNext()
        val count = if (configured in 1..6) configured else 2
        var lastNearEndAt = 0L
        while (isActive) {
            delay(1000)
            if (!exoPlayer.isPlaying) continue
            val position = exoPlayer.currentPosition.coerceAtLeast(0L)
            val duration = exoPlayer.duration.takeIf { it > 0L } ?: 0L
            val remaining = if (duration > 0L) (duration - position) / 1000.0 else Double.POSITIVE_INFINITY
            val shouldPrefetch = position >= 2000L || (remaining > 0 && remaining <= 45.0)
            if (!shouldPrefetch) continue
            for (offset in 1..count) {
                val next = detailNow.episodes.firstOrNull { it.index == currentEpisodeIndex + offset } ?: continue
                val vid = next.vid
                if (vid.isBlank()) continue
                val key = "${detailNow.seriesId}:$vid"
                if (!prefetchedVids.add(key)) continue
                val ok = runCatching { ApiClient.prefetchMedia(vid, quality) }.isSuccess
                if (!ok) prefetchedVids.remove(key)
            }
            if (remaining > 0 && remaining <= 45.0 && System.currentTimeMillis() - lastNearEndAt >= 20_000L) {
                val next = detailNow.episodes.firstOrNull { it.index == currentEpisodeIndex + 1 }
                if (next?.vid?.isNotBlank() == true) {
                    lastNearEndAt = System.currentTimeMillis()
                    runCatching { ApiClient.prefetchEpisode(next.vid, quality) }
                }
            }
        }
    }
}
