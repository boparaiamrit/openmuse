package com.navree.openmuse;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Picks a real platform speech recognizer and never routes back into
 * OpenMuse's own forwarding {@link SpeechService}.
 *
 * Why explicit selection matters on Android 12–15:
 * When OpenMuse holds ROLE_ASSISTANT, Android routes untargeted
 * {@code SpeechRecognizer.createSpeechRecognizer(ctx)} calls to OpenMuse's own
 * {@link SpeechService} even when {@code Settings.Secure.voice_recognition_service}
 * is null, which would otherwise cause infinite recursion on the main thread.
 * Additionally, {@code com.google.android.as} (Android System Intelligence)
 * sorts alphabetically before {@code com.google.android.tts} and rejects app
 * callers, so candidates must be scored explicitly.
 */
final class Recognizers {
    private Recognizers() {}

    static boolean offlineAvailable(Context c) {
        try {
            return Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(c);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean available(Context c) {
        try {
            return !pickList(c).isEmpty() || offlineAvailable(c) || SpeechRecognizer.isRecognitionAvailable(c);
        } catch (Exception e) {
            return false;
        }
    }

    /** Creates a recognizer for OpenMuse's UI (never OpenMuse's own SpeechService). */
    static SpeechRecognizer create(Context c, boolean offline) {
        return createInternal(c, offline, 0, false);
    }

    /** Creates a fallback recognizer at candidate index {@code skip} when index 0 fails. */
    static SpeechRecognizer createFallback(Context c, int skip) {
        return createInternal(c, false, skip, false);
    }

    /** Strictly non-recursive recognizer for {@link SpeechService} forwarding. */
    static SpeechRecognizer createForForwarding(Context c) {
        return createInternal(c, false, 0, true);
    }

    private static SpeechRecognizer createInternal(Context c, boolean offline, int index, boolean forwarding) {
        try {
            if (offline && offlineAvailable(c)) return SpeechRecognizer.createOnDeviceSpeechRecognizer(c);
            List<ComponentName> candidates = pickList(c);
            if (index >= 0 && index < candidates.size()) {
                return SpeechRecognizer.createSpeechRecognizer(c, candidates.get(index));
            }
            if (offlineAvailable(c)) return SpeechRecognizer.createOnDeviceSpeechRecognizer(c);
            if (forwarding) return null; // never risk binding back into SpeechService
            return SpeechRecognizer.isRecognitionAvailable(c) ? SpeechRecognizer.createSpeechRecognizer(c) : null;
        } catch (Exception e) {
            AppLog.i("recognizer create failed: " + e);
            return null;
        }
    }

    static ComponentName pick(Context c) {
        List<ComponentName> all = pickList(c);
        return all.isEmpty() ? null : all.get(0);
    }

    /** Ordered list of real recognizers: Google Speech Services → Google App → Samsung → other OEMs. */
    static List<ComponentName> pickList(Context c) {
        List<ResolveInfo> raw;
        try {
            raw = c.getPackageManager().queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0);
        } catch (Exception e) {
            return Collections.emptyList();
        }
        if (raw == null || raw.isEmpty()) return Collections.emptyList();
        final String myPkg = c.getPackageName();
        List<Scored> scored = new ArrayList<>();
        for (ResolveInfo r : raw) {
            if (r == null || r.serviceInfo == null) continue;
            ServiceInfo si = r.serviceInfo;
            String pkg = si.packageName == null ? "" : si.packageName;
            String cls = si.name == null ? "" : si.name;
            if (pkg.isEmpty() || cls.isEmpty() || pkg.equals(myPkg)) continue;
            if (!si.exported) continue;
            // Android System Intelligence internal recognizers reject 3P app bindings or hang silently.
            if (pkg.equals("com.google.android.as") || pkg.equals("com.google.android.as.oss")) continue;
            int s = score(pkg, cls);
            scored.add(new Scored(new ComponentName(pkg, cls), s));
        }
        Collections.sort(scored, new Comparator<Scored>() {
            @Override public int compare(Scored a, Scored b) { return Integer.compare(b.score, a.score); }
        });
        List<ComponentName> out = new ArrayList<>(scored.size());
        for (Scored x : scored) out.add(x.cn);
        return out;
    }

    private static int score(String pkg, String cls) {
        if (pkg.equals("com.google.android.tts")) return 100; // Speech Recognition & Synthesis from Google
        if (pkg.equals("com.google.android.googlequicksearchbox")) return 92;
        if (pkg.equals("com.samsung.android.bixby.agent") || pkg.equals("com.samsung.android.scs")) return 85;
        if (pkg.startsWith("com.samsung.")) return 78;
        if (pkg.startsWith("com.google.")) return 70;
        if (cls.toLowerCase().contains("google")) return 65;
        return 50;
    }

    private static final class Scored {
        final ComponentName cn;
        final int score;
        Scored(ComponentName cn, int score) { this.cn = cn; this.score = score; }
    }
}
