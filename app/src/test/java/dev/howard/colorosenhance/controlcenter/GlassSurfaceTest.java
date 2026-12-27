package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import static dev.howard.colorosenhance.controlcenter.GlassSurface.*;
import static dev.howard.colorosenhance.controlcenter.GlassOptics.Shape;
import static org.junit.Assert.*;

public class GlassSurfaceTest {
    @Test public void morphFollowsActualGridAtTwoScales() {
        for (var grid:new Grid[]{Grid.from(483,266),Grid.from(360,198)}) {
            assertNotNull(grid);
            assertEquals(Shape.CARD,GROUP.shape(grid,grid.side(),true));
            assertEquals(Shape.MEDIA,MEDIA.shape(grid,grid.side(),true));
            assertEquals(Shape.CARD,MEDIA.shape(grid,grid.side(),false));
            assertEquals(Shape.MORPH,GROUP.shape(grid,grid.side()+1,false));
            assertEquals(Shape.MORPH,MEDIA.shape(grid,grid.side()-1,true));
            assertEquals(Shape.PILL,TILE.shape(grid,grid.small(),false));
            assertEquals(Shape.MORPH,TILE.shape(grid,grid.small()+1,false));
            assertEquals(Shape.MORPH,DETAIL.shape(grid,grid.small(),false));
            assertEquals(Shape.SHEET,SHEET.shape(grid,grid.side(),false));
        }
        assertNull(Grid.from(100,100));
        assertNull(Grid.from(200,99));
        assertNull(Grid.from(0,0));
    }

    @Test public void verticalAndRotatingDetailsKeepTheSameEdgeScale() {
        var grid=Grid.from(483,266);
        assertEquals(217,grid.small());
        assertEquals(Shape.SLIDER_PILL,SLIDER.shape(grid,217,false));
        for (int height:new int[]{218,483,530,1118,1120,1128}) {
            assertEquals(Shape.TRACK,SLIDER.shape(grid,height,false));
            assertEquals(Shape.TRACK,DETAIL_SLIDER.shape(grid,height,false));
        }
        assertEquals(Shape.TRACK,DETAIL_SLIDER.shape(grid,217,false));
        assertEquals(Shape.PILL,DEVICE.shape(grid,218,false));
    }

    @Test public void unsupportedOrStaleCornerDataDoesNotDriveTheLens() {
        var a=new float[]{0,0,0,0,267,278.5f,141.51f,3};
        assertTrue(validCurve(a,534,557));
        assertFalse(validCurve(a,522,539));
        assertFalse(validCurve(null,534,557));
        assertFalse(validCurve(new float[7],534,557));
        a[6]=Float.NaN;
        assertFalse(validCurve(a,534,557));
        a[6]=268;
        assertFalse(validCurve(a,534,557));
        a[6]=140;
        a[7]=0;
        assertFalse(validCurve(a,534,557));
    }

    @Test public void blurTransformNeedsFinitePositiveScalesAndNoSkewOrPerspective() {
        var m=new float[]{2,0,-4,0,2,12,0,0,1};
        assertTrue(validMatrix(m));
        for (int i=0;i<m.length;i++) {
            var bad=m.clone();
            bad[i]=Float.NaN;
            assertFalse(validMatrix(bad));
        }
        m[1]=1;
        assertFalse(validMatrix(m));
        m[1]=0;
        m[0]=-1;
        assertFalse(validMatrix(m));
    }
}
