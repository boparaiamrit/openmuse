// Small shared controls.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, pushBack } from './core.js';
import { Icon } from './icons.js';

// Select: a button showing the current choice; tapping opens a menu sheet
// with a check next to the selected option (no native <select>).
export function Select({ value, options, onChange, title, disabled }) {
  const [open, setOpen] = useState(false);
  const cur = options.find((o) => o[0] === value) || options[0];
  return html`<span class="select">
    <button class="select-btn" disabled=${disabled} onClick=${() => setOpen(true)} aria-haspopup="listbox">
      <span>${cur ? cur[1] : ''}</span><${Icon} name="down" size=${15} />
    </button>
    ${open ? html`<${Sheet} title=${title} onClose=${() => setOpen(false)} small>
      <div class="opts" role="listbox">
        ${options.map(([v, label, hint]) => html`<button role="option" aria-selected=${v === value} class=${'opt' + (v === value ? ' on' : '')}
            onClick=${() => { setOpen(false); onChange(v); }}>
          <span class="opt-text"><span class="opt-label">${label}</span>${hint ? html`<span class="opt-hint">${hint}</span>` : null}</span>
          <span class="opt-check">${v === value ? html`<${Icon} name="check" size=${18} />` : null}</span>
        </button>`)}
      </div>
    </${Sheet}>` : null}
  </span>`;
}

// A bottom sheet with a grabber, title, scrollable body and optional sticky footer.
export function Sheet({ title, onClose, children, actions, footer, tall, small, class: cls = '' }) {
  const ref = useRef();
  useEffect(() => {
    const off = pushBack(onClose);
    const el = ref.current;
    if (el) setTimeout(() => el.focus(), 30);
    return off;
  }, []);
  return html`<div class="sheet-backdrop" onClick=${onClose}>
    <div ref=${ref} tabindex="-1" role="dialog" aria-modal="true" aria-label=${title}
      class=${'sheet' + (tall ? ' tall' : '') + (small ? ' small' : '') + (cls ? ' ' + cls : '')} onClick=${(e) => e.stopPropagation()}>
      <div class="sheet-grab" aria-hidden="true"><span /></div>
      ${title ? html`<div class="sheet-head"><b>${title}</b><div class="grow" />${actions}<button class="icon-btn" onClick=${onClose} aria-label="Close"><${Icon} name="x" /></button></div>` : null}
      <div class="sheet-body">${children}</div>
      ${footer ? html`<div class="sheet-foot">${footer}</div>` : null}
    </div>
  </div>`;
}

export function Toggle({ on, onChange, label, disabled }) {
  return html`<button class=${'toggle' + (on ? ' on' : '')} role="switch" aria-checked=${!!on} aria-label=${label} disabled=${disabled}
    onClick=${() => onChange(!on)}><span /></button>`;
}

// A segmented control: [[value, label], ...]
export function Seg({ value, options, onChange, class: cls = '', label }) {
  return html`<div class=${'seg ' + cls} role="radiogroup" aria-label=${label}>
    ${options.map(([v, l, extra]) => html`<button role="radio" aria-checked=${v === value} class=${v === value ? 'on' : ''} onClick=${() => onChange(v)}>${l}${extra || null}</button>`)}
  </div>`;
}

// Done: a small round check at the end of settings rows.
export function Done({ label = 'Done' }) {
  return html`<span class="done-badge" aria-label=${label} title=${label}><${Icon} name="check" size=${15} stroke=${2.6} /></span>`;
}

export function Spinner({ size = 16 }) {
  return html`<span class="spin" style=${`width:${size}px;height:${size}px`} aria-label="Working" />`;
}
