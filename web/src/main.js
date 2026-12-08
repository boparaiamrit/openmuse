import { render } from 'preact';
import { useEffect } from 'preact/hooks';
import './style.css';
import './mascot.css';
import { html, useStore, setStore, store, loadSettings, MINI, MOCK, PARAMS, bridge } from './core.js';
import { Mascot, STATES } from './mascot.js';
import { Icon } from './icons.js';
import { ChatView, initChat } from './chat.js';
import { TranslateView } from './translate.js';
import { LibraryView } from './library.js';
import { SetupView } from './setup.js';

const TABS = [
  { id: 'chat', label: 'Chat', icon: 'chat', view: ChatView },
  { id: 'translate', label: 'Translate', icon: 'Languages', view: TranslateView },
  { id: 'library', label: 'Workflows', icon: 'library', view: LibraryView },
  { id: 'setup', label: 'Setup', icon: 'sliders', view: SetupView },
];
if (!TABS.some((t) => t.id === store.tab)) store.tab = 'chat';

// Views stay mounted once visited so scroll positions and drafts survive.
const visited = new Set();

function App() {
  const st = useStore();
  useEffect(() => {
    loadSettings();
    initChat();
    // Only jump to Setup when another surface (Assistant or Bubble) explicitly asked to focus a section.
    const focusSetup = () => { if (localStorage.getItem('muse.setupFocus')) setStore({ tab: 'setup' }); };
    focusSetup();
    const resume = () => { loadSettings(); focusSetup(); };
    window.addEventListener('muse-resume', resume);
    return () => window.removeEventListener('muse-resume', resume);
  }, []);
  visited.add(st.tab);
  const s = st.settings || {};
  const needsSetup = s.hasKey === false || bridge.call('phoneControlOn') === false;
  return html`<div class="app">
    <main class="views">
      ${TABS.filter((t) => visited.has(t.id)).map((t) => html`<section key=${t.id} class="pane" hidden=${t.id !== st.tab}><${t.view} /></section>`)}
    </main>
    <nav class="nav" aria-label="Primary">
      ${TABS.map((t) => html`<button type="button" key=${t.id} class=${'nav-btn' + (st.tab === t.id ? ' on' : '')} aria-current=${st.tab === t.id ? 'page' : undefined} onClick=${() => setStore({ tab: t.id })}>
        <span class="nav-ico"><${Icon} name=${t.icon} size=${20} />${t.id === 'setup' && needsSetup ? html`<i class="badge" aria-label="setup incomplete" />` : null}</span>
        <span class="nav-label">${t.label}</span>
      </button>`)}
    </nav>
    ${st.toast ? html`<div class="toast" role="status" aria-live="polite">${st.toast}</div>` : null}
  </div>`;
}

// The floating bubble: compact chat sheet over any app.
function MiniApp() {
  const st = useStore();
  useEffect(() => {
    loadSettings();
    initChat();
    const resume = () => loadSettings();
    window.addEventListener('muse-resume', resume);
    return () => window.removeEventListener('muse-resume', resume);
  }, []);
  return html`<div class="app mini">
    <main class="views"><section class="pane"><${ChatView} /></section></main>
    ${st.toast ? html`<div class="toast" role="status" aria-live="polite">${st.toast}</div>` : null}
  </div>`;
}

// Development preview: ?mascots=1 renders Muse Core in all 8 states.
function Gallery() {
  return html`<div class="mo-gallery">${STATES.map((s) => html`<figure key=${s}><${Mascot} state=${s} level=${s === 'listening' ? 75 : 0} size=${120} hold /><figcaption>${s}</figcaption></figure>`)}</div>`;
}

if (MINI) document.documentElement.classList.add('mini');
const root = document.getElementById('app');
if (MOCK && PARAMS.has('mascots')) render(html`<${Gallery} />`, root);
else render(MINI ? html`<${MiniApp} />` : html`<${App} />`, root);
