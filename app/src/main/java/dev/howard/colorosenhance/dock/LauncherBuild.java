package dev.howard.colorosenhance.dock;

import android.content.Context;
import android.content.pm.PackageManager;

/** Names that change together in an optimized Launcher build. Each renderer still checks its own ABI. */
enum LauncherBuild {
    V17_6_3(170060003L, new Search("rp4", "n79", "pma"),
            new Home("cp5", "cp6", "hf2", "jt2", "mt2")),
    V17_6_4(170060004L, new Search("up4", "g99", "voa"),
            new Home("up5", "dq6", "ve2", "rs2", "us2"));

    record Search(String updater, String state, String batch) {}
    record Home(String manager, String animation, String config, String animator, String properties) {}

    private final long code;
    final Search search;
    final Home home;

    LauncherBuild(long code, Search search, Home home) {
        this.code = code;
        this.search = search;
        this.home = home;
    }

    static LauncherBuild resolve(String name, long code) throws NoSuchMethodException {
        if ("com.android.launcher".equals(name)) {
            for (LauncherBuild build : values()) if (build.code == code) return build;
        }
        throw new NoSuchMethodException("Unsupported launcher build " + code);
    }

    static LauncherBuild resolve(Context context) throws ReflectiveOperationException {
        try {
            var info = context.getPackageManager().getPackageInfo(context.getPackageName(),
                    PackageManager.PackageInfoFlags.of(0));
            return resolve(info.packageName, info.getLongVersionCode());
        } catch (PackageManager.NameNotFoundException e) {
            throw new ReflectiveOperationException(e);
        }
    }
}
