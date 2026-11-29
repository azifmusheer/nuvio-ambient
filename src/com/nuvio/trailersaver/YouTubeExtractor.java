package com.nuvio.trailersaver;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class YouTubeExtractor {
    private static final String TAG = "NuvioTrailers";
    private static final String PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
    public static final String IOS_UA = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";

    public static class StreamResult {
        public final String videoUrl;
        public final long videoSize;
        public final String audioUrl;
        public final long audioSize;
        public final String userAgent;
        public final int width;
        public final int height;

        public StreamResult(
                String videoUrl,
                long videoSize,
                String audioUrl,
                long audioSize,
                String userAgent,
                int width,
                int height) {
            this.videoUrl = videoUrl;
            this.videoSize = videoSize;
            this.audioUrl = audioUrl;
            this.audioSize = audioSize;
            this.userAgent = userAgent;
            this.width = width;
            this.height = height;
        }
    }

    public static StreamResult extract(String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        try {
            JSONObject client = new JSONObject();
            client.put("clientName", "IOS");
            client.put("clientVersion", "20.10.4");
            client.put("deviceMake", "Apple");
            client.put("deviceModel", "iPhone16,2");
            client.put("osName", "iPhone");
            client.put("osVersion", "18.3.2.22D82");

            JSONObject context = new JSONObject();
            context.put("client", client);

            JSONObject payload = new JSONObject();
            payload.put("videoId", videoId);
            payload.put("context", context);
            payload.put("contentCheckOk", true);
            payload.put("racyCheckOk", true);

            HttpURLConnection conn = Ipv4Http.openConnection(PLAYER_URL, 4000, 6000, IOS_UA);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");

            byte[] out = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(out);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "InnerTube HTTP " + code + " for " + videoId);
                return null;
            }

            String respBody;
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
                respBody = new String(bos.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                conn.disconnect();
            }

            JSONObject root = new JSONObject(respBody);
            JSONObject ps = root.optJSONObject("playabilityStatus");
            if (ps == null || !"OK".equalsIgnoreCase(ps.optString("status"))) {
                Log.w(TAG, "Not playable: " + videoId + " -> " + (ps != null ? ps.optString("status") : "null"));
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
            int bestAudioBitrate = 0;

            JSONArray adaptive = sd.optJSONArray("adaptiveFormats");
            if (adaptive != null) {
                for (int i = 0; i < adaptive.length(); i++) {
                    JSONObject f = adaptive.optJSONObject(i);
                    if (f == null) continue;
                    String url = f.optString("url", "");
                    if (url.isEmpty()) continue;
                    String mime = f.optString("mimeType", "");

                    // Prefer hardware-decoded 720p H.264 (avc1) for smooth, low-load playback on Mi Box 4,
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
                                isBetter = true; // prefer 720p over 1080p for stability & fewer chunks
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
                        int br = f.optInt("bitrate", 0);
                        if (br > bestAudioBitrate) {
                            bestAudioBitrate = br;
                            bestAudioUrl = url;
                            bestAudioSize = parseLong(f.optString("contentLength", "-1"));
                        }
                    }
                }
            }

            // Fallback to muxed formats if adaptive H.264 wasn't found
            if (bestVideoUrl == null) {
                JSONArray formats = sd.optJSONArray("formats");
                if (formats != null) {
                    for (int i = 0; i < formats.length(); i++) {
                        JSONObject f = formats.optJSONObject(i);
                        if (f == null) continue;
                        String url = f.optString("url", "");
                        if (url.isEmpty()) continue;
                        int h = f.optInt("height", 0);
                        int w = f.optInt("width", 0);
                        if (h >= bestHeight) {
                            bestHeight = h;
                            bestWidth = w;
                            bestVideoUrl = url;
                            bestVideoSize = parseLong(f.optString("contentLength", "-1"));
                            bestAudioUrl = null; // already muxed
                            bestAudioSize = -1;
                        }
                    }
                }
            }

            if (bestVideoUrl == null) return null;
            Log.i(TAG, "Resolved " + videoId + " -> " + bestWidth + "x" + bestHeight + " (" + bestVideoSize + " bytes)");
            return new StreamResult(bestVideoUrl, bestVideoSize, bestAudioUrl, bestAudioSize, IOS_UA, bestWidth, bestHeight);
        } catch (Exception e) {
            Log.w(TAG, "Extract failed for " + videoId + ": " + e.getMessage());
            return null;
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
