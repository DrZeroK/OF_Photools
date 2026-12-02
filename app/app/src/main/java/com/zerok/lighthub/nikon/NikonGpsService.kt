package com.zerok.lighthub.nikon

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.zerok.lighthub.R
import com.zerok.lighthub.ble.GattSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

internal data class NikonGpsStatus(
    val message: String = "使用手机 GPS 为尼康照片记录拍摄位置。",
    val candidates: List<NikonCandidate> = emptyList(),
    val active: Boolean = false,
)

class NikonGpsService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val connection by lazy { NikonConnection(this) }
    private var task: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == STOP) {
            task?.cancel()
            _status.value = NikonGpsStatus(message = "定位同步已停止。")
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: SecurityException) {
            _status.value = NikonGpsStatus(message = "请在 App 前台授予精确定位和附近设备权限。")
            stopSelf()
            return START_NOT_STICKY
        }

        when (action) {
            SCAN -> begin { discover() }
            CONNECT -> begin {
                val camera = savedCamera(this) ?: error("还没有配对相机。")
                synchronize(camera)
            }
            PAIR -> {
                val candidate = _status.value.candidates.firstOrNull { it.address == intent?.getStringExtra(ADDRESS) }
                if (candidate != null) begin {
                    report("正在与 ${candidate.name} 握手。")
                    val camera = connection.pair(
                        candidate,
                        awaitingConfirmation = { report("请在手机和相机上核对并确认配对数字。") },
                        onMessage = { message -> report(message) },
                    )
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString("camera", cleanCameraName(camera.name)).putInt("device", camera.device)
                        .putInt("nonce", camera.nonce).putString("serial", camera.serial)
                        .putBoolean("connected", false).apply()
                    synchronize(camera)
                } else if (task?.isActive != true) stopSelf()
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(operation: suspend () -> Unit) {
        task?.cancel()
        task = scope.launch {
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = NikonGpsStatus(message = e.message ?: "尼康定位同步失败。")
                stopSelf()
            }
        }
    }

    private suspend fun discover() {
        report("正在搜索进入智能设备配对模式的相机。")
        val candidates = linkedMapOf<String, NikonCandidate>()
        withTimeoutOrNull(12_000) {
            connection.pairingCandidates().collect { camera ->
                candidates[camera.address] = camera
                _status.value = NikonGpsStatus("选择要接收定位的相机。", candidates.values.toList(), active = true)
            }
        }
        if (candidates.isEmpty()) error("没有找到相机。请在相机上选择「连接至智能设备 → 配对 → 开始配对」。")
        delay(40_000)
        error("选择相机超时，请重新扫描。")
    }

    private suspend fun synchronize(camera: NikonCamera) {
        var failures = 0
        while (true) {
            report(if (failures == 0) "正在连接 ${camera.name}。" else "等待 ${camera.name} 重新连接。")
            try {
                val session = connection.reconnect(camera)
                markConnected(camera)
                try {
                    report("相机已连接，正在等待手机 GPS 定位。")
                    sendFixes(session)
                } finally {
                    session.close()
                }
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                if (++failures >= 3) throw e
            }
            delay(2_000)
        }
    }

    private suspend fun sendFixes(session: GattSession) = coroutineScope {
        var lastSent = -30_000L
        var previousFix: Location? = null
        val sender = launch(start = CoroutineStart.UNDISPATCHED) {
            locationFixes().collect { (fix, satellites) ->
                val now = SystemClock.elapsedRealtime()
                val age = now - fix.elapsedRealtimeNanos / 1_000_000
                if (age !in 0..30_000L || !fix.hasAccuracy() || fix.accuracy !in 0f..100f ||
                    !fix.hasAltitude() || fix.time <= 0 || now - lastSent < 5_000L) return@collect
                if (now - lastSent < 30_000L && previousFix?.let { fix.distanceTo(it) < 5f } == true) return@collect
                val geo = NikonProtocol.geo(fix.latitude, fix.longitude, fix.altitude, satellites, Instant.ofEpochMilli(fix.time))
                check(session.writeConfirmed(NikonProtocol.GEO, geo) == true) { "相机没有确认定位数据。" }
                lastSent = now
                previousFix = fix
                report("已向相机发送定位。可在相机的「位置数据」里查看。")
            }
        }
        try {
            session.disconnected.first()
        } finally {
            sender.cancel()
        }
    }

    @SuppressLint("MissingPermission")
    private fun locationFixes() = callbackFlow {
        val manager = getSystemService(LocationManager::class.java) ?: error("手机没有定位服务。")
        check(manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) { "请先在手机上开启定位服务。" }
        var satellites = 0
        val gnss = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                satellites = (0 until status.satelliteCount).count(status::usedInFix)
            }
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                trySend(location to satellites)
            }
            override fun onProviderDisabled(provider: String) {
                close(IllegalStateException("手机 GPS 已关闭。"))
            }
            override fun onProviderEnabled(provider: String) = Unit
            @Deprecated("Required on older Android releases")
            override fun onStatusChanged(provider: String, status: Int, extras: Bundle?) = Unit
        }
        val registered = manager.registerGnssStatusCallback(gnss, Handler(Looper.getMainLooper()))
        try {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5_000L, 0f, listener, Looper.getMainLooper())
            awaitClose()
        } finally {
            manager.removeUpdates(listener)
            if (registered) manager.unregisterGnssStatusCallback(gnss)
        }
    }

    private fun markConnected(camera: NikonCamera) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString("camera", cleanCameraName(camera.name))
            .putInt("device", camera.device).putInt("nonce", camera.nonce)
            .putString("serial", camera.serial).putBoolean("connected", true).apply()
    }

    private fun report(message: String) {
        _status.value = NikonGpsStatus(message, active = true)
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "尼康相机定位", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, NikonGpsService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, NOTIFICATION_ID, it, PendingIntent.FLAG_IMMUTABLE)
        }
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat_light)
            .setContentTitle("尼康相机定位").setContentText("定位会通过蓝牙发送给已配对相机")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "停止", stop).build()).build()
    }

    override fun onDestroy() {
        scope.cancel()
        if (_status.value.active) _status.value = NikonGpsStatus(message = "定位同步已停止。")
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "nikon_gps"
        private const val NOTIFICATION_ID = 3
        private const val PREFS = "nikon_gps"
        private const val ADDRESS = "camera_address"
        private const val STOP = "nikon.stop"
        internal const val SCAN = "nikon.scan"
        internal const val CONNECT = "nikon.connect"
        internal const val PAIR = "nikon.pair"
        private val _status = MutableStateFlow(NikonGpsStatus())
        internal val status = _status.asStateFlow()

        internal fun savedCamera(context: Context): NikonCamera? {
            val saved = context.getSharedPreferences(PREFS, MODE_PRIVATE)
            val name = cleanCameraName(saved.getString("camera", null))
            if (name.isBlank()) return null
            val serial = saved.getString("serial", null) ?: return null
            return NikonCamera(name, saved.getInt("device", 0), saved.getInt("nonce", 0), serial)
        }

        /** True once a camera has actually connected; records from older builds default to true. */
        internal fun lastConnected(context: Context): Boolean =
            context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("connected", true)

        internal fun command(context: Context, action: String, address: String? = null) {
            val intent = Intent(context, NikonGpsService::class.java).setAction(action).putExtra(ADDRESS, address)
            context.startForegroundService(intent)
        }

        internal fun stop(context: Context) {
            context.stopService(Intent(context, NikonGpsService::class.java))
        }
    }
}
