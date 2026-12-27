package dev.howard.colorosenhance.dock;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.widget.FrameLayout;
import android.widget.ImageView;
import dev.howard.colorosenhance.glass.GlassMaterial;
import dev.howard.colorosenhance.glass.GlassShaders;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.regex.Pattern;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="480dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FolderBatchTest {
    private final FrameLayout row=new FrameLayout(RuntimeEnvironment.getApplication());
    private final GlassMaterial.Shape shape=new GlassMaterial.Shape(512,512,90,2.6f);

    private FolderBatch.Cell cell(int x,int y) {
        var icon=new FrameLayout(row.getContext());
        var image=new ImageView(row.getContext());
        image.setImageResource(android.R.drawable.ic_menu_search);
        row.addView(icon);
        icon.addView(image);
        icon.layout(x-6,y-8,x+530,y+560);
        image.layout(6,8,518,520);
        return new FolderBatch.Cell(image,icon);
    }

    @Test public void pageMotionKeepsOneCropButAChildTransformLeavesIt() {
        row.layout(0,0,1272,2320);
        try (var batch=new FolderBatch(row,shape)) {
            for (int x:new int[]{90,670}) for (int y:new int[]{630,1266}) assertTrue(batch.add(cell(x,y)));
            assertFalse(batch.add(cell(80,645)));
            assertTrue(batch.prepare());
            assertEquals(new Rect(90,630,1182,1778),batch.getBounds());
            for (int frame=0;frame<=120;frame++) {
                row.setTranslationX(-frame*10.6f);
                for (var c:batch.cells) assertTrue(c.stable(row,shape));
            }
            var moved=batch.cells.get(0);
            moved.icon.setScaleX(.97f);
            assertFalse(moved.stable(row,shape));
            moved.icon.setScaleX(1);
            moved.image.setImageDrawable(null);
            assertFalse(moved.stable(row,shape));
        }
    }

    @Test public void sparsePagesAndUnmatchedChildrenStayIndependent() {
        row.layout(0,0,1272,2320);
        try (var batch=new FolderBatch(row,shape)) {
            assertTrue(batch.add(cell(90,60)));
            assertFalse(batch.prepare());
            assertFalse(batch.add(cell(800,1450)));
            assertTrue(batch.add(cell(670,1740)));
            assertFalse(batch.prepare());
        }
    }

    private static Bitmap render(Bitmap input,byte[] bytes) throws Exception {
        var program=new RuntimeShader(GlassShaders.FOLDERS);
        var fields=Pattern.compile("uniform (float2|float|half4|shader) (\\w+);").matcher(GlassShaders.FOLDERS);
        var data=ByteBuffer.wrap(bytes).order(ByteOrder.nativeOrder());
        while (fields.find()) {
            String name=fields.group(2);
            switch (fields.group(1)) {
                case "shader" -> program.setInputShader(name,new BitmapShader(input,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP));
                case "half4" -> program.setColorUniform(name,Color.valueOf(data.getFloat(),data.getFloat(),data.getFloat(),data.getFloat()));
                case "float2" -> program.setFloatUniform(name,data.getFloat(),data.getFloat());
                default -> program.setFloatUniform(name,data.getFloat());
            }
        }
        var slots=new float[4*GlassMaterial.FOLDER_CAPACITY];
        for (int i=0;i<slots.length;i++) slots[i]=data.getFloat();
        assertEquals(0,data.remaining());
        program.setFloatUniform("cells",slots);
        int w=input.getWidth(),h=input.getHeight();
        var node=new RenderNode("page");
        node.setPosition(0,0,w,h);
        var canvas=node.beginRecording(w,h);
        var paint=new Paint();
        paint.setShader(program);
        canvas.drawRect(0,0,w,h,paint);
        node.endRecording();
        var render=android.graphics.HardwareRenderer.class.getMethod("createHardwareBitmap",RenderNode.class,int.class,int.class);
        return ((Bitmap)render.invoke(null,node,w,h)).copy(Bitmap.Config.ARGB_8888,false);
    }

    @Test public void localRefractionAndRimsLeaveGapsCornersAndInactiveSlotsUntouched() throws Exception {
        var input=Bitmap.createBitmap(440,440,Bitmap.Config.ARGB_8888);
        input.eraseColor(Color.DKGRAY);
        var canvas=new Canvas(input);
        var paint=new Paint();
        paint.setColor(Color.BLUE);
        canvas.drawRect(240,240,440,440,paint);
        var slots=new float[4*GlassMaterial.FOLDER_CAPACITY];
        slots[2]=1;
        slots[4]=240;
        slots[6]=0;
        slots[28]=slots[29]=240;
        slots[30]=1;
        var m=DesktopLens.folderMaterial(2.8f);
        var lens=new GlassMaterial.Shape(200,200,54,2.6f);
        var result=render(input,m.folders(lens,slots));
        for (int y=0;y<440;y++) for (int x=0;x<440;x++) {
            if ((x<200 && y<200) || (x>=240 && y>=240)) continue;
            assertEquals(input.getPixel(x,y),result.getPixel(x,y));
        }
        assertEquals(input.getPixel(240,240),result.getPixel(240,240));
        assertTrue(Color.blue(result.getPixel(340,340))>200);
        assertNotEquals(input.getPixel(100,1),result.getPixel(100,1));
        assertNotEquals(input.getPixel(340,241),result.getPixel(340,241));
        slots[2]=.5f;
        var half=render(input,m.folders(lens,slots));
        assertEquals((Color.red(input.getPixel(100,1))+Color.red(result.getPixel(100,1)))*.5,
                Color.red(half.getPixel(100,1)),2);
    }
}
