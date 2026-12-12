package dev.howard.colorosenhance.icons;

import java.lang.reflect.Method;
import java.util.Collection;

/** Snapshot on an OEM Bluetooth event. Do not retain devices, names or addresses. */
final class BluetoothStateReader {
    record Display(String state, int percent) {
        static final Display IDLE = new Display("idle", -1);
        static final Display TRANSFER = new Display("transfer", -1);
        static Display connected(boolean headset, int percent) {
            String key = headset ? "headphones" : "connected";
            if (percent >= 0) key = headset ? "headphones_power" : "device_power";
            return new Display(key, percent);
        }
    }
    record Snapshot(StatusIconConfig.BluetoothState visibility, Display display) {}
    private record Device(boolean headset, boolean qualified, int percent, int priority) {}

    static StatusIconConfig.BluetoothState read(Object policy) { return snapshot(policy).visibility; }

    static Snapshot snapshot(Object policy) {
        if (!(IconReflection.read(policy, "bluetoothConnected") instanceof Boolean connected))
            return new Snapshot(StatusIconConfig.BluetoothState.unknown(), null);
        boolean transfer = yes(policy, "bluetoothUploading") || yes(policy, "bluetoothDownloading");
        if (!connected) return new Snapshot(new StatusIconConfig.BluetoothState(true, false, false),
                transfer ? Display.TRANSFER : Display.IDLE);
        // The OEM has already selected one accessory. -1 hides the gauge, 0 is a valid empty gauge.
        Object rawSlot = IconReflection.read(policy, "bluetoothBatteryLevel");
        int slot = rawSlot instanceof Integer n && n >= 0 && n <= 9 ? n : -1;
        Object controller = IconReflection.read(policy, "bluetoothController");
        Object devices = IconReflection.read(controller, "getConnectedDevices");
        Device best = null;
        int count = 0;
        boolean unknown = false, qualified = false, tie = false;
        if (devices instanceof Collection<?> list) {
            try {
                for (Object cached : list) {
                    Object present = IconReflection.read(cached, "isConnected");
                    if (!(present instanceof Boolean)) { unknown = true; continue; }
                    if (!Boolean.TRUE.equals(present)) continue;
                    count++;
                    Device d = inspect(cached, slot);
                    qualified |= d.qualified;
                    if (best == null || d.priority > best.priority) { best = d; tie = false; }
                    else if (d.priority == best.priority) tie = true;
                }
            } catch (RuntimeException | LinkageError unavailable) { unknown = true; best = null; }
        } else unknown = true;
        Boolean matches = qualified ? Boolean.TRUE : unknown ? null : Boolean.FALSE;
        var visibility = new StatusIconConfig.BluetoothState(true, true, matches);
        if (transfer) return new Snapshot(visibility, Display.TRANSFER);
        // Multiple indistinguishable candidates must not lend their charge to a different accessory.
        if (tie) best = null;
        int percent = slot < 0 ? -1 : slot == 9 ? 100 : slot * 10;
        boolean headset = best != null && best.headset;
        if (best != null) {
            if (!(rawSlot instanceof Integer)) percent = best.percent;
            else if (slot >= 0 && bucket(best.percent) == slot) percent = best.percent;
            else if (slot >= 0 && best.priority >= 10 && count > 1)
                percent = -1;
        }
        return new Snapshot(visibility, Display.connected(headset, percent));
    }

    static int bucket(int percent) {
        if (percent < 0 || percent > 100) return -1;
        if (percent < 2) return 0;
        return Math.min(9, (percent + 9) / 10);
    }
    private static int level(Object object, String method) {
        Object value = IconReflection.read(object, method);
        return value instanceof Integer n && n >= 0 && n <= 100 ? n : -1;
    }
    private static boolean yes(Object target, String method) {
        return Boolean.TRUE.equals(IconReflection.read(target, method));
    }
    private static Device inspect(Object cached, int slot) {
        int percent = level(cached, "getBatteryLevel");
        Object details = IconReflection.read(cached, "getBatteryLevelsInfo");
        if (percent < 0) percent = level(details, "getOverallBatteryLevel");
        int left = level(details, "getLeftBatteryLevel"), right = level(details, "getRightBatteryLevel");
        boolean split = left >= 0 || right >= 0;
        if (percent < 0 && split) percent = left < 0 || right < 0 ? Math.max(left, right) : Math.min(left, right);
        Object type = IconReflection.read(cached, "getBtClass");
        if (type == null) type = IconReflection.read(IconReflection.read(cached, "getDevice"), "getBluetoothClass");
        int deviceClass = IconReflection.read(type, "getDeviceClass") instanceof Integer n ? n : 0;
        boolean headset = deviceClass == 0x404 || deviceClass == 0x408 || deviceClass == 0x418
                || split || yes(cached, "isConnectedHearingAidDevice");
        // LE Audio alone also describes speakers. Keep the existing visibility rule separate.
        boolean qualifies = headset || percent >= 0 || level(details, "getCaseBatteryLevel") >= 0
                || yes(cached, "isConnectedLeAudioDevice");
        int priority = slot >= 0 && bucket(percent) == slot ? 2 : 0;
        try {
            Method active = IconReflection.optional(cached.getClass(), "isActiveDevice", int.class);
            if (active != null) {
                // The ColorOS gauge prefers HFP, followed by an active audio profile.
                if (Boolean.TRUE.equals(active.invoke(cached, 1))) priority += 20;
                else if (Boolean.TRUE.equals(active.invoke(cached, 22)) || Boolean.TRUE.equals(active.invoke(cached, 2))
                        || Boolean.TRUE.equals(active.invoke(cached, 21))) priority += 10;
            }
        } catch (ReflectiveOperationException | RuntimeException unavailable) { /* Use slot match. */ }
        return new Device(headset, qualifies, percent, priority);
    }
}
