package dev.howard.colorosenhance.controlcenter;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Optional native spring completion for the last few pixels of a horizontal slider return. */
final class FreeTileSliderReturn {
    private final Field launching,spring;
    private final Field[] transitions;
    private final Method running,canFinish,finish;

    static FreeTileSliderReturn resolve(Class<?> manager) {
        try { return new FreeTileSliderReturn(manager); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) { return null; }
    }

    private FreeTileSliderReturn(Class<?> manager) throws ReflectiveOperationException {
        launching=field(manager,"isLaunching");
        transitions=new Field[]{field(manager,"boundsTransition"),field(manager,"iconFadeTransition"),
                field(manager,"delayFadeTransition")};
        Class<?> transition=transitions[0].getType();
        spring=field(transition,"springAnimation");
        running=method(transition,"isRunning");
        canFinish=method(spring.getType(),"canSkipToEnd");
        finish=method(spring.getType(),"skipToEnd");
        if (launching.getType()!=boolean.class || running.getReturnType()!=boolean.class
                || canFinish.getReturnType()!=boolean.class || finish.getReturnType()!=void.class
                || Modifier.isStatic(finish.getModifiers()) || Modifier.isStatic(spring.getModifiers()))
            throw new NoSuchMethodException("QS return spring");
        for (var f:transitions) if (Modifier.isStatic(f.getModifiers()) || !transition.isAssignableFrom(f.getType()))
            throw new NoSuchFieldException("QS return transition");
    }

    Pending arm(Object manager,int start,int end,int compact,float density) {
        if (start<=end || end!=compact || compact<=0) return null;
        // Bound the remaining rotation as well as the change in physical length.
        int tolerance=Math.min(Math.round(3f*density),Math.round((start-end)*.014f));
        return tolerance>0?new Pending(manager,end,tolerance):null;
    }

    final class Pending {
        private final Object manager;
        private final int end,tolerance;

        private Pending(Object manager,int end,int tolerance) {
            this.manager=manager;
            this.end=end;
            this.tolerance=tolerance;
        }

        boolean near(int height) { return Math.abs(height-end)<=tolerance; }

        boolean ready(int height) {
            if (!near(height)) return false;
            // The ROM lays out the destination once before it starts the
            // bounds spring. Keep the request for the actual return frame.
            try {
                Object bounds=get(transitions[0],manager);
                return bounds!=null && Boolean.TRUE.equals(call(running,bounds));
            } catch (RuntimeException | LinkageError unsupported) { return false; }
        }

        void complete() {
            try {
                if (!Boolean.FALSE.equals(get(launching,manager))) return;
                Object[] active=new Object[transitions.length];
                for (int i=0;i<transitions.length;i++) {
                    Object transition=get(transitions[i],manager);
                    if (transition==null) return;
                    if (!Boolean.TRUE.equals(call(running,transition))) {
                        if (i==0) return;
                        continue;
                    }
                    active[i]=get(spring,transition);
                    if (active[i]==null || !Boolean.TRUE.equals(call(canFinish,active[i]))) return;
                }
                // The ROM still owns the final frame, visibility, input and cleanup.
                // Request the fades first and the geometry spring last.
                for (int i=active.length-1;i>=0;i--) if (active[i]!=null) call(finish,active[i]);
            } catch (RuntimeException | LinkageError unsupported) {
                // Leave the rest of this transition on its normal spring schedule.
            }
        }
    }
}
