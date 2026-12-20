package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import io.github.libxposed.api.XposedInterface;
import java.util.Collection;
import java.util.List;

import static dev.howard.colorosenhance.controlcenter.NativeControlCenter.*;

/** Limit native drop hit testing to the displayed rows. Keep the adapter's page geometry
 * intact so a rebind, exit or add-tile operation still generates the OEM positions. */
final class VerticalTileDrag {
    static boolean install(ControlCenterModule module, NativeControlCenter api, ClassLoader loader,
                           Collection<ControlCenterSession> sessions, List<XposedInterface.HookHandle> hooks) {
        int start = hooks.size();
        try {
            Class<?> helper = Class.forName("com.oplus.systemui.plugins.qs.customize.view.animation.drag.helper.ItemViewDragHelper",
                    false, loader);
            var rows = field(helper, "rowCount");
            var begin = method(helper, "onDragStart", Context.class, boolean.class, api.layoutType,
                    float.class, float.class, float.class, float.class, int.class, int.class, int.class);
            var hit = method(api.layoutType, "getRowsByY", float.class);
            var raw = method(api.layoutType, "getRawColumnByY", float.class);
            if (rows.getType() != int.class || begin.getReturnType() != void.class
                    || hit.getReturnType() != int.class || raw.getReturnType() != int.class) return false;

            hooks.add(module.hook(begin).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                for (var session : sessions) {
                    int count = session.editorRowCount(chain.getArg(2));
                    // The helper initializes this per gesture and uses it to round and bound the drop.
                    if (count > 0) {
                        put(rows, chain.getThisObject(), count);
                        break;
                    }
                }
                return result;
            }));
            hooks.add(module.hook(hit).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                for (var session : sessions) {
                    int count = session.editorRowCount(chain.getThisObject());
                    if (count > 0) return Math.clamp((int) call(raw, chain.getThisObject(), chain.getArg(0)), 0, count - 1);
                }
                return chain.proceed();
            }));
            module.deoptimize(begin);
            module.deoptimize(hit);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            while (hooks.size() > start) hooks.remove(hooks.size() - 1).unhook();
            return false;
        }
    }
}
