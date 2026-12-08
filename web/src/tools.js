// Human words for the agent's phone tools (shared by the chat and the assistant).
// Java sends `summary` with each tool item; these are fallbacks and icons.

const pad2 = (n) => String(n).padStart(2, '0');
const q = (s, n = 48) => {
  s = String(s || '');
  return '"' + (s.length > n ? s.slice(0, n - 1) + '…' : s) + '"';
};

// tool → [icon, verb]
const TOOLS = {
  read_screen: ['eye', 'Read screen'], screenshot: ['image', 'Screenshot'], tap: ['tap', 'Tap'], long_press: ['tap', 'Long press'],
  type: ['keyboard', 'Type'], scroll: ['scroll', 'Scroll'], swipe: ['scroll', 'Swipe'], press_key: ['phone', 'Press'],
  wait_for: ['clock', 'Wait for'], open_app: ['phone', 'Open'], list_apps: ['library', 'Check apps'], open_url: ['globe', 'Open link'],
  play_music: ['play', 'Play'], media: ['volume', 'Media'], start_intent: ['ext', 'Open'], set_alarm: ['clock', 'Alarm'],
  set_timer: ['clock', 'Timer'], add_calendar_event: ['list', 'Calendar'], compose_message: ['chat', 'Message'],
  share_text: ['ext', 'Share'], open_settings: ['gear', 'Settings'], notifications: ['bell', 'Notifications'],
  clipboard: ['copy', 'Clipboard'], status: ['phone', 'Phone status'], unlock: ['lock', 'Unlock'], log: ['log', 'Action log'],
  translate_text: ['Languages', 'Translate'],
  back_to_skiff: ['phone', 'Back to OpenMuse'], back_to_app: ['phone', 'Back to OpenMuse'],
};

// tools that only look; everything else changes something on screen
export const LOOK = new Set(['read_screen', 'screenshot', 'wait_for', 'list_apps', 'notifications', 'clipboard', 'status', 'log', 'unlock', 'translate_text']);

export const toolIcon = (name) => (TOOLS[name] || ['phone'])[0];

const KEYS = { back: 'Go back', home: 'Go home', recents: 'Recent apps', notifications: 'Open notifications', quick_settings: 'Quick settings', lock: 'Lock screen', screenshot: 'Screenshot', enter: 'Press Enter' };

/** A short line like `Tap "Send"` or `Open WhatsApp`. */
export function toolSummary(it) {
  if (it.summary) return it.summary;
  const a = it.args || {};
  switch (it.name) {
    case 'read_screen': return a.app ? 'Read screen · ' + a.app : 'Read screen';
    case 'tap': case 'long_press': return (it.name === 'tap' ? 'Tap ' : 'Long press ') + (a.text ? q(a.text) : a.id != null ? 'item ' + a.id : a.x != null ? `${a.x}, ${a.y}` : '');
    case 'type': return 'Type ' + q(a.text, 60);
    case 'scroll': return 'Scroll ' + (a.direction || 'down');
    case 'swipe': return 'Swipe ' + (a.direction || '');
    case 'press_key': return KEYS[a.key] || 'Press ' + (a.key || 'key');
    case 'wait_for': return 'Wait for ' + q(a.text);
    case 'open_app': return 'Open ' + (a.name || a.package || 'app');
    case 'open_url': { let h = a.url || ''; try { h = new URL(a.url).hostname; } catch {} return 'Open ' + h; }
    case 'set_alarm': return `Alarm ${pad2(a.hour || 0)}:${pad2(a.minute || 0)}` + (a.label ? ' · ' + a.label : '');
    case 'set_timer': { const s = +a.seconds || 0; return 'Timer ' + (s >= 60 ? Math.round(s / 60) + ' min' : s + ' s') + (a.label ? ' · ' + a.label : ''); }
    case 'add_calendar_event': return 'Calendar · ' + (a.title || 'event');
    case 'compose_message': return 'Draft ' + (a.kind || 'message') + (a.to ? ' to ' + a.to : '');
    case 'open_settings': return 'Settings · ' + (a.page || 'main');
    case 'clipboard': return a.text ? 'Copy to clipboard' : 'Read clipboard';
    case 'play_music': return 'Play ' + (a.query ? q(a.query) : 'music');
    case 'media': return 'Media · ' + (a.action || '').replace(/_/g, ' ') + (a.level != null ? ' ' + a.level + '%' : '');
    case 'translate_text': return 'Translate → ' + (a.target_language || 'Indian language');
    default: return (TOOLS[it.name] || [0, it.name.replace(/_/g, ' ')])[1];
  }
}

/** What the assistant pill says while a tool runs: "Tapping "Send"…" */
export function stepLabel(it) {
  const a = it.args || {};
  switch (it.name) {
    case 'read_screen': return 'Looking at the screen…';
    case 'screenshot': return 'Taking a screenshot…';
    case 'tap': return a.text ? `Tapping ${q(a.text, 30)}…` : 'Tapping…';
    case 'long_press': return 'Pressing…';
    case 'type': return 'Typing…';
    case 'scroll': case 'swipe': return 'Scrolling…';
    case 'press_key': return { back: 'Going back…', home: 'Going home…', notifications: 'Opening notifications…', recents: 'Opening recent apps…', quick_settings: 'Opening quick settings…' }[a.key] || 'Pressing a key…';
    case 'wait_for': return 'Waiting for the screen…';
    case 'open_app': return `Opening ${a.name || 'the app'}…`;
    case 'list_apps': return 'Checking your apps…';
    case 'open_url': case 'start_intent': return 'Opening…';
    case 'play_music': return a.query ? `Playing ${a.query}…` : 'Playing music…';
    case 'media': return { pause: 'Pausing…', play: 'Playing…', next: 'Skipping…', previous: 'Going back a song…' }[a.action] || 'Adjusting the volume…';
    case 'set_alarm': return `Setting an alarm for ${pad2(a.hour || 0)}:${pad2(a.minute || 0)}…`;
    case 'set_timer': return 'Starting a timer…';
    case 'add_calendar_event': return 'Adding it to your calendar…';
    case 'compose_message': return 'Drafting a message…';
    case 'share_text': return 'Sharing…';
    case 'open_settings': return 'Opening settings…';
    case 'notifications': return 'Checking your notifications…';
    case 'clipboard': return 'Checking the clipboard…';
    case 'unlock': return 'Unlock your phone to continue';
    case 'translate_text': return `Translating to ${a.target_language || 'your language'}…`;
    default: return 'Working on your phone…';
  }
}
