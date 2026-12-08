// The side-button assistant: one bottom-anchored hardware card, voice first.
// Separate fast bundle (assist.html) for instant launch from any app.
//
// Turn: listening → thinking → working (collapses to a compact top pill so
//       touches pass straight through to the phone underneath) → spoken answer
//       → one brief follow-up listen → auto-closes.
import { render } from 'preact';
import { useEffect, useRef, useState } from 'preact/hooks';
import './assist.css';
import './mascot.css';
import { html, bridge, onMuse, pushBack } from './core.js';
import { Icon } from './icons.js';
import { BrandMark } from './workflow-icons.js';
import { Markdown } from './md.js';
import { Mascot } from './mascot.js';
import { stepLabel } from './tools.js';
import { V, onVoice, startListening, stopListening, cancelListening, speak, stopSpeaking, speakable } from './voice.js';
import { waitReply, stopReply, endReply } from './turntaking.js';

const FRESH_AFTER = 10 * 60 * 1000;
const FOLLOWUP_CLOSE_MS = 1500;
const IDLE_CLOSE_MS = 9500;

// ---------------------------------------------------------------- state
const A = {
  phase: 'listening', // listening | thinking | working | speaking | answer | idle | error
  partial: '', heard: '', answer: '', live: '', liveIdx: -1, step: '', error: '', errorAction: null, canTypeFallback: false,
  followup: false, patientWait: false, waitPrompt: '', byVoice: true, typing: false, acted: false, convId: '', taps: 0,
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
  if (!A.convId && ev.convId && ev.type === 'state' && ev.busy && A.phase !== 'listening') A.convId = ev.convId;
  if (!ev.convId || ev.convId !== A.convId) return;
  switch (ev.type) {
    case 'state':
      if (ev.phase === 'acting' || ev.phase === 'asking') {
        A.acted = true;
        A.phase = 'working';
        if (ev.phase === 'asking') A.step = 'Confirm on your screen…';
      } else if (ev.phase === 'thinking' && A.phase !== 'working' && A.phase !== 'error') {
        A.phase = 'thinking';
      }
      break;
    case 'item': {
      const it = ev.item || {};
      if (it.k === 'tool') {
        // Collapse into the non-blocking top pill as soon as any phone tool runs
        // so the user's screen is never obscured while OpenMuse reads or operates it.
        A.step = stepLabel(it);
        A.answer = ''; A.live = ''; A.liveIdx = -1;
        A.acted = true;
        A.phase = 'working';
        A.taps++;
      } else if (it.k === 'text') {
        A.liveIdx = ev.index; A.live = it.text || ''; A.answer = A.live;
      } else if (it.k === 'error') {
        fail(it.text || 'Something went wrong.', it.code);
      }
      break;
    }
    case 'update':
      if (ev.patch && ev.patch.status === 'denied') A.step = 'Action skipped';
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
  auth: 'Your Meta API key was rejected. Check it in Setup.',
  quota: 'Your Meta API quota is used up. Check your account.',
  budget: 'Task spending cap reached. You can raise it in Setup.',
  not_found: 'That Muse model isn\'t available to your key. Check Setup.',
};
function fail(message, code) {
  cancelListening();
  A.phase = 'error';
  A.error = ERR[code] || message;
  A.canTypeFallback = false;
  A.errorAction = ['no_key', 'auth', 'budget', 'quota', 'not_found'].includes(code)
    ? ['Open Setup', () => { localStorage.setItem('muse.setupFocus', code === 'budget' ? 'budget' : 'api'); bridge.call('openApp'); }]
    : ['rate_limit', 'network', 'server', 'interrupted', 'loop'].includes(code) && A.heard
      ? ['Retry', () => ask(A.heard, A.byVoice)] : null;
  A.step = '';
  A.acted = false;
  scheduleClose(IDLE_CLOSE_MS * 2);
}

function switchToTyping() {
  cancelListening();
  stopSpeaking();
  cancelClose();
  A.typing = true;
  A.canTypeFallback = false;
  if (A.phase === 'listening' || A.phase === 'speaking' || A.phase === 'error') A.phase = 'idle';
  changed();
}

// ---------------------------------------------------------------- the turn
function listen(patient = false) {
  if (A.typing) return;
  cancelClose();
  stopSpeaking();
  const s = bridge.json('getSettings') || {};
  if (s.hasKey === false) {
    fail(ERR.no_key, 'no_key');
    changed();
    return;
  }
  A.phase = 'listening';
  A.patientWait = patient;
  if (!patient) A.waitPrompt = '';
  A.partial = '';
  A.error = '';
  A.errorAction = null;
  A.canTypeFallback = false;
  bridge.call('haptic');
  changed();
  startListening({
    vad: true,
    followup: A.followup,
    patient,
    maxMs: patient ? 26000 : 30000,
    onPartial: (t) => { A.partial = t; if (t) A.waitPrompt = ''; changed(); },
    onFinal: (t, reason, analysis) => heard((t || '').trim(), reason, analysis),
  });
}

function heard(text, reason, analysis) {
  if (A.phase !== 'listening') return;
  const intent = analysis && analysis.intent;
  const lang = (analysis && analysis.lang) || V.lastLang || 'en-IN';

  // 1. Instant local stop ("ruko", "bas karo", "rehne do", "stop") — <50ms, zero LLM call
  if (intent === 'stop_now') {
    bridge.call('stop');
    stopSpeaking();
    A.patientWait = false; A.waitPrompt = ''; A.followup = false; A.step = ''; A.acted = false;
    A.heard = text;
    A.answer = stopReply(lang);
    A.phase = 'idle';
    scheduleClose(2600);
    changed();
    return;
  }

  // 2. Explicit wait request ("ek minute", "ruko zara", "hold on") — stay listening 26s patiently
  if (intent === 'wait_for_me') {
    A.waitPrompt = waitReply(lang);
    A.followup = false;
    listen(true);
    return;
  }

  // 3. Natural conversation ending ("bas itna hi", "theek hai shukriya", "no thanks", follow-up "achha/okay")
  if (intent === 'end_conversation' || (A.followup && intent === 'backchannel_ack')) {
    A.patientWait = false; A.waitPrompt = ''; A.followup = false;
    A.heard = text;
    A.answer = endReply(lang);
    A.phase = 'answer';
    scheduleClose(850);
    changed();
    return;
  }

  // 4. Pure vocal hum ("hmm", "umm") — never submit as a prompt
  if (intent === 'hum_only') {
    if (A.followup) { A.phase = 'answer'; scheduleClose(FOLLOWUP_CLOSE_MS); changed(); return; }
    listen(A.patientWait);
    return;
  }

  A.patientWait = false;
  A.waitPrompt = '';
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
  Object.assign(A, {
    heard: text, partial: '', answer: '', live: '', liveIdx: -1, step: '',
    error: '', errorAction: null, canTypeFallback: false, followup: false, byVoice, acted: false, phase: 'thinking',
  });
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
    speak(
      speakable(text),
      () => {
        if (A.phase !== 'speaking') return;
        A.followup = true;
        listen(false);
      },
      () => {
        // Live acoustic barge-in: user spoke over OpenMuse — stop and listen immediately!
        if (A.phase !== 'speaking') return;
        A.followup = false;
        listen(false);
      }
    );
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
  A.canTypeFallback = true;
  if (r === 'permission') {
    A.error = 'Microphone access is needed for voice.';
    A.errorAction = ['Allow mic', () => bridge.call('requestMic')];
  } else if (r === 'unavailable') {
    A.error = 'Voice recognition isn\'t available right now.';
  } else if (r === '2' || r === '4') {
    A.error = 'Speech recognition needs internet (or switch to On-device in Setup).';
    A.errorAction = ['Retry', () => listen()];
  } else if (r === '12' || r === '13') {
    A.error = 'This speech language isn\'t installed yet.';
  } else {
    A.error = 'Didn\'t catch that. Tap the core to try again, or type.';
    A.errorAction = ['Try again', () => listen()];
  }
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
  cancelClose();
  cancelListening();
  stopSpeaking();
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
    const onEsc = (e) => { if (e.key === 'Escape') close(); };
    window.addEventListener('keydown', onEsc);
    return () => { subs.delete(f); off(); window.removeEventListener('keydown', onEsc); };
  }, []);
}

function coreState() {
  if (V.speaking || A.phase === 'speaking') return 'speaking';
  return { listening: 'listening', thinking: 'thinking', working: 'acting', error: 'error', answer: 'happy' }[A.phase] || 'idle';
}

function CoreButton() {
  const p = A.phase;
  const busy = p === 'thinking' || p === 'working';
  const tap = () => {
    if (busy || Date.now() - phaseAt < 550) return;
    cancelClose();
    if (p === 'listening') stopListening();
    else if (p === 'speaking') { stopSpeaking(); A.followup = false; listen(); }
    else listen();
  };
  const label = {
    listening: V.holding === 'hold'
      ? 'Paused — take your time, still listening…'
      : V.holding === 'hum'
        ? 'Go ahead, I\'m listening…'
        : A.patientWait
          ? 'Waiting patiently — speak whenever ready'
          : 'Tap when finished speaking',
    thinking: 'Thinking…',
    working: 'Operating phone…',
    speaking: 'Speak or tap to interrupt',
  }[p] || 'Tap to speak';
  return html`<div class="as-mo-wrap">
    <${Mascot} state=${coreState()} level=${p === 'listening' ? V.level * 100 : 0} size=${84} tap=${A.taps} onClick=${tap} label=${label} />
    <span class="as-mo-label">${label}</span>
  </div>`;
}

function TypeBox() {
  const [text, setText] = useState('');
  const ref = useRef();
  useEffect(() => {
    setTimeout(() => ref.current && ref.current.focus(), 50);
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
    <button type="button" class="as-side" onClick=${() => { A.typing = false; listen(); }} aria-label="Use voice instead"><${Icon} name="mic" size=${19} /></button>
    <label for="as-msg" class="sr-only">Ask OpenMuse</label>
    <input id="as-msg" ref=${ref} value=${text} onInput=${(e) => setText(e.target.value)} onKeyDown=${onKey} placeholder="Ask OpenMuse to do anything…" enterkeyhint="send" autocomplete="off" />
    <button type="submit" class="as-send" disabled=${!text.trim()} aria-label="Send"><${Icon} name="arrowUp" size=${19} stroke=${2.4} /></button>
  </form>`;
}

function Card() {
  const p = A.phase;
  const you = p === 'listening' ? A.partial : A.heard;
  const placeholder = p === 'listening' && !A.partial
    ? (A.waitPrompt || (A.followup ? 'Anything else?' : 'Listening…'))
    : '';
  const tagText = p === 'listening'
    ? (V.holding === 'hold' ? 'Holding' : A.patientWait ? 'Waiting' : 'Voice')
    : p === 'thinking' ? 'Thinking' : p === 'speaking' ? 'Speaking' : 'Assistant';
  const status = p === 'thinking' ? A.step || 'Thinking…' : p === 'idle' && !A.typing && !A.answer ? 'Tap the core to speak, or type below' : p === 'error' ? A.error : '';
  const showAnswer = A.answer && (p === 'speaking' || p === 'answer' || p === 'idle' || (p === 'listening' && A.followup) || (p === 'thinking' && A.live));
  return html`<div class=${'as-card' + (A.typing ? ' is-typing' : '')} role="dialog" aria-label="OpenMuse Assistant" onPointerDown=${cancelClose}>
    <div class="as-top">
      <span class="as-brand"><${BrandMark} size=${16} /><span>OpenMuse</span><span class="as-tag">${tagText}</span></span>
      <span class="as-grow" />
      <button type="button" class="as-icon" onClick=${openInApp} aria-label="Open full app"><${Icon} name="expand" size=${16} /></button>
      <button type="button" class="as-icon" onClick=${close} aria-label="Dismiss assistant"><${Icon} name="x" size=${19} /></button>
    </div>
    ${you || placeholder ? html`<div class=${'as-you' + (p === 'listening' ? ' live' : '') + (p !== 'listening' && (showAnswer || status) ? ' asked' : '')}>${you || placeholder}</div>` : null}
    ${status ? html`<div class=${'as-status ' + p}>
      ${p === 'thinking' ? html`<span class="as-dots" aria-hidden="true"><i /><i /><i /></span>` : null}
      <span class="as-status-text">${status}</span>
      <span class="as-actions">
        ${A.errorAction ? html`<button type="button" class="as-act primary" onClick=${A.errorAction[1]}>${A.errorAction[0]}</button>` : null}
        ${A.canTypeFallback && !A.typing ? html`<button type="button" class="as-act" onClick=${switchToTyping}>Type</button>` : null}
      </span>
    </div>` : null}
    ${showAnswer ? html`<div class="as-answer"><${Markdown} text=${A.answer} /></div>` : null}
    ${A.typing ? html`<${TypeBox} />` : html`<div class="as-controls">
      <button type="button" class="as-side" onClick=${switchToTyping} aria-label="Type instead"><${Icon} name="keyboard" size=${19} /></button>
      <${CoreButton} />
      ${p === 'thinking' || p === 'working'
        ? html`<button type="button" class="as-side as-stop" onClick=${interrupt} aria-label="Stop task"><${Icon} name="stop" size=${16} stroke=${2.6} /></button>`
        : html`<button type="button" class="as-side" onClick=${close} aria-label="Close"><${Icon} name="minimize" size=${19} /></button>`}
    </div>`}
  </div>`;
}

// Compact non-blocking top pill while OpenMuse operates other apps.
function Pill() {
  const ref = useRef();
  const report = () => {
    const el = ref.current;
    if (!el) return;
    const r = el.getBoundingClientRect();
    if (r.width > 0 && r.height > 0) {
      bridge.call('assistTouchRegion', Math.round(r.left), Math.round(r.top), Math.round(r.width), Math.round(r.height));
    }
  };
  useEffect(() => {
    const id = requestAnimationFrame(report);
    const t = setTimeout(report, 240);
    let ro = null;
    if (typeof ResizeObserver !== 'undefined' && ref.current) {
      ro = new ResizeObserver(report);
      ro.observe(ref.current);
    }
    return () => {
      cancelAnimationFrame(id);
      clearTimeout(t);
      if (ro) ro.disconnect();
      bridge.call('assistTouchFull');
    };
  }, []);
  useEffect(() => { requestAnimationFrame(report); }, [A.step]);

  return html`<div class="as-pill" ref=${ref} onAnimationEnd=${report} role="status" aria-live="polite">
    <${Mascot} state="acting" size=${28} tap=${A.taps} glow=${false} />
    <span class="as-pill-text">${A.step || 'Operating phone…'}</span>
    <button type="button" class="as-pill-stop" onClick=${interrupt} aria-label="Stop"><${Icon} name="stop" size=${12} stroke=${2.8} /><span>Stop</span></button>
  </div>`;
}

function App() {
  useAssist();
  const pill = A.phase === 'working' && !A.typing;
  return html`<div class=${'as-root ' + A.phase}>
    ${pill ? null : html`<div class="as-scrim" onClick=${close} aria-hidden="true" />`}
    ${A.phase === 'listening' ? html`<div class="as-glow" style=${`--lvl:${V.level}`} aria-hidden="true" />` : null}
    ${pill ? html`<${Pill} />` : html`<${Card} />`}
  </div>`;
}

// ---------------------------------------------------------------- start
function opened() {
  bridge.call('audioFocus', true);
  if (freshIfStale()) Object.assign(A, { heard: '', answer: '', step: '', error: '', errorAction: null, canTypeFallback: false, followup: false, acted: false });
  A.byVoice = true;
  A.typing = false;
  if (bridge.call('busy')) {
    A.convId = bridge.call('activeConversation') || A.convId;
    A.phase = 'working';
    A.step = 'Working on your phone…';
    changed();
    return;
  }
  listen();
}

window.addEventListener('muse-assist', opened);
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
