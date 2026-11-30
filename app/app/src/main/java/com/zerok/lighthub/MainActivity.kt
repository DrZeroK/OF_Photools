package com.zerok.lighthub

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.zerok.lighthub.ble.BlePermissions
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.driver.sjty.SjtyDriver
import com.zerok.lighthub.ui.ControlScreen
import com.zerok.lighthub.ui.HomeScreen
import com.zerok.lighthub.ui.theme.GlassBackground
import com.zerok.lighthub.ui.theme.LightHubTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (!BlePermissions.allGranted(this)) permissionLauncher.launch(BlePermissions.required())
        val repository = (application as LightHubApp).repository
        val home = (application as LightHubApp).home
        intent.getStringExtra("sjtyMac")?.let { mac ->
            repository.drivers.value.filterIsInstance<SjtyDriver>().firstOrNull()?.apply {
                debugMac = mac
                debugWriteUuid = intent.getStringExtra("sjtyWrite")
                debugNotifyUuid = intent.getStringExtra("sjtyNotify")
            }
        }
        setContent {
            LightHubTheme {
                GlassBackground { LightHubAppUi(repository, home) }
            }
        }
    }
}

@Composable
private fun LightHubAppUi(repository: DeviceRepository, home: HomeRepository) {
    val drivers by repository.drivers.collectAsState()
    var selected by remember { mutableStateOf<LightDriver?>(null) }

    val driver = selected
    if (driver == null) {
        HomeScreen(
            drivers = drivers,
            home = home,
            onOpen = { selected = it },
            onAddDevice = repository::addDevice,
            onRemoveDevice = { device ->
                repository.removeDevice(device.id)
                home.purgeDevice(device.id)
            },
        )
    } else {
        ControlScreen(driver, onBack = { selected = null })
    }
}
