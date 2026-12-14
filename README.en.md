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

- **Works out of the box**: detects Emby / Jellyfin automatically and tunes itself to the TV, with nothing to configure.
- **No typing on the remote**: scan a QR code with your phone to log in or search.
- **Automatic source and decoder**: picks the best source by quality, audio track and bitrate, preferring Chinese audio; falls back from hardware to software decoding, then to the next source, with no dialogs.
- **Library tabs**: follow the server automatically; hide the ones you don't use in Settings.
- **Progress and episodes**: watch progress syncs with the server, with auto-play next episode and credits skipping.
- **Big screens, old TVs**: the layout adapts to 4K / 8K panels while older sets stay smooth.
- **Clear errors**: readable messages, a specific reason when playback fails, and device status plus failure records in Settings.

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

You need JDK 17, Android SDK Platform 36, Build-Tools 36.0.0 and Gradle 8.14.8. No NDK is required; FFmpeg comes from the nextlib AAR.

```bash
gradle assembleDebug
adb connect <TV-IP>:5555
adb install -r app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
```

APKs are split by ABI; 32-bit TVs such as the Xiaomi TV 4A need `armeabi-v7a`, and the wrong one fails with `INSTALL_FAILED_NO_MATCHING_ABIS`. In this workspace, run `. .\toolchain\env.ps1` in PowerShell first to load the local toolchain.

The public build prefills no server address. Private deployments can preset it at `DEFAULT_SERVER` in `app/build.gradle.kts`; never hardcode it in Kotlin.

---

## Automatic releases

Pushing a `v*` tag (for example `git tag v0.3.0 && git push origin v0.3.0`) triggers GitHub Actions: build, test, sign, and create a Release with both ABI APKs and `SHA256SUMS.txt`. It can also be started manually from the Actions page. 32-bit TVs take the `armeabi-v7a` APK.

Local builds and CI share one release keystore (`signing/` is gitignored), which is what lets `adb install -r` upgrade in place without losing settings or login state. CI fails rather than falling back to a debug signature if any signing secret is missing.

> Back up `signing/` separately. Once the keystore is lost, the only way out is uninstall and reinstall.

Local release build:

```powershell
. .\toolchain\env.ps1
gradle assembleRelease -x :app:lintVitalRelease
```

Output: `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`, already signed.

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

---

## License and credits

This is an independent third-party client, not affiliated with Emby or Jellyfin. Playback comes from [Media3](https://developer.android.com/media/media3), [nextlib-media3ext](https://github.com/anilbeesetti/nextlib) and FFmpeg.

The code is released under **GNU GPL v3.0**; the full text is in [LICENSE](LICENSE). Copyright (C) 2026 yoyo.

If you redistribute an APK, ship the corresponding source with it; modified versions stay under GPL-3.0 as well. The remaining dependencies (AndroidX, Media3, OkHttp, Coil, ZXing) are all Apache-2.0 and compatible with GPL-3.0.
