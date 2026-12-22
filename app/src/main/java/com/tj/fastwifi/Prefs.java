package com.tj.fastwifi;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.util.List;

/** The few things this app remembers. */
final class Prefs {
    private Prefs() {}

    static final String PHONE = "phone";
    static final String TABLET = "tablet";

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
     * kept, so the tablet types it once. A code made by 1.0 stays as it is (see {@link Phones} for the two kinds).
     */
    static synchronized String code(Context c) {
        String s = p(c).getString("code", "");
        if (s.length() < 8) {
            s = Phones.newCode(new SecureRandom(), "");
            p(c).edit().putString("code", s).apply();
        }
        return s;
    }

    /** A new code (every tablet that has this phone saved needs the new one). It gives the phone's own network a new name too. */
    static synchronized void newCode(Context c) {
        p(c).edit().putString("code", Phones.newCode(new SecureRandom(), code(c))).apply();
    }

    // ------------------------------------------------------------------------------------------- tablet

    /** The saved phones. A tablet that comes from 1.0 has one code instead ("tabletCode"): it reads as the first saved phone. */
    static List<Phones.Phone> phones(Context c) {
        SharedPreferences p = p(c);
        return p.contains("phones") ? Phones.parse(p.getString("phones", "")) : Phones.fromOld(p.getString("tabletCode", ""));
    }

    static void setPhones(Context c, List<Phones.Phone> all) {
        p(c).edit().putString("phones", Phones.format(all)).remove("tabletCode").apply();
    }

    /** A phone taken off the list: its code is kept nowhere. */
    static void removePhone(Context c, String code) {
        setPhones(c, Phones.without(phones(c), code));
        if (code.equals(firstPhone(c))) {
            setFirstPhone(c, "");
        }
        if (code.equals(lastPhone(c))) {
            setLastPhone(c, "");
        }
    }

    /** The code of the phone the user wants first when several are on ("" = none chosen). */
    static String firstPhone(Context c) {
        return p(c).getString("firstPhone", "");
    }

    static void setFirstPhone(Context c, String code) {
        p(c).edit().putString("firstPhone", code).apply();
    }

    /** The code of the phone used last ("" = none yet): it is asked for first. */
    static String lastPhone(Context c) {
        return p(c).getString("lastPhone", "");
    }

    static void setLastPhone(Context c, String code) {
        p(c).edit().putString("lastPhone", code).apply();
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

    /** The networks Android was given last. */
    static List<Phones.Net> suggested(Context c) {
        return Phones.parseNets(p(c).getString("suggested", ""));
    }

    static void setSuggested(Context c, List<Phones.Net> nets) {
        p(c).edit().putString("suggested", Phones.formatNets(nets)).apply();
    }
}
