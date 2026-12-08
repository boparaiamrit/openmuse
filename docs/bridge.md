# The UI ⇄ app bridge

OpenMuse's UI is a Preact page bundled into the APK (`android/assets/web/`) and
served to WebViews at `https://appassets.androidplatform.net/` by the app
itself (no network port, no local server). It talks to the Java side through
one object and one callback:

* **JS → Java:** `window.MuseBridge.<method>(...)` (synchronous; arguments
  and return values are strings, numbers or booleans; JSON is passed as
  strings).
* **Java → JS:** `window.museEvent(event)` for agent events and
  `window.museVoice(event)` for speech events (unchanged from Skiff).

Three pages use the bridge: the app (`index.html`), the floating bubble
(`index.html?mini=1`) and the side-button assistant (`assist.html`). All three
see the **same agent and the same conversations**; events go to every page.

When the page is opened in a desktop browser (development), `MuseBridge` is
absent; `web/src/core.js` installs a mock that simulates the agent so the UI
can be built and screenshotted without a phone.

## Conversations and items

A conversation is `{ id, title, created, updated, model, items: Item[] }`.
The UI renders `items`; the model's raw API messages are kept on the Java side.

| `k` | Fields | Meaning |
|---|---|---|
| `user` | `text`, `ts` | What the user asked |
| `text` | `text` | Assistant answer (markdown; streams in via `delta`) |
| `tool` | `id`, `name`, `args`, `status` (`running` `ok` `error` `denied`), `summary`, `result` | One phone action. `summary` is a short human line ("Tap \"Send\""); `result` a short outcome |
| `note` | `text` | Small system line ("Switched to Muse Wonder", "Stopped") |
| `error` | `text`, `code` | A failure the user should see (`no_key`, `auth`, `rate_limit`, `network`, `budget`, `steps`, `server`) |

## Events (`window.museEvent(ev)`)

| `type` | Fields | When |
|---|---|---|
| `state` | `convId`, `busy`, `phase`, `model`, `step` | Whenever the agent changes phase. `phase` ∈ `idle` `thinking` `acting` `asking` `done` `error`. `model` is `spark` or `wonder` (the one in use now) |
| `item` | `convId`, `index`, `item` | An item was appended at `index` |
| `update` | `convId`, `index`, `patch` | Merge `patch` into the item at `index` (tool finished etc.) |
| `delta` | `convId`, `index`, `text` | Append `text` to the `text` item at `index` |
| `usage` | `convId`, `input`, `output`, `cost` | Running totals for the current task (cost in USD) |
| `done` | `convId`, `ok`, `text` | Task finished; `text` is the final answer (the assistant speaks it) |
| `convos` | – | The conversation list changed |
| `settings` | – | Settings changed (reload them) |
| `models` | `ok`, `models` (string[]), `spark`, `wonder`, `voice`, `message` | Result of `refreshModels()` / `testKey()` |
| `neural-tts` | `ready`, `activePackId`, `activeIsKokoro`, `speaker`, `packs`, `speakers`, `downloadingId`, `downloadPercent`, `message` | Progress & pack state from `NeuralTts` (`sherpa-onnx` Kokoro-82M / Piper) |
| `local-gpu` | `ready`, `activeId`, `backend`, `models`, `downloadingId`, `downloadPercent`, `lastTokPerSec`, `lastLatencyMs`, `message` | Progress & benchmark telemetry from `LocalGpuEngine` (`MediaPipe Backend.GPU`) |

## Methods (`window.MuseBridge`)

### Agent
| Method | Returns | Notes |
|---|---|---|
| `send(convId, text, optsJson)` | conv id, or a JSON string `{"error","code"}` | Starts a task. `convId` `""` creates a new conversation. `opts`: `{ assistant: bool }` (short spoken answers; always on in the assistant page). If the result starts with `{` it is an error (`busy`, `empty`). A missing key is reported inside the conversation as an `error` item with code `no_key` |
| `stop()` | – | Cancels the running task (in-flight request and further actions) |
| `busy()` | bool | |
| `activeConversation()` | conv id or `""` | The running conversation, else the most recent |
| `getConversation(id)` | JSON | `{ id, title, items, busy, phase, model, step }` or `{}`. For the running task this is the live, in-memory copy |
| `listConversations()` | JSON array | `[{ id, title, updated, preview }]`, newest first |
| `deleteConversation(id)` | – | |

### Settings
| Method | Returns | Notes |
|---|---|---|
| `getSettings()` | JSON | `{ hasKey, keySource: "app"\|"build"\|"none", keyHint: "…abcd", baseUrl, model: "spark"\|"wonder"\|"auto", effort: "minimal"\|"low"\|"medium"\|"high", sparkId, wonderId, voiceId, maxSteps, budgetUsd, spentUsd, policy: "ask"\|"risky"\|"auto", sensitiveScreenshots: bool, voiceEngine, voiceMode, neuralSpeaker, voicePace, bargeIn }` |
| `setSettings(json)` | – | Any subset of the writable fields above |
| `setApiKey(key)` | `"ok"` or error text | Stored with Android Keystore; never returned to JS |
| `clearApiKey()` | – | Falls back to the build key, if any |
| `testKey()` / `refreshModels()` | – | Answer arrives as a `models` event (discovers `spark`, `wonder`, and `voice` model IDs) |
| `neuralTtsState()` | JSON | Catalog & download/install state of offline Kokoro-82M & Piper studio neural voice packs |
| `downloadNeuralVoice(packId)` / `cancelNeuralVoiceDownload()` / `selectNeuralVoice(packId)` / `deleteNeuralVoice(packId)` | – | Manages 100% offline `sherpa-onnx` studio neural voice packs (zero API key) |
| `gpuInfo()` | JSON | `{ hardwareAccelerated, renderer, vendor, glVersion, peakHz, activeHz, agsl, wideColor, pipeline }` |
| `localGpuState()` | JSON | Catalog & download/load state of on-device Mobile GPU 4B / 2B / 1.5B / 0.5B `.task` models |
| `downloadLocalGpuModel(id, url)` / `cancelLocalGpuDownload()` / `selectLocalGpuModel(id)` / `deleteLocalGpuModel(id)` / `benchmarkLocalGpu()` | – | Manages MediaPipe `Backend.GPU` on-device Gemma 4 E4B/E2B & Qwen `.task` models |
| `setHfToken(tok)` / `clearHfToken()` | `"ok"` or error text | Optional Hugging Face read token encrypted in Android Keystore for private `.task` URLs |

### Phone, voice, bubble, assistant (from Skiff, unchanged)
`phoneState()`, `phoneControlOn()`, `openAccessibilitySettings()`,
`openAppInfo()`, `setPhonePolicy(p)`, `phoneStopped()`, `setPhoneStopped(b)`,
`phoneLog()`, `phoneStatus()`, `speechAvailable()`, `hasMic()`, `requestMic()`,
`listen(lang)`, `listenOffline(lang)`, `offlineSpeechAvailable()`,
`stopListening()`, `cancelListening()`, `speak(text, lang)`, `stopSpeaking()`,
`audioFocus(on)`, `isDefaultAssistant()`, `openAssistantSettings()`,
`openDefaultApps()`, `tryAssistant()`, `isAssistant()`,
`assistTouchRegion(x,y,w,h)`, `assistTouchFull()`, `haptic()`, `minimize()`,
`openApp()`, `setBadge(kind)`, `bubbleEnabled()`, `bubbleRunning()`,
`setBubbleEnabled(b)`, `canDrawOverlays()`, `requestOverlay()`,
`isBatteryExempt()`, `requestBatteryExemption()`, `hasNotificationPermission()`,
`requestNotificationPermission()`, `openExternal(url)`, `copyText(t)`,
`readClipboard()`, `toast(msg)`, `appVersion()`, `getAppLog()`, `isBubble()`.

Speech events (`window.museVoice`): `ready`, `speech`, `level {db}`, `end`,
`partial {text, holding, reason}`, `final {text, cleaned, lang, intent, gpuTranslated}`,
`error {error}`, `tts-start`, `tts-done`, `barge-in`, `permission {granted}`.

Page lifecycle events dispatched on `window`: `muse-resume` (page shown
again), `muse-assist` (assistant opened again), `muse-assist-hide`.
The Android back button calls `window.museBack()`; return `true` if handled.

## Security

* The WebViews only load `https://appassets.androidplatform.net/…`; any other
  navigation opens outside the app, so no foreign page can reach the bridge.
* `index.html` and `assist.html` carry a strict CSP (`script-src 'self'`),
  and all markdown is sanitized with DOMPurify: model output can contain text
  copied from other apps' screens and must never become live HTML.
* The API key never crosses the bridge towards JS.
