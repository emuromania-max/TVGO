package com.tvrongo.app.ui;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Calendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only reports a programme when a schedule contains a bounded current slot. */
final class TvGuide {
    private static final Pattern TIME = Pattern.compile("\\b([01]\\d|2[0-3]):([0-5]\\d)\\b");
    private static final String[] MARKERS = {"programsData", "programList", "\"programs\"", "var programs", "programs ="};
    private static final String[] TITLES = {"title", "name", "nume", "program", "show", "emisiune"};
    private static final String[] STARTS = {"start", "start_time", "startTime", "hour", "ora", "time", "begin"};
    private static final String[] ENDS = {"end", "end_time", "endTime", "stop"};
    private TvGuide() {}

    static String now(String html, int minute) {
        if (html == null || minute < 0 || minute >= 1440) return null;
        for (String marker : MARKERS) {
            int pos = html.indexOf(marker);
            if (pos < 0) continue;
            int start = html.indexOf('[', pos + marker.length());
            if (start < 0) continue;
            String json = SiteServers.balancedArray(html, start);
            if (json == null) continue;
            try {
                JSONArray array = new JSONArray(json);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.optJSONObject(i);
                    if (obj == null) continue;
                    String title = field(obj, TITLES);
                    int from = minutes(field(obj, STARTS));
                    int to = minutes(field(obj, ENDS));
                    if (to < 0 && i + 1 < array.length()) {
                        JSONObject next = array.optJSONObject(i + 1);
                        if (next != null) to = minutes(field(next, STARTS));
                    }
                    if (title.isEmpty() || from < 0 || to < 0 || from == to) continue;
                    boolean active = from < to ? minute >= from && minute < to : minute >= from || minute < to;
                    if (active) return title;
                }
            } catch (Exception ignored) { }
        }
        // Fallback for identifiable schedule rows with both start and end.
        Pattern rowPattern = Pattern.compile("(?is)<(?:li|tr|div)\\b[^>]*class=[\"'][^\"']*(?:schedule|program|epg)[^\"']*[\"'][^>]*>(.{0,1200}?)</(?:li|tr|div)>");
        Matcher rows = rowPattern.matcher(html);
        while (rows.find()) {
            String text = rows.group(1).replaceAll("<[^>]+>", " ").replace("&amp;", "&")
                .replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
            Matcher times = TIME.matcher(text);
            if (!times.find()) continue;
            int from = Integer.parseInt(times.group(1))*60 + Integer.parseInt(times.group(2));
            if (!times.find()) continue;
            int to = Integer.parseInt(times.group(1))*60 + Integer.parseInt(times.group(2));
            if (from == to) continue;
            boolean active = from < to ? minute >= from && minute < to : minute >= from || minute < to;
            String title = TIME.matcher(text).replaceAll(" ").replaceAll("\\s+", " ").replaceAll("^[\\s|:–—-]+|[\\s|:–—-]+$", "");
            if (active && !title.isEmpty() && title.length() <= 160) return title;
        }
        return null;
    }

    static int currentMinute() {
        Calendar now = Calendar.getInstance();
        return now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
    }

    private static String field(JSONObject obj, String[] names) {
        for (String key : names) {
            String value = obj.optString(key, "").trim();
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static int minutes(String text) {
        Matcher match = TIME.matcher(text);
        return match.find() ? Integer.parseInt(match.group(1)) * 60 + Integer.parseInt(match.group(2)) : -1;
    }
}
