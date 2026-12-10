# Shorts Guard

Android app that blocks YouTube Shorts (and, optionally, Instagram Reels).
It is an Accessibility Service: when a Shorts/Reels player appears on screen it
presses Back, so the player closes. Regular videos keep working.

## What it blocks
- YouTube app: the Shorts player (from the Shorts tab, the home-feed shelf, links)
- Instagram app: the Reels viewer (toggle, on by default)
- Browsers (Chrome, Brave, Edge, Firefox, Samsung Internet, Opera):
  youtube.com/shorts and instagram.com/reel pages (toggle)

## Build
- **GitHub Actions:** every push to `main` (or a manual run from the Actions
  tab) builds the APK. Open the run and download the `ShortsGuard-debug-apk`
  artifact (a zip containing `app-debug.apk`).
- **Locally:** open this folder in Android Studio, or run `./gradlew assembleDebug`
  with the Android SDK installed. The APK lands in `app/build/outputs/apk/debug/`.
Plain Java, no libraries; minSdk 24 (Android 7), targetSdk 34.

## Install on the phone (over USB)
Google Play Protect blocks installs from a browser, file manager or chat app
for any app that has an Accessibility service ("App blocked to protect your
device"). Shorts Guard needs that service to see Shorts, so install it over
USB instead, which this block does not cover:

1. On the phone: Settings > About phone > tap **Build number** 7 times, then
   Settings > System > Developer options > turn on **USB debugging**.
2. Plug the phone into the computer and allow the "USB debugging" prompt.
3. Either press **Run** in Android Studio, or download the APK from the
   GitHub Actions run (unzip `ShortsGuard-debug-apk`) and run
   `adb install -r app-debug.apk`.
4. Open Shorts Guard, tap "Turn on in Accessibility settings", find
   "Shorts Guard blocker" (on some phones under Installed/Downloaded apps)
   and switch it on.

USB debugging can be turned off again afterwards; the app stays installed.

## Known limits
- Detection uses YouTube/Instagram internal view ids. An app update can rename
  them; if Shorts start getting through, the ids in BlockerService.java need updating.
- Anyone with access to the phone can turn the service off in settings.
