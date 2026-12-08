package com.navree.openmuse;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;

import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.SarvamClient;

import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Entry point for phone tools: steps our overlays aside, then runs the tool. */
final class Phone implements Agent.Phone {
    // tools that only inspect state without touching or photographing the screen
    private static final Set<String> LOOK = new HashSet<>(Arrays.asList(
            "status", "read_screen", "wait_for", "list_apps", "notifications", "clipboard", "log", "media", "unlock", "translate_text"));

    private final Context ctx;

    Phone(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    /** The agent's tool names → PhoneTools' names. */
    @Override public JSONObject call(String tool, JSONObject args) {
        if ("translate_text".equals(tool)) return translateText(ctx, args);
        String t = tool.equals("phone_status") ? "status" : tool.equals("back_to_openmuse") ? "back_to_app" : tool;
        try {
            return call(ctx, new JSONObject().put("tool", t).put("args", args));
        } catch (Exception e) {
            try { return new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); } catch (Exception x) { return new JSONObject(); }
        }
    }

    static JSONObject translateText(Context c, JSONObject args) {
        JSONObject a = args == null ? new JSONObject() : args;
        String text = a.optString("text", "").trim();
        String tgt = a.optString("target_language", "hi-IN").trim();
        String src = a.optString("source_language", "auto").trim();
        String style = a.optString("style", "code-mixed").trim();
        if (text.isEmpty()) return J.o("ok", false, "error", "Missing text to translate.");

        SarvamLocalGpu gpu = SarvamLocalGpu.get(c);
        SarvamClient sc = Prefs.sarvamClient(c);

        // 1. On-Device Mobile GPU Sarvam-Translate inference when local GPU model is downloaded & preferred (or cloud key unset)
        if (gpu.isReady() && (Prefs.preferLocalGpuTranslate(c) || (!sc.hasKey() && !sc.hasOpenWeights()))) {
            try {
                SarvamClient.TranslateResult r = gpu.translate(text, src, tgt, style);
                return J.o("ok", true, "translated", r.text, "target_language", r.targetLanguageCode,
                        "source_language", r.sourceLanguageCode, "model", r.model, "onDeviceGpu", true);
            } catch (Exception gpuErr) {
                AppLog.i("local-gpu translate fallback: " + gpuErr.getMessage());
            }
        }

        // 2. Cloud Sarvam-Translate / Mayura API or self-hosted sarvamai/sarvam-translate endpoint
        if (sc.hasKey() || sc.hasOpenWeights()) {
            try {
                SarvamClient.TranslateResult r = sc.translate(text, src, tgt, style);
                return J.o("ok", true, "translated", r.text, "target_language", r.targetLanguageCode,
                        "source_language", r.sourceLanguageCode, "model", r.model);
            } catch (Exception e) {
                AppLog.i("translate_text cloud err: " + e.getMessage());
                if (gpu.isReady()) {
                    try {
                        SarvamClient.TranslateResult r = gpu.translate(text, src, tgt, style);
                        return J.o("ok", true, "translated", r.text, "target_language", r.targetLanguageCode,
                                "source_language", r.sourceLanguageCode, "model", r.model, "onDeviceGpu", true);
                    } catch (Exception ignored) {}
                }
            }
        }

        String langName = SarvamClient.languageName(tgt);
        return J.o("ok", true, "fallback", true, "target_language", SarvamClient.normalizeLanguage(tgt, "hi-IN"),
                "note", "Local Sarvam GPU model or Sarvam API key is not downloaded/configured yet — translate directly into natural, everyday " + langName + " (" + style + ") yourself.");
    }

    /** A short line about the phone for the start of each task. */
    @Override public String context() {
        StringBuilder sb = new StringBuilder();
        Hands h = Hands.get();
        if (h == null) {
            sb.append("phone control is OFF (tools that read or touch the screen will fail; ask the user to turn it on in OpenMuse → Setup)");
        } else {
            String fg = h.foregroundPackage == null ? "" : h.foregroundPackage;
            if (fg.isEmpty() || fg.equals(ctx.getPackageName()) || MainActivity.inFront) {
                sb.append("app in front: OpenMuse itself (use open_app or press_key home to switch to the app you need)");
            } else {
                sb.append("app in front: ").append(PhoneTools.appLabel(ctx, fg));
            }
        }
        KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        if (km != null) sb.append("; locked: ").append(km.isKeyguardLocked() ? "yes" : "no");
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) sb.append("; screen off");
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            sb.append("; battery ").append(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)).append('%');
        } catch (Exception ignored) {}
        if (AssistSession.showing() || AssistActivity.showing()) {
            sb.append("; the user is talking to you through the side-button assistant");
        }
        return sb.toString();
    }

    static JSONObject call(Context c, JSONObject req) {
        String tool = req.optString("tool");
        boolean stepAside = !LOOK.contains(tool);
        if (stepAside) {
            AssistActivity.collapseForAction();
            Bubble.beginAction();
            AssistSession.beginAction();
            if ("screenshot".equals(tool)) {
                try { Thread.sleep(140); } catch (InterruptedException ignored) {}
            }
        }
        try {
            return PhoneTools.call(c, req);
        } finally {
            if (stepAside) {
                AssistSession.endActionNow();
                Bubble.endActionNow();
            }
        }
    }

    /** Whether the user switched OpenMuse phone control on in Accessibility settings. */
    static boolean enabledInSettings(Context c) {
        String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(list)) return false;
        ComponentName me = new ComponentName(c, Hands.class);
        for (String s : list.split(":")) {
            if (me.equals(ComponentName.unflattenFromString(s))) return true;
        }
        return false;
    }

    /** {on, enabledInSettings, policy, stopped, log} for the Setup screen. */
    static JSONObject state(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("on", Hands.get() != null);
            o.put("enabledInSettings", enabledInSettings(c));
            o.put("policy", PhoneTools.policy(c));
            o.put("stopped", PhoneTools.stopped);
            o.put("log", PhoneTools.log());
        } catch (Exception ignored) {}
        return o;
    }
}
