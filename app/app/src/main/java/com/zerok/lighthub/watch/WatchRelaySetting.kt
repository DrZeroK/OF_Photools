package com.zerok.lighthub.watch

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zerok.lighthub.LightHubApp
import com.zerok.lighthub.ui.theme.SurfaceCard

@Composable
internal fun WatchRelaySetting() {
    val relay = (LocalContext.current.applicationContext as LightHubApp).watchRelay
    val enabled by relay.enabled.collectAsState()
    val status by relay.status.collectAsState()
    SurfaceCard(contentPadding = PaddingValues(16.dp)) {
        Text("腕上遥控", style = MaterialTheme.typography.titleMedium)
        Text(status.ifBlank { "用华为手表遥控灯具，指令经手机下发。需安装华为运动健康并连接手表。" })
        TextButton(onClick = { if (enabled) relay.stop() else relay.start() }) {
            Text(if (enabled) "关闭腕上遥控" else "开启腕上遥控")
        }
    }
}
