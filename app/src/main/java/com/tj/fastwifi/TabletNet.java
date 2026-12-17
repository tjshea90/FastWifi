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
import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Collections;
import java.util.List;

/** Tablet side: which Wi-Fi it is on, where the phone is on it, and the suggestion that lets Android join the phone's network by itself. */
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
     * Suggests the phone's own network to Android (again only when the code changed). Android 10 does not let an app add a network, but
     * it may suggest one, which Android joins by itself whenever it is in range; the first time it asks "Allow suggested Wi-Fi networks?".
     * Picking it once in Wi-Fi settings works as well.
     */
    static boolean suggest(Context c, String code) {
        if (code.length() < 8) {
            suggestErr = "";
            return false;
        }
        String key = Prefs.NET_NAME + "\n" + code;
        String done = Prefs.suggested(c);
        if (key.equals(done)) {
            return true;
        }
        WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            return false;
        }
        try {
            if (!done.isEmpty()) {
                int nl = done.indexOf('\n');
                wm.removeNetworkSuggestions(list(done.substring(0, nl), done.substring(nl + 1))); // the old code is no use
            }
            int r = wm.addNetworkSuggestions(list(Prefs.NET_NAME, code));
            boolean ok = r == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS || r == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE;
            if (ok) {
                Prefs.setSuggested(c, key);
                suggestErr = "";
            } else {
                suggestErr = "Android did not take the suggested network (code " + r + "). Pick " + Prefs.NET_NAME + " in Wi-Fi settings once.";
            }
            return ok;
        } catch (RuntimeException e) {
            suggestErr = "Android did not take the suggested network: " + e.getMessage();
            return false;
        }
    }

    private static List<WifiNetworkSuggestion> list(String ssid, String pass) {
        return Collections.singletonList(new WifiNetworkSuggestion.Builder()
                .setSsid(ssid)
                .setWpa2Passphrase(pass)
                .setIsAppInteractionRequired(false)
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
