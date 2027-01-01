package app.pocketlift.motion;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import androidx.wear.remote.interactions.RemoteActivityHelper;
import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.Wearable;
import org.json.JSONException;
import org.json.JSONObject;

/** Sends the workout to the watch through Google Play services. Without a watch, or without Play services, it does nothing. */
final class WatchLink {
    private WatchLink() {}

    /** Play services keeps the latest copy and delivers it when the watch is in range. Unchanged data is not sent again. */
    static void send(Context context) {
        JSONObject snap = Store.snapshot(context);
        if (snap == null) return;
        try {
            PutDataMapRequest request = PutDataMapRequest.create(WatchSync.STATE);
            request.getDataMap().putString(WatchSync.BODY,
                new JSONObject().put("snap", snap).put("seen", Store.watches(context)).toString());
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
