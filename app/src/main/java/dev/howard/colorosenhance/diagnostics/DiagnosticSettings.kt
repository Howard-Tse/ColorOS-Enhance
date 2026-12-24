package dev.howard.colorosenhance.diagnostics

import dev.howard.colorosenhance.BuildConfig
import dev.howard.colorosenhance.SettingsCatalog
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig
import dev.howard.colorosenhance.icons.*
import dev.howard.colorosenhance.navigation.*
import dev.howard.colorosenhance.notifications.NotificationCloudRules
import dev.lsposed.fluidcloud.CapsuleSize
import dev.lsposed.fluidcloud.CapsuleAvoidance
import dev.lsposed.fluidcloud.CapsuleMarqueeOptions
import dev.lsposed.fluidcloud.NotificationAutoHideOptions

/** Resolve configuration once per snapshot. Runtime evidence comes separately from the host. */
internal class DiagnosticSettings(private val values: Map<String, Map<String, Any>>) {
    private val raw = values["icons"].orEmpty()
    val display = StatusIconConfig.from(raw)
    val styles = IconStyles.from(raw)
    private val mobile = MobileDisplay.from(raw)
    private val hasStyles = styles != IconStyles.STOCK || raw.containsKey(IconStyles.KEY) && styles === IconStyles.STOCK
    private val dynamic = DynamicStatusEvents.GROUP
    private val voice = DynamicStatusEvents.VOICE

    fun configured(point: DiagnosticPoint): Boolean? {
        val v = values[point.group] ?: return null
        val master = v["enabled"] == true
        return when (point) {
            DiagnosticPoint.SETTINGS -> v[point.key] != false
            DiagnosticPoint.CONTROL_CENTER_GLASS -> ControlCenterConfig.from(v).glassEnabled()
            DiagnosticPoint.DOCK, DiagnosticPoint.DOCK_MATERIAL, DiagnosticPoint.DOCK_MOTION ->
                master && dev.howard.colorosenhance.dock.DockOption.PRESET.read(v) != 3
            DiagnosticPoint.NAVIGATION_APPEARANCE -> v[point.key] == true || v[NavigationAppearance.OPACITY_ENABLED] == true
            DiagnosticPoint.NAVIGATION_BACK_MATERIAL -> (v[point.key] as? Int ?: 0) != 0
            DiagnosticPoint.NAVIGATION_BACK_HEIGHT -> BackGestureHeight.read(v) != BackGestureHeight.DEFAULT
            DiagnosticPoint.NAVIGATION_OCR_ACTION -> NavigationLongPress.action(v) != NavigationLongPress.STOCK
            DiagnosticPoint.NAVIGATION_WINDOW_INSET -> v[point.key] == true && NavigationInsetRules.from(v[NavigationInsetRules.KEY]).apps().isNotEmpty()
            DiagnosticPoint.NOTIFICATION_ALERTS -> master && v[point.key] == true &&
                NotificationCloudRules.from(v).let { it.muteAlerts(true) || it.muteAlerts(false) }
            DiagnosticPoint.NAVIGATION_BACKGROUND, DiagnosticPoint.NAVIGATION_INSET,
            DiagnosticPoint.NAVIGATION_OCR_HOLD, DiagnosticPoint.CONTROL_CENTER_BACKGROUND,
            DiagnosticPoint.NOTIFICATION_SHADE_MATERIAL, DiagnosticPoint.QS_SHADE_MATERIAL,
            DiagnosticPoint.FOLDER_GLASS, DiagnosticPoint.OPEN_FOLDER_GLASS, DiagnosticPoint.ICON_RIM,
            DiagnosticPoint.FOLDER_ICON_RIM, DiagnosticPoint.WIDGET_RIM, DiagnosticPoint.SUGGEST_GLASS,
            DiagnosticPoint.SYSTEM_UI_THEME, DiagnosticPoint.ADB_INSTALL_CONFIRM -> v[point.key] == true
            DiagnosticPoint.ICON_STYLE -> master && hasStyles
            DiagnosticPoint.ICON_RADIO -> master && (mobile.source() != 0 || styles.flags().any { it != IconStyles.Flag.NUMBER } ||
                styles.hasLettering() || listOf("wifi","network","mobile","stacked_mobile").any(styles::changed))
            DiagnosticPoint.ICON_POWER -> master && styles.changed("battery")
            DiagnosticPoint.ICON_ACCESSORY -> master && styles.changed("bluetooth")
            DiagnosticPoint.ICON_SPEED -> master && styles.speed().enabled()
            DiagnosticPoint.ICON_HOME_ORDER, DiagnosticPoint.ICON_SHADE_HANDOFF ->
                display.ordersHome() && display.order() != IconOrder.EMPTY
            DiagnosticPoint.ICON_LOCK_ORDER -> display.ordersKeyguard()
            DiagnosticPoint.ICON_WAKE -> master && hasStyles && display.wakeContrast()
            DiagnosticPoint.ICON_PANEL_NAME -> master && mobile.panel().isNotEmpty()
            DiagnosticPoint.ICON_LOCK_NAME -> master && mobile.lock().isNotEmpty()
            DiagnosticPoint.ICON_EVENT -> master && (styles.changed(voice) || display.display(voice) != 0)
            DiagnosticPoint.ICON_EVENT_BIND -> master && (styles.changed(dynamic) || styles.changed(voice) ||
                display.display(dynamic) != 0 || display.display(voice) != 0)
            DiagnosticPoint.ICON_EVENT_TIP -> master && (display.display(dynamic) != 0 || display.display(voice) != 0)
            DiagnosticPoint.CAPSULE_AVOIDANCE -> CapsuleAvoidance.from(v).mode() != CapsuleAvoidance.STOCK
            DiagnosticPoint.CAPSULE_BOUNDS -> master && v[NotificationCloudRules.ENABLED] == true &&
                !CapsuleSize.fixedEnabled(v) && ((v[point.key] as? Int ?: 120) > 0 || (v["notification_capsule_max_dp"] as? Int ?: 0) > 0)
            else -> if (point.key == "enabled") master else master && SettingsCatalog.controlEnabled(point.group, point.key, v)
                && (v[point.key] as? Boolean ?: (point == DiagnosticPoint.TOKEN_FADE))
        }
    }

    fun item(group: String, item: SettingsCatalog.Item): Boolean? {
        val v = values[group] ?: return null
        val key = item.key()
        // Navigation's master only controls app-following and its dependent transitions.
        val independent = group == "navigation" ||
            group == DiagnosticPoint.SEARCH_GLASS.group && !item.adjustable() ||
            group == DiagnosticPoint.ADB_INSTALL_CONFIRM.group && key == DiagnosticPoint.ADB_INSTALL_CONFIRM.key ||
            group == ControlCenterConfig.GROUP &&
            (key == ControlCenterConfig.DISABLE_BACKGROUND_ZOOM || key == ControlCenterConfig.IOS_SHADE_BACKGROUND ||
                key == ControlCenterConfig.KEEP_THEME_IN_DARK_MODE)
        if (!independent && v["enabled"] != true || !SettingsCatalog.controlEnabled(group, key, v) || !item.visible(v)) return false
        if (group == "icons" && key.startsWith(StatusIconConfig.PREFIX))
            return display.display(key.removePrefix(StatusIconConfig.PREFIX)) != 0
        if (group == "control_center" && key == "edge_haptics" && v["vertical_portrait"] != true && v["vertical_landscape"] != true)
            return false
        if (group == "navigation" && key == NavigationLongPress.ACTION) return NavigationLongPress.action(v) != NavigationLongPress.STOCK
        if (item.valueOnly()) return (v[item.valueKey()] as? Int ?: item.valueDefault()) != item.valueDefault()
        return item.checked(v)
    }

    fun iconSubtitle(slot: String): String? {
        if ("icons" !in values) return null
        val mode = display.display(slot)
        val style = when {
            styles.images().keys.any { it.startsWith(slot + "/") } -> "自定义图片"
            styles.style(slot).ios() -> "iOS 27"
            styles.changed(slot) -> "自定义"
            else -> "原厂"
        }
        return StatusIconConfig.DISPLAY[mode] + " · " + style
    }

    // Explicit allowlist. Never serialize preferences, image bytes, labels, units, rule IDs or notification contents.
    fun summary() = buildList {
        if (BuildConfig.SIDE_BACK_DIAGNOSTICS) values[NavigationFollowModule.GROUP]?.let {
            add("侧滑返回 · 应用配置 " + BackGestureAppearance.from(it).diagnosticSummary())
        }
        if ("icons" in values) {
            val svg = styles.images().values.count { it.svg() }
            val bt = styles.bluetooth()
            val speed = styles.speed()
            add("图标 · iOS 27 ${styles.slots().values.count { it.ios() }}，SVG $svg，位图 ${styles.images().size - svg}，着色 ${styles.images().values.count { it.tint() }}")
            add("显隐 · 仅下拉 ${display.shadeOnly().size}，始终隐藏 ${display.hidden().size}，${StatusIconConfig.ANIMATIONS[display.shadeAnimation()]}")
            add("排序 · 左 ${display.order().left().size}，右 ${display.order().right().size}，锁屏排序 ${display.keyguardOrder()}，锁屏显隐 ${display.keyguardFollow()}")
            add("网络 · ${MobileDisplay.SOURCES[mobile.source()]}，${styles.flags().sortedBy { it.name }}，字标自定义 ${styles.hasLettering()}")
            add("运营商 · 面板替换 ${mobile.panel().isNotBlank()}，锁屏替换 ${mobile.lock().isNotBlank()}，保留提示 ${mobile.keepPrompts()}")
            add("网速 · ${speed.layout()} / ${speed.units()} / ${speed.suffix()}，小数位 ${speed.decimals()}")
            add("蓝牙 · 条件 ${display.bluetoothMode()}，耳机 ${bt.headphones()}，AirPods ${bt.airPods()}，箭头 ${bt.arrows()}，电量 ${bt.battery()}")
            add("电池部件 ${styles.images().keys.count { it.startsWith("battery/") }}，蓝牙部件 ${styles.images().keys.count { it.startsWith("bluetooth/") }}")
        }
        values["cloud"]?.let { v ->
            val avoidance = CapsuleAvoidance.from(v)
            add("图标避让 · " + CapsuleAvoidance.LABELS[avoidance.mode()])
            if (avoidance.mode() == CapsuleAvoidance.SMART) {
                fun gaps(g: CapsuleAvoidance.Gaps) = "${g.left()} / ${g.right()} / ${g.vertical()} dp"
                add("避让间距（左 / 右 / 垂直）· 竖屏 ${gaps(avoidance.portrait())}，横屏 ${gaps(avoidance.landscape())}，保护时钟和电池 ${avoidance.protect()}")
            }
            val m = CapsuleMarqueeOptions.from(v)
            val hide = NotificationAutoHideOptions.from(v)
            if (hide.enabled()) {
                fun delay(seconds: Int) = if (seconds < 0) "关闭" else if (seconds == 0) "立即" else "$seconds 秒"
                add("通知胶囊自动隐藏 · ${NotificationAutoHideOptions.ACTIONS[hide.action().ordinal]}，滚动后 ${delay(hide.afterScroll())}，静止 ${delay(hide.stationary())}，循环次数 ${hide.loops()}，类型 ${hide.kinds()}")
            }
            add("通知胶囊 · 下限 ${v["notification_capsule_min_dp"] as? Int ?: 120} dp，上限 ${v["notification_capsule_max_dp"] as? Int ?: 0} dp，固定尺寸 ${CapsuleSize.fixedEnabled(v)}")
            add("滚动 · ${m.mode()}，跟随图标 ${m.followIcon()}，挖孔避让 ${m.avoidCutout()}，宽度 ${m.cutoutWidthDp()} dp")
            val r = NotificationCloudRules.from(v)
            add("通知规则 · 应用名单 ${r.allowed().size + r.denied().size}，覆盖 ${r.overrides().size}，分身 ${r.clones().size}，允许转换系统通知 ${r.systemNotifications()}")
        }
    }
}
