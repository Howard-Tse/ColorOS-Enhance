package dev.howard.colorosenhance.settings;
import static org.junit.Assert.*;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.preference.*;
import android.view.KeyEvent;
import android.view.ViewGroup;
import com.coui.appcompat.preference.COUISwitchPreference;
import com.oplus.settings.widget.preference.SettingsPreferenceCategory;
import com.oplus.settings.widget.preference.SettingsSimpleJumpPreference;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsLayout;
import dev.howard.colorosenhance.SettingsPresentation;
import dev.howard.colorosenhance.bridge.SettingsBridgeClient;
import dev.howard.colorosenhance.navigation.NavigationTransitionMotion;
import dev.howard.colorosenhance.ui.WaveBandAxisView;
import dev.lsposed.fluidcloud.MediaWaveBands;
import java.util.*;
import java.util.function.Consumer;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36,application=Application.class,qualifiers="zh-rCN")
public class NativeSettingsPageTest {
    @Test public void landscapeChoiceAndCopyAppearOnLiveSettingsPage() throws Exception {
        Fixture f=new Fixture("control_center");
        f.page.start();
        f.backend.connected();
        Bundle initial=config(7,true);
        initial.getBundle("values").putBoolean("free_edit",true);
        f.backend.reply("snapshot",initial);
        var screen=f.host.screen;
        assertNull(screen.findPreference("align_free_tiles_COPY"));
        var manage=(SettingsSimpleJumpPreference)screen.findPreference("manage_tile_layouts");
        assertTrue(manage.isVisible());
        manage.getOnPreferenceClickListener().onPreferenceClick(manage);
        var single=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertEquals(1,single.getListView().getAdapter().getCount());
        single.cancel();
        assertFalse(((COUISwitchPreference)screen.findPreference("vertical_landscape")).isVisible());
        var mode=(SettingsSimpleJumpPreference)screen.findPreference("free_landscape_mode");
        assertTrue(mode.isVisible());
        mode.getOnPreferenceClickListener().onPreferenceClick(mode);
        var dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        org.robolectric.Shadows.shadowOf(dialog).clickOnItem(2);
        Bundle write=f.backend.find("put").request;
        assertEquals("free_landscape_mode",write.getString("key"));
        assertEquals(2,write.getInt("value"));
        assertEquals(7,write.getLong("revision"));
        Bundle done=config(8,true);
        done.getBundle("values").putBoolean("free_edit",true);
        done.getBundle("values").putInt("free_landscape_mode",2);
        done.getBundle("values").putString("free_layout","v4|0::v1|a=1;2::v1|a=9");
        f.backend.reply("put",done);
        assertSame(screen,f.host.screen);
        manage.getOnPreferenceClickListener().onPreferenceClick(manage);
        var menu=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertEquals(4,menu.getListView().getAdapter().getCount());
        org.robolectric.Shadows.shadowOf(menu).clickOnItem(0);
        var confirm=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Bundle update=f.backend.find("put").request;
        assertEquals("free_layout",update.getString("key"));
        assertEquals("v4|0::v1|a=1;0::v1|a=1",update.getString("value"));
        assertEquals(8,update.getLong("revision"));
    }

    @Test public void controlCenterTabsKeepTheMasterAndGroupEachGlassCard() throws Exception {
        Fixture f=new Fixture("control_center");
        f.page.start();
        f.backend.connected();
        Bundle state=config(7,false);
        f.backend.reply("snapshot",state);
        var left=f.page.embeddedGroups();
        var leftKeys=left.stream().flatMap(group->group.getRows().stream()).map(row->row.getKey()).toList();
        assertEquals(List.of("enabled","feature_tabs","free_edit","open_tile_icons","vertical_portrait",
                "vertical_landscape","fade_landscape","media_resize"),leftKeys.stream().filter(key->!"status".equals(key)).toList());
        assertFalse(f.switchAt("media_resize").isEnabled());
        f.page.selectTab(1);
        var right=f.page.embeddedGroups();
        var rightKeys=right.stream().flatMap(group->group.getRows().stream()).map(row->row.getKey()).toList();
        assertEquals(List.of("enabled","feature_tabs","ios_shade_background","disable_background_zoom","tile_glass",
                "keep_theme_in_dark_mode"),rightKeys.stream().filter(key->!"status".equals(key)).toList());
        assertTrue(right.stream().anyMatch(group->group.getRows().size()==1 && group.getRows().get(0).getKey().equals("tile_glass")));
        assertFalse(f.switchAt("tile_glass").isEnabled());
        assertTrue(f.switchAt("tile_glass").getSummary().toString().contains("自由编辑"));
        for (String key:List.of("ios_shade_background","disable_background_zoom","keep_theme_in_dark_mode"))
            assertTrue(key,f.switchAt(key).isEnabled());
        f.page.selectTab(0);
        assertEquals(leftKeys,f.page.embeddedGroups().stream().flatMap(group->group.getRows().stream()).map(row->row.getKey()).toList());
    }

    @Test public void darkThemeSwitchWritesOnlyItsOwnSettingWithMasterOff() throws Exception {
        String key = dev.howard.colorosenhance.controlcenter.ControlCenterConfig.KEEP_THEME_IN_DARK_MODE;
        Fixture f = new Fixture("control_center");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot", config(2, false));
        SwitchPreference theme = f.switchAt(key);
        assertTrue(theme.isEnabled());
        assertFalse(theme.isChecked());
        theme.getOnPreferenceChangeListener().onPreferenceChange(theme, true);
        Bundle write = f.backend.find("put").request;
        assertEquals("control_center", write.getString("group"));
        assertEquals(key, write.getString("key"));
        assertTrue(write.getBoolean("value"));
        Bundle saved = config(3, false);
        saved.getBundle("values").putBoolean(key, true);
        f.backend.reply("put", saved);
        assertTrue(theme.isChecked());
        assertFalse(f.switchAt("enabled").isChecked());
    }

    @Test public void cloudRootShowsTopicNavigationInsteadOfAllSwitches()throws Exception{
        Fixture f=new Fixture("cloud");f.page.start();f.backend.connected();f.backend.reply("snapshot",config(1,true));
        assertNotNull(f.host.screen.findPreference("enabled"));assertNull(f.host.screen.findPreference("recents"));
        assertNull(f.host.screen.findPreference("keep_paused_music"));
        for(String route:List.of("cloud_media","cloud_capsule","cloud_cards","cloud_scenes")){
            Preference jump=f.host.screen.findPreference("open_"+route);assertNotNull(jump);
            jump.getOnPreferenceClickListener().onPreferenceClick(jump);
            var next=Shadows.shadowOf(f.host.context).getNextStartedActivity();
            assertEquals(route,SettingsRoutes.route(next.getBundleExtra(":settings:show_fragment_args")));
        }
    }
    @Test public void iconStyleEditorWritesVisibilityToIconsGroup()throws Exception{
        Fixture f=new Fixture("icons_styles");f.page.start();f.backend.connected();
        assertNotNull(f.host.screen.findPreference("edit_icon_styles"));
        Bundle state=config(7,true);state.getBundle("values").putBoolean("shade_only.clock",true);f.backend.reply("snapshot",state);
        assertNull(f.host.screen.findPreference("enabled"));assertNull(f.host.screen.findPreference("bluetooth_mode"));
        assertNull(f.host.screen.findPreference("edit_order"));assertNull(f.host.screen.findPreference("order_enabled"));
        assertNull(f.host.screen.findPreference("parent_status"));
        SwitchPreference clock=f.switchAt("shade_only.clock");assertTrue(clock.isChecked());assertTrue(clock.isEnabled());
        clock.getOnPreferenceChangeListener().onPreferenceChange(clock,false);
        Bundle put=f.backend.find("put").request;assertEquals("icons",put.getString("group"));
        assertEquals("shade_only.clock",put.getString("key"));assertEquals(7,put.getLong("revision"));
        state=config(8,false);state.getBundle("values").putBoolean("shade_only.clock",true);f.backend.reply("put",state);
        assertTrue(clock.isChecked());assertFalse(clock.isEnabled());
    }
    @Test public void sceneSetupStartsWithUnbindAndGroupsItWithBothOrientations() throws Exception {
        Fixture f = new Fixture("cloud_scenes");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot", config(7, true));

        var first = (PreferenceGroup) f.host.screen.getPreference(0);
        assertEquals("coloros.pages", first.getKey());
        assertEquals(5, first.getPreferenceCount());
        assertEquals("unbind_status_bar", first.getPreference(0).getKey());
        assertEquals("capsule_lock_exit", first.getPreference(1).getKey());
        assertEquals("landscape_follow_portrait", first.getPreference(2).getKey());
        assertEquals("open_cloud_portrait", first.getPreference(3).getKey());
        assertEquals("open_cloud_landscape", first.getPreference(4).getKey());
        assertTrue(f.switchAt("capsule_lock_exit").isEnabled());
        assertFalse(f.switchAt("capsule_lock_exit").isChecked());
        String hint = first.getPreference(0).getSummary().toString();
        assertTrue(hint.contains("重启系统界面"));
        assertTrue(hint.contains("未配置的场景仍跟随系统"));
        assertNull(f.host.screen.findPreference("preview"));
    }
    @Test public void sceneInheritanceHidesItsNavigationOnlyAfterSaveAcknowledgment()throws Exception{
        Fixture f=new Fixture("cloud_scenes");f.page.start();f.backend.connected();
        Bundle state=config(7,true);state.getBundle("values").putBoolean("unbind_status_bar",true);f.backend.reply("snapshot",state);
        var target=(com.oplus.settings.widget.preference.SettingsSimpleJumpPreference)f.host.screen.findPreference("open_cloud_landscape");
        assertTrue(target.isVisible());SwitchPreference follow=f.switchAt("landscape_follow_portrait");
        follow.getOnPreferenceChangeListener().onPreferenceChange(follow,true);
        assertFalse(follow.isChecked());assertTrue(target.isVisible());
        Bundle put=f.backend.find("put").request;assertEquals("cloud",put.getString("group"));assertEquals(7,put.getLong("revision"));
        state=config(8,true);state.getBundle("values").putBoolean("unbind_status_bar",true);
        state.getBundle("values").putBoolean("landscape_follow_portrait",true);f.backend.reply("put",state);
        assertTrue(follow.isChecked());assertFalse(target.isVisible());
        assertTrue(((com.oplus.settings.widget.preference.SettingsSimpleJumpPreference)f.host.screen.findPreference("open_cloud_portrait")).isVisible());
    }
    @Test public void childNumberUsesCloudNamespaceAndDisconnectionCancelsTheGesture()throws Exception{
        Fixture f=new Fixture("cloud_media");f.page.start();f.backend.connected();
        Bundle state=config(7,true);state.getBundle("values").putBoolean("realtime_media_wave",true);f.backend.reply("snapshot",state);
        Preference preference=f.host.screen.findPreference("wave_interval_ms");
        android.view.ViewGroup root=(android.view.ViewGroup)preference.getView(null,new android.widget.LinearLayout(f.host.context));f.page.bindNumber(preference,root);
        var line=NativeNumberRowTest.numericLine(root);var bar=(com.coui.appcompat.seekbar.COUISeekBar)line.getChildAt(0);
        bar.start();bar.move(8);f.backend.connected=false;f.backend.listener.onConnectionChanged(false);
        assertFalse(bar.isEnabled());bar.stop();assertTrue(f.backend.pending.isEmpty());
        assertNull(f.host.screen.findPreference("parent_status"));
    }
    @Test public void iconOrderEditorSavesBothSidesInOneRevisionedNativeWrite()throws Exception{
        Fixture f=new Fixture("icons");f.page.start();f.backend.connected();
        Bundle snapshot=config(17,true);
        snapshot.getBundle("values").putString("order_layout","v1|wifi,battery|mobile,clock");
        f.backend.reply("snapshot",snapshot);
        var edit=f.host.screen.findPreference("edit_order");assertTrue(edit.isEnabled());edit.getOnPreferenceClickListener().onPreferenceClick(edit);
        var dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Bundle write=f.backend.find("put").request;
        assertEquals("order_layout",write.getString("key"));assertEquals(17,write.getLong("revision"));
        var order=dev.howard.colorosenhance.icons.IconOrder.decode(write.getString("value"));
        assertEquals(java.util.List.of("cos_notification_icons","wifi"),order.left());
        assertEquals("mobile",order.right().getFirst());
        assertFalse(order.right().contains("clock"));assertFalse(order.right().contains("battery"));
    }
    @Test public void iconRulesUseNativeDialogAndRevisionedWriteWhilePreservingPage() throws Exception {
        Fixture f=new Fixture("icons");f.page.start();f.backend.connected();
        Bundle config=config(7,true);config.getBundle("values").putBoolean("shade_only.clock",true);f.backend.reply("snapshot",config);
        var screen=f.host.screen;assertNull(screen.findPreference("shade_only.clock"));
        assertNull(screen.findPreference("open_icons_visibility"));
        assertNotNull(screen.findPreference("open_icons_styles"));
        var rule=screen.findPreference("bluetooth_mode");assertTrue(rule.isEnabled());
        rule.getOnPreferenceClickListener().onPreferenceClick(rule);
        var dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        org.robolectric.Shadows.shadowOf(dialog).clickOnItem(2);
        Bundle write=f.backend.find("put").request;
        assertEquals("icons",write.getString("group"));assertEquals("bluetooth_mode",write.getString("key"));
        assertEquals(2,write.getInt("value"));assertEquals(7,write.getLong("revision"));
        config=config(8,false);config.getBundle("values").putInt("bluetooth_mode",2);config.getBundle("values").putBoolean("shade_only.clock",true);f.backend.reply("put",config);
        assertSame(screen,f.host.screen);assertFalse(rule.isEnabled());
        assertTrue(config.getBundle("values").getBoolean("shade_only.clock"));
    }
    @Test public void inheritanceUpdatesNativeRowsAndCategoriesWithoutRecreatingPage() throws Exception {
        Fixture f=new Fixture("cloud_landscape");f.page.start();f.backend.connected();
        Bundle config=config(1,true);config.getBundle("values").putBoolean("unbind_status_bar",true);
        f.backend.reply("snapshot",config);
        var screen=f.host.screen;
        var horizontal=(COUISwitchPreference)screen.findPreference("landscape_fullscreen");
        assertTrue(horizontal.isVisible());
        f.backend.listener.onChanged();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        config=config(2,true);config.getBundle("values").putBoolean("unbind_status_bar",true);
        config.getBundle("values").putBoolean("landscape_follow_portrait",true);f.backend.reply("snapshot",config);
        assertSame(screen,f.host.screen);assertFalse(horizontal.isVisible());
        var category=(com.oplus.settings.widget.preference.SettingsPreferenceCategory)screen.findPreference("coloros.section_横屏 · 进入/退出全屏");
        assertFalse(category.isVisible());
        assertNull(screen.findPreference("fullscreen"));assertNull(screen.findPreference("landscape_follow_portrait"));
    }
    @Test public void installerChoiceIsNativeAndUsesBridgeStringWriteWithRevision() throws Exception {
        Fixture f=new Fixture("installer"); f.page.start();f.backend.connected();
        Bundle config=config(7,true);config.getBundle("values").putString("target_package","first.installer");
        config.putString("target_label","First installer\nfirst.installer");f.backend.reply("snapshot",config);
        Preference row=f.host.screen.findPreference("target_package");assertNotNull(row);
        assertTrue(row.getSummary().toString().contains("first.installer"));
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        Bundle choices=new Bundle();choices.putString("status","ok");choices.putStringArray("packages",new String[]{"second.installer"});
        choices.putStringArray("labels",new String[]{"Second installer\nsecond.installer"});f.backend.reply("installer_choices",choices);
        var dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        org.robolectric.Shadows.shadowOf(dialog).clickOnItem(1);
        Bundle write=f.backend.find("put").request;assertEquals("target_package",write.getString("key"));
        assertEquals("second.installer",write.getString("value"));assertEquals(7,write.getLong("revision"));
        assertTrue(row.getSummary().toString().contains("first.installer"));
    }
    @Test public void adbConfirmationWritesIndependentlyAndWaitsForTheBridge() throws Exception {
        Fixture f = new Fixture("installer");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot", config(7, false));
        String key = "skip_adb_confirmation";
        SwitchPreference adb = f.switchAt(key);
        assertTrue(adb.isEnabled());
        assertFalse(adb.isChecked());
        adb.getOnPreferenceChangeListener().onPreferenceChange(adb, true);
        Bundle write = f.backend.find("put").request;
        assertEquals("installer", write.getString("group"));
        assertEquals(key, write.getString("key"));
        assertTrue(write.getBoolean("value"));
        assertEquals(7, write.getLong("revision"));
        assertFalse(adb.isChecked());
        Bundle saved = config(8, false);
        saved.getBundle("values").putBoolean(key, true);
        f.backend.reply("put", saved);
        assertTrue(adb.isChecked());
        assertFalse(f.switchAt("enabled").isChecked());
        assertFalse(f.switchAt("skip_confirmation").isChecked());
    }
    @Test public void installerStartsOffExplainsFrameworkRestartAndWritesOnlyItsGroup() throws Exception {
        Fixture f=new Fixture("installer"); f.page.start(); f.backend.connected();
        Bundle fresh=config(1,false); fresh.putBundle("values",new Bundle()); f.backend.reply("snapshot",fresh);
        SwitchPreference master=f.switchAt("enabled"); assertFalse(master.isChecked()); assertTrue(master.isEnabled());
        Preference help=f.host.screen.findPreference("installer_help"); assertNotNull(help);
        assertTrue(help.getSummary().toString().contains("完整重启手机")); assertFalse(help.isSelectable());
        var screen=f.host.screen;
        master.getOnPreferenceChangeListener().onPreferenceChange(master,true);
        Bundle write=f.backend.find("put").request;
        assertEquals("installer",write.getString("group")); assertEquals("enabled",write.getString("key"));
        assertTrue(write.getBoolean("value")); assertFalse(master.isChecked());
        f.backend.reply("put",config(2,true)); assertTrue(master.isChecked()); assertSame(screen,f.host.screen);
    }
    @Test public void cloudDependenciesUpdateExistingNativePreferencesAfterAcknowledgment() throws Exception {
        Fixture f=new Fixture("cloud_portrait"); f.page.start(); f.backend.connected();
        Bundle state=config(7,true); state.getBundle("values").putBoolean("fullscreen",false);state.getBundle("values").putBoolean("unbind_status_bar",true);
        f.backend.reply("snapshot",state);
        COUISwitchPreference animation=(COUISwitchPreference)f.host.screen.findPreference("fullscreen_animation");
        assertTrue(animation.isVisible());
        PreferenceScreen screen=f.host.screen;

        SwitchPreference keep=f.switchAt("fullscreen");
        keep.getOnPreferenceChangeListener().onPreferenceChange(keep,true);
        Bundle saved=config(8,true); saved.getBundle("values").putBoolean("fullscreen",true);saved.getBundle("values").putBoolean("unbind_status_bar",true);
        f.backend.reply("put",saved);

        assertSame(screen,f.host.screen);
        assertSame(animation,f.host.screen.findPreference("fullscreen_animation"));
        assertFalse(animation.isVisible());
    }
    @Test public void cloudMasterDisablesChildrenWithoutChangingTheirCheckedValues() throws Exception {
        Fixture f=new Fixture("cloud_portrait"); f.page.start(); f.backend.connected();
        Bundle state=config(7,false); state.getBundle("values").putBoolean("other_keep",true);
        f.backend.reply("snapshot",state);

        SwitchPreference other=f.switchAt("other_keep");
        assertTrue(other.isChecked());
        assertFalse(other.isEnabled());
        assertFalse(f.switchAt("fullscreen_animation").isEnabled());
    }

    @Test public void unbindGateKeepsMediaUsableButDisablesSavedSceneChoices()throws Exception{
        Bundle state=config(7,true);state.getBundle("values").putBoolean("fullscreen",true);
        Fixture media=new Fixture("cloud_media");media.page.start();media.backend.connected();media.backend.reply("snapshot",state);
        assertTrue(media.switchAt("keep_paused_music").isEnabled());
        assertTrue(media.switchAt("realtime_media_wave").isEnabled());assertFalse(media.switchAt("realtime_media_wave").isChecked());
        Fixture scenes=new Fixture("cloud_scenes");scenes.page.start();scenes.backend.connected();scenes.backend.reply("snapshot",state);
        assertTrue(scenes.switchAt("unbind_status_bar").isEnabled());
        Fixture portrait=new Fixture("cloud_portrait");portrait.page.start();portrait.backend.connected();portrait.backend.reply("snapshot",state);
        assertFalse(portrait.switchAt("fullscreen").isEnabled());assertTrue(portrait.switchAt("fullscreen").isChecked());assertFalse(portrait.switchAt("shade_keep").isEnabled());
    }

    @Test public void nativeSliderSavesOnlyCompletedGestureWithCapturedRevision()throws Exception{
        Fixture f=new Fixture("battery");f.page.start();f.backend.connected();
        Bundle state=config(7,true);state.getBundle("values").putBoolean("weight_enabled",true);state.getBundle("values").putInt("weight",500);f.backend.reply("snapshot",state);
        Preference preference=f.host.screen.findPreference("weight");
        android.view.ViewGroup root=(android.view.ViewGroup)preference.getView(null,new android.widget.LinearLayout(f.host.context));
        f.page.bindNumber(preference,root);
        android.widget.LinearLayout line=NativeNumberRowTest.numericLine(root);
        var bar=(com.coui.appcompat.seekbar.COUISeekBar)line.getChildAt(0);
        bar.start();bar.move(60);assertTrue(f.backend.pending.isEmpty());bar.stop();
        Bundle write=f.backend.find("put").request;assertEquals("weight",write.getString("key"));assertEquals(700,write.getInt("value"));assertEquals(7,write.getLong("revision"));
        assertEquals("700",((android.widget.TextView)line.getChildAt(1)).getText().toString());assertEquals(60,bar.getProgress());
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
        assertEquals("700",((android.widget.TextView)line.getChildAt(1)).getText().toString());assertEquals(60,bar.getProgress());
        bar.move(40);assertEquals(1,f.backend.pending.size());assertEquals(60,bar.getProgress());
        Bundle saved=config(8,true);saved.getBundle("values").putBoolean("weight_enabled",true);saved.getBundle("values").putInt("weight",700);f.backend.reply("put",saved);
        assertEquals("700",((android.widget.TextView)line.getChildAt(1)).getText().toString());
        bar.start();bar.move(70);f.backend.listener.onChanged();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Bundle external=config(9,true);external.getBundle("values").putBoolean("weight_enabled",true);external.getBundle("values").putInt("weight",400);f.backend.reply("snapshot",external);
        bar.stop();assertTrue(f.backend.pending.isEmpty());assertEquals("400",((android.widget.TextView)line.getChildAt(1)).getText().toString());
    }
    @Test public void rhythmControlAllowsDisablingTheBoostWithoutDisablingPlayback() throws Exception {
        Fixture f=new Fixture("cloud_media");f.page.start();f.backend.connected();
        Bundle state=config(7,true);state.getBundle("values").putBoolean("realtime_media_wave",true);f.backend.reply("snapshot",state);
        Preference preference=f.host.screen.findPreference("wave_reactivity");
        assertTrue(preference.isEnabled());
        android.view.ViewGroup root=(android.view.ViewGroup)preference.getView(null,new android.widget.LinearLayout(f.host.context));
        f.page.bindNumber(preference,root);var line=NativeNumberRowTest.numericLine(root);
        var bar=(com.coui.appcompat.seekbar.COUISeekBar)line.getChildAt(0);
        bar.start();bar.move(0);bar.stop();
        Bundle request=f.backend.find("put").request;
        assertEquals("wave_reactivity",request.getString("key"));assertEquals(0,request.getInt("value"));
    }
    @Test public void spectrumNumericRowHasNoExtraSwitchAndSavesItsIntervalAsAnInteger()throws Exception{
        Fixture f=new Fixture("cloud_media");f.page.start();f.backend.connected();
        Bundle state=config(7,true);state.getBundle("values").putBoolean("realtime_media_wave",true);f.backend.reply("snapshot",state);
        Preference preference=f.host.screen.findPreference("wave_interval_ms");
        assertFalse(preference instanceof SwitchPreference);assertTrue(((com.coui.appcompat.preference.COUIPreference)preference).isVisible());assertTrue(preference.isEnabled());
        assertFalse(f.switchAt("wave_hold_paused").isChecked());
        android.view.ViewGroup root=(android.view.ViewGroup)preference.getView(null,new android.widget.LinearLayout(f.host.context));
        f.page.bindNumber(preference,root);var line=NativeNumberRowTest.numericLine(root);var bar=(com.coui.appcompat.seekbar.COUISeekBar)line.getChildAt(0);
        bar.start();bar.move(98);bar.stop();Bundle request=f.backend.find("put").request;
        assertEquals("wave_interval_ms",request.getString("key"));assertEquals(1000,request.getInt("value"));assertEquals(7,request.getLong("revision"));
    }
    @Test public void spectrumParametersHideWhenTheMediaSwitchIsOffAndRespectTheCloudMaster()throws Exception{
        Fixture f=new Fixture("cloud_media");f.page.start();f.backend.connected();f.backend.reply("snapshot",config(7,true));
        assertFalse(((com.coui.appcompat.preference.COUIPreference)f.host.screen.findPreference("wave_interval_ms")).isVisible());assertFalse(((COUISwitchPreference)f.switchAt("wave_hold_paused")).isVisible());
        assertFalse(((com.oplus.settings.widget.preference.SettingsSimpleJumpPreference)f.host.screen.findPreference(MediaWaveBands.KEY)).isVisible());
        assertFalse(((com.oplus.settings.widget.preference.SettingsSimpleJumpPreference)f.host.screen.findPreference("reset_wave")).isVisible());
        Fixture disabled=new Fixture("cloud_media");disabled.page.start();disabled.backend.connected();Bundle state=config(7,false);
        state.getBundle("values").putBoolean("realtime_media_wave",true);disabled.backend.reply("snapshot",state);
        assertFalse(disabled.host.screen.findPreference("wave_interval_ms").isEnabled());
        assertFalse(disabled.host.screen.findPreference(MediaWaveBands.KEY).isEnabled());
        assertFalse(disabled.host.screen.findPreference("reset_wave").isEnabled());
    }
    @Test public void waveBandEditorRejectsOverlappingEdgesAndSavesOrRestoresInOneWrite() throws Exception {
        Fixture f = new Fixture("cloud_media");
        f.page.start();
        f.backend.connected();
        Bundle initial = config(7, true);
        initial.getBundle("values").putBoolean("realtime_media_wave", true);
        f.backend.reply("snapshot", initial);
        Preference row = f.host.screen.findPreference(MediaWaveBands.KEY);
        assertTrue(row.isEnabled());
        assertEquals(SettingsCatalog.waveBandsSummary(MediaWaveBands.DEFAULTS), row.getSummary().toString());

        row.getOnPreferenceClickListener().onPreferenceClick(row);
        var dialog = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        var fields = NativeDialogsTest.inputs(dialog.getWindow().getDecorView());
        assertEquals(MediaWaveBands.EDGE_COUNT, fields.size());
        var container = (ViewGroup) fields.getFirst().getParent().getParent();
        var axis = (WaveBandAxisView) container.getChildAt(1);
        assertTrue(axis.isEnabled());
        fields.get(1).setText("20");
        assertFalse(axis.isEnabled());
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        assertTrue(dialog.isShowing());
        assertTrue(f.backend.pending.isEmpty());

        fields.get(1).setText("130");
        assertTrue(axis.isEnabled());
        assertTrue(axis.onKeyDown(KeyEvent.KEYCODE_DPAD_UP,
                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)));
        assertEquals("21", fields.getFirst().getText().toString());
        assertEquals("130", fields.get(1).getText().toString());
        assertTrue(f.backend.pending.isEmpty());
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        assertFalse(dialog.isShowing());
        Bundle request = f.backend.find("put").request;
        assertEquals("cloud", request.getString("group"));
        assertEquals(MediaWaveBands.KEY, request.getString("key"));
        assertEquals("21,130,170,527,1500,4500,10000", request.getString("value"));
        assertEquals(7, request.getLong("revision"));
        assertEquals(SettingsCatalog.waveBandsSummary(MediaWaveBands.DEFAULTS), row.getSummary().toString());

        Bundle saved = config(8, true);
        saved.getBundle("values").putBoolean("realtime_media_wave", true);
        saved.getBundle("values").putString(MediaWaveBands.KEY, request.getString("value"));
        f.backend.reply("put", saved);
        assertEquals(SettingsCatalog.waveBandsSummary(MediaWaveBands.parse(request.getString("value"))), row.getSummary().toString());

        row.getOnPreferenceClickListener().onPreferenceClick(row);
        dialog = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).performClick();
        assertFalse(dialog.isShowing());
        Bundle restore = f.backend.find("put").request;
        assertEquals(MediaWaveBands.KEY, restore.getString("key"));
        assertEquals(MediaWaveBands.DEFAULTS.encode(), restore.getString("value"));
        assertEquals(8, restore.getLong("revision"));
    }
    @Test public void waveformEditorTracksTheCurrentColumnCountAndSpringDisablesSmoothing() throws Exception {
        Fixture f = new Fixture("cloud_media");
        f.page.start();
        f.backend.connected();
        Bundle initial = config(7, true);
        Bundle values = initial.getBundle("values");
        values.putBoolean("realtime_media_wave", true);
        values.putBoolean("wave_spring", true);
        values.putInt("wave_bar_count", 36);
        f.backend.reply("snapshot", initial);
        assertFalse(f.host.screen.findPreference("wave_attack_ms").isEnabled());
        assertFalse(f.host.screen.findPreference("wave_release_ms").isEnabled());
        assertTrue(f.host.screen.findPreference("wave_spring_ms").isEnabled());

        Preference row = f.host.screen.findPreference(MediaWaveBands.KEY);
        assertTrue(row.getSummary().toString().startsWith("36 柱"));
        row.getOnPreferenceClickListener().onPreferenceClick(row);
        var dialog = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        var fields = NativeDialogsTest.inputs(dialog.getWindow().getDecorView());
        assertEquals(37, fields.size());
        fields.getLast().setText("21500");
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Bundle request = f.backend.find("put").request;
        assertEquals(MediaWaveBands.keyFor(36), request.getString("key"));
        var bands = MediaWaveBands.parse(request.getString("value"));
        assertEquals(36, bands.count());
        assertEquals(21500, bands.edgeHz(36));
    }

    @Test public void waveResetSendsTheDedicatedCloudCommandAtTheConfirmedRevision() throws Exception {
        Fixture f = new Fixture("cloud_media");
        f.page.start();
        f.backend.connected();
        Bundle state = config(17, true);
        state.getBundle("values").putBoolean("realtime_media_wave", true);
        f.backend.reply("snapshot", state);
        Preference reset = f.host.screen.findPreference("reset_wave");
        assertTrue(reset.isEnabled());
        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        Bundle request = f.backend.find("reset_wave").request;
        assertEquals("cloud", request.getString("group"));
        assertEquals(17, request.getLong("revision"));
        assertEquals(1, f.backend.pending.size());
    }
    @Test public void rejectedNumericWriteRestoresAcknowledgedValueAfterPendingPreview()throws Exception{
        Fixture f=new Fixture("battery");f.page.start();f.backend.connected();
        Bundle state=config(7,true);state.getBundle("values").putBoolean("weight_enabled",true);state.getBundle("values").putInt("weight",500);f.backend.reply("snapshot",state);
        Preference preference=f.host.screen.findPreference("weight");
        android.view.ViewGroup root=(android.view.ViewGroup)preference.getView(null,new android.widget.LinearLayout(f.host.context));f.page.bindNumber(preference,root);
        var line=NativeNumberRowTest.numericLine(root);var bar=(com.coui.appcompat.seekbar.COUISeekBar)line.getChildAt(0);
        bar.start();bar.move(60);bar.stop();assertEquals("700",((android.widget.TextView)line.getChildAt(1)).getText().toString());
        Bundle conflict=config(8,true);conflict.putString("status","conflict");conflict.getBundle("values").putBoolean("weight_enabled",true);conflict.getBundle("values").putInt("weight",400);f.backend.reply("put",conflict);
        assertEquals("400",((android.widget.TextView)line.getChildAt(1)).getText().toString());assertEquals(30,bar.getProgress());
        bar.move(55);assertEquals("400",((android.widget.TextView)line.getChildAt(1)).getText().toString());assertTrue(f.backend.pending.isEmpty());
    }
    @Test public void sideBackShowsGestureRequirementAndCommitsHeightOnlyOnRelease() throws Exception {
        var f = new Fixture("side_back");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot",config(7,false));
        Preference material = f.host.screen.findPreference("side_back_material");
        assertTrue(material.getSummary().toString().contains("需开启系统全面屏手势"));
        Preference height = f.host.screen.findPreference("side_back_height_percent");
        assertTrue(height.isEnabled());
        var row = (android.view.ViewGroup) height.getView(null,new android.widget.LinearLayout(f.host.context));
        f.page.bindNumber(height, row);
        var bar = (com.coui.appcompat.seekbar.COUISeekBar) NativeNumberRowTest.numericLine(row).getChildAt(0);
        bar.start();
        bar.move(40);
        assertTrue(f.backend.pending.isEmpty());
        bar.stop();
        Bundle put = f.backend.find("put").request;
        assertEquals("navigation", put.getString("group"));
        assertEquals("side_back_height_percent", put.getString("key"));
        assertEquals(50, put.getInt("value"));
    }

    @Test public void connectionAndNumericSummariesAreVisibleInNativeRows() throws Exception {
        Fixture f=new Fixture("battery"); f.page.start(); f.backend.connected(); f.backend.reply("snapshot",config(7,true));
        for(String key:List.of("status","weight")) {
            Preference preference=f.host.screen.findPreference(key);
            android.view.View view=preference.getView(null,new android.widget.LinearLayout(f.host.context));
            android.widget.TextView summary=view.findViewById(android.R.id.summary);
            assertNotNull("Native row must contain a summary: "+key,summary);
            assertEquals(android.view.View.VISIBLE,summary.getVisibility());
            assertFalse(summary.getText().toString().isEmpty());
        }
    }
    @Test public void switchWaitsForAcknowledgmentAndUsesCurrentRevision() throws Exception {
        Fixture f = new Fixture("battery");
        f.page.start();
        assertFalse(f.switchAt("enabled").isEnabled());
        f.backend.connected();
        f.backend.reply("snapshot",config(7,true));
        SwitchPreference master = f.switchAt("enabled");
        assertTrue(master.isChecked()); assertTrue(master.isEnabled()); assertFalse(master.isPersistent());
        assertFalse(master.getOnPreferenceChangeListener().onPreferenceChange(master,false));
        assertTrue(master.isChecked()); assertTrue(master.isEnabled());
        Bundle write = f.backend.find("put").request;
        assertEquals(7,write.getLong("revision")); assertEquals(false,write.getBoolean("value"));
        f.backend.reply("put",config(8,false));
        assertFalse(master.isChecked()); assertTrue(master.isEnabled());
    }
    @Test public void fastSaveKeepsPageAppearanceAndStillRejectsDuplicateWrites() throws Exception {
        Fixture f=new Fixture("battery"); f.page.start(); f.backend.connected(); f.backend.reply("snapshot",config(7,true));
        SwitchPreference master=f.switchAt("enabled"), other=f.switchAt("weight_enabled");
        String notice=f.host.screen.findPreference("status").getSummary().toString();
        master.getOnPreferenceChangeListener().onPreferenceChange(master,false);
        assertTrue("A fast save must not dim unrelated rows",other.isEnabled());
        assertEquals(notice,f.host.screen.findPreference("status").getSummary().toString());
        master.getOnPreferenceChangeListener().onPreferenceChange(master,false);
        assertEquals(1,f.backend.pending.stream().filter(p->"put".equals(p.request.getString("op"))).count());
        f.backend.reply("put",config(8,false));
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
        assertFalse(master.isChecked()); assertTrue(other.isEnabled());
        assertEquals(notice,f.host.screen.findPreference("status").getSummary().toString());
    }
    @Test public void slowSaveShowsBusyUntilAcknowledgedAndOldTimerCannotDimNewOperation() throws Exception {
        Fixture f=new Fixture("battery"); f.page.start(); f.backend.connected(); f.backend.reply("snapshot",config(7,true));
        SwitchPreference master=f.switchAt("enabled");
        master.getOnPreferenceChangeListener().onPreferenceChange(master,false);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
        f.backend.reply("put",config(8,false));
        master.getOnPreferenceChangeListener().onPreferenceChange(master,true);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));
        assertTrue("The completed write's delayed indicator must not affect a new write",master.isEnabled());
        assertFalse(master.isChecked());
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
        assertFalse(master.isEnabled());
        assertTrue(f.host.screen.findPreference("status").getSummary().toString().contains("保存"));
        f.backend.reply("put",config(9,true));
        assertTrue(master.isEnabled()); assertTrue(master.isChecked());
    }
    @Test public void staleReplyAfterStopCannotMutatePageAndRestartUsesNewConnection() throws Exception {
        Fixture f = new Fixture("battery"); f.page.start(); f.backend.connected();
        Pending pending = f.backend.find("snapshot");
        f.page.stop(); assertTrue(f.backend.closed);
        pending.reply.accept(config(7,true)); assertFalse(f.switchAt("enabled").isEnabled());
        f.page.start(); assertEquals(2,f.backends.size());
        f.backend.connected(); f.backend.reply("snapshot",config(9,false));
        assertTrue(f.switchAt("enabled").isEnabled()); assertFalse(f.switchAt("enabled").isChecked());
    }
    @Test public void returnKeepsConditionalRowsInPlaceButCannotWriteBeforeFreshSnapshot() throws Exception {
        Fixture f=new Fixture("cloud_scenes");f.page.start();f.backend.connected();
        Bundle first=config(17,true);first.getBundle("values").putBoolean("landscape_follow_portrait",true);first.getBundle("values").putBoolean("unbind_status_bar",true);
        f.backend.reply("snapshot",first);
        var landscape=(com.oplus.settings.widget.preference.SettingsSimpleJumpPreference)f.host.screen.findPreference("open_cloud_landscape");
        assertFalse(landscape.isVisible());assertTrue(f.switchAt("landscape_follow_portrait").isChecked());
        f.page.stop();f.page.start();f.backend.connected();
        assertFalse(landscape.isVisible());assertTrue(f.switchAt("landscape_follow_portrait").isChecked());
        assertFalse(f.switchAt("landscape_follow_portrait").isEnabled());
        f.switchAt("landscape_follow_portrait").getOnPreferenceChangeListener().onPreferenceChange(f.switchAt("landscape_follow_portrait"),false);
        assertFalse(f.backend.pending.stream().anyMatch(p->"put".equals(p.request.getString("op"))));
        // A new backend can restart its revision counter; cached revisions are never authoritative.
        Bundle current=config(2,true);current.getBundle("values").putBoolean("landscape_follow_portrait",false);current.getBundle("values").putBoolean("unbind_status_bar",true);
        f.backend.reply("snapshot",current);
        assertTrue(landscape.isVisible());assertTrue(f.switchAt("landscape_follow_portrait").isEnabled());
        assertFalse(f.switchAt("landscape_follow_portrait").isChecked());
    }
    @Test public void returnPreservesLauncherPresentationWithoutAllowingAnOldManagementCommand() throws Exception {
        Fixture f=new Fixture("home");f.page.start();f.backend.connected();
        Bundle first=new Bundle();first.putString("status","ok");first.putBoolean("launcher_visible",false);first.putLong("management_revision",17);
        f.backend.reply("management_status",first);assertFalse(f.switchAt("launcher_visible").isChecked());
        f.page.stop();f.page.start();f.backend.connected();
        assertFalse(f.switchAt("launcher_visible").isChecked());assertFalse(f.switchAt("launcher_visible").isEnabled());
        f.switchAt("launcher_visible").getOnPreferenceChangeListener().onPreferenceChange(f.switchAt("launcher_visible"),true);
        assertFalse(f.backend.pending.stream().anyMatch(p->"launcher_visibility".equals(p.request.getString("op"))));
        Bundle current=new Bundle(first);current.putLong("management_revision",1);
        f.backend.reply("management_status",current);assertTrue(f.switchAt("launcher_visible").isEnabled());
        assertFalse(f.switchAt("launcher_visible").isChecked());
    }
    @Test public void unavailableOrUncertainWriteDoesNotClaimSaved() throws Exception {
        Fixture f = new Fixture("battery"); f.page.start(); f.backend.connected(); f.backend.reply("snapshot",config(7,false));
        SwitchPreference master=f.switchAt("enabled"); master.getOnPreferenceChangeListener().onPreferenceChange(master,true);
        Bundle uncertain=config(8,false); uncertain.putString("status","uncertain"); uncertain.putBoolean("writable",false);
        f.backend.reply("put",uncertain);
        assertFalse(master.isChecked()); assertFalse(master.isEnabled());
        assertTrue(f.host.screen.findPreference("status").getSummary().toString().contains("未确认"));
    }
    @Test public void notificationTintLivesOnTheCloudPage() throws Exception {
        Fixture f=new Fixture("cloud");
        f.page.start();
        f.backend.connected();
        Bundle state=config(7,true);
        state.getBundle("values").putBoolean("notification_card_tint_enabled",true);
        state.getBundle("values").putInt("notification_glass_tint",37);
        f.backend.reply("snapshot",state);
        var tint=(com.coui.appcompat.preference.COUIPreference)f.host.screen.findPreference("notification_glass_tint");
        assertTrue(f.switchAt("notification_card_tint_enabled").isChecked());
        assertTrue(tint.isVisible() && tint.isEnabled());
        assertTrue(tint.getSummary().toString().contains("37"));
    }
    @Test public void groupResetIsOnlyShownForGroupsWithSeveralNumericSettings()throws Exception{
        for(String route:List.of("battery","aod","navigation")){
            Fixture fixture=new Fixture(route);
            fixture.page.start();
            assertNotNull(route,fixture.host.screen.findPreference("reset"));
        }
        for(String route:List.of("control_center","icons","installer","sim","cloud","cloud_scenes")){
            Fixture fixture=new Fixture(route);
            fixture.page.start();
            assertNull(route,fixture.host.screen.findPreference("reset"));
        }
    }
    @Test public void navigationTabsReplaceContentInTheSameScreen() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        var screen = f.host.screen;
        var header = screen.findPreference("feature_tabs");
        var master = (SettingsPreferenceCategory) screen.findPreference("coloros.master");
        var scenes = (SettingsPreferenceCategory) screen.findPreference("coloros.section_显示场景:1");
        var appearance = (SettingsPreferenceCategory) screen.findPreference("coloros.section_小横条外观:2");
        assertEquals("coloros.feature_tabs", screen.getPreference(1).getKey());
        assertEquals("应用转场", header.getSummary());
        assertTrue(master.isVisible());
        assertFalse(scenes.isVisible());
        assertFalse(appearance.isVisible());
        f.page.selectTab(SettingsPresentation.NAVIGATION_VISIBILITY_TAB);
        assertEquals("显示场景", header.getSummary());
        assertFalse(master.isVisible());
        assertTrue(scenes.isVisible());
        assertFalse(appearance.isVisible());
        f.page.selectTab(SettingsPresentation.NAVIGATION_APPEARANCE_TAB);
        assertEquals("外观与布局", header.getSummary());
        assertFalse(master.isVisible());
        assertFalse(scenes.isVisible());
        assertTrue(appearance.isVisible());
        assertSame(screen, f.host.screen);
        assertNull(Shadows.shadowOf(f.host.context).getNextStartedActivity());
    }
    @Test public void handleActionAndSystemAssistantShortcutWorkWithoutFollowOrTimer() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot", config(1, false));
        f.page.selectTab(SettingsPresentation.NAVIGATION_APPEARANCE_TAB);
        var choice = f.host.screen.findPreference("ocr_handle_action");
        var shortcut = (SettingsSimpleJumpPreference) f.host.screen.findPreference("assistant_settings");
        var consent = (COUISwitchPreference) f.switchAt("ocr_handle_google_screen");
        assertFalse(consent.isVisible());
        assertTrue(choice.isEnabled());
        assertEquals("跟随系统（小布识屏）", choice.getSummary());
        assertFalse(shortcut.isVisible());
        assertFalse(((com.coui.appcompat.preference.COUIPreference)
                f.host.screen.findPreference("ocr_handle_hold_ms")).isVisible());
        f.backend.listener.onChanged();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Bundle state = config(2, false);
        state.getBundle("values").putInt("ocr_handle_action", 1);
        f.backend.reply("snapshot", state);
        assertEquals("即圈即搜", choice.getSummary());
        assertTrue(shortcut.isVisible());
        assertTrue(shortcut.getSummary().toString().contains("Google"));
        shortcut.getOnPreferenceClickListener().onPreferenceClick(shortcut);
        assertEquals(android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS,
                Shadows.shadowOf(f.host.context).getNextStartedActivity().getAction());
        f.backend.listener.onChanged();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Bundle independent = config(3, false);
        independent.getBundle("values").putInt("ocr_handle_action", 3);
        f.backend.reply("snapshot", independent);
        assertEquals("Google 即圈即搜（独立）", choice.getSummary());
        assertFalse(shortcut.isVisible());
        assertTrue(consent.isVisible());
        assertTrue(consent.isEnabled());
        assertFalse(consent.isChecked());
        assertTrue(consent.getSummary().toString().contains("保留默认助理"));
        assertFalse(f.switchAt("ocr_handle_hold_enabled").isChecked());
    }
    @Test public void navigationFollowDefaultsOffAndWritesOnlyItsOwnSwitch() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        f.backend.connected();
        Bundle state = config(7, false);
        state.getBundle("values").remove("enabled");
        f.backend.reply("snapshot", state);
        SwitchPreference follow = f.switchAt("enabled");
        assertEquals("上滑时跟随应用", follow.getTitle().toString());
        assertFalse(follow.isChecked());
        assertTrue(follow.getSummary().toString().contains("系统框架"));
        follow.getOnPreferenceChangeListener().onPreferenceChange(follow, true);
        Bundle request = f.backend.find("put").request;
        assertEquals("navigation", request.getString("group"));
        assertEquals("enabled", request.getString("key"));
        assertEquals(7, request.getLong("revision"));
        f.backend.reply("put", config(8, true));
        assertTrue(follow.isChecked());
    }
    @Test public void displayScenesKeepIndependentSwitchesAndShowTheRecentsDependency() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot", config(7, false));
        f.page.selectTab(SettingsPresentation.NAVIGATION_VISIBILITY_TAB);
        COUISwitchPreference ios = (COUISwitchPreference) f.switchAt("overview_ios_style");
        COUISwitchPreference hideHome = (COUISwitchPreference) f.switchAt("hide_handle_on_home");
        assertTrue(hideHome.isVisible() && hideHome.isEnabled());
        assertFalse(hideHome.isChecked());
        assertFalse(f.switchAt("show_handle_on_lockscreen").isChecked());
        assertTrue(ios.isVisible());
        assertFalse(ios.isEnabled());
        f.backend.listener.onChanged();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        f.backend.reply("snapshot", config(8, true));
        assertTrue(ios.isEnabled());
        assertFalse(ios.isChecked());
        ios.getOnPreferenceChangeListener().onPreferenceChange(ios, true);
        Bundle overview = f.backend.find("put").request;
        assertEquals("navigation", overview.getString("group"));
        assertEquals("overview_ios_style", overview.getString("key"));
        assertEquals(8, overview.getLong("revision"));
        Bundle updated = config(9, true);
        updated.getBundle("values").putBoolean("overview_ios_style", true);
        f.backend.reply("put", updated);
        assertTrue(ios.isChecked());
        assertEquals("最近任务隐藏小横条", ios.getTitle().toString());
        assertFalse(hideHome.isChecked());
    }
    @Test public void navigationOpacityHasItsOwnSwitchAndBothValues() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        f.backend.connected();
        Bundle state = config(7, false);
        state.getBundle("values").putBoolean("handle_opacity_enabled", true);
        f.backend.reply("snapshot", state);
        f.page.selectTab(SettingsPresentation.NAVIGATION_APPEARANCE_TAB);
        assertFalse(f.switchAt("appearance_enabled").isChecked());
        assertTrue(f.switchAt("handle_opacity_enabled").isChecked());
        assertTrue(f.switchAt("handle_opacity_animation").isChecked());
        for (String key : java.util.List.of("handle_idle_opacity_percent", "handle_active_opacity_percent",
                "handle_idle_delay_tenths_seconds")) {
            var value = (com.coui.appcompat.preference.COUIPreference) f.host.screen.findPreference(key);
            assertTrue(value.isVisible() && value.isEnabled());
        }
    }

    @Test public void navigationTransitionSwitchAndWidthRowsRespectBothDependencies() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        f.backend.connected();
        Bundle initial = config(7, false);
        initial.getBundle("values").putBoolean("transition_optimizations", true);
        f.backend.reply("snapshot", initial);
        var optimize = (COUISwitchPreference) f.switchAt("transition_optimizations");
        var width = (com.coui.appcompat.preference.COUIPreference) f.host.screen.findPreference("handle_open_width_start");
        var openCurve = (SettingsSimpleJumpPreference) f.host.screen.findPreference(NavigationTransitionMotion.OPEN_CURVE);
        var closeCurve = (SettingsSimpleJumpPreference) f.host.screen.findPreference(NavigationTransitionMotion.CLOSE_CURVE);
        var openStrength = (com.coui.appcompat.preference.COUIPreference) f.host.screen.findPreference(NavigationTransitionMotion.OPEN_STRENGTH);
        var closeStrength = (com.coui.appcompat.preference.COUIPreference) f.host.screen.findPreference(NavigationTransitionMotion.CLOSE_STRENGTH);
        assertTrue(optimize.isVisible());
        assertFalse(optimize.isEnabled());
        assertFalse(width.isVisible());
        assertFalse(openCurve.isVisible());
        assertFalse(closeStrength.isVisible());

        SwitchPreference follow = f.switchAt("enabled");
        follow.getOnPreferenceChangeListener().onPreferenceChange(follow, true);
        Bundle enabled = config(8, true);
        enabled.getBundle("values").putBoolean("transition_optimizations", true);
        enabled.getBundle("values").putInt(NavigationTransitionMotion.OPEN_CURVE, NavigationTransitionMotion.Preset.LINEAR.ordinal());
        f.backend.reply("put", enabled);
        assertTrue(optimize.isEnabled());
        assertTrue(width.isVisible() && width.isEnabled());
        assertTrue(openCurve.isVisible() && openCurve.isEnabled());
        assertEquals("线性", openCurve.getSummary());
        assertEquals("两端慢", closeCurve.getSummary());
        assertTrue(openStrength.isVisible());
        assertFalse(openStrength.isEnabled());
        assertTrue(closeStrength.isVisible() && closeStrength.isEnabled());

        openCurve.getOnPreferenceClickListener().onPreferenceClick(openCurve);
        var dialog = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        int fastStart = NavigationTransitionMotion.Preset.FAST_START.ordinal();
        org.robolectric.Shadows.shadowOf(dialog).clickOnItem(fastStart);
        Bundle request = f.backend.find("put").request;
        assertEquals(NavigationTransitionMotion.OPEN_CURVE, request.getString("key"));
        assertEquals(fastStart, request.getInt("value"));
        assertEquals(8, request.getLong("revision"));
        Bundle saved = config(9, true);
        saved.getBundle("values").putBoolean("transition_optimizations", true);
        saved.getBundle("values").putInt(NavigationTransitionMotion.OPEN_CURVE, fastStart);
        f.backend.reply("put", saved);
        assertEquals("前段快", openCurve.getSummary());
        assertEquals("两端慢", closeCurve.getSummary());
        assertTrue(openStrength.isEnabled());

        optimize.getOnPreferenceChangeListener().onPreferenceChange(optimize, false);
        assertEquals("transition_optimizations", f.backend.find("put").request.getString("key"));
        f.backend.reply("put", config(10, true));
        assertFalse(optimize.isChecked());
        assertFalse(width.isVisible());
        assertFalse(closeCurve.isVisible());
        assertFalse(openStrength.isVisible());
    }

    @Test public void desktopGlassControlsUseTheirOwnPreferences() throws Exception {
        Fixture f = new Fixture("desktop_glass");
        f.page.start();
        f.backend.connected();
        assertEquals(Set.of("desktop_glass"),f.backend.requestedGroups());
        f.backend.reply("snapshot", config(1,false));
        SwitchPreference master = f.switchAt("enabled");
        assertFalse(master.isChecked());
        assertEquals("搜索与页面指示器",master.getTitle());
        assertEquals("跟随 Dock",f.host.screen.findPreference("search_glass_style").getSummary());
        assertNotNull(f.host.screen.findPreference("search_glass_softness"));
        for (String key : new String[]{"folder_glass","open_folder_glass","icon_glass_rim","folder_icon_glass_rim","widget_glass_rim","suggest_glass"}) {
            assertFalse(f.switchAt(key).isChecked());
            assertTrue(f.switchAt(key).isEnabled());
        }
        master.getOnPreferenceChangeListener().onPreferenceChange(master,true);
        Bundle request = f.backend.find("put").request;
        assertEquals("desktop_glass",request.getString("group"));
        assertEquals("enabled",request.getString("key"));
        assertTrue(request.getBoolean("value"));
    }

    @Test public void dockOpensWithCommonControlsAndLinkToAdvanced() throws Exception {
        Fixture f = new Fixture("dock");
        f.page.start();
        f.backend.connected();
        Bundle snapshot = config(7, false);
        snapshot.getBundle("values").putBoolean("dock_gap_custom", true);
        f.backend.reply("snapshot", snapshot);
        assertFalse(f.switchAt("enabled").isChecked());
        var screen=f.host.screen;
        assertNotNull(screen.findPreference("preview_dock"));
        assertEquals("iOS 27",screen.findPreference("dock_preset").getSummary());
        assertTrue(((com.coui.appcompat.preference.COUIPreference)screen.findPreference("dock_gap")).isVisible());
        assertEquals("高级设置",screen.findPreference("open_dock_advanced").getTitle());
        assertNull(screen.findPreference("feature_tabs"));
        assertNull(screen.findPreference("dock_line_color"));
        assertNull(screen.findPreference("dock_gesture"));
    }

    @Test public void dockTabsShowColorsAndConditionalMotionWithoutNavigationEnabled() throws Exception {
        Fixture f = new Fixture(SettingsLayout.DOCK_ADVANCED);
        f.page.start();
        f.backend.connected();
        assertEquals(Set.of("dock"),f.backend.requestedGroups());
        Bundle snapshot = config(7, false);
        snapshot.getBundle("values").putString("dock_line_color", "#235577");
        snapshot.getBundle("values").putInt("dock_lock", 2);
        f.backend.reply("snapshot", snapshot);
        var screen=f.host.screen;
        assertNotNull(screen.findPreference("preview_dock"));
        assertNull(screen.findPreference("enabled"));
        assertNull(screen.findPreference("dock_preset"));
        assertNotNull(screen.findPreference("feature_tabs"));
        f.page.selectTab(1);
        assertEquals("#235577",screen.findPreference("dock_line_color").getSummary());
        assertEquals("默认 #F5FAFF",screen.findPreference("dock_light_color").getSummary());
        f.page.selectTab(2);
        assertTrue(((com.coui.appcompat.preference.COUIPreference)screen.findPreference("dock_lock_y")).isVisible());
        assertFalse(((com.coui.appcompat.preference.COUIPreference)screen.findPreference("dock_lock_scale")).isVisible());
        assertFalse(((com.coui.appcompat.preference.COUIPreference)screen.findPreference("dock_unlock_ms")).isVisible());
        assertTrue(f.switchAt("dock_gesture").isChecked());
        f.page.selectTab(3);
        assertNotNull(screen.findPreference("dock_navigation"));
    }

    @Test public void navigationAppearanceIsEditableIndependentlyAndShowsBothColors() throws Exception {
        Fixture f = new Fixture("navigation");
        f.page.start();
        f.backend.connected();
        Bundle state = config(7, false);
        state.getBundle("values").putBoolean("appearance_enabled", true);
        state.getBundle("values").putString("handle_color_on_light", "#102030");
        f.backend.reply("snapshot", state);
        f.page.selectTab(SettingsPresentation.NAVIGATION_APPEARANCE_TAB);
        assertTrue(f.switchAt("appearance_enabled").isChecked());
        var dark = (com.oplus.settings.widget.preference.SettingsSimpleJumpPreference) f.host.screen.findPreference("handle_color_on_dark");
        var light = (com.oplus.settings.widget.preference.SettingsSimpleJumpPreference) f.host.screen.findPreference("handle_color_on_light");
        assertTrue(dark.isVisible() && dark.isEnabled());
        assertTrue(light.isVisible() && light.isEnabled());
        assertEquals("跟随系统", dark.getSummary());
        assertEquals("#102030", light.getSummary());
        assertTrue(f.host.screen.findPreference("handle_length_percent").isEnabled());
    }
    @Test public void resetConfirmationCannotOverwriteAChangeFromAnotherFrontend()throws Exception{
        Fixture f=new Fixture("battery");f.page.start();f.backend.connected();f.backend.reply("snapshot",config(7,true));
        Preference reset=f.host.screen.findPreference("reset");reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        var dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        f.backend.listener.onChanged();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        f.backend.reply("snapshot",config(8,false));
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        assertTrue(f.backend.pending.isEmpty());assertFalse(f.switchAt("enabled").isChecked());
        assertTrue(f.host.screen.findPreference("status").getSummary().toString().contains("另一页面"));
        reset.getOnPreferenceClickListener().onPreferenceClick(reset);
        dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Bundle request=f.backend.find("reset").request;
        assertEquals("battery",request.getString("group"));assertEquals(8,request.getLong("revision"));
    }
    @Test public void homeAndChildStatusDoNotAdvertiseUnconfirmedEnabledValues()throws Exception{
        Bundle uncertain=config(10,true);uncertain.putString("status","uncertain");uncertain.putBoolean("writable",false);
        Fixture home=new Fixture("home");home.page.start();home.backend.connected();home.backend.replyGroup("cloud",uncertain);
        Preference entry=home.host.screen.findPreference("open_cloud");
        assertEquals("流体云",entry.getTitle().toString());
        assertNull(entry.getSummary());
        assertTrue(home.host.screen.findPreference("status").getSummary().toString().contains("保存状态未确认"));
        Fixture child=new Fixture("cloud_media");child.page.start();child.backend.connected();child.backend.reply("snapshot",uncertain);
        assertNull(child.host.screen.findPreference("parent_status"));
        assertFalse(child.switchAt("keep_paused_music").isEnabled());
        child.backend.listener.onChanged();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        child.backend.reply("snapshot",config(11,true));
        assertTrue(child.switchAt("keep_paused_music").isEnabled());
    }
    @Test
    @Config(qualifiers="en-rUS")
    public void homeLocalizesEntryTitlesWithoutRenamingPreferences() throws Exception {
        Fixture fixture = new Fixture("home");
        fixture.page.start();
        fixture.backend.connected();
        Preference controlCenter = fixture.host.screen.findPreference("open_control_center");
        assertEquals("Control Center", controlCenter.getTitle().toString());
        assertEquals("open_control_center", controlCenter.getKey());
        assertTrue(controlCenter.getOnPreferenceClickListener().onPreferenceClick(controlCenter));
        var intent = Shadows.shadowOf(fixture.host.context).getNextStartedActivity();
        assertEquals("control_center", SettingsRoutes.route(intent.getBundleExtra(":settings:show_fragment_args")));
    }

    @Test public void homeUsesNativeRoutesAndKeepsEntryToggleSeparate() throws Exception {
        Fixture f=new Fixture("home"); f.page.start(); f.backend.connected();
        assertEquals(Set.of("battery","icons","aod","cloud","control_center","dock","desktop_glass","navigation","sim","installer","integration"),f.backend.requestedGroups());
        assertNotNull(f.host.screen.findPreference("open_dock"));
        assertNotNull(f.host.screen.findPreference("open_desktop_glass"));
        assertNotNull(f.host.screen.findPreference("open_control_center"));
        assertNull(f.host.screen.findPreference("open_memory"));
        Preference sim=f.host.screen.findPreference("open_sim");
        assertTrue(sim.getOnPreferenceClickListener().onPreferenceClick(sim));
        var intent=Shadows.shadowOf(f.host.context).getNextStartedActivity();
        assertEquals("com.android.settings.SubSettings",intent.getComponent().getClassName());
        assertEquals("sim",SettingsRoutes.route(intent.getBundleExtra(":settings:show_fragment_args")));
        assertNotNull(f.host.screen.findPreference("integration.show_entry"));
    }
    @Test public void resetOnlyOpensReviewAndDoesNotSendABridgeCommand() throws Exception {
        Fixture f=new Fixture("home"); f.page.start();
        Preference reset=f.host.screen.findPreference("settings_reset");
        assertEquals("恢复全部默认设置", reset.getTitle());
        assertTrue(reset.getOnPreferenceClickListener().onPreferenceClick(reset));
        var intent=Shadows.shadowOf(f.host.context).getNextStartedActivity();
        assertEquals(SettingsRoutes.RESET_ACTION,intent.getAction());
        assertEquals("dev.howard.colorosenhance.SettingsBackupActivity",intent.getComponent().getClassName());
        assertNull(intent.getExtras());
        assertTrue(f.backend.pending.isEmpty());
    }
    @Test public void homeLauncherUsesLocalManagementBridgeAndWaitsForAcknowledgment() throws Exception {
        Fixture f=new Fixture("home"); f.page.start(); f.backend.connected();
        Preference launcher=f.host.screen.findPreference("launcher_visible");
        assertNotNull(launcher); assertFalse(launcher.isEnabled());
        Bundle current=new Bundle(); current.putString("status","ok"); current.putLong("management_revision",0);
        current.putBoolean("launcher_visible",true); current.putBoolean("restarting",false);
        f.backend.reply("management_status",current);
        SwitchPreference toggle=f.switchAt("launcher_visible"); assertTrue(toggle.isEnabled()); assertTrue(toggle.isChecked());
        toggle.getOnPreferenceChangeListener().onPreferenceChange(toggle,false);
        assertFalse(f.backend.find("launcher_visibility").request.getBoolean("visible"));
        assertTrue(toggle.isChecked());
        Bundle saved=new Bundle(current); saved.putLong("management_revision",1); saved.putBoolean("launcher_visible",false);
        f.backend.reply("launcher_visibility",saved); assertFalse(toggle.isChecked());
        assertNotNull(f.host.screen.findPreference("restart_scopes"));
        assertTrue(f.host.screen.findPreference("restart_scopes").isEnabled());
        assertFalse(f.backend.pending.stream().anyMatch(p->"restart_scopes".equals(p.request.getString("op"))));
    }
    @Test public void aboutLinksWorkWithoutFrameworkConnectionAndDelegateNetworkToModule() throws Exception {
        Fixture f=new Fixture("home");f.page.start();
        Preference check=f.host.screen.findPreference("check_updates");
        assertNotNull(check);assertTrue(check.isEnabled());
        check.getOnPreferenceClickListener().onPreferenceClick(check);
        var intent=Shadows.shadowOf(f.host.context).getNextStartedActivity();
        assertEquals(dev.howard.colorosenhance.BuildConfig.PUBLIC_APPLICATION_ID,intent.getComponent().getPackageName());
        assertEquals("dev.howard.colorosenhance.updates.UpdateActivity",intent.getComponent().getClassName());
        Preference repository=f.host.screen.findPreference("github_repository");
        repository.getOnPreferenceClickListener().onPreferenceClick(repository);
        intent=Shadows.shadowOf(f.host.context).getNextStartedActivity();
        assertEquals(android.content.Intent.ACTION_VIEW,intent.getAction());
        assertEquals(dev.howard.colorosenhance.updates.ReleaseInfo.SOURCE_URL,intent.getDataString());
        assertTrue(intent.hasCategory(android.content.Intent.CATEGORY_BROWSABLE));
        assertTrue(f.backend.pending.isEmpty());
    }
    @Test public void managementReadFailureHasRetryFeedbackAndRecoveryClearsIt() throws Exception {
        Fixture f=new Fixture("home"); f.page.start(); f.backend.connected();
        for(String group:List.of("battery","aod","cloud","sim","installer","integration")) f.backend.replyGroup(group,config(7,true));
        Bundle failure=new Bundle(); failure.putString("status","timeout"); f.backend.reply("management_status",failure);
        assertTrue(f.host.screen.findPreference("status").getSummary().toString().contains("超时"));
        assertFalse(f.host.screen.findPreference("restart_scopes").isEnabled());
        assertFalse(f.host.screen.findPreference("restart_scopes").getSummary().toString().contains("正在读取"));
        f.backend.listener.onChanged(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Bundle ready=new Bundle(); ready.putString("status","ok"); ready.putLong("management_revision",2);
        ready.putBoolean("launcher_visible",false); ready.putBoolean("restarting",false); f.backend.reply("management_status",ready);
        assertEquals("设置与独立应用同步",f.host.screen.findPreference("status").getSummary().toString());
        assertTrue(f.host.screen.findPreference("launcher_visible").isEnabled());
    }
    @Test public void nativeRestartRequiresDialogConfirmationAndStaysDisabledWhileRunning() throws Exception {
        Fixture f=new Fixture("home"); f.page.start(); f.backend.connected();
        Bundle state=new Bundle(); state.putString("status","ok"); state.putLong("management_revision",1);
        state.putBoolean("launcher_visible",true); state.putBoolean("restarting",false); f.backend.reply("management_status",state);
        Preference restart=f.host.screen.findPreference("restart_scopes");
        assertTrue(restart.getSummary().toString().contains("系统桌面"));
        restart.getOnPreferenceClickListener().onPreferenceClick(restart);
        assertFalse(f.backend.pending.stream().anyMatch(p->"restart_scopes".equals(p.request.getString("op"))));
        var dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
        assertFalse(f.backend.pending.stream().anyMatch(p->"restart_scopes".equals(p.request.getString("op"))));
        restart.getOnPreferenceClickListener().onPreferenceClick(restart);
        dialog=(android.app.AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        assertTrue(f.backend.find("restart_scopes").request.getBoolean("confirmed"));
        state.putLong("management_revision",2); state.putBoolean("restarting",true); state.putString("status","accepted");
        f.backend.reply("restart_scopes",state); assertFalse(restart.isEnabled());
    }
    @Test public void homeClearsResolvedReadErrorsAfterObserverRefreshWithoutManualRetry() throws Exception {
        Fixture f=new Fixture("home"); f.page.start(); f.backend.connected();
        Bundle unavailable=new Bundle(); unavailable.putString("status","unavailable");
        for(String group:List.of("battery","aod","cloud","sim","installer","integration")) f.backend.replyGroup(group,unavailable);
        Preference status=f.host.screen.findPreference("status");
        assertTrue(status.getSummary().toString().contains("不可用"));
        assertFalse(f.switchAt("integration.show_entry").isEnabled());
        f.backend.listener.onChanged(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        for(String group:List.of("battery","aod","cloud","sim","installer")) f.backend.replyGroup(group,config(7,true));
        assertTrue("An unresolved integration read must remain visible",status.getSummary().toString().contains("不可用"));
        f.backend.replyGroup("integration",config(7,true));
        assertEquals("设置与独立应用同步",status.getSummary().toString());
        assertTrue(f.switchAt("integration.show_entry").isEnabled());
        assertNull(f.host.screen.findPreference("open_battery").getSummary());
    }
    @Test public void staleSuccessfulSnapshotCannotClearAnUnresolvedReadWarning() throws Exception {
        Fixture f=new Fixture("battery"); f.page.start(); f.backend.connected();
        Bundle uncertain=config(10,false); uncertain.putString("status","uncertain"); uncertain.putBoolean("writable",false);
        f.backend.reply("snapshot",uncertain);
        String warning=f.host.screen.findPreference("status").getSummary().toString();
        assertTrue(warning.contains("未确认"));
        f.backend.listener.onChanged(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        f.backend.reply("snapshot",config(9,true));
        assertEquals(warning,f.host.screen.findPreference("status").getSummary().toString());
        assertFalse(f.switchAt("enabled").isEnabled());
        f.backend.listener.onChanged(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        f.backend.reply("snapshot",config(11,true));
        assertEquals("设置与独立应用同步",f.host.screen.findPreference("status").getSummary().toString());
        assertTrue(f.switchAt("enabled").isEnabled());
    }
    @Test public void successfulObserverReadsPreserveUnconfirmedAndConflictWriteNotices() throws Exception {
        for(String status:List.of("uncertain","conflict","timeout")) {
            Fixture f=new Fixture("battery"); f.page.start(); f.backend.connected(); f.backend.reply("snapshot",config(7,false));
            SwitchPreference master=f.switchAt("enabled"); master.getOnPreferenceChangeListener().onPreferenceChange(master,true);
            Bundle result=config(8,false); result.putString("status",status); result.putBoolean("writable",false);
            f.backend.reply("put",result);
            String warning=f.host.screen.findPreference("status").getSummary().toString();
            assertFalse(warning.isEmpty());
            f.backend.listener.onChanged(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            f.backend.reply("snapshot",config(9,true));
            assertTrue(master.isChecked()); assertTrue(master.isEnabled());
            assertEquals("Observer reads must not dismiss a write outcome",warning,f.host.screen.findPreference("status").getSummary().toString());
            f.page.stop();
        }
    }
    @Test public void simStatusKeepsToggleOffUntilControllerConfirmsAndStopsRefreshLoop() throws Exception {
        Fixture f=new Fixture("sim"); f.page.start(); f.backend.connected();
        f.backend.replyGroup("sim", config(1, true));
        assertTrue(f.switchAt("enabled").isChecked());
        assertNotNull(f.host.screen.findPreference("slot0.status"));
        assertNotNull(f.host.screen.findPreference("slot1.status"));
        assertNull(f.host.screen.findPreference("open_sim_slots"));
        assertEquals("配置 PIN", f.host.screen.findPreference("slot0.save").getTitle());
        assertTrue(f.backend.find("sim_status").request.getBoolean("refresh"));
        Bundle status=new Bundle(); status.putString("status","ok");
        Bundle slot=new Bundle(); slot.putBoolean("can_toggle",true); slot.putBoolean("can_clear",true); slot.putString("summary","已保存");
        status.putBundle("slot0",slot); status.putBundle("slot1",new Bundle(slot));
        f.backend.reply("sim_status",status);
        assertEquals("修改 PIN", f.host.screen.findPreference("slot0.save").getTitle());
        SwitchPreference toggle=f.switchAt("slot0.enabled"); assertTrue(toggle.isEnabled());
        assertFalse(toggle.getOnPreferenceChangeListener().onPreferenceChange(toggle,true)); assertFalse(toggle.isChecked());
        assertTrue("A fast operation on slot 1 must not dim slot 2",f.switchAt("slot1.enabled").isEnabled());
        Bundle accepted=new Bundle(status); accepted.putString("status","accepted"); slot.putBoolean("busy",true); accepted.putBundle("slot0",slot);
        f.backend.reply("sim_toggle",accepted); assertFalse(toggle.isChecked()); assertFalse(toggle.isEnabled());
        f.backend.listener.onChanged(); Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertFalse(f.backend.find("sim_status").request.getBoolean("refresh"));
    }
    @Test public void bridgeLocaleRefreshesNativeRowsOnceAndFallsBackWithoutWritingSettings() throws Exception {
        Fixture f = new Fixture("battery", true);
        f.page.start();
        f.backend.connected();
        Bundle state = config(7, true);
        state.putString("settings_style", "miuix");
        state.putString(dev.howard.colorosenhance.AppLanguage.KEY, "en");
        try {
            f.backend.reply("snapshot", state);
            assertEquals("Connection status", f.host.screen.findPreference("status").getTitle());
            assertTrue(f.switchAt("enabled").isChecked());
            var englishScreen = f.host.screen;
            f.backend.listener.onChanged();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            f.backend.reply("snapshot", state);
            assertSame(englishScreen, f.host.screen);
            assertTrue(f.backend.pending.isEmpty());

            f.backend.listener.onChanged();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            state.putString(dev.howard.colorosenhance.AppLanguage.KEY, "invalid,zh-Hans");
            f.backend.reply("snapshot", state);
            assertEquals("连接状态", f.host.screen.findPreference("status").getTitle());
            assertTrue(f.switchAt("enabled").isChecked());
            assertTrue(f.backend.pending.isEmpty());
        } finally {
            f.page.stop();
            dev.howard.colorosenhance.LocalizedText.useBridgeLanguage(dev.howard.colorosenhance.AppLanguage.SYSTEM_DEFAULT);
        }
    }

    @Test @Config(qualifiers = "en-rUS")
    public void expandedCardDescriptionsReachNativeRowsAndEmbeddedInformation() throws Exception {
        Fixture f = new Fixture("cloud_cards");
        f.page.start();
        f.backend.connected();
        f.backend.reply("snapshot", config(7, true));
        try {
            String key = dev.lsposed.fluidcloud.CardSpacing.HORIZONTAL;
            String expected = "Adjust the space at either side of the card content. The template determines how far it can be reduced."
                    + " Positive values increase it, negative values reduce it, and 0 dp restores the system default.";
            assertTrue(f.host.screen.findPreference(key).getSummary().toString().startsWith(expected));
            List<EmbeddedSettingsContent.Group> groups = org.robolectric.util.ReflectionHelpers
                    .callInstanceMethod(f.page, "embeddedGroups");
            var row = groups.stream().flatMap(group -> group.getRows().stream())
                    .filter(item -> item.getKey().equals(key)).findFirst().orElseThrow();
            assertEquals("Horizontal content padding", row.getTitle());
            assertEquals(expected, row.getTip());
        } finally {
            f.page.stop();
        }
    }

    static Bundle config(long revision,boolean enabled) {
        Bundle b=new Bundle(); b.putString("status","ok"); b.putLong("revision",revision); b.putBoolean("writable",true);
        Bundle values=new Bundle(); values.putBoolean("enabled",enabled); b.putBundle("values",values); return b;
    }
    static class Fixture {
        final Host host; final List<FakeBackend> backends=new ArrayList<>();
        FakeBackend backend; final NativeSettingsPage page;
        Fixture(String route) throws Exception { this(route, false); }
        Fixture(String route, boolean external) throws Exception {
            host = external ? new Host() {
                @Override public android.content.Context getContext() {
                    return new android.content.ContextWrapper(context) {
                        @Override public String getPackageName() { return "com.android.settings"; }
                        @Override public android.content.Context createPackageContext(String pkg, int flags) {
                            return context;
                        }
                    };
                }
            } : new Host();
            page=new NativeSettingsPage(host,new HostReflection(getClass().getClassLoader(),(context,name)->context.getResources().getIdentifier("preference","layout","android")),route,(context,listener)-> {
                backend=new FakeBackend(listener); backends.add(backend); return backend;
            }); page.create();
        }
        SwitchPreference switchAt(String key) { return (SwitchPreference)host.screen.findPreference(key); }
    }
    public static class Host extends SettingsEntranceTest.Host {
        PreferenceScreen screen;
        public PreferenceManager getPreferenceManager() { return context.getPreferenceManager(); }
        public void setPreferenceScreen(PreferenceScreen value) { screen=value; }
        @Override public PreferenceScreen getPreferenceScreen() { return screen; }
    }
    record Pending(Bundle request,Consumer<Bundle> reply) { }
    static class FakeBackend implements NativeSettingsPage.Backend {
        final SettingsBridgeClient.Listener listener; final List<Pending> pending=new ArrayList<>();
        boolean connected,closed;
        FakeBackend(SettingsBridgeClient.Listener listener) { this.listener=listener; }
        public void connect() { }
        public void close() { closed=true; connected=false; }
        public boolean isConnected() { return connected; }
        void connected() { connected=true; listener.onConnectionChanged(true); }
        public void request(Bundle request,Consumer<Bundle> reply) { pending.add(new Pending(new Bundle(request),reply)); }
        Pending find(String op) { return pending.stream().filter(p->op.equals(p.request.getString("op"))).findFirst().orElseThrow(); }
        void reply(String op,Bundle result) { Pending p=find(op); pending.remove(p); p.reply.accept(result); }
        void replyGroup(String group,Bundle result) { Pending p=pending.stream().filter(item->"snapshot".equals(item.request.getString("op")) && group.equals(item.request.getString("group"))).findFirst().orElseThrow(); pending.remove(p); p.reply.accept(result); }
        Set<String> requestedGroups() { Set<String> groups=new HashSet<>(); for(Pending p:pending) if("snapshot".equals(p.request.getString("op"))) groups.add(p.request.getString("group")); return groups; }
    }
}
