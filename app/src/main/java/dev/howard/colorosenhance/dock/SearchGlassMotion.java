package dev.howard.colorosenhance.dock;

import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.SurfaceControl;
import android.view.View;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import dev.howard.colorosenhance.glass.BehindLayer;
import io.github.libxposed.api.XposedInterface.Chain;
import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Supplier;

import static dev.howard.colorosenhance.diagnostics.DiagnosticPoint.SEARCH_GLASS;

/** Launcher hands the search glyphs to a temporary icon surface during Breeno transitions. */
final class SearchGlassMotion {
    private static final String ANIM = "com.android.launcher3.anim.";
    private static final String SURFACE = ANIM + "iconsurfacemanager.surface.";

    record Plate(int width, int height, int windowWidth, int windowHeight, int radius, int color) {
        boolean matches(Rect glyphs, Rect background, int w, int h) {
            // The foreground is a scaled capsule at the top of a portrait buffer.
            return w == windowWidth && h == windowHeight && w < h && width > height && height > 0
                    && background != null && background.left == 0 && background.top == 0
                    && background.right == w && background.bottom == h && glyphs != null
                    && glyphs.left == 0 && glyphs.top == 0 && glyphs.right == w
                    && Math.abs(glyphs.bottom - (float) w * height / width) <= 1;
        }
    }

    static final class Animation {
        final Plate plate;
        final SurfaceControl icon;
        private final int glyphHeight;
        private final RectF frame = new RectF();

        Animation(Plate plate, SurfaceControl icon, int glyphHeight) {
            this.plate = plate;
            this.icon = icon;
            this.glyphHeight = glyphHeight;
        }

        // The launcher grows the crop towards fullscreen. Follow only the capsule end
        // of the morph, never magnify an entire application window.
        boolean map(Matrix transform, Rect crop) {
            if (crop == null || crop.left != 0 || crop.top != 0 || crop.right != plate.windowWidth
                    || crop.bottom < glyphHeight || crop.bottom > glyphHeight * 2
                    || transform == null || !transform.isAffine() || !transform.rectStaysRect()) return false;
            frame.set(crop);
            transform.mapRect(frame);
            float sx = frame.width() / plate.width;
            return sx >= .75f && sx <= 1.4f && frame.height() > 0 && frame.height() < frame.width()
                    && frame.left >= 0 && frame.right <= plate.windowWidth
                    && frame.top >= plate.windowHeight * .60f && frame.bottom <= plate.windowHeight;
        }

        BehindLayer.Bounds bounds() {
            return new BehindLayer.Bounds(frame.left, frame.top, plate.width, plate.height,
                    frame.width() / plate.width, frame.height() / plate.height, plate.width, plate.radius);
        }
    }

    static void install(XposedModule module, ClassLoader loader, LauncherBuild.Search names,
                        Supplier<SearchGlassHost> current) {
        HookHandle hide = null, update = null;
        try {
            Api api = Api.resolve(loader, names);
            module.deoptimize(api.transfer);
            hide = module.hook(api.hide).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                SearchGlassHost host = current.get();
                if (host != null) host.endMotion(chain.getArg(0));
                return chain.proceed();
            });
            update = module.hook(api.update).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                SearchGlassHost host = current.get();
                Animation motion = host == null ? null : host.motion;
                if (motion != null && motion.icon == chain.getArg(3)) {
                    try {
                        Object updater = chain.getThisObject();
                        host.move(motion, (Matrix) api.matrix.get(updater), (Rect) api.crop.get(updater),
                                (SurfaceControl.Transaction) api.transaction.get(chain.getArg(4)));
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        host.endMotion(motion.icon);
                        DiagnosticReporter.report(SEARCH_GLASS, State.PARTIAL);
                    }
                }
                return result;
            });
            module.hook(api.transfer).setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> api.record(chain, current.get()));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            if (update != null) update.unhook();
            if (hide != null) hide.unhook();
            DiagnosticReporter.report(SEARCH_GLASS, State.PARTIAL);
        }
    }

    private record Api(Class<?> breeno, Method transfer, Method surface, Method hide, Method update,
                       Method get, Method set, Method skip, Field destination, Field matrix, Field crop,
                       Field transaction) {
        Object record(Chain chain, SearchGlassHost host) throws Throwable {
            Object copy = chain.getArg(2);
            if (host == null || host.view != chain.getArg(3) || !breeno.isInstance(copy)
                    || chain.getArg(13) != null || (int) chain.getArg(14) != 0) return chain.proceed();
            Plate plate = host.motionPlate();
            if (plate == null || (boolean) skip.invoke(copy)) return chain.proceed();
            Drawable original = (Drawable) get.invoke(copy);
            Rect glyphs = (Rect) destination.get(copy);
            if (original == null || !plate.matches(glyphs, original.getBounds(),
                    (int) chain.getArg(5), (int) chain.getArg(6))) return chain.proceed();

            // Only replace the stretched solid pixel while Launcher records its own glyph bitmap.
            int height = glyphs.height();
            ColorDrawable tint = new ColorDrawable(plate.color);
            tint.setBounds(original.getBounds());
            set.invoke(copy, tint);
            Object result;
            try { result = chain.proceed(); }
            finally { set.invoke(copy, original); }
            if (result != null) {
                SurfaceControl icon = (SurfaceControl) surface.invoke(result);
                if (icon != null && icon.isValid()) host.beginMotion(new Animation(plate, icon, height));
            }
            return result;
        }

        static Api resolve(ClassLoader loader, LauncherBuild.Search names) throws ReflectiveOperationException {
            Class<?> view = loader.loadClass(ANIM + "floatingdrawable.BreenoDrawableView");
            Class<?> renderer = loader.loadClass(SURFACE + "IconSurfaceRenderer");
            Class<?> provider = loader.loadClass(SURFACE + "IconSurfaceProvider");
            Class<?> updater = loader.loadClass(names.updater());
            Class<?> batch = loader.loadClass(names.batch());
            Method transfer = null;
            for (Method method : renderer.getDeclaredMethods()) {
                if (!method.getName().equals("transferViewToSurface")) continue;
                Class<?>[] args = method.getParameterTypes();
                if (args.length == 16 && Modifier.isStatic(method.getModifiers()) && args[1] == provider
                        && args[2] == view.getSuperclass() && args[3] == View.class && args[5] == int.class
                        && args[6] == int.class && args[13] == RenderEffect.class && args[14] == int.class
                        && method.getReturnType().getName().equals(ANIM + "floatingdrawable.IconSurface")) {
                    if (transfer != null) throw new NoSuchMethodException("Ambiguous icon renderer");
                    transfer = method;
                }
            }
            if (transfer == null) throw new NoSuchMethodException("Icon renderer");
            Method surface = transfer.getReturnType().getMethod("getSc");
            Method hide = provider.getDeclaredMethod("hideSurfaceControl", SurfaceControl.class);
            Method update = updater.getDeclaredMethod("f", loader.loadClass(names.state()), boolean.class, RectF.class,
                    SurfaceControl.class, batch, boolean.class, Matrix.class,
                    loader.loadClass("com.oplus.animation.core.util.RotationAnimUtil$RotationDirection"));
            Method get = view.getMethod("getRealBtmBgDrawable");
            Method set = view.getMethod("setRealBtmBgDrawable", Drawable.class);
            Method skip = view.getMethod("getSkipSolidFallbackFill");
            if (surface.getReturnType() != SurfaceControl.class || get.getReturnType() != Drawable.class
                    || skip.getReturnType() != boolean.class || set.getReturnType() != void.class
                    || hide.getReturnType() != void.class || update.getReturnType() != void.class
                    || Modifier.isStatic(update.getModifiers())) throw new NoSuchMethodException("Search animation");
            return new Api(view, transfer, surface, hide, update, get, set, skip,
                    field(view, "foregroundDestRect", Rect.class), field(updater, "e", Matrix.class),
                    field(updater, "d", Rect.class), field(batch, "a", SurfaceControl.Transaction.class));
        }

        private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
            Field field = owner.getDeclaredField(name);
            if (field.getType() != type || Modifier.isStatic(field.getModifiers())) throw new NoSuchFieldException(name);
            field.setAccessible(true);
            return field;
        }
    }
}
