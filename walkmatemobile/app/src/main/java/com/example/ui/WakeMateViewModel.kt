package com.example.ui

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.alerts.AlertFeedbackManager
import com.example.alerts.SosDispatcher
import com.example.data.local.EmergencyContactEntity
import com.example.data.local.SettingsStore
import com.example.data.local.TripLogEntity
import com.example.data.local.WakeMateDatabase
import com.example.data.local.WakeMateRepository
import com.example.data.local.WarningEventEntity
import com.example.data.remote.OverpassPullOverService
import com.example.domain.engine.DrowsinessStateMachine
import com.example.domain.model.AlertReason
import com.example.domain.model.ArduinoConnectionType
import com.example.domain.model.ArduinoStatus
import com.example.domain.model.DriverState
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.GeoPoint
import com.example.domain.model.HardwareDeviceItem
import com.example.domain.model.PullOverSpot
import com.example.domain.model.SensitivityPreset
import com.example.domain.model.SerialLogEntry
import com.example.domain.model.WakeMateSettings
import com.example.hardware.ArduinoLinkManager
import com.example.location.LiveLocationTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Immutable
data class DashboardUiState(
    val driverState: DriverState = DriverState.NORMAL,
    val warningCount: Int = 0,
    val activeReason: AlertReason = AlertReason.NONE,
    val telemetry: FaceTelemetry = FaceTelemetry(),
    val earProgress: Float = 0f,
    val marProgress: Float = 0f,
    val headPoseProgress: Float = 0f,
    val currentLocation: GeoPoint? = null,
    val pullOverSpots: List<PullOverSpot> = emptyList(),
    val selectedSpotId: String? = null,
    val isLoadingPullOvers: Boolean = false,
    val pullOverStatusMessage: String = "Acquiring GPS fix...",
    val isMapExpanded: Boolean = false,
    val autoSosCountdownSec: Int? = null,
    val showSosSheet: Boolean = false,
    val showArduinoSheet: Boolean = false,
    val activeTripStartMs: Long = System.currentTimeMillis(),
    val activeTripDurationSec: Long = 0L,
    val activeTripTotalWarnings: Int = 0,
    val activeTripAlarms: Int = 0,
    val lastResetNotice: String? = null
)

sealed interface WakeMateUiEvent {
    data class LaunchAutoSos(val phoneNumber: String, val message: String) : WakeMateUiEvent
    data class ShowBannerToast(val message: String) : WakeMateUiEvent
}

class WakeMateViewModel(application: Application) : AndroidViewModel(application) {

    private val database = WakeMateDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    private val repository = WakeMateRepository(
        tripLogDao = database.tripLogDao(),
        emergencyContactDao = database.emergencyContactDao(),
        settingsStore = settingsStore
    )

    private val stateMachine = DrowsinessStateMachine()
    private val locationTracker = LiveLocationTracker(application)
    private val overpassService = OverpassPullOverService()
    private val alertFeedback = AlertFeedbackManager(application)

    private val arduinoLink = ArduinoLinkManager(
        context = application,
        onResetReceived = {
            viewModelScope.launch {
                acknowledgeAndReset(fromPhysicalArduino = true)
            }
        },
        onConnectedPersisted = { type, address, name ->
            viewModelScope.launch {
                repository.saveLastArduinoDevice(type, address, name)
            }
        }
    )

    val settings: StateFlow<WakeMateSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = WakeMateSettings()
    )

    val contacts: StateFlow<List<EmergencyContactEntity>> = repository.contacts.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val trips: StateFlow<List<TripLogEntity>> = repository.trips.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val recentWarningEvents: StateFlow<List<WarningEventEntity>> = repository.recentWarningEvents.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val arduinoStatus: StateFlow<ArduinoStatus> = arduinoLink.status
    val discoveredHardware: StateFlow<List<HardwareDeviceItem>> = arduinoLink.discoveredDevices
    val serialLogs: StateFlow<List<SerialLogEntry>> = arduinoLink.serialLogs
    val isScanningBle: StateFlow<Boolean> = arduinoLink.isScanning

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<WakeMateUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<WakeMateUiEvent> = _events.asSharedFlow()

    private var activeTripId: Long? = null
    private var lastOverpassQueryPoint: GeoPoint? = null
    private var autoSosJob: Job? = null
    private var tripTickerJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureDefaultContactSeeded()
            startNewTripSession()
        }

        // Sync sensitivity preset into state machine whenever settings change
        viewModelScope.launch {
            settings.collectLatest { s ->
                stateMachine.updatePreset(s.sensitivityPreset)
            }
        }

        // Observe live GPS updates & automatically query Overpass within 1 km
        viewModelScope.launch {
            locationTracker.currentLocation.collectLatest { point ->
                if (point != null) {
                    handleLocationUpdate(point)
                }
            }
        }

        // If live GPS takes >2.5s (e.g. indoors/emulator), still populate Overpass for the visible map center
        viewModelScope.launch {
            delay(2500L)
            if (_uiState.value.currentLocation == null && lastOverpassQueryPoint == null) {
                fetchPullOverSpotsFor(GeoPoint(lat = 12.9716, lng = 77.5946), awaitingGps = true)
            }
        }
    }

    fun startLocationTracking() {
        locationTracker.startTracking()
        locationTracker.requestImmediateFix()
    }

    fun hasLocationPermission(): Boolean = locationTracker.hasLocationPermission()

    fun hasBluetoothPermissions(): Boolean = arduinoLink.hasBluetoothPermissions()

    suspend fun attemptArduinoAutoConnect(): Boolean {
        val currentSettings = repository.settings.first()
        return arduinoLink.autoConnectLastDevice(
            lastType = currentSettings.lastArduinoType,
            lastAddress = currentSettings.lastArduinoAddress,
            lastName = currentSettings.lastArduinoName
        )
    }

    fun refreshHardwareDevices() = arduinoLink.refreshAvailableDevices()
    fun startBleScan() = arduinoLink.startBleScan()
    fun stopBleScan() = arduinoLink.stopBleScan()
    fun connectHardware(device: HardwareDeviceItem) = arduinoLink.connect(device)
    fun disconnectHardware() = arduinoLink.disconnect("Disconnected by user")
    fun sendTestArduinoCommand(command: String) = arduinoLink.sendCommand(command)

    fun setArduinoSheetVisible(visible: Boolean) {
        if (visible) arduinoLink.refreshAvailableDevices()
        _uiState.update { it.copy(showArduinoSheet = visible) }
    }

    fun setSosSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showSosSheet = visible) }
    }

    fun toggleMapExpanded() {
        _uiState.update { it.copy(isMapExpanded = !it.isMapExpanded) }
    }

    fun selectPullOverSpot(spotId: String) {
        _uiState.update { it.copy(selectedSpotId = spotId) }
    }

    fun refreshPullOverSpots(fallbackLat: Double = 12.9716, fallbackLng: Double = 77.5946) {
        locationTracker.requestImmediateFix()
        val loc = _uiState.value.currentLocation
        if (loc != null) {
            fetchPullOverSpotsFor(loc, awaitingGps = false)
        } else {
            fetchPullOverSpotsFor(GeoPoint(lat = fallbackLat, lng = fallbackLng), awaitingGps = true)
        }
    }

    fun onFaceTelemetry(telemetry: FaceTelemetry) {
        val now = System.currentTimeMillis()
        val result = stateMachine.evaluate(telemetry, now)

        // Dispatch Arduino serial protocol line whenever state transitions
        result.arduinoCommandToSend?.let { cmd ->
            arduinoLink.sendCommand(cmd)
        }

        // Handle newly triggered warning or alarm
        if (result.alarmJustTriggered) {
            alertFeedback.triggerAlarmFeedback(result.activeReason)
            startAutoSosCountdownIfEnabled()
            recordEventInTrip(telemetry, result.activeReason, DriverState.ALARM, isAlarm = true)
        } else if (result.newWarningTriggered) {
            alertFeedback.triggerWarningFeedback(result.activeReason, result.warningCount)
            recordEventInTrip(telemetry, result.activeReason, DriverState.WARNING, isAlarm = false)
        }

        _uiState.update { current ->
            current.copy(
                driverState = result.state,
                warningCount = result.warningCount,
                activeReason = result.activeReason,
                telemetry = telemetry,
                earProgress = result.earProgress,
                marProgress = result.marProgress,
                headPoseProgress = result.headPoseProgress
            )
        }
    }

    fun acknowledgeAndReset(fromPhysicalArduino: Boolean = false) {
        val result = stateMachine.acknowledgeAndReset()
        alertFeedback.stopAlarmFeedback()
        cancelAutoSosCountdown()
        result.arduinoCommandToSend?.let { cmd ->
            arduinoLink.sendCommand(cmd)
        }
        val notice = if (fromPhysicalArduino) {
            "Alarm cleared by Arduino Pin 2 RESET button"
        } else {
            "Warnings reset to 0 / 3 · NORMAL sent"
        }
        _uiState.update { current ->
            current.copy(
                driverState = result.state,
                warningCount = 0,
                activeReason = AlertReason.NONE,
                autoSosCountdownSec = null,
                lastResetNotice = notice
            )
        }
        _events.tryEmit(WakeMateUiEvent.ShowBannerToast(notice))
    }

    fun primarySosNumber(): String {
        return contacts.value.firstOrNull { it.isPrimary }?.phoneNumber
            ?: contacts.value.firstOrNull()?.phoneNumber
            ?: WakeMateDatabase.DEFAULT_SOS_NUMBER
    }

    fun buildCurrentSosMessage(): String {
        val s = _uiState.value
        val reportedState = if (s.driverState == DriverState.NORMAL) DriverState.ALARM else s.driverState
        return SosDispatcher.buildSosMessage(reportedState, s.currentLocation)
    }

    private fun startAutoSosCountdownIfEnabled() {
        val currentSettings = settings.value
        if (!currentSettings.autoSosEnabled) return
        autoSosJob?.cancel()
        autoSosJob = viewModelScope.launch {
            var remaining = currentSettings.autoSosDelaySec
            while (remaining > 0 && isActive) {
                _uiState.update { it.copy(autoSosCountdownSec = remaining) }
                delay(1000L)
                remaining--
            }
            if (isActive && stateMachine.currentState() == DriverState.ALARM) {
                _uiState.update { it.copy(autoSosCountdownSec = 0, showSosSheet = true) }
                val phone = primarySosNumber()
                val msg = buildCurrentSosMessage()
                _events.emit(WakeMateUiEvent.LaunchAutoSos(phone, msg))
            }
        }
    }

    private fun cancelAutoSosCountdown() {
        autoSosJob?.cancel()
        autoSosJob = null
        _uiState.update { it.copy(autoSosCountdownSec = null) }
    }

    private fun handleLocationUpdate(point: GeoPoint) {
        val updatedSpots = _uiState.value.pullOverSpots.map { spot ->
            spot.copy(
                distanceMeters = overpassService.haversineMeters(point.lat, point.lng, spot.lat, spot.lng)
            )
        }.sortedBy { it.distanceMeters }

        _uiState.update { current ->
            current.copy(
                currentLocation = point,
                pullOverSpots = updatedSpots
            )
        }

        val lastQuery = lastOverpassQueryPoint
        val movedFarEnough = lastQuery == null ||
            overpassService.haversineMeters(lastQuery.lat, lastQuery.lng, point.lat, point.lng) >= 150

        if (movedFarEnough && !_uiState.value.isLoadingPullOvers) {
            fetchPullOverSpotsFor(point, awaitingGps = false)
        }
    }

    private fun fetchPullOverSpotsFor(point: GeoPoint, awaitingGps: Boolean = false) {
        lastOverpassQueryPoint = point
        _uiState.update {
            it.copy(
                isLoadingPullOvers = true,
                pullOverStatusMessage = if (awaitingGps) {
                    "Scanning visible map area (acquiring GPS)..."
                } else {
                    "Scanning pull-over spots within 1 km..."
                }
            )
        }
        viewModelScope.launch {
            val result = overpassService.fetchPullOverSpots(point.lat, point.lng)
            result.onSuccess { spots ->
                _uiState.update { current ->
                    val preservedSelection = current.selectedSpotId
                        ?.takeIf { id -> spots.any { it.id == id } }
                        ?: spots.firstOrNull()?.id
                    val gpsPrefix = if (awaitingGps && current.currentLocation == null) "Map area · " else ""
                    current.copy(
                        pullOverSpots = spots,
                        selectedSpotId = preservedSelection,
                        isLoadingPullOvers = false,
                        pullOverStatusMessage = if (spots.isEmpty()) {
                            "${gpsPrefix}No tagged pull-over spots within 1 km"
                        } else {
                            "$gpsPrefix${spots.size} safe pull-over ${if (spots.size == 1) "spot" else "spots"} within 1 km"
                        }
                    )
                }
            }.onFailure {
                _uiState.update { current ->
                    current.copy(
                        isLoadingPullOvers = false,
                        pullOverStatusMessage = "Overpass unreachable — tap refresh to retry"
                    )
                }
            }
        }
    }

    fun startNewTripSession() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val preset = settings.value.sensitivityPreset
            val id = repository.startTrip(now, preset)
            activeTripId = id
            _uiState.update {
                it.copy(
                    activeTripStartMs = now,
                    activeTripDurationSec = 0L,
                    activeTripTotalWarnings = 0,
                    activeTripAlarms = 0
                )
            }
            tripTickerJob?.cancel()
            tripTickerJob = viewModelScope.launch {
                while (isActive) {
                    delay(5000L)
                    val tickNow = System.currentTimeMillis()
                    val current = _uiState.value
                    val dur = ((tickNow - current.activeTripStartMs) / 1000L).coerceAtLeast(0L)
                    _uiState.update { it.copy(activeTripDurationSec = dur) }
                    activeTripId?.let { tid ->
                        repository.updateTripProgress(
                            tripId = tid,
                            startTimeMs = current.activeTripStartMs,
                            nowMs = tickNow,
                            totalWarnings = current.activeTripTotalWarnings,
                            alarmsTriggered = current.activeTripAlarms,
                            preset = settings.value.sensitivityPreset
                        )
                    }
                }
            }
        }
    }

    private fun recordEventInTrip(
        telemetry: FaceTelemetry,
        reason: AlertReason,
        resultingState: DriverState,
        isAlarm: Boolean
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val tid = activeTripId ?: repository.startTrip(now, settings.value.sensitivityPreset)
                .also { activeTripId = it }

            val newTotalWarnings = _uiState.value.activeTripTotalWarnings + 1
            val newAlarms = _uiState.value.activeTripAlarms + if (isAlarm) 1 else 0
            _uiState.update {
                it.copy(
                    activeTripTotalWarnings = newTotalWarnings,
                    activeTripAlarms = newAlarms
                )
            }

            repository.recordWarningEvent(
                WarningEventEntity(
                    tripId = tid,
                    timestampMs = now,
                    reason = reason.title.ifBlank { "Fatigue Threshold Breached" },
                    ear = telemetry.ear,
                    mar = telemetry.mar,
                    yaw = telemetry.yaw,
                    pitch = telemetry.pitch,
                    roll = telemetry.roll,
                    resultingState = resultingState.wireProtocol
                )
            )

            repository.updateTripProgress(
                tripId = tid,
                startTimeMs = _uiState.value.activeTripStartMs,
                nowMs = now,
                totalWarnings = newTotalWarnings,
                alarmsTriggered = newAlarms,
                preset = settings.value.sensitivityPreset
            )
        }
    }

    // Settings & Contact CRUD actions
    fun setAutoSosEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoSosEnabled(enabled) }
    }

    fun setAutoSosDelaySec(seconds: Int) {
        viewModelScope.launch { repository.setAutoSosDelaySec(seconds) }
    }

    fun setSensitivityPreset(preset: SensitivityPreset) {
        viewModelScope.launch { repository.setSensitivityPreset(preset) }
    }

    fun addEmergencyContact(name: String, phone: String, isPrimary: Boolean) {
        viewModelScope.launch { repository.addContact(name, phone, isPrimary) }
    }

    fun updateEmergencyContact(contact: EmergencyContactEntity) {
        viewModelScope.launch { repository.updateContact(contact) }
    }

    fun setPrimaryContact(id: Long) {
        viewModelScope.launch { repository.setPrimaryContact(id) }
    }

    fun deleteEmergencyContact(contact: EmergencyContactEntity) {
        viewModelScope.launch { repository.deleteContact(contact) }
    }

    fun clearTripHistory() {
        viewModelScope.launch {
            repository.clearAllTrips()
            startNewTripSession()
        }
    }

    override fun onCleared() {
        super.onCleared()
        tripTickerJob?.cancel()
        autoSosJob?.cancel()
        locationTracker.stopTracking()
        arduinoLink.release()
        alertFeedback.release()
    }
}
