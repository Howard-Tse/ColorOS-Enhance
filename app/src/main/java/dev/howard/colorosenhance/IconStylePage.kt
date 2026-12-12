package dev.howard.colorosenhance

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import dev.howard.colorosenhance.settings.NativeNumberInput
import com.howard.batterypercentweight.TypographySettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.howard.colorosenhance.icons.*
import dev.howard.colorosenhance.icons.IconStyles.Flag
import dev.howard.colorosenhance.icons.IconStyles.Style
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val iconOptions = listOf(
    Triple(Flag.MERGE, "整合 Wi-Fi 与网络类型", "保留蜂窝信号，按实际默认网络显示 Wi-Fi 或移动网络字标。两者都关闭时收起这个位置。"),
    Triple(Flag.NO_TYPE, "隐藏原厂网络类型", "不影响整合位置的 5G、5GA、4G 等字标。"),
    Triple(Flag.NO_MOBILE_DATA, "隐藏移动数据箭头", null),
    Triple(Flag.NO_WIFI_VERSION, "隐藏 Wi-Fi 版本号", null),
    Triple(Flag.NO_WIFI_DATA, "隐藏 Wi-Fi 数据箭头", null)
).associateBy { it.first }

private fun signalLabel(value: String) = if (value == "sos") "SOS" else "$value 格"

internal fun stateTitle(slot: String, key: String): String = when (slot) {
    "stacked_mobile" -> "上排 " + signalLabel(key.substringBefore('-')) + " · 下排 " + signalLabel(key.substringAfter('-'))
    "wifi", "mobile" -> if (key == "warning") "已连接，互联网不可用" else signalLabel(key)
    "bluetooth" -> when (key) {
        "idle" -> "已开启，未连接"
        "connected" -> "普通设备 · 无电量信息"
        "device_power" -> "普通设备 · 有电量"
        "headphones" -> "蓝牙耳机 · 无电量信息"
        "headphones_power" -> "蓝牙耳机 · 有电量"
        "transfer" -> "文件传输"
        else -> "通用图片 · 未单独导入的状态"
    }
    else -> when (key) {
        "normal" -> "普通"
        "low" -> "低电量"
        "lowpower" -> "省电模式"
        "charging" -> "充电中"
        "mute" -> "静音"
        "vibrate" -> "振动"
        "default" -> "默认"
        else -> key
    }
}

@Composable
internal fun IconStylePage(activity: MainActivity, controller: SettingsUiController,
                          state: SettingsCoordinator.State, battery: SettingsCoordinator.State,
                          modifier: Modifier, slots: List<String>, shadeSlots: List<String>, selected: String?, searching: Boolean,
                          onModal: (SettingsModal) -> Unit, feedback: (String) -> Unit, initialTab: Int) {
    val styles = remember(state.revision()) { IconStyles.from(state.values()) }
    val typography = remember(battery.revision()) { TypographySettings.from(battery.values()) }
    val renderer = remember(typography) { IconPreviewRenderer(activity, typography) }
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf("") }
    var revision by rememberSaveable { mutableLongStateOf(-1L) }
    val enabled = state.writable() && !importing
    val active = state.values()["enabled"] == true
    val shadeOnly = remember(state.revision(), shadeSlots) {
        shadeSlots.filterTo(mutableSetOf()) { state.values()[StatusIconConfig.PREFIX + it] == true }
    }
    fun toggleShade(slot: String, checked: Boolean) {
        feedback(controller.toggle("icons", StatusIconConfig.PREFIX + slot, checked))
    }
    fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    fun save(value: IconStyles) {
        val encoded = value.encode()
        if (encoded.length > IconStyles.MAX_LENGTH) message("图标配置已超过 320 KiB，请移除部分导入图片或换用更小的图片。")
        else feedback(controller.put("icons", IconStyles.KEY, encoded, state.revision()))
    }
    if (selected == null) {
        IconStyleList(modifier, slots, renderer, styles, searching, enabled, active,
            shadeSlots, shadeOnly, initialTab == IconStyleCatalog.SHADE_TAB, ::toggleShade,
            { feedback(controller.toggle("icons", "enabled", it)) },
            { ios -> if (ios) feedback(controller.applyIconPreset(state.revision())) else save(styles.preset(false)) },
            activity::openIconStyle)
        return
    }
    val states = remember(selected) { IconStyles.states(selected) }
    val representative = remember(styles, selected) { IconStyleCatalog.sample(styles, selected) }
    var status by rememberSaveable(selected) { mutableStateOf(representative.state()) }
    val image = styles.image(selected, status)
    val style = styles.style(selected)
    val source = IconStyleCatalog.source(styles, selected, status)
    var level by rememberSaveable { mutableIntStateOf(72) }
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
    val charge = if (selected == "battery") when (status) {
        "low" -> 1
        "charging" -> 2
        "lowpower" -> 3
        else -> 0
    } else 0
    val followSelection = when (selected) {
        "mobile", "stacked_mobile" -> signal == 0
        "wifi", "network" -> network == 0
        else -> true
    }
    var draft by remember(styles) { mutableStateOf<IconStyles?>(null) }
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
            if (revision != state.revision()) feedback("conflict")
            else scope.launch {
                importing = true
                try {
                    val decoded = withContext(Dispatchers.IO) {
                        activity.contentResolver.openInputStream(uri)?.use { IconImport.read(it, tint) }
                    }
                    if (decoded != null) save(styles.withImage(slot, key, decoded)) else message("无法读取图片。")
                } catch (error: java.io.IOException) {
                    message(error.message ?: "图片读取失败。")
                } catch (_: SecurityException) {
                    message("无法读取所选图片。")
                } catch (_: IllegalArgumentException) {
                    message("图片格式或大小超出限制。")
                } finally { importing = false }
            }
        }
    }
    val list = rememberLazyListState()
    BoxWithConstraints(modifier.padding(horizontal = SettingsPageGutter)) {
        val compact = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            IconPreviewPanel(renderer, draft ?: styles, selected, status, level, combo,
                if (supportCombo) ({ combo = !combo; list.requestScrollToItem(0) }) else null,
                if (signal == 0) sample.ordinal else signal - 1,
                if (network == 0) link else network - 1, if (power == 0) charge else power - 1, compact, followSelection)
            LazyColumn(Modifier.weight(1f), state = list,
                contentPadding = PaddingValues(bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (combo) item("combination") {
                    Card(Modifier.fillMaxWidth()) {
                        GapControl(styles.gapQuarters(), enabled) { value, commit -> change(styles.withGap(value), commit) }
                        val follow = "跟随所选状态"
                        SettingsChoice("蜂窝信号", listOf(if (selected.endsWith("mobile")) follow else sample.title + "（默认）") +
                            signalScenarios.map { it.title }, signal, { signal = it })
                        SettingsChoice("网络", listOf(if (selected == "network" || selected == "wifi") follow else "Wi-Fi（默认）") +
                            networkScenarios, network, { network = it })
                        SettingsChoice("电池", listOf(if (selected == "battery") follow else "68%（默认）") +
                            powerScenarios, power, { power = it })
                        BasicComponent("仅模拟 iOS 27 组合", "保留导入图片。预览不会改变手机的网络或电量。")
                    }
                }
                item("states") {
                    Card(Modifier.fillMaxWidth()) {
                        if (selected in shadeSlots) {
                            SwitchPreference(selected in shadeOnly, { toggleShade(selected, it) }, "仅下拉后显示",
                                enabled = enabled && active, summary = if (active)
                                    "普通状态栏隐藏，下拉通知中心或控制中心时按系统状态显示。"
                                else "请先启用状态栏图标增强。")
                        }
                        if (selected == "stacked_mobile") {
                            SwitchPreference(styles.has(Flag.STACK), { save(styles.flag(Flag.STACK, it)) },
                                "iOS 27 双卡堆叠信号", enabled = enabled, summary = "上排为当前数据卡，下排为另一张卡。")
                        } else if (IconStyles.builtin(selected)) {
                            SettingsChoice("未导入时使用", listOf("原厂", "内置 iOS 27"), if (style.ios()) 1 else 0,
                                { save(styles.withStyle(selected, style.ios(it == 1))) }, enabled = enabled)
                        }
                        if (states.size > 1) {
                            IconSection(if (selected == "stacked_mobile") "图标状态 · 上排 / 下排" else "图标状态",
                                Modifier.padding(top = 6.dp, bottom = 10.dp))
                            IconStateGrid(renderer, styles, selected, states, status,
                                onCollapse = { list.requestScrollToItem(if (combo) 1 else 0) }) {
                                status = it
                                when (selected) {
                                    "network", "wifi" -> network = 0
                                    "mobile", "stacked_mobile" -> signal = 0
                                    "battery" -> power = 0
                                }
                            }
                        }
                        val caption = when {
                            selected == "bluetooth" && status == "default" -> "通用图片用于所有未单独导入的蓝牙状态。"
                            source == "通用图片" -> "使用蓝牙通用图片。单独导入后优先使用此状态的图片。"
                            selected == "volume" && status == "vibrate" && image == null -> "振动状态沿用原厂图标，也可单独导入。"
                            image != null -> "已导入的图片优先于所选样式。"
                            else -> "支持 PNG、WebP、JPEG，最长边缩至 128 像素。"
                        }
                        val action = if (importing) "正在读取图片…" else if (image == null) "导入图片" else "更换图片"
                        BasicComponent(if (states.size > 1) action + " · " + stateTitle(selected, status) else action,
                            caption, enabled = enabled, onClick = {
                                pending = selected + "/" + status
                                revision = state.revision()
                                picker.launch(arrayOf("image/png", "image/webp", "image/jpeg"))
                            })
                        if (image != null) {
                            SwitchPreference(image.tint(), {
                                save(styles.withImage(selected, status, IconStyles.Image(image.png(), it)))
                            }, "随系统着色", summary = "关闭后保留图片原色。", enabled = enabled)
                            val target = status
                            BasicComponent("移除此状态图片", enabled = enabled, onClick = {
                                onModal(SettingsModal.Confirm("移除图片", "移除「" + stateTitle(selected, target) + "」的图片并恢复原有显示规则？") {
                                    save(styles.withImage(selected, target, null))
                                })
                            })
                        }
                        if (selected == "bluetooth" && status.endsWith("_power") && source == IconStyleCatalog.IOS && styles.bluetooth().battery()) {
                            BasicComponent("预览配件电量", "仅影响上方预览", endActions = { Text(level.toString() + "%", fontSize = 14.sp) },
                                bottomAction = { Slider(level.toFloat(), { level = it.roundToInt() }, Modifier.fillMaxWidth(), true, 0f..100f, 99) {} })
                        }
                    }
                }
                val options = IconStyleCatalog.options(selected)
                if (options.isNotEmpty()) item("options") {
                    Card(Modifier.fillMaxWidth()) {
                        for (flag in options) {
                            val (_, title, summary) = iconOptions.getValue(flag)
                            SwitchPreference(styles.has(flag), { save(styles.flag(flag, it)) }, title, enabled = enabled, summary = summary)
                        }
                        if (selected == "wifi" && style.ios()) BasicComponent("网络异常提示",
                            "Wi-Fi 需登录或持续未通过互联网验证时显示感叹号。实际走移动网络时，整合位置显示蜂窝字标。")
                    }
                }
                if (selected == "bluetooth" && style.ios()) item("bluetooth") {
                    Card(Modifier.fillMaxWidth()) {
                        BluetoothStyle(styles.bluetooth(), enabled) { value, commit -> change(styles.withBluetooth(value), commit) }
                    }
                }
                if (selected == "battery") item("battery") {
                    Card(Modifier.fillMaxWidth()) {
                        val hidden = typography.hidesInsideText()
                        SwitchPreference(!hidden && styles.has(Flag.NUMBER), { save(styles.flag(Flag.NUMBER, it)) },
                            "iOS 27 电池内显数字", enabled = enabled && !hidden,
                            summary = if (hidden) "已启用「隐藏内显文字」。取消隐藏后恢复之前的选择。"
                                else "关闭后只显示电量。充电时绿色加闪电，省电时黄色，普通电量不超过 20% 时红色。")
                        SwitchPreference(typography.enabled(), { feedback(controller.toggle("battery", "enabled", it)) },
                            "启用电池文字调整", summary = "原厂和 iOS 27 共用内显文字设置。导入图片中已有的数字保持原样。",
                            enabled = battery.writable())
                        for (item in SettingsCatalog.find("battery").items()) key(item.key()) {
                            SettingItem("battery", item, battery, controller, onModal, feedback)
                        }
                        BasicComponent("重置电池文字", enabled = battery.writable(), onClick = {
                            onModal(SettingsModal.Confirm("重置电池文字", "关闭文字调整，重置隐藏选项和文字参数，保留图标样式与导入图片。") {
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
                        BasicComponent("网络与电池间距", "当前 " + (styles.gapQuarters()/4f).toString().removeSuffix(".0") +
                            " dp，打开 iOS 27 组合预览调整。", onClick = {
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
                        IconSlider("大小", style.size(), 50..200, "%", enabled) { v, done -> adjust(done, size = v) }
                        QuarterSlider("左间距", style.left(), -32..64, enabled) { v, done -> adjust(done, left = v) }
                        QuarterSlider("右间距", style.right(), -32..64, enabled) { v, done -> adjust(done, right = v) }
                        QuarterSlider("上下偏移", style.offset(), -32..32, enabled) { v, done -> adjust(done, offset = v) }
                        BasicComponent("重置此图标", "恢复原厂样式与尺寸，移除此图标的全部导入图片。",
                            enabled = enabled && (styles.changed(selected) || selected == "network" && styles.hasLettering()
                                    || selected == "bluetooth" && styles.bluetooth() != IconStyles.Bluetooth.DEFAULT),
                            onClick = {
                                if (representative.count() == 0) save(styles.reset(selected))
                                else onModal(SettingsModal.Confirm("重置" + IconStyleCatalog.title(selected),
                                    "将移除此图标的 " + representative.count() + " 张导入图片，其他图标不受影响。") {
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
private fun BluetoothStyle(bt: IconStyles.Bluetooth, enabled: Boolean, save: (IconStyles.Bluetooth, Boolean) -> Unit) {
    fun update(headphones: Boolean = bt.headphones(), arrows: Boolean = bt.arrows(), battery: Boolean = bt.battery(),
               red: Boolean = bt.lowRed(), animate: Boolean = bt.animate(), size: Int = bt.size(), gap: Int = bt.gapQuarters(),
               airPods: Boolean = bt.airPods(), done: Boolean = true) =
        save(IconStyles.Bluetooth(headphones, arrows, battery, red, animate, size, gap, airPods), done)
    SwitchPreference(bt.headphones(), { update(headphones = it) }, "自动切换耳机图标",
        enabled = enabled, summary = "所有识别到的蓝牙耳机共用所选图标。导入的整张图片优先。")
    if (bt.headphones()) SettingsChoice("耳机图标", listOf("头戴式", "AirPods"), if (bt.airPods()) 1 else 0,
        { update(airPods = it == 1) }, enabled = enabled)
    SwitchPreference(bt.arrows(), { update(arrows = it) }, "显示连接箭头",
        enabled = enabled, summary = "普通设备已连接且未显示电池时，在蓝牙符号右侧显示箭头。")
    if (bt.arrows()) SwitchPreference(bt.animate(), { update(animate = it) }, "传输时闪烁箭头", enabled = enabled)
    SwitchPreference(bt.battery(), { update(battery = it) }, "显示配件电量",
        enabled = enabled, summary = "跟随系统选中的设备，电量不可用时收起竖向电池。")
    if (bt.battery()) {
        SwitchPreference(bt.lowRed(), { update(red = it) }, "低电量显示红色", enabled = enabled,
            summary = "配件电量不超过 20% 时，电池填充变为红色。")
        IconSlider("配件电池大小", bt.size(), 60..150, "%", enabled) { value, done -> update(size = value, done = done) }
    }
    if (bt.battery() || bt.arrows()) QuarterSlider("箭头或电池间距", bt.gapQuarters() / 4f, 0..20, enabled) { value, done ->
        update(gap = (value * 4).roundToInt(), done = done)
    }
}

@Composable
private fun NetworkLettering(s: IconStyles.Lettering, enabled: Boolean, commit: (IconStyles.Lettering, Boolean) -> Unit) {
    fun update(size: Int = s.size(), weight: Int = s.weight(), width: Int = s.width(), spacing: Int = s.spacing(),
               suffix: Int = s.suffixSize(), offset: Int = s.suffixOffset(), done: Boolean = true) =
        commit(IconStyles.Lettering(size, weight, width, spacing, suffix, offset), done)
    BasicComponent("网络文字高级设置", "适用于内置 iOS 27 字标。不同网络共用设置，已导入的图片优先。")
    IconSlider("字号", s.size(), 60..150, "%", enabled) { value, done -> update(size = value, done = done) }
    IconSlider("字重", s.weight(), 100..1000, "", enabled, step = 10) { value, done -> update(weight = value, done = done) }
    SwitchPreference(s.width() == 0, { update(width = if (it) 0 else 100) }, "按网络类型自动选择字宽",
        summary = "为 5GA、LTE、5G+ 等分别匹配字宽。", enabled = enabled)
    if (s.width() != 0) IconSlider("字宽", s.width(), 60..100, "%", enabled) { value, done -> update(width = value, done = done) }
    QuarterSlider("字距", s.spacing() / 4f, -4..12, enabled) { value, done -> update(spacing = (value * 4).roundToInt(), done = done) }
    IconSlider("后缀大小", s.suffixSize(), 50..150, "%", enabled) { value, done -> update(suffix = value, done = done) }
    QuarterSlider("后缀垂直偏移", s.suffixOffset() / 4f, -16..16, enabled) { value, done -> update(offset = (value * 4).roundToInt(), done = done) }
    BasicComponent("重置网络文字", enabled = enabled && s != IconStyles.Lettering.DEFAULT,
        onClick = { commit(IconStyles.Lettering.DEFAULT, true) })
}

@Composable
private fun QuarterSlider(title: String, value: Float, range: IntRange, enabled: Boolean, save: (Float, Boolean) -> Unit) {
    IconSlider(title, (value * 4).roundToInt(), range, " dp", enabled, divisor = 4) { v, done -> save(v / 4f, done) }
}

@Composable
private fun IconSlider(title: String, value: Int, range: IntRange, unit: String, enabled: Boolean, divisor: Int = 1,
                       step: Int = 1, save: (Int, Boolean) -> Unit) {
    var current by remember(title, value) { mutableIntStateOf(value) }
    val label = if (divisor == 1) current.toString() else (current.toFloat() / divisor).toString().removeSuffix(".0")
    BasicComponent(title, enabled = enabled, endActions = { Text(label + unit, fontSize = 14.sp) },
        bottomAction = {
            Slider(current.toFloat(), { current = (it / step).roundToInt() * step; save(current, false) }, Modifier.fillMaxWidth(), enabled,
                range.first.toFloat()..range.last.toFloat(), (range.last - range.first) / step - 1) {
                save(current, true)
            }
        })
}

@Composable
private fun GapControl(savedGap: Int, enabled: Boolean, commitGap: (Int, Boolean) -> Unit) {
    var gap by remember(savedGap) { mutableIntStateOf(savedGap) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val label = (gap / 4f).toString().removeSuffix(".0")
    fun applyGap(value: Int) {
        gap = value
        commitGap(value, true)
    }
    BasicComponent("网络与电池间距", "调整信号、网络字标或 Wi-Fi 与电池之间的留白。长按数值恢复 6 dp。",
        enabled = enabled, endActions = {
            SettingsNumberButton("$label dp", enabled, { editing = true }, { applyGap(IconStyles.DEFAULT_GAP) })
        }, bottomAction = {
            Column {
                Slider(gap.toFloat(), { gap = it.roundToInt(); commitGap(gap, false) }, Modifier.fillMaxWidth(), enabled, 0f..48f, 47) {
                    applyGap(gap)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton("紧凑 5", { applyGap(20) }, Modifier.weight(1f), enabled)
                    TextButton("标准 6", { applyGap(IconStyles.DEFAULT_GAP) }, Modifier.weight(1f), enabled)
                    TextButton("宽松 8", { applyGap(32) }, Modifier.weight(1f), enabled)
                }
            }
        })
    if (editing) {
        var input by rememberSaveable { mutableStateOf(label) }
        val value = NativeNumberInput.parse(input, 0, 48, 1, 4)
        WindowDialog(true, "网络与电池间距", { editing = false }, "0 – 12 dp，步长 0.25 dp") {
            Column(Modifier.imePadding()) {
                TextField(input, { input = it }, "间距（dp）", Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton("取消", { editing = false }, Modifier.weight(1f))
                    TextButton("保存", { if (value != null) { applyGap(value); editing = false } },
                        Modifier.weight(1f), enabled && value != null)
                }
            }
        }
    }
}
