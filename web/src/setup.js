// Setup: the Meta API, phone control, bubble, side button, background,
// privacy and about.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, bridge, store, setStore, useStore, toast, loadSettings, saveSettings, useResumeRefresh, money, MINI } from './core.js';
import { Icon } from './icons.js';
import { Select, Seg, Sheet, Toggle, Done, Spinner } from './ui.js';
import { V, onVoice, setVoicePref } from './voice.js';

function Section({ id, icon, title, children, hint }) {
  return html`<section class="card" id=${'set-' + id} data-sec=${id}>
    <h3><span class="h-ico"><${Icon} name=${icon} size=${17} /></span>${title}</h3>
    ${hint ? html`<p class="muted small">${hint}</p>` : null}
    ${children}
  </section>`;
}

function Row({ title, sub, children, tone = '' }) {
  return html`<div class=${'set-row ' + tone}>
    <div class="set-text"><div class="set-title">${title}</div>${sub ? html`<div class="set-sub">${sub}</div>` : null}</div>
    ${children ? html`<div class="set-ctl">${children}</div>` : null}
  </div>`;
}

// ---------------------------------------------------------------- Meta API
function ApiSection() {
  const st = useStore();
  const s = st.settings || {};
  const [key, setKey] = useState('');
  const [show, setShow] = useState(false);
  const [testing, setTesting] = useState(false);
  const [adv, setAdv] = useState(false);
  const [base, setBase] = useState(s.baseUrl || '');
  const [ids, setIds] = useState({ sparkId: s.sparkId || '', wonderId: s.wonderId || '' });
  const [cap, setCap] = useState(s.budgetUsd != null ? String(s.budgetUsd) : '');
  const m = st.models;

  useEffect(() => { setBase(s.baseUrl || ''); }, [s.baseUrl]);
  useEffect(() => { setIds({ sparkId: s.sparkId || '', wonderId: s.wonderId || '' }); }, [s.sparkId, s.wonderId]);
  useEffect(() => { setCap(s.budgetUsd != null ? String(s.budgetUsd) : ''); }, [s.budgetUsd]);
  // a successful test fills in the model ids the account actually has
  useEffect(() => {
    if (!m || !m.ok) return;
    setTesting(false);
    const patch = {};
    if (m.spark && m.spark !== s.sparkId) patch.sparkId = m.spark;
    if (m.wonder && m.wonder !== s.wonderId) patch.wonderId = m.wonder;
    if (Object.keys(patch).length) saveSettings(patch);
  }, [m && m.at]);
  useEffect(() => { if (m) setTesting(false); }, [m && m.at]);

  const save = () => {
    const k = key.trim();
    if (!k) return;
    const r = bridge.call('setApiKey', k);
    if (r === 'ok') { setKey(''); toast('Key saved'); loadSettings(); test(); }
    else toast(r || 'Couldn\'t save the key', 4000);
  };
  const test = () => { setTesting(true); setStore({ models: null }); bridge.call('testKey'); setTimeout(() => setTesting(false), 20000); };
  const src = s.keySource === 'build' ? 'from your build\'s .env' : s.keySource === 'app' ? 'saved on this phone (Android Keystore)' : '';
  const spent = +s.spentUsd || 0;

  return html`<${Section} id="api" icon="key" title="Meta API" hint="OpenMuse talks to Meta's Muse Spark and Muse Wonder models with your own API key.">
    <div class="key-state">
      ${s.hasKey ? html`<span class="pill ok"><${Icon} name="check" size=${13} stroke=${2.6} /> Key ${s.keyHint || 'set'}</span><span class="muted small">${src}</span>`
        : html`<span class="pill warn"><${Icon} name="alert" size=${13} /> No key yet</span>`}
    </div>
    <div class="field-row">
      <div class="input-wrap">
        <input type=${show ? 'text' : 'password'} placeholder=${s.hasKey ? 'Paste a new key to replace it' : 'Paste your Meta API key'} value=${key}
          onInput=${(e) => setKey(e.target.value)} onKeyDown=${(e) => e.key === 'Enter' && save()} autocomplete="off" autocapitalize="off" spellcheck="false" aria-label="Meta API key" />
        <button class="icon-btn in" aria-label=${show ? 'Hide key' : 'Show key'} onClick=${() => setShow(!show)}><${Icon} name=${show ? 'eyeOff' : 'eye'} size=${17} /></button>
      </div>
      <button class="btn primary" disabled=${!key.trim()} onClick=${save}>Save</button>
    </div>
    ${s.keySource === 'build' ? html`<p class="muted small">Using the key from your build's <code>.env</code>. A key saved here takes its place.</p>` : null}
    <div class="row gap wrap">
      <button class="btn" disabled=${!s.hasKey || testing} onClick=${test}>${testing ? html`<${Spinner} size=${14} />` : html`<${Icon} name="zap" size=${15} />`} Test key</button>
      ${s.keySource === 'app' ? html`<button class="btn ghost" onClick=${() => { bridge.call('clearApiKey'); loadSettings(); toast('Key removed'); }}><${Icon} name="trash" size=${15} /> Remove key</button>` : null}
    </div>
    ${m && !testing ? html`<div class=${'test-result ' + (m.ok ? 'ok' : 'bad')} role="status">
      <${Icon} name=${m.ok ? 'check' : 'alert'} size=${16} />
      <div class="grow"><div>${m.message || (m.ok ? 'Key works.' : 'The key didn\'t work.')}</div>
        ${m.ok && m.models && m.models.length ? html`<div class="model-chips">${m.models.slice(0, 12).map((x) => html`<span class="mchip">${x}</span>`)}</div>` : null}</div>
    </div>` : null}

    <${Row} title="Model" sub=${{ spark: 'Muse Spark: fast and cheap, good for most phone tasks.', wonder: 'Muse Wonder: slower, smarter, for tricky screens and long tasks.', auto: 'Auto: starts with Spark and switches to Wonder when a task gets hard.' }[s.model || 'auto']} />
    <${Seg} class="wide" label="Default model" value=${s.model || 'auto'} onChange=${(v) => saveSettings({ model: v })} options=${[['spark', 'Spark'], ['wonder', 'Wonder'], ['auto', 'Auto']]} />

    <${Row} title="Reasoning effort" sub="More effort thinks longer before each step.">
      <${Select} title="Reasoning effort" value=${s.effort || 'medium'} onChange=${(v) => saveSettings({ effort: v })}
        options=${[['minimal', 'Minimal', 'Fastest, fine for simple taps'], ['low', 'Low'], ['medium', 'Medium', 'A good balance'], ['high', 'High', 'Slowest, for hard tasks']]} />
    </${Row}>
    <${Row} title="Max steps per task" sub="OpenMuse stops and asks before going further.">
      <div class="stepper">
        <button class="icon-btn" aria-label="Fewer steps" onClick=${() => saveSettings({ maxSteps: Math.max(5, (+s.maxSteps || 40) - 5) })}><${Icon} name="minus" size=${18} /></button>
        <span class="num">${s.maxSteps || 40}</span>
        <button class="icon-btn" aria-label="More steps" onClick=${() => saveSettings({ maxSteps: Math.min(200, (+s.maxSteps || 40) + 5) })}><${Icon} name="plus" size=${18} /></button>
      </div>
    </${Row}>
    <div id="set-budget" data-sec="budget">
      <${Row} title="Spending cap per task" sub=${`A task that reaches it stops and sums up what's left. Spent this month: ${money(spent)} (estimated).`}>
        <div class="money-in"><span>$</span><input inputmode="decimal" value=${cap} onInput=${(e) => setCap(e.target.value)} aria-label="Spending cap in dollars"
          onBlur=${() => { const v = Math.max(0, parseFloat(cap) || 0); saveSettings({ budgetUsd: v }); }} onKeyDown=${(e) => e.key === 'Enter' && e.target.blur()} /></div>
      </${Row}>
    </div>

    <button class="disclose" onClick=${() => setAdv(!adv)} aria-expanded=${adv}><${Icon} name=${adv ? 'up' : 'down'} size=${16} /> Advanced</button>
    ${adv ? html`<div class="col gap adv">
      <label class="fld"><span>API base URL</span>
        <input value=${base} onInput=${(e) => setBase(e.target.value)} onBlur=${() => base.trim() !== (s.baseUrl || '') && saveSettings({ baseUrl: base.trim() })} autocapitalize="off" spellcheck="false" placeholder="https://…/v1" /></label>
      <label class="fld"><span>Muse Spark model id</span>
        <input value=${ids.sparkId} onInput=${(e) => setIds({ ...ids, sparkId: e.target.value })} onBlur=${() => saveSettings({ sparkId: ids.sparkId.trim() })} autocapitalize="off" spellcheck="false" /></label>
      <label class="fld"><span>Muse Wonder model id</span>
        <input value=${ids.wonderId} onInput=${(e) => setIds({ ...ids, wonderId: e.target.value })} onBlur=${() => saveSettings({ wonderId: ids.wonderId.trim() })} autocapitalize="off" spellcheck="false" /></label>
      <p class="muted small">Filled in automatically when you test the key. The API is OpenAI-compatible.</p>
    </div>` : null}
  </${Section}>`;
}

// ---------------------------------------------------------------- phone control
const POLICIES = [
  ['risky', 'Risky actions', 'Asks before sending, paying, deleting, calling, and anything in banking or password apps'],
  ['ask', 'Every action', 'Asks before each tap, keystroke or app launch'],
  ['auto', 'Never ask', 'OpenMuse acts without asking. Only if you trust the task.'],
];
const timeOf = (ms) => new Date(ms).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });

function PhoneSection() {
  const r = useResumeRefresh();
  const [showLog, setShowLog] = useState(false);
  const st = bridge.json('phoneState') || {};
  const on = !!st.on;
  const policy = st.policy || (store.settings && store.settings.policy) || 'risky';
  const log = (st.log || []).slice().reverse();
  const setPolicy = (v) => { bridge.call('setPhonePolicy', v); saveSettings({ policy: v }); r(); };
  return html`<${Section} id="phone" icon="hand" title="Phone control"
      hint="Lets OpenMuse use your phone while a task runs: read the screen, tap, type, scroll, open apps, play music, set alarms, draft messages.">
    <${Row} title="Allow OpenMuse to use this phone" sub=${on ? 'On. A banner with Stop shows while OpenMuse is acting.' : st.enabledInSettings ? 'Turned on in Settings but not connected yet. Turn it off and on again.' : 'Settings → Accessibility → Installed apps → OpenMuse → On.'}>
      ${on ? html`<${Done} />` : html`<button class="btn small primary" onClick=${() => { bridge.call('openAccessibilitySettings'); r(); }}>Turn on</button>`}
    </${Row}>
    ${!on ? html`<div class="hint-box">
        <b>If Android says "Restricted setting"</b>
        <div class="muted small">Apps installed from a file need one extra step: open OpenMuse's App info, tap the ⋮ menu (top right) → <i>Allow restricted settings</i>, confirm, then turn OpenMuse on in Accessibility.</div>
        <button class="btn small" onClick=${() => bridge.call('openAppInfo')}><${Icon} name="ext" size=${14} /> Open App info</button>
        <b>If Play Protect blocked the install</b>
        <div class="muted small">Google Play Protect may refuse apps that use accessibility when they're installed from a file. Turn Play Protect scanning off just to install OpenMuse (Play Store → profile → Play Protect → ⚙), then turn it back on.</div>
      </div>` : null}
    ${on && st.stopped ? html`<${Row} tone="warnrow" title="Paused" sub="You pressed Stop. Phone actions are refused until you resume.">
      <button class="btn small" onClick=${() => { bridge.call('setPhoneStopped', false); r(); }}>Resume</button></${Row}>` : null}
    <${Row} title="Ask before" sub=${(POLICIES.find((p) => p[0] === policy) || POLICIES[0])[2]}>
      <${Select} title="Ask before" value=${policy} options=${POLICIES} onChange=${setPolicy} />
    </${Row}>
    <p class="muted small">OpenMuse never sees your passwords: Android hides password fields from accessibility apps. Confirmations appear on the phone itself.</p>
    ${log.length ? html`<button class="disclose" onClick=${() => setShowLog(!showLog)} aria-expanded=${showLog}><${Icon} name=${showLog ? 'up' : 'down'} size=${16} /> Recent actions (${log.length})</button>` : null}
    ${showLog ? html`<ul class="actlog">${log.slice(0, 60).map((x) => html`<li><span class="t">${timeOf(x.time)}</span><span class="w">${x.what || (x.tool || '').replace(/_/g, ' ')}</span>${x.result && x.result !== 'ok' ? html`<span class=${'tag ' + x.result}>${x.result}</span>` : null}</li>`)}</ul>` : null}
  </${Section}>`;
}

// ---------------------------------------------------------------- bubble
function BubbleSection() {
  const r = useResumeRefresh();
  const enabled = !!bridge.call('bubbleEnabled');
  const canDraw = !!bridge.call('canDrawOverlays');
  const handsOn = !!bridge.call('phoneControlOn');
  const running = !!bridge.call('bubbleRunning');
  const blocked = enabled && !running && !canDraw && !handsOn;
  const toggle = (v) => {
    bridge.call('setBubbleEnabled', v);
    if (v && !canDraw) bridge.call('requestOverlay');
    r();
  };
  return html`<${Section} id="bubble" icon="bubble" title="Chat bubble">
    <${Row} title="Floating OpenMuse bubble" sub="Stays on top of every app. Tap it to chat, drag it anywhere, drag it to the X to hide. While OpenMuse works on your phone the chat tucks away so you can watch.">
      <${Toggle} on=${enabled} onChange=${toggle} label="Floating bubble" />
    </${Row}>
    ${enabled && !canDraw ? html`<${Row} title="Display over other apps" sub=${handsOn ? 'Optional: phone control already lets the bubble show. Allowing this keeps it working when phone control is off.' : 'Needed so the bubble can float over other apps.'}>
      <button class="btn small" onClick=${() => { bridge.call('requestOverlay'); r(); }}>Allow</button></${Row}>` : null}
    ${blocked ? html`<p class="warn small">The bubble can't show yet: allow "Display over other apps", or turn on phone control.</p>` : null}
    ${running ? html`<p class="muted small">The bubble hides while OpenMuse is open and comes back when you leave.</p>` : null}
  </${Section}>`;
}

// ---------------------------------------------------------------- side button + voice
const LANGS = [['', 'Phone default'], ['en-IN', 'English (India)'], ['en-US', 'English (US)'], ['en-GB', 'English (UK)'], ['hi-IN', 'Hindi'], ['pa-IN', 'Punjabi'], ['es-ES', 'Spanish'], ['fr-FR', 'French'], ['de-DE', 'German']];

function AssistantSection() {
  const r = useResumeRefresh();
  const [, force] = useState(0);
  useEffect(() => onVoice(() => force((n) => n + 1)), []);
  const isDefault = !!bridge.call('isDefaultAssistant');
  const offline = !!bridge.call('offlineSpeechAvailable');
  return html`<${Section} id="assistant" icon="wave" title="Side-button assistant"
      hint="Use OpenMuse instead of Gemini: press and hold the side button and OpenMuse opens over whatever you're doing, listens, does it, and answers out loud.">
    <${Row} title="1. Make OpenMuse your digital assistant" sub=${isDefault ? 'OpenMuse is your digital assistant.' : 'Settings → Apps → Default apps → Digital assistant app → OpenMuse.'}>
      ${isDefault ? html`<${Done} />` : html`<button class="btn small primary" onClick=${() => { bridge.call('openAssistantSettings'); r(); }}>Choose</button>`}
    </${Row}>
    ${!isDefault ? html`<button class="linkish small" onClick=${() => bridge.call('openDefaultApps')}>Open Default apps instead</button>` : null}
    <${Row} title="2. Set the side button" sub="Samsung: Settings → Advanced features → Side button → Press and hold → Digital assistant. Pixel: hold the power button for the assistant (Settings → System → Gestures)." />
    <${Row} title="Try it" sub="Opens the assistant the way the side button will.">
      <button class="btn small" disabled=${!isDefault} onClick=${() => { if (!bridge.call('tryAssistant')) toast('Make OpenMuse your digital assistant first'); }}>Try</button>
    </${Row}>
    <div class="sub-h">Voice</div>
    <${Row} title="Speech recognition" sub=${V.engine === 'device' ? 'The phone\'s on-device recognizer. Works without internet.' : 'Google or Samsung recognition. Fast, shows words as you speak.'}>
      <${Select} title="Speech recognition" value=${V.engine} onChange=${(v) => setVoicePref('engine', v)}
        options=${[['phone', 'Phone speech', 'Google or Samsung speech recognition'], ...(offline ? [['device', 'On-device', 'The phone\'s offline recognizer']] : [])]} />
    </${Row}>
    <${Row} title="Language" sub="For listening and reading answers aloud">
      <${Select} title="Speech language" value=${V.lang} options=${LANGS} onChange=${(v) => setVoicePref('lang', v)} />
    </${Row}>
    <${Row} title="Read answers aloud" sub="In voice mode and the assistant">
      <${Toggle} on=${V.speakReplies} onChange=${(v) => setVoicePref('speakReplies', v)} label="Read answers aloud" />
    </${Row}>
  </${Section}>`;
}

// ---------------------------------------------------------------- background
function BackgroundSection() {
  const r = useResumeRefresh();
  const exempt = !!bridge.call('isBatteryExempt');
  const notif = !!bridge.call('hasNotificationPermission');
  return html`<${Section} id="background" icon="battery" title="Background & notifications">
    <${Row} title="Battery optimization" sub=${exempt ? 'Unrestricted: Android won\'t stop OpenMuse in the middle of a task.' : 'Some phones close apps in the background. Allow OpenMuse to run unrestricted so long tasks finish.'}>
      ${exempt ? html`<${Done} />` : html`<button class="btn small" onClick=${() => { bridge.call('requestBatteryExemption'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Notifications" sub=${notif ? 'OpenMuse shows a notification while it works, with a Stop button.' : 'Needed for the "working" notification with its Stop button.'}>
      ${notif ? html`<${Done} />` : html`<button class="btn small" onClick=${() => { bridge.call('requestNotificationPermission'); r(); }}>Allow</button>`}
    </${Row}>
  </${Section}>`;
}

// ---------------------------------------------------------------- privacy
function PrivacySection() {
  const st = useStore();
  const s = st.settings || {};
  return html`<${Section} id="privacy" icon="shield" title="Privacy">
    <p class="muted small">What's on your screen (and sometimes a screenshot) is sent to the Meta API <b>only while a task runs</b>, so the model can see what it's doing. Nothing is sent when OpenMuse is idle. Your key and conversations stay on this phone.</p>
    <${Row} title="Screenshots in banking & payment apps" sub=${s.sensitiveScreenshots ? 'Allowed. OpenMuse may send screenshots of banking, payment and password apps.' : 'Off: OpenMuse reads those apps as text only and never sends their screenshots.'}>
      <${Toggle} on=${!!s.sensitiveScreenshots} onChange=${(v) => saveSettings({ sensitiveScreenshots: v })} label="Screenshots in banking apps" />
    </${Row}>
  </${Section}>`;
}

// ---------------------------------------------------------------- about
function LogsSheet({ onClose }) {
  const [text] = useState(() => bridge.call('getAppLog') || 'No log yet.');
  return html`<${Sheet} title="Logs" onClose=${onClose} tall
      actions=${html`<button class="btn small" onClick=${() => { bridge.copy(text); toast('Logs copied'); }}><${Icon} name="copy" size=${14} /> Copy</button>`}>
    <pre class="log full">${text}</pre>
  </${Sheet}>`;
}

function AboutSection() {
  const [logs, setLogs] = useState(false);
  return html`<${Section} id="about" icon="info" title="About">
    <div class="muted small">OpenMuse ${bridge.call('appVersion') || ''}</div>
    <div class="row gap wrap"><button class="btn small" onClick=${() => setLogs(true)}><${Icon} name="log" size=${14} /> View logs</button></div>
    <p class="muted small">Muse Spark and Muse Wonder are Meta's models; OpenMuse is an independent app that uses them with your own key. Built with Preact, marked, DOMPurify and Lucide icons (ISC).</p>
    ${logs ? html`<${LogsSheet} onClose=${() => setLogs(false)} />` : null}
  </${Section}>`;
}

export function SetupView() {
  const st = useStore();
  const scroller = useRef();
  // jump to a section when another screen sent us here (e.g. "Add API key")
  useEffect(() => {
    if (st.tab !== 'setup') return;
    const sec = localStorage.getItem('muse.setupFocus');
    if (!sec) return;
    localStorage.removeItem('muse.setupFocus');
    setTimeout(() => {
      const el = document.querySelector(`[data-sec="${sec}"]`);
      if (!el) return;
      el.scrollIntoView({ behavior: 'smooth', block: 'start' });
      el.classList.add('flash');
      setTimeout(() => el.classList.remove('flash'), 1600);
    }, 80);
  }, [st.tab]);
  return html`<div class="view setup">
    <header class="page-head"><h2>Setup</h2></header>
    <div class="scroll pad col gap" ref=${scroller}>
      <${ApiSection} />
      <${PhoneSection} />
      <${BubbleSection} />
      <${AssistantSection} />
      <${BackgroundSection} />
      <${PrivacySection} />
      <${AboutSection} />
    </div>
  </div>`;
}
