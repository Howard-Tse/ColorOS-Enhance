package dev.howard.colorosenhance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.icons.IconStyleCatalog
import dev.howard.colorosenhance.icons.IconPreviewRenderer
import dev.howard.colorosenhance.icons.IconStyles
import dev.howard.colorosenhance.icons.StatusIconConfig

@Composable
internal fun IconSearchAction(active: Boolean, toggle: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = toggle),
        contentAlignment = Alignment.Center) {
        if (active) SettingsIcon("close", "退出搜索") else SettingsIcon("search", "搜索图标")
    }
}

@Composable
internal fun IconSection(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }.padding(start = 12.dp, end = 12.dp),
        color = SettingsColors.onSurfaceVariantSummary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

private val sections = listOf("网络与电量", "连接与设备", "系统状态", "其他系统图标")

@Composable
private fun PresetAction(label: String, ios: Boolean, enabled: Boolean, modifier: Modifier, preset: (Boolean) -> Unit) {
    val color = if (ios) SettingsColors.primary else SettingsColors.onSurface
    Box(modifier.clip(RoundedCornerShape(15.dp))
        .background(if (ios) color.copy(alpha = .12f) else SettingsColors.control)
        .clickable(enabled = enabled, role = Role.Button) { preset(ios) }
        .heightIn(min = 48.dp).padding(horizontal = 6.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Text(label, color = color.copy(alpha = if (enabled) 1f else .45f), fontWeight = FontWeight.Medium, fontSize = 15.sp)
    }
}

@Composable
internal fun IconStyleList(modifier: Modifier, slots: List<String>, preview: IconPreviewRenderer,
                           styles: IconStyles, searching: Boolean, enabled: Boolean, active: Boolean,
                           shadeSlots: List<String>, display: StatusIconConfig, startInShade: Boolean,
                           changeDisplay: (String, Int) -> Unit,
                           toggle: (Boolean) -> Unit, preset: (Boolean) -> Unit, open: (String) -> Unit,
                           animation: Int = 0, changeAnimation: (Int) -> Unit = {}) {
    var shade by rememberSaveable { mutableStateOf(startInShade) }
    var query by rememberSaveable(searching) { mutableStateOf("") }
    val visibleSlots = if (shade) shadeSlots else slots
    val groups = remember(visibleSlots, query) {
        visibleSlots.filter { IconStyleCatalog.matches(it, query) }.groupBy(IconStyleCatalog::group)
    }
    val main = rememberLazyListState()
    val visibility = rememberLazyListState()
    val results = rememberLazyListState()
    Column(modifier.imePadding()) {
        SettingsTabs(listOf("图标样式", "显示方式"), if (shade) 1 else 0, {
            shade = it == 1
            if (searching) results.requestScrollToItem(0)
        }, Modifier.padding(horizontal = SettingsPageGutter, vertical = 6.dp))
        if (searching) SettingsSearchBar(query, {
            query = it
            results.requestScrollToItem(0)
        }, "搜索图标或规则", Modifier.padding(horizontal = SettingsPageGutter, vertical = 8.dp))
        LazyColumn(Modifier.weight(1f), state = if (searching) results else if (shade) visibility else main,
            contentPadding = PaddingValues(SettingsPageGutter, 8.dp, SettingsPageGutter,
                24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())) {
            if (!searching) item("master") {
                Card(Modifier.fillMaxWidth()) {
                    SwitchPreference(active, toggle, "启用状态栏图标增强", enabled = enabled,
                        summary = if (shade) "仅下拉后显示 ${display.shadeOnly().size} 项，始终隐藏 ${display.hidden().size} 项。锁屏按「锁屏沿用图标隐藏规则」处理。"
                            else "状态栏、锁屏和下拉面板共用设置。应用通知图标保持原样。")
                    if (shade) {
                        SettingsChoice("仅下拉后显示的动画", StatusIconConfig.ANIMATIONS, animation, changeAnimation,
                            enabled = enabled && active)
                        return@Card
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        if (maxWidth.value / LocalDensity.current.fontScale < 266f) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PresetAction("一键套用 iOS 27", true, enabled, Modifier.fillMaxWidth(), preset)
                                PresetAction("切回原厂样式", false, enabled, Modifier.fillMaxWidth(), preset)
                            }
                        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PresetAction("一键套用 iOS 27", true, enabled, Modifier.weight(1.1f), preset)
                            PresetAction("切回原厂样式", false, enabled, Modifier.weight(1f), preset)
                        }
                    }
                    Text("套装包含网络整合、双卡堆叠、隐藏四项角标和电池内显。切换时保留导入图片、手动调整、排序和下拉显示规则。", Modifier.padding(16.dp, 12.dp),
                        color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
                }
            }
            if (groups.isEmpty()) item { BasicComponent("未找到匹配的图标", "试试「电量」「角标」或「耳机」。") }
            sections.forEachIndexed { group, title ->
                val rows = groups[group] ?: return@forEachIndexed
                item("group/$group") {
                    IconSection(if (shade && group == 0) "时钟、网络与电量" else title,
                        Modifier.padding(top = 18.dp, bottom = 8.dp))
                }
                itemsIndexed(rows, key = { _, slot -> "slot/$slot" }) { index, slot ->
                    val top = if (index == 0) 20.dp else 0.dp
                    val bottom = if (index == rows.lastIndex) 20.dp else 0.dp
                    val row = Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
                        .background(SettingsColors.card)
                    if (shade) {
                        Row(row.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            val icon = Modifier.size(40.dp, 30.dp)
                            if (slot == "clock") Box(icon, contentAlignment = Alignment.Center) {
                                Text("9:41", fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            } else {
                                val sample = remember(styles, slot) { IconStyleCatalog.sample(styles, slot) }
                                IconThumbnail(preview, styles, slot, sample.state(), icon)
                            }
                            Text(IconStyleCatalog.title(slot), Modifier.weight(1f).padding(horizontal = 8.dp), fontSize = 15.sp)
                            DisplayButtons(slot, display.display(slot), enabled && active, changeDisplay)
                        }
                        return@itemsIndexed
                    }
                    val sample = remember(styles, slot) { IconStyleCatalog.sample(styles, slot) }
                    val geometry = remember(styles, slot) { geometrySummary(styles.style(slot)) }
                    Row(row.clickable(role = Role.Button) { open(slot) }
                        .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconThumbnail(preview, styles, slot, sample.state(), Modifier.size(40.dp, 30.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(IconStyleCatalog.title(slot), fontSize = 16.sp)
                            val rule = display.display(slot)
                            if (rule != 0) Text(StatusIconConfig.DISPLAY[rule], color = SettingsColors.primary, fontSize = 12.sp)
                            if (slot == "dynamic_info") Text("人声突显等系统事件", color = SettingsColors.onSurfaceVariantSummary, fontSize = 12.sp)
                            if (geometry.isNotEmpty()) Text(geometry, color = SettingsColors.onSurfaceVariantSummary, fontSize = 12.sp)
                        }
                        Text(sample.label(), color = if (sample.count() > 0) SettingsColors.primary
                            else SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
                        SettingsIcon("expand", null, Modifier.size(18.dp).rotate(-90f))
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayButtons(slot: String, selected: Int, enabled: Boolean, select: (String, Int) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(14.dp)).background(SettingsColors.control).selectableGroup()) {
        listOf("系统", "仅下拉", "隐藏").forEachIndexed { index, title ->
            val chosen = index == selected
            val color = if (chosen) SettingsColors.primary else SettingsColors.onSurfaceVariantSummary
            Box(Modifier.testTag("display.$slot.$index").clip(RoundedCornerShape(14.dp))
                .background(color.copy(alpha = if (chosen) .14f else 0f))
                .selectable(chosen, enabled, Role.RadioButton) { if (!chosen) select(slot, index) }
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center) {
                Text(title, fontSize = 13.sp, color = color.copy(alpha = if (enabled) 1f else .45f))
            }
        }
    }
}

private fun geometrySummary(s: IconStyles.Style): String = buildList {
    fun dp(value: Float) = value.toString().removeSuffix(".0") + " dp"
    if (s.size() != 100) add(s.size().toString() + "%")
    if (s.left() != 0f) add("左 " + dp(s.left()))
    if (s.right() != 0f) add("右 " + dp(s.right()))
    if (s.offset() != 0f) add("偏移 " + dp(s.offset()))
}.joinToString(" · ")
