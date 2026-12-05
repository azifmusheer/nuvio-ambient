package com.nuvio.trailersaver;

import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * High-speed loopback HTTP HLS proxy on 127.0.0.1.
 * Rewrites master & media playlists so all audio + video segments flow through an
 * 18 MB RAM LRU cache with proactive background lookahead prefetching.
 * Using a single MediaPlayer on proxied HLS guarantees hardware-locked A/V sync
 * with zero dual-player drift and eliminates Wi-Fi jitter when Sound is ON.
 */
public class LocalHlsProxy {
    private static final String TAG = "NuvioTrailers";
    private static final int MAX_PLAYLIST_ENTRIES = 48;
    private static final int MAX_SEGMENT_ENTRIES = 160;
    private static final long MAX_CACHE_BYTES = 18L * 1024L * 1024L;
    private static final Pattern MAP_URI_PATTERN = Pattern.compile("URI=\"([^\"]+)\"");

    private static ServerSocket serverSocket;
    private static int boundPort = -1;
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

    private static final ExecutorService CLIENT_POOL = Executors.newCachedThreadPool();
    private static final ExecutorService WARMUP_POOL = Executors.newCachedThreadPool();
    private static final ExecutorService SEGMENT_POOL = Executors.newCachedThreadPool();

    private static final class PlaylistEntry {
        final String content;
        final boolean isMaster;
        final List<String> childPaths;
        final List<String> initialSegPaths;

        PlaylistEntry(String content, boolean isMaster, List<String> childPaths, List<String> initialSegPaths) {
            this.content = content;
            this.isMaster = isMaster;
            this.childPaths = childPaths;
            this.initialSegPaths = initialSegPaths;
        }
    }

    private static final class SegmentSpec {
        final String upstreamUrl;
        final String userAgent;
        final String nextSegPath1;
        final String nextSegPath2;

        SegmentSpec(String upstreamUrl, String userAgent, String nextSegPath1, String nextSegPath2) {
            this.upstreamUrl = upstreamUrl;
            this.userAgent = userAgent;
            this.nextSegPath1 = nextSegPath1;
            this.nextSegPath2 = nextSegPath2;
        }
    }

    private static final Map<String, PlaylistEntry> PLAYLISTS = new LinkedHashMap<String, PlaylistEntry>(MAX_PLAYLIST_ENTRIES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PlaylistEntry> eldest) {
            return size() > MAX_PLAYLIST_ENTRIES;
        }
    };

    private static final Map<String, SegmentSpec> SEGMENT_SPECS = new LinkedHashMap<String, SegmentSpec>(MAX_SEGMENT_ENTRIES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SegmentSpec> eldest) {
            return size() > MAX_SEGMENT_ENTRIES;
        }
    };

    private static final LinkedHashMap<String, byte[]> SEGMENT_BYTES = new LinkedHashMap<String, byte[]>(64, 0.75f, true);
    private static long totalCachedBytes = 0L;
    private static final ConcurrentHashMap<String, Future<byte[]>> IN_FLIGHT = new ConcurrentHashMap<>();

    public static synchronized String registerHlsStream(
            String masterTemplateWithTokens,
            String videoVariantUpstreamUrl,
            String audioVariantUpstreamUrl,
            String userAgent) {
        if (masterTemplateWithTokens == null || masterTemplateWithTokens.isEmpty()) return null;
        try {
            ensureStarted();
            String base = "http://127.0.0.1:" + boundPort;
            List<String> childPaths = new ArrayList<>();

            String rewrittenMaster = masterTemplateWithTokens;
            if (videoVariantUpstreamUrl != null && !videoVariantUpstreamUrl.isEmpty()) {
                String vPath = "/pl_" + NEXT_ID.getAndIncrement() + ".m3u8";
                childPaths.add(vPath);
                registerLazyChildPlaylist(vPath, videoVariantUpstreamUrl, userAgent, 2);
                rewrittenMaster = rewrittenMaster.replace("__NUVIO_VIDEO_URI__", base + vPath);
            }
            if (audioVariantUpstreamUrl != null && !audioVariantUpstreamUrl.isEmpty()) {
                String aPath = "/pl_" + NEXT_ID.getAndIncrement() + ".m3u8";
                childPaths.add(aPath);
                registerLazyChildPlaylist(aPath, audioVariantUpstreamUrl, userAgent, 3);
                rewrittenMaster = rewrittenMaster.replace("__NUVIO_AUDIO_URI__", base + aPath);
            }

            String masterPath = "/hls_" + NEXT_ID.getAndIncrement() + ".m3u8";
            synchronized (PLAYLISTS) {
                PLAYLISTS.put(masterPath, new PlaylistEntry(rewrittenMaster, true, childPaths, null));
            }
            return base + masterPath;
        } catch (Exception e) {
            Log.w(TAG, "LocalHlsProxy failed to register stream: " + e.getMessage());
            return null;
        }
    }

    private static final ConcurrentHashMap<String, ChildSpec> LAZY_CHILDREN = new ConcurrentHashMap<>();

    private static final class ChildSpec {
        final String upstreamUrl;
        final String userAgent;
        final int initialSegsToPrefetch;

        ChildSpec(String upstreamUrl, String userAgent, int initialSegsToPrefetch) {
            this.upstreamUrl = upstreamUrl;
            this.userAgent = userAgent;
            this.initialSegsToPrefetch = initialSegsToPrefetch;
        }
    }

    private static void registerLazyChildPlaylist(String path, String upstreamUrl, String userAgent, int prefetchCount) {
        LAZY_CHILDREN.put(path, new ChildSpec(upstreamUrl, userAgent, prefetchCount));
        if (LAZY_CHILDREN.size() > 64) {
            Iterator<String> it = LAZY_CHILDREN.keySet().iterator();
            if (it.hasNext()) LAZY_CHILDREN.remove(it.next());
        }
    }

    /**
     * Non-blocking warm-up: immediately schedules child playlist resolution & opening
     * segment download in background threads while MediaPlayer starts preparing.
     */
    public static void warmUpAsync(final String masterProxyUrl) {
        if (masterProxyUrl == null || masterProxyUrl.isEmpty()) return;
        WARMUP_POOL.execute(() -> prefetchOpeningSegments(masterProxyUrl, 1800L));
    }

    /**
     * Resolves child playlists in parallel and warms the opening init + first media
     * segments up to maxWaitMs, then continues lookahead asynchronously.
     */
    public static void prefetchOpeningSegments(String masterProxyUrl) {
        prefetchOpeningSegments(masterProxyUrl, 2200L);
    }

    public static void prefetchOpeningSegments(String masterProxyUrl, long maxWaitMs) {
        if (masterProxyUrl == null || masterProxyUrl.isEmpty()) return;
        try {
            String masterPath = extractPath(masterProxyUrl);
            PlaylistEntry master;
            synchronized (PLAYLISTS) {
                master = PLAYLISTS.get(masterPath);
            }
            if (master == null || master.childPaths == null) return;

            List<Future<?>> futures = new ArrayList<>();
            for (final String childPath : master.childPaths) {
                futures.add(WARMUP_POOL.submit(() -> {
                    PlaylistEntry child = resolveChildPlaylist(childPath);
                    if (child != null && child.initialSegPaths != null && !child.initialSegPaths.isEmpty()) {
                        // Fetch opening segment blocking cleanly, schedule remaining opening segments async
                        getOrFetchSegmentBytes(child.initialSegPaths.get(0), false);
                        for (int i = 1; i < child.initialSegPaths.size(); i++) {
                            scheduleLookahead(child.initialSegPaths.get(i));
                        }
                    }
                    return null;
                }));
            }
            long deadline = System.currentTimeMillis() + maxWaitMs;
            for (Future<?> f : futures) {
                long rem = Math.max(100L, deadline - System.currentTimeMillis());
                try {
                    f.get(rem, java.util.concurrent.TimeUnit.MILLISECONDS);
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static PlaylistEntry resolveChildPlaylist(String childPath) {
        synchronized (PLAYLISTS) {
            PlaylistEntry existing = PLAYLISTS.get(childPath);
            if (existing != null) return existing;
        }
        ChildSpec spec = LAZY_CHILDREN.get(childPath);
        if (spec == null) return null;

        byte[] rawBytes = downloadUpstreamBytes(spec.upstreamUrl, spec.userAgent, 4000, 6000);
        if (rawBytes == null || rawBytes.length == 0) return null;

        String rawText = new String(rawBytes, StandardCharsets.UTF_8);
        String base = "http://127.0.0.1:" + boundPort;
        String[] lines = rawText.split("\\r?\\n");

        // Pass 1: assign segment paths for all segments & init map
        List<String> upstreamUrls = new ArrayList<>();
        List<String> segPaths = new ArrayList<>();
        List<String> outLines = new ArrayList<>(lines.length);

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;

            if (trimmed.startsWith("#EXT-X-MAP:")) {
                Matcher m = MAP_URI_PATTERN.matcher(trimmed);
                if (m.find()) {
                    String abs = resolveUrl(spec.upstreamUrl, m.group(1));
                    String sPath = "/seg_" + NEXT_ID.getAndIncrement();
                    upstreamUrls.add(abs);
                    segPaths.add(sPath);
                    outLines.add(m.replaceFirst("URI=\"" + base + sPath + "\""));
                    continue;
                }
            }

            if (trimmed.startsWith("#")) {
                outLines.add(trimmed);
            } else {
                String abs = resolveUrl(spec.upstreamUrl, trimmed);
                String sPath = "/seg_" + NEXT_ID.getAndIncrement();
                upstreamUrls.add(abs);
                segPaths.add(sPath);
                outLines.add(base + sPath);
            }
        }

        synchronized (SEGMENT_SPECS) {
            for (int i = 0; i < segPaths.size(); i++) {
                String next1 = (i + 1 < segPaths.size()) ? segPaths.get(i + 1) : null;
                String next2 = (i + 2 < segPaths.size()) ? segPaths.get(i + 2) : null;
                SEGMENT_SPECS.put(segPaths.get(i), new SegmentSpec(upstreamUrls.get(i), spec.userAgent, next1, next2));
            }
        }

        StringBuilder rewritten = new StringBuilder();
        for (String l : outLines) {
            rewritten.append(l).append('\n');
        }
        List<String> initSegs = new ArrayList<>();
        int count = Math.min(spec.initialSegsToPrefetch, segPaths.size());
        for (int i = 0; i < count; i++) {
            initSegs.add(segPaths.get(i));
        }

        PlaylistEntry entry = new PlaylistEntry(rewritten.toString(), false, null, initSegs);
        synchronized (PLAYLISTS) {
            PlaylistEntry doubleCheck = PLAYLISTS.get(childPath);
            if (doubleCheck != null) return doubleCheck;
            PLAYLISTS.put(childPath, entry);
        }
        return entry;
    }

    private static byte[] getOrFetchSegmentBytes(final String segPath, boolean triggerLookahead) {
        if (segPath == null || segPath.isEmpty()) return null;

        SegmentSpec spec;
        synchronized (SEGMENT_SPECS) {
            spec = SEGMENT_SPECS.get(segPath);
        }

        if (triggerLookahead && spec != null) {
            scheduleLookahead(spec.nextSegPath1);
            scheduleLookahead(spec.nextSegPath2);
        }

        synchronized (SEGMENT_BYTES) {
            byte[] hit = SEGMENT_BYTES.get(segPath);
            if (hit != null) return hit;
        }

        if (spec == null) return null;

        Future<byte[]> fut = IN_FLIGHT.get(segPath);
        if (fut == null) {
            Future<byte[]> newFut = SEGMENT_POOL.submit(() -> {
                byte[] data = downloadUpstreamBytes(spec.upstreamUrl, spec.userAgent, 4000, 6000);
                if (data != null && data.length > 0) {
                    putSegmentCache(segPath, data);
                }
                return data;
            });
            Future<byte[]> prev = IN_FLIGHT.putIfAbsent(segPath, newFut);
            fut = prev != null ? prev : newFut;
        }

        try {
            return fut.get(6500L, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            return null;
        } finally {
            IN_FLIGHT.remove(segPath);
        }
    }

    private static void scheduleLookahead(final String segPath) {
        if (segPath == null || segPath.isEmpty()) return;
        synchronized (SEGMENT_BYTES) {
            if (SEGMENT_BYTES.containsKey(segPath)) return;
        }
        if (IN_FLIGHT.containsKey(segPath)) return;
        SEGMENT_POOL.execute(() -> getOrFetchSegmentBytes(segPath, false));
    }

    private static void putSegmentCache(String key, byte[] data) {
        if (data == null || data.length > MAX_CACHE_BYTES / 2) return;
        synchronized (SEGMENT_BYTES) {
            byte[] old = SEGMENT_BYTES.remove(key);
            if (old != null) totalCachedBytes -= old.length;
            SEGMENT_BYTES.put(key, data);
            totalCachedBytes += data.length;

            Iterator<Map.Entry<String, byte[]>> it = SEGMENT_BYTES.entrySet().iterator();
            while (totalCachedBytes > MAX_CACHE_BYTES && it.hasNext()) {
                Map.Entry<String, byte[]> eldest = it.next();
                totalCachedBytes -= eldest.getValue().length;
                it.remove();
            }
        }
    }

    private static byte[] downloadUpstreamBytes(String urlStr, String ua, int connTimeoutMs, int readTimeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = Ipv4Http.openGetWithRedirects(urlStr, connTimeoutMs, readTimeoutMs, ua);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = is.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String resolveUrl(String baseUrl, String ref) {
        if (ref.startsWith("http://") || ref.startsWith("https://")) return ref;
        try {
            return new URL(new URL(baseUrl), ref).toString();
        } catch (Exception e) {
            return ref;
        }
    }

    private static String extractPath(String url) {
        int idx = url.indexOf('/', url.indexOf("://") + 3);
        if (idx < 0) return "/";
        int q = url.indexOf('?', idx);
        return q > idx ? url.substring(idx, q) : url.substring(idx);
    }

    private static void ensureStarted() throws IOException {
        if (serverSocket != null && !serverSocket.isClosed() && boundPort > 0) {
            return;
        }
        serverSocket = new ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"));
        boundPort = serverSocket.getLocalPort();
        Thread acceptThread = new Thread(() -> {
            while (serverSocket != null && !serverSocket.isClosed()) {
                try {
                    final Socket client = serverSocket.accept();
                    CLIENT_POOL.execute(() -> handleClient(client));
                } catch (IOException ignored) {
                    break;
                }
            }
        }, "HlsProxyAccept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        Log.i(TAG, "LocalHlsProxy listening on 127.0.0.1:" + boundPort);
    }

    private static void handleClient(Socket client) {
        try (Socket s = client;
             BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
             OutputStream out = s.getOutputStream()) {
            s.setSoTimeout(8000);
            String requestLine = reader.readLine();
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            String path = parts.length >= 2 ? parts[1] : "/";
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);

            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                // Consume request headers
            }

            if (path.startsWith("/seg_")) {
                byte[] data = getOrFetchSegmentBytes(path, true);
                if (data == null) {
                    writeNotFound(out);
                    return;
                }
                String contentType = "video/mp2t";
                if (data.length > 8 && data[4] == 'f' && data[5] == 't' && data[6] == 'y' && data[7] == 'p') {
                    contentType = "video/mp4";
                }
                writeResponse(out, contentType, data);
                return;
            }

            PlaylistEntry entry;
            synchronized (PLAYLISTS) {
                entry = PLAYLISTS.get(path);
            }
            if (entry == null && path.startsWith("/pl_")) {
                entry = resolveChildPlaylist(path);
            }
            if (entry == null || entry.content == null) {
                writeNotFound(out);
                return;
            }
            writeResponse(out, "application/vnd.apple.mpegurl", entry.content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private static void writeResponse(OutputStream out, String contentType, byte[] bytes) throws IOException {
        String headers = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static void writeNotFound(OutputStream out) throws IOException {
        out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }
}
