package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.ArduinoConnectionType
import com.example.domain.model.SensitivityPreset
import com.example.domain.model.WakeMateSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.wakeMateDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "wakemate_settings"
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val AUTO_SOS_ENABLED = booleanPreferencesKey("auto_sos_enabled")
        val AUTO_SOS_DELAY_SEC = intPreferencesKey("auto_sos_delay_sec")
        val SENSITIVITY_PRESET = stringPreferencesKey("sensitivity_preset")
        val LAST_ARDUINO_TYPE = stringPreferencesKey("last_arduino_type")
        val LAST_ARDUINO_ADDRESS = stringPreferencesKey("last_arduino_address")
        val LAST_ARDUINO_NAME = stringPreferencesKey("last_arduino_name")
    }

    val settingsFlow: Flow<WakeMateSettings> = context.wakeMateDataStore.data.map { prefs ->
        val rawType = prefs[Keys.LAST_ARDUINO_TYPE]
        val arduinoType = ArduinoConnectionType.entries.firstOrNull { it.name == rawType }
            ?: ArduinoConnectionType.DISCONNECTED

        WakeMateSettings(
            autoSosEnabled = prefs[Keys.AUTO_SOS_ENABLED] ?: true,
            autoSosDelaySec = prefs[Keys.AUTO_SOS_DELAY_SEC] ?: 15,
            sensitivityPreset = SensitivityPreset.fromName(prefs[Keys.SENSITIVITY_PRESET]),
            lastArduinoType = arduinoType,
            lastArduinoAddress = prefs[Keys.LAST_ARDUINO_ADDRESS] ?: "",
            lastArduinoName = prefs[Keys.LAST_ARDUINO_NAME] ?: ""
        )
    }

    suspend fun setAutoSosEnabled(enabled: Boolean) {
        context.wakeMateDataStore.edit { it[Keys.AUTO_SOS_ENABLED] = enabled }
    }

    suspend fun setAutoSosDelaySec(seconds: Int) {
        context.wakeMateDataStore.edit { it[Keys.AUTO_SOS_DELAY_SEC] = seconds.coerceIn(5, 60) }
    }

    suspend fun setSensitivityPreset(preset: SensitivityPreset) {
        context.wakeMateDataStore.edit { it[Keys.SENSITIVITY_PRESET] = preset.name }
    }

    suspend fun saveLastArduinoDevice(type: ArduinoConnectionType, address: String, name: String) {
        context.wakeMateDataStore.edit {
            it[Keys.LAST_ARDUINO_TYPE] = type.name
            it[Keys.LAST_ARDUINO_ADDRESS] = address
            it[Keys.LAST_ARDUINO_NAME] = name
        }
    }
}
