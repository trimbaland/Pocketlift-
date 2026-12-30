# PocketLift repository instructions

- Keep the core tracker local-first and lightweight. No network calls, accounts, analytics, or external AI by default.
- Preserve the original storage key/schema and Android package + WebView origin unless a migration is designed and tested.
- Web source is in `web/`; edit it and the Gradle build packs it into the phone APK. `tools/bundle.py` makes the single-file web copy. Do not edit generated output.
- The watch app is in `android/wear`; rules shared by phone and watch are in `android/shared` and stay free of Android UI. The phone's web app owns the workout log: the watch only sends events. Read `docs/WATCH.md` before changing either side, and release both APKs together with the same id, key and version.
- Travel mode (bands, guided timer) lives in `web/index.html` under `state.travel`. It must never change gym weights, history or the coach. The old standalone page is at commit de2b46c.
- Do not commit personal backup JSON, real workout data, private credentials, signing keys, or APK build output.
- Run regression tests after changes. The original V6 source is preserved at commit d219ed2; storage changes need a documented migration (docs/MIGRATION.md) and new behavioural tests.
- Test phone layouts, working weight sharing, sets/reps, history, backup restore, offline behaviour and Android upgrade compatibility before claiming a release is ready.
- Do not claim hardware or browser tests unless actually run.
