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
import androidx.compose.runtime.SideEffect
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

// Apple Liquid Glass Daylight Optical Palette (High-Contrast Crisp Ink)
val PureWhite = Color(0xFFFFFFFF)
val GlassBg = Color(0xFFE5F1FC)
val GlassChromeFill = Color(0xCCF4FAFF)
val GlassCardFill = Color(0xCCFFFFFF)
val GlassCardMutedFill = Color(0x80FFFFFF)
val GlassCardRim = Color(0xEBFFFFFF)
val GlassPillTrack = Color(0xB8DFEEFD)

val SoftSurface = Color(0xB8EBF5FF)
val BorderGray = Color(0x8A99C6F4)
val SlateInk = Color(0xFF0B192E)
val SlateMuted = Color(0xFF334B68)
val SkyAccent = Color(0xFF007AFF)
val SkyAccentStrong = Color(0xFF0062CC)
val EmeraldActive = Color(0xFF00823B)
val AmberBadge = Color(0xFFB25E00)
val RoseDanger = Color(0xFFD70015)

private val AppleLiquidGlassColorScheme = lightColorScheme(
    primary = SkyAccent,
    onPrimary = PureWhite,
    primaryContainer = Color(0x26007AFF),
    onPrimaryContainer = SkyAccentStrong,
    secondary = EmeraldActive,
    onSecondary = PureWhite,
    secondaryContainer = Color(0x2400823B),
    onSecondaryContainer = EmeraldActive,
    tertiary = Color(0xFF5856D6),
    onTertiary = PureWhite,
    background = GlassBg,
    onBackground = SlateInk,
    surface = GlassCardFill,
    onSurface = SlateInk,
    surfaceVariant = SoftSurface,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = GlassCardFill,
    surfaceContainerLow = GlassChromeFill,
    surfaceContainer = GlassCardFill,
    surfaceContainerHigh = Color(0xE6F6FBFF),
    surfaceContainerHighest = Color(0xF2FFFFFF),
    surfaceTint = Color.Transparent,
    outline = BorderGray,
    outlineVariant = GlassCardRim,
    error = RoseDanger,
    onError = PureWhite,
    errorContainer = Color(0x1FD70015),
    onErrorContainer = RoseDanger
)

private val CrispPlatformText = PlatformTextStyle(includeFontPadding = false)

private val ConfigBoxTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.1.sp,
        platformStyle = CrispPlatformText
    )
)

@Composable
fun LiquidGlassBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val diag = maxOf(w, h)

        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFFDFEEFF),
                    Color(0xFFEEF5FF),
                    Color(0xFFE3F6FA),
                    Color(0xFFEFEAFF)
                ),
                start = Offset.Zero,
                end = Offset(w, h)
            )
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x36007AFF), Color.Transparent),
                center = Offset(w * 0.14f, h * 0.10f),
                radius = diag * 0.56f
            ),
            radius = diag * 0.56f,
            center = Offset(w * 0.14f, h * 0.10f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x3D32ADE6), Color.Transparent),
                center = Offset(w * 0.88f, h * 0.16f),
                radius = diag * 0.52f
            ),
            radius = diag * 0.52f,
            center = Offset(w * 0.88f, h * 0.16f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xB8FFFFFF), Color.Transparent),
                center = Offset(w * 0.50f, h * 0.04f),
                radius = diag * 0.44f
            ),
            radius = diag * 0.44f,
            center = Offset(w * 0.50f, h * 0.04f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x2E7D7AFF), Color.Transparent),
                center = Offset(w * 0.80f, h * 0.88f),
                radius = diag * 0.54f
            ),
            radius = diag * 0.54f,
            center = Offset(w * 0.80f, h * 0.88f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x262DD4BF), Color.Transparent),
                center = Offset(w * 0.18f, h * 0.85f),
                radius = diag * 0.48f
            ),
            radius = diag * 0.48f,
            center = Offset(w * 0.18f, h * 0.85f)
        )
    }
}

@Composable
fun ConfigBoxTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context.findThemeActivity() ?: return@SideEffect
            val window = activity.window
            @Suppress("DEPRECATION")
            window.statusBarColor = GlassChromeFill.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = GlassChromeFill.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        }
    }

    MaterialTheme(
        colorScheme = AppleLiquidGlassColorScheme,
        typography = ConfigBoxTypography,
        content = content
    )
}

private tailrec fun Context.findThemeActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findThemeActivity()
    else -> null
}
