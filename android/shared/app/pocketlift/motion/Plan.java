package app.pocketlift.motion;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Workout rules shared by the widget, floating panel and watch. No Android UI here, so it runs in plain JVM tests. */
final class Plan {
    private Plan() {}

    static final String DAYS = "ABCD";

    static String day(JSONObject snap, String picked) {
        String active = snap.optString("active", "A");
        if (snap.optBoolean("running") || picked == null || workout(snap, picked) == null) return active;
        return picked;
    }

    static String shift(String day, int by) {
        return String.valueOf(DAYS.charAt((DAYS.indexOf(day) + by + DAYS.length()) % DAYS.length()));
    }

    static JSONObject workout(JSONObject snap, String day) {
        JSONObject all = snap.optJSONObject("workouts");
        return all == null ? null : all.optJSONObject(day);
    }

    static JSONArray items(JSONObject snap, String day) {
        JSONObject workout = workout(snap, day);
        JSONArray items = workout == null ? null : workout.optJSONArray("items");
        return items == null ? new JSONArray() : items;
    }

    static int done(JSONObject item) {
        JSONArray sets = item.optJSONArray("done");
        int count = 0;
        for (int i = 0; sets != null && i < sets.length(); i++) if (!sets.isNull(i)) count++;
        return count;
    }

    /** First unlogged set, or -1 when the exercise is complete. */
    static int openSet(JSONObject item) {
        JSONArray sets = item.optJSONArray("done");
        for (int i = 0; sets != null && i < sets.length(); i++) if (sets.isNull(i)) return i;
        return -1;
    }

    static int firstOpen(JSONArray items) {
        for (int i = 0; i < items.length(); i++) if (openSet(items.optJSONObject(i)) >= 0) return i;
        return -1;
    }

    /** Where to go after logging a set on exercise i: its superset partner, itself, then the next open one. */
    static int next(JSONArray items, int i) {
        int pair = items.optJSONObject(i).optInt("pair", -1);
        if (pair >= 0 && pair < items.length()) {
            JSONObject partner = items.optJSONObject(pair);
            JSONObject self = items.optJSONObject(i);
            if (openSet(partner) >= 0 && (openSet(self) < 0 || done(partner) <= done(self))) return pair;
        }
        for (int step = 0; step < items.length(); step++) {
            int at = (i + step) % items.length();
            if (openSet(items.optJSONObject(at)) >= 0) return at;
        }
        return -1;
    }

    /** Seconds to rest once a set of exercise i is in. The first half of a superset has no rest. */
    static int rest(JSONArray items, int i) {
        if (firstOpen(items) < 0) return 0;
        JSONObject item = items.optJSONObject(i);
        int own = item.optInt("rest");
        int pair = item.optInt("pair", -1);
        if (own > 0 || pair < 0 || pair >= items.length()) return own;
        JSONObject partner = items.optJSONObject(pair);
        return openSet(partner) >= 0 ? 0 : partner.optInt("rest");
    }

    /** The exercise this one alternates with, while both have sets left. Otherwise -1. */
    static int partner(JSONArray items, int i) {
        int pair = items.optJSONObject(i).optInt("pair", -1);
        return pair >= 0 && pair < items.length() && openSet(items.optJSONObject(i)) >= 0 && openSet(items.optJSONObject(pair)) >= 0 ? pair : -1;
    }

    /** What follows the next set of exercise i, before it is logged: {exercise or -1, seconds of rest}. */
    static int[] after(JSONArray items, int i) {
        int set = openSet(items.optJSONObject(i));
        if (set < 0) return new int[] {next(items, i), 0};
        JSONArray sets = items.optJSONObject(i).optJSONArray("done");
        try {
            sets.put(set, true);
            int[] out = {next(items, i), rest(items, i)};
            sets.put(set, JSONObject.NULL);
            return out;
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    /** What to add or take off before the first set of this exercise, or "" when the weight is the same as last time. */
    static String change(JSONObject item) { return done(item) > 0 ? "" : item.optString("change"); }

    static int changes(JSONArray items) {
        int count = 0;
        for (int i = 0; i < items.length(); i++) if (!change(items.optJSONObject(i)).isEmpty()) count++;
        return count;
    }

    /** What to do, such as 4×6–10. */
    static String plan(JSONObject item) {
        return item.optInt("sets") + "×" + item.optString("reps").replaceAll("\\s*/.*", "");
    }

    static double startWeight(JSONObject item) {
        if ("up".equals(item.optString("status")) || "deload".equals(item.optString("status"))) return item.optDouble("target", 0);
        return item.isNull("weight") ? 0 : item.optDouble("weight", 0);
    }

    static int targetReps(JSONObject item, int set) {
        JSONArray targets = item.optJSONArray("targets");
        return targets == null ? 8 : targets.optInt(Math.max(0, Math.min(set, targets.length() - 1)), 8);
    }

    static JSONObject set(String day, JSONObject item, int set, int reps, double weight, long now) throws JSONException {
        return new JSONObject().put("type", "set").put("workout", day).put("key", item.getString("key"))
            .put("set", set).put("reps", reps).put("weight", weight > 0 ? (Object) weight : JSONObject.NULL).put("time", now);
    }

    static JSONObject undo(String day, JSONObject item, int set, long now) throws JSONException {
        return new JSONObject().put("type", "undo").put("workout", day).put("key", item.getString("key"))
            .put("set", set).put("time", now);
    }

    static JSONObject restEvent(long until) throws JSONException {
        return new JSONObject().put("type", "rest").put("restUntil", until);
    }

    static JSONObject start(String day, String sid, long now) throws JSONException {
        return new JSONObject().put("type", "start").put("workout", day).put("sid", sid).put("time", now);
    }

    static JSONObject finish(String day, long now) throws JSONException {
        return new JSONObject().put("type", "finish").put("workout", day).put("time", now);
    }

    /** How hard the last set was: "0", "1" or "3" reps left, or "pain". */
    static JSONObject feel(String day, JSONObject item, int set, String answer, long now) throws JSONException {
        return new JSONObject().put("type", "feel").put("workout", day).put("key", item.getString("key"))
            .put("set", set).put("answer", answer).put("time", now);
    }

    /** False for an event from a workout other than the one the snapshot shows, such as one logged on a watch out of range. */
    private static boolean current(JSONObject snap, JSONObject event) {
        String sid = event.optString("sid", "");
        if (snap.optBoolean("running")) {
            if (!sid.isEmpty() && sid.equals(snap.optString("sid"))) return true;
            return event.has("workout") ? event.optString("workout").equals(snap.optString("active")) && !finished(snap, sid) : sid.isEmpty();
        }
        return !finished(snap, sid);
    }

    private static boolean finished(JSONObject snap, String sid) { return !sid.isEmpty() && sid.equals(snap.optString("last")); }

    private static void begin(JSONObject snap, JSONObject event) throws JSONException {
        if (snap.optBoolean("running")) return;
        String sid = event.optString("sid", "");
        snap.put("active", event.getString("workout")).put("running", true)
            .put("sid", sid.isEmpty() ? Long.toString(event.getLong("time"), 36) : sid);
    }

    /** Applies an event to the snapshot so the widget and panel are right before the app has recorded it. */
    static void apply(JSONObject snap, JSONObject event) throws JSONException {
        String type = event.getString("type");
        if (!current(snap, event)) return;
        if ("rest".equals(type)) {
            snap.put("restUntil", event.optLong("restUntil"));
            return;
        }
        String day = event.getString("workout");
        if ("feel".equals(type)) return;
        JSONArray items = items(snap, day);
        if ("start".equals(type)) {
            begin(snap, event);
            return;
        }
        if ("finish".equals(type)) {
            if (!snap.optBoolean("running")) return;
            boolean any = false;
            for (int i = 0; i < items.length(); i++) {
                any |= done(items.getJSONObject(i)) > 0;
                JSONArray sets = items.getJSONObject(i).getJSONArray("done");
                for (int j = 0; j < sets.length(); j++) sets.put(j, JSONObject.NULL);
            }
            // A workout with nothing logged is discarded, so its letter stays up next.
            snap.put("last", snap.optString("sid")).put("sid", "").put("running", false).put("restUntil", 0)
                .put("active", any ? shift(day, 1) : day);
            return;
        }
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            if (!item.getString("key").equals(event.getString("key"))) continue;
            JSONArray sets = item.getJSONArray("done");
            int set = event.getInt("set");
            if (set < 0 || set >= sets.length()) return;
            if ("undo".equals(type)) {
                sets.put(set, JSONObject.NULL);
                snap.put("restUntil", 0);
                return;
            }
            item.put("change", ""); // The new weight is on now.
            sets.put(set, new JSONObject().put("reps", event.getInt("reps")).put("weight", event.opt("weight")));
            begin(snap, event);
            if (!event.isNull("weight")) {
                item.put("weight", event.getDouble("weight"));
                // The target was accepted or replaced, so later sets start from what was really lifted.
                if ("up".equals(item.optString("status")) || "deload".equals(item.optString("status"))) item.put("status", "new");
            }
            if (!event.has("restUntil")) {
                int seconds = rest(items, i);
                event.put("restUntil", seconds > 0 ? event.getLong("time") + seconds * 1000L : 0);
            }
            snap.put("restUntil", event.getLong("restUntil"));
            return;
        }
    }

    static String kg(double value) {
        double rounded = Math.round(value * 100) / 100.0;
        return rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
    }
}
