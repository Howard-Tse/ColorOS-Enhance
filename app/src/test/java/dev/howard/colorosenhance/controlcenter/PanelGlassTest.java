package dev.howard.colorosenhance.controlcenter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, application=android.app.Application.class)
public class PanelGlassTest {
    private int f(int... attrs) { return PanelState.flags(attrs,new int[]{71,73,77,89}); }
    @Test public void verifyTripleAndModel(){
        assertEquals(1,PanelState.resolve(2,f(71),1,1));
        assertEquals(0,PanelState.resolve(1,f(73),2,2));
        assertEquals(1,PanelState.resolve(2,f(71,android.R.attr.state_pressed),1,1));
        assertEquals(0,PanelState.press(false,.9f),0);
        assertEquals(1,PanelState.press(true,.9f),0);
    }
    @Test public void doNotInferChosenColourFromDisabledOrMismatchedFlags(){
        for(int m:new int[]{0,3,f(71,89),f(77),f(73,77),f(71,73)})
            assertEquals(-1,PanelState.resolve(2,m,m,m));
        assertEquals(-1,PanelState.resolve(2,1,2,1));
        assertEquals(-1,PanelState.resolve(2,2,2,2));
        assertEquals(-1,PanelState.resolve(0,2,2,2));
        assertEquals(-1,PanelState.resolve(1,2,2,1));
    }
    @Test public void bothTransitionsAndReopening() {
        assertEquals(0f,PanelState.blend(0,1,0),0);
        assertEquals(.5f,PanelState.blend(0,1,125),0);
        assertEquals(.5f,PanelState.blend(1,0,125),0);
        assertEquals(1f,PanelState.blend(0,1,250),0);
        assertEquals(0f,PanelState.blend(1,0,300),0);
        assertEquals(.5f,PanelState.blend(1,.5f,250),0);
        assertEquals(.42f,PanelState.blend(.42f,0,0),0);
    }
    @Test public void recipeInputs() {
        assertEquals(48,PanelOptics.distance(0),0);
        assertEquals(48,PanelOptics.distance(Float.NaN),0);
        assertEquals(20,PanelOptics.height(250),0);
        assertEquals(-60,PanelOptics.inner(72),0);
        assertEquals(-48,PanelOptics.inner(0),0);
        assertEquals(80,PanelOptics.spread(72),0);
        assertEquals(85,PanelOptics.spread(144),0);
        assertEquals(90,PanelOptics.spread(240),0);
    }
    @Test public void airCircularSamplesAndV2Weight() {
        double t=.5;
        assertEquals(.133974596,1-Math.sqrt(t*(2-t)),1e-8);
        assertEquals(.15,.30*Math.max(0,Math.min(1,1-.5)),1e-9);
        assertEquals(.338562172,1-Math.sqrt(.25*1.75),1e-8);
        assertEquals(-60,PanelOptics.inner(62),0);
        assertEquals(10.746646,PanelOptics.OUTER*62,1e-5);
        assertTrue(PanelOptics.PROGRAM.contains("1.0-sqrt(t*(2.0-t))"));
        assertTrue(PanelOptics.PROGRAM.contains(".30*sat(d+1.0)"));
    }
    private static double intensity(double q,float a){
        return q/Math.max(1e-6,1+PanelOptics.strength(a)*(1-q));
    }
    @Test public void packedIntensitiesAndIndependentCurvature() {
        assertEquals(0,PanelOptics.strength(.5f),0);
        assertEquals(.625,intensity(1-.75*.5,.5f),1e-6);
        for(float a:new float[]{.075f,.4f,.5f}) assertEquals(a,intensity(.5,a),1e-6);
        assertEquals(.615661,PanelOptics.cosine(.65f*PanelOptics.spread(62)),1e-6);
        assertEquals(.173648,PanelOptics.cosine(PanelOptics.spread(62)),1e-6);
        assertEquals(0,intensity(1-1.0,.4f),0);
    }
    @Test public void signedRayStaysWithinThisCircleAtThisDiameter() {
        double r=31-.75/3.5;
        for(int i=0;i<=1000;i++){
            double t=i/1000.;
            double displacement=PanelOptics.inner(62)*(1-Math.sqrt(t*(2-t)));
            double sample=r-t*PanelOptics.height(62)+displacement;
            assertTrue(sample>=-r && sample<=r);
        }
    }
    @Test public void selectionAndStrokeDoNotReplaceEachOther() {
        assertEquals(.9845,.33*.5+.97-.5*(.064+.215+.022),1e-7);
        assertTrue(PanelOptics.PROGRAM.contains("float3(.97-dot(c,float3(.064,.215,.022)))"));
        assertTrue(PanelOptics.PROGRAM.contains("(1.0-cover)*sat(.5+(strokeH-d)/w)"));
        assertFalse(PanelOptics.PROGRAM.contains("nativeBase"));
        assertFalse(PanelOptics.PROGRAM.contains("float3(.056,.028,0.0)"));
    }

    @Test public void transmissionLeavesCapCentreAndBoundaryClear() {
        for(int i=0;i<=360;i++){
            double light=Math.abs(Math.cos(Math.toRadians(i)));
            double s=PanelOptics.cosine(80);
            double flank=1-Math.min(1,Math.max(0,(light-s)/(1-s)));
            for(int j=0;j<=120;j++){
                double z=j/10.;
                double taper=Math.max(0,1-z/5);
                double gain=.092*flank*flank*flank*Math.min(1,z)*taper*taper;
                assertTrue(gain<=.059);
                if(j==0 || j>=50 || i%180==0)assertEquals(0,gain,1e-9);
            }
        }
    }


    @Test public void overlayUsesScaledIconInCardCoordinates(){
        assertEquals(52.647,FreeTileRow.glassRadius(483),.001);
        for(int row=0;row<3;row++){
            float x=483*FreeTileRow.RADIUS,y=483*FreeTileRow.center(row);
            assertEquals(96.6,x,.001);
            assertEquals(96.6+144.9*row,y,.001);
            assertTrue(y+FreeTileRow.glassRadius(483)<483);
        }
    }

    @Test public void retainedMediaOutputLivesOnlyWhileTheNativeLayerSurvives(){
        PanelState prev=new PanelState();
        android.graphics.drawable.Drawable src=new android.graphics.drawable.ColorDrawable();
        prev.add(null,src,src,src,GlassSurface.MEDIA,null);
        var layers=new java.util.IdentityHashMap<android.graphics.drawable.Drawable,GlassSurface>();
        layers.put(src,GlassSurface.MEDIA);
        PanelState next=new PanelState();
        assertTrue(next.inherit(prev,layers));
        layers.clear();
        assertFalse(new PanelState().inherit(next,layers));
        layers.put(src,GlassSurface.ROUND);
        assertFalse(new PanelState().inherit(next,layers));
        assertFalse(new PanelState().inherit(null,layers));
    }
}
