package dev.howard.colorosenhance.dock;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import java.util.ArrayList;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36, qualifiers="560dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FolderIconRimsTest {
    static class Manager {
        ViewGroup mIcon;
        float mIntrinsicIconSize = 196;
        void drawParams(Canvas c, int page, ArrayList<?> items, Boolean snapshot) {}
    }
    static class Big extends Manager {
        @Override void drawParams(Canvas c, int page, ArrayList<?> items, Boolean snapshot) {}
    }
    static class Slot {
        float transX = 34, transY = 34, scale = 2/3f;
        boolean hidden;
        int alpha = 255;
        Drawable drawable = new ColorDrawable(Color.BLUE);
    }
    static class Grid extends Slot {}

    @Test public void missingFieldsAndOverridesAreUnsupported() {
        assertThrows(NoSuchFieldException.class, () -> new FolderIconRims(Manager.class,Big.class,Object.class));
        assertThrows(NoSuchMethodException.class, () -> new FolderIconRims(Manager.class,Object.class,Slot.class));
    }

    @Test public void followsSlotsBeforeBadgesAndSkipsNestedPreviewsAndSnapshots() throws Exception {
        try (var scenario = Robolectric.buildActivity(Activity.class).setup()) {
            var workspace = new FrameLayout(scenario.get());
            var folder = new FrameLayout(scenario.get());
            workspace.addView(folder,514,514);
            scenario.get().setContentView(workspace);
            workspace.layout(0,0,1000,1200);
            folder.layout(0,0,514,514);
            var api = new FolderIconRims(Manager.class,Big.class,Slot.class);
            var big = new Big();
            big.mIcon = folder;
            var small = new Manager();
            small.mIcon = folder;
            var icon = new DesktopGlassTest.Icon();
            icon.layout(0,0,290,318);
            var rim = new DesktopRim.Icons(icon.getClass()).resolve(icon,null,DiagnosticPoint.FOLDER_ICON_RIM);
            var slots = new ArrayList<Slot>();
            for (int i=0;i<9;i++) {
                var slot = i==8 ? new Grid() : new Slot();
                slot.transX += (i%3)*157;
                slot.transY += (i/3)*157;
                slots.add(slot);
            }
            var node = new RenderNode("large preview");
            node.setPosition(0,0,514,514);
            Canvas c = node.beginRecording(514,514);
            c.drawColor(Color.DKGRAY);
            api.draw(big,c,slots,false,workspace,rim);
            assertEquals(1,c.getSaveCount());
            Paint p = new Paint();
            p.setColor(Color.RED);
            c.drawCircle(470,42,26,p);
            node.endRecording();
            Bitmap image = DesktopBevelTest.pixels(node,514,514);
            for (int i=0;i<9;i++) {
                int x=100+i%3*157, y=34+i/3*157;
                assertEquals(i==8, image.getPixel(x,y+1)==Color.DKGRAY);
                assertEquals(Color.DKGRAY,image.getPixel(x,y+30));
                assertEquals(Color.DKGRAY,image.getPixel(x,y-1));
            }
            assertEquals(Color.RED,image.getPixel(470,35));
            assertNull(rim.getCallback());
            c = node.beginRecording(514,514);
            c.drawColor(Color.DKGRAY);
            api.draw(big,c,slots,true,workspace,rim);
            api.draw(small,c,slots,false,workspace,rim);
            api.draw(big,c,slots,false,folder,rim);
            slots.get(0).hidden=true;
            slots.get(1).alpha=100;
            slots.get(2).drawable=null;
            slots.get(3).scale=Float.NaN;
            slots.get(4).scale=.1f;
            slots.get(5).transX=-1;
            slots.get(6).transY=500;
            slots.set(7,null);
            api.draw(big,c,slots,false,workspace,rim);
            node.endRecording();
            image = DesktopBevelTest.pixels(node,514,514);
            for (int i=0;i<9;i++)
                assertEquals(Color.DKGRAY,image.getPixel(100+i%3*157,35+i/3*157));
        }
    }
}
