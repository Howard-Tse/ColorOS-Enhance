package dev.howard.colorosenhance.dock;

import static org.junit.Assert.*;
import static dev.howard.colorosenhance.dock.DockOption.*;

import dev.howard.colorosenhance.glass.GlassShaders;
import dev.howard.colorosenhance.glass.GlassMaterial;
import android.graphics.RectF;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DockCompositorTest {
    @Test public void placementTracksParentScaleAndCenterPivot() {
        var g=new DockGeometry(20,20,360,110,40,64,51,75,86);
        var p=DockCompositor.placement(g,300,new DockMotion.Frame(10,.8f,1,1,1),5,700,.5f,1,.6f);
        assertEquals(105,p.x()+p.width()*p.sx()/2,.001f);
        assertEquals(785,p.y()+p.height()*p.sy()/2,.001f);
        assertEquals(.6f,p.opacity(),0);
        assertNull(DockCompositor.placement(g,300,DockMotion.Frame.IDLE,0,0,1,1,0));
        assertNull(DockCompositor.placement(g,300,DockMotion.Frame.IDLE,0,0,Float.NaN,1,1));
    }

    @Test public void olderFrameworkKeepsSamplingPreferences() {
        assertFalse(COMPOSITOR.visible(Map.of()));
        assertTrue(INDEPENDENT.visible(Map.of(COMPOSITOR.key,true)));
        assertTrue(LIVE_FADE.visible(Map.of(COMPOSITOR.key,true)));
        assertTrue(new DockConfig(Map.of()).on(COMPOSITOR));
    }

    // Decode SurfaceFlinger's packed parameters by the declarations in the real shader.
    private static Bitmap draw(Bitmap input,Map<String,?> options,float alpha) throws Exception {
        return draw(input,options,alpha,0);
    }

    private static Bitmap draw(Bitmap input,Map<String,?> options,float alpha,int count) throws Exception {
        return draw(input,options,alpha,count,new DockGeometry(10,30,input.getWidth(),input.getHeight(),
                38,72,55,85,90),1);
    }

    private static Bitmap draw(Bitmap input,Map<String,?> options,float alpha,int count,DockGeometry g,float dp) throws Exception {
        return draw(input,options,alpha,count,g,dp,1,GlassMaterial.Occlusion.NONE);
    }

    private static Bitmap draw(Bitmap input,Map<String,?> options,float alpha,int count,DockGeometry g,float dp,
                               float coverage,GlassMaterial.Occlusion front) throws Exception {
        return draw(input,options,alpha,count,g,dp,coverage,front,0);
    }

    private static Bitmap draw(Bitmap input,Map<String,?> options,float alpha,int count,DockGeometry g,float dp,
                               float coverage,GlassMaterial.Occlusion front,float rowBlur) throws Exception {
        return draw(input,options,alpha,count,g,dp,coverage,front,rowBlur,DockIcons.Dividers.NONE);
    }

    private static Bitmap draw(Bitmap input,Map<String,?> options,float alpha,int count,DockGeometry g,float dp,
                               float coverage,GlassMaterial.Occlusion front,float rowBlur,DockIcons.Dividers dividers) throws Exception {
        int w=input.getWidth(),h=input.getHeight();
        var c=new DockConfig(options);
        var src=new RuntimeShader(GlassShaders.BEHIND);
        var fields=Pattern.compile("uniform (float2|float|half4|shader) (\\w+);").matcher(GlassShaders.BEHIND);
        var material=DockCompositor.material(c,dp,DockTone.resolve(c,false,0));
        var data=ByteBuffer.wrap(DockCompositor.uniforms(material,c,dp,g,w,h,alpha,count,coverage,front,rowBlur,dividers)).order(ByteOrder.nativeOrder());
        int children=0;
        while (fields.find()) {
            String name=fields.group(2);
            switch (fields.group(1)) {
                case "shader" -> {
                    children++;
                    var s=new BitmapShader(input,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP);
                    s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
                    src.setInputShader(name,s);
                }
                case "half4" -> src.setColorUniform(name,Color.valueOf(data.getFloat(),data.getFloat(),data.getFloat(),data.getFloat()));
                case "float2" -> src.setFloatUniform(name,data.getFloat(),data.getFloat());
                default -> src.setFloatUniform(name,data.getFloat());
            }
        }
        assertEquals(1,children);
        assertEquals(0,data.remaining());
        var node=new RenderNode("behind");
        node.setPosition(0,0,w,h);
        var canvas=node.beginRecording(w,h);
        var paint=new Paint();
        paint.setShader(src);
        canvas.drawRect(0,0,w,h,paint);
        node.endRecording();
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,w,h)).copy(Bitmap.Config.ARGB_8888,false);
    }

    private static int boundary(Bitmap output,int y) {
        for (int x=output.getWidth()/2;x<output.getWidth()-output.getHeight();x++)
            if (Color.red(output.getPixel(x,y))>=128) return x;
        throw new AssertionError("missing diagonal at "+y);
    }

    @Test public void tabletWallpaperKeepsTheSameCenterAndBendsAtOppositeRims() throws Exception {
        for (int w:new int[]{2040,2908}) {
            int h=w==2040?256:228;
            var g=new DockGeometry(0,0,w,h,h*.5f,144,100,h*.5f,(w-200)/9f);
            var input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            input.eraseColor(Color.DKGRAY);
            var canvas=new android.graphics.Canvas(input);
            var white=new Paint();
            white.setColor(Color.LTGRAY);
            int center=w/2+485;
            for (int y=0;y<h;y++) {
                int x=center+Math.round((y-h*.5f)*.6f);
                canvas.drawRect(x,y,w,y+1,white);
            }
            var output=draw(input,Map.of(),1,0,g,2.5f);
            float magnify=new DockConfig(Map.of()).magnification();
            float mid=w*.5f+(center-w*.5f)*magnify;
            for (int y:new int[]{h/2-45,h/2,h/2+45})
                assertEquals(mid+(y-h*.5f)*.6f,boundary(output,y),2);
            assertTrue(boundary(output,4)>mid-(h*.5f-4)*.6f+16);
            assertTrue(boundary(output,h-5)<mid+(h*.5f-5)*.6f-16);
        }
    }

    @Test public void tabletFallbackKeepsBothDividersSharpAndTheEmptyGapTransparent() throws Exception {
        var input=Bitmap.createBitmap(800,188,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.GRAY);
        for (int cx:new int[]{200,600}) for (int x=cx-2;x<cx+2;x++)
            for (int y=60;y<128;y++) input.setPixel(x,y,Color.WHITE);
        var g=new DockGeometry(0,0,800,188,90,120,100,94,200);
        var options=Map.of(BRIGHT.key,120,MAGNIFY.key,50,REFRACT.key,100);
        var output=draw(input,options,1,4,g,2,1,GlassMaterial.Occlusion.NONE,0,new DockIcons.Dividers(1,3));
        var unprotected=draw(input,options,1,4,g,2);
        assertNotEquals(input.getPixel(600,94),unprotected.getPixel(600,94));
        var glass=draw(input,options,1,0,g,2);
        for (int cx:new int[]{200,600}) for (int x=cx-15;x<=cx+15;x++)
            assertEquals(input.getPixel(x,94),output.getPixel(x,94));
        assertEquals(glass.getPixel(400,94),output.getPixel(400,94));
        assertNotEquals(input.getPixel(400,94),output.getPixel(400,94));
    }

    @Test public void movingIconCrossesTheRimWithoutASecondImageOrHighlight() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.GRAY);
        var g=new DockGeometry(10,30,360,110,38,72,55,85,90);
        var p=new DockCompositor.Placement(10,300,360,110,.5f,.5f,1);
        var front=DockCompositor.localFront(new RectF(142,288,181,313),p,2);
        assertEquals(new GlassMaterial.Occlusion(260,-28,346,30),front);
        assertSame(GlassMaterial.Occlusion.NONE,DockCompositor.localFront(new RectF(1,1,2,2),p,0));
        for(int y=0;y<30;y++) for(int x=260;x<346;x++) input.setPixel(x,y,Color.rgb(250,y*6,10));
        var out=draw(input,Map.of(),1,4,g,1,1,front);
        for(int y=0;y<30;y++) for(int x=260;x<346;x++)
            assertEquals(input.getPixel(x,y),out.getPixel(x,y));
        assertNotEquals(input.getPixel(160,1),out.getPixel(160,1));
    }

    @Test public void compactSystemIconsStillProtectBothOuterArcs() {
        var none=GlassMaterial.Occlusion.NONE;
        for (int size:new int[]{186,196,225}) {
            float step=size+51;
            var g=new DockGeometry(47,0,1178,328,164,size,636-1.5f*step,164,step);
            var right=DockCompositor.protectSlot(none,g,1178,3,4);
            var left=DockCompositor.protectSlot(none,g,1178,0,4);
            assertTrue(right.right()>=1178 && left.left()<=0);
            assertTrue(right.left()>0 && left.right()<1178);
            assertTrue(DockCompositor.protectSlot(none,g,1178,2,4).right()<1178);
            assertSame(none,DockCompositor.protectSlot(none,g,1178,4,4));
        }
    }

    @Test public void returnEdgeDependsOnClearanceIncludingPauseAndReversal() throws Exception {
        var none=GlassMaterial.Occlusion.NONE;
        var app=new GlassMaterial.Occlusion(192,0,360,90);
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.GRAY);
        var g=new DockGeometry(0,0,360,110,40,72,45,55,90);
        assertSame(none,DockCompositor.protectReturn(none,g,1.5f));
        var half=DockCompositor.protectReturn(new GlassMaterial.Occlusion(192,9,360,90),g,1.5f);
        assertEquals(16,half.feather(),.001f);
        Bitmap hidden=draw(input,Map.of(),1,4,g,1,1,app);
        Bitmap middle=draw(input,Map.of(),1,4,g,1,1,half);
        Bitmap restored=draw(input,Map.of(),1,4,g,1,1,none);
        int start=Color.green(hidden.getPixel(222,1)), end=Color.green(restored.getPixel(222,1));
        assertNotEquals(start,end);
        assertEquals((start+end)*.5f,Color.green(middle.getPixel(222,1)),1.5f);
        assertEquals(restored.getPixel(86,1),middle.getPixel(86,1));
        for(int y:new int[]{17,9,9,1,9,17}) {
            var moving=DockCompositor.protectReturn(new GlassMaterial.Occlusion(192,y,360,90),g,1.5f);
            Bitmap frame=draw(input,Map.of(),1,4,g,1,1,moving);
            assertEquals((y==1?hidden:y==9?middle:restored).getPixel(222,1),frame.getPixel(222,1));
            assertEquals(input.getPixel(222,y+1),frame.getPixel(222,y+1));
        }
    }

    @Test public void returningIconDoesNotDimTheInnerRayUntilItsViewIsRestored() throws Exception {
        var g=new DockGeometry(0,0,1178,328,164,196,219,164,247);
        var input=Bitmap.createBitmap(1178,328,Bitmap.Config.ARGB_8888);
        // A sloping wallpaper edge passes through both bevels above and below
        // the last icon. Disable highlights so they cannot hide a missing ray.
        for (int y=0;y<328;y++) for (int x=784;x<1110;x++)
            input.setPixel(x,y,x*3+y<2820 ? Color.DKGRAY : Color.LTGRAY);
        var options=Map.of(LIGHT.key,0,INNER.key,0,ADAPTIVE.key,false,BLUR.key,0,
                REFRACT.key,100,MAGNIFY.key,0,DISPERSION.key,0);
        var idle=draw(input,options,1,4,g,3,1,GlassMaterial.Occlusion.NONE);
        int changed=0;
        for (int offset:new int[]{0,18,0}) {
            var moving=DockCompositor.protectReturn(
                    new GlassMaterial.Occlusion(859,63+offset,1061,265+offset),g,3);
            var frame=draw(input,options,1,4,g,3,1,moving);
            for (int depth=28;depth<61;depth++) for (int x=870;x<966;x++) {
                if (idle.getPixel(x,depth)!=input.getPixel(x,depth)) changed++;
                assertEquals(idle.getPixel(x,depth),frame.getPixel(x,depth));
                if (offset==0) assertEquals(idle.getPixel(x,327-depth),frame.getPixel(x,327-depth));
            }
        }
        assertTrue(changed>30);
    }

    @Test public void expandingAppAndDrawerControlsAreNotRefractedAtTheOuterArc() throws Exception {
        var g=new DockGeometry(0,0,1178,328,164,225,174,164,277);
        var none=GlassMaterial.Occlusion.NONE;
        var last=DockCompositor.protectSlot(none,g,1178,3,4);
        var first=DockCompositor.protectSlot(none,g,1178,0,4);
        assertTrue(last.left()<574 && last.right()>=1178 && last.bottom()>270);
        assertTrue(first.left()<=0 && first.right()>604 && first.bottom()<328);
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for (int y=0;y<110;y++) for (int x=0;x<360;x++)
            input.setPixel(x,y,Color.rgb(x%200,y*2,215));
        var small=new DockGeometry(0,0,360,110,40,72,45,55,90);
        var p=new DockCompositor.Placement(0,600,360,110,1,1,1);
        for (int top:new int[]{95,55,1,0,55,95}) {
            var front=DockCompositor.localFront(new RectF(0,600+top,360,800),p,2);
            var out=draw(input,Map.of(),1,4,small,1,1,front);
            for (int y=top;y<110;y++) for (int x=0;x<360;x+=3)
                assertEquals(input.getPixel(x,y),out.getPixel(x,y));
            if (top>50) assertNotEquals(input.getPixel(180,1),out.getPixel(180,1));
        }
    }

    @Test public void popupOccludesBothTheRayAndTheHighlightWithoutMovingTheRay() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for (int y=0;y<110;y++) for (int x=0;x<360;x++) input.setPixel(x,y,Color.rgb(y*2,x%200,0));
        var g=new DockGeometry(10,30,360,110,38,72,55,85,90);
        var full=draw(input,Map.of(),1,4,g,1,1,GlassMaterial.Occlusion.NONE);
        var half=draw(input,Map.of(),1,4,g,1,.5f,GlassMaterial.Occlusion.NONE);
        var gone=draw(input,Map.of(),1,4,g,1,0,GlassMaterial.Occlusion.NONE);
        assertTrue(gone.sameAs(input));
        for (int y:new int[]{1,3,8,101,108})
            assertEquals((Color.red(input.getPixel(160,y))+Color.red(full.getPixel(160,y)))*.5f,
                         Color.red(half.getPixel(160,y)),2);
    }

    @Test public void bothEndsKeepTheEntireOuterHighlightWithForegroundProtection() throws Exception {
        var input=Bitmap.createBitmap(1178,328,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.rgb(87,87,87));
        var g=new DockGeometry(0,0,1178,328,164,237,163.5f,164,851/3f);
        var settings=Map.of(ADAPTIVE.key,false,BRIGHT.key,100,SATURATION.key,100);
        var reference=draw(input,settings,1,0,g,3);
        var masked=draw(input,settings,1,4,g,3);
        for (int side:new int[]{0,1}) for (int end:new int[]{0,1}) {
            int lit=0;
            for (int i=20;i<89;i++) for (int j=20;j<89;j++) {
                int x=side==0?i:1177-i,y=end==0?j:327-j;
                double depth=164-Math.pow(Math.pow(163.5-i,2.6)+Math.pow(163.5-j,2.6),1/2.6);
                if (depth<=0 || depth>4) continue;
                int expected=Color.red(reference.getPixel(x,y));
                if (expected!=87) lit++;
                assertEquals("rim "+x+","+y,expected,Color.red(masked.getPixel(x,y)),1);
            }
            assertTrue(lit>30);
        }
    }

    @Test public void foregroundPixelsStayFixedAndDoNotBleedIntoTheLens() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.GRAY);
        for (int x=0;x<360;x++) for (int y=19;y<91;y++) if (Math.abs(x%90-45)<36)
            input.setPixel(x,y,Color.rgb(250,x%90,7));
        var result=draw(input,Map.of(ADAPTIVE.key,false,LIGHT.key,0,INNER.key,0,REFRACT.key,100),1,4);
        for (int x=0;x<360;x++) for (int y=0;y<110;y++) {
            int rgb=result.getPixel(x,y);
            if (Color.red(input.getPixel(x,y))>200) assertEquals(input.getPixel(x,y),rgb);
            else assertEquals(Color.red(rgb),Color.blue(rgb),1);
        }
    }

    @Test public void gapsTransmitWithoutTracingIndividualIconsOrTouchingBadges() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for (int x=0;x<360;x++) for (int y=0;y<110;y++)
            input.setPixel(x,y,Color.rgb(x%180,y*2,(x+y)%200));
        var output=draw(input,Map.of(SATURATION.key,150,BRIGHT.key,120,REFRACT.key,100),1,4);
        var full=draw(input,Map.of(SATURATION.key,150,BRIGHT.key,120,REFRACT.key,100),1,0);
        var rimOnly=draw(input,Map.of(SATURATION.key,100,BLUR.key,0,MAGNIFY.key,0,REFRACT.key,0),1,4);
        for (int gap:new int[]{90,180,270}) {
            for (int y:new int[]{45,55,78}) {
                assertEquals(full.getPixel(gap,y),output.getPixel(gap,y));
                assertNotEquals(input.getPixel(gap,y),output.getPixel(gap,y));
            }
            for (int x=gap-10;x<=gap+10;x++) for (int y=19;y<=90;y++) {
                if (Math.abs(x-gap)>=9 || y<36)
                    assertEquals(input.getPixel(x,y),output.getPixel(x,y));
                assertEquals(input.getPixel(x,y),rimOnly.getPixel(x,y));
            }
        }
        assertNotEquals(input.getPixel(180,3),output.getPixel(180,3));
    }

    @Test public void realSpacingAndBlurCloseOnlyTheAvailableGapsAndReopenOnReversal() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for(int y=0;y<110;y++) for(int x=0;x<360;x++)
            input.setPixel(x,y,Color.rgb(x%164,90,80));
        var opts=Map.of(BRIGHT.key,125,SATURATION.key,100,BLUR.key,0);
        var g=new DockGeometry(0,0,360,110,38,72,45,55,90);
        var rtl=new DockGeometry(0,0,360,110,38,72,315,55,-90);
        var idle=draw(input,opts,1,4,g,1);
        assertTrue(idle.sameAs(draw(input,opts,1,4,rtl,1)));
        var none=GlassMaterial.Occlusion.NONE;
        for (int x:new int[]{90,180,270}) {
            int original=Color.green(input.getPixel(x,55));
            int a=Color.green(idle.getPixel(x,55));
            int b=Color.green(draw(input,opts,1,4,g,1,1,none,.02f).getPixel(x,55));
            assertTrue(a>b && b>original);
            assertEquals(input.getPixel(x,55),draw(input,opts,1,4,g,1,1,none,.08f).getPixel(x,55));
        }
        assertTrue(idle.sameAs(draw(input,opts,1,4,g,1,1,none,0)));
        for (int step:new int[]{0,64,74}) {
            var tight=new DockGeometry(0,0,360,110,38,72,60,55,step);
            assertEquals(input.getPixel(60+step/2,55),draw(input,opts,1,4,tight,1).getPixel(60+step/2,55));
        }
    }

    @Test public void separatedBackgroundTurnsInsideTheBevelAndJoinsTheCenter() throws Exception {
        int w=1178,h=328;
        var g=new DockGeometry(0,0,w,h,150,196,218.5f,164,247);
        // Mirror a coordinate ramp to recover the actual source row on both edges.
        var input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        var canvas=new android.graphics.Canvas(input);
        var paint=new Paint();
        for (int y=0;y<h;y++) {
            int value=Math.min(255,2*Math.min(y,h-1-y));
            paint.setColor(Color.rgb(value,value,value));
            canvas.drawRect(0,y,w,y+1,paint);
        }
        var opts=new HashMap<String,Object>(Map.of(LIGHT.key,0,INNER.key,0,BLUR.key,0,
                DISPERSION.key,0,SATURATION.key,100));
        var out=draw(input,opts,1,0,g,3.5f);
        int[] row=new int[100];
        int turn=2;
        for (int y=2;y<row.length;y++) {
            row[y]=Color.green(out.getPixel(w/2,y));
            int lower=Color.green(out.getPixel(w/2,h-1-y));
            if (y<18) assertTrue(lower<=row[y]+1);
            else assertEquals(row[y],lower,1);
            if (row[y]<row[turn]) turn=y;
        }
        assertTrue("turn at "+turn,turn>=32 && turn<=46);
        assertTrue(row[3]-row[turn]>34);
        for (int y=3;y<=turn;y++) assertTrue(row[y]<=row[y-1]+1);
        for (int y=turn+1;y<row.length;y++) assertTrue(row[y]>=row[y-1]-1);
        opts.put(REFRACT.key,0);
        var center=draw(input,opts,1,0,g,3.5f);
        for (int y=70;y<row.length;y++) assertEquals(row[y],Color.green(center.getPixel(w/2,y)));
        assertTrue(row[80]>160);
    }

    @Test public void outerBendUsesTheExistingDisplacementBudgetAndKeepsTheMiddle() throws Exception {
        int w=1118,h=311;
        float dp=3.5f*h/328;
        var g=new DockGeometry(0,0,w,h,144,225,155,155.5f,270);
        var input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        int[] pixels=new int[w*h];
        for (int y=0;y<h;y++) {
            int level=Math.min(y,h-1-y);
            java.util.Arrays.fill(pixels,y*w,(y+1)*w,Color.rgb(level,level,level));
        }
        input.setPixels(pixels,0,w,0,0,w,h);
        var opts=new HashMap<String,Object>(Map.of(LIGHT.key,0,INNER.key,0,BLUR.key,0,DISPERSION.key,0));
        var current=draw(input,opts,1,0,g,dp);
        opts.put(OUTER_BEND.key,0);
        var previous=draw(input,opts,1,0,g,dp);
        opts.put(OUTER_BEND.key,100);
        var strong=draw(input,opts,1,0,g,dp);
        for (int y:new int[]{6,10,h-5}) {
            int v=Color.green(current.getPixel(w/2,y));
            assertTrue(v>=Color.green(previous.getPixel(w/2,y))+3);
            assertTrue(v<Color.green(strong.getPixel(w/2,y)));
        }
        // The lower edge eases back earlier than the upper edge.
        assertTrue(Color.green(current.getPixel(w/2,9))>Color.green(current.getPixel(w/2,h-10))+1);
        for (int y=h-17;y<h-12;y++)
            assertEquals(previous.getPixel(w/2,y),strong.getPixel(w/2,y));
        for (int y=17;y<h-17;y++) {
            assertEquals(previous.getPixel(w/2,y),current.getPixel(w/2,y));
            assertEquals(previous.getPixel(w/2,y),strong.getPixel(w/2,y));
        }
        opts.put(MAX_BEND.key,40);
        var capped=draw(input,opts,1,0,g,dp);
        opts.put(REFRACT.key,0);
        var flat=draw(input,opts,1,0,g,dp);
        for (int y=0;y<17;y++)
            assertTrue(Color.green(capped.getPixel(w/2,y))-Color.green(flat.getPixel(w/2,y))<=Math.ceil(4*dp));
    }

    @Test public void extraThicknessKeepsMovingInnerRaysWhenTheGrazingRayIsCapped() throws Exception {
        int w=859,h=239;
        float dp=3.5f*h/328;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        var input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        var pixels=new int[w*h];
        for (int y=0;y<h;y++)
            java.util.Arrays.fill(pixels,y*w,(y+1)*w,Color.rgb(y,y,y));
        input.setPixels(pixels,0,w,0,0,w,h);
        var opts=new HashMap<String,Object>(Map.of(LIGHT.key,0,INNER.key,0,MAGNIFY.key,0,
                BLUR.key,0,DISPERSION.key,0,SATURATION.key,100));
        int top=0,bottom=0;
        for (int value:new int[]{240,320,500}) {
            opts.put(THICKNESS.key,value);
            var result=draw(input,opts,1,0,g,dp);
            int upper=Color.green(result.getPixel(w/2,12))-12;
            int lower=h-13-Color.green(result.getPixel(w/2,h-13));
            assertTrue(upper>top && lower>bottom);
            top=upper;
            bottom=lower;
            for (int y=1;y<h-1;y++)
                assertTrue(Math.abs(Color.green(result.getPixel(w/2,y))-y)<=Math.ceil(dp*40*.96));
            assertEquals(input.getPixel(w/2,h/2),result.getPixel(w/2,h/2));
        }
        opts.put(MAX_BEND.key,0);
        var flat=draw(input,opts,1,0,g,dp);
        assertEquals(12,Color.green(flat.getPixel(w/2,12)));
    }

    @Test public void calibratedBevelBendsASingleThreadWithoutMovingItsMiddle() throws Exception {
        int w=859,h=239;
        float dp=3.5f*h/328;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        var input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        int[] pixels=new int[w*h];
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            double u=x-w*.5+.8*(y-h*.5);
            int v=(int)Math.round(40+158*Math.exp(-.5*u*u/3.24));
            pixels[y*w+x]=Color.rgb(v,v,v);
        }
        input.setPixels(pixels,0,w,0,0,w,h);
        // An explicitly saved pair should still give the shallower bend.
        var saved=draw(input,Map.of(REFRACT.key,62,BAND.key,200),1,0,g,dp);
        var now=draw(input,Map.of(),1,0,g,dp);
        for (int x=320;x<530;x++)
            assertEquals(saved.getPixel(x,h/2),now.getPixel(x,h/2));
        for (int direction:new int[]{1,-1}) {
            int start=direction==1?0:h-1;
            int[] trace=new int[52];
            int turn=3;
            for (int depth=3;depth<trace.length;depth++) {
                int y=start+direction*depth;
                int x=300;
                for (int i=301;i<560;i++)
                    if (Color.green(now.getPixel(i,y))>Color.green(now.getPixel(x,y))) x=i;
                trace[depth]=direction*x;
                if (trace[depth]>trace[turn]) turn=depth;
            }
            // One turning point about 13% of the height in, followed by
            // a return to the normal slope without an inner edge.
            assertTrue("turn "+turn,turn>=28 && turn<=35);
            assertTrue(trace[turn]-trace[3]>32);
            for (int i=4;i<=turn;i++) assertTrue(trace[i]>=trace[i-1]-1);
            for (int i=turn+1;i<trace.length;i++) assertTrue(trace[i]<=trace[i-1]+1);
        }
    }

    @Test public void broadLowerReflectionFadesWithoutASecondPeakInBothTones() throws Exception {
        int w=859,h=239;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        var paper=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.rgb(54,54,54));
        for (int tone:new int[]{2,3}) {
            var out=draw(paper,Map.of(THEME.key,tone),1,0,g,3.5f*h/328);
            int peak=Color.green(out.getPixel(235,h-2))-54;
            int shoulder=Color.green(out.getPixel(235,h-4))-54;
            assertTrue(peak>32 && peak<54);
            assertTrue(shoulder>.3*peak && shoulder<.5*peak);
            for (int i=2;i<=38;i++)
                assertTrue(Color.green(out.getPixel(235,h-i-1))<=Color.green(out.getPixel(235,h-i))+1);
            assertEquals(paper.getPixel(235,h-40),out.getPixel(235,h-40));
        }
    }

    @Test public void softReflectionLeavesCenterAndSideShadowsAlone() throws Exception {
        int w=859,h=239;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        var paper=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.rgb(54,54,54));
        for (int tone:new int[]{2,3}) {
            var opts=new HashMap<String,Object>(Map.of(THEME.key,tone,SOFT_REFLECTION.key,0));
            var plain=draw(paper,opts,1,0,g,3.5f*h/328);
            opts.put(SOFT_REFLECTION.key,100);
            var soft=draw(paper,opts,1,0,g,3.5f*h/328);
            for (int y:new int[]{3,h-4}) {
                int v=Color.green(soft.getPixel(w/2,y));
                assertTrue(v>Color.green(plain.getPixel(w/2,y))+1);
                assertTrue(v<Color.green(soft.getPixel(w/2,y<h/2?1:h-2)));
            }
            for (int x=0;x<w;x++)
                assertEquals(plain.getPixel(x,h/2),soft.getPixel(x,h/2));
            opts.put(ADAPTIVE.key,false);
            var fixed=draw(paper,opts,1,0,g,3.5f*h/328);
            opts.put(SOFT_REFLECTION.key,0);
            assertTrue(fixed.sameAs(draw(paper,opts,1,0,g,3.5f*h/328)));
        }
    }

    @Test public void colouredLipSeparatesBothEndsFromTheLongGlintsWithoutMovingTheLens() throws Exception {
        int w=859,h=239;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        var paper=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.rgb(12,20,118));
        float dp=3.5f*h/328;
        for (int tone:new int[]{2,3}) {
            var full=draw(paper,Map.of(THEME.key,tone),1,0,g,dp);
            var base=draw(paper,Map.of(THEME.key,tone,CREST.key,0,SIDE_SHADE.key,0),1,0,g,dp);
            var ends=draw(paper,Map.of(THEME.key,tone,CREST.key,0),1,0,g,dp);
            for (int x:new int[]{1,w-2}) {
                assertEquals(ends.getPixel(x,h/2),full.getPixel(x,h/2));
                assertTrue(Color.blue(full.getPixel(x,h/2))<Color.blue(paper.getPixel(x,h/2))-40);
                assertTrue(Color.green(full.getPixel(x,h/2))<Color.green(base.getPixel(x,h/2)));
            }
            for (int y:new int[]{1,h-2}) {
                assertEquals(base.getPixel(w/2,y),ends.getPixel(w/2,y));
                assertTrue(Color.green(full.getPixel(w/2,y))>Color.green(base.getPixel(w/2,y))+20);
            }
            // Neither control should tint the body, alter the bend or draw outside the corner.
            for (int y=4;y<h-4;y++)
                assertEquals(base.getPixel(w/2,y),full.getPixel(w/2,y));
            for (int x=4;x<w-4;x++)
                assertEquals(base.getPixel(x,h/2),full.getPixel(x,h/2));
            assertEquals(paper.getPixel(0,0),full.getPixel(0,0));
        }
    }

    @Test public void fourArcsShareLightWithoutFlatteningTheLightDirection() throws Exception {
        int w=859,h=239;
        float dp=3.5f*h/328;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        var paper=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        paper.eraseColor(Color.rgb(52,52,52));
        // Intersect the diagonal with the continuous corner, then walk inwards.
        int edge=(int)Math.round(g.radius()*(1-Math.pow(.5,1/2.6)));
        for (int theme:new int[]{2,3}) {
            var out=draw(paper,Map.of(THEME.key,theme),1,0,g,dp);
            int min=255,max=0;
            for (int dx:new int[]{1,-1}) for (int dy:new int[]{1,-1}) {
                int x0=dx>0?0:w-1,y0=dy>0?0:h-1;
                int peak=0,previous=255;
                for (int i=edge;i<=edge+12;i++) {
                    int v=Color.green(out.getPixel(x0+dx*i,y0+dy*i));
                    if (i>edge+1) assertTrue(v<=previous+1);
                    previous=v;
                    peak=Math.max(peak,v);
                }
                min=Math.min(min,peak);
                max=Math.max(max,peak);
                assertEquals(paper.getPixel(x0,y0),out.getPixel(x0,y0));
            }
            assertTrue(min>60 && max-min<=9);
            var rotated=draw(paper,Map.of(THEME.key,theme,LIGHT_ANGLE.key,315),1,0,g,dp);
            assertTrue(Color.green(out.getPixel(edge,edge))>Color.green(rotated.getPixel(edge,edge)));
            assertEquals(out.getPixel(w/2,h/2),rotated.getPixel(w/2,h/2));
        }
    }

    @Test public void midtoneCornersChangePolarityLocallyWithoutTintingTheBody() throws Exception {
        int w=859,h=239;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        float dp=3.5f*h/328;
        var paper=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        int edge=(int)Math.round(g.radius()*(1-Math.pow(.5,1/2.6)));
        // Two different surroundings in one frame. Reverse them to cover
        // every corner independently of the light direction and UI mode.
        var canvas=new android.graphics.Canvas(paper);
        var paint=new android.graphics.Paint();
        for (int theme:new int[]{2,3}) for (int left:new int[]{128,176}) {
            int right=304-left;
            paper.eraseColor(Color.rgb(left,left,left));
            paint.setColor(Color.rgb(right,right,right));
            canvas.drawRect(w/2,0,w,h,paint);
            var out=draw(paper,Map.of(THEME.key,theme),1,0,g,dp);
            for (int x:new int[]{edge,w-1-edge}) {
                int level=x==edge?left:right;
                for (int y:new int[]{edge,h-1-edge}) {
                    int delta=Color.green(out.getPixel(x,y))-level;
                    assertTrue("level="+level+" delta="+delta,level==128?delta>=7:delta<=-5);
                }
                int body=x==edge?w/4:3*w/4;
                assertEquals(level,Color.green(out.getPixel(body,h/2)),1);
            }
        }
    }

    @Test public void reflectedColourStaysInTheRimAndBodyScatterPreservesExplicitValues() throws Exception {
        int w=859,h=239;
        var g=new DockGeometry(0,0,w,h,111,173,119,119.5f,206);
        float dp=3.5f*h/328;
        var paper=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        var canvas=new android.graphics.Canvas(paper);
        canvas.drawColor(Color.rgb(114,114,114));
        var paint=new Paint();
        paint.setColor(Color.rgb(222,110,57));
        canvas.drawRect(0,0,w/2,18,paint);
        paint.setColor(Color.rgb(49,111,220));
        canvas.drawRect(w/2,0,w,18,paint);
        for (int x=252;x<605;x+=4) {
            int v=(x/4)%2==0?80:160;
            paint.setColor(Color.rgb(v,v,v));
            canvas.drawRect(x,90,x+4,148,paint);
        }
        var out=draw(paper,Map.of(),1,0,g,dp);
        var off=draw(paper,Map.of(REFLECTION.key,0),1,0,g,dp);
        var saved=draw(paper,Map.of(BODY_SCATTER.key,12),1,0,g,dp);
        assertTrue(Color.red(out.getPixel(220,3))-Color.red(off.getPixel(220,3))>13);
        assertTrue(Color.blue(out.getPixel(625,3))-Color.blue(off.getPixel(625,3))>11);
        int oldContrast=0,newContrast=0;
        for (int x=290;x<570;x++) {
            assertEquals(out.getPixel(x,119),off.getPixel(x,119));
            oldContrast+=Math.abs(Color.green(saved.getPixel(x,119))-120);
            newContrast+=Math.abs(Color.green(out.getPixel(x,119))-120);
        }
        assertTrue(newContrast>oldContrast*1.15);
    }

    @Test public void grazingProjectionRespectsExplicitLimitsAndStrength() {
        for (int index:new int[]{101,133,150,200}) for (int cap:new int[]{0,35,140,400}) {
            var c=new DockConfig(Map.of(IOR.key,index,MAX_BEND.key,cap,REFRACT.key,100));
            double tangent=Math.sqrt(Math.pow(c.ratio(IOR),2)-1);
            assertTrue(c.opticalPath()*tangent<=cap/10f+.001);
            var half=new DockConfig(Map.of(IOR.key,index,MAX_BEND.key,cap,REFRACT.key,50));
            assertEquals(.5f*c.opticalPath(),half.opticalPath(),.001f);
        }
    }

    @Test public void newBevelConcentratesTheTurnAndKeepsTheCenterClear() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for(int y=0;y<110;y++) for(int x=0;x<360;x++)
            input.setPixel(x,y,Color.rgb(y*2,80,80));
        var opts=Map.of(LIGHT.key,0,INNER.key,0,ADAPTIVE.key,false,MAGNIFY.key,0,DISPERSION.key,0,
                BLUR.key,0,SATURATION.key,100,REFRACT.key,100);
        var out=draw(input,opts,1,4);
        int[] delta=new int[20];
        for(int y=1;y<20;y++) {
            delta[y]=Color.red(out.getPixel(90,y))-2*y;
            int lower=2*(109-y)-Color.red(out.getPixel(90,109-y));
            if (y<5) assertTrue(lower>0 && lower<=delta[y]+1);
            else assertEquals(delta[y],lower,1);
        }
        assertTrue(delta[1]>delta[6]*2);
        assertTrue(delta[6]>0);
        assertEquals(0,delta[18]);
        assertEquals(input.getPixel(90,55),out.getPixel(90,55));
    }

    @Test public void paleAndDarkPaperKeepASingleNarrowGlintOnBothLongEdges() throws Exception {
        var input=Bitmap.createBitmap(1178,328,Bitmap.Config.ARGB_8888);
        var g=new DockGeometry(0,0,1178,328,164,196,218.5f,164,247);
        for(int level:new int[]{50,168}) {
            input.eraseColor(Color.rgb(level,level,level));
            var out=draw(input,Map.of(),1,4,g,3);
            for(int x:new int[]{320,589,858}) for(int sign:new int[]{1,-1}) {
                int y=sign==1?0:327;
                int peak=Color.green(out.getPixel(x,y+sign));
                assertTrue("missing glint at "+x+","+y+" on "+level+": "+peak,peak>level+4);
                for(int depth=4;depth<42;depth++) {
                    int v=Color.green(out.getPixel(x,y+depth*sign));
                    assertTrue("second peak at depth "+depth,v<peak);
                }
                assertEquals(level,Color.green(out.getPixel(x,y+65*sign)),1);
            }
        }
    }

    @Test public void blurredEndsKeepTheirGradientAndBothBevelsKeepRefracting() throws Exception {
        int w=1178,h=328;
        var g=new DockGeometry(0,0,w,h,164,196,218.5f,164,247);
        var input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        // An already blurred glyph extending past each end of the protected row.
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            int edge=Math.min(x,w-1-x);
            int green=Math.clamp(96+(edge-118)*3,45,200);
            input.setPixel(x,y,Color.rgb(y%211,green,85));
        }
        var opts=Map.of(ADAPTIVE.key,false,LIGHT.key,0,INNER.key,0,BRIGHT.key,100,SATURATION.key,100);
        var none=GlassMaterial.Occlusion.NONE;
        var idle=draw(input,opts,1,4,g,3);
        // Control: the two inward rays previously stretched this gradient.
        for (int x:new int[]{102,w-103})
            assertTrue(Color.green(idle.getPixel(x,164))-Color.green(input.getPixel(x,164))>15);
        for (float progress:new float[]{.08f,.32f,.08f}) {
            var frame=draw(input,opts,1,4,g,3,1,none,progress);
            for (int i=99;i<=118;i++) for (int x:new int[]{i,w-1-i})
                assertEquals(input.getPixel(x,164),frame.getPixel(x,164));
            for (int y:new int[]{4,h-5}) for (int x:new int[]{219,589,959}) {
                assertNotEquals(input.getPixel(x,y),frame.getPixel(x,y));
                assertEquals(idle.getPixel(x,y),frame.getPixel(x,y));
            }
        }
        assertTrue(idle.sameAs(draw(input,opts,1,4,g,3,1,none,Float.NaN)));
    }

    @Test public void reversedAndSingleRowsProtectTheirPhysicalEnds() throws Exception {
        var g=new DockGeometry(0,0,360,110,38,72,45,55,90);
        var rtl=new DockGeometry(0,0,360,110,38,72,315,55,-90);
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for(int y=0;y<110;y++) for(int x=0;x<360;x++) input.setPixel(x,y,Color.rgb(x%199,y*2,x%155));
        var none=GlassMaterial.Occlusion.NONE;
        var forward=draw(input,Map.of(),1,4,g,1,1,none,.12f);
        assertTrue(forward.sameAs(draw(input,Map.of(),1,4,rtl,1,1,none,.12f)));
        var single=new DockGeometry(0,0,360,110,38,72,180,55,90);
        var icon=draw(input,Map.of(),1,1,single,1,1,none,.12f);
        for (int x:new int[]{116,244}) assertEquals(input.getPixel(x,55),icon.getPixel(x,55));
        assertTrue(draw(input,Map.of(),1,0,single,1).sameAs(draw(input,Map.of(),1,0,single,1,1,none,.12f)));
    }

    @Test public void movingInputIsBentInTheSameDrawAndCornersRemainUntouched() throws Exception {
        var options=new HashMap<String,Object>(Map.of(BLUR.key,0,LIGHT.key,0,INNER.key,0,DISPERSION.key,0,
                SATURATION.key,100,MAGNIFY.key,0,REFRACT.key,100,ADAPTIVE.key,false));
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        for(int step:new int[]{0,31,12}) {
            for(int y=0;y<110;y++) for(int x=0;x<360;x++)
                input.setPixel(x,y,Color.rgb(y+step,50,70));
            var output=draw(input,options,1);
            assertEquals(input.getPixel(2,2),output.getPixel(2,2));
            assertEquals(55+step,Color.red(output.getPixel(180,55)),1);
            assertTrue(Color.red(output.getPixel(180,2))>step+4);
            assertTrue(Color.red(output.getPixel(180,107))<step+105);
        }
        var middle=draw(input,options,.5f);
        assertTrue(Color.red(middle.getPixel(180,2))>14);
    }

    @Test public void adaptiveLightingChangesTheRimButLeavesTheOuterCornersAndNeutralCenter() throws Exception {
        var input=Bitmap.createBitmap(360,110,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.GRAY);
        var output=draw(input,Map.of(),1);
        assertEquals(Color.GRAY,output.getPixel(1,1));
        assertEquals(Color.GRAY,output.getPixel(180,50));
        assertNotEquals(Color.GRAY,output.getPixel(180,1));
    }
}
