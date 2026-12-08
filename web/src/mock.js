// A stand-in for window.MuseBridge when the UI runs in a desktop browser.
// It simulates the whole bridge contract (docs/bridge.md): conversations,
// streamed runs with phone tool calls, settings, voice and phone state.
//
// URL switches for development and screenshots:
//   ?demo=running   start a task on load and hold it mid-run (until Stop)
//   ?demo=done      open a finished task
//   ?demo=error     open a task that failed (rate limit)
//   ?nokey=1        no API key yet          ?phoneoff=1  phone control off
//   ?speed=2        run faster (or 0.5 slower)

export function installMock(params) {
  const speed = +params.get('speed') || 1;
  const demo = params.get('demo') || '';
  const now = Date.now();
  const emit = (ev) => setTimeout(() => window.museEvent && window.museEvent(ev), 0);
  const voice = (ev) => setTimeout(() => window.museVoice && window.museVoice(ev), 0);

  const settings = {
    hasKey: !params.has('nokey'),
    keySource: params.has('nokey') ? 'none' : 'app',
    keyHint: params.has('nokey') ? '' : '…f3a9',
    baseUrl: 'https://api.meta.ai/v1',
    model: 'auto',
    effort: 'low',
    sparkId: 'muse-spark-1.3',
    wonderId: 'muse-wonder-1.0',
    voiceId: 'muse-voice-transcribe-1.0',
    maxSteps: 40,
    budgetUsd: 1,
    spentUsd: 0.37,
    policy: 'risky',
    sensitiveScreenshots: false,
    neuralSpeaker: 'hf_alpha',
    voicePace: 1.02,
    bargeIn: true,
    translateLang: 'hi-IN',
  };
  const neuralTts = {
    supported: true,
    ready: true,
    builtinReady: true,
    hdInstalled: params.has('ttsready'),
    activePackId: params.has('ttsready') ? 'kokoro-multilang-int8' : 'builtin-indian',
    activeLabel: params.has('ttsready')
      ? 'Kokoro-82M Studio HD (Hindi & English)'
      : 'Priyamvada · Built-in Indian Neural Voice',
    speaker: 'hf_alpha',
    pace: 1.02,
    downloadingHd: false,
    downloadPercent: 0,
    lastError: '',
  };
  const phone = {
    on: !params.has('phoneoff'),
    enabledInSettings: !params.has('phoneoff'),
    policy: 'risky',
    stopped: false,
    log: [
      { time: now - 3600e3, tool: 'open_app', what: 'Open YouTube Music', result: 'ok' },
      { time: now - 3590e3, tool: 'tap', what: 'Tap "Liked music"', result: 'ok' },
      { time: now - 3585e3, tool: 'tap', what: 'Tap "Shuffle"', result: 'ok' },
      { time: now - 600e3, tool: 'read_screen', what: 'Read screen · WhatsApp', result: 'ok' },
      { time: now - 590e3, tool: 'tap', what: 'Tap "Send"', result: 'denied' },
    ],
  };
  const flags = { bubble: false, overlay: false, battery: false, notif: true, assistant: false, mic: !params.has('nomic') };

  let seq = 1;
  const id = () => 'c' + (seq++).toString(36) + Math.random().toString(36).slice(2, 6);
  const convs = [];
  const mk = (title, ago, items, model = 'spark') => {
    const c = { id: id(), title, created: now - ago, updated: now - ago, model, items };
    convs.push(c);
    return c;
  };
  mk('Play my liked songs', 26 * 3600e3, [
    { k: 'user', text: 'Play my liked songs on shuffle', ts: now - 26 * 3600e3 },
    { k: 'tool', id: 't1', name: 'open_app', args: { name: 'YouTube Music' }, status: 'ok', summary: 'Open YouTube Music', result: 'Opened' },
    { k: 'tool', id: 't2', name: 'tap', args: { text: 'Library' }, status: 'ok', summary: 'Tap "Library"', result: 'ok' },
    { k: 'tool', id: 't3', name: 'tap', args: { text: 'Liked music' }, status: 'ok', summary: 'Tap "Liked music"', result: 'ok' },
    { k: 'tool', id: 't4', name: 'tap', args: { text: 'Shuffle' }, status: 'ok', summary: 'Tap "Shuffle"', result: 'Playing' },
    { k: 'text', text: 'Your **Liked music** is playing on shuffle in YouTube Music.' },
  ]);
  mk('Set an alarm for 6:30', 3 * 3600e3, [
    { k: 'user', text: 'Set an alarm for 6:30 am', ts: now - 3 * 3600e3 },
    { k: 'tool', id: 't1', name: 'set_alarm', args: { hour: 6, minute: 30 }, status: 'ok', summary: 'Alarm 06:30', result: 'Set' },
    { k: 'text', text: 'Done — your alarm is set for **6:30 am**.' },
  ]);

  if (demo === 'done') {
    mk('Reply to Alex on WhatsApp', 40e3, [
      { k: 'user', text: 'Reply to Alex on WhatsApp that I\'ll be there by 7', ts: now - 60e3 },
      { k: 'tool', id: 'd1', name: 'read_screen', args: {}, status: 'ok', summary: 'Read screen · Home', result: 'Home screen' },
      { k: 'tool', id: 'd2', name: 'open_app', args: { name: 'WhatsApp' }, status: 'ok', summary: 'Open WhatsApp', result: 'Opened' },
      { k: 'tool', id: 'd3', name: 'read_screen', args: {}, status: 'ok', summary: 'Read screen · WhatsApp', result: '14 chats' },
      { k: 'tool', id: 'd4', name: 'tap', args: { text: 'Alex Rivera' }, status: 'ok', summary: 'Tap "Alex Rivera"', result: 'ok' },
      { k: 'tool', id: 'd5', name: 'read_screen', args: {}, status: 'ok', summary: 'Read screen · Alex Rivera', result: 'Chat open' },
      { k: 'tool', id: 'd6', name: 'type', args: { text: "On my way, I'll be there by 7!" }, status: 'ok', summary: 'Type "On my way, I\'ll be there by 7!"', result: 'ok' },
      { k: 'tool', id: 'd7', name: 'tap', args: { text: 'Send' }, status: 'ok', summary: 'Tap "Send"', result: 'Sent' },
      { k: 'text', text: 'Sent to **Alex Rivera** on WhatsApp:\n\n> On my way, I\'ll be there by 7!\n\nAlex was last online 2 minutes ago, so they should see it soon.' },
    ]);
  }
  if (demo === 'error') {
    mk('Summarize my notifications', 30e3, [
      { k: 'user', text: 'Summarize my notifications', ts: now - 40e3 },
      { k: 'tool', id: 'e1', name: 'press_key', args: { key: 'notifications' }, status: 'ok', summary: 'Open notifications', result: 'ok' },
      { k: 'tool', id: 'e2', name: 'read_screen', args: {}, status: 'error', summary: 'Read screen · System UI', result: 'Screen changed' },
      { k: 'error', text: 'Muse is getting too many requests right now. Wait a moment and try again.', code: 'rate_limit' },
    ]);
  }

  // ---------------------------------------------------------------- runs
  const R = { busy: false, conv: null, timers: [], hold: demo === 'running', usage: { input: 0, output: 0, cost: 0 } };
  const later = (ms, f) => R.timers.push(setTimeout(f, ms / speed));

  function push(c, item) {
    c.items.push(item);
    c.updated = Date.now();
    emit({ type: 'item', convId: c.id, index: c.items.length - 1, item: JSON.parse(JSON.stringify(item)) });
    return c.items.length - 1;
  }
  function patch(c, index, p) {
    Object.assign(c.items[index], p);
    emit({ type: 'update', convId: c.id, index, patch: p });
  }
  function state(c, phase, step) {
    const model = settings.model === 'wonder' ? 'wonder' : (R.escalated ? 'wonder' : 'spark');
    R.phase = phase; R.step = step || 0;
    emit({ type: 'state', convId: c.id, busy: R.busy, phase, model, step: step || 0 });
  }
  function use(c, i, o) {
    R.usage.input += i; R.usage.output += o;
    R.usage.cost = +(R.usage.input * 0.4e-6 + R.usage.output * 1.6e-6).toFixed(5);
    emit({ type: 'usage', convId: c.id, ...R.usage });
  }

  function script(text) {
    const t = text.toLowerCase();
    if (/whatsapp|reply|message|alex/.test(t)) {
      return {
        steps: [
          ['read_screen', {}, 'Read screen · Home', 'Home screen'],
          ['open_app', { name: 'WhatsApp' }, 'Open WhatsApp', 'Opened'],
          ['read_screen', {}, 'Read screen · WhatsApp', '14 chats'],
          ['tap', { text: 'Alex Rivera' }, 'Tap "Alex Rivera"', 'ok'],
          ['read_screen', {}, 'Read screen · Alex Rivera', 'Chat open'],
          ['type', { text: "On my way, I'll be there by 7!" }, 'Type "On my way, I\'ll be there by 7!"', 'ok'],
          ['tap', { text: 'Send' }, 'Tap "Send"', 'Sent'],
        ],
        answer: 'Sent to **Alex Rivera** on WhatsApp:\n\n> On my way, I\'ll be there by 7!\n\nAlex was last online 2 minutes ago, so they should see it soon.',
        speak: 'Sent to Alex on WhatsApp.',
      };
    }
    if (/alarm|timer|wake/.test(t)) {
      return {
        steps: [['set_timer', { seconds: 600, label: 'Tea' }, 'Timer 10 min · Tea', 'Started']],
        answer: 'A **10 minute** timer is running in the Clock app.',
      };
    }
    if (/music|play|song/.test(t)) {
      return {
        steps: [
          ['open_app', { name: 'YouTube Music' }, 'Open YouTube Music', 'Opened'],
          ['tap', { text: 'Library' }, 'Tap "Library"', 'ok'],
          ['tap', { text: 'Liked music' }, 'Tap "Liked music"', 'ok'],
          ['tap', { text: 'Shuffle' }, 'Tap "Shuffle"', 'Playing'],
        ],
        answer: 'Your **Liked music** is playing on shuffle.',
      };
    }
    return {
      steps: [
        ['press_key', { key: 'notifications' }, 'Open notifications', 'ok'],
        ['read_screen', {}, 'Read screen · Notifications', '9 notifications'],
        ['scroll', { direction: 'down' }, 'Scroll down', 'ok'],
        ['read_screen', {}, 'Read screen · Notifications', '4 more'],
        ['press_key', { key: 'back' }, 'Go back', 'ok'],
      ],
      answer: '**Important**\n- Your Amazon order arrives **today by 8 pm**.\n- Mom called twice (missed) — she also texted "call me when free".\n\n**Can wait**\n- 3 WhatsApp groups with 41 new messages.\n- Your electricity bill (₹1,240) is due Friday.\n\n**Ignore**\n- 2 promotions from Swiggy and Myntra.',
    };
  }

  function run(c, text, opts) {
    if (!settings.hasKey) {
      push(c, { k: 'user', text, ts: Date.now() });
      push(c, { k: 'error', text: 'Add your Meta API key in Setup to get started.', code: 'no_key' });
      emit({ type: 'done', convId: c.id, ok: false, text: 'Add your Meta API key in Setup to get started.' });
      emit({ type: 'state', convId: c.id, busy: false, phase: 'error', model: 'spark', step: 0 });
      return;
    }
    R.busy = true; R.conv = c; R.escalated = false;
    R.usage = { input: 0, output: 0, cost: 0 };
    const s = script(text);
    let t = 0;
    const at = (ms, f) => { t += ms; later(t, f); };
    push(c, { k: 'user', text, ts: Date.now() });
    state(c, 'thinking', 0);
    use(c, 2400, 0);
    s.steps.forEach(([name, args, summary, result], i) => {
      at(i === 0 ? 1100 : 650, () => {
        if (settings.model === 'auto' && i === 3 && s.steps.length > 5) {
          R.escalated = true;
          push(c, { k: 'note', text: 'Switched to Muse Wonder for a trickier step' });
        }
        state(c, 'acting', i + 1);
        const idx = push(c, { k: 'tool', id: 'm' + Date.now() + i, name, args, status: 'running', summary, result: '' });
        R.pending = idx;
        later(700, () => {
          if (R.hold && i === 3) { R.held = true; return; }
          patch(c, idx, { status: 'ok', result });
          R.pending = -1;
          use(c, 1800, 60);
          state(c, 'thinking', i + 1);
        });
      });
      if (R.hold && i === 3) t += 1e9; // the demo stays mid-run
      t += 700;
    });
    at(500, () => {
      const idx = push(c, { k: 'text', text: '' });
      const words = (opts && opts.assistant && s.speak ? s.speak : s.answer).split(/(?<=\s)/);
      let w = 0;
      const tick = () => {
        if (!R.busy) return;
        const chunk = words.slice(w, w + 2).join('');
        w += 2;
        c.items[idx].text += chunk;
        emit({ type: 'delta', convId: c.id, index: idx, text: chunk });
        use(c, 0, 4);
        if (w < words.length) later(45, tick);
        else later(200, () => finish(c, true, c.items[idx].text));
      };
      tick();
    });
  }

  function finish(c, ok, text) {
    R.busy = false;
    R.timers.forEach(clearTimeout); R.timers = [];
    settings.spentUsd = +(settings.spentUsd + R.usage.cost).toFixed(4);
    emit({ type: 'done', convId: c.id, ok, text });
    state(c, ok ? 'done' : 'error', 0);
    setTimeout(() => state(c, 'idle', 0), 30);
    emit({ type: 'convos' });
  }

  // ---------------------------------------------------------------- voice
  const phrases = [
    'Mummy ko WhatsApp pe bolo main 10 minute mein ghar pahunch raha hoon',
    'Summarize my notifications',
    'Start a ten minute timer for masala chai',
  ];
  let phraseN = 0, listenTimers = [];
  function listen() {
    listenTimers.forEach(clearTimeout); listenTimers = [];
    if (demo === 'hold') {
      voice({ type: 'ready' });
      listenTimers.push(setTimeout(() => voice({ type: 'level', db: 5.5 }), 180));
      listenTimers.push(setTimeout(() => voice({ type: 'partial', text: 'WhatsApp kholo aur…', holding: true, reason: 'hold' }), 420));
      return;
    }
    const words = phrases[phraseN++ % phrases.length].split(' ');
    voice({ type: 'ready' });
    let k = 0;
    for (let i = 0; i < 26; i++) {
      listenTimers.push(setTimeout(() => voice({ type: 'level', db: i < 4 ? -1 : 2 + Math.random() * 8 }), 120 * i));
      if (i > 5 && i % 3 === 0 && k < words.length) {
        const part = words.slice(0, ++k).join(' ');
        listenTimers.push(setTimeout(() => voice({ type: 'partial', text: part }), 120 * i));
      }
    }
    listenTimers.push(setTimeout(() => { voice({ type: 'end' }); voice({ type: 'final', text: words.join(' ') }); }, 120 * 27));
  }
  let ttsTimer = 0;

  // ---------------------------------------------------------------- the bridge
  const conv = (cid) => convs.find((c) => c.id === cid);
  const opts0 = (j) => { try { return JSON.parse(j || '{}'); } catch { return {}; } };
  const ok = () => true;
  window.__museMock = true;
  // the assistant floats over other apps: fake a neutral slate phone wallpaper behind it
  if (/assist\.html/.test(location.pathname)) document.documentElement.style.background = 'radial-gradient(120% 70% at 20% 10%, #1e3342 0%, transparent 60%), radial-gradient(90% 60% at 90% 80%, #2b2720 0%, transparent 65%), #12171d';
  window.MuseBridge = {
    // agent
    send(convId, text, optsJson) {
      if (R.busy) return JSON.stringify({ error: 'OpenMuse is already working on something. Stop it first.', code: 'busy' });
      if (!(text || '').trim()) return JSON.stringify({ error: 'Nothing to send.', code: 'empty' });
      let c = conv(convId);
      if (!c) {
        c = { id: id(), title: (opts0(optsJson).title || text).slice(0, 48), created: Date.now(), updated: Date.now(), model: settings.model, items: [] };
        convs.push(c);
        emit({ type: 'convos' });
      }
      let opts = {};
      try { opts = JSON.parse(optsJson || '{}'); } catch {}
      setTimeout(() => run(c, text, opts), 10);
      return c.id;
    },
    stop() {
      if (!R.busy) return;
      const c = R.conv;
      R.timers.forEach(clearTimeout); R.timers = [];
      if (R.pending >= 0 && c.items[R.pending] && c.items[R.pending].status === 'running') patch(c, R.pending, { status: 'error', result: 'Stopped' });
      push(c, { k: 'note', text: 'Stopped' });
      finish(c, false, 'Stopped.');
    },
    busy: () => R.busy,
    activeConversation() {
      if (R.busy) return R.conv.id;
      const c = convs.slice().sort((a, b) => b.updated - a.updated)[0];
      return c ? c.id : '';
    },
    getConversation(cid) {
      const c = conv(cid);
      if (!c) return '{}';
      const live = R.busy && R.conv === c;
      return JSON.stringify({ ...c, busy: live, phase: live ? R.phase || 'thinking' : 'idle', step: live ? R.step || 0 : 0, model: c.model });
    },
    listConversations() {
      return JSON.stringify(convs.slice().sort((a, b) => b.updated - a.updated).map((c) => ({
        id: c.id, title: c.title, updated: c.updated,
        preview: ((c.items.filter((i) => i.k === 'text').pop() || {}).text || '').replace(/[*>#_`]/g, '').slice(0, 90),
      })));
    },
    deleteConversation(cid) {
      const i = convs.findIndex((c) => c.id === cid);
      if (i >= 0) convs.splice(i, 1);
      emit({ type: 'convos' });
    },

    // live real-time translate
    translateLive(reqId, text, srcLang, tgtLang) {
      const hasIndic = /[\u0900-\u0D7F]|\b(mummy|bhaiya|kya|kab|mera|hoon|hai|ghar|jaldi)\b/i.test(text || '');
      const sLang = srcLang === 'auto' ? (hasIndic ? (settings.translateLang || 'hi-IN') : 'en-IN') : (srcLang || 'hi-IN');
      const tLang = srcLang === 'auto' ? (hasIndic ? 'en-IN' : (tgtLang || settings.translateLang || 'hi-IN')) : (tgtLang || 'en-IN');
      emit({ type: 'translate-start', reqId, sourceLang: sLang, targetLang: tLang });
      if (!settings.hasKey) {
        setTimeout(() => emit({
          type: 'translate-done',
          reqId,
          ok: false,
          code: 'no_key',
          sourceLang: sLang,
          targetLang: tLang,
          error: 'Add your Meta API key in Setup to stream live AI translation.',
        }), 120);
        return;
      }
      const reply = tLang.startsWith('en')
        ? (/मम्मी|mummy/i.test(text)
          ? 'Tell Mom I am reaching home in 10 minutes.'
          : /order|भैया|bhaiya/i.test(text)
            ? 'Brother, when will my order be delivered? Please make it a bit faster.'
            : 'Sure, let me know when you reach.')
        : (/metro/i.test(text)
          ? 'सबसे नज़दीकी मेट्रो स्टेशन कहाँ है और टिकट कितने का है?'
          : 'हाँ जी, बताइए मैं आपकी क्या मदद कर सकता हूँ?');
      const chunks = reply.split(/(?<=\s)/);
      let idx = 0;
      const step = () => {
        if (idx < chunks.length) {
          emit({ type: 'translate-delta', reqId, delta: chunks[idx++], sourceLang: sLang, targetLang: tLang });
          setTimeout(step, 55 / speed);
        } else {
          emit({ type: 'translate-done', reqId, ok: true, text: reply, sourceLang: sLang, targetLang: tLang });
        }
      };
      setTimeout(step, 90 / speed);
    },
    stopTranslate() {},

    // settings
    getSettings: () => JSON.stringify(settings),
    setSettings(json) {
      const p = JSON.parse(json || '{}');
      for (const k of [
        'baseUrl', 'model', 'effort', 'sparkId', 'wonderId', 'voiceId', 'maxSteps', 'budgetUsd', 'policy', 'sensitiveScreenshots',
        'neuralSpeaker', 'voicePace', 'bargeIn', 'translateLang',
      ]) if (k in p) settings[k] = p[k];
      if ('policy' in p) phone.policy = p.policy;
      emit({ type: 'settings' });
      return 'ok';
    },
    setApiKey(key) {
      key = (key || '').trim();
      if (key.length < 12) return 'That doesn\'t look like a Meta API key.';
      Object.assign(settings, { hasKey: true, keySource: 'app', keyHint: '…' + key.slice(-4) });
      emit({ type: 'settings' });
      return 'ok';
    },
    clearApiKey() {
      Object.assign(settings, { hasKey: false, keySource: 'none', keyHint: '' });
      emit({ type: 'settings' });
    },
    testKey() { this.refreshModels(); },
    refreshModels() {
      setTimeout(() => emit(settings.hasKey
        ? {
          type: 'models',
          ok: true,
          models: ['muse-spark-1.3', 'muse-wonder-1.0', 'muse-voice-transcribe-1.0'],
          spark: 'muse-spark-1.3',
          wonder: 'muse-wonder-1.0',
          voice: 'muse-voice-transcribe-1.0',
          message: 'Connected. Spark: muse-spark-1.3. Wonder: muse-wonder-1.0. Voice: muse-voice-transcribe-1.0.',
        }
        : { type: 'models', ok: false, models: [], message: 'No API key set.' }), 600);
    },
    neuralTtsState: () => JSON.stringify(neuralTts),
    downloadHdVoices() {
      neuralTts.downloadingHd = true;
      neuralTts.downloadPercent = 28;
      emit({ type: 'neural-tts', ...JSON.parse(JSON.stringify(neuralTts)) });
      setTimeout(() => {
        neuralTts.downloadingHd = false;
        neuralTts.hdInstalled = true;
        neuralTts.downloadPercent = 100;
        neuralTts.activePackId = 'kokoro-multilang-int8';
        neuralTts.activeLabel = 'Kokoro-82M Studio HD (Hindi & English)';
        emit({ type: 'neural-tts', ...JSON.parse(JSON.stringify(neuralTts)), ok: true, message: 'Kokoro-82M Studio HD Voices installed and active.' });
      }, 750);
      return 'ok';
    },
    cancelNeuralVoiceDownload() {
      neuralTts.downloadingHd = false;
      emit({ type: 'neural-tts', ...JSON.parse(JSON.stringify(neuralTts)) });
    },
    selectNeuralVoice(pid) {
      neuralTts.activePackId = pid === 'kokoro-multilang-int8' && neuralTts.hdInstalled ? 'kokoro-multilang-int8' : 'builtin-indian';
      neuralTts.activeLabel = neuralTts.activePackId === 'kokoro-multilang-int8'
        ? 'Kokoro-82M Studio HD (Hindi & English)'
        : 'Priyamvada · Built-in Indian Neural Voice';
      emit({ type: 'neural-tts', ...JSON.parse(JSON.stringify(neuralTts)), ok: true, message: 'Voice engine updated.' });
    },
    deleteHdVoices() {
      neuralTts.hdInstalled = false;
      neuralTts.activePackId = 'builtin-indian';
      neuralTts.activeLabel = 'Priyamvada · Built-in Indian Neural Voice';
      emit({ type: 'neural-tts', ...JSON.parse(JSON.stringify(neuralTts)), ok: true, message: 'Removed Studio HD pack — using Built-in Indian Neural Voice.' });
    },
    gpuInfo: () => JSON.stringify({
      hardwareAccelerated: true,
      renderer: 'Adreno (TM) 750 · OpenGL ES 3.2',
      pipeline: 'AGSL Vulkan/Skia + WebGL2',
      peakHz: 120,
      activeHz: 120,
      agsl: true,
      wideColor: true,
    }),

    // phone
    phoneState: () => JSON.stringify(phone),
    phoneControlOn: () => phone.on,
    phoneControlEnabledInSettings: () => phone.enabledInSettings,
    openAccessibilitySettings() { phone.on = phone.enabledInSettings = true; },
    openAppInfo() {},
    setPhonePolicy(p) { phone.policy = settings.policy = p; },
    getPhonePolicy: () => phone.policy,
    phoneStopped: () => phone.stopped,
    setPhoneStopped(b) { phone.stopped = !!b; },
    phoneLog: () => JSON.stringify(phone.log),
    phoneStatus: () => JSON.stringify({ battery: 76, charging: false, network: 'wifi' }),

    // voice
    speechAvailable: ok,
    hasMic: () => flags.mic,
    requestMic() { flags.mic = true; voice({ type: 'permission', granted: true }); },
    listen() {
      if (!flags.mic) { voice({ type: 'error', error: 'permission' }); return; }
      listen();
    },
    listenOffline() {
      if (!flags.mic) { voice({ type: 'error', error: 'permission' }); return; }
      listen();
    },
    listenTurn() {
      if (!flags.mic) { voice({ type: 'error', error: 'permission' }); return; }
      listen();
    },
    offlineSpeechAvailable: ok,
    stopListening() { listenTimers.forEach(clearTimeout); listenTimers = []; voice({ type: 'end' }); voice({ type: 'final', text: phrases[(phraseN - 1) % phrases.length] }); },
    cancelListening() { listenTimers.forEach(clearTimeout); listenTimers = []; },
    speak(text) {
      clearTimeout(ttsTimer);
      voice({ type: 'tts-start' });
      ttsTimer = setTimeout(() => voice({ type: 'tts-done' }), Math.min(6000, 800 + (text || '').length * 45));
    },
    previewVoice(text) {
      this.speak(text || 'Namaste!');
    },
    stopSpeaking() { clearTimeout(ttsTimer); },
    audioFocus() {},

    // assistant, bubble, system
    isDefaultAssistant: () => flags.assistant,
    openAssistantSettings() { flags.assistant = true; },
    openDefaultApps() { flags.assistant = true; },
    tryAssistant() { window.open('./assist.html', '_blank'); return true; },
    isAssistant: () => /assist\.html/.test(location.pathname),
    assistTouchRegion() {}, assistTouchFull() {}, assistTouchNone() {}, haptic() {},
    minimize() { console.info('[mock] minimize'); },
    openApp() { console.info('[mock] openApp'); },
    setBadge() {},
    bubbleEnabled: () => flags.bubble,
    bubbleRunning: () => flags.bubble && flags.overlay,
    setBubbleEnabled(b) { flags.bubble = !!b; },
    canDrawOverlays: () => flags.overlay,
    requestOverlay() { flags.overlay = true; },
    isBatteryExempt: () => flags.battery,
    requestBatteryExemption() { flags.battery = true; },
    hasNotificationPermission: () => flags.notif,
    requestNotificationPermission() { flags.notif = true; },
    openExternal(url) { window.open(url, '_blank', 'noopener'); },
    copyText(t) { try { navigator.clipboard.writeText(t); } catch {} },
    readClipboard: () => '',
    toast(m) { console.info('[mock toast]', m); },
    appVersion: () => '0.5.0',
    getAppLog: () => [
      new Date(now - 90e3).toISOString() + ' I MuseService: started',
      new Date(now - 60e3).toISOString() + ' I Agent: task c1 model=spark steps=7',
      new Date(now - 58e3).toISOString() + ' I Hands: tap "Send" ok',
      new Date(now - 40e3).toISOString() + ' I Agent: done in 12.4s, $0.004',
    ].join('\n'),
    isBubble: () => params.has('mini'),
  };

  if (demo === 'running') setTimeout(() => window.MuseBridge.send('', 'Reply to Alex on WhatsApp that I\'ll be there by 7', '{}'), 400);
}
