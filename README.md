# TempDeGoogle

An Android app (Kotlin + Jetpack Compose) that provides a **temporary, reversible GrapheneOS-inspired de-googled experience** on stock Android phones **without root**, combining four modules:

## Screenshots

<table>
  <tr>
    <td align="center"><img src="screenshots/mode.png" width="180" alt="Mode Dashboard"/><br/><sub><b>Mode</b></sub></td>
    <td align="center"><img src="screenshots/trackers.png" width="180" alt="App Tracker Inspector"/><br/><sub><b>Trackers</b></sub></td>
    <td align="center"><img src="screenshots/shizuku.png" width="180" alt="Shizuku Freezer"/><br/><sub><b>Shizuku</b></sub></td>
    <td align="center"><img src="screenshots/firewall.png" width="180" alt="VPN Firewall"/><br/><sub><b>Firewall</b></sub></td>
    <td align="center"><img src="screenshots/profile.png" width="180" alt="Work Profile"/><br/><sub><b>Profile</b></sub></td>
  </tr>
</table>

1. **App Tracker Inspector (`com.tempdegoogle.app.privacy`)**
   - Scans installed apps locally to show which sensitive data permissions are **Granted** vs **Requested** (Location, Ad ID, Contacts, Camera, Mic, Call Log, SMS, etc.) and detects embedded analytics/ad SDKs (Firebase Analytics, AdMob, Meta SDK, AppsFlyer, Adjust, Branch, Sentry, Mixpanel, etc.).
2. **Shizuku / ADB Package Freezer (`com.tempdegoogle.app.shizuku`)**
   - Uses [Shizuku](https://shizuku.rikka.app/) (`IShellUserService` running as ADB shell UID `2000`) to run `pm disable-user` and `pm enable` with **Telemetry Only**, **Apps + Telemetry**, and **Strict** presets, plus one-tap **Restore All**.
3. **Local No-Root VPN Firewall (`com.tempdegoogle.app.vpn`)**
   - **App Firewall Mode**: Routes selected Google packages (IPv4 + IPv6) into `VpnService` and drops their packets without affecting other apps.
   - **DNS Telemetry Blocker Mode**: Intercepts virtual DNS (`10.0.0.2/32`), returns `NXDOMAIN` for Google analytics/ads/crash-reporting domains, and forwards other DNS queries to Quad9 (`9.9.9.9`).
4. **Isolated Work Profile (`com.tempdegoogle.app.workprofile`)**
   - Uses `DevicePolicyManager` to provision a separate **De-Googled Space** Work Profile with no Google account, hides Google apps inside it, blocks cross-profile sharing, and lets you wipe the profile anytime.

## Building

```bash
./gradlew testDebugUnitTest assembleDebug
```

For a signed release APK:

```bash
KEYSTORE_FILE=/path/to/release.jks KEYSTORE_PASSWORD=... KEY_ALIAS=... KEY_PASSWORD=... ./gradlew assembleRelease
```

## Listing on ShizuStore

ShizuStore indexes apps from **[awesome-shizuku](https://github.com/timschneeb/awesome-shizuku)** and pulls release APKs from GitHub Releases:

1. Push this directory (`temp-degoogle`) to a public GitHub repository.
2. *(Optional, for signed releases)* Add repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`.
3. Push a tag such as `v1.0.0` (`git tag v1.0.0 && git push origin v1.0.0`) so `.github/workflows/release.yml` publishes the release APK.
4. Open a Pull Request on `https://github.com/timschneeb/awesome-shizuku` adding your GitHub repository.

## Support

If TempDeGoogle is helpful to you, you can support ongoing development and testing on [Buy Me a Coffee](https://buymeacoffee.com/aianimecoder).
