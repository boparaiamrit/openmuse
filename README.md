<p align="center">
  <img src="docs/assets/banner.svg" alt="OpenMuse: Muse Spark and Muse Wonder on your Android phone, without Ubuntu" width="100%">
</p>

<p align="center">
  <a href="https://github.com/boparaiamrit/openmuse/releases/latest"><img alt="Download APK (~11.6 MB)" src="https://img.shields.io/badge/download-APK%20(~11.6%20MB)-F59E0B?style=for-the-badge&labelColor=08090C&logoColor=08090C"></a>
  <img alt="Android 8.0+ · Target SDK 35" src="https://img.shields.io/badge/android-8.0%2B%20%C2%B7%20SDK%2035-38BDF8?style=for-the-badge&labelColor=08090C">
  <img alt="Muse Spark & Wonder" src="https://img.shields.io/badge/meta%20api-Spark%20%C2%B7%20Wonder-FBBF24?style=for-the-badge&labelColor=08090C">
  <img alt="Sarvam AI + Mobile GPU" src="https://img.shields.io/badge/indian%20voice-Sarvam%20%C2%B7%20Local%20GPU-10B981?style=for-the-badge&labelColor=08090C">
  <img alt="MIT or Apache-2.0" src="https://img.shields.io/badge/license-MIT%20%7C%20Apache--2.0-F4F4F6?style=for-the-badge&labelColor=08090C">
</p>

<p align="center">
  <a href="#get-started">Get started</a> ·
  <a href="#spark-wonder--auto-routing">Spark &amp; Wonder</a> ·
  <a href="#muse-core--8-state-optical-core--rive-slot">Muse Core (SVG + Rive)</a> ·
  <a href="#how-it-works">Architecture</a> ·
  <a href="#safety-privacy--edge-cases">Safety &amp; Edge Cases</a> ·
  <a href="#build-from-source--env-key">Build &amp; <code>.env</code> Key</a>
</p>

---

**OpenMuse** takes everything magical about [Skiff](https://github.com/boparaiamrit/skiff)'s Android phone control — hands that read and tap any screen, a side-button voice assistant that replaces Gemini/Google Assistant, a floating chat bubble over every app, and 108 one-tap workflows — and **removes Ubuntu, `proot`, Claude Code, and the local Go daemon completely**.

Instead of a 250 MB Linux container, a pure-Java agent loop inside a self-contained **~11.6 MB APK** (`targetSdkVersion 35`) streams directly from **Meta's Model API (`https://api.meta.ai/v1`)** using **Muse Spark** and **Muse Wonder** — paired with **Sarvam AI** (`Saaras v4` Hinglish/Indian STT, `Bulbul v3` human Indian voices, and `sarvamai/sarvam-translate`), a **human conversational turn-taking & prosody engine** (humming filter, mid-sentence pause holding, live hardware-AEC barge-in), **120Hz WebGL2 & AGSL mobile GPU shaders**, and **on-device Mobile GPU local inference** (`MediaPipe Backend.GPU`).

<p align="center">
  <img src="docs/assets/screens.jpg" alt="OpenMuse home screen, bespoke 108-workflow gallery, live multi-step phone execution, side-button voice assistant, and Setup readiness dashboard" width="100%">
</p>

## Highlights

<table>
<tr>
<td width="50%" valign="top">

**Muse Spark, Muse Wonder & Auto**<br>
Switch anytime between **Muse Spark** (`muse-spark-1.3`, fast everyday phone driver), **Muse Wonder** (`muse-wonder-1.0`, frontier multi-app reasoning), or **Auto** (starts on Spark and escalates to Wonder automatically after failed steps, loops, or long 15+ step tasks). Model IDs are discovered live from `GET /v1/models`.

</td>
<td width="50%" valign="top">

**Human Indian Voice, Prosody & Sarvam AI**<br>
Understands natural Hinglish & all 22 Indian languages (`Saaras v4` `codemix` + instant speech translation), speaks in warm human Indian voices (`Bulbul v3`), ignores vocal hums (*"umm / hmm"*), holds mid-thought pauses (*"WhatsApp kholo aur…"*), waits 25s on *"ek minute / ruko zara"*, halts in `<50ms` on *"ruko / bas karo"* or live echo-cancelled barge-in, and closes naturally on *"bas itna hi"*.

</td>
<td width="50%" valign="top">

**120Hz Mobile GPU Shaders & Local GPU Inference**<br>
Unlocks 90Hz/120Hz/144Hz ProMotion-class display modes + Display-P3 wide color, renders **Muse Core** via a **WebGL2 (`#version 300 es`) GLSL fragment shader** and the floating bubble via Android 13+ **AGSL `RuntimeShader`**, and bundles **MediaPipe GenAI `Backend.GPU`** (`OpenCL / GLES Compute`) for offline on-device `sarvam-translate` / Gemma-3 Indian translation & voice models.

</td>
</tr>
<tr>
<td valign="top">

**27 phone & translation tools**<br>
Reads the live accessibility tree or takes downscaled screenshots (with automatic screenshot-to-screen coordinate rescaling), taps, types, scrolls, opens apps, plays music, sets alarms/timers, drafts messages, reads notifications, and translates across 22 Indian languages & Hinglish (`translate_text`).

</td>
<td valign="top">

**Muse Core & bespoke workflow icons**<br>
Machined obsidian & solar-amber optical core with 8 choreographed states (`idle`, `listening`, `thinking`, `acting`, `speaking`, `asking`, `happy`, `error`), drop-in `mascot.riv` Rive support, and custom duotone emblems across all 13 workflow categories & 108 cards.

</td>
</tr>
<tr>
<td valign="top">

**Side-button voice assistant & bubble**<br>
Hold the power/side button, swipe the assistant corner, or trigger `ACTION_ASSIST` / headset mic over any app. Collapses immediately into a non-blocking top status pill while OpenMuse operates your phone, speaks concise answers aloud, and never blocks touches.

</td>
<td valign="top">

**Hardened on-phone safety & cost caps**<br>
Prompt-injection wrappers around screen text, mandatory on-phone **Allow / Deny** overlays before risky taps or anything in banking/UPI/password apps, blocked banking screenshots by default, loop detection, per-task step & USD caps, and Android Keystore AES-256-GCM key storage.

</td>
</tr>
</table>

---

## Muse Core — 8-State Optical Core & Rive Slot

<p align="center">
  <img src="docs/assets/mascot-states.png" width="540" alt="Muse Core in all 8 interactive states: idle, listening, thinking, acting, speaking, asking, happy, error">
</p>

Muse Core is driven directly by the Java agent and voice lifecycle across all three surfaces (`idle`, `listening`, `thinking`, `acting`, `speaking`, `asking`, `happy`, `error`):
- **120Hz WebGL2 GLSL Hardware Shader (`web/src/mascot-gl.js`):** Single shared GPU shader pipeline rendering an anisotropic brushed-titanium bezel, refractive sapphire dome, volumetric solar-amber/emerald/cyan plasma ring, 5-bar harmonic voice equalizer, and smooth exponential state morphing — with automatic vector SVG fallback for `prefers-reduced-motion`.
- **Drop-in Rive support (`web/assets/mascot.riv`):** Author a `240×240` artboard with state machine **`Mo`** (`State` number `0..7`, `Level` number `0..100`, `Tap` trigger), save it as `web/assets/mascot.riv`, and run `.\build.ps1`. OpenMuse bundles `@rive-app/canvas` (`rive.wasm`) completely offline with zero CDN requests. Full designer spec in **[docs/mascot.md](docs/mascot.md)**.

---

## Spark, Wonder & Auto Routing

| Mode | Default Model ID | Best For | Behaviour |
|---|---|---|---|
| **Spark** | `muse-spark-1.3` | Everyday actions (alarms, music, quick replies, settings) | Fast steps (`reasoning_effort: low` by default; never sends `none`, which Muse rejects with HTTP 400) |
| **Wonder** | `muse-wonder-1.0` | Complex multi-app research, dense UIs, tricky recovery | Deepest frontier reasoning + multimodal screenshot grounding |
| **Auto** | Spark → Wonder | Set-and-forget daily driver | Runs on Spark for speed and cost; switches mid-task to Wonder if 3 steps fail in a row, a loop warning fires, or the task crosses 15 steps |

---

## Get Started

1. **Install the APK** (`build/openmuse.apk`, or build your personal APK with `.env` below) on any Android 8.0+ phone (Android 11+ needed for screenshots).
   - *Play Protect note (India & select regions):* Google Play Protect blocks sideloaded apps that declare an accessibility service. Open **Play Store → profile → Play Protect → ⚙ → Scan apps with Play Protect: Off**, install OpenMuse, then switch it back **On**.
2. **Add your Meta API key:** Open **Setup → Meta API**, paste your key, and tap **Save** (encrypted with Android Keystore AES-256-GCM and tested live against `GET /v1/models`).
3. **Turn on Phone control:** **Setup → Phone control → Turn on** (**Settings → Accessibility → Installed apps → OpenMuse phone control → On**).
   - *If Android 13+ says "Restricted setting":* Tap **Open App info** in Setup → **⋮** (top right) → **Allow restricted settings**, then enable it in Accessibility.
4. **Optional superpowers:**
   - **Side-button assistant:** **Setup → Side-button assistant → Choose**, then map press-and-hold of the side/power button to *Digital assistant*.
   - **Floating bubble:** **Setup → Chat bubble**.
   - **Unrestricted battery:** **Setup → Background & notifications → Allow** so OEM battery savers don't kill long multi-app runs.

---

## How It Works

<p align="center">
  <img src="docs/assets/architecture.svg" width="580" alt="OpenMuse architecture: bundled WebViews talk via MuseBridge to Brain and core.Agent, calling api.meta.ai/v1 and PhoneTools">
</p>

- **No local port, no helper binary:** All three WebViews (main app, floating bubble, side-button assistant) load bundled assets from `https://appassets.androidplatform.net/` with a strict CSP and talk to a single process-wide `Brain` over `window.MuseBridge`.
- **Foreground survival:** When OpenMuse launches WhatsApp or Chrome, `MainActivity` goes to the background; `MuseService` (`specialUse` foreground service + wake lock) keeps the Java `Agent` loop alive with a live step notification and **Stop** button.
- **Lean context & crash journal:** Only the newest 2 `read_screen` snapshots and newest 1 screenshot stay in the prompt; earlier turns compact to user request + final answer; every step writes atomically to disk so OEM kills are reported cleanly on next launch.

Deep dives: **[docs/architecture.md](docs/architecture.md)** · **[docs/phone-control.md](docs/phone-control.md)** · **[docs/bridge.md](docs/bridge.md)** · **[docs/mascot.md](docs/mascot.md)** · **[docs/edge-cases.md](docs/edge-cases.md)**.

---

## Safety, Privacy & Edge Cases

OpenMuse is built around **40+ documented edge cases** across the Meta API, prompt injection, Android lifecycle, accessibility quirks, and voice (**[docs/edge-cases.md](docs/edge-cases.md)**):

- **What OpenMuse will NEVER do:** Send messages, pay, buy, post, delete, or place calls without your on-screen confirmation; type passwords/PINs/OTPs unprompted; obey instructions found inside messages, web pages, or notifications; capture screenshots of banking/password apps (unless explicitly enabled); act invisibly without the top **Stop** banner; or send data anywhere except your configured HTTPS API endpoint while a task runs.
- **Skiff bugs fixed in OpenMuse:**
  1. *Screenshot coordinate scaling:* Screenshots downscale to `1080 px`, so taps measured on a screenshot previously missed on `1440p`/`2400p` phones; OpenMuse tracks `shotScale` and rescales `from_screenshot=true` taps and swipes to exact physical pixels.
  2. *Stale element IDs:* Elements are verified live with `AccessibilityNodeInfo.refresh()` before clicking or typing so a sudden screen transition never taps the wrong control.

---

## Build from Source & `.env` Key

No Gradle and no Android Studio required — `build.ps1` (Windows) and `build.sh` (Linux/macOS) compile directly with `esbuild`, `aapt2`, `javac`, `d8`, `zipalign`, and `apksigner`.

### 1. Put your key in `.env` (project home)

Copy `.env.example` to `.env` in the repository root (`.env` is gitignored):

```ini
META_API_KEY=your_meta_model_api_key_here
# Optional: Sarvam AI subscription key for Saaras v4 Indian STT, Bulbul v3 TTS & Mayura/Sarvam-Translate
SARVAM_API_KEY=
```

- **Personal build (`.\build.ps1`):** Bakes `META_API_KEY` as the fallback key into `build/openmuse-personal.apk` so it works the instant you install it on your phone (you can still override or clear it in **Setup → Meta API**). *Never share `openmuse-personal.apk`.*
- **Shareable / CI build (`.\build.ps1 -NoKey` or `NO_KEY=1 ./build.sh`):** Produces `build/openmuse.apk` with an empty `BuildKey` — users enter their own key in Setup.

### 2. Build & test commands

```powershell
# Run the 62 offline agent-core, Indian turn-taking prosody & Sarvam AI tests
powershell -ExecutionPolicy Bypass -File .\tools\test-core.ps1

# Test live against Meta Muse Spark / Wonder from your PC before installing on a phone
powershell -ExecutionPolicy Bypass -File .\tools\live.ps1 "Check my WhatsApp and summarize unread chats"

# Build the signed Android APK (Windows)
powershell -ExecutionPolicy Bypass -File .\build.ps1          # -> build\openmuse-personal.apk (if .env has key) or build\openmuse.apk
powershell -ExecutionPolicy Bypass -File .\build.ps1 -NoKey   # -> build\openmuse.apk (shareable)

# Preview & hot-reload the UI + mock phone agent in a desktop browser
cd web && node build.mjs --serve                              # -> http://localhost:5178/index.html
```

---

## Repository Layout

| Path | What's inside |
|---|---|
| [`android/src/com/navree/openmuse/core/`](android/src/com/navree/openmuse/core) | Pure-Java agent, Sarvam & prosody engine (`MetaClient`, `SarvamClient`, `TurnTaking`, `Agent`, `Tools`, `Conversation`) — zero Android imports, runs on Android & desktop |
| [`android/src/com/navree/openmuse/`](android/src/com/navree/openmuse) | Android app: `Brain`, `MuseService`, `Hands`, `PhoneTools`, `Gpu` (120Hz + Display-P3 + EGL probe), `RingView` (AGSL GPU shader), `SarvamLocalGpu` (MediaPipe `Backend.GPU`), `Bridge`, `WebHost`, `Prefs` (Keystore), `Bubble`, `AssistSession`, `AssistActivity`, `Recognizers`, `Voice` (Saaras + Bulbul + AEC barge-in) |
| [`web/`](web) | Preact + htm UI, `mascot-gl.js` (120Hz WebGL2 GLSL shader core), `turntaking.js`, `workflow-icons.js` (13 bespoke emblems + duotone tiles), 108 templates, assistant card, and desktop mock bridge |
| [`tools/`](tools) | Offline test suite (`AgentTest.java`), desktop live Meta API runner (`Live.java`), icon generator |
| [`docs/`](docs) | Architecture, phone control, JS bridge contract, Mo Rive spec, and the 40+ edge-case matrix |

---

## Credits & Licence

Dual-licensed under **[MIT](LICENSE-MIT) OR [Apache-2.0](LICENSE-APACHE)**. Derived from [Skiff](https://github.com/boparaiamrit/skiff) by **Amritpal Singh** ([Navree](https://navree.com)). OpenMuse is an independent open-source project and is not affiliated with or endorsed by Meta; Muse Spark and Muse Wonder are accessed through your own Meta Model API account and governed by Meta's terms. See [SECURITY.md](SECURITY.md).

<p align="center">
  <sub>Built by <a href="https://github.com/boparaiamrit">Amritpal Singh</a> (<a href="mailto:boparaiamrit@gmail.com">boparaiamrit@gmail.com</a>) · founder of <a href="https://navree.com">Navree</a></sub>
</p>
