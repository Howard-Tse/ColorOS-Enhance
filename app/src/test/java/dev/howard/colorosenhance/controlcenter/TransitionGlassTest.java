package dev.howard.colorosenhance.controlcenter;

import static dev.howard.colorosenhance.controlcenter.GlassSurface.*;
import static org.junit.Assert.*;
import dev.howard.colorosenhance.controlcenter.GlassOptics.Circle;
import dev.howard.colorosenhance.controlcenter.PanelState.Disks;
import java.util.IdentityHashMap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import org.junit.Test;

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk=36, application=android.app.Application.class)
public class TransitionGlassTest {
    private final Grid grid=Grid.from(483,266);
    private final Circle output=new Circle(902,117,54.72f);
    private final Disks dots=new Disks(Circle.EMPTY,Circle.EMPTY,new Circle(96.6f,386.4f,52.647f));

    @Test public void recordedGroupAndMediaFramesPreserveHostAndChild() {
        for (int h:new int[]{484,498,526,539,557,575,626,682,746,803,1386,1990}) {
            assertEquals(GlassOptics.Shape.MORPH,GROUP.shape(grid,h,false));
            assertEquals(GlassOptics.Shape.MORPH,MEDIA.shape(grid,h,true));
            assertSame(dots,Disks.forHost(GROUP,dots,output,483,483,grid));
            assertSame(Disks.EMPTY,Disks.forHost(DETAIL,dots,output,1104,h,grid));
        }
        assertTrue(GlassOptics.childWeight(483,526)>.94);
        assertTrue(GlassOptics.childWeight(483,553)>.86);
        assertTrue(GlassOptics.childWeight(483,482)>.999);
        assertEquals(1,GlassOptics.childWeight(483,483),0);
        assertEquals(0,GlassOptics.childWeight(483,1386),0);
        assertEquals(0,GlassOptics.childWeight(483,1990),0);
    }

    @Test public void sharedBackgroundIsNotTheContentTransform() {
        // The captured 984 px top-edge sample gives about 516 x 531.
        Circle moved=Disks.forHost(GROUP,dots,output,516,531,grid).c();
        assertEquals(103.2,moved.x(),.01);
        assertEquals(420.3,moved.y(),.01);
        assertEquals(33.9,moved.y()-dots.c().y(),.01);
        assertEquals(56.244,moved.r(),.01);
        assertSame(Circle.EMPTY,Disks.forHost(GROUP,dots,output,516,531,grid).b());
        assertSame(dots,Disks.forHost(GROUP,dots,output,483,483,grid));
    }

    @Test public void allRowsFollowTheShorterAxisInBothDirections() {
        var set=new Disks(new Circle(96.6f,96.6f,52.647f),new Circle(96.6f,241.5f,52.647f),dots.c());
        for(int[] wh:new int[][]{{483,483},{512,526},{534,557},{522,539},{497,504},
                {485,486},{483,483},{546,575},{575,546},{481,482}}){
            int width=wh[0],height=wh[1];
            var result=Disks.forHost(GROUP,set,output,width,height,grid);
            float span=Math.min(width,height);
            assertEquals(width*.5f-.3f*span,result.c().x(),.002f);
            assertEquals(height*.5f,result.b().y(),.002f);
            assertEquals(height,result.a().y()+result.c().y(),.002f);
            assertEquals(.30f*span,result.c().y()-result.b().y(),.002f);
            assertEquals(.109f*span,result.a().r(),.002f);
        }
        assertSame(Disks.EMPTY,Disks.forHost(GROUP,Disks.EMPTY,output,516,531,grid));
        assertSame(Disks.EMPTY,Disks.forHost(GROUP,set,output,0,531,grid));
    }

    @Test public void reversibleEvenWhenInterrupted() {
        for (int side:new int[]{360,483,600}) {
            float last=1;
            for(int h=side;h<side*4;h++) {
                float v=GlassOptics.childWeight(side,h);
                assertTrue(v>=0 && v<=last && last-v<=2.35f/side);
                last=v;
            }
            assertEquals(0,last,0);
            for(int h=side*4;h>=side;h--) {
                float v=GlassOptics.childWeight(side,h);
                assertTrue(v>=last && v<=1 && v-last<=2.35f/side);
                last=v;
            }
            assertEquals(1,last,0);
        }
    }

    @Test public void outputKeepsTrailingInsetAndDoesNotLeakIntoTheSheet() {
        for (int width:new int[]{1013,1015,1017,1061,1104}) {
            Circle c=Disks.forHost(MEDIA,dots,output,width,553,grid).a();
            assertEquals(113,width-c.x(),.001);
            assertEquals(54.72f,c.r(),.001);
        }
        assertSame(Disks.EMPTY,Disks.forHost(SHEET,dots,output,1104,1990,grid));
        assertSame(Disks.EMPTY,Disks.forHost(MEDIA,dots,Circle.EMPTY,1015,483,grid));
        assertSame(Disks.EMPTY,Disks.forHost(TILE,dots,output,483,217,grid));
    }

    @Test public void previousGroupLivesOnlyWithItsOriginalSource() {
        Drawable src=new ColorDrawable(),layer=new ColorDrawable();
        PanelState prior=new PanelState();
        prior.begin();prior.add(null,layer,layer,src,GROUP,null);prior.end();
        prior.lookup(src).disks=dots;
        var layers=new IdentityHashMap<Drawable,GlassSurface>();
        layers.put(src,GROUP);
        PanelState rebound=new PanelState();
        rebound.inherit(prior,layers);
        assertSame(dots,rebound.lookup(src).disks);
        assertSame(dots,rebound.lookup(layer).disks);
        PanelState other=new PanelState();
        layers.put(src,TILE);
        other.inherit(prior,layers);
        assertNull(other.lookup(src));
        PanelState swapped=new PanelState();
        Drawable newLayer=new ColorDrawable();
        swapped.begin();swapped.add(null,newLayer,newLayer,src,GROUP,prior);swapped.end();
        assertSame(Disks.EMPTY,swapped.lookup(src).disks);
    }

    @Test public void geometryInBothPassesAndArtUsesTheSameRim() {
        for(var shape:GlassOptics.Shape.values())for(boolean light:new boolean[]{false,true}) {
            String s=GlassOptics.program(shape,light);
            for(String token:new String[]{"GEOMETRY","FADE","SHARE","SPAN","DEPTH","UNIT"})assertFalse(s.contains(token));
            assertEquals(light,s.contains(PanelOptics.LIGHT));
            assertEquals(shape==GlassOptics.Shape.MORPH,s.contains("uniform float childWeight;"));
        }
        String art=GlassOptics.artProgram();
        assertTrue(art.contains("half4 bend"));
        assertFalse(art.contains("source.eval"));
        assertFalse(art.contains("toLocal"));
        assertTrue(art.contains(PanelOptics.LIGHT));
    }
}
