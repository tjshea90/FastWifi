package com.tj.fastwifi;

import android.content.Context;
import android.content.Intent;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** A phone's Wi-Fi Direct as Android runs it: one group at a time, and a broadcast whenever it comes or goes. */
@Implements(WifiP2pManager.class)
public class PretendP2p {
    static Looper looper;
    static WifiP2pGroup group;
    static String pass = "";
    /** Every network that was made: "name password". */
    static final List<String> made = new ArrayList<>();

    static void forget() {
        looper = null;
        group = null;
        pass = "";
        made.clear();
    }

    @Implementation
    protected WifiP2pManager.Channel initialize(Context c, Looper l, WifiP2pManager.ChannelListener listener) {
        looper = l;
        return ReflectionHelpers.newInstance(WifiP2pManager.Channel.class);
    }

    @Implementation
    protected void requestGroupInfo(WifiP2pManager.Channel c, WifiP2pManager.GroupInfoListener l) {
        final WifiP2pGroup g = group;
        new Handler(looper).post(() -> l.onGroupInfoAvailable(g));
    }

    @Implementation
    protected void createGroup(WifiP2pManager.Channel c, WifiP2pConfig cfg, WifiP2pManager.ActionListener l) {
        if (group != null) {
            new Handler(looper).post(() -> l.onFailure(WifiP2pManager.BUSY));
            return;
        }
        String name = ReflectionHelpers.getField(cfg, "networkName");
        pass = ReflectionHelpers.getField(cfg, "passphrase");
        made.add(name + " " + pass);
        put(name);
        new Handler(looper).post(l::onSuccess);
        tell();
    }

    @Implementation
    protected void removeGroup(WifiP2pManager.Channel c, WifiP2pManager.ActionListener l) {
        boolean was = group != null;
        group = null;
        if (l != null) {
            new Handler(looper).post(() -> {
                if (was) {
                    l.onSuccess();
                } else {
                    l.onFailure(WifiP2pManager.BUSY);
                }
            });
        }
        if (was) {
            tell();
        }
    }

    static void put(String name) {
        WifiP2pGroup g = new WifiP2pGroup();
        ReflectionHelpers.callInstanceMethod(g, "setNetworkName", ClassParameter.from(String.class, name));
        ReflectionHelpers.callInstanceMethod(g, "setIsGroupOwner", ClassParameter.from(boolean.class, true));
        group = g;
    }

    /** The broadcast Android sends when the group comes or goes. */
    static void tell() {
        Intent i = new Intent(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        i.putExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP, group);
        RuntimeEnvironment.getApplication().sendBroadcast(i);
    }
}
