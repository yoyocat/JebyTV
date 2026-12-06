<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <a href="README.md">中文</a> · <strong>English</strong>
</p>

# JebyTV

A general-purpose **Emby / Jellyfin client for Android TV**, requiring **Android 6.0 / API 23 or newer**, with both 32-bit and 64-bit builds.

Source picking, audio and subtitle selection, and decoder fallback all happen on the device and are automatic by default—the only buttons anyone needs are **Play** and **Back**. A modern TV gets the full feature set; constrained boxes such as the Xiaomi TV 4A, with roughly 128 MB of heap and no DTS hardware decoder, run just as well.

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/Emby%20%2B%20Jellyfin-4285F4" alt="Emby and Jellyfin">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-32%20%2F%2064-F5C842" alt="32-bit and 64-bit ABIs">
</p>

---

## One core, two runtime tiers

At startup the app collects Android version, ABI, heap limit, decoder list and total RAM, then picks `LITE` or `STANDARD`:

| | LITE | STANDARD |
|---|---|---|
| Trigger | API < 26, or 32-bit, or heap < 160 MB | API ≥ 26, 64-bit and heap ≥ 160 MB |
| Image cache cap | 10% of max heap | 16% |
| Detail poster max height | 480 px | 720 px |
| Playback buffer window | 15–60 s | 20–90 s |
| Buffer budget | 1/8 of total RAM, clamped to 64–256 MB | same |
| Focus animation | half scale, 60 ms | full scale, 90 ms |

**The tier is decided at runtime, not shipped as two products.** The same APK switches to STANDARD on a capable box and back to LITE on an old TV. There is one free product today, split into `armeabi-v7a` and `arm64-v8a` APKs by ABI.

---

## Why it still works on old TVs

This client started out as a build for one Xiaomi TV 4A. The numbers below were measured against a real server and a real library, not assumed for compatibility. It is a general client now, but these constraints remain the defaults—that is the part other TV clients tend to skip.

| Constraint | Measured | What the client does |
|---|---|---|
| Server transcoding | `SupportsTranscoding: false` | Direct-streams original files and prefers sources that can play directly |
| Library codecs | ~46% E-AC3, 21% DTS, 25% 10-bit HEVC | Hardware decoding first, FFmpeg software fallback, then the next source |
| Device identity | Emby / Jellyfin can enforce a device whitelist; unauthorized calls return 403 | DeviceId is visible and editable in Settings |
| Runtime | ~128 MB heap ceiling | Native View + RecyclerView, no Compose / Leanback, strict image and list memory budgets |
| Remote control | D-pad only, no mouse or keyboard | Full D-pad focus paths; advanced options hidden, QR input instead of typing |

Kodi-level decoding fallback inside a four-screen shell—without giving up the full experience on modern televisions.

---

## Key features

- **Two backends**: detects Emby or Jellyfin at login; endpoints, authentication, image parameters and direct-stream URLs are described by `ServerProfile`, and the UI only depends on the `MediaServer` interface.
- **Phone QR input**: the login and search screens start a short-lived LAN service; scan the QR code on your phone to enter credentials or a title. The URL carries a one-time token and the service stops when you leave the screen.
- **Dynamic library tabs**: tabs come from `/Users/{uid}/Views`. New or renamed libraries appear after refresh; unused ones can be hidden in settings.
- **No home-screen flicker**: returning from detail or player reuses cached lists and only updates progress—no refetch, no lost focus.
- **Automatic source picking**: scores sources by codec, resolution, bit depth, audio track, bitrate, container and direct-play support. Chinese audio is preferred; unknown streams are ranked last. Settings offer Balanced / Quality First / Speed First.
- **Automatic decoder fallback**: hardware decoding first (`EXTENSION_RENDERER_MODE_ON`), then FFmpeg software decoding, then the next source. No "choose a decoder" dialogs.
- **Progress sync**: reports playback start, progress every 10 seconds and stop events; the detail page refreshes progress on return.
- **Large-screen layout**: 4K sets that report themselves as low-density (e.g. `density=1.0`) get larger cards and recomputed column counts instead of shrinking into a corner. Interface density can be overridden in settings.
- **Diagnosable failures**: playback errors are classified as network / renderer / format / audio-sink; Settings shows device capabilities, runtime tier, screen metrics, active presets and recent failures.
- **Old-TV friendly**: a global crash guard restarts at most 3 times within 2 minutes and returns Home; image cache is capped according to the runtime tier.
- **Chinese error messages**: unauthorized device, timeout, bad credentials and unplayable sources all get clear messages instead of a black screen.

---

## Screenshots

<p align="center">
  <img src="docs/assets/home.jpg" alt="Home screen with continue watching and recently added" width="560">
</p>
<p align="center"><sub>Home: Continue Watching, Recently Added, library tabs</sub></p>

<table>
  <tr>
    <td align="center"><img src="docs/assets/library-grid.jpg" alt="Library grid" width="480"><br><sub>Library grid · sort and filter</sub></td>
    <td align="center"><img src="docs/assets/detail.jpg" alt="Detail page" width="480"><br><sub>Detail: one primary button, everything else automatic</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/source-picker.jpg" alt="Source picker" width="480"><br><sub>Manual source picker, automatic by default</sub></td>
    <td align="center"><img src="docs/assets/player-controls.jpg" alt="Player controls" width="480"><br><sub>Player: seek bar and playback controls</sub></td>
  </tr>
</table>

---

## Architecture

<p align="center">
  <img src="docs/assets/generic-architecture.svg" alt="JebyTV generic architecture" width="1000">
</p>

The **Pro tier in the diagram is a future option and has not been released**: there is one free product today, with LITE / STANDARD runtime tiers inside it. The Compose shell, libmpv engine, HDR and audio passthrough controls are not part of the shipped build.

The server only provides file streams. The client handles authentication, browsing, source selection, decoding and progress reporting; server-specific differences live in `EmbyAdapter` / `JellyfinAdapter` and `ServerProfile` rather than being scattered through the UI code.

## Playback flow

<p align="center">
  <img src="docs/assets/playback-flow.svg" alt="Playback decision flow" width="1000">
</p>

High-priority source scoring rules:

| Dimension | Rule |
|---|---|
| Metadata | No `MediaStreams` → `-200`; rank last |
| Video codec | H.264 / MPEG2: no penalty; HEVC: `-4`; others: `-150` |
| Resolution | >1600p: `-45`; >1080p: `-15` |
| Bit depth | 10-bit: `-8` |
| Audio | DTS / MLP: `-14`; >6-channel TrueHD: `-22` |
| Bitrate | Linear penalty above 12 Mbps |
| Bonus | MP4 container: `+2`; direct play supported by server: `+3` |

Quality First and Speed First presets adjust the resolution penalties and bitrate cap; Balanced is exactly the table above.

---

## Tech stack

| Layer | Choice | Version / note |
|---|---|---|
| Server | Emby / Jellyfin | Auto-detected; `MediaServer` interface + `ServerProfile` |
| Language | Kotlin | 2.2.10 |
| Build | AGP + Gradle | 8.11.1 / 8.14.8 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | `armeabi-v7a` + `arm64-v8a` | One APK per ABI |
| Runtime tier | LITE / STANDARD | Picked from device capabilities |
| Player | Media3 ExoPlayer | 1.11.1 (1.12+ requires minSdk 24) |
| Software decoder | nextlib-media3ext | 1.11.1-0.19.0: DTS, TrueHD, AV1, ASS, etc. |
| Network | OkHttp + media3-datasource-okhttp | 4.12.0 |
| Serialization | kotlinx-serialization-json | 1.7.3 |
| Coroutines | kotlinx-coroutines-android | 1.8.1 |
| Images | Coil | 2.7.0; no crossfade, memory cap per runtime tier |
| UI | Native View + RecyclerView | No Compose / Leanback |
| QR code | ZXing core | 3.4.1, local jar for offline builds |

---

## Build and install

You need JDK 17, Android SDK Platform 36, Build-Tools 36.0.0 and Gradle 8.14.8. No NDK is required: FFmpeg libraries come from the nextlib AAR.

```bash
# Run from the project root
gradle assembleDebug

# Install on the TV (replace with your TV address)
adb connect <TV-IP>:5555
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

> APKs are split by ABI: `app-arm64-v8a-debug.apk` and `app-armeabi-v7a-debug.apk`. 32-bit TVs such as the Xiaomi TV 4A need the latter; installing the wrong one fails with `INSTALL_FAILED_NO_MATCHING_ABIS`.

You can also open the project root directly in Android Studio. This workspace includes a local, uncommitted toolchain; in PowerShell, source it first:

```powershell
. .\toolchain\env.ps1
gradle assembleDebug
```

> Note: `android.builder.sdkDownload=false` and `buildToolsVersion = "36.0.0"` in `gradle.properties` are required after real-world build failures—do not remove them.

**Server address**: the public build does not prefill any server; `DEFAULT_SERVER` is empty and the address is entered or scanned on the TV. For a private deployment, change `buildConfigField("String", "DEFAULT_SERVER", ...)` in `app/build.gradle.kts`—that is the only place, never hardcode it in Kotlin.

---

## Automatic releases

Pushing a `v*` tag (for example `git tag v0.3.0 && git push origin v0.3.0`) triggers GitHub Actions: it installs the same toolchain versions, builds the release variant, runs unit tests, signs the APKs and publishes a GitHub Release with `JebyTV-<tag>-armeabi-v7a.apk`, `JebyTV-<tag>-arm64-v8a.apk` and `SHA256SUMS.txt`. You can also run it manually from the Actions tab, optionally providing an existing tag; leaving it empty creates a `manual-*` tag from the current commit.

The 32-bit Xiaomi TV 4A needs the `armeabi-v7a` APK. There is exactly one release keystore: `signing/jeby-release.p12` locally, with its password in `signing/keystore.properties` (the whole `signing/` directory is gitignored). CI reads the same key from four secrets: `SIGNING_KEYSTORE_BASE64` (output of `base64 -w0 signing/jeby-release.p12`), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`. If any of them is missing the workflow fails instead of falling back to a debug signature. Because local builds and CI share the key, `adb install -r` upgrades in place and keeps settings and login state.

> Back up `signing/`. Lose the keystore and the TV can never install another update—only uninstall and reinstall.

To produce an installable release build locally:

```powershell
. .\toolchain\env.ps1
gradle assembleRelease -x :app:lintVitalRelease
```

The signed APK lands in `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`.

---

## First run

1. Install and open the APK on the TV.
2. Enter the server URL, username and password—or scan the QR code on screen and fill in the form on your phone (phone and TV must be on the same LAN). The server type is detected automatically; there is nothing to choose.
3. If the server enforces a device whitelist, send the **Device ID** shown in Settings to the server administrator. Unauthorized calls return `403 invalid device identity`. The Device ID is generated per install (16 hex digits) and shown in the error on first login failure.
4. Settings can toggle interface density, source strategy, poster sharpness, subtitle mode, visible tabs, default audio/subtitle language and DeviceId. Advanced options live in a secondary menu so the home screen stays simple.

---

## Project structure

```text
JebyTV/
├── app/
│   ├── libs/                       # local ZXing jar
│   └── src/main/
│       ├── java/com/remby/tv/
│       │   ├── api/                # Emby / Jellyfin adapters and shared models
│       │   ├── capability/         # device capability probe, runtime tiers
│       │   ├── data/               # session, source picker, filters, language prefs
│       │   ├── net/LanBridge.kt    # phone QR input channel
│       │   ├── settings/           # layout, source and poster presets
│       │   └── ui/                 # login / home / detail / player
│       └── res/                    # layouts, drawables, theme
├── docs/assets/                    # README images
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

---

## Known limits

- Supports Android 6.0 / API 23 and newer on 32-bit and 64-bit devices; verified on a Xiaomi TV 4A. Other constrained TVs still need their codec combinations and memory settings revalidated.
- Works with common Emby / Jellyfin deployments, but playback paths, image parameters and search limits vary by server version—not every instance behaves identically.
- With no server-side transcoding, 4K or >20 Mbps sources may still stutter.
- The Compose shell, libmpv engine and HDR / audio passthrough controls have not shipped; the free build has only LITE and STANDARD tiers.
- The UI copy is currently Chinese only.
- Screenshots come from a real library and are for illustration only.

---

## Credits

This is an independent third-party client and is not affiliated with Emby or Jellyfin. Playback is powered by [Media3](https://developer.android.com/media/media3), [nextlib-media3ext](https://github.com/anilbeesetti/nextlib) and FFmpeg.

The code is released under the **GNU GPL v3.0**; the full text is in [LICENSE](LICENSE). Copyright (C) 2026 yoyo.

That is a constraint rather than a preference: `nextlib-media3ext` is GPL-3.0, and it brings the bundled `libavcodec`, `libavformat` and `libass` binaries with it. GPL-3.0 requires derivative works to ship under the same terms, so the client cannot be MIT or Apache-2.0 on its own.

If you redistribute an APK, ship the corresponding source as well, and keep modified versions under GPL-3.0. The remaining dependencies (AndroidX, Media3, OkHttp, Coil, ZXing) are Apache-2.0 and compatible.
