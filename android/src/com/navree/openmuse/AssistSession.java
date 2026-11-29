package com.navree.openmuse;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.voice.VoiceInteractionSession;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * What the side button opens once OpenMuse is the digital assistant. The window
 * is a transparent full-screen page (assist.html) that draws one card at the
 * bottom and starts listening. The page tells us which part takes touches:
 * all of it (card and dimmed background), only the small "working" pill
 * while the agent uses the phone, or nothing for the instant it taps.
 */
public class AssistSession extends VoiceInteractionSession implements Host {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile AssistSession current;

    private static final int TOUCH_ALL = 0, TOUCH_REGION = 1, TOUCH_NONE = 2;

    private FrameLayout root;
    private WebView web;
    private Voice voice;
    private boolean loaded;
    private int touch = TOUCH_ALL;
    private final Rect region = new Rect(); // in CSS pixels, from the page
    private boolean acting;
    private boolean promptShowing;
    private final Runnable endAction = new Runnable() {
        @Override public void run() {
            acting = false;
            if (web != null && !promptShowing) web.setAlpha(1f);
            refreshInsets();
        }
    };

    AssistSession(Context c) { super(c); }

    /** Called just before the agent taps, types or takes a screenshot. */
    static void collapseForAction() {
        main.post(new Runnable() {
            @Override public void run() {
                AssistSession s = current;
                if (s == null || s.web == null) return;
                s.acting = true;
                s.web.setAlpha(0f);
                s.refreshInsets();
                main.removeCallbacks(s.endAction);
                main.postDelayed(s.endAction, 1200);
            }
        });
    }

    /** Hides the assistant while Hands shows an on-screen Allow/Deny prompt at the bottom. */
    static void setPromptShowing(final boolean on) {
        main.post(new Runnable() {
            @Override public void run() {
                AssistSession s = current;
                if (s == null || s.web == null) return;
                s.promptShowing = on;
                s.web.setAlpha(on || s.acting ? 0f : 1f);
                s.refreshInsets();
            }
        });
    }

    static boolean showing() { return current != null; }

    @Override public void onCreate() {
        super.onCreate();
        try {
            Window w = getWindow().getWindow();
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false);
            } else {
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        } catch (Exception ignored) {}
    }

    @Override public View onCreateContentView() {
        root = new FrameLayout(getContext());
        root.setBackgroundColor(Color.TRANSPARENT);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets bars = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    android.graphics.Insets ime = in.getInsets(android.view.WindowInsets.Type.ime());
                    int bottom = Math.max(bars.bottom, ime.bottom);
                    if (root.getPaddingLeft() != bars.left || root.getPaddingTop() != bars.top
                            || root.getPaddingRight() != bars.right || root.getPaddingBottom() != bottom) {
                        root.setPadding(bars.left, bars.top, bars.right, bottom);
                    }
                    return android.view.WindowInsets.CONSUMED;
                }
                int top = in.getSystemWindowInsetTop();
                if (root.getPaddingTop() != top) root.setPadding(0, top, 0, 0);
                return in;
            }
        });
        buildWeb();
        return root;
    }

    private void buildWeb() {
        web = WebHost.create(this, true);
        web.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView v, android.webkit.WebResourceRequest req) {
                android.webkit.WebResourceResponse r = WebHost.serve(getContext(), req.getUrl());
                return r != null ? r : WebHost.notFound();
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, android.webkit.WebResourceRequest req) {
                String url = req.getUrl().toString();
                if (WebHost.isOurs(url)) return false;
                openExternal(url);
                return true;
            }

            @Override public void onPageFinished(WebView v, String url) { loaded = true; }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(android.webkit.PermissionRequest r) { r.deny(); }
        });
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // the page starts listening as soon as it loads
        web.loadUrl(WebHost.ORIGIN + "/assist.html");
    }

    @Override public void onShow(Bundle args, int showFlags) {
        super.onShow(args, showFlags);
        current = this;
        touch = TOUCH_ALL;
        refreshInsets();
        if (loaded && web != null) web.evaluateJavascript("window.dispatchEvent(new Event('muse-assist'))", null);
    }

    @Override public void onHide() {
        main.removeCallbacks(endAction);
        endAction.run();
        if (web != null) web.evaluateJavascript("window.dispatchEvent(new Event('muse-assist-hide'))", null);
        if (voice != null) { voice.cancel(); voice.stopSpeaking(); }
        if (current == this) current = null;
        super.onHide();
    }

    @Override public void onDestroy() {
        if (current == this) current = null;
        main.removeCallbacks(endAction);
        if (voice != null) voice.destroy();
        WebHost.destroy(web);
        web = null;
        root = null;
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (web == null) { hide(); return; }
        web.evaluateJavascript("(window.museBack && window.museBack()) ? 'y' : 'n'", new android.webkit.ValueCallback<String>() {
            @Override public void onReceiveValue(String v) { if (v == null || !v.contains("y")) hide(); }
        });
    }

    // ---- which part of the screen takes touches ----
    void setTouchAll() {
        main.post(new Runnable() { @Override public void run() { touch = TOUCH_ALL; refreshInsets(); } });
    }

    void setTouchRegion(final int x, final int y, final int w, final int h) {
        main.post(new Runnable() {
            @Override public void run() {
                touch = TOUCH_REGION;
                region.set(x, y, x + w, y + h);
                refreshInsets();
            }
        });
    }

    private void refreshInsets() {
        if (root == null) return;
        root.requestLayout();
        root.invalidate();
    }

    @Override public void onComputeInsets(Insets out) {
        super.onComputeInsets(out);
        if (acting || promptShowing || touch == TOUCH_NONE) {
            out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
            out.touchableRegion.setEmpty();
        } else if (touch == TOUCH_REGION && web != null) {
            float d = getContext().getResources().getDisplayMetrics().density;
            int[] at = new int[2];
            web.getLocationInWindow(at);
            out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
            out.touchableRegion.set(at[0] + Math.round(region.left * d), at[1] + Math.round(region.top * d),
                    at[0] + Math.round(region.right * d), at[1] + Math.round(region.bottom * d));
        }
    }

    void haptic() {
        main.post(new Runnable() {
            @Override public void run() {
                if (web == null) return;
                web.performHapticFeedback(Build.VERSION.SDK_INT >= 30 ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.KEYBOARD_TAP);
            }
        });
    }

    private void startActivitySafely(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (Build.VERSION.SDK_INT >= 29) startAssistantActivity(i);
            else getContext().startActivity(i);
        } catch (Exception e) {
            try { getContext().startActivity(i); } catch (Exception ignored) {}
        }
    }

    // ---- Host (used by the bridge inside the assistant page) ----
    @Override public Context context() { return getContext(); }
    @Override public void runOnUi(Runnable r) { main.post(r); }
    @Override public void openExternal(final String url) {
        final Uri u = WebHost.safeExternalUri(url);
        if (u == null) return;
        runOnUi(new Runnable() { @Override public void run() { hide(); startActivitySafely(new Intent(Intent.ACTION_VIEW, u)); } });
    }
    @Override public Voice voice() {
        if (voice == null) voice = new Voice(this, web);
        return voice;
    }
    @Override public void requestPermissions(String[] perms, int code) {
        final Intent i = new Intent(getContext(), MainActivity.class).putExtra("askPermissions", perms);
        runOnUi(new Runnable() { @Override public void run() { hide(); startActivitySafely(i); } });
    }
    @Override public void reloadWhenReady() { if (web != null) web.reload(); }
    @Override public void minimize() { runOnUi(new Runnable() { @Override public void run() { hide(); } }); }
    @Override public void openApp() {
        runOnUi(new Runnable() {
            @Override public void run() {
                hide();
                startActivitySafely(new Intent(getContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        });
    }
    @Override public void setBadge(String kind) {}
    @Override public boolean isBubble() { return true; }
}
