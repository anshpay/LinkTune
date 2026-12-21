# LinkTune — Agent Instructions

Local DNS-based ad and tracker blocker for Android (local VPN slot, no root/CA) and iOS (DNS profile, Safari content blocker, optional VPN extension).

## Layout
- `android/` — Gradle Android app (JDK 17, Android SDK 35).
- `ios/` — XcodeGen project (`LinkTuneFree`, `LinkTuneVPN`) and `ios/profiles/LinkTune.mobileconfig`.
- `scripts/` — repository utility scripts.
- `.github/workflows/` — CI and unsigned iOS archive workflows.

## Commands
- Android tests, lint, and APKs:
  ```sh
  cd android && ./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
  ```
- iOS project generation (macOS with Xcode + XcodeGen):
  ```sh
  cd ios && xcodegen generate
  ```

## Engineering Invariants
- No backend, no analytics, and no HTTPS/MITM root-certificate inspection.
- Downloaded remote filter lists are excluded from git; failed refreshes must preserve the last usable list.
- Never commit signing keys, keystores, `android/local.properties`, or personal bundle IDs.
- Keep PRs small (`<= 300-500` effective non-test LOC), include before/after proof and `Not shown / Unverified` per `.github/pull_request_template.md` (explicitly noting unverified Android/iOS device or macOS Xcode builds).
- Keep `AGENTS.md` lean (`<= 120` lines).
