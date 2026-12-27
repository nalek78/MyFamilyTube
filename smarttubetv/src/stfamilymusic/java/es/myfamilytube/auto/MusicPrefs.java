package es.myfamilytube.auto;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * What you told the app you like (styles and artists), to recommend music from the first day,
 * before it has learnt from what you listen to (and without a Google account).
 */
public final class MusicPrefs {
    private static final String PREFS = "music_prefs";

    /** The styles offered (shown on the phone; searched in YouTube with «música»). */
    public static final String[] STYLES = {"Pop", "Rock", "Reggaetón", "Latino", "Flamenco", "Indie", "Electrónica", "Dance",
            "Hip hop", "Rap", "R&B", "Jazz", "Blues", "Clásica", "Metal", "Baladas", "Salsa", "Bachata", "Cumbia", "Country",
            "Soul", "Funk", "Años 80", "Años 90", "Años 2000", "Bandas sonoras", "Infantil", "Villancicos"};

    /**
     * The languages of the music (whatever the app's language): code, name (in Spanish, shown
     * translated) and what is searched in YouTube for songs in that language (in the language itself).
     * The first ones are offered directly; the rest under «Otros idiomas».
     */
    public static final String[][] LANGUAGES = {
            {"es", "Español", "canciones en español"},
            {"en", "Inglés", "english songs"},
            {"fr", "Francés", "chansons françaises"},
            {"de", "Alemán", "deutsche lieder"},
            {"it", "Italiano", "canzoni italiane"},
            {"pt", "Portugués", "músicas em português"},
            {"ca", "Catalán", "cançons en català"},
            {"gl", "Gallego", "cancións en galego"},
            {"eu", "Euskera", "euskal abestiak"},
            {"nl", "Neerlandés", "nederlandstalige liedjes"},
            {"sv", "Sueco", "svenska låtar"},
            {"no", "Noruego", "norske sanger"},
            {"da", "Danés", "danske sange"},
            {"fi", "Finés", "suomalaisia kappaleita"},
            {"pl", "Polaco", "polskie piosenki"},
            {"cs", "Checo", "české písničky"},
            {"ro", "Rumano", "muzică românească"},
            {"el", "Griego", "ελληνικά τραγούδια"},
            {"ru", "Ruso", "русские песни"},
            {"uk", "Ucraniano", "українські пісні"},
            {"tr", "Turco", "türkçe şarkılar"},
            {"ar", "Árabe", "أغاني عربية"},
            {"he", "Hebreo", "שירים בעברית"},
            {"hi", "Hindi", "hindi songs"},
            {"ja", "Japonés", "日本の曲"},
            {"ko", "Coreano", "k-pop 노래"},
            {"zh", "Chino", "中文歌曲"},
    };
    /** How many of LANGUAGES are offered directly (the main western ones). */
    public static final int MAIN_LANGUAGES = 6;

    /** «canciones en español» for «es» (null if unknown). */
    static String searchFor(String language) {
        for (String[] known : LANGUAGES) {
            if (known[0].equals(language)) {
                return known[2];
            }
        }
        return null;
    }

    public static List<String> languages(Context context) {
        List<String> result = split(prefs(context).getString("languages", ""));
        // before there was a choice of languages, Spanish came inside some styles
        for (String style : split(prefs(context).getString("styles", ""))) {
            if (style.endsWith(" español") && !result.contains("es")) {
                result.add("es");
            }
        }
        return result;
    }

    private MusicPrefs() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Already asked (answered or skipped). */
    public static boolean asked(Context context) {
        return prefs(context).getBoolean("asked", false);
    }

    public static void setAsked(Context context) {
        prefs(context).edit().putBoolean("asked", true).apply();
    }

    public static List<String> styles(Context context) {
        List<String> result = new ArrayList<>();
        for (String style : split(prefs(context).getString("styles", ""))) {
            String plain = style.endsWith(" español") ? style.substring(0, style.length() - " español".length()) : style;
            if (!result.contains(plain)) {
                result.add(plain); // «Pop español» (before) → «Pop» + the Spanish language
            }
        }
        return result;
    }

    public static List<String> artists(Context context) {
        return split(prefs(context).getString("artists", ""));
    }

    public static boolean isEmpty(Context context) {
        return styles(context).isEmpty() && artists(context).isEmpty() && languages(context).isEmpty();
    }

    public static void save(Context context, List<String> styles, List<String> languages, List<String> artists) {
        prefs(context).edit().putString("styles", TextUtils.join("\n", styles))
                .putString("languages", TextUtils.join("\n", languages))
                .putString("artists", TextUtils.join("\n", artists)).putBoolean("asked", true).apply();
    }

    /** «Rosalía, Coldplay y Melendi» → three artists. */
    public static List<String> parseArtists(String text) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        for (String part : text.split("[,;\\n]|\\s+y\\s+")) {
            String name = part.trim();
            if (!name.isEmpty() && !result.contains(name) && result.size() < 20) {
                result.add(name);
            }
        }
        return result;
    }

    private static List<String> split(String value) {
        List<String> result = new ArrayList<>();
        for (String part : value.split("\n")) {
            if (!part.trim().isEmpty()) {
                result.add(part.trim());
            }
        }
        return result;
    }
}
