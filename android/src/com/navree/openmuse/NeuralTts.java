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
 * 100% On-Device Studio Human Neural Text-to-Speech via sherpa-onnx (zero API key):
 *   - Kokoro-82M Multilingual INT8 (54 studio voices: Hindi Female/Male hf_alpha, hf_beta,
 *     hm_omega, hm_psi + Studio English af_heart, af_bella, bf_emma, am_fenrir, am_michael)
 *   - Piper Hindi Fast INT8 (20 MB instant Indian voice packs: Priyamvada & Rohan)
 *
 * Returns 24 kHz / 22.05 kHz float32 PCM slices directly to Voice.java's AudioTrack
 * pipeline so hardware-AEC live barge-in halts playback in <20 ms.
 */
final class NeuralTts {

    static final class Pack {
        final String id;
        final String title;
        final String subtitle;
        final String url;
        final int approxMb;
        final boolean kokoro;

        Pack(String id, String title, String subtitle, String url, int approxMb, boolean kokoro) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.url = url;
            this.approxMb = approxMb;
            this.kokoro = kokoro;
        }
    }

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

    /** Downloadable offline neural voice packs (zero API key, Apache-2.0 / MIT weights). */
    static final List<Pack> PACKS = Collections.unmodifiableList(Arrays.asList(
            new Pack(
                    "kokoro-multilang-int8",
                    "Kokoro-82M Studio Neural (Hindi + English · INT8)",
                    "Studio human prosody · 9 curated Indian & English voices (Alpha, Omega, Heart, Bella, Fenrir) · 100% offline",
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/kokoro-int8-multi-lang-v1_0.tar.bz2",
                    126,
                    true
            ),
            new Pack(
                    "piper-hi-priyamvada",
                    "Piper Indian Neural · Priyamvada (Fast · INT8)",
                    "20 MB instant download · natural Hindi & Hinglish female neural voice",
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-priyamvada-medium-int8.tar.bz2",
                    20,
                    false
            ),
            new Pack(
                    "piper-hi-rohan",
                    "Piper Indian Neural · Rohan (Fast · INT8)",
                    "20 MB instant download · natural Hindi & Hinglish male neural voice",
                    "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-piper-hi_IN-rohan-medium-int8.tar.bz2",
                    20,
                    false
            )
    ));

    /** Verified Kokoro-82M v1.0 speaker IDs (matching generate_voices_bin.py 0..53). */
    static final List<Speaker> SPEAKERS = Collections.unmodifiableList(Arrays.asList(
            new Speaker("hf_alpha", 31, "Alpha (Indian Female)", "Warm, natural Hindi, Hinglish & Indian English studio voice", "hi", true),
            new Speaker("hf_beta", 32, "Beta (Indian Female)", "Bright, expressive Hindi & Hinglish conversational voice", "hi", true),
            new Speaker("hm_omega", 33, "Omega (Indian Male)", "Warm, calm Indian male conversational voice", "hi", false),
            new Speaker("hm_psi", 34, "Psi (Indian Male)", "Crisp, clear Indian male assistant voice", "hi", false),
            new Speaker("af_heart", 3, "Heart (Studio English · F)", "Flagship Kokoro studio voice — ultra-human warmth", "en-us", true),
            new Speaker("af_bella", 2, "Bella (Studio English · F)", "Soft, expressive everyday studio voice", "en-us", true),
            new Speaker("bf_emma", 21, "Emma (UK English · F)", "Clear British studio articulation", "en-gb", true),
            new Speaker("am_fenrir", 14, "Fenrir (Studio English · M)", "Deep, composed male studio voice", "en-us", false),
            new Speaker("am_michael", 16, "Michael (Studio English · M)", "Friendly conversational male studio voice", "en-us", false)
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

    private static Pack findPack(String id) {
        for (Pack p : PACKS) if (p.id.equals(id)) return p;
        return null;
    }

    private final Context ctx;
    private final File baseDir;
    private final Object synthLock = new Object();

    private OfflineTts engine;
    private String loadedPackId = "";
    private boolean loadedKokoro;
    private volatile String downloadingId = "";
    private volatile int downloadPercent;
    private volatile long downloadedBytes;
    private volatile long totalBytes;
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

    private File packDir(Pack p) {
        return new File(baseDir, p.id);
    }

    private boolean isPackInstalled(Pack p) {
        File d = packDir(p);
        if (!d.isDirectory()) return false;
        File modelRoot = resolveModelRoot(d);
        if (modelRoot == null) return false;
        File onnx = findOnnxFile(modelRoot);
        File tokens = new File(modelRoot, "tokens.txt");
        File espeak = new File(modelRoot, "espeak-ng-data");
        if (onnx == null || !tokens.isFile() || !espeak.isDirectory()) return false;
        if (p.kokoro && !new File(modelRoot, "voices.bin").isFile()) return false;
        return true;
    }

    private Pack activePack() {
        String pref = Prefs.activeNeuralVoicePack(ctx);
        if (!pref.isEmpty()) {
            Pack p = findPack(pref);
            if (p != null && isPackInstalled(p)) return p;
        }
        for (Pack p : PACKS) {
            if (isPackInstalled(p)) return p;
        }
        return null;
    }

    boolean isReady() {
        return isSupportedAbi() && activePack() != null;
    }

    JSONObject stateJson() {
        Pack active = activePack();
        String activeId = active != null ? active.id : "";
        JSONArray packsArr = new JSONArray();
        for (Pack p : PACKS) {
            boolean installed = isPackInstalled(p);
            packsArr.put(J.o(
                    "id", p.id,
                    "title", p.title,
                    "subtitle", p.subtitle,
                    "approxMb", p.approxMb,
                    "kokoro", p.kokoro,
                    "downloaded", installed,
                    "active", p.id.equals(activeId),
                    "downloading", p.id.equals(downloadingId),
                    "percent", p.id.equals(downloadingId) ? downloadPercent : (installed ? 100 : 0)
            ));
        }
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
                "ready", active != null,
                "activePackId", activeId,
                "activeIsKokoro", active != null && active.kokoro,
                "speaker", curSpk,
                "pace", (double) Prefs.voicePace(ctx),
                "downloadingId", downloadingId,
                "downloadPercent", downloadPercent,
                "downloadedMb", Math.round(downloadedBytes / (1024.0 * 1024.0)),
                "totalMb", Math.round(totalBytes / (1024.0 * 1024.0)),
                "lastError", lastError,
                "packs", packsArr,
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

    // ------------------------------------------------- Download & .tar.bz2 Stream

    String startDownload(final String packId) {
        if (!isSupportedAbi()) return "On-device Neural TTS requires a 64-bit Android phone.";
        if (!downloadingId.isEmpty()) return "A voice pack download is already running.";
        final Pack pack = findPack(packId);
        if (pack == null) return "Unknown neural voice pack.";

        downloadingId = pack.id;
        downloadPercent = 0;
        downloadedBytes = 0;
        totalBytes = pack.approxMb * 1024L * 1024L;
        cancelDownload = false;
        lastError = "";
        broadcastState("Downloading " + pack.title + "…", null);

        new Thread(new Runnable() {
            @Override public void run() {
                runDownloadAndExtract(pack);
            }
        }, "openmuse-tts-dl").start();
        return "ok";
    }

    private void runDownloadAndExtract(Pack pack) {
        File stage = new File(baseDir, pack.id + ".tmp");
        File target = packDir(pack);
        deleteRecursive(stage);
        stage.mkdirs();

        HttpURLConnection c = null;
        TarArchiveInputStream tar = null;
        try {
            if (baseDir.getUsableSpace() < (pack.approxMb * 3L + 80L) * 1024L * 1024L) {
                throw new IOException("Not enough free phone storage for " + pack.title + ".");
            }
            String curUrl = pack.url;
            int redirects = 0;
            while (true) {
                c = (HttpURLConnection) new URL(curUrl).openConnection();
                activeConn = c;
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(45000);
                c.setRequestProperty("User-Agent", "OpenMuse/0.4");
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null || ++redirects > 8) throw new IOException("Too many redirects");
                    curUrl = new URL(new URL(curUrl), loc).toString();
                    continue;
                }
                if (code >= 400) throw new IOException("Voice download failed (HTTP " + code + ")");
                break;
            }

            long len = c.getContentLengthLong();
            totalBytes = len > 0 ? len : pack.approxMb * 1024L * 1024L;
            downloadedBytes = 0L;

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
                    downloadedBytes += n;
                    if (totalBytes > 0) {
                        downloadPercent = (int) Math.min(98, Math.round((downloadedBytes * 100.0) / totalBytes));
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastEmit[0] > 280L) {
                        lastEmit[0] = now;
                        broadcastState(null, null);
                    }
                }
            };

            String stageCanon = stage.getCanonicalPath() + File.separator;
            tar = new TarArchiveInputStream(new BZip2CompressorInputStream(counted));
            TarArchiveEntry entry;
            byte[] buf = new byte[65536];
            while ((entry = tar.getNextTarEntry()) != null) {
                if (cancelDownload) throw new IOException("Download cancelled.");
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
                            if (cancelDownload) throw new IOException("Download cancelled.");
                            fos.write(buf, 0, n);
                        }
                    } finally {
                        fos.close();
                    }
                }
            }
            tar.close();
            tar = null;

            File root = resolveModelRoot(stage);
            if (root == null || findOnnxFile(root) == null || !new File(root, "tokens.txt").isFile()) {
                throw new IOException("Extracted voice archive was incomplete.");
            }
            deleteRecursive(target);
            if (!stage.renameTo(target)) {
                throw new IOException("Could not finalize voice directory.");
            }
            Prefs.prefs(ctx).edit().putString("activeNeuralVoicePack", pack.id).apply();
            synchronized (synthLock) {
                unloadLocked();
            }
            downloadingId = "";
            downloadPercent = 100;
            broadcastState(pack.title + " installed and active (100% offline, zero API key).", true);
        } catch (Exception e) {
            deleteRecursive(stage);
            lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            AppLog.i("neural-tts download: " + lastError);
            downloadingId = "";
            broadcastState(lastError, false);
        } finally {
            activeConn = null;
            try { if (tar != null) tar.close(); } catch (Exception ignored) {}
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

    void selectPack(String packId) {
        Pack p = findPack(packId);
        if (p == null || !isPackInstalled(p)) return;
        Prefs.prefs(ctx).edit().putString("activeNeuralVoicePack", p.id).apply();
        synchronized (synthLock) {
            if (!p.id.equals(loadedPackId)) unloadLocked();
        }
        broadcastState("Switched studio voice engine to " + p.title, true);
    }

    void deletePack(String packId) {
        Pack p = findPack(packId);
        if (p == null) return;
        synchronized (synthLock) {
            if (p.id.equals(loadedPackId)) unloadLocked();
        }
        deleteRecursive(packDir(p));
        broadcastState("Removed " + p.title + " from phone storage.", true);
    }

    // --------------------------------------------------- Synthesis (sherpa-onnx)

    AudioSlice synthesize(String sentence, String targetBcp47, String speakerCode, float speed) throws IOException {
        String clean = sentence == null ? "" : sentence.trim();
        if (clean.isEmpty()) return null;
        float clampedSpeed = Math.max(0.75f, Math.min(1.40f, speed <= 0 ? 1.02f : speed));

        synchronized (synthLock) {
            ensureLoadedLocked();
            if (engine == null) throw new IOException("Neural TTS engine unavailable.");

            GeneratedAudio audio;
            if (loadedKokoro) {
                Speaker sp = findSpeaker(speakerCode);
                boolean hindiText = isHindiOrIndic(clean, targetBcp47);
                int sid = sp.sid;
                String langCode;
                if (hindiText) {
                    langCode = "hi";
                    // If an English voice is selected while speaking Devanagari Hindi, use matching-gender Indian voice
                    if (!"hi".equals(sp.kokoroLang) && hasDevanagari(clean)) {
                        sid = sp.female ? 31 /* hf_alpha */ : 33 /* hm_omega */;
                    }
                } else {
                    // Pure English text: use English phonemization ("en-us" or "en-gb") while keeping chosen speaker's voice timbre!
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

            if (audio == null || audio.getSamples() == null || audio.getSamples().length == 0) {
                throw new IOException("Neural TTS generated empty audio.");
            }
            return new AudioSlice(audio.getSamples(), audio.getSampleRate());
        }
    }

    private void ensureLoadedLocked() throws IOException {
        Pack pack = activePack();
        if (pack == null) throw new IOException("No studio neural voice pack downloaded yet.");
        if (engine != null && pack.id.equals(loadedPackId)) return;

        unloadLocked();
        File root = resolveModelRoot(packDir(pack));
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

            if (pack.kokoro) {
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
            loadedPackId = pack.id;
            loadedKokoro = pack.kokoro;
            AppLog.i("neural-tts: loaded " + pack.id + " (" + threads + " threads) in " + (System.currentTimeMillis() - t0) + "ms");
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

    // ----------------------------------------------------------------- Helpers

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
