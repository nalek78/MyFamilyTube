package es.myfamilytube.ui;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaControllerCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import es.myfamilytube.auto.CarMusicService;
import es.myfamilytube.auto.L;
import es.myfamilytube.profiles.FamilyAccounts;
import es.myfamilytube.profiles.FamilyProfile;
import es.myfamilytube.profiles.FamilyProfiles;

/**
 * My Family Music on the phone, in the style of Spotify and YouTube Music: a greeting, tabs chosen
 * from what the profile listens to, shelves of covers, a floating mini player and a full player
 * coloured after the cover, with the queue («A continuación»). It shows exactly the same music as
 * in the car (it talks to the same service), so the saved songs, the even volume and the
 * parental control work here too.
 */
public class MusicHomeActivity extends MotherActivity {
    private static final String ROOT = "root";
    private static final String HIDDEN_LISTS = "hidden:lists";
    private static final String GROUP_HINT = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT";
    private static final int REQUEST_VOICE = 4901;
    private static final int REQUEST_SPOTIFY_FILE = 4902;
    private static final int BG = 0xFF101114;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    /** Accounts there were before «Añadir cuenta», to spot the new one when sign-in returns. */
    private java.util.Set<String> mAccountsBeforeSignIn;
    private MediaBrowserCompat mBrowser;
    private MediaControllerCompat mController;

    private TextView mAvatar;
    private TextView mTitle;
    private View mBack;
    private View mTop;
    private View mGlow;
    private View mSearchBar;
    private EditText mSearchField;
    private View mTabsScroll;
    private LinearLayout mTabs;
    private RecyclerView mList;
    private View mProgress;
    private TextView mEmpty;
    private View mMini;
    private ImageView mMiniArt;
    private TextView mMiniTitle;
    private TextView mMiniArtist;
    private ImageView mMiniPlay;
    private View mMiniProgress;
    private View mPlayer;
    private View mPlayerArtBox;
    private ImageView mPlayerArt;
    private TextView mPlayerTitle;
    private TextView mPlayerArtist;
    private TextView mPlayerAlbum;
    private TextView mPlayerSource;
    private SeekBar mPlayerSeek;
    private TextView mPlayerTime;
    private TextView mPlayerDuration;
    private ImageView mPlayerPlay;
    private View mQueue;
    private boolean mSeeking;
    private View mVideoBox;
    private android.view.TextureView mVideoView;
    private TextView mModeSong;
    private TextView mModeVideo;
    /** «Vídeo» chosen; the picture plays only while the full player is on screen. */
    private boolean mVideoWanted;
    private MusicSplash mSplash;

    private void hideSplash() {
        if (mSplash != null) {
            mSplash.hide();
        }
    }
    private android.widget.ImageView mPlayerShuffle;
    private boolean mVideoOn; // the picture is on screen
    private boolean mPlayingNow;
    private boolean mResumed;
    private boolean mPlayerClosing;
    private float mVideoAspect = 16f / 9f;
    /** The video in full screen (landscape, only while it lasts). */
    private boolean mFullscreen;
    private View mFull;
    private android.view.TextureView mFullVideo;
    private View mFullControls;
    private ImageView mFullPlay;
    private SeekBar mFullSeek;
    private TextView mFullTime;
    private TextView mFullDuration;
    private TextView mFullTitle;
    private final Runnable mHideFullControls = () -> {
        if (mFullControls != null) {
            mFullControls.animate().alpha(0f).setDuration(200).withEndAction(() -> mFullControls.setVisibility(View.GONE)).start();
        }
    };

    private final MusicAdapter mAdapter = new MusicAdapter();
    private final QueueAdapter mQueueAdapter = new QueueAdapter();
    private final List<MediaItem> mRootTabs = new ArrayList<>();
    /** Where we are: the tab, then what was opened inside it. */
    private final List<Place> mStack = new ArrayList<>();
    private String mSubscribed;
    private boolean mSearching;
    private String mSearchKind = "song";
    private String mLastQuery;
    private String mArtUri;
    private Object mArtSource;
    /** New covers found: draw the lists and the player again (once, not for each cover). */
    private final Runnable mRedrawCovers = () -> {
        mAdapter.notifyDataSetChanged();
        mQueueAdapter.notifyDataSetChanged();
        showPlayback();
    };
    private String mLastError;
    /** The video playing now, to mark it in the lists. */
    private String mPlayingId;
    private String mSource = "";

    private static final class Place {
        final String mediaId;
        final String title;
        final String subtitle;
        final Uri icon;

        Place(String mediaId, CharSequence title, CharSequence subtitle, Uri icon) {
            this.mediaId = mediaId;
            this.title = title != null ? title.toString() : "";
            this.subtitle = subtitle != null ? subtitle.toString() : null;
            this.icon = icon;
        }
    }

    @Override
    protected void initTheme() {
        setTheme(R.style.MobileTheme);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        es.myfamilytube.auto.MusicUser.ensure(this); // one person, no profiles
        L.init(this);
        setContentView(R.layout.music_home);
        L.translate(findViewById(android.R.id.content)); // the layout's texts in the chosen language
        getWindow().setBackgroundDrawableResource(R.color.family_bg); // the start icon was only for the launch
        if (savedInstanceState == null) {
            mSplash = new MusicSplash(this);
            mSplash.show();
            handleShared(getIntent());
        }
        findViews();

        ViewGroup root = findViewById(R.id.music_root);
        keepClearOfCameraAndBars(root);
        mAvatar.setOnClickListener(v -> chooseAccount());
        findViewById(R.id.music_more).setOnClickListener(v -> showMoreMenu());
        mBack.setOnClickListener(v -> onBackPressed());
        findViewById(R.id.music_search).setOnClickListener(v -> openSearch());
        findViewById(R.id.music_cast).setOnClickListener(v -> MusicCastDialog.show(this));
        findViewById(R.id.music_search_close).setOnClickListener(v -> closeSearch());
        findViewById(R.id.music_mic).setOnClickListener(v -> startVoiceSearch());
        mSearchField.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                search(mSearchField.getText().toString());
                return true;
            }
            return false;
        });

        MusicArtLoader.setOnFound(() -> {
            mHandler.removeCallbacks(mRedrawCovers);
            mHandler.postDelayed(mRedrawCovers, 600);
        });
        mList.setLayoutManager(new LinearLayoutManager(this));
        mList.setAdapter(mAdapter);
        mList.setItemViewCacheSize(8);
        RecyclerView queueList = findViewById(R.id.music_queue_list);
        queueList.setLayoutManager(new LinearLayoutManager(this));
        queueList.setAdapter(mQueueAdapter);
        setupPlayer();
        applyColor(0xFF2A3B36);

        FamilyProfiles.instance(this).addListener(() -> mHandler.post(() -> {
            if (!isFinishing()) {
                FamilyAccounts.applyFor(this, FamilyProfiles.instance(this).getCurrent());
                showProfile();
            }
        }));
        showProfile();
        updateHeader();

        // Closed by an error last time? Say what it was (also saved in Diagnóstico)
        String problem = es.myfamilytube.FamilyDiagnostics.instance(this).takePendingProblem();
        if (problem != null && !FamilyProfiles.instance(this).getCurrent().isKid) {
            FamilyDiagnosticsDialog.showProblem(this, problem);
        }

        mBrowser = new MediaBrowserCompat(this, new ComponentName(this, CarMusicService.class), mConnection, null);
        mBrowser.connect();
        // Android 13+: without it the controls with the screen off don't show (the music still plays)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            android.content.SharedPreferences prefs = getSharedPreferences("family_ui", MODE_PRIVATE);
            if (!prefs.getBoolean("notifications_asked", false)
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                prefs.edit().putBoolean("notifications_asked", true).apply();
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 4902);
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        View root = findViewById(R.id.music_root);
        root.post(root::requestApplyInsets); // full screen is applied again when coming back
        onSignInReturned(); // back from adding a Google account?
        showProfile();
        updateHeader();
        mHandler.postDelayed(() -> MobileUpdates.checkOnce(this), 2000);
        es.myfamilytube.auto.MusicStats.appOpened(this);
        mHandler.post(mTicker);
        mResumed = true;
        showCastState();
        applyVideo();
    }

    @Override
    protected void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mTicker);
        mResumed = false;
        applyVideo(); // in the background: only the sound
    }

    @Override
    protected void onDestroy() {
        MusicArtLoader.setOnFound(null);
        mHandler.removeCallbacksAndMessages(null);
        if (mController != null) {
            mController.unregisterCallback(mControllerCallback);
        }
        if (mBrowser != null) {
            mBrowser.disconnect(); // the music keeps playing (the service stays in the foreground)
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (mFullscreen) {
            exitFullscreen();
            return;
        }
        if (mQueue.getVisibility() == View.VISIBLE) {
            mQueue.setVisibility(View.GONE);
            return;
        }
        if (mPlayer.getVisibility() == View.VISIBLE) {
            hidePlayer();
            return;
        }
        if (mSearchBar.getVisibility() == View.VISIBLE) {
            closeSearch();
            return;
        }
        if (mStack.size() > 1) {
            mStack.remove(mStack.size() - 1);
            load(mStack.get(mStack.size() - 1).mediaId);
            return;
        }
        super.onBackPressed();
    }

    private void findViews() {
        mAvatar = findViewById(R.id.family_profile_button);
        mTitle = findViewById(R.id.music_title);
        mBack = findViewById(R.id.music_back);
        mTop = findViewById(R.id.music_top);
        mGlow = findViewById(R.id.music_glow);
        mSearchBar = findViewById(R.id.music_search_bar);
        mSearchField = findViewById(R.id.music_search_field);
        mTabsScroll = findViewById(R.id.music_tabs_scroll);
        mTabs = findViewById(R.id.music_tabs);
        mList = findViewById(R.id.music_list);
        mProgress = findViewById(R.id.music_progress);
        mEmpty = findViewById(R.id.music_empty);
        mMini = findViewById(R.id.music_mini);
        mMiniArt = findViewById(R.id.music_mini_art);
        mMiniTitle = findViewById(R.id.music_mini_title);
        mMiniArtist = findViewById(R.id.music_mini_artist);
        mMiniPlay = findViewById(R.id.music_mini_play);
        mMiniProgress = findViewById(R.id.music_mini_progress);
        mPlayer = findViewById(R.id.music_player);
        mPlayerArtBox = findViewById(R.id.music_player_art_box);
        mPlayerArt = findViewById(R.id.music_player_art);
        mPlayerTitle = findViewById(R.id.music_player_title);
        mPlayerArtist = findViewById(R.id.music_player_artist);
        mPlayerAlbum = findViewById(R.id.music_player_album);
        mPlayerSource = findViewById(R.id.music_player_source);
        mPlayerSeek = findViewById(R.id.music_player_seek);
        mPlayerTime = findViewById(R.id.music_player_time);
        mPlayerDuration = findViewById(R.id.music_player_duration);
        mPlayerPlay = findViewById(R.id.music_player_play);
        mQueue = findViewById(R.id.music_queue);
        mVideoBox = findViewById(R.id.music_player_video_box);
        mVideoView = findViewById(R.id.music_player_video);
        mModeSong = findViewById(R.id.music_mode_song);
        mModeVideo = findViewById(R.id.music_mode_video);
        mVideoBox.setClipToOutline(true);
        mFull = findViewById(R.id.music_fullscreen);
        mFullVideo = findViewById(R.id.music_full_video);
        mFullControls = findViewById(R.id.music_full_controls);
        mFullPlay = findViewById(R.id.music_full_play);
        mFullSeek = findViewById(R.id.music_full_seek);
        mFullTime = findViewById(R.id.music_full_time);
        mFullDuration = findViewById(R.id.music_full_duration);
        mFullTitle = findViewById(R.id.music_full_title);
        clipToRoundedBackground(mMiniArt);
        clipToRoundedBackground(mPlayerArt);
    }

    /**
     * The app runs full screen (like on the TV). The background reaches the top edge, but the
     * title / search bar, the list and the player's top move down just enough to stay clear
     * of the front camera. Nothing at the bottom (the mini player stays where it is).
     */
    private void keepClearOfCameraAndBars(View root) {
        View content = findViewById(R.id.music_content);
        View playerContent = findViewById(R.id.music_player_content);
        View queue = findViewById(R.id.music_queue);
        int density8 = (int) (8 * getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
            }
            if (top == 0) {
                top = statusBarHeight(); // no cutout info: at least the status bar's height
            }
            content.setPadding(content.getPaddingLeft(), top, content.getPaddingRight(), 0);
            playerContent.setPadding(playerContent.getPaddingLeft(), top + density8, playerContent.getPaddingRight(),
                    playerContent.getPaddingBottom());
            queue.setPadding(queue.getPaddingLeft(), top, queue.getPaddingRight(), 0);
            return insets;
        });
        root.requestApplyInsets();
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private static void clipToRoundedBackground(View view) {
        view.setClipToOutline(true); // the picture takes the rounded corners of its background
    }

    // ---------------------------------------------------------------- profile and menu

    private void showProfile() {
        FamilyProfile profile = FamilyProfiles.instance(this).getCurrent();
        FamilyAvatars.apply(mAvatar, profile, false, 0);
    }

    // ---------------------------------------------------------------- the Google account (optional)

    /** No account, one of the accounts signed in on this phone, or sign in a new one. */
    private void chooseAccount() {
        List<com.liskovsoft.mediaserviceinterfaces.oauth.Account> accounts = FamilyAccounts.list();
        String current = FamilyAccounts.currentKey();
        String[] options = new String[accounts.size() + 2];
        options[0] = (TextUtils.isEmpty(current) ? "✓ " : "") + L.t("Sin cuenta (solo listas del móvil)");
        for (int i = 0; i < accounts.size(); i++) {
            String key = FamilyAccounts.keyOf(accounts.get(i));
            options[i + 1] = (key.equals(current) ? "✓ " : "") + FamilyAccounts.labelOf(accounts.get(i));
        }
        options[options.length - 1] = L.t("Añadir una cuenta de Google…");
        new AlertDialog.Builder(this)
                .setTitle(L.t("Cuenta de Google (opcional)"))
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        useAccount("");
                    } else if (which <= accounts.size()) {
                        useAccount(FamilyAccounts.keyOf(accounts.get(which - 1)));
                    } else {
                        mAccountsBeforeSignIn = FamilyAccounts.keys();
                        FamilyAccounts.signInPending = true;
                        com.liskovsoft.smartyoutubetv2.common.app.presenters.SignInPresenter.instance(this).start();
                    }
                })
                .show();
    }

    private void useAccount(String key) {
        FamilyProfile user = FamilyProfiles.instance(this).getCurrent();
        user.accountKey = key;
        FamilyProfiles.instance(this).update(user); // the account is applied and everything reloads
        FamilyAccounts.applyFor(this, user);
        Toast.makeText(this, TextUtils.isEmpty(key) ? L.t("Sin cuenta de Google") : L.t("Con la cuenta ") + FamilyAccounts.labelOfKey(key),
                Toast.LENGTH_SHORT).show();
        if (TextUtils.isEmpty(key)) {
            mHandler.postDelayed(this::askTastesFirstTime, 800);
        }
    }

    private void onSignInReturned() {
        if (mAccountsBeforeSignIn == null) {
            return;
        }
        java.util.Set<String> before = mAccountsBeforeSignIn;
        mAccountsBeforeSignIn = null;
        FamilyAccounts.signInPending = false;
        String added = null;
        for (String key : FamilyAccounts.keys()) {
            if (!before.contains(key)) {
                added = key;
            }
        }
        if (added != null) {
            useAccount(added);
        } else {
            FamilyAccounts.applyFor(this, FamilyProfiles.instance(this).getCurrent());
        }
    }

    // ---------------------------------------------------------------- what you like (to recommend from the first day)

    /** The first time without a Google account: which styles and artists you like. */
    private void askTastesFirstTime() {
        if (isFinishing() || mAskingLanguage) {
            return; // the language first
        }
        if (es.myfamilytube.auto.MusicPrefs.asked(this) || !TextUtils.isEmpty(FamilyAccounts.currentKey())) {
            return;
        }
        es.myfamilytube.auto.MusicPrefs.setAsked(this);
        askTastes();
    }

    private void askTastes() {
        String[] styles = es.myfamilytube.auto.MusicPrefs.STYLES;
        String[] shown = new String[styles.length];
        for (int i = 0; i < styles.length; i++) {
            shown[i] = L.t(styles[i]);
        }
        List<String> chosen = new ArrayList<>(es.myfamilytube.auto.MusicPrefs.styles(this));
        boolean[] checked = new boolean[styles.length];
        for (int i = 0; i < styles.length; i++) {
            checked[i] = chosen.contains(styles[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("¿Qué música te gusta?"))
                .setMultiChoiceItems(shown, checked, (d, which, on) -> checked[which] = on)
                .setPositiveButton(L.t("Siguiente"), (d, w) -> {
                    List<String> picked = new ArrayList<>();
                    for (int i = 0; i < styles.length; i++) {
                        if (checked[i]) {
                            picked.add(styles[i]);
                        }
                    }
                    askMusicLanguages(picked, new ArrayList<>(es.myfamilytube.auto.MusicPrefs.languages(this)));
                })
                .setNegativeButton(L.t("Ahora no"), null)
                .show();
    }

    /**
     * In which languages you like your music (it doesn't have to be the app's): the main western
     * ones, and «Otros idiomas…» for the rest.
     */
    private void askMusicLanguages(List<String> styles, List<String> chosen) {
        askMusicLanguages(styles, chosen, 0, es.myfamilytube.auto.MusicPrefs.MAIN_LANGUAGES, true);
    }

    private void askMusicLanguages(List<String> styles, List<String> chosen, int from, int to, boolean main) {
        String[][] all = es.myfamilytube.auto.MusicPrefs.LANGUAGES;
        int end = Math.min(to, all.length);
        String[] names = new String[end - from];
        boolean[] checked = new boolean[end - from];
        for (int i = from; i < end; i++) {
            names[i - from] = L.t(all[i][1]);
            checked[i - from] = chosen.contains(all[i][0]);
        }
        Runnable keep = () -> {
            for (int i = from; i < end; i++) {
                chosen.remove(all[i][0]);
                if (checked[i - from]) {
                    chosen.add(all[i][0]);
                }
            }
        };
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(main ? L.t("¿En qué idiomas te gusta la música?") : L.t("Otros idiomas"))
                .setMultiChoiceItems(names, checked, (d, which, on) -> checked[which] = on);
        if (main) {
            dialog.setPositiveButton(L.t("Siguiente"), (d, w) -> {
                keep.run();
                askArtists(styles, chosen);
            }).setNeutralButton(L.t("Otros idiomas…"), (d, w) -> {
                keep.run();
                askMusicLanguages(styles, chosen, es.myfamilytube.auto.MusicPrefs.MAIN_LANGUAGES, all.length, false);
            }).setNegativeButton(L.t("Atrás"), (d, w) -> askTastes());
        } else {
            dialog.setPositiveButton(L.t("Aceptar"), (d, w) -> {
                keep.run();
                askMusicLanguages(styles, chosen);
            });
        }
        dialog.show();
    }

    private void askArtists(List<String> styles, List<String> languages) {
        EditText field = new EditText(this);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setHint(L.t("Por ejemplo: Rosalía, Coldplay, Melendi"));
        field.setText(TextUtils.join(", ", es.myfamilytube.auto.MusicPrefs.artists(this)));
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(padding, padding / 2, padding, 0);
        box.addView(field);
        new AlertDialog.Builder(this)
                .setTitle(L.t("¿Algún artista o grupo favorito?"))
                .setMessage(L.t("Separados por comas. Puedes dejarlo vacío."))
                .setView(box)
                .setPositiveButton(L.t("Listo"), (d, w) -> {
                    es.myfamilytube.auto.MusicPrefs.save(this, styles, languages,
                            es.myfamilytube.auto.MusicPrefs.parseArtists(field.getText().toString()));
                    if (mController != null) {
                        mController.getTransportControls().sendCustomAction(CarMusicService.ACTION_PREFS_CHANGED, null);
                    }
                    Toast.makeText(this, L.t("Hecho. «Para ti» se irá ajustando a lo que escuches."), Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(L.t("Atrás"), (d, w) -> askMusicLanguages(styles, languages))
                .show();
    }

    /** Shown in the app's information (⋮): what the anonymous statistics are. */
    private static final String PRIVACY_POLICY = "\n\n— POLÍTICA DE PRIVACIDAD —"
            + L.t("\n\nPara saber cómo se usa la app y mejorarla, una vez al día como mucho se envían estadísticas de uso. ")
            + L.t("Son datos ANÓNIMOS y NO PERSONALES: no permiten saber quién eres.")
            + L.t("\n\nSe envía solo:")
            + L.t("\n• un número elegido al azar al instalar la app, que no está ligado a tu nombre, a tu cuenta ni a ningún identificador del móvil;")
            + L.t("\n• la marca y el modelo del móvil, la versión de Android, la versión de la app y el idioma;")
            + L.t("\n• cuántos días se usa la app, cuántas veces se abre, cuántas canciones se escuchan y cuántas búsquedas se hacen;")
            + L.t("\n• cuántos minutos de música se escuchan en el móvil, en Android Auto, en un Chromecast y en modo vídeo;")
            + L.t("\n• si hay una cuenta de Google conectada (sí o no, nunca cuál), cuántas listas hay en el móvil y si se han indicado gustos.")
            + L.t("\n\nNUNCA se envía: tu nombre, tu correo ni tu cuenta de Google; tu ubicación; tu número de teléfono ni identificadores del móvil; ")
            + L.t("qué canciones, artistas o búsquedas escuchas o haces; ni el contenido de tus listas.")
            + L.t("\n\nLos datos viajan cifrados (HTTPS) y firmados, y se guardan en una hoja privada del responsable de la app, ")
            + L.t("que solo los usa para ver estadísticas de conjunto. No se venden ni se comparten con nadie.")
            + L.t("\n\nTus gustos, lo escuchado y tus listas se quedan en tu móvil. Si conectas una cuenta de Google, ")
            + L.t("la app habla directamente con YouTube con esa cuenta, como lo haría la app de YouTube.");

    /** ⋮: what can be changed, and the information. */
    private void showMoreMenu() {
        String[] options = {L.t("Cuenta de Google"), L.t("Tus gustos"), L.t("Importar de Spotify"),
                L.t("Idioma") + " · " + currentLanguageName(), L.t("Diagnóstico"), L.t("Información y privacidad")};
        new AlertDialog.Builder(this)
                .setItems(options, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            chooseAccount();
                            break;
                        case 1:
                            askTastes();
                            break;
                        case 2:
                            importFromSpotify();
                            break;
                        case 3:
                            chooseLanguage();
                            break;
                        case 4:
                            FamilyDiagnosticsDialog.show(this);
                            break;
                        default:
                            showInfo();
                    }
                })
                .show();
    }

    // ---------------------------------------------------------------- importing Spotify lists

    private String mSharedSpotifyLink;
    private AlertDialog mImportDialog;

    /** Two ways: the link of a public list or album, or a CSV file (Exportify) for any list. */
    private void importFromSpotify() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Importar de Spotify"))
                .setItems(new String[] {L.t("Pegar el enlace de una lista pública"), L.t("Desde un archivo CSV (Exportify)"),
                        L.t("¿Cómo consigo el archivo?")}, (dialog, which) -> {
                    if (which == 0) {
                        askSpotifyLink();
                    } else if (which == 1) {
                        pickSpotifyFile();
                    } else {
                        explainExportify();
                    }
                })
                .show();
    }

    private void askSpotifyLink() {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setHint("https://open.spotify.com/playlist/…");
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        try {
            if (clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip().getItemCount() > 0) {
                CharSequence copied = clipboard.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (es.myfamilytube.auto.SpotifyImport.findLink(String.valueOf(copied)) != null) {
                    field.setText(copied); // the link was already copied in Spotify
                }
            }
        } catch (Exception e) {
            // no access to the clipboard
        }
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(padding, padding / 2, padding, 0);
        box.addView(field);
        new AlertDialog.Builder(this)
                .setTitle(L.t("Enlace de Spotify"))
                .setMessage(L.t("En Spotify: «Compartir» → «Copiar enlace». La lista tiene que ser pública."))
                .setView(box)
                .setPositiveButton(L.t("Importar"), (d, w) -> {
                    String link = es.myfamilytube.auto.SpotifyImport.findLink(field.getText().toString());
                    if (link == null) {
                        Toast.makeText(this, L.t("Eso no parece un enlace de una lista o álbum de Spotify"), Toast.LENGTH_LONG).show();
                        return;
                    }
                    importSpotifyLink(link);
                })
                .setNegativeButton(L.t("Cancelar"), null)
                .show();
    }

    /**
     * The whole list, as a browser sees it (hidden web page); if that can't read it, the first
     * 100 songs from Spotify's embed page.
     */
    private void importSpotifyLink(String link) {
        askUpdate(es.myfamilytube.auto.SpotifyImport.sourceOfLink(link), update -> importSpotifyLink(link, update));
    }

    private interface UpdateChoice {
        void chosen(boolean update);
    }

    /** That list was imported before: update it, or make another one? */
    private void askUpdate(String source, UpdateChoice then) {
        String id = es.myfamilytube.auto.LocalLists.idBySource(this, source);
        if (id == null) {
            then.chosen(false);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Importar de Spotify"))
                .setMessage(L.t("Ya importaste esta lista («") + es.myfamilytube.auto.LocalLists.name(this, id)
                        + L.t("»). ¿La actualizo con lo que tiene ahora en Spotify?"))
                .setPositiveButton(L.t("Actualizar la que tengo"), (d, w) -> then.chosen(true))
                .setNeutralButton(L.t("Crear otra"), (d, w) -> then.chosen(false))
                .setNegativeButton(L.t("Cancelar"), null)
                .show();
    }

    private void importSpotifyLink(String link, boolean update) {
        if (mController == null) {
            Toast.makeText(this, L.t("La música todavía se está abriendo. Prueba en un momento."), Toast.LENGTH_LONG).show();
            return;
        }
        SpotifyWebReader reader = new SpotifyWebReader(this);
        AlertDialog reading = new AlertDialog.Builder(this)
                .setTitle(L.t("Importando de Spotify"))
                .setMessage(L.t("Leyendo la lista…"))
                .setNegativeButton(L.t("Cancelar"), (d, w) -> reader.cancel())
                .setCancelable(false)
                .show();
        reader.read(link, (count, total) -> {
            if (reading.isShowing()) {
                reading.setMessage(L.t("Leyendo la lista…") + " " + count + (total > 0 ? " / " + total : ""));
            }
        }, (name, tracks) -> {
            if (reading.isShowing()) {
                reading.dismiss();
            }
            if (isFinishing()) {
                return;
            }
            if (tracks != null && tracks.length() > 0) {
                startImport(link, null, name, tracks.toString(), update);
            } else {
                startImport(link, null, null, null, update); // the first 100
            }
        });
    }

    private void pickSpotifyFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"text/csv", "text/comma-separated-values", "text/plain",
                "application/csv", "application/vnd.ms-excel", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQUEST_SPOTIFY_FILE);
        } catch (Exception e) {
            Toast.makeText(this, L.t("No se ha podido abrir el selector de archivos"), Toast.LENGTH_LONG).show();
        }
    }

    private void explainExportify() {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Exportar listas de Spotify"))
                .setMessage(L.t("1. Abre exportify.app en el navegador (mejor en el ordenador) y entra con tu cuenta de Spotify.\n"
                        + "2. Pulsa «Export» junto a la lista que quieras (también «Liked Songs»). Se descarga un archivo .csv.\n"
                        + "3. Pásalo al móvil (por ejemplo, por Drive o por correo).\n"
                        + "4. Aquí: ⋮ → «Importar de Spotify» → «Desde un archivo CSV» y elígelo.\n\n"
                        + "Así se pueden importar también las listas privadas."))
                .setPositiveButton(L.t("Abrir Exportify"), (d, w) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://exportify.app")));
                    } catch (Exception e) {
                        // no browser
                    }
                })
                .setNegativeButton(L.t("Cerrar"), null)
                .show();
    }

    private void importSpotifyFile(android.net.Uri uri) {
        String name = "Spotify";
        try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (column >= 0 && cursor.getString(column) != null) {
                    name = cursor.getString(column).replaceAll("(?i)\\.csv$", "").replace('_', ' ').trim();
                }
            }
        } catch (Exception e) {
            // keep «Spotify»
        }
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int read;
            while (in != null && (read = in.read(buffer)) != -1 && out.size() < 3_000_000) {
                out.write(buffer, 0, read);
            }
            String csv = out.toString("UTF-8");
            String fileName = name;
            askUpdate(es.myfamilytube.auto.SpotifyImport.sourceOfFile(fileName), update -> startImport(null, csv, fileName, null, update));
        } catch (Exception e) {
            Toast.makeText(this, L.t("No se ha podido leer el archivo"), Toast.LENGTH_LONG).show();
        }
    }

    /** Shared from the Spotify app («Compartir» → ZigoMusic). */
    private void handleShared(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) {
            return;
        }
        String link = es.myfamilytube.auto.SpotifyImport.findLink(intent.getStringExtra(Intent.EXTRA_TEXT));
        intent.setAction(null); // only once (not again when the screen turns)
        if (link == null) {
            Toast.makeText(this, L.t("Eso no parece un enlace de una lista o álbum de Spotify"), Toast.LENGTH_LONG).show();
            return;
        }
        if (mController == null) {
            mSharedSpotifyLink = link;
        } else {
            confirmSharedSpotify(link);
        }
    }

    private void confirmSharedSpotify(String link) {
        new AlertDialog.Builder(this)
                .setTitle(L.t("Importar de Spotify"))
                .setMessage(L.t("¿Importar esta lista de Spotify a una lista en el móvil?"))
                .setPositiveButton(L.t("Importar"), (d, w) -> importSpotifyLink(link))
                .setNegativeButton(L.t("Cancelar"), null)
                .show();
    }

    private void startImport(String link, String csv, String name, String json, boolean update) {
        if (mController == null) {
            Toast.makeText(this, L.t("La música todavía se está abriendo. Prueba en un momento."), Toast.LENGTH_LONG).show();
            return;
        }
        Bundle extras = new Bundle();
        extras.putString("link", link);
        extras.putString("csv", csv);
        extras.putString("name", name);
        extras.putString("json", json);
        extras.putBoolean("update", update);
        mController.getTransportControls().sendCustomAction(CarMusicService.ACTION_IMPORT_SPOTIFY, extras);
        mImportDialog = new AlertDialog.Builder(this)
                .setTitle(L.t("Importando de Spotify"))
                .setMessage(L.t("Leyendo la lista…"))
                .setPositiveButton(L.t("Seguir en segundo plano"), null)
                .show();
    }

    private void onImportEvent(Bundle event) {
        String state = event.getString("state");
        String name = event.getString("name");
        int done = event.getInt("done");
        int total = event.getInt("total");
        int found = event.getInt("found");
        if ("progress".equals(state)) {
            if (mImportDialog != null && mImportDialog.isShowing()) {
                mImportDialog.setTitle("«" + name + "»");
                mImportDialog.setMessage(L.t("Buscando las canciones en YouTube: ") + done + " / " + total
                        + "\n" + L.t("Encontradas: ") + found);
            }
            return;
        }
        if (mImportDialog != null && mImportDialog.isShowing()) {
            mImportDialog.dismiss();
        }
        mImportDialog = null;
        if (isFinishing()) {
            return;
        }
        if ("error".equals(state)) {
            String error = event.getString("error");
            String text = "busy".equals(error) ? L.t("Ya se está importando otra lista. Espera a que termine.")
                    : "link".equals(error) ? L.t("No se ha podido leer la lista. Comprueba que el enlace es de una lista o álbum público y que hay conexión.")
                    : "csv".equals(error) ? L.t("No se ha podido leer el archivo. Tiene que ser un CSV con columnas de canción y artista (por ejemplo, de Exportify).")
                    : L.t("La lista está vacía.");
            new AlertDialog.Builder(this).setTitle(L.t("Importar de Spotify")).setMessage(text)
                    .setPositiveButton(L.t("Aceptar"), null).show();
            return;
        }
        StringBuilder text = new StringBuilder(L.t("Lista «") + name + ("updated".equals(state) ? L.t("» actualizada")
                : L.t("» creada en el móvil")) + ": " + found + " / " + total + " " + L.t("canciones."));
        if ("done_cut".equals(state)) {
            text.append("\n\n").append(L.t("Por enlace Spotify solo da las 100 primeras canciones. Para la lista entera, usa el archivo CSV de Exportify (⋮ → «Importar de Spotify» → «¿Cómo consigo el archivo?»)."));
        }
        ArrayList<String> missing = event.getStringArrayList("missing");
        if (missing != null && !missing.isEmpty()) {
            text.append("\n\n").append(L.t("No encontradas en YouTube:"));
            for (int i = 0; i < missing.size() && i < 40; i++) {
                text.append("\n• ").append(missing.get(i));
            }
            if (missing.size() > 40) {
                text.append("\n…");
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("updated".equals(state) ? L.t("Lista actualizada") : L.t("Importación terminada"))
                .setMessage(text)
                .setPositiveButton(L.t("Aceptar"), null)
                .show();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShared(intent);
    }

    private static String currentLanguageName() {
        for (int i = 0; i < L.CODES.length; i++) {
            if (L.CODES[i].equals(L.lang())) {
                return L.NAMES[i];
            }
        }
        return L.NAMES[0];
    }

    private boolean mAskingLanguage;

    /** A new installation: the first thing, the app's language (the phone's one marked). */
    private void askLanguageFirstTime() {
        if (isFinishing()) {
            return;
        }
        if (L.chosen(this) || !es.myfamilytube.auto.MusicUser.isNew(this)) {
            mAskingLanguage = false;
            askTastesFirstTime();
            return;
        }
        mAskingLanguage = true;
        String suggested = L.deviceLanguage();
        int current = 0;
        for (int i = 0; i < L.CODES.length; i++) {
            if (L.CODES[i].equals(suggested)) {
                current = i;
            }
        }
        int[] picked = {current};
        new AlertDialog.Builder(this)
                .setTitle("Idioma · Language · Langue · Sprache · Lingua")
                .setSingleChoiceItems(L.NAMES, current, (dialog, which) -> picked[0] = which)
                .setPositiveButton("OK", (dialog, which) -> {
                    mAskingLanguage = false;
                    String code = L.CODES[picked[0]];
                    boolean change = !code.equals(L.lang());
                    L.setLang(this, code);
                    if (change) {
                        if (mController != null) {
                            mController.getTransportControls().sendCustomAction(CarMusicService.ACTION_LANGUAGE_CHANGED, null);
                        }
                        recreate(); // the tastes are asked once it opens again in that language
                    } else {
                        askTastesFirstTime();
                    }
                })
                .setCancelable(false)
                .show();
    }

    private void chooseLanguage() {
        int current = 0;
        for (int i = 0; i < L.CODES.length; i++) {
            if (L.CODES[i].equals(L.lang())) {
                current = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(L.t("Idioma"))
                .setSingleChoiceItems(L.NAMES, current, (dialog, which) -> {
                    dialog.dismiss();
                    if (!L.CODES[which].equals(L.lang())) {
                        L.setLang(this, L.CODES[which]);
                        if (mController != null) { // the music service (and Android Auto) too
                            mController.getTransportControls().sendCustomAction(CarMusicService.ACTION_LANGUAGE_CHANGED, null);
                        }
                        recreate();
                    }
                })
                .show();
    }

    private void showInfo() {
        String account = !TextUtils.isEmpty(FamilyAccounts.currentKey())
                ? L.t("con la cuenta ") + FamilyAccounts.labelOfKey(FamilyAccounts.currentKey()) : L.t("sin cuenta de Google");
        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            // no version
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.app_name) + " " + version)
                .setMessage(L.t("Escuchas ") + account + L.t(". Tus listas del móvil no necesitan cuenta.")
                        + L.t("\n\nLas pestañas se eligen según lo que escuchas: tus artistas, estilos y álbumes favoritos.")
                        + "\n\nEn el coche: conecta el móvil y abre " + getString(R.string.app_name)
                        + L.t(" en Android Auto. Las canciones siguientes se guardan solas en el móvil para que no se corte sin cobertura.")
                        + L.t("\n\nDatos y carátulas de los discos: MusicBrainz, Cover Art Archive e iTunes (uso personal; las portadas son de sus propietarios).")
                        + L.t(PRIVACY_POLICY))
                .setPositiveButton(L.t("Cerrar"), null)
                .show();
    }

    // ---------------------------------------------------------------- talking to the music service

    private final MediaBrowserCompat.ConnectionCallback mConnection = new MediaBrowserCompat.ConnectionCallback() {
        @Override
        public void onConnected() {
            try {
                mController = new MediaControllerCompat(MusicHomeActivity.this, mBrowser.getSessionToken());
                mController.registerCallback(mControllerCallback);
                showPlayback();
                showQueue();
                applyVideo();
            } catch (Exception e) {
                // without controls the lists still work
            }
            mBrowser.subscribe(ROOT, mRootCallback);
            if (!L.chosen(MusicHomeActivity.this) && es.myfamilytube.auto.MusicUser.isNew(MusicHomeActivity.this)) {
                mAskingLanguage = true; // the language first; the tastes after it
                mHandler.postDelayed(MusicHomeActivity.this::askLanguageFirstTime, 1500);
            } else {
                mHandler.postDelayed(() -> askTastesFirstTime(), 1500);
            }
            if (mSharedSpotifyLink != null) { // shared from Spotify before the music was ready
                String link = mSharedSpotifyLink;
                mSharedSpotifyLink = null;
                confirmSharedSpotify(link);
            }
        }

        @Override
        public void onConnectionFailed() {
            showMessage(L.t("No se ha podido abrir la música. Cierra la app y vuelve a abrirla."));
        }
    };

    /** The tabs; they change with the profile and with what it listens to. */
    private final MediaBrowserCompat.SubscriptionCallback mRootCallback = new MediaBrowserCompat.SubscriptionCallback() {
        @Override
        public void onChildrenLoaded(@NonNull String parentId, @NonNull List<MediaItem> children) {
            mRootTabs.clear();
            mRootTabs.addAll(children);
            String current = mStack.isEmpty() ? null : mStack.get(0).mediaId;
            boolean stillThere = false;
            for (MediaItem tab : children) {
                if (tab.getMediaId() != null && tab.getMediaId().equals(current)) {
                    stillThere = true;
                }
            }
            drawTabs();
            if (!stillThere && !children.isEmpty()) {
                openTab(children.get(0));
            } else if (stillThere) {
                // Same tab, but another profile may see other things: load it again
                load(mStack.get(mStack.size() - 1).mediaId);
            }
        }
    };

    private final MediaBrowserCompat.SubscriptionCallback mListCallback = new MediaBrowserCompat.SubscriptionCallback() {
        @Override
        public void onChildrenLoaded(@NonNull String parentId, @NonNull List<MediaItem> children) {
            if (parentId.equals(mSubscribed)) {
                showItems(children, L.t("No hay nada aquí todavía."));
                hideSplash();
            }
        }

        @Override
        public void onError(@NonNull String parentId) {
            if (parentId.equals(mSubscribed)) {
                showItems(new ArrayList<>(), L.t("No se ha podido cargar. Comprueba la conexión."));
            }
        }
    };

    private void drawTabs() {
        mTabs.removeAllViews();
        String current = mStack.isEmpty() ? null : mStack.get(0).mediaId;
        LayoutInflater inflater = LayoutInflater.from(this);
        for (MediaItem tab : mRootTabs) {
            TextView chip = (TextView) inflater.inflate(R.layout.music_tab, mTabs, false);
            chip.setText(tab.getDescription().getTitle());
            chip.setActivated(tab.getMediaId() != null && tab.getMediaId().equals(current));
            chip.setOnClickListener(v -> openTab(tab));
            mTabs.addView(chip);
        }
    }

    /** While searching, the chips choose what to look for: songs, artists or albums. */
    private void drawSearchChips() {
        mTabs.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        String[][] kinds = {{"song", L.t("Canciones")}, {"artist", L.t("Artistas")}, {"album", L.t("Álbumes")}};
        for (String[] kind : kinds) {
            TextView chip = (TextView) inflater.inflate(R.layout.music_tab, mTabs, false);
            chip.setText(kind[1]);
            chip.setActivated(kind[0].equals(mSearchKind));
            chip.setOnClickListener(v -> {
                if (!kind[0].equals(mSearchKind)) {
                    mSearchKind = kind[0];
                    if (mLastQuery != null) {
                        search(mLastQuery);
                    } else {
                        drawSearchChips();
                    }
                }
            });
            mTabs.addView(chip);
        }
    }

    private void openTab(MediaItem tab) {
        if ("tab:lists".equals(tab.getMediaId()) && !mStack.isEmpty()) {
            // «Tus listas» opens as its own screen (back returns to where you were)
            while (mStack.size() > 1) {
                mStack.remove(mStack.size() - 1);
            }
            mStack.add(new Place(tab.getMediaId(), tab.getDescription().getTitle(), null, null));
            load(tab.getMediaId());
            return;
        }
        mStack.clear();
        mStack.add(new Place(tab.getMediaId(), tab.getDescription().getTitle(), null, null));
        drawTabs();
        load(tab.getMediaId());
    }

    private void load(String mediaId) {
        if (mBrowser == null || !mBrowser.isConnected()) {
            return;
        }
        if (mSubscribed != null) {
            mBrowser.unsubscribe(mSubscribed);
        }
        if (mSearching) {
            mSearching = false;
            drawTabs();
        }
        mSubscribed = mediaId;
        updateHeader();
        mAdapter.setItems(new ArrayList<>());
        mEmpty.setVisibility(View.GONE);
        mProgress.setVisibility(View.VISIBLE);
        mBrowser.subscribe(mediaId, mListCallback);
    }

    private void updateHeader() {
        boolean inside = mStack.size() > 1;
        mBack.setVisibility(inside ? View.VISIBLE : View.GONE);
        mAvatar.setVisibility(inside ? View.GONE : View.VISIBLE);
        mTabsScroll.setVisibility(mSearching || !inside ? View.VISIBLE : View.GONE);
        mTitle.setTextSize(inside ? 19 : 23);
        mTitle.setText(inside ? mStack.get(mStack.size() - 1).title : greeting());
    }

    private static String greeting() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour >= 6 && hour < 13) {
            return L.t("Buenos días");
        }
        if (hour >= 13 && hour < 21) {
            return L.t("Buenas tardes");
        }
        return L.t("Buenas noches");
    }

    private static boolean isTab(String mediaId) {
        return mediaId != null && mediaId.startsWith("tab:");
    }

    /** Big top (cover, name, play button) for an artist, a kind of music, an album, a mix or a list. */
    private static final class Hero {
        final String title;
        final String subtitle;
        final Uri art;
        final boolean round;

        Hero(String title, String subtitle, Uri art, boolean round) {
            this.title = title;
            this.subtitle = subtitle;
            this.art = art;
            this.round = round;
        }
    }

    /**
     * Like Spotify: shelves of covers that scroll sideways on «Para ti»; on an artist, a style or
     * a list, a big top and the songs one under another (the other shelves still sideways).
     */
    private void showItems(List<MediaItem> children, String emptyText) {
        mProgress.setVisibility(View.GONE);
        String current = mStack.isEmpty() ? null : mStack.get(mStack.size() - 1).mediaId;
        boolean home = !mSearching && (current == null || isTab(current));

        // Consecutive items with the same group title make a shelf
        List<String> titles = new ArrayList<>();
        List<List<MediaItem>> shelves = new ArrayList<>();
        String lastGroup = null;
        for (MediaItem item : children) {
            Bundle extras = item.getDescription().getExtras();
            String group = extras != null ? extras.getString(GROUP_HINT) : null;
            if (shelves.isEmpty() || !TextUtils.equals(group, lastGroup)) {
                titles.add(group);
                shelves.add(new ArrayList<>());
            }
            shelves.get(shelves.size() - 1).add(item);
            lastGroup = group;
        }
        boolean manyShelves = shelves.size() > 1;

        List<Object> rows = new ArrayList<>();
        if (!mSearching && current != null && (!isTab(current) || isPreferenceTab(current)) && !children.isEmpty()) {
            rows.add(hero(children));
        }
        if (!mSearching && "tab:lists".equals(current) && !FamilyProfiles.instance(this).getCurrent().isKid) {
            rows.add(NEW_LIST);
        }
        for (int i = 0; i < shelves.size(); i++) {
            List<MediaItem> shelf = shelves.get(i);
            String title = titles.get(i);
            boolean songs = allPlayable(shelf);
            boolean sideways = manyShelves && shelf.size() > 1 && (home || !songs);
            if (title != null) {
                rows.add(title);
            }
            if (sideways) {
                rows.add(new Shelf(shelf));
            } else {
                rows.addAll(shelf);
            }
        }
        mAdapter.setItems(rows);
        mList.scrollToPosition(0);
        if (children.isEmpty()) {
            showMessage(emptyText);
        } else {
            mEmpty.setVisibility(View.GONE);
        }
    }

    /** The tabs of an artist, a kind of music or an album (chosen from what you listen to). */
    private static boolean isPreferenceTab(String mediaId) {
        return mediaId.startsWith("art:") || mediaId.startsWith("gen:") || mediaId.startsWith("alb:");
    }

    private Hero hero(List<MediaItem> children) {
        Place place = mStack.get(mStack.size() - 1);
        Uri art = place.icon;
        if (art == null || "android.resource".equals(art.getScheme())) {
            art = null;
            for (MediaItem item : children) {
                if (item.getDescription().getIconUri() != null) {
                    art = item.getDescription().getIconUri();
                    break;
                }
            }
        }
        String subtitle = place.subtitle;
        if (TextUtils.isEmpty(subtitle)) {
            String id = place.mediaId;
            if (id.startsWith("art:")) {
                subtitle = L.t("Artista · según lo que escuchas");
            } else if (id.startsWith("gen:")) {
                subtitle = L.t("Tu estilo de música");
            } else if (id.startsWith("alb:")) {
                subtitle = L.t("Álbum");
            } else if (id.startsWith("mix:")) {
                subtitle = L.t("Canciones parecidas");
            } else if (id.equals(HIDDEN_LISTS)) {
                subtitle = L.t("No parecen de música · mantén pulsada una para mostrarla");
            } else {
                subtitle = countSongs(children);
            }
        }
        return new Hero(place.title, subtitle, art, place.mediaId.startsWith("art:") || place.mediaId.startsWith("ch:"));
    }

    private static String countSongs(List<MediaItem> children) {
        int count = 0;
        for (MediaItem item : children) {
            if (item.isPlayable()) {
                count++;
            }
        }
        return count == 1 ? L.t("1 canción") : count + L.t(" canciones");
    }

    private static boolean allPlayable(List<MediaItem> items) {
        for (MediaItem item : items) {
            if (!item.isPlayable()) {
                return false;
            }
        }
        return true;
    }

    private void playFirst() {
        for (Object row : mAdapter.mItems) {
            if (row instanceof MediaItem && ((MediaItem) row).isPlayable()) {
                onItemClicked((MediaItem) row);
                return;
            }
            if (row instanceof Shelf) {
                for (MediaItem item : ((Shelf) row).items) {
                    if (item.isPlayable()) {
                        onItemClicked(item);
                        return;
                    }
                }
            }
        }
        Toast.makeText(this, L.t("No hay canciones para reproducir aquí"), Toast.LENGTH_SHORT).show();
    }

    private void showMessage(String text) {
        hideSplash();
        mProgress.setVisibility(View.GONE);
        mEmpty.setText(text);
        mEmpty.setVisibility(View.VISIBLE);
    }

    private void onItemClicked(MediaItem item) {
        MediaDescriptionCompat description = item.getDescription();
        if (item.isBrowsable()) {
            mStack.add(new Place(item.getMediaId(), description.getTitle(), description.getSubtitle(), description.getIconUri()));
            if (mSearching) {
                mSearchBar.setVisibility(View.GONE);
                mTop.setVisibility(View.VISIBLE);
                hideKeyboard();
            }
            load(item.getMediaId());
        } else if (item.isPlayable() && mController != null) {
            mSource = currentPlaceTitle();
            mController.getTransportControls().playFromMediaId(item.getMediaId(), null);
            showPlayer();
        }
    }

    private MusicListsMenu listsMenu() {
        return new MusicListsMenu(this, mController);
    }

    /**
     * Long press. A song: add it to lists (or take it out of the list open now). A YouTube list:
     * hide it from the music (or show it again), rename it, delete it.
     */
    private boolean onItemLongClicked(MediaItem item) {
        String id = item.getMediaId();
        if (id == null || mController == null || FamilyProfiles.instance(this).getCurrent().isKid) {
            return false;
        }
        CharSequence name = item.getDescription().getTitle() != null ? item.getDescription().getTitle() : "";
        if (id.startsWith("v:")) {
            int at = id.indexOf('@');
            String videoId = id.substring(2, at > 0 ? at : id.length());
            String openList = mSubscribed == null ? null : mSubscribed.startsWith("pl:") ? mSubscribed.substring(3)
                    : mSubscribed.startsWith(MusicListsMenu.LOCAL) ? mSubscribed : null;
            String listKey = at > 0 ? id.substring(at + 1) : "";
            boolean listened = listKey.endsWith("#recent") || listKey.endsWith("#fav"); // from what you listened to
            List<String> options = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            PlaybackStateCompat playback = mController.getPlaybackState();
            boolean somethingPlaying = playback != null && playback.getState() != PlaybackStateCompat.STATE_NONE
                    && playback.getState() != PlaybackStateCompat.STATE_STOPPED && playback.getState() != PlaybackStateCompat.STATE_ERROR;
            if (somethingPlaying) {
                options.add(L.t("Reproducir a continuación"));
                actions.add(() -> {
                    Bundle extras = new Bundle();
                    extras.putString(CarMusicService.EXTRA_MEDIA_ID, id);
                    mController.getTransportControls().sendCustomAction(CarMusicService.ACTION_PLAY_NEXT, extras);
                    Toast.makeText(this, L.t("Sonará después de esta canción"), Toast.LENGTH_SHORT).show();
                });
            }
            options.add(L.t("Añadir a una lista…"));
            CharSequence artist = item.getDescription().getSubtitle();
            actions.add(() -> listsMenu().addSong(videoId, name, artist));
            if (openList != null) {
                options.add(L.t("Quitar de esta lista"));
                actions.add(() -> listsMenu().removeSong(openList, videoId, name, mStack.get(mStack.size() - 1).title));
            }
            if (listened) {
                options.add(L.t("Quitar de lo escuchado"));
                actions.add(() -> sendSongAction(CarMusicService.ACTION_FORGET_SONG, videoId, "Quitada de lo escuchado"));
            }
            options.add(L.t("No me interesa (no recomendar)"));
            actions.add(() -> sendSongAction(CarMusicService.ACTION_HIDE_SONG, videoId, "No te la volveré a recomendar"));
            new AlertDialog.Builder(this)
                    .setTitle(name)
                    .setItems(options.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                    .show();
            return true;
        }
        if (id.startsWith(MusicListsMenu.LOCAL)) { // a list on the phone
            String spotify = es.myfamilytube.auto.LocalLists.linkOf(this, id.substring(MusicListsMenu.LOCAL.length()));
            String[] options = spotify != null
                    ? new String[] {L.t("Cambiar nombre"), L.t("Borrar lista"), L.t("Actualizar desde Spotify")}
                    : new String[] {L.t("Cambiar nombre"), L.t("Borrar lista")};
            new AlertDialog.Builder(this)
                    .setTitle(name)
                    .setItems(options, (dialog, which) -> {
                        if (which == 2) {
                            importSpotifyLink(spotify, true);
                        } else if (which == 0) {
                            listsMenu().rename(id, name.toString());
                        } else {
                            listsMenu().delete(id, name.toString(), () -> {
                                if (id.equals(mSubscribed)) {
                                    onBackPressed();
                                }
                            });
                        }
                    })
                    .show();
            return true;
        }
        if (!id.startsWith("pl:")) {
            return false;
        }
        String playlistId = id.substring("pl:".length());
        boolean inHidden = HIDDEN_LISTS.equals(mSubscribed);
        String[] options = {inHidden ? L.t("Mostrar en la música") : L.t("Ocultar (no es música)"), L.t("Cambiar nombre"), L.t("Borrar lista")};
        new AlertDialog.Builder(this)
                .setTitle(name)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        Bundle extras = new Bundle();
                        extras.putString(CarMusicService.EXTRA_PLAYLIST, playlistId);
                        mController.getTransportControls().sendCustomAction(
                                inHidden ? CarMusicService.ACTION_SHOW_LIST : CarMusicService.ACTION_HIDE_LIST, extras);
                        Toast.makeText(this, inHidden ? L.t("Vuelve a salir en «Tus listas»")
                                : L.t("Lista ocultada. La tienes en «Listas ocultas»"), Toast.LENGTH_SHORT).show();
                    } else if (which == 1) {
                        listsMenu().rename(playlistId, name.toString());
                    } else {
                        listsMenu().delete(playlistId, name.toString(), () -> {
                        });
                    }
                })
                .show();
        return true;
    }

    private void sendSongAction(String action, String videoId, String done) {
        if (mController == null) {
            return;
        }
        Bundle extras = new Bundle();
        extras.putString(CarMusicService.EXTRA_VIDEO, videoId);
        mController.getTransportControls().sendCustomAction(action, extras);
        Toast.makeText(this, done, Toast.LENGTH_SHORT).show();
    }

    /** «+» in the player: the song playing goes to lists. */
    private void addPlayingToList() {
        MediaMetadataCompat metadata = mController != null ? mController.getMetadata() : null;
        String videoId = metadata != null ? metadata.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID) : null;
        if (videoId == null) {
            return;
        }
        if (FamilyProfiles.instance(this).getCurrent().isKid) {
            Toast.makeText(this, L.t("Los perfiles infantiles no tienen listas"), Toast.LENGTH_SHORT).show();
            return;
        }
        listsMenu().addSong(videoId, metadata.getString(MediaMetadataCompat.METADATA_KEY_TITLE),
                metadata.getString(MediaMetadataCompat.METADATA_KEY_ARTIST));
    }

    private String currentPlaceTitle() {
        if (mSearching) {
            return L.t("Búsqueda");
        }
        return mStack.isEmpty() ? getString(R.string.app_name) : mStack.get(mStack.size() - 1).title;
    }

    // ---------------------------------------------------------------- search

    private void openSearch() {
        mTop.setVisibility(View.GONE);
        mSearchBar.setVisibility(View.VISIBLE);
        mSearchField.setText(""); // a new search starts empty (not with the last one written)
        mSearchField.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            mSearchField.post(() -> imm.showSoftInput(mSearchField, InputMethodManager.SHOW_IMPLICIT));
        }
    }

    private void closeSearch() {
        hideKeyboard();
        mSearchBar.setVisibility(View.GONE);
        mTop.setVisibility(View.VISIBLE);
        if (mSearching) {
            mSearching = false;
            drawTabs();
        }
        if (!mStack.isEmpty()) {
            load(mStack.get(mStack.size() - 1).mediaId);
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(mSearchField.getWindowToken(), 0);
        }
        mSearchField.clearFocus();
    }

    private void search(String query) {
        if (TextUtils.isEmpty(query) || TextUtils.isEmpty(query.trim()) || mBrowser == null || !mBrowser.isConnected()) {
            return;
        }
        hideKeyboard();
        if (mSubscribed != null) {
            mBrowser.unsubscribe(mSubscribed);
            mSubscribed = null;
        }
        mSearching = true;
        mLastQuery = query.trim();
        drawSearchChips();
        updateHeader();
        mAdapter.setItems(new ArrayList<>());
        mEmpty.setVisibility(View.GONE);
        mProgress.setVisibility(View.VISIBLE);
        Bundle searchExtras = new Bundle();
        searchExtras.putString(es.myfamilytube.auto.CarMusicService.EXTRA_SEARCH_KIND, mSearchKind);
        mBrowser.search(query.trim(), searchExtras, new MediaBrowserCompat.SearchCallback() {
            @Override
            public void onSearchResult(@NonNull String q, Bundle extras, @NonNull List<MediaItem> items) {
                if (mSearching) {
                    showItems(items, L.t("No se ha encontrado nada."));
                }
            }

            @Override
            public void onError(@NonNull String q, Bundle extras) {
                if (mSearching) {
                    showItems(new ArrayList<>(), L.t("No se ha podido buscar. Comprueba la conexión."));
                }
            }
        });
    }

    private void startVoiceSearch() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "¿Qué quieres escuchar?");
        try {
            startActivityForResult(intent, REQUEST_VOICE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, L.t("Este móvil no tiene búsqueda por voz"), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SPOTIFY_FILE && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importSpotifyFile(data.getData());
            return;
        }
        if (requestCode == REQUEST_VOICE && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                mSearchField.setText(results.get(0));
                search(results.get(0));
            }
        }
    }

    // ---------------------------------------------------------------- player

    private void setupPlayer() {
        mMini.setOnClickListener(v -> showPlayer());
        mMiniPlay.setOnClickListener(v -> togglePlay());
        findViewById(R.id.music_mini_next).setOnClickListener(v -> skipToNext());
        findViewById(R.id.music_player_close).setOnClickListener(v -> hidePlayer());
        findViewById(R.id.music_player_add).setOnClickListener(v -> addPlayingToList());
        findViewById(R.id.music_player_cast).setOnClickListener(v -> MusicCastDialog.show(this));
        mModeSong.setOnClickListener(v -> setVideoWanted(false));
        mModeVideo.setOnClickListener(v -> setVideoWanted(true));
        mModeSong.setActivated(true);
        setupFullscreen();
        findViewById(R.id.music_player_queue).setOnClickListener(v -> {
            showQueue();
            mQueue.setVisibility(View.VISIBLE);
        });
        findViewById(R.id.music_queue_close).setOnClickListener(v -> mQueue.setVisibility(View.GONE));
        mPlayerPlay.setOnClickListener(v -> togglePlay());
        mPlayerShuffle = findViewById(R.id.music_player_shuffle);
        mPlayerShuffle.setOnClickListener(v -> {
            if (mController != null) {
                boolean on = mController.getShuffleMode() == PlaybackStateCompat.SHUFFLE_MODE_ALL;
                mController.getTransportControls().setShuffleMode(on ? PlaybackStateCompat.SHUFFLE_MODE_NONE
                        : PlaybackStateCompat.SHUFFLE_MODE_ALL);
            }
        });
        findViewById(R.id.music_player_next).setOnClickListener(v -> skipToNext());
        findViewById(R.id.music_player_prev).setOnClickListener(v -> {
            if (mController != null) {
                mController.getTransportControls().skipToPrevious();
            }
        });
        mPlayerSeek.setMax(1000);
        mPlayerSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    mPlayerTime.setText(formatTime(progress * duration() / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                mSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                mSeeking = false;
                long duration = duration();
                if (mController != null && duration > 0) {
                    mController.getTransportControls().seekTo(seekBar.getProgress() * duration / 1000);
                }
            }
        });
        // The cover: a square as big as the space between the top and the title allows
        mPlayerArtBox.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int size = Math.min(right - left, bottom - top);
            ViewGroup.LayoutParams params = mPlayerArt.getLayoutParams();
            if (size > 0 && (params.width != size || params.height != size)) {
                params.width = size;
                params.height = size;
                mPlayerArt.post(() -> mPlayerArt.setLayoutParams(params));
            }
            mPlayerArtBox.post(this::sizeVideoBox);
        });
    }

    // ---------------------------------------------------------------- «Canción | Vídeo»

    /** While the video plays the screen doesn't dim or switch off (like YouTube). */
    private void keepScreenOn() {
        // full screen: always on while it is shown (also paused); the video in the player: while it plays
        boolean keep = mResumed && (mFullscreen || (mVideoOn && mPlayingNow));
        if (keep) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        // the same on the views (some phones, like MIUI, honour it better there)
        if (mFull != null) {
            mFull.setKeepScreenOn(keep && mFullscreen);
        }
        if (mVideoBox != null) {
            mVideoBox.setKeepScreenOn(keep && !mFullscreen);
        }
    }

    // ---------------------------------------------------------------- turning the phone with the video: full screen

    private android.view.OrientationEventListener mTurn;
    private long mLandscapeSince;

    /**
     * With the video on screen, turning the phone sideways goes to full screen. Turning it back
     * doesn't leave it: that is done with the button (full screen stays sideways).
     */
    private void watchTurning(boolean on) {
        if (!on) {
            if (mTurn != null) {
                mTurn.disable();
            }
            return;
        }
        if (mTurn == null) {
            mTurn = new android.view.OrientationEventListener(this) {
                @Override
                public void onOrientationChanged(int degrees) {
                    if (degrees == ORIENTATION_UNKNOWN) {
                        return;
                    }
                    boolean sideways = (degrees > 65 && degrees < 115) || (degrees > 245 && degrees < 295);
                    if (!sideways) {
                        mLandscapeSince = 0;
                        return;
                    }
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (mLandscapeSince == 0) {
                        mLandscapeSince = now;
                    } else if (now - mLandscapeSince > 400 && mVideoOn && !mFullscreen && autoRotate()) {
                        mLandscapeSince = 0;
                        enterFullscreen();
                    }
                }
            };
        }
        if (mTurn.canDetectOrientation()) {
            mTurn.enable();
        }
    }

    /** The phone's «Girar automáticamente» is on (if it's locked, turning does nothing, like YouTube). */
    private boolean autoRotate() {
        try {
            return android.provider.Settings.System.getInt(getContentResolver(), android.provider.Settings.System.ACCELEROMETER_ROTATION) == 1;
        } catch (Exception e) {
            return true;
        }
    }

    private void setVideoWanted(boolean video) {
        mVideoWanted = video;
        applyVideo();
    }

    /**
     * The picture only while the full player is on screen and «Vídeo» is chosen. Closing the
     * player or leaving the app goes back to the sound only (much less data); the music goes on.
     */
    private void applyVideo() {
        mModeSong.setActivated(!mVideoWanted);
        mModeVideo.setActivated(mVideoWanted);
        boolean on = mVideoWanted && mResumed && !mPlayerClosing && CarMusicService.castDeviceName() == null
                && (mFullscreen || mPlayer.getVisibility() == View.VISIBLE);
        mVideoOn = on;
        keepScreenOn();
        watchTurning(on && !mFullscreen);
        mVideoBox.setVisibility(on && !mFullscreen ? View.VISIBLE : View.GONE);
        mPlayerArt.setVisibility(on && !mFullscreen ? View.INVISIBLE : View.VISIBLE);
        if (on) {
            CarMusicService.setVideoView(mFullscreen ? mFullVideo : mVideoView, (width, height, ratio) -> mHandler.post(() -> {
                if (width > 0 && height > 0) {
                    mVideoAspect = width * (ratio > 0 ? ratio : 1f) / height;
                    sizeVideoBox();
                    sizeFullVideo();
                }
            }));
            CarMusicService.setVideoMode(true);
            sizeVideoBox();
            sizeFullVideo();
        } else {
            CarMusicService.setVideoMode(false);
            CarMusicService.setVideoView(null, null);
        }
    }

    // ---------------------------------------------------------------- Chromecast

    private boolean mWasCasting;

    /** The cast buttons and «Sonando en …»; returns the device the music is sent to (or null). */
    private String showCastState() {
        String device = CarMusicService.castDeviceName();
        boolean casting = device != null;
        int icon = casting ? R.drawable.music_ic_cast_on : R.drawable.music_ic_cast;
        ((ImageView) findViewById(R.id.music_cast)).setImageResource(icon);
        ((ImageView) findViewById(R.id.music_player_cast)).setImageResource(icon);
        findViewById(R.id.music_player_modes).setVisibility(casting ? View.GONE : View.VISIBLE); // only the sound there
        mPlayerSource.setVisibility(casting ? View.VISIBLE : View.GONE);
        if (casting) {
            mPlayerSource.setText(L.t("Sonando en ") + device);
        }
        if (casting != mWasCasting) {
            mWasCasting = casting;
            if (casting) {
                exitFullscreen();
            }
            applyVideo();
        }
        return device;
    }

    // ---------------------------------------------------------------- full screen

    private void setupFullscreen() {
        findViewById(R.id.music_video_expand).setOnClickListener(v -> enterFullscreen());
        findViewById(R.id.music_full_close).setOnClickListener(v -> exitFullscreen());
        findViewById(R.id.music_full_shrink).setOnClickListener(v -> exitFullscreen());
        mFull.setOnClickListener(v -> toggleFullControls());
        mFullControls.setOnClickListener(v -> toggleFullControls());
        mFullPlay.setOnClickListener(v -> {
            togglePlay();
            showFullControls();
        });
        findViewById(R.id.music_full_next).setOnClickListener(v -> {
            skipToNext();
            showFullControls();
        });
        findViewById(R.id.music_full_prev).setOnClickListener(v -> {
            if (mController != null) {
                mController.getTransportControls().skipToPrevious();
            }
            showFullControls();
        });
        mFullSeek.setMax(1000);
        mFullSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    mFullTime.setText(formatTime(progress * duration() / 1000));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                mSeeking = true;
                mHandler.removeCallbacks(mHideFullControls);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                mSeeking = false;
                long duration = duration();
                if (mController != null && duration > 0) {
                    mController.getTransportControls().seekTo(seekBar.getProgress() * duration / 1000);
                }
                showFullControls();
            }
        });
        mFull.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                mFull.post(this::sizeFullVideo)); // turning the phone
    }

    private void enterFullscreen() {
        if (mFullscreen) {
            return;
        }
        mFullscreen = true;
        mFull.setVisibility(View.VISIBLE);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        applyVideo();
        showPlayback();
        showFullControls();
    }

    private void exitFullscreen() {
        if (!mFullscreen) {
            return;
        }
        mFullscreen = false;
        mHandler.removeCallbacks(mHideFullControls);
        mFull.setVisibility(View.GONE);
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        applyVideo();
    }

    private void showFullControls() {
        mFullControls.animate().cancel();
        mFullControls.setAlpha(1f);
        mFullControls.setVisibility(View.VISIBLE);
        mHandler.removeCallbacks(mHideFullControls);
        mHandler.postDelayed(mHideFullControls, 3500);
    }

    private void toggleFullControls() {
        if (mFullControls.getVisibility() == View.VISIBLE && mFullControls.getAlpha() > 0.5f) {
            mHandler.removeCallbacks(mHideFullControls);
            mHideFullControls.run();
        } else {
            showFullControls();
        }
    }

    /** The video as big as fits on the screen, without stretching. */
    private void sizeFullVideo() {
        int width = mFull.getWidth();
        int height = mFull.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        int videoWidth = width;
        int videoHeight = Math.round(width / mVideoAspect);
        if (videoHeight > height) {
            videoHeight = height;
            videoWidth = Math.round(height * mVideoAspect);
        }
        ViewGroup.LayoutParams params = mFullVideo.getLayoutParams();
        if (params.width != videoWidth || params.height != videoHeight) {
            params.width = videoWidth;
            params.height = videoHeight;
            mFullVideo.setLayoutParams(params);
        }
    }

    /** The picture as big as fits in the cover's space, without stretching. */
    private void sizeVideoBox() {
        int width = mPlayerArtBox.getWidth();
        int height = mPlayerArtBox.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        int videoWidth = width;
        int videoHeight = Math.round(width / mVideoAspect);
        if (videoHeight > height) {
            videoHeight = height;
            videoWidth = Math.round(height * mVideoAspect);
        }
        ViewGroup.LayoutParams params = mVideoBox.getLayoutParams();
        if (params.width != videoWidth || params.height != videoHeight) {
            params.width = videoWidth;
            params.height = videoHeight;
            mVideoBox.setLayoutParams(params);
        }
    }

    private void skipToNext() {
        if (mController != null) {
            mController.getTransportControls().skipToNext();
        }
    }

    private void showPlayer() {
        if (mPlayer.getVisibility() == View.VISIBLE) {
            return;
        }
        mPlayer.setVisibility(View.VISIBLE);
        mPlayer.setTranslationY(getResources().getDisplayMetrics().heightPixels * 0.25f);
        mPlayer.setAlpha(0f);
        mPlayer.animate().translationY(0).alpha(1f).setDuration(220).start();
        mPlayerTitle.setSelected(true); // long titles scroll
        updateProgress();
        applyVideo();
    }

    private void hidePlayer() {
        exitFullscreen();
        mQueue.setVisibility(View.GONE);
        mPlayerClosing = true;
        applyVideo(); // back to the sound only
        mPlayer.animate().translationY(getResources().getDisplayMetrics().heightPixels * 0.25f).alpha(0f).setDuration(180)
                .withEndAction(() -> {
                    mPlayerClosing = false;
                    mPlayer.setVisibility(View.GONE);
                    mPlayer.setTranslationY(0);
                    mPlayer.setAlpha(1f);
                }).start();
    }

    private void togglePlay() {
        if (mController == null) {
            return;
        }
        PlaybackStateCompat state = mController.getPlaybackState();
        if (state != null && (state.getState() == PlaybackStateCompat.STATE_PLAYING
                || state.getState() == PlaybackStateCompat.STATE_BUFFERING)) {
            mController.getTransportControls().pause();
        } else {
            mController.getTransportControls().play();
        }
    }

    private final MediaControllerCompat.Callback mControllerCallback = new MediaControllerCompat.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackStateCompat state) {
            showPlayback();
            mQueueAdapter.notifyDataSetChanged();
        }

        @Override
        public void onMetadataChanged(MediaMetadataCompat metadata) {
            showPlayback();
        }

        @Override
        public void onQueueChanged(List<MediaSessionCompat.QueueItem> queue) {
            showQueue();
        }

        @Override
        public void onSessionEvent(String event, Bundle extras) {
            if (CarMusicService.EVENT_IMPORT.equals(event) && extras != null) {
                onImportEvent(extras);
            }
        }

        @Override
        public void onShuffleModeChanged(int shuffleMode) {
            showPlayback();
        }
    };

    private void showPlayback() {
        if (mController == null) {
            return;
        }
        showCastState();
        MediaMetadataCompat metadata = mController.getMetadata();
        PlaybackStateCompat state = mController.getPlaybackState();
        boolean hasSong = metadata != null && !TextUtils.isEmpty(metadata.getString(MediaMetadataCompat.METADATA_KEY_TITLE));
        mMini.setVisibility(hasSong ? View.VISIBLE : View.GONE);
        String error = state != null && state.getState() == PlaybackStateCompat.STATE_ERROR && state.getErrorMessage() != null
                ? state.getErrorMessage().toString() : null;
        if (error != null && !error.equals(mLastError)) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show();
        }
        mLastError = error;
        if (!hasSong) {
            return;
        }
        String playing = metadata.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID);
        if (!TextUtils.equals(playing, mPlayingId)) {
            mPlayingId = playing;
            mAdapter.notifyDataSetChanged(); // mark the song playing
        }
        String title = metadata.getString(MediaMetadataCompat.METADATA_KEY_TITLE);
        String artist = metadata.getString(MediaMetadataCompat.METADATA_KEY_ARTIST);
        String album = metadata.getString(MediaMetadataCompat.METADATA_KEY_ALBUM);
        mMiniTitle.setText(title);
        mMiniArtist.setText(artist);
        if (!TextUtils.equals(mPlayerTitle.getText(), title)) {
            mPlayerTitle.setText(title);
        }
        mPlayerArtist.setText(artist);
        mPlayerAlbum.setText(album);
        mPlayerAlbum.setVisibility(TextUtils.isEmpty(album) ? View.GONE : View.VISIBLE);
        if (TextUtils.isEmpty(mSource)) {
            mSource = getString(R.string.app_name);
        }
        String castDevice = showCastState();
        if (castDevice != null) {
            mMiniArtist.setText(TextUtils.isEmpty(artist) ? L.t("En ") + castDevice : artist + L.t(" · En ") + castDevice);
        }
        String art = metadata.getString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI);
        if (art != null) {
            Uri uri = Uri.parse(art);
            Object source = MusicArtLoader.source(this, uri); // YouTube now, the MusicBrainz cover when found
            if (!art.equals(mArtUri) || !source.equals(mArtSource)) {
                mArtUri = art;
                mArtSource = source;
                Glide.with(mMiniArt).load(source).centerCrop().into(mMiniArt);
                Glide.with(mPlayerArt).load(source).centerCrop().into(mPlayerArt);
                loadColor(source);
                MusicArtLoader.lookUp(this, uri);
            }
        }
        boolean isPlaying = state != null && (state.getState() == PlaybackStateCompat.STATE_PLAYING
                || state.getState() == PlaybackStateCompat.STATE_BUFFERING);
        mPlayingNow = isPlaying;
        if (mPlayerShuffle != null) {
            boolean shuffle = mController.getShuffleMode() == PlaybackStateCompat.SHUFFLE_MODE_ALL;
            mPlayerShuffle.setImageResource(shuffle ? R.drawable.music_ic_shuffle_on : R.drawable.music_ic_shuffle);
            mPlayerShuffle.setAlpha(shuffle ? 1f : 0.7f);
            mPlayerShuffle.setContentDescription(shuffle ? L.t("Aleatorio: sí") : L.t("Aleatorio: no"));
        }
        keepScreenOn();
        int icon = isPlaying ? R.drawable.mobile_ic_pause : R.drawable.mobile_ic_play;
        mMiniPlay.setImageResource(icon);
        mPlayerPlay.setImageResource(icon);
        mFullPlay.setImageResource(icon);
        mFullTitle.setText(artist != null ? title + " · " + artist : title);
        updateProgress();
    }

    // ---------------------------------------------------------------- colours after the cover

    /** The main colour of the cover tints the player, the mini player and the top of the screen. */
    private void loadColor(Object art) {
        Glide.with(this).asBitmap().load(art).into(new CustomTarget<Bitmap>(48, 48) {
            @Override
            public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                if (!isFinishing()) {
                    applyColor(mainColor(resource));
                }
            }

            @Override
            public void onLoadCleared(@Nullable Drawable placeholder) {
                // nothing to free
            }
        });
    }

    /** The most colourful average of the picture (greys count less), not too light or dark. */
    private static int mainColor(Bitmap bitmap) {
        long r = 0;
        long g = 0;
        long b = 0;
        long weight = 0;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        float[] hsv = new float[3];
        for (int y = 0; y < height; y += 2) {
            for (int x = 0; x < width; x += 2) {
                int pixel = bitmap.getPixel(x, y);
                Color.colorToHSV(pixel, hsv);
                int w = 1 + (int) (hsv[1] * hsv[2] * 10);
                r += Color.red(pixel) * w;
                g += Color.green(pixel) * w;
                b += Color.blue(pixel) * w;
                weight += w;
            }
        }
        if (weight == 0) {
            return 0xFF2A3B36;
        }
        int color = Color.rgb((int) (r / weight), (int) (g / weight), (int) (b / weight));
        Color.colorToHSV(color, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.25f);
        hsv[2] = Math.max(0.35f, Math.min(0.75f, hsv[2]));
        return Color.HSVToColor(hsv);
    }

    private static int darken(int color, float amount) {
        return Color.rgb((int) (Color.red(color) * (1 - amount)), (int) (Color.green(color) * (1 - amount)),
                (int) (Color.blue(color) * (1 - amount)));
    }

    private void applyColor(int color) {
        GradientDrawable player = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{darken(color, 0.25f), darken(color, 0.6f), BG});
        mPlayer.setBackground(player);
        GradientDrawable mini = new GradientDrawable();
        mini.setCornerRadius(14 * getResources().getDisplayMetrics().density);
        mini.setColor(darken(color, 0.45f));
        mMini.setBackground(mini);
        mMini.setClipToOutline(true);
        GradientDrawable glow = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{(darken(color, 0.4f) & 0x00FFFFFF) | 0x99000000, BG & 0x00FFFFFF});
        mGlow.setBackground(glow);
    }

    // ---------------------------------------------------------------- progress

    private long duration() {
        MediaMetadataCompat metadata = mController != null ? mController.getMetadata() : null;
        return metadata != null ? metadata.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) : 0;
    }

    private long position() {
        PlaybackStateCompat state = mController != null ? mController.getPlaybackState() : null;
        if (state == null) {
            return 0;
        }
        long position = state.getPosition();
        if (state.getState() == PlaybackStateCompat.STATE_PLAYING) {
            position += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime()) * state.getPlaybackSpeed());
        }
        long duration = duration();
        return duration > 0 ? Math.min(position, duration) : position;
    }

    private void updateProgress() {
        long duration = duration();
        long position = position();
        float fraction = duration > 0 ? Math.min(1f, position / (float) duration) : 0f;
        mMiniProgress.setPivotX(0);
        mMiniProgress.setScaleX(fraction);
        if (mSeeking) {
            return;
        }
        mPlayerTime.setText(formatTime(position));
        mPlayerDuration.setText(duration > 0 ? formatTime(duration) : "");
        mPlayerSeek.setProgress((int) (fraction * 1000));
        if (mFullscreen) {
            mFullTime.setText(formatTime(position));
            mFullDuration.setText(duration > 0 ? formatTime(duration) : "");
            mFullSeek.setProgress((int) (fraction * 1000));
        }
    }

    private final Runnable mTicker = new Runnable() {
        @Override
        public void run() {
            if (mMini.getVisibility() == View.VISIBLE || mPlayer.getVisibility() == View.VISIBLE || mFullscreen) {
                updateProgress();
            }
            mHandler.postDelayed(this, 500);
        }
    };

    private static String formatTime(long ms) {
        long total = Math.max(0, ms) / 1000;
        return String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60);
    }

    // ---------------------------------------------------------------- queue

    private void showQueue() {
        List<MediaSessionCompat.QueueItem> queue = mController != null ? mController.getQueue() : null;
        mQueueAdapter.setItems(queue != null ? queue : new ArrayList<>());
    }

    private long activeQueueId() {
        PlaybackStateCompat state = mController != null ? mController.getPlaybackState() : null;
        return state != null ? state.getActiveQueueItemId() : MediaSessionCompat.QueueItem.UNKNOWN_ID;
    }

    private final class QueueAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<MediaSessionCompat.QueueItem> mItems = new ArrayList<>();

        void setItems(List<MediaSessionCompat.QueueItem> items) {
            mItems.clear();
            mItems.addAll(items);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.music_row, parent, false);
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            MediaSessionCompat.QueueItem item = mItems.get(position);
            boolean current = item.getQueueId() == activeQueueId();
            bindRow(holder.itemView, item.getDescription(), false, current);
            holder.itemView.setAlpha(item.getQueueId() < activeQueueId() ? 0.5f : 1f); // already played
            holder.itemView.setOnClickListener(v -> {
                if (mController != null) {
                    mController.getTransportControls().skipToQueueItem(item.getQueueId());
                }
            });
        }
    }

    // ---------------------------------------------------------------- lists

    private boolean isPlaying(MediaDescriptionCompat description) {
        String id = description.getMediaId();
        return mPlayingId != null && id != null && id.startsWith("v:" + mPlayingId + "@");
    }

    private static boolean isRound(MediaDescriptionCompat description) {
        String id = description.getMediaId();
        return id != null && (id.startsWith("art:") || id.startsWith("ch:"));
    }

    private void bindArt(ImageView view, MediaDescriptionCompat description) {
        view.setBackgroundResource(isRound(description) ? R.drawable.music_round_bg
                : (view.getId() == R.id.music_hero_art ? R.drawable.music_art_big_bg : R.drawable.music_art_bg));
        view.setClipToOutline(true);
        Uri icon = description.getIconUri();
        if (icon != null) {
            MusicArtLoader.into(view, icon);
        } else {
            Glide.with(view).clear(view);
            view.setImageDrawable(null);
        }
    }

    private void bindRow(View view, MediaDescriptionCompat description, boolean browsable, boolean playing) {
        TextView title = view.findViewById(R.id.music_row_title);
        title.setText(description.getTitle());
        title.setTextColor(playing ? getResources().getColor(R.color.music_accent) : getResources().getColor(R.color.family_text));
        TextView subtitle = view.findViewById(R.id.music_row_subtitle);
        CharSequence sub = description.getSubtitle();
        subtitle.setText(sub);
        subtitle.setVisibility(TextUtils.isEmpty(sub) ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.music_row_more).setVisibility(browsable ? View.VISIBLE : View.GONE);
        bindArt(view.findViewById(R.id.music_row_art), description);
    }

    /** «Nueva lista» at the top of «Tus listas». */
    private static final Object NEW_LIST = new Object();

    /** A shelf of covers that scrolls sideways. */
    private static final class Shelf {
        final List<MediaItem> items;

        Shelf(List<MediaItem> items) {
            this.items = items;
        }
    }

    private final class MusicAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_ITEM = 1;
        private static final int TYPE_SHELF = 2;
        private static final int TYPE_HERO = 3;
        private final List<Object> mItems = new ArrayList<>();
        private final RecyclerView.RecycledViewPool mCardPool = new RecyclerView.RecycledViewPool();

        void setItems(List<Object> items) {
            mItems.clear();
            mItems.addAll(items);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        @Override
        public int getItemViewType(int position) {
            Object item = mItems.get(position);
            if (item instanceof String) {
                return TYPE_HEADER;
            }
            if (item instanceof Shelf) {
                return TYPE_SHELF;
            }
            if (item instanceof Hero) {
                return TYPE_HERO;
            }
            return TYPE_ITEM;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            int layout;
            switch (viewType) {
                case TYPE_HEADER:
                    layout = R.layout.music_section;
                    break;
                case TYPE_SHELF:
                    layout = R.layout.music_shelf;
                    break;
                case TYPE_HERO:
                    layout = R.layout.music_hero;
                    break;
                default:
                    layout = R.layout.music_row;
            }
            View view = inflater.inflate(layout, parent, false);
            if (viewType == TYPE_SHELF) {
                RecyclerView shelf = (RecyclerView) view;
                shelf.setLayoutManager(new LinearLayoutManager(parent.getContext(), LinearLayoutManager.HORIZONTAL, false));
                shelf.setRecycledViewPool(mCardPool);
                shelf.setAdapter(new CardAdapter());
            }
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object item = mItems.get(position);
            View view = holder.itemView;
            if (item instanceof String) {
                ((TextView) view).setText((String) item);
            } else if (item instanceof Shelf) {
                CardAdapter cards = (CardAdapter) ((RecyclerView) view).getAdapter();
                if (view.getTag() != item) {
                    view.setTag(item);
                    cards.setItems(((Shelf) item).items);
                    ((RecyclerView) view).scrollToPosition(0);
                } else {
                    cards.notifyDataSetChanged(); // same shelf: only the song playing changes
                }
            } else if (item instanceof Hero) {
                Hero hero = (Hero) item;
                ImageView art = view.findViewById(R.id.music_hero_art);
                art.setBackgroundResource(hero.round ? R.drawable.music_round_bg : R.drawable.music_art_big_bg);
                art.setClipToOutline(true);
                if (hero.art != null) {
                    MusicArtLoader.into(art, hero.art);
                } else {
                    Glide.with(art).clear(art);
                    art.setImageResource(R.mipmap.app_icon);
                }
                ((TextView) view.findViewById(R.id.music_hero_title)).setText(hero.title);
                ((TextView) view.findViewById(R.id.music_hero_subtitle)).setText(hero.subtitle);
                view.findViewById(R.id.music_hero_play).setOnClickListener(v -> playFirst());
            } else {
                if (item == NEW_LIST) {
                    TextView title = view.findViewById(R.id.music_row_title);
                    title.setText(L.t("Nueva lista"));
                    title.setTextColor(getResources().getColor(R.color.family_text));
                    TextView subtitle = view.findViewById(R.id.music_row_subtitle);
                    subtitle.setText(L.t("Crea una lista de canciones en tu cuenta"));
                    subtitle.setVisibility(View.VISIBLE);
                    view.findViewById(R.id.music_row_more).setVisibility(View.GONE);
                    ImageView art = view.findViewById(R.id.music_row_art);
                    Glide.with(art).clear(art);
                    art.setBackgroundResource(R.drawable.music_art_bg);
                    art.setScaleType(ImageView.ScaleType.CENTER);
                    art.setImageResource(R.drawable.music_ic_add);
                    view.setOnClickListener(v -> listsMenu().newList(null));
                    view.setOnLongClickListener(null);
                    return;
                }
                MediaItem media = (MediaItem) item;
                ((ImageView) view.findViewById(R.id.music_row_art)).setScaleType(ImageView.ScaleType.CENTER_CROP);
                bindRow(view, media.getDescription(), media.isBrowsable(), isPlaying(media.getDescription()));
                view.setOnClickListener(v -> onItemClicked(media));
                view.setOnLongClickListener(v -> onItemLongClicked(media));
            }
        }
    }

    private final class CardAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<MediaItem> mCards = new ArrayList<>();

        void setItems(List<MediaItem> items) {
            mCards.clear();
            mCards.addAll(items);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return mCards.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.music_card, parent, false);
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            MediaItem media = mCards.get(position);
            MediaDescriptionCompat description = media.getDescription();
            View view = holder.itemView;
            TextView title = view.findViewById(R.id.music_card_title);
            title.setText(description.getTitle());
            title.setGravity(isRound(description) ? android.view.Gravity.CENTER_HORIZONTAL : android.view.Gravity.START);
            TextView subtitle = view.findViewById(R.id.music_card_subtitle);
            subtitle.setText(description.getSubtitle());
            subtitle.setGravity(isRound(description) ? android.view.Gravity.CENTER_HORIZONTAL : android.view.Gravity.START);
            subtitle.setVisibility(TextUtils.isEmpty(description.getSubtitle()) ? View.GONE : View.VISIBLE);
            bindArt(view.findViewById(R.id.music_card_art), description);
            view.findViewById(R.id.music_card_playing).setVisibility(isPlaying(description) ? View.VISIBLE : View.GONE);
            view.setOnClickListener(v -> onItemClicked(media));
            view.setOnLongClickListener(v -> onItemLongClicked(media));
        }
    }
}
