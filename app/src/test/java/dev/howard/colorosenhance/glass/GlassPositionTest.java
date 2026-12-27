package dev.howard.colorosenhance.glass;

import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.RenderNode;
import android.view.SurfaceControl;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlassPositionTest {
    record Move(long frame,boolean visible,float x,float y,float sx,float sy) {}
    private final List<Move> moves=new ArrayList<>();

    @Test public void desktopWaitsForTheFirstValidPositionAndDropsLateCallbacks() throws Exception {
        var anchor=make();
        assertFalse(anchor.positioned());
        anchor.changed(1,70,702,1202,2650,true);
        assertTrue(anchor.positioned());
        anchor.lost(2);
        assertFalse(anchor.positioned());
        anchor.changed(3,70,702,1202,2650,true);
        assertTrue(anchor.positioned());
        anchor.disconnect();
        anchor.changed(4,70,702,1202,2650,true);
        assertFalse(anchor.positioned());
        assertEquals(3,moves.size());
    }

    private GlassPosition make() throws Exception {
        return new GlassPosition(1179,328,(frame,visible,x,y,sx,sy)->
                moves.add(new Move(frame,visible,x,y,sx,sy)));
    }

    @Test public void stationaryCallbacksDoNotResubmitOrReopenAnOlderFrame() throws Exception {
        var anchor=make();
        for (int frame=0; frame<120; frame++) {
            anchor.changed(frame,24,80,1203,408,false);
            anchor.changed(frame,24,80,1203,408,true);
        }
        anchor.lost(110);
        assertTrue(anchor.positioned());
        assertEquals(1,moves.size());
        anchor.changed(120,24.125f,80,1203.125f,408,true);
        anchor.lost(121);
        anchor.lost(122);
        anchor.changed(121,24,80,1203,408,true);
        assertFalse(anchor.positioned());
        anchor.changed(123,24.125f,80,1203.125f,408,true);
        assertEquals(4,moves.size());
        assertFalse(moves.get(2).visible);
        assertEquals(24.125f,moves.get(3).x,0);
        anchor.disconnect();
    }

    @Test public void renderOnlySpringFollowsTheWholeGlassIncludingOvershoot() throws Exception {
        var anchor=make();
        float[] top={2780,2588,2420.75f,2359.25f,2397.5f,2400.5f,2397.5f};
        for (int i=0;i<top.length;i++) {
            anchor.changed(15+i,46.5f,top[i],1225.5f,top[i]+328,true);
            assertEquals(new Move(15+i,true,46.5f,top[i],1,1),moves.get(i));
        }
        anchor.disconnect();
    }

    @Test public void nodeUsesCanvasMatrixAndKeepsItsFullHeightOutsideTheHostClip() throws Exception {
        var anchor=make();
        RenderNode host=new RenderNode("seat");
        host.setPosition(0,0,1272,270);
        var canvas=host.beginRecording();
        canvas.clipRect(0,0,1272,270);
        int saves=canvas.getSaveCount();
        anchor.draw(canvas,46.5f,-29);
        assertEquals(saves,canvas.getSaveCount());
        host.endRecording();
        anchor.changed(44,46,2359,1225,2687,false);
        assertEquals(1,moves.get(0).sy,0);
        anchor.changed(45,50,2310,639.5f,2474,true);
        assertEquals(new Move(45,true,50,2310,.5f,.5f),moves.get(1));
        anchor.disconnect();
    }

    @Test public void fractionalCoordinatesWinAndLateCallbacksCannotMoveTheNextScene() throws Exception {
        var anchor=make();
        anchor.changed(31,46.5f,2400.5f,1225.5f,2728.5f,true);
        anchor.changed(31,46,2400,1226,2729,false);
        anchor.changed(30,46,2577,1226,2905,true);
        anchor.lost(29);
        assertEquals(1,moves.size());
        anchor.lost(32);
        assertFalse(moves.get(1).visible);
        anchor.changed(33,46,2410,1225,2738,false);
        assertTrue(moves.get(2).visible);
        anchor.disconnect();
        anchor.changed(34,46,2397,1225,2725,true);
        anchor.lost(35);
        assertEquals(3,moves.size());
    }

    @Test public void invalidBoundsAndBrokenMergeNeverPublishStalePositions() throws Exception {
        var anchor=make();
        anchor.changed(42,Float.NaN,0,100,100,true);
        anchor.changed(43,4,100,88,90,false);
        assertTrue(moves.stream().noneMatch(Move::visible));
        anchor.disconnect();
        var broken=new GlassPosition(300,100,(n,v,x,y,sx,sy)->{throw new IllegalStateException();});
        broken.changed(1,0,0,300,100,true);
        assertTrue(broken.failed());
        broken.disconnect();
    }

    @Test public void missingFrameMergerIsRejectedBeforeSubmission() {
        assertThrows(NoSuchMethodException.class,()->GlassPosition.target(new Object(),null));
    }
}
