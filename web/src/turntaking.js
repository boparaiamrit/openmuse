// Clean, conservative plain-English turn classifier.
// Never hijacks normal English sentences ending in prepositions or pronouns
// ("Help me", "Read to me", "Check WhatsApp for me", "Turn it on").

const HUMS = new Set([
  'hmm', 'hmmm', 'hm', 'umm', 'ummm', 'um', 'uh', 'uhh', 'uhhh', 'mm', 'mmm', 'mhm', 'erm', 'er',
]);

const STOP_PHRASES = new Set([
  'stop', 'stop it', 'stop now', 'please stop', 'cancel', 'cancel that', 'abort', 'never mind', 'nevermind',
]);

const TARGET_NOUNS = new Set([
  'music', 'song', 'songs', 'video', 'youtube', 'spotify', 'alarm', 'timer', 'stopwatch',
  'wifi', 'wi-fi', 'bluetooth', 'hotspot', 'flashlight', 'data', 'dnd', 'location', 'recording', 'call',
]);

const END_ALWAYS = new Set([
  'no thanks', 'no thank you', 'nothing else', 'nothing more', 'thats all', 'that is all',
  'thatll be all', 'that will be all', 'all good', 'all set', 'goodbye', 'bye', 'bye bye',
]);

const END_FOLLOWUP = new Set([
  'no', 'nope', 'nah', 'nothing', 'thank you', 'thanks', 'im good', 'i am good', 'done',
]);

const isElongatedHum = (t) => /^(h+m+|u+m+|u+h+|m+h*m+|e+r+m*)$/.test(t);
const isHumToken = (t) => HUMS.has(t) || isElongatedHum(t);

function normalize(s) {
  return String(s || '')
    .toLowerCase()
    .replace(/^[\s,.;:!?¡¿"'“”‘’()[\]\-—…]+|[\s,.;:!?¡¿"'“”‘’()[\]\-—…]+$/g, '')
    .replace(/['’]/g, '')
    .replace(/[,.;:!?¡¿"“”‘()[\]…]+/g, ' ')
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

export function analyzeTurn(rawText, followup = false) {
  const raw = String(rawText || '').trim();
  if (!raw) return { intent: 'hum_only', cleaned: '', lang: 'en-US' };
  const norm = normalize(raw);
  if (!norm) return { intent: 'hum_only', cleaned: '', lang: 'en-US' };

  const tokens = norm.split(' ');
  if (tokens.every(isHumToken)) {
    return { intent: 'hum_only', cleaned: '', lang: 'en-US' };
  }

  const strippedRaw = stripLeadingHums(raw);
  const strippedNorm = normalize(strippedRaw);
  const cleanTokens = strippedNorm ? strippedNorm.split(' ') : tokens;

  if (cleanTokens.length <= 3 && !cleanTokens.some((t) => TARGET_NOUNS.has(t)) && STOP_PHRASES.has(strippedNorm)) {
    return { intent: 'stop_now', cleaned: strippedRaw, lang: 'en-US' };
  }
  if (cleanTokens.length <= 5 && (END_ALWAYS.has(strippedNorm) || (followup && END_FOLLOWUP.has(strippedNorm)))) {
    return { intent: 'end_conversation', cleaned: strippedRaw, lang: 'en-US' };
  }

  return { intent: 'complete_turn', cleaned: stripTrailingHums(strippedRaw), lang: 'en-US' };
}

export const stopReply = () => 'Stopped.';
export const endReply = () => 'Anytime.';
