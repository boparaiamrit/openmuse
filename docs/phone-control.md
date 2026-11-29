# Phone Control

OpenMuse controls your Android phone directly when you ask: reading the live accessibility hierarchy or taking a screenshot, tapping, long-pressing, typing, scrolling, swiping, launching apps, playing music, setting alarms and timers, drafting messages and calendar events, and checking recent notifications. It works identically from **Chat**, **Voice mode**, the **Floating bubble**, and the **Side-button assistant**.

---

## 1. Turning It On

1. Open **OpenMuse → Setup → Phone control → Turn on** (opens **Settings → Accessibility → Installed apps → OpenMuse phone control → On**).
2. **Android 13+ "Restricted setting":** When an APK is installed from a file rather than Play Store, Android greys out its accessibility toggle on first try. Fix it once:
   - Open **OpenMuse → Setup → Phone control → Open App info** (or long-press the OpenMuse icon → **App info**).
   - Tap the **⋮** menu (top right) → **Allow restricted settings** and authenticate.
   - Return to **Accessibility → Installed apps → OpenMuse phone control** and switch it **On**.
3. **Google Play Protect (India & select regions):** Enhanced fraud protection blocks sideloaded APKs that declare an `AccessibilityService`. Install with **Play Store → profile → Play Protect → ⚙ → Scan apps with Play Protect: Off**, install `openmuse.apk`, then turn Play Protect right back **On**.

---

## 2. On-Phone Safety Gate

Safety is enforced by Java code on the phone (`PhoneTools.java` and `Hands.java`), never left to prompt obedience alone:

- **Top Stop banner:** Whenever OpenMuse taps, types, or scrolls, a pill banner appears at the top of the screen showing what it is doing and a **Stop** button. Tapping **Stop** cancels the in-flight Meta API stream immediately and blocks every further phone action until you resume or start a new request.
- **Ask before (`Setup → Phone control`):**
  - **Risky actions** *(default)*: Buttons matching consequential verbs (`send`, `pay`, `buy`, `order`, `checkout`, `confirm`, `delete`, `remove`, `uninstall`, `transfer`, `call`, `post`, `publish`, `submit`, `sign out`, `reset`, etc.) and **every single action** inside banking, UPI, wallet, crypto, authenticator, or password-manager apps pause on screen with **Deny / Allow all (30 min) / Allow**.
  - **Every action:** Prompts on screen before every tap, keystroke, or app launch.
  - **Never ask:** Unattended execution for trusted tasks.
- **Sensitive-app screenshot shield:** Screenshots of banking, UPI, wallet, and password-manager apps are **blocked by default** (`Setup → Privacy`), and apps with `FLAG_SECURE` black screenshots are detected automatically so the agent falls back to `read_screen`.
- **Passwords & calls:** Android Accessibility masks password fields (`••••`), unlocking uses Android's native biometric/PIN `KeyguardManager` prompt, and direct `ACTION_CALL` intents are refused (OpenMuse can only open the dialler).

---

## 3. All 26 Tools

| Tool | What it does |
|---|---|
| `read_screen` | Active foreground app, screen dimensions, and numbered visible elements (`[id] Role "label" (tap, field, scroll) @x,y`), wrapped as untrusted screen data |
| `screenshot` | Downscaled JPEG (max `1080 px` long edge) plus both image and physical screen dimensions for canvas, map, game, or Flutter UIs |
| `tap`, `long_press` | Act by element `id` (verified live via `refresh()`), visible `text`, or `x,y` (with `from_screenshot=true` auto-rescaling to physical pixels) |
| `type` | Enter text into a field (replace or `append`), optionally triggering IME `submit` |
| `scroll`, `swipe` | Scroll lists (`down`, `up`, `left`, `right`) or dispatch custom swipe gestures |
| `press_key` | System actions: `back`, `home`, `recents`, `notifications`, `quick_settings`, `lock`, `screenshot` |
| `wait_for` | Poll up to `30 s` until target text appears on screen |
| `open_app`, `list_apps` | Launch any installed app by display name or package name; list launcher apps |
| `open_url`, `start_intent` | Open links, deep links (`whatsapp://send…`, `google.navigation:q=…`), and arbitrary non-call Android intents |
| `play_music`, `media` | Play from search in YouTube Music, Spotify, or default player; control playback (`play`, `pause`, `next`, `previous`, `set_volume`, `mute`) |
| `set_alarm`, `set_timer`, `add_calendar_event` | Native Clock alarms/timers (`EXTRA_SKIP_UI`) and pre-filled Calendar events |
| `compose_message`, `share_text` | Draft SMS/email, open the phone dialler (`ACTION_DIAL`), or open Android's Share sheet |
| `open_settings` | Jump straight to Wi-Fi, Bluetooth, Display, Sound, Battery, Apps, Location, Notifications, or Do Not Disturb settings |
| `notifications`, `clipboard` | Recent notifications observed while phone control was active; read or copy clipboard text |
| `unlock`, `back_to_openmuse`, `phone_status` | Trigger Android's native unlock prompt, return to OpenMuse, or check lock/screen/battery/foreground state |
