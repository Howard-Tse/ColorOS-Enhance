package dev.howard.colorosenhance;

import static dev.howard.colorosenhance.notifications.NotificationFolders.*;
import static dev.howard.colorosenhance.notifications.NotificationCloudRules.Original.*;
import static org.junit.Assert.*;

import android.app.Application;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36,application=Application.class)
public class NotificationFoldersTest {
    @Test public void styleRoundTripAndOlderDataRetainGesturesAndOffsets() throws Exception {
        var s=new Sidebar(false,true,true,32,true,new Placement(-6,32),new Placement(42,-8),Style.LIQUID,Sidebar.DEFAULT_ROWS);
        var data=new NotificationFolders(true,List.of(BUILTIN),NONE,s);
        assertEquals(data,parse(data.encode()));
        var old=new org.json.JSONObject(data.encode());
        old.getJSONObject("sidebar").remove("style");
        assertEquals(new Sidebar(false,true,true,32,true,s.portrait(),s.landscape()),parse(old.toString()).sidebar());
        assertFalse(parse(old.toString()).sidebar().liquid());
        old.getJSONObject("sidebar").put("style","invalid");
        assertNull(parse(old.toString()));
    }
    @Test public void legacyDataAndBackupRetainIndependentSidebarSettings() throws Exception {
        var options=new Sidebar(false,true,true,48,true);
        var data=new NotificationFolders(true,List.of(BUILTIN),NONE,options);
        assertEquals(data,NotificationFolders.parse(data.encode()));
        assertEquals(options,dev.howard.colorosenhance.notifications.NotificationFolderSamples.overlay(
                data,dev.howard.colorosenhance.notifications.NotificationFolderSamples.Mode.RAIL).sidebar());
        var json=new org.json.JSONObject(data.encode());
        json.getJSONObject("sidebar").put("widthDp",49);
        assertNull(NotificationFolders.parse(json.toString()));
        json.getJSONObject("sidebar").put("widthDp",12).put("live","true");
        assertNull(NotificationFolders.parse(json.toString()));
        json.remove("sidebar");
        assertEquals(new Sidebar(true,false,false,24,false),NotificationFolders.parse(json.toString()).sidebar());
        assertThrows(IllegalArgumentException.class,()->new Sidebar(true,false,true,11,false));
    }

    private static Rule condition(Field field, String... args) {
        return new Rule(field,Op.EQUALS,false,List.of(args),List.of());
    }
    private static Rule group(Field field, Rule... nodes) {
        return new Rule(field,Op.EQUALS,false,List.of(),List.of(nodes));
    }
    private static Folder folder(String id,Rule rule) {
        return new Folder(id,"物流","包",true,Summary.COUNT,rule);
    }
    private static final Facts PARCEL = field -> switch (field) {
        case TITLE -> "订单更新";
        case TEXT -> "已到站，取件码 123";
        case APP -> "example.shop";
        case TIME -> "00:12";
        default -> null;
    };
    private final Folder parcel = folder("parcel", group(Field.ALL,condition(Field.APP,"example.shop"),
            group(Field.ANY,condition(Field.CHANNEL,"logistics"),
                    new Rule(Field.TEXT, Op.CONTAINS,false,List.of("派送","取件码"),List.of())),
            new Rule(Field.TITLE,Op.CONTAINS,true,List.of("异常","退款"),List.of())));
    private final Folder fallback = folder("other",condition(Field.ALWAYS));

    @Test public void legacyUsersKeepTheirConvertedEntryAndNoOrdinaryFolders() {
        assertEquals(DEFAULT,from(Map.of()));
        assertEquals(CLOUD,DEFAULT.route(PARCEL,true,COLLECT));
        assertNull(DEFAULT.route(PARCEL,false,COLLECT));
        assertFalse(DEFAULT.custom());
    }
    @Test public void precedenceAndOriginalChoiceAreIndependent() {
        var config = new NotificationFolders(true,List.of(parcel,BUILTIN,fallback),NONE);
        assertEquals("parcel",config.route(PARCEL,true,COLLECT));
        assertEquals("parcel",config.route(PARCEL,false,HIDE));
        assertNull(config.route(PARCEL,true,HIDE));
        assertNull(config.route(PARCEL,true,KEEP));
        assertEquals(CLOUD,new NotificationFolders(true,List.of(BUILTIN,parcel),NONE).route(PARCEL,true,COLLECT));
        assertEquals("other",config.route(field -> null,false,COLLECT));
    }
    @Test public void disablingBuiltinDoesNotMakeOrdinaryItemsDisappear() {
        var off = new Folder(CLOUD,TITLE,"",false,Summary.APP_COUNT,NONE);
        var config = new NotificationFolders(true,List.of(off,parcel),NONE);
        assertEquals("parcel",config.route(PARCEL,true,COLLECT));
        assertNull(config.route(field -> null,true,COLLECT));
        var context = org.robolectric.RuntimeEnvironment.getApplication();
        assertEquals(context.getString(R.string.folder_disabled,off.displayName(context)),config.hint(context));
    }
    @Test public void unknownMetadataIsNotAHitWhenNegatedAndEmptyIsNeverCatchAll() {
        var inverse = new Rule(Field.SUBTEXT,Op.CONTAINS,true,List.of("异常"),List.of());
        assertEquals(Match.UNKNOWN,inverse.evaluate(PARCEL));
        assertEquals(Match.NO,NONE.evaluate(PARCEL));
        assertEquals(Match.UNKNOWN,group(Field.ALL,inverse,condition(Field.APP,"example.shop")).evaluate(PARCEL));
        assertEquals(Match.YES,group(Field.ANY,inverse,condition(Field.APP,"example.shop")).evaluate(PARCEL));
    }
    @Test public void overnightExclusionIsAppliedBeforeTheWholeList() {
        var keep=condition(Field.TIME,"22:00-08:00");
        var config=new NotificationFolders(false,List.of(BUILTIN,fallback),keep);
        assertNull(config.route(PARCEL,true,COLLECT));
        assertNull(config.route(PARCEL,false,COLLECT));
        assertEquals("other",config.route(field->"08:00",false,COLLECT));
    }
    @Test public void validateConfigurationAndRoundTripOnlyTheGlobalBackupScope() throws Exception {
        var options=new Sidebar(false,true,true,38,true,new Placement(-31,63),new Placement(85,-62),Style.LIQUID,5);
        var config=new NotificationFolders(true,List.of(parcel,BUILTIN),condition(Field.TITLE,"保留"),options);
        assertEquals(config,parse(config.encode()));
        assertTrue(SettingsCoordinator.validValue("cloud",KEY,config.encode()));
        var stored=Map.of("cloud",Map.of(KEY,config.encode()));
        var result=SettingsBackup.decode(SettingsBackup.encode(stored,Set.of("cloud"),List.of()));
        assertEquals(config,from(result.groups().get("cloud")));
        var apps=SettingsBackup.decode(SettingsBackup.encode(stored,Set.of(SettingsBackup.NOTIFICATION_APPS),List.of()));
        assertFalse(apps.groups().get("cloud").containsKey(KEY));
        assertEquals("cloud",SettingsLayout.group(SettingsLayout.FOLDERS));
        assertEquals(ScopeRestarter.Action.SYSTEM_UI,ScopeRestarter.Action.forPage(SettingsLayout.FOLDERS));
    }

    @Test public void renamedCloudKeepsItsIdentityAndEmptyPreferenceAcrossBackup() throws Exception {
        var symbol = dev.howard.colorosenhance.notifications.FolderIcon.Symbol.CHAT;
        var cloud = new Folder(CLOUD,"动态 100%","",true,Summary.COUNT,NONE,false,symbol,true);
        var data = new NotificationFolders(true,List.of(cloud),NONE);
        assertTrue(data.standalone());
        assertFalse(data.custom());
        assertFalse(new NotificationFolders(false,List.of(cloud),NONE).standalone());
        assertEquals(CLOUD,data.route(PARCEL,true,COLLECT));
        assertNull(data.route(PARCEL,false,COLLECT));
        assertNull(data.route(PARCEL,true,KEEP));
        var stored=Map.of("cloud",Map.of(KEY,data.encode()));
        var result=SettingsBackup.decode(SettingsBackup.encode(stored,Set.of("cloud"),List.of()));
        assertEquals(data,from(result.groups().get("cloud")));
        var json = new org.json.JSONObject(data.encode());
        var row = json.getJSONArray("folders").getJSONObject(0);
        row.put("enabled",false);
        var disabled = parse(json.toString());
        assertFalse(disabled.standalone());
        assertNull(disabled.route(PARCEL,true,COLLECT));
        assertTrue(disabled.get(CLOUD).showWhenEmpty());
        row.put("includeNonClearable",true);
        assertNull(parse(json.toString()));
        row.put("includeNonClearable",false).put("showWhenEmpty","true");
        assertNull(parse(json.toString()));
        row.remove("showWhenEmpty");
        assertFalse(parse(json.toString()).get(CLOUD).showWhenEmpty());
        row.put("name","  ");
        assertNull(parse(json.toString()));
        assertFalse(DEFAULT.encode().contains("showWhenEmpty"));
        assertNull(parse(new NotificationFolders(true,List.of(new Folder(CLOUD, "改名", "",true,Summary.ICONS,
                condition(Field.TITLE,"私信"))),NONE).encode()));
    }

    @Test public void portraitCapIsOptionalForOldDataAndCheckedOnImport() throws Exception {
        var json=new org.json.JSONObject(DEFAULT.encode());
        var side=json.getJSONObject("sidebar");
        side.remove("portraitRows");
        assertEquals(Sidebar.DEFAULT_ROWS,parse(json.toString()).sidebar().portraitRows());
        for (Object value:new Object[]{"7",0,2,34,7.5,true}) {
            side.put("portraitRows",value);
            assertFalse(SettingsCoordinator.validValue("cloud",KEY,json.toString()));
        }
    }

    @Test public void oldSidebarLacksPlacementAndChangingOneOrientationKeepsTheOther() throws Exception {
        var options=new Sidebar(true,true,false,24,true,new Placement(5,-28),new Placement(-14,21));
        var data=new NotificationFolders(true,List.of(BUILTIN),NONE,options);
        assertEquals(data,parse(data.encode()));
        var json=new org.json.JSONObject(data.encode());
        var sidebar=json.getJSONObject("sidebar");
        sidebar.remove("portrait");
        assertEquals(Placement.ZERO,parse(json.toString()).sidebar().portrait());
        assertEquals(options.landscape(),parse(json.toString()).sidebar().landscape());
        sidebar.remove("landscape");
        assertEquals(new Sidebar(true,true,false,24,true),parse(json.toString()).sidebar());
    }

    @Test public void rejectOutOfRangeOrMalformedOffsetsInBackups() throws Exception {
        var json=new org.json.JSONObject(DEFAULT.encode());
        var position=json.getJSONObject("sidebar").getJSONObject("landscape");
        for (Object x:new Object[]{-121,121,Integer.MIN_VALUE,true,"0",3.5}) {
            position.put("x",x);
            assertFalse(SettingsCoordinator.validValue("cloud",KEY,json.toString()));
        }
        position.put("x",-120).put("y",321);
        assertNull(parse(json.toString()));
        position.put("y",-320);
        assertNotNull(parse(json.toString()));
    }
    @Test public void standaloneEditorWorksWithCloudMasterOffAndRejectsStaleWrites() {
        var store = new PreferenceSession.Store() {
            Map<String,Object> state = Map.of("enabled",false);
            public Map<String,?> read() { return state; }
            public boolean replace(Map<String,Object> next) { state=Map.copyOf(next); return true; }
        };
        var source = new SettingsCoordinator.Source() {
            public Object identity() { return this; }
            public PreferenceSession.Store open(String group) { return store; }
        };
        var controller = new SettingsUiController(new SettingsCoordinator(() -> source,() -> {}));
        var config = new NotificationFolders(true,List.of(parcel,BUILTIN),NONE);
        var before=controller.state("cloud");
        assertEquals("ok",controller.put("cloud",KEY,config.encode(),before.revision()));
        assertEquals(config,from(controller.state("cloud").values()));
        assertEquals(false,store.state.get("enabled"));
        assertEquals("conflict",controller.put("cloud",KEY,DEFAULT.encode(),before.revision()));
    }
    @Test public void badImportNeverCreatesAReplacementCollection() {
        assertNull(parse("{}"));
        assertNull(parse(new NotificationFolders(true,List.of(parcel),NONE).encode()));
        assertNull(parse(new NotificationFolders(true,List.of(BUILTIN,parcel,parcel),NONE).encode()));
        assertNull(parse(new NotificationFolders(true,List.of(BUILTIN),condition(Field.TIME,"23:00-30:00")).encode()));
        assertNull(from(Map.of(KEY,"invalid")).route(PARCEL,true,COLLECT));
        assertNull(parse("[".repeat(10000)+"]".repeat(10000)));
    }
}
