package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import com.howard.batterypercentweight.TypographySettings;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static dev.howard.colorosenhance.icons.IconStyles.Flag.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconStylesTest {
    final Context app = RuntimeEnvironment.getApplication();
    final IconArtwork art = new IconArtwork(null);
    final IconStyles ios = IconStyles.STOCK.preset(true);
    @Test public void editorKeepsFirmwareSlotsAndRoutesOnlyKnownIcons() {
        var slots = IconStyleCatalog.slots(List.of("clock", "wifi", "wifi", IconOrder.NOTIFICATIONS,
                "custom_slot", "volume", "stacked_mobile", "battery", "bad/slot"));
        assertEquals(List.of("mobile", "stacked_mobile", "network", "wifi", "battery", "bluetooth",
                "custom_slot", "volume"), slots);
        assertEquals("battery", IconStyleCatalog.detail("battery", null, 0, List.of()));
        assertEquals("custom_slot", IconStyleCatalog.detail("icons_styles", "custom_slot", 0, slots));
        assertNull(IconStyleCatalog.detail("icons_styles", "clock", 0, slots));
        assertNull(IconStyleCatalog.detail("icons_styles", "unknown", 0, slots));
        assertNull(IconStyleCatalog.detail("home", "wifi", 1, slots));
        var targets = List.of("network", "network", "bluetooth", "wifi", "mobile", "stacked_mobile");
        for (int tab = 1; tab <= targets.size(); tab++)
            assertEquals(targets.get(tab-1), IconStyleCatalog.detail("icons_styles", null, tab, slots));
        assertTrue(IconStyleCatalog.matches("network", "5ga"));
        assertTrue(IconStyleCatalog.matches("network", "字宽微调"));
        assertTrue(IconStyleCatalog.matches("wifi", "Wi-Fi"));
        assertTrue(IconStyleCatalog.matches("wifi", "角标"));
        assertTrue(IconStyleCatalog.matches("bluetooth", "airpods"));
        assertFalse(IconStyleCatalog.matches("wifi", "耳机"));
        assertEquals(IconStyleCatalog.options("mobile"), IconStyleCatalog.options("stacked_mobile"));
        assertTrue(IconStyleCatalog.options("wifi").containsAll(List.of(MERGE, NO_WIFI_VERSION, NO_WIFI_DATA)));
        assertFalse(IconStyleCatalog.options("network").contains(NO_MOBILE_DATA));
    }
    @Test public void networkGridUsesOnlyDistinctDisplayedColorOsLabels() {
        var states = IconStyles.states("network");
        var visible = Set.of("5G", "5GA", "5G+", "5G++", "5.5G", "5GE", "5GUC", "5GUW",
                "4G", "4G+", "4.5G", "4.5G+", "LTE", "LTE+", "3G", "3G+", "H", "H+", "2G", "1x", "E", "G");
        assertEquals(visible.size(), states.size());
        assertEquals(visible, Set.copyOf(states));
        for (var label : states) {
            assertEquals(label, StatusSignals.label(label));
            assertTrue(IconStyleCatalog.matches("network", label));
        }
        for (var old : List.of("5GSA", "EDGE", "GPRS", "LTE-A", "SAT"))
            assertFalse(old, IconStyleCatalog.matches("network", old));
        assertEquals("5G", StatusSignals.label("5G SA"));
        assertEquals("5G", StatusSignals.label("TIGO_5G_NOT_RESTRICTED"));
        assertEquals("5GUW", StatusSignals.label("5GUWB"));
        assertEquals("E", StatusSignals.label("EDGE"));
        assertEquals("G", StatusSignals.label("GPRS"));
        assertNull(StatusSignals.label("LTE-A"));
        assertNull(StatusSignals.label("SAT"));
    }
    @Test public void retiredNetworkImagesSurviveBackupsWithoutAffectingActiveIcons() throws Exception {
        var image = sample(Bitmap.CompressFormat.PNG);
        var old = IconStyles.STOCK.withImage("wifi", "3", image).withGap(20);
        for (var key : List.of("5GSA", "EDGE", "GPRS", "LTE-A", "SAT"))
            old = old.withImage("network", key, image);
        String backup = old.encode();
        assertTrue(IconStyles.valid(backup));
        var restored = IconStyles.from(Map.of(IconStyles.KEY, backup));
        assertEquals(backup, restored.encode());
        assertTrue(restored.changed("wifi"));
        assertFalse(restored.changed("network"));
        assertEquals(0, IconStyleCatalog.sample(restored, "network").count());
        assertFalse(IconStyles.valid(backup + "|network/OTHER,1," + image.encoded()));
        assertFalse(IconStyles.valid(backup + "|mobile/SAT,1," + image.encoded()));
        var active = restored.withImage("network", "5G", image);
        assertTrue(active.changed("network"));
        assertEquals(new IconStyleCatalog.Sample("5G", 1, "自定义 · 1/22"), IconStyleCatalog.sample(active, "network"));
        assertEquals(image, active.reset("network").image("wifi", "3"));
    }
    @Test public void colorOsResourceNamesRetainCompoundNetworkLabels() {
        for (var entry : Map.of("5g_uwb_global", "5GUW", "5g_uc", "5GUC", "5g_a", "5GA", "5g_e", "5GE",
                "5g_plus", "5G+", "5g_plus_plus", "5G++", "5_dot_5g", "5.5G", "h_plus", "H+").entrySet())
            assertEquals(entry.getValue(), StatusIconPainter.typeResource("stat_sys_data_fully_connected_" + entry.getKey()));
        for (var entry : Map.of("4_5g_lte_big", "4.5G", "4_5g_plus", "4.5G+", "big_4g_plus", "4G+",
                "soft_4gp_lte_big", "4G+", "3gp_lte_big", "3G+", "h_p_lte_big", "H+", "lte_plus_big", "LTE+").entrySet())
            assertEquals(entry.getValue(), StatusIconPainter.typeResource("stat_signal_connected_" + entry.getKey()));
        assertNull(StatusIconPainter.typeResource("stat_satellite_icon"));
    }
    @Test public void listRepresentsImportsEvenWhenOnlyAnUncommonStateWasEdited() throws Exception {
        var image = sample(Bitmap.CompressFormat.PNG);
        for (var slot : List.of("mobile", "stacked_mobile", "wifi", "network", "volume")) {
            var states = IconStyles.states(slot);
            var chosen = IconStyleCatalog.sample(ios, slot);
            assertTrue(states.contains(chosen.state()));
            assertEquals("iOS 27", chosen.label());
            assertEquals("原厂", IconStyleCatalog.sample(IconStyles.STOCK, slot).label());
            int total = states.size();
            var changed = ios;
            for (var state : states.subList(0, total)) {
                var one = ios.withImage(slot, state, image);
                assertEquals(new IconStyleCatalog.Sample(state, 1, "自定义 · 1/" + total), IconStyleCatalog.sample(one, slot));
                assertEquals("已导入", IconStyleCatalog.source(one, slot, state));
                assertEquals(IconStyleCatalog.sample(one, slot), IconStyleCatalog.sample(one.preset(false), slot));
                changed = changed.withImage(slot, state, image);
            }
            assertEquals(new IconStyleCatalog.Sample(chosen.state(), total, "自定义"), IconStyleCatalog.sample(changed, slot));
        }
        assertEquals("原厂", IconStyleCatalog.source(ios, "volume", "vibrate"));
        assertEquals("自定义", IconStyleCatalog.sample(ios.withImage("nfc", "default", image), "nfc").label());
    }
    @Test public void editorUsesExactThenCommonThenFallbackIncludingTint() throws Exception {
        var image = sample(Bitmap.CompressFormat.PNG);
        var tinted = new IconStyles.Image(image.encoded(), true);
        var common = ios.withImage("bluetooth", "main", image);
        var exact = common.withImage("bluetooth", "transfer.main", tinted);
        assertEquals("部件 · 1", IconStyleCatalog.sample(common, "bluetooth").label());
        assertEquals("transfer", IconStyleCatalog.sample(ios.withImage("bluetooth","transfer.main",tinted), "bluetooth").state());
        assertEquals("自定义部件", IconStyleCatalog.source(exact, "bluetooth", "connected"));
        assertEquals("自定义部件", IconStyleCatalog.source(exact, "bluetooth", "transfer"));
        var renderer = new IconPreviewRenderer(app, TypographySettings.defaults());
        var pixels = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
        for (var key : List.of("transfer", "idle")) {
            pixels.eraseColor(Color.TRANSPARENT);
            var mark = renderer.mark(exact, "bluetooth", key, 10, true);
            mark.draw(new Canvas(pixels), new RectF(0,20,40*mark.aspect(),60), Color.GREEN);
            assertEquals(key.equals("transfer") ? Color.GREEN : Color.MAGENTA, pixels.getPixel(40,40));
            assertEquals(Color.TRANSPARENT, pixels.getPixel(40,10));
        }
        assertEquals(common, exact.withImage("bluetooth","transfer.main",null));
        assertEquals(ios, common.withImage("bluetooth","main",null));
    }
    @Test public void nativeSamplesRetainColoredLayersAndOnlyTrimIndependentIcons() {
        var renderer = new IconPreviewRenderer(app, TypographySettings.defaults());
        var bitmap = Bitmap.createBitmap(24, 12, Bitmap.Config.ARGB_8888);
        assertNull(renderer.nativeBitmap(bitmap, false));
        var brush = new Paint();
        brush.setColor(Color.WHITE);
        var canvas = new Canvas(bitmap);
        canvas.drawRect(12,0,24,12,brush);
        var single = renderer.nativeBitmap(bitmap, false);
        assertEquals(1f, single.aspect(), 0f);
        assertEquals(2f, renderer.nativeBitmap(bitmap, true).aspect(), 0f);
        var out = Bitmap.createBitmap(12,12,Bitmap.Config.ARGB_8888);
        var area = new RectF(0,0,12,12);
        single.draw(new Canvas(out),area,Color.BLACK);
        assertEquals(Color.BLACK,out.getPixel(6,6));
        brush.setColor(0xfffd8326);
        canvas.drawRect(12,0,18,12,brush);
        var layered = renderer.nativeBitmap(bitmap, false);
        for (int tint : List.of(Color.WHITE, Color.BLACK)) {
            layered.draw(new Canvas(out),area,tint);
            assertEquals(0xfffd8326, out.getPixel(2,6));
            assertEquals(Color.WHITE, out.getPixel(9,6));
        }
    }
    @Test public void everyGridStateHasANonemptyLightAndDarkPreview() {
        var renderer = new IconPreviewRenderer(app, TypographySettings.defaults());
        var pixels = Bitmap.createBitmap(240, 80, Bitmap.Config.ARGB_8888);
        int[] buffer = new int[pixels.getWidth() * pixels.getHeight()];
        for (var slot : IconStyleCatalog.slots(List.of("volume","alarm_clock","location","nfc","nosim_all","rotate","vendor",
                "network_speed", "sync_active", "sync_failing", "microphone", "managed_profile", "secure_pay", "vowifi", "volte"))) {
            for (var key : IconStyles.states(slot)) for (var style : List.of(IconStyles.STOCK, ios)) {
                var mark = renderer.mark(style, slot, key, 72, false);
                for (var color : new int[]{Color.WHITE, Color.BLACK}) {
                    pixels.eraseColor(Color.TRANSPARENT);
                    float w = Math.min(116, mark.aspect()*25);
                    mark.draw(new Canvas(pixels), new RectF(120-w,15,120+w,65), color);
                    pixels.getPixels(buffer, 0, 240, 0, 0, 240, 80);
                    assertTrue(slot + "/" + key, Arrays.stream(buffer).anyMatch(pixel -> Color.alpha(pixel) > 0));
                }
            }
        }
    }
    @Test public void comboRespectsTheActiveGridTileEvenForImportedStates() throws Exception {
        var renderer = new IconPreviewRenderer(app, TypographySettings.defaults());
        var image = sample(Bitmap.CompressFormat.PNG);
        for (var entry : Map.of("mobile","2", "stacked_mobile","1-sos", "wifi","1", "network","5GUW", "battery","low").entrySet()) {
            var slot = entry.getKey();
            var styles = ios.withImage(slot,entry.getValue() + (slot.equals("battery") ? ".shell" : ""),image);
            var pixels = Bitmap.createBitmap(720,120,Bitmap.Config.ARGB_8888);
            var transition = renderer.transition();
            transition.advance(BatteryPreview.at(slot.equals("battery") ? 1 : 0).state(), styles, true, 0, 1);
            renderer.combination(new Canvas(pixels),360,60,4,Color.BLACK,
                    slot.equals("mobile") ? IconArtwork.SignalPreview.SINGLE : IconArtwork.SignalPreview.DUAL,
                    slot.equals("wifi") ? "Wi-Fi" : "5GA", transition, slot,entry.getValue());
            int[] buffer = new int[720*120];
            pixels.getPixels(buffer,0,720,0,0,720,120);
            assertTrue(slot, Arrays.stream(buffer).anyMatch(pixel -> pixel == Color.MAGENTA));
        }
    }
    @Test public void legacyGeometryIsReadInDpAndFractionalChangesAreLossless() {
        var old = "v1,MERGE|wifi,1,100,-1,2,3";
        var wifi = IconStyles.from(Map.of(IconStyles.KEY, old));
        assertEquals(old, wifi.encode());
        assertEquals(3f, wifi.style("wifi").offset(), 0);
        var custom = wifi.withStyle("wifi", new IconStyles.Style(true, 125, -.25f, .75f, 1.5f))
                .withLettering(new IconStyles.Lettering(90, 720, 92, -1, 80, 3));
        assertEquals(custom, IconStyles.from(Map.of(IconStyles.KEY, custom.encode())));
        assertEquals(custom.lettering(), custom.preset(true).preset(false).lettering());
        assertEquals(IconStyles.Lettering.DEFAULT, custom.reset("network").lettering());
        assertFalse(IconStyles.valid("v2|@text,100,590,0,0,100,17"));
        assertFalse(IconStyles.valid("v2|@text,100,590,0,0,100,0|wifi,1,100,-33,0,0"));
    }
    @Test public void networkWidthsKeepLegacyValuesAndRejectOutOfRangeBackups() {
        for (String raw : List.of("v2|@text,100,590,88,0,100,0", "v3|@text,100,590,0,0,100,0|@gap,20")) {
            var old = IconStyles.decode(raw);
            assertEquals(0, old.lettering().widthAdjustment());
            assertEquals(raw, old.encode());
        }
        for (int delta : new int[]{-20, 10, 30}) {
            var tuned = ios.withLettering(new IconStyles.Lettering(100,590,0,0,100,0,delta));
            assertEquals(tuned, IconStyles.decode(tuned.encode()));
            assertEquals(tuned.lettering(), tuned.preset(false).preset(true).lettering());
            assertEquals(IconStyles.Lettering.DEFAULT, tuned.reset("network").lettering());
        }
        for (String width : List.of("-1", "59", "151"))
            assertFalse(IconStyles.valid("v2|@text,100,590," + width + ",0,100,0"));
        for (String delta : List.of("-21", "31", "", "5.5", "0,1"))
            assertFalse(IconStyles.valid("v2|@text,100,590,0,0,100,0," + delta));
    }
    @Test public void originalTypefaceAndSuffixGeometryUseTheSelectedParameters() {
        var typeface = art.text.font(app, 590, 100);
        var p = new Paint();
        p.setTypeface(typeface);
        assertTrue(p.hasGlyph("\uf798"));
        assertTrue(p.hasGlyph("\uf799"));
        var ga = art.text.line(app, "5GA", ios.lettering());
        assertEquals(.70f * ga.height(), ga.secondHeight(), .01f);
        assertEquals(ga.height(), ga.secondY() + ga.secondHeight(), .01f);
        var custom = new IconStyles.Lettering(120, 760, 100, 3, 110, -2);
        var wide = art.text.line(app, "5GA", custom);
        assertTrue(wide.width() > ga.width());
        assertEquals(wide.height() - .5f, wide.secondY() + wide.secondHeight(), .01f);
        assertSame(wide, art.text.line(app, "5GA", custom));
    }
    @Test public void previewUsesTheSameRendererAndBothBatteryModes() throws Exception {
        var settings = com.howard.batterypercentweight.TypographySettings.defaults();
        var output = Bitmap.createBitmap(960, 960, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);
        canvas.drawColor(Color.WHITE);
        Paint bg = new Paint();
        bg.setColor(0xff17171b);
        canvas.drawRect(480,0,960,960,bg);
        int row = 0;
        for (String label : List.of("Wi-Fi","5GA","5G","4G","5G+","5GUC","5GUW","LTE","LTE+","5.5G")) {
            for (int i = 0; i < 2; i++)
                art.preview(app, canvas, row < 8 ? ios : ios.flag(NUMBER, false), settings,
                        240 + 480*i, 44 + row*78, 3.5f, i == 0 ? Color.BLACK : Color.WHITE,
                        row%2 == 0 ? IconArtwork.SignalPreview.DUAL : IconArtwork.SignalPreview.SINGLE,
                        label, row == 8 ? 2 : row%5);
            row++;
        }
        int col = 0;
        for (String name : List.of("airplane","alarm_clock","bluetooth","call_forward","location","zen",
                "rotate","tty","vpn","cast","mute","wifi")) {
            var mark = art.mark(app, ios, name, name.equals("wifi") ? "2" : "default", false);
            assertNotNull(name, mark);
            float x = col * 80 + 40, w = mark.aspect() * 32;
            mark.draw(canvas, new RectF(x-w/2,816,x+w/2,848), col < 6 ? Color.BLACK : Color.WHITE);
            col++;
        }
        var config = com.howard.batterypercentweight.TypographySettings.from(Map.of("enabled",true,
                "weight_enabled",true,"weight",600,"text_size_enabled",true,"text_size_tenths_dp",95,
                "horizontal_offset_enabled",true,"horizontal_offset_tenths_dp",3));
        for (int i = 0; i < 6; i++) {
            var box = new RectF(i*160 + 16,880,i*160 + 144,940);
            art.battery(app,canvas,ios,box,i < 3 ? Color.BLACK : Color.WHITE,
                    new int[]{0,9,20,21,99,100}[i],i == 5,false,config);
        }
        var spans = new ArrayList<int[]>();
        for (int x = 0; x < 480; x++) {
            for (int y = 18; y <= 70; y++) {
                if (Color.red(output.getPixel(x,y)) > 190) continue;
                if (spans.isEmpty() || spans.get(spans.size()-1)[1] + 8 < x) spans.add(new int[]{x,x});
                spans.get(spans.size()-1)[1] = x;
                break;
            }
        }
        assertEquals(3, spans.size());
        for (int i = 1; i < 3; i++)
            assertEquals(21, spans.get(i)[0] - spans.get(i-1)[1] - 1, 1.0);
        java.io.File dir = new java.io.File("build/status-perf");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (var stream = new java.io.FileOutputStream(new java.io.File(dir, "render.png"))) {
            assertTrue(output.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
    }

    @Test public void gapInQuartersSurvivesPresetsAndOldBackupsKeepTheirDeltas() {
        assertEquals(24, IconStyles.from(Map.of(IconStyles.KEY, "v1|wifi,1,100,1,-1,0")).gapQuarters());
        assertEquals(24, IconStyles.from(Map.of(IconStyles.KEY, "v2|@text,100,590,0,0,100,0")).gapQuarters());
        for (int q = 0; q <= 48; q++) {
            var value = ios.withGap(q).withStyle("network", new IconStyles.Style(true,98,1.25f,-.75f,0));
            assertEquals(value, IconStyles.from(Map.of(IconStyles.KEY, value.encode())));
            assertEquals(q, value.preset(false).preset(true).reset("wifi").gapQuarters());
            assertEquals(q / 4f, value.halfGap()*2, 0);
        }
        for (String suffix : List.of("", "|@gap,-1", "|@gap,49", "|@gap,5.5", "|@gap,0|@gap,7"))
            assertFalse(IconStyles.valid("v3|@text,100,590,0,0,100,0"+suffix));
    }
    @Test public void modernTintWinsPerInstanceAndAlphaDoesNotChangeGeometry() {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.wifiLevel = 3;
        var painter = new StatusIconPainter(art, signals, new StackedSignalState());
        painter.styles = ios.flag(MERGE,false);
        var home = new StatusIconPainter.Item("wifi");
        var lock = new StatusIconPainter.Item("wifi");
        var view = new ImageView(app);
        var cached = painter.prepared(view, lock, 30);
        assertTrue(home.setTint(0xff123456,false));
        assertTrue(lock.setTint(0xccffffff,true));
        assertFalse(lock.setTint(Color.WHITE,false));
        assertEquals(0xff123456,painter.tint(view,home));
        assertEquals(0xccffffff,painter.tint(view,lock));
        assertSame(cached, painter.prepared(view,lock,30));
        assertTrue(painter.unchangedRadio(cached,painter.plan(view,lock,30)));
        signals.wifiLevel = 2;
        assertFalse(painter.unchangedRadio(cached,painter.plan(view,lock,30)));
        signals.wifiLevel = 3;
        assertTrue(lock.setTint(0,true));
        assertEquals(0,painter.tint(view,lock));
        assertNotSame(cached,painter.prepared(view,lock,31));
        signals.wifiLevel = 1;
        lock.changed();
        assertEquals("1",painter.prepared(view,lock,31).main().state());
        assertNull(IconReflection.read(view,"missingFirmwareField"));
        assertNull(IconReflection.read(view,"getMissingFirmwareMethod"));
    }
    @Test public void wifiEdgesUseContinuousCoverageAndKeepMirrorSymmetryAtStatusBarSizes() {
        var mark = art.mark(app, ios, "wifi", "3", false);
        for (int height : new int[]{18, 29, 36, 42, 53, 84}) {
            float width = height * mark.aspect();
            float cx = height % 2 == 0 ? 80 : 80.5f;
            var box = new RectF(cx-width/2, 4, cx+width/2, 4+height);
            var image = Bitmap.createBitmap(162, height+8, Bitmap.Config.ARGB_8888);
            mark.draw(new Canvas(image),box,0xffeeeeee);
            var levels = new HashSet<Integer>();
            long mass = 0;
            for (int y=0; y<image.getHeight(); y++) for (int x=0; x<2*cx; x++) {
                int a = Color.alpha(image.getPixel(x,y));
                assertEquals(a,Color.alpha(image.getPixel((int)(2*cx)-1-x,y)));
                if (a > 0 && a < 255) levels.add(a);
                mass += a;
            }
            assertTrue("distinct edge levels at " + height + " px: " + levels.size(), levels.size() > 16);
            assertTrue(mass > width*height*255*.30 && mass < width*height*255*.55);
            assertEquals(0,Color.alpha(image.getPixel(80,3)));
            assertEquals(0,Color.alpha(image.getPixel(80,height+4)));
            image.recycle();
        }
    }

    @Test public void wifiTintAndSignalChangesKeepTheCenterAndSidesAtTheSameOpacity() {
        var image = Bitmap.createBitmap(80,64,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(image);
        for (int level : new int[]{3,2,1,0,3}) {
            var mark = art.mark(app,ios,"wifi",Integer.toString(level),false);
            float width = mark.aspect()*42;
            var box = new RectF(40-width/2,10,40+width/2,52);
            for (int tint : new int[]{0xffffffff,0x80000000,0xcdffffff,0xff30a5cf,0}) {
                image.eraseColor(Color.TRANSPARENT);
                mark.draw(canvas,box,tint);
                for (int band=0;band<3;band++) {
                    int[] ys = {14,29,44}, offsets = {12,8,4};
                    int a = Color.alpha(tint);
                    int expected = level >= 3-band ? a : Math.round(a*64/255f);
                    for (int dx : new int[]{-offsets[band],-1,0,offsets[band]-1}) {
                        int color = image.getPixel(40+dx,ys[band]);
                        assertEquals(expected,Color.alpha(color),1);
                        if (expected == 255) assertEquals(tint,color);
                    }
                }
                for (int gap : new int[]{21,36})
                    assertEquals(0,Color.alpha(image.getPixel(40,gap)));
            }
        }
        image.recycle();
    }

    @Test public void vectorLayersKeepFineEdgesAndFadeTogetherAtTheirJoins() {
        var vectors = new StatusVectors();
        var failures = new ArrayList<String>();
        for (String slot : List.of("airplane","alarm_clock","bluetooth","call_forward","location","zen",
                "rotate","tty","vpn","cast","mute","bolt","cellular_sos","dual_sos","bt_airpods","bt_head",
                "bt_arrows","bt_shell","wifi")) {
            var mark = vectors.mark(app, art, slot, slot.equals("wifi") ? "2" : "default");
            assertNotNull(slot, mark);
            for (int height : new int[]{23,42,61,180}) {
                float half = mark.aspect() * height / 2;
                int x0 = (int) Math.ceil(half) + 2;
                var box = new RectF(x0-half, 2, x0+half, 2+height);
                var image = Bitmap.createBitmap(x0*2, height+4, Bitmap.Config.ARGB_8888);
                var canvas = new Canvas(image);
                int[] full = new int[image.getWidth()*image.getHeight()];
                mark.draw(canvas,box,Color.WHITE);
                image.getPixels(full,0,x0*2,0,0,x0*2,height+4);
                image.eraseColor(Color.TRANSPARENT);
                mark.draw(canvas,box,0x80ffffff);
                int[] halfTint = new int[full.length];
                image.getPixels(halfTint,0,x0*2,0,0,x0*2,height+4);
                var edges = new HashSet<Integer>();
                int error = 0;
                for (int i=0; i<full.length; i++) {
                    int a = Color.alpha(full[i]);
                    if (a>0 && a<255) edges.add(a);
                    error = Math.max(error, Math.abs(Color.alpha(halfTint[i]) - Math.round(a*128/255f)));
                }
                if (error>1 || edges.size()<16)
                    failures.add(slot+"@"+height+"px alpha error="+error+" edge levels="+edges.size());
                image.recycle();
            }
        }
        assertTrue(failures.toString(), failures.isEmpty());
    }

    @Test public void fullBatteryKeepsTheCentralBoltOnlyWithoutNumbers() {
        var settings = com.howard.batterypercentweight.TypographySettings.defaults();
        var actual = Bitmap.createBitmap(128,64,Bitmap.Config.ARGB_8888);
        var box = new RectF(10,8,106,53);
        for (boolean numbered : new boolean[]{true,false}) {
            actual.eraseColor(Color.TRANSPARENT);
            assertTrue(art.battery(app,new Canvas(actual),ios.flag(NUMBER,numbered),box,
                    Color.BLACK,100,true,false,settings));
            assertEquals(0xff30d158, actual.getPixel(103,30));
            if (!numbered) {
                assertEquals(Color.BLACK, actual.getPixel(54,30));
                assertEquals(0, Color.alpha(actual.getPixel(37,30)));
                assertEquals(0xff30d158, actual.getPixel(32,30));
            } else {
                for (int y=18; y<43; y++) for (int x=87; x<=91; x++)
                    assertEquals(0xff30d158, actual.getPixel(x,y));
            }
        }
        actual.recycle();
    }

    @Test public void bluetoothSettingsAndPartsSurvivePresetsAndResetIndependently() throws Exception {
        var old = IconStyles.from(Map.of(IconStyles.KEY, "v1|bluetooth,1,120,0,0,0"));
        assertEquals(IconStyles.Bluetooth.DEFAULT, old.bluetooth());
        var custom = sample(Bitmap.CompressFormat.PNG);
        var opts = new IconStyles.Bluetooth(true,false,true,false,true,120,7,false);
        var edited = old.withBluetooth(opts).withImage("bluetooth","headset",custom)
                .withImage("wifi","warning",custom).withGap(23);
        var restored = IconStyles.from(Map.of(IconStyles.KEY,edited.encode()));
        assertEquals(edited,restored);
        assertEquals(opts,restored.preset(false).preset(true).bluetooth());
        assertEquals(2f,art.mark(app,restored,"bluetooth","headphones",false).aspect(),.001f);
        assertEquals(2f,art.mark(app,restored,"wifi","warning",false).aspect(),.001f);
        var reset = restored.reset("bluetooth");
        assertEquals(IconStyles.Bluetooth.DEFAULT, reset.bluetooth());
        assertNull(reset.image("bluetooth","headset"));
        assertEquals(custom,reset.image("wifi","warning"));
        assertFalse(IconStyles.valid("v1|@bt,1,1,1,1,1,300,6"));
        assertFalse(IconStyles.valid("v1|@bt,1,1,1,1,1,100,-1"));
        assertFalse(IconStyles.valid("v1|@bt,1,1,1,1,1,100,6|@bt,1,1,1,1,1,100,6"));
    }
    @Test public void airPodsAreAnOptionalHeadsetShapeAndKeepPreviouslyImportedImages() throws Exception {
        var previous = "v1|@bt,1,0,1,0,1,120,7|bluetooth,1,120,0,0,0";
        var old = IconStyles.from(Map.of(IconStyles.KEY,previous));
        assertFalse(old.bluetooth().airPods());
        assertEquals(previous,old.encode());
        var changed = old.withBluetooth(new IconStyles.Bluetooth(true,false,true,false,true,120,7,true));
        assertEquals(changed,IconStyles.from(Map.of(IconStyles.KEY,changed.encode())));
        assertTrue(changed.preset(false).preset(true).bluetooth().airPods());
        assertFalse(changed.reset("bluetooth").bluetooth().airPods());
        assertFalse(IconStyles.valid("v1|@bt,1,1,1,1,1,100,6,2"));
        var custom = sample(Bitmap.CompressFormat.PNG);
        for (String state : List.of("headphones","headphones_power")) {
            var regular = art.mark(app,old,"bluetooth",state,false);
            var pods = art.mark(app,changed,"bluetooth",state,false);
            assertNotEquals(regular.aspect(),pods.aspect(),.01f);
            for (String key : List.of("headset",state+".main")) {
                var imported = changed.withImage("bluetooth",key,custom);
                float aspect = state.endsWith("_power") ? (20 + 1.75f + 12*11f/30)/12 : 2;
                assertEquals(aspect,art.mark(app,imported,"bluetooth",state,false).aspect(),.001f);
            }
        }
        var off = changed.withBluetooth(new IconStyles.Bluetooth(false,false,true,false,true,120,7,true));
        assertEquals(art.mark(app,old,"bluetooth","idle",false).aspect(),
                art.mark(app,off,"bluetooth","headphones",false).aspect(),0);
        for (String state : List.of("idle","connected","device_power","transfer")) {
            assertEquals(art.mark(app,old,"bluetooth",state,false).aspect(),
                    art.mark(app,changed,"bluetooth",state,false).aspect(),0);
        }
    }
    @Test public void bluetoothStrokeKeepsBothCountersOpenAtStatusBarSizes() {
        var idle = art.mark(app, ios, "bluetooth", "idle", false);
        assertEquals(12f, idle.height(), 0);
        assertEquals(.594f, idle.aspect(), .001f);
        for (int h : new int[]{24, 36, 42, 84}) {
            float w = h * idle.aspect();
            for (String state : List.of("idle", "connected", "device_power", "transfer", "default")) {
                var mark = art.mark(app, ios, "bluetooth", state, false);
                float full = h * mark.aspect();
                var icon = Bitmap.createBitmap((int)Math.ceil(full), h, Bitmap.Config.ARGB_8888);
                mark.draw(new Canvas(icon), new RectF(0, 0, full, h), Color.WHITE);
                // Integrate coverage across the vertical stem, stopping short of the diagonal.
                float stroke = 0;
                for (int x = 0; x < Math.round(w * .60f); x++)
                    stroke += Color.alpha(icon.getPixel(x, (int)(h * .23f))) / 255f;
                String label = state + " at " + h + "px";
                assertEquals(label, 1.26f, stroke * idle.height() / h, .09f);
                int x = (int)(w * .65f), y = (int)(h * .28f);
                assertTrue(label, Color.alpha(icon.getPixel(x, y)) < 32);
                assertTrue(label, Color.alpha(icon.getPixel(x, h - 1 - y)) < 32);
                assertEquals(label, 255, Color.alpha(icon.getPixel((int)(w * .47f), h / 2)));
            }
        }
    }
    @Test public void bluetoothArrowsStaySeparateAndPulseWithoutDimmingTheMainGlyph() {
        var mark = art.mark(app, ios, "bluetooth", "connected", false);
        var pulse = art.mark(app, ios, "bluetooth", "transfer", false, 72, true);
        assertEquals(.9685f, mark.aspect(), .001f);
        assertEquals(mark.aspect(), pulse.aspect(), 0);
        for (int h : new int[]{36,42,84}) {
            float w = h * mark.aspect();
            var icon = Bitmap.createBitmap((int)Math.ceil(w), h, Bitmap.Config.ARGB_8888);
            var box = new RectF(0,0,w,h);
            var canvas = new Canvas(icon);
            mark.draw(canvas, box, Color.WHITE);
            int x = (int)(w - h * .125f);
            int y = (int)(h * .36f);
            assertEquals(255, Color.alpha(icon.getPixel(x, y)), 1);
            assertEquals(255, Color.alpha(icon.getPixel(x, h-1-y)), 1);
            for (int i = (int)(h*.70f); i < icon.getWidth(); i++)
                assertEquals(0, Color.alpha(icon.getPixel(i, h/2)));
            icon.eraseColor(Color.TRANSPARENT);
            pulse.draw(canvas, box, Color.WHITE);
            assertEquals(77, Color.alpha(icon.getPixel(x, y)), 1);
            assertEquals(255, Color.alpha(icon.getPixel((int)(h*.28f), h/2)));
        }
    }

    @Test public void accessorySwitchesReclaimWidthAndDoNotTurnHeadphonesIntoGenericDevices() {
        var painter = new StatusIconPainter(art,new StatusSignals(new Handler(Looper.getMainLooper()),()->{}),new StackedSignalState());
        var item = new StatusIconPainter.Item("bluetooth");
        var view = new ImageView(app);
        painter.styles=ios;
        assertNull(painter.plan(view,item,30));
        painter.bluetooth=BluetoothStateReader.Display.IDLE;
        int idle = painter.plan(view,item,30).width();
        painter.bluetooth=BluetoothStateReader.Display.connected(false,-1);
        int arrow = painter.plan(view,item,30).width();
        assertTrue(arrow>idle);
        painter.bluetooth=BluetoothStateReader.Display.connected(false,70);
        int powered = painter.plan(view,item,30).width();
        painter.styles=ios.withBluetooth(new IconStyles.Bluetooth(true,false,true,true,true,100,6,false));
        assertEquals(powered,painter.plan(view,item,30).width());
        painter.styles=ios.withBluetooth(new IconStyles.Bluetooth(true,true,false,true,true,100,6,false));
        assertEquals(arrow,painter.plan(view,item,30).width());
        painter.styles=ios.withBluetooth(new IconStyles.Bluetooth(true,false,false,true,true,100,6,false));
        assertEquals(idle,painter.plan(view,item,30).width());
        painter.bluetooth=BluetoothStateReader.Display.connected(true,0);
        var headphones = painter.plan(view,item,30);
        assertEquals(10,headphones.main().box().height(),.01);
        painter.styles=ios;
        assertTrue(painter.plan(view,item,30).width()>headphones.width());
        painter.styles=IconStyles.STOCK;
        assertNull(painter.plan(view,item,30));
    }

    @Test public void accessoryFillAndWarningRespectSystemAlphaAndContrast() throws Exception {
        var screen = Bitmap.createBitmap(600,720,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(screen);
        var bg = new Paint();
        bg.setColor(0xff151517);
        canvas.drawColor(Color.WHITE);
        canvas.drawRect(300,0,600,720,bg);
        int index = 0;
        for (String state : List.of("idle","connected","device_power","headphones","headphones_power",
                "headphones_power","transfer","3","warning")) {
            for (int i=0; i<2; i++) {
                var mark=art.mark(app,ios,index>=7?"wifi":"bluetooth",state,false,index==5?15:72,false);
                assertNotNull(mark);
                float x=150+300*i,y=40+80*index,h=mark.height()*5,w=h*mark.aspect();
                mark.draw(canvas,new RectF(x-w/2,y-h/2,x+w/2,y+h/2),i==0?Color.BLACK:Color.WHITE);
            }
            index++;
        }
        var dir=new java.io.File("build/status-bluetooth");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try(var stream=new java.io.FileOutputStream(new java.io.File(dir,"symbols.png"))) {
            assertTrue(screen.compress(Bitmap.CompressFormat.PNG,100,stream));
        }
        var icon=Bitmap.createBitmap(120,84,Bitmap.Config.ARGB_8888);
        var target = new Canvas(icon);
        for (int percent : new int[]{0,15,20,21,72,100}) {
            icon.eraseColor(Color.TRANSPARENT);
            var mark=art.mark(app,ios,"bluetooth","headphones_power",false,percent,false);
            float right = mark.aspect()*60;
            mark.draw(target,new RectF(0,0,right,60),0x80ffffff);
            int bottom = icon.getPixel((int)right-11,52);
            assertEquals(percent==0?0:128,Color.alpha(bottom),1);
            if(percent>0)assertEquals(percent<=20,Color.green(bottom)<150);
            assertEquals(percent==100?128:0,Color.alpha(icon.getPixel((int)right-11,14)),1);
        }
        icon.eraseColor(Color.TRANSPARENT);
        var warning=art.mark(app,ios,"wifi","warning",false);
        assertEquals(art.mark(app,ios,"wifi","3",false).aspect(),warning.aspect(),0);
        warning.draw(target,new RectF(0,0,84,60),0x80ffffff);
        assertEquals(128,Color.alpha(icon.getPixel(42,16)),1);
        assertEquals(38,Color.alpha(icon.getPixel(21,10)),1);
        // The new full-height stem ends at 43 px, followed by a distinct round dot.
        assertEquals(128,Color.alpha(icon.getPixel(42,40)),1);
        assertEquals(0,Color.alpha(icon.getPixel(42,46)));
        assertEquals(128,Color.alpha(icon.getPixel(42,55)),1);
    }

    @Test public void hardwareDrawingReusesEachIconsRecordingWhileChangingTintAlpha() {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.wifiLevel = 3;
        var painter = new StatusIconPainter(art, signals, new StackedSignalState());
        painter.styles = ios.flag(MERGE,false);
        var item = new StatusIconPainter.Item("wifi");
        var view = new ImageView(app);
        var plan = painter.prepared(view,item,32);
        RenderNode row = new RenderNode("row");
        row.setPosition(0,0,100,32);
        for (int alpha : new int[]{255, 190, 0, 255}) {
            item.setTint(Color.argb(alpha,255,255,255),true);
            var canvas = row.beginRecording();
            try { assertTrue(painter.draw(canvas,view,item,plan)); }
            finally { row.endRecording(); }
            assertSame(plan,item.recorded);
            assertEquals(alpha / 255f,item.node.getAlpha(),.001);
            assertTrue(item.node.hasDisplayList());
        }
        item.release();
        assertNull(item.node);
        assertNull(item.cached);
    }
    @Test public void batteryCompositesOnceAtItsActualBoundsIncludingImportedLayers() throws Exception {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.battery = BatteryState.of(50, false, false);
        var painter = new StatusIconPainter(art, signals, new StackedSignalState());
        painter.styles = ios.withStyle("battery", new IconStyles.Style(true, 175, -8, -8, -8))
                .withImage("battery", "charging.fill", sample(Bitmap.CompressFormat.PNG));
        var item = new StatusIconPainter.Item("battery");
        var view = new View(app);
        var plan = painter.prepared(view, item, 24);
        var b = plan.main().box();
        assertTrue(b.x() < 0 && b.y() < 0);
        var row = new RenderNode("row");
        row.setPosition(0, 0, 100, 32);
        item.setTint(0xccffffff, false);
        item.batteryDark = 1;
        for (boolean imported : new boolean[]{false, true, false}) {
            signals.battery = BatteryState.of(50, imported, false);
            item.recorded = null;
            var canvas = row.beginRecording();
            try { assertTrue(painter.draw(canvas, view, item, plan)); }
            finally { row.endRecording(); }
            assertTrue(item.node.getUseCompositingLayer());
            assertEquals(.8f, item.node.getAlpha(), .001);
            assertEquals(imported ? 0x4dffffff : 0x80ffffff, item.batteryMotion.colors().track());
            assertTrue(item.node.getLeft() <= b.x() && item.node.getTop() <= b.y());
            assertTrue(item.node.getRight() >= b.x() + b.width());
            assertTrue(item.node.getBottom() >= b.y() + b.height());
        }
        item.release();
        assertNull(item.batteryMotion);
    }
    private Bitmap batterySample(IconStyles style, TypographySettings settings, int percent,
                                 boolean charging, boolean saver, int tint) {
        var image = Bitmap.createBitmap(128,60,Bitmap.Config.ARGB_8888);
        assertTrue(art.battery(app,new Canvas(image),style,new RectF(0,0,128,60),
                tint,percent,charging,saver,settings));
        return image;
    }
    @Test public void hideOverridesIosNumbersUntilTheMasterIsOffAndPreservesImportedArtwork() throws Exception {
        var hide = TypographySettings.from(Map.of("enabled",true,"hide_inside_text",true));
        var paused = TypographySettings.from(Map.of("enabled",false,"hide_inside_text",true));
        var normal = TypographySettings.defaults();
        var plain = ios.flag(NUMBER,false);
        for (int tint : new int[]{Color.BLACK,Color.WHITE,0x80ffffff}) {
            for (int percent : new int[]{15,42,68,86,100}) {
                boolean charging = percent >= 86, saver = percent == 42;
                var without = batterySample(plain,normal,percent,charging,saver,tint);
                var with = batterySample(ios,normal,percent,charging,saver,tint);
                assertFalse(with.sameAs(without));
                assertTrue(without.sameAs(batterySample(ios,hide,percent,charging,saver,tint)));
                assertTrue(with.sameAs(batterySample(ios,paused,percent,charging,saver,tint)));
                assertTrue(without.sameAs(batterySample(plain,paused,percent,charging,saver,tint)));
            }
        }
        var custom = ios.withImage("battery","normal.fill",sample(Bitmap.CompressFormat.PNG));
        assertFalse(batterySample(custom,normal,68,false,false,Color.BLACK)
                .sameAs(batterySample(custom,hide,68,false,false,Color.BLACK)));
    }
    @Test public void combinedPreviewAlsoHonoursHideWhenDemonstratingIosOnStock() {
        var hide = TypographySettings.from(Map.of("enabled",true,"hide_inside_text",true));
        var expected = Bitmap.createBitmap(460,80,Bitmap.Config.ARGB_8888);
        var actual = Bitmap.createBitmap(460,80,Bitmap.Config.ARGB_8888);
        for (var style : List.of(ios,IconStyles.STOCK)) {
            var plain = style.withStyle("battery",style.style("battery").ios(true)).flag(NUMBER,false);
            for (int power=0; power<BatteryPreview.SAMPLES.size(); power++) {
                expected.eraseColor(Color.TRANSPARENT);
                actual.eraseColor(Color.TRANSPARENT);
                art.preview(app,new Canvas(expected),plain,TypographySettings.defaults(),230,40,3.5f,
                        Color.WHITE,IconArtwork.SignalPreview.DUAL,"Wi-Fi",power);
                art.preview(app,new Canvas(actual),style,hide,230,40,3.5f,
                        Color.WHITE,IconArtwork.SignalPreview.DUAL,"Wi-Fi",power);
                assertTrue(expected.sameAs(actual));
            }
        }
    }
    @Test public void batteryWithoutDigitsUsesOneBorderlessTrackAtAllLevels() {
        var image = Bitmap.createBitmap(128,60,Bitmap.Config.ARGB_8888);
        var plain = ios.flag(NUMBER,false);
        for (int color : new int[]{Color.BLACK, Color.WHITE}) for (int percent : new int[]{0,50,100}) {
            image.eraseColor(Color.TRANSPARENT);
            assertTrue(art.battery(app,new Canvas(image),plain,new RectF(0,0,128,60),
                    color,percent,false,false,com.howard.batterypercentweight.TypographySettings.defaults()));
            for (int x : new int[]{30,86}) {
                int expected = x < 116f*percent/100 ? 255 : percent <= 20 || color == Color.BLACK ? 77 : 128;
                for (int y : new int[]{2,30,57}) assertEquals(expected,Color.alpha(image.getPixel(x,y)));
            }
            assertEquals(0, Color.alpha(image.getPixel(118,30)));
        }
        image.recycle();
    }
    @Test public void batteryAndImportedColorKeepExactlyOneLayerOfOpacity() throws Exception {
        var bitmap = Bitmap.createBitmap(128,60,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        var target = new RectF(0,0,128,60);
        var settings = com.howard.batterypercentweight.TypographySettings.defaults();
        for (int percent : new int[]{15,40,86,100}) {
            bitmap.eraseColor(Color.TRANSPARENT);
            assertTrue(art.battery(app,canvas,ios,target,0x80ffffff,percent,percent>50,percent==40,settings));
            // Digits can be transparent or opaque. Test the opaque fill and the
            // translucent track separately, outside the text and bolt.
            assertEquals(128, Color.alpha(bitmap.getPixel(13,30)), 1.0);
            int trackAlpha = percent == 40 ? 64 : 39;
            assertEquals(percent == 100 ? 128 : trackAlpha, Color.alpha(bitmap.getPixel(109,30)), 1.0);
            for (int y=7; y<53; y++) for(int x=13;x<103;x++)
                assertTrue(Color.alpha(bitmap.getPixel(x,y)) <= 129);
        }
        bitmap.eraseColor(Color.TRANSPARENT);
        var original = sample(Bitmap.CompressFormat.PNG);
        art.draw(canvas,art.bitmap(original),target,0x80ffffff,original);
        assertEquals(128,Color.alpha(bitmap.getPixel(40,30)),1.0);
        assertTrue(Color.red(bitmap.getPixel(40,30)) > 240);
        assertTrue(Color.green(bitmap.getPixel(40,30)) < 10);
    }
    private static IconStyles.Image sample(Bitmap.CompressFormat format) throws IOException {
        var source = Bitmap.createBitmap(720, 360, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.MAGENTA);
        var buffer = new ByteArrayOutputStream();
        assertTrue(source.compress(format, 100, buffer));
        return IconImport.read(new ByteArrayInputStream(buffer.toByteArray()), false);
    }

    @Test public void presetDoesNotOverwriteUserImagesGeometryOrOrder() throws Exception {
        var size = new IconStyles.Style(false, 120, -1, 2, -3);
        var edit = IconStyles.STOCK.withStyle("wifi", size).withImage("wifi", "1", sample(Bitmap.CompressFormat.PNG));
        var preset = edit.preset(true);
        assertEquals(size.ios(true), preset.style("wifi"));
        assertEquals(edit.images(), preset.images());
        assertEquals(edit, preset.preset(false));
        assertEquals(EnumSet.allOf(IconStyles.Flag.class), preset.flags());
        assertTrue(StatusIconConfig.validValue(IconStyles.KEY, preset.encode()));
        var prefs = Map.of(IconStyles.KEY, preset.encode(), IconOrder.KEY, "v1|bluetooth|wifi");
        assertEquals(preset, IconStyles.from(prefs));
        assertEquals("v1|bluetooth|wifi", StatusIconConfig.from(prefs).order().encode());
        assertEquals(IconStyles.STOCK, IconStyles.from(Map.of()));
        assertNull(preset.reset("wifi").image("wifi", "1"));
        assertTrue(preset.reset("wifi").style("battery").ios());
        assertFalse(preset.reset("stacked_mobile").has(STACK));
        assertFalse(preset.flag(STACK, false).style("stacked_mobile").ios());
        assertTrue(IconStyles.STOCK.flag(STACK, true).style("stacked_mobile").ios());
    }
    @Test public void invalidOrOversizedDataCannotReachTheRenderer() {
        for (String invalid : List.of("v2", "v1|wifi,1,250,0,0,0", "v1|clock,1,100,0,0,0",
                "v1|wifi/5,1,xx", "v1|mobile/4,0,ab", "v1|../path,1,90,0,0,0", "v1|wifi,1,80,25,0,0",
                "v1|" + "a".repeat(IconStyles.MAX_LENGTH))) {
            assertFalse(IconStyles.valid(invalid));
            assertEquals(IconStyles.STOCK, IconStyles.from(Map.of(IconStyles.KEY, invalid)));
        }
        assertThrows(IOException.class, () -> IconImport.read(new ByteArrayInputStream(new byte[42]), false));
    }
    @Test public void importsAreStateSpecificAndCanKeepOriginalColorsOrFollowTint() throws Exception {
        for (var format : List.of(Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.WEBP_LOSSLESS)) {
            var custom = sample(format);
            var edit = ios.withImage("wifi", "2", custom);
            var image = art.bitmap(edit.image("wifi", "2"));
            assertEquals(128, image.getWidth());
            assertEquals(64, image.getHeight());
            assertSame(art.mark(app, ios, "wifi", "1", false), art.mark(app, edit, "wifi", "1", false));
            var output = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888);
            var rect = new RectF(0, 0, 40, 20);
            art.draw(new Canvas(output), image, rect, Color.GREEN, custom);
            assertTrue(Color.red(output.getPixel(20, 10)) > 240);
            art.draw(new Canvas(output), image, rect, Color.GREEN, new IconStyles.Image(custom.encoded(), true));
            assertEquals(Color.GREEN, output.getPixel(20, 10));
        }
    }
    @Test public void checksAllBundledLevelsAndAllBatteryStates() {
        for (String slot : List.of("mobile","wifi","stacked_mobile","network","volume","airplane","vpn","location",
                "rotate","alarm_clock","bluetooth","tty","zen","cast","mute","call_forward"))
            for (String key : IconStyles.states(slot)) {
                if (!"vibrate".equals(key)) assertNotNull(slot + "/" + key, art.mark(app, ios, slot, key, false));
            }
        assertNull(art.mark(app, ios, "vendor_unknown", "default", false));
        var settings = com.howard.batterypercentweight.TypographySettings.defaults();
        assertEquals("charging", BatteryState.of(5, true, true).artwork());
        assertEquals("lowpower", BatteryState.of(5, true, true).palette());
        assertEquals("lowpower", BatteryState.of(5, false, true).palette());
        assertEquals("low", BatteryState.of(20, false, false).palette());
        assertEquals("normal", BatteryState.of(21, false, false).palette());
        var output = Bitmap.createBitmap(96, 45, Bitmap.Config.ARGB_8888);
        var rect = new RectF(0, 0, 96, 45);
        for (int color : new int[]{Color.WHITE, Color.BLACK}) for (int state = 0; state < 3; state++) {
            for (int i = 0; i <= 100; i++)
                assertTrue(art.battery(app, new Canvas(output), ios, rect, color, i, state == 1, state == 2, settings));
            assertTrue(art.battery(app, new Canvas(output), ios.flag(NUMBER, false), rect, color, 45, state == 1, state == 2, settings));
        }
    }
    @Test public void fourBadgesAreIndependentAndPreserveSignalAndRoaming() {
        var cases = Map.of(NO_TYPE,"mobile_type_image", NO_MOBILE_DATA,"data_inout", NO_WIFI_VERSION,"wifi_left_tv",
                NO_WIFI_DATA,"wifi_inout");
        cases.forEach((flag, name) -> {
            var styles = IconStyles.STOCK.flag(flag, true);
            cases.forEach((other, id) -> assertEquals(flag == other, StatusStyleHooks.omit(styles, id)));
        });
        assertFalse(StatusStyleHooks.omit(ios, "mobile_roaming"));
        assertFalse(StatusStyleHooks.omit(ios, "wifi_signal"));
        assertTrue(StatusStyleHooks.omit(ios, "mobile_type_text"));
        assertTrue(StatusStyleHooks.omit(ios, "wifi_left"));
    }
    @Test @SuppressWarnings("deprecation") public void selectedStockSignalUsesOemSingleResourceAndHonorsStateImageFirst() throws Exception {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.data = signals.slotTwo = 8;
        signals.slotOne = 7;
        signals.activeIds = Set.of(7, 8);
        signals.source = 1;
        var model = new StackedSignalState();
        model.accept("getDualSim", new Dual());
        var painter = new StatusIconPainter(art, signals, model);
        var source = app.getResources();
        var lookups = new ArrayList<String>();
        var resources = new android.content.res.Resources(source.getAssets(), source.getDisplayMetrics(), source.getConfiguration()) {
            @Override public int getIdentifier(String name, String type, String pkg) {
                if (!"com.android.systemui".equals(pkg) || !"drawable".equals(type)) return 0;
                lookups.add(name);
                return "stat_signal_signal_lte_single_1_os17".equals(name) ? android.R.drawable.ic_menu_call : 0;
            }
        };
        var view = new android.widget.FrameLayout(app) {
            @Override public android.content.res.Resources getResources() { return resources; }
        };
        var item = new StatusIconPainter.Item("stacked_mobile");
        var nativePlan = painter.plan(view, item, 24);
        assertEquals("mobile", nativePlan.main().slot());
        assertNotNull(nativePlan.main().mark());
        assertEquals(List.of("stat_signal_signal_lte_single_1_os17"), lookups);
        signals.source = 2;
        var custom = sample(Bitmap.CompressFormat.PNG);
        for (var style : List.of(IconStyles.STOCK, ios)) {
            painter.styles = style.withImage("mobile", "4", custom);
            var single = painter.plan(view, item, 24).main();
            assertEquals("4", single.state());
            var bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888);
            single.mark().draw(new Canvas(bitmap), new RectF(0,0,40,20), Color.BLACK);
            assertEquals(Color.MAGENTA, bitmap.getPixel(20, 10));
        }
        assertEquals(1, lookups.size());
    }

    @Test public void selectedSimUsesSingleArtworkWithoutChangingDataOrWifiRoute() throws Exception {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.data = signals.slotTwo = 8;
        signals.voice = signals.slotOne = 7;
        signals.activeIds = Set.of(8, 7);
        signals.route = StatusRoutes.Path.CELLULAR;
        signals.wifiLevel = 2;
        var model = new StackedSignalState();
        model.accept("getDualSim", new Dual());
        model.accept("getNetworkTypeTextInfo", new Network());
        var painter = new StatusIconPainter(art, signals, model);
        var mobile = new android.widget.FrameLayout(app);
        var wifi = new android.widget.FrameLayout(app);
        var group = new android.widget.FrameLayout(app);
        group.addView(mobile);
        group.addView(wifi);
        var item = new StatusIconPainter.Item("stacked_mobile");
        var wireless = new StatusIconPainter.Item("wifi");
        painter.items.put(mobile, item);
        painter.items.put(wifi, wireless);
        signals.source = 1;
        assertTrue(painter.active("stacked_mobile"));
        painter.styles = ios;
        for (int source : List.of(1, 2, 3, 4)) {
            signals.source = source;
            String state = source % 2 == 1 ? "1" : "4";
            for (var path : List.of(StatusRoutes.Path.CELLULAR, StatusRoutes.Path.WIFI, StatusRoutes.Path.NONE)) {
                signals.route = path;
                var plan = painter.plan(mobile, item, 24);
                assertEquals("mobile", plan.main().slot());
                assertEquals(state, plan.main().state());
                if (path == StatusRoutes.Path.NONE) assertNull(plan.network());
                else assertEquals(path == StatusRoutes.Path.WIFI ? "2" : "5GA", plan.network().state());
                if (path == StatusRoutes.Path.WIFI) assertSame(StatusIconPainter.Plan.HIDDEN, painter.plan(wifi, wireless, 24));
            }
        }
        signals.source = 0;
        assertEquals("4-1", painter.plan(mobile, item, 24).main().state());
        signals.source = 3;
        signals.voice = -1;
        assertEquals("4-1", painter.plan(mobile, item, 24).main().state());
        signals.source = 1;
        signals.airplane = true;
        assertSame(StatusIconPainter.Plan.HIDDEN, painter.plan(mobile, item, 24));
    }

    @Test public void dataCardDeterminesTheUpperRow() throws Exception {
        var models = new StackedSignalState();
        assertTrue(models.accept("getDualSim", new Dual()));
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.data = 8;
        assertEquals("4-1", models.strength(signals).key());
        signals.data = 7;
        assertEquals("1-4", models.strength(signals).key());
        assertFalse(models.accept("getDualSim", new Dual()));
        assertTrue(models.accept("getNetworkTypeTextInfo", new Network()));
        assertEquals("5GA", models.type);
        assertTrue(models.accept("getDualSim", null));
        assertNull(models.strength(signals));
        assertNull(signals.pair(1, -1, 2, 3));
        assertEquals("5G+", StatusSignals.label("5G plus"));
    }
    static final class Dual {
        final int primarySubId = 7, secondarySubId = 8;
        Signal getPrimary() { return new Signal(1); }
        Signal getSecondary() { return new Signal(4); }
    }
    record Signal(int level) { int getLevel() { return level; } }
    static final class Network {
        Network getNetworkTypeText() { return this; }
        String getName() { return "5G A"; }
    }
    record OemType(String name, String suffix) {
        OemType getNetworkTypeText() { return this; }
        String getName() { return name; }
        String getPrefix() { return "5G"; }
        String getSuffix() { return suffix; }
    }
    record NameOnlyType(String name) {
        NameOnlyType getNetworkTypeText() { return this; }
        String getName() { return name; }
    }
    @Test public void legacyModelsUseTheSameDisplayLabelsAsThePrefixAndSuffixModels() throws Exception {
        var model = new StackedSignalState();
        for (var entry : Map.of("5G_PLUS", "5G", "5Ge", "5G", "5GSA", "5G", "5G+", "5G+",
                "5GE", "5GE", "5GUWB", "5GUW", "5GUC", "5GUC", "5GBasic", "5G").entrySet()) {
            model.accept("getNetworkTypeTextInfo", new NameOnlyType(entry.getKey()));
            assertEquals(entry.getValue(), model.type);
        }
    }
    @Test public void visibleSuffixTakesPrecedenceOverInternalCarrierNames() throws Exception {
        var model = new StackedSignalState();
        for (var entry : Map.of("5G_PLUS", "", "5G+", "+", "5GA", "A", "5GUWB", "UW", "5GSA", "").entrySet()) {
            model.accept("getNetworkTypeTextInfo", new OemType(entry.getKey(), entry.getValue()));
            assertEquals("5G" + entry.getValue(), model.type);
        }
        assertTrue(model.accept("getNetworkTypeTextInfo", null));
        assertNull(model.type);
    }
    @Test public void hidingAnInactiveArrowLeavesTheStockStackAndTypeInPlace() throws Exception {
        var model = new StackedSignalState();
        model.accept("getDualSim", new Dual());
        model.accept("getNetworkTypeTextInfo", new OemType("5GA", "A"));
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        var painter = new StatusIconPainter(art, signals, model);
        painter.styles = IconStyles.STOCK.flag(NO_MOBILE_DATA, true);
        var item = new StatusIconPainter.Item("stacked_mobile");
        assertNull(painter.plan(new android.widget.FrameLayout(app), item, 24));
    }
    @Test public void composeArrowTogglePreservesTheLatestNativeResource() throws Exception {
        var model = new StackedSignalState();
        model.bindArrows(app.getClassLoader());
        assertEquals(41, model.visibleActivity(41));
        assertTrue(model.handlesArrows());
        model.hideArrows(true);
        model.accept("getActivityIndicatorIconResId", 42);
        assertEquals(0, model.visibleActivity(model.activity));
        model.hideArrows(false);
        assertEquals(42, model.visibleActivity(model.activity));
    }
    @Test public void mergedNetworkKeepsTheOemLabelAndSpacingUntilWifiTakesOver() throws Exception {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        signals.data = 8;
        signals.battery = BatteryState.of(68, false, false);
        signals.route = StatusRoutes.Path.CELLULAR;
        signals.wifiLevel = 3;
        var model = new StackedSignalState();
        model.accept("getDualSim", new Dual());
        model.accept("getNetworkTypeTextInfo", new Network());
        var painter = new StatusIconPainter(art, signals, model);
        painter.styles = ios;
        var group = new android.widget.FrameLayout(app);
        var mobile = new android.widget.FrameLayout(app);
        var wifi = new android.widget.FrameLayout(app);
        group.addView(mobile);
        group.addView(wifi);
        var signalItem = new StatusIconPainter.Item("stacked_mobile");
        var wifiItem = new StatusIconPainter.Item("wifi");
        painter.items.put(mobile, signalItem);
        painter.items.put(wifi, wifiItem);
        var battery = painter.plan(new ImageView(app), new StatusIconPainter.Item("battery"), 24);
        var original = painter.plan(mobile, signalItem, 24);
        painter.styles = ios.withLettering(new IconStyles.Lettering(100,590,150,0,100,0,10));
        var wide = painter.plan(mobile, signalItem, 24);
        assertTrue(wide.width() > original.width());
        assertEquals(original.main().box(), wide.main().box());
        assertEquals(original.network().box().height(), wide.network().box().height(), 0);
        assertEquals(6, wide.network().box().x() - wide.main().box().rect().right, .51);
        assertEquals(6, wide.width() - wide.network().box().rect().right + battery.main().box().x(), .51);
        painter.styles = ios;
        for (boolean connected : List.of(false, true)) {
            signals.route = connected ? StatusRoutes.Path.WIFI : StatusRoutes.Path.CELLULAR;
            signalItem.changed();
            var plan = painter.prepared(mobile, signalItem, 24);
            assertSame(StatusIconPainter.Plan.HIDDEN, painter.plan(wifi, wifiItem, 24));
            assertEquals("4-1", plan.main().state());
            assertEquals(connected ? "wifi" : "network", plan.network().slot());
            assertEquals(connected ? "3" : "5GA", plan.network().state());
            assertNotNull(plan.network().mark());
            assertEquals(6, plan.network().box().x() - plan.main().box().rect().right, .51);
            assertEquals(6, plan.width() - plan.network().box().rect().right + battery.main().box().x(), .51);
            assertNotNull(signalItem.fit);
            signalItem.single(mobile, true);
            var kept = signalItem.displayed(plan);
            assertSame(kept, signalItem.displayed(plan));
            assertEquals(connected ? "wifi" : "stacked_mobile", kept.main().slot());
            assertEquals(connected ? "3" : "4-1", kept.main().state());
            assertNull(kept.network());
            assertEquals(plan.width(), kept.width());
            assertEquals(6, kept.width() - kept.main().box().rect().right + battery.main().box().x(), .51);
            assertSame(plan, painter.prepared(mobile, signalItem, 24));
            signalItem.single(mobile, false);
            assertSame(plan, signalItem.displayed(plan));
        }
        painter.styles = ios.withStyle("wifi", new IconStyles.Style(true, 100, -2, 3, 0));
        var custom = painter.plan(mobile, signalItem, 24);
        assertEquals(4, custom.network().box().x() - custom.main().box().rect().right, .51);
        assertEquals(9, custom.width() - custom.network().box().rect().right + battery.main().box().x(), .51);
        painter.display = StatusIconConfig.from(Map.of("enabled",true,"hidden.wifi",true));
        assertNull(painter.plan(mobile,signalItem,24).network());
        painter.display = StatusIconConfig.from(Map.of("enabled",true,"hidden.stacked_mobile",true));
        assertEquals("wifi",painter.plan(wifi,wifiItem,24).main().slot());
        painter.display = StatusIconConfig.from(Map.of("enabled",true,"shade_only.wifi",true));
        assertNull(painter.plan(mobile,signalItem,24).network());
        assertEquals("wifi",painter.plan(wifi,wifiItem,24).main().slot());
        signals.route = StatusRoutes.Path.CELLULAR;
        painter.display = StatusIconConfig.from(Map.of("enabled",true,"hidden.network",true,"keyguard_follow",false));
        assertNull(painter.plan(mobile,signalItem,24).network());
        signalItem.keyguard = true;
        assertEquals("network",painter.plan(mobile,signalItem,24).network().slot());
        signals.route = StatusRoutes.Path.WIFI;
        group.removeView(mobile);
        assertEquals("wifi", painter.plan(wifi, wifiItem, 24).main().slot());
    }
    @Test public void ringerChecksOnlyOnChangesAndLeavesAnUnsupportedVariantNative() {
        int[] updates = {0};
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> fail("network"),
                () -> fail("power"), () -> updates[0]++);
        var painter = new StatusIconPainter(art, signals, new StackedSignalState());
        painter.styles = ios;
        var item = new StatusIconPainter.Item("volume");
        var host = new ImageView(app);
        assertNull(painter.prepared(host, item, 30));
        signals.ringerMode(android.media.AudioManager.RINGER_MODE_SILENT);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        var mute = painter.prepared(host, item, 30);
        assertEquals("mute", mute.main().state());
        signals.ringerMode(android.media.AudioManager.RINGER_MODE_SILENT);
        assertSame(mute, painter.prepared(host, item, 30));
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, updates[0]);
        signals.ringerMode(android.media.AudioManager.RINGER_MODE_VIBRATE);
        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(2, updates[0]);
        item.changed();
        assertNull(painter.prepared(host, item, 30));
    }
    @Test public void aVendorSlotCanResizeAndRestoreWithoutAnIosEquivalent() {
        var signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
        var painter = new StatusIconPainter(art, signals, new StackedSignalState());
        var item = new StatusIconPainter.Item("another_slot");
        item.naturalWidth = 20;
        var host = new ImageView(app);
        assertNull(painter.plan(host, item, 30));
        painter.styles = ios.withStyle(item.slot, new IconStyles.Style(false, 125, 2, 3, -1));
        var plan = painter.plan(host, item, 30);
        assertEquals(30, plan.width());
        assertEquals(2, plan.main().box().x(), .01);
        assertEquals(14, plan.main().box().rect().centerY(), .01);
        painter.styles = painter.styles.reset(item.slot);
        assertNull(painter.plan(host, item, 30));
    }
}
