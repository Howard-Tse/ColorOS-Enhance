package dev.howard.colorosenhance.dock;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.*;
import static org.junit.Assert.*;

import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.widget.FrameLayout;
import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsSearch;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesktopGlassTest {
    @Test public void controlsAreIndependentAndSearchable() {
        assertTrue(DesktopGlassHooks.read(Map.of("enabled",true)).isEmpty());
        for (var point : Set.of(ICON_RIM,FOLDER_ICON_RIM,WIDGET_RIM,FOLDER_GLASS,OPEN_FOLDER_GLASS,SUGGEST_GLASS)) {
            assertEquals(Set.of(point),DesktopGlassHooks.read(Map.of(point.key,true)));
            assertTrue(DesktopGlassHooks.read(Map.of(point.key,1)).isEmpty());
            assertEquals(DiagnosticPoint.Scope.LAUNCHER,point.scope);
            assertEquals(SearchGlass.GROUP,point.group);
            assertTrue(SettingsCatalog.find(point.group).items().stream().anyMatch(i -> i.key().equals(point.key)));
        }
        for(String text : new String[]{"应用建议","展开后的文件夹","小组件","桌面图标","大文件夹内图标"})
            assertTrue(text,SettingsSearch.search(RuntimeEnvironment.getApplication(),text).stream()
                    .anyMatch(result -> result.route().equals(SearchGlass.GROUP)));
    }

    @Test public void returningFoldersFollowEveryAncestorThroughTheWholeFade() {
        var root = new FrameLayout(RuntimeEnvironment.getApplication());
        var folder = new FrameLayout(root.getContext());
        var plate = new View(root.getContext());
        root.addView(folder);
        folder.addView(plate);
        assertFalse(root.hasWindowFocus());
        folder.setScaleX(.9f);
        folder.setScaleY(.9f);
        for (float value : new float[]{1,.99f,.97f,.12f,0,.006f,.17f,.98f,1}) {
            root.setAlpha(value);
            assertEquals(value,DesktopGlassHost.hierarchyAlpha(plate),.0001f);
        }
        folder.setAlpha(.4f);
        plate.setAlpha(.5f);
        assertEquals(.2f,DesktopGlassHost.hierarchyAlpha(plate),.0001f);
        folder.setRotationY(1f);
        assertTrue(DesktopGlassHost.hierarchyAlpha(plate)<0);
        folder.setRotationY(0);
        root.setScaleX(0);
        assertTrue(DesktopGlassHost.hierarchyAlpha(plate)<0);
    }

    @Test public void bothRectangularFoldersUseTheShortSideForRadiusValidation() {
        assertRectangularPreview(1,2,196,514);
        assertRectangularPreview(2,1,514,196);
    }

    private static void assertRectangularPreview(int x,int y,int width,int height) {
        String drawable="com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable";
        assertTrue(FolderPreviewGlass.supported(x,y,drawable));
        assertFalse(FolderPreviewGlass.supported(x,y,"android.graphics.drawable.BitmapDrawable"));
        assertTrue(DesktopLens.valid(width,height,90));
        assertTrue(DesktopLens.valid(width,height,98));
        assertFalse(DesktopLens.valid(width,height,99));
    }

    @Test public void unsupportedPreviewShapesRetainStockBackground() {
        String drawable="com.android.launcher3.uioverrides.states.blurdrawable.RenderEffectDrawable";
        assertTrue(FolderPreviewGlass.supported(1,1,drawable));
        assertTrue(FolderPreviewGlass.supported(2,2,drawable));
        assertFalse(FolderPreviewGlass.supported(0,2,drawable));
        assertFalse(FolderPreviewGlass.supported(1,3,drawable));
        assertFalse(FolderPreviewGlass.supported(3,1,drawable));
        assertFalse(FolderPreviewGlass.supported(2,0,drawable));
        assertFalse(FolderPreviewGlass.supported(2,2,"android.graphics.drawable.BitmapDrawable"));
        assertTrue(DesktopLens.valid(1132,1948,105));
        assertFalse(DesktopLens.valid(0,514,98));
        assertFalse(DesktopLens.valid(196,196,Float.NaN));
        assertFalse(DesktopLens.valid(196,196,120));
    }

    @Test public void suggestionsRequireAUniqueMatchedFourIconGrid() {
        assertTrue(DesktopCards.appIdentity("{\"cardType\":100281}"));
        assertFalse(DesktopCards.appIdentity("bad"));
        assertFalse(DesktopCards.appIdentity("{\"cardType\":82}"));
        assertFalse(DesktopCards.appIdentity("{\"cardType\":83}"));
        assertTrue(DesktopCards.iconSlot(195,196,514));
        assertTrue(DesktopCards.iconSlot(196,195,514));
        assertFalse(DesktopCards.iconSlot(195,199,514));
        assertFalse(DesktopCards.iconSlot(220,221,514));
        assertFalse(DesktopCards.iconSlot(195,196,1094));
        assertTrue(DesktopCards.eligible(2,1,1,2,4));
        assertFalse(DesktopCards.eligible(2,0,1,2,4));
        assertFalse(DesktopCards.eligible(2,1,2,2,4));
        assertFalse(DesktopCards.eligible(2,1,1,1,4));
        assertFalse(DesktopCards.eligible(2,1,1,2,3));
    }

    @Test public void suggestionBadgesDoNotAddCellsOrMakeUpForMissingIcons() {
        var grid = new FrameLayout(RuntimeEnvironment.getApplication());
        grid.layout(0,0,514,514);
        for (int i=0; i<4; i++) {
            var cell = new FrameLayout(grid.getContext());
            grid.addView(cell);
            int x=30+(i%2)*233, y=30+(i/2)*233;
            cell.layout(x,y,x+220,y+221);
            var app = new View(grid.getContext());
            cell.addView(app);
            app.layout(0,25,195,221);
            if (i==1 || i==2) {
                var overlay = new FrameLayout(grid.getContext());
                cell.addView(overlay);
                overlay.layout(25,0,220,196);
            }
        }
        assertEquals(4,DesktopCards.countSlots(grid,514,0));
        grid.getChildAt(0).setVisibility(View.INVISIBLE);
        assertEquals(3,DesktopCards.countSlots(grid,514,0));
        grid.getChildAt(0).setVisibility(View.VISIBLE);
        View extra = new View(grid.getContext());
        grid.addView(extra);
        extra.layout(30,30,225,226);
        assertEquals(5,DesktopCards.countSlots(grid,514,0));
        assertFalse(DesktopCards.eligible(2,1,1,2,5));
    }

    public record DotInfo(boolean canShowDot, boolean canShowBadgeNumber) {}

    public static class IconBase extends View {
        int calls;
        boolean visible = true;
        public boolean mForceHideDot;
        public DotInfo mDotInfo;
        IconBase(){ super(RuntimeEnvironment.getApplication()); }
        public void getIconBounds(Rect out){out.set(47,34,243,230);}
        public boolean getIconVisible(){return visible;}
        public float getItemRadius(){return 70;}
        private void clipIconCornerForDraw(Path path,RectF bounds){
            calls++;
            path.addRoundRect(bounds,70,70,Path.Direction.CW);
        }
    }
    public static class Icon extends IconBase {}

    @Test public void theActualIconMaskIsReusedAndDoesNotIncludeTheLabel() throws Exception {
        Icon v=new Icon();
        v.layout(0,0,290,318);
        var api=new DesktopRim.Icons(Icon.class);
        var rim=api.resolve(v,null);
        assertEquals(new Rect(47,34,243,230),rim.getBounds());
        assertSame(rim,api.resolve(v,rim));
        assertEquals(1,v.calls);
        v.visible=false;
        assertNull(api.resolve(v,rim));
        assertFalse(DesktopRim.validIcon(290,318,47,34,243,319,70));
        assertFalse(DesktopRim.validIcon(290,318,47,34,243,231,70));
    }

    @Test public void theEntireStrokeIsInsetFromTheSystemMask() {
        var host = new FrameLayout(RuntimeEnvironment.getApplication());
        Rect box = new Rect(613,34,1127,548);
        Path path = new Path();
        path.addRoundRect(new RectF(box),98,98,Path.Direction.CW);
        DesktopRim rim = new DesktopRim(host,box,98,path,WIDGET_RIM);
        assertTrue(rim.matches(box,98));
        assertFalse(rim.matches(box,70));
        RectF bounds = new RectF();
        path.computeBounds(bounds,true);
        assertTrue(bounds.left>box.left && bounds.top>box.top && bounds.right<box.right && bounds.bottom<box.bottom);
        assertThrows(IllegalArgumentException.class,()->new DesktopRim(host,box,98,new Path(),WIDGET_RIM));
    }
}
