// The side-button assistant: one card, Mo as the one big button, voice first.
// A separate small bundle (assist.html) so it opens instantly.
//
// Turn: listening → thinking → (working on the phone: a small pill only, so
//       touches reach the app underneath) → the answer is spoken → one short
//       follow-up listen → closes.
import { render } from 'preact';
import { useEffect, useRef, useState } from 'preact/hooks';
import './assist.css';
import './mascot.css';
import { html, bridge, onMuse, pushBack } from './core.js';
import { Icon } from './icons.js';
import { Markdown } from './md.js';
import { Mascot } from './mascot.js';
import { LOOK, stepLabel } from './tools.js';
import { V, onVoice, startListening, stopListening, cancelListening, speak, stopSpeaking, speakable } from './voice.js';

const FRESH_AFTER = 10 * 60 * 1000; // a new conversation after 10 quiet minutes
const FOLLOWUP_CLOSE_MS = 1400; // after the follow-up listen hears nothing
const IDLE_CLOSE_MS = 9000; // nothing happening at all

// ---------------------------------------------------------------- state
const A = {
  phase: 'listening', // listening | thinking | working | speaking | answer | idle | error
  partial: '', heard: '', answer: '', live: '', liveIdx: -1, step: '', error: '', errorAction: null,
  followup: false, byVoice: true, typing: false, acted: false, convId: '', taps: 0,
};
const subs = new Set();
let raf = 0;
let lastPhase = '', phaseAt = 0;
function changed() {
  if (A.phase !== lastPhase) { lastPhase = A.phase; phaseAt = Date.now(); }
  if (raf) return;
  raf = requestAnimationFrame(() => { raf = 0; subs.forEach((f) => f()); });
}

const lastActive = () => +localStorage.getItem('muse.assistLast') || 0;
const touch = () => localStorage.setItem('muse.assistLast', String(Date.now()));
function freshIfStale() {
  A.convId = localStorage.getItem('muse.assistConv') || '';
  if (!A.convId || Date.now() - lastActive() > FRESH_AFTER) {
    A.convId = '';
    localStorage.removeItem('muse.assistConv');
    return true;
  }
  return false;
}
freshIfStale();

// ---------------------------------------------------------------- agent events
onMuse((ev) => {
  // the assistant opened while a task (maybe started elsewhere) was running
  if (!A.convId && ev.convId && ev.type === 'state' && ev.busy && A.phase !== 'listening') A.convId = ev.convId;
  if (!ev.convId || ev.convId !== A.convId) return;
  switch (ev.type) {
    case 'state':
      if (ev.phase === 'acting' || ev.phase === 'asking') { A.acted = true; A.phase = 'working'; if (ev.phase === 'asking') A.step = 'Waiting for your OK on the phone…'; }
      else if (ev.phase === 'thinking' && A.phase !== 'working' && A.phase !== 'error') A.phase = 'thinking';
      break;
    case 'item': {
      const it = ev.item || {};
      if (it.k === 'tool') {
        A.step = stepLabel(it);
        A.answer = ''; A.live = ''; A.liveIdx = -1;
        if (!LOOK.has(it.name)) A.acted = true;
        A.phase = A.acted ? 'working' : 'thinking';
        A.taps++;
      } else if (it.k === 'text') {
        A.liveIdx = ev.index; A.live = it.text || ''; A.answer = A.live;
      } else if (it.k === 'error') {
        fail(it.text || 'Something went wrong.', it.code);
      }
      break;
    }
    case 'update':
      if (ev.patch && ev.patch.status === 'denied') A.step = 'You said no to that step';
      break;
    case 'delta':
      if (ev.index !== A.liveIdx) { A.liveIdx = ev.index; A.live = ''; }
      A.live += ev.text || '';
      if (A.phase === 'thinking') A.answer = A.live;
      break;
    case 'done':
      if (ev.ok) finishTurn((ev.text || '').trim() || A.live || 'Done.');
      else if (A.phase !== 'error') {
        if (/^stopped/i.test(ev.text || '')) { A.phase = 'idle'; A.step = ''; A.answer = 'Stopped.'; scheduleClose(IDLE_CLOSE_MS); }
        else fail(ev.text || 'That didn\'t work.');
      }
      break;
  }
  changed();
});

const ERR = {
  no_key: 'Add your Meta API key in OpenMuse Setup first.',
  auth: 'The Meta API key didn\'t work. Check it in Setup.',
  quota: 'Your Meta API quota is used up. Check your account, then try again.',
  budget: 'You reached your spending cap. Raise it in Setup.',
  not_found: 'That Muse model isn\'t available to your key. Check the model ids in Setup.',
};
function fail(message, code) {
  cancelListening();
  A.phase = 'error';
  A.error = ERR[code] || message;
  A.errorAction = ['no_key', 'auth', 'budget', 'quota', 'not_found'].includes(code)
    ? ['Open Setup', () => { localStorage.setItem('muse.setupFocus', code === 'budget' ? 'budget' : 'api'); bridge.call('openApp'); }]
    : ['rate_limit', 'network', 'server', 'interrupted', 'loop'].includes(code) ? ['Try again', () => A.heard && ask(A.heard, A.byVoice)] : null;
  A.step = '';
  A.acted = false;
  scheduleClose(IDLE_CLOSE_MS * 2);
}

// ---------------------------------------------------------------- the turn
function listen() {
  if (A.typing) return;
  cancelClose();
  stopSpeaking();
  A.phase = 'listening';
  A.partial = '';
  A.error = '';
  bridge.call('haptic');
  changed();
  startListening({
    vad: true,
    onPartial: (t) => { A.partial = t; changed(); },
    onFinal: (t, reason) => heard((t || '').trim(), reason),
  });
}

function heard(text, reason) {
  if (A.phase !== 'listening') return;
  if (text) return ask(text, true);
  if (reason && reason !== 'silence') voiceError(reason);
  else if (A.followup) { A.phase = 'answer'; scheduleClose(FOLLOWUP_CLOSE_MS); }
  else { A.phase = 'idle'; scheduleClose(IDLE_CLOSE_MS); }
  changed();
}

function ask(text, byVoice) {
  cancelClose();
  if (Date.now() - lastActive() > FRESH_AFTER && !bridge.call('busy')) freshIfStale();
  touch();
  Object.assign(A, { heard: text, partial: '', answer: '', live: '', liveIdx: -1, step: '', error: '', errorAction: null, followup: false, byVoice, acted: false, phase: 'thinking' });
  const r = String(bridge.call('send', A.convId, text, JSON.stringify({ assistant: true })) || '');
  if (r.startsWith('{')) {
    let e = {};
    try { e = JSON.parse(r); } catch {}
    fail(e.error || 'Couldn\'t start.', e.code || (/key/i.test(e.error || '') ? 'no_key' : ''));
  } else if (r) {
    A.convId = r;
    localStorage.setItem('muse.assistConv', r);
  }
  changed();
}

function finishTurn(text) {
  touch();
  A.acted = false;
  A.answer = text;
  A.step = '';
  A.live = '';
  if (A.byVoice && V.speakReplies) {
    A.phase = 'speaking';
    changed();
    speak(speakable(text), () => {
      if (A.phase !== 'speaking') return; // interrupted
      A.followup = true;
      listen();
    });
  } else {
    A.phase = 'answer';
    scheduleClose(IDLE_CLOSE_MS * 2);
    changed();
  }
}

function interrupt() {
  bridge.call('stop');
  A.phase = 'idle';
  A.step = '';
  A.acted = false;
  A.answer = A.answer || 'Stopped.';
  changed();
}

function voiceError(reason) {
  const r = String(reason);
  A.phase = 'error';
  A.errorAction = null;
  if (r === 'permission') {
    A.error = 'OpenMuse needs the microphone.';
    A.errorAction = ['Allow', () => bridge.call('requestMic')];
  } else if (r === 'unavailable') A.error = 'No speech recognition on this phone. Type instead.';
  else if (r === '2' || r === '4') A.error = 'Speech recognition needs internet. Try again, or switch to on-device speech in Setup.';
  else if (r === '12' || r === '13') A.error = 'This language isn\'t available for speech yet. Pick another in Setup.';
  else A.error = 'I couldn\'t hear that.';
  scheduleClose(IDLE_CLOSE_MS * 2);
}

// ---------------------------------------------------------------- closing
let closeTimer = 0;
function scheduleClose(ms) { cancelClose(); closeTimer = setTimeout(close, ms); }
function cancelClose() { clearTimeout(closeTimer); closeTimer = 0; }
function close() {
  cancelClose();
  cancelListening();
  stopSpeaking();
  bridge.call('audioFocus', false);
  A.typing = false;
  bridge.call('minimize');
}

function openInApp() {
  if (A.convId) localStorage.setItem('muse.openConv', A.convId);
  bridge.call('openApp');
}

// ---------------------------------------------------------------- views
function useAssist() {
  const [, force] = useState(0);
  useEffect(() => {
    const f = () => force((n) => n + 1);
    subs.add(f);
    const off = onVoice(f);
    return () => { subs.delete(f); off(); };
  }, []);
}

function moState() {
  if (V.speaking || A.phase === 'speaking') return 'speaking';
  return { listening: 'listening', thinking: 'thinking', working: 'acting', error: 'error', answer: 'happy' }[A.phase] || 'idle';
}

function MoButton() {
  const p = A.phase;
  const busy = p === 'thinking' || p === 'working';
  const tap = () => {
    // a tap meant for the previous state (e.g. "Done" just as listening ended
    // by itself) must not become a different action
    if (busy || Date.now() - phaseAt < 700) return;
    cancelClose();
    if (p === 'listening') stopListening();
    else if (p === 'speaking') { stopSpeaking(); A.followup = false; listen(); }
    else listen();
  };
  const label = { listening: 'Tap when you\'re done', thinking: 'Working…', working: 'Working…', speaking: 'Tap to interrupt' }[p] || 'Tap to talk';
  return html`<div class="as-mo-wrap">
    <${Mascot} state=${moState()} level=${p === 'listening' ? V.level * 100 : 0} size=${92} tap=${A.taps} onClick=${tap} label=${label} />
    <span class="as-mo-label">${label}</span>
  </div>`;
}

function TypeBox() {
  const [text, setText] = useState('');
  const ref = useRef();
  useEffect(() => {
    setTimeout(() => ref.current && ref.current.focus(), 60);
    return pushBack(() => { A.typing = false; changed(); });
  }, []);
  const submit = (e) => {
    e.preventDefault();
    const t = text.trim();
    if (!t) return;
    A.typing = false;
    ask(t, false);
  };
  const onKey = (e) => {
    if (e.key === 'Enter') {
      e.preventDefault();
      if (e.isComposing || e.keyCode === 229) return;
      const t = text.trim();
      if (!t) return;
      A.typing = false;
      ask(t, false);
    }
  };
  return html`<form class="as-type" onSubmit=${submit}>
    <button type="button" class="as-side" onClick=${() => { A.typing = false; listen(); }} aria-label="Talk instead"><${Icon} name="mic" /></button>
    <label for="as-msg" class="sr-only">Ask OpenMuse</label>
    <input id="as-msg" ref=${ref} value=${text} onInput=${(e) => setText(e.target.value)} onKeyDown=${onKey} placeholder="Ask OpenMuse…" enterkeyhint="send" />
    <button type="submit" class="as-send" disabled=${!text.trim()} aria-label="Send"><${Icon} name="arrowUp" stroke=${2.6} /></button>
  </form>`;
}

function Card() {
  const p = A.phase;
  const you = p === 'listening' ? A.partial : A.heard;
  const placeholder = p === 'listening' && !A.partial ? (A.followup ? 'Anything else?' : 'Listening…') : '';
  const status = p === 'thinking' ? A.step || 'Thinking…' : p === 'idle' && !A.typing && !A.answer ? 'Tap Mo to talk' : p === 'error' ? A.error : '';
  const showAnswer = A.answer && (p === 'speaking' || p === 'answer' || p === 'idle' || (p === 'listening' && A.followup) || (p === 'thinking' && A.live));
  return html`<div class=${'as-card' + (A.typing ? ' is-typing' : '')} onPointerDown=${cancelClose}>
    <div class="as-top">
      <span class="as-brand"><${Icon} name="spark" size=${14} /> OpenMuse</span>
      <span class="as-grow" />
      <button class="as-icon" onClick=${openInApp} aria-label="Open in OpenMuse"><${Icon} name="expand" size=${17} /></button>
      <button class="as-icon" onClick=${close} aria-label="Close"><${Icon} name="x" size=${19} /></button>
    </div>
    ${you || placeholder ? html`<div class=${'as-you' + (p === 'listening' ? ' live' : '') + (p !== 'listening' && (showAnswer || status) ? ' asked' : '')}>${you || placeholder}</div>` : null}
    ${status ? html`<div class=${'as-status ' + p}>${p === 'thinking' ? html`<span class="as-dots"><i /><i /><i /></span>` : null}<span>${status}</span>
      ${A.errorAction ? html`<button class="as-link" onClick=${A.errorAction[1]}>${A.errorAction[0]}</button>` : null}</div>` : null}
    ${showAnswer ? html`<div class="as-answer"><${Markdown} text=${A.answer} /></div>` : null}
    ${A.typing ? html`<${TypeBox} /> ` : html`<div class="as-controls">
      <button class="as-side" onClick=${() => { cancelListening(); stopSpeaking(); cancelClose(); A.typing = true; if (A.phase === 'listening' || A.phase === 'speaking') A.phase = 'idle'; changed(); }} aria-label="Type instead"><${Icon} name="keyboard" /></button>
      <${MoButton} />
      ${A.phase === 'thinking' || A.phase === 'working'
        ? html`<button class="as-side as-stop" onClick=${interrupt} aria-label="Stop"><${Icon} name="stop" size=${17} stroke=${3} /></button>`
        : html`<span class="as-side-spacer" />`}
    </div>`}
  </div>`;
}

// While OpenMuse taps and types, only this pill stays: everything else lets
// touches through to the app underneath.
function Pill() {
  const ref = useRef();
  const report = () => {
    const r = ref.current && ref.current.getBoundingClientRect();
    if (r) bridge.call('assistTouchRegion', Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height));
  };
  useEffect(() => () => bridge.call('assistTouchFull'), []); // the card takes touches again
  useEffect(report, [A.step]); // the pill's width follows its text
  return html`<div class="as-pill" ref=${ref} onAnimationEnd=${report} role="status">
    <${Mascot} state="acting" size=${30} tap=${A.taps} glow=${false} />
    <span class="as-pill-text">${A.step || 'Working on your phone…'}</span>
    <button class="as-pill-stop" onClick=${interrupt} aria-label="Stop"><${Icon} name="stop" size=${13} stroke=${3} /></button>
  </div>`;
}

function App() {
  useAssist();
  const pill = A.phase === 'working' && !A.typing;
  return html`<div class=${'as-root ' + A.phase}>
    ${pill ? null : html`<div class="as-scrim" onClick=${close} />`}
    ${A.phase === 'listening' ? html`<div class="as-glow" style=${`--lvl:${V.level}`} />` : null}
    ${pill ? html`<${Pill} />` : html`<${Card} />`}
  </div>`;
}

// ---------------------------------------------------------------- start
function opened() {
  bridge.call('audioFocus', true);
  if (freshIfStale()) Object.assign(A, { heard: '', answer: '', step: '', error: '', followup: false, acted: false });
  A.byVoice = true;
  if (bridge.call('busy')) {
    A.convId = bridge.call('activeConversation') || A.convId;
    A.phase = 'thinking';
    changed();
    return;
  }
  listen();
}

window.addEventListener('muse-assist', opened); // the side button again
window.addEventListener('muse-assist-hide', () => {
  bridge.call('audioFocus', false);
  cancelClose();
  cancelListening();
  stopSpeaking();
  A.typing = false;
  if (A.phase === 'listening' || A.phase === 'speaking') A.phase = 'idle';
  changed();
});

document.documentElement.classList.add('assist');
render(html`<${App} />`, document.getElementById('app'));
opened();
