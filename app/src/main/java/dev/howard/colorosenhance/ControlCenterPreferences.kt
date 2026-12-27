package dev.howard.colorosenhance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig
import dev.howard.colorosenhance.controlcenter.FreeTileProfiles

@Composable
internal fun GlassSwitch(title: String, summary: String?, tip: String?, checked: Boolean,
                         enabled: Boolean, toggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val modifier = Modifier.testTag(ControlCenterConfig.TILE_GLASS)
    val primary = SettingsColors.primary
    val foreground = SettingsColors.onSurface.copy(alpha = if (enabled) 1f else .45f)
    SwitchHeader(checked, toggle, enabled, modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(SettingsCatalog.displayLabel(context, "控制中心"), Modifier.align(Alignment.CenterVertically),
                    color = foreground, fontSize = 16.sp)
                Text(SettingsCatalog.displayLabel(context, "实验版"),
                    Modifier.align(Alignment.CenterVertically).background(primary.copy(alpha = .1f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = if (enabled) primary else foreground, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            Text(summary ?: SettingsCatalog.displayLabel(context, "磁贴、媒体卡、滑条和详情页。"),
                color = SettingsColors.onSurfaceVariantSummary, fontSize = 13.sp)
        }
        if (tip != null) SettingTip(title, tip)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TileLayoutSheet(actions: List<FreeTileProfiles.Action>, dismiss: () -> Unit, choose: (FreeTileProfiles.Action) -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SettingsColors.surface, contentColor = SettingsColors.onSurface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = SettingsPageGutter).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(SettingsCatalog.displayLabel(context, "布局管理"), Modifier.align(Alignment.CenterHorizontally),
                fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            actions.groupBy { it == FreeTileProfiles.Action.COPY }.forEach { (copy, group) ->
                SectionHeading(SettingsCatalog.displayLabel(context, if (copy) "布局同步" else "重置布局"))
                Card(Modifier.fillMaxWidth()) {
                    group.forEach { action ->
                        val label = if (action == FreeTileProfiles.Action.ALL) "全部对齐到原厂布局" else action.title
                        BasicComponent(SettingsCatalog.displayLabel(context, label),
                            modifier = Modifier.testTag("layout_" + action.name),
                            endActions = { Text("›") }, onClick = { choose(action) })
                    }
                }
            }
            TextButton(LocalizedText.fromModule(context, R.string.cancel, "取消"), dismiss, Modifier.fillMaxWidth())
        }
    }
}
