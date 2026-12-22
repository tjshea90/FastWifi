package com.tj.fastwifi;

import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import java.util.ArrayList;
import java.util.List;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowWifiManager;

/** What Android 10 does with suggested networks: one per network name, never changed in place (WifiNetworkSuggestionsManager). */
@Implements(WifiManager.class)
public class PretendWifi extends ShadowWifiManager {
    static final List<WifiNetworkSuggestion> has = new ArrayList<>();
    static int calls;
    static boolean disallowed;

    static void forget() {
        has.clear();
        calls = 0;
        disallowed = false;
    }

    /** "name password order", one a line. */
    static String all() {
        StringBuilder sb = new StringBuilder();
        for (WifiNetworkSuggestion n : has) {
            sb.append((n.wifiConfiguration.SSID + " " + n.wifiConfiguration.preSharedKey).replace("\"", "")).append(' ')
                    .append(n.wifiConfiguration.priority).append('\n');
        }
        return sb.toString();
    }

    @Implementation
    @Override
    protected int addNetworkSuggestions(List<WifiNetworkSuggestion> l) {
        calls++;
        if (disallowed) {
            return WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED;
        }
        for (WifiNetworkSuggestion n : l) {
            for (WifiNetworkSuggestion x : has) {
                if (x.wifiConfiguration.SSID.equals(n.wifiConfiguration.SSID)) {
                    return WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE;
                }
            }
        }
        has.addAll(l);
        return WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS;
    }

    @Implementation
    protected int removeNetworkSuggestions(List<WifiNetworkSuggestion> l) {
        calls++;
        for (WifiNetworkSuggestion n : l) {
            has.removeIf(x -> x.wifiConfiguration.SSID.equals(n.wifiConfiguration.SSID));
        }
        return WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS;
    }
}
