package app.pocketlift.motion;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.RemoteViews;
import app.pocketlift.R;
import org.json.JSONArray;
import org.json.JSONObject;

public class WorkoutWidget extends AppWidgetProvider {
    private static final String SHIFT = "app.pocketlift.SHIFT_DAY";
    private static final int[] CELL = {R.id.cell0, R.id.cell1, R.id.cell2, R.id.cell3, R.id.cell4, R.id.cell5};
    private static final int[] IMG = {R.id.img0, R.id.img1, R.id.img2, R.id.img3, R.id.img4, R.id.img5};
    private static final int[] NAME = {R.id.name0, R.id.name1, R.id.name2, R.id.name3, R.id.name4, R.id.name5};
    private static final int[] INFO = {R.id.info0, R.id.info1, R.id.info2, R.id.info3, R.id.info4, R.id.info5};

    @Override
    public void onReceive(Context context, Intent intent) {
        if (SHIFT.equals(intent.getAction())) {
            JSONObject snap = Store.snapshot(context);
            if (snap == null) return;
            Store.setWidgetDay(context, Plan.shift(Plan.day(snap, Store.widgetDay(context)), intent.getIntExtra("by", 1)));
            refresh(context);
            return;
        }
        super.onReceive(context, intent);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) draw(context, manager, id);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        draw(context, manager, id);
    }

    /** Redraws every PocketLift widget, thin ones included. */
    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        for (int id : manager.getAppWidgetIds(new ComponentName(context, WorkoutWidget.class))) draw(context, manager, id);
        ThinWidget.refresh(context, manager);
    }

    static PendingIntent shift(Context context, int by) {
        Intent intent = new Intent(context, WorkoutWidget.class).setAction(SHIFT).putExtra("by", by);
        return PendingIntent.getBroadcast(context, by, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** With permission a tap opens the floating panel on that exercise. Otherwise it opens the app there. */
    static PendingIntent open(Context context, String day, int index) {
        Uri unique = Uri.parse("pocketlift://" + day + "/" + index);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        if (Settings.canDrawOverlays(context)) {
            Intent intent = new Intent(context, OverlayService.class).setData(unique).putExtra("day", day).putExtra("index", index);
            return PendingIntent.getForegroundService(context, 0, intent, flags);
        }
        Intent intent = new Intent(context, MainActivity.class).setData(unique).putExtra("day", day).putExtra("index", index)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, 0, intent, flags);
    }

    private static void draw(Context context, AppWidgetManager manager, int id) {
        int height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 180);
        boolean compact = height > 0 && height < 130;
        RemoteViews views = new RemoteViews(context.getPackageName(), compact ? R.layout.widget_compact : R.layout.widget);
        JSONObject snap = Store.snapshot(context);
        if (snap == null) {
            Intent launch = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            views.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(context, 1, launch, PendingIntent.FLAG_IMMUTABLE));
            if (compact) views.setTextViewText(R.id.name0, "Open app");
            manager.updateAppWidget(id, views);
            return;
        }
        String day = Plan.day(snap, Store.widgetDay(context));
        JSONArray items = Plan.items(snap, day);
        boolean running = snap.optBoolean("running");
        int current = running ? Plan.firstOpen(items) : -1;
        int done = 0, total = 0;
        for (int i = 0; i < CELL.length; i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) {
                views.setViewVisibility(CELL[i], compact ? View.GONE : View.INVISIBLE);
                continue;
            }
            int sets = item.optInt("sets"), logged = Plan.done(item);
            done += logged;
            total += sets;
            double weight = Plan.startWeight(item);
            String kilos = weight > 0 ? Plan.kg(weight) + " kg" : "";
            String progress = running ? logged + "/" + sets : Plan.plan(item);
            boolean up = "up".equals(item.optString("status"));
            views.setViewVisibility(CELL[i], View.VISIBLE);
            views.setImageViewBitmap(IMG[i], Icons.draw(context, item.optString("key"), 144, logged, sets, i == current, false));
            views.setTextViewText(NAME[i], compact ? progress : item.optString("short"));
            views.setTextViewText(INFO[i], compact ? kilos : kilos.isEmpty() ? progress : running ? progress + " · " + kilos : (up ? "↑ " : "") + kilos);
            views.setTextColor(INFO[i], up ? Icons.TEAL : 0xFF9DB5C0);
            views.setContentDescription(CELL[i], item.optString("name") + ", " + logged + " of " + sets + " sets done"
                + (kilos.isEmpty() ? "" : ", " + kilos));
            views.setOnClickPendingIntent(CELL[i], open(context, day, i));
        }
        if (!compact) {
            JSONObject workout = Plan.workout(snap, day);
            String title = workout == null ? "" : workout.optString("title");
            views.setTextViewText(R.id.title, running ? "Workout " + day + " · " + done + "/" + total + " sets" : day + " · " + title);
            views.setViewVisibility(R.id.prev, running ? View.INVISIBLE : View.VISIBLE);
            views.setViewVisibility(R.id.next, running ? View.INVISIBLE : View.VISIBLE);
            views.setOnClickPendingIntent(R.id.prev, shift(context, -1));
            views.setOnClickPendingIntent(R.id.next, shift(context, 1));
        }
        manager.updateAppWidget(id, views);
    }
}
