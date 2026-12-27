# PocketLift

A lightweight, offline-first personal workout tracker for Android and the web.

## Current baseline

This repository restores **PocketLift Form V6**, from the Android 8+ compatibility APK preserved on 21 November 2026. It retains four strength workouts (A–D), animated form guides, shared working weights, set and rep logging, session history and JSON backup/restore. No account, tracker or cloud service is required.

- `web/index.html` — editable main application.
- `web/assets/` — original exercise pictures and movement loops as separate binary assets.
- `android/app/src/main/` — reconstructed Android WebView wrapper and original icon.
- `web/hotel/` — separate, later hotel workout guide with a guided timer, restored from the 1 December 2026 edition; location-specific branding has been removed. It is not a replacement for the main tracker.
- `tools/` — deterministic offline bundler and Android build command.
- `tests/` — recovery verification and synthetic-user browser smoke tests.

## Run the web app

From the repository root:

```sh
python3 -m http.server 8000 --directory web
```

Visit http://localhost:8000/ for the tracker, or http://localhost:8000/hotel/ for the standalone hotel guide. Data remains in the browser's local storage. The Android app is entirely offline. To create an offline single-file web copy, run:

```sh
python3 tools/bundle.py web/index.html dist/PocketLift.html
python3 tools/bundle.py web/hotel/index.html dist/PocketLift-Hotel.html
```

## Build Android

Install JDK 17 (or newer), Python 3, zip, and the Android SDK platform 35 and build-tools 35.0.0. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT`, then:

```sh
bash tools/build-android.sh
```

The result is `dist/PocketLift-unsigned.apk`. Custom SDK paths can be supplied via `ANDROID_JAR` and `ANDROID_BUILD_TOOLS`. For a standalone Eclipse Java compiler, set `ECJ_JAR` instead of using javac.

**Installing upgrades:** the legacy package ID is `app.pocketlift.legacy`, versionCode 2 / versionName 2.0, minimum Android 8 (API 26). The original WebView storage origin and schema are preserved. Android will nevertheless require the same signing key for an in-place update. The original private signing key was not present in the saved APK and is deliberately not in this public repository. Do not uninstall your working app just to install a new build. First export a backup in Settings; sign an upgrade using the original key if it is available. A differently signed APK cannot update the existing installation.

The original target SDK (28) is retained for a faithful compatibility baseline; SDK modernization should be tested as a separate change. The unsigned build is not an installable release.

## Verify

```sh
python3 -m unittest discover -s tests -p 'test_*.py' -v
python3 -m pip install playwright
python3 -m playwright install chromium
python3 tests/smoke_web.py
```

The main offline HTML is reconstructed byte-for-byte from the saved V6 APK (SHA-256:
`c45be7e873e8c1f19d8d9dcfa69db8e7ea7d73925e56c2cf18bc5fcf2d9e881e`).
The Java wrapper was reconstructed based on the original manifest and DEX; it is not the original Java source file. The hotel mode is preserved with generic branding and its own storage key.

Workout backups, real workout history, credentials and signing keys must never be committed. The current repository is public. Original APKs remain in the owner's saved files, rather than being checked into Git.

## Known limitations

- Browser and Android on-device stores are independent; use backup/restore to move records.
- The original app's Android file-picker interaction has not been verified on physical hardware. Pasting a text backup is also supported.
- Exercise demonstrations are illustrations, not verified coaching videos.
- The restored app is a migration baseline, not a feature redesign.
