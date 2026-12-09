package dev.lsposed.fluidcloud;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class MediaWaveViewWidthTest {
    @Test public void theFirstCapsuleMeasureIncludesTheCustomWidthBeforeTheDrawableLoads() {
        var context = RuntimeEnvironment.getApplication();
        var capsule = new FrameLayout(context);
        capsule.setPadding(6, 0, 6, 0);
        var view = new ImageView(context);
        capsule.addView(view, new FrameLayout.LayoutParams(32, 20));
        var width = new MediaWaveViewWidth(view);
        int atMost = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.AT_MOST);

        assertNull(view.getDrawable());
        width.apply(80);
        capsule.measure(atMost, atMost);
        assertEquals(92, capsule.getMeasuredWidth());
        assertNull(view.getDrawable());

        width.restore();
        capsule.measure(atMost, atMost);
        assertEquals(44, capsule.getMeasuredWidth());
    }

    @Test public void aNativeTrackRebindReappliesTheSameCustomWidthAndRestoresTheLatestStockWidth() {
        var view = new ImageView(RuntimeEnvironment.getApplication());
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        var params = new ViewGroup.LayoutParams(32, 20);
        view.setLayoutParams(params);
        var width = new MediaWaveViewWidth(view);
        width.apply(80);
        assertFalse(width.needsUpdate(80));

        // The OEM mutates the same LayoutParams object on a song change.
        params.width = 36;
        params.height = 24;
        view.setLayoutParams(params);
        assertTrue(width.needsUpdate(80));
        width.apply(80);
        assertEquals(80, view.getLayoutParams().width);
        assertEquals(24, view.getLayoutParams().height);
        assertFalse(width.needsUpdate(80));

        width.restore();
        assertEquals(36, view.getLayoutParams().width);
        assertEquals(ImageView.ScaleType.CENTER_INSIDE, view.getScaleType());
    }
}
