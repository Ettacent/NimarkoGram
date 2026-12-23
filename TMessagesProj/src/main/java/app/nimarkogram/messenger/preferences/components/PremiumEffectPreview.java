/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.DocumentObject;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.EmojiAnimationsOverlay;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RLottieDrawable;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class PremiumEffectPreview extends SettingsPreview implements NotificationCenter.NotificationCenterDelegate {
    private final int account;
    private final long ownerId;
    private final Sticker sticker;
    private final ImageView placeholder;
    private final RadialProgressView progress;
    private final TextView label;
    private final Runnable timeout = this::onTimeout;
    private final Runnable ready = this::checkReady;
    private boolean loading, loaded, resumed;
    private boolean automaticConsumed;
    private boolean noAutoplay = AppConfig.disablePremStickAutoPlay;
    private boolean noEffect = AppConfig.disablePremStickAnim;
    private int attempts;

    public PremiumEffectPreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout());
        account = owner.getCurrentAccount();
        ownerId = UserConfig.getInstance(account).getClientUserId();
        resumed = !owner.isPaused();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setPadding(dp(10), dp(6), dp(10), dp(6));
        FrameLayout panel = new FrameLayout(context);
        sticker = new Sticker(context);
        panel.addView(sticker, LayoutHelper.createFrame(-1, -2, Gravity.CENTER));
        placeholder = new ImageView(context);
        placeholder.setImageResource(R.drawable.msg_premium_stickers);
        placeholder.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.addView(placeholder, LayoutHelper.createFrame(24, 24, Gravity.CENTER));
        progress = new RadialProgressView(context, owner.getResourceProvider());
        progress.setSize(dp(21));
        progress.setStrokeWidth(2);
        progress.setProgressColorKey(Theme.key_chat_serviceText);
        progress.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.addView(progress, LayoutHelper.createFrame(32, 32, Gravity.CENTER));
        label = new TextView(context);
        label.setGravity(Gravity.CENTER);
        label.setText(getString(R.string.NM_PV_StickerRetry));
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        label.setPadding(dp(12), dp(9), dp(12), dp(9));
        ThemeBind.textColor(label, Theme.key_chat_serviceText, owner.getResourceProvider());
        panel.addView(label, LayoutHelper.createFrame(-2, -2, Gravity.CENTER));
        addView(panel, LayoutHelper.createLinear(-1, -2));
        setOnClickListener(v -> {
            if (!resumed || !sameAccount()) return;
            if (loaded) sticker.onTap();
            else if (!loading) fetch();
        });
        showStatus();
        updateColors();
    }

    private boolean sameAccount() {
        return ownerId != 0 && ownerId == UserConfig.getInstance(account).getClientUserId();
    }

    private void showStatus() {
        boolean retry = isAttachedToWindow() && sameAccount() && !loading && !loaded;
        boolean waiting = loading && !loaded && resumed && sameAccount();
        boolean motion = MessageMenuTelegramPlus.shouldAnimate();
        progress.setVisibility(waiting && motion ? VISIBLE : GONE);
        placeholder.setVisibility(waiting && !motion ? VISIBLE : GONE);
        sticker.updateSize();
        label.setVisibility(retry ? VISIBLE : GONE);
        boolean replay = loaded && !AppConfig.disablePremStickAnim && MessageMenuTelegramPlus.shouldAnimate();
        setClickable(replay || retry);
        setContentDescription(retry ? label.getText() : getString(replay ? R.string.NM_PV_StickerHint : R.string.PremiumPreviewStickers));
    }

    private void fetch() {
        if (!sameAccount()) return;
        attempts = 0;
        loading = true;
        loaded = false;
        showStatus();
        if (bindNext()) return;
        removeCallbacks(timeout);
        postDelayed(timeout, 8000);
        MediaDataController.getInstance(account).preloadPremiumPreviewStickers();
    }

    private boolean bindNext() {
        if (attempts >= 2 || !sameAccount()) return false;
        int available = 0;
        for (TLRPC.Document doc : MediaDataController.getInstance(account).premiumPreviewStickers) {
            if (!MessageObject.isPremiumSticker(doc) || MessageObject.getPremiumStickerAnimation(doc) == null) continue;
            if (available++ != attempts) continue;
            attempts++;
            sticker.setDocument(doc);
            removeCallbacks(timeout);
            postDelayed(timeout, 8000);
            return true;
        }
        return false;
    }

    private void checkReady() {
        if (!loading || !isAttachedToWindow() || !sameAccount()) return;
        if (!sticker.center.hasReadyImage()) return;
        removeCallbacks(timeout);
        loaded = true;
        loading = false;
        showStatus();
        sticker.invalidate();
    }

    private void onTimeout() {
        if (!loading || !isAttachedToWindow()) return;
        checkReady();
        if (!loading || bindNext()) return;
        loading = false;
        sticker.stop();
        sticker.cancelEffectRequest();
        sticker.current = null;
        sticker.center.clearImage();
        showStatus();
    }

    @Override public void didReceivedNotification(int id, int current, Object... args) {
        if (id == NotificationCenter.premiumStickersPreviewLoaded && current == account && sameAccount()
                && isAttachedToWindow() && loading && attempts == 0 && !bindNext()) onTimeout();
    }

    public void refresh(boolean active) {
        resumed = active;
        if (noAutoplay != AppConfig.disablePremStickAutoPlay || noEffect != AppConfig.disablePremStickAnim) {
            noAutoplay = AppConfig.disablePremStickAutoPlay;
            noEffect = AppConfig.disablePremStickAnim;
            automaticConsumed = true;
            if (noEffect) sticker.hideEffect();
        }
        if (!active || !sameAccount()) {
            sticker.stop();
            showStatus();
            return;
        }
        sticker.ensureEffect();
        if (loading) checkReady();
        showStatus();
        sticker.invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (!sameAccount()) setMeasuredDimension(getMeasuredWidth(), resolveSize(0, heightSpec));
    }

    @Override protected boolean allowLocalPreviewTouches() { return true; }

    @Override public void updateColors() {
        super.updateColors();
        if (placeholder != null) placeholder.setColorFilter(Theme.getColor(
                Theme.key_chat_serviceText, fragment.getResourceProvider()));
        if (label != null) label.setBackground(Theme.createRoundRectDrawable(dp(18), Theme.getColor(
                Theme.key_chat_serviceBackground, fragment.getResourceProvider())));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getInstance(account).addObserver(this, NotificationCenter.premiumStickersPreviewLoaded);
        sticker.center.onAttachedToWindow();
        sticker.effect.onAttachedToWindow();
        resumed = !fragment.isPaused();
        fetch();
    }

    @Override protected void onDetachedFromWindow() {
        NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.premiumStickersPreviewLoaded);
        removeCallbacks(timeout);
        removeCallbacks(ready);
        progress.setVisibility(GONE);
        placeholder.setVisibility(GONE);
        sticker.expanded.force(false);
        resumed = loaded = loading = false;
        sticker.stop();
        sticker.cancelEffectRequest();
        sticker.current = null;
        sticker.center.onDetachedFromWindow();
        sticker.effect.onDetachedFromWindow();
        super.onDetachedFromWindow();
    }

    private final class Sticker extends View {
        private final ImageReceiver center = new ImageReceiver(this);
        private final ImageReceiver effect = new ImageReceiver(this);
        private final Rect visible = new Rect();
        private final AnimatedFloat expanded = new AnimatedFloat(this, 0, 220, CubicBezierInterpolator.EASE_OUT);
        private final AnimatedFloat opacity = new AnimatedFloat(this, 0, 170, CubicBezierInterpolator.EASE_BOTH);
        private TLRPC.Document waitingFor;
        private final Runnable expireTap = () -> {
            waitingFor = null;
            if (effect.getLottieAnimation() == null) cancelEffectRequest();
        };
        private final Runnable effectTimeout = this::onEffectTimeout;
        private final Runnable expireEffect = this::stopEffect;
        private boolean dismissing;
        private boolean playSticker, playEffect, playing;
        private TLRPC.Document current;
        private boolean requestedEffect;

        Sticker(Context context) {
            super(context);
            for (ImageReceiver image : new ImageReceiver[]{center, effect}) {
                image.setCurrentAccount(account);
                image.setAllowStartAnimation(false);
                image.setAllowStartLottieAnimation(false);
                image.setAllowDecodeSingleFrame(true);
                image.setAutoRepeat(0);
                image.setUniqKeyPrefix("ng-preview-" + System.identityHashCode(this) + "_");
                image.setDelegate((receiver, set, thumb, cached) -> {
                    if (receiver == effect && set && !thumb) {
                        if (effect.getLottieAnimation() != null) removeCallbacks(effectTimeout);
                        invalidate();
                    }
                    if (loading && set && !thumb && isAttachedToWindow()) {
                        PremiumEffectPreview.this.removeCallbacks(ready);
                        PremiumEffectPreview.this.post(ready);
                    }
                });
            }
        }

        void setDocument(TLRPC.Document doc) {
            stop();
            cancelEffectRequest();
            current = doc;
            center.clearImage();
            center.setImage(ImageLocation.getForDocument(doc), "108_108",
                    DocumentObject.getSvgThumb(doc, Theme.key_windowBackgroundGray, .5f), "webp", doc, 1);
            ensureEffect();
        }

        boolean ensureEffect() {
            if (requestedEffect || current == null || AppConfig.disablePremStickAnim || !MessageMenuTelegramPlus.shouldAnimate()) return false;
            requestedEffect = true;
            postDelayed(effectTimeout, 8000);
            effect.setImage(ImageLocation.getForDocument(MessageObject.getPremiumStickerAnimation(current), current),
                    "140_140", null, null, "tgs", current, 1);
            return true;
        }

        private void cancelEffectRequest() {
            removeCallbacks(effectTimeout);
            requestedEffect = false;
            effect.clearImage();
        }

        private void onEffectTimeout() {
            if (!requestedEffect || effect.getLottieAnimation() != null) return;
            cancelEffectRequest();
            if (waitingFor != null && waitingFor == current && resumed && isShown() && sameAccount()) {
                ensureEffect();
            }
        }

        private void clearTap() {
            removeCallbacks(expireTap);
            waitingFor = null;
        }

        void onTap() {
            if (current == null || !loaded || !resumed || !isShown()
                    || AppConfig.disablePremStickAnim || !MessageMenuTelegramPlus.shouldAnimate()) return;
            if (waitingFor != null || playing || playSticker) return;
            if (effect.getLottieAnimation() == null) {
                waitingFor = current;
                ensureEffect();
                postDelayed(expireTap, 8000);
                return;
            }
            play();
        }

        @Override public void onVisibilityAggregated(boolean visible) {
            super.onVisibilityAggregated(visible);
            if (!visible) stop();
            else invalidate();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility != VISIBLE) stop();
        }

        private void stopEffect() {
            clearTap();
            removeCallbacks(expireEffect);
            playing = playEffect = dismissing = false;
            opacity.force(false);
            effect.setAlpha(1f);
            effect.stopAnimation();
        }

        void stop() {
            playSticker = false;
            center.stopAnimation();
            stopEffect();
        }

        void hideEffect() {
            clearTap();
            playEffect = false;
            if (playing && canTransition()) {
                dismissing = true;
                invalidate();
            } else {
                stopEffect();
            }
        }

        void play() {
            if (!resumed || !loaded || !MessageMenuTelegramPlus.shouldAnimate()
                    || playing || playSticker || center.isAnimationRunning() || center.isLottieRunning()) return;
            playSticker = true;
            playEffect = !AppConfig.disablePremStickAnim && effect.getLottieAnimation() != null;
            invalidate();
        }

        private void restart(ImageReceiver image) {
            RLottieDrawable animation = image.getLottieAnimation();
            if (animation != null) animation.setCurrentFrame(0, true, true);
            image.startAnimation(true);
        }

        private int previewHeight(int width, float fraction) {
            int full = Math.min(dp(142), width / 2);
            int compact = Math.min(dp(44), full);
            return compact + Math.round((full - compact) * fraction);
        }

        void updateSize() {
            if (!resumed || !canTransition()) expanded.force(loaded);
            requestLayout();
            invalidate();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            setMeasuredDimension(width, resolveSize(previewHeight(width, expanded.get()), heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!resumed || !isShown() || !sameAccount() || !getLocalVisibleRect(visible)) {
                stop();
                return;
            }
            float fraction = expanded.set(loaded, !MessageMenuTelegramPlus.shouldAnimate());
            if (getHeight() != previewHeight(getWidth(), fraction)) requestLayout();
            if (!loaded) {
                if (loading && !center.hasReadyImage()) {
                    long now = android.os.SystemClock.uptimeMillis();
                    var lottie = center.getLottieAnimation();
                    if (lottie != null) lottie.updateCurrentFrame(now, true);
                    var video = center.getAnimation();
                    if (video != null) video.updateCurrentFrame(now, true);
                }
                if (loading && center.hasReadyImage()) {
                    PremiumEffectPreview.this.removeCallbacks(ready);
                    PremiumEffectPreview.this.post(ready);
                }
                return;
            }
            float size = getHeight() / EmojiAnimationsOverlay.PREMIUM_EFFECT_SCALE;
            float x = (getWidth() - size) * .5f;
            float y = (getHeight() - size) * .5f;
            center.setImageCoords(x, y, size, size);
            EmojiAnimationsOverlay.positionPremiumEffect(effect, x, y, size, size, true);
            center.draw(canvas);
            if (getHeight() < previewHeight(getWidth(), 1f)) return;
            if (!visible.contains(getWidth() / 2, getHeight() / 2) || !MessageMenuTelegramPlus.shouldAnimate()) {
                if (waitingFor != null || playing || playSticker || center.isAnimationRunning() || center.isLottieRunning()) stop();
                return;
            }
            if (waitingFor != null && waitingFor == current && !AppConfig.disablePremStickAnim
                    && effect.getLottieAnimation() != null && !center.isAnimationRunning() && !center.isLottieRunning()) {
                clearTap();
                play();
            }
            if (!automaticConsumed && (AppConfig.disablePremStickAutoPlay
                    || AppConfig.disablePremStickAnim || effect.getLottieAnimation() != null)) {
                automaticConsumed = true;
                if (!AppConfig.disablePremStickAutoPlay) play();
            }
            if (playSticker) {
                playSticker = false;
                restart(center);
            }
            if (playEffect) {
                playEffect = false;
                opacity.force(true);
                restart(effect);
                playing = effect.isLottieRunning();
                if (playing) {
                    RLottieDrawable animation = effect.getLottieAnimation();
                    postDelayed(expireEffect, Math.max(4000L, animation.getDuration() + 1000L));
                }
            }
            if (playing) {
                RLottieDrawable animation = effect.getLottieAnimation();
                if (animation == null) {
                    stopEffect();
                    return;
                }
                float alpha = opacity.set(!dismissing);
                effect.setAlpha(alpha);
                effect.draw(canvas);
                if (dismissing ? alpha <= 0f : !animation.isRunning()) {
                    stopEffect();
                }
            }
        }
    }
}
