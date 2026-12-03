package com.androidrecorder.capture.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Studio palette: dark surfaces so the meters and the record lamp carry the colour. */
object StudioColors {
    val Background = Color(0xFF0E1014)
    val Record = Color(0xFFFF4D43)
    val Signal = Color(0xFF4ADE9A)
    val Hot = Color(0xFFFFB443)
    val Clip = Color(0xFFFF3B30)
    val MeterTrack = Color(0xFF1E232C)
    val MeterUnlit = Color(0xFF262C37)
}

private val Scheme = darkColorScheme(
    primary = StudioColors.Record,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A1512),
    onPrimaryContainer = Color(0xFFFFDAD6),
    secondary = StudioColors.Signal,
    onSecondary = Color(0xFF00391F),
    secondaryContainer = Color(0xFF1F2A3A),
    onSecondaryContainer = Color(0xFFD5E3FF),
    tertiary = StudioColors.Hot,
    onTertiary = Color(0xFF442B00),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF5C0A05),
    errorContainer = Color(0xFF3D1513),
    onErrorContainer = Color(0xFFFFDAD6),
    background = StudioColors.Background,
    onBackground = Color(0xFFE7E9EE),
    surface = StudioColors.Background,
    onSurface = Color(0xFFE7E9EE),
    surfaceVariant = Color(0xFF242A35),
    onSurfaceVariant = Color(0xFF9BA4B4),
    surfaceContainerLowest = Color(0xFF0A0C0F),
    surfaceContainerLow = Color(0xFF14171D),
    surfaceContainer = Color(0xFF181C23),
    surfaceContainerHigh = Color(0xFF1E232C),
    surfaceContainerHighest = Color(0xFF262C37),
    outline = Color(0xFF4A5262),
    outlineVariant = Color(0xFF2C323E),
    inverseSurface = Color(0xFFE7E9EE),
    inverseOnSurface = Color(0xFF181C23),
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
