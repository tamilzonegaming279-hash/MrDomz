<div align="center">

<img src="docs/DeepX-Jarvis-Thumbnail.png" alt="DeepX Jarvis v4.7.0" width="420" />

# DeepX Jarvis (`v4.7.0`)

**Live 3D Voice & Screen AI Companion for Android**

[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026–36)-3DDC84?logo=android&logoColor=white)](#build-from-source)
[![Version](https://img.shields.io/badge/Release-v4.7.0%20(build%2071)-8B5CF6)](#release-notes)
[![Tests](https://img.shields.io/badge/Unit%20Tests-325%2F325%20passed-16A34A)](#verification)

Kotlin + Jetpack Compose native Android assistant (`ai.skydive.agent`) combining **real-time Gemini Live duplex voice**, **6 Blender Cycles 3D companions**, **universal zero-hardcoding voice screen control**, **on-device OCR/segmentation & LiteRT-LM support**, **SQLite WAL memory**, and a **local loopback MCP bridge**.

</div>

---

## Features at a Glance

### 1. Six Blender 4.5.17 LTS (Cycles + AgX) 3D Companions
All 6 companions render inside the floating overlay (`118dp`), Home carousel (swipe + arrows), and Live Voice Call overlay with calm, rock-steady speaking posture — **only the pixel-measured obsidian-masked live RMS mouth equalizer animates during speech** (no whole-body vibration):

| Companion | Design |
| --- | --- |
| **AURA 3D** | Pearl ceramic-glass bot, titanium ear-fins, floating ion halo ring, cyan 5-bar equalizer |
| **Winged Visor 3D** | Cyber-falcon crest, 3-tier swept airfoil wings, gyro arc, cyan 5-bar equalizer |
| **Aero 3D** | Matte-slate & solar-amber explorer drone, rabbit-ear antennas, amber 5-bar equalizer |
| **Nova 3D** | Warm cream porcelain cat-ear pet, rose-gold bell, curved tail, pink 5-bar equalizer |
| **Lumi 3D** | Sapphire crystal orb, diamond star finial, gold astrolabe rings, cyan 5-bar equalizer |
| **Pulse 3D** | Titanium-slate hover mecha, samurai horns, hex reactor core, 7-bar cyan equalizer |

Each companion includes 5 animated `256×256` WebP loops (`idle`, `happy`, `wave`, `listen`, `think`) plus 5 crisp `512×512` HD stills (`hero` + `listen`, `think`, `happy`, `wave`) cached via `LruCache` so large Home and Live Call views stay sharp in every state.

### 2. Real-Time Live Voice & Audio Safety
- **Full-duplex Gemini Live Audio (`JarvisLiveAudioEngine.kt`):**
  - `16 kHz` PCM16 uplink with hardware `AcousticEchoCanceler`, `NoiseSuppressor`, and `AutomaticGainControl` (`JarvisLoudAudioEngine.kt`).
  - `24 kHz` PCM16 streaming downlink with native barge-in flush.
  - `16s` turn-stall watchdog (`awaitingReplySinceMs`, `lastServerFrameAtMs`), automatic `HTTP 429` model fallback, reliable `clientContent(turnComplete = true)` tool-result delivery, and last-6-turn context restore from SQLite.
- **Zero audio overlap & API-only voice lock (`NaturalVoicePipeline.kt`):**
  - `stopPlayerAndTrack()` prevents simultaneous `MediaPlayer` / `AudioTrack` / local `TextToSpeech` playback.
  - Suppresses robotic local Android TTS whenever a cloud voice (Gemini / Cartesia) is active.
  - `2.4s` duplicate-utterance suppression.
- **Clean audio mode teardown:** `JarvisLoudAudioEngine.stopAll()` resets `AudioManager.mode` back to `MODE_NORMAL` when a Live Call ends.

### 3. Universal Screen Control & Fast Voice Tap (`sideload` Flavor)
- **Zero hardcoded app/channel/person aliases (`VisibleVoiceTap.kt`):**
  - Matches visible controls across any app via exact → role-stripped → word-boundary → space-collapsed → Devanagari spelled letters → `CrossScriptMatcher` consonant-skeleton (including 1-edit phonetic tolerance with `minLen >= 4` and matching leading consonant) → cross-script Hindi ↔ English → bounded Damerau-Levenshtein similarity.
  - Strict tie rejection (prompts `"show numbers"` instead of guessing wrong).
  - Supports `"show numbers"` → `"tap number three"`, exact normalized coordinates, non-clickable tab leaf tapping, and stationary cursor taps (`"yahan par click karo"`).
- **Fast verified tapping (`SkydiveAccessibilityService.kt`, `ScreenVoice.kt`):**
  - Reuses the freshly scanned Accessibility tree inside `tapPointVerified` (avoids redundant 300–600 ms Binder IPC scans and false OCR fallbacks).
  - `32ms` tap stroke, `95ms` `performVerifiedClick` deadline, `18ms / 35ms` `ScreenVoice` retry waits, and `45ms` live-result reply wait.
- **Safety floor:** Single-use human confirmation tokens for real `Send` / `Pay` / `Delete` / `Transfer` controls (long multi-line chat previews won't falsely block opening a chat), password/PIN/OTP masking, and untrusted screen-data filtering.

### 4. Knowledge, Memory & On-Device ML
- **Parallel Knowledge Matrix** (`education/` + `brain/`): Fetches multi-source visual explanations in parallel.
- **SQLite WAL Memory (`JarvisBrainMemoryDb.kt`):** WAL journaling + `PRAGMA busy_timeout = 3000`, regex boundary hardening (`(?<![A-Za-z0-9])` + `[_\s-]*`) so secrets like `my_otp` and `api_key` cannot be persisted.
- **On-device ML Kit & LiteRT-LM:** Offline Latin + Devanagari OCR, subject segmentation, and optional on-device LLM support (`com.google.ai.edge.litertlm:litertlm-android:0.19.0`).

### 5. Local Loopback MCP Bridge (`127.0.0.1:8789/mcp`)
- Streamable HTTP MCP server (`mcp/McpServer.kt`) with port auto-fallback (`8789..8799`), token rotation, and helper scripts (`pair_antigem_all_agents.sh`, `antigem_live_listener.py`).

---

## Install Guide (Read This First — Android 13–16 & Play Protect)

> **Important:** The warnings below are enforced by **Android OS / Google Play Protect** based on **how the APK is installed**, not bugs in DeepX's code.

### Why Google Play Protect Shows `"App blocked to protect your device"`
On Android phones, Google Play Protect **Enhanced Fraud Protection** automatically blocks APKs installed from **Telegram, WhatsApp, browsers, or file managers** if the APK declares **any** of these 4 permissions:
- `RECEIVE_SMS` / `READ_SMS`
- `BIND_NOTIFICATION_LISTENER_SERVICE` (Notification Reader)
- `BIND_ACCESSIBILITY_SERVICE` (Screen Control)

Because the full **`sideload`** edition declares `Screen Control`, there is **no "Install anyway" button** on that block screen.

### Why `"Scan apps with Play Protect"` Can Be Greyed Out
Google Play Protect locks that toggle whenever **any** cellular call or VoIP/mic session (`AudioManager.MODE_IN_COMMUNICATION`) is active — including an active **DeepX Live Voice Call**:
1. End all phone / WhatsApp / Telegram calls.
2. Close/stop any active **DeepX Live Voice Call** until the **green mic dot** disappears from the top-right status bar.
3. Open **Play Store → Profile icon → Play Protect → Settings gear → Turn off "Scan apps with Play Protect"**.
4. Install **`DeepX-Jarvis-v4.6.3.apk`** (allow *"Install unknown apps"* from your source if asked).
5. *(Recommended)* Turn **Scan apps with Play Protect** back **ON** afterward.

### Why `"Restricted setting"` / Missing `⋮` Three Dots Happens on Android 13–16
Android checks `PackageInstaller.PackageSource` and hides the top-right **`⋮ → Allow restricted settings`** menu in **App info** until you trigger the block once:
1. Open **Settings → Accessibility** *(on Oppo/Realme/OnePlus: Settings → Additional settings → Accessibility → Downloaded apps)* → **MrDomz Screen Control**.
2. Tap the switch **once** → Android shows **"Restricted setting"** → tap **OK**.
3. Open **MrDomz App info** → tap **`⋮` (top right) → Allow restricted settings** → confirm PIN/fingerprint.
4. Return to **Accessibility → MrDomz Screen Control** and toggle it **ON**.

> On some **Android 15/16** OEM builds, the `⋮` menu is hidden entirely for raw file-manager sideloads. In that case, uninstall and install via a Play Store session installer (e.g., **SAI** or **APKMirror Installer**) or via computer:
> ```bash
> adb install -r DeepX-Jarvis-v4.6.3.apk
> ```

---

## Build Flavors

Defined in [`app/build.gradle.kts`](app/build.gradle.kts):

| Flavor | Screen Control / Accessibility | SMS / Notification Reader | Best For |
| --- | --- | --- | --- |
| **`sideload`** | Yes | Yes | Full autonomous phone control (`DeepX-Jarvis-v4.6.3.apk`) |
| **`voiceLite`** | No | No | Direct WhatsApp/Telegram sharing with zero Play Protect EFP or Restricted Settings blocks |
| **`playStore`** | No | No | Google Play AAB compliance (bundles 16 KB-aligned `liblitertlm_jni.so`) |

---

## Build from Source

**Requirements:** JDK 17–21, Android SDK (`compileSdk = 36`, `minSdk = 26`, `targetSdk = 36`), Gradle wrapper included (`8.10.2`).

```bash
# Run unit tests (both debug and release variants)
./gradlew testSideloadDebugUnitTest testSideloadReleaseUnitTest

# Build full Screen Control release APK
./gradlew assembleSideloadRelease

# Build Play Protect-safe Voice-only release APK
./gradlew assembleVoiceLiteRelease

# Build Google Play flavor
./gradlew assemblePlayStoreRelease
```

### Public Release Signing
By default (when `SKYDIVE_KEYSTORE_PATH` is unset), release builds fall back to the local Android debug keystore (v2 signing). Before distributing public updates, set these environment variables so Gradle enables `release` signing (`v1`, `v2`, `v3`, `v4`):

```bash
export SKYDIVE_KEYSTORE_PATH=/path/to/release.keystore
export SKYDIVE_KEYSTORE_PASSWORD=...
export SKYDIVE_KEY_ALIAS=...
export SKYDIVE_KEY_PASSWORD=...
```

---

## Project Structure

```text
app/src/main/java/ai/skydive/agent/
├── accessibility/   # AccessibilityService, visual tap proof, screen reliability
├── agent/           # PhoneAgentBackend, MediaAndFileHub
├── automation/      # VisibleVoiceTap, ScreenVoice, InstagramVoice, VoiceNumbers, SmartTaskPilot
├── brain/           # HybridJarvisBrain, AutonomousScreenAgent, GeminiModelDiscovery, LiteRT-LM
├── capabilities/    # ContactsAndCommsHub, SystemSettingsHub, ImageToolsHub, MacroHub, WindowControlHub
├── control/         # ExecutionControlGate, takeover safety
├── core/            # AgentPrefs, JarvisBrainMemoryDb (SQLite WAL), SecurePreferences
├── education/       # VisualLessonPanel, LessonPresenter, parallel explanations
├── holo/            # HoloImageEngine, JarvisHoloOverlayManager
├── mcp/             # Local loopback Streamable HTTP MCP server & AntiGem helper
├── overlay/         # Floating 3D companion HUD, cursor, highlights, live captions
├── permissions/     # PermissionChecker, Android 14+ Selected Photos support
├── screen/          # ScreenActionCoordinator, tree reader, active window resolver
├── security/        # Safety & prompt-injection guards
├── service/         # McpService, SkydiveNotificationService, BootReceiver, Quick Tile
├── ui/              # Jetpack Compose screens, Automation Studio, 6x 3D companion views
├── vision/          # ScreenVisionStreamer, LiveScreenMemoryEngine
└── voice/           # JarvisLiveAudioEngine, JarvisLoudAudioEngine, NaturalVoicePipeline, CartesiaTtsClient
app/src/main/assets/ # 6x Blender 3D companions (loops + 512x512 HD stills), fonts
app/src/sideload/    # Full screen control manifest
app/src/voiceLite/   # Play Protect-safe voice-only manifest
app/src/playStore/   # Play Store manifest
app/src/test/        # 57 JUnit + Robolectric test suites (322 tests)
```

---

## Release Notes

### `v4.6.3` (`versionCode = 70`)
- Added **3-Step Unlock** helper right under Screen Control on Permissions screen and routed Automation Studio restricted-permission hints directly to it.
- Reordered Settings → Permissions so **Screen Control (Accessibility)** appears above **Restricted Setting Help (Android 13+)**, and changed the dialog's primary button to **1. Open Screen Control** (plus Oppo/Realme/OnePlus menu path).
- Fixed permanently-denied runtime permission taps (`Microphone`, `Notifications`, `Contacts`, `Phone Calls`, `Direct SMS`) to open **App info → Permissions** with a toast instead of failing silently.
- Added Android 14+ Selected Photos Access (`READ_MEDIA_VISUAL_USER_SELECTED`) to `sideload/AndroidManifest.xml` and `PermissionChecker.kt`.
- Updated stale `app-sideload-release.apk` / `app-voiceLite-release.apk` labels inside the unlock dialog.

See [`RELEASE-4.6.3.md`](RELEASE-4.6.3.md) for full release notes and SHA-256 checksums.

---

## Verification

Latest build (`./gradlew testSideloadDebugUnitTest testSideloadReleaseUnitTest assembleSideloadRelease`):
- `testSideloadDebugUnitTest`: **57 suites, 322 tests, 0 failures, 0 errors, 0 skipped**
- `testSideloadReleaseUnitTest`: **57 suites, 322 tests, 0 failures, 0 errors, 0 skipped**
- `lintVitalSideloadRelease` + `minifySideloadReleaseWithR8` + `assembleSideloadRelease`: **BUILD SUCCESSFUL**
- `zipalign -c -P 16 -v 4 DeepX-Jarvis-v4.6.3.apk`: **Verification successful** (all 4 ABIs: `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`)
- `apksigner`: Valid v2 signature (built with local Android debug certificate; `testOnly` and `debuggable` are not set).

> **Note:** Tested via JUnit/Robolectric unit tests and static APK verification (`aapt2`, `zipalign`, `apksigner`). Not yet live-tested across physical Android 15/16 devices from every OEM.

---

## Security Note
No real API keys or keystores are committed to this repository. Unit test files contain placeholder strings only (e.g., `AIzaSyFakeKey...`, `sk_car_dummy_test_key_123`). Configure your own Gemini / Cartesia API keys inside the app at runtime.
