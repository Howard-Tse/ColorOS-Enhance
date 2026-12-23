package dev.howard.colorosenhance.dock;

import static org.junit.Assert.*;

import android.app.Application;
import android.util.FloatProperty;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=36,application=Application.class)
public class DockHomeReturnTest {
    enum Mode { REMOTE_CLOSE_TO_HOME, PREDICTIVE_BACK_TO_HOME, SWIPE_TO_HOME, REMOTE_CLOSE_TO_RECENTS }
    static class Animation { Mode q; }
    static class ConfigFlags { boolean a,b; }
    static class Manager { void i(Animation anim,boolean opening,ConfigFlags config) {} }
    static class IconAnimator { FloatProperty<?> e() {return Props.h;} }
    static class Wrong { static FloatProperty<?> e() {return Props.h;} }
    static class Property extends FloatProperty<Object> {
        Property() {super("ICON_BLUR");}
        public Float get(Object obj) {return 0f;}
        public void setValue(Object obj,float v) {}
    }
    static class Props { static final Property g=new Property(), h=new Property(); }
    static class Aliased { static final Property g=Props.g,h=g; }
    static class Effects { static boolean isUniRenderOpen() {return true;} }

    private DockHomeReturn.Binding binding() throws Exception {
        return DockHomeReturn.Binding.resolve(Manager.class,Animation.class,ConfigFlags.class,IconAnimator.class,Props.class);
    }

    @Test public void onlyNormalCloseToHomeMayUseTheSplitLayer() throws Exception {
        var b=binding();
        var a=new Animation();
        var flags=new ConfigFlags();
        assertFalse(b.matches(a,false,flags));
        for (Mode mode:Mode.values()) {
            a.q=mode;
            assertEquals(mode==Mode.REMOTE_CLOSE_TO_HOME,b.matches(a,false,flags));
            assertFalse(b.matches(a,true,flags));
        }
        a.q=Mode.REMOTE_CLOSE_TO_HOME;
        flags.a=true;
        assertFalse(b.matches(a,false,flags));
        flags.a=false;
        flags.b=true;
        assertFalse(b.matches(a,false,flags));
        assertFalse(b.matches(a,false,null));
    }

    @Test public void onlyReplaceTheCombinedPropertyDuringSetup() throws Exception {
        var b=binding();
        var other=new Property();
        assertSame(Props.g,b.select(Props.h,true));
        assertSame(Props.h,b.select(Props.h,false));
        assertSame(Props.g,b.select(Props.g,true));
        assertSame(other,b.select(other,true));
        assertNull(b.select(null,true));
    }

    @Test public void unsupportedContractsCannotEnableHalfTheAdaptation() {
        assertThrows(NoSuchMethodException.class,()->DockHomeReturn.Binding.resolve(
                Manager.class,Animation.class,ConfigFlags.class,Wrong.class,Props.class));
        assertThrows(NoSuchMethodException.class,()->DockHomeReturn.Binding.resolve(
                Manager.class,Animation.class,ConfigFlags.class,IconAnimator.class,Aliased.class));
        assertThrows(NoSuchFieldException.class,()->DockHomeReturn.Binding.resolve(
                Manager.class,Animation.class,ConfigFlags.class,IconAnimator.class,Object.class));
    }

    @Test public void bothDirectQueriesAreEligibleButScrimAndFolderAreNot() throws Exception {
        var calls=new DockDepthLayer.BackMethods(binding().start(),Effects.class.getDeclaredMethod("isUniRenderOpen"));
        var selector=new StackTraceElement(Effects.class.getName(),"isUniRenderOpen",null,1);
        var setup=new StackTraceElement(Manager.class.getName(),"i",null,1);
        var other=new StackTraceElement(Manager.class.getName(),"h",null,1);
        var nested=new StackTraceElement("com.android.launcher3.views.WorkSpaceScrimView","setIconBlurInner",null,1);
        assertTrue(calls.direct(new StackTraceElement[]{selector,setup}));
        assertFalse(calls.direct(new StackTraceElement[]{selector,nested,setup}));
        assertFalse(calls.direct(new StackTraceElement[]{selector,other,setup}));
        assertTrue(calls.direct(new StackTraceElement[]{selector,setup}));
    }
}
