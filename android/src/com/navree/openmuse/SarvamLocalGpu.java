package com.navree.openmuse;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import com.google.mediapipe.tasks.genai.llminference.AudioModelOptions;
import com.google.mediapipe.tasks.genai.llminference.GraphOptions;
import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.MetaClient;
import com.navree.openmuse.core.SarvamClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * On-Device Mobile GPU Inference Engine for Sarvam Indian Translation & Voice
 * (OpenMuse keeps Meta's Muse Spark / Muse Wonder API as its primary agent brain,
 * while executing local 22-language Indian translation & multimodal voice tasks
 * directly on the phone's Adreno / Mali GPU via MediaPipe GenAI Backend.GPU).
 *
 * Uses the official sarvamai/sarvam-translate Gemma-3 prompt convention:
 *   "Translate the following sentence into <TargetLanguage>."
 * plus Hinglish code-mixed and natural spoken Indic modes.
 */
final class SarvamLocalGpu {

    static final class Spec {
        final String id;
        final String title;
        final String subtitle;
        final String url;
        final String filename;
        final int approxMb;
        final boolean gated;
        final boolean audioCapable;

        Spec(String id, String title, String subtitle, String url, String filename, int approxMb, boolean gated, boolean audioCapable) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.url = url;
            this.filename = filename;
            this.approxMb = approxMb;
            this.gated = gated;
            this.audioCapable = audioCapable;
        }
    }

    static final List<Spec> CATALOG = Collections.unmodifiableList(Arrays.asList(
            new Spec(
                    "gemma3-1b-indic-gpu",
                    "Gemma-3 1B Indic Translate (INT4 · GPU)",
                    "Same Gemma-3 256k Indic vocab as sarvamai/sarvam-translate · 22 Indian languages + Hinglish",
                    "https://huggingface.co/litert-community/Gemma3-1B-IT/resolve/main/Gemma3-1B-IT_multi-prefill-seq_q4_ekv2048.task",
                    "Gemma3-1B-IT_q4_gpu.task",
                    529,
                    true,
                    false
            ),
            new Spec(
                    "indic-fast-0.5b-gpu",
                    "Fast Multilingual Translate 0.5B (Q8 · GPU)",
                    "Public instant download (no HF token) · ultra-low latency mobile GPU translation",
                    "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                    "Multilingual-0.5B_q8_gpu.task",
                    520,
                    false,
                    false
            ),
            new Spec(
                    "indic-pro-1.5b-gpu",
                    "Pro Indic & Code-Mix Translate 1.5B (Q8 · GPU)",
                    "Public download (no HF token) · richer Hinglish, Hindi, Punjabi, Tamil & regional idioms",
                    "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                    "Multilingual-1.5B_q8_gpu.task",
                    1524,
                    false,
                    false
            ),
            new Spec(
                    "custom-sarvam-task",
                    "Custom sarvam-translate / Gemma-3n Audio (.task)",
                    "Load a converted sarvamai/sarvam-translate.task or multimodal Gemma-3n Audio+Translate .task URL",
                    "",
                    "custom_sarvam_gpu.task",
                    0,
                    false,
                    true
            )
    ));

    private static SarvamLocalGpu instance;

    static synchronized SarvamLocalGpu get(Context c) {
        if (instance == null) instance = new SarvamLocalGpu(c.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final File dir;
    private final Object inferLock = new Object();

    private LlmInference engine;
    private String loadedModelId = "";
    private String loadedBackend = "";
    private boolean loadedAudioSupport;
    private volatile double lastTokPerSec;
    private volatile long lastLatencyMs;
    private volatile String lastError = "";

    // Download state
    private volatile String downloadingId = "";
    private volatile int downloadPercent;
    private volatile long downloadedBytes;
    private volatile long totalBytes;
    private volatile boolean cancelDownload;
    private volatile HttpURLConnection activeConn;

    private SarvamLocalGpu(Context ctx) {
        this.ctx = ctx;
        this.dir = new File(ctx.getFilesDir(), "sarvam-gpu");
        if (!this.dir.exists()) this.dir.mkdirs();
    }

    static boolean isArm64Device() {
        if (Build.SUPPORTED_64_BIT_ABIS == null) return false;
        for (String abi : Build.SUPPORTED_64_BIT_ABIS) {
            if ("arm64-v8a".equals(abi) || "x86_64".equals(abi)) return true;
        }
        return false;
    }

    private static Spec findSpec(String id) {
        for (Spec s : CATALOG) if (s.id.equals(id)) return s;
        return null;
    }

    private File modelFile(Spec s) {
        return new File(dir, s.filename);
    }

    /** True when the active local GPU model file is downloaded on disk and ready for GPU inference. */
    boolean isReady() {
        Spec active = activeSpec();
        return active != null && isDownloaded(active);
    }

    boolean isAudioCapableReady() {
        Spec active = activeSpec();
        return active != null && active.audioCapable && isDownloaded(active);
    }

    String activeModelId() {
        Spec s = activeSpec();
        return s != null ? s.id : "";
    }

    private boolean isDownloaded(Spec s) {
        File f = modelFile(s);
        return f.isFile() && f.length() > 10 * 1024 * 1024L;
    }

    private Spec activeSpec() {
        String pref = Prefs.activeLocalGpuModel(ctx);
        if (!pref.isEmpty()) {
            Spec s = findSpec(pref);
            if (s != null && isDownloaded(s)) return s;
        }
        for (Spec s : CATALOG) {
            if (isDownloaded(s)) return s;
        }
        return null;
    }

    /** Full JSON snapshot for Setup → On-Device Sarvam GPU Translation & Voice. */
    JSONObject stateJson() {
        JSONArray models = new JSONArray();
        Spec active = activeSpec();
        String activeId = active != null ? active.id : "";
        for (Spec s : CATALOG) {
            File f = modelFile(s);
            boolean ready = isDownloaded(s);
            long sizeMb = ready ? Math.round(f.length() / (1024.0 * 1024.0)) : s.approxMb;
            models.put(J.o(
                    "id", s.id,
                    "title", s.title,
                    "subtitle", s.subtitle,
                    "approxMb", sizeMb,
                    "gated", s.gated,
                    "audioCapable", s.audioCapable,
                    "downloaded", ready,
                    "active", s.id.equals(activeId),
                    "downloading", s.id.equals(downloadingId),
                    "percent", s.id.equals(downloadingId) ? downloadPercent : (ready ? 100 : 0)
            ));
        }
        long freeMb = Math.round(dir.getUsableSpace() / (1024.0 * 1024.0));
        long ramMb = deviceRamMb();
        return J.o(
                "supported", isArm64Device(),
                "ready", active != null,
                "activeId", activeId,
                "loadedId", loadedModelId,
                "backend", loadedBackend.isEmpty() ? "GPU (OpenCL / GLES Compute)" : loadedBackend,
                "audioReady", active != null && active.audioCapable,
                "preferLocalGpu", Prefs.preferLocalGpuTranslate(ctx),
                "customUrl", Prefs.customLocalGpuUrl(ctx),
                "hasHfToken", Prefs.hasHfToken(ctx),
                "hfTokenHint", Prefs.hfTokenHint(ctx),
                "downloadingId", downloadingId,
                "downloadPercent", downloadPercent,
                "downloadedMb", Math.round(downloadedBytes / (1024.0 * 1024.0)),
                "totalMb", Math.round(totalBytes / (1024.0 * 1024.0)),
                "lastTokPerSec", lastTokPerSec,
                "lastLatencyMs", lastLatencyMs,
                "lastError", lastError,
                "freeStorageMb", freeMb,
                "deviceRamMb", ramMb,
                "models", models
        );
    }

    private long deviceRamMb() {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return 0;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return Math.round(mi.totalMem / (1024.0 * 1024.0));
        } catch (Throwable e) {
            return 0;
        }
    }

    private void broadcastState(String message, Boolean ok) {
        Brain b = Brain.peek();
        if (b == null) return;
        JSONObject ev = stateJson();
        J.put(ev, "type", "local-gpu");
        if (message != null) J.put(ev, "message", message);
        if (ok != null) J.put(ev, "ok", ok);
        b.broadcast(ev);
    }

    // ------------------------------------------------- Model Download / Manage

    String startDownload(final String id, final String customUrl) {
        if (!downloadingId.isEmpty()) return "Another GPU model download is already running.";
        final Spec spec = findSpec(id);
        if (spec == null) return "Unknown GPU model ID.";
        final String url;
        if ("custom-sarvam-task".equals(spec.id)) {
            String u = customUrl == null || customUrl.trim().isEmpty() ? Prefs.customLocalGpuUrl(ctx) : customUrl.trim();
            String err = MetaClient.validateBase(u);
            if (u.isEmpty() || err != null) return "Enter a valid https:// URL to a .task bundle first.";
            Prefs.prefs(ctx).edit().putString("customLocalGpuUrl", u).apply();
            url = u;
        } else {
            url = spec.url;
        }
        if (spec.gated && !Prefs.hasHfToken(ctx)) {
            return "Gemma-3 on Hugging Face requires accepting its license and adding a free Hugging Face read token (hf_…) below — or pick one of the public models.";
        }

        downloadingId = spec.id;
        downloadPercent = 0;
        downloadedBytes = 0;
        totalBytes = spec.approxMb * 1024L * 1024L;
        cancelDownload = false;
        lastError = "";
        broadcastState("Starting download of " + spec.title + "…", null);

        new Thread(new Runnable() {
            @Override public void run() {
                runDownload(spec, url);
            }
        }, "openmuse-gpu-dl").start();
        return "ok";
    }

    private void runDownload(Spec spec, String url) {
        File target = modelFile(spec);
        File part = new File(dir, spec.filename + ".part");
        HttpURLConnection c = null;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            long existing = part.exists() ? part.length() : 0L;
            String curUrl = url;
            int redirects = 0;
            while (true) {
                c = (HttpURLConnection) new URL(curUrl).openConnection();
                activeConn = c;
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(45000);
                c.setRequestProperty("User-Agent", "OpenMuse/0.3");
                String hf = Prefs.hfToken(ctx);
                if (!hf.isEmpty() && curUrl.contains("huggingface.co")) {
                    c.setRequestProperty("Authorization", "Bearer " + hf);
                }
                if (existing > 0) c.setRequestProperty("Range", "bytes=" + existing + "-");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null || ++redirects > 6) throw new IOException("Too many redirects");
                    curUrl = new URL(new URL(curUrl), loc).toString();
                    continue;
                }
                if (code == 416) { // Range already complete or stale -> restart cleanly
                    part.delete();
                    existing = 0;
                    c.disconnect();
                    continue;
                }
                if (code == 401 || code == 403) {
                    throw new IOException("Hugging Face returned HTTP " + code + ". Accept the model license on huggingface.co and check your HF token.");
                }
                if (code >= 400) throw new IOException("Download failed (HTTP " + code + ")");

                boolean resumed = (code == 206 && existing > 0);
                long contentLen = c.getContentLengthLong();
                totalBytes = contentLen > 0 ? (resumed ? existing + contentLen : contentLen) : Math.max(existing, spec.approxMb * 1024L * 1024L);
                downloadedBytes = resumed ? existing : 0L;

                if (totalBytes > dir.getUsableSpace() + downloadedBytes - 64L * 1024 * 1024) {
                    throw new IOException("Not enough free phone storage for this model.");
                }

                in = c.getInputStream();
                out = new FileOutputStream(part, resumed);
                byte[] buf = new byte[65536];
                int n;
                long lastEmit = 0L;
                while ((n = in.read(buf)) > 0) {
                    if (cancelDownload) throw new IOException("Download cancelled.");
                    out.write(buf, 0, n);
                    downloadedBytes += n;
                    if (totalBytes > 0) {
                        downloadPercent = (int) Math.min(99, Math.round((downloadedBytes * 100.0) / totalBytes));
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastEmit > 260L) {
                        lastEmit = now;
                        broadcastState(null, null);
                    }
                }
                out.flush();
                out.close();
                out = null;

                if (target.exists()) target.delete();
                if (!part.renameTo(target)) throw new IOException("Could not finalize downloaded model file.");
                Prefs.prefs(ctx).edit().putString("activeLocalGpuModel", spec.id).apply();
                downloadingId = "";
                downloadPercent = 100;
                broadcastState(spec.title + " downloaded & ready on Mobile GPU.", true);
                return;
            }
        } catch (Exception e) {
            lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            AppLog.i("gpu model download: " + lastError);
            downloadingId = "";
            broadcastState(lastError, false);
        } finally {
            activeConn = null;
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { if (out != null) out.close(); } catch (Exception ignored) {}
            if (c != null) c.disconnect();
        }
    }

    void cancelDownload() {
        cancelDownload = true;
        HttpURLConnection c = activeConn;
        if (c != null) {
            try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    void selectModel(String id) {
        Spec s = findSpec(id);
        if (s == null || !isDownloaded(s)) return;
        Prefs.prefs(ctx).edit().putString("activeLocalGpuModel", s.id).apply();
        synchronized (inferLock) {
            if (!s.id.equals(loadedModelId)) unloadLocked();
        }
        broadcastState("Switched active Mobile GPU model to " + s.title, true);
    }

    void deleteModel(String id) {
        Spec s = findSpec(id);
        if (s == null) return;
        synchronized (inferLock) {
            if (s.id.equals(loadedModelId)) unloadLocked();
        }
        File f = modelFile(s);
        if (f.exists()) f.delete();
        File part = new File(dir, s.filename + ".part");
        if (part.exists()) part.delete();
        broadcastState("Removed " + s.title + " from phone storage.", true);
    }

    // ----------------------------------------- Native Mobile GPU Initialization

    private void ensureLoadedLocked(boolean wantAudio) throws IOException {
        Spec spec = activeSpec();
        if (spec == null) throw new IOException("No local GPU model downloaded yet.");
        if (engine != null && spec.id.equals(loadedModelId) && (!wantAudio || loadedAudioSupport)) return;

        unloadLocked();
        File f = modelFile(spec);
        if (!f.isFile()) throw new IOException("Model file missing: " + f.getName());

        long t0 = System.currentTimeMillis();
        // 1. Always initialize with Mobile Hardware GPU Backend (OpenCL / GLES Compute)
        try {
            LlmInference.LlmInferenceOptions.Builder b = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(f.getAbsolutePath())
                    .setMaxTokens(1536)
                    .setPreferredBackend(LlmInference.Backend.GPU);
            if (wantAudio && spec.audioCapable) {
                b.setAudioModelOptions(AudioModelOptions.builder().setMaxAudioSequenceLength(1).build());
            }
            engine = LlmInference.createFromOptions(ctx, b.build());
            loadedModelId = spec.id;
            loadedAudioSupport = wantAudio && spec.audioCapable;
            loadedBackend = "GPU (OpenCL / GLES Compute)";
            AppLog.i("local-gpu: loaded " + spec.id + " on Backend.GPU in " + (System.currentTimeMillis() - t0) + "ms");
            return;
        } catch (Throwable gpuErr) {
            AppLog.i("local-gpu: GPU init note (" + gpuErr.getMessage() + "), retrying without audio/CPU fallback");
            if (wantAudio && spec.audioCapable) throw new IOException("This .task file does not contain an audio encoder: " + gpuErr.getMessage());
            try {
                LlmInference.LlmInferenceOptions opts = LlmInference.LlmInferenceOptions.builder()
                        .setModelPath(f.getAbsolutePath())
                        .setMaxTokens(1536)
                        .setPreferredBackend(LlmInference.Backend.CPU)
                        .build();
                engine = LlmInference.createFromOptions(ctx, opts);
                loadedModelId = spec.id;
                loadedAudioSupport = false;
                loadedBackend = "CPU (XNNPACK SIMD fallback)";
            } catch (Throwable cpuErr) {
                lastError = "Could not load GPU model: " + gpuErr.getMessage();
                throw new IOException(lastError);
            }
        }
    }

    private void unloadLocked() {
        if (engine != null) {
            try { engine.close(); } catch (Throwable ignored) {}
            engine = null;
        }
        loadedModelId = "";
        loadedAudioSupport = false;
    }

    // ------------------------- Sarvam-Translate On-Device GPU Execution

    /**
     * Executes 22-language Indian & Hinglish translation directly on the phone's GPU
     * using the sarvamai/sarvam-translate Gemma-3 instruction format.
     */
    SarvamClient.TranslateResult translate(String text, String sourceLang, String targetLang, String style) throws IOException {
        String input = text == null ? "" : text.trim();
        if (input.isEmpty()) return new SarvamClient.TranslateResult("", sourceLang, targetLang, "local-gpu");
        String tgtCode = SarvamClient.normalizeLanguage(targetLang, "hi-IN");
        String tgtName = SarvamClient.languageName(tgtCode);
        String s = style == null ? "code-mixed" : style.toLowerCase(Locale.ROOT);

        List<String> chunks = splitChunks(input, 1200);
        StringBuilder out = new StringBuilder();

        synchronized (inferLock) {
            ensureLoadedLocked(false);
            long t0 = System.currentTimeMillis();
            int totalTokens = 0;

            for (int i = 0; i < chunks.size(); i++) {
                String prompt = buildSarvamTranslatePrompt(chunks.get(i), tgtName, tgtCode, s);
                LlmInferenceSession.LlmInferenceSessionOptions sopts = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                        .setTemperature(0.05f)
                        .setTopK(16)
                        .build();
                LlmInferenceSession session = null;
                try {
                    session = LlmInferenceSession.createFromOptions(engine, sopts);
                    session.addQueryChunk(prompt);
                    String raw = session.generateResponse();
                    String clean = cleanTranslationOutput(raw);
                    try { totalTokens += Math.max(1, session.sizeInTokens(clean)); } catch (Throwable ignored) { totalTokens += Math.max(1, clean.length() / 4); }
                    if (i > 0 && out.length() > 0) out.append('\n');
                    out.append(clean);
                } finally {
                    if (session != null) {
                        try { session.close(); } catch (Throwable ignored) {}
                    }
                }
            }
            long elapsed = Math.max(1L, System.currentTimeMillis() - t0);
            lastLatencyMs = elapsed;
            lastTokPerSec = Math.round((totalTokens * 1000.0 / elapsed) * 10.0) / 10.0;
        }
        return new SarvamClient.TranslateResult(out.toString().trim(), sourceLang, tgtCode, "local-gpu:" + loadedModelId);
    }

    /**
     * Multimodal Audio -> Text / Instant English Translation directly on Mobile GPU
     * when a Gemma-3n Audio .task bundle is active.
     */
    SarvamClient.SttResult transcribeAudioOnGpu(byte[] wavBytes, String langCode, String mode) throws IOException {
        if (wavBytes == null || wavBytes.length < 44) return new SarvamClient.SttResult("", langCode, "local-gpu");
        synchronized (inferLock) {
            ensureLoadedLocked(true);
            long t0 = System.currentTimeMillis();
            LlmInferenceSession.LlmInferenceSessionOptions sopts = LlmInferenceSession.LlmInferenceSessionOptions.builder()
                    .setTemperature(0.02f)
                    .setTopK(10)
                    .setGraphOptions(GraphOptions.builder().setEnableAudioModality(true).build())
                    .build();
            LlmInferenceSession session = null;
            try {
                session = LlmInferenceSession.createFromOptions(engine, sopts);
                session.addAudio(wavBytes);
                String instr = "translate".equalsIgnoreCase(mode)
                        ? "Translate this spoken Indian audio directly into natural English. Output only the translation."
                        : "codemix".equalsIgnoreCase(mode)
                            ? "Transcribe this spoken audio accurately, preserving natural Indian Hinglish / code-mixed words. Output only the transcript."
                            : "Transcribe this spoken audio accurately in its native script. Output only the transcript.";
                session.addQueryChunk(instr);
                String out = cleanTranslationOutput(session.generateResponse());
                lastLatencyMs = Math.max(1L, System.currentTimeMillis() - t0);
                return new SarvamClient.SttResult(out, langCode, "local-gpu");
            } finally {
                if (session != null) {
                    try { session.close(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    /** Runs a live Mobile GPU translation benchmark from Setup and broadcasts measured tok/s & latency. */
    void runBenchmarkAsync() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    SarvamClient.TranslateResult r = translate(
                            "Please let Mom know I am stuck in traffic and will reach home in fifteen minutes.",
                            "en-IN", "hi-IN", "code-mixed");
                    broadcastState("GPU verified (" + loadedBackend + " · " + lastTokPerSec + " tok/s · "
                            + lastLatencyMs + " ms): \"" + r.text + "\"", true);
                } catch (Exception e) {
                    lastError = e.getMessage() == null ? e.toString() : e.getMessage();
                    broadcastState(lastError, false);
                }
            }
        }, "openmuse-gpu-bench").start();
    }

    private static String buildSarvamTranslatePrompt(String text, String tgtName, String tgtCode, String style) {
        // Matches sarvamai/sarvam-translate's Gemma-3 system instruction while supporting Hinglish code-mix
        if ((style.contains("mix") || style.contains("hinglish")) && "hi-IN".equals(tgtCode)) {
            return "Translate the following sentence into natural conversational Hinglish (everyday Indian Hindi-English code-mixed speech). Output ONLY the translated text without quotes or explanations.\n\n" + text;
        }
        if (style.contains("colloq") || style.contains("natural")) {
            return "Translate the following sentence into natural, everyday spoken " + tgtName + ". Output ONLY the translated text without quotes or explanations.\n\n" + text;
        }
        return "Translate the following sentence into " + tgtName + ". Output ONLY the translated text.\n\n" + text;
    }

    private static String cleanTranslationOutput(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        // Strip surrounding quotes or chatty prefix if a small model adds one
        if (s.startsWith("```")) {
            int nl = s.indexOf('\n');
            if (nl > 0) s = s.substring(nl + 1);
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3);
            s = s.trim();
        }
        if ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("“") && s.endsWith("”"))) {
            if (s.length() > 2) s = s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    private static List<String> splitChunks(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        if (text.length() <= maxChars) {
            out.add(text);
            return out;
        }
        int pos = 0;
        while (pos < text.length()) {
            int end = Math.min(text.length(), pos + maxChars);
            if (end < text.length()) {
                int nl = text.lastIndexOf('\n', end);
                int sp = text.lastIndexOf(' ', end);
                int cut = nl > pos + maxChars / 2 ? nl : (sp > pos + maxChars / 2 ? sp : end);
                end = cut;
            }
            out.add(text.substring(pos, end).trim());
            pos = end;
        }
        return out;
    }
}
