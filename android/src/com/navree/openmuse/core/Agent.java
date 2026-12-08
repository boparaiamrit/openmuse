package com.navree.openmuse.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The agent loop: sends the conversation to Muse Spark or Muse Wonder,
 * runs the phone tools the model asks for, feeds results back, and repeats
 * until the model answers. Handles streaming, retries, model fallback,
 * context pruning, loop detection, step and spending limits, cancellation
 * and a per-step journal. Pure Java: the phone is behind {@link Phone}.
 */
public final class Agent {

    /** Runs one phone tool. Returns the tool's JSON result ({error} on failure). */
    public interface Phone {
        JSONObject call(String tool, JSONObject args);
        /** A short line about the phone right now (app in front, locked...), or "". */
        String context();
    }

    /** Receives UI events (see docs/bridge.md). Called on the agent thread. */
    public interface Listener {
        void onEvent(JSONObject ev);
    }

    /** Everything one task needs to know. */
    public static final class Config {
        public String apiKey = "";
        public String baseUrl = MetaClient.DEFAULT_BASE;
        public String mode = "spark"; // spark | wonder | auto
        public String sparkId = "muse-spark-1.3";
        public String wonderId = "muse-wonder-1.0";
        public String effort = "low"; // minimal | low | medium | high (empty = model default)
        public int maxSteps = 40;
        public double budgetUsd = 1.0; // per task; 0 = no limit
        public boolean assistant;
        public String now = "", zone = "", device = "Android phone", language = "";
        public double[] sparkPrice = {1.25, 4.25, 0.15}; // USD per 1M input, output, cached input
        public double[] wonderPrice = {4.0, 20.0, 0.20};
    }

    // parameters the server rejected once; not sent again this session
    private static final Set<String> unsupported = new HashSet<>();

    private final Conversation.Store store;
    private final Phone phone;
    private final Listener listener;

    private volatile Thread thread;
    private volatile boolean cancelled;
    private volatile MetaClient client;
    private volatile String activeId = "";
    private volatile String lastPhase = "idle";

    public Agent(Conversation.Store store, Phone phone, Listener listener) {
        this.store = store;
        this.phone = phone;
        this.listener = listener;
    }

    public boolean busy() { Thread t = thread; return t != null && t.isAlive(); }

    public String activeId() { return activeId; }

    private volatile Conversation live;

    /** The conversation of the running task (newer than the saved file), or null. */
    public Conversation live(String id) {
        Conversation c = live;
        return c != null && c.id.equals(id) ? c : null;
    }

    /** Starts a task. Returns the conversation id. Throws if a task is already running. */
    public synchronized String start(String convId, final String text, final Config cfg) {
        if (busy()) throw new IllegalStateException("busy");
        if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("empty");
        Conversation c = store.load(convId);
        if (c == null) c = Conversation.create();
        if (c.title.isEmpty()) c.title = Tools.clip(text.trim().replace('\n', ' '), 48);
        final Conversation conv = c;
        activeId = conv.id;
        live = conv;
        cancelled = false;
        lastPhase = "idle";
        thread = new Thread(() -> {
            try {
                run(conv, text.trim(), cfg);
            } catch (Throwable t) {
                fail(conv, "server", "Something went wrong: " + t);
            } finally {
                conv.running = false;
                conv.updated = System.currentTimeMillis();
                store.save(conv);
                emit(J.o("type", "state", "convId", conv.id, "busy", false, "phase", "error".equals(lastPhase) ? "error" : "idle", "model", "", "step", conv.step));
                emit(J.o("type", "convos"));
                live = null;
                thread = null;
            }
        }, "openmuse-agent");
        thread.start();
        return conv.id;
    }

    /** Stops the running task as soon as possible. */
    public void stop() {
        cancelled = true;
        MetaClient m = client;
        if (m != null) m.cancel();
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    // ------------------------------------------------------------------ loop

    private final class Task {
        Conversation conv;
        Config cfg;
        String model;      // "spark" or "wonder"
        boolean escalated;
        long in, out, cached;
        double cost;
        int consecutiveErrors;
        String lastSig = "";
        int repeats;
        boolean loopHinted;
    }

    private void run(Conversation conv, String text, Config cfg) {
        Task t = new Task();
        t.conv = conv;
        t.cfg = cfg;
        t.model = cfg.mode.equals("wonder") ? "wonder" : "spark";
        conv.running = true;
        conv.step = 0;
        conv.model = t.model;
        addItem(conv, J.o("k", "user", "text", text, "ts", System.currentTimeMillis()));
        store.save(conv);
        emit(J.o("type", "convos"));

        if (cfg.apiKey == null || cfg.apiKey.trim().isEmpty()) {
            fail(conv, "no_key", "Add your Meta API key in Setup to start.");
            return;
        }
        client = new MetaClient(cfg.baseUrl, cfg.apiKey);

        String ctx = "";
        try { ctx = phone.context(); } catch (Exception ignored) {}
        String userContent = text + (ctx.isEmpty() ? "" : "\n\n[Phone right now: " + ctx + "]");
        List<JSONObject> work = new ArrayList<>();
        work.add(J.o("role", "user", "content", userContent));

        String finalText = "";
        while (true) {
            if (cancelled) { note(conv, "Stopped"); break; }
            if (conv.step >= cfg.maxSteps) {
                finalText = wrapUp(t, work, "You have reached the limit of " + cfg.maxSteps + " steps for one task. Stop using tools and tell the user briefly what you did and what is left.");
                note(conv, "Reached the step limit (" + cfg.maxSteps + ")");
                break;
            }
            if (cfg.budgetUsd > 0 && t.cost >= cfg.budgetUsd) {
                finalText = wrapUp(t, work, "The spending limit for this task has been reached. Stop using tools and tell the user briefly what you did and what is left.");
                note(conv, String.format(Locale.US, "Reached this task's spending limit ($%.2f)", cfg.budgetUsd));
                break;
            }
            conv.step++;
            phase(t, "thinking");
            MetaClient.Completion comp;
            final int[] textIndex = {-1};
            try {
                comp = callModel(t, work, true, textIndex);
            } catch (MetaClient.ApiException e) {
                if (e.code.equals("cancelled") || cancelled) { note(conv, "Stopped"); break; }
                fail(conv, e.code, friendly(e));
                return;
            }
            JSONObject assistant = J.o("role", "assistant");
            String said = comp.text.toString();
            J.put(assistant, "content", said.isEmpty() ? JSONObject.NULL : said);
            if (comp.toolCalls.isEmpty()) {
                if (said.trim().isEmpty() && "length".equals(comp.finishReason)) said = "(The answer was cut off.)";
                finalText = said;
                if (textIndex[0] < 0 && !said.isEmpty()) addItem(conv, J.o("k", "text", "text", said));
                work.add(assistant);
                break;
            }
            JSONArray calls = new JSONArray();
            for (JSONObject tc : comp.toolCalls) {
                calls.put(J.o("id", tc.optString("id"), "type", "function",
                        "function", J.o("name", tc.optString("name"), "arguments", tc.optString("arguments", "{}"))));
            }
            J.put(assistant, "tool_calls", calls);
            work.add(assistant);

            String image = null;
            for (JSONObject tc : comp.toolCalls) {
                String id = tc.optString("id"), name = tc.optString("name");
                if (cancelled) {
                    work.add(toolMsg(id, "cancelled: the user stopped the task"));
                    continue;
                }
                JSONObject args = J.parse(tc.optString("arguments", "{}").trim().isEmpty() ? "{}" : tc.optString("arguments"));
                String problem = args == null ? "The arguments were not valid JSON. Call the tool again with a JSON object." : Tools.validate(name, args);
                if (args == null) args = new JSONObject();
                int idx = addItem(conv, J.o("k", "tool", "id", id, "name", name, "args", args,
                        "status", problem == null ? "running" : "error", "summary", Tools.summary(name, args)));
                if (problem != null) {
                    update(conv, idx, J.o("result", problem));
                    work.add(toolMsg(id, "error: " + problem));
                    t.consecutiveErrors++;
                    continue;
                }
                phase(t, Tools.READ_ONLY.contains(name) ? "thinking" : "acting");
                JSONObject r;
                try {
                    r = phone.call(name, args);
                } catch (Throwable e) {
                    r = J.o("ok", false, "error", "The tool failed: " + e.getMessage());
                }
                if (r == null) r = J.o("ok", false, "error", "No result");
                boolean denied = r.optBoolean("denied");
                boolean failed = !r.optString("error", "").isEmpty();
                String content = Tools.formatResult(name, r);
                if (r.has("image")) image = r.optString("image");
                content = loopCheck(t, name, args, r, content);
                update(conv, idx, J.o("status", denied ? "denied" : failed ? "error" : "ok",
                        "result", shortResult(name, r)));
                work.add(toolMsg(id, content));
                t.consecutiveErrors = failed ? t.consecutiveErrors + 1 : 0;
                if (denied) phase(t, "asking");
            }
            if (image != null) {
                JSONArray parts = new JSONArray();
                parts.put(J.o("type", "text", "text", "The screenshot you asked for:"));
                parts.put(J.o("type", "image_url", "image_url", J.o("url", "data:image/jpeg;base64," + image)));
                work.add(J.o("role", "user", "content", parts));
            }
            if (t.repeats >= 5) {
                fail(conv, "loop", "I kept repeating the same action without the screen changing, so I stopped. Check the phone, then try again or rephrase.");
                return;
            }
            maybeEscalate(t);
            store.save(conv); // journal after every step
        }

        // remember only the request and the answer for follow-ups
        conv.history.put(J.o("role", "user", "content", text));
        conv.history.put(J.o("role", "assistant", "content", finalText.isEmpty() ? "(no answer)" : finalText));
        while (conv.history.length() > 40) conv.history.remove(0);
        phase(t, "done");
        emit(J.o("type", "done", "convId", conv.id, "ok", !cancelled, "text", finalText));
    }

    private JSONObject toolMsg(String id, String content) {
        return J.o("role", "tool", "tool_call_id", id, "content", content);
    }

    /** One last call without tools, so the user still gets a summary. */
    private String wrapUp(Task t, List<JSONObject> work, String instruction) {
        work.add(J.o("role", "user", "content", "[OpenMuse] " + instruction));
        try {
            MetaClient.Completion c = callModel(t, work, false, new int[]{-1});
            return c.text.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ----------------------------------------------------------- model calls

    private String modelId(Task t) {
        return t.model.equals("wonder") ? t.cfg.wonderId : t.cfg.sparkId;
    }

    private MetaClient.Completion callModel(final Task t, List<JSONObject> work, boolean tools, final int[] textIndex) throws MetaClient.ApiException {
        int attempt = 0;
        boolean triedDiscovery = false;
        while (true) {
            JSONObject body = J.o("model", modelId(t), "messages", buildMessages(t, work), "stream", true);
            if (tools) {
                J.put(body, "tools", Tools.definitions());
                J.put(body, "tool_choice", "auto");
            }
            if (!unsupported.contains("stream_options")) J.put(body, "stream_options", J.o("include_usage", true));
            if (!t.cfg.effort.isEmpty() && !unsupported.contains("reasoning_effort")) J.put(body, "reasoning_effort", t.cfg.effort);
            try {
                MetaClient.Completion c = client.complete(body, new MetaClient.StreamListener() {
                    @Override public void onText(String delta) {
                        if (textIndex[0] < 0) textIndex[0] = addItem(t.conv, J.o("k", "text", "text", ""));
                        synchronized (t.conv) {
                            JSONObject it = t.conv.item(textIndex[0]);
                            J.put(it, "text", it.optString("text") + delta);
                        }
                        emit(J.o("type", "delta", "convId", t.conv.id, "index", textIndex[0], "text", delta));
                    }
                    @Override public void onThinking() {}
                    @Override public void onToolCallStart(int index, String name) { phase(t, Tools.READ_ONLY.contains(name) ? "thinking" : "acting"); }
                });
                addUsage(t, c);
                return c;
            } catch (MetaClient.ApiException e) {
                if (cancelled || e.code.equals("cancelled")) throw new MetaClient.ApiException("cancelled", 0, "Stopped", 0, null);
                // a partial answer was shown: clear it before trying again
                if (textIndex[0] >= 0) {
                    synchronized (t.conv) { J.put(t.conv.item(textIndex[0]), "text", ""); }
                    update(t.conv, textIndex[0], J.o("text", ""));
                }
                // the server rejected an optional parameter: drop it and retry once
                if (e.code.equals("bad_request")) {
                    String m = (e.getMessage() + " " + e.param).toLowerCase(Locale.ROOT);
                    String drop = m.contains("reasoning_effort") || m.contains("effort") ? "reasoning_effort"
                            : m.contains("stream_options") || m.contains("include_usage") ? "stream_options" : null;
                    if (drop == null && !t.cfg.effort.isEmpty() && !unsupported.contains("reasoning_effort")) drop = "reasoning_effort";
                    else if (drop == null && !unsupported.contains("stream_options")) drop = "stream_options";
                    if (drop != null && !unsupported.contains(drop)) { unsupported.add(drop); continue; }
                }
                // the model id is gone: discover the current one
                if (e.code.equals("not_found") && !triedDiscovery) {
                    triedDiscovery = true;
                    String found = discover(t.model);
                    if (found != null && !found.equals(modelId(t))) {
                        if (t.model.equals("wonder")) t.cfg.wonderId = found; else t.cfg.sparkId = found;
                        note(t.conv, "Using " + found);
                        emit(J.o("type", "settings", "sparkId", t.cfg.sparkId, "wonderId", t.cfg.wonderId));
                        continue;
                    }
                    if (t.model.equals("wonder")) { t.model = "spark"; note(t.conv, "Muse Wonder is not available to this key; using Muse Spark"); continue; }
                }
                if (e.retryable() && attempt < 3) {
                    attempt++;
                    long wait = e.retryAfterMs > 0 ? Math.min(e.retryAfterMs, 30000) : (long) (1000 * Math.pow(3, attempt - 1));
                    if (attempt == 1 || e.code.equals("rate_limit")) note(t.conv, e.code.equals("rate_limit") ? "Busy, retrying in " + (wait / 1000 + 1) + " s" : "Connection problem, retrying");
                    try { Thread.sleep(wait); } catch (InterruptedException ie) { throw new MetaClient.ApiException("cancelled", 0, "Stopped", 0, null); }
                    if (cancelled) throw new MetaClient.ApiException("cancelled", 0, "Stopped", 0, null);
                    client.reset();
                    continue;
                }
                throw e;
            }
        }
    }

    /** The newest model id of a family the key can use, or null. */
    private String discover(String family) {
        try {
            return pickModel(client.listModels(), family);
        } catch (Exception e) {
            return null;
        }
    }

    /** Picks the newest "muse-spark-*", "muse-wonder-*", or "muse-voice-transcribe-*" id (Wonder Full is not on the API). */
    public static String pickModel(List<String> ids, String family) {
        String best = null;
        for (String id : ids) {
            String l = id.toLowerCase(Locale.ROOT);
            boolean match = "voice".equals(family)
                    ? (l.contains("muse-voice") || l.contains("voice-transcribe") || (l.contains("muse") && l.contains("transcribe")))
                    : (l.contains("muse") && l.contains(family) && !l.contains("full"));
            if (!match) continue;
            if (best == null || compareVersions(id, best) > 0) best = id;
        }
        return best;
    }

    static int compareVersions(String a, String b) {
        String[] x = a.replaceAll("[^0-9.]", " ").trim().split("[ .]+"), y = b.replaceAll("[^0-9.]", " ").trim().split("[ .]+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length && !x[i].isEmpty() ? safeInt(x[i]) : 0, q = i < y.length && !y[i].isEmpty() ? safeInt(y[i]) : 0;
            if (p != q) return Integer.compare(p, q);
        }
        return a.length() - b.length(); // "muse-spark-1.3" before "muse-spark-1.3-preview"? prefer shorter
    }

    private static int safeInt(String s) { try { return Integer.parseInt(s); } catch (Exception e) { return 0; } }

    /**
     * System prompt + compact history + this task's messages, with old
     * screens and screenshots elided so each step stays small.
     */
    private JSONArray buildMessages(Task t, List<JSONObject> work) {
        Config c = t.cfg;
        JSONArray a = new JSONArray();
        a.put(J.o("role", "system", "content", Tools.systemPrompt(c.now, c.zone, c.device, c.language, c.assistant)));
        for (int i = 0; i < t.conv.history.length(); i++) a.put(J.obj(t.conv.history, i));
        int screensSeen = 0, imagesSeen = 0;
        JSONObject[] out = new JSONObject[work.size()];
        for (int i = work.size() - 1; i >= 0; i--) {
            JSONObject m = work.get(i);
            Object content = m.opt("content");
            if ("tool".equals(m.optString("role")) && content instanceof String && ((String) content).contains(Tools.SCREEN_OPEN)) {
                screensSeen++;
                if (screensSeen > 2) {
                    JSONObject cp = J.copy(m);
                    J.put(cp, "content", elideScreen((String) content));
                    out[i] = cp;
                    continue;
                }
            }
            if ("user".equals(m.optString("role")) && content instanceof JSONArray) {
                imagesSeen++;
                if (imagesSeen > 1) {
                    out[i] = J.o("role", "user", "content", "[An older screenshot was here; omitted to save space.]");
                    continue;
                }
            }
            out[i] = m;
        }
        for (JSONObject m : out) a.put(m);
        return a;
    }

    static String elideScreen(String s) {
        int a = s.indexOf(Tools.SCREEN_OPEN), b = s.indexOf(Tools.SCREEN_CLOSE);
        if (a < 0 || b < a) return s;
        return s.substring(0, a) + "(older screen omitted to save space)" + s.substring(b + Tools.SCREEN_CLOSE.length());
    }

    private void addUsage(Task t, MetaClient.Completion c) {
        t.in += c.inputTokens;
        t.out += c.outputTokens;
        t.cached += c.cachedTokens;
        double[] p = t.model.equals("wonder") ? t.cfg.wonderPrice : t.cfg.sparkPrice;
        long fresh = Math.max(0, c.inputTokens - c.cachedTokens);
        double cost = (fresh * p[0] + c.cachedTokens * p[2] + c.outputTokens * p[1]) / 1_000_000.0;
        t.cost += cost;
        emit(J.o("type", "usage", "convId", t.conv.id, "input", t.in, "output", t.out, "cached", t.cached,
                "cost", t.cost, "stepCost", cost, "model", t.model));
    }

    // -------------------------------------------------------- loop detection

    private String loopCheck(Task t, String name, JSONObject args, JSONObject r, String content) {
        if (name.equals("wait_for") || name.equals("phone_status")) return content;
        JSONObject after = r.optJSONObject("after");
        String screen = after != null ? after.optString("screen") : r.optString("screen", "");
        String sig = name + "|" + args.toString() + "|" + screen.hashCode();
        if (sig.equals(t.lastSig)) t.repeats++;
        else { t.lastSig = sig; t.repeats = 1; }
        int limit = Tools.READ_ONLY.contains(name) ? 4 : 3;
        if (t.repeats >= limit) {
            t.loopHinted = true;
            return content + "\n\n[OpenMuse] You have done exactly this " + t.repeats + " times and the screen did not change. Do something different (another element, scroll, back, screenshot) or stop and tell the user what is blocking you.";
        }
        return content;
    }

    /** Auto mode: Spark drives; Wonder takes over when Spark struggles or the task is long. */
    private void maybeEscalate(Task t) {
        if (!t.cfg.mode.equals("auto") || t.escalated || !t.model.equals("spark")) return;
        String why = t.consecutiveErrors >= 3 ? "a few steps failed" : t.loopHinted ? "it got stuck" : t.conv.step >= 15 ? "this is a long task" : null;
        if (why == null) return;
        t.escalated = true;
        t.model = "wonder";
        t.conv.model = "wonder";
        t.repeats = 0;
        note(t.conv, "Switched to Muse Wonder (" + why + ")");
    }

    // ----------------------------------------------------------------- events

    private int addItem(Conversation c, JSONObject item) {
        int i = c.addItem(item);
        emit(J.o("type", "item", "convId", c.id, "index", i, "item", item));
        return i;
    }

    private void update(Conversation c, int index, JSONObject patch) {
        synchronized (c) {
            JSONObject it = c.item(index);
            java.util.Iterator<String> keys = patch.keys();
            while (keys.hasNext()) { String k = keys.next(); J.put(it, k, patch.opt(k)); }
        }
        emit(J.o("type", "update", "convId", c.id, "index", index, "patch", patch));
    }

    private void note(Conversation c, String text) { addItem(c, J.o("k", "note", "text", text)); }

    private void fail(Conversation c, String code, String text) {
        addItem(c, J.o("k", "error", "code", code, "text", text));
        lastPhase = "error";
        emit(J.o("type", "state", "convId", c.id, "busy", true, "phase", "error", "model", c.model, "step", c.step));
        emit(J.o("type", "done", "convId", c.id, "ok", false, "text", text));
    }

    private void phase(Task t, String p) {
        lastPhase = p;
        emit(J.o("type", "state", "convId", t.conv.id, "busy", !p.equals("done"), "phase", p, "model", t.model, "step", t.conv.step));
    }

    private void emit(JSONObject ev) {
        try { listener.onEvent(ev); } catch (Throwable ignored) {}
    }

    static String friendly(MetaClient.ApiException e) {
        switch (e.code) {
            case "auth": return e.getMessage();
            case "quota": return "Your Meta API quota or credit is used up. Check your account, then try again.";
            case "rate_limit": return "The Meta API is busy (rate limit). Wait a moment and try again.";
            case "network": return "No connection to the Meta API. Check the internet and try again.";
            case "not_found": return "The model is not available to this key: " + e.getMessage() + ". Pick another model in Setup.";
            case "server": return "The Meta API had a problem: " + e.getMessage();
            default: return e.getMessage();
        }
    }

    /** A one-line outcome for the tool card. */
    static String shortResult(String name, JSONObject r) {
        String err = r.optString("error", "");
        if (!err.isEmpty()) return Tools.clip(err, 140);
        JSONObject s = r.has("screen") ? r : r.optJSONObject("after");
        if (s != null) return "Now in " + s.optString("appName", s.optString("app"));
        if (r.has("image")) return "Screenshot " + r.optInt("width") + "×" + r.optInt("height");
        if (r.has("translated")) return Tools.clip(r.optString("translated"), 140);
        if (r.has("note")) return Tools.clip(r.optString("note"), 140);
        if (r.has("playing")) return (r.optBoolean("playing") ? "Playing" : "Not playing") + ", volume " + r.optInt("volume") + "%";
        if (r.has("apps")) return r.optJSONArray("apps").length() + " apps";
        if (r.has("recent")) return r.optJSONArray("recent").length() + " notifications";
        return "Done";
    }
}
