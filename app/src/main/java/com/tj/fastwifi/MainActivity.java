package com.tj.fastwifi;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.net.VpnService;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * The one screen. First start: "This is the phone" or "This is the tablet". Then the phone screen (on/off, the code, the mode) or the
 * tablet screen (on/off, the saved phones). Plain views, no libraries: the app stays small for the 2 GB tablet.
 */
public class MainActivity extends Activity {
    private static final int ASK_PERMISSIONS = 1;
    private static final int ASK_VPN = 2;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private TextView status;
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!shown.equals(tabletFacts())) {
                build(); // another phone is in use now, or the notification switched it off
            } else {
                showStatus();
            }
            ui.postDelayed(this, 2000L);
        }
    };
    /** What the tablet screen's buttons were built from ("" on the other screens). */
    private String shown = "";

    private String tabletFacts() {
        return "tablet".equals(Prefs.role(this)) ? Prefs.tabletOn(this) + " " + TabletVpn.using : "";
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);
        sv.addView(root);
        setContentView(sv);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
    }

    private void build() {
        root.removeAllViews();
        status = null;
        shown = tabletFacts();
        String role = Prefs.role(this);
        if ("phone".equals(role)) {
            buildPhone();
        } else if ("tablet".equals(role)) {
            buildTablet();
        } else {
            buildChoose();
        }
        showStatus();
    }

    // ------------------------------------------------------------------------------------------- first start

    private void buildChoose() {
        title("Fast Wi-Fi");
        text("The tablet's internet goes through the phone's own connection, over Wi-Fi. Install this app on both. Which one is this?");
        button("This is the phone", v -> {
            Prefs.setRole(this, "phone");
            build();
        });
        button("This is the tablet", v -> {
            Prefs.setRole(this, "tablet");
            build();
        });
    }

    private void switchRole() {
        PhoneService.stop(this);
        TabletVpn.stop(this);
        Prefs.setRole(this, "");
        build();
    }

    // ------------------------------------------------------------------------------------------- phone

    private void buildPhone() {
        title("Fast Wi-Fi: phone");
        status = text("");
        boolean on = Prefs.phoneOn(this);
        button(on ? "Turn off" : "Turn on", v -> {
            if (Prefs.phoneOn(this)) {
                PhoneService.stop(this);
            } else {
                askPhonePermissions();
                PhoneService.start(this);
            }
            ui.postDelayed(this::build, 300);
        });

        heading("Code for the tablet");
        String mine = Prefs.code(this);
        TextView code = text(Phones.grouped(mine));
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setTextIsSelectable(true);
        text("Type it once on the tablet, under Add a phone. It is also the password of this phone's own network, " + Phones.netName(mine) + ".");
        if (!Phones.isNew(mine)) {
            text("This code is from version 1.0 and goes on working. Is this one of several phones for the same tablet? Then press Make a new code"
                    + " here and type that on the tablet: it gives this phone a network name of its own, so the tablet can tell the phones apart.");
        }
        button("Make a new code", v -> {
            Prefs.newCode(this);
            PhoneService.refresh(this);
            build();
        });

        heading("How the tablet reaches the phone");
        CheckBox own = new CheckBox(this);
        own.setText("Phone's own network (Wi-Fi Direct). Turn the hotspot OFF and Wi-Fi ON on the phone.");
        own.setChecked(Prefs.ownNetwork(this));
        own.setOnCheckedChangeListener((x, checked) -> {
            Prefs.setOwnNetwork(this, checked);
            PhoneService.refresh(this);
            build();
        });
        root.addView(own);
        text("Unticked: the tablet joins the phone's hotspot as usual and this app carries its traffic over it.");

        heading("Setup");
        if (!PhoneService.hasGroupPermission(this) || (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS))) {
            button("Allow what the app needs", v -> askPhonePermissions());
        }
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (Prefs.ownNetwork(this) && wm != null && !wm.isWifiEnabled()) {
            button("Turn the phone's Wi-Fi on", v -> openWifi());
        }
        batteryButton();
        button("Switch this device to tablet", v -> switchRole());
    }

    private void askPhonePermissions() {
        List<String> ask = new ArrayList<>();
        if (!PhoneService.hasGroupPermission(this)) {
            ask.add(PhoneService.groupPermission());
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            ask.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!ask.isEmpty()) {
            requestPermissions(ask.toArray(new String[0]), ASK_PERMISSIONS);
        }
    }

    // ------------------------------------------------------------------------------------------- tablet

    private void buildTablet() {
        title("Fast Wi-Fi: tablet");
        status = text("");
        boolean on = Prefs.tabletOn(this);
        button(on ? "Turn off" : "Turn on", v -> {
            if (Prefs.tabletOn(this)) {
                TabletVpn.stop(this);
                ui.postDelayed(this::build, 300);
            } else if (Prefs.phones(this).isEmpty()) {
                phoneDialog(null, true);
            } else {
                TabletNet.suggest(this);
                TabletNet.scan(this);
                turnTabletOn();
            }
        });

        List<Phones.Phone> phones = Prefs.phones(this);
        String first = Prefs.firstPhone(this);
        heading("Saved phones");
        for (Phones.Phone p : phones) {
            phoneRow(p, phones.size() > 1 && p.code.equals(first));
        }
        button("Add a phone", v -> phoneDialog(null, false));
        if (phones.size() > 1) {
            text("The tablet joins whichever of these phones is on, by itself. If more than one is on, the one marked \u2713 comes first: tap a phone"
                    + " to mark it.");
        }
        List<Phones.Phone> same = Phones.sameNet(phones);
        if (!same.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (Phones.Phone p : same) {
                names.append(names.length() == 0 ? "" : ", ").append(p.name);
            }
            text(names + ": their own networks have the same name (their codes are from version 1.0), so the tablet cannot tell them apart and joins only"
                    + " the marked one. Put version 1.1 on these phones, press Make a new code on all but one of them, and type the new code here"
                    + " under Edit. This does not matter if you use their hotspots.");
        }
        text("A phone's own network: the tablet joins it by itself (Android may ask once whether to allow the app's suggested networks: say yes)."
                + " A phone's hotspot: join it once in Wi-Fi settings as usual, and this app finds out which phone it is.");

        heading("Options");
        CheckBox quic = new CheckBox(this);
        quic.setText("Block QUIC (apps fall back to TCP, which the phone carries faster)");
        quic.setChecked(Prefs.blockQuic(this));
        quic.setOnCheckedChangeListener((x, checked) -> {
            Prefs.setBlockQuic(this, checked);
            if (Prefs.tabletOn(this)) {
                TabletVpn.stop(this);
                ui.postDelayed(() -> TabletVpn.start(this), 800);
            }
        });
        root.addView(quic);
        button("Open Wi-Fi settings", v -> startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        batteryButton();
        button("Switch this device to phone", v -> switchRole());
    }

    /** One saved phone: a tap marks it as the first choice, Edit changes or removes it. */
    private void phoneRow(Phones.Phone p, boolean first) {
        LinearLayout row = new LinearLayout(this);
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setText((first ? "\u2713 " : "") + p.name + (p.code.equals(TabletVpn.using) ? " (in use)" : ""));
        b.setOnClickListener(v -> choose(p));
        row.addView(b, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button edit = new Button(this);
        edit.setAllCaps(false);
        edit.setText("Edit");
        edit.setContentDescription("Edit " + p.name);
        edit.setOnClickListener(v -> phoneDialog(p, false));
        row.addView(edit, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void choose(Phones.Phone p) {
        Prefs.setFirstPhone(this, p.code);
        phonesChanged();
    }

    /** The list or the first choice changed: tell Android, look for the networks now, and let the service look again if it is on. */
    private void phonesChanged() {
        TabletNet.suggest(this);
        TabletNet.scan(this);
        if (Prefs.tabletOn(this)) {
            TabletVpn.start(this);
        }
        build();
    }

    /** Add a phone (p = null) or change this one. thenOn: the tablet is switched on once it is saved. */
    private void phoneDialog(Phones.Phone p, boolean thenOn) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        EditText code = new EditText(this);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setTypeface(Typeface.MONOSPACE);
        code.setHint("Code on the phone's screen");
        EditText name = new EditText(this);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setHint("Name (" + Phones.freeName(Prefs.phones(this)) + ")");
        if (p != null) {
            code.setText(Phones.grouped(p.code));
            name.setText(p.name);
        }
        TextView wrong = new TextView(this);
        wrong.setPadding(0, dp(4), 0, 0);
        box.addView(code);
        box.addView(name);
        box.addView(wrong);
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(p == null ? "Add a phone" : p.name)
                .setView(sv)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null);
        if (p != null) {
            b.setNeutralButton("Remove", (d, w) -> askRemove(p));
        }
        AlertDialog d = b.create();
        d.show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> { // set here, so a wrong code does not close the dialog
            String c = Phones.clean(code.getText().toString());
            boolean same = p != null && p.code.equals(c); // a code that 1.0 saved is not looked at again for a new name
            String why = same ? null : Phones.problem(c);
            if (why != null) {
                wrong.setText(why);
                return;
            }
            d.dismiss();
            save(p, name.getText().toString(), c);
            if (thenOn) {
                turnTabletOn();
            }
        });
    }

    private void save(Phones.Phone was, String name, String code) {
        Prefs.setPhones(this, Phones.with(Prefs.phones(this), was == null ? "" : was.code, name, code));
        if (was == null || was.code.equals(Prefs.firstPhone(this))) {
            Prefs.setFirstPhone(this, code); // a phone that was just added is the one the user is about to use
        }
        phonesChanged();
    }

    private void askRemove(Phones.Phone p) {
        new AlertDialog.Builder(this)
                .setTitle("Remove " + p.name + "?")
                .setMessage("To use it again you type its code again.")
                .setPositiveButton("Remove", (d, w) -> {
                    Prefs.setPhones(this, Phones.without(Prefs.phones(this), p.code));
                    phonesChanged();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void turnTabletOn() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, ASK_PERMISSIONS);
        }
        Intent consent;
        try {
            consent = VpnService.prepare(this);
        } catch (RuntimeException e) {
            consent = null;
        }
        if (consent != null) {
            startActivityForResult(consent, ASK_VPN);
            return;
        }
        TabletVpn.start(this);
        ui.postDelayed(this::build, 300);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == ASK_VPN) {
            if (result == RESULT_OK) {
                TabletVpn.start(this);
            }
            build();
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if ("phone".equals(Prefs.role(this))) {
            PhoneService.refresh(this);
        }
        build();
    }

    // ------------------------------------------------------------------------------------------- status

    private void showStatus() {
        if (status == null) {
            return;
        }
        String role = Prefs.role(this);
        status.setText("phone".equals(role) ? phoneStatus() : tabletStatus());
    }

    private String phoneStatus() {
        if (!Prefs.phoneOn(this)) {
            return "Off.";
        }
        StringBuilder s = new StringBuilder();
        FastRelayCore k = PhoneService.core;
        if (k == null || !k.running()) {
            s.append(PhoneService.relayErr.isEmpty() ? "Starting..." : PhoneService.relayErr);
        } else {
            s.append("On. Waiting for the tablet on port ").append(FastProto.PORT).append('.');
        }
        if (Prefs.ownNetwork(this)) {
            s.append("\nOwn network: ").append(PhoneService.groupUp ? Phones.netName(Prefs.code(this)) + " is up."
                    : PhoneService.groupErr.isEmpty() ? "starting..." : PhoneService.groupErr);
        } else {
            s.append("\nOver the hotspot: turn the phone's hotspot on and let the tablet join it.");
        }
        if (k != null && k.lastTabletAt > 0) {
            long ago = (System.currentTimeMillis() - k.lastTabletAt) / 1000;
            s.append("\nTablet last seen ").append(ago < 60 ? ago + " s" : ago / 60 + " min").append(" ago (").append(k.lastTablet).append(").");
            s.append("\nCarried: ").append(mb(k.bytesDown)).append(" down, ").append(mb(k.bytesUp)).append(" up, ")
                    .append(k.pairs).append(" open connections.");
        }
        if (k != null && k.denied > 0) {
            s.append("\nTurned away ").append(k.denied).append(" tries with another code (a tablet that looks for its other phones also does this).");
        }
        return s.toString();
    }

    private String tabletStatus() {
        if (!Prefs.tabletOn(this)) {
            return TabletVpn.state == TabletVpn.State.PERMISSION ? TabletVpn.detail : "Off.";
        }
        switch (TabletVpn.state) {
            case ON: {
                TunStack e = TabletVpn.engine;
                StringBuilder s = new StringBuilder("On: the tablet's internet goes through " + TabletVpn.usingName(this) + " ("
                        + TabletVpn.phone + ").");
                long mins = (SystemClock.elapsedRealtime() - TabletVpn.onSince) / 60_000L;
                s.append("\nFor ").append(mins).append(" min.");
                if (e != null) {
                    s.append("\nCarried: ").append(mb(e.tcpDown + e.udpDown)).append(" down, ").append(mb(e.tcpUp + e.udpUp))
                            .append(" up, ").append(e.open).append(" open connections.");
                }
                return s.toString();
            }
            case WAITING:
                return "Waiting. " + TabletVpn.detail + (TabletNet.suggestErr.isEmpty() ? "" : "\n" + TabletNet.suggestErr);
            case PERMISSION:
                return TabletVpn.detail;
            default:
                return "Starting...";
        }
    }

    private static String mb(long bytes) {
        return bytes < 10L << 20 ? (bytes >> 10) + " KB" : (bytes >> 20) + " MB";
    }

    // ------------------------------------------------------------------------------------------- shared

    private void batteryButton() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) {
            return;
        }
        button("Let it run in the background (battery)", v -> {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException e) {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            }
        });
    }

    private void openWifi() {
        try {
            startActivity(new Intent(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_WIFI : Settings.ACTION_WIFI_SETTINGS));
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS));
        }
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void title(String s) {
        TextView t = text(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        t.setTypeface(Typeface.DEFAULT_BOLD);
    }

    private void heading(String s) {
        TextView t = text(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(18), 0, dp(4));
    }

    private TextView text(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setPadding(0, dp(4), 0, dp(4));
        root.addView(t);
        return t;
    }

    private void button(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(l);
        root.addView(b, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
