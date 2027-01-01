package app.pocketlift.motion;

import android.Manifest;
import android.app.NotificationManager;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowMetrics;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.wear.ambient.AmbientLifecycleObserver;
import androidx.wear.ambient.AmbientLifecycleObserverKt;
import java.io.IOException;
import java.util.Date;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The workout on the wrist: one screen per moment (set, rest, finish), laid out on a 200-unit circle so it fits every watch size. */
public class WatchActivity extends ComponentActivity {
    private static final int TEAL = 0xFF3AD6B4, PANEL = 0xFF1D333E, MUTED = 0xFF9DB5C0, INK = 0xFF06171C, AMBER = 0xFFFFB84D;
    /** How long "Switch now" stays up between the two halves of a pair. */
    private static final long SWITCH = 6000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private float unit;
    private boolean ambient, list, sure;
    /** The weight and reps screen is open; the picture fills the screen. */
    private boolean adjust, large;
    /** The first set of a pair was just logged: go straight to its partner. The time is when that message goes away, 0 until it is shown. */
    private boolean switching;
    private long switchEnd;
    /** The last pair whose introduction was seen, by its first exercise. */
    private int introduced = -1;
    /** Exercises whose new weight was confirmed in this workout, and the list shown before the start. */
    private final java.util.Set<Integer> loaded = new java.util.HashSet<>();
    private boolean before, listed;
    /** True on the screens where the bezel changes the reps. */
    private boolean logging;
    private String day, sid;
    private int index, shownSet = -1, reps = -1;
    private double weight = -1;
    private int[] counts;
    /** The last set logged here, for undo and for "how many more could you do?". */
    private int lastItem = -1, lastSet = -1;
    private boolean ask;
    private long ringFor, ringTotal;
    private TextView clock, repsView;
    private Ring ring;
    private float turned;

    /** Without a workout, or with one that has been left alone, the always-on screen belongs to the watch face. */
    private static final long LEFT_ALONE = 10 * 60 * 1000;
    private long touched;
    /** What is on the screen now, so news from the phone that changes nothing here does not redraw it. */
    private String drawn;
    /** When the rest shown ends. */
    private long restEnd;

    private final AmbientLifecycleObserver.AmbientLifecycleCallback dimmed = new AmbientLifecycleObserver.AmbientLifecycleCallback() {
        @Override public void onEnterAmbient(AmbientLifecycleObserver.AmbientDetails details) { ambient = true; if (!leave()) render(); }
        @Override public void onExitAmbient() { ambient = false; render(); }
        @Override public void onUpdateAmbient() { if (!leave()) render(); }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        CrashNote.watch(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setFocusableInTouchMode(true);
        setContentView(root);
        WindowMetrics window = getWindowManager().getCurrentWindowMetrics();
        unit = Math.min(window.getBounds().width(), window.getBounds().height()) / 200f;
        try {
            getLifecycle().addObserver(AmbientLifecycleObserverKt.AmbientLifecycleObserver(this, dimmed));
        } catch (RuntimeException | LinkageError error) {
            // The always-on screen is a bonus. Without it the workout still runs.
            Log.w("PocketLift", "No always-on screen", error);
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        Ongoing.show(this, WatchStore.view(this));
    }

    @Override
    protected void onStart() {
        super.onStart();
        touched = SystemClock.elapsedRealtime();
        WatchStore.screen = this::changed;
        getSystemService(NotificationManager.class).cancel(2);
        WatchStore.refresh(this);
        render();
    }

    @Override
    protected void onStop() {
        WatchStore.screen = null;
        still();
        handler.removeCallbacksAndMessages(null);
        super.onStop();
    }

    private boolean leave() {
        JSONObject view = WatchStore.view(this);
        boolean resting = view != null && view.optLong("restUntil") > System.currentTimeMillis();
        if (view != null && view.optBoolean("running") && (resting || SystemClock.elapsedRealtime() - touched < LEFT_ALONE)) return false;
        return moveTaskToBack(true);
    }

    private static String state(JSONObject view) {
        return view == null ? "" : (view.optLong("restUntil") > System.currentTimeMillis()) + view.toString();
    }

    private void changed() {
        if (state(WatchStore.view(this)).equals(drawn)) return;
        touched = SystemClock.elapsedRealtime();
        render();
    }

    // ---- state

    /** Follows the workout, whichever device the last set was logged on. */
    private void follow(JSONObject view, JSONArray items) {
        int[] now = new int[items.length()];
        for (int i = 0; i < now.length; i++) now[i] = Plan.done(items.optJSONObject(i));
        String active = view.optString("active"), session = view.optString("sid");
        if (counts == null || counts.length != now.length || !active.equals(day) || !session.equals(sid)) {
            select(Math.max(0, Plan.firstOpen(items)));
            lastItem = -1;
            ask = false;
            list = false;
            sure = false;
            introduced = -1;
            loaded.clear();
            if (listed) loaded.add(0); // Just shown in the list before the start.
            listed = false;
            before = false;
        } else {
            for (int i = 0; i < now.length; i++) {
                if (now[i] == counts[i]) continue;
                int next = now[i] < counts[i] ? i : Plan.next(items, i);
                select(next < 0 ? i : next);
                switching = now[i] > counts[i] && next >= 0 && next == items.optJSONObject(i).optInt("pair", -1)
                    && view.optLong("restUntil") <= System.currentTimeMillis();
                list = false;
                sure = false;
                break;
            }
        }
        // Skipped on the phone: move on to what is left.
        if (Plan.openSet(items.optJSONObject(index)) < 0 && Plan.firstOpen(items) >= 0) select(Plan.next(items, index));
        day = active;
        sid = session;
        counts = now;
    }

    private void select(int to) {
        index = to;
        switching = false;
        switchEnd = 0;
        adjust = false;
        large = false;
        shownSet = -1;
        reps = -1;
        weight = -1;
        play = true;
    }

    private void send(JSONObject event) {
        drawn = null; // A tap here always redraws, also when it changes nothing in the workout.
        WatchStore.add(this, event);
    }

    private interface Build { JSONObject event() throws JSONException; }

    private void act(Build build) {
        try {
            send(build.event());
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    // ---- screens

    private void render() {
        if (root == null) return;
        pictured = false;
        drawn = state(WatchStore.view(this));
        draw();
        if (!pictured) still();
    }

    private void draw() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(switched);
        clock = null;
        repsView = null;
        logging = false;
        ring = null;
        root.removeAllViews();
        String crash = CrashNote.read(this);
        if (crash != null) {
            wrap("PocketLift closed by itself. Please send Claude a photo of this.", 100, 36, 130, 44, 11).setTextColor(Color.WHITE);
            TextView why = wrap(crash, 100, 100, 176, 84, 9);
            why.setMaxLines(9);
            button("Continue", null, 100, 164, 100, 34, 14, TEAL, INK, () -> { CrashNote.clear(this); render(); });
            return;
        }
        JSONObject view = WatchStore.view(this);
        if (view == null) {
            text("PocketLift", 100, 62, 160, 22, 17, Color.WHITE, true);
            wrap("Open PocketLift on your phone once to send your workouts here.", 100, 108, 150, 62, 13);
            return;
        }
        if (!view.optBoolean("running")) {
            counts = null;
            if (ambient) dim("Workout " + shownDay(view), "", "");
            else if (before) changes(view);
            else idle(view);
            return;
        }
        JSONArray items = Plan.items(view, view.optString("active"));
        follow(view, items);
        JSONObject item = items.optJSONObject(index);
        if (item == null) return;
        long until = view.optLong("restUntil");
        boolean resting = until > System.currentTimeMillis();
        int set = Plan.openSet(item);
        if (set != shownSet) {
            shownSet = set;
            play = true;
            reps = Plan.targetReps(item, Math.max(0, set));
            weight = Plan.startWeight(item);
        }
        if (ambient) {
            dim(item.optString("short"), set < 0 ? "Done" : "Set " + (set + 1) + " of " + item.optInt("sets") + "\n" + goal(item, set),
                resting ? "Rest until " + DateFormat.getTimeFormat(this).format(new Date(until)) : switching ? "Switch now, no rest" : "");
            // The rest can end while the screen is dimmed.
            restEnd = until;
            if (resting) handler.postDelayed(tick, until - System.currentTimeMillis() + 50);
            return;
        }
        if (list) exercises(items);
        else if (large) enlarged(item);
        else if (ask && lastItem >= 0) effort(items.optJSONObject(lastItem));
        else if (resting) rest(items, item, set, until);
        else if (Plan.firstOpen(items) < 0) finish(items);
        else if (set < 0) exercises(items);
        else if (switching) switchNow(item, set);
        else if (toLoad(items) >= 0) load(items.optJSONObject(toLoad(items)), toLoad(items));
        else if (fresh(items) && introduced != first(items)) pair(items);
        else {
            logging = true;
            if (adjust) adjust(item, set);
            else current(items, item, set);
        }
        restEnd = until;
        if (resting) tick.run();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long left = restEnd - System.currentTimeMillis();
            if (left <= 0) {
                render();
                return;
            }
            if (clock != null) clock.setText(time(left));
            if (ring != null) ring.set(ringTotal > 0 ? left / (float) ringTotal : 0);
            // Once a second, just after the number changes.
            if (!ambient) handler.postDelayed(this, (left - 1) % 1000 + 20);
        }
    };

    /** The exercise coming up, or its partner, when its weight has to change first. Otherwise -1. */
    private int toLoad(JSONArray items) {
        if (!Plan.change(items.optJSONObject(index)).isEmpty() && !loaded.contains(index)) return index;
        int partner = fresh(items) ? Plan.partner(items, index) : -1;
        return partner >= 0 && !Plan.change(items.optJSONObject(partner)).isEmpty() && !loaded.contains(partner) ? partner : -1;
    }

    private static String fromTo(JSONObject item) {
        return Plan.kg(item.optDouble("was", 0)) + " → " + Plan.kg(Plan.startWeight(item)) + " " + item.optString("unit", "kg");
    }

    /** One thing to do: change the weight. It waits for a tap, so it cannot be missed. */
    private void load(JSONObject item, int at) {
        text("Change weight", 100, 24, 120, 18, 14, AMBER, true);
        place(thumb(item, 14), 100, 58, 44, 44);
        text(item.optString("short"), 100, 92, 168, 18, 14, Color.WHITE, true);
        text(Plan.change(item), 100, 113, 186, 20, 15, AMBER, true);
        text(fromTo(item), 100, 130, 180, 15, 12, Color.WHITE, false);
        text(item.optString("plates"), 100, 145, 170, 15, 12, MUTED, false);
        button("Done", "Weight changed", 100, 173, 90, 32, 15, TEAL, INK, () -> { loaded.add(at); render(); });
    }

    /** Before the start: what to put on the bar and dumbbells, and what is different from last time. */
    private void changes(JSONObject view) {
        final String shown = shownDay(view);
        JSONArray items = Plan.items(view, shown);
        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(18), px(22), px(18), px(40));
        TextView title = label("Load first", 15, AMBER, true);
        title.setGravity(Gravity.CENTER);
        column.addView(title, new LinearLayout.LayoutParams(-1, px(24)));
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            String change = Plan.change(item), plates = item.optString("plates");
            if (change.isEmpty() && plates.isEmpty()) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.CENTER);
            row.setBackground(fill(PANEL, 16));
            String now = Plan.kg(Plan.startWeight(item)) + " " + item.optString("unit", "kg");
            String[] line = {item.optString("short"), change, change.isEmpty() ? now : fromTo(item), plates};
            int tall = 10;
            for (int j = 0; j < 4; j++) {
                if (line[j].isEmpty()) continue;
                TextView part = label(line[j], j < 2 ? 13 : 11.5f, j == 1 ? AMBER : j == 3 ? MUTED : Color.WHITE, j < 2);
                part.setGravity(Gravity.CENTER);
                row.addView(part, new LinearLayout.LayoutParams(-1, px(j < 2 ? 17 : 15)));
                tall += j < 2 ? 17 : 15;
            }
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, px(tall));
            place.bottomMargin = px(6);
            column.addView(row, place);
        }
        TextView go = label("Start", 16, INK, true);
        go.setGravity(Gravity.CENTER);
        go.setBackground(fill(TEAL, 20));
        go.setOnClickListener(v -> { listed = !Plan.change(items.optJSONObject(0)).isEmpty(); start(shown); });
        column.addView(go, new LinearLayout.LayoutParams(-1, px(40)));
        TextView back = label("Back", 13, MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> { before = false; render(); });
        column.addView(back, new LinearLayout.LayoutParams(-1, px(36)));
        scroll.addView(column);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
    }

    private void start(String shown) {
        picked = null;
        before = false;
        long now = System.currentTimeMillis();
        act(() -> Plan.start(shown, "w" + Long.toString(now, 36), now));
    }

    private final Runnable switched = () -> { switching = false; render(); };

    private int first(JSONArray items) { return Math.min(index, items.optJSONObject(index).optInt("pair", -1)); }

    /** True when the exercise shown starts a pair that has no sets yet. */
    private boolean fresh(JSONArray items) {
        int partner = Plan.partner(items, index);
        return partner >= 0 && Plan.done(items.optJSONObject(index)) == 0 && Plan.done(items.optJSONObject(partner)) == 0;
    }

    private static String time(long left) {
        long seconds = (left + 999) / 1000;
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    private static String goal(JSONObject item, int set) {
        double kilos = Plan.startWeight(item);
        return (kilos > 0 ? Plan.kg(kilos) + " kg × " : "") + Plan.targetReps(item, set) + (kilos > 0 ? "" : " reps");
    }

    private String picked;

    private String shownDay(JSONObject view) { return Plan.day(view, picked); }

    private void idle(JSONObject view) {
        final String shown = shownDay(view);
        JSONObject first = Plan.items(view, shown).optJSONObject(0);
        if (first != null) picture(first.optString("key"));
        text("Workout " + shown, 100, 117, 130, 22, 18, Color.WHITE, true);
        int changes = Plan.changes(Plan.items(view, shown));
        String line = changes == 1 ? "1 weight changes ›" : changes > 0 ? changes + " weights change ›" : "Plates to load ›";
        text(line, 100, 136, 150, 18, 13, changes > 0 ? AMBER : MUTED, changes > 0).setOnClickListener(v -> { before = true; render(); });
        button("‹", "Previous workout", 24, 84, 36, 44, 24, PANEL, Color.WHITE, () -> { picked = Plan.shift(shown, -1); render(); });
        button("›", "Next workout", 176, 84, 36, 44, 24, PANEL, Color.WHITE, () -> { picked = Plan.shift(shown, 1); render(); });
        button("Start", null, 100, 166, 104, 36, 17, TEAL, INK, () -> {
            if (changes == 0) start(shown);
            else { before = true; render(); }
        });
        if (WatchStore.waiting(this) > 0) text("Will sync to phone", 100, 191, 80, 11, 8, MUTED, false);
    }

    /** The exercise to do now: its moving picture, the goal, and one tap when the set is done. */
    private void current(JSONArray items, final JSONObject item, final int set) {
        picture(item.optString("key")).setOnClickListener(v -> { large = true; play = true; render(); });
        if (Plan.partner(items, index) >= 0) {
            // Says before the set what comes after it: the partner at once, or the rest.
            int[] after = Plan.after(items, index);
            boolean swap = after[1] == 0 && after[0] >= 0;
            text(swap ? "Then switch: " + items.optJSONObject(after[0]).optString("short") : "Then rest " + time(after[1] * 1000L),
                100, 93, 172, 18, 12, swap ? AMBER : TEAL, true).setBackground(fill(0xCC000000, 9));
        }
        text(item.optString("short") + " ›", 100, 113, 150, 20, 16, Color.WHITE, true).setOnClickListener(v -> { list = true; render(); });
        String side = item.optString("side").isEmpty() ? "" : " a side";
        button(amount() + side, "Change weight or reps", 100, 137, side.isEmpty() ? 122 : 142, 26, 14, PANEL, Color.WHITE, () -> { adjust = true; render(); });
        button("Log set " + (set + 1) + " of " + item.optInt("sets"), null, 100, 171, 116, 34, 14, TEAL, INK, () -> log(item, set));
    }

    private String amount() { return (weight > 0 ? Plan.kg(weight) + " kg × " : "") + reps + (weight > 0 ? "" : " reps"); }

    private void enlarged(JSONObject item) {
        ImageView view = image(item.optString("key"));
        view.setContentDescription("Close picture");
        view.setOnClickListener(v -> { large = false; render(); });
        place(view, 100, 100, 200, 200);
    }

    private void adjust(final JSONObject item, final int set) {
        text("‹ " + item.optString("short"), 100, 28, 118, 24, 15, Color.WHITE, true).setOnClickListener(v -> { adjust = false; render(); });
        final double step = item.optDouble("step", 2.5);
        stepper(weight > 0 ? Plan.kg(weight) : "–", item.optString("unit", "kg"), 68, "weight",
            () -> { weight = Math.max(0, Math.round((weight - step) * 100) / 100.0); render(); },
            () -> { weight = Math.min(1000, Math.round((weight + step) * 100) / 100.0); render(); });
        repsView = stepper(String.valueOf(reps), "reps", 115, "reps", () -> turn(-1), () -> turn(1));
        button("Log set " + (set + 1) + " of " + item.optInt("sets"), null, 100, 164, 116, 38, 14, TEAL, INK, () -> log(item, set));
    }

    private void log(final JSONObject item, final int set) {
        final long now = System.currentTimeMillis();
        lastItem = index;
        lastSet = set;
        ask = Plan.done(item) + 1 >= item.optInt("sets");
        act(() -> Plan.set(day, item, set, reps, weight, now));
    }

    // ---- pictures

    private String movingKey;
    private Drawable moving;
    /** The next picture drawn should move; a picture is on the screen. */
    private boolean play, pictured;

    private void still() {
        if (moving instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) moving).stop();
    }

    /**
     * The movement the phone shows. An endless loop would keep the processor and screen busy for the whole set, so it plays
     * twice when the exercise comes up, and again when the picture is tapped. In between it is an ordinary still.
     */
    private ImageView image(String key) {
        if (!key.equals(movingKey)) {
            still();
            movingKey = key;
            play = true;
            try {
                moving = ImageDecoder.decodeDrawable(ImageDecoder.createSource(getAssets(), "motion-" + key + ".webp"));
            } catch (IOException | RuntimeException error) {
                int still = getResources().getIdentifier("ex_" + key, "drawable", getPackageName());
                moving = still == 0 ? null : getDrawable(still);
            }
        }
        ImageView view = new ImageView(this);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setImageDrawable(moving);
        pictured = true;
        if (play && moving instanceof AnimatedImageDrawable) {
            AnimatedImageDrawable loop = (AnimatedImageDrawable) moving;
            loop.stop();
            loop.setRepeatCount(1);
            loop.start();
        }
        play = false;
        return view;
    }

    /** The top of the screen, fading into the black where the words are. */
    private View picture(String key) {
        ImageView view = image(key);
        view.setContentDescription("Exercise picture");
        // Every lit pixel costs power on this screen, and the gym walls are nearly white.
        view.setColorFilter(0xFFC4C4C4, PorterDuff.Mode.MULTIPLY);
        view.setForeground(new LayerDrawable(new Drawable[] {
            new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {Color.BLACK, Color.BLACK, 0, 0, 0, 0, 0}),
            new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[] {Color.BLACK, 0, 0, 0, 0, 0, 0, 0, Color.BLACK}),
        }));
        place(view, 100, 66, 146, 136);
        return view;
    }

    private void turn(int by) {
        reps = Math.max(0, Math.min(100, reps + by));
        if (repsView != null) repsView.setText(String.valueOf(reps));
        else render();
    }

    /** The bezel or crown changes the reps. */
    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (!logging || event.getAction() != MotionEvent.ACTION_SCROLL || !event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            return super.onGenericMotionEvent(event);
        }
        turned -= event.getAxisValue(MotionEvent.AXIS_SCROLL);
        int whole = (int) turned;
        if (whole != 0) {
            turned -= whole;
            turn(whole);
            root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        return true;
    }

    /** Before the first set of a pair: both pictures and the order. */
    private void pair(JSONArray items) {
        final int first = first(items);
        JSONObject one = items.optJSONObject(index), two = items.optJSONObject(Plan.partner(items, index));
        text("Do these as a pair", 100, 25, 130, 18, 14, AMBER, true);
        both(one, two, 68, 60);
        text("1 " + one.optString("short"), 52, 108, 95, 15, 10.5f, Color.WHITE, true);
        text("2 " + two.optString("short"), 148, 108, 95, 15, 10.5f, Color.WHITE, true);
        String kit = one.optString("kit"), other = two.optString("kit");
        if (kit.isEmpty() || other.isEmpty()) wrap("One set of each, then rest.\nRepeat.", 100, 134, 164, 30, 12);
        else wrap("1 " + kit + "\n2 " + other, 100, 134, 184, 30, 11).setTextColor(Color.WHITE);
        button("Got it", null, 100, 171, 96, 34, 15, TEAL, INK, () -> { introduced = first; render(); });
    }

    private void both(JSONObject one, JSONObject two, float y, float size) {
        place(thumb(one, 14), 97 - size / 2 - 8, y, size, size);
        text("›", 100, y, 14, 24, 20, AMBER, true);
        place(thumb(two, 14), 103 + size / 2 + 8, y, size, size);
    }

    /** Between the two halves of a pair, where there is no rest. It goes away by itself. */
    private void switchNow(JSONObject item, int set) {
        long now = System.currentTimeMillis();
        if (switchEnd == 0) switchEnd = now + SWITCH;
        if (now >= switchEnd) {
            switched.run();
            return;
        }
        handler.postDelayed(switched, switchEnd - now);
        picture(item.optString("key")).setOnClickListener(v -> switched.run());
        text("Switch now, no rest", 100, 111, 164, 20, 15, AMBER, true);
        text(item.optString("short"), 100, 131, 160, 20, 17, Color.WHITE, true);
        button("Undo", "Undo last set", 66, 163, 58, 32, 13, PANEL, Color.WHITE, this::undo);
        button("Ready", null, 133, 163, 66, 32, 14, AMBER, INK, switched);
    }

    private void rest(JSONArray items, JSONObject item, int set, long until) {
        long left = until - System.currentTimeMillis();
        if (until != ringFor) {
            ringFor = until;
            ringTotal = Math.max(left, 1000);
        }
        ring = new Ring();
        root.addView(ring, new FrameLayout.LayoutParams(-1, -1));
        int partner = set < 0 ? -1 : Plan.partner(items, index);
        boolean swap = partner >= 0 && Plan.after(items, index)[1] == 0;
        text("Rest", 100, 16, 60, 14, 12, TEAL, true);
        if (swap) both(item, items.optJSONObject(partner), 41, 34);
        else place(thumb(item, 10), 100, 41, 36, 36);
        clock = text(time(left), 100, 78, 130, 44, 38, Color.WHITE, true);
        String kit = set < 0 || Plan.done(item) > 0 ? "" : item.optString("kit");
        if (!kit.isEmpty() && swap) kit = "1 " + kit + "\n2 " + items.optJSONObject(partner).optString("kit");
        // A weight to change matters most while there is time to do it. What to set up comes on the next screen.
        String change = set < 0 ? "" : Plan.change(item), other = swap && fresh(items) ? Plan.change(items.optJSONObject(partner)) : "";
        boolean heavy = !change.isEmpty() || !other.isEmpty();
        if (heavy) kit = change.isEmpty() || other.isEmpty() ? (swap ? change.isEmpty() ? "2 " : "1 " : "") + change + other : "1 " + change + "\n2 " + other;
        boolean two = !kit.isEmpty() && swap; // Two lines need the name a little higher to stay clear of the buttons.
        text(set < 0 ? "Last one done" : (swap && fresh(items) ? "Next pair: " : "Next: ") + item.optString("short"), 100, two ? 103.5f : 107, 160, 17, two ? 13 : 14, Color.WHITE, true);
        // Rest before something new is the time to set it up, so that takes the place of the plan.
        if (!kit.isEmpty()) wrap(kit, 100, two && kit.contains("\n") ? 121 : 122, 184, 24, heavy ? (kit.contains("\n") ? 10 : 13) : two ? 9.5f : 10.5f).setTextColor(heavy ? AMBER : Color.WHITE);
        else if (swap) text("then " + items.optJSONObject(partner).optString("short") + ", no rest", 100, 123, 166, 15, 12, AMBER, false);
        else if (set >= 0) text("Set " + (set + 1) + " of " + item.optInt("sets") + " · " + goal(item, set), 100, 123, 160, 15, 12, TEAL, false);
        button("+15 s", "Add 15 seconds of rest", 65, 148, 62, 32, 14, PANEL, Color.WHITE, () -> act(() -> Plan.restEvent(until + 15000)));
        button("Skip", "Skip rest", 135, 148, 62, 32, 14, TEAL, INK, () -> act(() -> Plan.restEvent(0)));
        if (lastItem >= 0) button("Undo", "Undo last set", 100, 176, 60, 24, 12, 0, MUTED, this::undo);
    }

    private void undo() {
        final JSONObject view = WatchStore.view(this);
        if (view == null || lastItem < 0) return;
        final int item = lastItem, set = lastSet;
        lastItem = -1;
        ask = false;
        switching = false;
        act(() -> Plan.undo(day, Plan.items(view, day).getJSONObject(item), set, System.currentTimeMillis()));
    }

    /** The coach plans the next session from this, exactly as it does on the phone. */
    private void effort(final JSONObject item) {
        clock = text("", 100, 17, 60, 16, 13, TEAL, true);
        wrap("How many more could you do?", 100, 44, 124, 36, 14).setTextColor(Color.WHITE);
        String[] label = {"None", "1–2", "3 or more", "It hurt"}, answer = {"0", "1", "3", "pain"};
        for (int i = 0; i < 4; i++) {
            final String value = answer[i];
            button(label[i], null, i % 2 == 0 ? 57 : 143, i < 2 ? 86 : 130, 80, 38, 14, PANEL, Color.WHITE, () -> {
                ask = false;
                act(() -> Plan.feel(day, item, lastSet, value, System.currentTimeMillis()));
            });
        }
        button("Undo", "Undo last set", 100, 169, 64, 28, 12, 0, MUTED, this::undo);
    }

    private void finish(JSONArray items) {
        int left = 0;
        for (int i = 0; i < items.length(); i++) left += items.optJSONObject(i).optInt("sets") - Plan.done(items.optJSONObject(i));
        text(left == 0 ? "All sets done" : left + (left == 1 ? " set left" : " sets left"), 100, 56, 150, 26, 19, Color.WHITE, true);
        button("Finish", "Finish workout", 100, 98, 120, 44, 18, TEAL, INK, () -> {
            list = false;
            sure = false;
            act(() -> Plan.finish(day, System.currentTimeMillis()));
        });
        final boolean all = left == 0;
        button(all ? "Exercises" : "Keep going", null, 100, 146, 100, 36, 14, PANEL, Color.WHITE, () -> {
            list = all;
            sure = false;
            render();
        });
    }

    private void exercises(JSONArray items) {
        if (sure) {
            finish(items);
            return;
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(px(20), px(34), px(20), px(48));
        for (int i = 0; i < items.length(); i++) {
            final int at = i;
            JSONObject item = items.optJSONObject(i);
            boolean open = Plan.openSet(item) >= 0;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(px(6), 0, px(12), 0);
            row.setBackground(fill(at == index ? 0xFF2B4A58 : PANEL, 20));
            row.addView(thumb(item, 14), new LinearLayout.LayoutParams(px(28), px(28)));
            TextView name = label(item.optString("short"), 14, Color.WHITE, true);
            name.setPadding(px(7), 0, px(4), 0);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(label(open ? Plan.done(item) + "/" + item.optInt("sets") : "✓", 13, open ? MUTED : TEAL, true));
            if (open) row.setOnClickListener(v -> { select(at); list = false; render(); });
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, px(38));
            boolean tied = item.optInt("pair", -1) == i + 1;
            place.bottomMargin = tied ? 0 : px(8);
            column.addView(row, place);
            if (tied) {
                TextView tie = label("pair: switch each set", 10, AMBER, true);
                tie.setGravity(Gravity.CENTER);
                column.addView(tie, new LinearLayout.LayoutParams(-1, px(15)));
            }
        }
        if (lastItem >= 0) {
            TextView undo = label("Undo last set", 14, Color.WHITE, true);
            undo.setGravity(Gravity.CENTER);
            undo.setBackground(fill(PANEL, 20));
            undo.setOnClickListener(v -> undo());
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, px(38));
            place.bottomMargin = px(5);
            column.addView(undo, place);
        }
        TextView end = label("Finish workout", 14, INK, true);
        end.setGravity(Gravity.CENTER);
        end.setBackground(fill(TEAL, 20));
        end.setOnClickListener(v -> { list = true; sure = true; render(); });
        column.addView(end, new LinearLayout.LayoutParams(-1, px(40)));
        scroll.addView(column);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        scroll.setFocusableInTouchMode(true);
        scroll.requestFocus();
    }

    private ImageView thumb(JSONObject item, float radius) {
        ImageView image = new ImageView(this);
        image.setImageResource(getResources().getIdentifier("ex_" + item.optString("key"), "drawable", getPackageName()));
        image.setClipToOutline(true);
        image.setBackground(fill(PANEL, radius));
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        return image;
    }

    /** Always-on screen: thin text on black, nothing that needs updating every second. */
    private void dim(String title, String body, String foot) {
        text(DateFormat.getTimeFormat(this).format(new Date()), 100, 40, 120, 26, 20, 0xFFBBBBBB, false);
        text(title, 100, 78, 160, 24, 17, 0xFFBBBBBB, false);
        wrap(body, 100, 112, 160, 42, 15);
        text(foot, 100, 152, 130, 20, 14, 0xFFBBBBBB, false);
    }

    // ---- small view helpers, in units of 1/200 of the screen

    private int px(float value) { return Math.round(value * unit); }

    private void place(View view, float x, float y, float w, float h) {
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(px(w), px(h));
        at.leftMargin = px(x - w / 2);
        at.topMargin = px(y - h / 2);
        root.addView(view, at);
    }

    private TextView label(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private TextView text(String value, float x, float y, float w, float h, float size, int color, boolean bold) {
        TextView view = label(value, size, color, bold);
        view.setGravity(Gravity.CENTER);
        place(view, x, y, w, h);
        return view;
    }

    private TextView wrap(String value, float x, float y, float w, float h, float size) {
        TextView view = text(value, x, y, w, h, size, MUTED, false);
        view.setSingleLine(false);
        view.setMaxLines(4);
        return view;
    }

    private GradientDrawable fill(int color, float radius) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(color);
        out.setCornerRadius(px(radius));
        return out;
    }

    private void button(String value, String description, float x, float y, float w, float h, float size, int color, int ink, Runnable click) {
        TextView view = text(value, x, y, w, h, size, ink, true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), fill(color, h / 2), fill(Color.WHITE, h / 2)));
        if (description != null) view.setContentDescription(description);
        view.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            click.run();
        });
    }

    private TextView stepper(String value, String unitName, float y, String what, Runnable down, Runnable up) {
        button("−", "Less " + what, 34, y, 42, 40, 24, PANEL, Color.WHITE, down);
        button("+", "More " + what, 166, y, 42, 40, 24, PANEL, Color.WHITE, up);
        TextView number = text(value, 100, y - 5, 86, 28, 26, Color.WHITE, true);
        text(unitName, 100, y + 14, 80, 13, 11, MUTED, false);
        return number;
    }

    /** Rest left, as an arc around the edge. */
    private final class Ring extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float part;

        Ring() {
            super(WatchActivity.this);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(px(6));
        }

        void set(float value) {
            part = Math.max(0, Math.min(1, value));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float edge = px(6);
            paint.setColor(PANEL);
            canvas.drawArc(edge, edge, getWidth() - edge, getHeight() - edge, 0, 360, false, paint);
            paint.setColor(TEAL);
            canvas.drawArc(edge, edge, getWidth() - edge, getHeight() - edge, -90, 360 * part, false, paint);
        }
    }
}
