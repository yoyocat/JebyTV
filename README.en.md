<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <a href="README.md">中文</a> · <strong>English</strong>
</p>

# JebyTV

A general-purpose **Emby / Jellyfin client for Android TV**, requiring **Android 6.0 / API 23** or newer, with both 32-bit and 64-bit builds.

Picking a title, a source, an audio track, a decoder: all of it happens inside the client and is automatic by default. A few presses on the remote and the film starts, elderly family members included. A modern TV gets the full feature set; constrained boxes such as the Xiaomi TV 4A, with roughly 128 MB of heap and no DTS hardware decoding, run it just as well.

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/Emby%20%2B%20Jellyfin-4285F4" alt="Emby and Jellyfin">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-32%20%2F%2064-F5C842" alt="32-bit and 64-bit ABIs">
</p>

---

## Why it works on old TVs too

Nothing beyond what is needed. No flashy interface effects; the focus is playback and nothing else.

| Constraint | Measured | What the client does |
|---|---|---|
| Server transcoding | `SupportsTranscoding: false` | Direct-plays the original file and prefers sources that can play as-is |
| Library codecs | ~46% E-AC3, 21% DTS, 25% 10-bit HEVC | Hardware decoding first, FFmpeg software decoding on failure, then the next source |
| Device identity | Emby / Jellyfin can enforce a device whitelist; unauthorized calls return 403 | DeviceId is a visible, editable setting |
| Runtime | ~128 MB heap ceiling | Native View + RecyclerView, no Compose / Leanback; images and lists both keep memory in check |
| Remote | D-pad only, no mouse or keyboard | Focus paths everywhere; advanced options hidden by default, QR input instead of typing |

---

## Key features

- **Two backends**: detects Emby / Jellyfin at startup; endpoints, authentication, image parameters and direct-stream URLs are described by `ServerProfile`, and everything above depends only on the `MediaServer` interface.
- **Phone QR input**: the login and search screens start a short-lived service on the LAN; scan the QR code with a phone to fill in credentials or a title, so nobody types with the remote. The service lives only on those screens, and the URL carries a random token.
- **Dynamic library tabs**: tabs come from `/Users/{uid}/Views`. Libraries added or renamed on the server appear after a refresh; unused ones can be hidden in settings.
- **Automatic source picking**: scores by codec, resolution, bit depth, audio track, bitrate, container and direct-play support; Chinese audio is preferred, and sources with unknown stream information drop straight to the bottom. Settings offer Balanced / Quality First / Speed First.
- **Automatic decoder fallback**: hardware first (`EXTENSION_RENDERER_MODE_ON`), then FFmpeg software decoding, then the next source; no "choose a decoder" dialog at any point.
- **Progress sync**: reports on start, pause, seek and stop instead of polling on a timer. The detail page refreshes progress on return.
- **Large-screen layout**: 4K and 8K panels are classified by dp width, so a low-density set that reports `density=1.0` gets larger cards and recomputed column counts instead of shrinking into a corner; posters are requested at a resolution that follows screen density, so 8K does not get a blurry upscale. Interface density can be overridden in settings.
- **Diagnosable**: playback failures are classified as network / renderer / format / audio output; Settings shows device capabilities, runtime tier, screen metrics, the active preset and recent failures.
- **Old-TV friendly**: a global crash guard restarts at most 3 times within 2 minutes and returns Home; image cache is capped per runtime tier.
- **Chinese error messages**: unauthorized device, network timeout, wrong credentials and unplayable sources all get a clear message. No black screen, no crash.

---

## Screenshots

<p align="center">
  <img src="docs/assets/home.jpg" alt="Home: continue watching and recently added" width="560">
</p>
<p align="center"><sub>Home: Continue Watching, Recently Added, library tabs</sub></p>

<table>
  <tr>
    <td align="center"><img src="docs/assets/library-grid.jpg" alt="Library grid" width="480"><br><sub>Library grid · sort / filter</sub></td>
    <td align="center"><img src="docs/assets/detail.jpg" alt="Detail page" width="480"><br><sub>Detail · one primary button, everything else automatic</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/assets/source-picker.jpg" alt="Source picker" width="480"><br><sub>Manual source picking when needed, automatic by default</sub></td>
    <td align="center"><img src="docs/assets/player-controls.jpg" alt="Player controls" width="480"><br><sub>Player · seek bar and playback controls</sub></td>
  </tr>
</table>

---

## Architecture

<p align="center">
  <img src="docs/assets/generic-architecture.svg" alt="JebyTV generic architecture" width="1000">
</p>

The **Pro tier in the diagram is a future option and has not been released**: there is one free build today, split internally into LITE / STANDARD by device capability. The Compose shell, libmpv engine, and the HDR and audio passthrough details are not part of the shipped build.

The server only provides file streams. The client handles authentication, browsing, source picking, decoding and progress reporting; server differences live in `EmbyAdapter` / `JellyfinAdapter` and `ServerProfile`, not scattered through the UI code.

## Playback flow

<p align="center">
  <img src="docs/assets/playback-flow.svg" alt="Playback decision flow" width="1000">
</p>

---

## Tech stack

| Layer | Choice | Version / note |
|---|---|---|
| Server | Emby / Jellyfin | auto-detected; `MediaServer` interface + `ServerProfile` |
| Language | Kotlin | 2.2.10 |
| Build | AGP + Gradle | 8.11.1 / 8.14.8 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | `armeabi-v7a` + `arm64-v8a` | one APK per ABI |
| Runtime tier | LITE / STANDARD | picked from device capability |
| Player | Media3 ExoPlayer | 1.11.1 (1.12+ requires minSdk 24) |
| Software decoding | nextlib-media3ext | 1.11.1-0.19.0, provides DTS / TrueHD / AV1 / ASS |
| Network | OkHttp + media3-datasource-okhttp | 4.12.0 |
| Serialization | kotlinx-serialization-json | 1.7.3 |
| Coroutines | kotlinx-coroutines-android | 1.8.1 |
| Images | Coil | 2.7.0, crossfade off, memory cache capped per tier |
| UI | native View + RecyclerView | no Compose / Leanback |
| QR code | ZXing core | 3.4.1, local jar, builds offline |

---

## Build and install

You need JDK 17, Android SDK Platform 36, Build-Tools 36.0.0 and Gradle 8.14.8. No NDK is required; the FFmpeg libraries come from the nextlib AAR.

```bash
# run from the project root
gradle assembleDebug

# install on the TV (replace with your TV's address)
adb connect <TV-IP>:5555
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

> APKs are split by ABI: `app-arm64-v8a-debug.apk` and `app-armeabi-v7a-debug.apk`. 32-bit TVs such as the Xiaomi TV 4A need the latter; the wrong one fails with `INSTALL_FAILED_NO_MATCHING_ABIS`.

You can also open the project root directly in Android Studio. This workspace ships a local toolchain that is not committed to the repo; in PowerShell, run this first:

```powershell
. .\toolchain\env.ps1
gradle assembleDebug
```

> Note: `android.builder.sdkDownload=false` and `buildToolsVersion = "36.0.0"` in `gradle.properties` are required, added after hitting real build failures. Do not remove them.

**On the server address**: the public build prefills no server; `DEFAULT_SERVER` is empty and the user scans or types it. For a private deployment where you want to skip that step, change the `buildConfigField("String", "DEFAULT_SERVER", ...)` line in `app/build.gradle.kts`. That is the only place; never hardcode the address in Kotlin.

---

## Automatic releases

Pushing a `v*` tag (for example `git tag v0.3.0 && git push origin v0.3.0`) triggers GitHub Actions: it installs the same toolchain versions as a local build, builds the release variant, runs unit tests, signs the APKs and creates a GitHub Release with `JebyTV-<tag>-armeabi-v7a.apk`, `JebyTV-<tag>-arm64-v8a.apk` and `SHA256SUMS.txt`. It can also be started manually from the Actions page with an existing tag to publish; leave it empty and a `manual-*` tag is created from the current commit.

32-bit TVs (the Xiaomi TV 4A) take the `armeabi-v7a` APK. There is exactly one release keystore: `signing/jeby-release.p12` locally, with the password in `signing/keystore.properties` in the same directory (the whole `signing/` directory is gitignored). CI reads the same key from four secrets: `SIGNING_KEYSTORE_BASE64` (the output of `base64 -w0 signing/jeby-release.p12`), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`. Missing any one of them fails the workflow rather than falling back to a debug signature. Local builds and CI share the same key, which is what lets `adb install -r` upgrade in place without losing settings or login state.

> Back up `signing/` separately. Once the keystore is lost, the TV can never install another update; the only way out is uninstall and reinstall.

To produce an installable release build locally (without going through CI):

```powershell
. .\toolchain\env.ps1
gradle assembleRelease -x :app:lintVitalRelease
```

The output is at `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`, already signed, ready for `adb install -r`.

---

## First run

1. Install the APK on the TV and open it.
2. Enter the server address, username and password; or scan the QR code on screen with a phone (phone and TV must be on the same LAN). The server type is detected automatically, so there is nothing to choose.
3. If the server enforces a device whitelist, send the **Device ID** shown on screen to the server administrator for authorization; unauthorized calls return `403 invalid device identity`. The Device ID is generated per machine (16 hex digits) and is shown directly in the error on the first failed login.
4. Settings can switch interface density, source strategy, poster sharpness, subtitle strategy, top tabs, default audio / subtitle language and DeviceId. Advanced options all live in a submenu, keeping the home screen minimal.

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
│       │   ├── data/               # session, source picking, filters, language prefs
│       │   ├── net/LanBridge.kt    # phone QR input channel
│       │   ├── settings/           # interface density, source and poster presets
│       │   └── ui/                 # login / home / detail / player
│       └── res/                    # layouts, drawables, theme
├── docs/assets/                    # README images
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

---

## Known limits

- Supports Android 6.0 / API 23 and newer, 32-bit and 64-bit; verified on a Xiaomi TV 4A, though other old devices still need their codec combinations and memory parameters revalidated.
- Compatible with common Emby / Jellyfin deployments, but playback paths, image parameters and search limits differ by server version, so not every instance is guaranteed to behave the same.
- With no server-side transcoding, 4K or >20 Mbps sources can still stutter.
- The Compose shell, libmpv engine and HDR / audio passthrough details have not shipped; the free build has only LITE / STANDARD tiers.
- The UI copy is Chinese only.
- Screenshots come from a real library and are for illustrating the interface only.

---

## License and credits

This is an independent third-party client, not affiliated with Emby or Jellyfin. Playback comes from [Media3](https://developer.android.com/media/media3), [nextlib-media3ext](https://github.com/anilbeesetti/nextlib) and FFmpeg.

The code is released under **GNU GPL v3.0**; the full text is in [LICENSE](LICENSE). Copyright (C) 2026 yoyo.

GPL is not a preference here; a dependency decides it: `nextlib-media3ext` is GPL-3.0, and it brings the bundled `libavcodec`, `libavformat`, `libass` and other native libraries with it. GPL-3.0 requires derivative works to be released under the same license, so this client cannot be MIT or Apache-2.0 on its own.

If you redistribute an APK, ship the corresponding source with it; modified versions stay under GPL-3.0 as well. The remaining dependencies (AndroidX, Media3, OkHttp, Coil, ZXing) are all Apache-2.0 and compatible with GPL-3.0.
