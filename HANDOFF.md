# FastWifi handoff (resume here)

Standalone "Fast Wi-Fi" app built from LinkMeter's fast Wi-Fi feature (LinkMeter is read only: never change it).
Package com.tj.fastwifi. One APK, choose Phone or Tablet on first start.

## Done
- Engine copied from LinkMeter (TunStack, FastRelayCore, FastProto, Ip4, SocketPool, KnownServers, WakeTail, ErrorBudget), package renamed.
- Engine end-to-end test passes on Linux: `bash tools/test.sh` (30 checks).
- Prefs, PhoneService (relay + Wi-Fi Direct group), TabletNet, TabletVpn, MainActivity, BootReceiver, manifest written; whole app type-checks with javac against android-all 14 (see below).

- v1.0.1 built and released by GitHub Actions (76 KB APK, engine test passed on the runner too).
- v1.0.3: own port 8797 and key label (LinkMeter uses 8767; Tj saw "port busy" and a refused code with LinkMeter on). Never removes another app's Wi-Fi Direct group.

## 1.1 (2026-12-22, from branch `claude/battery-and-phones`, released by CI from main)
- Released by the merge of the branch into main (the newest release on GitHub is the state of main; the work branch has nothing more than main).
Tj: "Fix the fast WiFi app battery drain, and add to fast WiFi a way to save multiple phones so I can use different phone hotspots at different times
without resetting."
- Battery: `SelectorRest`, `FastRelayCore`, `TunStack` taken from LinkMeter (the same in its v0.2.350 and v0.2.351; only the package line changed).
  One dead connection kept the relay's thread at 70 to 100 % of a core in 1.0.3, now 0 %. To update the engine again: copy those files plus Ip4, SocketPool,
  KnownServers, WakeTail, ErrorBudget and change the package line; `FastProto` stays this app's own (port 8797, key label).
- Several saved phones on the tablet: `Phones`, `Prefs`, `TabletNet`, `TabletVpn`, `MainActivity`, `BootReceiver`.
- Phone: "Make a new code" made the network again and again without end (11 to 21 times in 30 s), now once. "Turn off", the hotspot or a second new code
  while Android is still making the network no longer leaves a wrong network on the air.
- Independent review of the whole diff; its findings are fixed. Left as they are: Android 11 to 13 forget over a restart which phone comes first (not this
  tablet); a phone that gets a new code while the tablet stays on its hotspot is noticed at the tablet's first new connection, not at a name lookup (the relay
  leaves datagrams with an unknown code unanswered; LinkMeter's engine, same in 1.0.3); and Android 10 leaves a network without internet of its own out for ten minutes after it was joined (the waiting text says to switch Wi-Fi off and on).
- Tests: `tools/test.sh` (no Android), `tools/glue` (Robolectric), `tools/emu` (Android 10, 16, 17 emulators). A red `tools/test.sh` now stops a release.

Design: a code from 1.0.x has 12 letters and all such phones share one network name (DIRECT-FW-FastWifi). A code made by 1.1 has 15 letters and gives the
phone a network name of its own (its last two letters), because Android 10 cannot keep two passwords for one name. The tablet keeps a list (name + code),
suggests every phone's network to Android, and asks the relay at the gateway with each saved code, last used phone first. No change to the relay protocol.

## Next
- Tj tries 1.1 on the phones and the MT8168 tablet; fix what Tj reports. Nothing was tested on real devices by Claude (no device access).

## How to resume
- Read this file, then `git log --oneline`. Build happens on GitHub Actions (.github/workflows/build.yml); local Gradle cannot reach dl.google.com from the cloud container.

## Type check without Gradle
Download org.robolectric android-all 14-robolectric-10818077 from Maven Central, write a stub R (drawable.ic_launcher, drawable.ic_note,
string.app_name) and `javac -cp android-all.jar -d out R.java app/src/main/java/com/tj/fastwifi/*.java`.
