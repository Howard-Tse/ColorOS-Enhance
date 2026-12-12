package dev.howard.colorosenhance.navigation;

import static dev.howard.colorosenhance.navigation.NavigationLongPress.ASSIST;
import static dev.howard.colorosenhance.navigation.NavigationLongPress.GOOGLE_SEARCH;
import static dev.howard.colorosenhance.navigation.NavigationLongPress.SEARCH;
import static dev.howard.colorosenhance.navigation.NavigationLongPress.STOCK;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.os.UserManager;
import android.os.Bundle;
import android.provider.Settings;
import dev.howard.colorosenhance.settings.SettingsRoutes;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowApplicationPackageManager;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class NavigationAssistTest {
    private Application app;
    private NativeNavigationOcrAction hook;
    private NativeNavigationOcrAction.Contract contract;
    private Listener listener;

    private static class Listener {
        Object currentServiceHandler = new Object();
        int cancellations;
        Context getContext() { return RuntimeEnvironment.getApplication(); }
        void onPreLongPress() {}
        void onLongPressed() {}
        void onLongPressCancel() { cancellations++; }
    }

    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication();
        var resolver = app.getContentResolver();
        Settings.Secure.putInt(resolver, "navigation_mode", 2);
        Settings.Secure.putInt(resolver, "oplus_home_handle_wake_up_ocr_enable", 1);
        Settings.Secure.putInt(resolver, "user_setup_complete", 1);
        Settings.Secure.putString(resolver, "assistant", "");
        shadowOf(app.getSystemService(UserManager.class)).setUserForeground(true);
        shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(true);
        hook = new NativeNavigationOcrAction();
        contract = NativeNavigationOcrAction.resolve(Listener.class);
        listener = new Listener();
    }

    @Test public void stockThreeButtonAndDisabledGesturesKeepTheirOwnHandlers() {
        assertFalse(hook.intercept(contract, listener, true, STOCK));
        assertFalse(hook.intercept(contract, listener, false, STOCK));
        Settings.Secure.putInt(app.getContentResolver(), "navigation_mode", 0);
        assertFalse(hook.intercept(contract, listener, false, ASSIST));
        Settings.Secure.putInt(app.getContentResolver(), "navigation_mode", 2);
        Settings.Secure.putInt(app.getContentResolver(), "oplus_home_handle_wake_up_ocr_enable", 0);
        assertFalse(hook.intercept(contract, listener, true, ASSIST));
        assertFalse(hook.intercept(contract, listener, false, ASSIST));
        assertEquals(0, listener.cancellations);
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test public void skipsOcrPreloadAndDispatchesExactlyOnceAfterConfirmedPress() {
        assertTrue(hook.intercept(contract, listener, true, ASSIST));
        assertNull(shadowOf(app).getNextStartedActivity());
        assertTrue(hook.intercept(contract, listener, false, SEARCH));
        Intent intent = shadowOf(app).getNextStartedActivity();
        assertNotNull(intent);
        assertEquals(Intent.ACTION_ASSIST, intent.getAction());
        assertNull(intent.getComponent());
        assertNull(intent.getExtras());
        assertNotEquals(0, intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
        assertTrue(hook.intercept(contract, listener, false, ASSIST));
        assertEquals(1, listener.cancellations);
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test public void cancelledPressCannotAffectTheNextLegacyGesture() {
        assertTrue(hook.intercept(contract, listener, true, SEARCH));
        listener.currentServiceHandler = new Object();
        assertTrue(hook.intercept(contract, listener, false, ASSIST));
        assertEquals(Intent.ACTION_ASSIST, shadowOf(app).getNextStartedActivity().getAction());
        listener.currentServiceHandler = new Object();
        assertFalse(hook.intercept(contract, listener, false, STOCK));
        assertEquals(1, listener.cancellations);
    }

    @Test public void unusableSearchNeverLaunchesAnotherAssistantOrOcr() {
        Settings.Secure.putString(app.getContentResolver(), "assistant", "other.app/.VoiceService");
        assertTrue(hook.intercept(contract, listener, true, SEARCH));
        assertTrue(hook.intercept(contract, listener, false, SEARCH));
        assertEquals(1, listener.cancellations);
        assertNull(shadowOf(app).getNextStartedActivity());
        assertFalse(NavigationAssist.sessionArgs(false).containsKey("omni.entry_point"));
        assertEquals(1, NavigationAssist.sessionArgs(true).getInt("omni.entry_point"));
        assertEquals(8, NavigationAssist.sessionArgs(true).getInt("invocation_type"));
    }

    // Robolectric 4.16 does not implement IPackageManager.hasSigningCertificate.
    @Implements(className = "android.app.ApplicationPackageManager", isInAndroidSdk = false)
    public static class TestPackageManager extends ShadowApplicationPackageManager {
        boolean signed;
        @Implementation protected boolean hasSigningCertificate(String pkg, byte[] cert, int type) {
            return signed && NavigationAssist.GOOGLE.equals(pkg) && cert.length == 32
                    && type == android.content.pm.PackageManager.CERT_INPUT_SHA256;
        }
    }

    @Test @Config(shadows = TestPackageManager.class)
    public void independentSearchLeavesThirdPartyAssistantAndContentControlsIntact() throws Exception {
        var resolver = app.getContentResolver();
        var thirdParty = "example.assist/.VoiceService";
        Settings.Secure.putString(resolver, "assistant", thirdParty);
        Settings.Secure.putString(resolver, "voice_interaction_service", thirdParty);
        Settings.Secure.putInt(resolver, "assist_structure_enabled", 0);
        Settings.Secure.putInt(resolver, "assist_screenshot_enabled", 0);
        assertEquals(NavigationAssist.Result.SCREEN_DISABLED, NavigationAssist.start(app, GOOGLE_SEARCH, false));
        Settings.Secure.putInt(resolver, "search_all_entrypoints_enabled", 0);
        assertEquals(NavigationAssist.Result.SEARCH_DISABLED, NavigationAssist.start(app, GOOGLE_SEARCH, true));
        Settings.Secure.putInt(resolver, "search_all_entrypoints_enabled", 1);
        assertEquals(NavigationAssist.Result.GOOGLE_UNAVAILABLE, NavigationAssist.start(app, GOOGLE_SEARCH, true));
        TestPackageManager pm = org.robolectric.shadow.api.Shadow.extract(app.getPackageManager());
        pm.signed = true;
        var requests = new java.util.ArrayList<Intent>();
        var sender = new android.content.ContextWrapper(app) {
            @Override public void sendOrderedBroadcast(Intent intent, String permission, Bundle options,
                    android.content.BroadcastReceiver result, android.os.Handler handler,
                    int initialCode, String data, Bundle extras) {
                assertNotNull(options);
                assertNotNull(result);
                requests.add(intent);
            }
        };
        assertEquals(NavigationAssist.Result.PENDING, NavigationAssist.start(sender, GOOGLE_SEARCH, true));
        assertEquals(1, requests.size());
        var request = requests.get(0);
        assertEquals(GoogleSearchRequest.ACTION, request.getAction());
        assertEquals("android", request.getPackage());
        assertEquals(java.util.Set.of(GoogleSearchRequest.TIME), request.getExtras().keySet());
        assertNotEquals(0, request.getFlags() & Intent.FLAG_RECEIVER_REGISTERED_ONLY);
        assertNull(shadowOf(app).getNextStartedActivity());
        assertEquals(thirdParty, Settings.Secure.getString(resolver, "assistant"));
        assertEquals(thirdParty, Settings.Secure.getString(resolver, "voice_interaction_service"));
        assertEquals(0, Settings.Secure.getInt(resolver, "assist_screenshot_enabled"));
        assertEquals(0, Settings.Secure.getInt(resolver, "assist_structure_enabled"));
        assertEquals(NavigationAssist.Result.SCREEN_DISABLED, NavigationAssist.start(sender, GOOGLE_SEARCH, false));
        assertEquals(1, requests.size());
    }

    @Test public void onlyFreshGesturesFromSystemUiCanReachTheFramework() {
        var request = new Intent(GoogleSearchRequest.ACTION).setPackage("android")
                .putExtra(GoogleSearchRequest.TIME, 20_000L);
        String sender = "com.android.systemui";
        assertTrue(NativeGoogleSearch.accepts(request, sender, 10100, 10100, 20_020));
        assertFalse(NativeGoogleSearch.accepts(request, sender, 10101, 10100, 20_020));
        assertFalse(NativeGoogleSearch.accepts(request, "another.app", 10100, 10100, 20_020));
        assertFalse(NativeGoogleSearch.accepts(request, null, 10100, 10100, 20_020));
        assertFalse(NativeGoogleSearch.accepts(request, sender, 10100, 10100, 19_999));
        assertFalse(NativeGoogleSearch.accepts(request, sender, 10100, 10100, 22_000));
        request.setPackage(null);
        assertFalse(NativeGoogleSearch.accepts(request, sender, 10100, 10100, 20_020));
    }

    @Test public void rejectsUnrelatedProtectedAndManagedSearchResults() {
        var google = new ComponentName(NavigationAssist.GOOGLE, "Helper");
        var intent = new Intent(GoogleSearchRequest.HELPER).setPackage(NavigationAssist.GOOGLE)
                .setComponent(google);
        assertFalse(NativeGoogleSearch.valid(null, google));
        assertFalse(NativeGoogleSearch.valid(intent, google));
        intent.putExtra("com.android.contextualsearch.screenshot", "stub");
        assertTrue(NativeGoogleSearch.valid(intent, google));
        assertFalse(NativeGoogleSearch.valid(intent, new ComponentName("other.app", "Helper")));
        for (String key : new String[]{"com.android.contextualsearch.flag_secure_found",
                "com.android.contextualsearch.is_managed_profile_visible"})
            assertFalse(NativeGoogleSearch.valid(new Intent(intent).putExtra(key, true), google));
        assertFalse(NativeGoogleSearch.valid(new Intent(intent).setAction(Intent.ACTION_ASSIST), google));
        assertFalse(NativeGoogleSearch.valid(new Intent(intent).setPackage("another.app"), google));
    }

    private static class SearchHelper {
        private boolean mTemporarilyDisabled;
        private Intent getContextualSearchIntent(Bundle args) { return null; }
        private boolean startContextualSearch(Intent intent, int userId) { return true; }
    }

    @Test public void olderHelperContractRequiresBothMethodsAndDisabledState() throws Exception {
        var helper = NativeGoogleSearch.resolve(SearchHelper.class);
        assertEquals(Intent.class, helper.prepare().getReturnType());
        assertEquals(boolean.class, helper.launch().getReturnType());
        assertFalse(helper.disabled().getBoolean(new SearchHelper()));
        assertThrows(ReflectiveOperationException.class, () -> NativeGoogleSearch.resolve(Listener.class));
    }

    @Test public void lockedPinnedAndBackgroundUsersDoNotStartAssist() throws Exception {
        var keyguard = shadowOf(app.getSystemService(KeyguardManager.class));
        keyguard.setKeyguardLocked(true);
        assertEquals(NavigationAssist.Result.BLOCKED, NavigationAssist.start(app, ASSIST, false));
        assertEquals(NavigationAssist.Result.BLOCKED, NavigationAssist.start(app, GOOGLE_SEARCH, true));
        keyguard.setKeyguardLocked(false);
        var tasks = shadowOf(app.getSystemService(ActivityManager.class));
        tasks.setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_PINNED);
        assertEquals(NavigationAssist.Result.BLOCKED, NavigationAssist.start(app, ASSIST, false));
        tasks.setLockTaskModeState(ActivityManager.LOCK_TASK_MODE_NONE);
        shadowOf(app.getSystemService(UserManager.class)).setUserForeground(false);
        assertEquals(NavigationAssist.Result.BLOCKED, NavigationAssist.start(app, ASSIST, false));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test public void explicitActivityAssistantMustStillHandleAndroidAssist() throws Exception {
        Settings.Secure.putString(app.getContentResolver(), "assistant", "example.assist/.Entry");
        assertEquals(NavigationAssist.Result.ASSIST_UNAVAILABLE, NavigationAssist.start(app, ASSIST, false));
        assertNull(shadowOf(app).getNextStartedActivity());
        ResolveInfo handler = new ResolveInfo();
        handler.activityInfo = new ActivityInfo();
        handler.activityInfo.name = "example.assist.Entry";
        handler.activityInfo.packageName = "example.assist";
        handler.activityInfo.exported = true;
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(
                new Intent(Intent.ACTION_ASSIST).setPackage("example.assist"), handler);
        assertEquals(NavigationAssist.Result.STARTED, NavigationAssist.start(app, ASSIST, false));
        var intent = shadowOf(app).getNextStartedActivity();
        assertEquals("example.assist/.Entry", intent.getComponent().flattenToShortString());
    }

    public static class LegacySearch {
        int entrypoint;
        public void startContextualSearch(int source) { entrypoint = source; }
    }

    public static final class Search extends LegacySearch {
        boolean available;
        public boolean isContextualSearchAvailable() { return available; }
    }

    @Test public void nativeSearchChecksAvailabilityAndUsesTheHandleEntrypoint() throws Exception {
        assertFalse(NavigationAssist.contextualSearch(null));
        var search = new Search();
        assertFalse(NavigationAssist.contextualSearch(search));
        assertEquals(0, search.entrypoint);
        search.available = true;
        assertTrue(NavigationAssist.contextualSearch(search));
        assertEquals(1, search.entrypoint);
        var legacy = new LegacySearch();
        assertTrue(NavigationAssist.contextualSearch(legacy));
        assertEquals(1, legacy.entrypoint);
    }

    @Test public void assistantSetupOpensAndroidSettingsWithoutWritingTheRole() {
        SettingsRoutes.openAssistantSettings(app);
        assertEquals(Settings.ACTION_VOICE_INPUT_SETTINGS, shadowOf(app).getNextStartedActivity().getAction());
        assertEquals("", Settings.Secure.getString(app.getContentResolver(), "assistant"));
    }
}
