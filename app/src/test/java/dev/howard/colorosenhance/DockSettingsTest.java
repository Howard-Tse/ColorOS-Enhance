package dev.howard.colorosenhance;

import static org.junit.Assert.*;
import static dev.howard.colorosenhance.dock.DockOption.*;

import android.app.Application;
import dev.howard.colorosenhance.dock.DockConfig;
import dev.howard.colorosenhance.dock.DockOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class DockSettingsTest {
    @Test public void dockOnlyRequiresLauncherScope() {
        var group=SettingsCatalog.find(GROUP);
        assertEquals(ScopeRestarter.Action.LAUNCHER,ScopeRestarter.Action.forPage(GROUP));
        assertFalse(group.summary().contains("系统界面"));
        for (var item:group.items()) {
            if (item.description()!=null) assertFalse(item.key(),item.description().contains("系统界面"));
        }
    }

    @Test public void retiredTransitionSettingsAreNotReadOrBackedUp() {
        var data = new HashMap<String,Object>();
        for (String key : List.of("dock_follow_wall", "dock_quick_sample", "dock_phased_lens", "dock_bend_start",
                "dock_mirror_gain", "dock_transfer", "dock_container_ms", "dock_settle_ms")) {
            assertNull(DockOption.find(key));
            data.put(key, true);
        }
        data.put(WALL_CONTAINER.key, false);
        var backup = SettingsBackup.encode(Map.of(GROUP, data), Set.of(GROUP), List.of());
        var restored = SettingsBackup.decode(backup);
        assertTrue(restored.issues().isEmpty());
        assertEquals(false, restored.groups().get(GROUP).get(WALL_CONTAINER.key));
        for (String key : data.keySet()) if (!key.equals(WALL_CONTAINER.key)) assertFalse(backup.contains(key));
        assertTrue(LIVE_FADE.visible(Map.of(INDEPENDENT.key, true, WALL_CONTAINER.key, true)));
    }

    @Test public void adaptiveOptionsAreScopedToTheirOwnInputs() {
        for (var o:List.of(RESPONSE,REFLECTION,ENV_RADIUS,CAUSTIC,CREST,SOFT_REFLECTION,SIDE_SHADE,LIGHT_ANGLE,DETAIL_GUARD)) {
            assertNull(o.commonSection());
            assertTrue(o.visible(Map.of()));
            assertFalse(o.visible(Map.of(ADAPTIVE.key,false)));
            assertFalse(o.visible(Map.of(LENS.key,1)));
            assertFalse(o.visible(Map.of(RENDER.key,1)));
        }
    }

    @Test public void curvedAndClassicControlsKeepTheirOwnMixAndVisibility() {
        var prefs=new HashMap<String,Object>();
        prefs.put(LIVE_CENTER.key,18);
        assertEquals(0,LENS.read(prefs));
        assertEquals(100,LENS_FILL.read(prefs));
        assertTrue(LENS_FILL.visible(prefs));
        assertFalse(LIVE_CENTER.visible(prefs));
        for (var o:List.of(LENS_FILL,MAGNIFY,CURVE_DEPTH,OUTER_BEND,MAX_BEND,BODY_SCATTER,EDGE_SCATTER)) {
            assertEquals(1,o.tab());
            assertTrue(o.visible(prefs));
            assertFalse(o.visible(Map.of(LENS.key,1)));
            assertFalse(o.visible(Map.of(RENDER.key,1)));
            assertFalse(o.visible(Map.of(RENDER.key,2)));
        }
        prefs.put(LENS.key,1);
        assertTrue(LIVE_CENTER.visible(prefs));
        assertEquals(18,LIVE_CENTER.read(prefs));
        assertFalse(LENS_FILL.visible(Map.of(LIVE.key,false)));
        assertTrue(MAGNIFY.visible(Map.of(LIVE.key,false)));
    }

    @Test public void containerSelectionBelongsToIndependentSamplingOnly() {
        assertFalse(WALL_CONTAINER.visible(Map.of()));
        assertEquals(1,WALL_CONTAINER.read(Map.of()));
        assertTrue(WALL_CONTAINER.visible(Map.of(INDEPENDENT.key,true)));
        assertFalse(WALL_CONTAINER.visible(Map.of(INDEPENDENT.key,true,LIVE.key,false)));
        assertFalse(WALL_CONTAINER.visible(Map.of(INDEPENDENT.key,true,RENDER.key,1)));
    }

    @Test public void privateSamplingRequiresExplicitOptInAndLiveGlass() {
        var prefs=new HashMap<String,Object>();
        assertEquals(0,INDEPENDENT.read(prefs));
        assertTrue(INDEPENDENT.visible(prefs));
        assertFalse(SAMPLE_RATE.visible(prefs));
        assertFalse(SAMPLE_SCALE.visible(prefs));
        prefs.put(INDEPENDENT.key,true);
        assertTrue(SAMPLE_RATE.visible(prefs));
        assertTrue(SAMPLE_SCALE.visible(prefs));
        assertEquals(List.of("自适应","30 FPS","60 FPS","90 FPS","120 FPS"),SAMPLE_RATE.choices);
        prefs.put(LIVE.key,false);
        assertFalse(SAMPLE_RATE.visible(prefs));
        prefs.put(LIVE.key,true);
        prefs.put(RENDER.key,1);
        assertFalse(INDEPENDENT.visible(prefs));
        assertFalse(SAMPLE_SCALE.visible(prefs));
        assertEquals(1,SAMPLE_RATE.tab());
    }

    @Test public void commonPageKeepsDependentControlsAndSharesItsGroupWithAdvanced() {
        var context=RuntimeEnvironment.getApplication();
        var main=SettingsLayout.items(context,GROUP);
        assertEquals(10,main.stream().filter(item -> item.visible(Map.of())).count());
        assertEquals(List.of(PRESET,WIDTH_MODE,WIDTH,SIDE,Y,SIZE,GAP_CUSTOM,GAP,RENDER,DENSITY,BLUR,REFRACT,LIGHT),
                main.stream().map(item -> DockOption.find(item.key())).toList());
        assertTrue(SettingsPresentation.tabs(GROUP).isEmpty());
        assertEquals(GROUP,SettingsLayout.group(SettingsLayout.DOCK_ADVANCED));
        assertEquals(GROUP,SettingsLayout.page(SettingsLayout.DOCK_ADVANCED).parent());
        assertEquals(ScopeRestarter.Action.LAUNCHER,ScopeRestarter.Action.forPage(SettingsLayout.DOCK_ADVANCED));
        assertFalse(SettingsLayout.showGroupReset(SettingsLayout.DOCK_ADVANCED));
        assertTrue(WIDTH.visible(Map.of(WIDTH_MODE.key,2)));
        assertTrue(SIDE.visible(Map.of(WIDTH_MODE.key,3)));
        assertTrue(GAP.visible(Map.of(GAP_CUSTOM.key,true)));
        assertFalse(GAP_CUSTOM.visible(Map.of(ICON_LAYOUT.key,1)));
        assertFalse(LIGHT.visible(Map.of(RENDER.key,1)));
    }

    @Test public void searchOpensTheRightPageForAvailableControls() {
        var context=RuntimeEnvironment.getApplication();
        for (var option:List.of(SIZE,LIGHT,PROFILE,ADAPTIVE,OUTER_BEND,CREST,SOFT_REFLECTION,SIDE_SHADE,GESTURE,HIDE_DOTS)) {
            var target=option.commonSection()==null ? SettingsLayout.DOCK_ADVANCED : GROUP;
            assertTrue(option.key,SettingsSearch.search(context,option.title).stream().anyMatch(r ->
                    r.route().equals(target) && r.tab()==option.tab() && r.title().equals(option.title)));
        }
        assertTrue(SettingsSearch.search(context,"浅色底板颜色").stream().anyMatch(r ->
                r.route().equals(SettingsLayout.DOCK_ADVANCED) && r.tab()==1));
        assertEquals(INNER_LAND.visible(Map.of()),SettingsSearch.search(context,INNER_LAND.title).stream()
                .anyMatch(r -> r.route().equals(SettingsLayout.DOCK_ADVANCED) && r.title().equals(INNER_LAND.title)));
    }

    @Test public void foldLandscapeHasAnIndependentDefaultAndBackupKey() {
        for (boolean cover:new boolean[]{false,true}) {
            var existing=new DockConfig(Map.of(LAND.key,cover));
            assertTrue(existing.on(INNER_LAND));
            assertEquals(cover,existing.on(LAND));
            var data=Map.of("enabled",true,LAND.key,cover,INNER_LAND.key,!cover);
            var plan=SettingsBackup.decode(SettingsBackup.encode(Map.of(GROUP,data),Set.of(GROUP),List.of()));
            assertTrue(plan.issues().isEmpty());
            var restored=new DockConfig(plan.groups().get(GROUP));
            assertEquals(cover,restored.on(LAND));
            assertEquals(!cover,restored.on(INNER_LAND));
        }
    }

    @Test public void everyControlHasOnePageAndAValidatedBackupKey() {
        assertTrue(SettingsLayout.DISPLAY_GROUPS.contains(GROUP));
        assertTrue(SettingsLayout.showGroupReset(GROUP));
        var tabs=new HashSet<Integer>();
        var v=new HashMap<String,Object>();
        v.put("enabled",true);
        for (var item:SettingsCatalog.find(GROUP).items()) {
            DockOption o=DockOption.find(item.key());
            assertNotNull(o);
            String route=o.commonSection()==null ? SettingsLayout.DOCK_ADVANCED : GROUP;
            assertEquals(o.tab(),SettingsPresentation.itemTab(route,item));
            tabs.add(o.tab());
            assertEquals(o.choices,item.options());
            assertEquals(o.initial,o.read(Map.of()));
            Object sample=o.flag?o.initial==0:o.max;
            assertNull(v.put(o.key,sample));
            assertTrue(o.key,SettingsCoordinator.validValue(GROUP,o.key,sample));
            assertFalse(SettingsCoordinator.validValue(GROUP,o.key,o.max+1));
            if (!o.choices.isEmpty()) assertEquals(o.max,item.selectedOption(v));
        }
        assertEquals(Set.of(0,1,2,3),tabs);
        assertEquals(values().length+1,v.size());
        for(var color:DockConfig.COLORS) {
            assertFalse(SettingsCoordinator.validValue(GROUP,color.key(),"#abc"));
            assertFalse(SettingsCoordinator.validValue("navigation",color.key(),"#ABCDEF"));
            assertTrue(SettingsCoordinator.validValue(GROUP,color.key(),"abcdef"));
            v.put(color.key(),"#AABBCC");
        }
        var plan=SettingsBackup.decode(SettingsBackup.encode(Map.of(GROUP,v), Set.of(GROUP), List.of()));
        assertTrue(plan.issues().toString(),plan.issues().isEmpty());
        assertEquals(Set.of(GROUP),plan.groups().keySet());
        v.forEach((k,value)->assertEquals(k,value,plan.groups().get(GROUP).get(k)));
    }
}
