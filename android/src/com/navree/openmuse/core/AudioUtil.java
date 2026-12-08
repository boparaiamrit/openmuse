package com.navree.openmuse.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java audio & plain English sentence utilities (no Android imports):
 *   - 16-bit mono PCM RIFF WAV encoding & decoding
 *   - Natural English sentence splitting for low-latency streaming neural speech
 */
public final class AudioUtil {
    private AudioUtil() {}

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

    /** English language bias for Meta Muse Voice Transcribe (muse-voice-transcribe-1.0). */
    public static List<String> languageBiasFor(String bcp47OrEmpty) {
        return Collections.singletonList("English");
    }

    /**
     * Splits spoken reply text into natural English sentences so the first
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
            boolean endPunct = ch == '.' || ch == '?' || ch == '!' || ch == '\n';
            if (endPunct) {
                if (ch == '.' && i + 1 < t.length() && Character.isDigit(t.charAt(i + 1))) continue;
                if (ch == '.' && endsWithAbbrev(cur)) continue;
                boolean nextSpaceOrEnd = (i + 1 == t.length()) || Character.isWhitespace(t.charAt(i + 1));
                if (nextSpaceOrEnd && cur.toString().trim().length() >= 18) {
                    out.add(cur.toString().trim());
                    cur.setLength(0);
                }
            } else if (cur.length() >= 220 && (ch == ',' || ch == ';' || ch == ':' || ch == '—')) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            } else if (cur.length() >= 400 && ch == ' ') {
                out.add(cur.toString().trim());
                cur.setLength(0);
            }
        }
        if (cur.toString().trim().length() > 0) {
            String rem = cur.toString().trim();
            if (!out.isEmpty() && rem.length() < 14 && out.get(out.size() - 1).length() + rem.length() < 260) {
                out.set(out.size() - 1, out.get(out.size() - 1) + " " + rem);
            } else {
                out.add(rem);
            }
        }
        return out;
    }

    private static boolean endsWithAbbrev(StringBuilder sb) {
        String s = sb.toString().trim().toLowerCase(Locale.ROOT);
        return s.endsWith("mr.") || s.endsWith("mrs.") || s.endsWith("ms.") || s.endsWith("dr.")
                || s.endsWith("st.") || s.endsWith("vs.") || s.endsWith("etc.");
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
        writeIntLE(out, 16, 16);
        writeShortLE(out, 20, 1);
        writeShortLE(out, 22, 1);
        writeIntLE(out, 24, sampleRate);
        writeIntLE(out, 28, sampleRate * 2);
        writeShortLE(out, 32, 2);
        writeShortLE(out, 34, 16);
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
