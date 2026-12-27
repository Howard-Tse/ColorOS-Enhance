package dev.howard.colorosenhance.installer;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import java.lang.reflect.Field;
import java.util.List;

/** Package checks using the activity supervisor's system context. */
final class InstallerHandlerQuery {
    static boolean notificationParties(Object supervisor, int sender, String creator, int uid)
            throws ReflectiveOperationException {
        long identity = Binder.clearCallingIdentity();
        try {
            PackageManager pm = packages(supervisor);
            return pm.getPackageUid("com.android.systemui", PackageManager.MATCH_SYSTEM_ONLY) == sender
                    && pm.getPackageUid(creator, 0) == uid;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return false;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    private static PackageManager packages(Object supervisor) throws ReflectiveOperationException {
        Object service = field(supervisor, "mService");
        return ((Context) field(service, "mContext")).getPackageManager();
    }

    @SuppressWarnings("unchecked")
    static List<ResolveInfo> query(Object supervisor,Intent candidate,String resolvedType,int user) throws ReflectiveOperationException {
        long identity=Binder.clearCallingIdentity();
        try {
            PackageManager pm=packages(supervisor);
            Intent probe=new Intent(candidate);
            if(resolvedType!=null)probe.setDataAndType(candidate.getData(),resolvedType);
            return (List<ResolveInfo>)pm.getClass().getMethod("queryIntentActivitiesAsUser",Intent.class,int.class,int.class)
                    .invoke(pm,probe,PackageManager.MATCH_DEFAULT_ONLY,user);
        } finally {Binder.restoreCallingIdentity(identity);}
    }
    private static Object field(Object object,String name) throws ReflectiveOperationException {
        Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);
    }
    private InstallerHandlerQuery() {}
}
