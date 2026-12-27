package app.pocketlift.motion;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The web app owns the workout log. This holds its latest snapshot plus a durable queue of sets logged outside it.
 * Queued events are removed only after the web app has saved them.
 */
final class Store {
    private Store() {}

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("pocketlift-native", Context.MODE_PRIVATE);
    }

    static synchronized JSONObject snapshot(Context context) {
        try {
            String raw = prefs(context).getString("snapshot", null);
            return raw == null ? null : new JSONObject(raw);
        } catch (JSONException error) {
            return null;
        }
    }

    static synchronized JSONArray events(Context context) {
        try {
            return new JSONArray(prefs(context).getString("events", "[]"));
        } catch (JSONException error) {
            return new JSONArray();
        }
    }

    static void push(Context context, String json) {
        synchronized (Store.class) {
            try {
                JSONObject snap = new JSONObject(json);
                JSONArray waiting = events(context);
                for (int i = 0; i < waiting.length(); i++) Plan.apply(snap, waiting.getJSONObject(i));
                prefs(context).edit().putString("snapshot", snap.toString()).commit();
            } catch (JSONException error) {
                return;
            }
        }
        changed(context, false);
    }

    static void add(Context context, JSONObject event) {
        synchronized (Store.class) {
            JSONObject snap = snapshot(context);
            if (snap == null) return;
            try {
                long id = prefs(context).getLong("id", 0) + 1;
                Plan.apply(snap, event);
                event.put("id", id);
                prefs(context).edit().putLong("id", id).putString("snapshot", snap.toString())
                    .putString("events", events(context).put(event).toString()).commit();
            } catch (JSONException error) {
                return;
            }
        }
        changed(context, true);
    }

    static synchronized void ack(Context context, long upTo) {
        JSONArray kept = new JSONArray();
        JSONArray all = events(context);
        for (int i = 0; i < all.length(); i++) {
            JSONObject event = all.optJSONObject(i);
            if (event != null && event.optLong("id") > upTo) kept.put(event);
        }
        prefs(context).edit().putString("events", kept.toString()).commit();
    }

    static boolean floatOn(Context context) { return prefs(context).getBoolean("float", false); }
    static void setFloat(Context context, boolean on) { prefs(context).edit().putBoolean("float", on).commit(); }
    static String widgetDay(Context context) { return prefs(context).getString("widgetDay", null); }
    static void setWidgetDay(Context context, String day) { prefs(context).edit().putString("widgetDay", day).commit(); }

    private static void changed(Context context, final boolean tellApp) {
        final Context app = context.getApplicationContext();
        MAIN.post(new Runnable() {
            @Override public void run() {
                JSONObject snap = snapshot(app);
                RestAlarm.follow(app, snap == null ? 0 : snap.optLong("restUntil"));
                WorkoutWidget.refresh(app);
                OverlayService.refresh();
                if (tellApp) MainActivity.sync();
            }
        });
    }
}
