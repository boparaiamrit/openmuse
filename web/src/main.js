import { render } from 'preact';
import { useEffect } from 'preact/hooks';
import './style.css';
import './mascot.css';
import { html, useStore, setStore, store, loadSettings, MINI, MOCK, PARAMS, bridge } from './core.js';
import { Mascot, STATES } from './mascot.js';
import { Icon } from './icons.js';
import { ChatView, initChat } from './chat.js';
import { LibraryView } from './library.js';
import { SetupView } from './setup.js';

const TABS = [
  { id: 'chat', label: 'Chat', icon: 'chat', view: ChatView },
  { id: 'library', label: 'Things I can do', icon: 'library', view: LibraryView },
  { id: 'setup', label: 'Setup', icon: 'gear', view: SetupView },
];
if (!TABS.some((t) => t.id === store.tab)) store.tab = 'chat';

// Views stay mounted once visited, so scroll positions and drafts survive.
const visited = new Set();

function App() {
  const st = useStore();
  useEffect(() => {
    const s = loadSettings();
    initChat();
    if (s && s.hasKey === false && !localStorage.getItem('muse.seenSetup')) {
      localStorage.setItem('muse.seenSetup', '1');
      localStorage.setItem('muse.setupFocus', 'api');
      setStore({ tab: 'setup' });
    }
    // another page (bubble, assistant) asked to show a Setup section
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
    <nav class="nav" aria-label="Main">
      ${TABS.map((t) => html`<button class=${'nav-btn' + (st.tab === t.id ? ' on' : '')} aria-current=${st.tab === t.id ? 'page' : undefined} onClick=${() => setStore({ tab: t.id })}>
        <span class="nav-ico"><${Icon} name=${t.icon} size=${21} />${t.id === 'setup' && needsSetup ? html`<i class="badge" aria-label="needs attention" />` : null}</span>
        <span class="nav-label">${t.label}</span>
      </button>`)}
    </nav>
    ${st.toast ? html`<div class="toast" role="status">${st.toast}</div>` : null}
  </div>`;
}

// The floating bubble: just the chat, with its own compact header.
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
    ${st.toast ? html`<div class="toast" role="status">${st.toast}</div>` : null}
  </div>`;
}

// Development only (desktop preview): ?mascots=1 shows Mo in every state.
function Gallery() {
  return html`<div class="mo-gallery">${STATES.map((s, i) => html`<figure><${Mascot} state=${s} level=${s === 'listening' ? 70 : 0} size=${120} hold /><figcaption>${s}</figcaption></figure>`)}</div>`;
}

if (MINI) document.documentElement.classList.add('mini');
const root = document.getElementById('app');
if (MOCK && PARAMS.has('mascots')) render(html`<${Gallery} />`, root);
else render(MINI ? html`<${MiniApp} />` : html`<${App} />`, root);
