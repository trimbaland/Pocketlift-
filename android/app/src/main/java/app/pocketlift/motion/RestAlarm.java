package app.pocketlift.motion;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import app.pocketlift.R;

/** Buzzes when rest ends, including with the phone locked or the app in the background. */
public class RestAlarm extends BroadcastReceiver {
    private static final String CHANNEL = "rest";
    private static final int NOTE = 2;
    private static final long[] BUZZ = {0, 250, 120, 250};
    private static long scheduled;

    static void channel(Context context) {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Rest finished", NotificationManager.IMPORTANCE_HIGH);
        channel.setVibrationPattern(BUZZ);
        channel.setSound(null, null);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private static PendingIntent intent(Context context) {
        return PendingIntent.getBroadcast(context, 5, new Intent(context, RestAlarm.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Follows the snapshot: sets, moves or cancels the one alarm. */
    static void follow(Context context, long until) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (until > System.currentTimeMillis()) {
            if (until == scheduled) return;
            scheduled = until;
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, intent(context));
        } else if (until == 0) {
            scheduled = 0;
            alarms.cancel(intent(context));
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        scheduled = 0;
        org.json.JSONObject snap = Store.snapshot(context);
        // The open app gives its own signal. A workout that was finished or skipped needs none.
        if (MainActivity.visible || snap == null || !snap.optBoolean("running") || snap.optLong("restUntil") == 0) return;
        NotificationManager notes = context.getSystemService(NotificationManager.class);
        if (!OverlayService.showing() && notes.areNotificationsEnabled()) {
            channel(context);
            PendingIntent open = PendingIntent.getActivity(context, 6, new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
            notes.notify(NOTE, new Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notify)
                .setContentTitle("Rest over").setContentText("Time for your next set").setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(open).setAutoCancel(true).setTimeoutAfter(60000)
                // The watch app gives its own buzz, so do not mirror this one to it.
                .setLocalOnly(Store.watches(context).length() > 0).build());
        } else {
            Vibrator vibrator = context.getSystemService(Vibrator.class);
            // Alarm usage: Android drops ordinary vibration from an app that is not on screen.
            if (vibrator != null) vibrator.vibrate(VibrationEffect.createWaveform(BUZZ, -1),
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        }
        OverlayService.refresh();
    }
}
