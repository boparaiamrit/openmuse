// Plain-English voice input & built-in offline Studio English Neural TTS.
//
// Zero aggressive JS cutoff timers, zero mid-turn SpeechRecognizer restart loops,
// and zero 30Hz Preact VDOM re-renders during microphone level updates.
import { bridge, toast } from './core.js';
import { analyzeTurn } from './turntaking.js';

export const V = {
  speakReplies: localStorage.getItem('muse.voiceSpeak') !== '0',
  listening: false,
  speaking: false,
  level: 0, // 0..1 smoothed live mic level (read directly by Mascot RAF & CSS --voice-lvl)
};

window.__museVoiceLevel = 0;

const subs = new Set();
export const onVoice = (f) => { subs.add(f); return () => subs.delete(f); };
let vraf = 0;
const changed = () => {
  if (vraf) return;
  vraf = requestAnimationFrame(() => { vraf = 0; subs.forEach((f) => f()); });
};

export function setVoicePref(k, v) {
  V[k] = v;
  if (k === 'speakReplies') localStorage.setItem('muse.voiceSpeak', v ? '1' : '0');
  changed();
}

let cb = null; // { onPartial, onFinal, followup, maxMs }
let ttsDone = null;
let pendingStart = null;

const L = {
  partial: '',
  fallback: 0,
  maxTimer: 0,
};

// Smooth microphone level -> updates CSS custom property & window.__museVoiceLevel
// directly without triggering 30Hz Preact component re-renders (zero UI flicker).
const LV = { floor: 0.12, smooth: 0 };
const clamp01 = (x) => Math.max(0, Math.min(1, x));
function setLiveLevel(val) {
  V.level = val;
  window.__museVoiceLevel = val;
  try {
    document.documentElement.style.setProperty('--voice-lvl', val.toFixed(3));
  } catch {}
}

function onLevel(raw) {
  raw = clamp01(raw);
  LV.floor = raw < LV.floor ? LV.floor * 0.7 + raw * 0.3 : LV.floor + (raw - LV.floor) * 0.004;
  const voice = clamp01((raw - LV.floor - 0.06) / Math.max(0.25, 1 - LV.floor));
  LV.smooth = LV.smooth * 0.72 + voice * 0.28;
  setLiveLevel(LV.smooth);
}

function clearTimers() {
  clearTimeout(L.fallback);
  clearTimeout(L.maxTimer);
  L.fallback = 0;
  L.maxTimer = 0;
}

function deliver(rawText, reason, serverIntent) {
  const c = cb;
  cb = null;
  clearTimers();
  const a = analyzeTurn(rawText, !!(c && c.followup));
  if (serverIntent && a.intent === 'complete_turn' && serverIntent !== 'complete_turn') {
    a.intent = serverIntent;
  }
  const outText = a.intent === 'hum_only' ? '' : (a.cleaned || (rawText || '').trim());
  V.listening = false;
  setLiveLevel(0);
  changed();
  if (c && c.onFinal) c.onFinal(outText, outText ? undefined : (reason || 'silence'), a);
}

// Generous post-speech safety net so slow mobile networks always receive final onResults.
function armFallback(ms) {
  clearTimeout(L.fallback);
  L.fallback = setTimeout(() => {
    L.fallback = 0;
    if (!cb) return;
    bridge.call('cancelListening');
    deliver(L.partial, L.partial ? undefined : 'silence');
  }, ms);
}

window.museVoice = (ev) => {
  if (typeof ev === 'string') { try { ev = JSON.parse(ev); } catch { return; } }
  if (!ev) return;
  switch (ev.type) {
    case 'partial': {
      if (!cb) return;
      const txt = (ev.text || '').trim();
      if (txt && txt !== L.partial) {
        L.partial = txt;
        cb.onPartial && cb.onPartial(txt);
      }
      break;
    }
    case 'final': {
      if (!cb) return;
      const finalTxt = (ev.text || '').trim() || L.partial;
      deliver(finalTxt, undefined, ev.intent);
      break;
    }
    case 'end': {
      if (!cb) return;
      // Give Android SpeechRecognizer plenty of time (6s) to return final results over 4G/5G/Wi-Fi.
      armFallback(6000);
      break;
    }
    case 'level':
      onLevel((ev.db + 2) / 12);
      break;
    case 'error': {
      if (!cb) return;
      const code = String(ev.error);
      if (code === 'permission') {
        const c = cb;
        cb = null;
        clearTimers();
        V.listening = false;
        setLiveLevel(0);
        changed();
        toast('Allow microphone access to use voice');
        pendingStart = c;
        if (c && c.onFinal) c.onFinal('', 'permission');
        return;
      }
      // If partial words were already recognized before SpeechRecognizer closed, deliver them!
      if (L.partial) {
        deliver(L.partial);
        return;
      }
      if (code === 'unavailable') toast('No speech recognition service found on this phone.', 4500);
      deliver('', code === '6' || code === '7' ? 'silence' : code);
      break;
    }
    case 'permission':
      if (ev.granted && pendingStart) {
        const c = pendingStart;
        pendingStart = null;
        startListening(c);
      }
      break;
    case 'tts-start':
      if (!V.speaking) { V.speaking = true; changed(); }
      break;
    case 'tts-done': {
      V.speaking = false;
      changed();
      const f = ttsDone;
      ttsDone = null;
      f && f();
      break;
    }
  }
};

export function speechReady() {
  return bridge.call('speechAvailable') !== false;
}

export function startListening(c) {
  if (V.listening) cancelListening();
  cb = c || {};
  clearTimers();
  L.partial = '';
  LV.smooth = 0;
  V.listening = true;
  setLiveLevel(0);
  changed();

  if (bridge.has('listenTurn')) {
    bridge.call('listenTurn', 'en-US', false, !!(c && c.followup));
  } else {
    bridge.call('listen', 'en-US');
  }

  const maxMs = (c && c.maxMs) || 45000;
  L.maxTimer = setTimeout(() => {
    L.maxTimer = 0;
    if (V.listening && cb) stopListening();
  }, maxMs);
}

/** User tapped Done / Send: stops listening and delivers recognized words cleanly. */
export function stopListening() {
  if (!V.listening || !cb) return;
  bridge.call('stopListening');
  armFallback(L.partial ? 1400 : 2800);
}

export function cancelListening() {
  clearTimers();
  cb = null;
  bridge.call('cancelListening');
  if (V.listening) {
    V.listening = false;
    setLiveLevel(0);
    changed();
  }
}

// Markdown -> clean plain English spoken prose for Studio English Neural TTS.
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
  if (t.length > 1400) t = t.slice(0, 1400).replace(/\s\S*$/, '') + '. More details are in the chat.';
  return t;
}

export function speak(text, done) {
  ttsDone = done || null;
  V.speaking = true;
  changed();
  bridge.call('speak', text, 'en-US');
}

export function stopSpeaking() {
  ttsDone = null;
  if (V.speaking) {
    V.speaking = false;
    changed();
  }
  bridge.call('stopSpeaking');
}
