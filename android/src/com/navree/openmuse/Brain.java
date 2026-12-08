package com.navree.openmuse;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.webkit.WebView;

import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.AudioUtil;
import com.navree.openmuse.core.Conversation;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.MetaClient;
import com.navree.openmuse.core.TurnTaking;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The app's one agent, shared by the app, the bubble and the side-button
 * assistant. Fans agent & live-translation events out to every open page,
 * keeps the phone awake while a task runs, and tracks spending.
 */
final class Brain implements Agent.Listener {
    private static Brain instance;
    private static final Handler main = new Handler(Looper.getMainLooper());

    final Context ctx;
    final Conversation.Store store;
    final Agent agent;
    private final List<WebView> pages = new CopyOnWriteArrayList<>();
    private final AtomicInteger trGen = new AtomicInteger(0);
    private volatile MetaClient activeTranslator;
    private volatile boolean minimalEffortUnsupported;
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

    // --------------------------------------------------- Live Real-Time Translator

    void cancelTranslate() {
        trGen.incrementAndGet();
        MetaClient mc = activeTranslator;
        if (mc != null) {
            try { mc.cancel(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Streams natural Indian ⇄ English translation token-by-token via Muse Spark.
     * Auto-detects direction when sourceLang is "auto":
     *   - If input is Indic script or Hinglish -> translates into natural clear English ("en-IN").
     *   - If input is English -> translates into the chosen Indian language (e.g. "hi-IN", "pa-IN", "ta-IN").
     */
    void translateLive(final String reqId, final String rawText, final String sourceLang, final String targetLang) {
        final String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            broadcast(J.o("type", "translate-done", "reqId", reqId, "ok", false, "error", "Say or type something first."));
            return;
        }
        cancelTranslate();
        final int myGen = trGen.incrementAndGet();

        String partner = AudioUtil.normalizeLanguage(targetLang, Prefs.translateLang(ctx));
        if (partner.startsWith("en")) partner = Prefs.translateLang(ctx);

        final String resolvedSrc;
        final String resolvedTgt;
        if (sourceLang == null || sourceLang.trim().isEmpty() || "auto".equalsIgnoreCase(sourceLang.trim())) {
            String det = TurnTaking.detectLanguageHint(text, "en-IN");
            if ("hi-IN".equals(det) && ("mr-IN".equals(partner) || "ne-IN".equals(partner))) {
                det = partner;
            }
            if (det.startsWith("en")) {
                resolvedSrc = "en-IN";
                resolvedTgt = partner;
            } else {
                resolvedSrc = det;
                resolvedTgt = "en-IN";
            }
        } else {
            resolvedSrc = AudioUtil.normalizeLanguage(sourceLang, "hi-IN");
            String explicitTgt = AudioUtil.normalizeLanguage(targetLang, resolvedSrc.startsWith("en") ? partner : "en-IN");
            resolvedTgt = explicitTgt.equals(resolvedSrc) ? (resolvedSrc.startsWith("en") ? partner : "en-IN") : explicitTgt;
        }

        broadcast(J.o("type", "translate-start", "reqId", reqId,
                "sourceLang", resolvedSrc, "targetLang", resolvedTgt));

        final String key = Prefs.apiKey(ctx);
        if (key.isEmpty()) {
            broadcast(J.o("type", "translate-done", "reqId", reqId, "ok", false, "code", "no_key",
                    "sourceLang", resolvedSrc, "targetLang", resolvedTgt,
                    "error", "Add your Meta API key in Setup to stream live AI translation. (Tap Speak on any phrase to hear offline Indian Neural Voice right now!)"));
            return;
        }

        new Thread(new Runnable() {
            @Override public void run() {
                MetaClient mc = new MetaClient(Prefs.baseUrl(ctx), key);
                mc.readTimeoutMs = 45000;
                activeTranslator = mc;
                try {
                    String model = Prefs.prefs(ctx).getString("sparkId", "muse-spark-1.3");
                    String srcName = AudioUtil.languageName(resolvedSrc);
                    String tgtName = AudioUtil.languageName(resolvedTgt);
                    String scriptRule;
                    if ("hi-IN".equals(resolvedTgt) || "mr-IN".equals(resolvedTgt) || "ne-IN".equals(resolvedTgt)) {
                        scriptRule = "Write in natural spoken Devanagari script (keep everyday tech/brand words like WhatsApp, Metro, UPI, OTP natural so spoken voice sounds effortless).";
                    } else if (!resolvedTgt.startsWith("en")) {
                        scriptRule = "Write in natural spoken native " + tgtName + " script so spoken voice pronounces every word authentically.";
                    } else {
                        scriptRule = "Write in warm, natural, everyday conversational English.";
                    }
                    String sys = "You are OpenMuse Live Interpreter, translating between Indian speakers and English in real time.\n"
                            + "Translate the user's utterance from " + srcName + " (including code-mixed Hinglish/Indic) into natural spoken " + tgtName + ".\n"
                            + "Rules:\n"
                            + "- Output ONLY the translated sentence(s) — zero quotes, zero labels, zero explanations, zero markdown.\n"
                            + "- Sound genuinely human and Indian in rhythm and meaning, never stiff textbook literalism.\n"
                            + "- " + scriptRule;

                    JSONArray msgs = new JSONArray()
                            .put(J.o("role", "system", "content", sys))
                            .put(J.o("role", "user", "content", text));

                    MetaClient.StreamListener listener = new MetaClient.StreamListener() {
                        @Override public void onText(String delta) {
                            if (trGen.get() != myGen || delta == null || delta.isEmpty()) return;
                            broadcast(J.o("type", "translate-delta", "reqId", reqId, "delta", delta,
                                    "sourceLang", resolvedSrc, "targetLang", resolvedTgt));
                        }
                        @Override public void onThinking() {}
                        @Override public void onToolCallStart(int index, String name) {}
                    };

                    MetaClient.Completion comp;
                    try {
                        JSONObject body = J.o("model", model, "messages", msgs, "stream", true);
                        if (!minimalEffortUnsupported) J.put(body, "reasoning_effort", "minimal");
                        comp = mc.complete(body, listener);
                    } catch (MetaClient.ApiException ae) {
                        if ("bad_request".equals(ae.code) && !minimalEffortUnsupported) {
                            minimalEffortUnsupported = true;
                            comp = mc.complete(J.o("model", model, "messages", msgs, "stream", true), listener);
                        } else {
                            throw ae;
                        }
                    }

                    if (trGen.get() != myGen) return;
                    String full = comp.text.toString().trim();
                    broadcast(J.o("type", "translate-done", "reqId", reqId, "ok", true,
                            "text", full, "sourceLang", resolvedSrc, "targetLang", resolvedTgt));
                } catch (MetaClient.ApiException ae) {
                    if (trGen.get() != myGen || "cancelled".equals(ae.code)) return;
                    broadcast(J.o("type", "translate-done", "reqId", reqId, "ok", false,
                            "code", ae.code, "error", ae.getMessage(),
                            "sourceLang", resolvedSrc, "targetLang", resolvedTgt));
                } catch (Throwable t) {
                    if (trGen.get() != myGen) return;
                    broadcast(J.o("type", "translate-done", "reqId", reqId, "ok", false,
                            "error", t.getMessage() == null ? t.toString() : t.getMessage(),
                            "sourceLang", resolvedSrc, "targetLang", resolvedTgt));
                } finally {
                    if (activeTranslator == mc) activeTranslator = null;
                }
            }
        }, "openmuse-translate").start();
    }

    // ------------------------------------------------------------- models

    /** Checks the key and finds the current Spark/Wonder/Voice ids; answers with a "models" event. */
    void testKey() {
        new Thread(() -> {
            JSONObject ev = J.o("type", "models");
            try {
                MetaClient m = new MetaClient(Prefs.baseUrl(ctx), Prefs.apiKey(ctx));
                List<String> ids = m.listModels();
                String spark = Agent.pickModel(ids, "spark");
                String wonder = Agent.pickModel(ids, "wonder");
                String voice = Agent.pickModel(ids, "voice");
                Prefs.saveModelIds(ctx, spark, wonder, voice);
                Voice.resetMuseAsrFlag();
                J.put(ev, "ok", true);
                J.put(ev, "models", new org.json.JSONArray(ids));
                J.put(ev, "spark", spark == null ? "" : spark);
                J.put(ev, "wonder", wonder == null ? "" : wonder);
                J.put(ev, "voice", voice == null ? "" : voice);
                J.put(ev, "message", "Connected. "
                        + (spark != null ? "Spark: " + spark + ". " : "No Muse Spark model found. ")
                        + (wonder != null ? "Wonder: " + wonder + "." : "No Muse Wonder model found.")
                        + (voice != null ? " Voice: " + voice + "." : ""));
            } catch (MetaClient.ApiException e) {
                J.put(ev, "ok", false);
                J.put(ev, "code", e.code);
                J.put(ev, "message", e.getMessage());
            } catch (Throwable e) {
                J.put(ev, "ok", false);
                J.put(ev, "message", String.valueOf(e.getMessage()));
            }
            AppLog.i("models: " + ev.optString("message"));
            broadcast(ev);
            broadcast(J.o("type", "settings"));
        }, "openmuse-models").start();
    }
}
