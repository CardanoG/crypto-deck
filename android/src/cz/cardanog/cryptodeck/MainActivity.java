package cz.cardanog.cryptodeck;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.RoundedCorner;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;

/**
 * Crypto Deck pro Pixel 10 Pro (Android 16, targetSdk 36).
 * Obal kolem assets/index.html: celá obrazovka, displej nezhasíná,
 * obsah se vyhýbá průstřelu kamery a kulatým rohům, jas ovládá stránka (noční režim).
 */
public class MainActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        w.setAttributes(lp);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setAllowFileAccess(true);
        web.addJavascriptInterface(new Bridge(), "CryptoDeck");
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));

        // Průstřel kamery (na šířku je vlevo/vpravo) a kulaté rohy displeje.
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int l = 0, t = 0, r = 0, b = 0;
            DisplayCutout dc = in.getDisplayCutout();
            if (dc != null) {
                l = dc.getSafeInsetLeft(); t = dc.getSafeInsetTop();
                r = dc.getSafeInsetRight(); b = dc.getSafeInsetBottom();
            }
            // Rohy: stačí odsadit o ~30 % poloměru, obsah má vlastní okraje.
            int corner = 0;
            RoundedCorner rc = in.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT);
            if (rc != null) corner = (int) (rc.getRadius() * 0.3f);
            boolean landscape = v.getWidth() > v.getHeight();
            if (landscape) { l = Math.max(l, corner); r = Math.max(r, corner); }
            else { t = Math.max(t, corner); b = Math.max(b, corner); }
            v.setPadding(l, t, r, b);
            return WindowInsets.CONSUMED;
        });
        setContentView(root);
        immersive();
        // Android 16 (targetSdk 36) už nevolá onBackPressed – zpět řeší OnBackInvokedCallback.
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        web.loadUrl("file:///android_asset/index.html");
    }

    /** Volá JavaScript ze stránky. */
    class Bridge {
        /** Jas 0.0–1.0, záporné číslo = podle systému. */
        @JavascriptInterface
        public void setBrightness(final float v) {
            runOnUiThread(() -> {
                WindowManager.LayoutParams p = getWindow().getAttributes();
                p.screenBrightness = v < 0 ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE : Math.max(0.01f, Math.min(1f, v));
                getWindow().setAttributes(p);
            });
        }

        @JavascriptInterface
        public void vibrate(final String pattern) {
            try {
                String[] parts = pattern.split(",");
                long[] ms = new long[parts.length + 1];
                for (int i = 0; i < parts.length; i++) ms[i + 1] = Long.parseLong(parts[i].trim());
                Vibrator vib = getSystemService(Vibrator.class);
                if (vib != null) vib.vibrate(VibrationEffect.createWaveform(ms, -1));
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public String device() { return android.os.Build.MODEL; }
    }

    private void immersive() {
        Window w = getWindow();
        w.setDecorFitsSystemWindows(false);
        WindowInsetsController c = w.getDecorView().getWindowInsetsController();
        if (c != null) {
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        }
        // Pixel 10 Pro: výchozí je 1080 × 2410, v nastavení lze zapnout 1280 × 2856 – vyžádat nejvyšší dostupné
        // a v něm nejnižší obnovovací frekvenci – statický displej nepotřebuje 120 Hz (šetří baterii i OLED).
        Display d = getDisplay();
        if (d != null) {
            Display.Mode best = d.getMode();
            for (Display.Mode m : d.getSupportedModes()) {
                long px = (long) m.getPhysicalWidth() * m.getPhysicalHeight();
                long bpx = (long) best.getPhysicalWidth() * best.getPhysicalHeight();
                if (px > bpx || (px == bpx && m.getRefreshRate() < best.getRefreshRate())) best = m;
            }
            WindowManager.LayoutParams p = w.getAttributes();
            p.preferredDisplayModeId = best.getModeId();
            w.setAttributes(p);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) immersive();
    }

    @Override
    protected void onPause() { web.onPause(); super.onPause(); }

    @Override
    protected void onResume() { super.onResume(); web.onResume(); }

    @Override
    protected void onDestroy() {
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        ((FrameLayout) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }

    /** Zpět: nejdřív se zeptá stránky (zavře alert/nastavení, vrátí na první stránku), jinak aplikaci ukončí. */
    private final OnBackInvokedCallback backCallback = () ->
        web.evaluateJavascript("window.onBack?String(onBack()):'false'", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String handled) {
                if (!"\"true\"".equals(handled) && !"true".equals(handled)) finish();
            }
        });
}
