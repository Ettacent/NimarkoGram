/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;
import android.text.Layout;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import android.view.animation.LinearInterpolator;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RawRes;
import androidx.annotation.StringRes;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.nimarkogram.messenger.icons.IconResources;
import app.nimarkogram.messenger.utils.ProfileAppearanceMotion;
@SuppressLint("ViewConstructor")
public class ProfileActionsView extends View {

    private final List<Action> actions = new ArrayList<>();
    private final Paint paint = new Paint();
    private final Paint neutralPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shaderPaint = new Paint();
    private float parentExpanded;

    public boolean isAnimatingCallAction = false;
    public boolean isOpeningLayout = true;
    private boolean snapPositionsPending;
    private boolean snapGeometryPending;
    public float clipHeight = -1;
    @Nullable
    private BlurredBackgroundDrawableViewFactory glassFactory;
    private final ArrayList<BlurredBackgroundDrawable> glass = new ArrayList<>();
    private int glassUsed;

    private int activeCount = 0;
    private final int targetHeight;
    private float currentHeight = 0;

    private OnActionClickListener onActionClickListener = null;

    private final Set<Integer> allAvailableActions = new HashSet<>();

    public int mode = MODE_MY_PROFILE;
    public static final int MODE_USER = 0;
    public static final int MODE_CHANNEL = 1;
    public static final int MODE_BOT = 2;
    public static final int MODE_GROUP = 3;
    public static final int MODE_FORUM = 4;
    public static final int MODE_TOPIC = 5;
    public static final int MODE_MY_PROFILE = 6;

    public static final int KEY_MESSAGE = 0;
    public static final int KEY_NOTIFICATION = 1;
    public static final int KEY_DISCUSS = 2;
    public static final int KEY_GIFT = 3;
    public static final int KEY_SHARE = 4;
    public static final int KEY_CALL = 5;
    public static final int KEY_VIDEO = 6;
    public static final int KEY_JOIN = 7;
    public static final int KEY_REPORT = 8;
    public static final int KEY_LEAVE = 9;
    public static final int KEY_VOICE_CHAT = 10;
    public static final int KEY_STREAM = 11;
    public static final int KEY_STORY = 12;
    public static final int KEY_STOP = 13;
    public static final int KEY_SET_PHOTO = 14;
    public static final int KEY_EDIT_USERNAME = 15;
    public static final int KEY_EDIT_INFO = 16;
    public static final int KEY_SETTINGS = 17;

    private boolean isApplying;
    private boolean isNotificationsEnabled;

    private Action callAction = null;
    private Action firstAction, lastAction;
    final float xpadding;
    final float ypadding;
    final float top;
    final float textPadding;

    private int color = 0;
    private boolean hasColorById;
    private RadialGradient radialGradient;
    private final Matrix matrix = new Matrix();
    private float bannerProgress;

    public boolean myProfile;

    public ProfileActionsView(Context context, int targetHeight) {
        super(context);

        paint.setColor(Color.BLACK);
        paint.setAlpha(40);
        neutralPaint.setColor(Color.BLACK);
        neutralPaint.setAlpha(40);

        xpadding = dpf2(14);
        ypadding = dpf2(12);
        top = dpf2(8);
        textPadding = dpf2(4);

        this.targetHeight = (int) (targetHeight - ypadding - top);

        setBackgroundColor(0);

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setGlassFactory(@Nullable BlurredBackgroundDrawableViewFactory factory) {
        glassFactory = factory;
        glass.clear();
        glassUsed = 0;
            invalidate();
        }
    private void drawGlass(Canvas canvas, RectF rect, float radius, float alpha) {
        if (glassUsed == glass.size()) {
            glass.add(glassFactory.create(this, ProfileButtonsGlass.NO_COLORS).setRadius(radius));
        }
        final BlurredBackgroundDrawable drawable = glass.get(glassUsed++);
        drawable.setBounds((int) rect.left, (int) rect.top, (int) Math.ceil(rect.right), (int) Math.ceil(rect.bottom));
        drawable.setAlpha((int) (0xFF * alpha));
        drawable.draw(canvas);
    }

    private void hideUnusedGlass() {
        for (int i = glassUsed; i < glass.size(); i++) {
            final BlurredBackgroundDrawable drawable = glass.get(i);
            if (!drawable.getBounds().isEmpty()) {
                drawable.setBounds(0, 0, 0, 0);
            }
        }
    }

    public void setOnActionClickListener(OnActionClickListener onActionClickListener) {
        if (this.onActionClickListener != onActionClickListener) cancelPendingActions();
        this.onActionClickListener = onActionClickListener;
    }

    public void setParentExpanded(float expanded) {
        if (parentExpanded != expanded) {
            parentExpanded = expanded;
            checkPaints();
            invalidate();
        }
    }

    public void setActionsColor(int color, boolean hasColorById) {
        if (radialGradient == null || this.color != color || this.hasColorById != hasColorById) {
            this.color = color;
            this.hasColorById = hasColorById;
            createColorShader();
            checkPaints();
        }
    }

    public void setBannerProgress(float progress) {
        progress = Utilities.clamp01(progress);
        if (Math.abs(bannerProgress - progress) > 0.0001f) {
            bannerProgress = progress;
            invalidate();
        }
    }

    private boolean isButtonColorLight() {
        return AndroidUtilities.computePerceivedBrightness(color) > 0.72f;
    }

    private void checkPaints() {

    }

    private void createColorShader() {
        if (color == 0) return;
        if (!hasColorById) {
            paint.setColor(color);
            return;
        }
        int w = getMeasuredWidth();
        if (w <= 0) return;

        float betweenPadding = xpadding / 2f;
        float width = (w - betweenPadding * Math.max(0, activeCount - 1) - xpadding * 2f) / Math.max(1, activeCount);

        this.radialGradient = new RadialGradient(
                width / 2f,
                targetHeight / 2f,
                hasColorById ? width * 0.65f : 1f,
                Theme.multAlpha(color, 0.8f),
                color,
                Shader.TileMode.CLAMP
        );
        shaderPaint.setShader(radialGradient);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(
                MeasureSpec.getSize(widthMeasureSpec),
                MeasureSpec.makeMeasureSpec((int) (targetHeight + top + ypadding), MeasureSpec.EXACTLY)
        );
    }

    public void updatePosition(float y, float newHeight) {
        currentHeight = newHeight;
        setTranslationY(y);
        if (hit != null && !isActionVisible(hit)) cancelPress();
        invalidate();
    }

    private float drawnContentTop = Float.NaN;

    public float getDrawnContentTop() {
        return getVisibility() == VISIBLE && Math.round(255 * getAlpha()) > 0
                && (clipHeight < 0 || clipHeight - getY() > drawnContentTop) ? drawnContentTop : Float.NaN;
    }

    private void recordDrawnContentTop(float value) {
        drawnContentTop = Float.isNaN(drawnContentTop) ? value : Math.min(drawnContentTop, value);
    }

    private float contentFraction() {
        return Utilities.clamp01((currentHeight - ypadding - top) / targetHeight);
    }

    private float contentAlpha() {
        float t = Utilities.clamp01((contentFraction() - 0.2f) / 0.8f);
        return t * t * (3f - 2f * t);
    }

    private float visibleBottom(Action action) {
        float bottom = Math.min(action.rect.bottom, currentHeight - ypadding);
        return clipHeight < 0f ? bottom : Math.min(bottom, clipHeight - getY());
    }

    private boolean isActionVisible(Action action) {
        return action != null && !action.isDeleting && !action.isDeleted && !action.rect.isEmpty()
                && getVisibility() == VISIBLE && isEnabled() && visibleBottom(action) > action.rect.top
                && getAlpha() * contentAlpha() * action.appearanceAlpha.get() * 255f >= 1f;
    }

    public void snapPositionsOnNextDraw() {
        snapPositionsPending = true;
        invalidate();
    }

    public void snapGeometryOnNextDraw() {
        snapGeometryPending = true;
        invalidate();
    }

    private boolean settleActionAppearance() {
        return isOpeningLayout || snapPositionsPending || !ProfileAppearanceMotion.isEnabled();
    }
    private float getItemWidth() {
        int w = getMeasuredWidth();
        float betweenPadding = xpadding / 2f;
        return (w - betweenPadding * (activeCount - 1) - xpadding * 2f) / activeCount;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        drawnContentTop = Float.NaN;
        glassUsed = 0;
        if (clipHeight >= 0f) {
            final float bottom = clipHeight - getY();
            if (bottom <= 0) {
                hideUnusedGlass();
                return;
            }
            canvas.clipRect(0f, 0f, getMeasuredWidth(), bottom);
        }

        float height = Math.max(0f, currentHeight - ypadding - top);

        if (height <= 0f) {
            hideUnusedGlass();
            return;
        }

        final float betweenPadding = xpadding / 2f;
        final float width = getItemWidth();
        float left = xpadding;
        float r = getRoundRadius();

        final float bannerT = Utilities.clamp01(bannerProgress);
        final float profileT = 1f - bannerT;
        final boolean useRadial = radialGradient != null;


        Action newFirstAction = null, newLastAction = null;
        int c = actions.size();
        for (int i = 0; i < c; i++) {
            Action action = actions.get(i);
            if (settleActionAppearance() && action.isDeleting) {
                action.positionFraction.set(1f, true);
                action.appearanceAlpha.set(0f, true);
                action.isDeleted = true;
            }
            if (action.isDeleted) continue;

            if (!action.isDeleting) {
                action.rect.set(left, top, left + width, top + height);
                left += width + betweenPadding;

                if (newFirstAction == null) {
                    newFirstAction = action;
                }
                newLastAction = action;
            }

            action.updatePosition();
        }
        firstAction = newFirstAction;
        lastAction = newLastAction;

        final float fraction = contentFraction();
        final float opacity = contentAlpha();
        if (opacity <= 0f) {
            hideUnusedGlass();
            return;
        }

        for (int i = 0; i < c; i++) {
            Action action = actions.get(i);
            if (!action.isDeleted) {
                AndroidUtilities.rectTmp.set(action.rect);
                AndroidUtilities.rectTmp.inset(
                    action.rect.width() / 2.0f * (1.0f - action.getScale()),
                    action.rect.height() / 2.0f * (1.0f - action.getScale())
                );
                if (glassFactory != null) {
                    final float glassAlpha = action.getAlpha() * opacity;
                    drawGlass(canvas, AndroidUtilities.rectTmp, r, glassAlpha);
                    if (glassAlpha > 0f) recordDrawnContentTop(AndroidUtilities.rectTmp.top);
                }
                int wasAlpha = paint.getAlpha();
                int newAlpha = (int) (action.getAlpha() * opacity * wasAlpha);
                paint.setAlpha((int) (newAlpha * (useRadial ? 0.1f : 1f) * profileT));

                if (SharedConfig.shadowsInSections && isButtonColorLight() && parentExpanded < 0.5f) {
                    paint.setShadowLayer(dpf2(1.5f), 0, 0, Theme.multAlpha(
                            Color.BLACK & 0x20FFFFFF,
                            newAlpha / 255f * (useRadial ? 0.1f : 1f) * profileT));
                } else {
                    paint.setShadowLayer(0, 0, 0, 0);
                }

                if (glassFactory == null && paint.getAlpha() > 0) {
                    recordDrawnContentTop(AndroidUtilities.rectTmp.top);
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, r, r, paint);
                }
                if (glassFactory == null && useRadial) {
                    int wasAlpha2 = shaderPaint.getAlpha();
                    shaderPaint.setAlpha((int) (action.getAlpha() * opacity * wasAlpha2 * profileT));
                    matrix.setTranslate(AndroidUtilities.rectTmp.left, AndroidUtilities.rectTmp.top);
                    radialGradient.setLocalMatrix(matrix);
                    if (shaderPaint.getAlpha() > 0) {
                        recordDrawnContentTop(AndroidUtilities.rectTmp.top);
                        canvas.drawRoundRect(AndroidUtilities.rectTmp, r, r, shaderPaint);
                    }
                    shaderPaint.setAlpha(wasAlpha2);
                }
                if (glassFactory == null && bannerT > 0f) {
                    neutralPaint.setAlpha((int) (action.getAlpha() * opacity * 40f * bannerT));
                    if (neutralPaint.getAlpha() > 0) recordDrawnContentTop(AndroidUtilities.rectTmp.top);
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, r, r, neutralPaint);
                }
                paint.setAlpha(wasAlpha);
            }
        }
        hideUnusedGlass();

        for (int i = 0; i < c; i++) {
            drawAction(canvas, actions.get(i), fraction, opacity);
        }
        snapPositionsPending = false;
        snapGeometryPending = false;
    }

    public void stopLoading(int key) {
        stopLoading(find(key));
    }

    private void stopLoading(Action a) {
        if (a != null && a.isLoading) {
            a.isLoading = false;
            invalidate();
        }
    }

    private void updateBounds(Action action) {
        final float cx = action.rect.centerX();
        final float cy = action.rect.centerY();

        final int drawableSize = dp(24);
        final float drawableR = drawableSize * 0.5f;

        float textWidth;
        if (action.isDeleting && !action.from.isEmpty()) {
            textWidth = action.from.width();
        } else if (!action.to.isEmpty()) {
            textWidth = action.to.width();
        } else {
            textWidth = action.rect.width();
        }
        action.text.setMaxWidth(Math.max(0, textWidth - dp(2)));
        action.textScale = action.text.getLineCount() >= 3 ? 0.75f : action.text.getLineCount() >= 2 ? 0.85f : 1.0f;
        final float drawableTop = Math.max(0, (targetHeight - action.text.getHeight() * action.textScale) / 3f + dpf2(1.33f));
        action.setBounds(
            (int) (cx - drawableR),
            (int) (drawableTop),
            (int) (cx + drawableR),
            (int) (drawableTop + drawableSize)
        );
    }

    private int lastColorFilterColor;
    private ColorFilter lastColorFilter;

    private void drawAction(Canvas canvas, Action action, float fraction, float alpha) {
        if (action == null || action.isDeleted) {
            return;
        }

        action.refreshPackIcons();
        final boolean isButtonColorLight = isButtonColorLight();
        float useFilledWhiteIcon = !isButtonColorLight ? 1 : MathUtils.clamp((parentExpanded - 0.75f) / 0.25f, 0, 1);
        useFilledWhiteIcon = AndroidUtilities.lerp(useFilledWhiteIcon, 1f, Utilities.clamp01(bannerProgress));

        final int textColor = ColorUtils.blendARGB(Color.BLACK, Color.WHITE, useFilledWhiteIcon);
        if (lastColorFilter == null || lastColorFilterColor != textColor) {
            lastColorFilterColor = textColor;
            lastColorFilter = new PorterDuffColorFilter(textColor, PorterDuff.Mode.SRC_IN);
        }

        canvas.save();
        alpha *= action.getAlpha();
        final float cx = action.rect.centerX();
        final float cy = action.rect.centerY();
        fraction *= action.getScale();
        canvas.clipRect(action.rect);
        canvas.scale(fraction, fraction, cx, cy);
        canvas.translate(0, Math.min(0f, action.rect.height() - targetHeight) * 0.5f);

        updateBounds(action);

        final float textY = action.bounds.bottom + action.bounds.top - action.text.getHeight() * action.textScale / 2.0f - dp(4.66f);
        canvas.save();
        canvas.scale(action.textScale, action.textScale, cx, textY + action.text.getHeight() * action.textScale / 2.0f);
        action.text.draw(canvas, cx - action.text.getWidth() / 2f, textY, textColor, alpha);
        canvas.restore();

        if (action.iconTranslationY != 0) {
            canvas.translate(0, action.iconTranslationY);
        }

        if (action.iconScale != 1f) {
            canvas.scale(action.iconScale, action.iconScale, action.bounds.centerX(), action.bounds.centerY());
        }
        if (!isAnimatingCallAction || action.key != KEY_CALL) {
            final float outlineAlpha = (1f - useFilledWhiteIcon) * alpha;
            final float filledAlpha = useFilledWhiteIcon * alpha;
            if (action.packAnimationRes != 0) {
                action.drawPackAnimation(canvas, outlineAlpha, filledAlpha);
            } else if (action.drawableAnimated != null) {
                if (action.key == KEY_NOTIFICATION) {
                    drawActionDrawable(canvas, action.drawableOutline, outlineAlpha);
                    drawActionDrawable(canvas, action.drawableAnimated, filledAlpha);
                } else {
                    drawActionDrawable(canvas, action.drawableAnimated, alpha);
                }
            } else {
                drawActionDrawable(canvas, action.drawableOutline, outlineAlpha);
                drawActionDrawable(canvas, action.drawableFilled, filledAlpha);
            }
        }

        canvas.restore();
        drawLoading(canvas, action, alpha);
    }

    private void drawActionDrawable(Canvas canvas, Drawable drawable, float alpha) {
        if (drawable == null) {
            return;
        }

        final int a = (int) (alpha * 255);

        drawable.setColorFilter(lastColorFilter);
        drawable.setAlpha(a);
        drawable.draw(canvas);
    }

    private void drawLoading(Canvas canvas, Action action, float alpha) {
        if (action.stopDelay > 0 && System.currentTimeMillis() > action.stopDelay + action.startTime) {
            action.isLoading = false;
        }

        if (action.isLoading) {
            if (action.loadingDrawable == null) {
                action.loadingDrawable = new LoadingDrawable();
                action.loadingDrawable.setCallback(this);
                action.loadingDrawable.setColors(
                        Theme.multAlpha(Color.WHITE, .1f),
                        Theme.multAlpha(Color.WHITE, .3f),
                        Theme.multAlpha(Color.WHITE, .35f),
                        Theme.multAlpha(Color.WHITE, .8f)
                );
                action.loadingDrawable.setAppearByGradient(true);
                action.loadingDrawable.strokePaint.setStrokeWidth(dpf2(1.25f));
            } else if (action.loadingDrawable.isDisappeared() || action.loadingDrawable.isDisappearing()) {
                action.loadingDrawable.reset();
                action.loadingDrawable.resetDisappear();
            }
        } else if (action.loadingDrawable != null && !action.loadingDrawable.isDisappearing() && !action.loadingDrawable.isDisappeared()) {
            action.loadingDrawable.disappear();
        }

        if (action.loadingDrawable != null) {
            action.loadingDrawable.setBounds(action.rect);
            action.loadingDrawable.setRadii(getRoundRadius());
            action.loadingDrawable.setAlpha((int) (0xFF * alpha));
            action.loadingDrawable.draw(canvas);
        }
    }

    public float getRoundRadius() {
        return dp(16);
    }

    private Action hit = null;
    private Action delayedAction;
    private final Runnable dispatchDelayedAction = () -> {
        Action action = delayedAction;
        delayedAction = null;
        if (action == null) return;
        if (isAttachedToWindow() && isShown() && find(action.key) == action && onActionClickListener != null) {
            onActionClickListener.onClick(action.key, action.rect.left, action.rect.top);
        } else {
            stopLoading(action);
        }
    };

    private void cancelPress() {
        if (hit == null) return;
        hit.bounce.setPressed(false);
        hit = null;
    }

    public void cancelPendingActions() {
        cancelPress();
        cancelDelayedAction();
    }

    private void cancelDelayedAction() {
        if (delayedAction != null) {
            removeCallbacks(dispatchDelayedAction);
            stopLoading(delayedAction);
            delayedAction = null;
        }
    }

    private float downX, downY;
    private long downTime;

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (contentAlpha() * 255f < 1f) {
            cancelPress();
            return false;
        }

        float x = event.getX();
        float y = event.getY();
        int eventAction = event.getAction();

        if (eventAction == MotionEvent.ACTION_DOWN) {
            cancelPress();
            int c = actions.size();
            for (int i = 0; i < c; i++) {
                Action a = actions.get(i);
                if (a != delayedAction && isActionVisible(a) && y < visibleBottom(a) && a.rect.contains(x, y)) {
                    hit = a;
                    downX = x;
                    downY = y;
                    downTime = System.currentTimeMillis();
                    hit.bounce.setPressed(true);
                    break;
                }
            }
        } else if (eventAction == MotionEvent.ACTION_MOVE) {
            if (hit != null) {
                if (Math.abs(x - downX) > 20 || Math.abs(y - downY) > 20) {
                    hit.bounce.setPressed(false);
                    hit = null;
                }
            }
        } else if (eventAction == MotionEvent.ACTION_UP || eventAction == MotionEvent.ACTION_CANCEL) {
            if (hit != null) {
                hit.bounce.setPressed(false);
                if (eventAction == MotionEvent.ACTION_UP && isActionVisible(hit)
                        && y < visibleBottom(hit) && hit.rect.contains(x, y)) {
                    if (System.currentTimeMillis() - downTime > 250) {
                        try {
                            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
                        } catch (Exception ignore) {
                        }
                    }
                    if (hit.supportsLoading && !hit.isLoading) {
                        hit.isLoading = true;
                        invalidate();
                    }
                    if (hit.supportsAnimate != 0) {
                        hit.updateDrawable(true, hit.supportsAnimate);
                    }
                    hit.startTime = System.currentTimeMillis();
                    final Action finalHit = hit;
                    if (onActionClickListener != null) {
                        if (finalHit.callDelay == 0) {
                            onActionClickListener.onClick(hit.key, hit.rect.left, hit.rect.top);
                        } else {
                            delayedAction = finalHit;
                            if (!postDelayed(dispatchDelayedAction, finalHit.callDelay)) cancelPendingActions();
                        }
                    }
                }
                hit = null;
                return true;
            }
        }
        return hit != null;
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return super.verifyDrawable(who) || who instanceof LoadingDrawable;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPendingActions();
        for (Action action : actions) {
            action.finishPackAnimation();
        }
        super.onDetachedFromWindow();
    }

    private boolean canAnimatePackIcons() {
        return isAttachedToWindow() && SharedConfig.animationsEnabled()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }
    public void beginApplyingActions() {
        isApplying = true;
    }

    public void commitActions() {
        if (isApplying) {
            isApplying = false;
            applyVisibleActions();
        }
    }

    public void set(int key, boolean enabled) {
        boolean changed;
        if (enabled) {
            changed = allAvailableActions.add(key);
        } else {
            changed = allAvailableActions.remove(key);
        }
        if (changed) {
            applyVisibleActions();
        }
    }

    public void setNotifications(boolean enabled) {
        final boolean animated = isNotificationsEnabled != enabled;
        isNotificationsEnabled = enabled;
        Action notificationAction = find(KEY_NOTIFICATION);
        if (notificationAction != null) {
            updateNotification(notificationAction, animated);
            invalidate();
        } else {
            allAvailableActions.add(KEY_NOTIFICATION);
            applyVisibleActions();
        }
    }

    public void addCameraAction() {
        Action action = new Action(ActionButton.SET_PHOTO);
        action.key = KEY_SET_PHOTO;
        actions.add(action);
    }

    public void addEditInfo() {
        final Action action = new Action(ActionButton.EDIT_INFO);
        action.key = KEY_EDIT_INFO;
        actions.add(action);
    }

    public void addSettings() {
        final Action action = new Action(ActionButton.SETTINGS);
        action.key = KEY_SETTINGS;
        actions.add(action);
    }

    public void startAnimatedActions() {
        if (mode == MODE_MY_PROFILE) {
            int c = actions.size();
            for (int i = 0; i < c; i++) {
                Action a = actions.get(i);
                if (a.drawableAnimated != null) {
                    if (a.key == KEY_EDIT_USERNAME) {
                        a.drawableAnimated.setCurrentFrame(14);
                    } else {
                        a.drawableAnimated.setCurrentFrame(0);
                    }
                    a.drawableAnimated.start();
                }
            }
        }
    }

    public boolean supportsEditInfo() {
        return mode == MODE_MY_PROFILE;
    }

    public void startCameraAnimation() {
        Action camera = find(KEY_SET_PHOTO);
        if (camera != null && camera.drawableAnimated != null) {
            camera.drawableAnimated.start();
        }
    }

    public boolean canHaveJoinAction() {
        return mode == MODE_CHANNEL || mode == MODE_GROUP;
    }

    private void updateNotification(Action notificationAction, boolean animated) {
        if (animated) {
            if (isNotificationsEnabled) {
                notificationAction.setText(getString(ActionButton.NOTIFICATION_MUTE.title));
                notificationAction.updateDrawable(
                    R.raw.profile_unmuting,
                    ActionButton.NOTIFICATION_MUTE.filledIcon,
                    ActionButton.NOTIFICATION_MUTE.outlineIcon
                );
            } else {
                notificationAction.setText(getString(ActionButton.NOTIFICATION_UNMUTE.title));
                notificationAction.updateDrawable(
                    R.raw.profile_muting,
                    ActionButton.NOTIFICATION_UNMUTE.filledIcon,
                    ActionButton.NOTIFICATION_UNMUTE.outlineIcon
                );
            }
        } else {
            notificationAction.update(isNotificationsEnabled ? ActionButton.NOTIFICATION_MUTE : ActionButton.NOTIFICATION_UNMUTE);
        }
    }

    private void applyVisibleActions() {
        if (isApplying) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(this::applyVisibleActions);
            return;
        }
        if (mode == MODE_MY_PROFILE) {
            activeCount = actions.size();
            invalidate();
            return;
        }

        List<Action> out = new ArrayList<>();
        boolean join = hasJoin();

        switch (mode) {
            case MODE_USER:
                insertIfAvailable(out, KEY_MESSAGE);
                insertIfAvailable(out, KEY_NOTIFICATION);
                insertIfAvailable(out, KEY_CALL);
                insertIfAvailable(out, KEY_VIDEO);
                insertIfNotAvailable(out, KEY_GIFT, KEY_VIDEO);
                break;
            case MODE_TOPIC:
                insertIfAvailable(out, KEY_MESSAGE);
                insertIfAvailable(out, KEY_NOTIFICATION);
                break;
            case MODE_CHANNEL:
                if (join) {
                    insertIfAvailable(out, KEY_JOIN);
                } else {
                    insertIfAvailable(out, KEY_VOICE_CHAT);
                    insertIfNotAvailable(out, KEY_STREAM, KEY_VOICE_CHAT);
                }
                insertIfAvailable(out, KEY_NOTIFICATION);
                if (!join) {
                    insertIfAvailable(out, KEY_DISCUSS);
                    insertIfNotAvailable2(out, KEY_GIFT, KEY_DISCUSS, KEY_STORY);
                }
                insertIfNotAvailable(out, KEY_SHARE, KEY_STORY);
                if (join) {
                    out.add(getOrCreate(KEY_REPORT));
                } else {
                    insertIfAvailable(out, KEY_STORY);
                    insertIfNotAvailable(out, KEY_LEAVE, KEY_STORY);
                }
                break;
            case MODE_GROUP:
            case MODE_FORUM:
                if (join) {
                    insertIfAvailable(out, KEY_JOIN);
                } else {
                    insertIfAvailable(out, KEY_MESSAGE);
                }
                insertIfAvailable(out, KEY_NOTIFICATION);
                if (join) {
                    out.add(getOrCreate(KEY_REPORT));
                } else {
                    insertIfAvailable(out, KEY_VOICE_CHAT);
                    insertIfNotAvailable(out, KEY_STREAM, KEY_VOICE_CHAT);
                    insertIfAvailable(out, KEY_STORY);
                    insertIfAvailable(out, KEY_LEAVE);
                }
                break;
            case MODE_BOT:
                insertIfAvailable(out, KEY_MESSAGE);
                insertIfAvailable(out, KEY_NOTIFICATION);
                insertIfAvailable(out, KEY_SHARE);
                out.add(getOrCreate(KEY_STOP));
                break;
        }

        int oldCount = activeCount;
        activeCount = out.size();

        if (oldCount != activeCount && radialGradient != null) {
            createColorShader();
        }

        int c = actions.size();
        for (int i = 0; i < c; i++) {
            Action a = actions.get(i);
            if (a.isDeleting && !a.isDeleted) {
                out.add(a);
            } else if (find(out, a.key) == null) {
                a.delete();
                out.add(a);
            }
        }

        actions.clear();
        actions.addAll(out);
        invalidate();
    }

    private void insertIfAvailable(List<Action> list, int key) {
        if (allAvailableActions.contains(key)) {
            list.add(getOrCreate(key));
        }
    }

    private void insertIfNotAvailable(List<Action> list, int key, int notAvailable) {
        if (allAvailableActions.contains(key) &&
                !allAvailableActions.contains(notAvailable)) {
            list.add(getOrCreate(key));
        }
    }

    private void insertIfNotAvailable2(List<Action> list, int key, int notAvailable1, int notAvailable2) {
        if (allAvailableActions.contains(key) &&
                !allAvailableActions.contains(notAvailable1) &&
                !allAvailableActions.contains(notAvailable2)) {
            list.add(getOrCreate(key));
        }
    }

    private boolean hasJoin() {
        return allAvailableActions.contains(KEY_JOIN) &&
                !allAvailableActions.contains(KEY_LEAVE);
    }

    private Action getOrCreate(int key) {
        Action newAction = find(key);
        if (newAction != null) {
            if (key == KEY_NOTIFICATION) {
                updateNotification(newAction, false);
            }
            return newAction;
        }

        switch (key) {
            case KEY_MESSAGE:
                newAction = new Action(ActionButton.MESSAGE);
                break;
            case KEY_DISCUSS:
                newAction = new Action(ActionButton.DISCUSS);
                break;
            case KEY_GIFT:
                newAction = new Action(ActionButton.GIFT);
                newAction.supportsLoading = true;
                newAction.stopDelay = 200;
                break;
            case KEY_SHARE:
                newAction = new Action(ActionButton.SHARE);
                break;
            case KEY_CALL:
                newAction = new Action(ActionButton.CALL);
                callAction = newAction;
                newAction.supportsLoading = true;
                newAction.stopDelay = 500;
                break;
            case KEY_VIDEO:
                newAction = new Action(ActionButton.VIDEO);
                newAction.supportsLoading = true;
                newAction.stopDelay = 500;
                break;
            case KEY_JOIN:
                newAction = new Action(ActionButton.JOIN);
                newAction.supportsLoading = true;
                newAction.callDelay = 300;
                break;
            case KEY_REPORT:
                newAction = new Action(ActionButton.REPORT);
                newAction.supportsLoading = true;
                newAction.stopDelay = 500;
                break;
            case KEY_LEAVE:
                newAction = new Action(ActionButton.LEAVE);
                newAction.supportsLoading = true;
                newAction.supportsAnimate = R.raw.profile_leave;
                newAction.stopDelay = 300;
                break;
            case KEY_VOICE_CHAT:
                newAction = new Action(ActionButton.VOICE_CHAT);
                newAction.supportsLoading = true;
                newAction.supportsAnimate = R.raw.profile_voicechat;
                newAction.stopDelay = 500;
                break;
            case KEY_STREAM:
                newAction = new Action(ActionButton.STREAM);
                newAction.supportsLoading = true;
                newAction.supportsAnimate = R.raw.profile_voicechat;
                newAction.stopDelay = 500;
                break;
            case KEY_STORY:
                newAction = new Action(ActionButton.STORY);
                break;
            case KEY_STOP:
                newAction = new Action(ActionButton.STOP);
                newAction.supportsLoading = true;
                newAction.stopDelay = 300;
                break;
            case KEY_NOTIFICATION:
                newAction = new Action();
                updateNotification(newAction, false);
                break;
        }

        if (newAction != null) {
            newAction.key = key;
        }
        return newAction;
    }

    private Action find(int key) {
        return find(actions, key);
    }

    private Action find(List<Action> actions, int key) {
        int c = actions.size();
        for (int i = 0; i < c; i++) {
            Action a = actions.get(i);
            if (!a.isDeleting && a.key == key) {
                return a;
            }
        }
        return null;
    }

    public boolean hasCall() {
        return allAvailableActions.contains(KEY_CALL) && callAction != null;
    }

    private boolean callAnimationStateLoaded = false;
    private float callBackwardAnimateFromX = -1;
    private float callBackwardAnimateFromY = -1;

    public void applyCallTransition(
            View callView,
            boolean isOpen,
            float maxBottom,
            float fraction
    ) {
        if (callView == null || getMeasuredWidth() <= 0f) {
            return;
        }

        float callAnimateFromX = callView.getLeft();
        float callAnimateFromY = callView.getTop();
        if (isOpen) {
            int c = actions.size();
            final float betweenPadding = xpadding / 2f;
            final float width = getItemWidth();
            float left = xpadding;

            for (int i = 0; i < c; i++) {
                Action action = actions.get(i);
                if (action.isDeleted) continue;
                if (action.key == KEY_CALL) {
                    callAction.rect.set(left, top, left + width, top + targetHeight);
                    break;
                }
                left += width + betweenPadding;
            }

            updateBounds(callAction);

            float callAnimateEndY = maxBottom - targetHeight - ypadding - top
                    + callAction.bounds.centerY()
                    - callView.getMeasuredHeight() / 2f
                    - callAnimateFromY;
            float callAnimateEndX = callAction.bounds.centerX()
                    - callView.getMeasuredWidth() / 2f
                    - callAnimateFromX;

            callView.setTranslationX(AndroidUtilities.lerp(0f, callAnimateEndX, fraction));
            callView.setTranslationY(AndroidUtilities.lerp(0f, callAnimateEndY, fraction));
        } else {
            if (!callAnimationStateLoaded) {
                callAnimationStateLoaded = true;
                callBackwardAnimateFromY = getTranslationY()
                        + callAction.bounds.centerY()
                        - callView.getMeasuredHeight() / 2f
                        - callAnimateFromY;

                callBackwardAnimateFromX = callAction.bounds.centerX()
                        - callView.getMeasuredWidth() / 2f
                        - callAnimateFromX;
            }

            callView.setTranslationX(AndroidUtilities.lerp(0f, callBackwardAnimateFromX, fraction));
            callView.setTranslationY(AndroidUtilities.lerp(0f, callBackwardAnimateFromY, fraction));
        }

        if (callView.getVisibility() != View.VISIBLE) {
            callView.setVisibility(View.VISIBLE);
        }
    }

    public interface OnActionClickListener {
        void onClick(int key, float x, float y);
    }

    private class Action {
        int key;

        private final ButtonBounce bounce = new ButtonBounce(ProfileActionsView.this);
        final RectF prevRect = new RectF();
        final RectF rect = new RectF();

        private final AnimatedFloat positionFraction = new AnimatedFloat(ProfileActionsView.this, 0, 250, CubicBezierInterpolator.DEFAULT);
        private final AnimatedFloat appearanceAlpha = new AnimatedFloat(1f, ProfileActionsView.this, 0, 250, CubicBezierInterpolator.DEFAULT);
        private final RectF to = new RectF();
        private final RectF from = new RectF();

        private final Rect bounds = new Rect();
        private Drawable drawableFilled;
        private Drawable drawableOutline;
        private RLottieDrawable drawableAnimated;
        private int filledIconRes;
        private int outlineIconRes;
        private Resources iconResources;
        private long iconGeneration;
        private int iconDensityDpi;
        private Drawable[] notificationFilled;
        private Drawable[] notificationOutline;
        private ValueAnimator packAnimator;
        private int packAnimationRes;
        private float packProgress = 1f;
        private float notificationProgress;
        private Text text;
        private float textScale = 1.0f;

        public void setBounds(int l, int t, int r, int b) {
            bounds.set(l, t, r, b);
            checkBounds();
        }

        private void checkBounds() {
            if (drawableAnimated != null) {
                drawableAnimated.setBounds(bounds);
            }
            if (drawableFilled != null) {
                drawableFilled.setBounds(bounds);
            }
            if (drawableOutline != null) {
                drawableOutline.setBounds(bounds);
            }
            if (notificationFilled != null) {
                for (int i = 0; i < 2; i++) {
                    notificationFilled[i].setBounds(bounds);
                    notificationOutline[i].setBounds(bounds);
                }
            }
        }

        public void setText(CharSequence cs) {
            this.text = Text.ui(cs, 11, AndroidUtilities.bold())
                .multiline(3)
                .align(Layout.Alignment.ALIGN_CENTER);
        }

        boolean isOpening = false;
        boolean isDeleting = false;
        boolean isDeleted = false;

        int iconTranslationY = 0;
        float iconScale = 1f;

        LoadingDrawable loadingDrawable;
        boolean isLoading;
        boolean supportsLoading;
        int supportsAnimate;
        int callDelay = 0;
        long startTime;
        int stopDelay;

        @Deprecated
        public Action() {
        }

        public Action(ActionButton button) {
            update(button);
        }

        public float getAlpha() {
            return appearanceAlpha.set(isDeleting ? 0f : 1f);
        }

        public void delete() {
            if (hit == this) cancelPress();
            if (delayedAction == this) cancelDelayedAction();
            finishPackAnimation();
            if (loadingDrawable != null) {
                loadingDrawable.disappear();
                supportsLoading = false;
                isLoading = false;
            }
            isDeleting = true;

            boolean isFirstItem = prevRect.left - 1 <= xpadding;
            boolean isLastItem = prevRect.right + 1 >= getMeasuredWidth() - xpadding;

            if (isFirstItem && isLastItem) {
                isFirstItem = isLastItem = false;
            }
            from.set(prevRect);
            to.set(prevRect);

            if (isFirstItem) {
                to.right = to.left;
            } else if (isLastItem) {
                to.left = to.right;
            } else if ((key == KEY_GIFT || key == KEY_DISCUSS) && mode == MODE_CHANNEL) {
                to.left = to.right;
            } else {
                to.left = to.right = to.centerX();
            }
            positionFraction.set(0f, true);
        }

        @Deprecated
        public void updateDrawable(boolean animated, int drawableRes) {
            if (animated) {
                updateDrawable(drawableRes, 0, 0);
            } else {
                updateDrawable(0, drawableRes, drawableRes);
            }
        }

        @Deprecated
        public void update(boolean animated, int drawableRes, int textRes) {
            updateDrawable(animated, drawableRes);
            setText(getString(textRes));
        }

        public void updatePosition() {
            if (isDeleting) {
                animatePosition();
                return;
            }

            if (settleActionAppearance()) {
                isOpening = false;
                prevRect.set(rect);
                from.set(rect);
                to.set(rect);
                positionFraction.set(1f, true);
                appearanceAlpha.set(1f, true);
                return;
            }

            if (to.isEmpty()) {
                isOpening = true;
                appearanceAlpha.set(0f, true);
                to.set(rect);
                from.set(rect);
                positionFraction.set(0f, true);
            }

            if (snapGeometryPending) {
                from.top = to.top = rect.top;
                from.bottom = to.bottom = rect.bottom;
            }

            if (rect.left != to.left || rect.right != to.right) {
                from.set(prevRect);
                to.set(rect);
                positionFraction.set(0f, true);
            }

            animatePosition();
            prevRect.set(rect);
        }

        private void animatePosition() {
            float fraction = positionFraction.set(1f);
            if (fraction != 1f) {
                rect.left = AndroidUtilities.lerp(from.left, to.left, fraction);
                rect.right = AndroidUtilities.lerp(from.right, to.right, fraction);
            } else {
                float alpha = getAlpha();
                if (!isDeleting && alpha >= 1f) isOpening = false;
                if (isDeleting && alpha <= 0f) {
                    isDeleted = true;
                }
            }
        }

        public float getScale() {
            float scale = bounce.getScale(0.04f);
            if (isOpening) {
                scale *= AndroidUtilities.lerp(0.94f, 1f, getAlpha());
            }
            return scale;
        }

        public void update(ActionButton button) {
            updateDrawable(0, button.filledIcon, button.outlineIcon);
            setText(getString(button.title));
        }

        @SuppressLint("UseCompatLoadingForDrawables")
        public void updateDrawable(@RawRes int animatedRes, @DrawableRes int filledRes, @DrawableRes int outlineRes) {
            Resources resources = getResources();
            long generation = resources instanceof IconResources
                    ? ((IconResources) resources).getReplacementGeneration() : -1L;
            int densityDpi = resources.getDisplayMetrics().densityDpi;
            boolean sameResources = iconResources == resources && iconGeneration == generation && iconDensityDpi == densityDpi;
            boolean notification = animatedRes == R.raw.profile_muting || animatedRes == R.raw.profile_unmuting;
            int targetFilled = filledRes;
            int targetOutline = outlineRes;
            if (animatedRes == R.raw.profile_leave) {
                targetFilled = ActionButton.LEAVE.filledIcon;
                targetOutline = ActionButton.LEAVE.outlineIcon;
            } else if (animatedRes == R.raw.profile_voicechat) {
                targetFilled = ActionButton.VOICE_CHAT.filledIcon;
                targetOutline = ActionButton.VOICE_CHAT.outlineIcon;
            }
            boolean usePack = (notification || animatedRes == R.raw.profile_leave || animatedRes == R.raw.profile_voicechat)
                    && resources instanceof IconResources
                    && (((IconResources) resources).hasReplacement(targetFilled)
                    || ((IconResources) resources).hasReplacement(targetOutline));
            float previousPackProgress = sameResources && packAnimationRes == animatedRes ? packProgress : 0f;
            cancelPackAnimation();
            if (drawableAnimated != null) {
                drawableAnimated.stop();
                drawableAnimated.setMasterParent(null);
                drawableAnimated = null;
            }
            if (!sameResources) {
                notificationFilled = null;
                notificationOutline = null;
            }
            float targetProgress = targetFilled == ActionButton.NOTIFICATION_MUTE.filledIcon ? 0f : 1f;
            if (usePack && notification) {
                if (notificationFilled == null) {
                    notificationFilled = new Drawable[2];
                    notificationOutline = new Drawable[2];
                    ActionButton[] buttons = {ActionButton.NOTIFICATION_MUTE, ActionButton.NOTIFICATION_UNMUTE};
                    for (int i = 0; i < buttons.length; i++) {
                        notificationFilled[i] = resolvePackIcon(resources, buttons[i].filledIcon,
                                filledIconRes, drawableFilled, sameResources);
                        notificationOutline[i] = resolvePackIcon(resources, buttons[i].outlineIcon,
                                outlineIconRes, drawableOutline, sameResources);
                    }
                }
                if (!sameResources || !isNotificationIcon(filledIconRes)) {
                    notificationProgress = targetProgress;
                }
                drawableFilled = notificationFilled[(int) targetProgress];
                drawableOutline = notificationOutline[(int) targetProgress];
            } else if (usePack) {
                drawableFilled = resolvePackIcon(resources, targetFilled, filledIconRes, drawableFilled, sameResources);
                drawableOutline = resolvePackIcon(resources, targetOutline, outlineIconRes, drawableOutline, sameResources);
            } else {
                drawableFilled = filledRes != 0 ? resources.getDrawable(filledRes).mutate() : null;
                drawableOutline = outlineRes != 0 ? resources.getDrawable(outlineRes).mutate() : null;
                notificationProgress = targetProgress;
                notificationFilled = null;
                notificationOutline = null;
            }
            if (animatedRes != 0 && !usePack) {
                RLottieDrawable drawable = new RLottieDrawable(animatedRes, dp(56), dp(56), false, null);
                drawable.setMasterParent(ProfileActionsView.this);
                drawable.start();
                drawableAnimated = drawable;
            }
            filledIconRes = targetFilled;
            outlineIconRes = targetOutline;
            iconResources = resources;
            iconGeneration = generation;
            iconDensityDpi = densityDpi;

            checkBounds();
            if (usePack && canAnimatePackIcons() && (!notification || notificationProgress != targetProgress)) {
                packAnimationRes = animatedRes;
                packProgress = previousPackProgress;
                packAnimator = ValueAnimator.ofFloat(notification ? notificationProgress : packProgress, targetProgress);
                packAnimator.setDuration(animatedRes == R.raw.profile_muting ? 616 : animatedRes == R.raw.profile_unmuting ? 950 : 800);
                packAnimator.setInterpolator(new LinearInterpolator());
                packAnimator.addUpdateListener(animation -> {
                    if (notification) {
                        notificationProgress = (float) animation.getAnimatedValue();
                    } else {
                        packProgress = (float) animation.getAnimatedValue();
                    }
                    invalidate();
                });
                packAnimator.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (packAnimator == animation) {
                            packAnimator = null;
                            packAnimationRes = 0;
                            packProgress = 1f;
                            notificationProgress = targetProgress;
                            invalidate();
                        }
                    }
                });
                packAnimator.start();
            } else {
                notificationProgress = targetProgress;
            }
        }

        private boolean isNotificationIcon(int res) {
            return res == ActionButton.NOTIFICATION_MUTE.filledIcon || res == ActionButton.NOTIFICATION_UNMUTE.filledIcon;
        }

        private boolean hasCurrentIconResources(Resources resources) {
            return iconResources == resources && iconDensityDpi == resources.getDisplayMetrics().densityDpi
                    && iconGeneration == (resources instanceof IconResources
                    ? ((IconResources) resources).getReplacementGeneration() : -1L);
        }

        private Drawable resolvePackIcon(Resources resources, int res, int previousRes, Drawable previous, boolean sameResources) {
            return sameResources && res == previousRes && previous != null
                    ? previous : resources.getDrawable(res).mutate();
        }

        private void refreshPackIcons() {
            if (isNotificationIcon(filledIconRes) || filledIconRes == ActionButton.LEAVE.filledIcon
                    || filledIconRes == ActionButton.VOICE_CHAT.filledIcon) {
                if (!hasCurrentIconResources(getResources())) {
                    updateDrawable(0, filledIconRes, outlineIconRes);
                } else if (packAnimator != null && !canAnimatePackIcons()) {
                    finishPackAnimation();
                }
            }
        }

        private void cancelPackAnimation() {
            if (packAnimator != null) {
                packAnimator.removeAllListeners();
                packAnimator.removeAllUpdateListeners();
                packAnimator.cancel();
                packAnimator = null;
            }
            packAnimationRes = 0;
            packProgress = 1f;
        }

        private void finishPackAnimation() {
            if (packAnimator != null) {
                cancelPackAnimation();
                notificationProgress = filledIconRes == ActionButton.NOTIFICATION_MUTE.filledIcon ? 0f : 1f;
                invalidate();
            }
        }

        private void drawPackAnimation(Canvas canvas, float outlineAlpha, float filledAlpha) {
            if (packAnimationRes == R.raw.profile_muting || packAnimationRes == R.raw.profile_unmuting) {
                drawNotificationLayer(canvas, notificationOutline, outlineAlpha);
                drawNotificationLayer(canvas, notificationFilled, filledAlpha);
            } else {
                float motion = (float) Math.sin(Math.PI * packProgress);
                float rotation = (packAnimationRes == R.raw.profile_leave ? -20f : 20f) * motion;
                drawPackGlyph(canvas, drawableOutline, outlineAlpha, motion, rotation);
                drawPackGlyph(canvas, drawableFilled, filledAlpha, motion, rotation);
            }
        }

        private void drawNotificationLayer(Canvas canvas, Drawable[] icons, float alpha) {
            drawPackGlyph(canvas, icons[0], alpha * (1f - notificationProgress), notificationProgress, 20f * notificationProgress);
            drawPackGlyph(canvas, icons[1], alpha * notificationProgress, 1f - notificationProgress, -20f * (1f - notificationProgress));
        }

        private void drawPackGlyph(Canvas canvas, Drawable drawable, float alpha, float motion, float rotation) {
            if (drawable == null || alpha <= 0f) {
                return;
            }
            int save = canvas.save();
            canvas.clipRect(bounds);
            float scale = 1f - 0.35f * motion;
            canvas.scale(scale, scale, bounds.exactCenterX(), bounds.exactCenterY());
            canvas.rotate(rotation, bounds.exactCenterX(), bounds.exactCenterY());
            drawActionDrawable(canvas, drawable, alpha);
            canvas.restoreToCount(save);
        }
    }

    public enum ActionButton {
        MESSAGE(R.string.ProfileActionsMessage, R.drawable.filled_profile_message_24, R.drawable.outline_profile_message_24),
        NOTIFICATION_MUTE(R.string.ProfileButtonMute, R.drawable.filled_profile_mute_24, R.drawable.outline_profile_mute_24),
        NOTIFICATION_UNMUTE(R.string.ProfileButtonUnmute, R.drawable.filled_profile_unmute_24, R.drawable.outline_profile_unmute_24),
        DISCUSS(R.string.ProfileActionsDiscuss, R.drawable.filled_profile_message_24, R.drawable.outline_profile_message_24),
        GIFT(R.string.ProfileActionsGift, R.drawable.gift, R.drawable.input_gift_s),
        SHARE(R.string.ProfileActionsShare, R.drawable.action_share, R.drawable.msg_share),
        CALL(R.string.ProfileActionsCall, R.drawable.filled_profile_call_24, R.drawable.outline_profile_call_24),
        VIDEO(R.string.ProfileActionsVideo, R.drawable.filled_profile_video_24, R.drawable.outline_profile_video_24),
        JOIN(R.string.ProfileActionsJoin, R.drawable.filled_profile_member_24, R.drawable.outline_profile_member_24),
        REPORT(R.string.ProfileActionsReport, R.drawable.report, R.drawable.msg_report),
        LEAVE(R.string.ProfileActionsLeave, R.drawable.leave, R.drawable.leave),
        VOICE_CHAT(R.string.ProfileActionsVoiceChat, R.drawable.live_stream, R.drawable.live_stream),
        STREAM(R.string.ProfileActionsLiveStream, R.drawable.live_stream, R.drawable.live_stream),
        STORY(R.string.ProfileActionsAddStory, R.drawable.filled_profile_story, R.drawable.outline_profile_story),
        STOP(R.string.ProfileActionsStop, R.drawable.filled_profile_stop_24, R.drawable.outline_profile_stop_24),
        SET_PHOTO(R.string.ProfileActionsEditPhoto2, R.drawable.filled_profile_photo, R.drawable.outline_profile_photo),
        EDIT_USERNAME(R.string.ProfileActionsEditUsername, R.drawable.filled_profile_edit_24, R.drawable.outline_profile_edit_24),
        EDIT_INFO(R.string.ProfileActionsEditInfo, R.drawable.filled_profile_edit_24, R.drawable.outline_profile_edit_24),
        SETTINGS(R.string.Settings, R.drawable.filled_profile_settings, R.drawable.outline_profile_settings),;

        final @StringRes int title;
        final @DrawableRes int filledIcon;
        final @DrawableRes int outlineIcon;

        ActionButton(@StringRes int title, @DrawableRes int filledIcon, @DrawableRes int outlineIcon) {
            this.title = title;
            this.filledIcon = filledIcon;
            this.outlineIcon = outlineIcon;
        }
    }

    private AccessibilityNodeProvider accessibilityNodeProvider;
    @Override
    public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        if (accessibilityNodeProvider == null) {
            accessibilityNodeProvider = new AccessibilityNodeProvider() {
                @Override
                public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualViewId) {
                    int[] pos = {0, 0};
                    getLocationOnScreen(pos);
                    if (virtualViewId == HOST_VIEW_ID) {
                        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(ProfileActionsView.this);
                        onInitializeAccessibilityNodeInfo(info);
                        info.setEnabled(true);

                        for (int i = 0; i < actions.size(); ++i) {
                            Action action = actions.get(i);
                            if (isActionVisible(action)) info.addChild(ProfileActionsView.this, action.key);
                        }

                        return info;
                    } else {
                        Action action = null;
                        for (int i = 0; i < actions.size(); ++i) {
                            if (actions.get(i).key == virtualViewId) {
                                action = actions.get(i);
                                break;
                            }
                        }
                        if (!isActionVisible(action)) return null;

                        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
                        info.setSource(ProfileActionsView.this, virtualViewId);
                        info.setParent(ProfileActionsView.this);
                        info.setPackageName(getContext().getPackageName());

                        info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
                        info.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
                        info.setClickable(true);
                        info.setFocusable(true);
                        info.setEnabled(true);
                        info.setVisibleToUser(true);
                        info.setClassName(android.widget.Button.class.getName());

                        info.setText(action.text.getText());

                        Rect parentBounds = new Rect(
                                (int) action.rect.left,
                                (int) action.rect.top,
                                (int) action.rect.right,
                                (int) visibleBottom(action)
                        );
                        info.setBoundsInParent(parentBounds);
                        parentBounds.offset(pos[0], pos[1]);
                        info.setBoundsInScreen(parentBounds);

                        return info;
                    }
                }

                @Override
                public boolean performAction(int virtualViewId, int action, @Nullable Bundle arguments) {
                    if (virtualViewId == HOST_VIEW_ID) {
                        return performAccessibilityAction(action, arguments);
                    }

                    Action button = null;
                    for (int i = 0; i < actions.size(); ++i) {
                        if (actions.get(i).key == virtualViewId) {
                            button = actions.get(i);
                            break;
                        }
                    }
                    if (!isActionVisible(button)) return false;

                    if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                        sendAccessibilityEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                        return true;
                    } else if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                        if (onActionClickListener != null) {
                            onActionClickListener.onClick(virtualViewId, 0, 0);
                        }
                        return true;
                    }

                    return false;
                }

                private void sendAccessibilityEventForVirtualView(int viewId, int eventType) {
                    sendAccessibilityEventForVirtualView(viewId, eventType, null);
                }

                private void sendAccessibilityEventForVirtualView(int viewId, int eventType, String text) {
                    AccessibilityManager am = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
                    if (am.isTouchExplorationEnabled()) {
                        AccessibilityEvent event = AccessibilityEvent.obtain(eventType);
                        event.setPackageName(getContext().getPackageName());
                        event.setSource(ProfileActionsView.this, viewId);
                        if (text != null) {
                            event.getText().add(text);
                        }
                        if (getParent() != null) {
                            getParent().requestSendAccessibilityEvent(ProfileActionsView.this, event);
                        }
                    }
                }
            };
        }
        return accessibilityNodeProvider;
    }
}
