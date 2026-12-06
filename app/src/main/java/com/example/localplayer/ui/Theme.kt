package com.example.localplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

val LocalLowProfile = compositionLocalOf { false }
val LocalRefreshHz = compositionLocalOf { 60f }
val DefaultAccent = Color(0xFF8AB4FF)

private val Gray = Color(0xFF888888)

@Composable
fun AppTheme(lowProfile: Boolean, accent: Color, content: @Composable () -> Unit) {
    val animated by animateColorAsState(accent, tween(if (lowProfile) 0 else 600), label = "accent")
    val scheme = if (lowProfile) {
        darkColorScheme(
            primary = Color.White, onPrimary = Color.Black,
            primaryContainer = Color(0xFF222222), onPrimaryContainer = Color.White,
            secondary = Gray, onSecondary = Color.Black,
            secondaryContainer = Color(0xFF1A1A1A), onSecondaryContainer = Color.White,
            background = Color.Black, onBackground = Color.White,
            surface = Color.Black, onSurface = Color.White,
            surfaceVariant = Color(0xFF111111), onSurfaceVariant = Gray,
            outline = Color(0xFF444444), outlineVariant = Color(0xFF222222),
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color.Black,
            surfaceContainer = Color.Black, surfaceContainerHigh = Color(0xFF0A0A0A),
            surfaceContainerHighest = Color(0xFF111111)
        )
    } else {
        darkColorScheme(
            primary = animated, onPrimary = Color.Black,
            primaryContainer = animated.copy(alpha = 0.25f), onPrimaryContainer = Color.White,
            secondary = animated, onSecondary = Color.Black,
            secondaryContainer = animated.copy(alpha = 0.22f), onSecondaryContainer = Color.White,
            background = Color(0xFF0A0A0C), onBackground = Color(0xFFF2F2F5),
            surface = Color(0xFF0A0A0C), onSurface = Color(0xFFF2F2F5),
            surfaceVariant = Color(0xFF1A1A20), onSurfaceVariant = Color(0xFFB0B0B8),
            outline = Color(0xFF55555E), outlineVariant = Color(0xFF2A2A32),
            surfaceContainerLowest = Color(0xFF000000), surfaceContainerLow = Color(0xFF0E0E11),
            surfaceContainer = Color(0xFF121216), surfaceContainerHigh = Color(0xFF181820),
            surfaceContainerHighest = Color(0xFF1E1E26)
        )
    }
    CompositionLocalProvider(LocalLowProfile provides lowProfile) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Frosted-glass card look (translucent fill + hairline border). Flat outline only in Low-Profile mode. */
fun Modifier.glass(lowProfile: Boolean, shape: Shape = RoundedCornerShape(20.dp)): Modifier =
    if (lowProfile) this.border(1.dp, Color(0xFF333333), shape)
    else this.clip(shape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Color.White.copy(alpha = 0.12f), shape)
