// Muse Core — OpenMuse's kinetic optical AI core (code-driven SVG, or a Rive
// file when web/assets/mascot.riv is bundled — see docs/mascot.md).
//
//   <Mascot state="idle|listening|thinking|acting|speaking|asking|happy|error"
//           level={0..100} size={px} tap={counter} glow={bool} />
//
// Designed as a machined obsidian & solar-amber optical instrument: zero
// purple cartoon blobs, crisp state choreography, natural blinks & micro-glances.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html } from './core.js';
import { gpuShaderAvailable, mountGlCore } from './mascot-gl.js';

export const STATES = ['idle', 'listening', 'thinking', 'acting', 'speaking', 'asking', 'happy', 'error'];
const HAPPY_MS = 1900;

export function moodFor({ listening, speaking, busy, phase, flash }) {
  if (listening) return 'listening';
  if (speaking) return 'speaking';
  if (busy) return phase === 'acting' ? 'acting' : phase === 'asking' ? 'asking' : 'thinking';
  if (flash === 'happy' || flash === 'error') return flash;
  return 'idle';
}

// ---------------------------------------------------------------- Rive slot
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
    .catch((e) => { console.info('Muse Core: using SVG (' + e.message + ')'); R.status = 'svg'; riveChanged(); });
}

let uidN = 0;

export function Mascot({ state = 'idle', level = 0, size = 120, tap = 0, glow = true, class: cls = '', onClick, label, hold = false }) {
  const [, force] = useState(0);
  const [gpuFallback, setGpuFallback] = useState(false);
  useEffect(() => {
    const f = () => force((n) => n + 1);
    R.subs.add(f);
    return () => R.subs.delete(f);
  }, []);
  const shown = useShown(state, hold);
  if (R.status === 'rive') {
    return html`<${RiveMo} state=${shown} level=${level} size=${size} tap=${tap} glow=${glow} cls=${cls} onClick=${onClick} label=${label} />`;
  }
  const useGpu = !gpuFallback && !reduced() && localStorage.getItem('muse.gpuShader') !== '0' && gpuShaderAvailable();
  if (useGpu) {
    return html`<${GlCore} state=${shown} level=${level} size=${size} tap=${tap} glow=${glow} cls=${cls} onClick=${onClick} label=${label} onFail=${() => setGpuFallback(true)} />`;
  }
  return html`<${SvgCore} state=${shown} level=${level} size=${size} glow=${glow} cls=${cls} onClick=${onClick} label=${label} />`;
}

function GlCore({ state, level, size, tap, glow, cls, onClick, label, onFail }) {
  const canvasRef = useRef();
  const handle = useRef(null);
  useEffect(() => {
    const h = mountGlCore(canvasRef.current, { state, level, size, glow });
    if (!h) {
      onFail && onFail();
      return;
    }
    handle.current = h;
    return () => {
      h.destroy();
      handle.current = null;
    };
  }, []);
  useEffect(() => {
    handle.current && handle.current.update({ state, level, size, glow });
  }, [state, level, size, glow]);
  useEffect(() => {
    if (tap && handle.current) handle.current.pulseTap();
  }, [tap]);
  const Tag = onClick ? 'button' : 'div';
  return html`<${Tag} class=${'mo gl s-' + state + (glow ? ' glow' : '') + (cls ? ' ' + cls : '')} style=${`--size:${size}px`}
      onClick=${onClick} aria-label=${label || 'OpenMuse AI core'} role=${onClick ? undefined : 'img'} type=${onClick ? 'button' : undefined}>
    <canvas ref=${canvasRef} class="mo-gl-canvas" style=${`width:${size}px;height:${size}px`} aria-hidden="true" />
  </${Tag}>`;
}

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

function SvgCore({ state, level, size, glow, cls, onClick, label }) {
  const root = useRef();
  const ids = useRef(null);
  if (!ids.current) {
    const n = ++uidN;
    ids.current = {
      shell: 'mc-sh' + n,
      rim: 'mc-rm' + n,
      lens: 'mc-ln' + n,
      glass: 'mc-gl' + n,
      ring: 'mc-rg' + n,
    };
  }
  const id = ids.current;

  useEffect(() => {
    if (reduced()) return;
    let t1 = 0, t2 = 0, alive = true;
    const blink = () => {
      const el = root.current;
      if (!alive || !el) return;
      if (!/s-(happy|error)/.test(el.className.baseVal || el.className)) {
        el.classList.add('blink');
        setTimeout(() => el && el.classList.remove('blink'), 130);
        if (Math.random() < 0.16) setTimeout(() => { el && el.classList.add('blink'); setTimeout(() => el && el.classList.remove('blink'), 110); }, 280);
      }
      t1 = setTimeout(blink, 2400 + Math.random() * 3600);
    };
    const glance = () => {
      const el = root.current;
      if (!alive || !el) return;
      const r = Math.random();
      const [gx, gy] = r < 0.45 ? [0, 0] : r < 0.65 ? [-2.2, 0.4] : r < 0.85 ? [2.4, -0.8] : [0.4, 1.6];
      el.style.setProperty('--gx', gx);
      el.style.setProperty('--gy', gy);
      t2 = setTimeout(glance, 2000 + Math.random() * 2800);
    };
    t1 = setTimeout(blink, 1400 + Math.random() * 1800);
    t2 = setTimeout(glance, 2400);
    return () => { alive = false; clearTimeout(t1); clearTimeout(t2); };
  }, []);

  const lvl = Math.max(0, Math.min(1, (+level || 0) / 100));
  const Tag = onClick ? 'button' : 'div';
  return html`<${Tag} class=${'mo s-' + state + (glow ? ' glow' : '') + (cls ? ' ' + cls : '')} style=${`--size:${size}px;--lvl:${lvl.toFixed(3)}`}
      onClick=${onClick} aria-label=${label || 'OpenMuse AI core'} role=${onClick ? undefined : 'img'} type=${onClick ? 'button' : undefined}>
    ${glow ? html`<span class="mo-aura" aria-hidden="true" />` : null}
    <svg ref=${root} class=${'mo-svg s-' + state} viewBox="0 0 120 120" width=${size} height=${size} aria-hidden="true">
      <defs>
        <linearGradient id=${id.shell} x1="0.15" y1="0.05" x2="0.85" y2="0.95">
          <stop offset="0" stop-color="#232834" />
          <stop offset="0.45" stop-color="#141720" />
          <stop offset="1" stop-color="#0A0C10" />
        </linearGradient>
        <linearGradient id=${id.rim} x1="0.2" y1="0" x2="0.8" y2="1">
          <stop offset="0" stop-color="#FFFFFF" stop-opacity="0.28" />
          <stop offset="0.45" stop-color="#FFFFFF" stop-opacity="0.06" />
          <stop offset="1" stop-color="#F59E0B" stop-opacity="0.24" />
        </linearGradient>
        <radialGradient id=${id.lens} cx="0.5" cy="0.44" r="0.54">
          <stop offset="0" stop-color="#151924" />
          <stop offset="0.72" stop-color="#0B0D12" />
          <stop offset="1" stop-color="#06070A" />
        </radialGradient>
        <linearGradient id=${id.glass} x1="0.3" y1="0.05" x2="0.65" y2="0.6">
          <stop offset="0" stop-color="#FFFFFF" stop-opacity="0.16" />
          <stop offset="1" stop-color="#FFFFFF" stop-opacity="0" />
        </linearGradient>
        <linearGradient id=${id.ring} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stop-color="#FDE68A" />
          <stop offset="0.5" stop-color="#F59E0B" />
          <stop offset="1" stop-color="#D97706" />
        </linearGradient>
      </defs>

      <g class="mo-float">
        <!-- Acoustic pulse rings when listening -->
        <circle class="mo-pulse p1" cx="60" cy="60" r="47" fill="none" stroke="currentColor" stroke-width="1.5" />
        <circle class="mo-pulse p2" cx="60" cy="60" r="53" fill="none" stroke="currentColor" stroke-width="1.1" />

        <!-- Precision outer machined titanium bezel -->
        <g class="mo-chassis">
          <circle cx="60" cy="60" r="43" fill=${`url(#${id.shell})`} stroke=${`url(#${id.rim})`} stroke-width="1.5" />
          <!-- Cardinal hardware ticks -->
          <path d="M60 19.5v3M60 97.5v3M19.5 60h3M97.5 60h3" stroke="#525B6C" stroke-width="1.4" stroke-linecap="round" opacity="0.65" />

          <!-- Kinetic telemetry arc ring -->
          <circle class="mo-dial" cx="60" cy="60" r="36.5" fill="none" stroke=${`url(#${id.ring})`} stroke-width="2" stroke-linecap="round" stroke-dasharray="38 18 10 18 52 18" />

          <!-- Recessed dark optical glass dome -->
          <circle cx="60" cy="60" r="32.5" fill=${`url(#${id.lens})`} stroke="rgba(255,255,255,0.07)" stroke-width="1" />
          <ellipse cx="56" cy="43" rx="21" ry="11" fill=${`url(#${id.glass})`} transform="rotate(-10 56 43)" />

          <!-- Expressive optical visor LEDs -->
          <g class="mo-visor">
            <g class="mo-eyes">
              <rect class="mo-eye l" x="44" y="51.5" width="8.5" height="15" rx="4.25" />
              <rect class="mo-eye r" x="67.5" y="51.5" width="8.5" height="15" rx="4.25" />
            </g>
            <!-- Happy chevron visor eyes -->
            <g class="mo-happy" fill="none" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round">
              <path d="M43 61.5 L48.5 55.5 L54 61.5" />
              <path d="M66 61.5 L71.5 55.5 L77 61.5" />
            </g>
            <!-- Error alert x/dimmed bars -->
            <g class="mo-err-eyes" fill="none" stroke-width="2.8" stroke-linecap="round">
              <path d="M44 57 L52.5 61 M67.5 61 L76 57" />
            </g>
            <!-- Speaking 3-bar harmonic equalizer -->
            <g class="mo-eq">
              <rect class="b1" x="53.5" y="72" width="3" height="6" rx="1.5" />
              <rect class="b2" x="58.5" y="70" width="3" height="10" rx="1.5" />
              <rect class="b3" x="63.5" y="72" width="3" height="6" rx="1.5" />
            </g>
          </g>
        </g>

        <!-- Orbiting reasoning satellite (thinking) -->
        <g class="mo-sat">
          <circle cx="60" cy="14" r="3.6" fill="#FDE68A" />
          <circle cx="60" cy="14" r="6.5" fill="#F59E0B" opacity="0.28" />
        </g>

        <!-- Question badge (asking) -->
        <g class="mo-ask-badge">
          <circle cx="92" cy="28" r="11" fill="#171A22" stroke="#F59E0B" stroke-width="1.6" />
          <text x="92" y="32.5" text-anchor="middle" font-size="13.5" font-weight="750" fill="#FBBF24">?</text>
        </g>

        <!-- Precision touch reticle (acting on phone) -->
        <g class="mo-pointer">
          <circle class="halo" cx="95" cy="93" r="10" fill="#F59E0B" opacity="0.24" />
          <circle class="ring" cx="95" cy="93" r="7.2" fill="none" stroke="#FDE68A" stroke-width="1.8" />
          <circle class="dot" cx="95" cy="93" r="3.6" fill="#FBBF24" />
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
      aria-label=${label || 'OpenMuse AI core'} role=${onClick ? undefined : 'img'} type=${onClick ? 'button' : undefined}>
    ${glow ? html`<span class="mo-aura" aria-hidden="true" />` : null}
    <canvas ref=${canvas} width=${size * 2} height=${size * 2} style=${`width:${size}px;height:${size}px`} />
  </${Tag}>`;
}
