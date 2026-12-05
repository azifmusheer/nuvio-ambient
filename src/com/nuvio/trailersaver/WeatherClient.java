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
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Fetches live local weather via IP geolocation (ipwho.is) or user-selected city/sub-city
 * + Open-Meteo (temperature_2m, apparent_temperature, weather_code, is_day).
 */
public class WeatherClient {
    private static final String TAG = "NuvioTrailers";
    private static final String PREFS = "nuvio_weather_cache";
    private static final long GEO_TTL_MS = 24L * 60L * 60L * 1000L;
    private static final long WEATHER_TTL_MS = 30L * 60L * 1000L;

    public static final class WeatherInfo {
        public final String label;
        public final String locationName;
        public final int wmoCode;
        public final boolean isDay;

        public WeatherInfo(String label, String locationName, int wmoCode, boolean isDay) {
            this.label = label;
            this.locationName = locationName;
            this.wmoCode = wmoCode;
            this.isDay = isDay;
        }
    }

    public static final class LocationOption {
        public final String name;
        public final String subtitle;
        public final double lat;
        public final double lon;

        public LocationOption(String name, String subtitle, double lat, double lon) {
            this.name = name;
            this.subtitle = subtitle;
            this.lat = lat;
            this.lon = lon;
        }
    }

    public static String getCachedAutoCity(Context ctx) {
        if (ctx == null) return "";
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("auto_city", "");
    }

    public static void invalidateWeatherCache(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove("weather_at")
                .remove("temp_c")
                .remove("apparent_c")
                .apply();
    }

    public static WeatherInfo fetchWeather(Context ctx, AppConfig config) {
        if (ctx == null || config == null) return null;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();

        boolean useCustom = "custom".equals(config.weatherLocationMode)
                && !Float.isNaN(config.weatherLat)
                && !Float.isNaN(config.weatherLon)
                && config.weatherLocationName != null
                && !config.weatherLocationName.isEmpty();

        float targetLat = useCustom ? config.weatherLat : Float.NaN;
        float targetLon = useCustom ? config.weatherLon : Float.NaN;
        String targetCity = useCustom ? config.weatherLocationName : sp.getString("auto_city", "");

        if (!useCustom) {
            float cachedLat = sp.getFloat("lat", Float.NaN);
            float cachedLon = sp.getFloat("lon", Float.NaN);
            long geoAge = now - sp.getLong("geo_at", 0L);
            if (!Float.isNaN(cachedLat) && !Float.isNaN(cachedLon)
                    && geoAge >= 0 && geoAge <= GEO_TTL_MS && !targetCity.isEmpty()) {
                targetLat = cachedLat;
                targetLon = cachedLon;
            } else {
                try {
                    JSONObject geo = new JSONObject(httpGet("https://ipwho.is/"));
                    if (geo.optBoolean("success", false)) {
                        targetLat = (float) geo.optDouble("latitude", Double.NaN);
                        targetLon = (float) geo.optDouble("longitude", Double.NaN);
                        String city = geo.optString("city", "").trim();
                        if (city.isEmpty()) city = geo.optString("region", "").trim();
                        if (!Float.isNaN(targetLat) && !Float.isNaN(targetLon)) {
                            targetCity = city;
                            sp.edit()
                                    .putFloat("lat", targetLat)
                                    .putFloat("lon", targetLon)
                                    .putString("auto_city", city)
                                    .putLong("geo_at", now)
                                    .apply();
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Geo lookup failed: " + e.getMessage());
                    targetLat = cachedLat;
                    targetLon = cachedLon;
                }
            }
        }

        if (Float.isNaN(targetLat) || Float.isNaN(targetLon)) {
            return null;
        }

        // Return cached weather if fresh and coordinates match the requested location
        long weatherAge = now - sp.getLong("weather_at", 0L);
        float cachedWeatherLat = sp.getFloat("weather_lat", Float.NaN);
        float cachedWeatherLon = sp.getFloat("weather_lon", Float.NaN);
        boolean sameCoords = !Float.isNaN(cachedWeatherLat) && !Float.isNaN(cachedWeatherLon)
                && Math.abs(cachedWeatherLat - targetLat) < 0.01f
                && Math.abs(cachedWeatherLon - targetLon) < 0.01f;

        if (sameCoords && weatherAge >= 0 && weatherAge < WEATHER_TTL_MS && sp.contains("temp_c")) {
            float tempC = sp.getFloat("temp_c", Float.NaN);
            float apparentC = sp.getFloat("apparent_c", Float.NaN);
            int code = sp.getInt("weather_code", -1);
            boolean isDay = sp.contains("is_day") ? sp.getBoolean("is_day", inferIsDay()) : inferIsDay();
            if (!Float.isNaN(tempC)) {
                String label = formatWeather(
                        tempC, apparentC, code, targetCity,
                        config.useFahrenheit, config.showFeelsLike, config.showWeatherLocation);
                return new WeatherInfo(label, targetCity, code, isDay);
            }
        }

        try {
            String url = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,apparent_temperature,weather_code,is_day",
                    targetLat, targetLon);
            JSONObject root = new JSONObject(httpGet(url));
            JSONObject cur = root.optJSONObject("current");
            if (cur == null) return null;

            float tempC = (float) cur.optDouble("temperature_2m", Double.NaN);
            float apparentC = (float) cur.optDouble("apparent_temperature", Double.NaN);
            int code = cur.optInt("weather_code", -1);
            boolean isDay = cur.has("is_day") ? (cur.optInt("is_day", 1) == 1) : inferIsDay();
            if (Float.isNaN(tempC)) return null;

            sp.edit()
                    .putFloat("temp_c", tempC)
                    .putFloat("apparent_c", apparentC)
                    .putInt("weather_code", code)
                    .putBoolean("is_day", isDay)
                    .putFloat("weather_lat", targetLat)
                    .putFloat("weather_lon", targetLon)
                    .putLong("weather_at", now)
                    .apply();

            String label = formatWeather(
                    tempC, apparentC, code, targetCity,
                    config.useFahrenheit, config.showFeelsLike, config.showWeatherLocation);
            Log.i(TAG, "Weather updated: " + label + (isDay ? " (day)" : " (night)"));
            return new WeatherInfo(label, targetCity, code, isDay);
        } catch (Exception e) {
            Log.w(TAG, "Weather fetch failed: " + e.getMessage());
            if (sameCoords && sp.contains("temp_c")) {
                float tempC = sp.getFloat("temp_c", Float.NaN);
                float apparentC = sp.getFloat("apparent_c", Float.NaN);
                int code = sp.getInt("weather_code", -1);
                boolean isDay = sp.contains("is_day") ? sp.getBoolean("is_day", inferIsDay()) : inferIsDay();
                if (!Float.isNaN(tempC)) {
                    String label = formatWeather(
                            tempC, apparentC, code, targetCity,
                            config.useFahrenheit, config.showFeelsLike, config.showWeatherLocation);
                    return new WeatherInfo(label, targetCity, code, isDay);
                }
            }
            return null;
        }
    }

    /**
     * Searches cities, towns, and sub-cities via Open-Meteo Geocoding with Nominatim fallback.
     */
    public static List<LocationOption> searchLocations(String query) {
        List<LocationOption> out = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return out;
        String q = query.trim();

        // 1. Open-Meteo Geocoding
        try {
            String url = "https://geocoding-api.open-meteo.com/v1/search?name="
                    + Uri.encode(q) + "&count=12&language=en&format=json";
            JSONObject root = new JSONObject(httpGet(url));
            JSONArray results = root.optJSONArray("results");
            if (results != null) {
                for (int i = 0; i < results.length(); i++) {
                    JSONObject r = results.optJSONObject(i);
                    if (r == null) continue;
                    String name = r.optString("name", "").trim();
                    if (name.isEmpty()) continue;
                    double lat = r.optDouble("latitude", Double.NaN);
                    double lon = r.optDouble("longitude", Double.NaN);
                    if (Double.isNaN(lat) || Double.isNaN(lon)) continue;
                    StringBuilder sub = new StringBuilder();
                    appendPart(sub, r.optString("admin2", ""));
                    appendPart(sub, r.optString("admin1", ""));
                    appendPart(sub, r.optString("country", ""));
                    out.add(new LocationOption(name, sub.toString(), lat, lon));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Open-Meteo geocode failed: " + e.getMessage());
        }

        // 2. Nominatim fallback for smaller suburbs / sub-cities (e.g. Wellawatte, Kollupitiya)
        if (out.size() < 3) {
            try {
                String url = "https://nominatim.openstreetmap.org/search?q="
                        + Uri.encode(q) + "&format=json&addressdetails=1&limit=10";
                JSONArray arr = new JSONArray(httpGet(url));
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject r = arr.optJSONObject(i);
                    if (r == null) continue;
                    String display = r.optString("display_name", "");
                    String name = r.optString("name", "").trim();
                    if (name.isEmpty() && !display.isEmpty()) {
                        name = display.split(",")[0].trim();
                    }
                    if (name.isEmpty()) continue;
                    double lat = Double.parseDouble(r.optString("lat", "NaN"));
                    double lon = Double.parseDouble(r.optString("lon", "NaN"));
                    if (Double.isNaN(lat) || Double.isNaN(lon)) continue;

                    JSONObject addr = r.optJSONObject("address");
                    StringBuilder sub = new StringBuilder();
                    if (addr != null) {
                        appendPart(sub, addr.optString("city", addr.optString("town", "")));
                        appendPart(sub, addr.optString("state", ""));
                        appendPart(sub, addr.optString("country", ""));
                    } else if (display.contains(",")) {
                        sub.append(display.substring(display.indexOf(',') + 1).trim());
                    }
                    out.add(new LocationOption(name, sub.toString(), lat, lon));
                }
            } catch (Exception e) {
                Log.w(TAG, "Nominatim search failed: " + e.getMessage());
            }
        }
        return out;
    }

    private static void appendPart(StringBuilder sb, String val) {
        if (val == null) return;
        String t = val.trim();
        if (t.isEmpty()) return;
        if (sb.length() > 0) sb.append(", ");
        sb.append(t);
    }

    private static boolean inferIsDay() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour >= 6 && hour < 18;
    }

    private static String formatWeather(
            float tempC,
            float apparentC,
            int code,
            String locationName,
            boolean useFahrenheit,
            boolean showFeelsLike,
            boolean showLocation) {
        int val = useFahrenheit ? Math.round(tempC * 9f / 5f + 32f) : Math.round(tempC);
        String unit = useFahrenheit ? "°F" : "°C";
        String cond = describeWmo(code);

        StringBuilder sb = new StringBuilder();
        sb.append(val).append(unit);
        if (!cond.isEmpty()) {
            sb.append(" ").append(cond);
        }
        if (showFeelsLike && !Float.isNaN(apparentC)) {
            int feelsVal = useFahrenheit ? Math.round(apparentC * 9f / 5f + 32f) : Math.round(apparentC);
            sb.append(" · Feels ").append(feelsVal).append(unit);
        }
        if (showLocation && locationName != null && !locationName.trim().isEmpty()) {
            sb.append(" · ").append(locationName.trim());
        }
        return sb.toString();
    }

    private static String describeWmo(int code) {
        if (code == 0) return "Clear";
        if (code == 1 || code == 2) return "Partly Cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code >= 85 && code <= 86) return "Snow";
        if (code >= 95 && code <= 99) return "Storm";
        return "";
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = Ipv4Http.openGetWithRedirects(urlStr, 4000, 6000, "NuvioAmbient/1.4");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new RuntimeException("HTTP " + code);
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }
}
