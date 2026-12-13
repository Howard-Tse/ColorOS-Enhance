package dev.howard.colorosenhance.icons;

import android.content.*;
import android.content.pm.PackageManager;
import android.Manifest;
import android.media.AudioManager;
import android.net.*;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.telephony.*;
import java.util.*;

/** Only observes state while a dynamic icon is enabled. All callbacks run on the SystemUI main thread. */
final class StatusSignals {
    enum Service {
        UNKNOWN, CONNECTED, SEARCHING, UNAVAILABLE, EMERGENCY, OFF, RESTRICTED;

        static Service from(ServiceState state) {
            return switch (state.getState()) {
                case ServiceState.STATE_IN_SERVICE -> CONNECTED;
                case ServiceState.STATE_EMERGENCY_ONLY -> EMERGENCY;
                case ServiceState.STATE_POWER_OFF -> OFF;
                case ServiceState.STATE_OUT_OF_SERVICE -> {
                    // Voice service can be absent on a working data-only subscription.
                    for (var registration : state.getNetworkRegistrationInfoList()) {
                        if (registration.getTransportType() == AccessNetworkConstants.TRANSPORT_TYPE_WWAN
                                && (registration.getDomain() & NetworkRegistrationInfo.DOMAIN_PS) != 0
                                && registration.isNetworkRegistered()) yield CONNECTED;
                    }
                    if (Boolean.TRUE.equals(IconReflection.read(state, "isEmergencyOnly"))) yield EMERGENCY;
                    yield state.isSearching() ? SEARCHING : UNAVAILABLE;
                }
                default -> UNKNOWN;
            };
        }
        boolean nativeOnly() { return this == OFF || this == RESTRICTED; }
        boolean allowsType() { return this == CONNECTED || this == UNKNOWN; }
        int bars(int level) { return allowsType() ? Math.min(4, level) : 0; }
        String key(int level) {
            if (this == EMERGENCY) return "sos";
            return bars(level) < 0 ? "" : Integer.toString(bars(level));
        }
    }
    record Pair(int top, int bottom, Service upper, Service lower) {
        String key() { return upper.key(top) + "-" + lower.key(bottom); }
    }
    static Pair ordered(int primary, int first, Service one, int secondary, int second, Service two, int data) {
        if (primary == secondary || one.nativeOnly() || two.nativeOnly()) return null;
        int a = one.bars(first), b = two.bars(second);
        if (a < 0 || b < 0) return null;
        return data == secondary ? new Pair(b, a, two, one) : new Pair(a, b, one, two);
    }
    static String label(String value) {
        if (value == null) return null;
        String name = value.trim().toUpperCase(Locale.ROOT).replace(" ", "").replace("_", "").replace("PLUS", "+");
        return switch (name) {
            case "5GBASIC", "5GSA", "TIGO5GCONNECTED", "TIGO5GNOTRESTRICTED" -> "5G";
            case "5GUWB" -> "5GUW";
            case "EDGE" -> "E";
            case "GPRS" -> "G";
            case "1X" -> "1x";
            default -> IconStyles.TYPES.contains(name) ? name : null;
        };
    }
    static String networkType(int network, int override) {
        return switch (override) {
            case TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED,
                    TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> "5G";
            case TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA,
                    TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> "4G";
            default -> switch (network) {
                case TelephonyManager.NETWORK_TYPE_NR -> "5G";
                case TelephonyManager.NETWORK_TYPE_LTE -> "4G";
                case TelephonyManager.NETWORK_TYPE_UMTS, TelephonyManager.NETWORK_TYPE_TD_SCDMA,
                        TelephonyManager.NETWORK_TYPE_EVDO_0, TelephonyManager.NETWORK_TYPE_EVDO_A,
                        TelephonyManager.NETWORK_TYPE_EVDO_B -> "3G";
                case TelephonyManager.NETWORK_TYPE_GPRS -> "G";
                case TelephonyManager.NETWORK_TYPE_EDGE -> "E";
                case TelephonyManager.NETWORK_TYPE_GSM -> "2G";
                case TelephonyManager.NETWORK_TYPE_CDMA, TelephonyManager.NETWORK_TYPE_1xRTT -> "1x";
                case TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA,
                        TelephonyManager.NETWORK_TYPE_HSPA -> "H";
                case TelephonyManager.NETWORK_TYPE_HSPAP -> "H+";
                default -> null;
            };
        };
    }

    private final Handler main;
    private final Runnable refresh;
    private final Runnable powerRefresh;
    private final Map<Integer, Radio> radios = new LinkedHashMap<>();
    private final class Radio extends TelephonyCallback implements TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.DisplayInfoListener, TelephonyCallback.ServiceStateListener,
            TelephonyCallback.UserMobileDataStateListener {
        final TelephonyManager manager;
        int level = -1;
        String type;
        Service service = Service.UNKNOWN;
        boolean restricted;
        Boolean dataEnabled;
        @android.annotation.SuppressLint("MissingPermission")
        Radio(TelephonyManager manager) {
            this.manager = manager;
            attempt(() -> dataEnabled = manager.isDataEnabled());
        }
        @Override public void onUserMobileDataStateChanged(boolean enabled) {
            if (Objects.equals(dataEnabled, enabled)) return;
            dataEnabled = enabled;
            changed();
        }
        @Override public void onSignalStrengthsChanged(SignalStrength signal) {
            if (level == signal.getLevel()) return;
            level = signal.getLevel();
            changed();
        }
        @Override public void onDisplayInfoChanged(TelephonyDisplayInfo info) {
            String next = networkType(info.getNetworkType(), info.getOverrideNetworkType());
            if (Objects.equals(type, next)) return;
            type = next;
            changed();
        }
        @Override public void onServiceStateChanged(ServiceState state) {
            Service next = Service.from(state);
            if (service == next) return;
            service = next;
            if (!next.allowsType()) type = null;
            changed();
        }
    }
    int battery = -1, wifiLevel = -1, data = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
    int source, slotOne = -1, slotTwo = -1, voice = -1;
    boolean charging, saver;
    StatusRoutes.Path route = StatusRoutes.Path.UNKNOWN;
    boolean airplane, noSim;
    // null means we could not read the subscription inventory. Never infer no SIM
    // from missing callbacks, an uninitialised modem or an empty list alone.
    Set<Integer> activeIds;
    private Context context;
    private boolean powerActive, networkActive, ringerActive;
    String ringer;
    private final Runnable ringerRefresh;
    private SubscriptionManager subscriptions;
    private ConnectivityManager connectivity;
    private StatusRoutes routes;

    StatusSignals(Handler main, Runnable refresh) { this(main, refresh, refresh); }
    StatusSignals(Handler main, Runnable refresh, Runnable powerRefresh) {
        this(main, refresh, powerRefresh, refresh);
    }
    StatusSignals(Handler main, Runnable refresh, Runnable powerRefresh, Runnable ringerRefresh) {
        this.main = main;
        this.refresh = refresh;
        this.powerRefresh = powerRefresh;
        this.ringerRefresh = ringerRefresh;
    }
    private void changed() { if (!main.hasCallbacks(refresh)) main.post(refresh); }

    // The framework sends this protected broadcast with the public ringer mode.
    // Never make an AudioService call from an icon's measure or draw pass.
    private final BroadcastReceiver ringerChange = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (ringerActive && AudioManager.RINGER_MODE_CHANGED_ACTION.equals(intent.getAction()))
                ringerMode(intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1));
        }
    };
    void ringerMode(int mode) {
        if (mode < AudioManager.RINGER_MODE_SILENT || mode > AudioManager.RINGER_MODE_NORMAL) return;
        String next = mode == AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : "mute";
        if (next.equals(ringer)) return;
        ringer = next;
        if (!main.hasCallbacks(ringerRefresh)) main.post(ringerRefresh);
    }
    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (!powerActive) return;
            int old = battery;
            boolean oldCharge = charging, oldSaver = saver;
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int value = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                battery = value < 0 || scale <= 0 ? -1 : Math.min(100, Math.round(value * 100f / scale));
                charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING;
            }
            PowerManager manager = c.getSystemService(PowerManager.class);
            saver = manager != null && manager.isPowerSaveMode();
            if ((old != battery || oldCharge != charging || oldSaver != saver) && !main.hasCallbacks(powerRefresh))
                main.post(powerRefresh);
        }
    };
    // Initial validation is asynchronous. Changes in RSSI do not restart this timer.
    static final int VALIDATION_GRACE_MS = 3000;
    private Network checkingWifi;
    boolean wifiWarning;
    private final Runnable unvalidated = () -> {
        if (checkingWifi != null && !wifiWarning) {
            wifiWarning = true;
            changed();
        }
    };
    void routeChanged(StatusRoutes.Path path, int bars, Network wifi, StatusRoutes.Internet internet) {
        boolean old = wifiWarning;
        if (wifi != null && internet == StatusRoutes.Internet.CHECKING) {
            if (!wifi.equals(checkingWifi)) {
                main.removeCallbacks(unvalidated);
                checkingWifi = wifi;
                wifiWarning = false;
                main.postDelayed(unvalidated, VALIDATION_GRACE_MS);
            }
        } else {
            if (checkingWifi != null) main.removeCallbacks(unvalidated);
            checkingWifi = null;
            wifiWarning = wifi != null && internet == StatusRoutes.Internet.LIMITED;
        }
        if (route != path || old != wifiWarning) {
            dev.howard.colorosenhance.diagnostics.DiagnosticReporter.detail(
                    dev.howard.colorosenhance.diagnostics.DiagnosticPoint.ICON_RADIO,
                    dev.howard.colorosenhance.diagnostics.DiagnosticPoint.State.READY,
                    "path=" + path + " validation=" + internet + " warning=" + wifiWarning);
        }
        if (route == path && wifiLevel == bars && old == wifiWarning) return;
        route = path;
        wifiLevel = bars;
        changed();
    }
    boolean showWifi(boolean merged) {
        return merged && (route == StatusRoutes.Path.WIFI || route == StatusRoutes.Path.NONE && wifiWarning);
    }
    boolean showType(boolean merged) {
        Radio radio = radios.get(data);
        if (radio != null && Boolean.FALSE.equals(radio.dataEnabled)) return false;
        return !merged || route == StatusRoutes.Path.CELLULAR;
    }
    private final SubscriptionManager.OnSubscriptionsChangedListener sim = new SubscriptionManager.OnSubscriptionsChangedListener() {
        @Override public void onSubscriptionsChanged() { if (networkActive) updateSubscriptions(); }
    };
    private final BroadcastReceiver dataChange = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) { if (networkActive) updateSubscriptions(); }
    };

    void update(Context host, IconStyles styles) {
        if (context == null) context = host.getApplicationContext() == null ? host : host.getApplicationContext();
        boolean batteryNeeded = styles.changed("battery");
        boolean ringerNeeded = styles.changed("volume");
        if (ringerNeeded != ringerActive) {
            ringerActive = ringerNeeded;
            if (ringerActive) {
                attempt(() -> {
                    context.registerReceiver(ringerChange, new IntentFilter(AudioManager.RINGER_MODE_CHANGED_ACTION),
                            null, main, Context.RECEIVER_NOT_EXPORTED);
                    AudioManager manager = context.getSystemService(AudioManager.class);
                    if (manager != null) ringerMode(manager.getRingerMode());
                });
            } else {
                attempt(() -> context.unregisterReceiver(ringerChange));
                ringer = null;
            }
        }
        boolean networkNeeded = source != 0 || styles.has(IconStyles.Flag.MERGE) || styles.has(IconStyles.Flag.STACK)
                || styles.changed("network") || styles.changed("mobile") || styles.changed("stacked_mobile")
                || styles.changed("wifi") || styles.changed("nosim_all") || styles.changed("nosim_one")
                || styles.changed("nosim_two") || styles.has(IconStyles.Flag.NO_TYPE) || styles.has(IconStyles.Flag.NO_MOBILE_DATA);
        if (batteryNeeded != powerActive) {
            powerActive = batteryNeeded;
            if (batteryNeeded) {
                IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
                filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
                attempt(() -> {
                    var currentPower = context.registerReceiver(power, filter, null, main, Context.RECEIVER_NOT_EXPORTED);
                    if (currentPower != null) power.onReceive(context, currentPower);
                });
            } else {
                attempt(() -> context.unregisterReceiver(power));
                battery = -1;
            }
        }
        if (networkNeeded == networkActive) return;
        networkActive = networkNeeded;
        if (!networkNeeded) {
            if (routes != null) routes.stop(connectivity);
            routes = null;
            attempt(() -> subscriptions.removeOnSubscriptionsChangedListener(sim));
            attempt(() -> context.unregisterReceiver(dataChange));
            clearRadios();
            activeIds = null;
            airplane = noSim = false;
            route = StatusRoutes.Path.UNKNOWN;
            main.removeCallbacks(unvalidated);
            checkingWifi = null;
            wifiWarning = false;
            wifiLevel = data = -1;
            return;
        }
        connectivity = context.getSystemService(ConnectivityManager.class);
        subscriptions = context.getSystemService(SubscriptionManager.class);
        if (connectivity != null) attempt(this::watchDefaultNetwork);
        if (subscriptions != null) attempt(() -> subscriptions.addOnSubscriptionsChangedListener(main::post, sim));
        IntentFilter changes = new IntentFilter("android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED");
        changes.addAction("android.intent.action.ACTION_DEFAULT_VOICE_SUBSCRIPTION_CHANGED");
        changes.addAction(SubscriptionManager.ACTION_DEFAULT_SUBSCRIPTION_CHANGED);
        changes.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        changes.addAction("android.intent.action.SIM_STATE_CHANGED");
        attempt(() -> context.registerReceiver(dataChange, changes, null, main, Context.RECEIVER_NOT_EXPORTED));
        updateSubscriptions();
    }

    // These operations run in SystemUI. Check that host explicitly instead of requesting
    // its permissions in the settings application's manifest.
    @android.annotation.SuppressLint("MissingPermission")
    private void watchDefaultNetwork() {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) return;
        routes = new StatusRoutes(this::routeChanged);
        routes.start(connectivity, main);
    }
    private void clearRadios() {
        for (Radio radio : radios.values()) attempt(() -> radio.manager.unregisterTelephonyCallback(radio));
        radios.clear();
    }
    @android.annotation.SuppressLint("MissingPermission")
    private void updateSubscriptions() {
        voice = data = slotOne = slotTwo = -1;
        attempt(() -> data = SubscriptionManager.getDefaultDataSubscriptionId());
        attempt(() -> voice = SubscriptionManager.getDefaultVoiceSubscriptionId());
        attempt(() -> airplane = android.provider.Settings.Global.getInt(context.getContentResolver(),
                android.provider.Settings.Global.AIRPLANE_MODE_ON, 0) != 0);
        activeIds = null;
        noSim = false;
        if (subscriptions != null) attempt(() -> {
            if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;
            var infos = subscriptions.getActiveSubscriptionInfoList();
            if (infos == null) return;
            var ids = new LinkedHashSet<Integer>();
            for (var info : infos) if (!info.isOpportunistic()) {
                int id = info.getSubscriptionId();
                ids.add(id);
                if (info.getSimSlotIndex() == 0) slotOne = id;
                if (info.getSimSlotIndex() == 1) slotTwo = id;
            }
            activeIds = ids;
            if (!ids.equals(radios.keySet())) clearRadios();
            TelephonyManager phone = context.getSystemService(TelephonyManager.class);
            if (phone == null) return;
            if (infos.isEmpty()) {
                int count = phone.getActiveModemCount();
                for (int i = 0; i < count; i++)
                    if (phone.getSimState(i) != TelephonyManager.SIM_STATE_ABSENT) return;
                noSim = count > 0;
                return;
            }
            for (var info : infos) if (!info.isOpportunistic()) attempt(() -> {
                int id = info.getSubscriptionId();
                Radio radio = radios.get(id);
                if (radio == null) {
                    radio = new Radio(phone.createForSubscriptionId(id));
                    radio.manager.registerTelephonyCallback(main::post, radio);
                    radios.put(id, radio);
                }
                radio.restricted = restricted(phone.getSimState(info.getSimSlotIndex()));
            });
        });
        if (activeIds == null) clearRadios();
        changed();
    }
    static boolean restricted(int state) {
        return switch (state) {
            case TelephonyManager.SIM_STATE_PIN_REQUIRED, TelephonyManager.SIM_STATE_PUK_REQUIRED,
                    TelephonyManager.SIM_STATE_NETWORK_LOCKED, TelephonyManager.SIM_STATE_CARD_IO_ERROR,
                    TelephonyManager.SIM_STATE_CARD_RESTRICTED, TelephonyManager.SIM_STATE_PERM_DISABLED,
                    TelephonyManager.SIM_STATE_NOT_READY, TelephonyManager.SIM_STATE_ABSENT -> true;
            default -> false;
        };
    }
    private static void attempt(Runnable action) {
        try { action.run(); } catch (RuntimeException | LinkageError unavailable) { /* Prefer native indicators. */ }
    }
    int selected() {
        if (source == 0 || airplane || noSim) return -1;
        int id = MobileDisplay.selected(source, activeIds, slotOne, slotTwo, voice, data);
        return id >= 0 && !service(id).nativeOnly() ? id : -1;
    }

    Service service(int id) {
        Radio radio = radios.get(id);
        return radio == null ? Service.UNKNOWN : radio.restricted ? Service.RESTRICTED : radio.service;
    }
    int bars(int id) {
        Radio radio = radios.get(id);
        return radio == null ? -1 : radio.level;
    }
    String type() {
        Radio radio = radios.get(data);
        return radio == null || !service(data).allowsType() ? null : radio.type;
    }
    Pair pair(int first, int level, int second, int other) {
        if (activeIds != null && (!activeIds.contains(first) || !activeIds.contains(second))) return null;
        return ordered(first, level, service(first), second, other, service(second), data);
    }
    Pair pair() {
        if (radios.size() != 2 || !radios.containsKey(data)) return null;
        for (int other : radios.keySet()) if (other != data) return pair(data, bars(data), other, bars(other));
        return null;
    }
}
