package dev.lsposed.fluidcloud;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** A stock stream ends exactly once, and only after its destination can accept the drag. */
final class NotificationFolderInput {
    private final NotificationCloudFeature feature;
    private final NotificationFolderRail rail;
    private final Route edge = new Route(false), pull = new Route(true);
    private Panel panel;
    private View window;
    private int slop, top, bottom;

    NotificationFolderInput(NotificationCloudFeature feature,NotificationFolderRail rail) {
        this.feature=feature;
        this.rail=rail;
    }

    void bind(View root,View list) {
        if (window==root) return;
        window=root;
        slop=ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
        float density=root.getResources().getDisplayMetrics().density;
        top=Math.round(80*density);
        bottom=Math.round(24*density);
        edge.install(root,"dispatchTouchEvent");
        panel=null;
        try {
            Object target=Reflect.field(list.getClass(),"mNotificationPanelController",Object.class).get(list);
            if (target!=null) {
                panel=new Panel(target);
                pull.install(target,"handleExternalTouch");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            feature.failure("Folder pull unavailable, keeping native shade drag",unavailable);
        }
    }

    private static final class Panel {
        final Object target;
        final Method tracking;
        final Field fraction, spring, over;
        Panel(Object target) throws ReflectiveOperationException {
            this.target=target;
            Class<?> type=target.getClass();
            tracking=Reflect.method(type,"isTracking",boolean.class);
            fraction=Reflect.field(type,"mExpandedFraction",float.class);
            spring=Reflect.field(type,"mIsSpringBackAnimation",boolean.class);
            over=Reflect.field(type,"mOverExpansion",float.class);
        }
        boolean collapsed() {
            try { return fraction.getFloat(target)<.02f; }
            catch (IllegalAccessException | RuntimeException unavailable) { return false; }
        }
        boolean ready(boolean dragging) {
            try {
                return fraction.getFloat(target)>=.985f && Boolean.valueOf(dragging).equals(tracking.invoke(target))
                        && (dragging || !spring.getBoolean(target) && Math.abs(over.getFloat(target))<.5f);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
        }
    }

    private final class Route {
        final boolean fromTop;
        Method installed;
        Object owner;
        boolean candidate, owned, started;
        float x,y;

        Route(boolean fromTop) { this.fromTop=fromTop; }

        void install(Object target,String name) {
            owner=null;
            try {
                Method method=Reflect.method(target.getClass(),name,boolean.class,MotionEvent.class);
                if (!method.equals(installed)) {
                    feature.module.hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(this::dispatch);
                    installed=method;
                }
                owner=target;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                feature.failure("Folder gesture unavailable: "+name,unavailable);
            }
        }

        boolean eligible() {
            if (!feature.unlocked() || !feature.foldersEnabled() || !feature.folders().rail()) return false;
            if (fromTop) return rail.options().pull() && panel!=null && panel.collapsed()
                    && x>=0 && x<window.getWidth()*.5f && y>=0 && y<top;
            return rail.options().edge() && y>=0 && y<window.getHeight()-bottom && rail.edgeStart(x,y);
        }

        Object dispatch(XposedInterface.Chain chain) throws Throwable {
            if (chain.getThisObject()!=owner) return chain.proceed();
            MotionEvent event=(MotionEvent)chain.getArg(0);
            int action=event.getActionMasked();
            if (action==MotionEvent.ACTION_DOWN) {
                owned=started=false;
                x=event.getRawX();
                y=event.getRawY();
                candidate=event.getPointerCount()==1 && eligible();
                return chain.proceed();
            }
            if (!candidate && !owned) return chain.proceed();
            if (action!=MotionEvent.ACTION_MOVE || event.getPointerCount()!=1 || !feature.unlocked()) {
                candidate=false;
                if (!owned) return chain.proceed();
                if (started) rail.continueDrag(event);
                started=false;
                if (action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) owned=false;
                return true;
            }
            if (!owned) {
                if (fromTop) {
                    if (panel==null || !rail.pullTarget(event) || !panel.ready(true)) return chain.proceed();
                } else {
                    float dx=Math.abs(event.getRawX()-x),dy=Math.abs(event.getRawY()-y);
                    if (!rail.edgeStart(x,y) || event.getEventTime()-event.getDownTime()>=ViewConfiguration.getLongPressTimeout()
                            || dx>slop && dx>=dy) candidate=false;
                    if (!candidate || dy<=slop || dy<=dx) return chain.proceed();
                }
                // End the shade normally at full expansion. An edge drag cancels the pending row/scroll.
                MotionEvent end=MotionEvent.obtain(event);
                end.setAction(fromTop ? MotionEvent.ACTION_UP : MotionEvent.ACTION_CANCEL);
                try { chain.proceed(new Object[]{end}); }
                finally { end.recycle(); }
                owned=true;
                candidate=false;
                if (fromTop) { x=event.getRawX(); y=event.getRawY(); }
            }
            if (!started) {
                if (fromTop && (panel==null || !panel.ready(false))) return true;
                if (!rail.startDrag(event.getPointerId(0),x,y)) return true;
                started=true;
                DiagnosticPoint.NOTIFICATION_FOLDERS.observed(fromTop ? "rail_pull" : "rail_edge");
            }
            rail.continueDrag(event);
            return true;
        }
    }
}
