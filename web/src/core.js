// Shared plumbing: the Android bridge (or a mock of it), agent events,
// app-wide state, the back button and small helpers.
import { h } from 'preact';
import { useEffect, useState } from 'preact/hooks';
import htm from 'htm';
import { installMock } from './mock.js';

export const html = htm.bind(h);

const params = new URLSearchParams(location.search);
// The floating chat bubble loads the same UI with ?mini=1.
export const MINI = params.has('mini');
export const PARAMS = params;

// ---- Android bridge (window.MuseBridge, injected by the app) ----
// In a desktop browser there is none: a mock simulates the whole contract.
if (!window.MuseBridge) installMock(params);
export const MOCK = !!window.__museMock;

const B = () => window.MuseBridge;
export const bridge = {
  call(name, ...args) {
    try {
      const b = B();
      return b && typeof b[name] === 'function' ? b[name](...args) : undefined;
    } catch (e) {
      console.warn('bridge.' + name, e);
      return undefined;
    }
  },
  has: (name) => !!(B() && typeof B()[name] === 'function'),
  json(name, ...args) {
    const s = bridge.call(name, ...args);
    if (!s) return null;
    try { return JSON.parse(s); } catch { return null; }
  },
  openExternal(url) {
    if (!/^(https?:|mailto:)/i.test(url || '')) return; // the app ignores anything else too
    if (bridge.has('openExternal')) bridge.call('openExternal', url);
    else window.open(url, '_blank', 'noopener');
  },
  copy(text) {
    if (bridge.has('copyText')) return bridge.call('copyText', text);
    try { navigator.clipboard.writeText(text); } catch {}
  },
};

// ---- agent events: window.museEvent(ev) from Java ----
const eventHandlers = new Set();
export function onMuse(f) {
  eventHandlers.add(f);
  return () => eventHandlers.delete(f);
}
window.museEvent = (ev) => {
  if (typeof ev === 'string') { try { ev = JSON.parse(ev); } catch { return; } }
  if (!ev || !ev.type) return;
  if (ev.type === 'settings') loadSettings();
  if (ev.type === 'models') setStore({ models: { ...ev, at: Date.now() } });
  if (ev.type === 'neural-tts') setStore({ neuralTts: { ...ev, at: Date.now() } });
  if (ev.type === 'local-gpu') setStore({ localGpu: { ...ev, at: Date.now() } });
  eventHandlers.forEach((f) => { try { f(ev); } catch (e) { console.warn(e); } });
};

// ---- tiny store ----
const listeners = new Set();
export const store = {
  tab: localStorage.getItem('muse.tab') || 'chat',
  toast: null,
  settings: {},
  models: null, // last `models` event
  neuralTts: null, // last `neural-tts` download/select event
  localGpu: null, // last `local-gpu` download/benchmark event
};
let raf = 0;
export function setStore(patch) {
  Object.assign(store, patch);
  if ('tab' in patch) localStorage.setItem('muse.tab', store.tab);
  if (raf) return;
  raf = requestAnimationFrame(() => { raf = 0; listeners.forEach((f) => f()); });
}
export function useStore() {
  const [, force] = useState(0);
  useEffect(() => {
    const f = () => force((n) => n + 1);
    listeners.add(f);
    return () => listeners.delete(f);
  }, []);
  return store;
}

export function loadSettings() {
  const s = bridge.json('getSettings') || {};
  setStore({ settings: s });
  return s;
}
export function saveSettings(patch) {
  bridge.call('setSettings', JSON.stringify(patch));
  setStore({ settings: { ...store.settings, ...patch } });
}

let toastTimer;
export function toast(msg, ms = 2600) {
  clearTimeout(toastTimer);
  setStore({ toast: msg });
  toastTimer = setTimeout(() => setStore({ toast: null }), ms);
}

// Re-render when the user comes back from an Android settings screen.
export function useResumeRefresh(every = 4000) {
  const [, force] = useState(0);
  useEffect(() => {
    const f = () => force((n) => n + 1);
    const later = () => setTimeout(f, 300);
    const v = () => { if (!document.hidden) later(); };
    document.addEventListener('visibilitychange', v);
    window.addEventListener('muse-resume', later);
    window.addEventListener('focus', f);
    const t = every ? setInterval(f, every) : 0;
    return () => {
      document.removeEventListener('visibilitychange', v);
      window.removeEventListener('muse-resume', later);
      window.removeEventListener('focus', f);
      clearInterval(t);
    };
  }, []);
  return () => setTimeout(() => force((n) => n + 1), 400);
}

// ---- keyboard / IME state (hides the bottom tab bar so typing has room) ----
let nativeIme = false;
let baseHeight = window.innerHeight || 0;
function syncKeyboard() {
  const vv = window.visualViewport;
  const h = vv ? vv.height : window.innerHeight;
  if (!nativeIme && h > baseHeight) baseHeight = h;
  const focused = document.activeElement && /^(INPUT|TEXTAREA)$/.test(document.activeElement.tagName) && !document.activeElement.readOnly;
  const shrunk = baseHeight > 0 && baseHeight - h > 110;
  const shortFocused = !!focused && h < 560;
  document.documentElement.classList.toggle('kb-open', !!(nativeIme || shrunk || shortFocused));
}
window.__museIme = (open) => { nativeIme = !!open; syncKeyboard(); };
window.addEventListener('focusin', () => setTimeout(syncKeyboard, 40));
window.addEventListener('focusout', () => setTimeout(syncKeyboard, 80));
window.addEventListener('resize', syncKeyboard);
if (window.visualViewport) window.visualViewport.addEventListener('resize', syncKeyboard);

// ---- back button: the app asks us first; return true if we handled it ----
const backStack = [];
export function pushBack(f) {
  backStack.push(f);
  return () => {
    const i = backStack.lastIndexOf(f);
    if (i >= 0) backStack.splice(i, 1);
  };
}
window.museBack = () => {
  const f = backStack.pop();
  if (f) { f(); return true; }
  return false;
};

// ---- helpers ----
export function relTime(ms) {
  if (!ms) return '';
  if (ms < 1e12) ms *= 1000; // seconds
  const d = (Date.now() - ms) / 1000;
  if (d < 60) return 'just now';
  if (d < 3600) return Math.floor(d / 60) + 'm ago';
  if (d < 86400) return Math.floor(d / 3600) + 'h ago';
  if (d < 86400 * 7) return Math.floor(d / 86400) + 'd ago';
  return new Date(ms).toLocaleDateString([], { day: 'numeric', month: 'short' });
}
export function money(usd) {
  const v = +usd || 0;
  if (v === 0) return '$0';
  if (v < 0.01) return '<$0.01';
  if (v < 10) return '$' + v.toFixed(2);
  return '$' + v.toFixed(0);
}
export function tokens(n) {
  n = +n || 0;
  return n >= 1e6 ? (n / 1e6).toFixed(1) + 'M' : n >= 1000 ? (n / 1000).toFixed(1) + 'k' : String(n);
}
export const MODEL_NAMES = { spark: 'Muse Spark', wonder: 'Muse Wonder', auto: 'Auto' };
