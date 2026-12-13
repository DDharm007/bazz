package com.example

import android.app.Application
import com.example.audio.EqualizerEngine
import com.example.audio.SoundManager
import com.example.core.database.BazzDatabase
import com.example.core.database.BazzPreferences
import com.example.core.notifications.BazzNotificationHelper
import com.example.deviceengine.DeviceDiscovery
import com.example.deviceengine.DeviceManager
import com.example.deviceengine.DeviceRepository
import com.example.locator.BleRadar
import com.example.locator.CompassEngine
import com.example.locator.HeadTrackingEngine
import com.example.locator.LastKnownLocationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class BazzApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var database: BazzDatabase
        private set
    lateinit var preferences: BazzPreferences
        private set
    lateinit var repository: DeviceRepository
        private set
    lateinit var locationProvider: LastKnownLocationProvider
        private set
    lateinit var deviceDiscovery: DeviceDiscovery
        private set
    lateinit var deviceManager: DeviceManager
        private set
    lateinit var bleRadar: BleRadar
        private set
    lateinit var compassEngine: CompassEngine
        private set
    lateinit var headTrackingEngine: HeadTrackingEngine
        private set
    lateinit var equalizerEngine: EqualizerEngine
        private set
    lateinit var soundManager: SoundManager
        private set

    override fun onCreate() {
        super.onCreate()
        BazzNotificationHelper.createChannels(this)
        database = BazzDatabase.getInstance(this)
        preferences = BazzPreferences(this)
        repository = DeviceRepository(database)
        locationProvider = LastKnownLocationProvider(this)
        deviceDiscovery = DeviceDiscovery(this)
        deviceManager = DeviceManager(
            context = this,
            repository = repository,
            preferences = preferences,
            locationProvider = locationProvider,
            scope = appScope
        )
        bleRadar = BleRadar(
            context = this,
            onBatteryAdvDetected = { addr, name, fe2c, mfg ->
                deviceManager.onBleAdvertisementTelemetry(addr, name, fe2c, mfg)
            }
        )
        compassEngine = CompassEngine(this)
        deviceManager.onLiveGattRssi = { addr, name, rssi ->
            bleRadar.pushConnectedGattRssi(addr, name, rssi)
            bleRadar.state.value.activeReading?.let { reading ->
                compassEngine.recordRssiAtCurrentHeading(reading.filteredRssi, reading.sourceLabel)
            }
        }
        deviceManager.onConnectedAddressesChanged = { connectedAddrs ->
            deviceDiscovery.updateConnectedAddresses(connectedAddrs)
        }
        headTrackingEngine = HeadTrackingEngine(this)
        equalizerEngine = EqualizerEngine()
        soundManager = SoundManager(appScope)
    }
}
