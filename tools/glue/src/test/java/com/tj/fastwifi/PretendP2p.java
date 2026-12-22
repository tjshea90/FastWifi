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

/**
 * A phone's Wi-Fi Direct as Android runs it: one group at a time, a broadcast whenever it comes or goes. "Yes, I am making it" is answered at once, the
 * group is there a moment later, and until then (and while one is being taken away) every other wish is answered with BUSY (WifiP2pServiceImpl:
 * GroupNegotiationState and OngoingGroupRemovalState leave CREATE_GROUP and REMOVE_GROUP to DefaultState).
 */
@Implements(WifiP2pManager.class)
public class PretendP2p {
    static long makingMs = 700;
    static long goingMs = 200;
    /** How long the phone takes to answer a question. */
    static long answerMs = 5;
    static Looper looper;
    static WifiP2pGroup group;
    static String pass = "";
    static boolean between;
    static final List<String> made = new ArrayList<>();

    static void forget() {
        looper = null;
        group = null;
        pass = "";
        between = false;
        made.clear();
    }

    @Implementation
    protected WifiP2pManager.Channel initialize(Context c, Looper l, WifiP2pManager.ChannelListener listener) {
        looper = l;
        return ReflectionHelpers.newInstance(WifiP2pManager.Channel.class);
    }

    private static Handler android() {
        return new Handler(Looper.getMainLooper());
    }

    @Implementation
    protected void requestGroupInfo(WifiP2pManager.Channel c, WifiP2pManager.GroupInfoListener l) {
        final WifiP2pGroup g = group;
        Looper to = looper;
        android().postDelayed(() -> {
            if (to != null && to.getThread().isAlive()) {
                new Handler(to).post(() -> l.onGroupInfoAvailable(g));
            }
        }, answerMs);
    }

    @Implementation
    protected void createGroup(WifiP2pManager.Channel c, WifiP2pConfig cfg, WifiP2pManager.ActionListener l) {
        if (group != null || between) {
            new Handler(looper).post(() -> l.onFailure(WifiP2pManager.BUSY));
            return;
        }
        String name = ReflectionHelpers.getField(cfg, "networkName");
        String p = ReflectionHelpers.getField(cfg, "passphrase");
        between = true;
        new Handler(looper).post(l::onSuccess);
        android().postDelayed(() -> {
            between = false;
            pass = p;
            made.add(name + " " + p);
            put(name);
            tell();
        }, makingMs);
    }

    @Implementation
    protected void removeGroup(WifiP2pManager.Channel c, WifiP2pManager.ActionListener l) {
        boolean can = group != null && !between;
        if (l != null) {
            new Handler(looper).post(() -> {
                if (can) {
                    l.onSuccess();
                } else {
                    l.onFailure(WifiP2pManager.BUSY);
                }
            });
        }
        if (can) {
            between = true;
            android().postDelayed(() -> {
                between = false;
                group = null;
                pass = "";
                tell();
            }, goingMs);
        }
    }

    static void put(String name) {
        WifiP2pGroup g = new WifiP2pGroup();
        ReflectionHelpers.setField(g, "mNetworkName", name);
        ReflectionHelpers.setField(g, "mIsGroupOwner", true);
        group = g;
    }

    static void tell() {
        Intent i = new Intent(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        i.putExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP, group);
        RuntimeEnvironment.getApplication().sendBroadcast(i);
    }
}
