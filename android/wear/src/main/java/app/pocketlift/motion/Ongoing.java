package app.pocketlift.motion;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import androidx.wear.ongoing.OngoingActivity;
import androidx.wear.ongoing.Status;
import app.pocketlift.wear.R;
import org.json.JSONArray;
import org.json.JSONObject;

/** Keeps a running workout one tap away on the watch face, with the rest countdown. */
final class Ongoing {
    private Ongoing() {}

    private static final String CHANNEL = "workout";
    /** What the notification says now. Posting it again would only wake the watch face. */
    private static String shown;

    /** Opens the workout screen, or shows an alert to tap when Android does not allow that. */
    static void call(Context context, JSONObject view) {
        NotificationManager notes = context.getSystemService(NotificationManager.class);
        if (view == null || !view.optBoolean("running") || !notes.areNotificationsEnabled()) return;
        notes.createNotificationChannel(new NotificationChannel("start", "Workout started on phone", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent open = PendingIntent.getActivity(context, 3, new Intent(context, WatchActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        notes.notify(2, new NotificationCompat.Builder(context, "start").setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Workout " + view.optString("active") + " started").setContentText("Tap to log from your watch")
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_WORKOUT).setContentIntent(open)
            .setFullScreenIntent(open, true).setAutoCancel(true).setTimeoutAfter(60000).build());
    }

    static void show(Context context, JSONObject view) {
        NotificationManager notes = context.getSystemService(NotificationManager.class);
        if (view == null || !view.optBoolean("running")) {
            notes.cancel(1);
            shown = null;
            return;
        }
        if (!notes.areNotificationsEnabled()) return;
        notes.createNotificationChannel(new NotificationChannel(CHANNEL, "Workout in progress", NotificationManager.IMPORTANCE_LOW));
        JSONArray items = Plan.items(view, view.optString("active"));
        int at = Plan.firstOpen(items);
        String next = at < 0 ? "Ready to finish" : items.optJSONObject(at).optString("short");
        long left = view.optLong("restUntil") - System.currentTimeMillis();
        String now = view.optString("sid") + next + (left > 0 ? view.optLong("restUntil") : 0);
        if (now.equals(shown)) return;
        shown = now;
        PendingIntent open = PendingIntent.getActivity(context, 2, new Intent(context, WatchActivity.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder note = new NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Workout " + view.optString("active")).setContentText(next).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT).setContentIntent(open);
        Status status = left > 0
            ? new Status.Builder().addTemplate("Rest #time#").addPart("time", new Status.TimerPart(SystemClock.elapsedRealtime() + left)).build()
            : new Status.Builder().addPart("next", new Status.TextPart(next)).build();
        new OngoingActivity.Builder(context, 1, note).setStaticIcon(R.drawable.ic_notify).setTouchIntent(open).setStatus(status)
            .build().apply(context);
        notes.notify(1, note.build());
    }
}
