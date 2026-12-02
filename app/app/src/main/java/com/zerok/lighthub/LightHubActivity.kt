package com.zerok.lighthub

import android.app.UiModeManager
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.toArgb
import com.zerok.lighthub.ble.BlePermissions
import com.zerok.lighthub.core.model.withLydModel
import com.zerok.lighthub.data.DeviceRepository
import com.zerok.lighthub.data.HomeRepository
import com.zerok.lighthub.data.places.PlaceRepository
import com.zerok.lighthub.driver.sjty.SjtyDriver
import com.zerok.lighthub.ui.ControlScreen
import com.zerok.lighthub.ui.HomeScreen
import com.zerok.lighthub.ui.theme.AppearanceMode
import com.zerok.lighthub.ui.theme.AppBackground
import com.zerok.lighthub.ui.theme.BackdropScrim
import com.zerok.lighthub.ui.theme.LightHubTheme
import com.zerok.lighthub.ui.theme.LocalBackdrop
import com.zerok.lighthub.ui.theme.Wallpaper
import com.zerok.lighthub.ui.theme.WallpaperDrawable
import com.zerok.lighthub.ui.theme.GlassStyle
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.runtime.CompositionLocalProvider
import com.zerok.lighthub.ui.theme.PushHost
import com.zerok.lighthub.ui.theme.pageFill

class LightHubActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    private val appearancePreferences by lazy { getSharedPreferences("appearance", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialMode = AppearanceMode.fromPreference(appearancePreferences.getString("mode", null))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !appearancePreferences.getBoolean("usesInAppColors", false)
        ) {
            // Clear the per-app override saved by older builds so system mode follows the device.
            val reset = runCatching {
                getSystemService(UiModeManager::class.java)?.setApplicationNightMode(UiModeManager.MODE_NIGHT_AUTO)
            }
            if (reset.isSuccess) appearancePreferences.edit().putBoolean("usesInAppColors", true).apply()
        }
        // Notifications only show the "lights connected" banner of LightSessionService; asked with Bluetooth to avoid a second prompt.
        val notify = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) listOf(android.Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        val missing = (BlePermissions.required().toList() + notify).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        val repository = (application as LightHubApp).repository
        val home = (application as LightHubApp).home
        val places = (application as LightHubApp).places
        intent.getStringExtra("sjtyMac")?.let { mac ->
            repository.drivers.value.filterIsInstance<SjtyDriver>().firstOrNull()?.apply {
                debugMac = mac
                debugWriteUuid = intent.getStringExtra("sjtyWrite")
                debugNotifyUuid = intent.getStringExtra("sjtyNotify")
            }
        }
        // Back on the home screen keeps the app (and its light connections) alive in the background
        // instead of finishing it. Compose BackHandlers are registered later, so they take priority.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContent {
            var mode by remember { mutableStateOf(initialMode) }
            val dark = mode.isDark(isSystemInDarkTheme())
            LightHubTheme(dark = dark) {
                val background = MaterialTheme.colorScheme.background.toArgb()
                val bars = remember(dark, background) {
                    if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, background)
                }
                LaunchedEffect(bars) {
                    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                    window.setBackgroundDrawable(ColorDrawable(background))
                }
                LaunchedEffect(Unit) {
                    GlassStyle.load(applicationContext)
                    Wallpaper.load(applicationContext)
                }
                // Repaint the window with the picture as soon as it is known, so resume/show shows it at once.
                val wallpaper = Wallpaper.current
                LaunchedEffect(wallpaper, background) {
                    val scrim = android.graphics.Color.argb(
                        (BackdropScrim * 255).toInt(),
                        android.graphics.Color.red(background),
                        android.graphics.Color.green(background),
                        android.graphics.Color.blue(background),
                    )
                    window.setBackgroundDrawable(
                        wallpaper?.let { WallpaperDrawable(it.photo.asAndroidBitmap(), scrim) }
                            ?: ColorDrawable(background),
                    )
                }
                CompositionLocalProvider(LocalBackdrop provides Wallpaper.current) {
                    AppBackground {
                        LightHubAppUi(repository, home, places, mode) { next ->
                            appearancePreferences.edit().putString("mode", next.name).apply()
                            mode = next
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Retry the keep-alive service if Android refused to start it while the app was in the background.
        LightSessionService.sync(this)
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        val mode = AppearanceMode.fromPreference(appearancePreferences.getString("mode", null))
        // Disabling the alias that launched a visible task can send the user back to the launcher.
        runCatching { mode.updateLauncherIcon(applicationContext) }
    }
}

@Composable
private fun LightHubAppUi(
    repository: DeviceRepository,
    home: HomeRepository,
    places: PlaceRepository,
    appearance: AppearanceMode,
    onAppearanceChange: (AppearanceMode) -> Unit,
) {
    val drivers by repository.drivers.collectAsState()
    // 按 id 追踪而不是持有 driver 实例：切换型号会重建该设备的 driver，
    // 这样控制页能自动拿到新能力（页签 / 色温范围），不会停留在旧对象上。
    var selectedId by remember { mutableStateOf<String?>(null) }

    // Keyed by id, so a driver rebuilt for a model change swaps in place without replaying the transition.
    val shownDriver = selectedId?.let { id -> drivers.firstOrNull { it.device.id == id } }
    Box(Modifier.fillMaxSize()) {
        // Keep the home composed while a device page is open: popping back reveals it at once instead of
        // rebuilding the list. It is not drawn while covered, so the retained page costs no GPU time.
        Box(
            Modifier.fillMaxSize().drawWithContent {
                if (shownDriver == null) drawContent()
            },
        ) {
            HomeScreen(
                drivers = drivers,
                home = home,
                places = places,
                appearance = appearance,
                onAppearanceChange = onAppearanceChange,
                onOpen = { selectedId = it.device.id },
                onAddDevice = repository::addDevice,
                onRemoveDevice = { device ->
                    repository.removeDevice(device.id)
                    home.purgeDevice(device.id)
                },
                onRenameDevice = { device, name -> repository.renameDevice(device.id, name) },
                onReorderDevices = repository::reorderDevices,
            )
        }
        // Keyed by id, so a driver rebuilt for a model change swaps in place without replaying the transition.
        PushHost(
            target = shownDriver,
            isForward = { _, to -> to != null },
            label = "control",
            // The control page carries its own pageFill wrapper; no host background so the retained
            // home stays visible during the pop instead of being culled.
            pageBackground = { false },
        ) { driver ->
            if (driver != null) {
                BackHandler { selectedId = null }
                Box(
                    Modifier
                        .fillMaxSize()
                        .pageFill()
                        // The home stays alive underneath; consume taps that no control handled.
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {},
                ) {
                    ControlScreen(
                        driver = driver,
                        onBack = { selectedId = null },
                        onChangeModel = { product ->
                            repository.updateDevice(driver.device.id) { it.withLydModel(product) }
                        },
                    )
                }
            }
        }
    }
}
