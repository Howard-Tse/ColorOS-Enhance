package dev.howard.colorosenhance.icons

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import dev.howard.colorosenhance.BasicComponent
import dev.howard.colorosenhance.Card
import dev.howard.colorosenhance.SectionHeading
import dev.howard.colorosenhance.SettingsAppListGutter
import dev.howard.colorosenhance.SettingsColors
import dev.howard.colorosenhance.SettingsIcon
import dev.howard.colorosenhance.TextButton
import dev.howard.colorosenhance.Text
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.isActive

private data class OrderInsertion(val index: Int, val lineY: Float)

private class OrderColumn(val onLeft: Boolean, val list: LazyListState) {
    var bounds by mutableStateOf(Rect.Zero)

    fun containsX(x: Float) = !bounds.isEmpty && x >= bounds.left && x < bounds.right

    fun slotAt(point: Offset): String? {
        val y = point.y - bounds.top
        return list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.key as? String
    }

    fun insertion(point: Offset, moving: String, slots: List<String>): OrderInsertion {
        val y = point.y - bounds.top
        val visible = list.layoutInfo.visibleItemsInfo
        val next = visible.firstOrNull { y < it.offset + it.size / 2f }
        val last = visible.lastOrNull()
        val index = next?.index ?: last?.let { it.index + 1 } ?: 0
        var lineY = next?.offset ?: last?.let { it.offset + it.size } ?: 0
        val normalizedIndex = if (slots.indexOf(moving) in 0 until index) index - 1 else index
        val first = if (onLeft) 1 else 0
        val end = slots.size - (if (onLeft) 0 else 1) - (if (moving in slots) 1 else 0)
        if (normalizedIndex < first) visible.firstOrNull { it.index == 0 }?.let { lineY = it.offset + it.size }
        if (normalizedIndex > end) visible.lastOrNull { it.index == slots.lastIndex }?.let { lineY = it.offset }
        return OrderInsertion(normalizedIndex.coerceIn(first, end), lineY.toFloat())
    }

    fun scrollDirection(y: Float, edge: Float): Float {
        val zone = edge.coerceAtMost(bounds.height / 2)
        if (zone <= 0f) return 0f
        val fromTop = ((bounds.top + zone - y) / zone).coerceIn(0f, 1f)
        val fromBottom = ((y - bounds.bottom + zone) / zone).coerceIn(0f, 1f)
        return fromBottom - fromTop
    }
}

@Composable
internal fun IconOrderContent(current: IconOrder, slots: List<String>, modifier: Modifier = Modifier,
                              writable: Boolean = true, save: (String) -> Unit) {
    // Keep saved slots from other firmware versions without offering empty rows.
    val available = remember(slots) { slots.toSet() }
    val localizedContext = androidx.compose.ui.platform.LocalContext.current
    var draft by rememberSaveable(current.encode(), slots) { mutableStateOf<String?>(null) }
    val order = remember(current, slots, draft) { (draft?.let(IconOrder::decode) ?: current).forEditor(slots) }
    val leftState = rememberLazyListState()
    val rightState = rememberLazyListState()
    val left = remember(leftState) { OrderColumn(true, leftState) }
    val right = remember(rightState) { OrderColumn(false, rightState) }
    val columns = remember(left, right) { listOf(left, right) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var moving by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    val hovered by remember(columns) {
        derivedStateOf {
            moving?.let { slot -> columns.firstOrNull { it.containsX(pointer.x) && IconOrder.canMove(slot, it.onLeft) } }
        }
    }
    val edge = with(LocalDensity.current) { 44.dp.toPx() }
    val maxScrollSpeed = with(LocalDensity.current) { 640.dp.toPx() }

    fun visibleSlots(column: OrderColumn) = order.editorRows(column.onLeft, available)
    fun move(slot: String, column: OrderColumn, index: Int): Boolean {
        val next = order.moveVisible(slot, column.onLeft, index, available)
        if (writable && next != order) draft = next.encode()
        return true
    }
    val drop by rememberUpdatedState<(String, OrderColumn, Offset) -> Unit>({ slot, column, point ->
        move(slot, column, column.insertion(point, slot, visibleSlots(column)).index)
    })

    LaunchedEffect(moving, edge, maxScrollSpeed) {
        if (moving == null) return@LaunchedEffect
        var previousFrame = withFrameNanos { it }
        while (isActive) {
            val frame = withFrameNanos { it }
            val seconds = (frame - previousFrame).coerceAtMost(32_000_000L) / 1_000_000_000f
            previousFrame = frame
            val column = hovered ?: continue
            val direction = column.scrollDirection(pointer.y, edge)
            if (direction != 0f) column.list.scrollBy(direction * maxScrollSpeed * seconds)
        }
    }

    Column(modifier.fillMaxSize().padding(horizontal = SettingsAppListGutter).navigationBarsPadding()) {
        Text(dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "长按拖动图标可调整顺序。通知图标仅可在左侧排序，时钟和电池位置固定。"),
            Modifier.padding(horizontal = 6.dp, vertical = 8.dp), color = SettingsColors.onSurfaceVariantSummary)
        Box(Modifier.fillMaxWidth().weight(1f)) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxSize()
                    .onGloballyPositioned { origin = it.positionInRoot() }
                    .pointerInput(columns, writable) {
                        if (!writable) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val hold = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                            pointer = origin + hold.position
                            val slot = columns.firstOrNull { it.bounds.contains(pointer) }?.slotAt(pointer)
                                ?: return@awaitEachGesture
                            if (!IconOrder.sortable(slot)) return@awaitEachGesture
                            moving = slot
                            try {
                                // After the hold, consume before either lazy column can start scrolling.
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == hold.id } ?: break
                                    if (change.isConsumed || event.changes.any { it.id != hold.id && it.pressed }) break
                                    pointer = origin + change.position
                                    change.consume()
                                    if (!change.pressed) {
                                        val column = hovered
                                        if (column != null) drop(slot, column, pointer)
                                        break
                                    }
                                }
                            } finally {
                                moving = null
                            }
                        }
                    }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (column in columns) {
                        val items = visibleSlots(column)
                        val other = if (column.onLeft) right else left
                        Column(Modifier.weight(1f)) {
                            SectionHeading(if (column.onLeft) dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "左侧") else dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "右侧"))
                            Card(Modifier.fillMaxWidth().weight(1f)) {
                                val color = if (hovered == column) SettingsColors.secondaryContainer else SettingsColors.surface
                                val indicatorColor = SettingsColors.primary
                                LazyColumn(Modifier.fillMaxSize().background(color)
                                    .drawWithContent {
                                        drawContent()
                                        val slot = moving
                                        if (slot != null && hovered == column && size.height > 4.dp.toPx()) {
                                            val inset = 2.dp.toPx()
                                            val y = column.insertion(pointer, slot, items).lineY.coerceIn(inset, size.height - inset)
                                            drawLine(indicatorColor, Offset(8.dp.toPx(), y),
                                                Offset(size.width - 8.dp.toPx(), y), 3.dp.toPx(), StrokeCap.Round)
                                        }
                                    }
                                    .onGloballyPositioned { column.bounds = it.boundsInRoot() }, state = column.list) {
                                    itemsIndexed(items, key = { _, slot -> slot }) { index, slot ->
                                        val sortable = IconOrder.sortable(slot)
                                        val actions = if (!writable || !sortable) emptyList() else buildList {
                                            val first = if (column.onLeft) 1 else 0
                                            val last = items.lastIndex - if (column.onLeft) 0 else 1
                                            if (index > first) add(CustomAccessibilityAction(dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "向前移动")) { move(slot, column, index - 1) })
                                            if (index < last) add(CustomAccessibilityAction(dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "向后移动")) { move(slot, column, index + 1) })
                                            if (IconOrder.canMove(slot, other.onLeft)) {
                                                add(CustomAccessibilityAction(if (column.onLeft) dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "移到右侧") else dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "移到左侧")) {
                                                    move(slot, other, 0)
                                                })
                                            }
                                        }
                                        BasicComponent(StatusIconCatalog.label(localizedContext, slot),
                                            modifier = Modifier.background(if (moving == slot) SettingsColors.control else color)
                                                .semantics { customActions = actions },
                                            endActions = {
                                                if (sortable) SettingsIcon("drag_handle", null, Modifier.size(16.dp))
                                                else Text(dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "固定"), color = SettingsColors.onSurfaceVariantSummary)
                                            })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(dev.howard.colorosenhance.SettingsCatalog.displayLabel(localizedContext, "恢复原厂顺序"), { draft = "" }, Modifier.weight(1f), enabled = writable)
            TextButton(androidx.compose.ui.res.stringResource(dev.howard.colorosenhance.R.string.save), { draft?.let(save) }, Modifier.weight(1f), enabled = writable && draft != null)
        }
    }
}
