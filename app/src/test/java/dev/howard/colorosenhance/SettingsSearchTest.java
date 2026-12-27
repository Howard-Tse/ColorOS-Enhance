package dev.howard.colorosenhance;

import static org.junit.Assert.*;
import android.app.Application;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class SettingsSearchTest {
    private Context context(){return RuntimeEnvironment.getApplication();}

    @Test public void controlCenterSearchOpensTheMatchingTab() {
        for (var term : new String[]{"液态玻璃","下拉背景","深色模式下保留第三方主题","外观与材质"}) {
            var results = SettingsSearch.search(context(),term).stream().filter(r->r.route().equals("control_center")).toList();
            assertFalse(term,results.isEmpty());
            assertTrue(term,results.stream().allMatch(r->r.tab()==1));
        }
        for (var term : new String[]{"波浪进度条","自由编辑磁贴","布局管理","磁贴与媒体","媒体控件支持 4×2"})
            assertTrue(term,SettingsSearch.search(context(),term).stream().anyMatch(r->r.route().equals("control_center") && r.tab()==0));
        String compact = SettingsCatalog.displayLabel(context(), "支持 4×2 布局");
        assertTrue(SettingsSearch.search(context(),compact).stream().anyMatch(r->r.tab()==0 && r.item()!=null && r.item().key().equals("media_resize")));
    }

    @Test public void adbConfirmationIsSearchableInApplicationInstallation() {
        assertEquals("应用安装", SettingsLayout.page("installer").title());
        assertTrue(SettingsSearch.search(context(), "adb安装").stream().anyMatch(result ->
                result.route().equals("installer") && result.title().equals("跳过 ADB 安装确认")));
    }

    @Test public void wakeContrastLivesInTheLockSectionAndCanBeFoundBySymptom() {
        var item = SettingsLayout.items(context(), "icons").stream()
                .filter(option -> option.key().equals("wake_contrast")).findFirst().orElseThrow();
        assertEquals("锁屏", item.section());
        assertFalse(item.defaultFlag());
        assertTrue(SettingsSearch.search(context(), "暗格").stream().anyMatch(result ->
                result.route().equals("icons") && result.title().equals("锁屏渐亮补偿")));
    }

    @Test public void styleSearchLandsOnTheRequestedEditor() {
        assertTrue(SettingsSearch.search(context(), "连接箭头").stream().anyMatch(result ->
                result.route().equals("icons_styles") && result.tab() == 3));
        assertTrue(SettingsSearch.search(context(), "AirPods").stream().anyMatch(result ->
                result.route().equals("icons_styles") && result.tab() == 3));
        assertTrue(SettingsSearch.search(context(), "感叹号").stream().anyMatch(result ->
                result.route().equals("icons_styles") && result.tab() == 4));
        assertTrue(SettingsSearch.search(context(), "网络与电池间距").stream().anyMatch(result ->
                result.route().equals("icons_styles") && result.tab() == 2));
        assertTrue(SettingsSearch.search(context(), "字距").stream().anyMatch(result ->
                result.route().equals("icons_styles") && result.tab() == 1));
        assertTrue(SettingsSearch.search(context(), "字宽微调").stream().anyMatch(result ->
                result.route().equals("icons_styles") && result.tab() == 1));
        assertTrue(SettingsSearch.search(context(), "iOS电池").stream().anyMatch(result ->
                result.route().equals("battery") && result.title().equals("iOS 27 电池内显数字")));
        assertTrue(SettingsSearch.search(context(), "iOS 27 电池").stream().anyMatch(result -> result.route().equals("battery")));
        assertTrue(SettingsSearch.search(context(), "移动数据箭头").stream().anyMatch(result -> result.tab() == 5));
        assertTrue(SettingsSearch.search(context(), "双卡堆叠").stream().anyMatch(result -> result.tab() == 6));
    }

    @Config(qualifiers="en")
    @Test public void pinSearchLeadsToTheCombinedPageAndFlashOption(){
        var results=SettingsSearch.search(context(),"PIN");
        assertTrue(results.size()>=2);
        assertEquals("sim",results.get(0).route());
        assertEquals("SIM PIN 自动解锁",results.get(0).title());
        assertFalse(results.stream().anyMatch(result->result.route().equals("sim_slots")));
        assertTrue(results.stream().anyMatch(result->result.title().equals("暂缓 PIN 页面闪现")));
    }
    @Test public void navigationActionsAreSearchableEvenThoughTheyAreNotPreferenceItems(){
        assertTrue(SettingsSearch.search(context(),"蓝牙显示规则").stream()
                .anyMatch(result->result.route().equals("icons")&&result.title().equals("蓝牙显示规则")));
        assertTrue(SettingsSearch.search(context(),"编辑图标顺序").stream()
                .anyMatch(result->result.route().equals("icons_order")&&result.title().equals("编辑图标顺序")));
        assertTrue(SettingsSearch.search(context(),"选择安装器").stream()
                .anyMatch(result->result.route().equals("installer")&&result.title().equals("选择安装器")));
    }
    @Test public void fullScreenSearchFindsBothOrientationsWithTheirSceneContext(){
        var results=SettingsSearch.search(context(),"全屏");
        assertTrue(results.stream().anyMatch(result->result.route().equals("cloud_portrait")));
        assertTrue(results.stream().anyMatch(result->result.route().equals("cloud_landscape")));
        assertTrue(results.stream().anyMatch(result->result.title().equals("保持显示")&&result.summary().contains("进入/退出全屏")));
    }
    @Test public void pageAndIconSearchResultsLeadToTheirOwnSupportedRoutesWithoutDuplicateOptions(){
        var results=SettingsSearch.search(context(),"时钟");
        assertEquals(1,results.stream().filter(result->result.title().equals("时钟")).count());
        assertTrue(results.stream().anyMatch(result->result.title().equals("时钟")&&result.route().equals("icons_styles")
                && result.tab() == dev.howard.colorosenhance.icons.IconStyleCatalog.SHADE_TAB && result.iconSlot()==null));
        var visibility=SettingsSearch.search(context(),"仅下拉后显示");
        assertTrue(SettingsSearch.search(context(),"图标仅下拉显示").stream().anyMatch(result->
                result.route().equals("icons_styles") && result.tab()==dev.howard.colorosenhance.icons.IconStyleCatalog.SHADE_TAB));
        assertTrue(visibility.stream().anyMatch(result->result.route().equals("icons_styles") && result.title().equals("仅下拉后显示")));
        assertTrue(visibility.stream().anyMatch(result->result.route().equals("icons_styles") && "battery".equals(result.iconSlot())));
        assertFalse(visibility.stream().anyMatch(result->result.route().equals("icons_visibility")));
        assertTrue(results.stream().allMatch(result->SettingsLayout.known(result.route())));
        assertEquals(results.size(),new java.util.HashSet<>(results).size());
    }
    @Test public void resultOrderIsStableAndCaseWhitespaceAndFullWidthDoNotHidePinEntries(){
        var expected=SettingsSearch.search(context(),"PIN");
        assertEquals(expected,SettingsSearch.search(context(),"  p i n  "));
        assertEquals(expected,SettingsSearch.search(context(),"ＰＩＮ"));
        for(int attempt=0;attempt<5;attempt++)assertEquals(expected,SettingsSearch.search(context(),"pin"));
    }
    @Test public void configuredTextAndSyntheticSecretsNeverBecomeSearchMetadata(){
        context().getSharedPreferences("search_safety_fixture",Context.MODE_PRIVATE).edit()
                .putString("pin","739251").putString("display_name","synthetic_private_alias_9041").commit();
        assertTrue(SettingsSearch.search(context(),"739251").isEmpty());
        assertTrue(SettingsSearch.search(context(),"synthetic_private_alias_9041").isEmpty());
        assertTrue(SettingsSearch.search(context(),"PIN").stream().noneMatch(result->(result.title()+result.summary()).contains("739251")));
    }
    @Test public void blankQueriesReturnNoSuggestionsAndUnknownTermsDoNotInventRoutes(){
        assertTrue(SettingsSearch.search(context(),null).isEmpty());
        assertTrue(SettingsSearch.search(context()," \t ").isEmpty());
        assertTrue(SettingsSearch.search(context(),"no_such_feature_928134").isEmpty());
    }
    @Test public void searchOpensTheTabContainingTheResult() {
        assertTrue(SettingsSearch.search(context(), "蓝牙显示延迟").stream().anyMatch(result ->
                result.route().equals("cloud_media") && result.title().equals("蓝牙显示延迟") && result.tab() == 2));
        assertTrue(SettingsSearch.search(context(), "六频段设置").stream().anyMatch(result ->
                result.route().equals("cloud_media") && result.tab() == 1));
        assertTrue(SettingsSearch.search(context(), "禁止原通知横幅").stream().anyMatch(result ->
                result.route().equals("cloud_notifications") && result.tab() == 2));
    }
    @Test public void navigationSearchSelectsTheTabContainingEachControl() {
        for (String query : new String[]{"即圈即搜", "数字助理", "Google"}) {
            assertTrue(SettingsSearch.search(context(), query).stream().anyMatch(result ->
                    result.title().equals("长按操作") && result.route().equals("navigation")
                            && result.tab() == SettingsPresentation.NAVIGATION_APPEARANCE_TAB));
        }
        assertTrue(SettingsSearch.search(context(), "上滑时跟随应用").stream().anyMatch(result ->
                result.title().equals("上滑时跟随应用") && result.route().equals("navigation")
                        && result.tab() == SettingsPresentation.NAVIGATION_TRANSITION_TAB));
        assertTrue(SettingsSearch.search(context(), "最近任务隐藏小横条").stream().anyMatch(result ->
                result.title().equals("最近任务隐藏小横条") && result.route().equals("navigation")
                        && result.tab() == SettingsPresentation.NAVIGATION_VISIBILITY_TAB));
        assertTrue(SettingsSearch.search(context(), "底部留白").stream().anyMatch(result ->
                result.title().equals("全局默认底部留白") && result.route().equals("navigation")
                        && result.tab() == SettingsPresentation.NAVIGATION_APPEARANCE_TAB));
        assertTrue(SettingsSearch.search(context(), "深色背景颜色").stream().anyMatch(result ->
                result.title().equals("深色背景颜色") && result.route().equals("navigation")
                        && result.tab() == SettingsPresentation.NAVIGATION_APPEARANCE_TAB));
    }
}
