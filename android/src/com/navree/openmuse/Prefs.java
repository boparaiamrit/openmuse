package com.navree.openmuse;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import com.navree.openmuse.core.Agent;
import com.navree.openmuse.core.MetaClient;
import com.navree.openmuse.core.SarvamClient;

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
 * App settings, API keys (Meta Model API + Sarvam AI, both encrypted with an
 * AES-256-GCM key that never leaves Android Keystore), voice preferences,
 * and the monthly spend counter.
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

    // ------------------------------------------------------- Sarvam API key

    static String setSarvamKey(Context c, String key) { return storeEncrypted(c, "sarvamKey", key, 8); }
    static void clearSarvamKey(Context c) { clearEncrypted(c, "sarvamKey"); }
    private static String appSarvamKey(Context c) { return loadEncrypted(c, "sarvamKey"); }

    static String sarvamKey(Context c) {
        String k = appSarvamKey(c);
        return !k.isEmpty() ? k : BuildKey.SARVAM_KEY;
    }

    static String sarvamKeySource(Context c) {
        if (!appSarvamKey(c).isEmpty()) return "app";
        return BuildKey.SARVAM_KEY.isEmpty() ? "none" : "build";
    }

    static String sarvamKeyHint(Context c) {
        String src = sarvamKeySource(c);
        if (src.equals("app")) return "…" + prefs(c).getString("sarvamKeyHint", "");
        if (src.equals("build")) return "…" + BuildKey.SARVAM_KEY.substring(Math.max(0, BuildKey.SARVAM_KEY.length() - 4));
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

    static String voiceEngine(Context c) { return prefs(c).getString("voiceEngine", "auto"); }
    static String sarvamMode(Context c) { return prefs(c).getString("sarvamMode", "codemix"); }
    static String sarvamSpeaker(Context c) { return SarvamClient.normalizeSpeaker(prefs(c).getString("sarvamSpeaker", "simran")); }
    static float sarvamPace(Context c) { return Math.max(0.75f, Math.min(1.35f, prefs(c).getFloat("sarvamPace", 1.04f))); }
    static boolean bargeIn(Context c) { return prefs(c).getBoolean("bargeIn", true); }

    static SarvamClient sarvamClient(Context c) {
        SharedPreferences p = prefs(c);
        return new SarvamClient(
                p.getString("sarvamBaseUrl", SarvamClient.DEFAULT_BASE),
                sarvamKey(c),
                p.getString("sarvamTranslateUrl", ""),
                "",
                p.getString("sarvamTranslateModel", SarvamClient.HF_MODEL_ID)
        );
    }

    // ------------------------------------------------------------- settings

    static JSONObject toJson(Context c) {
        SharedPreferences p = prefs(c);
        JSONObject o = new JSONObject();
        try {
            o.put("hasKey", !apiKey(c).isEmpty());
            o.put("keySource", keySource(c));
            o.put("keyHint", keyHint(c));
            o.put("baseUrl", p.getString("baseUrl", MetaClient.DEFAULT_BASE));
            o.put("model", p.getString("model", "auto"));
            o.put("effort", p.getString("effort", "low"));
            o.put("sparkId", p.getString("sparkId", "muse-spark-1.3"));
            o.put("wonderId", p.getString("wonderId", "muse-wonder-1.0"));
            o.put("maxSteps", p.getInt("maxSteps", 40));
            o.put("budgetUsd", (double) p.getFloat("budgetUsd", 1.0f));
            o.put("spentUsd", spent(c));
            o.put("policy", PhoneTools.policy(c));
            o.put("sensitiveScreenshots", p.getBoolean("sensitiveScreenshots", false));
            // Sarvam AI & Indian Voice settings
            o.put("hasSarvamKey", !sarvamKey(c).isEmpty());
            o.put("sarvamKeySource", sarvamKeySource(c));
            o.put("sarvamKeyHint", sarvamKeyHint(c));
            o.put("sarvamBaseUrl", p.getString("sarvamBaseUrl", SarvamClient.DEFAULT_BASE));
            o.put("sarvamTranslateUrl", p.getString("sarvamTranslateUrl", ""));
            o.put("sarvamTranslateModel", p.getString("sarvamTranslateModel", SarvamClient.HF_MODEL_ID));
            o.put("sarvamMode", sarvamMode(c));
            o.put("sarvamSpeaker", sarvamSpeaker(c));
            o.put("sarvamPace", (double) sarvamPace(c));
            o.put("voiceEngine", voiceEngine(c));
            o.put("bargeIn", bargeIn(c));
            o.put("preferLocalGpuTranslate", preferLocalGpuTranslate(c));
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
        if (o.has("sarvamBaseUrl")) {
            String b = o.optString("sarvamBaseUrl").trim();
            String err = MetaClient.validateBase(b);
            if (err != null) return err;
            e.putString("sarvamBaseUrl", b.isEmpty() ? SarvamClient.DEFAULT_BASE : b);
        }
        if (o.has("sarvamTranslateUrl")) {
            String b = o.optString("sarvamTranslateUrl").trim();
            if (!b.isEmpty()) {
                String err = MetaClient.validateBase(b);
                if (err != null) return err;
            }
            e.putString("sarvamTranslateUrl", b);
        }
        if (o.has("sarvamTranslateModel")) {
            String m = o.optString("sarvamTranslateModel").trim();
            e.putString("sarvamTranslateModel", m.isEmpty() ? SarvamClient.HF_MODEL_ID : m);
        }
        if (o.has("sarvamMode")) {
            String m = o.optString("sarvamMode");
            if (m.matches("codemix|transcribe|translate|translit")) e.putString("sarvamMode", m);
        }
        if (o.has("sarvamSpeaker")) {
            e.putString("sarvamSpeaker", SarvamClient.normalizeSpeaker(o.optString("sarvamSpeaker")));
        }
        if (o.has("sarvamPace")) {
            e.putFloat("sarvamPace", (float) Math.max(0.75, Math.min(1.35, o.optDouble("sarvamPace", 1.04))));
        }
        if (o.has("voiceEngine")) {
            String v = o.optString("voiceEngine");
            if (v.matches("auto|local-gpu|sarvam|phone|device")) e.putString("voiceEngine", v);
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
        cfg.baseUrl = p.getString("baseUrl", MetaClient.DEFAULT_BASE);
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
        SharedPreferences.Editor e = prefs(c).edit();
        if (spark != null && !spark.isEmpty()) e.putString("sparkId", spark);
        if (wonder != null && !wonder.isEmpty()) e.putString("wonderId", wonder);
        e.apply();
    }
}
