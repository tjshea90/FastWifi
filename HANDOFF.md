# FastWifi handoff (resume here)

Standalone "Fast Wi-Fi" app built from LinkMeter's fast Wi-Fi feature (LinkMeter is read only: never change it).
Package com.tj.fastwifi. One APK, choose Phone or Tablet on first start.

## Done
- Engine copied from LinkMeter (TunStack, FastRelayCore, FastProto, Ip4, SocketPool, KnownServers, WakeTail, ErrorBudget), package renamed.
- Engine end-to-end test passes on Linux: `bash tools/test.sh` (30 checks).
- Prefs, PhoneService (relay + Wi-Fi Direct group), TabletNet, TabletVpn, MainActivity, BootReceiver, manifest written; whole app type-checks with javac against android-all 14 (see below).

- v1.0.1 built and released by GitHub Actions (76 KB APK, engine test passed on the runner too).
- v1.0.3: own port 8797 and key label (LinkMeter uses 8767; Tj saw "port busy" and a refused code with LinkMeter on). Never removes another app's Wi-Fi Direct group.

## Next
- Tj tests on a phone and the MT8168 tablet; fix what he reports. Nothing was tested on real devices by Claude (no device access).

## How to resume
- Read this file, then `git log --oneline`. Build happens on GitHub Actions (.github/workflows/build.yml); local Gradle cannot reach dl.google.com from the cloud container.

## Type check without Gradle
Download org.robolectric android-all 14-robolectric-10818077 from Maven Central, write a stub R (drawable.ic_launcher, drawable.ic_note,
string.app_name) and `javac -cp android-all.jar -d out R.java app/src/main/java/com/tj/fastwifi/*.java`.
