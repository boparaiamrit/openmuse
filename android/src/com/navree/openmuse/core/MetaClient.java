package com.navree.openmuse.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A small client for Meta's OpenAI-compatible Model API
 * (https://api.meta.ai/v1): streaming chat completions with tool calls,
 * Muse Voice Transcribe (POST /asr/transcribe), and the model list.
 * Pure Java (no Android imports) so it also runs on a PC.
 */
public final class MetaClient {
    public static final String DEFAULT_BASE = "https://api.meta.ai/v1";
    public static final String DEFAULT_VOICE_MODEL = "muse-voice-transcribe-1.0";

    /** Assembled result from POST /asr/transcribe (muse-voice-transcribe-1.0). */
    public static final class TranscribeResult {
        public final String transcript;
        public final String model;
        public final List<JSONObject> turns;

        public TranscribeResult(String transcript, String model, List<JSONObject> turns) {
            this.transcript = transcript == null ? "" : transcript.trim();
            this.model = model == null ? "" : model;
            this.turns = turns == null ? new ArrayList<JSONObject>() : turns;
        }
    }

    /** A classified API failure. */
    public static final class ApiException extends IOException {
        /** auth, rate_limit, quota, bad_request, not_found, server, network, cancelled */
        public final String code;
        public final int status;
        public final long retryAfterMs;
        public final String param;

        ApiException(String code, int status, String msg, long retryAfterMs, String param) {
            super(msg);
            this.code = code;
            this.status = status;
            this.retryAfterMs = retryAfterMs;
            this.param = param;
        }

        public boolean retryable() {
            return code.equals("rate_limit") || code.equals("server") || code.equals("network");
        }
    }

    /** Receives a streamed completion. */
    public interface StreamListener {
        void onText(String delta);
        /** Reasoning/thinking tokens arrived (content is not shown). */
        void onThinking();
        /** A tool call started streaming (name known). */
        void onToolCallStart(int index, String name);
    }

    /** The assembled result of one completion. */
    public static final class Completion {
        public final StringBuilder text = new StringBuilder();
        public final List<JSONObject> toolCalls = new ArrayList<>(); // {id, name, arguments}
        public String finishReason = "";
        public long inputTokens, outputTokens, cachedTokens;
        public String model = "";
    }

    private final String base;
    private final String key;
    private volatile HttpURLConnection current;
    private volatile boolean cancelled;
    public int connectTimeoutMs = 15000;
    public int readTimeoutMs = 120000; // reasoning models can think for a while

    public MetaClient(String base, String key) {
        String b = base == null || base.trim().isEmpty() ? DEFAULT_BASE : base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.base = b;
        this.key = key == null ? "" : key.trim();
    }

    /** Only HTTPS endpoints are allowed (the key and screen contents travel there); plain http only to this device for testing. */
    public static String validateBase(String base) {
        String b = base == null ? "" : base.trim();
        if (b.isEmpty()) return null;
        String l = b.toLowerCase(Locale.ROOT);
        if (l.startsWith("http://127.0.0.1") || l.startsWith("http://localhost")) return null;
        if (!l.startsWith("https://")) return "The API address must start with https://";
        return null;
    }

    /** Aborts the request in flight (safe from any thread). */
    public void cancel() {
        cancelled = true;
        HttpURLConnection c = current;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    public void reset() { cancelled = false; }

    private HttpURLConnection open(String path, String method) throws IOException {
        if (key.isEmpty()) throw new ApiException("auth", 0, "No API key. Add your Meta API key in Setup.", 0, null);
        String err = validateBase(base);
        if (err != null) throw new ApiException("bad_request", 0, err, 0, null);
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(connectTimeoutMs);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("User-Agent", "OpenMuse/0.4");
        c.setRequestProperty("Accept", "application/json, text/event-stream");
        return c;
    }

    private HttpURLConnection openSafe(String path, String method) throws ApiException {
        try {
            return open(path, method);
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            throw network(e);
        }
    }

    /** GET /models: the ids the key can use. */
    public List<String> listModels() throws ApiException {
        HttpURLConnection c = openSafe("/models", "GET");
        current = c;
        try {
            int code = c.getResponseCode();
            String body = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) throw classify(code, body, c.getHeaderField("Retry-After"));
            JSONObject o = new JSONObject(body);
            JSONArray data = o.optJSONArray("data");
            List<String> ids = new ArrayList<>();
            if (data != null) for (int i = 0; i < data.length(); i++) {
                Object x = data.get(i);
                String id = x instanceof JSONObject ? ((JSONObject) x).optString("id") : String.valueOf(x);
                if (!id.isEmpty()) ids.add(id);
            }
            return ids;
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            throw network(e);
        } catch (Exception e) {
            throw new ApiException("server", 0, "Unexpected answer from the API: " + e.getMessage(), 0, null);
        } finally {
            current = null;
            c.disconnect();
        }
    }

    /**
     * POST /asr/transcribe using Meta's Muse Voice Transcribe model
     * (muse-voice-transcribe-1.0) with the same META_API_KEY.
     *
     * Sends multipart/form-data with:
     *   - part "request" (application/json): {model, audioEncoding:"WAV", mode:"PUSH_TO_TALK", languageBias, keywords}
     *   - part "audio"   (audio/wav):        16 kHz / 24 kHz 16-bit mono PCM WAV bytes
     */
    public TranscribeResult transcribe(byte[] wavBytes, String voiceModel, List<String> languageBias, List<String> keywords) throws ApiException {
        String modelId = (voiceModel == null || voiceModel.trim().isEmpty()) ? DEFAULT_VOICE_MODEL : voiceModel.trim();
        if (wavBytes == null || wavBytes.length < 44) {
            return new TranscribeResult("", modelId, new ArrayList<JSONObject>());
        }
        try {
            return transcribeOnce(wavBytes, modelId, languageBias, keywords, true);
        } catch (ApiException e) {
            if ("bad_request".equals(e.code) && ((languageBias != null && !languageBias.isEmpty()) || (keywords != null && !keywords.isEmpty()))) {
                return transcribeOnce(wavBytes, modelId, null, null, false);
            }
            throw e;
        }
    }

    private TranscribeResult transcribeOnce(byte[] wavBytes, String modelId, List<String> languageBias, List<String> keywords, boolean includeHints) throws ApiException {
        if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
        HttpURLConnection c = openSafe("/asr/transcribe", "POST");
        current = c;
        try {
            c.setRequestProperty("Accept", "application/json");
            c.setReadTimeout(Math.min(readTimeoutMs, 30000));
            JSONObject req = J.o(
                    "model", modelId,
                    "audioEncoding", "WAV",
                    "mode", "PUSH_TO_TALK"
            );
            if (includeHints) {
                if (languageBias != null && !languageBias.isEmpty()) {
                    J.put(req, "languageBias", new JSONArray(languageBias));
                }
                if (keywords != null && !keywords.isEmpty()) {
                    J.put(req, "keywords", new JSONArray(keywords));
                }
            }
            String boundary = "----OpenMuseAsr" + Long.toHexString(System.nanoTime());
            ByteArrayOutputStream payload = new ByteArrayOutputStream(wavBytes.length + 768);
            writeJsonPart(payload, boundary, "request", req.toString());
            writeBinaryPart(payload, boundary, "audio", "speech.wav", "audio/wav", wavBytes);
            payload.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

            byte[] body = payload.toByteArray();
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            c.setFixedLengthStreamingMode(body.length);
            OutputStream os = c.getOutputStream();
            os.write(body);
            os.close();

            int code = c.getResponseCode();
            String resp = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) throw classify(code, resp, c.getHeaderField("Retry-After"));

            JSONObject o = new JSONObject(resp);
            List<JSONObject> turnsList = new ArrayList<>();
            JSONArray turnsArr = o.optJSONArray("turns");
            StringBuilder joinedTurns = new StringBuilder();
            if (turnsArr != null) {
                for (int i = 0; i < turnsArr.length(); i++) {
                    JSONObject t = turnsArr.optJSONObject(i);
                    if (t == null) continue;
                    turnsList.add(t);
                    String piece = t.optString("transcript", t.optString("text", "")).trim();
                    if (!piece.isEmpty()) {
                        if (joinedTurns.length() > 0) joinedTurns.append(' ');
                        joinedTurns.append(piece);
                    }
                }
            }
            String transcript = o.optString("transcript", "").trim();
            if (transcript.isEmpty()) transcript = o.optString("text", "").trim();
            if (transcript.isEmpty()) transcript = joinedTurns.toString().trim();
            return new TranscribeResult(transcript, o.optString("model", modelId), turnsList);
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
            throw network(e);
        } catch (Exception e) {
            if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
            throw new ApiException("server", 0, "Could not parse Muse Voice transcription: " + e.getMessage(), 0, null);
        } finally {
            current = null;
            c.disconnect();
        }
    }

    private static void writeJsonPart(ByteArrayOutputStream out, String boundary, String name, String json) throws IOException {
        String h = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
                + "Content-Type: application/json\r\n\r\n"
                + json + "\r\n";
        out.write(h.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBinaryPart(ByteArrayOutputStream out, String boundary, String name, String filename, String mime, byte[] data) throws IOException {
        String h = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + mime + "\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    /**
     * POST /chat/completions with stream=true. Falls back to a plain JSON
     * answer if the server does not stream.
     */
    public Completion complete(JSONObject body, StreamListener l) throws ApiException {
        if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
        HttpURLConnection c = openSafe("/chat/completions", "POST");
        current = c;
        Completion out = new Completion();
        try {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(b.length);
            OutputStream os = c.getOutputStream();
            os.write(b);
            os.close();
            int code = c.getResponseCode();
            if (code >= 400) throw classify(code, readAll(c.getErrorStream()), c.getHeaderField("Retry-After"));
            String ct = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.ROOT);
            if (ct.contains("event-stream")) readStream(c.getInputStream(), out, l);
            else readWhole(readAll(c.getInputStream()), out, l);
            return out;
        } catch (ApiException e) {
            throw e;
        } catch (IOException e) {
            if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
            throw network(e);
        } catch (Exception e) {
            if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
            throw new ApiException("server", 0, "Could not read the API answer: " + e, 0, null);
        } finally {
            current = null;
            c.disconnect();
        }
    }

    private static ApiException network(IOException e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        return new ApiException("network", 0, "Network problem: " + m, 0, null);
    }

    // ------------------------------------------------------------ parsing

    private void readStream(InputStream in, Completion out, StreamListener l) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder data = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) {
            if (cancelled) throw new ApiException("cancelled", 0, "Stopped", 0, null);
            if (line.isEmpty()) {
                if (data.length() > 0) {
                    String d = data.toString();
                    data.setLength(0);
                    if (d.trim().equals("[DONE]")) break;
                    handleChunk(d, out, l);
                }
                continue;
            }
            if (line.startsWith(":")) continue; // keep-alive comment
            if (line.startsWith("data:")) {
                if (data.length() > 0) data.append('\n');
                data.append(line.substring(5).trim());
            }
        }
        if (data.length() > 0 && !data.toString().trim().equals("[DONE]")) handleChunk(data.toString(), out, l);
        finishToolCalls(out);
    }

    private void handleChunk(String d, Completion out, StreamListener l) throws Exception {
        JSONObject o;
        try {
            o = new JSONObject(d);
        } catch (Exception e) {
            return; // tolerate a malformed keep-alive
        }
        if (o.has("error")) {
            JSONObject e = o.optJSONObject("error");
            String msg = e != null ? e.optString("message", d) : o.optString("error");
            throw new ApiException("server", 0, msg, 0, null);
        }
        if (o.has("model")) out.model = o.optString("model");
        readUsage(o.optJSONObject("usage"), out);
        JSONArray choices = o.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return;
        JSONObject ch = choices.getJSONObject(0);
        if (!ch.isNull("finish_reason")) out.finishReason = ch.optString("finish_reason", out.finishReason);
        JSONObject delta = ch.optJSONObject("delta");
        if (delta == null) delta = ch.optJSONObject("message");
        if (delta == null) return;
        String reasoning = delta.optString("reasoning_content", delta.optString("reasoning", ""));
        if (!reasoning.isEmpty() && l != null) l.onThinking();
        if (delta.has("content") && !delta.isNull("content")) {
            String t = delta.optString("content");
            if (!t.isEmpty()) {
                out.text.append(t);
                if (l != null) l.onText(t);
            }
        }
        JSONArray tcs = delta.optJSONArray("tool_calls");
        if (tcs == null) return;
        for (int i = 0; i < tcs.length(); i++) {
            JSONObject tc = tcs.getJSONObject(i);
            int idx = tc.optInt("index", out.toolCalls.size());
            while (out.toolCalls.size() <= idx) {
                JSONObject n = new JSONObject();
                J.put(n, "id", "");
                J.put(n, "name", "");
                J.put(n, "arguments", "");
                out.toolCalls.add(n);
            }
            JSONObject acc = out.toolCalls.get(idx);
            if (tc.has("id") && !tc.isNull("id") && !tc.optString("id").isEmpty()) J.put(acc, "id", tc.optString("id"));
            JSONObject fn = tc.optJSONObject("function");
            if (fn != null) {
                if (fn.has("name") && !fn.isNull("name") && !fn.optString("name").isEmpty()) {
                    boolean first = acc.optString("name").isEmpty();
                    J.put(acc, "name", acc.optString("name") + fn.optString("name"));
                    if (first && l != null) l.onToolCallStart(idx, acc.optString("name"));
                }
                if (fn.has("arguments") && !fn.isNull("arguments")) {
                    Object a = fn.get("arguments");
                    J.put(acc, "arguments", acc.optString("arguments") + (a instanceof JSONObject ? a.toString() : String.valueOf(a)));
                }
            }
        }
    }

    private void readWhole(String body, Completion out, StreamListener l) throws Exception {
        if (body != null && body.trim().startsWith("data:")) {
            readStream(new java.io.ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)), out, l);
            return;
        }
        JSONObject o;
        try {
            o = new JSONObject(body);
        } catch (Exception e) {
            throw new ApiException("server", 0, "Unexpected answer from the API", 0, null);
        }
        out.model = o.optString("model");
        readUsage(o.optJSONObject("usage"), out);
        JSONArray choices = o.optJSONArray("choices");
        if (choices == null || choices.length() == 0) throw new ApiException("server", 0, "The API returned no answer", 0, null);
        JSONObject ch = choices.getJSONObject(0);
        out.finishReason = ch.optString("finish_reason");
        JSONObject m = ch.optJSONObject("message");
        if (m == null) return;
        if (!m.isNull("content")) {
            String t = m.optString("content");
            out.text.append(t);
            if (l != null && !t.isEmpty()) l.onText(t);
        }
        JSONArray tcs = m.optJSONArray("tool_calls");
        if (tcs != null) for (int i = 0; i < tcs.length(); i++) {
            JSONObject tc = tcs.getJSONObject(i);
            JSONObject fn = tc.optJSONObject("function");
            JSONObject n = new JSONObject();
            J.put(n, "id", tc.optString("id"));
            J.put(n, "name", fn != null ? fn.optString("name") : "");
            Object a = fn != null && fn.has("arguments") ? fn.get("arguments") : "{}";
            J.put(n, "arguments", a instanceof JSONObject ? a.toString() : String.valueOf(a));
            out.toolCalls.add(n);
            if (l != null) l.onToolCallStart(i, n.optString("name"));
        }
        finishToolCalls(out);
    }

    /** Gives every tool call an id and drops empty ones. */
    private static void finishToolCalls(Completion out) {
        for (int i = out.toolCalls.size() - 1; i >= 0; i--) {
            JSONObject t = out.toolCalls.get(i);
            if (t.optString("name").isEmpty()) { out.toolCalls.remove(i); continue; }
            if (t.optString("id").isEmpty()) J.put(t, "id", "call_" + Long.toHexString(System.nanoTime()) + "_" + i);
        }
    }

    private static void readUsage(JSONObject u, Completion out) {
        if (u == null) return;
        out.inputTokens = u.optLong("prompt_tokens", u.optLong("input_tokens", out.inputTokens));
        out.outputTokens = u.optLong("completion_tokens", u.optLong("output_tokens", out.outputTokens));
        JSONObject d = u.optJSONObject("prompt_tokens_details");
        if (d == null) d = u.optJSONObject("input_tokens_details");
        if (d != null) out.cachedTokens = d.optLong("cached_tokens", out.cachedTokens);
    }

    static ApiException classify(int status, String body, String retryAfter) {
        String msg = body == null ? "" : body;
        String type = "", errCode = "", param = null;
        try {
            JSONObject o = new JSONObject(body);
            JSONObject e = o.optJSONObject("error");
            if (e != null) {
                msg = e.optString("message", msg);
                type = e.optString("type");
                errCode = e.optString("code");
                param = e.isNull("param") ? null : e.optString("param", null);
            } else if (o.has("message")) msg = o.optString("message");
        } catch (Exception ignored) {}
        if (msg.length() > 400) msg = msg.substring(0, 400) + "…";
        long ra = 0;
        try { if (retryAfter != null) ra = (long) (Double.parseDouble(retryAfter.trim()) * 1000); } catch (Exception ignored) {}
        String lower = (msg + " " + type + " " + errCode).toLowerCase(Locale.ROOT);
        String code;
        if (status == 401 || status == 403 || lower.contains("invalid_api_key") || lower.contains("authentication")) {
            code = "auth";
            msg = status == 403 ? "This API key is not allowed to use that model or endpoint (" + msg + ")" : "The Meta API key was rejected. Check it in Setup.";
        } else if (status == 429 && (lower.contains("quota") || lower.contains("billing") || lower.contains("credit") || lower.contains("insufficient"))) {
            code = "quota";
        } else if (status == 429) {
            code = "rate_limit";
        } else if (status == 404 || lower.contains("model_not_found") || lower.contains("does not exist")) {
            code = "not_found";
        } else if (status >= 500) {
            code = "server";
        } else {
            code = "bad_request";
        }
        return new ApiException(code, status, msg.isEmpty() ? "HTTP " + status : msg, ra, param);
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
            if (bos.size() > 8 * 1024 * 1024) break;
        }
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
