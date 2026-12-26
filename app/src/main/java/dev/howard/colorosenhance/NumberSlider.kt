package dev.howard.colorosenhance

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.settings.NativeNumberInput
import dev.howard.colorosenhance.navigation.BackGestureHeight
import dev.howard.colorosenhance.navigation.BackGesturePreview
import java.math.BigDecimal
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/** All callbacks use stored integers. The divisor applies only when displaying and parsing a value. */
internal data class NumberScale(
    val range: IntRange, val default: Int, val unit: String = "", val step: Int = 1, val divisor: Int = 1,
    val showPlus: Boolean = false
) {
    constructor(item: SettingsCatalog.Item) : this(
        item.min()..item.max(), item.valueDefault(), item.unit(), item.step(), item.divisor()
    )

    val steps get() = ((range.last - range.first) / step - 1).coerceAtLeast(0)
    fun align(value: Int) = (range.first + ((value.coerceIn(range) - range.first) / step.toFloat())
        .roundToInt() * step).coerceIn(range)
    fun decimal(value: Int): String = BigDecimal.valueOf(value.toLong())
        .divide(BigDecimal.valueOf(divisor.toLong())).stripTrailingZeros().toPlainString()
    fun label(value: Int) = (if (showPlus && value > 0) "+" else "") + decimal(value) + when (unit) {
        "" -> ""
        "%", "°" -> unit
        else -> " $unit"
    }
    fun parse(text: String) = NativeNumberInput.parse(text, range.first, range.last, step, divisor)
}

@Composable
internal fun NumberInputDialog(
    title: String, scale: NumberScale, value: Int, dismiss: () -> Unit, save: (Int) -> Unit
) {
    var input by rememberSaveable { mutableStateOf(scale.decimal(value)) }
    var error by rememberSaveable { mutableStateOf(false) }
    val range = "${scale.label(scale.range.first)} – ${scale.label(scale.range.last)}"
    val limits = stringResource(R.string.native_number_step, range, scale.decimal(scale.step))
    WindowDialog(true, title, dismiss, limits) {
        Column(Modifier.imePadding()) {
            TextField(input, { input = it; error = false }, stringResource(R.string.settings_number_value), Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = if (scale.range.first < 0) KeyboardType.Ascii else KeyboardType.Decimal))
            if (error) Text(stringResource(R.string.native_invalid_number), Modifier.padding(top = 8.dp),
                fontSize = 12.sp, color = SettingsColors.error)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(stringResource(R.string.cancel), dismiss, Modifier.weight(1f))
                TextButton(stringResource(R.string.save), {
                    val target = scale.parse(input)
                    if (target == null) error = true
                    else { save(target); dismiss() }
                }, Modifier.weight(1f))
            }
        }
    }
}

/** A numeric preference may have its own switch even when the slider is disabled. */
internal class NumberSwitch(val checked: Boolean, val enabled: Boolean, val toggle: (Boolean) -> Unit)

@Composable
private fun NumberValueButton(
    scale: NumberScale, value: Int, enabled: Boolean, onClick: () -> Unit, onReset: () -> Unit
) {
    val ink = if (enabled) SettingsColors.primary else SettingsColors.onSurfaceVariantSummary
    val fill = if (enabled) ink.copy(alpha = .13f) else SettingsColors.control
    val label = remember(scale, value) {
        buildAnnotatedString {
            append(scale.label(value))
            addStyle(SpanStyle(fontFeatureSettings = "tnum"), 0, length)
            if (scale.unit.isNotEmpty()) {
                addStyle(SpanStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal), length - scale.unit.length, length)
            }
        }
    }
    // Keep a full touch target without enlarging the visible pill.
    Box(Modifier.heightIn(min = 48.dp).clip(CircleShape)
        .combinedClickable(enabled = enabled, role = Role.Button, onClickLabel = stringResource(R.string.settings_enter_value),
            onLongClickLabel = SettingsCatalog.displayLabel(androidx.compose.ui.platform.LocalContext.current, SettingsCatalog.RESET_NUMBER_LABEL),
            onLongClick = onReset, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier.widthIn(min = 76.dp).heightIn(min = 28.dp).background(fill, CircleShape)
            .padding(horizontal = 8.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
            if (LocalMaterialSettings.current) {
                MaterialText(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            } else {
                MiuixText(label, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** Share the header and full-width track across preferences, local previews and colour channels. */
@Composable
internal fun NumberSliderLayout(
    title: String, scale: NumberScale, value: Int, enabled: Boolean, commit: (Int) -> Unit,
    modifier: Modifier = Modifier, openInput: (() -> Unit)? = null, reset: () -> Unit = { commit(scale.default) },
    summary: String? = null, tip: String? = null,
    switch: NumberSwitch? = null, compact: Boolean = false, extra: (@Composable () -> Unit)? = null,
    track: @Composable () -> Unit
) {
    var editing by rememberSaveable(title, scale, enabled) { mutableStateOf(false) }
    val header: @Composable RowScope.() -> Unit = {
        Text(title, Modifier.weight(1f).padding(end = 8.dp),
            color = SettingsColors.onSurface.copy(alpha = if (switch?.enabled ?: enabled) 1f else .45f),
            fontSize = if (compact) 14.sp else if (LocalMaterialSettings.current) 16.sp else 17.sp)
        if (tip != null) SettingTip(title, tip)
        NumberValueButton(scale, value, enabled,
            onClick = { if (enabled) (openInput ?: { editing = true })() },
            onReset = { if (enabled) reset() })
        if (switch != null) Spacer(Modifier.width(10.dp))
    }
    val padding = if (compact) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    Column(modifier.fillMaxWidth().then(padding)) {
        if (switch != null) {
            SwitchHeader(switch.checked, switch.toggle, switch.enabled, Modifier.fillMaxWidth(), header)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = header)
        }
        // Keep the slider out of the switch's click target and the summary clear of all actions.
        if (!summary.isNullOrBlank()) Text(summary, Modifier.padding(bottom = 6.dp), fontSize = 14.sp,
            color = SettingsColors.onSurfaceVariantSummary.copy(alpha = if (enabled) 1f else .55f))
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) { track() }
        extra?.invoke()
    }
    if (editing && enabled) NumberInputDialog(title, scale, value, { editing = false }, commit)
}

/** Slider with continuous local preview and one write at the end of a drag. */
@Composable
internal fun NumberSlider(
    title: String, scale: NumberScale, value: Int, enabled: Boolean,
    modifier: Modifier = Modifier, tag: String = title, openInput: (() -> Unit)? = null,
    summary: String? = null, tip: String? = null,
    switch: NumberSwitch? = null, extra: (@Composable () -> Unit)? = null,
    startDrag: () -> Unit = {}, preview: (Int) -> Unit = {},
    finishDrag: ((Int) -> Unit)? = null, commit: (Int) -> Boolean
) {
    var draft by remember(tag, scale, enabled) { mutableStateOf<Int?>(null) }
    val displayed = draft ?: value
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val edges = if (tag == BackGestureHeight.KEY) LocalView.current else null
    if (edges != null) DisposableEffect(edges) { onDispose { BackGesturePreview.dismiss(edges) } }
    fun apply(target: Int): Boolean {
        val next = scale.align(target)
        if (!enabled || draft != null || !commit(next)) return false
        if (edges != null) BackGesturePreview.show(edges, next)
        return true
    }
    NumberSliderLayout(title, scale, displayed, enabled, { apply(it) }, modifier, openInput,
        summary = summary, tip = tip, switch = switch, extra = extra) {
        val bounds = scale.range.first.toFloat()..scale.range.last.toFloat()
        Box(Modifier.fillMaxWidth().testTag("value:$tag").semantics {
            contentDescription = title
            progressBarRangeInfo = ProgressBarRangeInfo(displayed.toFloat(), bounds, scale.steps)
            if (!enabled) disabled() else setProgress { apply(it.roundToInt()) }
        }.onPreviewKeyEvent { event ->
            val direction = when (event.key) {
                Key.DirectionRight -> if (rtl) -1 else 1
                Key.DirectionLeft -> if (rtl) 1 else -1
                else -> 0
            }
            event.type == KeyEventType.KeyDown && direction != 0 && apply(displayed + direction * scale.step)
        }) {
            Slider(displayed.toFloat(), {
                if (enabled) {
                    if (draft == null) startDrag()
                    val next = scale.align(it.roundToInt())
                    draft = next
                    if (edges != null) BackGesturePreview.show(edges, next)
                    preview(next)
                }
            }, Modifier.fillMaxWidth().clearAndSetSemantics { }, enabled, bounds, scale.steps) {
                val target = draft
                draft = null
                if (enabled && target != null) {
                    if (edges != null) BackGesturePreview.show(edges, target)
                    if (finishDrag != null) finishDrag(target) else commit(target)
                }
            }
        }
    }
}

/** For settings that are part of a larger model or a local preview, rather than a catalog key. */
@Composable
internal fun NumberSetting(
    title: String, value: Int, scale: NumberScale, enabled: Boolean = true,
    summary: String? = null, extra: (@Composable () -> Unit)? = null, tag: String = title, change: (Int, Boolean) -> Unit
) {
    NumberSlider(title, scale, value, enabled, tag = tag, summary = summary, extra = extra, preview = { change(it, false) }) {
        change(it, true)
        true
    }
}
