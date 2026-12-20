package dev.howard.colorosenhance.controlcenter;

import android.app.ActivityManager;
import android.content.SharedPreferences;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Optional separate-panel contracts. Never change the OEM drag model or its tile database. */
final class ControlCenterFreeEdit {
    static final DiagnosticPoint POINT = DiagnosticPoint.CONTROL_CENTER_FREE_EDIT;
    private static final String DRAG = "com.oplus.systemui.plugins.qs.customize.view.animation.drag.";
    final Field personal, state, scrollX, listener;
    final Method uniqueId, position, rect, user, dragItem, startX, startY, findAnimation, resetPress;
    private final Method onDrag, dispatch;
    private final Class<?> input;
    private final FreeMediaSize media;
    final FreeTileSync sync;

    private ControlCenterFreeEdit(NativeControlCenter api, ClassLoader loader, ControlCenterMedia cards,
                                  SharedPreferences preferences) throws ReflectiveOperationException {
        sync = new FreeTileSync(preferences);
        personal = field(api.attach.getDeclaringClass(), "personalContainerView");
        Class<?> pager = Class.forName("com.oplus.systemui.qs.base.widget.recyclerview.ParallelCOUIRecyclerView", false, loader);
        media = cards.freeSize(pager, loader);
        dispatch = method(pager, "dispatchTouchEvent", MotionEvent.class);
        if (!dispatch.getDeclaringClass().getName().equals("androidx.recyclerview.widget.COUIRecyclerView")
                || dispatch.getReturnType() != boolean.class) throw new NoSuchMethodException("QS pager dispatch");
        position = method(pager, "getChildAdapterPosition", View.class);
        uniqueId = method(api.size.getDeclaringClass(), "getUniqueId");
        rect = method(api.layoutType, "getItemRect", api.loc.getDeclaringClass(), api.size.getReturnType());
        state = field(api.layoutType, "layoutState");
        scrollX = field(state.getType(), "scrollX");
        user = method(ActivityManager.class, "getCurrentUser");
        Class<?> proxy = Class.forName(DRAG + "DragEventProxy", false, loader);
        onDrag = method(proxy, "onDrag", View.class, DragEvent.class);
        listener = field(proxy, "onDragEventListener");
        input = Class.forName(DRAG + "data.InputDragData", false, loader);
        dragItem = method(input, "getDragItemInfo");
        startX = method(input, "getDragStartX");
        startY = method(input, "getDragStartY");
        Class<?> helper = Class.forName(DRAG + "helper.RecyclerViewDragHelper", false, loader);
        findAnimation = method(helper, "findAnimation", Object.class);
        resetPress = method(findAnimation.getReturnType(), "resetPressAnim");
        if (uniqueId.getReturnType() != long.class || onDrag.getReturnType() != boolean.class
                || scrollX.getType() != int.class || rect.getReturnType() != android.graphics.Rect.class
                || !ViewGroup.class.isAssignableFrom(personal.getType())) throw new NoSuchMethodException("QS tile geometry");
    }

    static ControlCenterFreeEdit install(ControlCenterModule module, NativeControlCenter api, ClassLoader loader,
                                         Collection<ControlCenterSession> sessions, ControlCenterMedia media,
                                         SharedPreferences preferences) {
        XposedInterface.HookHandle touch = null;
        try {
            var edit = new ControlCenterFreeEdit(api, loader, media, preferences);
            touch = module.hook(edit.dispatch).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                if (chain.getThisObject() instanceof ViewGroup group) {
                    for (var session : sessions) {
                        var panel = session.free;
                        if (panel == null || !panel.owns(group)) continue;
                        Boolean handled = panel.route(group, (MotionEvent) chain.getArg(0));
                        if (handled != null) return handled;
                        break;
                    }
                }
                return chain.proceed();
            });
            module.hook(edit.onDrag).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                DragEvent event = (DragEvent) chain.getArg(1);
                if (edit.input.isInstance(event.getLocalState())) {
                    for (var session : sessions) {
                        var panel = session.free;
                        if (panel == null) continue;
                        Boolean handled = panel.drag((View) chain.getArg(0), event, get(edit.listener, chain.getThisObject()));
                        if (handled != null) return handled;
                    }
                }
                return chain.proceed();
            });
            installMotion(module, api, sessions);
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.INSTALLED);
            return edit;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (touch != null) touch.unhook();
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(POINT, error);
            return null;
        }
    }

    private static void installMotion(ControlCenterModule module, NativeControlCenter api,
                                      Collection<ControlCenterSession> sessions) {
        var handles = new java.util.ArrayList<XposedInterface.HookHandle>();
        try {
            Class<?> type = api.subSize.getDeclaringClass();
            Field pager = field(type, "recyclerView");
            Method state = stateMethod(type);
            Method offset = method(type, "setCusTranslationY", float.class, int.class, int.class);
            for (var target : java.util.List.of(state, offset)) {
                int rowArgument = target.getParameterTypes()[0] == int.class ? 0 : 2;
                handles.add(module.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    for (var session : sessions) {
                        var panel = session.free;
                        if (panel == null || !session.config.get().freeEdit()) continue;
                        if (get(pager, chain.getThisObject()) instanceof ViewGroup group && panel.owns(group)) {
                            panel.sample(group, (int) chain.getArg(rowArgument), target == state);
                            break;
                        }
                    }
                    return result;
                }));
                module.deoptimize(target);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            handles.forEach(XposedInterface.HookHandle::unhook);
        }
    }

    static Method stateMethod(Class<?> type) throws NoSuchMethodException {
        try { return method(type, "updateState", int.class, int.class, float.class, float.class, float.class); }
        catch (NoSuchMethodException older) {
            return method(type, "updateState", float.class, float.class, int.class, int.class);
        }
    }

    void attach(ControlCenterSession session) {
        try {
            var top = (ViewGroup) get(personal, session.component);
            var bottom = (ViewGroup) get(session.api.tiles, session.component);
            if (top != null && bottom != null && top.getParent() == bottom.getParent()
                    && top.getParent() instanceof ViewGroup parent && dispatch.getDeclaringClass().isInstance(top)
                    && dispatch.getDeclaringClass().isInstance(bottom)) {
                sync.bind(session.root.getContext(), (int) call(user, null));
                session.free = new FreeTilePanel(this, session, parent, top, bottom, media);
                session.free.settingsChanged();
            }
        } catch (RuntimeException | LinkageError error) {
            DiagnosticReporter.failure(POINT, error);
        }
    }
}
