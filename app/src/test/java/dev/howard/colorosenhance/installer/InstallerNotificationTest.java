package dev.howard.colorosenhance.installer;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import java.util.function.Consumer;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static dev.howard.colorosenhance.installer.InstallerRouting.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, manifest = Config.NONE)
public class InstallerNotificationTest {
    private static final String CREATOR = "example.updater", TARGET = "example.installer";
    private static final int APP_UID = 10123, UI_UID = 10070;
    private static final Uri URI = Uri.parse("content://example.updater/download/update.apk");

    static class Key {
        int type = 2, userId;
        String packageName = CREATOR, requestResolvedType = APK;
        Intent requestIntent = new Intent(Intent.ACTION_VIEW).setDataAndType(URI, APK)
                .setPackage(STOCK).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent[] allIntents = {requestIntent};
    }
    static class Pending {
        int uid = APP_UID;
        Key key = new Key();
    }
    static class Request {
        Pending originatingPendingIntent = new Pending();
        Intent intent = new Intent(originatingPendingIntent.key.requestIntent);
        int userId, realCallingUid = UI_UID, callingUid = APP_UID;
        String callingPackage = CREATOR;
    }
    static class Service { Context mContext = RuntimeEnvironment.getApplication(); }
    static class Supervisor { Service mService = new Service(); }

    private final Supervisor supervisor = new Supervisor();
    private InstallerRequestScope scope;

    @Before public void setup() throws Exception {
        scope = new InstallerRequestScope(Request.class);
        assertTrue(scope.supportsNotifications());
        install("com.android.systemui", UI_UID, ApplicationInfo.FLAG_SYSTEM);
        install(CREATOR, APP_UID, 0);
    }

    private void install(String pkg, int uid, int flags) {
        PackageInfo info = new PackageInfo();
        info.packageName = pkg;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = pkg;
        info.applicationInfo.uid = uid;
        info.applicationInfo.flags = flags;
        shadowOf(supervisor.mService.mContext.getPackageManager()).installPackage(info);
    }

    private Origin origin(Request request, String type, int filterUid) throws Throwable {
        return (Origin) scope.within(request, () -> scope.originFor(request.intent, type, request.userId,
                0, filterUid, supervisor));
    }

    private void excluded(Consumer<Request> change) throws Throwable {
        Request request = new Request();
        change.accept(request);
        assertNull(origin(request, APK, APP_UID));
    }

    private static ResolveInfo handler(String pkg, int uid) {
        ResolveInfo result = new ResolveInfo();
        ActivityInfo info = result.activityInfo = new ActivityInfo();
        info.packageName = pkg;
        info.name = pkg + ".InstallStart";
        info.exported = info.enabled = true;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = pkg;
        info.applicationInfo.uid = uid;
        info.applicationInfo.enabled = true;
        return result;
    }

    @Test public void routesOnlyTheFrameworkCopyAndKeepsCreatorGrantsAndClip() throws Throwable {
        for (String action : new String[]{Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE}) {
            Request request = new Request();
            Key key = request.originatingPendingIntent.key;
            Intent original = key.requestIntent.setAction(action);
            original.setClipData(ClipData.newRawUri("update", URI));
            original.putExtra("update", 42);
            request.intent = new Intent(original).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int flags = request.intent.getFlags();
            Origin origin = origin(request, APK, APP_UID);
            assertEquals(new Origin(APP_UID, CREATOR, Source.SYSTEM_UI_NOTIFICATION), origin);
            ResolveInfo stock = handler(STOCK, 10071), target = handler(TARGET, 10234);
            assertSame(stock, route(true, TARGET, request.intent, APK, 0, origin, stock, probe -> null));
            assertEquals(STOCK, request.intent.getPackage());
            assertSame(target, route(true, TARGET, request.intent, APK, 0, origin, stock, probe -> target));
            assertEquals(TARGET, request.intent.getComponent().getPackageName());
            assertEquals(flags, request.intent.getFlags());
            assertEquals(URI, request.intent.getData());
            assertEquals(URI, request.intent.getClipData().getItemAt(0).getUri());
            assertEquals(42, request.intent.getIntExtra("update", 0));
            assertEquals(STOCK, original.getPackage());
            assertNull(original.getComponent());
            assertSame(original, key.allIntents[0]);
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, original.getFlags());
        }
    }

    @Test public void rejectsOtherSendersDelegatesAndCrossUserRequests() throws Throwable {
        excluded(r -> r.realCallingUid = 10456);
        excluded(r -> r.realCallingUid = APP_UID);
        excluded(r -> r.realCallingUid += 100000);
        excluded(r -> r.userId = 10);
        excluded(r -> r.callingUid = -1);
        excluded(r -> r.originatingPendingIntent.uid++);
        excluded(r -> r.originatingPendingIntent.key.userId = 10);
        excluded(r -> r.originatingPendingIntent.key.packageName = "other.app");
        excluded(r -> r.callingPackage = "other.app");
        excluded(r -> r.originatingPendingIntent = null);
        assertNull(origin(new Request(), APK, UI_UID));
        assertNull(origin(new Request(), "text/plain", APP_UID));
        install(CREATOR, APP_UID + 1, 0);
        assertNull(origin(new Request(), APK, APP_UID));
    }

    @Test public void supportsImplicitResolvedMimeAndExplicitUntypedInstallWithoutAddingGrants() throws Throwable {
        for (boolean explicit : new boolean[]{false, true}) {
            Request request = new Request();
            Key key = request.originatingPendingIntent.key;
            Intent original = key.requestIntent.setPackage(null).setData(URI).setFlags(0);
            if (explicit) {
                original.setAction(Intent.ACTION_INSTALL_PACKAGE).setClassName(STOCK, STOCK + ".InstallStart");
                key.requestResolvedType = null;
            }
            request.intent = new Intent(original);
            Origin origin = origin(request, key.requestResolvedType, APP_UID);
            assertNotNull(origin);
            ResolveInfo stock = handler(STOCK, 10071), target = handler(TARGET, 10234);
            assertSame(target, route(true, TARGET, request.intent, key.requestResolvedType, 0, origin, stock, i -> target));
            assertEquals(0, request.intent.getFlags());
            assertNull(request.intent.getClipData());
            assertNull(request.intent.getType());
        }
    }

    @Test public void rejectsOtherPendingIntentKindsAndChangedPayloads() throws Throwable {
        for (int type : new int[]{1, 3, 4, 5}) excluded(r -> r.originatingPendingIntent.key.type = type);
        excluded(r -> r.originatingPendingIntent.key = null);
        excluded(r -> r.originatingPendingIntent.key.allIntents = new Intent[]{new Intent(), r.intent});
        excluded(r -> r.intent = r.originatingPendingIntent.key.requestIntent);
        excluded(r -> r.intent.setDataAndType(Uri.parse("content://other/item"), APK));
        excluded(r -> r.intent.setAction(Intent.ACTION_INSTALL_PACKAGE));
        excluded(r -> r.intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
        excluded(r -> r.intent.setClipData(ClipData.newRawUri("other", Uri.parse("content://other/item"))));
        excluded(r -> r.intent.putExtra("android.content.pm.extra.SESSION_ID", 8));
        excluded(r -> r.originatingPendingIntent.key.requestIntent.putExtra("android.content.pm.extra.SESSION", 8));
        for (String action : new String[]{"android.content.pm.action.CONFIRM_INSTALL",
                "android.content.pm.action.CONFIRM_PRE_APPROVAL", Intent.ACTION_DELETE}) {
            excluded(r -> { r.intent.setAction(action); r.originatingPendingIntent.key.requestIntent.setAction(action); });
        }
    }
}
