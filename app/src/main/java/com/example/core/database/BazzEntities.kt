package com.example.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "saved_devices")
data class SavedDeviceEntity(
    @PrimaryKey val address: String,
    val name: String,
    val manufacturer: String,
    val modelType: String, // ONEPLUS_NORD_BUDS_3R, OPPO_ENCO_AIR5, GENERIC
    val firmwareVersion: String?,
    val lastConnectedAt: Long,
    val lastLeftBattery: Int? = null,
    val lastRightBattery: Int? = null,
    val lastCaseBattery: Int? = null,
    val lastLatitude: Double? = null,
    val lastLongitude: Double? = null,
    val lastLocationAccuracyMeters: Float? = null,
    val lastLocationTimestamp: Long? = null
)

@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceAddress: String?,
    val deviceName: String,
    val eventType: String, // CONNECTED, DISCONNECTED, LOCATION_SAVED, FIND_SESSION, BATTERY, DEVICE_CHANGE
    val title: String,
    val detail: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "custom_eq_presets")
data class CustomEqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val bandGainsCsv: String, // 10 comma-separated floats in dB (-12f..+12f)
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "touch_configs")
data class TouchConfigEntity(
    @PrimaryKey val deviceAddress: String,
    val leftSingleTap: String,
    val leftDoubleTap: String,
    val leftTripleTap: String,
    val leftLongPress: String,
    val rightSingleTap: String,
    val rightDoubleTap: String,
    val rightTripleTap: String,
    val rightLongPress: String,
    val hardwareAcknowledged: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)
