# PocketLift

A lightweight, offline-first personal workout tracker for Android and the web.

## What it does

Four strength workouts (A–D) with animated form guides, shared working weights, set and rep logging, history and backup. No account, tracker or cloud service.

New since the original:

- **Progressive overload coach.** Beat last time by a rep, then add weight when every set tops the range: up to about 10% for legs and hips, 5% for upper body. Increases are offered when you start a workout. A set far over range prompts more weight straight away. One flat session adds a minute of rest; a second triggers one lighter session, then a return to the old best. A lift that starts too heavy (most sets under range) gets a lighter weight to build from. Steps default to the owner's gym: 6 kg cable stack, 1.25 kg a side on the barbell and 2.5 kg dumbbell jumps; change them in Settings.
- **Balanced plan.** Workouts A–D cover the whole body in three or four sessions a week, each about 35 minutes with plate changes. "Short on time" takes a set off each exercise.
- **Plates.** Bar weights are the plates on one side, dumbbell weights the plates on one dumbbell, never counting the bar, and each card shows what goes on each side from the sizes you own. Before a workout, "Load before you start" lists the plates for every bar and dumbbell lift and what to add or take off since last time.
- **Less to think about.** Every exercise says what to set up (bench, cable height, attachment). The last set can be undone in one tap and an exercise skipped for the day. The screen stays on between sets, and a workout left open is offered for saving.
- **Goals.** Pick up to three muscles to put first and how often you train. Progress shows weekly sets per muscle, finds gaps in the plan and adds a set in one tap, which the widget and floating panel follow. After the last set of an exercise the coach asks how much was left, or whether it hurt, and plans from the answer. Rules and sources: [docs/COACH.md](docs/COACH.md).
- **Body tab** for weight and optional waist. A smoothed trend filters daily swings, and the summary compares your weekly pace with your lifts. Old weigh-ins can be pasted in as a list. It cannot measure body fat directly.
- **Light and dark themes**, one-tap set logging and a thumb-reach action bar.
- **Travel mode**: the owner's band-only hotel week (arrival pump plus A–D) with a guided timer, beeps, a screen that stays on, and a photo session.
- **Progress view** with each exercise's best sets and trend.
- **Rest timer** that also buzzes with the phone locked, aware of supersets, and two-tap set and rep logging.
- **Home-screen widget** (Android) with a picture, sets and weight for every exercise, or a thin one-row strip with the same plan.
- **Galaxy Watch app**: log sets, see the rest countdown, and finish a workout from the wrist, with the phone or without it. See [docs/WATCH.md](docs/WATCH.md).
- **Floating panel** (Android) to log sets and see the rest timer above other apps. Needs Android's "display over other apps" permission.

- `web/index.html` — editable main application.
- `web/assets/` — original exercise pictures and movement loops as separate binary assets.
- `android/app/src/main/` — reconstructed Android WebView wrapper and original icon.
- `android/wear/` — the watch app. `android/shared/` — workout rules used by both.
- `tools/` — deterministic offline bundler and Android build command.
- `tests/` — recovery verification and synthetic-user browser smoke tests.

## Run the web app

From the repository root:

```sh
python3 -m http.server 8000 --directory web
```

Visit http://localhost:8000/. Data remains in the browser's local storage. The Android app is entirely offline and loads its pictures on demand from the APK. To create an offline single-file web copy, run:

```sh
python3 tools/bundle.py web/index.html dist/PocketLift.html
```

## Build Android

Install JDK 17 (or newer), Gradle 8.14, and the Android SDK platform 35 and build-tools 35.0.0. Set `ANDROID_HOME` or `ANDROID_SDK_ROOT`, then:

```sh
bash tools/build-android.sh
```

The results are `dist/PocketLift-unsigned.apk` for the phone and `dist/PocketLift-Watch-unsigned.apk` for the watch.

To sign it, also set `KEYSTORE` and `KEYSTORE_PASS`. The results are `dist/PocketLift.apk` and `dist/PocketLift-Watch.apk`. Sign both with the same key, or Android will not let them talk. Always sign updates with the same key and never commit it.

If that key is lost, set `APP_ID` (such as `app.pocketlift.next`) and `APP_LABEL` to build a copy that installs beside the existing app. Move the data with Settings → Copy and Restore.

**Moving from the old app:** see [docs/MIGRATION.md](docs/MIGRATION.md).

## Verify

```sh
python3 -m unittest discover -s tests -p 'test_*.py' -v
python3 -m pip install playwright
python3 -m playwright install chromium
python3 tests/smoke_web.py
python3 tests/coach_web.py build/snapshot.json   # create build/ first
python3 tests/travel_web.py
python3 tests/goals_web.py
python3 tests/watch_web.py
python3 tests/ease_web.py
bash tools/test-android-logic.sh build/snapshot.json
```

The original V6 app, reconstructed byte-for-byte from its APK, is preserved at commit `d219ed2`.

Workout backups, real workout history, credentials and signing keys must never be committed. The current repository is public. Original APKs remain in the owner's saved files, rather than being checked into Git.

## Known limitations

- Browser and Android on-device stores are independent; use backup/restore to move records.
- The widget, floating panel, dialogs and file picker compile and their shared rules are tested, but they have not been run on a phone or emulator.
- Exercise demonstrations are illustrations, not verified coaching videos.
