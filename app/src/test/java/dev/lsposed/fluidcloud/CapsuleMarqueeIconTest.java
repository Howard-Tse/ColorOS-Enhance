package dev.lsposed.fluidcloud;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import java.time.Duration;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CapsuleMarqueeIconTest {
    private static final int WIDTH = 260, HEIGHT = 44, ICON = 24;
    private final Context context = templateContext();
    private final FrameLayout capsule = new FrameLayout(context), payload = new FrameLayout(context);
    private final FrameLayout left = new FrameLayout(context), right = new FrameLayout(context);
    private final ImageView image = new ImageView(context);
    private final TextView label = new TextView(context);
    private final NativeCapsuleMarquee marquee = new NativeCapsuleMarquee(new HookEntry(),
            new Handler(Looper.getMainLooper()));

    private static Context templateContext() {
        Context base = RuntimeEnvironment.getApplication();
        Resources res = base.getResources();
        var names = List.of("left_section", "component_pic", "right_section", "title");
        Resources template = new Resources(res.getAssets(), res.getDisplayMetrics(), res.getConfiguration()) {
            @Override public String getResourceEntryName(int id) { return names.get(id - 0x7f090800); }
        };
        return new ContextWrapper(base) {
            @Override public Resources getResources() { return template; }
        };
    }

    public CapsuleMarqueeIconTest() {
        int id = 0x7f090800;
        for (var view : List.of(left, image, right, label)) view.setId(id++);
        capsule.setBackgroundColor(Color.BLACK);
        capsule.addView(payload);
        payload.addView(left, ICON, ICON);
        left.addView(image, ICON, ICON);
        payload.addView(right, 64, HEIGHT);
        right.addView(label, 64, HEIGHT);
        image.setImageDrawable(new ColorDrawable(Color.RED));
        label.setSingleLine();
        label.setTextColor(Color.WHITE);
        label.setText("90 B/s");
        mode(CapsuleMarqueeOptions.Mode.FIXED_ICON);
        layout();
    }

    private void mode(CapsuleMarqueeOptions.Mode mode) {
        ReflectionHelpers.setField(marquee, "options", new CapsuleMarqueeOptions(true, 35, 800, 2,
                false, false, mode, true, true, 18));
    }

    private void layout() {
        capsule.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        capsule.layout(0, 0, WIDTH, HEIGHT);
    }

    private Bitmap draw(String key) {
        var strip = marquee.layoutStrip(capsule, payload, true, key);
        assertNotNull(strip);
        Bitmap result = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        strip.accept(new Canvas(result));
        return result;
    }

    @Test public void speedUpdateKeepsTheIconAndTextPositionUntilTheReplacementIsReady() {
        for (var mode : List.of(CapsuleMarqueeOptions.Mode.FIXED_ICON, CapsuleMarqueeOptions.Mode.SCROLL_ICON)) {
            mode(mode);
            image.setImageDrawable(new ColorDrawable(Color.RED));
            label.setText("proxy • 90 B/s↑ 49 B/s↓");
            layout();
            Bitmap before = draw("speed");
            assertEquals(Color.RED, before.getPixel(17, HEIGHT / 2));
            int width = marquee.measureStrip(capsule, WIDTH, HEIGHT, "speed");
            assertTrue(width > 0);
            image.setImageDrawable(null);
            layout();
            assertEquals(width, marquee.measureStrip(capsule, WIDTH, HEIGHT, "speed"));
            assertTrue(before.sameAs(draw("speed")));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
            image.setVisibility(View.INVISIBLE);
            label.setText("proxy • 15 B/s↑ 10 B/s↓");
            layout();
            Bitmap updated = draw("speed");
            assertFalse(before.sameAs(updated));
            image.setVisibility(View.VISIBLE);
            image.setImageDrawable(new ColorDrawable(Color.RED));
            layout();
            assertTrue(updated.sameAs(draw("speed")));
            image.setImageDrawable(new ColorDrawable(Color.BLUE));
            assertEquals(Color.BLUE, draw("speed").getPixel(17, HEIGHT / 2));
            image.setImageDrawable(null);
            assertEquals(Color.BLUE, draw("speed").getPixel(17, HEIGHT / 2));
            marquee.hidden(capsule);
        }
    }

    @Test public void extentIsRetainedForShortLabelsButAnEmptySlotEventuallyExpires() {
        Bitmap before = draw("speed");
        int width = marquee.measureStrip(capsule, WIDTH, HEIGHT, "speed");
        assertTrue(width > 0 && width < WIDTH);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));
        image.layout(0, 0, 0, 0);
        assertTrue(before.sameAs(draw("speed")));
        left.setVisibility(View.GONE);
        layout();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450));
        assertTrue(before.sameAs(draw("speed")));
        assertEquals(width, marquee.measureStrip(capsule, WIDTH, HEIGHT, "speed"));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));
        assertTrue(capsule.isLayoutRequested());
        assertEquals(0, marquee.measureStrip(capsule, WIDTH, HEIGHT, "speed"));
        assertNull(marquee.layoutStrip(capsule, payload, true, "speed"));
    }

    @Test public void recycledOrHiddenCapsulesNeverBorrowThePreviousNotificationsImage() {
        for (String key : new String[]{"another", null, "speed"}) {
            image.setImageDrawable(new ColorDrawable(Color.RED));
            draw("speed");
            image.setImageDrawable(null);
            if ("speed".equals(key)) marquee.hidden(capsule);
            assertNull(marquee.layoutStrip(capsule, payload, true, key));
            assertNull(marquee.layoutStrip(capsule, payload, true, "speed"));
        }
    }

    @Test public void simultaneousCaptionSwitchAndIconReplacementKeepTheOriginalBadge() {
        var crop = new NotificationCapsuleIcon();
        crop.bind(capsule, image, true);
        Bitmap badged = draw("speed");
        assertEquals(Color.RED, badged.getPixel(27, 32));
        var titles = new FrameLayout(context);
        titles.setId(label.getId());
        label.setId(View.NO_ID);
        right.removeView(label);
        right.addView(titles);
        titles.addView(label);
        var next = new TextView(context);
        next.setText("15 B/s");
        next.setSingleLine();
        titles.addView(next);
        left.removeView(image);
        var replacement = new ImageView(context);
        replacement.setId(image.getId());
        left.addView(replacement, ICON, ICON);
        crop.bind(capsule, replacement, false);
        layout();
        assertTrue(badged.sameAs(draw("speed")));
        label.setVisibility(View.GONE);
        assertEquals(Color.RED, draw("speed").getPixel(27, 32));
        replacement.setImageDrawable(new ColorDrawable(Color.GREEN));
        layout();
        Bitmap fresh = draw("speed");
        assertEquals(Color.GREEN, fresh.getPixel(17, HEIGHT / 2));
        assertEquals(Color.TRANSPARENT, fresh.getPixel(27, 32));
        replacement.setImageAlpha(0);
        assertTrue(fresh.sameAs(draw("speed")));
        crop.clear();
    }

    @Test public void aReusedBitmapDrawableRefreshesTheBackup() {
        var source = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.RED);
        image.setImageBitmap(source);
        layout();
        assertEquals(Color.RED, draw("speed").getPixel(17, HEIGHT / 2));
        source.eraseColor(Color.GREEN);
        assertEquals(Color.GREEN, draw("speed").getPixel(17, HEIGHT / 2));
        image.setImageDrawable(null);
        assertEquals(Color.GREEN, draw("speed").getPixel(17, HEIGHT / 2));
    }

    @Test public void iconRebindDoesNotRestartAMovingLineOrChangeTheCameraSplit() {
        mode(CapsuleMarqueeOptions.Mode.SCROLL_ICON);
        label.setText("proxy • 90 B/s↑ 49 B/s↓   proxy • 15 B/s↑ 10 B/s↓");
        layout();
        Bitmap first = draw("speed");
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(1000));
        Bitmap moving = draw("speed");
        assertFalse(first.sameAs(moving));
        image.setImageDrawable(null);
        assertTrue(moving.sameAs(draw("speed")));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(200));
        Bitmap later = draw("speed");
        assertFalse(moving.sameAs(later));
        image.setImageDrawable(new ColorDrawable(Color.RED));
        assertTrue(later.sameAs(draw("speed")));
    }
}
