package dev.howard.colorosenhance;

import static org.junit.Assert.*;
import android.app.Application;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36,application=Application.class)
public class SettingsLayoutTest {
    @Test public void controlCenterShowsOnlyRelevantScrollOptionsWithoutLosingPreferences() {
        var items=SettingsLayout.items(RuntimeEnvironment.getApplication(),"control_center");
        assertEquals(List.of("磁贴与媒体","外观与材质"), SettingsPresentation.tabs("control_center"));
        var values=new HashMap<String,Object>();
        java.util.function.Supplier<List<String>> shown=()->items.stream().filter(i->i.section().equals("滚动与翻页")
                && i.visible(values)).map(SettingsCatalog.Item::key).toList();
        assertEquals(List.of("vertical_portrait","vertical_landscape","fade_landscape"),shown.get());
        values.put("vertical_portrait",true);
        assertTrue(shown.get().contains("edge_haptics"));
        values.put("free_edit",true);
        assertEquals(List.of("edge_haptics"),shown.get());
        values.put("free_landscape_mode",0);
        assertEquals(List.of("vertical_landscape","fade_landscape","edge_haptics"),shown.get());
        values.put("vertical_landscape",true);
        assertEquals(List.of("vertical_landscape","edge_haptics"),shown.get());
        values.put("free_edit",false);
        assertEquals(List.of("vertical_portrait","vertical_landscape","edge_haptics"),shown.get());
        assertEquals(true,values.get("vertical_portrait"));
    }
    @Test public void eachExistingPreferenceAppearsExactlyOnceAcrossItsPresentationPages(){
        var context=RuntimeEnvironment.getApplication();
        for(var group:SettingsCatalog.GROUPS){
            Map<String,Integer> occurrences=new HashMap<>();
            for(String route:SettingsLayout.routes())if(group.key().equals(SettingsLayout.group(route)))
                for(var item:SettingsLayout.items(context,route))occurrences.merge(item.key(),1,Integer::sum);
            var expected=SettingsCatalog.find(group.key(),context).items();
            assertEquals(group.key(),expected.size(),occurrences.size());
            for(var item:expected)assertEquals(group.key()+":"+item.key(),Integer.valueOf(1),occurrences.get(item.key()));
        }
    }
    @Test public void homeCategoriesCoverEveryFeatureWithoutDuplication(){
        var listed=new ArrayList<>(SettingsLayout.DISPLAY_GROUPS);listed.addAll(SettingsLayout.SYSTEM_GROUPS);
        var expected=SettingsLayout.routes().stream().filter(route -> {
            var page = SettingsLayout.page(route);
            return page != null && "home".equals(page.parent());
        }).collect(java.util.stream.Collectors.toSet());
        assertEquals(expected,new HashSet<>(listed));assertEquals(expected.size(),listed.size());
    }
    @Test public void darkThemeSwitchIsSearchableAndIndependentOfTileLayout() {
        var context = RuntimeEnvironment.getApplication();
        String key = dev.howard.colorosenhance.controlcenter.ControlCenterConfig.KEEP_THEME_IN_DARK_MODE;
        var theme = SettingsLayout.items(context, "control_center").stream()
                .filter(item -> key.equals(item.key())).findFirst().orElseThrow();
        assertEquals("主题兼容", theme.section());
        assertTrue(SettingsPresentation.summary(key, theme.description()).contains("重启系统界面"));
        assertFalse(theme.checked(Map.of()));
        assertFalse(theme.adjustable());
        assertTrue(theme.visible(Map.of()));
        assertTrue(SettingsCatalog.controlEnabled("control_center", key, Map.of("enabled", false)));
        assertTrue(SettingsCoordinator.validValue("control_center", key, true));
        assertFalse(SettingsCoordinator.validValue("control_center", key, "true"));
        assertTrue(SettingsSearch.search(context, "第三方主题").stream()
                .anyMatch(result -> result.route().equals("control_center") && result.title().equals(theme.title())));
        assertEquals(ScopeRestarter.Action.SYSTEM_UI, ScopeRestarter.Action.forPage("control_center"));
    }

    @Test public void sideBackAndPanelHandleAreOnTheirOwnRequestedPages() {
        var context = RuntimeEnvironment.getApplication();
        var sideBack = SettingsLayout.items(context, SettingsLayout.SIDE_BACK);
        assertTrue(sideBack.getFirst().description().contains(SettingsCatalog.SIDE_BACK_HINT));
        assertEquals(List.of("side_back_material", "side_back_height_percent"), sideBack.stream().filter(item -> item.visible(Map.of()))
                .map(SettingsCatalog.Item::key).toList());
        assertEquals(List.of("side_back_material", "side_back_live_background", "side_back_blur_radius_dp",
                        "side_back_blur_tint_percent", "side_back_height_percent"),
                sideBack.stream().filter(item -> item.visible(Map.of("side_back_material", 1)))
                        .map(SettingsCatalog.Item::key).toList());
        assertEquals(List.of("side_back_material", "side_back_live_background", "side_back_material_radius_percent",
                        "side_back_material_opacity_percent", "side_back_height_percent"),
                sideBack.stream().filter(item -> item.visible(Map.of("side_back_material", 2)))
                        .map(SettingsCatalog.Item::key).toList());
        assertEquals(List.of("side_back_material", "side_back_height_percent"), sideBack.stream().filter(item -> item.visible(Map.of("side_back_material", 3)))
                .map(SettingsCatalog.Item::key).toList());
        assertEquals("navigation", SettingsLayout.group(SettingsLayout.SIDE_BACK));
        assertEquals(ScopeRestarter.Action.SYSTEM_UI, ScopeRestarter.Action.forPage(SettingsLayout.SIDE_BACK));
        var navigation = SettingsLayout.items(context, "navigation");
        assertFalse(navigation.stream().anyMatch(sideBack::contains));
        var hide = navigation.stream().filter(item -> item.key().equals("hide_navigation_handle")).findFirst().orElseThrow();
        assertEquals(SettingsPresentation.NAVIGATION_VISIBILITY_TAB, SettingsPresentation.itemTab("navigation", hide));
        assertFalse(sideBack.stream().filter(item -> item.key().equals("side_back_live_background"))
                .findFirst().orElseThrow().defaultFlag());
        assertFalse(SettingsLayout.items(context, "control_center").stream()
                .anyMatch(item -> item.key().equals("hide_navigation_handle")));
    }
    @Test public void allNestedRoutesLeadBackToHomeAndKeepOriginalPreferenceGroups(){
        for(String route:SettingsLayout.routes()){
            if(route.equals("home"))continue;
            var page=SettingsLayout.page(route);assertNotNull(page);assertNotNull(SettingsCatalog.find(page.group()));
            String cursor=route;Set<String> visited=new HashSet<>();
            while(!cursor.equals("home")){
                assertTrue("Route cycle at "+cursor,visited.add(cursor));
                var node=SettingsLayout.page(cursor);assertNotNull(node);cursor=node.parent();
            }
            if(!route.equals(page.group()))assertFalse("Presentation route must not create a preference namespace",SettingsCoordinator.knownGroup(route));
        }
    }
    @Test public void topicPagesSeparateMediaCardsAndOrientationWithoutChangingDefaults(){
        var context=RuntimeEnvironment.getApplication();
        assertEquals(List.of("notification_card_tint_enabled"),
                SettingsLayout.items(context,"cloud").stream().map(SettingsCatalog.Item::key).toList());
        assertTrue(SettingsLayout.items(context,"cloud_media").stream().anyMatch(item->item.key().equals("realtime_media_wave")&&!item.defaultFlag()));
        assertTrue(SettingsLayout.items(context,"cloud_cards").stream().allMatch(item->item.section().equals("展开卡片")));
        assertTrue(SettingsLayout.items(context,"cloud_portrait").stream().allMatch(item->!item.key().startsWith("landscape_")));
        assertTrue(SettingsLayout.items(context,"cloud_landscape").stream().allMatch(item->item.key().startsWith("landscape_")&&!item.key().equals("landscape_follow_portrait")));
        assertNull(SettingsLayout.page("memory"));assertTrue(SettingsLayout.items(context,"memory").isEmpty());
    }
}
