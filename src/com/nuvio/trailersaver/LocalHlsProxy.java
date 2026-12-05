package com.nuvio.trailersaver;

import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Minimal loopback HTTP server on 127.0.0.1 serving a pinned hardware-friendly
 * 720p30 H.264 + primary stereo AAC master playlist to Android's native MediaPlayer.
 * Media playlists & segments point directly to upstream CDN URLs so Amlogic NuPlayer's
 * C++ HTTP stack keeps persistent HTTP/1.1 Keep-Alive TLS connections without Java overhead.
 */
public class LocalHlsProxy {
    private static final String TAG = "NuvioTrailers";
    private static final int MAX_ENTRIES = 24;

    private static ServerSocket serverSocket;
    private static int boundPort = -1;
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1);
    private static final ExecutorService CLIENT_POOL = Executors.newCachedThreadPool();
    private static final Map<String, String> PLAYLISTS = new LinkedHashMap<String, String>(MAX_ENTRIES, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    public static synchronized String registerMasterPlaylist(String m3u8Body) {
        if (m3u8Body == null || m3u8Body.isEmpty()) return null;
        try {
            ensureStarted();
            String path = "/hls_" + NEXT_ID.getAndIncrement() + ".m3u8";
            synchronized (PLAYLISTS) {
                PLAYLISTS.put(path, m3u8Body);
            }
            return "http://127.0.0.1:" + boundPort + path;
        } catch (Exception e) {
            Log.w(TAG, "LocalHlsProxy failed to start: " + e.getMessage());
            return null;
        }
    }

    private static void ensureStarted() throws IOException {
        if (serverSocket != null && !serverSocket.isClosed() && boundPort > 0) {
            return;
        }
        serverSocket = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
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
            s.setSoTimeout(3000);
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

            String body;
            synchronized (PLAYLISTS) {
                body = PLAYLISTS.get(path);
            }
            if (body == null) {
                byte[] err = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII);
                out.write(err);
                out.flush();
                return;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            String headers = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: application/vnd.apple.mpegurl\r\n"
                    + "Content-Length: " + bytes.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            out.write(bytes);
            out.flush();
        } catch (Exception ignored) {
        }
    }
}
