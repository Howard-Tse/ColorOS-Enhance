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
    final Field personal, listener;
    final FreeTileSizes sizes;
    final Method uniqueId, position, rect, user, dragItem, startX, startY, findAnimation, resetPress;
    private final Method onDrag, dispatch;
    private final Class<?> input;
    private final FreeMediaSize media;
    FreeTilePicker picker;
    FreeTileToolbar.Access toolbar;
    FreeTileSliderApi sliders;
    private FreeTileCardApi cards;
    final FreeTileSync sync;
    final FreeTileDraft.Rotation rotation=new FreeTileDraft.Rotation();

    private ControlCenterFreeEdit(NativeControlCenter api, ClassLoader loader, ControlCenterMedia cards,
                                  SharedPreferences preferences) throws ReflectiveOperationException {
        sync = new FreeTileSync(preferences);
        personal = field(api.attach.getDeclaringClass(), "personalContainerView");
        Class<?> pager = Class.forName("com.oplus.systemui.qs.base.widget.recyclerview.ParallelCOUIRecyclerView", false, loader);
        media = cards.freeSize(pager, loader);
        sizes = FreeTileSizes.resolve(api,pager,loader);
        dispatch = method(pager, "dispatchTouchEvent", MotionEvent.class);
        if (!dispatch.getDeclaringClass().getName().equals("androidx.recyclerview.widget.COUIRecyclerView")
                || dispatch.getReturnType() != boolean.class) throw new NoSuchMethodException("QS pager dispatch");
        position = method(pager, "getChildAdapterPosition", View.class);
        uniqueId = method(api.size.getDeclaringClass(), "getUniqueId");
        rect = method(api.layoutType, "getItemRect", api.loc.getDeclaringClass(), api.size.getReturnType());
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
                || rect.getReturnType() != android.graphics.Rect.class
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
            edit.picker = FreeTilePicker.install(module,edit,api,loader,sessions);
            if (edit.picker!=null) edit.sliders=FreeTileSliderApi.install(module,loader);
            if (edit.picker!=null) {
                edit.toolbar=FreeTileToolbar.install(module,loader,sessions);
                if (edit.sizes!=null)
                    edit.cards=FreeTileCardApi.install(module,loader,api.size.getReturnType(),sessions);
                installCardBounds(module,loader,edit.cards==null);
                if (edit.cards!=null) FreeTileSlide.install(module,api.attach.getDeclaringClass(),sessions);
            }
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.INSTALLED);
            return edit;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (touch != null) touch.unhook();
            DiagnosticReporter.report(POINT, DiagnosticPoint.State.UNSUPPORTED);
            DiagnosticReporter.failure(POINT, error);
            return null;
        }
    }

    // Only change the native geometry for a currently bound compact row.
    private static void installCardBounds(ControlCenterModule module,ClassLoader loader,boolean legacy) {
        if (legacy) try {
            String base="com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSResizeableTileView";
            Class<?> tile=Class.forName(base,false,loader);
            Class<?> compact=Class.forName(base+"TwoXOne",false,loader);
            var padding=method(compact,"getPaddingForLaunchAnimation");
            if (!tile.isAssignableFrom(compact) || padding.getReturnType()!=android.graphics.Rect.class
                    || (padding.getDeclaringClass()!=tile && padding.getDeclaringClass()!=compact)) return;
            module.hook(padding).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                var rect=FreeTileRow.boundsForDetail(chain.getThisObject());
                return rect==null?chain.proceed():rect;
            });
            module.deoptimize(padding);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // An unsupported tile can still use its native launch geometry.
        }
        try {
            String base="com.oplus.systemui.plugins.qs.customize.view.tile.OplusQSResizeableTileView";
            Class<?> compact=Class.forName(base+"TwoXOne",false,loader);
            Method clip=method(compact,"updateSpotLightPath",android.graphics.Path.class,Object.class);
            if (clip.getReturnType()!=void.class || (clip.getDeclaringClass()!=compact &&
                    !clip.getDeclaringClass().getName().equals(base))) return;
            module.hook(clip).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain->{
                if (chain.getArg(0) instanceof android.graphics.Path path
                        && FreeTileRow.spotlight(chain.getThisObject(),path)) return null;
                return chain.proceed();
            });
            module.deoptimize(clip);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Older builds use the original highlight and the card's own row tint.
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
                int rowArgument = rowArgument(target);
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

    // setCusTranslationY and the four-argument updateState put the row at index 2.
    static int rowArgument(Method target) { return target.getParameterCount()==5?0:2; }

    static Method stateMethod(Class<?> type) throws NoSuchMethodException {
        // Both five-argument layouts use the first integer for Loc.startRow.
        // The node index can be second or last. Bind exactly one overload.
        for (Class<?>[] args:new Class<?>[][] {
                {int.class,int.class,float.class,float.class,float.class},
                {int.class,float.class,float.class,float.class,int.class},
                {float.class,float.class,int.class,int.class}}) {
            try {
                Method candidate=method(type,"updateState",args);
                if (candidate.getReturnType()==void.class && !java.lang.reflect.Modifier.isStatic(candidate.getModifiers()))
                    return candidate;
            } catch (NoSuchMethodException missing) { /* Try the other verified layouts. */ }
        }
        throw new NoSuchMethodException("QS pull row animation");
    }

    void attach(ControlCenterSession session) {
        try {
            var top = (ViewGroup) get(personal, session.component);
            var bottom = (ViewGroup) get(session.api.tiles, session.component);
            if (top != null && bottom != null && top.getParent() == bottom.getParent()
                    && top.getParent() instanceof ViewGroup parent && dispatch.getDeclaringClass().isInstance(top)
                    && dispatch.getDeclaringClass().isInstance(bottom)) {
                sync.bind(session.root.getContext(), (int) call(user, null));
                session.free = new FreeTilePanel(this, session, parent, top, bottom, media,cards);
                session.free.settingsChanged();
            }
        } catch (RuntimeException | LinkageError error) {
            DiagnosticReporter.failure(POINT, error);
        }
    }
}
