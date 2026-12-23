package dev.howard.colorosenhance.dock;

import android.animation.Animator;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Installed only in the guarded main Launcher process. No dependency on Quickstep crop hooks. */
public final class DockHooks {
    private static final String PREFIX="com.android.launcher3.";
    private final XposedModule module;
    private final ClassLoader loader;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final IdentityHashMap<View,DockHost> hosts=new IdentityHashMap<>();
    private final DockDepthLayer depthLayer=new DockDepthLayer();
    private boolean depthAttempted, backAttempted;
    private final Runnable update=this::refresh;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,k)->{
        main.removeCallbacks(update);
        main.post(update);
    };
    private volatile DockConfig config=new DockConfig(Map.of());
    private Method content;
    private Field background;
    private DockHooks(XposedModule module,ClassLoader loader) {
        this.module=module; this.loader=loader;
        prefs=module.getRemotePreferences(DockOption.GROUP);
    }

    public static void install(XposedModule module,ClassLoader loader) {
        var hooks=new ArrayList<HookHandle>();
        try {
            DockHooks dock=new DockHooks(module,loader);
            dock.install(hooks);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            for(HookHandle hook:hooks) hook.unhook();
            DiagnosticReporter.unavailable(DiagnosticPoint.DOCK,failure);
        }
    }
    private void refresh() {
        try {config=new DockConfig(prefs.getAll());}
        catch (RuntimeException unavailable) {config=new DockConfig(Map.of());}
        if (!depthAttempted && config.enabled && config.curved() &&
                config.on(DockOption.LIVE) && config.on(DockOption.COMPOSITOR)) {
            depthAttempted=true;
            installDepthLayer();
            if (!hosts.isEmpty()) installSeparateBack(hosts.keySet().iterator().next());
        }
        for (var h:hosts.values()) h.bind(config);
        if (!config.enabled) {
            DiagnosticReporter.report(DiagnosticPoint.DOCK, State.NATIVE);
            DiagnosticReporter.report(DiagnosticPoint.DOCK_MATERIAL, State.NATIVE);
        } else if (hosts.isEmpty()) DiagnosticReporter.report(DiagnosticPoint.DOCK, State.WAITING);
    }
    private Class<?> type(String name) throws ClassNotFoundException {return Class.forName(PREFIX+name,false,loader);}
    private static Method method(Class<?> owner,String name,Class<?>... params) throws NoSuchMethodException {
        Method m=owner.getDeclaredMethod(name,params);
        if (m.getReturnType()!=void.class || Modifier.isStatic(m.getModifiers())) throw new NoSuchMethodException(name);
        return m;
    }

    private void install(ArrayList<HookHandle> hooks) throws ReflectiveOperationException {
        Class<?> seat=type("OplusHotseat");
        if (!ViewGroup.class.isAssignableFrom(seat)) throw new NoSuchMethodException("Hotseat");
        content=seat.getMethod("getShortcutsAndWidgets");
        background=seat.getDeclaredField("mDockerBackgroundDrawable");
        if (!ViewGroup.class.isAssignableFrom(content.getReturnType()) || background.getType()!=Drawable.class ||
                Modifier.isStatic(background.getModifiers()) || Modifier.isFinal(background.getModifiers()))
            throw new NoSuchFieldException("Dock layout");
        background.setAccessible(true);
        Method attach=method(seat,"onAttachedToWindow");
        Method layout=method(seat,"onLayout",boolean.class,int.class,int.class,int.class,int.class);
        Method draw=method(seat,"onDraw",Canvas.class);
        Method dispatch=method(type("Hotseat"),"dispatchDraw",Canvas.class);
        hooks.add(module.hook(attach).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
            Object result=chain.proceed();
            ViewGroup v=(ViewGroup)chain.getThisObject();
            if(!hosts.containsKey(v) && content.invoke(v) instanceof ViewGroup row && row.getParent()==v) {
                DockHost h=new DockHost(v,row,loader,depthLayer);
                hosts.put(v,h);
                v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View view) {}
                    @Override public void onViewDetachedFromWindow(View view) {
                        v.removeOnAttachStateChangeListener(this);
                        hosts.remove(v);
                        h.release();
                    }
                });
                installSeparateBack(v);
                h.bind(config);
            }
            return result;
        }));
        hooks.add(module.hook(layout).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
            Object result=chain.proceed();
            DockHost h=hosts.get(chain.getThisObject());
            if(h!=null && config.enabled) h.layout();
            return result;
        }));
        hooks.add(module.hook(draw).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
            DockHost h=hosts.get(chain.getThisObject());
            if (h==null || !h.active()) return chain.proceed();
            Drawable original=(Drawable)background.get(h.seat);
            if (!h.paint((Canvas)chain.getArg(0),original) || original==null) return chain.proceed();
            // Suppress just the stock plate. CellLayout still draws selection and drag affordances.
            background.set(h.seat,h.silent);
            try {return chain.proceed();}
            finally {
                Drawable now=(Drawable)background.get(h.seat);
                if (now==h.silent) background.set(h.seat,original);
                else if (now!=original) original.setCallback(null);
            }
        }));
        hooks.add(module.hook(dispatch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
            DockHost h=hosts.get(chain.getThisObject());
            if(h==null || !h.movesIcons()) return chain.proceed();
            Canvas canvas=(Canvas)chain.getArg(0);
            int saved=canvas.save();
            try {
                h.transformIcons(canvas);
                return chain.proceed();
            } finally {canvas.restoreToCount(saved);}
        }));
        DiagnosticReporter.report(DiagnosticPoint.DOCK,State.INSTALLED);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        refresh();
        installAnimation();
        installScenes();
        installIconBounds();
        installIconFrames();
    }

    private void installDepthLayer() {
        if (android.os.Build.VERSION.SDK_INT!=37) return;
        HookHandle blur=null,depth=null;
        try {
            var methods=DockDepthLayer.Methods.resolve(type("uioverrides.states.OplusDepthController"),
                    Class.forName("com.oplus.graphics.OplusBlurManager",false,loader),
                    Class.forName("com.oplus.graphics.OplusBlurParam",false,loader));
            ThreadLocal<Boolean> inDepth=new ThreadLocal<>();
            blur=module.hook(methods.blur()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                if (depthLayer.active() && Boolean.TRUE.equals(inDepth.get())) {
                    synchronized (depthLayer) {
                        var tx=(SurfaceControl.Transaction)chain.getArg(0);
                        int radius=(Integer)chain.getArg(2);
                        var dest=depthLayer.target(tx,(SurfaceControl)chain.getArg(1),radius);
                        if (dest!=null) {
                            try {
                                Object result=chain.proceed(new Object[]{tx,dest,radius,chain.getArg(3)});
                                depthLayer.routed();
                                return result;
                            } catch (Throwable error) {
                                depthLayer.fail();
                                throw error;
                            }
                        }
                    }
                }
                return chain.proceed();
            });
            depth=module.hook(methods.depth()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                if (!depthLayer.active() || inDepth.get()!=null) return chain.proceed();
                inDepth.set(true);
                try { return chain.proceed(); }
                finally { inDepth.remove(); }
            });
            if (!module.deoptimize(methods.depth())) throw new IllegalStateException("Launcher depth");
            depthLayer.installed();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (depth!=null) depth.unhook();
            if (blur!=null) blur.unhook();
        }
    }

    // Keep the native icon and wallpaper animators separate, so wallpaper
    // blur follows the existing -2 route and never covers the lens at -1.
    private void installSeparateBack(View seat) {
        if (backAttempted || !depthLayer.available()) return;
        backAttempted=true;
        HookHandle unified=null, start=null;
        try {
            var context=seat.getContext();
            var info=context.getPackageManager().getPackageInfo(context.getPackageName(),
                    android.content.pm.PackageManager.PackageInfoFlags.of(0));
            if (!DockDepthLayer.BackMethods.supported(info.packageName,info.getLongVersionCode())) return;
            var methods=DockDepthLayer.BackMethods.resolve(
                    Class.forName("com.android.quickstep.d",false,loader),
                    Class.forName("[Landroid.view.RemoteAnimationTarget;",false,loader),
                    Class.forName("android.view.IRemoteAnimationFinishedCallback",false,loader),
                    type("uioverrides.states.blurdrawable.RenderEffectManager$Companion"));
            if (!module.deoptimize(methods.start())) return;
            // Predictive back has one selector. A conventional app close has
            // two direct queries, for initial blur and the wallpaper animator.
            DockHomeReturn close=new DockHomeReturn();
            AtomicReference<Thread> setup=new AtomicReference<>();
            unified=module.hook(methods.unified()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if (!depthLayer.active()) return result;
                if (close.separate()) return false;
                if (setup.get()!=Thread.currentThread() ||
                        !methods.direct(Thread.currentThread().getStackTrace())) return result;
                setup.set(null);
                if (Boolean.TRUE.equals(result)) android.util.Log.i("ColorOSEnhanceDock","back blur=separate");
                return false;
            });
            start=module.hook(methods.start()).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Thread caller=Thread.currentThread();
                if (!depthLayer.active() || !setup.compareAndSet(null,caller)) return chain.proceed();
                try { return chain.proceed(); }
                finally { setup.compareAndSet(caller,null); }
            });
            close.install(module,loader,depthLayer,methods.unified());
        } catch (android.content.pm.PackageManager.NameNotFoundException | ReflectiveOperationException |
                 RuntimeException | LinkageError unavailable) {
            if (start!=null) start.unhook();
            if (unified!=null) unified.unhook();
        }
    }

    private record IconFrame(View icon,RectF bounds) {}
    private final AtomicReference<IconFrame> pendingIcon=new AtomicReference<>();
    private final Runnable deliverIcon=()->{
        IconFrame sample=pendingIcon.getAndSet(null);
        if (sample==null || !config.enabled) return;
        if (sample.icon.getParent() instanceof ViewGroup row && row.getParent() instanceof ViewGroup seat) {
            DockHost host=hosts.get(seat);
            if (host!=null) host.iconFrame(sample.icon,sample.bounds);
        }
    };

    private void returnFrame(Object view,Object rect) {
        if (!(view instanceof View icon) || !(rect instanceof RectF bounds) || bounds.isEmpty()) return;
        // The spring runs on the animation thread and reuses its RectF.
        if (pendingIcon.getAndSet(new IconFrame(icon,new RectF(bounds)))==null) {
            if (Looper.myLooper()==main.getLooper()) deliverIcon.run();
            else main.post(deliverIcon);
        }
    }

    // Observe the home-space spring before Launcher branches into a surface
    // transaction or a FloatingIconView. Neither hook drives the animator.
    private void installIconFrames() {
        try {
            Class<?> spring=type("anim.engine.creator.SwipeToHomeAnimCreator$Companion$buildSpringAnimation$7");
            Method update=method(spring,"onUpdate",RectF.class,float.class,float.class,float.class,float.class,float.class);
            Field factory=spring.getDeclaredField("$homeAnimationFactory");
            factory.setAccessible(true);
            Method target=factory.getType().getMethod("n");
            if (target.getReturnType()!=View.class || Modifier.isStatic(target.getModifiers()))
                throw new NoSuchMethodException("spring target");
            module.hook(update).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if (config.enabled && !depthLayer.active()) {
                    Object owner=factory.get(chain.getThisObject());
                    if (owner!=null) returnFrame(target.invoke(owner),chain.getArg(0));
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            DiagnosticReporter.detail(DiagnosticPoint.DOCK,State.PARTIAL,"no home spring");
        }
        try {
            Class<?> icon=type("views.FloatingIconView");
            Method update=method(icon,"update",RectF.class,float.class,float.class,float.class,java.util.function.Supplier.class);
            Field source=icon.getDeclaredField("mOriginalIcon"),opening=icon.getDeclaredField("mIsOpening");
            if (source.getType()!=View.class || opening.getType()!=boolean.class)
                throw new NoSuchFieldException("floating icon");
            source.setAccessible(true);
            opening.setAccessible(true);
            module.hook(update).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                Object owner=chain.getThisObject();
                if (config.enabled && !depthLayer.active() && !opening.getBoolean(owner))
                    returnFrame(source.get(owner),chain.getArg(0));
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            DiagnosticReporter.detail(DiagnosticPoint.DOCK,State.PARTIAL,"no floating icon frames");
        }
    }

    private volatile DockHost.Opening opening;

    private boolean installLaunchSpring() {
        if (android.os.Build.VERSION.SDK_INT<37) return false;
        try {
            Class<?> spring=type("anim.OplusLauncherAppTransitionHelper$startAppLaunchWindowAnim$10");
            Method update=method(spring,"onUpdate",RectF.class,float.class,float.class,float.class,float.class,float.class);
            Field start=spring.getDeclaredField("$startRect");
            if (start.getType()!=RectF.class || Modifier.isStatic(start.getModifiers()))
                throw new NoSuchFieldException("launch origin");
            start.setAccessible(true);
            module.hook(update).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                DockHost.Opening launch=opening;
                if (launch!=null && config.enabled && start.get(chain.getThisObject()) instanceof RectF origin
                        && chain.getArg(0) instanceof RectF frame) launch.project(origin,frame);
                return chain.proceed();
            });
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            DiagnosticReporter.detail(DiagnosticPoint.DOCK,State.PARTIAL,"no launch spring");
            return false;
        }
    }

    private void installIconBounds() {
        try {
            Method bounds=type("views.FloatingIconView").getDeclaredMethod("getLocationBoundsForView",
                    type("Launcher"),View.class,boolean.class,RectF.class,Rect.class);
            if (!Modifier.isStatic(bounds.getModifiers()) || bounds.getReturnType()!=void.class)
                throw new NoSuchMethodException("floating icon bounds");
            boolean project=installLaunchSpring();
            module.hook(bounds).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                // Opening and touch queries already include the icon's transform.
                if (Looper.myLooper()==main.getLooper() && config.enabled &&
                        chain.getArg(1) instanceof View icon && chain.getArg(3) instanceof RectF out &&
                        icon.getParent() instanceof ViewGroup row && row.getParent() instanceof ViewGroup seat) {
                    DockHost host=hosts.get(seat);
                    if (host!=null && host.launcher==chain.getArg(0)) {
                        if (Boolean.FALSE.equals(chain.getArg(2))) host.returnTarget(icon,out);
                        else if (project) opening=host.launchTarget(icon,out);
                    }
                }
                return result;
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            DiagnosticReporter.detail(DiagnosticPoint.DOCK,State.PARTIAL,"no floating icon bounds");
        }
    }

    private void installAnimation() {
        boolean lock=false;
        try {
            Method sleep=method(type("uioverrides.states.OplusDepthController"),"markKeyguardGoingToSleepReceived");
            module.hook(sleep).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                Object controller=chain.getThisObject();
                if (Looper.myLooper()==main.getLooper()) sleep(controller);
                else main.post(()->sleep(controller));
                return result;
            });
            lock=true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
        try {
            Class<?> workspace=type("OplusWorkspace");
            Method getter=workspace.getMethod("getDismissKeyguardAnimSet");
            if (!Animator.class.isAssignableFrom(getter.getReturnType())) throw new NoSuchMethodException("unlock animator");
            Method unlock=null;
            for(Method m:workspace.getDeclaredMethods()) {
                if(!m.getName().equals("doUnlockAnim") || m.getParameterCount()!=1 || m.isSynthetic()
                        || m.getReturnType()!=void.class || Modifier.isStatic(m.getModifiers())) continue;
                if (workspace.getMethod("onScreenLockStateChange",m.getParameterTypes()[0]).getReturnType()!=boolean.class)
                    continue;
                if (unlock!=null) throw new NoSuchMethodException("ambiguous unlock");
                unlock=m;
            }
            if(unlock==null) throw new NoSuchMethodException("doUnlockAnim");
            module.hook(unlock).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                Object result=chain.proceed();
                if(config.enabled) {
                    Object ws=chain.getThisObject();
                    for(var h:hosts.values()) if(h.workspace==ws) h.unlock((Animator)getter.invoke(ws));
                }
                return result;
            });
            DiagnosticReporter.report(DiagnosticPoint.DOCK_MOTION,lock?State.INSTALLED:State.PARTIAL);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if(lock) DiagnosticReporter.report(DiagnosticPoint.DOCK_MOTION,State.PARTIAL);
            else DiagnosticReporter.unavailable(DiagnosticPoint.DOCK_MOTION,error);
        }
    }

    private void sleep(Object controller) {
        if (config.enabled) for (var h:hosts.values()) h.sleep(controller);
    }

    private void installScenes() {
        try {
            Class<?> launcher=type("Launcher"), state=type("statemanager.BaseState");
            Method start=method(launcher,"onStateSetStart",state,state);
            Method finish=method(launcher,"onStateSetEnd",type("LauncherState"));
            for (Method m:new Method[]{start,finish}) {
                module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain->{
                    Object result=chain.proceed();
                    if(config.enabled) for(DockHost h:hosts.values())
                        if(h.launcher==chain.getThisObject()) h.scene(chain.getArg(m==start?1:0),m==start);
                    return result;
                });
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            DiagnosticReporter.detail(DiagnosticPoint.DOCK,State.PARTIAL,"no state callbacks");
        }
    }
}
