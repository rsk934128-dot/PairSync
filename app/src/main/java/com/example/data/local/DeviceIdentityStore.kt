package com.example.data.local

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.DeviceIdentity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.deviceIdentityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pair_sync_identity"
)

class DeviceIdentityStore(private val context: Context) {

    private val appContext = context.applicationContext

    private object Keys {
        val DEVICE_ID = stringPreferencesKey("anonymous_device_id")
        val DEVICE_NAME = stringPreferencesKey("device_alias_name")
    }

    val identityFlow: Flow<DeviceIdentity> = appContext.deviceIdentityDataStore.data.map { prefs ->
        val id = prefs[Keys.DEVICE_ID].orEmpty()
        val name = prefs[Keys.DEVICE_NAME] ?: defaultDeviceLabel()
        DeviceIdentity(deviceId = id, deviceName = name)
    }

    suspend fun ensureDeviceIdentity(): DeviceIdentity {
        val current = appContext.deviceIdentityDataStore.data.first()
        val existingId = current[Keys.DEVICE_ID]
        val existingName = current[Keys.DEVICE_NAME]
        if (!existingId.isNullOrBlank() && !existingName.isNullOrBlank()) {
            return DeviceIdentity(deviceId = existingId, deviceName = existingName)
        }
        val newId = existingId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val newName = existingName?.takeIf { it.isNotBlank() } ?: defaultDeviceLabel()
        appContext.deviceIdentityDataStore.edit { prefs ->
            prefs[Keys.DEVICE_ID] = newId
            prefs[Keys.DEVICE_NAME] = newName
        }
        return DeviceIdentity(deviceId = newId, deviceName = newName)
    }

    suspend fun regenerateDeviceId(): DeviceIdentity {
        val newId = UUID.randomUUID().toString()
        var finalName = defaultDeviceLabel()
        appContext.deviceIdentityDataStore.edit { prefs ->
            prefs[Keys.DEVICE_ID] = newId
            finalName = prefs[Keys.DEVICE_NAME] ?: finalName
            prefs[Keys.DEVICE_NAME] = finalName
        }
        return DeviceIdentity(deviceId = newId, deviceName = finalName)
    }

    suspend fun updateDeviceName(name: String) {
        val sanitized = name.trim().take(60).ifBlank { defaultDeviceLabel() }
        appContext.deviceIdentityDataStore.edit { prefs ->
            prefs[Keys.DEVICE_NAME] = sanitized
        }
    }

    private fun defaultDeviceLabel(): String {
        val model = Build.MODEL?.trim().orEmpty()
        return if (model.isNotBlank()) model.take(40) else "Android Terminal"
    }
}
