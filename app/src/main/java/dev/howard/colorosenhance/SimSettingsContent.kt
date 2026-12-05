package dev.howard.colorosenhance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.howard.simpinautounlock.management.SimManagementController

/** Only credential-free controller state is observed; PIN input is transient and never saveable. */
@Composable
fun SimSettingsContent(app: EnhanceApplication) {
    val controller = remember(app) { app.simManagement() }
    var snapshot by remember(controller) { mutableStateOf(controller.snapshot()) }
    var editingSlot by remember { mutableStateOf<Int?>(null) }
    // -1 represents both slots; this state contains no credentials.
    var clearTarget by remember { mutableStateOf<Int?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(controller, lifecycleOwner) {
        val observer = SimManagementController.Observer { snapshot = it }
        var observing = false
        fun start() {
            if (observing) return
            observing = true
            controller.addObserver(observer)
            controller.refresh()
        }
        fun stop() {
            if (observing) {
                observing = false
                controller.removeObserver(observer)
            }
            editingSlot = null
            clearTarget = null
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> start()
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) start()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            stop()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (snapshot.message().isNotBlank()) {
            Text(
                text = snapshot.message(),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                color = SettingsColors.onSurfaceVariantSummary,
                fontSize = 14.sp,
            )
        }
        snapshot.slots().forEach { slot ->
            val presentation = slot.presentation()
            Card(modifier = Modifier.fillMaxWidth().testTag("sim_slot_${slot.slotId()}")) {
                BasicComponent(title = "卡槽 ${slot.slotId() + 1}", summary = presentation.displayText())
                if (presentation.pendingWarningVisible())
                    Text("配置已暂存，完成首次导入前请勿换卡或交换卡槽。",
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 13.sp, color = SettingsColors.primary)
                if (slot.message().isNotBlank())
                    Text(slot.message(), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        fontSize = 13.sp, color = if (slot.error()) SettingsColors.error else SettingsColors.onSurfaceVariantSummary)
                SwitchPreference(
                    title = "开机自动解锁此 SIM",
                    summary = if (slot.busy()) "正在处理…" else null,
                    checked = presentation.toggleState(),
                    onCheckedChange = { controller.setEnabled(slot.slotId(), it) },
                    enabled = presentation.toggleEnabled() && !slot.busy(),
                    modifier = Modifier.testTag("sim_slot_${slot.slotId()}_enabled"),
                )
                BasicComponent(title = presentation.pinActionTitle(), onClick = {
                    editingSlot = slot.slotId()
                }, enabled = !slot.busy(), modifier = Modifier.testTag("sim_slot_${slot.slotId()}_save"))
                BasicComponent(title = "清除此卡槽的 PIN 配置", onClick = { clearTarget = slot.slotId() },
                    enabled = presentation.clearEnabled() && !slot.busy(),
                    modifier = Modifier.testTag("sim_slot_${slot.slotId()}_clear"))
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = "关闭开关不会重新锁定已解锁的 SIM。每张卡每次开机最多自动验证一次，失败或超时后保留手动输入。",
                    fontSize = 13.sp,
                    color = SettingsColors.onSurfaceVariantSummary,
                )
                TextButton(
                    text = "清除所有卡槽配置",
                    onClick = { clearTarget = -1 },
                    enabled = snapshot.slots().none { it.busy() } && snapshot.slots().any { it.presentation().clearEnabled() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sim_clear_all"),
                )
            }
        }
    }

    val editing = snapshot.slots().firstOrNull { it.slotId() == editingSlot }
    if (editing != null) SimPinDialog(
        slot = editing.slotId(),
        action = editing.presentation().pinActionTitle(),
        onDismiss = { editingSlot = null },
        enabled = !editing.busy(),
        onSave = { pin, confirmation ->
            val current = controller.snapshot().slots().firstOrNull { it.slotId() == editing.slotId() }
            if (current != null && !current.busy()) controller.save(editing.slotId(), pin, confirmation)
        },
    )

    WindowDialog(
        show = clearTarget != null,
        title = if (clearTarget == -1) "清除所有卡槽配置" else "清除卡槽 ${(clearTarget ?: 0) + 1} 配置",
        summary = if (clearTarget == -1) "将删除两个卡槽已保存的 PIN 和暂存配置。已解锁的 SIM 不会被重新锁定。"
        else "将删除此卡槽已保存的 PIN 和暂存配置。已解锁的 SIM 不会被重新锁定。",
        onDismissRequest = { clearTarget = null },
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(text = "取消", onClick = { clearTarget = null }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
            TextButton(
                text = "清除",
                onClick = {
                    val target = clearTarget
                    clearTarget = null
                    if (target == -1) {
                        if (controller.snapshot().slots().none { it.busy() }) controller.clearAll()
                    } else if (target != null) {
                        val current = controller.snapshot().slots().firstOrNull { it.slotId() == target }
                        if (current != null && !current.busy() && current.presentation().clearEnabled()) controller.clear(target)
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
        }
    }
}
