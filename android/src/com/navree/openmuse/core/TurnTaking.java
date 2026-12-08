package com.navree.openmuse.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Human & Indian conversational turn-taking, prosody, and intent classifier.
 *
 * Solves the 5 real-world voice problems:
 *   1. Vocal hums & thinking noises ("hmm", "umm", "अम्म", "ਹੂੰ") never fire bogus turns.
 *   2. Mid-thought pauses ("Open WhatsApp aur…", "mera matlab…", "actually…") hold the turn
 *      with extended patience so the user isn't cut off mid-sentence.
 *   3. Explicit wait cues ("ek minute", "ruko zara", "hold on") switch to 25s patient listening.
 *   4. Verbal stop cues ("ruko", "bas karo", "rehne do", "stop") halt TTS & phone actions in <50ms,
 *      without misclassifying device commands like "music band karo" or "stop the timer".
 *   5. Natural conversation endings ("bas itna hi", "theek hai shukriya", "no thanks") close
 *      warmly during follow-up without wasting an LLM round-trip.
 */
public final class TurnTaking {
    private TurnTaking() {}

    public enum Intent {
        /** Pure vocal hum / filler ("hmm", "umm", "uhh") — keep listening. */
        HUM_ONLY,
        /** User paused mid-clause on a filler or conjunction ("...aur", "...matlab", "...umm"). */
        HOLD_TURN,
        /** User explicitly asked OpenMuse to wait ("ek minute", "ruko zara", "hold on"). */
        WAIT_FOR_ME,
        /** User asked OpenMuse to halt immediately ("ruko", "bas karo", "rehne do", "stop"). */
        STOP_NOW,
        /** User signalled the conversation is done ("bas itna hi", "no thanks", "ho gaya"). */
        END_CONVERSATION,
        /** Short satisfied acknowledgement ("achha", "theek hai", "okay") — closes follow-up, holds initial. */
        BACKCHANNEL_ACK,
        /** Complete thought ready for Muse Spark / Muse Wonder. */
        COMPLETE_TURN
    }

    public static final class Analysis {
        public final Intent intent;
        public final String cleaned;
        public final String languageHint;
        public final int silenceMs;
        public final int quietMs;

        Analysis(Intent intent, String cleaned, String languageHint, int silenceMs, int quietMs) {
            this.intent = intent;
            this.cleaned = cleaned;
            this.languageHint = languageHint;
            this.silenceMs = silenceMs;
            this.quietMs = quietMs;
        }
    }

    private static final Set<String> HUM_TOKENS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "hmm", "hmmm", "hm", "umm", "ummm", "um", "uh", "uhh", "uhhh", "mm", "mmm", "mhm", "mmhmm",
            "uhhuh", "erm", "er", "ah", "ahh", "eh", "oh",
            "हम्म", "हम्", "अम्म", "अम्", "ऊं", "ऊँ", "हूं", "हूँ", "अं",
            "ਹੂੰ", "ਹੰਮ", "ਅੰਮ"
    )));

    // Trailing single-word hesitation fillers or dangling conjunctions/postpositions that cannot end a complete thought
    private static final Set<String> TRAILING_HOLD_TOKENS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            // Vocal hums at end of clause
            "hmm", "hmmm", "hm", "umm", "ummm", "um", "uh", "uhh", "mm", "mmm", "erm",
            "हम्म", "अम्म", "ऊं", "ਹੂੰ",
            // Hinglish / Hindi / Punjabi discourse hesitation markers
            "matlab", "mtlb", "toh", "woh", "wo", "yaar", "bhai", "arre", "arey",
            "मतलब", "तो", "वो", "यार", "भाई", "अरे",
            "ਮਤਲਬ", "ਯਾਰ", "ਉਹ",
            // Dangling Indic conjunctions & postpositions (SOV sentences never terminate on these)
            "aur", "ya", "par", "lekin", "magar", "ki", "ke", "ka", "ko", "se", "mein", "me", "pe", "wala", "wali",
            "और", "या", "पर", "लेकिन", "मगर", "कि", "के", "का", "को", "से", "में", "पे", "वाला", "वाली",
            "ਅਤੇ", "ਤੇ", "ਜਾਂ", "ਪਰ", "ਕਿ", "ਨੂੰ", "ਵਿੱਚ", "ਤੋਂ", "ਦਾ", "ਦੀ", "ਦੇ",
            // Dangling English conjunctions, prepositions & articles
            "and", "or", "but", "because", "cause", "cuz", "so", "although", "though",
            "to", "for", "with", "from", "about", "into", "onto", "towards", "between", "without",
            "that", "which", "who", "whose", "if", "when", "while", "whether",
            "the", "a", "an", "my", "your", "his", "her", "their", "our",
            "like", "actually", "basically"
    )));

    private static final Set<String> TRAILING_HOLD_BIGRAMS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "i mean", "you know", "let's see", "lets see", "such as", "kind of", "sort of",
            "ke liye", "के लिए", "ਦੇ ਲਈ", "mera matlab", "मेरा मतलब", "ek second", "एक सेकंड"
    )));

    private static final Set<String> WAIT_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "ek minute", "ek min", "ek second", "ek sec", "ruko zara", "zara ruko", "thoda ruko",
            "ek minute ruko", "ek second ruko", "ruko ek minute", "ruko ek second", "do minute ruko",
            "hold on", "hold on a second", "hold on a sec", "wait", "wait a second", "wait a sec",
            "wait a moment", "wait a minute", "give me a second", "give me a sec", "give me a minute",
            "one second", "one minute", "just a second", "just a moment", "let me check", "let me think",
            "let me see", "dekhta hoon", "dekhti hoon", "sochne do",
            "एक मिनट", "एक सेकंड", "रुको ज़रा", "रुको जरा", "थोड़ा रुको", "एक मिनट रुको", "सोचने दो",
            "ਇੱਕ ਮਿੰਟ", "ਇੱਕ ਸੈਕਿੰਡ", "ਰੁਕੋ ਜ਼ਰਾ", "ਥੋੜ੍ਹਾ ਰੁਕੋ"
    )));

    private static final Set<String> STOP_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "stop", "stop it", "stop now", "stop please", "please stop", "cancel", "cancel it", "cancel that",
            "abort", "enough", "quiet", "be quiet", "shut up", "never mind", "nevermind", "leave it", "forget it",
            "ruko", "ruk", "ruk jao", "ruk ja", "bas", "bas bas", "bas karo", "bas kar", "band karo", "band kar",
            "rehne do", "rehne de", "rehndo", "chhod do", "chhodo", "chod do", "mat karo", "mat kar",
            "cancel karo", "nahi chahiye", "chup", "theek hai ruko", "arre ruko",
            "रुको", "रुक जाओ", "रुक", "बस", "बस बस", "बस करो", "बंद करो", "रहने दो", "छोड़ दो", "मत करो",
            "ਰੁਕੋ", "ਰੁਕ ਜਾਓ", "ਬਸ", "ਬਸ ਕਰੋ", "ਬੰਦ ਕਰੋ", "ਰਹਿਣ ਦਿਓ", "ਛੱਡ ਦਿਓ", "ਨਾ ਕਰੋ"
    )));

    // Device / media nouns where "music band karo" or "stop alarm" is a phone command, NOT aborting OpenMuse
    private static final Set<String> ACTION_TARGET_NOUNS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "music", "song", "songs", "gaana", "gana", "गाना", "ਗਾਨਾ", "video", "youtube", "spotify",
            "alarm", "अलार्म", "timer", "टाइमर", "stopwatch", "wifi", "wi-fi", "bluetooth", "hotspot",
            "flashlight", "torch", "data", "dnd", "location", "gps", "autoplay", "recording", "call"
    )));

    private static final Set<String> END_ALWAYS_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "bas itna hi", "nahi bas", "na bas", "aur kuch nahi", "kuch nahi", "kuch bhi nahi",
            "theek hai shukriya", "theek hai dhanyavaad", "theek hai dhanyavad", "theek hai thanks",
            "thik hai shukriya", "thik hai thanks", "theek hai bas", "acha theek hai bas",
            "ho gaya", "mera kaam ho gaya", "kaam ho gaya",
            "no thanks", "no thank you", "nothing else", "nothing more", "that's all", "thats all",
            "that is all", "that'll be all", "that will be all", "i'm good", "im good", "i am good",
            "all good", "all set", "we're good", "bye", "bye bye", "goodbye", "good night", "goodnight",
            "chalo bye", "ok bye", "okay bye",
            "बस इतना ही", "नहीं बस", "और कुछ नहीं", "कुछ नहीं", "ठीक है शुक्रिया", "ठीक है धन्यवाद",
            "ठीक है बस", "हो गया", "काम हो गया",
            "ਬਸ ਇੰਨਾ ਹੀ", "ਨਹੀਂ ਬਸ", "ਹੋਰ ਕੁਝ ਨਹੀਂ", "ਕੁਝ ਨਹੀਂ", "ਠੀਕ ਹੈ ਸ਼ੁਕਰੀਆ", "ਠੀਕ ਹੈ ਧੰਨਵਾਦ", "ਹੋ ਗਿਆ"
    )));

    private static final Set<String> END_FOLLOWUP_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "nahi", "na", "nope", "no", "nah", "nothing", "done",
            "thank you", "thanks", "thanks a lot", "thank you so much", "thanks yaar", "thanks bhai", "thanks ji",
            "shukriya", "dhanyavaad", "dhanyavad", "bahut shukriya", "bohot shukriya",
            "नहीं", "ना", "शुक्रिया", "धन्यवाद",
            "ਨਹੀਂ", "ਧੰਨਵਾਦ", "ਸ਼ੁਕਰੀਆ"
    )));

    private static final Set<String> BACKCHANNEL_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "acha", "achha", "accha", "theek", "theek hai", "thik hai", "theek h",
            "ok", "okay", "k", "haan", "han", "hanji", "haan ji", "ji", "ji haan",
            "haan theek hai", "acha theek hai", "achha theek hai", "ok theek hai",
            "sahi hai", "badhiya", "badiya", "mast", "great", "perfect", "cool", "nice",
            "got it", "understood", "alright", "right", "samajh gaya", "samajh gayi",
            "अच्छा", "ठीक है", "ठीक", "ओके", "हाँ", "हां", "हाँ जी", "जी", "सही है", "बढ़िया", "समझ गया",
            "ਅੱਛਾ", "ਠੀਕ ਹੈ", "ਹਾਂ", "ਹਾਂ ਜੀ", "ਵਧੀਆ"
    )));

    private static final Set<String> ROMAN_HINGLISH_MARKERS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "kya", "hai", "hain", "hoon", "hun", "tha", "thi", "mera", "meri", "mere", "tumhara", "aapka", "apना", "apna",
            "karo", "kar", "karna", "kardo", "kholo", "khol", "batao", "bata", "bhejo", "bhej", "dikhao", "dikha",
            "sunao", "suna", "lagao", "laga", "chalao", "chala", "nahi", "mat", "acha", "achha", "theek", "thik",
            "yaar", "bhai", "mummy", "papa", "didi", "bhaiya", "kal", "aaj", "abhi", "subah", "shaam", "raat",
            "kitna", "kitne", "kahan", "kidhar", "kaise", "kyun", "kab", "kaun", "konsa", "kaunsa",
            "aur", "lekin", "magar", "matlab", "mein", "ko", "se", "wala", "wali", "ruko", "bas", "zara", "thoda",
            "jaldi", "dekho", "dekh", "suno", "bolo", "bol", "likho", "padho", "shukriya", "dhanyavaad"
    )));

    private static final Pattern PUNCT_TRIM = Pattern.compile("^[\\s,.;:!?¡¿\"'“”‘’()\\[\\]\\-—…]+|[\\s,.;:!?¡¿\"'“”‘’()\\[\\]\\-—]+$");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern TRAILING_ELLIPSIS = Pattern.compile(".*(\\.{2,}|…|—|-)\\s*$");

    /** Full turn analysis for a partial or final transcript. */
    public static Analysis analyze(String rawText, boolean followup, String fallbackLang) {
        String lang = detectLanguageHint(rawText, fallbackLang);
        if (rawText == null || rawText.trim().isEmpty()) {
            return new Analysis(Intent.HUM_ONLY, "", lang, followup ? 1500 : 3600, followup ? 1000 : 2400);
        }
        String raw = rawText.trim();
        boolean trailingDots = TRAILING_ELLIPSIS.matcher(raw).matches();
        String norm = normalize(raw);
        if (norm.isEmpty()) {
            return new Analysis(Intent.HUM_ONLY, "", lang, 3600, 2400);
        }

        String[] tokens = norm.split(" ");
        if (allHums(tokens)) {
            return new Analysis(Intent.HUM_ONLY, "", lang, followup ? 1400 : 4500, followup ? 950 : 3200);
        }

        // Strip leading hums ("umm open WhatsApp" -> "open WhatsApp") before checking intents
        String strippedRaw = stripLeadingHums(raw);
        String strippedNorm = normalize(strippedRaw);
        String[] cleanTokens = strippedNorm.isEmpty() ? tokens : strippedNorm.split(" ");

        // 1. Explicit Wait ("ek minute", "ruko zara", "hold on")
        if (cleanTokens.length <= 6 && WAIT_PHRASES.contains(strippedNorm)) {
            return new Analysis(Intent.WAIT_FOR_ME, strippedRaw, lang, 25000, 20000);
        }

        // 2. Instant Stop ("ruko", "bas karo", "rehne do", "stop") — guard against "music band karo"
        if (cleanTokens.length <= 4 && !containsTargetNoun(cleanTokens) && STOP_PHRASES.contains(strippedNorm)) {
            return new Analysis(Intent.STOP_NOW, strippedRaw, lang, 350, 300);
        }

        // 3. Natural End of Conversation ("bas itna hi", "no thanks", "ho gaya")
        if (cleanTokens.length <= 6 && (END_ALWAYS_PHRASES.contains(strippedNorm)
                || (followup && END_FOLLOWUP_PHRASES.contains(strippedNorm)))) {
            return new Analysis(Intent.END_CONVERSATION, strippedRaw, lang, 700, 550);
        }

        // 4. Short Backchannel Acknowledgement ("achha", "theek hai", "okay")
        if (cleanTokens.length <= 4 && BACKCHANNEL_PHRASES.contains(strippedNorm)) {
            if (followup) {
                return new Analysis(Intent.BACKCHANNEL_ACK, strippedRaw, lang, 750, 550);
            }
            // At the start of a request, saying "achha..." or "okay..." means the user is about to state their command
            return new Analysis(Intent.HOLD_TURN, strippedRaw, lang, 3800, 3000);
        }

        // 5. Mid-Thought Pause / Hesitation ("Open WhatsApp aur...", "Mom ko bolo umm", "actually...")
        String last = cleanTokens[cleanTokens.length - 1];
        String lastTwo = cleanTokens.length >= 2 ? cleanTokens[cleanTokens.length - 2] + " " + last : "";
        boolean endsWithQuestionOrStop = raw.endsWith("?") || raw.endsWith("!") || raw.endsWith("\u0964");
        if (trailingDots || (!endsWithQuestionOrStop && (TRAILING_HOLD_TOKENS.contains(last)
                || TRAILING_HOLD_BIGRAMS.contains(lastTwo)
                || (cleanTokens.length >= 2 && ("acha".equals(last) || "achha".equals(last) || "अच्छा".equals(last)))))) {
            return new Analysis(Intent.HOLD_TURN, stripTrailingHums(strippedRaw), lang, 3800, 3100);
        }

        // 6. Complete Turn — crisp human response latency
        return new Analysis(Intent.COMPLETE_TURN, stripTrailingHums(strippedRaw), lang, 1350, 880);
    }

    public static Intent classify(String rawText, boolean followup) {
        return analyze(rawText, followup, "en-IN").intent;
    }

    public static int recommendedSilenceMs(String partialText, boolean followup) {
        return analyze(partialText, followup, "en-IN").silenceMs;
    }

    /** Removes leading vocal hums ("umm ", "hmm, ", "हम्म ") while preserving the user's real words. */
    public static String stripLeadingHums(String text) {
        if (text == null) return "";
        String rest = text.trim();
        while (!rest.isEmpty()) {
            int sp = firstBreak(rest);
            String head = sp < 0 ? rest : rest.substring(0, sp);
            String cleanHead = normalizeToken(head);
            if (!cleanHead.isEmpty() && HUM_TOKENS.contains(cleanHead)) {
                rest = sp < 0 ? "" : rest.substring(sp).replaceFirst("^[\\s,.;:—\\-…]+", "");
            } else {
                break;
            }
        }
        return rest.trim();
    }

    /** Removes trailing pure hum noises ("Open WhatsApp umm" -> "Open WhatsApp") when delivering a turn. */
    public static String stripTrailingHums(String text) {
        if (text == null) return "";
        String rest = text.trim().replaceFirst("(\\.{2,}|…)+\\s*$", "").trim();
        while (!rest.isEmpty()) {
            int sp = lastBreak(rest);
            String tail = sp < 0 ? rest : rest.substring(sp + 1);
            String cleanTail = normalizeToken(tail);
            if (!cleanTail.isEmpty() && HUM_TOKENS.contains(cleanTail)) {
                rest = sp < 0 ? "" : rest.substring(0, sp).replaceFirst("[\\s,.;:—\\-…]+$", "");
            } else {
                break;
            }
        }
        return rest.trim();
    }

    /**
     * Detects the best Sarvam / Android TTS BCP-47 locale for a given text:
     * Indic Unicode script first, then Roman Hinglish lexical detection, then fallback (default "en-IN").
     */
    public static String detectLanguageHint(String text, String fallbackBcp47) {
        String fb = SarvamClient.normalizeLanguage(fallbackBcp47, "en-IN");
        if ("unknown".equals(fb) || "auto".equals(fb) || fb.isEmpty()) fb = "en-IN";
        if (text == null || text.trim().isEmpty()) return fb;

        int devanagari = 0, gurmukhi = 0, bengali = 0, gujarati = 0, odia = 0,
            tamil = 0, telugu = 0, kannada = 0, malayalam = 0, arabic = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) devanagari++;
            else if (c >= 0x0A00 && c <= 0x0A7F) gurmukhi++;
            else if (c >= 0x0980 && c <= 0x09FF) bengali++;
            else if (c >= 0x0A80 && c <= 0x0AFF) gujarati++;
            else if (c >= 0x0B00 && c <= 0x0B7F) odia++;
            else if (c >= 0x0B80 && c <= 0x0BFF) tamil++;
            else if (c >= 0x0C00 && c <= 0x0C7F) telugu++;
            else if (c >= 0x0C80 && c <= 0x0CFF) kannada++;
            else if (c >= 0x0D00 && c <= 0x0D7F) malayalam++;
            else if (c >= 0x0600 && c <= 0x06FF) arabic++;
        }
        if (gurmukhi >= 2) return "pa-IN";
        if (tamil >= 2) return "ta-IN";
        if (telugu >= 2) return "te-IN";
        if (bengali >= 2) return "as-IN".equals(fb) ? "as-IN" : "bn-IN";
        if (gujarati >= 2) return "gu-IN";
        if (kannada >= 2) return "kn-IN";
        if (malayalam >= 2) return "ml-IN";
        if (odia >= 2) return "od-IN";
        if (arabic >= 2) return "ur-IN";
        if (devanagari >= 2) return "mr-IN".equals(fb) || "ne-IN".equals(fb) ? fb : "hi-IN";

        // Roman Hinglish lexical check
        String norm = normalize(text);
        if (!norm.isEmpty()) {
            String[] toks = norm.split(" ");
            int hits = 0;
            for (String tok : toks) if (ROMAN_HINGLISH_MARKERS.contains(tok)) hits++;
            if (hits >= 2 || (hits == 1 && toks.length <= 4)) return "hi-IN";
        }
        return fb;
    }

    /** Natural human acknowledgement when the user says "ek minute" / "hold on". */
    public static String waitReply(String langHint) {
        if ("pa-IN".equals(langHint)) return "ਹਾਂ ਜੀ, ਆਰਾਮ ਨਾਲ ਬੋਲੋ — ਮੈਂ ਸੁਣ ਰਹੀ ਹਾਂ।";
        if ("hi-IN".equals(langHint)) return "Haan ji, aaram se bolo — main sun rahi hoon.";
        return "Sure, take your time — I'm listening.";
    }

    /** Natural human confirmation when the user says "ruko" / "bas karo" / "stop". */
    public static String stopReply(String langHint) {
        if ("pa-IN".equals(langHint)) return "ਠੀਕ ਹੈ, ਰੁਕ ਗਈ।";
        if ("hi-IN".equals(langHint)) return "Theek hai, ruk gayi.";
        return "Got it, stopped.";
    }

    /** Warm brief sign-off when the user says "bas itna hi" / "theek hai shukriya" / "no thanks". */
    public static String endReply(String langHint) {
        if ("pa-IN".equals(langHint)) return "ਜੀ ਬਿਲਕੁਲ!";
        if ("hi-IN".equals(langHint)) return "Zaroor, kabhi bhi!";
        return "Anytime!";
    }

    // -------------------------------------------------------------- helpers

    private static boolean allHums(String[] tokens) {
        if (tokens.length == 0) return true;
        for (String t : tokens) {
            if (!HUM_TOKENS.contains(t) && !isElongatedHum(t)) return false;
        }
        return true;
    }

    private static boolean isElongatedHum(String t) {
        return t.matches("h+m+|u+m+|u+h+|m+h*m+|a+h+|e+r+m*");
    }

    private static boolean containsTargetNoun(String[] tokens) {
        for (String t : tokens) if (ACTION_TARGET_NOUNS.contains(t)) return true;
        return false;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String t = PUNCT_TRIM.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("");
        t = t.replaceAll("[,.;:!?¡¿\"'“”‘’()\\[\\]…]+", " ");
        return MULTI_SPACE.matcher(t).replaceAll(" ").trim();
    }

    private static String normalizeToken(String s) {
        String n = normalize(s);
        if (isElongatedHum(n)) {
            if (n.startsWith("h")) return "hmm";
            if (n.startsWith("u") && n.contains("m")) return "umm";
            if (n.startsWith("u")) return "uhh";
            if (n.startsWith("m")) return "mm";
        }
        return n;
    }

    private static int firstBreak(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == ',' || c == '.' || c == '—' || c == '…') return i;
        }
        return -1;
    }

    private static int lastBreak(String s) {
        for (int i = s.length() - 1; i >= 0; i--) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == ',' || c == '.' || c == '—' || c == '…') return i;
        }
        return -1;
    }
}
