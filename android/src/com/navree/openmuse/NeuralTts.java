package com.navree.openmuse;

import android.content.Context;
import android.os.Build;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.navree.openmuse.core.J;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Built-in offline professional English Neural Text-to-Speech via sherpa-onnx.
 *
 * Bundles Lessac (en_US-lessac-medium-int8) directly inside assets/voice/en-voice.zip
 * and unpacks once on first launch via Android's native zlib ZipInputStream.
 * Zero downloads, zero external archive JARs, zero API keys.
 */
final class NeuralTts {
    static final String BUILTIN_ASSET = "voice/en-voice.zip";
    static final String PACK_DIR = "en-lessac";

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

    private final Context ctx;
    private final File baseDir;
    private final Object synthLock = new Object();
    private final Object unpackLock = new Object();

    private OfflineTts engine;
    private volatile boolean warmingUp;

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

    void warmUpAsync() {
        if (!isSupportedAbi() || warmingUp || isInstalled()) return;
        warmingUp = true;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ensureInstalled();
                    Brain b = Brain.peek();
                    if (b != null) b.broadcast(J.put(stateJson(), "type", "neural-tts"));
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

    private boolean isInstalled() {
        File d = new File(baseDir, PACK_DIR);
        File root = resolveModelRoot(d);
        if (root == null) return false;
        return findOnnxFile(root) != null
                && new File(root, "tokens.txt").isFile()
                && new File(root, "espeak-ng-data").isDirectory();
    }

    boolean isReady() {
        return isSupportedAbi() && (isInstalled() || hasBundledAsset());
    }

    JSONObject stateJson() {
        boolean ready = isReady();
        return J.o(
                "supported", isSupportedAbi(),
                "ready", ready,
                "activeLabel", "Studio English Neural Voice (Offline)",
                "pace", (double) Prefs.voicePace(ctx)
        );
    }

    private void ensureInstalled() throws IOException {
        synchronized (unpackLock) {
            if (isInstalled()) return;
            File stage = new File(baseDir, PACK_DIR + ".tmp");
            File target = new File(baseDir, PACK_DIR);
            deleteRecursive(stage);
            stage.mkdirs();
            long t0 = System.currentTimeMillis();
            ZipInputStream zis = null;
            try {
                String stageBaseCanon = stage.getCanonicalPath();
                String stageCanon = stageBaseCanon + File.separator;
                zis = new ZipInputStream(new BufferedInputStream(ctx.getAssets().open(BUILTIN_ASSET), 65536));
                ZipEntry entry;
                byte[] buf = new byte[65536];
                while ((entry = zis.getNextEntry()) != null) {
                    String name = entry.getName();
                    if (name == null || name.isEmpty() || name.equals(".") || name.equals("./")) {
                        zis.closeEntry();
                        continue;
                    }
                    File outFile = new File(stage, name);
                    String outCanon = outFile.getCanonicalPath();
                    if (!outCanon.startsWith(stageCanon) && !(entry.isDirectory() && outCanon.equals(stageBaseCanon))) {
                        throw new IOException("Blocked unsafe zip entry: " + name);
                    }
                    if (entry.isDirectory()) {
                        outFile.mkdirs();
                    } else {
                        File parent = outFile.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        FileOutputStream fos = new FileOutputStream(outFile);
                        try {
                            int n;
                            while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                        } finally {
                            fos.close();
                        }
                    }
                    zis.closeEntry();
                }
                File root = resolveModelRoot(stage);
                if (root == null || findOnnxFile(root) == null || !new File(root, "tokens.txt").isFile()) {
                    throw new IOException("Bundled English voice asset incomplete.");
                }
                deleteRecursive(target);
                if (!stage.renameTo(target)) {
                    throw new IOException("Could not finalize English voice directory.");
                }
                AppLog.i("neural-tts: unpacked built-in English voice in " + (System.currentTimeMillis() - t0) + "ms");
            } catch (Throwable t) {
                deleteRecursive(stage);
                throw new IOException("English voice unpack failed: " + t.getMessage());
            } finally {
                if (zis != null) {
                    try { zis.close(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    AudioSlice synthesize(String sentence, float speed) throws IOException {
        String clean = sentence == null ? "" : sentence.trim();
        if (clean.isEmpty()) return null;
        float clampedSpeed = Math.max(0.80f, Math.min(1.30f, speed <= 0 ? 1.0f : speed));

        if (!isInstalled()) ensureInstalled();

        synchronized (synthLock) {
            ensureLoadedLocked();
            if (engine == null) throw new IOException("English neural TTS unavailable.");

            GeneratedAudio audio;
            try {
                audio = engine.generate(clean, 0, clampedSpeed);
            } catch (Throwable t) {
                throw new IOException("Neural synthesis error: " + t.getMessage());
            }
            if (audio == null || audio.getSamples() == null || audio.getSamples().length == 0) {
                throw new IOException("Neural TTS returned empty audio.");
            }
            float[] samples = audio.getSamples();
            int sr = audio.getSampleRate();
            float peak = 0f;
            for (int i = 0; i < samples.length; i += 16) {
                float a = Math.abs(samples[i]);
                if (a > peak) peak = a;
            }
            long durMs = sr > 0 ? (samples.length * 1000L / sr) : 0L;
            AppLog.i(String.format(Locale.US, "neural-tts: synth pack=en-lessac sr=%d samples=%d durMs=%d peak=%.3f",
                    sr, samples.length, durMs, peak));
            return new AudioSlice(samples, sr);
        }
    }

    private void ensureLoadedLocked() throws IOException {
        if (engine != null) return;
        if (!isInstalled()) ensureInstalled();
        File root = resolveModelRoot(new File(baseDir, PACK_DIR));
        if (root == null) throw new IOException("English voice directory missing.");
        File onnx = findOnnxFile(root);
        if (onnx == null) throw new IOException("English ONNX model missing.");

        int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        long t0 = System.currentTimeMillis();
        try {
            OfflineTtsVitsModelConfig v = new OfflineTtsVitsModelConfig();
            v.setModel(onnx.getAbsolutePath());
            v.setTokens(new File(root, "tokens.txt").getAbsolutePath());
            v.setDataDir(new File(root, "espeak-ng-data").getAbsolutePath());
            v.setLengthScale(1.0f);

            OfflineTtsModelConfig modelCfg = new OfflineTtsModelConfig();
            modelCfg.setNumThreads(threads);
            modelCfg.setProvider("cpu");
            modelCfg.setDebug(false);
            modelCfg.setVits(v);

            OfflineTtsConfig cfg = new OfflineTtsConfig();
            cfg.setModel(modelCfg);
            cfg.setMaxNumSentences(1);
            cfg.setSilenceScale(0.20f);

            engine = new OfflineTts(null, cfg);
            AppLog.i("neural-tts: loaded en-lessac (" + threads + " threads) in " + (System.currentTimeMillis() - t0) + "ms");
        } catch (Throwable t) {
            if (engine != null) {
                try { engine.release(); } catch (Throwable ignored) {}
                engine = null;
            }
            throw new IOException("Could not load English Neural TTS: " + t.getMessage());
        }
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
        File[] files = root.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().endsWith(".onnx")) return f;
            }
        }
        return null;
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
