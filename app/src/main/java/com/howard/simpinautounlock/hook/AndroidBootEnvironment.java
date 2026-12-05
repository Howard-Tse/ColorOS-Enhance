package com.howard.simpinautounlock.hook;

import android.content.Context;
import android.provider.Settings;
import com.howard.simpinautounlock.core.BootEnvironment;
import java.lang.reflect.Method;

public final class AndroidBootEnvironment implements BootEnvironment {
    enum Phase { STARTING, COMPLETED, UNAVAILABLE }
    private final Context context;

    public AndroidBootEnvironment(Context context) {
        this.context = context;
    }

    @Override
    public int bootCount() {
        return Settings.Global.getInt(
                context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    @Override
    public StartupCard claimStartupCard(int slotId, String iccid) {
        return SimBootLifecycle.claim(slotId, iccid);
    }

    static Phase phase() {
        try {
            Class<?> properties = Class.forName("android.os.SystemProperties");
            Method get = properties.getDeclaredMethod("get", String.class, String.class);
            get.setAccessible(true);
            Object value = get.invoke(null, "sys.boot_completed", "");
            if ("1".equals(value)) return Phase.COMPLETED;
            return "".equals(value) || "0".equals(value) ? Phase.STARTING : Phase.UNAVAILABLE;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            return Phase.UNAVAILABLE;
        }
    }
}
