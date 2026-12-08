package com.navree.openmuse;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.WebView;

import com.navree.openmuse.core.AudioUtil;
import com.navree.openmuse.core.J;
import com.navree.openmuse.core.MetaClient;
import com.navree.openmuse.core.TurnTaking;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Human & Indian speech recognition, prosodic turn-taking, on-device studio
 * neural TTS, and hardware-AEC live barge-in for chat dictation, hands-free
 * Voice Mode, and the side-button Digital Assistant.
 *
 * Architecture:
 *   1. Speech Recognition (ASR): Meta's official Muse Voice Transcribe
 *      (muse-voice-transcribe-1.0 on https://api.meta.ai/v1/asr/transcribe)
 *      using the user's existing META_API_KEY — paired with TurnTaking prosody
 *      (humming filter, mid-thought pause holding, "ek minute" 25s hold,
 *      "ruko / bas karo" instant stop) + automatic fallback to Android Speech.
 *   2. Spoken Voice Output (TTS): 100% offline Studio Neural TTS via sherpa-onnx
 *      (Kokoro-82M Multilingual Hindi & English + 20 MB Piper Indian packs —
 *      zero API key!) streamed sentence-by-sentence into float32 AudioTrack,
 *      falling back to Indian-locale Android TextToSpeech only before a pack
 *      is downloaded.
 *   3. Hardware AcousticEchoCanceler barge-in ("stop for me" in <20 ms as soon
 *      as you speak over OpenMuse).
 */
public class Voice {
    static final int REQ_MIC = 9;
    private static final int SR_HZ = 16000;
    private static final int FRAME_SAMPLES = 1600; // 100 ms @ 16 kHz
    private static final Handler main = new Handler(Looper.getMainLooper());

    private static final List<String> DEFAULT_VOICE_KEYWORDS = Collections.unmodifiableList(Arrays.asList(
            "OpenMuse", "WhatsApp", "YouTube Music", "Spotify", "Swiggy", "Zomato",
            "Blinkit", "Zepto", "Flipkart", "GPay", "PhonePe", "Paytm", "Uber", "Ola", "Rapido", "IRCTC"
    ));

    /** Set if a key returns 404/403 on /asr/transcribe in auto mode so subsequent turns use Platform Speech without delay. */
    private static volatile boolean museAsrUnavailable;

    static void resetMuseAsrFlag() {
        museAsrUnavailable = false;
    }

    private final Host host;
    private final WebView web;
    private SpeechRecognizer rec;
    private boolean recOffline;
    private int candidateIdx;
    private volatile boolean activeTurn;
    private volatile boolean heardAnything;
    private volatile boolean followupTurn;
    private String lastLang = "";
    private volatile String lastDetectedLang = "";

    // Muse Voice AudioRecord state
    private final AtomicInteger recGen = new AtomicInteger(0);
    private volatile boolean museRecording;
    private volatile boolean museStopRequested;

    // Neural TTS & AudioTrack + Barge-in state
    private final AtomicInteger speakGen = new AtomicInteger(0);
    private volatile AudioTrack activeTrack;
    private TextToSpeech tts;
    private boolean ttsReady;
    private AudioManager am;
    private AudioFocusRequest focusReq;
    private boolean focused, pinned;

    private final Runnable startupWatchdog = new Runnable() {
        @Override public void run() {
            if (!activeTurn || heardAnything || museRecording) return;
            AppLog.i("voice: recognizer did not respond in time; trying fallback");
            tryFallbackOrFail(SpeechRecognizer.ERROR_CLIENT);
        }
    };

    Voice(Host host, WebView web) {
        this.host = host;
        this.web = web;
    }

    private void emit(String type, String key, Object value) {
        JSONObject o = J.o("type", type);
        if (key != null) J.put(o, key, value);
        emitJson(o);
    }

    private void emitJson(JSONObject o) {
        try {
            final String js = "window.museVoice && window.museVoice(" + o.toString() + ")";
            host.runOnUi(new Runnable() {
                @Override public void run() { if (web != null) web.evaluateJavascript(js, null); }
            });
        } catch (Exception ignored) {
        }
    }

    boolean hasMic() {
        return host.context().checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    void requestMic() {
        host.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
    }

    boolean available() {
        Context c = host.context();
        return !Prefs.apiKey(c).isEmpty() || LocalGpuEngine.get(c).isAudioCapableReady() || Recognizers.available(c);
    }

    private boolean shouldUseMuseAudio(boolean offline) {
        Context c = host.context();
        String eng = Prefs.voiceEngine(c);
        if ("local-gpu".equals(eng) && LocalGpuEngine.get(c).isAudioCapableReady()) return true;
        if (offline || "phone".equals(eng) || "device".equals(eng)) return false;
        if ("muse".equals(eng)) return !Prefs.apiKey(c).isEmpty();
        if ("auto".equals(eng)) {
            if (!Prefs.apiKey(c).isEmpty() && !museAsrUnavailable) return true;
            return LocalGpuEngine.get(c).isAudioCapableReady();
        }
        return false;
    }

    private static String defaultIndianLocale() {
        Locale def = Locale.getDefault();
        String tag = def == null ? "" : def.toLanguageTag();
        if (tag.endsWith("-IN")) return tag;
        return "en-IN";
    }

    private void focus(boolean on) {
        try {
            if (am == null) am = (AudioManager) host.context().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            if (on && !focused) {
                AudioAttributes aa = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
                focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                        .setAudioAttributes(aa)
                        .setOnAudioFocusChangeListener(new AudioManager.OnAudioFocusChangeListener() {
                            @Override public void onAudioFocusChange(int change) {}
                        }).build();
                focused = am.requestAudioFocus(focusReq) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            } else if (!on && focused) {
                am.abandonAudioFocusRequest(focusReq);
                focused = false;
            }
        } catch (Exception e) {
            AppLog.i("audio focus: " + e);
        }
    }

    /** Keep other audio paused for a whole conversation (voice mode, the assistant). */
    void pin(boolean on) {
        pinned = on;
        focus(on);
    }

    private void release() { if (!pinned) focus(false); }

    /** Must run on the UI thread. */
    void start(String lang) { start(lang, false, false); }

    void start(String lang, boolean offline) { start(lang, offline, false); }

    /**
     * Starts listening for one user turn.
     * @param offline use on-device speech recognizer
     * @param followup true right after OpenMuse finishes answering ("Anything else?")
     */
    void start(String lang, boolean offline, boolean followup) {
        main.removeCallbacks(startupWatchdog);
        stopSpeakingInternal(false);
        recGen.incrementAndGet();
        museRecording = false;
        museStopRequested = false;
        followupTurn = followup;

        if (!hasMic()) {
            if (host instanceof MainActivity) requestMic();
            emit("error", "error", "permission");
            return;
        }
        Context c = host.context();
        if ("device".equals(Prefs.voiceEngine(c))) offline = true;
        if (offline && !Recognizers.offlineAvailable(c)) offline = false;

        lastLang = lang == null ? "" : lang.trim();
        if (shouldUseMuseAudio(offline)) {
            startMuseRecorder(lastLang, followup);
            return;
        }
        if ("local-gpu".equals(Prefs.voiceEngine(c)) && Recognizers.offlineAvailable(c)) {
            offline = true;
        }
        if (!offline && !Recognizers.available(c)) {
            emit("error", "error", "unavailable");
            return;
        }
        candidateIdx = 0;
        startWithRecognizer(offline, 0);
    }

    // ----------------------------- Meta Muse Voice Transcribe (muse-voice-transcribe-1.0)

    private void startMuseRecorder(final String lang, final boolean followup) {
        final int myGen = recGen.incrementAndGet();
        final Context appCtx = host.context().getApplicationContext();
        focus(true);
        activeTurn = true;
        heardAnything = true;
        museRecording = true;
        museStopRequested = false;

        new Thread(new Runnable() {
            @Override public void run() {
                runMuseAudioLoop(myGen, appCtx, lang, followup);
            }
        }, "openmuse-muse-asr").start();
    }

    private void runMuseAudioLoop(final int myGen, final Context appCtx, final String lang, final boolean followup) {
        int minBuf = AudioRecord.getMinBufferSize(SR_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufBytes = Math.max(minBuf > 0 ? minBuf : FRAME_SAMPLES * 4, FRAME_SAMPLES * 6);
        AudioRecord ar = null;
        NoiseSuppressor ns = null;
        try {
            ar = createAudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, bufBytes);
            if (ar == null) ar = createAudioRecord(MediaRecorder.AudioSource.MIC, bufBytes);
            if (ar == null) {
                museRecording = false;
                fallbackFromMuse(myGen);
                return;
            }
            try {
                if (NoiseSuppressor.isAvailable()) {
                    ns = NoiseSuppressor.create(ar.getAudioSessionId());
                    if (ns != null) ns.setEnabled(true);
                }
            } catch (Throwable ignored) {}

            ar.startRecording();
            if (ar.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                museRecording = false;
                fallbackFromMuse(myGen);
                return;
            }
            emit("ready", null, null);

            final String apiKey = Prefs.apiKey(appCtx);
            final MetaClient client = new MetaClient(Prefs.baseUrl(appCtx), apiKey);
            final String voiceModel = Prefs.voiceModelId(appCtx);
            final String mode = Prefs.voiceMode(appCtx);
            final List<String> langBias = AudioUtil.languageBiasFor(lang);

            short[] frame = new short[FRAME_SAMPLES];
            // 300 ms pre-roll ring buffer (3 frames) so initial consonants are never clipped
            short[][] preRoll = new short[3][FRAME_SAMPLES];
            int preIdx = 0, preCount = 0;

            short[] segment = new short[SR_HZ * 24]; // up to 24s per utterance chunk
            int segLen = 0;

            double floorRms = 180.0;
            boolean inSpeech = false;
            int loudStreak = 0;
            int quietStreak = 0;
            int holdCount = 0;
            String accumulated = "";
            long turnStarted = System.currentTimeMillis();
            long maxTurnMs = followup ? 9500L : 24000L;
            long holdDeadline = 0L;

            while (recGen.get() == myGen && activeTurn) {
                int read = readFullFrame(ar, frame);
                if (read <= 0) break;

                double rms = computeRms(frame, read);
                float db = (float) Math.max(-2.0, Math.min(10.0, (20.0 * Math.log10(Math.max(1.0, rms) / 220.0)) * 0.48));
                emit("level", "db", db);

                double speechThresh = Math.max(floorRms * 2.35, floorRms + 195.0);
                boolean voiceNow = rms > speechThresh;
                if (!inSpeech && !voiceNow) {
                    floorRms = floorRms * 0.90 + rms * 0.10;
                }

                if (!inSpeech) {
                    System.arraycopy(frame, 0, preRoll[preIdx], 0, read);
                    preIdx = (preIdx + 1) % preRoll.length;
                    if (preCount < preRoll.length) preCount++;

                    if (voiceNow) {
                        loudStreak++;
                        if (loudStreak >= 2) {
                            inSpeech = true;
                            quietStreak = 0;
                            holdDeadline = 0L;
                            segLen = 0;
                            int startSlot = (preIdx - preCount + preRoll.length) % preRoll.length;
                            for (int p = 0; p < preCount; p++) {
                                short[] pf = preRoll[(startSlot + p) % preRoll.length];
                                if (segLen + FRAME_SAMPLES <= segment.length) {
                                    System.arraycopy(pf, 0, segment, segLen, FRAME_SAMPLES);
                                    segLen += FRAME_SAMPLES;
                                }
                            }
                            emit("speech", null, null);
                        }
                    } else {
                        loudStreak = 0;
                    }
                } else {
                    if (segLen + read <= segment.length) {
                        System.arraycopy(frame, 0, segment, segLen, read);
                        segLen += read;
                    }
                    if (voiceNow) quietStreak = 0;
                    else quietStreak++;
                }

                long now = System.currentTimeMillis();
                int pauseFrames = followup && accumulated.isEmpty() ? 7 : 9; // 700ms followup, 900ms normal
                boolean chunkReady = inSpeech && (museStopRequested || quietStreak >= pauseFrames || segLen >= SR_HZ * 22);

                if (chunkReady && segLen > FRAME_SAMPLES * 2) {
                    byte[] wav = AudioUtil.buildWav(segment, segLen, SR_HZ);
                    inSpeech = false;
                    loudStreak = 0;
                    quietStreak = 0;
                    segLen = 0;

                    String piece;
                    try {
                        String eng = Prefs.voiceEngine(appCtx);
                        boolean useLocalAudioGpu = ("local-gpu".equals(eng) || apiKey.isEmpty())
                                && LocalGpuEngine.get(appCtx).isAudioCapableReady();
                        if (useLocalAudioGpu) {
                            piece = LocalGpuEngine.get(appCtx).transcribeAudioOnGpu(wav, mode);
                        } else {
                            MetaClient.TranscribeResult tr = client.transcribe(wav, voiceModel, langBias, DEFAULT_VOICE_KEYWORDS);
                            piece = tr.transcript;
                        }
                    } catch (MetaClient.ApiException ae) {
                        AppLog.i("muse asr error (" + ae.code + "): " + ae.getMessage());
                        if ("auto".equals(Prefs.voiceEngine(appCtx)) && ("not_found".equals(ae.code) || ae.status == 403 || ae.status == 404)) {
                            museAsrUnavailable = true;
                        }
                        if (!accumulated.isEmpty()) {
                            finishMuseTurn(myGen, appCtx, accumulated, lastDetectedLang, "complete_turn", mode);
                            return;
                        }
                        museRecording = false;
                        fallbackFromMuse(myGen);
                        return;
                    } catch (Exception e) {
                        AppLog.i("muse asr error: " + e.getMessage());
                        if (!accumulated.isEmpty()) {
                            finishMuseTurn(myGen, appCtx, accumulated, lastDetectedLang, "complete_turn", mode);
                            return;
                        }
                        museRecording = false;
                        fallbackFromMuse(myGen);
                        return;
                    }
                    if (recGen.get() != myGen) return;

                    String fbLang = !lastDetectedLang.isEmpty() ? lastDetectedLang : (lang.isEmpty() ? defaultIndianLocale() : lang);
                    String det = TurnTaking.detectLanguageHint(piece, fbLang);
                    if (!det.isEmpty()) lastDetectedLang = det;

                    if (!accumulated.isEmpty() && !piece.isEmpty()) {
                        TurnTaking.Analysis pieceA = TurnTaking.analyze(piece, followup, det);
                        if (pieceA.intent == TurnTaking.Intent.STOP_NOW || pieceA.intent == TurnTaking.Intent.END_CONVERSATION) {
                            finishMuseTurn(myGen, appCtx, pieceA.cleaned, pieceA.languageHint, pieceA.intent.name().toLowerCase(Locale.ROOT), mode);
                            return;
                        }
                        if (pieceA.intent == TurnTaking.Intent.WAIT_FOR_ME) {
                            holdDeadline = System.currentTimeMillis() + 20000L;
                            maxTurnMs = Math.max(maxTurnMs, (System.currentTimeMillis() - turnStarted) + 22000L);
                            emitJson(J.o("type", "partial", "text", accumulated, "holding", true, "reason", "wait"));
                            continue;
                        }
                    }
                    String joined = accumulated.isEmpty() ? piece : (piece.isEmpty() ? accumulated : accumulated + " " + piece);
                    TurnTaking.Analysis a = TurnTaking.analyze(joined, followup, det);

                    if (a.intent == TurnTaking.Intent.HUM_ONLY && !museStopRequested) {
                        if (followup && now - turnStarted > 5000L) {
                            finishMuseSilence(myGen);
                            return;
                        }
                        emitJson(J.o("type", "partial", "text", accumulated, "holding", true, "reason", "hum"));
                        maxTurnMs = Math.max(maxTurnMs, (now - turnStarted) + 8000L);
                        continue;
                    }

                    if (a.intent == TurnTaking.Intent.HOLD_TURN && !museStopRequested && holdCount < 2) {
                        holdCount++;
                        accumulated = a.cleaned;
                        holdDeadline = System.currentTimeMillis() + 4200L;
                        maxTurnMs = Math.max(maxTurnMs, (System.currentTimeMillis() - turnStarted) + 8500L);
                        emitJson(J.o("type", "partial", "text", accumulated, "holding", true, "reason", "hold"));
                        continue;
                    }

                    finishMuseTurn(myGen, appCtx, a.cleaned, a.languageHint, a.intent.name().toLowerCase(Locale.ROOT), mode);
                    return;
                }

                if (museStopRequested && !inSpeech) {
                    if (!accumulated.isEmpty()) {
                        finishMuseTurn(myGen, appCtx, accumulated, lastDetectedLang, "complete_turn", mode);
                    } else {
                        finishMuseSilence(myGen);
                    }
                    return;
                }

                if (holdDeadline > 0 && !inSpeech && now >= holdDeadline) {
                    finishMuseTurn(myGen, appCtx, accumulated, lastDetectedLang, "complete_turn", mode);
                    return;
                }

                if (!inSpeech && now - turnStarted >= maxTurnMs) {
                    if (!accumulated.isEmpty()) {
                        finishMuseTurn(myGen, appCtx, accumulated, lastDetectedLang, "complete_turn", mode);
                    } else {
                        finishMuseSilence(myGen);
                    }
                    return;
                }
            }
        } catch (Throwable t) {
            AppLog.i("muse recorder: " + t);
            if (recGen.get() == myGen) fallbackFromMuse(myGen);
        } finally {
            museRecording = false;
            if (ns != null) { try { ns.release(); } catch (Exception ignored) {} }
            if (ar != null) {
                try { ar.stop(); } catch (Exception ignored) {}
                try { ar.release(); } catch (Exception ignored) {}
            }
        }
    }

    private void finishMuseTurn(int myGen, Context appCtx, String text, String langHint, String intentName, String mode) {
        if (recGen.get() != myGen) return;
        String finalOut = text == null ? "" : text.trim();
        String outLang = langHint == null ? "" : langHint;
        boolean gpuTr = false;
        if ("complete_turn".equals(intentName) && !finalOut.isEmpty()
                && "translate".equals(mode) && !"en-IN".equals(outLang)
                && LocalGpuEngine.get(appCtx).isReady()) {
            try {
                finalOut = LocalGpuEngine.get(appCtx).translate(finalOut, outLang, "en-IN", "colloquial").text;
                outLang = "en-IN";
                gpuTr = true;
            } catch (Exception ignored) {}
        }
        activeTurn = false;
        museRecording = false;
        release();
        emitJson(J.o("type", "final", "text", finalOut, "cleaned", finalOut,
                "lang", outLang, "intent", intentName, "gpuTranslated", gpuTr));
    }

    private void finishMuseSilence(int myGen) {
        if (recGen.get() != myGen) return;
        activeTurn = false;
        museRecording = false;
        release();
        emit("error", "error", "6");
    }

    private void fallbackFromMuse(final int myGen) {
        host.runOnUi(new Runnable() {
            @Override public void run() {
                if (recGen.get() != myGen) return;
                if (Recognizers.available(host.context())) {
                    AppLog.i("voice: falling back from Muse Voice ASR to platform recognizer");
                    candidateIdx = 0;
                    startWithRecognizer(false, 0);
                } else {
                    activeTurn = false;
                    release();
                    emit("error", "error", "2");
                }
            }
        });
    }

    private static AudioRecord createAudioRecord(int source, int bufBytes) {
        try {
            AudioRecord ar = new AudioRecord(source, SR_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes);
            if (ar.getState() == AudioRecord.STATE_INITIALIZED) return ar;
            ar.release();
        } catch (Throwable ignored) {}
        return null;
    }

    private static int readFullFrame(AudioRecord ar, short[] buf) {
        int off = 0;
        while (off < buf.length) {
            int n = ar.read(buf, off, buf.length - off);
            if (n <= 0) return off > 0 ? off : n;
            off += n;
        }
        return off;
    }

    private static double computeRms(short[] buf, int len) {
        if (len <= 0) return 0;
        double sum = 0;
        for (int i = 0; i < len; i++) {
            double v = buf[i];
            sum += v * v;
        }
        return Math.sqrt(sum / len);
    }

    // ----------------------------------------- Android Platform Speech fallback

    private void startWithRecognizer(final boolean offline, final int idx) {
        main.removeCallbacks(startupWatchdog);
        if (rec != null && (recOffline != offline || idx != candidateIdx)) {
            try { rec.destroy(); } catch (Exception ignored) {}
            rec = null;
        }
        candidateIdx = idx;
        if (rec == null) {
            recOffline = offline;
            rec = offline ? Recognizers.create(host.context(), true)
                    : (idx == 0 ? Recognizers.create(host.context(), false) : Recognizers.createFallback(host.context(), idx));
            if (rec == null) {
                activeTurn = false;
                release();
                emit("error", "error", "unavailable");
                return;
            }
            rec.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) {
                    heardAnything = true;
                    main.removeCallbacks(startupWatchdog);
                    emit("ready", null, null);
                }
                @Override public void onBeginningOfSpeech() {
                    heardAnything = true;
                    main.removeCallbacks(startupWatchdog);
                    emit("speech", null, null);
                }
                @Override public void onRmsChanged(float db) { emit("level", "db", db); }
                @Override public void onBufferReceived(byte[] buf) {}
                @Override public void onEndOfSpeech() { emit("end", null, null); }
                @Override public void onError(int code) {
                    main.removeCallbacks(startupWatchdog);
                    if (!heardAnything && !recOffline && (code == SpeechRecognizer.ERROR_CLIENT || code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)) {
                        if (tryNextCandidate()) return;
                    }
                    activeTurn = false;
                    release();
                    emit("error", "error", String.valueOf(code));
                }
                @Override public void onResults(Bundle b) {
                    main.removeCallbacks(startupWatchdog);
                    activeTurn = false;
                    release();
                    final String txt = first(b);
                    final String det = TurnTaking.detectLanguageHint(txt, lastLang.isEmpty() ? defaultIndianLocale() : lastLang);
                    lastDetectedLang = det;
                    final TurnTaking.Analysis a = TurnTaking.analyze(txt, followupTurn, det);
                    final Context appCtx = host.context().getApplicationContext();
                    boolean wantInstantGpuTranslate = a.intent == TurnTaking.Intent.COMPLETE_TURN
                            && !a.cleaned.isEmpty()
                            && "translate".equals(Prefs.voiceMode(appCtx))
                            && !"en-IN".equals(det)
                            && LocalGpuEngine.get(appCtx).isReady();
                    if (wantInstantGpuTranslate) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                String out = a.cleaned;
                                try {
                                    out = LocalGpuEngine.get(appCtx).translate(a.cleaned, det, "en-IN", "colloquial").text;
                                } catch (Exception ignored) {}
                                emitJson(J.o("type", "final", "text", out, "cleaned", out, "lang", "en-IN",
                                        "intent", "complete_turn", "gpuTranslated", true));
                            }
                        }, "openmuse-voice-gputr").start();
                        return;
                    }
                    emitJson(J.o("type", "final", "text", txt, "cleaned", a.cleaned, "lang", det,
                            "intent", a.intent.name().toLowerCase(Locale.ROOT)));
                }
                @Override public void onPartialResults(Bundle b) {
                    heardAnything = true;
                    main.removeCallbacks(startupWatchdog);
                    emit("partial", "text", first(b));
                }
                @Override public void onEvent(int t, Bundle b) {}
            });
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, host.context().getPackageName());
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3400);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2600);
        String recogLang = lastLang.length() > 0 ? lastLang : defaultIndianLocale();
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, recogLang);
        focus(true);
        activeTurn = true;
        heardAnything = false;
        try {
            rec.startListening(i);
            main.postDelayed(startupWatchdog, 4500);
        } catch (Exception e) {
            AppLog.i("voice start failed: " + e);
            if (!recOffline && tryNextCandidate()) return;
            activeTurn = false;
            release();
            emit("error", "error", "unavailable");
        }
    }

    private boolean tryNextCandidate() {
        int total = Recognizers.pickList(host.context()).size();
        if (candidateIdx + 1 < total) {
            AppLog.i("voice: switching to recognizer candidate #" + (candidateIdx + 1));
            startWithRecognizer(false, candidateIdx + 1);
            return true;
        }
        if (!recOffline && Recognizers.offlineAvailable(host.context())) {
            AppLog.i("voice: falling back to on-device recognizer");
            startWithRecognizer(true, 0);
            return true;
        }
        return false;
    }

    private void tryFallbackOrFail(int code) {
        try { if (rec != null) rec.cancel(); } catch (Exception ignored) {}
        if (!recOffline && tryNextCandidate()) return;
        activeTurn = false;
        release();
        emit("error", "error", String.valueOf(code));
    }

    void stop() {
        main.removeCallbacks(startupWatchdog);
        if (museRecording) {
            museStopRequested = true;
            return;
        }
        if (rec != null) {
            try { rec.stopListening(); } catch (Exception ignored) {}
        }
    }

    void cancel() {
        main.removeCallbacks(startupWatchdog);
        recGen.incrementAndGet();
        museRecording = false;
        museStopRequested = false;
        activeTurn = false;
        if (rec != null) {
            try { rec.cancel(); } catch (Exception ignored) {}
        }
        release();
    }

    private static String first(Bundle b) {
        if (b == null) return "";
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r != null && !r.isEmpty() ? r.get(0) : "";
    }

    // ------------------- On-Device Kokoro-82M / Piper Neural TTS + Barge-In

    void speak(final String text, final String lang) {
        speakWithOptions(text, lang, null);
    }

    void preview(final String text, final String lang, final String speakerOverride) {
        String sample = (text == null || text.trim().isEmpty())
                ? "Namaste! Main OpenMuse hoon — bataiye, aapke phone pe abhi kya kaam karna hai?"
                : text.trim();
        speakWithOptions(sample, lang, speakerOverride);
    }

    private void speakWithOptions(final String text, final String lang, final String speakerOverride) {
        stopSpeakingInternal(false);
        if (text == null || text.trim().isEmpty()) {
            emit("tts-done", null, null);
            return;
        }
        final int myGen = speakGen.incrementAndGet();
        final Context c = host.context().getApplicationContext();
        final String fallbackLang = !lastDetectedLang.isEmpty() ? lastDetectedLang : defaultIndianLocale();
        final String targetLang = (lang != null && !lang.trim().isEmpty())
                ? AudioUtil.normalizeLanguage(lang, fallbackLang)
                : TurnTaking.detectLanguageHint(text, fallbackLang);

        if (NeuralTts.get(c).isReady()) {
            final String speaker = (speakerOverride != null && !speakerOverride.trim().isEmpty())
                    ? NeuralTts.normalizeSpeaker(speakerOverride)
                    : Prefs.neuralSpeaker(c);
            final float pace = Prefs.voicePace(c);
            new Thread(new Runnable() {
                @Override public void run() {
                    runNeuralTts(myGen, c, text, targetLang, speaker, pace);
                }
            }, "openmuse-neural-tts").start();
            return;
        }
        speakPlatformOnUi(myGen, text, targetLang);
    }

    private void runNeuralTts(final int myGen, final Context c, final String text,
                              final String targetLang, final String speaker, final float pace) {
        final NeuralTts neural = NeuralTts.get(c);
        final List<String> sentences = AudioUtil.splitSentences(text);
        if (sentences.isEmpty()) {
            if (speakGen.get() == myGen) emit("tts-done", null, null);
            return;
        }

        // Prefetch lookahead holder so Sentence N+1 synthesizes while Sentence N is playing
        final Object lock = new Object();
        final NeuralTts.AudioSlice[] prefetched = new NeuralTts.AudioSlice[sentences.size()];
        final Throwable[] errors = new Throwable[sentences.size()];
        final boolean[] done = new boolean[sentences.size()];

        for (int idx = 0; idx < sentences.size(); idx++) {
            final int slot = idx;
            if (slot <= 1) startNeuralWorker(myGen, neural, sentences.get(slot), targetLang, speaker, pace, lock, prefetched, errors, done, slot);
        }

        boolean startedPlayback = false;
        for (int i = 0; i < sentences.size(); i++) {
            if (speakGen.get() != myGen) return;
            if (i + 2 < sentences.size()) {
                startNeuralWorker(myGen, neural, sentences.get(i + 2), targetLang, speaker, pace, lock, prefetched, errors, done, i + 2);
            }
            NeuralTts.AudioSlice slice = null;
            Throwable err = null;
            synchronized (lock) {
                while (!done[i] && speakGen.get() == myGen) {
                    try { lock.wait(60); } catch (InterruptedException ie) { return; }
                }
                slice = prefetched[i];
                err = errors[i];
                prefetched[i] = null;
            }
            if (speakGen.get() != myGen) return;
            if (err != null || slice == null || slice.samples == null || slice.samples.length == 0) {
                AppLog.i("neural tts fallback: " + (err != null ? err.getMessage() : "empty audio"));
                if (!startedPlayback) {
                    speakPlatformOnUi(myGen, text, targetLang);
                } else {
                    emit("tts-done", null, null);
                }
                return;
            }
            if (!startedPlayback) {
                startedPlayback = true;
                focus(true);
                emit("tts-start", null, null);
                maybeStartBargeIn(myGen);
            }
            playFloatPcm(myGen, slice);
        }
        if (speakGen.get() == myGen) {
            release();
            emit("tts-done", null, null);
        }
    }

    private void startNeuralWorker(final int myGen, final NeuralTts neural, final String sentence,
                                   final String lang, final String speaker, final float pace,
                                   final Object lock, final NeuralTts.AudioSlice[] out, final Throwable[] err,
                                   final boolean[] done, final int slot) {
        new Thread(new Runnable() {
            @Override public void run() {
                if (speakGen.get() != myGen) return;
                NeuralTts.AudioSlice slice = null;
                Throwable ex = null;
                try {
                    slice = neural.synthesize(sentence, lang, speaker, pace);
                } catch (Throwable t) {
                    ex = t;
                }
                synchronized (lock) {
                    out[slot] = slice;
                    err[slot] = ex;
                    done[slot] = true;
                    lock.notifyAll();
                }
            }
        }, "openmuse-kokoro-" + slot).start();
    }

    private void playFloatPcm(final int myGen, NeuralTts.AudioSlice slice) {
        int sr = Math.max(8000, slice.sampleRate);
        int minBuf = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT);
        int bufSize = Math.max(minBuf > 0 ? minBuf : 16384, 16384);
        AudioTrack track = null;
        try {
            track = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    new AudioFormat.Builder()
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .build(),
                    bufSize,
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
            );
            if (track.getState() != AudioTrack.STATE_INITIALIZED) return;
            activeTrack = track;
            track.play();
            int pos = 0;
            final int chunk = 2048; // ~85 ms @ 24 kHz for <20 ms barge-in cutoff
            while (pos < slice.samples.length && speakGen.get() == myGen) {
                int len = Math.min(chunk, slice.samples.length - pos);
                int w = track.write(slice.samples, pos, len, AudioTrack.WRITE_BLOCKING);
                if (w <= 0) break;
                pos += w;
            }
            if (speakGen.get() == myGen) {
                try { Thread.sleep(55); } catch (InterruptedException ignored) {}
            }
        } catch (Throwable t) {
            AppLog.i("audiotrack float: " + t);
        } finally {
            if (activeTrack == track) activeTrack = null;
            if (track != null) {
                try { track.pause(); track.flush(); } catch (Exception ignored) {}
                try { track.release(); } catch (Exception ignored) {}
            }
        }
    }

    private void speakPlatformOnUi(final int myGen, final String text, final String targetLang) {
        host.runOnUi(new Runnable() {
            @Override public void run() {
                if (speakGen.get() != myGen) return;
                if (tts == null) {
                    tts = new TextToSpeech(host.context(), new TextToSpeech.OnInitListener() {
                        @Override public void onInit(int status) {
                            ttsReady = status == TextToSpeech.SUCCESS;
                            if (speakGen.get() != myGen) return;
                            if (ttsReady) speakNowPlatform(myGen, text, targetLang);
                            else emit("tts-done", null, null);
                        }
                    });
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override public void onStart(String id) {
                            if ("p0".equals(id) || "last".equals(id)) {
                                emit("tts-start", null, null);
                                maybeStartBargeIn(speakGen.get());
                            }
                        }
                        @Override public void onDone(String id) {
                            if ("last".equals(id)) {
                                speakGen.incrementAndGet();
                                release();
                                emit("tts-done", null, null);
                            }
                        }
                        @Override public void onError(String id) {
                            speakGen.incrementAndGet();
                            release();
                            emit("tts-done", null, null);
                        }
                    });
                    return;
                }
                if (ttsReady) speakNowPlatform(myGen, text, targetLang);
                else emit("tts-done", null, null);
            }
        });
    }

    private void speakNowPlatform(int myGen, String text, String lang) {
        if (speakGen.get() != myGen) return;
        try {
            focus(true);
            Locale loc = Locale.forLanguageTag(lang != null && !lang.isEmpty() ? lang : defaultIndianLocale());
            int avail = tts.isLanguageAvailable(loc);
            if (avail < TextToSpeech.LANG_AVAILABLE) {
                Locale indEng = Locale.forLanguageTag("en-IN");
                if (tts.isLanguageAvailable(indEng) >= TextToSpeech.LANG_AVAILABLE) loc = indEng;
            }
            tts.setLanguage(loc);
            tts.setSpeechRate(Prefs.voicePace(host.context()));
            int max = Math.max(500, TextToSpeech.getMaxSpeechInputLength() - 50);
            ArrayList<String> parts = new ArrayList<>();
            String rest = text;
            while (rest.length() > max) {
                int cut = rest.lastIndexOf(". ", max);
                if (cut < max / 2) cut = max;
                parts.add(rest.substring(0, cut + 1));
                rest = rest.substring(cut + 1);
            }
            parts.add(rest);
            for (int n = 0; n < parts.size(); n++) {
                String uid = (n == parts.size() - 1) ? "last" : ("p" + n);
                tts.speak(parts.get(n), n == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, uid);
            }
        } catch (Exception e) {
            AppLog.i("tts failed: " + e);
            emit("tts-done", null, null);
        }
    }

    /**
     * Hardware-AEC Barge-In Monitor: while OpenMuse speaks, listens through
     * VOICE_COMMUNICATION + AcousticEchoCanceler so if the user speaks over OpenMuse
     * ("ruko", "no wait", or their next instruction), TTS stops immediately and
     * OpenMuse enters listening mode ("stop for me").
     */
    private void maybeStartBargeIn(final int myGen) {
        final Context c = host.context().getApplicationContext();
        if (!Prefs.bargeIn(c) || !hasMic()) return;
        final boolean headset = hasHeadsetConnected(c);
        final boolean aecAvail = AcousticEchoCanceler.isAvailable();
        if (!headset && !aecAvail) return;

        new Thread(new Runnable() {
            @Override public void run() {
                int minBuf = AudioRecord.getMinBufferSize(SR_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufBytes = Math.max(minBuf > 0 ? minBuf : 3200, 6400);
                AudioRecord ar = null;
                AcousticEchoCanceler aec = null;
                NoiseSuppressor ns = null;
                try {
                    ar = createAudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, bufBytes);
                    if (ar == null) return;
                    boolean aecActive = false;
                    if (aecAvail) {
                        try {
                            aec = AcousticEchoCanceler.create(ar.getAudioSessionId());
                            if (aec != null) {
                                aec.setEnabled(true);
                                aecActive = aec.getEnabled();
                            }
                        } catch (Throwable ignored) {}
                    }
                    if (!headset && !aecActive) return;
                    try {
                        if (NoiseSuppressor.isAvailable()) {
                            ns = NoiseSuppressor.create(ar.getAudioSessionId());
                            if (ns != null) ns.setEnabled(true);
                        }
                    } catch (Throwable ignored) {}

                    ar.startRecording();
                    if (ar.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) return;

                    short[] frame = new short[960]; // 60 ms @ 16kHz
                    long started = System.currentTimeMillis();
                    double residualFloor = 450.0;
                    int voiceFrames = 0;

                    while (speakGen.get() == myGen && !activeTurn) {
                        int n = readFullFrame(ar, frame);
                        if (n <= 0) break;
                        double rms = computeRms(frame, n);
                        long elapsed = System.currentTimeMillis() - started;
                        if (elapsed < 380L) {
                            residualFloor = Math.max(260.0, residualFloor * 0.7 + rms * 0.3);
                            continue;
                        }
                        double trigger = headset
                                ? Math.max(residualFloor * 2.4, 850.0)
                                : Math.max(residualFloor * 3.1, 1450.0);
                        if (rms > trigger) {
                            voiceFrames++;
                            if (voiceFrames >= 5) { // ~300 ms sustained human voice onset
                                if (speakGen.get() == myGen) {
                                    AppLog.i("voice: acoustic barge-in — stopping TTS for user");
                                    stopSpeakingInternal(false);
                                    emitJson(J.o("type", "barge-in"));
                                }
                                return;
                            }
                        } else {
                            voiceFrames = Math.max(0, voiceFrames - 1);
                            residualFloor = residualFloor * 0.94 + rms * 0.06;
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (aec != null) { try { aec.release(); } catch (Exception ignored) {} }
                    if (ns != null) { try { ns.release(); } catch (Exception ignored) {} }
                    if (ar != null) {
                        try { ar.stop(); } catch (Exception ignored) {}
                        try { ar.release(); } catch (Exception ignored) {}
                    }
                }
            }
        }, "openmuse-barge-in").start();
    }

    private static boolean hasHeadsetConnected(Context c) {
        try {
            AudioManager m = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (m == null) return false;
            AudioDeviceInfo[] devs = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            if (devs == null) return false;
            for (AudioDeviceInfo d : devs) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == 26 /* TYPE_BLE_HEADSET */) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void stopSpeakingInternal(boolean emitDone) {
        speakGen.incrementAndGet();
        AudioTrack t = activeTrack;
        if (t != null) {
            try { t.pause(); t.flush(); } catch (Exception ignored) {}
        }
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }
        if (emitDone) emit("tts-done", null, null);
    }

    void stopSpeaking() {
        stopSpeakingInternal(false);
        release();
    }

    void destroy() {
        main.removeCallbacks(startupWatchdog);
        recGen.incrementAndGet();
        speakGen.incrementAndGet();
        museRecording = false;
        activeTurn = false;
        pinned = false;
        stopSpeakingInternal(false);
        focus(false);
        if (rec != null) {
            try { rec.destroy(); } catch (Exception ignored) {}
            rec = null;
        }
        if (tts != null) {
            try { tts.shutdown(); } catch (Exception ignored) {}
            tts = null;
        }
    }
}
