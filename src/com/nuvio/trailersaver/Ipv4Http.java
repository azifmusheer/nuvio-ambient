package com.nuvio.trailersaver;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.URL;
import java.nio.channels.SocketChannel;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * IPv4-first HTTP/HTTPS connection helper for Android 9 TV boxes.
 * Avoids multi-second IPv6 blackhole stalls when the LAN/ISP advertises broken IPv6
 * routes, while preserving full TLS SNI (even on Cloudflare hosts) and strict hostname verification.
 */
public class Ipv4Http {
    private static final long DNS_CACHE_TTL_MS = 5L * 60L * 1000L;

    private static final class DnsEntry {
        final String ip;
        final long expiresAt;

        DnsEntry(String ip, long expiresAt) {
            this.ip = ip;
            this.expiresAt = expiresAt;
        }
    }

    private static final ConcurrentHashMap<String, DnsEntry> DNS_CACHE = new ConcurrentHashMap<>();

    static {
        try {
            System.setProperty("java.net.preferIPv4Stack", "true");
            System.setProperty("java.net.preferIPv6Addresses", "false");
        } catch (Exception ignored) {
        }
    }

    public static String resolveIpv4(String host) {
        if (host == null || host.isEmpty()) return null;
        if (isIpv4Literal(host)) return host;

        long now = System.currentTimeMillis();
        DnsEntry cached = DNS_CACHE.get(host);
        if (cached != null && now < cached.expiresAt) {
            return cached.ip;
        }

        try {
            InetAddress[] all = InetAddress.getAllByName(host);
            for (InetAddress addr : all) {
                if (addr instanceof Inet4Address) {
                    String ip = addr.getHostAddress();
                    if (ip != null && !ip.isEmpty()) {
                        DNS_CACHE.put(host, new DnsEntry(ip, now + DNS_CACHE_TTL_MS));
                        return ip;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static HttpURLConnection openConnection(
            String urlStr,
            int connectTimeoutMs,
            int readTimeoutMs,
            String userAgent) throws IOException {
        URL orig = new URL(urlStr);
        final String origHost = orig.getHost();
        final int port = orig.getPort();
        String ipv4 = resolveIpv4(origHost);

        URL targetUrl = (ipv4 != null && !ipv4.equals(origHost))
                ? new URL(orig.getProtocol(), ipv4, port, orig.getFile())
                : orig;

        HttpURLConnection conn = (HttpURLConnection) targetUrl.openConnection();
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setInstanceFollowRedirects(false);

        if (ipv4 != null && !ipv4.equals(origHost)) {
            String hostHeader = (port != -1 && port != orig.getDefaultPort())
                    ? (origHost + ":" + port)
                    : origHost;
            conn.setRequestProperty("Host", hostHeader);

            if (conn instanceof HttpsURLConnection) {
                HttpsURLConnection https = (HttpsURLConnection) conn;
                https.setSSLSocketFactory(new SniSSLSocketFactory(origHost));
                https.setHostnameVerifier(new HostnameVerifier() {
                    @Override
                    public boolean verify(String hostname, SSLSession session) {
                        return HttpsURLConnection.getDefaultHostnameVerifier().verify(origHost, session);
                    }
                });
            }
        }

        if (userAgent != null && !userAgent.isEmpty()) {
            conn.setRequestProperty("User-Agent", userAgent);
        }
        return conn;
    }

    public static HttpURLConnection openGetWithRedirects(
            String urlStr,
            int connectTimeoutMs,
            int readTimeoutMs,
            String userAgent) throws IOException {
        String current = urlStr;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = openConnection(current, connectTimeoutMs, readTimeoutMs, userAgent);
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new IOException("Redirect without Location header");
                }
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private static boolean isIpv4Literal(String host) {
        int dots = 0;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c == '.') dots++;
            else if (c < '0' || c > '9') return false;
        }
        return dots == 3;
    }

    private static void applySni(SSLSocket sock, String sniHost) {
        try {
            SSLParameters params = sock.getSSLParameters();
            params.setServerNames(Collections.singletonList(new SNIHostName(sniHost)));
            sock.setSSLParameters(params);
        } catch (Exception ignored) {
        }
        try {
            Method m = sock.getClass().getMethod("setHostname", String.class);
            m.invoke(sock, sniHost);
        } catch (Exception ignored) {
        }
    }

    private static final class SniSSLSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate = HttpsURLConnection.getDefaultSSLSocketFactory();
        private final String sniHost;

        SniSSLSocketFactory(String sniHost) {
            this.sniHost = sniHost;
        }

        private Socket wrap(Socket sock) {
            if (sock instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) sock;
                applySni(ssl, sniHost);
                return new SniSSLSocket(ssl, sniHost);
            }
            return sock;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return wrap(delegate.createSocket(s, sniHost, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return wrap(delegate.createSocket(sniHost, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return wrap(delegate.createSocket(sniHost, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return wrap(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return wrap(delegate.createSocket(address, port, localAddress, localPort));
        }
    }

    /**
     * Ensures TLS SNI stays set to the real domain name right before startHandshake(),
     * preventing Android's internal OkHttp from overwriting SNI with the IPv4 literal.
     */
    private static final class SniSSLSocket extends SSLSocket {
        private final SSLSocket d;
        private final String sniHost;

        SniSSLSocket(SSLSocket delegate, String sniHost) {
            this.d = delegate;
            this.sniHost = sniHost;
        }

        @Override
        public void startHandshake() throws IOException {
            applySni(d, sniHost);
            d.startHandshake();
        }

        @Override
        public void setSSLParameters(SSLParameters params) {
            try {
                params.setServerNames(Collections.singletonList(new SNIHostName(sniHost)));
            } catch (Exception ignored) {
            }
            d.setSSLParameters(params);
        }

        @Override public SSLParameters getSSLParameters() { return d.getSSLParameters(); }
        @Override public String[] getSupportedCipherSuites() { return d.getSupportedCipherSuites(); }
        @Override public String[] getEnabledCipherSuites() { return d.getEnabledCipherSuites(); }
        @Override public void setEnabledCipherSuites(String[] suites) { d.setEnabledCipherSuites(suites); }
        @Override public String[] getSupportedProtocols() { return d.getSupportedProtocols(); }
        @Override public String[] getEnabledProtocols() { return d.getEnabledProtocols(); }
        @Override public void setEnabledProtocols(String[] protocols) { d.setEnabledProtocols(protocols); }
        @Override public SSLSession getSession() { return d.getSession(); }
        @Override public SSLSession getHandshakeSession() { return d.getHandshakeSession(); }
        @Override public void addHandshakeCompletedListener(HandshakeCompletedListener l) { d.addHandshakeCompletedListener(l); }
        @Override public void removeHandshakeCompletedListener(HandshakeCompletedListener l) { d.removeHandshakeCompletedListener(l); }
        @Override public void setUseClientMode(boolean mode) { d.setUseClientMode(mode); }
        @Override public boolean getUseClientMode() { return d.getUseClientMode(); }
        @Override public void setNeedClientAuth(boolean need) { d.setNeedClientAuth(need); }
        @Override public boolean getNeedClientAuth() { return d.getNeedClientAuth(); }
        @Override public void setWantClientAuth(boolean want) { d.setWantClientAuth(want); }
        @Override public boolean getWantClientAuth() { return d.getWantClientAuth(); }
        @Override public void setEnableSessionCreation(boolean flag) { d.setEnableSessionCreation(flag); }
        @Override public boolean getEnableSessionCreation() { return d.getEnableSessionCreation(); }

        @Override public void connect(SocketAddress ep) throws IOException { d.connect(ep); }
        @Override public void connect(SocketAddress ep, int timeout) throws IOException { d.connect(ep, timeout); }
        @Override public void bind(SocketAddress bindpoint) throws IOException { d.bind(bindpoint); }
        @Override public InetAddress getInetAddress() { return d.getInetAddress(); }
        @Override public InetAddress getLocalAddress() { return d.getLocalAddress(); }
        @Override public int getPort() { return d.getPort(); }
        @Override public int getLocalPort() { return d.getLocalPort(); }
        @Override public SocketAddress getRemoteSocketAddress() { return d.getRemoteSocketAddress(); }
        @Override public SocketAddress getLocalSocketAddress() { return d.getLocalSocketAddress(); }
        @Override public SocketChannel getChannel() { return d.getChannel(); }
        @Override public InputStream getInputStream() throws IOException { return d.getInputStream(); }
        @Override public OutputStream getOutputStream() throws IOException { return d.getOutputStream(); }
        @Override public void setTcpNoDelay(boolean on) throws SocketException { d.setTcpNoDelay(on); }
        @Override public boolean getTcpNoDelay() throws SocketException { return d.getTcpNoDelay(); }
        @Override public void setSoLinger(boolean on, int linger) throws SocketException { d.setSoLinger(on, linger); }
        @Override public int getSoLinger() throws SocketException { return d.getSoLinger(); }
        @Override public void sendUrgentData(int data) throws IOException { d.sendUrgentData(data); }
        @Override public void setOOBInline(boolean on) throws SocketException { d.setOOBInline(on); }
        @Override public boolean getOOBInline() throws SocketException { return d.getOOBInline(); }
        @Override public synchronized void setSoTimeout(int timeout) throws SocketException { d.setSoTimeout(timeout); }
        @Override public synchronized int getSoTimeout() throws SocketException { return d.getSoTimeout(); }
        @Override public synchronized void setSendBufferSize(int size) throws SocketException { d.setSendBufferSize(size); }
        @Override public synchronized int getSendBufferSize() throws SocketException { return d.getSendBufferSize(); }
        @Override public synchronized void setReceiveBufferSize(int size) throws SocketException { d.setReceiveBufferSize(size); }
        @Override public synchronized int getReceiveBufferSize() throws SocketException { return d.getReceiveBufferSize(); }
        @Override public void setKeepAlive(boolean on) throws SocketException { d.setKeepAlive(on); }
        @Override public boolean getKeepAlive() throws SocketException { return d.getKeepAlive(); }
        @Override public void setTrafficClass(int tc) throws SocketException { d.setTrafficClass(tc); }
        @Override public int getTrafficClass() throws SocketException { return d.getTrafficClass(); }
        @Override public void setReuseAddress(boolean on) throws SocketException { d.setReuseAddress(on); }
        @Override public boolean getReuseAddress() throws SocketException { return d.getReuseAddress(); }
        @Override public synchronized void close() throws IOException { d.close(); }
        @Override public void shutdownInput() throws IOException { d.shutdownInput(); }
        @Override public void shutdownOutput() throws IOException { d.shutdownOutput(); }
        @Override public boolean isConnected() { return d.isConnected(); }
        @Override public boolean isBound() { return d.isBound(); }
        @Override public boolean isClosed() { return d.isClosed(); }
        @Override public boolean isInputShutdown() { return d.isInputShutdown(); }
        @Override public boolean isOutputShutdown() { return d.isOutputShutdown(); }
        @Override public void setPerformancePreferences(int c, int l, int b) { d.setPerformancePreferences(c, l, b); }
    }
}
