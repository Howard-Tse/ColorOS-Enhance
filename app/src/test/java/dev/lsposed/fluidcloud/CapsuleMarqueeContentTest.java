package dev.lsposed.fluidcloud;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AnimationDrawable;
import android.graphics.drawable.ColorDrawable;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import com.oplus.systemui.plugins.shared.template.component.view.ButtonListView;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class CapsuleMarqueeContentTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void theSameCaptionCanFollowItsIconWithoutStartingAClockAndRemeasuresOnUpdate() {
        TextView label = caption("OK");
        var marquee = new NativeCapsuleMarquee(null, new android.os.Handler(context.getMainLooper()));
        var line = marquee.new Line(label);
        line.update(label.getText(), label);
        assertFalse(line.prepare(80, false));
        assertTrue(line.prepare(80, true));
        assertTrue(line.textWidth > 0 && line.textWidth < 80);
        assertFalse(line.prepare(80, false));
        assertEquals(-1, line.scheduled);
        var first = line.units(20, 1);
        line.measured = true;
        label.setText("Notification title updated while the capsule is visible");
        line.update(label.getText(), label);
        assertFalse(line.measured);
        assertTrue(line.prepare(80, false));
        assertTrue(line.textWidth > 80);
        assertNotSame(first, line.units(20, 1));
    }

    @Test public void measurementUsesTheNarrowestCaptionWrapperBeforeLayout() {
        var capsule = new FrameLayout(context);
        var wrapper = new FrameLayout(context);
        var label = caption("Test");
        wrapper.setPadding(2, 0, 3, 0);
        wrapper.addView(label, new FrameLayout.LayoutParams(80, 24));
        capsule.addView(wrapper, new FrameLayout.LayoutParams(40, 26));
        capsule.measure(View.MeasureSpec.makeMeasureSpec(140, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(28, View.MeasureSpec.EXACTLY));
        assertEquals(35, CapsuleMarqueeContent.measuredTextWidth(label, capsule));
    }

    @Test public void findsSingleVisibleCaptionAndStaticIconInsideSeparateSections() {
        FrameLayout capsule = new FrameLayout(context);
        FrameLayout left = new FrameLayout(context);
        FrameLayout right = new FrameLayout(context);
        capsule.addView(left);
        capsule.addView(new View(context));
        capsule.addView(right);
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(new ColorDrawable(Color.RED));
        left.addView(icon);
        TextView label = caption("A notification with a long message");
        right.addView(label);
        TextView next = caption("The next message");
        next.setAlpha(0f);
        right.addView(next);
        var content = CapsuleMarqueeContent.find(capsule);
        assertNotNull(content);
        assertSame(icon, content.icon);
        assertSame(label, content.label);

        next.setAlpha(1f);
        assertNull(CapsuleMarqueeContent.find(capsule));
    }

    @Test public void notificationWithAnEmptyStockButtonListCanUseTheFullCapsule() {
        FrameLayout capsule = new FrameLayout(context);
        FrameLayout iconSection = new FrameLayout(context);
        capsule.addView(iconSection);
        capsule.addView(caption("A notification with a long message"));
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(new ColorDrawable(Color.RED));
        iconSection.addView(icon);
        ButtonListView buttonList = new ButtonListView(context);
        iconSection.addView(buttonList);

        View action = new View(context);
        action.setVisibility(View.GONE);
        buttonList.addView(action);
        assertSame(icon, CapsuleMarqueeContent.find(capsule).icon);
        action.setVisibility(View.VISIBLE);
        assertNull(CapsuleMarqueeContent.find(capsule));
    }

    @Test public void measuresTheCaptionInsideTheCurrentCapsuleBody() {
        FrameLayout capsule = new FrameLayout(context);
        FrameLayout right = new FrameLayout(context);
        TextView label = caption("A long notification message");
        label.setPadding(3, 0, 5, 0);
        right.addView(label);
        capsule.addView(right);
        capsule.layout(0, 0, 160, 32);
        right.layout(64, 0, 260, 32);
        label.layout(0, 0, 190, 32);

        var viewport = CapsuleMarqueeContent.visibleTextBounds(label, capsule, new RectF(5, 0, 120, 32));
        assertEquals(new RectF(3, 0, 56, 32), viewport);
    }

    @Test public void recomputesTheVisibleTextIntervalWhenTheNativeWidthChanges() {
        FrameLayout capsule = new FrameLayout(context);
        FrameLayout right = new FrameLayout(context);
        TextView label = caption("A notification whose body gets updated");
        capsule.addView(right);
        right.addView(label);
        right.setPadding(8, 0, 10, 0);
        capsule.layout(0, 0, 180, 32);
        right.layout(60, 0, 180, 32);
        label.layout(0, 0, 180, 32);
        assertEquals(new RectF(8, 0, 75, 32),
                CapsuleMarqueeContent.visibleTextBounds(label, capsule, new RectF(0, 0, 135, 32)));
        assertEquals(new RectF(8, 0, 108, 32),
                CapsuleMarqueeContent.visibleTextBounds(label, capsule, new RectF(0, 0, 168, 32)));
    }

    @Test public void captionReplacementKeepsTheNativeCrossfadeAndClip() {
        FrameLayout capsule = new FrameLayout(context);
        FrameLayout current = new FrameLayout(context);
        FrameLayout incoming = new FrameLayout(context);
        TextView label = caption("Previous notification");
        current.addView(label);
        capsule.addView(current);
        capsule.addView(incoming);
        assertTrue(CapsuleMarqueeContent.captionSwitching(label, capsule));
        incoming.setVisibility(View.GONE);
        assertFalse(CapsuleMarqueeContent.captionSwitching(label, capsule));
        label.setClipBounds(new Rect(0, 0, 40, 18));
        assertFalse(CapsuleMarqueeContent.stableDrawing(label));
    }

    @Test public void convertedCaptionOverlapSignalsARebindWithoutAdmittingAnAnimatedIcon() {
        var title = new FrameLayout(context);
        var before = caption("Previous notification");
        var after = caption("Updated notification");
        title.addView(before);
        title.addView(after);
        after.setAlpha(.5f);
        var icon = new ImageView(context);
        icon.setImageDrawable(new ColorDrawable(Color.RED));
        var rebinding = new java.util.concurrent.atomic.AtomicBoolean();
        assertNull(CapsuleMarqueeContent.notificationContent(title, null, icon, null,
                () -> rebinding.set(true)));
        assertTrue(rebinding.get());

        rebinding.set(false);
        icon.setImageDrawable(new AnimationDrawable());
        assertNull(CapsuleMarqueeContent.notificationContent(title, null, icon, null,
                () -> rebinding.set(true)));
        assertFalse(rebinding.get());

        icon.setImageDrawable(new ColorDrawable(Color.RED));
        before.setVisibility(View.GONE);
        after.setAlpha(1f);
        assertSame(after, CapsuleMarqueeContent.notificationContent(title, null, icon, null).label);
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void aSingleLineLayoutKeepsTheUpdatedTextThroughTheFinalCharacters() {
        TextPaint paint = new TextPaint();
        paint.setTextSize(19);
        String before = "【通知】123 \u202eABC\u202c 📬 尾部原文";
        String after = before + " 更新后的最后几个字";
        for (boolean rtl : new boolean[]{false, true}) {
            var previous = NativeCapsuleMarquee.completeSingleLine(before, paint, rtl, false);
            var updated = NativeCapsuleMarquee.completeSingleLine(after, paint, rtl, false);
            assertNotNull(previous);
            assertNotNull(updated);
            assertEquals(after.length(), updated.getLineEnd(0));
            assertTrue(updated.getLineWidth(0) > previous.getLineWidth(0));
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void theNextCopyEntersWithoutScrollingThroughTheLayoutsUnusedWidth() {
        TextPaint paint = new TextPaint();
        paint.setTextSize(19);
        String text = "【通知】123 📬 尾部原文   ";
        float viewport = 80;
        for (boolean rtl : new boolean[]{false, true}) {
            var spacious = StaticLayout.Builder.obtain(text, 0, text.length(), paint, 4096)
                    .setTextDirection(rtl ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR)
                    .setMaxLines(1).build();
            float run = NativeCapsuleMarquee.visibleLineWidth(spacious);
            assertTrue(run > viewport && run < 300);
            float period = run + 16;
            float distance = run - viewport;
            for (boolean reverse : new boolean[]{false, true}) {
                var options = new CapsuleMarqueeOptions(true, 100, 0, 1, reverse, reverse,
                        CapsuleMarqueeOptions.Mode.TEXT_AREA);
                for (long time = 0; time <= 3500; time += 10) {
                    var frame = options.frame(distance, period, 1, time);
                    float shown = Math.min(viewport, Math.max(0, run - frame.offset()))
                            + Math.max(0, frame.offset() + viewport - period);
                    assertTrue(shown >= viewport - 16.1f);
                }
            }
        }
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void fadesOnlyEdgesWithClippedContentAndClearsTheOutermostPixels() {
        float left = 2.75f;
        float right = 29.25f;
        float run = right - left + 24f;
        var fade = new NativeCapsuleMarquee.EdgeFade();
        for (int offset : new int[]{0, 12, 24}) {
            Bitmap bitmap = Bitmap.createBitmap(32, 8, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(Color.BLACK);
            int layer = canvas.saveLayer(2, 0, 30, 8, null);
            canvas.drawColor(Color.WHITE);
            // The rasterized layer can include a column past the fractional viewport edge.
            float start = left - offset;
            fade.apply(canvas, left, right, 8f,
                    NativeCapsuleMarquee.overflowAtEdge(start, run, left, true),
                    NativeCapsuleMarquee.overflowAtEdge(start, run, right, false));
            canvas.restoreToCount(layer);

            int leftEdge = offset == 0 ? Color.WHITE : Color.BLACK;
            int rightEdge = offset == 24 ? Color.WHITE : Color.BLACK;
            assertEquals(leftEdge, bitmap.getPixel(2, 4));
            assertEquals(leftEdge, bitmap.getPixel(3, 4));
            assertEquals(rightEdge, bitmap.getPixel(28, 4));
            assertEquals(rightEdge, bitmap.getPixel(29, 4));
            if (offset == 12) {
                int fadedLeft = Color.red(bitmap.getPixel(6, 4));
                int fadedRight = Color.red(bitmap.getPixel(25, 4));
                assertTrue(fadedLeft > 0 && fadedLeft < 255);
                assertEquals(fadedLeft, fadedRight);
            }
            assertEquals(Color.WHITE, bitmap.getPixel(16, 4));
            bitmap.recycle();
        }
    }

    @Test public void theNotificationTitleSlotCanUseAProviderLayoutWrapper() {
        FrameLayout adapter = new FrameLayout(context) { };
        TextView title = caption("The notification's visible title");
        ImageView picture = new ImageView(context);
        picture.setImageDrawable(new ColorDrawable(Color.RED));
        adapter.addView(title);

        var content = CapsuleMarqueeContent.notificationContent(adapter, null, picture, null);
        assertNotNull(content);
        assertSame(title, content.label);
        assertSame(picture, content.icon);
        adapter.addView(caption("A second visible title"));
        assertNull(CapsuleMarqueeContent.notificationContent(adapter, null, picture, null));
    }

    @Test public void fullWidthNotificationIgnoresAVisibleZeroWidthSubtitleSlot() {
        TextView title = caption("A long notification title");
        FrameLayout subtitle = new FrameLayout(context);
        subtitle.addView(caption("An inactive second caption"));
        ImageView picture = new ImageView(context);
        picture.setImageDrawable(new ColorDrawable(Color.RED));
        subtitle.layout(0, 0, 0, 24);

        assertSame(title, CapsuleMarqueeContent.notificationContent(title, subtitle, picture, null).label);
        subtitle.layout(0, 0, 100, 24);
        assertNull(CapsuleMarqueeContent.notificationContent(title, subtitle, picture, null));
    }

    @Test public void legacyNotificationSelectsTheVisibleAlternatingCaptionAndPreservesBadges() {
        int firstId = 0x7f090801;
        List<String> entries = List.of("left_section", "right_section", "capsule_text",
                "capsule_text_next", "img_capsule", "img_mark");
        Resources baseResources = context.getResources();
        Resources legacyResources = new Resources(baseResources.getAssets(), baseResources.getDisplayMetrics(),
                baseResources.getConfiguration()) {
            @Override public String getResourceEntryName(int id) { return entries.get(id - firstId); }
        };
        Context legacyContext = new ContextWrapper(context) {
            @Override public Resources getResources() { return legacyResources; }
        };
        FrameLayout capsule = new FrameLayout(legacyContext);
        FrameLayout left = new FrameLayout(legacyContext);
        FrameLayout right = new FrameLayout(legacyContext);
        TextView first = new TextView(legacyContext);
        TextView next = new TextView(legacyContext);
        ImageView icon = new ImageView(legacyContext);
        ImageView badge = new ImageView(legacyContext);
        List<View> views = List.of(left, right, first, next, icon, badge);
        for (int i = 0; i < views.size(); i++) {
            View view = views.get(i);
            view.setId(firstId + i);
            view.layout(0, 0, 50, 30);
        }
        capsule.addView(left);
        capsule.addView(right);
        left.addView(icon);
        left.addView(badge);
        right.addView(first);
        right.addView(next);
        icon.setImageDrawable(new ColorDrawable(Color.RED));
        first.setText("Previous notification");
        next.setText("Current notification");
        first.setVisibility(View.GONE);

        FrameLayout outer = new FrameLayout(legacyContext);
        FrameLayout stale = new FrameLayout(legacyContext);
        View staleRight = new View(legacyContext);
        staleRight.setId(firstId + 1);
        staleRight.setVisibility(View.GONE);
        stale.addView(staleRight);
        stale.setVisibility(View.GONE);
        outer.addView(stale);
        outer.addView(capsule);
        View payload = CapsuleMarqueeContent.visiblePayload(outer);
        assertSame(capsule, payload);
        var content = CapsuleMarqueeContent.findNotification(payload, null);
        assertNotNull(content);
        assertSame(next, content.label);
        assertSame(icon, content.icon);
        var crop = new NotificationCapsuleIcon();
        crop.update(outer, true, false);
        assertTrue(icon.getClipToOutline());
        assertFalse(badge.getClipToOutline());
        crop.update(outer, false, false);
        assertFalse(icon.getClipToOutline());
        first.setVisibility(View.VISIBLE);
        assertNull(CapsuleMarqueeContent.findNotification(capsule, null));
        first.setVisibility(View.GONE);
        badge.setImageDrawable(new ColorDrawable(Color.BLUE));
        assertNull(CapsuleMarqueeContent.findNotification(capsule, null));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void circularIconMatchesDirectMarqueeDrawingAndRestoresTheReusedImageView() {
        var crop = new NotificationCapsuleIcon();
        var capsule = new FrameLayout(context);
        var icon = new ImageView(context);
        var source = Bitmap.createBitmap(60, 30, Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.GREEN);
        icon.setImageBitmap(source);
        icon.setPadding(1, 2, 3, 2);
        var original = icon.getOutlineProvider();
        var scale = icon.getScaleType();
        crop.bind(capsule, icon, false);
        crop.bind(capsule, icon, false);
        icon.layout(0, 0, 32, 28);
        var outline = new android.graphics.Outline();
        icon.getOutlineProvider().getOutline(icon, outline);
        var bounds = new Rect();
        assertTrue(outline.getRect(bounds));
        assertEquals(new Rect(3, 2, 27, 26), bounds);
        assertEquals(12, outline.getRadius(), 0);
        assertTrue(icon.getClipToOutline());
        assertEquals(ImageView.ScaleType.CENTER_CROP, icon.getScaleType());
        var bitmap = Bitmap.createBitmap(80, 32, Bitmap.Config.ARGB_8888);
        var canvas = new Canvas(bitmap);
        var path = new android.graphics.Path();
        for (int x : new int[]{0, 40}) {
            NativeCapsuleMarquee.drawIcon(canvas, icon, x, 2, path);
            assertEquals(Color.TRANSPARENT, bitmap.getPixel(x + 4, 5));
            assertEquals(Color.TRANSPARENT, bitmap.getPixel(x + 25, 26));
            assertEquals(Color.GREEN, bitmap.getPixel(x + 15, 5));
            assertEquals(Color.GREEN, bitmap.getPixel(x + 15, 16));
        }
        crop.update(capsule, false, false);
        assertSame(original, icon.getOutlineProvider());
        assertFalse(icon.getClipToOutline());
        assertEquals(scale, icon.getScaleType());
        assertEquals(Color.GREEN, source.getPixel(0, 0));
        icon.setImageDrawable(new ColorDrawable(Color.RED));
        icon.layout(0, 0, 32, 28);
        NativeCapsuleMarquee.drawIcon(canvas, icon, 0, 2, null);
        assertEquals(Color.RED, bitmap.getPixel(4, 5));
        bitmap.recycle();
    }

    @Test public void replacesOnlyTheSingleVisibleCapsulePayload() {
        FrameLayout capsule = new FrameLayout(context);
        View payload = new FrameLayout(context);
        View fading = new FrameLayout(context);
        capsule.addView(payload);
        capsule.addView(fading);
        fading.setAlpha(0f);

        assertSame(payload, CapsuleMarqueeContent.visiblePayload(capsule));
        fading.setAlpha(.5f);
        assertNull(CapsuleMarqueeContent.visiblePayload(capsule));
    }

    @Test public void preservesIndependentGraphicsAndAnimatedIcons() {
        FrameLayout capsule = new FrameLayout(context);
        capsule.addView(caption("A notification"));
        View graphic = new View(context) {
            @Override protected void onDraw(Canvas canvas) { canvas.drawColor(Color.RED); }
        };
        capsule.addView(graphic);
        assertNull(CapsuleMarqueeContent.find(capsule));

        capsule.removeView(graphic);
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(new AnimationDrawable());
        capsule.addView(icon);
        assertNull(CapsuleMarqueeContent.find(capsule));
    }

    @Test public void captionOnlyIsSupportedButIconOnlyIsLeftToTheSystem() {
        FrameLayout capsule = new FrameLayout(context);
        TextView label = caption("A long caption without an icon");
        capsule.addView(label);
        var content = CapsuleMarqueeContent.find(capsule);
        assertNotNull(content);
        assertSame(label, content.label);
        assertNull(content.icon);
        label.setText("");
        assertNull(CapsuleMarqueeContent.find(capsule));
    }

    private TextView caption(String text) {
        TextView label = new TextView(context);
        label.setText(text);
        return label;
    }
}
