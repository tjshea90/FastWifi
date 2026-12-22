package com.tj.fastwifi;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.wifi.WifiManager;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowVpnService;

/** The app's screen used as a finger would, on a tablet with Android 10 and on a phone; pictures of it in tools/glue/out. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, manifest = Config.NONE, qualifiers = "w600dp-h973dp-mdpi", shadows = PretendWifi.class)
public class ScreensTest {
    private static final String OLD_A = "abcdefghjkmn";
    private static final String OLD_B = "npqrstuvwxyz";
    private static final String NEW_B = Phones.newCode(new java.util.Random(3), "");
    private Application app;
    private ActivityController<MainActivity> c;
    private MainActivity a;

    @Before
    public void clean() {
        app = RuntimeEnvironment.getApplication();
        PretendWifi.forget();
        ShadowVpnService.setPrepareResult(null); // Android has given its OK for the VPN
        TabletVpn.state = TabletVpn.State.OFF;
        TabletVpn.using = "";
        TabletVpn.detail = "";
        TabletNet.suggestErr = "";
    }

    private SharedPreferences prefs() {
        return app.getSharedPreferences("fastwifi", 0);
    }

    /** The tablet as Fast Wi-Fi 1.0.3 left it: its one code, its one suggested network, switched on. */
    private void tabletOf103(String code) {
        prefs().edit().putString("role", "tablet").putString("tabletCode", code).putString("suggested", "DIRECT-FW-FastWifi\n" + code)
                .putBoolean("tabletOn", true).commit();
        ((WifiManager) app.getSystemService(Context.WIFI_SERVICE)).addNetworkSuggestions(java.util.Collections.singletonList(
                new android.net.wifi.WifiNetworkSuggestion.Builder().setSsid("DIRECT-FW-FastWifi").setWpa2Passphrase(code).build()));
        PretendWifi.calls = 0;
    }

    private void open() {
        c = Robolectric.buildActivity(MainActivity.class).setup();
        a = c.get();
        pass(1);
    }

    private void pass(int seconds) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));
    }

    private static void all(View v, List<TextView> out) {
        if (v instanceof TextView && v.getVisibility() == View.VISIBLE) {
            out.add((TextView) v);
        }
        if (v instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
                all(((ViewGroup) v).getChildAt(i), out);
            }
        }
    }

    private String screen() {
        List<TextView> l = new ArrayList<>();
        all(a.getWindow().getDecorView(), l);
        StringBuilder sb = new StringBuilder();
        for (TextView t : l) {
            sb.append(t.getText()).append('\n');
        }
        return sb.toString();
    }

    private void press(String label) {
        List<TextView> l = new ArrayList<>();
        all(a.getWindow().getDecorView(), l);
        for (TextView t : l) {
            if (t.isClickable() && (label.equals(t.getText().toString()) || label.equals(String.valueOf(t.getContentDescription())))) {
                t.performClick();
                pass(1);
                return;
            }
        }
        throw new AssertionError("no button \"" + label + "\" on:\n" + screen());
    }

    private AlertDialog dialog() {
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("a dialog is open", d);
        assertTrue("a dialog is open", d.isShowing());
        return d;
    }

    private void type(String code, String name) {
        List<TextView> l = new ArrayList<>();
        all(dialog().getWindow().getDecorView(), l);
        int n = 0;
        for (TextView t : l) {
            if (t instanceof EditText) {
                String s = n++ == 0 ? code : name;
                if (s != null) {
                    t.setText(s);
                }
            }
        }
        assertEquals(2, n);
    }

    private String dialogWords() {
        List<TextView> l = new ArrayList<>();
        all(dialog().getWindow().getDecorView(), l);
        StringBuilder sb = new StringBuilder();
        for (TextView t : l) {
            sb.append(t.getText()).append('\n');
        }
        return sb.toString();
    }

    private void answer(int button) {
        dialog().getButton(button).performClick();
        pass(1);
    }

    private void shot(View v, String name) {
        try {
            File dir = new File(System.getProperty("shots", "out"));
            dir.mkdirs();
            Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".png"))) {
                b.compress(Bitmap.CompressFormat.PNG, 100, o);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void shot(String name) {
        shot(a.getWindow().getDecorView(), name);
    }

    private int serviceStarts() {
        int n = 0;
        Intent i;
        while ((i = shadowOf(app).getNextStartedService()) != null) {
            n += TabletVpn.START.equals(i.getAction()) ? 1 : 0;
        }
        return n;
    }

    // ------------------------------------------------------------------------------------------- the tablet

    @Test
    public void updateFrom103KeepsThePhone() {
        tabletOf103(OLD_A);
        open();
        String s = screen();
        assertTrue(s, s.contains("Saved phones\nPhone 1\nEdit\nAdd a phone\n"));
        assertTrue(s, s.contains("Turn off"));
        TabletNet.suggest(app); // what the service does when the update starts it again
        assertEquals("Android is not asked anything", 0, PretendWifi.calls);
        assertEquals("DIRECT-FW-FastWifi " + OLD_A + " -1\n", PretendWifi.all());
        shot("tablet-1-after-update");
    }

    @Test
    public void addASecondPhoneAndGoBackAndForth() {
        tabletOf103(OLD_A);
        open();
        serviceStarts();
        press("Add a phone");
        shot(dialog().getWindow().getDecorView(), "tablet-2-add");
        type(NEW_B.substring(0, 14), "Work");
        answer(AlertDialog.BUTTON_POSITIVE);
        assertTrue(dialogWords(), dialogWords().contains("This one has 14."));
        String wrong = NEW_B.replace(NEW_B.charAt(3), NEW_B.charAt(3) == 'a' ? 'b' : 'a');
        type(wrong, null);
        answer(AlertDialog.BUTTON_POSITIVE);
        assertTrue(dialogWords(), dialogWords().contains("mistyped"));
        shot(dialog().getWindow().getDecorView(), "tablet-3-mistyped");
        type(Phones.grouped(NEW_B).toUpperCase(java.util.Locale.US), null);
        answer(AlertDialog.BUTTON_POSITIVE);
        String s = screen();
        assertTrue(s, s.contains("Saved phones\nPhone 1\nEdit\n\u2713 Work\nEdit\nAdd a phone\n"));
        assertEquals("DIRECT-FW-FastWifi " + OLD_A + " -1\n" + Phones.netName(NEW_B) + " " + NEW_B + " 1\n", PretendWifi.all());
        assertEquals("the service looks again", 1, serviceStarts());
        shot("tablet-4-two-phones");
        for (int i = 0; i < 6; i++) {
            boolean one = i % 2 == 0;
            press(one ? "Phone 1" : "Work");
            s = screen();
            assertTrue(s, s.contains(one ? "\u2713 Phone 1\nEdit\nWork\n" : "Phone 1\nEdit\n\u2713 Work\n"));
            assertEquals(2, PretendWifi.has.size());
            assertTrue(PretendWifi.all(), PretendWifi.all().contains("DIRECT-FW-FastWifi " + OLD_A + (one ? " 1" : " 0")));
            assertTrue(PretendWifi.all(), PretendWifi.all().contains(NEW_B + (one ? " 0" : " 1")));
            assertEquals(1, serviceStarts());
        }
    }

    @Test
    public void theScreenFollowsThePhoneInUse() {
        tabletOf103(OLD_A);
        Prefs.setPhones(app, Phones.with(Prefs.phones(app), "", "Work", NEW_B));
        open();
        TabletVpn.state = TabletVpn.State.ON;
        TabletVpn.using = NEW_B;
        TabletVpn.phone = "192.168.49.1";
        pass(3);
        String s = screen();
        assertTrue(s, s.contains("goes through Work (192.168.49.1)"));
        assertTrue(s, s.contains("Work (in use)"));
        shot("tablet-5-in-use");
        TabletVpn.using = OLD_A;
        pass(3);
        s = screen();
        assertTrue(s, s.contains("goes through Phone 1 (192.168.49.1)") && s.contains("Phone 1 (in use)") && !s.contains("Work (in use)"));
    }

    @Test
    public void renameAndRemove() {
        tabletOf103(OLD_A);
        Prefs.setPhones(app, Phones.with(Prefs.phones(app), "", "Work", NEW_B));
        open();
        press("Edit Phone 1");
        shot(dialog().getWindow().getDecorView(), "tablet-6-edit");
        type(null, "Home");
        answer(AlertDialog.BUTTON_POSITIVE);
        assertTrue(screen(), screen().contains("Home\nEdit\nWork\n"));
        assertEquals("the code stays", OLD_A, Prefs.phones(app).get(0).code);
        Prefs.setFirstPhone(app, NEW_B);
        Prefs.setLastPhone(app, NEW_B);
        press("Edit Work");
        answer(AlertDialog.BUTTON_NEUTRAL);
        shot(dialog().getWindow().getDecorView(), "tablet-7-remove");
        answer(AlertDialog.BUTTON_POSITIVE);
        assertFalse(screen(), screen().contains("Work"));
        assertFalse("its code is kept nowhere", prefs().getAll().toString().contains(NEW_B));
        assertFalse(PretendWifi.all(), PretendWifi.all().contains(NEW_B));
        press("Edit Home");
        answer(AlertDialog.BUTTON_NEUTRAL);
        answer(AlertDialog.BUTTON_POSITIVE);
        assertTrue(Prefs.phones(app).isEmpty());
        assertEquals("", PretendWifi.all());
        assertFalse("the old code does not come back", prefs().contains("tabletCode"));
    }

    @Test
    public void twoPhonesWithCodesOf10AreExplained() {
        tabletOf103(OLD_A);
        open();
        press("Add a phone");
        type(OLD_B, "Second");
        answer(AlertDialog.BUTTON_POSITIVE);
        String s = screen();
        assertTrue(s, s.contains("Phone 1, Second: their own networks have the same name"));
        assertEquals("DIRECT-FW-FastWifi " + OLD_B + " 1\n", PretendWifi.all());
        shot("tablet-8-two-old-codes");
        press("Edit Second");
        type(NEW_B, null);
        answer(AlertDialog.BUTTON_POSITIVE);
        s = screen();
        assertFalse(s, s.contains("have the same name"));
        assertEquals(2, PretendWifi.has.size());
        assertTrue(PretendWifi.all(), PretendWifi.all().contains("DIRECT-FW-FastWifi " + OLD_A) && PretendWifi.all().contains(NEW_B + " 1"));
    }

    @Test
    public void aNewTabletAsksForThePhoneFirst() {
        open();
        press("This is the tablet");
        shot("tablet-0-new");
        press("Turn on");
        assertFalse(Prefs.tabletOn(app));
        type(NEW_B, "");
        answer(AlertDialog.BUTTON_POSITIVE);
        assertTrue("switched on once the phone is saved", Prefs.tabletOn(app));
        assertEquals(1, serviceStarts());
        assertTrue(screen(), screen().contains("Phone 1\nEdit\n") && screen().contains("Turn off"));
        assertEquals(Phones.netName(NEW_B) + " " + NEW_B + " 0\n", PretendWifi.all());
    }

    @Test
    public void androidSaysNoToSuggestions() {
        tabletOf103(OLD_A);
        open();
        PretendWifi.disallowed = true;
        press("Add a phone");
        type(NEW_B, "Work");
        answer(AlertDialog.BUTTON_POSITIVE);
        TabletVpn.state = TabletVpn.State.WAITING;
        TabletVpn.detail = "Turn on Fast Wi-Fi on one of the saved phones.";
        pass(3);
        assertTrue(screen(), screen().contains("Pick " + Phones.netName(NEW_B) + " in Wi-Fi settings once"));
        PretendWifi.disallowed = false;
        press("\u2713 Work");
        assertTrue("asked again", PretendWifi.all().contains(NEW_B));
        assertEquals("", TabletNet.suggestErr);
    }

    @Test
    public void restartTellsAndroid10TheOrderAgain() {
        tabletOf103(OLD_A);
        Prefs.setPhones(app, Phones.with(Prefs.phones(app), "", "Work", NEW_B));
        Prefs.setFirstPhone(app, NEW_B);
        TabletNet.suggest(app);
        PretendWifi.calls = 0;
        TabletNet.suggest(app);
        assertEquals(0, PretendWifi.calls);
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        TabletNet.suggest(app);
        assertEquals("an update of the app is no restart", 0, PretendWifi.calls);
        new BootReceiver().onReceive(app, new Intent(Intent.ACTION_BOOT_COMPLETED));
        TabletNet.suggest(app);
        assertEquals("one network taken out and put back", 2, PretendWifi.calls);
        assertTrue(PretendWifi.all(), PretendWifi.all().contains(NEW_B + " 1") && PretendWifi.all().contains(OLD_A + " -1"));
    }

    // ------------------------------------------------------------------------------------------- the phone

    @Test
    @Config(sdk = 34, qualifiers = "w384dp-h832dp-mdpi")
    public void phoneScreen() {
        prefs().edit().putString("role", "phone").putString("code", OLD_A).commit();
        open();
        String s = screen();
        assertTrue(s, s.contains("abcd efgh jkmn") && s.contains("This code is from version 1.0 and goes on working"));
        shot("phone-1-old-code");
        press("Make a new code");
        String code = Prefs.code(app);
        s = screen();
        assertTrue(s, Phones.isNew(code) && s.contains(Phones.grouped(code)) && s.contains(Phones.netName(code)) && !s.contains("version 1.0"));
        shot("phone-2-new-code");
    }
}
