package com.navree.openmuse;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * The floating chat bubble: a draggable icon over every app. Tapping it opens
 * a compact chat (the same conversation as the app's Chat tab). When the agent
 * acts on the phone the panel tucks away so the app underneath is free.
 */
public class Bubble implements Host {
    private static Bubble instance;
    private static final Handler main = new Handler(Looper.getMainLooper());

    private final Context ctx;
    private final WindowManager wm;
    private final int type;
    private static final int SIZE_DP = 72; // disc + ring + room for the glow
    private RingView bubble;
    private View dot;
    private WindowManager.LayoutParams blp;
    private FrameLayout panel; // full-screen, transparent window
    private FrameLayout sheet; // the chat itself, at the bottom
    private WindowManager.LayoutParams plp;
    private WebView web;
    private View trash;
    private boolean expanded;
    private Voice voice;
    private final Runnable restore = new Runnable() { @Override public void run() { setBubbleVisible(true); } };

    static android.content.SharedPreferences prefs(Context c) { return c.getSharedPreferences("openmuse", Context.MODE_PRIVATE); }

    static boolean enabled(Context c) { return prefs(c).getBoolean("bubble", false); }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("bubble", on).apply();
        if (on) ensure(c);
        else stop();
    }

    /** Starts the bubble if it is enabled and we can draw over other apps. */
    static void ensure(final Context any) {
        main.post(new Runnable() {
            @Override public void run() {
                if (instance != null || !enabled(any)) return;
                Context c;
                int t;
                if (Settings.canDrawOverlays(any)) {
                    c = any.getApplicationContext();
                    t = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                } else if (Hands.get() != null) {
                    // phone control is on: draw through the accessibility service
                    c = Hands.get();
                    t = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
                } else {
                    AppLog.i("bubble: needs 'display over other apps' or phone control");
                    return;
                }
                try {
                    instance = new Bubble(c, t);
                    instance.show();
                } catch (Exception e) {
                    AppLog.i("bubble failed: " + e);
                    instance = null;
                }
            }
        });
    }

    static void stop() {
        main.post(new Runnable() {
            @Override public void run() {
                if (instance == null) return;
                instance.destroy();
                instance = null;
            }
        });
    }

    static boolean running() { return instance != null; }

    /** The ring turns while the agent is working. */
    static void setBusy(final boolean busy) {
        main.post(new Runnable() {
            @Override public void run() { if (instance != null && instance.bubble != null) instance.bubble.setBusy(busy); }
        });
    }

    // Like chat heads: the bubble steps aside while OpenMuse itself is open.
    private static boolean appFront;

    static void appInFront(final boolean front) {
        main.post(new Runnable() {
            @Override public void run() {
                appFront = front;
                if (instance == null) return;
                if (front) instance.collapse();
                instance.setBubbleVisible(true);
            }
        });
    }

    /** Hides the bubble for the exact duration of a screen action or screenshot. */
    static void beginAction() {
        main.post(new Runnable() {
            @Override public void run() {
                if (instance == null) return;
                instance.collapse();
                instance.setBubbleVisible(false);
                main.removeCallbacks(instance.restore);
                main.postDelayed(instance.restore, 6000);
            }
        });
    }

    static void endActionNow() {
        main.post(new Runnable() {
            @Override public void run() {
                if (instance == null) return;
                main.removeCallbacks(instance.restore);
                instance.restore.run();
            }
        });
    }

    /** Called before the agent acts on the screen: get out of the way for a moment. */
    static void collapseForAction() {
        beginAction();
        main.postDelayed(new Runnable() {
            @Override public void run() { endActionNow(); }
        }, 2500);
    }

    private Bubble(Context ctx, int type) {
        this.ctx = ctx;
        this.type = type;
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
    }

    private int dp(float v) { return Math.round(v * ctx.getResources().getDisplayMetrics().density); }

    private DisplayMetrics screen() {
        DisplayMetrics m = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(m);
        return m;
    }

    private void show() {
        final int size = dp(SIZE_DP);
        bubble = new RingView(ctx);
        ImageView icon = new ImageView(ctx);
        icon.setImageResource(R.mipmap.ic_launcher);
        icon.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
        });
        icon.setClipToOutline(true);
        bubble.addView(icon, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        dot = new View(ctx);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.parseColor("#F59E0B"));
        d.setStroke(dp(2), Color.parseColor("#111318"));
        dot.setBackground(d);
        dot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.TOP | Gravity.END);
        dlp.topMargin = dp(9); // sits on the ring, top right
        dlp.rightMargin = dp(9);
        bubble.addView(dot, dlp);

        blp = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        Gpu.enableOverlayParams(ctx, blp);
        blp.gravity = Gravity.TOP | Gravity.START;
        DisplayMetrics m = screen();
        blp.x = prefs(ctx).getInt("bubbleX", m.widthPixels - size - dp(8));
        blp.y = prefs(ctx).getInt("bubbleY", m.heightPixels * 2 / 5);
        bubble.setOnTouchListener(new Drag());
        wm.addView(bubble, blp);
        setBubbleVisible(true);
        // The chat page loads now, hidden, so it is connected and can raise
        // the badge (or open itself for a question) before the first tap.
        buildPanel();
    }

    private class Drag implements View.OnTouchListener {
        private float sx, sy;
        private int ox, oy;
        private boolean dragging;
        private final int slop = ViewConfiguration.get(ctx).getScaledTouchSlop();

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    sx = e.getRawX(); sy = e.getRawY(); ox = blp.x; oy = blp.y; dragging = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - sx, dy = e.getRawY() - sy;
                    if (!dragging && Math.hypot(dx, dy) > slop) { dragging = true; showTrash(true); }
                    if (dragging) {
                        blp.x = ox + Math.round(dx);
                        blp.y = oy + Math.round(dy);
                        try { wm.updateViewLayout(bubble, blp); } catch (Exception ignored) {}
                        highlightTrash(overTrash(e));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!dragging) { toggle(); return true; }
                    boolean drop = overTrash(e);
                    showTrash(false);
                    if (drop) {
                        Bubble.setEnabled(ctx, false);
                        android.widget.Toast.makeText(ctx, "Chat bubble hidden. Turn it on again in OpenMuse → Setup.", android.widget.Toast.LENGTH_LONG).show();
                        return true;
                    }
                    snap();
                    return true;
            }
            return false;
        }
    }

    private boolean overTrash(MotionEvent e) {
        DisplayMetrics m = screen();
        return Math.abs(e.getRawX() - m.widthPixels / 2f) < dp(60) && e.getRawY() > m.heightPixels - dp(170);
    }

    private void showTrash(boolean on) {
        if (on && trash == null) {
            TextView t = new TextView(ctx);
            t.setText("✕");
            t.setTextSize(22);
            t.setTextColor(Color.WHITE);
            t.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Color.parseColor("#D9181B22"));
            g.setStroke(dp(2), Color.parseColor("#5E6572"));
            t.setBackground(g);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(dp(64), dp(64), type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.y = dp(70);
            trash = t;
            try { wm.addView(trash, lp); } catch (Exception e) { trash = null; }
        } else if (!on && trash != null) {
            try { wm.removeView(trash); } catch (Exception ignored) {}
            trash = null;
        }
    }

    private void highlightTrash(boolean over) {
        if (trash != null) trash.setScaleX(over ? 1.25f : 1f);
        if (trash != null) trash.setScaleY(over ? 1.25f : 1f);
    }

    private void snap() {
        DisplayMetrics m = screen();
        final int size = dp(SIZE_DP);
        int target = blp.x + size / 2 < m.widthPixels / 2 ? dp(8) : m.widthPixels - size - dp(8);
        blp.y = Math.max(dp(40), Math.min(blp.y, m.heightPixels - size - dp(80)));
        ValueAnimator va = ValueAnimator.ofInt(blp.x, target);
        va.setDuration(180);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                blp.x = (Integer) a.getAnimatedValue();
                try { wm.updateViewLayout(bubble, blp); } catch (Exception ignored) {}
            }
        });
        va.start();
        prefs(ctx).edit().putInt("bubbleX", target).putInt("bubbleY", blp.y).apply();
    }

    private void setBubbleVisible(boolean on) {
        if (bubble == null) return;
        on = on && !appFront;
        bubble.setVisibility(on && !expanded ? View.VISIBLE : View.GONE);
        blp.flags = on ? (blp.flags & ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) : (blp.flags | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        try { wm.updateViewLayout(bubble, blp); } catch (Exception ignored) {}
    }

    private void toggle() {
        if (expanded) collapse();
        else expand();
    }

    private void expand() {
        if (panel == null) buildPanel();
        expanded = true;
        dot.setVisibility(View.GONE);
        panel.setVisibility(View.VISIBLE);
        plp.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        try { wm.updateViewLayout(panel, plp); } catch (Exception ignored) {}
        setBubbleVisible(false);
        web.evaluateJavascript("window.dispatchEvent(new Event('muse-resume'))", null);
    }

    private void collapse() {
        if (panel == null || !expanded) return;
        expanded = false;
        panel.setVisibility(View.GONE);
        plp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        try { wm.updateViewLayout(panel, plp); } catch (Exception ignored) {}
        setBubbleVisible(true);
    }

    private void buildPanel() {
        final DisplayMetrics init = screen();
        final boolean[] imeOpen = {false};
        // The window covers the whole screen (transparent) and the chat is a
        // sheet at its bottom. On API 30+, WindowInsets report exact top/IME/nav
        // bars; on API 26–29, SOFT_INPUT_ADJUST_RESIZE shrinks the window.
        panel = new FrameLayout(ctx) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                    web.evaluateJavascript("(window.museBack && window.museBack()) ? 'y' : 'n'", new android.webkit.ValueCallback<String>() {
                        @Override public void onReceiveValue(String v) { if (v == null || !v.contains("y")) collapse(); }
                    });
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }

            @Override protected void onMeasure(int w, int h) {
                DisplayMetrics cur = screen();
                int avail = MeasureSpec.getSize(h) - getPaddingTop() - getPaddingBottom();
                float ratio = imeOpen[0] ? 0.92f : 0.68f;
                int want = Math.max(dp(220), Math.min(Math.round(cur.heightPixels * ratio), avail - dp(8)));
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
                if (lp.height != want) lp.height = want;
                super.onMeasure(w, h);
            }

            // a tap on the empty area above the sheet puts the chat away
            @Override public boolean onTouchEvent(MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_OUTSIDE || a == MotionEvent.ACTION_DOWN) { collapse(); return true; }
                return super.onTouchEvent(e);
            }
        };
        if (Build.VERSION.SDK_INT >= 30) {
            panel.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets in) {
                    android.graphics.Insets bars = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                    android.graphics.Insets ime = in.getInsets(android.view.WindowInsets.Type.ime());
                    int bottom = Math.max(bars.bottom, ime.bottom);
                    imeOpen[0] = ime.bottom > bars.bottom + 40;
                    if (panel.getPaddingLeft() != bars.left || panel.getPaddingTop() != bars.top
                            || panel.getPaddingRight() != bars.right || panel.getPaddingBottom() != bottom) {
                        panel.setPadding(bars.left, bars.top, bars.right, bottom);
                    }
                    if (web != null) web.evaluateJavascript("window.__museIme&&window.__museIme(" + imeOpen[0] + ")", null);
                    return in;
                }
            });
        }
        panel.setBackgroundColor(Color.parseColor("#33000000")); // a light scrim over the app behind
        sheet = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#08090C"));
        bg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        bg.setStroke(dp(1), Color.parseColor("#262A34"));
        sheet.setBackground(bg);
        sheet.setClipToOutline(true);
        sheet.setElevation(dp(12));
        sheet.setClickable(true); // touches inside the sheet never reach the "outside" handler
        web = WebHost.create(this, false);
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(android.webkit.PermissionRequest r) { r.deny(); }
        });
        sheet.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        panel.addView(sheet, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Math.round(init.heightPixels * 0.68f), Gravity.BOTTOM));
        plp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | (Build.VERSION.SDK_INT >= 30 ? WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN : 0),
                PixelFormat.TRANSLUCENT);
        Gpu.enableOverlayParams(ctx, plp);
        panel.setVisibility(View.GONE);
        plp.gravity = Gravity.BOTTOM;
        if (Build.VERSION.SDK_INT < 30) plp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        wm.addView(panel, plp);
        web.loadUrl(WebHost.ORIGIN + "/index.html?mini=1");
    }

    private void destroy() {
        main.removeCallbacks(restore);
        showTrash(false);
        try { if (bubble != null) wm.removeView(bubble); } catch (Exception ignored) {}
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) {}
        WebHost.destroy(web);
        if (voice != null) voice.destroy();
        bubble = null;
        panel = null;
        sheet = null;
        web = null;
    }

    // ---- Host (used by the bridge inside the mini chat) ----
    @Override public Context context() { return ctx; }
    @Override public void runOnUi(Runnable r) { main.post(r); }
    @Override public void openExternal(String url) {
        android.net.Uri u = WebHost.safeExternalUri(url);
        if (u == null) return;
        collapse();
        try { ctx.startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {}
    }
    @Override public Voice voice() {
        if (voice == null) voice = new Voice(this, web);
        return voice;
    }
    @Override public void requestPermissions(String[] perms, int code) {
        collapse();
        ctx.startActivity(new Intent(ctx, MainActivity.class).putExtra("askPermissions", perms).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    @Override public void reloadWhenReady() { if (web != null) web.reload(); }
    @Override public void minimize() { runOnUi(new Runnable() { @Override public void run() { collapse(); } }); }
    @Override public void openApp() {
        runOnUi(new Runnable() {
            @Override public void run() {
                collapse();
                ctx.startActivity(new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        });
    }
    @Override public void setBadge(final String kind) {
        runOnUi(new Runnable() {
            @Override public void run() {
                if (dot == null || expanded) return;
                if (kind == null || kind.isEmpty()) { dot.setVisibility(View.GONE); return; }
                GradientDrawable d = (GradientDrawable) dot.getBackground();
                d.setColor(Color.parseColor("input".equals(kind) ? "#F59E0B" : "#10B981"));
                dot.setVisibility(View.VISIBLE);
                // a question or approval brings the chat up by itself
                if ("input".equals(kind) && !appFront) expand();
            }
        });
    }
    @Override public boolean isBubble() { return true; }
}
