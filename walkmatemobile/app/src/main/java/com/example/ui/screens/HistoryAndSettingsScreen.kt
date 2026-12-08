package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.TripLogEntity
import com.example.data.local.WarningEventEntity
import com.example.domain.model.SensitivityPreset
import com.example.domain.model.WakeMateSettings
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
fun HistoryAndSettingsScreen(
    settings: WakeMateSettings,
    contacts: List<EmergencyContactEntity>,
    trips: List<TripLogEntity>,
    recentEvents: List<WarningEventEntity>,
    onBack: () -> Unit,
    onSetAutoSosEnabled: (Boolean) -> Unit,
    onSetAutoSosDelaySec: (Int) -> Unit,
    onSetSensitivityPreset: (SensitivityPreset) -> Unit,
    onAddContact: (String, String, Boolean) -> Unit,
    onSetPrimaryContact: (Long) -> Unit,
    onDeleteContact: (EmergencyContactEntity) -> Unit,
    onStartFreshTrip: () -> Unit,
    onClearTripHistory: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Settings, 1 = Trip Log
    var showAddContactDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = AmoledBlack,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.history_and_settings),
                        style = MaterialTheme.typography.titleLarge,
                        color = InkPrimary
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("history_settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to dashboard",
                            tint = InkPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AmoledBlack)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AmoledBlack)
                .padding(innerPadding)
                .padding(horizontal = 14.dp)
                .testTag("history_settings_screen")
        ) {
            // Segmented Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CockpitObsidian)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SegmentedTabItem(
                    label = "Safety & Settings",
                    icon = Icons.Rounded.Tune,
                    selected = selectedTab == 0,
                    testTag = "tab_settings",
                    modifier = Modifier.weight(1f),
                    onClick = { selectedTab = 0 }
                )
                SegmentedTabItem(
                    label = "Trip Log (${trips.size})",
                    icon = Icons.Rounded.History,
                    selected = selectedTab == 1,
                    testTag = "tab_trip_log",
                    modifier = Modifier.weight(1f),
                    onClick = { selectedTab = 1 }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (selectedTab == 0) {
                SettingsTabContent(
                    settings = settings,
                    contacts = contacts,
                    onSetAutoSosEnabled = onSetAutoSosEnabled,
                    onSetAutoSosDelaySec = onSetAutoSosDelaySec,
                    onSetSensitivityPreset = onSetSensitivityPreset,
                    onOpenAddContact = { showAddContactDialog = true },
                    onSetPrimaryContact = onSetPrimaryContact,
                    onDeleteContact = onDeleteContact
                )
            } else {
                TripLogTabContent(
                    trips = trips,
                    recentEvents = recentEvents,
                    onStartFreshTrip = onStartFreshTrip,
                    onClearTripHistory = onClearTripHistory
                )
            }
        }
    }

    if (showAddContactDialog) {
        AddEmergencyContactDialog(
            onDismiss = { showAddContactDialog = false },
            onSave = { name, phone, primary ->
                onAddContact(name, phone, primary)
                showAddContactDialog = false
            }
        )
    }
}

@Composable
private fun SegmentedTabItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) EmeraldNormal else CockpitObsidian)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) AmoledBlack else InkSecondary,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) AmoledBlack else InkSecondary
        )
    }
}

@Composable
private fun SettingsTabContent(
    settings: WakeMateSettings,
    contacts: List<EmergencyContactEntity>,
    onSetAutoSosEnabled: (Boolean) -> Unit,
    onSetAutoSosDelaySec: (Int) -> Unit,
    onSetSensitivityPreset: (SensitivityPreset) -> Unit,
    onOpenAddContact: () -> Unit,
    onSetPrimaryContact: (Long) -> Unit,
    onDeleteContact: (EmergencyContactEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Emergency Contacts Card
        item {
            SettingsCard(
                title = "EMERGENCY SOS CONTACTS",
                subtitle = "Default +91 7418901630 · Supports multiple contacts",
                trailing = {
                    OutlinedButton(
                        onClick = onOpenAddContact,
                        shape = RoundedCornerShape(9.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.testTag("add_contact_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add", style = MaterialTheme.typography.labelLarge)
                    }
                }
            ) {
                contacts.forEach { contact ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(TelemetrySurface)
                            .border(
                                1.dp,
                                if (contact.isPrimary) EmeraldNormal.copy(alpha = 0.6f) else HairlineBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (contact.isPrimary) EmeraldNormalDim else CockpitObsidian),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = if (contact.isPrimary) EmeraldNormal else InkSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(contact.name, style = MaterialTheme.typography.titleSmall, color = InkPrimary)
                            Text(
                                contact.phoneNumber,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = if (contact.isPrimary) EmeraldNormal else InkSecondary
                            )
                        }
                        IconButton(
                            onClick = { onSetPrimaryContact(contact.id) },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (contact.isPrimary) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = "Set primary contact",
                                tint = if (contact.isPrimary) AmberWarning else InkMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        if (contacts.size > 1) {
                            IconButton(
                                onClick = { onDeleteContact(contact) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete contact",
                                    tint = CrimsonAlarm,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Auto-SOS Timer Card
        item {
            SettingsCard(
                title = "AUTO-SOS SAFETY TIMER",
                subtitle = "Automatically launch SOS if ALARM is unacknowledged"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (settings.autoSosEnabled) {
                                "Enabled · Dispatch after ${settings.autoSosDelaySec}s"
                            } else {
                                "Disabled · Manual SOS only"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary
                        )
                        Text(
                            text = "Cancels instantly if you tap Acknowledge or press Arduino Pin 2",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                    }
                    Switch(
                        checked = settings.autoSosEnabled,
                        onCheckedChange = onSetAutoSosEnabled,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AmoledBlack,
                            checkedTrackColor = CrimsonAlarm
                        ),
                        modifier = Modifier.testTag("auto_sos_switch")
                    )
                }

                if (settings.autoSosEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(10, 15, 20, 30).forEach { seconds ->
                            val selected = settings.autoSosDelaySec == seconds
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) CrimsonAlarmDim else TelemetrySurface)
                                    .border(
                                        1.dp,
                                        if (selected) CrimsonAlarm else HairlineBorder,
                                        RoundedCornerShape(9.dp)
                                    )
                                    .clickable { onSetAutoSosDelaySec(seconds) }
                                    .padding(vertical = 9.dp)
                                    .testTag("auto_sos_delay_${seconds}s"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${seconds}s",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) CrimsonAlarm else InkSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Sensitivity Presets Card
        item {
            SettingsCard(
                title = "DETECTION SENSITIVITY PRESET",
                subtitle = "Calibrates EAR, MAR, Head Pose thresholds & hold windows"
            ) {
                SensitivityPreset.entries.forEach { preset ->
                    val selected = settings.sensitivityPreset == preset
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (selected) CyanTelemetryDim.copy(alpha = 0.6f) else TelemetrySurface)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) CyanTelemetry else HairlineBorder,
                                shape = RoundedCornerShape(11.dp)
                            )
                            .clickable { onSetSensitivityPreset(preset) }
                            .padding(12.dp)
                            .testTag("preset_${preset.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preset.displayName + if (preset == SensitivityPreset.STANDARD) " (Default)" else "",
                                style = MaterialTheme.typography.titleSmall,
                                color = if (selected) CyanTelemetry else InkPrimary
                            )
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = if (selected) CyanTelemetry else InkMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "EAR <%.2f (%.1fs) · MAR >%.2f (%.1fs) · Y/P/R %.0f°/%.0f°/%.0f° (%.1fs)",
                                preset.earThreshold,
                                preset.earDurationMs / 1000f,
                                preset.marThreshold,
                                preset.marDurationMs / 1000f,
                                preset.yawThresholdDeg,
                                preset.pitchThresholdDeg,
                                preset.rollThresholdDeg,
                                preset.headPoseDurationMs / 1000f
                            ),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.sp,
                            color = if (selected) InkPrimary else InkMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TripLogTabContent(
    trips: List<TripLogEntity>,
    recentEvents: List<WarningEventEntity>,
    onStartFreshTrip: () -> Unit,
    onClearTripHistory: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("MMM dd, yyyy · HH:mm", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val totalWarnings = remember(trips) { trips.sumOf { it.totalWarnings } }
    val totalAlarms = remember(trips) { trips.sumOf { it.alarmsTriggered } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SummaryStatTile("TRIPS", "${trips.size}", CyanTelemetry, Modifier.weight(1f))
                SummaryStatTile("WARNINGS", "$totalWarnings", AmberWarning, Modifier.weight(1f))
                SummaryStatTile("ALARMS", "$totalAlarms", CrimsonAlarm, Modifier.weight(1f))
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onStartFreshTrip,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldNormal,
                        contentColor = AmoledBlack
                    )
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Trip", style = MaterialTheme.typography.labelLarge)
                }
                OutlinedButton(
                    onClick = onClearTripHistory,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = CrimsonAlarm,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear Logs", color = CrimsonAlarm, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (trips.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CockpitObsidian)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = InkMuted,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("No trips recorded yet", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
                    Text(
                        "Driving sessions and drowsiness events are logged automatically in local SQLite storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }
        } else {
            items(trips, key = { it.id }) { trip ->
                val tripEvents = remember(recentEvents, trip.id) {
                    recentEvents.filter { it.tripId == trip.id }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(CockpitObsidian)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = dateFmt.format(Date(trip.startTimeMs)),
                                style = MaterialTheme.typography.titleSmall,
                                color = InkPrimary
                            )
                            Text(
                                text = "Duration ${formatTripDuration(trip.durationSec)} · ${trip.presetUsed} Preset",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp,
                                color = InkSecondary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EventCountPill(
                                label = "${trip.totalWarnings}W",
                                color = if (trip.totalWarnings > 0) AmberWarning else EmeraldNormal,
                                bg = if (trip.totalWarnings > 0) AmberWarningDim else EmeraldNormalDim
                            )
                            EventCountPill(
                                label = "${trip.alarmsTriggered}A",
                                color = if (trip.alarmsTriggered > 0) CrimsonAlarm else InkMuted,
                                bg = if (trip.alarmsTriggered > 0) CrimsonAlarmDim else TelemetrySurface
                            )
                        }
                    }

                    if (tripEvents.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(TelemetrySurface)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            tripEvents.take(5).forEach { ev ->
                                val isAlarm = ev.resultingState == "ALARM"
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isAlarm) {
                                                Icons.Rounded.NotificationsActive
                                            } else {
                                                Icons.Rounded.Warning
                                            },
                                            contentDescription = null,
                                            tint = if (isAlarm) CrimsonAlarm else AmberWarning,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "${timeFmt.format(Date(ev.timestampMs))} · ${ev.reason}",
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 10.sp,
                                            color = InkPrimary
                                        )
                                    }
                                    Text(
                                        text = String.format(Locale.US, "E:%.2f M:%.2f", ev.ear, ev.mar),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 9.sp,
                                        color = InkMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    subtitle: String,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(CockpitObsidian)
            .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldNormal
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
            }
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun SummaryStatTile(
    label: String,
    value: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(CockpitObsidian)
            .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 9.sp,
            color = InkMuted
        )
    }
}

@Composable
private fun EventCountPill(
    label: String,
    color: androidx.compose.ui.graphics.Color,
    bg: androidx.compose.ui.graphics.Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun AddEmergencyContactDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("+91 ") }
    var makePrimary by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CockpitObsidian,
        title = { Text("Add Emergency Contact", style = MaterialTheme.typography.titleMedium, color = InkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Contact Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone (+CountryCode...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Set as Primary SOS Contact", style = MaterialTheme.typography.bodyMedium, color = InkSecondary)
                    Switch(checked = makePrimary, onCheckedChange = { makePrimary = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (phone.filter { it.isDigit() }.length >= 7) {
                        onSave(name, phone, makePrimary)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldNormal, contentColor = AmoledBlack)
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = InkSecondary)
            }
        }
    )
}

private fun formatTripDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else -> "${s}s"
    }
}
