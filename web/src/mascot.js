// Mo, OpenMuse's mascot: a code-driven animated SVG (or a Rive file when one
// is bundled — see docs/mascot.md).
//
//   <Mascot state="idle|listening|thinking|acting|speaking|asking|happy|error"
//           level={0..100} size={px} tap={counter} glow={bool} />
//
// CSS (mascot.css) does the state poses and loops; JS only adds blinks,
// idle glances, the "happy → idle" hand-back and the mic level.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html } from './core.js';

export const STATES = ['idle', 'listening', 'thinking', 'acting', 'speaking', 'asking', 'happy', 'error'];
const HAPPY_MS = 1900;

// Map the agent/voice situation to one mascot state.
export function moodFor({ listening, speaking, busy, phase, flash }) {
  if (listening) return 'listening';
  if (speaking) return 'speaking';
  if (busy) return phase === 'acting' ? 'acting' : phase === 'asking' ? 'asking' : 'thinking';
  if (flash === 'happy' || flash === 'error') return flash;
  return 'idle';
}

// ---------------------------------------------------------------- Rive slot
// When web/assets/mascot.riv was present at build time, fetch it and the
// lazily loaded runtime (mascot-rive.js + rive.wasm, all local). Otherwise
// nothing is fetched and the SVG is used.
const R = { status: 'svg', buffer: null, subs: new Set() };
function riveChanged() { R.subs.forEach((f) => f()); }
if (typeof __HAS_RIV__ !== 'undefined' && __HAS_RIV__ && !matchMedia('(prefers-reduced-motion: reduce)').matches) {
  R.status = 'loading';
  fetch('./mascot.riv')
    .then((r) => (r.ok ? r.arrayBuffer() : Promise.reject(new Error('no mascot.riv'))))
    .then((buf) => new Promise((res, rej) => {
      R.buffer = buf;
      if (window.MoRive) return res();
      const s = document.createElement('script');
      s.src = './mascot-rive.js';
      s.onload = () => (window.MoRive ? res() : rej(new Error('runtime missing')));
      s.onerror = rej;
      document.head.appendChild(s);
    }))
    .then(() => { R.status = 'rive'; riveChanged(); })
    .catch((e) => { console.info('Mo: using SVG (' + e.message + ')'); R.status = 'svg'; riveChanged(); });
}

let uidN = 0;

export function Mascot({ state = 'idle', level = 0, size = 120, tap = 0, glow = true, class: cls = '', onClick, label, hold = false }) {
  const [, force] = useState(0);
  useEffect(() => {
    const f = () => force((n) => n + 1);
    R.subs.add(f);
    return () => R.subs.delete(f);
  }, []);
  const shown = useShown(state, hold);
  if (R.status === 'rive') {
    return html`<${RiveMo} state=${shown} level=${level} size=${size} tap=${tap} glow=${glow} cls=${cls} onClick=${onClick} label=${label} />`;
  }
  return html`<${SvgMo} state=${shown} level=${level} size=${size} glow=${glow} cls=${cls} onClick=${onClick} label=${label} />`;
}

// "happy" plays once and then hands back to idle
function useShown(state, hold) {
  const [shown, setShown] = useState(state);
  useEffect(() => {
    setShown(state);
    if (state !== 'happy' || hold) return;
    const t = setTimeout(() => setShown('idle'), HAPPY_MS);
    return () => clearTimeout(t);
  }, [state]);
  return shown;
}

const reduced = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

function SvgMo({ state, level, size, glow, cls, onClick, label }) {
  const root = useRef();
  const ids = useRef(null);
  if (!ids.current) { const n = ++uidN; ids.current = { g: 'mo-g' + n, hl: 'mo-hl' + n, a: 'mo-a' + n, e: 'mo-e' + n, s: 'mo-s' + n, c: 'mo-c' + n }; }
  const id = ids.current;

  // blinks and idle glances: class/attribute flips on the root, no re-render
  useEffect(() => {
    if (reduced()) return;
    let t1 = 0, t2 = 0, alive = true;
    const blink = () => {
      const el = root.current;
      if (!alive || !el) return;
      if (!/s-(happy|error)/.test(el.className.baseVal || el.className)) {
        el.classList.add('blink');
        setTimeout(() => el && el.classList.remove('blink'), 140);
        if (Math.random() < 0.18) setTimeout(() => { el.classList.add('blink'); setTimeout(() => el.classList.remove('blink'), 120); }, 300);
      }
      t1 = setTimeout(blink, 2200 + Math.random() * 3800);
    };
    const glance = () => {
      const el = root.current;
      if (!alive || !el) return;
      const r = Math.random();
      const [gx, gy] = r < 0.45 ? [1.5, 0.5] : r < 0.65 ? [-2, 0.5] : r < 0.85 ? [3, -1] : [0.5, 2];
      el.style.setProperty('--gx', gx);
      el.style.setProperty('--gy', gy);
      t2 = setTimeout(glance, 1800 + Math.random() * 3000);
    };
    t1 = setTimeout(blink, 1200 + Math.random() * 2000);
    t2 = setTimeout(glance, 2500);
    return () => { alive = false; clearTimeout(t1); clearTimeout(t2); };
  }, []);

  const lvl = Math.max(0, Math.min(1, (+level || 0) / 100));
  const star = 'M0 -10 C1.3 -3.2 3.2 -1.3 10 0 C3.2 1.3 1.3 3.2 0 10 C-1.3 3.2 -3.2 1.3 -10 0 C-3.2 -1.3 -1.3 -3.2 0 -10Z';
  const body = 'M62 30 C83.5 30 98 46 98 66.5 C98 87 83.5 100 63.5 100 C52 100 41 103.5 31.5 103.5 C25.5 103.5 23.5 99.5 24.2 93.5 C25 86.5 26 78.5 26 66.5 C26 46 40.5 30 62 30 Z';
  const Tag = onClick ? 'button' : 'div';
  return html`<${Tag} class=${'mo s-' + state + (glow ? ' glow' : '') + (cls ? ' ' + cls : '')} style=${`--size:${size}px;--lvl:${lvl.toFixed(3)}`}
      onClick=${onClick} aria-label=${label || 'Mo, your OpenMuse helper'} role=${onClick ? undefined : 'img'} type=${onClick ? 'button' : undefined}>
    ${glow ? html`<span class="mo-aura" aria-hidden="true" />` : null}
    <svg ref=${root} class=${'mo-svg s-' + state} viewBox="0 0 120 120" width=${size} height=${size} aria-hidden="true">
      <defs>
        <linearGradient id=${id.g} x1="0.12" y1="0.08" x2="0.9" y2="0.95">
          <stop offset="0" stop-color="#8fa6ff" />
          <stop offset="0.28" stop-color="#7c5cff" />
          <stop offset="0.62" stop-color="#ff5ca8" />
          <stop offset="1" stop-color="#ffb547" />
        </linearGradient>
        <linearGradient id=${id.a} x1="0.1" y1="0.1" x2="0.9" y2="0.95">
          <stop offset="0" stop-color="#ffc36b" />
          <stop offset="0.55" stop-color="#ffa24d" />
          <stop offset="1" stop-color="#ff7aa8" />
        </linearGradient>
        <linearGradient id=${id.e} x1="0.2" y1="0.1" x2="0.8" y2="1">
          <stop offset="0" stop-color="#d9607a" />
          <stop offset="1" stop-color="#a8405a" />
        </linearGradient>
        <radialGradient id=${id.hl} cx="0.36" cy="0.26" r="0.5">
          <stop offset="0" stop-color="#ffffff" stop-opacity="0.38" />
          <stop offset="1" stop-color="#ffffff" stop-opacity="0" />
        </radialGradient>
        <clipPath id=${id.c}><path d=${body} /></clipPath>
        <linearGradient id=${id.s} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stop-color="#c7b5ff" />
          <stop offset="0.55" stop-color="#ff9ccd" />
          <stop offset="1" stop-color="#ffc06b" />
        </linearGradient>
      </defs>

      <g class="mo-float">
        <g class="mo-waves" fill="none" stroke="#b9a8ff" stroke-linecap="round">
          <path class="w1 l" d="M17 54 Q11 66.5 17 79" stroke-width="2.6" />
          <path class="w2 l" d="M9 48 Q1 66.5 9 85" stroke-width="2.2" />
          <path class="w1 r" d="M105 54 Q111 66.5 105 79" stroke-width="2.6" />
          <path class="w2 r" d="M113 48 Q121 66.5 113 85" stroke-width="2.2" />
        </g>
        <g class="mo-talk" fill="none" stroke="#b9a8ff" stroke-linecap="round">
          <path class="t1" d="M104 60 Q108 67 104 74" stroke-width="2.6" />
          <path class="t2" d="M110 55 Q116 67 110 79" stroke-width="2.2" />
        </g>
        <ellipse class="mo-orbit" cx="60" cy="31" rx="36" ry="7.5" fill="none" stroke="#c9bcff" stroke-width="1.4" />

        <g class="mo-body">
          <path d=${body} fill=${`url(#${id.g})`} />
          <path class="mo-tint amber" d=${body} fill=${`url(#${id.a})`} />
          <path class="mo-tint err" d=${body} fill=${`url(#${id.e})`} />
          <ellipse cx="52" cy="46" rx="32" ry="24" fill=${`url(#${id.hl})`} clip-path=${`url(#${id.c})`} />

          <g class="mo-eyes">
            <g class="mo-eye l">
              <ellipse cx="49" cy="63.5" rx="8.6" ry="10.4" fill="#fff" />
              <g class="mo-pupil"><ellipse cx="50.2" cy="64.3" rx="4.1" ry="5.5" fill="#241a3d" /><circle cx="51.6" cy="61.9" r="1.2" fill="#fff" opacity=".9" /></g>
            </g>
            <g class="mo-eye r">
              <ellipse cx="73.5" cy="61.5" rx="9.4" ry="11.3" fill="#fff" />
              <g class="mo-pupil"><ellipse cx="74.8" cy="62.3" rx="4.4" ry="5.9" fill="#241a3d" /><circle cx="76.3" cy="59.7" r="1.3" fill="#fff" opacity=".9" /></g>
            </g>
            <g class="mo-lids">
              <path d="M39.4 63.5 A9.6 11.4 0 0 1 58.6 63.5 Z" fill="#c95169" />
              <path d="M63.1 61.5 A10.4 12.3 0 0 1 83.9 61.5 Z" fill="#c95169" />
            </g>
          </g>
          <g class="mo-happy" fill="none" stroke="#241a3d" stroke-width="3.2" stroke-linecap="round">
            <path d="M42 66 Q49 56.5 56 66" />
            <path d="M66.5 64 Q73.5 54.5 80.5 64" />
          </g>
          <ellipse class="mo-mouth" cx="62" cy="82.5" rx="4.6" ry="4" fill="#3b1838" />
        </g>

        <g class="mo-spark-wrap">
          <g class="mo-spark"><path d=${star} transform="translate(60 15) scale(.78)" fill=${`url(#${id.s})`} /></g>
          <text class="mo-q" x="60" y="22" text-anchor="middle" font-size="22" font-weight="800" fill="#ffc35c">?</text>
        </g>

        <g class="mo-burst" fill="#d9ccff">
          <g transform="translate(100 34) scale(.42)"><path class="b1" d=${star} /></g>
          <g transform="translate(18 40) scale(.32)"><path class="b2" d=${star} /></g>
          <g transform="translate(106 92) scale(.3)"><path class="b3" d=${star} /></g>
          <g transform="translate(14 96) scale(.36)"><path class="b4" d=${star} /></g>
        </g>

        <g class="mo-pointer">
          <circle class="halo" cx="101" cy="95" r="9" fill="#ff8fc8" opacity=".28" />
          <circle class="ring" cx="101" cy="95" r="7" fill="none" stroke="#ffd4ec" stroke-width="2" />
          <circle class="dot" cx="101" cy="95" r="4.6" fill="#fff4fb" />
        </g>
      </g>
    </svg>
  </${Tag}>`;
}

// ---------------------------------------------------------------- Rive renderer
const RIVE_STATE = { idle: 0, listening: 1, thinking: 2, acting: 3, speaking: 4, asking: 5, happy: 6, error: 7 };

function RiveMo({ state, level, size, tap, glow, cls, onClick, label }) {
  const canvas = useRef();
  const inst = useRef(null);
  useEffect(() => {
    inst.current = window.MoRive.create(canvas.current, R.buffer.slice(0), () => {
      if (!inst.current) return;
      inst.current.set('State', RIVE_STATE[state] || 0);
      inst.current.set('Level', +level || 0);
    }, () => { R.status = 'svg'; riveChanged(); });
    return () => { inst.current && inst.current.destroy(); inst.current = null; };
  }, []);
  useEffect(() => {
    if (!inst.current) return;
    inst.current.set('State', RIVE_STATE[state] || 0);
    if (state === 'acting') inst.current.fire('Tap');
  }, [state]);
  useEffect(() => { inst.current && inst.current.set('Level', +level || 0); }, [level]);
  useEffect(() => { if (tap && inst.current) inst.current.fire('Tap'); }, [tap]);
  const Tag = onClick ? 'button' : 'div';
  return html`<${Tag} class=${'mo rive s-' + state + (glow ? ' glow' : '') + (cls ? ' ' + cls : '')} style=${`--size:${size}px`} onClick=${onClick}
      aria-label=${label || 'Mo, your OpenMuse helper'} role=${onClick ? undefined : 'img'} type=${onClick ? 'button' : undefined}>
    ${glow ? html`<span class="mo-aura" aria-hidden="true" />` : null}
    <canvas ref=${canvas} width=${size * 2} height=${size * 2} style=${`width:${size}px;height:${size}px`} />
  </${Tag}>`;
}
