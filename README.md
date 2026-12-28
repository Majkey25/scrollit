# ScrollIt (Internal Samsung Auto-Scroll Tool)

[![Repository](https://img.shields.io/badge/GitHub-Majkey25%2Fscrollit-181717?logo=github)](https://github.com/Majkey25/scrollit)
[![Release](https://img.shields.io/github/v/release/Majkey25/scrollit?display_name=tag)](https://github.com/Majkey25/scrollit/releases/latest)
[![Download APK](https://img.shields.io/badge/Download-APK-111111?logo=android&logoColor=white)](#download-apk)
[![Project license](https://img.shields.io/badge/License-MIT-111111.svg)](./LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android%2014%2B-111111?logo=android&logoColor=white)](https://developer.android.com)
[![Language](https://img.shields.io/badge/Language-Kotlin-111111?logo=kotlin&logoColor=white)](https://kotlinlang.org)

ScrollIt is a Kotlin Android app for internal use on Samsung phones. It provides:

1. **Main app screen** for permission setup and advanced tuning.
2. **Floating overlay** for runtime control of downward auto-scroll in other apps.

## Download APK

**Already using 1.0.0 or a beta?** ScrollIt has used a new release key since 1.0.1.
Android cannot install it over the earlier debug builds. Uninstalling clears
local settings. If you choose to switch, note your speed, mode and motion
settings first. After a fresh install, restore those settings and grant the
permissions for your chosen mode again.

* [Download ScrollIt 1.0.2 for Android](https://github.com/Majkey25/scrollit/releases/download/v1.0.2/scrollit-v1.0.2.apk)
* [Release notes and SHA-256 checksum](https://github.com/Majkey25/scrollit/releases/tag/v1.0.2)

## What the app does

- Offers two separate scroll modes:
  - **Touch** is the default. It uses Android Accessibility and works without Shizuku.
  - **AutoScroll** uses Shizuku to hold one system-level touch and move it every 16 ms. This gives Android apps a continuous scroll stream similar to Windows middle-click scrolling.
- Shows only the permissions required by the selected mode.
- Opens the exact Android settings screens needed to enable permissions.
- Starts a floating, draggable overlay above other apps.
- Keeps the existing Accessibility gesture engine as the simple fallback.
- Uses **30 persistent speed levels**, calibrated for slow continuous scrolling.
- Collapses into a small edge bubble and expands back on tap.

## Required permissions

Start with **Touch** for ordinary swipes. If the floating controls appear but the page stays still, check the service for the selected mode.

```mermaid
flowchart TD
    Overlay["Allow drawing over other apps"] --> Mode{"Scroll mode"}
    Mode -->|Touch| A["Enable ScrollIt Accessibility"]
    Mode -->|AutoScroll| B["Start Shizuku and authorize ScrollIt"]
    A --> Swipe["Repeated gestures"]
    B --> Hold["One continuous moving touch"]
```

[PermissionState](app/src/main/java/cz/teply/scrollit/PermissionState.kt) tracks readiness. [OverlayService](app/src/main/java/cz/teply/scrollit/OverlayService.kt) runs the controls. When switching modes, return to the main screen to check the newly selected service.

[Privacy policy, terms and data deletion](https://majkey25.github.io/scrollit/)
are linked from the main screen. Since version 1.0.1, ScrollIt asks for explicit
Accessibility gesture consent and does not request access to screen contents.

1. **Draw over other apps** (`SYSTEM_ALERT_WINDOW`)
2. One scroll backend:
   - **Touch mode:** Accessibility service (ScrollIt Accessibility)
   - **AutoScroll mode:** [Shizuku](https://shizuku.rikka.app/) running and ScrollIt authorized
3. **Foreground service** (overlay runs as foreground service)

## Shizuku AutoScroll setup

Touch mode needs no Shizuku. Use the steps below only for AutoScroll. AutoScroll uses a continuous touch stream because many Android apps ignore mouse-wheel events, including Ultimate Guitar Tabs.

1. Install Shizuku from the [official download page](https://shizuku.rikka.app/download/).
2. On Android 11 or newer, enable **Developer options** and **Wireless debugging**.
3. Open Shizuku. Under **Start via Wireless debugging**, tap **Pairing** and follow its pairing notification.
4. Return to Shizuku and tap **Start**. The top status must say that Shizuku is running.
5. Open ScrollIt and select **AutoScroll**.
6. Under **Setup**, tap **Set up Shizuku** and allow ScrollIt in the Shizuku permission dialog.
7. Allow **Floating controls**, open the controls, and press **Start**.

Non-root Shizuku must be started again after every phone restart. If Shizuku is stopped or access is denied, ScrollIt shows a red message and does not silently switch modes. The official illustrated instructions are in the [Shizuku user manual](https://shizuku.rikka.app/guide/setup/).

## Build APK

The Gradle wrapper downloads the pinned Gradle version and verifies its SHA-256 checksum. JDK 17 and Android SDK Platform 37 are required.

### Windows (recommended)

```powershell
cd C:\Users\teply\Documents\scrollit
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug
```

### Linux/macOS

```bash
cd /workspace/scrollit
./gradlew testDebugUnitTest assembleDebug lintDebug
```

### Expected APK path

- Relative: `app/build/outputs/apk/debug/app-debug.apk`
- Example absolute (Linux in this repo): `/workspace/scrollit/app/build/outputs/apk/debug/app-debug.apk`
- Example absolute (Windows): `C:\Users\teply\Documents\scrollit\app\build\outputs\apk\debug\app-debug.apk`

## GitHub Releases

From 1.0.1 onward, keep the same ScrollIt release key for Android updates.
The SHA-256 fingerprint of the signing certificate is
`13625792bdfff51eb3d376c517cda925933dc157eb6f242e1dbb49f4864c9563`.

1. Tag the reviewed commit on `main` with `v` followed by the app's `versionName`.
2. Check that [Build unsigned release APK](.github/workflows/release-apk.yml)
   passed for that commit. It tests and builds the app without publishing.
3. Sign the verified release APK locally with `apksigner`. Keep the key
   outside the repository. Run `apksigner verify --verbose --print-certs`
   on the signed APK and compare the certificate with the fingerprint above.
4. Publish the signed APK and its `SHA256SUMS.txt` on the matching GitHub
   release. Download the public APK and verify its checksum and signature.

## USB install of a debug build

Use a test device without the official release installed. The debug key differs
from the release key.

```powershell
adb devices
adb install -r C:\Users\teply\Documents\scrollit\app\build\outputs\apk\debug\app-debug.apk
```

## Samsung setup

### Enable Developer options

1. `Settings` → `About phone` → `Software information`
2. Tap **Build number** 7 times

### Enable USB debugging

1. `Settings` → `Developer options`
2. Enable **USB debugging**
3. Connect USB and confirm RSA key prompt

### Enable overlay permission

1. Open ScrollIt
2. Tap **Open overlay permission settings**
3. Enable **Appear on top** for ScrollIt

### Enable accessibility service

1. Open ScrollIt
2. Tap **Open accessibility settings**
3. `Accessibility` → `Installed apps` → **ScrollIt Accessibility**
4. Enable service and confirm warning dialogs

## How to test all features

1. Open ScrollIt and select **Touch** or **AutoScroll**.
2. Check that **Floating controls** and the selected backend are **On**.
3. Choose a speed from `1..30`; optionally expand **Motion details**.
4. Tap **Open controls**.
5. Drag overlay to desired place.
6. Tap **Start** on a long page.
7. Verify the page scrolls downward continuously.
8. Tap **+** and **-**:
   - speed number updates `1..30`
   - change applies while scrolling is already running
9. Tap **Stop** and verify scrolling stops immediately.
10. Tap **Hide** and verify the bubble appears on the screen edge.
11. Tap the bubble and verify the overlay expands back.
12. Tap **Exit** and verify the overlay and foreground notification close.
13. Disable the selected backend and tap **Start** again. Verify a red error message appears and no fallback starts.

## Known limitations

- Some apps/screens ignore injected accessibility gestures.
- AutoScroll uses touch injection because many Android apps ignore mouse-wheel events.
- AutoScroll requires Shizuku because ordinary Android apps cannot inject system input events.
- Gesture behavior differs slightly across One UI versions.
- Exact smoothness depends on app rendering and refresh timing.
- `connectedDebugAndroidTest` needs emulator or physical device.

## Project structure (key files)

```text
app/src/main/java/cz/teply/scrollit/
  MainActivity.kt
  OverlayService.kt
  ShizukuAutoScrollEngine.kt
  ShizukuInputUserService.kt
  TouchScrollProfileFactory.kt
  ScrollAccessibilityService.kt
  ScrollSettings.kt
  ScrollSettingsStore.kt
  ScrollSpeed.kt

app/src/main/res/layout/
  activity_main.xml
  overlay_controls.xml
  overlay_bubble.xml

app/src/main/res/xml/
  scroll_accessibility_service.xml
```

## Contributing

Anyone can contribute. See [Contributing](CONTRIBUTING.md) for the fork-and-PR process and how to check your change.

## License

The original source is available under the [MIT License](./LICENSE). For older releases, check the license shipped with that version.
