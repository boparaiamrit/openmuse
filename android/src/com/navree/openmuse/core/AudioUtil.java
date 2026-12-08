package com.navree.openmuse.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java audio & multilingual Indian language utilities (no Android imports):
 *   - 16-bit mono PCM RIFF WAV encoding & decoding
 *   - Natural breath/sentence splitting (including Devanagari danda & Indian abbreviations)
 *   - BCP-47 normalization across all 22 scheduled Indian languages + English
 */
public final class AudioUtil {
    private AudioUtil() {}

    /** All 22 scheduled Indian languages + English (India, US, UK). */
    public static final Map<String, String> LANGUAGES;
    private static final Map<String, String> ALIASES = new HashMap<>();
    private static final Map<String, String> HINGLISH_PHONETIC = new HashMap<>();

    static {
        String[][] hp = {
                {"namaste", "नमस्ते"}, {"namaskar", "नमस्कार"}, {"haan", "हाँ"}, {"han", "हाँ"},
                {"hanji", "हाँ जी"}, {"haanji", "हाँ जी"}, {"ji", "जी"}, {"main", "मैं"},
                {"mein", "में"}, {"hoon", "हूँ"}, {"hun", "हूँ"}, {"hai", "है"}, {"hain", "हैं"},
                {"tha", "था"}, {"thi", "थी"}, {"theek", "ठीक"}, {"thik", "ठीक"},
                {"acha", "अच्छा"}, {"achha", "अच्छा"}, {"accha", "अच्छा"}, {"sahi", "सही"},
                {"badhiya", "बढ़िया"}, {"badiya", "बढ़िया"}, {"aur", "और"}, {"ya", "या"},
                {"par", "पर"}, {"lekin", "लेकिन"}, {"magar", "मगर"}, {"nahi", "नहीं"},
                {"nahin", "नहीं"}, {"mat", "मत"}, {"kya", "क्या"}, {"kaise", "कैसे"},
                {"kab", "कब"}, {"kahan", "कहाँ"}, {"kyun", "क्यों"}, {"kitna", "कितना"},
                {"kitne", "कितने"}, {"kaun", "कौन"}, {"mera", "मेरा"}, {"meri", "मेरी"},
                {"mere", "मेरे"}, {"aap", "आप"}, {"aapka", "आपका"}, {"aapke", "आपके"},
                {"aapki", "आपकी"}, {"apna", "अपना"}, {"apni", "अपनी"}, {"tum", "तुम"},
                {"tumhara", "तुम्हारा"}, {"ko", "को"}, {"ka", "का"}, {"ki", "की"}, {"ke", "के"},
                {"se", "से"}, {"pe", "पे"}, {"liye", "लिए"}, {"karo", "करो"}, {"kar", "कर"},
                {"karna", "करना"}, {"kardo", "कर दो"}, {"kiya", "किया"}, {"diya", "दिया"},
                {"liya", "लिया"}, {"gaya", "गया"}, {"gayi", "गई"}, {"gaye", "गए"},
                {"ho", "हो"}, {"hua", "हुआ"}, {"raha", "रहा"}, {"rahi", "रही"}, {"rahe", "रहे"},
                {"sun", "सुन"}, {"suno", "सुनो"}, {"bolo", "बोलो"}, {"boliye", "बोलिए"},
                {"batao", "बताओ"}, {"bataiye", "बताइए"}, {"bata", "बता"}, {"bhejo", "भेजो"},
                {"bhej", "भेज"}, {"kholo", "खोलो"}, {"khol", "खोल"}, {"chalao", "चलाओ"},
                {"band", "बंद"}, {"ruko", "रुको"}, {"ruk", "रुक"}, {"jao", "जाओ"},
                {"bas", "बस"}, {"rehne", "रहने"}, {"chhod", "छोड़"}, {"zara", "ज़रा"},
                {"thoda", "थोड़ा"}, {"aaram", "आराम"}, {"abhi", "अभी"}, {"aaj", "आज"},
                {"kal", "कल"}, {"subah", "सुबह"}, {"shaam", "शाम"}, {"raat", "रात"},
                {"ghar", "घर"}, {"pahunch", "पहुँच"}, {"jaunga", "जाऊँगा"}, {"jaungi", "जाऊँगी"},
                {"kaam", "काम"}, {"bhasha", "भाषा"}, {"baat", "बात"}, {"kuch", "कुछ"},
                {"sab", "सब"}, {"bahut", "बहुत"}, {"bohot", "बहुत"}, {"jaldi", "जल्दी"},
                {"mummy", "मम्मी"}, {"papa", "पापा"}, {"bhai", "भाई"}, {"bhaiya", "भैया"},
                {"didi", "दीदी"}, {"yaar", "यार"}, {"dost", "दोस्त"}, {"shukriya", "शुक्रिया"},
                {"dhanyavaad", "धन्यवाद"}, {"dhanyavad", "धन्यवाद"}, {"zaroor", "ज़रूर"},
                {"kabhi", "कभी"}, {"bhi", "भी"}, {"baaki", "बाकी"}, {"itna", "इतना"},
                {"openmuse", "ओपनम्यूज़"}
        };
        for (String[] pair : hp) HINGLISH_PHONETIC.put(pair[0], pair[1]);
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
        m.put("en-US", "English (US)");
        m.put("en-GB", "English (UK)");
        LANGUAGES = Collections.unmodifiableMap(m);

        for (Map.Entry<String, String> e : LANGUAGES.entrySet()) {
            String code = e.getKey();
            String name = e.getValue().toLowerCase(Locale.ROOT);
            ALIASES.put(code.toLowerCase(Locale.ROOT), code);
            ALIASES.put(name, code);
            int dash = code.indexOf('-');
            if (dash > 0 && !ALIASES.containsKey(code.substring(0, dash).toLowerCase(Locale.ROOT))) {
                ALIASES.put(code.substring(0, dash).toLowerCase(Locale.ROOT), code);
            }
        }
        ALIASES.put("en", "en-IN");
        ALIASES.put("english (india)", "en-IN");
        ALIASES.put("hinglish", "hi-IN");
        ALIASES.put("or", "od-IN");
        ALIASES.put("or-in", "od-IN");
        ALIASES.put("oriya", "od-IN");
        ALIASES.put("panjabi", "pa-IN");
        ALIASES.put("meitei", "mni-IN");
        ALIASES.put("meiteilon", "mni-IN");
    }

    /** Parsed RIFF WAV PCM slice for zero-disk AudioTrack playback and unit tests. */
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

    /** Normalizes "Hindi", "hi", "hi-IN", "or-IN", "en-US", etc. into canonical BCP-47 ("hi-IN", "od-IN", "en-IN"). */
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

    /** Human-readable English name ("Hindi", "Punjabi", "Tamil", "English") for prompts & language bias. */
    public static String languageName(String codeOrName) {
        String code = normalizeLanguage(codeOrName, "hi-IN");
        String name = LANGUAGES.get(code);
        if (name == null) return codeOrName == null || codeOrName.isEmpty() ? "Hindi" : codeOrName;
        int paren = name.indexOf(" (");
        return paren > 0 ? name.substring(0, paren) : name;
    }

    /** Builds languageBias list for Meta Muse Voice Transcribe (muse-voice-transcribe-1.0). */
    public static List<String> languageBiasFor(String bcp47OrEmpty) {
        List<String> out = new ArrayList<>();
        if (bcp47OrEmpty == null || bcp47OrEmpty.trim().isEmpty()
                || "auto".equalsIgnoreCase(bcp47OrEmpty) || "unknown".equalsIgnoreCase(bcp47OrEmpty)) {
            out.add("English");
            out.add("Hindi");
            return out;
        }
        String primary = languageName(bcp47OrEmpty);
        out.add(primary);
        if (!"English".equalsIgnoreCase(primary)) out.add("English");
        else out.add("Hindi");
        return out;
    }

    /**
     * Splits spoken reply text into natural breath/sentence groups so the first
     * sentence plays immediately while subsequent sentences synthesize in parallel.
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

    /**
     * Prepares spoken reply text for Indian neural TTS: converts ₹ amounts and
     * Roman Hinglish words ("main", "hoon", "hai", "achha") into native Devanagari
     * when speaking Hindi/Hinglish so vowels & consonants sound genuinely Indian
     * instead of Americanized ("Mayn gar..."), while preserving English terms.
     */
    public static String toSpokenIndian(String text, String langHint) {
        if (text == null || text.isEmpty()) return "";
        boolean hindiMode = "hi-IN".equals(langHint) || TurnTaking.detectLanguageHint(text, langHint == null ? "en-IN" : langHint).equals("hi-IN");
        String s = text.replaceAll("₹\\s*([\\d,]+(?:\\.\\d+)?)", hindiMode ? "$1 रुपये" : "$1 rupees");
        if (!hindiMode) return s;

        StringBuilder out = new StringBuilder(s.length() + 16);
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                int start = i;
                while (i < n) {
                    char ch = s.charAt(i);
                    if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')) i++;
                    else break;
                }
                String word = s.substring(start, i);
                String repl = HINGLISH_PHONETIC.get(word.toLowerCase(Locale.ROOT));
                out.append(repl != null ? repl : word);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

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

    /** Parses a RIFF WAV byte array into raw PCM bytes + sample rate. */
    public static WavData parseWav(byte[] wav) {
        if (wav == null || wav.length < 44) return null;
        if (wav[0] != 'R' || wav[1] != 'I' || wav[2] != 'F' || wav[3] != 'F') return null;
        if (wav[8] != 'W' || wav[9] != 'A' || wav[10] != 'V' || wav[11] != 'E') return null;
        int sampleRate = 24000, channels = 1, bits = 16;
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
}
