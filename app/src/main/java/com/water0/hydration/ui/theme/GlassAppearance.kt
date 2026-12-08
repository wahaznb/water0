package com.water0.hydration.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

internal data class GlassAppearance(
    val auroraStrength: Float,
    val jellyInk: Color,
    val jellyAccent: Color,
    val jellyStrength: Float,
    val chartCard: Color,
    val chartPlot: Color,
    val chartTrack: Color,
    val chartNight: Color,
    val chromeTint: Color,
    val chromeTitle: Color,
    val dockTint: Color,
    val dockSelection: Color,
    val dockRefraction: Float
)

@Composable
internal fun glassAppearance(): GlassAppearance =
    if (isDarkScheme()) darkAppearance else lightAppearance
