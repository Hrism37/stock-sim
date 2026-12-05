package com.stocksim.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.stocksim.app.core.model.Market
import com.stocksim.app.core.model.PriceColorMode

private fun lightScheme() = lightColorScheme(
    primary = LightPalette.accent,
    onPrimary = Color.White,
    background = LightPalette.background,
    onBackground = LightPalette.textPrimary,
    surface = LightPalette.surfaceRaised,
    onSurface = LightPalette.textPrimary,
    surfaceVariant = LightPalette.surface,
    onSurfaceVariant = LightPalette.textSecondary,
    outline = LightPalette.outline,
    outlineVariant = LightPalette.outline,
    secondaryContainer = LightPalette.accentSoft,
    onSecondaryContainer = LightPalette.accent,
    surfaceContainer = LightPalette.surface,
    surfaceContainerHigh = LightPalette.surfaceRaised,
    surfaceContainerLow = LightPalette.surface,
    surfaceContainerLowest = LightPalette.background
)

private fun darkScheme() = darkColorScheme(
    primary = DarkPalette.accent,
    onPrimary = Color.White,
    background = DarkPalette.background,
    onBackground = DarkPalette.textPrimary,
    surface = DarkPalette.surfaceRaised,
    onSurface = DarkPalette.textPrimary,
    surfaceVariant = DarkPalette.surface,
    onSurfaceVariant = DarkPalette.textSecondary,
    outline = DarkPalette.outline,
    outlineVariant = DarkPalette.outline,
    secondaryContainer = DarkPalette.accentSoft,
    onSecondaryContainer = DarkPalette.accent,
    surfaceContainer = DarkPalette.surface,
    surfaceContainerHigh = DarkPalette.surfaceRaised,
    surfaceContainerLow = DarkPalette.surface,
    surfaceContainerLowest = DarkPalette.background
)

data class PricePalette(val up: Color, val down: Color, val flat: Color = TextTertiary)

val LocalPricePalette = staticCompositionLocalOf { PricePalette(up = RedUp, down = GreenUp) }
val LocalPriceColorMode = staticCompositionLocalOf { PriceColorMode.AUTO_BY_MARKET }

fun pricePaletteFor(mode: PriceColorMode, market: Market?): PricePalette = when (mode) {
    PriceColorMode.RED_UP -> PricePalette(RedUp, GreenUp)
    PriceColorMode.GREEN_UP -> PricePalette(GreenUp, RedUp)
    PriceColorMode.AUTO_BY_MARKET -> when (market) {
        Market.ASHARE, Market.HK, null -> PricePalette(RedUp, GreenUp)
        Market.US -> PricePalette(GreenUp, RedUp)
        // 外汇国际惯例默认绿涨红跌（仍受设置的配色模式控制）
        Market.FX -> PricePalette(GreenUp, RedUp)
    }
}

@Composable
fun StockSimTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    priceColorMode: PriceColorMode = PriceColorMode.AUTO_BY_MARKET,
    content: @Composable () -> Unit
) {
    AppThemeColors.apply(darkTheme)
    MaterialTheme(
        colorScheme = if (darkTheme) darkScheme() else lightScheme(),
        typography = AppTypography,
        shapes = AppShapes
    ) {
        CompositionLocalProvider(
            LocalPricePalette provides pricePaletteFor(priceColorMode, null),
            LocalPriceColorMode provides priceColorMode
        ) {
            // Screens resolve the per-market palette themselves (A股红涨、美股绿涨).
            content()
        }
    }
}
