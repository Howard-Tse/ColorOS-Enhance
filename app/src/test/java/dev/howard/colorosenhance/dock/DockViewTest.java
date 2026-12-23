package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.dock.DockOption.*;
import static org.junit.Assert.*;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="w402dp-h870dp-port-mdpi")
public class DockViewTest {
    public static class Bubble extends View {
        public float mTextAlpha=.7f;
        boolean visible=true;
        public boolean getIconVisible() { return visible; }
        public Bubble(Context c){super(c);}
        public void getIconBounds(Rect out){out.set(10,10,70,70);}
        public void setTextAlpha(float alpha){mTextAlpha=alpha;}
        public boolean hasDot(){return false;}
    }

    public static class NativeBubble extends Bubble {
        int size=60,rebinds;
        final Drawable drawable=new ColorDrawable(0xff336699);
        NativeBubble(Context ctx) {super(ctx);}
        public int getIconSize() {return size;}
        public void setIconSize(int px) {size=px;}
        public Drawable getIcon() {return drawable;}
        public void setIcon(Drawable value) {
            assertSame(drawable,value);
            drawable.setBounds(0,0,size,size);
            rebinds++;
        }
        @Override public void getIconBounds(Rect out) {out.set(10,10,10+size,10+size);}
    }

    public static class PressSeat extends FrameLayout {
        boolean drag,spring;
        public PressSeat(Context context) { super(context); }
        public boolean isDragging() {return drag;}
        public boolean isMoving() {return spring;}
        @Override public boolean isShown() {return true;}
        @Override public int getWindowVisibility() {return VISIBLE;}
    }

    @Test public void temporaryDragDoesNotResetTheWindowAnchor() {
        Context ctx=RuntimeEnvironment.getApplication();
        var root=new FrameLayout(ctx);
        var seat=new PressSeat(ctx);
        var row=new FrameLayout(ctx);
        root.addView(seat);
        seat.addView(row);
        row.addView(new Bubble(ctx));
        root.layout(0,0,402,874);
        seat.layout(0,741,402,830);
        row.layout(0,10,402,80);
        View shortcut=row.getChildAt(0);
        shortcut.layout(10,0,80,70);
        boolean overlapping=seat.getHasOverlappingRendering();
        var host=new DockHost(seat,row,ctx.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true,Y.key,37)));
        try {
            assertFalse(seat.getHasOverlappingRendering());
            int anchored=seat.getTop();
            assertNotEquals(741,anchored);
            DockGeometry geometry=ReflectionHelpers.getField(host,"geometry");
            for (boolean moving:new boolean[]{true,false,true,false}) {
                seat.drag=moving;
                shortcut.layout(moving?38:10,0,moving?108:80,70);
                host.layout();
                assertEquals(anchored,seat.getTop());
                assertEquals(geometry,ReflectionHelpers.getField(host,"geometry"));
                if (moving) {
                    assertEquals(1,shortcut.getScaleX(),0);
                    assertEquals(0,shortcut.getTranslationX(),0);
                } else {
                    float pivot=shortcut.getPivotX();
                    assertEquals(geometry.first(),shortcut.getX()+pivot+(35-pivot)*shortcut.getScaleX(),.01);
                    assertEquals(geometry.icon(),shortcut.getScaleX()*70,.01);
                }
            }
        } finally {host.release();}
        assertEquals(741,seat.getTop());
        assertEquals(overlapping,seat.getHasOverlappingRendering());
    }

    @Test public void letNativeSpringFinishBeforeReapplyingTheCustomRow() {
        Context ctx=RuntimeEnvironment.getApplication();
        var seat=new PressSeat(ctx);
        var row=new FrameLayout(ctx);
        var icon=new Bubble(ctx);
        seat.addView(row);
        row.addView(icon);
        seat.layout(0,0,402,150);
        row.layout(0,0,402,150);
        icon.layout(42,10,112,80);
        var host=new DockHost(seat,row,ctx.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true)));
        try {
            host.scene(ReflectionHelpers.getField(host,"normal"),false);
            float offset=icon.getTranslationX(),size=icon.getScaleX();
            assertNotEquals(0,offset,.01);
            seat.drag=true;
            ReflectionHelpers.callInstanceMethod(host,"beforeDraw");
            assertEquals(0,icon.getTranslationX(),0);
            seat.drag=false;
            seat.spring=true;
            icon.setTranslationX(14);
            icon.setScaleX(.83f);
            host.layout();
            ReflectionHelpers.callInstanceMethod(host,"beforeDraw");
            assertEquals(14,icon.getTranslationX(),0);
            assertEquals(.83f,icon.getScaleX(),0);
            icon.setTranslationX(0);
            icon.setScaleX(1);
            seat.spring=false;
            ReflectionHelpers.callInstanceMethod(host,"beforeDraw");
            assertEquals(offset,icon.getTranslationX(),.01);
            assertEquals(size,icon.getScaleX(),.01);
            // Late child-only writes do not call Hotseat.onLayout.
            icon.setScaleX(1);
            icon.setTranslationX(0);
            icon.offsetLeftAndRight(-74);
            ReflectionHelpers.callInstanceMethod(host,"beforeDraw");
            float pivot=icon.getPivotX();
            assertEquals(201,icon.getX()+pivot+(icon.getWidth()*.5f-pivot)*icon.getScaleX(),.01);
            assertEquals(size,icon.getScaleX(),.01);
            DockIcons icons=ReflectionHelpers.getField(host,"icons");
            assertFalse(icons.displaced());
        } finally {host.release();}
    }

    @Test public void popupOwnsBothFadesIncludingTheLastTransparentDraw() {
        Context ctx=RuntimeEnvironment.getApplication();
        var host=new FrameLayout(ctx);
        var blur=new PressSeat(ctx);
        host.addView(blur);
        for (float alpha:new float[]{0,.1f,1,.3f,0}) {
            blur.setAlpha(alpha);
            assertSame(blur,DockHost.overlayView(host,PressSeat.class));
            assertNull(DockHost.overlayView(host,Bubble.class));
        }
        host.removeView(blur);
        assertNull(DockHost.overlayView(host,PressSeat.class));
        assertNull(DockHost.overlayView(host,null));
    }

    @Test public void nativeSizingUsesTheSystemBaselineAndNeverCompounds() {
        var ctx=RuntimeEnvironment.getApplication();
        var row=new FrameLayout(ctx);
        NativeBubble icon=new NativeBubble(ctx);
        row.addView(icon);
        icon.layout(0,0,100,100);
        var icons=new DockIcons(row,NativeBubble.class);
        for (int percent:new int[]{100,95,95,120,120,100}) {
            var c=new DockConfig(Map.of(SIZE.key,percent));
            assertEquals(60,icons.systemSize());
            var g=DockGeometry.fit(c,402,140,1,1,0,icons.systemSize());
            icons.apply(g,c,1);
            assertEquals(Math.round(.6f*percent),icon.getIconSize());
            assertEquals(1,icon.getScaleX(),0);
            assertEquals(1,icon.getScaleY(),0);
            assertEquals(g.first(),icon.getX()+10+icon.size*.5f,.01);
        }
        assertEquals(3,icon.rebinds);
        assertEquals(60,icon.drawable.getBounds().width());
        icons.restore();
        assertEquals(3,icon.rebinds);
    }

    @Test public void restoreOnlySizesStillOwnedByDockAndAdoptSystemChanges() {
        var ctx=RuntimeEnvironment.getApplication();
        var row=new FrameLayout(ctx);
        NativeBubble icon=new NativeBubble(ctx);
        row.addView(icon);
        icon.layout(0,0,100,100);
        var icons=new DockIcons(row,NativeBubble.class);
        var c=new DockConfig(Map.of(SIZE.key,125));
        icons.apply(DockGeometry.fit(c,402,140,1,1,0,icons.systemSize()),c,1);
        assertEquals(75,icon.size);
        icon.setIconSize(64);
        assertEquals(64,icons.systemSize());
        icons.apply(DockGeometry.fit(c,402,140,1,1,0,icons.systemSize()),c,1);
        assertEquals(80,icon.size);
        icons.restore();
        assertEquals(64,icon.size);
        icons.apply(DockGeometry.fit(c,402,140,1,1,0,icons.systemSize()),c,1);
        icon.setIconSize(58);
        icons.restore();
        assertEquals(58,icon.size);
    }

    @Test public void cameraReturnMatchesTheDrawnSlotEvenWhileTheSeatIsZoomed() {
        var ctx=RuntimeEnvironment.getApplication();
        var drag=new FrameLayout(ctx);
        var parent=new FrameLayout(ctx);
        var seat=new FrameLayout(ctx);
        var row=new FrameLayout(ctx);
        drag.addView(parent);
        parent.addView(seat);
        seat.addView(row);
        parent.layout(12,200,1284,2772);
        parent.scrollTo(12,25);
        seat.layout(0,2225,1272,2725);
        row.layout(5,40,1267,290);
        for (int i=3;i>=0;i--) {
            var icon=new Bubble(ctx);
            row.addView(icon);
            icon.layout(i*290,15,i*290+200,215);
        }
        var icons=new DockIcons(row,Bubble.class);
        var g=new DockGeometry(46,0,1180,328,152,226,220,161,277);
        icons.apply(g,new DockConfig(Map.of("enabled",true)),1);
        Bubble fourth=(Bubble)row.getChildAt(0);
        fourth.visible=false;
        seat.setScaleX(.8f);
        seat.setTranslationY(55);
        var target=new RectF(973,2463,1169,2659);
        icons.returnTarget(fourth,drag,g,target);
        assertEquals(new RectF(938,2448,1164,2674),target);
        assertEquals(row.getLeft()+fourth.getX()+fourth.getPivotX()+
                (40-fourth.getPivotX())*fourth.getScaleX(),target.centerX(),.01f);
        assertEquals(60*fourth.getScaleX(),target.width(),.01f);
        icons.returnTarget(row.getChildAt(3),drag,g,target);
        assertEquals(220,target.centerX(),0);
    }

    @Test public void nativeTargetsSurviveDragDetachOrUnknownViews() {
        var ctx=RuntimeEnvironment.getApplication();
        var seat=new FrameLayout(ctx);
        var row=new FrameLayout(ctx);
        var icon=new Bubble(ctx);
        var other=new View(ctx);
        seat.addView(row);
        row.addView(icon);
        row.addView(other);
        icon.layout(0,0,60,60);
        other.layout(60,0,120,60);
        var icons=new DockIcons(row,Bubble.class);
        var g=new DockGeometry(0,0,400,130,54,76,50,65,100);
        icons.apply(g,new DockConfig(Map.of("enabled",true)),1);
        var original=new RectF(1,2,61,62);
        var target=new RectF(original);
        icons.returnTarget(other,seat,g,target);
        icons.returnTarget(icon,new FrameLayout(ctx),g,target);
        icons.returnTarget(new Bubble(ctx),seat,g,target);
        assertEquals(original,target);
        var missing=new RectF();
        icons.returnTarget(icon,seat,g,missing);
        assertTrue(missing.isEmpty());
        icons.restore();
        icons.returnTarget(icon,seat,g,target);
        assertEquals(original,target);
    }

    private static final class Divider extends FrameLayout {
        Divider(Context ctx) {super(ctx);}
    }

    @Test public void foldRebindsTwoNativeDividersWithoutChangingTheCoverLayout() {
        var ctx=RuntimeEnvironment.getApplication();
        var row=new FrameLayout(ctx);
        row.layout(0,0,1280,180);
        var icons=new DockIcons(row,NativeBubble.class,DockDevice.FOLD,Divider.class);
        var apps=new NativeBubble[12];
        for (int i=0;i<apps.length;i++) {
            var app=new NativeBubble(ctx);
            apps[i]=app;
            row.addView(app);
            app.size=66;
            int x=i*100+(i>=2?20:0)+(i>=7?20:0);
            app.layout(x,0,x+100,160);
        }
        assertEquals(new DockIcons.Layout(12,false),icons.measure());
        var left=new Divider(ctx);
        var right=new Divider(ctx);
        row.addView(right);
        row.addView(left);
        left.layout(200,0,220,160);
        right.layout(720,0,740,160);
        var config=new DockConfig(Map.of(WIDTH_MODE.key,1,GAP_CUSTOM.key,true,GAP.key,300));
        for (int pass=0;pass<2;pass++) {
            left.setVisibility(View.VISIBLE);
            right.setVisibility(View.VISIBLE);
            var inner=icons.measure();
            assertEquals(new DockIcons.Layout(12,true),inner);
            var g=DockGeometry.fit(config,1280,1412,1.8f,inner.count(),0,icons.systemSize(),inner.adaptive());
            icons.apply(g,config,1.8f,inner);
            assertEquals(new DockIcons.Dividers(2,7),icons.dividers());
            assertFalse(icons.displaced());
            assertEquals(g.first()+1.5f*g.spacing(),left.getX()+10,.01);
            assertEquals(g.first()+6.5f*g.spacing(),right.getX()+10,.01);
            for (var line:new Divider[]{left,right}) {
                assertEquals(1,line.getScaleX(),0);
                assertEquals(1,line.getScaleY(),0);
                assertEquals(g.centerY(),line.getY()+80,.01);
            }
            assertTrue(icons.occupies(apps[7],7));
            assertTrue(g.first()-g.icon()/2>=g.x());
            assertTrue(g.first()+11*g.spacing()+g.icon()/2<1280);
            left.setVisibility(View.GONE);
            assertTrue(icons.displaced());
            icons.apply(g,config,1.8f);
            assertEquals(new DockIcons.Dividers(7,0),icons.dividers());
            right.setVisibility(View.GONE);
            assertTrue(icons.displaced());
            var cover=icons.measure();
            assertEquals(new DockIcons.Layout(12,false),cover);
            var plain=DockGeometry.fit(config,1280,1412,1.8f,cover.count(),0,icons.systemSize(),cover.adaptive());
            assertEquals(DockGeometry.fit(config,1280,1412,1.8f,12,0,66),plain);
            icons.apply(plain,config,1.8f,cover);
            assertEquals(DockIcons.Dividers.NONE,icons.dividers());
            assertEquals(0,left.getTranslationX(),0);
            assertEquals(0,right.getTranslationY(),0);
        }
        icons.restore();
    }

    @Test public void crowdedTabletReturnsToNativeSizeAfterRotationAndRemoval() {
        var ctx=RuntimeEnvironment.getApplication();
        var row=new FrameLayout(ctx);
        row.layout(0,0,2120,200);
        var icons=new DockIcons(row,NativeBubble.class,DockDevice.TABLET,Divider.class);
        for (int i=0;i<14;i++) {
            var app=new NativeBubble(ctx);
            row.addView(app);
            app.setIconSize(144);
            app.layout(i*150,0,i*150+164,180);
        }
        var divider=new Divider(ctx);
        row.addView(divider);
        divider.layout(1330,0,1350,180);
        var config=new DockConfig(Map.of(WIDTH_MODE.key,1,GAP_CUSTOM.key,true,GAP.key,150));
        for (int px:new int[]{144,110,144}) {
            var layout=icons.measure();
            int count=layout.count();
            for (int i=0;i<count;i++) ((NativeBubble)row.getChildAt(i)).setIconSize(px);
            var g=DockGeometry.fit(config,2120,3000,2.5f,count,0,icons.systemSize(),layout.adaptive());
            icons.apply(g,config,2.5f);
            assertEquals(px,icons.systemSize());
            for (int i=0;i<count;i++) {
                var app=(NativeBubble)row.getChildAt(i);
                assertEquals(0,app.rebinds);
                assertEquals(g.icon(),app.getScaleX()*px,.01f);
                float left=app.getX()+app.getPivotX()+(10-app.getPivotX())*app.getScaleX();
                assertTrue(left>g.x() && left+g.icon()<g.x()+g.width());
            }
            assertEquals(1,divider.getScaleY(),0);
            if (px==110) {
                row.removeViews(10,4);
                assertTrue(icons.displaced());
            }
        }
        assertEquals(1,row.getChildAt(0).getScaleX(),0);
        icons.restore();
    }

    @Test public void nativeDividersKeepTheirStrokeAndDoNotTakeAnAppSlot() {
        var ctx=RuntimeEnvironment.getApplication();
        var drag=new FrameLayout(ctx);
        var seat=new FrameLayout(ctx);
        var row=new FrameLayout(ctx);
        drag.addView(seat);
        seat.addView(row);
        drag.layout(0,0,3000,2120);
        seat.layout(0,1800,3000,2100);
        row.layout(320,40,2680,250);
        var icons=new DockIcons(row,Bubble.class,DockDevice.TABLET,Divider.class);
        var apps=new Bubble[10];
        for (int i=9;i>=0;i--) {
            apps[i]=new Bubble(ctx);
            row.addView(apps[i]);
            apps[i].layout(i*200,10,i*200+170,190);
        }
        var divider=new Divider(ctx);
        var stroke=new View(ctx);
        divider.addView(stroke);
        row.addView(divider);
        divider.layout(1770,5,1800,205);
        stroke.layout(12,62,17,137);
        divider.setTranslationX(6);
        divider.setTranslationY(-4);
        divider.setAlpha(.6f);
        var other=new Divider(ctx);
        row.addView(other);
        other.layout(170,5,200,205);
        var layout=icons.measure();
        assertEquals(10,layout.count());
        for (int mode:new int[]{1,0}) {
            var config=new DockConfig(Map.of(WIDTH_MODE.key,mode,ICON_SHADOW.key,75));
            var g=DockGeometry.fit(config,3000,2120,2.5f,layout.count(),0,144,layout.adaptive()).offset(0,-1800);
            icons.apply(g,config,2.5f);
            assertFalse(icons.displaced());
            assertEquals(new DockIcons.Dividers(1,9),icons.dividers());
            assertEquals(1,divider.getScaleX(),0);
            assertEquals(1,divider.getScaleY(),0);
            assertEquals(0,divider.getElevation(),0);
            assertEquals(.6f,divider.getAlpha(),.001);
            assertEquals(5,stroke.getWidth());
            assertEquals(75,stroke.getHeight());
            assertEquals(g.first()+8.5f*g.spacing(),row.getLeft()+divider.getX()+15,.01);
            assertEquals(g.first()+.5f*g.spacing(),row.getLeft()+other.getX()+15,.01);
            assertEquals(g.centerY(),row.getTop()+divider.getY()+100,.01);
            divider.setVisibility(View.INVISIBLE);
            assertEquals(-1,icons.departingSlot());
            divider.setVisibility(View.VISIBLE);
            apps[9].visible=false;
            assertEquals(9,icons.departingSlot());
            assertTrue(icons.occupies(apps[9],9));
            var out=new RectF(0,0,144,144);
            icons.returnTarget(apps[9],drag,g,out);
            assertEquals(g.first()+9*g.spacing(),out.centerX(),.01);
            apps[9].visible=true;
        }
        divider.layout(1770,5,1810,205);
        assertTrue(icons.displaced());
        icons.restore();
        assertEquals(DockIcons.Dividers.NONE,icons.dividers());
        assertEquals(6,divider.getTranslationX(),0);
        assertEquals(-4,divider.getTranslationY(),0);
        assertEquals(1,divider.getScaleY(),0);
    }

    @Test public void stockLayoutLeavesTheDividerAtNativeSizeAndRestoresAfterRemoval() {
        var ctx=RuntimeEnvironment.getApplication();
        var row=new FrameLayout(ctx);
        var divider=new Divider(ctx);
        row.addView(divider);
        divider.layout(250,10,278,190);
        divider.setScaleY(.8f);
        divider.setTranslationX(-3);
        var icons=new DockIcons(row,Bubble.class,DockDevice.TABLET,Divider.class);
        var config=new DockConfig(Map.of(ICON_LAYOUT.key,1,SIZE.key,160,ICON_Y.key,50));
        var geometry=DockGeometry.fit(config,600,220,2,2);
        icons.apply(geometry,config,2);
        assertEquals(-3,divider.getTranslationX(),0);
        assertEquals(10,divider.getTranslationY(),0);
        assertEquals(.8f,divider.getScaleY(),0);
        row.removeView(divider);
        assertTrue(icons.displaced());
        icons.apply(geometry,config,2);
        assertEquals(0,divider.getTranslationY(),0);
        assertEquals(.8f,divider.getScaleY(),0);
        icons.restore();
    }

    @Test public void surfaceAnimationMayHideJustTheDrawableOfTheLastIcon() {
        var ctx=RuntimeEnvironment.getApplication();
        var row=new FrameLayout(ctx);
        row.layout(0,0,400,130);
        for (int i=0;i<4;i++) {
            var icon=new Bubble(ctx);
            row.addView(icon);
            icon.layout(i*100,20,i*100+80,110);
        }
        var icons=new DockIcons(row,Bubble.class);
        var g=new DockGeometry(0,0,400,130,54,76,50,65,100);
        icons.apply(g,new DockConfig(Map.of("enabled",true)),1);
        assertEquals(-1,icons.departingSlot());
        Bubble last=(Bubble)row.getChildAt(3);
        last.visible=false;
        assertEquals(3,icons.departingSlot());
        var front=DockCompositor.protectSlot(dev.howard.colorosenhance.glass.GlassMaterial.Occlusion.NONE,
                g,400,icons.departingSlot(),4);
        assertTrue(front.left()<280 && front.right()>388);
        assertEquals(103,front.bottom(),0);
        last.visible=true;
        assertEquals(-1,icons.departingSlot());
    }

    @Test public void returningSurfaceIsOnlyUsedForItsOwnHiddenShortcut() {
        var ctx=RuntimeEnvironment.getApplication();
        var seat=new PressSeat(ctx);
        var row=new FrameLayout(ctx);
        var icon=new Bubble(ctx);
        seat.addView(row);
        row.addView(icon);
        seat.layout(0,0,402,150);
        row.layout(0,0,402,150);
        icon.layout(0,20,80,100);
        var host=new DockHost(seat,row,ctx.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true,COMPOSITOR.key,true)));
        try {
            host.scene(ReflectionHelpers.getField(host,"normal"),false);
            var box=new RectF(155,200,230,275);
            icon.setVisibility(View.INVISIBLE);
            host.iconFrame(new Bubble(ctx),box);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse((boolean)ReflectionHelpers.getField(host,"precise"));
            host.iconFrame(icon,box);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue((boolean)ReflectionHelpers.getField(host,"precise"));
            assertEquals(box,(RectF)ReflectionHelpers.getField(host,"foreground"));
            for(float top:new float[]{212,238,238,226,205,241}) {
                box.offsetTo(155,top);
                host.iconFrame(icon,box);
                seat.getViewTreeObserver().dispatchOnPreDraw();
                assertEquals(box,(RectF)ReflectionHelpers.getField(host,"foreground"));
            }
            icon.setVisibility(View.VISIBLE);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse((boolean)ReflectionHelpers.getField(host,"precise"));
            assertNull(ReflectionHelpers.getField(host,"flightIcon"));
        } finally {host.release();}
    }

    @Test public void launchWaitsAtItsRealOriginOnlyWhileHomeIsStill() {
        var start=new RectF(909,2463,1105,2659);
        var original=new RectF(start);
        var launch=new DockHost.Opening(start);
        start.offset(2,4);
        assertEquals(original,launch.bounds(true));
        assertNull(launch.bounds(false));
        launch.project(original,start);
        assertEquals(start,launch.bounds(true));
        assertEquals(start,launch.bounds(false));
    }

    @Test public void openingRequiresMatchingOriginAndStopsAtReturnOrCancellation() {
        var ctx=RuntimeEnvironment.getApplication();
        var seat=new FrameLayout(ctx);
        var row=new FrameLayout(ctx);
        var icon=new Bubble(ctx);
        seat.addView(row);
        row.addView(icon);
        seat.layout(0,0,402,150);
        row.layout(0,0,402,150);
        icon.layout(0,20,80,100);
        var host=new DockHost(seat,row,ctx.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true,COMPOSITOR.key,true)));
        try {
            host.scene(ReflectionHelpers.getField(host,"normal"),false);
            var start=new RectF(155,200,230,275);
            var frame=new RectF(150,186,235,270);
            var launch=host.launchTarget(icon,start);
            assertNotNull(launch);
            launch.project(frame,frame);
            icon.setVisibility(View.INVISIBLE);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse((boolean)ReflectionHelpers.getField(host,"precise"));
            launch.project(start,frame);
            var expected=new RectF(frame);
            frame.setEmpty();
            launch.project(start,frame);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(expected,(RectF)ReflectionHelpers.getField(host,"foreground"));
            host.iconFrame(icon,start);
            launch.project(start,expected);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(start,(RectF)ReflectionHelpers.getField(host,"foreground"));
            icon.setVisibility(View.VISIBLE);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertNull(ReflectionHelpers.getField(host,"launch"));
            assertFalse((boolean)ReflectionHelpers.getField(host,"precise"));
        } finally {host.release();}
    }

    @Test public void movingIconIsProtectedUntilItsContainerFinishes() {
        var ctx=RuntimeEnvironment.getApplication();
        var group=new FrameLayout(ctx);
        var icon=new View(ctx);
        group.addView(icon);
        icon.layout(0,0,64,72);
        icon.setScaleX(2);
        icon.setScaleY(1.5f);
        var area=new android.graphics.RectF();
        DockHost.foregroundBounds(group,area,new int[2]);
        assertEquals(128,area.width(),0);
        assertEquals(108,area.height(),0);
        group.setVisibility(View.GONE);
        DockHost.foregroundBounds(group,area,new int[2]);
        assertTrue(area.isEmpty());
    }

    @Test public void lockAndUnlockRebindOnlyAfterKeyguardReleasesTheWindow() {
        Context ctx=RuntimeEnvironment.getApplication();
        var seat=new PressSeat(ctx);
        var row=new FrameLayout(ctx);
        seat.addView(row);
        row.addView(new Bubble(ctx));
        seat.layout(0,0,402,150);
        var host=new DockHost(seat,row,ctx.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true)));
        host.scene(ReflectionHelpers.getField(host,"normal"),false);
        var lock=org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.KeyguardManager.class));
        var power=org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.os.PowerManager.class));
        DockCompositor compositor=ReflectionHelpers.getField(host,"compositor");
        android.content.BroadcastReceiver events=ReflectionHelpers.getField(host,"screenOff");
        try {
            power.setIsInteractive(true);
            lock.setKeyguardLocked(true);
            events.onReceive(ctx,new android.content.Intent(android.content.Intent.ACTION_SCREEN_OFF));
            ReflectionHelpers.setField(compositor,"failure","old-surface");
            host.unlock(null);
            events.onReceive(ctx,new android.content.Intent(android.content.Intent.ACTION_USER_PRESENT));
            assertTrue((boolean)ReflectionHelpers.getField(host,"sleeping"));
            assertEquals("old-surface",compositor.status());
            lock.setKeyguardLocked(false);
            lock.setIsDeviceLocked(false);
            events.onReceive(ctx,new android.content.Intent(android.content.Intent.ACTION_USER_PRESENT));
            assertFalse((boolean)ReflectionHelpers.getField(host,"sleeping"));
            assertEquals("off",compositor.status());
            assertFalse(host.movesIcons());
        } finally {lock.setKeyguardLocked(false);host.release();}
    }

    @Test public void repeatedLayoutAndRemovalRestoreOnlyValuesOwnedByDock() {
        Context ctx=RuntimeEnvironment.getApplication();
        FrameLayout row=new FrameLayout(ctx);
        Bubble bubble=new Bubble(ctx);
        row.addView(bubble);
        bubble.layout(0,0,80,90);
        bubble.setTranslationX(6);
        bubble.setScaleX(.9f);
        var icons=new DockIcons(row,Bubble.class);
        var config=new DockConfig(Map.of(ICON_CLIP.key,true,ICON_SHADOW.key,30));
        var g=DockGeometry.fit(config,402,150,1,1);
        for(int i=0;i<3;i++) icons.apply(g,config,1);
        assertEquals(0,bubble.mTextAlpha,0);
        assertTrue(bubble.getClipToOutline());
        assertEquals(3,bubble.getElevation(),.01);
        assertEquals(201,bubble.getTranslationX()+bubble.getPivotX()
                +(40-bubble.getPivotX())*bubble.getScaleX(),.01);
        assertFalse(row.getClipChildren());
        bubble.setTranslationY(83); // Launcher owns this axis again.
        row.removeView(bubble);
        icons.apply(g,config,1);
        assertEquals(.7f,bubble.mTextAlpha,0);
        assertEquals(6,bubble.getTranslationX(),0);
        assertEquals(83,bubble.getTranslationY(),0);
        assertEquals(.9f,bubble.getScaleX(),0);
        assertEquals(0,bubble.getElevation(),0);
        assertFalse(bubble.getClipToOutline());
        icons.restore();
        assertTrue(row.getClipChildren());
    }

    @Test public void unsupportedBoundsAndDisableReleaseNativeLayout() {
        Context context=RuntimeEnvironment.getApplication();
        FrameLayout seat=new FrameLayout(context),row=new FrameLayout(context);
        seat.addView(row);
        View icon=new View(context);
        row.addView(icon);
        seat.layout(0,0,402,150);
        row.layout(0,0,402,150);
        icon.layout(10,10,64,64);
        DockHost host=new DockHost(seat,row,context.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true)));
        assertTrue(host.active());
        assertNotEquals(0,icon.getTranslationX(),0);
        seat.layout(0,0,80,740);
        host.layout();
        assertFalse(host.active());
        assertEquals(0,icon.getTranslationX(),0);
        assertTrue(row.getClipChildren());
        seat.layout(0,0,402,150);
        host.layout();
        assertTrue(host.active());
        host.bind(new DockConfig(Map.of()));
        assertFalse(host.active());
        assertTrue(row.getClipChildren());
        assertEquals(1,icon.getScaleX(),0);
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void overviewHidesIconsAndPlateEvenWithUnlockSyncOffAndRestoresOnCancellation() {
        var context=RuntimeEnvironment.getApplication();
        var seat=new FrameLayout(context);
        var row=new FrameLayout(context);
        seat.addView(row);
        row.addView(new View(context));
        seat.layout(0,0,402,150);
        var host=new DockHost(seat,row,context.getClassLoader());
        var config=new DockConfig(Map.of("enabled",true,SYNC.key,false,RECENTS_IN.key,0,RECENTS_OUT.key,0));
        assertFalse(config.on(RECENTS));
        assertFalse(RECENTS_IN.visible(Map.of(RECENTS.key,true)));
        host.bind(config);
        DockTransitions motion=ReflectionHelpers.getField(host,"motion");
        Object home=ReflectionHelpers.getField(host,"normal");
        for (String state:new String[]{"overview","modal","split","quickSwitch"}) {
            host.scene(home,false);
            host.scene(ReflectionHelpers.getField(host,state),true);
            assertTrue(host.movesIcons());
            assertEquals(0,motion.frame().alpha(),0);
            var bitmap=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
            var canvas=new Canvas(bitmap);
            int save=canvas.save();
            host.transformIcons(canvas);
            assertTrue(canvas.getClipBounds().isEmpty());
            canvas.drawColor(android.graphics.Color.RED);
            assertEquals(0,bitmap.getPixel(200,75));
            canvas.restoreToCount(save);
            canvas.drawColor(android.graphics.Color.GREEN);
            assertEquals(android.graphics.Color.GREEN,bitmap.getPixel(200,75));
            host.scene(home,false);
            assertFalse(host.movesIcons());
            assertSame(DockMotion.Frame.IDLE,motion.frame());
            assertEquals(1,motion.opacity(),0);
        }
        host.bind(new DockConfig(Map.of("enabled",true,RECENTS.key,true)));
        host.scene(ReflectionHelpers.getField(host,"overview"),true);
        assertFalse(host.movesIcons());
        assertEquals(1,motion.opacity(),0);
        host.release();
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void gestureCanHideTheRegionBeforeLauncherChangesState() throws Exception {
        var context=RuntimeEnvironment.getApplication();
        var seat=new FrameLayout(context) {
            @Override public boolean hasWindowFocus() {return true;}
            @Override public boolean isShown() {return true;}
            @Override public int getWindowVisibility() {return VISIBLE;}
        };
        var row=new FrameLayout(context);
        seat.addView(row);
        row.addView(new View(context));
        seat.layout(0,0,402,150);
        var host=new DockHost(seat,row,context.getClassLoader());
        host.bind(new DockConfig(Map.of("enabled",true,LIVE.key,false)));
        host.scene(ReflectionHelpers.getField(host,"normal"),false);
        var owner=new DockBackdropTest.Owner();
        DockGlass glass=ReflectionHelpers.getField(host,"glass");
        DockBackdrop blur=ReflectionHelpers.getField(glass,"backdrop");
        ReflectionHelpers.setField(blur,"region",DockBackdrop.Region.create(owner));
        ReflectionHelpers.setField(blur,"available",true);
        var node=new RenderNode("gesture");
        var canvas=node.beginRecording(402,150);
        try {
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(host.paint(canvas,null));
            assertTrue(owner.surface.isVisible());
            seat.setScaleX(.92f);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse(owner.surface.isVisible());
            seat.setScaleX(1);
            row.setAlpha(.35f);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(host.paint(canvas,null));
            assertFalse(owner.surface.isVisible());
            assertEquals(.35f,(float)ReflectionHelpers.getField(host,"material"),.001f);
            assertEquals(.35f,(float)ReflectionHelpers.getField(host,"rowVisibility"),.001f);
            row.setAlpha(1);
            seat.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(host.paint(canvas,null));
            assertTrue(owner.surface.isVisible());
            host.scene(ReflectionHelpers.getField(host,"overview"),true);
            assertFalse(owner.surface.isVisible());
        } finally {node.endRecording();host.release();}
    }

    private static Bitmap wallpaper;
    public static Bitmap cachedPaper() {return wallpaper;}

    @Test @Config(qualifiers="sw711dp-w784dp-h711dp-notlong-land-mdpi")
    public void foldLandscapeSwitchesScreensWithoutRecreatingTheDock() {
        try (var controller=Robolectric.buildActivity(Activity.class).setup()) {
            var ctx=controller.get();
            var seat=new PressSeat(ctx);
            var row=new FrameLayout(ctx);
            seat.addView(row);
            for (int i=0;i<8;i++) row.addView(new Bubble(ctx));
            ctx.setContentView(seat,new FrameLayout.LayoutParams(-1,120,android.view.Gravity.BOTTOM));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            var root=seat.getRootView();
            var host=new DockHost(seat,row,ctx.getClassLoader(),new DockDepthLayer(DockDevice.FOLD));
            try {
                // No recent apps or dividers. A panel change may precede the configuration callback.
                host.bind(new DockConfig(Map.of("enabled",true,LAND.key,false)));
                for (boolean inner:new boolean[]{true,false,true,false}) {
                    int w=inner?784:910, h=inner?711:402;
                    root.layout(0,0,w,h);
                    seat.layout(0,h-120,w,h);
                    row.layout(0,0,w,120);
                    for(int i=0;i<8;i++) row.getChildAt(i).layout(90*i,0,90*i+80,80);
                    seat.getViewTreeObserver().dispatchOnPreDraw();
                    assertEquals(inner,host.active());
                    assertEquals(inner?DockDevice.TABLET:DockDevice.PHONE,DockDevice.FOLD.profile(seat));
                    if (inner) {
                        DockIcons icons=ReflectionHelpers.getField(host,"icons");
                        assertTrue(icons.measure().adaptive());
                        DockLiveWallpaper live=ReflectionHelpers.getField(host,"live");
                        ReflectionHelpers.setField(live,"status",DockLiveWallpaper.Status.STATIC);
                    } else {
                        DockLiveWallpaper live=ReflectionHelpers.getField(host,"live");
                        assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                        assertEquals(h-120,seat.getTop());
                    }
                }
                host.bind(new DockConfig(Map.of("enabled",true,LAND.key,true,INNER_LAND.key,false)));
                assertTrue(host.active());
                root.layout(0,0,784,711);
                seat.layout(0,591,784,711);
                row.layout(0,0,784,120);
                host.layout();
                assertFalse(host.active());
            } finally {host.release();}
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers="sw905dp-w1280dp-h905dp-notlong-land-mdpi")
    public void wideTabletAndInnerFoldUseStaticTextureWhilePhoneKeepsTheOriginalPolicy() throws Exception {
        try (var controller=Robolectric.buildActivity(Activity.class).setup()) {
            var ctx=controller.get();
            var seat=new PressSeat(ctx) {
                @Override public boolean isHardwareAccelerated() {return true;}
                @Override public boolean hasWindowFocus() {return true;}
            };
            var row=new FrameLayout(ctx);
            seat.addView(row);
            for (int i=0;i<10;i++) row.addView(new View(ctx),new FrameLayout.LayoutParams(60,60));
            ctx.setContentView(seat,new FrameLayout.LayoutParams(-1,140,android.view.Gravity.BOTTOM));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            var root=seat.getRootView();
            int w=root.getWidth(),h=root.getHeight();
            assertTrue(w>h);
            seat.layout(0,h-140,w,h);
            row.layout(0,0,w,140);
            for (int i=0;i<10;i++) row.getChildAt(i).layout(i*75,40,i*75+60,100);
            var node=new RenderNode("landscape");
            var canvas=node.beginRecording(w,140);
            wallpaper=Bitmap.createBitmap(w/2,h/2,Bitmap.Config.ARGB_8888);
            try {
                for (var device:DockDevice.values()) {
                    var host=new DockHost(seat,row,ctx.getClassLoader(),new DockDepthLayer(device));
                    try {
                        ReflectionHelpers.setField(host,"wallpaper",DockViewTest.class.getMethod("cachedPaper"));
                        host.bind(new DockConfig(Map.of("enabled",true,LAND.key,true)));
                        assertTrue(host.active());
                        host.scene(ReflectionHelpers.getField(host,"normal"),false);
                        DockGlass glass=ReflectionHelpers.getField(host,"glass");
                        DockBackdrop backdrop=ReflectionHelpers.getField(glass,"backdrop");
                        ReflectionHelpers.setField(backdrop,"available",true);
                        DockLiveWallpaper live=ReflectionHelpers.getField(host,"live");
                        assertTrue(host.paint(canvas,null));
                        if (device==DockDevice.TABLET || device==DockDevice.FOLD) {
                            assertEquals(DockLiveWallpaper.Status.CHECKING,live.status());
                            ReflectionHelpers.setField(live,"status",DockLiveWallpaper.Status.STATIC);
                            assertTrue(host.paint(canvas,null));
                            assertEquals(DockGlass.Source.WALLPAPER,ReflectionHelpers.getField(host,"source"));
                            DockGeometry g=ReflectionHelpers.getField(host,"geometry");
                            assertEquals(DockGeometry.fit(new DockConfig(Map.of()),w,h,1,10).width(),g.width(),.01);
                            host.layout();
                            assertEquals(DockLiveWallpaper.Status.STATIC,live.status());
                            // A half-turn changes only the rotation, not the measured window.
                            ReflectionHelpers.setField(host,"windowRotation",(seat.getDisplay().getRotation()+2)%4);
                            seat.getViewTreeObserver().dispatchOnPreDraw();
                            assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                            assertTrue(host.paint(canvas,null));
                            assertEquals(DockLiveWallpaper.Status.CHECKING,live.status());
                        } else {
                            assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                            assertNotEquals(DockGlass.Source.WALLPAPER,ReflectionHelpers.getField(host,"source"));
                        }
                        host.bind(new DockConfig(Map.of("enabled",true,LAND.key,device==DockDevice.FOLD,INNER_LAND.key,false)));
                        assertFalse(host.active());
                        assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                        assertEquals(h-140,seat.getTop());
                        seat.layout(0,0,120,h);
                        host.bind(new DockConfig(Map.of("enabled",true,LAND.key,true)));
                        assertFalse(host.active());
                        seat.layout(0,h-140,w,h);
                    } finally {host.release();}
                }
            } finally {node.endRecording();wallpaper=null;}
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void samplingRequiresFocusedAndSettledHomeIncludingGestureReversals() {
        try (var controller=Robolectric.buildActivity(Activity.class).setup()) {
            var activity=controller.get();
            var seat=new FrameLayout(activity) {
                int window=View.INVISIBLE;
                @Override public int getWindowVisibility() {return window;}
                boolean focused;
                @Override public boolean hasWindowFocus() {return focused;}
                @Override public boolean isHardwareAccelerated() {return true;}
            };
            activity.setContentView(seat,new FrameLayout.LayoutParams(402,150));
            var row=new FrameLayout(activity);
            seat.addView(row);
            row.addView(new View(activity));
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            seat.layout(0,0,402,150);
            var host=new DockHost(seat,row,activity.getClassLoader());
            host.bind(new DockConfig(Map.of("enabled",true,HOLD.key,false)));
            try {
                Object normal=ReflectionHelpers.getField(host,"normal");
                host.scene(normal,false);
                DockLiveWallpaper live=ReflectionHelpers.getField(host,"live");
                assertTrue("active",host.active());
                assertTrue("screen off listener",live.screenOffRegistered);
                assertTrue("attached",seat.isAttachedToWindow());
                assertTrue("shown",seat.getRootView().isShown());
                assertEquals("rotation",0,seat.getDisplay().getRotation());
                DockGlass glass=ReflectionHelpers.getField(host,"glass");
                DockBackdrop blur=ReflectionHelpers.getField(glass,"backdrop");
                ReflectionHelpers.setField(blur,"available",true);
                var node=new RenderNode("home");
                var canvas=node.beginRecording(402,150);
                try {
                    android.view.ViewTreeObserver.OnWindowVisibilityChangeListener visibility=
                            ReflectionHelpers.getField(host,"visibility");
                    seat.window=View.VISIBLE;
                    visibility.onWindowVisibilityChanged(View.VISIBLE);
                    Runnable draw=()->{
                        seat.getViewTreeObserver().dispatchOnPreDraw();
                        assertTrue(host.paint(canvas,null));
                    };
                    draw.run();
                    assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                    assertEquals(DockGlass.Source.TRANSITION,ReflectionHelpers.getField(host,"source"));
                    seat.focused=true;
                    row.setAlpha(.4f);
                    draw.run();
                    assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                    row.setAlpha(1);
                    draw.run();
                    assertEquals(DockLiveWallpaper.Status.CHECKING,live.status());
                    seat.setScaleY(.98f);
                    seat.getViewTreeObserver().dispatchOnPreDraw();
                    assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                    seat.setScaleY(1);
                    draw.run();
                    assertEquals(DockLiveWallpaper.Status.CHECKING,live.status());
                    host.scene(ReflectionHelpers.getField(host,"overview"),false);
                    assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                    seat.focused=false;
                    host.scene(normal,false);
                    draw.run();
                    assertEquals(DockLiveWallpaper.Status.OFF,live.status());
                    assertTrue(live.area.isEmpty());
                } finally {node.endRecording();}
            } finally { host.release(); }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void portraitAnchorsToWindowAndRestoresTouchTargetsAndClipping() {
        var context=RuntimeEnvironment.getApplication();
        var root=new FrameLayout(context);
        var seat=new FrameLayout(context);
        var row=new FrameLayout(context);
        var icon=new View(context);
        int[] touches={0};
        icon.setOnTouchListener((v,event)->{
            if (event.getAction()==android.view.MotionEvent.ACTION_DOWN) touches[0]++;
            return true;
        });
        root.addView(seat);
        seat.addView(row);
        row.addView(icon);
        root.layout(0,0,402,874);
        seat.layout(0,762,402,848);
        row.layout(8,8,394,78);
        icon.layout(4,4,66,66);
        var host=new DockHost(seat,row,context.getClassLoader());
        seat.setTranslationY(11);
        host.bind(new DockConfig(Map.of("enabled",true,LOCAL_SAMPLE.key,true)));
        try {
            for (int i=0;i<4;i++) {
                if (i==2) {
                    seat.layout(0,762,402,848);
                    row.layout(8,8,394,78);
                    icon.layout(4,4,66,66);
                }
                host.layout();
                DockGeometry g=ReflectionHelpers.getField(host,"geometry");
                assertEquals(874-34*402f/927,seat.getTop()+g.y()+g.height(),.01f);
                assertEquals(11,seat.getTranslationY(),0);
                assertEquals(g.centerY(),row.getTop()+row.getHeight()*.5f,.51f);
                float[] center={icon.getWidth()/2f,icon.getHeight()/2f};
                icon.getMatrix().mapPoints(center);
                assertEquals(g.centerY(),row.getTop()+icon.getTop()+center[1],.01f);
                assertEquals(g.first(),row.getLeft()+icon.getLeft()+center[0],.01f);
                for(int action:new int[]{0,1}) {
                    var event=android.view.MotionEvent.obtain(1,1+action,action,g.first(),
                            seat.getTop()+seat.getTranslationY()+g.centerY(),0);
                    try { assertTrue(root.dispatchTouchEvent(event)); }
                    finally { event.recycle(); }
                }
                assertEquals(i+1,touches[0]);
                assertFalse(root.getClipChildren());
                assertFalse(seat.getClipChildren());
                DockLiveWallpaper live=ReflectionHelpers.getField(host,"live");
                assertTrue(live.sampleTop>0 && live.sampleTop<seat.getTop());
            }
            host.bind(new DockConfig(Map.of("enabled",true,Y.key,-1130)));
            DockGeometry moved=ReflectionHelpers.getField(host,"geometry");
            assertEquals(874-34*402f/927-113,seat.getTop()+moved.y()+moved.height(),.01f);
        } finally {host.release();}
        assertEquals(762,seat.getTop());
        assertTrue(root.getClipChildren());
        assertTrue(seat.getClipChildren());
        assertTrue(row.getClipChildren());
        assertEquals(0,icon.getTranslationY(),.001);
    }

    @Test public void reversingRecentsStartsAtCurrentPoseAndFinishesAtRest() {
        View seat=new View(RuntimeEnvironment.getApplication());
        seat.layout(0,0,402,150);
        var motion=new DockTransitions(seat);
        motion.configure(new DockConfig(Map.of("enabled",true,CURVE.key,3)));
        motion.recents(true,true);
        ValueAnimator entry=ReflectionHelpers.getField(motion,"switcher");
        entry.setCurrentFraction(.5f);
        var pose=motion.frame();
        assertEquals(.5f,pose.alpha(),.001);
        assertTrue(pose.dy()>0 && pose.scale()<1);
        motion.recents(false,true);
        assertEquals(pose,motion.frame());
        ValueAnimator back=ReflectionHelpers.getField(motion,"switcher");
        assertEquals(RECENTS_OUT.initial/2,back.getDuration());
        back.end();
        assertSame(DockMotion.Frame.IDLE,motion.frame());
        motion.recents(true,false);
        assertTrue(motion.switching());
        motion.reset();
        assertFalse(motion.switching());
    }

    @Test public void nativeUnlockHasOnePoseAndNoSecondClockEvenOnDuplicateNotification() {
        try (var controller=Robolectric.buildActivity(Activity.class).setup()) {
            var activity=controller.get();
            View seat=new View(activity);
            activity.setContentView(seat);
            seat.layout(0,0,402,150);
            seat.setTranslationY(180);
            var motion=new DockTransitions(seat);
            motion.configure(new DockConfig(Map.of("enabled",true)));
            ValueAnimator nativeAnimation=ValueAnimator.ofFloat(0,1).setDuration(850);
            nativeAnimation.start();
            motion.unlock(nativeAnimation);
            motion.unlock(nativeAnimation);
            assertTrue(motion.unlocking());
            assertEquals(1,nativeAnimation.getListeners().size());
            assertSame(DockMotion.Frame.IDLE,motion.frame());
            assertNull(ReflectionHelpers.getField(motion,"motion"));
            nativeAnimation.end();
            assertTrue(motion.unlocking());
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                    .idleFor(java.time.Duration.ofMillis(60));
            assertFalse(motion.unlocking());
            assertSame(DockMotion.Frame.IDLE,motion.frame());
        }
    }

    @Test public void interruptionRemovesOwnListenerAndNeverCancelsPlatformAnimator() {
        try (var controller=Robolectric.buildActivity(Activity.class).setup()) {
            var activity=controller.get();
            View seat=new View(activity);
            activity.setContentView(seat);
            seat.layout(0,0,402,150);
            var motion=new DockTransitions(seat);
            motion.configure(new DockConfig(Map.of("enabled",true,GESTURE.key,false,LOCK.key,2)));
            ValueAnimator nativeAnimation=ValueAnimator.ofFloat(0,1).setDuration(600);
            nativeAnimation.start();
            motion.unlock(nativeAnimation);
            assertTrue(motion.frame().dy()>0);
            nativeAnimation.cancel();
            assertSame(DockMotion.Frame.IDLE,motion.frame());
            nativeAnimation.start();
            motion.unlock(nativeAnimation);
            motion.sleep();
            motion.wakeIfSkipped();
            assertSame(DockMotion.Frame.IDLE,motion.frame());
            motion.reset();
            assertTrue(nativeAnimation.isStarted());
            assertTrue(nativeAnimation.getListeners()==null || nativeAnimation.getListeners().isEmpty());
            nativeAnimation.cancel();
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void nativeRendererCompilesGlassAndBindsAllUniforms() {
        var glass=new DockGlass();
        var config=new DockConfig(Map.of("enabled",true));
        glass.configure(config,1,false,0);
        var g=DockGeometry.fit(config,402,150,1,4);
        var node=new RenderNode("Dock");
        var paper=Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888);
        var canvas=node.beginRecording(402,150);
        try {
            assertEquals(DockGlass.Source.WALLPAPER,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                    null,paper,0,0,402,150));
            assertFalse(glass.details(DockGlass.Source.WALLPAPER),glass.degraded(DockGlass.Source.WALLPAPER));
        } finally {
            node.endRecording();
            glass.release();
        }
    }

    @Test public void unavailableWallpaperFallsBackWithoutAlteringStockDrawable() {
        var glass=new DockGlass();
        var config=new DockConfig(Map.of("enabled",true));
        glass.configure(config,1,false,0);
        var g=DockGeometry.fit(config,402,150,1,4);
        var bg=new ColorDrawable(0xff334466);
        bg.setBounds(10,10,90,90);
        bg.setAlpha(160);
        var canvas=new Canvas(Bitmap.createBitmap(402,150,Bitmap.Config.ARGB_8888));
        int count=canvas.getSaveCount();
        assertEquals(DockGlass.Source.NATIVE,glass.draw(canvas,g,g.width(),.5f,DockMotion.Frame.IDLE,
                bg,null,0,0,402,150));
        assertEquals(160,bg.getAlpha());
        assertEquals(new Rect(10,10,90,90),bg.getBounds());
        assertEquals(DockGlass.Source.LIGHT,glass.draw(canvas,g,g.width(),1,DockMotion.Frame.IDLE,
                null,null,0,0,402,150));
        assertEquals(count,canvas.getSaveCount());
        var preview=new DockPreview(RuntimeEnvironment.getApplication());
        preview.layout(0,0,402,150);
        preview.bind(Map.of(LOCK.key,2,UNLOCK.key,3));
        preview.performClick();
        preview.draw(canvas);
        preview.bind(Map.of(PRESET.key,3));
        preview.draw(canvas);
        assertEquals(count,canvas.getSaveCount());
    }
}
