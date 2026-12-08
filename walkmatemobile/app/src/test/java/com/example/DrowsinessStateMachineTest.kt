package com.example

import com.example.domain.engine.DrowsinessStateMachine
import com.example.domain.model.AlertReason
import com.example.domain.model.DriverState
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.SensitivityPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrowsinessStateMachineTest {

    private fun normalFrame(t: Long) = FaceTelemetry(
        faceDetected = true,
        eyesOccluded = false,
        ear = 0.30f,
        mar = 0.08f,
        yaw = 2f,
        pitch = 1f,
        roll = 1f,
        timestampMs = t
    )

    @Test
    fun `camera off triggers after 1_2s and recovers automatically when face returns`() {
        val sm = DrowsinessStateMachine(SensitivityPreset.STANDARD)

        // Missing face for 1.0s -> still NORMAL
        val r1 = sm.evaluate(FaceTelemetry(faceDetected = false), 1000L)
        assertEquals(DriverState.NORMAL, r1.state)
        val r2 = sm.evaluate(FaceTelemetry(faceDetected = false), 2000L)
        assertEquals(DriverState.NORMAL, r2.state)

        // Missing face at 1.2s -> CAMERA_OFF\n
        val r3 = sm.evaluate(FaceTelemetry(faceDetected = false), 2200L)
        assertEquals(DriverState.CAMERA_OFF, r3.state)
        assertEquals("CAMERA_OFF\n", r3.arduinoCommandToSend)

        // Face returns -> automatically returns to NORMAL\n
        val r4 = sm.evaluate(normalFrame(2500L), 2500L)
        assertEquals(DriverState.NORMAL, r4.state)
        assertEquals("NORMAL\n", r4.arduinoCommandToSend)
    }

    @Test
    fun `three sustained warnings with 3_5s cooldown escalate to ALARM and only clear on reset`() {
        val sm = DrowsinessStateMachine(SensitivityPreset.STANDARD)

        // Warning 1: EAR < 0.20 sustained for 1.5s
        val eyeClosed = normalFrame(0L).copy(ear = 0.14f)
        assertEquals(DriverState.NORMAL, sm.evaluate(eyeClosed, 1000L).state)
        assertEquals(DriverState.NORMAL, sm.evaluate(eyeClosed, 2400L).state)
        val w1 = sm.evaluate(eyeClosed, 2500L)
        assertEquals(DriverState.WARNING, w1.state)
        assertEquals(1, w1.warningCount)
        assertEquals(AlertReason.EYES_CLOSED, w1.activeReason)
        assertEquals("WARNING\n", w1.arduinoCommandToSend)
        assertTrue(w1.newWarningTriggered)
        assertFalse(w1.alarmJustTriggered)

        // During 3.5s cooldown (e.g., at 5000ms), a yawn should not increment warningCount
        val yawning = normalFrame(0L).copy(mar = 0.34f)
        sm.evaluate(yawning, 4000L)
        val duringCooldown = sm.evaluate(yawning, 5000L)
        assertEquals(1, duringCooldown.warningCount)

        // Recover briefly before starting a fresh yawn after cooldown
        sm.evaluate(normalFrame(5500L), 5500L)

        // Warning 2: After 3.5s cooldown (>= 6000ms), MAR > 0.25 sustained for 0.8s
        sm.evaluate(yawning, 6000L)
        val w2 = sm.evaluate(yawning, 6800L)
        assertEquals(DriverState.WARNING, w2.state)
        assertEquals(2, w2.warningCount)
        assertEquals(AlertReason.YAWNING, w2.activeReason)
        assertEquals("WARNING\n", w2.arduinoCommandToSend)

        // Warning 3 -> ALARM: After 3.5s cooldown (>= 10300ms), |Yaw| > 20° sustained for 1.0s
        val headTilt = normalFrame(0L).copy(yaw = 26f)
        sm.evaluate(headTilt, 10400L)
        val w3 = sm.evaluate(headTilt, 11400L)
        assertEquals(DriverState.ALARM, w3.state)
        assertEquals(3, w3.warningCount)
        assertEquals(AlertReason.HEAD_TILT, w3.activeReason)
        assertEquals("ALARM\n", w3.arduinoCommandToSend)
        assertTrue(w3.alarmJustTriggered)

        // Normal face or missing face does NOT clear ALARM
        val stillAlarm1 = sm.evaluate(normalFrame(15000L), 15000L)
        assertEquals(DriverState.ALARM, stillAlarm1.state)
        assertNull(stillAlarm1.arduinoCommandToSend)

        val stillAlarm2 = sm.evaluate(FaceTelemetry(faceDetected = false), 20000L)
        assertEquals(DriverState.ALARM, stillAlarm2.state)

        // Explicit Acknowledge & Reset (in-app or Arduino Pin 2 RESET\n) clears ALARM -> NORMAL\n + 0/3
        val reset = sm.acknowledgeAndReset()
        assertEquals(DriverState.NORMAL, reset.state)
        assertEquals(0, reset.warningCount)
        assertEquals("NORMAL\n", reset.arduinoCommandToSend)
    }
}
