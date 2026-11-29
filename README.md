<p align="center">
  <img src="assets/app-icon.png" alt="Nuvio Ambient Icon" width="110" />
</p>

<h1 align="center">Nuvio Ambient</h1>

<p align="center">
  A lightweight, native <strong>Android TV & Google TV screensaver</strong> that turns your idle TV into an Apple TV–style live movie trailer showcase — with official title logos, IMDb + Rotten Tomatoes scores, animated live weather, 790+ global & regional movies, and one-click deep links to <strong>Nuvio</strong>, <strong>Stremio</strong>, or <strong>YouTube</strong>.
</p>

---

## Live TV Screenshots

| Full-Screen Trailer + Satin Rating Pills (IMDb / RT / Audience / Metacritic) + Animated Weather | Multi-Rating Pill Row & Live Local Weather |
|---|---|
| ![Alien: Romulus live preview](assets/preview-alien-romulus.png) | ![The Batman live preview](assets/preview-the-batman.png) |

### Minimal 2-Pane TV Settings
![Nuvio Ambient 2-Pane TV Settings](assets/preview-settings.png)

---

## Features

- **790+ Rated Movie Trailers (Zero API Keys)**
  - **All Cinema Mix (default):** Hollywood & Global movies across 16 genres + **Tamil**, **Malayalam**, and **Indonesian / Asian Horror**, plus live new-release discovery.
  - Dedicated feeds in Settings for **Tamil & Malayalam**, **Indonesian & Asian Horror**, **Top Rated Movies**, **Trending Series**, and **Movies + Series**.
  - Filters out unrated/unreleased stubs so every title has a real IMDb rating.
- **Official Movie Logo Artwork** — Displays each movie's official transparent title logo (with clean styled text fallback).
- **Multi-Source Satin Rating Pills** — Clean satin smoked-glass pills displaying **IMDb** (`IMDb 7.8`), **Rotten Tomatoes Critics** (fresh tomato / green splat), **Popcornmeter Audience**, and color-coded **Metacritic** scores, cached persistently for 14 days.
- **Customizable Clock & Live Animated Weather** — Adjust **Clock Size** (`36sp`–`64sp`) and **Clock Thickness** (`Thin` → `Bold`) with built-in sliders in Display Settings, paired with free IP geolocation + Open-Meteo current conditions and a custom 30fps native Canvas weather icon (rotating sun, moon & twinkling stars at night, drifting clouds, rain, lightning storm, fog, snow) in °C or °F.
- **Instant Playback & RAM Pre-Buffering** — Starts in ~1.3s using an IPv4-first HTTPS client and pre-buffers the next trailer, logo, and ratings in RAM while the current clip plays for seamless transitions.
- **Auto-Crop Black Bars** — Automatically detects baked-in 2.39:1 letterbox bars on widescreen trailers and zooms cleanly to fill your TV edge-to-edge.
- **Smart No-Repeat Memory** — Remembers watched trailers across sessions and TV restarts so the entire 790+ pool cycles through before repeating.
- **Remote Controls & Deep Links**
  - **OK / Enter:** Open the currently playing movie directly in **Nuvio** (`nuvio://detail/...`), **Stremio** (`stremio:///detail/...`), **YouTube**, or simply exit.
  - **Right / Left D-pad:** Skip to the next or previous trailer instantly.
  - **Back / Any other key:** Exit ambient mode smoothly.

---

## Installation

### 1. Download & Sideload the APK
Download the latest `nuvio-ambient.apk` from the [**Releases**](https://github.com/azifmusheer/nuvio-ambient/releases) page and install it on your Android TV / Google TV box (via Downloader, Send Files to TV, or ADB):

```bash
adb install -r nuvio-ambient.apk
```

### 2. Set Nuvio Ambient as Your Default Screensaver

| Device | How to Set as Default |
|---|---|
| **Nvidia Shield TV**, **Android TV** (Sony, Philips, TCL, Hisense, Mi Box) | Open **Nuvio Ambient** → **General** → **Default TV Screensaver** → select **Nuvio Ambient** |
| **Onn 4K / Pro**, **Chromecast with Google TV**, **Google TV Streamer**, **Fire TV** | Google TV hides third-party screensavers from its menu — run the 2 lines below once using **atvTools** (phone app, no PC needed) or **ADB** |

#### Google TV / Onn 4K / Mi Box (via atvTools phone app or ADB)
```bash
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_components com.nuvio.trailersaver/com.nuvio.trailersaver.TrailerDreamService

# Optional: Set idle timeout (e.g., 180000 = 3 minutes, 300000 = 5 minutes)
adb shell settings put system screen_off_timeout 180000

# Optional: Test immediately
adb shell am start -n com.android.systemui/.Somnambulator
```

> **Zero sensitive permissions:** Nuvio Ambient only requests `INTERNET`, `ACCESS_NETWORK_STATE`, and `WAKE_LOCK` (no Accessibility service, no storage access) so it sideloads cleanly with Google Play Protect enabled.

> **Tip for Nuvio TV Launcher users:** Turn off Nuvio's built-in static poster screensaver (**Nuvio Settings → Appearance → Ambient Mode → Off**) so **Nuvio Ambient** takes over cleanly on idle and across restarts.

---

## Optional Custom Trailer List (`config.json`)

You can also override settings or pin your own custom YouTube trailer list by placing a `config.json` at:
`/sdcard/Android/data/com.nuvio.trailersaver/files/config.json`

```json
{
  "feed": "trending_movies",
  "genre": "All",
  "muted": true,
  "use_24h": false,
  "ok_action": "nuvio",
  "fill_screen": true,
  "show_logos": true,
  "show_weather": true,
  "use_fahrenheit": false,
  "clip_duration_sec": 60,
  "custom_movies": [
    {
      "id": "tt15398776",
      "type": "movie",
      "title": "Oppenheimer",
      "year": "2023",
      "genres": "Biography • Drama • History",
      "imdbRating": "8.3",
      "youtubeId": "uYPbbksJxIg"
    }
  ]
}
```

---

## Building from Source

Requires JDK 8+ and Android SDK (`build-tools` + `platforms/android-28` or newer). No Gradle wrapper needed — compiles and signs in ~4 seconds:

```bash
export ANDROID_HOME=/path/to/android-sdk
bash build.sh
# Output: build/nuvio-ambient.apk
```

---

## License

[MIT](LICENSE)
