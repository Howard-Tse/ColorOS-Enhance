package dev.lsposed.fluidcloud;

import static org.junit.Assert.*;
import android.app.Application;
import android.graphics.Insets;
import android.view.View;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.notifications.NotificationFolders.Placement;
import dev.howard.colorosenhance.notifications.NotificationFolders.Sidebar;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class NotificationFolderLayoutTest {
    static final Sidebar LIQUID=new Sidebar(true,false,false,24,false,Placement.ZERO,Placement.ZERO,
            dev.howard.colorosenhance.notifications.NotificationFolders.Style.LIQUID,Sidebar.DEFAULT_ROWS);
    private static NotificationFolderLayout wide(int column,int left,int right,int n) {
        return NotificationFolderLayout.measure(780,360,Insets.of(left,28,right,24),column,1,n,LIQUID);
    }

    @Test public void classicNeedsRoomForItsOwnWiderColumn() {
        var classic=NotificationFolderLayout.measure(780,360,Insets.NONE,62,1,4,Sidebar.DEFAULT);
        assertEquals(54,classic.width());
        assertEquals(46,classic.row());
        assertFalse(classic.pinned());
        assertTrue(NotificationFolderLayout.measure(780,360,Insets.NONE,72,1,4,Sidebar.DEFAULT).pinned());
    }

    @Test public void pinDependsOnlyOnColumnNotDetailWidthOrNumberOfFolders() {
        var l=wide(62,0,0,4);
        assertEquals(44,l.width());
        assertTrue(l.pinned());
        assertTrue(wide(62,0,0,30).pinned());
        assertFalse(wide(61,0,0,1).pinned());
        assertFalse(wide(0,0,0,4).pinned());
    }

    @Test public void rotatingCutoutChangesSafeLeftButNeverMovesRailToTheRight() {
        var same=wide(90,40,0,5);
        var other=wide(90,0,40,5);
        assertEquals(52,same.left());
        assertFalse(same.pinned());
        assertTrue(other.pinned());
        assertEquals(18,other.left());
        assertEquals(740,other.safeRight());
        assertTrue(wide(96,40,0,5).pinned());
    }

    @Test public void placementRecomputesPinningAndClampsDetailAndBothAxes() {
        var options=new Sidebar(true,false,false,24,false,new Placement(120,320),new Placement(-120,-320),LIQUID.style(),7);
        var safe=Insets.of(36,42,20,46);
        var wide=NotificationFolderLayout.measure(780,360,safe,80,1,3,options);
        assertEquals(48,wide.left());
        assertFalse(wide.pinned());
        assertEquals(42,wide.top());
        assertEquals(42,wide.detailTop(54,83));
        var tall=NotificationFolderLayout.measure(360,780,safe,180,1,3,options);
        assertFalse(tall.pinned());
        assertEquals(136,tall.left());
        assertEquals(734,tall.top()+tall.height());
        assertEquals(651,tall.detailTop(760,83));
    }

    @Test public void exactFitUsesAllRowsAndOverflowReservesRealNeighbourSlots() {
        assertEquals(7,wide(100,0,0,7).rows());
        assertEquals(0,wide(100,0,0,7).peek());
        var l=wide(100,0,0,8);
        assertEquals(6,l.rows());
        assertEquals(22,l.peek());
        assertEquals(308,l.height());
        assertEquals(28,l.top());
    }

    @Test public void portraitCapIncludesHomeAndReusesOneRowForBothNeighbours() {
        for (int cap:new int[]{3,5,7,10}) {
            var prefs=new Sidebar(false,true,true,24,true,Placement.ZERO,Placement.ZERO,LIQUID.style(),cap);
            var fit=NotificationFolderLayout.measure(360,780,Insets.NONE,0,1,cap,prefs);
            assertEquals(cap,fit.rows());
            assertEquals(0,fit.peek());
            var overflow=NotificationFolderLayout.measure(360,780,Insets.NONE,0,1,cap+1,prefs);
            assertEquals(fit.height(),overflow.height());
            assertEquals(fit.top(),overflow.top());
            assertEquals(cap-1,overflow.rows());
            assertEquals(22,overflow.peek());
            assertEquals(overflow,NotificationFolderLayout.measure(360,780,Insets.NONE,0,1,33,prefs));
            var wide=NotificationFolderLayout.measure(780,360,Insets.NONE,200,1,33,prefs);
            assertEquals(6,wide.rows());
            var window=new NotificationFolderWindow();
            window.bind(33,overflow.rows(),32);
            window.begin();
            window.point(-1);
            while (window.more(-1)) assertTrue(window.advance()>=0);
            assertEquals(0,window.first());
        }
    }

    @Test public void negativeOffsetKeepsTheCollapsedStripOutOfTheRotatingCamera() {
        for (var style:dev.howard.colorosenhance.notifications.NotificationFolders.Style.values()) {
            var options=new Sidebar(true,false,false,24,false,Placement.ZERO,new Placement(-120,0),style,7);
            var left=NotificationFolderLayout.measure(2772,1272,Insets.of(141,0,0,56),210,3.5f,5,options);
            assertFalse(left.pinned());
            assertEquals(183,left.left());
            var right=NotificationFolderLayout.measure(2772,1272,Insets.of(0,0,141,56),140,3.5f,5,options);
            assertFalse(right.pinned());
            assertEquals(0,right.left());
            var fit=NotificationFolderLayout.measure(1272,2772,Insets.NONE,0,3.5f,7,options);
            var more=NotificationFolderLayout.measure(1272,2772,Insets.NONE,0,3.5f,26,options);
            assertEquals(fit.height(),more.height());
            assertEquals(fit.top(),more.top());
        }
    }

    @Test public void dimensionsArePixelsAndUnusableAreasAreRejected() {
        var l=NotificationFolderLayout.measure(1272,2772,Insets.of(0,120,0,96),200,3.5f,33,LIQUID);
        assertFalse(l.pinned());
        assertEquals(154,l.row());
        assertTrue(l.top()>=120 && l.top()+l.height()<=2676);
        assertNull(NotificationFolderLayout.measure(780,360,Insets.of(0,200,0,150),90,1,10,Sidebar.DEFAULT));
    }

    static class ExpandableNotificationRow extends View {
        ExpandableNotificationRow() { super(RuntimeEnvironment.getApplication()); }
    }

    @Test public void columnFollowsRealLayoutNotSwipeTranslation() {
        var root=new FrameLayout(RuntimeEnvironment.getApplication());
        var list=new FrameLayout(root.getContext());
        var row=new ExpandableNotificationRow();
        root.addView(list);
        list.addView(row);
        list.layout(20,0,760,360);
        row.layout(100,10,640,84);
        list.setTranslationX(-80);
        row.setTranslationX(42);
        assertEquals(120,NotificationFolderLayout.columnLeft(list,root));
        row.layout(20,10,720,84);
        assertEquals(40,NotificationFolderLayout.columnLeft(list,root));
    }
}
