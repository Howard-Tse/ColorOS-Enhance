package dev.howard.colorosenhance.dock;

import android.content.res.Configuration;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Use the same hardware features as Launcher. A wide window can also be an unfolded phone. */
enum DockDevice {
    PHONE, TABLET, FOLD;

    static final DockDevice CURRENT=detect();

    private static DockDevice detect() {
        try {
            return resolve(Class.forName("com.oplus.content.OplusFeatureConfigManager"));
        } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
            return PHONE;
        }
    }

    static DockDevice resolve(Class<?> type) {
        try {
            Method get=type.getMethod("getInstance");
            Method has=type.getMethod("hasFeature",String.class);
            if (!Modifier.isStatic(get.getModifiers()) || get.getReturnType()!=type ||
                    Modifier.isStatic(has.getModifiers()) || has.getReturnType()!=boolean.class) return PHONE;
            Object manager=get.invoke(null);
            if (manager==null) return PHONE;
            if ((boolean)has.invoke(manager,"oplus.hardware.type.fold")) return FOLD;
            if ((boolean)has.invoke(manager,"oplus.hardware.type.tablet")) return TABLET;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return PHONE;
        }
        return PHONE;
    }

    // Hardware is process-wide. The same Launcher window can move between the two panels.
    // Require a large, non-long primary window and matching measured bounds. A landscape
    // cover display, a virtual display or a stale configuration must keep the phone path.
    DockDevice profile(View seat) {
        if (this!=FOLD) return this;
        View root=seat.getRootView();
        Display display=root.getDisplay();
        if (display==null || display.getDisplayId()!=Display.DEFAULT_DISPLAY) return PHONE;
        var resources=root.getResources();
        Configuration config=resources.getConfiguration();
        if (config.smallestScreenWidthDp<600 ||
                (config.screenLayout & Configuration.SCREENLAYOUT_LONG_MASK)==Configuration.SCREENLAYOUT_LONG_YES)
            return PHONE;
        float density=resources.getDisplayMetrics().density;
        return density>0 && Math.min(root.getWidth(),root.getHeight())>=Math.round(600*density) ? TABLET : PHONE;
    }

    boolean supportsWindow(int width,int height) {
        return width>0 && height>0 && (width<height || this==TABLET && width>height);
    }

    boolean supportsRotation(int rotation) {
        return rotation==Surface.ROTATION_0 ||
                this==TABLET && rotation>=Surface.ROTATION_90 && rotation<=Surface.ROTATION_270;
    }
}
