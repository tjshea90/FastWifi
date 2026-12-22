package com.tj.fastwifi;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * No Android in here (tested in tools/test/PhonesTest.java). The codes phones show, and the phones a tablet has saved.
 *
 * A code is the password of the phone's own network and the secret its relay key comes from ({@link FastProto#key}). Two kinds:
 * - 12 letters, made by Fast Wi-Fi 1.0. All those phones call their own network {@link #OLD_NET}.
 * - 15 letters, made since 1.1: 12 secret ones, one that finds typing mistakes, and two that are the end of the network's name. So each phone
 *   has a network name of its own. It has to: Android 10 keeps one password per network name (it even goes on with the old one after an app
 *   suggests another, until the Wi-Fi is switched off and on), so with one name for all phones a tablet could not move between them by itself.
 * The code says which kind it is, so the phone and the tablet always agree on the name, and a pairing made by 1.0 goes on as it was.
 */
final class Phones {
    private Phones() {}

    /** 31 letters and digits that cannot be mixed up (no 0/o, 1/l/i); 31 is a prime number, which the check letter needs. */
    static final String ABC = "abcdefghjkmnpqrstuvwxyz23456789";
    static final int OLD_LEN = 12;
    static final int NEW_LEN = 15;
    private static final int CHECK_AT = 12;
    /** Android wants "DIRECT-" and two characters in front of a Wi-Fi Direct network's name. */
    static final String OLD_NET = "DIRECT-FW-FastWifi";
    static final int NAME_MAX = 24;

    // ------------------------------------------------------------------------------------------- codes

    /** A new code. Its network name is never the one the old code had ("" = there was none). */
    static String newCode(Random r, String old) {
        while (true) {
            char[] c = new char[NEW_LEN];
            for (int i = 0; i < NEW_LEN; i++) {
                c[i] = ABC.charAt(r.nextInt(ABC.length()));
            }
            for (int i = 0; sum(new String(c)) != 0; i++) {
                c[CHECK_AT] = ABC.charAt(i);
            }
            String s = new String(c);
            if (!netName(s).equals(netName(old))) {
                return s;
            }
        }
    }

    /** 0 for a right code: every letter counts with its own weight, so one wrong letter or two swapped ones never give 0. */
    private static int sum(String code) {
        int n = 0;
        for (int i = 0; i < code.length(); i++) {
            n += (i + 1) * ABC.indexOf(code.charAt(i));
        }
        return n % ABC.length();
    }

    private static int strange(String code) {
        for (int i = 0; i < code.length(); i++) {
            if (ABC.indexOf(code.charAt(i)) < 0) {
                return i;
            }
        }
        return -1;
    }

    /** A code of the kind made since 1.1 (its phone has a network name of its own). */
    static boolean isNew(String code) {
        return code.length() == NEW_LEN && strange(code) < 0 && sum(code) == 0;
    }

    /** What the phone with this code calls its own network. */
    static String netName(String code) {
        return isNew(code) ? OLD_NET + "-" + code.substring(CHECK_AT + 1) : OLD_NET;
    }

    /** What the user typed, as the code: spaces and dashes out, lower case. */
    static String clean(String typed) {
        return typed == null ? "" : typed.replaceAll("[\\s-]", "").toLowerCase(Locale.US);
    }

    /** "abcd efgh jkmn pqr": the code in groups of four, for reading off the screen. */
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

    /** Why this cannot be a phone's code (already {@link #clean}), in words for the screen; null when it can. */
    static String problem(String code) {
        if (code.isEmpty()) {
            return "Type the code from the phone's screen.";
        }
        int at = strange(code);
        if (at >= 0) {
            return "A code never has \"" + code.charAt(at) + "\" in it (no i, l, o, 0 or 1 either). Look at the phone's screen again.";
        }
        if (code.length() != OLD_LEN && code.length() != NEW_LEN) {
            return "A code has " + NEW_LEN + " letters and digits (" + OLD_LEN + " from Fast Wi-Fi 1.0). This one has " + code.length() + ".";
        }
        if (code.length() == NEW_LEN && sum(code) != 0) {
            return "Something in this code is mistyped. Look at the phone's screen again.";
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------- the saved phones

    /** One phone the tablet has saved. The code is what tells phones apart; the name is only for the user. */
    static final class Phone {
        final String name;
        final String code;

        Phone(String name, String code) {
            this.name = name;
            this.code = code;
        }
    }

    /** One phone a line: the code, a space, the name. */
    static String format(List<Phone> all) {
        StringBuilder sb = new StringBuilder();
        for (Phone p : all) {
            sb.append(p.code).append(' ').append(p.name).append('\n');
        }
        return sb.toString();
    }

    static List<Phone> parse(String saved) {
        List<Phone> all = new ArrayList<>();
        for (String line : saved.split("\n")) {
            int sp = line.indexOf(' ');
            if (sp > 0) {
                all.add(new Phone(line.substring(sp + 1), line.substring(0, sp)));
            }
        }
        return all;
    }

    /** What Fast Wi-Fi 1.0 saved on the tablet (one code) as the first saved phone. */
    static List<Phone> fromOld(String tabletCode) {
        List<Phone> all = new ArrayList<>();
        if (tabletCode.length() >= 8) { // 1.0 asked for 8 at least
            all.add(new Phone(freeName(all), tabletCode));
        }
        return all;
    }

    static Phone byCode(List<Phone> all, String code) {
        for (Phone p : all) {
            if (p.code.equals(code)) {
                return p;
            }
        }
        return null;
    }

    /** "Phone 1", "Phone 2", ...: the first that no saved phone has. */
    static String freeName(List<Phone> all) {
        for (int n = 1; ; n++) {
            String s = "Phone " + n;
            boolean taken = false;
            for (Phone p : all) {
                taken |= p.name.equalsIgnoreCase(s);
            }
            if (!taken) {
                return s;
            }
        }
    }

    /**
     * The list after the user saved this phone: a new one ({@code was} = ""), or the one whose code was {@code was} with its new name and code.
     * A code that is there already is that same phone: it is not saved twice.
     */
    static List<Phone> with(List<Phone> all, String was, String name, String code) {
        List<Phone> out = new ArrayList<>();
        for (Phone p : all) {
            if (!p.code.equals(was) && !p.code.equals(code)) {
                out.add(p);
            }
        }
        String n = name.replaceAll("\\s+", " ").trim();
        if (n.length() > NAME_MAX) {
            n = n.substring(0, NAME_MAX).trim();
        }
        Phone now = new Phone(n.isEmpty() ? freeName(out) : n, code);
        int at = 0;
        for (Phone p : all) { // its old place in the list
            if (p.code.equals(was) || p.code.equals(code)) {
                break;
            }
            at++;
        }
        out.add(Math.min(at, out.size()), now);
        return out;
    }

    static List<Phone> without(List<Phone> all, String code) {
        List<Phone> out = new ArrayList<>();
        for (Phone p : all) {
            if (!p.code.equals(code)) {
                out.add(p);
            }
        }
        return out;
    }

    /** The order in which the relay on the tablet's Wi-Fi is asked: the phone used last, the user's first choice, the others. */
    static List<Phone> order(List<Phone> all, String last, String first) {
        List<Phone> out = new ArrayList<>();
        for (String c : new String[] {last, first}) {
            Phone p = byCode(all, c);
            if (p != null && !out.contains(p)) {
                out.add(p);
            }
        }
        for (Phone p : all) {
            if (!out.contains(p)) {
                out.add(p);
            }
        }
        return out;
    }

    /** The saved phones whose own network has the same name as another saved phone's (codes from 1.0): the tablet cannot tell those apart. */
    static List<Phone> sameNet(List<Phone> all) {
        List<Phone> out = new ArrayList<>();
        for (Phone p : all) {
            for (Phone q : all) {
                if (q != p && netName(q.code).equals(netName(p.code))) {
                    out.add(p);
                    break;
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------- the networks suggested to Android

    /** A phone's own network as it is suggested to Android. */
    static final class Net {
        final String ssid;
        final String pass;
        /** Android joins this one first when several are there. */
        final boolean first;

        Net(String ssid, String pass, boolean first) {
            this.ssid = ssid;
            this.pass = pass;
            this.first = first;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Net && ((Net) o).ssid.equals(ssid) && ((Net) o).pass.equals(pass) && ((Net) o).first == first;
        }

        @Override
        public int hashCode() {
            return ssid.hashCode() * 31 + pass.hashCode();
        }
    }

    /** What to suggest: every saved phone's network, one per name (of phones with the same name the user's first choice, else the first saved). */
    static List<Net> nets(List<Phone> all, String first) {
        List<Net> out = new ArrayList<>();
        for (Phone p : order(all, "", first)) {
            String ssid = netName(p.code);
            boolean there = false;
            for (Net n : out) {
                there |= n.ssid.equals(ssid);
            }
            if (!there) {
                out.add(new Net(ssid, p.code, all.size() > 1 && p.code.equals(first)));
            }
        }
        return out;
    }

    static String formatNets(List<Net> nets) {
        StringBuilder sb = new StringBuilder();
        for (Net n : nets) {
            sb.append(n.first ? "1 " : "0 ").append(n.ssid).append(' ').append(n.pass).append('\n');
        }
        return sb.toString();
    }

    /** Reads {@link #formatNets}, and what 1.0 kept: the name on one line, the code on the next. */
    static List<Net> parseNets(String saved) {
        List<Net> out = new ArrayList<>();
        String[] lines = saved.split("\n");
        if (lines.length == 2 && lines[0].indexOf(' ') < 0) {
            out.add(new Net(lines[0], lines[1], false));
            return out;
        }
        for (String line : lines) {
            String[] w = line.split(" ");
            if (w.length == 3) {
                out.add(new Net(w[1], w[2], w[0].equals("1")));
            }
        }
        return out;
    }

    /** Android's side of {@link #sync}: 0 = done, {@link #DUPLICATE}, or another number that says no. */
    interface Suggest {
        int add(Net n);

        void remove(Net n);
    }

    static final int DUPLICATE = -1;

    /**
     * Brings Android from the networks it was given before to the ones wanted now, touching only what differs (a suggestion that is taken away
     * can end the connection made with it). Returns what Android has now; anything missing from it was refused and is tried again next time.
     */
    static List<Net> sync(List<Net> has, List<Net> want, Suggest android) {
        List<Net> now = new ArrayList<>();
        for (Net n : has) {
            if (want.contains(n)) {
                now.add(n);
            } else {
                android.remove(n);
            }
        }
        for (Net n : want) {
            if (now.contains(n)) {
                continue;
            }
            int r = android.add(n);
            if (r == DUPLICATE) { // Android has one of this name that we do not know of (its password may be another): ours takes its place
                android.remove(n);
                r = android.add(n);
            }
            if (r == 0) {
                now.add(n);
            }
        }
        return now;
    }
}
