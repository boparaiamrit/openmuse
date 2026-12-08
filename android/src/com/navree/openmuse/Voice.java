package com.navree.openmuse;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.WebView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Phone speech recognition and text-to-speech for chat voice input, voice mode
 * and the side-button assistant. Results arrive at window.museVoice({...}).
 */
public class Voice {
    static final int REQ_MIC = 9;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private final Host host;
    private final WebView web;
    private SpeechRecognizer rec;
    private boolean recOffline;
    private int candidateIdx;
    private boolean activeTurn;
    private boolean heardAnything;
    private String lastLang = "";
    private TextToSpeech tts;
    private boolean ttsReady;
    private AudioManager am;
    private AudioFocusRequest focusReq;
    private boolean focused, pinned;

    private final Runnable startupWatchdog = new Runnable() {
        @Override public void run() {
            if (!activeTurn || heardAnything) return;
            AppLog.i("voice: recognizer did not respond in time; trying fallback");
            tryFallbackOrFail(SpeechRecognizer.ERROR_CLIENT);
        }
    };

    Voice(Host host, WebView web) {
        this.host = host;
        this.web = web;
    }

    private void emit(String type, String key, Object value) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            if (key != null) o.put(key, value);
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

    boolean available() { return Recognizers.available(host.context()); }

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
    void start(String lang) { start(lang, false); }

    /** offline: use the phone's on-device recognizer (no internet needed for speech). */
    void start(String lang, boolean offline) {
        main.removeCallbacks(startupWatchdog);
        if (!hasMic()) {
            // Only prompt automatically inside MainActivity where Android shows the dialog in place.
            // In AssistSession or Bubble, keep the overlay visible so the user sees the Allow / Type buttons.
            if (host instanceof MainActivity) requestMic();
            emit("error", "error", "permission");
            return;
        }
        if (offline && !Recognizers.offlineAvailable(host.context())) offline = false;
        if (!offline && !available()) {
            emit("error", "error", "unavailable");
            return;
        }
        lastLang = lang == null ? "" : lang;
        candidateIdx = 0;
        startWithRecognizer(offline, 0);
    }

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
                    // ERROR_CLIENT (5) or ERROR_INSUFFICIENT_PERMISSIONS (9) before ready often means
                    // an OEM/system recognizer rejected binding; try the next recognizer automatically.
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
                    emit("final", "text", first(b));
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
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500);
        if (lastLang.length() > 0) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lastLang);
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
        if (rec != null) {
            try { rec.stopListening(); } catch (Exception ignored) {}
        }
    }

    void cancel() {
        main.removeCallbacks(startupWatchdog);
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

    void speak(final String text, final String lang) {
        if (text == null || text.trim().isEmpty()) {
            emit("tts-done", null, null);
            return;
        }
        if (tts == null) {
            tts = new TextToSpeech(host.context(), new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) {
                    ttsReady = status == TextToSpeech.SUCCESS;
                    if (ttsReady) speakNow(text, lang);
                    else emit("tts-done", null, null);
                }
            });
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) { emit("tts-start", null, null); }
                @Override public void onDone(String id) { if ("last".equals(id)) emit("tts-done", null, null); }
                @Override public void onError(String id) { emit("tts-done", null, null); }
            });
            return;
        }
        if (ttsReady) speakNow(text, lang);
        else emit("tts-done", null, null);
    }

    private void speakNow(String text, String lang) {
        try {
            if (lang != null && lang.length() > 0) tts.setLanguage(Locale.forLanguageTag(lang));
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
                tts.speak(parts.get(n), n == 0 ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, n == parts.size() - 1 ? "last" : "p" + n);
            }
        } catch (Exception e) {
            AppLog.i("tts failed: " + e);
            emit("tts-done", null, null);
        }
    }

    void stopSpeaking() {
        if (tts != null) {
            try { tts.stop(); } catch (Exception ignored) {}
        }
    }

    void destroy() {
        main.removeCallbacks(startupWatchdog);
        activeTurn = false;
        pinned = false;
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
