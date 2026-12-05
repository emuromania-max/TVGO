package com.tvrongo.app.ui;

import java.util.List;

/** Test JVM cu un embed sintetic: Sport Extra (2) si post cu 4 servere. */
public class SiteServersTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
    public static void main(String[] args) throws Exception {
        String page = "<iframe src=\"https://tvron.me/embed_player.php?id=1256\"></iframe>";
        check("1256".equals(SiteServers.embedId(page)), "embed id");
        String sport = "<script>const serversData = [" +
            "{\"nr\":1,\"file\":\"primul+expirat==\"}," +
            "{\"nr\":2,\"file\":\"al-doilea+/valid==\"}];</script>";
        List<SiteServers.Option> found = SiteServers.parse(sport, "1256");
        check(found.size() == 2, "Sport Extra: doua servere, chiar daca primul nu merge");
        check(found.get(1).number == 2, "numarul 2 este pastrat");
        check(found.get(1).playerUrl().contains("al-doilea%2B%2Fvalid%3D%3D"), "f codificat");
        String four = "<script>let serversData=[" +
            "{\"file\":\"a\"},{\"number\":2,\"url\":\"b]x\"}," +
            "{\"nr\":3,\"src\":\"c\"},{\"nr\":4,\"file\":\"d\"}];</script>";
        found = SiteServers.parse(four, "99");
        check(found.size() == 4 && found.get(3).number == 4, "patru optiuni fara filtrare");
        check(SiteServers.parse("serversData=[{\"nr\":2,\"file\":\"ok\"}]", "2").size() == 1,
            "merge si fara punct si virgula");
        check(SiteServers.parse("serversData=[{\"nr\":1,\"file\":\"bad\"}," +
            "{\"nr\":1,\"file\":\"duplicate\"}]", "1").size() == 1, "deduplicare");
        check(SiteServers.parse("serversData=[{\"nr\":1,\"file\":\"x\"}]", "abc").isEmpty(),
            "id player invalid");
        String catalogJson = new String(java.nio.file.Files.readAllBytes(
            java.nio.file.Paths.get("app/src/main/assets/streams.json")), java.nio.charset.StandardCharsets.UTF_8);
        java.util.Map<String, List<String>> catalog = DirectHls.parseCatalog(catalogJson);
        String tvr1 = "https://tvron.me/ch-tvr-1-hd-live";
        check(DirectHls.lookupUrls(catalog, tvr1).size() == 4, "TVR 1 has four catalog servers");
        check(DirectHls.lookupUrls(catalog, tvr1 + "/").equals(DirectHls.lookupUrls(catalog, tvr1)), "trailing slash lookup");
        check(DirectHls.lookupUrls(catalog, "https://mirror.test/ch-tvr-1-hd-live").size() == 4, "mirror slug lookup");
        check(DirectHls.lookupUrls(catalog, "https://tvron.me/no-such-channel").isEmpty(), "unknown channel");
        check("https://www.voyo.ro".equals(DirectHls.headersForUrl("https://cdn.cra.cz/live.m3u8", null).get("Origin")), "voyo headers");
        check("https://rundle.tv/".equals(DirectHls.headersForUrl("https://rundle.tv/proxy5.php", null).get("Referer")), "rundle headers");
        check("https://tvron.me/channel".equals(DirectHls.headersForUrl("https://x.dokagents.site/live", "https://tvron.me/channel").get("Referer")), "page referer");
        check(DirectHls.headersForUrl(null, null).containsKey("User-Agent"), "default user agent");
        check(!DirectHls.isProgressiveStream("https://example.org/live.M3U8?x=1"), "HLS");
        check(!DirectHls.isProgressiveStream("https://rundle.tv/proxy5.php?id=x"), "proxy HLS");
        check(DirectHls.isProgressiveStream("http://example.org/channel?token=x"), "progressive");
        check(!DirectHls.isProgressiveStream(null), "null stream");
        LocalHlsProxy proxy = LocalHlsProxy.get();
        check(proxy.start() > 0, "proxy starts");
        String rewritten = new String(proxy.rewritePlaylist(
            "#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-KEY:METHOD=AES-128,URI=\"../key.bin\"\nsegment.ts\n#EXT-X-ENDLIST\n",
            java.util.Collections.emptyMap(), "https://example.org/live/list.m3u8"), java.nio.charset.StandardCharsets.UTF_8);
        check(!rewritten.contains("#EXT-X-ENDLIST") && !rewritten.contains("#EXT-X-PLAYLIST-TYPE:VOD"), "live playlist");
        check(rewritten.contains("/key?u=https%3A%2F%2Fexample.org%2Fkey.bin"), "relative key proxied");
        check(rewritten.contains("/seg.ts?u=https%3A%2F%2Fexample.org%2Flive%2Fsegment.ts"), "segment proxied");
        check("http://cdn.example.org/a".equals(LocalHlsProxy.resolveUrl("//cdn.example.org/a", "http://example.org/live.m3u8")), "protocol-relative URL");
        System.out.println("OK: SiteServers, DirectHls headers/types, LocalHlsProxy playlist rewriting");
    }
}
