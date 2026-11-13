package com.tvrongo.app.ui;

import java.util.List;

/** Test JVM pentru parsarea surselor suplimentare (fara Context). */
public class ExtraSourcesTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        String key = "https://tvron.me/pro-tv-hd-live";

        // 1. obiecte etichetate + URL-uri simple, in ordine
        String json = "{\"" + key + "\":[" +
            "{\"label\":\"Candidat 1 · akamed (netestat)\",\"url\":\"https://akamed.site/proxy.php?id=protv\"}," +
            "\"https://dokagents.site/live/protv/mono.m3u8\"," +
            "{\"l\":\"eticheta veche\",\"u\":\"https://vechi.example/x.m3u8\"}]}";
        List<ExtraSources.Entry> found = ExtraSources.parse(json, key);
        check(found.size() == 3, "trei surse pentru canal");
        check("Candidat 1 · akamed (netestat)".equals(found.get(0).label), "eticheta pastrata");
        check("https://akamed.site/proxy.php?id=protv".equals(found.get(0).url), "url pastrat");
        check(found.get(1).label.contains("dokagents.site"), "eticheta automata din gazda");
        check("https://vechi.example/x.m3u8".equals(found.get(2).url), "chei alternative l/u");
        check("eticheta veche".equals(found.get(2).label), "eticheta alternativa l");
        check(!found.get(0).user, "candidatii din APK nu sunt marcate user");

        // 2. marcare user pentru fisierul utilizatorului
        found = ExtraSources.parse(json, key, true);
        check(found.size() == 3 && found.get(2).user, "toate marcate user cand se cere");

        // 3. canal lipsa / fisier gol / fisier invalid
        check(ExtraSources.parse(json, "https://tvron.me/alt-canal").isEmpty(), "canal lipsa");
        check(ExtraSources.parse("", key).isEmpty(), "text gol");
        check(ExtraSources.parse(null, key).isEmpty(), "text null");
        check(ExtraSources.parse("{nu e json", key).isEmpty(), "json invalid nu arunca");
        check(ExtraSources.parse(json, null).isEmpty(), "cheie null");

        // 4. intrari fara URL sunt sarite
        String partial = "{\"" + key + "\":[{\"label\":\"fara url\"},{\"url\":\"  \"},\"https://ok.example/a.m3u8\"]}";
        found = ExtraSources.parse(partial, key);
        check(found.size() == 1 && "https://ok.example/a.m3u8".equals(found.get(0).url), "doar intrarile cu URL");

        // 5. eticheta automata pentru intrari fara nume
        String bare = "{\"" + key + "\":[{\"url\":\"https://x.example/live.m3u8\"}]}";
        found = ExtraSources.parse(bare, key);
        check(found.get(0).label.contains("x.example"), "eticheta automata");

        System.out.println("OK: surse suplimentare — etichete, marcare user, canale lipsa, json invalid");
    }
}
