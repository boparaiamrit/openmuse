# Mo — OpenMuse's Animated Mascot & Rive Contract

OpenMuse ships **Mo**, a luminous aurora spirit that reflects what the phone agent is doing across the main Chat view, the floating Bubble, and the Side-Button Assistant card.

By default, Mo renders as a zero-dependency, hardware-accelerated **SVG + CSS/JS state machine** ([`web/src/mascot.js`](../web/src/mascot.js) and [`web/src/mascot.css`](../web/src/mascot.css)). When you drop a compiled Rive file at **`web/assets/mascot.riv`** and rebuild, OpenMuse automatically bundles the local Rive WebAssembly runtime (`mascot-rive.js` + `rive.wasm`, zero CDN calls) and switches every `<Mascot />` instance to your Rive artboard.

---

## 1. Visual Identity & Artboard

- **Artboard size:** `240 × 240` (square, centered, transparent background)
- **Palette:**
  - Night surface (for previewing only — export with transparent artboard): `#0d0b1a`
  - Body aurora gradient: `#8fa6ff` → `#7c5cff` (violet) → `#ff5ca8` (pink) → `#ffb547` (amber)
  - Asking tint: `#ffc36b` → `#ffa24d` → `#ff7aa8`
  - Error tint: `#d9607a` → `#a8405a`
  - Eyes: `#ffffff` sclera with `#241a3d` pupils
- **Motion accessibility:** When the phone has *Remove animations* (`prefers-reduced-motion: reduce`) turned on, OpenMuse skips loading Rive and renders Mo in calm static poses.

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
| `0` | `idle` | Gentle breathing float, occasional blink and subtle eye glances |
| `1` | `listening` | Wide attentive eyes; side sound ripples scale with `Level` (`0..100`) |
| `2` | `thinking` | Eyes glance up-right; overhead four-point spark orbits smoothly |
| `3` | `acting` | Body leans forward; glowing touch pointer pulses on `Tap` trigger |
| `4` | `speaking` | Small rounded mouth animates while Android TTS reads the reply aloud |
| `5` | `asking` | Head tilts with warm amber tint and a `?` above the head (waiting on phone Allow/Deny) |
| `6` | `happy` | `^ ^` eyes with a celebratory sparkle burst (~1.9 s, then OpenMuse returns `State` to `0`) |
| `7` | `error` | Half-lidded droopy eyes and muted rose-red tint |

---

## 3. Dropping in `mascot.riv`

1. Export your Rive file (Runtime format, state machine **`Mo`**) to:
   ```text
   web/assets/mascot.riv
   ```
2. Build the web bundle (or the full APK):
   ```powershell
   # Windows — full APK
   .\build.ps1

   # Or preview in a desktop browser first
   cd web
   node build.mjs --serve   # opens http://localhost:5178/index.html
   ```
3. `web/build.mjs` detects `web/assets/mascot.riv`, sets `__HAS_RIV__ = true`, and copies `mascot.riv`, `mascot-rive.js`, and `rive.wasm` into `android/assets/web/`. If `mascot.riv` fails to load or lacks the `Mo` state machine at runtime, `<Mascot />` cleanly falls back to the built-in SVG character.
