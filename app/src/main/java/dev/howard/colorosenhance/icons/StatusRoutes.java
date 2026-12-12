package dev.howard.colorosenhance.icons;

import android.annotation.SuppressLint;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static android.net.NetworkCapabilities.*;

/** Only the default network can select a glyph. A candidate can supply signal strength
 * or identify a VPN's physical transport, never win a race against the default. */
final class StatusRoutes extends ConnectivityManager.NetworkCallback {
    private static final int PARTIAL = partialCapability();
    private static int partialCapability() {
        try { return NetworkCapabilities.class.getField("NET_CAPABILITY_PARTIAL_CONNECTIVITY").getInt(null); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return -1; }
    }
    enum Path { UNKNOWN, NONE, CELLULAR, WIFI, OTHER }
    enum Internet { UNKNOWN, CHECKING, LIMITED, ONLINE }
    record Link(Path path, int level, Internet internet) {
        Link(Path path, int level) { this(path, level, Internet.UNKNOWN); }
        static final Link NONE = new Link(Path.NONE, -1);
        static final Link UNKNOWN = new Link(Path.UNKNOWN, -1);
    }

    private final Map<Network, Link> physical = new HashMap<>();
    interface Listener {
        void changed(Path path, int level, Network wifi, Internet internet);
    }
    private final Listener publish;
    private Network current;
    private Link direct = Link.UNKNOWN;
    private Network underlying;
    private boolean active = true;
    private boolean observingLinks;

    StatusRoutes(Listener publish) { this.publish = publish; }

    @SuppressLint("MissingPermission")
    void start(ConnectivityManager manager, Handler handler) {
        manager.registerDefaultNetworkCallback(this, handler);
        try {
            var request = new NetworkRequest.Builder().addCapability(NET_CAPABILITY_INTERNET)
                    .addCapability(NET_CAPABILITY_NOT_VPN).addTransportType(TRANSPORT_WIFI)
                    .addTransportType(TRANSPORT_CELLULAR).build();
            manager.registerNetworkCallback(request, links, handler);
            observingLinks = true;
        } catch (RuntimeException | LinkageError unsupported) { /* Direct default still works. */ }
        // No default means there may be no initial callback at all.
        Network initial = manager.getActiveNetwork();
        if (initial == null) {
            direct = Link.NONE;
            resolve();
        } else {
            onAvailable(initial);
            NetworkCapabilities caps = manager.getNetworkCapabilities(initial);
            if (caps != null) onCapabilitiesChanged(initial, caps);
        }
    }

    void stop(ConnectivityManager manager) {
        active = false;
        physical.clear();
        try { manager.unregisterNetworkCallback(this); } catch (RuntimeException ignored) { }
        if (observingLinks) try { manager.unregisterNetworkCallback(links); } catch (RuntimeException ignored) { }
    }

    @Override public void onAvailable(Network network) {
        if (!active || network.equals(current)) return;
        current = network;
        underlying = null;
        direct = Link.UNKNOWN;
        // Hold the displayed glyph until this network's capabilities arrive.
    }

    @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
        if (!active || !network.equals(current)) return;
        Network base = null;
        if (caps.hasTransport(TRANSPORT_VPN) || caps.hasTransport(TRANSPORT_WIFI) && caps.hasTransport(TRANSPORT_CELLULAR)) {
            // Some SystemUI builds expose the ordered underlying networks only to system callers.
            Object value = IconReflection.read(caps, "getUnderlyingNetworks");
            if (value instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof Network first) base = first;
        }
        Link next = link(caps);
        // A VPN's validation describes the tunnel, never the quality of its Wi-Fi bearer.
        if (caps.hasTransport(TRANSPORT_VPN)) next = new Link(next.path, next.level);
        update(network, next, base);
    }

    void update(Network network, Link next, Network base) {
        if (!active || !network.equals(current)) return;
        direct = next;
        underlying = base;
        resolve();
    }

    private void resolve() {
        if (direct.path == Path.UNKNOWN) return;
        Link result = underlying == null ? direct : physical.getOrDefault(underlying, direct);
        if (result.path == Path.WIFI) {
            Network bearer = underlying == null ? current : underlying;
            Link prepared = physical.get(bearer);
            int level = result.level;
            // Borrow RSSI only. A late strength callback must not reset validation.
            if (level < 0 && prepared != null && prepared.path == Path.WIFI) level = prepared.level;
            publish.changed(result.path, level, bearer, result.internet);
            return;
        }
        // A captive access point may never become default. Only the separate Wi-Fi
        // slot or an otherwise empty merged position may show its warning.
        Network wifi = null;
        for (var entry : physical.entrySet()) {
            if (entry.getValue().path != Path.WIFI) continue;
            if (wifi != null) { wifi = null; break; }
            wifi = entry.getKey();
        }
        Link standby = physical.get(wifi);
        publish.changed(result.path, result.level, wifi, standby == null ? Internet.UNKNOWN : standby.internet);
    }

    @Override public void onLost(Network network) {
        if (!active || !network.equals(current)) return;
        current = underlying = null;
        direct = Link.NONE;
        resolve();
    }

    void candidate(Network network, Link link) {
        if (!active) return;
        Link old = link == null ? physical.remove(network) : physical.put(network, link);
        if (network.equals(underlying) || network.equals(current) || link != null && link.path == Path.WIFI
                || old != null && old.path == Path.WIFI) resolve();
    }

    private final ConnectivityManager.NetworkCallback links = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            candidate(network, link(caps));
        }
        @Override public void onLost(Network network) { candidate(network, null); }
    };

    static Link link(NetworkCapabilities caps) {
        boolean wifi = caps.hasTransport(TRANSPORT_WIFI), cell = caps.hasTransport(TRANSPORT_CELLULAR);
        if (wifi == cell) return new Link(Path.OTHER, -1);
        if (cell) return new Link(Path.CELLULAR, -1);
        int rssi = caps.getTransportInfo() instanceof WifiInfo info ? info.getRssi() : caps.getSignalStrength();
        if (rssi <= -127 || rssi >= 0) rssi = caps.getSignalStrength();
        int level = rssi <= -127 || rssi >= 0 ? -1 : WifiManager.calculateSignalLevel(rssi, 4);
        Internet internet = caps.hasCapability(NET_CAPABILITY_CAPTIVE_PORTAL)
                || PARTIAL >= 0 && caps.hasCapability(PARTIAL) ? Internet.LIMITED
                : caps.hasCapability(NET_CAPABILITY_VALIDATED) ? Internet.ONLINE : Internet.CHECKING;
        return new Link(Path.WIFI, level, internet);
    }
}
