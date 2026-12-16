package dev.lsposed.fluidcloud;

import android.graphics.Bitmap;
import android.service.notification.StatusBarNotification;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** The player and cover carried by the native capsule template, before it is bound to a view. */
final class NativeMediaWaveIdentity {
    record Presentation(String player, WeakReference<Bitmap> artwork, boolean coverSection) {
        Bitmap cover() { return artwork.get(); }
    }
    private record Entry(WeakReference<Object> model, Presentation presentation) {}

    final Method parse;
    private final Method items, modules;
    private final Field sections, selection, info, id, album, icon, bitmap;
    private final Class<?> lottieModel;
    private final ArrayList<Entry> entries = new ArrayList<>();

    NativeMediaWaveIdentity(ClassLoader loader, Class<?> lottieModel) throws ReflectiveOperationException {
        this.lottieModel = lottieModel;
        String data = "com.oplus.systemui.plugins.shared.data.";
        String media = data + "media.model.";
        if (lottieModel.getName().equals("y6.c0")) {
            Class<?> result = Reflect.type(loader, "o6.b");
            Class<?> player = Reflect.type(loader, "m6.t");
            Class<?> art = Reflect.type(loader, "m6.v");
            Class<?> image = Reflect.type(loader, "m6.z");
            parse = Reflect.method(Reflect.type(loader, "n6.f"), "g", result, StatusBarNotification.class, Map.class);
            items = Reflect.method(result, "b", List.class);
            sections = Reflect.field(Reflect.type(loader, "o6.a"), "f", Map.class);
            modules = Reflect.method(Reflect.type(loader, "o6.c"), "b", Map.class);
            // The selected player is carried directly, without a second wrapper.
            selection = Reflect.field(Reflect.type(loader, "m6.l"), "e", player);
            info = null;
            id = Reflect.field(player, "a", String.class);
            album = Reflect.field(player, "d", art);
            icon = Reflect.field(art, "a", image);
            bitmap = Reflect.field(image, "c", Bitmap.class);
            return;
        }
        if (lottieModel.getName().startsWith(CapsulePluginContract.FLATTENED)) {
            String r8 = CapsulePluginContract.FLATTENED;
            Class<?> parser = Reflect.type(loader, data + "media.parse.a");
            Class<?> result = Reflect.type(loader, r8 + "yb0");
            Class<?> item = Reflect.type(loader, r8 + "xb0");
            Class<?> section = Reflect.type(loader, r8 + "gc0");
            Class<?> repository = Reflect.type(loader, r8 + "vi0");
            Class<?> selected = Reflect.type(loader, r8 + "yq0");
            Class<?> player = Reflect.type(loader, r8 + "vq0");
            Class<?> art = Reflect.type(loader, r8 + "ev0");
            Class<?> image = art.getDeclaredField("a").getType();
            if (!image.getName().startsWith(r8)) throw new NoSuchFieldException("Media image record");
            parse = Reflect.method(parser, "g", result, StatusBarNotification.class, Map.class);
            items = Reflect.method(result, "a", List.class);
            sections = Reflect.field(item, "f", Map.class);
            modules = Reflect.method(section, "b", Map.class);
            selection = Reflect.field(repository, "c", selected);
            info = Reflect.field(selected, "a", player);
            id = Reflect.field(player, "a", String.class);
            album = Reflect.field(player, "d", art);
            icon = Reflect.field(art, "a", image);
            bitmap = Reflect.field(image, "b", Bitmap.class);
            return;
        }
        Class<?> parser = Reflect.type(loader, data + "media.parse.f");
        Class<?> result = Reflect.type(loader, data + "model.b");
        boolean newer = !result.isInterface();
        if (newer) result = Reflect.type(loader, data + "model.c");
        Class<?> item = Reflect.type(loader, data + (newer ? "model.b" : "model.a"));
        Class<?> section = Reflect.type(loader, data + (newer ? "model.f" : "model.e"));
        Class<?> repository = Reflect.type(loader, media + "k");
        Class<?> selected = Reflect.type(loader, media + "u");
        Class<?> player = Reflect.type(loader, media + "t");
        Class<?> art = Reflect.type(loader, media + "y");
        Class<?> image = Reflect.type(loader, media + "A");
        Method converter;
        try {
            converter = Reflect.method(parser, "g", result, StatusBarNotification.class, Map.class);
        } catch (NoSuchMethodException absent) {
            converter = Reflect.method(parser, "b", result, StatusBarNotification.class, LinkedHashMap.class);
        }
        parse = converter;
        items = Reflect.method(result, "b", List.class);
        sections = Reflect.field(item, "f", Map.class);
        modules = Reflect.method(section, "b", Map.class);
        selection = Reflect.field(repository, "c", selected);
        info = Reflect.field(selected, "a", player);
        id = Reflect.field(player, "a", String.class);
        album = Reflect.field(player, "d", art);
        icon = Reflect.field(art, "a", image);
        bitmap = Reflect.field(image, "b", Bitmap.class);
    }

    synchronized void parsed(Object result, Map<?, ?> data) {
        Object repository = data.get("oplus.mediaData");
        if (!selection.getDeclaringClass().isInstance(repository) || result == null) return;
        Object selected = Reflect.get(selection, repository);
        Object player = selected == null || info == null ? selected : Reflect.get(info, selected);
        if (player == null || !(Reflect.get(id, player) instanceof String key)) return;
        Object albumArt = Reflect.get(album, player);
        Object image = albumArt == null ? null : Reflect.get(icon, albumArt);
        Bitmap cover = image == null ? null : (Bitmap) Reflect.get(bitmap, image);
        if (!(Reflect.call(items, result) instanceof List<?> list)) return;
        var left = new Presentation(key, new WeakReference<>(cover), true);
        var right = new Presentation(key, left.artwork(), false);
        entries.removeIf(entry -> entry.model().get() == null);
        for (Object item : list) {
            if (!sections.getDeclaringClass().isInstance(item)) continue;
            if (!(Reflect.get(sections, item) instanceof Map<?, ?> groups)) continue;
            for (var group : groups.entrySet()) {
                Object section = group.getValue();
                if (!modules.getDeclaringClass().isInstance(section)) continue;
                if (!(Reflect.call(modules, section) instanceof Map<?, ?> components)) continue;
                for (Object model : components.values()) if (lottieModel.isInstance(model)) {
                    if (entries.size() == 48) entries.removeFirst();
                    entries.add(new Entry(new WeakReference<>(model), "left".equals(group.getKey()) ? left : right));
                }
            }
        }
    }

    synchronized Presentation presentation(Object model) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry entry = entries.get(i);
            if (entry.model().get() == model) return entry.presentation();
        }
        return null;
    }

    static boolean owns(Presentation bars, Presentation cover, Predicate<String> activePlayer) {
        if (cover == null) return activePlayer.test(bars == null ? null : bars.player());
        return (bars == null || cover.player().equals(bars.player())) && activePlayer.test(cover.player());
    }
}
