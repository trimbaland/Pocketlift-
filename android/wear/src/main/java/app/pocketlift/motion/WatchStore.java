package app.pocketlift.motion;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.google.android.gms.wearable.DataItem;
import com.google.android.gms.wearable.DataMapItem;
import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.Wearable;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The phone's last snapshot plus everything logged here that the phone has not confirmed. Both survive a restart. */
final class WatchStore {
    private WatchStore() {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The open screen, if any. */
    static Runnable screen;

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("pocketlift-watch", Context.MODE_PRIVATE);
    }

    private static JSONArray pending(Context context) throws JSONException {
        return new JSONArray(prefs(context).getString("pending", "[]"));
    }

    /** A new id for each install, so the phone never mistakes a fresh watch for one it has already heard from. */
    private static String src(Context context) {
        String src = prefs(context).getString("src", null);
        if (src == null) {
            src = UUID.randomUUID().toString().substring(0, 8);
            prefs(context).edit().putString("src", src).commit();
        }
        return src;
    }

    /** What to show: the phone's workout with sets logged here on top. Null until the phone has sent one. */
    static synchronized JSONObject view(Context context) {
        try {
            String raw = prefs(context).getString("snap", null);
            return raw == null ? null : WatchSync.view(new JSONObject(raw), pending(context));
        } catch (JSONException error) {
            return null;
        }
    }

    static synchronized int waiting(Context context) {
        try {
            return pending(context).length();
        } catch (JSONException error) {
            return 0;
        }
    }

    static void add(Context context, JSONObject event) {
        synchronized (WatchStore.class) {
            JSONObject view = view(context);
            if (view == null) return;
            try {
                if (!event.has("sid")) event.put("sid", view.optString("sid"));
                Plan.apply(view, event); // Also fills in when the rest ends.
                long seq = prefs(context).getLong("seq", 0) + 1;
                JSONArray pending = pending(context).put(event.put("seq", seq));
                prefs(context).edit().putLong("seq", seq).putString("pending", pending.toString()).commit();
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        }
        send(context);
        changed(context);
    }

    static void receive(Context context, DataItem item) {
        if (!WatchSync.STATE.equals(item.getUri().getPath())) return;
        String raw = DataMapItem.fromDataItem(item).getDataMap().getString(WatchSync.BODY, "{}");
        boolean started;
        synchronized (WatchStore.class) {
            try {
                JSONObject body = new JSONObject(raw), before = view(context);
                started = before != null && !before.optBoolean("running") && body.getJSONObject("snap").optBoolean("running");
                prefs(context).edit().putString("snap", body.getJSONObject("snap").toString())
                    .putString("pending", WatchSync.waiting(pending(context), body.optJSONObject("seen"), src(context)).toString()).commit();
            } catch (JSONException error) {
                Log.w("PocketLift", "Unreadable phone data", error);
                return;
            }
        }
        changed(context);
        // Normally the phone has opened the app by now. If it could not, ask for the screen from here.
        if (started) MAIN.postDelayed(() -> {
            if (screen == null) Ongoing.call(context.getApplicationContext(), view(context));
        }, 2500);
    }

    /** Offers the phone everything it has not confirmed. Play services delivers it when the phone is in range. */
    static void send(Context context) {
        try {
            JSONObject body;
            synchronized (WatchStore.class) {
                body = new JSONObject().put("src", src(context)).put("list", pending(context));
            }
            PutDataMapRequest request = PutDataMapRequest.create(WatchSync.EVENTS);
            request.getDataMap().putString(WatchSync.BODY, body.toString());
            Wearable.getDataClient(context).putDataItem(request.asPutDataRequest().setUrgent());
        } catch (JSONException | RuntimeException error) {
            Log.w("PocketLift", "Phone not updated", error);
        }
    }

    /** Reads whatever the phone sent before this app was installed or while it was off. */
    static void refresh(Context context) {
        Context app = context.getApplicationContext();
        try {
            Wearable.getDataClient(app).getDataItems().addOnSuccessListener(items -> {
                for (DataItem item : items) receive(app, item);
                items.release();
            });
        } catch (RuntimeException error) {
            Log.w("PocketLift", "Phone not read", error);
        }
        send(app);
    }

    private static void changed(Context context) {
        Context app = context.getApplicationContext();
        MAIN.post(() -> {
            JSONObject view = view(app);
            try {
                WatchAlarm.follow(app, view);
                Ongoing.show(app, view);
            } catch (RuntimeException error) {
                // A refused alarm or notification must not take the workout down.
                Log.w("PocketLift", "No alert", error);
            }
            if (screen != null) screen.run();
        });
    }
}
