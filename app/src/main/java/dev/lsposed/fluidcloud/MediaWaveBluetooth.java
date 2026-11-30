package dev.lsposed.fluidcloud;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import java.lang.reflect.Method;
import java.util.Locale;

/** Metadata for the active A2DP codec. All queries run on the diagnostic worker. */
@SuppressLint({"MissingPermission", "PrivateApi"}) // Uses only permissions granted to the SystemUI host.
final class MediaWaveBluetooth extends BroadcastReceiver implements BluetoothProfile.ServiceListener {
    private static final String CONNECT = "android.permission.BLUETOOTH_CONNECT";
    private static final String PRIVILEGED = "android.permission.BLUETOOTH_PRIVILEGED";
    private static final String A2DP_ACTION = "android.bluetooth.a2dp.profile.action.";
    private final Context context;
    private final Runnable formatChanged;
    private BluetoothAdapter adapter;
    private BluetoothProfile profile;
    private Method activeDevice, codecStatus, codecConfig;
    private boolean registered, closed, formatReported;
    private volatile String current = "pending";

    MediaWaveBluetooth(Context context, Runnable formatChanged) {
        this.context = context;
        this.formatChanged = formatChanged;
    }
    String current() { return current; }
    void start() { DiagnosticReporter.execute(this::connect); }
    void close() { DiagnosticReporter.execute(this::disconnect); }

    private void connect() {
        if (context.checkSelfPermission(CONNECT) != PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(PRIVILEGED) != PackageManager.PERMISSION_GRANTED) {
            update("permission-missing");
            return;
        }
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null) { update("adapter-unavailable"); return; }
            IntentFilter filter = new IntentFilter(A2DP_ACTION + "CODEC_CONFIG_CHANGED");
            filter.addAction(A2DP_ACTION + "ACTIVE_DEVICE_CHANGED");
            filter.addAction(A2DP_ACTION + "CONNECTION_STATE_CHANGED");
            context.registerReceiver(this, filter, PRIVILEGED, null, Context.RECEIVER_EXPORTED);
            registered = true;
            if (!adapter.getProfileProxy(context, this, BluetoothProfile.A2DP)) update("profile-unavailable");
        } catch (RuntimeException | LinkageError error) {
            update("profile-error");
            DiagnosticReporter.failure(DiagnosticPoint.MEDIA_WAVE_CAPTURE, error);
        }
    }

    private void disconnect() {
        closed = true;
        if (registered) {
            registered = false;
            try { context.unregisterReceiver(this); }
            catch (IllegalArgumentException ignored) { }
        }
        if (profile != null) {
            closeProfile(profile);
            profile = null;
        }
    }

    private void closeProfile(BluetoothProfile previous) {
        try { adapter.closeProfileProxy(BluetoothProfile.A2DP, previous); }
        catch (RuntimeException | LinkageError ignored) { }
    }

    @Override public void onServiceConnected(int kind, BluetoothProfile connected) {
        if (kind != BluetoothProfile.A2DP) return;
        DiagnosticReporter.execute(() -> {
            if (closed) { closeProfile(connected); return; }
            profile = connected;
            codecConfig = null;
            try {
                Class<?> type = connected.getClass();
                activeDevice = type.getMethod("getActiveDevice");
                codecStatus = type.getMethod("getCodecStatus", BluetoothDevice.class);
                codecConfig = codecStatus.getReturnType().getMethod("getCodecConfig");
                refresh();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                update("interface-unavailable");
                DiagnosticReporter.failure(DiagnosticPoint.MEDIA_WAVE_CAPTURE, error);
            }
        });
    }

    @Override public void onServiceDisconnected(int kind) {
        if (kind == BluetoothProfile.A2DP) DiagnosticReporter.execute(() -> {
            if (!closed) update("profile-disconnected");
        });
    }

    @Override public void onReceive(Context context, Intent intent) {
        // Use the system query to confirm the active device. Never export broadcast extras.
        DiagnosticReporter.execute(this::refresh);
    }

    private void refresh() {
        if (closed || profile == null || codecConfig == null) return;
        try {
            Object device = activeDevice.invoke(profile);
            Object status = device == null ? null : codecStatus.invoke(profile, device);
            Object config = status == null ? null : codecConfig.invoke(status);
            if (config == null) {
                update(device == null ? "no-active-a2dp" : "codec-unavailable");
            } else {
                boolean changed = update(describe(config));
                if (changed && formatReported) formatChanged.run();
                formatReported = true;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            update("codec-query-failed");
            DiagnosticReporter.failure(DiagnosticPoint.MEDIA_WAVE_CAPTURE, error);
        }
    }

    private boolean update(String value) {
        if (current.equals(value)) return false;
        current = value;
        DiagnosticReporter.detail(DiagnosticPoint.MEDIA_WAVE_CAPTURE, DiagnosticPoint.State.READY,
                "active-a2dp=" + value);
        return true;
    }

    private static String describe(Object config) {
        Object extended = invoke(config, "getExtendedCodecType");
        Object id = invoke(extended, "getCodecId");
        Object legacyType = invoke(config, "getCodecType");
        Object name = invoke(extended, "getCodecName");
        if (!(name instanceof String)) name = invoke(config, "getCodecName");
        long codecId = id instanceof Number value ? value.longValue() : -1L;
        int codecType = legacyType instanceof Number value ? value.intValue() : -1;
        return codecName(name, codecId, codecType)
                + (codecId == -1L ? "" : " codec-id=0x" + Long.toHexString(codecId))
                + " codec-type=" + codecType
                + " rate-mask=" + number(config, "getSampleRate")
                + " bits-mask=" + number(config, "getBitsPerSample")
                + " channels-mask=" + number(config, "getChannelMode");
    }

    static String codecName(Object nativeName, long codecId, int legacyType) {
        if (nativeName instanceof String value) {
            String name = value.toUpperCase(Locale.ROOT).replace(" ", "").replace("-", "").replace("_", "");
            if (name.matches("SBC|AAC|LDAC|LHDC(V?[1-5]|LL)?|LLAC|APTX(HD|ADAPTIVE|LOSSLESS|TWS|LL)?|LC3|OPUS|LC3PLUS"))
                return name;
        }
        if (codecId == 0x4c35_053a_ffL) return "LHDCV5";
        if ((codecId & 0xff_ffffL) == 0x05_3a_ffL) return "LHDC";
        if (codecId == 2L) return "AAC";
        if (codecId >= 0 && codecId != 0L) return "unknown";
        return switch (legacyType) {
            case 0 -> "SBC";
            case 1 -> "AAC";
            case 2 -> "APTX";
            case 3 -> "APTXHD";
            case 4 -> "LDAC";
            default -> "unknown";
        };
    }

    private static int number(Object source, String name) {
        return invoke(source, name) instanceof Number value ? value.intValue() : -1;
    }

    private static Object invoke(Object source, String name) {
        if (source == null) return null;
        try { return source.getClass().getMethod(name).invoke(source); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
    }
}
