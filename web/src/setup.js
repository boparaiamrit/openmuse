// Simplified, zero-clutter Setup for OpenMuse v0.5:
//   1. Meta Model API (Muse Spark, Muse Wonder & Muse Voice Transcribe)
//   2. Indian Voice & Side-Button Assistant (Built-in offline Indian Neural Voice out-of-the-box + optional Studio HD upgrade)
//   3. Phone Control (Android Accessibility & safety confirmation)
//   4. Floating Bubble, Background, Privacy & Diagnostic Logs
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

// Top at-a-glance readiness tiles (scrolls inside Setup scroller — never shifts root document).
function ReadinessGrid({ jump }) {
  useResumeRefresh(3000);
  const s = store.settings || {};
  const hasKey = !!s.hasKey;
  const handsOn = !!bridge.call('phoneControlOn');
  const hasMic = bridge.call('hasMic') !== false;
  const isDefault = !!bridge.call('isDefaultAssistant');
  const ntts = store.neuralTts || bridge.json('neuralTtsState') || { ready: true, builtinReady: true };
  const voiceOk = !!(ntts.ready || ntts.builtinReady);
  const voiceSub = ntts.hdInstalled && ntts.activePackId === 'kokoro-multilang-int8'
    ? 'Studio HD Ready'
    : voiceOk ? 'Built-in Offline' : (hasMic ? 'System TTS' : 'Allow mic');

  const items = [
    ['api', 'key', 'Meta Muse API', hasKey ? (s.keyHint ? 'Key ' + s.keyHint : 'Connected') : 'Add key', hasKey],
    ['assistant', 'volume', 'Indian Voice', voiceSub, voiceOk],
    ['phone', 'hand', 'Phone Control', handsOn ? 'Active' : 'Off', handsOn],
    ['assistant', 'wave', 'Side Assistant', isDefault ? 'Default' : (hasMic ? 'Ready' : 'Allow mic'), isDefault || hasMic],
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
  const [ids, setIds] = useState({
    sparkId: s.sparkId || 'muse-spark-1.3',
    wonderId: s.wonderId || 'muse-wonder-1.0',
    voiceId: s.voiceId || 'muse-voice-transcribe-1.0',
  });
  const [cap, setCap] = useState(s.budgetUsd != null ? String(s.budgetUsd) : '');
  const m = st.models;

  useEffect(() => { setBase(s.baseUrl || ''); }, [s.baseUrl]);
  useEffect(() => {
    setIds({
      sparkId: s.sparkId || 'muse-spark-1.3',
      wonderId: s.wonderId || 'muse-wonder-1.0',
      voiceId: s.voiceId || 'muse-voice-transcribe-1.0',
    });
  }, [s.sparkId, s.wonderId, s.voiceId]);
  useEffect(() => { setCap(s.budgetUsd != null ? String(s.budgetUsd) : ''); }, [s.budgetUsd]);
  useEffect(() => {
    if (!m || !m.ok) return;
    setTesting(false);
    const patch = {};
    if (m.spark && m.spark !== s.sparkId) patch.sparkId = m.spark;
    if (m.wonder && m.wonder !== s.wonderId) patch.wonderId = m.wonder;
    if (m.voice && m.voice !== s.voiceId) patch.voiceId = m.voice;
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
      hint="Powers Chat, Phone Control, and Live Translate via Muse Spark & Muse Wonder — encrypted in Android Keystore.">
    ${src ? html`<div class="muted small">Stored in: <b>${src}</b></div>` : null}
    <form class="field-row" onSubmit=${(e) => { e.preventDefault(); save(); }}>
      <div class="input-wrap">
        <label for="set-api-key" class="sr-only">Meta API key</label>
        <input id="set-api-key" name="metaApiKey" type=${show ? 'text' : 'password'} placeholder=${s.hasKey ? 'Paste a new key to replace…' : 'Paste your Meta API key…'} value=${key}
          onInput=${(e) => setKey(e.target.value)} autocomplete="off" autocorrect="off" autocapitalize="none" spellcheck="false" />
        <button type="button" class="icon-btn in" aria-pressed=${show} aria-label=${show ? 'Hide key' : 'Show key'} onClick=${() => setShow(!show)}><${Icon} name=${show ? 'eyeOff' : 'eye'} size=${17} /></button>
      </div>
      <button type="submit" class="btn primary" disabled=${!key.trim()}>Save</button>
    </form>
    <div class="row gap wrap">
      <button type="button" class="btn small" disabled=${!s.hasKey || testing} onClick=${test}>${testing ? html`<${Spinner} size=${14} />` : html`<${Icon} name="zap" size=${14} />`} Verify connection</button>
      ${s.keySource === 'app' ? html`<button type="button" class="btn small ghost" onClick=${() => { bridge.call('clearApiKey'); loadSettings(); toast('Key removed'); }}><${Icon} name="trash" size=${14} /> Remove</button>` : null}
    </div>
    ${m && !testing ? html`<div class=${'test-result ' + (m.ok ? 'ok' : 'bad')} role="status">
      <${Icon} name=${m.ok ? 'check' : 'alert'} size=${16} />
      <div class="grow"><div>${m.message || (m.ok ? 'Connected.' : 'Connection failed.')}</div>
        ${m.ok && m.models && m.models.length ? html`<div class="model-chips">${m.models.slice(0, 12).map((x) => html`<span key=${x} class="mchip">${x}</span>`)}</div>` : null}</div>
    </div>` : null}

    <${Row} title="Model" sub=${{
      spark: 'Muse Spark: fast multimodal reasoning for everyday tasks & instant translation.',
      wonder: 'Muse Wonder: deep reasoning for complex multi-app workflows.',
      auto: 'Auto: starts fast on Muse Spark and escalates to Muse Wonder when needed.',
    }[s.model || 'auto']} />
    <${Seg} class="wide" label="Default model" value=${s.model || 'auto'} onChange=${(v) => saveSettings({ model: v })} options=${[['spark', 'Spark'], ['wonder', 'Wonder'], ['auto', 'Auto']]} />

    <button type="button" class="disclose" onClick=${() => setAdv(!adv)} aria-expanded=${adv}>
      <${Icon} name=${adv ? 'up' : 'down'} size=${15} /> Advanced limits & model IDs
    </button>
    ${adv ? html`<div class="col gap adv">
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
      <div class="fld"><label for="set-baseurl">API base URL</label>
        <input id="set-baseurl" value=${base} onInput=${(e) => setBase(e.target.value)} onBlur=${() => base.trim() !== (s.baseUrl || '') && saveSettings({ baseUrl: base.trim() })} autocorrect="off" autocapitalize="none" spellcheck="false" placeholder="https://api.meta.ai/v1" /></div>
      <div class="fld"><label for="set-spark">Muse Spark model ID</label>
        <input id="set-spark" value=${ids.sparkId} onInput=${(e) => setIds({ ...ids, sparkId: e.target.value })} onBlur=${() => saveSettings({ sparkId: ids.sparkId.trim() })} autocorrect="off" autocapitalize="none" spellcheck="false" /></div>
      <div class="fld"><label for="set-wonder">Muse Wonder model ID</label>
        <input id="set-wonder" value=${ids.wonderId} onInput=${(e) => setIds({ ...ids, wonderId: e.target.value })} onBlur=${() => saveSettings({ wonderId: ids.wonderId.trim() })} autocorrect="off" autocapitalize="none" spellcheck="false" /></div>
      <div class="fld"><label for="set-voiceid">Muse Voice Transcribe model ID</label>
        <input id="set-voiceid" value=${ids.voiceId} onInput=${(e) => setIds({ ...ids, voiceId: e.target.value })} onBlur=${() => saveSettings({ voiceId: ids.voiceId.trim() })} autocorrect="off" autocapitalize="none" spellcheck="false" /></div>
    </div>` : null}
  </${Section}>`;
}

// ------------------------ Built-in Indian Neural Voice & Digital Assistant
const LANGS = [
  ['', 'Auto-detect (Hinglish, Indian languages & English)'],
  ['hi-IN', 'Hindi / Hinglish (हिन्दी)'],
  ['en-IN', 'English (India)'],
  ['pa-IN', 'Punjabi (ਪੰਜਾਬੀ)'],
  ['ta-IN', 'Tamil (தமிழ்)'],
  ['te-IN', 'Telugu (తెలుగు)'],
  ['bn-IN', 'Bengali (বাংলা)'],
  ['mr-IN', 'Marathi (मराठी)'],
  ['gu-IN', 'Gujarati (ગુજરાતી)'],
  ['kn-IN', 'Kannada (ಕನ್ನಡ)'],
  ['ml-IN', 'Malayalam (മലയാളം)'],
  ['od-IN', 'Odia (ଓଡ଼ିଆ)'],
  ['as-IN', 'Assamese (অসমীয়া)'],
  ['ur-IN', 'Urdu (اردو)'],
];

const NEURAL_SPEAKERS = [
  ['hf_alpha', 'Alpha (Indian Female)', 'Warm Hindi, Hinglish & Indian English studio voice'],
  ['hf_beta', 'Beta (Indian Female)', 'Bright expressive Hindi & Hinglish voice'],
  ['hm_omega', 'Omega (Indian Male)', 'Warm calm Indian male voice'],
  ['hm_psi', 'Psi (Indian Male)', 'Crisp clear Indian male voice'],
  ['af_heart', 'Heart (Studio English · F)', 'Flagship warm studio English voice'],
  ['af_bella', 'Bella (Studio English · F)', 'Soft expressive English voice'],
  ['bf_emma', 'Emma (UK English · F)', 'Clear British studio voice'],
  ['am_fenrir', 'Fenrir (Studio English · M)', 'Deep calm male English voice'],
  ['am_michael', 'Michael (Studio English · M)', 'Friendly male English voice'],
];

function AssistantSection() {
  const st = useStore();
  const s = st.settings || {};
  const r = useResumeRefresh();
  const [, force] = useState(0);

  useEffect(() => onVoice(() => force((n) => n + 1)), []);

  const isDefault = !!bridge.call('isDefaultAssistant');
  const hasMic = bridge.call('hasMic') !== false;
  const ntts = st.neuralTts || bridge.json('neuralTtsState') || {
    supported: true,
    ready: true,
    builtinReady: true,
    hdInstalled: false,
    activePackId: 'builtin-indian',
    activeLabel: 'Priyamvada · Built-in Indian Neural Voice',
  };
  const usingHd = ntts.hdInstalled && ntts.activePackId === 'kokoro-multilang-int8';

  const preview = () => {
    const spk = s.neuralSpeaker || 'hf_alpha';
    const sample = usingHd && !spk.startsWith('h')
      ? 'Hi! I am OpenMuse, speaking with offline studio neural voice right on your phone.'
      : 'नमस्ते! मैं ओपनम्यूज़ हूँ — आप आराम से हिन्दी, हिंग्लिश या English में बोलिए, मैं सुन रही हूँ।';
    bridge.call('previewVoice', sample, usingHd && !spk.startsWith('h') ? 'en-IN' : 'hi-IN', spk);
  };

  const startHdDl = () => {
    const res = bridge.call('downloadHdVoices');
    if (res && res !== 'ok') toast(res, 4500);
  };

  return html`<${Section} id="assistant" icon="volume" title="Indian Voice & Assistant"
      badge=${ntts.ready !== false
        ? html`<span class="pill ok"><${Icon} name="check" size=${12} stroke=${2.6} /> Offline Neural</span>`
        : null}
      hint="Natural Indian neural voice is bundled inside OpenMuse and works 100% offline right out of the box — zero downloads or extra API keys needed.">
    <div class="gpu-banner">
      <div class="gpu-spec">
        <div class="gpu-spec-title">${ntts.activeLabel || 'Priyamvada · Built-in Indian Neural Voice'}</div>
        <div class="gpu-spec-sub">100% Offline ONNX Neural Voice · Hindi, Hinglish & Indian English</div>
      </div>
      <button type="button" class="btn small primary" onClick=${preview}>
        <${Icon} name="volume" size=${14} /> Preview Voice
      </button>
    </div>

    ${ntts.message ? html`<div class=${'test-result ' + (ntts.ok === false ? 'bad' : 'ok')} role="status">
      <${Icon} name=${ntts.ok === false ? 'alert' : 'check'} size=${16} />
      <div class="grow">${ntts.message}</div>
    </div>` : null}

    <${Row} title="Speech language" sub="Auto-detects Hindi, Hinglish, Indian scripts & English.">
      <${Select} title="Speech language" value=${V.lang} options=${LANGS} onChange=${(v) => setVoicePref('lang', v)} />
    </${Row}>
    <${Row} title="Speak answers aloud" sub="Reads answers aloud in Live Translate, Voice Mode, and the side-button assistant.">
      <${Toggle} on=${V.speakReplies} onChange=${(v) => setVoicePref('speakReplies', v)} label="Speak answers aloud" />
    </${Row}>
    <${Row} title="Speak-to-interrupt (Barge-in)" sub="Talk over OpenMuse while it speaks and it stops immediately to listen.">
      <${Toggle} on=${s.bargeIn !== false} onChange=${(v) => saveSettings({ bargeIn: v })} label="Speak to interrupt" />
    </${Row}>
    <${Row} title="Microphone permission" sub=${hasMic ? 'Granted for Live Translate, Voice Mode, and the side-button assistant.' : 'Allow the microphone so voice listening starts immediately.'}>
      ${hasMic ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('requestMic'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Side-button Digital Assistant" sub=${isDefault ? 'Hold your phone\'s power/side button anywhere to talk to OpenMuse.' : 'Set OpenMuse as your phone\'s default digital assistant.'}>
      <div class="row gap-xs">
        <button type="button" class="btn small" onClick=${() => { if (!bridge.call('tryAssistant')) toast('Could not open assistant overlay'); }}>Test</button>
        ${isDefault ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('openAssistantSettings'); r(); }}>Set default</button>`}
      </div>
    </${Row}>

    <div class="gpu-mcard">
      <div class="gpu-mtop">
        <div class="grow">
          <div class="gpu-mtitle">Optional: Kokoro-82M Studio HD Voices</div>
          <div class="gpu-msub">Adds 9 multi-speaker Hindi & English studio voices (Alpha, Beta, Omega, Psi, Heart, Fenrir). Built-in Indian voice already works without this.</div>
        </div>
        <span class="gpu-msize">126 MB</span>
      </div>
      ${ntts.downloadingHd ? html`<progress class="dl-prog" max="100" value=${Math.max(3, ntts.downloadPercent || 0)} aria-label="Downloading Studio HD Voices" />` : null}
      <div class="gpu-macts">
        ${ntts.downloadingHd
          ? html`<span class="muted small">Downloading & unpacking… ${ntts.downloadPercent || 0}%</span>
              <button type="button" class="btn small ghost" onClick=${() => bridge.call('cancelNeuralVoiceDownload')}>Cancel</button>`
          : ntts.hdInstalled
            ? html`
                <button type="button" class=${'btn small ' + (usingHd ? 'primary' : '')} onClick=${() => bridge.call('selectNeuralVoice', 'kokoro-multilang-int8')}>Studio HD</button>
                <button type="button" class=${'btn small ' + (!usingHd ? 'primary' : '')} onClick=${() => bridge.call('selectNeuralVoice', 'builtin-indian')}>Built-in Indian</button>
                <button type="button" class="btn small ghost" onClick=${() => bridge.call('deleteHdVoices')}><${Icon} name="trash" size=${14} /> Remove HD</button>`
            : html`<button type="button" class="btn small" onClick=${startHdDl}>
                <${Icon} name="Download" size=${14} /> Download Studio HD Voices
              </button>`}
      </div>
      ${usingHd ? html`<${Row} title="Studio voice persona" sub="Choose your preferred Indian or English studio speaker.">
        <${Select} title="Studio voice persona" value=${s.neuralSpeaker || 'hf_alpha'} onChange=${(v) => saveSettings({ neuralSpeaker: v })} options=${NEURAL_SPEAKERS} />
      </${Row}>` : null}
    </div>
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
      hint="Lets OpenMuse read screens, tap, type, scroll, and operate apps on your phone when you ask.">
    <${Row} title="Accessibility service" sub=${on ? 'Connected. A compact Stop pill appears whenever OpenMuse acts.' : st.enabledInSettings ? 'Switched on in Settings, waiting for Android to bind — toggle off and on once.' : 'Settings → Accessibility → Installed apps → OpenMuse phone control → On.'}>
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

// --------------------------------------- Bubble, Background, Privacy & About
function LogsSheet({ onClose }) {
  const [text] = useState(() => bridge.call('getAppLog') || 'No diagnostic entries yet.');
  return html`<${Sheet} title="Diagnostic Logs" onClose=${onClose} tall
      actions=${html`<button type="button" class="btn small" onClick=${() => { bridge.copy(text); toast('Logs copied'); }}><${Icon} name="copy" size=${14} /> Copy</button>`}>
    <pre class="log full">${text}</pre>
  </${Sheet}>`;
}

function SystemSection() {
  const st = useStore();
  const s = st.settings || {};
  const r = useResumeRefresh();
  const [logs, setLogs] = useState(false);

  const bubbleOn = !!bridge.call('bubbleEnabled');
  const canDraw = !!bridge.call('canDrawOverlays');
  const handsOn = !!bridge.call('phoneControlOn');
  const exempt = !!bridge.call('isBatteryExempt');
  const notif = !!bridge.call('hasNotificationPermission');

  const toggleBubble = (v) => {
    bridge.call('setBubbleEnabled', v);
    if (v && !canDraw && !handsOn) bridge.call('requestOverlay');
    r();
  };

  return html`<${Section} id="system" icon="shield" title="Bubble, Background & Privacy">
    <${Row} title="Floating chat bubble" sub="Quick chat disc over other apps that tucks aside during taps & screenshots.">
      <${Toggle} on=${bubbleOn} onChange=${toggleBubble} label="Floating bubble" />
    </${Row}>
    ${bubbleOn && !canDraw && !handsOn ? html`<${Row} title="Display over other apps" sub="Required to show the floating bubble when Phone Control is off.">
      <button type="button" class="btn small" onClick=${() => { bridge.call('requestOverlay'); r(); }}>Allow</button>
    </${Row}>` : null}
    <${Row} title="Unrestricted battery" sub=${exempt ? 'Android won\'t suspend OpenMuse mid-task.' : 'Prevents battery savers from stopping multi-step phone tasks.'}>
      ${exempt ? html`<${Done} />` : html`<button type="button" class="btn small" onClick=${() => { bridge.call('requestBatteryExemption'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Task notifications" sub=${notif ? 'Shows live step progress and a Stop button.' : 'Displays live step progress & Stop notification.'}>
      ${notif ? html`<${Done} />` : html`<button type="button" class="btn small" onClick=${() => { bridge.call('requestNotificationPermission'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Screenshots in banking & password apps" sub=${s.sensitiveScreenshots ? 'Allowed when requested by a task.' : 'Blocked by default — banking and password managers stay protected.'}>
      <${Toggle} on=${!!s.sensitiveScreenshots} onChange=${(v) => saveSettings({ sensitiveScreenshots: v })} label="Screenshots in banking apps" />
    </${Row}>
    <div class="set-row">
      <div class="about-row grow">
        <${BrandMark} size=${22} />
        <div>
          <div class="set-title">OpenMuse ${bridge.call('appVersion') || '0.5.0'}</div>
          <div class="muted small">Meta Muse API · Live Indian ⇄ English Translate · Built-in Offline Indian Neural Voice</div>
        </div>
      </div>
      <button type="button" class="btn small" onClick=${() => setLogs(true)}><${Icon} name="log" size=${14} /> Logs</button>
    </div>
    ${logs ? html`<${LogsSheet} onClose=${() => setLogs(false)} />` : null}
  </${Section}>`;
}

export function SetupView() {
  const st = useStore();
  const scroller = useRef();
  const jump = (sec) => {
    const box = scroller.current;
    const el = box && box.querySelector(`[data-sec="${sec}"]`);
    if (!box || !el) return;
    const boxRect = box.getBoundingClientRect();
    const elRect = el.getBoundingClientRect();
    const top = Math.max(0, box.scrollTop + (elRect.top - boxRect.top) - 12);
    box.scrollTo({ top, behavior: 'smooth' });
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
        <p class="page-sub">Meta Muse API, built-in Indian voice & phone permissions</p>
      </div>
    </header>
    <div class="scroll pad col gap" ref=${scroller}>
      <${ReadinessGrid} jump=${jump} />
      <${ApiSection} />
      <${AssistantSection} />
      <${PhoneSection} />
      <${SystemSection} />
    </div>
  </div>`;
}
