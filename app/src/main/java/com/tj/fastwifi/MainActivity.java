package com.tj.fastwifi;

import android.Manifest;
import android.app.Activity;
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
 * tablet screen (type the code, on/off). Plain views, no libraries: the app stays small for the 2 GB tablet.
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
            showStatus();
            ui.postDelayed(this, 2000L);
        }
    };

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
        TextView code = text(Prefs.grouped(Prefs.code(this)));
        code.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setTextIsSelectable(true);
        text("Type it once on the tablet. It is also the password of the phone's own network, " + Prefs.NET_NAME + ".");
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

    private EditText codeBox;

    private void buildTablet() {
        title("Fast Wi-Fi: tablet");
        status = text("");
        boolean on = Prefs.tabletOn(this);
        button(on ? "Turn off" : "Turn on", v -> {
            if (Prefs.tabletOn(this)) {
                TabletVpn.stop(this);
                ui.postDelayed(this::build, 300);
            } else {
                saveCode();
                turnTabletOn();
            }
        });

        heading("Code from the phone");
        codeBox = new EditText(this);
        codeBox.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        codeBox.setTypeface(Typeface.MONOSPACE);
        codeBox.setHint("abcd efgh jkmn");
        codeBox.setText(Prefs.grouped(Prefs.tabletCode(this)));
        root.addView(codeBox);
        button("Save the code", v -> {
            saveCode();
            if (Prefs.tabletOn(this)) {
                TabletVpn.start(this); // looks again with the new code
            }
            build();
        });
        text("With the phone's own network, the tablet joins " + Prefs.NET_NAME + " by itself once the code is saved (Android may ask once"
                + " whether to allow the app's suggested network: say yes). With the hotspot, join the phone's hotspot as usual.");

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

    private void saveCode() {
        if (codeBox == null) {
            return;
        }
        String c = Prefs.clean(codeBox.getText().toString());
        if (!c.equals(Prefs.tabletCode(this))) {
            Prefs.setTabletCode(this, c);
        }
        if (c.length() >= 8) {
            TabletNet.suggest(this, c);
            TabletNet.scan(this);
        }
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
            s.append("\nOwn network: ").append(PhoneService.groupUp ? Prefs.NET_NAME + " is up."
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
            s.append("\nTurned away ").append(k.denied).append(" tries with a wrong code.");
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
                StringBuilder s = new StringBuilder("On: the tablet's internet goes through the phone (" + TabletVpn.phone + ").");
                long mins = (SystemClock.elapsedRealtime() - TabletVpn.onSince) / 60_000L;
                s.append("\nFor ").append(mins).append(" min.");
                if (e != null) {
                    s.append("\nCarried: ").append(mb(e.tcpDown + e.udpDown)).append(" down, ").append(mb(e.tcpUp + e.udpUp))
                            .append(" up, ").append(e.open).append(" open connections.");
                }
                return s.toString();
            }
            case WAITING:
                return "Waiting for the phone. " + TabletVpn.detail;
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
