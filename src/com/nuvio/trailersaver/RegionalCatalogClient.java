package com.nuvio.trailersaver;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Provides verified Tamil, Malayalam, and Indonesian/Asian Horror movie trailers
 * (enriched via Cinemeta /meta/movie/<id>.json + live MediaFusion new-release discovery),
 * cached on disk for 24 hours so subsequent launches load in < 50ms.
 */
public class RegionalCatalogClient {
    private static final String TAG = "NuvioTrailers";
    private static final String META_BASE = "https://v3-cinemeta.strem.io/meta/movie/";
    private static final long CACHE_TTL_MS = 24L * 60L * 60L * 1000L; // 24 hours
    private static final long SNAPSHOT_TTL_MS = 12L * 60L * 60L * 1000L; // 12 hours

    private static final String[] TAMIL_SEEDS = {
        "tt9179430",  // Vikram (2022)
        "tt9900782",  // Kaithi (2019)
        "tt15654328", // Leo (2023)
        "tt11663228", // Jailer (2023)
        "tt26548265", // Maharaja (2024)
        "tt27118357", // Amaran (2024)
        "tt7019942",  // Super Deluxe (2019)
        "tt5959980",  // Vada Chennai (2018)
        "tt10189514", // Soorarai Pottru (2020)
        "tt7019842",  // 96 (2018)
        "tt7060344",  // Ratsasan (2018)
        "tt8176054",  // Pariyerum Perumal (2018)
        "tt25434834", // Viduthalai Part 2 (2024)
        "tt26936666", // Vettaiyan (2024)
        "tt4987556",  // Thani Oruvan (2015)
        "tt6148156",  // Vikram Vedha (2017)
        "tt4983780",  // Maanaadu (2021)
        "tt27007466", // Lubber Pandhu (2024)
        "tt27411198", // Garudan (2023)
        "tt21261388", // Gargi (2022)
        "tt22488728", // Love Today (2022)
        "tt11581174", // Karnan (2021)
        "tt7060460",  // Theeran Adhigaram Ondru (2017)
        "tt15163652", // Thunivu (2023)
        "tt6485666",  // Mersal (2017)
        "tt1305797",  // Enthiran (2010)
        "tt0479751",  // Sivaji (2007)
        "tt2585562",  // Pizza (2012)
        "tt3569782",  // Jigarthanda (2014)
        "tt24226474", // Jigarthanda Double X (2023)
        "tt4701688",  // Demonte Colony (2015)
    };

    private static final String[] MALAYALAM_SEEDS = {
        "tt26458038", // Manjummel Boys (2024)
        "tt26660021", // Aavesham (2024)
        "tt27431598", // Bramayugam (2024)
        "tt28288786", // Premalu (2024)
        "tt8413338",  // Kumbalangi Nights (2019)
        "tt3417422",  // Drishyam (2013)
        "tt15501640", // Drishyam 2 (2022)
        "tt15980138", // Kishkindha Kaandam (2024)
        "tt5525650",  // The Goat Life (2024)
        "tt9006564",  // 2018 (2023)
        "tt7268738",  // Minnal Murali (2021)
        "tt6067752",  // Lucifer (2019)
        "tt10505918", // L2: Empuraan (2025)
        "tt29383379", // Marco (2024)
        "tt32495687", // Sookshma Darshini (2024)
        "tt20249418", // Romancham (2023)
        "tt14002046", // Bheeshma Parvam (2022)
        "tt3668162",  // Bangalore Days (2014)
        "tt4679210",  // Premam (2015)
        "tt2218988",  // Ustad Hotel (2012)
        "tt5082014",  // Charlie (2015)
        "tt15560626", // Bhoothakaalam (2022)
        "tt11322920", // Ayyappanum Koshiyum (2020)
        "tt28358950", // Neru (2023)
        "tt13299890", // The Great Indian Kitchen (2021)
        "tt19886242", // Rorschach (2022)
        "tt11410312", // Falimy (2023)
        "tt22818604", // Kaathal - The Core (2023)
        "tt28364355", // Varshangalkku Shesham (2024)
        "tt27302079", // Aattam (2023)
        "tt6315524",  // Take Off (2017)
        "tt4851630",  // Maheshinte Prathikaaram (2016)
        "tt8721556",  // Jallikattu (2019)
        "tt8561086",  // Joseph (2018)
        "tt2924472",  // Mumbai Police (2013)
        "tt3124456",  // Memories (2013)
    };

    private static final String[] INDO_HORROR_SEEDS = {
        "tt7076834",  // Satan's Slaves (2017)
        "tt16915972", // Satan's Slaves 2: Communion (2022)
        "tt9000302",  // Impetigore (2020)
        "tt8765496",  // May the Devil Take You (2018)
        "tt10776270", // May the Devil Take You Too (2020)
        "tt10656188", // The Queen of Black Magic (2019)
        "tt11013610", // KKN di Desa Penari (2022)
        "tt23136186", // Sewu Dino (2023)
        "tt32433566", // The Unholy 2 / Qodrat 2 (2025)
        "tt27004148", // Grave Torture / Siksa Kubur (2024)
        "tt28763074", // Dancing Village: The Curse Begins (2024)
        "tt30750109", // The Corpse Washer / Pemandi Jenazah (2024)
        "tt11448138", // Ivanna (2022)
        "tt6496236",  // Danur (2017)
        "tt1447791",  // Macabre / Rumah Dara (2013)
        "tt25872924", // Waktu Maghrib (2023)
        "tt27680383", // The Verge of Death (2023)
        "tt28857853", // Vina: Before 7 Days (2024)
        "tt1185438",  // Pocong (2006)
        "tt14954636", // The Womb / Inang (2022)
        "tt1495818",  // Keramat (2009)
        "tt31592660", // Sumala (2025)
        "tt31434122", // Perewangan (2024)
        "tt33349807", // Sugar Mill / Pabrik Gula (2025)
        "tt31109457", // Kang Mak from Pee Mak (2024)
        "tt30489977", // Soul Reaper / Respati (2024)
        "tt8960204",  // Asih (2018)
        "tt6506146",  // The 3rd Eye (2017)
        "tt13446168", // The Medium (2021)
        "tt18968540", // Incantation (2022)
        "tt27802490", // Exhuma (2024)
        "tt5215952",  // The Wailing (2016)
        "tt8119752",  // Gonjiam: Haunted Asylum (2018)
        "tt0440803",  // Shutter (2004)
        "tt0930083",  // Noroi (2017)
        "tt0286751",  // Pulse (2005)
        "tt0178868",  // Ringu (1998)
        "tt0364385",  // Ju-on: The Grudge (2003)
        "tt8239946",  // Tumbbad (2018)
    };

    public static List<TrailerItem> fetchTamilAndMalayalam(
            Context ctx,
            Set<String> seenYtIds,
            Set<String> seenItemIds) {
        List<TrailerItem> out = new ArrayList<>();
        out.addAll(fetchCategory(
                ctx,
                "reg_tamil_v2.json",
                TAMIL_SEEDS,
                "https://mediafusion.elfhosted.com/catalog/movie/tamil_hdrip.json",
                "Tamil",
                seenYtIds,
                seenItemIds));
        out.addAll(fetchCategory(
                ctx,
                "reg_malayalam_v2.json",
                MALAYALAM_SEEDS,
                "https://mediafusion.elfhosted.com/catalog/movie/malayalam_hdrip.json",
                "Malayalam",
                seenYtIds,
                seenItemIds));
        Collections.shuffle(out);
        return out;
    }

    public static List<TrailerItem> fetchIndoHorror(
            Context ctx,
            Set<String> seenYtIds,
            Set<String> seenItemIds) {
        List<TrailerItem> out = fetchCategory(
                ctx,
                "reg_indo_horror_v1.json",
                INDO_HORROR_SEEDS,
                null,
                "Indonesian Horror",
                seenYtIds,
                seenItemIds);
        Collections.shuffle(out);
        return out;
    }

    private static List<TrailerItem> fetchCategory(
            Context ctx,
            String cacheName,
            String[] seedIds,
            String liveDiscoveryUrl,
            String tagLabel,
            Set<String> seenYtIds,
            Set<String> seenItemIds) {

        List<TrailerItem> cached = readItemListCache(ctx, cacheName, CACHE_TTL_MS);
        if (cached != null && !cached.isEmpty()) {
            return dedup(cached, seenYtIds, seenItemIds);
        }

        LinkedHashSet<String> allIds = new LinkedHashSet<>();
        Collections.addAll(allIds, seedIds);

        // Live new-release discovery from MediaFusion (adds fresh Tamil/Malayalam movies automatically)
        if (liveDiscoveryUrl != null) {
            try {
                String body = httpGet(liveDiscoveryUrl, 3500, 5000);
                if (body != null) {
                    JSONObject root = new JSONObject(body);
                    JSONArray metas = root.optJSONArray("metas");
                    if (metas != null) {
                        int added = 0;
                        for (int i = 0; i < metas.length() && added < 20; i++) {
                            JSONObject m = metas.optJSONObject(i);
                            if (m == null) continue;
                            String id = m.optString("id", "").trim();
                            if (id.startsWith("tt") && !allIds.contains(id)) {
                                allIds.add(id);
                                added++;
                            }
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Live discovery skipped for " + tagLabel + ": " + e.getMessage());
            }
        }

        // Enrich all IDs in parallel via Cinemeta /meta/movie/<id>.json (6 threads -> ~2s total)
        final Set<String> seedSet = new LinkedHashSet<>();
        Collections.addAll(seedSet, seedIds);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<TrailerItem>> futures = new ArrayList<>();
        for (final String ttId : allIds) {
            final boolean isSeed = seedSet.contains(ttId);
            futures.add(pool.submit(new Callable<TrailerItem>() {
                @Override
                public TrailerItem call() {
                    return fetchMetaItem(ttId, tagLabel, isSeed);
                }
            }));
        }

        List<TrailerItem> fetched = new ArrayList<>();
        for (Future<TrailerItem> f : futures) {
            try {
                TrailerItem item = f.get();
                if (item != null) {
                    fetched.add(item);
                }
            } catch (Exception ignored) {
            }
        }
        pool.shutdownNow();

        if (!fetched.isEmpty()) {
            writeItemListCache(ctx, cacheName, fetched);
            Log.i(TAG, "Loaded " + fetched.size() + " " + tagLabel + " trailers");
        }
        return dedup(fetched, seenYtIds, seenItemIds);
    }

    private static TrailerItem fetchMetaItem(String ttId, String tagLabel, boolean isSeed) {
        try {
            String body = httpGet(META_BASE + ttId + ".json", 3500, 5000);
            if (body == null || body.length() < 40) return null;
            JSONObject meta = new JSONObject(body).optJSONObject("meta");
            if (meta == null) return null;

            String ytId = pickTrailerId(meta);
            if (ytId.isEmpty()) return null;

            String imdbRating = meta.optString("imdbRating", "").trim();
            if (!isValidRating(imdbRating)) return null;

            String title = meta.optString("name", "").trim();
            if (title.isEmpty()) return null;

            String year = extractYear(meta.optString("releaseInfo", ""));
            String country = meta.optString("country", "");

            // Strict validation for live-discovered regional titles so dubbed/mis-tagged
            // non-Indian movies (e.g., Hollywood movies in MediaFusion) are NEVER labeled Tamil/Malayalam
            boolean isSouthIndianTag = "Tamil".equals(tagLabel) || "Malayalam".equals(tagLabel);
            if (isSouthIndianTag) {
                if (!country.toLowerCase(java.util.Locale.US).contains("india")) {
                    return null;
                }
                if (!isSeed && !year.isEmpty()) {
                    try {
                        if (Integer.parseInt(year) < 2010) return null;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }

            String genres = joinGenresWithTag(meta.optJSONArray("genres"), tagLabel);

            String logo = meta.optString("logo", "").trim();
            if (logo.isEmpty() && ttId.startsWith("tt")) {
                logo = "https://images.metahub.space/logo/medium/" + ttId + "/img";
            }
            String backdrop = meta.optString("background", "");
            if (backdrop.isEmpty()) backdrop = meta.optString("poster", "");

            return new TrailerItem(ttId, "movie", title, year, genres, imdbRating, logo, backdrop, ytId);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static List<TrailerItem> dedup(
            List<TrailerItem> source,
            Set<String> seenYtIds,
            Set<String> seenItemIds) {
        List<TrailerItem> out = new ArrayList<>();
        for (TrailerItem item : source) {
            if (item == null || item.youtubeId.isEmpty()) continue;
            if (seenYtIds.contains(item.youtubeId)) continue;
            if (!item.id.isEmpty() && seenItemIds.contains(item.id)) continue;
            seenYtIds.add(item.youtubeId);
            if (!item.id.isEmpty()) seenItemIds.add(item.id);
            out.add(item);
        }
        return out;
    }

    // --- Fast-start mixed pool snapshot (so screensaver starts from full 500+ mix in <80ms!) ---

    public static List<TrailerItem> loadPoolSnapshot(Context ctx, AppConfig cfg) {
        String key = snapshotFileName(cfg);
        return readItemListCache(ctx, key, SNAPSHOT_TTL_MS);
    }

    public static void savePoolSnapshot(Context ctx, AppConfig cfg, List<TrailerItem> allItems) {
        if (ctx == null || allItems == null || allItems.size() < 20) return;
        writeItemListCache(ctx, snapshotFileName(cfg), allItems);
    }

    private static String snapshotFileName(AppConfig cfg) {
        String raw = cfg.feed + "_" + cfg.genre + "_" + cfg.minYear;
        return "pool_snap_v3_" + Math.abs(raw.hashCode()) + ".json";
    }

    private static List<TrailerItem> readItemListCache(Context ctx, String fileName, long ttlMs) {
        if (ctx == null) return null;
        try {
            File f = new File(ctx.getCacheDir(), fileName);
            if (!f.exists()) return null;
            long age = System.currentTimeMillis() - f.lastModified();
            if (age < 0 || age > ttlMs) return null;

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (FileInputStream fis = new FileInputStream(f)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
            }
            JSONArray arr = new JSONArray(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            List<TrailerItem> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String yt = o.optString("yt", "");
                if (yt.isEmpty()) continue;
                out.add(new TrailerItem(
                        o.optString("id", ""),
                        o.optString("type", "movie"),
                        o.optString("title", ""),
                        o.optString("year", ""),
                        o.optString("genres", ""),
                        o.optString("imdb", ""),
                        o.optString("logo", ""),
                        o.optString("bg", ""),
                        yt));
            }
            return out.isEmpty() ? null : out;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void writeItemListCache(Context ctx, String fileName, List<TrailerItem> list) {
        if (ctx == null || list == null || list.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray();
            for (TrailerItem item : list) {
                JSONObject o = new JSONObject();
                o.put("id", item.id);
                o.put("type", item.type);
                o.put("title", item.title);
                o.put("year", item.year);
                o.put("genres", item.genres);
                o.put("imdb", item.imdbRating);
                o.put("logo", item.logoUrl);
                o.put("bg", item.backdropUrl);
                o.put("yt", item.youtubeId);
                arr.put(o);
            }
            File f = new File(ctx.getCacheDir(), fileName);
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private static String pickTrailerId(JSONObject m) {
        JSONArray trailers = m.optJSONArray("trailers");
        if (trailers != null && trailers.length() > 0) {
            for (int i = 0; i < trailers.length(); i++) {
                JSONObject t = trailers.optJSONObject(i);
                if (t == null) continue;
                String src = t.optString("source", "");
                if (!src.isEmpty() && "Trailer".equalsIgnoreCase(t.optString("type", ""))) {
                    return src;
                }
            }
            JSONObject first = trailers.optJSONObject(0);
            if (first != null) return first.optString("source", "");
        }
        return "";
    }

    private static boolean isValidRating(String r) {
        if (r == null || r.isEmpty() || "N/A".equalsIgnoreCase(r)) return false;
        try {
            return Float.parseFloat(r) > 0f;
        } catch (Exception e) {
            return false;
        }
    }

    private static String extractYear(String releaseInfo) {
        if (releaseInfo == null) return "";
        String t = releaseInfo.trim();
        return t.length() >= 4 ? t.substring(0, 4) : t;
    }

    private static String joinGenresWithTag(JSONArray arr, String tagLabel) {
        StringBuilder sb = new StringBuilder();
        if ("Tamil".equals(tagLabel) || "Malayalam".equals(tagLabel)) {
            sb.append(tagLabel);
        }
        if (arr != null) {
            int max = Math.min(arr.length(), sb.length() > 0 ? 2 : 3);
            for (int i = 0; i < max; i++) {
                String g = arr.optString(i, "").trim();
                if (g.isEmpty()) continue;
                if (sb.length() > 0) sb.append(" • ");
                sb.append(g);
            }
        }
        return sb.toString();
    }

    private static String httpGet(String urlStr, int connectMs, int readMs) throws Exception {
        HttpURLConnection conn = Ipv4Http.openGetWithRedirects(urlStr, connectMs, readMs, "NuvioTrailers/1.0");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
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
