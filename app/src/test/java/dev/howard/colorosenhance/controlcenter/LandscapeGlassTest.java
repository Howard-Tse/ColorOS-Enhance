package dev.howard.colorosenhance.controlcenter;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

import static android.content.res.Configuration.*;
import static dev.howard.colorosenhance.controlcenter.FreeTileLayout.Tile;
import static dev.howard.colorosenhance.controlcenter.GlassSurface.*;
import static org.junit.Assert.*;

/** Exercise the actual panel binder with attached Android views. Fake layer identities
 * stand in for SystemUI. They deliberately provide no GPU or hook implementation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class,qualifiers="land")
public class LandscapeGlassTest {
    public static class Program { public BitmapShader inputBitmapShader; }
    public static class Layer extends ColorDrawable {
        int refreshes;
        public Layer getViewBlurProxy(){return this;}
        public Layer getCachePlatformStaticBlurDrawable(){return this;}
        public Layer getBlurDrawable(){return this;}
        public Program getDrawableShader(){return null;}
        public Paint getDrawableShaderPaint(){return null;}
        public Matrix getBitmapMatrix(){return null;}
        public void setContentDirty(boolean dirty){if(dirty)refreshes++;}
        public void drawBlurShader(Canvas c){}
        public void onDrawContent(Canvas c){}
    }
    public static class Mix extends ColorDrawable { public Layer autoBlurDrawable; }
    public static class TileTransitionDrawable extends Layer {}
    private static class Box extends FrameLayout { Box(){super(RuntimeEnvironment.getApplication());} }
    private static class oplus_qs_media_panel extends Box {}
    private static class bg extends Box {}
    private static class OplusQsBrightnessVolumeLayout extends Box {}
    private static final ClassLoader fixture=new ClassLoader(LandscapeGlassTest.class.getClassLoader()){
        @Override public Class<?> loadClass(String name) throws ClassNotFoundException {
            return switch(name){
                case "com.oplus.posteffect.drawable.BaseDrawable","com.oplus.posteffect.drawable.BlendDrawable" -> Layer.class;
                case "com.oplus.systemui.qs.base.res.drawable.MixColorTileDrawable" -> Mix.class;
                default -> super.loadClass(name);
            };
        }
    };
    private final ControlCenterGlass binder=new ControlCenterGlass(null,fixture,null);
    private final Box panel=new Box(),left=new Box(),right=new Box();
    private final List<FreeTileGrid.Item> items=new ArrayList<>();
    private final List<Tile> tiles=new ArrayList<>();
    private static Field field(String name) throws Exception {
        Field f=ControlCenterGlass.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
    private Map<?,?> layers() throws Exception {
        Object mapping=field("current").get(binder);
        assertNotNull("grid was not bound",mapping);
        var method=mapping.getClass().getDeclaredMethod("layers");
        method.setAccessible(true);
        return (Map<?,?>)method.invoke(mapping);
    }
    private Box add(Box parent,Tile t,int x,int y) {
        Box v=new Box();
        parent.addView(v);
        v.setBackground(new TileTransitionDrawable());
        var rect=new Rect(x,y,x+t.width()*100,y+t.height()*100);
        v.layout(x,y,rect.right,rect.bottom);
        items.add(new FreeTileGrid.Item(v,parent,rect));
        tiles.add(t);
        return v;
    }
    private FreeTileGrid grid(boolean wide, Map<String,Integer> plan) {
        return new FreeTileGrid(items,tiles,2,2,4,plan,null,Map.of(),wide,0);
    }

    @Before public void open() throws Exception {
        var activity=Robolectric.buildActivity(Activity.class).setup().get();
        activity.setContentView(panel);
        panel.addView(left);panel.addView(right);
        panel.layout(0,0,840,600);
        left.layout(0,0,400,600);right.layout(440,0,840,600);
        add(left,new Tile("a",0,2,2),0,0);
        add(left,new Tile("b",2,2,2),200,0);
        for(int i=0;i<16;i++)add(right,new Tile(Integer.toHexString(i+16),8+i,1,1),i%4*100,i/4*100);
        assertTrue(left.isAttachedToWindow());
        assertEquals(ORIENTATION_LANDSCAPE,left.getResources().getConfiguration().orientation);
        field("materials").set(binder,new GlassMaterials(fixture));
        field("instance").set(null,binder);
        ControlCenterGlass.panel(1,false);
    }
    @After public void close() throws Exception {
        ControlCenterGlass.panel(0,false);
        field("instance").set(null,null);
    }
    @Test public void bothBanksBindBySourceEvenWhenATileLeavesItsNativeColumn() throws Exception {
        var base=grid(true,Map.of());
        assertEquals(3,base.rows.split);
        var moved=base.layout.move(base.saved,0,12);
        var g=base.withPositions(base.capture(moved));
        g.apply(g.saved);
        assertSame(left,g.items.get(0).view().getParent());
        assertTrue(g.items.get(0).view().getLeft()>=right.getLeft());
        ControlCenterGlass.attach(g);
        var hit=layers();
        assertEquals(18,hit.size());
        for(int i=0;i<18;i++) {
            var layer=(Layer)items.get(i).view().getBackground();
            assertSame(i<2?CARD:ROUND,hit.get(layer));
            assertEquals(1,layer.refreshes);
        }
        ControlCenterGlass.attach(g);
        assertSame(hit,layers());
        ControlCenterGlass.attach(null);
        assertFalse(ControlCenterGlass.active());
    }
    @Test public void independentProfileUsesOnlyItsVisibleHosts() throws Exception {
        var first=grid(true,Map.of());
        var all=FreeTileProfiles.replace(Map.of(),true,first.toggleVisibility(3,-1));
        var second=grid(true,FreeTileProfiles.select(all,true));
        assertTrue(second.masked(3));
        ControlCenterGlass.attach(second);
        var hidden=items.get(3).view().getBackground();
        assertEquals(17,layers().size());
        assertFalse(layers().containsKey(hidden));
        ControlCenterGlass.attach(null);
        ControlCenterGlass.attach(grid(true,FreeTileProfiles.select(all,false)));
        assertSame(ROUND,layers().get(hidden));
    }
    @Test public void orientationIsCheckedEvenOnTheFastPathAndOldDetailsExpire() throws Exception {
        var g=grid(true,Map.of());
        var p=grid(false,Map.of());
        assertFalse(Grid.accepts(g,ORIENTATION_UNDEFINED));
        assertFalse(Grid.accepts(p,ORIENTATION_LANDSCAPE));
        assertFalse(Grid.sharesPanel(g,p));
        assertTrue(Grid.sharesPanel(g,g.withPositions(Map.of())));
        ControlCenterGlass.attach(p);
        assertFalse(ControlCenterGlass.active());
        ControlCenterGlass.attach(g);
        assertTrue(ControlCenterGlass.active());
        var publish=ControlCenterGlass.class.getDeclaredMethod("publish",Drawable.class,GlassSurface.class);
        publish.setAccessible(true);
        var detail=new Layer();
        publish.invoke(binder,detail,DETAIL);
        ControlCenterGlass.attach(g.withPositions(Map.of()));
        assertTrue(((Map<?,?>)field("expanded").get(binder)).containsKey(detail));
        RuntimeEnvironment.setQualifiers("+port");
        ControlCenterGlass.attach(g);
        assertFalse(ControlCenterGlass.active());
        assertTrue(((Map<?,?>)field("expanded").get(binder)).isEmpty());
        right.layout(0,200,400,800);
        ControlCenterGlass.attach(grid(false,Map.of()));
        assertSame(ROUND,layers().get(items.get(2).view().getBackground()));
        RuntimeEnvironment.setQualifiers("+land");
        right.layout(440,0,840,600);
        ControlCenterGlass.attach(grid(true,Map.of()));
        assertEquals(18,layers().size());
    }
    @Test public void missingBankAndLockedPanelStayNative() throws Exception {
        right.layout(0,200,400,800);
        ControlCenterGlass.attach(grid(true,Map.of()));
        assertFalse(ControlCenterGlass.active());
        right.layout(440,0,840,600);
        var guard=left.getContext().getSystemService(KeyguardManager.class);
        Shadows.shadowOf(guard).setKeyguardLocked(true);
        ControlCenterGlass.attach(grid(true,Map.of()));
        assertFalse(ControlCenterGlass.active());
        Shadows.shadowOf(guard).setKeyguardLocked(false);
        ControlCenterGlass.attach(grid(true,Map.of()));
        assertFalse(ControlCenterGlass.active());
        ControlCenterGlass.panel(0,false);
        ControlCenterGlass.panel(1,false);
        ControlCenterGlass.attach(grid(true,Map.of()));
        assertEquals(18,layers().size());
    }
    @Test public void mediaAndSliderOpticsStayLocalToTheirHost() throws Exception {
        var media=new oplus_qs_media_panel();
        var surface=new bg();
        surface.setBackground(new Layer());
        media.addView(surface);
        ((Box)items.get(0).view()).addView(media);
        var pair=new OplusQsBrightnessVolumeLayout();
        ((Box)items.get(1).view()).addView(pair);
        pair.layout(9,0,191,182);
        var grid=grid(true,Map.of("horizontal_b",1));
        assertTrue(grid.horizontal);
        ControlCenterGlass.attach(grid);
        assertSame(MEDIA,layers().get(surface.getBackground()));
        var sizes=Grid.from(grid.innerSide,grid.cell);
        assertEquals(82,sizes.small());
        assertEquals(GlassOptics.Shape.SLIDER_PILL,SLIDER.shape(sizes,82,false));
        assertEquals(GlassOptics.Shape.TRACK,SLIDER.shape(sizes,182,false));
        assertEquals(GlassOptics.Shape.MEDIA,MEDIA.shape(sizes,182,true));
        assertEquals(GlassOptics.Shape.MORPH,MEDIA.shape(sizes,220,true));
        var out=new GlassOptics.Circle(345,34,22);
        var disks=PanelState.Disks.forHost(MEDIA,PanelState.Disks.EMPTY,out,382,182,sizes);
        assertEquals(out,disks.a());
        assertEquals(385,PanelState.Disks.forHost(MEDIA,PanelState.Disks.EMPTY,out,422,212,sizes).a().x(),.001f);
    }
}
