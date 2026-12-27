package app.pocketlift.motion;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reconstructed from the small WebView wrapper in the recovered V6 compatibility APK.
 * Keep the original HTTPS base origin: changing it would orphan existing localStorage.
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView webView = new WebView(this);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.setWebViewClient(new WebViewClient());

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
}
