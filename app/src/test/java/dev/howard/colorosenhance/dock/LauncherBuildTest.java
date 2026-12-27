package dev.howard.colorosenhance.dock;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = Application.class)
public class LauncherBuildTest {
    private static final String LAUNCHER = "com.android.launcher";

    private static Context launcher(long version) {
        Application app = RuntimeEnvironment.getApplication();
        PackageInfo info = new PackageInfo();
        info.packageName = LAUNCHER;
        info.setLongVersionCode(version);
        shadowOf(app.getPackageManager()).installPackage(info);
        return new ContextWrapper(app) {
            @Override public String getPackageName() { return LAUNCHER; }
        };
    }

    @Test public void launcher1764SelectsMatchingSearchAndHomeAnimations() throws Exception {
        LauncherBuild build = LauncherBuild.resolve(launcher(170060004L));
        assertEquals(new LauncherBuild.Search("up4", "g99", "voa"), build.search);
        assertEquals(new LauncherBuild.Home("up5", "dq6", "ve2", "rs2", "us2"), build.home);
    }

    @Test public void launcher1763RetainsOriginalAnimations() throws Exception {
        LauncherBuild build = LauncherBuild.resolve(launcher(170060003L));
        assertEquals(new LauncherBuild.Search("rp4", "n79", "pma"), build.search);
        assertEquals(new LauncherBuild.Home("cp5", "cp6", "hf2", "jt2", "mt2"), build.home);
    }

    @Test public void desktopHostAcceptsBothVerifiedBuildsBeforeLookingUpOptionalRenderers() throws Exception {
        for (long code : new long[]{170060003L, 170060004L, 170060005L}) {
            Context context = launcher(code);
            var hooks = new DesktopGlassHooks(context.getSharedPreferences("test", 0),
                    View.class, FrameLayout.class, FrameLayout.class);
            var host = new DesktopGlassHost(hooks, new FrameLayout(context), null, null);
            try {
                if (code == 170060005L) assertThrows(NoSuchMethodException.class, host::attach);
                else host.attach();
            } finally {
                host.close();
            }
        }
    }

    @Test public void newIndicatorHostStillRequiresFrameBufferAccess() throws Exception {
        Context context = launcher(170060004L);
        for (boolean granted : new boolean[]{false, true}) {
            View indicator = new View(new ContextWrapper(context) {
                @Override public int checkSelfPermission(String permission) {
                    if ("android.permission.READ_FRAME_BUFFER".equals(permission))
                        return granted ? PackageManager.PERMISSION_GRANTED : PackageManager.PERMISSION_DENIED;
                    return super.checkSelfPermission(permission);
                }
            });
            var host = new SearchGlassHost(indicator, null, SearchGlass.DEFAULT, new DockConfig(Map.of()), () -> {});
            try {
                if (granted) assertSame(LauncherBuild.V17_6_4, host.attach());
                else assertThrows(NoSuchMethodException.class, host::attach);
            } finally {
                host.close();
            }
        }
    }

    @Test public void rejectsOtherPackagesAndUnknownBuildsIncludingLongVersionCodes() {
        for (long code : new long[]{170060003L, 170060004L}) {
            assertThrows(NoSuchMethodException.class, () -> LauncherBuild.resolve("com.android.systemui", code));
            assertThrows(NoSuchMethodException.class, () -> LauncherBuild.resolve(null, code));
            assertThrows(NoSuchMethodException.class, () -> LauncherBuild.resolve(LAUNCHER, (1L << 32) | code));
        }
        for (long code : new long[]{0, 170050004L, 170060005L}) {
            assertThrows(NoSuchMethodException.class, () -> LauncherBuild.resolve(LAUNCHER, code));
        }
    }
}
