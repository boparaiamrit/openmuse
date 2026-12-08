package com.navree.openmuse;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

import com.navree.openmuse.core.Conversation;
import com.navree.openmuse.core.J;

import org.json.JSONObject;

/**
 * Phone features exposed to the web UI as window.MuseBridge (in the app, the
 * bubble and the assistant). See docs/bridge.md for the contract.
 */
public class Bridge {
    private final Host host;

    Bridge(Host host) { this.host = host; }

    private Context ctx() { return host.context(); }

    private Brain brain() { return Brain.get(ctx()); }

    private void onUi(Runnable r) { host.runOnUi(r); }

    private void start(Intent i) {
        try { ctx().startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) { AppLog.i("start " + i + ": " + e); }
    }

    // ---------------------------------------------------------------- agent

    @JavascriptInterface public String send(String convId, String text, String optsJson) {
        JSONObject opts = J.parse(optsJson == null || optsJson.isEmpty() ? "{}" : optsJson);
        boolean assistant = (opts != null && opts.optBoolean("assistant")) || host instanceof AssistSession;
        String r = brain().send(convId == null ? "" : convId, text, assistant);
        JSONObject o = J.parse(r);
        return o != null && o.has("id") ? o.optString("id") : r;
    }

    @JavascriptInterface public void stop() { brain().stop(); }

    @JavascriptInterface public boolean busy() { return brain().agent.busy(); }

    @JavascriptInterface public String activeConversation() {
        Brain b = brain();
        if (b.agent.busy()) return b.agent.activeId();
        org.json.JSONArray list = b.store.list();
        return list.length() > 0 ? J.obj(list, 0).optString("id") : "";
    }

    @JavascriptInterface public String getConversation(String id) {
        Brain b = brain();
        // the running conversation is newer in memory than on disk
        Conversation c = b.agent.live(id);
        if (c == null) c = b.store.load(id);
        if (c == null) return "{}";
        JSONObject o = c.toJson(false);
        boolean running = b.agent.busy() && id.equals(b.agent.activeId());
        J.put(o, "busy", running);
        J.put(o, "phase", running ? b.lastPhase : "idle");
        return o.toString();
    }

    @JavascriptInterface public String listConversations() { return brain().store.list().toString(); }

    @JavascriptInterface public void deleteConversation(String id) {
        Brain b = brain();
        if (b.agent.busy() && id.equals(b.agent.activeId())) return;
        b.store.delete(id);
        b.broadcast(J.o("type", "convos"));
    }

    // ------------------------------------------------------------- settings

    @JavascriptInterface public String getSettings() { return Prefs.toJson(ctx()).toString(); }

    @JavascriptInterface public String setSettings(String json) {
        JSONObject o = J.parse(json);
        if (o == null) return "Invalid settings";
        String err = Prefs.apply(ctx(), o);
        if (o.has("voiceId") || o.has("voiceEngine")) Voice.resetMuseAsrFlag();
        brain().broadcast(J.o("type", "settings"));
        return err == null ? "ok" : err;
    }

    @JavascriptInterface public String setApiKey(String key) {
        String r = Prefs.setApiKey(ctx(), key);
        Voice.resetMuseAsrFlag();
        brain().broadcast(J.o("type", "settings"));
        if ("ok".equals(r)) brain().testKey();
        return r;
    }

    @JavascriptInterface public void clearApiKey() {
        Prefs.clearApiKey(ctx());
        Voice.resetMuseAsrFlag();
        brain().broadcast(J.o("type", "settings"));
    }

    @JavascriptInterface public void testKey() { brain().testKey(); }

    @JavascriptInterface public void refreshModels() { brain().testKey(); }

    // ---------------------------------------------------------------- basics

    @JavascriptInterface public boolean isBubble() { return host.isBubble(); }

    /** Only web and mail links leave the app from the UI. */
    @JavascriptInterface public void openExternal(final String url) {
        String s = url == null ? "" : url.toLowerCase();
        if (!s.startsWith("https://") && !s.startsWith("http://") && !s.startsWith("mailto:")) return;
        onUi(() -> host.openExternal(url));
    }

    @JavascriptInterface public void copyText(final String text) {
        onUi(() -> {
            ClipboardManager cm = (ClipboardManager) ctx().getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("OpenMuse", text));
        });
    }

    @JavascriptInterface public String readClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) ctx().getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return "";
            CharSequence t = d.getItemAt(0).coerceToText(ctx());
            return t == null ? "" : t.toString();
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface public void toast(final String msg) {
        onUi(() -> Toast.makeText(ctx(), msg, Toast.LENGTH_SHORT).show());
    }

    // ----------------------------------------------------------------- voice
    @JavascriptInterface public boolean speechAvailable() { return host.voice().available(); }
    @JavascriptInterface public boolean hasMic() { return host.voice().hasMic(); }
    @JavascriptInterface public void requestMic() { onUi(() -> host.voice().requestMic()); }
    @JavascriptInterface public void listen(final String lang) { onUi(() -> host.voice().start(lang, false, false)); }
    @JavascriptInterface public void listenOffline(final String lang) { onUi(() -> host.voice().start(lang, true, false)); }
    @JavascriptInterface public void listenTurn(final String lang, final boolean offline, final boolean followup) {
        onUi(() -> host.voice().start(lang, offline, followup));
    }
    @JavascriptInterface public boolean offlineSpeechAvailable() { return Recognizers.offlineAvailable(ctx()); }
    @JavascriptInterface public void stopListening() { onUi(() -> host.voice().stop()); }
    @JavascriptInterface public void cancelListening() { onUi(() -> host.voice().cancel()); }
    @JavascriptInterface public void speak(final String text, final String lang) { onUi(() -> host.voice().speak(text, lang)); }
    @JavascriptInterface public void previewVoice(final String text, final String lang, final String speaker) {
        onUi(() -> host.voice().preview(text, lang, speaker));
    }
    /** Pause other audio for the whole conversation (true) or let it play again (false). */
    @JavascriptInterface public void audioFocus(final boolean on) { onUi(() -> host.voice().pin(on)); }
    @JavascriptInterface public void stopSpeaking() { onUi(() -> host.voice().stopSpeaking()); }

    // ----------------------------------------------- digital assistant (side button)
    @JavascriptInterface public boolean isDefaultAssistant() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm = ctx().getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT))
                    return rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT);
            }
            String v = Settings.Secure.getString(ctx().getContentResolver(), "voice_interaction_service");
            return v != null && v.startsWith(ctx().getPackageName() + "/");
        } catch (Exception e) {
            return false;
        }
    }
    @JavascriptInterface public void openAssistantSettings() {
        Intent i = new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS);
        if (i.resolveActivity(ctx().getPackageManager()) == null) i = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
        start(i);
    }
    @JavascriptInterface public void openDefaultApps() { start(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); }
    @JavascriptInterface public boolean tryAssistant() {
        if (AssistService.show()) return true;
        try {
            start(new Intent(ctx(), AssistActivity.class).putExtra("forceActivity", true));
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    @JavascriptInterface public boolean isAssistant() { return host instanceof AssistSession || host instanceof AssistActivity; }
    /** The assistant page says which part of the screen takes touches (CSS pixels). */
    @JavascriptInterface public void assistTouchRegion(int x, int y, int w, int h) {
        if (host instanceof AssistSession) ((AssistSession) host).setTouchRegion(x, y, w, h);
    }
    @JavascriptInterface public void assistTouchFull() {
        if (host instanceof AssistSession) ((AssistSession) host).setTouchAll();
    }
    @JavascriptInterface public void assistTouchNone() {
        if (host instanceof AssistSession) ((AssistSession) host).setTouchNone();
    }
    @JavascriptInterface public void haptic() {
        if (host instanceof AssistSession) ((AssistSession) host).haptic();
        else if (host instanceof AssistActivity) ((AssistActivity) host).haptic();
    }

    // ---------------------------------------------------------------- bubble
    @JavascriptInterface public void minimize() { host.minimize(); }
    @JavascriptInterface public void openApp() { host.openApp(); }
    @JavascriptInterface public void setBadge(String kind) { host.setBadge(kind); }
    @JavascriptInterface public boolean bubbleEnabled() { return Bubble.enabled(ctx()); }
    @JavascriptInterface public boolean bubbleRunning() { return Bubble.running(); }
    @JavascriptInterface public void setBubbleEnabled(boolean on) { Bubble.setEnabled(ctx(), on); }
    @JavascriptInterface public boolean canDrawOverlays() { return Settings.canDrawOverlays(ctx()); }
    @JavascriptInterface public void requestOverlay() {
        start(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx().getPackageName())));
    }

    // --------------------------------------------------------- phone control
    /** {on, enabledInSettings, policy, stopped, log} */
    @JavascriptInterface public String phoneState() { return Phone.state(ctx()).toString(); }
    @JavascriptInterface public boolean phoneControlOn() { return Hands.get() != null; }
    @JavascriptInterface public boolean phoneControlEnabledInSettings() { return Phone.enabledInSettings(ctx()); }
    @JavascriptInterface public void openAccessibilitySettings() { start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
    @JavascriptInterface public void openAppInfo() {
        start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx().getPackageName())));
    }
    @JavascriptInterface public String getPhonePolicy() { return PhoneTools.policy(ctx()); }
    @JavascriptInterface public void setPhonePolicy(String p) {
        if (!"ask".equals(p) && !"risky".equals(p) && !"auto".equals(p)) return;
        PhoneTools.prefs(ctx()).edit().putString("phonePolicy", p).apply();
        PhoneTools.allowAllUntil = 0;
    }
    @JavascriptInterface public boolean phoneStopped() { return PhoneTools.stopped; }
    @JavascriptInterface public void setPhoneStopped(boolean s) { PhoneTools.stopped = s; }
    @JavascriptInterface public String phoneLog() { return PhoneTools.log().toString(); }
    @JavascriptInterface public String phoneStatus() {
        try {
            return Phone.call(ctx(), new JSONObject().put("tool", "status")).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    // ---------------------------------------------- background and notifications
    @JavascriptInterface public boolean isBatteryExempt() {
        PowerManager pm = (PowerManager) ctx().getSystemService(Context.POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(ctx().getPackageName());
    }

    @JavascriptInterface public void requestBatteryExemption() {
        try {
            start(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx().getPackageName())));
        } catch (Exception e) {
            start(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    @JavascriptInterface public boolean hasNotificationPermission() {
        return Build.VERSION.SDK_INT < 33 || ctx().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    @JavascriptInterface public void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return;
        if (host instanceof MainActivity) onUi(() -> host.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, MainActivity.REQ_NOTIFY));
        else start(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx().getPackageName()));
    }

    // ------------------------------------------------------------------ about
    @JavascriptInterface public String appVersion() {
        try {
            return ctx().getPackageManager().getPackageInfo(ctx().getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface public String getAppLog() { return AppLog.dump(); }

    @JavascriptInterface public String gpuInfo() { return Gpu.probe(ctx()).toString(); }

    // ------------------------- On-Device Studio Neural TTS (Kokoro-82M / Piper)
    @JavascriptInterface public String neuralTtsState() { return NeuralTts.get(ctx()).stateJson().toString(); }

    @JavascriptInterface public String downloadNeuralVoice(String packId) {
        return NeuralTts.get(ctx()).startDownload(packId);
    }

    @JavascriptInterface public void cancelNeuralVoiceDownload() { NeuralTts.get(ctx()).cancelDownload(); }

    @JavascriptInterface public void selectNeuralVoice(String packId) { NeuralTts.get(ctx()).selectPack(packId); }

    @JavascriptInterface public void deleteNeuralVoice(String packId) { NeuralTts.get(ctx()).deletePack(packId); }

    // ------------------------ On-Device Mobile GPU Inference (Gemma 4 / Qwen)
    @JavascriptInterface public String localGpuState() { return LocalGpuEngine.get(ctx()).stateJson().toString(); }

    @JavascriptInterface public String downloadLocalGpuModel(String id, String customUrl) {
        return LocalGpuEngine.get(ctx()).startDownload(id, customUrl);
    }

    @JavascriptInterface public void cancelLocalGpuDownload() { LocalGpuEngine.get(ctx()).cancelDownload(); }

    @JavascriptInterface public void selectLocalGpuModel(String id) { LocalGpuEngine.get(ctx()).selectModel(id); }

    @JavascriptInterface public void deleteLocalGpuModel(String id) { LocalGpuEngine.get(ctx()).deleteModel(id); }

    @JavascriptInterface public void benchmarkLocalGpu() { LocalGpuEngine.get(ctx()).runBenchmarkAsync(); }

    @JavascriptInterface public String setHfToken(String token) {
        String r = Prefs.setHfToken(ctx(), token);
        brain().broadcast(J.o("type", "settings"));
        brain().broadcast(J.put(LocalGpuEngine.get(ctx()).stateJson(), "type", "local-gpu"));
        return r;
    }

    @JavascriptInterface public void clearHfToken() {
        Prefs.clearHfToken(ctx());
        brain().broadcast(J.o("type", "settings"));
        brain().broadcast(J.put(LocalGpuEngine.get(ctx()).stateJson(), "type", "local-gpu"));
    }
}
