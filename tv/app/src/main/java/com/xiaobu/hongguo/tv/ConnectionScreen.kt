package com.xiaobu.hongguo.tv

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SCHEME_HTTP = "http://"
private const val SCHEME_HTTPS = "https://"

private enum class ConnectField { SCHEME, HOST, PORT }

private fun normalizeBaseUrl(schemeInput: String, hostInput: String, portInput: String): String {
    val hostRaw = hostInput.trim().trimEnd('/')
    val port = portInput.trim()
    val scheme = if (schemeInput.trim().equals("https://", ignoreCase = true)) "https" else "http"
    val host = hostRaw
        .removePrefix("http://").removePrefix("https://")
        .removePrefix("HTTP://").removePrefix("HTTPS://")
        .removePrefix("Http://").removePrefix("Https://")
        .substringBefore("/")
        .trim()
    return if (port.isBlank()) "$scheme://$host" else "$scheme://$host:$port"
}

private fun stripScheme(hostInput: String): String {
    val raw = hostInput.trim()
    val lower = raw.lowercase()
    return when {
        lower.startsWith("https://") -> raw.substring(8)
        lower.startsWith("http://") -> raw.substring(7)
        else -> raw
    }
}

@Composable
fun ConnectionScreen(
    initialScheme: String,
    initialHost: String,
    initialPort: String,
    initialError: String,
    onConnected: (scheme: String, hostInput: String, portInput: String, baseUrl: String, resolvedBaseUrl: String) -> Unit,
    onSkip: (() -> Unit)? = null,
) {
    var scheme by remember {
        mutableStateOf(if (initialScheme.trim().equals("https://", ignoreCase = true)) SCHEME_HTTPS else SCHEME_HTTP)
    }
    var schemeMenuOpen by remember { mutableStateOf(false) }
    var editingField by remember { mutableStateOf<ConnectField?>(null) }
    var host by remember { mutableStateOf(stripScheme(initialHost)) }
    var port by remember { mutableStateOf(initialPort) }
    var error by remember { mutableStateOf(initialError) }
    var connecting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val view = LocalView.current
    val schemeFocus = remember { FocusRequester() }
    val addressFocus = remember { FocusRequester() }
    val portFocus = remember { FocusRequester() }
    val optionFocus = remember { mutableMapOf<String, FocusRequester>() }

    fun focusAfter(requester: FocusRequester) {
        scope.launch {
            delay(60)
            repeat(8) {
                val ok = runCatching { requester.requestFocus() }.isSuccess
                if (ok) return@launch
                delay(60)
            }
        }
    }

    fun exitEditing() {
        val current = editingField ?: return
        editingField = null
        keyboardController?.hide()
        runCatching {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        }
        focusManager.clearFocus()
        when (current) {
            ConnectField.HOST -> focusAfter(addressFocus)
            ConnectField.PORT -> focusAfter(portFocus)
            else -> {}
        }
    }

    fun selectScheme(option: String) {
        scheme = option
        schemeMenuOpen = false
        error = ""
        focusAfter(schemeFocus)
    }

    fun connect() {
        if (connecting) return
        val hostClean = stripScheme(host.trim()).trim().substringBefore("/").trim()
        val portClean = port.trim()
        if (hostClean.isBlank()) {
            error = "请输入 NAS 服务地址"
            return
        }
        if (portClean.isNotEmpty()) {
            val portNumber = portClean.toIntOrNull()
            if (portNumber == null || portNumber !in 1..65535) {
                error = "请输入正确的端口，例如 8898，或留空使用协议默认端口"
                return
            }
        }
        val baseUrl = normalizeBaseUrl(scheme, hostClean, portClean)
        error = ""
        connecting = true
        editingField = null
        keyboardController?.hide()
        focusManager.clearFocus()
        scope.launch {
            val result = ApiClient.testConnection(baseUrl)
            connecting = false
            if (result.isSuccess) {
                val resolved = result.getOrNull()?.resolvedBaseUrl?.takeIf { it.isNotBlank() } ?: baseUrl
                onConnected(scheme, hostClean, portClean, baseUrl, resolved)
            } else {
                error = "连接失败，请检查地址、端口和 NAS 服务是否开启"
            }
        }
    }

    // 默认聚焦到协议下拉框
    LaunchedEffect(Unit) {
        delay(250)
        focusManager.clearFocus()
        runCatching { schemeFocus.requestFocus() }
    }

    // 下拉框展开后聚焦当前选中的协议
    LaunchedEffect(schemeMenuOpen) {
        if (schemeMenuOpen) {
            delay(70)
            runCatching {
                optionFocus.getOrPut(scheme) { FocusRequester() }.requestFocus()
            }
        }
    }

    BackHandler(enabled = schemeMenuOpen || editingField != null || onSkip != null) {
        if (schemeMenuOpen) {
            schemeMenuOpen = false
            focusAfter(schemeFocus)
        } else if (editingField != null) {
            exitEditing()
        } else {
            onSkip?.invoke()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (event.key == Key.Back || event.key == Key.Escape) {
                    if (schemeMenuOpen) {
                        schemeMenuOpen = false
                        focusAfter(schemeFocus)
                        true
                    } else if (editingField != null) {
                        exitEditing()
                        true
                    } else if (onSkip != null) {
                        onSkip()
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF1D2130), AppBg, Color(0xFF090A0D)),
                    radius = 1400f
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .width(640.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(CardBg)
                .border(1.dp, BorderColor, RoundedCornerShape(26.dp))
                .padding(horizontal = 42.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Image(
                painter = painterResource(id = R.drawable.app_icon),
                contentDescription = "红果",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
            Spacer(Modifier.height(16.dp))
            Text("连接 NAS 服务", color = TextMain, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                "NAS 仅用于已看集合多端同步和在线设备上报；不连接也可正常观看。选择协议并填写地址，端口可留空",
                color = TextSub,
                fontSize = 15.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(26.dp))

            Column(Modifier.fillMaxWidth()) {
                Text("服务地址", color = TextSub, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box {
                        SchemeDropdownButton(
                            scheme = scheme,
                            expanded = schemeMenuOpen,
                            onClick = {
                                editingField = null
                                schemeMenuOpen = true
                            },
                            modifier = Modifier
                                .focusRequester(schemeFocus)
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (event.key) {
                                        Key.DirectionCenter, Key.Enter -> {
                                            schemeMenuOpen = true
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            editingField = null
                                            runCatching { addressFocus.requestFocus() }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                        )
                        if (schemeMenuOpen) {
                            Popup(
                                alignment = Alignment.TopStart,
                                offset = IntOffset(0, with(density) { 62.dp.roundToPx() }),
                                onDismissRequest = {
                                    schemeMenuOpen = false
                                    focusAfter(schemeFocus)
                                },
                                properties = PopupProperties(focusable = true)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .width(132.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF232736))
                                        .border(1.dp, BorderColor, RoundedCornerShape(12.dp))
                                        .padding(vertical = 4.dp)
                                ) {
                                    listOf(SCHEME_HTTP, SCHEME_HTTPS).forEach { option ->
                                        val req = optionFocus.getOrPut(option) { FocusRequester() }
                                        var optionFocused by remember(option) { mutableStateOf(false) }
                                        val optionInteraction = remember(option) { MutableInteractionSource() }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                                .height(46.dp)
                                                .border(
                                                    if (optionFocused) 2.dp else 0.dp,
                                                    if (optionFocused) Accent else Color.Transparent,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (option == scheme) Color(0x22FF4D6A) else Color.Transparent)
                                                .focusRequester(req)
                                                .onFocusChanged { optionFocused = it.isFocused }
                                                .onPreviewKeyEvent { event ->
                                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                    when (event.key) {
                                                        Key.DirectionUp, Key.DirectionDown -> {
                                                            val next = if (option == SCHEME_HTTP) SCHEME_HTTPS else SCHEME_HTTP
                                                            runCatching {
                                                                optionFocus.getOrPut(next) { FocusRequester() }.requestFocus()
                                                            }
                                                            true
                                                        }
                                                        Key.DirectionCenter, Key.Enter -> {
                                                            selectScheme(option)
                                                            true
                                                        }
                                                        Key.Back, Key.Escape -> {
                                                            schemeMenuOpen = false
                                                            focusAfter(schemeFocus)
                                                            true
                                                        }
                                                        else -> false
                                                    }
                                                }
                                                .clickable(
                                                    interactionSource = optionInteraction,
                                                    indication = null
                                                ) { selectScheme(option) }
                                                .padding(horizontal = 14.dp),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            Text(
                                                option,
                                                color = if (option == scheme) Accent else TextMain,
                                                fontSize = 18.sp,
                                                fontWeight = if (option == scheme) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (editingField == ConnectField.HOST) {
                        TvInputField(
                            value = host,
                            onValueChange = { host = it; error = "" },
                            placeholder = "例如 192.168.1.2",
                            modifier = Modifier.weight(1f),
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                            onImeAction = {
                                editingField = ConnectField.PORT
                            },
                            onBack = { exitEditing() }
                        )
                    } else {
                        TvDisplayField(
                            value = host,
                            placeholder = "例如 192.168.1.2",
                            onClick = {
                                error = ""
                                editingField = ConnectField.HOST
                            },
                            onClear = { host = ""; error = "" },
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(addressFocus)
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown &&
                                        (event.key == Key.DirectionCenter || event.key == Key.Enter)
                                    ) {
                                        error = ""
                                        editingField = ConnectField.HOST
                                        true
                                    } else {
                                        false
                                    }
                                }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            Column(Modifier.fillMaxWidth()) {
                Text("端口", color = TextSub, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                if (editingField == ConnectField.PORT) {
                    TvInputField(
                        value = port,
                        onValueChange = { port = it; error = "" },
                        placeholder = "例如 8898（可留空）",
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                        onImeAction = { connect() },
                        onBack = { exitEditing() }
                    )
                } else {
                    TvDisplayField(
                        value = port,
                        placeholder = "例如 8898",
                        onClick = {
                            error = ""
                            editingField = ConnectField.PORT
                        },
                        onClear = { port = ""; error = "" },
                        modifier = Modifier
                            .focusRequester(portFocus)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.DirectionCenter || event.key == Key.Enter)
                                ) {
                                    error = ""
                                    editingField = ConnectField.PORT
                                    true
                                } else {
                                    false
                                }
                            }
                    )
                }
            }

            if (error.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    error,
                    color = Color(0xFFFF98A9),
                    fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Start
                )
            }

            Spacer(Modifier.height(24.dp))
            ConnectButton(connecting = connecting, onClick = { connect() })
            Spacer(Modifier.height(14.dp))
            Text(
                "请确保电视与 NAS 在同一局域网，且 8898 端口服务已开启" +
                    if (onSkip != null) "；暂不连接可按返回键继续使用" else "",
                color = TextDim,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun SchemeDropdownButton(
    scheme: String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier = modifier
            .width(132.dp)
            .height(56.dp)
            .border(
                width = if (focused || expanded) 2.dp else 0.dp,
                color = if (focused || expanded) Accent else Color.Transparent,
                shape = RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .background(AppBgSoft)
            .border(1.dp, BorderColor, RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(scheme, color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text("▼", color = TextSub, fontSize = 11.sp)
    }
}

@Composable
private fun TvDisplayField(
    value: String,
    placeholder: String,
    onClick: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Accent else BorderColor,
                shape = RoundedCornerShape(14.dp)
            )
            .clip(RoundedCornerShape(14.dp))
            .background(AppBgSoft)
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = value.ifEmpty { placeholder },
            color = if (value.isEmpty()) TextDim else TextMain,
            fontSize = if (value.isEmpty()) 19.sp else 20.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        if (value.isNotEmpty()) {
            val clearInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .focusProperties { canFocus = false }
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = clearInteraction,
                        indication = null,
                        onClick = onClear
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, contentDescription = "清空", tint = TextSub)
            }
        }
    }
}

private class TvEditText(context: Context) : android.widget.EditText(context) {
    var onBackPressed: (() -> Unit)? = null
    var onTextChanged: ((String) -> Unit)? = null

    init {
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                onTextChanged?.invoke(s?.toString().orEmpty())
            }
        })
    }

    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) {
                runCatching {
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.hideSoftInputFromWindow(windowToken, 0)
                }
                clearFocus()
                onBackPressed?.invoke()
            }
            return true
        }
        return super.onKeyPreIme(keyCode, event)
    }
}

@Composable
internal fun TvInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    onBack: () -> Unit = {},
    autoFocus: Boolean = true
) {
    val textMainColor = TextMain
    val textDimColor = TextDim
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .border(2.dp, Accent, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(AppBgSoft)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .height(48.dp),
            factory = { ctx ->
                TvEditText(ctx).apply {
                    background = null
                    setPadding(0, 0, 0, 0)
                    gravity = Gravity.CENTER_VERTICAL or Gravity.START
                    isSingleLine = true
                    includeFontPadding = false
                    setTextColor(textMainColor.toArgb())
                    setHintTextColor(textDimColor.toArgb())
                    textSize = 20f
                    hint = placeholder
                    setSelectAllOnFocus(false)
                    inputType = when (keyboardType) {
                        KeyboardType.Number -> InputType.TYPE_CLASS_NUMBER
                        KeyboardType.Uri -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                        else -> InputType.TYPE_CLASS_TEXT
                    }
                    imeOptions = when (imeAction) {
                        ImeAction.Next -> EditorInfo.IME_ACTION_NEXT
                        ImeAction.Done -> EditorInfo.IME_ACTION_DONE
                        else -> EditorInfo.IME_ACTION_NONE
                    }
                    setText(value)
                    setSelection(text.length)
                    if (autoFocus) requestFocus()
                }
            },
            update = { edit ->
                edit.onBackPressed = onBack
                edit.onTextChanged = { onValueChange(it) }
                if (edit.text.toString() != value) {
                    edit.setText(value)
                    edit.setSelection(value.length)
                }
                edit.setOnEditorActionListener { _, actionId, _ ->
                    when (actionId) {
                        EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_DONE,
                        EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_SEND -> {
                            onImeAction()
                            true
                        }
                        else -> false
                    }
                }
                if (autoFocus) edit.post {
                    if (!edit.hasFocus()) {
                        edit.requestFocus()
                        runCatching {
                            val imm = edit.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                            imm.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                    edit.postDelayed({
                        if (edit.isAttachedToWindow && !edit.hasFocus()) {
                            edit.requestFocus()
                        }
                    }, 80)
                }
            }
        )
        if (value.isNotEmpty()) {
            val clearInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .focusProperties { canFocus = false }
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = clearInteraction,
                        indication = null,
                        onClick = { onValueChange("") }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Close, contentDescription = "清空", tint = TextSub)
            }
        }
    }
}

@Composable
private fun ConnectButton(connecting: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .border(
                width = if (focused) 3.dp else 0.dp,
                color = if (focused) Color.White else Color.Transparent,
                shape = RoundedCornerShape(16.dp)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(if (connecting) Color(0xFF7A2638) else Accent)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = !connecting,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.5.dp
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                if (connecting) "正在连接 NAS..." else "连接 NAS",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
