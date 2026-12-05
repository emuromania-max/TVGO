package com.tvrongo.app.ui;

import android.content.Context;
import android.view.View;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reda un URL HLS (.m3u8) sau MPEG-TS direct in PlayerView-ul existent al
 * PlayerActivity din APK-ul original, construind un ExoPlayer Media3 prin
 * reflectie. Nu adaugam nici o clasa Media3 la classpath-ul compilarii: toate
 * clasele folosite sunt deja in classes.dex..classes6.dex ale v1.7-leanback.
 */
public final class DirectHls {
    private static final String DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    /** Cache in memorie pentru assets/streams.json: cheie = url canal tvron.me. */
    private static volatile Map<String, List<String>> catalog;

    /** Cheia ultimului player atasat pe view-ul R.id.playerView. */
    private Object exoPlayer;
    private Object listenerProxy;
    private ClassLoader cl;

    public interface Callbacks {
        void onBuffering();
        void onReady();
        void onError(String reason);
    }

    /** Returneaza lista de URL-uri directe cunoscute pentru canalul dat. */
    public static List<String> urlsFor(Context ctx, String channelUrl) {
        return lookupUrls(loadCatalog(ctx), channelUrl);
    }

    static List<String> lookupUrls(Map<String, List<String>> map, String channelUrl) {
        if (channelUrl == null || channelUrl.isEmpty()) return Collections.emptyList();
        String key = stripSlash(channelUrl.trim());
        List<String> list = map.get(key);
        if (list == null) list = map.get(key + "/");
        if (list == null) {
            // Cautam si dupa slug (ultimul segment din URL) pentru toleranta la domeniu/oglinda
            String slug = extractSlug(key);
            if (!slug.isEmpty()) {
                for (Map.Entry<String, List<String>> e : map.entrySet()) {
                    if (slug.equals(extractSlug(e.getKey()))) {
                        list = e.getValue();
                        break;
                    }
                }
            }
        }
        return list != null ? list : Collections.emptyList();
    }

    private static String stripSlash(String s) {
        int n = s.length();
        while (n > 0 && s.charAt(n - 1) == '/') n--;
        return s.substring(0, n);
    }

    static String extractSlug(String url) {
        if (url == null) return "";
        String clean = stripSlash(url.trim());
        int q = clean.indexOf('?');
        if (q >= 0) clean = clean.substring(0, q);
        int slash = clean.lastIndexOf('/');
        return slash >= 0 ? clean.substring(slash + 1).toLowerCase() : clean.toLowerCase();
    }

    /**
     * Antete HTTP specifice fiecarui CDN / sursa live, astfel incat atat
     * dokagents.site, voyo/cra.cz, rundle.tv, antenaplay.ro cat si broadcasterii
     * directi sa raspunda cu 200 fara blocare CORS/Referer.
     */
    public static Map<String, String> headersForUrl(String streamUrl, String pageReferer) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("User-Agent", DEFAULT_UA);
        h.put("Accept", "*/*");
        if (streamUrl == null) return h;

        String host = "";
        try {
            String hRaw = new URL(streamUrl).getHost();
            if (hRaw != null) host = hRaw.toLowerCase();
        } catch (Exception ignored) { }

        if (host.endsWith("dokagents.site") || host.endsWith("tvron.me") || host.endsWith("tvron.net")) {
            String ref = (pageReferer != null && !pageReferer.isEmpty()) ? pageReferer : "https://tvron.me/";
            h.put("Referer", ref);
            h.put("Origin", "https://tvron.me");
        } else if (host.contains("cra.cz") || host.contains("voyo.ro")) {
            h.put("Referer", "https://www.voyo.ro/");
            h.put("Origin", "https://www.voyo.ro");
        } else if (host.contains("rundle.tv") || host.contains("sanseny001") || host.contains("syndula001")
                || host.contains("mofta001") || host.contains("thobias001") || host.contains("mangora1")
                || host.contains("aquax001") || host.contains("bogulus1")) {
            h.put("Referer", "https://rundle.tv/");
            h.put("Origin", "https://rundle.tv");
        } else if (host.contains("antenaplay.ro")) {
            h.put("Referer", "https://antenaplay.ro/");
            h.put("Origin", "https://antenaplay.ro");
        } else if (host.contains("protv.ro") || host.contains("protv.md")) {
            h.put("Referer", "https://protv.ro/");
        } else if (host.contains("kanald.ro")) {
            h.put("Referer", "https://www.kanald.ro/");
        } else if (host.contains("rcs-rds.ro") || host.contains("digi24.ro")) {
            h.put("Referer", "https://www.digi24.ro/");
        } else if (host.contains("realitatea.net")) {
            h.put("Referer", "https://www.realitatea.net/");
        } else if (host.contains("cool-tv.net")) {
            h.put("Referer", "https://cool-tv.net/");
        }
        return h;
    }

    /** Returneaza true daca URL-ul este un flux MPEG-TS progresiv (nu HLS .m3u8). */
    public static boolean isProgressiveStream(String url) {
        if (url == null) return false;
        String low = url.toLowerCase();
        if (low.contains(".m3u8") || low.contains("rundle.tv/proxy5.php") || low.contains("m3u")) {
            return false;
        }
        int q = low.indexOf('?');
        String path = q >= 0 ? low.substring(0, q) : low;
        if (path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".aac")) return true;
        // Ex: http://89.44.231.73:7000/primatv sau http://89.38.8.130:39419
        return !path.endsWith(".htm") && !path.endsWith(".html") && !path.endsWith(".php");
    }

    private static Map<String, List<String>> loadCatalog(Context ctx) {
        Map<String, List<String>> cached = catalog;
        if (cached != null) return cached;
        synchronized (DirectHls.class) {
            if (catalog != null) return catalog;
            Map<String, List<String>> out = new HashMap<>();
            try {
                StringBuilder sb = new StringBuilder(65536);
                try (BufferedReader br = new BufferedReader(new InputStreamReader(
                        ctx.getAssets().open("streams.json"), StandardCharsets.UTF_8))) {
                    char[] buf = new char[4096];
                    int n;
                    while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
                }
                out.putAll(parseCatalog(sb.toString()));
            } catch (Throwable ignored) {
                // Daca streams.json lipseste sau e corupt, continuam fara catalog.
            }
            catalog = out;
            return out;
        }
    }

    static Map<String, List<String>> parseCatalog(String json) throws Exception {
        Map<String, List<String>> out = new HashMap<>();
        org.json.JSONObject root = new org.json.JSONObject(json);
        java.util.Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            org.json.JSONArray arr = root.optJSONArray(k);
            if (arr == null || arr.length() == 0) continue;
            List<String> urls = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                String u = arr.optString(i, "").trim();
                if (!u.isEmpty()) urls.add(u);
            }
            if (!urls.isEmpty()) out.put(stripSlash(k), urls);
        }
        return out;
    }

    /**
     * Porneste redarea URL-ului dat in PlayerView-ul furnizat. Opreste mai intai
     * orice player atasat anterior pe acelasi view (inclusiv cel al superclasei).
     */
    public boolean play(Context ctx, View playerView, String streamUrl, String referer,
                        final Callbacks cb) {
        release();
        if (playerView == null || streamUrl == null || streamUrl.isEmpty()) return false;
        try {
            cl = ctx.getClassLoader();
            // Detasam player-ul vechi (al superclasei) de pe PlayerView si il oprim
            // ca sa nu curga doua fluxuri audio in paralel.
            Class<?> pvClass = cl.loadClass("androidx.media3.ui.PlayerView");
            Class<?> playerIface = cl.loadClass("androidx.media3.common.Player");
            Object prev = pvClass.getMethod("getPlayer").invoke(playerView);
            if (prev != null && prev != exoPlayer) {
                try { playerIface.getMethod("stop").invoke(prev); } catch (Throwable ignored) {}
                try { playerIface.getMethod("release").invoke(prev); } catch (Throwable ignored) {}
                try { pvClass.getMethod("setPlayer", playerIface).invoke(playerView, new Object[]{null}); }
                catch (Throwable ignored) {}
            }

            // LoadControl cu buffer rapid pentru zapare TV live (1.2s start)
            Class<?> lcBuilderCls = cl.loadClass("androidx.media3.exoplayer.DefaultLoadControl$Builder");
            Object lcBuilder = lcBuilderCls.getConstructor().newInstance();
            lcBuilderCls.getMethod("setBufferDurationsMs", int.class, int.class, int.class, int.class)
                .invoke(lcBuilder, 12000, 45000, 1200, 2500);
            Object loadControl = lcBuilderCls.getMethod("build").invoke(lcBuilder);
            Class<?> loadControlIface = cl.loadClass("androidx.media3.exoplayer.LoadControl");

            // ExoPlayer
            Class<?> epBuilderCls = cl.loadClass("androidx.media3.exoplayer.ExoPlayer$Builder");
            Object epBuilder = epBuilderCls.getConstructor(Context.class).newInstance(ctx);
            epBuilderCls.getMethod("setLoadControl", loadControlIface).invoke(epBuilder, loadControl);
            Object player = epBuilderCls.getMethod("build").invoke(epBuilder);
            // Păstrăm referința imediat: dacă un pas ulterior eșuează,
            // catch/release trebuie să elibereze și acest player parțial construit.
            this.exoPlayer = player;

            // AudioAttributes MOVIE / MEDIA
            try {
                Class<?> aaBuilderCls = cl.loadClass("androidx.media3.common.AudioAttributes$Builder");
                Object aaBuilder = aaBuilderCls.getConstructor().newInstance();
                aaBuilderCls.getMethod("setUsage", int.class).invoke(aaBuilder, 1);       // USAGE_MEDIA
                aaBuilderCls.getMethod("setContentType", int.class).invoke(aaBuilder, 3); // CONTENT_TYPE_MOVIE
                Object aa = aaBuilderCls.getMethod("build").invoke(aaBuilder);
                Class<?> aaCls = cl.loadClass("androidx.media3.common.AudioAttributes");
                player.getClass().getMethod("setAudioAttributes", aaCls, boolean.class)
                    .invoke(player, aa, Boolean.TRUE);
            } catch (Throwable ignored) {}

            // Antete HTTP per-CDN + proxy local daca sursa necesita stergerea #EXT-X-ENDLIST
            Map<String, String> headers = headersForUrl(streamUrl, referer);
            String effectiveUrl = streamUrl;
            if (LocalHlsProxy.needsProxy(streamUrl)) {
                effectiveUrl = LocalHlsProxy.get().wrap(streamUrl, headers);
            }

            // DefaultHttpDataSource.Factory cu redirect cross-protocol permis si timeout-uri TV
            Class<?> httpFactoryCls = cl.loadClass(
                "androidx.media3.datasource.DefaultHttpDataSource$Factory");
            Object httpFactory = httpFactoryCls.getConstructor().newInstance();
            httpFactoryCls.getMethod("setUserAgent", String.class).invoke(httpFactory, DEFAULT_UA);
            httpFactoryCls.getMethod("setAllowCrossProtocolRedirects", boolean.class)
                .invoke(httpFactory, Boolean.TRUE);
            try {
                httpFactoryCls.getMethod("setConnectTimeoutMs", int.class).invoke(httpFactory, 8000);
                httpFactoryCls.getMethod("setReadTimeoutMs", int.class).invoke(httpFactory, 12000);
            } catch (Throwable ignored) {}
            if (!effectiveUrl.startsWith("http://127.0.0.1:")) {
                httpFactoryCls.getMethod("setDefaultRequestProperties", Map.class)
                    .invoke(httpFactory, headers);
            }

            // MediaSource: HlsMediaSource pentru .m3u8, ProgressiveMediaSource pentru MPEG-TS direct
            Class<?> dsFactoryIface = cl.loadClass("androidx.media3.datasource.DataSource$Factory");
            Class<?> mediaItemCls = cl.loadClass("androidx.media3.common.MediaItem");
            Object mediaItem = mediaItemCls.getMethod("fromUri", String.class).invoke(null, effectiveUrl);
            Object mediaSource;
            if (isProgressiveStream(effectiveUrl)) {
                Class<?> progFactoryCls = cl.loadClass(
                    "androidx.media3.exoplayer.source.ProgressiveMediaSource$Factory");
                Object progFactory = progFactoryCls.getConstructor(dsFactoryIface).newInstance(httpFactory);
                mediaSource = progFactoryCls.getMethod("createMediaSource", mediaItemCls)
                    .invoke(progFactory, mediaItem);
            } else {
                Class<?> hlsFactoryCls = cl.loadClass(
                    "androidx.media3.exoplayer.hls.HlsMediaSource$Factory");
                Object hlsFactory = hlsFactoryCls.getConstructor(dsFactoryIface).newInstance(httpFactory);
                try {
                    hlsFactoryCls.getMethod("setAllowChunklessPreparation", boolean.class)
                        .invoke(hlsFactory, Boolean.TRUE);
                } catch (Throwable ignored) {}
                mediaSource = hlsFactoryCls.getMethod("createMediaSource", mediaItemCls)
                    .invoke(hlsFactory, mediaItem);
            }

            // Listener pentru buffering / ready / eroare
            final Class<?> listenerIface = cl.loadClass("androidx.media3.common.Player$Listener");
            Object listener = java.lang.reflect.Proxy.newProxyInstance(
                cl, new Class<?>[]{listenerIface},
                new java.lang.reflect.InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
                        String name = method.getName();
                        if ("onPlaybackStateChanged".equals(name) && args != null && args.length == 1
                                && args[0] instanceof Integer && cb != null) {
                            int st = (Integer) args[0];
                            if (st == 2) cb.onBuffering();       // STATE_BUFFERING
                            else if (st == 3) cb.onReady();      // STATE_READY
                            else if (st == 4) cb.onError("Stream oprit (EOF)"); // STATE_ENDED pe canal live
                        } else if ("onPlayerError".equals(name) && args != null && args.length == 1
                                && cb != null) {
                            String msg = args[0] != null ? args[0].toString() : "eroare redare";
                            cb.onError(msg);
                        } else if ("equals".equals(name)) {
                            return proxy == (args != null && args.length > 0 ? args[0] : null);
                        } else if ("hashCode".equals(name)) {
                            return System.identityHashCode(proxy);
                        } else if ("toString".equals(name)) {
                            return "DirectHlsListener";
                        }
                        return null;
                    }
                });
            playerIface.getMethod("addListener", listenerIface).invoke(player, listener);

            // Atasare la PlayerView + start
            pvClass.getMethod("setPlayer", playerIface).invoke(playerView, player);
            Class<?> msIface = cl.loadClass("androidx.media3.exoplayer.source.MediaSource");
            Class<?> exoIface = cl.loadClass("androidx.media3.exoplayer.ExoPlayer");
            exoIface.getMethod("setMediaSource", msIface).invoke(player, mediaSource);
            playerIface.getMethod("prepare").invoke(player);
            playerIface.getMethod("setPlayWhenReady", boolean.class).invoke(player, Boolean.TRUE);

            this.exoPlayer = player;
            this.listenerProxy = listener;
            return true;
        } catch (Throwable t) {
            if (cb != null) cb.onError(t.getClass().getSimpleName() + ": " + t.getMessage());
            release();
            return false;
        }
    }

    public static final class Progress {
        public final long positionMs;
        public final boolean playing;
        public final boolean playWhenReady;
        Progress(long positionMs, boolean playing, boolean playWhenReady) {
            this.positionMs = positionMs;
            this.playing = playing;
            this.playWhenReady = playWhenReady;
        }
    }

    /** Read state through the public Player interface, on the player thread. */
    public Progress progress() {
        if (exoPlayer == null || cl == null) return null;
        try {
            Class<?> playerIface = cl.loadClass("androidx.media3.common.Player");
            return new Progress((Long) playerIface.getMethod("getCurrentPosition").invoke(exoPlayer),
                (Boolean) playerIface.getMethod("isPlaying").invoke(exoPlayer),
                (Boolean) playerIface.getMethod("getPlayWhenReady").invoke(exoPlayer));
        } catch (Throwable ignored) {
            return null;
        }
    }

    public boolean isActive() {
        return exoPlayer != null;
    }

    public void release() {
        Object p = exoPlayer;
        exoPlayer = null;
        Object l = listenerProxy;
        listenerProxy = null;
        if (p != null && cl != null) {
            try {
                Class<?> playerIface = cl.loadClass("androidx.media3.common.Player");
                if (l != null) {
                    Class<?> li = cl.loadClass("androidx.media3.common.Player$Listener");
                    try { playerIface.getMethod("removeListener", li).invoke(p, l); }
                    catch (Throwable ignored) {}
                }
                try { playerIface.getMethod("stop").invoke(p); } catch (Throwable ignored) {}
                playerIface.getMethod("release").invoke(p);
            } catch (Throwable ignored) {}
        }
    }
}
