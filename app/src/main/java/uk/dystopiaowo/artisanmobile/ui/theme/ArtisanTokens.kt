package uk.dystopiaowo.artisanmobile.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class ArtisanSpacing(
    val compact: Dp = 8.dp,
    val section: Dp = 16.dp,
    val screen: Dp = 24.dp,
    val generous: Dp = 32.dp,
)

@Immutable
data class ArtisanShapes(
    val surfaceRadius: Dp = 18.dp,
    val controlRadius: Dp = 14.dp,
    val metricRadius: Dp = 16.dp,
)

@Immutable
data class ArtisanElevation(
    val surface: Dp = 1.dp,
    val raised: Dp = 3.dp,
)

@Immutable
data class ArtisanMotion(
    val shortMs: Int = 120,
    val standardMs: Int = 220,
)

@Immutable
data class ArtisanTypography(
    val metricLabelSize: TextUnit = 14.sp,
    val metricValueSize: TextUnit = 38.sp,
    val metricUnitSize: TextUnit = 16.sp,
    val debugValueSize: TextUnit = 14.sp,
)

@Immutable
data class ArtisanDesignTokens(
    val spacing: ArtisanSpacing = ArtisanSpacing(),
    val shapes: ArtisanShapes = ArtisanShapes(),
    val elevation: ArtisanElevation = ArtisanElevation(),
    val motion: ArtisanMotion = ArtisanMotion(),
    val typography: ArtisanTypography = ArtisanTypography(),
)

val LocalArtisanTokens = androidx.compose.runtime.staticCompositionLocalOf {
    ArtisanDesignTokens()
}
