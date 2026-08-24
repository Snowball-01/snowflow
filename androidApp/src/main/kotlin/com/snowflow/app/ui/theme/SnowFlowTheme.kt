package com.snowflow.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.snowflow.shared.domain.model.AppTheme

private val SnowBlue = Color(0xFF516BFF)
private val SnowBlueLight = Color(0xFFB9C3FF)
private val Ink = Color(0xFF171923)
private val Snow = Color(0xFFFCFCFE)

private val LightColors = lightColorScheme(
    primary = SnowBlue,
    onPrimary = Color.White,
    background = Snow,
    surface = Color.White,
    surfaceVariant = Color(0xFFEDEEF4),
    onSurface = Ink,
    onSurfaceVariant = Color(0xFF666873),
    outlineVariant = Color(0xFFD9DAE2),
)

private val DarkColors = darkColorScheme(
    primary = SnowBlueLight,
    onPrimary = Color(0xFF182052),
    background = Color(0xFF0E0F14),
    surface = Color(0xFF171820),
    surfaceVariant = Color(0xFF242630),
    onSurface = Color(0xFFF2F2F6),
    onSurfaceVariant = Color(0xFFB8B9C2),
    outlineVariant = Color(0xFF373945),
)

private val SnowFlowTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 36.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.8f).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 16.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
)

object SnowFlowDimens {
    val screenPadding = 20.dp
    val sectionSpacing = 28.dp
    val cardRadius = 18.dp
    val controlRadius = 28.dp
}

@Composable
fun SnowFlowTheme(
    theme: AppTheme,
    content: @Composable () -> Unit,
) {
    val dark = when (theme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    val colors = if (dark) DarkColors else LightColors
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.statusBarColor = colors.background.toArgb()
                window.navigationBarColor = colors.surface.toArgb()
            }
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    MaterialTheme(
        colorScheme = colors,
        typography = SnowFlowTypography,
        content = content,
    )
}
