package app.pocketlift.motion;

import java.nio.file.Files;
import java.nio.file.Paths;
import org.json.JSONArray;
import org.json.JSONObject;

/** Runs the shared widget and panel rules on a snapshot produced by the web app. */
public class PlanTest {
    static void eq(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("expected " + expected + ", got " + actual);
    }

    static JSONObject log(JSONObject snap, String day, int item, long now) throws Exception {
        JSONObject target = Plan.items(snap, day).getJSONObject(item);
        int set = Plan.openSet(target);
        JSONObject event = Plan.set(day, target, set, Plan.targetReps(target, set), Plan.startWeight(target), now);
        Plan.apply(snap, event);
        return event;
    }

    public static void main(String[] args) throws Exception {
        String raw = new String(Files.readAllBytes(Paths.get(args[0])), "UTF-8");
        JSONObject snap = new JSONObject(raw);
        eq("A", Plan.day(snap, null));
        eq("C", Plan.day(snap, "C"));
        eq("D", Plan.shift("A", -1));
        eq("A", Plan.shift("D", 1));

        // Hip thrust earned more weight, so the panel starts at the new target.
        JSONObject hip = Plan.items(snap, "A").getJSONObject(0);
        eq("up", hip.getString("status"));
        eq(65.0, Plan.startWeight(hip));
        eq(false, Plan.change(hip).isEmpty());
        JSONObject event = log(snap, "A", 0, 1000);
        eq("", Plan.change(hip));
        eq(91000L, event.getLong("restUntil"));
        eq(true, snap.getBoolean("running"));
        eq("A", Plan.day(snap, "C"));
        eq(1, Plan.done(hip));
        eq(65.0, Plan.startWeight(hip));
        eq(0, Plan.next(Plan.items(snap, "A"), 0));
        for (int i = 0; i < 3; i++) log(snap, "A", 0, 1000);
        eq(-1, Plan.openSet(hip));
        eq(1, Plan.next(Plan.items(snap, "A"), 0));
        Plan.apply(snap, Plan.undo("A", hip, 3, 2000));
        eq(3, Plan.openSet(hip));
        eq(0L, snap.getLong("restUntil"));

        // Finish everything: no rest after the very last set and nowhere left to go.
        JSONArray items = Plan.items(snap, "A");
        JSONObject last = null;
        for (int at = Plan.firstOpen(items); at >= 0; at = Plan.firstOpen(items)) last = log(snap, "A", at, 5000);
        eq(0L, last.getLong("restUntil"));
        eq(-1, Plan.next(items, 0));

        // Supersets alternate: press (no rest), pulldown (rest), press...
        snap = new JSONObject(raw);
        items = Plan.items(snap, "B");
        eq(0L, log(snap, "B", 0, 1000).getLong("restUntil"));
        eq(1, Plan.next(items, 0));
        eq(91000L, log(snap, "B", 1, 1000).getLong("restUntil"));
        eq(0, Plan.next(items, 1));

        // What the watch announces before a set is what then happens, for every set of every workout.
        snap = new JSONObject(raw);
        for (char day : Plan.DAYS.toCharArray()) {
            JSONObject own = new JSONObject(raw).put("active", String.valueOf(day));
            JSONArray all = Plan.items(own, String.valueOf(day));
            for (int at = 0; at >= 0; ) {
                int pair = all.getJSONObject(at).getInt("pair"), partner = Plan.partner(all, at);
                int[] after = Plan.after(all, at);
                long until = log(own, String.valueOf(day), at, 1000).getLong("restUntil");
                eq(until == 0 ? 0 : (int) ((until - 1000) / 1000), after[1]);
                eq(Plan.next(all, at), after[0]);
                eq(pair, pair < 0 ? -1 : partner < 0 ? pair : partner);
                // No rest only ever means "switch to the partner" or "workout done".
                if (after[1] == 0 && after[0] >= 0) eq(pair, after[0]);
                at = after[0];
            }
            eq(-1, Plan.firstOpen(all));
        }
        items = Plan.items(snap, "B");
        log(snap, "B", 0, 1000);
        log(snap, "B", 1, 1000);

        // An event for another day cannot leak into a running workout.
        Plan.apply(snap, Plan.set("A", Plan.items(snap, "A").getJSONObject(0), 0, 5, 50, 1000));
        eq(0, Plan.done(Plan.items(snap, "A").getJSONObject(0)));
        eq("4×6–10", Plan.plan(Plan.items(snap, "A").getJSONObject(0)));
        for (char day : Plan.DAYS.toCharArray()) {
            JSONArray all = Plan.items(snap, String.valueOf(day));
            for (int i = 0; i < all.length(); i++) {
                String plan = Plan.plan(all.getJSONObject(i));
                if (!plan.matches("\\d×\\d+(–\\d+)?")) throw new AssertionError("does not fit the thin widget: " + plan);
            }
        }
        eq("62.5", Plan.kg(62.5));
        eq("60", Plan.kg(60));
        System.out.println("PASS: widget and floating panel rules on a real web snapshot.");
    }
}
