package dev.howard.colorosenhance.controlcenter;

import android.app.Application;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class)
public class MediaSeekGestureTest {
    interface Listener { void seek(int position); }
    static class Bar extends SeekBar {
        private Listener mOnSeekBarChangeListener;
        Bar() { super(RuntimeEnvironment.getApplication()); setClickable(true); setMax(300000); }
        @Override public boolean isShown() { return true; }
        void setOnSeekBarChangeListener(Listener next) { mOnSeekBarChangeListener = next; }
    }
    static final class ModernBar extends Bar {}
    static class Progress {
        boolean available = true;
        boolean getSeekAvailable() { return available; }
    }
    static class Model {
        Progress _data = new Progress();
        int calls, position;
        void attachTouchSeekBarHandlers(Bar bar) {
            calls++;
            bar.setOnSeekBarChangeListener((Listener) value -> position = value);
        }
    }
    static class Panel extends FrameLayout {
        Model seekBarViewModel = new Model();
        int swipes;
        Panel() { super(RuntimeEnvironment.getApplication()); }
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked()!=MotionEvent.ACTION_MOVE) return false;
            swipes++;
            return true;
        }
        void send(int action, int x) {
            MotionEvent e = MotionEvent.obtain(0,10,action,x,40,0);
            try { dispatchTouchEvent(e); } finally { e.recycle(); }
        }
    }

    @Test public void downProtectsOnlyTheSeekStreamAndReleasesOnUpOrCancel() throws Exception {
        Panel panel = new Panel();
        Bar bar = new ModernBar();
        panel.addView(bar,800,100);
        panel.measure(0x40000000 | 900,0x40000000 | 100);
        panel.layout(0,0,900,100);
        var gesture = new MediaSeekGesture(Panel.class,bar);
        bar.setOnTouchListener((v,e) -> {
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN) gesture.down(panel);
            if (e.getActionMasked()==MotionEvent.ACTION_UP && bar.mOnSeekBarChangeListener!=null)
                bar.mOnSeekBarChangeListener.seek(123000);
            return true;
        });
        for (int end : new int[]{MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP}) {
            panel.send(MotionEvent.ACTION_DOWN,200);
            panel.send(MotionEvent.ACTION_MOVE,540);
            panel.send(end,580);
        }
        assertEquals(0,panel.swipes);
        assertEquals(1,panel.seekBarViewModel.calls);
        assertEquals(123000,panel.seekBarViewModel.position);
        panel.seekBarViewModel._data.available = false;
        panel.send(MotionEvent.ACTION_DOWN,210);
        panel.send(MotionEvent.ACTION_MOVE,540);
        panel.send(MotionEvent.ACTION_UP,610);
        assertEquals(1,panel.swipes);
        assertNull(bar.mOnSeekBarChangeListener);
    }

    @Test public void respectsExistingHandlersEditModeAndChangingViewModels() throws Exception {
        Panel panel = new Panel();
        Bar bar = new Bar();
        panel.addView(bar);
        var gesture = new MediaSeekGesture(Panel.class,bar);
        bar.setEnabled(false);
        assertFalse(gesture.down(panel));
        bar.setEnabled(true);
        assertTrue(gesture.down(panel));
        Model old = panel.seekBarViewModel;
        panel.seekBarViewModel = new Model();
        assertTrue(gesture.down(panel));
        bar.mOnSeekBarChangeListener.seek(81000);
        assertEquals(0,old.position);
        assertEquals(81000,panel.seekBarViewModel.position);
        Listener other = position -> {};
        bar.setOnSeekBarChangeListener(other);
        assertTrue(gesture.down(panel));
        gesture.close();
        assertSame(other,bar.mOnSeekBarChangeListener);
    }
}
