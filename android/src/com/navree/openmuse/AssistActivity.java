package com.navree.openmuse;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.FrameLayout;

/**
 * Handles android.intent.action.ASSIST, VOICE_COMMAND, headset buttons, and
 * OpenMuse's "Try assistant" button. If OpenMuse's VoiceInteractionService is
 * already bound as the system Digital Assistant, delegates directly to
 * {@link AssistService#show()}; otherwise hosts assist.html in a transparent
 * overlay Activity so the voice assistant always works on every Android ROM.
 */
public class AssistActivity extends Activity implements Host {
    private static volatile AssistActivity current;

    private FrameLayout root;
    private WebView web;
    private Voice voice;

    /** Dismisses the fallback Activity overlay when the agent starts acting on another app. */
    static void collapseForAction() {
        final AssistActivity a = current;
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override public void run() { a.finishQuietly(); }
        });
    }

    static boolean showing() { return current != null; }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Prefer the full VoiceInteractionSession overlay when bound (supports live touch pass-through pill).
        if (!getIntent().getBooleanExtra("forceActivity", false) && AssistService.show()) {
            finishQuietly();
            return;
        }
        current = this;
        Window w = getWindow();
        Gpu.enablePeakWindow(w);
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finishQuietly(); }
        });
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                    android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    android.graphics.Insets ime = in.getInsets(WindowInsets.Type.ime());
                    v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
                    return WindowInsets.CONSUMED;
                }
            });
        }
        web = WebHost.create(this, true);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    AppLog.i("assist-act js: " + m.message() + " @" + m.sourceId() + ":" + m.lineNumber());
                }
                return true;
            }
            @Override public void onPermissionRequest(android.webkit.PermissionRequest r) { r.deny(); }
        });
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.loadUrl(WebHost.ORIGIN + "/assist.html");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (web != null) web.evaluateJavascript("window.dispatchEvent(new Event('muse-assist'))", null);
    }

    void haptic() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (web != null) web.performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.KEYBOARD_TAP);
            }
        });
    }

    private void finishQuietly() {
        if (voice != null) { voice.cancel(); voice.stopSpeaking(); }
        finish();
        overridePendingTransition(0, 0);
    }

    @Override public void onBackPressed() {
        if (web == null) { finishQuietly(); return; }
        web.evaluateJavascript("(window.museBack && window.museBack()) ? 'y' : 'n'", new android.webkit.ValueCallback<String>() {
            @Override public void onReceiveValue(String v) { if (v == null || !v.contains("y")) finishQuietly(); }
        });
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (req == Voice.REQ_MIC && web != null) {
            web.evaluateJavascript("window.museVoice && window.museVoice({type:'permission',granted:" + ok + "})", null);
        }
    }

    @Override protected void onDestroy() {
        if (current == this) current = null;
        if (voice != null) voice.destroy();
        WebHost.destroy(web);
        web = null;
        super.onDestroy();
    }

    // ---- Host ----
    @Override public Context context() { return this; }
    @Override public void runOnUi(Runnable r) { runOnUiThread(r); }
    @Override public void openExternal(String url) {
        Uri u = WebHost.safeExternalUri(url);
        if (u == null) return;
        finishQuietly();
        try { startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
    }
    @Override public Voice voice() {
        if (voice == null) voice = new Voice(this, web);
        return voice;
    }
    @Override public void reloadWhenReady() { if (web != null) web.reload(); }
    @Override public void minimize() { runOnUi(new Runnable() { @Override public void run() { finishQuietly(); } }); }
    @Override public void openApp() {
        runOnUi(new Runnable() {
            @Override public void run() {
                finishQuietly();
                startActivity(new Intent(AssistActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        });
    }
    @Override public void setBadge(String kind) {}
    @Override public boolean isBubble() { return true; }
}
