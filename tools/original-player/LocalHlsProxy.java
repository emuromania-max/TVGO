package com.tvrongo.app.ui;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Proxy HTTP local (127.0.0.1) pentru fluxuri live care:
 *  - au nevoie de eliminarea #EXT-X-ENDLIST (ex. rundle.tv/proxy5.php *-got.htm),
 *    altfel ExoPlayer opreste redarea dupa 3 segmente crezand ca e VOD;
 *  - schimba hostul la redirect sau segmente si ar pierde antetele Origin/Referer.
 */
public final class LocalHlsProxy {
    private static final LocalHlsProxy INSTANCE = new LocalHlsProxy();
    private static final Pattern URI_ATTR = Pattern.compile("URI=\"([^\"]+)\"");
    private static final String DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private ServerSocket server;
    private volatile int port = -1;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "tvgov1pp-hls-proxy");
        t.setDaemon(true);
        return t;
    });

    private LocalHlsProxy() { }

    public static LocalHlsProxy get() {
        return INSTANCE;
    }

    public synchronized int start() {
        if (port > 0 && server != null && !server.isClosed()) return port;
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress("127.0.0.1", 0));
            server = ss;
            port = ss.getLocalPort();
            pool.execute(() -> acceptLoop(ss));
            return port;
        } catch (IOException e) {
            port = -1;
            return -1;
        }
    }

    public static boolean needsProxy(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        return lower.contains("rundle.tv/proxy5.php") || lower.contains("-got.htm");
    }

    public String wrap(String url, Map<String, String> headers) {
        int p = start();
        if (p <= 0) return url;
        try {
            String encUrl = URLEncoder.encode(url, "UTF-8");
            String encHeaders = URLEncoder.encode(encodeHeaders(headers), "UTF-8");
            return "http://127.0.0.1:" + p + "/live.m3u8?u=" + encUrl + "&h=" + encHeaders;
        } catch (Exception e) {
            return url;
        }
    }

    private void acceptLoop(ServerSocket ss) {
        while (!ss.isClosed()) {
            try {
                final Socket client = ss.accept();
                pool.execute(() -> {
                    try {
                        serve(client);
                    } catch (Exception ignored) {
                    } finally {
                        try { client.close(); } catch (IOException ignored) { }
                    }
                });
            } catch (IOException e) {
                if (ss.isClosed()) break;
            }
        }
    }

    private void serve(Socket client) throws IOException {
        client.setTcpNoDelay(true);
        client.setSoTimeout(15000);
        InputStream in = client.getInputStream();
        OutputStream out = client.getOutputStream();

        String reqLine = readLine(in);
        if (reqLine == null) return;
        String[] parts = reqLine.split(" ");
        if (parts.length < 2) return;
        String method = parts[0].toUpperCase();
        String target = parts[1];

        while (true) {
            String line = readLine(in);
            if (line == null || line.isEmpty()) break;
        }

        int qIdx = target.indexOf('?');
        if (qIdx < 0) {
            respond(out, 400, "text/plain", "missing query".getBytes(StandardCharsets.UTF_8), method);
            return;
        }
        Map<String, String> params = parseQuery(target.substring(qIdx + 1));
        String upstream = params.get("u");
        if (upstream == null || upstream.isEmpty()) {
            respond(out, 400, "text/plain", "missing u".getBytes(StandardCharsets.UTF_8), method);
            return;
        }
        Map<String, String> headers = decodeHeaders(params.get("h"));

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(upstream).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(14000);
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", headers.containsKey("User-Agent") ? headers.get("User-Agent") : DEFAULT_UA);
            for (Map.Entry<String, String> e : headers.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                respond(out, 502, "text/plain", ("HTTP " + code).getBytes(StandardCharsets.UTF_8), method);
                return;
            }
            String finalUrl = conn.getURL() != null ? conn.getURL().toString() : upstream;
            String contentType = conn.getContentType();
            byte[] raw = readBytes(conn.getInputStream());
            boolean isPlaylist = looksLikePlaylist(finalUrl, contentType, raw);
            if (isPlaylist) {
                String text = new String(raw, StandardCharsets.UTF_8);
                byte[] rewritten = rewritePlaylist(text, headers, finalUrl);
                respond(out, 200, "application/vnd.apple.mpegurl", rewritten, method);
            } else {
                respond(out, 200, contentType != null ? contentType : "video/mp2t", raw, method);
            }
        } catch (IOException e) {
            respond(out, 502, "text/plain", "upstream error".getBytes(StandardCharsets.UTF_8), method);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static boolean looksLikePlaylist(String url, String contentType, byte[] raw) {
        if (raw != null && raw.length >= 7) {
            String head = new String(raw, 0, Math.min(raw.length, 64), StandardCharsets.UTF_8).trim();
            if (head.startsWith("#EXTM3U")) return true;
        }
        String clean = url != null ? (url.indexOf('?') >= 0 ? url.substring(0, url.indexOf('?')) : url) : "";
        if (clean.toLowerCase().endsWith(".m3u8")) return true;
        String ct = contentType != null ? contentType.toLowerCase() : "";
        return ct.contains("mpegurl") || ct.contains("m3u");
    }

    byte[] rewritePlaylist(String playlist, Map<String, String> headers, String playlistUrl) {
        String base = "http://127.0.0.1:" + port;
        String encHeaders;
        try {
            encHeaders = URLEncoder.encode(encodeHeaders(headers), "UTF-8");
        } catch (Exception e) {
            encHeaders = "";
        }
        StringBuilder sb = new StringBuilder(playlist.length() + 512);
        String[] lines = playlist.split("\r?\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.equalsIgnoreCase("#EXT-X-ENDLIST")) {
                // Eliminam #EXT-X-ENDLIST pentru ca streamul live sa fie reincarcat continuu.
                continue;
            }
            if (trimmed.toUpperCase().startsWith("#EXT-X-PLAYLIST-TYPE:VOD")) {
                continue;
            }
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                sb.append(rewriteUriAttr(trimmed, base, encHeaders, playlistUrl)).append('\n');
            } else {
                String abs = resolveUrl(trimmed, playlistUrl);
                try {
                    String path = abs.toLowerCase().contains(".m3u8") ? "/sub.m3u8" : "/seg.ts";
                    sb.append(base).append(path)
                      .append("?u=").append(URLEncoder.encode(abs, "UTF-8"))
                      .append("&h=").append(encHeaders).append('\n');
                } catch (Exception e) {
                    sb.append(abs).append('\n');
                }
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String rewriteUriAttr(String line, String base, String encHeaders, String playlistUrl) {
        Matcher m = URI_ATTR.matcher(line);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String val = m.group(1);
            String abs = resolveUrl(val, playlistUrl);
            if (!abs.toLowerCase().startsWith("http://") && !abs.toLowerCase().startsWith("https://")) continue;
            try {
                String proxied = base + "/key?u=" + URLEncoder.encode(abs, "UTF-8") + "&h=" + encHeaders;
                m.appendReplacement(sb, Matcher.quoteReplacement("URI=\"" + proxied + "\""));
            } catch (Exception ignored) { }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String resolveUrl(String candidate, String playlistUrl) {
        try {
            return new URL(new URL(playlistUrl), candidate).toExternalForm();
        } catch (Exception e) {
            return candidate;
        }
    }

    private static String encodeHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            try {
                if (sb.length() > 0) sb.append('&');
                sb.append(URLEncoder.encode(e.getKey(), "UTF-8"))
                  .append('=')
                  .append(URLEncoder.encode(e.getValue(), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return sb.toString();
    }

    private static Map<String, String> decodeHeaders(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            try {
                out.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static Map<String, String> parseQuery(String q) {
        return decodeHeaders(q);
    }

    private static byte[] readBytes(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(16384);
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(128);
        while (true) {
            int b = in.read();
            if (b == -1) return bos.size() == 0 ? null : bos.toString("UTF-8");
            if (b == '\n') {
                byte[] arr = bos.toByteArray();
                int len = (arr.length > 0 && arr[arr.length - 1] == '\r') ? arr.length - 1 : arr.length;
                return new String(arr, 0, len, StandardCharsets.UTF_8);
            }
            bos.write(b);
        }
    }

    private static void respond(OutputStream out, int code, String ct, byte[] body, String method) throws IOException {
        String head = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\n" +
            "Content-Type: " + ct + "\r\n" +
            "Content-Length: " + body.length + "\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        if (!"HEAD".equals(method)) {
            out.write(body);
        }
        out.flush();
    }
}
