package com.tj.fastwifi;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.util.Locale;

/** The few things this app remembers. */
final class Prefs {
    private Prefs() {}

    static final String PHONE = "phone";
    static final String TABLET = "tablet";

    /** The phone's own Wi-Fi Direct network. Android wants "DIRECT-" and two characters in front. */
    static final String NET_NAME = "DIRECT-FW-FastWifi";

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences("fastwifi", Context.MODE_PRIVATE);
    }

    /** "phone", "tablet" or "" (not chosen yet). */
    static String role(Context c) {
        return p(c).getString("role", "");
    }

    static void setRole(Context c, String r) {
        p(c).edit().putString("role", r).apply();
    }

    // ------------------------------------------------------------------------------------------- phone

    /** The phone side was switched on by the user (it comes back after a restart until switched off). */
    static boolean phoneOn(Context c) {
        return p(c).getBoolean("phoneOn", false);
    }

    static void setPhoneOn(Context c, boolean on) {
        p(c).edit().putBoolean("phoneOn", on).apply();
    }

    /** True: the phone makes its own Wi-Fi network (Wi-Fi Direct, hotspot off). False: the tablet comes over the phone's hotspot. */
    static boolean ownNetwork(Context c) {
        return p(c).getBoolean("ownNet", true);
    }

    static void setOwnNetwork(Context c, boolean own) {
        p(c).edit().putBoolean("ownNet", own).apply();
    }

    /**
     * The code: it is the password of the phone's own network AND the secret the relay key comes from ({@link FastProto#key}). Made once,
     * kept, so the tablet types it once. 12 letters and digits that cannot be mixed up (no 0/o, 1/l/i).
     */
    static synchronized String code(Context c) {
        String s = p(c).getString("code", "");
        if (s.length() < 8) {
            String abc = "abcdefghjkmnpqrstuvwxyz23456789";
            SecureRandom r = new SecureRandom();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 12; i++) {
                sb.append(abc.charAt(r.nextInt(abc.length())));
            }
            s = sb.toString();
            p(c).edit().putString("code", s).apply();
        }
        return s;
    }

    /** A new code (the tablet must type the new one). */
    static void newCode(Context c) {
        p(c).edit().remove("code").apply();
        code(c);
    }

    /** "abcd efgh jkmn": the code in groups of four, for reading off the screen. */
    static String grouped(String code) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < code.length(); i++) {
            if (i > 0 && i % 4 == 0) {
                sb.append(' ');
            }
            sb.append(code.charAt(i));
        }
        return sb.toString();
    }

    /** What the user typed, as the code: spaces and dashes out, lower case. */
    static String clean(String typed) {
        return typed == null ? "" : typed.replaceAll("[\\s-]", "").toLowerCase(Locale.US);
    }

    // ------------------------------------------------------------------------------------------- tablet

    /** The code typed on the tablet ("" until typed). */
    static String tabletCode(Context c) {
        return p(c).getString("tabletCode", "");
    }

    static void setTabletCode(Context c, String code) {
        p(c).edit().putString("tabletCode", code).apply();
    }

    /** The user wants Fast Wi-Fi on the tablet (it stays on, waiting for the phone, until switched off). */
    static boolean tabletOn(Context c) {
        return p(c).getBoolean("tabletOn", false);
    }

    static void setTabletOn(Context c, boolean on) {
        p(c).edit().putBoolean("tabletOn", on).apply();
    }

    /** QUIC (HTTP/3) refused so apps use TCP at once: cheaper and faster on the tablet (LinkMeter's default). */
    static boolean blockQuic(Context c) {
        return p(c).getBoolean("blockQuic", true);
    }

    static void setBlockQuic(Context c, boolean b) {
        p(c).edit().putBoolean("blockQuic", b).apply();
    }

    /** The network name and code last suggested to Android ("" = none). */
    static String suggested(Context c) {
        return p(c).getString("suggested", "");
    }

    static void setSuggested(Context c, String s) {
        p(c).edit().putString("suggested", s).apply();
    }
}
