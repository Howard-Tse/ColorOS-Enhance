package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.howard.batterypercentweight.TypographySettings;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static dev.howard.colorosenhance.icons.SpeedStyle.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SpeedAndSvgTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final IconArtwork art = new IconArtwork(null);
    private static SpeedStyle speed(Layout layout, Units units, Suffix suffix, int decimals) {
        return new SpeedStyle(layout, units, suffix, "{prefix}|{unit},", decimals, Font.SYSTEM, 22, 16, 650, 400, 4);
    }
    private static Reading read(Units units, long bytes, int decimals) {
        return speed(Layout.SINGLE, units, Suffix.FULL, decimals).format(bytes, "0.00", "KB/S");
    }
    @Test public void readingsUseOemDataOrConvertWithConsistentRounding() {
        assertEquals(new Reading("0.00","KB/S"), read(Units.SYSTEM, 8, -1));
        assertEquals(new Reading("0","B/s"), read(Units.AUTO_BYTES, 0, -1));
        assertEquals(new Reading("1","KB/s"), read(Units.AUTO_BYTES, 1024, -1));
        assertEquals(new Reading("1.00","MB/s"), read(Units.AUTO_BYTES, 1048575, 2));
        assertEquals(new Reading("1.25","MB/s"), read(Units.AUTO_BYTES, 1310720, -1));
        assertEquals(new Reading("1280.0","KB/s"), read(Units.KB, 1310720, 1));
        assertEquals(new Reading("0.50","MB/s"), read(Units.MB, 524288, 2));
        assertEquals(new Reading("8.39","Mbps"), read(Units.MBPS, 1048576, 2));
        assertEquals(new Reading("1","Mbps"), read(Units.AUTO_BITS, 125000, -1));
        assertTrue(read(Units.AUTO_BITS, Long.MAX_VALUE, -1).number().matches("[0-9.]+"));
    }
    @Test public void labelsCanShortenOrHideUnitsWithoutChangingTheRate() {
        for (var u : List.of(Units.AUTO_BYTES, Units.AUTO_BITS)) {
            var r = speed(Layout.DOUBLE, u, Suffix.SHORT, 2).format(1048576,"","");
            assertEquals(u==Units.AUTO_BYTES ? "MB" : "Mb",r.unit());
            assertEquals("M",speed(Layout.SINGLE,u,Suffix.PREFIX,2).format(1048576,"","").unit());
            assertEquals("",speed(Layout.SINGLE,u,Suffix.HIDDEN,2).format(1048576,"","").unit());
            assertEquals("M|" + r.unit() + ",",speed(Layout.SINGLE,u,Suffix.CUSTOM,2).format(1048576,"","").unit());
        }
        assertFalse(validText("abcd\n"));
        assertFalse(validText("1".repeat(17)));
        assertEquals("KB",speed(Layout.SINGLE,Units.SYSTEM,Suffix.SHORT,-1).format(0,"0","KB/S").unit());
    }
    @Test public void presetsAndBackupsKeepSpeedAndOtherIconsButDropOldStaticSpeed() throws Exception {
        var style = speed(Layout.SINGLE,Units.AUTO_BITS,Suffix.CUSTOM,1);
        var icon = svg(SAMPLE);
        var settings = IconStyles.STOCK.withSpeed(style).withGap(22).withImage("wifi","2",icon)
                .withBluetooth(new IconStyles.Bluetooth(true,true,true,true,true,95,4,true)).preset(true);
        assertTrue(IconStyles.valid(settings.encode()));
        var restored = IconStyles.from(Map.of(IconStyles.KEY,settings.encode()));
        assertEquals(settings,restored);
        assertEquals(style,settings.preset(false).speed());
        for (String slot : List.of("networkspeed","network_speed")) {
            assertTrue(settings.changed(slot));
            assertEquals("单排", IconStyleCatalog.sample(settings,slot).label());
            assertThrows(IllegalArgumentException.class, () -> settings.withImage(slot,"default",icon));
            assertEquals(DEFAULT,settings.reset(slot).speed());
            assertEquals(icon,settings.reset(slot).image("wifi","2"));
            String legacy = "v1|"+slot+"/default,0,"+icon.encoded()+"|wifi/2,1,"+icon.encoded();
            var migrated = IconStyles.from(Map.of(IconStyles.KEY,legacy));
            assertNull(migrated.image(slot,"default"));
            assertFalse(migrated.encode().contains(slot));
            assertNotNull(migrated.image("wifi","2"));
        }
        assertFalse(IconStyles.valid(settings.encode().replace("@speed,SINGLE","@speed,INVALID")));
        assertFalse(IconStyles.valid(settings.encode().replace("650,400","0,400")));
    }

    public static class Host extends FrameLayout {
        public long mSpeed;
        public final TextView mSpeedNumber, mSpeedUnit;
        float amount = 1;
        Host(Context c) {
            super(c);
            mSpeedNumber = new TextView(c);
            mSpeedUnit = new TextView(c);
            mSpeedNumber.setText("0.00");
            mSpeedUnit.setText("KB/S");
            mSpeedNumber.setTextColor(0x88ff0000);
        }
        public float getAppearAmount() { return amount; }
        public float getTransXForCoord() { return 0; }
    }
    @Test public void nativeRefreshInvalidatesTextButNotOnEveryDraw() {
        var signals = new StatusSignals(new android.os.Handler(android.os.Looper.getMainLooper()),()->{});
        var painter = new StatusIconPainter(art,signals,new StackedSignalState());
        var host = new Host(app);
        var item = new StatusIconPainter.Item("network_speed");
        assertNull(painter.prepared(host,item,32));
        painter.styles = IconStyles.STOCK.withSpeed(speed(Layout.SINGLE,Units.AUTO_BYTES,Suffix.FULL,2));
        var first = painter.prepared(host,item,32);
        assertNotNull(first);
        assertSame(first,painter.prepared(host,item,32));
        assertEquals(0x88ff0000,painter.tint(host,item));
        host.mSpeed = 1310720;
        var next = painter.prepared(host,item,32);
        assertNotSame(first,next);
        assertSame(next,painter.prepared(host,item,32));
        assertEquals("0.00",host.mSpeedNumber.getText().toString());
        assertNull(SpeedText.live(new FrameLayout(app),painter.styles.speed()));
        host.amount = 0;
        assertFalse(SpeedText.transform(host,new Canvas()));
        var two = SpeedText.preview(speed(Layout.DOUBLE,Units.AUTO_BYTES,Suffix.FULL,2),2);
        var hidden = SpeedText.preview(speed(Layout.DOUBLE,Units.AUTO_BYTES,Suffix.HIDDEN,2),2);
        assertTrue(next.main().mark().aspect() > two.aspect());
        assertTrue(hidden.height() < two.height());
    }

    private static final String SAMPLE = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 20 10'>"
            + "<g transform='translate(2,1)'><path fill='#ff0000' d='M0 0h16v8H0Z'/></g></svg>";
    private static IconStyles.Image svg(String xml) throws IOException {
        return IconImport.read(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)), false);
    }
    @Test public void vectorSourceSurvivesResizingRecoloringAndBatteryOverrides() throws Exception {
        var icon = svg("\ufeff"+SAMPLE);
        assertTrue(icon.svg());
        assertNull(art.bitmap(icon));
        var out=Bitmap.createBitmap(600,300,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(out);
        RectF rect=new RectF(0,0,600,300);
        for (boolean tint : new boolean[]{false,true}) {
            var styles=IconStyles.STOCK.withImage("wifi","2",icon.withTint(tint))
                    .withImage("battery","charging.shell",icon.withTint(tint));
            var mark=art.mark(app,styles,"wifi","2",false);
            assertEquals(2,mark.aspect(),.001);
            assertSame(mark,art.mark(app,styles,"wifi","2",false));
            assertNull(art.mark(app,styles,"wifi","1",false));
            out.eraseColor(0);
            mark.draw(canvas,rect,0x8000ff00);
            assertEquals(0,out.getPixel(50,80));
            assertEquals(tint ? 0x8000ff00 : 0x80ff0000,out.getPixel(61,80));
            out.eraseColor(0);
            assertTrue(art.battery(app,canvas,styles,rect,Color.BLUE,55,true,false,TypographySettings.defaults()));
            // The live bolt now occupies the centre even over an imported shell.
            assertEquals(tint ? Color.BLUE : Color.RED,out.getPixel(140,150));
            assertEquals(Color.BLUE,out.getPixel(300,150));
            assertEquals(0,out.getPixel(0,0));
        }
    }
    @Test public void svgExplicitDimensionsStrokesGradientsAndTransparency() throws Exception {
        var image = svg("<svg xmlns='http://www.w3.org/2000/svg' width='24' height='24'>"
                +"<defs><linearGradient id='a'><stop offset='0' stop-color='#f00'/><stop offset='1' stop-color='#00f'/></linearGradient></defs>"
                +"<circle cx='12' cy='12' r='9' fill='url(#a)' stroke='white' stroke-width='2' opacity='0.5'/></svg>");
        var m=art.mark(app,IconStyles.STOCK.withImage("vpn","default",image),"vpn","default",false);
        var out=Bitmap.createBitmap(120,120,Bitmap.Config.ARGB_8888);
        m.draw(new Canvas(out),new RectF(0,0,120,120),Color.WHITE);
        assertEquals(128,Color.alpha(out.getPixel(60,60)),2);
        assertTrue(Color.red(out.getPixel(36,60))>Color.blue(out.getPixel(36,60)));
        assertEquals(0,out.getPixel(0,0));
    }
    @Test public void rejectsNonStaticExternalAndOversizedDocuments() {
        for (String body : List.of("<script/>","<image href='file:///example'/>","<use href='#a'/>",
                "<animate/>","<path onclick='ignored'/>","<g>".repeat(26)+"</g>".repeat(26),
                "<style>@import 'remote';</style>","<rect fill='url(https://example.invalid)'/>"))
            assertThrows(IOException.class,()->svg(SAMPLE.replace("</svg>",body+"</svg>")));
        assertThrows(IOException.class,()->svg("<!DOCTYPE svg>"+SAMPLE));
        assertThrows(IOException.class,()->svg("<svg/>"));
        assertThrows(IOException.class,()->svg(SAMPLE+" ".repeat(74*1024)));
    }
}
