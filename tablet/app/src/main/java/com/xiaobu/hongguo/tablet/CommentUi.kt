package com.xiaobu.hongguo.tablet

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import com.hongguotv.core.AppCommentPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    "赞赞" to "👍", "棒" to "👍", "厉害" to "👍", "鼓掌鼓掌" to "👏",
    "什么" to "😮", "撇嘴" to "😒", "做鬼脸" to "😝", "翻白眼" to "🙄", "震惊" to "😲",
    "舔屏" to "😋", "恐惧" to "😨", "抓狂" to "😫", "敬礼" to "🫡", "石化" to "😶",
    "KISS" to "😘", "懂了" to "🤔", "探究" to "🧐", "重拳出击" to "👊", "盯" to "👀",
    "你细品" to "🤨", "赶稿中" to "✍️", "注意" to "❗", "饱了" to "😪", "码住" to "🔖",
    "学会了" to "📝", "顶帖" to "🔝", "求爆更" to "🔥", "求关注" to "➕"
)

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

private fun commentEmojiFallback(key: String): String? = COMMENT_EMOJI_MAP[key] ?: COMMENT_EMOJI_MAP[key.lowercase()]
private fun commentEmojiOfficialId(key: String): Int? =
    COMMENT_OFFICIAL_EMOJI_IDS[key] ?: COMMENT_OFFICIAL_EMOJI_IDS[key.uppercase()]

private const val COMMENT_EMOJI_RECENT_PREFS = "hongguo_phone_comment_emoji_recent_v1"
private val DEFAULT_RECENT_EMOJIS = COMMENT_OFFICIAL_EMOJI_IDS.keys.take(7)

private fun loadRecentEmojis(context: android.content.Context): List<String> {
    val saved = context.getSharedPreferences(COMMENT_EMOJI_RECENT_PREFS, android.content.Context.MODE_PRIVATE)
        .getString("keys", "").orEmpty()
        .split(',').map { it.trim() }.filter { it.isNotBlank() && COMMENT_OFFICIAL_EMOJI_IDS.containsKey(it) }
    val out = saved.toMutableList()
    for (key in DEFAULT_RECENT_EMOJIS) {
        if (out.size >= 7) break
        if (key !in out) out.add(key)
    }
    return out.take(7)
}

private fun recordRecentEmoji(context: android.content.Context, key: String): List<String> {
    val out = loadRecentEmojis(context).toMutableList()
    out.remove(key)
    out.add(0, key)
    val result = out.take(7)
    context.getSharedPreferences(COMMENT_EMOJI_RECENT_PREFS, android.content.Context.MODE_PRIVATE)
        .edit().putString("keys", result.joinToString(",")).apply()
    return result
}

@Composable
private fun CommentEmojiImage(key: String, size: androidx.compose.ui.unit.Dp = 34.dp) {
    val id = commentEmojiOfficialId(key)
    if (id != null) {
        AsyncImage(
            model = "${COMMENT_OFFICIAL_EMOJI_BASE}${id}.png",
            contentDescription = key,
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size)
        )
    } else {
        Text(commentEmojiFallback(key) ?: key, color = Color.White, fontSize = 22.sp)
    }
}

/** 输入框里把 [表情名] 显示成真实表情，底层保存的仍是官方协议需要的 [表情名]。 */
private class CommentEmojiVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val orig = text.text
        val sb = StringBuilder()
        val o2t = IntArray(orig.length + 1)
        val t2o = mutableListOf<Int>()
        var i = 0
        while (i < orig.length) {
            o2t[i] = sb.length
            val match = COMMENT_EMOJI_REGEX.find(orig, i)
            if (match != null && match.range.first == i) {
                val key = match.groupValues[1]
                val emoji = commentEmojiFallback(key)
                if (emoji != null) {
                    val startT = sb.length
                    sb.append(emoji)
                    for (k in startT until sb.length) t2o.add(i)
                    val endOrig = match.range.last + 1
                    for (k in i..minOf(endOrig, orig.length)) o2t[k] = sb.length
                    i = endOrig
                    continue
                }
            }
            val t = sb.length
            sb.append(orig[i])
            if (t2o.size <= t) t2o.add(i) else t2o[t] = i
            i++
        }
        o2t[orig.length] = sb.length
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = o2t[offset.coerceIn(0, orig.length)]
            override fun transformedToOriginal(offset: Int): Int =
                if (t2o.isEmpty()) 0 else t2o[offset.coerceIn(0, t2o.size - 1)]
        }
        return TransformedText(AnnotatedString(sb.toString()), mapping)
    }
}

@Composable
fun CommentRichText(
    text: String,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    color: Color = Color.White,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
) {
    if (text.isEmpty()) return
    val inlineContent = mutableMapOf<String, InlineTextContent>()
    val emojiSize = (fontSize.value * 1.16f).sp
    var emojiIndex = 0
    val mentionRegex = Regex("@[^@\\s]{1,24}")
    fun androidx.compose.ui.text.AnnotatedString.Builder.appendPlain(raw: String) {
        var p = 0
        for (m in mentionRegex.findAll(raw)) {
            if (m.range.first > p) append(raw.substring(p, m.range.first))
            withStyle(SpanStyle(color = androidx.compose.ui.graphics.Color(0xFFFF6B6B), fontWeight = FontWeight.SemiBold)) {
                append(m.value)
            }
            p = m.range.last + 1
        }
        if (p < raw.length) append(raw.substring(p))
    }
    val annotated = buildAnnotatedString {
        var last = 0
        for (match in COMMENT_EMOJI_REGEX.findAll(text)) {
            val key = match.groupValues[1]
            val officialId = commentEmojiOfficialId(key)
            val fallback = commentEmojiFallback(key)
            if (officialId == null && fallback == null) continue
            if (match.range.first > last) appendPlain(text.substring(last, match.range.first))
            if (officialId != null) {
                val id = "hg_emoji_${emojiIndex++}"
                inlineContent[id] = InlineTextContent(
                    Placeholder(width = emojiSize, height = emojiSize, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)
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
        if (last < text.length) appendPlain(text.substring(last))
    }
    Text(
        text = annotated,
        inlineContent = inlineContent,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

private data class CommentReplyUi(
    val id: String,
    val userId: String,
    val author: String,
    val avatar: String,
    val content: String,
    val images: List<String>,
    val createdMs: Long,
    val isAiBot: Boolean,
    val likes: Long = 0L,
    val liked: Boolean = false,
    val serviceId: Int = 0,
)

private data class CommentUi(
    val id: String,
    val userId: String,
    val author: String,
    val avatar: String,
    val content: String,
    val images: List<String>,
    val createdMs: Long,
    val likes: Long,
    val replyCount: Long,
    val isAiBot: Boolean,
    val previews: List<CommentReplyUi>,
    val liked: Boolean = false,
    val lastReplyMs: Long = 0L,
    val serviceId: Int = 0,
)

private fun parseImagesFrom(obj: JSONObject): List<String> {
    val arr = obj.optJSONArray("images") ?: return emptyList()
    val list = mutableListOf<String>()
    for (i in 0 until arr.length()) {
        val url = arr.optJSONObject(i)?.optString("url").orEmpty()
        if (url.isNotBlank()) list.add(url)
    }
    return list
}

private fun parseReplyUi(obj: JSONObject): CommentReplyUi = CommentReplyUi(
    id = obj.optString("id"),
    userId = obj.optString("userId"),
    author = obj.optString("author").ifBlank { "观众" },
    avatar = obj.optString("avatar"),
    content = obj.optString("content"),
    images = parseImagesFrom(obj),
    createdMs = obj.optLong("created", 0L),
    isAiBot = obj.optBoolean("isAiBot", false),
    likes = obj.optLong("likes", 0L),
    liked = obj.optBoolean("liked", false),
    serviceId = obj.optInt("serviceId", 0),
)

private fun parseCommentUi(obj: JSONObject): CommentUi {
    val previews = mutableListOf<CommentReplyUi>()
    obj.optJSONArray("previewReplies")?.let { arr ->
        for (i in 0 until minOf(arr.length(), 3)) {
            arr.optJSONObject(i)?.let { previews.add(parseReplyUi(it)) }
        }
    }
    return CommentUi(
        id = obj.optString("id"),
        userId = obj.optString("userId"),
        author = obj.optString("author").ifBlank { "观众" },
        avatar = obj.optString("avatar"),
        content = obj.optString("content"),
        images = parseImagesFrom(obj),
        createdMs = obj.optLong("created", 0L),
        likes = obj.optLong("likes", 0L),
        replyCount = obj.optLong("replyCount", 0L),
        isAiBot = obj.optBoolean("isAiBot", false),
        previews = previews,
        liked = obj.optBoolean("liked", false),
        lastReplyMs = obj.optLong("lastReplyMs", 0L),
        serviceId = obj.optInt("serviceId", 0),
    )
}

fun formatCommentDate(ms: Long): String {
    if (ms <= 0L) return ""
    val now = System.currentTimeMillis()
    val diff = (now - ms).coerceAtLeast(0L)
    when {
        diff < 60_000L -> return "刚刚"
        diff < 3_600_000L -> return "${diff / 60_000L}分钟前"
        diff < 86_400_000L -> return "${diff / 3_600_000L}小时前"
        diff < 172_800_000L -> return "一天前"
        diff < 259_200_000L -> return "两天前"
    }
    val oneYearAgo = java.util.Calendar.getInstance().apply {
        timeInMillis = now
        add(java.util.Calendar.YEAR, -1)
    }.timeInMillis
    return runCatching {
        val pattern = if (ms >= oneYearAgo) "MM-dd" else "yyyy-MM-dd HH:mm"
        java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault()).format(java.util.Date(ms))
    }.getOrDefault("")
}

fun formatLikeCount(count: Long): String {
    if (count <= 999L) return count.toString()
    fun compact(value: Double, suffix: String): String {
        val truncated = kotlin.math.floor(value * 10.0) / 10.0
        return String.format(java.util.Locale.US, "%.1f%s", truncated, suffix)
    }
    return if (count < 1_000_000L) compact(count / 1000.0, "K")
    else compact(count / 1_000_000.0, "M")
}

private object CommentEmojiBitmapStore {
    private val cache = mutableMapOf<Int, Bitmap>()

    fun get(id: Int): Bitmap? = synchronized(cache) { cache[id] }

    fun put(id: Int, bitmap: Bitmap) {
        synchronized(cache) { cache[id] = bitmap }
    }

    suspend fun load(context: android.content.Context, id: Int): Bitmap? {
        get(id)?.let { return it }
        val bitmap =
            runCatching {
                val conn =
                    (java.net.URL("${COMMENT_OFFICIAL_EMOJI_BASE}${id}.png").openConnection() as
                        java.net.HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                        setRequestProperty("User-Agent", "Mozilla/5.0")
                    }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        if (bitmap != null) put(id, bitmap)
        return bitmap
    }
}

private class CommentEmojiSpan(
    private val key: String,
    private val sizePx: Int,
) : ReplacementSpan() {
    override fun getSize(
        paint: Paint,
        text: CharSequence?,
        start: Int,
        end: Int,
        fm: Paint.FontMetricsInt?,
    ): Int {
        if (fm != null) {
            val metrics = paint.fontMetricsInt
            fm.top = metrics.top
            fm.ascent = metrics.ascent
            fm.descent = metrics.descent
            fm.bottom = metrics.bottom
            fm.leading = metrics.leading
        }
        return sizePx
    }

    override fun draw(
        canvas: AndroidCanvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val bitmap = commentEmojiOfficialId(key)?.let { CommentEmojiBitmapStore.get(it) }
        if (bitmap != null) {
            val fm = paint.fontMetrics
            val centerY = y + (fm.ascent + fm.descent) / 2f
            val half = sizePx / 2f
            canvas.drawBitmap(bitmap, null, RectF(x, centerY - half, x + sizePx, centerY + half), null)
        }
    }
}

private fun applyCommentEmojiSpans(editText: EditText, sizePx: Int) {
    val editable = editText.text ?: return
    editable.getSpans(0, editable.length, CommentEmojiSpan::class.java).forEach { editable.removeSpan(it) }
    val raw = editable.toString()
    for (match in COMMENT_EMOJI_REGEX.findAll(raw)) {
        val key = match.groupValues[1]
        if (commentEmojiOfficialId(key) == null && commentEmojiFallback(key) == null) continue
        val start = match.range.first
        val end = match.range.last + 1
        if (start < 0 || end > editable.length) continue
        editable.setSpan(CommentEmojiSpan(key, sizePx), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

private fun queryImageName(context: android.content.Context, uri: Uri): String {
    var name = ""
    runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) name = cursor.getString(0).orEmpty()
            }
    }
    if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/').orEmpty()
    return name.ifBlank { "图片" }
}

@Composable
private fun CommentEmojiInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
    onView: (EditText) -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val emojiSizePx = with(density) { 20.sp.roundToPx() }
    val latestOnChange = rememberUpdatedState(onValueChange)
    val latestOnFocus = rememberUpdatedState(onFocusChanged)
    val lastValue = remember { arrayOf("") }
    var version by remember { mutableStateOf(0) }

    LaunchedEffect(value) {
        val ids =
            COMMENT_EMOJI_REGEX.findAll(value)
                .mapNotNull { commentEmojiOfficialId(it.groupValues[1]) }
                .distinct()
                .toList()
        var loadedAny = false
        for (id in ids) {
            if (CommentEmojiBitmapStore.get(id) == null) {
                val bitmap = withContext(Dispatchers.IO) { CommentEmojiBitmapStore.load(context, id) }
                if (bitmap != null) loadedAny = true
            }
        }
        if (loadedAny) version++
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            EditText(ctx).apply {
                background = null
                setPadding(0, 0, 0, 0)
                setTextColor(android.graphics.Color.WHITE)
                setHintTextColor(0xFF8A8A90.toInt())
                hint = placeholder
                textSize = 16f
                gravity = Gravity.TOP or Gravity.START
                inputType =
                    InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                setSingleLine(false)
                minLines = 2
                maxLines = 5
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                setLineSpacing(0f, 1.15f)
                if (value.isNotEmpty()) {
                    setText(value)
                    setSelection(value.length)
                    lastValue[0] = value
                }
                applyCommentEmojiSpans(this, emojiSizePx)
                addTextChangedListener(
                    object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                        override fun afterTextChanged(s: Editable?) {
                            applyCommentEmojiSpans(this@apply, emojiSizePx)
                            val now = s?.toString().orEmpty()
                            if (now != lastValue[0]) {
                                lastValue[0] = now
                                latestOnChange.value(now)
                            }
                        }
                    }
                )
                setOnFocusChangeListener { _, focused -> latestOnFocus.value(focused) }
                onView(this)
            }
        },
        update = { et ->
            if (et.hint.toString() != placeholder) et.hint = placeholder
            val current = et.text?.toString().orEmpty()
            if (current != value) {
                et.setText(value)
                et.setSelection(value.length)
                lastValue[0] = value
            }
            applyCommentEmojiSpans(et, emojiSizePx)
            et.invalidate()
            version
        }
    )
}

@Composable
private fun CommentAvatar(url: String, name: String, isAi: Boolean) {
    if (url.isNotBlank()) {
        AsyncImage(
            model = url,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF2A2E3E))
        )
    } else {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(if (isAi) Accent else Color(0xFF2A2E3E)),
            contentAlignment = Alignment.Center
        ) {
            Text(name.take(1), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CommentImagesRow(images: List<String>) {
    if (images.isEmpty()) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
        images.take(3).forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = "评论图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(78.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2A2E3E))
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommentPanel(
    player: PhonePlayer,
    modifier: Modifier = Modifier.fillMaxWidth().height(360.dp),
    seriesIdOverride: String? = null,
    vidOverride: String? = null,
    seriesLevel: Boolean = false,
    onTotalChanged: (Long) -> Unit = {},
    onComposerActiveChanged: (Boolean) -> Unit = {},
    onEmojiOpenChanged: (Boolean) -> Unit = {},
    collapseTick: Int = 0,
) {
    val seriesId = seriesIdOverride ?: player.currentSeries?.id.orEmpty()
    val vid = vidOverride ?: player.currentVid
    val context = LocalContext.current
    val rows = remember { mutableStateListOf<CommentUi>() }
    var cursor by remember { mutableStateOf("") }
    var total by remember { mutableStateOf(0L) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val expanded = remember { mutableStateListOf<String>() }
    val replies = remember { mutableStateMapOf<String, List<CommentReplyUi>>() }
    val replyLoading = remember { mutableStateMapOf<String, Boolean>() }

    var draft by remember { mutableStateOf("") }
    var commentScore by remember { mutableStateOf(0) }
    var myCommentId by remember { mutableStateOf("") }
    var hiddenCommentCount by remember { mutableStateOf(0) }
    val hiddenReplyCounts = remember { mutableStateMapOf<String, Int>() }
    var emojiOpen by remember { mutableStateOf(false) }
    var composerOpen by remember { mutableStateOf(false) }
    var replyTarget by remember { mutableStateOf<ReplyTarget?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    var inputFocused by remember { mutableStateOf(false) }
    var editTextRef by remember { mutableStateOf<EditText?>(null) }
    var focusTick by remember { mutableStateOf(0) }
    var tip by remember { mutableStateOf<String?>(null) }
    var recentEmojis by remember { mutableStateOf(loadRecentEmojis(context)) }
    data class LikeUi(val liked: Boolean, val likes: Long)
    val likeOverrides = remember { mutableStateMapOf<String, LikeUi>() }
    val likePending = remember { mutableStateMapOf<String, Boolean>() }
    fun toggleLike(
        id: String,
        baseLiked: Boolean,
        baseLikes: Long,
        targetType: Int = 1,
        serviceId: Int = 0,
    ) {
        if (id.isBlank() || likePending[id] == true) return
        if (!AccountManager.signedIn) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        val cur = likeOverrides[id] ?: LikeUi(baseLiked, baseLikes)
        val want = !cur.liked
        val optimistic = LikeUi(want, (cur.likes + if (want) 1 else -1).coerceAtLeast(0))
        likeOverrides[id] = optimistic
        likePending[id] = true
        val svc = if (serviceId > 0) serviceId else if (seriesLevel) 2 else 4
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    AccountManager.setCommentLike(seriesId, id, want, targetType, svc)
                }
            }
            println("[HGLike] id=" + id + " target=" + targetType + " svc=" + svc + " want=" + want + " result=" + result.fold({ it.toString().take(300) }, { "ERR " + it.message }))
            result.onSuccess { data ->
                val serverCount = data.optJSONObject("reply")?.optLong("digg_count", -1L) ?: -1L
                if (serverCount >= 0) likeOverrides[id] = LikeUi(want, serverCount)
            }.onFailure {
                val now = likeOverrides[id]
                if (now != null && now.liked == want) likeOverrides[id] = cur
                val msg = it.message ?: "点赞失败"
                tip = msg
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
            likePending[id] = false
        }
    }
    fun useEmoji(key: String) {
        draft = draft + "[$key]"
        recentEmojis = recordRecentEmoji(context, key)
    }
    fun focusInput() {
        focusTick++
    }
    fun collapseComposer() {
        composerOpen = false
        emojiOpen = false
        runCatching { editTextRef?.clearFocus() }
        keyboard?.hide()
    }
    fun requireLogin(): Boolean {
        if (AccountManager.signedIn) return true
        Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
        return false
    }
    fun beginReply(target: ReplyTarget) {
        if (!requireLogin()) return
        replyTarget = target
        composerOpen = true
        emojiOpen = false
        tip = null
        focusInput()
    }
    fun handleReplyClick(target: ReplyTarget) {
        if (composerOpen || emojiOpen) collapseComposer() else beginReply(target)
    }
    fun openComposer() {
        if (!requireLogin()) return
        composerOpen = true
        emojiOpen = false
        focusInput()
    }
    LaunchedEffect(collapseTick) {
        if (collapseTick > 0) collapseComposer()
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            COMMENT_OFFICIAL_EMOJI_IDS.values.forEach { id ->
                if (CommentEmojiBitmapStore.get(id) == null) CommentEmojiBitmapStore.load(context, id)
            }
        }
    }
    val imeVisible = WindowInsets.isImeVisible
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    var wasImeVisible by remember { mutableStateOf(false) }
    var shownImeBottom by remember { mutableStateOf(0) }
    LaunchedEffect(imeBottom, imeVisible) {
        if (imeBottom > shownImeBottom) shownImeBottom = imeBottom
        val hiding = shownImeBottom > 0 && (imeBottom < shownImeBottom || (wasImeVisible && !imeVisible))
        if (hiding && composerOpen && !emojiOpen) {
            // 键盘一开始收起就同步收起输入框，不等键盘动画结束
            composerOpen = false
            shownImeBottom = 0
            runCatching { editTextRef?.clearFocus() }
        }
        if (imeBottom == 0) shownImeBottom = 0
        wasImeVisible = imeVisible
    }
    LaunchedEffect(composerOpen, focusTick) {
        if (!composerOpen) return@LaunchedEffect
        val imm = context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        repeat(8) { index ->
            delay(if (index == 0) 80 else 60)
            val et = editTextRef
            if (et != null && et.isAttachedToWindow) {
                runCatching {
                    et.requestFocus()
                    et.setSelection(et.text?.length ?: 0)
                }
                et.post {
                    runCatching {
                        imm?.showSoftInput(et, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                        keyboard?.show()
                    }
                }
                if (et.isFocused) {
                    delay(60)
                    return@LaunchedEffect
                }
            }
        }
    }
    val pendingImages = remember { mutableStateListOf<PendingImage>() }
    var uploadingImage by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }

    fun activityMs(c: CommentUi): Long = maxOf(c.createdMs, c.lastReplyMs)
    fun sortRows() {
        val sorted = rows.sortedWith(
            compareByDescending<CommentUi> { activityMs(it) }
                .thenByDescending { it.createdMs }
        )
        rows.clear()
        rows.addAll(sorted)
    }

    suspend fun load(reset: Boolean) {
        if (loading || seriesId.isBlank() || vid.isBlank()) return
        loading = true
        error = null
        try {
            val useCursor = if (reset) "" else cursor
            val data = withContext(Dispatchers.IO) {
                AccountManager.readComments(seriesId, vid, useCursor, seriesLevel)
            }
            if (reset) {
                rows.clear()
                hiddenCommentCount = 0
                hiddenReplyCounts.clear()
            }
            hiddenCommentCount += data.optInt("hiddenCount", 0)
            if (reset) {
                val own = data.optJSONObject("userComment")
                if (own != null) {
                    val ui = parseCommentUi(own)
                    if (ui.id.isNotBlank()) {
                        myCommentId = ui.id
                        if ((ui.content.isNotBlank() || ui.images.isNotEmpty()) && rows.none { it.id == ui.id }) {
                            rows.add(0, ui)
                        }
                    }
                } else if (seriesLevel) {
                    myCommentId = ""
                }
            }
            val arr = data.optJSONArray("items") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val ui = parseCommentUi(o)
                if (ui.id.isNotBlank() && (ui.content.isNotBlank() || ui.images.isNotEmpty()) && rows.none { it.id == ui.id }) {
                    rows.add(ui)
                }
            }
            sortRows()
            cursor = data.optString("nextCursor")
            total = data.optLong("total", rows.size.toLong())
            hasMore = data.optBoolean("hasMore") && cursor.isNotBlank()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            error = friendlyError(e)
        } finally {
            loading = false
        }
    }

    suspend fun fetchReplies(commentId: String) {
        if (seriesId.isBlank() || commentId.isBlank()) return
        replyLoading[commentId] = true
        try {
            val data = withContext(Dispatchers.IO) {
                AccountManager.readReplies(seriesId, vid, commentId, "", seriesLevel)
            }
            val arr = data.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<CommentReplyUi>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(parseReplyUi(it)) }
            }
            replies[commentId] = list
            val rowReplyCount = rows.firstOrNull { it.id == commentId }?.replyCount ?: 0L
            val hiddenByTotal = (rowReplyCount - list.size).coerceAtLeast(0L).toInt()
            val hiddenByServerTotal = (data.optLong("total", list.size.toLong()) - list.size).coerceAtLeast(0L).toInt()
            hiddenReplyCounts[commentId] = maxOf(data.optInt("hiddenCount", 0), hiddenByTotal, hiddenByServerTotal)
            val latest = list.maxOfOrNull { it.createdMs } ?: 0L
            val idx = rows.indexOfFirst { it.id == commentId }
            if (idx >= 0 && latest > rows[idx].lastReplyMs) {
                rows[idx] = rows[idx].copy(lastReplyMs = latest)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            tip = friendlyError(e)
        } finally {
            replyLoading[commentId] = false
        }
    }

    fun toggleReplies(commentId: String) {
        if (expanded.contains(commentId)) {
            expanded.remove(commentId)
        } else {
            expanded.add(commentId)
            if (replies[commentId] == null) scope.launch { fetchReplies(commentId) }
        }
    }

    suspend fun uploadImage(uri: Uri) {
        uploadingImage = true
        tip = null
        try {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                else -> "jpg"
            }
            val file = File(context.cacheDir, "comment_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("无法读取图片")
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            val uploaded = withContext(Dispatchers.IO) { AccountManager.uploadCommentImage(file, file.name, mime) }
            val webUri = uploaded.optString("web_uri")
            if (webUri.isBlank()) throw IllegalStateException("图片上传失败")
            val imageName = queryImageName(context, uri)
            val token = "@$imageName "
            pendingImages.add(
                PendingImage(
                    localUri = uri,
                    webUri = webUri,
                    width = opts.outWidth.coerceAtLeast(1),
                    height = opts.outHeight.coerceAtLeast(1),
                    format = ext,
                    name = imageName,
                    token = token,
                )
            )
            draft = draft + token
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val message = e.message ?: "图片上传失败"
            tip = message
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        } finally {
            uploadingImage = false
        }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch { uploadImage(uri) }
    }
    fun pickImage() {
        if (uploadingImage) return
        if (pendingImages.size >= 9) {
            Toast.makeText(context, "最多添加 9 张图片", Toast.LENGTH_SHORT).show()
            return
        }
        if (!AccountManager.signedIn) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        imagePicker.launch("image/*")
    }

    fun send() {
        if (sending || uploadingImage) return
        if (!requireLogin()) return
        var rawText = draft
        pendingImages.forEach { img -> if (img.token.isNotBlank()) rawText = rawText.replace(img.token, "") }
        val text = rawText.trim()
        val images = pendingImages.filter { it.webUri.isNotBlank() }
        if (text.isBlank() && images.isEmpty()) {
            tip = "请输入内容或添加图片"
            Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
            return
        }
        if (seriesLevel && replyTarget == null) {
            if (text.isNotBlank() && text.length < 5) {
                tip = "请至少输入5个字"
                Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                return
            }
            if (commentScore !in 1..10) {
                tip = "请选择评分"
                Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                return
            }
        }
        sending = true
        tip = null
        val target = replyTarget
        val updatingCommentId = if (seriesLevel && target == null) myCommentId else ""
        scope.launch {
            val result = runCatching {
                val imagePayload = images.map { img ->
                    JSONObject()
                        .put("web_uri", img.webUri)
                        .put("web_url", img.webUri)
                        .put("url", img.webUri)
                        .put("image_name", img.name)
                        .put("width", img.width)
                        .put("height", img.height)
                        .put("format", img.format)
                }
                withContext(Dispatchers.IO) {
                    if (target != null) {
                        AccountManager.postReply(
                            seriesId = seriesId,
                            episodeId = vid,
                            text = text,
                            images = imagePayload,
                            seriesLevel = seriesLevel,
                            replyToCommentId = target.commentId,
                            replyToReplyId = target.replyId,
                            replyToUserId = target.userId,
                            parentReplyId = target.replyId,
                        )
                    } else {
                        AccountManager.postComment(
                            seriesId = seriesId,
                            episodeId = vid,
                            text = text,
                            images = imagePayload,
                            seriesLevel = seriesLevel,
                            score = if (seriesLevel) commentScore.coerceIn(1, 10) else 0,
                            commentId = if (seriesLevel && replyTarget == null) myCommentId else "",
                        )
                    }
                }
            }
            result.onSuccess { response ->
                val myName0 = AccountManager.profile?.nickname.orEmpty().ifBlank { "我" }
                val localImages = images.mapNotNull { it.localUri?.toString() ?: it.webUri.takeIf { u -> u.startsWith("http") } }
                val dataObj = response.optJSONObject("data")
                val infoObj = dataObj?.optJSONObject("comment_info") ?: dataObj?.optJSONObject("comment")
                val baseInfo = infoObj?.optJSONObject("common")?.optJSONObject("user_info")?.optJSONObject("base_info")
                    ?: infoObj?.optJSONObject("Common")?.optJSONObject("user_info")?.optJSONObject("base_info")
                val myName = baseInfo?.optString("user_name").orEmpty().ifBlank { myName0 }
                val myAvatar = baseInfo?.optString("user_avatar").orEmpty()
                    .ifBlank { baseInfo?.optString("expand_user_avatar").orEmpty() }
                    .ifBlank { AccountManager.profile?.avatar.orEmpty() }
                val newId = infoObj?.optString("comment_id").orEmpty()
                    .ifBlank { infoObj?.optString("commentId").orEmpty() }
                    .ifBlank { if (seriesLevel && myCommentId.isNotBlank()) myCommentId else "local_${System.currentTimeMillis()}" }
                val created = System.currentTimeMillis()
                if (target == null && seriesLevel) myCommentId = newId
                draft = ""
                pendingImages.clear()
                emojiOpen = false
                replyTarget = null
                commentScore = 0
                composerOpen = false
                keyboard?.hide()
                tip = if (target != null) "回复成功" else "评论成功"
                Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                if (target != null) {
                    val reply = CommentReplyUi(
                        id = newId,
                        userId = "",
                        author = myName,
                        avatar = myAvatar,
                        content = text,
                        images = localImages,
                        createdMs = created,
                        isAiBot = false,
                        likes = 0L,
                        liked = false,
                    )
                    replies[target.commentId] = listOf(reply) + replies[target.commentId].orEmpty()
                    if (!expanded.contains(target.commentId)) expanded.add(target.commentId)
                    val rowIdx = rows.indexOfFirst { it.id == target.commentId }
                    if (rowIdx >= 0) {
                        val row = rows[rowIdx]
                        rows[rowIdx] = row.copy(replyCount = row.replyCount + 1, lastReplyMs = created)
                        sortRows()
                    }
                } else {
                    val local = CommentUi(
                        id = newId,
                        userId = "",
                        author = myName,
                        avatar = myAvatar,
                        content = text,
                        images = localImages,
                        createdMs = created,
                        likes = 0L,
                        replyCount = 0L,
                        isAiBot = false,
                        previews = emptyList(),
                        liked = false,
                    )
                    // 更新已有剧评时移除旧行，避免新旧两条同时在列表出现
                    rows.removeAll { it.id == newId || (updatingCommentId.isNotBlank() && it.id == updatingCommentId) }
                    rows.add(0, local)
                    sortRows()
                    total = maxOf(total, rows.size.toLong())
                }
            }.onFailure {
                val msg = it.message ?: "发送失败"
                tip = msg
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            sending = false
        }
    }

    LaunchedEffect(total) { onTotalChanged(total) }
    LaunchedEffect(composerOpen) { onComposerActiveChanged(composerOpen) }
    LaunchedEffect(emojiOpen) { onEmojiOpenChanged(emojiOpen) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onComposerActiveChanged(false) }
    }

    LaunchedEffect(seriesId, vid, seriesLevel) {
        rows.clear()
        onTotalChanged(0L)
        replies.clear()
        expanded.clear()
        likeOverrides.clear()
        likePending.clear()
        commentScore = 0
        myCommentId = ""
        hiddenCommentCount = 0
        hiddenReplyCounts.clear()
        cursor = ""
        hasMore = false
        load(true)
    }

    val listState = rememberLazyListState()
    LaunchedEffect(listState, rows.size, hasMore, seriesId, vid) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (rows.isNotEmpty() && hasMore && !loading && last >= rows.size - 5) {
                    load(false)
                }
            }
    }

    var panelAvailPx by remember { mutableStateOf(0) }
    val availDp = with(LocalDensity.current) { panelAvailPx.toDp() }
    val emojiGridHeight = (availDp - 150.dp).coerceIn(120.dp, 354.dp)
    Column(
        modifier = modifier
            .then(if (emojiOpen) Modifier else Modifier.imePadding())
            .onSizeChanged { panelAvailPx = it.height }
    ) {
        if (rows.isEmpty() && loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(26.dp), color = Accent)
            }
        } else if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(error ?: "暂无评论", color = TextSub, fontSize = 15.sp)
            }
        } else {
            LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(rows, key = { it.id }) { row ->
                    var bodyExpanded by remember(row.id) { mutableStateOf(false) }
                    Column(
                        Modifier.fillMaxWidth().clickable {
                            handleReplyClick(ReplyTarget(row.id, "", row.userId, row.author))
                        }
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            CommentAvatar(row.avatar, row.author, row.isAiBot)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                val ml = likeOverrides[row.id]
                                val mainLiked = ml?.liked ?: row.liked
                                val mainLikes = ml?.likes ?: row.likes
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (row.isAiBot) "小果 AI" else row.author.ifBlank { "观众" },
                                        color = if (row.isAiBot) Accent else Color(0xFFB8B8BE),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Start,
                                        modifier = Modifier.weight(1f)
                                    )
                                    val mainDate = formatCommentDate(row.createdMs)
                                    if (mainDate.isNotBlank()) {
                                        Text(
                                            mainDate,
                                            color = TextDim,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Box(
                                        modifier = Modifier.width(58.dp),
                                        contentAlignment = Alignment.CenterEnd
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { toggleLike(row.id, row.liked, row.likes, 1, row.serviceId) }
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                        ) {
                                            if (mainLikes > 0) {
                                                Text(
                                                    formatLikeCount(mainLikes),
                                                    color = if (mainLiked) Color(0xFFFF3B30) else TextDim,
                                                    fontSize = 13.sp,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                                Spacer(Modifier.width(3.dp))
                                            }
                                            CommentLikeIcon(mainLiked, 18.dp)
                                        }
                                    }
                                }
                                val longText = row.content.length > 72 || row.content.count { it == '\n' } >= 3
                                if (row.content.isNotBlank()) {
                                    CommentRichText(
                                        row.content,
                                        fontSize = 16.sp,
                                        lineHeight = 22.sp,
                                        modifier = Modifier.padding(top = 2.dp),
                                        maxLines = if (longText && !bodyExpanded) 3 else Int.MAX_VALUE
                                    )
                                }
                                if (longText && !bodyExpanded) {
                                    Text(
                                        "展开",
                                        color = Color(0xFF5B9BFF),
                                        fontSize = 15.sp,
                                        modifier = Modifier.padding(top = 2.dp).clickable { bodyExpanded = true }
                                    )
                                }
                                CommentImagesRow(row.images)
                                val isExpanded = expanded.contains(row.id)
                                if (!isExpanded && row.previews.isNotEmpty()) {
                                    Spacer(Modifier.height(6.dp))
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0x22FFFFFF))
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        row.previews.forEach { reply ->
                                            val rl = likeOverrides[reply.id]
                                            ReplyRow(
                                                reply = reply,
                                                liked = rl?.liked ?: reply.liked,
                                                likes = rl?.likes ?: reply.likes,
                                                onReply = {
                                                    handleReplyClick(ReplyTarget(row.id, reply.id, reply.userId, reply.author))
                                                },
                                                onLike = { toggleLike(reply.id, reply.liked, reply.likes, 2, if (reply.serviceId > 0) reply.serviceId else row.serviceId) },
                                            )
                                        }
                                    }
                                }
                                if (isExpanded) {
                                    Spacer(Modifier.height(6.dp))
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0x22FFFFFF))
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val list = replies[row.id]
                                        if (replyLoading[row.id] == true && list == null) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                                                Spacer(Modifier.width(6.dp))
                                                Text("加载回复…", color = TextDim, fontSize = 13.sp)
                                            }
                                        } else if (list != null && list.isEmpty()) {
                                            Text("暂无回复", color = TextDim, fontSize = 13.sp)
                                        } else {
                                            list.orEmpty().forEach { reply ->
                                                val rl = likeOverrides[reply.id]
                                                ReplyRow(
                                                    reply = reply,
                                                    liked = rl?.liked ?: reply.liked,
                                                    likes = rl?.likes ?: reply.likes,
                                                    onReply = {
                                                        handleReplyClick(ReplyTarget(row.id, reply.id, reply.userId, reply.author))
                                                    },
                                                    onLike = { toggleLike(reply.id, reply.liked, reply.likes, 2, if (reply.serviceId > 0) reply.serviceId else row.serviceId) },
                                                )
                                            }
                                        }
                                        val hiddenReplies = hiddenReplyCounts[row.id] ?: 0
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                "收起回复",
                                                color = Color(0xFF5B9BFF),
                                                fontSize = 14.sp,
                                                modifier = Modifier.clickable { toggleReplies(row.id) }
                                            )
                                            if (hiddenReplies > 0) {
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "已为您隐藏不可见评论",
                                                    color = TextDim,
                                                    fontSize = 12.sp
                                                )
                                            }
                                        }
                                    }
                                }
                                val replyCount = maxOf(row.replyCount, row.previews.size.toLong())
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "回复",
                                        color = TextSub,
                                        fontSize = 14.sp,
                                        modifier = Modifier.clickable {
                                            beginReply(ReplyTarget(row.id, "", row.userId, row.author))
                                        }
                                    )
                                    if (replyCount > 0 || isExpanded) {
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            if (isExpanded) "收起回复" else "展开 $replyCount 条回复",
                                            color = Color(0xFF5B9BFF),
                                            fontSize = 14.sp,
                                            modifier = Modifier.clickable { toggleReplies(row.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (loading && rows.isNotEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), color = Accent)
                        }
                    }
                }
            }
        }

        if (hiddenCommentCount > 0) {
            Text(
                "已为您隐藏不可见评论",
                color = TextDim,
                fontSize = 13.sp,
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                textAlign = TextAlign.Center
            )
        }
        if (pendingImages.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pendingImages.forEachIndexed { idx, img ->
                    Box {
                        AsyncImage(
                            model = img.localUri ?: img.webUri,
                            contentDescription = "待发送图片",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(CardBg)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC000000))
                                .clickable {
                                    val removed = pendingImages.removeAt(idx)
                                    if (removed.token.isNotBlank()) draft = draft.replace(removed.token, "")
                                },
                            contentAlignment = Alignment.Center
                        ) { Text("×", color = Color.White, fontSize = 14.sp) }
                    }
                }
            }
        }
        val target = replyTarget
        val hasContent = draft.isNotBlank() || pendingImages.isNotEmpty() || target != null
        if (composerOpen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF242428))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                CommentEmojiInputField(
                    value = draft,
                    onValueChange = { draft = it.take(500) },
                    placeholder = if (target != null) "回复 ${target.author}：" else "有趣评论千千万，不如你也来一条？",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp, max = 124.dp),
                    onFocusChanged = { focused ->
                        inputFocused = focused
                        if (focused) emojiOpen = false
                    },
                    onView = { editTextRef = it },
                )
                if (seriesLevel && replyTarget == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("评分", color = TextSub, fontSize = 12.sp)
                        Spacer(Modifier.width(4.dp))
                        for (i in 1..10) {
                            Text(
                                if (i <= commentScore) "★" else "☆",
                                color = if (i <= commentScore) Color(0xFFFFC94A) else TextDim,
                                fontSize = 17.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { commentScore = i }
                                    .padding(horizontal = 1.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (commentScore in 1..10) {
                            Text("${commentScore}分", color = Color(0xFFFFC94A), fontSize = 12.sp)
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier.size(32.dp).clip(CircleShape).clickable(enabled = !uploadingImage) { pickImage() },
                        contentAlignment = Alignment.Center
                    ) { CommentImageIcon() }
                    Box(
                        modifier = Modifier.size(32.dp).clip(CircleShape).clickable {
                            if (emojiOpen) {
                                emojiOpen = false
                                focusInput()
                            } else {
                                emojiOpen = true
                                keyboard?.hide()
                                runCatching { editTextRef?.clearFocus() }
                            }
                        },
                        contentAlignment = Alignment.Center
                    ) { CommentEmojiIcon(emojiOpen) }
                    Box(
                        modifier = Modifier.size(32.dp).clip(CircleShape).clickable {
                            draft = draft + "@"
                            focusInput()
                        },
                        contentAlignment = Alignment.Center
                    ) { Text("@", color = Color(0xFFD8D8DC), fontSize = 24.sp) }
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF3A2B22))
                            .clickable(enabled = !sending && !uploadingImage) { send() }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (sending) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("发表", color = Color(0xFFE8A87C), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    recentEmojis.forEach { key ->
                        Box(
                            modifier = Modifier.size(30.dp).clip(CircleShape).clickable { useEmoji(key) },
                            contentAlignment = Alignment.Center
                        ) {
                            CommentEmojiImage(key, 26.dp)
                        }
                    }
                }
            }
        }
        if (emojiOpen) {
            Spacer(Modifier.height(6.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(adaptiveGridColumns(portrait = 7, landscape = 10)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(emojiGridHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF242428))
            ) {
                gridItems(COMMENT_OFFICIAL_EMOJI_IDS.keys.toList()) { key ->
                    Box(
                        modifier = Modifier.height(44.dp).fillMaxWidth().clickable { useEmoji(key) },
                        contentAlignment = Alignment.Center
                    ) {
                        CommentEmojiImage(key, 34.dp)
                    }
                }
            }
        }
        if (!composerOpen) {
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF1B1B1E)).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .background(Color(0xFF2A2A2E))
                        .clickable { openComposer() }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (draft.isNotBlank()) {
                        CommentRichText(
                            draft,
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            color = Color.White,
                            maxLines = 1,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text(
                            if (target != null) "回复 ${target.author}：" else "有趣评论千千万，不如你也来一条？",
                            color = TextDim,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).clickable(enabled = !uploadingImage) { pickImage() },
                    contentAlignment = Alignment.Center
                ) { CommentImageIcon() }
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).clickable {
                        if (requireLogin()) {
                            composerOpen = true
                            emojiOpen = true
                            keyboard?.hide()
                        }
                    },
                    contentAlignment = Alignment.Center
                ) { CommentEmojiIcon(false) }
                val canSend = (draft.isNotBlank() || pendingImages.isNotEmpty()) && !sending && !uploadingImage
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (canSend) Color(0xFF3A2B22) else Color.Transparent)
                        .clickable(enabled = canSend) { send() }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text("发表", color = if (canSend) Color(0xFFE8A87C) else TextDim, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun CommentLikeIcon(liked: Boolean = false, iconSize: Dp = 20.dp) {
    Canvas(Modifier.size(iconSize)) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w * 0.50f, h * 0.86f)
            cubicTo(w * 0.10f, h * 0.58f, w * 0.06f, h * 0.34f, w * 0.22f, h * 0.20f)
            cubicTo(w * 0.34f, h * 0.10f, w * 0.46f, h * 0.16f, w * 0.50f, h * 0.28f)
            cubicTo(w * 0.54f, h * 0.16f, w * 0.66f, h * 0.10f, w * 0.78f, h * 0.20f)
            cubicTo(w * 0.94f, h * 0.34f, w * 0.90f, h * 0.58f, w * 0.50f, h * 0.86f)
            close()
        }
        if (liked) {
            drawPath(p, Color(0xFFFF3B30))
        } else {
            drawPath(p, Color(0xFFB8B8BE), style = Stroke(width = w * 0.075f))
        }
    }
}

@Composable
private fun CommentImageIcon() {
    Canvas(Modifier.size(26.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = Color(0xFFD8D8DC),
            topLeft = Offset(w * 0.08f, h * 0.18f),
            size = androidx.compose.ui.geometry.Size(w * 0.84f, h * 0.64f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.14f, w * 0.14f),
            style = Stroke(width = w * 0.075f)
        )
        drawCircle(Color(0xFFD8D8DC), radius = w * 0.06f, center = Offset(w * 0.32f, h * 0.38f))
        val p = Path().apply {
            moveTo(w * 0.18f, h * 0.72f)
            lineTo(w * 0.40f, h * 0.50f)
            lineTo(w * 0.56f, h * 0.64f)
            lineTo(w * 0.68f, h * 0.52f)
            lineTo(w * 0.84f, h * 0.72f)
        }
        drawPath(p, Color(0xFFD8D8DC), style = Stroke(width = w * 0.065f))
    }
}

@Composable
private fun CommentEmojiIcon(active: Boolean) {
    Canvas(Modifier.size(28.dp)) {
        val w = size.width
        val h = size.height
        val color = if (active) Accent else Color(0xFFD8D8DC)
        drawCircle(color, radius = w * 0.40f, center = Offset(w * 0.50f, h * 0.50f), style = Stroke(width = w * 0.075f))
        drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.35f, h * 0.40f))
        drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.65f, h * 0.40f))
        val smile = Path().apply {
            moveTo(w * 0.32f, h * 0.58f)
            quadraticBezierTo(w * 0.50f, h * 0.76f, w * 0.68f, h * 0.58f)
        }
        drawPath(smile, color, style = Stroke(width = w * 0.065f))
    }
}

private data class ReplyTarget(
    val commentId: String,
    val replyId: String,
    val userId: String,
    val author: String,
)

private data class PendingImage(
    val localUri: Uri?,
    val webUri: String,
    val width: Int,
    val height: Int,
    val format: String,
    val name: String = "",
    val token: String = "",
)

@Composable
private fun ReplyRow(
    reply: CommentReplyUi,
    liked: Boolean = reply.liked,
    likes: Long = reply.likes,
    onReply: () -> Unit,
    onLike: () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().clickable(onClick = onReply)) {
        CommentAvatar(reply.avatar, reply.author, reply.isAiBot)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (reply.isAiBot) "小果 AI" else reply.author,
                    color = if (reply.isAiBot) Accent else TextSub,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.weight(1f)
                )
                val time = formatCommentDate(reply.createdMs)
                if (time.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(time, color = TextDim, fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(4.dp))
                Box(
                    modifier = Modifier.width(52.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(onClick = onLike)
                            .padding(horizontal = 4.dp, vertical = 3.dp)
                    ) {
                        if (likes > 0) {
                            Text(
                                formatLikeCount(likes),
                                color = if (liked) Color(0xFFFF3B30) else TextDim,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                            Spacer(Modifier.width(3.dp))
                        }
                        CommentLikeIcon(liked, 15.dp)
                    }
                }
            }
            if (reply.content.isNotBlank()) {
                CommentRichText(reply.content, fontSize = 14.sp, lineHeight = 19.sp, color = TextMain)
            }
            CommentImagesRow(reply.images)
        }
    }
}
