package com.configbox.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// 雾玉灰阶 · 简约冰玉 (Pure-Light, Lower-Glare Celadon Palette)
val PureWhite = Color(0xFFFFFFFF)
val JadeCanvas = Color(0xFFE3EAE9)
val JadeSurface = Color(0xFFF3F6F6)
val JadeChrome = Color(0xFFEBF0EF)
val JadeSoft = Color(0xFFE8EEED)
val JadeMist = Color(0xFFDCE5E4)
val JadeBorder = Color(0xFFC4D2D0)
val JadeBorderStrong = Color(0xFFA6B9B6)

val JadeInk = Color(0xFF1B2C2E)
val JadeMuted = Color(0xFF4C6366)
val JadeSubtle = Color(0xFF6F8588)

val JadePrimary = Color(0xFF0F766E)
val JadePrimaryHover = Color(0xFF0B5E58)
val JadeTint = Color(0xFFD4E8E5)
val JadeTintBorder = Color(0xFF9AC4BD)
val JadeTintInk = Color(0xFF0B5A54)

val JadeIceBg = Color(0xFFDCE9F2)
val JadeIceInk = Color(0xFF215878)
val JadeIceBorder = Color(0xFFB8D2E3)

val JadeEmeraldBg = Color(0xFFDAECE2)
val JadeEmeraldInk = Color(0xFF136643)
val JadeEmeraldBorder = Color(0xFFA7D3BC)

val JadeAmberBg = Color(0xFFF2E7D3)
val JadeAmberInk = Color(0xFF8F4C07)
val JadeAmberBorder = Color(0xFFDFC69B)

val JadeRoseBg = Color(0xFFF4DFE0)
val JadeRoseInk = Color(0xFFAA303B)
val JadeRoseBorder = Color(0xFFE3B9BC)

private val MistJadeColorScheme = lightColorScheme(
    primary = JadePrimary,
    onPrimary = PureWhite,
    primaryContainer = JadeTint,
    onPrimaryContainer = JadeTintInk,
    secondary = JadeEmeraldInk,
    onSecondary = PureWhite,
    secondaryContainer = JadeEmeraldBg,
    onSecondaryContainer = JadeEmeraldInk,
    tertiary = JadeIceInk,
    onTertiary = PureWhite,
    tertiaryContainer = JadeIceBg,
    onTertiaryContainer = JadeIceInk,
    background = JadeCanvas,
    onBackground = JadeInk,
    surface = JadeSurface,
    onSurface = JadeInk,
    surfaceVariant = JadeSoft,
    onSurfaceVariant = JadeMuted,
    surfaceContainerLowest = JadeSurface,
    surfaceContainerLow = JadeChrome,
    surfaceContainer = JadeSurface,
    surfaceContainerHigh = JadeSoft,
    surfaceContainerHighest = JadeMist,
    surfaceTint = Color.Transparent,
    outline = JadeBorder,
    outlineVariant = JadeBorderStrong,
    error = JadeRoseInk,
    onError = PureWhite,
    errorContainer = JadeRoseBg,
    onErrorContainer = JadeRoseInk
)

private val CrispPlatformText = PlatformTextStyle(includeFontPadding = false)

private val ConfigBoxTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.05.sp,
        platformStyle = CrispPlatformText
    )
)

@Composable
fun MistJadeBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val h = size.height.coerceAtLeast(1f)
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFE8EEED),
                    Color(0xFFE2EAE9),
                    Color(0xFFDAE3E2)
                ),
                startY = 0f,
                endY = h
            )
        )
    }
}

@Composable
fun ConfigBoxTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(view) {
            val activity = view.context.findThemeActivity() ?: return@LaunchedEffect
            val window = activity.window
            @Suppress("DEPRECATION")
            window.statusBarColor = JadeChrome.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = JadeChrome.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        }
    }

    MaterialTheme(
        colorScheme = MistJadeColorScheme,
        typography = ConfigBoxTypography,
        content = content
    )
}

private tailrec fun Context.findThemeActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findThemeActivity()
    else -> null
}
