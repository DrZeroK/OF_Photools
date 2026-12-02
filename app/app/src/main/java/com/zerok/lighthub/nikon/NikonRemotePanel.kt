package com.zerok.lighthub.nikon

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.zerok.lighthub.ble.GattSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom

@Composable
internal fun NikonRemotePanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val remote = remember(context) { NikonConnection(context.applicationContext) }
    val preferences = remember(context) { context.getSharedPreferences("nikon_remote", 0) }
    val scope = rememberCoroutineScope()
    val gps by NikonGpsService.status.collectAsState()
    // Pairings saved before the nonce was stored cannot reconnect and count as unpaired.
    var savedIdentity by remember {
        mutableStateOf(if (preferences.contains("nonce")) preferences.getInt("identity", 0) else 0)
    }
    var session by remember { mutableStateOf<GattSession?>(null) }
    var busy by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<NikonCandidate>>(emptyList()) }
    var status by remember { mutableStateOf("首次使用请在相机开启 ML-L7 无线遥控配对。") }

    val connected = session
    DisposableEffect(connected) {
        onDispose { connected?.close() }
    }
    LaunchedEffect(connected) {
        if (connected != null) {
            connected.disconnected.first()
            session = null
            status = "相机已断开，请重新连接。"
        }
    }

    fun runOperation(working: String, failure: String? = null, action: suspend () -> Unit) {
        if (busy || gps.active) return
        busy = true
        status = working
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = failure ?: error.message ?: "相机蓝牙操作失败。"
            } finally {
                busy = false
            }
        }
    }

    suspend fun open(candidate: NikonCandidate, identity: Int, nonce: Int, pairing: Boolean) {
        session = remote.openRemote(candidate, identity, nonce)
        if (pairing) {
            preferences.edit().putInt("identity", identity).putInt("nonce", nonce).apply()
            savedIdentity = identity
        }
        candidates = emptyList()
        status = "相机已连接。录像状态以机身显示为准。"
    }

    fun search(reconnect: Boolean) {
        runOperation(if (reconnect) "正在重连相机…" else "正在搜索配对中的相机…") {
            candidates = emptyList()
            if (reconnect) {
                val candidate = withTimeoutOrNull(8_000) { remote.remoteCandidates(savedIdentity).first() }
                if (candidate == null) status = "未找到已绑定相机，请在相机开启 ML-L7 遥控。"
                else open(candidate, savedIdentity, preferences.getInt("nonce", 0), pairing = false)
            } else {
                val found = linkedMapOf<String, NikonCandidate>()
                withTimeoutOrNull(5_000) {
                    remote.remoteCandidates().collect { found[it.address] = it }
                }
                candidates = found.values.toList()
                status = if (candidates.isEmpty()) "未找到相机，请检查机身的 ML-L7 配对菜单。" else "选择正在配对的相机。"
            }
        }
    }

    val permissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    fun permissionsGranted() = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    var reconnectAfterPermission by remember { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (permissionsGranted()) search(reconnectAfterPermission) else status = "请授予蓝牙扫描和连接所需的权限。"
    }
    fun start(reconnect: Boolean) {
        if (permissionsGranted()) search(reconnect)
        else {
            reconnectAfterPermission = reconnect
            requestPermission.launch(permissions)
        }
    }

    fun trigger(video: Boolean) {
        val current = session ?: return
        runOperation("正在发送…", "相机未确认按键。请先在机身核对结果。") {
            val pressed = current.writeConfirmed(REMOTE_BUTTON, NikonRemoteWire.button(video, pressed = true))
            delay(80)
            val released = current.writeConfirmed(REMOTE_BUTTON, NikonRemoteWire.button(video, pressed = false))
            check(pressed == true && released == true)
            status = if (video) "录像键已发送，请查看机身 REC 指示。" else "快门键已发送，请查看机身照片。"
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("尼康相机遥控") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(if (gps.active) "相机定位正在连接，请先停止相机定位。" else status)
                if (connected != null) {
                    TextButton(onClick = { trigger(false) }, enabled = !busy && !gps.active) { Text("拍照") }
                    TextButton(onClick = { trigger(true) }, enabled = !busy && !gps.active) { Text("开始／停止录像") }
                } else {
                    candidates.forEach { candidate ->
                        TextButton(
                            onClick = {
                                runOperation("正在与相机配对…") {
                                    // ML-L7 identities start with byte 0x01 on the wire, as in the firmware.
                                    val random = SecureRandom()
                                    open(candidate, (random.nextInt() and -256) or 1, random.nextInt(), pairing = true)
                                }
                            },
                            enabled = !busy && !gps.active,
                        ) { Text("${candidate.name.ifBlank { "尼康相机" }} · ${candidate.address.takeLast(5)}") }
                    }
                    if (savedIdentity != 0) {
                        TextButton(onClick = { start(true) }, enabled = !busy && !gps.active) { Text("重连已配对相机") }
                    }
                }
            }
        },
        confirmButton = {
            if (connected == null) {
                TextButton(onClick = { start(false) }, enabled = !busy && !gps.active) { Text("搜索相机") }
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("关闭") } },
    )
}
