// Human & Indian conversational turn-taking, prosody, and local intent engine.
// Mirrors com.navree.openmuse.core.TurnTaking so streaming partials from both
// Meta Muse Voice Transcribe and Android Platform Speech share identical timing:
//   - Vocal hums ("hmm", "umm", "हम्म", "ਹੂੰ") never trigger bogus LLM turns
//   - Mid-thought pauses ("Open WhatsApp aur…", "mera matlab…", "actually…") hold 3.8s
//   - Explicit wait cues ("ek minute", "ruko zara", "hold on") wait 25s patiently
//   - Verbal stop cues ("ruko", "bas karo", "rehne do", "stop") halt in <50ms
//   - Natural sign-offs ("bas itna hi", "theek hai shukriya", "no thanks") close warmly

const HUMS = new Set([
  'hmm', 'hmmm', 'hm', 'umm', 'ummm', 'um', 'uh', 'uhh', 'uhhh', 'mm', 'mmm', 'mhm', 'mmhmm',
  'uhhuh', 'erm', 'er', 'ah', 'ahh', 'eh', 'oh',
  'हम्म', 'हम्', 'अम्म', 'अम्', 'ऊं', 'ऊँ', 'हूं', 'हूँ', 'अं',
  'ਹੂੰ', 'ਹੰਮ', 'ਅੰਮ',
]);

const TRAILING_HOLD = new Set([
  'hmm', 'hmmm', 'hm', 'umm', 'ummm', 'um', 'uh', 'uhh', 'mm', 'mmm', 'erm',
  'हम्म', 'अम्म', 'ऊं', 'ਹੂੰ',
  'matlab', 'mtlb', 'toh', 'woh', 'wo', 'yaar', 'bhai', 'arre', 'arey',
  'मतलब', 'तो', 'वो', 'यार', 'भाई', 'अरे', 'ਮਤਲਬ', 'ਯਾਰ', 'ਉਹ',
  'aur', 'ya', 'par', 'lekin', 'magar', 'ki', 'ke', 'ka', 'ko', 'se', 'mein', 'me', 'pe', 'wala', 'wali',
  'और', 'या', 'पर', 'लेकिन', 'मगर', 'कि', 'के', 'का', 'को', 'से', 'में', 'पे', 'वाला', 'वाली',
  'ਅਤੇ', 'ਤੇ', 'ਜਾਂ', 'ਪਰ', 'ਕਿ', 'ਨੂੰ', 'ਵਿੱਚ', 'ਤੋਂ', 'ਦਾ', 'ਦੀ', 'ਦੇ',
  'and', 'or', 'but', 'because', 'cause', 'cuz', 'so', 'although', 'though',
  'to', 'for', 'with', 'from', 'about', 'into', 'onto', 'towards', 'between', 'without',
  'that', 'which', 'who', 'whose', 'if', 'when', 'while', 'whether',
  'the', 'a', 'an', 'my', 'your', 'his', 'her', 'their', 'our',
  'like', 'actually', 'basically',
]);

const TRAILING_HOLD_BIGRAMS = new Set([
  'i mean', 'you know', "let's see", 'lets see', 'such as', 'kind of', 'sort of',
  'ke liye', 'के लिए', 'ਦੇ ਲਈ', 'mera matlab', 'मेरा मतलब', 'ek second', 'एक सेकंड',
]);

const WAIT_PHRASES = new Set([
  'ek minute', 'ek min', 'ek second', 'ek sec', 'ruko zara', 'zara ruko', 'thoda ruko',
  'ek minute ruko', 'ek second ruko', 'ruko ek minute', 'ruko ek second', 'do minute ruko',
  'hold on', 'hold on a second', 'hold on a sec', 'wait', 'wait a second', 'wait a sec',
  'wait a moment', 'wait a minute', 'give me a second', 'give me a sec', 'give me a minute',
  'one second', 'one minute', 'just a second', 'just a moment', 'let me check', 'let me think',
  'let me see', 'dekhta hoon', 'dekhti hoon', 'sochne do',
  'एक मिनट', 'एक सेकंड', 'रुको ज़रा', 'रुको जरा', 'थोड़ा रुको', 'एक मिनट रुको', 'सोचने दो',
  'ਇੱਕ ਮਿੰਟ', 'ਇੱਕ ਸੈਕਿੰਡ', 'ਰੁਕੋ ਜ਼ਰਾ', 'ਥੋੜ੍ਹਾ ਰੁਕੋ',
]);

const STOP_PHRASES = new Set([
  'stop', 'stop it', 'stop now', 'stop please', 'please stop', 'cancel', 'cancel it', 'cancel that',
  'abort', 'enough', 'quiet', 'be quiet', 'shut up', 'never mind', 'nevermind', 'leave it', 'forget it',
  'ruko', 'ruk', 'ruk jao', 'ruk ja', 'bas', 'bas bas', 'bas karo', 'bas kar', 'band karo', 'band kar',
  'rehne do', 'rehne de', 'rehndo', 'chhod do', 'chhodo', 'chod do', 'mat karo', 'mat kar',
  'cancel karo', 'nahi chahiye', 'chup', 'theek hai ruko', 'arre ruko',
  'रुको', 'रुक जाओ', 'रुक', 'बस', 'बस बस', 'बस करो', 'बंद करो', 'रहने दो', 'छोड़ दो', 'मत करो',
  'ਰੁਕੋ', 'ਰੁਕ ਜਾਓ', 'ਬਸ', 'ਬਸ ਕਰੋ', 'ਬੰਦ ਕਰੋ', 'ਰਹਿਣ ਦਿਓ', 'ਛੱਡ ਦਿਓ', 'ਨਾ ਕਰੋ',
]);

const TARGET_NOUNS = new Set([
  'music', 'song', 'songs', 'gaana', 'gana', 'गाना', 'ਗਾਨਾ', 'video', 'youtube', 'spotify',
  'alarm', 'अलार्म', 'timer', 'टाइमर', 'stopwatch', 'wifi', 'wi-fi', 'bluetooth', 'hotspot',
  'flashlight', 'torch', 'data', 'dnd', 'location', 'gps', 'autoplay', 'recording', 'call',
]);

const END_ALWAYS = new Set([
  'bas itna hi', 'nahi bas', 'na bas', 'aur kuch nahi', 'kuch nahi', 'kuch bhi nahi',
  'theek hai shukriya', 'theek hai dhanyavaad', 'theek hai dhanyavad', 'theek hai thanks',
  'thik hai shukriya', 'thik hai thanks', 'theek hai bas', 'acha theek hai bas',
  'ho gaya', 'mera kaam ho gaya', 'kaam ho gaya',
  'no thanks', 'no thank you', 'nothing else', 'nothing more', "that's all", 'thats all',
  'that is all', "that'll be all", 'that will be all', "i'm good", 'im good', 'i am good',
  'all good', 'all set', "we're good", 'bye', 'bye bye', 'goodbye', 'good night', 'goodnight',
  'chalo bye', 'ok bye', 'okay bye',
  'बस इतना ही', 'नहीं बस', 'और कुछ नहीं', 'कुछ नहीं', 'ठीक है शुक्रिया', 'ठीक है धन्यवाद',
  'ठीक है बस', 'हो गया', 'काम हो गया',
  'ਬਸ ਇੰਨਾ ਹੀ', 'ਨਹੀਂ ਬਸ', 'ਹੋਰ ਕੁਝ ਨਹੀਂ', 'ਕੁਝ ਨਹੀਂ', 'ਠੀਕ ਹੈ ਸ਼ੁਕਰੀਆ', 'ਠੀਕ ਹੈ ਧੰਨਵਾਦ', 'ਹੋ ਗਿਆ',
]);

const END_FOLLOWUP = new Set([
  'nahi', 'na', 'nope', 'no', 'nah', 'nothing', 'done',
  'thank you', 'thanks', 'thanks a lot', 'thank you so much', 'thanks yaar', 'thanks bhai', 'thanks ji',
  'shukriya', 'dhanyavaad', 'dhanyavad', 'bahut shukriya', 'bohot shukriya',
  'नहीं', 'ना', 'शुक्रिया', 'धन्यवाद', 'ਨਹੀਂ', 'ਧੰਨਵਾਦ', 'ਸ਼ੁਕਰੀਆ',
]);

const BACKCHANNELS = new Set([
  'acha', 'achha', 'accha', 'theek', 'theek hai', 'thik hai', 'theek h',
  'ok', 'okay', 'k', 'haan', 'han', 'hanji', 'haan ji', 'ji', 'ji haan',
  'haan theek hai', 'acha theek hai', 'achha theek hai', 'ok theek hai',
  'sahi hai', 'badhiya', 'badiya', 'mast', 'great', 'perfect', 'cool', 'nice',
  'got it', 'understood', 'alright', 'right', 'samajh gaya', 'samajh gayi',
  'अच्छा', 'ठीक है', 'ठीक', 'ओके', 'हाँ', 'हां', 'हाँ जी', 'जी', 'सही है', 'बढ़िया', 'समझ गया',
  'ਅੱਛਾ', 'ਠੀਕ ਹੈ', 'ਹਾਂ', 'ਹਾਂ ਜੀ', 'ਵਧੀਆ',
]);

const HINGLISH_WORDS = new Set([
  'kya', 'hai', 'hain', 'hoon', 'hun', 'tha', 'thi', 'mera', 'meri', 'mere', 'tumhara', 'aapka', 'apna',
  'karo', 'kar', 'karna', 'kardo', 'kholo', 'khol', 'batao', 'bata', 'bhejo', 'bhej', 'dikhao', 'dikha',
  'sunao', 'suna', 'lagao', 'laga', 'chalao', 'chala', 'nahi', 'mat', 'acha', 'achha', 'theek', 'thik',
  'yaar', 'bhai', 'mummy', 'papa', 'didi', 'bhaiya', 'kal', 'aaj', 'abhi', 'subah', 'shaam', 'raat',
  'kitna', 'kitne', 'kahan', 'kidhar', 'kaise', 'kyun', 'kab', 'kaun', 'konsa', 'kaunsa',
  'aur', 'lekin', 'magar', 'matlab', 'mein', 'ko', 'se', 'wala', 'wali', 'ruko', 'bas', 'zara', 'thoda',
  'jaldi', 'dekho', 'dekh', 'suno', 'bolo', 'bol', 'likho', 'padho', 'shukriya', 'dhanyavaad',
]);

const isElongatedHum = (t) => /^(h+m+|u+m+|u+h+|m+h*m+|a+h+|e+r+m*)$/.test(t);
const isHumToken = (t) => HUMS.has(t) || isElongatedHum(t);

function normalize(s) {
  return String(s || '')
    .toLowerCase()
    .replace(/^[\s,.;:!?¡¿"'“”‘’()[\]\-—…]+|[\s,.;:!?¡¿"'“”‘’()[\]\-—]+$/g, '')
    .replace(/[,.;:!?¡¿"'“”‘’()[\]…]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

export function stripLeadingHums(text) {
  let rest = String(text || '').trim();
  while (rest) {
    const m = rest.match(/^([^\s,.;:—\-…]+)([\s,.;:—\-…]*)/);
    if (!m) break;
    const tok = normalize(m[1]);
    if (tok && isHumToken(tok)) rest = rest.slice(m[0].length).trim();
    else break;
  }
  return rest;
}

export function stripTrailingHums(text) {
  let rest = String(text || '').trim().replace(/(\.{2,}|…)+\s*$/, '').trim();
  while (rest) {
    const m = rest.match(/([\s,.;:—\-…]+)([^\s,.;:—\-…]+)$/);
    if (!m) {
      if (isHumToken(normalize(rest))) return '';
      break;
    }
    const tok = normalize(m[2]);
    if (tok && isHumToken(tok)) rest = rest.slice(0, rest.length - m[0].length).trim();
    else break;
  }
  return rest;
}

export function detectLanguageHint(text, fallback = 'en-IN') {
  const fb = fallback && !/^(auto|unknown)$/i.test(fallback) ? fallback : 'en-IN';
  const s = String(text || '');
  if (!s.trim()) return fb;
  let dev = 0, gur = 0, ben = 0, guj = 0, ori = 0, tam = 0, tel = 0, kan = 0, mal = 0, ara = 0;
  for (let i = 0; i < s.length; i++) {
    const c = s.charCodeAt(i);
    if (c >= 0x0900 && c <= 0x097F) dev++;
    else if (c >= 0x0A00 && c <= 0x0A7F) gur++;
    else if (c >= 0x0980 && c <= 0x09FF) ben++;
    else if (c >= 0x0A80 && c <= 0x0AFF) guj++;
    else if (c >= 0x0B00 && c <= 0x0B7F) ori++;
    else if (c >= 0x0B80 && c <= 0x0BFF) tam++;
    else if (c >= 0x0C00 && c <= 0x0C7F) tel++;
    else if (c >= 0x0C80 && c <= 0x0CFF) kan++;
    else if (c >= 0x0D00 && c <= 0x0D7F) mal++;
    else if (c >= 0x0600 && c <= 0x06FF) ara++;
  }
  if (gur >= 2) return 'pa-IN';
  if (tam >= 2) return 'ta-IN';
  if (tel >= 2) return 'te-IN';
  if (ben >= 2) return fb === 'as-IN' ? 'as-IN' : 'bn-IN';
  if (guj >= 2) return 'gu-IN';
  if (kan >= 2) return 'kn-IN';
  if (mal >= 2) return 'ml-IN';
  if (ori >= 2) return 'od-IN';
  if (ara >= 2) return 'ur-IN';
  if (dev >= 2) return fb === 'mr-IN' || fb === 'ne-IN' ? fb : 'hi-IN';

  const norm = normalize(s);
  if (norm) {
    const toks = norm.split(' ');
    let hits = 0;
    for (const t of toks) if (HINGLISH_WORDS.has(t)) hits++;
    if (hits >= 2 || (hits === 1 && toks.length <= 4)) return 'hi-IN';
  }
  return fb;
}

export function analyzeTurn(rawText, followup = false, fallbackLang = 'en-IN') {
  const lang = detectLanguageHint(rawText, fallbackLang);
  const raw = String(rawText || '').trim();
  if (!raw) return { intent: 'hum_only', cleaned: '', lang, silenceMs: followup ? 1500 : 3600, quietMs: followup ? 1000 : 2400 };
  const trailingDots = /(\.{2,}|…|—|-)\s*$/.test(raw);
  const norm = normalize(raw);
  if (!norm) return { intent: 'hum_only', cleaned: '', lang, silenceMs: 3600, quietMs: 2400 };

  const tokens = norm.split(' ');
  if (tokens.every(isHumToken)) {
    return { intent: 'hum_only', cleaned: '', lang, silenceMs: followup ? 1400 : 4500, quietMs: followup ? 950 : 3200 };
  }

  const strippedRaw = stripLeadingHums(raw);
  const strippedNorm = normalize(strippedRaw);
  const cleanTokens = strippedNorm ? strippedNorm.split(' ') : tokens;

  if (cleanTokens.length <= 6 && WAIT_PHRASES.has(strippedNorm)) {
    return { intent: 'wait_for_me', cleaned: strippedRaw, lang, silenceMs: 25000, quietMs: 20000 };
  }
  if (cleanTokens.length <= 4 && !cleanTokens.some((t) => TARGET_NOUNS.has(t)) && STOP_PHRASES.has(strippedNorm)) {
    return { intent: 'stop_now', cleaned: strippedRaw, lang, silenceMs: 350, quietMs: 300 };
  }
  if (cleanTokens.length <= 6 && (END_ALWAYS.has(strippedNorm) || (followup && END_FOLLOWUP.has(strippedNorm)))) {
    return { intent: 'end_conversation', cleaned: strippedRaw, lang, silenceMs: 700, quietMs: 550 };
  }
  if (cleanTokens.length <= 4 && BACKCHANNELS.has(strippedNorm)) {
    if (followup) return { intent: 'backchannel_ack', cleaned: strippedRaw, lang, silenceMs: 750, quietMs: 550 };
    return { intent: 'hold_turn', cleaned: strippedRaw, lang, silenceMs: 3800, quietMs: 3000 };
  }

  const last = cleanTokens[cleanTokens.length - 1];
  const lastTwo = cleanTokens.length >= 2 ? cleanTokens[cleanTokens.length - 2] + ' ' + last : '';
  const closedPunct = /[?!\u0964]\s*$/.test(raw);
  if (trailingDots || (!closedPunct && (
    TRAILING_HOLD.has(last) ||
    TRAILING_HOLD_BIGRAMS.has(lastTwo) ||
    (cleanTokens.length >= 2 && (last === 'acha' || last === 'achha' || last === 'अच्छा'))
  ))) {
    return { intent: 'hold_turn', cleaned: stripTrailingHums(strippedRaw), lang, silenceMs: 3800, quietMs: 3100 };
  }

  return { intent: 'complete_turn', cleaned: stripTrailingHums(strippedRaw), lang, silenceMs: 1350, quietMs: 880 };
}

export function waitReply(lang) {
  if (lang === 'pa-IN') return 'ਹਾਂ ਜੀ, ਆਰਾਮ ਨਾਲ ਬੋਲੋ — ਮੈਂ ਸੁਣ ਰਹੀ ਹਾਂ।';
  if (lang === 'hi-IN') return 'Haan ji, aaram se bolo — main sun rahi hoon.';
  return "Sure, take your time — I'm listening.";
}

export function stopReply(lang) {
  if (lang === 'pa-IN') return 'ਠੀਕ ਹੈ, ਰੁਕ ਗਈ।';
  if (lang === 'hi-IN') return 'Theek hai, ruk gayi.';
  return 'Got it, stopped.';
}

export function endReply(lang) {
  if (lang === 'pa-IN') return 'ਜੀ ਬਿਲਕੁਲ!';
  if (lang === 'hi-IN') return 'Zaroor, kabhi bhi!';
  return 'Anytime!';
}
