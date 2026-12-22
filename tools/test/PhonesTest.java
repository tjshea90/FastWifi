package com.tj.fastwifi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/** {@link Phones}: the codes, the saved phones, what comes over from 1.0, and which networks Android is given (with a pretend Android 10). */
public final class PhonesTest {
    private static int checks;
    private static int fails;

    private static final String OLD_A = "abcdefghjkmn";
    private static final String OLD_B = "npqrstuvwxyz";

    private PhonesTest() {}

    public static void main(String[] args) {
        codes();
        typing();
        fromVersion10();
        list();
        order();
        networks();
        sync();
        System.out.println(checks + " checks, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    private static void codes() {
        Random r = new Random(1);
        Set<String> seen = new HashSet<>();
        Set<String> names = new HashSet<>();
        boolean good = true;
        for (int i = 0; i < 5000; i++) {
            String c = Phones.newCode(r, "");
            good &= c.length() == 15 && Phones.isNew(c) && Phones.problem(c) == null && Phones.clean(Phones.grouped(c)).equals(c)
                    && Phones.netName(c).equals("DIRECT-FW-FastWifi-" + c.substring(13)) && Phones.netName(c).length() <= 32;
            seen.add(c);
            names.add(Phones.netName(c));
        }
        yes(good, "5000 new codes: 15 letters, accepted, their own network name");
        yes(seen.size() == 5000 && names.size() > 900, "all different, " + names.size() + " of 961 network names seen");
        String c = Phones.newCode(r, "");
        yes(Phones.grouped(c).matches("[a-z2-9]{4} [a-z2-9]{4} [a-z2-9]{4} [a-z2-9]{3}"), "shown in groups: " + Phones.grouped(c));
        int missed = 0;
        for (int i = 0; i < 15; i++) { // every single wrong letter, every two swapped
            for (char x : Phones.ABC.toCharArray()) {
                missed += x != c.charAt(i) && Phones.problem(c.substring(0, i) + x + c.substring(i + 1)) == null ? 1 : 0;
            }
            for (int k = i + 1; k < 15; k++) {
                char[] w = c.toCharArray();
                w[i] = c.charAt(k);
                w[k] = c.charAt(i);
                missed += w[i] != w[k] && Phones.problem(new String(w)) == null ? 1 : 0;
            }
        }
        yes(missed == 0, "every single typing mistake and every swap is noticed (" + missed + " missed)");
        boolean moves = true;
        for (int i = 0; i < 5000; i++) {
            String next = Phones.newCode(r, c);
            moves &= !Phones.netName(next).equals(Phones.netName(c));
            c = next;
        }
        yes(moves, "a phone's new code always gives its network another name");
        yes(!Phones.isNew(OLD_A) && Phones.netName(OLD_A).equals("DIRECT-FW-FastWifi") && Phones.problem(OLD_A) == null, "a code of 1.0 keeps 1.0's network name");
        yes(hex(FastProto.key(OLD_A)).equals("02f8a168710e9d6f893b1fba8b800fb4"), "the relay key of a code is the one 1.0.3 makes");
    }

    private static void typing() {
        yes(Phones.clean(" ABCD efgh-jkmn\n").equals(OLD_A), "spaces, dashes and capitals do not matter");
        yes(Phones.clean(null).isEmpty(), "nothing typed");
        for (String bad : new String[] {"", "abcd", "abcdefghjkm", "abcdefghjkmnp", "abcdefghjkmnpq", "abcdefghjkmnpqrs", "abcdefghjkm0", "abcdefghijkm",
                "abcdefghjkm\u00e4", "abcdefgh jkmn"}) {
            yes(Phones.problem(bad) != null, "refused: \"" + bad + "\": " + Phones.problem(bad));
        }
    }

    private static void fromVersion10() {
        List<Phones.Phone> all = Phones.fromOld(OLD_A);
        yes(all.size() == 1 && all.get(0).code.equals(OLD_A) && all.get(0).name.equals("Phone 1"), "1.0's one code is the first saved phone");
        yes(Phones.fromOld("").isEmpty() && Phones.fromOld("abc").isEmpty(), "no code, no phone");
        List<Phones.Net> had = Phones.parseNets("DIRECT-FW-FastWifi\n" + OLD_A);
        yes(had.size() == 1 && had.equals(Phones.nets(all, "")), "the network 1.0 gave Android is the one wanted now: nothing is touched by the update");
        String fresh = Phones.newCode(new Random(5), "");
        Android10 a = new Android10();
        a.add(new Phones.Net("DIRECT-FW-FastWifi", fresh, false)); // a tablet with 1.0 was given a code of 1.1
        List<Phones.Net> now = Phones.sync(Phones.parseNets("DIRECT-FW-FastWifi\n" + fresh), Phones.nets(Phones.fromOld(fresh), ""), a);
        yes(now.size() == 1 && a.has.size() == 1 && a.has.get(0).ssid.equals(Phones.netName(fresh)), "1.0 with a code of 1.1: put right by the update");
    }

    private static void list() {
        List<Phones.Phone> all = Phones.fromOld(OLD_A);
        all = Phones.with(all, "", "  My \n  Galaxy  ", OLD_B);
        yes(names(all).equals("Phone 1,My Galaxy"), "added with a name: " + names(all));
        all = Phones.with(all, "", "", "abcdefghjkm2");
        yes(names(all).equals("Phone 1,My Galaxy,Phone 2"), "added without: " + names(all));
        List<Phones.Phone> back = Phones.parse(Phones.format(all));
        yes(names(back).equals(names(all)) && back.get(1).code.equals(OLD_B), "saved and read back");
        yes(Phones.parse("").isEmpty() && Phones.parse(Phones.format(new ArrayList<>())).isEmpty(), "an empty list stays empty");
        String fresh = Phones.newCode(new Random(2), "");
        List<Phones.Phone> edit = Phones.with(all, OLD_A, "Old phone", fresh);
        yes(names(edit).equals("Old phone,My Galaxy,Phone 2") && edit.get(0).code.equals(fresh), "a new name and code, in its place");
        edit = Phones.with(all, "", "Again", OLD_B);
        yes(names(edit).equals("Phone 1,Again,Phone 2"), "the same code is the same phone: " + names(edit));
        edit = Phones.with(all, OLD_A, "Both", OLD_B);
        yes(names(edit).equals("Both,Phone 2"), "a phone given another one's code: one is left, " + names(edit));
        edit = Phones.with(all, "", "a very long name that never seems to end", "abcdefghjkm3");
        yes(edit.get(3).name.length() <= Phones.NAME_MAX, "a long name is cut: " + edit.get(3).name);
        yes(names(Phones.without(all, OLD_B)).equals("Phone 1,Phone 2") && Phones.without(all, "x").size() == 3, "removed");
        yes(Phones.freeName(Phones.without(all, OLD_A)).equals("Phone 1"), "a free name is used again");
        yes(Phones.byCode(all, OLD_B).name.equals("My Galaxy") && Phones.byCode(all, "") == null, "found by its code");
    }

    private static void order() {
        List<Phones.Phone> all = phones("a", "b", "c", "d");
        yes(names(Phones.order(all, "", "")).equals("a,b,c,d"), "asked as saved");
        yes(names(Phones.order(all, code(2), code(1))).equals("c,b,a,d"), "asked: last used, first choice, the others");
        yes(names(Phones.order(all, code(2), code(2))).equals("c,a,b,d"), "nobody twice");
        yes(names(Phones.order(all, "gone", "gone")).equals("a,b,c,d"), "a removed phone is not asked");
    }

    private static void networks() {
        List<Phones.Phone> all = phones("a", "b");
        List<Phones.Net> n = Phones.nets(all, code(1));
        yes(n.size() == 2 && n.get(0).pass.equals(code(1)) && n.get(0).first && !n.get(1).first && !n.get(0).ssid.equals(n.get(1).ssid),
                "two phones: both networks, the first choice in front");
        yes(!Phones.nets(phones("a"), code(0)).get(0).first, "one phone: no order needed");
        yes(Phones.sameNet(all).isEmpty(), "phones of 1.1 are told apart");
        yes(Phones.parseNets(Phones.formatNets(n)).equals(n) && Phones.parseNets("").isEmpty(), "kept and read back");
        yes(Phones.parseNets(Phones.formatNets(n.subList(0, 1))).equals(n.subList(0, 1)), "one of them kept and read back");
        List<Phones.Phone> old = Phones.with(Phones.fromOld(OLD_A), "", "b", OLD_B);
        n = Phones.nets(old, OLD_B);
        yes(n.size() == 1 && n.get(0).pass.equals(OLD_B), "two phones of 1.0 share a name: only the first choice is suggested");
        yes(names(Phones.sameNet(old)).equals("Phone 1,b"), "and the screen can say which");
        List<Phones.Phone> mixed = Phones.with(old, OLD_B, "b", code(0));
        yes(Phones.nets(mixed, code(0)).size() == 2 && Phones.sameNet(mixed).isEmpty(), "one of them with a new code: told apart");
    }

    /** What Android 10 does with suggestions: one per network name, no change in place; a password is kept for a name until the Wi-Fi goes off. */
    private static final class Android10 implements Phones.Suggest {
        final List<Phones.Net> has = new ArrayList<>();
        final Map<String, String> passwords = new HashMap<>();
        int calls;
        int refuse;

        @Override
        public int add(Phones.Net n) {
            calls++;
            if (refuse > 0) {
                refuse--;
                return 2;
            }
            for (Phones.Net x : has) {
                if (x.ssid.equals(n.ssid)) {
                    return Phones.DUPLICATE;
                }
            }
            has.add(n);
            return 0;
        }

        @Override
        public void remove(Phones.Net n) {
            calls++;
            has.removeIf(x -> x.ssid.equals(n.ssid));
        }

        /** The phone with this code has its own network on: does the tablet get in? */
        boolean joins(String code) {
            for (Phones.Net x : has) {
                if (x.ssid.equals(Phones.netName(code))) {
                    return code.equals(passwords.computeIfAbsent(x.ssid, k -> x.pass));
                }
            }
            return false;
        }
    }

    private static void sync() {
        Android10 a = new Android10();
        a.add(new Phones.Net("DIRECT-FW-FastWifi", OLD_A, false));
        List<Phones.Net> now = Phones.parseNets("DIRECT-FW-FastWifi\n" + OLD_A); // as 1.0.3 left it
        List<Phones.Phone> all = Phones.fromOld(OLD_A);
        a.calls = 0;
        now = Phones.sync(now, Phones.nets(all, ""), a);
        yes(a.calls == 0 && a.joins(OLD_A), "after the update: Android is not asked anything, the paired phone still gets the tablet");
        String b = Phones.newCode(new Random(7), "");
        String c = Phones.newCode(new Random(8), b);
        all = Phones.with(all, "", "b", b);
        a.calls = 0;
        now = Phones.sync(now, Phones.nets(all, b), a);
        yes(a.calls == 1 && a.has.size() == 2, "a second phone: one network more, the first one is not touched");
        all = Phones.with(all, "", "c", c);
        now = Phones.sync(now, Phones.nets(all, c), a);
        boolean every = true;
        for (int i = 0; i < 20; i++) {
            every &= a.joins(OLD_A) && a.joins(b) && a.joins(c);
            now = Phones.sync(now, Phones.nets(all, i % 3 == 0 ? OLD_A : i % 3 == 1 ? b : c), a); // and a tap on another one
        }
        yes(every && a.has.size() == 3, "back and forth between three phones, 20 times: the tablet always gets in");
        yes(a.has.stream().filter(n -> n.first).count() == 1, "one is the first choice");
        String b2 = Phones.newCode(new Random(9), b);
        all = Phones.with(all, b, "b", b2);
        now = Phones.sync(now, Phones.nets(all, b2), a);
        yes(a.joins(b2) && !a.joins(b) && a.has.size() == 3, "a new code on a phone: works without switching the tablet's Wi-Fi off and on");
        all = Phones.without(all, c);
        now = Phones.sync(now, Phones.nets(all, b2), a);
        yes(!a.joins(c) && a.has.size() == 2, "a removed phone's network is not joined any more");
        // two phones that both still have a code of 1.0: Android 10 goes on with the first password (why 1.1 gives every phone a name)
        Android10 o = new Android10();
        List<Phones.Phone> old = Phones.with(Phones.fromOld(OLD_A), "", "b", OLD_B);
        List<Phones.Net> n = Phones.sync(new ArrayList<>(), Phones.nets(old, OLD_A), o);
        boolean first = o.joins(OLD_A);
        n = Phones.sync(n, Phones.nets(old, OLD_B), o);
        yes(first && !o.joins(OLD_B) && o.has.equals(n), "(two codes of 1.0: Android 10 keeps the first password, so the screen asks for a new code)");
        // this app's data were cleared, Android's were not
        Android10 d = new Android10();
        d.add(new Phones.Net("DIRECT-FW-FastWifi", OLD_A, false));
        n = Phones.sync(new ArrayList<>(), Phones.nets(Phones.fromOld(OLD_B), ""), d);
        yes(d.has.size() == 1 && d.has.get(0).pass.equals(OLD_B) && d.has.equals(n), "a left-over suggestion with another password is replaced");
        d.refuse = 1;
        List<Phones.Phone> two = Phones.with(Phones.fromOld(OLD_B), "", "b", b);
        n = Phones.sync(n, Phones.nets(two, ""), d);
        yes(n.size() == 1 && d.has.equals(n), "refused by Android: not counted as given");
        n = Phones.sync(n, Phones.nets(two, ""), d);
        yes(n.size() == 2 && d.has.size() == 2, "and tried again the next time");
    }

    // ------------------------------------------------------------------------------------------- helpers

    private static final String[] CODES = new String[8];

    private static String code(int i) {
        if (CODES[0] == null) {
            Random r = new Random(42);
            Set<String> names = new HashSet<>();
            for (int k = 0; k < CODES.length; k++) {
                do {
                    CODES[k] = Phones.newCode(r, "");
                } while (!names.add(Phones.netName(CODES[k])));
            }
        }
        return CODES[i];
    }

    private static List<Phones.Phone> phones(String... names) {
        List<Phones.Phone> all = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            all.add(new Phones.Phone(names[i], code(i)));
        }
        return all;
    }

    private static String names(List<Phones.Phone> all) {
        String[] s = new String[all.size()];
        for (int i = 0; i < s.length; i++) {
            s[i] = all.get(i).name;
        }
        return String.join(",", Arrays.asList(s));
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append(String.format("%02x", x));
        }
        return sb.toString();
    }

    private static void yes(boolean ok, String what) {
        checks++;
        if (!ok) {
            fails++;
        }
        System.out.println((ok ? "ok   " : "FAIL ") + what);
    }
}
