package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.DriverState
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.SensitivityPreset
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDim
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.CrimsonAlarm
import com.example.ui.theme.CrimsonAlarmDim
import com.example.ui.theme.EmeraldNormal
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TelemetrySurface
import java.util.Locale
import kotlin.math.abs

/**
 * Live Telemetry Strip:
 * EAR (0.20, 1.5s), MAR (0.25, 0.8s), Yaw (20°), Pitch (15°), Roll (15°), Warnings X / 3
 */
@Composable
fun LiveTelemetryStrip(
    telemetry: FaceTelemetry,
    preset: SensitivityPreset,
    warningCount: Int,
    earProgress: Float,
    marProgress: Float,
    headPoseProgress: Float,
    modifier: Modifier = Modifier
) {
    val earBreach = telemetry.faceDetected && telemetry.ear < preset.earThreshold
    val marBreach = telemetry.faceDetected && telemetry.mar > preset.marThreshold
    val yawBreach = telemetry.faceDetected && abs(telemetry.yaw) > preset.yawThresholdDeg
    val pitchBreach = telemetry.faceDetected && abs(telemetry.pitch) > preset.pitchThresholdDeg
    val rollBreach = telemetry.faceDetected && abs(telemetry.roll) > preset.rollThresholdDeg

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CockpitObsidian)
            .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
            .padding(8.dp)
            .testTag("live_telemetry_strip"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TelemetryCell(
                label = "EAR",
                value = if (telemetry.faceDetected) String.format(Locale.US, "%.2f", telemetry.ear) else "--",
                threshold = "<${String.format(Locale.US, "%.2f", preset.earThreshold)}",
                isBreached = earBreach,
                progress = earProgress,
                modifier = Modifier.weight(1f)
            )
            TelemetryCell(
                label = "MAR",
                value = if (telemetry.faceDetected) String.format(Locale.US, "%.2f", telemetry.mar) else "--",
                threshold = ">${String.format(Locale.US, "%.2f", preset.marThreshold)}",
                isBreached = marBreach,
                progress = marProgress,
                modifier = Modifier.weight(1f)
            )
            TelemetryCell(
                label = "YAW",
                value = if (telemetry.faceDetected) "${telemetry.yaw.toInt()}°" else "--",
                threshold = "±${preset.yawThresholdDeg.toInt()}°",
                isBreached = yawBreach,
                progress = if (yawBreach) headPoseProgress else 0f,
                modifier = Modifier.weight(1f)
            )
            TelemetryCell(
                label = "PITCH",
                value = if (telemetry.faceDetected) "${telemetry.pitch.toInt()}°" else "--",
                threshold = "±${preset.pitchThresholdDeg.toInt()}°",
                isBreached = pitchBreach,
                progress = if (pitchBreach) headPoseProgress else 0f,
                modifier = Modifier.weight(1f)
            )
            TelemetryCell(
                label = "ROLL",
                value = if (telemetry.faceDetected) "${telemetry.roll.toInt()}°" else "--",
                threshold = "±${preset.rollThresholdDeg.toInt()}°",
                isBreached = rollBreach,
                progress = if (rollBreach) headPoseProgress else 0f,
                modifier = Modifier.weight(1f)
            )
        }

        // Warnings X / 3 bar
        val warnColor = when {
            warningCount >= 3 -> CrimsonAlarm
            warningCount > 0 -> AmberWarning
            else -> EmeraldNormal
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(TelemetrySurface)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "WARNINGS (${preset.displayName.uppercase()})",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = InkSecondary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                repeat(3) { index ->
                    val filled = index < warningCount
                    val pipColor = when {
                        !filled -> HairlineBorder
                        warningCount >= 3 -> CrimsonAlarm
                        else -> AmberWarning
                    }
                    Box(
                        modifier = Modifier
                            .width(20.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(99.dp))
                            .background(pipColor)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "$warningCount / 3",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = warnColor,
                    modifier = Modifier.testTag("warnings_counter_text")
                )
            }
        }
    }
}

@Composable
private fun TelemetryCell(
    label: String,
    value: String,
    threshold: String,
    isBreached: Boolean,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val accentColor by animateColorAsState(
        targetValue = when {
            progress >= 0.75f -> CrimsonAlarm
            isBreached -> AmberWarning
            else -> EmeraldNormal
        },
        label = "telemetry_cell_color"
    )

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (isBreached) AmberWarningDim.copy(alpha = 0.45f) else TelemetrySurface)
            .border(
                width = 1.dp,
                color = if (isBreached) accentColor.copy(alpha = 0.8f) else HairlineBorder,
                shape = RoundedCornerShape(9.dp)
            )
            .padding(horizontal = 5.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = InkMuted
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (isBreached) accentColor else InkPrimary,
            maxLines = 1
        )
        Text(
            text = threshold,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 8.sp,
            color = InkMuted,
            maxLines = 1
        )
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.5.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(HairlineBorder)
        ) {
            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(2.5.dp)
                        .background(accentColor)
                )
            }
        }
    }
}

/**
 * Acknowledge & Reset Button:
 * - Disabled in NORMAL (with 0 warnings)
 * - Active amber reset when warnings > 0
 * - Pulses crimson red in ALARM (3/3); tapping sends NORMAL\n to Arduino & resets warnings to 0 / 3
 */
@Composable
fun AcknowledgeResetButton(
    driverState: DriverState,
    warningCount: Int,
    onAcknowledgeReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAlarm = driverState == DriverState.ALARM
    val isEnabled = isAlarm || warningCount > 0 || driverState == DriverState.WARNING

    val pulseTransition = rememberInfiniteTransition(label = "alarm_button_pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isAlarm) 1.025f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseGlow by pulseTransition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(550, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_glow"
    )

    val containerColor = when {
        isAlarm -> CrimsonAlarm.copy(alpha = pulseGlow)
        isEnabled -> AmberWarningDim
        else -> CockpitObsidian
    }
    val borderColor = when {
        isAlarm -> CrimsonAlarm
        isEnabled -> AmberWarning
        else -> HairlineBorder
    }
    val contentColor = when {
        isAlarm -> InkPrimary
        isEnabled -> AmberWarning
        else -> InkMuted
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .scale(if (isAlarm) pulseScale else 1f)
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .border(width = if (isAlarm) 2.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(14.dp))
            .clickable(enabled = isEnabled, onClick = onAcknowledgeReset)
            .padding(horizontal = 16.dp, vertical = 11.dp)
            .testTag("acknowledge_reset_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = when {
                isAlarm -> Icons.Rounded.NotificationsOff
                isEnabled -> Icons.Rounded.Refresh
                else -> Icons.Rounded.CheckCircle
            },
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = when {
                isAlarm -> stringResource(R.string.acknowledge_active_alarm)
                isEnabled -> "${stringResource(R.string.acknowledge_reset)} ($warningCount / 3)"
                else -> stringResource(R.string.system_nominal)
            },
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            letterSpacing = if (isAlarm) 0.8.sp else 0.3.sp
        )
    }
}
