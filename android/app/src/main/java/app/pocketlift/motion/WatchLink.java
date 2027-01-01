package app.pocketlift.motion;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.wear.remote.interactions.RemoteActivityHelper;
import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.Wearable;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Sends the workout to the watch through Google Play services. Without a watch, or without Play services, it does nothing. */
final class WatchLink {
    private WatchLink() {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable waiting;

    /** One message for a burst of changes, such as several taps on a weight. */
    static void send(Context context) {
        final Context app = context.getApplicationContext();
        MAIN.post(() -> {
            if (waiting != null) MAIN.removeCallbacks(waiting);
            waiting = () -> put(app);
            MAIN.postDelayed(waiting, 300);
        });
    }

    /** What only the phone shows. Leaving it out keeps the radio on for less time. */
    private static JSONObject slim(JSONObject snap) {
        for (char day : Plan.DAYS.toCharArray()) {
            JSONArray items = Plan.items(snap, String.valueOf(day));
            for (int i = 0; i < items.length(); i++) for (String key : new String[] {"name", "title", "coach", "reps"}) items.optJSONObject(i).remove(key);
        }
        return snap;
    }

    /** Play services keeps the latest copy and delivers it when the watch is in range. Unchanged data is not sent again. */
    private static void put(Context context) {
        JSONObject snap = Store.snapshot(context);
        if (snap == null) return;
        try {
            PutDataMapRequest request = PutDataMapRequest.create(WatchSync.STATE);
            request.getDataMap().putString(WatchSync.BODY,
                new JSONObject().put("snap", slim(snap)).put("seen", Store.watches(context)).toString());
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest().setUrgent());
        } catch (JSONException | RuntimeException error) {
            Log.w("PocketLift", "Watch not updated", error);
        }
    }

    /** Brings the watch app up when a workout starts on the phone. */
    static void open(Context context) {
        if (Store.watches(context).length() == 0) return;
        try {
            new RemoteActivityHelper(context, Runnable::run).startRemoteActivity(new Intent(Intent.ACTION_VIEW)
                .addCategory(Intent.CATEGORY_BROWSABLE).setData(Uri.parse("pocketlift://workout")), null);
        } catch (RuntimeException error) {
            Log.w("PocketLift", "Watch app not opened", error);
        }
    }
}
