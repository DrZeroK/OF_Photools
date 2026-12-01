package com.zerok.lighthub.ui.places

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerok.lighthub.core.model.Spot
import com.zerok.lighthub.map.MapEngine
import com.zerok.lighthub.map.MapSearchResult
import com.zerok.lighthub.ui.theme.LovelyTokens
import com.zerok.lighthub.ui.theme.SurfaceCard
import kotlinx.coroutines.CancellationException

@Composable
internal fun PlaceSearchDialog(
    spots: List<Spot>,
    engine: MapEngine,
    onDismiss: () -> Unit,
    onSpot: (Spot) -> Unit,
    onPlace: (MapSearchResult) -> Unit,
) {
    val focus = LocalFocusManager.current
    val fieldFocus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf<String?>(null) }
    var places by remember { mutableStateOf(emptyList<MapSearchResult>()) }
    var status by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val keyword = query.trim()
    val saved = remember(spots, keyword) {
        if (keyword.isEmpty()) emptyList() else spots.filter { it.matchesSearch(keyword) }
            .sortedByDescending { it.name.equals(keyword, ignoreCase = true) }
    }

    fun search() {
        if (!engine.available || keyword.isEmpty() || loading) return
        focus.clearFocus()
        submitted = keyword
        loading = true
    }

    LaunchedEffect(submitted) {
        val searchTerm = submitted ?: return@LaunchedEffect
        try {
            status = "正在搜索地图…"
            places = engine.search(searchTerm)
            status = if (places.isEmpty()) "没有找到地图地点" else null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "地图搜索失败，请重试"
        }
        loading = false
        submitted = null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        LaunchedEffect(Unit) { fieldFocus.requestFocus() }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // lovelymaid Modal: 0.1 alpha scrim + 20dp 面板，纯色遮罩不叠 blur。
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = LovelyTokens.ScrimAlpha))
                    .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
            )
            SurfaceCard(
                shape = LovelyTokens.PanelShape,
                modifier = Modifier.imePadding().navigationBarsPadding().padding(12.dp)
                    .widthIn(max = 520.dp).fillMaxWidth(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (saved.isNotEmpty() || places.isNotEmpty()) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 240.dp)) {
                        items(saved, key = { it.id }) { spot ->
                            DropdownMenuItem(
                                text = { Text(spot.name.ifBlank { "未命名点位" }) },
                                onClick = { onSpot(spot) },
                                trailingIcon = { Text("已标注", style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                        items(places) { place ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(place.name)
                                        if (place.address.isNotBlank()) {
                                            Text(place.address, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                },
                                onClick = { onPlace(place) },
                            )
                        }
                    }
                }
                if (!engine.available && keyword.isNotEmpty() && saved.isEmpty()) {
                    Text("没有匹配的已标注点位", style = MaterialTheme.typography.bodySmall)
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it.take(80)
                        submitted = null
                        loading = false
                        places = emptyList()
                        status = null
                    },
                    label = { Text("搜索点位或地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        val match = saved.firstOrNull()
                        if (match != null) onSpot(match) else search()
                    }),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                    if (engine.available) {
                        TextButton(onClick = ::search, enabled = keyword.isNotEmpty() && !loading) {
                            Text(if (saved.isEmpty()) "搜索地图" else "继续搜地图")
                        }
                    }
                }
            }
        }
    }
}
