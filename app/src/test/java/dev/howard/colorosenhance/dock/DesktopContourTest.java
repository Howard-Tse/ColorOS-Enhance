package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.*;
import static org.junit.Assert.*;

import android.app.Activity;
import android.graphics.*;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import java.util.Map;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="560dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesktopContourTest {
    private static Path arc(Rect box, int r) {
        Path p = new Path();
        p.addRoundRect(new RectF(box),r,r,Path.Direction.CW);
        return p;
    }

    @Test public void restoresLauncherCornerFromTheArcWithoutAssumingTheOrigin() {
        for (int w : new int[]{196,514,1094}) {
            int r = w==196 ? 70 : 98;
            Rect box = new Rect(33,34,33+w,34+Math.min(w,514));
            Path p = DesktopContour.fromLauncher(arc(box,r), box, r);
            float[] pts = p.approximate(.05f);
            int checked = 0;
            for (int i=0;i<pts.length;i+=3) {
                double x = r-Math.min(pts[i+1]-box.left,box.right-pts[i+1]);
                double y = r-Math.min(pts[i+2]-box.top,box.bottom-pts[i+2]);
                if (x<=0 || y<=0) continue;
                assertEquals("continuous corner",r,Math.cbrt(x*x*x+y*y*y),.12);
                checked++;
            }
            assertTrue(checked>40);
        }
    }

    @Test public void circularAndNonstandardMasksRemainIntact() {
        Rect box = new Rect(5,12,201,208);
        Path circle = arc(box,98);
        assertSame(circle, DesktopContour.fromLauncher(circle,box,98));
        Path custom = new Path();
        custom.addRoundRect(new RectF(box),new float[]{70,70,70,70,20,20,70,70},Path.Direction.CW);
        assertSame(custom, DesktopContour.fromLauncher(custom,box,70));
        Path empty = new Path();
        assertSame(empty, DesktopContour.fromLauncher(empty,box,70));
    }

    @Test public void edgeLightTracksAllFourVisibleCornersAtBothCardSizesAndOnIcons() throws Exception {
        for (int w : new int[]{196,514,1094}) {
            int h=Math.min(w,514), r=w==196 ? 70 : 98;
            Rect b=new Rect(11,11,11+w,11+h);
            var rim=new DesktopRim(new FrameLayout(RuntimeEnvironment.getApplication()),b,r,
                    DesktopContour.fromLauncher(arc(b,r),b,r),w==196 ? ICON_RIM : WIDGET_RIM);
            var node=new RenderNode("edge");
            node.setPosition(0,0,w+22,h+22);
            Canvas c=node.beginRecording(w+22,h+22);
            c.drawColor(Color.GRAY);
            rim.draw(c);
            node.endRecording();
            Bitmap image=DesktopBevelTest.pixels(node,w+22,h+22);
            for(boolean right:new boolean[]{false,true}) for(boolean bottom:new boolean[]{false,true}) {
                int highlights=0;
                for (int y=0;y<r;y++) for(int x=0;x<r;x++) {
                    double dx=r-x-.5,dy=r-y-.5;
                    double depth=r-Math.cbrt(dx*dx*dx+dy*dy*dy);
                    int color=image.getPixel(right?b.right-1-x:b.left+x,bottom?b.bottom-1-y:b.top+y);
                    if(depth<-.65 || depth>19) assertEquals(Color.GRAY,color);
                    if(depth>1 && depth<2.5 && Math.abs(x-y)<8 && color!=Color.GRAY) highlights++;
                }
                assertTrue("missing light near the diagonal for "+w,highlights>5);
            }
        }
    }

    @Test public void groupRimFadesWithItsChildWithoutApplyingTheWorkspaceFadeTwice() {
        var host=new FrameLayout(RuntimeEnvironment.getApplication());
        var carousel=new FrameLayout(host.getContext());
        var child=new View(host.getContext());
        host.addView(carousel);
        carousel.addView(child);
        host.setAlpha(.35f);
        assertEquals(255,DesktopCards.childAlpha(child,host));
        carousel.setAlpha(.8f);
        child.setAlpha(.5f);
        assertEquals(102,DesktopCards.childAlpha(child,host));
        carousel.setVisibility(View.INVISIBLE);
        assertEquals(0,DesktopCards.childAlpha(child,host));
        carousel.removeView(child);
        assertEquals(0,DesktopCards.childAlpha(child,host));
    }

    @Test public void badgeFadeIsLocalAndReversibleWithSharedIconGeometry() throws Exception {
        var icon = new DesktopGlassTest.Icon();
        icon.layout(0,0,290,318);
        var api = new DesktopRim.Icons(icon.getClass());
        DesktopRim rim = api.resolve(icon,null), neighbour = api.resolve(icon,null);
        var node = new RenderNode("notification badge");
        node.setPosition(0,0,580,318);
        var none = new DesktopGlassTest.DotInfo(false,false);
        var dot = new DesktopGlassTest.DotInfo(true,false);
        var number = new DesktopGlassTest.DotInfo(false,true);
        var sequence = new DesktopGlassTest.DotInfo[]{null,number,none,dot,dot,number,null};
        for (int i=0;i<sequence.length;i++) {
            icon.mDotInfo = sequence[i];
            icon.mForceHideDot = i==4;
            boolean present = i==1 || i==3 || i==5;
            api.updateBadge(icon,rim);
            Canvas c = node.beginRecording(580,318);
            c.drawColor(Color.DKGRAY);
            rim.draw(c);
            c.translate(290,0);
            neighbour.draw(c);
            node.endRecording();
            Bitmap image = DesktopBevelTest.pixels(node,580,318);
            int center = image.getPixel(145,35);
            assertNotEquals(Color.DKGRAY,center);
            assertEquals(center,image.getPixel(435,35));
            int count=0;
            for (int y=34;y<85;y++) for (int x=175;x<243;x++) {
                int pixel = image.getPixel(x,y), other = image.getPixel(x+290,y);
                if (present && Math.hypot(x+.5-233.2,y+.5-44.78)<36) {
                    if (other!=Color.DKGRAY) count++;
                    assertEquals(Color.DKGRAY,pixel);
                } else if (!present) assertEquals(other,pixel);
            }
            if (present) assertTrue(count>20);
        }
    }

    @Test public void focusAndHomeScaleKeepTheSameRimButCloseRemovesIt() throws Exception {
        try (var scenario=Robolectric.buildActivity(Activity.class).setup()) {
            var activity=scenario.get();
            var row=new FrameLayout(activity);
            var icon=new DesktopGlassTest.Icon();
            row.addView(icon,290,318);
            activity.setContentView(row);
            row.layout(0,0,1000,1200);
            icon.layout(0,0,290,318);
            var hooks=new DesktopGlassHooks(activity.getSharedPreferences("desktop",0),
                    icon.getClass(), FrameLayout.class, FrameLayout.class);
            var host=new DesktopGlassHost(hooks,row,null,null);
            ReflectionHelpers.setField(host,"iconApi",new DesktopRim.Icons(icon.getClass()));
            Map<View,DesktopRim> icons=ReflectionHelpers.getField(host,"icons");
            host.onPreDraw();
            DesktopRim original=icons.get(icon);
            assertNotNull(original);
            assertNotNull(original.getCallback());
            host.onWindowFocusChanged(false);
            host.onWindowVisibilityChanged(View.INVISIBLE);
            assertSame(original,icons.get(icon));
            host.onWindowVisibilityChanged(View.VISIBLE);
            for (float k:new float[]{.65f,.80f,.97f,1f}) {
                row.setScaleX(k);
                row.setScaleY(k);
                row.setAlpha(k);
                host.onPreDraw();
                assertSame(original,icons.get(icon));
            }
            host.onWindowFocusChanged(true);
            host.onPreDraw();
            assertSame(original,icons.get(icon));
            host.close();
            assertNull(original.getCallback());
            assertTrue(icons.isEmpty());
        }
    }
}
