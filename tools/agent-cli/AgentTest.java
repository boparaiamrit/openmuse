import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.Conversation;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.Tools;
import com.sun.net.httpserver.HttpServer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Offline tests for the agent core against a fake Meta API (a local HTTP
 * server replaying scripted responses) and a fake phone.
 * Run: tools/test-core.ps1
 */
public class AgentTest {
    static int failures = 0, passed = 0;

    // ---- fake API ----
    static final class Reply {
        int status = 200; String type = "text/event-stream"; String body; String retryAfter;
        Reply(int s, String t, String b) { status = s; type = t; body = b; }
    }
    static final ArrayDeque<Reply> replies = new ArrayDeque<>();
    static final List<JSONObject> requests = new CopyOnWriteArrayList<>();
    static int port;

    static String sse(String... chunks) {
        StringBuilder sb = new StringBuilder();
        for (String c : chunks) sb.append("data: ").append(c).append("\n\n");
        sb.append("data: [DONE]\n\n");
        return sb.toString();
    }
    static String textChunk(String t) { return J.o("choices", J.arr(J.o("index", 0, "delta", J.o("content", t)))).toString(); }
    static String toolStart(int i, String id, String name) {
        return J.o("choices", J.arr(J.o("index", 0, "delta", J.o("tool_calls", J.arr(J.o("index", i, "id", id, "type", "function", "function", J.o("name", name, "arguments", ""))))))).toString();
    }
    static String toolArgs(int i, String part) {
        return J.o("choices", J.arr(J.o("index", 0, "delta", J.o("tool_calls", J.arr(J.o("index", i, "function", J.o("arguments", part))))))).toString();
    }
    static String finish(String reason) { return J.o("choices", J.arr(J.o("index", 0, "delta", new JSONObject(), "finish_reason", reason))).toString(); }
    static String usage(int in, int out) { return J.o("choices", new JSONArray(), "usage", J.o("prompt_tokens", in, "completion_tokens", out)).toString(); }

    static void startServer() throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/v1/", ex -> {
            byte[] in = ex.getRequestBody().readAllBytes();
            if (ex.getRequestMethod().equals("POST")) requests.add(new JSONObject(new String(in, StandardCharsets.UTF_8)));
            Reply r;
            synchronized (replies) { r = replies.poll(); }
            if (ex.getRequestURI().getPath().endsWith("/models") && (r == null || !r.type.contains("json"))) {
                if (r != null) synchronized (replies) { replies.addFirst(r); }
                r = new Reply(200, "application/json", J.o("data", J.arr(J.o("id", "muse-spark-1.3"), J.o("id", "muse-spark-1.4"), J.o("id", "muse-wonder-1.0"), J.o("id", "muse-wonder-full-1.0"))).toString());
            }
            if (r == null) r = new Reply(500, "application/json", "{\"error\":{\"message\":\"no scripted reply\"}}");
            byte[] b = r.body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", r.type);
            if (r.retryAfter != null) ex.getResponseHeaders().set("Retry-After", r.retryAfter);
            ex.sendResponseHeaders(r.status, b.length);
            OutputStream os = ex.getResponseBody();
            os.write(b);
            os.close();
        });
        s.start();
        port = s.getAddress().getPort();
    }

    // ---- fake phone ----
    static final class FakePhone implements Agent.Phone {
        final List<String> calls = new ArrayList<>();
        String screen = "[0] Text \"Chats\" @100,200\n[1] Item \"Mom\" (tap) @540,400";
        @Override public JSONObject call(String tool, JSONObject args) {
            calls.add(tool + " " + args);
            if (tool.equals("read_screen")) return J.o("app", "com.whatsapp", "appName", "WhatsApp", "elements", 2, "screen", screen);
            if (tool.equals("screenshot")) return J.o("image", "QUJD", "mime", "image/jpeg", "width", 540, "height", 1200, "screenWidth", 1080, "screenHeight", 2400);
            if (tool.equals("tap")) return J.o("ok", true, "after", J.o("app", "com.whatsapp", "appName", "WhatsApp", "elements", 2, "screen", screen));
            return J.o("ok", true);
        }
        @Override public String context() { return "app in front: WhatsApp; locked: no"; }
    }

    // ---- harness ----
    static final List<JSONObject> events = new CopyOnWriteArrayList<>();
    static File dir;

    static Agent.Config cfg() {
        Agent.Config c = new Agent.Config();
        c.apiKey = "test-key";
        c.baseUrl = "http://127.0.0.1:" + port + "/v1";
        c.now = "Sunday 29 Nov 2026 09:30"; c.zone = "Asia/Kolkata";
        return c;
    }

    static Conversation runTask(Agent a, String convId, String text, Agent.Config c) throws Exception {
        events.clear();
        requests.clear();
        String id = a.start(convId, text, c);
        long until = System.currentTimeMillis() + 20000;
        while (a.busy() && System.currentTimeMillis() < until) Thread.sleep(20);
        Thread.sleep(50);
        return new Conversation.Store(dir).load(id);
    }

    static void check(String name, boolean ok, String detail) {
        if (ok) { passed++; System.out.println("  ok   " + name); }
        else { failures++; System.out.println("  FAIL " + name + "  " + detail); }
    }

    static List<String> kinds(Conversation c) {
        List<String> k = new ArrayList<>();
        for (int i = 0; i < c.items.length(); i++) k.add(J.obj(c.items, i).optString("k"));
        return k;
    }

    static boolean hasEvent(String type, String field, Object value) {
        for (JSONObject e : events) if (e.optString("type").equals(type) && (field == null || String.valueOf(e.opt(field)).equals(String.valueOf(value)))) return true;
        return false;
    }

    public static void main(String[] args) throws Exception {
        startServer();
        dir = Files.createTempDirectory("openmuse-test").toFile();
        Conversation.Store store = new Conversation.Store(dir);
        FakePhone phone = new FakePhone();
        Agent agent = new Agent(store, phone, events::add);

        System.out.println("1. streamed tool call split across chunks, then a streamed answer");
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "call_a", "tap"), toolArgs(0, "{\"te"), toolArgs(0, "xt\": \"Mom\"}"), finish("tool_calls"), usage(1000, 20))));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Opened "), textChunk("Mom's chat."), finish("stop"), usage(1200, 10))));
        Conversation c = runTask(agent, "", "open mom's chat", cfg());
        check("phone got tap with assembled args", phone.calls.size() == 1 && phone.calls.get(0).contains("\"text\":\"Mom\""), phone.calls.toString());
        check("items user,tool,text", kinds(c).equals(Arrays.asList("user", "tool", "text")), kinds(c).toString());
        check("tool item ok with summary", J.obj(c.items, 1).optString("status").equals("ok") && J.obj(c.items, 1).optString("summary").equals("Tap \"Mom\""), J.obj(c.items, 1).toString());
        check("answer text assembled", J.obj(c.items, 2).optString("text").equals("Opened Mom's chat."), J.obj(c.items, 2).toString());
        check("done event with text", hasEvent("done", "text", "Opened Mom's chat."), events.toString());
        check("usage event has cost", hasEvent("usage", null, null), "");
        JSONObject req2 = requests.get(1);
        JSONArray msgs = req2.getJSONArray("messages");
        check("2nd request has system, user, assistant tool_calls, tool", msgs.length() == 4 && msgs.getJSONObject(2).has("tool_calls") && msgs.getJSONObject(3).getString("role").equals("tool"), msgs.toString().substring(0, Math.min(300, msgs.toString().length())));
        check("tool result wraps screen as untrusted", msgs.getJSONObject(3).getString("content").contains(Tools.SCREEN_OPEN), msgs.getJSONObject(3).getString("content"));
        check("user message carries phone context", msgs.getJSONObject(1).getString("content").contains("[Phone right now: app in front: WhatsApp"), "");
        check("request sends tools, effort, stream_options", req2.has("tools") && req2.optString("reasoning_effort").equals("low") && req2.has("stream_options"), req2.keySet().toString());
        check("history compacted to request+answer", c.history.length() == 2 && c.history.getJSONObject(1).getString("content").equals("Opened Mom's chat."), c.history.toString());
        check("conversation not running after", !c.running, "");

        System.out.println("2. follow-up in the same conversation sends only compact history");
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Sure."), finish("stop"))));
        c = runTask(agent, c.id, "thanks", cfg());
        msgs = requests.get(0).getJSONArray("messages");
        check("follow-up has system + 2 history + new user", msgs.length() == 4, msgs.length() + "");

        System.out.println("3. 429 with Retry-After, then success");
        Reply r429 = new Reply(429, "application/json", "{\"error\":{\"message\":\"Too many requests\",\"type\":\"rate_limit\"}}");
        r429.retryAfter = "0.2";
        replies.add(r429);
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Done."), finish("stop"))));
        c = runTask(agent, "", "hi", cfg());
        check("retried after 429", J.obj(c.items, c.items.length() - 1).optString("text").equals("Done."), kinds(c).toString());

        System.out.println("4. 400 about reasoning_effort: dropped and retried");
        replies.add(new Reply(400, "application/json", "{\"error\":{\"message\":\"Unsupported value for reasoning_effort\",\"param\":\"reasoning_effort\"}}"));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Ok."), finish("stop"))));
        c = runTask(agent, "", "hi", cfg());
        check("second request without reasoning_effort", requests.size() == 2 && !requests.get(1).has("reasoning_effort"), requests.toString().length() + "");
        check("answer arrived", J.obj(c.items, c.items.length() - 1).optString("text").equals("Ok."), "");

        System.out.println("5. 401: clear error, no retries");
        replies.add(new Reply(401, "application/json", "{\"error\":{\"code\":\"invalid_api_key\",\"message\":\"Unauthorized\",\"type\":\"authentication_error\"}}"));
        c = runTask(agent, "", "hi", cfg());
        JSONObject last = J.obj(c.items, c.items.length() - 1);
        check("error item code auth", last.optString("k").equals("error") && last.optString("code").equals("auth"), last.toString());
        check("only one request", requests.size() == 1, requests.size() + "");

        System.out.println("6. no key");
        Agent.Config nk = cfg(); nk.apiKey = "";
        c = runTask(agent, "", "hi", nk);
        last = J.obj(c.items, c.items.length() - 1);
        check("error item code no_key", last.optString("code").equals("no_key"), last.toString());

        System.out.println("7. loop: same tap on an unchanged screen stops the task");
        for (int i = 0; i < 6; i++) replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "c" + i, "tap"), toolArgs(0, "{\"id\":1}"), finish("tool_calls"))));
        phone.calls.clear();
        c = runTask(agent, "", "tap it", cfg());
        last = J.obj(c.items, c.items.length() - 1);
        check("stopped with loop error", last.optString("code").equals("loop"), last.toString());
        check("hint sent to the model at 3 repeats", requests.size() >= 4 && requests.get(3).toString().contains("did not change"), "");
        check("stopped after 5 taps", phone.calls.size() == 5, phone.calls.size() + "");

        System.out.println("8. old screens elided, only newest screenshot kept");
        for (int i = 0; i < 4; i++) {
            phone.screen = "[0] Text \"screen " + i + "\" @1,1";
            replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "r" + i, i == 3 ? "screenshot" : "read_screen"), toolArgs(0, "{}"), finish("tool_calls"))));
        }
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "s2", "screenshot"), toolArgs(0, "{}"), finish("tool_calls"))));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Seen."), finish("stop"))));
        c = runTask(agent, "", "look around", cfg());
        String lastReq = requests.get(requests.size() - 1).toString();
        check("older screens omitted", lastReq.contains("older screen omitted"), "");
        check("older screenshot omitted", lastReq.contains("older screenshot was here"), "");
        int images = lastReq.split("image_url\":\\{").length - 1;
        check("exactly one image in last request", images == 1, images + "");

        System.out.println("9. malformed tool arguments go back to the model as an error");
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "m1", "tap"), toolArgs(0, "{not json"), finish("tool_calls"))));
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "m2", "set_alarm"), toolArgs(0, "{\"minute\": 5}"), finish("tool_calls"))));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Fixed."), finish("stop"))));
        phone.calls.clear();
        c = runTask(agent, "", "alarm", cfg());
        check("phone never called with bad args", phone.calls.isEmpty(), phone.calls.toString());
        check("model told JSON invalid", requests.get(1).toString().contains("not valid JSON"), "");
        check("model told missing hour", requests.get(2).toString().contains("Missing required argument \\\"hour\\\""), requests.get(2).toString().substring(0, 200));

        System.out.println("10. non-streaming JSON answer is accepted");
        replies.add(new Reply(200, "application/json", J.o("choices", J.arr(J.o("index", 0, "finish_reason", "stop", "message", J.o("role", "assistant", "content", "Plain JSON."))), "usage", J.o("prompt_tokens", 10, "completion_tokens", 3)).toString()));
        c = runTask(agent, "", "hi", cfg());
        check("plain answer shown", J.obj(c.items, c.items.length() - 1).optString("text").equals("Plain JSON."), kinds(c).toString());

        System.out.println("11. model id gone: discovery picks the newest spark");
        replies.add(new Reply(404, "application/json", "{\"error\":{\"message\":\"The model muse-spark-1.3 does not exist\",\"code\":\"model_not_found\"}}"));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("New model."), finish("stop"))));
        c = runTask(agent, "", "hi", cfg());
        check("retried with muse-spark-1.4", requests.size() == 2 && requests.get(1).optString("model").equals("muse-spark-1.4"), requests.size() + " " + (requests.size() > 1 ? requests.get(1).optString("model") : ""));
        check("pickModel ignores Wonder Full", "muse-wonder-1.0".equals(Agent.pickModel(Arrays.asList("muse-wonder-1.0", "muse-wonder-full-1.0", "muse-spark-1.3"), "wonder")), "");

        System.out.println("12. stop while the model is thinking");
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "w1", "wait_for"), toolArgs(0, "{\"text\":\"x\"}"), finish("tool_calls"))));
        // the second reply never comes in time: server returns 500 after retries; stop first
        events.clear(); requests.clear();
        String sid = agent.start("", "wait", cfg());
        Thread.sleep(300);
        agent.stop();
        long t0 = System.currentTimeMillis();
        while (agent.busy() && System.currentTimeMillis() - t0 < 5000) Thread.sleep(20);
        c = store.load(sid);
        check("stopped quickly", !agent.busy() && System.currentTimeMillis() - t0 < 5000, "");
        check("Stopped note", c.items.toString().contains("Stopped"), kinds(c).toString());
        replies.clear();

        System.out.println("13. auto mode escalates to Wonder after 3 failed steps");
        Agent.Config auto = cfg(); auto.mode = "auto";
        for (int i = 0; i < 3; i++) replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "e" + i, "open_app"), toolArgs(0, "{}"), finish("tool_calls"))));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Wonder here."), finish("stop"))));
        c = runTask(agent, "", "hard thing", auto);
        check("4th request uses wonder", requests.size() == 4 && requests.get(3).optString("model").equals("muse-wonder-1.0"), requests.size() > 3 ? requests.get(3).optString("model") : requests.size() + "");
        check("switch note shown", c.items.toString().contains("Switched to Muse Wonder"), "");

        System.out.println("14. step limit wraps up with a summary");
        Agent.Config lim = cfg(); lim.maxSteps = 2;
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "l1", "read_screen"), toolArgs(0, "{}"), finish("tool_calls"))));
        replies.add(new Reply(200, "text/event-stream", sse(toolStart(0, "l2", "scroll"), toolArgs(0, "{\"direction\":\"down\"}"), finish("tool_calls"))));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Summary so far."), finish("stop"))));
        c = runTask(agent, "", "long thing", lim);
        check("wrap-up request has no tools", requests.size() == 3 && !requests.get(2).has("tools"), "");
        check("step limit note", c.items.toString().contains("step limit"), "");

        System.out.println("15. interrupted task recovery");
        Conversation crashed = Conversation.create();
        crashed.running = true; crashed.step = 7;
        store.save(crashed);
        int n = store.recoverInterrupted();
        check("recovered one", n == 1 && !store.load(crashed.id).running && store.load(crashed.id).items.toString().contains("interrupted at step 7"), n + "");

        System.out.println("16. SSE payload delivered with text/plain Content-Type is parsed as stream");
        replies.add(new Reply(200, "text/plain", sse(textChunk("Stream "), textChunk("via plain."), finish("stop"))));
        c = runTask(agent, "", "hi", cfg());
        check("plain-header SSE parsed", J.obj(c.items, c.items.length() - 1).optString("text").equals("Stream via plain."), kinds(c).toString());

        System.out.println("17. generic 400 bad_request drops remaining optional stream_options and retries");
        replies.add(new Reply(400, "application/json", "{\"error\":{\"message\":\"Invalid request payload\"}}"));
        replies.add(new Reply(200, "text/event-stream", sse(textChunk("Recovered 400."), finish("stop"))));
        c = runTask(agent, "", "hi", cfg());
        check("generic 400 retried without stream_options", requests.size() == 2 && !requests.get(1).has("stream_options"), requests.size() + "");
        check("generic 400 answer arrived", J.obj(c.items, c.items.length() - 1).optString("text").equals("Recovered 400."), "");

        System.out.println();
        System.out.println(passed + " passed, " + failures + " failed");
        System.exit(failures == 0 ? 0 : 1);
    }
}
