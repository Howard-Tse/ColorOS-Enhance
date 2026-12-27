package dev.howard.colorosenhance;

import dev.lsposed.fluidcloud.CapsuleMarqueeOptions;
import dev.lsposed.fluidcloud.NotificationAutoHideOptions;
import dev.lsposed.fluidcloud.MediaWaveOptions;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class SettingsCatalogCloudTest {
    @Test public void smartAvoidanceOffersIndependentPortraitAndLandscapeQuarterSteps() {
        var v = new java.util.HashMap<String, Object>();
        v.put("enabled", true);
        String prefix = "capsule_avoid_";
        assertEquals(3, item(prefix + "mode").options().size());
        assertFalse(item(prefix + "protect").visible(v));
        v.put(prefix + "mode", 1);
        assertTrue(item(prefix + "protect").checked(v));
        assertTrue(SettingsCatalog.controlEnabled("cloud", prefix + "left", v));
        assertEquals(4, item(prefix + "left").divisor());
        assertFalse(item(prefix + "right").visible(v));
        assertFalse(item(prefix + "landscape_left").visible(v));
        v.put(prefix + "follow", false);
        v.put(prefix + "landscape_sync", false);
        assertTrue(item(prefix + "landscape_right").visible(v));
        assertFalse(item(prefix + "right").visible(v));
        v.put(prefix + "mode", 2);
        assertFalse(item(prefix + "landscape_right").visible(v));
        assertTrue(item(prefix + "mode").visible(v));
    }
    @Test public void expandedCardSpacingIsNumericAndIndependentOfUnbindAndCorners() {
        for (String key : List.of("card_side_margin_dp", "card_gap_dp", "card_content_horizontal_dp", "card_content_vertical_dp")) {
            var option = item(key);
            assertEquals("展开卡片", option.section());
            assertTrue(option.valueOnly());
            assertEquals(0, option.valueDefault());
            assertTrue(SettingsCatalog.controlEnabled("cloud", key, Map.of("enabled", true)));
            assertFalse(SettingsCatalog.controlEnabled("cloud", key, Map.of()));
            assertTrue(SettingsCoordinator.validValue("cloud", key, -32));
            assertTrue(SettingsCoordinator.validValue("cloud", key, 48));
            assertFalse(SettingsCoordinator.validValue("cloud", key, 49));
        }
    }
    @Test public void newChoicesAreSharedOptInControlsIndependentOfUnbindAndNumericWritesAreBounded(){
        var values=Map.<String,Object>of("enabled",true);
        for(String key:List.of("realtime_media_wave","hide_capsule_stroke","hide_capsule_arrows","capsule_keep_in_foreground","skip_empty_capsule","keep_capsule_selection","card_dim_enabled",
                "capsule_corners_enabled","card_corners_enabled","capsule_size_enabled","capsule_marquee_enabled","selected_card_first","capsule_lock_exit")){
            assertFalse(item(key).defaultFlag());assertTrue(SettingsCatalog.controlEnabled("cloud",key,values));
            assertFalse(SettingsCatalog.controlEnabled("cloud",key,Map.of()));assertTrue(SettingsCoordinator.validValue("cloud",key,true));
        }
        var dim=item("card_dim_enabled");assertTrue(dim.adjustable());assertEquals("card_dim_percent",dim.valueKey());
        assertEquals(30,dim.valueDefault());assertEquals(0,dim.min());assertEquals(100,dim.max());
        assertTrue(SettingsCoordinator.validValue("cloud","card_dim_percent",0));assertTrue(SettingsCoordinator.validValue("cloud","card_dim_percent",100));
        assertFalse(SettingsCoordinator.validValue("cloud","card_dim_percent",101));assertFalse(SettingsCoordinator.validValue("cloud","card_dim_percent","40"));
    }
    @Test public void capsuleMarqueeUsesTheSharedCapsulePageAndOnlyShowsParametersWhenEnabled() {
        var group = "cloud";
        var enabled = Map.<String, Object>of("enabled", true, "capsule_marquee_enabled", true);
        for (String key : List.of("capsule_marquee_speed", "capsule_marquee_pause", "capsule_marquee_repeats")) {
            var parameter = item(key);
            assertTrue(SettingsLayout.items(null, "cloud_capsule").contains(parameter));
            assertTrue(parameter.valueOnly());
            assertFalse(parameter.visible(Map.of()));
            assertTrue(parameter.visible(enabled));
            assertTrue(SettingsCatalog.controlEnabled(group, key, enabled));
            assertTrue(SettingsCoordinator.validValue(group, key, parameter.valueDefault()));
            assertFalse(SettingsCoordinator.validValue(group, key, parameter.max() + 1));
        }
        var mode = item(CapsuleMarqueeOptions.MODE);
        assertTrue(SettingsLayout.items(null, "cloud_capsule").contains(mode));
        assertFalse(mode.visible(Map.of("enabled", true)));
        assertTrue(mode.visible(enabled));
        assertEquals(0, mode.selectedOption(Map.of()));
        assertEquals(3, mode.options().size());
        assertTrue(SettingsCoordinator.validValue(group, mode.key(), 1));
        assertTrue(SettingsCoordinator.validValue(group, mode.key(), 2));
        assertFalse(SettingsCoordinator.validValue(group, mode.key(), 3));
        for (String key : List.of(CapsuleMarqueeOptions.REVERSE, CapsuleMarqueeOptions.STOP_AT_END)) {
            var option = item(key);
            assertTrue(SettingsLayout.items(null, "cloud_capsule").contains(option));
            assertFalse(option.defaultFlag());
            assertFalse(option.visible(Map.of("enabled", true)));
            assertTrue(option.visible(enabled));
            assertFalse(SettingsCatalog.controlEnabled(group, key, Map.of("enabled", true)));
            assertTrue(SettingsCatalog.controlEnabled(group, key, enabled));
            assertTrue(SettingsCoordinator.validValue(group, key, true));
            assertFalse(SettingsCoordinator.validValue(group, key, 1));
        }
    }
    @Test public void notificationMarqueeSwitchesRequireAnEnabledFullWidthMode() {
        for (String key : List.of(CapsuleMarqueeOptions.FOLLOW_ICON, CapsuleMarqueeOptions.AVOID_CUTOUT)) {
            var option = item(key);
            assertTrue(SettingsLayout.items(null, "cloud_capsule").contains(option));
            assertFalse(option.defaultFlag());
            assertTrue(SettingsCoordinator.validValue("cloud", key, true));
            assertFalse(SettingsCoordinator.validValue("cloud", key, 1));
            for (int mode : new int[]{-1, 0, 1, 2, 3}) {
                for (boolean enabled : new boolean[]{true, false}) {
                    var values = Map.of("enabled", true, CapsuleMarqueeOptions.ENABLED, enabled,
                            CapsuleMarqueeOptions.MODE, mode);
                    boolean active = enabled && (mode == 1 || mode == 2);
                    assertEquals(active, option.visible(values));
                    assertEquals(active, SettingsCatalog.controlEnabled("cloud", key, values));
                }
            }
        }
    }
    @Test public void cameraWidthDefaultsToAutomaticAndRequiresAvoidance() {
        String key = CapsuleMarqueeOptions.CUTOUT_WIDTH;
        var width = item(key);
        assertTrue(SettingsLayout.items(null, "cloud_capsule").contains(width));
        assertEquals(0, width.valueDefault());
        assertTrue(SettingsCoordinator.validValue("cloud", key, 24));
        assertFalse(SettingsCoordinator.validValue("cloud", key, -1));
        assertFalse(SettingsCoordinator.validValue("cloud", key, width.max() + 1));
        for (int mode = 0; mode <= 2; mode++) {
            for (boolean avoid : new boolean[]{false, true}) {
                var values = Map.of("enabled", true, CapsuleMarqueeOptions.ENABLED, true,
                        CapsuleMarqueeOptions.MODE, mode, CapsuleMarqueeOptions.AVOID_CUTOUT, avoid);
                assertEquals(avoid && mode != 0, width.visible(values));
                assertEquals(width.visible(values), SettingsCatalog.controlEnabled("cloud", key, values));
            }
        }
    }
    @Test public void cloudCatalogContainsThreeScenePairsWithOemDefaults() {
        SettingsCatalog.Group cloud = SettingsCatalog.find("cloud");
        assertNotNull(cloud);
        assertEquals(List.of("notification_cloud_enabled", "notification_popup_seconds",
                dev.howard.colorosenhance.notifications.NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND,
                "notification_capsule_min_dp", "notification_capsule_max_dp",
                NotificationAutoHideOptions.ENABLED, NotificationAutoHideOptions.ACTION, NotificationAutoHideOptions.SCROLL,
                NotificationAutoHideOptions.LOOPS, NotificationAutoHideOptions.STATIC, NotificationAutoHideOptions.ORDINARY,
                NotificationAutoHideOptions.ONGOING, NotificationAutoHideOptions.SILENT, NotificationAutoHideOptions.CALL,
                "keep_paused_music", "media_card_in_shade", "realtime_media_wave", "wave_mix_compatibility", "wave_legacy_private", "wave_interval_ms", "wave_bluetooth_delay_ms", "wave_wired_delay_ms", "wave_speaker_delay_ms", "wave_sensitivity", MediaWaveOptions.REACTIVITY_KEY, "wave_attack_ms", "wave_release_ms", "wave_hold_paused",
                MediaWaveOptions.REST_ON_FAILURE_KEY, "wave_bar_count", "wave_bar_width", "wave_bar_gap", "wave_album_tint", "wave_spring", "wave_spring_ms", "wave_spring_damping",
                "capsule_size_enabled", "capsule_width_percent", "capsule_height_percent",
                "capsule_fixed_size_enabled", "capsule_fixed_width_dp", "capsule_fixed_height_dp",
                "capsule_marquee_enabled", "capsule_marquee_speed", "capsule_marquee_pause", "capsule_marquee_repeats",
                CapsuleMarqueeOptions.MODE, CapsuleMarqueeOptions.FOLLOW_ICON, CapsuleMarqueeOptions.AVOID_CUTOUT,
                CapsuleMarqueeOptions.CUTOUT_WIDTH, CapsuleMarqueeOptions.REVERSE, CapsuleMarqueeOptions.STOP_AT_END,
                "hide_capsule_stroke", "hide_capsule_arrows",
                "capsule_corners_enabled", "capsule_continuous_corners", "capsule_keep_in_foreground",
                "capsule_offset_x_dp", "capsule_offset_y_dp", "capsule_landscape_offset_x_dp", "capsule_landscape_offset_y_dp",
                "capsule_avoid_mode", "capsule_avoid_protect", "capsule_avoid_sync", "capsule_avoid_left",
                "capsule_avoid_right", "capsule_avoid_vertical", "capsule_avoid_follow", "capsule_avoid_landscape_sync",
                "capsule_avoid_landscape_left", "capsule_avoid_landscape_right", "capsule_avoid_landscape_vertical",
                "persistent_empty_capsule", "persistent_capsule_width_dp", "persistent_capsule_landscape",
                "skip_empty_capsule", "keep_capsule_selection", "block_capsule_click_top", "notification_card_tint_enabled",
                "selected_card_first", "camera_card_expansion", "card_dim_enabled",
                "card_corners_enabled", "card_continuous_corners", "card_side_margin_dp", "card_gap_dp",
                "card_content_horizontal_dp", "card_content_vertical_dp", "unbind_status_bar", "capsule_lock_exit",
                "capsule_on_top", "capsule_keep_during_launch", "capsule_keep_lock", "capsule_keep_aod",
                "capsule_aod_refresh", "capsule_aod_interval", "capsule_aod_opacity", "fullscreen", "fullscreen_animation",
                "recents", "recents_shrink", "shade_keep", "shade_collapse_on_open", "other_keep", "other_animation",
                "landscape_follow_portrait", "landscape_fullscreen", "landscape_fullscreen_animation", "landscape_recents", "landscape_recents_shrink",
                "landscape_shade_keep", "landscape_shade_collapse_on_open", "landscape_other_keep", "landscape_other_animation"),
                cloud.items().stream().map(SettingsCatalog.Item::key).toList());
        assertEquals(List.of(NotificationAutoHideOptions.SCROLL, NotificationAutoHideOptions.STATIC,
                        NotificationAutoHideOptions.ORDINARY, NotificationAutoHideOptions.SILENT,
                        MediaWaveOptions.REST_ON_FAILURE_KEY, "capsule_avoid_protect", "capsule_avoid_sync",
                        "capsule_avoid_follow", "capsule_avoid_landscape_sync", "capsule_keep_during_launch"),
                cloud.items().stream().filter(SettingsCatalog.Item::defaultFlag).map(SettingsCatalog.Item::key).toList());
    }

    @Test public void keyguardAndAmbientSettingsHaveIndependentGates() {
        var off = Map.of("enabled", true);
        var lock = Map.of("enabled", true, "unbind_status_bar", true, "capsule_keep_lock", true);
        var aod = Map.of("enabled", true, "unbind_status_bar", true, "capsule_keep_aod", true);
        for (String key : List.of("capsule_keep_lock", "capsule_keep_aod", "capsule_aod_refresh",
                "capsule_aod_interval", "capsule_aod_opacity")) {
            assertTrue(SettingsLayout.items(null, "cloud_scenes").contains(item(key)));
            assertFalse(SettingsCatalog.controlEnabled("cloud", key, off));
            assertTrue(SettingsCatalog.controlEnabled("cloud", key, aod));
            assertTrue(item(key).visible(aod));
            if (item(key).adjustable()) {
                assertFalse(item(key).visible(lock));
                assertTrue(SettingsCoordinator.validValue("cloud", key, item(key).valueDefault()));
                assertFalse(SettingsCoordinator.validValue("cloud", key, item(key).max()+1));
            }
        }
        assertFalse(item("capsule_aod_interval").visible(Map.of("capsule_keep_aod",true,"capsule_aod_refresh",0)));
        assertEquals("10 秒", item("capsule_aod_interval").options().get(item("capsule_aod_interval").valueDefault()));
    }

    @Test public void persistentCapsuleControlsShareTheCapsulePageAndDisableSkipping() {
        var on = Map.of("enabled", true, "persistent_empty_capsule", true, "skip_empty_capsule", true);
        var off = Map.of("enabled", true, "skip_empty_capsule", true);
        assertTrue(SettingsCatalog.controlEnabled("cloud", "persistent_empty_capsule", off));
        assertFalse(SettingsCatalog.controlEnabled("cloud", "skip_empty_capsule", on));
        assertTrue(SettingsCatalog.controlEnabled("cloud", "skip_empty_capsule", off));
        assertTrue(item("skip_empty_capsule").checked(on));
        for (String key : List.of("persistent_capsule_width_dp", "persistent_capsule_landscape")) {
            assertTrue(SettingsLayout.items(null, "cloud_capsule").contains(item(key)));
            assertTrue(item(key).visible(on));
            assertTrue(SettingsCatalog.controlEnabled("cloud", key, on));
            assertFalse(item(key).visible(off));
            assertFalse(SettingsCatalog.controlEnabled("cloud", key, off));
        }
        var width = item("persistent_capsule_width_dp");
        assertTrue(SettingsCoordinator.validValue("cloud", width.key(), width.valueDefault()));
        assertFalse(SettingsCoordinator.validValue("cloud", width.key(), width.max() + 1));
        assertFalse(item("persistent_capsule_landscape").defaultFlag());
    }

    @Test public void capsulePositionAndExpandedCornerLimitsUseTheSharedNumberSettings() {
        var enabled = Map.<String, Object>of("enabled", true, "landscape_follow_portrait", true);
        var positionKeys = List.of("capsule_offset_x_dp", "capsule_offset_y_dp",
                "capsule_landscape_offset_x_dp", "capsule_landscape_offset_y_dp");
        assertEquals(positionKeys, SettingsLayout.items(null, "cloud_capsule").stream()
                .filter(item -> item.section().equals("小胶囊位置")).map(SettingsCatalog.Item::key).toList());
        for (String key : positionKeys) {
            var offset = item(key);
            assertTrue(offset.valueOnly());
            assertEquals(0, offset.valueDefault());
            assertTrue(offset.visible(enabled));
            assertTrue(SettingsCatalog.controlEnabled("cloud", key, enabled));
            assertFalse(SettingsCatalog.controlEnabled("cloud", key, Map.of("enabled", false)));
            assertTrue(SettingsCoordinator.validValue("cloud", key, offset.min()));
            assertTrue(SettingsCoordinator.validValue("cloud", key, offset.max()));
            assertFalse(SettingsCoordinator.validValue("cloud", key, offset.min() - 1));
        }
        assertEquals(96, item("card_corners_enabled").max());
        assertTrue(SettingsCoordinator.validValue("cloud", "card_corner_dp", 96));
        assertFalse(SettingsCoordinator.validValue("cloud", "card_corner_dp", 97));
    }

    @Test public void capsuleDimensionsShareNumericInputAndDefaultResetContracts() {
        var width=item("capsule_width_percent");var height=item("capsule_height_percent");
        assertEquals(100,width.valueDefault());assertEquals(100,height.valueDefault());
        assertEquals("capsule_width_percent",width.valueKey());
        for(String key:List.of(width.valueKey(),height.valueKey())) {
            assertTrue(SettingsCoordinator.validValue("cloud",key,50));
            assertTrue(SettingsCoordinator.validValue("cloud",key,200));
            assertFalse(SettingsCoordinator.validValue("cloud",key,49));
            assertFalse(SettingsCoordinator.validValue("cloud",key,201));
        }
        assertFalse(height.visible(Map.of("enabled",true)));
        assertFalse(SettingsCatalog.controlEnabled("cloud",height.key(),Map.of("enabled",true)));
        assertTrue(height.visible(Map.of("capsule_size_enabled",true)));
        assertTrue(SettingsCatalog.controlEnabled("cloud",height.key(),Map.of("enabled",true,"capsule_size_enabled",true)));
        var fixed = Map.of("enabled", true, "capsule_fixed_size_enabled", true);
        assertFalse(width.visible(fixed));
        for (String key : List.of("capsule_fixed_width_dp", "capsule_fixed_height_dp")) {
            var parameter = item(key);
            assertEquals("dp", parameter.unit());
            assertTrue(parameter.visible(fixed));
            assertFalse(parameter.visible(Map.of("enabled", true, "capsule_size_enabled", true)));
            assertTrue(SettingsCoordinator.validValue("cloud", key, parameter.valueDefault()));
            assertFalse(SettingsCoordinator.validValue("cloud", key, parameter.max() + 1));
        }
    }

    @Test public void unbindGateDisablesSceneControlsButLeavesMediaIndependent(){
        Map<String,Object> values=Map.of("enabled",true,"keep_paused_music",true,"fullscreen",true);
        assertTrue(SettingsCatalog.controlEnabled("cloud","keep_paused_music",values));
        assertTrue(SettingsCatalog.controlEnabled("cloud","media_card_in_shade",values));
        assertTrue(SettingsCatalog.controlEnabled("cloud","block_capsule_click_top",values));
        assertTrue(SettingsCatalog.controlEnabled("cloud","camera_card_expansion",values));
        assertFalse(SettingsCatalog.controlEnabled("cloud","camera_card_expansion",Map.of()));
        assertTrue(SettingsCoordinator.validValue("cloud","camera_card_expansion",true));
        assertFalse(SettingsCoordinator.validValue("cloud","camera_card_expansion","true"));
        assertFalse(SettingsCatalog.controlEnabled("cloud","block_capsule_click_top",Map.of()));
        assertTrue(SettingsCatalog.controlEnabled("cloud","unbind_status_bar",values));
        for(String key:List.of("fullscreen","fullscreen_animation","recents","recents_shrink","shade_keep","other_keep","other_animation"))
            assertFalse(SettingsCatalog.controlEnabled("cloud",key,values));
        assertTrue(SettingsCatalog.controlEnabled("cloud","shade_keep",Map.of("enabled",true,"unbind_status_bar",true)));
        assertFalse(SettingsCatalog.controlEnabled("cloud","keep_paused_music",Map.of()));
    }

    @Test public void notificationAutoHideSharesTheCardTabAndShowsLoopsOnlyForContinuousMarquee() {
        var values = new java.util.HashMap<String, Object>();
        values.put("enabled", true);
        values.put("notification_cloud_enabled", true);
        assertTrue(item(NotificationAutoHideOptions.ENABLED).visible(values));
        assertFalse(item(NotificationAutoHideOptions.ENABLED).checked(values));
        assertFalse(item(NotificationAutoHideOptions.STATIC).visible(values));
        values.put(NotificationAutoHideOptions.ENABLED, true);
        values.put("capsule_fixed_size_enabled", true);
        assertEquals(1, item(NotificationAutoHideOptions.ACTION).selectedOption(values));
        assertEquals(3, item(NotificationAutoHideOptions.ACTION).options().size());
        var loops = item(NotificationAutoHideOptions.LOOPS);
        assertFalse(loops.visible(values));
        values.put(CapsuleMarqueeOptions.ENABLED, true);
        assertFalse(loops.visible(values));
        values.put(CapsuleMarqueeOptions.REPEATS, 0);
        for (var row : SettingsLayout.items(null, "cloud_notifications")) {
            if (!row.key().startsWith(NotificationAutoHideOptions.PREFIX)) continue;
            assertEquals(1, SettingsPresentation.itemTab("cloud_notifications", row));
            assertTrue(row.visible(values));
            assertTrue(SettingsCatalog.controlEnabled("cloud", row.key(), values));
        }
        values.put(NotificationAutoHideOptions.SCROLL, false);
        assertFalse(loops.visible(values));
        assertTrue(item(NotificationAutoHideOptions.STATIC).valueEnabled(values));
    }

    @Test public void notificationConversionControlsRespectTheirOwnSwitchAndTheCloudMaster() {
        String conversion = "notification_cloud_enabled";
        String landscape = dev.howard.colorosenhance.notifications.NotificationCloudPolicy.LANDSCAPE_AUTO_EXPAND;
        var parameters = List.of("notification_popup_seconds", landscape, "notification_capsule_min_dp", "notification_capsule_max_dp");
        assertEquals(120, item("notification_capsule_min_dp").valueDefault());
        for (String key : parameters.subList(2, 4)) {
            assertEquals(1, SettingsPresentation.itemTab("cloud_notifications", item(key)));
            assertFalse(SettingsCatalog.controlEnabled("cloud", key, Map.of("enabled", true, conversion, true,
                    "capsule_fixed_size_enabled", true)));
        }
        assertEquals("cloud", SettingsLayout.group("cloud_notifications"));
        assertEquals(List.of(conversion, parameters.get(0), landscape, parameters.get(2), parameters.get(3),
                        NotificationAutoHideOptions.ENABLED, NotificationAutoHideOptions.ACTION, NotificationAutoHideOptions.SCROLL,
                        NotificationAutoHideOptions.LOOPS, NotificationAutoHideOptions.STATIC, NotificationAutoHideOptions.ORDINARY,
                        NotificationAutoHideOptions.ONGOING, NotificationAutoHideOptions.SILENT, NotificationAutoHideOptions.CALL),
                SettingsLayout.items(null, "cloud_notifications").stream().map(SettingsCatalog.Item::key).toList());
        assertFalse(item(landscape).defaultFlag());
        assertTrue(SettingsCatalog.controlEnabled("cloud", conversion, Map.of("enabled", true)));

        for (boolean cloudEnabled : new boolean[]{false, true}) {
            for (boolean unbind : new boolean[]{false, true}) {
                for (boolean converting : new boolean[]{false, true}) {
                    var values = Map.<String,Object>of("enabled", cloudEnabled,
                            "unbind_status_bar", unbind, conversion, converting);
                    assertEquals("Conversion switch with " + values, cloudEnabled,
                            SettingsCatalog.controlEnabled("cloud", conversion, values));
                    for (String key : parameters) {
                        assertEquals("Editable " + key + " with " + values, cloudEnabled && converting,
                                SettingsCatalog.controlEnabled("cloud", key, values));
                        assertEquals(converting, item(key).visible(values));
                    }
                    assertEquals(cloudEnabled && unbind,
                            SettingsCatalog.controlEnabled("cloud", "shade_keep", values));
                }
            }
        }
    }

    @Test public void animationRowsAppearOnlyWhenKeepIsOffAndSummaryUsesThreeModes() {
        SettingsCatalog.Item keep = item("fullscreen");
        SettingsCatalog.Item animation = item("fullscreen_animation");
        assertFalse(animation.visible(Map.of("fullscreen", true)));
        assertTrue(animation.visible(Map.of("fullscreen", false)));
        assertTrue(animation.summary(Map.of()).endsWith("跟随系统"));
        assertTrue(animation.summary(Map.of("fullscreen_animation", true))
                .endsWith("使用收缩/展开动画"));
        assertTrue(animation.summary(Map.of("fullscreen", true, "fullscreen_animation", true))
                .endsWith("场景期间保持显示"));
        assertTrue(keep.summary(Map.of("fullscreen", true, "fullscreen_animation", true))
                .endsWith("场景期间保持显示"));
    }

    @Test public void everyScenePairUsesTheSameVisibilityAndSummaryRules() {
        for (String animationKey : List.of("fullscreen_animation", "recents_shrink", "other_animation",
                "landscape_fullscreen_animation", "landscape_recents_shrink", "landscape_other_animation")) {
            SettingsCatalog.Item animation = item(animationKey);
            SettingsCatalog.SceneSummary summary = animation.sceneSummary();
            assertNotNull(summary);
            assertFalse(animation.visible(Map.of(summary.keepKey(), true)));
            assertTrue(animation.summary(Map.of(summary.animationKey(), true))
                    .endsWith("使用收缩/展开动画"));
        }
    }

    private static SettingsCatalog.Item item(String key) {
        return SettingsCatalog.find("cloud").items().stream()
                .filter(value -> value.key().equals(key)).findFirst().orElseThrow();
    }
    @Test public void waveformAppearanceExposesWidthWithTenthsAndGatesSpringTuning() {
        var wave = Map.of("enabled", true, "realtime_media_wave", true);
        var spring = Map.of("enabled", true, "realtime_media_wave", true, "wave_spring", true);
        assertTrue(item("wave_bar_count").visible(wave));
        assertFalse(SettingsCoordinator.validValue("cloud", "wave_bar_count", 5));
        assertTrue(SettingsCoordinator.validValue("cloud", "wave_bar_count", 36));
        assertTrue(SettingsCoordinator.validValue("cloud", "wave_bar_width", 25));
        assertFalse(SettingsCatalog.controlEnabled("cloud", "wave_spring_ms", wave));
        assertTrue(SettingsCatalog.controlEnabled("cloud", "wave_spring_ms", spring));
        for (String key : List.of("wave_attack_ms", "wave_release_ms")) {
            assertTrue(SettingsCatalog.controlEnabled("cloud", key, wave));
            assertFalse(SettingsCatalog.controlEnabled("cloud", key, spring));
            assertTrue(SettingsPresentation.help(key, item(key).description()).contains("关闭弹簧后"));
        }
    }
    @Test public void spectrumParametersAreNumericControlsGatedOnlyByTheMediaSwitch(){
        var on=Map.<String,Object>of("enabled",true,"realtime_media_wave",true);
        for(String key:List.of("wave_interval_ms","wave_sensitivity",MediaWaveOptions.REACTIVITY_KEY,"wave_attack_ms","wave_release_ms",
                "wave_bluetooth_delay_ms","wave_wired_delay_ms","wave_speaker_delay_ms")){
            var value=item(key);assertTrue(value.valueOnly());assertTrue(value.valueEnabled(on));assertTrue(value.visible(on));
            assertFalse(value.visible(Map.of()));assertTrue(SettingsCatalog.controlEnabled("cloud",key,on));
            assertFalse(SettingsCatalog.controlEnabled("cloud",key,Map.of("enabled",true,"unbind_status_bar",true)));
            assertTrue(SettingsCoordinator.validValue("cloud",key,value.valueDefault()));assertFalse(SettingsCoordinator.validValue("cloud",key,true));
            assertFalse(SettingsCoordinator.validValue("cloud",key,value.max()+value.step()));
        }
        assertEquals(80,item("wave_interval_ms").valueDefault());assertEquals(100,item("wave_sensitivity").valueDefault());
        assertEquals(20, item("wave_interval_ms").min());assertEquals(1000, item("wave_interval_ms").max());
        assertEquals(5, item("wave_sensitivity").min());assertEquals(500, item("wave_sensitivity").max());
        assertEquals(5, item("wave_attack_ms").min());assertEquals(1000, item("wave_attack_ms").max());
        assertEquals(10, item("wave_release_ms").min());assertEquals(2000, item("wave_release_ms").max());
        assertEquals(60, item("wave_bluetooth_delay_ms").valueDefault());
        assertEquals(0, item("wave_wired_delay_ms").valueDefault());
        assertEquals(0, item("wave_speaker_delay_ms").valueDefault());
        assertFalse(item("wave_hold_paused").defaultFlag());assertTrue(item("wave_hold_paused").visible(on));
        assertTrue(SettingsCoordinator.validValue("cloud","wave_hold_paused",true));
        var compatibility=item("wave_mix_compatibility");
        assertFalse(compatibility.defaultFlag());assertFalse(compatibility.visible(Map.of()));
        assertTrue(compatibility.visible(on));assertTrue(SettingsCoordinator.validValue("cloud",compatibility.key(),true));
    }
    @Test public void collapseRowOnlyAppearsAndCanBeEditedWithShadeKeep(){
        var item=item("shade_collapse_on_open");assertFalse(item.defaultFlag());
        assertFalse(item.visible(Map.of()));assertTrue(item.visible(Map.of("shade_keep",true)));
        assertFalse(SettingsCatalog.controlEnabled("cloud",item.key(),Map.of("enabled",true,"unbind_status_bar",true)));
        assertTrue(SettingsCatalog.controlEnabled("cloud",item.key(),Map.of("enabled",true,"unbind_status_bar",true,"shade_keep",true)));
    }
    @Test public void landscapeShadeVisibilityAndEnablementNeverUsePortraitChoice() {
        var landscape=item("landscape_shade_collapse_on_open");
        var portrait=Map.<String,Object>of("enabled",true,"unbind_status_bar",true,"shade_keep",true);
        assertFalse(landscape.visible(portrait));
        assertFalse(SettingsCatalog.controlEnabled("cloud",landscape.key(),portrait));
        var horizontal=Map.<String,Object>of("enabled",true,"unbind_status_bar",true,"landscape_shade_keep",true);
        assertTrue(landscape.visible(horizontal));
        assertTrue(SettingsCatalog.controlEnabled("cloud",landscape.key(),horizontal));
        assertFalse(item("shade_collapse_on_open").visible(horizontal));
    }
    @Test public void mastersClearlyDescribeEnhancementsWithoutRenamingGroups() {
        for (String key:List.of("aod","cloud","battery")) {
            var group=SettingsCatalog.find(key);
            assertEquals("启用"+group.title()+"增强",SettingsCatalog.masterTitle(group));
        }
        assertEquals("启用安装器替换",SettingsCatalog.masterTitle(SettingsCatalog.find("installer")));
    }
    @Test public void inheritanceHidesOnlyIndependentLandscapeRowsAndTheirSections() {
        var values=Map.<String,Object>of("enabled",true,"unbind_status_bar",true,"landscape_follow_portrait",true);
        assertTrue(item("landscape_follow_portrait").visible(values));
        assertTrue(SettingsCatalog.controlEnabled("cloud","landscape_follow_portrait",values));
        assertTrue(SettingsCatalog.sectionVisible(SettingsCatalog.find("cloud"),"横屏配置",values));
        for(var item:SettingsCatalog.find("cloud").items()) {
            if(item.key().startsWith("landscape_") && !item.key().equals("landscape_follow_portrait")) {
                assertFalse(item.visible(values));
                assertFalse(SettingsCatalog.controlEnabled("cloud",item.key(),values));
                assertFalse(SettingsCatalog.sectionVisible(SettingsCatalog.find("cloud"),item.section(),values));
            }
        }
        assertTrue(item("fullscreen").visible(values));
    }
}
