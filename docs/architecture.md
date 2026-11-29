# How OpenMuse works

OpenMuse is one small Android app. There's no Linux, no local server and no
helper binary. A Java agent loop inside the app talks to Meta's Model API and
uses the phone through an accessibility service.

```mermaid
flowchart LR
  subgraph APK["OpenMuse APK"]
    UI["UI pages (Preact) in WebViews: app, bubble, assistant"]
    BR["Bridge (window.MuseBridge)"]
    BRAIN["Brain: one agent for all pages"]
    AG["core.Agent: loop, retries, pruning, limits"]
    MC["core.MetaClient: SSE streaming"]
    PH["Phone → PhoneTools"]
    HANDS["Hands (AccessibilityService)"]
    SVC["MuseService (foreground while working)"]
  end
  UI -- "calls" --> BR --> BRAIN --> AG
  AG --> MC -- "HTTPS, Bearer key" --> META["api.meta.ai/v1: Muse Spark, Muse Wonder"]
  AG --> PH --> HANDS
  PH --> INTENTS["Android intents: alarms, music, maps, dialler…"]
  BRAIN -- "window.museEvent(...)" --> UI
  BRAIN -.keeps alive.- SVC
```

## The pieces

| Piece | Where | What it does |
|---|---|---|
| **Agent core** | `android/src/com/navree/openmuse/core/` | Pure Java with no Android imports, so it also runs and is tested on a PC. `MetaClient` streams OpenAI-compatible chat completions. `Agent` runs the tool loop. `Tools` holds tool schemas, the system prompt and result formatting. `Conversation` handles conversations and the atomic file store |
| **Brain** | `Brain.java` | The one agent shared by the app, bubble and assistant. Fans events out to every open page, holds a wake lock during tasks, tracks spending |
| **Phone tools** | `PhoneTools.java`, `Hands.java`, `Phone.java` | From Skiff: 26 tools, the on-screen confirmation gate, the Stop banner, unlock. OpenMuse adds stale-element checks, screenshot→screen coordinate mapping, sensitive-app screenshot blocking and secure-window detection |
| **Pages** | `web/` → `android/assets/web/` | Preact + htm. Served by the app at `https://appassets.androidplatform.net/`, with a strict CSP and no network |
| **Bridge** | `Bridge.java`, [bridge.md](bridge.md) | The contract between pages and Java |
| **Service** | `MuseService.java` | A `specialUse` foreground service while a task runs: progress notification with Stop; lets go after a minute idle |
| **Assistant & bubble** | `AssistService`, `AssistSession`, `Bubble`, `Voice` | From Skiff, now loading the bundled pages |
| **Settings & key** | `Prefs.java` | Model, effort, limits, privacy. API key encrypted with Android Keystore. Monthly spend |

## One task, step by step

```mermaid
sequenceDiagram
  participant U as You
  participant A as Agent
  participant M as Muse (Spark/Wonder)
  participant P as Phone tools
  U->>A: "Reply to Mom that I'll call at 8"
  A->>M: system prompt + history + request + phone context (stream)
  M-->>A: tool_call read_screen
  A->>P: read_screen
  P-->>A: numbered elements (wrapped as untrusted)
  A->>M: …tool result
  M-->>A: tool_call type {id, text, submit}
  A->>P: type → risky? ask on the phone
  P-->>U: Allow / Deny prompt
  U-->>P: Allow
  P-->>A: ok + screen after
  A->>M: …tool result
  M-->>A: "Sent: I'll call at 8." (streamed)
  A-->>U: answer (spoken in assistant mode)
```

Each model step:
1. Build the messages: system prompt (time, zone, device, language, safety
   rules, app notes), compact history (earlier requests and answers only), and
   this task's messages with old screens and screenshots elided.
2. Stream the completion. Text deltas go straight to the page; tool calls are
   assembled by index.
3. Validate each call's arguments, run the tools one after another, and turn
   results into text. Screens are wrapped as untrusted data; a screenshot is
   attached as an image in a follow-up user message.
4. Check for loops, auto-escalation, the step cap and the spending cap. Save
   the conversation (journal). Repeat.

## Models

| Setting | Behaviour |
|---|---|
| **Spark** (default) | `muse-spark-*`: fast and cheap, good for most phone tasks. Default effort `low` keeps steps quick |
| **Wonder** | `muse-wonder-*`: strongest, about 3–5× the price. For long multi-app tasks and tricky screens |
| **Auto** | Spark drives; Wonder takes over after 3 failed steps, a loop warning, or 15 steps |

Ids come from `GET /v1/models` (Setup → Test) and are re-discovered if a
request says the model doesn't exist.

## Why no Ubuntu any more

Skiff ran Claude Code, which needs Node and a Linux userland, so it shipped
proot, Ubuntu and a Go server, and had to target Android 9 (API 28) to run
binaries. OpenMuse calls an HTTPS API instead. The APK is a few MB with no
setup download, targets Android 15, and keeps every phone-control feature.
What went away with Linux: the terminal, file editor, preview pane, Git and
Whisper.
