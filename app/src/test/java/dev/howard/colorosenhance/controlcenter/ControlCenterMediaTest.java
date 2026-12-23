package dev.howard.colorosenhance.controlcenter;

import dev.howard.colorosenhance.SettingsCatalog;
import dev.howard.colorosenhance.SettingsCoordinator;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import static dev.howard.colorosenhance.controlcenter.ControlCenterConfig.*;
import static org.junit.Assert.*;

public class ControlCenterMediaTest {
    @Test public void waveIsOptInAndRequiresWideMediaInBothSettingsSurfaces() {
        var item = SettingsCatalog.find(GROUP).items().stream().filter(i -> MEDIA_WAVE.equals(i.key())).findFirst().orElseThrow();
        assertFalse(item.visible(Map.of()));
        assertTrue(item.visible(Map.of(MEDIA_RESIZE,true)));
        assertTrue(SettingsCoordinator.validValue(GROUP,MEDIA_WAVE,true));
        assertFalse(SettingsCoordinator.validValue(GROUP,MEDIA_WAVE,1));
        assertFalse(from(Map.of("enabled",true,MEDIA_RESIZE,true)).waveEnabled());
        assertFalse(from(Map.of("enabled",true,MEDIA_WAVE,true)).waveEnabled());
        assertFalse(from(Map.of(MEDIA_RESIZE,true,MEDIA_WAVE,true)).waveEnabled());
        for (int style : List.of(GRADIENT,SIDE_ART,FULL_ART)) for (boolean material : List.of(true,false))
            assertTrue(from(Map.of("enabled",true,MEDIA_RESIZE,true,MEDIA_STYLE,style,
                    MEDIA_SYSTEM_BACKGROUND,material,MEDIA_WAVE,true)).waveEnabled());
    }
    record Span(int col, int row) {
        int getColSpan() { return col; }
        int getRowSpan() { return row; }
    }
    static final Span SMALL = new Span(2, 2), LARGE = new Span(4, 2);
    record Data(List<Span> allowed) {
        List<Span> getAllValidSize() { return allowed; }
    }
    static class Holder {
        boolean isPersonalArea = true, realResizable, edit, enabled;
        Span current = SMALL;
        Data data = new Data(List.of(LARGE, SMALL));
        void setEditMode(boolean value) { edit = value; }
        boolean isEditMode() { return edit; }
        void setEnableResize(boolean value) { enabled = realResizable = value; }
        boolean getEnableResize() { return enabled; }
        void bindData(Data value) { data = value; }
        Data getGridData() { return data; }
        Span getCurrRealSize() { return current; }
    }

    @Test public void optInRequiresMasterButNoOtherLayoutChanges() {
        assertFalse(from(Map.of()).wideMedia());
        assertFalse(from(Map.of(MEDIA_RESIZE,true)).wideMedia());
        assertFalse(from(Map.of("enabled",true)).wideMedia());
        assertFalse(from(Map.of("enabled",true, MEDIA_RESIZE,1)).wideMedia());
        var config = from(Map.of("enabled",true, MEDIA_RESIZE,true));
        assertTrue(config.wideMedia());
        assertFalse(config.vertical(false));
        assertFalse(config.vertical(true));
        assertTrue(SettingsCoordinator.validValue(GROUP, MEDIA_RESIZE, true));
        var item = SettingsCatalog.find(GROUP).items().stream().filter(i -> MEDIA_RESIZE.equals(i.key())).findFirst().orElseThrow();
        assertFalse(item.defaultFlag());
        assertTrue(item.visible(Map.of("vertical_portrait",true)));
    }

    @Test public void editorOnlyEnablesSupportedMediaAndReleasesOnExit() throws Exception {
        var editor = new ControlCenterMedia.Editor(Holder.class);
        Holder h = new Holder();
        assertFalse(editor.update(h, true));
        h.setEditMode(true);
        assertFalse(editor.update(h, false));
        assertTrue(editor.update(h, true));
        assertSame(SMALL, editor.sizes.small());
        assertSame(LARGE, editor.sizes.large());
        h.current = LARGE;
        h.setEnableResize(false); // recycled by OEM adapter
        assertTrue(editor.update(h, true));
        h.setEditMode(false);
        assertFalse(editor.update(h, true));
        assertFalse(h.enabled);
        assertSame(LARGE, h.current);
    }

    @Test public void stylesAreOptInAndValidatedByBothSettingsAndRuntime() {
        var item = SettingsCatalog.find(GROUP).items().stream().filter(i -> MEDIA_STYLE.equals(i.key())).findFirst().orElseThrow();
        assertEquals(List.of("封面渐变","左侧大封面","全幅封面"), item.options());
        assertFalse(item.visible(Map.of()));
        assertTrue(item.visible(Map.of(MEDIA_RESIZE,true)));
        for (int mode : new int[]{GRADIENT,SIDE_ART,FULL_ART}) {
            assertTrue(SettingsCoordinator.validValue(GROUP,MEDIA_STYLE,mode));
            assertEquals(mode,from(Map.of(MEDIA_STYLE,mode)).mediaStyle());
            assertEquals(mode,item.selectedOption(Map.of(MEDIA_STYLE,mode)));
        }
        assertFalse(SettingsCoordinator.validValue(GROUP,MEDIA_STYLE,3));
        assertEquals(GRADIENT,from(Map.of(MEDIA_STYLE,3)).mediaStyle());
        assertEquals(GRADIENT,from(Map.of(MEDIA_STYLE,"1")).mediaStyle());
    }

    @Test public void systemMaterialIsOptionalAndIndependentOfLayout() {
        var item = SettingsCatalog.find(GROUP).items().stream()
                .filter(i -> MEDIA_SYSTEM_BACKGROUND.equals(i.key())).findFirst().orElseThrow();
        assertFalse(item.visible(Map.of()));
        assertTrue(item.visible(Map.of(MEDIA_RESIZE,true)));
        assertFalse(item.checked(Map.of()));
        assertFalse(from(Map.of()).mediaSystemBackground());
        assertTrue(SettingsCoordinator.validValue(GROUP,MEDIA_SYSTEM_BACKGROUND,true));
        assertFalse(SettingsCoordinator.validValue(GROUP,MEDIA_SYSTEM_BACKGROUND,1));
        var config = from(Map.of(MEDIA_STYLE,FULL_ART,MEDIA_SYSTEM_BACKGROUND,true));
        assertTrue(config.mediaSystemBackground());
        assertEquals(FULL_ART,config.mediaStyle());
        assertFalse(config.wideMedia());
    }

    @Test public void liveDisableRespectsANativelyEnabledHandle() throws Exception {
        var editor = new ControlCenterMedia.Editor(Holder.class);
        Holder h = new Holder();
        h.setEditMode(true);
        assertTrue(editor.update(h, true));
        assertFalse(editor.update(h, false));
        assertFalse(h.enabled);
        h.setEnableResize(true);
        assertTrue(editor.update(h,true));
        assertFalse(editor.update(h,false));
        assertTrue(h.enabled);
    }

    @Test public void lowerAreaAndUnrecognizedGridsRetainNativeBehavior() throws Exception {
        var editor = new ControlCenterMedia.Editor(Holder.class);
        Holder h = new Holder();
        h.setEditMode(true);
        h.isPersonalArea = false;
        assertFalse(editor.update(h,true));
        h.isPersonalArea = true;
        h.current = new Span(1,2);
        assertFalse(editor.update(h,true));
        h.current = SMALL;
        for (var sizes : List.of(List.of(SMALL),List.of(SMALL, new Span(4,1)),
                List.of(SMALL,SMALL),List.of(SMALL,LARGE,new Span(1,1)))) {
            h.bindData(new Data(sizes));
            assertFalse(editor.update(h,true));
        }
        h.bindData(null);
        assertFalse(editor.update(h,true));
        assertFalse(h.enabled);
    }

    @Test(expected=NoSuchMethodException.class) public void unsupportedFirmwareIsRejectedBeforeHooking() throws Exception {
        new ControlCenterMedia.Editor(Object.class);
    }
}
