<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.2.10">
  <img src="https://img.shields.io/badge/Media3-1.11.1-4285F4" alt="Media3 1.11.1">
  <img src="https://img.shields.io/badge/Emby%20%2B%20Jellyfin-4285F4" alt="Emby and Jellyfin">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-32%20%2F%2064-F5C842" alt="32-bit and 64-bit ABIs">
  <img src="https://img.shields.io/github/downloads/yoyocat/JebyTV/total?label=Downloads&color=0369A1&logo=github&logoColor=white" alt="Total downloads">
</p>

<p align="center">
  <a href="README.md">中文</a> · <strong>English</strong>
</p>

# JebyTV

A general-purpose **Emby / Jellyfin client for Android TV**, requiring **Android 6.0 / API 23** or newer, with both 32-bit and 64-bit builds.

Automatic source, audio track and subtitle selection — a few presses on the remote and the film starts, elderly family members included. It adapts to the TV it runs on: modern sets run at full power, older boxes stay smooth.

<p align="center">
  <a href="https://github.com/yoyocat/JebyTV/releases/latest"><img src="docs/assets/badge-download-en.svg" alt="Download APK" height="44"></a>
</p>

---

## Screenshots

<p align="center">
  <img src="docs/assets/home.jpg" alt="Home: continue watching and recently added" width="560"><br>
  <sub>Home: Continue Watching, Recently Added, library tabs</sub>
</p>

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

## Key features

- **Two backends**: detects Emby / Jellyfin at startup; endpoints, authentication, image parameters and direct-stream URLs are described by `ServerProfile`, and everything above depends only on the `MediaServer` interface.
- **Phone QR input**: the login and search screens start a short-lived service on the LAN; scan the QR code with a phone to fill in credentials or a title, so nobody types with the remote. The service lives only on those screens, and the URL carries a random token.
- **Dynamic library tabs**: tabs come from `/Users/{uid}/Views`. Libraries added or renamed on the server appear after a refresh; unused ones can be hidden in settings.
- **Automatic source picking**: scores by codec, resolution, bit depth, audio track, bitrate, container and direct-play support; Chinese audio is preferred, and sources with unknown stream information drop straight to the bottom. Settings offer Balanced / Quality First / Speed First.
- **Automatic decoder fallback**: hardware first (`EXTENSION_RENDERER_MODE_ON`), then FFmpeg software decoding, then the next source; no "choose a decoder" dialog at any point.
- **Progress sync**: reports on start, pause, seek and stop instead of polling on a timer. The detail page refreshes progress on return.
- **Next episode and credits skip**: after an episode ends, "Play next episode" sits next to the play button on the detail page; auto-play can be enabled in settings. Credits are skipped from chapter metadata when available, otherwise by the configured seconds (off / 15–120 s); both are adjustable from the player's top bar.
- **Large-screen layout**: 4K and 8K panels are classified by dp width, so a low-density set that reports `density=1.0` gets larger cards and recomputed column counts instead of shrinking into a corner; posters are requested at a resolution that follows screen density, so 8K does not get a blurry upscale. Interface density can be overridden in settings.
- **Diagnosable**: playback failures are classified as network / renderer / format / audio output; Settings shows device capabilities, runtime parameters, screen metrics, the active preset and recent failures.
- **Adaptive performance**: probes memory and decoding capability at startup and picks cache and playback parameters on its own, with no configuration profile to choose.
- **Chinese error messages**: unauthorized device, network timeout, wrong credentials and unplayable sources all get a clear message. No black screen, no crash.

---

## Architecture

<p align="center">
  <img src="docs/assets/generic-architecture.svg" alt="JebyTV generic architecture" width="1000">
</p>

The Pro tier in the diagram is not released yet. The Compose shell, libmpv engine, HDR and audio passthrough are not built either, and will ship together with the Pro tier.

## Tech stack

| Layer | Choice | Version / note |
|---|---|---|
| Server | Emby / Jellyfin | auto-detected; `MediaServer` interface + `ServerProfile` |
| Language | Kotlin | 2.2.10 |
| Build | AGP + Gradle | 8.11.1 / 8.14.8 |
| SDK | compile / target / min | 36 / 34 / 23 |
| ABI | `armeabi-v7a` + `arm64-v8a` | one APK per ABI |
| Player | Media3 ExoPlayer | 1.11.1 (1.12+ requires minSdk 24) |
| Software decoding | nextlib-media3ext | 1.11.1-0.19.0, provides DTS / TrueHD / AV1 / ASS |
| Network | OkHttp + media3-datasource-okhttp | 4.12.0 |
| Serialization | kotlinx-serialization-json | 1.7.3 |
| Coroutines | kotlinx-coroutines-android | 1.8.1 |
| Images | Coil | 2.7.0, crossfade off, memory cache capped by device memory |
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
4. Settings can switch interface density, source strategy, poster sharpness, subtitle strategy, auto-play next episode, credits skip, top tabs, default audio / subtitle language and DeviceId. Advanced options all live in a submenu, keeping the home screen minimal.

---

## Project structure

```text
JebyTV/
├── app/
│   ├── libs/                       # local ZXing jar
│   └── src/
│       ├── main/
│       │   ├── java/com/remby/tv/
│       │   │   ├── App.kt          # process-wide singleton holding session and caches
│       │   │   ├── api/            # Emby / Jellyfin adapters and shared models
│       │   │   ├── capability/     # device probe and adaptive parameters
│       │   │   ├── data/           # accounts, session, source picking, filters, subtitles, tab order
│       │   │   ├── net/            # QR input channel, server address parsing
│       │   │   ├── player/         # buffer plan, failure classes, outro skip, episode queue
│       │   │   ├── settings/       # display density, playback options, subtitle style, presets
│       │   │   ├── ui/             # login / home / detail / player
│       │   │   └── util/           # duration and episode labels
│       │   └── res/                # layouts, drawables, theme
│       └── test/                   # unit tests for source picking, accounts, playback policy
├── docs/
│   ├── assets/                     # README images
│   ├── design-notes.md             # design decisions and pitfalls
│   └── 实现计划.md, 通用化方案.md    # staged plans, archived
├── scripts/                        # local packaging, signing secret setup
├── tools/                          # development helper scripts
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

---

## Known limits

- Supports Android 6.0 / API 23 and newer, 32-bit and 64-bit; verified on a Xiaomi TV 4A, though other old devices still need their codec combinations and memory parameters revalidated.
- Compatible with common Emby / Jellyfin deployments, but playback paths, image parameters and search limits differ by server version, so not every instance is guaranteed to behave the same.
- With no server-side transcoding, 4K or >20 Mbps sources can still stutter.
- The Compose shell, libmpv engine and HDR / audio passthrough details have not shipped; there is one free build today.
- The UI copy is Chinese only.
- Screenshots come from a real library and are for illustrating the interface only.

---

## License and credits

This is an independent third-party client, not affiliated with Emby or Jellyfin. Playback comes from [Media3](https://developer.android.com/media/media3), [nextlib-media3ext](https://github.com/anilbeesetti/nextlib) and FFmpeg.

The code is released under **GNU GPL v3.0**; the full text is in [LICENSE](LICENSE). Copyright (C) 2026 yoyo.

GPL is not a preference here; a dependency decides it: `nextlib-media3ext` is GPL-3.0, and it brings the bundled `libavcodec`, `libavformat`, `libass` and other native libraries with it. GPL-3.0 requires derivative works to be released under the same license, so this client cannot be MIT or Apache-2.0 on its own.

If you redistribute an APK, ship the corresponding source with it; modified versions stay under GPL-3.0 as well. The remaining dependencies (AndroidX, Media3, OkHttp, Coil, ZXing) are all Apache-2.0 and compatible with GPL-3.0.
