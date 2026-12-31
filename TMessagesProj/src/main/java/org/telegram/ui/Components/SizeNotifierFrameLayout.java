/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Components;

import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AdjustPanLayoutHelper;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatBackgroundDrawable;
import org.telegram.utils.glass.source.GlassSourceBitmap;

import java.util.ArrayList;

public class SizeNotifierFrameLayout extends FrameLayout implements Theme.Colorable {

    private Rect rect = new Rect();
    private Drawable backgroundDrawable;
    private boolean backgroundMotion;
    private Drawable oldBackgroundDrawable;
    private boolean oldBackgroundMotion;

    protected int keyboardHeight;
    private int bottomClip;
    protected SizeNotifierFrameLayoutDelegate delegate;
    protected final ArrayList<SizeNotifierFrameLayoutDelegate> delegates = new ArrayList<>();
    private boolean occupyStatusBar = true;
    private WallpaperParallaxEffect parallaxEffect;
    private float translationX;
    private float translationY;
    private float bgAngle;
    private float parallaxScale = 1.0f;
    private int backgroundTranslationY;
    private boolean paused = true;
    private INavigationLayout parentLayout;
    public AdjustPanLayoutHelper adjustPanLayoutHelper;
    private int emojiHeight;
    private float emojiOffset;
    private boolean animationInProgress;
    private boolean skipBackgroundDrawing;
    SnowflakesEffect snowflakesEffect;
    private boolean snowPaused;
    private float transitionSnowAlpha = -1f;
    public View backgroundView;
    private GiftContainer giftContainer;
    private GiftView giftView;
    boolean attached;


    private float themeAnimationValue = 1f;

    public void invalidateBackground() {
        if (backgroundView != null) {
            backgroundView.invalidate();
        }
    }

    public int getBottomPadding() {
        return 0;
    }

    public interface SizeNotifierFrameLayoutDelegate {
        void onSizeChanged(int keyboardHeight, boolean isWidthGreater);
    }

    public SizeNotifierFrameLayout(Context context) {
        this(context, null);
    }

    public SizeNotifierFrameLayout(Context context, INavigationLayout layout) {
        super(context);
        setWillNotDraw(false);
        parentLayout = layout;
        adjustPanLayoutHelper = createAdjustPanLayoutHelper();
    }

    private class BackgroundView extends View {
        public BackgroundView(Context context) {
            super(context);
        }

        @Override
        public void setVisibility(int visibility) {
            super.setVisibility(visibility);
            if (giftContainer != null) {
                giftContainer.updateVisibility();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (backgroundDrawable == null || skipBackgroundDrawing) {
                if (giftContainer != null) {
                    giftContainer.hide();
                }
                return;
            }
            Drawable newDrawable = getNewDrawable();
            boolean newMotion = getNewDrawableMotion();
            if (newDrawable != backgroundDrawable && newDrawable != null) {
                if (Theme.isAnimatingColor()) {
                    oldBackgroundDrawable = backgroundDrawable;
                    oldBackgroundMotion = backgroundMotion;
                }
                if (backgroundDrawable instanceof MotionBackgroundDrawable) {
                    ((MotionBackgroundDrawable) backgroundDrawable).setGiftView(null);
                }
                if (newDrawable instanceof MotionBackgroundDrawable) {
                    MotionBackgroundDrawable motionBackgroundDrawable = (MotionBackgroundDrawable) newDrawable;
                    motionBackgroundDrawable.setParentView(backgroundView);
                    motionBackgroundDrawable.setOnStaticChangedListener(staticChangedListener);
                    motionBackgroundDrawable.setGiftView(giftView);
                }
                if (backgroundDrawable instanceof MotionBackgroundDrawable && oldBackgroundDrawable != backgroundDrawable) {
                    ((MotionBackgroundDrawable) backgroundDrawable).setOnStaticChangedListener(null);
                }
                backgroundDrawable = newDrawable;
                if (attached && backgroundDrawable instanceof ChatBackgroundDrawable) {
                    ((ChatBackgroundDrawable) backgroundDrawable).onAttachedToWindow(this);
                }
                if (attached && backgroundDrawable instanceof MotionBackgroundDrawable) {
                    ((MotionBackgroundDrawable) backgroundDrawable).onAttachedToWindow();
                }
                backgroundMotion = newMotion;
                themeAnimationValue = 0f;
                onUpdateBackgroundDrawable(backgroundDrawable);
                checkMotion();
            } else if (backgroundMotion != newMotion) {
                backgroundMotion = newMotion;
                checkMotion();
            }
            themeAnimationValue = Utilities.clamp(themeAnimationValue + AndroidUtilities.screenRefreshTime / 200, 1f, 0);
            for (int a = 0; a < 2; a++) {
                Drawable drawable = a == 0 ? oldBackgroundDrawable : backgroundDrawable;
                if (drawable == null) {
                    continue;
                }
                if (a == 1 && oldBackgroundDrawable != null && parentLayout != null) {
                    drawable.setAlpha((int) (255 * themeAnimationValue));
                } else {
                    drawable.setAlpha(255);
                }
                float parallaxScale;
                float translationX;
                float translationY;
                boolean drawMotion = a == 0 ? oldBackgroundMotion : backgroundMotion;
                if (drawMotion) {
                    parallaxScale = SizeNotifierFrameLayout.this.parallaxScale;
                    translationX = SizeNotifierFrameLayout.this.translationX;
                    translationY = SizeNotifierFrameLayout.this.translationY;
                } else {
                    parallaxScale = 1.0f;
                    translationX = 0;
                    translationY = 0;
                }
                if (drawable instanceof MotionBackgroundDrawable) {
                    MotionBackgroundDrawable motionBackgroundDrawable = (MotionBackgroundDrawable) drawable;
                    if (motionBackgroundDrawable.hasPattern()) {
                        int actionBarHeight = (isActionBarVisible() ? ActionBar.getCurrentActionBarHeight() : 0) + (isStatusBarVisible() && occupyStatusBar ? AndroidUtilities.statusBarHeight : 0);
                        int viewHeight = useRootView() ? getRootView().getMeasuredHeight() - actionBarHeight : getHeight();
                        float scaleX = (float) getMeasuredWidth() / (float) drawable.getIntrinsicWidth();
                        float scaleY = (float) (viewHeight) / (float) drawable.getIntrinsicHeight();
                        float scale = Math.max(scaleX, scaleY);
                        int width = (int) Math.ceil(drawable.getIntrinsicWidth() * scale * parallaxScale);
                        int height = (int) Math.ceil(drawable.getIntrinsicHeight() * scale * parallaxScale);
                        int viewWidth = getMeasuredWidth();
                        int parallaxInset = Math.round(viewWidth * (parallaxScale - 1f) / 2f);
                        int x = Utilities.clamp((int) translationX - parallaxInset, 0, viewWidth - width);
                        int y = backgroundTranslationY + (viewHeight - height) / 2 + actionBarHeight + (int) translationY;
                        canvas.save();
                        canvas.clipRect(0, actionBarHeight, width, getMeasuredHeight() - bottomClip);
                        drawable.setBounds(x, y, x + width, y + height);
                        drawable.draw(canvas);
                        if (a == 1) checkSnowflake(canvas);
                        canvas.restore();
                        if (a == 1) {
                            placeGift(motionBackgroundDrawable);
                        }
                    } else {
                        if (a == 1 && giftContainer != null) {
                            giftContainer.hide();
                        }
                        if (bottomClip != 0) {
                            canvas.save();
                            canvas.clipRect(0, 0, getMeasuredWidth(), getRootView().getMeasuredHeight() - bottomClip);
                        }
                        int bottom = (int) (getRootView().getMeasuredHeight() - backgroundTranslationY + translationY);
                        drawable.setBounds(0, backgroundTranslationY, getMeasuredWidth(), backgroundTranslationY + bottom);
                        drawable.draw(canvas);
                        if (bottomClip != 0) {
                            canvas.restore();
                        }
                    }
                } else if (drawable instanceof ColorDrawable) {
                    if (bottomClip != 0) {
                        canvas.save();
                        canvas.clipRect(0, 0, getMeasuredWidth(), getMeasuredHeight() - bottomClip);
                    }
                    drawable.setBounds(0, 0, getMeasuredWidth(), getRootView().getMeasuredHeight());
                    drawable.draw(canvas);
                    if (a == 1) checkSnowflake(canvas);
                    if (bottomClip != 0) {
                        canvas.restore();
                    }
                } else if (drawable instanceof GradientDrawable) {
                    if (bottomClip != 0) {
                        canvas.save();
                        canvas.clipRect(0, 0, getMeasuredWidth(), getRootView().getMeasuredHeight() - bottomClip);
                    }
                    drawable.setBounds(0, backgroundTranslationY, getMeasuredWidth(), backgroundTranslationY + getRootView().getMeasuredHeight());
                    drawable.draw(canvas);
                    if (a == 1) checkSnowflake(canvas);
                    if (bottomClip != 0) {
                        canvas.restore();
                    }
                } else if (drawable instanceof BitmapDrawable) {
                    BitmapDrawable bitmapDrawable = (BitmapDrawable) drawable;
                    if (bitmapDrawable.getTileModeX() == Shader.TileMode.REPEAT) {
                        canvas.save();
                        float scale = 2.0f / AndroidUtilities.density;
                        canvas.scale(scale, scale);
                        drawable.setBounds(0, 0, (int) Math.ceil(getMeasuredWidth() / scale), (int) Math.ceil(getRootView().getMeasuredHeight() / scale));
                        drawable.draw(canvas);
                        if (a == 1) checkSnowflake(canvas);
                        canvas.restore();
                    } else {
                        int actionBarHeight = (isActionBarVisible() ? ActionBar.getCurrentActionBarHeight() : 0) + (isStatusBarVisible() && occupyStatusBar ? AndroidUtilities.statusBarHeight : 0);
                        int viewHeight = useRootView() ? getRootView().getMeasuredHeight() - actionBarHeight : getHeight();
                        float scaleX = (float) getMeasuredWidth() / (float) drawable.getIntrinsicWidth();
                        float scaleY = (float) (viewHeight) / (float) drawable.getIntrinsicHeight();
                        float scale = Math.max(scaleX, scaleY);
                        int width = (int) Math.ceil(drawable.getIntrinsicWidth() * scale * parallaxScale);
                        int height = (int) Math.ceil(drawable.getIntrinsicHeight() * scale * parallaxScale);
                        int x = (getMeasuredWidth() - width) / 2 + (int) translationX;
                        int y = backgroundTranslationY + (viewHeight - height) / 2 + actionBarHeight + (int) translationY;
                        canvas.save();
                        canvas.clipRect(0, actionBarHeight, width, getMeasuredHeight() - bottomClip);
                        drawable.setBounds(x, y, x + width, y + height);
                        drawable.draw(canvas);
                        if (a == 1) checkSnowflake(canvas);
                        canvas.restore();
                    }
                } else {
                    if (bottomClip != 0) {
                        canvas.save();
                        canvas.clipRect(0, 0, getMeasuredWidth(), getRootView().getMeasuredHeight() - bottomClip);
                    }
                    if (drawable instanceof ChatBackgroundDrawable) {
                        ((ChatBackgroundDrawable) drawable).setParent(this);
                    }
                    float x = -getMeasuredWidth() * (parallaxScale - 1f) / 2f + translationX;
                    float y = -getRootView().getMeasuredHeight() * (parallaxScale - 1f) / 2f + translationY;
                    drawable.setBounds(
                            (int) x,
                            (int) (backgroundTranslationY + y),
                            (int) (getMeasuredWidth() * parallaxScale + x),
                            (int) (backgroundTranslationY + getRootView().getMeasuredHeight() * parallaxScale + y)
                    );

                    drawable.draw(canvas);
                    if (a == 1) checkSnowflake(canvas);
                    if (bottomClip != 0) {
                        canvas.restore();
                    }
                }
                if (a == 1 && giftContainer != null) {
                    if (!(drawable instanceof MotionBackgroundDrawable)) {
                        giftContainer.hide();
                    }
                    giftContainer.setAlpha(oldBackgroundDrawable != null && parentLayout != null ? themeAnimationValue : 1f);
                }
                if (a == 0 && oldBackgroundDrawable != null && themeAnimationValue >= 1.0f) {
                    if (attached && oldBackgroundDrawable instanceof ChatBackgroundDrawable) {
                        ((ChatBackgroundDrawable) oldBackgroundDrawable).onDetachedFromWindow(backgroundView);
                    }
                    if (attached && oldBackgroundDrawable instanceof MotionBackgroundDrawable) {
                        ((MotionBackgroundDrawable) oldBackgroundDrawable).onDetachedFromWindow();
                    }
                    oldBackgroundDrawable = null;
                    oldBackgroundMotion = false;
                    checkMotion();
                    backgroundView.invalidate();
                    AndroidUtilities.runOnUIThread(staticChangedListener);
                }
            }
            if (themeAnimationValue != 1f) {
                backgroundView.invalidate();
            }
        }

        @Override
        public void invalidate() {
            super.invalidate();
            onBackgroundViewInvalidate();
        }
    }

    protected void onBackgroundViewInvalidate() {

    }

    private final MotionBackgroundDrawable.GiftPlacement giftPlacement = new MotionBackgroundDrawable.GiftPlacement();

    private void placeGift(MotionBackgroundDrawable drawable) {
        if (giftContainer == null) {
            return;
        }
        if (!drawable.getGiftPlacement(giftPlacement)) {
            giftContainer.hide();
            return;
        }
        giftContainer.place(giftPlacement);
    }

    public boolean isBackgroundChild(View child) {
        return child != null && (child == backgroundView || child == giftContainer);
    }

    public int getIndexAboveBackground() {
        int index = 0;
        while (index < getChildCount() && isBackgroundChild(getChildAt(index))) {
            index++;
        }
        return index;
    }

    private final class GiftContainer extends FrameLayout {
        final GiftView gift;
        private float centerX, centerY;
        private boolean placed;

        GiftContainer(Context context) {
            super(context);
            setVisibility(INVISIBLE);
            gift = new GiftView(context);
            addView(gift, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            applyPosition();
        }

        void place(MotionBackgroundDrawable.GiftPlacement p) {
            final int w = Math.max(1, (int) Math.ceil(p.width));
            final int h = Math.max(1, (int) Math.ceil(p.height));
            final double angle = Math.toRadians(p.rotation);
            final float cos = (float) Math.abs(Math.cos(angle)), sin = (float) Math.abs(Math.sin(angle));
            final int cw = (int) Math.ceil(p.width * cos + p.height * sin) + 2;
            final int ch = (int) Math.ceil(p.width * sin + p.height * cos) + 2;
            resize(this, cw, ch);
            resize(gift, w, h);
            gift.setScaleX(p.width / w);
            gift.setScaleY((p.mirrored ? -1 : 1) * p.height / h);
            gift.setRotation(p.rotation);
            gift.setTranslationX((cw - w) / 2f);
            gift.setTranslationY((ch - h) / 2f);
            centerX = p.centerX;
            centerY = p.centerY;
            applyPosition();
            placed = true;
            updateVisibility();
        }

        void hide() {
            placed = false;
            updateVisibility();
        }

        void updateVisibility() {
            final int visibility = placed && backgroundView != null ? backgroundView.getVisibility() : INVISIBLE;
            setVisibility(visibility == VISIBLE ? VISIBLE : INVISIBLE);
        }

        private void applyPosition() {
            if (backgroundView == null) {
                return;
            }
            setTranslationX(backgroundView.getLeft() + centerX - (getLeft() + getWidth() / 2f));
            setTranslationY(backgroundView.getTop() + centerY - (getTop() + getHeight() / 2f));
        }
    }

    private static void resize(View view, int width, int height) {
        final ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp.width == width && lp.height == height && view.getWidth() == width && view.getHeight() == height) {
            return;
        }
        lp.width = width;
        lp.height = height;
        view.requestLayout();
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        view.layout(view.getLeft(), view.getTop(), view.getLeft() + width, view.getTop() + height);
    }

    private final class GiftView extends View {
        GiftView(Context context) {
            super(context);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (!(backgroundDrawable instanceof MotionBackgroundDrawable) || backgroundView == null) {
                return;
            }
            ((MotionBackgroundDrawable) backgroundDrawable).drawGift(canvas, getWidth(), getHeight());
        }
    }

    public void onUpdateBackgroundDrawable(Drawable drawable) {

    }

    public void setBackgroundImage(Drawable bitmap, boolean motion) {
        if (backgroundDrawable == bitmap) {
            return;
        }
        if (backgroundView == null) {
            addView(backgroundView = new BackgroundView(getContext()), 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            addView(giftContainer = new GiftContainer(getContext()), 1, new FrameLayout.LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
            giftView = giftContainer.gift;
            checkLayerType();
        }
        if (backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).setOnStaticChangedListener(null);
            ((MotionBackgroundDrawable) backgroundDrawable).setGiftView(null);
        }
        if (bitmap instanceof MotionBackgroundDrawable) {
            MotionBackgroundDrawable motionBackgroundDrawable = (MotionBackgroundDrawable) bitmap;
            motionBackgroundDrawable.setParentView(backgroundView);
            motionBackgroundDrawable.setOnStaticChangedListener(staticChangedListener);
            motionBackgroundDrawable.setGiftView(giftView);
        }
        if (attached && backgroundDrawable instanceof ChatBackgroundDrawable) {
            ((ChatBackgroundDrawable) backgroundDrawable).onDetachedFromWindow(backgroundView);
        }
        if (attached && backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).onDetachedFromWindow();
        }
        backgroundDrawable = bitmap;
        if (attached && backgroundDrawable instanceof ChatBackgroundDrawable) {
            ((ChatBackgroundDrawable) backgroundDrawable).onAttachedToWindow(backgroundView);
        }
        if (attached && backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).onAttachedToWindow();
        }
        onUpdateBackgroundDrawable(backgroundDrawable);
        checkMotion();
        backgroundView.invalidate();
        checkLayerType();
    }

    private void checkMotion() {
        boolean motion = oldBackgroundMotion || backgroundMotion;
        if (motion) {
            if (parallaxEffect == null) {
                parallaxEffect = new WallpaperParallaxEffect(getContext());
                parallaxEffect.setCallback((offsetX, offsetY, angle) -> {
                    translationX = offsetX;
                    translationY = offsetY;
                    bgAngle = angle;
                    if (backgroundView != null) {
                        backgroundView.invalidate();
                    }
                });
                if (getMeasuredWidth() != 0 && getMeasuredHeight() != 0) {
                    parallaxScale = parallaxEffect.getScale(getMeasuredWidth(), getMeasuredHeight());
                }
            }
            if (!paused) {
                parallaxEffect.setEnabled(true);
            }
        } else if (parallaxEffect != null) {
            parallaxEffect.setEnabled(false);
            parallaxEffect = null;
            parallaxScale = 1.0f;
            translationX = 0;
            translationY = 0;
        }
        AndroidUtilities.runOnUIThread(staticChangedListener);
    }

    private final Runnable staticChangedListener = this::checkLayerType;

    private void checkLayerType() {
        if (backgroundView == null) {
            return;
        }
        final boolean cache = backgroundDrawable instanceof MotionBackgroundDrawable
            && ((MotionBackgroundDrawable) backgroundDrawable).isStatic()
            && parallaxEffect == null
            && oldBackgroundDrawable == null
            && snowflakesEffect == null;
        final int type = cache ? LAYER_TYPE_HARDWARE : LAYER_TYPE_NONE;
        if (backgroundView.getLayerType() != type) {
            backgroundView.setLayerType(type, null);
        }
    }

    public Drawable getBackgroundImage() {
        return backgroundDrawable;
    }

    public void setDelegate(SizeNotifierFrameLayoutDelegate delegate) {
        this.delegate = delegate;
    }
    public void addDelegate(SizeNotifierFrameLayoutDelegate delegate) {
        this.delegates.add(delegate);
    }
    public void removeDelegate(SizeNotifierFrameLayoutDelegate delegate) {
        this.delegates.remove(delegate);
    }

    public void setOccupyStatusBar(boolean value) {
        occupyStatusBar = value;
    }

    public void onPause() {
        snowPaused = true;
        if (parallaxEffect != null) {
            parallaxEffect.setEnabled(false);
        }
        paused = true;
    }

    public void onResume() {
        snowPaused = false;
        if (backgroundView != null && (snowflakesEffect != null || app.nimarkogram.messenger.AppConfig.drawSnowInChat
                || Theme.canStartHolidayAnimation())) backgroundView.invalidate();
        if (parallaxEffect != null) {
            parallaxEffect.setEnabled(true);
        }
        paused = false;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        notifyHeightChanged();
    }

    public int measureKeyboardHeight() {
        View rootView = getRootView();
        getWindowVisibleDisplayFrame(rect);
        if (rect.bottom == 0 && rect.top == 0) {
            return 0;
        }
        int usableViewHeight = rootView.getHeight() - (rect.top != 0 ? AndroidUtilities.statusBarHeight : 0) - AndroidUtilities.getViewInset(rootView);
        return keyboardHeight = Math.max(0, usableViewHeight - (rect.bottom - rect.top));
    }

    public int getKeyboardHeight() {
        return keyboardHeight;
    }

    public void notifyHeightChanged() {
        if (parallaxEffect != null) {
            parallaxScale = parallaxEffect.getScale(getMeasuredWidth(), getMeasuredHeight());
        }
        if (delegate != null || !delegates.isEmpty()) {
            keyboardHeight = measureKeyboardHeight();
            final boolean isWidthGreater = AndroidUtilities.displaySize.x > AndroidUtilities.displaySize.y;
            post(() -> {
                if (delegate != null) {
                    delegate.onSizeChanged(keyboardHeight, isWidthGreater);
                }
                for (int i = 0; i < delegates.size(); ++i) {
                    delegates.get(i).onSizeChanged(keyboardHeight, isWidthGreater);
                }
            });
        }
    }

    public void setBottomClip(int value) {
        if (value != bottomClip) {
            bottomClip = value;
            if (backgroundView != null) {
                backgroundView.invalidate();
            }
        }
    }

    public void setBackgroundTranslation(int translation) {
        if (translation != backgroundTranslationY) {
            backgroundTranslationY = translation;
            if (backgroundView != null) {
                backgroundView.invalidate();
            }
        }
    }

    public int getBackgroundTranslationY() {
        if (backgroundDrawable instanceof MotionBackgroundDrawable) {
            return backgroundTranslationY;
        } else if (backgroundDrawable instanceof ChatBackgroundDrawable) {
            return backgroundTranslationY;
        }
        return 0;
    }

    public static GlassSourceBitmap.Placement servicePlacement(@NonNull MotionBackgroundDrawable drawable) {
        return new GlassSourceBitmap.Placement() {
            @Override
            public void getMatrix(int bitmapWidth, int bitmapHeight, float width, float height, @NonNull Matrix out) {
                if (drawable.hasPattern()) {
                    final float patternWidth = drawable.getIntrinsicWidth(), patternHeight = drawable.getIntrinsicHeight();
                    final float scale = Math.max(width / patternWidth, height / patternHeight);
                    final float top = (height - patternHeight * scale) / 2;
                    drawable.getGradientMatrix(bitmapWidth, bitmapHeight, 0, top, patternWidth * scale, top + patternHeight * scale, out);
                } else {
                    drawable.getGradientMatrix(bitmapWidth, bitmapHeight, 0, 0, width, height, out);
                }
            }

            @Override
            public long getGenerationId() {
                return drawable.getPatternGeneration();
            }
        };
    }

    public int getBackgroundSizeY() {
        int offset = 0;
        if (backgroundDrawable instanceof ChatBackgroundDrawable) {
            offset = backgroundTranslationY;
        }
        return getMeasuredHeight() - offset;
    }

    public int getHeightWithKeyboard() {
        return keyboardHeight + getMeasuredHeight();
    }

    public void setEmojiKeyboardHeight(int height) {
        if (emojiHeight != height) {
            emojiHeight = height;
            if (backgroundView != null) {
                backgroundView.invalidate();
            }
        }
    }

    public void setEmojiOffset(boolean animInProgress, float offset) {
        if (emojiOffset != offset || animationInProgress != animInProgress) {
            emojiOffset = offset;
            animationInProgress = animInProgress;
            if (backgroundView != null) {
                backgroundView.invalidate();
            }
        }
    }

    public void setSnowTransition(boolean active, float visibleFraction) {
        float alpha = active ? Math.min(1f, Math.max(0f, visibleFraction)) : -1f;
        if (transitionSnowAlpha == alpha) return;
        transitionSnowAlpha = alpha;
        if (backgroundView != null && (snowflakesEffect != null || app.nimarkogram.messenger.AppConfig.drawSnowInChat
                || Theme.canStartHolidayAnimation())) backgroundView.invalidate();
    }

    private void checkSnowflake(Canvas canvas) {
        float alpha = transitionSnowAlpha >= 0f ? transitionSnowAlpha : (snowPaused ? 0f : 1f);
        if (alpha <= 0f || backgroundView == null) return;
        boolean userForced = app.nimarkogram.messenger.AppConfig.drawSnowInChat;
        boolean wantSnow = userForced
                || (Theme.canStartHolidayAnimation() && LiteMode.isEnabled(LiteMode.FLAG_CHAT_BACKGROUND));
        if (wantSnow != (snowflakesEffect != null)) {
            snowflakesEffect = wantSnow ? new SnowflakesEffect(1) : null;
            if (wantSnow) snowflakesEffect.setForcedColor(0xFFFFFFFF);
            backgroundView.post(staticChangedListener);
        }
        if (snowflakesEffect != null) {
            snowflakesEffect.bypassLiteMode = userForced;
            snowflakesEffect.onDraw(backgroundView, canvas, alpha);
        }
    }

    protected boolean useRootView() {
        return true;
    }

    protected boolean isActionBarVisible() {
        return true;
    }

    protected boolean isStatusBarVisible() {
        return true;
    }

    protected AdjustPanLayoutHelper createAdjustPanLayoutHelper() {
        return null;
    }

    public void setSkipBackgroundDrawing(boolean skipBackgroundDrawing) {
        if (this.skipBackgroundDrawing != skipBackgroundDrawing) {
            this.skipBackgroundDrawing = skipBackgroundDrawing;
            if (backgroundView != null) {
                backgroundView.invalidate();
            }
        }
    }

    protected Drawable getNewDrawable() {
        return Theme.getCachedWallpaperNonBlocking();
    }

    protected boolean getNewDrawableMotion() {
        return Theme.isWallpaperMotion();
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return who == getBackgroundImage() || super.verifyDrawable(who);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).setOnStaticChangedListener(staticChangedListener);
            checkLayerType();
        }
        if (backgroundDrawable instanceof ChatBackgroundDrawable) {
            ((ChatBackgroundDrawable) backgroundDrawable).onAttachedToWindow(backgroundView);
        }
        if (backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).onAttachedToWindow();
        }
        if (oldBackgroundDrawable instanceof ChatBackgroundDrawable) {
            ((ChatBackgroundDrawable) oldBackgroundDrawable).onAttachedToWindow(backgroundView);
        }
        if (oldBackgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) oldBackgroundDrawable).onAttachedToWindow();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        transitionSnowAlpha = -1f;
        if (backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).setOnStaticChangedListener(null);
        }
        if (backgroundDrawable instanceof ChatBackgroundDrawable) {
            ((ChatBackgroundDrawable) backgroundDrawable).onDetachedFromWindow(backgroundView);
        }
        if (oldBackgroundDrawable instanceof ChatBackgroundDrawable) {
            ((ChatBackgroundDrawable) oldBackgroundDrawable).onDetachedFromWindow(backgroundView);
        }
        if (backgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) backgroundDrawable).onDetachedFromWindow();
        }
        if (oldBackgroundDrawable instanceof MotionBackgroundDrawable) {
            ((MotionBackgroundDrawable) oldBackgroundDrawable).onDetachedFromWindow();
        }
    }

    @Override
    public void updateColors() {

    }
}
