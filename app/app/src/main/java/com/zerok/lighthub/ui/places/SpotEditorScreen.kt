package com.zerok.lighthub.ui.places

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Images
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.X
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import com.zerok.lighthub.ui.theme.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import com.zerok.lighthub.core.model.SPOT_ICON_PRESETS
import com.zerok.lighthub.core.model.SPOT_TIME_PRESETS
import com.zerok.lighthub.core.model.Spot
import com.zerok.lighthub.core.model.SpotRules
import com.zerok.lighthub.core.model.SpotKind
import com.zerok.lighthub.data.Scene
import com.zerok.lighthub.data.places.PlaceRepository
import com.zerok.lighthub.map.GeoUtils
import com.zerok.lighthub.ui.theme.Accent
import com.zerok.lighthub.ui.theme.MenuShape
import com.zerok.lighthub.ui.theme.MenuContainer
import com.zerok.lighthub.ui.theme.ChoiceChip
import com.zerok.lighthub.ui.theme.Fill1
import com.zerok.lighthub.ui.theme.Fill2
import com.zerok.lighthub.ui.theme.IosTextField
import com.zerok.lighthub.ui.theme.LovelyTokens
import com.zerok.lighthub.ui.theme.NavIconButton
import com.zerok.lighthub.ui.theme.SecondaryLabel
import com.zerok.lighthub.ui.theme.pressable
import com.zerok.lighthub.ui.theme.transparentTopBarColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private const val MAX_PHOTOS = 9

/**
 * 点位编辑页。新建和修改共用一个页面：传进来的 [spot] 没有名字就是新建。
 *
 * 参考图在保存前就已经压好写进 filesDir 了（拍完照当场就能看到缩略图），
 * 所以取消新建时要把目录一起清掉，否则会留下孤儿图片。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpotEditorScreen(
    spot: Spot,
    places: PlaceRepository,
    scenes: List<Scene>,
    isNew: Boolean,
    onBack: () -> Unit,
    /** 返回 false = 没存上（点位到上限），留在本页。 */
    onSave: (Spot) -> Boolean,
) {
    val scope = rememberCoroutineScope()
    var draft by remember(spot.id) { mutableStateOf(spot) }
    var name by remember(spot.id) { mutableStateOf(spot.name) }
    var tagsText by remember(spot.id) { mutableStateOf(spot.tags.joinToString(" ")) }
    var sceneOpen by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    // 参考图按事务处理：本次导入的文件先记下，删图只改列表；保存成功才真删，取消只清本次导入的。
    val addedPhotos = remember(spot.id) { mutableListOf<String>() }

    fun deletePhotos(names: List<String>) = names.forEach { places.deletePhoto(spot.id, it) }

    fun cancel() {
        if (importing) return // 正在写文件，等导入完再退，避免目录删了又被写回
        if (isNew) runCatching { places.photosDir(spot.id).deleteRecursively() }
        else deletePhotos(SpotRules.orphanPhotos(spot.photos, addedPhotos, kept = spot.photos))
        onBack()
    }
    BackHandler(onBack = ::cancel)

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // 只导入还放得下的张数，超出的不写盘
        val room = MAX_PHOTOS - draft.photos.size
        saveError = if (uris.size > room) "参考图最多 $MAX_PHOTOS 张，多选的 ${uris.size - room} 张没有导入" else null
        importing = true
        scope.launch {
            try {
                uris.take(room).forEach { uri: Uri ->
                    places.importPhoto(spot.id, uri)?.let { file ->
                        addedPhotos += file
                        draft = draft.copy(photos = draft.photos + file)
                    }
                }
            } finally {
                importing = false
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                colors = transparentTopBarColors(),
                title = { Text(if (isNew) "标注点位" else "编辑点位") },
                navigationIcon = {
                    NavIconButton(Lucide.ChevronLeft, "返回", ::cancel, Modifier.padding(start = 4.dp))
                },
                actions = {
                    TextButton(
                        enabled = !importing,
                        onClick = {
                            if (draft.photos.isEmpty() && name.isBlank()) {
                                saveError = "至少填个名字，或加一张参考图"
                                return@TextButton
                            }
                            val final = draft.copy(
                                name = name.trim().ifBlank { "未命名点位" },
                                tags = Spot.parseTags(tagsText),
                            )
                            if (onSave(final)) {
                                deletePhotos(SpotRules.orphanPhotos(spot.photos, addedPhotos, kept = final.photos))
                            } else {
                                saveError = "点位已达 2000 个上限，没有保存。先删掉一些旧点位再试。"
                            }
                        },
                    ) {
                        Text("保存", color = Accent, style = MaterialTheme.typography.titleMedium)
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            IosTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                label = { Text("名称") },
                modifier = Modifier.fillMaxWidth(),
            )

            Section("类型") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpotKind.entries.forEach { kind ->
                        ChoiceChip(
                            selected = draft.kind == kind,
                            onClick = { draft = draft.copy(kind = kind) },
                            label = kind.label,
                        )
                    }
                }
            }

            Section("地图图标") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceChip(
                        selected = draft.icon == null,
                        onClick = { draft = draft.copy(icon = null) },
                        label = "默认",
                    )
                    SPOT_ICON_PRESETS.forEach { emoji ->
                        ChoiceChip(
                            selected = draft.icon == emoji,
                            onClick = { draft = draft.copy(icon = emoji) },
                            label = emoji,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                IosTextField(
                    value = draft.icon.orEmpty(),
                    onValueChange = { raw -> draft = draft.copy(icon = raw.take(8).takeIf { it.isNotBlank() }) },
                    label = { Text("或自己输入一个表情符号") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "缩到城市级只看小圆点，放大到街道级才显示图标和名称。",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                )
            }

            Section("最佳时段") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SPOT_TIME_PRESETS.forEach { preset ->
                        ChoiceChip(
                            selected = draft.bestTime == preset,
                            onClick = {
                                draft = draft.copy(bestTime = if (draft.bestTime == preset) "" else preset)
                            },
                            label = preset,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                IosTextField(
                    value = draft.bestTime,
                    onValueChange = { draft = draft.copy(bestTime = it.take(30)) },
                    label = { Text("或自己写，例如「退潮后一小时」") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Section("机位朝向") {
                // 只留一个橙色元素：左边是值，右边是唯一动作。
                // 之前「不标朝向」chip + 「标注朝向」文字按钮并排，两个都是强调色，反而不知道该点哪个。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        draft.facing?.let { "${GeoUtils.compassLabel(it)} · $it°" } ?: "未标注",
                        style = if (draft.facing == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                        color = if (draft.facing == null) SecondaryLabel else MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { draft = draft.copy(facing = if (draft.facing == null) 0 else null) }) {
                        Text(if (draft.facing == null) "标注朝向" else "清除", color = Accent)
                    }
                }
                if (draft.facing != null) {
                    Slider(
                        value = draft.facing!!.toFloat(),
                        onValueChange = { draft = draft.copy(facing = it.toInt().coerceIn(0, 359)) },
                        valueRange = 0f..359f,
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = Fill2,
                        ),
                    )
                    Text(
                        "0° 正北 · 90° 正东 · 180° 正南 · 270° 正西",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                    )
                } else {
                    Text(
                        "机位朝向用来判断顺光还是逆光，不填也不影响保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                    )
                }
            }

            Section("标签") {
                IosTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it.take(60) },
                    label = { Text("空格分隔，最多 8 个。例如：礁石 逆光 需徒步") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Section("关联灯光场景") {
                Box {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(LovelyTokens.FieldShape)
                            .background(Fill1)
                            .pressable { sceneOpen = true }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            scenes.firstOrNull { it.id == draft.sceneId }?.name ?: "不关联",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (draft.sceneId == null) SecondaryLabel else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text("选择", style = MaterialTheme.typography.bodySmall, color = Accent)
                    }
                    DropdownMenu(
                        expanded = sceneOpen,
                        onDismissRequest = { sceneOpen = false },
                        containerColor = MenuContainer,
                        shape = MenuShape,
                    ) {
                        DropdownMenuItem(
                            text = { Text("不关联") },
                            onClick = {
                                draft = draft.copy(sceneId = null)
                                sceneOpen = false
                            },
                        )
                        scenes.forEach { scene ->
                            DropdownMenuItem(
                                text = { Text(scene.name) },
                                onClick = {
                                    draft = draft.copy(sceneId = scene.id)
                                    sceneOpen = false
                                },
                            )
                        }
                    }
                }
                if (scenes.isEmpty()) {
                    Text(
                        "还没有场景。先在「场景」页把灯调好存一个，回来就能挂上。",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                    )
                }
            }

            Section("参考图 ${draft.photos.size}/$MAX_PHOTOS") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    draft.photos.forEach { photo ->
                        Box(Modifier.size(88.dp)) {
                            LocalPhoto(
                                places = places,
                                spotId = spot.id,
                                name = photo,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(LovelyTokens.FieldShape)
                                    .background(Fill1),
                            )
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .pressable {
                                        // 文件留到保存时再删，取消编辑能原样恢复
                                        draft = draft.copy(photos = draft.photos - photo)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Lucide.X, "删除图片", Modifier.size(13.dp), tint = Color.White)
                            }
                        }
                    }
                    if (draft.photos.size < MAX_PHOTOS) {
                        Box(
                            Modifier
                                .size(88.dp)
                                .clip(LovelyTokens.FieldShape)
                                .background(Fill1)
                                .pressable(enabled = !importing) {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    if (importing) Lucide.Images else Lucide.Plus,
                                    "添加参考图",
                                    Modifier.size(22.dp),
                                    tint = Accent,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (importing) "导入中" else "加图",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SecondaryLabel,
                                )
                            }
                        }
                    }
                }
            }

            Section("备注") {
                IosTextField(
                    value = draft.note,
                    onValueChange = { draft = draft.copy(note = it.take(300)) },
                    label = { Text("怎么走、几点有船、哪个门能进") },
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Section("坐标") {
                Text(
                    buildString {
                        append(String.format(Locale.US, "%.5f, %.5f", draft.lat, draft.lng))
                        if (draft.address.isNotBlank()) append("\n").append(draft.address)
                        if (draft.accuracyMeters > 0f) append("\n标注精度 ±").append(draft.accuracyMeters.toInt()).append(" m")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                )
                if (draft.accuracyMeters > 20f) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "这次定位精度偏低，建议保存后在地图点位卡里点「重新对位」，用准星再对一次。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Accent,
                    )
                }
            }

            saveError?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = SecondaryLabel)
        content()
    }
}

/** 参考图缩略图。只在需要时解码，长边 400px，避免把 1600px 的原图塞进 Compose。 */
@Composable
private fun LocalPhoto(places: PlaceRepository, spotId: String, name: String, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, spotId, name) {
        value = withContext(Dispatchers.IO) {
            places.loadBitmap(spotId, name, 400)?.asImageBitmap()
        }
    }
    bitmap?.let {
        Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } ?: Box(modifier.background(Fill2))
}
