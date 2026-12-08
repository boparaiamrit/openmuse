// Shared accessible UI primitives — bottom sheets, custom selects, switches & segmented tabs.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, pushBack } from './core.js';
import { Icon } from './icons.js';

let sheetSeq = 0;

// Select: compact trigger button opening a clean accessible option sheet (no native <select>).
export function Select({ value, options, onChange, title, disabled }) {
  const [open, setOpen] = useState(false);
  const cur = options.find((o) => o[0] === value) || options[0];
  return html`<span class="select">
    <button type="button" class="select-btn" disabled=${disabled} onClick=${() => setOpen(true)} aria-haspopup="listbox" aria-expanded=${open}>
      <span>${cur ? cur[1] : ''}</span><${Icon} name="down" size=${15} />
    </button>
    ${open ? html`<${Sheet} title=${title} onClose=${() => setOpen(false)} small>
      <div class="opts" role="listbox" aria-label=${title}>
        ${options.map(([v, label, hint]) => html`<button type="button" key=${v} role="option" aria-selected=${v === value} class=${'opt' + (v === value ? ' on' : '')}
            onClick=${() => { setOpen(false); onChange(v); }}>
          <span class="opt-text"><span class="opt-label">${label}</span>${hint ? html`<span class="opt-hint">${hint}</span>` : null}</span>
          <span class="opt-check">${v === value ? html`<${Icon} name="check" size=${17} stroke=${2.4} />` : null}</span>
        </button>`)}
      </div>
    </${Sheet}>` : null}
  </span>`;
}

// Accessible modal bottom sheet with Esc, Android Back, and press+release backdrop light-dismiss.
export function Sheet({ title, onClose, children, actions, footer, tall, small, class: cls = '' }) {
  const ref = useRef();
  const backdropDown = useRef(false);
  const [titleId] = useState(() => 'sheet-h-' + (++sheetSeq));

  useEffect(() => {
    const prev = document.activeElement;
    const off = pushBack(onClose);
    const onKey = (e) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        onClose();
      }
    };
    window.addEventListener('keydown', onKey);
    const el = ref.current;
    if (el) setTimeout(() => { if (!el.contains(document.activeElement)) el.focus(); }, 25);
    return () => {
      off();
      window.removeEventListener('keydown', onKey);
      if (prev && typeof prev.focus === 'function') {
        try { prev.focus(); } catch {}
      }
    };
  }, []);

  return html`<div class="sheet-backdrop"
      onPointerDown=${(e) => { backdropDown.current = e.target === e.currentTarget; }}
      onPointerUp=${(e) => { if (backdropDown.current && e.target === e.currentTarget) onClose(); backdropDown.current = false; }}>
    <div ref=${ref} tabindex="-1" role="dialog" aria-modal="true" aria-labelledby=${title ? titleId : undefined}
      class=${'sheet' + (tall ? ' tall' : '') + (small ? ' small' : '') + (cls ? ' ' + cls : '')}
      onClick=${(e) => e.stopPropagation()}>
      <div class="sheet-grab" aria-hidden="true"><span /></div>
      ${title ? html`<div class="sheet-head">
        <h2 id=${titleId} class="sheet-title">${title}</h2>
        <div class="grow" />
        ${actions}
        <button type="button" class="icon-btn" onClick=${onClose} aria-label="Close"><${Icon} name="x" size=${19} /></button>
      </div>` : null}
      <div class="sheet-body">${children}</div>
      ${footer ? html`<div class="sheet-foot">${footer}</div>` : null}
    </div>
  </div>`;
}

export function Toggle({ on, onChange, label, disabled }) {
  return html`<button type="button" class=${'toggle' + (on ? ' on' : '')} role="switch" aria-checked=${!!on} aria-label=${label} disabled=${disabled}
    onClick=${() => onChange(!on)}><span /></button>`;
}

export function Seg({ value, options, onChange, class: cls = '', label }) {
  return html`<div class=${'seg ' + cls} role="radiogroup" aria-label=${label}>
    ${options.map(([v, l, extra]) => html`<button type="button" key=${v} role="radio" aria-checked=${v === value} class=${v === value ? 'on' : ''} onClick=${() => onChange(v)}>${l}${extra || null}</button>`)}
  </div>`;
}

export function Done({ label = 'Ready' }) {
  return html`<span class="done-badge" aria-label=${label} title=${label}><${Icon} name="check" size=${14} stroke=${2.6} /><span>${label}</span></span>`;
}

export function Spinner({ size = 16 }) {
  return html`<span class="spin" style=${`width:${size}px;height:${size}px`} aria-label="Working" />`;
}
