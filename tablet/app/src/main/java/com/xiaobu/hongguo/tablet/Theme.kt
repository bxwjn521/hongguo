package com.xiaobu.hongguo.tablet

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

val AppBg = Color(0xFF0F1015)
val AppBgSoft = Color(0xFF151821)
val CardBg = Color(0xFF1B1D27)
val CardBgHover = Color(0xFF242836)
val BorderColor = Color(0xFF2C3040)
val Accent = Color(0xFFFF3355)
val AccentSoft = Color(0x33FF3355)
val TextMain = Color(0xFFF3F4F6)
val TextSub = Color(0xFFB5BAC7)
val TextDim = Color(0xFF7D8494)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    background = AppBg,
    onBackground = TextMain,
    surface = CardBg,
    onSurface = TextMain,
    surfaceVariant = AppBgSoft,
    onSurfaceVariant = TextSub,
    outline = BorderColor
)

@Composable
fun HongguoPhoneTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography(
            bodyLarge = TextStyle(color = TextMain),
            bodyMedium = TextStyle(color = TextMain)
        ),
        content = content
    )
}
