# BB Cast

[![License: PolyForm Noncommercial 1.0.0](https://img.shields.io/badge/License-PolyForm%20Noncommercial%201.0.0-blue.svg)](https://polyformproject.org/licenses/noncommercial/1.0.0)
[![Status: Actively Developed](https://img.shields.io/badge/status-actively--developed-brightgreen.svg)](#maintenance)

**Source-available. Free for noncommercial use; commercial use requires a separate license.** See [License](#license).

English · [简体中文](README.zh-CN.md) · [Local API](docs/API.md) · [Website](https://imbbbbb.github.io/bb-cast/) · [Releases](https://github.com/imbbbbb/bb-cast/releases)

BB Cast is an app for Android TVs and TV boxes. It serves a web page on your local network (port `6688`, also reachable via `bbcast.local:6688` over mDNS). Open it in a browser on your phone or computer to push and install APKs, type text into the TV, and use your phone as a remote. Pushing, typing and remote control stay on your local network; the only thing that goes online is the check for new versions (see [Online updates](#online-updates)).

Current version: `1.4.0`. Supports Android 9 and later (`armeabi-v7a`, `arm64-v8a`). Tested mainly on Sony TVs (Android 12). See [CHANGELOG.md](CHANGELOG.md) for release history.

## Features

- **Push and install (APKs, split bundles & files)**: choose files on your phone (including `.apk.1` files renamed by WeChat), or drag them onto the web page on your computer, several at once. Single `.apk` and split APK bundles (`.apks` / `.xapk` / `.apkm`) are inspected locally against the TV's supported architecture (32-bit `armeabi-v7a` / 64-bit `arm64-v8a`), blocking incompatible packages before uploading and automatically selecting the matching native split on the TV; ordinary files (`.m3u`, `.json`, `.srt`, images, etc.) are saved directly to `Download/BBCast/` (Android 10+) or the app's external `Download/BBCast/` directory (Android 9) after TV confirmation. Both the web page and the TV keep a history with progress, results and failure reasons. Installed apps can be opened with one click.
- **Remote typing**: when you open a text field on the TV, the BB Cast keyboard appears and the web page switches to "Input". What you type on your phone, including Chinese, appears in the TV's text field as you type, and frequently used strings can be pinned to favorites in the browser. You can also type with the TV remote (or by touch on touchscreen devices) on the BB Cast keyboard (pinyin, English, symbols), and switch back to the system keyboard with the globe key.
- **Remote control**: D-pad, OK, Back, Home, Menu, volume, mute, TV settings and standby; hold the D-pad or volume keys to repeat. On phones the TV screenshot preview collapses into a compact top bar by default so the D-pad, navigation keys and volume all fit on one screen (tap to expand and remember your preference). Switch the remote tab to **Trackpad** for a translucent dot cursor (slide to move, tap to click, two-finger scroll, press-and-hold; supports full-screen touch and press-and-drag under ADB debugging, and accessibility node clicks in other modes for sideloaded phone apps). On a computer you can use both the keyboard and mouse.
- **Installed apps**: browse launchable apps on the TV (including sideloaded phone apps without a TV banner) from the web **Apps** tab with search, user/all filtering, real app icons, one-tap launch, and confirmation-modal protected Android uninstall.
- **Several TVs**: when more than one TV on your network runs BB Cast, you can switch between them on the web page.
- **Device authorization & quick access**: scanning the QR code on the TV lets you in right away (using `?k=` query parameters, automatic pairing-key rotation after each successful scan so leaked QR screenshots expire immediately, 1-year Cookie + `localStorage` dual persistence, and automatic unique-device deduplication). A new device that types the address by hand must be allowed on the TV. Allowed devices can be removed in TV settings. You can also visit `http://bbcast.local:6688` over mDNS and add the web page to your phone's Home Screen (PWA) so it keeps working even if your TV's LAN IP changes. Because LAN traffic uses plain HTTP, BB Cast is intended for trusted home networks only.

## Verified Devices

| Device / Environment | OS & ABI | Push & Install | Remote Typing | Remote & Screenshot | Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Sony BRAVIA 4K (e.g. XR-75X90J) | Android 12 (`armeabi-v7a`) | ✓ | ✓ | ✓ (incl. IP Control) | Primary reference device |
| Xiaomi TV S65 Mini LED (`MiTV-MFTR0`) | HyperOS Android 14 (`armeabi-v7a`) | ✓ (`ACTION_VIEW` fallback) | ✓ (in-process IME recovery in 1.3.1+) | ✓ (ADB Enhanced) | HyperOS background kill recovery pending further real-device feedback |
| Android TV 13 Emulator (`tv33`) | Android 13 (`arm64-v8a`) | ✓ (incl. splits & files) | ✓ | ✓ | Full automated E2E suite per release |
- **Self-check and diagnostics**: the self-check page on the TV shows the device model, Android version, supported app ABI (32-bit / 64-bit), real TV system memory (`used / total GB`), and app CPU usage with core count, lists whether each feature works and why not, and jumps to the setting that fixes it. From the web page you can export a diagnostics file with the TV brand and model, Android version, the state of the input method, accessibility and other settings, the self-check results and logs. Private details are removed on export (TV name, Wi-Fi name and device names become `<名称>`, IP addresses keep only the first two parts, no tokens, keys or password-field content), so you can attach it to a GitHub issue as is.
- **About**: the last item in the TV settings shows the version with inline update status, device model & supported app architecture, a single smart update button on the right, and a QR code linking to the project website (generated on the TV, no network needed). The web page also links to GitHub and author contact at the bottom.
- **Languages**: English, Simplified Chinese, Traditional Chinese, Japanese and Korean. The TV follows the TV's system language and the web page follows your browser; other languages show English. The TV keyboard only has pinyin and English: pinyin is the default in Simplified Chinese, English in the other languages (the 中 key still works and types Simplified Chinese). For Traditional Chinese, Japanese and Korean, type on your phone: anything your phone's keyboard can type works.

## Install

1. Download the latest APK from the [website](https://imbbbbb.github.io/bb-cast/) (hosted directly on the site) or [GitHub Releases](https://github.com/imbbbbb/bb-cast/releases), copy it to a USB drive, and install it with a file manager on the TV (the first time, Android asks you to allow installing unknown apps).
2. To update later: when a new version is available, the top of the BB Cast home screen shows "New version x.y.z · Update"; press Update (see below). You can also push the new APK from the web page's Upload tab. After updating, the service restarts by itself, the web page reconnects, and your settings and history are kept.

### Online updates

- BB Cast checks once each time it opens: it reads `latest.json` from the project site (falling back to GitHub Releases; a plain GET request with no device information) and shows a notice on the home screen if there is a new version. It never checks in the background.
- After you press Update, BB Cast downloads the APK and checks its size, SHA-256, package name and version. Only if everything matches does it hand the APK to Android, which shows its install prompt. Android refuses APKs signed with a different key.
- Settings › About: view the inline update status next to the version number and use the single smart button on the right to check for updates, download, or retry.
- If a check fails (no internet, GitHub unreachable), BB Cast doesn't bother you and only notes it in the diagnostics log; a manual check shows the reason.

Updates must be signed with the same key; otherwise Android reports a signature conflict and you have to uninstall first (which deletes BB Cast's data).

### Install or update blocked by Google Play Protect

On TVs and boxes with Google services (Google TV, Chromecast, Nvidia Shield, etc.), Google Play Protect currently classifies BB Cast as harmful and shows "Harmful app blocked: This app can install potentially harmful apps without your permission" when you install or update it. Our guess is that this is because BB Cast can install any APK you push to it and controls the TV through accessibility and local ADB. It asks for your confirmation on the TV before installing anything, and all of its source code is in this repository for you to review.

If you trust BB Cast, turn off scanning before installing:

- **Android TV, Android 11 or later**: Google Play Store › Menu › Play Protect › Settings, turn off "Scan apps with Play Protect".
- **Android TV, Android 10 or lower**: Settings › Apps › Security & restrictions, turn off "Verify apps".
- **Google TV**: Settings › Privacy › Security, turn off "Scan apps with Play Protect". This path comes from third-party guides; Google's own help only lists the two above, and devices may differ.
- Some devices show "Details › Install anyway" in the warning; use it if it's there. If the warning only has "Got it", the install is fully blocked and you need to turn off scanning first.

**Please note**: according to Google, Play Protect may disable or even automatically remove apps it classifies as harmful, so if you turn scanning back on after installing, BB Cast may be disabled. Turning off scanning lowers protection for every app on the TV; decide for yourself. Source: [Android TV Help: Google Play Protect](https://support.google.com/androidtv/answer/12188351). TVs without Google services are not affected.

## First-time setup

The first time you open BB Cast, a five-step guide walks you through:

1. **Set BB Cast as the default input method**: needed for remote typing, the TV keyboard and the D-pad in Standard mode. Afterwards, to use voice input on the system keyboard, switch to it with the globe key on the BB Cast keyboard.
2. **Turn on the accessibility service**: needed for the receive prompt when pushing, Back and Home on the remote, and screenshots.
3. **Allow installing apps**: needed to install pushed APKs.
4. **Allow reading the Wi-Fi name**: only used to show the Wi-Fi name on the home screen (Android requires location permission for that; BB Cast doesn't use your location). Everything else works without it.
5. **Choose a remote mode**: see the next section.

Each step has a button that opens the right settings page and ticks itself once done. You can continue without finishing a step; the home screen marks the affected features. On some TVs the switches for third-party keyboards or accessibility can't be toggled with the remote: with USB debugging on, these two steps offer "Set with ADB in one step". If a settings page doesn't exist on your TV, the guide shows the ADB command to run from a computer.

The guide only opens by itself once; run it again from Settings › Restart setup guide.

**Note**: don't "Force stop" BB Cast in the system settings, and don't add it to cleaner apps. After a force stop, Android turns off its accessibility service (and some TVs also switch the default input method). If USB debugging is on and you allowed BB Cast, it turns accessibility back on by itself when reopened; otherwise the home screen tells you to turn it on.

## Remote modes

Choose in the last step of the guide or in Settings › Remote mode; you can switch at any time.

| Mode | What you need | Where it works |
|---|---|---|
| **Standard** | Complete basic setup (default input method & accessibility) | Home screen, apps and system settings. In a few dialogs and video players the D-pad may not work; the web page tells you when that happens |
| **Enhanced · IP control** (Sony only) | Turn on the TV's IP control and set a key | Controls more video players and system screens |
| **Enhanced · ADB debugging** | Turn on the TV's USB debugging | Controls more video players and system screens |

Back, Home and volume work in both modes. If Enhanced mode can't connect, the TV and the web page show why and offer "Retry" and "Use standard mode"; BB Cast never switches back to Standard mode silently.

### Turn on Sony IP control

1. TV Settings › Network & Internet › Remote device settings › turn on "Control remotely".
2. TV Settings › Network & Internet › Home network › IP control: set Authentication to "Normal and Pre-Shared Key" and set a pre-shared key (any string you choose).
3. BB Cast Settings › IP control: enter the same key and press "Save and connect".

You don't need "Remote start"; BB Cast doesn't use it, and leaving it off saves standby power. The key is stored only in BB Cast on the TV and never appears on the web page or in diagnostics.

### Turn on ADB debugging

1. TV Settings › About: press "Build" 7 times to enable Developer options.
2. In Developer options, turn on "USB debugging".
3. BB Cast Settings › Remote mode › Enhanced › ADB debugging. The TV asks "Allow USB debugging?": check "Always allow from this computer" and press Allow. You won't be asked again after restarting the TV.

BB Cast connects to the TV's own debugging port 5555 and only runs a few fixed commands: sending remote keys and touch coordinates, enabling its own input method, and turning its own accessibility service back on. Phones and tablets don't open port 5555 by default; run `adb tcpip 5555` once from a computer.

## The web page won't open on my phone

The "Can't open it?" panel next to the QR code on the TV says the same:

- Connect your phone to the same router's Wi-Fi as the TV, not a guest network;
- Turn off "AP isolation" (sometimes called "client isolation") in your router settings;
- Turn off VPN and proxy on your phone;
- Check that the address in your browser matches `http://<TV IP>:6688` shown on the TV.

## Known limitations

- **Apps with their own keyboard**: some video apps draw their own keyboard instead of using the system input method, so remote typing doesn't work there. In such apps the web page keeps saying "No input field open on the TV yet"; type with the TV remote instead.
- **Standard mode coverage**: Standard mode sends keys through the input method and accessibility, so the D-pad may not work in some dialogs, overlays and video players; without ADB debugging, the trackpad clicks and scrolls via accessibility nodes and doesn't support press-and-drag or custom-drawn canvases (the web page notifies you right away). Use "Enhanced · ADB debugging" for full coverage and press-and-drag.
- **Screenshots**: need Android 11 or later and the accessibility service. Copy-protected video shows as black. Screenshots are at least about 1 second apart.
- **Play / pause**: most video apps ignore media keys; press OK to play and pause (like Sony's own remote).
- **Voice input**: with BB Cast as the default input method, switch to the system keyboard with the globe key to use voice input.
- **Wake from standby**: once the TV is in standby or off, the web page can't wake it; turn it on with the TV remote.
- **Wireless debugging pairing**: ADB debugging mode doesn't support the pairing codes of Android 11+ "Wireless debugging". On such devices use IP control (Sony) or Standard mode.
- **Force stop**: see the note under First-time setup.
- **IPv4 local networks only**.
- **Blocked by Google Play Protect**: on devices with Google services, BB Cast is currently classified as harmful and its installation is blocked; see Install.
- **TVs and boxes running a 32-bit OS**: some devices with 2 GB of RAM or less (such as the standard tube-shaped Nvidia Shield TV 2019, certain streaming sticks and smart TVs) run a 32-bit Android OS (`armeabi-v7a`). They can install and run BB Cast normally, but Android cannot install third-party APKs built only for 64-bit (`arm64-v8a`); the Upload tab warns upfront and blocks 64-bit-only APKs locally before uploading.
- **Containerized Android systems without Accessibility or ADB**: some non-Android TVs running an embedded Android compatibility container (such as certain China-region Samsung Tizen TVs) do not expose Android Accessibility services or ADB debugging. On such TVs, APK push & install and manual device approval still work while BB Cast is open on screen, and remote typing works normally, whereas background push prompts, Back/Home remote keys, trackpad, and screenshots are unavailable.
- **No Japanese, Korean or Zhuyin input on the TV keyboard**: see Languages under Features.
- **Plain http on the local network**: traffic between your phone and the TV is not encrypted. Please use BB Cast on your own home network.

## Development

### Build

You need JDK 21 and the Android SDK (platform 36); Gradle installs NDK 28.2.13676358 and CMake if they're missing. Point `JAVA_HOME` at the JDK and `ANDROID_HOME` (or `sdk.dir` in `local.properties`) at the SDK.

```sh
./gradlew assembleDebug      # without a signing key; output app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # with a signing key (see below); output app/build/outputs/apk/release/app-release.apk
```

Debug builds are signed with the debug key and can't update a release build, or vice versa. Every push to GitHub runs Actions to build a debug APK, run lint and unit tests (`.github/workflows/build.yml`).

### Code map

Kotlin sources are in `app/src/main/java/com/bbcast/tv/`, the TV web page in `app/src/main/assets/web/`, and the project website in `site/`.

| Area | Files | Notes |
|---|---|---|
| Foreground service | `ServerService.kt`, `BootReceiver.kt` | Ktor (CIO) web server and all endpoints; starts at boot and after updates; auto-rebinds accessibility via local ADB if turned off or isolated in `Crashed services` |
| Device authorization | `Auth.kt`, `web/auth.js` | QR pairing key (`#k=…`) or approval on the TV; every endpoint except `/`, `/web/*` and pairing needs a token; the Host header must be a local address |
| Live connection | `Clients.kt`, `TvState.kt`, `web/link.js` | WebSocket `/ws`; the TV pushes its state when it changes and receives trackpad frames; disconnected phones are dropped within 9 seconds |
| Pushing | `Pushes.kt` | Batch confirmation on the TV, streamed upload, single APK & split bundle (`.apks`/`.xapk`/`.apkm`) `PackageInstaller` sessions with ABI filtering and single-APK `ACTION_VIEW` fallback (`ApkProvider` + `InstallBridgeActivity`), ordinary file saving to `Download/BBCast/`; history in `files/pushes.json` |
| Installed apps | `Apps.kt` | Lists launchable TV & sideloaded apps, renders icons, opens apps and triggers Android's native uninstall confirmation with BAL checks |
| TV keyboard and pinyin | `BbIme.kt`, `Keyboard.kt`, `Pinyin.kt`, `cpp/` | Input method service; AOSP PinyinIME engine via JNI |
| Remote control & trackpad | `Remote.kt`, `Keys.kt`, `Mouse.kt`, `Ircc.kt`, `BbAccessibilityService.kt` | Key whitelist (`Key` enum); unified translucent dot cursor; D-pad & trackpad channels: accessibility, input method, local ADB (full-screen touch, scroll & drag), Sony IP control |
| Several TVs | `Peers.kt` | NSD `_bbcast._tcp` |
| TV screens | `MainActivity`, `GuideActivity`, `SettingsActivity`, `CheckActivity`, `Setup.kt`, `Checks.kt`, `Ui.kt` | Built for 960×540 dp and scaled down on smaller screens |
| Diagnostics | `Diag.kt`, `Checks.kt`, `Privacy.kt` | `GET /api/diag` exports device, settings and app state with private details removed |
| Online updates | `Update.kt` | Reads `BuildConfig.UPDATE_URL`, verifies the download, installs through the push flow |
| Languages | `Lang.kt`, `res/values*/strings.xml`, `web/i18n*.js` | Text the TV sends to the web page is generated in the page's language (`lang` on the WebSocket, `X-BB-Lang` on requests); logs and diagnostics are always Simplified Chinese |

### Tests

```sh
./gradlew lintDebug testDebugUnitTest
```

Emulator tests run on an Android TV emulator (Android 13 or later) with BB Cast installed and USB debugging on:

```sh
cd tools && npm install && npx playwright install chromium webkit && cd ..
tools/run-all.sh app/build/outputs/apk/release/app-release.apk
```

`run-all.sh` runs seven suites in order (setup guide, web page, pushing, input, remote, several TVs, authorization). Also in `tools/`: `update-test.mjs` (online updates against a local fake of GitHub Releases), `soak-test.mjs` (stability), `lang-shots.sh` and `lang-web.mjs` (screenshots in every language). The tests assert Simplified Chinese text, so they set BB Cast and the browser to `zh-CN`.

### Releases and signing

`tools/release.sh <notes.json>` builds a signed release, computes its SHA-256, writes `latest.json` to `build/release/<version>/`, and after you type `yes`, tags the version and uploads both files to GitHub Releases. The signing key never leaves the maintainer's machine: Gradle reads it through the `bbcast.keystore` property (`~/.gradle/gradle.properties`); without it, release builds are unsigned.

Sideloaded updates must always be signed with the same key. Official BB Cast builds have a certificate SHA-256 starting with `0B:76:3D:FB:45:00:BE:1D`; the exported diagnostics show it as `signature`.

## License

BB Cast is licensed under the **PolyForm Noncommercial License 1.0.0** (SPDX: `PolyForm-Noncommercial-1.0.0`). It restricts commercial use and is not an OSI-approved license; it is **source-available**.

- **Free**: personal use, study, research and hobby projects, and use, modification and distribution by noncommercial organizations (schools, charities, public research organizations, government institutions).
- **Not free**: any commercial use, including use inside a company, client projects, preinstalling it on devices you sell, offering it as a hosted service, or reselling it.
- **Commercial licenses**: contact on Telegram [t.me/me888888888888](https://t.me/me888888888888) with who you are, how you'll use it and at what scale. See [LICENSING.md](LICENSING.md).
- **The icon and banner** are the author's channel avatar. All rights reserved; they are not covered by the license.

Full license text: [LICENSE](LICENSE). Third-party components: [NOTICE.md](NOTICE.md).

## Contributing

Issues and PRs are welcome; please read [CONTRIBUTING.md](CONTRIBUTING.md) first.

- Opening a PR means you agree to the [CLA](CLA.md): your contribution is licensed to the community under PolyForm Noncommercial 1.0.0, and you grant the maintainer the right to sublicense it under commercial licenses.
- Use Conventional Commits, for example `feat: ...` or `fix: ...`.
- When reporting a bug, include the TV brand and model, Android version, and the file from "Export diagnostics" on the web page.

## Security

Please don't report vulnerabilities in public issues. Follow [SECURITY.md](SECURITY.md) and use GitHub's private vulnerability reporting.

## Maintenance

- Maintainer: 小声逼逼 ([@imbbbbb](https://github.com/imbbbbb))
- Maintained in spare time; issues usually get a first reply within a week, no guaranteed response time.
- Code of conduct: [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md). Governance: [GOVERNANCE.md](GOVERNANCE.md).
