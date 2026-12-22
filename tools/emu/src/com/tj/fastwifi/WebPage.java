package com.tj.fastwifi;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Runs on the emulator (app_process): the first line a web server says, over whatever way to the internet the tablet has now. */
public final class WebPage {
    private WebPage() {}

    public static void main(String[] args) throws Exception {
        try (Socket s = new Socket()) {
            s.setSoTimeout(15000);
            s.connect(new InetSocketAddress(args[0], 80), 15000);
            s.getOutputStream().write(("GET / HTTP/1.0\r\nHost: " + args[0] + "\r\n\r\n").getBytes("US-ASCII"));
            System.out.println(new BufferedReader(new InputStreamReader(s.getInputStream(), "US-ASCII")).readLine());
        } catch (java.io.IOException e) {
            System.out.println("no page: " + e);
        }
    }
}
