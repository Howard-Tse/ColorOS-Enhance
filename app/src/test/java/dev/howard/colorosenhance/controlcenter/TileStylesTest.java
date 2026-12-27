package dev.howard.colorosenhance.controlcenter;

import dev.howard.colorosenhance.SettingsCoordinator;
import dev.howard.colorosenhance.SettingsLayout;
import dev.howard.colorosenhance.controlcenter.TileStyles.Key;
import dev.howard.colorosenhance.controlcenter.TileStyles.Style;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class TileStylesTest {
    private static final String FIRST = "custom(example.app/.ServiceA)";
    private static final String SECOND = "custom(example.app/.ServiceB)";

    @Test public void sizesHaveIndependentFallbackAndExplicitStock() {
        var defaultKey = new Key(FIRST,0);
        var wide = new Key(FIRST,21);
        var first = Style.preset(TileGlyph.Hotspot);
        var second = new Style("Flashlight","WiFi","system","#abcdef",130,false);
        var rules = TileStyles.EMPTY.edit(defaultKey,first).edit(wide, Style.STOCK)
                .edit(new Key(SECOND,22),second);
        assertEquals(first,rules.resolve(FIRST,11));
        assertEquals(Style.STOCK,rules.resolve(FIRST,21));
        assertEquals(first,rules.edit(wide,null).resolve(FIRST,21));
        assertEquals(Style.STOCK,rules.resolve(SECOND,11));
        assertEquals(second,rules.resolve(SECOND,22));
        assertEquals("Flashlight",second.source(false));
        assertEquals("WiFi",second.source(true));
        assertEquals("Hotspot",first.source(true));
        assertEquals(rules,TileStyles.parse(rules.encode()));
    }

    @Test public void presetOnlyAppliesKnownSpecsAndPreservesChoices() {
        var base = TileStyles.EMPTY.edit(new Key("wifi",0), Style.preset(TileGlyph.Airplane));
        var rules = base.preset(List.of("wifi","bt","cell","nfc","cameratoggle",FIRST,"rotation","ringermode"));
        assertEquals(5,rules.rules().size());
        assertEquals("Airplane",rules.resolve("wifi",22).idle());
        assertEquals("Bluetooth",rules.resolve("bt",21).idle());
        assertEquals("CellularData",rules.resolve("cell",11).idle());
        assertEquals(rules,rules.preset(List.of("cell","bt","wifi")));
        assertTrue(TileGlyph.OrientationLock.selected("rotation",false));
        assertFalse(TileGlyph.OrientationLock.selected("rotation",true));
        assertTrue(TileGlyph.OrientationLock.selected(FIRST,true));
    }

    @Test public void personalGridUsesPhysicalColumnsForCurrentStyleOnly() {
        var wide = new TileInventory.Entry("wifi",TileInventory.gridSpan(1,1,true),7,true);
        assertEquals(21,wide.span());
        assertEquals(22,TileInventory.gridSpan(1,2,true));
        assertEquals(11,TileInventory.gridSpan(1,1,false));
        assertEquals(21,TileInventory.gridSpan(2,1,false));
        assertEquals(0,TileInventory.bit(TileInventory.gridSpan(2,1,true)));
        var rules = TileStyles.EMPTY.edit(new Key("wifi",0),Style.preset(TileGlyph.FocusUI))
                .edit(new Key("wifi",11),Style.preset(TileGlyph.Airplane))
                .edit(new Key("wifi",21),Style.preset(TileGlyph.Calculator));
        var entry = TileInventory.read(wide.encode()).get(0);
        assertEquals("Calculator",rules.resolve(entry.spec(),entry.span()).idle());
        assertEquals(7,entry.sizes());
        assertEquals("Airplane",rules.resolve(entry.spec(),entry.withRenderedSpan(11).span()).idle());
        assertEquals("FocusUI",rules.resolve(entry.spec(),entry.withRenderedSpan(22).span()).idle());
    }

    @Test public void renderedSizeOverridesLayoutWithoutChangingServiceOrDroppingChoices() {
        var row = new TileInventory.Entry(FIRST,11,1,false);
        assertSame(row,row.withRenderedSpan(11));
        assertSame(row,row.withRenderedSpan(41));
        assertEquals(new TileInventory.Entry(FIRST,22,5,false),row.withRenderedSpan(22));
    }

    @Test public void inventoryContainsOnlyValidatedUniqueRecords() {
        var a = new TileInventory.Entry("wifi",21,7,true);
        var b = new TileInventory.Entry(FIRST,11,1,false);
        assertEquals(List.of(a,b),TileInventory.read(a.encode()+"\n"+b.encode()));
        for (String raw : List.of("wifi|11|1|1\nwifi|11|1|0","wifi|22|1|1","wifi|11|1|1|extra",
                "wifi|11|1|2","custom(bad)|11|1|1","bt|11|bad|0","wifi|11|1|0\n"))
            assertTrue(TileInventory.read(raw).isEmpty());
    }

    @Test public void malformedOptionsNeverBecomeSettings() {
        var row = "wifi|11|WiFi||ios|system|100|1";
        for (String raw : List.of("", "2", "1\n"+row+"\n"+row,"1\n"+row+"|more",
                "1\n"+row.replace("100","141"), "1\n"+row.replace("WiFi","../../icon"),
                "1\n"+row.replace("ios","#INVALID"),"1\n"+row.replace("WiFi","@AQID"),
                "1\n"+row.replace("11","12"), "1\n"+row.replace("wifi","my label"),
                "x".repeat(TileStyles.MAX_LENGTH+1))) {
            assertFalse(TileStyles.valid(raw));
            assertSame(TileStyles.EMPTY,TileStyles.from(Map.of(TileStyles.KEY,raw)));
        }
        assertTrue(SettingsCoordinator.validValue(ControlCenterConfig.GROUP,TileStyles.KEY,"1\n"+row));
        assertTrue(SettingsCoordinator.validValue(ControlCenterConfig.GROUP,TileStyles.ENABLED,true));
        assertFalse(SettingsCoordinator.validValue(ControlCenterConfig.GROUP,TileInventory.LIST,"wifi|11|1|0"));
        assertEquals(ControlCenterConfig.GROUP, SettingsLayout.group(TileStyles.ROUTE));
        assertEquals(ControlCenterConfig.GROUP, SettingsLayout.page(TileStyles.ROUTE).parent());
    }

    @Test public void motionTracksHaveSeparateRangesAndEndpoints() {
        var ids = new HashSet<String>();
        for (var glyph : TileGlyph.values()) {
            if (!glyph.spec.isEmpty()) assertTrue(ids.add(glyph.spec));
            assertEquals(0,glyph.frame(false,1));
            assertEquals(1,glyph.frame(true,1));
            if (glyph.forward > 0) assertEquals(2,glyph.frame(true,0));
            if (glyph.reverse > 0) assertEquals(2+glyph.forward,glyph.frame(false,0));
            assertTrue(glyph.frame(false,.999f) < 2+glyph.forward+glyph.reverse);
        }
        assertEquals(0xff0091ff,TileGlyph.WiFi.color(true,true));
        assertEquals(0xff0088ff,TileGlyph.WiFi.color(true,false));
    }

    @Test public void ownedServicesOnlyAndAnyUserOverrideWins() {
        String tv="custom(com.oplus.linker/.synergy.service.TVTileService)";
        String fake="custom(com.example/.synergy.service.TVTileService)";
        String record="custom(com.oplus.screenrecorder/com.oplus.screenrecorder.floatwindow.services.QuickPanelService)";
        var first=TileStyles.EMPTY.edit(new Key("cell",22),Style.preset(TileGlyph.FocusUI));
        var after=first.preset(List.of(tv,fake,record,"cell","rotation","nfc","screenrecord","autoscreentemperature"));
        assertEquals("AirPlayMirroring",after.resolve(tv,11).idle());
        assertEquals("ReplayKit",after.resolve(record,11).idle());
        assertSame(Style.STOCK,after.resolve(fake,11));
        assertEquals("FocusUI",after.resolve("cell",22).idle());
        assertSame(Style.STOCK,after.resolve("cell",11));
        assertEquals("OrientationLock",after.resolve("rotation",21).idle());
        assertEquals("NFCControlCenter",after.resolve("nfc",11).idle());
        assertEquals("TrueTone",after.resolve("autoscreentemperature",11).idle());
        assertEquals("ReplayKit",after.resolve("screenrecord",22).idle());
        assertNull(TileGlyph.match("ringermode"));
        assertNull(TileGlyph.match("superpowersave"));
    }

}
