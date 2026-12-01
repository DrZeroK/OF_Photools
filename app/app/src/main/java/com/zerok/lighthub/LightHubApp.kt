package com.zerok.lighthub

import android.app.Application
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.data.places.PlaceRepository

class LightHubApp : Application() {
    val repository: DeviceRepository by lazy { DeviceRepository(this) }
    val home: HomeRepository by lazy { HomeRepository(this) }
    val places: PlaceRepository by lazy { PlaceRepository(this) }
}
