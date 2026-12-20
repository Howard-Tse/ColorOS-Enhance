package dev.lsposed.fluidcloud;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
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
    private final java.util.ArrayList<Runnable> layouts = new java.util.ArrayList<>();
    private final FrameLayout capsule = new FrameLayout(context) {
        @Override public boolean post(Runnable callback) { layouts.add(callback); return true; }
    };
    private final FrameLayout payload = new FrameLayout(context);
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

    @Test public void selectingAHiddenCandidateWaitsForItsNewCaptionAndLayout() {
        payload.setAlpha(0f);
        assertFalse(NotificationCapsuleUpdate.bound(capsule, "new message"));
        label.setText("new message");
        capsule.requestLayout();
        assertFalse(NotificationCapsuleUpdate.bound(capsule, "new message"));
        layout();
        assertTrue(NotificationCapsuleUpdate.bound(capsule, "new message"));
        assertFalse(NotificationCapsuleUpdate.bound(capsule, "90 B/s"));
    }

    @Test public void nativeMotionFadesAndScalesTheWholeStripOnlyOnce() {
        for (var mode : List.of(CapsuleMarqueeOptions.Mode.FIXED_ICON, CapsuleMarqueeOptions.Mode.SCROLL_ICON)) {
            mode(mode);
            Bitmap original = draw("slide");
            payload.setAlpha(.5f);
            payload.setScaleX(.5f);
            payload.setScaleY(.5f);
            payload.setTranslationX(-40);
            Bitmap frame = draw("slide");
            assertEquals(0, frame.getPixel(15, HEIGHT / 2));
            assertEquals(128, Color.alpha(frame.getPixel(33, HEIGHT / 2)), 1);
            int ink = 0;
            for (int x = 45; x < WIDTH; x++) for (int y = 0; y < HEIGHT; y++)
                ink = Math.max(ink, Color.alpha(frame.getPixel(x, y)));
            assertTrue(ink > 0 && ink <= 128);
            Bitmap projected = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
            marquee.layoutStrip(capsule, payload, true, "slide", false).accept(new Canvas(projected));
            assertTrue(original.sameAs(projected));
            payload.setAlpha(1);
            payload.setScaleX(1);
            payload.setScaleY(1);
            payload.setTranslationX(0);
            assertTrue(original.sameAs(draw("slide")));
            marquee.hidden(capsule);
        }
    }

    @Test public void changingShellWidthDoesNotCompressTheAnimatedContentTwice() {
        RectF shell = new RectF(0, 0, WIDTH / 2f, HEIGHT);
        CapsuleMarqueeTransition.layout(capsule, payload, shell);
        assertEquals(WIDTH / 2f, shell.width(), 0);
        payload.setScaleX(.5f);
        CapsuleMarqueeTransition.layout(capsule, payload, shell);
        assertEquals(WIDTH, shell.width(), 0);
    }

    @Test public void onlyTheAnimatedPayloadUsesTheEffectNodeAndItIsReleasedAtRest() {
        class Output extends Canvas {
            RenderNode layer;
            boolean hardware;
            Output() {
                super(Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888));
                hardware = true;
            }
            @Override public boolean isHardwareAccelerated() { return hardware; }
            @Override public void drawRenderNode(RenderNode node) { layer = node; }
        }
        var output = new Output();
        var motion = new CapsuleMarqueeTransition();
        var bounds = new RectF(0, 0, WIDTH, HEIGHT);
        var blur = RenderEffect.createBlurEffect(8f, 8f, Shader.TileMode.CLAMP);
        motion.effect(payload, blur);
        motion.draw(output, right, bounds, canvas -> assertSame(output, canvas));
        assertNull(output.layer);
        payload.setAlpha(.6f);
        motion.draw(output, payload, bounds, canvas -> {
            assertNotSame(output, canvas);
            canvas.drawColor(Color.RED);
        });
        RenderNode first = output.layer;
        assertNotNull(first);
        assertTrue(first.hasDisplayList());
        assertEquals(.6f, first.getAlpha(), .001f);
        motion.effect(payload, RenderEffect.createBlurEffect(2f, 2f, Shader.TileMode.CLAMP));
        motion.draw(output, payload, bounds, canvas -> canvas.drawColor(Color.BLUE));
        assertSame(first, output.layer);
        motion.effect(payload, null);
        assertFalse(first.hasDisplayList());
        payload.setAlpha(1);
        output.layer = null;
        motion.draw(output, payload, bounds, canvas -> assertSame(output, canvas));
        assertNull(output.layer);
    }

    @Test public void fullCaptionCanGrowBeyondTheNativeMeasureAndThenStayStill() {
        label.setText("Notification content with room to grow");
        layout();
        for (var mode : List.of(CapsuleMarqueeOptions.Mode.FIXED_ICON, CapsuleMarqueeOptions.Mode.SCROLL_ICON)) {
            ReflectionHelpers.setField(marquee, "options", new CapsuleMarqueeOptions(true, 35, 800, 2,
                    false, false, mode, true, false, 0));
            int width = marquee.measureStrip(capsule, 120, HEIGHT, "same");
            assertTrue(width > 120);
            assertEquals(width, marquee.measureStrip(capsule, 500, HEIGHT, "same"));
            capsule.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
            capsule.layout(0, 0, width, HEIGHT);
            capsule.getBackground().setBounds(0, 0, width, HEIGHT);
            draw("same");
            java.util.Map<?, ?> lines = ReflectionHelpers.getField(marquee, "fullWidthLines");
            assertEquals(-1L, (long) ReflectionHelpers.getField(lines.get(capsule), "scheduled"));
            marquee.hidden(capsule);
        }
    }

    @Test public void slideUsesFinalCaptionWidthEvenWhileTheIncomingTemplateIsTransparent() {
        int width = marquee.measureStrip(capsule, WIDTH, HEIGHT, null);
        assertTrue(width > 0 && width < WIDTH);
        capsule.setVisibility(View.INVISIBLE);
        payload.setAlpha(0);
        payload.setScaleX(.5f);
        marquee.hidden(capsule);
        layout();
        assertNull(CapsuleMarqueeContent.visiblePayload(capsule));
        assertTrue(CapsuleMarqueeContent.captionSwitching(label, capsule));
        assertEquals(width, marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
        label.setText("Updated while off screen");
        layout();
        int target = marquee.measureStrip(capsule, WIDTH, HEIGHT, null);
        assertTrue(target > width);
        capsule.setVisibility(View.VISIBLE);
        payload.setAlpha(1);
        payload.setScaleX(1);
        assertEquals(target, marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
        payload.setVisibility(View.GONE);
        assertEquals(0, marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
    }

    @Test public void originalCaptionAreaGrowsOnBothSidesOfTheFixedSpacer() {
        mode(CapsuleMarqueeOptions.Mode.TEXT_AREA);
        label.setText("A caption that will overflow");
        layout();
        var line = NativeCapsuleMarquee.completeSingleLine(label.getText(), label.getPaint(), false,
                label.getIncludeFontPadding());
        int needed = (int) Math.ceil(NativeCapsuleMarquee.visibleLineWidth(line));
        assertTrue(needed > 64);
        assertEquals(WIDTH + 2 * (needed - 64), marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
    }

    @Test public void floatingReturnChecksTheCurrentCaptionAndNeverLeasesTheNextNotification() {
        label.setText("The current item");
        layout();
        label.setAlpha(.6f);
        Runnable old = marquee.beginFloatingReturn(ignored -> "An earlier notification");
        assertNull(marquee.layoutStrip(capsule, payload, true, null));
        marquee.beginFloatingReturn(ignored -> "The current item");
        old.run();
        assertNotNull(marquee.layoutStrip(capsule, payload, true, null));
        label.setText("Replacement");
        layout();
        assertNull(marquee.layoutStrip(capsule, payload, true, null));
        marquee.beginFloatingReturn(ignored -> "Replacement");
        assertNotNull(marquee.layoutStrip(capsule, payload, true, null));
        marquee.cancelFloatingReturn();
        assertNull(marquee.layoutStrip(capsule, payload, true, null));
        marquee.beginFloatingReturn(ignored -> "Replacement");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1001));
        assertNull(marquee.layoutStrip(capsule, payload, true, null));
    }

    @Test public void removedRowCanFinishItsVisibleReturnButCannotDrawAReplacement() {
        label.setText("Visible until the end of the native exit animation");
        layout();
        Bitmap original = draw(null);
        String expected = label.getText().toString();
        marquee.beginFloatingReturn(view -> view == capsule ? expected : null);
        label.setClipBounds(new android.graphics.Rect(0, 0, 42, HEIGHT));
        // The source row has already been dismissed. The native view is still on screen.
        var returning = marquee.layoutStrip(capsule, payload, false, null);
        assertNotNull(returning);
        Bitmap frame = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        returning.accept(new Canvas(frame));
        assertTrue(original.sameAs(frame));
        label.setText("Next message");
        layout();
        assertNull(marquee.layoutStrip(capsule, payload, false, null));
        label.setText(expected);
        layout();
        label.setVisibility(View.INVISIBLE);
        assertNull(marquee.layoutStrip(capsule, payload, false, null));
    }

    @Test public void widerReturningShellKeepsTheSameClippedTailAsTheCompactLayout() {
        // The detached test shell has no window position. Keep the display
        // cutout out of this comparison as we change its local origin.
        ReflectionHelpers.setField(marquee, "options", new CapsuleMarqueeOptions(true, 35, 800, 2,
                false, false, CapsuleMarqueeOptions.Mode.FIXED_ICON, true, false, 0));
        label.setText("MMMMMMMMMMMMMMMMMMMMMMMMMMMM");
        layout();
        Bitmap compact = draw(null);
        marquee.hidden(capsule);
        marquee.beginFloatingReturn(ignored -> label.getText().toString());
        int extra = 200;
        capsule.layout(0, 0, WIDTH + 2 * extra, HEIGHT);
        capsule.getBackground().setBounds(0, 0, capsule.getWidth(), HEIGHT);
        assertEquals(WIDTH, capsule.getMeasuredWidth());
        var pixels = marquee.layoutStrip(capsule, payload, true, null);
        assertNotNull(pixels);
        var card = Bitmap.createBitmap(capsule.getWidth(), HEIGHT, Bitmap.Config.ARGB_8888);
        pixels.accept(new Canvas(card));
        // Translating the circular icon can change edge antialiasing. Compare
        // its centre and every pixel of the text and fade independently.
        int left = (int) (CapsuleMarqueeTrack.inset(1) + CapsuleMarqueeTrack.iconExtent(ICON, 1));
        assertEquals(Color.RED, card.getPixel(extra + 17, HEIGHT / 2));
        assertTrue(Bitmap.createBitmap(compact, left, 0, WIDTH - left, HEIGHT)
                .sameAs(Bitmap.createBitmap(card, extra + left, 0, WIDTH - left, HEIGHT)));
        assertEquals(0, card.getPixel(extra + WIDTH - 1, HEIGHT / 2));
    }

    @Test public void returningNotificationKeepsItsCompactStripAndFadedEdgeDuringTitleMotion() {
        for (var mode : List.of(CapsuleMarqueeOptions.Mode.FIXED_ICON, CapsuleMarqueeOptions.Mode.SCROLL_ICON)) {
            mode(mode);
            label.setText("MMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMMM");
            layout();
            Bitmap expected = draw(null);
            marquee.hidden(capsule);
            String current = label.getText().toString();
            Runnable cancel = marquee.beginFloatingReturn(view -> view == capsule ? current : null);
            label.setClipBounds(new android.graphics.Rect(0, 0, 42, HEIGHT));
            Bitmap first = draw(null);
            assertTrue(expected.sameAs(first));
            label.setAlpha(.6f);
            Bitmap fading = draw(null);
            assertEquals(first.getPixel(17, HEIGHT / 2), fading.getPixel(17, HEIGHT / 2));
            assertFalse(first.sameAs(fading));
            cancel.run();
            assertNull(marquee.layoutStrip(capsule, payload, true, null));
            label.setAlpha(1f);
            label.setClipBounds(null);
            marquee.hidden(capsule);
        }
    }

    @Test public void ordinaryNotificationKeepsItsSlotDuringAFadeAndMeasuresTheNewText() {
        for (var mode : List.of(CapsuleMarqueeOptions.Mode.FIXED_ICON, CapsuleMarqueeOptions.Mode.SCROLL_ICON)) {
            mode(mode);
            label.setText("Notification body which scrolls across the camera");
            layout();
            int longWidth = marquee.measureStrip(capsule, WIDTH, HEIGHT, null);
            draw(null);
            label.setText("Updated text");
            layout();
            int target = marquee.measureStrip(capsule, WIDTH, HEIGHT, null);
            assertTrue(target > 0 && target < longWidth);
            for (float alpha : new float[]{.6f, 0f, .25f, 1f}) {
                image.setAlpha(alpha);
                assertEquals(target, marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
                assertEquals(target, marquee.measureStrip(capsule, WIDTH + 50, HEIGHT, null, true));
                int pixel = draw(null).getPixel(17, HEIGHT / 2);
                assertEquals(Math.round(255 * alpha), Color.alpha(pixel), 1);
            }
            image.setImageDrawable(null);
            layout();
            assertEquals(target, marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
            assertEquals(Color.TRANSPARENT, draw(null).getPixel(17, HEIGHT / 2));
            image.setImageDrawable(new ColorDrawable(Color.RED));
            layout();
            assertEquals(target, marquee.measureStrip(capsule, WIDTH, HEIGHT, null));
            assertEquals(Color.RED, draw(null).getPixel(17, HEIGHT / 2));
            marquee.hidden(capsule);
        }
    }

    @Test public void refreshingTheFixedIconDoesNotMoveOrFlashTheScrollingMessage() {
        label.setText("A notification that is still scrolling while its icon is being replaced");
        layout();
        Bitmap first = draw(null);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(1100));
        Bitmap moving = draw(null);
        assertFalse(first.sameAs(moving));
        int start = ICON + 10;
        Bitmap text = Bitmap.createBitmap(moving, start, 0, WIDTH - start, HEIGHT);
        for (float alpha : new float[]{.4f, 0f, 1f}) {
            image.setAlpha(alpha);
            assertTrue(text.sameAs(Bitmap.createBitmap(draw(null), start, 0, WIDTH - start, HEIGHT)));
        }
        image.setImageDrawable(null);
        layout();
        assertTrue(text.sameAs(Bitmap.createBitmap(draw(null), start, 0, WIDTH - start, HEIGHT)));
    }

    @Test public void aProbeDoesNotCommitAnIconChangeAndOnlyOneLayoutIsRequested() {
        int before = marquee.measureStrip(capsule, WIDTH, HEIGHT, null);
        var params = image.getLayoutParams();
        params.width = params.height = ICON + 8;
        image.setLayoutParams(params);
        layout();
        assertTrue(marquee.measureStrip(capsule, WIDTH, HEIGHT, null, true) > before);
        assertFalse(capsule.isLayoutRequested());
        draw(null);
        draw(null);
        assertEquals(1, layouts.size());
        layouts.remove(0).run();
        assertTrue(capsule.isLayoutRequested());
        layout();
        assertTrue(marquee.measureStrip(capsule, WIDTH, HEIGHT, null) > before);
        draw(null);
        assertTrue(layouts.isEmpty());
        assertFalse(capsule.isLayoutRequested());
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
            if (key == null) assertEquals(Color.TRANSPARENT, draw(null).getPixel(17, HEIGHT / 2));
            else assertNull(marquee.layoutStrip(capsule, payload, true, key));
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
