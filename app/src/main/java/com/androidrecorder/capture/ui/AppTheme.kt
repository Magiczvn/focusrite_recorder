package com.androidrecorder.capture.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ember palette: smoky slate surfaces, molten orange and gold accents, lava red for recording.
 * Meter colours keep the audio convention (green good, amber hot, red clip) on purpose.
 */
object StudioColors {
    val Background = Color(0xFF0B0E12)
    val Record = Color(0xFFF0461E)
    val Ember = Color(0xFFFF7A1A)
    val Gold = Color(0xFFFFC14A)
    val Steel = Color(0xFFC9D3DE)
    val Signal = Color(0xFF4CD68E)
    val Hot = Color(0xFFFFB13A)
    val Clip = Color(0xFFFF3B30)
    val MeterUnlit = Color(0xFF242A33)
}

private val Scheme = darkColorScheme(
    primary = StudioColors.Ember,
    onPrimary = Color(0xFF2A0E00),
    primaryContainer = Color(0xFF4A1E0C),
    onPrimaryContainer = Color(0xFFFFDCC7),
    secondary = StudioColors.Gold,
    onSecondary = Color(0xFF3A2600),
    secondaryContainer = Color(0xFF3A2016),
    onSecondaryContainer = Color(0xFFFFDCC7),
    tertiary = StudioColors.Steel,
    onTertiary = Color(0xFF1A2129),
    error = Color(0xFFFF8A75),
    onError = Color(0xFF5C1205),
    errorContainer = Color(0xFF3F1610),
    onErrorContainer = Color(0xFFFFDAD3),
    background = StudioColors.Background,
    onBackground = Color(0xFFE9E6E3),
    surface = StudioColors.Background,
    onSurface = Color(0xFFE9E6E3),
    surfaceVariant = Color(0xFF262C35),
    onSurfaceVariant = Color(0xFFA1A8B3),
    surfaceContainerLowest = Color(0xFF07090C),
    surfaceContainerLow = Color(0xFF12161B),
    surfaceContainer = Color(0xFF171B21),
    surfaceContainerHigh = Color(0xFF1F242B),
    surfaceContainerHighest = Color(0xFF282E36),
    outline = Color(0xFF4F5661),
    outlineVariant = Color(0xFF2E343D),
    inverseSurface = Color(0xFFE9E6E3),
    inverseOnSurface = Color(0xFF171B21),
)

private val Base = Typography()

/** Tabular figures keep timers and dB readouts from jittering as digits change. */
val TabularNumbers = TextStyle(fontFeatureSettings = "tnum")

private val AppTypography = Base.copy(
    displayLarge = Base.displayLarge.copy(fontWeight = FontWeight.Light, fontSize = 64.sp, letterSpacing = 0.sp).merge(TabularNumbers),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = Base.labelSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = AppTypography, shapes = AppShapes, content = content)
}

/** Segmented buttons on a [Panel]: ember fill for the choice, transparent otherwise. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun studioSegmentColors() = MaterialTheme.colorScheme.let {
    SegmentedButtonDefaults.colors(
        activeContainerColor = it.primaryContainer,
        activeContentColor = it.onPrimaryContainer,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = it.onSurfaceVariant,
        activeBorderColor = it.outline,
        inactiveBorderColor = it.outline,
    )
}
