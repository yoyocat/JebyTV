<p align="center">
  <img src="docs/assets/banner.svg" alt="JebyTV banner" width="820">
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Emby%20%2B%20Jellyfin-4285F4" alt="Emby and Jellyfin">
  <img src="https://img.shields.io/badge/minSdk-23-34A853" alt="minSdk 23">
  <img src="https://img.shields.io/badge/ABI-32%20%2F%2064-F5C842" alt="32-bit and 64-bit ABIs">
  <img src="https://img.shields.io/github/downloads/yoyocat/JebyTV/total?label=Downloads&color=0369A1&logo=github&logoColor=white&v=2" alt="Total downloads">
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

Install the APK matching your TV ABI: 32-bit TVs such as the Xiaomi TV 4A need `armeabi-v7a`, 64-bit TVs take `arm64-v8a`. Release APKs share one signing key, so upgrading in place keeps your settings and login state.

---

## Screenshots

<p align="center">
  <img src="docs/assets/home.webp" alt="Home: continue watching and recently added" width="560"><br>
  <sub>Home: Continue Watching, Recently Added, library tabs</sub>
</p>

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

## First run

1. Enter the server address, username and password; or scan the QR code on screen with a phone (phone and TV must be on the same LAN). The server type is detected automatically, so there is nothing to choose.
2. If the server enforces a device whitelist, send the **Device ID** shown on screen to the administrator for authorization; unauthorized calls return `403 invalid device identity`. The Device ID is generated per machine and shown directly in the error on the first failed login.
3. Settings cover interface density, source strategy, poster sharpness, subtitle strategy, auto-play next episode, credits skip, top tabs, default audio / subtitle language and DeviceId. Advanced options live in a submenu, keeping the home screen minimal.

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

## Known limits

- Supports Android 6.0 / API 23 and newer, 32-bit and 64-bit; verified on a Xiaomi TV 4A, though other old devices still need their codec combinations and memory parameters revalidated.
- Compatible with common Emby / Jellyfin deployments, but playback paths, image parameters and search limits differ by server version, so not every instance is guaranteed to behave the same.

---

## License and credits

This is an independent third-party client, not affiliated with Emby or Jellyfin. Playback comes from [Media3](https://developer.android.com/media/media3), [nextlib-media3ext](https://github.com/anilbeesetti/nextlib) and FFmpeg.

This project is licensed under **GNU GPL v3.0**; the full text is in [LICENSE](LICENSE). Copyright (C) 2026 yoyo.

This repository distributes binary APKs only. To request the corresponding source or ask about redistribution, please open an issue. The remaining dependencies (AndroidX, Media3, OkHttp, Coil, ZXing) are all Apache-2.0 and compatible with GPL-3.0.
