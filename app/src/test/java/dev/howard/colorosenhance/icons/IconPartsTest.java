package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.widget.FrameLayout;
import com.howard.batterypercentweight.TypographySettings;
import java.io.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconPartsTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final IconArtwork art = new IconArtwork(null);
    private final TypographySettings normal = TypographySettings.defaults();
    private static IconStyles.Image svg(String name, boolean tint) throws Exception {
        try (var in = IconPartsTest.class.getResourceAsStream("/icon-parts/" + name + ".svg")) {
            assertNotNull(name, in);
            return IconImport.read(in, tint);
        }
    }
    private static IconStyles battery() throws Exception {
        return IconStyles.STOCK.withImage("battery","shell",svg("battery-shell",true))
                .withImage("battery","fill",svg("battery-fill",true))
                .withImage("battery","bolt",svg("battery-bolt",false));
    }
    private static IconStyles bluetooth() throws Exception {
        return IconStyles.STOCK.withImage("bluetooth","main",svg("bluetooth-main",false))
                .withImage("bluetooth","headset",svg("bluetooth-headset",false))
                .withImage("bluetooth","arrows",svg("bluetooth-arrows",true))
                .withImage("bluetooth","shell",svg("accessory-shell",true))
                .withImage("bluetooth","fill",svg("accessory-fill",true));
    }

    @Test public void oldWholeImagesAreDiscardedWithoutResettingOtherPreferences() throws Exception {
        var img = svg("battery-fill", false);
        var keep = IconStyles.STOCK.preset(true).withGap(18).withImage("wifi", "warning", img)
                .withStyle("dynamic_info", new IconStyles.Style(false,110,0,0,1));
        String raw = keep.encode();
        for (String key : List.of("battery/normal","battery/charging","bluetooth/headphones_power",
                "bluetooth/default","dynamic_info/default")) raw += "|" + key + ",1," + img.encoded();
        assertTrue(IconStyles.valid(raw));
        assertEquals(keep, IconStyles.from(Map.of(IconStyles.KEY, raw)));
        assertFalse(IconStyles.valid(raw + "|bluetooth/idle.bolt,1," + img.encoded()));
        assertThrows(IllegalArgumentException.class, () -> keep.withImage("dynamic_info","default",img));
        assertThrows(IllegalArgumentException.class, () -> keep.withImage("battery","charging",img));
        assertThrows(IllegalArgumentException.class, () -> keep.withImage("bluetooth","transfer",img));
    }

    @Test public void dynamicInformationKeepsNativeDrawingAndLiveMeasurements() {
        var painter = new StatusIconPainter(art, new StatusSignals(new android.os.Handler(android.os.Looper.getMainLooper()), () -> {}), new StackedSignalState());
        var item = new StatusIconPainter.Item("dynamic_info");
        var host = new FrameLayout(app);
        assertNull(painter.prepared(host,item,24));
        painter.styles = IconStyles.STOCK.withStyle(item.slot,new IconStyles.Style(false,125,1,2,1));
        item.naturalWidth = 32;
        var first = painter.prepared(host,item,24);
        assertSame(host,first.main().original());
        assertNull(first.main().mark());
        assertNull(item.cached);
        item.naturalWidth = 64;
        assertEquals(40, painter.prepared(host,item,24).width()-first.width());
    }

    @Test public void fullInheritsChargingPartsBeforeSharedPartsWhilePauseStaysIndependent() throws Exception {
        var shared = battery();
        var custom = svg("battery-fill",false);
        var configured = shared.withImage("battery","charging.fill",custom);
        assertEquals(custom,IconParts.resolve(configured,"battery","full","fill"));
        assertEquals(shared.image("battery","fill"),IconParts.resolve(configured,"battery","paused","fill"));
        var full = configured.withImage("battery","full.fill",shared.image("battery","fill"));
        assertEquals(shared.image("battery","fill"),IconParts.resolve(full,"battery","full","fill"));
        assertEquals(configured,full.withImage("battery","full.fill",null));
    }

    @Test public void overridesRoundTripAndRemovalOnlyAffectsOnePart() throws Exception {
        for (String slot : List.of("battery","bluetooth")) {
            var shared = slot.equals("battery") ? battery() : bluetooth();
            var edited = shared;
            for (String state : IconStyles.states(slot)) {
                for (String part : IconParts.parts(slot,state)) {
                    if (part.equals("bolt")) continue;
                    var original = IconParts.resolve(shared,slot,state,part);
                    assertNotNull(original);
                    var custom = original.withTint(!original.tint());
                    String key = state + "." + part;
                    var changed = shared.withImage(slot,key,custom);
                    assertEquals(custom,IconParts.resolve(changed,slot,state,part));
                    assertEquals(shared,changed.withImage(slot,key,null));
                    edited = edited.withImage(slot,key,custom);
                }
            }
            assertEquals(edited,IconStyles.from(Map.of(IconStyles.KEY, edited.encode())));
            assertEquals(edited.images(),edited.preset(true).preset(false).images());
            assertEquals(edited.images().size(),IconStyleCatalog.sample(edited,slot).count());
            assertEquals(IconStyles.STOCK,edited.reset(slot));
        }
    }

    private Bitmap cell(IconStyles s, int level, boolean charging, boolean saver, int ink) {
        var out = Bitmap.createBitmap(320,150, Bitmap.Config.ARGB_8888);
        assertTrue(art.battery(app,new Canvas(out),s,new RectF(0,0,320,150),ink,level,charging,saver,normal));
        return out;
    }
    @Test public void cellTextureRevealsInsteadOfStretchingAndTrackKeepsAlpha() throws Exception {
        var style = battery().withImage("battery","normal.fill",svg("battery-fill",false));
        var half = cell(style,50,false,false,Color.WHITE);
        var high = cell(style,80,false,false,Color.WHITE);
        assertEquals(half.getPixel(96,72),high.getPixel(96,72));
        assertNotEquals(Color.WHITE,half.getPixel(96,72));
        assertEquals(0x80ffffff,half.getPixel(186,72));
        assertEquals(255,Color.alpha(high.getPixel(186,72)));
        assertEquals(128,Color.alpha(cell(style,80,false,false,0x80ffffff).getPixel(96,72)));
        assertEquals(0xffff453a,cell(style,20,false,false,Color.WHITE).getPixel(32,70));
        assertEquals(0xffff453a,cell(style,1,false,false,Color.WHITE).getPixel(19,70));
        assertNotEquals(0xffff453a,cell(style,0,false,false,Color.WHITE).getPixel(19,70));
        assertEquals(0x80ffffff,cell(style,99,false,false,Color.WHITE).getPixel(270,70));
        assertEquals(0xffffcc00,cell(style,62,false,true,Color.WHITE).getPixel(75,70));
        assertEquals(0xff30d158,cell(style,62,true,false,Color.WHITE).getPixel(75,70));
        assertEquals(0xffffcc00,cell(style,62,true,true,Color.WHITE).getPixel(75,70));
        assertEquals(0xffffcc00,cell(style,62,true,true,Color.WHITE).getPixel(145,75));
        assertEquals(0x80ffffff,cell(style,21,false,false,Color.WHITE).getPixel(86,72));
        assertEquals(Color.WHITE,cell(style,100,false,false,Color.WHITE).getPixel(305,72));
    }

    @Test public void stockFallbackAndNumberingRespectTheActualState() throws Exception {
        var styles = IconStyles.STOCK.withImage("battery","charging.shell",svg("battery-shell",true));
        var signals = new StatusSignals(new android.os.Handler(android.os.Looper.getMainLooper()), () -> {});
        var painter = new StatusIconPainter(art, signals, new StackedSignalState());
        painter.styles = styles;
        var item = new StatusIconPainter.Item("battery");
        var host = new FrameLayout(app);
        signals.battery = BatteryState.of(50, false, false);
        assertNull(painter.plan(host,item,24));
        signals.battery = BatteryState.of(50, true, false);
        assertNotNull(painter.plan(host,item,24));
        var numbered = styles.flag(IconStyles.Flag.NUMBER,true);
        assertFalse(cell(styles,50,true,false,Color.WHITE).sameAs(cell(numbered,50,true,false,Color.WHITE)));
        assertEquals("charging",IconStyleCatalog.sample(styles,"battery").state());
        assertEquals("原厂",IconStyleCatalog.source(styles,"battery","normal"));
    }

    private Bitmap accessory(IconStyles style, String state, int level, boolean pulse) {
        var mark = art.mark(app,style,"bluetooth",state,false,level,pulse);
        float w = mark.aspect()*mark.height()*10;
        var out = Bitmap.createBitmap((int)Math.ceil(w), (int)(mark.height()*10),Bitmap.Config.ARGB_8888);
        mark.draw(new Canvas(out),new RectF(0,0,w,out.getHeight()),Color.WHITE);
        return out;
    }
    @Test public void stateGridAndRealPainterShareTheSamePartsOnBothBackgrounds() throws Exception {
        var both = battery().flag(IconStyles.Flag.NUMBER,true);
        for (var entry : bluetooth().images().entrySet())
            both = both.withImage("bluetooth",entry.getKey().substring("bluetooth/".length()),entry.getValue());
        var renderer = new IconPreviewRenderer(app, normal);
        var strip = Bitmap.createBitmap(1080,480,Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(strip);
        String[] states = {"normal","low","charging","lowpower","idle","connected","headphones_power","transfer"};
        int[] levels = {68,15,62,42,0,0,45,0};
        for (int side = 0; side < 2; side++) {
            int ink = side == 0 ? Color.BLACK : Color.WHITE;
            var paint = new Paint();
            paint.setColor(side == 0 ? 0xfff2f4f7 : 0xff16181d);
            canvas.drawRect(0,side*240,1080,side*240+240,paint);
            for (int i=0;i<states.length;i++) {
                String slot = i<4 ? "battery" : "bluetooth";
                String state = states[i];
                var sample = renderer.mark(both,slot,state,levels[i],false);
                float h = 84, w = h*sample.aspect();
                float x = 135 + 270*(i%4), y = 60 + 120*(i/4) + side*240;
                var box = new RectF(x-w/2,y-h/2,x+w/2,y+h/2);
                sample.draw(canvas,box,ink);
                var preview = Bitmap.createBitmap(256,120,Bitmap.Config.ARGB_8888);
                var actual = Bitmap.createBitmap(256,120,Bitmap.Config.ARGB_8888);
                box.offsetTo(0,0);
                sample.draw(new Canvas(preview),box,ink);
                if (i<4) assertTrue(art.battery(app,new Canvas(actual),both,box,ink,levels[i],i==2,i==3,normal));
                else art.mark(app,both,slot,state,false,levels[i],false).draw(new Canvas(actual),box,ink);
                assertTrue(state,preview.sameAs(actual));
            }
        }
        var file = new File("build/status-icon-parts/components.png");
        assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
        try (var stream = new FileOutputStream(file)) {
            assertTrue(strip.compress(Bitmap.CompressFormat.PNG,100,stream));
        }
    }

    @Test public void customAccessoryKeepsLiveFillAndOnlyArrowsBlink() throws Exception {
        var style = bluetooth();
        var empty = accessory(style,"headphones_power",0,false);
        var low = accessory(style,"headphones_power",18,false);
        var high = accessory(style,"headphones_power",88,false);
        int x = high.getWidth()-19;
        assertEquals(0,empty.getPixel(x,84));
        assertEquals(0xffff453a,low.getPixel(x,84));
        assertEquals(Color.WHITE,high.getPixel(x,84));
        assertEquals(0,low.getPixel(x,39));
        assertEquals(Color.WHITE,high.getPixel(x,39));
        assertEquals(empty.getPixel(12,62),high.getPixel(12,62));
        assertTrue(IconParts.pulse(style));
        var on = accessory(style,"transfer",0,false);
        var dim = accessory(style,"transfer",0,true);
        int edge = on.getWidth()-17;
        assertEquals(255,Color.alpha(on.getPixel(edge,49)));
        assertEquals(77,Color.alpha(dim.getPixel(edge,49)),1);
        assertTrue(Color.alpha(on.getPixel(40,60))>0);
        assertEquals(on.getPixel(40,60),dim.getPixel(40,60));
        var off = style.withBluetooth(new IconStyles.Bluetooth(true,false,false,true,true,100,6,true));
        assertFalse(IconParts.pulse(off));
        assertEquals(accessory(off,"headphones",82,false).getWidth(),accessory(off,"headphones_power",82,false).getWidth());
        assertEquals(accessory(off,"idle",82,false).getWidth(),accessory(off,"transfer",82,false).getWidth());
    }
}
