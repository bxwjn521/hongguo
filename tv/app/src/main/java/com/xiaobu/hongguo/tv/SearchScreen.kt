package com.xiaobu.hongguo.tv

import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val REMOTE_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
private const val MAX_SEARCH_KEYWORD_LENGTH = 80
private val DIGIT_ROWS = listOf(
    listOf("1", "2", "3"),
    listOf("4", "5", "6"),
    listOf("7", "8", "9"),
    listOf("0")
)

private data class MiddleEntry(val key: String, val label: String, val isRecent: Boolean)

data class GridStateSnapshot(
    val items: List<Drama>,
    val page: Int,
    val hasMore: Boolean,
    val focusedSeriesId: String,
    val firstVisibleIndex: Int,
    val firstVisibleOffset: Int
)

/**
 * 搜索页会话：由主界面持有，进入播放页后返回时用于恢复输入框、搜索结果和焦点。
 */
class SearchSession {
    var keyword by mutableStateOf("")
    var submitted by mutableStateOf("")
    var savedItems by mutableStateOf<List<Drama>>(emptyList())
    var savedPage by mutableIntStateOf(0)
    var savedHasMore by mutableStateOf(false)
    var savedFocusedSeriesId by mutableStateOf("")
    var savedFirstVisibleIndex by mutableIntStateOf(0)
    var savedFirstVisibleOffset by mutableIntStateOf(0)
    var hasSavedResults by mutableStateOf(false)

    fun restoreSnapshot(): GridStateSnapshot? =
        if (hasSavedResults && savedItems.isNotEmpty()) {
            GridStateSnapshot(
                items = savedItems,
                page = savedPage,
                hasMore = savedHasMore,
                focusedSeriesId = savedFocusedSeriesId,
                firstVisibleIndex = savedFirstVisibleIndex,
                firstVisibleOffset = savedFirstVisibleOffset
            )
        } else {
            null
        }

    fun saveSnapshot(keywordText: String, submittedText: String, snapshot: GridStateSnapshot) {
        keyword = keywordText
        submitted = submittedText
        savedItems = snapshot.items
        savedPage = snapshot.page
        savedHasMore = snapshot.hasMore
        savedFocusedSeriesId = snapshot.focusedSeriesId
        savedFirstVisibleIndex = snapshot.firstVisibleIndex
        savedFirstVisibleOffset = snapshot.firstVisibleOffset
        hasSavedResults = snapshot.items.isNotEmpty()
    }

    fun clearSavedResults() {
        savedItems = emptyList()
        savedPage = 0
        savedHasMore = false
        savedFocusedSeriesId = ""
        savedFirstVisibleIndex = 0
        savedFirstVisibleOffset = 0
        hasSavedResults = false
    }
}

@Composable
fun SearchScreen(
    session: SearchSession,
    initialQuery: String = "",
    onBack: () -> Unit,
    onOpenDetail: (Drama) -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val initialText = remember(session, initialQuery) {
        (if (session.keyword.isNotBlank()) session.keyword else initialQuery.trim()).take(MAX_SEARCH_KEYWORD_LENGTH)
    }
    var fieldValue by remember(session) {
        mutableStateOf(TextFieldValue(initialText, TextRange(initialText.length)))
    }
    var submitted by remember(session) {
        mutableStateOf(
            (if (session.submitted.isNotBlank()) session.submitted else initialQuery.trim()).take(MAX_SEARCH_KEYWORD_LENGTH)
        )
    }
    var gridRestore by remember(session) { mutableStateOf(session.restoreSnapshot()) }
    var imeMode by remember { mutableStateOf(false) }
    var searchHistory by remember { mutableStateOf<List<String>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var suggestFailed by remember { mutableStateOf(false) }
    var showPhoneInput by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var phoneAddresses by remember { mutableStateOf<List<LanInputAddress>>(emptyList()) }
    var phoneAddressesLoaded by remember { mutableStateOf(false) }
    var phoneAddressIndex by remember { mutableIntStateOf(0) }
    var phoneRegenerateTick by remember { mutableIntStateOf(0) }
    var phoneStatus by remember { mutableStateOf("正在开启手机输入…") }
    var phoneSessionUrl by remember { mutableStateOf("") }
    var phoneQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var phoneQrForUrl by remember { mutableStateOf("") }
    var activePhoneServer by remember { mutableStateOf<PhoneInputServer?>(null) }
    var pendingResultFocus by remember(session, initialQuery) {
        mutableStateOf(initialQuery.isNotBlank() && gridRestore == null)
    }
    var key0Focused by remember { mutableStateOf(false) }
    var resultFirstFocused by remember { mutableStateOf(false) }

    val inputFocus = remember { FocusRequester() }
    val phoneInputFocus = remember { FocusRequester() }
    val resultFirstFocus = remember { FocusRequester() }
    // 26 个字母 + 清空（最后一排占两格）
    val letterFocus = remember { List(REMOTE_LETTERS.length + 1) { FocusRequester() } }
    val digitFocus = remember { List(10) { FocusRequester() } }
    val middleFocus = remember { mutableMapOf<String, FocusRequester>() }
    val middleListState = rememberLazyListState()

    val suggestionsList = suggestions.take(8)
    val historyList = searchHistory.take(8)
    val middleEntries = remember(suggestionsList, historyList) {
        suggestionsList.map { MiddleEntry("s:$it", it, false) } +
            historyList.map { MiddleEntry("h:$it", it, true) }
    }
    val middleLazyIndexes = remember(suggestionsList, historyList) {
        val map = mutableMapOf<String, Int>()
        var cursor = 1
        suggestionsList.forEach { map["s:$it"] = cursor++ }
        if (suggestionsList.isEmpty()) cursor++
        cursor++ // “最近搜索”标题
        historyList.forEach { map["h:$it"] = cursor++ }
        map
    }

    fun focusInput() {
        runCatching { inputFocus.requestFocus() }
    }

    fun focusLetter(index: Int) {
        runCatching { letterFocus[index.coerceIn(0, letterFocus.lastIndex)].requestFocus() }
    }

    fun focusDigit(digit: Int) {
        runCatching { digitFocus[digit.coerceIn(0, 9)].requestFocus() }
    }

    fun focusMiddleAt(index: Int): Boolean {
        val entry = middleEntries.getOrNull(index) ?: return false
        val requester = middleFocus.getOrPut(entry.key) { FocusRequester() }
        if (runCatching { requester.requestFocus() }.isSuccess) return true
        val lazyIndex = middleLazyIndexes[entry.key] ?: return false
        scope.launch {
            runCatching { middleListState.scrollToItem(lazyIndex) }
            delay(70)
            runCatching { requester.requestFocus() }
        }
        return true
    }

    fun focusMiddleOrResult() {
        if (middleEntries.isNotEmpty()) {
            focusMiddleAt(0)
        } else {
            runCatching { resultFirstFocus.requestFocus() }
        }
    }

    fun letterDirection(index: Int, key: Key): Boolean {
        val row = index / 4
        val col = index % 4
        return when (key) {
            Key.DirectionLeft -> {
                if (col == 0) {
                    when {
                        row <= 1 -> focusDigit(3)
                        row <= 3 -> focusDigit(6)
                        row <= 5 -> focusDigit(9)
                        else -> focusDigit(0)
                    }
                } else {
                    focusLetter(index - 1)
                }
                true
            }
            Key.DirectionRight -> {
                if (col == 3) focusMiddleOrResult() else focusLetter(index + 1)
                true
            }
            Key.DirectionUp -> {
                if (row == 0) focusInput() else focusLetter(index - 4)
                true
            }
            Key.DirectionDown -> {
                if (row < 6) focusLetter(index + 4)
                true
            }
            else -> false
        }
    }

    fun clearDirection(key: Key): Boolean = when (key) {
        Key.DirectionLeft -> {
            focusLetter(REMOTE_LETTERS.length - 1)
            true
        }
        Key.DirectionRight -> {
            focusMiddleOrResult()
            true
        }
        Key.DirectionUp -> {
            focusLetter(REMOTE_LETTERS.length - 4)
            true
        }
        else -> false
    }

    fun digitDirection(digit: Int, key: Key): Boolean {
        val row = when (digit) {
            1, 2, 3 -> 0
            4, 5, 6 -> 1
            7, 8, 9 -> 2
            else -> 3
        }
        val col = when (digit) {
            1, 4, 7 -> 0
            2, 5, 8, 0 -> 1
            else -> 2
        }
        return when (key) {
            Key.DirectionLeft -> {
                if (row < 3 && col > 0) focusDigit(digit - 1)
                true
            }
            Key.DirectionRight -> {
                if (row < 3) {
                    if (col < 2) {
                        focusDigit(digit + 1)
                    } else {
                        when (row) {
                            0 -> focusLetter(0)
                            1 -> focusLetter(8)
                            else -> focusLetter(16)
                        }
                    }
                } else {
                    focusLetter(24)
                }
                true
            }
            Key.DirectionUp -> {
                if (row > 0) {
                    if (row == 3) focusDigit(8) else focusDigit(digit - 3)
                }
                true
            }
            Key.DirectionDown -> {
                if (row < 2) {
                    focusDigit(digit + 3)
                } else if (row == 2) {
                    focusDigit(0)
                }
                true
            }
            else -> false
        }
    }

    fun hideIme() {
        if (imeMode) {
            imeMode = false
            keyboardController?.hide()
        }
    }

    fun rememberSearchKeyword(keyword: String) {
        searchHistory = (listOf(keyword) + searchHistory.filter { it != keyword }).take(10)
        scope.launch {
            runCatching { ApiClient.updateSearchHistory("add", keyword) }
                .onSuccess { list -> if (list.isNotEmpty()) searchHistory = list.take(10) }
        }
    }

    fun submitKeyword(raw: String) {
        val keyword = raw.trim().take(MAX_SEARCH_KEYWORD_LENGTH)
        if (keyword.isEmpty()) return
        val same = keyword == submitted
        fieldValue = TextFieldValue(keyword, TextRange(keyword.length))
        imeMode = false
        keyboardController?.hide()
        suggestions = emptyList()
        suggestFailed = false
        submitted = keyword
        session.submitted = keyword
        session.keyword = keyword
        session.clearSavedResults()
        gridRestore = null
        pendingResultFocus = true
        resultFirstFocused = false
        rememberSearchKeyword(keyword)
        if (same) {
            scope.launch {
                repeat(12) {
                    if (resultFirstFocused) return@launch
                    runCatching { resultFirstFocus.requestFocus() }
                    delay(100)
                }
            }
        }
    }

    fun insertText(value: String) {
        hideIme()
        val current = fieldValue
        val text = current.text
        val start = current.selection.min.coerceIn(0, text.length)
        val end = current.selection.max.coerceIn(start, text.length)
        val next = text.substring(0, start) + value + text.substring(end)
        if (next.length <= MAX_SEARCH_KEYWORD_LENGTH) {
            val cursor = start + value.length
            fieldValue = TextFieldValue(next, TextRange(cursor))
        }
    }

    fun clearInput() {
        hideIme()
        fieldValue = TextFieldValue("", TextRange(0))
        submitted = ""
        session.submitted = ""
        session.keyword = ""
        session.clearSavedResults()
        gridRestore = null
        pendingResultFocus = false
        suggestions = emptyList()
        suggestFailed = false
    }

    fun enterChineseInput() {
        imeMode = true
        focusInput()
        scope.launch {
            delay(100)
            keyboardController?.show()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { ApiClient.getSearchHistory() }
            .onSuccess { searchHistory = it.take(10) }
    }

    LaunchedEffect(Unit) {
        if (initialQuery.isBlank()) {
            delay(120)
            repeat(20) {
                if (key0Focused) return@LaunchedEffect
                focusLetter(0)
                delay(100)
            }
        }
    }

    LaunchedEffect(fieldValue.text) {
        session.keyword = fieldValue.text
        val keyword = fieldValue.text.trim()
        if (keyword.isEmpty()) {
            suggestions = emptyList()
            suggestFailed = false
            return@LaunchedEffect
        }
        delay(350)
        runCatching { ApiClient.searchSuggest(keyword) }
            .onSuccess {
                suggestions = it.take(8)
                suggestFailed = false
            }
            .onFailure {
                suggestions = emptyList()
                suggestFailed = true
            }
    }

    var phoneDialogWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showPhoneInput) {
        if (showPhoneInput) {
            phoneDialogWasOpen = true
        } else if (phoneDialogWasOpen) {
            phoneDialogWasOpen = false
            val submittedAtClose = submitted
            delay(200)
            if (submitted == submittedAtClose) {
                runCatching { phoneInputFocus.requestFocus() }
            }
        }
    }

    // 局域网地址检测放到后台，避免打开搜索页时卡住首帧
    LaunchedEffect(Unit) {
        val found = withContext(Dispatchers.IO) {
            runCatching {
                LanInputAddresses.find(context.getSystemService(ConnectivityManager::class.java))
            }.getOrDefault(emptyList())
        }
        phoneAddresses = found
        phoneAddressesLoaded = true
    }

    // 手机输入服务随搜索页存在：只要搜索页还开着，手机页面就一直有效；退出搜索页才停止。
    LaunchedEffect(phoneAddresses, phoneAddressIndex, phoneRegenerateTick) {
        if (phoneAddresses.isEmpty() && !phoneAddressesLoaded) {
            phoneStatus = "正在准备手机输入…"
            return@LaunchedEffect
        }
        val target = phoneAddresses.getOrNull(phoneAddressIndex)
        phoneSessionUrl = ""
        phoneQrBitmap = null
        phoneQrForUrl = ""
        if (target == null) {
            phoneStatus = "未找到可用的 Wi-Fi 或网线局域网地址。请检查电视网络；手机和电视需要在可互通的局域网内。"
            return@LaunchedEffect
        }
        phoneStatus = "正在开启手机输入…"
        val holder = arrayOfNulls<PhoneInputServer>(1)
        val created = withContext(Dispatchers.IO) {
            runCatching {
                PhoneInputServer(
                    address = target.address,
                    onConnected = {
                        mainHandler.post {
                            if (activePhoneServer != null && activePhoneServer === holder[0]) {
                                phoneStatus = "手机已连接，请在手机上输入并发送。"
                                // 手机扫码成功打开输入页后自动关闭二维码弹窗，手机页面继续有效
                                showPhoneInput = false
                            }
                        }
                    },
                    onQuery = { query ->
                        mainHandler.post {
                            if (activePhoneServer != null && activePhoneServer === holder[0]) {
                                phoneStatus = "已收到「$query」，已发送到电视搜索；可继续在手机上输入。"
                                submitKeyword(query)
                            }
                        }
                    }
                )
            }.getOrNull()
        }
        if (created == null) {
            phoneStatus = "此地址无法开启手机输入，请检查电视网络后重试。"
            return@LaunchedEffect
        }
        holder[0] = created
        activePhoneServer = created
        phoneSessionUrl = created.url
        phoneStatus = "等待手机连接…"
        try {
            awaitCancellation()
        } finally {
            if (activePhoneServer === created) activePhoneServer = null
            created.close()
        }
    }

    // 二维码只在打开手机输入弹窗时后台生成，不阻塞搜索页打开
    LaunchedEffect(showPhoneInput, phoneSessionUrl) {
        val url = phoneSessionUrl
        if (!showPhoneInput || url.isBlank()) return@LaunchedEffect
        if (phoneQrForUrl == url && phoneQrBitmap != null) return@LaunchedEffect
        phoneQrBitmap = null
        val bitmap = withContext(Dispatchers.IO) { makeQrBitmap(url, 480) }
        if (phoneSessionUrl == url) {
            phoneQrBitmap = bitmap
            phoneQrForUrl = url
        }
    }

    fun handleOpenMiddle(entry: MiddleEntry) {
        fieldValue = TextFieldValue(entry.label, TextRange(entry.label.length))
        submitKeyword(entry.label)
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // 全屏拦截点击，避免点击搜索页空白处穿透到背后主页的海报/画布
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        val leftWidth = maxWidth / 3
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBg)
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
            // 左栏：输入框 + 数字九宫格 + 4×7 字母区（宽度最多占总宽三分之一），整体上下居中
            Box(
                modifier = Modifier
                    .width(leftWidth)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                Text("遥控器搜索", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                // 搜索框与按键区作为一个整体
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                OutlinedTextField(
                    value = fieldValue,
                    onValueChange = { value ->
                        if (imeMode) {
                            val text = value.text.take(MAX_SEARCH_KEYWORD_LENGTH)
                            fieldValue = if (text == value.text) value
                            else value.copy(text = text, selection = TextRange(text.length))
                        }
                    },
                    readOnly = !imeMode,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .focusRequester(inputFocus)
                        .onFocusChanged {
                            if (!it.isFocused && imeMode) {
                                imeMode = false
                                keyboardController?.hide()
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || imeMode) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionUp -> true
                                Key.DirectionDown -> {
                                    runCatching { phoneInputFocus.requestFocus() }
                                    true
                                }
                                Key.DirectionLeft -> true
                                Key.DirectionRight -> {
                                    focusMiddleOrResult()
                                    true
                                }
                                Key.DirectionCenter, Key.Enter -> {
                                    enterChineseInput()
                                    true
                                }
                                else -> false
                            }
                        },
                    textStyle = TextStyle(fontSize = 17.sp, color = TextMain),
                    placeholder = { Text("输入剧名、关键词或拼音", color = TextDim, fontSize = 15.sp) },
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = { submitKeyword(fieldValue.text) },
                        onDone = { submitKeyword(fieldValue.text) }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = CardBg,
                        unfocusedContainerColor = CardBg,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = BorderColor,
                        cursorColor = Color.White,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        focusedPlaceholderColor = TextDim,
                        unfocusedPlaceholderColor = TextDim
                    )
                )
                RemoteActionButton(
                    label = "手机输入",
                    focusRequester = phoneInputFocus,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    fontSize = 16,
                    horizontalPadding = 8,
                    verticalPadding = 6,
                    onClick = {
                        hideIme()
                        showPhoneInput = true
                    },
                    onDirection = { key ->
                        when (key) {
                            Key.DirectionUp -> {
                                focusInput()
                                true
                            }
                            Key.DirectionDown -> {
                                focusLetter(0)
                                true
                            }
                            Key.DirectionRight -> {
                                focusMiddleOrResult()
                                true
                            }
                            Key.DirectionLeft -> true
                            else -> false
                        }
                    }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(318.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 数字九宫格：0 放在最后一排中间
                    Column(
                        modifier = Modifier
                            .weight(3f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DIGIT_ROWS.forEach { rowItems ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                rowItems.forEach { label ->
                                    val digit = label[0] - '0'
                                    RemoteActionButton(
                                        label = label,
                                        focusRequester = digitFocus[digit],
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                        fontSize = 18,
                                        horizontalPadding = 2,
                                        verticalPadding = 4,
                                        onClick = { insertText(label) },
                                        onDirection = { key -> digitDirection(digit, key) }
                                    )
                                }
                            }
                        }

                    }
                    // 4×7 字母区：第七排后两位是手机输入、清空
                    Column(
                        modifier = Modifier
                            .weight(4f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        for (row in 0 until 7) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (row < 6) {
                                    for (col in 0 until 4) {
                                        val index = row * 4 + col
                                        val char = REMOTE_LETTERS[index]
                                        RemoteActionButton(
                                            label = char.toString(),
                                            focusRequester = letterFocus[index],
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                            fontSize = 15,
                                            horizontalPadding = 2,
                                            verticalPadding = 2,
                                            onFocusChanged = if (index == 0) {
                                                { focused -> if (focused) key0Focused = true }
                                            } else {
                                                null
                                            },
                                            onClick = { insertText(char.lowercaseChar().toString()) },
                                            onDirection = { key -> letterDirection(index, key) }
                                        )
                                    }
                                } else {
                                    for (col in 0 until 2) {
                                        val index = row * 4 + col
                                        val char = REMOTE_LETTERS[index]
                                        RemoteActionButton(
                                            label = char.toString(),
                                            focusRequester = letterFocus[index],
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                            fontSize = 15,
                                            horizontalPadding = 2,
                                            verticalPadding = 2,
                                            onClick = { insertText(char.lowercaseChar().toString()) },
                                            onDirection = { key -> letterDirection(index, key) }
                                        )
                                    }
                                    RemoteActionButton(
                                        label = "清空",
                                        focusRequester = letterFocus[REMOTE_LETTERS.length],
                                        modifier = Modifier
                                            .weight(2f)
                                            .fillMaxHeight(),
                                        fontSize = 16,
                                        horizontalPadding = 6,
                                        verticalPadding = 2,
                                        onClick = { clearInput() },
                                        onDirection = { key -> clearDirection(key) }
                                    )
                                }
                            }
                        }
                    }
                }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "方向键选字 · 确定输入 · 选中输入框按确认可调出系统输入法\n「手机输入」可扫码用手机打字；「清空」清空输入内容",
                    color = TextDim,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
                }
            }

            // 中栏：联想词 + 最近搜索（整体上下居中）
            Box(
                modifier = Modifier
                    .width(190.dp)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
            LazyColumn(
                state = middleListState,
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "header_suggest") {
                    Text(
                        "联想词",
                        color = TextSub,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
                if (suggestionsList.isEmpty()) {
                    item(key = "placeholder_suggest") {
                        Text(
                            if (suggestFailed) "联想暂不可用，可直接在手机上搜索" else "输入字母或中文后显示联想",
                            color = TextDim,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                    }
                } else {
                    items(suggestionsList, key = { "s:$it" }) { text ->
                        val entry = MiddleEntry("s:$text", text, false)
                        val entryIndex = middleEntries.indexOfFirst { it.key == entry.key }
                        val requester = middleFocus.getOrPut(entry.key) { FocusRequester() }
                        RemoteActionButton(
                            label = text,
                            focusRequester = requester,
                            modifier = Modifier.fillMaxWidth(),
                            fontSize = 13,
                            maxLines = 2,
                            horizontalPadding = 8,
                            verticalPadding = 7,
                            onClick = { handleOpenMiddle(entry) },
                            onDirection = { key ->
                                when (key) {
                                    Key.DirectionUp -> {
                                        if (entryIndex <= 0) focusInput() else focusMiddleAt(entryIndex - 1)
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        if (entryIndex >= 0 && entryIndex < middleEntries.lastIndex) {
                                            focusMiddleAt(entryIndex + 1)
                                        }
                                        true
                                    }
                                    Key.DirectionLeft -> {
                                        focusLetter(0)
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        runCatching { resultFirstFocus.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        )
                    }
                }
                item(key = "header_recent") {
                    Text(
                        "最近搜索",
                        color = TextSub,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)
                    )
                }
                if (historyList.isEmpty()) {
                    item(key = "placeholder_recent") {
                        Text(
                            "搜索后会保留历史",
                            color = TextDim,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        )
                    }
                } else {
                    items(historyList, key = { "h:$it" }) { text ->
                        val entry = MiddleEntry("h:$text", text, true)
                        val entryIndex = middleEntries.indexOfFirst { it.key == entry.key }
                        val requester = middleFocus.getOrPut(entry.key) { FocusRequester() }
                        RemoteActionButton(
                            label = text,
                            focusRequester = requester,
                            modifier = Modifier.fillMaxWidth(),
                            fontSize = 13,
                            maxLines = 2,
                            horizontalPadding = 8,
                            verticalPadding = 7,
                            onClick = { handleOpenMiddle(entry) },
                            onDirection = { key ->
                                when (key) {
                                    Key.DirectionUp -> {
                                        if (entryIndex <= 0) focusInput() else focusMiddleAt(entryIndex - 1)
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        if (entryIndex >= 0 && entryIndex < middleEntries.lastIndex) {
                                            focusMiddleAt(entryIndex + 1)
                                        }
                                        true
                                    }
                                    Key.DirectionLeft -> {
                                        focusLetter(0)
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        runCatching { resultFirstFocus.requestFocus() }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        )
                    }
                }
            }
            }

            // 右栏：搜索结果
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Text(
                    "搜索结果",
                    color = TextSub,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    if (submitted.isBlank()) {
                        CenterState {
                            Text(
                                "输入关键词后选择联想词，或按「搜索」查看剧集",
                                color = TextSub,
                                fontSize = 18.sp
                            )
                        }
                    } else {
                        PagedPosterGrid(
                            key = "search:$submitted",
                            loadPage = { page -> ApiClient.search(submitted, page) },
                            onOpenDetail = onOpenDetail,
                            emptyText = "未找到相关短剧",
                            restore = gridRestore,
                            onBeforeOpen = { snapshot ->
                                session.saveSnapshot(fieldValue.text, submitted, snapshot)
                            },
                            onReturnedToTop = {
                                // 回顶后把焦点切出结果网格，避免聚焦首项再次触发网格滚动偏移导致返回键无法退出搜索页
                                resultFirstFocused = false
                                if (middleEntries.isNotEmpty()) focusMiddleAt(0) else focusLetter(0)
                            },
                            columns = GridCells.Fixed(3),
                            columnsCount = 3,
                            firstItemFocusRequester = resultFirstFocus,
                            onFirstItemReady = {
                                if (pendingResultFocus) {
                                    pendingResultFocus = false
                                    scope.launch {
                                        repeat(12) {
                                            if (resultFirstFocused) return@launch
                                            runCatching { resultFirstFocus.requestFocus() }
                                            delay(100)
                                        }
                                    }
                                }
                            },
                            onFirstColumnLeft = {
                                if (middleEntries.isNotEmpty()) focusMiddleAt(0) else focusLetter(0)
                            },
                            onFirstItemFocusChanged = { focused ->
                                if (focused) resultFirstFocused = true
                            },
                            trapGridFocus = true
                        )
                    }
                }
            }
            }
        }
    }

    if (showPhoneInput) {
        PhoneInputDialog(
            addresses = phoneAddresses,
            addressIndex = phoneAddressIndex,
            onAddressChange = { index -> if (index != phoneAddressIndex) phoneAddressIndex = index },
            sessionUrl = phoneSessionUrl,
            qrBitmap = phoneQrBitmap,
            status = phoneStatus,
            onRegenerate = { phoneRegenerateTick++ },
            onDismiss = { showPhoneInput = false }
        )
    }
}

@Composable
private fun RemoteActionButton(
    label: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    selectable: Boolean = false,
    selected: Boolean = false,
    fontSize: Int = 14,
    maxLines: Int = 1,
    horizontalPadding: Int = 8,
    verticalPadding: Int = 6,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
    onDirection: ((Key) -> Boolean)? = null
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var base = modifier
    if (focusRequester != null) base = base.focusRequester(focusRequester)
    if (onFocusChanged != null) base = base.onFocusChanged { onFocusChanged(it.isFocused) }
    Box(
        modifier = base
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && onDirection?.invoke(event.key) == true) true else false
            }
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    focused -> CardBgHover
                    selected -> Color(0x33FFFFFF)
                    else -> CardBg
                }
            )
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> Color.White
                    selected -> Color(0x88FFFFFF)
                    selectable -> BorderColor
                    else -> BorderColor
                },
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = horizontalPadding.dp, vertical = verticalPadding.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = TextMain,
            fontSize = fontSize.sp,
            lineHeight = (fontSize + 4).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneInputDialog(
    addresses: List<LanInputAddress>,
    addressIndex: Int,
    onAddressChange: (Int) -> Unit,
    sessionUrl: String,
    qrBitmap: Bitmap?,
    status: String,
    onRegenerate: () -> Unit,
    onDismiss: () -> Unit
) {
    var showHelp by remember { mutableStateOf(false) }
    val closeFocus = remember { FocusRequester() }
    val selected = addresses.getOrNull(addressIndex)

    LaunchedEffect(Unit) {
        delay(150)
        runCatching { closeFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .width(640.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(20.dp))
                .padding(24.dp)
        ) {
            Text("手机输入剧名", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            if (showHelp) {
                Text(
                    "请依次检查：\n1. 用手机浏览器打开二维码地址；扫码软件内打不开时，选择在浏览器打开。\n2. 手机不要只用移动数据；手机和电视需处于可互通的局域网。\n3. 访客 Wi-Fi、路由器设备隔离、VPN 可能阻断连接。\n4. 多个网络可尝试切换地址；电脑模拟器的内部地址通常无法被手机访问。\n\n只要电视还停留在搜索页面，这个手机页面一直有效，可随时推送；退出搜索页后失效。点击「重新生成二维码」会换一个新地址，手机需重新扫码。",
                    color = TextSub,
                    fontSize = 15.sp,
                    lineHeight = 24.sp
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteActionButton(
                        label = "重新生成二维码",
                        fontSize = 14,
                        onClick = {
                            showHelp = false
                            onRegenerate()
                        }
                    )
                    RemoteActionButton(
                        label = "返回",
                        fontSize = 14,
                        onClick = { showHelp = false }
                    )
                }
            } else if (addresses.isEmpty()) {
                Text(status, color = TextSub, fontSize = 15.sp, lineHeight = 24.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteActionButton(
                        label = "关闭",
                        focusRequester = closeFocus,
                        fontSize = 14,
                        onClick = onDismiss
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    val bitmap = qrBitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "二维码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White)
                                .padding(6.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF10131B)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("生成二维码中…", color = TextSub, fontSize = 15.sp)
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "${selected?.label.orEmpty()} · ${selected?.address.orEmpty()}",
                            color = TextMain,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "手机扫码后，用浏览器打开并提交。\n只要电视停留在搜索页面，手机页面一直有效，可随时连续推送；需要同一局域网；退出搜索页后失效。",
                            color = TextSub,
                            fontSize = 14.sp,
                            lineHeight = 21.sp
                        )
                        Text(
                            sessionUrl,
                            color = TextDim,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            status,
                            color = if (status.startsWith("手机已连接") || status.startsWith("已收到")) Color(0xFF7EE787) else TextSub,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }
                }
                if (addresses.size > 1) {
                    Spacer(Modifier.height(14.dp))
                    Text("电视网络地址", color = TextSub, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        addresses.forEachIndexed { index, item ->
                            RemoteActionButton(
                                label = "${item.label} · ${item.address}",
                                selected = index == addressIndex,
                                fontSize = 13,
                                onClick = { if (index != addressIndex) onAddressChange(index) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteActionButton(
                        label = "关闭",
                        focusRequester = closeFocus,
                        fontSize = 14,
                        onClick = onDismiss
                    )
                    RemoteActionButton(
                        label = "连接帮助",
                        fontSize = 14,
                        onClick = { showHelp = true }
                    )
                }
            }
        }
    }
}
