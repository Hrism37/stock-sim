package com.stocksim.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * 颜色令牌。所有界面颜色必须来自这里或 MaterialTheme 的配色方案；
 * 屏幕里写死 Color(0x...) 属于缺陷。
 *
 * 深色模式通过 [AppThemeColors.palette] 切换：令牌本身仍是普通 `val`，
 * 读取时取当前主题的值，因此图表 DrawScope 等非 @Composable 上下文也能用。
 */
data class AppPalette(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val accentSoft: Color
)

val LightPalette = AppPalette(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFF7F8FA),
    surfaceRaised = Color(0xFFFFFFFF),
    outline = Color(0xFFEDEFF3),
    textPrimary = Color(0xFF0B1220),
    textSecondary = Color(0xFF6B7280),
    textTertiary = Color(0xFFA3AAB8),
    accent = Color(0xFF0A84FF),
    accentSoft = Color(0x140A84FF)
)

val DarkPalette = AppPalette(
    background = Color(0xFF121212),
    surface = Color(0xFF1C1C1E),
    surfaceRaised = Color(0xFF1F1F22),
    outline = Color(0xFF2E2E33),
    textPrimary = Color(0xFFF2F2F7),
    textSecondary = Color(0xFFA1A1AA),
    textTertiary = Color(0xFF6E6E76),
    accent = Color(0xFF0A84FF),
    accentSoft = Color(0x330A84FF)
)

object AppThemeColors {
    var palette by mutableStateOf(LightPalette)
        internal set

    fun apply(dark: Boolean) {
        val next = if (dark) DarkPalette else LightPalette
        if (palette != next) palette = next
    }
}

val Background: Color get() = AppThemeColors.palette.background
val Surface: Color get() = AppThemeColors.palette.surface
val SurfaceRaised: Color get() = AppThemeColors.palette.surfaceRaised
val Outline: Color get() = AppThemeColors.palette.outline
val TextPrimary: Color get() = AppThemeColors.palette.textPrimary
val TextSecondary: Color get() = AppThemeColors.palette.textSecondary
val TextTertiary: Color get() = AppThemeColors.palette.textTertiary
val Accent: Color get() = AppThemeColors.palette.accent
val AccentSoft: Color get() = AppThemeColors.palette.accentSoft

// 涨跌色不随深浅切换：A 股红涨 / 美股绿涨由 PriceColorMode 决定。
val RedUp = Color(0xFFE5484D)
val GreenUp = Color(0xFF16A34A)
