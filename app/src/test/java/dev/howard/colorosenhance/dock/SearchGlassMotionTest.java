package dev.howard.colorosenhance.dock;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.view.View;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SearchGlassMotionTest {
    private final SearchGlassMotion.Plate plate = new SearchGlassMotion.Plate(285,105,1272,2772,52,0);
    private final Rect full = new Rect(0,0,1272,2772);
    private final Rect glyphs = new Rect(0,0,1272,468);
    private final SearchGlassMotion.Animation motion = new SearchGlassMotion.Animation(plate,null,468);

    private static Matrix position(float x, float y, float width) {
        Matrix m = new Matrix();
        m.setScale(width/1272, width/1272);
        m.postTranslate(x,y);
        return m;
    }

    @Test public void matchesTheRecordedCapsuleAndRejectsOtherBuffers() {
        assertTrue(plate.matches(glyphs,full,1272,2772));
        assertTrue(plate.matches(new Rect(0,0,1272,469),full,1272,2772));
        assertFalse(plate.matches(full,full,1272,2772));
        assertFalse(plate.matches(glyphs,glyphs,1272,2772));
        assertFalse(plate.matches(glyphs,full,2772,1272));
        assertFalse(plate.matches(new Rect(0,5,1272,468),full,1272,2772));
    }

    @Test public void followsChangingCropThenOvershootAndRestWithoutAlteringNativeInputs() {
        Rect crop = new Rect(0,0,1272,527);
        Matrix m = position(505,2146,261);
        assertTrue(motion.map(m,crop));
        var bounds = motion.bounds();
        assertEquals(505,bounds.x(),.01);
        assertEquals(2146,bounds.y(),.01);
        assertEquals(261,bounds.sx()*bounds.width(),.01);
        assertEquals(527*261f/1272,bounds.sy()*bounds.height(),.01);
        assertEquals(527,crop.bottom);
        assertEquals(position(505,2146,261),m);
        assertTrue(motion.map(position(495,2235,281),glyphs));
        assertEquals(2235,motion.bounds().y(),.01);
        assertTrue(motion.map(position(493,2217,285),glyphs));
        assertEquals(1,motion.bounds().sx(),.001);
        assertEquals(1,motion.bounds().sy(),.002);
        assertEquals(52,motion.bounds().clipRadius(),0);
    }

    @Test public void neverDrawsAcrossTheApplicationOrOutsideTheDesktop() {
        assertFalse(motion.map(new Matrix(),full));
        assertFalse(motion.map(position(493,2217,285),full));
        assertFalse(motion.map(position(493,200,285),glyphs));
        assertFalse(motion.map(position(493,2700,285),glyphs));
        assertFalse(motion.map(position(-1,2217,285),glyphs));
        Matrix rotated = position(493,2217,285);
        rotated.preRotate(15);
        assertFalse(motion.map(rotated,glyphs));
        assertFalse(motion.map(position(493,2217,Float.NaN),glyphs));
    }

    @Test public void onlyTheCurrentHostCanLendAndReclaimItsLens() {
        View view = new View(RuntimeEnvironment.getApplication());
        var host = new SearchGlassHost(view,null,SearchGlass.DEFAULT,new DockConfig(Map.of()),()->{});
        host.beginMotion(motion);
        assertNull(host.motion);
        ReflectionHelpers.setField(host,"plate",plate);
        host.beginMotion(motion);
        assertSame(motion,host.motion);
        host.endMotion(new Object());
        assertSame(motion,host.motion);
        host.endMotion(motion.icon);
        assertNull(host.motion);
        host.beginMotion(motion);
        host.close();
        host.beginMotion(motion);
        assertNull(host.motion);
        assertNull(host.motionPlate());
    }
}
