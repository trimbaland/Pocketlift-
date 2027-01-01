package app.pocketlift.motion;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * How the phone and watch agree on a workout. The phone sends its snapshot with the last event number it holds from each
 * watch. The watch resends everything newer until then, so sets survive being out of range. Plain Java for JVM tests.
 */
final class WatchSync {
    private WatchSync() {}

    static final String STATE = "/state", EVENTS = "/events", BODY = "body";

    /** Phone side: the events not taken yet, in order. Marks them as seen. */
    static List<JSONObject> fresh(JSONObject seen, String src, JSONArray list) throws JSONException {
        List<JSONObject> out = new ArrayList<>();
        long last = seen.optLong(src);
        for (int i = 0; i < list.length(); i++) {
            JSONObject event = list.getJSONObject(i);
            long seq = event.getLong("seq");
            if (seq <= last) continue;
            last = seq;
            out.add(event);
        }
        // Recorded even when empty: it also tells the phone that a watch is in use.
        seen.put(src, last);
        return out;
    }

    /** Watch side: what the phone does not have yet. */
    static JSONArray waiting(JSONArray pending, JSONObject seen, String src) {
        long last = seen == null ? 0 : seen.optLong(src);
        JSONArray out = new JSONArray();
        for (int i = 0; i < pending.length(); i++) {
            JSONObject event = pending.optJSONObject(i);
            if (event != null && event.optLong("seq") > last) out.put(event);
        }
        return out;
    }

    /** Watch side: the phone's snapshot with the waiting events on top. */
    static JSONObject view(JSONObject snap, JSONArray waiting) throws JSONException {
        JSONObject out = new JSONObject(snap.toString());
        for (int i = 0; i < waiting.length(); i++) Plan.apply(out, waiting.getJSONObject(i));
        return out;
    }
}
