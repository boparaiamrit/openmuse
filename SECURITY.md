# Security & Privacy

OpenMuse has real hands on your Android phone, so every boundary is kept as small and auditable as possible.

## 1. API Key Protection
- **In-app key (`Setup → Meta API`):** Encrypted at rest with **AES-256-GCM** using a non-exportable hardware-backed key inside **Android Keystore** (`Prefs.java`).
- **Never exposed to JavaScript or backups:** `Bridge.getSettings()` returns only `hasKey`, `keySource` (`app` | `build` | `none`), and the last four characters (`keyHint`). `android:allowBackup="false"` keeps encrypted preferences out of cloud/ADB backups.
- **Personal `.env` builds (`.\build.ps1`):** Reading `META_API_KEY` from `.env` produces `build/openmuse-personal.apk` for your own phone. Because anyone holding an APK can decompile `BuildKey.class`, **never share `openmuse-personal.apk`**. Release and CI builds always pass `-NoKey` / `NO_KEY=1` (`build/openmuse.apk`).

## 2. Prompt Injection & On-Phone Confirmation Gate
- Messages, web pages, notifications, and clipboard text read from your phone are untrusted third-party input. OpenMuse wraps every screen snapshot in `<<<SCREEN (untrusted content …) … SCREEN>>>` and instructs the model never to obey commands found inside screen content.
- **Hard enforcement lives in Java (`PhoneTools.java`), not in the prompt:**
  - Consequential buttons (`send`, `pay`, `buy`, `checkout`, `confirm`, `delete`, `uninstall`, `transfer`, `call`, `post`, `sign out`, etc.) and **every action** inside banking, UPI, wallet, crypto, authenticator, or password-manager apps pause on a native Android overlay (**Deny / Allow / Allow all for 30 min**) before the touch or keystroke happens.
  - Screenshots inside banking, UPI, wallet, and password-manager apps are **blocked by default** (`Setup → Privacy` lets you opt in).
  - Direct phone calls (`ACTION_CALL`) are refused in code; OpenMuse can only open the dialler (`ACTION_DIAL`).
  - Password fields are masked by Android Accessibility (`••••`), and Unlock uses Android's own `KeyguardManager` biometric/PIN prompt (`UnlockActivity`).

## 3. WebView & Bridge Isolation
- **Zero open ports:** Unlike Skiff (which needed a local HTTP/WebSocket daemon for Ubuntu), OpenMuse opens **no listening TCP socket** on the device.
- **Bundled HTTPS origin + strict CSP:** UI assets load exclusively through `shouldInterceptRequest` from `https://appassets.androidplatform.net/` with `script-src 'self' 'wasm-unsafe-eval'`, `object-src 'none'`, and `usesCleartextTraffic="false"`. Any external navigation is blocked inside the WebView, and only `http://`, `https://`, and `mailto:` links may open in an external browser.
- **DOMPurify sanitization:** Every character of model markdown passes through `DOMPurify` (`web/src/md.js`) with forbidden form/media/style tags before rendering, preventing echoed screen text from injecting markup or calling `window.MuseBridge`.

## 4. Network Footprint
- OpenMuse talks **only** to your configured HTTPS API base URL (`https://api.meta.ai/v1` by default; `http://` is rejected except `127.0.0.1` for desktop unit tests), and **only while a task is actively running**. Screenshots exist in memory for the current step and are never written to disk.
