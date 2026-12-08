// Live Real-Time Bilingual Indian ⇄ English Voice & Text Interpreter.
// Streams partial words as you speak, streams Muse Spark translation live in
// front of you, and speaks aloud via built-in offline Indian Neural TTS.
import { useEffect, useRef, useState } from 'preact/hooks';
import { html, bridge, useStore, setStore, saveSettings, onMuse, toast } from './core.js';
import { Icon } from './icons.js';
import { Mascot } from './mascot.js';
import { Select, Spinner } from './ui.js';
import { V, onVoice, startListening, stopListening, cancelListening, speak, stopSpeaking, speakable } from './voice.js';
import { editInComposer } from './chat.js';

export const INDIAN_LANGS = [
  ['hi-IN', 'Hindi / Hinglish (हिन्दी)', 'Everyday spoken Hindi & Hinglish'],
  ['pa-IN', 'Punjabi (ਪੰਜਾਬੀ)', 'Natural spoken Punjabi'],
  ['ta-IN', 'Tamil (தமிழ்)', 'Natural spoken Tamil'],
  ['te-IN', 'Telugu (తెలుగు)', 'Natural spoken Telugu'],
  ['bn-IN', 'Bengali (বাংলা)', 'Natural spoken Bengali'],
  ['mr-IN', 'Marathi (मराठी)', 'Natural spoken Marathi'],
  ['gu-IN', 'Gujarati (ગુજરાતી)', 'Natural spoken Gujarati'],
  ['kn-IN', 'Kannada (ಕನ್ನಡ)', 'Natural spoken Kannada'],
  ['ml-IN', 'Malayalam (മലയാളം)', 'Natural spoken Malayalam'],
  ['od-IN', 'Odia (ଓଡ଼ିଆ)', 'Natural spoken Odia'],
  ['as-IN', 'Assamese (অসমীয়া)', 'Natural spoken Assamese'],
  ['ur-IN', 'Urdu (اردو)', 'Natural spoken Urdu'],
];

const LANG_LABEL = {
  'en-IN': 'English',
  'en-US': 'English',
  'en-GB': 'English',
  'hi-IN': 'Hindi',
  'pa-IN': 'Punjabi',
  'ta-IN': 'Tamil',
  'te-IN': 'Telugu',
  'bn-IN': 'Bengali',
  'mr-IN': 'Marathi',
  'gu-IN': 'Gujarati',
  'kn-IN': 'Kannada',
  'ml-IN': 'Malayalam',
  'od-IN': 'Odia',
  'as-IN': 'Assamese',
  'ur-IN': 'Urdu',
};

const SAMPLES = [
  { label: 'Hindi → English', text: 'मम्मी को बोलो मैं 10 मिनट में घर पहुँच रहा हूँ।' },
  { label: 'English → Indian', text: 'Where is the nearest metro station and how much is the ticket?' },
  { label: 'Hinglish → English', text: 'Bhaiya, mera order kab tak deliver hoga? Thoda jaldi kar do.' },
];

let reqSeq = 1;

export function TranslateView() {
  const st = useStore();
  const s = st.settings || {};
  const partner = s.translateLang || 'hi-IN';
  const partnerShort = LANG_LABEL[partner] || 'Hindi';

  // 'auto' (2-way auto-detect) | 'to-en' (Indian -> English) | 'to-ind' (English -> Indian)
  const [dir, setDir] = useState('auto');
  const [autoSpeak, setAutoSpeak] = useState(() => localStorage.getItem('muse.trSpeak') !== '0');
  const [continuous, setContinuous] = useState(false);
  const [draft, setDraft] = useState('');
  const [partial, setPartial] = useState('');
  const [turns, setTurns] = useState([]);
  const [live, setLive] = useState(null); // { reqId, source, translated, sourceLang, targetLang, streaming }
  const [, forceVoice] = useState(0);

  const feedRef = useRef(null);
  const liveRef = useRef(null);
  const autoSpeakRef = useRef(autoSpeak);
  const continuousRef = useRef(continuous);
  const dirRef = useRef(dir);
  const partnerRef = useRef(partner);
  liveRef.current = live;
  autoSpeakRef.current = autoSpeak;
  continuousRef.current = continuous;
  dirRef.current = dir;
  partnerRef.current = partner;

  useEffect(() => onVoice(() => forceVoice((n) => n + 1)), []);

  const scrollBottom = () => {
    const el = feedRef.current;
    if (el) requestAnimationFrame(() => { el.scrollTop = el.scrollHeight; });
  };

  const runTranslate = (rawText) => {
    const clean = (rawText || '').trim();
    if (!clean) return;
    stopSpeaking();
    const reqId = 'tr' + (reqSeq++) + '_' + Date.now().toString(36);
    const d = dirRef.current;
    const p = partnerRef.current;
    const srcLang = d === 'to-en' ? p : d === 'to-ind' ? 'en-IN' : 'auto';
    const tgtLang = d === 'to-en' ? 'en-IN' : p;

    const next = {
      reqId,
      source: clean,
      translated: '',
      sourceLang: srcLang === 'auto' ? '' : srcLang,
      targetLang: tgtLang,
      streaming: true,
    };
    setLive(next);
    setPartial('');
    scrollBottom();
    bridge.call('translateLive', reqId, clean, srcLang, tgtLang);
  };

  const beginListen = (followup = false) => {
    stopSpeaking();
    if (liveRef.current && liveRef.current.streaming) {
      bridge.call('stopTranslate');
      setLive(null);
    }
    const d = dirRef.current;
    const p = partnerRef.current;
    const listenLang = d === 'to-en' ? p : d === 'to-ind' ? 'en-IN' : '';
    setPartial('');
    startListening({
      lang: listenLang,
      followup,
      onPartial: (txt) => {
        setPartial(txt || '');
        scrollBottom();
      },
      onFinal: (txt, errReason, analysis) => {
        setPartial('');
        if (!txt) {
          if (errReason && errReason !== 'silence' && errReason !== 'permission') {
            setContinuous(false);
          }
          return;
        }
        if (analysis && (analysis.intent === 'stop_now' || analysis.intent === 'end_conversation')) {
          setContinuous(false);
          stopSpeaking();
          return;
        }
        runTranslate(txt);
      },
    });
  };

  useEffect(() => onMuse((ev) => {
    if (!ev || !ev.reqId) return;
    const cur = liveRef.current;
    if (!cur || cur.reqId !== ev.reqId) return;

    if (ev.type === 'translate-start') {
      setLive((prev) => prev && prev.reqId === ev.reqId
        ? { ...prev, sourceLang: ev.sourceLang || prev.sourceLang, targetLang: ev.targetLang || prev.targetLang }
        : prev);
    } else if (ev.type === 'translate-delta') {
      setLive((prev) => prev && prev.reqId === ev.reqId
        ? {
          ...prev,
          translated: prev.translated + (ev.delta || ''),
          sourceLang: ev.sourceLang || prev.sourceLang,
          targetLang: ev.targetLang || prev.targetLang,
        }
        : prev);
      scrollBottom();
    } else if (ev.type === 'translate-done') {
      const doneTurn = {
        id: ev.reqId,
        source: cur.source,
        translated: ev.ok ? (ev.text || cur.translated) : '',
        error: ev.ok ? '' : (ev.error || 'Translation failed.'),
        code: ev.code || '',
        sourceLang: ev.sourceLang || cur.sourceLang || 'hi-IN',
        targetLang: ev.targetLang || cur.targetLang || 'en-IN',
      };
      setLive(null);
      setTurns((prev) => [...prev.slice(-29), doneTurn]);
      scrollBottom();

      if (ev.ok && doneTurn.translated && autoSpeakRef.current) {
        const resumeIfCont = () => {
          if (continuousRef.current && st.tab === 'translate') beginListen(true);
        };
        speak(speakable(doneTurn.translated), resumeIfCont, resumeIfCont, doneTurn.targetLang);
      } else if (ev.ok && continuousRef.current && st.tab === 'translate') {
        beginListen(true);
      }
    }
  }), [st.tab]);

  // Pause active listening if user leaves the Translate tab
  useEffect(() => {
    if (st.tab !== 'translate') {
      if (continuous) setContinuous(false);
      if (V.listening) cancelListening();
    }
  }, [st.tab]);

  const toggleAutoSpeak = () => {
    const next = !autoSpeak;
    setAutoSpeak(next);
    localStorage.setItem('muse.trSpeak', next ? '1' : '0');
    if (!next && V.speaking) stopSpeaking();
  };

  const submitDraft = (e) => {
    if (e) e.preventDefault();
    const t = draft.trim();
    if (!t) return;
    setDraft('');
    runTranslate(t);
  };

  const mascotState = V.listening
    ? 'listening'
    : (live && live.streaming)
      ? 'thinking'
      : V.speaking
        ? 'speaking'
        : 'idle';

  return html`<div class="view translate">
    <header class="page-head tr-head">
      <div>
        <h1>Live Translate</h1>
        <p class="page-sub">Real-time ${partnerShort} ⇄ English voice & spoken neural output</p>
      </div>
      <div class="row gap-xs">
        <button type="button" class=${'tr-pill' + (autoSpeak ? ' on' : '')} aria-pressed=${autoSpeak}
            onClick=${toggleAutoSpeak} title="Speak translations aloud">
          <${Icon} name=${autoSpeak ? 'volume' : 'mute'} size=${15} />
          <span>${autoSpeak ? 'Voice On' : 'Muted'}</span>
        </button>
        ${turns.length > 0 ? html`<button type="button" class="icon-btn" aria-label="Clear translations"
            onClick=${() => { stopSpeaking(); setTurns([]); setLive(null); }}>
          <${Icon} name="trash" size=${17} />
        </button>` : null}
      </div>
    </header>

    <div class="tr-bar">
      <div class="tr-lang-pick">
        <${Select} title="Indian language" value=${partner}
          onChange=${(v) => saveSettings({ translateLang: v })}
          options=${INDIAN_LANGS} />
      </div>
      <div class="tr-dirs" role="group" aria-label="Translation direction">
        <button type="button" class=${dir === 'auto' ? 'on' : ''} onClick=${() => setDir('auto')}>⇄ Auto</button>
        <button type="button" class=${dir === 'to-en' ? 'on' : ''} onClick=${() => setDir('to-en')}>${partnerShort} → EN</button>
        <button type="button" class=${dir === 'to-ind' ? 'on' : ''} onClick=${() => setDir('to-ind')}>EN → ${partnerShort}</button>
      </div>
    </div>

    <div class="scroll tr-feed" ref=${feedRef}>
      ${turns.length === 0 && !live && !V.listening ? html`<div class="tr-empty">
        <${Mascot} state=${mascotState} level=${Math.round(V.level * 100)} size=${56} />
        <h2>Speak naturally in ${partnerShort}, Hinglish, or English</h2>
        <p class="muted small">OpenMuse detects who is speaking, streams the translation live right here, and speaks it aloud with built-in offline Indian Neural Voice.</p>
        <div class="tr-samples">
          <div class="sub-h">Tap a phrase to test live right now</div>
          ${SAMPLES.map((sp, i) => html`<button type="button" key=${i} class="tr-sample" onClick=${() => runTranslate(sp.text)}>
            <span class="tr-s-tag">${sp.label}</span>
            <span class="tr-s-txt">${sp.text}</span>
          </button>`)}
        </div>
      </div>` : null}

      ${turns.map((item) => html`<article key=${item.id} class="tr-card">
        <div class="tr-meta">
          <span class="tr-dir-badge">${LANG_LABEL[item.sourceLang] || item.sourceLang} → ${LANG_LABEL[item.targetLang] || item.targetLang}</span>
          <button type="button" class="tr-mini-act" onClick=${() => speak(speakable(item.source), null, null, item.sourceLang)} aria-label="Speak original">
            <${Icon} name="volume" size=${13} /> Hear original
          </button>
        </div>
        <div class="tr-src">${item.source}</div>
        ${item.error
          ? html`<div class="tr-err">
              <${Icon} name="alert" size=${16} />
              <div class="grow">
                <div>${item.error}</div>
                <div class="row gap wrap" style="margin-top:8px">
                  ${item.code === 'no_key' ? html`<button type="button" class="btn small primary" onClick=${() => { localStorage.setItem('muse.setupFocus', 'api'); setStore({ tab: 'setup' }); }}>
                    <${Icon} name="key" size=${14} /> Add Meta API Key
                  </button>` : null}
                  <button type="button" class="btn small" onClick=${() => bridge.call('previewVoice', item.source, item.sourceLang || 'hi-IN', '')}>
                    <${Icon} name="volume" size=${14} /> Speak with Offline Indian Voice
                  </button>
                </div>
              </div>
            </div>`
          : html`<div class="tr-out">${item.translated}</div>
            <div class="tr-acts">
              <button type="button" class="btn small" onClick=${() => speak(speakable(item.translated), null, null, item.targetLang)}>
                <${Icon} name="volume" size=${14} /> Speak
              </button>
              <button type="button" class="btn small ghost" onClick=${() => { bridge.copy(item.translated); toast('Translation copied'); }}>
                <${Icon} name="copy" size=${14} /> Copy
              </button>
              <button type="button" class="btn small ghost" onClick=${() => editInComposer(item.translated)}>
                <${Icon} name="chat" size=${14} /> Use in Chat
              </button>
            </div>`}
      </article>`)}

      ${(V.listening || live) ? html`<article class="tr-card live" aria-live="polite">
        <div class="tr-meta">
          <span class="tr-dir-badge live-dot">
            <i />
            ${V.listening
              ? (V.holding ? 'Holding pause — keep speaking…' : 'Listening live…')
              : `${LANG_LABEL[live.sourceLang] || partnerShort} → ${LANG_LABEL[live.targetLang] || 'English'}`}
          </span>
          ${live && live.streaming ? html`<${Spinner} size=${14} />` : null}
        </div>
        <div class="tr-src live-src">
          ${V.listening ? (partial || 'Speak now…') : (live ? live.source : '')}
        </div>
        ${live ? html`<div class="tr-out streaming">
          ${live.translated || 'Translating…'}
        </div>` : null}
      </article>` : null}
    </div>

    <div class="tr-dock">
      <form class="tr-input-row" onSubmit=${submitDraft}>
        <label for="tr-text-in" class="sr-only">Text to translate</label>
        <input id="tr-text-in" value=${draft} onInput=${(e) => setDraft(e.target.value)}
          placeholder=${`Type in ${partnerShort}, Hinglish, or English…`} autocomplete="off" />
        ${draft.trim() ? html`<button type="submit" class="btn small primary" aria-label="Translate text">
          <${Icon} name="arrowUp" size=${16} />
        </button>` : null}
      </form>
      <div class="tr-voice-row">
        <button type="button" class=${'tr-cont' + (continuous ? ' on' : '')} aria-pressed=${continuous}
            onClick=${() => {
              const next = !continuous;
              setContinuous(next);
              if (next && !V.listening && !(live && live.streaming)) beginListen(false);
              if (!next && V.listening) stopListening();
            }}>
          <${Icon} name="Repeat" size=${14} />
          <span>2-Way Auto</span>
        </button>

        ${V.listening
          ? html`<button type="button" class="tr-mic active" onClick=${() => stopListening()}>
              <${Icon} name="stop" size=${18} />
              <span>Done Speaking</span>
            </button>`
          : V.speaking
            ? html`<button type="button" class="tr-mic speaking" onClick=${() => stopSpeaking()}>
                <${Icon} name="mute" size=${18} />
                <span>Stop Voice</span>
              </button>`
            : html`<button type="button" class="tr-mic" onClick=${() => beginListen(false)}>
                <${Icon} name="mic" size=${19} />
                <span>Tap to Speak</span>
              </button>`}
      </div>
    </div>
  </div>`;
}
