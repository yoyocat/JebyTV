<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <a href="README.md">中文</a> · <strong>English</strong>
</p>

# JebyTV

A lightweight Emby client for **resource-constrained Android TV devices**, requiring **Android 6.0 / API 23 or newer**. The server does not transcode, and many TVs lack a DTS hardware decoder. JebyTV does source picking, audio/subtitle selection and decoder fallback on the device—so the only buttons anyone needs are **Play** and **Back**.

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-armeabi--v7a-F5C842" alt="armeabi-v7a">
</p>

---

## Why it exists

This design comes from measurements on a real server and a real TV, not from generic assumptions.

| Constraint | Measured result | Client requirement |
|---|---|---|
| Server transcoding | `SupportsTranscoding: false` | Direct stream original files only |
| Library codecs | ~46% E-AC3, 21% DTS, 25% 10-bit HEVC | No DTS hardware decoder: FFmpeg fallback is mandatory |
| Device identity | Emby servers can enforce a device whitelist; unauthorized calls return 403 | DeviceId must be visible and editable |
| Runtime | ~128 MB heap ceiling | No Compose, no Leanback; strict image and list memory budgets |
| Network | ~20 Mbps, RTT ~205 ms | Bitrate must be part of source scoring |

In short: **put Kodi-level decoding inside a four-screen shell.**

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

## Key features

- **Phone QR input**: the login and search screens start a short-lived LAN service; scan the QR code on your phone to type credentials or a title. The URL carries a one-time token and the service stops when you leave the screen.
- **Dynamic library tabs**: tabs come from `/Users/{uid}/Views`. New or renamed libraries appear after refresh; unused ones can be hidden in settings.
- **No home-screen flicker**: returning from detail or player reuses cached lists and only updates progress—no refetch, no lost focus.
- **Automatic source picking**: scores sources by codec, resolution, bit depth, audio track, bitrate, container and direct-play support. Chinese audio is preferred; unknown streams are ranked last.
- **Automatic decoder fallback**: hardware decoding first (`EXTENSION_RENDERER_MODE_ON`), then FFmpeg software decoding, then the next source. No "choose a decoder" dialogs.
- **Progress sync**: reports playback start, progress every 10 seconds, and stop events to Emby; detail page refreshes progress after returning.
- **Old-TV friendly**: a global crash guard restarts at most 3 times within 2 minutes and returns to Home; image cache is capped at 12% of max heap.
- **Chinese error messages**: unauthorized device, timeout, bad credentials and unplayable sources all get clear messages instead of a black screen.

---

## Architecture

<p align="center">
  <img src="docs/assets/architecture.svg" alt="JebyTV architecture" width="1000">
</p>

The server only provides file streams. The client handles authentication, browsing, source selection, decoding and progress reporting. Image parameters and playback URLs follow whatever the server returns; those adaptations are encapsulated in `EmbyClient`.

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

---

## Tech stack

| Layer | Choice | Version / note |
|---|---|---|
| Language | Kotlin | 2.2.10 |
| Build | AGP + Gradle | 8.11.1 / 8.13 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | `armeabi-v7a` only | 32-bit ABI requirement |
| Player | Media3 ExoPlayer | 1.11.1 (1.12+ requires minSdk 24) |
| Software decoder | nextlib-media3ext | 1.11.1-0.19.0: DTS, TrueHD, AV1, ASS, etc. |
| Network | OkHttp + media3-datasource-okhttp | 4.12.0 |
| Serialization | kotlinx-serialization-json | 1.7.3 |
| Coroutines | kotlinx-coroutines-android | 1.8.1 |
| Images | Coil | 2.7.0; no crossfade, capped memory cache |
| UI | Native View + RecyclerView | No Compose / Leanback |
| QR code | ZXing core | 3.4.1, local jar for offline builds |

---

## Build and install

You need JDK 17, Android SDK Platform 36, Build-Tools 36.0.0 and Gradle 8.13. No NDK is required: FFmpeg libraries come from the nextlib AAR.

```bash
# Run from the project root
gradle assembleDebug

# Install on the TV (replace with your TV address)
adb connect <TV-IP>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

You can also open the project root directly in Android Studio. This workspace includes a local, uncommitted toolchain; in PowerShell, source it first:

```powershell
. .\toolchain\env.ps1
gradle assembleDebug
```

> Note: `android.builder.sdkDownload=false` and `buildToolsVersion = "36.0.0"` in `gradle.properties` are required after real-world build failures—do not remove them.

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
2. Enter the server URL, username and password—or scan the QR code on screen and fill in the form on your phone (phone and TV must be on the same LAN).
3. If the server enforces a device whitelist, send the **Device ID** shown in Settings to the server administrator. Unauthorized calls return `403 invalid device identity`.
4. Settings can toggle "show all titles", subtitle mode, visible tabs and DeviceId. By default, likely-unplayable items are hidden.

---

## Project structure

```text
JebyTV/
├── app/
│   ├── libs/                       # local ZXing jar
│   └── src/main/
│       ├── java/com/remby/tv/
│       │   ├── api/                # Emby API and models
│       │   ├── data/               # session, source picker, filters, language prefs
│       │   ├── net/LanBridge.kt    # phone QR input channel
│       │   └── ui/                 # login / home / detail / player
│       └── res/                    # layouts, drawables, theme
├── docs/assets/                    # README images
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── RembyTV-方案.md                 # measurement notes and design rationale (Chinese)
```

---

## Known limits

- Built for resource-constrained Android TV environments: Android 6.0 / API 23+, `armeabi-v7a`, and a ~128 MB heap ceiling. Other TVs still need revalidation of codec combinations and memory settings.
- Server API details vary by deployment (playback paths, image parameters, search result limits, etc.). The client adapts to them, but it is not a universal Emby client.
- With no server-side transcoding, 4K or >20 Mbps sources may still stutter.
- The UI copy is currently Chinese only.
- Screenshots come from a real library and are for illustration only.

---

## Credits

This is a personal custom client and is not affiliated with Emby. Playback is powered by [Media3](https://developer.android.com/media/media3), [nextlib-media3ext](https://github.com/anilbeesetti/nextlib) and FFmpeg.
