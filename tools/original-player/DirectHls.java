package com.tvrongo.app.ui;

import android.content.Context;
import java.lang.reflect.Proxy;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Foloseste Media3 inclus DEJA in TVRON GO v1.7. Reflectia evita sa adaugam
 * o a doua copie Media3 in APK. DefaultHttpDataSource.Factory aplica antetele
 * la playlist SI la fiecare segment HLS, inclusiv dupa redirect.
 */
public final class DirectHls {
    private DirectHls() { }

    public static Object start(Context context, Object playerView, String url,
                               String origin, String referer, Runnable onError) throws Exception {
        return start(context, playerView, url, origin, referer, null, onError);
    }

    public static Object start(Context context, Object playerView, String url,
                               String origin, String referer, String userAgent,
                               Runnable onError) throws Exception {
        Object player = null;
        try {
            Class<?> factoryInterface = Class.forName("androidx.media3.datasource.DataSource$Factory");
            Class<?> httpClass = Class.forName("androidx.media3.datasource.DefaultHttpDataSource$Factory");
            Object http = httpClass.getConstructor().newInstance();
            httpClass.getMethod("setAllowCrossProtocolRedirects", boolean.class).invoke(http, true);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Origin", origin);
            headers.put("Referer", referer);
            headers.put("User-Agent", userAgent != null && !userAgent.trim().isEmpty()
                ? userAgent
                : "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36");
            httpClass.getMethod("setDefaultRequestProperties", Map.class).invoke(http, headers);

            Class<?> mediaItemClass = Class.forName("androidx.media3.common.MediaItem");
            Object item = mediaItemClass.getMethod("fromUri", String.class).invoke(null, url);
            Class<?> hlsClass = Class.forName("androidx.media3.exoplayer.hls.HlsMediaSource$Factory");
            Object hls = hlsClass.getConstructor(factoryInterface).newInstance(http);
            Object source = hlsClass.getMethod("createMediaSource", mediaItemClass).invoke(hls, item);

            Class<?> builderClass = Class.forName("androidx.media3.exoplayer.ExoPlayer$Builder");
            Object builder = builderClass.getConstructor(Context.class).newInstance(context);
            player = builderClass.getMethod("build").invoke(builder);
            Class<?> exoClass = Class.forName("androidx.media3.exoplayer.ExoPlayer");
            Class<?> playerClass = Class.forName("androidx.media3.common.Player");
            Class<?> listenerClass = Class.forName("androidx.media3.common.Player$Listener");
            ClassLoader loader = listenerClass.getClassLoader();
            Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{listenerClass},
                (proxy, method, args) -> {
                    if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                    if ("equals".equals(method.getName())) return proxy == args[0];
                    if ("toString".equals(method.getName())) return "TVRON direct HLS listener";
                    if ("onPlayerError".equals(method.getName())) onError.run();
                    return null;
                });
            exoClass.getMethod("addListener", listenerClass).invoke(player, listener);
            playerView.getClass().getMethod("setPlayer", playerClass).invoke(playerView, player);
            Class<?> mediaSourceClass = Class.forName("androidx.media3.exoplayer.source.MediaSource");
            exoClass.getMethod("setMediaSource", mediaSourceClass).invoke(player, source);
            exoClass.getMethod("prepare").invoke(player);
            exoClass.getMethod("setPlayWhenReady", boolean.class).invoke(player, true);
            return player;
        } catch (Exception error) {
            if (player != null) {
                try { player.getClass().getMethod("release").invoke(player); }
                catch (Exception ignored) { }
            }
            throw error;
        }
    }
}
