// "Things I can do": the template library as a tab. Search, groups,
// recents, and a small form for templates with blanks. Tapping a template
// sends it in Chat.
import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { html, bridge, pushBack } from './core.js';
import { Icon } from './icons.js';
import { CATS, FIELDS, TEMPLATES, fill, byId } from './templates.js';
import { runTemplate, editInComposer } from './chat.js';
import { Sheet } from './ui.js';

const RECENT_KEY = 'muse.tplRecent';
const VALUES_KEY = 'muse.tplValues';

// a colour per group, for the icon tiles (all from the night palette)
const TINT = {
  whatsapp: '#4ade80', music: '#ff5ca8', catchup: '#ffb547', time: '#7cb4ff', screen: '#a48bff', device: '#9a93c0',
  routines: '#ff9a5c', travel: '#5ee0d0', shopping: '#ff8a7a', social: '#7cb4ff', files: '#ffd36b',
  writing: '#c9a7ff', health: '#ff6b8a',
};
const tint = (cat) => `--c:${TINT[cat] || '#a48bff'}`;

function load(key, dflt) {
  try { return JSON.parse(localStorage.getItem(key)) || dflt; } catch { return dflt; }
}
export function recentTemplates() {
  return load(RECENT_KEY, []).map(byId).filter(Boolean);
}
function remember(t, values) {
  const r = [t.id, ...load(RECENT_KEY, []).filter((x) => x !== t.id)].slice(0, 8);
  localStorage.setItem(RECENT_KEY, JSON.stringify(r));
  if (values) localStorage.setItem(VALUES_KEY, JSON.stringify({ ...load(VALUES_KEY, {}), ...values }));
}

export function LibraryView() {
  const [q, setQ] = useState('');
  const [cat, setCat] = useState('all');
  const [open, setOpen] = useState(null); // template being filled in
  const phone = bridge.call('phoneControlOn') !== false;
  const recents = recentTemplates();

  const list = useMemo(() => {
    const s = q.trim().toLowerCase();
    if (s) return TEMPLATES.filter((t) => (t.title + ' ' + t.prompt + ' ' + t.cat).toLowerCase().includes(s));
    if (cat === 'recent') return recentTemplates();
    if (cat === 'all') return TEMPLATES;
    return TEMPLATES.filter((t) => t.cat === cat);
  }, [q, cat]);

  const pick = (t) => {
    if (t.fields.length) { setOpen(t); return; }
    remember(t);
    runTemplate(t.prompt, t.title);
  };

  const grouped = !q.trim() && cat === 'all';
  const cats = [...(recents.length ? [['recent', 'Clock', 'Recent']] : []), ['all', 'LayoutGrid', 'All'], ...CATS];
  return html`<div class="view library">
    <header class="page-head">
      <h2>Things I can do</h2><span class="count">${TEMPLATES.length}</span>
    </header>
    <div class="lib-search">
      <${Icon} name="search" size=${18} />
      <input type="search" placeholder="Search: WhatsApp, music, alarm…" value=${q} onInput=${(e) => setQ(e.target.value)} aria-label="Search things I can do" />
      ${q ? html`<button class="icon-btn" aria-label="Clear search" onClick=${() => setQ('')}><${Icon} name="x" size=${17} /></button>` : null}
    </div>
    ${!q.trim() ? html`<div class="lib-cats" role="tablist" aria-label="Groups">${cats.map(([id, e, label]) =>
      html`<button role="tab" aria-selected=${cat === id} class=${'chip' + (cat === id ? ' on' : '')} onClick=${() => setCat(id)}><${Icon} name=${e} size=${15} />${label}</button>`)}</div>` : null}
    <div class="scroll lib-list">
      ${!phone && list.some((t) => t.needs === 'p') ? html`<div class="lib-note"><${Icon} name="hand" size=${15} /> Most of these use phone control. Turn it on in Setup.</div>` : null}
      ${!list.length ? html`<div class="muted pad">Nothing matches. Try another word, or just ask in your own words in Chat.</div>` : null}
      ${grouped ? CATS.map(([id, e, label]) => html`<section class="lib-group" key=${id}>
          <h3 class="lib-gh" style=${tint(id)}><${Icon} name=${e} size=${16} /> ${label}</h3>
          <div class="lib-grid">${TEMPLATES.filter((t) => t.cat === id).map((t) => html`<${Card} key=${t.id} t=${t} onPick=${pick} />`)}</div>
        </section>`)
        : html`<div class="lib-grid">${list.map((t) => html`<${Card} key=${t.id} t=${t} onPick=${pick} />`)}</div>`}
    </div>
    ${open ? html`<${TemplateForm} t=${open} onClose=${() => setOpen(null)}
      onRun=${(text, values) => { remember(open, values); setOpen(null); runTemplate(text, open.title); }}
      onEdit=${(text, values) => { remember(open, values); setOpen(null); editInComposer(text); }} />` : null}
  </div>`;
}

function Card({ t, onPick }) {
  return html`<button class="tpl" style=${tint(t.cat)} onClick=${() => onPick(t)}>
    <span class="tpl-e"><${Icon} name=${t.icon} size=${19} /></span>
    <span class="tpl-t">${t.title}</span>
    ${t.fields.length ? html`<span class="tpl-more" aria-label="asks a detail first"><${Icon} name="edit" size=${12} /></span>` : null}
  </button>`;
}

function TemplateForm({ t, onClose, onRun, onEdit }) {
  const saved = load(VALUES_KEY, {});
  const [values, setValues] = useState(() => Object.fromEntries(t.fields.map((f) => [f, saved[f] || ''])));
  const first = useRef();
  useEffect(() => { setTimeout(() => first.current && first.current.focus(), 120); }, []);
  const ready = t.fields.every((f) => (values[f] || '').trim());
  const text = fill(t.prompt, values);
  const set = (f, v) => setValues((o) => ({ ...o, [f]: v }));
  const submit = (e) => {
    if (e) e.preventDefault();
    if (ready) onRun(text, values);
  };
  return html`<${Sheet} title=${t.title} onClose=${onClose} class="tpl-form"
      footer=${html`<div class="row gap">
        <button type="button" class="btn" onClick=${() => onEdit(text, values)}><${Icon} name="edit" size=${15} /> Edit first</button>
        <div class="grow" />
        <button type="button" class="btn primary" disabled=${!ready} onClick=${() => onRun(text, values)}><${Icon} name="send" size=${15} /> Ask OpenMuse</button>
      </div>`}>
    <form class="col gap" onSubmit=${submit}>
      ${t.fields.map((f, i) => {
        const [label, ph] = FIELDS[f] || [f, ''];
        const long = f === 'notes' || f === 'message' || f === 'details';
        return html`<label class="fld"><span>${label}</span>
          ${long ? html`<textarea ref=${i === 0 ? first : null} rows="2" placeholder=${ph} value=${values[f]} onInput=${(e) => set(f, e.target.value)} />`
            : html`<input ref=${i === 0 ? first : null} placeholder=${ph} value=${values[f]} onInput=${(e) => set(f, e.target.value)}
                onKeyDown=${(e) => {
                  if (e.key === 'Enter') {
                    e.preventDefault();
                    if (e.isComposing || e.keyCode === 229) return;
                    if (ready) onRun(text, values);
                  }
                }} />`}
        </label>`;
      })}
      <div class="tpl-preview">${text}</div>
    </form>
  </${Sheet}>`;
}
