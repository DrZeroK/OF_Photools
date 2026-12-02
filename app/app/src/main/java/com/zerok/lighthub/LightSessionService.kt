package com.zerok.lighthub

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.zerok.lighthub.core.driver.LightDriver
import com.zerok.lighthub.core.model.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the process alive while any light is connected, so leaving the app
 * does not let Android kill it and drop every GATT / mesh link and broadcast.
 *
 * It owns nothing: drivers live in [LightHubApp]. The service only exists while the count of connected
 * lights is above zero, and its notification shows that count.
 */
class LightSessionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val count = intent?.getIntExtra(EXTRA_COUNT, 0) ?: 0
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification(this, count), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification(this, count))
            }
        } catch (e: Exception) {
            // Android 14 refuses connectedDevice without a granted Bluetooth permission; the app still works, just unguarded.
            Log.w(TAG, "Could not enter the foreground", e)
            running = false
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LightSession"
        private const val CHANNEL_ID = "connections"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_COUNT = "count"

        @Volatile private var running = false
        @Volatile private var connected = 0

        /** Starts, updates or stops the service as the number of connected lights changes. */
        fun follow(context: Context, drivers: Flow<List<LightDriver>>, scope: CoroutineScope) {
            val app = context.applicationContext
            scope.launch {
                val relay = (app as LightHubApp).watchRelay
                combine(connectedCount(drivers), relay.enabled) { count, _ -> count }.collect { count ->
                    connected = count
                    sync(app)
                }
            }
        }

        /**
         * Brings the service in line with the current count. Also called when the app comes to the foreground:
         * a start Android refused in the background is not retried by [follow], whose count may never change again.
         */
        fun sync(context: Context) {
            val app = context.applicationContext
            val count = connected
            when {
                count == 0 && !(app as LightHubApp).watchRelay.enabled.value -> if (running) {
                    running = false
                    app.stopService(Intent(app, LightSessionService::class.java))
                }
                // Already foreground: refresh the text instead of restarting, which Android may refuse from the background.
                running -> app.getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, notification(app, count))
                else -> try {
                    app.startForegroundService(Intent(app, LightSessionService::class.java).putExtra(EXTRA_COUNT, count))
                    running = true
                } catch (e: Exception) {
                    // Starting a foreground service from the background is not allowed on Android 12+.
                    Log.w(TAG, "Could not start the connection service", e)
                }
            }
        }

        private fun notification(context: Context, count: Int): Notification {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager?.getNotificationChannel(CHANNEL_ID) == null) {
                manager?.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "灯具连接", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "有灯保持连接时显示，防止系统在后台断开灯具"
                    },
                )
            }
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            return Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_light)
                .setContentTitle(if (count > 0) "$count 盏灯保持连接" else "腕上遥控已开启")
                .setContentText("回到元火摄影箱继续控制")
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .build()
        }
    }
}

/** Number of drivers currently [ConnectionState.Connected], following both the list and each driver's state. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun connectedCount(drivers: Flow<List<LightDriver>>): Flow<Int> =
    drivers.flatMapLatest { list ->
        if (list.isEmpty()) {
            flowOf(0)
        } else {
            combine(list.map { it.connectionState }) { states -> states.count { it is ConnectionState.Connected } }
        }
    }.distinctUntilChanged()
