package app.pocketlift.motion;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.pocketlift.R;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Floating workout panel: a draggable bubble that expands to log sets above any other app. */
public class OverlayService extends Service {
    private static final String STOP = "app.pocketlift.STOP", REST_OVER = "app.pocketlift.REST_OVER", CHANNEL = "workout";
    private static OverlayService live;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private WindowManager.LayoutParams params;
    private FrameLayout root;
    private TextView clock;
    private boolean expanded;
    private String day;
    private int index;
    private int reps = -1;
    private double weight = -1;
    private int undoIndex = -1, undoSet = -1;
    private long alarmFor, buzzedFor;

    static void start(Context context, String day, int index) {
        Intent intent = new Intent(context, OverlayService.class);
        if (day != null) intent.putExtra("day", day).putExtra("index", index);
        context.startForegroundService(intent);
    }

    static void stop(Context context) { if (live != null) context.stopService(new Intent(context, OverlayService.class)); }
    static boolean showing() { return live != null; }
    static void refresh() { if (live != null) live.render(); }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        live = this;
        windows = getSystemService(WindowManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Floating workout", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        // Before anything can stop the service, or Android treats the start as failed and kills the app.
        startForeground(1, notification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, notification());
        JSONObject snap = Store.snapshot(this);
        if (intent != null && STOP.equals(intent.getAction()) || snap == null || MainActivity.visible
            || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && REST_OVER.equals(intent.getAction())) {
            restOver(snap);
            if (root != null) return START_STICKY;
            intent = null;
        }
        String asked = intent == null ? null : intent.getStringExtra("day");
        day = Plan.day(snap, asked);
        JSONArray items = Plan.items(snap, day);
        if (asked != null && asked.equals(day)) {
            select(Math.max(0, Math.min(items.length() - 1, intent.getIntExtra("index", 0))));
            expanded = true;
        } else {
            select(Math.max(0, Plan.firstOpen(items)));
            if (asked != null) expanded = true;
        }
        if (root == null) addWindow();
        render();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        getSystemService(AlarmManager.class).cancel(alarm());
        if (root != null) windows.removeView(root);
        root = null;
        if (live == this) live = null;
        super.onDestroy();
    }

    private void addWindow() {
        params = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = dp(12);
        params.y = dp(140);
        root = new FrameLayout(this);
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || b - t != ob - ot) handler.post(new Runnable() {
                    @Override public void run() { move(params == null ? 0 : params.x, params == null ? 0 : params.y); }
                });
            }
        });
        windows.addView(root, params);
    }

    /** Keeps the panel fully on screen. */
    private void move(int x, int y) {
        if (root == null) return;
        DisplayMetrics screen = new DisplayMetrics();
        windows.getDefaultDisplay().getMetrics(screen);
        params.x = Math.max(0, Math.min(x, screen.widthPixels - root.getWidth()));
        params.y = Math.max(0, Math.min(y, screen.heightPixels - root.getHeight()));
        windows.updateViewLayout(root, params);
    }

    private void select(int to) {
        index = to;
        reps = -1;
        weight = -1;
    }

    // ---- drawing

    private void render() {
        if (root == null) return;
        JSONObject snap = Store.snapshot(this);
        if (snap == null) return;
        String now = Plan.day(snap, day);
        if (!now.equals(day)) {
            day = now;
            select(Math.max(0, Plan.firstOpen(Plan.items(snap, day))));
        }
        JSONArray items = Plan.items(snap, day);
        JSONObject item = items.optJSONObject(index);
        if (item == null) return;
        int set = Plan.openSet(item);
        if (reps < 0) reps = Plan.targetReps(item, Math.max(0, set));
        if (weight < 0) weight = Plan.startWeight(item);
        clock = null;
        root.removeAllViews();
        root.addView(expanded ? card(snap, items, item, set) : bubble(item));
        long until = snap.optLong("restUntil");
        if (until > System.currentTimeMillis() && until != alarmFor) {
            alarmFor = until;
            getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, until, alarm());
        } else if (until == 0 && alarmFor != 0) {
            alarmFor = 0;
            getSystemService(AlarmManager.class).cancel(alarm());
        }
        getSystemService(NotificationManager.class).notify(1, notification());
        handler.removeCallbacks(tick);
        tick.run();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            JSONObject snap = Store.snapshot(OverlayService.this);
            long until = snap == null ? 0 : snap.optLong("restUntil");
            long left = until - System.currentTimeMillis();
            if (left > 0) {
                long seconds = (left + 999) / 1000;
                if (clock != null) clock.setText(seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60);
                handler.postDelayed(this, 250);
            } else if (until > 0) {
                restOver(snap);
            }
        }
    };

    private void restOver(JSONObject snap) {
        long until = snap.optLong("restUntil");
        if (until == 0 || until == buzzedFor || until > System.currentTimeMillis() + 500) return;
        buzzedFor = until;
        if (System.currentTimeMillis() - until > 60000) {
            send(0);
            return;
        }
        Vibrator vibrator = getSystemService(Vibrator.class);
        if (vibrator != null) vibrator.vibrate(VibrationEffect.createWaveform(new long[] {0, 250, 120, 250}, -1));
        send(0);
    }

    private void send(long restUntil) {
        try {
            Store.add(this, Plan.restEvent(restUntil));
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    private View bubble(JSONObject item) {
        FrameLayout bubble = new FrameLayout(this);
        bubble.setLayoutParams(new FrameLayout.LayoutParams(dp(68), dp(68)));
        ImageView image = new ImageView(this);
        image.setImageBitmap(Icons.draw(this, item.optString("key"), dp(68), Plan.done(item), item.optInt("sets"), true, true));
        bubble.addView(image, new FrameLayout.LayoutParams(dp(68), dp(68)));
        JSONObject snap = Store.snapshot(this);
        if (snap != null && snap.optLong("restUntil") > System.currentTimeMillis()) {
            clock = text("", 18, Color.WHITE, true);
            clock.setGravity(Gravity.CENTER);
            GradientDrawable shade = new GradientDrawable();
            shade.setShape(GradientDrawable.OVAL);
            shade.setColor(0xCC0C1D28);
            clock.setBackground(shade);
            FrameLayout.LayoutParams fill = new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER);
            bubble.addView(clock, fill);
        }
        bubble.setContentDescription("Open workout panel");
        draggable(bubble, new View.OnClickListener() {
            @Override public void onClick(View v) { expanded = true; render(); }
        });
        return bubble;
    }

    private View card(final JSONObject snap, final JSONArray items, final JSONObject item, final int set) {
        LinearLayout card = column();
        card.setPadding(dp(12), dp(8), dp(12), dp(12));
        card.setBackground(shape(Icons.NAVY, 22));
        card.setLayoutParams(new FrameLayout.LayoutParams(Math.min(dp(312), getResources().getDisplayMetrics().widthPixels), -2));

        LinearLayout top = row();
        LinearLayout title = column();
        TextView name = text(item.optString("name"), 15, Color.WHITE, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        title.addView(name);
        title.addView(text(set < 0 ? "All " + item.optInt("sets") + " sets done" : "Set " + (set + 1) + " of " + item.optInt("sets")
            + " · target " + Plan.targetReps(item, set) + " reps", 12, 0xFF9DB5C0, false));
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        draggable(title, null);
        top.addView(button("–", "Shrink to bubble", 0, Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { expanded = false; render(); }
        }), new LinearLayout.LayoutParams(dp(44), dp(44)));
        top.addView(button("×", "Close panel", 0, Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { stopSelf(); }
        }), new LinearLayout.LayoutParams(dp(44), dp(44)));
        card.addView(top);

        LinearLayout icons = row();
        for (int i = 0; i < items.length(); i++) {
            final int at = i;
            JSONObject other = items.optJSONObject(i);
            ImageView image = new ImageView(this);
            image.setImageBitmap(Icons.draw(this, other.optString("key"), dp(44), Plan.done(other), other.optInt("sets"), i == index, false));
            image.setContentDescription(other.optString("name"));
            image.setPadding(dp(1), 0, dp(1), 0);
            image.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { select(at); render(); }
            });
            icons.addView(image, new LinearLayout.LayoutParams(0, dp(46), 1));
        }
        card.addView(icons, spaced(6));

        TextView coach = text(item.optString("title") + "\n" + item.optString("coach"), 12, 0xFFD5E4EA, false);
        card.addView(coach, spaced(8));

        if (snap.optLong("restUntil") > System.currentTimeMillis()) {
            LinearLayout rest = row();
            rest.addView(text("Rest", 14, Color.WHITE, true));
            clock = text("", 24, Icons.TEAL, true);
            clock.setGravity(Gravity.CENTER);
            rest.addView(clock, new LinearLayout.LayoutParams(0, -2, 1));
            rest.addView(button("Skip", "Skip rest", 0xFF234352, Color.WHITE, new View.OnClickListener() {
                @Override public void onClick(View v) { send(0); }
            }), new LinearLayout.LayoutParams(dp(76), dp(44)));
            card.addView(rest, spaced(8));
        }

        if (set >= 0) {
            final double step = item.optDouble("step", 2.5);
            LinearLayout pick = row();
            pick.addView(stepper(weight > 0 ? Plan.kg(weight) : "–", "kg", new Runnable() {
                @Override public void run() { weight = Math.max(0, Math.round((weight - step) * 100) / 100.0); render(); }
            }, new Runnable() {
                @Override public void run() { weight = Math.min(1000, Math.round((weight + step) * 100) / 100.0); render(); }
            }), new LinearLayout.LayoutParams(0, -2, 1));
            pick.addView(stepper(String.valueOf(reps), "reps", new Runnable() {
                @Override public void run() { reps = Math.max(0, reps - 1); render(); }
            }, new Runnable() {
                @Override public void run() { reps = Math.min(100, reps + 1); render(); }
            }), new LinearLayout.LayoutParams(0, -2, 1));
            card.addView(pick, spaced(8));
            card.addView(button("Log set " + (set + 1), null, Icons.TEAL, Icons.NAVY, new View.OnClickListener() {
                @Override public void onClick(View v) { log(items, item, set); }
            }), spacedHeight(8, 50));
        } else if (Plan.firstOpen(items) < 0) {
            card.addView(button("Workout done. Open to finish", null, Icons.TEAL, Icons.NAVY, openApp()), spacedHeight(8, 50));
        }

        LinearLayout bottom = row();
        if (undoIndex >= 0) bottom.addView(button("Undo last set", null, 0, 0xFF9DB5C0, new View.OnClickListener() {
            @Override public void onClick(View v) { undo(items); }
        }), new LinearLayout.LayoutParams(0, dp(44), 1));
        bottom.addView(button("Open app", null, 0, 0xFF9DB5C0, openApp()), new LinearLayout.LayoutParams(0, dp(44), 1));
        card.addView(bottom);
        return card;
    }

    private void log(JSONArray items, JSONObject item, int set) {
        try {
            JSONObject event = Plan.set(day, item, set, reps, weight, System.currentTimeMillis());
            undoIndex = index;
            undoSet = set;
            Store.add(this, event);
            JSONArray after = Plan.items(Store.snapshot(this), day);
            int next = Plan.next(after, index);
            select(next < 0 ? index : next);
            render();
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    private void undo(JSONArray items) {
        try {
            Store.add(this, Plan.undo(day, items.getJSONObject(undoIndex), undoSet, System.currentTimeMillis()));
            select(undoIndex);
            undoIndex = -1;
            render();
        } catch (JSONException error) {
            throw new IllegalStateException(error);
        }
    }

    private View.OnClickListener openApp() {
        return new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(OverlayService.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra("day", day).putExtra("index", index));
            }
        };
    }

    // ---- small view helpers

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private LinearLayout row() {
        LinearLayout view = new LinearLayout(this);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private LinearLayout.LayoutParams spaced(int top) { return spacedHeight(top, 0); }

    private LinearLayout.LayoutParams spacedHeight(int top, int height) {
        LinearLayout.LayoutParams out = new LinearLayout.LayoutParams(-1, height == 0 ? -2 : dp(height));
        out.topMargin = dp(top);
        return out;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable out = new GradientDrawable();
        out.setColor(color);
        out.setCornerRadius(dp(radius));
        return out;
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private TextView button(String label, String description, int fill, int color, View.OnClickListener click) {
        TextView view = text(label, label.length() == 1 ? 24 : 14, color, true);
        view.setGravity(Gravity.CENTER);
        if (fill != 0) view.setBackground(shape(fill, 14));
        if (description != null) view.setContentDescription(description);
        view.setOnClickListener(click);
        return view;
    }

    private View stepper(String value, String unit, final Runnable down, final Runnable up) {
        LinearLayout box = row();
        box.addView(button("−", "Less " + unit, 0xFF234352, Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { down.run(); }
        }), new LinearLayout.LayoutParams(dp(44), dp(48)));
        LinearLayout middle = column();
        TextView number = text(value, 18, Color.WHITE, true), label = text(unit, 11, 0xFF9DB5C0, false);
        number.setGravity(Gravity.CENTER);
        label.setGravity(Gravity.CENTER);
        middle.addView(number);
        middle.addView(label);
        box.addView(middle, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(dp(44), dp(48));
        right.rightMargin = dp(4);
        box.addView(button("+", "More " + unit, 0xFF234352, Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { up.run(); }
        }), right);
        return box;
    }

    private void draggable(View handle, final View.OnClickListener click) {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private int fromX, fromY;
            private boolean dragging;
            @Override public boolean onTouch(View v, MotionEvent event) {
                float dx = event.getRawX() - startX, dy = event.getRawY() - startY;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getRawX();
                        startY = event.getRawY();
                        fromX = params.x;
                        fromY = params.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.hypot(dx, dy) > slop) dragging = true;
                        if (dragging) move(fromX + Math.round(dx), fromY + Math.round(dy));
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragging && click != null) click.onClick(v);
                        return true;
                    default:
                        return true;
                }
            }
        });
    }

    private PendingIntent alarm() {
        return PendingIntent.getForegroundService(this, 2, new Intent(this, OverlayService.class).setAction(REST_OVER),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification notification() {
        JSONObject snap = Store.snapshot(this);
        int done = 0, total = 0;
        String shown = snap == null ? "A" : Plan.day(snap, day);
        JSONArray items = snap == null ? new JSONArray() : Plan.items(snap, shown);
        for (int i = 0; i < items.length(); i++) {
            done += Plan.done(items.optJSONObject(i));
            total += items.optJSONObject(i).optInt("sets");
        }
        PendingIntent close = PendingIntent.getService(this, 3, new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 4, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setOngoing(true)
            .setContentTitle("Workout " + shown + " · " + done + "/" + total + " sets").setContentText("Floating panel is on")
            .setContentIntent(open).addAction(new Notification.Action.Builder(null, "Close panel", close).build()).build();
    }
}
