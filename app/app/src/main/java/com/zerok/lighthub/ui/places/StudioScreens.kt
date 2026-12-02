package com.zerok.lighthub.ui.places

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronLeft
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Navigation2
import com.composables.icons.lucide.Phone
import com.composables.icons.lucide.Star
import com.composables.icons.lucide.X
import com.zerok.lighthub.core.model.Studio
import com.zerok.lighthub.core.model.StudioDirectory
import com.zerok.lighthub.core.model.StudioKind
import com.zerok.lighthub.core.model.StudioSourceType
import com.zerok.lighthub.ui.theme.Accent
import com.zerok.lighthub.ui.theme.ChoiceChip
import com.zerok.lighthub.ui.theme.Fill2
import com.zerok.lighthub.ui.theme.IosButton
import com.zerok.lighthub.ui.theme.IosSecondaryButton
import com.zerok.lighthub.ui.theme.LovelyTokens
import com.zerok.lighthub.ui.theme.SecondaryLabel
import com.zerok.lighthub.ui.theme.pressable
import java.time.LocalDate

// 影棚公开目录的三块界面（design §4.21）：没选中时的浏览面板、选中后的底部卡、全屏详情。

@Composable
internal fun StudioBrowsePanel(total: Int, shown: Int, kind: StudioKind?, onKind: (StudioKind?) -> Unit) {
    Column(Modifier.fillMaxWidth().mapPanel().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (total == 0) "影棚目录" else "影棚目录 · $shown 家",
            style = MaterialTheme.typography.titleMedium,
        )
        if (total == 0) {
            Text(
                "目录还没有收录影棚。只收录商家授权、或商家自己公开并注明出处的信息。",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryLabel,
            )
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChoiceChip(selected = kind == null, onClick = { onKind(null) }, label = "全部")
                StudioKind.entries.forEach { k -> ChoiceChip(selected = kind == k, onClick = { onKind(k) }, label = k.label) }
            }
        }
    }
}

@Composable
internal fun StudioListOverlay(
    studios: List<Studio>,
    onOpen: (Studio) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().align(Alignment.TopCenter)) {
            Row(
                // 标题左缘对齐下面卡片的内容（卡片 14dp 外边距 + 14dp 内边距），关闭按钮自带触控留白
                Modifier.fillMaxWidth().padding(start = 28.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("影棚", style = MaterialTheme.typography.titleLarge)
                    Text("${studios.size} 家 · 公开目录", style = MaterialTheme.typography.bodySmall, color = SecondaryLabel)
                }
                IconButtonSmall(Lucide.X, SecondaryLabel, "关闭影棚列表", onClose)
            }
            if (studios.isEmpty()) {
                Text(
                    "目录还没有收录影棚。",
                    Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().navigationBarsPadding(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(studios, key = { it.id }) { studio ->
                        Column(
                            Modifier.fillMaxWidth().mapPanel().pressable { onOpen(studio) }.padding(14.dp),
                        ) {
                            Text(
                                studio.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOf(studio.kind.label, studio.address).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudioCard(
    studio: Studio,
    distanceMeters: Double?,
    starred: Boolean,
    today: LocalDate,
    onDetail: () -> Unit,
    onNavigate: () -> Unit,
    onClose: () -> Unit,
    onToggleStar: () -> Unit,
) {
    var expanded by remember(studio.id) { mutableStateOf(false) }
    val stale = StudioDirectory.isStale(studio, today)
    Column(Modifier.fillMaxWidth().mapPanel().padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(studio.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    Badge(studio.kind.label)
                    if (studio.sample) Badge("示例")
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(
                        distanceMeters?.let(StudioDirectory::approxDistance),
                        studio.areaSqm?.let { "$it ㎡" },
                        studio.ceilingM?.let { "层高 ${it}m" },
                    ).joinToString(" · ").ifEmpty { studio.address },
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryLabel,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    updatedLine(studio, today),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (stale) MaterialTheme.colorScheme.error else SecondaryLabel,
                )
            }
            IconButtonSmall(
                icon = if (starred) Icons.Rounded.Star else Lucide.Star,
                tint = if (starred) Accent else SecondaryLabel,
                description = if (starred) "取消收藏" else "收藏",
                onClick = onToggleStar,
            )
            IconButtonSmall(
                icon = if (expanded) Lucide.ChevronDown else Lucide.ChevronUp,
                tint = SecondaryLabel,
                description = if (expanded) "收起档案" else "展开档案",
                onClick = { expanded = !expanded },
            )
            IconButtonSmall(Lucide.X, SecondaryLabel, "关闭影棚卡片", onClose)
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Text(
                listOfNotNull(
                    studio.areaSqm?.let { "$it ㎡" },
                    studio.ceilingM?.let { "层高 $it m" },
                    studio.cycWall.ifBlank { null },
                    studio.power.ifBlank { null },
                ).joinToString(" · ").ifBlank { "规格未提供" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (studio.priceNote.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(studio.priceNote, style = MaterialTheme.typography.bodySmall, color = SecondaryLabel)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                listOf(studio.address, studio.floor).filter { it.isNotBlank() }.joinToString(" "),
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryLabel,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (studio.entrance.isNotBlank()) {
                Text(studio.entrance, style = MaterialTheme.typography.labelSmall, color = SecondaryLabel)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IosSecondaryButton(onClick = onDetail, modifier = Modifier.weight(1f)) { Text("详情") }
            IosButton(onClick = onNavigate, modifier = Modifier.weight(1f)) {
                Icon(Lucide.Navigation2, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("导航")
            }
        }
    }
}

@Composable
internal fun StudioDetailOverlay(
    studio: Studio,
    starred: Boolean,
    distanceMeters: Double?,
    today: LocalDate,
    onBack: () -> Unit,
    onToggleStar: () -> Unit,
) {
    val context = LocalContext.current
    val stale = StudioDirectory.isStale(studio, today)
    BackHandler(onBack = onBack)
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButtonSmall(Lucide.ChevronLeft, MaterialTheme.colorScheme.onSurface, "返回地图", onBack)
                Column(Modifier.weight(1f)) {
                    Text(studio.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(studio.kind.label, distanceMeters?.let(StudioDirectory::approxDistance)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                    )
                }
                IconButtonSmall(
                    icon = if (starred) Icons.Rounded.Star else Lucide.Star,
                    tint = if (starred) Accent else SecondaryLabel,
                    description = if (starred) "取消收藏" else "收藏",
                    onClick = onToggleStar,
                )
            }

            Column(
                Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (studio.sample) {
                    Notice("示例数据（虚构），只在调试包里出现，不是真实影棚。")
                }
                if (stale) {
                    Notice("这条信息超过半年没有核对，价格、营业状态可能已变，去之前先联系确认。")
                }

                Section("规格") {
                    Line(listOfNotNull(
                        studio.areaSqm?.let { "$it ㎡" },
                        studio.ceilingM?.let { "层高 $it m" },
                        studio.cycWall.ifBlank { null },
                    ).joinToString("   ").ifBlank { "未提供" })
                    if (studio.power.isNotBlank()) Line(studio.power)
                    val extras = listOfNotNull(
                        "有自然光".takeIf { studio.naturalLight },
                        "可租器材".takeIf { studio.gearRental },
                        studio.parking.ifBlank { null },
                    )
                    if (extras.isNotEmpty()) Line(extras.joinToString(" · "))
                }

                Section("价格") {
                    Line(studio.priceNote.ifBlank { "价格请咨询" })
                    Text(
                        updatedLine(studio, today),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (stale) MaterialTheme.colorScheme.error else SecondaryLabel,
                    )
                }

                Section("位置") {
                    Line(listOf(studio.address, studio.floor).filter { it.isNotBlank() }.joinToString(" "))
                    if (studio.entrance.isNotBlank()) Line(studio.entrance, muted = true)
                    ActionRow {
                        Action(Lucide.Navigation2, "导航") { openExternalNavigation(context, studio.name, studio.lat, studio.lng) }
                        Action(Lucide.Copy, "复制地址") { copy(context, "${studio.address} ${studio.floor}".trim()) }
                    }
                }

                if (studio.phone.isNotBlank() || studio.bookingUrl.isNotBlank()) {
                    Section("联系") {
                        ActionRow {
                            // 只打开拨号盘，由用户自己按拨打
                            if (studio.phone.isNotBlank()) Action(Lucide.Phone, studio.phone) {
                                open(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(studio.phone)}")))
                            }
                            if (studio.bookingUrl.isNotBlank()) Action(Lucide.ExternalLink, "预约页面") {
                                open(context, Intent(Intent.ACTION_VIEW, Uri.parse(studio.bookingUrl)))
                            }
                        }
                    }
                }

                Section("信息来源") {
                    val source = studio.source
                    Line(
                        "${source.type.label} · ${source.name}" +
                            (source.authorizedAt?.let { "（授权于 $it）" } ?: ""),
                        muted = true,
                    )
                    if (source.type == StudioSourceType.PUBLIC) ActionRow {
                        Action(Lucide.ExternalLink, "查看出处") { open(context, Intent(Intent.ACTION_VIEW, Uri.parse(source.url))) }
                    }
                    ActionRow {
                        Action(null, "信息有误") { shareCorrection(context, studio, takedown = false) }
                        Action(null, "申请下架") { shareCorrection(context, studio, takedown = true) }
                    }
                    Text(
                        "纠错与下架通过系统分享发给目录维护者，App 本身不上传任何内容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryLabel,
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun updatedLine(studio: Studio, today: LocalDate): String =
    "信息核对于 ${studio.updatedAt}" + if (StudioDirectory.isStale(studio, today)) " · 可能已过期" else ""

@Composable
private fun Badge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = SecondaryLabel,
        modifier = Modifier.clip(LovelyTokens.TagShape).background(Fill2).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().clip(LovelyTokens.FieldShape).background(Fill2).padding(12.dp),
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = SecondaryLabel)
        content()
    }
}

@Composable
private fun Line(text: String, muted: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (muted) SecondaryLabel else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ActionRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector?, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(LovelyTokens.SmallTagShape).background(Fill2).pressable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(15.dp), tint = Accent)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("地址", text))
}

/** 由用户在系统分享面板里选收件方；不预设收件人、不自动发送。 */
private fun shareCorrection(context: Context, studio: Studio, takedown: Boolean) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, StudioDirectory.correctionText(studio, takedown))
    open(context, Intent.createChooser(send, if (takedown) "申请下架" else "反馈信息有误"))
}
