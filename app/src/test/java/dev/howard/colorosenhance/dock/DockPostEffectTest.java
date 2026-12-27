package dev.howard.colorosenhance.dock;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.SurfaceControl;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class DockPostEffectTest {
    public interface Old { void onBlurComplete(Bitmap image,int rotation); }
    public interface Current { void onBlurComplete(Bitmap image,Rect area,int rotation); }
    public interface Unknown { void onBlurComplete(Bitmap image,int rotation,Rect area); }
    public static class Params {
        public int c;
        public final Rect d=new Rect();
        public float[] b(boolean ignored) {
            float[] values=new float[30];
            values[2]=c;
            values[3]=d.left;values[4]=d.top;values[5]=d.right;values[6]=d.bottom;
            return values;
        }
    }
    public static class Content {
        public final Bitmap a;
        public boolean b;
        Content(Bitmap image) {a=image;}
    }
    public static class Fake {
        static Fake last;
        static boolean fail;
        public Content c;
        final ArrayList<Object> listeners=new ArrayList<>();
        int releases,radius;
        Rect requested;
        public Fake(Context context,SurfaceControl surface) { last=this; }
        public void a(Old listener) { listeners.add(listener); }
        public void a(Current listener) {
            listeners.add(listener);
            if (fail) throw new IllegalStateException("registration");
        }
        public void b(boolean recycle) {
            assertTrue(recycle);
            assertTrue(listeners.isEmpty());
            releases++;
        }
        public void c(Old listener) { listeners.remove(listener); }
        public void c(Current listener) { listeners.remove(listener); }
        public void d(Params params) { radius=params.c; requested=new Rect(params.d); }
    }
    public static class ErasedFactory extends Fake {
        public Object c;
        public ErasedFactory(Context context,SurfaceControl surface) {super(context,surface);}
    }
    static class ErasedHelper {
        static Current mStaticWallpaperBlurBitmapListener;
        static ErasedFactory mStaticWallpaperBlurFactory;
        static Params mBlurParam;
    }
    static class WrongContent {
        public Bitmap a;
        public static boolean b;
    }

    @Test public void erasedSlotRequiresLiveBitmapIdentityAndPerItemRecyclingState() throws Exception {
        Bitmap first=Bitmap.createBitmap(4,8,Bitmap.Config.ARGB_8888);
        Bitmap second=Bitmap.createBitmap(4,8,Bitmap.Config.ARGB_8888);
        try (var effect=new DockPostEffect(ErasedHelper.class,null,null,9,(bitmap,area,rotation)->{})) {
            ErasedFactory factory=(ErasedFactory)Fake.last;
            assertFalse(effect.owns(first));
            factory.c=new Object();
            assertFalse(effect.owns(first));
            Content holder=new Content(first);
            factory.c=holder;
            assertTrue(effect.owns(first));
            holder.b=true;
            assertFalse(effect.owns(first));
            WrongContent wrong=new WrongContent();
            wrong.a=first;
            factory.c=wrong;
            assertFalse(effect.owns(first));
            factory.c=new Content(second);
            assertFalse(effect.owns(first));
            assertTrue(effect.owns(second));
            second.recycle();
            assertFalse(effect.owns(second));
        } finally {
            first.recycle();
            second.recycle();
        }
    }

    static class LegacyHelper {
        static Old mStaticWallpaperBlurBitmapListener;
        static Fake mStaticWallpaperBlurFactory;
        static Params mBlurParam=new Params();
    }
    static class Helper {
        static Current mStaticWallpaperBlurBitmapListener;
        static Fake mStaticWallpaperBlurFactory;
        static Params mBlurParam=new Params();
    }
    static class UnknownHelper {
        static Unknown mStaticWallpaperBlurBitmapListener;
        static Fake mStaticWallpaperBlurFactory;
        static Params mBlurParam;
    }

    @Test public void connectsBothLauncherLayoutsWithoutTouchingSharedState() throws Exception {
        Bitmap image=Bitmap.createBitmap(8,16,Bitmap.Config.ARGB_8888);
        Rect bounds=new Rect(0,48,16,80);
        for (Class<?> helper:new Class<?>[]{LegacyHelper.class,Helper.class}) {
            int[] count={0};
            boolean old=helper==LegacyHelper.class;
            Object listener;
            var factory=new DockPostEffect(helper,null,null,17,(bitmap,area,rotation)->{
                assertSame(image,bitmap);
                assertEquals(old ? null : bounds,area);
                assertEquals(2,rotation);
                count[0]++;
            });
            try {
                assertEquals(17,Fake.last.radius);
                assertEquals(0,Helper.mBlurParam.c);
                assertEquals(0,LegacyHelper.mBlurParam.c);
                assertFalse(factory.owns(image));
                Fake.last.c=new Content(image);
                assertTrue(factory.owns(image));
                Fake.last.c.b=true;
                assertFalse(factory.owns(image));
                Fake.last.c.b=false;
                listener=Fake.last.listeners.get(0);
                for (int i=0;i<2;i++) {
                    if (old) ((Old)listener).onBlurComplete(image,2);
                    else ((Current)listener).onBlurComplete(image,bounds,2);
                }
            } finally { factory.close(); }
            factory.close();
            assertFalse(factory.owns(image));
            if (old) ((Old)listener).onBlurComplete(image,2);
            else ((Current)listener).onBlurComplete(image,bounds,2);
            assertEquals(2,count[0]);
            assertEquals(1,Fake.last.releases);
            assertNull(Helper.mStaticWallpaperBlurFactory);
            assertFalse(image.isRecycled());
        }
    }

    @Test public void partialSamplingRequiresCropMetadataAndNeverEditsLauncherOptions() throws Exception {
        Rect request=new Rect(0,1390,1080,2300);
        for (Class<?> helper:new Class<?>[]{LegacyHelper.class,Helper.class}) {
            try(var stream=new DockPostEffect(helper,null,null,7,request,(b,c,r)->{})) {
                assertEquals(helper==Helper.class,stream.local);
                assertEquals(stream.local?request:new Rect(),Fake.last.requested);
                assertEquals(7,Fake.last.radius);
                assertTrue(Helper.mBlurParam.d.isEmpty());
                assertTrue(LegacyHelper.mBlurParam.d.isEmpty());
            }
            assertEquals(1,Fake.last.releases);
        }
    }

    @Test public void unknownCallbacksAndPartialRegistrationFailClosed() {
        Fake.last=null;
        DockPostEffect.Sink sink=(image,area,rotation)->fail();
        assertThrows(NoSuchMethodException.class,()->new DockPostEffect(UnknownHelper.class,null,null,3,sink));
        assertNull(Fake.last);
        Fake.fail=true;
        try {
            assertThrows(InvocationTargetException.class,()->new DockPostEffect(Helper.class,null,null,3,sink));
            assertEquals(1,Fake.last.releases);
            assertTrue(Fake.last.listeners.isEmpty());
        } finally { Fake.fail=false; }
    }
}
