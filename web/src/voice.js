// Voice input (Meta Muse Voice Transcribe muse-voice-transcribe-1.0 or Android
// Platform Speech), semantic turn-taking & pause holding, offline studio neural
// speech output (Kokoro-82M / Piper via sherpa-onnx), and hardware-AEC barge-in.
import { bridge, toast, saveSettings, store } from './core.js';
import { analyzeTurn } from './turntaking.js';

export const V = {
  engine: localStorage.getItem('muse.voiceEngine') || 'auto', // auto | muse | local-gpu | phone | device
  lang: localStorage.getItem('muse.voiceLang') || '',
  speakReplies: localStorage.getItem('muse.voiceSpeak') !== '0',
  listening: false,
  speaking: false,
  holding: '', // '' | 'hold' | 'hum' | 'wait'
  lastLang: '',
  level: 0, // 0..1, smoothed voice level above the room's noise
};
const subs = new Set();
export const onVoice = (f) => { subs.add(f); return () => subs.delete(f); };
let vraf = 0;
const changed = () => {
  if (vraf) return;
  vraf = requestAnimationFrame(() => { vraf = 0; subs.forEach((f) => f()); });
};

export function setVoicePref(k, v) {
  V[k] = v;
  const key = { engine: 'muse.voiceEngine', lang: 'muse.voiceLang', speakReplies: 'muse.voiceSpeak' }[k];
  if (key) localStorage.setItem(key, k === 'speakReplies' ? (v ? '1' : '0') : v);
  if (k === 'engine') saveSettings({ voiceEngine: v });
  changed();
}

export function syncVoiceFromSettings(s) {
  if (!s || typeof s !== 'object') return;
  if (s.voiceEngine && s.voiceEngine !== V.engine) {
    V.engine = s.voiceEngine;
    localStorage.setItem('muse.voiceEngine', s.voiceEngine);
    changed();
  }
}

let cb = null; // { onPartial, onFinal, vad, followup, maxMs }
let ttsDone = null;
let ttsBarged = null;
let pendingStart = null;

// Turn state: supports dynamic semantic endpointing & multi-clause stitching
// when a user pauses mid-thought ("Open WhatsApp aur… umm… Mom ko bolo…").
const L = {
  partial: '',
  heldPrefix: '',
  holdRetries: 0,
  lastChange: 0,
  started: 0,
  maxMs: 30000,
  watch: 0,
  fallback: 0,
  holdTimer: 0,
};

// Microphone level: follow room floor and smooth voice peaks.
const LV = { floor: 0.15, smooth: 0, lastLoud: 0 };
const clamp01 = (x) => Math.max(0, Math.min(1, x));
function onLevel(raw) {
  raw = clamp01(raw);
  LV.floor = raw < LV.floor ? LV.floor * 0.6 + raw * 0.4 : LV.floor + (raw - LV.floor) * 0.008;
  const voice = clamp01((raw - LV.floor - 0.1) / (1 - LV.floor));
  LV.smooth = LV.smooth * 0.75 + voice * 0.25;
  if (voice > 0.3) LV.lastLoud = Date.now();
  V.level = LV.smooth;
  changed();
}

function clearTurn() {
  clearInterval(L.watch);
  clearTimeout(L.fallback);
  clearTimeout(L.holdTimer);
  L.watch = 0; L.fallback = 0; L.holdTimer = 0;
}

function currentAnalysis(rawText) {
  const followup = !!(cb && cb.followup);
  return analyzeTurn(rawText, followup, V.lang || V.lastLang || 'en-IN');
}

// Hand the finalized turn over exactly once, enriched with TurnTaking analysis.
function deliver(rawText, reason, serverAnalysis) {
  const c = cb; cb = null;
  clearTurn();
  const a = serverAnalysis || currentAnalysis(rawText);
  if (a && a.lang) V.lastLang = a.lang;
  const outText = a && a.intent === 'hum_only' ? '' : ((a && a.cleaned) || (rawText || '').trim());
  V.listening = false; V.holding = ''; V.level = 0; changed();
  if (c && c.onFinal) c.onFinal(outText, outText ? reason : (reason || 'silence'), a);
}

function armFallback(ms) {
  if (L.fallback) return;
  L.fallback = setTimeout(() => {
    L.fallback = 0;
    if (!cb) return;
    bridge.call('cancelListening');
    deliver(L.partial, L.partial ? undefined : 'silence');
  }, ms);
}

function finishTurn() {
  bridge.call('stopListening');
  armFallback(L.partial ? 950 : 2500);
}

function invokeNativeListen(c) {
  const s = store.settings || {};
  const eng = s.voiceEngine || V.engine || 'auto';
  const offline = eng === 'device' && bridge.call('offlineSpeechAvailable');
  if (bridge.has('listenTurn')) {
    bridge.call('listenTurn', V.lang || '', !!offline, !!(c && c.followup));
  } else {
    bridge.call(offline ? 'listenOffline' : 'listen', V.lang || '');
  }
}

// Seamlessly resumes listening when Android's platform recognizer closes early
// on a mid-thought pause ("Open WhatsApp aur") or pure initial hum ("umm").
function holdAndContinue(prefix, holdKind, waitWindowMs) {
  if (!cb) return false;
  clearTimeout(L.fallback); L.fallback = 0;
  clearTimeout(L.holdTimer);
  L.heldPrefix = prefix || '';
  L.partial = L.heldPrefix;
  L.lastChange = Date.now();
  L.holdRetries++;
  V.holding = holdKind;
  changed();
  if (cb.onPartial) cb.onPartial(L.partial, currentAnalysis(L.partial));
  invokeNativeListen(cb);
  L.holdTimer = setTimeout(() => {
    L.holdTimer = 0;
    if (!cb) return;
    if (L.partial === L.heldPrefix) {
      bridge.call('cancelListening');
      deliver(L.partial, L.partial ? undefined : 'silence');
    }
  }, waitWindowMs);
  return true;
}

function joinWithPrefix(piece) {
  const p = (piece || '').trim();
  if (!L.heldPrefix) return p;
  if (!p) return L.heldPrefix;
  if (p.toLowerCase().startsWith(L.heldPrefix.toLowerCase())) return p;
  return L.heldPrefix + ' ' + p;
}

// Events from Android Voice.java
window.museVoice = (ev) => {
  if (typeof ev === 'string') { try { ev = JSON.parse(ev); } catch { return; } }
  if (!ev) return;
  switch (ev.type) {
    case 'partial': {
      if (!cb) return;
      clearTimeout(L.holdTimer); L.holdTimer = 0;
      const merged = joinWithPrefix(ev.text || '');
      if (merged && merged !== L.partial) {
        L.partial = merged;
        L.lastChange = Date.now();
      }
      const a = currentAnalysis(merged || L.partial);
      V.holding = ev.holding ? (ev.reason || 'hold')
        : (a.intent === 'hold_turn' ? 'hold' : a.intent === 'hum_only' && (ev.text || '').trim() ? 'hum' : (cb.patient ? 'wait' : ''));
      changed();
      cb.onPartial && cb.onPartial(merged || L.partial, a);
      break;
    }
    case 'final': {
      if (!cb) return;
      const rawPiece = (ev.text || '').trim();
      if (ev.lang) V.lastLang = ev.lang;
      // Check if the fresh clause after a held pause is a standalone meta-command ("rehne do", "bas karo", "ek minute")
      if (L.heldPrefix && rawPiece) {
        const pieceA = currentAnalysis(rawPiece);
        if (pieceA.intent === 'stop_now' || pieceA.intent === 'end_conversation') {
          L.heldPrefix = '';
          deliver(rawPiece, undefined, pieceA);
          return;
        }
        if (pieceA.intent === 'wait_for_me') {
          // User said "WhatsApp kholo aur…" then "ek minute" — keep their prefix and wait 20s patiently!
          holdAndContinue(L.heldPrefix, 'wait', 20000);
          return;
        }
      }
      const merged = joinWithPrefix(rawPiece) || L.partial;
      const a = currentAnalysis(merged);
      if (ev.intent && !L.heldPrefix) a.intent = ev.intent;
      // 1. Pure vocal hum on initial turn ("umm", "hmm"): keep listening instead of firing LLM!
      if (cb.vad !== false && !cb.followup && a.intent === 'hum_only' && L.holdRetries < 2 && Date.now() - L.started < 9000) {
        holdAndContinue('', 'hum', 4500);
        return;
      }
      // 2. Platform recognizer cut off mid-clause ("Open WhatsApp aur", "mera matlab"): stitch continuation!
      if (cb.vad !== false && a.intent === 'hold_turn' && L.holdRetries < 1 && a.cleaned) {
        holdAndContinue(a.cleaned, 'hold', 3900);
        return;
      }
      deliver(merged, undefined, a);
      break;
    }
    case 'end': {
      if (!cb) return;
      const a = currentAnalysis(L.partial);
      armFallback(L.partial ? Math.max(1200, a.silenceMs) : 4000);
      break;
    }
    case 'level': onLevel((ev.db + 2) / 12); break;
    case 'error': {
      if (!cb) return;
      const code = String(ev.error);
      if (code === 'permission') {
        const c = cb; cb = null; clearTurn();
        V.listening = false; V.holding = ''; V.level = 0; changed();
        toast('Allow the microphone to use voice');
        pendingStart = c;
        if (c && c.onFinal) c.onFinal('', 'permission');
        return;
      }
      // Words were already captured before recognizer stopped: deliver or hold them cleanly
      if (L.partial) {
        const a = currentAnalysis(L.partial);
        if (cb.vad !== false && a.intent === 'hold_turn' && L.holdRetries < 1 && (code === '6' || code === '7')) {
          holdAndContinue(a.cleaned, 'hold', 3400);
          return;
        }
        deliver(L.partial, undefined, a);
        return;
      }
      if (code === 'unavailable') toast('No speech recognition service on this phone.', 5000);
      deliver('', code === '6' || code === '7' ? 'silence' : code);
      break;
    }
    case 'permission':
      if (ev.granted && pendingStart) { const c = pendingStart; pendingStart = null; startListening(c); }
      break;
    case 'tts-start':
      V.speaking = true; changed();
      break;
    case 'tts-done': {
      V.speaking = false; ttsBarged = null; changed();
      const f = ttsDone; ttsDone = null; f && f();
      break;
    }
    case 'barge-in': {
      // User spoke over OpenMuse: cut speech state and jump straight into listening!
      V.speaking = false; ttsDone = null; changed();
      const b = ttsBarged; ttsBarged = null;
      if (b) b();
      break;
    }
  }
};

// ---- public API ----
export function speechReady() {
  return bridge.call('speechAvailable') !== false;
}

export function startListening(c) {
  if (V.listening) cancelListening();
  cb = c;
  clearTurn();
  Object.assign(L, {
    partial: '',
    heldPrefix: '',
    holdRetries: 0,
    lastChange: 0,
    started: Date.now(),
    maxMs: (c && c.maxMs) || 30000,
  });
  LV.lastLoud = 0; LV.smooth = 0;
  V.listening = true;
  V.holding = c && c.patient ? 'wait' : '';
  V.level = 0;
  changed();
  invokeNativeListen(c);

  // Semantic prosody endpoint watcher
  L.watch = setInterval(() => {
    if (!cb) { clearTurn(); return; }
    const now = Date.now();
    if (c.vad !== false && L.partial) {
      const a = currentAnalysis(L.partial);
      // Pure hum ("umm", "hmm"): never auto-cut early on initial turn
      if (a.intent === 'hum_only') {
        if (c.followup && now - Math.max(L.lastChange, LV.lastLoud || L.started) > 3200) {
          clearInterval(L.watch); L.watch = 0; finishTurn();
        }
        return;
      }
      const lastActivity = Math.max(L.lastChange, LV.lastLoud);
      const quietDone = LV.lastLoud && (now - lastActivity > a.quietMs);
      const silenceDone = L.lastChange && (now - L.lastChange > a.silenceMs);
      if (quietDone || silenceDone) {
        clearInterval(L.watch); L.watch = 0; finishTurn();
        return;
      }
    }
    if (now - L.started > L.maxMs) {
      clearInterval(L.watch); L.watch = 0; finishTurn();
    }
  }, 180);
}

/** "I'm done talking": immediately finalizes whatever was heard so far. */
export function stopListening() {
  if (!V.listening || !cb) return;
  clearTimeout(L.holdTimer); L.holdTimer = 0;
  finishTurn();
}

export function cancelListening() {
  clearTurn();
  cb = null;
  bridge.call('cancelListening');
  V.listening = false; V.holding = ''; V.level = 0; changed();
}

// Markdown → natural spoken prose for Kokoro-82M / Piper Studio Neural TTS.
export function speakable(md) {
  let t = (md || '')
    .replace(/```[\s\S]*?```/g, ' ')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/<?\b(?:https?:\/\/|www\.)[^\s>)]+>?/gi, '')
    .replace(/[\p{Extended_Pictographic}\u{1F1E6}-\u{1F1FF}\u{1F3FB}-\u{1F3FF}\uFE0F\u200D\u20E3]/gu, '')
    .replace(/<[^>]+>/g, '')
    .replace(/^#+\s*/gm, '')
    .replace(/^\s*>\s?/gm, '')
    .replace(/^\s*[-*+]\s+/gm, '')
    .replace(/^\s*\d+\.\s+/gm, '')
    .replace(/\*\*|__|\*|_|~~/g, '')
    .replace(/^\s*\|.*\|\s*$/gm, '')
    .replace(/₹\s*([\d,]+(?:\.\d+)?)/g, '$1 rupees')
    .replace(/\n{2,}/g, '. ')
    .replace(/\s+/g, ' ')
    .replace(/([.!?:;\u0964])\s*\.(\s|$)/g, '$1$2')
    .trim();
  if (t.length > 1400) t = t.slice(0, 1400).replace(/\s\S*$/, '') + '. Baaki details chat mein hain.';
  return t;
}

export function speak(text, done, onBarged) {
  ttsDone = done || null;
  ttsBarged = onBarged || null;
  V.speaking = true; changed();
  bridge.call('speak', text, V.lang || V.lastLang || '');
}

export function stopSpeaking() {
  ttsDone = null;
  ttsBarged = null;
  V.speaking = false; changed();
  bridge.call('stopSpeaking');
}
