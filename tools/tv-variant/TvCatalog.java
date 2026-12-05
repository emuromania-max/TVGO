package com.tvrongo.app.ui;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Session-only refresh: cached catalog first, bounded background discovery/probes. */
final class TvCatalog {
    static final class Channel {
        final String name, url, logo, category;
        Channel(String n, String u, String l, String c) { name=n; url=u; logo=l; category=c; }
    }
    private static volatile TvCatalog instance;
    private final Context context;
    private final List<Channel> channels = new ArrayList<>();
    private final Map<String, List<SiteServers.Server>> refreshed = new HashMap<>();
    private final Map<String, Set<String>> responsive = new HashMap<>();
    private final Map<String, String> guide = new HashMap<>();
    private final Map<String, Long> guideCheckedAt = new HashMap<>();
    private final Set<String> guideInFlight = new HashSet<>();
    private final Set<String> inflight = new HashSet<>();
    private final Map<String, Integer> checkedGeneration = new HashMap<>();
    private int generation;
    private final ExecutorService workers = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "tvgo-refresh"); t.setDaemon(true); return t;
    });
    private final ExecutorService guideWorkers = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "tvgo-guide"); t.setDaemon(true); return t;
    });
    private TvCatalog(Context c) { context = c.getApplicationContext(); loadChannels(); }
    static synchronized TvCatalog get(Context c) {
        if (instance == null) instance = new TvCatalog(c);
        return instance;
    }
    private void loadChannels() {
        try (InputStream in = context.getAssets().open("channels_fallback.json")) {
            JSONArray root = new JSONArray(read(in, 1000000));
            for (int i=0; i<root.length(); i++) {
                JSONObject c = root.optJSONObject(i);
                if (c == null) continue;
                String name=c.optString("n", ""), url=c.optString("u", "");
                if (!name.isEmpty() && (url.startsWith("https://") || url.startsWith("http://")))
                    channels.add(new Channel(name, url, c.optString("l", ""), c.optString("c", "")));
            }
        } catch (Exception ignored) { }
    }
    List<Channel> channels() { return Collections.unmodifiableList(channels); }
    synchronized String now(String url) {
        Long checked = guideCheckedAt.get(url);
        if ((checked == null || System.currentTimeMillis() - checked > 60000L) && guideInFlight.add(url)) {
            guide.remove(url); // never present an expired programme as current
            guideWorkers.execute(() -> {
                String value = fetchGuide(url);
                synchronized (TvCatalog.this) {
                    if (value == null) guide.remove(url); else guide.put(url, value);
                    guideCheckedAt.put(url, System.currentTimeMillis());
                    guideInFlight.remove(url);
                }
            });
        }
        return guide.get(url);
    }
    synchronized boolean hasGuideCheck(String url) { return guideCheckedAt.containsKey(url); }
    synchronized boolean responded(String channel, String source) {
        Set<String> urls = responsive.get(channel);
        return urls != null && urls.contains(source);
    }
    synchronized boolean hasResult(String url) {
        Integer checked = checkedGeneration.get(url);
        return checked != null && checked == generation;
    }

    /** Every new home launch schedules a refresh; old results remain available meanwhile. */
    synchronized void startRefresh() {
        generation++;
        responsive.clear();
        for (Channel c : channels) workers.execute(() -> refresh(c.url));
    }

    List<SiteServers.Server> sources(String channelUrl) {
        synchronized (this) {
            List<SiteServers.Server> value = refreshed.get(channelUrl);
            if (value != null) return new ArrayList<>(value);
        }
        List<SiteServers.Server> local = new ArrayList<>();
        for (String url : DirectHls.urlsFor(context, channelUrl))
            local.add(new SiteServers.Server(local.size()+1, "Server " + (local.size()+1), url, true));
        return local;
    }

    void refresh(String channelUrl) {
        if (channelUrl == null || channelUrl.isEmpty()) return;
        synchronized (this) {
            if (hasResult(channelUrl) || !inflight.add(channelUrl)) return;
        }
        try {
            List<SiteServers.Server> candidates = sources(channelUrl);
            List<SiteServers.Server> fromSite = SiteServers.fetch(channelUrl);
            LinkedHashMap<String, SiteServers.Server> unique = new LinkedHashMap<>();
            for (SiteServers.Server item : candidates) unique.put(item.url, item);
            for (SiteServers.Server item : fromSite) unique.putIfAbsent(item.url, item);
            List<SiteServers.Server> working = new ArrayList<>(), rest = new ArrayList<>();
            Set<String> verified = new HashSet<>();
            for (SiteServers.Server item : unique.values()) {
                if (item.direct && TvSources.responds(item.url, channelUrl)) {
                    working.add(item);
                    verified.add(item.url);
                } else rest.add(item); // do not permanently discard a timed-out or web source
            }
            working.addAll(rest);
            List<SiteServers.Server> numbered = new ArrayList<>();
            for (SiteServers.Server item : working) {
                int nr = numbered.size()+1;
                numbered.add(new SiteServers.Server(nr, "Server " + nr + (item.direct ? "" : " · Web"), item.url, item.direct));
            }
            String now = fetchGuide(channelUrl);
            synchronized (this) {
                refreshed.put(channelUrl, numbered);
                responsive.put(channelUrl, verified);
                checkedGeneration.put(channelUrl, generation);
                if (now != null && !now.trim().isEmpty()) guide.put(channelUrl, now);
                guideCheckedAt.put(channelUrl, System.currentTimeMillis());
            }
        } finally {
            synchronized (this) { inflight.remove(channelUrl); }
        }
    }

    private String fetchGuide(String address) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(address);
            // Channel catalog is trusted only for the public site, not arbitrary destinations.
            if (!"tvron.me".equalsIgnoreCase(url.getHost()) || !"https".equalsIgnoreCase(url.getProtocol())) return null;
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(2500); conn.setReadTimeout(3500);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 Chrome/124.0 Safari/537.36");
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream()) { return TvGuide.now(read(in, 512000), TvGuide.currentMinute()); }
        } catch (Exception ignored) { return null; }
        finally { if (conn != null) conn.disconnect(); }
    }
    private static String read(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096]; int n;
        while (out.size() < max && (n = in.read(buffer, 0, Math.min(buffer.length, max-out.size()))) > 0) out.write(buffer, 0, n);
        return out.toString(StandardCharsets.UTF_8.name());
    }
}
