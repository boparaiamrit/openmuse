package com.navree.openmuse;

import android.content.Context;
import android.os.Build;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.GenerationConfig;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.navree.openmuse.core.AudioUtil;
import com.navree.openmuse.core.J;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Out-of-the-Box Offline Indian Neural Text-to-Speech via sherpa-onnx (zero API key):
 *   1. Built-in Pack ("builtin-indian", bundled inside assets/voice/builtin-indian.tar.bz2):
 *      Unpacked automatically on first launch so OpenMuse speaks with a natural
 *      Indian neural voice (Priyamvada) immediately after install with zero downloads.
 *   2. Optional Single HD Upgrade ("kokoro-multilang-int8", 126 MB):
 *      Kokoro-82M Studio Neural (Hindi + English, 9 curated studio voices).
 *
 * Uses commons-compress 1.21 (zero external dependencies) and catches Throwable
 * across every background & JNI boundary so no failure can ever crash the app.
 */
final class NeuralTts {
    static final String BUILTIN_ASSET = "voice/builtin-indian.tar.bz2";
    static final String BUILTIN_ID = "builtin-indian";
    static final String KOKORO_ID = "kokoro-multilang-int8";
    private static final String KOKORO_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2";

    static final class Speaker {
        final String id;
        final int sid;
        final String name;
        final String desc;
        final String kokoroLang;
        final boolean female;

        Speaker(String id, int sid, String name, String desc, String kokoroLang, boolean female) {
            this.id = id;
            this.sid = sid;
            this.name = name;
            this.desc = desc;
            this.kokoroLang = kokoroLang;
            this.female = female;
        }
    }

    static final List<Speaker> SPEAKERS = Collections.unmodifiableList(Arrays.asList(
            new Speaker("hf_alpha", 31, "Alpha (Indian Female)", "Warm studio Hindi, Hinglish & Indian English", "hi", true),
            new Speaker("hf_beta", 32, "Beta (Indian Female)", "Bright expressive Hindi & Hinglish", "hi", true),
            new Speaker("hm_omega", 33, "Omega (Indian Male)", "Warm calm Indian male voice", "hi", false),
            new Speaker("hm_psi", 34, "Psi (Indian Male)", "Crisp clear Indian male voice", "hi", false),
            new Speaker("af_heart", 3, "Heart (Studio English · F)", "Flagship warm studio English voice", "en-us", true),
            new Speaker("af_bella", 2, "Bella (Studio English · F)", "Soft expressive English voice", "en-us", true),
            new Speaker("bf_emma", 21, "Emma (UK English · F)", "Clear British studio voice", "en-gb", true),
            new Speaker("am_fenrir", 14, "Fenrir (Studio English · M)", "Deep calm male English voice", "en-us", false),
            new Speaker("am_michael", 16, "Michael (Studio English · M)", "Natural male English voice", "en-us", false)
    ));

    static final class AudioSlice {
        final float[] samples;
        final int sampleRate;

        AudioSlice(float[] samples, int sampleRate) {
            this.samples = samples;
            this.sampleRate = sampleRate;
        }
    }

    private static NeuralTts instance;

    static synchronized NeuralTts get(Context c) {
        if (instance == null) instance = new NeuralTts(c.getApplicationContext());
        return instance;
    }

    static String normalizeSpeaker(String id) {
        if (id != null) {
            String clean = id.trim().toLowerCase(Locale.ROOT);
            for (Speaker s : SPEAKERS) if (s.id.equals(clean)) return s.id;
        }
        return "hf_alpha";
    }

    private static Speaker findSpeaker(String id) {
        String norm = normalizeSpeaker(id);
        for (Speaker s : SPEAKERS) if (s.id.equals(norm)) return s;
        return SPEAKERS.get(0);
    }

    private final Context ctx;
    private final File baseDir;
    private final Object synthLock = new Object();
    private final Object unpackLock = new Object();

    private OfflineTts engine;
    private String loadedPackId = "";
    private boolean loadedKokoro;
    private volatile boolean warmingUp;
    private volatile boolean downloadingHd;
    private volatile int downloadPercent;
    private volatile boolean cancelDownload;
    private volatile HttpURLConnection activeConn;
    private volatile String lastError = "";

    private NeuralTts(Context ctx) {
        this.ctx = ctx;
        this.baseDir = new File(ctx.getFilesDir(), "neural-tts");
        if (!this.baseDir.exists()) this.baseDir.mkdirs();
    }

    static boolean isSupportedAbi() {
        if (Build.SUPPORTED_64_BIT_ABIS == null) return false;
        for (String abi : Build.SUPPORTED_64_BIT_ABIS) {
            if ("arm64-v8a".equals(abi) || "x86_64".equals(abi)) return true;
        }
        return false;
    }

    /** Unpacks the built-in 20 MB Indian neural voice in the background right on app launch. */
    void warmUpAsync() {
        if (!isSupportedAbi() || warmingUp || isPackInstalled(BUILTIN_ID, false)) return;
        warmingUp = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ensureBuiltinInstalled();
                    broadcastState(null, null);
                } catch (Throwable t) {
                    AppLog.i("neural-tts warmup: " + t);
                } finally {
                    warmingUp = false;
                }
            }
        }, "openmuse-tts-warmup").start();
    }

    private boolean hasBundledAsset() {
        InputStream in = null;
        try {
            in = ctx.getAssets().open(BUILTIN_ASSET);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
        }
    }

    private void ensureBuiltinInstalled() throws IOException {
        synchronized (unpackLock) {
            if (isPackInstalled(BUILTIN_ID, false)) return;
            File stage = new File(baseDir, BUILTIN_ID + ".tmp");
            File target = new File(baseDir, BUILTIN_ID);
            deleteRecursive(stage);
            stage.mkdirs();
            long t0 = System.currentTimeMillis();
            InputStream assetIn = null;
            try {
                assetIn = new BufferedInputStream(ctx.getAssets().open(BUILTIN_ASSET), 65536);
                extractTarBz2(assetIn, stage, false);
                File root = resolveModelRoot(stage);
                if (root == null || findOnnxFile(root) == null || !new File(root, "tokens.txt").isFile()) {
                    throw new IOException("Bundled Indian voice asset incomplete.");
                }
                deleteRecursive(target);
                if (!stage.renameTo(target)) {
                    throw new IOException("Could not finalize built-in voice folder.");
                }
                AppLog.i("neural-tts: unpacked built-in Indian voice in " + (System.currentTimeMillis() - t0) + "ms");
            } catch (Throwable t) {
                deleteRecursive(stage);
                throw new IOException("Built-in voice unpack failed: " + t.getMessage());
            } finally {
                try { if (assetIn != null) assetIn.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private boolean isPackInstalled(String id, boolean kokoro) {
        File d = new File(baseDir, id);
        if (!d.isDirectory()) return false;
        File modelRoot = resolveModelRoot(d);
        if (modelRoot == null) return false;
        File onnx = findOnnxFile(modelRoot);
        File tokens = new File(modelRoot, "tokens.txt");
        File espeak = new File(modelRoot, "espeak-ng-data");
        if (onnx == null || !tokens.isFile() || !espeak.isDirectory()) return false;
        if (kokoro && !new File(modelRoot, "voices.bin").isFile()) return false;
        return true;
    }

    boolean isHdInstalled() {
        return isPackInstalled(KOKORO_ID, true);
    }

    boolean isBuiltinAvailable() {
        return isPackInstalled(BUILTIN_ID, false) || hasBundledAsset();
    }

    boolean isReady() {
        return isSupportedAbi() && (isHdInstalled() || isBuiltinAvailable());
    }

    private String chooseActivePackId() {
        String pref = Prefs.activeNeuralVoicePack(ctx);
        if (KOKORO_ID.equals(pref) && isHdInstalled()) return KOKORO_ID;
        if (BUILTIN_ID.equals(pref) && isPackInstalled(BUILTIN_ID, false)) return BUILTIN_ID;
        if (isHdInstalled()) return KOKORO_ID;
        return BUILTIN_ID;
    }

    JSONObject stateJson() {
        boolean hdInstalled = isHdInstalled();
        boolean builtinReady = isBuiltinAvailable();
        String activeId = hdInstalled && !BUILTIN_ID.equals(Prefs.activeNeuralVoicePack(ctx))
                ? KOKORO_ID : (builtinReady ? BUILTIN_ID : "");
        JSONArray spkArr = new JSONArray();
        String curSpk = Prefs.neuralSpeaker(ctx);
        for (Speaker s : SPEAKERS) {
            spkArr.put(J.o(
                    "id", s.id,
                    "sid", s.sid,
                    "name", s.name,
                    "desc", s.desc,
                    "female", s.female,
                    "selected", s.id.equals(curSpk)
            ));
        }
        return J.o(
                "supported", isSupportedAbi(),
                "ready", !activeId.isEmpty(),
                "builtinReady", builtinReady,
                "hdInstalled", hdInstalled,
                "activePackId", activeId,
                "activeLabel", KOKORO_ID.equals(activeId)
                        ? "Kokoro-82M Studio HD (Hindi & English)"
                        : "Priyamvada · Built-in Indian Neural Voice",
                "speaker", curSpk,
                "pace", (double) Prefs.voicePace(ctx),
                "downloadingHd", downloadingHd,
                "downloadPercent", downloadPercent,
                "lastError", lastError,
                "speakers", spkArr
        );
    }

    private void broadcastState(String message, Boolean ok) {
        Brain b = Brain.peek();
        if (b == null) return;
        JSONObject ev = stateJson();
        J.put(ev, "type", "neural-tts");
        if (message != null) J.put(ev, "message", message);
        if (ok != null) J.put(ev, "ok", ok);
        b.broadcast(ev);
    }

    // ----------------------------------------- Optional Kokoro-82M HD Download

    String startHdDownload() {
        return startHdDownloadFromUrl(KOKORO_URL);
    }

    String startHdDownloadFromUrl(final String downloadUrl) {
        if (!isSupportedAbi()) return "Neural TTS requires a 64-bit Android device.";
        if (downloadingHd) return "Studio HD voice download is already in progress.";
        downloadingHd = true;
        downloadPercent = 0;
        cancelDownload = false;
        lastError = "";
        broadcastState("Downloading Kokoro-82M Studio HD Voices…", null);

        new Thread(new Runnable() {
            @Override public void run() {
                runHdDownload(downloadUrl);
            }
        }, "openmuse-tts-dl").start();
        return "ok";
    }

    private void runHdDownload(String url) {
        File stage = new File(baseDir, KOKORO_ID + ".tmp");
        File target = new File(baseDir, KOKORO_ID);
        deleteRecursive(stage);
        stage.mkdirs();

        HttpURLConnection c = null;
        try {
            if (baseDir.getUsableSpace() < 420L * 1024L * 1024L) {
                throw new IOException("Need at least 420 MB free phone storage for Studio HD Voices.");
            }
            String curUrl = url;
            int redirects = 0;
            while (true) {
                c = (HttpURLConnection) new URL(curUrl).openConnection();
                activeConn = c;
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(45000);
                c.setRequestProperty("User-Agent", "OpenMuse/0.5");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null || ++redirects > 8) throw new IOException("Too many redirects");
                    curUrl = new URL(new URL(curUrl), loc).toString();
                    continue;
                }
                if (code >= 400) throw new IOException("Studio voice download failed (HTTP " + code + ")");
                break;
            }

            final long total = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : 126L * 1024L * 1024L;
            final long[] got = {0L};
            final long[] lastEmit = {0L};
            InputStream counted = new FilterInputStream(new BufferedInputStream(c.getInputStream(), 65536)) {
                @Override public int read() throws IOException {
                    int b = super.read();
                    if (b >= 0) step(1);
                    return b;
                }
                @Override public int read(byte[] b, int off, int count) throws IOException {
                    int n = super.read(b, off, count);
                    if (n > 0) step(n);
                    return n;
                }
                private void step(int n) throws IOException {
                    if (cancelDownload) throw new IOException("Download cancelled.");
                    got[0] += n;
                    downloadPercent = (int) Math.min(98, Math.round((got[0] * 100.0) / total));
                    long now = System.currentTimeMillis();
                    if (now - lastEmit[0] > 280L) {
                        lastEmit[0] = now;
                        broadcastState(null, null);
                    }
                }
            };

            extractTarBz2(counted, stage, true);

            File root = resolveModelRoot(stage);
            if (root == null || findOnnxFile(root) == null
                    || !new File(root, "tokens.txt").isFile()
                    || !new File(root, "voices.bin").isFile()) {
                throw new IOException("Extracted Studio HD voice archive was incomplete.");
            }
            deleteRecursive(target);
            if (!stage.renameTo(target)) {
                throw new IOException("Could not finalize Studio HD voice directory.");
            }
            Prefs.prefs(ctx).edit().putString("activeNeuralVoicePack", KOKORO_ID).apply();
            synchronized (synthLock) {
                unloadLocked();
            }
            downloadingHd = false;
            downloadPercent = 100;
            broadcastState("Kokoro-82M Studio HD Voices installed and active.", true);
        } catch (Throwable t) {
            deleteRecursive(stage);
            lastError = t.getMessage() == null ? t.toString() : t.getMessage();
            AppLog.i("neural-tts hd download: " + t.getClass().getSimpleName() + ": " + lastError);
            downloadingHd = false;
            broadcastState(lastError, false);
        } finally {
            activeConn = null;
            if (c != null) {
                try { c.disconnect(); } catch (Throwable ignored) {}
            }
        }
    }

    private void extractTarBz2(InputStream src, File stage, boolean checkCancel) throws IOException {
        String stageCanon = stage.getCanonicalPath() + File.separator;
        TarArchiveInputStream tar = null;
        try {
            tar = new TarArchiveInputStream(new BZip2CompressorInputStream(src));
            TarArchiveEntry entry;
            byte[] buf = new byte[65536];
            while ((entry = tar.getNextTarEntry()) != null) {
                if (checkCancel && cancelDownload) throw new IOException("Download cancelled.");
                String name = entry.getName();
                if (name == null || name.isEmpty()) continue;
                File outFile = new File(stage, name);
                String outCanon = outFile.getCanonicalPath();
                if (!outCanon.startsWith(stageCanon)) {
                    throw new IOException("Blocked unsafe archive entry: " + name);
                }
                if (entry.isDirectory()) {
                    outFile.mkdirs();
                } else if (entry.isFile()) {
                    File parent = outFile.getParentFile();
                    if (parent != null && !parent.exists()) parent.mkdirs();
                    FileOutputStream fos = new FileOutputStream(outFile);
                    try {
                        int n;
                        while ((n = tar.read(buf)) > 0) {
                            if (checkCancel && cancelDownload) throw new IOException("Download cancelled.");
                            fos.write(buf, 0, n);
                        }
                    } finally {
                        fos.close();
                    }
                }
            }
        } finally {
            if (tar != null) {
                try { tar.close(); } catch (Throwable ignored) {}
            }
        }
    }

    void cancelDownload() {
        cancelDownload = true;
        HttpURLConnection c = activeConn;
        if (c != null) {
            try { c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    void selectPack(String packId) {
        if (KOKORO_ID.equals(packId) && isHdInstalled()) {
            Prefs.prefs(ctx).edit().putString("activeNeuralVoicePack", KOKORO_ID).apply();
        } else {
            Prefs.prefs(ctx).edit().putString("activeNeuralVoicePack", BUILTIN_ID).apply();
        }
        synchronized (synthLock) {
            unloadLocked();
        }
        broadcastState("Voice engine updated.", true);
    }

    void deleteHdPack() {
        synchronized (synthLock) {
            if (KOKORO_ID.equals(loadedPackId)) unloadLocked();
        }
        deleteRecursive(new File(baseDir, KOKORO_ID));
        Prefs.prefs(ctx).edit().putString("activeNeuralVoicePack", BUILTIN_ID).apply();
        broadcastState("Removed Studio HD pack — using Built-in Indian Neural Voice.", true);
    }

    // --------------------------------------------------- Synthesis (sherpa-onnx)

    AudioSlice synthesize(String sentence, String targetBcp47, String speakerCode, float speed) throws IOException {
        String raw = sentence == null ? "" : sentence.trim();
        if (raw.isEmpty()) return null;
        String clean = AudioUtil.toSpokenIndian(raw, targetBcp47);
        float clampedSpeed = Math.max(0.78f, Math.min(1.35f, speed <= 0 ? 1.02f : speed));

        if (!isPackInstalled(BUILTIN_ID, false) && !isHdInstalled()) {
            ensureBuiltinInstalled();
        }

        synchronized (synthLock) {
            ensureLoadedLocked();
            if (engine == null) throw new IOException("Neural TTS engine unavailable.");

            GeneratedAudio audio;
            try {
                if (loadedKokoro) {
                    Speaker sp = findSpeaker(speakerCode);
                    boolean hindiText = isHindiOrIndic(clean, targetBcp47);
                    int sid = sp.sid;
                    String langCode;
                    if (hindiText) {
                        langCode = "hi";
                        if (!"hi".equals(sp.kokoroLang) && hasDevanagari(clean)) {
                            sid = sp.female ? 31 : 33;
                        }
                    } else {
                        langCode = "en-gb".equals(sp.kokoroLang) ? "en-gb" : "en-us";
                    }
                    GenerationConfig gc = new GenerationConfig();
                    gc.setSid(sid);
                    gc.setSpeed(clampedSpeed);
                    gc.setSilenceScale(0.22f);
                    Map<String, String> extra = new HashMap<>();
                    extra.put("lang", langCode);
                    gc.setExtra(extra);
                    audio = engine.generateWithConfig(clean, gc);
                } else {
                    audio = engine.generate(clean, 0, clampedSpeed);
                }
            } catch (Throwable t) {
                throw new IOException("Neural synthesis error: " + t.getMessage());
            }

            if (audio == null || audio.getSamples() == null || audio.getSamples().length == 0) {
                throw new IOException("Neural TTS generated empty audio.");
            }
            float[] samples = audio.getSamples();
            int sr = audio.getSampleRate();
            float peak = 0f;
            for (int i = 0; i < samples.length; i += 16) {
                float a = Math.abs(samples[i]);
                if (a > peak) peak = a;
            }
            long durMs = sr > 0 ? (samples.length * 1000L / sr) : 0L;
            AppLog.i(String.format(Locale.US, "neural-tts: synth pack=%s sr=%d samples=%d durMs=%d peak=%.3f",
                    loadedPackId, sr, samples.length, durMs, peak));
            return new AudioSlice(samples, sr);
        }
    }

    private void ensureLoadedLocked() throws IOException {
        String wantId = chooseActivePackId();
        boolean kokoro = KOKORO_ID.equals(wantId);
        if (!isPackInstalled(wantId, kokoro)) {
            ensureBuiltinInstalled();
            wantId = BUILTIN_ID;
            kokoro = false;
        }
        if (engine != null && wantId.equals(loadedPackId)) return;

        unloadLocked();
        File root = resolveModelRoot(new File(baseDir, wantId));
        if (root == null) throw new IOException("Voice pack folder missing.");
        File onnx = findOnnxFile(root);
        if (onnx == null) throw new IOException("ONNX voice model missing.");

        int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        long t0 = System.currentTimeMillis();
        try {
            OfflineTtsModelConfig modelCfg = new OfflineTtsModelConfig();
            modelCfg.setNumThreads(threads);
            modelCfg.setProvider("cpu");
            modelCfg.setDebug(false);

            if (kokoro) {
                OfflineTtsKokoroModelConfig k = new OfflineTtsKokoroModelConfig();
                k.setModel(onnx.getAbsolutePath());
                k.setVoices(new File(root, "voices.bin").getAbsolutePath());
                k.setTokens(new File(root, "tokens.txt").getAbsolutePath());
                k.setDataDir(new File(root, "espeak-ng-data").getAbsolutePath());
                File usLex = new File(root, "lexicon-us-en.txt");
                File gbLex = new File(root, "lexicon-gb-en.txt");
                if (usLex.isFile()) {
                    k.setLexicon(gbLex.isFile()
                            ? usLex.getAbsolutePath() + "," + gbLex.getAbsolutePath()
                            : usLex.getAbsolutePath());
                }
                k.setLang("en-us");
                k.setLengthScale(1.0f);
                modelCfg.setKokoro(k);
            } else {
                OfflineTtsVitsModelConfig v = new OfflineTtsVitsModelConfig();
                v.setModel(onnx.getAbsolutePath());
                v.setTokens(new File(root, "tokens.txt").getAbsolutePath());
                v.setDataDir(new File(root, "espeak-ng-data").getAbsolutePath());
                File lex = new File(root, "lexicon.txt");
                if (lex.isFile()) v.setLexicon(lex.getAbsolutePath());
                v.setLengthScale(1.0f);
                modelCfg.setVits(v);
            }

            OfflineTtsConfig cfg = new OfflineTtsConfig();
            cfg.setModel(modelCfg);
            cfg.setMaxNumSentences(1);
            cfg.setSilenceScale(0.22f);

            engine = new OfflineTts(null, cfg);
            loadedPackId = wantId;
            loadedKokoro = kokoro;
            AppLog.i("neural-tts: loaded " + wantId + " (" + threads + " threads) in " + (System.currentTimeMillis() - t0) + "ms");
        } catch (Throwable t) {
            unloadLocked();
            lastError = "Could not initialize Neural TTS: " + t.getMessage();
            throw new IOException(lastError);
        }
    }

    private void unloadLocked() {
        if (engine != null) {
            try { engine.release(); } catch (Throwable ignored) {}
            engine = null;
        }
        loadedPackId = "";
        loadedKokoro = false;
    }

    private static File resolveModelRoot(File dir) {
        if (dir == null || !dir.isDirectory()) return null;
        if (new File(dir, "tokens.txt").isFile()) return dir;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File f : children) {
                if (f.isDirectory() && new File(f, "tokens.txt").isFile()) return f;
            }
        }
        return null;
    }

    private static File findOnnxFile(File root) {
        if (root == null || !root.isDirectory()) return null;
        File int8 = new File(root, "model.int8.onnx");
        if (int8.isFile()) return int8;
        File std = new File(root, "model.onnx");
        if (std.isFile()) return std;
        File[] files = root.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".onnx")) return f;
            }
        }
        return null;
    }

    private static boolean hasDevanagari(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) return true;
        }
        return false;
    }

    private static boolean isHindiOrIndic(String text, String targetBcp47) {
        if (hasDevanagari(text)) return true;
        return targetBcp47 != null && (targetBcp47.startsWith("hi") || targetBcp47.startsWith("mr") || targetBcp47.startsWith("ne"));
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        f.delete();
    }
}
