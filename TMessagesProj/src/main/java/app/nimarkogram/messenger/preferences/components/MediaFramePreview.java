/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.VideoForwardDrawable;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.mediaglow.MediaGlowController;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class MediaFramePreview extends View implements Theme.Colorable {
    private final Theme.ResourcesProvider colors;
    private final boolean playback;
    private final Drawable image;
    private final GestureDetector detector;
    private final RectF crop = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final AnimatedFloat glow = new AnimatedFloat(this, 0, 330, CubicBezierInterpolator.EASE_OUT_QUINT);
    private Bitmap blurred;
    private int generation;
    private int themeColor;
    private VideoForwardDrawable indicator;
    private boolean seeking, continuous, fromSlider;
    private final Runnable afterDrag = () -> {
        if (indicator != null && !seeking) indicator.setShowing(false);
    };
    private final Runnable hideTime = () -> {
        indicator = null;
        invalidate();
    };

    public MediaFramePreview(Context context, BaseFragment owner, boolean playback) {
        super(context);
        colors = owner.getResourceProvider();
        this.playback = playback;
        image = ContextCompat.getDrawable(context, playback
                ? R.drawable.nm_preview_video : R.drawable.nm_preview_photo).mutate();
        setBackground(Theme.createRoundRectDrawable(dp(16), Color.BLACK));
        setClipToOutline(true);
        detector = playback ? new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return isClickable(); }
            @Override public boolean onDoubleTap(MotionEvent e) {
                int third = getWidth() / 3;
                if (e.getX() < third) skip(true);
                else if (e.getX() >= 2 * third) skip(false);
                return true;
            }
        }) : null;
        if (playback) {
            detector.setIsLongpressEnabled(false);
            setOnClickListener(v -> skip(false));
        }
        updateColors();
        refresh(false);
    }

    @Override public void updateColors() {
        int next = Theme.getColor(Theme.key_windowBackgroundWhite, colors);
        if (!playback && next != themeColor && !Theme.isAnimatingColor()) {
            themeColor = next;
            blurred = null;
            ++generation;
            prepareGlow();
        }
    }

    private void prepareGlow() {
        if (playback || blurred != null || !AppConfig.mediaGlow || !isAttachedToWindow()) return;
        int request = ++generation;
        MediaGlowController.prepareSettingsPreview(getResources(), themeColor, bitmap -> {
            if (request != generation || !isAttachedToWindow()) return;
            blurred = bitmap;
            invalidate();
        });
    }

    public void refresh(boolean animated) {
        if (playback) {
            setClickable(AppConfig.videoSeekDuration > 0);
            setContentDescription(getString(isClickable() ? R.string.NM_PV_Seek : R.string.NM_WSB_Status_Off));
            removeCallbacks(afterDrag);
            removeCallbacks(hideTime);
            if (!animated) seeking = false;
            if (animated && isClickable() && isAttachedToWindow() && isShown()) {
                showStep();
            } else {
                indicator = null;
            }
        } else {
            setContentDescription(getString(R.string.NM_MediaGlow));
            if (!animated || !MessageMenuTelegramPlus.shouldAnimate()) {
                glow.set(AppConfig.mediaGlow && blurred != null ? 1f : 0f, true);
            }
            prepareGlow();
        }
        invalidate();
    }

    public void setSeeking(boolean pressed) {
        seeking = pressed;
        removeCallbacks(afterDrag);
        removeCallbacks(hideTime);
        if (!isClickable() || !isAttachedToWindow()) {
            if (!isAttachedToWindow()) seeking = false;
            return;
        }
        if (pressed) {
            showStep();
        } else if (indicator != null) {
            if (MessageMenuTelegramPlus.shouldAnimate()) postDelayed(afterDrag, 350);
            else showStaticStep();
        }
    }

    private VideoForwardDrawable newIndicator(boolean once) {
        VideoForwardDrawable drawable = new VideoForwardDrawable(false);
        drawable.setOneShootAnimation(once);
        drawable.setDelegate(new VideoForwardDrawable.VideoForwardDrawableDelegate() {
            @Override public void onAnimationEnd() {
                if (indicator == drawable) indicator = null;
                invalidate();
            }
            @Override public void invalidate() { MediaFramePreview.this.invalidate(); }
        });
        return drawable;
    }

    private void showStep() {
        fromSlider = true;
        if (indicator == null || !continuous || !seeking) {
            continuous = seeking;
            indicator = newIndicator(!seeking);
            indicator.setLeftSide(false);
        }
        if (seeking) indicator.setShowing(true);
        indicator.setTime(AppConfig.videoSeekDuration * 1000L);
        if (!MessageMenuTelegramPlus.shouldAnimate()) showStaticStep();
        invalidate();
    }

    private void showStaticStep() {
        CharSequence shown = indicator.showPreviewFrame();
        if (!seeking) {
            postDelayed(hideTime, 950);
            if (shown != null) announceForAccessibility(shown);
        }
    }

    private void skip(boolean left) {
        if (seeking || !isAttachedToWindow() || !isShown() || AppConfig.videoSeekDuration <= 0) return;
        removeCallbacks(afterDrag);
        removeCallbacks(hideTime);
        if (indicator == null || fromSlider) indicator = newIndicator(true);
        continuous = fromSlider = false;
        indicator.setLeftSide(left);
        indicator.addTime(AppConfig.videoSeekDuration * 1000L);
        if (!MessageMenuTelegramPlus.shouldAnimate()) showStaticStep();
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        return detector != null && isClickable() && detector.onTouchEvent(event);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Math.min(dp(150), Math.round(width * .43f)));
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (blurred != null && !blurred.isRecycled()) {
            float t = glow.set(AppConfig.mediaGlow ? 1f : 0f, !MessageMenuTelegramPlus.shouldAnimate());
            if (t > 0) {
                float scale = Math.max(w / (float) blurred.getWidth(), h / (float) blurred.getHeight());
                float x = (w - scale * blurred.getWidth()) / 2f;
                float y = (h - scale * blurred.getHeight()) / 2f;
                crop.set(x, y, w - x, h - y);
                paint.setAlpha(Math.round(255 * t));
                canvas.drawBitmap(blurred, null, crop, paint);
            }
        }
        int iw = image.getIntrinsicWidth(), ih = image.getIntrinsicHeight();
        float scale = playback ? Math.max(w / (float) iw, h / (float) ih)
                : Math.min(w / (float) iw, h / (float) ih);
        int width = Math.round(iw * scale), height = Math.round(ih * scale);
        int left = (w - width) / 2, top = (h - height) / 2;
        image.setBounds(left, top, left + width, top + height);
        image.draw(canvas);
        if (playback && indicator != null) {
            indicator.setBounds(0, 0, w, h);
            indicator.draw(canvas);
            if (indicator != null && indicator.isFullyHidden()) indicator = null;
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateColors();
        refresh(false);
    }

    @Override protected void onDetachedFromWindow() {
        ++generation;
        seeking = false;
        removeCallbacks(hideTime);
        removeCallbacks(afterDrag);
        indicator = null;
        super.onDetachedFromWindow();
    }
}
