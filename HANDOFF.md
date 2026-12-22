# FastWifi handoff (resume here)

Standalone "Fast Wi-Fi" app built from LinkMeter's fast Wi-Fi feature (LinkMeter is read only: never change it).
Package com.tj.fastwifi. One APK, choose Phone or Tablet on first start.

## Done
- Engine copied from LinkMeter (TunStack, FastRelayCore, FastProto, Ip4, SocketPool, KnownServers, WakeTail, ErrorBudget), package renamed.
- Engine end-to-end test passes on Linux: `bash tools/test.sh` (30 checks).
- Prefs, PhoneService (relay + Wi-Fi Direct group), TabletNet, TabletVpn, MainActivity, BootReceiver, manifest written; whole app type-checks with javac against android-all 14 (see below).

- v1.0.1 built and released by GitHub Actions (76 KB APK, engine test passed on the runner too).
- v1.0.3: own port 8797 and key label (LinkMeter uses 8767; Tj saw "port busy" and a refused code with LinkMeter on). Never removes another app's Wi-Fi Direct group.

## In progress: 1.1 (branch `claude/battery-and-phones` from main 17fdd7a)
Tj, 2026-12-22: "Fix the fast WiFi app battery drain, and add to fast WiFi a way to save multiple phones so I can use different phone hotspots at
different times without resetting."
- [x] Battery: `SelectorRest`, `FastRelayCore`, `TunStack` taken from LinkMeter v0.2.350 (only the package line changed). `tools/test.sh` shows it:
  1.0.3 fails 8 of 32 quiet checks (99 % of a core), now 0 fail.
- [x] Several saved phones on the tablet (design below): `Phones`, `Prefs`, `TabletNet`, `TabletVpn`, `MainActivity`, `BootReceiver`.
- [x] Phone: "Make a new code" made the network again and again without end (1.0.3 too; 14 to 21 times in 30 s on emulators). Now once.
- [x] Independent review of the whole diff (2026-12-22). Fixed from it: a second new code while the first network was still being made was lost;
  "Turn off" or the hotspot chosen at that moment left the network on the air; the waiting text says when to switch the tablet's Wi-Fi off and on.
  Tests for it: `tools/glue/.../PressedTwiceTest` (Android's real answers: "yes" at once, the network a moment later, BUSY meanwhile).
- [ ] Emulators green (`emu.yml`), then merge to main without [no-release] in the merge message (CI releases 1.1.x), check the release, close this list.
Design: a code from 1.0.x has 12 letters and all such phones share one network name (DIRECT-FW-FastWifi). A code made by 1.1 has 15 letters and gives the
phone a network name of its own (its last two letters), because Android 10 cannot keep two passwords for one name. The tablet keeps a list (name + code),
suggests every phone's network to Android, and asks the relay at the gateway with each saved code, last used phone first. No change to the relay protocol.

## Next
- Tj tests on a phone and the MT8168 tablet; fix what he reports. Nothing was tested on real devices by Claude (no device access).

## How to resume
- Read this file, then `git log --oneline`. Build happens on GitHub Actions (.github/workflows/build.yml); local Gradle cannot reach dl.google.com from the cloud container.

## Type check without Gradle
Download org.robolectric android-all 14-robolectric-10818077 from Maven Central, write a stub R (drawable.ic_launcher, drawable.ic_note,
string.app_name) and `javac -cp android-all.jar -d out R.java app/src/main/java/com/tj/fastwifi/*.java`.
