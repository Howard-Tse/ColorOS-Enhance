package dev.howard.colorosenhance;

import static org.junit.Assert.*;
import dev.lsposed.fluidcloud.MediaWaveBands;
import dev.lsposed.fluidcloud.MediaWaveOptions;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class SettingsUiControllerTest {
    @Test public void disconnectedStateIsReadOnlyAndDoesNotInventConfiguration(){
        var f=new Fixture();f.source=null;
        var state=f.ui.state("battery");
        assertEquals(-1,state.revision());assertFalse(state.writable());assertTrue(state.values().isEmpty());
        assertEquals("unavailable",f.ui.toggle("battery","enabled",true));
    }
    @Test public void readsAndInvalidCommandsNeverPersistDefaultsOrNotifyObservers(){
        var f=new Fixture();var state=f.ui.state("battery");
        assertTrue(state.writable());assertTrue(state.values().isEmpty());
        assertEquals("invalid",f.ui.toggle("battery","not_a_setting",true));
        assertEquals("invalid",f.ui.put("battery","weight","700",state.revision()));
        assertEquals(0,f.store("battery").writes);assertEquals(0,f.notifications);
        assertEquals(-1,f.ui.state("unknown").revision());
    }
    @Test public void acknowledgedMasterTogglePublishesNewImmutableConfirmedState(){
        var f=new Fixture();var before=f.ui.state("battery");
        assertEquals("ok",f.ui.toggle("battery","enabled",true));
        var after=f.ui.state("battery");
        assertFalse(before.values().containsKey("enabled"));assertEquals(true,after.values().get("enabled"));
        assertTrue(after.revision()>before.revision());assertEquals(1,f.store("battery").writes);
        assertEquals(1,f.notifications);
        try{after.values().put("enabled",false);fail("Snapshots must not be editable by a renderer");}
        catch(UnsupportedOperationException expected){ }
    }
    @Test public void adjustableValuesUseCatalogBoundsAndStepsBeforeAnyWrite(){
        var f=new Fixture();f.store("battery").values.put("weight_enabled",true);
        var item=item("battery","weight_enabled");long revision=f.ui.state("battery").revision();
        for(int value:new int[]{99,1001,575})assertEquals("invalid",f.ui.number("battery",item,value,revision));
        assertEquals(0,f.store("battery").writes);
        assertEquals("ok",f.ui.number("battery",item,700,revision));
        assertEquals(700,f.ui.state("battery").values().get("weight"));
    }
    @Test public void batteryInsideTextSettingCanBeToggledAndDefaultsToVisible() {
        var f = new Fixture();
        String key = com.howard.batterypercentweight.PreferenceKeys.HIDE_INSIDE_TEXT;
        assertFalse(item("battery", key).checked(f.ui.state("battery").values()));
        assertFalse(SettingsCatalog.controlEnabled("battery", key, f.ui.state("battery").values()));
        assertEquals("invalid", f.ui.toggle("battery", key, true));
        assertEquals("invalid", f.ui.put("battery", key, true, f.ui.state("battery").revision()));
        assertEquals(0, f.store("battery").writes);
        assertEquals("ok", f.ui.toggle("battery", "enabled", true));
        assertTrue(SettingsCatalog.controlEnabled("battery", key, f.ui.state("battery").values()));
        assertEquals("ok", f.ui.toggle("battery", key, true));
        assertEquals(true, f.ui.state("battery").values().get(key));
        assertEquals("ok", f.ui.toggle("battery", "enabled", false));
        assertFalse(SettingsCatalog.controlEnabled("battery", key, f.ui.state("battery").values()));
        assertEquals("invalid", f.ui.toggle("battery", key, false));
        assertTrue(item("battery", key).checked(f.ui.state("battery").values()));
        assertEquals("ok", f.ui.toggle("battery", "enabled", true));
        assertTrue(item("battery", key).checked(f.ui.state("battery").values()));
        assertEquals("ok", f.ui.toggle("battery", key, false));
        assertEquals(false, f.ui.state("battery").values().get(key));
    }
    @Test public void bothWideCapsuleModesPersistThroughTheSettingsChoice() {
        var f = new Fixture();
        var cloud = f.store("cloud");
        cloud.values.putAll(Map.of("enabled", true, dev.lsposed.fluidcloud.CapsuleMarqueeOptions.ENABLED, true));
        String key = dev.lsposed.fluidcloud.CapsuleMarqueeOptions.MODE;
        for (int mode = 1; mode <= 2; mode++) {
            assertEquals("ok", f.ui.put("cloud", key, mode, f.ui.state("cloud").revision()));
            assertEquals(mode, item("cloud", key).selectedOption(f.ui.state("cloud").values()));
        }
    }
    @Test public void aDisabledParameterCannotBeSavedBySliderOrGenericCommit(){
        var f=new Fixture();long revision=f.ui.state("battery").revision();
        assertEquals("invalid",f.ui.number("battery",item("battery","weight_enabled"),700,revision));
        assertEquals("invalid",f.ui.put("battery","weight",700,revision));
        assertEquals(0,f.store("battery").writes);
    }
    @Test public void statusBarAppearanceValuesFromTheDeviceCatalogCanBeSaved(){
        var f = new Fixture();
        var appearanceItems = dev.howard.colorosenhance.icons.StatusIconCatalog.appearanceItems();
        var weight = appearanceItems.stream().filter(item -> item.key().equals("clock_weight")).findFirst().orElseThrow();
        assertEquals("invalid", f.ui.number("icons", weight, 650, f.ui.state("icons").revision()));
        assertEquals("ok", f.ui.toggle("icons", "enabled", true));
        for (var item : appearanceItems) {
            int value = item.valueDefault() + item.step();
            assertEquals(item.key(), "ok", f.ui.number("icons", item, value, f.ui.state("icons").revision()));
            assertEquals(value, f.ui.state("icons").values().get(item.valueKey()));
        }
    }
    @Test public void numericMetadataCannotBeUsedToWriteAnotherGroup(){
        var f=new Fixture();var item=item("battery","weight_enabled");
        assertEquals("invalid",f.ui.number("aod",item,700,f.ui.state("aod").revision()));
        assertEquals("invalid",f.ui.number("battery",null,700,f.ui.state("battery").revision()));
        assertEquals(0,f.store("aod").writes);assertEquals(0,f.store("battery").writes);
    }
    @Test public void externalChangeInvalidatesACompletedSliderGesture(){
        var f=new Fixture();f.store("battery").values.putAll(Map.of("weight_enabled",true,"weight",570));
        long dragRevision=f.ui.state("battery").revision();
        f.store("battery").values.put("weight",400);f.coordinator.refresh();
        assertEquals("conflict",f.ui.number("battery",item("battery","weight_enabled"),700,dragRevision));
        assertEquals(400,f.ui.state("battery").values().get("weight"));assertEquals(0,f.store("battery").writes);
    }
    @Test public void unreadableSessionRetainsConfirmedValuesButRejectsFurtherInput(){
        var f=new Fixture();f.store("battery").values.putAll(Map.of("weight_enabled",true,"weight",570));
        long revision=f.ui.state("battery").revision();f.store("battery").unreadable=true;f.coordinator.refresh();
        var state=f.ui.state("battery");assertFalse(state.writable());assertEquals(570,state.values().get("weight"));
        assertEquals("uncertain",f.ui.number("battery",item("battery","weight_enabled"),700,revision));
        assertEquals("uncertain",f.ui.toggle("battery","enabled",true));assertEquals(0,f.store("battery").writes);
    }
    @Test public void failedSaveRestoresConfirmedValueWithoutARecursiveWrite(){
        var f=new Fixture();f.ui.state("battery");
        f.store("battery").outcomes.add(false);f.store("battery").outcomes.add(true);
        assertEquals("failed",f.ui.toggle("battery","enabled",true));
        assertFalse(f.ui.state("battery").values().containsKey("enabled"));
        assertTrue(f.ui.state("battery").writable());assertEquals(2,f.store("battery").writes);
    }
    @Test public void anUnconfirmedRollbackStopsAllSubsequentWrites(){
        var f=new Fixture();f.ui.state("battery");
        f.store("battery").outcomes.add(false);f.store("battery").outcomes.add(false);
        assertEquals("uncertain",f.ui.toggle("battery","enabled",true));
        assertFalse(f.ui.state("battery").writable());
        assertEquals("uncertain",f.ui.toggle("battery","enabled",true));assertEquals(2,f.store("battery").writes);
    }
    @Test public void dynamicShadeOnlyKeysAreValidatedAndRequireTheIconMaster(){
        var f=new Fixture();
        assertEquals("invalid",f.ui.toggle("icons","shade_only.vendor.slot",true));
        assertEquals("ok",f.ui.toggle("icons","enabled",true));
        assertEquals("ok",f.ui.toggle("icons","shade_only.vendor.slot",true));
        assertEquals(true,f.ui.state("icons").values().get("shade_only.vendor.slot"));
        assertEquals("invalid",f.ui.toggle("icons","shade_only.",true));
        assertEquals(2,f.store("icons").writes);
    }
    @Test public void presetsAndIndividualVisibilityChangesKeepOtherIconSettings() {
        var f=new Fixture();
        assertEquals("ok",f.ui.toggle("icons","enabled",true));
        assertEquals("ok",f.ui.toggle("icons","shade_only.clock",true));
        assertEquals("ok",f.ui.toggle("icons","shade_only.battery",true));
        assertEquals("ok",f.ui.applyIconPreset(f.ui.state("icons").revision()));
        var applied=f.ui.state("icons");
        assertEquals(true,applied.values().get("shade_only.clock"));
        assertEquals(true,applied.values().get("shade_only.battery"));
        var styles=dev.howard.colorosenhance.icons.IconStyles.from(applied.values());
        assertEquals("ok",f.ui.toggle("icons","shade_only.battery",false));
        var updated=f.ui.state("icons");
        assertEquals(styles,dev.howard.colorosenhance.icons.IconStyles.from(updated.values()));
        assertEquals("ok",f.ui.put("icons",dev.howard.colorosenhance.icons.IconStyles.KEY,
                styles.preset(false).encode(),updated.revision()));
        assertEquals(true,f.ui.state("icons").values().get("shade_only.clock"));
        assertEquals(false,f.ui.state("icons").values().get("shade_only.battery"));
    }
    @Test public void bluetoothRuleRequiresEnabledIconsButOrderCanBePreparedBeforeEnabling(){
        var f=new Fixture();long revision=f.ui.state("icons").revision();
        assertEquals("invalid",f.ui.put("icons","bluetooth_mode",2,revision));
        assertEquals("ok",f.ui.put("icons","order_layout","v1|volume,clock|battery",revision));
        assertEquals("ok",f.ui.toggle("icons","enabled",true));
        assertEquals("ok",f.ui.put("icons","bluetooth_mode",2,f.ui.state("icons").revision()));
        assertEquals(2,f.ui.state("icons").values().get("bluetooth_mode"));
    }
    @Test public void hiddenOrUnavailableCloudControlsCannotCommitFromLateCallbacks(){
        var f=new Fixture();f.store("cloud").values.putAll(Map.of("enabled",true,"unbind_status_bar",true,"fullscreen",true));
        f.ui.state("cloud");
        assertEquals("invalid",f.ui.toggle("cloud","fullscreen_animation",true));
        assertEquals("invalid",f.ui.toggle("cloud","shade_collapse_on_open",true));
        assertEquals(0,f.store("cloud").writes);
        assertEquals("ok",f.ui.toggle("cloud","fullscreen",false));
        assertEquals("ok",f.ui.toggle("cloud","fullscreen_animation",true));
    }
    @Test public void disabledRealtimeWaveKeepsSavedNumbersButRejectsParameterChanges(){
        var f=new Fixture();f.store("cloud").values.putAll(Map.of("enabled",true,"wave_interval_ms",40));
        var parameter=item("cloud","wave_interval_ms");long revision=f.ui.state("cloud").revision();
        assertEquals("invalid",f.ui.number("cloud",parameter,120,revision));
        assertEquals(40,f.ui.state("cloud").values().get("wave_interval_ms"));
        assertEquals("ok",f.ui.toggle("cloud","realtime_media_wave",true));
        assertEquals("ok",f.ui.number("cloud",parameter,120,f.ui.state("cloud").revision()));
        assertEquals(120,f.ui.state("cloud").values().get("wave_interval_ms"));
    }

    @Test public void bandEditsAreValidatedAndRestoreOnlyTheBandsInOneWrite() {
        var f = new Fixture();
        var store = f.store("cloud");
        store.values.putAll(Map.of("enabled", true, "realtime_media_wave", true, "wave_interval_ms", 20));
        long original = f.ui.state("cloud").revision();
        assertEquals("invalid", f.ui.put("cloud", MediaWaveBands.KEY, "40,125,125,800,2000,5000,16000", original));
        assertEquals(0, store.writes);
        assertEquals("ok", f.ui.put("cloud", MediaWaveBands.KEY, "30, 100, 300, 800, 2500, 6000, 18000", original));
        assertEquals("30,100,300,800,2500,6000,18000", f.ui.state("cloud").values().get(MediaWaveBands.KEY));
        assertEquals("ok", f.ui.put("cloud", MediaWaveBands.KEY, MediaWaveBands.DEFAULTS.encode(), f.ui.state("cloud").revision()));
        assertEquals(20, store.values.get("wave_interval_ms"));
        assertEquals(MediaWaveBands.DEFAULTS, MediaWaveBands.from(store.values));
        assertEquals(2, store.writes);
    }

    @Test public void waveResetIsRevisionedAndClearsOnlyTuningParameters() {
        var f = new Fixture();
        var store = f.store("cloud");
        var unrelated = Map.<String,Object>of("enabled", true, "realtime_media_wave", true, "hide_capsule_arrows", true);
        store.values.putAll(unrelated);
        store.values.putAll(Map.of(MediaWaveBands.KEY, "30,100,300,800,2500,6000,18000", "wave_interval_ms", 1000,
                "wave_sensitivity", 500, "wave_attack_ms", 1000, "wave_release_ms", 2000, "wave_hold_paused", true,
                "wave_mix_compatibility", true, "wave_bluetooth_delay_ms", 240,
                "wave_wired_delay_ms", 35, "wave_speaker_delay_ms", 15));
        store.values.put(MediaWaveBands.keyFor(36), MediaWaveBands.DEFAULTS.expandedTo(36).encode());
        store.values.put(MediaWaveOptions.REST_ON_FAILURE_KEY, false);
        store.values.put(MediaWaveOptions.REACTIVITY_KEY, 180);
        long stale = f.ui.state("cloud").revision();
        assertEquals("ok", f.ui.toggle("cloud", "hide_capsule_arrows", false));
        assertEquals("conflict", f.ui.resetWave(stale));
        assertEquals(1000, store.values.get("wave_interval_ms"));
        assertEquals("ok", f.ui.resetWave(f.ui.state("cloud").revision()));
        assertEquals(Map.of("enabled", true, "realtime_media_wave", true, "hide_capsule_arrows", false), store.values);
        assertEquals(2, store.writes);
    }

    @Test public void savingAndSwitchingColumnCountsKeepsSeparateFrequencyEdits() {
        var f = new Fixture();
        String six = "40,200,315,800,2000,5000,16000";
        var eight = MediaWaveBands.parse("40,100,200,315,800,2000,5000,10000,16000");
        String eightKey = MediaWaveBands.keyFor(8);
        f.store("cloud").values.putAll(Map.of("enabled", true, "realtime_media_wave", true, MediaWaveBands.KEY, six));
        var count = SettingsCatalog.find("cloud").items().stream().filter(item -> item.key().equals("wave_bar_count"))
                .findFirst().orElseThrow();
        long sixRevision = f.ui.state("cloud").revision();
        assertEquals("invalid", f.ui.put("cloud", eightKey, eight.encode(), sixRevision));
        assertEquals("ok", f.ui.number("cloud", count, 8, sixRevision));
        long eightRevision = f.ui.state("cloud").revision();
        assertEquals("invalid", f.ui.put("cloud", eightKey, six, eightRevision));
        assertEquals("ok", f.ui.put("cloud", eightKey, eight.encode(), eightRevision));
        assertEquals(eight, MediaWaveBands.from(f.ui.state("cloud").values()));
        assertEquals("ok", f.ui.number("cloud", count, 6, f.ui.state("cloud").revision()));
        assertEquals(six, MediaWaveBands.from(f.ui.state("cloud").values()).encode());
        assertEquals("ok", f.ui.number("cloud", count, 8, f.ui.state("cloud").revision()));
        assertEquals(eight, MediaWaveBands.from(f.ui.state("cloud").values()));
    }

    @Test public void bridgeWritesAndResetsCannotChangeWaveTuningWhileDisabled() {
        var f = new Fixture();
        var store = f.store("cloud");
        store.values.putAll(Map.of("enabled", true, "wave_interval_ms", 20));
        long revision = f.ui.state("cloud").revision();
        assertEquals("invalid", f.coordinator.write("cloud", MediaWaveBands.KEY, MediaWaveBands.DEFAULTS.encode(), revision).status());
        assertEquals("invalid", f.coordinator.resetWave(revision).status());
        assertEquals(0, store.writes);
        assertEquals(20, store.values.get("wave_interval_ms"));
    }
    @Test public void resetIsRevisionedAndLimitedToOneFeatureGroup(){
        var f=new Fixture();f.store("battery").values.putAll(Map.of("enabled",true,"weight",700));
        f.store("aod").values.put("hide_date",true);
        assertEquals("ok",f.ui.reset("battery",f.ui.state("battery").revision()));
        assertTrue(f.ui.state("battery").values().isEmpty());assertEquals(true,f.ui.state("aod").values().get("hide_date"));
        assertEquals("invalid",f.ui.reset("sim",f.ui.state("sim").revision()));
        assertEquals(0,f.store("sim").writes);assertEquals(0,f.store("aod").writes);
    }
    @Test public void adbConfirmationDefaultsOffAndCanBeToggledWithoutSelectingAnInstaller(){
        var f = new Fixture();
        String key = "skip_adb_confirmation";
        var option = item("installer", key);
        assertFalse(option.checked(f.ui.state("installer").values()));
        assertFalse(SettingsCoordinator.validValue("installer", key, "true"));
        assertEquals("ok", f.ui.toggle("installer", key, true));
        var enabled = f.ui.state("installer");
        assertEquals(Map.of(key, true), enabled.values());
        assertEquals("ok", f.ui.reset("installer", enabled.revision()));
        assertFalse(option.checked(f.ui.state("installer").values()));
    }
    @Test public void installerResetClearsSelectionEvenAfterEnablingAgain(){
        var f=new Fixture();var initial=f.ui.state("installer");assertTrue(initial.values().isEmpty());
        assertEquals("ok",f.ui.put("installer","target_package","com.example.installer",initial.revision()));
        assertEquals("com.example.installer",f.ui.state("installer").values().get("target_package"));
        assertEquals("ok",f.ui.reset("installer",f.ui.state("installer").revision()));
        assertEquals("ok",f.ui.toggle("installer","enabled",true));
        assertEquals(Map.of("enabled",true),f.ui.state("installer").values());
    }

    static SettingsCatalog.Item item(String group,String key){
        return SettingsCatalog.find(group).items().stream().filter(item->item.key().equals(key)).findFirst().orElseThrow();
    }
    static final class Fixture {
        Source source=new Source();int notifications;
        final SettingsCoordinator coordinator=new SettingsCoordinator(()->source,()->notifications++);
        final SettingsUiController ui=new SettingsUiController(coordinator);
        Store store(String group){return source.store(group);}
        void reconnect(){source=new Source();}
    }
    static final class Source implements SettingsCoordinator.Source {
        final Map<String,Store> stores=new HashMap<>();
        public Object identity(){return this;}
        public PreferenceSession.Store open(String group){return store(group);}
        Store store(String group){return stores.computeIfAbsent(group,key->new Store());}
    }
    static final class Store implements PreferenceSession.Store {
        final Map<String,Object> values=new HashMap<>();final ArrayDeque<Boolean> outcomes=new ArrayDeque<>();
        int writes;boolean unreadable;
        public Map<String,?> read(){if(unreadable)throw new IllegalStateException("store unavailable");return new HashMap<>(values);}
        public boolean replace(Map<String,Object> next){writes++;values.clear();values.putAll(next);return outcomes.isEmpty()||outcomes.removeFirst();}
    }
}
