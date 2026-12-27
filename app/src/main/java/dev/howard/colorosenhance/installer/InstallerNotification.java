package dev.howard.colorosenhance.installer;

import android.content.ClipData;
import android.content.Intent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Objects;

/** Validates the system-owned PendingIntentRecord against the single Activity being resolved. */
final class InstallerNotification {
    private static final int START_ACTIVITY = 2;
    private static final int URI_GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
    private final Field uid, key, type, userId, packageName, requestIntent, requestType, allIntents;

    static InstallerNotification resolve(Class<?> record) {
        try {
            return new InstallerNotification(record);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null; // Keep direct APK opens available on other firmware.
        }
    }

    private InstallerNotification(Class<?> record) throws NoSuchFieldException {
        uid = field(record, "uid", int.class);
        key = field(record, "key", null);
        Class<?> owner = key.getType();
        type = field(owner, "type", int.class);
        userId = field(owner, "userId", int.class);
        packageName = field(owner, "packageName", String.class);
        requestIntent = field(owner, "requestIntent", Intent.class);
        requestType = field(owner, "requestResolvedType", String.class);
        allIntents = field(owner, "allIntents", Intent[].class);
    }

    boolean matches(Object record, Intent intent, String resolvedType, int user, int creator,
                    String caller) throws IllegalAccessException {
        Object k = key.get(record);
        if (k == null || uid.getInt(record) != creator || type.getInt(k) != START_ACTIVITY
                || userId.getInt(k) != user || caller == null || caller.isEmpty()
                || !caller.equals(packageName.get(k)) || !Objects.equals(resolvedType, requestType.get(k)))
            return false;
        Intent[] stack = (Intent[]) allIntents.get(k);
        Intent original = (Intent) requestIntent.get(k);
        // The framework clones the creator's request and may merge a fill-in Intent. Never
        // authorize a different payload, a task stack or additional URI grants via that merge.
        return stack != null && stack.length == 1 && stack[0] == original && original != null
                && original != intent && original.filterEquals(intent)
                && ((original.getFlags() ^ intent.getFlags()) & URI_GRANTS) == 0
                && InstallerRouting.apkRequest(original, resolvedType)
                && InstallerRouting.apkRequest(intent, resolvedType)
                && singleUri(original) && singleUri(intent);
    }

    private static boolean singleUri(Intent intent) {
        ClipData clip = intent.getClipData();
        return clip == null || (clip.getItemCount() == 1 && clip.getItemAt(0).getIntent() == null
                && intent.getData().equals(clip.getItemAt(0).getUri()));
    }

    private static Field field(Class<?> owner, String name, Class<?> expected) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        if (Modifier.isStatic(field.getModifiers()) || (expected != null && field.getType() != expected))
            throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }
}
