# LinkTune

LinkTune blocks ad and tracker domains on Android and iOS. On Android it uses the local VPN slot to filter DNS requests. Web pages, videos and other app traffic go directly to their destinations. No root access or CA certificate is required.

**Maintenance status** — Published as-is. No regular releases, support, or security updates are planned. Forks are welcome. Remote filter updates depend on third-party providers.

## Android 8 or later

1. Download the signed APK from [Releases](https://github.com/anshpay/LinkTune/releases/latest). Older debug builds use a different signing key. Uninstall those builds before installing this release. That clears their settings.
2. Open LinkTune, tap the power button, and approve Android’s VPN prompt. Only one VPN can run at a time.
3. Open the gear menu to review recent domains, allow a site, bypass an app, or change DNS providers.

Bundled rules work immediately. Android schedules a daily refresh of [OISD Small](https://oisd.nl/) when connected. [AdGuard DNS Filter](https://github.com/AdguardTeam/AdGuardSDNSFilter) is optional. Failed downloads leave the last usable file in place. You can disable both lists and keep the bundled rules.

If you installed the old LinkTune root certificate, remove it from Android’s user credentials. This version does no HTTPS inspection.

## iPhone and iPad

Download [the DNS profile](ios/profiles/LinkTune.mobileconfig) and inspect it before installation. Open it on the device, then go to **Settings → General → VPN & Device Management**. Install the profile and verify your DNS selection there. Remove the profile from the same screen to undo the change.

The profile offers AdGuard, Mullvad and Control D. Blocking depends on the selected provider. The optional iOS app includes a Safari content blocker with bundled rules. The VPN variant also filters DNS locally, uses Cloudflare for allowed requests and supports OISD Small. Reconnect it after updating rules or changing its allowlist.

## What DNS blocking can do

A blocked hostname returns a local “name does not exist” reply. This can stop ad requests before a connection starts. Some apps, including OLX, may still show a blank ad screen with a countdown. The app controls when Skip becomes available. DNS cannot shorten that timer or separate ads from content on the same hostname.

If an app breaks, allow the affected domain from **Log** or exclude the app under **Bypass**. A bypass also lets its ads through. Private DNS and apps with their own resolvers may skip filtering.

## Privacy

- Android uses Cloudflare DNS over HTTPS by default. You can choose Quad9, AdGuard or your own HTTPS endpoint. Only the explicit UDP option uses unencrypted DNS, with Cloudflare and Google as resolvers.
- The selected provider receives allowed DNS requests. List providers see update requests. LinkTune runs no backend and includes no analytics.
- Android holds up to 300 recent domains in memory while filtering. Stopping clears the log. Counts, settings, manual rules and filter files stay on the device.
- Android reads installed app names for automatic payment-app exclusions and the bypass picker. Detection is approximate. Review exclusions if you rely on them.

## Build

Android requires JDK 17, Android SDK 35 and an SDK path in `ANDROID_HOME` or `android/local.properties`.

```sh
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Install the debug APK for development. Release builds are unsigned until you sign them with your own Android key.

For iOS 15 or later, install Xcode and XcodeGen on macOS. Run `cd ios && xcodegen generate`, then open the generated project. Choose `LinkTuneFree` or `LinkTuneVPN`. Configure signing and your own bundle IDs. The VPN build needs the Network Extension entitlement and a shared App Group. Update the matching identifiers in Swift and the entitlements. GitHub Actions produces unsigned iOS archives.

## License

[MIT](LICENSE) covers LinkTune’s source. Dependencies, the Gradle wrapper and remote filter lists retain their own licenses. Downloaded filter lists are excluded from this repository.
