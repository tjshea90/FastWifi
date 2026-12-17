# FastWifi handoff (resume here)

Standalone "Fast Wi-Fi" app built from LinkMeter's fast Wi-Fi feature (LinkMeter is read only: never change it).
Package com.tj.fastwifi. One APK, choose Phone or Tablet on first start.

## Done
- Engine copied from LinkMeter (TunStack, FastRelayCore, FastProto, Ip4, SocketPool, KnownServers, WakeTail, ErrorBudget), package renamed.
- Engine end-to-end test passes on Linux: `bash tools/test.sh` (30 checks).
- Prefs, PhoneService (relay + Wi-Fi Direct group), TabletNet, TabletVpn, MainActivity, BootReceiver, manifest written; whole app type-checks with javac against android-all 14 (see below).

## Next
- Watch the GitHub Actions build; fix what it finds; test on real devices (not done by Claude: no device access).

## How to resume
- Read this file, then `git log --oneline`. Build happens on GitHub Actions (.github/workflows/build.yml); local Gradle cannot reach dl.google.com from the cloud container.

## Type check without Gradle
Download org.robolectric android-all 14-robolectric-10818077 from Maven Central, write a stub R (drawable.ic_launcher, drawable.ic_note,
string.app_name) and `javac -cp android-all.jar -d out R.java app/src/main/java/com/tj/fastwifi/*.java`.
