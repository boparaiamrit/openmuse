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
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/**
 * What the side button / assistant gesture opens once OpenMuse is the phone's
 * digital assistant. Hosts assist.html in a full-screen transparent window
 * anchored cleanly to the bottom, shrinking its touch region to a small top
 * pill while the agent works on the phone and stepping aside completely during
 * taps, swipes and screenshots.
 */
public class AssistSession extends VoiceInteractionSession implements Host {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile AssistSession current;

    private static final int TOUCH_ALL = 0, TOUCH_REGION = 1, TOUCH_NONE = 2;

    private FrameLayout root;
    private View pulse; // 1px invisible child toggled to force ViewRootImpl inset recomputation
    private WebView web;
    private Voice voice;
    private boolean loaded;
    private boolean needsReopen;
    private int touch = TOUCH_ALL;
    private final Rect region = new Rect(); // CSS pixels reported by assist.js
    private boolean acting;
    private boolean promptShowing;

    private final Runnable safetyEndAction = new Runnable() {
        @Override public void run() {
            acting = false;
            if (web != null && !promptShowing) web.setAlpha(1f);
            refreshInsets();
        }
    };

    AssistSession(Context c) { super(c); }

    /** Hides the overlay for the exact duration of a screen gesture or screenshot. */
    static void beginAction() {
        main.post(new Runnable() {
            @Override public void run() {
                AssistSession s = current;
                if (s == null || s.web == null) return;
                s.acting = true;
                s.web.setAlpha(0f);
                s.refreshInsets();
                main.removeCallbacks(s.safetyEndAction);
                main.postDelayed(s.safetyEndAction, 6000);
            }
        });
    }

    static void endActionNow() {
        main.post(new Runnable() {
            @Override public void run() {
                AssistSession s = current;
                if (s == null) return;
                main.removeCallbacks(s.safetyEndAction);
                s.safetyEndAction.run();
            }
        });
    }

    /** Backwards-compatible pulse hide if called standalone. */
    static void collapseForAction() {
        beginAction();
        main.postDelayed(new Runnable() {
            @Override public void run() { endActionNow(); }
        }, 1200);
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

    private void ensureFullScreenWindow() {
        try {
            Window w = getWindow().getWindow();
            if (w != null) {
                Gpu.enablePeakWindow(w);
                w.setBackgroundDrawableResource(android.R.color.transparent);
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
                w.setGravity(Gravity.FILL);
            }
            if (root != null) {
                ViewParent p = root.getParent();
                while (p instanceof View) {
                    View pv = (View) p;
                    ViewGroup.LayoutParams lp = pv.getLayoutParams();
                    if (lp != null && (lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT)) {
                        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                        pv.setLayoutParams(lp);
                    }
                    p = pv.getParent();
                }
            }
        } catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        ensureFullScreenWindow();
    }

    @Override public View onCreateContentView() {
        root = new FrameLayout(getContext());
        root.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Color.TRANSPARENT);
        // Native escape hatch: if WebView hasn't painted yet, tapping empty root closes immediately.
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hide(); }
        });
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                int top, bottom;
                if (Build.VERSION.SDK_INT >= 30) {
                    top = in.getInsets(android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.displayCutout()).top;
                    bottom = Math.max(in.getInsets(android.view.WindowInsets.Type.ime()).bottom,
                            in.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom);
                } else {
                    top = in.getSystemWindowInsetTop();
                    bottom = in.getSystemWindowInsetBottom();
                }
                if (root.getPaddingTop() != top || root.getPaddingBottom() != bottom) {
                    root.setPadding(0, top, 0, bottom);
                }
                return in;
            }
        });
        pulse = new View(getContext());
        pulse.setBackgroundColor(Color.TRANSPARENT);
        root.addView(pulse, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.START));
        buildWeb();
        return root;
    }

    private void buildWeb() {
        web = WebHost.create(this, true);
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                WebResourceResponse r = WebHost.serve(getContext(), req.getUrl());
                return r != null ? r : WebHost.notFound();
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                String url = req.getUrl().toString();
                if (WebHost.isOurs(url)) return false;
                openExternal(url);
                return true;
            }

            @Override public void onPageFinished(WebView v, String url) {
                loaded = true;
                if (needsReopen && current == AssistSession.this && web != null) {
                    needsReopen = false;
                    web.evaluateJavascript("window.dispatchEvent(new Event('muse-assist'))", null);
                }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    AppLog.i("assist js: " + m.message() + " @" + m.sourceId() + ":" + m.lineNumber());
                }
                return true;
            }

            @Override public void onPermissionRequest(android.webkit.PermissionRequest r) { r.deny(); }
        });
        root.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        web.loadUrl(WebHost.ORIGIN + "/assist.html");
    }

    @Override public void onShow(Bundle args, int showFlags) {
        super.onShow(args, showFlags);
        current = this;
        acting = false;
        promptShowing = false;
        if (web != null) web.setAlpha(1f);
        touch = TOUCH_ALL;
        ensureFullScreenWindow();
        refreshInsets();
        if (needsReopen) {
            if (loaded && web != null) {
                needsReopen = false;
                web.evaluateJavascript("window.dispatchEvent(new Event('muse-assist'))", null);
            }
        }
    }

    @Override public void onHide() {
        needsReopen = true;
        main.removeCallbacks(safetyEndAction);
        safetyEndAction.run();
        if (web != null) web.evaluateJavascript("window.dispatchEvent(new Event('muse-assist-hide'))", null);
        if (voice != null) { voice.cancel(); voice.stopSpeaking(); }
        if (current == this) current = null;
        super.onHide();
    }

    @Override public void onDestroy() {
        if (current == this) current = null;
        main.removeCallbacks(safetyEndAction);
        if (voice != null) voice.destroy();
        WebHost.destroy(web);
        web = null;
        root = null;
        pulse = null;
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (web == null || !loaded) { hide(); return; }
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
                region.set(x, y, x + Math.max(1, w), y + Math.max(1, h));
                refreshInsets();
            }
        });
    }

    void setTouchNone() {
        main.post(new Runnable() { @Override public void run() { touch = TOUCH_NONE; refreshInsets(); } });
    }

    private void refreshInsets() {
        if (root == null) return;
        try {
            // Toggling the 1px invisible child's layout size guarantees ViewRootImpl runs
            // performTraversals() and re-queries onComputeInsets() on every OEM ROM.
            if (pulse != null) {
                ViewGroup.LayoutParams lp = pulse.getLayoutParams();
                lp.width = lp.width == 1 ? 2 : 1;
                pulse.setLayoutParams(lp);
            }
            Window w = getWindow().getWindow();
            if (w != null && w.getDecorView() != null) {
                w.getDecorView().requestLayout();
                w.getDecorView().invalidate();
            }
        } catch (Exception ignored) {}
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
            int pad = Math.round(6 * d);
            out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION;
            out.touchableRegion.set(
                    Math.max(0, at[0] + Math.round(region.left * d) - pad),
                    Math.max(0, at[1] + Math.round(region.top * d) - pad),
                    at[0] + Math.round(region.right * d) + pad,
                    at[1] + Math.round(region.bottom * d) + pad);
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
