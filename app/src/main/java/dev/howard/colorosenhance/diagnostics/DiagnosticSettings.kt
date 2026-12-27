package dev.howard.colorosenhance.diagnostics

import dev.howard.colorosenhance.BuildConfig
import android.content.Context
import dev.howard.colorosenhance.R

import dev.howard.colorosenhance.SettingsCatalog
import dev.howard.colorosenhance.controlcenter.ControlCenterConfig
import dev.howard.colorosenhance.controlcenter.CloudCardTint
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
            DiagnosticPoint.NOTIFICATION_CLOUD_TINT -> CloudCardTint.from(v).active()
            DiagnosticPoint.DOCK, DiagnosticPoint.DOCK_MATERIAL, DiagnosticPoint.DOCK_MOTION ->
                master && dev.howard.colorosenhance.dock.DockOption.PRESET.read(v) != 3
            DiagnosticPoint.NAVIGATION_APPEARANCE -> v[point.key] == true || v[NavigationAppearance.OPACITY_ENABLED] == true
            DiagnosticPoint.NAVIGATION_BACK_MATERIAL -> (v[point.key] as? Int ?: 0) != 0
            DiagnosticPoint.NAVIGATION_BACK_HEIGHT -> BackGestureHeight.read(v) != BackGestureHeight.DEFAULT
            DiagnosticPoint.NAVIGATION_OCR_ACTION -> NavigationLongPress.action(v) != NavigationLongPress.STOCK
            DiagnosticPoint.NAVIGATION_WINDOW_INSET -> v[point.key] == true && NavigationInsetRules.from(v[NavigationInsetRules.KEY]).apps().isNotEmpty()
            DiagnosticPoint.NOTIFICATION_FOLDERS -> dev.howard.colorosenhance.notifications.NotificationFolders.from(v).let {
                it.standalone() || master && v[NotificationCloudRules.ENABLED] == true &&
                    NotificationCloudRules.from(v).original() == NotificationCloudRules.Original.COLLECT && it.get("converted").enabled()
            }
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
            group == ControlCenterConfig.GROUP // The catalog handles the master and independent options together.
        if (!independent && v["enabled"] != true || !SettingsCatalog.controlEnabled(group, key, v) || !item.visible(v)) return false
        if (group == "icons" && key.startsWith(StatusIconConfig.PREFIX))
            return display.display(key.removePrefix(StatusIconConfig.PREFIX)) != 0
        if (group == "navigation" && key == NavigationLongPress.ACTION) return NavigationLongPress.action(v) != NavigationLongPress.STOCK
        if (item.valueOnly()) return (v[item.valueKey()] as? Int ?: item.valueDefault()) != item.valueDefault()
        return item.checked(v)
    }

    fun iconSubtitle(slot: String, context: Context? = null): String? {
        if ("icons" !in values) return null
        val mode = display.display(slot)
        val style = when {
            styles.images().keys.any { it.startsWith(slot + "/") } -> context?.getString(R.string.diagnostic_report_custom_artwork) ?: "自定义图片"
            styles.style(slot).ios() -> "iOS 27"
            styles.changed(slot) -> "自定义"
            else -> "原厂"
        }
        return local(context, StatusIconConfig.DISPLAY[mode]) + " · " + local(context, style)
    }

    // Explicit allowlist. Never serialize preferences, image bytes, labels, units, rule IDs or notification contents.
    fun summary(context: Context? = null) = buildList {
        fun format(resource: Int, fallback: String, vararg args: Any) =
            context?.getString(resource, *args) ?: String.format(java.util.Locale.ROOT, fallback, *args)
        if (BuildConfig.SIDE_BACK_DIAGNOSTICS) values[NavigationFollowModule.GROUP]?.let {
            add(format(R.string.upstream_back_config, "侧滑返回 · 应用配置 %1\$s",
                BackGestureAppearance.from(it).diagnosticSummary()))
        }
        if ("icons" in values) {
            val svg = styles.images().values.count { it.svg() }
            val bt = styles.bluetooth()
            val speed = styles.speed()
            add(format(R.string.diagnostic_report_icons, "图标 · iOS 27 %1\$d，SVG %2\$d，位图 %3\$d，着色 %4\$d",
                styles.slots().values.count { it.ios() }, svg, styles.images().size - svg, styles.images().values.count { it.tint() }))
            add(format(R.string.diagnostic_report_visibility, "显隐 · 仅下拉 %1\$d，始终隐藏 %2\$d，%3\$s",
                display.shadeOnly().size, display.hidden().size, local(context, StatusIconConfig.ANIMATIONS[display.shadeAnimation()])))
            add(format(R.string.diagnostic_report_order, "排序 · 左 %1\$d，右 %2\$d，锁屏排序 %3\$s，锁屏显隐 %4\$s",
                display.order().left().size, display.order().right().size, display.keyguardOrder(), display.keyguardFollow()))
            add(format(R.string.diagnostic_report_network, "网络 · %1\$s，%2\$s，字标自定义 %3\$s",
                local(context, MobileDisplay.SOURCES[mobile.source()]), styles.flags().sortedBy { it.name }, styles.hasLettering()))
            add(format(R.string.diagnostic_report_carrier, "运营商 · 面板替换 %1\$s，锁屏替换 %2\$s，保留提示 %3\$s",
                mobile.panel().isNotBlank(), mobile.lock().isNotBlank(), mobile.keepPrompts()))
            add(format(R.string.diagnostic_report_speed, "网速 · %1\$s / %2\$s / %3\$s，小数位 %4\$d",
                speed.layout(), speed.units(), speed.suffix(), speed.decimals()))
            add(format(R.string.diagnostic_report_bluetooth, "蓝牙 · 条件 %1\$d，耳机 %2\$s，AirPods %3\$s，箭头 %4\$s，电量 %5\$s",
                display.bluetoothMode(), bt.headphones(), bt.airPods(), bt.arrows(), bt.battery()))
            add(format(R.string.diagnostic_report_parts, "电池部件 %1\$d，蓝牙部件 %2\$d",
                styles.images().keys.count { it.startsWith("battery/") }, styles.images().keys.count { it.startsWith("bluetooth/") }))
        }
        values["cloud"]?.let { v ->
            val avoidance = CapsuleAvoidance.from(v)
            add(format(R.string.diagnostic_report_avoidance, "图标避让 · %1\$s",
                local(context, CapsuleAvoidance.LABELS[avoidance.mode()])))
            if (avoidance.mode() == CapsuleAvoidance.SMART) {
                fun gaps(g: CapsuleAvoidance.Gaps) = "${g.left()} / ${g.right()} / ${g.vertical()} dp"
                add(format(R.string.diagnostic_report_clearance, "避让间距（左 / 右 / 垂直）· 竖屏 %1\$s，横屏 %2\$s，保护时钟和电池 %3\$s",
                    gaps(avoidance.portrait()), gaps(avoidance.landscape()), avoidance.protect()))
            }
            val m = CapsuleMarqueeOptions.from(v)
            val hide = NotificationAutoHideOptions.from(v)
            if (hide.enabled()) {
                fun delay(seconds: Int) = when {
                    seconds < 0 -> format(R.string.diagnostic_report_off, "关闭")
                    seconds == 0 -> format(R.string.diagnostic_report_immediate, "立即")
                    else -> format(R.string.diagnostic_report_seconds, "%1\$d 秒", seconds)
                }
                add(format(R.string.diagnostic_report_auto_hide, "通知胶囊自动隐藏 · %1\$s，滚动后 %2\$s，静止 %3\$s，循环次数 %4\$d，类型 %5\$s",
                    local(context, NotificationAutoHideOptions.ACTIONS[hide.action().ordinal]), delay(hide.afterScroll()),
                    delay(hide.stationary()), hide.loops(), hide.kinds()))
            }
            add(format(R.string.diagnostic_report_notification_capsule, "通知胶囊 · 下限 %1\$d dp，上限 %2\$d dp，固定尺寸 %3\$s",
                v["notification_capsule_min_dp"] as? Int ?: 120, v["notification_capsule_max_dp"] as? Int ?: 0, CapsuleSize.fixedEnabled(v)))
            add(format(R.string.diagnostic_report_marquee, "滚动 · %1\$s，跟随图标 %2\$s，挖孔避让 %3\$s，宽度 %4\$d dp",
                m.mode(), m.followIcon(), m.avoidCutout(), m.cutoutWidthDp()))
            val r = NotificationCloudRules.from(v)
            add(format(R.string.diagnostic_report_rules, "通知规则 · 应用名单 %1\$d，覆盖 %2\$d，分身 %3\$d，允许转换系统通知 %4\$s",
                r.allowed().size + r.denied().size, r.overrides().size, r.clones().size, r.systemNotifications()))
        }
    }
    private fun local(context: Context?, label: String): String =
        if (context == null) label else SettingsCatalog.displayLabel(context, label)
}
