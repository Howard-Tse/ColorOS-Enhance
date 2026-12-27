package dev.howard.colorosenhance.installer;

import android.content.Intent;
import java.lang.reflect.Field;

/** Binds one native resolver call to its owning ActivityStarter request. */
final class InstallerRequestScope {
    @FunctionalInterface interface Operation { Object run() throws Throwable; }
    private final ThreadLocal<Object> current = new ThreadLocal<>();
    private final Field intentField,userField,realUidField,callingUidField,packageField,pendingField;
    private final InstallerNotification notification;
    InstallerRequestScope(Class<?> requestClass) throws ReflectiveOperationException {
        intentField=field(requestClass,"intent"); userField=field(requestClass,"userId");
        realUidField=field(requestClass,"realCallingUid"); callingUidField=field(requestClass,"callingUid");
        packageField=field(requestClass,"callingPackage"); pendingField=field(requestClass,"originatingPendingIntent");
        notification = InstallerNotification.resolve(pendingField.getType());
    }
    boolean supportsNotifications() { return notification != null; }
    Object within(Object request,Operation operation) throws Throwable {
        Object previous=current.get(); current.set(request);
        try { return operation.run(); }
        finally { if(previous==null) current.remove(); else current.set(previous); }
    }
    InstallerRouting.Origin originFor(Intent intent, String type, int user, int flags, int filterUid,
                                      Object supervisor) throws ReflectiveOperationException {
        Object request=current.get();
        // The nonzero-flags path is the framework's locked/stopped-profile retry.
        if(request==null || flags!=0 || intentField.get(request)!=intent || userField.getInt(request)!=user) return null;
        int sender = realUidField.getInt(request), caller = callingUidField.getInt(request);
        String pkg = (String) packageField.get(request);
        Object pending = pendingField.get(request);
        if (pending == null) {
            if (filterUid != sender || (caller != -1 && caller != sender)) return null;
            return new InstallerRouting.Origin(sender, pkg, InstallerRouting.Source.DIRECT);
        }
        // For a notification tap Android resolves and grants the URI as the creator, while
        // realCallingUid identifies the sender. Never relax the UID checks on other starts.
        if (notification == null || user < 0 || sender < 0 || sender / 100000 != user
                || caller < 0 || caller / 100000 != user || caller % 100000 < 10000
                || caller == sender || filterUid != caller
                || !notification.matches(pending, intent, type, user, caller, pkg)
                || !InstallerHandlerQuery.notificationParties(supervisor, sender, pkg, caller)) return null;
        return new InstallerRouting.Origin(caller, pkg, InstallerRouting.Source.SYSTEM_UI_NOTIFICATION);
    }
    private static Field field(Class<?> owner,String name) throws ReflectiveOperationException {
        Field field=owner.getDeclaredField(name); field.setAccessible(true); return field;
    }
}
