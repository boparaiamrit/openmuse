package com.navree.openmuse;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.MetaClient;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * App settings, Meta Model API key (encrypted with an AES-256-GCM key that
 * never leaves Android Keystore), Muse Voice + Studio Neural TTS preferences,
 * Mobile GPU model preferences, and the monthly spend counter.
 */
final class Prefs {
    private Prefs() {}

    private static final String ALIAS = "openmuse-api-key";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("openmuse", Context.MODE_PRIVATE); }

    // --------------------------------------------------------- keystore AES

    private static SecretKey keystoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return g.generateKey();
    }

    private static String storeEncrypted(Context c, String prefix, String raw, int minLen) {
        String k = raw == null ? "" : raw.trim();
        if (k.isEmpty()) return "The key is empty.";
        if (k.contains(" ") || k.length() < minLen) return "That does not look like an API key.";
        try {
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.ENCRYPT_MODE, keystoreKey());
            byte[] enc = ci.doFinal(k.getBytes(StandardCharsets.UTF_8));
            prefs(c).edit()
                    .putString(prefix + "Iv", Base64.encodeToString(ci.getIV(), Base64.NO_WRAP))
                    .putString(prefix + "Data", Base64.encodeToString(enc, Base64.NO_WRAP))
                    .putString(prefix + "Hint", k.substring(Math.max(0, k.length() - 4))).apply();
            return "ok";
        } catch (Exception e) {
            AppLog.i(prefix + ": cannot store: " + e.getClass().getSimpleName());
            return "Could not store the key securely on this phone.";
        }
    }

    private static void clearEncrypted(Context c, String prefix) {
        prefs(c).edit().remove(prefix + "Iv").remove(prefix + "Data").remove(prefix + "Hint").apply();
    }

    private static String loadEncrypted(Context c, String prefix) {
        SharedPreferences p = prefs(c);
        String iv = p.getString(prefix + "Iv", null), data = p.getString(prefix + "Data", null);
        if (iv == null || data == null) return "";
        try {
            Cipher ci = Cipher.getInstance("AES/GCM/NoPadding");
            ci.init(Cipher.DECRYPT_MODE, keystoreKey(), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(ci.doFinal(Base64.decode(data, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            AppLog.i(prefix + ": cannot decrypt (" + e.getClass().getSimpleName() + "); please enter it again");
            return "";
        }
    }

    // --------------------------------------------------------- Meta API key

    static String setApiKey(Context c, String key) { return storeEncrypted(c, "key", key, 12); }
    static void clearApiKey(Context c) { clearEncrypted(c, "key"); }
    private static String appKey(Context c) { return loadEncrypted(c, "key"); }

    /** The key from this phone's settings, else the one baked in from .env at build time. */
    static String apiKey(Context c) {
        String k = appKey(c);
        return !k.isEmpty() ? k : BuildKey.KEY;
    }

    static String keySource(Context c) {
        if (!appKey(c).isEmpty()) return "app";
        return BuildKey.KEY.isEmpty() ? "none" : "build";
    }

    static String keyHint(Context c) {
        String src = keySource(c);
        if (src.equals("app")) return "…" + prefs(c).getString("keyHint", "");
        if (src.equals("build")) return "…" + BuildKey.KEY.substring(Math.max(0, BuildKey.KEY.length() - 4));
        return "";
    }

    // ----------------------------------------- Hugging Face token & Local GPU

    static String setHfToken(Context c, String token) { return storeEncrypted(c, "hfToken", token, 8); }
    static void clearHfToken(Context c) { clearEncrypted(c, "hfToken"); }
    static String hfToken(Context c) { return loadEncrypted(c, "hfToken"); }
    static boolean hasHfToken(Context c) { return !hfToken(c).isEmpty(); }
    static String hfTokenHint(Context c) {
        return hasHfToken(c) ? "…" + prefs(c).getString("hfTokenHint", "") : "";
    }

    static String activeLocalGpuModel(Context c) { return prefs(c).getString("activeLocalGpuModel", ""); }
    static String customLocalGpuUrl(Context c) { return prefs(c).getString("customLocalGpuUrl", ""); }
    static boolean preferLocalGpuTranslate(Context c) { return prefs(c).getBoolean("preferLocalGpuTranslate", true); }

    // ------------------------- Muse Voice Transcribe & Studio Neural TTS

    static String baseUrl(Context c) { return prefs(c).getString("baseUrl", MetaClient.DEFAULT_BASE); }
    static String voiceModelId(Context c) { return prefs(c).getString("voiceId", MetaClient.DEFAULT_VOICE_MODEL); }
    static String voiceEngine(Context c) {
        String v = prefs(c).getString("voiceEngine", "auto");
        return v.matches("auto|muse|local-gpu|phone|device") ? v : "auto";
    }
    static String voiceMode(Context c) {
        String m = prefs(c).getString("voiceMode", "codemix");
        return m.matches("codemix|transcribe|translate") ? m : "codemix";
    }
    static String activeNeuralVoicePack(Context c) { return prefs(c).getString("activeNeuralVoicePack", ""); }
    static String neuralSpeaker(Context c) { return NeuralTts.normalizeSpeaker(prefs(c).getString("neuralSpeaker", "hf_alpha")); }
    static float voicePace(Context c) { return Math.max(0.75f, Math.min(1.35f, prefs(c).getFloat("voicePace", 1.03f))); }
    static boolean bargeIn(Context c) { return prefs(c).getBoolean("bargeIn", true); }

    // ------------------------------------------------------------- settings

    static JSONObject toJson(Context c) {
        SharedPreferences p = prefs(c);
        JSONObject o = new JSONObject();
        try {
            o.put("hasKey", !apiKey(c).isEmpty());
            o.put("keySource", keySource(c));
            o.put("keyHint", keyHint(c));
            o.put("baseUrl", baseUrl(c));
            o.put("model", p.getString("model", "auto"));
            o.put("effort", p.getString("effort", "low"));
            o.put("sparkId", p.getString("sparkId", "muse-spark-1.3"));
            o.put("wonderId", p.getString("wonderId", "muse-wonder-1.0"));
            o.put("voiceId", voiceModelId(c));
            o.put("maxSteps", p.getInt("maxSteps", 40));
            o.put("budgetUsd", (double) p.getFloat("budgetUsd", 1.0f));
            o.put("spentUsd", spent(c));
            o.put("policy", PhoneTools.policy(c));
            o.put("sensitiveScreenshots", p.getBoolean("sensitiveScreenshots", false));
            // Muse Voice & On-Device Kokoro Neural TTS
            o.put("voiceEngine", voiceEngine(c));
            o.put("voiceMode", voiceMode(c));
            o.put("neuralSpeaker", neuralSpeaker(c));
            o.put("voicePace", (double) voicePace(c));
            o.put("bargeIn", bargeIn(c));
            // Mobile GPU
            o.put("preferLocalGpuTranslate", preferLocalGpuTranslate(c));
            o.put("customLocalGpuUrl", customLocalGpuUrl(c));
            o.put("hasHfToken", hasHfToken(c));
            o.put("hfTokenHint", hfTokenHint(c));
        } catch (Exception ignored) {}
        return o;
    }

    /** Applies writable fields; returns an error message or null. */
    static String apply(Context c, JSONObject o) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (o.has("baseUrl")) {
            String b = o.optString("baseUrl").trim();
            String err = MetaClient.validateBase(b);
            if (err != null) return err;
            e.putString("baseUrl", b.isEmpty() ? MetaClient.DEFAULT_BASE : b);
        }
        if (o.has("voiceEngine")) {
            String v = o.optString("voiceEngine");
            if (v.matches("auto|muse|local-gpu|phone|device")) e.putString("voiceEngine", v);
        }
        if (o.has("voiceMode")) {
            String m = o.optString("voiceMode");
            if (m.matches("codemix|transcribe|translate")) e.putString("voiceMode", m);
        }
        if (o.has("neuralSpeaker")) {
            e.putString("neuralSpeaker", NeuralTts.normalizeSpeaker(o.optString("neuralSpeaker")));
        }
        if (o.has("voicePace")) {
            e.putFloat("voicePace", (float) Math.max(0.75, Math.min(1.35, o.optDouble("voicePace", 1.03))));
        }
        if (o.has("bargeIn")) e.putBoolean("bargeIn", o.optBoolean("bargeIn", true));
        if (o.has("preferLocalGpuTranslate")) e.putBoolean("preferLocalGpuTranslate", o.optBoolean("preferLocalGpuTranslate", true));
        if (o.has("customLocalGpuUrl")) {
            String u = o.optString("customLocalGpuUrl").trim();
            if (!u.isEmpty()) {
                String err = MetaClient.validateBase(u);
                if (err != null) return err;
            }
            e.putString("customLocalGpuUrl", u);
        }
        if (o.has("model")) {
            String m = o.optString("model");
            if (m.equals("spark") || m.equals("wonder") || m.equals("auto")) e.putString("model", m);
        }
        if (o.has("effort")) {
            String m = o.optString("effort");
            if (m.matches("minimal|low|medium|high|xhigh|max|")) e.putString("effort", m);
        }
        if (o.has("sparkId") && !o.optString("sparkId").trim().isEmpty()) e.putString("sparkId", o.optString("sparkId").trim());
        if (o.has("wonderId") && !o.optString("wonderId").trim().isEmpty()) e.putString("wonderId", o.optString("wonderId").trim());
        if (o.has("voiceId") && !o.optString("voiceId").trim().isEmpty()) e.putString("voiceId", o.optString("voiceId").trim());
        if (o.has("maxSteps")) e.putInt("maxSteps", Math.max(5, Math.min(200, o.optInt("maxSteps", 40))));
        if (o.has("budgetUsd")) e.putFloat("budgetUsd", (float) Math.max(0, Math.min(100, o.optDouble("budgetUsd", 1.0))));
        if (o.has("sensitiveScreenshots")) e.putBoolean("sensitiveScreenshots", o.optBoolean("sensitiveScreenshots"));
        if (o.has("policy")) {
            String p = o.optString("policy");
            if (p.equals("ask") || p.equals("risky") || p.equals("auto")) { e.putString("phonePolicy", p); PhoneTools.allowAllUntil = 0; }
        }
        e.apply();
        return null;
    }

    /** Everything one task needs. */
    static Agent.Config config(Context c, boolean assistant) {
        SharedPreferences p = prefs(c);
        Agent.Config cfg = new Agent.Config();
        cfg.apiKey = apiKey(c);
        cfg.baseUrl = baseUrl(c);
        cfg.mode = p.getString("model", "auto");
        cfg.sparkId = p.getString("sparkId", cfg.sparkId);
        cfg.wonderId = p.getString("wonderId", cfg.wonderId);
        cfg.effort = p.getString("effort", "low");
        cfg.maxSteps = p.getInt("maxSteps", 40);
        cfg.budgetUsd = p.getFloat("budgetUsd", 1.0f);
        cfg.assistant = assistant;
        TimeZone tz = TimeZone.getDefault();
        cfg.now = new SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH).format(new Date());
        cfg.zone = tz.getID() + ", UTC" + String.format(Locale.US, "%+.1f", tz.getOffset(System.currentTimeMillis()) / 3600000.0);
        cfg.device = android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE;
        cfg.language = Locale.getDefault().toLanguageTag();
        return cfg;
    }

    // ------------------------------------------------------------- spending

    private static String month() { return new SimpleDateFormat("yyyy-MM", Locale.US).format(new Date()); }

    static double spent(Context c) {
        SharedPreferences p = prefs(c);
        return month().equals(p.getString("spentMonth", "")) ? p.getFloat("spentUsd", 0f) : 0;
    }

    static synchronized void addSpend(Context c, double usd) {
        if (usd <= 0) return;
        SharedPreferences p = prefs(c);
        double now = spent(c) + usd;
        p.edit().putString("spentMonth", month()).putFloat("spentUsd", (float) now).apply();
    }

    static void saveModelIds(Context c, String spark, String wonder) {
        saveModelIds(c, spark, wonder, null);
    }

    static void saveModelIds(Context c, String spark, String wonder, String voice) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (spark != null && !spark.isEmpty()) e.putString("sparkId", spark);
        if (wonder != null && !wonder.isEmpty()) e.putString("wonderId", wonder);
        if (voice != null && !voice.isEmpty()) e.putString("voiceId", voice);
        e.apply();
    }
}
