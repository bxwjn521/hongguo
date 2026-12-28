package com.xiaobu.hongguo.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
fun HongguoTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = Typography(
            bodyLarge = TextStyle(fontSize = 16.sp, color = TextMain),
            bodyMedium = TextStyle(fontSize = 14.sp, color = TextMain)
        ),
        content = content
    )
}

val CardShape = RoundedCornerShape(14.dp)
val ChipShape = RoundedCornerShape(999.dp)

@Composable
fun Modifier.tvClickable(
    shape: Shape = CardShape,
    enabled: Boolean = true,
    focusedScale: Float = 1f,
    focusBorder: Color = Color.White,
    focusBorderWidth: Int = 3,
    onClick: () -> Unit
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val scale = if (focused) focusedScale else 1f
    return this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .border(
            width = if (focused) focusBorderWidth.dp else 0.dp,
            color = if (focused) focusBorder else Color.Transparent,
            shape = shape
        )
        .clip(shape)
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

@Composable
fun FocusRingBox(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    focusedScale: Float = 1.04f,
    onClick: () -> Unit,
    content: @Composable (focused: Boolean) -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .graphicsLayer {
                val scale = if (focused) focusedScale else 1f
                scaleX = scale
                scaleY = scale
            }
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) Color.White else BorderColor,
                shape = shape
            )
            .clip(shape)
            .background(if (focused) CardBgHover else CardBg, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
    ) {
        content(focused)
    }
}
