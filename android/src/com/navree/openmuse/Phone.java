package com.navree.openmuse;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;

import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.AudioUtil;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.MetaClient;

import org.json.JSONArray;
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
        String tgt = AudioUtil.normalizeLanguage(a.optString("target_language", "hi-IN").trim(), "hi-IN");
        String src = a.optString("source_language", "auto").trim();
        String style = a.optString("style", "colloquial").trim();
        if (text.isEmpty()) return J.o("ok", false, "error", "Missing text to translate.");

        String key = Prefs.apiKey(c);
        String tgtName = AudioUtil.languageName(tgt);
        if (key.isEmpty()) {
            return J.o("ok", true, "fallback", true, "target_language", tgt,
                    "note", "Translate directly into natural, everyday " + tgtName + " (" + style + ").");
        }
        try {
            MetaClient mc = new MetaClient(Prefs.baseUrl(c), key);
            String model = Prefs.prefs(c).getString("sparkId", "muse-spark-1.3");
            String srcClause = (src.isEmpty() || "auto".equalsIgnoreCase(src))
                    ? "the source language"
                    : AudioUtil.languageName(src);
            String sys = "Translate from " + srcClause + " into natural, authentic Indian " + tgtName
                    + " (" + style + " tone). Output ONLY the translated text without quotes or explanation.";
            JSONArray msgs = new JSONArray()
                    .put(J.o("role", "system", "content", sys))
                    .put(J.o("role", "user", "content", text));
            MetaClient.Completion comp = mc.complete(J.o("model", model, "messages", msgs, "stream", false), null);
            String out = comp.text.toString().trim();
            if (!out.isEmpty()) {
                return J.o("ok", true, "translated", out, "target_language", tgt, "model", model);
            }
        } catch (Throwable t) {
            AppLog.i("translate_text tool fallback: " + t.getMessage());
        }
        return J.o("ok", true, "fallback", true, "target_language", tgt,
                "note", "Translate directly into natural, everyday " + tgtName + " (" + style + ").");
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
