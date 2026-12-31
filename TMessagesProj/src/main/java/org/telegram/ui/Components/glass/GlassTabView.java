/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.glass;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.RawRes;
import androidx.annotation.StringRes;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.icons.IconResources;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DocumentObject;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CounterTextTransition;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.PremiumGradient;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.MainTabsLayout;

import me.vkryl.android.AnimatorUtils;
import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

public class GlassTabView extends FrameLayout implements MainTabsLayout.Tab, FactorAnimator.Target, Theme.Colorable {
    private final TextView textView;
    private TextView newsLabel;
    private final RLottieImageView imageView;
    private BackupImageView backupImageView;
    private Theme.ResourcesProvider resourcesProvider;
    private final Path counterClipPath = new Path();
    private final Paint paintCounterBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AnimatedTextView.AnimatedTextDrawable counter;

    private static final int ANIMATOR_ID_IS_SELECTED = 0;
    private static final int ANIMATOR_ID_COUNTER_VISIBLE = 1;
    private static final int ANIMATOR_ID_COUNTER_ERROR = 2;
    private static final int ANIMATOR_ID_SELECTOR = 3;

    private final BoolAnimator isSelectedAnimator = new BoolAnimator(ANIMATOR_ID_IS_SELECTED, this, AnimatorUtils.DECELERATE_INTERPOLATOR, 320);
    private final FactorAnimator selectorAnimator = new FactorAnimator(ANIMATOR_ID_SELECTOR, this, AnimatorUtils.DECELERATE_INTERPOLATOR, 320, 0f);
    private final BoolAnimator isHasCounterAnimator = new BoolAnimator(ANIMATOR_ID_COUNTER_VISIBLE, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private final BoolAnimator isHasCounterErrorAnimator = new BoolAnimator(ANIMATOR_ID_COUNTER_ERROR, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private int colorSelected;
    private int colorSelectedText;
    private int colorDefault;
    private boolean usePremiumCounter;

    private TabAnimation tabAnimation;
    private boolean isMainTab;
    private TLGen_AttachMenuBot tabAnimationBot;

    private final TextPaint defaultTextPaint;
    private android.graphics.Typeface navigationSelectedTypeface;

    public void useNavigationLabel() {
        android.graphics.Typeface face = defaultTextPaint.getTypeface();
        navigationSelectedTypeface = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? android.graphics.Typeface.create(face, 700, false)
                : android.graphics.Typeface.create(face, android.graphics.Typeface.BOLD);
        textView.setPadding(dp(6), 0, dp(6), 0);
        if (newsLabel != null) newsLabel.setPadding(dp(6), 0, dp(6), 0);
    }

    public GlassTabView(@NonNull Context context) {
        super(context);
        setFocusable(true);
        imageView = new RLottieImageView(context);
        imageView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        addView(imageView, LayoutHelper.createFrame(44, 44, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, -6, 0, 0));

        imageView.setColorFilter(new PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN));

        textView = createLabel();
        defaultTextPaint = new TextPaint(textView.getPaint());
        addView(textView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 28.33f, 0, 0));

        counter = new AnimatedTextView.AnimatedTextDrawable();
        counter.setTypeface(AndroidUtilities.bold());
        counter.setCallback(this);
        counter.setGravity(Gravity.CENTER);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(dp(10));
        counter.ignoreRTL = true;
        counter.setOverrideFullWidth(AndroidUtilities.displaySize.x);
    }

    private TextView createLabel() {
        TextView label = new TextView(getContext());
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        label.setSingleLine();
        label.setLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setTypeface(AndroidUtilities.bold());
        label.setGravity(Gravity.CENTER);
        return label;
    }

    public void setSourceLabels(String feed, String news) {
        if (newsLabel == null) {
            newsLabel = createLabel();
            if (navigationSelectedTypeface != null) newsLabel.setPadding(dp(6), 0, dp(6), 0);
            newsLabel.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            textView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            newsLabel.setTypeface(textView.getTypeface());
            newsLabel.setTextColor(textView.getCurrentTextColor());
            newsLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, textView.getTextSize());
            newsLabel.setVisibility(textView.getVisibility());
            newsLabel.setTranslationX(textView.getTranslationX());
            addView(newsLabel, new LayoutParams((LayoutParams) textView.getLayoutParams()));
        }
        if (!TextUtils.equals(textView.getText(), feed)) textView.setText(feed);
        if (!TextUtils.equals(newsLabel.getText(), news)) newsLabel.setText(news);
    }

    public void setSourceLabelProgress(float position) {
        if (newsLabel == null) return;
        float news = MathUtils.clamp(position, 0f, 1f);
        textView.setAlpha(1f - news);
        newsLabel.setAlpha(news);
    }

    private boolean hasVisualWidth;
    private float visualWidth;
    public void setVisualWidth(float width) {
        hasVisualWidth = true;
        if (visualWidth != width) {
            visualWidth = width;
            checkVisualWidth();
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        checkVisualWidth();
    }

    private void checkVisualWidth() {
        if (hasVisualWidth) {
            final float offset = (visualWidth - getMeasuredWidth()) / 2f;
            imageView.setTranslationX(offset);
            textView.setTranslationX(offset);
            if (newsLabel != null) newsLabel.setTranslationX(offset);
            if (backupImageView != null) {
                backupImageView.setTranslationX(offset);
            }
        }
    }

    private static final RectF tmpRectF = new RectF();

    private boolean hasGestureSelectedOverride;
    private boolean skipDrawSelector;

    public void setGestureSelectedOverride(float gestureSelectedOverride, boolean allow) {
        final boolean wasOverridden = hasGestureSelectedOverride;
        this.hasGestureSelectedOverride = allow;
        if (allow) {
            selectorAnimator.forceFactor(MathUtils.clamp(gestureSelectedOverride, 0f, 1f));
        } else if (wasOverridden) {
            updateSelectorTarget(isSelectedAnimator.getValue(), true);
        }
        invalidate();
    }
    private void updateSelectorTarget(boolean selected, boolean animated) {
        if (hasGestureSelectedOverride) return;
        final float target = selected ? 1f : 0f;
        if (!animated) {
            selectorAnimator.forceFactor(target);
        } else if (selectorAnimator.getToFactor() != target) {
            selectorAnimator.animateTo(target);
        }
    }

    public void setSkipDrawSelector(boolean skipDrawSelector) {
        if (this.skipDrawSelector != skipDrawSelector) {
            this.skipDrawSelector = skipDrawSelector;
            invalidate();
        }
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        final boolean skipAnimation = !SharedConfig.animationsEnabled()
                || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled());
        if (skipAnimation) finishPackSelection();
        final float viewWidth = hasVisualWidth ? visualWidth : getWidth();
        final float selectedFactor = selectorAnimator.getFactor();
        if (selectedFactor > 0 && !skipDrawSelector) {
            final float alpha = AnimatorUtils.DECELERATE_INTERPOLATOR.getInterpolation(selectedFactor);

            paintCounterBackground.setColor(Theme.multAlpha(colorSelected, 0.09f * alpha));
            tmpRectF.set(0, 0, viewWidth, getHeight());
            final float r = Math.min(tmpRectF.width(), tmpRectF.height()) / 2f;
            final float s = lerp(0.6f, 1, selectedFactor) * MathUtils.clamp(attachScale, 0, 1);
            canvas.save();
            canvas.scale(s, s, tmpRectF.centerX(), tmpRectF.centerY());
            canvas.drawRoundRect(tmpRectF, r, r, paintCounterBackground);
            canvas.restore();
        }

        final float hasCounter = (usePremiumCounter ? 1f : isHasCounterAnimator.getFloatValue()) * attachScale;
        final boolean saveLayer = hasCounter > 0;
        if (saveLayer) {
            canvas.saveLayer(0, 0, viewWidth, getHeight(), null);
        }

        super.dispatchDraw(canvas);

        if (hasCounter > 0) {
            canvas.save();

            final float gap = dpf2(1.33f);
            final float cy = dpf2(10);
            final float height = dpf2(16);
            final float width = Math.max(height, counter.getCurrentWidth() + dp(8));
            final float center = viewWidth / 2f;
            float cx = center + dpf2(11);
            float badgeScale = 1f;
            if (navigationSelectedTypeface != null || cx + width / 2f + gap > viewWidth) {
                float room = Math.max(0, viewWidth - dp(2));
                badgeScale = Math.min(1f, room / (width + gap * 2f));
                float inset = (width / 2f + gap) * badgeScale + dp(1);
                cx = Math.max(center, Math.min(cx, viewWidth - inset));
            }
            final float rOuter = dpf2(9.333f);
            final float rInner = dpf2(8f);
            tmpRectF.set(
                    cx - width / 2f - gap,
                    cy - height / 2f - gap,
                    cx + width / 2f + gap,
                    cy + height / 2f + gap
            );

            canvas.scale(hasCounter * badgeScale, hasCounter * badgeScale, cx, cy);
            canvas.drawRoundRect(tmpRectF, rOuter, rOuter, Theme.PAINT_CLEAR);
            tmpRectF.inset(gap, gap);

            if (usePremiumCounter) {
                if (premiumStarDrawable == null) {
                    premiumStarDrawable = getContext().getResources().getDrawable(R.drawable.star).mutate();
                }

                PremiumGradient.getInstance().updateMainGradientMatrix(0, 0, dp(96), dp(16), 0, 0);
                canvas.drawRoundRect(tmpRectF, rInner, rInner, PremiumGradient.getInstance().getMainGradientPaint());
                int x = (int)(cx - dpf2(7f));
                int y = (int)(cy - dpf2(7f));
                premiumStarDrawable.setBounds(x, y, x + dp(14), y + dp(14));
                premiumStarDrawable.draw(canvas);
            } else {
                paintCounterBackground.setColor(ColorUtils.blendARGB(Theme.getColor(Theme.key_telegram_color), Theme.getColor(Theme.key_fill_RedNormal), isHasCounterErrorAnimator.getFloatValue()));
                canvas.drawRoundRect(tmpRectF, rInner, rInner, paintCounterBackground);
                if (counter.isAnimating()) {
                    CounterTextTransition.clipRoundRect(canvas, counterClipPath, tmpRectF, rInner);
                }
                counter.setBounds(tmpRectF);
                counter.draw(canvas);
            }
            canvas.restore();
        }

        if (saveLayer) {
            canvas.restore();
        }
    }

    private Drawable premiumStarDrawable;

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return who == counter || super.verifyDrawable(who);
    }

    @Override
    public void onFactorChangeFinished(int id, float finalFactor, FactorAnimator callee) {
        if (id == ANIMATOR_ID_COUNTER_VISIBLE && finalFactor == 0f && !isHasCounterAnimator.getValue()) {
            counter.setText(null, false);
        }
    }

    public void setCounter(String text, boolean isError, boolean animated) {
        boolean visible = !TextUtils.isEmpty(text);
        if (visible) {
            counter.setText(text, animated && isHasCounterAnimator.getFloatValue() > 0f);
        }
        isHasCounterAnimator.setValue(visible, animated);
        isHasCounterErrorAnimator.setValue(isError, animated);
    }

    public void setPremiumBadge(boolean usePremiumBadge) {
        usePremiumCounter = usePremiumBadge;
    }

    public void setSelected(boolean selected, boolean animated) {
        boolean changed = isSelectedAnimator.getValue() != selected;
        boolean animateSelection = animated && (lastIconReplacement == 0
                || (SharedConfig.animationsEnabled() && isAttachedToWindow()
                && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())));
        isSelectedAnimator.setValue(selected, animateSelection);
        updateSelectorTarget(selected, animateSelection);
        super.setSelected(selected);
        checkPlayAnimation(animateSelection);

        android.graphics.Typeface selectedFace = navigationSelectedTypeface != null
                ? navigationSelectedTypeface : AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_EXTRA_BOLD);
        textView.setTypeface(selected ? selectedFace : AndroidUtilities.bold());
        if (newsLabel != null) newsLabel.setTypeface(textView.getTypeface());
        if (changed && selected && animated) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
    }

    public boolean isTabSelected() {
        return isSelectedAnimator.getValue();
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_IS_SELECTED) {
            applyColors();
        }
        invalidate();
    }

    private boolean needUpdateBackupViewColor;

    private void applyColors() {
        if (packIconDrawable != null) {
            packIconDrawable.setSelectionProgress(tabAnimation != null && tabAnimation.iconStatic == -1
                    && SharedConfig.animationsEnabled() ? isSelectedAnimator.getFloatValue() : 0f);
        }
        final int color = ColorUtils.blendARGB(colorDefault, colorSelected, isSelectedAnimator.getFloatValue());
        final int colorText = ColorUtils.blendARGB(colorDefault, colorSelectedText, isSelectedAnimator.getFloatValue());

        final PorterDuffColorFilter filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
        if (backupImageView != null && needUpdateBackupViewColor) {
            backupImageView.setColorFilter(filter);
            backupImageView.invalidate();
        }
        imageView.setColorFilter(filter);
        textView.setTextColor(colorText);
        if (newsLabel != null) newsLabel.setTextColor(colorText);
    }

    @Override
    public void updateColors() {
        if (colorDefault != Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider) ||
            colorSelected != Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider) ||
            colorSelectedText != Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider)) {
            updateColorsLottie();
        }
    }

    @Override
    public void addColorKeys(java.util.HashSet<Integer> colors) {
        colors.add(Theme.key_glass_tabUnselected);
        colors.add(Theme.key_glass_tabSelected);
        colors.add(Theme.key_glass_tabSelectedText);
    }
    public void updateColorsLottie() {
        colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        applyColors();
        invalidate();
    }

    private boolean lastIsSelected;
    private int lastIconAnimationRaw;
    private long lastBotIconId;
    private boolean iconJumpsWithoutAnimation;
    private boolean iconAtRest;
    private boolean restingSelected;

    private int lastIconReplacement;
    private Resources lastIconReplacementResources;
    private long lastIconReplacementGeneration;
    private int lastIconReplacementDensityDpi;
    private FixedSizeIconDrawable packIconDrawable;
    private void checkPlayAnimation(boolean animated) {
        final boolean isSelected = isSelectedAnimator.getValue();

        if (tabAnimationBot !=  null) {
            boolean animatedIcon = true;
            TLGen_AttachMenuBotIcon icon = MediaDataController.getAnimatedAttachMenuBotIcon(tabAnimationBot, isSelected);
            if (icon == null) {
                icon = MediaDataController.getStaticAttachMenuBotIcon(tabAnimationBot);
                animatedIcon = false;
            }
            if (icon != null && icon.icon != null) {
                TLRPC.Document iconDoc = icon.icon;
                if (lastBotIconId != icon.icon.id) {
                    String filter = "24_24" + (animatedIcon && !animated || true ? "_lastframe" : "");
                    backupImageView.setImage(
                        ImageLocation.getForDocument(iconDoc), filter,
                        ImageLocation.getForDocument(iconDoc), filter,
                        animatedIcon ? null : DocumentObject.getSvgThumb(iconDoc, Theme.key_windowBackgroundGray, 1f),
                        tabAnimationBot
                    );
                    lastBotIconId = iconDoc.id;
                }
            } else {
                backupImageView.clearImage();
            }
            applyColors();
            return;
        }

        if (tabAnimation == null) {
            return;
        }

        final Resources resources = getContext().getResources();
        final int replacementIcon = tabAnimation.getReplacementIcon(resources);
        if (replacementIcon != 0 && resources instanceof IconResources
                && ((IconResources) resources).hasReplacement(replacementIcon)) {
            final long generation = ((IconResources) resources).getReplacementGeneration();
            final int densityDpi = resources.getDisplayMetrics().densityDpi;
            if (lastIconReplacement != replacementIcon || lastIconReplacementResources != resources
                    || lastIconReplacementGeneration != generation
                    || lastIconReplacementDensityDpi != densityDpi) {
                imageView.stopAnimation();
                imageView.clearAnimationDrawable();
                packIconDrawable = new FixedSizeIconDrawable(
                        resources.getDrawable(replacementIcon, getContext().getTheme()).mutate(),
                        (int) Math.ceil(24f * resources.getDisplayMetrics().density),
                        !isMainTab || tabAnimation != TabAnimation.CONTACTS && tabAnimation != TabAnimation.CALLS
                                && tabAnimation != TabAnimation.CHATS && tabAnimation != TabAnimation.NEWS
                                && tabAnimation != TabAnimation.SETTINGS);
                imageView.setImageDrawable(packIconDrawable);
                lastIconReplacement = replacementIcon;
                lastIconReplacementResources = resources;
                lastIconReplacementGeneration = generation;
                lastIconReplacementDensityDpi = densityDpi;
                lastIconAnimationRaw = 0;
                isSelectedAnimator.setValue(isSelected, false);
            }
            if (!animated) {
                isSelectedAnimator.setValue(isSelected, false);
            }
            applyColors();
            return;
        }
        if (lastIconReplacement != 0) {
            packIconDrawable = null;
            lastIconReplacement = 0;
            lastIconReplacementResources = null;
            lastIconReplacementDensityDpi = 0;
            imageView.clearAnimationDrawable();
            lastIconAnimationRaw = 0;
            animated = false;
        }
        if (tabAnimation.iconStatic != -1) {
            imageView.setImageDrawable(resources.getDrawable(tabAnimation.iconStatic, getContext().getTheme()));
            applyColors();
            return;
        }

        if (!animated && iconJumpsWithoutAnimation) {
            showIconStateNow(isSelected);
            return;
        }
        iconAtRest = false;

        final int animationToSet = isSelected ?
            tabAnimation.iconToFilled : tabAnimation.iconToOutline;

        if (tabAnimation.endFrameMid != -1) {
            boolean update = lastIsSelected != isSelected;
            if (lastIconAnimationRaw != animationToSet) {
                lastIconAnimationRaw = animationToSet;
                imageView.setAnimation(animationToSet, 24, 24);
                update = true;
            }

            if (update) {
                final RLottieDrawable drawable = imageView.getAnimatedDrawable();
                if (drawable == null) {
                    return;
                }

                if (isSelected) {
                    drawable.setCustomEndFrame(tabAnimation.endFrameMid);
                    if (drawable.getCurrentFrame() >= tabAnimation.endFrameEnd - 2) {
                        drawable.setCurrentFrame(0, false);
                    }
                    if (drawable.getCurrentFrame() <= tabAnimation.endFrameMid) {
                        drawable.start();
                    } else {
                        drawable.setCurrentFrame(tabAnimation.endFrameMid);
                    }
                } else {
                    if (drawable.getCurrentFrame() >= tabAnimation.endFrameMid - 1) {
                        drawable.setCustomEndFrame(tabAnimation.endFrameEnd - 1);
                        drawable.start();
                    } else {
                        drawable.setCustomEndFrame(0);
                        drawable.setCurrentFrame(0);
                    }
                }
            }
            lastIsSelected = isSelected;
            return;
        }

        if (tabAnimation.iconToFilled != tabAnimation.iconToOutline) {
            if (lastIconAnimationRaw != animationToSet) {
                lastIconAnimationRaw = animationToSet;

                imageView.setAnimation(animationToSet, 24, 24);
                imageView.getAnimatedDrawable().setPlayInDirectionOfCustomEndFrame(false);
                if (animated) {
                    imageView.getAnimatedDrawable().setCurrentFrame(0);
                    imageView.playAnimation();
                } else {
                    imageView.getAnimatedDrawable().setProgress(0.99f);
                }
            }
            return;
        }

        if (imageView.getAnimatedDrawable() == null) {
            imageView.setAnimation(tabAnimation.iconToFilled, 24, 24);
        }

        final RLottieDrawable drawable = imageView.getAnimatedDrawable();
        if (drawable == null) {
            return;
        }

        if (!animated || lastIsSelected != isSelected) {
            lastIsSelected = isSelected;
            final int lastFrame = Math.max(0, drawable.getFramesCount() - 1);
            final int targetFrame = isSelected ? lastFrame : 0;
            drawable.setPlayInDirectionOfCustomEndFrame(true);
            drawable.setCustomEndFrame(targetFrame);
            if (!animated) {
                imageView.stopAnimation();
                drawable.setCurrentFrame(targetFrame);
            } else {
                if (drawable.getCurrentFrame() > lastFrame) {
                    drawable.setCurrentFrame(lastFrame);
                }
                imageView.playAnimation();
            }
        }
    }

    private void showIconStateNow(boolean selected) {
        final RLottieDrawable shown = imageView.getAnimatedDrawable();
        if (iconAtRest && restingSelected == selected && shown != null && !shown.isRunning()) {
            imageView.stopAnimation();
            return;
        }
        final int res = selected ? tabAnimation.iconToFilled : tabAnimation.iconToOutline;
        imageView.clearAnimationDrawable();
        imageView.setAnimation(res, 24, 24);
        imageView.stopAnimation();
        final RLottieDrawable drawable = imageView.getAnimatedDrawable();
        if (drawable != null) {
            final int end = (int) (drawable.getFramesCount() * 0.99f);
            final int frame;
            if (tabAnimation.endFrameMid != -1) {
                frame = selected ? tabAnimation.endFrameMid : 0;
            } else if (tabAnimation.iconToFilled != tabAnimation.iconToOutline) {
                frame = end;
            } else {
                frame = selected ? end : 0;
            }
            drawable.setPlayInDirectionOfCustomEndFrame(false);
            drawable.setCustomEndFrame(frame);
            if (frame > 0) {
                drawable.setCurrentFrame(frame, false);
            }
        }
        lastIconAnimationRaw = res;
        lastIsSelected = selected;
        iconAtRest = true;
        restingSelected = selected;
        applyColors();
    }

    public static GlassTabView createMainTab(Context context, Theme.ResourcesProvider resourcesProvider, TabAnimation tabAnimation, @StringRes int stringRes) {
        GlassTabView tab = new GlassTabView(context);
        tab.isMainTab = true;
        tab.resourcesProvider = resourcesProvider;
        tab.tabAnimation = tabAnimation;
        tab.textView.setText(LocaleController.getString(stringRes));
        tab.setContentDescription(LocaleController.getString(stringRes));
        tab.checkPlayAnimation(false);
        tab.imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    public static GlassTabView createAvatar(Context context, Theme.ResourcesProvider resourcesProvider, int currentAccount, @StringRes int stringRes) {
        GlassTabView tab = new GlassTabView(context);
        tab.textView.setText(LocaleController.getString(stringRes));
        tab.setContentDescription(LocaleController.getString(stringRes));
        tab.imageView.setVisibility(GONE);

        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(UserConfig.getInstance(currentAccount).getClientUserId());
        AvatarDrawable avatarDrawable = new AvatarDrawable(user);

        BackupImageView backupImageView = new BackupImageView(context);
        backupImageView.setForUserOrChat(user, avatarDrawable);
        backupImageView.setRoundRadius(dp(11));
        tab.backupImageView = backupImageView;

        tab.addView(backupImageView, LayoutHelper.createFrame(22, 22, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 5, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    public void updateUserAvatar(int currentAccount) {
        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(UserConfig.getInstance(currentAccount).getClientUserId());
        AvatarDrawable avatarDrawable = new AvatarDrawable(user);
        backupImageView.setForUserOrChat(user, avatarDrawable);
    }

    public static GlassTabView createAttachTab(Context context, Theme.ResourcesProvider resourcesProvider) {
        GlassTabView tab = new GlassTabView(context);

        tab.setClickable(false);
        tab.setFocusable(false);
        tab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.resourcesProvider = resourcesProvider;
        tab.iconJumpsWithoutAnimation = true;
        tab.selfMeasure = true;
        tab.textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tab.textView.setPadding(dp(8), 0, dp(8), 0);
        tab.checkPlayAnimation(false);
        tab.imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    public static GlassTabView createAttachBotTab(Context context, Theme.ResourcesProvider resourcesProvider) {
        GlassTabView tab = new GlassTabView(context);
        tab.setClickable(false);
        tab.setFocusable(false);
        tab.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tab.resourcesProvider = resourcesProvider;
        tab.selfMeasure = true;
        tab.textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tab.textView.setPadding(dp(8), 0, dp(8), 0);
        tab.imageView.setVisibility(GONE);
        tab.checkPlayAnimation(false);
        tab.backupImageView = new BackupImageView(context);
        tab.addView(tab.backupImageView, LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    public BackupImageView getBackupImageView() {
        return backupImageView;
    }

    public static GlassTabView createStaticTab(Context context, Theme.ResourcesProvider resourcesProvider,
                                               @DrawableRes int iconRes, @StringRes int stringRes) {
        return createStaticTab(context, resourcesProvider, iconRes, stringRes,
                app.nimarkogram.messenger.AppConfig.showMainTabsTitle);
    }

    public static GlassTabView createStaticTab(Context context, Theme.ResourcesProvider resourcesProvider,
                                               @DrawableRes int iconRes, @StringRes int stringRes,
                                               boolean showTitle) {
        GlassTabView tab = new GlassTabView(context);
        tab.resourcesProvider = resourcesProvider;
        tab.imageView.setImageResource(iconRes);
        tab.setContentDescription(LocaleController.getString(stringRes));
        if (showTitle) {
            tab.textView.setText(LocaleController.getString(stringRes));
            tab.textView.setVisibility(View.VISIBLE);
            tab.imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        } else {
            tab.textView.setVisibility(View.GONE);
            tab.imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER, 0, 0, 0, 0));
        }
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.imageView.setColorFilter(new PorterDuffColorFilter(tab.colorDefault, PorterDuff.Mode.SRC_IN));
        tab.applyColors();
        return tab;
    }

    public void setIcon(@DrawableRes int iconRes) {
        imageView.setImageResource(iconRes);
    }

    public void setEnabledVisual(boolean enabled) {
        setAlpha(enabled ? 1f : 0.4f);
        invalidate();
    }

    private float organizerTitleProgress = -1f;
    private float organizerNewsProgress = -1f;

    public void configureOrganizerTitle() {
        configureOrganizerLabel(textView);
        if (newsLabel != null) configureOrganizerLabel(newsLabel);
        setTitleVisible(true);
        imageView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (backupImageView != null) {
            backupImageView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            backupImageView.setLayoutParams(LayoutHelper.createFrame(29, 29, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        }
    }

    private static void configureOrganizerLabel(TextView label) {
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setSingleLine(false);
        label.setMaxLines(Integer.MAX_VALUE);
        label.setEllipsize(null);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setPadding(0, 0, 0, 0);
    }

    public void setOrganizerLabelProgress(float title, float news) {
        if (organizerTitleProgress == title && (newsLabel == null || organizerNewsProgress == news)) return;
        organizerTitleProgress = title;
        organizerNewsProgress = news;
        textView.setAlpha(newsLabel == null ? title : title * (1f - news));
        if (newsLabel != null) newsLabel.setAlpha(title * news);
        positionOrganizerIcon();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (organizerTitleProgress >= 0f) positionOrganizerIcon();
    }

    private void positionOrganizerIcon() {
        final boolean avatar = backupImageView != null;
        final View icon = avatar ? backupImageView : imageView;
        final float labeledCenter = dp(avatar ? 5 : 4) + dp(avatar ? 22 : 24) / 2f;
        final float center = lerp(getHeight() / 2f, labeledCenter, organizerTitleProgress);
        icon.setTranslationY(center - (icon.getTop() + icon.getHeight() / 2f));
        if (avatar) {
            final float scale = lerp(1f, (float) dp(22) / dp(29), organizerTitleProgress);
            icon.setScaleX(scale);
            icon.setScaleY(scale);
            backupImageView.setRoundRadius(Math.round(dp(11) / scale));
        }
    }

    private float organizerTextSize(float sp) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics());
    }

    public void setOrganizerTextSize(float sp) {
        float px = organizerTextSize(sp);
        if (textView.getTextSize() == px && (newsLabel == null || newsLabel.getTextSize() == px)) return;
        textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        if (newsLabel != null) newsLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
    }

    public float measureOrganizerTextWidth(float sp, boolean allowWrap) {
        if (scaledTextPaint == null) scaledTextPaint = new TextPaint();
        scaledTextPaint.set(textView.getPaint());
        scaledTextPaint.setTextSize(organizerTextSize(sp));
        if (!allowWrap) return measureLabelWidth(scaledTextPaint);
        float width = longestWord(textView.getText());
        return newsLabel == null ? width : Math.max(width, longestWord(newsLabel.getText()));
    }

    private float longestWord(CharSequence label) {
        float width = 0f;
        int start = 0;
        for (int i = 0; i <= label.length(); i++) {
            if (i == label.length() || Character.isWhitespace(label.charAt(i))) {
                if (start < i) width = Math.max(width, scaledTextPaint.measureText(label, start, i));
                start = i + 1;
            }
        }
        return width;
    }

    public int measureOrganizerTitleBottom(int width) {
        final int primaryBottom = measureOrganizerLabelBottom(textView, width);
        return newsLabel == null ? primaryBottom : Math.max(primaryBottom, measureOrganizerLabelBottom(newsLabel, width));
    }

    private int measureOrganizerLabelBottom(TextView label, int width) {
        if (label.getVisibility() != VISIBLE) return 0;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) label.getLayoutParams();
        int available = Math.max(0, width - lp.leftMargin - lp.rightMargin);
        label.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        return lp.topMargin + label.getMeasuredHeight() + lp.bottomMargin;
    }

    public void setTitleVisible(boolean visible) {
        textView.setVisibility(visible ? VISIBLE : GONE);
        if (newsLabel != null) newsLabel.setVisibility(textView.getVisibility());
        if (imageView.getVisibility() != GONE) {
            if (visible) {
                imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
            } else {
                imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER, 0, 0, 0, 0));
            }
        }
        if (backupImageView != null) {
            if (visible) {
                backupImageView.setLayoutParams(LayoutHelper.createFrame(22, 22, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 5, 0, 0));
            } else {

                backupImageView.setLayoutParams(LayoutHelper.createFrame(29, 29, Gravity.CENTER, 0, 0, 0, 0));
            }
        }
        requestLayout();
    }

    private boolean selfMeasure;
    private int additionalWidth;

    public void setAdditionalWidth(int additionalWidth) {
        this.additionalWidth = additionalWidth;
        this.selfMeasure = true;
    }

    public void setStaticIcon(@DrawableRes int drawableRes) {
        imageView.clearAnimationDrawable();
        imageView.setImageResource(drawableRes);
    }

    public float measureAttachTabWidth() {
        final float textWidth = measureTextWidth();
        final float padding = lerp(dpf2(16), dp(8), MathUtils.clamp((textWidth - dp(40)) / dp(16), 0, 1));
        return Math.min(dp(84), (int) (textWidth + padding * 2));
    }

    public float attachScale = 1;
    public void setAttachScale(float scale) {
        textView.setScaleX(scale);
        textView.setScaleY(scale);
        imageView.setScaleX(scale);
        imageView.setScaleY(scale);
        if (backupImageView != null) {
            backupImageView.setScaleX(scale);
            backupImageView.setScaleY(scale);
        }
        attachScale = scale;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (selfMeasure) {
            final int width = (int) (measureAttachTabWidth()) + additionalWidth;
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec);
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    @Override
    public float measureTextWidth() {
        return measureLabelWidth(defaultTextPaint);
    }

    private float measureLabelWidth(TextPaint paint) {
        float width = paint.measureText(textView.getText().toString());
        return newsLabel == null ? width : Math.max(width, paint.measureText(newsLabel.getText().toString()));
    }

    private TextPaint scaledTextPaint;

    @Override
    public float measureTextWidth(float textSizeDp) {
        if (scaledTextPaint == null) {
            scaledTextPaint = new TextPaint(defaultTextPaint);
        }
        if (navigationSelectedTypeface != null) {
            if (textView.getVisibility() == GONE) return 0f;
            scaledTextPaint.setTextSize(textSizeDp * getResources().getDisplayMetrics().density);
            scaledTextPaint.setTypeface(defaultTextPaint.getTypeface());
            float normal = measureLabelWidth(scaledTextPaint);
            scaledTextPaint.setTypeface(navigationSelectedTypeface);
            return Math.max(normal, measureLabelWidth(scaledTextPaint));
        }
        scaledTextPaint.setTextSize(dp(textSizeDp));
        return measureLabelWidth(scaledTextPaint);
    }

    @Override
    public void setTextSizeDp(float textSizeDp) {
        final float px = navigationSelectedTypeface != null
                ? textSizeDp * getResources().getDisplayMetrics().density : dp(textSizeDp);
        if (textView.getTextSize() != px) {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSizeDp);
            if (newsLabel != null) newsLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSizeDp);
            defaultTextPaint.setTextSize(px);
        }
    }

    private enum TabAnimationType {
        LOTTIE,
        STATIC
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        Resources resources = getContext().getResources();
        if (tabAnimation != null && (packIconDrawable != null || (resources instanceof IconResources
                && tabAnimation.getReplacementIcon(resources) != 0
                && ((IconResources) resources).hasReplacement(tabAnimation.getReplacementIcon(resources))))) {
            checkPlayAnimation(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (labelChange != null) clearLabelTransition();
        finishPackSelection();
        super.onDetachedFromWindow();
    }

    private void finishPackSelection() {
        if (packIconDrawable != null) {
            isSelectedAnimator.setValue(isSelectedAnimator.getValue(), false);
            updateSelectorTarget(isSelectedAnimator.getValue(), false);
            packIconDrawable.setSelectionProgress(0f);
        }
    }

    private static final class FixedSizeIconDrawable extends Drawable implements Drawable.Callback {
        private final Drawable icon;
        private final int size;
        private final boolean pulseOnSelection;
        private float selectionProgress;

        private FixedSizeIconDrawable(Drawable icon, int size, boolean pulseOnSelection) {
            this.icon = icon;
            this.size = size;
            this.pulseOnSelection = pulseOnSelection;
            icon.setCallback(this);
        }

        @Override
        public int getIntrinsicWidth() {
            return size;
        }

        @Override
        public int getIntrinsicHeight() {
            return size;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            int width = icon.getIntrinsicWidth();
            int height = icon.getIntrinsicHeight();
            if (width <= 0 || height <= 0) {
                icon.setBounds(bounds);
                return;
            }
            float scale = Math.min((float) bounds.width() / width, (float) bounds.height() / height);
            int fittedWidth = Math.round(width * scale);
            int fittedHeight = Math.round(height * scale);
            int left = bounds.left + (bounds.width() - fittedWidth) / 2;
            int top = bounds.top + (bounds.height() - fittedHeight) / 2;
            icon.setBounds(left, top, left + fittedWidth, top + fittedHeight);
        }

        @Override
        public void draw(Canvas canvas) {
            if (!pulseOnSelection || selectionProgress <= 0f || selectionProgress >= 1f || !SharedConfig.animationsEnabled()
                    || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) {
                icon.draw(canvas);
                return;
            }
            Rect bounds = getBounds();
            int save = canvas.save();
            canvas.clipRect(bounds);
            float motion = (float) Math.sin(Math.PI * selectionProgress);
            float scale = 1f - 0.24f * motion;
            canvas.scale(scale, scale, bounds.exactCenterX(), bounds.exactCenterY());
            icon.draw(canvas);
            canvas.restoreToCount(save);
        }

        private void setSelectionProgress(float progress) {
            selectionProgress = progress;
            invalidateSelf();
        }

        @Override
        public void setAlpha(int alpha) {
            icon.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter filter) {
            icon.setColorFilter(filter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }

        @Override
        public void invalidateDrawable(Drawable who) {
            invalidateSelf();
        }

        @Override
        public void scheduleDrawable(Drawable who, Runnable what, long when) {
            scheduleSelf(what, when);
        }

        @Override
        public void unscheduleDrawable(Drawable who, Runnable what) {
            unscheduleSelf(what);
        }
    }

    public enum TabAnimation {
        CONTACTS(R.raw.tab_contacts),
        NEWS(R.raw.tab_news),
        CALLS(R.raw.tab_calls),
        CHATS(R.raw.tab_chats),
        SETTINGS(R.raw.tab_settings),

        CHECKLIST(R.raw.tab_checklist, R.raw.tab_checklist_reverse),
        COLORS(R.raw.tab_colors, R.raw.tab_colors_reverse),
        FILES(R.raw.tab_files, R.raw.tab_files_reverse),
        GALLERY(R.raw.tab_gallery, R.raw.tab_gallery_reverse),
        GIFT(R.raw.tab_gift, R.raw.tab_gift_reverse),
        LOCATION(R.raw.tab_location, R.raw.tab_location_reverse),
        STICKER(R.raw.tab_sticker, R.raw.tab_sticker_reverse),
        EMOJI(R.raw.tab_emoji, R.raw.tab_emoji_reverse),
        MODELS(R.raw.tab_models, R.raw.tab_models_reverse),
        MUSIC(R.raw.tab_music, R.raw.tab_music_reverse),
        POLL(R.raw.tab_poll, R.raw.tab_poll_reverse),
        SYMBOLS(R.raw.tab_symbols, R.raw.tab_symbols_reverse),
        REPLIES(R.raw.tab_reply, R.raw.tab_reply_reverse),
        WALLET(R.raw.tab_wallet, R.raw.tab_wallet_reverse),
        LINK(TabAnimationType.STATIC, R.drawable.tabs_link_24),
        ARTICLE(R.raw.tab_article, R.raw.tab_article_reverse),

        GRAM(R.raw.gram, R.raw.gram_reverse),
        BOOSTS(R.raw.boosts, 25, 49),
        MONETIZATION(R.raw.monetize, 19, 45),
        STORIES_SAVED(R.raw.msg_stories_saved, 20, 40),
        STORIES_ARCHIVE(R.raw.msg_stories_archive),
        @Deprecated FEED(R.raw.tab_news);

        public final @RawRes int iconToFilled;
        public final @RawRes int iconToOutline;
        public final @DrawableRes int iconStatic;
        public final int endFrameMid, endFrameEnd;

        private int getReplacementIcon(Resources resources) {
            if (this == FILES && resources instanceof IconResources
                    && ((IconResources) resources).getAppliedSelection() == AppConfig.ICON_REPLACE_SOLAR) {
                return R.drawable.msg_sendfile;
            }
            switch (this) {
                case CONTACTS: return R.drawable.msg_contacts;
                case CALLS: return R.drawable.msg_calls;
                case CHATS: return R.drawable.msg_discussion;
                case NEWS: return R.drawable.tabs_news_24;
                case SETTINGS: return R.drawable.msg_settings;
                case CHECKLIST: return R.drawable.iv_todo;
                case COLORS: return R.drawable.msg_palette;
                case FILES: return R.drawable.msg_filled_data_files;
                case GALLERY: return R.drawable.msg_photos;
                case GIFT: return R.drawable.menu_gift;
                case LOCATION: return R.drawable.msg_location;
                case STICKER: return R.drawable.msg_sticker;
                case EMOJI: return R.drawable.msg_emoji_smiles;
                case MODELS: return R.drawable.menu_feature_unique;
                case MUSIC: return R.drawable.msg_filled_data_music;
                case POLL: return R.drawable.filled_chatlist_poll;
                case SYMBOLS: return R.drawable.msg_reactions;
                case REPLIES: return R.drawable.menu_quickreply;
                case WALLET: return 0;
                case LINK: return R.drawable.tabs_link_24;
                case ARTICLE: return R.drawable.large_article;
                case BOOSTS: return R.drawable.large_boosts;
                case MONETIZATION: return R.drawable.large_monetize;
                case GRAM: return R.drawable.outline_gram_24;
                default: return 0;
            }
        }
        TabAnimation(int iconRes, int endFrameMid, int endFrameEnd) {
            this.iconToFilled = iconRes;
            this.iconToOutline = iconRes;
            this.endFrameMid = endFrameMid;
            this.endFrameEnd = endFrameEnd;
            this.iconStatic = -1;
        }

        TabAnimation(TabAnimationType type, int icon) {
            if (type == TabAnimationType.LOTTIE) {
                this.iconToFilled = icon;
                this.iconToOutline = icon;
                this.iconStatic = -1;
            } else {
                this.iconStatic = icon;
                this.iconToFilled = -1;
                this.iconToOutline = -1;
            }
            this.endFrameMid = -1;
            this.endFrameEnd = -1;
        }

        TabAnimation(int iconRes) {
            this.iconToFilled = iconRes;
            this.iconToOutline = iconRes;
            this.endFrameMid = -1;
            this.endFrameEnd = -1;
            this.iconStatic = -1;
        }

        TabAnimation(int iconToFilled, int iconToOutline) {
            this.iconToFilled = iconToFilled;
            this.iconToOutline = iconToOutline;
            this.endFrameMid = -1;
            this.endFrameEnd = -1;
            this.iconStatic = -1;
        }
    }

    public void setTabAnimation(TabAnimation animation) {
        tabAnimation = animation;
        tabAnimationBot = null;
        lastIconAnimationRaw = 0;
        lastBotIconId = 0;
        lastIconReplacement = 0;
        lastIconReplacementResources = null;
        lastIconReplacementDensityDpi = 0;
        packIconDrawable = null;
        imageView.stopAnimation();
        iconAtRest = false;
        imageView.clearAnimationDrawable();
        checkPlayAnimation(false);
    }

    private TextView outgoingLabel;
    private ValueAnimator labelChange;

    public String getDisplayedLabel() {
        return textView.getText().toString();
    }

    public void setText(CharSequence text) {
        clearLabelTransition();
        textView.setText(text);
        setContentDescription(text);
    }

    public void setTextAnimated(CharSequence text) {
        if (TextUtils.equals(textView.getText(), text)) return;
        final CharSequence previous = textView.getText();
        final float outgoingAlpha = textView.getAlpha();
        final float incomingAlpha = outgoingLabel != null && TextUtils.equals(outgoingLabel.getText(), text)
                ? outgoingLabel.getAlpha() : 0f;
        clearLabelTransition();
        if (isShown() && isAttachedToWindow() && isLaidOut() && textView.isShown()
                && !TextUtils.isEmpty(previous) && org.telegram.ui.ActionBar.ContentPageMotion.enabled()) {
            outgoingLabel = new TextView(getContext());
            outgoingLabel.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            outgoingLabel.setText(previous);
            outgoingLabel.setGravity(textView.getGravity());
            outgoingLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, textView.getTextSize());
            outgoingLabel.setTypeface(textView.getTypeface());
            outgoingLabel.setTextColor(textView.getCurrentTextColor());
            outgoingLabel.setMaxLines(textView.getMaxLines());
            outgoingLabel.setEllipsize(textView.getEllipsize());
            outgoingLabel.setPadding(textView.getPaddingLeft(), textView.getPaddingTop(),
                    textView.getPaddingRight(), textView.getPaddingBottom());
            outgoingLabel.setTranslationX(textView.getTranslationX());
            outgoingLabel.setAlpha(outgoingAlpha);
            addView(outgoingLabel, indexOfChild(textView), new LayoutParams((LayoutParams) textView.getLayoutParams()));
            labelChange = ValueAnimator.ofFloat(0f, 1f);
            labelChange.setDuration(150);
            labelChange.setInterpolator(org.telegram.ui.Components.CubicBezierInterpolator.EASE_OUT);
            labelChange.addUpdateListener(animation -> {
                if (animation != labelChange) return;
                float progress = (float) animation.getAnimatedValue();
                outgoingLabel.setAlpha(outgoingAlpha * (1f - progress));
                textView.setAlpha(incomingAlpha + (1f - incomingAlpha) * progress);
            });
            labelChange.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (animation == labelChange) clearLabelTransition();
                }
            });
            textView.setAlpha(incomingAlpha);
        }
        textView.setText(text);
        setContentDescription(text);
        if (labelChange != null) labelChange.start();
    }

    private void clearLabelTransition() {
        if (labelChange != null) {
            ValueAnimator previous = labelChange;
            labelChange = null;
            previous.cancel();
        }
        if (outgoingLabel != null) {
            removeView(outgoingLabel);
            outgoingLabel = null;
        }
        textView.setAlpha(1f);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Button");
        final boolean organizer = organizerTitleProgress >= 0f;
        info.setSelected(organizer ? isSelected() : isTabSelected());
        info.setClickable(organizer ? isClickable() : hasOnClickListeners());
    }

    private AvatarDrawable avatarDrawable;

    public void setAttachBot(TLGen_User user, TLGen_AttachMenuBot bot, int currentAccount) {
        if (user == null || bot == null) {
            return;
        }
        tabAnimation = null;
        tabAnimationBot = bot;
        lastIconAnimationRaw = 0;
        lastBotIconId = 0;
        textView.setText(bot.short_name);

        backupImageView.setRoundRadius(0);
        backupImageView.setSize(dp(24), dp(24));
        backupImageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        needUpdateBackupViewColor = true;
        checkPlayAnimation(false);
        applyColors();
        invalidate();
    }

    public void setAttachBotUser(TLGen_User user, int currentAccount) {
        if (user == null) {
            return;
        }
        tabAnimation = null;
        tabAnimationBot = null;
        lastIconAnimationRaw = 0;
        lastBotIconId = 0;

        textView.setText(ContactsController.formatName(user.first_name, user.last_name));
        if (avatarDrawable == null) {
            avatarDrawable = new AvatarDrawable();
        }
        avatarDrawable.setInfo(currentAccount, user);
        backupImageView.setForUserOrChat(user, avatarDrawable);
        backupImageView.setSize(-1, -1);
        backupImageView.setRoundRadius(dp(11.33f));
        backupImageView.setLayoutParams(LayoutHelper.createFrame(22, 22, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 5, 0, 0));
        backupImageView.setColorFilter(null);
        needUpdateBackupViewColor = false;
        invalidate();
    }

    public void onPreBind() {

    }
}
