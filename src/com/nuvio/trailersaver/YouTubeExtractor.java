package com.nuvio.trailersaver;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves playable MP4 (H.264 + AAC) trailer streams directly from YouTube InnerTube.
 *
 * Client order:
 * 1. VISIONOS (with cached watch-page apiKey + visitorData): bypasses YouTube's 1 MB IOS/ANDROID
 *    byte-range 403 cap on audio & video segments, giving clean adaptive MP4 audio + video.
 * 2. ANDROID (20.10.35): reliable fallback, also includes muxed formats when adaptive fails.
 * 3. IOS (20.10.4): final fallback if needed.
 */
public class YouTubeExtractor {
    private static final String TAG = "NuvioTrailers";
    private static final String WATCH_UA =
            "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36";
    private static final String FALLBACK_API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8";
    private static final long WATCH_CONFIG_TTL_MS = 30L * 60L * 1000L;

    public static final String VISIONOS_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15";
    public static final String ANDROID_UA =
            "com.google.android.youtube/20.10.35 (Linux; U; Android 14; en_US) gzip";
    public static final String IOS_UA =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";

    private static final Pattern API_KEY_PATTERN = Pattern.compile("\"INNERTUBE_API_KEY\":\"([^\"]+)\"");
    private static final Pattern VISITOR_PATTERN = Pattern.compile("\"VISITOR_DATA\":\"([^\"]+)\"");

    private static volatile String cachedApiKey = null;
    private static volatile String cachedVisitorData = null;
    private static volatile long cachedConfigAtMs = 0L;
    private static final Object CONFIG_LOCK = new Object();

    public static class StreamResult {
        public final String videoUrl;
        public final long videoSize;
        public final String audioUrl;
        public final long audioSize;
        public final String userAgent;
        public final int width;
        public final int height;
        public final String clientName;
        public final String hlsProxyUrl;

        public StreamResult(
                String videoUrl,
                long videoSize,
                String audioUrl,
                long audioSize,
                String userAgent,
                int width,
                int height,
                String clientName,
                String hlsProxyUrl) {
            this.videoUrl = videoUrl;
            this.videoSize = videoSize;
            this.audioUrl = audioUrl;
            this.audioSize = audioSize;
            this.userAgent = userAgent;
            this.width = width;
            this.height = height;
            this.clientName = clientName;
            this.hlsProxyUrl = hlsProxyUrl;
        }
    }

    public static StreamResult extract(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;

        // 1. VISIONOS with watch config (avoids 1 MB range 403 wall on adaptive audio + video)
        StreamResult res = extractWithVisionOs(videoId, false);
        if (res != null) return res;

        // 2. ANDROID client (also provides muxed fallback if adaptive is missing audio)
        res = extractWithAndroid(videoId);
        if (res != null) return res;

        // 3. Refresh watch config once and retry VISIONOS in case visitorData went stale
        res = extractWithVisionOs(videoId, true);
        if (res != null) return res;

        // 4. Final fallback: IOS
        return extractWithIos(videoId);
    }

    private static void ensureWatchConfig(String sampleVideoId, boolean forceRefresh) {
        long now = System.currentTimeMillis();
        if (!forceRefresh && cachedApiKey != null && (now - cachedConfigAtMs) < WATCH_CONFIG_TTL_MS) {
            return;
        }
        synchronized (CONFIG_LOCK) {
            now = System.currentTimeMillis();
            if (!forceRefresh && cachedApiKey != null && (now - cachedConfigAtMs) < WATCH_CONFIG_TTL_MS) {
                return;
            }
            HttpURLConnection conn = null;
            try {
                String url = "https://www.youtube.com/watch?v=" + sampleVideoId + "&hl=en";
                conn = Ipv4Http.openGetWithRedirects(url, 4000, 6000, WATCH_UA);
                if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                    String html = readBody(conn);
                    Matcher km = API_KEY_PATTERN.matcher(html);
                    Matcher vm = VISITOR_PATTERN.matcher(html);
                    cachedApiKey = km.find() ? km.group(1) : FALLBACK_API_KEY;
                    cachedVisitorData = vm.find() ? vm.group(1) : null;
                    cachedConfigAtMs = System.currentTimeMillis();
                    return;
                }
            } catch (Exception e) {
                Log.w(TAG, "Watch config fetch failed: " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
            if (cachedApiKey == null) {
                cachedApiKey = FALLBACK_API_KEY;
                cachedConfigAtMs = System.currentTimeMillis();
            }
        }
    }

    private static StreamResult extractWithVisionOs(String videoId, boolean forceRefreshConfig) {
        try {
            ensureWatchConfig(videoId, forceRefreshConfig);
            String apiKey = cachedApiKey != null ? cachedApiKey : FALLBACK_API_KEY;

            JSONObject client = new JSONObject();
            client.put("clientName", "VISIONOS");
            client.put("clientVersion", "1.02");
            client.put("deviceMake", "Apple");
            client.put("deviceModel", "RealityDevice17,1");
            client.put("osName", "visionOS");
            client.put("osVersion", "26.5.23O471");
            client.put("hl", "en");
            client.put("gl", "US");

            String endpoint = "https://www.youtube.com/youtubei/v1/player?key=" + apiKey + "&prettyPrint=false";
            return requestAndParse(videoId, endpoint, client, VISIONOS_UA, "101", "1.02", cachedVisitorData, "VISIONOS");
        } catch (Exception e) {
            return null;
        }
    }

    private static StreamResult extractWithAndroid(String videoId) {
        try {
            JSONObject client = new JSONObject();
            client.put("clientName", "ANDROID");
            client.put("clientVersion", "20.10.35");
            client.put("osName", "Android");
            client.put("osVersion", "14");
            client.put("platform", "MOBILE");
            client.put("androidSdkVersion", 34);
            client.put("hl", "en");
            client.put("gl", "US");

            String endpoint = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
            return requestAndParse(videoId, endpoint, client, ANDROID_UA, "3", "20.10.35", null, "ANDROID");
        } catch (Exception e) {
            return null;
        }
    }

    private static StreamResult extractWithIos(String videoId) {
        try {
            JSONObject client = new JSONObject();
            client.put("clientName", "IOS");
            client.put("clientVersion", "20.10.4");
            client.put("deviceMake", "Apple");
            client.put("deviceModel", "iPhone16,2");
            client.put("osName", "iPhone");
            client.put("osVersion", "18.3.2.22D82");
            client.put("hl", "en");
            client.put("gl", "US");

            String endpoint = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
            return requestAndParse(videoId, endpoint, client, IOS_UA, "5", "20.10.4", null, "IOS");
        } catch (Exception e) {
            return null;
        }
    }

    private static StreamResult requestAndParse(
            String videoId,
            String endpoint,
            JSONObject client,
            String userAgent,
            String clientId,
            String clientVersion,
            String visitorData,
            String clientLabel) {
        HttpURLConnection conn = null;
        try {
            JSONObject context = new JSONObject();
            context.put("client", client);

            JSONObject payload = new JSONObject();
            payload.put("videoId", videoId);
            payload.put("context", context);
            payload.put("contentCheckOk", true);
            payload.put("racyCheckOk", true);

            conn = Ipv4Http.openConnection(endpoint, 4000, 6000, userAgent);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("x-youtube-client-name", clientId);
            conn.setRequestProperty("x-youtube-client-version", clientVersion);
            if (visitorData != null && !visitorData.isEmpty()) {
                conn.setRequestProperty("x-goog-visitor-id", visitorData);
            }

            byte[] out = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(out);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "InnerTube " + clientLabel + " HTTP " + code + " for " + videoId);
                return null;
            }

            String respBody = readBody(conn);
            JSONObject root = new JSONObject(respBody);
            JSONObject ps = root.optJSONObject("playabilityStatus");
            if (ps == null || !"OK".equalsIgnoreCase(ps.optString("status"))) {
                return null;
            }

            JSONObject sd = root.optJSONObject("streamingData");
            if (sd == null) return null;

            String bestVideoUrl = null;
            long bestVideoSize = -1;
            int bestHeight = 0;
            int bestWidth = 0;

            String bestAudioUrl = null;
            long bestAudioSize = -1;
            int bestAudioBitrate = -1;
            boolean bestAudioIsDefault = false;
            boolean bestAudioNonDrc = false;

            JSONArray adaptive = sd.optJSONArray("adaptiveFormats");
            if (adaptive != null) {
                for (int i = 0; i < adaptive.length(); i++) {
                    JSONObject f = adaptive.optJSONObject(i);
                    if (f == null) continue;
                    String url = f.optString("url", "");
                    if (url.isEmpty()) continue;
                    String mime = f.optString("mimeType", "");

                    // Skip HDR streams (TextureView renders SDR only)
                    JSONObject colorInfo = f.optJSONObject("colorInfo");
                    if (colorInfo != null) {
                        String transfer = colorInfo.optString("transferCharacteristics", "");
                        if (transfer.contains("SMPTEST2084") || transfer.contains("ARIB_STD_B67")) {
                            continue;
                        }
                    }

                    // Prefer hardware-decoded 720p H.264 (avc1) for smooth playback on TV boxes,
                    // falling back to 1080p or 480p if 720p is unavailable
                    if (mime.contains("video/mp4") && mime.contains("avc1")) {
                        int h = f.optInt("height", 0);
                        int w = f.optInt("width", 0);
                        int fps = f.optInt("fps", 30);
                        if (h > 0 && h <= 1080 && fps <= 60) {
                            boolean isBetter;
                            if (bestVideoUrl == null) {
                                isBetter = true;
                            } else if (h <= 720 && bestHeight > 720) {
                                isBetter = true;
                            } else if (h <= 720 && bestHeight <= 720) {
                                isBetter = h > bestHeight;
                            } else {
                                isBetter = bestHeight > 720 && h < bestHeight;
                            }
                            if (isBetter) {
                                bestHeight = h;
                                bestWidth = w;
                                bestVideoUrl = url;
                                bestVideoSize = parseLong(f.optString("contentLength", "-1"));
                            }
                        }
                    } else if (mime.contains("audio/mp4") && mime.contains("mp4a")) {
                        JSONObject track = f.optJSONObject("audioTrack");
                        boolean isDefault = (track == null) || track.optBoolean("audioIsDefault", true);
                        String xtags = f.optString("xtags", "");
                        boolean isNonDrc = !xtags.contains("drc");
                        int br = f.optInt("bitrate", 0);

                        boolean take = false;
                        if (bestAudioUrl == null) {
                            take = true;
                        } else if (isDefault != bestAudioIsDefault) {
                            take = isDefault;
                        } else if (isNonDrc != bestAudioNonDrc) {
                            take = isNonDrc;
                        } else if (br > bestAudioBitrate) {
                            take = true;
                        }
                        if (take) {
                            bestAudioIsDefault = isDefault;
                            bestAudioNonDrc = isNonDrc;
                            bestAudioBitrate = br;
                            bestAudioUrl = url;
                            bestAudioSize = parseLong(f.optString("contentLength", "-1"));
                        }
                    }
                }
            }

            // Fallback to muxed formats (single file with embedded audio) if adaptive audio/video missing
            if (bestVideoUrl == null || bestAudioUrl == null) {
                JSONArray formats = sd.optJSONArray("formats");
                if (formats != null) {
                    String muxUrl = null;
                    long muxSize = -1;
                    int muxW = 0;
                    int muxH = 0;
                    for (int i = 0; i < formats.length(); i++) {
                        JSONObject f = formats.optJSONObject(i);
                        if (f == null) continue;
                        String url = f.optString("url", "");
                        if (url.isEmpty()) continue;
                        int h = f.optInt("height", 0);
                        int w = f.optInt("width", 0);
                        if (h >= muxH) {
                            muxH = h;
                            muxW = w;
                            muxUrl = url;
                            muxSize = parseLong(f.optString("contentLength", "-1"));
                        }
                    }
                    if (bestVideoUrl == null && muxUrl != null) {
                        bestVideoUrl = muxUrl;
                        bestVideoSize = muxSize;
                        bestWidth = muxW;
                        bestHeight = muxH;
                        bestAudioUrl = null;
                        bestAudioSize = -1;
                    }
                }
            }

            String hlsManifestUrl = sd.optString("hlsManifestUrl", "");
            String hlsProxyUrl = null;
            if (!hlsManifestUrl.isEmpty()) {
                hlsProxyUrl = buildPinnedHlsProxyUrl(hlsManifestUrl, userAgent);
            }

            if (bestVideoUrl == null && hlsProxyUrl == null) return null;
            Log.i(TAG, "Resolved [" + clientLabel + "] " + videoId + " -> " + bestWidth + "x" + bestHeight
                    + " (V=" + bestVideoSize + " A=" + bestAudioSize + " HLS=" + (hlsProxyUrl != null) + ")");
            return new StreamResult(
                    bestVideoUrl,
                    bestVideoSize,
                    bestAudioUrl,
                    bestAudioSize,
                    userAgent,
                    bestWidth,
                    bestHeight,
                    clientLabel,
                    hlsProxyUrl
            );
        } catch (Exception e) {
            Log.w(TAG, "Extract [" + clientLabel + "] failed for " + videoId + ": " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Fetches the VISIONOS/IOS HLS master playlist and registers a hardware-friendly
     * <=720p30 H.264 + primary stereo AAC master playlist on LocalHlsProxy with RAM segment caching.
     */
    private static String buildPinnedHlsProxyUrl(String manifestUrl, String userAgent) {
        HttpURLConnection conn = null;
        try {
            conn = Ipv4Http.openGetWithRedirects(manifestUrl, 4000, 6000, userAgent);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            String body = readBody(conn);
            if (body.isEmpty() || !body.contains("#EXT-X-STREAM-INF:")) return null;

            String[] lines = body.split("\\r?\\n");
            java.util.Map<String, String> audioLines = new java.util.HashMap<>();
            java.util.Map<String, Integer> audioScores = new java.util.HashMap<>();

            String bestStreamInf = null;
            String bestVariantUri = null;
            String bestAudioGroup = null;
            int bestScore = Integer.MIN_VALUE;

            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                    String gid = extractAttr(line, "GROUP-ID");
                    if (!gid.isEmpty()) {
                        int aScore = 0;
                        if ("YES".equalsIgnoreCase(extractAttr(line, "DEFAULT"))) aScore += 1000;
                        if ("YES".equalsIgnoreCase(extractAttr(line, "AUTOSELECT"))) aScore += 200;
                        String lang = extractAttr(line, "LANGUAGE").toLowerCase(java.util.Locale.US);
                        if (lang.startsWith("en")) aScore += 300;
                        String name = extractAttr(line, "NAME").toLowerCase(java.util.Locale.US);
                        if (!name.contains("descriptive") && !name.contains("commentary")) aScore += 150;
                        Integer prev = audioScores.get(gid);
                        if (prev == null || aScore > prev) {
                            audioScores.put(gid, aScore);
                            audioLines.put(gid, line);
                        }
                    }
                    continue;
                }
                if (line.startsWith("#EXT-X-STREAM-INF:")) {
                    if (i + 1 >= lines.length) continue;
                    String uri = lines[i + 1].trim();
                    if (uri.isEmpty() || uri.startsWith("#")) continue;

                    String codecs = extractAttr(line, "CODECS");
                    String vRange = extractAttr(line, "VIDEO-RANGE");
                    if (!vRange.isEmpty() && !"SDR".equalsIgnoreCase(vRange)) continue;

                    String res = extractAttr(line, "RESOLUTION");
                    int w = 0, h = 0;
                    int xIdx = res.indexOf('x');
                    if (xIdx > 0) {
                        try {
                            w = Integer.parseInt(res.substring(0, xIdx));
                            h = Integer.parseInt(res.substring(xIdx + 1));
                        } catch (Exception ignored) {}
                    }
                    if (h <= 0 || h > 1080) continue;

                    double fps = 30.0;
                    String fpsStr = extractAttr(line, "FRAME-RATE");
                    if (!fpsStr.isEmpty()) {
                        try {
                            fps = Double.parseDouble(fpsStr);
                        } catch (Exception ignored) {}
                    }

                    String audioGroup = extractAttr(line, "AUDIO");
                    boolean isAvc = codecs.isEmpty() || codecs.contains("avc1");
                    boolean is30Fps = fps <= 30.5;
                    boolean is128kAudio = "234".equals(audioGroup) || codecs.contains("mp4a.40.2");
                    boolean isLandscape = w >= h;
                    long bw = parseLong(extractAttr(line, "BANDWIDTH"));

                    int score = 0;
                    if (isAvc) score += 12000;
                    if (isLandscape) score += 5000;
                    if (is30Fps) score += 4000;
                    if (h == 720) score += 3500;
                    else if (h <= 720) score += h * 3;
                    else score += (2000 - h);
                    if (is128kAudio) score += 800;
                    if (bw > 0 && bw <= 4500000L) score += 400;

                    if (score > bestScore) {
                        bestScore = score;
                        bestStreamInf = line;
                        bestVariantUri = uri;
                        bestAudioGroup = audioGroup;
                    }
                }
            }

            if (bestStreamInf == null || bestVariantUri == null) return null;

            String cleanStreamInf = bestStreamInf.replaceAll(",?SUBTITLES=\"[^\"]*\"", "");
            String chosenAudioLine = null;
            if (!bestAudioGroup.isEmpty() && audioLines.containsKey(bestAudioGroup)) {
                chosenAudioLine = audioLines.get(bestAudioGroup);
            } else if (!audioLines.isEmpty()) {
                chosenAudioLine = audioLines.values().iterator().next();
            }

            String audioUpstreamUri = null;
            if (chosenAudioLine != null) {
                audioUpstreamUri = extractAttr(chosenAudioLine, "URI");
                if (!audioUpstreamUri.isEmpty()) {
                    chosenAudioLine = chosenAudioLine.replace("URI=\"" + audioUpstreamUri + "\"", "URI=\"__NUVIO_AUDIO_URI__\"");
                } else {
                    audioUpstreamUri = null;
                }
            }

            StringBuilder sb = new StringBuilder();
            sb.append("#EXTM3U\n");
            sb.append("#EXT-X-INDEPENDENT-SEGMENTS\n");
            if (chosenAudioLine != null) {
                sb.append(chosenAudioLine).append("\n");
            }
            sb.append(cleanStreamInf).append("\n");
            sb.append("__NUVIO_VIDEO_URI__\n");

            return LocalHlsProxy.registerHlsStream(sb.toString(), bestVariantUri, audioUpstreamUri, userAgent);
        } catch (Exception e) {
            Log.w(TAG, "HLS proxy build failed: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String extractAttr(String line, String key) {
        String needle = key + "=";
        int start = line.indexOf(needle);
        if (start < 0) return "";
        start += needle.length();
        if (start < line.length() && line.charAt(start) == '"') {
            start++;
            int end = line.indexOf('"', start);
            return end > start ? line.substring(start, end) : "";
        }
        int end = line.indexOf(',', start);
        return end > start ? line.substring(start, end).trim() : line.substring(start).trim();
    }

    private static String readBody(HttpURLConnection conn) throws Exception {
        try (InputStream is = conn.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return -1;
        }
    }
}
