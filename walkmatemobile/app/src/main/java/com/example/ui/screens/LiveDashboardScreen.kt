package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Sos
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.UsbOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.EmergencyContactEntity
import com.example.domain.model.ArduinoConnectionType
import com.example.domain.model.ArduinoStatus
import com.example.domain.model.DriverState
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.HardwareDeviceItem
import com.example.domain.model.SensitivityPreset
import com.example.domain.model.SerialLogEntry
import com.example.ui.DashboardUiState
import com.example.ui.components.AcknowledgeResetButton
import com.example.ui.components.ArduinoHardwareSheet
import com.example.ui.components.DualChannelSosSheet
import com.example.ui.components.LivePullOverMapPanel
import com.example.ui.components.LiveTelemetryStrip
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDim
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.CrimsonAlarm
import com.example.ui.theme.CrimsonAlarmDim
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.CyanTelemetryDim
import com.example.ui.theme.EmeraldNormal
import com.example.ui.theme.EmeraldNormalDim
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun LiveDashboardScreen(
    uiState: DashboardUiState,
    preset: SensitivityPreset,
    primarySosNumber: String,
    contacts: List<EmergencyContactEntity>,
    arduinoStatus: ArduinoStatus,
    discoveredHardware: List<HardwareDeviceItem>,
    serialLogs: List<SerialLogEntry>,
    isScanningBle: Boolean,
    hasBluetoothPermissions: Boolean,
    sosMessage: String,
    snackbarHostState: SnackbarHostState,
    onTelemetry: (FaceTelemetry) -> Unit,
    onAcknowledgeReset: () -> Unit,
    onOpenSosSheet: () -> Unit,
    onDismissSosSheet: () -> Unit,
    onOpenArduinoSheet: () -> Unit,
    onDismissArduinoSheet: () -> Unit,
    onRefreshHardware: () -> Unit,
    onStartBleScan: () -> Unit,
    onConnectHardware: (HardwareDeviceItem) -> Unit,
    onDisconnectHardware: () -> Unit,
    onSendTestArduinoCommand: (String) -> Unit,
    onToggleMapExpanded: () -> Unit,
    onSelectPullOverSpot: (String) -> Unit,
    onRefreshPullOverSpots: (Double, Double) -> Unit,
    onPermissionGrantedStartGps: () -> Unit,
    onOpenHistoryAndSettings: () -> Unit
) {
    val stateColor = when (uiState.driverState) {
        DriverState.NORMAL -> EmeraldNormal
        DriverState.WARNING -> AmberWarning
        DriverState.ALARM, DriverState.CAMERA_OFF -> CrimsonAlarm
    }
    val stateDimColor = when (uiState.driverState) {
        DriverState.NORMAL -> EmeraldNormalDim
        DriverState.WARNING -> AmberWarningDim
        DriverState.ALARM, DriverState.CAMERA_OFF -> CrimsonAlarmDim
    }

    val pulseTransition = rememberInfiniteTransition(label = "top_status_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (uiState.driverState == DriverState.ALARM) 350 else 950,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "status_dot_alpha"
    )

    Scaffold(
        containerColor = AmoledBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledBlack)
                .padding(innerPadding)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("live_dashboard_screen"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Top Cockpit Bar: Status dot + WakeMate + State Badge | History/Settings + High-Contrast SOS
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .alpha(dotAlpha)
                            .clip(CircleShape)
                            .background(stateColor)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(stateDimColor)
                            .border(1.dp, stateColor, RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                            .testTag("driver_state_badge")
                    ) {
                        Text(
                            text = uiState.driverState.badgeLabel,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = stateColor
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onOpenHistoryAndSettings,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(CockpitObsidian)
                            .border(1.dp, HairlineBorder, RoundedCornerShape(11.dp))
                            .testTag("open_history_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = stringResource(R.string.history_and_settings),
                            tint = InkPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Always-visible High-Contrast Crimson One-Click SOS Button
                    Row(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(42.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(CrimsonAlarm)
                            .clickable(onClick = onOpenSosSheet)
                            .padding(horizontal = 16.dp)
                            .testTag("one_click_sos_button"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sos,
                            contentDescription = "Emergency SOS",
                            tint = InkPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.sos_button_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = InkPrimary,
                            letterSpacing = 0.8.sp
                        )
                    }
                }
            }

            // 2. Hardware Status Pill + Active SOS Target Line
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val pillIcon = when (arduinoStatus.type) {
                    ArduinoConnectionType.USB_OTG -> Icons.Rounded.Usb
                    ArduinoConnectionType.BLE, ArduinoConnectionType.BLUETOOTH_CLASSIC ->
                        Icons.Rounded.BluetoothConnected
                    ArduinoConnectionType.DISCONNECTED -> Icons.Rounded.UsbOff
                }
                val pillLabel = when (arduinoStatus.type) {
                    ArduinoConnectionType.USB_OTG -> stringResource(R.string.arduino_usb_connected)
                    ArduinoConnectionType.BLE -> stringResource(R.string.arduino_ble_connected)
                    ArduinoConnectionType.BLUETOOTH_CLASSIC -> stringResource(R.string.arduino_bt_connected)
                    ArduinoConnectionType.DISCONNECTED -> if (arduinoStatus.isConnecting) {
                        "Connecting..."
                    } else {
                        "Arduino · ${stringResource(R.string.arduino_tap_connect)}"
                    }
                }
                val pillAccent = if (arduinoStatus.isConnected) EmeraldNormal else CyanTelemetry

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (arduinoStatus.isConnected) EmeraldNormalDim.copy(alpha = 0.5f) else CockpitObsidian)
                        .border(
                            1.dp,
                            if (arduinoStatus.isConnected) EmeraldNormal.copy(alpha = 0.7f) else HairlineBorder,
                            RoundedCornerShape(10.dp)
                        )
                        .clickable(onClick = onOpenArduinoSheet)
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("arduino_status_pill"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = pillIcon,
                        contentDescription = null,
                        tint = pillAccent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = pillLabel,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (arduinoStatus.isConnected) EmeraldNormal else InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Active SOS target quick pill
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(CrimsonAlarmDim.copy(alpha = 0.45f))
                        .border(1.dp, CrimsonAlarm.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onOpenSosSheet)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhoneInTalk,
                        contentDescription = null,
                        tint = CrimsonAlarm,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = primarySosNumber,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkPrimary
                    )
                }
            }

            // 3. Top Half: Hardware & Laptop Link Status + Live Telemetry Strip + Acknowledge & Reset
            if (!uiState.isMapExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1.12f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val cardBorderColor = when (uiState.driverState) {
                        DriverState.ALARM -> CrimsonAlarm.copy(alpha = 0.7f)
                        DriverState.WARNING -> AmberWarning.copy(alpha = 0.6f)
                        DriverState.CAMERA_OFF -> CrimsonAlarm.copy(alpha = 0.5f)
                        DriverState.NORMAL -> HairlineBorder
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(CockpitObsidian)
                            .border(1.5.dp, cardBorderColor, RoundedCornerShape(24.dp))
                            .padding(20.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "HARDWARE & LAPTOP LINK",
                                style = MaterialTheme.typography.labelLarge,
                                color = CyanTelemetry,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = if (uiState.driverState != DriverState.NORMAL) {
                                    "Alert: ${uiState.activeReason.name.replace('_', ' ')}"
                                } else {
                                    "Receiving datapoints from Arduino & Laptop for notifications, GPS pull-over & SOS calls."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = InkPrimary
                            )
                            if (uiState.autoSosCountdownSec != null) {
                                Text(
                                    text = "Auto-SOS in ${uiState.autoSosCountdownSec}s",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = CrimsonAlarm
                                )
                            }
                        }
                    }

                    LiveTelemetryStrip(
                        telemetry = uiState.telemetry,
                        preset = preset,
                        warningCount = uiState.warningCount,
                        earProgress = uiState.earProgress,
                        marProgress = uiState.marProgress,
                        headPoseProgress = uiState.headPoseProgress
                    )

                    AcknowledgeResetButton(
                        driverState = uiState.driverState,
                        warningCount = uiState.warningCount,
                        onAcknowledgeReset = onAcknowledgeReset
                    )
                }
            } else if (uiState.driverState == DriverState.ALARM) {
                // Keep Acknowledge & Reset pinned even when map is expanded if ALARM is active
                AcknowledgeResetButton(
                    driverState = uiState.driverState,
                    warningCount = uiState.warningCount,
                    onAcknowledgeReset = onAcknowledgeReset
                )
            }

            // 4. Bottom Half (Expandable): Live GPS & 3-Tier Pull-Over Map
            LivePullOverMapPanel(
                currentLocation = uiState.currentLocation,
                pullOverSpots = uiState.pullOverSpots,
                selectedSpotId = uiState.selectedSpotId,
                isLoading = uiState.isLoadingPullOvers,
                statusMessage = uiState.pullOverStatusMessage,
                isExpanded = uiState.isMapExpanded,
                onToggleExpanded = onToggleMapExpanded,
                onSelectSpot = onSelectPullOverSpot,
                onRefreshSpots = onRefreshPullOverSpots,
                onPermissionGrantedStartGps = onPermissionGrantedStartGps,
                modifier = Modifier
                    .weight(if (uiState.isMapExpanded) 1f else 0.88f)
            )

            // 5. Segmented 3-Section Footer Navigation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .clip(RoundedCornerShape(18.dp))
                    .background(CockpitObsidian)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenArduinoSheet)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "1. LINK",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = CyanTelemetry
                    )
                    Text(
                        text = "Arduino / Laptop",
                        fontSize = 11.sp,
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onToggleMapExpanded)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "2. PULL-OVER",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldNormal
                    )
                    Text(
                        text = if (uiState.isMapExpanded) "Collapse Map" else "Expand Map",
                        fontSize = 11.sp,
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpenSosSheet)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "3. SOS & AUDIO",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = CrimsonAlarm
                    )
                    Text(
                        text = "Call / WhatsApp",
                        fontSize = 11.sp,
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (uiState.showSosSheet) {
        DualChannelSosSheet(
            contacts = contacts,
            sosMessage = sosMessage,
            onDismiss = onDismissSosSheet
        )
    }

    if (uiState.showArduinoSheet) {
        ArduinoHardwareSheet(
            status = arduinoStatus,
            discoveredDevices = discoveredHardware,
            serialLogs = serialLogs,
            isScanningBle = isScanningBle,
            hasBluetoothPermissions = hasBluetoothPermissions,
            onRefreshDevices = onRefreshHardware,
            onStartBleScan = onStartBleScan,
            onConnectDevice = onConnectHardware,
            onDisconnect = onDisconnectHardware,
            onSendTestCommand = onSendTestArduinoCommand,
            onDismiss = onDismissArduinoSheet
        )
    }
}
