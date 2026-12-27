package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class, qualifiers="560dpi")
public class NotificationFolderPanelTest {
    private final Application context=RuntimeEnvironment.getApplication();
    private final View dots=new View(context);
    private final NotificationFolderPanel panel=new NotificationFolderPanel(context,dots,true);

    private void layout(int height) {
        int mode=View.MeasureSpec.EXACTLY;
        panel.measure(View.MeasureSpec.makeMeasureSpec(189,mode),View.MeasureSpec.makeMeasureSpec(height,mode));
        panel.layout(0,0,189,height);
        panel.setInteractive(true,true);
    }

    private Rect bounds() {
        return new Rect(panel.surfaceBounds());
    }

    @Test public void materialStaysCenteredForEveryIntermediateSize() {
        for (int height : new int[]{322,644,2093}) {
            panel.transition(false,false);
            layout(height);
            assertEquals(49,bounds().width());
            assertEquals(287,bounds().height());
            panel.transition(true,true);
            Rect previous=bounds();
            for (int i=0;i<100;i++) {
                panel.advance(.008f,true);
                Rect current=bounds();
                assertEquals(1f,panel.getAlpha(),0f);
                assertTrue(current.width()>=previous.width() && current.height()>=previous.height());
                assertEquals(height,current.top+current.bottom,1);
                assertEquals(current,panel.controls.getClipBounds());
                assertEquals(1f,dots.getAlpha()+panel.controls.getAlpha(),.001f);
                previous=current;
            }
            assertEquals(new Rect(0,0,189,height),bounds());
            panel.transition(false,true);
            for (int i=0;i<100;i++) panel.advance(.008f,true);
            assertEquals(49,bounds().width());
        }
    }

    @Test public void rapidReverseKeepsCurrentGeometryAlphaAndVelocity() {
        layout(2093);
        panel.transition(true,true);
        for (int i=0;i<8;i++) panel.advance(.01f,true);
        float before=panel.progress();
        assertTrue(before>0f && before<1f);
        Rect rect=bounds();
        float alpha=dots.getAlpha();
        panel.transition(false,true);
        assertEquals(rect,bounds());
        assertEquals(alpha,dots.getAlpha(),.001f);
        panel.advance(.008f,true);
        assertTrue(panel.progress()>before);
        for (int i=0;i<10;i++) panel.advance(.01f,true);
        assertTrue(panel.progress()<before && panel.progress()>0);
        Rect midpoint=bounds();
        panel.transition(true,true);
        assertEquals(midpoint,bounds());
        for (int i=0;i<100;i++) panel.advance(.008f,true);
        assertEquals(1f,panel.progress(),0f);
        panel.transition(false,false);
        assertFalse(panel.advance(.01f,true));
        assertEquals(0f,panel.progress(),0f);
    }

    @Test public void firstPageRebuildCannotSkipHalfTheContraction() {
        layout(2093);
        panel.transition(true,false);
        panel.transition(false,true);
        float previous=1f;
        for (int i=0;i<90;i++) {
            panel.advance(i==4 ? .130f : .008f,true);
            assertTrue(panel.progress()<=previous);
            assertTrue(previous-panel.progress()<=NotificationFolderPanel.MAX_STEP+.0001f);
            previous=panel.progress();
        }
        assertEquals(0f,previous,0f);
    }

    @Test public void flickFeedbackDoesNotConsumeTouchesBeyondTheStrip() {
        layout(644);
        panel.controls.setClickable(true);
        panel.confirmFlick();
        float peak=0f;
        for (int i=0;i<100;i++) {
            float before=panel.progress();
            panel.advance(.01f,true);
            assertTrue(Math.abs(before-panel.progress())<=NotificationFolderPanel.MAX_STEP+.0001f);
            peak=Math.max(panel.progress(),peak);
            assertFalse(down(94,241));
        }
        assertTrue(peak>.65f);
        assertEquals(0f,panel.progress(),.0001f);
    }

    @Test public void disablingAnimationsImmediatelySettlesAndCannotReopen() {
        layout(644);
        panel.transition(true,true);
        assertTrue(panel.advance(.20f,true));
        assertEquals(.12f,panel.progress(),.00001f);
        assertFalse(panel.advance(.01f,false));
        assertEquals(1,panel.progress(),0);
        panel.transition(false,true);
        assertFalse(panel.advance(.01f,false));
        assertFalse(panel.advance(.08f,true));
        assertEquals(0,panel.progress(),0);
    }

    private boolean down(float x,float y) {
        var event=MotionEvent.obtain(1,1,MotionEvent.ACTION_DOWN,x,y,0);
        boolean handled=panel.dispatchTouchEvent(event);
        event.setAction(MotionEvent.ACTION_CANCEL);
        panel.dispatchTouchEvent(event);
        event.recycle();
        return handled;
    }

    @Test public void closingPanelImmediatelyReleasesNotificationArea() {
        layout(644);
        panel.indicator.setClickable(true);
        panel.controls.setClickable(true);
        assertTrue(down(25,322));
        assertFalse(down(49,322));
        assertFalse(down(25,160));
        panel.transition(true,false);
        assertTrue(down(94,241));
        panel.transition(false,true);
        assertFalse(down(94,241));
        assertTrue(down(25,322));
        panel.setInteractive(false,true);
        assertFalse(down(25,322));
    }

    @Test public void exclusionIsLocalAndReleasedOnHideOrOptOut() {
        layout(644);
        assertEquals(java.util.List.of(new Rect(0,178,49,465)),panel.getSystemGestureExclusionRects());
        panel.transition(true,false);
        assertEquals(java.util.List.of(new Rect(0,0,189,644)),panel.getSystemGestureExclusionRects());
        panel.setInteractive(true,false);
        assertTrue(panel.getSystemGestureExclusionRects().isEmpty());
        panel.setInteractive(true,true);
        panel.setInteractive(false,true);
        assertTrue(panel.getSystemGestureExclusionRects().isEmpty());
    }
}
