package dev.howard.colorosenhance.dock;

import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Rect;
import android.view.SurfaceControl;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=Application.class, shadows={DockDepthLayerTest.Handle.class,
        DockDepthLayerTest.Builder.class,DockDepthLayerTest.Transaction.class})
public class DockDepthLayerTest {
    @Implements(SurfaceControl.class)
    public static class Handle {
        boolean released,shown,failDetach,detached;
        int z,releases;
        Rect crop;
        @Implementation protected boolean isValid() { return !released; }
        @Implementation protected void release() { releases++; released=true; }
        @Implementation protected boolean isSameSurface(SurfaceControl other) { return false; }
    }

    @Implements(SurfaceControl.Builder.class)
    public static class Builder {
        @Implementation protected SurfaceControl build() { return surface(); }
    }

    @Implements(SurfaceControl.Transaction.class)
    public static class Transaction {
        @org.robolectric.annotation.RealObject SurfaceControl.Transaction self;
        boolean applied;
        Handle detaching;
        @Implementation protected void __constructor__() {}
        @Implementation protected SurfaceControl.Transaction setLayer(SurfaceControl sc,int z) {
            handle(sc).z=z; return self;
        }
        @Implementation protected SurfaceControl.Transaction setCrop(SurfaceControl sc,Rect crop) {
            handle(sc).crop=crop; return self;
        }
        @Implementation protected SurfaceControl.Transaction setVisibility(SurfaceControl sc,boolean visible) {
            handle(sc).shown=visible; return self;
        }
        @Implementation protected SurfaceControl.Transaction setPosition(SurfaceControl sc,float x,float y) { return self; }
        @Implementation protected SurfaceControl.Transaction reparent(SurfaceControl sc,SurfaceControl parent) {
            if (parent==null) detaching=handle(sc);
            return self;
        }
        @Implementation protected void apply() {
            if (detaching!=null) {
                if (detaching.failDetach) throw new IllegalStateException();
                detaching.detached=true;
            }
            applied=true;
        }
        @Implementation protected void close() {}
    }

    private static SurfaceControl surface() { return Shadow.newInstanceOf(SurfaceControl.class); }
    private static Handle handle(SurfaceControl sc) { return Shadow.extract(sc); }
    private static View window() {
        View v=new View(RuntimeEnvironment.getApplication());
        v.layout(0,0,1080,2400);
        return v;
    }

    static class Supported {
        boolean setBlur(float blur,boolean animate) { return false; }
        static void setBackgroundBlurRadius(SurfaceControl.Transaction tx,SurfaceControl sc,int r,Object p) {}
    }
    static class Wrong {
        static boolean setBlur(float blur,boolean animate) { return true; }
        void setBackgroundBlurRadius(SurfaceControl.Transaction tx,SurfaceControl sc,int r,Object p) {}
    }

    @Test public void capabilityRequiresBothExactSignatures() throws Exception {
        assertNotNull(DockDepthLayer.Methods.resolve(Supported.class,Supported.class,Object.class));
        assertThrows(NoSuchMethodException.class,()->DockDepthLayer.Methods.resolve(Wrong.class,Supported.class,Object.class));
        assertThrows(NoSuchMethodException.class,()->DockDepthLayer.Methods.resolve(Supported.class,Wrong.class,Object.class));
        assertThrows(NoSuchMethodException.class,()->DockDepthLayer.Methods.resolve(Supported.class,Supported.class,String.class));
    }

    static class BackStart {
        void o(Object[] targets,Runnable finish,long time) {}
        static boolean isUniRenderOpen() { return true; }
    }
    static class WrongBack {
        static void o(Object[] targets,Runnable finish,long time) {}
        boolean isUniRenderOpen() { return true; }
    }
    static class Effects {
        static boolean isUniRenderOpen() { return true; }
    }

    @Test public void separateWallpaperRequiresVerifiedBackContract() throws Exception {
        assertTrue(DockDepthLayer.BackMethods.supported("com.android.launcher",170060003));
        assertFalse(DockDepthLayer.BackMethods.supported("com.android.launcher",170050004));
        assertFalse(DockDepthLayer.BackMethods.supported("com.android.systemui",170060003));
        assertThrows(NoSuchMethodException.class,()->DockDepthLayer.BackMethods.resolve(
                WrongBack.class,Object[].class,Runnable.class,Effects.class));
        assertThrows(NoSuchMethodException.class,()->DockDepthLayer.BackMethods.resolve(
                BackStart.class,Object[].class,Runnable.class,WrongBack.class));
        assertThrows(NoSuchMethodException.class,()->DockDepthLayer.BackMethods.resolve(
                BackStart.class,Object[].class,Object.class,Effects.class));
    }

    @Test public void nestedRenderQueriesCannotChangeTheirModeDuringBackSetup() throws Exception {
        var methods=DockDepthLayer.BackMethods.resolve(BackStart.class,Object[].class,Runnable.class,Effects.class);
        var start=new StackTraceElement(BackStart.class.getName(),"o",null,1);
        var other=new StackTraceElement(BackStart.class.getName(),"cancel",null,1);
        var uni=new StackTraceElement(Effects.class.getName(),"isUniRenderOpen",null,1);
        var nested=new StackTraceElement("com.android.launcher3.views.WorkSpaceScrimView","setIconBlurInner",null,1);
        var vendor=new StackTraceElement("com.oplus.view.Blur","apply",null,1);
        assertTrue(methods.direct(new StackTraceElement[]{uni,start}));
        assertFalse(methods.direct(new StackTraceElement[]{uni,nested,start}));
        assertFalse(methods.direct(new StackTraceElement[]{vendor,start}));
        assertFalse(methods.direct(new StackTraceElement[]{other,start}));
        assertFalse(methods.direct(new StackTraceElement[]{uni}));
    }

    @Test public void onlyCurrentRootRoutesAndCallerOwnsTransaction() {
        var layer=new DockDepthLayer();
        View seat=window(),other=window();
        SurfaceControl root=surface();
        assertFalse(layer.prepare(seat,root,true));
        layer.installed();
        assertFalse(layer.prepare(seat,root,false));
        assertTrue(layer.prepare(seat,root,true));
        assertEquals("armed",layer.status(seat));
        try (var tx=new SurfaceControl.Transaction()) {
            assertNull(layer.target(tx,surface(),120));
            assertNull(layer.target(tx,root,-1));
            var child=layer.target(tx,root,180);
            assertNotNull(child);
            assertNotSame(root,child);
            layer.routed();
            assertEquals("split",layer.status(seat));
            assertEquals(-2,handle(child).z);
            assertEquals(new Rect(0,0,1080,2400),handle(child).crop);
            assertTrue(handle(child).shown);
            assertTrue(layer.prepare(seat,root,false));
            assertFalse(layer.prepare(other,surface(),true));
            layer.release(other);
            assertSame(child,layer.target(tx,root,0));
            assertFalse(handle(child).shown);
            assertFalse(((Transaction)Shadow.extract(tx)).applied);
            layer.release(seat);
            assertFalse(child.isValid());
            assertTrue(root.isValid());
            assertNull(layer.target(tx,root,180));
        }
    }

    @Test public void unlockedTrackingArmsBeforeFocusAndPreservesTheSameBackgroundAtRest() {
        var layer=new DockDepthLayer();
        layer.installed();
        var seat=new View(RuntimeEnvironment.getApplication()) {
            boolean focused;
            @Override public boolean hasWindowFocus() { return focused; }
        };
        seat.layout(0,0,1080,2400);
        var compositor=new DockCompositor(seat,layer);
        SurfaceControl root=surface();
        assertFalse(compositor.prepareDepth(root,true,false));
        assertFalse(compositor.prepareDepth(root,false,true));
        assertTrue(compositor.prepareDepth(root,true,true));
        assertEquals("armed",compositor.depthStatus());
        try (var tx=new SurfaceControl.Transaction()) {
            var background=layer.target(tx,root,80);
            assertNotNull(background);
            assertEquals(-2,handle(background).z);
            layer.routed();
            seat.focused=true;
            assertTrue(compositor.prepareDepth(root,false,true));
            assertSame(background,layer.target(tx,root,0));
            assertTrue(compositor.prepareDepth(root,true,false));
            assertSame(background,layer.target(tx,root,0));
            assertEquals("split",compositor.depthStatus());
            compositor.release();
            assertFalse(background.isValid());
            assertFalse(compositor.split());
        }
    }

    @Test public void unlockCannotInheritBlurOrAnAttachmentFromThePreviousWindow() {
        var layer=new DockDepthLayer();
        var compositor=new DockCompositor(window(),layer);
        SurfaceControl old=surface(), next=surface();
        assertFalse(compositor.prepareDepth(old,true,true));
        layer.installed();
        assertTrue(compositor.prepareDepth(old,true,true));
        try (var tx=new SurfaceControl.Transaction()) {
            var detached=layer.target(tx,old,120);
            assertFalse(compositor.prepareDepth(next,false,true));
            assertFalse(detached.isValid());
            assertNull(layer.target(tx,next,10));
            assertTrue(compositor.prepareDepth(next,true,true));
            assertNull(layer.target(tx,old,10));
            assertNotNull(layer.target(tx,next,10));
        } finally { compositor.release(); }
    }

    @Test public void resizeAndNewParentNeverInheritAnActiveBlur() {
        var layer=new DockDepthLayer();
        layer.installed();
        View seat=window();
        SurfaceControl root=surface(),next=surface();
        try (var tx=new SurfaceControl.Transaction()) {
            assertTrue(layer.prepare(seat,root,true));
            var child=layer.target(tx,root,60);
            assertFalse(layer.prepare(seat,next,false));
            assertFalse(child.isValid());
            assertTrue(layer.prepare(seat,next,true));
            assertNull(layer.target(tx,root,40));
            var replacement=layer.target(tx,next,50);
            seat.layout(0,0,2400,1080);
            assertFalse(layer.prepare(seat,next,true));
            assertFalse(replacement.isValid());
            assertFalse(layer.active());
        }
    }

    @Test @Config(qualifiers="sw711dp-w784dp-h711dp-notlong-land-mdpi")
    public void foldReleasesLandscapeLayerOnTheCoverAndRebuildsOnTheInnerScreen() {
        var layer=new DockDepthLayer(DockDevice.FOLD);
        layer.installed();
        var ctx=RuntimeEnvironment.getApplication();
        var display=ctx.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0);
        var seat=new View(ctx) {
            @Override public android.view.Display getDisplay() {return display;}
        };
        SurfaceControl parent=surface();
        try (var tx=new SurfaceControl.Transaction()) {
            seat.layout(0,0,784,711);
            assertTrue(layer.prepare(seat,parent,true));
            var inner=layer.target(tx,parent,1);
            assertEquals(new Rect(0,0,784,711),handle(inner).crop);
            seat.layout(0,0,910,402);
            assertFalse(layer.prepare(seat,parent,true));
            assertFalse(inner.isValid());
            assertNull(layer.target(tx,parent,1));
            seat.layout(0,0,784,711);
            assertTrue(layer.prepare(seat,parent,true));
            assertNotSame(inner,layer.target(tx,parent,1));
        } finally {layer.release(seat);}
    }

    @Test public void tabletRebuildsTheBackgroundWithWindowCoordinatesAcrossRotation() {
        var layer=new DockDepthLayer(DockDevice.TABLET);
        layer.installed();
        View seat=window();
        SurfaceControl root=surface();
        try (var tx=new SurfaceControl.Transaction()) {
            assertTrue(layer.prepare(seat,root,true));
            SurfaceControl vertical=layer.target(tx,root,1);
            seat.layout(0,0,2400,1080);
            assertFalse(layer.prepare(seat,root,false));
            assertFalse(vertical.isValid());
            assertTrue(layer.prepare(seat,root,true));
            SurfaceControl horizontal=layer.target(tx,root,1);
            assertEquals(new Rect(0,0,2400,1080),handle(horizontal).crop);
            assertEquals(-2,handle(horizontal).z);
            assertTrue(layer.prepare(seat,root,false));
            assertSame(horizontal,layer.target(tx,root,0));
            seat.layout(0,0,1080,2400);
            assertTrue(layer.prepare(seat,root,true));
            assertFalse(horizontal.isValid());
            assertEquals(new Rect(0,0,1080,2400),handle(layer.target(tx,root,1)).crop);
        } finally {layer.release(seat);}
    }

    @Test public void detachFailureStillDropsOnlyTheOldHandleExactlyOnce() {
        var layer=new DockDepthLayer();
        layer.installed();
        View seat=window();
        SurfaceControl root=surface();
        try (var tx=new SurfaceControl.Transaction()) {
            for (boolean fail:new boolean[]{true,false}) {
                assertTrue(layer.prepare(seat,root,true));
                var old=handle(layer.target(tx,root,90));
                old.failDetach=fail;
                layer.release(seat);
                layer.release(seat);
                assertEquals(!fail,old.detached);
                assertEquals(1,old.releases);
                assertFalse(old.shown);
                assertFalse(layer.active());
                assertTrue(root.isValid());
                assertFalse(((Transaction)Shadow.extract(tx)).applied);
            }
        }
    }

    @Test public void lossOfChildStopsRoutingAndLeavesParentValid() {
        var layer=new DockDepthLayer();
        layer.installed();
        View seat=window();
        SurfaceControl root=surface();
        assertTrue(layer.prepare(seat,root,true));
        try (var tx=new SurfaceControl.Transaction()) {
            layer.target(tx,root,10).release();
            assertNull(layer.target(tx,root,20));
            assertTrue(root.isValid());
            assertFalse(layer.active());
            assertEquals("failed",layer.status(seat));
            assertFalse(layer.prepare(seat,root,true));
        }
    }

    @Test public void hostReleaseRemovesBackgroundEvenWhenGlassIsAlreadyHidden() {
        var layer=new DockDepthLayer();
        layer.installed();
        View seat=window();
        var compositor=new DockCompositor(seat,layer);
        var root=surface();
        assertTrue(layer.prepare(seat,root,true));
        try (var tx=new SurfaceControl.Transaction()) {
            var child=layer.target(tx,root,120);
            compositor.hide();
            assertTrue(compositor.split());
            assertSame(child,layer.target(tx,root,15));
            compositor.reset();
            assertFalse(compositor.split());
            assertFalse(child.isValid());
            assertTrue(root.isValid());
            assertFalse(layer.prepare(seat,root,false));
            assertTrue(layer.prepare(seat,root,true));
            assertNotSame(child,layer.target(tx,root,15));
            compositor.release();
        }
    }
}
