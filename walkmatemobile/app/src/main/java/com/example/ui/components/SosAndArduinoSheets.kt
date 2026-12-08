package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.alerts.SosDispatcher
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.WakeMateDatabase
import com.example.domain.model.ArduinoConnectionType
import com.example.domain.model.ArduinoStatus
import com.example.domain.model.HardwareDeviceItem
import com.example.domain.model.SerialLogEntry
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.CrimsonAlarm
import com.example.ui.theme.CrimsonAlarmDim
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNormal
import com.example.ui.theme.EmeraldNormalDim
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TelemetrySurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualChannelSosSheet(
    contacts: List<EmergencyContactEntity>,
    sosMessage: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val defaultPhone = contacts.firstOrNull { it.isPrimary }?.phoneNumber
        ?: contacts.firstOrNull()?.phoneNumber
        ?: WakeMateDatabase.DEFAULT_SOS_NUMBER

    var selectedPhone by remember(defaultPhone) { mutableStateOf(defaultPhone) }
    var feedbackNote by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CockpitObsidian,
        contentColor = InkPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag("sos_bottom_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(CrimsonAlarmDim),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = CrimsonAlarm,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "DUAL-CHANNEL EMERGENCY SOS",
                        style = MaterialTheme.typography.titleMedium,
                        color = CrimsonAlarm
                    )
                    Text(
                        text = "WhatsApp primary · Instant native SMS offline fallback",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }

            // Recipient selector if multiple contacts exist
            if (contacts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "RECIPIENT",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = InkMuted
                    )
                    contacts.forEach { contact ->
                        val active = contact.phoneNumber == selectedPhone
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) CrimsonAlarmDim.copy(alpha = 0.6f) else TelemetrySurface)
                                .border(
                                    1.dp,
                                    if (active) CrimsonAlarm else HairlineBorder,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable { selectedPhone = contact.phoneNumber }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = contact.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary
                                )
                                Text(
                                    text = contact.phoneNumber,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    color = if (active) CrimsonAlarm else InkSecondary
                                )
                            }
                            if (contact.isPrimary) {
                                Text(
                                    text = "PRIMARY",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 9.sp,
                                    color = EmeraldNormal
                                )
                            }
                        }
                    }
                }
            }

            // Pre-filled SOS message preview
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AmoledBlack)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = "LIVE ALERT PAYLOAD",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 9.sp,
                    color = InkMuted
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = sosMessage,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    color = InkPrimary,
                    lineHeight = 16.sp
                )
            }

            feedbackNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberWarning
                )
            }

            // Primary Channel: WhatsApp
            Button(
                onClick = {
                    val opened = SosDispatcher.launchWhatsApp(context, selectedPhone, sosMessage)
                    if (!opened) {
                        feedbackNote = "WhatsApp unavailable — opening instant SMS fallback..."
                        SosDispatcher.launchSmsFallback(context, selectedPhone, sosMessage)
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sos_whatsapp_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldNormal,
                    contentColor = AmoledBlack
                )
            ) {
                Icon(Icons.Rounded.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${stringResource(R.string.sos_send_whatsapp)} ($selectedPhone)",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            // Fallback Channel: Instant Native SMS
            Button(
                onClick = {
                    val opened = SosDispatcher.launchSmsFallback(context, selectedPhone, sosMessage)
                    if (opened) {
                        onDismiss()
                    } else {
                        feedbackNote = "No SMS app found on this device"
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sos_sms_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CrimsonAlarm,
                    contentColor = InkPrimary
                )
            ) {
                Icon(Icons.Rounded.Sms, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${stringResource(R.string.sos_send_sms)} ($selectedPhone)",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArduinoHardwareSheet(
    status: ArduinoStatus,
    discoveredDevices: List<HardwareDeviceItem>,
    serialLogs: List<SerialLogEntry>,
    isScanningBle: Boolean,
    hasBluetoothPermissions: Boolean,
    onRefreshDevices: () -> Unit,
    onStartBleScan: () -> Unit,
    onConnectDevice: (HardwareDeviceItem) -> Unit,
    onDisconnect: () -> Unit,
    onSendTestCommand: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val btPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.all { it }) {
            onStartBleScan()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CockpitObsidian,
        contentColor = InkPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .testTag("arduino_hardware_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "ARDUINO HARDWARE LINK",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                    Text(
                        text = "USB OTG (9600 8N1) · Classic HC-05 · BLE UART · Pin 2 RESET",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        color = InkSecondary
                    )
                }
                if (status.isConnected) {
                    OutlinedButton(
                        onClick = onDisconnect,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("arduino_disconnect_button")
                    ) {
                        Icon(
                            Icons.Rounded.LinkOff,
                            contentDescription = null,
                            tint = CrimsonAlarm,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Unlink", color = CrimsonAlarm, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Current Status Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (status.isConnected) EmeraldNormalDim.copy(alpha = 0.55f) else TelemetrySurface)
                    .border(
                        1.dp,
                        if (status.isConnected) EmeraldNormal else HairlineBorder,
                        RoundedCornerShape(12.dp)
                    )
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (status.type == ArduinoConnectionType.USB_OTG) {
                        Icons.Rounded.Usb
                    } else {
                        Icons.Rounded.Bluetooth
                    },
                    contentDescription = null,
                    tint = if (status.isConnected) EmeraldNormal else InkMuted,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = status.deviceName ?: "No Arduino Connected",
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary
                    )
                    Text(
                        text = status.statusDetail,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = if (status.isConnected) EmeraldNormal else InkSecondary
                    )
                }
            }

            // Action row: Refresh USB/Paired + Scan BLE
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onRefreshDevices,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("arduino_refresh_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("USB / Paired", style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasBluetoothPermissions) {
                            btPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.BLUETOOTH_SCAN,
                                    Manifest.permission.BLUETOOTH_CONNECT
                                )
                            )
                        } else {
                            onStartBleScan()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("arduino_scan_ble_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanTelemetry,
                        contentColor = AmoledBlack
                    )
                ) {
                    Icon(Icons.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isScanningBle) "Scanning..." else "Scan BLE",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Discovered Devices List
            if (discoveredDevices.isEmpty()) {
                Text(
                    text = "Plug an Arduino via USB OTG cable or pair an HC-05 / BLE UART module in Android Bluetooth settings, then tap refresh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AmoledBlack)
                        .padding(12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(discoveredDevices, key = { "${it.type}_${it.id}" }) { device ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(TelemetrySurface)
                                .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                                .clickable { onConnectDevice(device) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (device.type == ArduinoConnectionType.USB_OTG) {
                                    Icons.Rounded.Usb
                                } else {
                                    Icons.Rounded.Bluetooth
                                },
                                contentDescription = null,
                                tint = CyanTelemetry,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(device.name, style = MaterialTheme.typography.titleSmall, color = InkPrimary)
                                Text(
                                    device.subtitle,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = InkSecondary
                                )
                            }
                            Text(
                                text = "LINK",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldNormal
                            )
                        }
                    }
                }
            }

            // Wire Protocol Diagnostics (TX test buttons when linked)
            if (status.isConnected) {
                Text(
                    text = "PROTOCOL SIGNAL CHECK (TX \\n)",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = InkMuted
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("NORMAL", "WARNING", "ALARM", "CAMERA_OFF").forEach { cmd ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(TelemetrySurface)
                                .border(1.dp, HairlineBorder, RoundedCornerShape(8.dp))
                                .clickable { onSendTestCommand("$cmd\n") }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cmd.replace("_", " "),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = InkPrimary
                            )
                        }
                    }
                }
            }

            // Live Serial Console
            if (serialLogs.isNotEmpty()) {
                val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AmoledBlack)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "SERIAL MONITOR",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.sp,
                        color = InkMuted
                    )
                    serialLogs.takeLast(5).forEach { entry ->
                        val dirColor = when (entry.direction) {
                            "TX" -> EmeraldNormal
                            "RX" -> CyanTelemetry
                            else -> InkSecondary
                        }
                        Text(
                            text = "${timeFmt.format(Date(entry.timestampMs))} [${entry.direction}] ${entry.message}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = dirColor
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
