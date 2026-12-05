package com.nuvio.trailersaver;

import android.media.MediaDataSource;
import android.net.Uri;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Chunked MediaDataSource for YouTube MP4 streams.
 *
 * Key stability guarantees:
 * 1. Uses 512 KB - 1 MB chunks (YouTube rejects 4 MB range requests on adaptive tracks with HTTP 403).
 * 2. Permanently pins chunk 0 (MP4 header / moov box) separately so metadata seeks never evict the
 *    active streaming chunk or trigger redundant range requests.
 * 3. Rotates through CDN mirror hosts listed in YouTube's `mn=` query param (and falls back from
 *    `&range=` query param to HTTP `Range: bytes=...` header) before failing on HTTP 403 / timeout.
 */
public class YouTubeMediaDataSource extends MediaDataSource {
    private static final String TAG = "NuvioTrailers";
    private static final int HEADER_CHUNK_SIZE = 512 * 1024;   // 512 KB fast start + moov pin
    private static final int STREAM_CHUNK_SIZE = 1024 * 1024;  // 1 MB (never > 2 MB to avoid 403)

    private final List<String> hostUrls;
    private final String userAgent;
    private final long totalSize;

    private int activeHostIndex = 0;

    // Pinned initial chunk starting at offset 0
    private byte[] headerBytes = null;

    // Sliding active chunk for offsets beyond headerBytes
    private long cachedStart = -1;
    private byte[] cachedBytes = null;

    private volatile boolean closed = false;

    public YouTubeMediaDataSource(String baseUrl, String userAgent, long totalSize) {
        this.hostUrls = buildMirrorUrls(baseUrl);
        this.userAgent = userAgent;
        this.totalSize = totalSize;
    }

    /**
     * Pre-fetches the initial chunk into RAM so playback starts immediately.
     */
    public synchronized boolean prefetchFirstChunk(boolean fastStart) {
        if (closed) return false;
        if (headerBytes != null && headerBytes.length > 0) {
            return true;
        }
        int span = fastStart ? HEADER_CHUNK_SIZE : STREAM_CHUNK_SIZE;
        try {
            byte[] data = fetchChunkWithFallback(0, span);
            if (data != null && data.length > 0) {
                headerBytes = data;
                return true;
            }
            return false;
        } catch (IOException e) {
            Log.w(TAG, "Prefetch chunk 0 failed: " + e.getMessage());
            return false;
        }
    }

    public synchronized boolean prefetchFirstChunk() {
        return prefetchFirstChunk(false);
    }

    @Override
    public synchronized int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
        if (closed) return -1;
        if (position < 0) return -1;
        if (totalSize > 0 && position >= totalSize) return -1;
        if (size == 0) return 0;

        int maxToRead = size;
        if (totalSize > 0 && position + maxToRead > totalSize) {
            maxToRead = (int) (totalSize - position);
        }

        // Serve from pinned header chunk whenever possible
        if (headerBytes != null && position < headerBytes.length) {
            int avail = headerBytes.length - (int) position;
            int copyLen = Math.min(maxToRead, avail);
            System.arraycopy(headerBytes, (int) position, buffer, offset, copyLen);
            return copyLen;
        }

        // Serve from sliding streaming chunk or fetch next chunk
        if (cachedBytes == null || position < cachedStart || position >= cachedStart + cachedBytes.length) {
            byte[] data = fetchChunkWithFallback(position, STREAM_CHUNK_SIZE);
            if (data == null || data.length == 0) {
                if (totalSize > 0 && position >= totalSize) {
                    return -1;
                }
                throw new IOException("Empty chunk at " + position);
            }
            if (position == 0 && headerBytes == null) {
                headerBytes = data;
            } else {
                cachedStart = position;
                cachedBytes = data;
            }
        }

        if (position == 0 && headerBytes != null) {
            int copyLen = Math.min(maxToRead, headerBytes.length);
            System.arraycopy(headerBytes, 0, buffer, offset, copyLen);
            return copyLen;
        }

        if (cachedBytes == null || cachedBytes.length == 0) {
            return -1;
        }
        int rel = (int) (position - cachedStart);
        if (rel < 0 || rel >= cachedBytes.length) {
            return -1;
        }

        int available = cachedBytes.length - rel;
        int copyLen = Math.min(maxToRead, available);
        System.arraycopy(cachedBytes, rel, buffer, offset, copyLen);
        return copyLen;
    }

    private byte[] fetchChunkWithFallback(long start, int chunkBytes) throws IOException {
        if (closed) return null;
        long end = start + chunkBytes - 1;
        if (totalSize > 0 && end >= totalSize) {
            end = totalSize - 1;
        }
        if (end < start) return new byte[0];

        IOException lastError = null;
        int hostCount = hostUrls.size();

        // Try active CDN host first, then mirrors if 403/network failure occurs
        for (int h = 0; h < hostCount && !closed; h++) {
            int idx = (activeHostIndex + h) % hostCount;
            String url = hostUrls.get(idx);
            try {
                byte[] bytes = fetchOnce(url, start, end, false);
                activeHostIndex = idx;
                return bytes;
            } catch (HttpStatusException e) {
                lastError = e;
                // Fallback once with HTTP Range header on the same host
                if (e.status == 403 || e.status == 400) {
                    try {
                        byte[] bytes = fetchOnce(url, start, end, true);
                        activeHostIndex = idx;
                        return bytes;
                    } catch (IOException e2) {
                        lastError = e2;
                    }
                }
            } catch (IOException e) {
                lastError = e;
            }
        }

        if (lastError != null) {
            Log.w(TAG, "Chunk failed across " + hostCount + " host(s) at " + start + ": " + lastError.getMessage());
            throw lastError;
        }
        return null;
    }

    private byte[] fetchOnce(String url, long start, long end, boolean useHttpRangeHeader) throws IOException {
        if (closed) return null;
        String reqUrl = useHttpRangeHeader ? url : (url + "&range=" + start + "-" + end);
        HttpURLConnection conn = null;
        try {
            if (useHttpRangeHeader) {
                conn = Ipv4Http.openConnection(reqUrl, 4500, 9000, userAgent);
                conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == 307
                        || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    if (loc == null || loc.isEmpty()) throw new IOException("Redirect without Location");
                    conn = Ipv4Http.openConnection(loc, 4500, 9000, userAgent);
                    conn.setRequestProperty("Range", "bytes=" + start + "-" + end);
                }
            } else {
                conn = Ipv4Http.openGetWithRedirects(reqUrl, 4500, 9000, userAgent);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new HttpStatusException(code, "HTTP " + code);
            }

            try (InputStream is = conn.getInputStream()) {
                int expected = (int) Math.min(STREAM_CHUNK_SIZE, Math.max(1024, end - start + 1));
                ByteArrayOutputStream bos = new ByteArrayOutputStream(expected);
                byte[] tmp = new byte[16384];
                int n;
                while (!closed && (n = is.read(tmp)) > 0) {
                    bos.write(tmp, 0, n);
                }
                return bos.toByteArray();
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<String> buildMirrorUrls(String baseUrl) {
        if (baseUrl == null || !baseUrl.contains("googlevideo.com")) {
            return Collections.singletonList(baseUrl);
        }
        List<String> list = new ArrayList<>();
        list.add(baseUrl);
        try {
            Uri uri = Uri.parse(baseUrl);
            String host = uri.getHost();
            String mn = uri.getQueryParameter("mn");
            if (host != null && mn != null) {
                String[] servers = mn.split(",");
                for (int i = 0; i < servers.length; i++) {
                    String server = servers[i].trim();
                    if (server.isEmpty()) continue;
                    String altHost = host.replaceFirst("^rr\\d+---", "rr" + (i + 1) + "---")
                            .replaceFirst("sn-[a-z0-9]+-[a-z0-9]+", server);
                    if (!altHost.equals(host)) {
                        list.add(baseUrl.replace(host, altHost));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    @Override
    public long getSize() {
        return totalSize > 0 ? totalSize : -1;
    }

    @Override
    public synchronized void close() {
        closed = true;
        headerBytes = null;
        cachedBytes = null;
    }

    private static final class HttpStatusException extends IOException {
        final int status;

        HttpStatusException(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
