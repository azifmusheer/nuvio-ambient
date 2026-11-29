package com.nuvio.trailersaver;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class CinemetaClient {
    private static final String TAG = "NuvioTrailers";
    private static final String BASE = "https://v3-cinemeta.strem.io/catalog";
    private static final long CACHE_TTL_MS = 6L * 60L * 60L * 1000L; // 6 hours

    private static final String[] EXPANSION_GENRES = {
        "Action", "Sci-Fi", "Thriller", "Drama", "Comedy",
        "Adventure", "Crime", "Horror", "Animation", "Mystery", "Fantasy",
        "Romance", "Biography", "War", "History", "Western"
    };

    public static List<String> buildPrimaryUrls(AppConfig cfg) {
        List<String> urls = new ArrayList<>();
        String genreSuffix = (cfg.genre != null && !cfg.genre.equalsIgnoreCase("All"))
                ? "/genre=" + Uri.encode(cfg.genre)
                : "";

        switch (cfg.feed) {
            case AppConfig.FEED_TAMIL_MALAYALAM:
            case AppConfig.FEED_INDO_HORROR:
                // Handled directly by RegionalCatalogClient
                break;
            case AppConfig.FEED_TOP_RATED_MOVIES:
                urls.add(BASE + "/movie/imdbRating" + genreSuffix + ".json");
                break;
            case AppConfig.FEED_TRENDING_SERIES:
                urls.add(BASE + "/series/top" + genreSuffix + ".json");
                break;
            case AppConfig.FEED_MIXED:
                urls.add(BASE + "/movie/top" + genreSuffix + ".json");
                urls.add(BASE + "/series/top" + genreSuffix + ".json");
                break;
            case AppConfig.FEED_TRENDING_MOVIES:
            default:
                urls.add(BASE + "/movie/top" + genreSuffix + ".json");
                break;
        }
        return urls;
    }

    public static List<String> buildExpansionUrls(AppConfig cfg) {
        List<String> urls = new ArrayList<>();
        boolean allGenres = (cfg.genre == null || cfg.genre.equalsIgnoreCase("All"));
        String genreSuffix = allGenres ? "" : "/genre=" + Uri.encode(cfg.genre);

        switch (cfg.feed) {
            case AppConfig.FEED_TAMIL_MALAYALAM:
            case AppConfig.FEED_INDO_HORROR:
                // Handled directly by RegionalCatalogClient
                break;
            case AppConfig.FEED_TOP_RATED_MOVIES:
                if (allGenres) {
                    for (String g : EXPANSION_GENRES) {
                        urls.add(BASE + "/movie/imdbRating/genre=" + Uri.encode(g) + ".json");
                    }
                } else {
                    urls.add(BASE + "/movie/top" + genreSuffix + ".json");
                }
                break;
            case AppConfig.FEED_TRENDING_SERIES:
                if (allGenres) {
                    urls.add(BASE + "/series/imdbRating.json");
                    for (String g : new String[] { "Action", "Sci-Fi", "Thriller", "Drama", "Comedy", "Crime" }) {
                        urls.add(BASE + "/series/top/genre=" + Uri.encode(g) + ".json");
                    }
                } else {
                    urls.add(BASE + "/series/imdbRating" + genreSuffix + ".json");
                }
                break;
            case AppConfig.FEED_MIXED:
                urls.add(BASE + "/movie/imdbRating" + genreSuffix + ".json");
                urls.add(BASE + "/series/imdbRating" + genreSuffix + ".json");
                if (allGenres) {
                    for (String g : new String[] { "Action", "Sci-Fi", "Thriller", "Drama", "Comedy" }) {
                        urls.add(BASE + "/movie/top/genre=" + Uri.encode(g) + ".json");
                        urls.add(BASE + "/series/top/genre=" + Uri.encode(g) + ".json");
                    }
                }
                break;
            case AppConfig.FEED_TRENDING_MOVIES:
            default:
                urls.add(BASE + "/movie/imdbRating" + genreSuffix + ".json");
                if (allGenres) {
                    urls.add(BASE + "/movie/year.json");
                    urls.add(BASE + "/movie/year/genre=2025.json");
                    urls.add(BASE + "/movie/year/genre=2024.json");
                    urls.add(BASE + "/movie/year/genre=2023.json");
                    for (String g : EXPANSION_GENRES) {
                        urls.add(BASE + "/movie/top/genre=" + Uri.encode(g) + ".json");
                    }
                    for (String g : new String[] { "Action", "Sci-Fi", "Horror", "Thriller", "Crime", "Mystery" }) {
                        urls.add(BASE + "/movie/imdbRating/genre=" + Uri.encode(g) + ".json");
                    }
                }
                break;
        }
        return urls;
    }

    public static List<TrailerItem> fetchUrls(
            Context ctx,
            AppConfig cfg,
            List<String> urls,
            Set<String> seenYtIds,
            Set<String> seenItemIds,
            boolean includeCustom) {
        List<TrailerItem> result = new ArrayList<>();

        if (includeCustom && cfg.customMovies != null && !cfg.customMovies.isEmpty()) {
            for (TrailerItem item : cfg.customMovies) {
                result.add(item);
                if (!item.youtubeId.isEmpty()) seenYtIds.add(item.youtubeId);
                if (!item.id.isEmpty()) seenItemIds.add(item.id);
            }
        }

        for (String urlStr : urls) {
            try {
                String body = fetchWithCache(ctx, urlStr);
                JSONObject root = new JSONObject(body);
                JSONArray metas = root.optJSONArray("metas");
                if (metas == null) continue;

                for (int i = 0; i < metas.length(); i++) {
                    JSONObject m = metas.optJSONObject(i);
                    if (m == null) continue;

                    String ytId = pickTrailerId(m);
                    String id = m.optString("id", "");
                    if (ytId.isEmpty() || seenYtIds.contains(ytId)) continue;
                    if (!id.isEmpty() && seenItemIds.contains(id)) continue;

                    String type = m.optString("type", "movie");
                    String title = m.optString("name", "");
                    String year = extractYear(m.optString("releaseInfo", ""));
                    if (cfg.minYear > 0 && !year.isEmpty()) {
                        try {
                            if (Integer.parseInt(year) < cfg.minYear) continue;
                        } catch (NumberFormatException ignored) {
                        }
                    }

                    String genres = joinGenres(m.optJSONArray("genres"));
                    String imdbRating = m.optString("imdbRating", "").trim();
                    if (!isValidImdbRating(imdbRating)) continue;
                    String logo = m.optString("logo", "").trim();
                    if (logo.isEmpty() && id.startsWith("tt")) {
                        logo = "https://images.metahub.space/logo/medium/" + id + "/img";
                    }
                    String backdrop = m.optString("background", "");
                    if (backdrop.isEmpty()) {
                        backdrop = m.optString("poster", "");
                    }

                    seenYtIds.add(ytId);
                    if (!id.isEmpty()) seenItemIds.add(id);
                    result.add(new TrailerItem(id, type, title, year, genres, imdbRating, logo, backdrop, ytId));
                }
            } catch (Exception e) {
                Log.w(TAG, "Catalog fetch failed for " + urlStr + ": " + e.getMessage());
            }
        }

        if (!includeCustom || cfg.customMovies == null || cfg.customMovies.isEmpty()) {
            Collections.shuffle(result);
        }
        return result;
    }

    private static boolean isValidImdbRating(String rating) {
        if (rating == null || rating.isEmpty() || "N/A".equalsIgnoreCase(rating)) return false;
        try {
            return Float.parseFloat(rating) > 0f;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String pickTrailerId(JSONObject m) {
        JSONArray trailers = m.optJSONArray("trailers");
        if (trailers != null && trailers.length() > 0) {
            for (int i = 0; i < trailers.length(); i++) {
                JSONObject t = trailers.optJSONObject(i);
                if (t == null) continue;
                String src = t.optString("source", "");
                String type = t.optString("type", "");
                if (!src.isEmpty() && "Trailer".equalsIgnoreCase(type)) {
                    return src;
                }
            }
            JSONObject first = trailers.optJSONObject(0);
            if (first != null) {
                return first.optString("source", "");
            }
        }
        JSONArray streams = m.optJSONArray("trailerStreams");
        if (streams != null && streams.length() > 0) {
            JSONObject first = streams.optJSONObject(0);
            if (first != null) {
                return first.optString("ytId", "");
            }
        }
        return "";
    }

    private static String extractYear(String releaseInfo) {
        if (releaseInfo == null) return "";
        String trimmed = releaseInfo.trim();
        if (trimmed.length() >= 4) {
            return trimmed.substring(0, 4);
        }
        return trimmed;
    }

    private static String joinGenres(JSONArray arr) {
        if (arr == null || arr.length() == 0) return "";
        StringBuilder sb = new StringBuilder();
        int max = Math.min(arr.length(), 3);
        for (int i = 0; i < max; i++) {
            String g = arr.optString(i, "").trim();
            if (g.isEmpty()) continue;
            if (sb.length() > 0) sb.append(" • ");
            sb.append(g);
        }
        return sb.toString();
    }

    private static String fetchWithCache(Context ctx, String urlStr) throws Exception {
        File cacheFile = null;
        String staleCache = null;
        if (ctx != null) {
            String key = "cat_" + Math.abs(urlStr.hashCode()) + ".json";
            cacheFile = new File(ctx.getCacheDir(), key);
            if (cacheFile.exists()) {
                try (FileInputStream fis = new FileInputStream(cacheFile)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
                    String cached = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                    if (cached.length() > 100) {
                        long age = System.currentTimeMillis() - cacheFile.lastModified();
                        if (age >= 0 && age < CACHE_TTL_MS) {
                            return cached;
                        }
                        staleCache = cached;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        try {
            String fresh = httpGet(urlStr);
            if (cacheFile != null && fresh.length() > 100) {
                try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                    fos.write(fresh.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                }
            }
            return fresh;
        } catch (Exception e) {
            if (staleCache != null) {
                return staleCache;
            }
            throw e;
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = Ipv4Http.openGetWithRedirects(urlStr, 4000, 6000, "NuvioTrailers/1.0");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new RuntimeException("HTTP " + code);
            }
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }
}
