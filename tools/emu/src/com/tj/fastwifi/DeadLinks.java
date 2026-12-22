package com.tj.fastwifi;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.Collections;

/**
 * Runs on the emulator beside the installed app (app_process), as a tablet that gives up while the phone is still connecting: a connection to an
 * address that never answers, then a reset. Arguments: the phone's code, how many. Prints the address it used.
 */
public final class DeadLinks {
    private DeadLinks() {}

    public static void main(String[] args) throws Exception {
        InetAddress me = null;
        for (NetworkInterface i : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (InetAddress a : Collections.list(i.getInetAddresses())) {
                if (a.getAddress().length == 4 && FastProto.privateAddress(Ip4.i32(a.getAddress(), 0))) {
                    me = a;
                }
            }
        }
        for (int i = 0; i < Integer.parseInt(args[1]); i++) {
            Socket s = new Socket(me, FastProto.PORT);
            s.getOutputStream().write(FastProto.hello(FastProto.key(args[0]), 0xC0000201, 443)); // 192.0.2.1: nobody is there
            Thread.sleep(300);
            s.setSoLinger(true, 0);
            s.close();
        }
        System.out.println("dead connections through " + me.getHostAddress());
    }
}
