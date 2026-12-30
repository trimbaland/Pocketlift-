package app.pocketlift.motion;

import android.content.Context;
import android.content.SharedPreferences;

/** Keeps the reason for a crash on the watch, so the next launch can show it. It is never sent anywhere. */
final class CrashNote {
    private CrashNote() {}

    private static boolean watching;

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("pocketlift-crash", Context.MODE_PRIVATE);
    }

    static void watch(Context context) {
        if (watching) return;
        watching = true;
        Context app = context.getApplicationContext();
        Thread.UncaughtExceptionHandler system = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                prefs(app).edit().putString("why", describe(error)).commit();
            } catch (RuntimeException ignored) {
                // Nothing more can be done here.
            }
            if (system != null) system.uncaughtException(thread, error);
        });
    }

    static String describe(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
        StringBuilder out = new StringBuilder(cause.getClass().getSimpleName() + ": " + cause.getMessage());
        if (out.length() > 160) out.setLength(160);
        int lines = 0;
        for (StackTraceElement at : cause.getStackTrace()) {
            if (lines > 0 && !at.getClassName().startsWith("app.pocketlift")) continue;
            out.append('\n').append(at.getFileName()).append(':').append(at.getLineNumber());
            if (++lines == 4) break;
        }
        return out.toString();
    }

    static String read(Context context) { return prefs(context).getString("why", null); }
    static void clear(Context context) { prefs(context).edit().remove("why").commit(); }
}
