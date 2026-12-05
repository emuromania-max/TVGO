package com.tvrongo.app.ui;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class TvTests {
    private static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }
    public static void main(String[] args) throws Exception {
        String guide = "var programsData=[{\"start\":\"10:00\",\"end\":\"11:00\",\"title\":\"Jurnal\"}," +
            "{\"start\":\"11:00\",\"end\":\"12:00\",\"title\":\"Film\"}];";
        check("Jurnal".equals(TvGuide.now(guide, 10*60+30)), "current show");
        check("Film".equals(TvGuide.now(guide, 11*60)), "boundary");
        check(TvGuide.now(guide, 12*60) == null, "no guessed programme");
        check(TvGuide.now("broken", 100) == null, "no schedule");
        check("Știri".equals(TvGuide.now("<li class='schedule-row'>10:00 - 11:00 <b>Știri</b></li>", 630)), "HTML schedule row");
        check(TvGuide.now("<li class='news'>10:00 - 11:00 Article</li>", 630) == null, "ignore arbitrary page times");
        String night = "programsData=[{\"start\":\"23:00\",\"end\":\"01:00\",\"title\":\"Noapte\"}]";
        check("Noapte".equals(TvGuide.now(night, 30)), "overnight slot");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/live", e -> {
            byte[] body = "#EXTM3U\n#EXTINF:4,\na.ts\n".getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, body.length); e.getResponseBody().write(body); e.close();
        });
        server.createContext("/ts", e -> {
            byte[] body = new byte[] {0x47, 0x00, 0x01};
            e.sendResponseHeaders(200, body.length); e.getResponseBody().write(body); e.close();
        });
        server.createContext("/html", e -> {
            byte[] body = "<html>Access denied</html>".getBytes(StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, body.length); e.getResponseBody().write(body); e.close();
        });
        server.createContext("/fail", e -> { e.sendResponseHeaders(403, -1); e.close(); });
        server.createContext("/redirect", e -> { e.getResponseHeaders().add("Location", "/live"); e.sendResponseHeaders(302, -1); e.close(); });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            check(TvSources.responds(base + "/live", "https://tvron.me/", true), "valid HLS");
            check(TvSources.responds(base + "/redirect", "https://tvron.me/", true), "redirect");
            check(TvSources.responds(base + "/ts", "https://tvron.me/", true), "MPEG-TS");
            check(!TvSources.responds(base + "/html", "", true), "reject HTML");
            check(!TvSources.responds(base + "/fail", "", true), "reject 403");
            check(!TvSources.responds(base + "/live", "", false), "block local upstreams");
            check(!TvSources.responds("file:///etc/passwd", "", true), "only HTTP");
        } finally { server.stop(0); }
        System.out.println("OK: TV schedule parsing, HLS probing, redirects and network safety");
    }
}
