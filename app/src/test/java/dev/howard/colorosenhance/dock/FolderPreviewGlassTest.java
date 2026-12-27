package dev.howard.colorosenhance.dock;

import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="480dpi")
public class FolderPreviewGlassTest {
    public static class Folder extends FrameLayout {
        float radius;
        public Folder() { super(RuntimeEnvironment.getApplication()); }
        public float getItemRadius() { return radius; }
    }
    public static final class Flexible extends Folder {}
    public static final class Unbound extends Folder {
        @Override public float getItemRadius() { throw new IllegalStateException(); }
    }

    @Test public void alternateStockBackgroundsAreLimitedToTheTwoMiddleSpans() {
        for (String type : new String[]{
                "com.android.launcher3.drawable.GlassDrawable",
                "com.android.launcher3.uioverrides.states.blurdrawable.LayerBlurDrawable",
                GradientDrawable.class.getName()}) {
            assertTrue(FolderPreviewGlass.supported(2,1,type));
            assertTrue(FolderPreviewGlass.supported(1,2,type));
            assertFalse(FolderPreviewGlass.supported(1,1,type));
            assertFalse(FolderPreviewGlass.supported(2,2,type));
            assertFalse(FolderPreviewGlass.supported(3,1,type));
            assertFalse(FolderPreviewGlass.supported(1,3,type));
        }
        for (String type : new String[]{"other.GlassDrawable","android.graphics.drawable.BitmapDrawable",
                "com.android.launcher3.folder.LayerNormalDrawable","android.graphics.drawable.LayerDrawable"}) {
            assertFalse(FolderPreviewGlass.supported(2,1,type));
            assertFalse(FolderPreviewGlass.supported(1,2,type));
        }
    }

    @Test public void resizedFolderUsesLiveClipRadiusInsteadOfTheOriginalImageRadius() {
        Flexible folder = new Flexible();
        ImageView image = new ImageView(folder.getContext());
        folder.addView(image);
        var resolver = new FolderPreviewGlass.MiddleRadius(Flexible.class);
        float initial = 112;
        image.layout(0,0,514,196);
        assertFalse(DesktopLens.valid(514,196,initial));
        folder.radius = 67;
        assertEquals(67,resolver.resolve(image,initial),0);
        image.layout(0,0,196,514);
        folder.radius = 60;
        assertEquals(60,resolver.resolve(image,initial),0);
        assertEquals(60,resolver.resolve(image,0),0);
        folder.radius = 98;
        for (int w : new int[]{195,514}) {
            int h = w==195 ? 514 : 195;
            image.layout(0,0,w,h);
            float radius = resolver.resolve(image,initial);
            assertEquals(97.5f,radius,0);
            assertTrue(DesktopLens.valid(w,h,radius));
        }
        image.layout(0,0,514,0);
        assertFalse(DesktopLens.valid(514,0,resolver.resolve(image,initial)));
    }

    @Test public void missingOrUnavailableGetterPreservesDrawableAndImageFallbacks() {
        Folder folder = new Unbound();
        ImageView image = new ImageView(folder.getContext());
        folder.addView(image);
        image.layout(0,0,514,196);
        var gradient = new GradientDrawable();
        image.setImageDrawable(gradient);
        for (Class<?> type : new Class<?>[]{Unbound.class,FrameLayout.class}) {
            var resolver = new FolderPreviewGlass.MiddleRadius(type);
            gradient.setCornerRadius(62);
            assertEquals(62,resolver.resolve(image,80),0);
            gradient.setCornerRadius(0);
            assertEquals(80,resolver.resolve(image,80),0);
            assertEquals(60,resolver.resolve(image,Float.NaN),0);
            assertEquals(60,resolver.resolve(image,Float.POSITIVE_INFINITY),0);
        }
    }

    @SuppressWarnings("deprecation")
    @Test public void missingImageAndClipRadiusReadTheMiddleDimensionOnce() {
        var folder = new Flexible();
        Resources base = folder.getResources();
        int[] lookups = {0};
        var resources = new Resources(base.getAssets(),base.getDisplayMetrics(),base.getConfiguration()) {
            @Override public int getIdentifier(String name,String type,String pkg) {
                if (!"middle_folder_bg_radius".equals(name)) return super.getIdentifier(name,type,pkg);
                assertEquals("com.android.launcher",pkg);
                assertEquals("dimen",type);
                lookups[0]++;
                return 123;
            }
            @Override public int getDimensionPixelSize(int id) {
                return id==123 ? 57 : super.getDimensionPixelSize(id);
            }
        };
        ImageView image = new ImageView(folder.getContext()) {
            @Override public Resources getResources() { return resources; }
        };
        folder.addView(image);
        image.layout(0,0,196,514);
        var resolver = new FolderPreviewGlass.MiddleRadius(Flexible.class);
        assertEquals(57,resolver.resolve(image,0),0);
        assertEquals(57,resolver.resolve(image,0),0);
        assertEquals(1,lookups[0]);
        folder.radius = 72;
        assertEquals(72,resolver.resolve(image,0),0);
    }
}
