package dev.howard.colorosenhance.dock;

import android.util.FloatProperty;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Launcher builds non-predictive closes in its content animator.
 * In one setup call it selects both the wallpaper animator and the property
 * that controls whether icon blur captures the wallpaper a second time. */
final class DockHomeReturn {
    private final ThreadLocal<Boolean> closing=new ThreadLocal<>();
    private DockDepthLayer.BackMethods queries;

    record Binding(Method start,Method property,Field type,Field drawer,Field predictive,
                   FloatProperty<?> combined,FloatProperty<?> icons) {
        static Binding resolve(Class<?> manager,Class<?> animation,Class<?> config,
                               Class<?> animator,Class<?> props) throws ReflectiveOperationException {
            Method start=manager.getDeclaredMethod("i",animation,boolean.class,config);
            Method property=animator.getDeclaredMethod("e");
            Field type=field(animation,"q",false);
            Field drawer=field(config,"a",false), predictive=field(config,"b",false);
            if (Modifier.isStatic(start.getModifiers()) || start.getReturnType()!=void.class ||
                    Modifier.isStatic(property.getModifiers()) || property.getReturnType()!=FloatProperty.class ||
                    !type.getType().isEnum() || drawer.getType()!=boolean.class || predictive.getType()!=boolean.class ||
                    !(field(props,"h",true).get(null) instanceof FloatProperty<?> combined) ||
                    !(field(props,"g",true).get(null) instanceof FloatProperty<?> icons) || combined==icons)
                throw new NoSuchMethodException("Launcher content blur");
            return new Binding(start,property,type,drawer,predictive,combined,icons);
        }

        private static Field field(Class<?> owner,String name,boolean shared) throws ReflectiveOperationException {
            Field field=owner.getDeclaredField(name);
            if (Modifier.isStatic(field.getModifiers())!=shared) throw new NoSuchFieldException(name);
            field.setAccessible(true);
            return field;
        }

        boolean matches(Object animation,boolean opening,Object config) throws IllegalAccessException {
            return !opening && animation!=null && config!=null && type.get(animation) instanceof Enum<?> mode &&
                    "REMOTE_CLOSE_TO_HOME".equals(mode.name()) && !drawer.getBoolean(config) && !predictive.getBoolean(config);
        }

        Object select(Object original,boolean separate) {
            return separate && original==combined ? icons : original;
        }
    }

    // Called only after the predictive hook and its package/version gate succeeded.
    void install(XposedModule module,ClassLoader loader,LauncherBuild.Home names,DockDepthLayer depth,Method unified) {
        HookHandle property=null;
        try {
            Binding b=Binding.resolve(loader.loadClass(names.manager()),loader.loadClass(names.animation()),
                    loader.loadClass(names.config()),loader.loadClass(names.animator()),loader.loadClass(names.properties()));
            if (!module.deoptimize(b.start())) return;
            queries=new DockDepthLayer.BackMethods(b.start(),unified);
            property=module.hook(b.property()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object original=chain.proceed();
                Object selected=b.select(original,depth.active() && closing.get()!=null);
                if (selected!=original) android.util.Log.i("ColorOSEnhanceDock","home close blur=separate");
                return selected;
            });
            module.hook(b.start()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                boolean match=depth.active() && b.matches(chain.getArg(0),(Boolean)chain.getArg(1),chain.getArg(2));
                boolean outer=closing.get()!=null;
                if (!match && !outer) return chain.proceed();
                if (match) closing.set(true);
                else closing.remove();
                try { return chain.proceed(); }
                finally {
                    if (outer) closing.set(true);
                    else closing.remove();
                }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (property!=null) property.unhook();
        }
    }

    boolean separate() {
        return closing.get()!=null && queries.direct(Thread.currentThread().getStackTrace());
    }
}
