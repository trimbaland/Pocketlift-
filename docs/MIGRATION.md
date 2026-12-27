# Moving from PocketLift Legacy to the new app

The signing key for the old app (`app.pocketlift.legacy`) was not recovered, so Android will not accept any update to it. The new version therefore uses a new package ID, `app.pocketlift`, and installs beside the old app. The old app and its data are not touched.

1. Old app: Settings → Copy backup.
2. New app: Settings → Restore → paste → Restore.
3. Check your weights and history before removing the old app.

The backup format, storage key (`pocketlift-data-v1`), schema (`pocketlift-1`) and WebView origin are unchanged. Added fields are all optional: `draft.rest`, `body` (weigh-ins), `bodyGoal` and `theme`. Restoring a backup without `body` keeps the weigh-ins already on the phone. Data the app cannot read is kept under `pocketlift-damaged-v1` instead of being overwritten.

The web app remains the only owner of the workout log. The widget and floating panel read a snapshot of it and queue sets. The web app records each queued set, saves, and only then removes it from the queue.
