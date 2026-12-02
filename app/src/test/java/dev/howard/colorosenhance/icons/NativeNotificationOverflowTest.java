package dev.howard.colorosenhance.icons;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Looper;
import android.text.TextPaint;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 36)
@LooperMode(LooperMode.Mode.PAUSED)
public class NativeNotificationOverflowTest {
    @Test public void usesNativeTotalAndChangesOnlyTheSelectedHomeDot() throws Exception {
        var f = new Fixture();
        assertNull(f.adapter.prepare(f.last));

        f.enable();
        assertNull(f.adapter.prepare(f.first));
        assertNull(f.adapter.prepare(f.second));
        assertNull(f.adapter.prepare(f.other));
        var badge = (FakeBadge) f.adapter.prepare(f.last).badge();
        assertEquals(12, badge.mTextNum);
        assertEquals(Color.WHITE, badge.mBgPaint.getColor());

        // A group can receive another notification without adding another icon.
        f.source.setText(13);
        assertEquals(13, ((FakeBadge) f.adapter.prepare(f.last).badge()).mTextNum);
        f.source.setVisibility(View.VISIBLE);
        assertNull(f.adapter.prepare(f.last));
        f.source.setVisibility(View.GONE);

        // Older firmware places the dot on the first overflowing child.
        f.last.mVisibleState = 2;
        f.second.mVisibleState = 1;
        f.adapter.refresh();
        assertNotNull(f.adapter.prepare(f.second));
        assertNull(f.adapter.prepare(f.last));
        f.enabled.set(false);
        f.adapter.refresh();
        assertNull(f.adapter.prepare(f.second));
    }

    @Test public void keepsTheDotForCountLimitsOrInsufficientBadgeSpace() throws Exception {
        var f = new Fixture();
        f.row.mWasOverflowForced = true;
        f.row.end = 130;
        f.enable();
        assertNull(f.adapter.prepare(f.last));

        f.row.end = 56;
        f.last.setTranslationX(32);
        f.adapter.refresh();
        assertNull(f.adapter.prepare(f.last));

        f.row.end = 64;
        f.adapter.refresh();
        var render = f.adapter.prepare(f.last);
        assertNotNull(render);
        float transformedCenter = 16 + (render.centerX() - 16) * 1.25f;
        float halfWidth = render.badge().getWidth() * render.scale() * 1.25f / 2;
        assertEquals(0, transformedCenter - halfWidth, .001f);
        assertEquals(32, transformedCenter + halfWidth, .001f);

        f.row.mIsShowingOverflowDot = false;
        f.adapter.refresh();
        assertNull(f.adapter.prepare(f.last));
    }

    @Test public void badgeUsesRealSpaceBeforeLayoutSettlesAndFadesAtFullSize() throws Exception {
        var f = new Fixture();
        try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
            activity.get().setContentView(f.row);
            f.row.adapter = f.adapter;
            f.row.enabled = f.enabled;
            f.last.setTranslationX(32);
            f.enable();

            f.row.updateForWidth(53);
            assertNull(f.adapter.prepare(f.last));
            f.last.mDotAppearAmount = .35f;
            f.row.updateForWidth(64);
            assertEquals(53f, f.row.appliedWidth, 0f);
            var appearing = f.adapter.prepare(f.last);
            assertNotNull(appearing);
            assertEquals(Math.round(255 * .35f), Color.alpha(((FakeBadge) appearing.badge()).mBgPaint.getColor()));

            f.last.mDotAppearAmount = 1;
            var steady = f.adapter.prepare(f.last);
            assertEquals(32f / (1.25f * 36f), steady.scale(), .001f);
            assertEquals(steady.scale(), appearing.scale(), 0f);
            assertEquals(255, Color.alpha(((FakeBadge) steady.badge()).mBgPaint.getColor()));
        }
    }

    @Test public void capsuleWidthCanCrossTheThresholdRepeatedlyBeforeIconsReturn() throws Exception {
        var f = new Fixture();
        try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
            activity.get().setContentView(f.row);
            assertTrue(f.row.isAttachedToWindow());
            f.row.adapter = f.adapter;
            f.row.enabled = f.enabled;
            f.enable();
            var main = shadowOf(Looper.getMainLooper());

            f.row.updateForWidth(110);
            assertEquals(64f, f.row.appliedWidth, 0f);
            assertTrue(f.row.mIsShowingOverflowDot);
            main.idleFor(Duration.ofMillis(100));

            f.row.updateForWidth(58);
            assertEquals(58f, f.row.appliedWidth, 0f);
            f.row.updateForWidth(124);
            main.idleFor(Duration.ofMillis(100));
            assertEquals(58f, f.row.appliedWidth, 0f);
            assertTrue(f.row.mIsShowingOverflowDot);

            f.row.updateForWidth(130);
            main.idleFor(Duration.ofMillis(100));
            assertEquals(58f, f.row.appliedWidth, 0f);
            f.row.getRightBound(); // Repeated reads of a settled width must not extend the wait.
            int before = f.row.layouts;
            main.idleFor(Duration.ofMillis(60));
            assertEquals(before + 1, f.row.layouts);
            assertEquals(130f, f.row.appliedWidth, 0f);
            assertFalse(f.row.mIsShowingOverflowDot);

            f.row.updateForWidth(62);
            f.row.updateForWidth(130);
            assertTrue(f.row.mIsShowingOverflowDot);
            f.enabled.set(false);
            f.adapter.refresh();
            assertEquals(130f, f.row.appliedWidth, 0f);
            assertFalse(f.row.mIsShowingOverflowDot);
            before = f.row.layouts;
            main.idleFor(Duration.ofMillis(160));
            assertEquals(before, f.row.layouts);
        }
    }

    private static final class Fixture {
        final Context context = RuntimeEnvironment.getApplication();
        final AtomicBoolean enabled = new AtomicBoolean();
        final FakeRow row = new FakeRow(context);
        final FakeIcon first = new FakeIcon(context), second = new FakeIcon(context), last = new FakeIcon(context);
        final FakeIcon other = new FakeIcon(context);
        final FakeBadge source = new FakeBadge(context);
        final NativeNotificationOverflow adapter;

        Fixture() throws Exception {
            adapter = new NativeNotificationOverflow(FakeRow.class, FakeIcon.class, FakeBadge.class,
                    enabled::get, view -> 1.25f, error -> { throw new AssertionError(error); });
            for (var icon : new FakeIcon[]{first, second, last}) {
                row.addView(icon);
                icon.layout(0, 0, 32, 32);
            }
            new FakeRow(context).addView(other);
            last.mVisibleState = other.mVisibleState = 1;
            source.setText(12);
            source.setVisibility(View.GONE);
            adapter.register(row, source);
        }

        void enable() {
            enabled.set(true);
            adapter.refresh();
        }
    }

    public static final class FakeRow extends FrameLayout {
        int mFirstOverflowIndex = 1;
        boolean mIsShowingOverflowDot = true, mWasOverflowForced;
        float mVisualOverflowStart = 32, end = 64;
        NativeNotificationOverflow adapter;
        AtomicBoolean enabled;
        float appliedWidth;
        int layouts;

        FakeRow(Context context) { super(context); }
        public float getRightBound() {
            return adapter != null && enabled.get() ? adapter.stableRightBound(this, end) : end;
        }
        public void updateState() {
            appliedWidth = getRightBound();
            mIsShowingOverflowDot = appliedWidth < 96;
            layouts++;
            if (adapter != null) adapter.refresh();
        }
        void updateForWidth(float width) { end = width; updateState(); }
        public int getIconSize() { return 32; }
        public boolean isOverflowing(boolean last, float start, float end, float size) {
            return start + (last ? size : 2 * size) > end;
        }
    }

    public static final class FakeIcon extends View {
        int mVisibleState;
        float mDotAppearAmount = 1;
        int mDecorColor = Color.WHITE;

        FakeIcon(Context context) { super(context); }
    }

    public static final class FakeBadge extends View {
        int mTextNum;
        final Paint mBgPaint = new Paint();
        final TextPaint mTextPaint = new TextPaint();

        public FakeBadge(Context context) { super(context); }
        public void setText(int count) { mTextNum = count; requestLayout(); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) { setMeasuredDimension(36, 24); }
    }
}
