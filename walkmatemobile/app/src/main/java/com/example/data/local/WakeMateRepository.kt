package com.example.data.local

import com.example.domain.model.ArduinoConnectionType
import com.example.domain.model.SensitivityPreset
import com.example.domain.model.WakeMateSettings
import kotlinx.coroutines.flow.Flow

class WakeMateRepository(
    private val tripLogDao: TripLogDao,
    private val emergencyContactDao: EmergencyContactDao,
    private val settingsStore: SettingsStore
) {
    val trips: Flow<List<TripLogEntity>> = tripLogDao.observeAllTrips()
    val recentWarningEvents: Flow<List<WarningEventEntity>> = tripLogDao.observeRecentWarningEvents()
    val contacts: Flow<List<EmergencyContactEntity>> = emergencyContactDao.observeContacts()
    val settings: Flow<WakeMateSettings> = settingsStore.settingsFlow

    suspend fun ensureDefaultContactSeeded() {
        if (emergencyContactDao.countContacts() == 0) {
            emergencyContactDao.insertContact(
                EmergencyContactEntity(
                    name = "Primary SOS Contact",
                    phoneNumber = WakeMateDatabase.DEFAULT_SOS_NUMBER,
                    isPrimary = true
                )
            )
        }
    }

    suspend fun startTrip(startTimeMs: Long, preset: SensitivityPreset): Long {
        return tripLogDao.insertTrip(
            TripLogEntity(
                startTimeMs = startTimeMs,
                endTimeMs = startTimeMs,
                durationSec = 0,
                totalWarnings = 0,
                alarmsTriggered = 0,
                presetUsed = preset.displayName
            )
        )
    }

    suspend fun updateTripProgress(
        tripId: Long,
        startTimeMs: Long,
        nowMs: Long,
        totalWarnings: Int,
        alarmsTriggered: Int,
        preset: SensitivityPreset
    ) {
        val duration = ((nowMs - startTimeMs) / 1000L).coerceAtLeast(0L)
        tripLogDao.updateTrip(
            TripLogEntity(
                id = tripId,
                startTimeMs = startTimeMs,
                endTimeMs = nowMs,
                durationSec = duration,
                totalWarnings = totalWarnings,
                alarmsTriggered = alarmsTriggered,
                presetUsed = preset.displayName
            )
        )
    }

    suspend fun recordWarningEvent(event: WarningEventEntity) {
        tripLogDao.insertWarningEvent(event)
    }

    suspend fun clearAllTrips() {
        tripLogDao.clearAllTrips()
    }

    suspend fun addContact(name: String, phoneNumber: String, makePrimary: Boolean) {
        if (makePrimary) {
            emergencyContactDao.clearPrimaryFlags()
        }
        emergencyContactDao.insertContact(
            EmergencyContactEntity(
                name = name.trim().ifEmpty { "Emergency Contact" },
                phoneNumber = phoneNumber.trim(),
                isPrimary = makePrimary
            )
        )
    }

    suspend fun updateContact(contact: EmergencyContactEntity) {
        if (contact.isPrimary) {
            emergencyContactDao.clearPrimaryFlags()
        }
        emergencyContactDao.updateContact(contact)
    }

    suspend fun setPrimaryContact(id: Long) {
        emergencyContactDao.clearPrimaryFlags()
        emergencyContactDao.setPrimaryById(id)
    }

    suspend fun deleteContact(contact: EmergencyContactEntity) {
        emergencyContactDao.deleteContact(contact)
        ensureDefaultContactSeeded()
    }

    suspend fun setAutoSosEnabled(enabled: Boolean) = settingsStore.setAutoSosEnabled(enabled)
    suspend fun setAutoSosDelaySec(seconds: Int) = settingsStore.setAutoSosDelaySec(seconds)
    suspend fun setSensitivityPreset(preset: SensitivityPreset) = settingsStore.setSensitivityPreset(preset)
    suspend fun saveLastArduinoDevice(type: ArduinoConnectionType, address: String, name: String) =
        settingsStore.saveLastArduinoDevice(type, address, name)
}
