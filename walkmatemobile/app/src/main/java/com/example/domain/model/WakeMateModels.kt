package com.example.domain.model

import androidx.compose.runtime.Immutable

enum class DriverState(val wireProtocol: String, val badgeLabel: String) {
    NORMAL("NORMAL", "NORMAL"),
    CAMERA_OFF("CAMERA_OFF", "CAMERA_OFF"),
    WARNING("WARNING", "WARNING"),
    ALARM("ALARM", "ALARM")
}

enum class AlertReason(val title: String, val spokenPrompt: String) {
    NONE("", ""),
    EYES_CLOSED(
        "Prolonged Eye Closure",
        "WakeMate warning. Eyes closed too long. Stay alert."
    ),
    YAWNING(
        "Frequent Yawning Detected",
        "WakeMate warning. Yawning detected. Consider pulling over soon."
    ),
    HEAD_TILT(
        "Head Tilt / Distraction",
        "WakeMate warning. Head tilt detected. Keep eyes on the road."
    ),
    CAMERA_OCCLUDED(
        "Face Not Detected / Eyes Occluded",
        "Camera obstructed. Please adjust view so your face is visible."
    )
}

enum class SensitivityPreset(
    val displayName: String,
    val description: String,
    val earThreshold: Float,
    val earDurationMs: Long,
    val marThreshold: Float,
    val marDurationMs: Long,
    val yawThresholdDeg: Float,
    val pitchThresholdDeg: Float,
    val rollThresholdDeg: Float,
    val headPoseDurationMs: Long,
    val cameraOffDurationMs: Long = 1200L,
    val warningCooldownMs: Long = 3500L
) {
    STRICT(
        displayName = "Strict",
        description = "Earlier alerts for late-night highway driving",
        earThreshold = 0.23f,
        earDurationMs = 1100L,
        marThreshold = 0.22f,
        marDurationMs = 650L,
        yawThresholdDeg = 16f,
        pitchThresholdDeg = 12f,
        rollThresholdDeg = 12f,
        headPoseDurationMs = 800L
    ),
    STANDARD(
        displayName = "Standard",
        description = "Balanced defaults (EAR 0.20 · MAR 0.25 · 20°/15°/15°)",
        earThreshold = 0.20f,
        earDurationMs = 1500L,
        marThreshold = 0.25f,
        marDurationMs = 800L,
        yawThresholdDeg = 20f,
        pitchThresholdDeg = 15f,
        rollThresholdDeg = 15f,
        headPoseDurationMs = 1000L
    ),
    RELAXED(
        displayName = "Relaxed",
        description = "Longer confirmation windows for city traffic",
        earThreshold = 0.17f,
        earDurationMs = 1900L,
        marThreshold = 0.29f,
        marDurationMs = 1100L,
        yawThresholdDeg = 25f,
        pitchThresholdDeg = 20f,
        rollThresholdDeg = 20f,
        headPoseDurationMs = 1300L
    );

    companion object {
        fun fromName(raw: String?): SensitivityPreset =
            entries.firstOrNull { it.name == raw } ?: STANDARD
    }
}

@Immutable
data class NormalizedPoint(val x: Float, val y: Float)

@Immutable
data class FaceTelemetry(
    val faceDetected: Boolean = false,
    val eyesOccluded: Boolean = false,
    val ear: Float = 0.30f,
    val mar: Float = 0.08f,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val roll: Float = 0f,
    val fps: Int = 0,
    val leftEyeContour: List<NormalizedPoint> = emptyList(),
    val rightEyeContour: List<NormalizedPoint> = emptyList(),
    val mouthContour: List<NormalizedPoint> = emptyList(),
    val faceBoundsNormalized: NormalizedRect? = null,
    val timestampMs: Long = 0L
)

@Immutable
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

enum class PullOverTier(val label: String, val rangeHint: String) {
    NEAR("Near", "Closest"),
    MEDIUM("Medium", "Mid-range"),
    FAR("Up to 1 km", "Outer ring")
}

@Immutable
data class PullOverSpot(
    val id: String,
    val name: String,
    val category: String,
    val lat: Double,
    val lng: Double,
    val distanceMeters: Int,
    val tier: PullOverTier
)

@Immutable
data class GeoPoint(
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float = 0f,
    val speedMps: Float = 0f,
    val bearing: Float = 0f,
    val timestampMs: Long = 0L
)

enum class ArduinoConnectionType {
    DISCONNECTED,
    USB_OTG,
    BLUETOOTH_CLASSIC,
    BLE
}

@Immutable
data class ArduinoStatus(
    val type: ArduinoConnectionType = ArduinoConnectionType.DISCONNECTED,
    val deviceName: String? = null,
    val deviceAddress: String? = null,
    val isConnecting: Boolean = false,
    val lastCommandSent: String? = null,
    val lastMessageReceived: String? = null,
    val statusDetail: String = "No hardware linked"
) {
    val isConnected: Boolean get() = type != ArduinoConnectionType.DISCONNECTED
}

@Immutable
data class HardwareDeviceItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val type: ArduinoConnectionType
)

@Immutable
data class SerialLogEntry(
    val timestampMs: Long,
    val direction: String, // "TX" or "RX" or "SYS"
    val message: String
)

@Immutable
data class WakeMateSettings(
    val autoSosEnabled: Boolean = true,
    val autoSosDelaySec: Int = 15,
    val sensitivityPreset: SensitivityPreset = SensitivityPreset.STANDARD,
    val lastArduinoType: ArduinoConnectionType = ArduinoConnectionType.DISCONNECTED,
    val lastArduinoAddress: String = "",
    val lastArduinoName: String = ""
)
