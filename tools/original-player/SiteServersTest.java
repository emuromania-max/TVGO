package com.tvrongo.app.ui;

import java.util.List;

/** Test JVM cu un embed sintetic: Sport Extra (2) si post cu 4 servere. */
public class SiteServersTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
    public static void main(String[] args) {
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

        // 2. extragerea URL-urilor directe din paginile site-ului (import „Sursa N”)
        String messy = "<script>var s={file:\"https://dokagents.site/live/2pro/mono.m3u8\"};" +
            "var a='https://akamed.site/proxy.php?id=x', b=\"https://x.example/stream.php?id=y\";" +
            "var bad = 'https://x.example/page.html';</script>";
        List<String> urls = SiteServers.extractStreamUrls(messy);
        check(urls.size() == 3, "trei URL-uri de stream gasite, pagina .html exclusa, obtinut=" + urls);
        check(urls.contains("https://dokagents.site/live/2pro/mono.m3u8"), "m3u8 extras");
        check(urls.contains("https://akamed.site/proxy.php?id=x"), "proxy.php extras");
        check(urls.contains("https://x.example/stream.php?id=y"), "stream.php extras");
        check(SiteServers.extractStreamUrls("https://a.example/a.m3u8 https://a.example/a.m3u8").size() == 1,
            "deduplicare");
        check(SiteServers.extractStreamUrls(null).isEmpty(), "html null");
        System.out.println("OK: descoperire site 2/4 servere, numere pastrate, codificare player.php, import URL-uri directe");
    }
}
