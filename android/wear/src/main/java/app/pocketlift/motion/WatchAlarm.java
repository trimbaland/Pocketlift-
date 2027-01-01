package app.pocketlift.motion;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.VibratorManager;
import org.json.JSONObject;

/** Buzzes the wrist when rest ends, also with the screen off. */
public class WatchAlarm extends BroadcastReceiver {
    private static long scheduled;

    static void follow(Context context, JSONObject view) {
        long until = view != null && view.optBoolean("running") ? view.optLong("restUntil") : 0;
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent intent = PendingIntent.getBroadcast(context, 1, new Intent(context, WatchAlarm.class),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (until > System.currentTimeMillis()) {
            if (until == scheduled) return;
            scheduled = until;
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, intent);
        } else {
            scheduled = 0;
            alarms.cancel(intent);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        JSONObject view = WatchStore.view(context);
        if (view == null || !view.optBoolean("running") || view.optLong("restUntil") == 0) return;
        // Alarm usage: Android drops ordinary vibration from an app that is not on screen.
        context.getSystemService(VibratorManager.class).getDefaultVibrator().vibrate(
            VibrationEffect.createWaveform(new long[] {0, 300, 120, 300, 120, 300}, -1),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
        Ongoing.show(context, view);
        if (WatchStore.screen != null) WatchStore.screen.run();
    }
}
