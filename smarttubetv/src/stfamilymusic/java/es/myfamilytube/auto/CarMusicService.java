package es.myfamilytube.auto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.media.MediaBrowserServiceCompat;

import com.google.android.exoplayer2.Player;
import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.SearchOptions;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.misc.ContentGate;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

import es.myfamilytube.profiles.FamilyAccounts;
import es.myfamilytube.profiles.FamilyProfile;
import es.myfamilytube.profiles.FamilyProfiles;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

/**
 * My Family Music in Android Auto and on the phone, like a music app: «Para ti» and tabs chosen
 * from what the profile listens to (an artist, a kind of music, an album), voice search, the
 * steering wheel buttons and, when a list ends, similar songs. Only the sound is played, with the parental
 * control of the profile chosen on the phone.
 */
public class CarMusicService extends MediaBrowserServiceCompat implements CarPlayer.Listener {
    private static final String ROOT = "root";
    private static final String TAB_FOR_YOU = "tab:foryou";
    private static final String TAB_HOME = "tab:home";
    private static final String TAB_LISTS = "tab:lists";
    private static final String TAB_RECENT = "tab:recent";
    private static final String TAB_CHANNELS = "tab:channels";
    private static final String PLAYLIST = "pl:";
    /** A list kept only on the phone (LocalLists). */
    private static final String LOCAL_LIST = "ll:";
    private static final String CHANNEL = "ch:";
    private static final String VIDEO = "v:";
    private static final String SEARCH = "search:";
    private static final String SEARCH_ARTIST = "searchArtist:";
    private static final String SEARCH_ALBUM = "searchAlbum:";
    /** What to search for (extra of a search): "song" (default), "artist" or "album". */
    public static final String EXTRA_SEARCH_KIND = "es.myfamilymusic.SEARCH_KIND";
    private static final String ARTIST = "art:";
    private static final String GENRE = "gen:";
    private static final String ALBUM = "alb:";
    private static final String MIX = "mix:";
    private static final String HIDDEN_LISTS = "hidden:lists";
    /** From the phone (long press on a list): it isn't music / it is music. */
    public static final String ACTION_HIDE_LIST = "es.myfamilymusic.HIDE_LIST";
    public static final String ACTION_SHOW_LIST = "es.myfamilymusic.SHOW_LIST";
    public static final String EXTRA_PLAYLIST = "playlist";
    /** From the phone: lists were created or changed on YouTube (load them again). */
    public static final String ACTION_LISTS_CHANGED = "es.myfamilymusic.LISTS_CHANGED";
    /** The phone: you changed the styles and artists you like. */
    public static final String ACTION_PREFS_CHANGED = "es.myfamilymusic.PREFS_CHANGED";
    /** The phone: another language was chosen (everything is made again). */
    public static final String ACTION_LANGUAGE_CHANGED = "es.myfamilymusic.LANGUAGE_CHANGED";
    /** The phone: import a Spotify list (extra «link», or «csv» with «name»). */
    public static final String ACTION_IMPORT_SPOTIFY = "es.myfamilymusic.IMPORT_SPOTIFY";
    /** To the phone, while importing: «state» progress / done / error, «done», «total», «found», «name», «missing». */
    public static final String EVENT_IMPORT = "es.myfamilymusic.IMPORT";
    /** From the phone: a list was created here (it is music); extra: its name. */
    public static final String ACTION_LIST_CREATED = "es.myfamilymusic.LIST_CREATED";
    public static final String EXTRA_NAME = "name";
    /** From the phone: a song out of what was listened to / never recommended again; extra: its id. */
    public static final String ACTION_FORGET_SONG = "es.myfamilymusic.FORGET_SONG";
    public static final String ACTION_HIDE_SONG = "es.myfamilymusic.HIDE_SONG";
    public static final String EXTRA_VIDEO = "video";
    /** Car button: the song playing goes to «Mis favoritas» (the list is created the first time). */
    private static final String ACTION_SAVE_SONG = "es.myfamilymusic.SAVE_SONG";
    /** From the phone: this song right after the one playing now; extra «mediaId» (as in the lists). */
    public static final String ACTION_PLAY_NEXT = "es.myfamilymusic.PLAY_NEXT";
    public static final String EXTRA_MEDIA_ID = "mediaId";
    private static final String ACTION_SHUFFLE = "es.myfamilymusic.SHUFFLE";
    static final String FAVOURITES = "Mis favoritas";

    private static final String STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED";
    private static final String STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
    private static final String STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
    private static final String STYLE_GROUP = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT";
    private static final String SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED";
    private static final int STYLE_LIST = 1;
    private static final int STYLE_GRID = 2;

    private static final int MAX_ITEMS = 80;
    private static final int MAX_PER_SHELF = 12;
    private static final int MAX_SCREEN = 160;
    private static final int MAX_TABS = 4;
    private static final long TABS_MS = 3 * 60 * 60 * 1000;
    private static final long MAX_SONG_MS = 15 * 60 * 1000;
    private static final long CACHE_MS = 10 * 60 * 1000;
    private static final String CHANNEL_ID = "car_playback";
    private static final int NOTIFICATION_ID = 4810;

    private static CarMusicService sInstance;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private MediaSessionCompat mSession;
    private CarPlayer mPlayer;
    private final List<Disposable> mActions = new ArrayList<>();

    /** Browse results already loaded (Android Auto asks again and again). */
    private final Map<String, List<MediaItem>> mChildren = new HashMap<>();
    private final Map<String, Long> mChildrenTime = new HashMap<>();
    /** The videos of each list: the queue when you play one of them. */
    private final Map<String, List<Video>> mLists = new HashMap<>();
    /** Playlists and channels seen, to open them. */
    private final Map<String, Video> mFolders = new HashMap<>();

    private boolean mForeground;
    private int mSkipsInARow;
    private long mLastTickMs;
    private String mError;
    /** The tabs chosen from what the profile listens to (they don't change while driving). */
    private List<MediaItem> mTabs;
    private long mTabsTime;

    // ---------------------------------------------------------------- the video on the phone

    /** Size of the video picture, to draw it without stretching. */
    public interface VideoSize {
        void onVideoSize(int width, int height, float pixelRatio);
    }

    private long mPendingSeekMs = -1;
    /** Play or pause wanted once the engine has loaded the song (it starts it on its own). */
    private Boolean mPendingPlay;

    /** The phone's full player: where to draw the picture (null when it isn't shown). */
    public static void setVideoView(android.view.TextureView view, VideoSize size) {
        CarMusicService service = sInstance;
        if (service != null && service.mPlayer != null) {
            service.mPlayer.setVideoView(view, size == null ? null : size::onVideoSize);
        }
    }

    /** «Vídeo» / «Canción» on the phone. Android Auto never shows the picture. */
    public static void setVideoMode(boolean on) {
        CarMusicService service = sInstance;
        if (service != null && service.mPlayer != null) {
            service.applyVideoMode(on);
        }
    }

    private void applyVideoMode(boolean on) {
        if (on && mPlayer.isRemote()) {
            return; // on the Chromecast: only the sound
        }
        if (mPlayer.isVideoMode() == on) {
            return;
        }
        mPlayer.setVideoMode(on);
        updateCache(); // saving ahead stops with the video and starts again without it
        if (on && mPlayer.isLocal()) {
            // The saved copy has only the sound: the same song from YouTube, at the same point
            Video video = mPlayer.current();
            long position = mPlayer.uiPosition();
            boolean playing = mPlayer.uiPlayWhenReady();
            Playlist playlist = Playlist.instance();
            playlist.clear();
            playlist.add(video);
            playlist.setCurrent(video);
            video.fromQueue = true;
            mPlayer.play(video);
            mPlayer.setPlayWhenReady(playing);
            mPendingSeekMs = position;
            mPendingPlay = playing;
            updateState();
        }
    }

    // ---------------------------------------------------------------- Chromecast

    private CastController mCast;
    private final CastBridge mBridge = new CastBridge();
    private int mCastErrors;
    private androidx.media.VolumeProviderCompat mCastVolume;
    private static final int CAST_VOLUME_STEPS = 20;

    /** The device the music is being sent to (null: not sending). For the phone screen. */
    public static String castDeviceName() {
        CarMusicService service = sInstance;
        return service != null && service.mCast != null && service.mCast.isCasting() ? service.mCast.deviceName() : null;
    }

    /** The song on the Chromecast: the phone gets it ready and hands it over the Wi-Fi. */
    private void castSong(Video video, long startMs, boolean play) {
        mPlayer.playRemote(video);
        String videoId = video.videoId;
        MusicArt.Info info = MusicArt.cached(this, videoId);
        String title = songTitle(video);
        String artist = songArtist(video);
        String album = info != null ? info.album : null;
        String image = info != null && info.artUrl != null ? info.artUrl : "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg";
        mBridge.prepare(videoId, (url, mime) -> mHandler.post(() -> {
            Video current = mPlayer.isRemote() ? mPlayer.current() : null;
            if (current == null || !videoId.equals(current.videoId) || mCast == null || !mCast.isCasting()) {
                return; // another song meanwhile, or no longer sending
            }
            if (url == null) {
                showError(L.t("Para enviar al Chromecast, el móvil tiene que estar en la misma Wi‑Fi"));
                return;
            }
            mCast.load(url, mime, title, artist, album, image, startMs, play);
            updateState();
        }));
    }

    private final CastController.Listener mCastListener = new CastController.Listener() {
        @Override
        public void onCastStarted(String deviceName) {
            MusicStats.castStarted(CarMusicService.this);
            // What was playing on the phone goes on on the Chromecast, at the same point
            Video current = mPlayer.isActive() ? mPlayer.current() : null;
            long position = current != null ? mPlayer.uiPosition() : 0;
            if (current != null && current.videoId != null) {
                castSong(current, position, true);
            }
            int volume = (int) Math.round(mCast.volume() * CAST_VOLUME_STEPS);
            mCastVolume = new androidx.media.VolumeProviderCompat(androidx.media.VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE,
                    CAST_VOLUME_STEPS, volume) {
                @Override
                public void onSetVolumeTo(int value) {
                    int clamped = Math.max(0, Math.min(CAST_VOLUME_STEPS, value));
                    mCast.setVolume(clamped / (double) CAST_VOLUME_STEPS);
                    setCurrentVolume(clamped);
                }

                @Override
                public void onAdjustVolume(int direction) {
                    onSetVolumeTo(getCurrentVolume() + direction);
                }
            };
            mSession.setPlaybackToRemote(mCastVolume); // the phone's volume buttons control the Chromecast
            updateState();
        }

        @Override
        public void onCastEnded(long positionMs) {
            mSession.setPlaybackToLocal(android.media.AudioManager.STREAM_MUSIC);
            mCastVolume = null;
            Video current = mPlayer.remoteVideo();
            mPlayer.stopRemote();
            if (current != null && current.videoId != null) {
                // The same song on the phone, paused at the same point (like YouTube Music)
                Playlist playlist = Playlist.instance();
                playlist.clear();
                playlist.add(current);
                playlist.setCurrent(current);
                current.fromQueue = true;
                mPlayer.play(current);
                mPlayer.setPlayWhenReady(false);
                mPendingSeekMs = positionMs;
                mPendingPlay = false; // the engine would start it when loaded
            }
            updateState();
        }

        @Override
        public void onRemoteState() {
            updateState();
        }

        @Override
        public void onRemoteFinished(boolean error) {
            if (error && ++mCastErrors >= 2) {
                // Not this song's fault: say so instead of skipping through the whole list in silence
                mCastErrors = 0;
                showError(L.t("El dispositivo no ha podido reproducir la música. Mira «Diagnóstico» en el menú ⋮"));
                return;
            }
            if (!error) {
                mCastErrors = 0;
            }
            onFinishRequested(); // the next one (also on the Chromecast)
        }

        @Override
        public void onNote(String text) {
            es.myfamilytube.FamilyDiagnostics.instance(CarMusicService.this).log(text);
        }
    };

    // ---------------------------------------------------------------- Radio Radar Auto

    private static long sLastRadarWake;

    /**
     * Android Auto connected with this app: the radio app (Radio Radar Auto) is asked to switch on
     * its speed camera detector. It normally starts when Android Auto opens the radio, which
     * doesn't happen when the car uses this app. Nothing happens if the radio isn't installed.
     */
    /** Anonymous statistics: a minute of music, and where it was heard. */
    private final Runnable mStatsTicker = new Runnable() {
        @Override
        public void run() {
            boolean casting = mCast != null && mCast.isCasting();
            if (mPlayer.isActive() && mPlayer.uiIsPlaying()) {
                MusicStats.minutePlayed(CarMusicService.this, casting, MusicStats.inCar(CarMusicService.this), mPlayer.isVideoMode());
            }
            mHandler.postDelayed(this, 60_000);
        }
    };

    private void wakeRadarDetector() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (sLastRadarWake != 0 && now - sLastRadarWake < 2 * 60 * 1000L) {
            return;
        }
        sLastRadarWake = now;
        MusicStats.autoConnected(this);
        try {
            Intent intent = new Intent("es.radioauto.action.START_RADAR")
                    .setPackage("es.radioauto")
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            sendBroadcast(intent);
        } catch (RuntimeException e) {
            // the radio isn't installed
        }
    }

    /** The phone player opened a video: the car stops (both share the engine). */
    public static void onPhonePlayerOpened() {
        CarMusicService service = sInstance;
        if (service != null && service.mPlayer != null) {
            service.stopPlayback(false);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        MusicUser.ensure(this); // one person, no profiles
        L.init(this);
        mPlayer = new CarPlayer(this, this);
        mBridge.setContext(this);
        mBridge.setLog(text -> es.myfamilytube.FamilyDiagnostics.instance(this).log(text));
        mCast = CastController.create(this, mCastListener);
        mPlayer.setRemote(mCast);
        mCache = new CarSongCache(this);
        mHandler.postDelayed(mStatsTicker, 60_000);
        mPlayer.setSongDir(mCache.dir());
        mSession = new MediaSessionCompat(this, "MyFamilyTubeCar");
        mSession.setCallback(new SessionCallback());
        mShuffle = getSharedPreferences("music_player", MODE_PRIVATE).getBoolean("shuffle", false);
        mSession.setShuffleMode(mShuffle ? PlaybackStateCompat.SHUFFLE_MODE_ALL : PlaybackStateCompat.SHUFFLE_MODE_NONE);
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (open != null) {
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            mSession.setSessionActivity(PendingIntent.getActivity(this, 0, open, flags));
        }
        setSessionToken(mSession.getSessionToken());
        updateState();
        FamilyProfiles.instance(this).addListener(() -> mHandler.post(this::onProfileChanged));
    }

    @Override
    public void onDestroy() {
        sInstance = null;
        mHandler.removeCallbacksAndMessages(null);
        disposeActions();
        stopPlayback(true);
        mCache.shutdown();
        mWorker.shutdownNow();
        if (mCast != null) {
            mCast.release();
        }
        mBridge.stop();
        mSession.release();
        super.onDestroy();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        if (!mPlayer.uiPlayWhenReady()) {
            stopSelf();
        }
    }

    private FamilyProfile profile() {
        return FamilyProfiles.instance(this).getCurrent();
    }

    private void onProfileChanged() {
        // Other profile, other rules and account: everything is loaded again
        mChildren.clear();
        mChildrenTime.clear();
        mLists.clear();
        mTabs = null;
        mSavedIds.clear();
        notifyChildrenChanged(ROOT);
    }

    // ---------------------------------------------------------------- browsing

    @Nullable
    @Override
    public BrowserRoot onGetRoot(@NonNull String clientPackageName, int clientUid, @Nullable Bundle rootHints) {
        if (clientPackageName.startsWith("com.google.android.projection.gearhead")) {
            wakeRadarDetector(); // Android Auto: the radio app's speed camera alerts too
        }
        Bundle extras = new Bundle();
        extras.putBoolean(STYLE_SUPPORTED, true);
        extras.putBoolean(SEARCH_SUPPORTED, true);
        extras.putInt(STYLE_BROWSABLE, STYLE_GRID);
        extras.putInt(STYLE_PLAYABLE, STYLE_LIST);
        return new BrowserRoot(ROOT, extras);
    }

    @Override
    public void onLoadChildren(@NonNull String parentId, @NonNull Result<List<MediaItem>> result) {
        if (ROOT.equals(parentId)) {
            result.sendResult(tabs());
            return;
        }
        List<MediaItem> cached = mChildren.get(parentId);
        Long time = mChildrenTime.get(parentId);
        if (cached != null && time != null && System.currentTimeMillis() - time < CACHE_MS) {
            result.sendResult(cached);
            return;
        }
        result.detach();
        load(parentId, items -> {
            mChildren.put(parentId, items);
            mChildrenTime.put(parentId, System.currentTimeMillis());
            result.sendResult(items);
        });
    }

    @Override
    public void onSearch(@NonNull String query, Bundle extras, @NonNull Result<List<MediaItem>> result) {
        result.detach();
        MusicStats.searched(this);
        String kind = extras != null ? extras.getString(EXTRA_SEARCH_KIND) : null;
        if ("artist".equals(kind)) {
            load(SEARCH_ARTIST + query, result::sendResult);
        } else if ("album".equals(kind)) {
            load(SEARCH_ALBUM + query, result::sendResult);
        } else if (kind == null) {
            // Android Auto: the songs, and at the top a way to look for artists or albums instead
            load(SEARCH + query, items -> {
                List<MediaItem> all = new ArrayList<>();
                all.add(browsable(SEARCH_ARTIST + query, L.t("Artistas: «") + query + "»", null, null, L.t("Buscar también"), STYLE_LIST));
                all.add(browsable(SEARCH_ALBUM + query, L.t("Álbumes: «") + query + "»", null, null, L.t("Buscar también"), STYLE_LIST));
                all.addAll(items);
                result.sendResult(all);
            });
        } else {
            load(SEARCH + query, result::sendResult);
        }
    }

    private MusicTaste taste() {
        return MusicTaste.of(this, profile().id);
    }

    /**
     * The tabs (Android Auto shows up to 4): «Para ti» and then what this profile listens to the
     * most: an artist, a kind of music, an album… They change as the profile listens to music.
     */
    private List<MediaItem> tabs() {
        List<MediaItem> tabs = new ArrayList<>();
        if (profile().isKid) {
            tabs.add(tab(TAB_HOME, L.t("Inicio"), R.drawable.mobile_ic_home, STYLE_GRID, STYLE_GRID));
            if (!profile().approvedChannels.isEmpty()) {
                tabs.add(tab(TAB_CHANNELS, L.t("Tus canales"), R.drawable.mobile_ic_subs, STYLE_GRID, STYLE_LIST));
            }
            return tabs;
        }
        if (mTabs != null && System.currentTimeMillis() - mTabsTime < TABS_MS) {
            return mTabs;
        }
        tabs.add(tab(TAB_FOR_YOU, L.t("Para ti"), R.drawable.mobile_ic_home, STYLE_GRID, STYLE_LIST));
        tabs.add(tab(TAB_LISTS, L.t("Tus listas"), R.drawable.mobile_ic_library, STYLE_GRID, STYLE_LIST)); // always second
        // then the lists you listen to most
        for (ListPlays.Entry list : ListPlays.top(this, MAX_TABS - tabs.size())) {
            if (list.id.startsWith(PLAYLIST) && !hasAccount()) {
                continue; // a YouTube list needs the account
            }
            tabs.add(tab(list.id, list.name, R.drawable.mobile_ic_library, STYLE_GRID, STYLE_LIST));
        }
        // still room (few lists listened to yet): what you listen to most
        MusicTaste taste = taste();
        List<MusicTaste.Entry> artists = taste.topArtists(3);
        List<MusicTaste.Entry> genres = taste.topGenres(2);
        List<MusicTaste.Entry> albums = taste.topAlbums(1);
        List<MediaItem> wanted = new ArrayList<>();
        if (artists.size() > 0) wanted.add(artistTab(artists.get(0)));
        if (genres.size() > 0) wanted.add(genreTab(genres.get(0)));
        if (albums.size() > 0) wanted.add(albumTab(albums.get(0)));
        if (artists.size() > 1) wanted.add(artistTab(artists.get(1)));
        if (genres.size() > 1) wanted.add(genreTab(genres.get(1)));
        if (artists.size() > 2) wanted.add(artistTab(artists.get(2)));
        for (MediaItem item : wanted) {
            if (tabs.size() < MAX_TABS) {
                tabs.add(item);
            }
        }
        if (tabs.size() < MAX_TABS) {
            tabs.add(tab(TAB_CHANNELS, L.t("Canales"), R.drawable.mobile_ic_subs, STYLE_GRID, STYLE_LIST));
        }
        mTabs = tabs;
        mTabsTime = System.currentTimeMillis();
        return tabs;
    }

    private MediaItem artistTab(MusicTaste.Entry artist) {
        return tab(ARTIST + Uri.encode(artist.name), artist.name, R.drawable.mobile_ic_mic, STYLE_GRID, STYLE_LIST);
    }

    private MediaItem genreTab(MusicTaste.Entry genre) {
        return tab(GENRE + Uri.encode(genre.name), genre.name, R.drawable.mobile_ic_audio, STYLE_GRID, STYLE_LIST);
    }

    private MediaItem albumTab(MusicTaste.Entry album) {
        return tab(albumId(album.artist, album.name), album.name, R.drawable.mobile_ic_library, STYLE_GRID, STYLE_LIST);
    }

    private static String albumId(String artist, String album) {
        return ALBUM + Uri.encode(artist != null ? artist : "") + "|" + Uri.encode(album);
    }

    private MediaItem tab(String id, String title, int icon, int browsableStyle, int playableStyle) {
        Bundle extras = new Bundle();
        extras.putInt(STYLE_BROWSABLE, browsableStyle);
        extras.putInt(STYLE_PLAYABLE, playableStyle);
        MediaDescriptionCompat description = new MediaDescriptionCompat.Builder()
                .setMediaId(id)
                .setTitle(title)
                .setIconUri(Uri.parse("android.resource://" + getPackageName() + "/" + icon))
                .setExtras(extras)
                .build();
        return new MediaItem(description, MediaItem.FLAG_BROWSABLE);
    }

    private interface Done {
        void onItems(List<MediaItem> items);
    }

    private ContentService content() {
        return YouTubeServiceManager.instance().getContentService();
    }

    private void load(String parentId, Done done) {
        ContentService content = content();
        Observable<List<MediaGroup>> rows = null;
        Observable<MediaGroup> grid = null;
        boolean kid = profile().isKid;

        if (TAB_FOR_YOU.equals(parentId) && !kid) {
            loadParts(parentId, forYou(), done);
            return;
        } else if (parentId.startsWith(ARTIST) && !kid) {
            loadParts(parentId, artistParts(Uri.decode(parentId.substring(ARTIST.length()))), done);
            return;
        } else if (parentId.startsWith(GENRE) && !kid) {
            loadParts(parentId, genreParts(Uri.decode(parentId.substring(GENRE.length()))), done);
            return;
        } else if (parentId.startsWith(ALBUM) && !kid) {
            String rest = parentId.substring(ALBUM.length());
            int bar = rest.indexOf('|');
            if (bar >= 0) {
                loadParts(parentId, albumParts(Uri.decode(rest.substring(0, bar)), Uri.decode(rest.substring(bar + 1))), done);
                return;
            }
        } else if (parentId.startsWith(MIX)) {
            grid = mixObserve(parentId.substring(MIX.length()));
        } else if (TAB_HOME.equals(parentId)) {
            rows = kid ? content.getKidsHomeObserve() : content.getMusicObserve();
        } else if (parentId.startsWith(LOCAL_LIST)) {
            done.onItems(videoItems(parentId, LocalLists.videos(this, parentId.substring(LOCAL_LIST.length())), null));
            return;
        } else if (TAB_LISTS.equals(parentId) && !kid) {
            allLists(null, MAX_ITEMS, done); // the phone's lists, and the account's that are music
            return;
        } else if (HIDDEN_LISTS.equals(parentId) && !kid) {
            musicPlaylists(true, null, MAX_ITEMS, done);
            return;
        } else if (TAB_RECENT.equals(parentId) && !kid) {
            grid = content.getHistoryObserve();
        } else if (TAB_CHANNELS.equals(parentId)) {
            if (kid) {
                done.onItems(kidChannels());
                return;
            }
            grid = content.getSubscribedChannelsObserve();
        } else if (parentId.startsWith(PLAYLIST)) {
            Video folder = mFolders.get(parentId);
            if (folder != null) {
                grid = playlistObserve(folder);
            }
        } else if (parentId.startsWith(CHANNEL)) {
            rows = content.getChannelObserve(parentId.substring(CHANNEL.length()));
        } else if (parentId.startsWith(SEARCH_ARTIST) || parentId.startsWith(SEARCH_ALBUM)) {
            boolean artists = parentId.startsWith(SEARCH_ARTIST);
            String query = parentId.substring((artists ? SEARCH_ARTIST : SEARCH_ALBUM).length());
            Done searchOnce = once(done);
            mActions.add(content.getSearchObserve(artists ? query : query + " álbum",
                    artists ? SearchOptions.TYPE_CHANNEL : SearchOptions.TYPE_PLAYLIST).subscribe(
                    groups -> mHandler.post(() -> searchOnce.onItems(folderResults(groups, artists))),
                    error -> mHandler.post(() -> searchOnce.onItems(new ArrayList<>())),
                    () -> mHandler.post(() -> searchOnce.onItems(new ArrayList<>()))));
            mHandler.postDelayed(() -> searchOnce.onItems(new ArrayList<>()), 20_000);
            return;
        } else if (parentId.startsWith(SEARCH)) {
            Done searchOnce = once(done);
            // only videos: artists and albums have their own search
            mActions.add(content.getSearchObserve(parentId.substring(SEARCH.length()), SearchOptions.TYPE_VIDEO).subscribe(
                    groups -> mHandler.post(() -> searchOnce.onItems(safeSearch(parentId, groups))),
                    error -> mHandler.post(() -> searchOnce.onItems(new ArrayList<>())),
                    () -> mHandler.post(() -> searchOnce.onItems(new ArrayList<>()))));
            mHandler.postDelayed(() -> searchOnce.onItems(new ArrayList<>()), 20_000);
            return;
        }

        // Android Auto waits until it gets an answer, and only one: answer exactly once,
        // also when YouTube sends nothing, fails, or takes too long
        Done once = once(done);
        if (rows != null) {
            mActions.add(rows.subscribe(
                    groups -> mHandler.post(() -> once.onItems(safeRows(parentId, groups))),
                    error -> mHandler.post(() -> once.onItems(new ArrayList<>())),
                    () -> mHandler.post(() -> once.onItems(new ArrayList<>()))));
        } else if (grid != null) {
            mActions.add(grid.subscribe(
                    group -> mHandler.post(() -> {
                        List<MediaGroup> groups = new ArrayList<>();
                        groups.add(group);
                        once.onItems(safeRows(parentId, groups));
                    }),
                    error -> mHandler.post(() -> once.onItems(new ArrayList<>())),
                    () -> mHandler.post(() -> once.onItems(new ArrayList<>()))));
        } else {
            once.onItems(new ArrayList<>());
            return;
        }
        mHandler.postDelayed(() -> once.onItems(new ArrayList<>()), 20_000);
    }

    // ---------------------------------------------------------------- music lists, recommendations and news

    /** A list of songs found by the app (recommended, new…): one shelf whose songs are its queue. */
    private List<MediaItem> videoItems(String listKey, List<Video> videos, String groupTitle) {
        List<MediaItem> items = new ArrayList<>();
        mLists.put(listKey, videos);
        for (Video video : videos) {
            items.add(playable(listKey, video, groupTitle));
        }
        return items;
    }

    private interface VideosDone {
        void onVideos(List<List<Video>> lists);
    }

    /** Several YouTube requests at once; the videos of each (empty if it failed) when all arrive or time runs out. */
    private void collectVideos(List<Observable<List<MediaGroup>>> sources, long timeoutMs, VideosDone done) {
        List<List<Video>> results = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            results.add(null);
        }
        int[] waiting = {sources.size()};
        boolean[] sent = {false};
        Runnable finish = () -> {
            if (sent[0]) {
                return;
            }
            sent[0] = true;
            List<List<Video>> lists = new ArrayList<>();
            for (List<Video> list : results) {
                lists.add(list != null ? list : new ArrayList<>());
            }
            try {
                done.onVideos(lists);
            } catch (RuntimeException e) {
                es.myfamilytube.FamilyDiagnostics.instance(this).log("Música: error al preparar una lista: " + e);
            }
        };
        if (sources.isEmpty()) {
            finish.run();
            return;
        }
        for (int i = 0; i < sources.size(); i++) {
            int index = i;
            Runnable failed = () -> {
                if (results.get(index) == null) {
                    results.set(index, new ArrayList<>());
                    if (--waiting[0] == 0) {
                        finish.run();
                    }
                }
            };
            mActions.add(sources.get(i).subscribe(
                    groups -> mHandler.post(() -> {
                        if (results.get(index) == null) {
                            results.set(index, videosOf(groups));
                            if (--waiting[0] == 0) {
                                finish.run();
                            }
                        }
                    }),
                    error -> mHandler.post(failed),
                    () -> mHandler.post(failed)));
        }
        mHandler.postDelayed(finish, timeoutMs);
    }

    private static List<Video> videosOf(List<MediaGroup> groups) {
        List<Video> videos = new ArrayList<>();
        if (groups == null) {
            return videos;
        }
        for (MediaGroup group : groups) {
            if (group == null || group.getMediaItems() == null) {
                continue;
            }
            for (com.liskovsoft.mediaserviceinterfaces.data.MediaItem item : group.getMediaItems()) {
                Video video = item != null ? Video.from(item) : null;
                if (video != null) {
                    videos.add(video);
                }
            }
        }
        return videos;
    }

    /** A song that can go in a list: not live, not a Short, not too long, allowed for the profile. */
    private static boolean playableSong(Video video) {
        return video != null && video.videoId != null && !video.isLive && !video.isShorts
                && video.getDurationMs() <= MAX_SONG_MS && ContentGate.allows(video);
    }

    private boolean hasAccount() {
        return !TextUtils.isEmpty(es.myfamilytube.profiles.FamilyAccounts.currentKey());
    }

    /** The lists on the phone first; then, with a Google account, its lists that are music. */
    private void allLists(String groupTitle, int max, Done done) {
        List<MediaItem> local = new ArrayList<>();
        for (LocalLists.Entry entry : LocalLists.all(this)) {
            if (local.size() >= max) {
                break;
            }
            Uri icon = entry.firstVideo != null
                    ? CarArtProvider.uriFor(this, "https://i.ytimg.com/vi/" + entry.firstVideo + "/hqdefault.jpg")
                    : Uri.parse("android.resource://" + getPackageName() + "/" + R.drawable.mobile_ic_library);
            local.add(browsable(LOCAL_LIST + entry.id, entry.name,
                    entry.size == 1 ? L.t("1 canción · en el móvil") : entry.size + L.t(" canciones · en el móvil"),
                    icon, groupTitle, STYLE_LIST));
        }
        if (!hasAccount() || local.size() >= max) {
            done.onItems(local);
            return;
        }
        int left = max - local.size();
        musicPlaylists(false, groupTitle, left, items -> {
            List<MediaItem> all = new ArrayList<>(local);
            all.addAll(items);
            done.onItems(all);
        });
    }

    /**
     * The profile's YouTube lists that are music (hiddenOnly: the others). Lists not known yet are
     * looked at first (their first videos), at most 10 s.
     */
    private void musicPlaylists(boolean hiddenOnly, String groupTitle, int max, Done done) {
        Done once = once(done);
        String profileId = profile().id;
        mActions.add(content().getPlaylistsObserve().subscribe(
                group -> mHandler.post(() -> {
                    List<Video> lists = new ArrayList<>();
                    List<Video> unknown = new ArrayList<>();
                    List<Observable<List<MediaGroup>>> sources = new ArrayList<>();
                    List<MediaGroup> groups = new ArrayList<>();
                    groups.add(group);
                    for (Video list : videosOf(groups)) {
                        if (list.playlistId == null) {
                            continue;
                        }
                        lists.add(list);
                        if (MusicLists.isMusic(this, profileId, list) == null) {
                            unknown.add(list);
                            sources.add(asRows(playlistObserve(list)));
                        }
                    }
                    collectVideos(sources, 10_000, contents -> {
                        for (int i = 0; i < unknown.size(); i++) {
                            if (!contents.get(i).isEmpty()) {
                                MusicLists.saveAutomatic(this, unknown.get(i).playlistId, MusicLists.looksLikeMusic(this, contents.get(i)));
                            }
                        }
                        List<MediaItem> items = new ArrayList<>();
                        int hidden = 0;
                        for (Video list : lists) {
                            Boolean music = MusicLists.isMusic(this, profileId, list);
                            boolean isHidden = Boolean.FALSE.equals(music); // not known yet: shown
                            if (isHidden) {
                                hidden++;
                            }
                            if (isHidden == hiddenOnly && items.size() < max) {
                                items.add(folder(PLAYLIST + list.playlistId, list, groupTitle));
                            }
                        }
                        if (!hiddenOnly && groupTitle == null && hidden > 0) {
                            items.add(browsable(HIDDEN_LISTS, L.t("Listas ocultas"),
                                    hidden == 1 ? L.t("1 lista que no es de música") : hidden + L.t(" listas que no son de música"),
                                    Uri.parse("android.resource://" + getPackageName() + "/" + R.drawable.mobile_ic_library), null, STYLE_LIST));
                        }
                        once.onItems(items);
                    });
                }),
                error -> mHandler.post(() -> once.onItems(new ArrayList<>())),
                () -> mHandler.post(() -> once.onItems(new ArrayList<>()))));
        mHandler.postDelayed(() -> once.onItems(new ArrayList<>()), 25_000);
    }

    /** Songs you haven't heard yet, from the mixes of what you listened to lately (different artists). */
    private void recommended(String listKey, Done done) {
        MusicTaste taste = taste();
        List<MusicTaste.Song> seeds = new ArrayList<>();
        List<String> artists = new ArrayList<>();
        for (MusicTaste.Song song : taste.recent(40)) {
            String artist = song.artist != null ? MusicArt.normalize(song.artist) : song.videoId;
            if (!artists.contains(artist)) {
                artists.add(artist);
                seeds.add(song);
            }
            if (seeds.size() >= 3) {
                break;
            }
        }
        List<Observable<List<MediaGroup>>> sources = new ArrayList<>();
        for (MusicTaste.Song seed : seeds) {
            sources.add(asRows(mixObserve(seed.videoId)));
        }
        // Still little listened to: also what you said you like (artists and styles)
        if (taste.recent(40).size() < 20) {
            for (String artist : MusicPrefs.artists(this)) {
                if (sources.size() >= 6) {
                    break;
                }
                sources.add(content().getSearchObserve(artist, SearchOptions.TYPE_VIDEO));
            }
            // styles in the languages chosen for the music (taking turns); no language: any
            List<String> languages = new ArrayList<>();
            for (String language : MusicPrefs.languages(this)) {
                String words = MusicPrefs.searchFor(language);
                if (words != null) {
                    languages.add(words);
                }
            }
            List<String> styles = MusicPrefs.styles(this);
            int turn = 0;
            for (String style : styles) {
                if (sources.size() >= 8) {
                    break;
                }
                String query = languages.isEmpty() ? style + " música" : style + " " + languages.get(turn++ % languages.size());
                sources.add(content().getSearchObserve(query, SearchOptions.TYPE_VIDEO));
            }
            for (String words : languages) { // the languages on their own (also with no style chosen)
                if (sources.size() >= 9) {
                    break;
                }
                sources.add(content().getSearchObserve(words, SearchOptions.TYPE_VIDEO));
            }
        }
        collectVideos(sources, 12_000, lists -> {
            List<Video> picked = roundRobin(lists, 20, 20, video -> playableSong(video) && !taste.knows(video.videoId)
                    && !taste.isHidden(video.videoId) && SearchRank.looksLikeMusic(video));
            done.onItems(videoItems(listKey, picked, L.t("Recomendadas para ti")));
        });
    }

    /** What your artists have published lately (only their songs, not other people's videos about them). */
    private void news(String listKey, List<String> artists, int perArtist, int max, String groupTitle, Done done) {
        List<Observable<List<MediaGroup>>> sources = new ArrayList<>();
        for (String artist : artists) {
            sources.add(content().getSearchObserve(artist,
                    SearchOptions.TYPE_VIDEO | SearchOptions.UPLOAD_DATE_THIS_YEAR | SearchOptions.SORT_BY_UPLOAD_DATE));
        }
        collectVideos(sources, 12_000, lists -> {
            List<List<Video>> theirs = new ArrayList<>();
            for (int i = 0; i < lists.size(); i++) {
                List<Video> songs = new ArrayList<>();
                for (Video video : lists.get(i)) {
                    if (playableSong(video) && !taste().isHidden(video.videoId) && fromArtist(video, artists.get(i))
                            && MusicLists.looksLikeSong(this, video)) {
                        songs.add(video);
                    }
                }
                theirs.add(songs);
            }
            done.onItems(videoItems(listKey, roundRobin(theirs, perArtist, max, video -> true), groupTitle));
        });
    }

    private static boolean fromArtist(Video video, String artist) {
        return MusicArt.similar(MusicArt.cleanAuthor(video.getAuthor()), artist)
                || MusicArt.similar(MusicArt.guess(video.getTitle(), video.getAuthor()).artist, artist);
    }

    private interface VideoFilter {
        boolean accept(Video video);
    }

    /** One from each list in turn (so no list fills everything), without repeating songs. */
    private static List<Video> roundRobin(List<List<Video>> lists, int perList, int max, VideoFilter filter) {
        List<Video> picked = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        int[] next = new int[lists.size()];
        int[] taken = new int[lists.size()];
        boolean more = true;
        while (more && picked.size() < max) {
            more = false;
            for (int i = 0; i < lists.size() && picked.size() < max; i++) {
                List<Video> list = lists.get(i);
                while (next[i] < list.size() && taken[i] < perList) {
                    Video video = list.get(next[i]++);
                    if (filter.accept(video) && seen.add(video.videoId)) {
                        picked.add(video);
                        taken[i]++;
                        more = true;
                        break;
                    }
                }
            }
        }
        return picked;
    }

    private final java.util.Set<String> mSavedIds = new java.util.HashSet<>();

    /** The song playing goes to «Mis favoritas» on YouTube (created the first time). From the car. */
    /** «Guardar» in the car: into «Mis favoritas», a list on the phone (no account needed). */
    private void saveToFavourites() {
        Video video = mPlayer.isActive() ? mPlayer.current() : null;
        if (video == null || video.videoId == null || mSavedIds.contains(video.videoId)) {
            return;
        }
        String id = LocalLists.idOf(this, FAVOURITES);
        if (id == null) {
            id = LocalLists.create(this, FAVOURITES);
        }
        if (id != null && LocalLists.add(this, id, video.videoId, video.getTitle(), video.getAuthor(), video.getCardImageUrl())) {
            mSavedIds.add(video.videoId);
            updateState();
            listsChanged();
        }
    }

    private void savingFailed(Throwable error) {
        es.myfamilytube.FamilyDiagnostics.instance(this).log("Música: no se pudo guardar en " + FAVOURITES + ": " + error);
    }

    /**
     * From the phone (long press on a song). forget: out of what was listened to (recents,
     * favourites, the tabs). hide («No me interesa»): also never recommended again.
     */
    private void removeSong(String videoId, boolean hide) {
        if (TextUtils.isEmpty(videoId)) {
            return;
        }
        MusicTaste taste = taste();
        if (hide) {
            taste.hide(videoId);
            for (int i = mQueue.size() - 1; i > mIndex; i--) { // not coming up next either
                if (videoId.equals(mQueue.get(i).videoId)) {
                    mQueue.remove(i);
                }
            }
            updateSessionQueue();
        } else {
            taste.forget(videoId);
        }
        List<String> stale = new ArrayList<>(mChildren.keySet());
        mChildren.clear();
        mChildrenTime.clear();
        for (String id : stale) {
            notifyChildrenChanged(id);
        }
    }

    /** Lists were created, renamed, deleted or changed: they are loaded again. */
    // ---------------------------------------------------------------- importing a Spotify list

    private volatile boolean mImporting;

    private void importEvent(String state, String name, int done, int total, int found, ArrayList<String> missing, String error) {
        Bundle event = new Bundle();
        event.putString("state", state);
        event.putString("name", name);
        event.putInt("done", done);
        event.putInt("total", total);
        event.putInt("found", found);
        if (missing != null) {
            event.putStringArrayList("missing", missing);
        }
        if (error != null) {
            event.putString("error", error);
        }
        mHandler.post(() -> mSession.sendSessionEvent(EVENT_IMPORT, event));
    }

    /**
     * Reads the Spotify list (link or CSV), looks for each song in YouTube and makes a list on the
     * phone with what was found. One import at a time; it goes on even if the screen is closed.
     */
    private void importSpotify(String link, String csv, String json, String fileName, boolean update) {
        if (mImporting) {
            importEvent("error", null, 0, 0, 0, null, "busy");
            return;
        }
        mImporting = true;
        new Thread(() -> {
            try {
                SpotifyImport.Result list;
                try {
                    list = json != null ? SpotifyImport.fromJson(fileName, json)
                            : link != null ? SpotifyImport.fromLink(link) : SpotifyImport.fromCsv(fileName, csv);
                } catch (Exception e) {
                    es.myfamilytube.FamilyDiagnostics.instance(this).log("Spotify: no se pudo leer la lista: " + e);
                    importEvent("error", null, 0, 0, 0, null, link != null ? "link" : "csv");
                    return;
                }
                if (list.tracks.isEmpty()) {
                    importEvent("error", list.name, 0, 0, 0, null, "empty");
                    return;
                }
                String source = link != null ? SpotifyImport.sourceOfLink(link) : SpotifyImport.sourceOfFile(fileName);
                String id = update ? LocalLists.idBySource(this, source) : null;
                String name;
                java.util.Map<String, org.json.JSONObject> known = new java.util.HashMap<>();
                if (id != null) { // updating: what was found last time isn't looked for again
                    name = LocalLists.name(this, id);
                    known = LocalLists.imported(this, id);
                } else {
                    name = list.name;
                    if (LocalLists.idOf(this, name) != null) {
                        name = name + " (Spotify)";
                    }
                    id = LocalLists.create(this, name);
                    if (id != null) {
                        LocalLists.setSource(this, id, source, link);
                    }
                }
                boolean updating = update && !known.isEmpty();
                int total = list.tracks.size();
                int found = 0;
                int reused = 0;
                ArrayList<String> missing = new ArrayList<>();
                List<org.json.JSONObject> songs = new ArrayList<>();
                importEvent("progress", name, 0, total, 0, null, null);
                for (int i = 0; i < total; i++) {
                    SpotifyImport.Track track = list.tracks.get(i);
                    String key = LocalLists.songKey(track.artist, track.title);
                    org.json.JSONObject song = known.get(key);
                    if (song != null) {
                        reused++;
                    } else {
                        Video video = null;
                        try {
                            video = findOnYouTube(track);
                        } catch (Exception e) {
                            // not found (or no connection for a moment)
                        }
                        if (video != null) {
                            song = LocalLists.song(video.videoId, track.title, track.artist, video.getCardImageUrl(), key);
                        }
                    }
                    if (song != null) {
                        songs.add(song);
                        found++;
                        if (!updating && id != null) {
                            LocalLists.addImported(this, id, song); // a new list fills while you look at it
                        }
                    } else {
                        missing.add(track.artist.isEmpty() ? track.title : track.artist + " – " + track.title);
                    }
                    importEvent("progress", name, i + 1, total, found, null, null);
                    if (!updating && i % 10 == 9) {
                        mHandler.post(this::listsChanged);
                    }
                }
                if (id != null) {
                    LocalLists.replaceImported(this, id, songs); // Spotify's order; the ones added by hand stay
                }
                es.myfamilytube.FamilyDiagnostics.instance(this).log("Spotify: «" + name + "» " + found + " de " + total
                        + (updating ? " (actualizada, " + reused + " ya estaban)" : ""));
                mHandler.post(this::listsChanged);
                importEvent(json == null && link != null && total >= SpotifyImport.LINK_LIMIT ? "done_cut" : updating ? "updated" : "done",
                        name, total, total, found, missing, null);
            } finally {
                mImporting = false;
            }
        }, "SpotifyImport").start();
    }

    /** The best YouTube video for a Spotify song: the same title, official if possible, similar length. */
    private Video findOnYouTube(SpotifyImport.Track track) {
        List<MediaGroup> groups = content().getSearchObserve(track.artist + " " + track.title, SearchOptions.TYPE_VIDEO)
                .timeout(20, java.util.concurrent.TimeUnit.SECONDS).blockingFirst(new ArrayList<>());
        String wanted = MusicArt.normalize(track.title.replaceAll("\\s+-\\s+.*$", "").replaceAll("\\(.*?\\)|\\[.*?\\]", ""));
        boolean wantsVersion = SearchRank.isVersion(track.title);
        String artist = MusicArt.normalize(track.artist);
        Video best = null;
        int bestScore = Integer.MIN_VALUE;
        int position = 0;
        for (Video video : videosOf(groups)) {
            position++;
            if (video == null || video.videoId == null || video.isLive || video.isShorts || !ContentGate.allows(video)
                    || !SearchRank.looksLikeMusic(video)) {
                continue;
            }
            long duration = video.getDurationMs();
            if (duration > 0 && (duration < SHORT_MS || duration > MAX_SONG_MS)) {
                continue;
            }
            String title = MusicArt.normalize(video.getTitle());
            if (!wanted.isEmpty() && !(" " + title + " ").contains(" " + wanted + " ")) {
                continue; // another song
            }
            int score = 100 - position * 3;
            if (SearchRank.isOfficial(video)) {
                score += 40;
            }
            if (!wantsVersion && SearchRank.isVersion(video.getTitle())) {
                score -= 60;
            }
            String channel = MusicArt.normalize(video.getAuthor());
            if (!artist.isEmpty() && (title.contains(artist) || channel.contains(artist))) {
                score += 25;
            }
            if (track.durationMs > 0 && duration > 0) {
                long off = Math.abs(duration - track.durationMs);
                score += off < 10_000 ? 30 : off < 30_000 ? 10 : off > 90_000 ? -30 : 0;
            }
            if (score > bestScore) {
                best = video;
                bestScore = score;
            }
        }
        return best;
    }

    private void listsChanged() {
        List<String> stale = new ArrayList<>();
        for (String id : mChildren.keySet()) {
            if (id.startsWith(PLAYLIST) || id.startsWith(LOCAL_LIST)) {
                stale.add(id);
            }
        }
        stale.add(TAB_LISTS);
        stale.add(TAB_FOR_YOU);
        stale.add(HIDDEN_LISTS);
        List<MediaItem> tabs = mTabs;
        if (tabs != null) { // a list shown as a tab may have been renamed or deleted
            for (MediaItem tab : tabs) {
                String id = tab.getMediaId();
                if (id != null && (id.startsWith(LOCAL_LIST) || id.startsWith(PLAYLIST))) {
                    mTabs = null;
                    notifyChildrenChanged(ROOT);
                    break;
                }
            }
        }
        for (String id : stale) {
            mChildren.remove(id);
            mChildrenTime.remove(id);
            notifyChildrenChanged(id);
        }
    }

    /** From the phone: a list is hidden from the music, or shown again. */
    private void setListIsMusic(String playlistId, boolean music) {
        if (TextUtils.isEmpty(playlistId)) {
            return;
        }
        MusicLists.setManual(this, profile().id, playlistId, music);
        for (String id : new String[]{TAB_LISTS, TAB_FOR_YOU, HIDDEN_LISTS}) {
            mChildren.remove(id);
            mChildrenTime.remove(id);
            notifyChildrenChanged(id);
        }
    }

    // ---------------------------------------------------------------- screens made of several shelves

    /** A shelf: songs already known on the phone, or something asked to YouTube. */
    private static final class Part {
        final String title;
        final List<MediaItem> local;
        final Observable<List<MediaGroup>> rows;
        final int max;
        final Loader loader;

        private Part(String title, List<MediaItem> local, Observable<List<MediaGroup>> rows, int max, Loader loader) {
            this.title = title;
            this.local = local;
            this.rows = rows;
            this.max = max;
            this.loader = loader;
        }

        /** Built by the app itself (recommended, news, music lists). */
        static Part custom(Loader loader) {
            return new Part(null, null, null, 0, loader);
        }

        static Part local(List<MediaItem> items) {
            return new Part(null, items, null, 0, null);
        }

        static Part rows(String title, Observable<List<MediaGroup>> rows, int max) {
            return new Part(title, null, rows, max, null);
        }
    }

    private interface Loader {
        void load(Done done);
    }

    private static Observable<List<MediaGroup>> asRows(Observable<MediaGroup> group) {
        return group.map(one -> {
            List<MediaGroup> list = new ArrayList<>();
            list.add(one);
            return list;
        });
    }

    /** All the shelves at once (in order); after 15 s, whatever has arrived. Exactly one answer. */
    private void loadParts(String parentId, List<Part> parts, Done done) {
        Done once = once(done);
        List<List<MediaItem>> results = new ArrayList<>();
        int[] waiting = {0};
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            results.add(part.rows == null && part.loader == null ? part.local : null);
        }
        Runnable finish = () -> {
            List<MediaItem> all = new ArrayList<>();
            for (List<MediaItem> part : results) {
                if (part != null) {
                    for (MediaItem item : part) {
                        if (all.size() < MAX_SCREEN) {
                            all.add(item);
                        }
                    }
                }
            }
            once.onItems(all);
        };
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            if (part.rows == null && part.loader == null) {
                continue;
            }
            waiting[0]++;
            int index = i;
            if (part.loader != null) {
                part.loader.load(items -> {
                    if (results.get(index) == null) {
                        results.set(index, items != null ? items : new ArrayList<>());
                        if (--waiting[0] == 0) {
                            finish.run();
                        }
                    }
                });
                continue;
            }
            Runnable failed = () -> {
                if (results.get(index) == null) {
                    results.set(index, new ArrayList<>());
                    if (--waiting[0] == 0) {
                        finish.run();
                    }
                }
            };
            mActions.add(part.rows.subscribe(
                    groups -> mHandler.post(() -> {
                        if (results.get(index) == null) {
                            List<MediaItem> items;
                            try {
                                items = fromRows(parentId + "#" + index, groups, part.title, part.max);
                            } catch (RuntimeException e) {
                                items = new ArrayList<>();
                            }
                            results.set(index, items);
                            if (--waiting[0] == 0) {
                                finish.run();
                            }
                        }
                    }),
                    error -> mHandler.post(failed),
                    () -> mHandler.post(failed)));
        }
        if (waiting[0] == 0) {
            finish.run();
        } else {
            mHandler.postDelayed(finish, 15_000);
        }
    }

    /** «Para ti»: what was listened to lately, mixes of the favourite artists, the lists and YouTube Music. */
    private List<Part> forYou() {
        MusicTaste taste = taste();
        List<Part> parts = new ArrayList<>();
        parts.add(Part.local(localSongs(TAB_FOR_YOU + "#recent", taste.recent(15), L.t("Escuchado recientemente"))));
        List<String> likedArtists = MusicPrefs.artists(this);
        if (!taste.isEmpty() || !MusicPrefs.isEmpty(this)) {
            parts.add(Part.custom(done -> recommended(TAB_FOR_YOU + "#rec", done)));
            List<String> favourite = new ArrayList<>();
            for (MusicTaste.Entry artist : taste.topArtists(6)) {
                favourite.add(artist.name);
            }
            for (String artist : likedArtists) {
                if (favourite.size() < 6 && !favourite.contains(artist)) {
                    favourite.add(artist);
                }
            }
            parts.add(Part.custom(done -> news(TAB_FOR_YOU + "#new", favourite, 3, 18, L.t("Novedades de tus artistas"), done)));
        }

        List<MediaItem> mixes = new ArrayList<>();
        for (MusicTaste.Entry artist : taste.topArtists(6)) {
            MusicTaste.Song top = artist.songs.get(0);
            mixes.add(browsable(MIX + top.videoId, L.t("Mezcla de ") + artist.name, L.t("Canciones parecidas"),
                    CarArtProvider.uriForSong(this, toVideo(top)), L.t("Tus mezclas"), STYLE_LIST));
        }
        parts.add(Part.local(mixes));

        List<MediaItem> styles = new ArrayList<>();
        for (MusicTaste.Entry genre : taste.topGenres(6)) {
            styles.add(browsable(GENRE + Uri.encode(genre.name), genre.name, songsText(genre.songs.size()),
                    CarArtProvider.uriForSong(this, toVideo(genre.songs.get(0))), L.t("Tus estilos"), STYLE_LIST));
        }
        for (String style : MusicPrefs.styles(this)) { // what you said you like
            if (styles.size() >= 8) {
                break;
            }
            if (taste.songsOf(MusicTaste.KIND_GENRE, style).isEmpty()) {
                styles.add(browsable(GENRE + Uri.encode(style), style, L.t("Te gusta"), null, L.t("Tus estilos"), STYLE_LIST));
            }
        }
        parts.add(Part.local(styles));

        List<MediaItem> artists = new ArrayList<>();
        for (MusicTaste.Entry artist : taste.topArtists(10)) {
            artists.add(browsable(ARTIST + Uri.encode(artist.name), artist.name, L.t("Artista"),
                    CarArtProvider.uriForSong(this, toVideo(artist.songs.get(0))), L.t("Tus artistas"), STYLE_LIST));
        }
        for (String artist : likedArtists) {
            if (artists.size() >= 12) {
                break;
            }
            if (taste.songsOf(MusicTaste.KIND_ARTIST, artist).isEmpty()) {
                artists.add(browsable(ARTIST + Uri.encode(artist), artist, L.t("Te gusta"), null, L.t("Tus artistas"), STYLE_LIST));
            }
        }
        parts.add(Part.local(artists));

        parts.add(Part.custom(done -> allLists(L.t("Tus listas"), MAX_PER_SHELF, done)));
        parts.add(Part.rows(null, content().getMusicObserve(), MAX_ITEMS));
        return parts;
    }

    /** An artist: your favourite songs, their albums you listen to, and more from YouTube. */
    private List<Part> artistParts(String name) {
        MusicTaste taste = taste();
        List<Part> parts = new ArrayList<>();
        List<MusicTaste.Song> songs = taste.songsOf(MusicTaste.KIND_ARTIST, name);
        parts.add(Part.local(localSongs(ARTIST + name + "#fav", songs.subList(0, Math.min(15, songs.size())), L.t("Tus favoritas"))));

        List<MediaItem> more = new ArrayList<>();
        if (!songs.isEmpty()) {
            more.add(browsable(MIX + songs.get(0).videoId, L.t("Mezcla de ") + name, L.t("Canciones parecidas"),
                    CarArtProvider.uriForSong(this, toVideo(songs.get(0))), L.t("Para seguir escuchando"), STYLE_LIST));
        }
        List<String> albums = new ArrayList<>();
        for (MusicTaste.Song song : songs) {
            if (!TextUtils.isEmpty(song.album) && !albums.contains(song.album)) {
                albums.add(song.album);
                more.add(browsable(albumId(name, song.album), song.album, L.t("Álbum"),
                        CarArtProvider.uriForSong(this, toVideo(song)), L.t("Para seguir escuchando"), STYLE_LIST));
            }
        }
        parts.add(Part.local(more));
        List<String> one = new ArrayList<>();
        one.add(name);
        parts.add(Part.custom(done -> news(ARTIST + name + "#new", one, 10, 10, L.t("Lo último de ") + name, done)));
        parts.add(Part.rows(L.t("Más de ") + name, content().getSearchObserve(name, SearchOptions.TYPE_VIDEO), 25));
        parts.add(Part.rows(L.t("Listas con ") + name, content().getSearchObserve(name, SearchOptions.TYPE_PLAYLIST), 8));
        return parts;
    }

    /** A kind of music: your songs, your artists, and new music of that kind. */
    private List<Part> genreParts(String genre) {
        MusicTaste taste = taste();
        List<Part> parts = new ArrayList<>();
        List<MusicTaste.Song> songs = taste.songsOf(MusicTaste.KIND_GENRE, genre);
        parts.add(Part.local(localSongs(GENRE + genre + "#fav", songs.subList(0, Math.min(15, songs.size())), L.t("Tus favoritas"))));
        List<MediaItem> artists = new ArrayList<>();
        for (MusicTaste.Entry artist : taste.artistsOfGenre(genre, 10)) {
            artists.add(browsable(ARTIST + Uri.encode(artist.name), artist.name, L.t("Artista"),
                    CarArtProvider.uriForSong(this, toVideo(artist.songs.get(0))), L.t("Tus artistas"), STYLE_LIST));
        }
        parts.add(Part.local(artists));
        parts.add(Part.rows(L.t("Descubre ") + genre, content().getSearchObserve(genre + " música", SearchOptions.TYPE_VIDEO), 25));
        parts.add(Part.rows(L.t("Listas de ") + genre, content().getSearchObserve(genre + " playlist", SearchOptions.TYPE_PLAYLIST), 8));
        return parts;
    }

    /** An album: the songs you know and the whole album from YouTube. */
    private List<Part> albumParts(String artist, String album) {
        MusicTaste taste = taste();
        List<Part> parts = new ArrayList<>();
        List<MusicTaste.Song> known = new ArrayList<>();
        for (MusicTaste.Song song : taste.songsOf(MusicTaste.KIND_ALBUM, album)) {
            if (TextUtils.isEmpty(artist) || MusicArt.similar(song.artist, artist)) {
                known.add(song);
            }
        }
        parts.add(Part.local(localSongs(ALBUM + album + "#fav", known, L.t("Has escuchado"))));
        String query = (TextUtils.isEmpty(artist) ? "" : artist + " ") + album;
        parts.add(Part.rows(L.t("Álbum completo"), content().getSearchObserve(query + " album", SearchOptions.TYPE_PLAYLIST), 6));
        parts.add(Part.rows(L.t("Canciones"), content().getSearchObserve(query, SearchOptions.TYPE_VIDEO), 20));
        return parts;
    }

    private static String songsText(int count) {
        return count == 1 ? L.t("1 canción escuchada") : count + L.t(" canciones escuchadas");
    }

    private static Video toVideo(MusicTaste.Song song) {
        Video video = new Video();
        video.videoId = song.videoId;
        video.title = song.title;
        video.author = song.author;
        video.channelId = song.channelId;
        video.cardImageUrl = song.image;
        return video;
    }

    /** Songs saved on the phone (history, favourites): a shelf whose songs are its queue. */
    private List<MediaItem> localSongs(String listKey, List<MusicTaste.Song> songs, String groupTitle) {
        List<MediaItem> items = new ArrayList<>();
        List<Video> queue = new ArrayList<>();
        for (MusicTaste.Song song : songs) {
            Video video = toVideo(song);
            if (!ContentGate.allows(video)) {
                continue;
            }
            queue.add(video);
            items.add(playable(listKey, video, groupTitle));
        }
        mLists.put(listKey, queue);
        return items;
    }

    /** A strange item from YouTube must never close the app: that list just comes out shorter or empty. */
    private List<MediaItem> safeRows(String parentId, List<MediaGroup> groups) {
        try {
            return fromRows(parentId, groups, null, MAX_ITEMS);
        } catch (RuntimeException e) {
            es.myfamilytube.FamilyDiagnostics.instance(this).log("Android Auto: error al preparar «" + parentId + "»: " + e);
            return new ArrayList<>();
        }
    }

    private static Done once(Done done) {
        final boolean[] sent = {false};
        return items -> {
            if (!sent[0]) {
                sent[0] = true;
                done.onItems(items);
            }
        };
    }

    /** The first list with songs that YouTube sends with a video (a playlist or a mix). */
    private static Observable<MediaGroup> firstList(com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata metadata) {
        if (metadata != null && metadata.getSuggestions() != null) {
            for (MediaGroup group : metadata.getSuggestions()) {
                if (group != null && group.getMediaItems() != null && !group.getMediaItems().isEmpty()) {
                    return Observable.just(group);
                }
            }
        }
        return Observable.empty();
    }

    /** YouTube's mix of a song: songs similar to it, like a radio. */
    private Observable<MediaGroup> mixObserve(String videoId) {
        return YouTubeServiceManager.instance().getMediaItemService()
                .getMetadataObserve(videoId, "RD" + videoId, 0, null)
                .flatMap(CarMusicService::firstList);
    }

    /** A playlist's videos, loaded the same way the phone and TV screens do it. */
    private Observable<MediaGroup> playlistObserve(Video item) {
        if (item.mediaItem == null) {
            item.mediaItem = com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem.from(item);
        }
        if (item.hasNestedItems() || item.isChannel()) {
            return content().getGroupObserve(item.mediaItem);
        }
        if (item.hasReloadPageKey()) {
            return content().getGroupObserve(item.getReloadPageKey());
        }
        return YouTubeServiceManager.instance().getMediaItemService()
                .getMetadataObserve(item.videoId, item.playlistId, 0, item.playlistParams)
                .flatMap(CarMusicService::firstList);
    }

    private List<MediaItem> kidChannels() {
        List<MediaItem> items = new ArrayList<>();
        for (Entry<String, String> entry : profile().approvedChannels.entrySet()) {
            Video channel = new Video();
            channel.channelId = entry.getKey();
            channel.title = entry.getValue();
            items.add(folder(CHANNEL + entry.getKey(), channel, null));
        }
        return items;
    }

    /**
     * Shelves under their titles; the videos of each shelf become its queue. With a title,
     * all the groups are one shelf with that title (at most max items, only songs, no long videos).
     */
    private List<MediaItem> fromRows(String parentId, List<MediaGroup> groups, String forcedTitle, int max) {
        List<MediaItem> items = new ArrayList<>();
        if (groups == null) {
            return items;
        }
        boolean showTitles = forcedTitle != null || groups.size() > 1;
        int shelf = 0;
        List<Video> sharedQueue = forcedTitle != null ? new ArrayList<>() : null;
        int sharedCount = 0;
        for (MediaGroup group : groups) {
            if (group == null || group.getMediaItems() == null || items.size() >= MAX_ITEMS) {
                continue;
            }
            String groupTitle = forcedTitle != null ? forcedTitle : (showTitles ? group.getTitle() : null);
            if (group.getTitle() != null && group.getTitle().trim().equalsIgnoreCase("shorts") && !ContentGate.allowsShorts()) {
                continue;
            }
            String listKey = forcedTitle != null ? parentId : parentId + "#" + shelf++;
            List<Video> queue = sharedQueue != null ? sharedQueue : new ArrayList<>();
            int count = forcedTitle != null ? sharedCount : 0;
            int limit = forcedTitle != null ? max : (showTitles ? MAX_PER_SHELF : max);
            for (com.liskovsoft.mediaserviceinterfaces.data.MediaItem mediaItem : group.getMediaItems()) {
                if (items.size() >= MAX_ITEMS || count >= limit) {
                    break;
                }
                Video video = Video.from(mediaItem);
                if (video == null) {
                    continue;
                }
                if (video.hasVideo()) {
                    if (video.isLive || video.isShorts || !ContentGate.allows(video)) {
                        continue;
                    }
                    if (forcedTitle != null && video.getDurationMs() > MAX_SONG_MS) {
                        continue; // a long video, not a song
                    }
                    queue.add(video);
                    items.add(playable(listKey, video, groupTitle));
                    count++;
                } else if (video.hasPlaylist()) {
                    items.add(folder(PLAYLIST + video.playlistId, video, groupTitle));
                    count++;
                } else if (video.channelId != null && (video.isChannel() || !profile().isKid)) {
                    if (!profile().isKid || profile().isChannelApproved(video.channelId)) {
                        items.add(folder(CHANNEL + video.channelId, video, groupTitle));
                        count++;
                    }
                }
            }
            if (forcedTitle != null) {
                sharedCount = count;
            }
            mLists.put(listKey, queue);
        }
        return items;
    }

    /** A song: with the names and the cover from MusicBrainz when they are known. */
    private MediaDescriptionCompat songDescription(String mediaId, Video video, Bundle extras) {
        return songDescription(mediaId, video, extras, false);
    }

    /** withDuration: «Artista · 3:45» (search results). */
    private MediaDescriptionCompat songDescription(String mediaId, Video video, Bundle extras, boolean withDuration) {
        MusicArt.Info info = MusicArt.cached(this, video.videoId);
        String title = info != null && info.track != null ? info.track : video.getTitle();
        String artist = info != null && info.artist != null ? info.artist : MusicArt.cleanAuthor(video.getAuthor());
        String subtitle = artist;
        long duration = video.getDurationMs();
        if (withDuration && duration > 0) {
            subtitle = (TextUtils.isEmpty(artist) ? "" : artist + " · ") + formatDuration(duration);
        }
        return new MediaDescriptionCompat.Builder()
                .setMediaId(mediaId)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIconUri(CarArtProvider.uriForSong(this, video))
                .setExtras(extras)
                .build();
    }

    private static String formatDuration(long ms) {
        long total = ms / 1000;
        long hours = total / 3600;
        long minutes = (total % 3600) / 60;
        long seconds = total % 60;
        return hours > 0 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
                : String.format(java.util.Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    private static final long SHORT_MS = 60_000;

    /**
     * Artists (channels) or albums (lists) found. The artists' own music channels («- Topic»,
     * VEVO) and YouTube Music's albums (lists OLAK5uy_…) first.
     */
    private List<MediaItem> folderResults(List<MediaGroup> groups, boolean artists) {
        List<MediaItem> best = new ArrayList<>();
        List<MediaItem> rest = new ArrayList<>();
        try {
            java.util.Set<String> seen = new java.util.HashSet<>();
            FamilyProfile profile = profile();
            for (Video video : videosOf(groups)) {
                if (best.size() + rest.size() >= MAX_ITEMS) {
                    break;
                }
                if (artists) {
                    if (video.channelId == null || video.hasVideo() || video.hasPlaylist() || !seen.add(video.channelId)
                            || (profile.isKid && !profile.isChannelApproved(video.channelId))) {
                        continue;
                    }
                    String author = video.getAuthor() != null ? video.getAuthor() : video.getTitle();
                    boolean music = author != null && (author.endsWith(" - Topic") || author.toUpperCase(java.util.Locale.ROOT).contains("VEVO"));
                    (music ? best : rest).add(folder(CHANNEL + video.channelId, video, music ? L.t("Artistas") : L.t("Otros canales")));
                } else {
                    if (!video.hasPlaylist() || !seen.add(video.playlistId)) {
                        continue;
                    }
                    boolean album = video.playlistId.startsWith("OLAK5uy_");
                    (album ? best : rest).add(folder(PLAYLIST + video.playlistId, video, album ? L.t("Álbumes") : L.t("Otras listas")));
                }
            }
        } catch (RuntimeException e) {
            es.myfamilytube.FamilyDiagnostics.instance(this).log("Música: error al preparar la búsqueda: " + e);
        }
        best.addAll(rest);
        return best;
    }

    private List<MediaItem> safeSearch(String parentId, List<MediaGroup> groups) {
        try {
            return searchResults(parentId, groups);
        } catch (RuntimeException e) {
            es.myfamilytube.FamilyDiagnostics.instance(this).log("Música: error al preparar la búsqueda: " + e);
            return new ArrayList<>();
        }
    }

    /**
     * Search results, a bit filtered: the songs first (with their length), then lists and
     * channels, and at the end «Otros resultados»: what lasts less than a minute.
     */
    private List<MediaItem> searchResults(String parentId, List<MediaGroup> groups) {
        List<Video> songs = new ArrayList<>();
        List<Video> others = new ArrayList<>();
        List<MediaItem> folders = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        FamilyProfile profile = profile();
        for (Video video : videosOf(groups)) {
            if (songs.size() + others.size() + folders.size() >= MAX_ITEMS) {
                break;
            }
            if (video.hasVideo()) {
                if (video.isLive || !ContentGate.allows(video) || !seen.add(video.videoId)
                        || (video.isShorts && !ContentGate.allowsShorts())) {
                    continue;
                }
                long duration = video.getDurationMs();
                if (video.isShorts || (duration > 0 && duration < SHORT_MS) || duration > MAX_SONG_MS || !SearchRank.looksLikeMusic(video)) {
                    others.add(video);
                } else {
                    songs.add(video);
                }
            } else if (video.hasPlaylist()) {
                if (seen.add("pl:" + video.playlistId)) {
                    folders.add(folder(PLAYLIST + video.playlistId, video, L.t("Listas y canales")));
                }
            } else if (video.channelId != null && (!profile.isKid || profile.isChannelApproved(video.channelId))) {
                if (seen.add("ch:" + video.channelId)) {
                    folders.add(folder(CHANNEL + video.channelId, video, L.t("Listas y canales")));
                }
            }
        }
        List<MediaItem> items = new ArrayList<>();
        items.addAll(searchSongs(parentId + "#songs", SearchRank.sort(songs), L.t("Canciones")));
        items.addAll(folders);
        items.addAll(searchSongs(parentId + "#others", others, L.t("Otros resultados")));
        return items;
    }

    private List<MediaItem> searchSongs(String listKey, List<Video> videos, String groupTitle) {
        List<MediaItem> items = new ArrayList<>();
        mLists.put(listKey, videos);
        for (Video video : videos) {
            Bundle extras = new Bundle();
            extras.putString(STYLE_GROUP, groupTitle);
            items.add(new MediaItem(songDescription(VIDEO + video.videoId + "@" + listKey, video, extras, true), MediaItem.FLAG_PLAYABLE));
        }
        return items;
    }

    private MediaItem playable(String listKey, Video video, String groupTitle) {
        Bundle extras = new Bundle();
        if (groupTitle != null) {
            extras.putString(STYLE_GROUP, groupTitle);
        }
        return new MediaItem(songDescription(VIDEO + video.videoId + "@" + listKey, video, extras), MediaItem.FLAG_PLAYABLE);
    }

    /** The names of YouTube lists shown, to name them in the tabs of the most listened. */
    private final java.util.Map<String, String> mListTitles = new java.util.concurrent.ConcurrentHashMap<>();

    private MediaItem browsable(String id, String title, String subtitle, Uri icon, String groupTitle, int playableStyle) {
        if (id != null && title != null && id.startsWith(PLAYLIST)) {
            mListTitles.put(id, title);
        }
        Bundle extras = new Bundle();
        extras.putInt(STYLE_PLAYABLE, playableStyle);
        if (groupTitle != null) {
            extras.putString(STYLE_GROUP, groupTitle);
        }
        MediaDescriptionCompat description = new MediaDescriptionCompat.Builder()
                .setMediaId(id)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIconUri(icon)
                .setExtras(extras)
                .build();
        return new MediaItem(description, MediaItem.FLAG_BROWSABLE);
    }

    private MediaItem folder(String id, Video video, String groupTitle) {
        mFolders.put(id, video);
        String title = !TextUtils.isEmpty(video.getTitle()) ? video.getTitle() : video.getAuthor();
        return browsable(id, title, id.startsWith(PLAYLIST) ? video.getAuthor() : null,
                CarArtProvider.uriFor(this, video.getCardImageUrl()), groupTitle, STYLE_LIST);
    }

    private void disposeActions() {
        for (Disposable action : mActions) {
            action.dispose();
        }
        mActions.clear();
    }

    // ---------------------------------------------------------------- playback

    private void playFromList(String listKey, String videoId) {
        if (listKey != null && (listKey.startsWith(LOCAL_LIST) || listKey.startsWith(PLAYLIST))) {
            String listName = listKey.startsWith(LOCAL_LIST) ? LocalLists.name(this, listKey.substring(LOCAL_LIST.length()))
                    : mListTitles.get(listKey);
            ListPlays.record(this, listKey, listName);
        }
        List<Video> queue = mLists.get(listKey);
        Video start = null;
        if (queue != null) {
            for (Video video : queue) {
                if (videoId.equals(video.videoId)) {
                    start = video;
                    break;
                }
            }
        }
        if (start == null) {
            start = Video.from(videoId);
            queue = new ArrayList<>();
            queue.add(start);
        } else if (listKey.startsWith(SEARCH) || isLooseShelf(listKey)) {
            // A song picked from a search: the other results are mostly versions of the same song,
            // so only that one is queued and similar songs (not versions) follow it.
            // The same with a loose song from the home shelves («Escuchado recientemente», «Para ti»…):
            // the rest of the shelf are songs heard before, and the music kept going back to them.
            queue = new ArrayList<>();
            queue.add(start);
        }
        playQueue(queue, start);
    }

    /** A shelf of the home tabs (not a list, album, artist, style or mix of your choosing). */
    private static boolean isLooseShelf(String listKey) {
        return listKey == null || listKey.isEmpty() || listKey.startsWith("tab:") || listKey.equals(ROOT);
    }

    /**
     * «Reproducir a continuación»: the song goes right after the one playing (out of where it was
     * later in the queue). With nothing playing, it simply plays.
     */
    private void playNext(String mediaId) {
        if (mediaId == null || !mediaId.startsWith(VIDEO)) {
            return;
        }
        String rest = mediaId.substring(VIDEO.length());
        int at = rest.indexOf('@');
        String videoId = at > 0 ? rest.substring(0, at) : rest;
        String listKey = at > 0 ? rest.substring(at + 1) : "";
        if (!mPlayer.isActive() || mIndex < 0 || mIndex >= mQueue.size()) {
            playFromList(listKey, videoId);
            return;
        }
        Video video = null;
        List<Video> list = mLists.get(listKey);
        if (list != null) {
            for (Video candidate : list) {
                if (videoId.equals(candidate.videoId)) {
                    video = candidate;
                    break;
                }
            }
        }
        if (video == null) {
            video = Video.from(videoId);
        }
        if (videoId.equals(mQueue.get(mIndex).videoId)) {
            return; // it's the one playing
        }
        for (int i = mQueue.size() - 1; i > mIndex; i--) {
            if (videoId.equals(mQueue.get(i).videoId)) {
                mQueue.remove(i);
            }
        }
        // After the ones already chosen with «a continuación», in the order they were chosen
        int insert = mIndex + 1;
        while (insert < mQueue.size() && mPlayNext.contains(mQueue.get(insert))) {
            insert++;
        }
        mQueue.add(insert, video);
        mPlayNext.add(video);
        if (mOriginalOrder != null && !mOriginalOrder.contains(video)) {
            mOriginalOrder.add(video);
        }
        updateSessionQueue();
        updateCache();
        lookUpSong(video);
    }

    /** Songs chosen with «Reproducir a continuación» not played yet (they stay next when shuffling). */
    private final java.util.Set<Video> mPlayNext = new java.util.LinkedHashSet<>();

    /** Spotify-like: the rest of the list plays after it, then YouTube's own "up next". */
    private void playQueue(List<Video> queue, Video start) {
        if (FamilyProfiles.instance(this).isTimeUp(profile())) {
            showError(L.t("Se ha acabado el tiempo de hoy"));
            return;
        }
        if (!ContentGate.allowsPlayback(this, start)) {
            showError(L.t("Este vídeo no está permitido en este perfil"));
            return;
        }
        mError = null;
        // The phone player and the car share the engine: the car takes it
        PlaybackView current = PlaybackPresenter.instance(this).getView();
        if (current != null && !(current instanceof CarPlayer)) {
            current.finishReally();
        }
        mQueue.clear();
        mQueue.addAll(queue);
        mPlayNext.clear();
        mAutoAdded.clear();
        mOriginalOrder = null;
        if (mShuffle && mQueue.size() > 1) {
            // the chosen song first, the rest of the list in any order
            mOriginalOrder = new ArrayList<>(mQueue);
            int at = mQueue.indexOf(start);
            Video first = at >= 0 ? mQueue.remove(at) : null;
            java.util.Collections.shuffle(mQueue, mRandom);
            if (first != null) {
                mQueue.add(0, first);
            }
        }
        mQueueGeneration++;
        mExtending = false;
        mWaitingForMore = false;
        int index = mQueue.indexOf(start);
        mSkipsInARow = 0;
        mSession.setActive(true);
        playAt(index >= 0 ? index : 0);
    }

    // ---------------------------------------------------------------- the car's own list

    /** The list being played (the rest of the chosen list, then YouTube's "up next"). */
    private final List<Video> mQueue = new ArrayList<>();
    private int mIndex = -1;
    private CarSongCache mCache;
    private String mRecordedId;
    private final java.util.concurrent.ExecutorService mWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final int SAVE_AHEAD = 3;
    private static final int KEEP_BEHIND = 4;

    private void playAt(int index) {
        if (index < 0 || index >= mQueue.size()) {
            stopPlayback(false);
            return;
        }
        mIndex = index;
        Video video = mQueue.get(index);
        mPlayNext.remove(video);
        notePlayed(video);
        if (FamilyProfiles.instance(this).isTimeUp(profile())) {
            showError(L.t("Se ha acabado el tiempo de hoy"));
            return;
        }
        if (!ContentGate.allowsPlayback(this, video)) {
            onFinishRequested(); // not for this profile: the next one
            return;
        }
        mError = null;
        mPendingSeekMs = -1;
        mPendingPlay = null;
        if (mCast != null && mCast.isCasting()) {
            // Sending to the Chromecast: the song plays there
            castSong(video, 0, true);
            updateState();
            updateSessionQueue();
            updateCache();
            lookUpSong(video);
            return;
        }
        File saved = mPlayer.isVideoMode() ? null : mCache.get(video.videoId); // the saved copy has no picture
        if (saved != null) {
            // Already on the phone: plays even without coverage
            mPlayer.playLocal(video, saved);
        } else {
            // The engine plays only this one; at its end the car's list chooses the next
            Playlist playlist = Playlist.instance();
            playlist.clear();
            playlist.add(video);
            playlist.setCurrent(video);
            video.fromQueue = true;
            mPlayer.play(video);
            mPlayer.setPlayWhenReady(true);
        }
        updateState();
        updateSessionQueue();
        updateCache();
        lookUpSong(video);
        for (int i = mIndex + 1; i < Math.min(mQueue.size(), mIndex + 4); i++) {
            lookUpSong(mQueue.get(i)); // the next covers ready before they play (1 search per second)
        }
    }

    /** Album, cover and clean names from MusicBrainz for the song now playing (and the next ones) (shown when they arrive). */
    private void lookUpSong(Video video) {
        if (video == null || video.videoId == null || MusicArt.cached(this, video.videoId) != null) {
            return;
        }
        String videoId = video.videoId;
        String title = video.getTitle();
        String author = video.getAuthor();
        mWorker.execute(() -> {
            if (MusicArt.lookup(this, videoId, title, author) != null) {
                mHandler.post(() -> {
                    Video current = mPlayer.isActive() ? mPlayer.current() : null;
                    if (current != null && videoId.equals(current.videoId)) {
                        updateState();
                    }
                });
            }
        });
    }

    /** A song listened to for about half a minute counts for the tabs («Para ti», artists, styles…). */
    private void recordListening() {
        Video video = mPlayer.isActive() ? mPlayer.current() : null;
        if (video == null || video.videoId == null || video.videoId.equals(mRecordedId) || mPlayer.uiPosition() < 25_000) {
            return;
        }
        mRecordedId = video.videoId;
        String videoId = video.videoId;
        String title = video.getTitle();
        String author = video.getAuthor();
        String channelId = video.channelId;
        String image = video.getCardImageUrl();
        MusicTaste taste = taste();
        mWorker.execute(() -> {
            taste.record(videoId, title, author, channelId, image, MusicArt.lookup(this, videoId, title, author));
            MusicStats.songHeard(this);
            mHandler.post(this::tasteChanged);
        });
    }

    private int mHeardSinceRefresh;

    /** Every few songs heard, «Para ti» and the tabs are made again with what you listen to now. */
    private void tasteChanged() {
        if (++mHeardSinceRefresh < 3) {
            return;
        }
        mHeardSinceRefresh = 0;
        refreshSuggestions();
    }

    private void refreshSuggestions() {
        List<String> stale = new ArrayList<>();
        for (String id : mChildren.keySet()) {
            if (id.equals(ROOT) || id.startsWith(TAB_FOR_YOU)) {
                stale.add(id);
            }
        }
        for (String id : stale) {
            mChildren.remove(id);
            mChildrenTime.remove(id);
        }
        mTabs = null;
        notifyChildrenChanged(ROOT);
        notifyChildrenChanged(TAB_FOR_YOU);
    }

    /** The queue, for the car's «A continuación» and the phone. */
    // ---------------------------------------------------------------- in order or shuffled

    private boolean mShuffle;
    /** The list in its own order while it is shuffled (to go back to it). */
    private List<Video> mOriginalOrder;

    /**
     * Shuffle on: what is left of the list after the current song, in any order. Off: the rest of
     * the list again in its order, from the current song (like YouTube Music).
     */
    private void setShuffle(boolean on) {
        if (on == mShuffle) {
            return;
        }
        mShuffle = on;
        getSharedPreferences("music_player", MODE_PRIVATE).edit().putBoolean("shuffle", on).apply();
        mSession.setShuffleMode(on ? PlaybackStateCompat.SHUFFLE_MODE_ALL : PlaybackStateCompat.SHUFFLE_MODE_NONE);
        int from = mIndex + 1;
        if (from < 0 || from > mQueue.size()) {
            from = 0;
        }
        List<Video> rest = new ArrayList<>(mQueue.subList(from, mQueue.size()));
        if (on) {
            mOriginalOrder = new ArrayList<>(mQueue);
            java.util.Collections.shuffle(rest, mRandom);
        } else if (mOriginalOrder != null) {
            List<Video> ordered = new ArrayList<>();
            Video current = mIndex >= 0 && mIndex < mQueue.size() ? mQueue.get(mIndex) : null;
            int at = current != null ? mOriginalOrder.indexOf(current) : -1;
            for (int i = at + 1; i < mOriginalOrder.size(); i++) {
                if (rest.contains(mOriginalOrder.get(i))) {
                    ordered.add(mOriginalOrder.get(i));
                }
            }
            for (int i = 0; i <= at; i++) { // songs of the list before this one that haven't played yet
                if (rest.contains(mOriginalOrder.get(i)) && !ordered.contains(mOriginalOrder.get(i))) {
                    ordered.add(mOriginalOrder.get(i));
                }
            }
            for (Video video : rest) { // similar songs added later
                if (!ordered.contains(video)) {
                    ordered.add(video);
                }
            }
            rest = ordered;
            mOriginalOrder = null;
        }
        // The songs chosen with «Reproducir a continuación» stay next, in their order
        List<Video> chosen = new ArrayList<>();
        for (Video video : mPlayNext) {
            if (rest.remove(video)) {
                chosen.add(video);
            }
        }
        rest.addAll(0, chosen);
        while (mQueue.size() > from) {
            mQueue.remove(mQueue.size() - 1);
        }
        mQueue.addAll(rest);
        updateSessionQueue();
        updateCache();
        updateState();
    }

    private void updateSessionQueue() {
        List<MediaSessionCompat.QueueItem> items = new ArrayList<>();
        int from = Math.max(0, mIndex - 5);
        int to = Math.min(mQueue.size(), from + 60);
        for (int i = from; i < to; i++) {
            Video video = mQueue.get(i);
            if (video.videoId == null) {
                continue;
            }
            items.add(new MediaSessionCompat.QueueItem(songDescription(VIDEO + video.videoId + "@queue", video, null), i));
        }
        mSession.setQueue(items);
        mSession.setQueueTitle(L.t("A continuación"));
    }

    /** Saves the next songs while there is coverage and keeps only the last few played. */
    private void updateCache() {
        List<String> keep = new ArrayList<>();
        for (int i = Math.max(0, mIndex - KEEP_BEHIND); i <= mIndex && i < mQueue.size(); i++) {
            keep.add(mQueue.get(i).videoId);
        }
        List<String> ahead = new ArrayList<>();
        for (int i = mIndex + 1; i < mQueue.size() && ahead.size() < SAVE_AHEAD; i++) {
            Video next = mQueue.get(i);
            if (next.videoId != null && !next.isLive && ContentGate.allowsPlayback(this, next)) {
                ahead.add(next.videoId);
            }
        }
        // with the video on the phone, nothing is saved ahead: downloading (or going through) the
        // next songs at the same time made the picture stutter
        mCache.update(keep, mPlayer.isVideoMode() ? new ArrayList<>() : ahead);
        if (mQueue.size() - 1 - mIndex < SAVE_AHEAD) {
            extendQueue(); // the list is ending: add what YouTube plays next
        }
    }

    private boolean mExtending;
    /** The list ended while looking for more songs: play the first one found. */
    private boolean mWaitingForMore;
    private int mQueueGeneration;
    private static final int MAX_SIMILAR = 20;

    /**
     * When the list is ending, songs similar to the last one (YouTube's mix of that song, like
     * a radio), so the music never stops. If there is no mix, the related videos.
     */
    private void extendQueue() {
        if (mExtending || mQueue.isEmpty()) {
            return;
        }
        // Like YouTube Music's radio: not always the mix of the very last song (it ends up going
        // round the same songs), but of one of the last few, for more variety
        int from = Math.max(0, mQueue.size() - 3);
        Video last = mQueue.get(from + mRandom.nextInt(mQueue.size() - from));
        if (last.videoId == null) {
            last = mQueue.get(mQueue.size() - 1);
        }
        if (last.videoId == null) {
            return;
        }
        mExtending = true;
        String seed = last.videoId;
        int generation = mQueueGeneration;
        boolean[] handled = {false};
        io.reactivex.functions.Consumer<MediaGroup> onMix = group -> {
            if (handled[0] || generation != mQueueGeneration) {
                return;
            }
            handled[0] = true;
            int added = group != null ? addSimilar(group.getMediaItems()) : 0;
            if (added > 0) {
                extended(added);
            } else {
                relatedSongs(seed, generation);
            }
        };
        mActions.add(mixObserve(seed).subscribe(
                group -> mHandler.post(() -> safeAccept(onMix, group)),
                error -> mHandler.post(() -> safeAccept(onMix, null)),
                () -> mHandler.post(() -> safeAccept(onMix, null))));
    }

    private static void safeAccept(io.reactivex.functions.Consumer<MediaGroup> consumer, MediaGroup group) {
        try {
            consumer.accept(group);
        } catch (Exception e) {
            // nothing more to add
        }
    }

    /** No mix: the videos YouTube suggests next to the song. */
    private void relatedSongs(String seed, int generation) {
        mActions.add(YouTubeServiceManager.instance().getMediaItemService().getMetadataObserve(seed)
                .subscribe(metadata -> mHandler.post(() -> {
                    if (generation != mQueueGeneration) {
                        return;
                    }
                    List<com.liskovsoft.mediaserviceinterfaces.data.MediaItem> found = new ArrayList<>();
                    if (metadata != null && metadata.getNextVideo() != null) {
                        found.add(metadata.getNextVideo());
                    }
                    if (metadata != null && metadata.getSuggestions() != null) {
                        for (MediaGroup group : metadata.getSuggestions()) {
                            if (group != null && group.getMediaItems() != null) {
                                found.addAll(group.getMediaItems());
                            }
                        }
                    }
                    extended(addSimilar(found));
                }), error -> mHandler.post(() -> {
                    if (generation == mQueueGeneration) {
                        extended(0);
                    }
                })));
    }

    private final java.util.Random mRandom = new java.util.Random();
    private static final long HEARD_RECENTLY_MS = 12L * 60 * 60 * 1000; // not again so soon
    private static final long HEARD_VERY_RECENTLY_MS = 2L * 60 * 60 * 1000;

    /**
     * Adds songs from YouTube's mix, choosing them the way YouTube Music's radio does: no song
     * heard in the last hours (nor another version of it, nor one already in the queue), and the
     * artists spread out (not the same one twice in a row, at most two in each batch).
     */
    private int addSimilar(List<com.liskovsoft.mediaserviceinterfaces.data.MediaItem> items) {
        if (items == null) {
            return 0;
        }
        int added = addSimilar(items, HEARD_RECENTLY_MS);
        if (added == 0) {
            added = addSimilar(items, HEARD_VERY_RECENTLY_MS); // better than stopping the music
        }
        return added;
    }

    private int addSimilar(List<com.liskovsoft.mediaserviceinterfaces.data.MediaItem> items, long heardWindow) {
        MusicTaste taste = taste();
        java.util.Set<String> heard = taste.heardSince(System.currentTimeMillis() - heardWindow);
        // The songs already in the queue (the last 40): no other versions of them
        List<String> keys = new ArrayList<>();
        for (int i = Math.max(0, mQueue.size() - 40); i < mQueue.size(); i++) {
            Video queued = mQueue.get(i);
            keys.add(MusicArt.songKey(queued.getTitle(), queued.getAuthor()));
        }
        List<Video> candidates = new ArrayList<>();
        for (com.liskovsoft.mediaserviceinterfaces.data.MediaItem item : items) {
            Video video = item != null ? Video.from(item) : null;
            if (video == null || video.videoId == null || video.isLive || video.isShorts || containsVideo(video.videoId)
                    || video.getDurationMs() > MAX_SONG_MS || !ContentGate.allows(video) || taste.isHidden(video.videoId)) {
                continue;
            }
            String key = MusicArt.songKey(video.getTitle(), video.getAuthor());
            if (heard.contains(video.videoId) || heard.contains(key) || playedWithin(video, heardWindow)) {
                continue; // heard a moment ago (also if it sounded less than half a minute)
            }
            if (isVersionOf(video, keys)) {
                continue; // another version (remix, live, cover…) of a song already in the queue
            }
            keys.add(key);
            candidates.add(video);
        }
        // The artists spread out
        java.util.Map<String, Integer> perArtist = new java.util.HashMap<>();
        List<String> lastArtists = new ArrayList<>();
        for (int i = Math.max(0, mQueue.size() - 2); i < mQueue.size(); i++) {
            lastArtists.add(artistOf(mQueue.get(i)));
        }
        int added = 0;
        boolean progress = true;
        while (added < MAX_SIMILAR && progress && !candidates.isEmpty()) {
            progress = false;
            for (java.util.Iterator<Video> it = candidates.iterator(); it.hasNext() && added < MAX_SIMILAR; ) {
                Video video = it.next();
                String artist = artistOf(video);
                int count = perArtist.containsKey(artist) ? perArtist.get(artist) : 0;
                if (count >= 2 || lastArtists.contains(artist)) {
                    continue;
                }
                it.remove();
                mQueue.add(video);
                mAutoAdded.add(video);
                perArtist.put(artist, count + 1);
                lastArtists.add(artist);
                if (lastArtists.size() > 2) {
                    lastArtists.remove(0);
                }
                added++;
                progress = true;
                break; // back to the start: the best placed of YouTube's mix first
            }
        }
        return added;
    }

    /** Songs added on their own to the queue (similar ones), not chosen by you. */
    private final java.util.Set<Video> mAutoAdded = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /**
     * What has sounded in this session (video id and song name → when), also songs skipped
     * before half a minute, which don't count as listened in {@link MusicTaste}.
     */
    private final java.util.LinkedHashMap<String, Long> mPlayedAt = new java.util.LinkedHashMap<String, Long>() {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, Long> eldest) {
            return size() > 400;
        }
    };
    private static final long PLAYED_RECENTLY_MS = 3L * 60 * 60 * 1000;

    private void notePlayed(Video video) {
        if (video == null || video.videoId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        mPlayedAt.remove(video.videoId);
        mPlayedAt.put(video.videoId, now);
        String key = MusicArt.songKey(video.getTitle(), video.getAuthor());
        if (!TextUtils.isEmpty(key)) {
            mPlayedAt.remove("k:" + key);
            mPlayedAt.put("k:" + key, now);
        }
    }

    private boolean playedWithin(Video video, long window) {
        long since = System.currentTimeMillis() - window;
        Long byId = video.videoId != null ? mPlayedAt.get(video.videoId) : null;
        if (byId != null && byId >= since) {
            return true;
        }
        String key = MusicArt.songKey(video.getTitle(), video.getAuthor());
        Long byKey = TextUtils.isEmpty(key) ? null : mPlayedAt.get("k:" + key);
        return byKey != null && byKey >= since;
    }

    private boolean playedRecently(Video video) {
        return playedWithin(video, PLAYED_RECENTLY_MS);
    }

    /** Who sings it (guessed from the title and channel), to spread the artists out. */
    private static String artistOf(Video video) {
        MusicArt.Info info = MusicArt.guess(video.getTitle(), video.getAuthor());
        String artist = info != null && !TextUtils.isEmpty(info.artist) ? info.artist : video.getAuthor();
        return artist != null ? MusicArt.normalize(artist) : "";
    }

    /** The same song as one of these, in another version: same name, or its title carries that name. */
    private static boolean isVersionOf(Video video, List<String> keys) {
        String key = MusicArt.songKey(video.getTitle(), video.getAuthor());
        String title = " " + MusicArt.normalize(video.getTitle()) + " ";
        for (String other : keys) {
            if (other.isEmpty()) {
                continue;
            }
            if (other.equals(key)) {
                return true;
            }
            if (other.length() >= 5 && title.contains(" " + other + " ")) {
                return true;
            }
        }
        return false;
    }

    private void extended(int added) {
        mExtending = false;
        if (added > 0) {
            updateSessionQueue();
            updateCache();
        }
        if (mWaitingForMore) {
            mWaitingForMore = false;
            if (mIndex + 1 < mQueue.size()) {
                playAt(mIndex + 1);
            } else {
                stopPlayback(false);
            }
        }
    }

    private boolean containsVideo(String videoId) {
        for (Video video : mQueue) {
            if (videoId.equals(video.videoId)) {
                return true;
            }
        }
        return false;
    }

    private void next() {
        // Songs added on their own (similar ones) that already sounded a moment ago are skipped:
        // the music doesn't go back to them
        while (mIndex + 1 < mQueue.size() && mAutoAdded.contains(mQueue.get(mIndex + 1))
                && playedRecently(mQueue.get(mIndex + 1))) {
            mQueue.remove(mIndex + 1);
        }
        if (mIndex + 1 < mQueue.size()) {
            playAt(mIndex + 1);
            return;
        }
        // The list has ended: similar songs (it waits for them if they are still on their way)
        mWaitingForMore = true;
        extendQueue();
        if (!mExtending) {
            mWaitingForMore = false;
            stopPlayback(false);
        }
    }

    private void previous() {
        if (mIndex > 0) {
            playAt(mIndex - 1);
        } else if (mPlayer.isActive()) {
            mPlayer.uiSeek(0);
        }
    }

    private void playFromSearch(String query) {
        if (TextUtils.isEmpty(query)) {
            // "Play MyFamilyTube": continue, or start with the music home
            if (mPlayer.uiHasMedia()) {
                mPlayer.uiSetPlayWhenReady(true);
                return;
            }
            load(TAB_HOME, items -> playFirst(items));
            return;
        }
        load(SEARCH + query, this::playFirst);
    }

    private void playFirst(List<MediaItem> items) {
        for (MediaItem item : items) {
            String id = item.getMediaId();
            if (item.isPlayable() && id != null && id.startsWith(VIDEO)) {
                playMediaId(id);
                return;
            }
        }
        showError(L.t("No se ha encontrado nada para reproducir"));
    }

    private void playMediaId(String mediaId) {
        if (mediaId == null || !mediaId.startsWith(VIDEO)) {
            return;
        }
        String rest = mediaId.substring(VIDEO.length());
        int at = rest.indexOf('@');
        String videoId = at > 0 ? rest.substring(0, at) : rest;
        String listKey = at > 0 ? rest.substring(at + 1) : "";
        playFromList(listKey, videoId);
    }

    private void stopPlayback(boolean release) {
        if (mPlayer.isActive()) {
            mPlayer.uiSetPlayWhenReady(false);
        }
        if (release) {
            mPlayer.release();
        }
        mHandler.removeCallbacks(mTick);
        stopForegroundCompat(true);
        updateState();
    }

    private void showError(String message) {
        mError = message;
        if (mPlayer.isActive()) {
            mPlayer.uiSetPlayWhenReady(false);
        }
        updateState();
    }

    @Override
    public void onStateChanged() {
        if (mPendingSeekMs >= 0 && !mPlayer.isLocal() && !mPlayer.isRemote() && mPlayer.uiState() == com.google.android.exoplayer2.Player.STATE_READY) {
            long position = mPendingSeekMs;
            mPendingSeekMs = -1;
            mPlayer.uiSeek(position); // went on from the saved copy: same point of the song
        }
        if (mPendingPlay != null && !mPlayer.isLocal() && !mPlayer.isRemote() && mPlayer.uiState() == com.google.android.exoplayer2.Player.STATE_READY) {
            boolean play = mPendingPlay;
            mPendingPlay = null;
            if (mPlayer.getPlayWhenReady() != play) {
                mPlayer.setPlayWhenReady(play); // what the screen shows is what is heard
                return;
            }
        }
        updateState();
    }

    @Override
    public void onFinishRequested() {
        // End of a video with nothing queued, or a video the profile can't see: go on with the next one
        // (also when a song can't be loaded, e.g. no coverage: the next one may be saved on the phone)
        if (mSkipsInARow++ < 5) {
            next();
        } else {
            stopPlayback(false);
        }
    }

    /** Kids' time also runs in the car. */
    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            int seconds = (int) Math.min(60, Math.max(0, (now - mLastTickMs) / 1000));
            mLastTickMs = now;
            recordListening();
            FamilyProfile current = profile();
            if (current.isKid && mPlayer.isActive() && mPlayer.uiIsPlaying()) {
                FamilyProfiles.instance(CarMusicService.this).addUsedSeconds(current, seconds);
                if (FamilyProfiles.instance(CarMusicService.this).isTimeUp(current)) {
                    showError(L.t("Se ha acabado el tiempo de hoy"));
                    return;
                }
            }
            mHandler.postDelayed(this, 30_000);
        }
    };

    private void updateState() {
        boolean active = mPlayer.isActive();
        boolean playing = active && mPlayer.uiPlayWhenReady();
        int exoState = active ? mPlayer.uiState() : Player.STATE_IDLE;
        int state;
        if (mError != null) {
            state = PlaybackStateCompat.STATE_ERROR;
        } else if (!active) {
            state = PlaybackStateCompat.STATE_NONE;
        } else if (exoState == Player.STATE_BUFFERING || (exoState == Player.STATE_IDLE && playing)) {
            state = PlaybackStateCompat.STATE_BUFFERING;
        } else if (playing && exoState == Player.STATE_READY) {
            state = PlaybackStateCompat.STATE_PLAYING;
        } else {
            state = PlaybackStateCompat.STATE_PAUSED;
        }
        long actions = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE
                | PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_STOP
                | PlaybackStateCompat.ACTION_SKIP_TO_NEXT | PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                | PlaybackStateCompat.ACTION_SEEK_TO | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
                | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH | PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM
                | PlaybackStateCompat.ACTION_SET_SHUFFLE_MODE;
        PlaybackStateCompat.Builder builder = new PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(state, active ? mPlayer.uiPosition() : 0, playing ? 1.0f : 0f)
                .setBufferedPosition(active ? mPlayer.uiBuffered() : 0)
                .setActiveQueueItemId(mIndex >= 0 ? mIndex : MediaSessionCompat.QueueItem.UNKNOWN_ID);
        if (mError != null) {
            builder.setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, mError);
        }
        if (active) { // Android Auto shows it next to the controls
            builder.addCustomAction(new PlaybackStateCompat.CustomAction.Builder(ACTION_SHUFFLE,
                    mShuffle ? L.t("Aleatorio: sí") : L.t("Aleatorio: no"),
                    mShuffle ? R.drawable.music_ic_shuffle_on : R.drawable.music_ic_shuffle).build());
        }
        Video playingNow = active ? mPlayer.current() : null;
        if (playingNow != null && playingNow.videoId != null && !profile().isKid) {
            String favourites = LocalLists.idOf(this, FAVOURITES);
            boolean saved = mSavedIds.contains(playingNow.videoId)
                    || (favourites != null && LocalLists.contains(this, favourites, playingNow.videoId));
            builder.addCustomAction(new PlaybackStateCompat.CustomAction.Builder(ACTION_SAVE_SONG,
                    saved ? L.t("Guardada en ") + L.t(FAVOURITES) : L.t("Guardar en ") + L.t(FAVOURITES),
                    saved ? R.drawable.music_ic_saved : R.drawable.music_ic_add).build());
        }
        mSession.setPlaybackState(builder.build());

        Video video = active ? mPlayer.current() : null;
        if (video != null) {
            MusicArt.Info info = MusicArt.cached(this, video.videoId);
            String title = info != null && info.track != null ? info.track
                    : (video.getTitleFull() != null ? video.getTitleFull() : video.getTitle());
            String artist = info != null && info.artist != null ? info.artist : MusicArt.cleanAuthor(video.getAuthor());
            Uri art = CarArtProvider.uriForSong(this, video);
            MediaMetadataCompat.Builder metadata = new MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, video.videoId)
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_TITLE, title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, artist);
            if (info != null && info.album != null) {
                metadata.putString(MediaMetadataCompat.METADATA_KEY_ALBUM, info.album);
                metadata.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_DESCRIPTION, info.album);
            }
            if (info != null && info.genre != null) {
                metadata.putString(MediaMetadataCompat.METADATA_KEY_GENRE, info.genre);
            }
            long duration = mPlayer.uiDuration();
            if (duration > 0) {
                metadata.putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration);
            }
            if (art != null) {
                metadata.putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, art.toString());
                metadata.putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON_URI, art.toString());
            }
            mSession.setMetadata(metadata.build());
        }

        if (playing) {
            if (exoState == Player.STATE_READY) {
                mSkipsInARow = 0;
            }
            startForegroundCompat(video);
            mHandler.removeCallbacks(mTick);
            if (mLastTickMs == 0 || System.currentTimeMillis() - mLastTickMs > 60_000) {
                mLastTickMs = System.currentTimeMillis();
            }
            mHandler.postDelayed(mTick, 30_000);
        } else {
            mHandler.removeCallbacks(mTick);
            stopForegroundCompat(false);
        }
    }

    // ---------------------------------------------------------------- notification (needed to keep playing)

    private void startForegroundCompat(Video video) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID, L.t("Música en el coche"), NotificationManager.IMPORTANCE_LOW);
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
            }
        }
        boolean playing = mPlayer.isActive() && mPlayer.uiPlayWhenReady();
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .addAction(R.drawable.mobile_ic_prev, "Anterior", notificationAction(ACTION_PREVIOUS, 1))
                .addAction(playing ? R.drawable.mobile_ic_pause : R.drawable.mobile_ic_play, playing ? "Pausa" : "Reproducir",
                        notificationAction(ACTION_PLAY_PAUSE, 2))
                .addAction(R.drawable.mobile_ic_next, L.t("Siguiente"), notificationAction(ACTION_NEXT, 3))
                .setSmallIcon(R.drawable.mobile_ic_play)
                .setContentTitle(songTitle(video))
                .setContentText(songArtist(video))
                .setContentIntent(mSession.getController().getSessionActivity())
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setStyle(new androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(mSession.getSessionToken())
                        .setShowActionsInCompactView(0, 1, 2))
                .build();
        try {
            if (!mForeground) {
                Intent self = new Intent(this, CarMusicService.class);
                if (Build.VERSION.SDK_INT >= 26) {
                    startForegroundService(self);
                } else {
                    startService(self);
                }
            }
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            mForeground = true;
        } catch (RuntimeException e) {
            // Android refused: it still plays while Android Auto is connected
        }
    }

    private String songTitle(Video video) {
        if (video == null) {
            return getString(R.string.app_name);
        }
        MusicArt.Info info = MusicArt.cached(this, video.videoId);
        return info != null && info.track != null ? info.track : video.getTitle();
    }

    private String songArtist(Video video) {
        if (video == null) {
            return null;
        }
        MusicArt.Info info = MusicArt.cached(this, video.videoId);
        return info != null && info.artist != null ? info.artist : MusicArt.cleanAuthor(video.getAuthor());
    }

    private void stopForegroundCompat(boolean removeNotification) {
        if (!mForeground) {
            return;
        }
        mForeground = false;
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(removeNotification ? STOP_FOREGROUND_REMOVE : STOP_FOREGROUND_DETACH);
        } else {
            stopForeground(removeNotification);
        }
    }

    private static final String ACTION_PREVIOUS = "es.myfamilymusic.PREVIOUS";
    private static final String ACTION_PLAY_PAUSE = "es.myfamilymusic.PLAY_PAUSE";
    private static final String ACTION_NEXT = "es.myfamilymusic.NEXT";

    private PendingIntent notificationAction(String action, int code) {
        Intent intent = new Intent(this, CarMusicService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getService(this, code, intent, flags);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        // Buttons of the notification (headphones and Bluetooth reach the session directly)
        String action = intent != null ? intent.getAction() : null;
        MediaControllerCompat.TransportControls controls = mSession.getController().getTransportControls();
        if (ACTION_PREVIOUS.equals(action)) {
            controls.skipToPrevious();
        } else if (ACTION_NEXT.equals(action)) {
            controls.skipToNext();
        } else if (ACTION_PLAY_PAUSE.equals(action)) {
            if (mPlayer.isActive() && mPlayer.uiPlayWhenReady()) {
                controls.pause();
            } else {
                controls.play();
            }
        }
        return START_NOT_STICKY;
    }

    // ---------------------------------------------------------------- what the car asks for

    private final class SessionCallback extends MediaSessionCompat.Callback {
        @Override
        public void onPlay() {
            mPendingPlay = null;
            if (mPlayer.isActive() && mPlayer.uiHasMedia()) {
                mError = null;
                mPlayer.uiSetPlayWhenReady(true);
            } else {
                playFromSearch(null);
            }
        }

        @Override
        public void onPause() {
            mPendingPlay = null;
            if (mPlayer.isActive()) {
                mPlayer.uiSetPlayWhenReady(false);
            }
        }

        @Override
        public void onStop() {
            stopPlayback(false);
        }

        @Override
        public void onSkipToNext() {
            mSkipsInARow = 0;
            next();
        }

        @Override
        public void onSkipToPrevious() {
            if (mPlayer.isActive() && mPlayer.uiPosition() > 5000) {
                mPlayer.uiSeek(0);
            } else {
                previous();
            }
        }

        @Override
        public void onSeekTo(long pos) {
            if (mPlayer.isActive()) {
                mPlayer.uiSeek(pos);
                updateState();
            }
        }

        @Override
        public void onPlayFromMediaId(String mediaId, Bundle extras) {
            playMediaId(mediaId);
        }

        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            playFromSearch(query);
        }

        @Override
        public void onCustomAction(String action, Bundle extras) {
            String playlistId = extras != null ? extras.getString(EXTRA_PLAYLIST) : null;
            if (ACTION_HIDE_LIST.equals(action)) {
                setListIsMusic(playlistId, false);
            } else if (ACTION_SHOW_LIST.equals(action)) {
                setListIsMusic(playlistId, true);
            } else if (ACTION_LIST_CREATED.equals(action)) {
                MusicLists.rememberCreated(CarMusicService.this, profile().id, extras != null ? extras.getString(EXTRA_NAME) : null);
                listsChanged();
            } else if (ACTION_LISTS_CHANGED.equals(action)) {
                listsChanged();
            } else if (ACTION_FORGET_SONG.equals(action) || ACTION_HIDE_SONG.equals(action)) {
                removeSong(extras != null ? extras.getString(EXTRA_VIDEO) : null, ACTION_HIDE_SONG.equals(action));
            } else if (ACTION_SAVE_SONG.equals(action)) {
                saveToFavourites();
            } else if (ACTION_PLAY_NEXT.equals(action)) {
                playNext(extras != null ? extras.getString(EXTRA_MEDIA_ID) : null);
            } else if (ACTION_SHUFFLE.equals(action)) {
                setShuffle(!mShuffle);
            } else if (ACTION_PREFS_CHANGED.equals(action)) {
                refreshSuggestions();
            } else if (ACTION_IMPORT_SPOTIFY.equals(action) && extras != null) {
                importSpotify(extras.getString("link"), extras.getString("csv"), extras.getString("json"), extras.getString("name"),
                        extras.getBoolean("update"));
            } else if (ACTION_LANGUAGE_CHANGED.equals(action)) {
                mChildren.clear();
                mChildrenTime.clear();
                mTabs = null;
                notifyChildrenChanged(ROOT);
                updateSessionQueue();
                updateState();
            }
        }

        @Override
        public void onSetShuffleMode(int shuffleMode) {
            setShuffle(shuffleMode == PlaybackStateCompat.SHUFFLE_MODE_ALL || shuffleMode == PlaybackStateCompat.SHUFFLE_MODE_GROUP);
        }

        @Override
        public void onSkipToQueueItem(long id) {
            if (id >= 0 && id < mQueue.size()) {
                mSkipsInARow = 0;
                playAt((int) id);
            }
        }
    }

    static Context appContext() {
        CarMusicService service = sInstance;
        return service != null ? service.getApplicationContext() : null;
    }
}
