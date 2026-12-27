package dev.howard.colorosenhance

import android.graphics.Color
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.icons.*

@Composable
internal fun IconThumbnail(renderer: IconPreviewRenderer, styles: IconStyles, slot: String, state: String, modifier: Modifier) {
    val mark = remember(renderer, styles, slot, state) { renderer.mark(styles, slot, state, previewLevel(slot, state), false) }
    val ink = SettingsColors.onSurface.toArgb()
    val originalColor = styles.image(slot, state)?.tint() == false || IconParts.parts(slot, state).any {
        IconParts.visible(styles, slot, state, it) && IconParts.resolve(styles, slot, state, it)?.tint() == false
    }
    // A mid-tone backing keeps both white and black original-colour artwork visible.
    val background = if (originalColor) Modifier.background(androidx.compose.ui.graphics.Color(0xFF85888E),
        RoundedCornerShape(6.dp)).padding(3.dp) else Modifier
    Canvas(modifier.then(background)) {
        val h = minOf(size.height, size.width / mark.aspect(), (mark.height() * 1.65f).dp.toPx())
        val w = h * mark.aspect()
        mark.draw(drawContext.canvas.nativeCanvas, RectF(center.x-w/2, center.y-h/2, center.x+w/2, center.y+h/2), ink)
    }
}

internal fun previewLevel(slot: String, state: String) = when {
    SpeedStyle.slot(slot) -> 2
    slot != "battery" -> 72
    state == "low" -> 15
    state == "charging" -> 86
    state == "full" -> 100
    state == "paused" -> 80
    state == "lowpower" -> 42
    else -> 68
}

private fun shortState(context: android.content.Context, slot: String, key: String) = when (slot) {
    "stacked_mobile" -> key.uppercase().replace("-", " / ")
    "wifi" -> if (key == "warning") "网络异常" else stateTitle(context, slot, key)
    "bluetooth" -> when (key) {
        "idle" -> "未连接"
        "connected" -> "设备"
        "device_power" -> "设备＋电量"
        "headphones" -> "耳机"
        "headphones_power" -> "耳机＋电量"
        "transfer" -> "传输"
        else -> stateTitle(context, slot, key)
    }
    else -> stateTitle(context, slot, key)
}.let { SettingsCatalog.displayLabel(context, it) }

@Composable
internal fun IconStateGrid(renderer: IconPreviewRenderer, styles: IconStyles, slot: String, states: List<String>,
                           selected: String, onCollapse: () -> Unit = {}, choose: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var expanded by rememberSaveable(slot) { mutableStateOf(false) }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val cell = if (slot == "bluetooth" || slot == "stacked_mobile") 98 else 78
        val columns = (maxWidth.value / (cell * fontScale)).toInt().coerceIn(2, 6).coerceAtMost(states.size)
        val limit = columns * 2
        val collapsible = states.size > 9 && states.size > limit
        val visible = if (expanded || !collapsible) states else {
            // Keep the selected state visible without moving any other tile while browsing.
            if (states.indexOf(selected) < limit) states.take(limit) else states.take(limit - 1) + selected
        }
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            visible.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    row.forEach { key ->
                        key(key) {
                            val chosen = selected == key
                            val shape = RoundedCornerShape(12.dp)
                            val source = IconStyleCatalog.source(styles, slot, key)
                            val ink = if (chosen) SettingsColors.primary else SettingsColors.onSurface
                            val border = if (chosen) Modifier.border(1.5.dp, ink, shape) else Modifier
                            Column(Modifier.weight(1f).clip(shape)
                                .background(if (chosen) ink.copy(alpha = .10f) else SettingsColors.control)
                                .then(border).selectable(chosen, role = Role.RadioButton, onClick = {
                                    choose(key)
                                    if (collapsible && expanded) {
                                        expanded = false
                                        onCollapse()
                                    }
                                })
                                .semantics { contentDescription = stateTitle(context, slot, key) }
                                .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                IconThumbnail(renderer, styles, slot, key, Modifier.size(52.dp, 28.dp))
                                Text(shortState(context, slot, key), fontSize = 13.sp, color = ink,
                                    fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                                Text(SettingsCatalog.displayLabel(context, source), fontSize = 11.sp, color = if (source == "已导入") SettingsColors.primary
                                    else SettingsColors.onSurfaceVariantSummary)
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (collapsible) TextButton(if (expanded) SettingsCatalog.displayLabel(context, "收起状态")
                else androidx.compose.ui.res.pluralStringResource(R.plurals.icon_expand_states, states.size, states.size),
                {
                    expanded = !expanded
                    if (!expanded) onCollapse()
                }, Modifier.fillMaxWidth())
        }
    }
}

internal val signalScenarios = IconArtwork.SignalPreview.values()
internal val networkScenarios = listOf("Wi-Fi", "5G", "5GA", "5G+", "4G", "LTE", "5GUC", "5GUW", "Wi-Fi · 互联网不可用")
internal val powerScenarios = BatteryPreview.SAMPLES.map { it.title() }

@Composable
internal fun IconPreviewPanel(renderer: IconPreviewRenderer, styles: IconStyles, slot: String, state: String,
                              level: Int, combo: Boolean, toggleCombo: (() -> Unit)?, signal: Int,
                              network: Int, power: BatteryState, compact: Boolean, followSelection: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var zoom by rememberSaveable { mutableStateOf(true) }
    val source = IconStyleCatalog.source(styles, slot, state)
    val animate = slot == "bluetooth" && state == "transfer" && IconParts.pulse(styles)
    var dim by remember { mutableStateOf(false) }
    LaunchedEffect(animate) {
        dim = false
        while (animate) {
            kotlinx.coroutines.delay(500)
            dim = !dim
        }
    }
    val sample = remember(renderer, styles, slot, state, level, dim) { renderer.mark(styles, slot, state, level, dim) }
    val showPower = combo || slot == "battery" && IconParts.compose(styles, slot, state)
    val transition = remember(renderer, combo, showPower) {
        if (showPower) renderer.transition().also { it.advance(power, styles, combo, 0, 0f) } else null
    }
    val frame = remember { mutableLongStateOf(0) }
    LaunchedEffect(transition, power, styles) {
        if (transition == null) return@LaunchedEffect
        do {
            val moving = withFrameMillis { now ->
                val active = transition.advance(power, styles, combo, now, android.animation.ValueAnimator.getDurationScale())
                frame.longValue++
                active
            }
        } while (moving)
    }
    val title = if (combo) SettingsCatalog.displayLabel(context, "iOS 27 组合预览") else {
        val label = SettingsCatalog.displayLabel(context, if (source == IconStyleCatalog.STOCK) "原厂示意" else source)
        if (state == "default") label else shortState(context, slot, state) + " · " + label
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, maxLines = 2, fontWeight = FontWeight.Medium)
            if (toggleCombo != null) Text(SettingsCatalog.displayLabel(context, if (combo) "单项" else "组合"), Modifier.clickable(role = Role.Button,
                onClick = toggleCombo).padding(10.dp, 12.dp), color = SettingsColors.primary, fontSize = 14.sp)
            Text(if (zoom) "2×" else "1×", Modifier.clickable(role = Role.Button) { zoom = !zoom }
                .padding(10.dp, 12.dp), color = SettingsColors.primary, fontSize = 14.sp)
        }
        Canvas(Modifier.fillMaxWidth().height(if (compact) 48.dp else if (combo) 110.dp else 80.dp)
            .clickable(onClickLabel = SettingsCatalog.displayLabel(context, "切换预览倍率")) { zoom = !zoom }) {
            // Read in the draw phase so an animation doesn't recompose the settings page.
            if (transition != null) frame.longValue
            val canvas = drawContext.canvas.nativeCanvas
            val scale = density * if (zoom) 2f else 1f
            val vertical = combo && !compact
            val w = if (vertical) size.width else size.width/2
            val h = if (vertical) size.height/2 else size.height
            for (i in 0..1) {
                val x = if (vertical) 0f else i*w
                val y = if (vertical) i*h else 0f
                val color = if (i == 0) Color.BLACK else Color.WHITE
                clipRect(x, y, x+w, y+h) {
                    canvas.drawColor(if (i == 0) Color.WHITE else Color.BLACK)
                    if (combo) {
                        val saved = canvas.save()
                        try {
                            canvas.translate(x, y)
                            renderer.combination(canvas, w/2, h/2, scale, color, signalScenarios[signal],
                                networkScenarios[network], checkNotNull(transition), if (followSelection) slot else "", state)
                        } finally { canvas.restoreToCount(saved) }
                    } else {
                        val style = styles.style(slot)
                        val dx = (style.left() - style.right()) * scale/2
                        val dy = style.offset() * scale
                        val height = sample.height() * scale * style.size()/100
                        val width = height * sample.aspect()
                        val fit = minOf(1f, (w - 8.dp.toPx())/(width + 2*kotlin.math.abs(dx)),
                            (h - 6.dp.toPx())/(height + 2*kotlin.math.abs(dy)))
                        val cx = x + w/2 + dx*fit
                        val cy = y + h/2 + dy*fit
                        val rect = RectF(cx - width*fit/2, cy - height*fit/2, cx + width*fit/2, cy + height*fit/2)
                        if (transition != null) renderer.drawBattery(canvas, rect, color, transition)
                        else sample.draw(canvas, rect, color)
                    }
                }
            }
        }
    }
}
