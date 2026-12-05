package com.nuvio.trailersaver;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class AppConfig {
    private static final String PREFS = "nuvio_trailer_saver_prefs";

    public static final String FEED_TRENDING_MOVIES = "trending_movies";
    public static final String FEED_TAMIL_MALAYALAM = "tamil_malayalam";
    public static final String FEED_INDO_HORROR = "indo_horror";
    public static final String FEED_TOP_RATED_MOVIES = "top_rated_movies";
    public static final String FEED_TRENDING_SERIES = "trending_series";
    public static final String FEED_MIXED = "mixed";

    public static final String[] FEEDS = {
        FEED_TRENDING_MOVIES,
        FEED_TAMIL_MALAYALAM,
        FEED_INDO_HORROR,
        FEED_TOP_RATED_MOVIES,
        FEED_TRENDING_SERIES,
        FEED_MIXED
    };

    public static final String[] FEED_LABELS = {
        "All Cinema Mix (500+)",
        "Tamil & Malayalam",
        "Indonesian & Asian Horror",
        "Top Rated Movies",
        "Trending Series",
        "Movies + Series (All)"
    };

    public static final String[] GENRES = {
        "All", "Action", "Sci-Fi", "Thriller", "Drama", "Comedy",
        "Horror", "Crime", "Adventure", "Animation", "Mystery", "Fantasy"
    };

    public static final int[] CLIP_DURATIONS = { 45, 60, 90, 0 };
    public static final String[] CLIP_DURATION_LABELS = {
        "45 seconds", "60 seconds", "90 seconds", "Full Trailer"
    };

    public static final int[] IDLE_MINUTES = { 2, 3, 5, 10 };

    public static final int[] CLOCK_SIZES = { 36, 42, 48, 56, 64 };
    public static final String[] CLOCK_SIZE_LABELS = {
        "Small", "Compact", "Medium", "Large", "Extra Large"
    };

    public static final String[] CLOCK_WEIGHT_LABELS = {
        "Thin", "Light", "Regular", "Medium", "Bold"
    };

    public static final String OK_ACTION_NUVIO = "nuvio";
    public static final String OK_ACTION_STREMIO = "stremio";
    public static final String OK_ACTION_YOUTUBE = "youtube";
    public static final String OK_ACTION_EXIT = "exit";

    public static final String[] OK_ACTIONS = {
        OK_ACTION_NUVIO,
        OK_ACTION_STREMIO,
        OK_ACTION_YOUTUBE,
        OK_ACTION_EXIT
    };

    public static final String[] OK_ACTION_LABELS = {
        "Open in Nuvio",
        "Open in Stremio",
        "Watch on YouTube",
        "Exit Screensaver"
    };

    public String feed = FEED_TRENDING_MOVIES;
    public String genre = "All";
    public boolean muted = true;
    public boolean use24Hour = false;
    public int clockSizeSp = 48;
    public int clockWeight = 1; // 0=Thin, 1=Light, 2=Regular, 3=Medium, 4=Bold
    public boolean openInNuvioOnOk = true;
    public String okAction = OK_ACTION_NUVIO;
    public boolean fillScreen = true;
    public boolean showLogos = true;
    public boolean showCast = true;
    public boolean showWeather = true;
    public boolean showWeatherLocation = true;
    public boolean showFeelsLike = true;
    public String weatherLocationMode = "auto"; // "auto" or "custom"
    public String weatherLocationName = "";
    public float weatherLat = Float.NaN;
    public float weatherLon = Float.NaN;
    public boolean useFahrenheit = false;
    public int clipDurationSec = 0;
    public int idleMinutes = 3;
    public int minYear = 0;
    public List<TrailerItem> customMovies = new ArrayList<>();

    public static AppConfig load(Context ctx) {
        AppConfig cfg = new AppConfig();
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        cfg.feed = sp.getString("feed", FEED_TRENDING_MOVIES);
        cfg.genre = sp.getString("genre", "All");
        cfg.muted = sp.getBoolean("muted", true);
        cfg.use24Hour = sp.getBoolean("use24Hour", false);
        cfg.clockSizeSp = sp.getInt("clockSizeSp", 48);
        cfg.clockWeight = sp.getInt("clockWeight", 1);
        cfg.openInNuvioOnOk = sp.getBoolean("openInNuvioOnOk", true);
        cfg.okAction = sp.getString("okAction", cfg.openInNuvioOnOk ? OK_ACTION_NUVIO : OK_ACTION_EXIT);
        cfg.fillScreen = sp.getBoolean("fillScreen", true);
        cfg.showLogos = sp.getBoolean("showLogos", true);
        cfg.showCast = sp.getBoolean("showCast", true);
        cfg.showWeather = sp.getBoolean("showWeather", true);
        cfg.showWeatherLocation = sp.getBoolean("showWeatherLocation", true);
        cfg.showFeelsLike = sp.getBoolean("showFeelsLike", true);
        cfg.weatherLocationMode = sp.getString("weatherLocationMode", "auto");
        cfg.weatherLocationName = sp.getString("weatherLocationName", "");
        cfg.weatherLat = sp.getFloat("weatherLat", Float.NaN);
        cfg.weatherLon = sp.getFloat("weatherLon", Float.NaN);
        cfg.useFahrenheit = sp.getBoolean("useFahrenheit", false);
        if (!sp.getBoolean("clipDurationFullDefaulted", false)) {
            cfg.clipDurationSec = 0;
            sp.edit().putBoolean("clipDurationFullDefaulted", true).putInt("clipDurationSec", 0).apply();
        } else {
            cfg.clipDurationSec = sp.getInt("clipDurationSec", 0);
        }
        cfg.idleMinutes = sp.getInt("idleMinutes", 3);
        cfg.minYear = sp.getInt("minYear", 0);

        try {
            File extDir = ctx.getExternalFilesDir(null);
            if (extDir != null) {
                File jsonFile = new File(extDir, "config.json");
                if (jsonFile.exists() && jsonFile.isFile()) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    try (FileInputStream fis = new FileInputStream(jsonFile)) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
                    }
                    JSONObject obj = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
                    if (obj.has("feed")) cfg.feed = obj.optString("feed", cfg.feed);
                    if (obj.has("genre")) cfg.genre = obj.optString("genre", cfg.genre);
                    if (obj.has("muted")) cfg.muted = obj.optBoolean("muted", cfg.muted);
                    if (obj.has("use_24h")) cfg.use24Hour = obj.optBoolean("use_24h", cfg.use24Hour);
                    if (obj.has("clock_size_sp")) cfg.clockSizeSp = obj.optInt("clock_size_sp", cfg.clockSizeSp);
                    if (obj.has("clock_weight")) cfg.clockWeight = obj.optInt("clock_weight", cfg.clockWeight);
                    if (obj.has("open_in_nuvio_on_ok")) {
                        cfg.openInNuvioOnOk = obj.optBoolean("open_in_nuvio_on_ok", cfg.openInNuvioOnOk);
                        cfg.okAction = cfg.openInNuvioOnOk ? OK_ACTION_NUVIO : OK_ACTION_EXIT;
                    }
                    if (obj.has("ok_action")) cfg.okAction = obj.optString("ok_action", cfg.okAction);
                    if (obj.has("fill_screen")) cfg.fillScreen = obj.optBoolean("fill_screen", cfg.fillScreen);
                    if (obj.has("show_logos")) cfg.showLogos = obj.optBoolean("show_logos", cfg.showLogos);
                    if (obj.has("show_weather")) cfg.showWeather = obj.optBoolean("show_weather", cfg.showWeather);
                    if (obj.has("use_fahrenheit")) cfg.useFahrenheit = obj.optBoolean("use_fahrenheit", cfg.useFahrenheit);
                    if (obj.has("clip_duration_sec")) cfg.clipDurationSec = obj.optInt("clip_duration_sec", cfg.clipDurationSec);
                    if (obj.has("min_year")) cfg.minYear = obj.optInt("min_year", cfg.minYear);
                    JSONArray arr = obj.optJSONArray("custom_movies");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject m = arr.optJSONObject(i);
                            if (m == null) continue;
                            String yt = m.optString("youtubeId", "");
                            if (!yt.isEmpty()) {
                                cfg.customMovies.add(new TrailerItem(
                                    m.optString("id", ""),
                                    m.optString("type", "movie"),
                                    m.optString("title", "Untitled"),
                                    m.optString("year", ""),
                                    m.optString("genres", ""),
                                    m.optString("imdbRating", ""),
                                    m.optString("logoUrl", ""),
                                    m.optString("backdropUrl", ""),
                                    yt
                                ));
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return cfg;
    }

    public void save(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sp.edit()
            .putString("feed", feed)
            .putString("genre", genre)
            .putBoolean("muted", muted)
            .putBoolean("use24Hour", use24Hour)
            .putInt("clockSizeSp", clockSizeSp)
            .putInt("clockWeight", clockWeight)
            .putBoolean("openInNuvioOnOk", OK_ACTION_NUVIO.equals(okAction))
            .putString("okAction", okAction)
            .putBoolean("fillScreen", fillScreen)
            .putBoolean("showLogos", showLogos)
            .putBoolean("showCast", showCast)
            .putBoolean("showWeather", showWeather)
            .putBoolean("showWeatherLocation", showWeatherLocation)
            .putBoolean("showFeelsLike", showFeelsLike)
            .putString("weatherLocationMode", weatherLocationMode)
            .putString("weatherLocationName", weatherLocationName)
            .putFloat("weatherLat", weatherLat)
            .putFloat("weatherLon", weatherLon)
            .putBoolean("useFahrenheit", useFahrenheit)
            .putInt("clipDurationSec", clipDurationSec)
            .putInt("idleMinutes", idleMinutes)
            .putInt("minYear", minYear)
            .apply();
    }

    public String getFeedLabel() {
        for (int i = 0; i < FEEDS.length; i++) {
            if (FEEDS[i].equals(feed)) return FEED_LABELS[i];
        }
        return FEED_LABELS[0];
    }

    public String getOkActionLabel() {
        for (int i = 0; i < OK_ACTIONS.length; i++) {
            if (OK_ACTIONS[i].equals(okAction)) return OK_ACTION_LABELS[i];
        }
        return OK_ACTION_LABELS[0];
    }

    public int getClockSizeIndex() {
        for (int i = 0; i < CLOCK_SIZES.length; i++) {
            if (CLOCK_SIZES[i] == clockSizeSp) return i;
        }
        return 2;
    }

    public String getClockSizeLabel() {
        int idx = getClockSizeIndex();
        return CLOCK_SIZE_LABELS[idx] + " (" + CLOCK_SIZES[idx] + "sp)";
    }

    public String getClockWeightLabel() {
        int w = Math.max(0, Math.min(CLOCK_WEIGHT_LABELS.length - 1, clockWeight));
        return CLOCK_WEIGHT_LABELS[w];
    }

    public String getClipDurationLabel() {
        for (int i = 0; i < CLIP_DURATIONS.length; i++) {
            if (CLIP_DURATIONS[i] == clipDurationSec) return CLIP_DURATION_LABELS[i];
        }
        return clipDurationSec + " seconds";
    }
}
