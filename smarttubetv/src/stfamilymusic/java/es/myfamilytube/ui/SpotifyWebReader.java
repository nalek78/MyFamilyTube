package es.myfamilytube.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import es.myfamilytube.FamilyDiagnostics;

/**
 * Reads a whole Spotify list the way a browser does (the embed page only gives 100 songs): the
 * list's own page is opened in a hidden web page, which gets the songs from Spotify bit by bit
 * as it scrolls. They are taken two ways and the one with more is used:
 * - the answers Spotify's page receives (its fetch() is watched from the start of the page);
 * - the rows shown on the page, while it is scrolled to the end.
 */
final class SpotifyWebReader {
    interface Done {
        /** The list's name and its songs (JSON: [{title, artist, durationMs}]), or null if nothing could be read. */
        void onRead(String name, JSONArray tracks);
    }

    interface Progress {
        void onCount(int count, int total);
    }

    private static final long MAX_MS = 4 * 60_000;
    private static final String DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    /** Watches what Spotify's page receives (written so it runs before the page's own scripts). */
    private static final String HOOK = "(function(){if(window.__zigo)return;window.__zigo=1;"
            + "var of=window.fetch;window.fetch=function(){var a=arguments;return of.apply(this,a).then(function(r){"
            + "try{var u=(a[0]&&a[0].url)||String(a[0]);if(u.indexOf('pathfinder')>=0||u.indexOf('/playlists/')>=0){"
            + "r.clone().text().then(function(t){try{ZigoBridge.data(t)}catch(e){}})}}catch(e){}return r})};})();";

    /** Scrolls the page's list a step and sends the rows it shows. */
    private static final String SCROLL = "(function(){"
            + "var best=null,h=0;document.querySelectorAll('div,main,section').forEach(function(e){"
            + "if(e.scrollHeight>e.clientHeight+50&&e.clientHeight>200&&e.scrollHeight>h){var s=getComputedStyle(e).overflowY;"
            + "if(s=='auto'||s=='scroll'||e.hasAttribute('data-overlayscrollbars-viewport')){best=e;h=e.scrollHeight}}});"
            + "var rows=[];document.querySelectorAll('[data-testid=\"tracklist-row\"]').forEach(function(r){"
            + "var p=r.closest('[aria-rowindex]');var i=p?parseInt(p.getAttribute('aria-rowindex')):-1;"
            + "var t=r.querySelector('a[data-testid=\"internal-track-link\"] div')||r.querySelector('a[href*=\"/track/\"]');"
            + "var ar=r.querySelector('a[href*=\"/artist/\"]');var d=r.querySelector('[data-encore-id=\"text\"]:last-child');"
            + "if(t)rows.push({i:i,title:t.textContent,artist:ar?ar.textContent:''})});"
            + "var end=true;if(best){var before=best.scrollTop;best.scrollTop=before+best.clientHeight*0.8;end=best.scrollTop<=before+2}"
            + "else{var y=window.scrollY;window.scrollBy(0,window.innerHeight*0.8);end=window.scrollY<=y+2}"
            + "var name=document.querySelector('h1');"
            + "ZigoBridge.rows(JSON.stringify({rows:rows,end:end,name:name?name.textContent:''}))})();";

    private final Activity mActivity;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Map<String, JSONObject> mFromData = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<Integer, JSONObject> mFromRows = Collections.synchronizedMap(new java.util.TreeMap<>());
    private volatile String mName;
    private volatile int mTotal;
    private WebView mWeb;
    private Done mDone;
    private Progress mProgress;
    private long mStartedAt;
    private int mStillAtEnd;
    private int mLastCount;
    private boolean mFinished;

    SpotifyWebReader(Activity activity) {
        mActivity = activity;
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    void read(String playlistOrAlbumUrl, Progress progress, Done done) {
        mDone = done;
        mProgress = progress;
        mStartedAt = SystemClock.elapsedRealtime();
        String page = playlistOrAlbumUrl.replace("/embed/", "/");
        try {
            mWeb = new WebView(mActivity);
        } catch (Throwable e) { // no WebView on this phone
            log("sin navegador interno: " + e);
            finish();
            return;
        }
        WebSettings settings = mWeb.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUserAgentString(DESKTOP); // the full web player (the mobile one sends to the app)
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(false);
        settings.setBlockNetworkImage(true); // pictures aren't needed: faster and less data
        CookieManager.getInstance().setAcceptCookie(true);
        mWeb.addJavascriptInterface(new Bridge(), "ZigoBridge");
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(mWeb, HOOK, Collections.singleton("*"));
        }
        mWeb.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                view.evaluateJavascript(HOOK, null); // in case the feature above isn't there
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                mHandler.postDelayed(SpotifyWebReader.this::step, 2500);
            }
        });
        // hidden, but with a desktop-like size so the page lays out (and loads) like in a computer
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(1280, 2400);
        mWeb.setLayoutParams(params);
        mWeb.setAlpha(0.01f); // shown (so it works at full speed) but behind the app and out of sight
        mWeb.setTranslationX(-5000);
        ((ViewGroup) mActivity.findViewById(android.R.id.content)).addView(mWeb, 0);
        mWeb.loadUrl(page);
        mHandler.postDelayed(this::finish, MAX_MS);
    }

    void cancel() {
        mDone = null;
        finish();
    }

    private void step() {
        if (mFinished || mWeb == null) {
            return;
        }
        mWeb.evaluateJavascript(SCROLL, null);
        mHandler.postDelayed(this::step, 700);
    }

    private int count() {
        return Math.max(mFromData.size(), mFromRows.size());
    }

    private void checkEnd(boolean atEnd) {
        int count = count();
        if (mProgress != null) {
            mProgress.onCount(count, mTotal);
        }
        if (mTotal > 0 && mFromData.size() >= mTotal) {
            finish();
            return;
        }
        if (atEnd && count == mLastCount) {
            if (++mStillAtEnd >= 6) { // at the end for a few seconds and nothing new
                finish();
            }
        } else {
            mStillAtEnd = 0;
        }
        mLastCount = count;
    }

    private void finish() {
        if (mFinished) {
            return;
        }
        mFinished = true;
        mHandler.removeCallbacksAndMessages(null);
        if (mWeb != null) {
            ViewGroup parent = (ViewGroup) mWeb.getParent();
            if (parent != null) {
                parent.removeView(mWeb);
            }
            mWeb.destroy();
            mWeb = null;
        }
        JSONArray tracks = new JSONArray();
        synchronized (mFromData) {
            synchronized (mFromRows) {
                for (JSONObject track : (mFromData.size() >= mFromRows.size() ? mFromData.values() : mFromRows.values())) {
                    tracks.put(track);
                }
            }
        }
        log("leídas " + tracks.length() + " (datos " + mFromData.size() + ", filas " + mFromRows.size() + ", total " + mTotal
                + ") en " + (SystemClock.elapsedRealtime() - mStartedAt) / 1000 + " s");
        Done done = mDone;
        mDone = null;
        if (done != null) {
            done.onRead(mName, tracks.length() > 0 ? tracks : null);
        }
    }

    private void log(String text) {
        FamilyDiagnostics.instance(mActivity).log("Spotify web: " + text);
    }

    /** Takes the songs from any JSON Spotify's page received (playlist or album). */
    private void takeData(String text) {
        try {
            JSONObject root = new JSONObject(text);
            JSONObject data = root.optJSONObject("data");
            if (data == null) {
                return;
            }
            JSONObject list = data.optJSONObject("playlistV2");
            if (list == null) {
                list = data.optJSONObject("albumUnion");
            }
            if (list == null) {
                return;
            }
            if (list.has("name") && mName == null) {
                mName = list.optString("name");
            }
            JSONObject content = list.optJSONObject("content");
            if (content == null) {
                content = list.optJSONObject("tracksV2"); // albums
            }
            if (content == null) {
                content = list.optJSONObject("tracks");
            }
            if (content == null) {
                return;
            }
            if (content.optInt("totalCount") > 0) {
                mTotal = content.optInt("totalCount");
            }
            JSONArray items = content.optJSONArray("items");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                JSONObject track = item == null ? null : item.optJSONObject("itemV2") != null
                        ? item.optJSONObject("itemV2").optJSONObject("data") : item.optJSONObject("track");
                if (track == null || track.optString("name").isEmpty()) {
                    continue;
                }
                String artist = "";
                JSONObject artists = track.optJSONObject("artists");
                JSONArray artistItems = artists != null ? artists.optJSONArray("items") : null;
                if (artistItems != null && artistItems.length() > 0) {
                    JSONObject profile = artistItems.optJSONObject(0).optJSONObject("profile");
                    artist = profile != null ? profile.optString("name") : "";
                }
                long ms = 0;
                JSONObject duration = track.optJSONObject("trackDuration");
                if (duration == null) {
                    duration = track.optJSONObject("duration");
                }
                if (duration != null) {
                    ms = duration.optLong("totalMilliseconds");
                }
                String key = track.optString("uri", track.optString("name") + "|" + artist);
                mFromData.put(key, new JSONObject().put("title", track.optString("name")).put("artist", artist).put("durationMs", ms));
            }
        } catch (Exception e) {
            // not a list answer
        }
    }

    private final class Bridge {
        @JavascriptInterface
        public void data(String text) {
            takeData(text);
        }

        @JavascriptInterface
        public void rows(String text) {
            boolean end = true;
            try {
                JSONObject page = new JSONObject(text);
                end = page.optBoolean("end");
                if (mName == null && !page.optString("name").isEmpty()) {
                    mName = page.optString("name");
                }
                JSONArray rows = page.optJSONArray("rows");
                for (int i = 0; rows != null && i < rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    int index = row.optInt("i", -1);
                    String title = row.optString("title").trim();
                    if (index >= 0 && !title.isEmpty()) {
                        mFromRows.put(index, new JSONObject().put("title", title).put("artist", row.optString("artist").trim())
                                .put("durationMs", 0));
                    }
                }
            } catch (Exception e) {
                // ignore this step
            }
            boolean atEnd = end;
            mHandler.post(() -> checkEnd(atEnd));
        }
    }
}
