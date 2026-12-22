package com.tj.fastwifi;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tablet side, from LinkMeter's FastVpn: every app's internet traffic goes into this VPN and {@link TunStack} carries it to the relay in
 * this app on the phone, which opens the real connections itself.
 *
 * The VPN is only up while the relay of a saved phone answers at the gateway of the Wi-Fi the tablet is on. Otherwise it is down
 * and the service waits: it looks again at every Wi-Fi change, and every 30 s, 1, 2, 4, 5 minutes meanwhile. So the tablet connects BY
 * ITSELF when it sees a phone's network: Android joins the suggested network, this service sees the new Wi-Fi, pings the phone, and the
 * VPN goes up. Private addresses stay outside the VPN.
 *
 * Several phones can be saved ({@link Phones}). Which of them the Wi-Fi leads to is found by asking the relay with each saved phone's code,
 * the one used last first ({@link #attempt}); it says yes to its own code only. Another phone's Wi-Fi is another network to Android, so moving
 * from one phone to the next is an ordinary Wi-Fi change here.
 *
 * Stays on until the user switches it off ({@link Prefs#tabletOn}): after a restart of the tablet it starts again (BootReceiver).
 */
public class TabletVpn extends VpnService {
    static final String START = "com.tj.fastwifi.TABLET_START";
    static final String STOP = "com.tj.fastwifi.TABLET_STOP";
    private static final String CHANNEL = "tablet";
    private static final int NOTE_ID = 2;
    private static final long RETRY_MS = 30_000L;
    private static final long REVOKE_WINDOW_MS = 10 * 60_000L;

    enum State { OFF, WAITING, ON, PERMISSION }

    /** For the screen. */
    static volatile State state = State.OFF;
    static volatile String detail = "";
    static volatile TunStack engine;
    static volatile String phone = "";
    /** The code of the saved phone the VPN goes through now ("" = none). */
    static volatile String using = "";
    static volatile long onSince;

    private HandlerThread worker;
    private Handler h;
    private ParcelFileDescriptor pfd;
    private AndroidTun tun;
    private ConnectivityManager.NetworkCallback callback;
    private volatile Network wifi;
    private volatile InetSocketAddress relay;
    private volatile boolean wanted;
    private WifiManager.WifiLock wifiLock;
    private BroadcastReceiver screenReceiver;
    private final List<Long> revokedAt = new ArrayList<>();

    static void start(Context c) {
        Prefs.setTabletOn(c, true);
        try {
            c.startForegroundService(new Intent(c, TabletVpn.class).setAction(START));
        } catch (RuntimeException e) {
            detail = "Android did not let the app start now: " + e.getMessage();
        }
    }

    static void stop(Context c) {
        Prefs.setTabletOn(c, false);
        if (state == State.OFF) {
            return;
        }
        try {
            c.startService(new Intent(c, TabletVpn.class).setAction(STOP));
        } catch (RuntimeException ignored) {
            // not running
        }
    }

    /** True when Android lets the app set up its VPN without asking. */
    static boolean consent(Context c) {
        try {
            return VpnService.prepare(c) == null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        worker = new HandlerThread("tablet-vpn");
        worker.start();
        h = new Handler(worker.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? START : intent.getAction();
        if (STOP.equals(a)) {
            Prefs.setTabletOn(this, false);
            h.post(() -> {
                wanted = false;
                down(State.OFF, "");
                unwatch();
                stopForeground(true);
                stopSelf();
            });
            return START_NOT_STICKY;
        }
        if (!Prefs.tabletOn(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (state == State.ON) {
            foregroundOn(); // the saved phones changed while it is on
        } else {
            foreground("Fast Wi-Fi is starting", "Looking for the phone.");
        }
        h.post(() -> {
            wanted = true;
            TabletNet.suggest(this);
            watch();
            retryMs = RETRY_MS;
            if (engine != null && Phones.byCode(Prefs.phones(this), using) == null) {
                tearDown(); // the phone in use was removed, or it has a new code
            }
            attempt();
        });
        return START_STICKY;
    }

    @Override
    public void onRevoke() {
        // Android took the VPN away (another VPN app, or its VPN settings). The user's choice stays: put it back if Android still allows it
        // (at most 3 times in 10 minutes), else the screen asks for the OK again.
        h.post(() -> {
            if (!Prefs.tabletOn(this)) {
                wanted = false;
                down(State.OFF, "");
                unwatch();
                stopForeground(true);
                stopSelf();
                return;
            }
            long now = SystemClock.elapsedRealtime();
            revokedAt.add(now);
            while (now - revokedAt.get(0) > REVOKE_WINDOW_MS) {
                revokedAt.remove(0);
            }
            h.removeCallbacks(retry);
            if (consent(this) && revokedAt.size() <= 3) {
                down(State.WAITING, "Android took the VPN away; putting it back.");
                h.postDelayed(retry, 2000L);
            } else {
                down(State.PERMISSION, consent(this) ? "Another VPN app keeps taking over. Open this app and press Turn on."
                        : "Android turned the VPN off. Open this app and press Turn on to give the OK again.");
            }
        });
    }

    @Override
    public void onDestroy() {
        wanted = false;
        if (h != null) {
            h.removeCallbacksAndMessages(null);
        }
        tearDown();
        unwatch();
        if (state != State.PERMISSION) {
            state = State.OFF;
        }
        engine = null;
        if (worker != null) {
            worker.quitSafely();
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------------------------------- up and down (service thread)

    private final Runnable retry = this::attempt;
    private long retryMs = RETRY_MS;

    private void attempt() {
        h.removeCallbacks(retry);
        if (!wanted) {
            return;
        }
        TunStack e = engine;
        if (e != null && e.running()) {
            return;
        }
        if (!consent(this)) {
            down(State.PERMISSION, "Android needs your OK for the VPN. Open this app and press Turn on.");
            return;
        }
        List<Phones.Phone> all = Prefs.phones(this);
        if (all.isEmpty()) {
            down(State.WAITING, "Add a phone first: open this app on the tablet and press Add a phone.");
            return;
        }
        Network n = TabletNet.wifi(this);
        wifi = n;
        if (n == null) {
            TabletNet.scan(this);
            down(State.WAITING, "Turn on Fast Wi-Fi on " + (all.size() == 1 ? all.get(0).name : "one of the saved phones")
                    + " (and its hotspot, if you use that). Is it on already? Then switch this tablet's Wi-Fi off and on: Android can wait up to"
                    + " ten minutes before it goes back to a phone by itself.");
            return; // the network callback calls again when a Wi-Fi comes
        }
        String host = TabletNet.phoneHost(this, n);
        if (host.isEmpty()) {
            waitAgain("The phone's address on this Wi-Fi is not known yet.");
            return;
        }
        InetSocketAddress r = new InetSocketAddress(host, FastProto.PORT);
        Phones.Phone p = null;
        int answer = NO_ANSWER;
        for (Phones.Phone q : Phones.order(all, Prefs.lastPhone(this), Prefs.firstPhone(this))) {
            answer = probe(n, r, q.code);
            if (!wanted) {
                return;
            }
            if (answer != FastProto.DENIED) { // only "I do not know this code" is a reason to try the next phone's
                p = answer == FastProto.OK ? q : null;
                break;
            }
        }
        if (p == null) {
            waitAgain(trouble(answer, all, host));
            return;
        }
        try {
            up(n, r, p);
            retryMs = RETRY_MS;
        } catch (IOException | RuntimeException ex) {
            tearDown();
            waitAgain("The VPN could not be set up: " + ex.getMessage());
        }
    }

    private static String trouble(int answer, List<Phones.Phone> all, String host) {
        if (answer == NO_ANSWER) {
            return "Fast Wi-Fi is not on on the phone this tablet's Wi-Fi leads to, or LinkMeter's Fast Wi-Fi network is on there instead ("
                    + host + ").";
        }
        if (answer != FastProto.DENIED) {
            return "The phone answered oddly (" + answer + ").";
        }
        return all.size() == 1 ? "A phone answered, but not with " + all.get(0).name + "'s code. If it is another phone, press Add a phone. If it is "
                + all.get(0).name + ", it has a new code: press Edit and type that."
                : "A phone answered, but it is none of the saved ones, or it has a new code. Press Add a phone, or Edit at its name.";
    }

    private void waitAgain(String why) {
        down(State.WAITING, why + " Looking again " + (retryMs < 60_000L ? "in half a minute" : "in " + retryMs / 60_000L + " minutes")
                + ", and at once when the Wi-Fi changes.");
        h.postDelayed(retry, retryMs);
        retryMs = Math.min(5 * 60_000L, retryMs * 2);
    }

    private static final int NO_ANSWER = -1;

    /** What the relay at r says to this code: {@link FastProto#OK}, {@link FastProto#DENIED} (another phone's code), or {@link #NO_ANSWER}. */
    private int probe(Network n, InetSocketAddress r, String code) {
        try (Socket s = new Socket()) {
            n.bindSocket(s);
            s.connect(r, 3000);
            s.setSoTimeout(3000);
            s.getOutputStream().write(FastProto.ping(FastProto.key(code)));
            return s.getInputStream().read(); // -1 when it hangs up without a word
        } catch (IOException e) {
            return NO_ANSWER;
        }
    }

    private void up(Network n, InetSocketAddress r, Phones.Phone p) throws IOException {
        if (engine != null || pfd != null) {
            tearDown();
        }
        Builder b = new Builder();
        b.setSession("Fast Wi-Fi");
        b.setMtu(FastProto.MTU);
        b.addAddress(Ip4.str(FastProto.VPN_ADDR), FastProto.VPN_PREFIX);
        b.addRoute(Ip4.str(FastProto.VPN_ADDR & (-1 << (32 - FastProto.VPN_PREFIX))), FastProto.VPN_PREFIX);
        for (int[] route : FastProto.publicRoutes()) {
            b.addRoute(Ip4.str(route[0]), route[1]);
        }
        b.addDnsServer(Ip4.str(FastProto.VPN_DNS));
        b.setUnderlyingNetworks(new Network[] {n});
        b.setMetered(false);
        b.setConfigureIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        ParcelFileDescriptor fd = b.establish();
        if (fd == null) {
            down(State.PERMISSION, "Android needs your OK for the VPN. Open this app and press Turn on.");
            return;
        }
        pfd = fd;
        relay = r;
        try {
            tun = new AndroidTun(fd);
        } catch (ErrnoException e) {
            throw new IOException(e.getMessage());
        }
        TunStack e = new TunStack(tun, link, eventsFor(++engineGen), FastProto.key(p.code));
        e.blockQuic(Prefs.blockQuic(this));
        e.early(true);
        e.onThreadStart(() -> android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_FOREGROUND));
        engine = e;
        e.start();
        startPool();
        phone = r.getAddress().getHostAddress();
        using = p.code;
        if (!p.code.equals(Prefs.lastPhone(this))) {
            Prefs.setLastPhone(this, p.code);
        }
        onSince = SystemClock.elapsedRealtime();
        state = State.ON;
        detail = "";
        watchScreen();
        foregroundOn();
    }

    private void foregroundOn() {
        foreground("Fast Wi-Fi is on", "The tablet's internet goes through " + usingName(this) + ".");
    }

    /** The name of the phone in use, as the user calls it now. */
    static String usingName(Context c) {
        Phones.Phone p = Phones.byCode(Prefs.phones(c), using);
        return p == null ? "the phone" : p.name;
    }

    private void down(State s, String why) {
        tearDown();
        state = s;
        detail = why;
        if (wanted) {
            foreground(s == State.PERMISSION ? "Fast Wi-Fi needs your OK" : "Fast Wi-Fi is waiting for the phone", why);
        }
    }

    private void tearDown() {
        unwatchScreen();
        releaseWifi();
        stopPool();
        TunStack e = engine;
        engine = null;
        AndroidTun t = tun;
        tun = null;
        if (e != null) {
            e.stop();
        }
        if (t != null) {
            t.wake();
        }
        if (e != null) {
            try {
                e.join(2000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        if (t != null) {
            t.close();
        }
        ParcelFileDescriptor fd = pfd;
        pfd = null;
        if (fd != null) {
            try {
                fd.close(); // the VPN goes away with its descriptor: the tablet's apps use the Wi-Fi directly again
            } catch (IOException ignored) {
                // closed
            }
        }
        relay = null;
        using = "";
    }

    // ------------------------------------------------------------------------------------------- the Wi-Fi radio

    /**
     * While the VPN is up AND the screen is on, the tablet's Wi-Fi radio is kept out of power save (power save adds up to ~100 ms to the
     * first packet after a quiet moment, which a page feels). With the screen off the lock is let go of, so a resting tablet saves battery.
     */
    private void watchScreen() {
        if (screenReceiver == null) {
            screenReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent i) {
                    if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                        holdWifi();
                    } else {
                        releaseWifi();
                    }
                }
            };
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            try {
                registerReceiver(screenReceiver, f, null, h);
            } catch (RuntimeException e) {
                screenReceiver = null;
            }
        }
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null || pm.isInteractive()) {
            holdWifi();
        }
    }

    private void unwatchScreen() {
        BroadcastReceiver r = screenReceiver;
        screenReceiver = null;
        if (r != null) {
            try {
                unregisterReceiver(r);
            } catch (RuntimeException ignored) {
                // gone
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void holdWifi() {
        try {
            if (wifiLock == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm == null) {
                    return;
                }
                wifiLock = wm.createWifiLock(Build.VERSION.SDK_INT >= 34 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        : WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FastWifi:tablet");
                wifiLock.setReferenceCounted(false);
            }
            if (!wifiLock.isHeld()) {
                wifiLock.acquire();
            }
        } catch (RuntimeException ignored) {
            // the radio keeps its own power save
        }
    }

    private void releaseWifi() {
        try {
            if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
            }
        } catch (RuntimeException ignored) {
            // already let go
        }
    }

    // ------------------------------------------------------------------------------------------- the Wi-Fi network

    private void watch() {
        if (callback != null) {
            return;
        }
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network n) {
                h.post(TabletVpn.this::wifiChanged);
            }

            @Override
            public void onLinkPropertiesChanged(Network n, LinkProperties lp) {
                h.post(TabletVpn.this::wifiChanged);
            }

            @Override
            public void onLost(Network n) {
                h.post(TabletVpn.this::wifiChanged);
            }
        };
        try {
            cm.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback, h);
        } catch (RuntimeException e) {
            callback = null;
        }
    }

    private void unwatch() {
        if (callback == null) {
            return;
        }
        try {
            ((ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(callback);
        } catch (RuntimeException ignored) {
            // gone
        }
        callback = null;
    }

    /** The Wi-Fi came, went or changed: if the VPN no longer sits on the Wi-Fi and phone it was made for, it is made again (or waits). */
    private void wifiChanged() {
        if (!wanted) {
            return;
        }
        retryMs = RETRY_MS;
        Network n = TabletNet.wifi(this);
        TunStack e = engine;
        if (e != null && e.running()) {
            InetSocketAddress r = relay;
            String host = TabletNet.phoneHost(this, n);
            if (n != null && n.equals(wifi) && r != null && host.equals(r.getAddress().getHostAddress())) {
                return; // same Wi-Fi, same phone
            }
            tearDown();
        }
        attempt();
    }

    // ------------------------------------------------------------------------------------------- the engine's needs

    private final TunStack.Link link = new TunStack.Link() {
        @Override
        public InetSocketAddress relay() {
            return relay;
        }

        @Override
        public SocketChannel tcp() throws IOException {
            SocketPool p = pool;
            SocketChannel ready = p == null ? null : p.take();
            if (ready != null && ready.isOpen()) {
                return ready;
            }
            return newRelaySocket();
        }

        @Override
        public DatagramChannel udp() throws IOException {
            DatagramChannel ch = DatagramChannel.open();
            if (!protect(ch.socket())) {
                ch.close();
                throw new IOException("Android did not let the relay socket bypass the VPN");
            }
            Network n = wifi;
            if (n != null) {
                n.bindSocket(ch.socket());
            }
            return ch;
        }
    };

    /** Relay sockets made ahead on a helper thread (protect + bind are system calls that would stall the engine's one thread). */
    private static final int POOL_SIZE = 8;
    private volatile SocketPool pool;
    private ExecutorService poolHelper;

    private SocketChannel newRelaySocket() throws IOException {
        SocketChannel ch = SocketChannel.open();
        try {
            if (!protect(ch.socket())) {
                throw new IOException("Android did not let the relay socket bypass the VPN");
            }
            Network n = wifi;
            if (n != null) {
                n.bindSocket(ch.socket());
            }
        } catch (IOException | RuntimeException e) {
            try {
                ch.close();
            } catch (IOException ignored) {
                // closed
            }
            throw e;
        }
        return ch;
    }

    private void startPool() {
        stopPool();
        poolHelper = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "fast-sockets");
            t.setDaemon(true);
            return t;
        });
        SocketPool p = new SocketPool(this::newRelaySocket, POOL_SIZE, poolHelper);
        pool = p;
        p.refill();
    }

    private void stopPool() {
        SocketPool p = pool;
        pool = null;
        if (p != null) {
            p.close();
        }
        ExecutorService h2 = poolHelper;
        poolHelper = null;
        if (h2 != null) {
            h2.shutdown();
        }
    }

    /** Which engine is current: a late event of an earlier engine must not take down its successor. */
    private int engineGen;

    private TunStack.Events eventsFor(final int g) {
        return new TunStack.Events() {
            @Override
            public void relayTrouble(String why) {
                h.post(() -> {
                    if (g == engineGen && engine != null) {
                        tearDown();
                        waitAgain(why);
                    }
                });
            }

            @Override
            public void relayFine() {
                // the VPN is up
            }

            @Override
            public void stopped() {
                h.post(() -> {
                    if (g == engineGen && pfd != null) {
                        tearDown();
                        waitAgain("The engine stopped.");
                    }
                });
            }
        };
    }

    // ------------------------------------------------------------------------------------------- the notification

    private void foreground(String title, String text) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Fast Wi-Fi (tablet)", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 1, new Intent(this, TabletVpn.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_note)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_note), "Turn off", off).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTE_ID, n);
            }
        } catch (RuntimeException e) {
            android.util.Log.w("FastWifi", "notification refused: " + e);
        }
    }

    // ------------------------------------------------------------------------------------------- the interface

    /** The VPN interface for {@link TunStack}: a read that waits in poll() for a packet OR for {@link #wake}. */
    static final class AndroidTun implements TunStack.Tun {
        private final FileInputStream in;
        private final FileOutputStream out;
        private final FileDescriptor stopR;
        private final FileDescriptor stopW;
        private final StructPollfd[] fds;
        private volatile boolean closed;

        AndroidTun(ParcelFileDescriptor pfd) throws ErrnoException {
            FileDescriptor fd = pfd.getFileDescriptor();
            in = new FileInputStream(fd);
            out = new FileOutputStream(fd);
            FileDescriptor[] p = Os.pipe();
            stopR = p[0];
            stopW = p[1];
            StructPollfd t = new StructPollfd();
            t.fd = fd;
            t.events = (short) OsConstants.POLLIN;
            StructPollfd s = new StructPollfd();
            s.fd = stopR;
            s.events = (short) OsConstants.POLLIN;
            fds = new StructPollfd[] {t, s};
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            while (!closed) {
                try {
                    Os.poll(fds, -1);
                } catch (ErrnoException e) {
                    if (e.errno == OsConstants.EINTR) {
                        continue;
                    }
                    throw new IOException(e.getMessage());
                }
                if (fds[1].revents != 0 || closed) {
                    return -1;
                }
                int ev = fds[0].revents;
                if ((ev & (OsConstants.POLLERR | OsConstants.POLLNVAL)) != 0) {
                    return -1;
                }
                if ((ev & OsConstants.POLLIN) != 0) {
                    int n = in.read(b, off, len);
                    if (n != 0) {
                        return n;
                    }
                }
            }
            return -1;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

        void wake() {
            closed = true;
            try {
                Os.write(stopW, new byte[] {1}, 0, 1);
            } catch (ErrnoException | IOException ignored) {
                // already closed
            }
        }

        void close() {
            closed = true;
            try {
                Os.close(stopR);
            } catch (ErrnoException ignored) {
                // closed
            }
            try {
                Os.close(stopW);
            } catch (ErrnoException ignored) {
                // closed
            }
        }
    }
}
