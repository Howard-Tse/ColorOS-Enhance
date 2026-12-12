package dev.howard.colorosenhance.icons;

import android.Manifest;
import android.app.Application;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.telephony.*;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowSubscriptionManager;
import static dev.howard.colorosenhance.icons.StatusSignals.Service.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CellularStyleTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final IconArtwork art = new IconArtwork(null);
    private final IconStyles ios = IconStyles.STOCK.preset(true);
    private final StatusSignals signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
    private final StackedSignalState stacked = new StackedSignalState();
    private final StatusIconPainter painter = new StatusIconPainter(art, signals, stacked);

    private Bitmap render(String slot, String state, int tint) {
        var bitmap = Bitmap.createBitmap(560, 390, Bitmap.Config.ARGB_8888);
        var mark = art.mark(app, ios, slot, state, false);
        assertNotNull(mark);
        assertEquals(12, mark.height(), 0);
        mark.draw(new Canvas(bitmap), new RectF(0,0,560,390), tint);
        return bitmap;
    }
    private static double width(Bitmap bitmap, int y, int x1, int x2) {
        int sum = 0;
        for (int x = x1; x < x2; x++) sum += Color.alpha(bitmap.getPixel(x,y));
        return sum / 2550.0;
    }
    @Test public void opticalWidthsPitchAndGapMatchAtHighScale() {
        for (String slot : new String[]{"mobile","stacked_mobile"}) {
            boolean dual = slot.equals("stacked_mobile");
            var image = render(slot, dual ? "4-4" : "4", Color.WHITE);
            int y = dual ? 182 : 317;
            for (int i = 0; i < 4; i++) {
                int center = Math.round(50.1f + 152.9f * i);
                assertEquals(10, width(image, y, center-50, center+50), .12);
                assertEquals(0, width(image, y, 0, 560) - 40, .2);
                if (dual) {
                    assertEquals(10, width(image, 340, center-50, center+50), .12);
                    assertEquals(0, Color.alpha(image.getPixel(center,264)));
                }
            }
        }
        var label = art.text.line(app, "5GA", ios.lettering());
        assertEquals(9.5f, label.height(), .01);
        var explicit = new IconStyles.Lettering(100,590,82,0,100,0);
        assertEquals(art.text.line(app, "5GA", explicit).width(), label.width(), .001);
        assertTrue(art.text.line(app, "5GA", new IconStyles.Lettering(100,590,60,0,100,0)).width() < label.width());
    }
    @Test public void everyDualSignalPairLightsOnlyItsOwnColumnsOnBothBackgrounds() {
        int[] centers = {5,20,35,51};
        for (int tint : new int[]{Color.BLACK, Color.WHITE, 0x80ffffff}) {
            var image = Bitmap.createBitmap(56,39,Bitmap.Config.ARGB_8888);
            var target = new Canvas(image);
            int lit = Color.alpha(tint), dim = Math.round(lit * 64f / 255);
            for (int top=0;top<=4;top++) for (int bottom=0;bottom<=4;bottom++) {
                image.eraseColor(Color.TRANSPARENT);
                var mark = art.mark(app,ios,"stacked_mobile",top+"-"+bottom,false);
                mark.draw(target, new RectF(0,0,56,39), tint);
                for (int i=0; i<centers.length; i++) {
                    assertEquals(i<top ? lit : dim, Color.alpha(image.getPixel(centers[i],18)));
                    assertEquals(0, Color.alpha(image.getPixel(centers[i],26)));
                    assertEquals(i<bottom ? lit : dim, Color.alpha(image.getPixel(centers[i],34)));
                }
            }
            image.recycle();
        }
    }
    @Test public void zeroIsDimAscendingAndNoSimIsDimAndLevelOnEverySurface() {
        for (int color : new int[]{Color.BLACK,Color.WHITE,0x99ffffff,0x80ffffff}) {
            int alpha = Math.round(Color.alpha(color)*64f/255);
            var zero = render("mobile","0",color);
            assertEquals(alpha, Color.alpha(zero.getPixel(509,90)));
            for (String name : new String[]{"nosim_all","nosim_one","nosim_two"}) {
                var empty = render(name,"default",color);
                assertEquals(0, width(empty,210,0,560), 0);
                for (int i = 0; i < 4; i++) assertEquals(alpha,Color.alpha(empty.getPixel(50+153*i,330)));
            }
        }
        var legacy = IconStyles.from(Map.of(IconStyles.KEY,"v1|mobile,1,100,2,1,0"));
        assertTrue(legacy.style("nosim_all").ios());
        assertEquals(0,legacy.style("nosim_all").left(),0);
        var reset = legacy.reset("nosim_all");
        assertFalse(IconStyles.from(Map.of(IconStyles.KEY,reset.encode())).style("nosim_all").ios());
        assertFalse(IconStyles.STOCK.changed("nosim_all"));
        assertNull(art.mark(app,ios,"stacked_mobile","sos-?",false));
    }
    @Test public void noServiceSuppressesStaleLevelsAndOnlyAffectsItsOwnLine() {
        assertEquals("0-3", StatusSignals.ordered(7,4,UNAVAILABLE,8,3,CONNECTED,7).key());
        assertEquals("3-0", StatusSignals.ordered(7,4,SEARCHING,8,3,CONNECTED,8).key());
        assertEquals("0-0", StatusSignals.ordered(7,-1,SEARCHING,8,4,UNAVAILABLE,7).key());
        assertEquals("sos-0", StatusSignals.ordered(7,3,EMERGENCY,8,0,CONNECTED,7).key());
        assertEquals("4-sos", StatusSignals.ordered(7,3,EMERGENCY,8,4,CONNECTED,8).key());
        assertNull(StatusSignals.ordered(7,3,RESTRICTED,8,2,CONNECTED,8));
        assertNull(StatusSignals.ordered(7,3,OFF,8,2,CONNECTED,8));
        assertTrue(CONNECTED.allowsType());
        assertFalse(SEARCHING.allowsType());
        assertFalse(EMERGENCY.allowsType());
        assertEquals("",UNKNOWN.key(-1));
        assertEquals("0",CONNECTED.key(0));
        assertTrue(StatusSignals.restricted(TelephonyManager.SIM_STATE_PIN_REQUIRED));
        assertTrue(StatusSignals.restricted(TelephonyManager.SIM_STATE_CARD_IO_ERROR));
        assertFalse(StatusSignals.restricted(TelephonyManager.SIM_STATE_READY));
    }
    private void subscribe(int count, int simState) {
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE);
        var phone = app.getSystemService(TelephonyManager.class);
        shadowOf(phone).setActiveModemCount(2);
        var subscriptions = new SubscriptionInfo[count];
        for (int i=0;i<2;i++) {
            shadowOf(phone).setSimState(i,simState);
            if (i >= count) continue;
            subscriptions[i] = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
                    .setId(7+i).setSimSlotIndex(i).buildSubscriptionInfo();
            shadowOf(phone).setTelephonyManagerForSubscriptionId(7+i,phone);
        }
        ShadowSubscriptionManager.setDefaultDataSubscriptionId(8);
        shadowOf(app.getSystemService(SubscriptionManager.class)).setActiveSubscriptionInfos(subscriptions);
        painter.styles = ios;
        signals.update(app,ios);
    }
    @Test public void wifiSurvivesLossOfMobileServiceAndAirplaneMode() throws Exception {
        subscribe(2,TelephonyManager.SIM_STATE_READY);
        var callback = (TelephonyCallback.ServiceStateListener)shadowOf(app.getSystemService(TelephonyManager.class))
                .getLastTelephonyCallback();
        assertNotNull(callback);
        stacked.accept("getDualSim", new IconStylesTest.Dual());
        stacked.accept("getNetworkTypeTextInfo", new IconStylesTest.Network());
        var host = new FrameLayout(app);
        var wifi = new FrameLayout(app);
        var row = new FrameLayout(app);
        row.addView(host);
        row.addView(wifi);
        var cell = new StatusIconPainter.Item("stacked_mobile");
        var wireless = new StatusIconPainter.Item("wifi");
        painter.items.put(host,cell);
        painter.items.put(wifi,wireless);
        var state = new ServiceState();
        state.setState(ServiceState.STATE_OUT_OF_SERVICE);
        callback.onServiceStateChanged(state);
        var dark = painter.plan(host,cell,32);
        assertEquals("0-1",dark.main().state());
        assertNull(dark.network());
        state.setState(ServiceState.STATE_EMERGENCY_ONLY);
        callback.onServiceStateChanged(state);
        assertEquals("sos-1",painter.plan(host,cell,32).main().state());
        signals.route = StatusRoutes.Path.WIFI;
        signals.wifiLevel = 3;
        var plan = painter.plan(host,cell,32);
        assertEquals("wifi",plan.single().main().slot());
        assertSame(StatusIconPainter.Plan.HIDDEN,painter.plan(wifi,wireless,32));
        signals.airplane = true;
        assertSame(StatusIconPainter.Plan.HIDDEN,painter.plan(host,cell,32));
        assertEquals("wifi",painter.plan(wifi,wireless,32).main().slot());
        signals.airplane = false;
        signals.route = StatusRoutes.Path.CELLULAR;
        state.setState(ServiceState.STATE_IN_SERVICE);
        callback.onServiceStateChanged(state);
        var toggle = (TelephonyCallback.UserMobileDataStateListener) callback;
        toggle.onUserMobileDataStateChanged(false);
        assertNull(painter.plan(host,cell,32).network());
        toggle.onUserMobileDataStateChanged(true);
        assertEquals("5GA",painter.plan(host,cell,32).network().state());
        signals.route = StatusRoutes.Path.NONE;
        assertNull(painter.plan(host,cell,32).network());
        signals.route = StatusRoutes.Path.CELLULAR;
        signals.activeIds = java.util.Set.of(8);
        assertNull(painter.plan(host,cell,32));
        signals.update(app,IconStyles.STOCK);
    }
    @Test public void noSimRequiresAllModemsAbsentAndNoSubscription() {
        var empty = new StatusIconPainter.Item("nosim_all");
        var view = new ImageView(app);
        for (int state : new int[]{TelephonyManager.SIM_STATE_UNKNOWN, TelephonyManager.SIM_STATE_PIN_REQUIRED,
                TelephonyManager.SIM_STATE_NOT_READY, TelephonyManager.SIM_STATE_ABSENT}) {
            subscribe(0,state);
            assertEquals(state == TelephonyManager.SIM_STATE_ABSENT, signals.noSim);
            assertEquals(signals.noSim, painter.plan(view,empty,32) != null);
            var mobile = new StatusIconPainter.Item("mobile");
            if (signals.noSim) {
                assertEquals("nosim_all", painter.plan(view,mobile,32).main().slot());
                var row = new FrameLayout(app);
                var separate = new ImageView(app);
                row.addView(view);
                row.addView(separate);
                painter.items.put(separate,empty);
                assertSame(StatusIconPainter.Plan.HIDDEN,painter.plan(view,mobile,32));
                row.removeView(view);
            } else assertNull(painter.plan(view,mobile,32));
            signals.update(app,IconStyles.STOCK);
        }
    }
    @Test public void renderLightAndDarkSamplesUsingTheActualAssets() throws Exception {
        var samples = IconArtwork.SignalPreview.values();
        var output = Bitmap.createBitmap(828, samples.length*64, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(output);
        canvas.drawColor(Color.WHITE);
        var paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff19191c);
        canvas.drawRect(414,0,828,output.getHeight(),paint);
        var typography = com.howard.batterypercentweight.TypographySettings.defaults();
        for (int i=0;i<samples.length;i++) {
            for (int k=0;k<2;k++) {
                int y = i*64+32;
                int color = k == 0 ? Color.BLACK : Color.WHITE;
                paint.setColor(k == 0 ? 0xff676770 : 0xffaaaaaf);
                paint.setTextSize(17);
                canvas.drawText(Integer.toString(i+1), 16+k*414, y+6, paint);
                art.preview(app, canvas, ios, typography, 213+k*414, y, 3.5f, color, samples[i],
                        i == samples.length-1 ? "Wi-Fi" : "5GA", 0);
            }
        }
        var dir = new File("build/status-signal");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (var stream = new FileOutputStream(new File(dir,"samples.png"))) {
            assertTrue(output.compress(Bitmap.CompressFormat.PNG,100,stream));
        }
    }
}
