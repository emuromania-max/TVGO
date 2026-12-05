package com.tvrongo.app.ui;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** A bounded HTTP probe, not a guarantee that an entire stream will play. */
final class TvSources {
    private TvSources() {}

    static boolean responds(String url, String referer) {
        return responds(url, referer, false);
    }

    static boolean responds(String url, String referer, boolean allowLocal) {
        HttpURLConnection conn = null;
        try {
            URL target = new URL(url);
            for (int redirects = 0; redirects <= 4; redirects++) {
                String protocol = target.getProtocol();
                if (!"http".equalsIgnoreCase(protocol) && !"https".equalsIgnoreCase(protocol)) return false;
                if (!allowLocal) {
                    for (InetAddress addr : InetAddress.getAllByName(target.getHost())) {
                        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                                || addr.isSiteLocalAddress() || addr.isMulticastAddress()) return false;
                    }
                }
                conn = (HttpURLConnection) target.openConnection();
                conn.setConnectTimeout(2500);
                conn.setReadTimeout(3500);
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                for (Map.Entry<String, String> h : DirectHls.headersForUrl(url, referer).entrySet()) {
                    conn.setRequestProperty(h.getKey(), h.getValue());
                }
                conn.setRequestProperty("Range", "bytes=0-1023");
                int status = conn.getResponseCode();
                if (status >= 300 && status < 400) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect(); conn = null;
                    if (location == null || redirects == 4) return false;
                    target = new URL(target, location);
                    continue;
                }
                if (status < 200 || status >= 300) return false;
                try (InputStream in = conn.getInputStream()) {
                    byte[] bytes = new byte[512];
                    int n = in.read(bytes);
                    if (n < 1) return false;
                    if ((bytes[0] & 0xff) == 0x47) return true;
                    while (n < 10) {
                        int more = in.read(bytes, n, bytes.length - n);
                        if (more < 0) break;
                        if (more == 0) continue;
                        n += more;
                    }
                    String text = new String(bytes, 0, n, StandardCharsets.UTF_8).trim();
                    if (text.startsWith("\uFEFF")) text = text.substring(1).trim();
                    return text.startsWith("#EXTM3U");
                }
            }
        } catch (Exception ignored) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
        return false;
    }
}
