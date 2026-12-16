package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import com.howard.batterypercentweight.TypographySettings;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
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
public class LockscreenInkTest {
    private final Context app = RuntimeEnvironment.getApplication();
    private final IconArtwork art = new IconArtwork(null);
    private final IconStyles ios = IconStyles.STOCK.preset(true);
    private final StatusSignals signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
    private final StatusIconPainter painter = new StatusIconPainter(art, signals, new StackedSignalState());
    private final Bitmap frame = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888);
    private final Canvas canvas = new Canvas(frame);
    private final RectF wifi = new RectF(10, 10, 70, 52);

    private int alpha(int x, int y) { return Color.alpha(frame.getPixel(x, y)); }

    private float mean(int x, int y) {
        int sum = 0;
        for (int v = y-2; v < y+2; v++) for (int u = x-2; u < x+2; u++) sum += alpha(u,v);
        return sum / 16f;
    }

    private void deliver() { org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); }

    @Test public void onlyActiveFullScreenHslWakesCanIncreaseOpacity() {
        assertEquals(166, LockscreenInk.loss(3, 1, .35f));
        assertEquals(51, LockscreenInk.loss(3, 1, .8f));
        for (int state : new int[]{-1,0,2,3,4})
            assertEquals(0, LockscreenInk.loss(3, state, .5f));
        for (int type : new int[]{2,5,9,17,-1})
            assertEquals(0, LockscreenInk.loss(type, 1, .5f));
        for (float p : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -.1f, 1, 1.2f})
            assertEquals(0, LockscreenInk.loss(3, 1, p));
        assertEquals(255, LockscreenInk.detail(0, 180));
        assertEquals(255, LockscreenInk.forTint(28, 0x00ffffff));
        assertTrue(LockscreenInk.detail(76, 180) < LockscreenInk.detail(76, 50));
    }

    @Test public void noSyntheticRampAndNewestTransactionWinsEvenWhenFirstDrawIsLate() {
        var seen = new java.util.ArrayList<Integer>();
        var wake = new LockscreenVfx(new Handler(Looper.getMainLooper()), seen::add);
        wake.sample(166);
        wake.enable(true);
        wake.screen(false);
        deliver();
        assertTrue(seen.isEmpty());
        wake.sample(166);
        wake.sample(75);
        deliver();
        int mid = LockscreenInk.detail(75, LockscreenInk.UNKNOWN);
        assertEquals(java.util.List.of(mid), seen);
        wake.screen(false); // late duplicate screen callback
        wake.sample(75);
        deliver();
        assertEquals(1, seen.size());
        wake.sample(0);
        deliver();
        assertEquals(java.util.List.of(mid,255), seen);
        wake.sample(166);
        wake.screen(true);
        wake.sample(140);
        deliver();
        assertEquals(2, seen.size());
        wake.screen(false);
        wake.sample(50);
        deliver();
        assertEquals(LockscreenInk.detail(50, LockscreenInk.UNKNOWN), seen.get(2).intValue());
        wake.enable(false);
        assertEquals(255, seen.get(3).intValue());
    }

    @Test public void missingEndSignalExpiresWithoutAnimatingThroughInventedProgress() {
        var seen = new java.util.ArrayList<Integer>();
        var wake = new LockscreenVfx(new Handler(Looper.getMainLooper()), seen::add);
        wake.enable(true);
        wake.sample(120);
        deliver();
        var queue = org.robolectric.Shadows.shadowOf(Looper.getMainLooper());
        queue.idleFor(java.time.Duration.ofMillis(70));
        assertEquals(1, seen.size());
        wake.sample(120);
        queue.idleFor(java.time.Duration.ofMillis(75));
        assertEquals(1, seen.size());
        queue.idleFor(java.time.Duration.ofMillis(30));
        assertEquals(java.util.List.of(LockscreenInk.detail(120, -1), 255), seen);
        assertEquals(255, LockscreenInk.detail(0, -1));
    }

    @Test public void colorThumbnailUsesOnlyTopRightAndKeepsNoBitmap() {
        assertEquals(-1, LockscreenInk.background(null));
        Bitmap thumb = Bitmap.createBitmap(100, 220, Bitmap.Config.ARGB_8888);
        assertEquals(-1, LockscreenInk.background(thumb));
        thumb.eraseColor(Color.BLACK);
        Paint paint = new Paint();
        paint.setColor(0xffb4b4b4);
        new Canvas(thumb).drawRect(75, 0, 100, 10, paint);
        assertEquals(180, LockscreenInk.background(thumb));
        thumb.recycle();
        assertEquals(-1, LockscreenInk.background(thumb));
    }

    @Test public void brightWallpaperReplayPreservesContrastWithoutFillingTheLastBar() {
        // Estimated SOA progress, background and lit pillar from the wake samples.
        float[][] samples = {{.35f,0,38}, {.60f,35,108}, {.72f,62,145}, {.80f,78,169},
                {.90f,95,198}, {1,118,227}, {.40f,31,57}, {.52f,63,95}, {.70f,107,149},
                {.75f,124,165}, {.81f,142,185}, {1,178,239}};
        var mark = art.mark(app, ios, "stacked_mobile", "3-2", false);
        boolean inversion = false;
        for (float[] sample : samples) {
            frame.eraseColor(0);
            int detail = LockscreenInk.detail(LockscreenInk.loss(3, 1, sample[0]), 179);
            mark.draw(canvas, new RectF(0,0,56,39), 0xccffffff, detail);
            assertEquals(204,alpha(35,18));
            assertEquals(204,alpha(20,34));
            float bg = sample[1], loss = Math.max(0, 204 + .2f * bg - sample[2]);
            inversion |= bg * .8f + Math.max(0, 51 - loss) < bg - 10;
            int a = alpha(51,18);
            assertTrue(a < 204 && a >= 51);
            assertEquals(a,alpha(35,34));
            assertTrue(bg * (1 - a / 255f) + Math.max(0, a - loss) > bg);
        }
        assertTrue(inversion);
    }

    @Test public void singleAndDualNoSignalAndWifiHaveNoSpatialPatternAtAnyStrength() {
        for (String slot : new String[]{"mobile", "stacked_mobile", "wifi"}) {
            boolean wifiSlot = slot.equals("wifi");
            int levels = wifiSlot ? 3 : 4;
            for (int n = 0; n <= levels; n++) {
                var mark = art.mark(app, ios, slot, slot.equals("stacked_mobile") ? n + "-" + n : Integer.toString(n), false);
                RectF target = wifiSlot ? new RectF(0, 0, 60, 42) : new RectF(0, 0, 56, 39);
                for (int detail : new int[]{31, 96, 180, 255}) for (int bg : new int[]{0, 107, 150}) {
                    frame.eraseColor(Color.rgb(bg, bg, bg));
                    mark.draw(canvas, target, 0xccffffff, detail);
                    int x = wifiSlot ? 30 : 51, y = wifiSlot ? 4 : 18;
                    float a = n == levels ? 204 : .8f * (255 - 191 * detail / 255f);
                    for (int v = y-2; v < y+2; v++) for (int u = x-2; u < x+2; u++)
                        assertEquals(bg * (1 - a / 255) + a, Color.red(frame.getPixel(u,v)), 2);
                }
            }
        }
    }

    @Test public void nonFullBatteryKeepsSmoothTerminalAndTrackDuringTheGreenWallpaperRamp() {
        for (boolean charging : new boolean[]{false,true}) {
            frame.eraseColor(0);
            art.battery(app, canvas, ios, new RectF(0,0,320,150), 0xccffffff, 61, charging, false,
                    TypographySettings.defaults(), null, LockscreenInk.detail(76, 179));
            for (int x : new int[]{280,306}) {
                for (int v = 73; v < 77; v++) for (int u = x; u < x+4; u++) {
                    int a = alpha(u,v);
                    assertEquals(alpha(306,75), a);
                    float value = 107 * (1 - a / 255f) + Math.max(0, a - 76);
                    assertTrue(value > 107 && value < 149);
                }
            }
        }
    }

    @Test public void intermediateTintDoesNotSnapAcrossGrey() {
        int previous = 255;
        for (int i = 0; i <= 255; i++) {
            int detail = LockscreenInk.forTint(36, Color.rgb(i,i,i));
            assertTrue(detail <= previous && previous - detail <= 2);
            previous = detail;
        }
        assertEquals(36,previous);
    }

    public static class BatteryHost extends View {
        public int tintColor;
        public BatteryHost(Context context) { super(context); }
        public BatteryHost getBatteryIcon() { return this; }
    }

    @Test public void transparentBatteryModelIsNotOverriddenByOldWhiteTintDuringWake() {
        var view = new BatteryHost(app);
        var item = new StatusIconPainter.Item("battery");
        item.keyguard = true;
        item.setTint(Color.WHITE,false);
        painter.dozeAmount(.5f);
        assertEquals(0,painter.tint(view,item));
        view.tintColor = 0x00ffffff;
        assertEquals(0x00ffffff,painter.tint(view,item));
        painter.dozeAmount(0);
        assertEquals(Color.WHITE,painter.tint(view,item));
    }

    @Test public void defaultMergedRadioKeepsBothStrengthsDuringSleepAndWake() {
        painter.styles = ios;
        var item = new StatusIconPainter.Item("stacked_mobile");
        item.keyguard = true;
        item.setTint(0xccffffff,true);
        var bars = new StatusIconPainter.Part("stacked_mobile","3-1",new StatusIconPainter.Box(0,0,56,39,56),
                art.mark(app,ios,"stacked_mobile","3-1",false),null,null);
        var arcs = new StatusIconPainter.Part("wifi","2",new StatusIconPainter.Box(70,0,60,42,60),
                art.mark(app,ios,"wifi","2",false),null,null);
        var plan = new StatusIconPainter.Plan(130,bars,arcs,false,null);
        var view = new ImageView(app);
        painter.dozeAmount(1);
        painter.dozeAmount(.99f);
        for (float amount : new float[]{.94f,.25f,.9f,.25f,0}) {
            painter.dozeAmount(amount);
            frame.eraseColor(0);
            assertTrue(painter.draw(canvas,view,item,plan));
            assertEquals(51,mean(51,18),1);
            assertEquals(51,mean(100,4),2);
            assertEquals(204,alpha(5,34));
            assertEquals(204,alpha(100,19));
        }
    }

    @Test public void inactiveArcsUseSeparateCoverageIncludingWarningAndVectorFallback() {
        for (int size : new int[]{1, 4}) {
            var box = new RectF(0,0,60 * size,42 * size);
            for (int detail : new int[]{31, 96, 255, 31, 255}) {
                for (int level = 0; level <= 3; level++) {
                    frame.eraseColor(0);
                    art.mark(app,ios,"wifi",Integer.toString(level),false).draw(canvas,box,0xccffffff,detail);
                    for (int i = 0; i < 3; i++)
                        assertEquals(i < level ? 204 : .8f * (255 - 191 * detail / 255f), mean(30*size,(34-15*i)*size),3);
                }
            }
        }
        var warning = art.mark(app,ios,"wifi","warning",false);
        frame.eraseColor(0);
        warning.draw(canvas,new RectF(0,0,84,60),0x80ffffff,128);
        assertEquals(128,alpha(42,16));
        assertEquals(83,mean(21,10),5);
    }

    @Test public void batteryTrackAndTerminalFollowOneCurveWithoutDimmingTheFillOrHoles() {
        for (int level : new int[]{15, 50, 72, 100}) for (boolean charge : new boolean[]{false,true}) {
            for (int detail : new int[]{255,31,128,255}) {
                frame.eraseColor(0);
                assertTrue(art.battery(app,canvas,ios,new RectF(0,0,320,150),0xccffffff,
                        level,charge,false,TypographySettings.defaults(),null,detail));
                int track = charge || level <= 20 ? 77 : 128;
                assertEquals(204,alpha(13,75),1);
                if (level == 100 || detail == 255)
                    assertEquals(level == 100 ? 204 : track * .8, mean(306,75), 2);
                else assertTrue(mean(306,75) > track * .8 && mean(306,75) < 190);
                assertEquals(mean(306,75),mean(283,75),1);
                if (level == 72 && !charge) {
                    boolean cutout = false;
                    for (int x = 60; x < 135; x++) cutout |= alpha(x,75) == 0;
                    assertTrue(cutout);
                }
            }
        }
    }

    @Test public void onlyKeyguardChangesAndTheCachedNodeReturnsToItsExactRestingPlan() {
        painter.styles = ios.flag(IconStyles.Flag.MERGE,false);
        signals.wifiLevel = 1;
        var view = new ImageView(app);
        var row = new RenderNode("row");
        row.setPosition(0,0,100,32);
        for (boolean enabled : new boolean[]{false,true}) for (boolean lock : new boolean[]{false,true}) for (int tint : new int[]{0xccffffff,0xcc000000}) {
            var item = new StatusIconPainter.Item("wifi");
            item.keyguard = lock;
            item.setTint(tint,true);
            var plan = painter.prepared(view,item,32);
            var wake = new LockscreenVfx(new Handler(Looper.getMainLooper()), painter::wakeDetail);
            wake.enable(enabled);
            wake.screen(false);
            int previous = 0;
            for (int loss : new int[]{166, 115, 60, 16, 0}) {
                wake.sample(loss);
                deliver();
                var c = row.beginRecording();
                try { assertTrue(painter.draw(c,view,item,plan)); }
                finally { row.endRecording(); }
                assertTrue(item.recordedDetail >= previous);
                if (enabled && lock && tint == 0xccffffff && loss > 0)
                    assertTrue(item.recordedDetail < 255);
                else assertEquals(255,item.recordedDetail);
                previous = item.recordedDetail;
                assertSame(plan,item.recorded);
                assertEquals(.8f,item.node.getAlpha(),.001f);
            }
        }
    }

    @Test public void batteryCurvesStayBelowTheRadioPeakAndSettleWithoutOvershoot() {
        for (String state : new String[]{"normal", "charging", "lowpower", "low"}) {
            var colors = BatteryColors.resolve(BatteryState.sample(state, 65, false), true, Color.WHITE, 0);
            int peak = state.equals("normal") ? 199 : 166;
            assertEquals(peak, Color.alpha(LockscreenInk.track(colors, 0)));
            assertEquals(peak, Color.alpha(LockscreenInk.track(colors, LockscreenInk.detail(166, 179))));
            for (int bg : new int[]{0, 96, 179, LockscreenInk.UNKNOWN}) {
                int previous = peak;
                for (int loss = 166; loss >= 0; loss--) {
                    int detail = LockscreenInk.detail(loss, bg);
                    int track = LockscreenInk.track(colors, detail);
                    assertEquals(colors.track() & 0xffffff, track & 0xffffff);
                    assertTrue(Color.alpha(track) <= previous);
                    assertTrue(Color.alpha(track) >= Color.alpha(colors.track()));
                    previous = Color.alpha(track);
                }
                assertEquals(Color.alpha(colors.track()), previous);
            }
            assertEquals(colors.track(), LockscreenInk.track(colors, LockscreenInk.forTint(28, Color.BLACK)));
        }
        int dark = LockscreenInk.detail(166, 0), bright = LockscreenInk.detail(166, 179);
        assertTrue(dark > bright);
        assertEquals(234, Color.alpha(LockscreenInk.inactive(Color.WHITE, 64, bright)));
        assertEquals(255, LockscreenInk.detail(1, 179));
    }

    @Test public void wakeChangesOnlyTheBatteryTrackEvenWhenDigitsAreHiddenOrPowerIsChanging() {
        var rect = new RectF(0,0,320,150);
        var expected = Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);
        var ref = new Canvas(expected);
        var motion = new BatteryColors.Motion();
        motion.update(BatteryState.of(65,false,false), true, Color.WHITE, 0, 0, 1);
        motion.update(BatteryState.of(65,true,false), true, Color.WHITE, 0, 10, 1);
        for (int time : new int[]{10, 60, 110, 160, 210}) {
            motion.update(BatteryState.of(65,true,false), true, Color.WHITE, 0, time, 1);
            var colors = motion.colors();
            for (boolean number : new boolean[]{false, true}) for (int detail : new int[]{28, 107, 255}) {
                var style = ios.flag(IconStyles.Flag.NUMBER, number);
                frame.eraseColor(0xff335590);
                expected.eraseColor(0xff335590);
                var plain = new BatteryColors(colors.fill(), LockscreenInk.track(colors, detail),
                        colors.digits(), colors.boltInk(), colors.bolt());
                assertTrue(art.battery(app, canvas, style, rect, 0xccffffff, 65, true, false,
                        TypographySettings.defaults(), colors, detail));
                assertTrue(art.battery(app, ref, style, rect, 0xccffffff, 65, true, false,
                        TypographySettings.defaults(), plain, 255));
                assertTrue(expected.sameAs(frame));
            }
        }
    }

    @Test public void fillAndBoltStayDistinctWithoutAnyExtraLines() {
        for (boolean charging : new boolean[]{false, true}) {
            for (int detail : new int[]{255, 28, 255}) {
                frame.eraseColor(0xff335590);
                art.battery(app, canvas, ios, new RectF(0,0,320,150), 0xccffffff, 65, charging, false,
                        TypographySettings.defaults(), null, detail);
                if (!charging) {
                    int fill = Color.red(frame.getPixel(175,12));
                    int edge = Color.red(frame.getPixel(191,12));
                    int empty = Color.red(frame.getPixel(220,12));
                    assertTrue(fill - empty >= 34);
                    assertEquals(empty, edge);
                } else {
                    int dark = 255, bright = 0;
                    for (int x = 212; x < 254; x++) for (int y = 35; y < 115; y++) {
                        int red = Color.red(frame.getPixel(x,y));
                        dark = Math.min(red,dark);
                        bright = Math.max(red,bright);
                    }
                    assertEquals(Color.red(frame.getPixel(270,75)), dark, 1);
                    assertTrue(bright - dark >= 54);
                }
            }
        }
    }

    @Test public void importedPixelsKeepTheirOpacity() {
        var src = Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888);
        src.eraseColor(0x80ff0000);
        var bytes = new ByteArrayOutputStream();
        assertTrue(src.compress(Bitmap.CompressFormat.PNG,100,bytes));
        var image = new IconStyles.Image(Base64.getEncoder().encodeToString(bytes.toByteArray()),false);
        var mark = art.mark(app,ios.withImage("wifi","1",image),"wifi","1",false);
        mark.draw(canvas,wifi,Color.WHITE,0);
        assertEquals(0x80ff0000,frame.getPixel(40,30));
    }
}
