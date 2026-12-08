package com.navree.openmuse;

import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android requires every digital assistant to name a speech recognition
 * service. OpenMuse's forwards to the phone's real recognizer (Google's or
 * Samsung's), with a strict re-entrancy guard so it can never recurse into
 * itself when OpenMuse holds ROLE_ASSISTANT.
 */
public class SpeechService extends RecognitionService {
    private static final AtomicBoolean forwarding = new AtomicBoolean(false);
    private SpeechRecognizer inner;

    @Override protected void onStartListening(Intent intent, final Callback cb) {
        if (!forwarding.compareAndSet(false, true)) {
            AppLog.i("speech: blocked recursive SpeechService call");
            try { cb.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY); } catch (Exception ignored) {}
            return;
        }
        try {
            if (inner != null) {
                try { inner.destroy(); } catch (Exception ignored) {}
                inner = null;
            }
            inner = Recognizers.createForForwarding(this);
            if (inner == null) {
                forwarding.set(false);
                try { cb.error(SpeechRecognizer.ERROR_CLIENT); } catch (Exception ignored) {}
                return;
            }
            inner.setRecognitionListener(new RecognitionListener() {
                @Override public void onReadyForSpeech(Bundle b) { try { cb.readyForSpeech(b); } catch (Exception ignored) {} }
                @Override public void onBeginningOfSpeech() { try { cb.beginningOfSpeech(); } catch (Exception ignored) {} }
                @Override public void onRmsChanged(float db) { try { cb.rmsChanged(db); } catch (Exception ignored) {} }
                @Override public void onBufferReceived(byte[] buf) { try { cb.bufferReceived(buf); } catch (Exception ignored) {} }
                @Override public void onEndOfSpeech() { try { cb.endOfSpeech(); } catch (Exception ignored) {} }
                @Override public void onError(int code) {
                    forwarding.set(false);
                    try { cb.error(code); } catch (Exception ignored) {}
                }
                @Override public void onResults(Bundle b) {
                    forwarding.set(false);
                    try { cb.results(b); } catch (Exception ignored) {}
                }
                @Override public void onPartialResults(Bundle b) { try { cb.partialResults(b); } catch (Exception ignored) {} }
                @Override public void onEvent(int type, Bundle b) {}
            });
            inner.startListening(intent);
        } catch (Exception e) {
            forwarding.set(false);
            AppLog.i("speech forward failed: " + e);
            try { cb.error(SpeechRecognizer.ERROR_CLIENT); } catch (Exception ignored) {}
        }
    }

    @Override protected void onStopListening(Callback cb) {
        if (inner != null) {
            try { inner.stopListening(); } catch (Exception ignored) {}
        }
    }

    @Override protected void onCancel(Callback cb) {
        forwarding.set(false);
        if (inner != null) {
            try { inner.cancel(); } catch (Exception ignored) {}
        }
    }

    @Override public void onDestroy() {
        forwarding.set(false);
        if (inner != null) {
            try { inner.destroy(); } catch (Exception ignored) {}
            inner = null;
        }
        super.onDestroy();
    }
}
