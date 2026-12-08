package com.navree.openmuse;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.FrameLayout;

/** Hosts the OpenMuse UI (bundled in the APK) in a WebView. */
public class MainActivity extends Activity implements Host {
    static final int REQ_NOTIFY = 10;
    static volatile boolean inFront;

    private WebView web;
    private FrameLayout root;
    private Voice voice;

    // ---- Host ----
    @Override public Voice voice() {
        if (voice == null) voice = new Voice(this, web);
        return voice;
    }
    @Override public android.content.Context context() { return this; }
    @Override public void runOnUi(Runnable r) { runOnUiThread(r); }
    @Override public void reloadWhenReady() { if (web != null) web.reload(); }
    @Override public void minimize() { moveTaskToBack(true); }
    @Override public void openApp() {}
    @Override public void setBadge(String kind) {}
    @Override public boolean isBubble() { return false; }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        Window w = getWindow();
        Gpu.enablePeakWindow(w);
        Gpu.warmUp(this);
        NeuralTts.get(this).warmUpAsync();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) w.setDecorFitsSystemWindows(false);
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#08090C"));
        // Android 11–15 draw edge to edge: pad by system bars + IME and notify JS when the keyboard opens.
        // On Android 8–10, windowSoftInputMode="adjustResize" already resizes the window, so avoid double-padding.
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, in) -> {
                android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = in.getInsets(WindowInsets.Type.ime());
                int bottom = Math.max(bars.bottom, ime.bottom);
                v.setPadding(bars.left, bars.top, bars.right, bottom);
                final boolean kb = ime.bottom > bars.bottom + 40;
                if (web != null) web.evaluateJavascript("window.__museIme&&window.__museIme(" + kb + ")", null);
                return WindowInsets.CONSUMED;
            });
        }
        web = WebHost.create(this, false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) AppLog.i("js: " + m.message() + " @" + m.sourceId() + ":" + m.lineNumber());
                return true;
            }

            @Override public void onPermissionRequest(final android.webkit.PermissionRequest req) {
                req.deny(); // speech goes through Android's recognizer, never the page's microphone
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        web.loadUrl(WebHost.ORIGIN + "/index.html");
        if (!askFromIntent(getIntent())) askNotifications();
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Prefs.prefs(this).getBoolean("askedNotify", false)) {
            Prefs.prefs(this).edit().putBoolean("askedNotify", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
        }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        askFromIntent(i);
    }

    private boolean askFromIntent(Intent i) {
        String[] perms = i != null ? i.getStringArrayExtra("askPermissions") : null;
        if (perms == null || perms.length == 0) return false;
        requestPermissions(perms, Voice.REQ_MIC);
        return true;
    }

    @Override public void openExternal(String url) {
        try {
            Uri u = Uri.parse(url);
            String s = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
            if (!s.equals("http") && !s.equals("https") && !s.equals("mailto")) return; // no intent:// or file:// from page links
            startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            AppLog.i("cannot open " + url + ": " + e);
        }
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("(window.museBack && window.museBack()) ? 'y' : 'n'", v -> {
            if (v == null || !v.contains("y")) moveTaskToBack(true);
        });
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (req == Voice.REQ_MIC) web.evaluateJavascript("window.museVoice && window.museVoice({type:'permission',granted:" + ok + "})", null);
        web.evaluateJavascript("window.dispatchEvent(new Event('muse-resume'))", null);
    }

    @Override protected void onDestroy() {
        if (voice != null) voice.destroy();
        WebHost.destroy(web);
        super.onDestroy();
    }

    @Override protected void onStart() {
        super.onStart();
        inFront = true;
        Bubble.appInFront(true);
    }

    @Override protected void onStop() {
        inFront = false;
        Bubble.appInFront(false);
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        Bubble.ensure(this); // e.g. just back from granting "display over other apps"
        ((android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(2);
        if (web != null) web.evaluateJavascript("window.dispatchEvent(new Event('muse-resume'))", null);
    }
}
