package com.zerok.lighthub.ui.places

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.composables.icons.lucide.X
import com.zerok.lighthub.core.model.CollectOutcome
import com.zerok.lighthub.core.model.CollectSummary
import com.zerok.lighthub.core.model.CollectionLogic
import com.zerok.lighthub.core.model.PlaceCollection
import com.zerok.lighthub.core.model.Spot
import com.zerok.lighthub.core.model.message
import com.zerok.lighthub.map.GeoUtils
import com.zerok.lighthub.ui.theme.Accent
import com.zerok.lighthub.ui.theme.Fill2
import com.zerok.lighthub.ui.theme.IosButton
import com.zerok.lighthub.ui.theme.LovelyTokens
import com.zerok.lighthub.ui.theme.SecondaryLabel
import com.zerok.lighthub.ui.theme.SurfaceCard
import com.zerok.lighthub.ui.theme.pressable
import kotlinx.coroutines.delay

/**
 * 地点合集浏览页：列表 → 详情 → 收录。
 *
 * 方向刻意做成单向的「精选包 → 我的点位」：合集里的点是模板，不出现在地图上，
 * 只有收录（复制）后才进入 `spots`。这与参考笔记 §3 的「待规划池」一致，
 * 也避免把「我的点位 → 合集」的分享/协作链路引进来（§8 合规红线）。
 */
@Composable
fun CollectionsOverlay(
    collections: List<PlaceCollection>,
    mySpots: List<Spot>,
    onBack: () -> Unit,
    onCollect: (String, String) -> CollectOutcome,
    onCollectAll: (String) -> CollectSummary,
    onUncollect: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var openId by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(2_600)
            hint = null
        }
    }
    val open = collections.firstOrNull { it.id == openId }
    BackHandler(enabled = open != null) { openId = null }

    Box(
        modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 盖住地图并吃掉手势，别让底下的 MapView 抢到点击。
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxSize().align(Alignment.TopCenter),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (open != null) SmallIcon(Lucide.ChevronLeft, "返回合集列表") { openId = null }
                Column(Modifier.weight(1f)) {
                    Text(
                        open?.name ?: "地点合集",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (open != null) "收录后才会出现在地图上" else "内置精选包 · 仅存本机",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                    )
                }
                SmallIcon(Lucide.X, "关闭地点合集", onBack)
            }

            if (open == null) {
                CollectionList(collections, mySpots, onOpen = { openId = it })
            } else {
                CollectionDetail(
                    collection = open,
                    mySpots = mySpots,
                    onCollect = { item -> hint = onCollect(open.id, item.id).message(item.name) },
                    onCollectAll = {
                        val summary = onCollectAll(open.id)
                        hint = if (summary.added == 0) {
                            "没有可收录的地点"
                        } else {
                            "已收录 ${summary.added} 条" +
                                if (summary.skipped > 0) "，跳过 ${summary.skipped} 条" else ""
                        }
                    },
                    onUncollect = { item ->
                        onUncollect(open.id, item.id)
                        hint = "已取消收录「${item.name}」"
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (hint != null) {
            // 放底部批量按钮上方：浮在顶部时会压住合集描述与第一张地点卡。
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp, start = 24.dp, end = 24.dp)) {
                Text(
                    hint.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier
                        .clip(LovelyTokens.PillShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = LovelyTokens.PanelAlpha))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.CollectionList(
    collections: List<PlaceCollection>,
    mySpots: List<Spot>,
    onOpen: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "精选包里的点先进「待规划」，勾选收录后才会复制成我的点位。" +
                    "收录后可自由改备注和参考图，不影响合集本身。",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryLabel,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        if (collections.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top = 72.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Lucide.MapPin, null, Modifier.size(34.dp), tint = SecondaryLabel)
                    Spacer(Modifier.height(12.dp))
                    Text("还没有地点合集", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        items(collections, key = { it.id }) { collection ->
            val collected = CollectionLogic.collectedCount(collection.id, mySpots)
            SurfaceCard(
                onClick = { onOpen(collection.id) },
                shape = LovelyTokens.EditorCardShape,
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverBadge(collection.cover)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                collection.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (collection.city.isNotBlank()) {
                                Spacer(Modifier.width(8.dp))
                                Text(collection.city, style = MaterialTheme.typography.labelSmall, color = SecondaryLabel)
                            }
                        }
                        if (collection.description.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                collection.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryLabel,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${collection.places.size} 个地点 · 已收录 $collected · 待规划 ${collection.places.size - collected}",
                            style = MaterialTheme.typography.labelSmall,
                            color = SecondaryLabel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.CollectionDetail(
    collection: PlaceCollection,
    mySpots: List<Spot>,
    onCollect: (Spot) -> Unit,
    onCollectAll: () -> Unit,
    onUncollect: (Spot) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = CollectionLogic.pending(collection, mySpots)
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverBadge(collection.cover)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (collection.description.isNotBlank()) {
                    Text(
                        collection.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    "${collection.places.size} 个地点 · 待规划 ${pending.size} · 已收录 ${collection.places.size - pending.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SecondaryLabel,
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(collection.places, key = { it.id }) { item ->
                val collected = CollectionLogic.isCollected(collection.id, item, mySpots)
                CollectionItemRow(
                    item = item,
                    collected = collected,
                    onCollect = { onCollect(item) },
                    onUncollect = { onUncollect(item) },
                )
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(14.dp),
        ) {
            IosButton(
                onClick = onCollectAll,
                enabled = pending.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (pending.isEmpty()) "全部已收录" else "全部收录（${pending.size}）")
            }
        }
    }
}

@Composable
private fun CollectionItemRow(
    item: Spot,
    collected: Boolean,
    onCollect: () -> Unit,
    onUncollect: () -> Unit,
) {
    SurfaceCard(shape = LovelyTokens.EditorCardShape, contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.icon ?: "📍", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        item.name.ifBlank { "未命名点位" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        item.kind.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = SecondaryLabel,
                        modifier = Modifier
                            .clip(LovelyTokens.SmallTagShape)
                            .background(Fill2)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        if (item.bestTime.isNotBlank()) append(item.bestTime)
                        item.facing?.let {
                            if (isNotEmpty()) append(" · ")
                            append("机位朝").append(GeoUtils.compassLabel(it))
                        }
                        if (isEmpty()) append("未设拍摄档案")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.tags.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.tags.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = SecondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (item.note.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (collected) "已收录 · 在地图上可见" else "待规划",
                style = MaterialTheme.typography.labelSmall,
                color = if (collected) Accent else SecondaryLabel,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            CollectChip(
                text = if (collected) "取消收录" else "收录",
                filled = !collected,
                onClick = if (collected) onUncollect else onCollect,
            )
        }
    }
}

@Composable
private fun CoverBadge(emoji: String?) {
    Box(
        Modifier.size(46.dp).clip(LovelyTokens.ControlShape).background(Fill2),
        contentAlignment = Alignment.Center,
    ) {
        if (emoji != null) {
            Text(emoji, style = MaterialTheme.typography.titleLarge)
        } else {
            Icon(Lucide.Layers, null, Modifier.size(22.dp), tint = SecondaryLabel)
        }
    }
}

@Composable
private fun CollectChip(text: String, filled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(LovelyTokens.PillShape)
            .background(if (filled) Accent else Fill2)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(LovelyTokens.TouchTarget).clip(CircleShape).pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
    }
}
