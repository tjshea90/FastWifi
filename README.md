# Fast Wi-Fi

The tablet's internet goes through the phone's own mobile connection, over Wi-Fi. It is the "Fast Wi-Fi" part of LinkMeter as its own
small app, with nothing else (no Bluetooth link, no Shizuku, no root). The same APK goes on both devices; on first start you pick
"This is the phone" or "This is the tablet".

Why it is faster than a plain hotspot: the connections are opened by this app on the phone, so the carrier sees the phone's own traffic,
not hotspot traffic (no hotspot speed cap).

## Phone (any Android 10 or newer phone)
1. Open Fast Wi-Fi, choose **This is the phone**, press **Allow what the app needs** (Nearby devices on Android 13+, location before it,
   and notifications).
2. Default mode, the phone's own network: turn the phone's **Wi-Fi on** (it does not need to join anything) and the **hotspot off**.
   Press **Turn on**. The phone makes a Wi-Fi Direct network called `DIRECT-FW-FastWifi`, 2.4 GHz.
3. Read the 12-letter code on the screen.

Other mode (untick "Phone's own network"): turn the hotspot on as usual; the tablet joins the hotspot and the app carries its traffic.

## Tablet (made for the MT8168 Android 10 Go tablet; any Android 10+ tablet works)
1. Open Fast Wi-Fi, choose **This is the tablet**, type the code, press **Turn on**, allow the VPN once.
2. Android may ask once whether to allow the app's suggested network: allow it. From then on the tablet joins `DIRECT-FW-FastWifi`
   by itself when the phone has it on, and the VPN comes up by itself as soon as the phone answers. When the phone is off, the tablet
   waits and uses its Wi-Fi as normal.

## Limits
- Beside LinkMeter: Fast Wi-Fi uses its own port (8797) and code, so the two never answer each other. But a phone has only one
  Wi-Fi Direct network and a tablet only one VPN, so turn LinkMeter's Fast Wi-Fi off on both devices while using this app.
- Own-network mode needs the phone's Wi-Fi on and its hotspot off (Android cannot run Wi-Fi Direct beside the hotspot on most phones).
- On phones below Android 13, Android may also need Location turned on for Wi-Fi Direct.
- Some phones have no Wi-Fi Direct or refuse a 2.4 GHz group; then use the hotspot mode.
- QUIC is blocked by default on the tablet (apps fall back to TCP, which this carries faster); untick it under Options.
- Battery saver on the phone can slow or pause the relay: allow "run in the background" from the app.

## Building
GitHub Actions builds, tests and releases every push to main (`.github/workflows/build.yml`). Engine test on Linux: `bash tools/test.sh`
(root and /dev/net/tun needed). LinkMeter is the source of the engine and is never changed by this repo.
