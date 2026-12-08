package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val WakeMateDarkColorScheme = darkColorScheme(
    primary = EmeraldNormal,
    onPrimary = AmoledBlack,
    primaryContainer = EmeraldNormalDim,
    onPrimaryContainer = EmeraldNormal,
    secondary = CyanTelemetry,
    onSecondary = AmoledBlack,
    secondaryContainer = CyanTelemetryDim,
    onSecondaryContainer = CyanTelemetry,
    tertiary = AmberWarning,
    onTertiary = AmoledBlack,
    tertiaryContainer = AmberWarningDim,
    onTertiaryContainer = AmberWarning,
    error = CrimsonAlarm,
    onError = InkPrimary,
    errorContainer = CrimsonAlarmDim,
    onErrorContainer = CrimsonAlarm,
    background = AmoledBlack,
    onBackground = InkPrimary,
    surface = CockpitObsidian,
    onSurface = InkPrimary,
    surfaceVariant = TelemetrySurface,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = AmoledBlack,
    surfaceContainerLow = CockpitObsidian,
    surfaceContainer = TelemetrySurface,
    surfaceContainerHigh = TelemetrySurfaceElevated,
    outline = HairlineBorder,
    outlineVariant = SubtleBorder
)

val WakeMateShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun WakeMateTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = WakeMateDarkColorScheme,
        typography = WakeMateTypography,
        shapes = WakeMateShapes,
        content = content
    )
}
