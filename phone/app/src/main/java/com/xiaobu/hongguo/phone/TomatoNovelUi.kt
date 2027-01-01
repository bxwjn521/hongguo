package com.xiaobu.hongguo.phone

import android.annotation.SuppressLint
import com.hongguotv.core.TomatoEmoticonImage
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.Image
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.provider.MediaStore
import android.os.Environment
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.content.ContentValues
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import android.graphics.Typeface
import android.graphics.Paint
import android.text.TextPaint
import android.text.StaticLayout
import kotlin.math.roundToInt
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.Placeholder
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import android.widget.Toast
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import java.io.File
import com.hongguotv.core.TomatoBook
import com.hongguotv.core.Detail
import com.hongguotv.core.Series
import com.hongguotv.core.TomatoAdaptation
import com.hongguotv.core.TomatoAdaptationOther
import com.hongguotv.core.TomatoParagraphComment
import com.hongguotv.core.TomatoParagraphReply
import com.hongguotv.core.TomatoChapter
import com.hongguotv.core.TomatoChapterContent
import com.hongguotv.core.TomatoDirectory
import com.hongguotv.core.TomatoMessage
import com.hongguotv.core.TomatoMessagePage
import com.hongguotv.core.TomatoProfile
import com.hongguotv.core.formatCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive

private val PaperBg = Color(0xFFF6F1E7)
private val PaperText = Color(0xFF222222)
private val PaperDim = Color(0xFF7A7468)

@Composable
fun TomatoSettingsCard() {
    var showLogin by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val signedIn = TomatoAccountManager.signedIn
    val profile = TomatoAccountManager.profile
    val avatar = profile?.avatar.orEmpty()
    val title =
        if (signedIn) {
            val name = profile?.nickname?.ifBlank { "番茄用户" } ?: "番茄用户"
            "番茄小说（$name）"
        } else {
            "番茄小说"
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                if (signedIn && avatar.isNotBlank()) {
                    AsyncImage(
                        model = avatar,
                        contentDescription = "番茄小说头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    androidx.compose.foundation.Image(
                        painter = androidx.compose.ui.res.painterResource(R.drawable.tomato_icon),
                        contentDescription = "番茄小说",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                title,
                color = TextMain,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (signedIn) "退出登录" else "登录",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (signedIn) Color(0xFF2A2E3A) else Color(0xFFFF6B35))
                        .clickable {
                            if (signedIn) showLogoutConfirm = true else showLogin = true
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
    if (showLogin) {
        TomatoLoginDialog(onDismiss = { showLogin = false })
    }
    if (showLogoutConfirm) {
        Dialog(onDismissRequest = { showLogoutConfirm = false }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardBg).padding(20.dp),
            ) {
                Text("退出登录", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("确定退出当前番茄账号吗？", color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).clickable { showLogoutConfirm = false },
                        contentAlignment = Alignment.Center,
                    ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(Accent).clickable {
                            showLogoutConfirm = false
                            TomatoAccountManager.logout()
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text("退出登录", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TomatoLoginDialog(
    onDismiss: () -> Unit,
    onSuccess: (TomatoProfile) -> Unit = {},
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var status by remember { mutableStateOf("正在打开番茄登录页…") }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val html = remember {
        context.assets.open("fanqie_login.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(AppBgSoft)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "番茄小说登录",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "关闭",
                    color = TextSub,
                    fontSize = 13.sp,
                    modifier =
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(CardBg)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            if (status.isNotBlank()) {
                Text(
                    status,
                    color = TextSub,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().background(AppBgSoft).padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 16; 25098PN5AC Build/BP2A.250605.031.A3) " +
                                "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36"
                        webChromeClient = WebChromeClient()
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webView = this
                    }
                },
            )
        }
    }
    LaunchedEffect(webView) {
        val view = webView ?: return@LaunchedEffect
        CookieManager.getInstance().removeAllCookies {
            Handler(Looper.getMainLooper()).post {
                view.loadDataWithBaseURL("https://fanqienovel.com", html, "text/html", "utf-8", null)
                status = "请输入手机号，完成滑块验证并获取短信验证码"
            }
        }
    }
    LaunchedEffect(webView) {
        if (webView == null) return@LaunchedEffect
        var attempts = 0
        while (isActive && !TomatoAccountManager.signedIn) {
            delay(800)
            val cookie = CookieManager.getInstance().getCookie("https://fanqienovel.com").orEmpty()
            val hasSession =
                cookie.contains("sessionid=") || cookie.contains("sessionid_ss=")
            if (hasSession && !checking) {
                checking = true
                val result =
                    withContext(Dispatchers.IO) {
                        runCatching { TomatoAccountManager.loginWithCookie(cookie) }
                    }
                result.onSuccess { profile ->
                    CookieManager.getInstance().flush()
                    status = "登录成功：${profile.nickname}"
                    checking = false
                    onSuccess(profile)
                    onDismiss()
                    return@LaunchedEffect
                }
                attempts++
                checking = false
                if (attempts >= 4) {
                    status = "登录态校验失败：${result.exceptionOrNull()?.message ?: "请重试"}"
                } else {
                    delay(1200)
                }
            }
        }
    }
}

@Composable
private fun ReaderBookHome(
    book: TomatoBook,
    onBack: () -> Unit,
    onStartReading: () -> Unit,
    dragThresholdPx: Float,
    dragTotal: Float,
    onDragTotalChange: (Float) -> Unit,
) {
    BackHandler { onBack() }
    var homeBook by remember(book.id) { mutableStateOf(book) }
    var reviews by remember(book.id) { mutableStateOf<com.hongguotv.core.TomatoBookReviews?>(null) }
    var reviewsLoading by remember(book.id) { mutableStateOf(false) }
    var abstractExpanded by remember(book.id) { mutableStateOf(false) }
    LaunchedEffect(book.id, TomatoAccountManager.signedIn) {
        if (!TomatoAccountManager.signedIn) return@LaunchedEffect
        val detail =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.bookDetail(book.id) }.getOrNull()
            }
        if (detail != null) {
            homeBook =
                book.copy(
                    title = detail.title.ifBlank { book.title },
                    author = detail.author.ifBlank { book.author },
                    authorAvatar = detail.authorAvatar.ifBlank { book.authorAvatar },
                    cover = detail.cover.ifBlank { book.cover },
                    abstract = detail.abstract.ifBlank { book.abstract },
                    score = detail.score.ifBlank { book.score },
                    readCount = if (detail.readCount > 0) detail.readCount else book.readCount,
                    readCountText = detail.readCountText.ifBlank { book.readCountText },
                    wordCount = if (detail.wordCount > 0) detail.wordCount else book.wordCount,
                    keepUpdateDays = if (detail.keepUpdateDays > 0) detail.keepUpdateDays else book.keepUpdateDays,
                    tags = detail.tags.ifBlank { book.tags },
                    pureCategoryTags = detail.pureCategoryTags.ifBlank { book.pureCategoryTags },
                    highQualityTags = detail.highQualityTags.ifBlank { book.highQualityTags },
                    creationStatus = detail.creationStatus.ifBlank { book.creationStatus },
                    updateStop = detail.updateStop.ifBlank { book.updateStop },
                )
        }
        reviewsLoading = true
        val result =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.bookReviews(book.id, 3) }.getOrNull()
            }
        if (result != null) reviews = result
        reviewsLoading = false
    }
    val abstractText = remember(homeBook.abstract) { decodeBookText(homeBook.abstract) }
    val tags =
        remember(homeBook.id, homeBook.tags, homeBook.pureCategoryTags, homeBook.highQualityTags) {
            val out = mutableListOf<String>()
            out += "番茄原创"
            (homeBook.tags.split(',', '，', '·') + homeBook.pureCategoryTags.split(',', '，', '·'))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { if (it !in out) out += it }
            if (out.size < 4 && homeBook.highQualityTags.isNotBlank()) {
                homeBook.highQualityTags.split(',', '，').map { it.trim() }.filter { it.isNotBlank() }.forEach {
                    if (it !in out) out += it
                }
            }
            out.take(4)
        }
    val statusLabel =
        when {
            homeBook.creationStatus == "4" || homeBook.updateStop == "1" -> "断更"
            homeBook.creationStatus == "0" -> "已完结"
            else -> "连载中"
        }
    val updateLabel = if (homeBook.keepUpdateDays > 0) "连续更新${homeBook.keepUpdateDays}天" else statusLabel
    val maxAbstractHeight = with(LocalDensity.current) { (21.sp * 7).toDp() }
    val abstractScroll = rememberScrollState()
    val scoreCount = reviews?.scoreCount ?: 0L
    val reviewList = reviews?.items.orEmpty()
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0F1015))
            .statusBarsPadding()
            .navigationBarsPadding()
            .pointerInput(book.id) {
                var accumulated = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        accumulated = 0f
                        onDragTotalChange(0f)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        accumulated += dragAmount
                        onDragTotalChange(accumulated)
                    },
                    onDragEnd = {
                        if (accumulated <= -dragThresholdPx) onStartReading()
                        accumulated = 0f
                        onDragTotalChange(0f)
                    },
                    onDragCancel = {
                        accumulated = 0f
                        onDragTotalChange(0f)
                    },
                )
            },
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "‹ 返回",
                    color = Color(0xFFD7D9E0),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onBack)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 20.dp),
            ) {
                Spacer(Modifier.height(4.dp))
                AsyncImage(
                    model = homeBook.cover,
                    contentDescription = homeBook.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(136.dp)
                        .height(182.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppBgSoft),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    homeBook.title,
                    color = Color(0xFFECEDF2),
                    fontSize = 21.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (homeBook.authorAvatar.isNotBlank()) {
                        AsyncImage(
                            model = homeBook.authorAvatar,
                            contentDescription = homeBook.author,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(20.dp).clip(CircleShape).background(Color(0xFF3A3C45)),
                        )
                    } else {
                        Box(
                            Modifier.size(20.dp).clip(CircleShape).background(Color(0xFF3A3C45)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(homeBook.author.trim().firstOrNull()?.toString() ?: "作", color = Color(0xFFD7D9E0), fontSize = 10.sp)
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        homeBook.author.ifBlank { "佚名" },
                        color = Color(0xFF9EA3B0),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    HomeStatColumn(
                        top = "${homeBook.score.trim().ifBlank { "--" }}分",
                        bottom = if (scoreCount > 0) "${formatCount(scoreCount)}人点评" else "0人点评",
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.width(1.dp).height(32.dp).background(Color(0x22FFFFFF)))
                    HomeStatColumn(
                        top = formatHomeReaderCount(homeBook),
                        bottom = "正在阅读",
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.width(1.dp).height(32.dp).background(Color(0x22FFFFFF)))
                    HomeStatColumn(
                        top = formatHomeWordCount(homeBook.wordCount),
                        bottom = updateLabel,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("简介", color = Color(0xFFECEDF2), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        tags.forEach { tag ->
                            Text(
                                tag,
                                color = Color(0xCCFFFFFF),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF23242B))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
                if (abstractText.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = if (abstractExpanded) {
                            Modifier.fillMaxWidth().heightIn(max = maxAbstractHeight).verticalScroll(abstractScroll)
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    ) {
                        Text(
                            abstractText,
                            color = Color(0xFF9EA3B0),
                            fontSize = 13.sp,
                            lineHeight = 21.sp,
                            maxLines = if (abstractExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (abstractText.length > 42) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Text(
                                if (abstractExpanded) "收起" else "更多",
                                color = Color(0xFF6E9EFF),
                                fontSize = 13.sp,
                                modifier = Modifier.clickable { abstractExpanded = !abstractExpanded }.padding(vertical = 4.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("热门书评", color = Color(0xFFECEDF2), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (reviewList.isNotEmpty()) {
                        Text("更多书评", color = Color(0xFF6E9EFF), fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                when {
                    reviewsLoading && reviewList.isEmpty() -> {
                        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(20.dp), color = Color(0xFF6E9EFF), strokeWidth = 2.dp)
                        }
                    }
                    reviewList.isEmpty() -> {
                        Text(
                            "暂无热门书评",
                            color = Color(0xFF7E818B),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                    else -> {
                        reviewList.forEach { review ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (review.userAvatar.isNotBlank()) {
                                    AsyncImage(
                                        model = review.userAvatar,
                                        contentDescription = review.userName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF2A2E3E)),
                                    )
                                } else {
                                    Box(
                                        Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF2A2E3E)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(review.userName.take(1), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    CommentRichText(
                                        text = review.content,
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
                                        color = Color(0xFFD7D9E0),
                                        maxLines = 3,
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val stars = if (review.score > 0) ((review.score + 1) / 2).coerceIn(1, 5) else 5
                                        Text(
                                            "★".repeat(stars) + "☆".repeat(5 - stars),
                                            color = Color(0xFFB9BCC6),
                                            fontSize = 11.sp,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        val hours = ((review.readDurationSeconds + 1800) / 3600).coerceAtLeast(1)
                                        Text(
                                            "阅读${hours}小时后点评",
                                            color = Color(0xFF7E818B),
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeStatColumn(top: String, bottom: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(top, color = Color(0xFFECEDF2), fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(bottom, color = Color(0xFF8B8F9C), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatHomeWordCount(count: Int): String {
    if (count <= 0) return "--"
    return if (count >= 10000) {
        val s = java.lang.String.format(java.util.Locale.US, "%.1f", count / 10000f)
        "${s}万字"
    } else {
        "不足1万字"
    }
}

private fun formatHomeReaderCount(book: TomatoBook): String {
    val raw = book.readCountText.trim()
    if (raw.isNotBlank()) {
        val cleaned = raw
            .replace("人正在读", "人")
            .replace("人在读", "人")
            .replace("人正在阅读", "人")
            .replace("人阅读", "人")
        if (cleaned.isNotBlank()) return cleaned
    }
    val c = book.readCount
    if (c <= 0) return "--"
    return if (c >= 10000) {
        "${java.lang.String.format(java.util.Locale.US, "%.1f", c / 10000f)}万人"
    } else {
        "${c}人"
    }
}

private data class NovelReaderSettings(
    val fontSize: Int = 18,
    val fontId: Int = 0,
    val lineLevel: Int = 3,
    val paraLevel: Int = 3,
    val theme: Int = 0,
    val brightness: Float = 1f,
    val paging: Int = 1,
    val pageTurnAnim: Boolean = true,
)

private data class AdaptationPlayTarget(
    val series: Series,
    val detail: Detail,
    val episodeIndex: Int,
    val positionMs: Long,
    val queue: List<Series>,
)

private val ReaderThemeBgs =
    listOf(
        Color(0xFFF7E4CF),
        Color(0xFFC9DECB),
        Color(0xFFFFFFFF),
        Color(0xFF0E0E0E),
        Color(0xFFC2DEF0),
    )

private fun loadNovelReaderSettings(context: Context): NovelReaderSettings {
    val p = context.getSharedPreferences("hongguo_phone_tomato_reader", Context.MODE_PRIVATE)
    return NovelReaderSettings(
        fontSize = p.getInt("fontSize", 18).coerceIn(14, 30),
        fontId = p.getInt("fontId", 0),
        lineLevel = p.getInt("lineLevel", 3).coerceIn(1, 6),
        paraLevel = p.getInt("paraLevel", 3).coerceIn(1, 6),
        theme = p.getInt("theme", 0).coerceIn(0, 4),
        brightness = p.getFloat("brightness", 1f).coerceIn(0.35f, 1f),
        paging = 1,
        pageTurnAnim = p.getBoolean("pageTurnAnim", true),
    )
}

private fun saveNovelReaderSettings(context: Context, s: NovelReaderSettings) {
    context
        .getSharedPreferences("hongguo_phone_tomato_reader", Context.MODE_PRIVATE)
        .edit()
        .putInt("fontSize", s.fontSize)
        .putInt("fontId", s.fontId)
        .putInt("lineLevel", s.lineLevel)
        .putInt("paraLevel", s.paraLevel)
        .putInt("theme", s.theme)
        .putFloat("brightness", s.brightness)
        .putInt("paging", s.paging)
        .putBoolean("pageTurnAnim", s.pageTurnAnim)
        .apply()
}

@Composable
private fun ReaderSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    trackColor: Color,
    thumbColor: Color,
    modifier: Modifier = Modifier,
    onValueChange: (Float) -> Unit,
    onFinished: (() -> Unit)? = null,
) {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    Box(
        modifier =
            modifier
                .height(30.dp)
                .pointerInput(range) {
                    val w = size.width.coerceAtLeast(1).toFloat()
                    fun emit(x: Float) {
                        val f = (x / w).coerceIn(0f, 1f)
                        onValueChange(range.start + f * span)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        emit(down.position.x)
                        down.consume()
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                onFinished?.invoke()
                                break
                            }
                            emit(change.position.x)
                            change.consume()
                        }
                    }
                },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val cy = size.height / 2f
            val trackH = 5.dp.toPx()
            val thumbR = 9.5.dp.toPx()
            val pad = thumbR + 2.dp.toPx()
            val left = pad
            val right = (size.width - pad).coerceAtLeast(left + 1f)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(left, cy - trackH / 2f),
                size = Size(right - left, trackH),
                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
            )
            val tx = left + (right - left) * fraction
            drawCircle(color = thumbColor, radius = thumbR, center = Offset(tx, cy))
        }
    }
}

@Composable
private fun ReaderStepRow(
    label: String,
    value: Int,
    range: IntRange,
    textColor: Color,
    dimColor: Color,
    onChange: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = dimColor, fontSize = 13.sp, modifier = Modifier.width(46.dp))
        Row(
            modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(textColor.copy(alpha = 0.07f)).padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "－",
                color = if (value > range.first) textColor else textColor.copy(alpha = 0.3f),
                fontSize = 14.sp,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(textColor.copy(alpha = 0.10f))
                        .clickable(enabled = value > range.first) { onChange((value - 1).coerceAtLeast(range.first)) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
            )
            Text(
                "$value",
                color = textColor,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Text(
                "＋",
                color = if (value < range.last) textColor else textColor.copy(alpha = 0.3f),
                fontSize = 14.sp,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(textColor.copy(alpha = 0.10f))
                        .clickable(enabled = value < range.last) { onChange((value + 1).coerceAtMost(range.last)) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun ReaderSegmentedRow(
    label: String,
    options: List<String>,
    selected: Int,
    textColor: Color,
    dimColor: Color,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = dimColor, fontSize = 13.sp, modifier = Modifier.width(46.dp))
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(999.dp))
                    .background(textColor.copy(alpha = 0.07f))
                    .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, option ->
                val active = index == selected
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) textColor.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { onSelect(index) }
                            .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        option,
                        color = if (active) textColor else dimColor,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderParagraphItem(
    index: Int,
    text: String,
    alreadyIndented: Boolean = false,
    fontSize: Int,
    lineFactor: Float,
    typeface: Typeface?,
    textColor: Color,
    dimColor: Color,
    paragraphGap: Int,
    commentCount: Int,
    onTap: (Float, Float) -> Unit,
    onOpenComments: () -> Unit,
    onSelectionChanged: (String) -> Unit,
    onSelectionBounds: (android.graphics.RectF?) -> Unit,
    clearSelectionTick: Int,
) {
    val textColorInt = textColor.toArgb()
    val dimColorInt = dimColor.toArgb()
    val highlightInt = Color(0x66C96A45).toArgb()
    AndroidView(
        modifier = Modifier.fillMaxWidth().padding(bottom = paragraphGap.dp),
        factory = { ctx -> ReaderSelectableParagraphView(ctx) },
        update = { view ->
            view.onSelectionBounds = onSelectionBounds
            view.bindParagraph(
                index = index,
                paragraph = text,
                commentCount = commentCount,
                fontSizeSp = fontSize,
                lineFactor = lineFactor,
                textColorInt = textColorInt,
                dimColorInt = dimColorInt,
                highlightColorInt = highlightInt,
                typeface = typeface,
                onTapHandler = onTap,
                onBubbleHandler = onOpenComments,
                onSelectionChangedHandler = onSelectionChanged,
                clearSelectionTick = clearSelectionTick,
                alreadyIndented = alreadyIndented,
            )
        },
    )
}

@Composable
private fun ReaderPagedPageContent(
    chunks: List<ReaderPageChunk>,
    hasInlineChapterTitle: Boolean,
    fontSize: Int,
    lineFactor: Float,
    typeface: Typeface?,
    textColor: Color,
    dimColor: Color,
    paragraphGap: Int,
    paraCounts: Map<Int, Int>,
    onTap: (Float, Float) -> Unit,
    onOpenComments: (Int) -> Unit,
    onSelectionChanged: (Int, String) -> Unit,
    onSelectionBounds: (android.graphics.RectF?) -> Unit,
    clearSelectionTick: Int,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        chunks.forEach { chunk ->
            val idx = chunk.idx
            val paragraph = chunk.text
            if (idx == 0 && hasInlineChapterTitle && !chunk.continued) {
                Text(
                    paragraph,
                    color = textColor,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 32.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp),
                )
            } else {
                ReaderParagraphItem(
                    index = idx,
                    text = paragraph,
                    alreadyIndented = true,
                    fontSize = fontSize,
                    lineFactor = lineFactor,
                    typeface = typeface,
                    textColor = textColor,
                    dimColor = dimColor,
                    paragraphGap = if (chunk.isLast) paragraphGap else 0,
                    commentCount = if (chunk.isLast) paraCounts[idx] ?: 0 else 0,
                    onTap = onTap,
                    onOpenComments = { onOpenComments(idx) },
                    onSelectionChanged = { selected -> onSelectionChanged(idx, selected) },
                    onSelectionBounds = onSelectionBounds,
                    clearSelectionTick = clearSelectionTick,
                )
            }
        }
    }
}

@Composable
private fun ReaderSelectionBarIcon(kind: Int, color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val stroke = 1.6.dp.toPx()
        val w = size.width
        val h = size.height
        if (kind == 0) {
            drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.32f, h * 0.14f),
                size = Size(w * 0.52f, h * 0.58f),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(stroke),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(w * 0.16f, h * 0.28f),
                size = Size(w * 0.52f, h * 0.58f),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(stroke),
            )
        } else {
            val p = Path()
            p.moveTo(w * 0.22f, h * 0.78f)
            p.quadraticBezierTo(w * 0.22f, h * 0.30f, w * 0.74f, h * 0.20f)
            p.quadraticBezierTo(w * 0.74f, h * 0.68f, w * 0.30f, h * 0.72f)
            p.close()
            drawPath(p, color = color, style = Stroke(stroke))
            drawLine(color, Offset(w * 0.22f, h * 0.78f), Offset(w * 0.58f, h * 0.42f), stroke)
        }
    }
}

@Composable
private fun ReaderDockIcon(kind: Int, color: Color) {
    Canvas(Modifier.size(23.dp)) {
        val stroke = 1.5.dp.toPx()
        val w = size.width
        val h = size.height
        when (kind) {
            0 -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.18f, h * 0.12f),
                    size = Size(w * 0.64f, h * 0.76f),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = Stroke(stroke),
                )
                listOf(0.36f, 0.5f, 0.64f).forEach { y ->
                    drawLine(color, Offset(w * 0.32f, h * y), Offset(w * 0.68f, h * y), stroke)
                }
            }
            1 -> {
                drawCircle(color = color, radius = w * 0.19f, center = center, style = Stroke(stroke))
                for (i in 0 until 8) {
                    val angle = Math.PI / 4 * i
                    val cx = kotlin.math.cos(angle).toFloat()
                    val sy = kotlin.math.sin(angle).toFloat()
                    drawLine(
                        color = color,
                        start = Offset(center.x + cx * w * 0.32f, center.y + sy * h * 0.32f),
                        end = Offset(center.x + cx * w * 0.45f, center.y + sy * h * 0.45f),
                        strokeWidth = stroke,
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                }
            }
            2 -> {
                val path = Path()
                for (i in 0 until 6) {
                    val angle = Math.PI / 3 * i - Math.PI / 2
                    val x = center.x + kotlin.math.cos(angle).toFloat() * w * 0.38f
                    val y = center.y + kotlin.math.sin(angle).toFloat() * h * 0.38f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
                drawPath(path, color = color, style = Stroke(stroke))
                drawCircle(color = color, radius = w * 0.10f, center = center)
            }
            else -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.64f),
                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                    style = Stroke(stroke),
                )
                val play = Path()
                play.moveTo(w * 0.42f, h * 0.36f)
                play.lineTo(w * 0.42f, h * 0.64f)
                play.lineTo(w * 0.66f, h * 0.5f)
                play.close()
                drawPath(play, color = color, style = Stroke(stroke))
            }
        }
    }
}

@Composable
private fun ReaderDockTab(modifier: Modifier = Modifier, label: String, iconKind: Int, color: Color, onClick: () -> Unit) {
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ReaderDockIcon(iconKind, color)
        Spacer(Modifier.height(3.dp))
        Text(label, color = color, fontSize = 11.sp)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NovelReaderDialog(
    book: TomatoBook,
    onDismiss: () -> Unit,
    onRequestLogin: (() -> Unit)? = null,
    initialChapterItemId: String? = null,
    initialParaIndex: Int = -1,
    skipProgressRecord: Boolean = false,
    openParaCommentOnLoad: Boolean = false,
    initialFocusCommentId: String? = null,
) {
    var directory by remember(book.id) { mutableStateOf<TomatoDirectory?>(null) }
    var loadingDirectory by remember(book.id) { mutableStateOf(true) }
    var error by remember(book.id) { mutableStateOf<String?>(null) }
    val jumpChapterId = initialChapterItemId?.trim().orEmpty()
    val hasSavedProgress = remember(book.id) { !skipProgressRecord && TomatoAccountManager.hasReadingProgress(book.id) }
    var chapterIndex by remember(book.id) { mutableIntStateOf(TomatoAccountManager.readingProgress(book.id)) }
    var content by remember(book.id, chapterIndex) { mutableStateOf<TomatoChapterContent?>(null) }
    var loadingContent by remember(book.id, chapterIndex) { mutableStateOf(false) }
    var contentError by remember(book.id, chapterIndex) { mutableStateOf<String?>(null) }
    var showCatalog by remember { mutableStateOf(false) }
    var showHome by remember(book.id) { mutableStateOf(!skipProgressRecord && jumpChapterId.isEmpty() && !hasSavedProgress) }
    var progressChecked by remember(book.id) { mutableStateOf(skipProgressRecord || jumpChapterId.isNotEmpty() || hasSavedProgress) }
    var pendingRestorePara by remember(book.id) {
        mutableIntStateOf(
            if (initialParaIndex >= 0) {
                initialParaIndex
            } else if (!skipProgressRecord && hasSavedProgress) {
                TomatoAccountManager.readingParagraphProgress(book.id)
            } else {
                -1
            }
        )
    }
    var pendingPagePara by remember(book.id) { mutableIntStateOf(-1) }
    var pendingCloudPageRate by remember(book.id) { mutableFloatStateOf(-1f) }
    var pendingCloudTs by remember(book.id) { mutableStateOf(0L) }
    var cloudSyncTick by remember(book.id) { mutableIntStateOf(0) }
    var progressBaseline by remember(book.id) { mutableStateOf("") }
    var openHistoryReported by remember(book.id) { mutableStateOf(false) }
    var cloudProgressMissing by remember(book.id) { mutableStateOf(false) }
    var showBookDetail by remember(book.id) { mutableStateOf(false) }
    var homeDragTotal by remember { mutableStateOf(0f) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val swipeThreshold = with(LocalDensity.current) { 56.dp.toPx() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val density = LocalDensity.current
    val repository = LocalContentRepository.current
    val player = LocalPhonePlayer.current

    var settings by remember { mutableStateOf(loadNovelReaderSettings(context)) }
    val updateSettings: (NovelReaderSettings) -> Unit = { next ->
        settings = next
        saveNovelReaderSettings(context, next)
    }
    val fonts = remember { loadReaderFonts(context) }
    var menuVisible by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showFonts by remember { mutableStateOf(false) }
    var showAdaptation by remember { mutableStateOf(false) }
    var adaptation by remember(book.id) { mutableStateOf<TomatoAdaptation?>(null) }
    var adaptationDetails by remember(book.id) { mutableStateOf<Map<String, Detail>>(emptyMap()) }
    var adaptationLoading by remember(book.id) { mutableStateOf(false) }
    var adaptationPlay by remember { mutableStateOf<AdaptationPlayTarget?>(null) }
    var inShelf by remember(book.id) { mutableStateOf(false) }
    var shelfBusy by remember { mutableStateOf(false) }
    var showDownloadConfirm by remember { mutableStateOf(false) }
    var downloadProgress by remember(book.id) { mutableStateOf<BookDownloadProgress?>(null) }
    var paraCommentIndex by remember { mutableStateOf<Int?>(null) }
    var paraEmojiOpen by remember { mutableStateOf(false) }
    var paraDraftImages by remember { mutableStateOf<List<ParaDraftImage>>(emptyList()) }
    val paraImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val draft =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("读取图片失败")
                            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("图片解析失败")
                            val maxDim = 1280
                            val ratio = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height))
                            val scaled =
                                if (ratio < 1f) {
                                    Bitmap.createScaledBitmap(
                                        bitmap,
                                        (bitmap.width * ratio).toInt().coerceAtLeast(1),
                                        (bitmap.height * ratio).toInt().coerceAtLeast(1),
                                        true,
                                    )
                                } else {
                                    bitmap
                                }
                            val out = java.io.ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                            ParaDraftImage(out.toByteArray(), scaled.width, scaled.height, scaled)
                        }.getOrNull()
                    }
                if (draft != null) {
                    if (paraDraftImages.size >= 9) {
                        Toast.makeText(context, "最多添加 9 张图片", Toast.LENGTH_SHORT).show()
                    } else {
                        paraDraftImages = paraDraftImages + draft
                    }
                } else {
                    Toast.makeText(context, "图片读取失败", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    var pendingChapterEntryLast by remember(book.id) { mutableStateOf(false) }
    var pendingScrollToEnd by remember(book.id) { mutableStateOf(false) }
    var pendingOpenParaComment by remember(book.id) { mutableStateOf(openParaCommentOnLoad && initialParaIndex >= 0) }
    var paraFocusCommentId by remember(book.id) { mutableStateOf("") }
    val paraCommentScroll = rememberScrollState()
    val paraFocusRequester = remember { BringIntoViewRequester() }
    var expandedParaReplies by remember(paraCommentIndex) { mutableStateOf(setOf<String>()) }
    var loadedParaReplies by remember(paraCommentIndex) { mutableStateOf<Map<String, List<TomatoParagraphReply>>>(emptyMap()) }
    var loadingParaReplyId by remember(paraCommentIndex) { mutableStateOf<String?>(null) }
    var paraReplyErrors by remember(paraCommentIndex) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var paraComments by remember(book.id) { mutableStateOf<List<TomatoParagraphComment>>(emptyList()) }
    var paraCommentsLoading by remember { mutableStateOf(false) }
    var paraCommentsTotal by remember { mutableIntStateOf(0) }
    var paraCounts by remember(book.id, chapterIndex) { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var selectionParagraphIndex by remember { mutableStateOf<Int?>(null) }
    var selectionText by remember { mutableStateOf("") }
    var selectionBounds by remember { mutableStateOf<android.graphics.RectF?>(null) }
    var readerRootWindowX by remember { mutableStateOf(0f) }
    var readerRootWindowY by remember { mutableStateOf(0f) }
    var readerRootWidth by remember { mutableStateOf(0) }
    var readerRootHeight by remember { mutableStateOf(0) }
    var selectionClearTick by remember { mutableIntStateOf(0) }
    var paraCommentText by remember { mutableStateOf("") }
    var paraCommentGroupId by remember(book.id) { mutableStateOf("") }
    var paraCommentBusy by remember { mutableStateOf(false) }
    var paraCommentError by remember { mutableStateOf<String?>(null) }
    var viewportW by remember { mutableIntStateOf(0) }
    var viewportH by remember { mutableIntStateOf(0) }
    var flipPage by remember { mutableIntStateOf(0) }
    var pageTurnTarget by remember { mutableStateOf<Int?>(null) }
    var pageTurnDir by remember { mutableIntStateOf(0) }
    val pageTurnProgress = remember { Animatable(0f) }
    var reversedCatalog by remember { mutableStateOf(false) }
    var seekChapter by remember { mutableFloatStateOf(chapterIndex.toFloat()) }

    val isAudioAdaptation: (TomatoAdaptationOther) -> Boolean = { o ->
        val s = "${o.contentType} ${o.title} ${o.subTitle}"
        s.contains("真人讲书") || s.contains("真人听书") || s.contains("讲书") || s.contains("听书")
    }
    val closeAdaptationPlayback: () -> Unit = {
        player?.let { pl ->
            pl.saveProgress()
            pl.stop()
        }
        adaptationPlay = null
        showAdaptation = true
        showSettings = false
        showCatalog = false
        showFonts = false
        menuVisible = false
        paraCommentIndex = null
        selectionParagraphIndex = null
        selectionText = ""
        selectionClearTick++
    }

    BackHandler {
        when {
            showBookDetail -> showBookDetail = false
            adaptationPlay != null -> closeAdaptationPlayback()
            paraCommentIndex != null -> paraCommentIndex = null
            showFonts -> showFonts = false
            showSettings -> showSettings = false
            showAdaptation -> showAdaptation = false
            showCatalog -> showCatalog = false
            menuVisible -> menuVisible = false
            else -> onDismiss()
        }
    }

    LaunchedEffect(book.id, TomatoAccountManager.signedIn) {
        if (!TomatoAccountManager.signedIn) {
            loadingDirectory = false
            progressChecked = true
            error = "请先登录番茄账号"
            return@LaunchedEffect
        }
        loadingDirectory = true
        error = null
        val result = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.directory(book.id) } }
        result.onSuccess { dir ->
            directory = dir
            if (dir.chapters.isNotEmpty()) {
                chapterIndex = chapterIndex.coerceIn(0, dir.chapters.size - 1)
                if (jumpChapterId.isNotEmpty()) {
                    val targetIdx = dir.chapters.indexOfFirst { it.itemId == jumpChapterId }
                    if (targetIdx >= 0) {
                        chapterIndex = targetIdx
                        pendingRestorePara = initialParaIndex
                        pendingCloudPageRate = -1f
                        pendingCloudTs = 0L
                        progressBaseline = "$targetIdx:${initialParaIndex.coerceAtLeast(0)}"
                        showHome = false
                    }
                }
            }
        }.onFailure { error = it.message ?: "原著目录加载失败" }
        loadingDirectory = false
        val loadedDir = directory
        if (skipProgressRecord || jumpChapterId.isNotEmpty()) {
            progressChecked = true
        } else if (loadedDir != null && loadedDir.chapters.isNotEmpty()) {
            val cloud =
                withContext(Dispatchers.IO) {
                    runCatching { TomatoAccountManager.cloudReadingProgress(book.id) }.getOrNull()
                }
            val localTs = TomatoAccountManager.readingProgressTimestamp(book.id)
            val localHas = hasSavedProgress && chapterIndex in loadedDir.chapters.indices
            val cloudNewer = cloud != null && cloud.readAtMs > localTs
            cloudProgressMissing = cloud == null
            if (cloud != null && (!localHas || cloudNewer || localTs == 0L)) {
                chapterIndex = cloud.chapterIndex.coerceIn(0, loadedDir.chapters.size - 1)
                pendingRestorePara = -1
                pendingCloudPageRate = cloud.pageProgressRate
                pendingCloudTs = cloud.readAtMs
                showHome = false
            } else if (localHas && (cloud == null || localTs > cloud.readAtMs)) {
                // 本地进度比云端新（或云端还没有），稍后上传到番茄账号。
                cloudSyncTick++
            }
        }
        progressChecked = true
    }

    LaunchedEffect(book.id, TomatoAccountManager.signedIn, directory != null) {
        if (!TomatoAccountManager.signedIn || directory == null) return@LaunchedEffect
        inShelf = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.shelfContains(book.id) }.getOrDefault(false) }
        val searchTitle = directory?.book?.title?.trim().orEmpty().ifBlank { book.title.trim() }
        adaptation =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.relatedVideo(book.id, query = searchTitle) }.getOrNull()
            }
    }

    DisposableEffect(book.id) {
        val current =
            TomatoAccountManager.addDownloadListener(book.id) { p ->
                val wasRunning = downloadProgress?.running == true
                downloadProgress = p
                if (p.running || p.done > 0 || p.total > 0) inShelf = true
                if (wasRunning && !p.running) {
                    val msg =
                        when {
                            p.failed > 0 -> "下载完成，${p.failed} 章失败"
                            p.message == "下载完成" -> "本书全部章节已下载"
                            else -> p.message.ifBlank { "下载结束" }
                        }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            }
        if (current != null) {
            downloadProgress = current
            if (current.running || current.done > 0 || current.total > 0) inShelf = true
        }
        onDispose { TomatoAccountManager.removeDownloadListener(book.id) }
    }

    LaunchedEffect(adaptation, repository) {
        val ad = adaptation ?: return@LaunchedEffect
        val repo = repository ?: return@LaunchedEffect
        val wanted = buildList {
            ad.versions.forEach { v ->
                val id = v.videoVersionId.trim()
                if (id.matches(Regex("[0-9]{6,30}"))) add(id to v.title)
            }
            ad.others.filterNot(isAudioAdaptation).forEach { o ->
                val id = o.videoSeriesId.trim()
                if (id.matches(Regex("[0-9]{6,30}"))) add(id to o.title)
            }
        }.distinctBy { it.first }
        if (wanted.isEmpty()) {
            adaptationDetails = emptyMap()
            adaptationLoading = false
            return@LaunchedEffect
        }
        adaptationLoading = true
        val fetched =
            withContext(Dispatchers.IO) {
                coroutineScope {
                    wanted.map { (id, title) ->
                        async {
                            val detail = runCatching { repo.detail(Series(id, title)) }.getOrNull()
                            if (detail == null || detail.episodes.isEmpty()) {
                                null
                            } else {
                                id to detail.copy(series = detail.series.copy(id = id, title = detail.series.title.ifBlank { title }))
                            }
                        }
                    }.awaitAll().filterNotNull().toMap()
                }
            }
        adaptationDetails = fetched
        adaptationLoading = false
    }

    LaunchedEffect(adaptationPlay) {
        val target = adaptationPlay ?: return@LaunchedEffect
        val pl = player ?: return@LaunchedEffect
        pl.playContext = PlayContext.PLAYER
        pl.homeUpcomingProvider = null
        pl.setPlayQueue({ target.queue }, target.series.id)
        pl.rememberDetail(target.series, target.detail)
        val vid = target.detail.episodes.getOrNull(target.episodeIndex).orEmpty()
        if (pl.currentSeries?.id != target.series.id || pl.currentVid != vid) {
            pl.play(target.series, target.detail, target.episodeIndex, target.positionMs, autoPlay = true)
        }
    }

    LaunchedEffect(directory, chapterIndex, showHome) {
        if (showHome) return@LaunchedEffect
        val dir = directory ?: return@LaunchedEffect
        val chapter = dir.chapters.getOrNull(chapterIndex) ?: return@LaunchedEffect
        // 翻章（没有待恢复位置）时重置页位置；从下一章第一页回翻时由 pendingChapterEntryLast 定位到上一章末页。
        if (pendingCloudPageRate < 0f && pendingRestorePara <= 0 && !pendingChapterEntryLast) {
            flipPage = 0
            pendingPagePara = -1
        }
        loadingContent = true
        contentError = null
        content = null
        val result =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.chapterContent(book.id, chapter.itemId) }
            }
        result.onSuccess { content = it }
            .onFailure { contentError = it.message ?: "正文加载失败" }
        loadingContent = false
        if (result.isSuccess) {
            val paragraphCount = result.getOrNull()?.paragraphs?.size ?: 0
            val restore = pendingRestorePara
            val cloudRate = pendingCloudPageRate
            val cloudTs = pendingCloudTs
            val enterLast = pendingChapterEntryLast
            pendingChapterEntryLast = false
            pendingRestorePara = -1
            pendingCloudPageRate = -1f
            pendingCloudTs = 0L
            val targetPara =
                when {
                    cloudRate >= 0f && paragraphCount > 0 ->
                        (cloudRate * paragraphCount).toInt().coerceIn(0, paragraphCount - 1)
                    restore > 0 && paragraphCount > 0 -> restore.coerceIn(0, paragraphCount - 1)
                    enterLast && paragraphCount > 0 -> paragraphCount - 1
                    else -> 0
                }
            val needRestore = cloudRate >= 0f || restore > 0
            if (!skipProgressRecord) {
                val prevBaseline = progressBaseline
                TomatoAccountManager.saveReadingProgress(
                    book.id,
                    chapterIndex,
                    targetPara,
                    if (cloudTs > 0L) cloudTs else System.currentTimeMillis(),
                )
                progressBaseline = "$chapterIndex:$targetPara"
                if (prevBaseline.isNotEmpty() && prevBaseline.substringBefore(':') != chapterIndex.toString()) {
                    cloudSyncTick++
                } else if (prevBaseline.isEmpty() && cloudProgressMissing) {
                    cloudSyncTick++
                }
            }
            if (needRestore) {
                if (settings.paging == 1) {
                    pendingPagePara = targetPara
                } else {
                    listState.scrollToItem(targetPara)
                    flipPage = 0
                }
            } else if (enterLast) {
                if (settings.paging == 1) {
                    flipPage = 0
                    pendingPagePara = targetPara
                } else {
                    flipPage = 0
                    pendingScrollToEnd = true
                }
            } else {
                listState.scrollToItem(0)
                flipPage = 0
            }
            paraCommentIndex = null
            paraCounts = emptyMap()
            if (pendingOpenParaComment) {
                pendingOpenParaComment = false
                paraCommentIndex = targetPara
                paraFocusCommentId = initialFocusCommentId?.trim().orEmpty()
                paraCommentText = ""
                paraCommentError = null
                menuVisible = false
                selectionParagraphIndex = null
                selectionText = ""
                selectionClearTick++
            }
        }
    }

    LaunchedEffect(pendingScrollToEnd, content) {
        if (pendingScrollToEnd) {
            val c = content ?: return@LaunchedEffect
            val last = (c.paragraphs.size - 1).coerceAtLeast(0)
            runCatching { listState.scrollToItem(last) }
            pendingScrollToEnd = false
        }
    }

    LaunchedEffect(chapterIndex, content != null, directory) {
        val ch = directory?.chapters?.getOrNull(chapterIndex) ?: return@LaunchedEffect
        if (content == null) return@LaunchedEffect
        // 预取相邻章节正文，翻页/翻章时直接命中缓存。
        val dir = directory
        if (dir != null) {
            scope.launch(Dispatchers.IO) {
                listOf(chapterIndex + 1, chapterIndex - 1).forEach { idx ->
                    val neighbor = dir.chapters.getOrNull(idx) ?: return@forEach
                    runCatching { TomatoAccountManager.chapterContent(book.id, neighbor.itemId) }
                }
            }
        }
        val counts =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.paragraphCommentCounts(book.id, ch.itemId, ch.version) }.getOrDefault(emptyMap())
            }
        if (directory?.chapters?.getOrNull(chapterIndex)?.itemId == ch.itemId) paraCounts = counts
    }

    LaunchedEffect(paraCommentIndex) {
        if (paraCommentIndex != null) {
            runCatching { TomatoAccountManager.refreshProfile() }
        }
    }

    LaunchedEffect(paraCommentIndex, chapterIndex, directory) {
        val idx = paraCommentIndex ?: return@LaunchedEffect
        val ch = directory?.chapters?.getOrNull(chapterIndex) ?: return@LaunchedEffect
        paraCommentsLoading = true
        paraComments = emptyList()
        val result =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.paragraphComments(book.id, ch.itemId, ch.version, idx, 0, 20) }.getOrNull()
            }
        if (result != null) {
            paraComments = result.items
            paraCommentsTotal = if (result.count > 0) result.count else result.items.size
            if (result.groupId.isNotBlank()) paraCommentGroupId = result.groupId
        } else {
            paraComments = emptyList()
            paraCommentsTotal = paraCounts[idx] ?: 0
        }
        paraCommentsLoading = false
    }

    fun containsReplyId(list: List<TomatoParagraphReply>, id: String): Boolean =
        list.any { it.id == id || containsReplyId(it.subReplies, id) }

    LaunchedEffect(paraComments, paraFocusCommentId, paraCommentIndex, chapterIndex, directory) {
        val targetId = paraFocusCommentId
        if (targetId.isBlank() || paraComments.isEmpty() || paraCommentIndex == null) return@LaunchedEffect
        if (paraComments.any { it.id == targetId }) return@LaunchedEffect
        val directParent = paraComments.firstOrNull { containsReplyId(it.replies, targetId) }
        if (directParent != null) {
            expandedParaReplies = expandedParaReplies + directParent.id
            if (directParent.id !in loadedParaReplies) {
                loadedParaReplies = loadedParaReplies + (directParent.id to directParent.replies)
            }
            return@LaunchedEffect
        }
        // 回复可能藏在某条评论的回复/子回复里，逐条拉取后再展开。
        for (c in paraComments) {
            if (c.replyCount <= 0 && c.replies.isEmpty()) continue
            val existing = loadedParaReplies[c.id]
            val replies =
                if (existing != null) {
                    existing
                } else {
                    val fetched =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                TomatoAccountManager.paragraphReplies(book.id, c.id, c.groupId, c.serviceId)
                            }.getOrNull()
                        }
                    if (fetched == null) continue
                    loadedParaReplies = loadedParaReplies + (c.id to fetched.items)
                    fetched.items
                }
            if (containsReplyId(replies, targetId)) {
                expandedParaReplies = expandedParaReplies + c.id
                break
            }
        }
    }

    LaunchedEffect(paraFocusCommentId, expandedParaReplies, loadedParaReplies, paraComments, paraCommentIndex) {
        if (paraFocusCommentId.isNotBlank() && paraCommentIndex != null) {
            delay(180)
            runCatching { paraFocusRequester.bringIntoView() }
        }
    }

    LaunchedEffect(settings.paging) { flipPage = 0 }
    LaunchedEffect(chapterIndex, content, settings.paging, settings.pageTurnAnim) {
        pageTurnTarget = null
        pageTurnDir = 0
        pageTurnProgress.snapTo(0f)
    }
    LaunchedEffect(chapterIndex, directory?.chapters?.size) {
        seekChapter = chapterIndex.toFloat()
    }

    val activeBook = directory?.book ?: book
    val themeBg = ReaderThemeBgs[settings.theme.coerceIn(0, ReaderThemeBgs.lastIndex)]
    val night = settings.theme == 3
    val themeText = if (night) Color(0xFFBFBFBF) else Color(0xFF222222)
    val themeDim = if (night) Color(0xFF8C8C8C) else Color(0xFF8A8378)
    val barBg = if (night) Color(0xFF141414) else themeBg
    val accent = Color(0xFFCC5533)
    val lineFactor = 1.2f + settings.lineLevel.coerceIn(1, 6) * 0.2f
    val lineHeightSp = settings.fontSize * lineFactor
    val paragraphGap = settings.paraLevel.coerceIn(1, 6) * 6 - 2
    val selectedFont = fonts.firstOrNull { it.id == settings.fontId }
    val paragraphTypeface = remember(settings.fontId, fonts) { readerTypeface(context, selectedFont) }
    val paragraphs = content?.paragraphs.orEmpty()
    val inlineChapterTitle = content?.title?.trim().orEmpty()
    val hasInlineChapterTitle =
        paragraphs.isNotEmpty() && inlineChapterTitle.isNotBlank() && paragraphs[0].trim() == inlineChapterTitle
    val fontSizePx = with(density) { settings.fontSize.sp.toPx() }
    val paragraphGapPx = with(density) { paragraphGap.dp.toPx() }
    val horizontalPadPx = with(density) { 44.dp.toPx() }
    val pages: List<List<ReaderPageChunk>> =
        remember(paragraphs, hasInlineChapterTitle, fontSizePx, lineFactor, paragraphTypeface, paragraphGapPx, horizontalPadPx, viewportW, viewportH, settings.paging) {
            if (settings.paging != 1) {
                emptyList()
            } else if (paragraphs.isEmpty()) {
                listOf(emptyList())
            } else {
                val out = mutableListOf<List<ReaderPageChunk>>()
                val availH = (viewportH - paragraphGapPx - 8f).coerceAtLeast(120f)
                val textWidth = (viewportW - horizontalPadPx).toInt().coerceAtLeast(1)
                val paint =
                    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        textSize = fontSizePx
                        typeface = paragraphTypeface ?: Typeface.DEFAULT
                    }
                var page = mutableListOf<ReaderPageChunk>()
                var used = 0f
                fun flushPage() {
                    if (page.isNotEmpty()) {
                        out += page.toList()
                        page = mutableListOf()
                        used = 0f
                    }
                }
                paragraphs.forEachIndexed { idx, paragraph ->
                    if (idx == 0 && hasInlineChapterTitle) {
                        val titleH = fontSizePx * 2.05f + paragraphGapPx * 2f
                        if (page.isNotEmpty() && used + titleH > availH) flushPage()
                        page += ReaderPageChunk(idx, paragraph, true, false, true)
                        used += titleH
                        return@forEachIndexed
                    }
                    val display = "\u3000\u3000$paragraph"
                    val layout =
                        runCatching {
                            StaticLayout.Builder.obtain(display, 0, display.length, paint, textWidth)
                                .setIncludePad(false)
                                .setLineSpacing(0f, lineFactor)
                                .build()
                        }.getOrNull()
                    if (layout == null || layout.lineCount <= 0) {
                        val h = fontSizePx * 3f + paragraphGapPx
                        if (page.isNotEmpty() && used + h > availH) flushPage()
                        page += ReaderPageChunk(idx, display, true, false, true)
                        used += h
                        return@forEachIndexed
                    }
                    var line = 0
                    while (line < layout.lineCount) {
                        val startLine = line
                        var endLine = line
                        var chunkH = 0f
                        while (endLine < layout.lineCount) {
                            val lh = (layout.getLineBottom(endLine) - layout.getLineTop(endLine)).toFloat()
                            val gapAfter = if (endLine == layout.lineCount - 1) paragraphGapPx else 0f
                            if (endLine > startLine && used + chunkH + lh + gapAfter > availH) break
                            if (endLine == startLine && page.isNotEmpty() && used + lh + gapAfter > availH) {
                                flushPage()
                            }
                            chunkH += lh
                            endLine++
                        }
                        if (endLine == startLine) endLine = startLine + 1
                        val startOff = layout.getLineStart(startLine).coerceIn(0, display.length)
                        val endOff = layout.getLineEnd(endLine - 1).coerceIn(startOff, display.length)
                        val isLast = endLine >= layout.lineCount
                        val chunkText = display.substring(startOff, endOff)
                        page += ReaderPageChunk(idx, chunkText, true, startLine > 0, isLast)
                        used += chunkH + if (isLast) paragraphGapPx else 0f
                        if (used > availH) flushPage()
                        line = endLine
                    }
                }
                flushPage()
                if (out.isEmpty()) out += emptyList<ReaderPageChunk>()
                out
            }
        }
    val currentPage = flipPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    LaunchedEffect(pages, pendingPagePara, content, settings.paging) {
        if (settings.paging == 1 && pendingPagePara >= 0 && content != null && pages.isNotEmpty()) {
            val target =
                pages.indexOfFirst { p -> p.any { it.idx == pendingPagePara } }
                    .let { if (it < 0) pages.indexOfLast { p -> p.isNotEmpty() && p.first().idx <= pendingPagePara } else it }
            if (target >= 0) flipPage = target
            pendingPagePara = -1
        }
    }
    // 打开书籍即上报一次番茄阅读历史（read_progress/upload），使该书立刻出现在历史里；
    // 从消息回复打开并直接定位到回复评论位置时（skipProgressRecord=true）不上报。
    LaunchedEffect(
        book.id,
        TomatoAccountManager.signedIn,
        progressChecked,
        showHome,
        directory,
        content,
        loadingContent,
    ) {
        if (skipProgressRecord || openHistoryReported || !TomatoAccountManager.signedIn) return@LaunchedEffect
        if (!progressChecked) return@LaunchedEffect
        val dir = directory ?: return@LaunchedEffect
        if (dir.chapters.isEmpty()) return@LaunchedEffect
        if (!showHome && (loadingContent || content == null)) return@LaunchedEffect
        val chIdx = chapterIndex.coerceIn(0, dir.chapters.size - 1)
        val ch = dir.chapters.getOrNull(chIdx) ?: return@LaunchedEffect
        val baselinePara =
            progressBaseline.substringAfter(':', "").toIntOrNull()
                ?.takeIf { progressBaseline.substringBefore(':') == chIdx.toString() }
        val paraIndex =
            when {
                !showHome && baselinePara != null -> baselinePara
                !showHome && settings.paging == 1 -> pages.getOrNull(currentPage)?.firstOrNull()?.idx ?: 0
                !showHome -> listState.firstVisibleItemIndex.coerceAtLeast(0)
                else -> TomatoAccountManager.readingParagraphProgress(book.id).coerceAtLeast(0)
            }
        openHistoryReported = true
        val paraCount = content?.paragraphs?.size?.takeIf { it > 0 } ?: 1
        val ok =
            withContext(Dispatchers.IO) {
                runCatching {
                    TomatoAccountManager.uploadReadingProgress(
                        book.id,
                        ch.itemId,
                        chIdx,
                        dir.chapters.size,
                        paraIndex,
                        paraCount,
                    )
                }.getOrDefault(false)
            }
        if (!ok) cloudSyncTick++
    }
    LaunchedEffect(content, settings.paging, currentPage, chapterIndex) {
        if (skipProgressRecord) return@LaunchedEffect
        if (content != null && settings.paging == 1 && pendingPagePara < 0) {
            val para = pages.getOrNull(currentPage)?.firstOrNull()?.idx ?: 0
            val key = "$chapterIndex:$para"
            if (key != progressBaseline && pendingCloudPageRate < 0f && pendingRestorePara < 0) {
                TomatoAccountManager.saveReadingProgress(book.id, chapterIndex, para)
                progressBaseline = key
                cloudSyncTick++
            }
        }
    }
    LaunchedEffect(content, settings.paging, chapterIndex, listState) {
        if (skipProgressRecord) return@LaunchedEffect
        if (content != null && settings.paging != 1) {
            var firstEmit = true
            snapshotFlow { listState.firstVisibleItemIndex }.collect { idx ->
                if (firstEmit) {
                    firstEmit = false
                } else if (idx >= 0 && pendingRestorePara < 0 && pendingCloudPageRate < 0f) {
                    val key = "$chapterIndex:$idx"
                    if (key != progressBaseline) {
                        TomatoAccountManager.saveReadingProgress(book.id, chapterIndex, idx)
                        progressBaseline = key
                        cloudSyncTick++
                    }
                }
            }
        }
    }
    LaunchedEffect(cloudSyncTick) {
        if (skipProgressRecord || cloudSyncTick <= 0) return@LaunchedEffect
        delay(1500)
        val dir = directory ?: return@LaunchedEffect
        val ch = dir.chapters.getOrNull(chapterIndex) ?: return@LaunchedEffect
        val contentNow = content ?: return@LaunchedEffect
        val paraCount = contentNow.paragraphs.size
        val paraIndex =
            if (settings.paging == 1) {
                pages.getOrNull(currentPage)?.firstOrNull()?.idx ?: 0
            } else {
                listState.firstVisibleItemIndex.coerceAtLeast(0)
            }
        withContext(Dispatchers.IO) {
            runCatching {
                TomatoAccountManager.uploadReadingProgress(
                    book.id,
                    ch.itemId,
                    chapterIndex,
                    dir.chapters.size,
                    paraIndex,
                    paraCount,
                )
            }
        }
    }
    fun startPageTurn(targetPage: Int, direction: Int) {
        if (pageTurnTarget != null || targetPage !in pages.indices || targetPage == currentPage) return
        if (!settings.pageTurnAnim) {
            flipPage = targetPage
            return
        }
        pageTurnDir = direction
        pageTurnTarget = targetPage
        scope.launch {
            pageTurnProgress.snapTo(0f)
            pageTurnProgress.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
            if (pageTurnTarget == targetPage) {
                flipPage = targetPage
                pageTurnTarget = null
                pageTurnDir = 0
                pageTurnProgress.snapTo(0f)
            }
        }
    }
    val handleReaderTap: (Float, Float) -> Unit = tap@{ rawX, rawY ->
        if (pageTurnTarget != null) return@tap
        val dm = context.resources.displayMetrics
        val rootW = readerRootWidth.takeIf { it > 0 } ?: dm.widthPixels.coerceAtLeast(1)
        val rootH = readerRootHeight.takeIf { it > 0 } ?: dm.heightPixels.coerceAtLeast(1)
        val localX = rawX - (if (readerRootWidth > 0) readerRootWindowX else 0f)
        val localY = rawY - (if (readerRootHeight > 0) readerRootWindowY else 0f)
        val horizontal = settings.paging == 1
        // 番茄原包横向翻页：左 1/3 上一页，中 1/3 菜单，右 1/3 下一页；
        // 上下翻页模式：上 30% 上一页，30%~65% 菜单，下 35% 下一页。
        val leftEdge = if (horizontal) rootW / 3f else rootH * 0.30f
        val rightEdge = if (horizontal) rootW * 2f / 3f else rootH * 0.65f
        val tapPos = if (horizontal) localX else localY
        val inMiddle = tapPos >= leftEdge && tapPos < rightEdge
        if (menuVisible) {
            // 菜单显示时：点击菜单外任意区域都收起菜单（不翻页）。
            menuVisible = false
            showSettings = false
            showCatalog = false
            showAdaptation = false
        } else if (inMiddle) {
            // 唤出菜单：横向模式下为整页宽度中间 1/3。
            menuVisible = true
            showSettings = false
            showCatalog = false
            showAdaptation = false
        } else if (content != null && !loadingContent) {
            val goNext = tapPos >= rightEdge
            showSettings = false
            showCatalog = false
            showAdaptation = false
            selectionParagraphIndex = null
            selectionText = ""
            selectionClearTick++
            val totalChapters = directory?.chapters?.size ?: 0
            if (settings.paging == 1) {
                if (pages.isNotEmpty() && pages.any { it.isNotEmpty() }) {
                    if (goNext) {
                        if (currentPage < pages.size - 1) startPageTurn(currentPage + 1, 1)
                        else if (chapterIndex < totalChapters - 1) {
                            pendingChapterEntryLast = false
                            chapterIndex++
                        }
                    } else {
                        if (currentPage > 0) startPageTurn(currentPage - 1, -1)
                        else if (chapterIndex > 0) {
                            pendingChapterEntryLast = true
                            chapterIndex--
                        } else {
                            // 第一章第一页的上一页：返回书籍详情页。
                            showBookDetail = true
                            menuVisible = false
                        }
                    }
                }
            } else {
                val totalParagraphs = content?.paragraphs?.size ?: 0
                scope.launch {
                    val info = listState.layoutInfo
                    val last = info.visibleItemsInfo.lastOrNull()
                    val atBottom =
                        last == null ||
                            (last.index >= totalParagraphs - 1 && last.offset + last.size <= info.viewportEndOffset + 4)
                    val atTop =
                        listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                    if (goNext) {
                        if (totalParagraphs > 0 && !atBottom) {
                            listState.animateScrollBy(viewportH.coerceAtLeast(1) * 0.82f)
                        } else if (chapterIndex < totalChapters - 1) {
                            pendingChapterEntryLast = false
                            chapterIndex++
                        }
                    } else {
                        if (totalParagraphs > 0 && !atTop) {
                            listState.animateScrollBy(-viewportH.coerceAtLeast(1) * 0.82f)
                        } else if (chapterIndex > 0) {
                            pendingChapterEntryLast = true
                            chapterIndex--
                        } else {
                            // 第一章第一页的上一页：返回书籍详情页。
                            showBookDetail = true
                            menuVisible = false
                        }
                    }
                }
            }
        }
    }

    val startAdaptationPlayback: (String) -> Unit = { rawId ->
        val id = rawId.trim()
        val detail = adaptationDetails[id]
        if (detail == null || detail.episodes.isEmpty()) {
            Toast.makeText(
                context,
                if (adaptationLoading) "正在加载剧集信息，请稍候" else "剧集加载失败，请稍后重试",
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            val series = detail.series.copy(id = id)
            val fixedDetail = detail.copy(series = series)
            val hist = LocalStore.historyFor(id)
            val idx = hist?.episodeIndex?.coerceIn(0, (fixedDetail.episodes.size - 1).coerceAtLeast(0)) ?: 0
            val pos = if (hist?.episodeIndex == idx) hist.positionMs else 0L
            val ad = adaptation
            val queue =
                buildList {
                    ad?.versions?.forEach { ver ->
                        val vid = ver.videoVersionId.trim()
                        adaptationDetails[vid]?.series?.let { add(it.copy(id = vid)) }
                    }
                    ad?.others?.filterNot(isAudioAdaptation)?.forEach { other ->
                        val sid = other.videoSeriesId.trim()
                        adaptationDetails[sid]?.series?.let { add(it.copy(id = sid)) }
                    }
                }.distinctBy { it.id }
            adaptationPlay = AdaptationPlayTarget(series, fixedDetail, idx, pos, queue)
        }
    }

    Dialog(
        onDismissRequest = {
            when {
                adaptationPlay != null -> closeAdaptationPlayback()
                paraCommentIndex != null -> paraCommentIndex = null
                showFonts -> showFonts = false
                showSettings -> showSettings = false
                showAdaptation -> showAdaptation = false
                showCatalog -> showCatalog = false
                menuVisible -> menuVisible = false
                else -> onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        if (adaptationPlay != null && player != null) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                PlayerScreen(
                    player = player,
                    onBack = closeAdaptationPlayback,
                )
            }
        } else if ((showHome && progressChecked && TomatoAccountManager.signedIn) || showBookDetail) {
            ReaderBookHome(
                book = book,
                onBack = { if (showBookDetail) showBookDetail = false else onDismiss() },
                onStartReading = { if (showBookDetail) showBookDetail = false else showHome = false },
                dragThresholdPx = swipeThreshold,
                dragTotal = homeDragTotal,
                onDragTotalChange = { homeDragTotal = it },
            )
        } else
        Box(
            Modifier
                .fillMaxSize()
                .background(themeBg)
                .onGloballyPositioned { coords ->
                    val pos = coords.localToWindow(Offset.Zero)
                    readerRootWindowX = pos.x
                    readerRootWindowY = pos.y
                    readerRootWidth = coords.size.width
                    readerRootHeight = coords.size.height
                },
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                when {
                    loadingDirectory -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) }
                    !TomatoAccountManager.signedIn -> Column(
                        Modifier.fillMaxSize().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(error ?: "请先登录番茄账号", color = themeText, fontSize = 15.sp)
                        if (onRequestLogin != null) {
                            Spacer(Modifier.height(14.dp))
                            Text(
                                "登录番茄账号",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).clickable(onClick = onRequestLogin).padding(horizontal = 22.dp, vertical = 10.dp),
                            )
                        }
                    }
                    directory == null -> Column(
                        Modifier.fillMaxSize().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(error ?: "原著暂不可读", color = themeText, fontSize = 15.sp)
                    }
                    else -> {
                        val dir = directory!!
                        val chapter = dir.chapters.getOrNull(chapterIndex)
                        val chapterTitle = chapter?.title ?: content?.title ?: ""
                        val headerBookName = activeBook.title.ifBlank { book.title }
                        val isFirstPage =
                            if (settings.paging == 1) {
                                currentPage == 0
                            } else {
                                listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 30
                            }
                        Column(Modifier.fillMaxWidth().weight(1f)) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (menuVisible) {
                                                menuVisible = false
                                                showSettings = false
                                                showCatalog = false
                                                showAdaptation = false
                                            }
                                        }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (isFirstPage) headerBookName else chapterTitle,
                                    color = themeDim,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            val readerBoxOrigin = remember { mutableStateOf(androidx.compose.ui.unit.IntOffset.Zero) }
                            val readerTapHandler by androidx.compose.runtime.rememberUpdatedState(handleReaderTap)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                                    .onSizeChanged {
                                        viewportW = it.width
                                        viewportH = it.height
                                    }
                                    .then(
                                        Modifier
                                            .onGloballyPositioned { coordinates ->
                                                val pos = coordinates.positionInWindow()
                                                readerBoxOrigin.value = androidx.compose.ui.unit.IntOffset(pos.x.toInt(), pos.y.toInt())
                                            }
                                            .pointerInput(Unit) {
                                                awaitEachGesture {
                                                    val down = awaitFirstDown(requireUnconsumed = true)
                                                    val up = waitForUpOrCancellation()
                                                    if (up != null && up.uptimeMillis - down.uptimeMillis < 400) {
                                                        val origin = readerBoxOrigin.value
                                                        readerTapHandler(origin.x + up.position.x, origin.y + up.position.y)
                                                    }
                                                }
                                            },
                                    ),
                            ) {
                                when {
                                    loadingContent -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent) }
                                    contentError != null -> Column(
                                        Modifier.fillMaxSize().padding(28.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(contentError ?: "正文加载失败", color = themeText, fontSize = 15.sp)
                                        Spacer(Modifier.height(12.dp))
                                        Text(
                                            "重试",
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(accent).clickable {
                                                scope.launch {
                                                    val item = chapter ?: return@launch
                                                    loadingContent = true
                                                    contentError = null
                                                    val r = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.chapterContent(book.id, item.itemId) } }
                                                    r.onSuccess { content = it }.onFailure { contentError = it.message ?: "正文加载失败" }
                                                    loadingContent = false
                                                }
                                            }.padding(horizontal = 18.dp, vertical = 8.dp),
                                        )
                                    }
                                    content != null -> {
                                        val text = content!!
                                        if (settings.paging == 1) {
                                            val turningPage = pageTurnTarget
                                            val baseRenderPage =
                                                if (turningPage != null && pageTurnDir < 0) turningPage else currentPage
                                            val overlayRenderPage =
                                                when {
                                                    turningPage == null -> null
                                                    pageTurnDir > 0 -> turningPage
                                                    else -> currentPage
                                                }
                                            Box(Modifier.fillMaxSize().clipToBounds()) {
                                                ReaderPagedPageContent(
                                                    chunks = pages.getOrNull(baseRenderPage).orEmpty(),
                                                    hasInlineChapterTitle = hasInlineChapterTitle,
                                                    fontSize = settings.fontSize,
                                                    lineFactor = lineFactor,
                                                    typeface = paragraphTypeface,
                                                    textColor = themeText,
                                                    dimColor = themeDim,
                                                    paragraphGap = paragraphGap,
                                                    paraCounts = paraCounts,
                                                    onTap = handleReaderTap,
                                                    onOpenComments = { idx ->
                                                        paraCommentIndex = idx
                                                        paraCommentText = ""
                                                        paraCommentError = null
                                                        menuVisible = false
                                                    },
                                                    onSelectionChanged = { idx, selected ->
                                                        if (selected.isNotEmpty()) {
                                                            selectionParagraphIndex = idx
                                                            selectionText = selected
                                                        } else if (selectionParagraphIndex == idx) {
                                                            selectionParagraphIndex = null
                                                            selectionText = ""
                                                            selectionBounds = null
                                                        }
                                                    },
                                                    onSelectionBounds = { rect -> if (rect != null) selectionBounds = rect },
                                                    clearSelectionTick = selectionClearTick,
                                                    modifier =
                                                        Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 22.dp)
                                                            .padding(top = 6.dp, bottom = 4.dp)
                                                            .pointerInput(settings.paging, currentPage, pages.size, chapterIndex, dir.chapters.size, selectionParagraphIndex, menuVisible, pageTurnTarget) {
                                                                var dragTotal = 0f
                                                                detectHorizontalDragGestures(
                                                                    onDragStart = { dragTotal = 0f },
                                                                    onHorizontalDrag = { change, amount ->
                                                                        change.consume()
                                                                        dragTotal += amount
                                                                    },
                                                                    onDragEnd = {
                                                                        val threshold = 56.dp.toPx()
                                                                        if (selectionParagraphIndex != null || menuVisible || content == null || loadingContent || pageTurnTarget != null) {
                                                                            dragTotal = 0f
                                                                        } else if (dragTotal <= -threshold) {
                                                                            if (currentPage < pages.size - 1) startPageTurn(currentPage + 1, 1)
                                                                            else if (chapterIndex < dir.chapters.size - 1) {
                                                                                pendingChapterEntryLast = false
                                                                                chapterIndex++
                                                                            }
                                                                        } else if (dragTotal >= threshold) {
                                                                            if (currentPage > 0) startPageTurn(currentPage - 1, -1)
                                                                            else if (chapterIndex > 0) {
                                                                                pendingChapterEntryLast = true
                                                                                chapterIndex--
                                                                            }
                                                                        }
                                                                        dragTotal = 0f
                                                                    },
                                                                    onDragCancel = { dragTotal = 0f },
                                                                )
                                                            },
                                                )
                                                if (overlayRenderPage != null) {
                                                    val progress = pageTurnProgress.value
                                                    val widthPx = viewportW.coerceAtLeast(1).toFloat()
                                                    // 覆盖翻页：下一页从右侧滑入盖住当前页；上一页时当前页向右滑出露出上一页。
                                                    val offsetX =
                                                        if (pageTurnDir > 0) (1f - progress) * widthPx
                                                        else progress * widthPx
                                                    ReaderPagedPageContent(
                                                        chunks = pages.getOrNull(overlayRenderPage).orEmpty(),
                                                        hasInlineChapterTitle = hasInlineChapterTitle,
                                                        fontSize = settings.fontSize,
                                                        lineFactor = lineFactor,
                                                        typeface = paragraphTypeface,
                                                        textColor = themeText,
                                                        dimColor = themeDim,
                                                        paragraphGap = paragraphGap,
                                                        paraCounts = paraCounts,
                                                        onTap = handleReaderTap,
                                                        onOpenComments = { idx ->
                                                            paraCommentIndex = idx
                                                            paraCommentText = ""
                                                            paraCommentError = null
                                                            menuVisible = false
                                                        },
                                                        onSelectionChanged = { idx, selected ->
                                                            if (selected.isNotEmpty()) {
                                                                selectionParagraphIndex = idx
                                                                selectionText = selected
                                                            } else if (selectionParagraphIndex == idx) {
                                                                selectionParagraphIndex = null
                                                                selectionText = ""
                                                                selectionBounds = null
                                                            }
                                                        },
                                                        onSelectionBounds = { rect -> if (rect != null) selectionBounds = rect },
                                                        clearSelectionTick = selectionClearTick,
                                                        modifier =
                                                            Modifier
                                                                .fillMaxSize()
                                                                .zIndex(1f)
                                                                .graphicsLayer { translationX = offsetX }
                                                                .background(themeBg)
                                                                .padding(horizontal = 22.dp)
                                                                .padding(top = 6.dp, bottom = 4.dp),
                                                    )
                                                }
                                            }
                                        } else {
                                            LazyColumn(
                                                state = listState,
                                                userScrollEnabled = !menuVisible,
                                                modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp),
                                                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 6.dp, bottom = 10.dp),
                                            ) {
                                                itemsIndexed(text.paragraphs) { idx, paragraph ->
                                                    if (idx == 0 && hasInlineChapterTitle) {
                                                        Text(
                                                            paragraph,
                                                            color = themeText,
                                                            fontSize = 22.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            lineHeight = 32.sp,
                                                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp),
                                                        )
                                                    } else {
                                                    ReaderParagraphItem(
                                                        index = idx,
                                                        text = paragraph,
                                                        fontSize = settings.fontSize,
                                                        lineFactor = lineFactor,
                                                        typeface = paragraphTypeface,
                                                        textColor = themeText,
                                                        dimColor = themeDim,
                                                        paragraphGap = paragraphGap,
                                                        commentCount = paraCounts[idx] ?: 0,
                                                        onTap = handleReaderTap,
                                                        onOpenComments = {
                                                            paraCommentIndex = idx
                                                            paraCommentText = ""
                                                            paraCommentError = null
                                                            menuVisible = false
                                                        },
                                                        onSelectionChanged = { selected ->
                                                            if (selected.isNotEmpty()) {
                                                                selectionParagraphIndex = idx
                                                                selectionText = selected
                                                            } else if (selectionParagraphIndex == idx) {
                                                                selectionParagraphIndex = null
                                                                selectionText = ""
                                                                selectionBounds = null
                                                            }
                                                        },
                                                        onSelectionBounds = { rect -> if (rect != null) selectionBounds = rect },
                                                        clearSelectionTick = selectionClearTick,
                                                    )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (settings.paging == 1) "${currentPage + 1}/${pages.size}" else "${chapterIndex + 1}/${dir.chapters.size}章",
                                    color = themeDim,
                                    fontSize = 11.sp,
                                )
                                Text(
                                    if (settings.paging == 1) "第${chapterIndex + 1}/${dir.chapters.size}章" else "共${dir.chapters.size}章",
                                    color = themeDim,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }

            if (settings.brightness < 0.99f) {
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = (1f - settings.brightness) * 0.75f)))
            }

            val readerReady = !showHome && directory != null && !loadingDirectory && TomatoAccountManager.signedIn
            val dir = directory
            val chapterTitle = dir?.chapters?.getOrNull(chapterIndex)?.title ?: content?.title ?: ""

            if (readerReady && menuVisible && adaptation?.isEmpty == false && paraCommentIndex == null && !showSettings && !showCatalog && !showFonts && !showAdaptation && selectionParagraphIndex == null) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 150.dp)
                            .size(58.dp)
                            .clip(CircleShape)
                            .background(Color(0xB84A4A4A))
                            .clickable {
                                showAdaptation = true
                                showSettings = false
                                showCatalog = false
                                showFonts = false
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("剧", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                }
            }

            if (readerReady && menuVisible && !showCatalog && paraCommentIndex == null) {
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .background(barBg)
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "‹",
                        color = themeText,
                        fontSize = 28.sp,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable(onClick = onDismiss).padding(horizontal = 10.dp, vertical = 0.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        when {
                            downloadProgress?.running == true ->
                                "下载中 ${downloadProgress?.done ?: 0}/${downloadProgress?.total ?: 0}"
                            downloadProgress?.let { !it.running && it.total > 0 && it.failed == 0 } == true -> "已下载"
                            else -> "下载"
                        },
                        color = if (downloadProgress?.running == true) themeDim else accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { showDownloadConfirm = true }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                    Text(
                        if (inShelf) "已加书架" else "加入书架",
                        color = if (inShelf) themeDim else accent,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(enabled = !inShelf && !shelfBusy) {
                                    scope.launch {
                                        shelfBusy = true
                                        val r = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.addToShelf(book.id) } }
                                        r.onSuccess {
                                            inShelf = true
                                            Toast.makeText(context, "已加入书架", Toast.LENGTH_SHORT).show()
                                        }.onFailure {
                                            Toast.makeText(context, it.message ?: "加入书架失败", Toast.LENGTH_SHORT).show()
                                        }
                                        shelfBusy = false
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                    Box(
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .clickable {
                                    showBookDetail = true
                                    menuVisible = false
                                }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(Modifier.width(4.dp).height(18.dp)) {
                            val r = 1.9.dp.toPx()
                            val cx = size.width / 2f
                            listOf(0.18f, 0.5f, 0.82f).forEach { fy ->
                                drawCircle(color = themeText, radius = r, center = Offset(cx, size.height * fy))
                            }
                        }
                    }
                }
            }

            if (readerReady && menuVisible && !showSettings && !showCatalog && paraCommentIndex == null) {
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(barBg)
                            .navigationBarsPadding()
                            .padding(bottom = 62.dp)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val canPrev = chapterIndex > 0
                    val canNext = dir != null && chapterIndex < dir.chapters.size - 1
                    Text(
                        "上一章",
                        color = if (canPrev) themeText else themeDim.copy(alpha = 0.4f),
                        fontSize = 14.sp,
                        modifier = Modifier.clickable(enabled = canPrev) { pendingChapterEntryLast = false; chapterIndex-- }.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                    val maxChapter = ((dir?.chapters?.size ?: 1) - 1).coerceAtLeast(1).toFloat()
                    ReaderSlider(
                        value = seekChapter.coerceIn(0f, maxChapter),
                        range = 0f..maxChapter,
                        trackColor = themeText.copy(alpha = 0.12f),
                        thumbColor = if (night) Color(0xFFBDBDBD) else Color(0xFF9B9184),
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                        onValueChange = { seekChapter = it },
                        onFinished = { pendingChapterEntryLast = false; chapterIndex = seekChapter.roundToInt().coerceIn(0, (dir?.chapters?.size ?: 1) - 1) },
                    )
                    Text(
                        "下一章",
                        color = if (canNext) themeText else themeDim.copy(alpha = 0.4f),
                        fontSize = 14.sp,
                        modifier = Modifier.clickable(enabled = canNext) { pendingChapterEntryLast = false; chapterIndex++ }.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                }
            }

            if (readerReady && showCatalog && dir != null && paraCommentIndex == null) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { showCatalog = false })
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.82f)
                        .navigationBarsPadding()
                        .padding(bottom = 62.dp)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(barBg)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(34.dp).height(4.dp).clip(RoundedCornerShape(999.dp)).background(themeDim.copy(alpha = 0.5f)))
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = activeBook.cover,
                            contentDescription = activeBook.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(40.dp).height(54.dp).clip(RoundedCornerShape(4.dp)).background(themeText.copy(alpha = 0.08f)),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                activeBook.title,
                                color = themeText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (activeBook.authorAvatar.isNotBlank()) {
                                    AsyncImage(
                                        model = activeBook.authorAvatar,
                                        contentDescription = activeBook.author,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(16.dp).clip(CircleShape).background(themeText.copy(alpha = 0.12f)),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(
                                    activeBook.author.ifBlank { "佚名" },
                                    color = themeDim,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("目录", color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            Box(Modifier.width(18.dp).height(2.dp).background(accent))
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "共${dir.chapters.size}章",
                            color = themeDim,
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (reversedCatalog) "正序" else "倒序",
                            color = themeDim,
                            fontSize = 12.sp,
                            modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable { reversedCatalog = !reversedCatalog }.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(themeText.copy(alpha = 0.06f)))
                    LazyColumn(Modifier.fillMaxSize()) {
                        val order = if (reversedCatalog) dir.chapters.indices.reversed().toList() else dir.chapters.indices.toList()
                        items(order, key = { it }) { index ->
                            val item = dir.chapters[index]
                            val selected = index == chapterIndex
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        pendingChapterEntryLast = false
                                        chapterIndex = index
                                        showCatalog = false
                                        menuVisible = false
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (selected) {
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
                                        Spacer(Modifier.width(7.dp))
                                    }
                                    Text(
                                        item.title,
                                        color = if (selected) accent else themeText,
                                        fontSize = 15.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(themeText.copy(alpha = 0.05f)))
                        }
                    }
                }
            }

            if (readerReady && showSettings && paraCommentIndex == null) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable { showSettings = false })
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 62.dp)
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(barBg)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 540.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("亮度", color = themeDim, fontSize = 13.sp, modifier = Modifier.width(46.dp))
                            ReaderSlider(
                                value = settings.brightness,
                                range = 0.35f..1f,
                                trackColor = themeText.copy(alpha = 0.13f),
                                thumbColor = if (night) Color(0xFFBDBDBD) else Color(0xFF9B9184),
                                modifier = Modifier.weight(1f),
                                onValueChange = { updateSettings(settings.copy(brightness = it.coerceIn(0.35f, 1f))) },
                            )
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("字号", color = themeDim, fontSize = 13.sp, modifier = Modifier.width(46.dp))
                            Row(
                                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(themeText.copy(alpha = 0.07f)).padding(3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "A-",
                                    color = themeText,
                                    fontSize = 14.sp,
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(themeText.copy(alpha = 0.10f))
                                            .clickable(enabled = settings.fontSize > 14) {
                                                updateSettings(settings.copy(fontSize = (settings.fontSize - 2).coerceAtLeast(14)))
                                            }
                                            .padding(horizontal = 16.dp, vertical = 7.dp),
                                )
                                Text(
                                    "${settings.fontSize}",
                                    color = themeText,
                                    fontSize = 14.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                Text(
                                    "A+",
                                    color = themeText,
                                    fontSize = 14.sp,
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(themeText.copy(alpha = 0.10f))
                                            .clickable(enabled = settings.fontSize < 30) {
                                                updateSettings(settings.copy(fontSize = (settings.fontSize + 2).coerceAtMost(30)))
                                            }
                                            .padding(horizontal = 16.dp, vertical = 7.dp),
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                (selectedFont?.title ?: "系统字体") + " ›",
                                color = themeText,
                                fontSize = 13.sp,
                                maxLines = 1,
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(themeText.copy(alpha = 0.07f))
                                        .clickable {
                                            showFonts = true
                                            showSettings = false
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                        ReaderStepRow("行距", settings.lineLevel, 1..6, themeText, themeDim) {
                            updateSettings(settings.copy(lineLevel = it))
                        }
                        ReaderStepRow("段距", settings.paraLevel, 1..6, themeText, themeDim) {
                            updateSettings(settings.copy(paraLevel = it))
                        }
                        ReaderSegmentedRow(
                            label = "翻页",
                            options = listOf("有动画", "无动画"),
                            selected = if (settings.pageTurnAnim) 0 else 1,
                            textColor = themeText,
                            dimColor = themeDim,
                        ) { idx ->
                            updateSettings(settings.copy(pageTurnAnim = idx == 0))
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("颜色", color = themeDim, fontSize = 13.sp, modifier = Modifier.width(46.dp))
                            ReaderThemeBgs.forEachIndexed { idx, color ->
                                Box(
                                    Modifier
                                        .padding(end = 10.dp)
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .border(
                                            width = if (settings.theme == idx) 2.dp else 1.dp,
                                            color = if (settings.theme == idx) themeText else themeText.copy(alpha = 0.22f),
                                            shape = CircleShape,
                                        )
                                        .clickable { updateSettings(settings.copy(theme = idx)) },
                                )
                            }
                        }
                    }
                }
            }

            if (readerReady && menuVisible && paraCommentIndex == null && !showFonts && !showAdaptation) {
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(barBg)
                            .navigationBarsPadding()
                            .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tabColor = if (night) Color(0xFFB0B0B0) else Color(0xFF5C5850)
                    ReaderDockTab(Modifier.weight(1f), "目录", 0, if (showCatalog) themeText else tabColor) {
                        showCatalog = true
                        showSettings = false
                        showFonts = false
                        showAdaptation = false
                    }
                    ReaderDockTab(Modifier.weight(1f), if (night) "日间" else "夜间", 1, tabColor) {
                        updateSettings(settings.copy(theme = if (night) 0 else 3))
                    }
                    ReaderDockTab(Modifier.weight(1f), "设置", 2, if (showSettings) themeText else tabColor) {
                        showSettings = !showSettings
                        showCatalog = false
                        showFonts = false
                        showAdaptation = false
                    }
                }
            }

            if (readerReady && showFonts) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)).clickable { showFonts = false })
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(barBg)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.width(34.dp).height(4.dp).clip(RoundedCornerShape(999.dp)).background(themeDim.copy(alpha = 0.5f)))
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("字体", color = themeText, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("关闭", color = themeDim, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable { showFonts = false }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(themeText.copy(alpha = 0.06f)))
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                        item {
                            val active = settings.fontId == 0
                            Row(
                                Modifier.fillMaxWidth().clickable { updateSettings(settings.copy(fontId = 0)); showFonts = false }.padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("系统字体", color = if (active) accent else themeText, fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                                if (active) Text("✓", color = accent, fontSize = 16.sp)
                            }
                            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(themeText.copy(alpha = 0.05f)))
                        }
                        items(fonts, key = { it.id }) { font ->
                            val active = settings.fontId == font.id
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    updateSettings(settings.copy(fontId = font.id))
                                    showFonts = false
                                }.padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(font.title, color = if (active) accent else themeText, fontSize = 15.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                                if (active) Text("✓", color = accent, fontSize = 16.sp)
                            }
                            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(themeText.copy(alpha = 0.05f)))
                        }
                    }
                }
            }

            if (readerReady && showAdaptation) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { showAdaptation = false })
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.84f)
                        .navigationBarsPadding()
                        .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                        .background(barBg)
                        .pointerInput(Unit) { detectTapGestures { } },
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("⌄", color = themeText, fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { showAdaptation = false }.padding(horizontal = 8.dp))
                        Text("改编剧场", color = themeText, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                        Text("?", color = themeDim, fontSize = 14.sp, modifier = Modifier.clip(CircleShape).border(1.dp, themeDim.copy(alpha = 0.5f), CircleShape).padding(horizontal = 8.dp, vertical = 3.dp))
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
                        val ad = adaptation
                        val otherDramas = ad?.others?.filterNot(isAudioAdaptation).orEmpty()
                        if (ad == null || (ad.versions.isEmpty() && otherDramas.isEmpty())) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                                Text("暂无可展示的改编内容", color = themeDim, fontSize = 14.sp)
                            }
                        } else {
                            if (ad.versions.isNotEmpty()) {
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(themeText.copy(alpha = 0.05f)).padding(14.dp)) {
                                    val firstSeries = ad.versions.firstOrNull()?.videoVersionId?.let { adaptationDetails[it.trim()]?.series }
                                    Text(
                                        "系列剧 · " + (firstSeries?.title?.ifBlank { null } ?: ad.versions.firstOrNull()?.title ?: activeBook.title),
                                        color = themeText,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "共${ad.versions.size}季" + if (adaptationLoading) " · 正在加载红果剧集信息…" else "",
                                        color = themeDim,
                                        fontSize = 12.sp,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        ad.versions.forEachIndexed { vi, ver ->
                                            val vid = ver.videoVersionId.trim()
                                            val detail = adaptationDetails[vid]
                                            val series = detail?.series
                                            val cover = series?.cover?.takeIf { it.isNotBlank() } ?: ver.cover
                                            val epCount = detail?.episodes?.size ?: 0
                                            val status =
                                                series?.badge?.takeIf { it.isNotBlank() }
                                                    ?: if (epCount > 0) "全${epCount}集" else ver.subTitles.firstOrNull().orEmpty()
                                            Column(Modifier.width(100.dp).clip(RoundedCornerShape(6.dp)).clickable { startAdaptationPlayback(vid) }) {
                                                Box(Modifier.width(100.dp).height(136.dp).clip(RoundedCornerShape(6.dp)).background(themeText.copy(alpha = 0.08f))) {
                                                    if (cover.isNotBlank()) {
                                                        AsyncImage(
                                                            model = cover,
                                                            contentDescription = series?.title ?: ver.title,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize(),
                                                        )
                                                    } else if (detail == null && adaptationLoading) {
                                                        CircularProgressIndicator(Modifier.align(Alignment.Center).size(18.dp), color = accent, strokeWidth = 2.dp)
                                                    }
                                                    Text(
                                                        "第${vi + 1}季",
                                                        color = Color.White,
                                                        fontSize = 11.sp,
                                                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                Text(status.ifBlank { ver.title }, color = themeDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                            if (otherDramas.isNotEmpty()) {
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(themeText.copy(alpha = 0.05f)).padding(vertical = 8.dp)) {
                                    Text("其他改编", color = themeText, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                                    otherDramas.forEach { other ->
                                        val sid = other.videoSeriesId.trim()
                                        val detail = adaptationDetails[sid]
                                        val series = detail?.series
                                        val cover = series?.cover.orEmpty()
                                        val title = series?.title?.ifBlank { null } ?: other.title
                                        val epCount = detail?.episodes?.size ?: 0
                                        val status =
                                            series?.badge?.takeIf { it.isNotBlank() }
                                                ?: if (epCount > 0) "全${epCount}集" else ""
                                        val meta =
                                            listOf(other.contentType, status, series?.tags.orEmpty())
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · ")
                                                .ifBlank { other.subTitle }
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { startAdaptationPlayback(sid) }
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(Modifier.width(52.dp).height(70.dp).clip(RoundedCornerShape(5.dp)).background(themeText.copy(alpha = 0.10f)), contentAlignment = Alignment.Center) {
                                                if (cover.isNotBlank()) {
                                                    AsyncImage(
                                                        model = cover,
                                                        contentDescription = title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                } else if (detail == null && adaptationLoading) {
                                                    CircularProgressIndicator(Modifier.size(18.dp), color = accent, strokeWidth = 2.dp)
                                                } else {
                                                    Text(other.title.take(1), color = themeDim, fontSize = 18.sp)
                                                }
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(title, color = themeText, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(4.dp))
                                                Text(meta, color = themeDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (readerReady && selectionParagraphIndex != null && selectionText.isNotBlank() && paraCommentIndex == null && !showSettings && !showCatalog && !showFonts && !showAdaptation) {
                val sel = selectionBounds
                val density = LocalDensity.current
                val toolbarW = with(density) { 124.dp.toPx() }
                val toolbarH = with(density) { 54.dp.toPx() }
                val edge = with(density) { 8.dp.toPx() }
                val sx = sel?.let { (it.left + it.right) / 2f - readerRootWindowX } ?: (readerRootWidth / 2f)
                val sTop = sel?.let { it.top - readerRootWindowY } ?: (readerRootHeight - toolbarH - with(density) { 150.dp.toPx() })
                val sBottom = sel?.let { it.bottom - readerRootWindowY } ?: sTop
                val tx = (sx - toolbarW / 2f).coerceIn(edge, (readerRootWidth - toolbarW - edge).coerceAtLeast(edge))
                var ty = sTop - toolbarH - edge
                if (ty < edge) ty = sBottom + edge
                ty = ty.coerceIn(edge, (readerRootHeight - toolbarH - edge).coerceAtLeast(edge))
                Row(
                    modifier =
                        Modifier
                            .align(Alignment.TopStart)
                            .offset { IntOffset(tx.roundToInt(), ty.roundToInt()) }
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xF02B2D31))
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    clipboard.setText(AnnotatedString(selectionText))
                                    Toast.makeText(context, "已复制所选文字", Toast.LENGTH_SHORT).show()
                                    selectionParagraphIndex = null
                                    selectionText = ""
                                    selectionBounds = null
                                    selectionClearTick++
                                }
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ReaderSelectionBarIcon(0, Color.White)
                        Spacer(Modifier.height(3.dp))
                        Text("复制", color = Color.White, fontSize = 11.sp)
                    }
                    Box(Modifier.width(1.dp).height(30.dp).background(Color(0x33FFFFFF)))
                    Column(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val idx = selectionParagraphIndex
                                    if (idx != null) {
                                        paraCommentIndex = idx
                                        paraCommentText = ""
                                        paraCommentError = null
                                        selectionParagraphIndex = null
                                        selectionText = ""
                                        selectionBounds = null
                                        selectionClearTick++
                                        menuVisible = false
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ReaderSelectionBarIcon(1, Color.White)
                        Spacer(Modifier.height(3.dp))
                        Text("发段评", color = Color.White, fontSize = 11.sp)
                    }
                }
            }

            if (showDownloadConfirm) {
                Dialog(onDismissRequest = { showDownloadConfirm = false }) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (night) Color(0xFF1E1E1E) else Color.White)
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                    ) {
                        Text(
                            if (downloadProgress?.running == true) "正在下载" else "下载本书",
                            color = if (night) Color(0xFFE6E6E6) else Color(0xFF222222),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(10.dp))
                        val p = downloadProgress
                        Text(
                            if (p?.running == true) {
                                "正在下载本书全部章节（${p.done}/${p.total}）…"
                            } else if (p != null && p.total > 0 && !p.running && p.failed == 0) {
                                "本书全部章节已下载到本地。"
                            } else {
                                "将下载本书全部章节缓存到本地，并自动加入书架。是否确认下载？"
                            },
                            color = if (night) Color(0xFFBDBDBD) else Color(0xFF555555),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (p?.running == true) "关闭" else "取消",
                                color = if (night) Color(0xFF9E9E9E) else Color(0xFF666666),
                                fontSize = 15.sp,
                                modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable { showDownloadConfirm = false }.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            if (p?.running != true) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "确认下载",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(accent)
                                            .clickable {
                                                showDownloadConfirm = false
                                                downloadProgress = BookDownloadProgress(true, 0, 0, 0, "准备下载")
                                                inShelf = true
                                                TomatoAccountManager.startDownloadBook(book.id)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (readerReady && paraCommentIndex != null) {
                val idx = paraCommentIndex!!
                val paragraph = paragraphs.getOrNull(idx).orEmpty()
                val chapter = dir?.chapters?.getOrNull(chapterIndex)
                val chapterItemId = chapter?.itemId.orEmpty()
                val chapterVersion = chapter?.version.orEmpty()
                val submitParaComment: () -> Unit = {
                    val text = paraCommentText.trim()
                    val pendingImages = paraDraftImages
                    if ((text.isNotEmpty() || pendingImages.isNotEmpty()) && !paraCommentBusy) {
                        scope.launch {
                            paraCommentBusy = true
                            paraCommentError = null
                            var uploadError: String? = null
                            val uploaded =
                                withContext(Dispatchers.IO) {
                                    val list = mutableListOf<com.hongguotv.core.TomatoUploadedImage>()
                                    for ((i, img) in pendingImages.withIndex()) {
                                        val r =
                                            runCatching {
                                                TomatoAccountManager.uploadCommentPicture(
                                                    bytes = img.bytes,
                                                    fileName = "para_${System.currentTimeMillis()}_$i.jpg",
                                                    mimeType = "image/jpeg",
                                                    width = img.width,
                                                    height = img.height,
                                                )
                                            }
                                        r.onSuccess { list += it }.onFailure {
                                            uploadError = it.message ?: "图片上传失败"
                                        }
                                        if (uploadError != null) break
                                    }
                                    list
                                }
                            if (uploadError != null) {
                                paraCommentError = uploadError
                                paraCommentBusy = false
                                return@launch
                            }
                            val result =
                                withContext(Dispatchers.IO) {
                                    runCatching {
                                        TomatoAccountManager.publishParagraphComment(
                                            bookId = book.id,
                                            itemId = chapterItemId,
                                            paragraphIndex = idx,
                                            paragraphText = paragraph,
                                            text = text,
                                            itemVersion = chapterVersion,
                                            images = uploaded,
                                            groupId = paraCommentGroupId,
                                        )
                                    }
                                }
                            result.onSuccess {
                                paraCounts = paraCounts + (idx to ((paraCounts[idx] ?: 0) + 1))
                                paraCommentText = ""
                                paraDraftImages = emptyList()
                                paraCommentIndex = null
                                paraEmojiOpen = false
                                Toast.makeText(context, "段评已发布", Toast.LENGTH_SHORT).show()
                            }.onFailure {
                                paraCommentError = it.message ?: "段评发布失败"
                            }
                            paraCommentBusy = false
                        }
                    }
                }
                Box(Modifier.fillMaxSize().imePadding()) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable { paraCommentIndex = null })
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .fillMaxHeight(0.88f)
                            .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))
                            .background(barBg)
                            .pointerInput(Unit) { detectTapGestures { } },
                    ) {
                            // 段评展开：顶部收起 + N条评论 + 账号信息
                            Row(
                                Modifier.fillMaxWidth().padding(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.size(36.dp).clip(CircleShape).clickable { paraCommentIndex = null },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Canvas(Modifier.size(20.dp)) {
                                        val stroke = 2.dp.toPx()
                                        val w = size.width
                                        val h = size.height
                                        drawLine(themeText, Offset(w * 0.16f, h * 0.34f), Offset(w * 0.5f, h * 0.68f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                        drawLine(themeText, Offset(w * 0.84f, h * 0.34f), Offset(w * 0.5f, h * 0.68f), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                    }
                                }
                                Text(
                                    "${if (paraCommentsTotal > 0) paraCommentsTotal else paraComments.size}条评论",
                                    color = themeText,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.size(36.dp))

                            }
                            Box(Modifier.fillMaxWidth().height(1.dp).background(themeText.copy(alpha = 0.06f)))
                            when {
                                paraCommentsLoading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                                }
                                paraComments.isEmpty() -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                    Text("暂无段评，来说两句", color = themeDim, fontSize = 13.sp)
                                }
                                else -> Column(
                                    Modifier.fillMaxWidth().weight(1f).verticalScroll(paraCommentScroll).padding(horizontal = 16.dp, vertical = 4.dp),
                                ) {
                                    paraComments.forEach { c ->
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .then(
                                                    if (c.id == paraFocusCommentId) {
                                                        Modifier.bringIntoViewRequester(paraFocusRequester).background(Color(0x33CC5533), RoundedCornerShape(8.dp))
                                                    } else {
                                                        Modifier
                                                    }
                                                )
                                                .padding(vertical = 10.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            ParaCommentAvatar(
                                                url = c.userAvatar,
                                                name = c.userName,
                                                size = 40.dp,
                                                fallbackBg = themeText.copy(alpha = 0.10f),
                                                fallbackText = themeDim,
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(c.userName, color = themeDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Spacer(Modifier.height(4.dp))
                                                CommentRichText(text = c.content, fontSize = 15.sp, lineHeight = 22.sp, color = themeText)
                                                if (c.images.isNotEmpty()) {
                                                    Spacer(Modifier.height(6.dp))
                                                    ParaCommentImages(c.images, bg = themeText.copy(alpha = 0.06f))
                                                }
                                                Spacer(Modifier.height(8.dp))
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    val date = formatCommentDate(c.createdAt)
                                                    if (date.isNotBlank()) {
                                                        Text(date, color = themeDim, fontSize = 12.sp)
                                                        Spacer(Modifier.width(14.dp))
                                                    }
                                                    Text("回复", color = themeDim, fontSize = 12.sp)
                                                }
                                                if (c.replies.isNotEmpty() || c.replyCount > 0) {
                                                    val replyTotal = if (c.replyCount > 0) c.replyCount else c.replies.size
                                                    val expanded = c.id in expandedParaReplies
                                                    Spacer(Modifier.height(8.dp))
                                                    Row(
                                                        Modifier.clickable {
                                                            if (expanded) {
                                                                expandedParaReplies = expandedParaReplies - c.id
                                                            } else {
                                                                expandedParaReplies = expandedParaReplies + c.id
                                                                if (c.id !in loadedParaReplies && loadingParaReplyId != c.id) {
                                                                    val commentId = c.id
                                                                    val groupId = c.groupId
                                                                    val serviceId = c.serviceId
                                                                    scope.launch {
                                                                        loadingParaReplyId = commentId
                                                                        paraReplyErrors = paraReplyErrors - commentId
                                                                        val r =
                                                                            withContext(Dispatchers.IO) {
                                                                                runCatching {
                                                                                    TomatoAccountManager.paragraphReplies(
                                                                                        book.id,
                                                                                        commentId,
                                                                                        groupId,
                                                                                        serviceId,
                                                                                    )
                                                                                }
                                                                            }
                                                                        r.onSuccess { page ->
                                                                            loadedParaReplies = loadedParaReplies + (commentId to page.items)
                                                                        }.onFailure {
                                                                            paraReplyErrors = paraReplyErrors + (commentId to (it.message ?: "回复加载失败"))
                                                                        }
                                                                        loadingParaReplyId = null
                                                                    }
                                                                }
                                                            }
                                                        },
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Box(Modifier.width(14.dp).height(1.dp).background(themeDim.copy(alpha = 0.5f)))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(if (expanded) "收起回复" else "展开${replyTotal}条回复", color = themeDim, fontSize = 12.sp)
                                                        Spacer(Modifier.width(4.dp))
                                                        Canvas(Modifier.size(11.dp)) {
                                                            val stroke = 1.6.dp.toPx()
                                                            val w = size.width
                                                            val h = size.height
                                                            val cap = androidx.compose.ui.graphics.StrokeCap.Round
                                                            if (expanded) {
                                                                drawLine(themeDim, Offset(w * 0.16f, h * 0.68f), Offset(w * 0.5f, h * 0.32f), stroke, cap = cap)
                                                                drawLine(themeDim, Offset(w * 0.84f, h * 0.68f), Offset(w * 0.5f, h * 0.32f), stroke, cap = cap)
                                                            } else {
                                                                drawLine(themeDim, Offset(w * 0.16f, h * 0.32f), Offset(w * 0.5f, h * 0.68f), stroke, cap = cap)
                                                                drawLine(themeDim, Offset(w * 0.84f, h * 0.32f), Offset(w * 0.5f, h * 0.68f), stroke, cap = cap)
                                                            }
                                                        }
                                                    }
                                                    if (expanded) {
                                                        val replies = loadedParaReplies[c.id] ?: c.replies
                                                        Spacer(Modifier.height(4.dp))
                                                        when {
                                                            loadingParaReplyId == c.id && replies.isEmpty() -> {
                                                                Row(
                                                                    Modifier.padding(vertical = 6.dp),
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                ) {
                                                                    CircularProgressIndicator(Modifier.size(14.dp), color = accent, strokeWidth = 2.dp)
                                                                    Spacer(Modifier.width(6.dp))
                                                                    Text("加载回复中…", color = themeDim, fontSize = 12.sp)
                                                                }
                                                            }
                                                            replies.isEmpty() -> {
                                                                Text(
                                                                    paraReplyErrors[c.id] ?: "暂无回复",
                                                                    color = themeDim,
                                                                    fontSize = 12.sp,
                                                                    modifier = Modifier.padding(vertical = 4.dp),
                                                                )
                                                            }
                                                            else -> replies.forEach { r ->
                                                                ParaReplyItem(
                                                                    reply = r,
                                                                    themeText = themeText,
                                                                    themeDim = themeDim,
                                                                    focusId = paraFocusCommentId,
                                                                    focusRequester = paraFocusRequester,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (paraCommentError != null) {
                                Text(paraCommentError ?: "", color = Color(0xFFE05B4B), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
                            }
                            val paraKeyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                            val canSendPara = (paraCommentText.trim().isNotEmpty() || paraDraftImages.isNotEmpty()) && !paraCommentBusy
                            if (paraKeyboardVisible && paraDraftImages.isNotEmpty()) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    paraDraftImages.forEachIndexed { index, img ->
                                        Box(Modifier.size(58.dp)) {
                                            Image(
                                                bitmap = img.bitmap.asImageBitmap(),
                                                contentDescription = "待发送图片",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(58.dp).clip(RoundedCornerShape(8.dp)),
                                            )
                                            Box(
                                                Modifier
                                                    .align(Alignment.TopEnd)
                                                    .size(20.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xCC000000))
                                                    .clickable { paraDraftImages = paraDraftImages.filterIndexed { i, _ -> i != index } },
                                                contentAlignment = Alignment.Center,
                                            ) { Text("×", color = Color.White, fontSize = 13.sp) }
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .then(if (paraKeyboardVisible) Modifier else Modifier.navigationBarsPadding())
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (night) Color(0xFF252525) else themeText.copy(alpha = 0.06f))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                ) {
                                    CommentEmojiInputField(
                                        value = paraCommentText,
                                        onValueChange = { if (it.length <= 500) paraCommentText = it },
                                        placeholder = "趣评千万条，你也来一条",
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 22.dp),
                                        minLines = 1,
                                        maxLines = 4,
                                        textSizeSp = 14f,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (paraCommentBusy) "…" else "发送",
                                    color = if (canSendPara) Color.White else themeDim.copy(alpha = 0.55f),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (canSendPara) accent else themeText.copy(alpha = 0.10f))
                                            .clickable(enabled = canSendPara) { submitParaComment() }
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                )
                            }
                            if (paraKeyboardVisible) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    Box(
                                        Modifier.size(34.dp).clip(CircleShape).clickable { paraImagePicker.launch("image/*") },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Canvas(Modifier.size(22.dp)) {
                                            val stroke = 1.8.dp.toPx()
                                            val w = size.width
                                            val h = size.height
                                            drawRoundRect(
                                                themeDim,
                                                topLeft = Offset(w * 0.08f, h * 0.14f),
                                                size = Size(w * 0.84f, h * 0.72f),
                                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                                                style = Stroke(stroke),
                                            )
                                            drawCircle(themeDim, radius = w * 0.085f, center = Offset(w * 0.68f, h * 0.36f), style = Stroke(stroke))
                                            val p = Path().apply {
                                                moveTo(w * 0.16f, h * 0.76f)
                                                lineTo(w * 0.4f, h * 0.5f)
                                                lineTo(w * 0.58f, h * 0.68f)
                                                lineTo(w * 0.7f, h * 0.56f)
                                                lineTo(w * 0.86f, h * 0.74f)
                                            }
                                            drawPath(p, themeDim, style = Stroke(stroke))
                                        }
                                    }
                                    Box(
                                        Modifier.size(34.dp).clip(CircleShape).clickable { paraEmojiOpen = !paraEmojiOpen },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("☺", color = if (paraEmojiOpen) accent else themeDim, fontSize = 23.sp)
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    commentOfficialEmojiKeys.take(7).forEach { key ->
                                        val url = commentEmojiUrl(key)
                                        if (url != null) {
                                            AsyncImage(
                                                model = url,
                                                contentDescription = key,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .clickable { if (paraCommentText.length <= 190) paraCommentText += "[$key]" },
                                            )
                                        }
                                    }
                                }
                            }
                    }
                }
            }
        }
    }
}

@Composable
fun TomatoLibraryScreen() {
    var tab by remember { mutableStateOf(0) }
    var dragTotal by remember { mutableStateOf(0f) }
    var shelfPosterMode by remember { mutableStateOf(true) }
    var historyPosterMode by remember { mutableStateOf(true) }
    var readerBook by remember { mutableStateOf<TomatoBook?>(null) }
    var readerChapterId by remember { mutableStateOf<String?>(null) }
    var readerParaIndex by remember { mutableIntStateOf(-1) }
    var readerSkipProgress by remember { mutableStateOf(false) }
    var readerFocusCommentId by remember { mutableStateOf<String?>(null) }
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    Column(Modifier.fillMaxSize().background(AppBg).statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("书架", "历史", "消息记录").forEachIndexed { index, label ->
                val selected = tab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) Color.White else CardBg)
                        .clickable { tab = index }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (selected) Color(0xFF14161D) else TextSub,
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dragTotal += dragAmount
                        },
                        onDragEnd = {
                            if (kotlin.math.abs(dragTotal) >= threshold) {
                                tab = if (dragTotal < 0) (tab + 1).coerceAtMost(2) else (tab - 1).coerceAtLeast(0)
                            }
                            dragTotal = 0f
                        },
                        onDragCancel = { dragTotal = 0f }
                    )
                }
        ) {
            when (tab) {
                0 -> TomatoShelfPage(
                    onOpenBook = { readerBook = it },
                    posterMode = shelfPosterMode,
                    onPosterModeChange = { shelfPosterMode = it },
                )
                1 -> TomatoHistoryPage(
                    onOpenBook = { readerBook = it },
                    posterMode = historyPosterMode,
                    onPosterModeChange = { historyPosterMode = it },
                )
                else -> TomatoMessagesPage(
                    onOpenBook = { readerBook = it },
                    onOpenMessageBook = { book, chapterId, paraIndex, focusCommentId ->
                        readerChapterId = chapterId
                        readerParaIndex = paraIndex
                        readerSkipProgress = true
                        readerFocusCommentId = focusCommentId
                        readerBook = book
                    },
                )
            }
        }
    }
    readerBook?.let { book ->
        NovelReaderDialog(
            book = book,
            onDismiss = {
                readerBook = null
                readerChapterId = null
                readerParaIndex = -1
                readerSkipProgress = false
                readerFocusCommentId = null
            },
            initialChapterItemId = readerChapterId,
            initialParaIndex = readerParaIndex,
            skipProgressRecord = readerSkipProgress,
            openParaCommentOnLoad = readerSkipProgress,
            initialFocusCommentId = readerFocusCommentId,
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TomatoHistoryPage(
    onOpenBook: (TomatoBook) -> Unit,
    posterMode: Boolean,
    onPosterModeChange: (Boolean) -> Unit,
) {
    val pageSize = 40
    var allBooks by remember { mutableStateOf<List<TomatoBook>?>(null) }
    var shownCount by remember { mutableStateOf(pageSize) }
    var nextOffset by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    fun load(reset: Boolean, isRefresh: Boolean = false) {
        if (reset) {
            if (loading || refreshing) return
            if (isRefresh) refreshing = true else loading = true
        } else {
            if (loading || loadingMore || refreshing || nextOffset == null) return
            loadingMore = true
        }
        val offset = if (reset) 0 else (nextOffset ?: 0)
        scope.launch {
            if (!TomatoAccountManager.signedIn) {
                allBooks = null
                nextOffset = null
                loading = false
                loadingMore = false
                error = null
                return@launch
            }
            error = null
            val result = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.historyPage(offset) } }
            result.onSuccess { (page, next) ->
                val merged =
                    if (reset) page else {
                        val seen = allBooks.orEmpty().map { it.id }.toMutableSet()
                        allBooks.orEmpty() + page.filter { seen.add(it.id) }
                    }
                allBooks = merged
                if (reset) {
                    shownCount = pageSize
                    nextOffset = next
                    scope.launch {
                        if (posterMode) gridState.scrollToItem(0) else listState.scrollToItem(0)
                    }
                } else {
                    nextOffset = next
                }
            }.onFailure {
                if (reset || allBooks == null) error = it.message ?: "历史加载失败"
            }
            loading = false
            loadingMore = false
            refreshing = false
        }
    }

    fun refresh() {
        load(reset = true, isRefresh = true)
    }

    /** 下滑：先展开已拉取缓冲，缓冲用尽再向番茄请求下一页。 */
    fun loadMoreIfNeeded() {
        val total = allBooks?.size ?: 0
        if (shownCount < total) {
            shownCount = (shownCount + pageSize).coerceAtMost(total)
        } else if (nextOffset != null) {
            load(reset = false)
        }
    }

    LaunchedEffect(TomatoAccountManager.signedIn) {
        allBooks = null
        shownCount = pageSize
        nextOffset = null
        loading = false
        loadingMore = false
        refreshing = false
        error = null
        load(reset = true)
    }

    LaunchedEffect(TomatoAccountManager.signedIn, posterMode, listState, gridState, nextOffset) {
        if (!TomatoAccountManager.signedIn) return@LaunchedEffect
        snapshotFlow {
            if (posterMode) {
                gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            } else {
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            }
        }.collect { last ->
                val total = allBooks?.size ?: 0
                val shown = shownCount.coerceAtMost(total)
                if (shown > 0 && !loading && !loadingMore && !refreshing && last >= shown - 3) {
                    loadMoreIfNeeded()
                }
            }
    }

    val shownBooks = allBooks?.let { it.take(shownCount.coerceAtMost(it.size)) }
    val hasPendingMore = (allBooks?.size ?: 0) > (shownBooks?.size ?: 0) || nextOffset != null
    val showBackTop =
        if (posterMode) {
            gridState.firstVisibleItemIndex >= 20
        } else {
            listState.firstVisibleItemIndex >= 20
        }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "阅读历史",
                color = TextMain,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (TomatoAccountManager.signedIn && allBooks != null) {
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(CardBg).padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(false to "列表", true to "海报").forEach { (poster, label) ->
                        val selected = posterMode == poster
                        Text(
                            label,
                            color = if (selected) Color(0xFF14161D) else TextSub,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) Color.White else Color.Transparent)
                                .clickable { onPosterModeChange(poster) }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
        when {
            !TomatoAccountManager.signedIn -> Column(
                Modifier.fillMaxSize().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("请先到「我的 → 设置」登录番茄小说", color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Text("登录后可在这里查看阅读历史", color = TextDim, fontSize = 12.sp)
            }
            loading && allBooks == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
            error != null && allBooks == null -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(error ?: "历史加载失败", color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Text(
                    "重试",
                    color = Color.White,
                    fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).clickable { load(reset = true) }.padding(horizontal = 18.dp, vertical = 8.dp),
                )
            }
            else -> {
                val list = shownBooks.orEmpty()
                if (list.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无阅读历史", color = TextSub, fontSize = 14.sp)
                    }
                } else if (posterMode) {
                    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { refresh() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 96.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        gridItems(list, key = { it.id }) { book ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenBook(book) },
                            ) {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp)).background(AppBgSoft),
                                ) {
                                    AsyncImage(
                                        model = book.cover,
                                        contentDescription = book.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    book.title,
                                    color = Color(0xFFE8E8EA),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    historyProgressLine(book),
                                    color = TextDim,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (hasPendingMore || loadingMore) {
                            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }, key = "__history_more__") {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (loadingMore) {
                                        CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(
                                            "上滑加载更多",
                                            color = TextDim,
                                            fontSize = 12.sp,
                                            modifier = Modifier.clickable { loadMoreIfNeeded() }.padding(horizontal = 12.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                } else {
                    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                        isRefreshing = refreshing,
                        onRefresh = { refresh() },
                        modifier = Modifier.fillMaxSize(),
                    ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(list, key = { it.id }) { book ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenBook(book) }
                                    .padding(horizontal = 4.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier.width(64.dp).height(86.dp).clip(RoundedCornerShape(8.dp)).background(AppBgSoft),
                                ) {
                                    AsyncImage(
                                        model = book.cover,
                                        contentDescription = book.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        book.title,
                                        color = TextMain,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sourceLabel = historySourceLabel(book.readSource)
                                    if (sourceLabel.isNotBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            sourceLabel,
                                            color = TextDim,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        historyProgressLine(book),
                                        color = TextDim,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (hasPendingMore || loadingMore) {
                            item(key = "__history_more__") {
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (loadingMore) {
                                        CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(
                                            "上滑加载更多",
                                            color = TextDim,
                                            fontSize = 12.sp,
                                            modifier = Modifier.clickable { loadMoreIfNeeded() }.padding(horizontal = 12.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
        if (showBackTop && shownBooks?.isNotEmpty() == true) {
            BackToTopButton(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 94.dp),
            ) {
                scope.launch {
                    if (posterMode) gridState.scrollToItem(0) else listState.scrollToItem(0)
                }
            }
        }
    }
}

@Composable
private fun ParaReplyItem(
    reply: TomatoParagraphReply,
    themeText: Color,
    themeDim: Color,
    depth: Int = 0,
    focusId: String = "",
    focusRequester: BringIntoViewRequester? = null,
) {
    val isFocused = reply.id == focusId && focusRequester != null
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = (depth * 18).dp)
            .then(
                if (isFocused) {
                    Modifier.bringIntoViewRequester(focusRequester!!).background(Color(0x33CC5533), RoundedCornerShape(8.dp))
                } else {
                    Modifier
                }
            )
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
            ParaCommentAvatar(
                url = reply.userAvatar,
                name = reply.userName,
                size = 26.dp,
                fallbackBg = themeText.copy(alpha = 0.10f),
                fallbackText = themeDim,
            )
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        reply.userName,
                        color = themeDim,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (reply.replyToName.isNotBlank()) {
                        Text(" 回复 ", color = themeDim.copy(alpha = 0.8f), fontSize = 12.sp)
                        Text(
                            reply.replyToName,
                            color = Color(0xFF6A8CAF),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val rDate = formatCommentDate(reply.createdAt)
                    if (rDate.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(rDate, color = themeDim.copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(2.dp))
                CommentRichText(text = reply.content, fontSize = 13.sp, lineHeight = 19.sp, color = themeText)
                if (reply.images.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    ParaCommentImages(reply.images, size = 64.dp, bg = themeText.copy(alpha = 0.06f))
                }
            }
        }
        reply.subReplies.forEach { sub ->
            ParaReplyItem(
                reply = sub,
                themeText = themeText,
                themeDim = themeDim,
                depth = depth + 1,
                focusId = focusId,
                focusRequester = focusRequester,
            )
        }
    }
}

@Composable
private fun ParaCommentAvatar(
    url: String,
    name: String,
    size: androidx.compose.ui.unit.Dp,
    fallbackBg: Color,
    fallbackText: Color,
) {
    if (url.isBlank()) {
        Box(Modifier.size(size).clip(CircleShape).background(fallbackBg), contentAlignment = Alignment.Center) {
            Text(name.take(1), color = fallbackText, fontSize = 12.sp)
        }
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = name,
        contentScale = ContentScale.Crop,
        modifier = Modifier.size(size).clip(CircleShape).background(fallbackBg),
    ) {
        if (painter.state is AsyncImagePainter.State.Success) {
            SubcomposeAsyncImageContent()
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(name.take(1), color = fallbackText, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ParaCommentImages(
    images: List<String>,
    size: androidx.compose.ui.unit.Dp = 84.dp,
    bg: Color = Color(0xFFE6E3DD),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        images.take(3).forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = "评论图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(bg),
            )
        }
    }
}

@Composable
private fun BackToTopButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .size(44.dp)
            .shadow(8.dp, CircleShape)
            .clip(CircleShape)
            .background(CardBg)
            .border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(19.dp)) {
            val stroke = 2.dp.toPx()
            val w = size.width
            val h = size.height
            val path = Path().apply {
                moveTo(w * 0.5f, h * 0.90f)
                lineTo(w * 0.5f, h * 0.12f)
                moveTo(w * 0.16f, h * 0.46f)
                lineTo(w * 0.5f, h * 0.12f)
                lineTo(w * 0.84f, h * 0.46f)
            }
            drawPath(
                path,
                color = TextMain,
                style = Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round,
                ),
            )
        }
    }
}

private fun historySourceLabel(raw: String): String {
    val value = raw.trim()
    return when (value.lowercase()) {
        "", "user_added" -> if (value == "user_added") "书架" else ""
        "browse_history", "browsing_history" -> "浏览历史"
        else -> value
    }
}

private fun historyProgressLine(book: TomatoBook): String {
    val parts = mutableListOf<String>()
    val order = book.readChapterOrder
    val title = book.readChapterTitle.trim()
    if (order > 0) {
        parts += if (title.isNotBlank()) {
            if (title.startsWith("第${order}章")) "读到$title" else "读到第${order}章 · $title"
        } else {
            "读到第${order}章"
        }
    }
    val ago = formatPublishAgo(book.lastReadTime)
    if (ago.isNotBlank()) parts += "${ago}阅读"
    return if (parts.isEmpty()) "最近阅读" else parts.joinToString(" · ")
}

@OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)
@Composable
fun TomatoShelfPage(onOpenBook: (TomatoBook) -> Unit, posterMode: Boolean, onPosterModeChange: (Boolean) -> Unit) {
    var books by remember { mutableStateOf<List<TomatoBook>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var detailBook by remember { mutableStateOf<TomatoBook?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val shelfListState = rememberLazyListState()
    val shelfGridState = rememberLazyGridState()

    fun reload(force: Boolean) {
        scope.launch {
            if (!TomatoAccountManager.signedIn) {
                books = null
                loading = false
                error = null
                selectionMode = false
                selectedIds = emptySet()
                return@launch
            }
            if (force) refreshing = true else loading = true
            error = null
            val result = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.shelfBooks(force) } }
            result.onSuccess { list ->
                books = list
                val valid = list.map { it.id }.toSet()
                selectedIds = selectedIds.filter { it in valid }.toSet()
            }.onFailure { error = it.message ?: "书架加载失败" }
            loading = false
            refreshing = false
        }
    }

    fun toggle(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    LaunchedEffect(TomatoAccountManager.signedIn) {
        books = null
        selectionMode = false
        selectedIds = emptySet()
        reload(false)
    }
    BackHandler(enabled = selectionMode && !deleting) {
        selectionMode = false
        selectedIds = emptySet()
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (selectionMode) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "取消",
                        color = TextSub,
                        fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(CardBg).clickable(enabled = !deleting) {
                            selectionMode = false
                            selectedIds = emptySet()
                        }.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                    Text(
                        "已选 ${selectedIds.size} 本",
                        color = TextMain,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    val total = books?.size ?: 0
                    val allSelected = total > 0 && selectedIds.size == total
                    Text(
                        if (allSelected) "取消全选" else "全选",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(CardBg).clickable(enabled = total > 0 && !deleting) {
                            selectedIds = if (allSelected) emptySet() else books.orEmpty().map { it.id }.toSet()
                        }.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "番茄书架",
                        color = TextMain,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (TomatoAccountManager.signedIn && books != null) {
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(CardBg).padding(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf(false to "列表", true to "海报").forEach { (poster, label) ->
                                val selected = posterMode == poster
                                Text(
                                    label,
                                    color = if (selected) Color(0xFF14161D) else TextSub,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (selected) Color.White else Color.Transparent)
                                        .clickable { onPosterModeChange(poster) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
            when {
                !TomatoAccountManager.signedIn -> Column(
                    Modifier.fillMaxSize().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("请先到「我的 → 设置」登录番茄小说", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("登录后可在这里查看番茄书架", color = TextDim, fontSize = 12.sp)
                }
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                error != null && books == null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(error ?: "书架加载失败", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "重试",
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).clickable { reload(true) }.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
                else -> {
                    val list = books.orEmpty()
                    if (list.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("书架暂无书籍", color = TextSub, fontSize = 14.sp)
                        }
                    } else if (!posterMode) {
                        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                            isRefreshing = refreshing,
                            onRefresh = { reload(true) },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                        LazyColumn(
                            state = shelfListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = if (selectionMode) 150.dp else 96.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(list, key = { it.id }) { book ->
                                val selected = book.id in selectedIds
                                val statusLine = shelfStatusLine(book)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selectionMode && selected) Color(0x3322181E) else Color.Transparent)
                                        .then(if (selectionMode && selected) Modifier.border(1.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
                                        .combinedClickable(
                                            onClick = {
                                                if (selectionMode) toggle(book.id) else onOpenBook(book)
                                            },
                                            onLongClick = {
                                                if (!selectionMode) {
                                                    selectionMode = true
                                                    selectedIds = setOf(book.id)
                                                } else {
                                                    toggle(book.id)
                                                }
                                            },
                                        )
                                        .padding(horizontal = 4.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    ShelfCover(
                                        book = book,
                                        modifier = Modifier.width(64.dp).height(86.dp).clip(RoundedCornerShape(8.dp)).background(AppBgSoft),
                                        selectionMode = selectionMode,
                                        selected = selected,
                                        shape = RoundedCornerShape(8.dp),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            book.title,
                                            color = TextMain,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(5.dp))
                                        Text(
                                            shelfUnreadLine(book),
                                            color = TextDim,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (statusLine.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                statusLine,
                                                color = TextDim,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (!selectionMode) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .clickable { detailBook = book }
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                "⋮",
                                                color = TextDim,
                                                fontSize = 20.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                    } else {
                        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                            isRefreshing = refreshing,
                            onRefresh = { reload(true) },
                            modifier = Modifier.fillMaxSize(),
                        ) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            state = shelfGridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = if (selectionMode) 150.dp else 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            gridItems(list, key = { it.id }) { book ->
                                val selected = book.id in selectedIds
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            onClick = {
                                                if (selectionMode) toggle(book.id) else onOpenBook(book)
                                            },
                                            onLongClick = {
                                                if (!selectionMode) {
                                                    selectionMode = true
                                                    selectedIds = setOf(book.id)
                                                } else {
                                                    toggle(book.id)
                                                }
                                            },
                                        ),
                                ) {
                                    ShelfCover(
                                        book = book,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(8.dp)).background(AppBgSoft),
                                        selectionMode = selectionMode,
                                        selected = selected,
                                        shape = RoundedCornerShape(8.dp),
                                    )
                                    Spacer(Modifier.height(7.dp))
                                    Text(
                                        book.title,
                                        color = if (selectionMode && selected) Accent else Color(0xFFE8E8EA),
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        fontWeight = FontWeight.Normal,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        shelfUnreadLine(book),
                                        color = TextDim,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
        val showShelfBackTop =
            !selectionMode && (
                if (posterMode) {
                    shelfGridState.firstVisibleItemIndex >= 20
                } else {
                    shelfListState.firstVisibleItemIndex >= 20
                }
            )
        if (showShelfBackTop && books?.isNotEmpty() == true) {
            BackToTopButton(
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 94.dp),
            ) {
                scope.launch {
                    if (posterMode) shelfGridState.scrollToItem(0) else shelfListState.scrollToItem(0)
                }
            }
        }
        if (selectionMode && TomatoAccountManager.signedIn && books?.isNotEmpty() == true) {
            Row(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selectedIds.isEmpty()) Color(0xFF3A2E33) else Accent)
                        .clickable(enabled = selectedIds.isNotEmpty() && !deleting) { showDeleteConfirm = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (deleting) "删除中…" else "从书架删除（${selectedIds.size}）",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
    if (showDeleteConfirm) {
        Dialog(onDismissRequest = { if (!deleting) showDeleteConfirm = false }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardBg).padding(20.dp),
            ) {
                Text("移出书架", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("确定从番茄书架删除选中的 ${selectedIds.size} 本书吗？", color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).clickable(enabled = !deleting) { showDeleteConfirm = false },
                        contentAlignment = Alignment.Center,
                    ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(Accent).clickable(enabled = !deleting) {
                            val ids = selectedIds.toList()
                            if (ids.isEmpty()) return@clickable
                            deleting = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { TomatoAccountManager.removeFromShelf(ids) }
                                }
                                deleting = false
                                showDeleteConfirm = false
                                result.onSuccess {
                                    books = books?.filterNot { it.id in ids }
                                    selectedIds = emptySet()
                                    selectionMode = false
                                    android.widget.Toast.makeText(context, "已从书架删除 ${ids.size} 本", android.widget.Toast.LENGTH_SHORT).show()
                                }.onFailure {
                                    android.widget.Toast.makeText(context, it.message ?: "删除失败", android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (deleting) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("删除", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    detailBook?.let { book ->
        TomatoBookDetailSheet(
            book = book,
            onDismiss = { detailBook = null },
            onRead = { target ->
                detailBook = null
                onOpenBook(target)
            },
            onDeleted = { id ->
                books = books?.filterNot { it.id == id }
                selectedIds = selectedIds - id
            },
        )
    }

}

private data class ShelfBadgeStyle(val text: String, val background: Color, val foreground: Color)

private fun shelfBadge(book: TomatoBook): ShelfBadgeStyle? {
    val created = book.creationStatus
    val stop = book.updateStop
    val updated = book.updateStatus
    return when {
        created == "4" || stop == "1" -> ShelfBadgeStyle("断更", Color(0xCC6B6B72), Color.White)
        created == "0" && updated != "1" -> ShelfBadgeStyle("完结", Color(0xFFE6E6E6), Color(0xFF333333))
        updated == "1" -> ShelfBadgeStyle("更新", Color(0xFFE8642C), Color.White)
        created == "0" -> ShelfBadgeStyle("完结", Color(0xFFE6E6E6), Color(0xFF333333))
        else -> null
    }
}

private fun shelfUnreadLine(book: TomatoBook): String =
    when {
        book.unreadChapters > 0 -> "${book.unreadChapters}章未读"
        book.unreadChapters == 0 -> "已读完"
        book.chapterCount > 0 -> "${book.chapterCount}章未读"
        else -> book.author
    }

private fun shelfStatusLine(book: TomatoBook): String {
    val created = book.creationStatus
    val stop = book.updateStop
    val updated = book.updateStatus
    val count = book.chapterCount
    val stopped = created == "4" || stop == "1"
    return when {
        stopped -> if (count > 0) "断更 · 共${count}章" else "断更"
        updated == "1" && book.lastPublishTime > 0 -> {
            val ago = formatPublishAgo(book.lastPublishTime * 1000)
            val chapter = book.lastChapterTitle.trim()
            if (chapter.isNotBlank()) "${ago}更新 · $chapter" else "${ago}更新"
        }
        created == "0" -> if (count > 0) "已完结 · 共${count}章" else "已完结"
        count > 0 -> "连载中 · 共${count}章"
        else -> ""
    }
}

private fun formatPublishAgo(ms: Long): String {
    val now = System.currentTimeMillis()
    if (ms <= 0 || ms > now + 60_000) return ""
    val diff = (now - ms).coerceAtLeast(0)
    return when {
        diff < 60 * 60 * 1000L -> "${(diff / 60_000L).coerceAtLeast(1)}分钟前"
        diff < 24 * 60 * 60 * 1000L -> "${diff / (60 * 60 * 1000L)}小时前"
        diff < 30 * 24 * 60 * 60 * 1000L -> "${diff / (24 * 60 * 60 * 1000L)}天前"
        else -> java.text.SimpleDateFormat("MM-dd", java.util.Locale.getDefault()).format(java.util.Date(ms))
    }
}

@Composable
private fun ShelfCover(
    book: TomatoBook,
    modifier: Modifier,
    selectionMode: Boolean,
    selected: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
) {
    Box(modifier.then(if (selectionMode && selected) Modifier.border(2.dp, Accent, shape) else Modifier)) {
        AsyncImage(
            model = book.cover,
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        shelfBadge(book)?.let { badge ->
            Text(
                badge.text,
                color = badge.foreground,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(badge.background)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(if (selected) Accent else Color(0xAA000000))
                    .border(1.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun TomatoBookDetailSheet(
    book: TomatoBook,
    onDismiss: () -> Unit,
    onRead: (TomatoBook) -> Unit,
    onDeleted: (String) -> Unit,
    onHeightChanged: (Int) -> Unit = {},
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var inShelf by remember(book.id) { mutableStateOf(TomatoAccountManager.cachedShelfContains(book.id)) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val statusLabel =
        when {
            book.creationStatus == "4" || book.updateStop == "1" -> "断更"
            book.creationStatus == "0" -> "完结"
            else -> "连载中"
        }
    val updateLabel =
        when {
            book.creationStatus == "4" || book.updateStop == "1" -> "断更"
            book.creationStatus == "0" -> "完结"
            book.keepUpdateDays > 0 -> "连续更新${book.keepUpdateDays}天"
            else -> "连载中"
        }
    val nowMs = System.currentTimeMillis()
    val readMs =
        if (book.lastReadTime in 1..9_999_999_999L) book.lastReadTime * 1000 else book.lastReadTime
    val addedMs =
        if (book.addShelfTime in 1..9_999_999_999L) book.addShelfTime * 1000 else book.addShelfTime
    val readDays = if (readMs > 0) ((nowMs - readMs).coerceAtLeast(0L) / 86_400_000L) else -1L
    val addedDays = if (addedMs > 0) ((nowMs - addedMs).coerceAtLeast(0L) / 86_400_000L) else -1L
    val abstractText = remember(book.abstract) { decodeBookText(book.abstract) }
    val bottomNavHeight = LocalBottomNavHeight.current
    val hasBottomNav = bottomNavHeight > 0.dp
    LaunchedEffect(book.id, TomatoAccountManager.signedIn) {
        if (!TomatoAccountManager.signedIn) {
            inShelf = false
            return@LaunchedEffect
        }
        TomatoAccountManager.cachedShelfContains(book.id)?.let { inShelf = it }
        val fresh =
            withContext(Dispatchers.IO) {
                runCatching { TomatoAccountManager.shelfContains(book.id) }.getOrNull()
            }
        if (fresh != null) inShelf = fresh
    }
    BackHandler(enabled = !deleting && !adding) { onDismiss() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(40f)
            .padding(bottom = bottomNavHeight)
            .background(Color(0x99000000))
            .clickable(enabled = !deleting) { onDismiss() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(Color(0xFF1A1B21))
                .clickable(enabled = false) {}
                .then(if (hasBottomNav) Modifier else Modifier.navigationBarsPadding())
                .onSizeChanged { onHeightChanged(it.height) }
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(top = 10.dp, bottom = 16.dp),
        ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).width(38.dp).height(4.dp)
                        .clip(RoundedCornerShape(999.dp)).background(Color(0x66FFFFFF)),
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(
                        model = book.cover,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(88.dp).height(118.dp).clip(RoundedCornerShape(8.dp)).background(AppBgSoft),
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            book.title,
                            color = TextMain,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            listOf(book.author.ifBlank { "佚名" }, statusLabel).joinToString(" · "),
                            color = TextSub,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (book.readChapterOrder > 0) "继续阅读" else "阅读",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFFE8642C))
                                    .clickable { onRead(book) }
                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            when (inShelf) {
                                true ->
                                    Text(
                                        "删除",
                                        color = Color(0xFFE85555),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable(enabled = !adding) { showDeleteConfirm = true }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                false ->
                                    Text(
                                        if (adding) "加入中…" else "加入书架",
                                        color = Color(0xFFFF8A5B),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable(enabled = !adding) {
                                                if (adding) return@clickable
                                                adding = true
                                                scope.launch {
                                                    val result =
                                                        withContext(Dispatchers.IO) {
                                                            runCatching { TomatoAccountManager.addToShelf(book.id) }
                                                        }
                                                    adding = false
                                                    result.onSuccess {
                                                        inShelf = true
                                                        android.widget.Toast.makeText(context, "已加入书架", android.widget.Toast.LENGTH_SHORT).show()
                                                    }.onFailure {
                                                        android.widget.Toast.makeText(context, it.message ?: "加入书架失败", android.widget.Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    )
                                else -> Unit
                            }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    DetailStatColumn(
                        top = if (book.readChapterOrder > 0) "读到 ${book.readChapterOrder} 章" else "尚未阅读",
                        bottom = if (book.chapterCount > 0) "共${book.chapterCount}章" else "",
                    )
                    DetailStatColumn(
                        top = formatHomeWordCount(book.wordCount),
                        bottom = updateLabel,
                    )
                    DetailStatColumn(
                        top =
                            when {
                                readMs <= 0 -> "--"
                                readDays <= 0 -> "今天"
                                else -> "${readDays}天前"
                            },
                        bottom = "阅读过",
                    )
                    DetailStatColumn(
                        top = if (addedDays >= 0) "${addedDays}天" else "--",
                        bottom = "已加入书架",
                    )
                }
                if (abstractText.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    val maxAbstractHeight = with(LocalDensity.current) { (21.sp * 7).toDp() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = maxAbstractHeight)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            abstractText,
                            color = TextSub,
                            fontSize = 13.sp,
                            lineHeight = 21.sp,
                        )
                    }
                }
        }
    }
    if (showDeleteConfirm) {
        Dialog(onDismissRequest = { if (!deleting) showDeleteConfirm = false }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardBg).padding(20.dp),
            ) {
                Text("移出书架", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("确定从番茄书架删除《${book.title.take(24)}》吗？", color = TextSub, fontSize = 14.sp)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).clickable(enabled = !deleting) { showDeleteConfirm = false },
                        contentAlignment = Alignment.Center,
                    ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(Accent).clickable(enabled = !deleting) {
                            deleting = true
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { TomatoAccountManager.removeFromShelf(listOf(book.id)) }
                                }
                                deleting = false
                                showDeleteConfirm = false
                                result.onSuccess {
                                    onDeleted(book.id)
                                    android.widget.Toast.makeText(context, "已从书架删除", android.widget.Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }.onFailure {
                                    android.widget.Toast.makeText(context, it.message ?: "删除失败", android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (deleting) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("删除", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailStatColumn(top: String, bottom: String) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(top, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text(bottom, color = TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun decodeBookText(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
        .replace("&#10;", "\n")
        .replace("&#13;", "")
        .replace("&#12288;", "\u3000")
        .replace("&nbsp;", " ")
        .trim()
}

@Composable
private fun MessageImagesRow(images: List<String>, onOpen: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        images.take(3).forEach { url ->
            AsyncImage(
                model = url,
                contentDescription = "消息图片",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF2A2E3E))
                    .clickable { onOpen(url) },
            )
        }
    }
}

@Composable
private fun MessageHeartIcon(liked: Boolean) {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val path = heartOutlinePath(w, h)
        if (liked) {
            drawPath(path, Color(0xFFFF5A6E))
        } else {
            drawPath(path, Color(0xFF9EA3B0), style = Stroke(width = w * 0.09f))
        }
    }
}

@Composable
private fun MessageReplyIcon() {
    Canvas(Modifier.size(14.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f)
        drawRoundRect(
            color = Color(0xFF9EA3B0),
            topLeft = Offset(w * 0.08f, h * 0.12f),
            size = Size(w * 0.84f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.26f, w * 0.26f),
            style = stroke,
        )
        val tail = Path().apply {
            moveTo(w * 0.30f, h * 0.70f)
            lineTo(w * 0.24f, h * 0.92f)
            lineTo(w * 0.48f, h * 0.74f)
        }
        drawPath(tail, Color(0xFF9EA3B0), style = stroke)
    }
}

private data class ReplyDraftImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val bitmap: Bitmap,
)

@Composable
private fun ComposerImageIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.075f)
        drawRoundRect(
            color = Color(0xFFD7D9E0),
            topLeft = Offset(w * 0.08f, h * 0.12f),
            size = Size(w * 0.84f, h * 0.76f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = stroke,
        )
        val p = Path().apply {
            moveTo(w * 0.16f, h * 0.72f)
            lineTo(w * 0.38f, h * 0.48f)
            lineTo(w * 0.56f, h * 0.66f)
            lineTo(w * 0.68f, h * 0.54f)
            lineTo(w * 0.86f, h * 0.74f)
        }
        drawPath(p, Color(0xFFD7D9E0), style = stroke)
        drawCircle(Color(0xFFD7D9E0), radius = w * 0.055f, center = Offset(w * 0.66f, h * 0.34f))
    }
}

@Composable
private fun ComposerEmojiIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.075f)
        drawCircle(Color(0xFFD7D9E0), radius = w * 0.42f, center = Offset(w / 2f, h / 2f), style = stroke)
        drawCircle(Color(0xFFD7D9E0), radius = w * 0.045f, center = Offset(w * 0.36f, h * 0.42f))
        drawCircle(Color(0xFFD7D9E0), radius = w * 0.045f, center = Offset(w * 0.64f, h * 0.42f))
        val p = Path().apply {
            moveTo(w * 0.32f, h * 0.58f)
            quadraticBezierTo(w * 0.5f, h * 0.78f, w * 0.68f, h * 0.58f)
        }
        drawPath(p, Color(0xFFD7D9E0), style = stroke)
    }
}

@Composable
private fun ComposerKeyboardIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.075f)
        drawRoundRect(
            color = Color(0xFFD7D9E0),
            topLeft = Offset(w * 0.06f, h * 0.20f),
            size = Size(w * 0.88f, h * 0.60f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke,
        )
        val dot = Color(0xFFD7D9E0)
        for (r in 0..1) {
            for (c in 0..3) {
                drawCircle(dot, radius = w * 0.035f, center = Offset(w * (0.22f + c * 0.19f), h * (0.38f + r * 0.16f)))
            }
        }
        drawLine(dot, Offset(w * 0.30f, h * 0.68f), Offset(w * 0.70f, h * 0.68f), strokeWidth = w * 0.07f)
    }
}

@Composable
private fun ComposerSearchIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f)
        drawCircle(Color(0xFFD7D9E0), radius = w * 0.30f, center = Offset(w * 0.42f, h * 0.42f), style = stroke)
        drawLine(Color(0xFFD7D9E0), Offset(w * 0.64f, h * 0.64f), Offset(w * 0.88f, h * 0.88f), strokeWidth = w * 0.10f)
    }
}

@Composable
private fun ComposerHeartTabIcon() {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        drawPath(heartOutlinePath(w, h), Color(0xFFD7D9E0), style = Stroke(width = w * 0.085f))
    }
}

@Composable
private fun QuickEmojiRow(keys: List<String>, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF17181C))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        keys.take(7).forEach { key ->
            val url = commentEmojiUrl(key) ?: return@forEach
            AsyncImage(
                model = url,
                contentDescription = key,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(34.dp).clickable { onPick(key) },
            )
        }
    }
}

@Composable
private fun ReplyEmojiPanel(
    onPickEmoji: (String) -> Unit,
    onPickImage: (TomatoEmoticonImage) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var favoriteItems by remember { mutableStateOf<List<TomatoEmoticonImage>?>(null) }
    var favoriteLoading by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var searchItems by remember { mutableStateOf<List<TomatoEmoticonImage>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(tab) {
        if (tab == 1 && favoriteItems == null && !favoriteLoading) {
            favoriteLoading = true
            val result = runCatching { TomatoAccountManager.favouriteEmoticons() }
            favoriteItems = result.getOrDefault(emptyList())
            favoriteLoading = false
        }
    }
    LaunchedEffect(tab, searchText) {
        if (tab != 2) return@LaunchedEffect
        val kw = searchText.trim()
        if (kw.isEmpty()) {
            searchItems = emptyList()
            searchLoading = false
            return@LaunchedEffect
        }
        delay(350)
        searchLoading = true
        val result = runCatching { TomatoAccountManager.searchEmoticons(kw) }
        searchItems = result.getOrDefault(emptyList())
        searchLoading = false
    }
    Column(
        Modifier
            .fillMaxWidth()
            .height(340.dp)
            .background(Color(0xFF121317)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).clickable { tab = 2 },
                contentAlignment = Alignment.Center,
            ) { ComposerSearchIcon() }
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (tab == 0) Color(0xFF2A2B32) else Color.Transparent)
                    .clickable { tab = 0 },
                contentAlignment = Alignment.Center,
            ) { ComposerEmojiIcon() }
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (tab == 1) Color(0xFF2A2B32) else Color.Transparent)
                    .clickable { tab = 1 },
                contentAlignment = Alignment.Center,
            ) { ComposerHeartTabIcon() }
        }
        when (tab) {
            0 -> LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                gridItems(commentOfficialEmojiKeys) { key ->
                    val url = commentEmojiUrl(key) ?: return@gridItems
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clickable { onPickEmoji(key) }, contentAlignment = Alignment.Center) {
                        AsyncImage(
                            model = url,
                            contentDescription = key,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                }
            }
            1 -> Box(Modifier.fillMaxSize()) {
                when {
                    favoriteLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent, strokeWidth = 2.dp)
                    favoriteItems.isNullOrEmpty() -> Text("暂无收藏表情", color = TextSub, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
                    else -> LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        gridItems(favoriteItems.orEmpty()) { item ->
                            AsyncImage(
                                model = item.url,
                                contentDescription = item.name.ifBlank { "收藏表情" },
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable { onPickImage(item) },
                            )
                        }
                    }
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xFF23242A))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    if (searchText.isEmpty()) Text("搜索表情", color = TextDim, fontSize = 13.sp)
                    androidx.compose.foundation.text.BasicTextField(
                        value = searchText,
                        onValueChange = { if (it.length <= 40) searchText = it },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = TextMain, fontSize = 13.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(Modifier.fillMaxSize()) {
                    when {
                        searchLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent, strokeWidth = 2.dp)
                        searchText.isBlank() -> Text("输入关键词搜索表情", color = TextDim, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
                        searchItems.isEmpty() -> Text("没有找到相关表情", color = TextSub, fontSize = 13.sp, modifier = Modifier.align(Alignment.Center))
                        else -> LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            gridItems(searchItems) { item ->
                                AsyncImage(
                                    model = item.url,
                                    contentDescription = item.name.ifBlank { "搜索表情" },
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).clickable { onPickImage(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)
@Composable
fun TomatoMessagesPage(
    onOpenBook: (TomatoBook) -> Unit,
    onOpenMessageBook: ((TomatoBook, String?, Int, String?) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var groupType by remember { mutableIntStateOf(2) }
    var messageList by remember { mutableStateOf<List<TomatoMessage>>(emptyList()) }
    var hasMore by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unreadTotal by remember { mutableIntStateOf(0) }
    var replyTarget by remember { mutableStateOf<TomatoMessage?>(null) }
    var replyText by remember { mutableStateOf("") }
    var sendingReply by remember { mutableStateOf(false) }
    val openMessageTarget: (TomatoMessage) -> Unit = { item ->
        if (item.bookId.matches(Regex("[0-9]{1,30}"))) {
            val targetBook = TomatoBook(item.bookId, item.bookTitle.ifBlank { "番茄原著" })
            val chapterId = item.chapterId.takeIf { it.matches(Regex("[0-9]{1,30}")) }
            if (onOpenMessageBook != null) {
                onOpenMessageBook(targetBook, chapterId, item.paraIndex, item.focusCommentId)
            } else {
                onOpenBook(targetBook)
            }
        }
    }
    var previewImage by remember { mutableStateOf<String?>(null) }
    var savingImage by remember { mutableStateOf(false) }
    var emojiPanelOpen by remember { mutableStateOf(false) }
    var recentEmojiKeys by remember { mutableStateOf(commentOfficialEmojiKeys.take(7)) }
    var draftImages by remember { mutableStateOf<List<ReplyDraftImage>>(emptyList()) }
    val context = LocalContext.current
    val bottomNavHeight = LocalBottomNavHeight.current
    val listState = rememberLazyListState()
    var replyEditText by remember { mutableStateOf<android.widget.EditText?>(null) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val draft =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("读取图片失败")
                            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("图片解析失败")
                            val maxDim = 1280
                            val ratio = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height))
                            val scaled =
                                if (ratio < 1f) {
                                    Bitmap.createScaledBitmap(
                                        bitmap,
                                        (bitmap.width * ratio).toInt().coerceAtLeast(1),
                                        (bitmap.height * ratio).toInt().coerceAtLeast(1),
                                        true,
                                    )
                                } else bitmap
                            val out = java.io.ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                            ReplyDraftImage(out.toByteArray(), scaled.width, scaled.height, scaled)
                        }.getOrNull()
                    }
                if (draft != null) {
                    if (draftImages.size >= 9) {
                        android.widget.Toast.makeText(context, "最多添加 9 张图片", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        draftImages = draftImages + draft
                    }
                } else {
                    android.widget.Toast.makeText(context, "图片读取失败", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun addRecentEmoji(key: String) {
        val next = (listOf(key) + recentEmojiKeys.filter { it != key }).take(7)
        recentEmojiKeys = next
    }

    fun pickEmoji(key: String) {
        replyText = (replyText + "[$key]").take(500)
        addRecentEmoji(key)
    }

    fun addRemoteImage(img: TomatoEmoticonImage) {
        scope.launch {
            val draft =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val conn = (java.net.URL(img.url).openConnection() as java.net.HttpURLConnection).apply {
                            connectTimeout = 10000
                            readTimeout = 15000
                            setRequestProperty("User-Agent", "Mozilla/5.0")
                        }
                        val bytes = conn.inputStream.use { it.readBytes() }
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("图片解析失败")
                        val maxDim = 1280
                        val ratio = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height))
                        val scaled =
                            if (ratio < 1f) {
                                Bitmap.createScaledBitmap(
                                    bitmap,
                                    (bitmap.width * ratio).toInt().coerceAtLeast(1),
                                    (bitmap.height * ratio).toInt().coerceAtLeast(1),
                                    true,
                                )
                            } else bitmap
                        val out = java.io.ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                        ReplyDraftImage(out.toByteArray(), scaled.width, scaled.height, scaled)
                    }.getOrNull()
                }
            if (draft != null) {
                if (draftImages.size < 9) draftImages = draftImages + draft
            } else {
                android.widget.Toast.makeText(context, "表情添加失败", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun submitReply() {
        val target = replyTarget ?: return
        val text = replyText.trim()
        if (sendingReply) return
        if (text.isEmpty() && draftImages.isEmpty()) return
        sendingReply = true
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val uploaded =
                            draftImages.mapIndexed { index, img ->
                                TomatoAccountManager.uploadCommentPicture(
                                    img.bytes,
                                    "reply_${System.currentTimeMillis()}_$index.jpg",
                                    "image/jpeg",
                                    img.width,
                                    img.height,
                                )
                            }
                        TomatoAccountManager.replyToComment(
                            target.bookId,
                            target.groupId,
                            target.commentId,
                            text,
                            uploaded,
                        )
                    }
                }
            sendingReply = false
            result.onSuccess {
                android.widget.Toast.makeText(context, "回复已提交", android.widget.Toast.LENGTH_SHORT).show()
                replyTarget = null
                replyText = ""
                draftImages = emptyList()
                emojiPanelOpen = false
            }.onFailure {
                android.widget.Toast.makeText(context, it.message ?: "回复失败", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    fun load(group: Int, reset: Boolean, isRefresh: Boolean = false) {
        if (!reset && (loading || loadingMore || refreshing || !hasMore)) return
        if (reset && (loading || refreshing)) return
        scope.launch {
            if (!TomatoAccountManager.signedIn) {
                loading = false
                refreshing = false
                messageList = emptyList()
                return@launch
            }
            if (reset) {
                if (isRefresh) refreshing = true else loading = true
                error = null
                if (!isRefresh) messageList = emptyList()
                cursor = ""
                hasMore = false
            } else {
                loadingMore = true
            }
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        TomatoAccountManager.messages(group, if (reset) "" else cursor)
                    }
                }
            result.onSuccess { page: TomatoMessagePage ->
                messageList = if (reset) page.items else messageList + page.items
                hasMore = page.hasMore
                cursor = page.nextCursor
                if (reset && isRefresh) {
                    scope.launch { runCatching { listState.scrollToItem(0) } }
                }
            }.onFailure {
                if (!isRefresh || messageList.isEmpty()) error = it.message ?: "消息加载失败"
            }
            loading = false
            loadingMore = false
            refreshing = false
        }
    }

    LaunchedEffect(groupType, TomatoAccountManager.signedIn) {
        if (!TomatoAccountManager.signedIn) {
            loading = false
            messageList = emptyList()
            return@LaunchedEffect
        }
        load(groupType, true)
        scope.launch { runCatching { listState.scrollToItem(0) } }
        val u = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.unread() }.getOrNull() }
        if (u != null) unreadTotal = u.total
    }

    LaunchedEffect(listState, groupType, TomatoAccountManager.signedIn) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                val total = messageList.size
                if (hasMore && !loading && !loadingMore && total > 0 && last >= total - 3) {
                    load(groupType, false)
                }
            }
    }

    DisposableEffect(replyTarget != null) {
        MainBottomNavState.hidden = replyTarget != null
        onDispose { MainBottomNavState.hidden = false }
    }

    BackHandler(enabled = replyTarget != null) {
        if (emojiPanelOpen) emojiPanelOpen = false else replyTarget = null
    }

    LaunchedEffect(replyTarget) {
        if (replyTarget != null) {
            replyText = ""
            draftImages = emptyList()
            emojiPanelOpen = false
            delay(150)
            runCatching { replyEditText?.requestFocus() }
            keyboard?.show()
        } else {
            runCatching { replyEditText?.clearFocus() }
            keyboard?.hide()
        }
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when {
                    !TomatoAccountManager.signedIn -> Column(
                        Modifier.fillMaxSize().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("请先到「我的 → 设置」登录番茄小说", color = TextSub, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("登录后可在这里查看消息记录", color = TextDim, fontSize = 12.sp)
                    }
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                    error != null && messageList.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(error ?: "消息加载失败", color = TextSub, fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "重试",
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).clickable { load(groupType, true) }.padding(horizontal = 18.dp, vertical = 8.dp),
                        )
                    }
                    else -> {
                        if (messageList.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text("暂无消息", color = TextSub, fontSize = 14.sp)
                            }
                        } else {
                            val readOnly = groupType == 3
                            androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                                isRefreshing = refreshing,
                                onRefresh = { load(groupType, true, isRefresh = true) },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(messageList, key = { it.id.ifBlank { it.hashCode().toString() } }) { item ->
                                    val canReply = !readOnly && item.type != 100 &&
                                        item.commentId.isNotBlank() && item.bookId.isNotBlank()
                                    val hasBook = item.bookTitle.isNotBlank()
                                    val displayAction = when {
                                        item.action.isNotBlank() && item.type == 101 -> "回复你：${item.action}"
                                        item.action.isNotBlank() -> item.action
                                        item.type == 101 -> "回复了你的评论"
                                        else -> "与你的评论互动"
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg).clickable { openMessageTarget(item) }.padding(10.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Column(
                                            modifier = Modifier.width(38.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            AsyncImage(
                                                model = item.senderAvatar,
                                                contentDescription = item.senderName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(38.dp).clip(CircleShape).background(AppBgSoft),
                                            )
                                            if (canReply) {
                                                Spacer(Modifier.height(26.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .width(36.dp)
                                                        .height(26.dp)
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(Color(0xFF4A5068))
                                                        .clickable {
                                                            replyTarget = item
                                                            replyText = ""
                                                        },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("回复", color = Color(0xFFF2F3F7), fontSize = 12.sp, maxLines = 1)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    item.senderName,
                                                    color = TextMain,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Text(
                                                    formatMessageTime(item.createdAt),
                                                    color = TextDim,
                                                    fontSize = 11.sp,
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            CommentRichText(
                                                text = displayAction,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp,
                                                color = TextMain,
                                            )
                                            if (item.images.isNotEmpty()) {
                                                Spacer(Modifier.height(6.dp))
                                                MessageImagesRow(item.images) { previewImage = it }
                                            }
                                            if (item.quote.isNotBlank() || item.quoteImages.isNotEmpty()) {
                                                Spacer(Modifier.height(5.dp))
                                                if (item.quote.isNotBlank()) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Box(Modifier.width(2.dp).height(16.dp).background(Color(0x55FFFFFF)))
                                                        Spacer(Modifier.width(6.dp))
                                                        CommentRichText(
                                                            text = item.quote,
                                                            fontSize = 12.sp,
                                                            lineHeight = 17.sp,
                                                            color = TextSub,
                                                            maxLines = 1,
                                                            modifier = Modifier.weight(1f),
                                                        )
                                                    }
                                                }
                                                if (item.quoteImages.isNotEmpty()) {
                                                    Spacer(Modifier.height(6.dp))
                                                    MessageImagesRow(item.quoteImages) { previewImage = it }
                                                }
                                            }
                                            if (hasBook) {
                                                Spacer(Modifier.height(8.dp))
                                                Text(
                                                    "出自《${item.bookTitle}》 ›",
                                                    color = TextSub,
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(Color(0xFF1E212B))
                                                        .clickable(enabled = item.bookId.matches(Regex("[0-9]{1,30}"))) {
                                                            openMessageTarget(item)
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                                if (loadingMore) {
                                    item {
                                        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                                                Text("加载中…", color = TextSub, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }
                }
            }
            if (replyTarget != null) {
                val target = replyTarget!!
                val canSend = !sendingReply && (replyText.isNotBlank() || draftImages.isNotEmpty())
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1B1C20))
                        .navigationBarsPadding(),
                ) {
                    if (draftImages.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            draftImages.forEachIndexed { index, img ->
                                Box(Modifier.size(58.dp)) {
                                    Image(
                                        bitmap = img.bitmap.asImageBitmap(),
                                        contentDescription = "待发送图片",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(58.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xCC000000))
                                            .clickable { draftImages = draftImages.filterIndexed { i, _ -> i != index } },
                                        contentAlignment = Alignment.Center,
                                    ) { Text("×", color = Color.White, fontSize = 13.sp) }
                                }
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF2B2C31))
                                .padding(horizontal = 12.dp, vertical = 11.dp),
                        ) {
                            CommentEmojiInputField(
                                value = replyText,
                                onValueChange = { if (it.length <= 500) replyText = it },
                                placeholder = "回复 ${target.senderName}：",
                                modifier = Modifier.fillMaxWidth(),
                                onFocusChanged = { focused -> if (focused && emojiPanelOpen) emojiPanelOpen = false },
                                onView = { replyEditText = it },
                                minLines = 1,
                                maxLines = 5,
                                textSizeSp = 15f,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).clickable(enabled = !sendingReply) {
                                    imagePicker.launch("image/*")
                                },
                                contentAlignment = Alignment.Center,
                            ) { ComposerImageIcon() }
                            Spacer(Modifier.width(14.dp))
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).clickable {
                                    if (emojiPanelOpen) {
                                        emojiPanelOpen = false
                                        runCatching { replyEditText?.requestFocus() }
                                        keyboard?.show()
                                    } else {
                                        emojiPanelOpen = true
                                        keyboard?.hide()
                                        runCatching { replyEditText?.clearFocus() }
                                    }
                                },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (emojiPanelOpen) ComposerKeyboardIcon() else ComposerEmojiIcon()
                            }
                            Spacer(Modifier.width(14.dp))
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).clickable(enabled = !sendingReply) {
                                    if (replyText.length < 500) replyText += "@"
                                },
                                contentAlignment = Alignment.Center,
                            ) { Text("@", color = Color(0xFFD7D9E0), fontSize = 23.sp, fontWeight = FontWeight.Medium) }
                            Spacer(Modifier.weight(1f))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (canSend) Accent else Color(0xFF5A3B40))
                                    .clickable(enabled = canSend) { submitReply() }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (sendingReply) {
                                    CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                                } else {
                                    Text("发表", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    if (emojiPanelOpen) {
                        ReplyEmojiPanel(
                            onPickEmoji = { key -> pickEmoji(key) },
                            onPickImage = { img -> addRemoteImage(img) },
                        )
                    } else if (imeVisible) {
                        QuickEmojiRow(recentEmojiKeys) { key -> pickEmoji(key) }
                    }
                }
            } else if (TomatoAccountManager.signedIn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomNavHeight),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(2 to "回复", 3 to "点赞").forEach { (g, label) ->
                        val selected = groupType == g
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (selected) Accent else CardBg)
                                .clickable { if (groupType != g) groupType = g }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (selected) Color.White else TextSub,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
    previewImage?.let { url ->
        var showImageActions by remember(url) { mutableStateOf(false) }
        suspend fun fetchPreviewBitmap(): Bitmap? =
            withContext(Dispatchers.IO) {
                runCatching {
                    val conn =
                        (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                            connectTimeout = 10000
                            readTimeout = 15000
                            setRequestProperty("User-Agent", "Mozilla/5.0")
                        }
                    val bytes = conn.inputStream.use { it.readBytes() }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
            }
        fun addSticker() {
            scope.launch {
                val ok =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bitmap = fetchPreviewBitmap() ?: error("图片解析失败")
                            val dir = File(context.filesDir, "stickers").apply { mkdirs() }
                            val file = File(dir, "sticker_${System.currentTimeMillis()}.png")
                            file.outputStream().use { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            }
                        }.isSuccess
                    }
                android.widget.Toast.makeText(
                    context,
                    if (ok) "已添加到表情" else "添加表情失败",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
        fun saveImage() {
            if (savingImage) return
            savingImage = true
            scope.launch {
                val ok =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val bitmap = fetchPreviewBitmap() ?: error("图片解析失败")
                            val resolver = context.contentResolver
                            val values = ContentValues().apply {
                                put(
                                    MediaStore.Images.Media.DISPLAY_NAME,
                                    "hongguo_${System.currentTimeMillis()}.jpg",
                                )
                                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                put(
                                    MediaStore.Images.Media.RELATIVE_PATH,
                                    Environment.DIRECTORY_PICTURES + "/红果",
                                )
                                put(MediaStore.Images.Media.IS_PENDING, 1)
                            }
                            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                ?: error("无法创建图片文件")
                            try {
                                val out = resolver.openOutputStream(uri) ?: error("无法写入图片")
                                out.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                                values.clear()
                                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                                resolver.update(uri, values, null, null)
                            } catch (t: Throwable) {
                                runCatching { resolver.delete(uri, null, null) }
                                throw t
                            }
                        }.isSuccess
                    }
                savingImage = false
                android.widget.Toast.makeText(
                    context,
                    if (ok) "图片已保存到相册" else "图片保存失败",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
        Dialog(
            onDismissRequest = {
                if (showImageActions) showImageActions = false else previewImage = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Column(Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .combinedClickable(
                                onClick = { previewImage = null },
                                onLongClick = { showImageActions = true },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = url,
                            contentDescription = "消息图片",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black)
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            "添加到表情",
                            color = Color(0xFFE8E9EE),
                            fontSize = 14.sp,
                            modifier = Modifier.clickable { addSticker() },
                        )
                        Spacer(Modifier.width(24.dp))
                        Text(
                            "保存",
                            color = Color(0xFFE8E9EE),
                            fontSize = 14.sp,
                            modifier = Modifier.clickable(enabled = !savingImage) { saveImage() },
                        )
                    }
                }
                if (showImageActions) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color(0x66000000))
                            .clickable { showImageActions = false },
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                            .background(Color(0xFF1B1C20))
                            .navigationBarsPadding()
                            .padding(top = 4.dp, bottom = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !savingImage) {
                                    showImageActions = false
                                    saveImage()
                                }
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("保存", color = Color(0xFFEDEEF2), fontSize = 15.sp)
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF)))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showImageActions = false
                                    addSticker()
                                }
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("添加到表情", color = Color(0xFFEDEEF2), fontSize = 15.sp)
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF)))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showImageActions = false }
                                .padding(vertical = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("取消", color = Color(0xFFEDEEF2), fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TomatoBookshelfDialog(onDismiss: () -> Unit) {
    var books by remember { mutableStateOf<List<TomatoBook>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var readerBook by remember { mutableStateOf<TomatoBook?>(null) }
    var showLogin by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun reload(force: Boolean) {
        scope.launch {
            if (force) refreshing = true else loading = true
            error = null
            val result = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.shelfBooks(force) } }
            result.onSuccess { books = it }.onFailure { error = it.message ?: "书架加载失败" }
            loading = false
            refreshing = false
        }
    }

    LaunchedEffect(Unit) { reload(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(AppBg).statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "‹ 返回",
                    color = TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable(onClick = onDismiss).padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Text(
                    "番茄书架${books?.let { "（${it.size}）" } ?: ""}",
                    color = TextMain,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(
                    if (refreshing) "刷新中…" else "刷新",
                    color = TextSub,
                    fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(CardBg).clickable(enabled = !refreshing) { reload(true) }.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            when {
                !TomatoAccountManager.signedIn -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("请先登录番茄账号", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "登录番茄账号",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).clickable { showLogin = true }.padding(horizontal = 20.dp, vertical = 9.dp),
                    )
                }
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                error != null && books == null -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(error ?: "书架加载失败", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "重试",
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).clickable { reload(true) }.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
                else -> {
                    val list = books.orEmpty()
                    if (list.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("书架暂无书籍", color = TextSub, fontSize = 14.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(list, key = { it.id }) { book ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg).clickable { readerBook = book }.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AsyncImage(
                                        model = book.cover,
                                        contentDescription = book.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.width(58.dp).height(78.dp).clip(RoundedCornerShape(8.dp)).background(AppBgSoft),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            book.title,
                                            color = TextMain,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(book.author.ifBlank { "佚名" }, color = TextSub, fontSize = 12.sp)
                                        if (book.abstract.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                book.abstract,
                                                color = TextDim,
                                                fontSize = 12.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    readerBook?.let { book ->
        NovelReaderDialog(book = book, onDismiss = { readerBook = null })
    }
    if (showLogin) {
        TomatoLoginDialog(onDismiss = { showLogin = false })
    }
}

@Composable
fun TomatoMessagesDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var groupType by remember { mutableIntStateOf(10) }
    var messageList by remember { mutableStateOf<List<TomatoMessage>>(emptyList()) }
    var hasMore by remember { mutableStateOf(false) }
    var cursor by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var unreadTotal by remember { mutableIntStateOf(0) }
    var readerBook by remember { mutableStateOf<TomatoBook?>(null) }
    var readerChapterId by remember { mutableStateOf<String?>(null) }
    var readerParaIndex by remember { mutableIntStateOf(-1) }
    var readerFocusCommentId by remember { mutableStateOf<String?>(null) }
    val openMessageReader: (TomatoMessage) -> Unit = { item ->
        if (item.bookId.matches(Regex("[0-9]{1,30}"))) {
            readerChapterId = item.chapterId.takeIf { it.matches(Regex("[0-9]{1,30}")) }
            readerParaIndex = if (item.paraIndex >= 0) item.paraIndex else -1
            readerFocusCommentId = item.focusCommentId
            readerBook = TomatoBook(item.bookId, item.bookTitle.ifBlank { "番茄原著" })
        }
    }
    var replyTarget by remember { mutableStateOf<TomatoMessage?>(null) }
    var replyText by remember { mutableStateOf("") }
    var sendingReply by remember { mutableStateOf(false) }
    var showLogin by remember { mutableStateOf(false) }
    val context = LocalContext.current

    fun load(group: Int, reset: Boolean) {
        scope.launch {
            if (reset) {
                loading = true
                error = null
                messageList = emptyList()
                cursor = ""
                hasMore = false
            } else {
                loadingMore = true
            }
            val result =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val page: TomatoMessagePage =
                            TomatoAccountManager.messages(group, if (reset) "" else cursor)
                        page
                    }
                }
            result.onSuccess { page ->
                messageList = if (reset) page.items else messageList + page.items
                hasMore = page.hasMore
                cursor = page.nextCursor
            }.onFailure { error = it.message ?: "消息加载失败" }
            loading = false
            loadingMore = false
        }
    }

    LaunchedEffect(groupType, TomatoAccountManager.signedIn) {
        if (!TomatoAccountManager.signedIn) {
            loading = false
            return@LaunchedEffect
        }
        load(groupType, true)
        val u = withContext(Dispatchers.IO) { runCatching { TomatoAccountManager.unread() }.getOrNull() }
        if (u != null) unreadTotal = u.total
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(AppBg).statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "‹ 返回",
                    color = TextMain,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp)).clickable(onClick = onDismiss).padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Text(
                    "番茄消息" + if (unreadTotal > 0) "（${formatCount(unreadTotal.toLong())}未读）" else "",
                    color = TextMain,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(10 to "全部", 2 to "回复", 3 to "点赞").forEach { (g, label) ->
                    val selected = groupType == g
                    Text(
                        label,
                        color = if (selected) Color.White else TextSub,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(if (selected) Accent else CardBg).clickable {
                            if (groupType != g) groupType = g
                        }.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
            when {
                !TomatoAccountManager.signedIn -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("请先登录番茄账号", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "登录番茄账号",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Accent).clickable { showLogin = true }.padding(horizontal = 20.dp, vertical = 9.dp),
                    )
                }
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
                error != null && messageList.isEmpty() -> Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(error ?: "消息加载失败", color = TextSub, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "重试",
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Accent).clickable { load(groupType, true) }.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
                else -> {
                    if (messageList.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("暂无消息", color = TextSub, fontSize = 14.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(messageList, key = { it.id.ifBlank { it.hashCode().toString() } }) { item ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardBg).clickable { openMessageReader(item) }.padding(10.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    AsyncImage(
                                        model = item.senderAvatar,
                                        contentDescription = item.senderName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(38.dp).clip(CircleShape).background(AppBgSoft),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                item.senderName,
                                                color = TextMain,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                formatMessageTime(item.createdAt),
                                                color = TextDim,
                                                fontSize = 11.sp,
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            item.action.ifBlank { if (item.type == 101) "回复了你的评论" else "与你的评论互动" },
                                            color = TextMain,
                                            fontSize = 14.sp,
                                        )
                                        if (item.quote.isNotBlank()) {
                                            Spacer(Modifier.height(5.dp))
                                            Text(
                                                "“${item.quote}”",
                                                color = TextSub,
                                                fontSize = 12.sp,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (item.bookTitle.isNotBlank()) {
                                            Spacer(Modifier.height(5.dp))
                                            Text(
                                                "《${item.bookTitle}》",
                                                color = Color(0xFFE8A87C),
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.clickable { openMessageReader(item) },
                                            )
                                        }
                                        if (item.commentId.isNotBlank() && item.bookId.isNotBlank()) {
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                "回复",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(AccentSoft).clickable {
                                                    replyTarget = item
                                                    replyText = ""
                                                }.padding(horizontal = 12.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            if (hasMore) {
                                item {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text(
                                            if (loadingMore) "加载中…" else "加载更多",
                                            color = TextSub,
                                            fontSize = 13.sp,
                                            modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(CardBg).clickable(enabled = !loadingMore) { load(groupType, false) }.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    replyTarget?.let { target ->
        Dialog(onDismissRequest = { if (!sendingReply) replyTarget = null }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardBg).padding(18.dp),
            ) {
                Text("回复消息", color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "回复 ${target.senderName}：${target.action}".take(80),
                    color = TextSub,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                androidx.compose.foundation.text.BasicTextField(
                    value = replyText,
                    onValueChange = { if (it.length <= 500) replyText = it },
                    textStyle = androidx.compose.ui.text.TextStyle(color = TextMain, fontSize = 14.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                    modifier = Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).padding(10.dp),
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(AppBgSoft).clickable(enabled = !sendingReply) { replyTarget = null },
                        contentAlignment = Alignment.Center,
                    ) { Text("取消", color = TextMain, fontSize = 14.sp) }
                    Box(
                        Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp)).background(Accent).clickable(enabled = !sendingReply && replyText.isNotBlank()) {
                            val text = replyText.trim()
                            if (text.isBlank()) return@clickable
                            sendingReply = true
                            scope.launch {
                                val result =
                                    withContext(Dispatchers.IO) {
                                        runCatching {
                                            TomatoAccountManager.replyToComment(
                                                target.bookId,
                                                target.groupId,
                                                target.commentId,
                                                text,
                                            )
                                        }
                                    }
                                sendingReply = false
                                result.onSuccess {
                                    android.widget.Toast.makeText(context, "回复已提交", android.widget.Toast.LENGTH_SHORT).show()
                                    replyTarget = null
                                }.onFailure {
                                    android.widget.Toast.makeText(context, it.message ?: "回复失败", android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (sendingReply) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        else Text("发送", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    readerBook?.let { book ->
        NovelReaderDialog(
            book = book,
            onDismiss = {
                readerBook = null
                readerChapterId = null
                readerParaIndex = -1
                readerFocusCommentId = null
            },
            initialChapterItemId = readerChapterId,
            initialParaIndex = readerParaIndex,
            skipProgressRecord = true,
            openParaCommentOnLoad = true,
            initialFocusCommentId = readerFocusCommentId,
        )
    }
    if (showLogin) {
        TomatoLoginDialog(onDismiss = { showLogin = false })
    }
}

private fun formatMessageTime(ms: Long): String {
    if (ms <= 0L) return ""
    val now = System.currentTimeMillis()
    val diff = (now - ms).coerceAtLeast(0L)
    return when {
        diff < 60_000L -> "刚刚"
        diff < 3_600_000L -> "${diff / 60_000L}分钟前"
        diff < 86_400_000L -> "${diff / 3_600_000L}小时前"
        diff < 30 * 86_400_000L -> "${diff / 86_400_000L}天前"
        else -> {
            val sdf = java.text.SimpleDateFormat("MM-dd", java.util.Locale.getDefault())
            sdf.format(java.util.Date(ms))
        }
    }
}

private data class ParaDraftImage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    val bitmap: Bitmap,
)

private data class ReaderPageChunk(
    val idx: Int,
    val text: String,
    val indented: Boolean,
    val continued: Boolean,
    val isLast: Boolean,
)
