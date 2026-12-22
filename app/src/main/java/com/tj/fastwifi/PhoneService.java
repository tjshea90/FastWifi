package com.tj.fastwifi;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.ConnectivityManager;
import android.net.DnsResolver;
import android.net.Network;
import android.net.wifi.WifiManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.List;

/**
 * Phone side. Two things, both taken from LinkMeter's Fast Wi-Fi (its docs/FAST_WIFI.md):
 * 1. The relay ({@link FastRelayCore}, port 8797): the tablet's connections are opened by THIS app, so they are the phone's own traffic,
 *    not tethered traffic. Only a tablet that knows the code gets in ({@link FastProto#key} of {@link Prefs#code}), and only from a private
 *    address on the phone's Wi-Fi side. DNS goes to the phone's own resolver. A partial wake lock is held only while traffic flows.
 * 2. In "own network" mode, a Wi-Fi Direct group ({@link Phones#netName}) on 2.4 GHz with the code as its password (the hotspot stays off),
 *    which the tablet joins like any Wi-Fi network. Android serves it "local only", so the tablet's internet can only go through the relay.
 *
 * No root, no Shizuku: everything here is an ordinary app API. What a generic phone cannot do for an app (switch its Wi-Fi on, switch
 * the hotspot off) the screen asks the user to do.
 */
public class PhoneService extends Service {
    static final String START = "com.tj.fastwifi.PHONE_START";
    static final String STOP = "com.tj.fastwifi.PHONE_STOP";
    private static final String CHANNEL = "phone";
    private static final int NOTE_ID = 1;

    /** For the screen (written by the service). */
    static volatile boolean running;
    static volatile String relayErr = "";
    static volatile boolean groupUp;
    static volatile String groupErr = "";
    static volatile FastRelayCore core;

    private HandlerThread thread;
    private Handler h;
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel channel;
    private BroadcastReceiver watcher;
    private PowerManager.WakeLock wake;
    private volatile List<byte[]> keys = Collections.emptyList();
    private int againTries;
    private boolean stopping;

    static void start(Context c) {
        Prefs.setPhoneOn(c, true);
        c.startForegroundService(new Intent(c, PhoneService.class).setAction(START));
    }

    static void stop(Context c) {
        Prefs.setPhoneOn(c, false);
        if (running) {
            c.startService(new Intent(c, PhoneService.class).setAction(STOP));
        }
    }

    /** The permission Android wants for a Wi-Fi Direct group: Nearby Wi-Fi devices (13+), else precise location. */
    static String groupPermission() {
        return Build.VERSION.SDK_INT >= 33 ? "android.permission.NEARBY_WIFI_DEVICES" : Manifest.permission.ACCESS_FINE_LOCATION;
    }

    static boolean hasGroupPermission(Context c) {
        return c.checkSelfPermission(groupPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("phone");
        thread.start();
        h = new Handler(thread.getLooper());
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? START : intent.getAction();
        if (STOP.equals(a)) {
            Prefs.setPhoneOn(this, false); // the screen's switch and the notification's "Turn off" both end here
            stopping = true;
            h.post(() -> {
                unwatch();
                stopRelay();
                stopForeground(true);
                offId = startId;
                offTries = 10;
                off.run();
            });
            return START_NOT_STICKY;
        }
        if (!Prefs.phoneOn(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        stopping = false;
        foreground("Starting...");
        h.post(() -> {
            keys = Collections.singletonList(FastProto.key(Prefs.code(this)));
            startRelay();
            watch();
            if (Prefs.ownNetwork(this)) {
                againTries = 0;
                again.run(); // only if it is not up as it should be: do not throw the tablet off it
            } else {
                removeGroup();
                groupErr = "";
            }
            note();
        });
        return START_STICKY;
    }

    private int offId;
    private int offTries;
    /** Switched off: our network goes too. Android can be busy making it, so it is asked again for five seconds; only then the service ends. */
    private final Runnable off = new Runnable() {
        @Override
        public void run() {
            h.removeCallbacks(this);
            if (!stopping) {
                return; // switched on again
            }
            removeGroup();
            if (offTries-- > 0) {
                h.postDelayed(this, 500);
            } else {
                stopSelf(offId); // does nothing when it is being switched on again this very moment
            }
        }
    };

    /** The screen changed the mode or the code: apply it (keys, group). */
    static void refresh(Context c) {
        if (running) {
            c.startService(new Intent(c, PhoneService.class).setAction(START));
        }
    }

    @Override
    public void onDestroy() {
        running = false;
        if (h != null) {
            h.removeCallbacksAndMessages(null);
        }
        unwatch();
        removeGroupNow();
        stopRelay();
        if (thread != null) {
            thread.quitSafely();
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------------------------------- the relay

    private void startRelay() {
        FastRelayCore k = core;
        if (k != null && k.running()) {
            running = true;
            return;
        }
        final Context app = getApplicationContext();
        final FastRelayCore[] me = new FastRelayCore[1];
        k = new FastRelayCore(FastProto.PORT, () -> keys, (q, answer) -> dns(app, q, answer), (addr, port) -> {
            byte[] b = new byte[4];
            Ip4.w32(b, 0, addr);
            try {
                return new InetSocketAddress(InetAddress.getByAddress(b), port);
            } catch (UnknownHostException e) {
                throw new IllegalStateException(e); // four bytes are always an address
            }
        }, on -> busy(me[0], on));
        me[0] = k;
        try {
            k.start();
            core = k;
            relayErr = "";
            running = true;
        } catch (IOException e) {
            core = null;
            relayErr = "Port " + FastProto.PORT + " is taken by another app (" + e.getMessage() + "). An older Fast Wi-Fi still running? Restart the phone.";
            running = true; // the service runs and says why
        }
    }

    private void stopRelay() {
        FastRelayCore k = core;
        core = null;
        if (k != null) {
            k.stop();
        }
        releaseWake();
        running = false;
    }

    /** A DNS question from the tablet, asked through the phone's own resolver; a failure answers SERVFAIL so nobody waits. */
    private static void dns(Context c, byte[] q, FastRelayCore.Answer answer) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            DnsResolver.getInstance().rawQuery(n, q, DnsResolver.FLAG_EMPTY, Runnable::run, new CancellationSignal(),
                    new DnsResolver.Callback<byte[]>() {
                        @Override
                        public void onAnswer(byte[] reply, int rcode) {
                            answer.done(reply != null && reply.length >= 12 ? reply : FastProto.servfail(q));
                        }

                        @Override
                        public void onError(DnsResolver.DnsException e) {
                            answer.done(FastProto.servfail(q));
                        }
                    });
        } catch (RuntimeException e) {
            answer.done(FastProto.servfail(q));
        }
    }

    /** Relayed traffic began or has been quiet a while: the CPU is kept awake only while it flows. Runs on the relay's thread. */
    private synchronized void busy(FastRelayCore who, boolean on) {
        if (who != core) {
            return; // a stopped relay says nothing about the wake lock any more
        }
        try {
            android.os.Process.setThreadPriority(on ? android.os.Process.THREAD_PRIORITY_DISPLAY : android.os.Process.THREAD_PRIORITY_DEFAULT);
        } catch (RuntimeException ignored) {
            // ordinary priority
        }
        try {
            if (wake == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FastWifi:relay");
                wake.setReferenceCounted(false);
            }
            if (on) {
                wake.acquire(15 * 60 * 1000L); // the relay says "still busy" every minute; this only ends a lock nobody renews
            } else if (wake.isHeld()) {
                wake.release();
            }
        } catch (RuntimeException ignored) {
            // no wake lock: the relay still works, slower with the screen off
        }
    }

    private synchronized void releaseWake() {
        try {
            if (wake != null && wake.isHeld()) {
                wake.release();
            }
        } catch (RuntimeException ignored) {
            // nothing held
        }
    }

    // ------------------------------------------------------------------------------------------- the phone's own network

    private boolean initP2p() {
        if (p2p == null) {
            p2p = (WifiP2pManager) getApplicationContext().getSystemService(Context.WIFI_P2P_SERVICE);
        }
        if (p2p != null && channel == null) {
            channel = p2p.initialize(getApplicationContext(), thread.getLooper(), () -> {
                channel = null; // Android dropped the connection: the next try makes a new one
                groupUp = false;
            });
        }
        return p2p != null && channel != null;
    }

    /** Makes the group (service thread). Says why not in {@link #groupErr}; tries again when the Wi-Fi comes on. */
    private void makeGroup() {
        if (stopping || !Prefs.ownNetwork(this)) {
            return;
        }
        h.removeCallbacks(again);
        if (!hasGroupPermission(this)) {
            groupErr = Build.VERSION.SDK_INT >= 33 ? "Allow \"Nearby devices\" for this app (button below)."
                    : "Allow location for this app (button below): Android wants it for Wi-Fi Direct.";
            note();
            return;
        }
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null && !wm.isWifiEnabled()) {
            groupErr = "Turn the phone's Wi-Fi on (it does not need to join any network). The network starts by itself then.";
            groupUp = false;
            note();
            return;
        }
        if (!initP2p()) {
            groupErr = "This phone has no Wi-Fi Direct.";
            note();
            return;
        }
        groupErr = "Starting the network...";
        note();
        // A group of ours from an earlier run makes the new one fail as "busy": remove it first, then make ours. A group of ANOTHER app
        // (LinkMeter's, a phone's own sharing feature) is left alone: this app never turns off another app's network.
        p2p.requestGroupInfo(channel, g -> {
            if (g != null && !ours(g.getNetworkName())) {
                groupUp = false;
                foreign = true;
                groupErr = "Another app's Wi-Fi Direct network (" + g.getNetworkName() + ") is on, and a phone has only one. Turn it off in"
                        + " that app (LinkMeter's Fast Wi-Fi, for one); this network then starts by itself.";
                note();
                return;
            }
            foreign = false;
            replaceGroup();
        });
    }

    /** One of our names (this code's, or an earlier code's), or the name this phone gave our group last time (some phones ignore the name asked for). */
    private boolean ours(String name) {
        return name != null && (name.startsWith(Phones.OLD_NET) || name.equals(ourName));
    }

    private volatile String ourName = "";
    /** The code the group was made with (its name and password come from it). */
    private volatile String madeWith = "";
    private volatile boolean foreign;

    private void replaceGroup() {
        groupUp = false; // it goes on purpose: the watcher must not take that for Android ending it, and make it again and again
        p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                h.postDelayed(PhoneService.this::createGroup, 300);
            }

            @Override
            public void onFailure(int reason) {
                h.post(PhoneService.this::createGroup);
            }
        });
    }

    @SuppressWarnings("MissingPermission")
    private void createGroup() {
        if (stopping || channel == null) {
            return;
        }
        try {
            final String code = Prefs.code(this);
            WifiP2pConfig cfg = new WifiP2pConfig.Builder()
                    .setNetworkName(Phones.netName(code))
                    .setPassphrase(code)
                    .setGroupOperatingBand(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
                    .build();
            p2p.createGroup(channel, cfg, new WifiP2pManager.ActionListener() {
                @Override
                public void onSuccess() {
                    madeWith = code;
                    h.postDelayed(() -> check(8), 500);
                }

                @Override
                public void onFailure(int reason) {
                    groupUp = false;
                    groupErr = reason(reason);
                    note();
                    retryLater();
                }
            });
        } catch (RuntimeException e) {
            groupUp = false;
            groupErr = "Android refused Wi-Fi Direct: " + e.getMessage();
            note();
        }
    }

    /** Looks (up to tries times, half a second apart) whether our group is there now. */
    @SuppressWarnings("MissingPermission")
    private void check(final int tries) {
        if (stopping || channel == null) {
            return;
        }
        try {
            p2p.requestGroupInfo(channel, g -> {
                if (g != null && g.isGroupOwner()) {
                    if (!Prefs.ownNetwork(this)) { // the hotspot was chosen while it was being made
                        removeGroup();
                        if (tries > 0) {
                            h.postDelayed(() -> check(tries - 1), 500); // until it is gone: Android can be busy with it for a moment
                        }
                        return;
                    }
                    groupUp = true;
                    againTries = 0;
                    ourName = g.getNetworkName();
                    groupErr = Phones.netName(madeWith).equals(g.getNetworkName()) ? ""
                            : "This phone named the network " + g.getNetworkName() + " (pick that one on the tablet).";
                    note();
                } else if (tries > 0) {
                    h.postDelayed(() -> check(tries - 1), 500);
                } else {
                    groupErr = "The network did not show up.";
                    note();
                    retryLater();
                }
            });
        } catch (RuntimeException e) {
            groupErr = "Android refused Wi-Fi Direct: " + e.getMessage();
            note();
        }
    }

    /** A few more tries (3, 6, 9, 12, 15 s), then it waits for the Wi-Fi to change or the user. */
    private void retryLater() {
        if (againTries < 5 && !stopping) {
            againTries++;
            later(3000L * againTries);
        }
    }

    /** One more try after ms, unless the network is up by then. One is planned at a time. */
    private void later(long ms) {
        h.removeCallbacks(again);
        h.postDelayed(again, ms);
    }

    private final Runnable again = () -> {
        if (!groupUp || !madeWith.equals(Prefs.code(this))) {
            makeGroup();
        }
    };

    private static String reason(int r) {
        switch (r) {
            case WifiP2pManager.P2P_UNSUPPORTED:
                return "This phone does not offer Wi-Fi Direct groups. Untick \"Phone's own network\" and use the hotspot instead.";
            case WifiP2pManager.BUSY:
                return "Wi-Fi Direct is busy. Turn the phone's hotspot off, and Fast Wi-Fi in LinkMeter if it is on.";
            case WifiP2pManager.ERROR:
                return "Wi-Fi Direct had an internal error. Switch the phone's Wi-Fi off and on.";
            default:
                return "Wi-Fi Direct said no (code " + r + ").";
        }
    }

    /** Removes OUR group only: another app's Wi-Fi Direct network (LinkMeter's) is never turned off by this app. */
    @SuppressWarnings("MissingPermission")
    private void removeGroup() {
        groupUp = false;
        final WifiP2pManager m = p2p;
        final WifiP2pManager.Channel ch = channel;
        if (m == null || ch == null) {
            return;
        }
        try {
            m.requestGroupInfo(ch, g -> {
                if (g != null && ours(g.getNetworkName())) {
                    try {
                        m.removeGroup(ch, null);
                    } catch (RuntimeException ignored) {
                        // gone
                    }
                }
            });
        } catch (RuntimeException ignored) {
            // no group
        }
    }

    private void removeGroupNow() {
        removeGroup();
    }

    /** Wi-Fi switched on: make the group. Our group went away: make it again (a few times). */
    private void watch() {
        if (watcher != null) {
            return;
        }
        watcher = new BroadcastReceiver() {
            @Override
            public void onReceive(Context x, Intent i) {
                if (stopping || !Prefs.ownNetwork(PhoneService.this)) {
                    return;
                }
                if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(i.getAction())) {
                    int s = i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, WifiManager.WIFI_STATE_UNKNOWN);
                    if (s == WifiManager.WIFI_STATE_ENABLED && !groupUp) {
                        againTries = 0;
                        later(1500);
                    } else if (s == WifiManager.WIFI_STATE_DISABLED) {
                        groupUp = false;
                        groupErr = "The phone's Wi-Fi is off. Turn it on and the network starts by itself.";
                        note();
                    }
                    return;
                }
                WifiP2pGroup g = i.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_GROUP);
                boolean owner = g != null && g.isGroupOwner();
                boolean ours = owner && ours(g.getNetworkName());
                if (!owner && foreign) {
                    foreign = false; // the other app's network is gone: ours can start now
                    againTries = 0;
                    later(1000);
                    return;
                }
                if (owner && !ours) {
                    return; // another app's network; makeGroup already said so
                }
                if (ours) {
                    if (!groupUp) {
                        groupUp = true;
                        note();
                    }
                } else if (groupUp) {
                    groupUp = false;
                    groupErr = "The network went away; making it again.";
                    note();
                    retryLater();
                }
            }
        };
        IntentFilter f = new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(watcher, f, null, h, Context.RECEIVER_NOT_EXPORTED); // the system's own broadcasts still arrive
            } else {
                registerReceiver(watcher, f, null, h);
            }
        } catch (RuntimeException e) {
            watcher = null;
        }
    }

    private void unwatch() {
        BroadcastReceiver w = watcher;
        watcher = null;
        if (w != null) {
            try {
                unregisterReceiver(w);
            } catch (RuntimeException ignored) {
                // gone
            }
        }
    }

    // ------------------------------------------------------------------------------------------- the notification

    /** The notification's line now. */
    private void note() {
        String line;
        if (!relayErr.isEmpty()) {
            line = relayErr;
        } else if (!Prefs.ownNetwork(this)) {
            line = "Relay on. The tablet uses it over your hotspot.";
        } else if (groupUp) {
            line = "On. Network " + Phones.netName(Prefs.code(this)) + " is up for the tablet.";
        } else {
            line = groupErr.isEmpty() ? "Starting the network..." : groupErr;
        }
        foreground(line);
    }

    private void foreground(String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Fast Wi-Fi (phone)", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 1,
                new Intent(this, PhoneService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_note)
                .setContentTitle("Fast Wi-Fi for the tablet")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_note), "Turn off", off).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTE_ID, n);
            }
        } catch (RuntimeException e) {
            android.util.Log.w("FastWifi", "notification refused: " + e);
        }
    }
}
