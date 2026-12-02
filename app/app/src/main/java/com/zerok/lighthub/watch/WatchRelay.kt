package com.zerok.lighthub.watch

import com.huawei.hmf.tasks.Task
import com.huawei.wearengine.HiWear
import com.huawei.wearengine.auth.AuthCallback
import com.huawei.wearengine.auth.Permission
import com.huawei.wearengine.device.Device
import com.huawei.wearengine.p2p.Message
import com.huawei.wearengine.p2p.Receiver
import com.huawei.wearengine.p2p.SendCallback
import com.zerok.lighthub.BuildConfig
import com.zerok.lighthub.LightHubApp
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Relays HarmonyOS watch requests to the phone's light drivers through Huawei Wear Engine P2P. */
class WatchRelay(private val app: LightHubApp) {
    val status = MutableStateFlow("")
    val enabled = MutableStateFlow(false)
    private val p2p by lazy {
        HiWear.getP2pClient(app).setPeerPkgName(WATCH_PACKAGE).setPeerFingerPrint(BuildConfig.WATCH_FINGERPRINT)
    }
    private val sending = Mutex()
    private var job: Job? = null
    private var receiver: Receiver? = null

    fun stop() {
        job?.cancel()
        receiver?.let { runCatching { p2p.unregisterReceiver(it) } }
        receiver = null
        enabled.value = false
        status.value = ""
    }

    fun start() {
        stop()
        enabled.value = true
        status.value = "正在连接手表…"
        job = app.appScope.launch {
            try {
                check(BuildConfig.WATCH_FINGERPRINT.isNotBlank()) { "缺少手表应用签名指纹（local.properties 的 WATCH_FINGERPRINT）" }
                authorize()
                val watch = HiWear.getDeviceClient(app).bondedDevices.await().orEmpty().firstOrNull { it.isConnected }
                    ?: error("运动健康里没有已连接的华为手表")
                val listener = Receiver { message -> message.data?.let { app.appScope.launch { answer(watch, it) } } }
                p2p.registerReceiver(watch, listener).await()
                receiver = listener
                status.value = "${watch.name} 已就绪，在手表上打开「腕上灯控」"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                enabled.value = false
                status.value = e.localizedMessage ?: "连接手表失败"
            }
        }
    }

    private suspend fun authorize() {
        val auth = HiWear.getAuthClient(app)
        if (auth.checkPermission(Permission.DEVICE_MANAGER).await() == true) return
        val granted = suspendCancellableCoroutine { c ->
            auth.requestPermission(object : AuthCallback {
                override fun onOk(permissions: Array<Permission>?) {
                    if (c.isActive) c.resume(permissions?.contains(Permission.DEVICE_MANAGER) == true)
                }
                override fun onCancel() {
                    if (c.isActive) c.resume(false)
                }
            }, Permission.DEVICE_MANAGER).addOnFailureListener { if (c.isActive) c.resumeWithException(it) }
        }
        check(granted) { "未获得运动健康的设备授权" }
    }

    private suspend fun answer(watch: Device, data: ByteArray) {
        val request = runCatching { JSONObject(String(data, Charsets.UTF_8)) }.getOrNull() ?: return
        val drivers = app.repository.drivers.value
        val reply = watchReply(request, drivers, app.home.scenes.value + app.home.shortcuts.value) {
            app.home.apply(it.actions, drivers)
        }
        // One reply's pieces must not interleave with the next reply's.
        sending.withLock {
            for (chunk in watchChunks(reply.toString())) {
                val code = suspendCancellableCoroutine { c ->
                    p2p.send(watch, Message.Builder().setPayload(chunk).build(), object : SendCallback {
                        override fun onSendResult(code: Int) { if (c.isActive) c.resume(code) }
                        override fun onSendProgress(progress: Long) = Unit
                    }).addOnFailureListener { if (c.isActive) c.resume(-1) }
                }
                if (code != SEND_OK) {
                    status.value = "回传手表失败（$code），请在手表上刷新"
                    return
                }
            }
        }
    }

    private companion object {
        const val WATCH_PACKAGE = "com.zerok.lighthub.watch"
        const val SEND_OK = 207
    }
}

private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { c ->
    addOnSuccessListener { if (c.isActive) c.resume(it) }
    addOnFailureListener { if (c.isActive) c.resumeWithException(it) }
}
