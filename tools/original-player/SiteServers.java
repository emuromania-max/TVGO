package com.tvrongo.app.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Serverele de pe site, inainte ca resolverul vechi sa le filtreze. */
public final class SiteServers {
    private SiteServers() { }
    private static final Pattern EMBED = Pattern.compile("embed_player\\.php\\?id=(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARRAY = Pattern.compile("(?:\\bserversData\\s*=|[\"']serversData[\"']\\s*:)\\s*\\[", Pattern.CASE_INSENSITIVE);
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

    // ------------------------------------------------- URL-uri directe

    private static final Pattern STREAM_URL = Pattern.compile(
        "https?://[^\\s\"'<>\\\\]+?(?:\\.m3u8|\\.mpd|proxy\\.php\\?[^\\s\"'<>\\\\]*|stream\\.php\\?[^\\s\"'<>\\\\]*)",
        Pattern.CASE_INSENSITIVE);

    /**
     * Toate URL-urile de stream gasite intr-un HTML (pagina canalului, embed,
     * player.php). Sunt sursele reale ale site-ului, numite „Sursa N” in meniu.
     */
    public static List<String> extractStreamUrls(String html) {
        LinkedHashMap<String, Boolean> found = new LinkedHashMap<>();
        if (html == null) return new ArrayList<>();
        Matcher match = STREAM_URL.matcher(html);
        while (match.find()) {
            String url = match.group().trim();
            // curatam caractere lipite de regex (virgule/paranteze de JS)
            while (url.length() > 0 && ",)]};'\"".indexOf(url.charAt(url.length() - 1)) >= 0) {
                url = url.substring(0, url.length() - 1);
            }
            if (url.startsWith("http")) found.put(url, Boolean.TRUE);
        }
        return new ArrayList<>(found.keySet());
    }
}
