package dev.howard.colorosenhance.diagnostics

import dev.howard.colorosenhance.BuildConfig
import dev.howard.colorosenhance.SettingsCatalog
import dev.howard.colorosenhance.EnhanceApplication
import dev.howard.colorosenhance.PreferenceSession
import dev.howard.colorosenhance.SettingsCoordinator
import dev.howard.colorosenhance.icons.*
import dev.howard.colorosenhance.navigation.*
import dev.howard.colorosenhance.notifications.NotificationCloudRules
import dev.howard.colorosenhance.notifications.NotificationFolders
import dev.howard.colorosenhance.notifications.updated
import dev.lsposed.fluidcloud.CapsuleAvoidance
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "zh-rCN")
class DiagnosticSettingsTest {
    @Test fun pinnedCloudFolderCanAppearWithoutConversion() {
        val point = DiagnosticPoint.NOTIFICATION_FOLDERS
        fun configured(rail: Boolean, enabled: Boolean): Boolean? {
            val folder = NotificationFolders.BUILTIN.updated(showWhenEmpty = true, enabled = enabled)
            val settings = NotificationFolders(rail, listOf(folder), NotificationFolders.NONE)
            return DiagnosticSettings(mapOf(point.group to mapOf("enabled" to false,
                NotificationFolders.KEY to settings.encode()))).configured(point)
        }
        assertEquals(true, configured(true, true))
        assertEquals(false, configured(true, false))
        assertEquals(false, configured(false, true))
    }

    @Test fun cloudTintCanRunAlone() {
        val tint = DiagnosticPoint.NOTIFICATION_CLOUD_TINT
        val state = DiagnosticSettings(mapOf("cloud" to mapOf("enabled" to true, tint.key to true),
            "control_center" to mapOf("enabled" to false)))
        assertEquals(true, state.configured(tint))
        assertEquals(false, state.configured(DiagnosticPoint.CONTROL_CENTER_GLASS))
    }

    @Test fun glassReportsOnlyWhenTheFreeGridAndMasterAreEnabled() {
        val point = DiagnosticPoint.CONTROL_CENTER_GLASS
        for (master in listOf(true,false)) for (free in listOf(true,false)) for (glass in listOf(true,false)) {
            val v = mapOf("enabled" to master, "free_edit" to free, point.key to glass)
            val settings = DiagnosticSettings(mapOf(point.group to v))
            assertEquals(master && free && glass, settings.configured(point))
        }
    }

    @Test fun desktopEffectsAreIndependentOfTheSearchCapsule() {
        val controls = listOf(DiagnosticPoint.FOLDER_GLASS, DiagnosticPoint.OPEN_FOLDER_GLASS,
            DiagnosticPoint.ICON_RIM, DiagnosticPoint.FOLDER_ICON_RIM, DiagnosticPoint.WIDGET_RIM, DiagnosticPoint.SUGGEST_GLASS)
        for (point in controls) {
            val settings = DiagnosticSettings(mapOf("desktop_glass" to mapOf(point.key to true)))
            assertEquals(false, settings.configured(DiagnosticPoint.SEARCH_GLASS))
            val item = dev.howard.colorosenhance.SettingsCatalog.find("desktop_glass").items().single { it.key() == point.key }
            assertEquals(true, settings.item("desktop_glass", item))
            for (other in controls) assertEquals(point == other, settings.configured(other))
        }
    }
    @Test fun heightIsIndependentOfHandleAndMaterial() {
        val point = DiagnosticPoint.NAVIGATION_BACK_HEIGHT
        for (n in listOf(10, 50, 100, 0)) {
            val settings = DiagnosticSettings(mapOf("navigation" to mapOf(BackGestureHeight.KEY to n)))
            assertEquals(n in 10..99, settings.configured(point))
            assertEquals(false, settings.configured(DiagnosticPoint.NAVIGATION_BACK_MATERIAL))
        }
    }

    @Test fun sideBackSummaryContainsOnlyNormalizedControlsInTheDiagnosticBuild() {
        val settings = DiagnosticSettings(mapOf("navigation" to mapOf(
            BackGestureAppearance.MODE to 2, BackGestureAppearance.MATERIAL_OPACITY to 120,
            BackGestureAppearance.MATERIAL_RADIUS to 55, BackGestureAppearance.LIVE_BACKGROUND to true,
            "unrelated" to "private text")))
        val rows = settings.summary().filter { it.startsWith("侧滑返回") }
        if (BuildConfig.SIDE_BACK_DIAGNOSTICS) {
            assertEquals(listOf("侧滑返回 · 应用配置 mode=2 live=true radiusPct=55 opacityPct=100 blurDp=22 tintPct=24"), rows)
        } else assertTrue(rows.isEmpty())
    }

    @Test fun bothShadeMaterialsAreIndependentOfTheTileAndZoomSwitches() {
        for (point in listOf(DiagnosticPoint.NOTIFICATION_SHADE_MATERIAL, DiagnosticPoint.QS_SHADE_MATERIAL)) {
            for (enabled in listOf(false, true)) {
                val settings = DiagnosticSettings(mapOf(point.group to mapOf("enabled" to !enabled,
                    DiagnosticPoint.CONTROL_CENTER_BACKGROUND.key to !enabled, point.key to enabled)))
                assertEquals(enabled, settings.configured(point))
                assertEquals(enabled, settings.item(point.group, item(point.group, point.key)))
                assertEquals(!enabled, settings.configured(DiagnosticPoint.CONTROL_CENTER_BACKGROUND))
            }
        }
    }

    @Test fun darkThemeStatusFollowsOnlyItsOwnSwitch() {
        val point = DiagnosticPoint.SYSTEM_UI_THEME
        for (keep in listOf(true, false)) {
            val settings = DiagnosticSettings(mapOf(point.group to mapOf("enabled" to !keep, point.key to keep)))
            assertEquals(keep, settings.configured(point))
            assertEquals(keep, settings.item(point.group, item(point.group, point.key)))
            assertEquals(!keep, settings.configured(DiagnosticPoint.CONTROL_CENTER))
        }
    }

    @Test fun stockDockKeepsSavedSettingsWithoutClaimingActiveHooks() {
        fun config(preset: Int) = DiagnosticSettings(mapOf("dock" to mapOf("enabled" to true, "dock_preset" to preset)))
        for (point in listOf(DiagnosticPoint.DOCK, DiagnosticPoint.DOCK_MOTION, DiagnosticPoint.DOCK_MATERIAL)) {
            assertEquals(true, config(0).configured(point))
            assertEquals(false, config(3).configured(point))
        }
    }

    @Test fun loadFullStatusWhileDisconnected() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as EnhanceApplication
        val snapshot = status(app, SettingsCoordinator({ null }, {}))
        assertEquals("LSPosed 服务未连接", snapshot.service)
        assertEquals(DiagnosticPoint.entries.size, snapshot.rows.size)
        assertTrue(snapshot.rows.all { it.configured == null })
        assertTrue(snapshot.features.all { it.lamp == StatusLamp.UNKNOWN })
        assertTrue(snapshot.settings.isEmpty())
    }
    @Test fun loadFullStatusWithSettingsAndLiveStore() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as EnhanceApplication
        val source = object : SettingsCoordinator.Source {
            override fun identity(): Any = this
            override fun open(group: String) = object : PreferenceSession.Store {
                override fun read(): Map<String, Any> = when (group) {
                    "icons" -> mapOf("enabled" to true, "hidden.wifi" to true, "order_enabled" to true,
                        IconOrder.KEY to "v1||mobile,wifi", IconStyles.KEY to IconStyles.STOCK.preset(true).encode())
                    "cloud" -> mapOf("enabled" to true, "notification_cloud_enabled" to true)
                    else -> mapOf("enabled" to true)
                }
                override fun replace(values: Map<String, Any>): Boolean = true
            }
        }
        val snapshot = status(app, SettingsCoordinator({ source }, {}))
        assertEquals(DiagnosticPoint.entries.size, snapshot.rows.size)
        assertTrue(snapshot.features.any { it.key == "shade_only.wifi" && it.selection == "始终隐藏 · iOS 27" })
        for (point in listOf(DiagnosticPoint.ICON_HOME_ORDER, DiagnosticPoint.ICON_SHADE_HANDOFF, DiagnosticPoint.ICON_LOCK_ORDER)) {
            val row = snapshot.features.single { it.key == point.key && it.route == "icons" }
            assertEquals(point, row.points.single().point)
            assertEquals(true, row.points.single().configured)
        }
    }

    @Test @Config(qualifiers = "en-rUS")
    fun moduleStatusLocalizesCapsuleGeometryAndTheNotificationSwitch() {
        val app = org.robolectric.RuntimeEnvironment.getApplication() as EnhanceApplication
        val source = object : SettingsCoordinator.Source {
            override fun identity(): Any = this
            override fun open(group: String) = object : PreferenceSession.Store {
                override fun read(): Map<String, Any> = if (group == "cloud") mapOf(
                    "enabled" to true, NotificationCloudRules.ENABLED to true,
                    CapsuleAvoidance.MODE to CapsuleAvoidance.SMART, CapsuleAvoidance.FOLLOW to false,
                    CapsuleAvoidance.PREFIX + "sync" to false, CapsuleAvoidance.LAND + "sync" to false
                ) else emptyMap()
                override fun replace(values: Map<String, Any>): Boolean = false
            }
        }
        val features = status(app, SettingsCoordinator({ source }, {})).features
        val capsule = features.filter { it.route == "cloud_capsule" }.associate { it.key to it.title }
        assertEquals("Portrait horizontal position", capsule["capsule_offset_x_dp"])
        assertEquals("Landscape vertical position", capsule["capsule_landscape_offset_y_dp"])
        assertEquals("Portrait right spacing", capsule[CapsuleAvoidance.PREFIX + "right"])
        assertEquals("Landscape left spacing", capsule[CapsuleAvoidance.LAND + "left"])
        val notification = features.single { it.route == "cloud_notifications" && it.key == NotificationCloudRules.ENABLED }
        assertEquals("Convert notifications to Fluid Cloud", notification.title)
    }

    @Test fun rightOnlyOrderIsIndependentOfLockScreenAndMirrorMotion() {
        val input = mapOf("enabled" to true, "order_enabled" to true, "keyguard_order" to false)
        val empty = DiagnosticSettings(mapOf("icons" to input))
        val right = DiagnosticSettings(mapOf("icons" to input + (IconOrder.KEY to "v1||wifi,mobile")))
        for (point in listOf(DiagnosticPoint.ICON_HOME_ORDER, DiagnosticPoint.ICON_SHADE_HANDOFF)) {
            assertEquals(false, empty.configured(point))
            assertEquals(true, right.configured(point))
        }
        assertEquals(false, right.configured(DiagnosticPoint.ICON_LOCK_ORDER))
    }

    private fun item(group: String, key: String) = SettingsCatalog.find(group).items().first { it.key() == key }

    @Test fun visibilityTracksAllModesAndDoesNotImplyRuntimeEvidence() {
        for (mode in 0..2) {
            val inputs = mapOf("enabled" to true, "shade_only.wifi" to (mode == 1), "hidden.wifi" to (mode == 2))
            val cfg = DiagnosticSettings(mapOf("icons" to inputs))
            assertTrue(cfg.iconSubtitle("wifi")!!.startsWith(StatusIconConfig.DISPLAY[mode]))
            assertEquals(mode != 0, cfg.item("icons", StatusIconCatalog.items(org.robolectric.RuntimeEnvironment.getApplication())
                .first { it.key() == "shade_only.wifi" }))
        }
        assertEquals(StatusLamp.CONFIGURED, StatusLamp.summarize(true, emptyList()))
        assertEquals(StatusLamp.MIXED, StatusLamp.summarize(true, listOf(StatusLamp.WAIT,StatusLamp.ON)))
        assertEquals(StatusLamp.ON, StatusLamp.summarize(true, listOf(StatusLamp.OFF,StatusLamp.ON)))
        assertEquals(StatusLamp.UNKNOWN, StatusLamp.summarize(null, emptyList()))
    }
    @Test fun adbConfirmationDoesNotDependOnTheInstallerReplacementSwitch() {
        val key = "skip_adb_confirmation"
        assertTrue(DiagnosticPoint.ADB_INSTALL_CONFIRM.extended())
        assertEquals(DiagnosticPoint.Scope.SYSTEM, DiagnosticPoint.ADB_INSTALL_CONFIRM.scope)
        val cfg = DiagnosticSettings(mapOf("installer" to mapOf("enabled" to false, key to true, "skip_confirmation" to true)))
        assertEquals(true, cfg.configured(DiagnosticPoint.ADB_INSTALL_CONFIRM))
        assertEquals(true, cfg.item("installer", item("installer", key)))
        assertEquals(false, cfg.configured(DiagnosticPoint.INSTALLER_CONFIRM))
        assertEquals(false, cfg.configured(DiagnosticPoint.INSTALLER))
        assertEquals(false, DiagnosticSettings(mapOf("installer" to mapOf("enabled" to true)))
            .configured(DiagnosticPoint.ADB_INSTALL_CONFIRM))
    }
    @Test fun independentSwitchesSurviveDisabledTransition() {
        val keys = listOf("hide_handle_on_home", "hide_navigation_handle",
            "show_handle_on_lockscreen", NavigationBottomInset.LANDSCAPE_SAMPLING,
            NavigationAppearance.OPACITY_ENABLED)
        val nav = keys.associateWith { true } + mapOf("transition_optimizations" to true)
        val cfg = DiagnosticSettings(mapOf("navigation" to nav))
        keys.forEach { assertEquals(it, true, cfg.item("navigation",item("navigation",it))) }
        assertEquals(false,cfg.configured(DiagnosticPoint.NAVIGATION_TRANSITION))
        assertEquals(true,cfg.configured(DiagnosticPoint.NAVIGATION_APPEARANCE))
        assertNull(cfg.configured(DiagnosticPoint.SIM))
    }
    @Test fun avoidanceDependsOnlyOnCloudAndSummarizesEffectiveGaps() {
        for (mode in 0..3) {
            val cfg = DiagnosticSettings(mapOf("cloud" to mapOf("enabled" to true,
                "capsule_avoid_mode" to mode, "capsule_avoid_left" to 13)))
            assertEquals(mode in 1..2, cfg.configured(DiagnosticPoint.CAPSULE_AVOIDANCE))
            assertEquals(mode == 1, cfg.summary().any { "3.25 / 3.25 / 0.0" in it })
        }
    }
    @Test fun defaultAndDependentFlagsMatchHost() {
        val cfg = DiagnosticSettings(mapOf("icons" to mapOf("enabled" to true, "order_enabled" to true,
            "order_layout" to "v1|volume|wifi"), "control_center" to mapOf("enabled" to true,"edge_haptics" to true),
            "cloud" to mapOf("enabled" to true, "notification_cloud_enabled" to true)))
        assertEquals(true, cfg.configured(DiagnosticPoint.ICON_LOCK_ORDER))
        assertEquals(true, cfg.configured(DiagnosticPoint.CAPSULE_BOUNDS))
        assertEquals(false,cfg.item("control_center",item("control_center","edge_haptics")))
        assertEquals(false,cfg.configured(DiagnosticPoint.ICON_WAKE))
        assertEquals(false,cfg.configured(DiagnosticPoint.ICON_POWER))
    }
    @Test fun reportOmitsLabelsCustomUnitsArtworkAndRuleIdentifiers() {
        val speed = SpeedStyle(SpeedStyle.Layout.SINGLE,SpeedStyle.Units.SYSTEM,SpeedStyle.Suffix.CUSTOM,
            "rawPrivateUnit",1,SpeedStyle.Font.MONO,22,16,650,400,4)
        val style = IconStyles.STOCK.preset(true).withSpeed(speed)
        val cfg = DiagnosticSettings(mapOf("icons" to mapOf("enabled" to true, IconStyles.KEY to style.encode(),
            MobileDisplay.PANEL to "privateCarrierName","hidden.event.privacy_noise" to true)))
        assertEquals(true,cfg.configured(DiagnosticPoint.ICON_PANEL_NAME))
        assertEquals(false,cfg.configured(DiagnosticPoint.ICON_LOCK_NAME))
        assertEquals(true,cfg.configured(DiagnosticPoint.ICON_SPEED))
        assertEquals(true,cfg.configured(DiagnosticPoint.ICON_EVENT))
        val summary = cfg.summary().joinToString()
        listOf("rawPrivateUnit","privateCarrierName",style.encode()).forEach { assertFalse(summary.contains(it)) }
    }
    @Test fun unavailablePanelNameDoesNotChangeLayoutOrLockScreenStatus() {
        val panel = DiagnosticPoint.ICON_PANEL_NAME
        val layout = DiagnosticPoint.ICONS
        val lock = DiagnosticPoint.ICON_LOCK_NAME
        val settings = mapOf<String, Any>("enabled" to true)
        val off = DiagnosticSettings(mapOf("icons" to settings))
        val on = DiagnosticSettings(mapOf("icons" to settings + (MobileDisplay.PANEL to "test")))
        DiagnosticReporter.report(layout, DiagnosticPoint.State.INSTALLED)
        DiagnosticReporter.report(lock, DiagnosticPoint.State.INSTALLED)
        DiagnosticReporter.unavailable(panel, NoSuchMethodException())
        layout.observed()
        assertEquals(DiagnosticPoint.State.ACTIVE, layout.reported)
        assertEquals(DiagnosticPoint.State.INSTALLED, lock.reported)
        assertEquals(DiagnosticPoint.State.UNSUPPORTED, panel.reported)
        assertEquals(StatusLamp.OFF, StatusLamp.resolve(off.configured(panel), panel.reported))
        assertEquals(StatusLamp.FAIL, StatusLamp.resolve(on.configured(panel), panel.reported))
        DiagnosticReporter.report(layout, DiagnosticPoint.State.PARTIAL)
        DiagnosticReporter.unavailable(panel, IllegalStateException())
        layout.observed()
        assertEquals(DiagnosticPoint.State.FAILED, panel.reported)
        assertEquals(DiagnosticPoint.State.PARTIAL, layout.reported)
    }
    @Test fun interfaceExportIncludesNewStatusBarHosts() {
        val ui = DiagnosticInterfaces.TARGETS.first { it.name() == "com.android.systemui" }
        listOf("com.oplus.keyguard.VFXController","com.oplus.systemui.statusbar.phone.dynamic.DynamicIconAnimationController",
            "com.oplus.systemui.statusbar.phone.dynamic.pipeline.data.dynamicevent.DynamicEventRepository",
            "com.oplus.systemui.statusbar.pipeline.battery.ui.view.StatBatteryMeterView",
            "com.oplus.systemui.qs.widget.OplusSecondCarrierText\$1",
            "com.oplus.systemui.qs.widget.OplusSecondCarrierText\$2",
            "com.android.systemui.statusbar.phone.StatusIconContainer").forEach { assertTrue(it,ui.matches(it)) }
    }
}
