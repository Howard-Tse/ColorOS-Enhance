package dev.howard.colorosenhance.controlcenter;

import android.os.Looper;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import io.github.libxposed.api.XposedInterface;

/** The horizontal spring registers pager children and a separate list of extra views.
 * Card hosts are siblings of the panel, so only the extra list can include them. */
final class FreeTileSlide {
    private final Constructor<?> triple;
    private final Method first,second,third;

    // Resolve the ROM's own Kotlin types, which can be in another class loader.
    FreeTileSlide(Class<?> type) throws ReflectiveOperationException {
        triple=type.getConstructor(Object.class,Object.class,Object.class);
        first=type.getMethod("getFirst");
        second=type.getMethod("getSecond");
        third=type.getMethod("getThird");
    }

    static void install(ControlCenterModule module,Class<?> component,Collection<ControlCenterSession> sessions) {
        XposedInterface.HookHandle hook=null;
        try {
            var method=NativeControlCenter.method(component,"getExtraAnimationViews");
            var slide=new FreeTileSlide(method.getReturnType());
            hook=module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                Object original=chain.proceed();
                if (original==null || Looper.myLooper()!=Looper.getMainLooper()) return original;
                for (var session:sessions) {
                    if (session.component==chain.getThisObject() && session.free!=null)
                        return session.free.slideTargets(slide,original);
                }
                return original;
            });
            module.deoptimize(method);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            if (hook!=null) hook.unhook();
        }
    }

    // Keep the two native animation groups intact. Never retain a registered list
    // across gestures, since hosts can be exchanged, removed or rebound.
    Object include(Object original,Collection<FreeTileSurface> hosts) {
        if (hosts.isEmpty()) return original;
        try {
            if (!(first.invoke(original) instanceof List<?> views)) return original;
            ArrayList<Object> targets=null;
            for (var host:hosts) {
                var target=host.target;
                if (!target.isAttachedToWindow() || (targets==null?views:targets).contains(target)) continue;
                if (targets==null) targets=new ArrayList<>(views);
                targets.add(target);
            }
            if (targets!=null)
                return triple.newInstance(targets,second.invoke(original),third.invoke(original));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            // Keep the ROM result when the extra-view protocol is unavailable.
        }
        return original;
    }
}
