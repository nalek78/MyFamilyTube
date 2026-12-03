package es.myfamilytube.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The start screen: the icon in big, coming in with a little bounce and then beating like music,
 * with sound waves coming out of it, while the first screen loads. It goes away (fading) once
 * the music is ready, never before a moment nor after a few seconds.
 */
final class MusicSplash {
    private static final long MIN_MS = 1300;
    private static final long MAX_MS = 6000;

    private final Activity mActivity;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private FrameLayout mRoot;
    private AnimatorSet mBeat;
    private Waves mWaves;
    private long mShownAt;
    private boolean mHiding;

    MusicSplash(Activity activity) {
        mActivity = activity;
    }

    private int dp(float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, mActivity.getResources().getDisplayMetrics());
    }

    void show() {
        ViewGroup content = mActivity.findViewById(android.R.id.content);
        mRoot = new FrameLayout(mActivity);
        mRoot.setBackgroundColor(mActivity.getResources().getColor(R.color.family_bg));
        mRoot.setClickable(true); // nothing underneath is touched while it shows

        mWaves = new Waves(mActivity, mActivity.getResources().getColor(R.color.music_accent));
        mRoot.addView(mWaves, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout middle = new LinearLayout(mActivity);
        middle.setOrientation(LinearLayout.VERTICAL);
        middle.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView icon = new ImageView(mActivity);
        icon.setImageResource(R.mipmap.app_icon);
        middle.addView(icon, new LinearLayout.LayoutParams(dp(160), dp(160)));
        TextView name = new TextView(mActivity);
        name.setText(R.string.app_name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        name.setLetterSpacing(0.04f);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameParams.topMargin = dp(22);
        middle.addView(name, nameParams);
        FrameLayout.LayoutParams middleParams = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        middleParams.bottomMargin = dp(40);
        mRoot.addView(middle, middleParams);
        content.addView(mRoot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mShownAt = SystemClock.elapsedRealtime();

        // in: the icon grows with a little bounce, the name rises
        icon.setScaleX(0.55f);
        icon.setScaleY(0.55f);
        icon.setAlpha(0f);
        name.setAlpha(0f);
        name.setTranslationY(dp(18));
        AnimatorSet in = new AnimatorSet();
        in.playTogether(
                ObjectAnimator.ofFloat(icon, View.SCALE_X, 0.55f, 1f),
                ObjectAnimator.ofFloat(icon, View.SCALE_Y, 0.55f, 1f),
                ObjectAnimator.ofFloat(icon, View.ALPHA, 0f, 1f));
        in.setInterpolator(new OvershootInterpolator(2.2f));
        in.setDuration(650);
        AnimatorSet nameIn = new AnimatorSet();
        nameIn.playTogether(ObjectAnimator.ofFloat(name, View.ALPHA, 0f, 1f),
                ObjectAnimator.ofFloat(name, View.TRANSLATION_Y, dp(18), 0f));
        nameIn.setStartDelay(300);
        nameIn.setDuration(500);
        nameIn.setInterpolator(new DecelerateInterpolator());
        in.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                beat(icon);
                mWaves.start();
            }
        });
        in.start();
        nameIn.start();
        mHandler.postDelayed(this::hide, MAX_MS);
    }

    /** Beats like music: a quick swell and back, again and again. */
    private void beat(View icon) {
        if (mHiding) {
            return;
        }
        ObjectAnimator x = ObjectAnimator.ofFloat(icon, View.SCALE_X, 1f, 1.09f, 1f, 1.04f, 1f);
        ObjectAnimator y = ObjectAnimator.ofFloat(icon, View.SCALE_Y, 1f, 1.09f, 1f, 1.04f, 1f);
        x.setRepeatCount(ValueAnimator.INFINITE);
        y.setRepeatCount(ValueAnimator.INFINITE);
        mBeat = new AnimatorSet();
        mBeat.playTogether(x, y);
        mBeat.setDuration(900);
        mBeat.setInterpolator(new AccelerateDecelerateInterpolator());
        mBeat.start();
    }

    /** The first screen is ready: away (after the minimum, so it isn't a flash). */
    void hide() {
        if (mRoot == null || mHiding) {
            return;
        }
        long waited = SystemClock.elapsedRealtime() - mShownAt;
        if (waited < MIN_MS) {
            mHandler.postDelayed(this::hide, MIN_MS - waited);
            return;
        }
        mHiding = true;
        mHandler.removeCallbacksAndMessages(null);
        FrameLayout root = mRoot;
        root.animate().alpha(0f).scaleX(1.06f).scaleY(1.06f).setDuration(350)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (mBeat != null) {
                        mBeat.cancel();
                    }
                    mWaves.stop();
                    ViewGroup parent = (ViewGroup) root.getParent();
                    if (parent != null) {
                        parent.removeView(root);
                    }
                    mRoot = null;
                })
                .start();
    }

    boolean isShowing() {
        return mRoot != null && !mHiding;
    }

    /** Rings that come out of the icon and fade, like sound. */
    private static final class Waves extends View {
        private static final int RINGS = 3;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator mTime;
        private float mPhase;

        Waves(Context context, int color) {
            super(context);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setColor(color);
            mPaint.setStrokeWidth(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 3, context.getResources().getDisplayMetrics()));
        }

        void start() {
            mTime = ValueAnimator.ofFloat(0f, 1f);
            mTime.setDuration(2400);
            mTime.setRepeatCount(ValueAnimator.INFINITE);
            mTime.setInterpolator(new LinearInterpolator());
            mTime.addUpdateListener(animation -> {
                mPhase = (float) animation.getAnimatedValue();
                invalidate();
            });
            mTime.start();
        }

        void stop() {
            if (mTime != null) {
                mTime.cancel();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (mTime == null) {
                return;
            }
            float density = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f - 51 * density; // the icon's middle (above the name)
            float from = 70 * density;
            float to = Math.min(getWidth(), getHeight()) * 0.55f;
            for (int i = 0; i < RINGS; i++) {
                float t = (mPhase + i / (float) RINGS) % 1f;
                float radius = from + (to - from) * t;
                mPaint.setAlpha((int) (150 * (1f - t) * (1f - t)));
                canvas.drawCircle(cx, cy, radius, mPaint);
            }
        }
    }
}
