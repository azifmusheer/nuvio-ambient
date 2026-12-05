package com.nuvio.trailersaver;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Fetches top 6-7 movie/series cast members (actor name, character name, headshot URL)
 * via TMDB (IMDb external find + title/year search fallback) with 14-day persistent cache
 * and builds circular face-cropped Bitmap portraits for Nuvio Ambient.
 */
public class CastClient {
    private static final String TAG = "NuvioTrailers";
    private static final String PREFS = "nuvio_cast_cache";
    private static final long CACHE_TTL_MS = 14L * 24L * 60L * 60L * 1000L;
    private static final int MAX_CAST = 5;

    private static final String TMDB_BASE = "https://api.themoviedb.org/3";
    private static final String TMDB_IMG_BASE = "https://image.tmdb.org/t/p/w185";
    private static final String TMDB_KEY = "95761a80cf515a5b8a5762782fd95cb7";

    private static final ExecutorService PHOTO_POOL = Executors.newFixedThreadPool(4);

    public static final class CastMember {
        public final String name;
        public final String character;
        public final String photoUrl;
        public Bitmap avatarBitmap;

        public CastMember(String name, String character, String photoUrl) {
            this.name = name != null ? name.trim() : "";
            this.character = cleanCharacter(character);
            this.photoUrl = photoUrl != null ? photoUrl.trim() : "";
        }

        public void recycle() {
            if (avatarBitmap != null && !avatarBitmap.isRecycled()) {
                avatarBitmap.recycle();
                avatarBitmap = null;
            }
        }
    }

    public static List<CastMember> fetchCastWithPhotos(Context ctx, TrailerItem item, int avatarSizePx) {
        List<CastMember> members = fetchCastMetadata(ctx, item);
        if (members.isEmpty()) return members;

        int sizePx = Math.max(36, avatarSizePx);
        List<Future<?>> jobs = new ArrayList<>();
        for (int i = 0; i < members.size(); i++) {
            final CastMember m = members.get(i);
            final boolean isLead = (i == 0);
            jobs.add(PHOTO_POOL.submit((Callable<Void>) () -> {
                Bitmap bmp = null;
                if (!m.photoUrl.isEmpty()) {
                    bmp = downloadAndCircleCrop(m.photoUrl, sizePx, isLead);
                }
                if (bmp == null) {
                    bmp = createInitialsAvatar(m.name, sizePx, isLead);
                }
                m.avatarBitmap = bmp;
                return null;
            }));
        }
        for (Future<?> f : jobs) {
            try {
                f.get();
            } catch (Exception ignored) {
            }
        }
        return members;
    }

    public static List<CastMember> fetchCastMetadata(Context ctx, TrailerItem item) {
        List<CastMember> out = new ArrayList<>();
        if (item == null || item.title == null || item.title.isEmpty()) return out;

        String cacheKey = (item.id != null && !item.id.isEmpty())
                ? item.id
                : (item.title.toLowerCase(Locale.US) + "_" + item.year);

        SharedPreferences sp = ctx != null ? ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE) : null;
        long now = System.currentTimeMillis();
        if (sp != null && sp.contains("d_" + cacheKey)) {
            long savedAt = sp.getLong("t_" + cacheKey, 0L);
            if (savedAt > 0 && (now - savedAt) < CACHE_TTL_MS) {
                return parseCachedList(sp.getString("d_" + cacheKey, ""));
            }
        }

        try {
            String mediaKind = "series".equalsIgnoreCase(item.type) ? "tv" : "movie";
            int tmdbId = -1;

            if (item.id != null && item.id.startsWith("tt")) {
                String findUrl = TMDB_BASE + "/find/" + Uri.encode(item.id)
                        + "?api_key=" + TMDB_KEY + "&external_source=imdb_id";
                String body = httpGet(findUrl);
                if (body != null) {
                    JSONObject root = new JSONObject(body);
                    JSONArray mRes = root.optJSONArray("movie_results");
                    JSONArray tvRes = root.optJSONArray("tv_results");
                    if ("tv".equals(mediaKind) && tvRes != null && tvRes.length() > 0) {
                        tmdbId = tvRes.optJSONObject(0).optInt("id", -1);
                    } else if (mRes != null && mRes.length() > 0) {
                        tmdbId = mRes.optJSONObject(0).optInt("id", -1);
                        mediaKind = "movie";
                    } else if (tvRes != null && tvRes.length() > 0) {
                        tmdbId = tvRes.optJSONObject(0).optInt("id", -1);
                        mediaKind = "tv";
                    }
                }
            }

            if (tmdbId <= 0) {
                String searchUrl = TMDB_BASE + "/search/" + mediaKind
                        + "?api_key=" + TMDB_KEY + "&query=" + Uri.encode(item.title);
                if (item.year != null && item.year.matches("\\d{4}")) {
                    searchUrl += ("tv".equals(mediaKind) ? "&first_air_date_year=" : "&year=") + item.year;
                }
                String body = httpGet(searchUrl);
                if (body != null) {
                    JSONArray results = new JSONObject(body).optJSONArray("results");
                    if (results != null && results.length() > 0) {
                        tmdbId = results.optJSONObject(0).optInt("id", -1);
                    }
                }
            }

            if (tmdbId > 0) {
                String credUrl = TMDB_BASE + "/" + mediaKind + "/" + tmdbId + "/credits?api_key=" + TMDB_KEY;
                String credBody = httpGet(credUrl);
                if (credBody != null) {
                    JSONArray castArr = new JSONObject(credBody).optJSONArray("cast");
                    if (castArr != null) {
                        List<CastMember> noPhotoFallback = new ArrayList<>();
                        for (int i = 0; i < castArr.length() && out.size() < MAX_CAST; i++) {
                            JSONObject c = castArr.optJSONObject(i);
                            if (c == null) continue;
                            String name = c.optString("name", "").trim();
                            if (name.isEmpty()) continue;
                            String character = c.optString("character", "");
                            String profile = c.optString("profile_path", "").trim();
                            String photoUrl = (!profile.isEmpty() && !"null".equalsIgnoreCase(profile))
                                    ? (TMDB_IMG_BASE + profile)
                                    : "";
                            CastMember member = new CastMember(name, character, photoUrl);
                            if (!photoUrl.isEmpty()) {
                                out.add(member);
                            } else if (noPhotoFallback.size() < MAX_CAST) {
                                noPhotoFallback.add(member);
                            }
                        }
                        for (CastMember fallback : noPhotoFallback) {
                            if (out.size() >= MAX_CAST) break;
                            out.add(fallback);
                        }
                    }
                }
            }

            if (sp != null) {
                JSONArray arr = new JSONArray();
                for (CastMember m : out) {
                    JSONObject o = new JSONObject();
                    o.put("n", m.name);
                    o.put("c", m.character);
                    o.put("p", m.photoUrl);
                    arr.put(o);
                }
                sp.edit()
                        .putString("d_" + cacheKey, arr.toString())
                        .putLong("t_" + cacheKey, now)
                        .apply();
            }
        } catch (Exception e) {
            Log.w(TAG, "Cast fetch error for " + item.title + ": " + e.getMessage());
        }
        return out;
    }

    private static List<CastMember> parseCachedList(String json) {
        List<CastMember> list = new ArrayList<>();
        if (json == null || json.isEmpty()) return list;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length() && i < MAX_CAST; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("n", "");
                if (!name.isEmpty()) {
                    list.add(new CastMember(name, o.optString("c", ""), o.optString("p", "")));
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private static String cleanCharacter(String raw) {
        if (raw == null) return "";
        String c = raw.replaceAll("\\s*\\(voice\\)", "")
                .replaceAll("\\s*\\(uncredited\\)", "")
                .replaceAll("\\s*\\(archive footage\\)", "")
                .trim();
        int slash = c.indexOf('/');
        if (slash > 0 && c.length() > 22) {
            c = c.substring(0, slash).trim();
        }
        return c;
    }

    private static Bitmap downloadAndCircleCrop(String urlStr, int targetPx, boolean isLead) {
        HttpURLConnection conn = null;
        try {
            conn = Ipv4Http.openGetWithRedirects(urlStr, 2500, 3500, "NuvioTrailers/1.0");
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) return null;
            try (InputStream is = conn.getInputStream()) {
                Bitmap raw = BitmapFactory.decodeStream(is);
                if (raw == null) return null;
                Bitmap circled = cropHeadshotCircle(raw, targetPx, isLead);
                raw.recycle();
                return circled;
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static Bitmap cropHeadshotCircle(Bitmap src, int sizePx, boolean isLead) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (sw <= 0 || sh <= 0) return null;

        Bitmap out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        float scale = Math.max((float) sizePx / sw, (float) sizePx / sh);
        float scaledW = sw * scale;
        float scaledH = sh * scale;
        float dx = (sizePx - scaledW) * 0.5f;
        // Bias vertical crop slightly upward (22% from top overflow) so faces/heads stay framed cleanly
        float dy = (sizePx - scaledH) * 0.22f;

        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(dx, dy);

        BitmapShader shader = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        shader.setLocalMatrix(matrix);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);
        float cx = sizePx * 0.5f;
        float cy = sizePx * 0.5f;
        float r = (sizePx * 0.5f) - 1f;
        canvas.drawCircle(cx, cy, r, paint);

        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Math.max(1.5f, sizePx * 0.045f));
        ring.setColor(isLead ? 0xCCF5C518 : 0x66FFFFFF);
        canvas.drawCircle(cx, cy, r - ring.getStrokeWidth() * 0.5f, ring);
        return out;
    }

    private static Bitmap createInitialsAvatar(String name, int sizePx, boolean isLead) {
        Bitmap out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        float cx = sizePx * 0.5f;
        float cy = sizePx * 0.5f;
        float r = (sizePx * 0.5f) - 1f;

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(Color.parseColor("#1E293B"));
        canvas.drawCircle(cx, cy, r, bg);

        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(Math.max(1.5f, sizePx * 0.045f));
        ring.setColor(isLead ? 0xCCF5C518 : 0x55FFFFFF);
        canvas.drawCircle(cx, cy, r - ring.getStrokeWidth() * 0.5f, ring);

        String initials = "?";
        if (name != null && !name.isEmpty()) {
            String[] parts = name.trim().split("\\s+");
            if (parts.length >= 2) {
                initials = (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1))
                        .toUpperCase(Locale.US);
            } else {
                initials = parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.US);
            }
        }
        Paint txt = new Paint(Paint.ANTI_ALIAS_FLAG);
        txt.setColor(0xFFE2E8F0);
        txt.setTextSize(sizePx * 0.38f);
        txt.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = txt.getFontMetrics();
        float textY = cy - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(initials, cx, textY, txt);
        return out;
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = Ipv4Http.openGetWithRedirects(urlStr, 3000, 4500, "NuvioTrailers/1.0");
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) return null;
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
