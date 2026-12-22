package com.tj.fastwifi;

import java.io.FileOutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A phone with Fast Wi-Fi on, for a tablet in the emulator: the app's own relay on this computer. Arguments: its code, a file for its numbers. */
public final class PretendPhone {
    private PretendPhone() {}

    public static void main(String[] args) throws Exception {
        ExecutorService names = Executors.newCachedThreadPool();
        InetAddress dns = InetAddress.getByName("8.8.8.8");
        for (String line : Files.readAllLines(Paths.get("/etc/resolv.conf"))) {
            if (line.startsWith("nameserver ") && line.indexOf(':') < 0) {
                dns = InetAddress.getByName(line.substring(11).trim());
                break;
            }
        }
        final InetAddress server = dns;
        FastRelayCore relay = new FastRelayCore(FastProto.PORT, () -> Collections.singletonList(FastProto.key(args[0])), (q, a) -> names.execute(() -> {
            try (DatagramSocket s = new DatagramSocket()) {
                s.setSoTimeout(5000);
                s.send(new DatagramPacket(q, q.length, server, 53));
                DatagramPacket p = new DatagramPacket(new byte[4096], 4096);
                s.receive(p);
                a.done(java.util.Arrays.copyOf(p.getData(), p.getLength()));
            } catch (java.io.IOException e) {
                a.done(FastProto.servfail(q));
            }
        }), (addr, port) -> {
            byte[] b = new byte[4];
            Ip4.w32(b, 0, addr);
            try {
                return new InetSocketAddress(InetAddress.getByAddress(b), port);
            } catch (java.net.UnknownHostException e) {
                throw new IllegalStateException(e);
            }
        }, on -> { });
        relay.loopbackOk = true; // the emulator's traffic comes out here
        relay.start();
        while (true) {
            String s = "accepted=" + relay.accepted + " denied=" + relay.denied + " up=" + relay.bytesUp + " down=" + relay.bytesDown + " pairs=" + relay.pairs
                    + " from=" + relay.lastTablet + "\n";
            try (FileOutputStream o = new FileOutputStream(args[1])) {
                o.write(s.getBytes("US-ASCII"));
            }
            Thread.sleep(500);
        }
    }
}
