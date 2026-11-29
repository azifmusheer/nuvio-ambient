package com.nuvio.trailersaver;

import android.media.MediaDataSource;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Chunked MediaDataSource for YouTube adaptive MP4 streams.
 * Uses YouTube's native &range= query parameter with a 2 MB sliding RAM cache
 * so Android 9's MediaPlayer starts playback in < 1s without stalling.
 */
public class YouTubeMediaDataSource extends MediaDataSource {
    private static final String TAG = "NuvioTrailers";
    private static final int FAST_START_CHUNK_SIZE = 1024 * 1024; // 1 MB for fast cold-start first video
    private static final int CHUNK_SIZE = 4 * 1024 * 1024; // 4 MB to avoid YouTube chunk-count 403

    private final String baseUrl;
    private final String userAgent;
    private final long totalSize;

    private long cachedStart = -1;
    private byte[] cachedBytes = null;
    private volatile boolean closed = false;

    public YouTubeMediaDataSource(String baseUrl, String userAgent, long totalSize) {
        this.baseUrl = baseUrl;
        this.userAgent = userAgent;
        this.totalSize = totalSize;
    }

    /**
     * Pre-fetches the initial chunk into RAM. Uses 512 KB for instant cold-start playback
     * on the first trailer, or a full 4 MB chunk when pre-buffering the next trailer in background.
     */
    public synchronized boolean prefetchFirstChunk(boolean fastStart) {
        if (closed) return false;
        if (cachedBytes != null && cachedStart == 0 && cachedBytes.length > 0) {
            return true;
        }
        try {
            fetchChunk(0, fastStart ? FAST_START_CHUNK_SIZE : CHUNK_SIZE);
            return cachedBytes != null && cachedBytes.length > 0;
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

        if (cachedBytes == null || position < cachedStart || position >= cachedStart + cachedBytes.length) {
            fetchChunk(position, CHUNK_SIZE);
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

    private void fetchChunk(long start, int chunkBytes) throws IOException {
        if (closed) return;
        long end = start + chunkBytes - 1;
        if (totalSize > 0 && end >= totalSize) {
            end = totalSize - 1;
        }
        String rangeUrl = baseUrl + "&range=" + start + "-" + end;
        HttpURLConnection conn = null;
        try {
            conn = Ipv4Http.openGetWithRedirects(rangeUrl, 4000, 8000, userAgent);

            int code = conn.getResponseCode();
            if (code == 403 && start > 0) {
                // Clean EOF if YouTube expires/throttles mid-clip instead of hard MediaPlayer error
                Log.w(TAG, "Chunk HTTP 403 at " + start + " (ending clip cleanly)");
                cachedStart = start;
                cachedBytes = new byte[0];
                return;
            }
            if (code < 200 || code >= 300) {
                Log.w(TAG, "Chunk HTTP " + code + " at " + start);
                throw new IOException("HTTP " + code);
            }

            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream((int) Math.min(chunkBytes, end - start + 1));
                byte[] tmp = new byte[16384];
                int n;
                while (!closed && (n = is.read(tmp)) > 0) {
                    bos.write(tmp, 0, n);
                }
                cachedStart = start;
                cachedBytes = bos.toByteArray();
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Override
    public long getSize() {
        return totalSize > 0 ? totalSize : -1;
    }

    @Override
    public void close() {
        closed = true;
        cachedBytes = null;
    }
}
