package es.myfamilytube.auto;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * Which lists are listened to (on the phone or YouTube's), to show the most listened as tabs.
 * Like the songs: each play counts less the longer ago it was (half after a month).
 */
final class ListPlays {
    private static final String PREFS = "list_plays";
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    static final class Entry {
        final String id;
        final String name;
        final double score;

        Entry(String id, String name, double score) {
            this.id = id;
            this.name = name;
            this.score = score;
        }
    }

    private ListPlays() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized void record(Context context, String id, String name) {
        if (id == null || name == null || name.isEmpty()) {
            return;
        }
        SharedPreferences prefs = prefs(context);
        try {
            JSONObject all = new JSONObject(prefs.getString("all", "{}"));
            JSONObject list = all.optJSONObject(id);
            if (list == null) {
                list = new JSONObject();
            }
            list.put("name", name).put("n", list.optInt("n") + 1).put("last", System.currentTimeMillis());
            all.put(id, list);
            prefs.edit().putString("all", all.toString()).apply();
        } catch (Exception e) {
            // not counted
        }
    }

    static synchronized void forget(Context context, String id) {
        SharedPreferences prefs = prefs(context);
        try {
            JSONObject all = new JSONObject(prefs.getString("all", "{}"));
            all.remove(id);
            prefs.edit().putString("all", all.toString()).apply();
        } catch (Exception e) {
            // nothing
        }
    }

    /** The most listened lists that still exist (a phone list may have been deleted). */
    static synchronized List<Entry> top(Context context, int max) {
        List<Entry> result = new ArrayList<>();
        long now = System.currentTimeMillis();
        try {
            JSONObject all = new JSONObject(prefs(context).getString("all", "{}"));
            for (Iterator<String> ids = all.keys(); ids.hasNext(); ) {
                String id = ids.next();
                JSONObject list = all.getJSONObject(id);
                String name = list.optString("name");
                if (id.startsWith("ll:")) {
                    name = LocalLists.name(context, id.substring(3)); // its name now (renamed?)
                    if (name == null) {
                        continue; // deleted
                    }
                }
                double days = Math.max(0, (now - list.optLong("last")) / (double) DAY_MS);
                result.add(new Entry(id, name, list.optInt("n") / (1 + days / 30)));
            }
        } catch (Exception e) {
            return result;
        }
        Collections.sort(result, (a, b) -> Double.compare(b.score, a.score));
        return result.subList(0, Math.min(max, result.size()));
    }
}
