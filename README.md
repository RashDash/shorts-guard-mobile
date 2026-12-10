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

## Install on the phone
1. Copy the APK to the phone and open it (allow "Install unknown apps" when asked).
2. Open Shorts Guard, tap "Turn on in Accessibility settings".
3. Find "Shorts Guard blocker" (on some phones under Installed/Downloaded apps)
   and switch it on. On Android 13+, if it is greyed out: Settings > Apps >
   Shorts Guard > ⋮ menu > "Allow restricted settings", then try again.

## Known limits
- Detection uses YouTube/Instagram internal view ids. An app update can rename
  them; if Shorts start getting through, the ids in BlockerService.java need updating.
- Anyone with access to the phone can turn the service off in settings.
