package es.myfamilytube.auto;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a Spotify list without a Spotify account or its API:
 * - from a link to a public playlist or album: the page Spotify gives to show it inside other
 *   websites (open.spotify.com/embed/…) carries the songs' titles and artists;
 * - from a CSV file exported with Exportify (or TuneMyMusic and the like): columns «Track Name»
 *   and «Artist Name(s)».
 * The songs are then looked for in YouTube by the music service.
 */
public final class SpotifyImport {
    public static final class Track {
        public final String title;
        public final String artist;
        public final long durationMs;

        Track(String title, String artist, long durationMs) {
            this.title = title;
            this.artist = artist;
            this.durationMs = durationMs;
        }
    }

    public static final class Result {
        public final String name;
        public final List<Track> tracks;

        Result(String name, List<Track> tracks) {
            this.name = name;
            this.tracks = tracks;
        }
    }

    private static final Pattern LINK = Pattern.compile(
            "open\\.spotify\\.com/(?:intl-[a-z]+/)?(?:embed/)?(playlist|album)/([A-Za-z0-9]{10,})");
    private static final String BROWSER = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36";
    private static final int MAX_TRACKS = 2000;
    /** Spotify's embed page only carries the first 100 songs of a list. */
    public static final int LINK_LIMIT = 100;

    private SpotifyImport() {
    }

    /** A Spotify list or album link in the text (a shared message carries more words), or null. */
    public static String findLink(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = LINK.matcher(text);
        return matcher.find() ? "https://open.spotify.com/embed/" + matcher.group(1) + "/" + matcher.group(2) : null;
    }

    /** Where a list comes from, to find it again on the next import: «spotify:playlist:<id>». */
    public static String sourceOfLink(String link) {
        Matcher matcher = link != null ? LINK.matcher(link) : null;
        return matcher != null && matcher.find() ? "spotify:" + matcher.group(1) + ":" + matcher.group(2) : null;
    }

    public static String sourceOfFile(String name) {
        return "csv:" + (name != null ? name.trim().toLowerCase(Locale.ROOT) : "");
    }

    /** Reads the public list or album. Throws with a message that can be shown if it can't. */
    static Result fromLink(String link) throws Exception {
        String embed = findLink(link);
        if (embed == null) {
            throw new Exception("not a link");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(embed).openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", BROWSER);
        connection.setRequestProperty("Accept-Language", "es-ES,es;q=0.9,en;q=0.8");
        String html;
        try {
            int code = connection.getResponseCode();
            if (code == 404) {
                throw new Exception("not found");
            }
            if (code != 200) {
                throw new Exception("spotify " + code);
            }
            html = read(connection.getInputStream());
        } finally {
            connection.disconnect();
        }
        int start = html.indexOf("id=\"__NEXT_DATA__\"");
        if (start < 0) {
            throw new Exception("no data");
        }
        start = html.indexOf('>', start) + 1;
        int end = html.indexOf("</script>", start);
        JSONObject root = new JSONObject(html.substring(start, end));
        // usually props.pageProps.state.data.entity; looked for anywhere, in case Spotify moves it
        JSONObject entity = withTrackList(root, 0);
        if (entity == null) {
            throw new Exception("no songs");
        }
        String name = entity.optString("name", entity.optString("title", "Spotify"));
        JSONArray list = entity.optJSONArray("trackList");
        List<Track> tracks = new ArrayList<>();
        if (list != null) {
            for (int i = 0; i < list.length() && tracks.size() < MAX_TRACKS; i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String title = item.optString("title");
                String artist = item.optString("subtitle").replace(' ', ' ');
                if (!TextUtils.isEmpty(title)) {
                    tracks.add(new Track(title, firstArtist(artist), item.optLong("duration")));
                }
            }
        }
        return new Result(name, tracks);
    }

    /** The first object that has a «trackList». */
    private static JSONObject withTrackList(Object node, int depth) {
        if (depth > 12) {
            return null;
        }
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            if (object.optJSONArray("trackList") != null) {
                return object;
            }
            for (java.util.Iterator<String> keys = object.keys(); keys.hasNext(); ) {
                JSONObject found = withTrackList(object.opt(keys.next()), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                JSONObject found = withTrackList(array.opt(i), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Songs already read (the whole list, from the web page): [{title, artist, durationMs}]. */
    public static Result fromJson(String name, String json) throws Exception {
        JSONArray array = new JSONArray(json);
        List<Track> tracks = new ArrayList<>();
        for (int i = 0; i < array.length() && tracks.size() < MAX_TRACKS; i++) {
            JSONObject item = array.getJSONObject(i);
            if (!item.optString("title").isEmpty()) {
                tracks.add(new Track(item.optString("title"), firstArtist(item.optString("artist")), item.optLong("durationMs")));
            }
        }
        return new Result(TextUtils.isEmpty(name) ? "Spotify" : name, tracks);
    }

    /** Exportify / TuneMyMusic / Soundiiz CSV: finds the title and artist columns by their names. */
    public static Result fromCsv(String name, String csv) throws Exception {
        List<List<String>> rows = parseCsv(csv);
        if (rows.isEmpty()) {
            throw new Exception("empty");
        }
        List<String> header = rows.get(0);
        int title = -1;
        int artist = -1;
        int duration = -1;
        int playlist = -1;
        for (int i = 0; i < header.size(); i++) {
            String column = header.get(i).toLowerCase(Locale.ROOT).trim();
            if (title < 0 && (column.equals("track name") || column.equals("track_name") || column.equals("title")
                    || column.equals("name") || column.equals("track") || column.equals("song"))) {
                title = i;
            } else if (artist < 0 && column.startsWith("artist")) {
                artist = i;
            } else if (duration < 0 && column.startsWith("duration") && column.contains("ms")) {
                duration = i;
            } else if (playlist < 0 && (column.equals("playlist name") || column.equals("playlist"))) {
                playlist = i;
            }
        }
        if (title < 0 || artist < 0) {
            throw new Exception("columns");
        }
        List<Track> tracks = new ArrayList<>();
        String listName = name;
        for (int r = 1; r < rows.size() && tracks.size() < MAX_TRACKS; r++) {
            List<String> row = rows.get(r);
            if (row.size() <= Math.max(title, artist)) {
                continue;
            }
            String songTitle = row.get(title).trim();
            if (songTitle.isEmpty()) {
                continue;
            }
            long ms = 0;
            if (duration >= 0 && duration < row.size()) {
                try {
                    ms = Long.parseLong(row.get(duration).trim());
                } catch (NumberFormatException e) {
                    ms = 0;
                }
            }
            if (playlist >= 0 && playlist < row.size() && !row.get(playlist).trim().isEmpty() && r == 1) {
                listName = row.get(playlist).trim();
            }
            tracks.add(new Track(songTitle, firstArtist(row.get(artist)), ms));
        }
        return new Result(listName, tracks);
    }

    /** «Bad Bunny, Jhay Cortez» / «Bad Bunny;Jhay Cortez» → the first one (the best for searching). */
    private static String firstArtist(String artists) {
        if (artists == null) {
            return "";
        }
        String first = artists.split("[,;]|\\s+&\\s+|\\s+feat\\.?\\s+", 2)[0];
        return first.trim();
    }

    private static List<List<String>> parseCsv(String text) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        // the separator: comma, or semicolon (spreadsheets in Spanish)
        int firstLineEnd = text.indexOf('\n');
        String firstLine = firstLineEnd > 0 ? text.substring(0, firstLineEnd) : text;
        char separator = count(firstLine, ';') > count(firstLine, ',') ? ';' : ',';
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == separator) {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(field.toString());
                field.setLength(0);
                if (!(row.size() == 1 && row.get(0).isEmpty())) {
                    rows.add(row);
                }
                row = new ArrayList<>();
            } else if (c != '﻿') {
                field.append(c);
            }
        }
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(field.toString());
            rows.add(row);
        }
        return rows;
    }

    private static int count(String text, char c) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toString("UTF-8");
        }
    }
}
