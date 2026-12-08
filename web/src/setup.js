// Setup: system readiness overview, Meta Model API (Muse Spark, Muse Wonder &
// Muse Voice Transcribe), Phone Control, Muse Voice & Offline Studio Neural TTS
// (Kokoro-82M / Piper — zero API key), Mobile GPU & 4B On-Device Models
// (Gemma 4 E4B/E2B & Qwen), Floating Bubble, Background Resilience, Privacy & Logs.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, bridge, store, setStore, useStore, toast, loadSettings, saveSettings, useResumeRefresh, money } from './core.js';
import { Icon } from './icons.js';
import { BrandMark } from './workflow-icons.js';
import { Select, Seg, Sheet, Toggle, Done, Spinner } from './ui.js';
import { V, onVoice, setVoicePref, syncVoiceFromSettings } from './voice.js';
import { webglRendererInfo } from './mascot-gl.js';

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
  const gpu = bridge.json('gpuInfo') || { hardwareAccelerated: true, peakHz: 120 };
  const lgpu = store.localGpu || bridge.json('localGpuState') || {};
  const ntts = store.neuralTts || bridge.json('neuralTtsState') || {};
  const voiceSub = !hasMic ? 'Allow mic' : ntts.ready ? 'Kokoro Studio' : hasKey ? 'Muse ASR' : 'Ready';

  const items = [
    ['api', 'key', 'Meta Muse API', hasKey ? (s.keyHint ? 'Key ' + s.keyHint : 'Connected') : 'Add key', hasKey],
    ['phone', 'hand', 'Phone Control', handsOn ? 'Active' : 'Off', handsOn],
    ['assistant', 'wave', 'Voice & TTS', voiceSub, hasMic],
    ['gpu', 'zap', 'Mobile GPU', (gpu.peakHz ? gpu.peakHz + ' Hz · ' : '') + (lgpu.ready ? '4B Ready' : 'Shader On'), true],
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
      hint="Powers Muse Spark, Muse Wonder, and Muse Voice Transcribe (muse-voice-transcribe-1.0) on https://api.meta.ai/v1 — encrypted in Android Keystore.">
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

// ------------------------ Muse Voice Transcribe & Studio Neural TTS (Kokoro-82M)
const LANGS = [
  ['', 'Auto-detect (Hinglish, Indian languages & English)'],
  ['en-IN', 'English (India)'],
  ['hi-IN', 'Hindi / Hinglish (हिन्दी)'],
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
  ['en-US', 'English (US)'],
  ['en-GB', 'English (UK)'],
];

const NEURAL_SPEAKERS = [
  ['hf_alpha', 'Alpha (Indian Female)', 'Warm, natural Hindi, Hinglish & Indian English studio voice'],
  ['hf_beta', 'Beta (Indian Female)', 'Bright, expressive Hindi & Hinglish conversational voice'],
  ['hm_omega', 'Omega (Indian Male)', 'Warm, calm Indian male conversational voice'],
  ['hm_psi', 'Psi (Indian Male)', 'Crisp, clear Indian male assistant voice'],
  ['af_heart', 'Heart (Studio English · F)', 'Flagship Kokoro studio voice — ultra-human warmth'],
  ['af_bella', 'Bella (Studio English · F)', 'Soft, expressive everyday studio voice'],
  ['bf_emma', 'Emma (UK English · F)', 'Clear British studio articulation'],
  ['am_fenrir', 'Fenrir (Studio English · M)', 'Deep, composed male studio voice'],
  ['am_michael', 'Michael (Studio English · M)', 'Friendly conversational male studio voice'],
];

const VOICE_MODES = [
  ['codemix', 'Hinglish & Code-mix', 'Natural mixed Indian + English speech via Muse Voice Transcribe'],
  ['transcribe', 'Native Indic & English', 'Transcribes speech cleanly in its spoken language'],
  ['translate', 'Instant Speech → English', 'Translates non-English spoken turns to English via Mobile GPU'],
];

function AssistantSection() {
  const st = useStore();
  const s = st.settings || {};
  const r = useResumeRefresh();
  const [, force] = useState(0);

  useEffect(() => { syncVoiceFromSettings(s); }, [s.voiceEngine]);
  useEffect(() => onVoice(() => force((n) => n + 1)), []);

  const isDefault = !!bridge.call('isDefaultAssistant');
  const hasMic = bridge.call('hasMic') !== false;
  const offline = !!bridge.call('offlineSpeechAvailable');
  const eng = s.voiceEngine || V.engine || 'auto';
  const ntts = st.neuralTts || bridge.json('neuralTtsState') || { packs: [] };
  const packs = Array.isArray(ntts.packs) ? ntts.packs : [];

  const startVoiceDl = (packId) => {
    const res = bridge.call('downloadNeuralVoice', packId);
    if (res && res !== 'ok') toast(res, 4500);
  };

  const preview = () => {
    const spk = s.neuralSpeaker || 'hf_alpha';
    const sample = spk.startsWith('h')
      ? 'Namaste! Main OpenMuse hoon — aap aaram se Hinglish ya English mein boliye, main sun rahi hoon.'
      : 'Hi! I am OpenMuse, running offline Kokoro studio neural voice right on your phone.';
    bridge.call('previewVoice', sample, V.lang || (spk.startsWith('h') ? 'hi-IN' : 'en-US'), spk);
  };

  return html`<${Section} id="assistant" icon="wave" title="Voice & Digital Assistant"
      badge=${ntts.ready
        ? html`<span class="pill ok"><${Icon} name="check" size=${12} stroke=${2.6} /> Studio Voice</span>`
        : isDefault ? html`<${Done} label="Default" />` : null}
      hint="Speech recognition uses Meta's muse-voice-transcribe-1.0 on api.meta.ai (same Meta API key). Spoken replies run 100% offline with Kokoro-82M Studio Neural TTS — zero extra API key.">
    <${Row} title="Microphone permission" sub=${hasMic ? 'Granted for voice dictation, barge-in, and the side-button assistant.' : 'Grant now so voice listening starts immediately when you summon the assistant.'}>
      ${hasMic ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('requestMic'); r(); }}>Allow</button>`}
    </${Row}>
    <${Row} title="Default digital assistant" sub=${isDefault ? 'OpenMuse is your phone\'s active side-button assistant.' : 'Settings → Apps → Default apps → Digital assistant app → OpenMuse.'}>
      ${isDefault ? html`<${Done} />` : html`<button type="button" class="btn small primary" onClick=${() => { bridge.call('openAssistantSettings'); r(); }}>Choose</button>`}
    </${Row}>
    ${!isDefault ? html`<button type="button" class="linkish small" onClick=${() => bridge.call('openDefaultApps')}>Open Default apps settings</button>` : null}
    <${Row} title="Test assistant overlay" sub="Opens the bottom voice card right now (works even before setting as default).">
      <button type="button" class="btn small" onClick=${() => { if (!bridge.call('tryAssistant')) toast('Could not open assistant overlay'); }}>Launch</button>
    </${Row}>

    <div class="sub-h">Studio Neural Voice Output (100% Offline · Zero API Key)</div>
    ${ntts.message ? html`<div class=${'test-result ' + (ntts.ok === false ? 'bad' : 'ok')} role="status">
      <${Icon} name=${ntts.ok === false ? 'alert' : 'check'} size=${16} />
      <div class="grow">${ntts.message}</div>
    </div>` : null}
    <div class="gpu-models">
      ${packs.map((p) => html`<div key=${p.id} class=${'gpu-mcard' + (p.active ? ' active' : '')}>
        <div class="gpu-mtop">
          <div class="grow">
            <div class="gpu-mtitle">${p.title}</div>
            <div class="gpu-msub">${p.subtitle}</div>
          </div>
          <span class="gpu-msize">${p.approxMb} MB</span>
        </div>
        ${p.downloading ? html`<progress class="dl-prog" max="100" value=${Math.max(3, p.percent || 0)} aria-label=${`Downloading ${p.title}`} />` : null}
        <div class="gpu-macts">
          ${p.downloading
            ? html`<span class="muted small">Downloading & extracting… ${p.percent || 0}%</span>
                <button type="button" class="btn small ghost" onClick=${() => bridge.call('cancelNeuralVoiceDownload')}>Cancel</button>`
            : p.downloaded
              ? html`${p.active
                  ? html`<span class="pill ok"><${Icon} name="check" size=${12} stroke=${2.6} /> Active Voice</span>`
                  : html`<button type="button" class="btn small primary" onClick=${() => bridge.call('selectNeuralVoice', p.id)}>Use voice</button>`}
                  <button type="button" class="btn small" onClick=${preview}><${Icon} name="volume" size=${14} /> Preview</button>
                  <button type="button" class="btn small ghost" onClick=${() => bridge.call('deleteNeuralVoice', p.id)}><${Icon} name="trash" size=${14} /> Delete</button>`
              : html`<button type="button" class="btn small primary" disabled=${!!ntts.downloadingId} onClick=${() => startVoiceDl(p.id)}>
                  <${Icon} name="Download" size=${14} /> Download voice
                </button>`}
        </div>
      </div>`)}
    </div>

    <${Row} title="Studio voice persona" sub="Kokoro-82M speaker for Hindi, Hinglish & English replies (download Kokoro above for studio prosody).">
      <${Select} title="Studio voice persona" value=${s.neuralSpeaker || 'hf_alpha'} onChange=${(v) => saveSettings({ neuralSpeaker: v })} options=${NEURAL_SPEAKERS} />
    </${Row}>
    <div class="row gap wrap">
      <button type="button" class="btn small" onClick=${preview}><${Icon} name="volume" size=${14} /> Preview active voice</button>
    </div>

    <div class="sub-h">Muse Voice Recognition & Human Prosody</div>
    <div class="prosody-chips" aria-label="Active turn-taking features">
      <span class="pchip"><i />Humming filter ("umm / hmm")</span>
      <span class="pchip"><i />Mid-sentence pause hold</span>
      <span class="pchip"><i />"Ek minute" 25s wait</span>
      <span class="pchip"><i />"Ruko / Bas karo" instant stop</span>
      <span class="pchip"><i />"Bas itna hi" natural close</span>
    </div>
    <${Row} title="Recognition engine" sub=${{
      auto: 'Uses Meta Muse Voice Transcribe (api.meta.ai) with your Meta API key, falling back automatically to Platform Speech.',
      muse: 'Always use Meta muse-voice-transcribe-1.0 (POST /v1/asr/transcribe) on api.meta.ai.',
      'local-gpu': 'On-device speech paired with Mobile GPU translation ($0 offline).',
      phone: 'Android Speech Services (Google / OEM recognizer).',
      device: '100% offline system speech recognizer.',
    }[eng] || 'Uses Meta Muse Voice Transcribe with automatic Platform fallback.'}>
      <${Select} title="Recognition engine" value=${eng} onChange=${(v) => setVoicePref('engine', v)}
        options=${[
          ['auto', 'Auto (recommended)', 'Meta Muse Voice Transcribe with seamless Platform fallback'],
          ['muse', 'Muse Voice Transcribe', 'Meta muse-voice-transcribe-1.0 (uses your Meta API key)'],
          ['local-gpu', 'On-Device Local GPU', 'Local speech + Mobile GPU translation'],
          ['phone', 'Platform Speech', 'Google Speech Services or OEM'],
          ...(offline ? [['device', 'On-Device Offline', 'System offline speech recognizer']] : []),
        ]} />
    </${Row}>
    <${Row} title="Recognition mode" sub=${(VOICE_MODES.find((m) => m[0] === (s.voiceMode || 'codemix')) || VOICE_MODES[0])[2]}>
      <${Select} title="Recognition mode" value=${s.voiceMode || 'codemix'} onChange=${(v) => saveSettings({ voiceMode: v })} options=${VOICE_MODES} />
    </${Row}>
    <${Row} title="Language" sub="Auto-detects Hinglish, Indian scripts & English, or bias toward one language.">
      <${Select} title="Speech language" value=${V.lang} options=${LANGS} onChange=${(v) => setVoicePref('lang', v)} />
    </${Row}>
    <${Row} title="Speak-to-interrupt (Barge-in)" sub="Hardware echo-cancelled: talk over OpenMuse while it speaks and it cuts off in <20 ms to listen.">
      <${Toggle} on=${s.bargeIn !== false} onChange=${(v) => saveSettings({ bargeIn: v })} label="Speak to interrupt" />
    </${Row}>
    <${Row} title="Speak answers aloud" sub="Reads responses in Voice Mode and the side-button assistant.">
      <${Toggle} on=${V.speakReplies} onChange=${(v) => setVoicePref('speakReplies', v)} label="Speak answers aloud" />
    </${Row}>
  </${Section}>`;
}

// ------------------------------- Mobile GPU & On-Device 4B Models
function GpuSection() {
  const st = useStore();
  const s = st.settings || {};
  const [gpu] = useState(() => bridge.json('gpuInfo') || { hardwareAccelerated: true, renderer: 'Mobile GPU', pipeline: 'Hardware GPU + WebGL2', peakHz: 120 });
  const [shaderOn, setShaderOn] = useState(() => localStorage.getItem('muse.gpuShader') !== '0');
  const [adv, setAdv] = useState(false);
  const [hfTok, setHfTok] = useState('');
  const [customUrl, setCustomUrl] = useState(s.customLocalGpuUrl || '');
  const [benching, setBenching] = useState(false);

  const lgpu = st.localGpu || bridge.json('localGpuState') || { models: [] };
  useEffect(() => { if (st.localGpu && st.localGpu.message) setBenching(false); }, [st.localGpu && st.localGpu.at]);

  const toggleShader = (on) => {
    setShaderOn(on);
    localStorage.setItem('muse.gpuShader', on ? '1' : '0');
    toast(on ? '120Hz WebGL2 GPU Shader Core enabled' : 'Switched to vector core');
  };

  const startDl = (id) => {
    const res = bridge.call('downloadLocalGpuModel', id, customUrl.trim());
    if (res && res !== 'ok') toast(res, 4500);
  };
  const runBench = () => {
    setBenching(true);
    bridge.call('benchmarkLocalGpu');
    setTimeout(() => setBenching(false), 25000);
  };
  const saveHf = () => {
    const t = hfTok.trim();
    if (!t) return;
    const res = bridge.call('setHfToken', t);
    if (res === 'ok') { setHfTok(''); loadSettings(); toast('Hugging Face token saved in Keystore'); }
    else toast(res || 'Invalid token', 3500);
  };

  const wgl = webglRendererInfo();
  const models = Array.isArray(lgpu.models) ? lgpu.models : [];

  return html`<${Section} id="gpu" icon="zap" title="Mobile GPU & On-Device 4B Models"
      badge=${lgpu.ready
        ? html`<span class="pill ok"><${Icon} name="check" size=${12} stroke=${2.6} /> GPU Ready</span>`
        : html`<span class="pill ok">${gpu.peakHz || 120} Hz GPU</span>`}
      hint="Unlocks peak 120Hz display refresh, native AGSL/WebGL2 shaders, and MediaPipe Backend.GPU on-device 4B / 2B / 1.5B inference.">
    <div class="gpu-banner">
      <div class="gpu-spec">
        <div class="gpu-spec-title">${gpu.renderer || wgl || 'Hardware Mobile GPU'}</div>
        <div class="gpu-spec-sub">${gpu.pipeline || 'AGSL Vulkan/Skia + WebGL2'} · ${gpu.peakHz || 120} Hz${gpu.wideColor ? ' · Display-P3' : ''}${lgpu.deviceRamMb ? ` · ${(lgpu.deviceRamMb / 1024).toFixed(1)} GB RAM` : ''}</div>
      </div>
      ${lgpu.ready ? html`<button type="button" class="btn small" disabled=${benching} onClick=${runBench}>
        ${benching ? html`<${Spinner} size=${14} />` : html`<${Icon} name="zap" size=${14} />`} Benchmark GPU
      </button>` : null}
    </div>

    ${lgpu.message ? html`<div class=${'test-result ' + (lgpu.ok === false ? 'bad' : 'ok')} role="status">
      <${Icon} name=${lgpu.ok === false ? 'alert' : 'check'} size=${16} />
      <div class="grow">${lgpu.message}</div>
    </div>` : null}

    <${Row} title="120Hz GPU shader core" sub="Renders Muse Core & floating ring with native GLSL / AGSL fragment shaders on the mobile GPU.">
      <${Toggle} on=${shaderOn} onChange=${toggleShader} label="120Hz GPU shader core" />
    </${Row}>
    <${Row} title="Prefer On-Device GPU for translation" sub="Runs 22-language Indian & Hinglish translation locally on your phone's GPU ($0 offline).">
      <${Toggle} on=${s.preferLocalGpuTranslate !== false} onChange=${(v) => saveSettings({ preferLocalGpuTranslate: v })} label="Prefer On-Device GPU translation" />
    </${Row}>

    <div class="sub-h">On-Device Mobile GPU Models (MediaPipe Backend.GPU · Public)</div>
    <div class="gpu-note">
      <b>Qwen 4 & 4B GPU Guide:</b> Alibaba's open Qwen 4 release so far is <code>Qwen4-35B-A3B</code> (35B MoE, server scale) — no dense <code>Qwen4-4B</code> checkpoint is published yet. For <b>4B</b> mobile GPU inference right now, <b>Google Gemma 4 E4B (2.8 GB below)</b> and converted <b>Qwen 3.5-4B / Qwen 3-4B</b> bundles are the top verified 4B models.
    </div>
    <div class="gpu-models">
      ${models.map((m) => html`<div key=${m.id} class=${'gpu-mcard' + (m.active ? ' active' : '')}>
        <div class="gpu-mtop">
          <div class="grow">
            <div class="gpu-mtitle">${m.title}</div>
            <div class="gpu-msub">${m.subtitle}</div>
          </div>
          ${m.approxMb ? html`<span class="gpu-msize">${m.approxMb >= 1024 ? (m.approxMb / 1024).toFixed(1) + ' GB' : m.approxMb + ' MB'}</span>` : null}
        </div>
        ${m.id === 'custom-gpu-task' && !m.downloaded ? html`<div class="fld">
          <label for="set-custom-task" class="sr-only">Custom .task HTTPS URL</label>
          <input id="set-custom-task" value=${customUrl} onInput=${(e) => setCustomUrl(e.target.value)}
            onBlur=${() => saveSettings({ customLocalGpuUrl: customUrl.trim() })}
            placeholder="https://…/qwen3.5-4b-q4.task or gemma-3n-audio.task" autocorrect="off" autocapitalize="none" spellcheck="false" />
        </div>` : null}
        ${m.downloading ? html`<progress class="dl-prog" max="100" value=${Math.max(3, m.percent || 0)} aria-label=${`Downloading ${m.title}`} />` : null}
        <div class="gpu-macts">
          ${m.downloading
            ? html`<span class="muted small">Downloading to GPU storage… ${m.percent || 0}%</span>
                <button type="button" class="btn small ghost" onClick=${() => bridge.call('cancelLocalGpuDownload')}>Cancel</button>`
            : m.downloaded
              ? html`${m.active
                  ? html`<span class="pill ok"><${Icon} name="check" size=${12} stroke=${2.6} /> Active on GPU</span>`
                  : html`<button type="button" class="btn small primary" onClick=${() => bridge.call('selectLocalGpuModel', m.id)}>Use on GPU</button>`}
                  <button type="button" class="btn small ghost" onClick=${() => bridge.call('deleteLocalGpuModel', m.id)}><${Icon} name="trash" size=${14} /> Delete</button>`
              : html`<button type="button" class="btn small primary" disabled=${!!lgpu.downloadingId} onClick=${() => startDl(m.id)}>
                  <${Icon} name="Download" size=${14} /> Download to GPU
                </button>`}
        </div>
      </div>`)}
    </div>

    <button type="button" class="disclose" onClick=${() => setAdv(!adv)} aria-expanded=${adv}>
      <${Icon} name=${adv ? 'up' : 'down'} size=${15} /> Optional Hugging Face read token (for private custom URLs)
    </button>
    ${adv ? html`<div class="col gap adv">
      <div class="fld">
        <label for="set-hf-tok">Hugging Face read token ${s.hasHfToken ? `(saved ${s.hfTokenHint})` : '(not needed for Gemma 4 or Qwen above)'}</label>
        <form class="field-row" onSubmit=${(e) => { e.preventDefault(); saveHf(); }}>
          <input id="set-hf-tok" name="hfToken" type="password" value=${hfTok} onInput=${(e) => setHfTok(e.target.value)}
            placeholder=${s.hasHfToken ? 'Paste new hf_… token to replace' : 'hf_…'} autocomplete="off" autocorrect="off" autocapitalize="none" spellcheck="false" />
          <button type="submit" class="btn small primary" disabled=${!hfTok.trim()}>Save</button>
          ${s.hasHfToken ? html`<button type="button" class="btn small ghost" onClick=${() => { bridge.call('clearHfToken'); loadSettings(); toast('HF token removed'); }}>Clear</button>` : null}
        </form>
      </div>
    </div>` : null}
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
    <${Row} title="Show floating bubble over apps" sub="Hardware-GPU AGSL ring disc that tucks out of sight whenever OpenMuse taps or takes screenshots.">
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
    <p class="muted small">Screen elements, screenshots, and Muse Voice audio are sent to <code>api.meta.ai</code> <b>only during an active turn</b>. Your Meta API key is encrypted with AES-256-GCM in Android Keystore, Kokoro-82M Neural TTS and Gemma 4 / Qwen GPU models run 100% locally on your phone, and conversations stay on-device.</p>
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
        <div class="set-title">OpenMuse ${bridge.call('appVersion') || '0.4.0'}</div>
        <div class="muted small">Meta Muse API & Muse Voice · Offline Kokoro-82M Studio Neural TTS · 120Hz Mobile GPU & 4B Local Models</div>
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
        <p class="page-sub">Muse API, Kokoro studio neural voice, 4B mobile GPU & permissions</p>
      </div>
    </header>
    <div class="scroll pad col gap" ref=${scroller}>
      <${ReadinessGrid} jump=${jump} />
      <${ApiSection} />
      <${PhoneSection} />
      <${AssistantSection} />
      <${GpuSection} />
      <${BubbleSection} />
      <${BackgroundSection} />
      <${PrivacySection} />
      <${AboutSection} />
    </div>
  </div>`;
}
