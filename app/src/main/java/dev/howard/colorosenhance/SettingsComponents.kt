@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.howard.colorosenhance

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox as MaterialCheckbox
import top.yukonga.miuix.kmp.basic.Checkbox as MiuixCheckbox
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.NavigationBarItem as MaterialNavigationBarItem
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.RichTooltip as MaterialRichTooltip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DockedSearchBar
import androidx.compose.material3.SearchBarDefaults as MaterialSearchBarDefaults
import androidx.compose.material3.dynamicLightColorScheme as MaterialDynamicLightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme as MaterialDynamicDarkColorScheme
import androidx.compose.material3.rememberTooltipState as MaterialRememberTooltipState
import androidx.compose.material3.OutlinedTextField as MaterialOutlinedTextField
import androidx.compose.material3.ListItemDefaults as MaterialListItemDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.CardDefaults as MaterialCardDefaults
import androidx.compose.material3.TooltipDefaults as MaterialTooltipDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.NavigationBar as MaterialNavigationBar
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.TooltipBox as MaterialTooltipBox
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.material3.ListItem as MaterialListItem
import androidx.compose.material3.Switch as MaterialSwitch
import androidx.compose.material3.Slider as MaterialSlider
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.Card as MaterialCard
import androidx.compose.material3.BasicAlertDialog as MaterialBasicAlertDialog
import androidx.compose.material3.DropdownMenu as MaterialDropdownMenu
import androidx.compose.material3.DropdownMenuItem as MaterialDropdownMenuItem
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Text as MaterialText
import top.yukonga.miuix.kmp.basic.rememberTooltipState as MiuixRememberTooltipState
import top.yukonga.miuix.kmp.basic.BasicComponent as MiuixBasicComponent
import top.yukonga.miuix.kmp.basic.NavigationBar as MiuixNavigationBar
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.TooltipBox as MiuixTooltipBox
import top.yukonga.miuix.kmp.basic.TooltipDefaults as MiuixTooltipDefaults
import top.yukonga.miuix.kmp.basic.RichTooltip as MiuixRichTooltip
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.SliderDefaults as MiuixSliderDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.SearchBar as MiuixSearchBar
import top.yukonga.miuix.kmp.basic.InputField as MiuixSearchField
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator as MiuixProgressIndicator
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardDefaults as MiuixCardDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.NavigationBarItem as MiuixNavigationBarItem
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.preference.SwitchPreference as MiuixSwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.menu.WindowIconDropdownMenu
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.window.WindowDialog as MiuixDialog
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.TiltFeedback
import top.yukonga.miuix.kmp.utils.pressable

internal val LocalMaterialSettings = compositionLocalOf { false }
internal val LocalFloatingSettingsBar = compositionLocalOf { false }
internal data class RootTab(val label: Int, val icon: String, val title: Int)
internal val rootTabs = listOf(
    RootTab(R.string.settings_home_tab, "home", R.string.app_name),
    RootTab(R.string.settings_nav_features, "features", R.string.settings_features_tab),
    RootTab(R.string.settings_nav_status, "status", R.string.settings_status_tab),
    RootTab(R.string.settings_nav_manage, "manage", R.string.settings_manage_tab),
)

private data class SettingsSurfaces(val page: Color, val card: Color, val control: Color)
private val LightSurfaces = SettingsSurfaces(Color(0xFFF5F5F7), Color.White, Color(0xFFECECF0))
private val DarkSurfaces = SettingsSurfaces(Color(0xFF111113), Color(0xFF1D1D20), Color(0xFF2B2B30))
private val LocalSettingsSurfaces = staticCompositionLocalOf { LightSurfaces }

@Composable
internal fun SettingsBottomBar(selected: Int, labels: Int, floating: Boolean, onSelect: (Int) -> Unit) {
    if (LocalMaterialSettings.current) {
        val surface = if (floating) Modifier.navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(percent = 50)) else Modifier
        MaterialNavigationBar(modifier = surface,
            windowInsets = if (floating) WindowInsets(0, 0, 0, 0) else androidx.compose.material3.NavigationBarDefaults.windowInsets) {
            rootTabs.forEachIndexed { index, (labelRes, icon) ->
                val label = androidx.compose.ui.res.stringResource(labelRes)
                val visibleLabel = labels != 1
                MaterialNavigationBarItem(selected = selected == index, onClick = { onSelect(index) },
                    icon = { MaterialIcon(SettingsIcons.icon(icon), contentDescription = if (visibleLabel) null else label) },
                    label = if (visibleLabel) { { Text(label, maxLines = 1) } } else null, alwaysShowLabel = labels == 0)
            }
        }
    } else if (floating) FloatingNavigationBar(horizontalOutSidePadding = 24.dp) {
        rootTabs.forEachIndexed { index, (labelRes, icon) ->
            val label = androidx.compose.ui.res.stringResource(labelRes)
            val show = showNavigationLabel(labels, index == selected)
            FloatingNavigationBarItem(selected = index == selected, onClick = { onSelect(index) },
                icon = SettingsIcons.icon(icon), label = if (show) label else "",
                modifier = if (show) Modifier else Modifier.semantics { contentDescription = label })
        }
    } else MiuixNavigationBar(mode = NavigationBarDisplayMode.entries[labels]) {
        rootTabs.forEachIndexed { index, (labelRes, icon) ->
            val label = androidx.compose.ui.res.stringResource(labelRes)
            MiuixNavigationBarItem(selected = selected == index, onClick = { onSelect(index) },
                icon = SettingsIcons.icon(icon), label = label)
        }
    }
}

internal fun showNavigationLabel(labels: Int, selected: Boolean) = labels == 0 || labels == 2 && selected

@Composable
internal fun SettingsTheme(style: String, dark: Boolean, systemAccent: Boolean = true, accent: Int = 0,
                           content: @Composable () -> Unit) {
    val material = style == SettingsPresentation.MATERIAL
    val context = LocalContext.current
    val neutral = !systemAccent && accent == SettingsPresentation.NEUTRAL_ACCENT
    val miuixTheme = remember(dark, systemAccent, accent) {
        val mode = if (dark) ColorSchemeMode.MonetDark else ColorSchemeMode.MonetLight
        if (systemAccent) ThemeController(mode) else ThemeController(mode,
            keyColor = Color(SettingsPresentation.accentColor(accent)),
            paletteStyle = if (neutral) ThemePaletteStyle.Monochrome else ThemePaletteStyle.TonalSpot)
    }
    CompositionLocalProvider(
        LocalMaterialSettings provides material,
        LocalSettingsSurfaces provides if (dark) DarkSurfaces else LightSurfaces,
    ) {
        MiuixTheme(controller = miuixTheme) {
            if (!material) content()
            else {
                val palette = MiuixTheme.colorScheme
                val scheme = remember(context, dark, systemAccent, accent, palette) {
                    if (systemAccent) {
                        if (dark) MaterialDynamicDarkColorScheme(context) else MaterialDynamicLightColorScheme(context)
                    } else (if (dark) darkColorScheme() else lightColorScheme()).copy(
                        primary = palette.primary, onPrimary = palette.onPrimary,
                        primaryContainer = palette.primaryContainer, onPrimaryContainer = palette.onPrimaryContainer,
                        secondary = palette.secondary, onSecondary = palette.onSecondary,
                        secondaryContainer = palette.secondaryContainer, onSecondaryContainer = palette.onSecondaryContainer,
                        tertiary = palette.secondary, onTertiary = palette.onSecondary,
                        tertiaryContainer = palette.tertiaryContainer, onTertiaryContainer = palette.onTertiaryContainer,
                        surface = palette.surface, background = palette.surface, onBackground = palette.onSurface,
                        onSurface = palette.onSurface, onSurfaceVariant = palette.onSurfaceVariantSummary,
                        surfaceContainer = palette.surfaceContainer, surfaceContainerHigh = palette.surfaceContainerHigh,
                        surfaceContainerHighest = palette.surfaceContainerHighest)
                }
                MaterialTheme(colorScheme = scheme, content = content)
            }
        }
    }
}

internal object SettingsColors {
    val surface: Color @Composable get() = LocalSettingsSurfaces.current.page
    val card: Color @Composable get() = LocalSettingsSurfaces.current.card
    val control: Color @Composable get() = LocalSettingsSurfaces.current.control
    val surfaceContainer: Color @Composable get() = if (LocalMaterialSettings.current) MaterialTheme.colorScheme.surfaceContainer else MiuixTheme.colorScheme.surfaceContainer
    val onSurface: Color @Composable get() = if (LocalMaterialSettings.current) MaterialTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurface
    val onSurfaceVariantSummary: Color @Composable get() = if (LocalMaterialSettings.current) MaterialTheme.colorScheme.onSurfaceVariant else MiuixTheme.colorScheme.onSurfaceVariantSummary
    val primary: Color @Composable get() = if (LocalMaterialSettings.current) MaterialTheme.colorScheme.primary else MiuixTheme.colorScheme.primary
    val secondaryContainer: Color @Composable get() = if (LocalMaterialSettings.current) MaterialTheme.colorScheme.secondaryContainer else MiuixTheme.colorScheme.secondaryContainer
    val error: Color @Composable get() = if (LocalMaterialSettings.current) MaterialTheme.colorScheme.error else MiuixTheme.colorScheme.error
}

@Composable
internal fun Card(modifier: Modifier = Modifier, insideMargin: PaddingValues = PaddingValues(0.dp),
                  onClick: (() -> Unit)? = null, pressAnimation: Boolean = false,
                  content: @Composable ColumnScope.() -> Unit) {
    if (LocalMaterialSettings.current) {
        val colors = MaterialCardDefaults.cardColors(containerColor = SettingsColors.card, contentColor = SettingsColors.onSurface)
        val body: @Composable ColumnScope.() -> Unit = { Column(Modifier.padding(insideMargin), content = content) }
        if (onClick == null) MaterialCard(modifier = modifier, colors = colors, content = body)
        else if (pressAnimation) {
            val interaction = remember { MutableInteractionSource() }
            val tilt = remember { TiltFeedback() }
            CompositionLocalProvider(LocalRippleConfiguration provides null) {
                MaterialCard(onClick = onClick, interactionSource = interaction,
                    modifier = modifier.pressable(interactionSource = interaction, indication = tilt, delay = null),
                    colors = colors, content = body)
            }
        } else MaterialCard(onClick = onClick, modifier = modifier, colors = colors, content = body)
    } else MiuixCard(modifier = modifier, insideMargin = insideMargin, onClick = onClick, content = content,
        pressFeedbackType = if (pressAnimation) PressFeedbackType.Tilt else PressFeedbackType.None,
        showIndication = false,
        colors = MiuixCardDefaults.defaultColors(color = SettingsColors.card, contentColor = SettingsColors.onSurface))
}

@Composable
internal fun SettingsChoice(title: String, options: List<String>, selected: Int, select: (Int) -> Unit,
                            modifier: Modifier = Modifier, enabled: Boolean = true, summary: String? = null) {
    if (options.isEmpty()) {
        BasicComponent(title, summary, modifier, enabled = false)
        return
    }
    val selectedIndex = selected.takeIf { it in options.indices } ?: 0
    if (LocalMaterialSettings.current) {
        var expanded by remember { mutableStateOf(false) }
        LaunchedEffect(enabled) { if (!enabled) expanded = false }
        Box(modifier.fillMaxWidth()) {
            BasicComponent(title, summary ?: options[selectedIndex], enabled = enabled, onClick = { expanded = true },
                endActions = { SettingsIcon("expand", null, Modifier.size(20.dp)) })
            MaterialDropdownMenu(expanded, { expanded = false }, modifier = Modifier.heightIn(max = 360.dp)) {
                options.forEachIndexed { index, label ->
                    MaterialDropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; select(index) },
                        trailingIcon = if (index == selectedIndex) { { Text("✓", color = SettingsColors.primary) } } else null)
                }
            }
        }
    } else WindowDropdownPreference(items = options, selectedIndex = selectedIndex, title = title, modifier = modifier,
        summary = summary, enabled = enabled, onSelectedIndexChange = select)
}

@Composable
internal fun Text(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
                  fontSize: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null, maxLines: Int = Int.MAX_VALUE) {
    if (LocalMaterialSettings.current) MaterialText(text, modifier, color, fontSize = fontSize, fontWeight = fontWeight, maxLines = maxLines)
    else MiuixText(text, modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, maxLines = maxLines)
}

@Composable
internal fun BasicComponent(title: String, summary: String? = null, modifier: Modifier = Modifier,
                            enabled: Boolean = true, startAction: (@Composable () -> Unit)? = null,
                            endActions: (@Composable RowScope.() -> Unit)? = null, bottomAction: (@Composable () -> Unit)? = null,
                            onClick: (() -> Unit)? = null, tip: String? = null) {
    val trailing: (@Composable RowScope.() -> Unit)? = if (tip == null) endActions else {
        { SettingTip(title, tip); endActions?.invoke(this) }
    }
    if (LocalMaterialSettings.current) {
        Column(modifier) {
            MaterialListItem(
                headlineContent = { Text(title, color = if (enabled) Color.Unspecified else SettingsColors.onSurface.copy(alpha = .45f)) },
                supportingContent = summary?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                leadingContent = startAction,
                trailingContent = trailing?.let { { Row(verticalAlignment = Alignment.CenterVertically, content = it) } },
                colors = MaterialListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier
            )
            if (bottomAction != null) Box(Modifier.padding(horizontal = 16.dp)) { bottomAction() }
        }
    } else MiuixBasicComponent(title = title, summary = summary, modifier = modifier, enabled = enabled, startAction = startAction,
        bottomAction = bottomAction, endActions = trailing, onClick = onClick)
}

@Composable
internal fun SwitchPreference(checked: Boolean, onCheckedChange: (Boolean) -> Unit, title: String,
                              modifier: Modifier = Modifier, summary: String? = null, enabled: Boolean = true,
                              bottomAction: (@Composable () -> Unit)? = null, tip: String? = null) {
    SwitchFeedback(checked, onCheckedChange, enabled) { onToggle ->
        if (LocalMaterialSettings.current) {
            BasicComponent(title, summary, modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle),
                enabled, bottomAction = bottomAction, tip = tip, endActions = {
                    MaterialSwitch(checked, onCheckedChange = null, enabled = enabled)
                })
        } else {
            MiuixSwitchPreference(checked, onToggle, title, modifier = modifier, summary = summary,
                enabled = enabled, bottomAction = bottomAction, endActions = { if (tip != null) SettingTip(title, tip) })
        }
    }
}

/** Align the library switch to the centre of the whole header, including taller touch targets. */
@Composable
internal fun SwitchHeader(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean,
                          modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    SwitchFeedback(checked, onCheckedChange, enabled) { onToggle ->
        Row(modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle),
            verticalAlignment = Alignment.CenterVertically) {
            content()
            if (LocalMaterialSettings.current) MaterialSwitch(checked, onCheckedChange = null, enabled = enabled)
            else MiuixSwitch(checked, onCheckedChange = onToggle, enabled = enabled)
        }
    }
}

@Composable
private fun SwitchFeedback(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean,
                           content: @Composable ((Boolean) -> Unit) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val onToggle: (Boolean) -> Unit = { value ->
        if (enabled && value != checked) {
            haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
            onCheckedChange(value)
        }
    }
    if (LocalMaterialSettings.current) {
        content(onToggle)
    } else {
        val rowHaptic = remember(haptic) {
            object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                    // The shared row emits one pulse on a committed change, including a switch drag.
                    if (hapticFeedbackType != HapticFeedbackType.ToggleOn && hapticFeedbackType != HapticFeedbackType.ToggleOff)
                        haptic.performHapticFeedback(hapticFeedbackType)
                }
            }
        }
        CompositionLocalProvider(LocalHapticFeedback provides rowHaptic) {
            content(onToggle)
        }
    }
}

@Composable
internal fun TextField(value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier,
                       singleLine: Boolean = false, keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
                       visualTransformation: VisualTransformation = VisualTransformation.None, enabled: Boolean = true,
                       keyboardActions: KeyboardActions = KeyboardActions.Default) {
    if (LocalMaterialSettings.current) MaterialOutlinedTextField(value, onValueChange, modifier,
        label = { Text(label) }, singleLine = singleLine, keyboardOptions = keyboardOptions, visualTransformation = visualTransformation,
        enabled = enabled, keyboardActions = keyboardActions)
    else MiuixTextField(value, onValueChange, modifier = modifier, label = label, singleLine = singleLine,
        keyboardOptions = keyboardOptions, visualTransformation = visualTransformation, enabled = enabled, keyboardActions = keyboardActions)
}

@Composable
internal fun TextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    if (LocalMaterialSettings.current) MaterialTextButton(onClick, modifier, enabled) { Text(text) }
    else MiuixTextButton(text, onClick, modifier, enabled = enabled)
}

/** Keep labels on one line as a group, including each theme's own button padding. */
@Composable
internal fun AdaptiveButtonRow(
    modifier: Modifier = Modifier,
    firstWeight: Float = 1f,
    gap: Dp = 12.dp,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier.fillMaxWidth()) { buttons, bounds ->
        val space = gap.roundToPx()
        val gaps = space * (buttons.size - 1)
        val remaining = bounds.maxWidth - gaps
        val unit = (remaining / (firstWeight + buttons.size - 1)).toInt()
        fun width(i: Int) = if (i == 0) remaining - unit * (buttons.size - 1) else unit
        val stacked = buttons.indices.any { buttons[it].maxIntrinsicWidth(Constraints.Infinity) > width(it) }
        val items = buttons.mapIndexed { i, button ->
            val w = if (stacked) bounds.maxWidth else width(i)
            button.measure(Constraints.fixedWidth(w))
        }
        val height = if (stacked) items.sumOf { it.height } + gaps else items.maxOf { it.height }
        layout(bounds.maxWidth, bounds.constrainHeight(height)) {
            var pos = 0
            for (item in items) {
                if (stacked) item.placeRelative(0, pos) else item.placeRelative(pos, (height - item.height) / 2)
                pos += (if (stacked) item.height else item.width) + space
            }
        }
    }
}

@Composable
internal fun Slider(value: Float, onValueChange: (Float) -> Unit, modifier: Modifier, enabled: Boolean,
                    valueRange: ClosedFloatingPointRange<Float>, steps: Int, onValueChangeFinished: () -> Unit) {
    if (LocalMaterialSettings.current) MaterialSlider(value, onValueChange, modifier, enabled, valueRange, steps, onValueChangeFinished)
    else MiuixSlider(value, onValueChange, modifier = modifier, enabled = enabled, valueRange = valueRange,
        steps = steps, onValueChangeFinished = onValueChangeFinished,
        hapticEffect = if (steps > 0) MiuixSliderDefaults.SliderHapticEffect.Step else MiuixSliderDefaults.SliderHapticEffect.Edge)
}

@Composable
internal fun SettingsDialogBody(limit: Dp, gap: Dp, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().imePadding()) {
        // With a keyboard or a short landscape window, allow the entire body to scroll.
        // Keep a finite height for the inner grid and pin actions when space permits.
        val compact = maxHeight < maxOf(260.dp, with(LocalDensity.current) { 220.sp.toDp() })
        val scroll = if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxWidth().then(scroll).heightIn(max = limit).padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(gap), content = content)
    }
}

@Composable
internal fun SettingsConfirmation(message: String, dismiss: () -> Unit, enabled: Boolean = true, confirm: () -> Unit) {
    SettingsDialogBody(limit = 420.dp, gap = 16.dp) {
        Text(message, Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            color = SettingsColors.onSurfaceVariantSummary, fontSize = 15.sp)
        AdaptiveButtonRow {
            TextButton(androidx.compose.ui.res.stringResource(R.string.cancel), dismiss)
            TextButton(androidx.compose.ui.res.stringResource(R.string.settings_confirm), confirm, enabled = enabled)
        }
    }
}

@Composable
internal fun WindowDialog(show: Boolean, title: String, onDismissRequest: () -> Unit, summary: String? = null,
                          content: @Composable ColumnScope.() -> Unit) {
    if (!show) return
    if (LocalMaterialSettings.current) MaterialBasicAlertDialog(onDismissRequest) {
        MaterialCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
            colors = MaterialCardDefaults.cardColors(containerColor = SettingsColors.card, contentColor = SettingsColors.onSurface)) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MaterialText(title, style = MaterialTheme.typography.headlineSmall)
                if (summary != null) MaterialText(summary, style = MaterialTheme.typography.bodyMedium)
                content()
            }
        }
    } else MiuixDialog(show = true, title = title, onDismissRequest = onDismissRequest, summary = summary) {
        Column(content = content)
    }
}

internal val SettingsPageGutter = 20.dp
internal val SettingsAppListGutter = 16.dp
private val toolbarButtonSize = 48.dp
private val toolbarIconSize = 22.dp
private val toolbarCardInset = 3.dp

@Composable
internal fun settingsPageSideInsets() =
    WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)

@Composable
internal fun SettingsToolbar(title: String, onBack: (() -> Unit)? = null,
                             contentGutter: Dp = SettingsPageGutter,
                             actions: @Composable RowScope.() -> Unit = {}) {
    val material = LocalMaterialSettings.current
    val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top)
    val bar = Modifier.fillMaxWidth().background(SettingsColors.surface)
        .windowInsetsPadding(settingsPageSideInsets().union(topInsets))
    val iconInset = (toolbarButtonSize - toolbarIconSize) / 2
    val backInkInset = iconInset + toolbarIconSize * SettingsIcons.backStartInset
    val menuInkInset = iconInset + toolbarIconSize * SettingsIcons.overflowEndInset
    // Anchor both glyphs to the card edges while keeping their centered touch targets within the safe area.
    val inkGutter = maxOf(contentGutter + toolbarCardInset, backInkInset, menuInkInset)
    val endGutter = inkGutter - menuInkInset
    if (onBack == null && !material) {
        MiuixTopAppBar(title = title, modifier = bar, color = SettingsColors.surface, actions = actions,
            defaultWindowInsetsPadding = false, titlePadding = contentGutter, actionIconPadding = endGutter)
        return
    }
    val startGutter = if (onBack == null) contentGutter else inkGutter - backInkInset
    Row(bar.heightIn(min = if (material) 64.dp else 50.dp).padding(start = startGutter, end = endGutter),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            val button = Modifier.size(toolbarButtonSize)
            val icon: @Composable () -> Unit = {
                SettingsIcon("back", androidx.compose.ui.res.stringResource(R.string.settings_back), Modifier.size(toolbarIconSize))
            }
            if (material) MaterialIconButton(onBack, modifier = button, content = icon)
            else MiuixIconButton(onClick = onBack, modifier = button, content = icon)
        }
        val titleModifier = Modifier.weight(1f).padding(end = 8.dp)
        if (onBack == null && material) MaterialText(title, titleModifier, style = MaterialTheme.typography.titleLarge)
        else CompactPageTitle(title, titleModifier)
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
private fun CompactPageTitle(title: String, modifier: Modifier = Modifier) {
    val color = SettingsColors.onSurface
    if (LocalMaterialSettings.current) MaterialText(title, modifier, color, fontSize = 18.sp,
        fontWeight = FontWeight.Medium)
    else MiuixText(title, modifier, color = color, fontSize = 18.sp,
        fontWeight = FontWeight.Medium)
}

/** Uses the same compact bar on settings subpages with an existing View-based body. */
internal object SettingsPageHost {
    private fun appearance(activity: ComponentActivity) =
        activity.getSharedPreferences(SettingsPresentation.PREFERENCES, Context.MODE_PRIVATE).getInt("appearance", 0)

    @JvmStatic fun applyAppearance(activity: AppCompatActivity) {
        activity.delegate.localNightMode = when (appearance(activity)) {
            1 -> AppCompatDelegate.MODE_NIGHT_NO
            2 -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    }

    @JvmStatic fun install(activity: ComponentActivity, title: String, body: View, back: Runnable) {
        val app = activity.application as EnhanceApplication
        val appearance = appearance(activity)
        activity.enableEdgeToEdge()
        activity.setContent {
            val dark = appearance == 2 || appearance != 1 && isSystemInDarkTheme()
            SideEffect {
                WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            SettingsTheme(app.settingsStyle(), dark, app.usesSystemAccent(), app.settingsAccent()) {
                Scaffold(containerColor = SettingsColors.surface, topBar = { SettingsToolbar(title, back::run, contentGutter = 24.dp) },
                    contentWindowInsets = settingsPageSideInsets()) { padding ->
                    AndroidView({ body }, Modifier.fillMaxSize().padding(padding).navigationBarsPadding())
                }
            }
        }
    }
}

@Composable
internal fun SettingsRestartMenu(route: String, enabled: Boolean, confirm: (ScopeRestarter.Action) -> Unit) {
    val context = LocalContext.current
    val actions = remember(route) { ScopeRestarter.Action.menu(route) }
    val iconModifier = Modifier.size(toolbarIconSize)
    if (!LocalMaterialSettings.current) {
        WindowIconDropdownMenu(DropdownEntry(items = actions.map { action ->
            DropdownItem(text = action.menuTitle(context), onClick = { confirm(action) })
        }), enabled = enabled, minWidth = toolbarButtonSize, minHeight = toolbarButtonSize) {
            SettingsIcon("overflow", androidx.compose.ui.res.stringResource(R.string.settings_restart_options), iconModifier)
        }
        return
    }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) expanded = false }
    Box {
        MaterialIconButton(onClick = { expanded = true }, modifier = Modifier.size(toolbarButtonSize), enabled = enabled) {
            SettingsIcon("overflow", androidx.compose.ui.res.stringResource(R.string.settings_restart_options), iconModifier)
        }
        MaterialDropdownMenu(expanded && enabled, { expanded = false }, containerColor = SettingsColors.surfaceContainer) {
            actions.forEach { action ->
                MaterialDropdownMenuItem(text = { Text(action.menuTitle(context), color = SettingsColors.onSurface) }, onClick = {
                    expanded = false
                    confirm(action)
                })
            }
        }
    }
}

@Composable
internal fun SettingsTabs(labels: List<String>, selected: Int, select: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (labels.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val material = LocalMaterialSettings.current
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val textStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium)
        val slot = constraints.maxWidth / labels.size
        val inset = with(density) { if (material) 36.dp.roundToPx() else 24.dp.roundToPx() }
        fun width(text: String) = measurer.measure(text, textStyle, softWrap = false).size.width
        if (labels.any { width(it) + inset > slot }) {
            // Keep whole words visible. The two library tab controls both force one line.
            val longest = labels.maxOf { label -> label.split(' ').maxOf { width(it) } }
            val minimum = longest + with(density) { 20.dp.roundToPx() }
            val columns = (constraints.maxWidth / minimum).coerceIn(1, labels.size)
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                labels.indices.chunked(columns).forEach { indices ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (index in indices) {
                            val active = index == selected
                            Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) SettingsColors.control else SettingsColors.card)
                                .selectable(active, role = Role.Tab, onClick = { select(index) })
                                .padding(horizontal = 8.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                                BasicText(labels[index], Modifier.fillMaxWidth(), style = textStyle.copy(
                                    color = if (active) SettingsColors.primary else SettingsColors.onSurface,
                                    textAlign = TextAlign.Center, lineHeight = 19.sp))
                            }
                        }
                    }
                }
            }
        } else if (material) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                labels.forEachIndexed { index, label ->
                    SegmentedButton(selected = selected == index, onClick = { select(index) }, icon = {},
                        colors = SegmentedButtonDefaults.colors(activeContainerColor = SettingsColors.control,
                            inactiveContainerColor = SettingsColors.card),
                        shape = SegmentedButtonDefaults.itemShape(index, labels.size)) { Text(label) }
                }
            }
        } else {
            val spacing = 5.dp
            val tabWidth = with(density) {
                val available = constraints.maxWidth - 2 * 5.dp.roundToPx() - (labels.size - 1) * spacing.roundToPx()
                (available.coerceAtLeast(0) / labels.size).toDp()
            }
            TabRowWithContour(labels, selected, select, minWidth = tabWidth, maxWidth = tabWidth, itemSpacing = spacing,
                colors = TabRowDefaults.tabRowColors(backgroundColor = SettingsColors.card,
                    selectedBackgroundColor = SettingsColors.control, selectedContentColor = SettingsColors.onSurface))
        }
    }
}

@Composable
internal fun SettingsTabHeader(labels: List<String>, selected: Int, select: (Int) -> Unit) {
    Box(Modifier.fillMaxWidth().background(SettingsColors.surface).padding(top = 6.dp, bottom = 14.dp)) {
        SettingsTabs(labels, selected, select, Modifier.fillMaxWidth())
    }
}

@Composable
internal fun <T> SettingsTabTransition(target: T, index: (T) -> Int, content: @Composable (T) -> Unit) {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    AnimatedContent(target, Modifier.clipToBounds(), contentKey = index, label = "settingsCategory",
        transitionSpec = {
            val step = if (index(targetState) < index(initialState)) -direction else direction
            (fadeIn(tween(210)) + slideInHorizontally(tween(220)) { it * step / 9 })
                .togetherWith(fadeOut(tween(110)))
        }) { content(it) }
}

@Composable
internal fun SettingsSearchBar(query: String, change: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    if (LocalMaterialSettings.current) {
        DockedSearchBar(inputField = {
            MaterialSearchBarDefaults.InputField(query, change, { focus.clearFocus() }, false, {},
                placeholder = { Text(label, maxLines = 1) },
                leadingIcon = { SettingsIcon("search", null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { MaterialIconButton({ change("") }) { SettingsIcon("close", androidx.compose.ui.res.stringResource(R.string.settings_clear_search)) } }
                } else null)
        }, expanded = false, onExpandedChange = {}, modifier = modifier.fillMaxWidth()) {}
    } else {
        var expanded by remember { mutableStateOf(false) }
        val onExpanded: (Boolean) -> Unit = { expand ->
            expanded = expand
            if (!expand) focus.clearFocus()
        }
        val input: @Composable () -> Unit = {
            MiuixSearchField(query, change, { onExpanded(false) }, expanded, onExpanded, label = label)
        }
        if (androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner.current != null)
            MiuixSearchBar(input, onExpanded, modifier.fillMaxWidth(), expanded = expanded) {}
        else Box(modifier.fillMaxWidth()) { input() }
    }
}

@Composable
internal fun SettingsProgress() {
    Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) {
        if (LocalMaterialSettings.current) CircularProgressIndicator(Modifier.size(28.dp))
        else MiuixProgressIndicator(Modifier.size(28.dp))
    }
}

@Composable
internal fun SettingsAppSelectionRow(name: String, pkg: String, checked: Boolean, change: (Boolean) -> Unit,
                                     icon: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change)
        .padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        icon()
        Column(Modifier.weight(1f)) {
            Text(name, color = SettingsColors.onSurface, maxLines = 2)
            if (pkg != name) Text(pkg, color = SettingsColors.onSurfaceVariantSummary, fontSize = 12.sp)
        }
        if (LocalMaterialSettings.current) MaterialCheckbox(checked, null)
        else MiuixCheckbox(androidx.compose.ui.state.ToggleableState(checked), null)
    }
}

@Composable
internal fun SettingTip(title: String, tip: String) {
    val scope = rememberCoroutineScope()
    if (LocalMaterialSettings.current) {
        val state = MaterialRememberTooltipState(isPersistent = true)
        MaterialTooltipBox(MaterialTooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { MaterialRichTooltip(title = { Text(title, fontSize = 14.sp) }) { TooltipText(tip) } }, state = state) {
            MaterialIconButton(onClick = { scope.launch { state.show() } }) { SettingsIcon("info", androidx.compose.ui.res.stringResource(R.string.settings_help_for, title)) }
        }
    } else {
        val state = MiuixRememberTooltipState(isPersistent = true)
        MiuixTooltipBox(positionProvider = MiuixTooltipDefaults.rememberTooltipPositionProvider(),
            tooltip = { MiuixRichTooltip(title = { Text(title, fontSize = 14.sp) }, maxWidth = 280.dp) { TooltipText(tip) } }, state = state) {
            MiuixIconButton(onClick = { scope.launch { state.show() } }) { SettingsIcon("info", androidx.compose.ui.res.stringResource(R.string.settings_help_for, title)) }
        }
    }
}

@Composable
private fun TooltipText(tip: String) {
    val modifier = Modifier.widthIn(max = 270.dp).heightIn(max = 240.dp).verticalScroll(rememberScrollState())
    if (LocalMaterialSettings.current) MaterialText(tip, modifier, fontSize = 12.sp, lineHeight = 17.sp)
    else MiuixText(tip, modifier, fontSize = 12.sp, lineHeight = 17.sp)
}

@Composable
internal fun SettingsIcon(key: String, description: String?, modifier: Modifier = Modifier.size(22.dp)) {
    Image(SettingsIcons.icon(key), description, modifier, colorFilter = ColorFilter.tint(SettingsColors.onSurface))
}
