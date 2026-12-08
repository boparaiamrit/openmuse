// Setup: system readiness overview, Meta Model API, phone control, assistant,
// floating bubble, background resilience, privacy, and diagnostics.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, bridge, store, setStore, useStore, toast, loadSettings, saveSettings, useResumeRefresh, money } from './core.js';
import { Icon } from './icons.js';
import { BrandMark } from './workflow-icons.js';
import { Select, Seg, Sheet, Toggle, Done, Spinner } from './ui.js';
import { V, onVoice, setVoicePref } from './voice.js';

function Section({ id, icon, title, badge, children, hint }) {
  return html`<section class="card" id=${'set-' + id} data-sec=${id}>
    <div class="card-head">
      <span class="h-ico"><${Icon} name=${icon} size=${17} /></span>
      <h2>${title}</h2>
      ${badge || null}
    </div>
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

// Top at-a-glance hardware readiness dashboard.
function ReadinessGrid({ jump }) {
  useResumeRefresh(3000);
  const s = store.settings || {};
  const hasKey = !!s.hasKey;
  const handsOn = !!bridge.call('phoneControlOn');
  const hasMic = bridge.call('hasMic') !== false;
  const isAssist = !!bridge.call('isDefaultAssistant');

  const items = [
    ['api', 'key', 'Meta API', hasKey ? (s.keyHint ? 'Key ' + s.keyHint : 'Connected') : 'Add key', hasKey],
    ['phone', 'hand', 'Phone Control', handsOn ? 'Active' : 'Off', handsOn],
    ['assistant', 'mic', 'Voice & Mic', hasMic ? 'Ready' : 'Allow mic', hasMic],
    ['assistant', 'wave', 'Side Button', isAssist ? 'Default' : 'Optional', isAssist],
  ];
  return html`<div class="ready-grid" aria-label="System status">
    ${items.map(([sec, ico, label, sub, ok], i) => html`<button type="button" key=${i} class=${'ready-tile' + (ok ? ' ok' : ' warn')} onClick=${() => jump(sec)}>
      <div class="ready-top">
        <${Icon} name=${ico} size=${15} />
        <span class=${'ready-dot' + (ok ? ' ok' : '')} />
      </div>
      <span class="ready-lbl">${label}</span>
      <span class="ready-sub">${sub}</span>
    </button>`)}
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
  const src = s.keySource === 'build' ? 'baked from .env' : s.keySource === 'app' ? 'Android Keystore' : '';
  const spent = +s.spentUsd || 0;

  return html`<${Section} id="api" icon="key" title="Meta Model API"
      badge=${s.hasKey
        ? html`<span class="pill ok"><${Icon} name="check" size=${12} stroke=${2.6} /> Key ${s.keyHint || 'set'}</span>`
        : html`<span class="pill warn"><${Icon} name="alert" size=${12} /> Needed</span>`}
      hint="Connects directly to https://api.meta.ai/v1 for Muse Spark and Muse Wonder — encrypted on-device in Android Keystore.">
    ${src ? html`<div class="muted small">Stored in: <b>${src}</b></div>` : null}
    <div class="field-row">
      <div class="input-wrap">
        <label for="set-api-key" class="sr-only">Meta API key</label>
        <input id="set-api-key" type=${show ? 'text' : 'password'} placeholder=${s.hasKey ? 'Paste a new key to replace…' : 'Paste your Meta API key…'} value=${key}
          onInput=${(e) => setKey(e.target.value)} onKeyDown=${(e) => e.key === 'Enter' && save()} autocomplete="off" autocapitalize="off" spellcheck="false" />
        <button type="button" class="icon-btn in" aria-label=${show ? 'Hide key' : 'Show key'} onClick=${() => setShow(!show)}><${Icon} name=${show ? 'eyeOff' : 'eye'} size=${17} /></button>
      </div>
      <button type="button" class="btn primary" disabled=${!key.trim()} onClick=${save}>Save</button>
    </div>
    <div class="row gap wrap">
      <button type="button" class="btn small" disabled=${!s.hasKey || testing} onClick=${test}>${testing ? html`<${Spinner} size=${14} />` : html`<${Icon} name="zap" size=${14} />`} Verify connection</button>
      ${s.keySource === 'app' ? html`<button type="button" class="btn small ghost" onClick=${() => { bridge.call('clearApiKey'); loadSettings(); toast('Key removed'); }}><${Icon} name="trash" size=${14} /> Remove</button>` : null}
    </div>
    ${m && !testing ? html`<div class=${'test-result ' + (m.ok ? 'ok' : 'bad')} role="status">
      <${Icon} name=${m.ok ? 'check' : 'alert'} size=${16} />
      <div class="grow"><div>${m.message || (m.ok ? 'Connected.' : 'Connection failed.')}</div>
        ${m.ok && m.models && m.models.length ? html`<div class="model-chips">${m.models.slice(0, 12).map((x) => html`<span key=${x} class="mchip">${x}</span>`)}</div>` : null}</div>
    </div>` : null}

    <${Row} title="Default routing" sub=${{
      spark: 'Muse Spark: low-latency multimodal reasoning for everyday tasks.',
      wonder: 'Muse Wonder: frontier deep reasoning for multi-app workflows.',
      auto: 'Auto: starts fast on Muse Spark and escalates to Muse Wonder when a screen gets complex.',
    }[s.model || 'auto']} />
    <${Seg} class="wide" label="Default model" value=${s.model || 'auto'} onChange=${(v) => saveSettings({ model: v })} options=${[['spark', 'Spark'], ['wonder', 'Wonder'], ['auto', 'Auto']]} />

    <${Row} title="Reasoning depth" sub="Controls thinking tokens before each tool action.">
      <${Select} title="Reasoning depth" value=${s.effort || 'low'} onChange=${(v) => saveSettings({ effort: v })}
        options=${[['minimal', 'Minimal', 'Fastest taps & simple commands'], ['low', 'Low', 'Snappy everyday phone control (recommended)'], ['medium', 'Medium', 'Deeper planning for multi-app tasks'], ['high', 'High', 'Maximum reasoning for complex flows']]} />
    </${Row}>
    <${Row} title="Max steps per task" sub="Pauses and summarizes if a task reaches this step count.">
      <div class="stepper">
        <button type="button" class="icon-btn" aria-label="Fewer steps" onClick=${() => saveSettings({ maxSteps: Math.max(5, (+s.maxSteps || 40) - 5) })}><${Icon} name="minus" size=${17} /></button>
        <span class="num">${s.maxSteps || 40}</span>
        <button type="button" class="icon-btn" aria-label="More steps" onClick=${() => saveSettings({ maxSteps: Math.min(200, (+s.maxSteps || 40) + 5) })}><${Icon} name="plus" size=${17} /></button>
      </div>
    </${Row}>
    <div id="set-budget" data-sec="budget">
      <${Row} title="Per-task spend cap" sub=${`Estimated spend this month: ${money(spent)}`}>
        <div class="money-in"><span>$</span><label for="set-cap" class="sr-only">Spending cap in USD</label><input id="set-cap" inputmode="decimal" value=${cap} onInput=${(e) => setCap(e.target.value)}
          onBlur=${() => { const v = Math.max(0, parseFloat(cap) || 0); saveSettings({ budgetUsd: v }); }} onKeyDown=${(e) => e.key === 'Enter' && e.target.blur()} /></div>
      </${Row}>
    </div>

    <button type="button" class="disclose" onClick=${() => setAdv(!adv)} aria-expanded=${adv}><${Icon} name=${adv ? 'up' : 'down'} size=${15} /> Endpoint & model IDs</button>
    ${adv ? html`<div class="col gap adv">
      <div class="fld"><label for="set-baseurl">API base URL</label>
        <input id="set-baseurl" value=${base} onInput=${(e) => setBase(e.target.value)} onBlur=${() => base.trim() !== (s.baseUrl || '') && saveSettings({ baseUrl: base.trim() })} autocapitalize="off" spellcheck="false" placeholder="https://api.meta.ai/v1" /></div>
      <div class="fld"><label for="set-spark">Muse Spark model ID</label>
        <input id="set-spark" value=${ids.sparkId} onInput=${(e) => setIds({ ...ids, sparkId: e.target.value })} onBlur=${() => saveSettings({ sparkId: ids.sparkId.trim() })} autocapitalize="off" spellcheck="false" /></div>
      <div class="fld"><label for="set-wonder">Muse Wonder model ID</label>
        <input id="set-wonder" value=${ids.wonderId} onInput=${(e) => setIds({ ...ids, wonderId: e.target.value })} onBlur=${() => saveSettings({ wonderId: ids.wonderId.trim() })} autocapitalize="off" spellcheck="false" /></div>
    </div>` : null}
  </${Section}>`;
}

// ---------------------------------------------------------------- phone control
const POLICIES = [
  ['risky', 'Risky actions', 'Confirms before sending, paying, deleting, calling, or touching banking/password apps'],
  ['ask', 'Every action', 'Asks on screen before every tap, keystroke, or app launch'],
  ['auto', 'Autonomous', 'Acts without prompts — use only for trusted routines'],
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
  return html`<${Section} id="phone" icon="hand" title="Phone Control"
      badge=${on ? html`<${Done} label="Active" />` : html`<span class="pill warn">Off</span>`}
      hint="Uses Android Accessibility to inspect UI trees, tap, type, scroll, and launch apps on your behalf.">
    <${Row} title="Accessibility service" sub=${on ? 'Connected. A compact Stop capsule appears whenever OpenMuse acts.' : st.enabledInSettings ? 'Switched on in Settings, waiting for Android to bind — toggle off and on once.' : 'Settings → Accessibility → Installed apps → OpenMuse phone control → On.'}>
      ${on ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('openAccessibilitySettings'); r(); }}>Turn on</button>`}
    </${Row}>
    ${!on ? html`<div class="hint-box">
        <b>Seeing "Restricted setting" on Android 13–15?</b>
        <div class="muted small">Open App info → tap ⋮ (top right) → <i>Allow restricted settings</i>, confirm with your lock screen, then enable OpenMuse in Accessibility.</div>
        <button type="button" class="btn small" onClick=${() => bridge.call('openAppInfo')}><${Icon} name="ext" size=${14} /> Open App info</button>
      </div>` : null}
    ${on && st.stopped ? html`<${Row} tone="warnrow" title="Paused by Stop button" sub="Phone actions are paused until you resume or send a new message.">
      <button type="button" class="btn small primary" onClick=${() => { bridge.call('setPhoneStopped', false); r(); }}>Resume</button></${Row}>` : null}
    <${Row} title="On-screen confirmation" sub=${(POLICIES.find((p) => p[0] === policy) || POLICIES[0])[2]}>
      <${Select} title="Confirm before" value=${policy} options=${POLICIES} onChange=${setPolicy} />
    </${Row}>
    ${log.length ? html`<button type="button" class="disclose" onClick=${() => setShowLog(!showLog)} aria-expanded=${showLog}><${Icon} name=${showLog ? 'up' : 'down'} size=${15} /> Recent phone actions (${log.length})</button>` : null}
    ${showLog ? html`<ul class="actlog">${log.slice(0, 60).map((x, i) => html`<li key=${i}><span class="t">${timeOf(x.time)}</span><span class="w">${x.what || (x.tool || '').replace(/_/g, ' ')}</span>${x.result && x.result !== 'ok' ? html`<span class=${'tag ' + x.result}>${x.result}</span>` : null}</li>`)}</ul>` : null}
  </${Section}>`;
}

// ---------------------------------------------------------------- side button + voice
const LANGS = [['', 'System default'], ['en-IN', 'English (India)'], ['en-US', 'English (US)'], ['en-GB', 'English (UK)'], ['hi-IN', 'Hindi'], ['pa-IN', 'Punjabi'], ['es-ES', 'Spanish'], ['fr-FR', 'French'], ['de-DE', 'German']];

function AssistantSection() {
  const r = useResumeRefresh();
  const [, force] = useState(0);
  useEffect(() => onVoice(() => force((n) => n + 1)), []);
  const isDefault = !!bridge.call('isDefaultAssistant');
  const hasMic = bridge.call('hasMic') !== false;
  const offline = !!bridge.call('offlineSpeechAvailable');
  return html`<${Section} id="assistant" icon="wave" title="Voice & Digital Assistant"
      badge=${isDefault ? html`<${Done} label="Default" />` : null}
      hint="Hold the power/side button or swipe from the corner to summon OpenMuse over any app, speak naturally, and watch it work.">
    <${Row} title="Microphone permission" sub=${hasMic ? 'Granted for voice dictation and the side-button assistant.' : 'Grant now so voice listening starts immediately when you summon the assistant.'}>
      ${hasMic ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('requestMic'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Default digital assistant" sub=${isDefault ? 'OpenMuse is your phone\'s active digital assistant.' : 'Settings → Apps → Default apps → Digital assistant app → OpenMuse.'}>
      ${isDefault ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('openAssistantSettings'); r(); }}>Choose</button>`}
    </${Row}>
    ${!isDefault ? html`<button type="button" class="linkish small" onClick=${() => bridge.call('openDefaultApps')}>Open Default apps settings</button>` : null}
    <${Row} title="Test assistant overlay" sub="Opens the bottom voice card right now (works even before setting as default).">
      <button type="button" class="btn small" onClick=${() => { if (!bridge.call('tryAssistant')) toast('Could not open assistant overlay'); }}>Launch</button>
    </${Row}>
    <div class="sub-h">Speech settings</div>
    <${Row} title="Speech engine" sub=${V.engine === 'device' ? 'On-device offline speech recognizer.' : 'Google Speech Services / Samsung recognizer (streams live words).'}>
      <${Select} title="Speech engine" value=${V.engine} onChange=${(v) => setVoicePref('engine', v)}
        options=${[['phone', 'Platform speech', 'Google Speech Services or Samsung'], ...(offline ? [['device', 'On-device', 'Offline speech recognizer']] : [])]} />
    </${Row}>
    <${Row} title="Language" sub="Used for voice recognition and spoken replies">
      <${Select} title="Speech language" value=${V.lang} options=${LANGS} onChange=${(v) => setVoicePref('lang', v)} />
    </${Row}>
    <${Row} title="Speak answers aloud" sub="Reads responses in Voice Mode and the side-button assistant">
      <${Toggle} on=${V.speakReplies} onChange=${(v) => setVoicePref('speakReplies', v)} label="Speak answers aloud" />
    </${Row}>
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
    if (v && !canDraw && !handsOn) bridge.call('requestOverlay');
    r();
  };
  return html`<${Section} id="bubble" icon="bubble" title="Floating Chat Bubble">
    <${Row} title="Show floating bubble over apps" sub="Draggable quick-chat disc that tucks out of sight whenever OpenMuse taps or takes screenshots.">
      <${Toggle} on=${enabled} onChange=${toggle} label="Floating bubble" />
    </${Row}>
    ${enabled && !canDraw ? html`<${Row} title="Display over other apps" sub=${handsOn ? 'Optional — already drawing through Accessibility.' : 'Required when Phone Control is off.'}>
      <button type="button" class="btn small" onClick=${() => { bridge.call('requestOverlay'); r(); }}>Allow</button></${Row}>` : null}
    ${blocked ? html`<p class="warn small">Allow "Display over other apps" or turn on Phone Control to show the bubble.</p>` : null}
  </${Section}>`;
}

// ---------------------------------------------------------------- background
function BackgroundSection() {
  const r = useResumeRefresh();
  const exempt = !!bridge.call('isBatteryExempt');
  const notif = !!bridge.call('hasNotificationPermission');
  return html`<${Section} id="background" icon="battery" title="Background & Notifications">
    <${Row} title="Unrestricted battery" sub=${exempt ? 'Android won\'t suspend OpenMuse mid-task.' : 'Prevents OEM battery savers from killing multi-step phone tasks.'}>
      ${exempt ? html`<${Done} />` : html`<button type="button" class="btn small" onClick=${() => { bridge.call('requestBatteryExemption'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Task notifications" sub=${notif ? 'Shows live step progress and a Stop action.' : 'Needed to display the live progress & Stop notification.'}>
      ${notif ? html`<${Done} />` : html`<button type="button" class="btn small" onClick=${() => { bridge.call('requestNotificationPermission'); r(); }}>Allow</button>`}
    </${Row}>
  </${Section}>`;
}

// ---------------------------------------------------------------- privacy
function PrivacySection() {
  const st = useStore();
  const s = st.settings || {};
  return html`<${Section} id="privacy" icon="shield" title="Privacy & Security">
    <p class="muted small">Screen elements and screenshots are sent to <code>api.meta.ai</code> <b>only during an active task</b>. Your API key is encrypted with AES-256-GCM in Android Keystore, and conversations stay locally on your phone.</p>
    <${Row} title="Screenshots in banking & password apps" sub=${s.sensitiveScreenshots ? 'Allowed when requested by a task.' : 'Blocked by default — banking and password managers are read as redacted text only.'}>
      <${Toggle} on=${!!s.sensitiveScreenshots} onChange=${(v) => saveSettings({ sensitiveScreenshots: v })} label="Screenshots in banking apps" />
    </${Row}>
  </${Section}>`;
}

// ---------------------------------------------------------------- about
function LogsSheet({ onClose }) {
  const [text] = useState(() => bridge.call('getAppLog') || 'No diagnostic entries yet.');
  return html`<${Sheet} title="Diagnostic Logs" onClose=${onClose} tall
      actions=${html`<button type="button" class="btn small" onClick=${() => { bridge.copy(text); toast('Logs copied'); }}><${Icon} name="copy" size=${14} /> Copy</button>`}>
    <pre class="log full">${text}</pre>
  </${Sheet}>`;
}

function AboutSection() {
  const [logs, setLogs] = useState(false);
  return html`<${Section} id="about" icon="info" title="About OpenMuse">
    <div class="about-row">
      <${BrandMark} size=${22} />
      <div>
        <div class="set-title">OpenMuse ${bridge.call('appVersion') || '0.2.0'}</div>
        <div class="muted small">Direct Meta Model API agent for Android · No Ubuntu / proot</div>
      </div>
    </div>
    <div class="row gap wrap"><button type="button" class="btn small" onClick=${() => setLogs(true)}><${Icon} name="log" size=${14} /> View diagnostic logs</button></div>
    ${logs ? html`<${LogsSheet} onClose=${() => setLogs(false)} />` : null}
  </${Section}>`;
}

export function SetupView() {
  const st = useStore();
  const scroller = useRef();
  const jump = (sec) => {
    const el = document.querySelector(`[data-sec="${sec}"]`);
    if (!el) return;
    el.scrollIntoView({ behavior: 'smooth', block: 'start' });
    el.classList.add('flash');
    setTimeout(() => el.classList.remove('flash'), 1500);
  };
  useEffect(() => {
    if (st.tab !== 'setup') return;
    const sec = localStorage.getItem('muse.setupFocus');
    if (!sec) return;
    localStorage.removeItem('muse.setupFocus');
    setTimeout(() => jump(sec), 70);
  }, [st.tab]);

  return html`<div class="view setup">
    <header class="page-head">
      <div>
        <h1>Setup</h1>
        <p class="page-sub">API key, permissions, voice assistant & safety</p>
      </div>
    </header>
    <div class="scroll pad col gap" ref=${scroller}>
      <${ReadinessGrid} jump=${jump} />
      <${ApiSection} />
      <${PhoneSection} />
      <${AssistantSection} />
      <${BubbleSection} />
      <${BackgroundSection} />
      <${PrivacySection} />
      <${AboutSection} />
    </div>
  </div>`;
}
