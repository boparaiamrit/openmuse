package com.navree.openmuse;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Build;
import android.view.Choreographer;
import android.view.View;
import android.widget.FrameLayout;

/**
 * Hardware-GPU floating bubble ring:
 *   - Android 13+ (API 33+): executes a native AGSL RuntimeShader directly on
 *     Android's Vulkan / OpenGL RenderThread (Metal-class per-pixel SDF ring,
 *     anisotropic titanium bevel & smooth exponential halo — zero CPU blur!).
 *   - Android 8–12 (API 26–32): uses View.LAYER_TYPE_HARDWARE with GPU
 *     SweepGradient + multi-stop RadialGradient bloom (never LAYER_TYPE_SOFTWARE).
 *   - Driven by Choreographer display VSync at full 90Hz / 120Hz when busy.
 */
class RingView extends FrameLayout implements Choreographer.FrameCallback {
    // AGSL fragment shader (Android 13+ Vulkan/Skia GPU pipeline). Zero purple.
    private static final String AGSL_RING =
            "uniform float2 uRes;\n" +
            "uniform float uTime;\n" +
            "uniform float uBusy;\n" +
            "uniform float uDp;\n" +
            "half4 main(float2 fragCoord) {\n" +
            "  float2 c = uRes * 0.5;\n" +
            "  float2 p = fragCoord - c;\n" +
            "  float dist = length(p);\n" +
            "  float rCore = min(uRes.x, uRes.y) * 0.5 - 11.0 * uDp;\n" +
            "  float rRing = rCore + 1.5 * uDp;\n" +
            "  float ang = atan(p.y, p.x) - uTime * (0.65 + 2.1 * uBusy);\n" +
            "  float t = fract(ang / 6.2831853);\n" +
            "  half3 amber = half3(0.961, 0.620, 0.043);\n" +
            "  half3 gold  = half3(0.992, 0.902, 0.541);\n" +
            "  half3 emer  = half3(0.063, 0.725, 0.506);\n" +
            "  half3 cyan  = half3(0.220, 0.741, 0.973);\n" +
            "  half3 ringCol = t < 0.28 ? mix(amber, gold, t / 0.28)\n" +
            "                : t < 0.55 ? mix(gold, emer, (t - 0.28) / 0.27)\n" +
            "                : t < 0.80 ? mix(emer, cyan, (t - 0.55) / 0.25)\n" +
            "                           : mix(cyan, amber, (t - 0.80) / 0.20);\n" +
            "  float ringD = abs(dist - rRing);\n" +
            "  float stroke = smoothstep(1.65 * uDp, 0.35 * uDp, ringD);\n" +
            "  float halo = exp(-ringD / ((3.2 + 2.6 * uBusy) * uDp)) * (0.34 + 0.32 * uBusy);\n" +
            "  float disc = smoothstep(rCore + 0.8 * uDp, rCore - 0.8 * uDp, dist);\n" +
            "  float bevel = smoothstep(2.2 * uDp, 0.0, abs(dist - (rCore - 0.9 * uDp))) * 0.14;\n" +
            "  half3 base = half3(0.067, 0.075, 0.094) + half3(bevel);\n" +
            "  half3 rgb = base * disc + ringCol * (stroke + halo * (1.0 - disc * 0.55));\n" +
            "  float alpha = clamp(disc + stroke + halo, 0.0, 1.0);\n" +
            "  return half4(rgb * alpha, alpha);\n" +
            "}\n";

    private static final int[] COLORS = {
            Color.parseColor("#F59E0B"),
            Color.parseColor("#FDE68A"),
            Color.parseColor("#10B981"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#F59E0B")
    };

    private final Paint core = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint agslPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private SweepGradient sweep;
    private Object runtimeShader; // RuntimeShader on API 33+
    private final float density;
    private boolean busy;
    private boolean running;
    private long startNanos;
    private float angle;

    RingView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
        core.setColor(Color.parseColor("#111318"));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.6f * density);
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeWidth(7.5f * density);
        halo.setAlpha(72);

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                RuntimeShader rs = new RuntimeShader(AGSL_RING);
                rs.setFloatUniform("uDp", density);
                rs.setFloatUniform("uBusy", 0f);
                rs.setFloatUniform("uTime", 0f);
                agslPaint.setShader(rs);
                runtimeShader = rs;
            } catch (Throwable e) {
                runtimeShader = null;
            }
        }
    }

    float coreRadius() { return Math.min(getWidth(), getHeight()) / 2f - 11f * density; }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null) {
            ((RuntimeShader) runtimeShader).setFloatUniform("uRes", (float) w, (float) h);
        }
        sweep = new SweepGradient(w / 2f, h / 2f, COLORS, null);
        ring.setShader(sweep);
        float cx = w / 2f, cy = h / 2f, r = Math.max(8f, Math.min(w, h) / 2f);
        halo.setShader(new RadialGradient(cx, cy, r,
                new int[]{0x00F59E0B, 0x55F59E0B, 0x3810B981, 0x00000000},
                new float[]{0.48f, 0.74f, 0.88f, 1.0f}, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null) {
            c.drawRect(0, 0, w, h, agslPaint);
            super.onDraw(c);
            return;
        }
        float cx = w / 2f, cy = h / 2f, r = coreRadius();
        if (sweep != null) {
            m.setRotate(angle, cx, cy);
            sweep.setLocalMatrix(m);
        }
        c.drawCircle(cx, cy, r + 2.2f * density, halo);
        c.drawCircle(cx, cy, r, core);
        c.drawCircle(cx, cy, r + 1.4f * density, ring);
        super.onDraw(c);
    }

    @Override public void doFrame(long frameTimeNanos) {
        if (!running) return;
        if (startNanos == 0L) startNanos = frameTimeNanos;
        float sec = (frameTimeNanos - startNanos) / 1_000_000_000f;
        angle = (sec * 255f) % 360f;
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null) {
            RuntimeShader rs = (RuntimeShader) runtimeShader;
            rs.setFloatUniform("uTime", sec);
            rs.setFloatUniform("uBusy", busy ? 1f : 0f);
        }
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    void setBusy(boolean on) {
        busy = on;
        halo.setAlpha(on ? 132 : 72);
        if (Build.VERSION.SDK_INT >= 33 && runtimeShader != null) {
            ((RuntimeShader) runtimeShader).setFloatUniform("uBusy", on ? 1f : 0f);
        }
        if (on && !running) {
            running = true;
            startNanos = 0L;
            Choreographer.getInstance().postFrameCallback(this);
        } else if (!on && running) {
            running = false;
            Choreographer.getInstance().removeFrameCallback(this);
            invalidate();
        } else {
            invalidate();
        }
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
        super.onDetachedFromWindow();
    }
}
