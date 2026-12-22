package com.tj.fastwifi;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Build;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Tablet side: which Wi-Fi it is on, where the phone is on it, and the suggestions that let Android join the phones' networks by itself. */
final class TabletNet {
    private TabletNet() {}

    /** What the last suggestion said ("" = fine). */
    static volatile String suggestErr = "";

    /** The tablet's Wi-Fi network (not a VPN), or null. */
    static Network wifi(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return n;
                }
            }
        } catch (RuntimeException ignored) {
            // nothing known
        }
        return null;
    }

    /**
     * The phone's address on that Wi-Fi: the network's default gateway (the phone, whether it is the phone's own Wi-Fi Direct network,
     * 192.168.49.1, or its hotspot), else the gateway the Wi-Fi manager knows. "" when unknown.
     */
    @SuppressWarnings("deprecation")
    static String phoneHost(Context c, Network n) {
        Context app = c.getApplicationContext();
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
            if (lp != null) {
                for (RouteInfo r : lp.getRoutes()) {
                    InetAddress g = r.getGateway();
                    if (r.isDefaultRoute() && g instanceof Inet4Address && !g.isAnyLocalAddress()) {
                        return g.getHostAddress();
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // the next way
        }
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            DhcpInfo d = wm.getDhcpInfo();
            if (d != null && d.gateway != 0) {
                int g = d.gateway;
                return (g & 0xFF) + "." + ((g >> 8) & 0xFF) + "." + ((g >> 16) & 0xFF) + "." + ((g >> 24) & 0xFF);
            }
        } catch (RuntimeException ignored) {
            // unknown
        }
        return "";
    }

    /**
     * Suggests the saved phones' own networks to Android (only what changed since the last time). Android 10 does not let an app add a
     * network, but it may suggest some, which Android joins by itself whenever one is in range; the first time it asks "Allow suggested Wi-Fi
     * networks?". Picking a network once in Wi-Fi settings works as well.
     */
    static synchronized void suggest(Context c) {
        List<Phones.Net> has = Prefs.suggested(c);
        List<Phones.Net> want = Phones.nets(Prefs.phones(c), Prefs.firstPhone(c));
        suggestErr = "";
        if (has.size() == want.size() && has.containsAll(want)) {
            return;
        }
        final WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            return;
        }
        Prefs.setSuggested(c, Phones.sync(has, want, new Phones.Suggest() {
            @Override
            public int add(Phones.Net n) {
                String why;
                try {
                    int r = wm.addNetworkSuggestions(list(n));
                    if (r == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS) {
                        return 0;
                    }
                    if (r == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE) {
                        return Phones.DUPLICATE;
                    }
                    why = "code " + r;
                } catch (RuntimeException e) {
                    why = e.getMessage();
                }
                suggestErr = "Android does not let this app suggest the phone's network (" + why + "). Pick " + n.ssid + " in Wi-Fi settings once,"
                        + " with the phone's code as its password.";
                return 1;
            }

            @Override
            public void remove(Phones.Net n) {
                try {
                    wm.removeNetworkSuggestions(list(n));
                } catch (RuntimeException ignored) {
                    // Android did not have it
                }
            }
        }));
    }

    /** The tablet was restarted: Android 10 keeps the suggested networks but forgets which one comes first, so that is told again. */
    static synchronized void restarted(Context c) {
        if (Build.VERSION.SDK_INT > 29) {
            return;
        }
        List<Phones.Net> has = new ArrayList<>();
        for (Phones.Net n : Prefs.suggested(c)) {
            has.add(new Phones.Net(n.ssid, n.pass, false));
        }
        Prefs.setSuggested(c, has);
    }

    private static List<WifiNetworkSuggestion> list(Phones.Net n) {
        return Collections.singletonList(new WifiNetworkSuggestion.Builder()
                .setSsid(n.ssid)
                .setWpa2Passphrase(n.pass)
                .setIsAppInteractionRequired(false)
                .setPriority(n.first ? 1 : 0)
                .build());
    }

    /** Asks Android to look for networks now, so it joins sooner (allowed a few times a minute). */
    @SuppressWarnings("deprecation")
    static void scan(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wm.startScan();
            }
        } catch (RuntimeException ignored) {
            // Android looks by itself a little later
        }
    }
}
