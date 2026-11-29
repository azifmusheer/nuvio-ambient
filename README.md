# Nuvio Ambient

A lightweight (~70 KB), native **Android TV / Google TV `DreamService` screensaver** that turns your idle TV into an Apple TV–style live movie trailer showcase — complete with **official title logos**, **IMDb + Rotten Tomatoes ratings**, **animated live weather**, **790+ movies across global & regional cinema**, and **one-click deep linking** straight into **Nuvio**, **Stremio**, or **YouTube**.

Built with zero external dependencies, zero API keys, and tuned to run smoothly even on 2 GB RAM boxes like the Xiaomi Mi Box S (Android 8/9+).

---

## Live TV Screenshots

| Full-Screen Trailer + Official Logo + IMDb / RT / Audience + Animated Weather | Multi-Rating Pill Row & Live Local Weather |
|---|---|
| ![The Batman live preview](assets/preview-the-batman.png) | ![Sense and Sensibility live preview](assets/preview-sense-and-sensibility.png) |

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

### 2. Set Nuvio Ambient as Your Default TV Screensaver

**Option A — In-App (Easiest on standard Android TV):**
1. Open **Nuvio Ambient** from your TV app drawer.
2. Select **Set as Default TV Screensaver** → choose **Nuvio Ambient**.
3. Customize your preferred **Feed**, **Genre**, **Clip Length**, **Audio**, **Clock**, **OK Button Action**, and **Weather** right inside Settings.

**Option B — Via ADB (For Google TV / Mi Box / boxes that hide third-party screensavers):**
```bash
# Enable Nuvio Ambient as the persistent system screensaver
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
