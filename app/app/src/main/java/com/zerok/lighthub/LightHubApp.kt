package com.zerok.lighthub

import android.app.Application
import com.zerok.lighthub.ble.ConsoleRelay
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.data.places.PlaceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class LightHubApp : Application() {
    val watchRelay by lazy { com.zerok.lighthub.watch.WatchRelay(this) }
    val repository: DeviceRepository by lazy { DeviceRepository(this) }
    val home: HomeRepository by lazy { HomeRepository(this) }
    val places: PlaceRepository by lazy { PlaceRepository(this) }

    /** Lives as long as the process; for work that must outlive a screen. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    val consoleRelay by lazy { ConsoleRelay(this, repository, appScope) }

    override fun onCreate() {
        super.onCreate()
        LightSessionService.follow(this, repository.drivers, appScope)
    }
}
