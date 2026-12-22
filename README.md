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
   Press **Turn on**. The phone makes a Wi-Fi Direct network of its own, 2.4 GHz; its name is on the screen (`DIRECT-FW-FastWifi-xy`).
3. Read the 15-letter code on the screen.

Other mode (untick "Phone's own network"): turn the hotspot on as usual; the tablet joins the hotspot and the app carries its traffic.

## Tablet (made for the MT8168 Android 10 Go tablet; any Android 10+ tablet works)
1. Open Fast Wi-Fi, choose **This is the tablet**, press **Turn on**, type the phone's code (and a name for the phone, if you like), press
   **Save**, allow the VPN once.
2. Android may ask once whether to allow the app's suggested networks: allow it. From then on the tablet joins the phone's network
   by itself when the phone has it on, and the VPN comes up by itself as soon as the phone answers. When the phone is off, the tablet
   waits and uses its Wi-Fi as normal.

## Several phones (since 1.1)
- **Add a phone** on the tablet, once per phone: its code, and a name. It stays saved until you remove it (**Edit**, **Remove**).
- **Change phones:** turn Fast Wi-Fi off on one phone and on on the other. The tablet joins whichever saved phone is on and the screen says which
  one is in use. Use one phone at a time: if two have Fast Wi-Fi on, the one marked with a tick comes first (tap a phone to mark it), but Android may
  stay on the other one or move to it after a while.
- **Hotspot instead of the phones' own networks:** join each phone's hotspot once in the tablet's Wi-Fi settings. The app finds out which saved
  phone it is.
- **Phones that had version 1.0** keep their 12-letter code and go on working. Those codes all use the same network name, `DIRECT-FW-FastWifi`, and
  Android 10 keeps only one password per name. So for a second phone that had 1.0, install 1.1 on it, press **Make a new code** there and type
  that code on the tablet. The first phone can stay as it is.
- **1.0 on one device and 1.1 on the other:** a phone and a tablet that are paired already go on working, whichever is updated first. A 15-letter code
  needs 1.1 on the tablet.
- **Back to a phone within ten minutes:** Android 10 may wait up to ten minutes before it joins a network without internet of its own a second time by
  itself. Switching the tablet's Wi-Fi off and on makes it join at once.

## Limits
- Beside LinkMeter: Fast Wi-Fi uses its own port (8797) and code, so the two never answer each other. But a phone has only one
  Wi-Fi Direct network and a tablet only one VPN, so turn LinkMeter's Fast Wi-Fi off on both devices while using this app.
- Own-network mode needs the phone's Wi-Fi on and its hotspot off (Android cannot run Wi-Fi Direct beside the hotspot on most phones).
- On phones below Android 13, Android may also need Location turned on for Wi-Fi Direct.
- Some phones have no Wi-Fi Direct or refuse a 2.4 GHz group; then use the hotspot mode.
- QUIC is blocked by default on the tablet (apps fall back to TCP, which this carries faster); untick it under Options.
- Battery saver on the phone can slow or pause the relay: allow "run in the background" from the app.

## Building
GitHub Actions builds, tests and releases every push to main (`.github/workflows/build.yml`) and checks work branches `claude/**`
(`check.yml`; `emu.yml` runs the app on Android 10, 16 and 17 emulators when `tools/emu` changes). Tests on Linux: `bash tools/test.sh`
(root and /dev/net/tun needed for the last part). LinkMeter is the source of the engine and is never changed by this repo.
