package com.nuvio.trailersaver;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;

/**
 * Fetches live local weather via free IP geolocation (ipwho.is) + Open-Meteo (no API key).
 * Caches location for 24h and weather for 30 minutes, including WMO code and day/night flag
 * for the animated mini weather icon.
 */
public class WeatherClient {
    private static final String TAG = "NuvioTrailers";
    private static final String PREFS = "nuvio_weather_cache";
    private static final long GEO_TTL_MS = 24L * 60L * 60L * 1000L;
    private static final long WEATHER_TTL_MS = 30L * 60L * 1000L;

    public static final class WeatherInfo {
        public final String label;
        public final int wmoCode;
        public final boolean isDay;

        public WeatherInfo(String label, int wmoCode, boolean isDay) {
            this.label = label;
            this.wmoCode = wmoCode;
            this.isDay = isDay;
        }
    }

    public static WeatherInfo fetchWeather(Context ctx, boolean useFahrenheit) {
        if (ctx == null) return null;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();

        // Return cached weather if still fresh
        long lastWeatherAt = sp.getLong("weather_at", 0L);
        long weatherAge = now - lastWeatherAt;
        if (weatherAge >= 0 && weatherAge < WEATHER_TTL_MS && sp.contains("temp_c")) {
            float tempC = sp.getFloat("temp_c", Float.NaN);
            int code = sp.getInt("weather_code", -1);
            boolean isDay = sp.contains("is_day") ? sp.getBoolean("is_day", inferIsDay()) : inferIsDay();
            if (!Float.isNaN(tempC)) {
                return new WeatherInfo(formatWeather(tempC, code, useFahrenheit), code, isDay);
            }
        }

        try {
            // 1. Resolve or load cached coordinates
            float lat = sp.getFloat("lat", Float.NaN);
            float lon = sp.getFloat("lon", Float.NaN);
            long lastGeoAt = sp.getLong("geo_at", 0L);
            long geoAge = now - lastGeoAt;
            if (Float.isNaN(lat) || Float.isNaN(lon) || geoAge < 0 || geoAge > GEO_TTL_MS) {
                JSONObject geo = new JSONObject(httpGet("https://ipwho.is/"));
                if (geo.optBoolean("success", false)) {
                    lat = (float) geo.optDouble("latitude", Double.NaN);
                    lon = (float) geo.optDouble("longitude", Double.NaN);
                    if (!Float.isNaN(lat) && !Float.isNaN(lon)) {
                        sp.edit()
                            .putFloat("lat", lat)
                            .putFloat("lon", lon)
                            .putLong("geo_at", now)
                            .apply();
                    }
                }
            }

            if (Float.isNaN(lat) || Float.isNaN(lon)) {
                return null;
            }

            // 2. Fetch live Open-Meteo current weather + day/night flag
            String url = String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code,is_day",
                    lat, lon);
            JSONObject root = new JSONObject(httpGet(url));
            JSONObject cur = root.optJSONObject("current");
            if (cur == null) return null;

            float tempC = (float) cur.optDouble("temperature_2m", Double.NaN);
            int code = cur.optInt("weather_code", -1);
            boolean isDay = cur.has("is_day") ? (cur.optInt("is_day", 1) == 1) : inferIsDay();
            if (Float.isNaN(tempC)) return null;

            sp.edit()
                .putFloat("temp_c", tempC)
                .putInt("weather_code", code)
                .putBoolean("is_day", isDay)
                .putLong("weather_at", now)
                .apply();

            String label = formatWeather(tempC, code, useFahrenheit);
            Log.i(TAG, "Weather updated: " + label + (isDay ? " (day)" : " (night)"));
            return new WeatherInfo(label, code, isDay);
        } catch (Exception e) {
            Log.w(TAG, "Weather fetch failed: " + e.getMessage());
            if (sp.contains("temp_c")) {
                float tempC = sp.getFloat("temp_c", Float.NaN);
                int code = sp.getInt("weather_code", -1);
                boolean isDay = sp.contains("is_day") ? sp.getBoolean("is_day", inferIsDay()) : inferIsDay();
                if (!Float.isNaN(tempC)) {
                    return new WeatherInfo(formatWeather(tempC, code, useFahrenheit), code, isDay);
                }
            }
            return null;
        }
    }

    private static boolean inferIsDay() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour >= 6 && hour < 18;
    }

    private static String formatWeather(float tempC, int code, boolean useFahrenheit) {
        int val = useFahrenheit ? Math.round(tempC * 9f / 5f + 32f) : Math.round(tempC);
        String unit = useFahrenheit ? "°F" : "°C";
        String cond = describeWmo(code);
        return cond.isEmpty() ? (val + unit) : (val + unit + " " + cond);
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
        HttpURLConnection conn = Ipv4Http.openGetWithRedirects(urlStr, 4000, 6000, "NuvioTrailers/1.0");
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
