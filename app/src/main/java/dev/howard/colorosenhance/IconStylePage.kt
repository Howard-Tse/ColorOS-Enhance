package dev.howard.colorosenhance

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
import androidx.compose.ui.unit.dp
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
        else -> key
    }
    else -> when (key) {
        "normal" -> "普通"
        "low" -> "低电量"
        "lowpower" -> "省电模式"
        "charging" -> "充电中"
        "full" -> "已充满"
        "paused" -> "暂停充电"
        "mute" -> "静音"
        "vibrate" -> "振动"
        "default" -> "默认"
        else -> key
    }
}

@Composable
internal fun IconStylePage(activity: MainActivity, controller: SettingsUiController,
                          state: SettingsCoordinator.State, battery: SettingsCoordinator.State,
                          modifier: Modifier, slots: List<String>, shadeSlots: List<String>, requested: String?, searching: Boolean,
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
    val display = remember(state.revision()) { StatusIconConfig.from(state.values()) }
    fun changeDisplay(slot: String, mode: Int) {
        if (mode != display.display(slot)) feedback(controller.iconDisplay(slot, mode, state.revision()))
    }
    fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
    fun save(value: IconStyles) {
        val encoded = value.encode()
        if (encoded.length > IconStyles.MAX_LENGTH) message("图标配置已超过 320 KiB，请移除部分导入图片或换用更小的图片。")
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
                        if (dynamic) {
                            SettingsChoice("编辑范围", events.map { if (it == DynamicStatusEvents.GROUP) "通用规则" else IconStyleCatalog.title(it) },
                                event, { event = it }, enabled = !importing)
                        }
                        if (selected in shadeSlots || dynamic) {
                            SettingsChoice("显示方式", StatusIconConfig.DISPLAY, display.display(selected),
                                { changeDisplay(selected, it) }, enabled = enabled && active)
                            if (!active) BasicComponent("请先启用状态栏图标增强")
                        } else if (selected == "network") {
                            SwitchPreference(display.display(selected) == 2, { changeDisplay(selected, if (it) 2 else 0) },
                                "始终隐藏网络类型字标", enabled = enabled && active,
                                summary = "同时隐藏原厂和整合位置的字标，保留信号柱与 Wi-Fi。")
                        }
                        if (live) {
                            BasicComponent("通用规则", "适用于所有动态信息。可在上方选择「人声突显」单独调整。其他事件保留系统图案、文字和显示时长。")
                            return@Card
                        }
                        if (dynamic) BasicComponent("通话中生效",
                            "保留系统提示文字和显示时长。通用规则和单项规则同时生效，优先隐藏。")
                        if (speed) {
                            SpeedControls(styles.speed(), enabled, level, { level = it }) { value, commit ->
                                change(styles.withSpeed(value), commit)
                            }
                            return@Card
                        }
                        if (selected == "mobile" || selected == "stacked_mobile") {
                            MobileSignalChoice(state, controller, feedback)
                            BasicComponent("信号来源", "选定卡后仅显示该卡的单卡信号，网络类型仍跟随实际联网通道。所选卡不可用时跟随系统。")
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
                                SwitchPreference(previewSaver, { previewSaver = it }, "预览省电模式",
                                    summary = "只改变上方预览的配色，不会更改系统省电模式。")
                            }
                            if (previewCell && status != "full" || accessory) {
                                val low = if (status == "normal") 21 else 0
                                val high = when (status) { "low" -> 20; "paused" -> 99; else -> 100 }
                                key(selected, status) {
                                    NumberSetting(if (cell) "预览电量" else "预览配件电量", level,
                                        NumberScale(low..high, previewLevel(selected, status), "%"),
                                        summary = if (status == "charging") "达到 100% 时内显数字居中。选择「已充满」可预览停止充电后变淡的闪电。"
                                            else "仅影响上方预览") { value, _ -> level = value }
                                }
                            }
                            return@Card
                        }
                        val caption = when {
                            selected == "volume" && status == "vibrate" && image == null -> "振动状态沿用原厂图标，也可单独导入。"
                            image?.svg() == true -> "已导入 SVG，按显示尺寸绘制矢量图形。"
                            image != null -> "已导入的图片优先于所选样式。"
                            else -> "支持静态 SVG（最多 72 KiB）。PNG、WebP、JPEG 最长边缩至 128 像素。"
                        }
                        val action = if (importing) "正在读取图片…" else if (image == null) "导入图片" else "更换图片"
                        BasicComponent(if (states.size > 1) action + " · " + stateTitle(selected, status) else action,
                            caption, enabled = enabled, onClick = { pick(status) })
                        if (image != null) {
                            SwitchPreference(image.tint(), {
                                save(styles.withImage(selected, status, image.withTint(it)))
                            }, "随系统着色", summary = "关闭后保留图片原色。", enabled = enabled)
                            val target = status
                            BasicComponent("移除此状态图片", enabled = enabled, onClick = {
                                onModal(SettingsModal.Confirm("移除图片", "移除「" + stateTitle(selected, target) + "」的图片并恢复原有显示规则？") {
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
                            val (_, title, summary) = iconOptions.getValue(flag)
                            SwitchPreference(styles.has(flag), { save(styles.flag(flag, it)) }, title, enabled = enabled, summary = summary)
                        }
                        if (selected == "wifi" && style.ios()) BasicComponent("网络异常提示",
                            "Wi-Fi 需登录或持续未通过互联网验证时显示感叹号。实际走移动网络时，整合位置显示蜂窝字标。")
                        if (selected == "network") BasicComponent("字标显示条件",
                            "跟随系统实际显示的字标。5GUW、5GUC 等取决于运营商和地区，预览不会切换手机网络。")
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
                            "iOS 27 和自定义电池内显数字", enabled = enabled && !hidden,
                            summary = if (hidden) "已启用「隐藏内显文字」。取消隐藏后恢复之前的选择。"
                                else "接电充满后数字居中，关闭内显时保留闪电。省电优先显示黄色，其次是低电量红色、暂停充电灰色和充电绿色。")
                        SwitchPreference(typography.enabled(), { feedback(controller.toggle("battery", "enabled", it)) },
                            "启用电池文字调整", summary = "原厂、iOS 27 和自定义电池共用内显文字设置。",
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
                        NumberSetting("大小", style.size(), NumberScale(50..200, Style.STOCK.size(), "%"), enabled) { v, done ->
                            adjust(done, size = v)
                        }
                        val margin = NumberScale(-32..64, 0, "dp", divisor = 4)
                        NumberSetting("左间距", (style.left() * 4).roundToInt(), margin, enabled) { v, done ->
                            adjust(done, left = v / 4f)
                        }
                        NumberSetting("右间距", (style.right() * 4).roundToInt(), margin, enabled) { v, done ->
                            adjust(done, right = v / 4f)
                        }
                        NumberSetting("上下偏移", (style.offset() * 4).roundToInt(),
                            NumberScale(-32..32, 0, "dp", divisor = 4), enabled) { v, done ->
                            adjust(done, offset = v / 4f)
                        }
                        BasicComponent(if (speed) "重置实时网速" else "重置此图标",
                            when {
                                speed -> "恢复原厂布局、字体、单位和尺寸。"
                                live -> "恢复原厂大小、间距和位置。"
                                else -> "恢复原厂样式与尺寸，移除此图标的全部导入图片。"
                            },
                            enabled = enabled && (styles.changed(selected) || selected == "network" && styles.hasLettering()
                                    || speed && styles.speed() != SpeedStyle.DEFAULT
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
private fun PartImports(styles: IconStyles, slot: String, state: String, enabled: Boolean, pick: (String) -> Unit,
                        save: (IconStyles) -> Unit, onModal: (SettingsModal) -> Unit) {
    var specific by rememberSaveable(slot) { mutableStateOf(false) }
    val battery = slot == "battery"
    Card(Modifier.fillMaxWidth()) {
        SettingsChoice("部件范围", listOf("共用", "仅当前状态"), if (specific) 1 else 0, { specific = it == 1 }, enabled = enabled)
        BasicComponent(stateTitle(slot, state), if (specific && battery && state == "full")
            "充满后仍接电时使用。移除部件后优先沿用充电中的部件，再使用共用部件。"
            else if (specific) "本状态的部件优先，移除后恢复共用部件。"
            else "共用部件适用于未单独设置的状态。缺少的部件用 iOS 27 补齐，未自定义的状态沿用所选样式。")
        for (part in IconParts.parts(slot, state)) {
            val shared = IconParts.sharedKey(styles, slot, state, part)
            val single = part == "bolt"
            val local = "$state.$part"
            val target = if (specific && !single) local else shared
            val image = styles.image(slot, target)
            val visible = IconParts.visible(styles, slot, state, part)
            if (!visible && image == null) continue
            val name = when (part) {
                "main" -> if (specific) "当前状态主图" else if (shared == "headset") "耳机主图" else "蓝牙主图"
                "arrows" -> "连接箭头"
                "shell" -> if (battery) "电池外壳" else "配件电池外壳"
                "fill" -> if (battery) "满电填充" else "配件电池填充"
                else -> "充电闪电"
            }
            val hint = when {
                !visible -> "当前显示选项下不绘制此部件。"
                !single && !specific && styles.image(slot, local) != null -> "当前状态已单独设置。"
                image != null -> if (image.svg()) "已导入 SVG" else "已导入位图"
                !single && battery && state == "full" && styles.image(slot, "charging.$part") != null ->
                    "沿用充电中的部件"
                !single && specific && styles.image(slot, shared) != null -> "使用共用部件"
                single -> "接电状态共用。开启内显数字后，满电时隐藏闪电。"
                part == "arrows" -> "传输时跟随箭头闪烁设置。"
                else -> "未导入"
            }
            key(target) {
                BasicComponent((if (image == null) "导入" else "更换") + name, hint, enabled = enabled,
                    onClick = { pick(target) })
                if (image != null) {
                    SwitchPreference(image.tint(), { save(styles.withImage(slot, target, image.withTint(it))) },
                        "随系统着色", summary = if (part == "fill") "开启后跟随电量状态变色，关闭后保留原色。" else "关闭后保留图片原色。",
                        enabled = enabled)
                    BasicComponent("移除$name", enabled = enabled, onClick = {
                        val scope = if (single || specific) stateTitle(slot, state) else "共用"
                        onModal(SettingsModal.Confirm("移除部件", "移除「$scope · $name」？其他部件不受影响。") {
                            save(styles.withImage(slot, target, null))
                        })
                    })
                }
            }
        }
        BasicComponent("素材规格", if (battery)
            "外壳和填充使用 32 × 15 画布。左侧 29 格为电芯，右侧留给电池头。外壳内部留透明，填充按电量从左向右显示。闪电单独导入。"
            else "主图与箭头单独导入。配件外壳比例为 11 ∶ 30，填充为 5 ∶ 21，从下向上显示。")
    }
}

@Composable
private fun SpeedControls(s: SpeedStyle, enabled: Boolean, sample: Int, selectSample: (Int) -> Unit,
                          commit: (SpeedStyle, Boolean) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    fun update(layout: SpeedStyle.Layout = s.layout(), units: SpeedStyle.Units = s.units(),
               suffix: SpeedStyle.Suffix = s.suffix(), custom: String = s.custom(), decimals: Int = s.decimals(),
               font: SpeedStyle.Font = s.font(), valueSize: Int = s.numberSize(), unitSize: Int = s.unitSize(),
               valueWeight: Int = s.numberWeight(), unitWeight: Int = s.unitWeight(), gap: Int = s.gap(),
               done: Boolean = true) =
        commit(SpeedStyle(layout, units, suffix, custom, decimals, font, valueSize, unitSize,
            valueWeight, unitWeight, gap), done)
    SettingsChoice("显示布局", listOf("跟随原厂", "自定义双排", "自定义单排"), s.layout().ordinal,
        { update(layout = SpeedStyle.Layout.values()[it]) }, enabled = enabled)
    SettingsChoice("预览样例", listOf("空闲", "875 KB/s", "1.25 MB/s", "125 MB/s"), sample, selectSample)
    if (!s.enabled()) {
        BasicComponent("实时读数", "跟随系统网速开关和刷新频率。选择自定义布局后可调整字体与单位。")
        return
    }
    SettingsChoice("速率单位", listOf("跟随原厂", "自动字节 · B/s", "自动比特 · bps", "固定 KB/s",
        "固定 MB/s", "固定 Mbps"), s.units().ordinal,
        { update(units = SpeedStyle.Units.values()[it]) }, enabled = enabled)
    if (s.units() != SpeedStyle.Units.SYSTEM) {
        SettingsChoice("小数位", listOf("自动", "整数", "1 位", "2 位"), s.decimals() + 1,
            { update(decimals = it - 1) }, enabled = enabled)
    }
    SettingsChoice("单位显示", listOf("完整", "去掉 /s 或 ps", "仅前缀 · K、M、G", "隐藏", "自定义"),
        s.suffix().ordinal, {
            if (SpeedStyle.Suffix.values()[it] == SpeedStyle.Suffix.CUSTOM) editing = true
            else update(suffix = SpeedStyle.Suffix.values()[it])
        }, enabled = enabled)
    if (s.suffix() == SpeedStyle.Suffix.CUSTOM)
        BasicComponent("自定义单位文字", s.custom(), enabled = enabled, onClick = { editing = true })
    if (editing) {
        var input by rememberSaveable { mutableStateOf(s.custom().ifBlank { "{unit}/秒" }) }
        WindowDialog(true, "自定义单位文字", { editing = false },
            "最多 16 个字符。{unit} 代表 KB、MB 等，{prefix} 代表 K、M 等。修改文字不改变换算方式。") {
            Column(Modifier.imePadding()) {
                TextField(input, { input = it }, "单位文字", Modifier.fillMaxWidth(), singleLine = true)
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextButton("取消", { editing = false }, Modifier.weight(1f))
                    TextButton("保存", {
                        update(suffix = SpeedStyle.Suffix.CUSTOM, custom = input)
                        editing = false
                    }, Modifier.weight(1f), enabled && input.isNotBlank() && SpeedStyle.validText(input))
                }
            }
        }
    }
    SettingsChoice("字体", listOf("系统字体", "紧凑字体", "等宽字体"), s.font().ordinal,
        { update(font = SpeedStyle.Font.values()[it]) }, enabled = enabled)
    val defaults = SpeedStyle.DEFAULT
    NumberSetting("数字字号", s.numberSize(), NumberScale(12..40, defaults.numberSize(), "dp", divisor = 2), enabled) { v, done ->
        update(valueSize = v, done = done)
    }
    NumberSetting("数字字重", s.numberWeight(), NumberScale(100..900, defaults.numberWeight(), step = 10), enabled) { v, done ->
        update(valueWeight = v, done = done)
    }
    if (s.suffix() != SpeedStyle.Suffix.HIDDEN) {
        NumberSetting("单位字号", s.unitSize(), NumberScale(10..36, defaults.unitSize(), "dp", divisor = 2), enabled) { v, done ->
            update(unitSize = v, done = done)
        }
        NumberSetting("单位字重", s.unitWeight(), NumberScale(100..900, defaults.unitWeight(), step = 10), enabled) { v, done ->
            update(unitWeight = v, done = done)
        }
        NumberSetting(if (s.layout() == SpeedStyle.Layout.DOUBLE) "行间距" else "数字与单位间距", s.gap(),
            NumberScale(0..24, defaults.gap(), "dp", divisor = 4), enabled) { v, done -> update(gap = v, done = done) }
    }
    BasicComponent("单位换算", "使用系统实时读数。字节按 1024 进位，比特按 1000 进位。预览样例不会改变实际网速。")
}

@Composable
private fun BluetoothStyle(bt: IconStyles.Bluetooth, enabled: Boolean, save: (IconStyles.Bluetooth, Boolean) -> Unit) {
    fun update(headphones: Boolean = bt.headphones(), arrows: Boolean = bt.arrows(), battery: Boolean = bt.battery(),
               red: Boolean = bt.lowRed(), animate: Boolean = bt.animate(), size: Int = bt.size(), gap: Int = bt.gapQuarters(),
               airPods: Boolean = bt.airPods(), done: Boolean = true) =
        save(IconStyles.Bluetooth(headphones, arrows, battery, red, animate, size, gap, airPods), done)
    SwitchPreference(bt.headphones(), { update(headphones = it) }, "自动切换耳机图标",
        enabled = enabled, summary = "识别到耳机时优先使用耳机主图。配件电量单独显示。")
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
        NumberSetting("配件电池大小", bt.size(), NumberScale(60..150, IconStyles.Bluetooth.DEFAULT.size(), "%"), enabled) { v, done ->
            update(size = v, done = done)
        }
    }
    if (bt.battery() || bt.arrows()) NumberSetting("箭头或电池间距", bt.gapQuarters(),
        NumberScale(0..20, IconStyles.Bluetooth.DEFAULT.gapQuarters(), "dp", divisor = 4), enabled) { value, done ->
        update(gap = value, done = done)
    }
}

@Composable
internal fun NetworkLettering(s: IconStyles.Lettering, enabled: Boolean, commit: (IconStyles.Lettering, Boolean) -> Unit) {
    fun update(size: Int = s.size(), weight: Int = s.weight(), width: Int = s.width(), spacing: Int = s.spacing(),
               suffix: Int = s.suffixSize(), offset: Int = s.suffixOffset(),
               adjustment: Int = s.widthAdjustment(), done: Boolean = true) =
        commit(IconStyles.Lettering(size, weight, width, spacing, suffix, offset, adjustment), done)
    BasicComponent("网络文字高级设置", "适用于内置 iOS 27 字标。不同网络共用设置，已导入的图片优先。")
    val defaults = IconStyles.Lettering.DEFAULT
    NumberSetting("字号", s.size(), NumberScale(60..150, defaults.size(), "%"), enabled) { v, done -> update(size = v, done = done) }
    NumberSetting("字重", s.weight(), NumberScale(100..1000, defaults.weight(), step = 10), enabled) { v, done ->
        update(weight = v, done = done)
    }
    // A width of zero is the separate automatic mode. Resetting manual width keeps that switch off.
    val manualWidth = NumberScale(IconStyles.Lettering.MIN_WIDTH..IconStyles.Lettering.MAX_WIDTH, 100, "%")
    SwitchPreference(s.width() == 0, { update(width = if (it) 0 else manualWidth.default) }, "按网络类型自动选择字宽",
        summary = "为 5GA、LTE、5G+ 等分别匹配字宽。", enabled = enabled)
    if (s.width() == 0) {
        val adjustment = NumberScale(IconStyles.Lettering.MIN_ADJUSTMENT..IconStyles.Lettering.MAX_ADJUSTMENT,
            defaults.widthAdjustment(), "%", showPlus = true)
        NumberSetting("字宽微调", s.widthAdjustment(), adjustment, enabled,
            summary = "在各自的默认字宽上增减。设为 +10% 时，5G 从 100% 调到 110%，5GA 从 82% 调到 92%。") { v, done ->
            update(adjustment = v, done = done)
        }
    } else {
        NumberSetting("字宽", s.width(), manualWidth, enabled) { v, done -> update(width = v, done = done) }
    }
    NumberSetting("字距", s.spacing(), NumberScale(-4..12, defaults.spacing(), "dp", divisor = 4), enabled) { v, done ->
        update(spacing = v, done = done)
    }
    NumberSetting("后缀大小", s.suffixSize(), NumberScale(50..150, defaults.suffixSize(), "%"), enabled) { v, done ->
        update(suffix = v, done = done)
    }
    NumberSetting("后缀垂直偏移", s.suffixOffset(), NumberScale(-16..16, defaults.suffixOffset(), "dp", divisor = 4), enabled) { v, done ->
        update(offset = v, done = done)
    }
    BasicComponent("重置网络文字", enabled = enabled && s != IconStyles.Lettering.DEFAULT,
        onClick = { commit(IconStyles.Lettering.DEFAULT, true) })
}

@Composable
private fun GapControl(savedGap: Int, enabled: Boolean, commitGap: (Int, Boolean) -> Unit) {
    NumberSetting("网络与电池间距", savedGap, NumberScale(0..48, IconStyles.DEFAULT_GAP, "dp", divisor = 4), enabled,
        summary = "调整信号、网络字标或 Wi-Fi 与电池之间的留白。长按数值恢复 6 dp。",
        extra = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton("紧凑 5", { commitGap(20, true) }, Modifier.weight(1f), enabled)
                TextButton("标准 6", { commitGap(IconStyles.DEFAULT_GAP, true) }, Modifier.weight(1f), enabled)
                TextButton("宽松 8", { commitGap(32, true) }, Modifier.weight(1f), enabled)
            }
        }, change = commitGap)
}
