package com.navree.openmuse;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.webkit.WebView;

import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.Conversation;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.MetaClient;

import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The app's one agent, shared by the app, the bubble and the side-button
 * assistant. Fans agent events out to every open page, keeps the phone
 * awake while a task runs, and tracks spending.
 */
final class Brain implements Agent.Listener {
    private static Brain instance;
    private static final Handler main = new Handler(Looper.getMainLooper());

    final Context ctx;
    final Conversation.Store store;
    final Agent agent;
    private final List<WebView> pages = new CopyOnWriteArrayList<>();
    private double taskCost;
    private boolean taskAssistant;
    private PowerManager.WakeLock wake;
    volatile String lastPhase = "idle";
    volatile String lastSummary = "";
    volatile int lastStep;

    static synchronized Brain get(Context c) {
        if (instance == null) instance = new Brain(c.getApplicationContext());
        return instance;
    }

    static Brain peek() { return instance; }

    private Brain(Context c) {
        ctx = c;
        store = new Conversation.Store(new File(c.getFilesDir(), "conversations"));
        int n = store.recoverInterrupted();
        if (n > 0) AppLog.i("agent: marked " + n + " interrupted task(s)");
        agent = new Agent(store, new Phone(c), this);
    }

    // ----------------------------------------------------------------- pages

    void attach(WebView w) { if (!pages.contains(w)) pages.add(w); }

    void detach(WebView w) { pages.remove(w); }

    void broadcast(JSONObject ev) {
        String json = ev.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");
        final String js = "window.museEvent&&window.museEvent(" + json + ")";
        main.post(() -> {
            for (WebView w : pages) {
                try { w.evaluateJavascript(js, null); } catch (Exception e) { pages.remove(w); }
            }
        });
    }

    // ------------------------------------------------------------------ tasks

    /** Starts a task. Returns {"id": ...} or {"error": ..., "code": ...}. */
    String send(String convId, String text, boolean assistant) {
        try {
            if (agent.busy()) return J.o("error", "OpenMuse is already working on something. Stop it first.", "code", "busy").toString();
            PhoneTools.stopped = false; // a new request from the user is consent to act again
            PhoneTools.allowAllUntil = Math.min(PhoneTools.allowAllUntil, System.currentTimeMillis() + 30 * 60 * 1000);
            taskCost = 0;
            taskAssistant = assistant;
            Agent.Config cfg = Prefs.config(ctx, assistant);
            String id = agent.start(convId, text, cfg);
            holdAwake(true);
            MuseService.start(ctx);
            return J.o("id", id).toString();
        } catch (IllegalArgumentException e) {
            return J.o("error", "Type something first.", "code", "empty").toString();
        } catch (Exception e) {
            return J.o("error", String.valueOf(e.getMessage()), "code", "error").toString();
        }
    }

    void stop() { agent.stop(); }

    @Override public void onEvent(JSONObject ev) {
        String type = ev.optString("type");
        switch (type) {
            case "state":
                lastPhase = ev.optString("phase");
                lastStep = ev.optInt("step");
                Bubble.setBusy(ev.optBoolean("busy"));
                MuseService.refresh();
                if (!ev.optBoolean("busy")) holdAwake(false);
                break;
            case "item": {
                JSONObject it = ev.optJSONObject("item");
                if (it != null && "tool".equals(it.optString("k"))) { lastSummary = it.optString("summary"); MuseService.refresh(); }
                break;
            }
            case "usage":
                double total = ev.optDouble("cost", 0);
                Prefs.addSpend(ctx, total - taskCost);
                taskCost = total;
                break;
            case "settings":
                Prefs.saveModelIds(ctx, ev.optString("sparkId"), ev.optString("wonderId"));
                break;
            case "done":
                holdAwake(false);
                if (!taskAssistant && !MainActivity.inFront && !Bubble.running()) {
                    MuseService s = MuseService.get();
                    if (s != null) s.notifyAttention(ev.optBoolean("ok") ? "OpenMuse is done" : "OpenMuse stopped", firstLine(ev.optString("text")));
                }
                break;
        }
        broadcast(ev);
    }

    private static String firstLine(String s) {
        s = s.replaceAll("[*_#`>]", "").trim();
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    /** Keeps the CPU (and network) awake while a task runs; the screen is up to the user. */
    private synchronized void holdAwake(boolean on) {
        try {
            if (on && (wake == null || !wake.isHeld())) {
                PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "openmuse:task");
                wake.acquire(30 * 60 * 1000L);
            } else if (!on && wake != null) {
                if (wake.isHeld()) wake.release();
                wake = null;
            }
        } catch (Exception e) {
            AppLog.i("wake lock: " + e);
        }
    }

    // ------------------------------------------------------------- models

    /** Checks the key and finds the current Spark/Wonder ids; answers with a "models" event. */
    void testKey() {
        new Thread(() -> {
            JSONObject ev = J.o("type", "models");
            try {
                MetaClient m = new MetaClient(Prefs.prefs(ctx).getString("baseUrl", MetaClient.DEFAULT_BASE), Prefs.apiKey(ctx));
                List<String> ids = m.listModels();
                String spark = Agent.pickModel(ids, "spark"), wonder = Agent.pickModel(ids, "wonder");
                Prefs.saveModelIds(ctx, spark, wonder);
                J.put(ev, "ok", true);
                J.put(ev, "models", new org.json.JSONArray(ids));
                J.put(ev, "spark", spark == null ? "" : spark);
                J.put(ev, "wonder", wonder == null ? "" : wonder);
                J.put(ev, "message", "Connected. " + (spark != null ? "Spark: " + spark + ". " : "No Muse Spark model found. ")
                        + (wonder != null ? "Wonder: " + wonder + "." : "No Muse Wonder model found for this key."));
            } catch (MetaClient.ApiException e) {
                J.put(ev, "ok", false);
                J.put(ev, "code", e.code);
                J.put(ev, "message", e.getMessage());
            } catch (Exception e) {
                J.put(ev, "ok", false);
                J.put(ev, "message", String.valueOf(e.getMessage()));
            }
            AppLog.i("models: " + ev.optString("message"));
            broadcast(ev);
            broadcast(J.o("type", "settings"));
        }, "openmuse-models").start();
    }

    /** Verifies Sarvam AI / sarvam-translate credentials and broadcasts a "sarvam" event. */
    void testSarvamKey() {
        new Thread(() -> {
            JSONObject res = Prefs.sarvamClient(ctx).verify();
            J.put(res, "type", "sarvam");
            AppLog.i("sarvam: " + res.optString("message"));
            broadcast(res);
            broadcast(J.o("type", "settings"));
        }, "openmuse-sarvam").start();
    }
}
