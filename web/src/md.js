// Markdown from the model → safe HTML.
// Model output can contain text copied from other apps' screens (prompt
// injection), so everything goes through DOMPurify and links never navigate
// the WebView: they open outside the app via MuseBridge.openExternal.
import { marked } from 'marked';
import DOMPurify from 'dompurify';
import { html, bridge, toast } from './core.js';

marked.setOptions({ gfm: true, breaks: true });

const PURIFY = {
  FORBID_TAGS: ['style', 'img', 'svg', 'math', 'form', 'input', 'button', 'textarea', 'select', 'option', 'iframe', 'object', 'embed', 'video', 'audio', 'source', 'link', 'meta'],
  FORBID_ATTR: ['style', 'class', 'id', 'srcset', 'action', 'formaction', 'target'],
  ALLOWED_URI_REGEXP: /^(?:https?:|mailto:)/i,
};

const cache = new Map();
export function mdToHTML(src) {
  src = src || '';
  if (cache.has(src)) return cache.get(src);
  const out = DOMPurify.sanitize(marked.parse(src), PURIFY);
  if (cache.size > 400) cache.clear();
  cache.set(src, out);
  return out;
}

// Links open in the phone's browser; double-tap a code block to copy it.
function onClick(e) {
  const a = e.target.closest('a');
  if (a) {
    e.preventDefault();
    const href = a.getAttribute('href') || '';
    if (href) bridge.openExternal(href);
    return;
  }
  const pre = e.target.closest('pre');
  if (pre && e.detail === 2) {
    bridge.copy(pre.innerText);
    toast('Copied');
  }
}

export function Markdown({ text, class: cls = '' }) {
  return html`<div class=${'md ' + cls} onClick=${onClick} dangerouslySetInnerHTML=${{ __html: mdToHTML(text) }} />`;
}
