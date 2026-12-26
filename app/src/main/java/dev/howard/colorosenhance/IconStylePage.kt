package dev.howard.colorosenhance

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.howard.batterypercentweight.TypographySettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import dev.howard.colorosenhance.icons.*
import dev.howard.colorosenhance.icons.IconStyles.Flag
import dev.howard.colorosenhance.icons.IconStyles.Style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val iconOptions = listOf(
    Triple(Flag.MERGE, R.string.icon_combine_wi_fi_and_network_type, R.string.icon_keep_cellular_signal_bars_show_the_wi),
    Triple(Flag.NO_TYPE, R.string.icon_hide_the_system_network_type, R.string.icon_the_combined_position_still_shows_labels_such),
    Triple(Flag.NO_MOBILE_DATA, R.string.icon_hide_mobile_data_arrows, null),
    Triple(Flag.NO_WIFI_VERSION, R.string.icon_hide_the_wi_fi_version_number, null),
    Triple(Flag.NO_WIFI_DATA, R.string.icon_hide_wi_fi_data_arrows, null)
).associateBy { it.first }

private fun signalLabel(context: Context, value: String) = if (value == "sos") "SOS"
    else context.getString(R.string.icon_1_s_bars, value)

internal fun stateTitle(context: Context, slot: String, key: String): String = when (slot) {
    "stacked_mobile" -> context.getString(R.string.icon_top_1_s_bottom_2_s,
        signalLabel(context, key.substringBefore('-')), signalLabel(context, key.substringAfter('-')))
    "wifi", "mobile" -> if (key == "warning") context.getString(R.string.icon_connected_without_internet_access) else signalLabel(context, key)
    "bluetooth" -> when (key) {
        "idle" -> context.getString(R.string.icon_on_disconnected)
        "connected" -> context.getString(R.string.icon_standard_device_battery_level_unavailable)
        "device_power" -> context.getString(R.string.icon_standard_device_battery_level_available)
        "headphones" -> context.getString(R.string.icon_bluetooth_headphones_battery_level_unavailable)
        "headphones_power" -> context.getString(R.string.icon_bluetooth_headphones_battery_level_available)
        "transfer" -> context.getString(R.string.icon_file_transfer)
        else -> key
    }
    else -> when (key) {
        "normal" -> context.getString(R.string.icon_normal)
        "low" -> context.getString(R.string.icon_low_battery)
        "lowpower" -> context.getString(R.string.icon_battery_saver)
        "charging" -> context.getString(R.string.icon_charging)
        "full" -> context.getString(R.string.icon_fully_charged)
        "paused" -> context.getString(R.string.icon_charging_paused)
        "mute" -> context.getString(R.string.icon_silent)
        "vibrate" -> context.getString(R.string.icon_vibrate)
        "default" -> context.getString(R.string.icon_default)
        else -> key
    }
}

@Composable
internal fun IconStylePage(activity: MainActivity, controller: SettingsUiController,
                          state: SettingsCoordinator.State, battery: SettingsCoordinator.State,
                          modifier: Modifier, slots: List<String>, shadeSlots: List<String>, requested: String?, searching: Boolean,
                          onModal: (SettingsModal) -> Unit, feedback: (String) -> Unit, initialTab: Int) {
    val resources = LocalResources.current
    val styles = remember(state.revision()) { IconStyles.from(state.values()) }
    val typography = remember(battery.revision()) { TypographySettings.from(battery.values()) }
    val renderer = remember(typography) { IconPreviewRenderer(activity, typography) }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf("") }
    var revision by rememberSaveable { mutableLongStateOf(-1L) }
    val enabled = state.writable() && !importing
    val active = state.values()["enabled"] == true
    val display = remember(state.revision()) { StatusIconConfig.from(state.values()) }
    fun changeDisplay(slot: String, mode: Int) {
        if (mode != display.display(slot)) feedback(controller.iconDisplay(slot, mode, state.revision()))
    }
    fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    fun save(value: IconStyles) {
        val encoded = value.encode()
        if (encoded.length > IconStyles.MAX_LENGTH) message(resources.getString(R.string.icon_the_icon_configuration_exceeds_320_kib_remove))
        else feedback(controller.put("icons", IconStyles.KEY, encoded, state.revision()))
    }
    if (requested == null) {
        IconStyleList(modifier, slots, renderer, styles, searching, enabled, active,
            shadeSlots, display, initialTab == IconStyleCatalog.SHADE_TAB, ::changeDisplay,
            { feedback(controller.toggle("icons", "enabled", it)) },
            { ios -> if (ios) feedback(controller.applyIconPreset(state.revision())) else save(styles.preset(false)) },
            activity::openIconStyle, display.shadeAnimation(),
            { feedback(controller.put("icons", StatusIconConfig.SHADE_ANIMATION, it, state.revision())) })
        return
    }
    val dynamic = requested == DynamicStatusEvents.GROUP
    val events = remember { listOf(DynamicStatusEvents.GROUP) + DynamicStatusEvents.keys() }
    var event by rememberSaveable(requested) { mutableIntStateOf(0) }
    val selected = if (dynamic) events.getOrElse(event) { requested } else requested
    val states = remember(selected) { IconStyles.states(selected) }
    val representative = remember(styles, selected) { IconStyleCatalog.sample(styles, selected) }
    var savedStatus by rememberSaveable(selected) { mutableStateOf(representative.state()) }
    val status = savedStatus.takeIf { it in states } ?: representative.state()
    val image = styles.image(selected, status)
    val style = styles.style(selected)
    val speed = SpeedStyle.slot(selected)
    val layered = IconParts.layered(selected)
    val live = selected == "dynamic_info"
    var level by rememberSaveable(selected, status) { mutableIntStateOf(previewLevel(selected, status)) }
    val supportCombo = selected in listOf("network", "mobile", "stacked_mobile", "wifi", "battery")
    var combo by rememberSaveable { mutableStateOf(initialTab == 2 && supportCombo) }
    var signal by rememberSaveable { mutableIntStateOf(0) }
    var network by rememberSaveable { mutableIntStateOf(0) }
    var power by rememberSaveable { mutableIntStateOf(0) }
    val sample = when (selected) {
        "mobile" -> IconArtwork.SignalPreview.SINGLE
        "stacked_mobile" -> IconArtwork.SignalPreview.DUAL
        else -> if (styles.has(Flag.STACK)) IconArtwork.SignalPreview.DUAL else IconArtwork.SignalPreview.SINGLE
    }
    val link = if (selected == "network") 2 else 0
    var previewSaver by rememberSaveable(selected) { mutableStateOf(false) }
    val charge = if (selected == "battery" && (!combo || power == 0))
        BatteryState.sample(status, level, previewSaver)
    else BatteryPreview.at(power - 1).state()
    val followSelection = when (selected) {
        "mobile", "stacked_mobile" -> signal == 0
        "wifi", "network" -> network == 0
        else -> true
    }
    var draft by remember(styles, selected) { mutableStateOf<IconStyles?>(null) }
    fun change(value: IconStyles, commit: Boolean) {
        draft = if (commit) null else value
        if (commit && value != styles) save(value)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pending.split("/", limit = 2)
        pending = ""
        if (uri != null && target.size == 2) {
            val (slot, key) = target
            val tint = styles.image(slot, key)?.tint() ?: true
            if (slot != selected || revision != state.revision() || !IconParts.accepts(slot, key)) feedback("conflict")
            else scope.launch {
                importing = true
                try {
                    val decoded = withContext(Dispatchers.IO) {
                        activity.contentResolver.openInputStream(uri)?.use { IconImport.read(it, tint) }
                    }
                    if (decoded != null) save(styles.withImage(slot, key, decoded)) else message(resources.getString(R.string.icon_could_not_read_the_image))
                } catch (error: java.io.IOException) {
                    message(SettingsCatalog.displayLabel(activity, error.message ?: resources.getString(R.string.icon_image_import_failed)))
                } catch (_: SecurityException) {
                    message(resources.getString(R.string.icon_could_not_read_the_selected_image))
                } catch (_: IllegalArgumentException) {
                    message(resources.getString(R.string.icon_the_image_format_or_size_exceeds_the))
                } finally { importing = false }
            }
        }
    }
    fun pick(key: String) {
        pending = selected + "/" + key
        revision = state.revision()
        picker.launch(arrayOf("image/svg+xml", "image/png", "image/webp", "image/jpeg"))
    }
    val list = rememberLazyListState()
    BoxWithConstraints(modifier.padding(horizontal = SettingsPageGutter)) {
        val compact = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            IconPreviewPanel(renderer, draft ?: styles, selected, status, level, combo,
                if (supportCombo) ({ combo = !combo; list.requestScrollToItem(0) }) else null,
                if (signal == 0) sample.ordinal else signal - 1,
                if (network == 0) link else network - 1, charge, compact, followSelection)
            LazyColumn(Modifier.weight(1f), state = list,
                contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (combo) item("combination") {
                    Card(Modifier.fillMaxWidth()) {
                        GapControl(styles.gapQuarters(), enabled) { value, commit -> change(styles.withGap(value), commit) }
                        val follow = resources.getString(R.string.icon_follow_the_selected_state)
                        SettingsChoice(resources.getString(R.string.icon_cellular_signal),
                            listOf(if (selected.endsWith("mobile")) follow else resources.getString(R.string.icon_1_s_default, SettingsCatalog.displayLabel(activity, sample.title))) +
                            signalScenarios.map { SettingsCatalog.displayLabel(activity, it.title) }, signal, { signal = it })
                        SettingsChoice(resources.getString(R.string.icon_network), listOf(if (selected == "network" || selected == "wifi") follow else resources.getString(R.string.icon_wi_fi_default)) +
                            networkScenarios.map { SettingsCatalog.displayLabel(activity, it) }, network, { network = it })
                        SettingsChoice(resources.getString(R.string.icon_battery), listOf(if (selected == "battery") follow else resources.getString(R.string.icon_68_default)) +
                            powerScenarios.map { SettingsCatalog.displayLabel(activity, it) }, power, { power = it })
                        BasicComponent(resources.getString(R.string.icon_simulate_only_the_ios_27_combination), resources.getString(R.string.icon_imported_images_are_kept_the_preview_does))
                    }
                }
                item("states") {
                    Card(Modifier.fillMaxWidth()) {
                        if (dynamic) {
                            SettingsChoice(resources.getString(R.string.icon_edit_scope), events.map { if (it == DynamicStatusEvents.GROUP) resources.getString(R.string.icon_general_rules) else IconStyleCatalog.title(activity, it) },
                                event, { event = it }, enabled = !importing)
                        }
                        if (selected in shadeSlots || dynamic) {
                            SettingsChoice(resources.getString(R.string.icon_display_mode), SettingsCatalog.displayLabels(activity, StatusIconConfig.DISPLAY), display.display(selected),
                                { changeDisplay(selected, it) }, enabled = enabled && active)
                            if (!active) BasicComponent(resources.getString(R.string.icon_enable_status_bar_icon_enhancements_first))
                        } else if (selected == "network") {
                            SwitchPreference(display.display(selected) == 2, { changeDisplay(selected, if (it) 2 else 0) },
                                resources.getString(R.string.icon_always_hide_network_type_labels), enabled = enabled && active,
                                summary = resources.getString(R.string.icon_hide_both_system_and_combined_network_labels))
                        }
                        if (live) {
                            BasicComponent(resources.getString(R.string.icon_general_rules), resources.getString(R.string.icon_applies_to_all_dynamic_information_icons_select))
                            return@Card
                        }
                        if (dynamic) BasicComponent(resources.getString(R.string.icon_applies_during_calls),
                            resources.getString(R.string.icon_keep_the_system_text_and_display_duration))
                        if (speed) {
                            SpeedControls(styles.speed(), enabled, level, { level = it }) { value, commit ->
                                change(styles.withSpeed(value), commit)
                            }
                            return@Card
                        }
                        if (selected == "mobile" || selected == "stacked_mobile") {
                            MobileSignalChoice(state, controller, feedback)
                            BasicComponent(resources.getString(R.string.icon_signal_source), resources.getString(R.string.icon_show_single_sim_signal_only_for_the))
                        }
                        if (selected == "stacked_mobile") {
                            SwitchPreference(styles.has(Flag.STACK), { save(styles.flag(Flag.STACK, it)) },
                                resources.getString(R.string.icon_ios_27_stacked_dual_sim_signal), enabled = enabled, summary = resources.getString(R.string.icon_the_top_row_shows_the_current_data))
                        } else if (IconStyles.builtin(selected)) {
                            SettingsChoice(resources.getString(R.string.icon_when_no_image_is_imported), listOf(resources.getString(R.string.icon_system_default), resources.getString(R.string.icon_built_in_ios_27)), if (style.ios()) 1 else 0,
                                { save(styles.withStyle(selected, style.ios(it == 1))) }, enabled = enabled)
                        }
                        if (states.size > 1) {
                            IconSection(if (selected == "stacked_mobile") resources.getString(R.string.icon_icon_states_top_and_bottom_rows) else resources.getString(R.string.icon_icon_states),
                                Modifier.padding(top = 6.dp, bottom = 10.dp))
                            IconStateGrid(renderer, styles, selected, states, status,
                                onCollapse = { list.requestScrollToItem(if (combo) 1 else 0) }) {
                                savedStatus = it
                                when (selected) {
                                    "network", "wifi" -> network = 0
                                    "mobile", "stacked_mobile" -> signal = 0
                                    "battery" -> power = 0
                                }
                            }
                        }
                        if (layered) {
                            val cell = selected == "battery"
                            val previewCell = cell && (if (combo) power == 0 else IconParts.compose(styles, selected, status))
                            val accessory = !combo && !cell && status.endsWith("_power") && styles.bluetooth().battery()
                                    && IconParts.compose(styles, selected, status)
                            if (previewCell && status in listOf("charging", "paused", "full")) {
                                SwitchPreference(previewSaver, { previewSaver = it }, resources.getString(R.string.icon_preview_battery_saver),
                                    summary = resources.getString(R.string.icon_only_changes_the_preview_colors_the_system))
                            }
                            if (previewCell && status != "full" || accessory) {
                                val low = if (status == "normal") 21 else 0
                                val high = when (status) { "low" -> 20; "paused" -> 99; else -> 100 }
                                key(selected, status) {
                                    NumberSetting(if (cell) resources.getString(R.string.icon_preview_battery_level) else resources.getString(R.string.icon_preview_accessory_battery_level), level,
                                        NumberScale(low..high, previewLevel(selected, status), "%"),
                                        summary = if (status == "charging") resources.getString(R.string.icon_the_percentage_is_centered_at_100_select)
                                            else resources.getString(R.string.icon_affects_only_the_preview_above), tag = if (cell) "预览电量" else "预览配件电量") { value, _ -> level = value }
                                }
                            }
                            return@Card
                        }
                        val caption = when {
                            selected == "volume" && status == "vibrate" && image == null -> resources.getString(R.string.icon_vibrate_mode_uses_the_system_icon_you)
                            image?.svg() == true -> resources.getString(R.string.icon_imported_svg_the_vector_image_is_drawn)
                            image != null -> resources.getString(R.string.icon_the_imported_image_takes_precedence_over_the)
                            else -> resources.getString(R.string.icon_supports_static_svg_up_to_72_kib)
                        }
                        val action = if (importing) resources.getString(R.string.icon_reading_image) else if (image == null) resources.getString(R.string.icon_import_image) else resources.getString(R.string.icon_replace_image)
                        BasicComponent(if (states.size > 1) action + " · " + stateTitle(activity, selected, status) else action,
                            caption, enabled = enabled, onClick = { pick(status) })
                        if (image != null) {
                            SwitchPreference(image.tint(), {
                                save(styles.withImage(selected, status, image.withTint(it)))
                            }, resources.getString(R.string.icon_use_system_tint), summary = resources.getString(R.string.icon_turning_this_off_keeps_the_original_image), enabled = enabled)
                            val target = status
                            BasicComponent(resources.getString(R.string.icon_remove_image_for_this_state), enabled = enabled, onClick = {
                                onModal(SettingsModal.Confirm(resources.getString(R.string.icon_remove_image), resources.getString(R.string.icon_remove_the_image_for_1_s_and,
                                    stateTitle(activity, selected, target))) {
                                    save(styles.withImage(selected, target, null))
                                })
                            })
                        }
                    }
                }
                if (layered) item("parts") {
                    PartImports(styles, selected, status, enabled, ::pick, ::save, onModal)
                }
                val options = IconStyleCatalog.options(selected)
                if (options.isNotEmpty()) item("options") {
                    Card(Modifier.fillMaxWidth()) {
                        for (flag in options) {
                            val (_, titleRes, summaryRes) = iconOptions.getValue(flag)
                            val title = resources.getString(titleRes)
                            val summary = summaryRes?.let(resources::getString)
                            SwitchPreference(styles.has(flag), { save(styles.flag(flag, it)) }, title, enabled = enabled, summary = summary)
                        }
                        if (selected == "wifi" && style.ios()) BasicComponent(resources.getString(R.string.icon_connection_warning),
                            resources.getString(R.string.icon_show_an_exclamation_mark_when_wi_fi))
                        if (selected == "network") BasicComponent(resources.getString(R.string.icon_when_network_labels_appear),
                            resources.getString(R.string.icon_follow_the_label_the_system_displays_labels))
                    }
                }
                if (selected == "bluetooth" && (style.ios() || representative.count() > 0)) item("bluetooth") {
                    Card(Modifier.fillMaxWidth()) {
                        BluetoothStyle(styles.bluetooth(), enabled) { value, commit -> change(styles.withBluetooth(value), commit) }
                    }
                }
                if (selected == "battery") item("battery") {
                    Card(Modifier.fillMaxWidth()) {
                        val hidden = typography.hidesInsideText()
                        SwitchPreference(!hidden && styles.has(Flag.NUMBER), { save(styles.flag(Flag.NUMBER, it)) },
                            resources.getString(R.string.icon_percentage_inside_ios_27_and_custom_battery), enabled = enabled && !hidden,
                            summary = if (hidden) resources.getString(R.string.icon_battery_percentages_are_hidden_turning_off_hide)
                                else resources.getString(R.string.icon_center_the_percentage_when_fully_charged_and))
                        SwitchPreference(typography.enabled(), { feedback(controller.toggle("battery", "enabled", it)) },
                            resources.getString(R.string.icon_enable_battery_text_adjustments), summary = resources.getString(R.string.icon_the_system_default_ios_27_and_custom),
                            enabled = battery.writable())
                        for (item in SettingsCatalog.find("battery").items()) key(item.key()) {
                            SettingItem("battery", item, battery, controller, onModal, feedback)
                        }
                        BasicComponent(resources.getString(R.string.icon_reset_battery_text), enabled = battery.writable(), onClick = {
                            onModal(SettingsModal.Confirm(resources.getString(R.string.icon_reset_battery_text), resources.getString(R.string.icon_turn_off_text_adjustments_and_restore_the)) {
                                feedback(controller.reset("battery", battery.revision()))
                            })
                        })
                    }
                }
                if (selected == "network") item("network") {
                    Card(Modifier.fillMaxWidth()) {
                        NetworkLettering(styles.lettering(), enabled) { value, commit -> change(styles.withLettering(value), commit) }
                    }
                }
                if (supportCombo && !combo) item("comboEntry") {
                    Card(Modifier.fillMaxWidth()) {
                        BasicComponent(resources.getString(R.string.icon_network_and_battery_indicator_spacing), resources.getString(R.string.icon_current_spacing_1_s_dp_open_the,
                            (styles.gapQuarters()/4f).toString().removeSuffix(".0")), onClick = {
                                combo = true
                                list.requestScrollToItem(0)
                            })
                    }
                }
                item("geometry") {
                    Card(Modifier.fillMaxWidth()) {
                        fun adjust(commit: Boolean, size: Int = style.size(), left: Float = style.left(),
                                   right: Float = style.right(), offset: Float = style.offset()) =
                            change(styles.withStyle(selected, Style(style.ios(), size, left, right, offset)), commit)
                        NumberSetting(resources.getString(R.string.icon_size), style.size(), NumberScale(50..200, Style.STOCK.size(), "%"), enabled, tag = "大小") { v, done ->
                            adjust(done, size = v)
                        }
                        val margin = NumberScale(-32..64, 0, "dp", divisor = 4)
                        NumberSetting(resources.getString(R.string.icon_left_spacing), (style.left() * 4).roundToInt(), margin, enabled, tag = "左间距") { v, done ->
                            adjust(done, left = v / 4f)
                        }
                        NumberSetting(resources.getString(R.string.icon_right_spacing), (style.right() * 4).roundToInt(), margin, enabled, tag = "右间距") { v, done ->
                            adjust(done, right = v / 4f)
                        }
                        NumberSetting(resources.getString(R.string.icon_vertical_offset), (style.offset() * 4).roundToInt(),
                            NumberScale(-32..32, 0, "dp", divisor = 4), enabled, tag = "上下偏移") { v, done ->
                            adjust(done, offset = v / 4f)
                        }
                        BasicComponent(if (speed) resources.getString(R.string.icon_reset_network_speed) else resources.getString(R.string.icon_reset_this_icon),
                            when {
                                speed -> resources.getString(R.string.icon_restore_the_system_layout_font_units_and)
                                live -> resources.getString(R.string.icon_restore_the_system_size_spacing_and_position)
                                else -> resources.getString(R.string.icon_restore_the_system_style_and_size_and)
                            },
                            enabled = enabled && (styles.changed(selected) || selected == "network" && styles.hasLettering()
                                    || speed && styles.speed() != SpeedStyle.DEFAULT
                                    || selected == "bluetooth" && styles.bluetooth() != IconStyles.Bluetooth.DEFAULT),
                            onClick = {
                                if (representative.count() == 0) save(styles.reset(selected))
                                else onModal(SettingsModal.Confirm(resources.getString(R.string.settings_reset_named_group, IconStyleCatalog.title(activity, selected)),
                                    resources.getQuantityString(R.plurals.icon_reset_images, representative.count(), representative.count())) {
                                    save(styles.reset(selected))
                                })
                            })
                    }
                }
            }
        }
    }
}

@Composable
private fun PartImports(styles: IconStyles, slot: String, state: String, enabled: Boolean, pick: (String) -> Unit,
                        save: (IconStyles) -> Unit, onModal: (SettingsModal) -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var specific by rememberSaveable(slot) { mutableStateOf(false) }
    val battery = slot == "battery"
    Card(Modifier.fillMaxWidth()) {
        SettingsChoice(resources.getString(R.string.icon_part_scope), listOf(resources.getString(R.string.icon_shared), resources.getString(R.string.icon_current_state_only)), if (specific) 1 else 0, { specific = it == 1 }, enabled = enabled)
        BasicComponent(stateTitle(context, slot, state), if (specific && battery && state == "full")
            resources.getString(R.string.icon_used_when_fully_charged_and_still_plugged)
            else if (specific) resources.getString(R.string.icon_this_state_s_part_takes_precedence_removing)
            else resources.getString(R.string.icon_shared_parts_apply_to_unconfigured_states_missing))
        for (part in IconParts.parts(slot, state)) {
            val shared = IconParts.sharedKey(styles, slot, state, part)
            val single = part == "bolt"
            val local = "$state.$part"
            val target = if (specific && !single) local else shared
            val image = styles.image(slot, target)
            val visible = IconParts.visible(styles, slot, state, part)
            if (!visible && image == null) continue
            val name = when (part) {
                "main" -> if (specific) resources.getString(R.string.icon_current_state_main_image) else if (shared == "headset") resources.getString(R.string.icon_headphone_main_image) else resources.getString(R.string.icon_bluetooth_main_image)
                "arrows" -> resources.getString(R.string.icon_connection_arrows)
                "shell" -> if (battery) resources.getString(R.string.icon_battery_shell) else resources.getString(R.string.icon_accessory_battery_shell)
                "fill" -> if (battery) resources.getString(R.string.icon_full_battery_fill) else resources.getString(R.string.icon_accessory_battery_fill)
                else -> resources.getString(R.string.icon_charging_bolt)
            }
            val hint = when {
                !visible -> resources.getString(R.string.icon_the_current_display_settings_hide_this_part)
                !single && !specific && styles.image(slot, local) != null -> resources.getString(R.string.icon_the_current_state_has_its_own_part)
                image != null -> if (image.svg()) resources.getString(R.string.icon_imported_svg) else resources.getString(R.string.icon_imported_bitmap)
                !single && battery && state == "full" && styles.image(slot, "charging.$part") != null ->
                    resources.getString(R.string.icon_uses_the_charging_part)
                !single && specific && styles.image(slot, shared) != null -> resources.getString(R.string.icon_uses_the_shared_part)
                single -> resources.getString(R.string.icon_shared_across_plugged_in_states_at_full)
                part == "arrows" -> resources.getString(R.string.icon_uses_the_arrow_animation_setting_during_transfers)
                else -> resources.getString(R.string.icon_no_image_imported)
            }
            key(target) {
                BasicComponent(resources.getString(if (image == null) R.string.icon_import_1_s else R.string.icon_replace_1_s, name), hint, enabled = enabled,
                    onClick = { pick(target) })
                if (image != null) {
                    SwitchPreference(image.tint(), { save(styles.withImage(slot, target, image.withTint(it))) },
                        resources.getString(R.string.icon_use_system_tint), summary = if (part == "fill") resources.getString(R.string.icon_when_enabled_tint_follows_the_battery_state) else resources.getString(R.string.icon_turning_this_off_keeps_the_original_image),
                        enabled = enabled)
                    BasicComponent(resources.getString(R.string.icon_remove_1_s, name), enabled = enabled, onClick = {
                        val scope = if (single || specific) stateTitle(context, slot, state) else resources.getString(R.string.icon_shared)
                        onModal(SettingsModal.Confirm(resources.getString(R.string.icon_remove_part), resources.getString(R.string.icon_remove_1_s_2_s_other_parts, scope, name)) {
                            save(styles.withImage(slot, target, null))
                        })
                    })
                }
            }
        }
        BasicComponent(resources.getString(R.string.icon_image_specifications), if (battery)
            resources.getString(R.string.icon_use_a_32_15_canvas_for_the)
            else resources.getString(R.string.icon_import_the_main_image_and_arrows_separately))
    }
}

@Composable
private fun SpeedControls(s: SpeedStyle, enabled: Boolean, sample: Int, selectSample: (Int) -> Unit,
                          commit: (SpeedStyle, Boolean) -> Unit) {
    val resources = LocalResources.current
    var editing by rememberSaveable { mutableStateOf(false) }
    fun update(layout: SpeedStyle.Layout = s.layout(), units: SpeedStyle.Units = s.units(),
               suffix: SpeedStyle.Suffix = s.suffix(), custom: String = s.custom(), decimals: Int = s.decimals(),
               font: SpeedStyle.Font = s.font(), valueSize: Int = s.numberSize(), unitSize: Int = s.unitSize(),
               valueWeight: Int = s.numberWeight(), unitWeight: Int = s.unitWeight(), gap: Int = s.gap(),
               done: Boolean = true) =
        commit(SpeedStyle(layout, units, suffix, custom, decimals, font, valueSize, unitSize,
            valueWeight, unitWeight, gap), done)
    SettingsChoice(resources.getString(R.string.icon_display_layout), listOf(resources.getString(R.string.icon_system_default_2), resources.getString(R.string.icon_custom_two_rows), resources.getString(R.string.icon_custom_single_row)), s.layout().ordinal,
        { update(layout = SpeedStyle.Layout.values()[it]) }, enabled = enabled)
    SettingsChoice(resources.getString(R.string.icon_preview_sample), listOf(resources.getString(R.string.icon_idle), "875 KB/s", "1.25 MB/s", "125 MB/s"), sample, selectSample)
    if (!s.enabled()) {
        BasicComponent(resources.getString(R.string.icon_live_reading), resources.getString(R.string.icon_follow_the_system_network_speed_switch_and))
        return
    }
    SettingsChoice(resources.getString(R.string.icon_speed_units), listOf(resources.getString(R.string.icon_system_default_2), resources.getString(R.string.icon_automatic_bytes_b_s), resources.getString(R.string.icon_automatic_bits_bps), resources.getString(R.string.icon_fixed_kb_s),
        resources.getString(R.string.icon_fixed_mb_s), resources.getString(R.string.icon_fixed_mbps)), s.units().ordinal,
        { update(units = SpeedStyle.Units.values()[it]) }, enabled = enabled)
    if (s.units() != SpeedStyle.Units.SYSTEM) {
        SettingsChoice(resources.getString(R.string.icon_decimal_places), listOf(resources.getString(R.string.icon_automatic), resources.getString(R.string.icon_whole_number), resources.getString(R.string.icon_1_place), resources.getString(R.string.icon_2_places)), s.decimals() + 1,
            { update(decimals = it - 1) }, enabled = enabled)
    }
    SettingsChoice(resources.getString(R.string.icon_unit_display), listOf(resources.getString(R.string.icon_full), resources.getString(R.string.icon_omit_s_or_ps), resources.getString(R.string.icon_prefix_only_k_m_g), resources.getString(R.string.icon_hidden), resources.getString(R.string.icon_custom)),
        s.suffix().ordinal, {
            if (SpeedStyle.Suffix.values()[it] == SpeedStyle.Suffix.CUSTOM) editing = true
            else update(suffix = SpeedStyle.Suffix.values()[it])
        }, enabled = enabled)
    if (s.suffix() == SpeedStyle.Suffix.CUSTOM)
        BasicComponent(resources.getString(R.string.icon_custom_unit_text), s.custom(), enabled = enabled, onClick = { editing = true })
    if (editing) {
        var input by rememberSaveable { mutableStateOf(s.custom().ifBlank { "{unit}/秒" }) }
        WindowDialog(true, resources.getString(R.string.icon_custom_unit_text), { editing = false },
            resources.getString(R.string.icon_up_to_16_characters_unit_represents_kb)) {
            Column(Modifier.imePadding()) {
                TextField(input, { input = it }, resources.getString(R.string.icon_unit_text), Modifier.fillMaxWidth(), singleLine = true)
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton(resources.getString(R.string.icon_cancel), { editing = false }, Modifier.weight(1f))
                    TextButton(resources.getString(R.string.icon_save), {
                        update(suffix = SpeedStyle.Suffix.CUSTOM, custom = input)
                        editing = false
                    }, Modifier.weight(1f), enabled && input.isNotBlank() && SpeedStyle.validText(input))
                }
            }
        }
    }
    SettingsChoice(resources.getString(R.string.icon_font), listOf(resources.getString(R.string.icon_system_font), resources.getString(R.string.icon_condensed_font), resources.getString(R.string.icon_monospace)), s.font().ordinal,
        { update(font = SpeedStyle.Font.values()[it]) }, enabled = enabled)
    val defaults = SpeedStyle.DEFAULT
    NumberSetting(resources.getString(R.string.icon_number_size), s.numberSize(), NumberScale(12..40, defaults.numberSize(), "dp", divisor = 2), enabled, tag = "数字字号") { v, done ->
        update(valueSize = v, done = done)
    }
    NumberSetting(resources.getString(R.string.icon_number_weight), s.numberWeight(), NumberScale(100..900, defaults.numberWeight(), step = 10), enabled, tag = "数字字重") { v, done ->
        update(valueWeight = v, done = done)
    }
    if (s.suffix() != SpeedStyle.Suffix.HIDDEN) {
        NumberSetting(resources.getString(R.string.icon_unit_size), s.unitSize(), NumberScale(10..36, defaults.unitSize(), "dp", divisor = 2), enabled, tag = "单位字号") { v, done ->
            update(unitSize = v, done = done)
        }
        NumberSetting(resources.getString(R.string.icon_unit_weight), s.unitWeight(), NumberScale(100..900, defaults.unitWeight(), step = 10), enabled, tag = "单位字重") { v, done ->
            update(unitWeight = v, done = done)
        }
        NumberSetting(if (s.layout() == SpeedStyle.Layout.DOUBLE) resources.getString(R.string.icon_row_spacing) else resources.getString(R.string.icon_spacing_between_number_and_unit), s.gap(),
            NumberScale(0..24, defaults.gap(), "dp", divisor = 4), enabled, tag = if (s.layout() == SpeedStyle.Layout.DOUBLE) "行间距" else "数字与单位间距") { v, done -> update(gap = v, done = done) }
    }
    BasicComponent(resources.getString(R.string.icon_unit_conversion), resources.getString(R.string.icon_use_live_system_readings_byte_units_scale))
}

@Composable
private fun BluetoothStyle(bt: IconStyles.Bluetooth, enabled: Boolean, save: (IconStyles.Bluetooth, Boolean) -> Unit) {
    val resources = LocalResources.current
    fun update(headphones: Boolean = bt.headphones(), arrows: Boolean = bt.arrows(), battery: Boolean = bt.battery(),
               red: Boolean = bt.lowRed(), animate: Boolean = bt.animate(), size: Int = bt.size(), gap: Int = bt.gapQuarters(),
               airPods: Boolean = bt.airPods(), done: Boolean = true) =
        save(IconStyles.Bluetooth(headphones, arrows, battery, red, animate, size, gap, airPods), done)
    SwitchPreference(bt.headphones(), { update(headphones = it) }, resources.getString(R.string.icon_automatically_switch_to_a_headphone_icon),
        enabled = enabled, summary = resources.getString(R.string.icon_use_the_headphone_image_when_headphones_are))
    if (bt.headphones()) SettingsChoice(resources.getString(R.string.icon_headphone_icon), listOf(resources.getString(R.string.icon_over_ear_headphones), "AirPods"), if (bt.airPods()) 1 else 0,
        { update(airPods = it == 1) }, enabled = enabled)
    SwitchPreference(bt.arrows(), { update(arrows = it) }, resources.getString(R.string.icon_show_connection_arrows),
        enabled = enabled, summary = resources.getString(R.string.icon_show_arrows_to_the_right_of_bluetooth))
    if (bt.arrows()) SwitchPreference(bt.animate(), { update(animate = it) }, resources.getString(R.string.icon_blink_arrows_during_transfer), enabled = enabled)
    SwitchPreference(bt.battery(), { update(battery = it) }, resources.getString(R.string.icon_show_accessory_battery),
        enabled = enabled, summary = resources.getString(R.string.icon_follow_the_device_selected_by_android_hide))
    if (bt.battery()) {
        SwitchPreference(bt.lowRed(), { update(red = it) }, resources.getString(R.string.icon_show_low_battery_in_red), enabled = enabled,
            summary = resources.getString(R.string.icon_the_accessory_battery_fill_turns_red_at))
        NumberSetting(resources.getString(R.string.icon_accessory_battery_size), bt.size(), NumberScale(60..150, IconStyles.Bluetooth.DEFAULT.size(), "%"), enabled, tag = "配件电池大小") { v, done ->
            update(size = v, done = done)
        }
    }
    if (bt.battery() || bt.arrows()) NumberSetting(resources.getString(R.string.icon_arrow_or_battery_spacing), bt.gapQuarters(),
        NumberScale(0..20, IconStyles.Bluetooth.DEFAULT.gapQuarters(), "dp", divisor = 4), enabled, tag = "箭头或电池间距") { value, done ->
        update(gap = value, done = done)
    }
}

@Composable
internal fun NetworkLettering(s: IconStyles.Lettering, enabled: Boolean, commit: (IconStyles.Lettering, Boolean) -> Unit) {
    val resources = LocalResources.current
    fun update(size: Int = s.size(), weight: Int = s.weight(), width: Int = s.width(), spacing: Int = s.spacing(),
               suffix: Int = s.suffixSize(), offset: Int = s.suffixOffset(),
               adjustment: Int = s.widthAdjustment(), done: Boolean = true) =
        commit(IconStyles.Lettering(size, weight, width, spacing, suffix, offset, adjustment), done)
    BasicComponent(resources.getString(R.string.icon_advanced_network_label_settings), resources.getString(R.string.icon_applies_to_built_in_ios_27_labels))
    val defaults = IconStyles.Lettering.DEFAULT
    NumberSetting(resources.getString(R.string.icon_font_size), s.size(), NumberScale(60..150, defaults.size(), "%"), enabled, tag = "字号") { v, done -> update(size = v, done = done) }
    NumberSetting(resources.getString(R.string.icon_font_weight), s.weight(), NumberScale(100..1000, defaults.weight(), step = 10), enabled, tag = "字重") { v, done ->
        update(weight = v, done = done)
    }
    // A width of zero is the separate automatic mode. Resetting manual width keeps that switch off.
    val manualWidth = NumberScale(IconStyles.Lettering.MIN_WIDTH..IconStyles.Lettering.MAX_WIDTH, 100, "%")
    SwitchPreference(s.width() == 0, { update(width = if (it) 0 else manualWidth.default) }, resources.getString(R.string.icon_choose_character_width_by_network_type),
        summary = resources.getString(R.string.icon_use_separate_character_widths_for_5ga_lte), enabled = enabled)
    if (s.width() == 0) {
        val adjustment = NumberScale(IconStyles.Lettering.MIN_ADJUSTMENT..IconStyles.Lettering.MAX_ADJUSTMENT,
            defaults.widthAdjustment(), "%", showPlus = true)
        NumberSetting(resources.getString(R.string.icon_fine_tune_character_width), s.widthAdjustment(), adjustment, enabled,
            summary = resources.getString(R.string.icon_adjust_each_default_width_at_10_5g), tag = "字宽微调") { v, done ->
            update(adjustment = v, done = done)
        }
    } else {
        NumberSetting(resources.getString(R.string.icon_character_width), s.width(), manualWidth, enabled, tag = "字宽") { v, done -> update(width = v, done = done) }
    }
    NumberSetting(resources.getString(R.string.icon_letter_spacing), s.spacing(), NumberScale(-4..12, defaults.spacing(), "dp", divisor = 4), enabled, tag = "字距") { v, done ->
        update(spacing = v, done = done)
    }
    NumberSetting(resources.getString(R.string.icon_suffix_size), s.suffixSize(), NumberScale(50..150, defaults.suffixSize(), "%"), enabled, tag = "后缀大小") { v, done ->
        update(suffix = v, done = done)
    }
    NumberSetting(resources.getString(R.string.icon_suffix_vertical_offset), s.suffixOffset(), NumberScale(-16..16, defaults.suffixOffset(), "dp", divisor = 4), enabled, tag = "后缀垂直偏移") { v, done ->
        update(offset = v, done = done)
    }
    BasicComponent(resources.getString(R.string.icon_reset_network_label_text), enabled = enabled && s != IconStyles.Lettering.DEFAULT,
        onClick = { commit(IconStyles.Lettering.DEFAULT, true) })
}

@Composable
private fun GapControl(savedGap: Int, enabled: Boolean, commitGap: (Int, Boolean) -> Unit) {
    val resources = LocalResources.current
    NumberSetting(resources.getString(R.string.icon_network_and_battery_indicator_spacing), savedGap, NumberScale(0..48, IconStyles.DEFAULT_GAP, "dp", divisor = 4), enabled,
        summary = resources.getString(R.string.icon_adjust_the_space_between_signal_the_network),
        extra = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(resources.getString(R.string.icon_compact_5), { commitGap(20, true) }, Modifier.weight(1f), enabled)
                TextButton(resources.getString(R.string.icon_standard_6), { commitGap(IconStyles.DEFAULT_GAP, true) }, Modifier.weight(1f), enabled)
                TextButton(resources.getString(R.string.icon_spacious_8), { commitGap(32, true) }, Modifier.weight(1f), enabled)
            }
        }, change = commitGap, tag = "网络与电池间距")
}
