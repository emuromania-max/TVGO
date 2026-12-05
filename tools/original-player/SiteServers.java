package com.tvrongo.app.ui;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Serverele de pe site, inainte ca resolverul vechi sa le filtreze, plus model unificat Server. */
public final class SiteServers {
    private SiteServers() { }

    private static final Pattern EMBED = Pattern.compile("embed_player\\.php\\?id=(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARRAY = Pattern.compile("(?:\\bserversData\\s*=|[\"']serversData[\"']\\s*:)\\s*\\[", Pattern.CASE_INSENSITIVE);
    private static final Pattern HLS_URL = Pattern.compile("https?://[^\"'\\s<>\\\\]+\\.m3u8(?:\\?[^\"'\\s<>\\\\]*)?", Pattern.CASE_INSENSITIVE);
    private static final String UA = "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    /** Reprezentare unificata a unui server (direct HLS/TS sau pagina web). */
    public static final class Server {
        public final int number;
        public final String label;
        public final String url;
        public final boolean direct;

        public Server(int number, String label, String url, boolean direct) {
            this.number = number;
            this.label = label;
            this.url = url;
            this.direct = direct;
        }
    }

    public static final class Option {
        public final int number;
        public final String file;
        public final String playerId;
        public Option(int number, String file, String playerId) {
            this.number = number;
            this.file = file;
            this.playerId = playerId;
        }
        public String label() { return "Server " + number; }
        public String playerUrl() {
            // Codificam parametrul f: multe servere folosesc base64 cu + / =.
            try {
                return "https://tvron.me/player.php?id=" + playerId + "&f=" +
                    java.net.URLEncoder.encode(file, "UTF-8");
            } catch (java.io.UnsupportedEncodingException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    public static String embedId(String page) {
        if (page == null) return null;
        Matcher found = EMBED.matcher(page);
        return found.find() ? found.group(1) : null;
    }

    public static List<Option> parse(String html, String playerId) {
        LinkedHashMap<Integer, Option> all = new LinkedHashMap<>();
        if (html == null || playerId == null || !playerId.matches("\\d+")) return new ArrayList<>();
        Matcher match = ARRAY.matcher(html);
        while (match.find()) {
            String raw = balancedArray(html, match.end() - 1);
            if (raw == null) continue;
            try {
                JSONArray items = new JSONArray(raw);
                for (int i = 0; i < items.length(); i++) {
                    JSONObject entry = items.optJSONObject(i);
                    if (entry == null) continue;
                    String file = entry.optString("file", "").trim();
                    if (file.isEmpty()) file = entry.optString("url", "").trim();
                    if (file.isEmpty()) file = entry.optString("src", "").trim();
                    if (file.isEmpty()) continue;
                    int nr = entry.optInt("nr", entry.optInt("number", i + 1));
                    if (nr > 0 && nr <= 100 && !all.containsKey(nr)) {
                        all.put(nr, new Option(nr, file, playerId));
                    }
                }
            } catch (Exception ignored) {
                // Pagina poate avea JS partial; nu anula restul serverelor.
            }
        }
        return new ArrayList<>(all.values());
    }

    /**
     * Incearca sa descarce pagina canalului de pe tvron.me si sa extraga
     * eventuale servere suplimentare (fie HLS directe, fie player.php).
     * Daca site-ul raspunde cu Cloudflare 403/503 sau timeout, returneaza lista goala.
     */
    public static List<Server> fetch(String channelUrl) {
        if (channelUrl == null || channelUrl.isEmpty()) return Collections.emptyList();
        try {
            String page = httpGet(channelUrl, "https://tvron.me/");
            if (page == null || page.isEmpty()) return Collections.emptyList();
            List<Server> out = new ArrayList<>();
            int num = 1;

            // 1) Orice URL .m3u8 direct prezent in pagina
            Matcher hm = HLS_URL.matcher(page);
            while (hm.find()) {
                String u = hm.group().replace("\\/", "/");
                out.add(new Server(num, "Server " + num, u, true));
                num++;
            }

            // 2) Embed player -> serversData
            String pid = embedId(page);
            if (pid != null) {
                String embedUrl = "https://tvron.me/embed_player.php?id=" + pid;
                String embedHtml = httpGet(embedUrl, channelUrl);
                if (embedHtml != null) {
                    Matcher em = HLS_URL.matcher(embedHtml);
                    while (em.find()) {
                        String u = em.group().replace("\\/", "/");
                        out.add(new Server(num, "Server " + num, u, true));
                        num++;
                    }
                    List<Option> opts = parse(embedHtml, pid);
                    for (Option opt : opts) {
                        String f = opt.file;
                        if (f.startsWith("http://") || f.startsWith("https://")) {
                            boolean isHls = f.toLowerCase().contains(".m3u8");
                            out.add(new Server(opt.number, opt.label(), f, isHls));
                        } else {
                            out.add(new Server(opt.number, opt.label(), opt.playerUrl(), false));
                        }
                    }
                }
            }
            return out;
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    private static String httpGet(String url, String referer) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", UA);
            if (referer != null) conn.setRequestProperty("Referer", referer);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            StringBuilder sb = new StringBuilder(16384);
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[4096];
                int n;
                while ((n = br.read(buf)) > 0 && sb.length() < 512_000) {
                    sb.append(buf, 0, n);
                }
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Extrage array-ul echilibrat fara sa se opreasca la ] dintr-un string. */
    static String balancedArray(String text, int start) {
        int depth = 0;
        char quote = 0;
        boolean escape = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (escape) escape = false;
                else if (c == '\\') escape = true;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') quote = c;
            else if (c == '[') depth++;
            else if (c == ']' && --depth == 0) return text.substring(start, i + 1);
        }
        return null;
    }
}
