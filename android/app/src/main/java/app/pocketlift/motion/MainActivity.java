package app.pocketlift.motion;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsResult;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Offline WebView wrapper. Keep the HTTPS base origin: changing it would orphan existing localStorage. */
public class MainActivity extends Activity {
    private static final int PICK_FILE = 1, ASK_OVERLAY = 2, SAVE_FILE = 3;
    private static MainActivity live;
    static boolean visible;
    private WebView webView;
    private boolean ready;
    private ValueCallback<Uri[]> picked;
    private String saving;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)) {
            // A watch has no web view, so the phone file would close at once and look broken.
            TextView wrong = new TextView(this);
            wrong.setText("This is the phone file. Install the PocketLift file with Watch in its name.");
            wrong.setTextColor(0xFFFFFFFF);
            wrong.setBackgroundColor(0xFF000000);
            wrong.setGravity(Gravity.CENTER);
            int pad = Math.round(32 * getResources().getDisplayMetrics().density);
            wrong.setPadding(pad, pad, pad, pad);
            setContentView(wrong);
            return;
        }
        webView = new WebView(this);
        bars(night());
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setMediaPlaybackRequiresUserGesture(false);
        webView.addJavascriptInterface(new Bridge(), "PocketNative");
        webView.setWebChromeClient(new Dialogs());
        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
            /** Serves pictures straight from the APK when needed, and refuses everything else. */
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                String path = String.valueOf(request.getUrl().getPath());
                if (!"app.pocketlift.local".equals(request.getUrl().getHost())) return null;
                if (path.matches("/assets/[a-z-]+\\.webp")) {
                    try {
                        return new WebResourceResponse("image/webp", null, getAssets().open(path.substring(1)));
                    } catch (IOException error) {
                        // Falls through to not found.
                    }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
            }
            @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // Android may reclaim the page in the background. Without this it would take the floating panel down too.
                ready = false;
                if (visible) recreate(); else finish();
                return true;
            }
            @Override public void onPageFinished(WebView view, String url) {
                ready = true;
                route(getIntent());
            }
        });
        live = this;
        RestAlarm.channel(this);

        try (InputStream input = getAssets().open("index.html");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
            webView.loadDataWithBaseURL("https://app.pocketlift.local/",
                output.toString("UTF-8"), "text/html", "UTF-8", null);
            setContentView(webView);
        } catch (IOException error) {
            TextView fallback = new TextView(this);
            fallback.setText("PocketLift could not load its bundled workout guide. Reinstall only after saving your workout backup.");
            setContentView(fallback);
        }
    }

    // ---- The screen is the phone's biggest battery cost, so between sets it stays readable but turns down.

    private static final long DIM_AFTER = 30000;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean dims;
    private final Runnable dimmer = new Runnable() {
        @Override public void run() {
            float now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 0) / 255f;
            // Never brighter than it was, and nothing to gain when it is already low.
            if (now > 0.08f) brightness(Math.min(1, Math.max(0.05f, now * 0.35f)));
        }
    };

    private void brightness(float value) {
        WindowManager.LayoutParams window = getWindow().getAttributes();
        if (window.screenBrightness == value) return;
        window.screenBrightness = value;
        getWindow().setAttributes(window);
    }

    private void brighten() {
        handler.removeCallbacks(dimmer);
        brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        if (dims && visible) handler.postDelayed(dimmer, DIM_AFTER);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (dims && event.getActionMasked() == MotionEvent.ACTION_DOWN) brighten();
        return super.dispatchTouchEvent(event);
    }

    private boolean night() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private void bars(boolean dark) {
        getWindow().setStatusBarColor(dark ? 0xFF081319 : 0xFFF2F5F6);
        getWindow().setNavigationBarColor(dark ? 0xFF0B1920 : 0xFFFFFFFF);
        getWindow().setBackgroundDrawable(new ColorDrawable(dark ? 0xFF081319 : 0xFFF2F5F6));
        webView.setBackgroundColor(dark ? 0xFF081319 : 0xFFF2F5F6);
        getWindow().getDecorView().setSystemUiVisibility(dark ? 0
            : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        js("window.PocketLift&&PocketLift.theme()");
    }

    private void js(String code) {
        if (ready) webView.evaluateJavascript(code, null);
    }

    /** Asks the web app to record sets logged on the floating panel. They stay queued if it is not running. */
    static void sync() {
        if (live != null) live.js("window.PocketLift&&PocketLift.sync()");
    }

    private void route(Intent intent) {
        String day = intent == null ? null : intent.getStringExtra("day");
        if (day == null || !day.matches("[ABCD]")) return;
        js("window.PocketLift&&PocketLift.open('" + day + "'," + intent.getIntExtra("index", 0) + ")");
        intent.removeExtra("day");
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        route(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        brighten();
        OverlayService.stop(this);
        sync();
        WorkoutWidget.refresh(this);
        WatchLink.send(this);
    }

    @Override
    protected void onStop() {
        visible = false;
        handler.removeCallbacks(dimmer);
        org.json.JSONObject snap = Store.snapshot(this);
        if (!isChangingConfigurations() && picked == null && saving == null && Store.floatOn(this) && Settings.canDrawOverlays(this)
            && snap != null && snap.optBoolean("running")) OverlayService.start(this, null, -1);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (live == this) live = null;
        ready = false;
        if (webView != null) webView.destroy();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (!ready) {
            super.onBackPressed();
            return;
        }
        webView.evaluateJavascript("window.PocketLift?PocketLift.back():false", new ValueCallback<String>() {
            @Override public void onReceiveValue(String handled) {
                if (!"true".equals(handled)) moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FILE && picked != null) {
            Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
            picked.onReceiveValue(uri == null ? null : new Uri[] {uri});
            picked = null;
        } else if (request == SAVE_FILE && saving != null) {
            String text = saving;
            saving = null;
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            try (OutputStream output = getContentResolver().openOutputStream(data.getData(), "wt")) {
                output.write(text.getBytes("UTF-8"));
                Toast.makeText(this, "Backup saved", Toast.LENGTH_SHORT).show();
            } catch (IOException | RuntimeException error) {
                new AlertDialog.Builder(this).setMessage("The backup could not be saved. Use Copy backup instead.").setPositiveButton("OK", null).show();
            }
        } else if (request == ASK_OVERLAY && Settings.canDrawOverlays(this)) {
            showFloating();
        }
    }

    private void showFloating() {
        Store.setFloat(this, true);
        org.json.JSONObject snap = Store.snapshot(this);
        // onStop shows the panel once the app is out of the way.
        if (snap != null && snap.optBoolean("running")) moveTaskToBack(true);
        else sync();
    }

    /** Without a chrome client, WebView silently answers "no" to confirm() and hides alert(). */
    private final class Dialogs extends WebChromeClient {
        @Override public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
            return ask(message, result, false);
        }

        @Override public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
            return ask(message, result, true);
        }

        private boolean ask(String message, final JsResult result, boolean choice) {
            if (isFinishing()) {
                result.cancel();
                return true;
            }
            AlertDialog.Builder dialog = new AlertDialog.Builder(MainActivity.this).setMessage(message)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { result.confirm(); }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface d) { result.cancel(); }
                });
            if (choice) dialog.setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) { result.cancel(); }
            });
            dialog.show();
            return true;
        }

        @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (picked != null) picked.onReceiveValue(null);
            picked = callback;
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_FILE);
            } catch (ActivityNotFoundException error) {
                picked = null;
                return false;
            }
            return true;
        }
    }

    /** Called from the bundled page only. It never loads remote content. */
    private final class Bridge {
        /** The owner's backup, present only in private builds made with SEED_JSON. */
        @JavascriptInterface public String bundled() {
            try (InputStream input = getAssets().open("seed.json"); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                return output.toString("UTF-8");
            } catch (IOException none) {
                return "";
            }
        }

        @JavascriptInterface public void awake(final boolean on) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }

        /** True while the screen is only kept on between sets. Following a travel timer needs it bright. */
        @JavascriptInterface public void dim(final boolean on) {
            runOnUiThread(new Runnable() {
                @Override public void run() { dims = on; brighten(); }
            });
        }

        /** The rest is over: bright again. */
        @JavascriptInterface public void glow() {
            runOnUiThread(new Runnable() {
                @Override public void run() { brighten(); }
            });
        }

        @JavascriptInterface public boolean dark() { return night(); }
        @JavascriptInterface public void bars(final boolean dark) {
            runOnUiThread(new Runnable() {
                @Override public void run() { MainActivity.this.bars(dark); }
            });
        }
        @JavascriptInterface public void push(String json) { Store.push(MainActivity.this, json); }
        @JavascriptInterface public String events() { return Store.events(MainActivity.this).toString(); }
        @JavascriptInterface public void ack(double id) { Store.ack(MainActivity.this, (long) id); }
        @JavascriptInterface public boolean watch() { return Store.watches(MainActivity.this).length() > 0; }
        @JavascriptInterface public boolean floating() { return OverlayService.showing(); }
        @JavascriptInterface public boolean floatOn() { return Store.floatOn(MainActivity.this) && Settings.canDrawOverlays(MainActivity.this); }
        @JavascriptInterface public void finished() { OverlayService.stop(MainActivity.this); }

        @JavascriptInterface public void setFloat(boolean on) {
            Store.setFloat(MainActivity.this, on);
            if (on && !Settings.canDrawOverlays(MainActivity.this)) requestOverlay();
        }

        @JavascriptInterface public void showPanel() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (Settings.canDrawOverlays(MainActivity.this)) showFloating();
                    else requestOverlay();
                }
            });
        }

        @JavascriptInterface public void saveFile(final String name, final String text) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    saving = text;
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), SAVE_FILE);
                    } catch (ActivityNotFoundException error) {
                        saving = null;
                        Toast.makeText(MainActivity.this, "No file app found. Use Copy backup instead.", Toast.LENGTH_LONG).show();
                    }
                }
            });
        }

        @JavascriptInterface public boolean pinWidget() { return pin(WorkoutWidget.class); }
        @JavascriptInterface public boolean pinThinWidget() { return pin(ThinWidget.class); }

        private boolean pin(Class<?> widget) {
            AppWidgetManager manager = getSystemService(AppWidgetManager.class);
            return manager != null && manager.isRequestPinAppWidgetSupported()
                && manager.requestPinAppWidget(new ComponentName(MainActivity.this, widget), null, null);
        }

        private void requestOverlay() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())), ASK_OVERLAY);
                }
            });
        }
    }
}
