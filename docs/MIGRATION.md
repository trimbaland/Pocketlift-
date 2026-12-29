# Moving from PocketLift Legacy to the new app

The signing key for the old app (`app.pocketlift.legacy`) was not recovered, so Android will not accept any update to it. The new version therefore uses a new package ID, `app.pocketlift`, and installs beside the old app. The old app and its data are not touched.

1. Old app: Settings → Copy backup.
2. New app: Settings → Restore → paste → Restore.
3. Check your weights and history before removing the old app.

The backup format, storage key (`pocketlift-data-v1`), schema (`pocketlift-1`) and WebView origin are unchanged. Added fields are all optional: `draft.rest`, `body` (weigh-ins), `bodyGoal`, `theme`, `plan` (goal muscles, workouts a week, added sets), `guess` (exercises whose working weight is only a suggestion), `plan.short` (one set fewer per exercise), `plates` (plate sizes owned), `short` on a finished session, and `rir` and `pain` on a logged set. `rir` is the fewest reps left: 0, 1 (meaning 1–2) or 3 (3 or more). `plan.v` is 2 since the workouts were rebalanced in 4.5: older plans keep chosen goals but drop added sets, which the new workouts include. Exercises that left the workouts (kickback, raise finisher and, since 4.6, Bulgarian split squat) keep their definitions and pictures, so old sessions still show them. Restoring a backup without `body` keeps the weigh-ins already on the phone, and one without `plan` keeps the goals. Data the app cannot read is kept under `pocketlift-damaged-v1` instead of being overwritten.

The web app remains the only owner of the workout log. The widget and floating panel read a snapshot of it and queue sets. The web app records each queued set, saves, and only then removes it from the queue.

Text starting `{"pocketlift":"add"` pasted into Restore adds instead of replacing. It may hold `weights`, `suggest` (weights marked as suggestions until changed or logged), `body` and `bodyGoal`, and only fills what is missing. History, the active workout and existing values stay as they are.
