package com.zerok.lighthub.nikon

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@Composable
internal fun NikonGpsPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val status by NikonGpsService.status.collectAsState()
    var permissionAction by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val permissions = buildList {
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
        }
    }
    fun granted() = permissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    fun send(action: String, address: String? = null) {
        error = null
        try {
            NikonGpsService.command(context, action, address)
        } catch (_: IllegalStateException) {
            error = "请在 App 前台开启定位同步。"
        } catch (_: SecurityException) {
            error = "请授予精确定位和附近设备权限。"
        }
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val next = permissionAction
        permissionAction = null
        if (next != null) {
            if (granted()) send(next) else error = "相机定位需要精确定位和附近设备权限。"
        }
    }
    fun start(action: String) {
        if (granted()) send(action)
        else {
            permissionAction = action
            request.launch(permissions.toTypedArray())
        }
    }

    val saved = NikonGpsService.savedCamera(context)?.takeIf { NikonGpsService.lastConnected(context) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("尼康相机定位") },
        text = {
            Column {
                Text(error ?: status.message)
                if (!status.active) Text(
                    "首次使用时，在相机上选择「连接至智能设备 → 配对 → 开始配对」。\n" +
                        "若相机已配对其他手机（如 SnapBridge），先在相机菜单删除配对记录。",
                )
                status.candidates.forEach { candidate ->
                    TextButton(onClick = { send(NikonGpsService.PAIR, candidate.address) }) {
                        Text("${candidate.name} · ${candidate.address.takeLast(5)}")
                    }
                }
                if (saved != null && !status.active) {
                    TextButton(onClick = { start(NikonGpsService.CONNECT) }) {
                        Text("连接 ${saved.name}（上次使用）并同步")
                    }
                }
            }
        },
        confirmButton = {
            if (status.active) {
                TextButton(onClick = { NikonGpsService.stop(context) }) { Text("停止") }
            } else {
                TextButton(onClick = { start(NikonGpsService.SCAN) }) { Text("搜索并配对") }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("关闭") } },
    )
}
