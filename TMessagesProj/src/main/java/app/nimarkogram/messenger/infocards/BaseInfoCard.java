/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.graphics.PixelFormat;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LoadingDrawable;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.ui.LaunchActivity;
import java.util.Locale;
import app.nimarkogram.messenger.icons.IconResources;
import app.nimarkogram.messenger.infocards.preferences.InfoCardsPreferencesActivity;

import app.nimarkogram.messenger.utils.UiAnimationClock;
public abstract class BaseInfoCard extends FrameLayout {

    protected final Theme.ResourcesProvider resourcesProvider;

    private static final int CHIP_HEIGHT_DP = 28;
    private static final int CORNER_RADIUS_DP = 14;
    private static final int CONTENT_PADDING_DP = 8;
    private static final int STANDALONE_CONTENT_PADDING_DP = 6;
    private static final TimeInterpolator RESIZE_INTERPOLATOR = CubicBezierInterpolator.EASE_OUT_QUINT;

    private final LinearLayout content;
    protected final ImageView iconView;
    protected final AnimatedTextView textView;
    private final CardBackground background;
    private BlurredBackgroundDrawableViewFactory glassBackgroundFactory;
    private final Runnable glassSettingsChanged = this::updateGlassBackground;
    private boolean iconVisible = true;
    private ValueAnimator appearanceAnimator;
    private int displayedForeground = 0xffffffff;
    private int targetTop, targetBottom, targetForeground;
    private boolean foregroundOverridden;
    private LayerDrawable iconPair;
    private int alternateIconRes;
    private boolean targetAlternateIcon;
    private float iconProgress;
    private boolean appearanceAttached;

    private int brandTop = 0xff2b2b2b, brandBottom = 0xff202020;
    private int colorMode = InfoCardsConfig.COLOR_MODE_CUSTOM;
    private boolean opaqueFlat;
    private boolean inlineFolderStyle;
    private boolean renderingInstantly;
    private CharSequence presentedText;
    private boolean animateValue;
    private final Rect visibleBounds = new Rect();
    private static final long TEXT_REVEAL_MS = 260L;
    private static final long MAX_REVEAL_FRAME_MS = 24L;
    private float textReveal = 1f;
    private long lastRevealFrame = -1;
    private float revealStartWidth;
    private int lastIconRes;
    private Resources lastIconResources;
    private long lastIconGeneration;
    private boolean deferredCarouselText;
    private int deferredCarouselIconRes = -1;
    private Boolean deferredCarouselIconVisibility;
    private boolean deferredCarouselColors;
    private int deferredCarouselTopColor;
    private int deferredCarouselBottomColor;
    private boolean warmResumePending;
    private int warmResumeAccount;
    private String warmResumeCurrency;
    private String warmResumeLocale;
    private int maxChipWidth;
    private int appliedTextMaxWidth;
    private CharSequence accessibilityLabel;
    private CharSequence accessibilityValue;

    private boolean loading;
    private boolean loadingDrawn;
    private long lastUpdateMs;

    private LoadingDrawable loadingDrawable;
    private final RectF loadingRect = new RectF();

    private long nextRefreshAt;
    private long resultExpiresAt;
    private final Runnable autoRefresh = new Runnable() {
        @Override
        public void run() {
            if (!appearanceAttached || getWindowVisibility() != VISIBLE) return;
            try { onUpdateData(false); } catch (Throwable ignore) {}
            scheduleNext();
        }
    };

    public BaseInfoCard(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setClipChildren(false);
        setClipToPadding(false);

        background = new CardBackground(0xff2b2b2b, 0xff202020);

        content = new CardContent(context);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER);
        content.setClipChildren(true);
        content.setClipToPadding(false);
        content.setBackground(background);
        content.setPadding(AndroidUtilities.dp(STANDALONE_CONTENT_PADDING_DP), 0, AndroidUtilities.dp(STANDALONE_CONTENT_PADDING_DP), 0);
        content.setMinimumWidth(AndroidUtilities.dp(48));
        content.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), getChipCornerRadius());
            }
        });
        content.setClipToOutline(true);
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) v.invalidateOutline();
        });
        int chipGravity = Gravity.CENTER_VERTICAL
                | (InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT);
        addView(content, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, CHIP_HEIGHT_DP, chipGravity));

        iconView = new ImageView(context);
        iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        content.addView(iconView, LayoutHelper.createLinear(16, 16, Gravity.CENTER_VERTICAL, 0, 0, 4, 0));

        textView = new ChipTextView(context, true, true, true);
        setFitTextToChip(true);
        textView.getDrawable().setFadeOverflow(true);
        textView.getDrawable().setStableBaseline(true);
        textView.adaptWidth = true;
        textView.setTextSize(AndroidUtilities.dp(13));
        textView.setTypeface(AndroidUtilities.bold());
        textView.setIncludeFontPadding(false);
        textView.setTextColor(0xffffffff);
        textView.setGravity(Gravity.CENTER_VERTICAL);
        textView.setAnimationProperties(.3f, 0, 320, 0f, CubicBezierInterpolator.DEFAULT);
        textView.setOnWidthUpdatedListener(this::onAnimatedTextWidthUpdated);
        textView.setText("", false, false);
        textView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol && textReveal < 1f) updateRevealPosition();
        });
        content.addView(textView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, CHIP_HEIGHT_DP, Gravity.CENTER_VERTICAL));

        ScaleStateListAnimator.apply(content);

        setOnClickListener(v -> onCardClicked());
        setOnLongClickListener(v -> onCardLongClicked());
    }

    @Override
    public void setPressed(boolean pressed) {
        if (loading) pressed = false;
        super.setPressed(pressed);
        if (content != null) content.setPressed(pressed);
    }

    public void setCardLayerType(int layerType) {
        if (background.glass != null) layerType = View.LAYER_TYPE_NONE;
        if (getLayerType() != layerType) {
            setLayerType(layerType, null);
        }
    }
    public void setGlassBackgroundFactory(BlurredBackgroundDrawableViewFactory factory) {
        if (glassBackgroundFactory == factory) return;
        releaseGlassBackground();
        glassBackgroundFactory = factory;
        updateGlassBackground();
    }
    private void releaseGlassBackground() {
        if (background.glass != null) {
            glassBackgroundFactory.release(content, background.glass);
            background.glass = null;
            content.invalidate();
        }
    }
    private void updateGlassBackground() {
        boolean liquidGlass = glassBackgroundFactory != null && glassBackgroundFactory.supportsLiquidGlass()
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && SharedConfig.chatBlurEnabled() && LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS);
        boolean enabled = isAttachedToWindow() && glassBackgroundFactory != null
                && (inlineFolderStyle || liquidGlass);
        if (!enabled) {
            releaseGlassBackground();
            return;
        }
        if (background.glass == null) {
            background.glass = glassBackgroundFactory.create(content);
            background.glass.setCallback(background);
            background.glass.setRadius(getChipCornerRadius());
            background.glass.setAlpha(background.drawableAlpha);
            setLayerType(View.LAYER_TYPE_NONE, null);
        }
        background.updateGlassColors(resourcesProvider);
        content.invalidate();
    }

    public void setCardColors(int top, int bottom) {
        deferredCarouselColors = false;
        brandTop = top;
        brandBottom = bottom;
        applyColorMode();
    }

    public void setCardAccessibilityLabel(CharSequence label) {
        accessibilityLabel = label;
        updateAccessibilityDescription();
    }

    protected CharSequence describeValue(CharSequence value) {
        return value;
    }

    private void updateAccessibilityDescription() {
        CharSequence value = describeValue(accessibilityValue);
        if (TextUtils.isEmpty(accessibilityLabel)) {
            setContentDescription(value);
        } else if (TextUtils.isEmpty(value)) {
            setContentDescription(accessibilityLabel);
        } else {
            setContentDescription(accessibilityLabel + ": " + value);
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
        info.setClickable(true);
    }

    protected void setIconPair(int normal, int alternate) {
        iconPair = new LayerDrawable(new Drawable[] {
                getContext().getDrawable(normal).mutate(), getContext().getDrawable(alternate).mutate()
        });
        iconPair.getDrawable(1).setAlpha(0);
        iconView.setImageDrawable(iconPair);
        iconView.setColorFilter(displayedForeground);
        lastIconRes = normal;
        alternateIconRes = alternate;
    }

    protected void setCardAppearance(int top, int bottom, int icon) {
        if (shouldDeferWarmResumeData() || shouldDeferCarouselData()) {
            deferredCarouselColors = true;
            deferredCarouselTopColor = top;
            deferredCarouselBottomColor = bottom;
            deferredCarouselIconRes = icon;
            deferredCarouselIconVisibility = true;
            return;
        }
        updateIcon(icon);
        setCardColors(top, bottom);
    }

    protected void setIcon(int resId) {
        updateIcon(resId);
        if (iconPair != null) applyColorMode();
    }

    private void updateIcon(int resId) {
        if (shouldDeferWarmResumeData() || shouldDeferCarouselData()) {
            deferredCarouselIconRes = resId;
            deferredCarouselIconVisibility = true;
            return;
        }
        deferredCarouselIconRes = -1;
        deferredCarouselIconVisibility = null;
        boolean iconChanged = resId != lastIconRes;
        iconVisible = true;
        lastIconRes = resId;
        iconView.setVisibility(View.VISIBLE);
        applyMaxChipWidth();
        if (iconPair != null) return;
        refreshIconDrawable(iconChanged);
        iconView.setColorFilter(displayedForeground);
        if (iconChanged && getVisibility() == VISIBLE && getTranslationX() == 0f && getTranslationY() == 0f) {
            content.requestLayout();
        }
    }

    private void refreshIconDrawable(boolean iconChanged) {
        if (iconPair != null || lastIconRes == 0) return;

        Resources resources = getContext().getResources();
        long generation = resources instanceof IconResources
                ? ((IconResources) resources).getReplacementGeneration() : -1L;
        if (iconChanged || resources != lastIconResources || generation != lastIconGeneration) {
            iconView.setImageDrawable(resources.getDrawable(lastIconRes, getContext().getTheme()));
            lastIconResources = resources;
            lastIconGeneration = generation;
        }
    }

    protected boolean isBranded() {
        return false;
    }

    private boolean isFlat() {
        return colorMode == InfoCardsConfig.COLOR_MODE_THEME || !isBranded();
    }

    private int currentContentColor() {
        if (isFlat()) {
            return Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider), 0.75f);
        }
        return 0xffffffff;
    }

    protected void applyColorMode() {
        refreshIconDrawable(false);
        boolean wasFlat = isFlat();
        colorMode = InfoCardsConfig.getColorMode();
        background.brandedGlassOpacity = getBrandedGlassOpacity(
                AndroidUtilities.computePerceivedBrightness(Theme.getColor(
                        Theme.key_windowBackgroundWhite, resourcesProvider)) < .721f);
        boolean flat = isFlat();
        int top = brandTop, bottom = brandBottom;
        if (flat) {
            int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            int fill = opaqueFlat
                    ? Theme.blendOver(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), Theme.multAlpha(text, 0.09f))
                    : Theme.multAlpha(text, 0.09f);
            int ovFill = fillColorOverride();
            if (ovFill != 0) fill = ovFill;
            top = bottom = fill;
        }
        int override = contentColorOverride();
        int foreground = override != 0 ? override : currentContentColor();
        boolean alternate = iconPair != null && lastIconRes == alternateIconRes;
        boolean localChange = wasFlat != flat || (!flat && (top != targetTop || bottom != targetBottom))
                || foregroundOverridden != (override != 0) || alternate != targetAlternateIcon;
        foregroundOverridden = override != 0;
        background.setShellColor(Theme.multAlpha(
                Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider), .12f));

        boolean sameTarget = top == targetTop && bottom == targetBottom && foreground == targetForeground
                && wasFlat == flat && alternate == targetAlternateIcon;
        boolean animate = (localChange || appearanceAnimator != null) && canAnimateAppearance();
        if (appearanceAnimator != null) {
            if (sameTarget && animate) return;
            appearanceAnimator.cancel();
            appearanceAnimator = null;
        }
        targetTop = top;
        targetBottom = bottom;
        targetForeground = foreground;
        targetAlternateIcon = alternate;
        float icon = alternate ? 1f : 0f;
        float brand = flat ? 0f : 1f;
        if (!localChange || !animate || (top == background.topColor && bottom == background.bottomColor
                && foreground == displayedForeground && brand == background.brandFraction && icon == iconProgress)) {
            paintAppearance(top, bottom, foreground, brand, icon);
            return;
        }
        final int fromTop = background.topColor, fromBottom = background.bottomColor;
        final int fromForeground = displayedForeground;
        final float fromBrand = background.brandFraction, fromIcon = iconProgress;
        appearanceAnimator = ValueAnimator.ofFloat(0f, 1f);
        appearanceAnimator.setDuration(200);
        appearanceAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        appearanceAnimator.addUpdateListener(animation -> {
            float t = (float) animation.getAnimatedValue();
            paintAppearance(ColorUtils.blendARGB(fromTop, targetTop, t),
                    ColorUtils.blendARGB(fromBottom, targetBottom, t),
                    ColorUtils.blendARGB(fromForeground, targetForeground, t),
                    AndroidUtilities.lerp(fromBrand, brand, t), AndroidUtilities.lerp(fromIcon, icon, t));
            if (t == 1f) appearanceAnimator = null;
        });
        appearanceAnimator.start();
    }

    private boolean canAnimateAppearance() {
        return appearanceAttached && !renderingInstantly && getAlpha() == 1f
                && getParent() instanceof InfoCardStripView && ((InfoCardStripView) getParent()).canAnimateCardResize()
                && !Theme.isAnimatingColor() && dataMotionEnabled() && canPresentData();
    }

    private void paintAppearance(int top, int bottom, int foreground, float brand, float icon) {
        if (iconPair != null && iconProgress != icon) {
            iconProgress = icon;
            int alpha = Math.round(255 * icon);
            iconPair.getDrawable(0).setAlpha(255 - alpha);
            iconPair.getDrawable(1).setAlpha(alpha);
        }
        displayedForeground = foreground;
        textView.setTextColor(foreground);
        if (iconVisible) iconView.setColorFilter(foreground);
        background.brandFraction = brand;
        background.setColors(top, bottom);
        if (background.glass != null) background.updateGlassColors(resourcesProvider);
        content.invalidate();
    }

    private final class CardContent extends LinearLayout implements Theme.Colorable {
        CardContent(Context context) {
            super(context);
        }

        @Override public void updateColors() {
            applyColorMode();
        }

        @Override public void addColorKeys(java.util.HashSet<Integer> keys) {
            keys.add(Theme.key_windowBackgroundWhite);
            keys.add(Theme.key_windowBackgroundWhiteBlackText);
            keys.add(Theme.key_windowBackgroundWhiteGreenText);
            keys.add(Theme.key_glass_defaultText);
            keys.add(Theme.key_actionBarDefaultSubtitle);
            keys.add(Theme.key_glass_targetMainTopPanel);
        }
    }

    public void setOpaqueFlat(boolean v) {
        if (opaqueFlat == v) return;
        opaqueFlat = v;
        applyColorMode();
    }
    public void setInlineFolderStyle(boolean inline) {
        if (inlineFolderStyle == inline) return;
        inlineFolderStyle = inline;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) content.getLayoutParams();
        params.height = getChipHeight(inline);
        content.setLayoutParams(params);
        int padding = AndroidUtilities.dp(inline ? CONTENT_PADDING_DP : STANDALONE_CONTENT_PADDING_DP)
                + (inline ? (int) Math.ceil(getInlineSurfaceInset(params.height)) : 0);
        content.setPadding(padding, 0, padding, 0);
        LinearLayout.LayoutParams iconParams = (LinearLayout.LayoutParams) iconView.getLayoutParams();
        iconParams.width = iconParams.height = AndroidUtilities.dp(inline ? 14 : 16);
        iconParams.rightMargin = AndroidUtilities.dp(inline ? 3 : 4);
        iconView.setLayoutParams(iconParams);
        applyMaxChipWidth();
        background.inlineFolderStyle = inline;
        updateGlassBackground();
        background.setCornerRadius(getChipCornerRadius());
        content.invalidateOutline();
        if (loadingDrawable != null) loadingDrawable.setRadii(AndroidUtilities.dp(CORNER_RADIUS_DP));
        textView.setTextSize(AndroidUtilities.dp(13));
        iconView.setScaleX(1f);
        iconView.setScaleY(1f);
        applyColorMode();
        requestLayout();
    }
    private static int getChipHeight(boolean inline) {
        return inline ? AndroidUtilities.dp(50) - 2 * AndroidUtilities.dp(6.666f)
                : AndroidUtilities.dp(CHIP_HEIGHT_DP);
    }
    private float getChipCornerRadius() {
        return inlineFolderStyle ? getChipHeight(true) / 2f : AndroidUtilities.dp(CORNER_RADIUS_DP);
    }
    void appendResumeFadeShape(View root, Path out, Path scratch, Matrix transform) {
        if (!isShown() || getAlpha() <= 0f || content.getAlpha() <= 0f
                || content.getWidth() <= 0 || content.getHeight() <= 0
                || content.getWindowToken() != root.getWindowToken()) return;
        scratch.rewind();
        float radius = getChipCornerRadius();
        scratch.addRoundRect(0, 0, content.getWidth(), content.getHeight(), radius, radius, Path.Direction.CW);
        transform.reset();
        content.transformMatrixToGlobal(transform);
        root.transformMatrixToLocal(transform);
        scratch.transform(transform);
        out.addPath(scratch);
    }
    private static float getInlineSurfaceInset(float height) {
        return Math.max(0, (height - AndroidUtilities.dp(CHIP_HEIGHT_DP)) / 2f);
    }
    private static void setSurfaceBounds(RectF rect, boolean inline, float left, float top, float right, float bottom) {
        rect.set(left, top, right, bottom);
        if (inline) {
            float inset = getInlineSurfaceInset(bottom - top);
            rect.inset(inset, inset);
        }
    }

    protected int contentColorOverride() {
        return 0;
    }

    protected int fillColorOverride() {
        return 0;
    }

    protected void setIconVisible(boolean visible) {
        if (shouldDeferWarmResumeData() || shouldDeferCarouselData()) {
            deferredCarouselIconVisibility = visible;
            return;
        }
        if (deferredCarouselIconRes >= 0) {
            setIcon(deferredCarouselIconRes);
        }
        deferredCarouselIconVisibility = null;
        if (iconVisible == visible) return;
        iconVisible = visible;
        iconView.setVisibility(visible ? View.VISIBLE : View.GONE);
        applyMaxChipWidth();
    }

    protected void setText(CharSequence text, boolean animated) {
        boolean deferWarmResume = shouldDeferWarmResumeData();
        accessibilityValue = text;
        animateValue = animated;
        updateAccessibilityDescription();
        if (deferWarmResume || shouldDeferCarouselData()) {
            deferredCarouselText = !TextUtils.equals(textView.getText(), text);
            return;
        }
        deferredCarouselText = false;
        bindValue(text, animated);
    }

    private void bindValue(CharSequence text, boolean animated) {
        if (TextUtils.equals(textView.getText(), text)) return;
        boolean visible = !renderingInstantly && canPresentData();
        boolean motion = animated && dataMotionEnabled();
        if (visible && motion && !TextUtils.isEmpty(presentedText) && textReveal > 0f) {
            textView.setText(text, true);
            return;
        }
        revealStartWidth = AndroidUtilities.lerp(revealStartWidth, textView.getWidth(), textView.getAlpha());
        textView.setText(text, false, false);
        boolean reveal = animated && (!visible || motion) && !TextUtils.isEmpty(text)
                && !TextUtils.equals(presentedText, text);
        lastRevealFrame = -1;
        setTextReveal(reveal ? 0f : 1f);
        invalidate();
    }

    static boolean dataMotionEnabled() {
        return SharedConfig.animationsEnabled() && (Build.VERSION.SDK_INT >= 26
                ? ValueAnimator.areAnimatorsEnabled() : AndroidUtilities.getAnimatorDurationScale() > 0f);
    }

    private static float dataMotionScale() {
        if (!dataMotionEnabled()) return 0f;
        return Build.VERSION.SDK_INT >= 33 ? ValueAnimator.getDurationScale()
                : AndroidUtilities.getAnimatorDurationScale();
    }

    private boolean isDataVisible() {
        if (!isAttachedToWindow() || !isLaidOut() || !isShown()
                || getWindowVisibility() != VISIBLE || !getGlobalVisibleRect(visibleBounds)) return false;
        for (View view = this; view != null;
                view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getAlpha() <= 0f) return false;
        }
        return true;
    }

    private boolean canPresentData() {
        return !warmResumePending && !UiAnimationClock.isPaused()
                && (!(getParent() instanceof InfoCardStripView)
                    || ((InfoCardStripView) getParent()).isPresenting(this))
                && isDataVisible();
    }

    final class DataProgress {
        private final AnimatedFloat animation;
        private final long duration;
        float value;
        float target;

        DataProgress(float initial, long duration) {
            value = target = initial;
            this.duration = duration;
            animation = new AnimatedFloat(initial, BaseInfoCard.this, 0L, duration, RESIZE_INTERPOLATOR);
        }

        boolean pending() {
            return value != target || animation.isInProgress();
        }

        void seek(float progress) {
            value = progress;
            animation.force(progress);
        }

        void hold() {
            if (animation.isInProgress()) seek(value);
        }

        float advance(float scale) {
            animation.setDuration(Math.round(duration * scale));
            value = animation.set(target);
            if (!animation.isInProgress() && value != target) seek(target);
            return value;
        }
    }

    private void updateRevealPosition() {
        float offset = iconVisible ? (textView.getWidth() - revealStartWidth) * .5f * (1f - textView.getAlpha()) : 0f;
        if (content.getLayoutDirection() == LAYOUT_DIRECTION_RTL) offset = -offset;
        iconView.setTranslationX(offset);
        textView.setTranslationX(offset);
    }

    private void setTextReveal(float progress) {
        textReveal = progress;
        float eased = CubicBezierInterpolator.EASE_BOTH.getInterpolation(progress);
        textView.setAlpha(eased);
        textView.setTranslationY(-AndroidUtilities.dp(5) * (1f - eased));
        updateRevealPosition();
    }

    void prepareCarouselValue() {
        if (textReveal < 1f && !TextUtils.isEmpty(textView.getText())) {
            setTextReveal(1f);
        }
    }

    final void prepareDataFrame() {
        if (hasPendingDataMotion()) {
            if (canPresentData()) invalidate();
            else holdDataMotion();
        }
        if ((textView.isAnimating() || appearanceAnimator != null) && !dataMotionEnabled()) {
            if (textView.isAnimating()) textView.setText(textView.getText(), false, false);
            if (appearanceAnimator != null) appearanceAnimator.end();
        }
    }

    boolean hasPendingDataMotion() {
        return textReveal < 1f;
    }

    void holdDataMotion() {
        lastRevealFrame = -1;
    }

    void advanceDataMotion(float scale) {
        if (textReveal >= 1f) return;
        long now = UiAnimationClock.now();
        long elapsed = lastRevealFrame < 0 ? 0 : Math.min(MAX_REVEAL_FRAME_MS, Math.max(0L, now - lastRevealFrame));
        lastRevealFrame = now;
        setTextReveal(scale <= 0f ? 1f : Math.min(1f, textReveal + elapsed / (TEXT_REVEAL_MS * scale)));
    }

    boolean shouldDeferCarouselData() {
        return !renderingInstantly && getVisibility() == VISIBLE && isShown() && getAlpha() > 0f
                && getParent() instanceof InfoCardStripView
                && ((InfoCardStripView) getParent()).isLayoutSuppressed();
    }
    void suspendForWarmResume() {
        if (warmResumePending || TextUtils.isEmpty(presentedText) || getVisibility() != VISIBLE) return;
        warmResumeAccount = UserConfig.selectedAccount;
        warmResumeCurrency = InfoCardsConfig.getTargetCurrency(getCardId());
        warmResumeLocale = String.valueOf(LocaleController.getInstance().getCurrentLocale())
                + ":" + Locale.getDefault().toLanguageTag();
        warmResumePending = true;
        textView.setAnimationPaused(true);
    }

    private boolean shouldDeferWarmResumeData() {
        if (!warmResumePending) return false;
        if (warmResumeAccount != UserConfig.selectedAccount) {
            finishResizeAnimation();
            return false;
        }
        if (renderingInstantly
                || !TextUtils.equals(warmResumeCurrency, InfoCardsConfig.getTargetCurrency(getCardId()))
                || !TextUtils.equals(warmResumeLocale,
                    String.valueOf(LocaleController.getInstance().getCurrentLocale())
                            + ":" + Locale.getDefault().toLanguageTag())) {
            finishResizeAnimation();
            return false;
        }
        return true;
    }

    boolean isWarmResumePending() {
        return warmResumePending;
    }

    void validateWarmResumeIdentity() {
        boolean accountChanged = warmResumePending && warmResumeAccount != UserConfig.selectedAccount;
        shouldDeferWarmResumeData();
        if (accountChanged) updateDataInstantly();
    }

    void resumeWarmValue() {
        validateWarmResumeIdentity();
        if (!warmResumePending) return;
        if (UiAnimationClock.isPaused()) return;
        warmResumePending = false;
        applyDeferredCarouselAppearance();
        deferredCarouselText = false;
        textView.setText(accessibilityValue, animateValue && dataMotionEnabled());
        invalidate();
        textView.setAnimationPaused(false);
    }
    private void applyDeferredCarouselAppearance() {
        int icon = deferredCarouselIconRes;
        Boolean visible = deferredCarouselIconVisibility;
        final boolean colors = deferredCarouselColors;
        deferredCarouselIconRes = -1;
        deferredCarouselIconVisibility = null;
        deferredCarouselColors = false;
        if (colors) {
            brandTop = deferredCarouselTopColor;
            brandBottom = deferredCarouselBottomColor;
        }
        if (icon >= 0) updateIcon(icon);
        if (visible != null) setIconVisible(visible);
        if (colors || icon >= 0 && iconPair != null) applyColorMode();
    }
    void applyDeferredCarouselData() {
        if (warmResumePending) {
            if (getVisibility() == GONE) finishResizeAnimation();
            return;
        }
        if (shouldDeferCarouselData()) return;
        applyDeferredCarouselAppearance();
        if (deferredCarouselText) {
            deferredCarouselText = false;
            bindValue(accessibilityValue, animateValue);
        }
    }

    private void onAnimatedTextWidthUpdated() {
        if (!isAttachedToWindow() || getWindowVisibility() != View.VISIBLE
                || getVisibility() != VISIBLE || !isShown()) {
            return;
        }
        ((ChipTextView) textView).requestAnimatedWidthLayout();
        invalidate();
    }

    void finishResizeAnimation() {
        boolean retained = warmResumePending;
        if (retained && warmResumeAccount != UserConfig.selectedAccount) {
            accessibilityValue = null;
            presentedText = null;
            animateValue = false;
            deferredCarouselIconRes = -1;
            deferredCarouselIconVisibility = null;
            deferredCarouselColors = false;
            updateAccessibilityDescription();
        }
        warmResumePending = false;
        boolean previous = renderingInstantly;
        renderingInstantly = true;
        try {
            applyDeferredCarouselAppearance();
            deferredCarouselText = false;
            if (textView.isAnimating()) textView.cancelAnimation();
            bindValue(accessibilityValue, animateValue);
        } finally {
            renderingInstantly = previous;
        }
        holdDataMotion();
        textView.setAnimationPaused(false);
        content.requestLayout();
        content.invalidateOutline();
    }

    void updateLayoutDirection() {
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) content.getLayoutParams();
        int gravity = Gravity.CENTER_VERTICAL | (InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT);
        if (lp != null && lp.gravity != gravity) {
            lp.gravity = gravity;
            content.setLayoutParams(lp);
        }
    }

    void updateDataInstantly() {
        boolean previous = renderingInstantly;
        renderingInstantly = true;
        try {
            refreshForDisplay();
        } finally {
            renderingInstantly = previous;
        }
    }
    void restoreRenderedValue() {
        if (accessibilityValue == null) {
            return;
        }
        textView.cancelAnimation();
        textView.setText(accessibilityValue, false, false);
        updateAccessibilityDescription();
        content.requestLayout();
        content.invalidateOutline();
    }

    public void setMaxChipWidth(int maxTextWidth) {
        maxChipWidth = Math.max(0, maxTextWidth);
        applyMaxChipWidth();
    }

    public void setFixedChipWidth(int width) {
        width = Math.max(1, width);
        ViewGroup.LayoutParams cardParams = getLayoutParams();
        if (cardParams != null && cardParams.width != width) {
            cardParams.width = width;
            setLayoutParams(cardParams);
        }
        ViewGroup.LayoutParams contentParams = content.getLayoutParams();
        if (contentParams.width != LayoutHelper.MATCH_PARENT) {
            contentParams.width = LayoutHelper.MATCH_PARENT;
            content.setLayoutParams(contentParams);
        }
        setMaxChipWidth(width);
    }
    private void applyMaxChipWidth() {
        int chrome = content.getPaddingLeft() + content.getPaddingRight();
        if (iconVisible) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) iconView.getLayoutParams();
            chrome += params.width + params.leftMargin + params.rightMargin;
        }
        int textMax = maxChipWidth > 0 ? Math.max(1, maxChipWidth - chrome) : 0;
        if (appliedTextMaxWidth == textMax) return;
        appliedTextMaxWidth = textMax;
        textView.setMaxWidth(textMax);
        textView.setEllipsizeByGradient(textMax > 0);
    }

    protected void setTextColor(int color) {
        if (colorMode == InfoCardsConfig.COLOR_MODE_THEME || appearanceAnimator != null) return;
        textView.setTextColor(color);
    }

    protected void setFitTextToChip(boolean enabled) {
        ((ChipTextView) textView).fitTextToChip = enabled;
        textView.invalidate();
    }
    public abstract int getCardId();

    public abstract long getRefreshInterval();

    public abstract void onUpdateData(boolean force);

    public abstract void onCardClicked();

    public boolean onCardLongClicked() {
        final BaseFragment fragment = getVisibleMenuFragment();
        if (fragment == null) return false;
        ItemOptions options = ItemOptions.makeOptions(fragment, this).setDrawScrim(false);
        options.add(R.drawable.msg_settings, LocaleController.getString(R.string.Settings), () -> {
            if (getVisibleMenuFragment() == fragment) {
                fragment.presentFragment(new InfoCardsPreferencesActivity());
            }
        });
        options.setGravity(InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT).show();
        return options.isShown();
    }
    protected final BaseFragment getVisibleMenuFragment() {
        if (!isAttachedToWindow() || !isShown() || getWindowVisibility() != VISIBLE) return null;
        BaseFragment fragment = LaunchActivity.getSafeLastFragment();
        if (fragment == null || fragment.getContext() == null || fragment.getParentLayout() == null) return null;
        View overlay = fragment.getParentLayout().getOverlayContainerView();
        if (overlay == null || !overlay.isAttachedToWindow() || overlay.getWindowToken() != getWindowToken()) return null;
        boolean ownsCard = false;
        for (View view = this; view != null;
                view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getAlpha() <= 0f) return null;
            ownsCard |= view == fragment.getFragmentView() || view == fragment.getActionBar();
        }
        return ownsCard ? fragment : null;
    }

    public abstract void updateColors();

    public void onCardSelected() {
        refreshForDisplay();
    }

    void refreshForDisplay() {
        onUpdateData(false);
    }

    public void onCardUnselected() {
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        LiteMode.addOnGlassSettingsChangedListener(glassSettingsChanged);
        updateGlassBackground();
        restoreRenderedValue();
        updateColors();
        applyColorMode();
        appearanceAttached = true;
        if (isRefreshDue()) {
            onUpdateData(false);
        }
        scheduleNext();
    }

    @Override
    public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible) {
            holdDataMotion();
            if (appearanceAnimator != null) appearanceAnimator.end();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        appearanceAttached = false;
        if (appearanceAnimator != null) appearanceAnimator.end();
        LiteMode.removeOnGlassSettingsChangedListener(glassSettingsChanged);
        finishResizeAnimation();
        releaseGlassBackground();
        super.onDetachedFromWindow();
        AndroidUtilities.cancelRunOnUIThread(autoRefresh);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        AndroidUtilities.cancelRunOnUIThread(autoRefresh);
        if (appearanceAttached && visibility == VISIBLE && nextRefreshAt != 0) {
            AndroidUtilities.runOnUIThread(autoRefresh, Math.max(0L, nextRefreshAt - android.os.SystemClock.elapsedRealtime()));
        }
    }

    private void scheduleNext() {
        AndroidUtilities.cancelRunOnUIThread(autoRefresh);
        long iv = getRefreshInterval();
        long now = android.os.SystemClock.elapsedRealtime();
        if (resultExpiresAt > now) iv = Math.min(iv, resultExpiresAt - now);
        nextRefreshAt = iv > 0 ? now + iv : 0L;
        if (iv > 0 && appearanceAttached && getWindowVisibility() == VISIBLE) {
            AndroidUtilities.runOnUIThread(autoRefresh, iv);
        }
    }

    protected void markDataUpdated() {
        lastUpdateMs = System.currentTimeMillis();
    }

    protected final void markTimedResult(long receivedAt) {
        long expiresAt = receivedAt + getRefreshInterval();
        if (expiresAt == resultExpiresAt) return;
        resultExpiresAt = expiresAt;
        scheduleNext();
    }

    protected boolean isRefreshDue() {
        if (resultExpiresAt != 0) return android.os.SystemClock.elapsedRealtime() >= resultExpiresAt;
        long iv = getRefreshInterval();
        return iv <= 0 || System.currentTimeMillis() - lastUpdateMs >= iv;
    }

    public void startLoading() {
        if (loading) return;
        loading = true;
        loadingDrawn = false;
        if (loadingDrawable == null) {
            loadingDrawable = new LoadingDrawable(resourcesProvider);
            loadingDrawable.setCallback(this);
            loadingDrawable.setGradientScale(2.0f);
            loadingDrawable.setRadii(AndroidUtilities.dp(CORNER_RADIUS_DP));
            updateLoadingColors();
        }
        loadingDrawable.reset();
        loadingDrawable.resetDisappear();
        loadingDrawable.setAlpha(255);
        invalidate();
    }

    public void stopLoading() {
        if (!loading) return;
        loading = false;
        if (loadingDrawable != null) {
            if (loadingDrawn) loadingDrawable.disappear();
            invalidate();
        }
    }

    public boolean isLoading() {
        return loading;
    }

    protected void updateLoadingColors() {
        if (loadingDrawable != null) {
            int color = currentContentColor();
            loadingDrawable.setColors(
                    Theme.multAlpha(color, 0.1f),
                    Theme.multAlpha(color, 0.3f));
        }
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        if (hasPendingDataMotion()) {
            if (canPresentData()) {
                advanceDataMotion(dataMotionScale());
                if (hasPendingDataMotion()) postInvalidateOnAnimation();
            } else {
                holdDataMotion();
            }
        }
        super.dispatchDraw(canvas);
        CharSequence displayed = textView.getDrawable().getText();
        if (displayed != presentedText && textView.getAlpha() > 0f && isDataVisible()) {
            presentedText = displayed;
        }
        LoadingDrawable ld = loadingDrawable;
        if (!inlineFolderStyle && ld != null && (loading || ld.isDisappearing()) && !ld.isDisappeared()
                && dataMotionEnabled() && isDataVisible()) {
            loadingDrawn = loading;
            setSurfaceBounds(loadingRect, inlineFolderStyle,
                    content.getLeft(), content.getTop(), content.getRight(), content.getBottom());
            ld.setBounds(loadingRect);
            ld.draw(canvas);
            invalidate();
        }
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return who == loadingDrawable || super.verifyDrawable(who);
    }

    private static final class ChipTextView extends AnimatedTextView {
        private int textWidthLimit;
        private int lastAvailableWidth = -1;
        private boolean fitTextToChip;
        ChipTextView(Context c, boolean splitByWords, boolean preserveIndex, boolean startFromEnd) {
            super(c, splitByWords, preserveIndex, startFromEnd);
        }

        @Override
        public void setMaxWidth(int width) {
            super.setMaxWidth(width);
            if (textWidthLimit != width) {
                textWidthLimit = width;
                requestLayout();
                invalidate();
            }
        }
        @Override
        public void requestLayout() {
            if (getVisibility() == GONE || !isShown()) {
                forceLayout();
                ViewParent parent = getParent();
                while (parent instanceof View && !(parent instanceof InfoCardStripView)) {
                    ((View) parent).forceLayout();
                    parent = parent.getParent();
                }
                return;
            }
            super.requestLayout();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            lastAvailableWidth = -1;
            if (adaptWidth && View.MeasureSpec.getMode(widthMeasureSpec) == View.MeasureSpec.AT_MOST) {
                int avail = View.MeasureSpec.getSize(widthMeasureSpec);
                if (textWidthLimit > 0) avail = Math.min(avail, textWidthLimit);
                lastAvailableWidth = avail;
                setMeasuredDimension(animatedWidth(avail), getMeasuredHeight());
            }
        }
        private int animatedWidth(int available) {
            int padding = getPaddingLeft() + getPaddingRight();
            int want = padding + (int) Math.ceil(getDrawable().getCurrentWidth(Math.max(0, available - padding)));
            return Math.min(want, available);
        }
        @Override
        protected void onDraw(Canvas canvas) {
            float naturalWidth = getDrawable().getCurrentWidth();
            float scale = fitTextToChip && naturalWidth > getMeasuredWidth()
                    ? Math.max(10f / 13f, getMeasuredWidth() / naturalWidth) : 1f;
            if (scale >= 1f) {
                super.onDraw(canvas);
                return;
            }
            int save = canvas.save();
            canvas.scale(scale, scale, 0f, getMeasuredHeight() / 2f);
            getDrawable().setBounds(0, 0, (int) Math.ceil(getMeasuredWidth() / scale), getMeasuredHeight());
            getDrawable().draw(canvas);
            canvas.restoreToCount(save);
        }
        void requestAnimatedWidthLayout() {
            if (lastAvailableWidth < 0 || animatedWidth(lastAvailableWidth) != getMeasuredWidth()) {
                requestLayout();
            }
        }
    }

    private static float getBrandedGlassOpacity(boolean dark) {
        return dark ? .78f : .90f;
    }
    private static final class CardBackground extends Drawable implements Drawable.Callback {
        private float brandedGlassOpacity = .90f;
        private BlurredBackgroundDrawable glass;
        private float cornerRadius = AndroidUtilities.dp(CORNER_RADIUS_DP);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF surfaceRect = new RectF();
        private boolean inlineFolderStyle;
        private int shellColorAlpha;
        private int drawableAlpha = 255;
        private int topColor, bottomColor;
        private float brandFraction = 1f;
        private BlurredBackgroundProvider panelGlass;
        private BlurredBackgroundProviderBuilder mixedGlass;

        CardBackground(int top, int bottom) {
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(AndroidUtilities.dp(1));
            shellPaint.setStyle(Paint.Style.STROKE);
            shellPaint.setStrokeWidth(AndroidUtilities.dpf2(.5f));
            float h = AndroidUtilities.dp(CHIP_HEIGHT_DP);
            strokePaint.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{0x4DFFFFFF, 0x00000000, 0x1AFFFFFF}, new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            setColors(top, bottom);
        }

        void updateGlassColors(Theme.ResourcesProvider resources) {
            if (panelGlass == null) panelGlass = BlurredBackgroundProviderImpl.topPanel(resources);
            if (inlineFolderStyle || brandFraction == 0f) {
                glass.setColorProvider(panelGlass);
                return;
            }
            if (mixedGlass == null) {
                mixedGlass = new BlurredBackgroundProviderBuilder(resources)
                        .setBackgroundColor((r, dark) -> {
                            int tint = Theme.multAlpha(ColorUtils.blendARGB(topColor, bottomColor, .5f), brandedGlassOpacity);
                            return brandFraction == 1f ? tint : ColorUtils.blendARGB(panelGlass.getBackgroundColor(), tint, brandFraction);
                        })
                        .setStrokeColorTop((r, dark) -> ColorUtils.blendARGB(panelGlass.getStrokeColorTop(),
                                dark ? 0x35FFFFFF : 0x55FFFFFF, brandFraction))
                        .setStrokeColorBottom((r, dark) -> ColorUtils.blendARGB(panelGlass.getStrokeColorBottom(),
                                dark ? 0x18FFFFFF : 0x18000000, brandFraction))
                        .setShadowColor((r, dark) -> Theme.multAlpha(panelGlass.getShadowColor(), 1f - brandFraction));
            }
            float stroke = AndroidUtilities.dpf2(.5f);
            mixedGlass.setStrokeWidth(AndroidUtilities.lerp(panelGlass.getStrokeWidthTop(), stroke, brandFraction),
                    AndroidUtilities.lerp(panelGlass.getStrokeWidthBottom(), stroke, brandFraction));
            float panel = 1f - brandFraction;
            mixedGlass.setShadowLayer(panel * panelGlass.getShadowRadius(), panel * panelGlass.getShadowDx(),
                    panel * panelGlass.getShadowDy());
            glass.setColorProvider(mixedGlass);
        }
        void setShellColor(int color) {
            shellColorAlpha = color >>> 24;
            shellPaint.setColor(color);
            shellPaint.setAlpha(Math.round(shellColorAlpha * drawableAlpha / 255f));
            invalidateSelf();
        }
        void setCornerRadius(float radius) {
            if (cornerRadius == radius) return;
            cornerRadius = radius;
            if (glass != null) glass.setRadius(radius);
            invalidateSelf();
        }

        void setColors(int top, int bottom) {
            if (fillPaint.getShader() != null && topColor == top && bottomColor == bottom) return;
            this.topColor = top;
            this.bottomColor = bottom;
            float h = AndroidUtilities.dp(CHIP_HEIGHT_DP);
            fillPaint.setShader(new LinearGradient(0, 0, 0, h, top, bottom, Shader.TileMode.CLAMP));
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (inlineFolderStyle) {
                drawInline(canvas, bounds);
                return;
            }
            if (glass != null && canvas.isHardwareAccelerated()) {
                glass.setBounds(bounds);
                glass.draw(canvas);
                if (brandFraction > 0f) {
                    int oldAlpha = fillPaint.getAlpha();
                    fillPaint.setAlpha(Math.round(oldAlpha * .18f * brandFraction));
                    canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom,
                            cornerRadius, cornerRadius, fillPaint);
                    fillPaint.setAlpha(oldAlpha);
                }
                return;
            }
            float r = cornerRadius;
            RectF rf = AndroidUtilities.rectTmp;
            rf.set(bounds);
            canvas.drawRoundRect(rf, r, r, fillPaint);
            if (brandFraction == 0f) return;
            Theme.ThemeInfo active = Theme.getActiveTheme();
            if (!Theme.isCurrentThemeDark() || (active != null && active.isMonet())) return;
            float sw = AndroidUtilities.dp(1);
            strokePaint.setAlpha(Math.round(drawableAlpha * brandFraction));
            strokePaint.setStrokeWidth(sw);
            float half = sw / 2f;
            rf.inset(half, half);
            canvas.drawRoundRect(rf, r, r, strokePaint);
        }
        private void drawInline(Canvas canvas, Rect bounds) {
            boolean liveGlass = glass != null && canvas.isHardwareAccelerated()
                    && BlurredBackgroundDrawableViewFactory.isLiquidGlassEnabled();
            if (glass != null) {
                glass.setBounds(bounds);
                glass.draw(canvas);
            } else {
                surfaceRect.set(bounds);
                float half = shellPaint.getStrokeWidth() / 2f;
                surfaceRect.inset(half, half);
                canvas.drawRoundRect(surfaceRect, cornerRadius, cornerRadius, shellPaint);
            }
            setSurfaceBounds(surfaceRect, true, bounds.left, bounds.top, bounds.right, bounds.bottom);
            int save = canvas.save();
            canvas.translate(surfaceRect.left, surfaceRect.top);
            int oldAlpha = fillPaint.getAlpha();
            if (liveGlass) fillPaint.setAlpha(Math.round(oldAlpha * AndroidUtilities.lerp(.18f, brandedGlassOpacity, brandFraction)));
            float radius = AndroidUtilities.dp(CORNER_RADIUS_DP);
            canvas.drawRoundRect(0, 0, surfaceRect.width(), surfaceRect.height(), radius, radius, fillPaint);
            fillPaint.setAlpha(oldAlpha);
            canvas.restoreToCount(save);
        }

        @Override
        public void setAlpha(int alpha) {
            drawableAlpha = alpha;
            fillPaint.setAlpha(alpha);
            strokePaint.setAlpha(alpha);
            shellPaint.setAlpha(Math.round(shellColorAlpha * alpha / 255f));
            if (glass != null) glass.setAlpha(alpha);
        }

        @Override
        public void invalidateDrawable(Drawable who) { invalidateSelf(); }
        @Override
        public void scheduleDrawable(Drawable who, Runnable what, long when) { scheduleSelf(what, when); }
        @Override
        public void unscheduleDrawable(Drawable who, Runnable what) { unscheduleSelf(what); }
        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fillPaint.setColorFilter(colorFilter);
            strokePaint.setColorFilter(colorFilter);
            shellPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
