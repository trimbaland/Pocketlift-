package app.pocketlift.motion;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import app.pocketlift.R;
import org.json.JSONArray;
import org.json.JSONObject;

/** The whole workout in one slim strip: a picture, sets × reps and weight for each exercise. */
public class ThinWidget extends AppWidgetProvider {
    private static final int[] CELL = {R.id.cell0, R.id.cell1, R.id.cell2, R.id.cell3, R.id.cell4, R.id.cell5};
    private static final int[] IMG = {R.id.img0, R.id.img1, R.id.img2, R.id.img3, R.id.img4, R.id.img5};
    private static final int[] PLAN = {R.id.name0, R.id.name1, R.id.name2, R.id.name3, R.id.name4, R.id.name5};
    private static final int[] WEIGHT = {R.id.info0, R.id.info1, R.id.info2, R.id.info3, R.id.info4, R.id.info5};

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) manager.updateAppWidget(id, views(context));
    }

    static void refresh(Context context, AppWidgetManager manager) {
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ThinWidget.class));
        if (ids.length > 0) manager.updateAppWidget(ids, views(context));
    }

    static RemoteViews views(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_thin);
        JSONObject snap = Store.snapshot(context);
        views.setViewVisibility(R.id.empty, snap == null ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.next, snap == null ? View.GONE : View.VISIBLE);
        if (snap == null) {
            for (int cell : CELL) views.setViewVisibility(cell, View.GONE);
            Intent launch = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            views.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(context, 1, launch, PendingIntent.FLAG_IMMUTABLE));
            return views;
        }
        String day = Plan.day(snap, Store.widgetDay(context));
        JSONArray items = Plan.items(snap, day);
        boolean running = snap.optBoolean("running");
        int current = running ? Plan.firstOpen(items) : -1;
        int done = 0, total = 0;
        for (int i = 0; i < CELL.length; i++) {
            JSONObject item = items.optJSONObject(i);
            views.setViewVisibility(CELL[i], item == null ? View.GONE : View.VISIBLE);
            if (item == null) continue;
            int sets = item.optInt("sets"), logged = Plan.done(item);
            done += logged;
            total += sets;
            double weight = Plan.startWeight(item);
            boolean up = "up".equals(item.optString("status"));
            views.setImageViewBitmap(IMG[i], Icons.draw(context, item.optString("key"), 96, logged, sets, i == current, false));
            views.setTextViewText(PLAN[i], running ? logged + "/" + sets : Plan.plan(item));
            views.setTextViewText(WEIGHT[i], weight > 0 ? (up ? "↑" : "") + Plan.kg(weight) + " kg" : "–");
            views.setTextColor(WEIGHT[i], up ? Icons.TEAL : 0xFF9DB5C0);
            views.setContentDescription(CELL[i], item.optString("name") + ", " + Plan.plan(item)
                + (running ? ", " + logged + " of " + sets + " sets done" : "") + (weight > 0 ? ", " + Plan.kg(weight) + " kg" : ""));
            views.setOnClickPendingIntent(CELL[i], WorkoutWidget.open(context, day, i));
        }
        views.setTextViewText(R.id.title, day);
        views.setTextViewText(R.id.head, running ? done + "/" + total : "next ›");
        views.setContentDescription(R.id.next, running ? "Workout " + day + ", " + done + " of " + total + " sets done"
            : "Workout " + day + ". Tap for the next workout");
        // Mid-workout the day is fixed, so the letter goes to the current exercise instead.
        views.setOnClickPendingIntent(R.id.next, running ? WorkoutWidget.open(context, day, Math.max(0, current)) : WorkoutWidget.shift(context, 1));
        return views;
    }
}
