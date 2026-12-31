package com.xiaobu.hongguo.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.ReplacementSpan
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

data class ReaderFontItem(
    val id: Int,
    val title: String,
    val file: String,
)

private val readerTypefaces = ConcurrentHashMap<Int, Typeface>()

internal fun loadReaderFonts(context: Context): List<ReaderFontItem> {
    return runCatching {
        val raw = context.assets.open("fonts/fonts.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(raw)
        val out = mutableListOf<ReaderFontItem>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            out +=
                ReaderFontItem(
                    id = row.optInt("id", 0),
                    title = row.optString("title"),
                    file = row.optString("file"),
                )
        }
        out
    }.getOrDefault(emptyList())
}

internal fun readerTypeface(context: Context, font: ReaderFontItem?): Typeface? {
    if (font == null) return null
    readerTypefaces[font.id]?.let { return it }
    return runCatching {
        Typeface.createFromAsset(context.assets, "fonts/${font.file}")
    }.getOrNull()?.also { readerTypefaces[font.id] = it }
}

/** 段尾段评气泡（ReplacementSpan），直接绘制在段落文字末尾。 */
class ReaderParagraphBubbleSpan(
    private val count: Int,
    color: Int,
    private val density: Float,
) : ReplacementSpan() {
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 1.1f * density
        }
    private val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 9f * density
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT
        }
    private val widthPx = max(28f * density, textPaint.measureText("$count") + 18f * density)
    private val heightPx = 19f * density

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        return widthPx.toInt()
    }

    override fun draw(
        canvas: Canvas,
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        top: Int,
        y: Int,
        bottom: Int,
        paint: Paint,
    ) {
        val fm = paint.fontMetrics
        val lineCenter = y + (fm.ascent + fm.descent) / 2f
        val rectTop = lineCenter - heightPx / 2f
        val rect = RectF(x, rectTop, x + widthPx, rectTop + heightPx)
        val r = heightPx / 2f
        canvas.drawRoundRect(rect, r, r, strokePaint)
        val tail = Path()
        tail.moveTo(x + widthPx * 0.22f, rect.bottom - strokePaint.strokeWidth)
        tail.lineTo(x + widthPx * 0.12f, rect.bottom + 2.2f * density)
        tail.lineTo(x + widthPx * 0.38f, rect.bottom - strokePaint.strokeWidth)
        canvas.drawPath(tail, strokePaint)
        val tfm = textPaint.fontMetrics
        val baseline = rect.centerY() - (tfm.ascent + tfm.descent) / 2f
        canvas.drawText("$count", rect.centerX(), baseline, textPaint)
    }
}

/** 可任意选字复制的段落 TextView，长按系统选区后可复制或发段评。 */
class ReaderSelectableParagraphView(context: Context) : TextView(context) {
    var paragraphIndex: Int = 0
    private var bubbleStart = -1
    private var bubbleEnd = -1
    private var onTap: ((Float, Float) -> Unit)? = null
    private var onBubbleClick: (() -> Unit)? = null
    private var onSelectionChangedCallback: ((String) -> Unit)? = null
    var onSelectionBounds: ((RectF?) -> Unit)? = null
    private var bindKey: String? = null
    private var lastSelectionText: String = ""
    private var lastClearTick: Int = 0
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var moved = false
    private var longPressFired = false
    private var selecting = false
    private var selStart = -1
    private var selEnd = -1
    private var clearedOnDown = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val highlightPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66C96A45
            style = Paint.Style.FILL
        }
    private val longPressRunnable =
        Runnable {
            if (!moved && !selecting && bindKey != null) {
                val l = layout
                if (l != null) {
                    val offset = offsetAt(downX, downY)
                    val len = text.length
                    val hasBubble = bubbleStart >= 0
                    val maxOff = if (hasBubble) bubbleStart else len
                    val pos = offset.coerceIn(0, maxOff)
                    val start = wordStart(text, pos, maxOff)
                    val end = wordEnd(text, pos, maxOff)
                    selStart = start
                    selEnd = end.coerceAtLeast((start + 1).coerceAtMost(maxOff))
                    selecting = true
                    longPressFired = true
                    invalidate()
                    notifySelection()
                }
            }
        }

    init {
        setTextIsSelectable(false)
        isLongClickable = false
        includeFontPadding = false
        setBackgroundColor(Color.TRANSPARENT)
        setPadding(0, 0, 0, 0)
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun bindParagraph(
        index: Int,
        paragraph: String,
        commentCount: Int,
        fontSizeSp: Int,
        lineFactor: Float,
        textColorInt: Int,
        dimColorInt: Int,
        highlightColorInt: Int,
        typeface: Typeface?,
        onTapHandler: (Float, Float) -> Unit,
        onBubbleHandler: () -> Unit,
        onSelectionChangedHandler: (String) -> Unit,
        clearSelectionTick: Int = 0,
        alreadyIndented: Boolean = false,
    ) {
        paragraphIndex = index
        onTap = onTapHandler
        onBubbleClick = onBubbleHandler
        onSelectionChangedCallback = onSelectionChangedHandler
        val key = "$index|$paragraph|$commentCount|$fontSizeSp|$lineFactor|$textColorInt|$dimColorInt|${typeface?.hashCode()}|$alreadyIndented"
        if (bindKey != key) {
            bindKey = key
            setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp.toFloat())
            setLineSpacing(0f, lineFactor)
            setTextColor(textColorInt)
            setTypeface(typeface ?: Typeface.DEFAULT)
            val display = if (alreadyIndented) paragraph else "\u3000\u3000$paragraph"
            val spannable = SpannableString(display + if (commentCount > 0) "\u200b" else "")
            if (commentCount > 0) {
                bubbleStart = display.length
                bubbleEnd = display.length + 1
                spannable.setSpan(
                    ReaderParagraphBubbleSpan(commentCount, dimColorInt, resources.displayMetrics.scaledDensity),
                    bubbleStart,
                    bubbleEnd,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            } else {
                bubbleStart = -1
                bubbleEnd = -1
            }
            selStart = -1
            selEnd = -1
            setText(spannable, TextView.BufferType.SPANNABLE)
        }
        if (clearSelectionTick != lastClearTick) {
            lastClearTick = clearSelectionTick
            if (clearSelectionTick > 0) clearSelectionNow()
        }
    }

    private fun notifySelection() {
        val selected = selectedText()
        if (selected != lastSelectionText) {
            lastSelectionText = selected
            onSelectionChangedCallback?.invoke(selected)
            if (selected.isEmpty()) {
                onSelectionBounds?.invoke(null)
            } else {
                val l = layout
                if (l != null) {
                    val len = text.length
                    val a = selStart.coerceIn(0, len)
                    val b = selEnd.coerceIn(0, len)
                    val path = Path()
                    l.getSelectionPath(a, b, path)
                    val rect = RectF()
                    path.computeBounds(rect, true)
                    val loc = IntArray(2)
                    getLocationInWindow(loc)
                    rect.offset(loc[0].toFloat(), loc[1].toFloat())
                    onSelectionBounds?.invoke(rect)
                }
            }
        }
    }

    private fun selectedText(): String {
        if (selStart < 0 || selEnd <= selStart) return ""
        val len = text.length
        val a = selStart.coerceIn(0, len)
        val b = selEnd.coerceIn(0, len)
        if (b <= a) return ""
        return text.subSequence(a, b).toString().replace("\u200b", "").trim()
    }

    private fun wordStart(t: CharSequence, pos: Int, maxOff: Int): Int {
        var i = pos.coerceIn(0, maxOff)
        while (i > 0 && i < maxOff && !isBoundary(t[i - 1])) i--
        return i
    }

    private fun wordEnd(t: CharSequence, pos: Int, maxOff: Int): Int {
        var i = pos.coerceIn(0, maxOff)
        if (i >= maxOff) return maxOff
        if (isBoundary(t[i])) return (i + 1).coerceAtMost(maxOff)
        while (i < maxOff && !isBoundary(t[i])) i++
        return i
    }

    private fun isBoundary(c: Char): Boolean {
        return c.isWhitespace() || c in "，。！？；：、“”‘’（）《》【】…—,.!?;:'()[]{}"
    }

    fun clearSelectionNow() {
        selStart = -1
        selEnd = -1
        selecting = false
        invalidate()
        if (lastSelectionText.isNotEmpty()) {
            lastSelectionText = ""
            onSelectionChangedCallback?.invoke("")
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (selStart >= 0 && selEnd > selStart) {
            val l = layout
            if (l != null) {
                val len = text.length
                val a = selStart.coerceIn(0, len)
                val b = selEnd.coerceIn(0, len)
                val path = Path()
                l.getSelectionPath(a, b, path)
                canvas.drawPath(path, highlightPaint)
            }
        }
        super.onDraw(canvas)
    }

    private fun offsetAt(x: Float, y: Float): Int {
        val l = layout ?: return 0
        if (l.lineCount <= 0) return 0
        val line = l.getLineForVertical(y.toInt().coerceIn(0, l.height.coerceAtLeast(1)))
        val clampedX = x.coerceIn(0f, l.getLineWidth(line).coerceAtLeast(0f) + l.getLineLeft(line))
        return l.getOffsetForHorizontal(line, clampedX)
    }

    private fun hitBubble(x: Float, y: Float): Boolean {
        if (bubbleStart < 0) return false
        val l = layout ?: return false
        val spanned = text as? Spanned ?: return false
        val span =
            spanned.getSpans(bubbleStart, bubbleEnd, ReaderParagraphBubbleSpan::class.java).firstOrNull()
                ?: return false
        val line = l.getLineForOffset(bubbleStart)
        val top = l.getLineTop(line).toFloat()
        val bottom = l.getLineBottom(line).toFloat()
        if (y < top - 4f || y > bottom + 4f) return false
        val left = l.getPrimaryHorizontal(bubbleStart)
        val width = span.getSize(paint, text, bubbleStart, bubbleEnd, null).toFloat()
        return x in left..(left + width + 4f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                downAt = System.currentTimeMillis()
                moved = false
                longPressFired = false
                selecting = false
                clearedOnDown = false
                if (selStart >= 0) {
                    clearSelectionNow()
                    clearedOnDown = true
                }
                removeCallbacks(longPressRunnable)
                postDelayed(longPressRunnable, 420L)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (selecting) {
                    val l = layout
                    if (l != null) {
                        val maxOff = if (bubbleStart >= 0) bubbleStart else text.length
                        val off = offsetAt(event.x, event.y).coerceIn(0, maxOff)
                        if (off != selEnd) {
                            selEnd = off.coerceAtLeast(0)
                            invalidate()
                            notifySelection()
                        }
                    }
                    return true
                }
                if (!longPressFired && (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop)) {
                    moved = true
                    removeCallbacks(longPressRunnable)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                if (selecting || longPressFired) {
                    selecting = false
                    notifySelection()
                    return true
                }
                if (moved) return true
                val isTap = System.currentTimeMillis() - downAt < 340
                if (isTap && !clearedOnDown) {
                    if (hitBubble(event.x, event.y)) {
                        onBubbleClick?.invoke()
                        return true
                    }
                    onTap?.invoke(event.rawX, event.rawY)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                selecting = false
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        super.onDetachedFromWindow()
    }
}
