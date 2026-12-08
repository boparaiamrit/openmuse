package com.navree.openmuse.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Clean, conservative plain-English turn-taking classifier.
 *
 * Never hijacks normal English sentences ending in prepositions or pronouns
 * ("Help me", "Read to me", "Check WhatsApp for me", "Turn it on").
 * Only intercepts:
 *   1. Pure vocal filler noises ("um", "uh", "hmm") when no real words were spoken.
 *   2. Explicit short stop commands ("stop", "cancel", "never mind") without device nouns.
 *   3. Natural follow-up sign-offs ("no thanks", "nothing else", "that's all", "goodbye").
 */
public final class TurnTaking {
    private TurnTaking() {}

    public enum Intent {
        HUM_ONLY,
        STOP_NOW,
        END_CONVERSATION,
        COMPLETE_TURN
    }

    public static final class Analysis {
        public final Intent intent;
        public final String cleaned;
        public final String languageHint;

        Analysis(Intent intent, String cleaned) {
            this.intent = intent;
            this.cleaned = cleaned;
            this.languageHint = "en-US";
        }
    }

    private static final Set<String> HUM_TOKENS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "hmm", "hmmm", "hm", "umm", "ummm", "um", "uh", "uhh", "uhhh", "mm", "mmm", "mhm", "erm", "er"
    )));

    private static final Set<String> STOP_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "stop", "stop it", "stop now", "please stop", "cancel", "cancel that", "abort", "never mind", "nevermind"
    )));

    private static final Set<String> ACTION_TARGET_NOUNS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "music", "song", "songs", "video", "youtube", "spotify", "alarm", "timer", "stopwatch",
            "wifi", "wi-fi", "bluetooth", "hotspot", "flashlight", "data", "dnd", "location", "recording", "call"
    )));

    private static final Set<String> END_ALWAYS_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "no thanks", "no thank you", "nothing else", "nothing more", "thats all", "that is all",
            "thatll be all", "that will be all", "all good", "all set", "goodbye", "bye", "bye bye"
    )));

    private static final Set<String> END_FOLLOWUP_PHRASES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "no", "nope", "nah", "nothing", "thank you", "thanks", "im good", "i am good", "done"
    )));

    private static final Pattern PUNCT_TRIM = Pattern.compile("^[\\s,.;:!?¡¿\"'“”‘’()\\[\\]\\-—…]+|[\\s,.;:!?¡¿\"'“”‘’()\\[\\]\\-—…]+$");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");

    public static Intent classify(String rawText, boolean followup) {
        return analyze(rawText, followup).intent;
    }

    public static Analysis analyze(String rawText, boolean followup) {
        String raw = rawText == null ? "" : rawText.trim();
        if (raw.isEmpty()) return new Analysis(Intent.HUM_ONLY, "");
        String norm = normalize(raw);
        if (norm.isEmpty()) return new Analysis(Intent.HUM_ONLY, "");

        String[] tokens = norm.split(" ");
        if (allHums(tokens)) return new Analysis(Intent.HUM_ONLY, "");

        String strippedRaw = stripLeadingHums(raw);
        String strippedNorm = normalize(strippedRaw);
        String[] cleanTokens = strippedNorm.isEmpty() ? tokens : strippedNorm.split(" ");

        if (cleanTokens.length <= 3 && !containsTargetNoun(cleanTokens) && STOP_PHRASES.contains(strippedNorm)) {
            return new Analysis(Intent.STOP_NOW, strippedRaw);
        }
        if (cleanTokens.length <= 5 && (END_ALWAYS_PHRASES.contains(strippedNorm)
                || (followup && END_FOLLOWUP_PHRASES.contains(strippedNorm)))) {
            return new Analysis(Intent.END_CONVERSATION, strippedRaw);
        }

        return new Analysis(Intent.COMPLETE_TURN, stripTrailingHums(strippedRaw));
    }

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

    public static String stopReply() {
        return "Stopped.";
    }

    public static String endReply() {
        return "Anytime.";
    }

    private static boolean allHums(String[] tokens) {
        if (tokens.length == 0) return true;
        for (String t : tokens) {
            if (!HUM_TOKENS.contains(t) && !isElongatedHum(t)) return false;
        }
        return true;
    }

    private static boolean isElongatedHum(String t) {
        return t.matches("h+m+|u+m+|u+h+|m+h*m+|e+r+m*");
    }

    private static boolean containsTargetNoun(String[] tokens) {
        for (String t : tokens) if (ACTION_TARGET_NOUNS.contains(t)) return true;
        return false;
    }

    private static String normalize(String s) {
        if (s == null) return "";
        String t = PUNCT_TRIM.matcher(s.toLowerCase(Locale.ROOT)).replaceAll("");
        t = t.replace("'", "").replace("’", "");
        t = t.replaceAll("[,.;:!?¡¿\"“”‘()\\[\\]…]+", " ");
        return MULTI_SPACE.matcher(t).replaceAll(" ").trim();
    }

    private static String normalizeToken(String s) {
        String n = normalize(s);
        if (isElongatedHum(n)) return "um";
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
