package dev.howard.colorosenhance.glass;

import static org.junit.Assert.*;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BehindLayerTest {
    @Test public void contentPassLeavesTheRefractedBackgroundUntouched() {
        Bitmap layer=BehindLayer.transparent(361,111);
        assertTrue(layer.hasAlpha());
        Bitmap backing=layer.copy(Bitmap.Config.ARGB_8888,false);
        layer.recycle();
        Bitmap output=Bitmap.createBitmap(361,111,Bitmap.Config.ARGB_8888);
        output.eraseColor(Color.MAGENTA);
        new android.graphics.Canvas(output).drawBitmap(backing,0,0,null);
        for (int y=0;y<output.getHeight();y++) for (int x=0;x<output.getWidth();x++)
            assertEquals(Color.MAGENTA,output.getPixel(x,y));
    }


    @Test public void closingAnUnusedSessionIsSafe() {
        var layer=new BehindLayer("Test");
        layer.hide();
        layer.close();
        layer.close();
        assertFalse(layer.visible());
        assertFalse(layer.registered());
    }
}
