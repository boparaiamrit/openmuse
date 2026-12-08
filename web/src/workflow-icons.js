// Bespoke multi-layer SVG icon & emblem system for OpenMuse's 13 workflow
// domains and brand mark. Zero purple/magenta — calibrated hardware palette.
import { html } from './core.js';
import { Icon } from './icons.js';

// Precision non-purple domain palette: [primary accent, secondary highlight, surface tint]
export const DOMAIN_STYLE = {
  all:      ['#F59E0B', '#FDE68A', 'rgba(245, 158, 11, 0.14)'],
  recent:   ['#EAB308', '#FEF08A', 'rgba(234, 179, 8, 0.14)'],
  whatsapp: ['#10B981', '#6EE7B7', 'rgba(16, 185, 129, 0.14)'],
  music:    ['#F97316', '#FDBA74', 'rgba(249, 115, 22, 0.14)'],
  catchup:  ['#F59E0B', '#FCD34D', 'rgba(245, 158, 11, 0.14)'],
  time:     ['#38BDF8', '#BAE6FD', 'rgba(56, 189, 248, 0.14)'],
  screen:   ['#14B8A6', '#5EEAD4', 'rgba(20, 184, 166, 0.14)'],
  device:   ['#94A3B8', '#E2E8F0', 'rgba(148, 163, 184, 0.14)'],
  routines: ['#FB923C', '#FED7AA', 'rgba(251, 146, 60, 0.14)'],
  travel:   ['#2DD4BF', '#99F6E4', 'rgba(45, 212, 191, 0.14)'],
  shopping: ['#FBBF24', '#FEF08A', 'rgba(251, 191, 36, 0.14)'],
  social:   ['#60A5FA', '#BFDBFE', 'rgba(96, 165, 250, 0.14)'],
  files:    ['#A3E635', '#D9F99D', 'rgba(163, 230, 53, 0.13)'],
  writing:  ['#E2E8F0', '#F8FAFC', 'rgba(226, 232, 240, 0.12)'],
  health:   ['#FB7185', '#FECDD3', 'rgba(251, 113, 133, 0.14)'],
};

export function domainVars(cat) {
  const [c, hi, bg] = DOMAIN_STYLE[cat] || DOMAIN_STYLE.all;
  return `--c:${c};--c-hi:${hi};--c-bg:${bg}`;
}

// Hand-crafted 24x24 duotone vector artwork for each of the 13 workflow categories + brand mark.
function emblemArtwork(cat) {
  switch (cat) {
    case 'whatsapp':
      return html`
        <path d="M5 6.5A3.5 3.5 0 0 1 8.5 3h7A3.5 3.5 0 0 1 19 6.5v5a3.5 3.5 0 0 1-3.5 3.5H11l-3.8 2.8c-.5.37-1.2 0-1.2-.62V15A3.5 3.5 0 0 1 5 11.5v-5Z" fill="currentColor" fill-opacity="0.18" stroke="currentColor" stroke-width="1.65" stroke-linejoin="round"/>
        <path d="M8.5 8.25h7M8.5 11.25h4.5" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>
        <circle cx="18.5" cy="17.5" r="3" fill="currentColor" fill-opacity="0.3" stroke="currentColor" stroke-width="1.5"/>`;
    case 'music':
      return html`
        <circle cx="12" cy="12" r="8.5" fill="currentColor" fill-opacity="0.14" stroke="currentColor" stroke-width="1.6"/>
        <path d="M10 15.2V8.8l6-1.5v6.4" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="8.6" cy="15.4" r="1.7" fill="currentColor"/>
        <circle cx="14.6" cy="13.9" r="1.7" fill="currentColor"/>`;
    case 'catchup':
      return html`
        <path d="M6.5 10a5.5 5.5 0 0 1 11 0v3.4l1.4 2.1a.7.7 0 0 1-.58 1.1H5.68a.7.7 0 0 1-.58-1.1l1.4-2.1V10Z" fill="currentColor" fill-opacity="0.18" stroke="currentColor" stroke-width="1.65" stroke-linejoin="round"/>
        <path d="M10 19.2a2.2 2.2 0 0 0 4 0" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>
        <circle cx="17.5" cy="5.5" r="2.3" fill="currentColor"/>`;
    case 'time':
      return html`
        <rect x="3.5" y="4.5" width="17" height="16" rx="4" fill="currentColor" fill-opacity="0.15" stroke="currentColor" stroke-width="1.65"/>
        <path d="M8 3v3M16 3v3M3.5 9h17" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>
        <path d="M12 11.8v3l2.2 1.3" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"/>`;
    case 'screen':
      return html`
        <rect x="5.5" y="3" width="13" height="18" rx="3" fill="currentColor" fill-opacity="0.14" stroke="currentColor" stroke-width="1.65"/>
        <path d="M3 9.5h2.5M18.5 9.5H21M3 14.5h2.5M18.5 14.5H21" stroke="currentColor" stroke-width="1.5" stroke-linecap="round"/>
        <circle cx="12" cy="12" r="2.6" fill="currentColor" fill-opacity="0.3" stroke="currentColor" stroke-width="1.6"/>`;
    case 'device':
      return html`
        <rect x="3.5" y="5" width="17" height="5.5" rx="2.75" fill="currentColor" fill-opacity="0.16" stroke="currentColor" stroke-width="1.6"/>
        <rect x="3.5" y="13.5" width="17" height="5.5" rx="2.75" fill="currentColor" fill-opacity="0.16" stroke="currentColor" stroke-width="1.6"/>
        <circle cx="16.5" cy="7.75" r="1.5" fill="currentColor"/>
        <circle cx="7.5" cy="16.25" r="1.5" fill="currentColor"/>`;
    case 'routines':
      return html`
        <path d="M4 16.5h16" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>
        <path d="M7 16.5a5 5 0 0 1 10 0" fill="currentColor" fill-opacity="0.22" stroke="currentColor" stroke-width="1.65"/>
        <path d="M12 4.5v2.5M5.6 8.1l1.8 1.8M18.4 8.1l-1.8 1.8" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>
        <path d="M6.5 19.5h11" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" opacity="0.7"/>`;
    case 'travel':
      return html`
        <circle cx="12" cy="12" r="8.5" fill="currentColor" fill-opacity="0.14" stroke="currentColor" stroke-width="1.65"/>
        <polygon points="15.8,8.2 13.4,13.4 8.2,15.8 10.6,10.6" fill="currentColor" fill-opacity="0.3" stroke="currentColor" stroke-width="1.55" stroke-linejoin="round"/>
        <circle cx="12" cy="12" r="1.1" fill="currentColor"/>`;
    case 'shopping':
      return html`
        <path d="M5.5 8.5h13l-1.1 10.2a2.2 2.2 0 0 1-2.19 1.97H8.79A2.2 2.2 0 0 1 6.6 18.7L5.5 8.5Z" fill="currentColor" fill-opacity="0.16" stroke="currentColor" stroke-width="1.65" stroke-linejoin="round"/>
        <path d="M9 8.5V6.8a3 3 0 0 1 6 0v1.7" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>
        <path d="M9.8 13.2h4.4" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>`;
    case 'social':
      return html`
        <rect x="3.5" y="4.5" width="11.5" height="10" rx="2.8" fill="currentColor" fill-opacity="0.18" stroke="currentColor" stroke-width="1.6"/>
        <path d="M9.5 14.5v2.2a2.5 2.5 0 0 0 2.5 2.5h3.2l3.3 1.8v-1.8h.3a2.2 2.2 0 0 0 2.2-2.2v-5.3a2.2 2.2 0 0 0-2.2-2.2H15" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>
        <circle cx="7.2" cy="9.5" r="1" fill="currentColor"/><circle cx="11.2" cy="9.5" r="1" fill="currentColor"/>`;
    case 'files':
      return html`
        <rect x="3.5" y="5" width="17" height="14" rx="3.2" fill="currentColor" fill-opacity="0.15" stroke="currentColor" stroke-width="1.65"/>
        <circle cx="8.8" cy="9.6" r="1.6" fill="currentColor"/>
        <path d="M4.5 17l4.6-4.3a1.4 1.4 0 0 1 1.95.04l2.45 2.46 2.2-2.1a1.3 1.3 0 0 1 1.82.02L20 15.6" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round"/>`;
    case 'writing':
      return html`
        <path d="M14.8 4.5a2.4 2.4 0 0 1 3.4 3.4L8.7 17.4 4.5 18.5l1.1-4.2L14.8 4.5Z" fill="currentColor" fill-opacity="0.18" stroke="currentColor" stroke-width="1.65" stroke-linejoin="round"/>
        <path d="M13.2 6.2l3.3 3.3M14 19.5h5.5" stroke="currentColor" stroke-width="1.65" stroke-linecap="round"/>`;
    case 'health':
      return html`
        <path d="M12 19.6s-6.8-4.35-8.2-8.7C2.9 8.1 4.7 5.2 7.6 5.2c1.8 0 3.3.95 4.4 2.35 1.1-1.4 2.6-2.35 4.4-2.35 2.9 0 4.7 2.9 3.8 5.7-1.4 4.35-8.2 8.7-8.2 8.7Z" fill="currentColor" fill-opacity="0.17" stroke="currentColor" stroke-width="1.65" stroke-linejoin="round"/>
        <path d="M7.5 12h2.1l1.4-2.6 2 5 1.3-2.4h2.2" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"/>`;
    case 'recent':
      return html`
        <circle cx="12" cy="12" r="8.5" fill="currentColor" fill-opacity="0.15" stroke="currentColor" stroke-width="1.65"/>
        <path d="M12 7.6v4.6l3 1.8" stroke="currentColor" stroke-width="1.75" stroke-linecap="round" stroke-linejoin="round"/>`;
    default:
      return html`
        <rect x="4" y="4" width="6.8" height="6.8" rx="2" fill="currentColor" fill-opacity="0.22" stroke="currentColor" stroke-width="1.6"/>
        <rect x="13.2" y="4" width="6.8" height="6.8" rx="2" fill="currentColor" fill-opacity="0.12" stroke="currentColor" stroke-width="1.6"/>
        <rect x="4" y="13.2" width="6.8" height="6.8" rx="2" fill="currentColor" fill-opacity="0.12" stroke="currentColor" stroke-width="1.6"/>
        <rect x="13.2" y="13.2" width="6.8" height="6.8" rx="2" fill="currentColor" fill-opacity="0.22" stroke="currentColor" stroke-width="1.6"/>`;
  }
}

/** Custom crafted duotone SVG emblem for a workflow category. */
export function CatEmblem({ cat, size = 18, class: cls = '' }) {
  return html`<svg class=${'ico emblem ' + cls} width=${size} height=${size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
    ${emblemArtwork(cat)}
  </svg>`;
}

/**
 * Bespoke double-bezel glass-squircle badge for an individual workflow card.
 * Combines the domain's calibrated color bloom, top specular rim, and crisp glyph.
 */
export function WorkflowTile({ cat, icon, size = 40 }) {
  const glyphSize = Math.round(size * 0.48);
  return html`<span class="wf-tile" style=${`${domainVars(cat)};--tile:${size}px`} aria-hidden="true">
    <span class="wf-tile-glow" />
    <${Icon} name=${icon} size=${glyphSize} stroke=${1.85} />
  </span>`;
}

/** Precision OpenMuse geometric brand glyph (non-purple solar aperture core). */
export function BrandMark({ size = 18 }) {
  return html`<svg class="ico brand-mark" width=${size} height=${size} viewBox="0 0 24 24" fill="none" aria-hidden="true">
    <rect x="2.5" y="2.5" width="19" height="19" rx="6" fill="#F59E0B" fill-opacity="0.16" stroke="#F59E0B" stroke-width="1.6"/>
    <circle cx="12" cy="12" r="4.6" stroke="#FBBF24" stroke-width="1.6"/>
    <circle cx="12" cy="12" r="1.9" fill="#FDE68A"/>
    <path d="M12 4.8v2M12 17.2v2M4.8 12h2M17.2 12h2" stroke="#F59E0B" stroke-width="1.5" stroke-linecap="round"/>
  </svg>`;
}
