// Voice input (the phone's speech recognition) and speech output (the
// phone's text-to-speech), both through the bridge. Events arrive on
// window.museVoice.
import { bridge, toast } from './core.js';

export const V = {
  engine: localStorage.getItem('muse.voiceEngine') || 'phone', // phone | device (offline)
  lang: localStorage.getItem('muse.voiceLang') || '',
  speakReplies: localStorage.getItem('muse.voiceSpeak') !== '0',
  listening: false,
  speaking: false,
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
  changed();
}

let cb = null; // { onPartial, onFinal, vad }
let ttsDone = null;
let pendingStart = null;

// What we have heard so far in this turn. Phone recognizers differ: some
// keep listening long after you stop, some answer "no match" when stopped
// by hand even though they showed your words. We keep the last words and
// finish the turn ourselves when the recognizer doesn't.
const L = { partial: '', lastChange: 0, started: 0, watch: 0, fallback: 0 };
const SILENCE_MS = 1800; // no new words for this long → done
const QUIET_MS = 1000; // your voice dropped back to the room's noise for this long → done
const MAX_MS = 30000;

// Microphone level: follow the room's background noise and only count what
// rises above it as voice, smoothed so visuals don't flicker.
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
  clearInterval(L.watch); clearTimeout(L.fallback);
  L.watch = 0; L.fallback = 0;
}

// hand the result over exactly once
function deliver(text, reason) {
  const c = cb; cb = null;
  clearTurn();
  V.listening = false; V.level = 0; changed();
  if (c && c.onFinal) c.onFinal(text, reason);
}

// the recognizer should answer now; if it doesn't, use what we heard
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
  armFallback(L.partial ? 900 : 2500);
}

// events from the Android app
window.museVoice = (ev) => {
  if (typeof ev === 'string') { try { ev = JSON.parse(ev); } catch { return; } }
  if (!ev) return;
  switch (ev.type) {
    case 'partial':
      if (!cb) return;
      if ((ev.text || '').trim() && ev.text !== L.partial) { L.partial = ev.text.trim(); L.lastChange = Date.now(); }
      cb.onPartial && cb.onPartial(ev.text || '');
      break;
    case 'final':
      if (!cb) return;
      deliver((ev.text || '').trim() || L.partial);
      break;
    case 'end': // the recognizer noticed you stopped talking
      if (cb) armFallback(L.partial ? 1500 : 4000);
      break;
    case 'level': onLevel((ev.db + 2) / 12); break;
    case 'error': {
      if (!cb) return;
      const code = String(ev.error);
      if (code === 'permission') {
        const c = cb; cb = null; clearTurn();
        V.listening = false; V.level = 0; changed();
        toast('Allow the microphone to use voice');
        pendingStart = c;
        if (c && c.onFinal) c.onFinal('', 'permission');
        return;
      }
      // words were already on screen: keep them rather than losing the turn
      if (L.partial) { deliver(L.partial); return; }
      if (code === 'unavailable') toast('No speech recognition service on this phone.', 5000);
      // 6 = no speech, 7 = no match: nothing was said
      deliver('', code === '6' || code === '7' ? 'silence' : code);
      break;
    }
    case 'permission':
      if (ev.granted && pendingStart) { const c = pendingStart; pendingStart = null; startListening(c); }
      break;
    case 'tts-start': V.speaking = true; changed(); break;
    case 'tts-done': { V.speaking = false; changed(); const f = ttsDone; ttsDone = null; f && f(); break; }
  }
};

// ---- public API ----
export function speechReady() {
  return bridge.call('speechAvailable') !== false;
}

export function startListening(c) {
  if (V.listening) return;
  cb = c;
  clearTurn();
  Object.assign(L, { partial: '', lastChange: 0, started: Date.now() });
  LV.lastLoud = 0; LV.smooth = 0;
  V.listening = true; V.level = 0; changed();
  const offline = V.engine === 'device' && bridge.call('offlineSpeechAvailable');
  bridge.call(offline ? 'listenOffline' : 'listen', V.lang || '');
  // end the turn when you stop talking, even if the recognizer doesn't
  L.watch = setInterval(() => {
    if (!cb) { clearTurn(); return; }
    const now = Date.now();
    const quiet = LV.lastLoud && now - Math.max(L.lastChange, LV.lastLoud) > QUIET_MS;
    if (c.vad !== false && L.partial && (quiet || now - L.lastChange > SILENCE_MS)) { clearInterval(L.watch); L.watch = 0; finishTurn(); }
    else if (now - L.started > MAX_MS) { clearInterval(L.watch); L.watch = 0; finishTurn(); }
  }, 200);
}

/** "I'm done talking": always ends the turn with whatever was heard. */
export function stopListening() {
  if (!V.listening || !cb) return;
  finishTurn();
}

export function cancelListening() {
  clearTurn();
  cb = null;
  bridge.call('cancelListening');
  V.listening = false; V.level = 0; changed();
}

// Markdown → something pleasant to hear.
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
    .replace(/\n{2,}/g, '. ')
    .replace(/\s+/g, ' ')
    .replace(/([.!?:;])\s*\.(\s|$)/g, '$1$2')
    .trim();
  if (t.length > 1400) t = t.slice(0, 1400).replace(/\s\S*$/, '') + '. The rest is in the chat.';
  return t;
}

export function speak(text, done) {
  ttsDone = done;
  V.speaking = true; changed();
  bridge.call('speak', text, V.lang || '');
}

export function stopSpeaking() {
  ttsDone = null;
  V.speaking = false; changed();
  bridge.call('stopSpeaking');
}
