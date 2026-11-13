package com.tvrongo.app.ui;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Surse suplimentare pentru acelasi canal, selectabile in meniul de servere.
 *
 * Doua straturi:
 *  1. assets/streams_extra.json — candidati inclusi in APK (netestati, etichetati);
 *  2. filesDir/extra_sources.json — surse adaugate de utilizator (persistente).
 *
 * Format (per cheie = pagina canalului de pe tvron.me):
 *   { "https://tvron.me/xxx": [ {"label": "...", "url": "..."} , "https://..." ] }
 */
public final class ExtraSources {
    private ExtraSources() { }

    public static final class Entry {
        public final String label;
        public final String url;
        public final boolean user;
        /** User-Agent cerut de unele servere (câmp „ua” sau „userAgent”); gol = implicit. */
        public final String userAgent;
        public Entry(String label, String url, boolean user) {
            this(label, url, user, "");
        }
        public Entry(String label, String url, boolean user, String userAgent) {
            this.label = label;
            this.url = url;
            this.user = user;
            this.userAgent = userAgent == null ? "" : userAgent;
        }
    }

    private static final String BUNDLED_ASSET = "streams_extra.json";
    private static final String USER_FILE = "extra_sources.json";

    /** Lista completa pentru un canal: candidatii din APK + cele adaugate de utilizator. */
    public static List<Entry> load(Context context, String channelUrl) {
        LinkedHashMap<String, Entry> merged = new LinkedHashMap<>();
        for (Entry entry : parse(readAsset(context), channelUrl, false)) merged.put(entry.url, entry);
        for (Entry entry : parse(readUserFile(context), channelUrl, true)) merged.put(entry.url, entry);
        return new ArrayList<>(merged.values());
    }

    /** Doar sursele adaugate de utilizator (acestea pot fi sterse din meniu). */
    public static List<Entry> userEntries(Context context, String channelUrl) {
        return parse(readUserFile(context), channelUrl, true);
    }

    /** Adauga o sursa pentru canal si salveaza fisierul utilizatorului. */
    public static void add(Context context, String channelUrl, String label, String url) throws Exception {
        JSONObject root = readUserObject(context);
        JSONArray list = root.optJSONArray(channelUrl);
        if (list == null) { list = new JSONArray(); root.put(channelUrl, list); }
        // elimina un eventual duplicat cu acelasi URL
        JSONArray kept = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            String existing = entryUrl(list.opt(i));
            if (existing != null && !existing.equals(url)) kept.put(list.opt(i));
        }
        JSONObject item = new JSONObject();
        item.put("label", label == null || label.trim().isEmpty() ? autoLabel(url) : label.trim());
        item.put("url", url.trim());
        kept.put(item);
        root.put(channelUrl, kept);
        writeUserFile(context, root);
    }

    /** Sterge o sursa adaugata de utilizator (intoarce true daca a existat). */
    public static boolean remove(Context context, String channelUrl, String url) throws Exception {
        JSONObject root = readUserObject(context);
        JSONArray list = root.optJSONArray(channelUrl);
        if (list == null) return false;
        JSONArray kept = new JSONArray();
        boolean removed = false;
        for (int i = 0; i < list.length(); i++) {
            String existing = entryUrl(list.opt(i));
            if (existing != null && existing.equals(url)) { removed = true; continue; }
            kept.put(list.opt(i));
        }
        root.put(channelUrl, kept);
        writeUserFile(context, root);
        return removed;
    }

    // ------------------------------------------------------------- parsare

    /** Parseaza textul unui fisier JSON si intoarce sursele pentru canalul cerut. */
    public static List<Entry> parse(String json, String channelUrl) {
        return parse(json, channelUrl, false);
    }

    /** @param markUser marcheaza intrarile ca venind din fisierul utilizatorului. */
    public static List<Entry> parse(String json, String channelUrl, boolean markUser) {
        List<Entry> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty() || channelUrl == null) return out;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray list = root.optJSONArray(channelUrl);
            if (list == null) return out;
            for (int i = 0; i < list.length(); i++) {
                Object item = list.opt(i);
                String url = entryUrl(item);
                if (url == null || url.trim().isEmpty()) continue;
                String label = null;
                String userAgent = "";
                if (item instanceof JSONObject) {
                    JSONObject obj = (JSONObject) item;
                    label = obj.optString("label", "");
                    if (label.trim().isEmpty()) label = obj.optString("l", "");
                    userAgent = obj.optString("ua", "");
                    if (userAgent.trim().isEmpty()) userAgent = obj.optString("userAgent", "");
                }
                if (label == null || label.trim().isEmpty()) label = autoLabel(url);
                out.add(new Entry(label.trim(), url.trim(), markUser, userAgent.trim()));
            }
        } catch (Exception ignored) {
            // fisier invalid: nu blocam playerul
        }
        return out;
    }

    private static String entryUrl(Object item) {
        if (item instanceof String) return (String) item;
        if (item instanceof JSONObject) {
            JSONObject obj = (JSONObject) item;
            String url = obj.optString("url", "");
            if (url.trim().isEmpty()) url = obj.optString("u", "");
            return url.trim().isEmpty() ? null : url.trim();
        }
        return null;
    }

    private static String autoLabel(String url) {
        String host = url;
        try {
            host = java.net.URI.create(url).getHost();
            if (host == null) host = url;
        } catch (Exception ignored) { }
        return "Sursă · " + host;
    }

    // --------------------------------------------------------- fisiere

    private static String readAsset(Context context) {
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open(BUNDLED_ASSET), StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) text.append(line).append('\n');
            reader.close();
            return text.toString();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String readUserFile(Context context) {
        try {
            File file = new File(context.getFilesDir(), USER_FILE);
            if (!file.isFile()) return "";
            java.io.FileInputStream in = new java.io.FileInputStream(file);
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
            in.close();
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static JSONObject readUserObject(Context context) {
        String text = readUserFile(context);
        if (text.trim().isEmpty()) return new JSONObject();
        try {
            return new JSONObject(text);
        } catch (Exception broken) {
            return new JSONObject();
        }
    }

    private static void writeUserFile(Context context, JSONObject root) throws Exception {
        File file = new File(context.getFilesDir(), USER_FILE);
        FileOutputStream out = new FileOutputStream(file);
        out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
        out.getFD().sync();
        out.close();
    }

    /** Utilitar pentru etichetele din meniu. */
    public static String menuLabel(Entry entry) {
        return entry.user ? ("➕ " + entry.label) : entry.label;
    }
}
