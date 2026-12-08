package com.example.domain.engine

import com.example.domain.model.AlertReason
import com.example.domain.model.DriverState
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.SensitivityPreset
import kotlin.math.abs

/**
 * Pure, deterministic state machine enforcing WakeMate's exact drowsiness detection thresholds:
 * - CAMERA_OFF: No face or occluded eyes >= 1.2s -> CAMERA_OFF\n; auto-recovers to NORMAL unless in ALARM.
 * - WARNING (3.5s cooldown):
 *     EAR < 0.20 for >= 1.5s, OR
 *     MAR > 0.25 for >= 0.8s, OR
 *     |Yaw| > 20° or |Pitch| > 15° or |Roll| > 15° for >= 1.0s
 *   Increments warningCount (1/3, 2/3) -> WARNING\n + TTS + haptic.
 * - ALARM: Triggered at warningCount == 3 -> ALARM\n.
 *   Cleared ONLY by Acknowledge & Reset (in-app or Arduino Pin 2 RESET\n) -> NORMAL\n + count 0/3.
 */
class DrowsinessStateMachine(
    initialPreset: SensitivityPreset = SensitivityPreset.STANDARD
) {
    companion object {
        const val MAX_WARNINGS = 3
        private const val WARNING_BANNER_HOLD_MS = 3200L
    }

    data class EvaluationResult(
        val state: DriverState,
        val warningCount: Int,
        val activeReason: AlertReason,
        val arduinoCommandToSend: String? = null,
        val newWarningTriggered: Boolean = false,
        val alarmJustTriggered: Boolean = false,
        val earProgress: Float = 0f,
        val marProgress: Float = 0f,
        val headPoseProgress: Float = 0f
    )

    private var preset: SensitivityPreset = initialPreset
    private var currentState: DriverState = DriverState.NORMAL
    private var warningCount: Int = 0
    private var activeReason: AlertReason = AlertReason.NONE

    private var noFaceStartMs: Long? = null
    private var earLowStartMs: Long? = null
    private var marHighStartMs: Long? = null
    private var headTiltStartMs: Long? = null

    private var lastWarningTriggerMs: Long = Long.MIN_VALUE / 4
    private var warningBannerUntilMs: Long = 0L

    fun updatePreset(newPreset: SensitivityPreset) {
        preset = newPreset
    }

    fun currentState(): DriverState = currentState
    fun currentWarningCount(): Int = warningCount

    fun evaluate(telemetry: FaceTelemetry, nowMs: Long): EvaluationResult {
        // Once in ALARM, only an explicit acknowledgeAndReset() (in-app or Arduino RESET\n) can clear it.
        if (currentState == DriverState.ALARM) {
            return EvaluationResult(
                state = DriverState.ALARM,
                warningCount = MAX_WARNINGS,
                activeReason = activeReason,
                arduinoCommandToSend = null,
                earProgress = if (telemetry.faceDetected && telemetry.ear < preset.earThreshold) 1f else 0f,
                marProgress = if (telemetry.faceDetected && telemetry.mar > preset.marThreshold) 1f else 0f,
                headPoseProgress = if (telemetry.faceDetected && isHeadTilted(telemetry)) 1f else 0f
            )
        }

        // 1. Check CAMERA_OFF condition: No face detected or eyes occluded for >= 1.2s
        if (!telemetry.faceDetected || telemetry.eyesOccluded) {
            earLowStartMs = null
            marHighStartMs = null
            headTiltStartMs = null

            val start = noFaceStartMs ?: nowMs.also { noFaceStartMs = it }
            val elapsed = nowMs - start
            if (elapsed >= preset.cameraOffDurationMs) {
                val transitioned = currentState != DriverState.CAMERA_OFF
                currentState = DriverState.CAMERA_OFF
                activeReason = AlertReason.CAMERA_OCCLUDED
                return EvaluationResult(
                    state = DriverState.CAMERA_OFF,
                    warningCount = warningCount,
                    activeReason = AlertReason.CAMERA_OCCLUDED,
                    arduinoCommandToSend = if (transitioned) "${DriverState.CAMERA_OFF.wireProtocol}\n" else null
                )
            }
            return EvaluationResult(
                state = currentState,
                warningCount = warningCount,
                activeReason = activeReason
            )
        }

        // Face & eyes are visible again -> clear CAMERA_OFF automatically
        noFaceStartMs = null
        var commandToSend: String? = null
        if (currentState == DriverState.CAMERA_OFF) {
            currentState = DriverState.NORMAL
            activeReason = AlertReason.NONE
            commandToSend = "${DriverState.NORMAL.wireProtocol}\n"
        }

        // 2. Track sustained metric breaches
        val earProgress = trackDuration(
            conditionMet = telemetry.ear < preset.earThreshold,
            nowMs = nowMs,
            requiredMs = preset.earDurationMs,
            getStart = { earLowStartMs },
            setStart = { earLowStartMs = it }
        )

        val marProgress = trackDuration(
            conditionMet = telemetry.mar > preset.marThreshold,
            nowMs = nowMs,
            requiredMs = preset.marDurationMs,
            getStart = { marHighStartMs },
            setStart = { marHighStartMs = it }
        )

        val headPoseProgress = trackDuration(
            conditionMet = isHeadTilted(telemetry),
            nowMs = nowMs,
            requiredMs = preset.headPoseDurationMs,
            getStart = { headTiltStartMs },
            setStart = { headTiltStartMs = it }
        )

        val triggeredReason = when {
            earProgress >= 1f -> AlertReason.EYES_CLOSED
            marProgress >= 1f -> AlertReason.YAWNING
            headPoseProgress >= 1f -> AlertReason.HEAD_TILT
            else -> null
        }

        val cooldownElapsed = (nowMs - lastWarningTriggerMs) >= preset.warningCooldownMs

        if (triggeredReason != null && cooldownElapsed) {
            lastWarningTriggerMs = nowMs
            warningBannerUntilMs = nowMs + WARNING_BANNER_HOLD_MS
            // Reset breach timers so next warning requires a fresh sustained breach after cooldown
            earLowStartMs = null
            marHighStartMs = null
            headTiltStartMs = null

            warningCount = (warningCount + 1).coerceAtMost(MAX_WARNINGS)
            activeReason = triggeredReason

            return if (warningCount >= MAX_WARNINGS) {
                currentState = DriverState.ALARM
                EvaluationResult(
                    state = DriverState.ALARM,
                    warningCount = warningCount,
                    activeReason = triggeredReason,
                    arduinoCommandToSend = "${DriverState.ALARM.wireProtocol}\n",
                    newWarningTriggered = true,
                    alarmJustTriggered = true,
                    earProgress = earProgress,
                    marProgress = marProgress,
                    headPoseProgress = headPoseProgress
                )
            } else {
                currentState = DriverState.WARNING
                EvaluationResult(
                    state = DriverState.WARNING,
                    warningCount = warningCount,
                    activeReason = triggeredReason,
                    arduinoCommandToSend = "${DriverState.WARNING.wireProtocol}\n",
                    newWarningTriggered = true,
                    alarmJustTriggered = false,
                    earProgress = earProgress,
                    marProgress = marProgress,
                    headPoseProgress = headPoseProgress
                )
            }
        }

        // Return WARNING banner back to NORMAL once display hold elapses (warningCount stays accumulated)
        if (currentState == DriverState.WARNING && nowMs >= warningBannerUntilMs) {
            currentState = DriverState.NORMAL
            activeReason = AlertReason.NONE
            if (commandToSend == null) {
                commandToSend = "${DriverState.NORMAL.wireProtocol}\n"
            }
        }

        return EvaluationResult(
            state = currentState,
            warningCount = warningCount,
            activeReason = activeReason,
            arduinoCommandToSend = commandToSend,
            earProgress = earProgress,
            marProgress = marProgress,
            headPoseProgress = headPoseProgress
        )
    }

    /**
     * Triggered when user taps Acknowledge & Reset in-app OR Arduino sends RESET\n from Pin 2.
     */
    fun acknowledgeAndReset(): EvaluationResult {
        currentState = DriverState.NORMAL
        warningCount = 0
        activeReason = AlertReason.NONE
        noFaceStartMs = null
        earLowStartMs = null
        marHighStartMs = null
        headTiltStartMs = null
        lastWarningTriggerMs = Long.MIN_VALUE / 4
        warningBannerUntilMs = 0L

        return EvaluationResult(
            state = DriverState.NORMAL,
            warningCount = 0,
            activeReason = AlertReason.NONE,
            arduinoCommandToSend = "${DriverState.NORMAL.wireProtocol}\n"
        )
    }

    private fun isHeadTilted(t: FaceTelemetry): Boolean {
        return abs(t.yaw) > preset.yawThresholdDeg ||
            abs(t.pitch) > preset.pitchThresholdDeg ||
            abs(t.roll) > preset.rollThresholdDeg
    }

    private inline fun trackDuration(
        conditionMet: Boolean,
        nowMs: Long,
        requiredMs: Long,
        getStart: () -> Long?,
        setStart: (Long?) -> Unit
    ): Float {
        if (!conditionMet) {
            setStart(null)
            return 0f
        }
        val start = getStart() ?: nowMs.also(setStart)
        return ((nowMs - start).toFloat() / requiredMs.toFloat()).coerceIn(0f, 1f)
    }
}
