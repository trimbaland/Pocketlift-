package app.pocketlift.motion;

import android.util.Log;
import com.google.android.gms.wearable.DataEvent;
import com.google.android.gms.wearable.DataEventBuffer;
import com.google.android.gms.wearable.DataMapItem;
import com.google.android.gms.wearable.WearableListenerService;
import org.json.JSONException;
import org.json.JSONObject;

/** Receives sets logged on the watch, also while the app is closed. */
public class WatchListener extends WearableListenerService {
    @Override
    public void onDataChanged(DataEventBuffer events) {
        for (DataEvent event : events) {
            if (event.getType() != DataEvent.TYPE_CHANGED || !WatchSync.EVENTS.equals(event.getDataItem().getUri().getPath())) continue;
            try {
                JSONObject body = new JSONObject(DataMapItem.fromDataItem(event.getDataItem()).getDataMap().getString(WatchSync.BODY, "{}"));
                Store.fromWatch(this, body.getString("src"), body.getJSONArray("list"));
            } catch (JSONException error) {
                Log.w("PocketLift", "Unreadable watch data", error);
            }
        }
    }
}
