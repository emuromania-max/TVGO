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
        System.out.println("OK: descoperire site 2/4 servere, numere pastrate, codificare player.php");
    }
}
