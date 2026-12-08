// Chat: one live conversation with OpenMuse, inline first-run readiness setup,
// featured workflow bento cards, tool step timeline, and hands-free voice mode.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, bridge, onMuse, store, setStore, useStore, toast, pushBack, relTime, money, tokens, loadSettings, saveSettings, useResumeRefresh, MINI, MODEL_NAMES } from './core.js';
import { Icon } from './icons.js';
import { BrandMark, CatEmblem, WorkflowTile, domainVars } from './workflow-icons.js';
import { Markdown } from './md.js';
import { Mascot, moodFor } from './mascot.js';
import { Seg, Sheet, Spinner } from './ui.js';
import { toolIcon, toolSummary, stepLabel } from './tools.js';
import { TEMPLATES, byId } from './templates.js';
import { V, onVoice, startListening, stopListening, cancelListening, speak, stopSpeaking, speakable, setVoicePref, speechReady } from './voice.js';
import { stopReply, endReply } from './turntaking.js';

const FRESH_AFTER = 30 * 60 * 1000;
const SUGS = ['cu-notifs', 'wa-waiting', 'mu-liked', 'sc-what'];
const PREVIEW_CATS = ['whatsapp', 'music', 'time', 'travel', 'routines'];

// ---------------------------------------------------------------- state
export const C = {
  id: '', title: '', items: [], busy: false, phase: 'idle', model: '', step: 0,
  usage: null, flash: '', other: '', taps: 0, convosRev: 0, speakNextDone: false,
};
const subs = new Set();
let raf = 0;
export function changed() {
  if (raf) return;
  raf = requestAnimationFrame(() => { raf = 0; subs.forEach((f) => f()); });
}
export function useChat() {
  const [, force] = useState(0);
  useEffect(() => {
    const f = () => force((n) => n + 1);
    subs.add(f);
    const off = onVoice(f);
    return () => { subs.delete(f); off(); };
  }, []);
  return C;
}

let flashTimer = 0;
function flash(kind, ms) {
  clearTimeout(flashTimer);
  C.flash = kind;
  flashTimer = setTimeout(() => { C.flash = ''; changed(); }, ms);
}

function load(id) {
  const conv = id ? bridge.json('getConversation', id) : null;
  if (!conv || !conv.id) return false;
  Object.assign(C, {
    id: conv.id, title: conv.title || '', items: Array.isArray(conv.items) ? conv.items : [],
    busy: !!conv.busy, phase: conv.busy ? conv.phase || (C.phase === 'idle' ? 'thinking' : C.phase) : 'idle', step: conv.step || 0,
    model: conv.model || '', usage: conv.id === C.id ? C.usage : null, flash: '',
  });
  if (C.other === C.id) C.other = '';
  changed();
  return true;
}

export function openConversation(id) {
  if (!load(id)) toast('That conversation is no longer available');
}

export function newChat() {
  if (V.listening) cancelListening();
  Object.assign(C, { id: '', title: '', items: [], busy: false, phase: 'idle', model: '', step: 0, usage: null, flash: '' });
  if (bridge.call('busy')) C.other = bridge.call('activeConversation') || '';
  changed();
}

export function initChat() {
  const pending = localStorage.getItem('muse.openConv');
  if (pending) { localStorage.removeItem('muse.openConv'); if (load(pending)) return; }
  const id = bridge.call('activeConversation') || '';
  if (!id) return;
  const conv = bridge.json('getConversation', id);
  if (!conv || !conv.id) return;
  let updated = conv.updated;
  if (!updated) {
    const meta = (bridge.json('listConversations') || []).find((x) => x.id === id);
    updated = meta && meta.updated;
  }
  if (updated && updated < 1e12) updated *= 1000;
  if (conv.busy || !updated || Date.now() - updated < FRESH_AFTER) load(id);
}

function resync() {
  if (C.id) load(C.id);
  else if (bridge.call('busy')) load(bridge.call('activeConversation'));
}
window.addEventListener('muse-resume', () => {
  const pending = localStorage.getItem('muse.openConv');
  if (pending) { localStorage.removeItem('muse.openConv'); load(pending); setStore({ tab: 'chat' }); return; }
  resync();
});

export function sendText(text, opts = {}) {
  text = (text || '').trim();
  if (!text) return false;
  if (C.busy) { toast('OpenMuse is working — stop it first or wait.'); return false; }
  const cleanItems = C.items.filter((i) => i && !i.local);
  C.speakNextDone = !!opts.voiceTurn;
  const r = String(bridge.call('send', C.id, text, JSON.stringify(opts)) || '');
  if (r.startsWith('{')) {
    let e = {};
    try { e = JSON.parse(r); } catch {}
    const msg = e.error || e.message || 'Couldn\'t start.';
    const code = e.code || (/key/i.test(msg) ? 'no_key' : /busy|already/i.test(msg) ? 'busy' : '');
    if (code === 'busy' || code === 'empty') { toast(code === 'busy' ? 'OpenMuse is working — stop it first or wait.' : msg); return false; }
    C.items = [...cleanItems, { k: 'user', text, ts: Date.now(), local: true }, { k: 'error', text, msg, text_err: msg, code, local: true }].map((x) =>
      x.text_err ? { k: 'error', text: x.text_err, code: x.code, local: true } : x);
    flash('error', 4000);
    changed();
    return false;
  }
  if (r && r !== C.id) { C.id = r; C.other = C.other === r ? '' : C.other; }
  if (!C.title) C.title = (opts.title || text).slice(0, 60);
  // Optimistic item placed at cleanItems.length; server's `item` event overwrites exact index cleanly.
  C.items = [...cleanItems, { k: 'user', text, ts: Date.now() }];
  Object.assign(C, { busy: true, phase: 'thinking', step: 0, usage: { input: 0, output: 0, cost: 0 }, flash: '' });
  changed();
  return true;
}

export function stopTask() {
  bridge.call('stop');
  if (V.listening) cancelListening();
  stopSpeaking();
}

let composerSet = null;
export function runTemplate(text, title) {
  setStore({ tab: 'chat' });
  if (C.busy) { editInComposer(text); toast('OpenMuse is busy — placed in message box'); return; }
  if (C.items.length && !C.busy) newChat();
  sendText(text, title ? { title } : {});
}
export function editInComposer(text) {
  setStore({ tab: 'chat' });
  if (composerSet) composerSet(text);
  else localStorage.setItem('muse.draft', text);
}

function lastUserText() {
  for (let i = C.items.length - 1; i >= 0; i--) if (C.items[i] && C.items[i].k === 'user') return C.items[i].text;
  return '';
}

// ---------------------------------------------------------------- live events
onMuse((ev) => {
  const mine = ev.convId && ev.convId === C.id;
  switch (ev.type) {
    case 'state': {
      if (!mine) {
        if (ev.busy && !C.busy && (!C.id || !C.items.length)) { load(ev.convId); C.phase = ev.phase; C.busy = true; changed(); return; }
        if (ev.busy) C.other = ev.convId;
        else if (C.other === ev.convId) C.other = '';
        changed();
        return;
      }
      Object.assign(C, { busy: !!ev.busy, phase: ev.phase || 'idle', model: ev.model || C.model, step: ev.step || 0 });
      if (ev.phase === 'error') flash('error', 5000);
      changed();
      return;
    }
    case 'item': {
      if (!mine) { if (!C.id && !C.items.length && ev.convId) load(ev.convId); return; }
      const next = C.items.filter((i) => !i || !i.local);
      next[ev.index] = ev.item;
      for (let i = 0; i < next.length; i++) if (!next[i]) next[i] = { k: 'note', text: '' };
      C.items = next;
      if (ev.item && ev.item.k === 'tool') C.taps++;
      if (ev.item && ev.item.k === 'error') flash('error', 5000);
      changed();
      return;
    }
    case 'update':
      if (!mine || !C.items[ev.index]) return;
      C.items = C.items.slice();
      C.items[ev.index] = { ...C.items[ev.index], ...ev.patch };
      changed();
      return;
    case 'delta': {
      if (!mine) return;
      C.items = C.items.slice();
      const it = C.items[ev.index];
      C.items[ev.index] = it ? { ...it, text: (it.text || '') + ev.text } : { k: 'text', text: ev.text };
      changed();
      return;
    }
    case 'usage':
      if (!mine) return;
      C.usage = { input: ev.input || 0, output: ev.output || 0, cost: ev.cost || 0 };
      changed();
      return;
    case 'done': {
      if (!mine) { if (C.other === ev.convId) { C.other = ''; changed(); } return; }
      const shouldSpeakDirect = C.speakNextDone && !VM.on;
      C.speakNextDone = false;
      C.busy = false;
      C.phase = 'idle';
      load(C.id);
      if (ev.ok) flash('happy', 2400);
      else if (ev.text && !/^stopped/i.test(ev.text)) flash('error', 5000);
      if (MINI && document.hidden) bridge.call('setBadge', 'done');
      if (VM.on) vmOnDone(ev);
      else if (shouldSpeakDirect && ev.ok && ev.text && V.speakReplies) speak(speakable(ev.text));
      changed();
      return;
    }
    case 'convos':
      C.convosRev++;
      changed();
      return;
  }
});

// ---------------------------------------------------------------- voice mode
const VM = { on: false, phase: 'idle', heard: '', reply: '', empties: 0, followup: false };

function vmStart() {
  if (!speechReady()) { toast('Speech recognition isn\'t available on this phone'); return; }
  bridge.call('audioFocus', true);
  stopSpeaking();
  Object.assign(VM, { on: true, empties: 0, reply: '', heard: '', followup: false });
  if (C.busy) { VM.phase = 'thinking'; changed(); return; }
  vmListen();
}

function vmListen() {
  if (!VM.on) return;
  VM.phase = 'listening';
  VM.heard = '';
  changed();
  startListening({
    followup: VM.followup,
    maxMs: 40000,
    onPartial: (t) => { VM.heard = t; changed(); },
    onFinal: (t, _reason, analysis) => {
      if (!VM.on) return;
      const intent = analysis && analysis.intent;
      if (intent === 'stop_now') {
        stopTask();
        VM.followup = false;
        VM.heard = stopReply();
        VM.phase = 'paused';
        changed();
        return;
      }
      if (intent === 'end_conversation') {
        toast(endReply());
        vmStop();
        return;
      }
      if (intent === 'hum_only') {
        return vmListen();
      }
      t = (t || '').trim();
      if (!t) {
        VM.empties++;
        if (VM.empties >= 2) { VM.phase = 'paused'; changed(); return; }
        return vmListen();
      }
      VM.empties = 0;
      VM.followup = false;
      VM.heard = t;
      VM.phase = 'thinking';
      changed();
      if (!sendText(t, { assistant: true })) { VM.phase = 'paused'; changed(); }
    },
  });
}

function vmOnDone(ev) {
  if (!VM.on) return;
  const reply = ev.text || '';
  VM.reply = reply;
  if (!ev.ok || !reply || !V.speakReplies) {
    VM.phase = 'paused';
    if (ev.ok && !V.speakReplies) { VM.followup = true; vmListen(); }
    changed();
    return;
  }
  VM.phase = 'speaking';
  changed();
  speak(
    speakable(reply),
    () => { if (VM.on && VM.phase === 'speaking') { VM.followup = true; vmListen(); } }
  );
}

function vmStop() {
  bridge.call('audioFocus', false);
  VM.on = false;
  VM.phase = 'idle';
  cancelListening();
  stopSpeaking();
  changed();
}

// ---------------------------------------------------------------- views
function phaseLine() {
  if (C.phase === 'asking') return 'Waiting for confirmation on screen';
  if (C.phase === 'acting') {
    const t = [...C.items].reverse().find((i) => i && i.k === 'tool');
    return t && t.status === 'running' ? stepLabel(t) : 'Operating your phone…';
  }
  const live = C.items[C.items.length - 1];
  if (live && live.k === 'text' && live.text) return 'Writing response…';
  return 'Thinking…';
}

export function mood() {
  return moodFor({ listening: V.listening, speaking: V.speaking, busy: C.busy, phase: C.phase, flash: C.flash });
}

function StatusIcon({ s }) {
  if (s === 'running') return html`<${Spinner} size=${15} />`;
  if (s === 'ok') return html`<span class="st ok"><${Icon} name="check" size=${13} stroke=${2.6} /></span>`;
  if (s === 'denied') return html`<span class="st-chip denied">skipped</span>`;
  return html`<span class="st err"><${Icon} name="x" size=${13} stroke=${2.6} /></span>`;
}

function ToolCard({ it }) {
  const [open, setOpen] = useState(false);
  const status = it.status || 'running';
  const canOpen = !!(it.result && status !== 'running');
  return html`<div class=${'tool ' + status}>
    <button type="button" class="tool-head" onClick=${() => canOpen && setOpen(!open)} aria-expanded=${canOpen ? open : undefined}>
      <span class="tool-ico"><${Icon} name=${toolIcon(it.name)} size=${15} /></span>
      <span class="tool-sum">${toolSummary(it)}</span>
      <${StatusIcon} s=${status} />
    </button>
    ${open ? html`<div class="tool-result">${String(it.result).slice(0, 600)}</div>` : null}
  </div>`;
}

function Steps({ g }) {
  const [open, setOpen] = useState(false);
  const tools = g.items.filter((i) => i.k === 'tool');
  const bad = tools.filter((t) => t.status === 'error' || t.status === 'denied').length;
  if (g.live || tools.length < 2) {
    return html`<div class="steps-flat">${g.items.map((it, n) => it.k === 'tool' ? html`<${ToolCard} key=${n} it=${it} />` : html`<div key=${n} class="note">${it.text}</div>`)}</div>`;
  }
  return html`<div class=${'steps' + (open ? ' open' : '')}>
    <button type="button" class="steps-head" onClick=${() => setOpen(!open)} aria-expanded=${open}>
      <span class="steps-ico"><${Icon} name="phone" size=${15} /></span>
      <span class="steps-title">Phone actions <span class="muted">· ${tools.length} steps</span>${bad ? html` <span class="steps-bad">· ${bad} skipped</span>` : null}</span>
      <${Icon} name=${open ? 'up' : 'down'} size=${16} class="muted" />
    </button>
    ${open ? html`<div class="steps-body">${g.items.map((it, n) => it.k === 'tool' ? html`<${ToolCard} key=${n} it=${it} />` : html`<div key=${n} class="note">${it.text}</div>`)}</div>` : null}
  </div>`;
}

const ERR_ACTIONS = {
  no_key: ['Add API key', 'key'], auth: ['Check API key', 'key'], quota: ['Check API key', 'key'], not_found: ['Check models', 'key'],
  budget: ['Raise cap', 'budget'], rate_limit: ['Retry', 'retry'], network: ['Retry', 'retry'], server: ['Retry', 'retry'],
  bad_request: ['Retry', 'retry'], loop: ['Try again', 'retry'], interrupted: ['Retry', 'retry'], steps: ['Keep going', 'continue'],
};
function goSetup(section) {
  if (MINI) { localStorage.setItem('muse.setupFocus', section || ''); bridge.call('openApp'); return; }
  localStorage.setItem('muse.setupFocus', section || '');
  setStore({ tab: 'setup' });
}

function ErrorCard({ it, last }) {
  const act = ERR_ACTIONS[it.code];
  const run = () => {
    if (!act) return;
    if (act[1] === 'key' || act[1] === 'budget') goSetup(act[1] === 'key' ? 'api' : 'budget');
    else if (act[1] === 'retry') sendText(lastUserText());
    else if (act[1] === 'continue') sendText('Please continue where you left off.');
  };
  return html`<div class="error-card" role="alert">
    <span class="err-ico"><${Icon} name="alert" size=${17} /></span>
    <div class="grow">${it.text || 'Something went wrong.'}</div>
    ${act && (last || act[1] === 'key') && !C.busy ? html`<button type="button" class="btn small" onClick=${run}>${act[0]}</button>` : null}
  </div>`;
}

function rows(items) {
  let lastUser = -1;
  items.forEach((it, i) => { if (it && it.k === 'user') lastUser = i; });
  const out = [];
  let g = null;
  items.forEach((it, i) => {
    if (!it) return;
    if (it.k === 'tool' || (it.k === 'note' && g)) {
      if (!g) { g = { k: 'steps', items: [], start: i }; out.push(g); }
      g.items.push(it);
      return;
    }
    g = null;
    out.push({ k: 'item', it, i });
  });
  for (const r of out) if (r.k === 'steps') r.live = C.busy && r.start > lastUser;
  for (let j = out.length - 1; j >= 0; j--) {
    const r = out[j];
    if (r.k !== 'steps') continue;
    const tail = [];
    while (r.items.length && r.items[r.items.length - 1].k === 'note') tail.unshift(r.items.pop());
    if (tail.length) out.splice(j + 1, 0, ...tail.map((it, n) => ({ k: 'item', it, i: r.start + r.items.length + n })));
  }
  return out;
}

function Transcript() {
  const list = rows(C.items);
  const lastErr = C.items.map((x) => x && x.k).lastIndexOf('error');
  return html`${list.map((r) => {
    if (r.k === 'steps') return html`<${Steps} key=${'s' + r.start} g=${r} />`;
    const { it, i } = r;
    switch (it.k) {
      case 'user': return html`<div class="msg user" key=${i}><div class="bubble">${it.text}</div></div>`;
      case 'text': return it.text ? html`<div class="msg asst" key=${i}><${Markdown} text=${it.text} /></div>` : null;
      case 'note': return it.text ? html`<div class="note" key=${i}>${it.text}</div>` : null;
      case 'error': return html`<${ErrorCard} key=${i} it=${it} last=${i === lastErr} />`;
      default: return null;
    }
  })}`;
}

// Inline zero-friction readiness card right on Home when API key or Phone Control is missing.
function QuickSetupCard({ needKey, needPhone }) {
  const [key, setKey] = useState('');
  const refresh = useResumeRefresh(3000);
  const saveKey = (e) => {
    e.preventDefault();
    const k = key.trim();
    if (!k) return;
    const r = bridge.call('setApiKey', k);
    if (r === 'ok') {
      setKey('');
      loadSettings();
      toast('Meta API key saved & verified');
    } else {
      toast(r || 'Invalid API key format', 3500);
    }
  };
  return html`<div class="onboard-card">
    <div class="onboard-head">
      <span class="onboard-dot" />
      <span>Finish setup to control your phone</span>
      <button type="button" class="onboard-more" onClick=${() => goSetup(needKey ? 'api' : 'phone')}>All settings</button>
    </div>
    ${needKey ? (MINI
      ? html`<div class="onboard-row">
          <span class="onboard-step">1</span>
          <div class="grow"><div class="onboard-title">Add your Meta API key</div><div class="onboard-sub">Connects Muse Spark & Muse Wonder</div></div>
          <button type="button" class="btn small primary" onClick=${() => goSetup('api')}>Add key</button>
        </div>`
      : html`<form class="onboard-key" onSubmit=${saveKey}>
          <div class="onboard-row compact">
            <span class="onboard-step">1</span>
            <div class="grow"><div class="onboard-title">Connect Meta Model API</div><div class="onboard-sub">Paste your key for Muse Spark & Muse Wonder (stored in Android Keystore)</div></div>
          </div>
          <div class="onboard-key-in">
            <label for="home-api-key" class="sr-only">Meta API key</label>
            <input id="home-api-key" type="password" value=${key} onInput=${(e) => setKey(e.target.value)} placeholder="Paste Meta API key…" autocomplete="off" autocapitalize="off" spellcheck="false" />
            <button type="submit" class="btn small primary" disabled=${!key.trim()}>Save key</button>
          </div>
        </form>`) : null}
    ${needPhone ? html`<div class="onboard-row">
      <span class="onboard-step">${needKey ? '2' : '1'}</span>
      <div class="grow"><div class="onboard-title">Enable Phone Control</div><div class="onboard-sub">Lets OpenMuse read screens, tap, type & open apps</div></div>
      <button type="button" class="btn small" onClick=${() => { if (MINI) goSetup('phone'); else { bridge.call('openAccessibilitySettings'); refresh(); } }}>Enable</button>
    </div>` : null}
  </div>`;
}

function Empty() {
  const s = store.settings || {};
  const needKey = s.hasKey === false;
  const needPhone = bridge.call('phoneControlOn') === false;
  const crowded = needKey || needPhone;
  const both = needKey && needPhone;
  const coreSize = MINI ? (crowded ? 66 : 86) : both ? 82 : crowded ? 94 : 114;

  return html`<div class=${'empty' + (crowded ? ' crowded' : '') + (both ? ' both' : '')}>
    <${Mascot} state=${mood()} level=${V.level * 100} size=${coreSize} />
    <div class="hero-kicker"><${BrandMark} size=${13} /><span>Muse Spark · Muse Wonder</span></div>
    <h1 class="greet">${MINI ? 'What should I handle?' : 'Your phone, operated by voice & intent.'}</h1>
    ${crowded ? html`<${QuickSetupCard} needKey=${needKey} needPhone=${needPhone} />` : null}

    <div class="sugs">
      ${SUGS.map(byId).filter(Boolean).map((t) => html`<button type="button" key=${t.id} class="sug" style=${domainVars(t.cat)} onClick=${() => runTemplate(t.prompt, t.title)}>
        <${WorkflowTile} cat=${t.cat} icon=${t.icon} size=${32} />
        <span class="sug-t">${t.title}</span>
      </button>`)}
    </div>

    ${MINI ? null : html`<button type="button" class="wf-strip" onClick=${() => setStore({ tab: 'library' })}>
      <span class="wf-strip-emblems" aria-hidden="true">
        ${PREVIEW_CATS.map((c) => html`<span key=${c} class="wf-mini-em" style=${domainVars(c)}><${CatEmblem} cat=${c} size=${13} /></span>`)}
      </span>
      <span class="wf-strip-lbl">Explore all <b>${TEMPLATES.length}</b> workflows</span>
      <${Icon} name="arrowRight" size=${15} />
    </button>`}
  </div>`;
}

function RunBar() {
  return html`<div class="runbar" role="status" aria-live="polite">
    <${Mascot} state=${mood()} size=${42} tap=${C.taps} glow=${false} />
    <div class="run-text">
      <div class="run-line">${phaseLine()}</div>
      <div class="run-sub">${MODEL_NAMES[C.model] || 'Muse'}${C.step ? ' · step ' + C.step : ''}${C.usage && C.usage.cost ? ' · ' + money(C.usage.cost) : ''}</div>
    </div>
    <button type="button" class="btn stop" onClick=${stopTask}><${Icon} name="stop" size=${13} stroke=${2.8} /> Stop</button>
  </div>`;
}

function VoicePanel() {
  useEffect(() => pushBack(vmStop), []);
  const tap = () => {
    if (VM.phase === 'speaking') { stopSpeaking(); vmListen(); }
    else if (VM.phase === 'listening') stopListening();
    else if (VM.phase === 'paused' || VM.phase === 'idle') { VM.empties = 0; vmListen(); }
  };
  if (VM.phase === 'thinking' && !C.busy && !V.speaking) VM.phase = 'paused';
  const label = C.busy ? phaseLine() : {
    listening: 'Listening… tap core when finished',
    thinking: 'Thinking…',
    speaking: 'Speaking · tap core to interrupt',
    paused: 'Paused · tap core to speak',
  }[VM.phase] || 'Tap core to speak';
  const text = VM.phase === 'speaking' ? speakable(VM.reply).slice(0, 200) : VM.heard;
  return html`<div class="voice-panel">
    <${Mascot} state=${mood()} level=${V.level * 100} size=${MINI ? 66 : 80} tap=${C.taps} onClick=${C.busy ? undefined : tap} label="Speak to OpenMuse" />
    <div class="vp-label">${label}</div>
    ${text ? html`<div class="vp-text">${text}</div>` : null}
    <div class="vp-row">
      <button type="button" class="icon-btn" aria-label=${V.speakReplies ? 'Mute spoken replies' : 'Speak replies aloud'} onClick=${() => setVoicePref('speakReplies', !V.speakReplies)}>
        <${Icon} name=${V.speakReplies ? 'volume' : 'mute'} size=${18} />
      </button>
      ${C.busy ? html`<button type="button" class="btn stop" onClick=${stopTask}><${Icon} name="stop" size=${13} stroke=${2.8} /> Stop</button>` : null}
      <button type="button" class="btn small" onClick=${vmStop}><${Icon} name="keyboard" size=${15} /> Type instead</button>
    </div>
  </div>`;
}

function Composer() {
  const [text, setText] = useState(localStorage.getItem('muse.draft') || '');
  const [liveSpeech, setLiveSpeech] = useState('');
  const forceSendRef = useRef(false);
  const ta = useRef();
  useEffect(() => {
    composerSet = (t) => {
      localStorage.setItem('muse.draft', t || '');
      setText(t || '');
      setTimeout(() => { const el = ta.current; if (el) { el.focus(); el.setSelectionRange((t || '').length, (t || '').length); } }, 60);
    };
    return () => { composerSet = null; };
  }, []);
  useEffect(() => {
    if (V.listening) return;
    const el = ta.current;
    if (!el) return;
    el.style.height = 'auto';
    const cap = Math.max(88, Math.min(164, Math.round((window.visualViewport ? window.visualViewport.height : window.innerHeight) * 0.30)));
    const h = Math.min(el.scrollHeight, cap);
    el.style.height = h + 'px';
    el.style.overflowY = el.scrollHeight > cap ? 'auto' : 'hidden';
    localStorage.setItem('muse.draft', text);
  }, [text, V.listening]);

  const startVoiceInput = () => {
    if (!speechReady()) { toast('Speech recognition isn\'t available on this phone'); return; }
    stopSpeaking();
    const base = text.trim();
    const autoSendOnFinish = !base;
    forceSendRef.current = false;
    setLiveSpeech('');
    startListening({
      maxMs: 45000,
      onPartial: (t) => setLiveSpeech(t || ''),
      onFinal: (t, errReason) => {
        const spoken = (t || '').trim();
        const shouldSend = forceSendRef.current || autoSendOnFinish;
        forceSendRef.current = false;
        setLiveSpeech('');
        if (!spoken) {
          if (errReason === 'silence') toast('Didn\'t catch any speech — tap mic and speak clearly');
          return;
        }
        const combined = base ? (base + ' ' + spoken) : spoken;
        if (shouldSend) {
          if (sendText(combined, { voiceTurn: true })) {
            setText('');
            localStorage.setItem('muse.draft', '');
          } else {
            setText(combined);
          }
        } else {
          setText(combined);
        }
      },
    });
  };

  const finishAndSendVoice = () => {
    forceSendRef.current = true;
    stopListening();
  };

  const cancelVoiceInput = () => {
    forceSendRef.current = false;
    setLiveSpeech('');
    cancelListening();
  };

  const submit = (e) => {
    if (e) e.preventDefault();
    if (V.listening) { finishAndSendVoice(); return; }
    const t = text.trim();
    if (!t) return;
    if (sendText(t)) {
      localStorage.setItem('muse.draft', '');
      setText('');
    }
  };
  const onKey = (e) => {
    if (e.key === 'Enter' && !e.shiftKey && (e.ctrlKey || e.metaKey || !('ontouchstart' in window))) {
      e.preventDefault();
      if (e.isComposing || e.keyCode === 229) return;
      submit();
    }
  };

  if (V.listening) {
    return html`<div class="composer">
      <div class="comp-box rec-bar" role="status" aria-live="polite">
        <span class="rec-dot" aria-hidden="true" />
        <div class="rec-live">${liveSpeech || 'Listening… speak freely'}</div>
        <button type="button" class="icon-btn rec-cancel" onClick=${cancelVoiceInput} aria-label="Cancel recording">
          <${Icon} name="x" size=${18} />
        </button>
        <button type="button" class="send" onClick=${finishAndSendVoice} aria-label="Send spoken message">
          <${Icon} name="arrowUp" size=${19} stroke=${2.5} />
        </button>
      </div>
    </div>`;
  }

  const has = !!text.trim();
  return html`<form class="composer" onSubmit=${submit}>
    <div class="comp-box">
      <label for="chat-msg" class="sr-only">Message OpenMuse</label>
      <textarea id="chat-msg" ref=${ta} name="message" rows="1" placeholder="Ask OpenMuse to do anything…" value=${text}
        onInput=${(e) => setText(e.target.value)} onKeyDown=${onKey} autocapitalize="sentences" enterkeyhint="send" />
      ${V.speaking
        ? html`<button type="button" class="icon-btn vm-btn" aria-label="Stop speaking" onClick=${stopSpeaking}><${Icon} name="mute" size=${19} /></button>`
        : has
          ? html`<button type="button" class="icon-btn vm-btn" aria-label="Dictate more" onClick=${startVoiceInput}><${Icon} name="mic" size=${18} /></button>`
          : html`<button type="button" class="icon-btn vm-btn" aria-label="Hands-free voice mode" onClick=${vmStart}><${Icon} name="wave" size=${19} /></button>`}
      ${has
        ? html`<button type="submit" class="send" aria-label="Send"><${Icon} name="arrowUp" size=${19} stroke=${2.5} /></button>`
        : html`<button type="button" class="send mic" onClick=${startVoiceInput} aria-label="Speak to OpenMuse">
            <${Icon} name="mic" size=${19} stroke=${2.2} /></button>`}
    </div>
  </form>`;
}

function HistorySheet({ onClose }) {
  const [list, setList] = useState(() => bridge.json('listConversations') || []);
  const [confirm, setConfirm] = useState('');
  useEffect(() => { setList(bridge.json('listConversations') || []); }, [C.convosRev]);
  const del = (id) => {
    if (confirm !== id) { setConfirm(id); return; }
    bridge.call('deleteConversation', id);
    setList((l) => l.filter((x) => x.id !== id));
    setConfirm('');
    if (id === C.id) newChat();
  };
  return html`<${Sheet} title="Conversations" onClose=${onClose}>
    ${!list.length ? html`<div class="muted pad">No conversations yet. Ask OpenMuse something and it appears here.</div>` : null}
    <div class="conv-list">
      ${list.map((x) => html`<div class=${'conv-row' + (x.id === C.id ? ' on' : '')} key=${x.id}>
        <button type="button" class="conv-main" onClick=${() => { onClose(); openConversation(x.id); }}>
          <span class="conv-title">${x.title || 'Untitled'}</span>
          <span class="conv-sub">${relTime(x.updated)}${x.preview ? ' · ' + x.preview : ''}</span>
        </button>
        <button type="button" class=${'icon-btn del' + (confirm === x.id ? ' sure' : '')} aria-label=${confirm === x.id ? 'Confirm delete conversation' : 'Delete conversation'} onClick=${() => del(x.id)}>
          ${confirm === x.id ? html`<span class="sure-text">Delete</span>` : html`<${Icon} name="trash" size=${16} />`}
        </button>
      </div>`)}
    </div>
  </${Sheet}>`;
}

function ModelSwitch() {
  const st = useStore();
  const cur = (st.settings && st.settings.model) || 'auto';
  const using = C.busy ? C.model : '';
  const dot = (m) => (using === m && cur === 'auto' ? html`<i class="using" aria-label="active model" />` : null);
  return html`<${Seg} class="model-seg" label="Model routing" value=${cur} onChange=${(m) => saveSettings({ model: m })}
    options=${[['spark', 'Spark', dot('spark')], ['wonder', 'Wonder', dot('wonder')], ['auto', 'Auto']]} />`;
}

export function ChatView() {
  useChat();
  useStore();
  const [hist, setHist] = useState(false);
  const scroller = useRef();
  const stick = useRef(true);
  const [away, setAway] = useState(false);

  useEffect(() => {
    const el = scroller.current;
    if (!el) return;
    if (!C.items.length) { el.scrollTop = 0; stick.current = true; return; }
    if (stick.current) el.scrollTop = el.scrollHeight;
  });
  const onScroll = (e) => {
    const el = e.target;
    stick.current = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
    if (away === stick.current) setAway(!stick.current);
  };
  const toBottom = () => { const el = scroller.current; if (el) { el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' }); stick.current = true; setAway(false); } };

  const showUsage = C.usage && (C.usage.input || C.usage.output);
  const empty = !C.items.length;
  return html`<div class="view chat">
    ${MINI ? html`<header class="chat-head mini">
        <button type="button" class="grabber" aria-label="Minimize bubble" onClick=${() => bridge.call('minimize')}><span /></button>
        <${Mascot} state=${mood()} size=${28} glow=${false} />
        <div class="head-title">${C.title || 'OpenMuse'}</div>
        <button type="button" class="icon-btn" aria-label="Past conversations" onClick=${() => setHist(true)}><${Icon} name="history" size=${18} /></button>
        <button type="button" class="icon-btn" aria-label="New conversation" onClick=${newChat}><${Icon} name="newChat" size=${18} /></button>
        <button type="button" class="icon-btn" aria-label="Open full OpenMuse app" onClick=${() => { if (C.id) localStorage.setItem('muse.openConv', C.id); bridge.call('openApp'); }}><${Icon} name="expand" size=${17} /></button>
        <button type="button" class="icon-btn" aria-label="Minimize" onClick=${() => bridge.call('minimize')}><${Icon} name="minimize" size=${20} /></button>
      </header>`
      : html`<header class="chat-head">
        <button type="button" class="icon-btn" aria-label="Past conversations" onClick=${() => setHist(true)}><${Icon} name="history" size=${19} /></button>
        <${ModelSwitch} />
        <button type="button" class="icon-btn" aria-label="New conversation" onClick=${newChat}><${Icon} name="newChat" size=${19} /></button>
      </header>`}
    ${C.other && C.other !== C.id ? html`<button type="button" class="other-task" onClick=${() => openConversation(C.other)}>
        <${Spinner} size=${14} /><span>OpenMuse is running in another thread</span><b>View</b></button>` : null}
    <div class="msgs-stage">
      <div class=${'msgs' + (empty ? ' is-empty' : '')} ref=${scroller} onScroll=${onScroll}>
        ${!MINI && !empty ? html`<div class="thread-meta">
          <span class="sub-title">${C.title || 'Conversation'}</span>
          ${showUsage && !C.busy ? html`<span class="usage">${money(C.usage.cost)} · ${tokens(C.usage.input + C.usage.output)} tok</span>` : null}
        </div>` : null}
        ${empty ? html`<${Empty} />` : html`<${Transcript} />`}
        ${C.busy && !C.items.some((x) => x && x.k !== 'user') ? html`<div class="working"><${Spinner} size=${14} /> Connecting to Muse…</div>` : null}
      </div>
      ${away && !empty ? html`<button type="button" class="jump" aria-label="Scroll to latest" onClick=${toBottom}><${Icon} name="down" size=${18} /></button>` : null}
    </div>
    ${VM.on ? html`<${VoicePanel} />` : C.busy ? html`<${RunBar} />` : html`<${Composer} />`}
    ${hist ? html`<${HistorySheet} onClose=${() => setHist(false)} />` : null}
  </div>`;
}
