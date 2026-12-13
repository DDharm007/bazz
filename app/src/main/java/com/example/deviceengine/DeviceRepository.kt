package com.example.deviceengine

import com.example.core.database.ActivityLogEntity
import com.example.core.database.BazzDatabase
import com.example.core.database.CustomEqPresetEntity
import com.example.core.database.SavedDeviceEntity
import com.example.core.database.TouchConfigEntity
import kotlinx.coroutines.flow.Flow

class DeviceRepository(private val database: BazzDatabase) {
    val savedDevices: Flow<List<SavedDeviceEntity>> = database.savedDeviceDao().observeAll()
    val activityLogs: Flow<List<ActivityLogEntity>> = database.activityLogDao().observeAll()
    val customEqPresets: Flow<List<CustomEqPresetEntity>> = database.eqPresetDao().observeAll()

    fun observeTouchConfig(address: String): Flow<TouchConfigEntity?> =
        database.touchConfigDao().observeForDevice(address)

    suspend fun getSavedDevice(address: String): SavedDeviceEntity? =
        database.savedDeviceDao().getByAddress(address)

    suspend fun upsertDevice(entity: SavedDeviceEntity) =
        database.savedDeviceDao().upsert(entity)

    suspend fun forgetDevice(address: String) =
        database.savedDeviceDao().deleteByAddress(address)

    suspend fun logActivity(
        deviceAddress: String?,
        deviceName: String,
        eventType: String,
        title: String,
        detail: String
    ) {
        database.activityLogDao().insert(
            ActivityLogEntity(
                deviceAddress = deviceAddress,
                deviceName = deviceName,
                eventType = eventType,
                title = title,
                detail = detail,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteActivityLog(id: Long) = database.activityLogDao().deleteById(id)

    suspend fun clearAllHistory() {
        database.activityLogDao().clearAll()
    }

    suspend fun clearAllLocalData() {
        database.activityLogDao().clearAll()
        database.savedDeviceDao().clearAll()
    }

    suspend fun saveCustomPreset(name: String, gainsCsv: String): Long =
        database.eqPresetDao().upsert(CustomEqPresetEntity(name = name, bandGainsCsv = gainsCsv))

    suspend fun renameCustomPreset(id: Long, newName: String) =
        database.eqPresetDao().rename(id, newName)

    suspend fun deleteCustomPreset(id: Long) =
        database.eqPresetDao().deleteById(id)

    suspend fun saveTouchConfig(config: TouchConfigEntity) =
        database.touchConfigDao().upsert(config)
}
