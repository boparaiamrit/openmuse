package com.navree.openmuse.core;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java client for Sarvam AI (https://api.sarvam.ai) and open-weights
 * sarvamai/sarvam-translate (https://huggingface.co/sarvamai/sarvam-translate):
 *   - Speech-to-Text & instant speech translation (Saaras v4 / v3)
 *   - Natural Indian Text-to-Speech (Bulbul v3) with sentence pipelining & WAV parser
 *   - All-22-Indian-language translation via Mayura v1 (code-mixed / colloquial),
 *     Sarvam-Translate v1 (22 scheduled languages + long text), or any
 *     OpenAI-compatible endpoint hosting sarvamai/sarvam-translate.
 *
 * No Android imports so offline unit tests run on desktop Java identically.
 */
public final class SarvamClient {
    public static final String DEFAULT_BASE = "https://api.sarvam.ai";
    public static final String HF_MODEL_ID = "sarvamai/sarvam-translate";
    public static final String STT_MODEL = "saaras:v4";
    public static final String STT_FALLBACK_MODEL = "saaras:v3";
    public static final String TTS_MODEL = "bulbul:v3";
    public static final String TRANSLATE_MODEL = "sarvam-translate:v1";
    public static final String MAYURA_MODEL = "mayura:v1";

    /** All 22 scheduled Indian languages + Indian English supported by sarvamai/sarvam-translate. */
    public static final Map<String, String> LANGUAGES;
    /** 11 languages supported by Mayura v1 (code-mixed & colloquial modes) and Bulbul v3 TTS. */
    public static final Set<String> CORE_INDIC_CODES;
    /** Verified Bulbul v3 Indian voice personas. */
    public static final List<String> SPEAKERS = Collections.unmodifiableList(Arrays.asList(
            "simran", "priya", "ritu", "kavya", "shreya", "neha", "pooja", "ishita", "shruti", "suhani",
            "shubh", "kabir", "aditya", "rahul", "rohan", "amit", "dev", "varun"
    ));

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("en-IN", "English");
        m.put("hi-IN", "Hindi");
        m.put("pa-IN", "Punjabi");
        m.put("bn-IN", "Bengali");
        m.put("ta-IN", "Tamil");
        m.put("te-IN", "Telugu");
        m.put("mr-IN", "Marathi");
        m.put("gu-IN", "Gujarati");
        m.put("kn-IN", "Kannada");
        m.put("ml-IN", "Malayalam");
        m.put("od-IN", "Odia");
        m.put("as-IN", "Assamese");
        m.put("ur-IN", "Urdu");
        m.put("ne-IN", "Nepali");
        m.put("kok-IN", "Konkani");
        m.put("mai-IN", "Maithili");
        m.put("sa-IN", "Sanskrit");
        m.put("sd-IN", "Sindhi");
        m.put("ks-IN", "Kashmiri");
        m.put("doi-IN", "Dogri");
        m.put("brx-IN", "Bodo");
        m.put("sat-IN", "Santali");
        m.put("mni-IN", "Manipuri");
        LANGUAGES = Collections.unmodifiableMap(m);

        CORE_INDIC_CODES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
                "en-IN", "hi-IN", "bn-IN", "gu-IN", "kn-IN", "ml-IN", "mr-IN", "od-IN", "pa-IN", "ta-IN", "te-IN"
        )));
    }

    private static final Map<String, String> ALIASES = new HashMap<>();
    static {
        for (Map.Entry<String, String> e : LANGUAGES.entrySet()) {
            String code = e.getKey();
            String name = e.getValue().toLowerCase(Locale.ROOT);
            ALIASES.put(code.toLowerCase(Locale.ROOT), code);
            ALIASES.put(name, code);
            int dash = code.indexOf('-');
            if (dash > 0) ALIASES.put(code.substring(0, dash).toLowerCase(Locale.ROOT), code);
        }
        ALIASES.put("or", "od-IN");
        ALIASES.put("or-in", "od-IN");
        ALIASES.put("oriya", "od-IN");
        ALIASES.put("panjabi", "pa-IN");
        ALIASES.put("hinglish", "hi-IN");
        ALIASES.put("meitei", "mni-IN");
        ALIASES.put("meiteilon", "mni-IN");
        ALIASES.put("english (india)", "en-IN");
        ALIASES.put("en-us", "en-IN");
        ALIASES.put("en-gb", "en-IN");
    }

    /** Speech-to-text result from Saaras. */
    public static final class SttResult {
        public final String transcript;
        public final String languageCode;
        public final String requestId;

        public SttResult(String transcript, String languageCode, String requestId) {
            this.transcript = transcript == null ? "" : transcript.trim();
            this.languageCode = languageCode == null ? "" : languageCode.trim();
            this.requestId = requestId == null ? "" : requestId;
        }
    }

    /** Translation result from Mayura / Sarvam-Translate. */
    public static final class TranslateResult {
        public final String text;
        public final String sourceLanguageCode;
        public final String targetLanguageCode;
        public final String model;

        public TranslateResult(String text, String src, String tgt, String model) {
            this.text = text == null ? "" : text;
            this.sourceLanguageCode = src == null ? "" : src;
            this.targetLanguageCode = tgt == null ? "" : tgt;
            this.model = model == null ? "" : model;
        }
    }

    /** Parsed RIFF WAV PCM slice for zero-disk low-latency AudioTrack playback. */
    public static final class WavData {
        public final int sampleRate;
        public final int channels;
        public final int bitsPerSample;
        public final byte[] pcm;

        public WavData(int sampleRate, int channels, int bitsPerSample, byte[] pcm) {
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.bitsPerSample = bitsPerSample;
            this.pcm = pcm;
        }
    }

    private final String base;
    private final String key;
    private final String openWeightsUrl;
    private final String openWeightsToken;
    private final String openWeightsModel;
    public int connectTimeoutMs = 10000;
    public int readTimeoutMs = 25000;

    public SarvamClient(String base, String key) {
        this(base, key, "", "", HF_MODEL_ID);
    }

    public SarvamClient(String base, String key, String openWeightsUrl, String openWeightsToken, String openWeightsModel) {
        String b = base == null || base.trim().isEmpty() ? DEFAULT_BASE : base.trim();
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.base = b;
        this.key = key == null ? "" : key.trim();
        String ow = openWeightsUrl == null ? "" : openWeightsUrl.trim();
        while (ow.endsWith("/")) ow = ow.substring(0, ow.length() - 1);
        this.openWeightsUrl = ow;
        this.openWeightsToken = openWeightsToken == null ? "" : openWeightsToken.trim();
        String m = openWeightsModel == null || openWeightsModel.trim().isEmpty() ? HF_MODEL_ID : openWeightsModel.trim();
        this.openWeightsModel = m;
    }

    public boolean hasKey() { return !key.isEmpty(); }
    public boolean hasOpenWeights() { return !openWeightsUrl.isEmpty(); }

    /** Normalizes "Hindi", "hi", "hi-IN", "or-IN", etc. into Sarvam BCP-47 ("hi-IN", "od-IN"). */
    public static String normalizeLanguage(String lang, String fallback) {
        if (lang == null || lang.trim().isEmpty()) return fallback;
        String k = lang.trim().toLowerCase(Locale.ROOT);
        if ("auto".equals(k) || "unknown".equals(k)) return k;
        String hit = ALIASES.get(k);
        if (hit != null) return hit;
        int dash = k.indexOf('-');
        if (dash > 0) {
            hit = ALIASES.get(k.substring(0, dash));
            if (hit != null) return hit;
        }
        return fallback;
    }

    public static String languageName(String codeOrName) {
        String code = normalizeLanguage(codeOrName, "hi-IN");
        String name = LANGUAGES.get(code);
        return name != null ? name : codeOrName;
    }

    public static String normalizeSpeaker(String speaker) {
        if (speaker == null || speaker.trim().isEmpty()) return "simran";
        String s = speaker.trim().toLowerCase(Locale.ROOT);
        return SPEAKERS.contains(s) ? s : "simran";
    }

    // --------------------------------------------------------- Speech-to-Text

    /**
     * Transcribes 16kHz mono WAV audio with Sarvam Saaras v4.
     * @param mode "codemix" (Hinglish), "transcribe" (native script), "translate" (instant English), or "translit"
     * @param languageCode BCP-47 ("hi-IN", "pa-IN", "en-IN", ...) or "unknown"/"" for auto-detection
     */
    public SttResult transcribe(byte[] wavBytes, String languageCode, String mode) throws IOException {
        if (key.isEmpty()) throw new IOException("No Sarvam API key configured.");
        if (wavBytes == null || wavBytes.length < 44) return new SttResult("", "", "");
        String lang = languageCode == null || languageCode.trim().isEmpty() ? "unknown" : normalizeLanguage(languageCode, "unknown");
        String m = mode == null || mode.trim().isEmpty() ? "codemix" : mode.trim().toLowerCase(Locale.ROOT);
        try {
            return transcribeWithModel(wavBytes, lang, m, STT_MODEL);
        } catch (IOException e) {
            String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
            if (msg.contains("model") || msg.contains("saaras:v4") || msg.contains("400")) {
                return transcribeWithModel(wavBytes, lang, m, STT_FALLBACK_MODEL);
            }
            throw e;
        }
    }

    private SttResult transcribeWithModel(byte[] wavBytes, String lang, String mode, String model) throws IOException {
        String endpoint = "translate".equals(mode) && STT_FALLBACK_MODEL.equals(model)
                ? "/speech-to-text-translate" : "/speech-to-text";
        String boundary = "----OpenMuseSarvam" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream body = new ByteArrayOutputStream(wavBytes.length + 512);
        writePart(body, boundary, "model", model);
        if (!"/speech-to-text-translate".equals(endpoint)) {
            writePart(body, boundary, "mode", mode);
        }
        if (!lang.isEmpty()) {
            writePart(body, boundary, "language_code", lang);
        }
        writeFilePart(body, boundary, "file", "speech.wav", "audio/wav", wavBytes);
        body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        HttpURLConnection c = open(base + endpoint, "POST");
        try {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            byte[] payload = body.toByteArray();
            c.setFixedLengthStreamingMode(payload.length);
            OutputStream os = c.getOutputStream();
            os.write(payload);
            os.close();
            int code = c.getResponseCode();
            String resp = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) throw apiError("Sarvam STT", code, resp);
            JSONObject o = J.parse(resp);
            if (o == null) throw new IOException("Invalid JSON from Sarvam STT");
            String text = o.optString("transcript", o.optString("translated_text", ""));
            String detLang = o.optString("language_code", "unknown".equals(lang) ? "" : lang);
            return new SttResult(text, detLang, o.optString("request_id", ""));
        } finally {
            c.disconnect();
        }
    }

    // --------------------------------------------------------- Text-to-Speech

    /**
     * Synthesizes one sentence/chunk into 22.05kHz mono WAV bytes via Sarvam Bulbul v3.
     */
    public byte[] synthesize(String text, String languageCode, String speaker, double pace) throws IOException {
        if (key.isEmpty()) throw new IOException("No Sarvam API key configured.");
        String clean = text == null ? "" : text.trim();
        if (clean.isEmpty()) return new byte[0];
        if (clean.length() > 2400) clean = clean.substring(0, 2400);

        String lang = normalizeLanguage(languageCode, "hi-IN");
        if (!CORE_INDIC_CODES.contains(lang)) {
            // Bulbul v3 covers the 11 core Indic + Indian English locales; map closest script fallback
            lang = "ur-IN".equals(lang) || "ne-IN".equals(lang) || "mai-IN".equals(lang) || "kok-IN".equals(lang)
                    || "sa-IN".equals(lang) || "doi-IN".equals(lang) ? "hi-IN"
                    : "as-IN".equals(lang) ? "bn-IN" : "en-IN";
        }
        double clampedPace = Math.max(0.6, Math.min(1.6, pace <= 0 ? 1.04 : pace));
        JSONObject req = J.o(
                "text", clean,
                "target_language_code", lang,
                "speaker", normalizeSpeaker(speaker),
                "model", TTS_MODEL,
                "pace", clampedPace,
                "speech_sample_rate", 22050,
                "output_audio_codec", "wav"
        );
        String resp = postJson(base + "/text-to-speech", req);
        JSONObject o = J.parse(resp);
        if (o == null) throw new IOException("Invalid JSON from Sarvam TTS");
        JSONArray audios = o.optJSONArray("audios");
        String b64 = audios != null && audios.length() > 0 ? audios.optString(0, "") : o.optString("audio", "");
        if (b64.isEmpty()) throw new IOException("Sarvam TTS returned empty audio");
        return Base64.getDecoder().decode(b64.trim());
    }

    /**
     * Splits spoken reply text into natural breath/sentence groups for fast
     * first-sentence audio start while subsequent sentences synthesize in parallel.
     */
    public static List<String> splitSentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String t = text.trim();
        if (t.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            cur.append(ch);
            boolean endPunct = ch == '.' || ch == '?' || ch == '!' || ch == '\u0964' || ch == '\u0965' || ch == '\n';
            if (endPunct) {
                // Avoid splitting inside decimals like "1.5" or "Rs. 500"
                if (ch == '.' && i + 1 < t.length() && Character.isDigit(t.charAt(i + 1))) continue;
                if (ch == '.' && cur.length() <= 5 && endsWithAbbrev(cur)) continue;
                boolean nextSpaceOrEnd = (i + 1 == t.length()) || Character.isWhitespace(t.charAt(i + 1));
                if (nextSpaceOrEnd && cur.toString().trim().length() >= 22) {
                    out.add(cur.toString().trim());
                    cur.setLength(0);
                }
            } else if (cur.length() >= 220 && (ch == ',' || ch == ';' || ch == ':' || ch == '—')) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else if (cur.length() >= 420 && ch == ' ') {
                out.add(cur.toString().trim());
                cur.setLength(0);
            }
        }
        if (cur.toString().trim().length() > 0) {
            String rem = cur.toString().trim();
            if (!out.isEmpty() && rem.length() < 16 && out.get(out.size() - 1).length() + rem.length() < 260) {
                out.set(out.size() - 1, out.get(out.size() - 1) + " " + rem);
            } else {
                out.add(rem);
            }
        }
        return out;
    }

    private static boolean endsWithAbbrev(StringBuilder sb) {
        String s = sb.toString().trim().toLowerCase(Locale.ROOT);
        return s.endsWith("rs.") || s.endsWith("mr.") || s.endsWith("ms.") || s.endsWith("dr.") || s.endsWith("st.");
    }

    // ------------------------------------------------------------ Translation

    /**
     * Translates text naturally across all 22 Indian languages + English.
     * Uses:
     *   1. Open-weights sarvamai/sarvam-translate chat endpoint if configured (and key empty or style == "openweights")
     *   2. Mayura v1 when style is "code-mixed" or "modern-colloquial" on its 11 core languages
     *   3. Sarvam-Translate v1 (sarvam-translate:v1) across all 22 scheduled Indian languages & formal/long text.
     */
    public TranslateResult translate(String text, String sourceLang, String targetLang, String style) throws IOException {
        String input = text == null ? "" : text.trim();
        if (input.isEmpty()) return new TranslateResult("", "", "", "");
        String tgt = normalizeLanguage(targetLang, "hi-IN");
        String src = sourceLang == null || sourceLang.trim().isEmpty() ? "auto" : normalizeLanguage(sourceLang, "auto");
        String mode = normalizeStyle(style);

        if (!openWeightsUrl.isEmpty() && (key.isEmpty() || "openweights".equals(style))) {
            return translateOpenWeights(input, src, tgt);
        }
        if (key.isEmpty()) throw new IOException("No Sarvam API key or sarvam-translate endpoint configured.");

        boolean canUseMayura = CORE_INDIC_CODES.contains(tgt)
                && ("auto".equals(src) || CORE_INDIC_CODES.contains(src))
                && ("code-mixed".equals(mode) || "modern-colloquial".equals(mode));

        String model = canUseMayura ? MAYURA_MODEL : TRANSLATE_MODEL;
        int maxChunk = MAYURA_MODEL.equals(model) ? 900 : 1800;
        List<String> chunks = chunkForTranslation(input, maxChunk);
        StringBuilder out = new StringBuilder();
        String detectedSrc = "auto".equals(src) ? "" : src;

        for (int i = 0; i < chunks.size(); i++) {
            String part = chunks.get(i);
            JSONObject r;
            try {
                r = translateChunkManaged(part, src, tgt, model, mode);
            } catch (IOException e) {
                if (MAYURA_MODEL.equals(model)) {
                    model = TRANSLATE_MODEL;
                    r = translateChunkManaged(part, src, tgt, TRANSLATE_MODEL, "formal");
                } else {
                    throw e;
                }
            }
            if (i > 0 && out.length() > 0) out.append('\n');
            out.append(r.optString("translated_text", ""));
            if (detectedSrc.isEmpty()) detectedSrc = r.optString("source_language_code", "");
        }
        return new TranslateResult(out.toString().trim(), detectedSrc, tgt, model);
    }

    /**
     * Calls an OpenAI-compatible endpoint serving huggingface.co/sarvamai/sarvam-translate
     * using its official system prompt template:
     *   system: "Translate the following sentence into <Language>."
     *   user:   "<input>"
     */
    public TranslateResult translateOpenWeights(String text, String sourceLang, String targetLang) throws IOException {
        if (openWeightsUrl.isEmpty()) throw new IOException("No open-weights sarvam-translate endpoint configured.");
        String tgtCode = normalizeLanguage(targetLang, "hi-IN");
        String tgtName = languageName(tgtCode);
        List<String> chunks = chunkForTranslation(text, 1800);
        StringBuilder out = new StringBuilder();
        String url = openWeightsUrl.endsWith("/chat/completions")
                ? openWeightsUrl
                : openWeightsUrl + (openWeightsUrl.endsWith("/v1") ? "/chat/completions" : "/v1/chat/completions");

        for (int i = 0; i < chunks.size(); i++) {
            JSONArray msgs = J.arr(
                    J.o("role", "system", "content", "Translate the following sentence into " + tgtName + "."),
                    J.o("role", "user", "content", chunks.get(i))
            );
            JSONObject req = J.o("model", openWeightsModel, "messages", msgs, "temperature", 0.01, "stream", false);
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(connectTimeoutMs);
            c.setReadTimeout(readTimeoutMs);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("User-Agent", "OpenMuse/0.3");
            String bearer = !openWeightsToken.isEmpty() ? openWeightsToken : key;
            if (!bearer.isEmpty()) c.setRequestProperty("Authorization", "Bearer " + bearer);
            try {
                c.setDoOutput(true);
                byte[] b = req.toString().getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                os.write(b);
                os.close();
                int code = c.getResponseCode();
                String resp = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
                if (code >= 400) throw apiError("sarvam-translate endpoint", code, resp);
                JSONObject o = J.parse(resp);
                JSONArray choices = o == null ? null : o.optJSONArray("choices");
                if (choices == null || choices.length() == 0) throw new IOException("Empty response from sarvam-translate endpoint");
                JSONObject msg = J.obj(choices, 0).optJSONObject("message");
                String translated = msg != null ? msg.optString("content", "").trim() : "";
                if (i > 0 && out.length() > 0) out.append('\n');
                out.append(translated);
            } finally {
                c.disconnect();
            }
        }
        return new TranslateResult(out.toString().trim(), sourceLang, tgtCode, openWeightsModel);
    }

    private JSONObject translateChunkManaged(String text, String src, String tgt, String model, String mode) throws IOException {
        JSONObject req = J.o(
                "input", text,
                "source_language_code", src,
                "target_language_code", tgt,
                "model", model
        );
        if (MAYURA_MODEL.equals(model)) {
            J.put(req, "mode", mode);
            J.put(req, "numerals_format", "international");
        }
        String resp = postJson(base + "/translate", req);
        JSONObject o = J.parse(resp);
        if (o == null) throw new IOException("Invalid JSON from Sarvam Translate");
        return o;
    }

    private static String normalizeStyle(String style) {
        if (style == null) return "code-mixed";
        String s = style.trim().toLowerCase(Locale.ROOT);
        if (s.contains("mix") || s.contains("hinglish")) return "code-mixed";
        if (s.contains("colloq") || s.contains("casual") || s.contains("natural") || s.contains("spoken")) return "modern-colloquial";
        if (s.contains("classic")) return "classic-colloquial";
        if (s.contains("formal") || s.contains("doc")) return "formal";
        return "code-mixed";
    }

    static List<String> chunkForTranslation(String text, int maxChars) {
        List<String> chunks = new ArrayList<>();
        if (text.length() <= maxChars) {
            chunks.add(text);
            return chunks;
        }
        String[] paras = text.split("\n");
        StringBuilder cur = new StringBuilder();
        for (String p : paras) {
            if (cur.length() > 0 && cur.length() + 1 + p.length() > maxChars) {
                chunks.add(cur.toString());
                cur.setLength(0);
            }
            if (p.length() > maxChars) {
                if (cur.length() > 0) { chunks.add(cur.toString()); cur.setLength(0); }
                int pos = 0;
                while (pos < p.length()) {
                    int end = Math.min(p.length(), pos + maxChars);
                    if (end < p.length()) {
                        int sp = p.lastIndexOf(' ', end);
                        if (sp > pos + maxChars / 2) end = sp;
                    }
                    chunks.add(p.substring(pos, end).trim());
                    pos = end;
                }
            } else {
                if (cur.length() > 0) cur.append('\n');
                cur.append(p);
            }
        }
        if (cur.length() > 0) chunks.add(cur.toString());
        return chunks;
    }

    /** Lightweight credential verification call for Setup ("Verify Sarvam"). */
    public JSONObject verify() {
        try {
            TranslateResult r = translate("Hello, how are you?", "en-IN", "hi-IN", "code-mixed");
            return J.o("ok", true, "model", r.model, "sample", r.text,
                    "message", "Connected to Sarvam AI (" + r.model + " · Saaras v4 · Bulbul v3)."
                            + (r.text.isEmpty() ? "" : " Sample: \"" + r.text + "\""));
        } catch (Exception e) {
            return J.o("ok", false, "message", e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    // --------------------------------------------------------- WAV utilities

    /** Encodes 16-bit signed mono little-endian PCM samples into a standard 44-byte RIFF WAV byte array. */
    public static byte[] buildWav(short[] pcm, int length, int sampleRate) {
        int samples = Math.max(0, Math.min(length, pcm == null ? 0 : pcm.length));
        int dataBytes = samples * 2;
        byte[] out = new byte[44 + dataBytes];
        writeAscii(out, 0, "RIFF");
        writeIntLE(out, 4, 36 + dataBytes);
        writeAscii(out, 8, "WAVE");
        writeAscii(out, 12, "fmt ");
        writeIntLE(out, 16, 16);             // PCM fmt chunk size
        writeShortLE(out, 20, 1);            // AudioFormat = 1 (PCM)
        writeShortLE(out, 22, 1);            // NumChannels = 1 (mono)
        writeIntLE(out, 24, sampleRate);     // SampleRate
        writeIntLE(out, 28, sampleRate * 2); // ByteRate
        writeShortLE(out, 32, 2);            // BlockAlign
        writeShortLE(out, 34, 16);           // BitsPerSample
        writeAscii(out, 36, "data");
        writeIntLE(out, 40, dataBytes);
        int p = 44;
        for (int i = 0; i < samples; i++) {
            short v = pcm[i];
            out[p++] = (byte) (v & 0xff);
            out[p++] = (byte) ((v >> 8) & 0xff);
        }
        return out;
    }

    /** Parses a RIFF WAV byte array into raw PCM bytes + sample rate for instant AudioTrack playback. */
    public static WavData parseWav(byte[] wav) {
        if (wav == null || wav.length < 44) return null;
        if (wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F') return null;
        if (wav[8] != 'W' || wav[9] != 'A' || wav[10] != 'V' || wav[11] != 'E') return null;
        int sampleRate = 22050, channels = 1, bits = 16;
        int pos = 12;
        while (pos + 8 <= wav.length) {
            String tag = new String(wav, pos, 4, StandardCharsets.US_ASCII);
            int size = readIntLE(wav, pos + 4);
            pos += 8;
            if (size < 0 || pos > wav.length) break;
            int end = Math.min(wav.length, pos + size);
            if ("fmt ".equals(tag) && end - pos >= 16) {
                channels = readShortLE(wav, pos + 2);
                sampleRate = readIntLE(wav, pos + 4);
                bits = readShortLE(wav, pos + 14);
            } else if ("data".equals(tag)) {
                byte[] pcm = Arrays.copyOfRange(wav, pos, end);
                return new WavData(sampleRate, Math.max(1, channels), Math.max(8, bits), pcm);
            }
            pos = end + (size % 2);
        }
        return null;
    }

    private static void writeAscii(byte[] b, int off, String s) {
        for (int i = 0; i < s.length(); i++) b[off + i] = (byte) s.charAt(i);
    }
    private static void writeIntLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }
    private static void writeShortLE(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
    }
    private static int readIntLE(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8) | ((b[off + 2] & 0xff) << 16) | ((b[off + 3] & 0xff) << 24);
    }
    private static int readShortLE(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8);
    }

    // -------------------------------------------------------------- HTTP I/O

    private HttpURLConnection open(String url, String method) throws IOException {
        String err = MetaClient.validateBase(url);
        if (err != null) throw new IOException(err);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(connectTimeoutMs);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestProperty("api-subscription-key", key);
        c.setRequestProperty("User-Agent", "OpenMuse/0.3");
        c.setRequestProperty("Accept", "application/json");
        return c;
    }

    private String postJson(String url, JSONObject body) throws IOException {
        HttpURLConnection c = open(url, "POST");
        try {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(b.length);
            OutputStream os = c.getOutputStream();
            os.write(b);
            os.close();
            int code = c.getResponseCode();
            String resp = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) throw apiError("Sarvam API", code, resp);
            return resp;
        } finally {
            c.disconnect();
        }
    }

    private static IOException apiError(String label, int status, String body) {
        String msg = body == null ? "" : body.trim();
        JSONObject o = J.parse(msg);
        if (o != null) {
            JSONObject e = o.optJSONObject("error");
            if (e != null) msg = e.optString("message", e.optString("detail", msg));
            else if (o.has("message")) msg = o.optString("message");
            else if (o.has("detail")) msg = String.valueOf(o.opt("detail"));
        }
        if (msg.length() > 280) msg = msg.substring(0, 280) + "…";
        if (status == 401 || status == 403) {
            return new IOException(label + " key rejected (HTTP " + status + "). Check your Sarvam API key in Setup.");
        }
        return new IOException(label + " error (HTTP " + status + "): " + msg);
    }

    private static void writePart(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        String h = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n";
        out.write(h.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeFilePart(ByteArrayOutputStream out, String boundary, String name, String filename, String mime, byte[] data) throws IOException {
        String h = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"; filename=\"" + filename + "\"\r\nContent-Type: " + mime + "\r\n\r\n";
        out.write(h.getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
            if (bos.size() > 12 * 1024 * 1024) break;
        }
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
