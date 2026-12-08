# Muse Core — OpenMuse's Kinetic Optical Core & Rive Contract

OpenMuse ships **Muse Core**, a machined obsidian and solar-amber kinetic optical core that reflects what the phone agent is doing across Chat, the floating Bubble, and the Side-Button Digital Assistant.

By default, Muse Core renders as a **120Hz WebGL2 (`#version 300 es`, fallback WebGL1) physically-based GLSL Fragment Shader** ([`web/src/mascot-gl.js`](../web/src/mascot-gl.js) and [`web/src/mascot.js`](../web/src/mascot.js)) running on a single shared hardware GPU context across all mounted cores, with automatic vector SVG fallback ([`web/src/mascot.css`](../web/src/mascot.css)) for `prefers-reduced-motion` or headless environments. On Android 13+, the floating bubble's outer ring also runs a native **AGSL `RuntimeShader`** ([`RingView.java`](../android/src/com/navree/openmuse/RingView.java)) directly on Android's Vulkan/Skia `RenderThread`.

When you drop a compiled Rive file at **`web/assets/mascot.riv`** and rebuild, OpenMuse automatically bundles the local Rive WebAssembly runtime (`mascot-rive.js` + `rive.wasm`, zero CDN calls) and switches every `<Mascot />` instance to your Rive artboard.

---

## 1. Visual Identity & Artboard

- **Artboard size:** `240 × 240` (square, centered, transparent background)
- **Hardware Palette (Obsidian Machined Precision — zero purple):**
  - Canvas surface (for previewing only — export with transparent artboard): `#08090C`
  - Outer machined titanium bezel: `#232834` → `#141720` → `#0A0C10`
  - Recessed optical lens dome: `#151924` → `#06070A`
  - Signature telemetry & visor phosphor: `#FEF08A` → `#F59E0B` (solar amber)
  - Thinking telemetry: `#BAE6FD` / `#38BDF8` (cyan ice)
  - Confirmation / happy: `#34D399` / `#10B981` (signal emerald)
  - Alert / error: `#F87171` / `#EF4444` (coral red)
- **Motion accessibility:** When the phone has *Remove animations* (`prefers-reduced-motion: reduce`) turned on, OpenMuse skips loading Rive and renders calm static poses.

---

## 2. State Machine Contract

Create a state machine named **`Mo`** on the default artboard with these exact three inputs:

| Input Name | Rive Type | Range / Trigger | Driven When |
|---|---|---|---|
| `State` | **Number** | `0` – `7` (integer) | Agent or voice phase changes (table below) |
| `Level` | **Number** | `0` – `100` | Smoothed microphone level above room noise while listening |
| `Tap` | **Trigger** | Fired | Each time the agent dispatches a touch/type action (`acting`) |

### `State` Values

| `State` | Name | Visual Behaviour |
|---|---|---|
| `0` | `idle` | Calm slow telemetry rotation, natural blinks and subtle visor micro-glances |
| `1` | `listening` | Attentive glowing visor capsules; concentric acoustic pulse rings scale with `Level` (`0..100`) |
| `2` | `thinking` | Cyan-ice visor gaze + fast telemetry rotation + orbiting reasoning satellite |
| `3` | `acting` | Focused forward gaze + precision touch reticle pulsing on `Tap` |
| `4` | `speaking` | 3-bar harmonic voice equalizer animates while Android TTS speaks |
| `5` | `asking` | Subtle chassis tilt + amber `?` chime badge (waiting on phone Allow/Deny) |
| `6` | `happy` | Emerald `^ ^` confirmation chevrons (~1.9 s, then returns `State` to `0`) |
| `7` | `error` | Dimmed crimson alert visor bars and red ring |

---

## 3. Dropping in `mascot.riv`

1. Export your Rive file (Runtime format, state machine **`Mo`**) to `web/assets/mascot.riv`.
2. Build the web bundle or full APK (`.\build.ps1` or `NO_KEY=1 ./build.sh`).
3. `web/build.mjs` detects `web/assets/mascot.riv`, sets `__HAS_RIV__ = true`, and bundles `mascot.riv`, `mascot-rive.js`, and `rive.wasm` into `android/assets/web/`. If `mascot.riv` fails to load or lacks the `Mo` state machine at runtime, `<Mascot />` falls back automatically to the built-in SVG core.
