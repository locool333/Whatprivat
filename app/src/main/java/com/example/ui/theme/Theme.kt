package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.data.AppThemeMode

@Immutable
data class WhatsAppExtendedColors(
    val isDark: Boolean,
    val brandTitle: Color,
    val chatCanvas: Color,
    val outgoingBubble: Color,
    val outgoingBubbleText: Color,
    val incomingBubble: Color,
    val incomingBubbleText: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val divider: Color,
    val readTick: Color,
    val sentTick: Color,
    val e2eeBannerBg: Color,
    val e2eeBannerText: Color,
    val datePillBg: Color,
    val searchPillBg: Color,
    val chipSelectedBg: Color,
    val chipSelectedText: Color,
    val chipUnselectedBg: Color,
    val chipUnselectedText: Color,
    val navBarBg: Color,
    val navIndicatorBg: Color,
    val navActiveIcon: Color,
    val navInactiveIcon: Color,
    val composerPillBg: Color,
    val fabBg: Color,
    val fabContent: Color,
    val unreadBadgeBg: Color,
    val unreadBadgeText: Color,
    val onlineGreen: Color,
    val avatarPlaceholderBg: Color,
    val avatarPlaceholderIcon: Color
)

private val LightExtendedColors = WhatsAppExtendedColors(
    isDark = false,
    brandTitle = WaGreenBright,
    chatCanvas = WaLightChatCanvas,
    outgoingBubble = WaLightOutgoingBubble,
    outgoingBubbleText = WaLightTextPrimary,
    incomingBubble = WaLightIncomingBubble,
    incomingBubbleText = WaLightTextPrimary,
    textPrimary = WaLightTextPrimary,
    textSecondary = WaLightTextSecondary,
    divider = WaLightDivider,
    readTick = WaReadTickBlue,
    sentTick = WaLightTextSecondary,
    e2eeBannerBg = WaLightE2eeBanner,
    e2eeBannerText = WaLightE2eeText,
    datePillBg = WaLightDatePill,
    searchPillBg = WaLightSearchBg,
    chipSelectedBg = WaGreenLightPill,
    chipSelectedText = Color(0xFF0A332C),
    chipUnselectedBg = WaLightSearchBg,
    chipUnselectedText = WaLightTextSecondary,
    navBarBg = WaLightNavBg,
    navIndicatorBg = WaLightNavIndicator,
    navActiveIcon = Color(0xFF0A332C),
    navInactiveIcon = WaLightTextPrimary,
    composerPillBg = Color.White,
    fabBg = WaGreenBright,
    fabContent = Color.White,
    unreadBadgeBg = WaGreenBright,
    unreadBadgeText = Color.White,
    onlineGreen = WaGreenBright,
    avatarPlaceholderBg = Color(0xFFDFE5E7),
    avatarPlaceholderIcon = Color(0xFF8696A0)
)

private val DarkExtendedColors = WhatsAppExtendedColors(
    isDark = true,
    brandTitle = Color.White,
    chatCanvas = WaDarkChatCanvas,
    outgoingBubble = WaDarkOutgoingBubble,
    outgoingBubbleText = WaDarkTextPrimary,
    incomingBubble = WaDarkIncomingBubble,
    incomingBubbleText = WaDarkTextPrimary,
    textPrimary = WaDarkTextPrimary,
    textSecondary = WaDarkTextSecondary,
    divider = WaDarkDivider,
    readTick = WaReadTickBlue,
    sentTick = WaDarkTextSecondary,
    e2eeBannerBg = WaDarkE2eeBanner,
    e2eeBannerText = WaDarkE2eeText,
    datePillBg = WaDarkDatePill,
    searchPillBg = WaDarkSearchBg,
    chipSelectedBg = WaGreenDarkPill,
    chipSelectedText = Color(0xFFD8FDD2),
    chipUnselectedBg = WaDarkSurfaceElevated,
    chipUnselectedText = WaDarkTextSecondary,
    navBarBg = WaDarkNavBg,
    navIndicatorBg = WaDarkNavIndicator,
    navActiveIcon = Color(0xFFD8FDD2),
    navInactiveIcon = WaDarkTextPrimary,
    composerPillBg = WaDarkSurfaceElevated,
    fabBg = WaGreenBright,
    fabContent = Color(0xFF0B141A),
    unreadBadgeBg = WaGreenBright,
    unreadBadgeText = Color(0xFF0B141A),
    onlineGreen = WaGreenBright,
    avatarPlaceholderBg = Color(0xFF2A3942),
    avatarPlaceholderIcon = Color(0xFF8696A0)
)

val LocalWaColors = staticCompositionLocalOf { LightExtendedColors }

private val PrivChatLightScheme = lightColorScheme(
    primary = WaGreenPrimary,
    onPrimary = Color.White,
    primaryContainer = WaGreenLightPill,
    onPrimaryContainer = Color(0xFF0A332C),
    secondary = WaGreenAccent,
    onSecondary = Color.White,
    background = WaLightBg,
    onBackground = WaLightTextPrimary,
    surface = WaLightBg,
    onSurface = WaLightTextPrimary,
    surfaceVariant = WaLightSurfaceVariant,
    onSurfaceVariant = WaLightTextSecondary,
    outlineVariant = WaLightDivider,
    error = WaMissedRed
)

private val PrivChatDarkScheme = darkColorScheme(
    primary = WaGreenAccent,
    onPrimary = Color(0xFF0B141A),
    primaryContainer = WaGreenDarkPill,
    onPrimaryContainer = Color(0xFFD8FDD2),
    secondary = WaGreenBright,
    onSecondary = Color(0xFF0B141A),
    background = WaDarkBg,
    onBackground = WaDarkTextPrimary,
    surface = WaDarkBar,
    onSurface = WaDarkTextPrimary,
    surfaceVariant = WaDarkSurfaceElevated,
    onSurfaceVariant = WaDarkTextSecondary,
    outlineVariant = WaDarkDivider,
    error = WaMissedRed
)

private val PrivChatShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PrivChatTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val extendedColors = if (useDark) DarkExtendedColors else LightExtendedColors
    val colorScheme = if (useDark) PrivChatDarkScheme else PrivChatLightScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !useDark
            insetsController.isAppearanceLightNavigationBars = !useDark
        }
    }

    CompositionLocalProvider(LocalWaColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PrivChatTypography,
            shapes = PrivChatShapes,
            content = content
        )
    }
}

object WaTheme {
    val colors: WhatsAppExtendedColors
        @Composable get() = LocalWaColors.current
}
