package app.pocketlift.motion;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Plays both ends of the phone and watch link, including going out of range, on a snapshot produced by the web app. */
public class WatchSyncTest {
    static JSONObject phone, seen;
    static JSONArray pending;
    static JSONObject heard;
    static long seq;

    static void eq(Object expected, Object actual) { PlanTest.eq(expected, actual); }

    static JSONObject watch() throws Exception { return WatchSync.view(heard, pending); }

    static void onWatch(JSONObject event) throws Exception {
        JSONObject view = watch();
        if (!event.has("sid")) event.put("sid", view.optString("sid"));
        Plan.apply(view, event);
        pending.put(event.put("seq", ++seq));
    }

    /** Everything goes through text, as it does over the air. */
    static int toPhone() throws Exception {
        List<JSONObject> fresh = WatchSync.fresh(seen, "w1", new JSONArray(pending.toString()));
        for (JSONObject event : fresh) Plan.apply(phone, event);
        return fresh.size();
    }

    static void toWatch() throws Exception {
        heard = new JSONObject(phone.toString());
        pending = WatchSync.waiting(pending, new JSONObject(seen.toString()), "w1");
    }

    static JSONObject set(String day, int item, long now) throws Exception {
        JSONObject target = Plan.items(watch(), day).getJSONObject(item);
        return Plan.set(day, target, Plan.openSet(target), 8, 20, now);
    }

    static int done(JSONObject snap, String day, int item) throws Exception { return Plan.done(Plan.items(snap, day).getJSONObject(item)); }

    static void reset(String raw) throws Exception {
        phone = new JSONObject(raw);
        seen = new JSONObject();
        pending = new JSONArray();
        seq = 0;
        toPhone();
        toWatch();
    }

    public static void main(String[] args) throws Exception {
        String raw = new String(Files.readAllBytes(Paths.get(args[0])), "UTF-8");
        if (raw.getBytes("UTF-8").length > 60000) throw new AssertionError("Too close to the 100 KB limit for one message");

        // Started on the phone, logged on the watch, seen on both.
        reset(raw);
        Plan.apply(phone, Plan.start("A", "p1", 1000));
        toWatch();
        eq("p1", watch().getString("sid"));
        onWatch(set("A", 0, 2000));
        eq(1, done(watch(), "A", 0));
        eq(92000L, watch().getLong("restUntil"));
        eq(1, toPhone());
        eq(1, done(phone, "A", 0));
        eq(92000L, phone.getLong("restUntil"));
        // The same delivery twice must not count twice.
        eq(0, toPhone());
        toWatch();
        eq(0, pending.length());
        eq(1, done(watch(), "A", 0));

        // Skip rest on the watch, then a set on the phone while the watch's next one is still on its way.
        onWatch(Plan.restEvent(0));
        toPhone();
        eq(0L, phone.getLong("restUntil"));
        toWatch();
        onWatch(set("A", 0, 100000));
        Plan.apply(phone, Plan.set("A", Plan.items(phone, "A").getJSONObject(1), 0, 9, 20, 100500));
        toWatch();
        eq(1, pending.length());
        eq(2, done(watch(), "A", 0));
        eq(1, done(watch(), "A", 1));
        toPhone();
        toWatch();
        eq(2, done(phone, "A", 0));
        eq(1, done(phone, "A", 1));
        onWatch(Plan.undo("A", Plan.items(watch(), "A").getJSONObject(0), 1, 101000));
        toPhone();
        eq(1, done(phone, "A", 0));

        // Finish on the watch: both move on to the next letter.
        onWatch(Plan.finish("A", 200000));
        eq(false, watch().getBoolean("running"));
        eq("B", watch().getString("active"));
        eq(0, done(watch(), "A", 0));
        toPhone();
        eq(false, phone.getBoolean("running"));
        toWatch();
        eq("B", watch().getString("active"));

        // Two whole workouts with the phone at home, then everything arrives at once.
        reset(raw);
        for (String day : new String[] {"A", "B"}) {
            onWatch(Plan.start(day, "w" + day, 1000));
            JSONArray items = Plan.items(watch(), day);
            for (int at = Plan.firstOpen(items); at >= 0; at = Plan.firstOpen(items = Plan.items(watch(), day))) onWatch(set(day, at, 3000));
            onWatch(Plan.finish(day, 9000));
        }
        eq("C", watch().getString("active"));
        toPhone();
        eq(false, phone.getBoolean("running"));
        eq("C", phone.getString("active"));

        // Finished on the phone while the watch was away: a late set cannot reopen it, or leak into the next workout.
        reset(raw);
        Plan.apply(phone, Plan.start("A", "p2", 1000));
        toWatch();
        onWatch(set("A", 0, 2000));
        Plan.apply(phone, Plan.finish("A", 3000));
        toPhone();
        eq(false, phone.getBoolean("running"));
        Plan.apply(phone, Plan.start("B", "p3", 4000));
        onWatch(set("A", 0, 4500));
        toPhone();
        eq("B", phone.getString("active"));
        eq(0, done(phone, "A", 0));
        toWatch();
        eq("p3", watch().getString("sid"));

        // Starting and finishing with nothing logged keeps the same letter.
        reset(raw);
        onWatch(Plan.start("B", "w9", 1000));
        onWatch(Plan.finish("B", 2000));
        eq("B", watch().getString("active"));
        System.out.println("PASS: phone and watch agree in range, out of range, and after repeats.");
    }
}
