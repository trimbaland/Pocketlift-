package app.pocketlift.motion;

import com.google.android.gms.wearable.DataEvent;
import com.google.android.gms.wearable.DataEventBuffer;
import com.google.android.gms.wearable.WearableListenerService;

/** Receives the workout from the phone, also while the watch app is closed. */
public class PhoneListener extends WearableListenerService {
    @Override
    public void onDataChanged(DataEventBuffer events) {
        for (DataEvent event : events) {
            if (event.getType() == DataEvent.TYPE_CHANGED) WatchStore.receive(this, event.getDataItem());
        }
    }
}
