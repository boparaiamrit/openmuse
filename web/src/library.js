// Workflows: 108 ready-to-run phone automations across 13 domains, each with
// a bespoke duotone glass-squircle badge and custom domain emblem.
import { useEffect, useMemo, useRef, useState } from 'preact/hooks';
import { html, bridge, setStore } from './core.js';
import { Icon } from './icons.js';
import { CatEmblem, WorkflowTile, domainVars } from './workflow-icons.js';
import { CATS, FIELDS, TEMPLATES, fill, byId } from './templates.js';
import { runTemplate, editInComposer } from './chat.js';
import { Sheet } from './ui.js';

const RECENT_KEY = 'muse.tplRecent';
const VALUES_KEY = 'muse.tplValues';

const CAT_LABEL = Object.fromEntries(CATS.map(([id, , label]) => [id, label]));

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
  const [open, setOpen] = useState(null);
  const phone = bridge.call('phoneControlOn') !== false;
  const recents = recentTemplates();
  const tabsRef = useRef();

  const list = useMemo(() => {
    const s = q.trim().toLowerCase();
    if (s) return TEMPLATES.filter((t) => (t.title + ' ' + t.prompt + ' ' + (CAT_LABEL[t.cat] || t.cat)).toLowerCase().includes(s));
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
  const cats = [...(recents.length ? [['recent', 'Recent']] : []), ['all', 'All'], ...CATS.map(([id, , label]) => [id, label])];

  const onTabKey = (e) => {
    if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
    e.preventDefault();
    const idx = cats.findIndex(([id]) => id === cat);
    const next = cats[(idx + (e.key === 'ArrowRight' ? 1 : -1) + cats.length) % cats.length][0];
    setCat(next);
    setTimeout(() => {
      const btn = tabsRef.current && tabsRef.current.querySelector('[aria-selected="true"]');
      if (btn) { btn.focus(); btn.scrollIntoView({ block: 'nearest', inline: 'center', behavior: 'smooth' }); }
    }, 10);
  };

  return html`<div class="view library">
    <header class="page-head">
      <div>
        <h1>Workflows</h1>
        <p class="page-sub">One-tap tasks across your apps, settings, and messages</p>
      </div>
      <span class="count">${TEMPLATES.length}</span>
    </header>

    <div class="lib-search">
      <${Icon} name="search" size=${17} />
      <label for="wf-search" class="sr-only">Search workflows</label>
      <input id="wf-search" type="search" placeholder="Search WhatsApp, music, alarms, travel…" value=${q} onInput=${(e) => setQ(e.target.value)} />
      ${q ? html`<button type="button" class="icon-btn" aria-label="Clear search" onClick=${() => setQ('')}><${Icon} name="x" size=${16} /></button>` : null}
    </div>

    ${!q.trim() ? html`<div class="lib-cats" ref=${tabsRef} role="tablist" aria-label="Workflow categories" onKeyDown=${onTabKey}>
      ${cats.map(([id, label]) => html`<button type="button" key=${id} role="tab" tabindex=${cat === id ? 0 : -1} aria-selected=${cat === id}
          class=${'chip' + (cat === id ? ' on' : '')} style=${domainVars(id)} onClick=${() => setCat(id)}>
        <span class="chip-ico"><${CatEmblem} cat=${id} size=${16} /></span>
        <span>${label}</span>
      </button>`)}
    </div>` : null}

    <div class="scroll lib-list">
      ${!phone && list.some((t) => t.needs === 'p') ? html`<div class="lib-note">
        <${Icon} name="hand" size=${16} />
        <span class="grow">Enable <b>Phone control</b> so OpenMuse can tap and read apps for you.</span>
        <button type="button" class="btn small" onClick=${() => { localStorage.setItem('muse.setupFocus', 'phone'); setStore({ tab: 'setup' }); }}>Enable</button>
      </div>` : null}

      ${!list.length ? html`<div class="lib-empty">
        <p class="muted">No workflows match "${q.trim()}".</p>
        <button type="button" class="btn small primary" onClick=${() => editInComposer(q.trim())}>Ask in Chat instead</button>
      </div>` : null}

      ${grouped
        ? CATS.map(([id, , label]) => {
            const items = TEMPLATES.filter((t) => t.cat === id);
            return html`<section class="lib-group" key=${id} style=${domainVars(id)}>
              <div class="lib-gh">
                <span class="lib-gh-badge"><${CatEmblem} cat=${id} size=${18} /></span>
                <h2>${label}</h2>
                <span class="lib-gh-count">${items.length}</span>
              </div>
              <div class="lib-grid">${items.map((t) => html`<${Card} key=${t.id} t=${t} onPick=${pick} />`)}</div>
            </section>`;
          })
        : html`<div class="lib-grid">${list.map((t) => html`<${Card} key=${t.id} t=${t} showCat=${!!q.trim() || cat === 'recent'} onPick=${pick} />`)}</div>`}
    </div>

    ${open ? html`<${TemplateForm} t=${open} onClose=${() => setOpen(null)}
      onRun=${(text, values) => { remember(open, values); setOpen(null); runTemplate(text, open.title); }}
      onEdit=${(text, values) => { remember(open, values); setOpen(null); editInComposer(text); }} />` : null}
  </div>`;
}

function Card({ t, showCat, onPick }) {
  const hasFields = t.fields.length > 0;
  return html`<button type="button" class="tpl" style=${domainVars(t.cat)} onClick=${() => onPick(t)}>
    <div class="tpl-top">
      <${WorkflowTile} cat=${t.cat} icon=${t.icon} size=${38} />
      <span class="tpl-act" aria-hidden="true">
        <${Icon} name=${hasFields ? 'edit' : 'arrowUpRight'} size=${13} />
      </span>
    </div>
    <span class="tpl-t">${t.title}</span>
    ${showCat ? html`<span class="tpl-cat">${CAT_LABEL[t.cat] || t.cat}</span>` : null}
  </button>`;
}

function TemplateForm({ t, onClose, onRun, onEdit }) {
  const saved = load(VALUES_KEY, {});
  const [values, setValues] = useState(() => Object.fromEntries(t.fields.map((f) => [f, saved[f] || ''])));
  const first = useRef();
  useEffect(() => { setTimeout(() => first.current && first.current.focus(), 100); }, []);
  const ready = t.fields.every((f) => (values[f] || '').trim());
  const text = fill(t.prompt, values);
  const set = (f, v) => setValues((o) => ({ ...o, [f]: v }));
  const submit = (e) => {
    if (e) e.preventDefault();
    if (ready) onRun(text, values);
  };
  return html`<${Sheet} title=${t.title} onClose=${onClose} class="tpl-form"
      footer=${html`<div class="row gap justify-end">
        <button type="button" class="btn ghost" onClick=${() => onEdit(text, values)}><${Icon} name="edit" size=${15} /> Edit in Chat</button>
        <button type="button" class="btn primary" disabled=${!ready} onClick=${() => onRun(text, values)}><${Icon} name="arrowUp" size=${16} stroke=${2.4} /> Run workflow</button>
      </div>`}>
    <div class="tpl-sheet-cat" style=${domainVars(t.cat)}>
      <${WorkflowTile} cat=${t.cat} icon=${t.icon} size=${34} />
      <span>${CAT_LABEL[t.cat] || 'Workflow'}</span>
    </div>
    <form class="col gap" onSubmit=${submit}>
      ${t.fields.map((f, i) => {
        const [label, ph] = FIELDS[f] || [f, ''];
        const long = f === 'notes' || f === 'message' || f === 'details';
        const fid = 'tpl-f-' + f;
        return html`<div class="fld" key=${f}>
          <label for=${fid}>${label}</label>
          ${long
            ? html`<textarea id=${fid} ref=${i === 0 ? first : null} rows="2" placeholder=${ph} value=${values[f]} onInput=${(e) => set(f, e.target.value)} />`
            : html`<input id=${fid} ref=${i === 0 ? first : null} placeholder=${ph} value=${values[f]} onInput=${(e) => set(f, e.target.value)}
                onKeyDown=${(e) => {
                  if (e.key === 'Enter') {
                    e.preventDefault();
                    if (e.isComposing || e.keyCode === 229) return;
                    if (ready) onRun(text, values);
                  }
                }} />`}
        </div>`;
      })}
      <div class="tpl-preview-wrap">
        <span class="tpl-preview-lbl">Prompt preview</span>
        <div class="tpl-preview">${text}</div>
      </div>
    </form>
  </${Sheet}>`;
}
