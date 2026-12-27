package dev.lsposed.fluidcloud;

import android.app.Application;
import android.graphics.Insets;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.notifications.NotificationFolders;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="zh-rCN-mdpi")
public class NotificationFolderTrackTest {
    private final Application context=RuntimeEnvironment.getApplication();
    private final AtomicInteger selected=new AtomicInteger(-1);
    private final NotificationFolderTrack track=new NotificationFolderTrack(context,true,selected::set);
    private final NotificationFolderLayout layout=NotificationFolderLayout.measure(780,360,Insets.of(0,28,0,24),
            100,1,12,NotificationFolderLayoutTest.LIQUID);

    private void mount() {
        var pages=new ArrayList<NotificationFolderIndex.Section>();
        for (int i=1;i<=11;i++) {
            var folder=new NotificationFolders.Folder("f"+i,"收纳夹"+i,""+i,true,NotificationFolders.Summary.COUNT,NotificationFolders.NONE);
            pages.add(new NotificationFolderIndex.Section(folder,List.of(),Set.of(),Set.of()));
        }
        track.bind(pages,layout);
        fit(track,layout.width(),layout.height());
    }
    private static void fit(View v,int w,int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);
    }
    private View page(int index) { return track.getChildAt(index+1); }

    @Test public void neighbourIconsUseRealDestinationsAndOnlyAppearOnAvailableSides() {
        mount();
        track.aim(0,0,0,true);
        track.advance(.01f,true,0);
        assertEquals("通知中心",page(0).getContentDescription());
        assertEquals(44,page(0).getY()+22,0);
        assertEquals(View.VISIBLE,page(6).getVisibility());
        assertTrue(page(6).getScaleX()<page(5).getScaleX());
        assertTrue(page(6).getAlpha()<page(5).getAlpha());
        assertEquals(View.INVISIBLE,page(7).getVisibility());
        assertTrue(page(6).performClick());
        assertEquals(6,selected.get());
        View same=page(6);
        track.aim(3,6,6,true);
        track.advance(.01f,true,1);
        assertSame(same,page(6));
        assertEquals(View.INVISIBLE,page(0).getVisibility());
        assertEquals(11,page(2).getY()+22,0);
        assertEquals(297,page(9).getY()+22,0);
        assertTrue(page(2).getContentDescription().toString().startsWith("收纳夹2"));
        assertTrue(page(9).getContentDescription().toString().startsWith("收纳夹9"));
        assertEquals(1.08f,page(6).getScaleX(),.001f);
        assertEquals(3.52f,page(6).getTranslationX(),.001f);
        track.aim(6,11,11,false);
        assertTrue(track.advance(.012f,true,1));
        assertFalse(track.advance(.012f,false,1));
        assertEquals(View.INVISIBLE,page(4).getVisibility());
        assertEquals(View.VISIBLE,page(5).getVisibility());
        assertEquals(264,track.center(),0);
    }

    @Test public void scrollWhileTouchIsOwnedDoesNotMoveTheTouchTarget() {
        mount();
        track.aim(6,11,11,true);
        track.advance(.008f,true,1);
        var actions=new ArrayList<Integer>();
        track.setOnTouchListener((v,e) -> { actions.add(e.getActionMasked()); return true; });
        for (int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}) {
            var event=MotionEvent.obtain(0,1,action,14,action==0 ? 264 : -500,0);
            assertTrue(track.dispatchTouchEvent(event));
            event.recycle();
            track.aim(0,0,0,true);
            track.advance(.008f,true,1);
        }
        assertEquals(List.of(0,2,1),actions);
        assertEquals(-1,selected.get());
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void classicAndLiquidTextIsMeasuredAndDrawnInsideItsOwnLine() {
        for (boolean classic:new boolean[]{false,true}) {
            var detail=new NotificationFolderDetail(context,classic);
            detail.bind(null,5);
            fit(detail,classic?252:208,classic?76:83);
            if (!classic) detail.expand(1,.016f,true);
            var lines=new ArrayList<View>();
            detail.findViewsWithText(lines,"通知中心",View.FIND_VIEWS_WITH_TEXT);
            detail.findViewsWithText(lines,"5 个收纳夹",View.FIND_VIEWS_WITH_TEXT);
            assertEquals(2,lines.size());
            for (View line:lines) {
                assertEquals(line.getHeight(),line.getMeasuredHeight());
                assertEquals(line.getWidth(),line.getMeasuredWidth());
                var bitmap=android.graphics.Bitmap.createBitmap(line.getWidth(),line.getHeight(),
                        android.graphics.Bitmap.Config.ARGB_8888);
                line.draw(new android.graphics.Canvas(bitmap));
                int pixels=0;
                for (int y=0;y<line.getHeight();y++) for (int x=0;x<line.getWidth();x++)
                    if ((bitmap.getPixel(x,y)>>>24)>0) pixels++;
                assertTrue(pixels>20);
            }
        }
    }

    @Test public void labelGrowsIntoDetailWithoutReplacingMaterialOrTakingInput() {
        var contour=new NotificationFolderContour(context);
        var detail=contour.detail;
        detail.setLayoutParams(new FrameLayout.LayoutParams(208,83));
        detail.bind(null,5);
        fit(detail,208,83);
        View background=contour.getChildAt(0);
        assertEquals(38,detail.surfaceHeight());
        int width=detail.surfaceWidth();
        for (float amount:new float[]{.1f,.55f,.8f,1f}) {
            detail.expand(amount,.016f,true);
            assertSame(background,contour.getChildAt(0));
            assertTrue(detail.surfaceWidth()>=width);
            width=detail.surfaceWidth();
        }
        assertEquals(83,detail.surfaceHeight());
        assertEquals(208,detail.surfaceWidth());
        var tap=MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,60,42,0);
        assertFalse(contour.dispatchTouchEvent(tap));
        tap.recycle();
    }
}
