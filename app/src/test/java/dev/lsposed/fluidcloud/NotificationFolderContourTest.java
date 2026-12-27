package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;
import android.app.Application;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Region;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class NotificationFolderContourTest {
    @Test public void completeAndIntermediateContoursHaveNoGapOrSecondPath() {
        var path=new Path();
        var fill=new Region();
        var clip=new Region(0,0,1400,1600);
        for (float d:new float[]{1,2.625f,3.5f}) {
            for (int center:new int[]{62,150,238}) {
                for(int i=0;i<=20;i++) {
                    float open=i/20f;
                    float width=(14+30*open)*d;
                    float y=(150+(center-150)*open)*d;
                    float ext=188*d*open;
                    NotificationFolderContour.outline(path,d,width,(109-69*open)*d,(191+69*open)*d,
                            y,(38+45*open)*d,ext,false);
                    var shape=new PathMeasure(path,false);
                    assertTrue(shape.isClosed());
                    assertFalse(shape.nextContour());
                    fill.setPath(path,clip);
                    for (int x=0;x<width+ext-1;x++) assertTrue(fill.contains(x,(int)y));
                    assertFalse(fill.contains((int)(width+ext+2),(int)y));
                    assertFalse(fill.contains((int)(width+ext/2),0));
                }
            }
        }
    }

    @Test public void onlyFloatingRailRoundsTheLeftCorners() {
        for (boolean capsule:new boolean[]{false,true}) for (int ext:new int[]{0,98,208}) {
            var path=new Path();
            var fill=new Region();
            NotificationFolderContour.outline(path,1,44,24,244,130,83,ext,capsule);
            fill.setPath(path,new Region(0,0,280,280));
            assertEquals(!capsule,fill.contains(1,25));
            assertEquals(!capsule,fill.contains(1,242));
            assertTrue(fill.contains(1,130));
            assertTrue(fill.contains(42+ext,130));
            assertFalse(fill.contains(43,25));
        }
    }
}
