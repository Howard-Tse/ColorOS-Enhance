package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.reflect.Method;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class DeviceCardThemeTest {
    private static final String SDK = "com.oplus.deviceplugin.sdk.";
    private static final String BATTERY = SDK + "ui.view.battery.";
    private static final String PROGRESS = SDK + "ui.view.progressbar.";
    private final ThemeHookHarness host = new ThemeHookHarness();
    private Context context;
    private Method dark;

    @Before public void prepareCard() throws Exception {
        Context base = RuntimeEnvironment.getApplication();
        Resources res = base.getResources();
        Configuration config = new Configuration(res.getConfiguration());
        config.uiMode = 0x21;
        Resources cardResources = new Resources(res.getAssets(), res.getDisplayMetrics(), config) {
            @Override public int getIdentifier(String name, String type, String pkg) {
                if (!"id".equals(type) || !"com.android.systemui".equals(pkg)) return 0;
                return switch (name) {
                    case "battery_progress" -> 1;
                    case "icon" -> 2;
                    case "charging" -> 3;
                    case "progress_text" -> 4;
                    default -> 0;
                };
            }
        };
        context = new ContextWrapper(base) {
            @Override public Resources getResources() { return cardResources; }
        };
        Platform.applied = true;
        host.types.put(SDK + "utils.PlatformUtils", Platform.class);
        host.types.put(SDK + "entity.BatteryInfo", Info.class);
        host.types.put(BATTERY + "LeftHeadsetView", Left.class);
        host.types.put(BATTERY + "RightHeadsetView", Right.class);
        host.types.put(BATTERY + "CustomLightningView", Lightning.class);
        host.types.put(BATTERY + "SingleHeadSetBatteryView", Single.class);
        host.types.put(PROGRESS + "E", Bar.class);
        host.types.put(PROGRESS + "BatteryCircularProgressLayout", Circle.class);
        host.types.put(PROGRESS + "BatteryCircularProgressBar", Ring.class);
        dark = Platform.class.getDeclaredMethod("isDarkMode", Context.class);
        DeviceCardTheme.install(host.module, host);
    }

    @Test public void onlyDrawingThemedCardsInTheSameContextBypassesDarkTint() throws Throwable {
        assertTrue(night(context));
        Method draw = Left.class.getDeclaredMethod("onDraw", Canvas.class);
        Left left = new Left(context);
        host.invoke(draw, left, () -> {
            assertFalse(night(context));
            assertTrue(night(new ContextWrapper(context)));
            host.invoke(Right.class.getDeclaredMethod("onDraw", Canvas.class), new Right(context), () -> {
                assertFalse(night(context));
                return null;
            });
            assertFalse(night(context));
            return null;
        });
        assertTrue(night(context));
        Platform.applied = false;
        host.invoke(draw, left, () -> { assertTrue(night(context)); return null; });
    }

    @Test public void lightningAndProgressRestoreScopeEvenWhenDrawingFails() throws Throwable {
        host.invoke(Lightning.class.getDeclaredConstructor(Context.class, AttributeSet.class, int.class),
                null, () -> { assertFalse(night(context)); return null; }, context, null, 0);
        host.invoke(Lightning.class.getDeclaredMethod("a"), new Lightning(context, null, 0),
                () -> { assertFalse(night(context)); return null; });
        assertThrows(IllegalStateException.class, () ->
                host.invoke(Bar.class.getDeclaredMethod("a$2"), new Bar(context), () -> {
                    assertFalse(night(context));
                    throw new IllegalStateException("draw failed");
                }));
        assertTrue(night(context));
    }

    @Test public void ringAndIconKeepTheirThemeButRespectEditingAndDaylight() throws Throwable {
        Circle circle = new Circle(context);
        Ring ring = new Ring(context);
        ring.setId(1);
        circle.addView(ring);
        Method iconNight = Circle.class.getDeclaredMethod("c");
        assertEquals(false, host.invoke(iconNight, circle, () -> true));
        refresh(circle);
        assertEquals(0xff124455, ring.tint);
        Platform.applied = false;
        assertEquals(true, host.invoke(iconNight, circle, () -> true));
        ring.tint = 3;
        refresh(circle);
        assertEquals(3, ring.tint);
        Platform.applied = true;
        context.getResources().getConfiguration().uiMode = 0x11;
        refresh(circle);
        assertEquals(3, ring.tint);
    }

    @Test public void headsetReappliesOnlyTheColorsLostOnEachPath() throws Throwable {
        Single single = new Single(context);
        refresh(single); // Missing children on another layout.
        ImageView icon = new ImageView(context), charge = new ImageView(context);
        TextView label = new TextView(context);
        icon.setId(2);
        charge.setId(3);
        label.setId(4);
        single.addView(icon);
        single.addView(charge);
        single.addView(label);
        host.invoke(Single.class.getDeclaredMethod("a", Info.class, int.class), single, () -> null, new Info(), 0);
        assertNotNull(charge.getColorFilter());
        assertNull(icon.getColorFilter());
        refresh(single);
        assertNotNull(icon.getColorFilter());
        assertEquals(0xff856644, label.getCurrentTextColor());
        assertTrue(context.getResources().getConfiguration().isNightModeActive());
    }

    private void refresh(View root) throws Throwable {
        host.invoke(root.getClass().getDeclaredMethod("onConfigurationChanged", Configuration.class),
                root, () -> null, context.getResources().getConfiguration());
    }

    private boolean night(Context ctx) throws Throwable {
        return (boolean) host.invoke(dark, null, () -> true, ctx);
    }

    static class Platform {
        static boolean applied;
        static boolean isGlobalThemeApplied(Resources res) { return applied; }
        static boolean isDarkMode(Context context) { return true; }
        static Integer getSystemUIColor(String name, float alpha) {
            return switch (name) {
                case "status_qs_device_charging_image_color" -> 0xff124455;
                case "status_bar_qs_tile_icon_color_active" -> 0xff663366;
                case "status_bar_qs_highlight_tile_label_color_active" -> 0xff856644;
                default -> null;
            };
        }
    }
    static class Info { }
    static class Left extends View {
        Left(Context c) { super(c); }
        @Override protected void onDraw(Canvas canvas) { }
    }
    static class Right extends View {
        Right(Context c) { super(c); }
        @Override protected void onDraw(Canvas canvas) { }
    }
    static class Lightning extends View {
        Lightning(Context c, AttributeSet attrs, int style) { super(c, attrs, style); }
        void a() { }
    }
    static class Bar extends View {
        Left b;
        Right c;
        Bar(Context context) { super(context); }
        void a$2() { }
        void a(Info info) { }
    }
    static class Single extends FrameLayout {
        Single(Context context) { super(context); }
        void a(Info info, int icon) { }
        @Override protected void onConfigurationChanged(Configuration config) { }
    }
    static class Circle extends FrameLayout {
        Circle(Context context) { super(context); }
        boolean c() { return true; }
        void a(int id, int state) { }
        void b(int id, int state) { }
        void setDeviceIconWithAnimation(int id) { }
        @Override protected void onConfigurationChanged(Configuration config) { }
    }
    static class Ring extends View {
        int tint;
        Ring(Context context) { super(context); }
        void setProgressBarColor(int color) { tint = color; }
    }
}
