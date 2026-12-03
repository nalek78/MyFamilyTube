package es.myfamilytube.auto;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Song lists kept only on this phone, with no Google account. Each list: a name and its songs
 * (video, title, artist and picture, so they can be shown without asking YouTube).
 */
public final class LocalLists {
    private static final String PREFS = "local_lists";
    private static final String KEY = "lists";
    private static final int MAX_SONGS = 1000;

    public static final class Entry {
        public final String id;
        public final String name;
        public final int size;
        public final String firstVideo;

        Entry(String id, String name, int size, String firstVideo) {
            this.id = id;
            this.name = name;
            this.size = size;
            this.firstVideo = firstVideo;
        }
    }

    private LocalLists() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static synchronized JSONArray read(Context context) {
        try {
            return new JSONArray(prefs(context).getString(KEY, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static synchronized void write(Context context, JSONArray lists) {
        prefs(context).edit().putString(KEY, lists.toString()).apply();
    }

    private static JSONObject find(JSONArray lists, String id) {
        for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.optJSONObject(i);
            if (list != null && list.optString("id").equals(id)) {
                return list;
            }
        }
        return null;
    }

    public static synchronized List<Entry> all(Context context) {
        List<Entry> result = new ArrayList<>();
        JSONArray lists = read(context);
        for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.optJSONObject(i);
            if (list == null) {
                continue;
            }
            JSONArray songs = list.optJSONArray("songs");
            String first = songs != null && songs.length() > 0 ? songs.optJSONObject(0).optString("v") : null;
            result.add(new Entry(list.optString("id"), shown(list.optString("name")), songs != null ? songs.length() : 0, first));
        }
        return result;
    }

    public static synchronized String name(Context context, String id) {
        JSONObject list = find(read(context), id);
        return list != null ? shown(list.optString("name")) : null;
    }

    /** «Mis favoritas» (made by the car's «Guardar») is shown in the app's language. */
    private static String shown(String name) {
        return CarMusicService.FAVOURITES.equals(name) ? L.t(name) : name;
    }

    /** The list with that name as it is kept (ignoring case), or null. */
    public static synchronized String idOf(Context context, String name) {
        JSONArray lists = read(context);
        for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.optJSONObject(i);
            if (list != null && list.optString("name").equalsIgnoreCase(name)) {
                return list.optString("id");
            }
        }
        return null;
    }

    public static synchronized String create(Context context, String name) {
        JSONArray lists = read(context);
        String id = UUID.randomUUID().toString().substring(0, 12);
        try {
            lists.put(new JSONObject().put("id", id).put("name", name).put("songs", new JSONArray()));
        } catch (Exception e) {
            return null;
        }
        write(context, lists);
        return id;
    }

    public static synchronized void rename(Context context, String id, String name) {
        JSONArray lists = read(context);
        JSONObject list = find(lists, id);
        if (list != null) {
            try {
                if (CarMusicService.FAVOURITES.equals(list.optString("name")) && L.t(CarMusicService.FAVOURITES).equals(name)) {
                    return; // the same name, only translated
                }
                list.put("name", name);
            } catch (Exception e) {
                return;
            }
            write(context, lists);
        }
    }

    public static synchronized void delete(Context context, String id) {
        JSONArray lists = read(context);
        JSONArray kept = new JSONArray();
        for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.optJSONObject(i);
            if (list != null && !list.optString("id").equals(id)) {
                kept.put(list);
            }
        }
        write(context, kept);
    }

    // ---------------------------------------------------------------- lists imported from Spotify

    /** The same Spotify song (artist and title, written however): to know it on the next import. */
    static String songKey(String artist, String title) {
        return MusicArt.normalize(artist) + "|" + MusicArt.normalize(title);
    }

    /** The list imported from that source («spotify:playlist:<id>», «csv:<name>»), or null. */
    public static synchronized String idBySource(Context context, String source) {
        if (source == null) {
            return null;
        }
        JSONArray lists = read(context);
        for (int i = 0; i < lists.length(); i++) {
            JSONObject list = lists.optJSONObject(i);
            if (list != null && source.equals(list.optString("source"))) {
                return list.optString("id");
            }
        }
        return null;
    }

    /** The Spotify link a list was imported from (to update it), or null. */
    public static synchronized String linkOf(Context context, String id) {
        JSONObject list = find(read(context), id);
        String link = list != null ? list.optString("link", "") : "";
        return link.isEmpty() ? null : link;
    }

    public static synchronized boolean isImported(Context context, String id) {
        JSONObject list = find(read(context), id);
        return list != null && !list.optString("source", "").isEmpty();
    }

    static synchronized void setSource(Context context, String id, String source, String link) {
        JSONArray lists = read(context);
        JSONObject list = find(lists, id);
        if (list == null) {
            return;
        }
        try {
            list.put("source", source);
            if (link != null) {
                list.put("link", link);
            }
        } catch (Exception e) {
            return;
        }
        write(context, lists);
    }

    /** The songs that came from Spotify, by their song key (with the video found for each). */
    static synchronized java.util.Map<String, JSONObject> imported(Context context, String id) {
        java.util.Map<String, JSONObject> result = new java.util.HashMap<>();
        JSONObject list = find(read(context), id);
        JSONArray songs = list != null ? list.optJSONArray("songs") : null;
        for (int i = 0; songs != null && i < songs.length(); i++) {
            JSONObject song = songs.optJSONObject(i);
            if (song != null && !song.optString("k", "").isEmpty()) {
                result.put(song.optString("k"), song);
            }
        }
        return result;
    }

    static JSONObject song(String videoId, String title, String artist, String image, String key) {
        try {
            return new JSONObject().put("v", videoId).put("t", title != null ? title : "").put("a", artist != null ? artist : "")
                    .put("i", image != null ? image : "").put("k", key);
        } catch (Exception e) {
            return null;
        }
    }

    /** Adds one imported song at the end (while a new list is being imported). */
    static synchronized void addImported(Context context, String id, JSONObject song) {
        JSONArray lists = read(context);
        JSONObject list = find(lists, id);
        if (list == null || song == null) {
            return;
        }
        JSONArray songs = list.optJSONArray("songs");
        if (songs == null) {
            songs = new JSONArray();
            try {
                list.put("songs", songs);
            } catch (Exception e) {
                return;
            }
        }
        for (int i = 0; i < songs.length(); i++) {
            if (song.optString("v").equals(songs.optJSONObject(i).optString("v"))) {
                return; // two Spotify songs gave the same video
            }
        }
        songs.put(song);
        write(context, lists);
    }

    /**
     * After updating from Spotify: its songs, in its order; then the songs added by hand in the
     * app (they have no song key), as they were.
     */
    static synchronized void replaceImported(Context context, String id, List<JSONObject> fromSpotify) {
        JSONArray lists = read(context);
        JSONObject list = find(lists, id);
        if (list == null) {
            return;
        }
        JSONArray old = list.optJSONArray("songs");
        JSONArray songs = new JSONArray();
        java.util.Set<String> videos = new java.util.HashSet<>();
        for (JSONObject song : fromSpotify) {
            if (song != null && videos.add(song.optString("v"))) {
                songs.put(song);
            }
        }
        for (int i = 0; old != null && i < old.length(); i++) {
            JSONObject song = old.optJSONObject(i);
            if (song != null && song.optString("k", "").isEmpty() && videos.add(song.optString("v"))) {
                songs.put(song);
            }
        }
        try {
            list.put("songs", songs);
        } catch (Exception e) {
            return;
        }
        write(context, lists);
    }

    public static synchronized boolean contains(Context context, String id, String videoId) {
        JSONObject list = find(read(context), id);
        JSONArray songs = list != null ? list.optJSONArray("songs") : null;
        if (songs == null) {
            return false;
        }
        for (int i = 0; i < songs.length(); i++) {
            JSONObject song = songs.optJSONObject(i);
            if (song != null && videoId.equals(song.optString("v"))) {
                return true;
            }
        }
        return false;
    }

    /** At the end of the list (if it isn't there already). */
    public static synchronized boolean add(Context context, String id, String videoId, String title, String artist, String image) {
        if (TextUtils.isEmpty(videoId)) {
            return false;
        }
        JSONArray lists = read(context);
        JSONObject list = find(lists, id);
        if (list == null) {
            return false;
        }
        try {
            JSONArray songs = list.optJSONArray("songs");
            if (songs == null) {
                songs = new JSONArray();
                list.put("songs", songs);
            }
            for (int i = 0; i < songs.length(); i++) {
                JSONObject song = songs.optJSONObject(i);
                if (song != null && videoId.equals(song.optString("v"))) {
                    return true;
                }
            }
            if (songs.length() >= MAX_SONGS) {
                return false;
            }
            songs.put(new JSONObject().put("v", videoId).put("t", title != null ? title : "")
                    .put("a", artist != null ? artist : "").put("i", image != null ? image : ""));
        } catch (Exception e) {
            return false;
        }
        write(context, lists);
        return true;
    }

    public static synchronized void remove(Context context, String id, String videoId) {
        JSONArray lists = read(context);
        JSONObject list = find(lists, id);
        JSONArray songs = list != null ? list.optJSONArray("songs") : null;
        if (songs == null) {
            return;
        }
        JSONArray kept = new JSONArray();
        for (int i = 0; i < songs.length(); i++) {
            JSONObject song = songs.optJSONObject(i);
            if (song != null && !videoId.equals(song.optString("v"))) {
                kept.put(song);
            }
        }
        try {
            list.put("songs", kept);
        } catch (Exception e) {
            return;
        }
        write(context, lists);
    }

    static synchronized List<Video> videos(Context context, String id) {
        List<Video> result = new ArrayList<>();
        JSONObject list = find(read(context), id);
        JSONArray songs = list != null ? list.optJSONArray("songs") : null;
        if (songs == null) {
            return result;
        }
        for (int i = 0; i < songs.length(); i++) {
            JSONObject song = songs.optJSONObject(i);
            if (song == null) {
                continue;
            }
            Video video = new Video();
            video.videoId = song.optString("v");
            video.title = song.optString("t");
            video.author = song.optString("a");
            String image = song.optString("i");
            video.cardImageUrl = !TextUtils.isEmpty(image) ? image : "https://i.ytimg.com/vi/" + video.videoId + "/hqdefault.jpg";
            result.add(video);
        }
        return result;
    }
}
