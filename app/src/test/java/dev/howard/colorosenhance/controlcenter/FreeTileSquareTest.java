package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextSwitcher;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.method;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class FreeTileSquareTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final FrameLayout frame = new FrameLayout(app), tile = new FrameLayout(app);
    private final ImageView bg = new ImageView(app);
    private final LinearLayout label = new LinearLayout(app);
    private final TextSwitcher title = new TextSwitcher(app);
    private final TextView text = new TextView(app), description = new TextView(app);
    private final Material material = new Material();

    static class Material extends GradientDrawable {
        Object provider = new Object();
        int writes;
        Object getPathProvider() { return provider; }
        void setPathProvider(Object path) { provider = path; writes++; }
        static Object smooth(Context context,float radius) { return radius; }
    }

    private static FreeTileSquare.Corners corners() throws Exception {
        return new FreeTileSquare.Corners(method(Material.class,"getPathProvider"),
                method(Material.class,"setPathProvider",Object.class),
                method(Material.class,"smooth",Context.class,float.class));
    }

    private void build(int subtitle) {
        frame.addView(tile,483,483);
        bg.setBackground(material);
        tile.addView(bg,MATCH_PARENT,MATCH_PARENT);
        var params = new FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);
        params.setMarginStart(35);
        params.bottomMargin=49;
        label.setOrientation(LinearLayout.VERTICAL);
        tile.addView(label,params);
        title.addView(text,MATCH_PARENT,WRAP_CONTENT);
        text.setText("Mobile data");
        label.addView(title,MATCH_PARENT,WRAP_CONTENT);
        label.addView(description,subtitle,57);
        measure();
    }

    private void measure() {
        int spec = View.MeasureSpec.makeMeasureSpec(532,View.MeasureSpec.EXACTLY);
        frame.measure(spec,spec);
        frame.layout(0,0,532,532);
    }

    @Test public void emptySubtitleStillLeavesRoomForTheNativeTitle() {
        build(0);
        assertTrue(FreeTileSquare.attach(frame,tile,label,bg,null));
        measure();
        assertEquals(413,title.getWidth());
        assertSame(text,title.getCurrentView());
        assertEquals("Mobile data",text.getText().toString());
        assertEquals(0,description.getWidth());
        assertSame(material,bg.getBackground());
        assertEquals(0,material.writes);
        FreeTileSquare.release(frame);
    }

    @Test public void activeSubtitleDoesNotConstrainTitleAndResizingRestoresBothProperties() throws Exception {
        build(176);
        Object original = material.provider;
        FreeTileSquare.attach(frame,tile,label,bg,corners());
        measure();
        assertEquals(413,title.getWidth());
        assertEquals(176,description.getWidth());
        assertEquals(96.6f,(float)material.provider,.01f);
        assertFalse(FreeTileSquare.apply(frame));
        assertEquals(1,material.writes);
        tile.getLayoutParams().width=380;
        FreeTileSquare.apply(frame);
        assertEquals(76f,(float)material.provider,.01f);
        FreeTileSquare.release(frame);
        assertSame(original,material.provider);
        assertEquals(WRAP_CONTENT,label.getLayoutParams().width);
        assertEquals(0,((FrameLayout.LayoutParams)label.getLayoutParams()).getMarginEnd());
        FreeTileSquare.release(frame);
        assertEquals(3,material.writes);
    }

    @Test public void changingThemeAndBindingANewHolderDoNotResurrectThePreviousOutline() throws Exception {
        build(0);
        FreeTileSquare.attach(frame,tile,label,bg,corners());
        Object replacement = new Object();
        material.provider=replacement;
        FreeTileSquare.apply(frame);
        assertNotSame(replacement,material.provider);
        frame.removeView(tile);
        assertFalse(FreeTileSquare.apply(frame));
        assertSame(replacement,material.provider);
        assertEquals(WRAP_CONTENT,label.getLayoutParams().width);
        assertNull(FreeTileSquare.Corners.resolve(material));
    }

    @Test public void unknownAndNonOrdinaryCardsRemainUntouched() {
        build(176);
        assertFalse(FreeTileSquare.apply(frame));
        assertEquals(WRAP_CONTENT,label.getLayoutParams().width);
        assertEquals(0,material.writes);
    }
}
