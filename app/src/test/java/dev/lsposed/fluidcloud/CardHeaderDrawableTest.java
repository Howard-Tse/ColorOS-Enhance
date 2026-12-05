package dev.lsposed.fluidcloud;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=36)
public class CardHeaderDrawableTest {
    @Test public void cameraHeaderResizesBothPreviousSdkRenderersAndRestoresTheirNativeHeight() throws Exception {
        var ule = new s7.f0();
        var remoteViews = new p6.c();
        assertSame(s7.f0.class, NativeCardMaterial.sdkLightType(ule.getClass().getClassLoader()));
        assertExtendedSdkMaterial(ule, y9.l.class);
        assertExtendedSdkMaterial(remoteViews, y9.l.class);
    }

    @Test public void cameraHeaderResizesBothUpdatedSdkRenderersAndRestoresTheirNativeHeight() throws Exception {
        var ule = new a8.f0();
        var loader = new ClassLoader(ule.getClass().getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals("s7.f0") || name.equals("t7.f0")) throw new ClassNotFoundException(name);
                return super.loadClass(name, resolve);
            }
        };
        assertSame(a8.f0.class, NativeCardMaterial.sdkLightType(loader));
        assertExtendedSdkMaterial(ule, ga.l.class);
        assertExtendedSdkMaterial(new x6.c(), ga.l.class);
    }

    private static void assertExtendedSdkMaterial(Drawable material, Class<?> pair) throws Exception {
        var contract = NativeCardMaterial.resolve(material.getClass(), pair);
        var wrapper = new CardHeaderDrawable(material, 138, new NativeCardMaterial());
        var canvas = new Canvas();
        wrapper.setBounds(0, 0, 1159, 307);
        wrapper.draw(canvas);
        assertEquals(new Rect(0, 0, 1159, 445), material.getBounds());
        assertEquals(new NativeCardMaterial.Size(1159f, 445f), contract.read(material));

        wrapper.release();
        assertEquals(new Rect(0, 0, 1159, 307), material.getBounds());
        assertEquals(new NativeCardMaterial.Size(1159f, 307f), contract.read(material));
    }

    @Test public void sdkShaderResetDuringContentAnimationIsCorrectedAtActualDraw() throws Exception {
        var contract=NativeCardMaterial.resolve(NativeCardMaterialTest.Stroke.class,NativeCardMaterialTest.Pair.class);
        var materials=new NativeCardMaterial(type->type==NativeCardMaterialTest.Stroke.class?contract:null);
        var stroke=new NativeCardMaterialTest.Stroke();
        var wrapper=new CardHeaderDrawable(stroke,138,materials);wrapper.setBounds(0,0,1159,307);
        wrapper.draw(new Canvas());assertEquals(new Rect(0,0,1159,445),stroke.getBounds());
        assertEquals(new NativeCardMaterial.Size(1159,445),contract.read(stroke));
        stroke.d(1159,330,0,0);stroke.setBounds(0,0,1159,330);wrapper.setBounds(0,0,1159,330);
        wrapper.draw(new Canvas());assertEquals(new Rect(0,0,1159,468),stroke.getBounds());
        assertEquals(new NativeCardMaterial.Size(1159,468),contract.read(stroke));
        int updates=stroke.updates;wrapper.draw(new Canvas());assertEquals(updates,stroke.updates);
        wrapper.release();assertEquals(new Rect(0,0,1159,330),stroke.getBounds());
        assertEquals(new NativeCardMaterial.Size(1159,330),contract.read(stroke));
    }
}
