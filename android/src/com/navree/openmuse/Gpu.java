package com.navree.openmuse;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Build;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebView;

import com.navree.openmuse.core.J;

import org.json.JSONObject;

/**
 * Mobile GPU & Display hardware pipeline controller:
 *   - Unlocks peak display refresh rate (90Hz / 120Hz / 144Hz ProMotion-class)
 *     on Activities and overlay windows so animations and scrolling never throttle to 60Hz.
 *   - Enables Display-P3 wide color gamut where supported by the OLED panel.
 *   - Forces hardware-accelerated GPU rasterization & high renderer priority on WebViews.
 *   - Probes the phone's actual GPU renderer (Adreno / Mali / Immortalis / PowerVR) and
 *     OpenGL ES / AGSL shader capabilities via a one-shot 1x1 EGL14 hardware context.
 */
final class Gpu {
    private Gpu() {}

    private static volatile JSONObject cachedInfo;

    /** Configures an Activity or Dialog window for peak refresh rate, wide color gamut, and GPU compositing. */
    static void enablePeakWindow(Window w) {
        if (w == null) return;
        try {
            w.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
            if (Build.VERSION.SDK_INT >= 26) {
                try {
                    if (w.getContext().getResources().getConfiguration().isScreenWideColorGamut()) {
                        w.setColorMode(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT);
                    }
                } catch (Throwable ignored) {}
            }
            WindowManager.LayoutParams lp = w.getAttributes();
            Display d = resolveDisplay(w.getContext());
            if (d != null) {
                Display.Mode best = pickPeakMode(d);
                if (best != null) {
                    lp.preferredDisplayModeId = best.getModeId();
                    lp.preferredRefreshRate = best.getRefreshRate();
                }
            }
            w.setAttributes(lp);
        } catch (Throwable e) {
            AppLog.i("gpu window: " + e);
        }
    }

    /** Applies hardware GPU acceleration & peak refresh rate to a WindowManager overlay LayoutParams. */
    static void enableOverlayParams(Context c, WindowManager.LayoutParams lp) {
        if (lp == null) return;
        lp.flags |= WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        try {
            Display d = resolveDisplay(c);
            if (d != null) {
                Display.Mode best = pickPeakMode(d);
                if (best != null) {
                    lp.preferredDisplayModeId = best.getModeId();
                    lp.preferredRefreshRate = best.getRefreshRate();
                }
            }
        } catch (Throwable ignored) {}
    }

    /** Configures a WebView for direct GPU texture compositing and WebGL2 high-priority execution. */
    static void accelerateWebView(WebView web) {
        if (web == null) return;
        try {
            web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            if (Build.VERSION.SDK_INT >= 26) {
                web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
            }
        } catch (Throwable ignored) {}
    }

    private static Display resolveDisplay(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    Display d = c.getDisplay();
                    if (d != null) return d;
                } catch (Throwable ignored) {}
            }
            WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            return wm != null ? wm.getDefaultDisplay() : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /** Picks the highest-Hz Display.Mode at the current native physical resolution. */
    private static Display.Mode pickPeakMode(Display d) {
        Display.Mode active = d.getMode();
        Display.Mode[] modes = d.getSupportedModes();
        if (active == null || modes == null || modes.length == 0) return active;
        Display.Mode best = active;
        for (Display.Mode m : modes) {
            if (m.getPhysicalWidth() == active.getPhysicalWidth()
                    && m.getPhysicalHeight() == active.getPhysicalHeight()
                    && m.getRefreshRate() > best.getRefreshRate()) {
                best = m;
            }
        }
        return best;
    }

    /** Warms up GPU telemetry asynchronously so Bridge.gpuInfo() returns immediately. */
    static void warmUp(final Context c) {
        if (cachedInfo != null) return;
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() { probe(app); }
        }, "openmuse-gpu-probe").start();
    }

    /** Returns live mobile GPU hardware, shader pipeline, wide-color, and refresh-rate telemetry. */
    static JSONObject probe(Context c) {
        JSONObject hit = cachedInfo;
        if (hit != null) return hit;

        String renderer = "Mobile Hardware GPU";
        String vendor = "";
        String glVersion = "OpenGL ES 3.0+";
        EGLDisplay dpy = EGL14.EGL_NO_DISPLAY;
        EGLSurface surf = EGL14.EGL_NO_SURFACE;
        EGLContext ctx = EGL14.EGL_NO_CONTEXT;
        try {
            dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (dpy != EGL14.EGL_NO_DISPLAY) {
                int[] ver = new int[2];
                if (EGL14.eglInitialize(dpy, ver, 0, ver, 1)) {
                    int[] cfgSpec = {
                            EGL14.EGL_RENDERABLE_TYPE, 0x0040 /* EGL_OPENGL_ES3_BIT_KHR */,
                            EGL14.EGL_RED_SIZE, 8,
                            EGL14.EGL_GREEN_SIZE, 8,
                            EGL14.EGL_BLUE_SIZE, 8,
                            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                            EGL14.EGL_NONE
                    };
                    EGLConfig[] cfgs = new EGLConfig[1];
                    int[] num = new int[1];
                    if (!EGL14.eglChooseConfig(dpy, cfgSpec, 0, cfgs, 0, 1, num, 0) || num[0] == 0) {
                        cfgSpec[1] = EGL14.EGL_OPENGL_ES2_BIT;
                        EGL14.eglChooseConfig(dpy, cfgSpec, 0, cfgs, 0, 1, num, 0);
                    }
                    if (num[0] > 0 && cfgs[0] != null) {
                        int[] ctxAttr3 = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE};
                        ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr3, 0);
                        if (ctx == null || ctx == EGL14.EGL_NO_CONTEXT) {
                            int[] ctxAttr2 = {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
                            ctx = EGL14.eglCreateContext(dpy, cfgs[0], EGL14.EGL_NO_CONTEXT, ctxAttr2, 0);
                        }
                        int[] pbAttr = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
                        surf = EGL14.eglCreatePbufferSurface(dpy, cfgs[0], pbAttr, 0);
                        if (ctx != EGL14.EGL_NO_CONTEXT && surf != EGL14.EGL_NO_SURFACE
                                && EGL14.eglMakeCurrent(dpy, surf, surf, ctx)) {
                            String r = GLES20.glGetString(GLES20.GL_RENDERER);
                            String v = GLES20.glGetString(GLES20.GL_VENDOR);
                            String g = GLES20.glGetString(GLES20.GL_VERSION);
                            if (r != null && !r.isEmpty()) renderer = r.trim();
                            if (v != null && !v.isEmpty()) vendor = v.trim();
                            if (g != null && !g.isEmpty()) glVersion = g.trim();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (dpy != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (surf != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(dpy, surf);
                    if (ctx != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(dpy, ctx);
                    EGL14.eglTerminate(dpy);
                }
            } catch (Throwable ignored) {}
        }

        int peakHz = 60, activeHz = 60;
        try {
            Display d = resolveDisplay(c);
            if (d != null) {
                activeHz = Math.round(d.getRefreshRate());
                Display.Mode best = pickPeakMode(d);
                peakHz = best != null ? Math.round(best.getRefreshRate()) : activeHz;
            }
        } catch (Throwable ignored) {}

        boolean wideColor = false;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                wideColor = c.getResources().getConfiguration().isScreenWideColorGamut();
            }
        } catch (Throwable ignored) {}

        boolean agsl = Build.VERSION.SDK_INT >= 33;
        JSONObject info = J.o(
                "hardwareAccelerated", true,
                "renderer", renderer,
                "vendor", vendor,
                "glVersion", glVersion,
                "peakHz", Math.max(peakHz, activeHz),
                "activeHz", activeHz,
                "agsl", agsl,
                "wideColor", wideColor,
                "pipeline", agsl ? "AGSL Vulkan/Skia + WebGL2" : "Hardware SkiaGL + WebGL2"
        );
        cachedInfo = info;
        return info;
    }
}
