package com.zerok.lighthub

import android.app.Application
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.data.HomeRepository

class LightHubApp : Application() {
    val repository: DeviceRepository by lazy { DeviceRepository(this) }
    val home: HomeRepository by lazy { HomeRepository(this) }
}
