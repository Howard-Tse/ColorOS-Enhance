package dev.howard.colorosenhance;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, application = EnhanceApplication.class)
public class MainActivityTest {
    @Rule public final ComposeTeardownRule composeTeardown = new ComposeTeardownRule();

    @Test public void anotherAppUsingTheSourceNamespaceCannotRedirectSettingsOnStartup() {
        var app = (EnhanceApplication) RuntimeEnvironment.getApplication();
        var other = new PackageInfo();
        other.packageName = MainActivity.class.getPackageName();
        assertNotEquals(app.getPackageName(), other.packageName);
        other.applicationInfo = new ApplicationInfo();
        other.applicationInfo.packageName = other.packageName;
        shadowOf(app.getPackageManager()).installPackage(other);

        try (var home = Robolectric.buildActivity(MainActivity.class).create().start()) {
            assertFalse(home.get().isFinishing());
            assertNull(shadowOf(home.get()).getNextStartedActivity());
        }
    }
}
