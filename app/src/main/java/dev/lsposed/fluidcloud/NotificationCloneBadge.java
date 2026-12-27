package dev.lsposed.fluidcloud;

import android.app.Notification;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.UserHandle;
import android.service.notification.StatusBarNotification;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.util.TypedValue;
import dev.howard.colorosenhance.notifications.NotificationCloudPolicy;
import dev.howard.colorosenhance.notifications.NotificationCloudRules.CapsuleIcon;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;

/** Decorates the rendered card and capsule with the same profile badge. */
final class NotificationCloneBadge {
    private record BadgeKey(int serial, int density, int size) { }
    private record GlyphKey(BadgeKey badge, String pkg, int icon) { }
    static final String CAPSULE_ICON = "oplus_small_icon";
    private final Context context;
    private final Method badgeForDensity;
    private final Method contextForUser;
    private final LinkedHashMap<BadgeKey, Bitmap> badges = new LinkedHashMap<>();
    private final LinkedHashMap<GlyphKey, Icon> glyphs = new LinkedHashMap<>();

    NotificationCloneBadge(Context context) {
        this.context = context;
        Method method = null;
        try { method = Reflect.method(context.getPackageManager().getClass(),
                "getUserBadgeForDensity", Drawable.class, UserHandle.class, int.class); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Text fallback. */ }
        badgeForDensity = method;
        Method scopedContext = null;
        try { scopedContext = Reflect.method(Context.class, "createContextAsUser", Context.class, UserHandle.class, int.class); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* The native icon remains available. */ }
        contextForUser = scopedContext;
    }

    Icon selectCapsuleIcon(StatusBarNotification source, CapsuleIcon choice, int serial) {
        if (choice == CapsuleIcon.AUTO) return null;
        try {
            Notification notification = source.getNotification();
            UserHandle user = source.getUser();
            Context scoped = context;
            if (!android.os.Process.myUserHandle().equals(user) && !NotificationCloudPolicy.forAllUsers(source)) {
                if (contextForUser == null) return null;
                scoped = (Context) Reflect.call(contextForUser, context, user, 0);
            }
            Drawable drawable = switch (choice) {
                case SMALL -> smallIcon(scoped, source.getPackageName(), notification);
                case APP -> applicationIcon(scoped, source.getPackageName());
                case LARGE -> loadIcon(scoped, notification.getLargeIcon());
                case AUTO -> null;
            };
            if (drawable == null) return null;
            var metrics = context.getResources().getDisplayMetrics();
            if (serial >= 0) {
                var badge = new BadgeKey(serial, metrics.densityDpi, Math.max(1, Math.round(11 * metrics.density)));
                return markedIcon(drawable, badge, user, choice == CapsuleIcon.SMALL);
            }
            int side = Math.max(1, Math.min(192, Math.round(32 * metrics.density)));
            var bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            drawCircularIcon(drawable, new Canvas(bitmap), side);
            return Icon.createWithBitmap(bitmap);
        } catch (PackageManager.NameNotFoundException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Drawable applicationIcon(Context scoped, String pkg) throws PackageManager.NameNotFoundException {
        var pm = scoped.getPackageManager();
        var app = pm.getApplicationInfo(pkg, 0);
        // Read the unbadged resource. The clone overlay is composed below.
        return app.icon == 0 ? null : pm.getDrawable(app.packageName, app.icon, app);
    }

    private static Drawable smallIcon(Context scoped, String pkg, Notification notification) {
        Icon standard = notification.getSmallIcon();
        Icon vendor = null;
        try {
            if (notification.extras != null) vendor = notification.extras.getParcelable(CAPSULE_ICON, Icon.class);
        } catch (RuntimeException unavailable) { /* A malformed vendor extra cannot hide a valid small icon. */ }
        // ColorOS lets apps supply a separate glyph. If that field points to the
        // launcher icon, give a distinct Android small icon a chance instead.
        boolean preferVendor = vendor != null && !mirrorsApplicationIcon(scoped, pkg, vendor);
        Drawable drawable = loadIcon(scoped, preferVendor ? vendor : standard);
        return drawable != null ? drawable : loadIcon(scoped, preferVendor ? standard : vendor);
    }

    private static boolean mirrorsApplicationIcon(Context scoped, String pkg, Icon icon) {
        if (icon == null || icon.getType() != Icon.TYPE_RESOURCE || !pkg.equals(icon.getResPackage())) return false;
        try { return scoped.getPackageManager().getApplicationInfo(pkg, 0).icon == icon.getResId(); }
        catch (PackageManager.NameNotFoundException | RuntimeException unavailable) { return false; }
    }

    private static Drawable loadIcon(Context scoped, Icon icon) {
        try { return icon == null ? null : icon.loadDrawable(scoped); }
        catch (RuntimeException | LinkageError unavailable) { return null; }
    }

    void decorate(StatusBarNotification rendered, int serial) {
        var notification = rendered.getNotification();
        var extras = notification.extras;
        if (serial < 0 || extras == null) return;
        var title = extras.getCharSequence(Notification.EXTRA_TITLE);
        if (title == null || title.length() == 0) title = NotificationCollectionPage.appName(context, rendered.getPackageName());
        var metrics = context.getResources().getDisplayMetrics();
        int size = Math.max(1, Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13, metrics)));
        Bitmap image = load(new BadgeKey(serial, metrics.densityDpi, size), rendered.getUser());
        var markedTitle = new SpannableStringBuilder(title).append('\u00a0');
        int start = markedTitle.length();
        String clone = dev.howard.colorosenhance.LocalizedText.fromModule(
                context, dev.howard.colorosenhance.R.string.cloud_clone_badge, "分身");
        markedTitle.append(clone);
        var badge = new BitmapDrawable(context.getResources(), image);
        badge.setBounds(0, 0, size, size);
        markedTitle.setSpan(new ImageSpan(badge, clone, ImageSpan.ALIGN_CENTER), start, markedTitle.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        extras.putCharSequence(Notification.EXTRA_TITLE, markedTitle);
        addCapsuleBadge(notification.getSmallIcon(), extras, rendered.getUser(),
                new BadgeKey(serial, metrics.densityDpi, Math.max(1, Math.round(11 * metrics.density))));
    }

    private void addCapsuleBadge(Icon smallIcon, Bundle extras, UserHandle user, BadgeKey badge) {
        try {
            Icon custom = extras.getParcelable(CAPSULE_ICON, Icon.class);
            Icon source = custom == null ? smallIcon : custom;
            if (source == null) return;
            GlyphKey key = custom == null && source.getType() == Icon.TYPE_RESOURCE
                    ? new GlyphKey(badge, source.getResPackage(), source.getResId()) : null;
            Icon icon = key == null ? null : glyphs.get(key);
            if (icon == null) {
                Drawable base = source.loadDrawable(context);
                if (base == null) return;
                icon = markedIcon(base, badge, user, custom == null);
                if (key != null) {
                    if (glyphs.size() >= 24) glyphs.remove(glyphs.keySet().iterator().next());
                    glyphs.put(key, icon);
                }
            }
            // ColorOS reads this extra for the left capsule icon. Leave the source icon alone.
            extras.putParcelable(CAPSULE_ICON, icon);
        } catch (RuntimeException | LinkageError unavailable) { /* Keep the original capsule icon. */ }
    }

    private Icon markedIcon(Drawable base, BadgeKey badge, UserHandle user, boolean white) {
        int side = Math.round(badge.size() * 2.55f);
        Bitmap bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (white) base.mutate().setTint(Color.WHITE);
        drawCircularIcon(base, canvas, side);
        // The badge sits on top of the finished circle, outside its clip.
        Bitmap overlay = load(badge, user);
        canvas.drawBitmap(overlay, side - overlay.getWidth(), side - overlay.getHeight(), null);
        return Icon.createWithBitmap(bitmap);
    }

    private static void drawCircularIcon(Drawable base, Canvas canvas, int size) {
        Rect previous = base.copyBounds();
        int width = base.getIntrinsicWidth(), height = base.getIntrinsicHeight();
        int xCrop = width > height && height > 0 ? Math.round(size * (width / (float) height - 1) / 2) : 0;
        int yCrop = height > width && width > 0 ? Math.round(size * (height / (float) width - 1) / 2) : 0;
        try {
            base.setBounds(-xCrop, -yCrop, size + xCrop, size + yCrop);
            base.draw(canvas);
        } finally { base.setBounds(previous); }
        // This canvas owns only the new icon bitmap. Antialias the edge before adding any badge.
        var outside = new Path();
        outside.addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW);
        outside.setFillType(Path.FillType.INVERSE_EVEN_ODD);
        var clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setBlendMode(BlendMode.CLEAR);
        canvas.drawPath(outside, clear);
    }

    private Bitmap load(BadgeKey key, UserHandle user) {
        if (badges.containsKey(key)) return badges.get(key);
        Bitmap image = null;
        try {
            Drawable badge = badgeForDensity == null ? null
                    : (Drawable) Reflect.call(badgeForDensity, context.getPackageManager(), user, key.density());
            if (badge != null) {
                image = Bitmap.createBitmap(key.size(), key.size(), Bitmap.Config.ARGB_8888);
                badge.setBounds(0, 0, key.size(), key.size());
                badge.draw(new Canvas(image));
            }
        } catch (RuntimeException | LinkageError unavailable) {
            image = null;
        }
        if (image == null) image = fallbackBadge(key.size());
        if (badges.size() >= 24) badges.remove(badges.keySet().iterator().next());
        badges.put(key, image);
        return image;
    }

    private static Bitmap fallbackBadge(int size) {
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(size / 16f, size / 16f);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xff496281);
        canvas.drawRoundRect(0, 0, 16, 16, 4, 4, paint);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.3f);
        canvas.drawRoundRect(3.5f, 3.5f, 10, 10, 1.2f, 1.2f, paint);
        canvas.drawRoundRect(6, 6, 12.5f, 12.5f, 1.2f, 1.2f, paint);
        return image;
    }
}
