package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class FreeTileSlidersTest {
    private static class Box extends FrameLayout {
        Box() { super(RuntimeEnvironment.getApplication()); }
    }
    private static final class OplusQsBrightnessVolumeLayout extends Box {}
    private final Box top=new Box(),bottom=new Box(),holder=new Box(),other=new Box();
    private final Box pair=new OplusQsBrightnessVolumeLayout();

    private FreeTileGrid make() {
        top.addView(holder);
        bottom.addView(other);
        holder.addView(pair);
        top.layout(0,0,400,200);
        bottom.layout(0,200,400,800);
        holder.layout(0,0,200,200);
        pair.layout(9,0,191,182);
        return new FreeTileGrid(List.of(new FreeTileGrid.Item(holder,top,new Rect(0,0,200,200)),
                new FreeTileGrid.Item(other,bottom,new Rect(0,0,100,100))),
                List.of(new Tile("a",0,2,2),new Tile("b",8,1,1)),1,2,3,Map.of(),null,Map.of());
    }

    @Test public void landscapePairCanSwitchBanksAndKeepItsOwnDirection() {
        var portrait=make();
        bottom.layout(440,0,840,800);
        var right=new FreeTileGrid(portrait.items,portrait.original,1,2,3,
                Map.of("a",8,"b",0,"horizontal_a",1,FreeTileProfiles.BREAK,2),null,Map.of(),true,0);
        assertFalse(portrait.horizontal);
        assertTrue(right.horizontal);
        right.apply(right.saved);
        assertEquals(440,holder.getLeft());
        assertEquals(0,holder.getTop());
        var hidden=right.withPositions(right.toggleVisibility(0,-1));
        assertNull(hidden.pair);
        var visible=hidden.withPositions(hidden.toggleVisibility(0,8));
        assertTrue(visible.horizontal);
        assertSame(pair,visible.pair);
    }

    @Test public void directionUsesOneNativeIdAndSurvivesReflowAndBackup() {
        var grid=make();
        assertFalse(grid.horizontal);
        assertSame(pair,grid.pair);
        var wide=grid.withPositions(grid.direction(true));
        assertTrue(wide.horizontal);
        assertEquals(grid.saved,wide.saved);
        assertEquals(1,(int)wide.snapshot(wide.original).get("horizontal_a"));
        var plan=wide.layout.move(wide.saved,0,2);
        var saved=FreeTileSnapshot.encode(wide.capture(plan));
        assertNotNull(saved);
        var restored=grid.withPositions(FreeTileSnapshot.decode(saved));
        assertEquals(plan,restored.saved);
        assertTrue(restored.horizontal);
        assertEquals(2,restored.saved.size());
        assertFalse(restored.withPositions(restored.direction(false)).horizontal);
        assertFalse(restored.withPositions(Map.of()).horizontal);
        assertFalse(grid.withPositions(Map.of("horizontal_b",1)).horizontal);
    }

    @Test public void nativeAdditionWaitsForMatchingHolderAndOnlyAppliesOnce() {
        var grid=make();
        var changes=new FreeTileChanges();
        changes.requestHorizontal("b");
        assertSame(grid,changes.applyRows(grid,true));
        changes.requestHorizontal("a");
        assertTrue(changes.applyRows(grid,false).horizontal);
        assertTrue(changes.applyRows(grid,true).horizontal);
        assertSame(grid,changes.applyRows(grid,true));
        changes.requestHorizontal("a");
        changes.reset();
        assertSame(grid,changes.applyRows(grid,true));
    }

    @Test public void animationFollowsMeasuredSizeDuringReversalAndSpringOvershoot() {
        assertEquals(new Rect(70,10,110,110),FreeTileSliders.centered(new Rect(140,40,180,140)));
        for (int height:new int[]{100,125,150,190,230,190,150,190,125,100,97})
            assertEquals(Math.clamp(200-height,0,100)*.9f,FreeTileSliders.angle(height,100,200),.001f);
        assertEquals(0f,FreeTileSliders.angle(100,100,100),.001f);
    }

    @Test public void placementAndRestorationUseNativeSizesAndTheOriginalIcon() {
        var grid=make();
        for (boolean lower:new boolean[]{false,true}) {
            Box slider=new Box(),icon=new Box(),track=new Box();
            pair.addView(slider);
            int left=lower?100:0;
            slider.layout(left,0,left+82,182);
            slider.setTranslationX(1.5f);
            var bar=new FreeTileSliders.Bar(slider,track,icon);
            bar.position(grid.pair,lower);
            assertEquals(50,slider.getX(),0f);
            assertEquals(lower?50:-50,slider.getY(),0f);
            assertEquals(90f,slider.getRotation(),0f);
            assertEquals(0f,icon.getRotation()+slider.getRotation(),0f);
            bar.restore();
            assertEquals(1.5f,slider.getTranslationX(),0f);
            assertEquals(0f,slider.getTranslationY(),0f);
            assertEquals(0f,slider.getRotation(),0f);
            assertEquals(0f,icon.getRotation(),0f);
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void horizontalMaterialFacesScreenAndProgressStartsAtLeft() {
        var image=Bitmap.createBitmap(140,60,Bitmap.Config.ARGB_8888);
        var canvas=new Canvas(image);
        canvas.translate(120,10);
        canvas.rotate(90);
        var bg=new ColorDrawable(0xff112233);
        var fg=new ColorDrawable(0xffeeaaff);
        Rect bounds=new Rect(0,0,40,100);
        bg.setBounds(bounds);
        FreeTileSliders.drawMaterial(canvas,bg,bounds);
        assertEquals(bounds,bg.getBounds());
        canvas.clipRect(0,65,40,100);
        FreeTileSliders.drawMaterial(canvas,fg,bounds);
        assertEquals(0,image.getPixel(19,30));
        assertEquals(0xffeeaaff,image.getPixel(20,10));
        assertEquals(0xffeeaaff,image.getPixel(54,49));
        assertEquals(0xff112233,image.getPixel(55,30));
        assertEquals(0xff112233,image.getPixel(119,30));
        assertEquals(0,image.getPixel(120,30));
    }

    @Test public void editingIgnoresRemovalCornerDragsAndLongPresses() {
        try (var activity=Robolectric.buildActivity(android.app.Activity.class).setup()) {
            activity.get().setContentView(top);
            var grid=make();
            var control=new FreeTileSliders(null);
            int[] pt=new int[2];pair.getLocationOnScreen(pt);
            for (int[] gesture:new int[][]{{90,90,0,80,1},{8,8,0,70,0},{90,90,65,100,0},{90,90,0,900,0}}) {
                int x=pt[0]+gesture[0],y=pt[1]+gesture[1];
                var down=MotionEvent.obtain(0,0,0,x,y,0);
                var up=MotionEvent.obtain(0,gesture[3],1,x+gesture[2],y,0);
                assertFalse(control.observe(down,grid,true));
                assertEquals(gesture[4]>0,control.observe(up,grid,true));
                down.recycle();up.recycle();
            }
        }
    }

    @Test public void stationaryHoldSkipsJitterButNeverTheNativeDownUpOrCancel() {
        for (int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL}) {
            var event=MotionEvent.obtain(0,800,action,100,120,0);
            assertFalse(FreeTileSliders.stationary(event,100,120,8));
            event.recycle();
        }
        for (int ms:new int[]{1,80,350,750}) {
            var move=MotionEvent.obtain(0,ms,MotionEvent.ACTION_MOVE,100+ms%5,120-ms%7,0);
            move.offsetLocation(200,-150);
            assertTrue(FreeTileSliders.stationary(move,100,120,8));
            move.recycle();
        }
    }

    @Test public void sliderAndPanelTravelPastTouchSlopAreDeliveredInBothDirections() {
        for (int[] offset:new int[][]{{9,0},{-9,0},{1,-9},{1,9}}) {
            var move=MotionEvent.obtain(0,15,MotionEvent.ACTION_MOVE,100+offset[0],120+offset[1],0);
            assertFalse(FreeTileSliders.stationary(move,100,120,8));
            move.recycle();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void brightnessMirrorFollowsScrolledSourceAndResetsAfterFade() {
        try (var activity=Robolectric.buildActivity(android.app.Activity.class).setup()) {
            var root=new Box();
            activity.get().setContentView(root);
            var shade=new Box();
            var slider=new Box();
            var overlay=new Box();
            var frame=new Box();
            var duplicate=new Box();
            var icon=new Box();
            root.addView(shade);
            shade.addView(slider);
            root.addView(overlay);
            overlay.addView(frame);
            frame.addView(duplicate);
            duplicate.addView(icon);
            root.layout(0,0,692,990);
            shade.layout(14,22,604,982);
            slider.layout(205,421,295,621);
            slider.setRotation(90);
            slider.setTranslationY(-55);
            overlay.layout(10,18,668,972);
            overlay.setScaleX(.95f);
            overlay.setScaleY(.95f);
            frame.layout(0,0,90,380);
            frame.setTranslationX(420);
            frame.setTranslationY(315);
            duplicate.layout(0,90,90,290);
            icon.layout(20,130,70,180);
            var from=new FreeTileSliders.Bar(slider,new Box(),new Box());
            var copy=new FreeTileSliders.Bar(duplicate,new Box(),icon);
            int[] detach={0};
            var mirror=new FreeTileSliderMirror(from,frame,copy,()->detach[0]++);
            for (int scroll:new int[]{0,92,92,24}) {
                shade.scrollTo(0,scroll);
                mirror.align();
                assertEquals(90,frame.getRotation(),0);
                assertEquals(0,frame.getRotation()+icon.getRotation(),0);
                assertArrayEquals(screenCenter(slider),screenCenter(duplicate),.51f);
            }
            mirror.restore();
            assertEquals(420,frame.getTranslationX(),0);
            assertEquals(315,frame.getTranslationY(),0);
            assertEquals(0,frame.getRotation(),0);
            assertEquals(0,icon.getRotation(),0);
            assertEquals(90,slider.getRotation(),0);
            overlay.removeView(frame);
            assertEquals(0,detach[0]);
        }
    }

    private static float[] screenCenter(View v) {
        android.graphics.Matrix matrix=new android.graphics.Matrix();
        v.transformMatrixToGlobal(matrix);
        float[] xy={v.getWidth()*.5f,v.getHeight()*.5f};
        matrix.mapPoints(xy);
        return xy;
    }

    @Test public void materialHandoffFinishesBeforeEitherEndpointAndCanReverse() {
        int[] angles={-1,0,12,27,42,57,72,88,90,93};
        int[] alpha={0,0,0,40,128,215,255,255,255,255};
        for (int i=0;i<angles.length*2;i++) {
            int j=i<angles.length?i:angles.length*2-1-i;
            assertEquals(alpha[j],FreeTileSliders.materialAlpha(angles[j]));
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void rotatingMaterialUsesLiveFillAndRestoresClipAndDrawableBounds() {
        var bg=new ColorDrawable(0xff00ff00);
        var fill=new ColorDrawable(0xffffffff);
        var src=new Rect(5,8,45,108);
        var dst=new Rect(12,20,92,220);
        bg.setBounds(src);fill.setBounds(src);
        for (int alpha:new int[]{0,128,255}) {
            var image=Bitmap.createBitmap(120,240,Bitmap.Config.ARGB_8888);
            var canvas=new Canvas(image);
            canvas.drawColor(0xff000000);
            FreeTileSliders.drawTransition(canvas,bg,fill,src,dst,145,alpha);
            assertEquals(0xff000000,image.getPixel(11,100));
            assertEquals(0xff000000,image.getPixel(55,220));
            assertEquals(0xff000000 | (alpha<<8),image.getPixel(35,144));
            assertEquals(0xff000000 | alpha*0x10101,image.getPixel(35,145));
            assertEquals(src,bg.getBounds());
            assertEquals(src,fill.getBounds());
            assertEquals(new Rect(0,0,120,240),canvas.getClipBounds());
            assertEquals(1,canvas.getSaveCount());
        }
    }
}
