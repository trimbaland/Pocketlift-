# Watch app

## Install on a Galaxy Watch

A watch cannot open an APK file, so an installer app on the phone sends it over Wi-Fi. Update the phone app first, then:

1. On the phone, install **Wear Installer 2** from Google Play and download `PocketLift-Watch.apk`.
2. On the watch, open Settings > About watch > Software information and tap **Software version** until it says developer mode is on.
3. In Settings > Developer options, turn on **ADB debugging** and then **Wireless debugging**. Phone and watch must be on the same Wi-Fi.
4. In Wear Installer 2, enter the IP address the watch shows. Choose **Pair with watch**. On the watch, tap **Pair new device**, then type its code and pairing port into the phone.
5. Enter the other port, shown on the main Wireless debugging screen, after the IP address.
6. Choose **Custom APK**, pick `PocketLift-Watch.apk` and install it.
7. Turn both debugging switches off again to save battery.
8. Open PocketLift on the phone, then once on the watch. Allow notifications there.

If the watch app closes at once or says it is the phone file, the wrong APK was installed: phone and watch files share one id. Choose **Custom APK** and the Watch file, whose version must be the same as the phone file's or newer.

Updates use the same steps and keep the data.

## Logging a workout

- Each exercise opens on its moving picture, with the weight and reps below it. Tap the picture to enlarge it, or the weight and reps to change them. The bezel changes the reps.
- Unpaired exercises stay on screen, with a rest after each set, until all their sets are done.
- Paired exercises alternate, as on the phone. Before a pair starts, the watch shows both pictures and the order. The line above the exercise name says what follows the set: "Then switch" (amber, no rest) or "Then rest" (teal). After the first half an amber "Switch now, no rest" screen shows the partner for six seconds. After the second half the rest countdown shows both pictures again.
- Before a new exercise or pair, the rest screen and the pair screen say what to set up, from the phone's `kit` text. One-sided lifts say "a side".
- Starting here takes the day's target weights. "Keep old weights" and "Skip this one today" on the phone apply here too.
- The start screen says how many weights change. Starting then lists what to load first. Before the first set of an exercise whose weight changed, "Change weight" stays up until Done is tapped. These come from the phone's `change`, `was` and `plates` text, so they are as fresh as the last time the phone app was open.

## Battery

- A moving picture plays twice when its exercise comes up, then stays still. Tap it to play it again.
- The rest screen redraws once a second and nothing else repeats. The workout is parsed only when it changes.
- News from the phone that changes nothing on the watch causes no write, redraw or notification.
- Without a running workout, or after ten minutes without a set or a tap, the app hands the always-on screen back to the watch face.
- Turn wireless debugging off after installing. It is not part of the app, but it needs Wi-Fi, which costs the watch a lot of power.

On the phone, the rest timer updates once a second and only while the app is in sight. Between sets the screen stays on for five minutes, turns down after 30 seconds without a touch, and comes back when it is touched or the rest ends. It may go off as soon as sets arrive from the watch. A burst of changes reaches the watch as one message, without the texts only the phone shows.

## How the two sides agree

- The phone's web app owns the log. Its snapshot (all four workouts, targets and sets done) goes to the watch as one data item, `/state`.
- The watch never edits the snapshot. It queues events (start, set, undo, rest, feel, finish), shows them on top of the snapshot at once, and offers the queue as `/events`.
- Every watch install has its own id and numbers its events. The phone saves the last number with the events, in one write, and returns it in `/state`. The watch drops only what is confirmed, so a set is never lost or counted twice.
- Each event names its session. A set that arrives after the workout was finished on the phone joins that record. One from a different workout gets its own record. The same letter started on both sides while apart becomes one workout.
- With the phone out of range the watch works from its last snapshot. New coach targets appear once the phone app has been opened again.

The link is Google Play services' Data Layer between paired devices. Neither app has internet permission. Both need the same application id and signing key.

## Not covered by automated tests

The Bluetooth link itself, the wrist buzz and the always-on screen need a real watch. The app has been opened and used by hand on an emulated Wear OS 5 watch.
