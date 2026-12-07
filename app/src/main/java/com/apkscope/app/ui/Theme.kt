package com.apkscope.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Black = Color(0xFF000000)
val CardBg = Color(0xFF101013)
val CardBg2 = Color(0xFF17171C)
val Accent = Color(0xFF00E5A8)
val Violet = Color(0xFF7C5CFF)
val Dim = Color(0xFF9A9AA6)
val Danger = Color(0xFFFF5C6C)
val Warn = Color(0xFFFFB84D)
val Line = Color(0x22FFFFFF)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Black,
    secondary = Violet,
    background = Black,
    onBackground = Color.White,
    surface = CardBg,
    onSurface = Color.White,
    surfaceVariant = CardBg2,
    onSurfaceVariant = Dim,
    outline = Line
)

@Composable
fun ApkScopeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp)
        ),
        content = content
    )
}
