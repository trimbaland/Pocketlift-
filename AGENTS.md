# PocketLift repository instructions

- Keep the core tracker local-first and lightweight. No network calls, accounts, analytics, or external AI by default.
- Preserve the original storage key/schema and Android package + WebView origin unless a migration is designed and tested.
- Web source is in `web/`; edit it and use `tools/bundle.py` for Android. Do not edit generated output.
- `web/hotel/` is a separate timer-based companion plan; do not overwrite the main tracker with it.
- Do not commit personal backup JSON, real workout data, private credentials, signing keys, or APK build output.
- Run regression tests after changes. The exact-recovery hash is a baseline assertion: if intentionally changing source, update the hash only with a documented migration and new behavioural tests.
- Test phone layouts, working weight sharing, sets/reps, history, backup restore, offline behaviour and Android upgrade compatibility before claiming a release is ready.
- Do not claim hardware or browser tests unless actually run.
