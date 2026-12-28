package es.myfamilytube.profiles;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Videos a kid tried to open and the parental control stopped. Stays on this device. */
public final class FamilyBlockedLog {
    private static final String PREFS = "family_blocked";
    private static final String KEY = "videos";
    private static final int MAX = 100;

    public static final class Entry {
        public long time;
        public String kid;
        public String videoId;
        public String title;
        public String author;
        public String reason;
    }

    private FamilyBlockedLog() {
    }

    /** Newest first. A video tried again by the same kid moves to the top. */
    static void add(Context context, String kid, String videoId, CharSequence title, CharSequence author, String reason) {
        JSONArray result = new JSONArray();
        try {
            JSONObject entry = new JSONObject();
            entry.put("time", System.currentTimeMillis());
            entry.put("kid", kid);
            entry.put("id", videoId != null ? videoId : "");
            entry.put("title", title != null ? title.toString() : "");
            entry.put("author", author != null ? author.toString() : "");
            entry.put("reason", reason);
            result.put(entry);

            JSONArray old = new JSONArray(prefs(context).getString(KEY, "[]"));
            for (int i = 0; i < old.length() && result.length() < MAX; i++) {
                JSONObject other = old.getJSONObject(i);
                boolean same = videoId != null && videoId.equals(other.optString("id")) && kid.equals(other.optString("kid"));
                if (!same) {
                    result.put(other);
                }
            }
        } catch (JSONException e) {
            // A damaged list starts again with this entry
        }
        prefs(context).edit().putString(KEY, result.toString()).apply();
    }

    public static List<Entry> list(Context context) {
        List<Entry> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs(context).getString(KEY, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject json = array.getJSONObject(i);
                Entry entry = new Entry();
                entry.time = json.optLong("time");
                entry.kid = json.optString("kid");
                entry.videoId = json.optString("id");
                entry.title = json.optString("title");
                entry.author = json.optString("author");
                entry.reason = json.optString("reason");
                result.add(entry);
            }
        } catch (JSONException e) {
            // Nothing to show
        }
        return result;
    }

    public static void clear(Context context) {
        prefs(context).edit().remove(KEY).apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
