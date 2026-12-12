package dev.howard.colorosenhance.icons;

import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetwork;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import static android.net.NetworkCapabilities.*;
import static dev.howard.colorosenhance.icons.StatusRoutes.Path.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public class StatusRoutesTest {
    private final Network cell = ShadowNetwork.newInstance(11), wifi = ShadowNetwork.newInstance(12);
    private final Network vpn = ShadowNetwork.newInstance(13);
    private final StatusSignals signals = new StatusSignals(new Handler(Looper.getMainLooper()), () -> {});
    private final StatusRoutes routes = new StatusRoutes(signals::routeChanged);
    private static final StatusRoutes.Link LTE = new StatusRoutes.Link(CELLULAR,-1);
    private static final StatusRoutes.Link WLAN = new StatusRoutes.Link(WIFI,2);
    private static NetworkCapabilities capabilities(int transport) {
        var caps = ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addTransportType(transport);
        return caps;
    }

    @Test public void onlyTheCurrentDefaultCanChangeTransportEvenIfWifiIsAlreadyValidated() {
        routes.onAvailable(cell);
        routes.onCapabilitiesChanged(cell, capabilities(TRANSPORT_CELLULAR));
        var ready = capabilities(TRANSPORT_WIFI);
        shadowOf(ready).addCapability(NET_CAPABILITY_VALIDATED);
        routes.candidate(wifi,StatusRoutes.link(ready));
        assertEquals(CELLULAR,signals.route);
        routes.candidate(wifi,WLAN);
        routes.onAvailable(wifi);
        routes.onLost(cell);
        assertEquals(CELLULAR,signals.route);
        routes.onCapabilitiesChanged(wifi,capabilities(TRANSPORT_WIFI));
        assertEquals(WIFI,signals.route);
        assertEquals(2,signals.wifiLevel);
        routes.onCapabilitiesChanged(cell,capabilities(TRANSPORT_CELLULAR));
        assertEquals(WIFI,signals.route);
        routes.onAvailable(cell);
        routes.onCapabilitiesChanged(cell,capabilities(TRANSPORT_CELLULAR));
        routes.candidate(wifi,WLAN);
        routes.onLost(wifi);
        assertEquals(CELLULAR,signals.route);
        assertEquals(-1,signals.wifiLevel);
        routes.onLost(cell);
        assertEquals(NONE,signals.route);
        assertFalse(signals.showType(true));
        routes.onCapabilitiesChanged(cell,capabilities(TRANSPORT_CELLULAR));
        assertEquals(NONE,signals.route);
    }

    @Test public void vpnUsesTheReportedUnderlyingNetworkAndDoesNotPreferAnIdleWifiConnection() {
        routes.candidate(wifi,WLAN);
        routes.candidate(cell,LTE);
        routes.onAvailable(vpn);
        var ambiguous = capabilities(TRANSPORT_VPN);
        shadowOf(ambiguous).addTransportType(TRANSPORT_WIFI);
        shadowOf(ambiguous).addTransportType(TRANSPORT_CELLULAR);
        var mixed = StatusRoutes.link(ambiguous);
        assertEquals(OTHER,mixed.path());
        routes.update(vpn,mixed,cell);
        assertEquals(CELLULAR,signals.route);
        routes.update(vpn,mixed,wifi);
        assertEquals(WIFI,signals.route);
        routes.candidate(wifi,null);
        assertEquals(OTHER,signals.route);
        assertFalse(signals.showType(true));
        routes.onLost(vpn);
        routes.candidate(wifi,WLAN);
        assertEquals(NONE,signals.route);
    }

    static final class WifiSlot extends FrameLayout {
        boolean blocked;
        WifiSlot() { super(RuntimeEnvironment.getApplication()); }
        public boolean isIconBlocked() { return blocked; }
    }

    private static void elapse(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms));
    }
    @Test public void validationGraceSurvivesRssiEventsAndIsCancelledOnRecoveryOrReplacement() {
        routes.onAvailable(wifi);
        var caps=capabilities(TRANSPORT_WIFI);
        routes.onCapabilitiesChanged(wifi,caps);
        assertFalse(signals.wifiWarning);
        elapse(2100);
        routes.onCapabilitiesChanged(wifi,caps);
        elapse(950);
        assertTrue(signals.wifiWarning);
        shadowOf(caps).addCapability(NET_CAPABILITY_VALIDATED);
        routes.onCapabilitiesChanged(wifi,caps);
        assertFalse(signals.wifiWarning);
        routes.onCapabilitiesChanged(wifi,capabilities(TRANSPORT_WIFI));
        elapse(1000);
        routes.onCapabilitiesChanged(wifi,caps);
        elapse(3500);
        assertFalse(signals.wifiWarning);
        routes.onCapabilitiesChanged(wifi,capabilities(TRANSPORT_WIFI));
        elapse(1500);
        routes.onAvailable(cell);
        routes.update(cell,LTE,null);
        elapse(3000);
        assertFalse(signals.wifiWarning);
        assertTrue(signals.showType(true));
    }
    @Test public void loginPortalIsImmediateButCannotDisplaceMobileDataOrBorrowVpnHealth() {
        var caps=capabilities(TRANSPORT_WIFI);
        shadowOf(caps).addCapability(NET_CAPABILITY_CAPTIVE_PORTAL);
        routes.onAvailable(wifi);
        routes.onCapabilitiesChanged(wifi,caps);
        assertTrue(signals.wifiWarning);
        assertTrue(signals.showWifi(true));
        routes.candidate(wifi, StatusRoutes.link(caps));
        routes.onAvailable(cell);
        routes.update(cell,LTE,null);
        assertFalse(signals.showWifi(true));
        assertTrue(signals.showType(true));
        routes.onAvailable(vpn);
        routes.candidate(cell,LTE);
        routes.update(vpn,new StatusRoutes.Link(OTHER,-1),wifi);
        assertTrue(signals.showWifi(true));
        assertTrue(signals.wifiWarning);
        routes.update(vpn,new StatusRoutes.Link(OTHER,-1),cell);
        assertFalse(signals.showWifi(true));
        routes.onLost(vpn);
        assertTrue(signals.showWifi(true));
        assertFalse(signals.showType(true));
        routes.candidate(wifi,null);
        assertFalse(signals.showWifi(true));
        assertFalse(signals.wifiWarning);
    }

    @Test public void mergedRowResizesWithoutWaitingForWifiBindingOrTheNextSpeedUpdate() throws Exception {
        var model = new StackedSignalState();
        model.accept("getDualSim",new IconStylesTest.Dual());
        model.accept("getNetworkTypeTextInfo",new IconStylesTest.Network());
        var painter = new StatusIconPainter(new IconArtwork(null),signals,model);
        painter.styles = IconStyles.STOCK.preset(true);
        signals.data = 8;
        var row = new FrameLayout(RuntimeEnvironment.getApplication());
        var bars = new FrameLayout(row.getContext());
        var signal = new StatusIconPainter.Item("stacked_mobile");
        var wireless = new WifiSlot();
        var wlan = new StatusIconPainter.Item("wifi");
        painter.items.put(bars,signal);
        painter.items.put(wireless,wlan);
        row.addView(bars);
        row.addView(wireless);
        wireless.setVisibility(View.GONE);
        routes.onAvailable(cell);
        routes.update(cell,LTE,null);
        var data = painter.plan(bars,signal,32);
        assertEquals("5GA", data.network().state());
        routes.candidate(wifi,WLAN);
        assertEquals(data.width(),painter.plan(bars,signal,32).width());
        routes.onAvailable(wifi);
        routes.update(wifi,new StatusRoutes.Link(WIFI,-1),null);
        var online = painter.plan(bars,signal,32);
        assertEquals("wifi",online.network().slot());
        assertEquals("2",online.network().state());
        routes.update(wifi,new StatusRoutes.Link(WIFI,-1,StatusRoutes.Internet.LIMITED),null);
        var limited = painter.plan(bars,signal,32);
        assertEquals("warning", limited.network().state());
        assertEquals(online.network().box(),limited.network().box());
        assertEquals("warning",limited.single().main().state());
        assertFalse(painter.unchangedRadio(online,limited));
        routes.update(wifi,WLAN,null);
        assertEquals("wifi",online.single().main().slot());
        assertEquals(data.main().box(),online.main().box());
        assertEquals(data.network().box().x(),online.network().box().x(),.01);
        assertEquals(online.main().box().extent()+online.network().box().extent(),online.width());
        wireless.blocked = true;
        assertNull(painter.plan(bars,signal,32).network());
        wireless.blocked = false;
        wireless.setVisibility(View.VISIBLE);
        assertSame(StatusIconPainter.Plan.HIDDEN,painter.plan(wireless,wlan,32));
        routes.onLost(wifi);
        var offline = painter.plan(bars,signal,32);
        assertNull(offline.network());
        assertEquals(data.main().box().extent(),offline.width());
        assertSame(StatusIconPainter.Plan.HIDDEN,painter.plan(wireless,wlan,32));
    }
}
