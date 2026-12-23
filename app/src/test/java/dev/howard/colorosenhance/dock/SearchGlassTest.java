package dev.howard.colorosenhance.dock;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.ScopeRestarter;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsCoordinator;
import dev.howard.colorosenhance.SettingsLayout;
import dev.howard.colorosenhance.SettingsSearch;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static dev.howard.colorosenhance.dock.SearchGlass.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class SearchGlassTest {
    @Test public void experimentalLabelIsScopedToDesktopGlassAndTheGlassRenderer() {
        assertTrue(SettingsLayout.page(GROUP).title().contains("实验版"));
        assertTrue(SettingsLayout.masterSummary(SettingsCatalog.find(GROUP)).contains("尚未完善"));
        assertEquals(java.util.List.of("液态玻璃（实验版）", "原生模糊", "轻量"), DockOption.RENDER.choices);
    }

    @Test public void searchHasItsOwnDisabledMasterAndLauncherRoute() {
        assertEquals(DEFAULT, read(Map.of()));
        assertFalse(DEFAULT.enabled());
        assertTrue(read(Map.of("enabled",true)).enabled());
        assertEquals(DEFAULT, read(Map.of("enabled",1, STYLE,4, SOFTNESS,-1, TINT,101, REFRACTION,151)));
        assertEquals(ScopeRestarter.Action.LAUNCHER, ScopeRestarter.Action.forPage(GROUP));
        assertEquals(DiagnosticPoint.Scope.LAUNCHER, DiagnosticPoint.SEARCH_GLASS.scope);
        assertEquals(GROUP, DiagnosticPoint.SEARCH_GLASS.group);
        assertTrue(SettingsLayout.DISPLAY_GROUPS.contains(GROUP));
        var context = RuntimeEnvironment.getApplication();
        assertTrue(SettingsSearch.search(context, "页面指示器").stream().anyMatch(r -> GROUP.equals(r.route())));
        var items = SettingsLayout.items(context,GROUP);
        assertEquals(SettingsCatalog.find(GROUP).items(),items);
        assertEquals(STYLES, items.stream().filter(i -> STYLE.equals(i.key())).findFirst().orElseThrow().options());
        for (var item : items) {
            if (!item.adjustable()) {
                assertTrue(SettingsCoordinator.validValue(GROUP,item.key(),true));
                assertFalse(SettingsCoordinator.validValue(GROUP,item.key(),1));
                continue;
            }
            assertTrue(SettingsCoordinator.validValue(GROUP,item.key(),item.valueDefault()));
            assertFalse(SettingsCoordinator.validValue(GROUP,item.key(),item.max()+1));
        }
    }

    @Test public void capsuleScalesOpticalLengthsWithoutChangingTheIndexOrTheDock() {
        var dock = new DockConfig(Map.of("enabled",false, DockOption.IOR.key,170, DockOption.REFRACT.key,62));
        var medium = DEFAULT.finish(dock,false,105);
        var large = DEFAULT.finish(dock,false,210);
        assertFalse(dock.enabled);
        assertEquals(1.7f, medium.optics().lens().index(),.0001f);
        assertEquals(2*medium.optics().lens().path(),large.optics().lens().path(),.001f);
        assertEquals(2*medium.optics().bandWidth(),large.optics().bandWidth(),.001f);
        assertTrue(medium.optics().bandWidth()<105/4f);
        assertEquals(0f,read(Map.of(REFRACTION,0)).finish(dock,true,105).optics().lens().path(),0f);
        assertEquals(0f,read(Map.of(SOFTNESS,0)).finish(dock,false,105).optics().lens().softness(),0f);
        assertEquals(0,Color.alpha(read(Map.of(TINT,0)).finish(dock,false,105).color()));
        var light = read(Map.of(STYLE,1)).finish(dock,false,105);
        var dense = read(Map.of(STYLE,3)).finish(dock,false,105);
        assertTrue(Color.alpha(light.color()) < Color.alpha(dense.color()));
        assertTrue(light.optics().lens().path()<dense.optics().lens().path());
        assertEquals(light,read(Map.of(STYLE,1)).finish(new DockConfig(Map.of()),false,105));
        assertEquals(DEFAULT.finish(new DockConfig(Map.of()),true,105),
                DEFAULT.finish(new DockConfig(Map.of(DockOption.RENDER.key,1)),true,105));
    }

    @Test public void observedSearchAndDotsKeepOneCenterAcrossTheNativeWidthChange() {
        var search = place(new RectF(0,0,285,105),493,2217,1,1,1);
        var dots = place(new RectF(2.5f,0,282.5f,105),493,2217,1,1,1);
        assertEquals(285,search.width());
        assertEquals(280,dots.width());
        assertEquals(search.x()+search.width()/2f,dots.x()+dots.width()/2f,0);
        assertEquals(search.radius(),dots.radius());
        var moved = place(new RectF(2.5f,0,282.5f,105),504,2151,.8f,.8f,.5f);
        assertEquals(506,moved.x(),.001f);
        assertEquals(2151,moved.y(),.001f);
        assertEquals(.5f,moved.alpha(),0);
    }

    private static SearchGlassHost.Frame place(RectF rect,int x,int y,float sx,float sy,float alpha) {
        return SearchGlassHost.Frame.place(rect,52,x,y,sx,sy,alpha,1272,2772);
    }

    @Test public void invalidOrInvisibleCapsulesNeverSubmitAFrame() {
        var rect = new RectF(0,0,285,105);
        assertNull(place(rect,100,100,1,1,0));
        assertNull(place(rect,100,100,1,-1,1));
        assertNull(place(rect,100,100,Float.NaN,1,1));
        assertNull(place(rect,-1,100,1,1,1));
        assertNull(place(rect,100,2700,1,1,1));
        assertNull(place(new RectF(),0,0,1,1,1));
    }

    public static class Indicator extends FrameLayout {
        public View background;
        public ColorDrawable glass;
        public RectF bounds = new RectF(0,0,285,105);
        public float opacity = 1f;
        public int radius() { return 52; }
        Indicator() { super(RuntimeEnvironment.getApplication()); }
    }

    @Test public void nativePlateStaysUntilTheCurrentWindowHasSubmittedGlass() throws Exception {
        var view = new Indicator();
        view.layout(0,0,285,105);
        var child = new View(view.getContext());
        var api = new SearchGlassHooks.Api(null,null,Indicator.class.getMethod("radius"),
                View.class.getMethod("setVisibility",int.class),null,null,
                Indicator.class.getField("bounds"),Indicator.class.getField("opacity"),ColorDrawable.class);
        var host = new SearchGlassHost(view,api,DEFAULT,new DockConfig(Map.of()),()->{});
        Canvas canvas = new Canvas();
        var frame = SearchGlassHost.Frame.place(view.bounds,52,493,2217,1,1,1,1272,2772);
        assertNotNull(frame);
        for(int i=0;i<2;i++) {
            // A stale valid handle alone cannot hide the native background.
            assertNull(host.beginRecording(canvas,child,true));
            assertEquals(View.VISIBLE,child.getVisibility());
            host.paint(canvas,0);
            host.end(canvas);
            ReflectionHelpers.setField(host,"last",frame);
            assertNull(host.beginRecording(canvas,child,false));
            host.paint(canvas,0);
            host.end(canvas);
            ReflectionHelpers.setField(host,"last",frame);
            assertSame(child,host.beginRecording(canvas,child,true));
            assertEquals(View.INVISIBLE,child.getVisibility());
            ReflectionHelpers.setField(host,"drawn",true);
            child.setVisibility(View.VISIBLE);
            host.end(canvas);
            if(i==0) {
                host.onWindowFocusChanged(false);
                assertSame(frame,ReflectionHelpers.getField(host,"last"));
                host.onWindowFocusChanged(true);
                assertSame(frame,ReflectionHelpers.getField(host,"last"));
            }
            host.onWindowVisibilityChanged(View.INVISIBLE);
            assertNull(ReflectionHelpers.getField(host,"last"));
        }
    }

    @Test public void onlyMatchingParkedCapsuleResumesBeforeTheFirstNonzeroPlatePass() throws Exception {
        var view = new Indicator();
        view.layout(0,0,285,105);
        var child = new View(view.getContext());
        var api = new SearchGlassHooks.Api(null,null,Indicator.class.getMethod("radius"),
                View.class.getMethod("setVisibility",int.class),null,null,
                Indicator.class.getField("bounds"),Indicator.class.getField("opacity"),ColorDrawable.class);
        var host = new SearchGlassHost(view,api,DEFAULT,new DockConfig(Map.of()),()->{});
        Canvas canvas = new Canvas();
        ReflectionHelpers.setField(host,"parked",true);
        ReflectionHelpers.setField(host,"radius",52);
        RectF local = ReflectionHelpers.getField(host,"local");
        local.set(view.bounds);
        for (int i=0;i<2;i++) {
            assertSame(child,host.beginRecording(canvas,child,false));
            host.paint(canvas,0);
            host.end(canvas);
            child.setVisibility(View.VISIBLE);
            assertNull(ReflectionHelpers.getField(host,"last"));
            assertTrue((boolean)ReflectionHelpers.getField(host,"parked"));
        }
        view.bounds.right = 210;
        assertNull(host.beginRecording(canvas,child,false));
        host.paint(canvas,0);
        host.end(canvas);
        host.onWindowVisibilityChanged(View.INVISIBLE);
        assertNull(host.beginRecording(canvas,child,false));
        assertEquals(View.VISIBLE,child.getVisibility());
        host.paint(canvas,0);
        host.end(canvas);
    }

    @Test public void onlyTheVisibleOwnedBlurChildMayBeSuppressed() throws Exception {
        Indicator indicator = new Indicator();
        var api = new SearchGlassHooks.Api(null,null,null,null,Indicator.class.getField("background"),
                Indicator.class.getField("glass"),null,null,ColorDrawable.class);
        View child = new View(indicator.getContext());
        indicator.background = child;
        assertNull(api.background(indicator));
        indicator.addView(child);
        assertNull(api.background(indicator));
        child.setBackground(new ColorDrawable(Color.BLACK));
        assertSame(child,api.background(indicator));
        child.setVisibility(View.INVISIBLE);
        assertNull(api.background(indicator));
        child.setVisibility(View.VISIBLE);
        indicator.glass = new ColorDrawable();
        assertNull(api.background(indicator));
        assertEquals(View.VISIBLE,child.getVisibility());
    }
}
