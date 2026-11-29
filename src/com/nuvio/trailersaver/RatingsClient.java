package com.nuvio.trailersaver;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches Rotten Tomatoes (Critics % + Audience %) and Metacritic (0..100) scores
 * with zero API keys via IPv4-first HTTPS, cached persistently for 14 days per movie.
 */
public class RatingsClient {
    private static final String TAG = "NuvioTrailers";
    private static final String PREFS = "nuvio_rt_ratings_cache";
    private static final long CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L; // 14 days
    private static final String BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";

    private static final Pattern ROW_PATTERN = Pattern.compile(
            "<search-page-media-row([^>]*)>(.*?)</search-page-media-row>", Pattern.DOTALL);
    private static final Pattern MOVIE_SLUG_PATTERN = Pattern.compile(
            "href=\"https://www\\.rottentomatoes\\.com/m/([^\"]+)\"");
    private static final Pattern YEAR_PATTERN = Pattern.compile("release-?year=\"(\\d{4})\"");
    private static final Pattern SCORE_PATTERN = Pattern.compile("tomatometer-?score=\"(\\d+)\"");
    private static final Pattern TITLE_PATTERN = Pattern.compile("slot=\"title\"[^>]*>\\s*([^<]+)");
    private static final Pattern SCORECARD_PATTERN = Pattern.compile(
            "id=\"media-scorecard-json\"[^>]*>(.*?)</script>", Pattern.DOTALL);

    public static final class ExtraRatings {
        public final int rtCritics;   // 0..100, or -1 if unavailable
        public final int rtAudience;  // 0..100, or -1 if unavailable
        public final int metacritic;  // 0..100, or -1 if unavailable

        public ExtraRatings(int rtCritics, int rtAudience, int metacritic) {
            this.rtCritics = rtCritics;
            this.rtAudience = rtAudience;
            this.metacritic = metacritic;
        }

        public boolean hasAny() {
            return rtCritics >= 0 || rtAudience >= 0 || metacritic >= 0;
        }
    }

    public static ExtraRatings fetch(Context ctx, TrailerItem item) {
        if (item == null || item.title == null || item.title.isEmpty()) {
            return new ExtraRatings(-1, -1, -1);
        }

        String cacheKey = (item.id != null && !item.id.isEmpty())
                ? item.id
                : (item.title.toLowerCase(Locale.US) + "_" + item.year);

        SharedPreferences sp = ctx != null
                ? ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                : null;

        long now = System.currentTimeMillis();
        if (sp != null && sp.contains("m_" + cacheKey)) {
            long savedAt = sp.getLong("t_" + cacheKey, 0L);
            long age = now - savedAt;
            if (savedAt > 0 && age >= 0 && age < CACHE_TTL_MS) {
                int c = sp.getInt("c_" + cacheKey, -1);
                int a = sp.getInt("a_" + cacheKey, -1);
                int m = sp.getInt("m_" + cacheKey, -1);
                return new ExtraRatings(c, a, m);
            }
        }

        int critics = -1;
        int audience = -1;
        int metacritic = -1;
        String matchedSlug = null;

        // 1. Rotten Tomatoes (reuse cached RT if present while only Metacritic was missing)
        if (sp != null && sp.contains("c_" + cacheKey) && (now - sp.getLong("t_" + cacheKey, 0L)) < CACHE_TTL_MS) {
            critics = sp.getInt("c_" + cacheKey, -1);
            audience = sp.getInt("a_" + cacheKey, -1);
        } else {
            try {
                String searchUrl = "https://www.rottentomatoes.com/search?search=" + Uri.encode(item.title);
                String html = httpGet(searchUrl, 3500, 5000);
                if (html != null && !html.isEmpty()) {
                    int targetYear = parseIntSafe(item.year);
                    String normTarget = normalizeTitle(item.title);

                    Matcher rowM = ROW_PATTERN.matcher(html);
                    int bestRank = -1;
                    while (rowM.find()) {
                        String attrs = rowM.group(1);
                        String inner = rowM.group(2);
                        Matcher slugM = MOVIE_SLUG_PATTERN.matcher(inner);
                        if (!slugM.find()) continue;

                        String slug = slugM.group(1);
                        Matcher yrM = YEAR_PATTERN.matcher(attrs);
                        int rowYear = yrM.find() ? parseIntSafe(yrM.group(1)) : -1;

                        Matcher titleM = TITLE_PATTERN.matcher(inner);
                        String rowTitle = titleM.find() ? titleM.group(1).trim() : "";
                        String normRow = normalizeTitle(rowTitle);

                        boolean exactTitle = normTarget.equals(normRow);
                        boolean closeTitle = exactTitle || normRow.contains(normTarget) || normTarget.contains(normRow);
                        boolean exactYear = (targetYear > 0 && rowYear == targetYear);
                        boolean nearYear = (targetYear > 0 && rowYear > 0 && Math.abs(rowYear - targetYear) <= 1);

                        if (!exactYear && !nearYear && !exactTitle) continue;
                        if (targetYear > 0 && rowYear > 0 && Math.abs(rowYear - targetYear) > 2) continue;

                        int rank = (exactTitle ? 4 : (closeTitle ? 2 : 0))
                                + (exactYear ? 4 : (nearYear ? 2 : 0));

                        Matcher scM = SCORE_PATTERN.matcher(attrs);
                        int rowScore = scM.find() ? parseIntSafe(scM.group(1)) : -1;
                        if (rowScore >= 0) rank += 1;

                        if (rank > bestRank) {
                            bestRank = rank;
                            critics = rowScore;
                            matchedSlug = slug;
                            if (exactTitle && exactYear) break;
                        }
                    }
                }

                if (matchedSlug != null && !matchedSlug.isEmpty()) {
                    String pageHtml = httpGet("https://www.rottentomatoes.com/m/" + matchedSlug, 3500, 5000);
                    if (pageHtml != null) {
                        Matcher cardM = SCORECARD_PATTERN.matcher(pageHtml);
                        if (cardM.find()) {
                            JSONObject card = new JSONObject(cardM.group(1).trim());
                            JSONObject cs = card.optJSONObject("criticsScore");
                            if (cs != null && critics < 0) {
                                critics = parsePercent(cs.optString("scorePercent", ""));
                            }
                            JSONObject as = card.optJSONObject("audienceScore");
                            if (as != null) {
                                audience = parsePercent(as.optString("scorePercent", ""));
                            }
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "RT lookup failed for " + item.title + ": " + e.getMessage());
            }
        }

        // 2. Metacritic (public JSON search endpoint)
        metacritic = fetchMetacriticScore(item);

        if (sp != null) {
            sp.edit()
                .putInt("c_" + cacheKey, critics)
                .putInt("a_" + cacheKey, audience)
                .putInt("m_" + cacheKey, metacritic)
                .putLong("t_" + cacheKey, now)
                .apply();
        }
        return new ExtraRatings(critics, audience, metacritic);
    }

    private static int fetchMetacriticScore(TrailerItem item) {
        try {
            String url = "https://backend.metacritic.com/finder/metacritic/search/"
                    + Uri.encode(item.title) + "/web?mcoTypeId=2&limit=5";
            String body = httpGet(url, 3000, 4500);
            if (body == null || body.isEmpty()) return -1;

            JSONObject root = new JSONObject(body);
            JSONObject data = root.optJSONObject("data");
            if (data == null) return -1;
            JSONArray items = data.optJSONArray("items");
            if (items == null) return -1;

            int targetYear = parseIntSafe(item.year);
            String normTarget = normalizeTitle(item.title);
            int bestScore = -1;
            int bestRank = -1;

            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.optJSONObject(i);
                if (it == null) continue;
                JSONObject summary = it.optJSONObject("criticScoreSummary");
                if (summary == null || summary.isNull("score")) continue;
                int score = summary.optInt("score", -1);
                if (score <= 0 || score > 100) continue;

                String rel = it.optString("releaseDate", "");
                int rowYear = rel.length() >= 4 ? parseIntSafe(rel.substring(0, 4)) : -1;
                String normRow = normalizeTitle(it.optString("title", ""));

                boolean exactTitle = normTarget.equals(normRow);
                boolean closeTitle = exactTitle || normRow.contains(normTarget) || normTarget.contains(normRow);
                boolean exactYear = (targetYear > 0 && rowYear == targetYear);
                boolean nearYear = (targetYear > 0 && rowYear > 0 && Math.abs(rowYear - targetYear) <= 1);

                if (!exactYear && !nearYear && !exactTitle) continue;
                if (targetYear > 0 && rowYear > 0 && Math.abs(rowYear - targetYear) > 2) continue;

                int rank = (exactTitle ? 4 : (closeTitle ? 2 : 0))
                        + (exactYear ? 4 : (nearYear ? 2 : 0));
                if (rank > bestRank) {
                    bestRank = rank;
                    bestScore = score;
                    if (exactTitle && exactYear) break;
                }
            }
            return bestScore;
        } catch (Exception e) {
            Log.w(TAG, "Metacritic lookup failed for " + item.title + ": " + e.getMessage());
            return -1;
        }
    }

    private static String httpGet(String urlStr, int connectMs, int readMs) throws Exception {
        HttpURLConnection conn = Ipv4Http.openGetWithRedirects(urlStr, connectMs, readMs, BROWSER_UA);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream(32768);
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = is.read(buf)) > 0 && total < 327680) {
                    bos.write(buf, 0, n);
                    total += n;
                }
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String normalizeTitle(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    private static int parseIntSafe(String s) {
        if (s == null) return -1;
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private static int parsePercent(String s) {
        if (s == null || s.isEmpty()) return -1;
        return parseIntSafe(s.replace("%", "").trim());
    }
}
