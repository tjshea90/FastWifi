package com.tj.fastwifi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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

/** {@link PhoneService} when the user is quicker than Wi-Fi Direct, which needs about a second to make a network and says BUSY meanwhile. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, shadows = PretendP2p.class)
public class PressedTwiceTest {
    private Application app;
    private ServiceController<PhoneService> s;
    private boolean gone;

    @Before
    public void phone() {
        app = RuntimeEnvironment.getApplication();
        PretendP2p.forget();
        PhoneService.groupUp = false;
        PhoneService.groupErr = "";
        shadowOf(app).grantPermissions("android.permission.NEARBY_WIFI_DEVICES", "android.permission.POST_NOTIFICATIONS");
        ((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).setWifiEnabled(true);
        app.getSharedPreferences("fastwifi", 0).edit().putString("role", "phone").putBoolean("phoneOn", true).commit();
        Prefs.code(app);
    }

    @After
    public void off() {
        if (s != null) {
            s.destroy();
        }
    }

    private void start() {
        Intent i = new Intent(app, PhoneService.class).setAction(PhoneService.START);
        gone = false;
        if (s == null) {
            s = Robolectric.buildService(PhoneService.class, i).create().startCommand(0, 1);
        } else {
            s.withIntent(i).startCommand(0, 2);
        }
    }

    /** Lets time pass on the phone, ten milliseconds at a time. */
    private void later(long ms) {
        for (long t = 0; t < ms; t += 10) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
            if (s != null && shadowOf(s.get()).isStoppedBySelf()) {
                s.destroy();
                s = null;
                gone = true;
                PretendP2p.looper = null;
            }
            Looper l = PretendP2p.looper;
            for (int n = 0; s != null && l == null && n < 100; n++) { // the service's thread is really another thread until Wi-Fi Direct is asked for
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                l = PretendP2p.looper;
            }
            if (l != null) {
                shadowOf(l).idle();
            }
        }
    }

    private void newCode() {
        Prefs.newCode(app);
        start();
    }

    private void right(String when) {
        String s = when + ": made " + PretendP2p.made + ", now " + PretendP2p.pass + ", the screen shows " + Prefs.code(app) + ", up=" + PhoneService.groupUp;
        System.out.println("  " + s);
        assertNotNull(s, PretendP2p.group);
        assertEquals(s, Prefs.code(app), PretendP2p.pass);
        assertTrue(s, PhoneService.groupUp);
    }

    private void twice(long apart) {
        start();
        later(5000);
        newCode();
        later(apart);
        newCode();
        later(120_000);
        right("a second new code after " + apart + " ms");
    }

    @Test
    public void newCodeOnce() {
        start();
        later(5000);
        newCode();
        later(120_000);
        right("one new code");
    }

    @Test
    public void newCodeTwice400() {
        twice(400);
    }

    @Test
    public void newCodeTwice600() {
        twice(600);
    }

    @Test
    public void newCodeTwice800() {
        twice(800);
    }

    @Test
    public void newCodeTwice1000() {
        twice(1000);
    }

    @Test
    public void newCodeTwice2500() {
        twice(2500);
    }

    @Test
    public void newCodeRightAfterTurnOn() {
        start();
        later(400);
        newCode();
        later(120_000);
        right("a new code 400 ms after Turn on");
    }

    private void turnOff() {
        Prefs.setPhoneOn(app, false);
        s.withIntent(new Intent(app, PhoneService.class).setAction(PhoneService.STOP)).startCommand(0, 3);
    }

    private void turnOffAfter(int ms) {
        start();
        later(ms);
        turnOff();
        later(60_000);
        assertNull("off: nothing of ours is left on the air", PretendP2p.group);
        assertTrue("and the service has ended", gone);
    }

    @Test
    public void turnOffWhileItIsMade() {
        turnOffAfter(400);
    }

    @Test
    public void turnOffWhenItIsUp() {
        turnOffAfter(5000);
    }

    /** Off and on again at once: the service goes on and the network comes back. */
    @Test
    public void offAndOnAgain() {
        for (int gap : new int[] {300, 1000, 4000}) {
            start();
            later(5000);
            turnOff();
            later(gap);
            Prefs.setPhoneOn(app, true);
            start();
            later(60_000);
            right("on again after " + gap + " ms");
        }
    }

    @Test
    public void toTheHotspotWhileItIsMade() {
        start();
        later(400);
        Prefs.setOwnNetwork(app, false);
        start();
        later(60_000);
        assertNull("the hotspot was chosen, so our own network is to go", PretendP2p.group);
    }

    @Test
    public void backFromTheHotspot() {
        start();
        later(400);
        Prefs.setOwnNetwork(app, false);
        start();
        later(60_000);
        if (PretendP2p.group != null) { // Wi-Fi switched off for the hotspot, as the screen asks
            PretendP2p.group = null;
            PretendP2p.pass = "";
            PretendP2p.tell();
        }
        later(5000);
        Prefs.setOwnNetwork(app, true);
        start();
        later(60_000);
        right("own network chosen again");
    }
}
