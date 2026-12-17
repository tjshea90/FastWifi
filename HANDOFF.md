# FastWifi handoff (resume here)

Standalone "Fast Wi-Fi" app built from LinkMeter's fast Wi-Fi feature (LinkMeter is read only: never change it).
Package com.tj.fastwifi. One APK, choose Phone or Tablet on first start.

## Done
- Engine copied from LinkMeter (TunStack, FastRelayCore, FastProto, Ip4, SocketPool, KnownServers, WakeTail, ErrorBudget), package renamed.
- Engine end-to-end test passes on Linux: `bash tools/test.sh` (30 checks).
- Prefs, PhoneService (relay + Wi-Fi Direct group), TabletNet, TabletVpn written.

## Next
- MainActivity, BootReceiver, AndroidManifest; type-check with javac against android-all; GitHub Actions build + release.

## How to resume
- Read this file, then `git log --oneline`. Build happens on GitHub Actions (.github/workflows/build.yml); local Gradle cannot reach dl.google.com from the cloud container.
