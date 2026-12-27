package es.myfamilytube.auto;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.ChatReceiver;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.ExoPlayerInitializer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.CustomOverridesRenderersFactory;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;

import java.io.InputStream;
import java.util.List;

/**
 * The same YouTube engine as the phone player, without a screen: for Android Auto.
 * Only the sound is downloaded (the video track is turned off).
 */
final class CarPlayer implements PlaybackView, BasePresenter.Headless {
    interface Listener {
        void onStateChanged();

        /** The engine wants to close the player (end of a list, content not allowed…). */
        void onFinishRequested();
    }

    private final Context mContext;
    private final Listener mListener;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final PlaybackPresenter mPresenter;
    private ExoPlayerController mController;
    private ExoPlayerInitializer mInitializer;
    private SimpleExoPlayer mPlayer;
    private boolean mEngineBlocked;
    private int mResizeMode;
    private float mSpeed = 1.0f;

    private final Player.EventListener mStateListener = new Player.EventListener() {
        @Override
        public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
            if (playbackState == Player.STATE_READY) {
                setVolume(1.0f); // in case the engine didn't: the song's own level
            }
            noteState("por internet", playbackState);
            mListener.onStateChanged();
        }

        @Override
        public void onTracksChanged(com.google.android.exoplayer2.source.TrackGroupArray trackGroups,
                                    com.google.android.exoplayer2.trackselection.TrackSelectionArray trackSelections) {
            mHandler.post(CarPlayer.this::selectBestAudio);
            mHandler.post(CarPlayer.this::applyVideoMode);
        }
    };


    // ---------------------------------------------------------------- notes for «Diagnóstico» when the sound stutters

    private long mBufferingSince;
    private int mUnderruns;
    private long mUnderrunNoteAt;

    private void note(String text) {
        es.myfamilytube.FamilyDiagnostics.instance(mContext).log(text);
    }

    private void noteState(String who, int state) {
        if (state == Player.STATE_BUFFERING) {
            if (mBufferingSince == 0) {
                mBufferingSince = android.os.SystemClock.elapsedRealtime();
            }
        } else if (mBufferingSince != 0) {
            long waited = android.os.SystemClock.elapsedRealtime() - mBufferingSince;
            mBufferingSince = 0;
            if (state == Player.STATE_READY && waited > 300) {
                note("Sonido: parado " + waited + " ms esperando datos (" + who + ")");
            }
        }
    }

    /** The phone didn't give the sound card data in time (busy phone, not the connection). */
    private final com.google.android.exoplayer2.analytics.AnalyticsListener mUnderrunListener =
            new com.google.android.exoplayer2.analytics.AnalyticsListener() {
                @Override
                public void onAudioUnderrun(EventTime eventTime, int bufferSize, long bufferSizeMs, long elapsedSinceLastFeedMs) {
                    mUnderruns++;
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - mUnderrunNoteAt > 10_000) {
                        mUnderrunNoteAt = now;
                        note("Sonido: cortes del móvil al dar el sonido (" + mUnderruns + " en total, último hueco "
                                + elapsedSinceLastFeedMs + " ms)");
                    }
                }
            };

    // ---------------------------------------------------------------- the video, on the phone

    /** The picture is wanted (phone player in «Vídeo»). Otherwise only the sound. */
    private boolean mVideoMode;
    private android.view.TextureView mVideoView;
    private VideoSizeListener mVideoSizeListener;
    private static final int MAX_VIDEO_HEIGHT = 720;

    interface VideoSizeListener {
        void onVideoSize(int width, int height, float pixelRatio);
    }

    private final com.google.android.exoplayer2.video.VideoListener mVideoListener = new com.google.android.exoplayer2.video.VideoListener() {
        @Override
        public void onVideoSizeChanged(int width, int height, int unappliedRotationDegrees, float pixelWidthHeightRatio) {
            VideoSizeListener listener = mVideoSizeListener;
            if (listener != null) {
                listener.onVideoSize(width, height, pixelWidthHeightRatio);
            }
        }
    };

    boolean isVideoMode() {
        return mVideoMode;
    }

    /** Where the picture is drawn (null: nowhere). */
    void setVideoView(android.view.TextureView view, VideoSizeListener sizeListener) {
        boolean changed = mVideoView != view;
        if (mPlayer != null && mVideoView != null && changed) {
            mPlayer.clearVideoTextureView(mVideoView);
        }
        mVideoView = view;
        mVideoSizeListener = sizeListener;
        if (mPlayer != null && view != null) {
            mPlayer.setVideoTextureView(view);
            if (changed) {
                refreshPictureWhenReady(view, 0);
            }
        }
    }

    /**
     * Turning the phone moves the picture to another view (normal ↔ full screen). Some phones
     * (Xiaomi among them) don't move the decoder's output to the new surface and the picture
     * froze while the sound went on. Once the new view is ready, a seek to the same point makes
     * the decoder draw again there.
     */
    private void refreshPictureWhenReady(android.view.TextureView view, int tries) {
        mHandler.removeCallbacks(mRefreshPicture);
        mRefreshPicture = () -> {
            if (mPlayer == null || mVideoView != view || !mVideoMode || mLocalVideo != null || isRemote()) {
                return;
            }
            if (!view.isAvailable()) {
                if (tries < 30) {
                    refreshPictureWhenReady(view, tries + 1); // up to 3 s waiting for its surface
                }
                return;
            }
            FormatItem video = mController != null ? mController.getVideoFormat() : null;
            if (video == null || FormatItem.NO_VIDEO.equals(video)) {
                return;
            }
            int state = mPlayer.getPlaybackState();
            if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) {
                mPlayer.seekTo(mPlayer.getCurrentPosition());
            }
        };
        mHandler.postDelayed(mRefreshPicture, tries == 0 ? 250 : 100);
    }

    private Runnable mRefreshPicture;

    void setVideoMode(boolean on) {
        mVideoMode = on;
        applyVideoMode();
    }

    private boolean unmetered() {
        android.net.ConnectivityManager connectivity =
                (android.net.ConnectivityManager) mContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        return connectivity != null && !connectivity.isActiveNetworkMetered();
    }

    /** «Vídeo»: the best picture up to 720p (480p with mobile data); «Canción»: no picture (much less data). */
    private void applyVideoMode() {
        if (mController == null || mLocalVideo != null) {
            return;
        }
        if (!mVideoMode) {
            FormatItem current = mController.getVideoFormat();
            if (current != null && !FormatItem.NO_VIDEO.equals(current)) {
                mController.selectFormat(FormatItem.NO_VIDEO);
            }
            return;
        }
        List<FormatItem> formats = mController.getVideoFormats();
        if (formats == null) {
            return;
        }
        FormatItem best = null;
        long bestScore = -1;
        // with mobile data, less picture (it stutters less and spends less); 30 images a second is enough
        int maxHeight = unmetered() ? MAX_VIDEO_HEIGHT : 480;
        for (FormatItem format : formats) {
            if (format == null || format.getTrack() == null || format.getTrack().format == null) {
                continue;
            }
            com.google.android.exoplayer2.Format exo = format.getTrack().format;
            int height = Math.min(exo.height, exo.width > 0 ? exo.width : exo.height); // vertical videos too
            if (height <= 0 || height > maxHeight) {
                continue;
            }
            float fps = exo.frameRate > 0 ? exo.frameRate : 30;
            long score = height * 1000L + (fps <= 31 ? 300 : 0) + Math.max(0, exo.bitrate) / 100000;
            if (score > bestScore) {
                best = format;
                bestScore = score;
            }
        }
        if (best != null && !best.equals(mController.getVideoFormat())) {
            mController.selectFormat(best);
        }
    }

    /**
     * Music: always the best sound YouTube offers for the song (usually Opus ~160 kbps) in its
     * original language, not what the connection estimate or the TV's saved choice would pick.
     */
    private void selectBestAudio() {
        if (mController == null || mLocalVideo != null) {
            return;
        }
        List<FormatItem> formats = mController.getAudioFormats();
        if (formats == null || formats.isEmpty()) {
            return;
        }
        boolean hasOriginal = false;
        for (FormatItem format : formats) {
            if (format != null && format.getLanguage() != null && format.getLanguage().contains("original")) {
                hasOriginal = true;
                break;
            }
        }
        FormatItem best = null;
        long bestScore = -1;
        for (FormatItem format : formats) {
            if (format == null || format.getTrack() == null || format.getTrack().format == null) {
                continue;
            }
            if (hasOriginal && (format.getLanguage() == null || !format.getLanguage().contains("original"))) {
                continue;
            }
            com.google.android.exoplayer2.Format exo = format.getTrack().format;
            if (exo.id != null && exo.id.contains("drc")) {
                continue; // "stable volume" copies sound flatter
            }
            String mime = exo.sampleMimeType != null ? exo.sampleMimeType : "";
            long score = Math.max(0, exo.bitrate) * 10L + (mime.contains("opus") ? 5 : 0);
            if (score > bestScore) {
                best = format;
                bestScore = score;
            }
        }
        FormatItem current = mController.getAudioFormat();
        if (best != null && !best.equals(current)) {
            mController.selectFormat(best);
        }
    }

    CarPlayer(Context context, Listener listener) {
        mContext = context.getApplicationContext();
        mListener = listener;
        mPresenter = PlaybackPresenter.instance(mContext);
    }

    // ---------------------------------------------------------------- the Chromecast

    private CastController mRemote;
    private Video mRemoteVideo;

    void setRemote(CastController remote) {
        mRemote = remote;
    }

    /** The song is playing on the Chromecast (the phone stays quiet). */
    boolean isRemote() {
        return mRemoteVideo != null && mRemote != null && mRemote.isCasting();
    }

    /** From now on this song plays on the Chromecast: the phone's players stop. */
    void playRemote(Video video) {
        stopLocal();
        if (mController != null && mPresenter.getView() == this) {
            mController.setPlayWhenReady(false);
        }
        mRemoteVideo = video;
        mListener.onStateChanged();
    }

    void stopRemote() {
        mRemoteVideo = null;
    }

    /** The song that was sent to the Chromecast (also after the connection ended). */
    Video remoteVideo() {
        return mRemoteVideo;
    }

    /** Takes the engine (the phone player, if open, gives it up) and plays the video. */
    void play(Video video) {
        stopRemote();
        stopLocal();
        ensureEngine();
        mPresenter.setView(this);
        mPresenter.onNewVideo(video);
    }

    boolean isActive() {
        return isRemote() || mLocalVideo != null || (mPlayer != null && mPresenter.getView() == this);
    }

    // ---------------------------------------------------------------- songs already on the phone

    /** Plays a song saved on the phone: needs no connection. */
    private SimpleExoPlayer mLocal;
    private Video mLocalVideo;

    private final Player.EventListener mLocalListener = new Player.EventListener() {
        @Override
        public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
            noteState("guardada", playbackState);
            mListener.onStateChanged();
            if (playbackState == Player.STATE_ENDED) {
                mHandler.post(mListener::onFinishRequested);
            }
        }

        @Override
        public void onPlayerError(com.google.android.exoplayer2.ExoPlaybackException error) {
            mHandler.post(mListener::onFinishRequested);
        }
    };

    void playLocal(Video video, java.io.File file) {
        stopRemote();
        // The engine stays quiet meanwhile
        if (mController != null && mPresenter.getView() == this) {
            mController.setPlayWhenReady(false);
        }
        if (mLocal == null) {
            mLocal = com.google.android.exoplayer2.ExoPlayerFactory.newSimpleInstance(mContext);
            mLocal.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.CONTENT_TYPE_MUSIC)
                    .build(), true);
            mLocal.addListener(mLocalListener);
            mLocal.addAnalyticsListener(mUnderrunListener);
        }
        note("Sonido: canción guardada en el móvil (" + file.getName() + ")");
        mLocalVideo = video;
        com.google.android.exoplayer2.source.MediaSource source =
                new com.google.android.exoplayer2.source.ExtractorMediaSource.Factory(
                        new com.google.android.exoplayer2.upstream.FileDataSourceFactory())
                        .createMediaSource(android.net.Uri.fromFile(file));
        mLocal.prepare(source, true, true);
        mLocal.setVolume(CarLoudness.gain(video.videoId, video.volume, mSongDir));
        mLocal.setPlayWhenReady(true);
        mListener.onStateChanged();
    }

    private void stopLocal() {
        if (mLocal != null) {
            mLocal.stop(true);
        }
        mLocalVideo = null;
    }

    boolean isLocal() {
        return mLocalVideo != null;
    }

    // What the car shows and controls, whichever of the two is playing

    Video current() {
        if (isRemote()) {
            return mRemoteVideo;
        }
        return mLocalVideo != null ? mLocalVideo : getVideo();
    }

    long uiPosition() {
        if (isRemote()) {
            return mRemote.position();
        }
        return mLocalVideo != null ? mLocal.getCurrentPosition() : getPositionMs();
    }

    long uiDuration() {
        if (isRemote()) {
            return mRemote.duration();
        }
        if (mLocalVideo != null) {
            long duration = mLocal.getDuration();
            return duration == C.TIME_UNSET ? 0 : duration;
        }
        return getDurationMs();
    }

    long uiBuffered() {
        if (isRemote()) {
            return mRemote.position();
        }
        return mLocalVideo != null ? mLocal.getBufferedPosition() : getBufferedPositionMs();
    }

    int uiState() {
        if (isRemote()) {
            return mRemote.isBuffering() ? Player.STATE_BUFFERING : Player.STATE_READY;
        }
        return mLocalVideo != null ? mLocal.getPlaybackState() : getPlaybackState();
    }

    boolean uiPlayWhenReady() {
        if (isRemote()) {
            return mRemote.wantsToPlay();
        }
        return mLocalVideo != null ? mLocal.getPlayWhenReady() : getPlayWhenReady();
    }

    boolean uiIsPlaying() {
        if (isRemote()) {
            return mRemote.isPlaying();
        }
        return mLocalVideo != null ? mLocal.getPlayWhenReady() && mLocal.getPlaybackState() == Player.STATE_READY : isPlaying();
    }

    boolean uiHasMedia() {
        if (isRemote()) {
            return true;
        }
        return mLocalVideo != null || containsMedia();
    }

    void uiSetPlayWhenReady(boolean play) {
        if (isRemote()) {
            if (play) {
                mRemote.play();
            } else {
                mRemote.pause();
            }
            mListener.onStateChanged();
            return;
        }
        if (mLocalVideo != null) {
            mLocal.setPlayWhenReady(play);
            mListener.onStateChanged();
        } else {
            setPlayWhenReady(play);
        }
    }

    void uiSeek(long positionMs) {
        if (isRemote()) {
            mRemote.seek(positionMs);
            return;
        }
        if (mLocalVideo != null) {
            mLocal.seekTo(positionMs);
        } else {
            setPositionMs(positionMs);
        }
    }

    private void ensureEngine() {
        if (mPlayer != null) {
            return;
        }
        mInitializer = new ExoPlayerInitializer(mContext);
        mController = new ExoPlayerController(mContext, mPresenter);
        DefaultTrackSelector trackSelector = new RestoreTrackSelector(new AdaptiveTrackSelection.Factory());
        mController.setTrackSelector(trackSelector);
        DefaultRenderersFactory renderersFactory = new CustomOverridesRenderersFactory(mContext);
        // The whole song is downloaded as fast as possible (sound only: about 1 MB a minute)
        mInitializer.setLoadControl(es.myfamilytube.ui.MobileBuffers.song());
        mPlayer = mInitializer.createPlayer(mContext, renderersFactory, trackSelector);
        // Music in the car: ask for the audio focus so the radio or other apps step aside
        mPlayer.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.CONTENT_TYPE_MUSIC)
                .build(), true);
        mController.setPlayer(mPlayer);
        mController.setPlayerView(new com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.PlayerView() {
            @Override
            public void setQualityInfo(String info) {
            }

            @Override
            public void setVideo(Video video) {
                mListener.onStateChanged();
            }
        });
        // Only the sound: much less data (the phone can ask for the picture: «Vídeo»)
        mController.selectFormat(FormatItem.NO_VIDEO);
        mPlayer.addListener(mStateListener);
        mPlayer.addAnalyticsListener(mUnderrunListener);
        mPlayer.addVideoListener(mVideoListener);
        if (mVideoView != null) {
            mPlayer.setVideoTextureView(mVideoView);
        }
        mPresenter.setView(this);
        mPresenter.onViewInitialized();
        mPresenter.onEngineInitialized();
    }

    void release() {
        stopLocal();
        if (mLocal != null) {
            mLocal.removeListener(mLocalListener);
            mLocal.release();
            mLocal = null;
        }
        if (mPlayer == null) {
            return;
        }
        if (mPresenter.getView() == this) {
            mPresenter.onEngineReleased();
        }
        mPlayer.removeListener(mStateListener);
        mPlayer.removeVideoListener(mVideoListener);
        if (mVideoView != null) {
            mPlayer.clearVideoTextureView(mVideoView);
        }
        mInitializer.release();
        mController.release();
        mPlayer = null;
        mController = null;
        mHandler.removeCallbacksAndMessages(null);
    }

    SimpleExoPlayer getExoPlayer() {
        return mPlayer;
    }

    int getPlaybackState() {
        return mPlayer != null ? mPlayer.getPlaybackState() : Player.STATE_IDLE;
    }

    long getBufferedPositionMs() {
        return mPlayer != null ? mPlayer.getBufferedPosition() : 0;
    }


    // ---------------------------------------------------------------- PlayerManager

    @Override
    public void setVideo(Video video) {
        if (mController != null) {
            mController.setVideo(video);
        }
        mListener.onStateChanged();
    }

    @Override
    public Video getVideo() {
        return mController != null ? mController.getVideo() : null;
    }

    @Override
    public void finish() {
        mHandler.post(mListener::onFinishRequested);
    }

    @Override
    public void finishReally() {
        finish();
    }

    @Override
    public void showBackground(String url) {
    }

    @Override
    public void showBackgroundColor(int colorResId) {
    }

    @Override
    public void resetPlayerState() {
        if (mController != null) {
            mController.resetPlayerState();
        }
    }

    @Override
    public boolean isEmbedMuted() {
        return false; // always with sound
    }

    @Override
    public boolean isEmbed() {
        // Like a player inside a card: at the end it closes instead of choosing the next video,
        // and the car's own list (with the songs saved on the phone) decides what comes next
        return true;
    }

    // ---------------------------------------------------------------- PlayerEngine

    @Override
    public void openSabr(MediaItemFormatInfo formatInfo) {
        if (mController != null) {
            mController.openSabr(formatInfo);
        }
    }

    @Override
    public void openDash(MediaItemFormatInfo formatInfo) {
        if (mController != null) {
            mController.openDash(formatInfo);
        }
    }

    @Override
    public void openDash(InputStream dashManifest) {
        if (mController != null) {
            mController.openDash(dashManifest);
        }
    }

    @Override
    public void openDashUrl(String dashManifestUrl) {
        if (mController != null) {
            mController.openDashUrl(dashManifestUrl);
        }
    }

    @Override
    public void openHlsUrl(String hlsPlaylistUrl) {
        if (mController != null) {
            mController.openHlsUrl(hlsPlaylistUrl);
        }
    }

    @Override
    public void openUrlList(List<String> urlList) {
        if (mController != null) {
            mController.openUrlList(urlList);
        }
    }

    @Override
    public void openMerged(MediaItemFormatInfo formatInfo, String hlsPlaylistUrl) {
        if (mController != null) {
            mController.openMerged(formatInfo, hlsPlaylistUrl);
        }
    }

    @Override
    public void openMerged(InputStream dashManifest, String hlsPlaylistUrl) {
        if (mController != null) {
            mController.openMerged(dashManifest, hlsPlaylistUrl);
        }
    }

    @Override
    public long getPositionMs() {
        return mController != null ? mController.getPositionMs() : 0;
    }

    @Override
    public void setPositionMs(long positionMs) {
        if (mController != null) {
            mController.setPositionMs(positionMs);
        }
    }

    @Override
    public long getDurationMs() {
        return mController != null ? mController.getDurationMs() : 0;
    }

    @Override
    public void setPlayWhenReady(boolean play) {
        if (mController != null) {
            mController.setPlayWhenReady(play);
        }
        mListener.onStateChanged();
    }

    @Override
    public boolean getPlayWhenReady() {
        return mController != null && mController.getPlayWhenReady();
    }

    @Override
    public boolean isPlaying() {
        return mController != null && mController.isPlaying();
    }

    @Override
    public boolean isLoading() {
        return mController != null && mController.isLoading();
    }

    @Override
    public List<FormatItem> getVideoFormats() {
        return mController != null ? mController.getVideoFormats() : null;
    }

    @Override
    public List<FormatItem> getAudioFormats() {
        return mController != null ? mController.getAudioFormats() : null;
    }

    @Override
    public List<FormatItem> getSubtitleFormats() {
        return mController != null ? mController.getSubtitleFormats() : null;
    }

    @Override
    public void setFormat(FormatItem option) {
        if (mController == null || option == null) {
            return;
        }
        // The engine restores the saved video quality: the picture only in «Vídeo» on the phone
        if (option.getType() == FormatItem.TYPE_VIDEO) {
            if (mVideoMode) {
                mHandler.post(this::applyVideoMode);
            } else {
                mController.selectFormat(FormatItem.NO_VIDEO);
            }
        } else if (option.getType() == FormatItem.TYPE_AUDIO) {
            mHandler.post(this::selectBestAudio); // the best sound, not the TV's saved choice
        } else {
            mController.selectFormat(option);
        }
    }

    @Override
    public Throwable getUnthrownError() {
        return mController != null ? mController.getUnthrownError() : null;
    }

    @Override
    public FormatItem getVideoFormat() {
        return mController != null ? mController.getVideoFormat() : null;
    }

    @Override
    public FormatItem getAudioFormat() {
        return mController != null ? mController.getAudioFormat() : null;
    }

    @Override
    public FormatItem getSubtitleFormat() {
        return mController != null ? mController.getSubtitleFormat() : null;
    }

    @Override
    public boolean isEngineInitialized() {
        return mPlayer != null;
    }

    @Override
    public void restartEngine() {
        Video video = getVideo();
        release();
        if (video != null) {
            play(video);
        }
    }

    @Override
    public void reloadPlayback() {
        if (mPlayer != null) {
            mPresenter.onEngineReleased();
            mPresenter.onEngineInitialized();
        }
    }

    @Override
    public void blockEngine(boolean block) {
        mEngineBlocked = block;
    }

    @Override
    public boolean isEngineBlocked() {
        return mEngineBlocked;
    }

    @Override
    public boolean isInPIPMode() {
        return false;
    }

    @Override
    public boolean containsMedia() {
        return mController != null && mController.containsMedia();
    }

    @Override
    public void setSpeed(float speed) {
        // Music in the car always at normal speed
        mSpeed = 1.0f;
        if (mController != null) {
            mController.setSpeed(1.0f);
        }
    }

    @Override
    public float getSpeed() {
        return mSpeed;
    }

    @Override
    public void setPitch(float pitch) {
        if (mController != null) {
            mController.setPitch(pitch);
        }
    }

    @Override
    public float getPitch() {
        return mController != null ? mController.getPitch() : 1.0f;
    }

    /** Where the saved songs (and their loudness) are. */
    private java.io.File mSongDir;

    void setSongDir(java.io.File dir) {
        mSongDir = dir;
    }

    @Override
    public void setVolume(float volume) {
        // The engine's own estimate is replaced by the same level for every song
        if (mController != null) {
            Video video = getVideo();
            mController.setVolume(video != null ? CarLoudness.gain(video.videoId, video.volume, mSongDir) : volume);
        }
    }

    @Override
    public float getVolume() {
        return mController != null ? mController.getVolume() : 1.0f;
    }

    @Override
    public void setResizeMode(int mode) {
        mResizeMode = mode;
    }

    @Override
    public int getResizeMode() {
        return mResizeMode;
    }

    @Override
    public void setZoomPercents(int percents) {
    }

    @Override
    public void setAspectRatio(float ratio) {
    }

    @Override
    public void setRotationAngle(int angle) {
    }

    @Override
    public void setVideoFlipEnabled(boolean enabled) {
    }

    @Override
    public void setVideoGravity(int gravity) {
    }

    // ---------------------------------------------------------------- PlayerUI (no screen)

    @Override
    public void updateSuggestions(VideoGroup group) {
    }

    @Override
    public void removeSuggestions(VideoGroup group) {
    }

    @Override
    public int getSuggestionsIndex(VideoGroup group) {
        return -1;
    }

    @Override
    public VideoGroup getSuggestionsByIndex(int index) {
        return null;
    }

    @Override
    public void focusSuggestedItem(int index) {
    }

    @Override
    public void focusSuggestedItem(Video video) {
    }

    @Override
    public void resetSuggestedPosition() {
    }

    @Override
    public boolean isSuggestionsEmpty() {
        return true;
    }

    @Override
    public void clearSuggestions() {
    }

    @Override
    public void showOverlay(boolean show) {
    }

    @Override
    public boolean isOverlayShown() {
        return false;
    }

    @Override
    public void showSuggestions(boolean show) {
    }

    @Override
    public boolean isSuggestionsShown() {
        return false;
    }

    @Override
    public void showControls(boolean show) {
    }

    @Override
    public boolean isControlsShown() {
        return false;
    }

    @Override
    public int getButtonState(int buttonId) {
        return BUTTON_OFF;
    }

    @Override
    public void setButtonState(int buttonId, int buttonState) {
    }

    @Override
    public void setChannelIcon(String iconUrl) {
    }

    @Override
    public void setSeekPreviewTitle(String title) {
    }

    @Override
    public void setNextTitle(Video nextVideo) {
    }

    @Override
    public void showDebugInfo(boolean show) {
    }

    @Override
    public void showSubtitles(boolean show) {
    }

    @Override
    public void loadStoryboard() {
    }

    @Override
    public void setTitle(String title) {
    }

    @Override
    public void showProgressBar(boolean show) {
    }

    @Override
    public void setSeekBarSegments(List<SeekBarSegment> segments) {
    }

    @Override
    public void updateEndingTime() {
    }

    @Override
    public void setChatReceiver(ChatReceiver chatReceiver) {
    }
}
