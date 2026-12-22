package com.tj.fastwifi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Looper;
import java.time.Duration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

/** The phone's own network ({@link PhoneService} with a pretend Wi-Fi Direct): its name and password, and that it is made once and then left alone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, shadows = PretendP2p.class)
public class PhoneGroupTest {
    private static final String OLD = "abcdefghjkmn";
    private Application app;
    private ServiceController<PhoneService> s;

    @Before
    public void phone() {
        app = RuntimeEnvironment.getApplication();
        PretendP2p.forget();
        shadowOf(app).grantPermissions("android.permission.NEARBY_WIFI_DEVICES", "android.permission.POST_NOTIFICATIONS");
        shadowOf((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).setWifiEnabled(true);
        app.getSharedPreferences("fastwifi", 0).edit().putString("role", "phone").putBoolean("phoneOn", true).putString("code", OLD).commit();
    }

    @After
    public void off() {
        if (s != null) {
            s.destroy();
        }
    }

    private void start() {
        Intent i = new Intent(app, PhoneService.class).setAction(PhoneService.START);
        if (s == null) {
            s = Robolectric.buildService(PhoneService.class, i).create().startCommand(0, 1);
        } else {
            s.withIntent(i).startCommand(0, 2);
        }
        later(3);
    }

    /** Lets time pass on the phone. */
    private void later(int seconds) {
        for (int i = 0; i < seconds * 4; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
            Looper l = PretendP2p.looper;
            if (l != null) {
                shadowOf(l).idle();
            } else {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
    }

    @Test
    public void updatedPhoneKeepsItsNetwork() {
        start();
        assertEquals("[DIRECT-FW-FastWifi " + OLD + "]", PretendP2p.made.toString());
        assertTrue(PhoneService.groupUp);
        later(120);
        assertEquals("made once", 1, PretendP2p.made.size());
    }

    /** 1.0.3 made the network again and again after this, a few seconds apart. */
    @Test
    public void newCodeMakesTheNetworkOnce() {
        start();
        Prefs.newCode(app);
        String code = Prefs.code(app);
        assertNotEquals(OLD, code);
        start();
        later(120);
        System.out.println("made: " + PretendP2p.made);
        assertEquals("once with the old code, once with the new", 2, PretendP2p.made.size());
        assertTrue(PretendP2p.made.get(1).endsWith(" " + code));
        assertTrue(PhoneService.groupUp);
        assertEquals("", PhoneService.groupErr);
    }

    @Test
    public void newCodeGivesItsOwnName() {
        start();
        Prefs.newCode(app);
        String first = Prefs.code(app);
        start();
        Prefs.newCode(app);
        String second = Prefs.code(app);
        start();
        later(30);
        assertEquals("[DIRECT-FW-FastWifi " + OLD + ", " + Phones.netName(first) + " " + first + ", " + Phones.netName(second) + " " + second + "]",
                PretendP2p.made.toString());
        assertNotEquals(Phones.netName(first), Phones.netName(second));
    }

    /** Android's answer to a permission question, say, starts the service again: a tablet on the network must not notice. */
    @Test
    public void startedAgainLeavesTheNetworkAlone() {
        start();
        start();
        start();
        later(30);
        assertEquals(1, PretendP2p.made.size());
    }

    @Test
    public void androidEndsTheNetworkAndItComesBack() {
        start();
        PretendP2p.group = null;
        PretendP2p.tell();
        later(1);
        assertFalse(PhoneService.groupUp);
        later(10);
        assertTrue(PhoneService.groupUp);
        later(120);
        assertEquals(2, PretendP2p.made.size());
    }

    @Test
    public void anotherAppsNetworkIsLeftAlone() {
        start(); // so that the looper is known
        PretendP2p.made.clear();
        PretendP2p.put("DIRECT-LM-LinkMeter");
        PhoneService.groupUp = false;
        start();
        later(60);
        assertEquals("[]", PretendP2p.made.toString());
        assertEquals("DIRECT-LM-LinkMeter", PretendP2p.group.getNetworkName());
        assertTrue(PhoneService.groupErr, PhoneService.groupErr.contains("DIRECT-LM-LinkMeter"));
        PretendP2p.group = null;
        PretendP2p.tell();
        later(10);
        assertEquals("ours starts by itself then", 1, PretendP2p.made.size());
    }

    @Test
    public void wifiOffAndOn() {
        start();
        WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        shadowOf(wm).setWifiEnabled(false);
        PretendP2p.group = null;
        app.sendBroadcast(new Intent(WifiManager.WIFI_STATE_CHANGED_ACTION).putExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_DISABLED));
        PretendP2p.tell();
        later(60);
        assertFalse(PhoneService.groupUp);
        shadowOf(wm).setWifiEnabled(true);
        app.sendBroadcast(new Intent(WifiManager.WIFI_STATE_CHANGED_ACTION).putExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_ENABLED));
        later(60);
        assertTrue(PhoneService.groupUp);
        assertEquals(2, PretendP2p.made.size());
    }
}
