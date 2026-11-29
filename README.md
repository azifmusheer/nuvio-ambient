<p align="center">
  <img src="assets/app-icon.png" alt="Nuvio Ambient Icon" width="110" />
</p>

<h1 align="center">Nuvio Ambient</h1>

<p align="center">
  A lightweight, native <strong>Android TV & Google TV screensaver</strong> that turns your idle TV into an Apple TV–style live movie trailer showcase — with official title logos, IMDb + Rotten Tomatoes scores, animated live weather, 790+ global & regional movies, and one-click deep links to <strong>Nuvio</strong>, <strong>Stremio</strong>, or <strong>YouTube</strong>.
</p>

---

## Live TV Screenshots

| Full-Screen Trailer + Official Logo + IMDb / RT / Audience + Animated Weather | Multi-Rating Pill Row & Live Local Weather |
|---|---|
| ![The Batman live preview](assets/preview-the-batman.png) | ![Sense and Sensibility live preview](assets/preview-sense-and-sensibility.png) |

### Minimal 2-Pane TV Settings
![Nuvio Ambient 2-Pane TV Settings](assets/preview-settings.png)

---

## Features

- **790+ Rated Movie Trailers (Zero API Keys)**
  - **All Cinema Mix (default):** Hollywood & Global movies across 16 genres + **Tamil**, **Malayalam**, and **Indonesian / Asian Horror**, plus live new-release discovery.
  - Dedicated feeds in Settings for **Tamil & Malayalam**, **Indonesian & Asian Horror**, **Top Rated Movies**, **Trending Series**, and **Movies + Series**.
  - Filters out unrated/unreleased stubs so every title has a real IMDb rating.
- **Official Movie Logo Artwork** — Displays each movie's official transparent title logo (with clean styled text fallback).
- **Multi-Source Rating Badges** — Gold **IMDb** badge (`★ 7.8`) alongside **Rotten Tomatoes Critics** (fresh tomato / green splat) and **Popcornmeter Audience** scores, cached persistently for 14 days.
- **Live Local Weather + Animated Mini Icons** — Free IP geolocation + Open-Meteo current conditions with a custom 30fps native Canvas weather icon (rotating sun, moon & twinkling stars at night, drifting clouds, rain, lightning storm, fog, snow) in °C or °F.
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
Download the latest `nuvio-ambient.apk` from the [**Releases**](https://github.com/iazifofficial/nuvio-ambient/releases) page and install it on your Android TV / Google TV box (via Downloader, Send Files to TV, or ADB):

```bash
adb install -r nuvio-ambient.apk
```

### 2. Set Nuvio Ambient as Your Default Screensaver (Works on Any Device)

| Device | Best Setup Method | PC / ADB Needed? |
|---|---|---|
| **Nvidia Shield TV**, **Android TV** (Sony, Philips, TCL, Hisense, Mi Box) | Tap **Set as Default TV Screensaver** inside Nuvio Ambient → choose **Nuvio Ambient** | **No** (TV remote only) |
| **Onn 4K / Pro**, **Chromecast with Google TV**, **Google TV Streamer**, **Fire TV** | Tap **No-ADB Auto-Ambient (Google TV / Onn)** inside Nuvio Ambient → flip **Nuvio Ambient** ON in Accessibility | **No** (TV remote only!) |
| **Any Google TV / Android TV (Power User Native Mode)** | Run the 2 ADB lines below once (from PC or phone via **atvTools** / **ADB TV**) | Optional |

#### Option A — Native Screen Saver (Nvidia Shield, Android TV, Mi Box)
1. Open **Nuvio Ambient** from your TV app drawer.
2. Select **Set as Default TV Screensaver** → pick **Nuvio Ambient** (Settings will show **`✓ Active Default`**).

#### Option B — Zero-PC / Zero-ADB Auto-Ambient (Google TV, Onn 4K, Chromecast, Fire TV)
Google TV hides third-party screensavers from its built-in Ambient Mode menu. **Nuvio Ambient** solves this natively with zero computer needed:
1. Open **Nuvio Ambient** → select **No-ADB Auto-Ambient (Google TV / Onn)**.
2. In the Accessibility menu that opens, toggle **Nuvio Ambient (No-ADB Auto-Start)** **ON**.
3. Pick your preferred **Auto-Ambient Idle Timer** (`2`, `3`, `5`, or `10 minutes`).
   - Automatically starts after reboots and checks `AudioManager.isMusicActive()` so it **never** interrupts movies, Netflix, YouTube, Nuvio, Stremio, or Spotify.
   - Privacy-safe (`canRetrieveWindowContent="false"` — never reads screen content).

#### Option C — Native System DreamService via ADB (Optional for Google TV / Mi Box)
```bash
# Enable Nuvio Ambient as the persistent native system screensaver
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_components com.nuvio.trailersaver/com.nuvio.trailersaver.TrailerDreamService

# Optional: Set idle timeout (e.g., 180000 = 3 minutes, 300000 = 5 minutes)
adb shell settings put system screen_off_timeout 180000

# Optional: Test it immediately
adb shell am start -n com.android.systemui/.Somnambulator
```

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
