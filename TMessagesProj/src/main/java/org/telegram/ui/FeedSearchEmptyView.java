/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.view.View;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.StickerEmptyView;

import static org.telegram.messenger.AndroidUtilities.dp;

final class FeedSearchEmptyView extends StickerEmptyView {
    private final FeedSetupLayout setupLayout;
    private boolean setup;
    private boolean viewportActive;
    private SetupDuck duck;

    FeedSearchEmptyView(Context context, View progress, Theme.ResourcesProvider resourcesProvider) {
        super(context, progress, STICKER_TYPE_SEARCH, resourcesProvider);
        setupLayout = new FeedSetupLayout(this, resourcesProvider);
    }

    void setSetup(boolean show) {
        if (setup == show) return;
        setup = show;
        setupLayout.setShown(show);
        stickerView.setClickable(!show);
        stickerView.setImportantForAccessibility(show ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if (show) {
            if (duck == null) {
                BitmapDrawable firstFrame = (BitmapDrawable) getContext().getDrawable(R.drawable.nm_feed_setup_duck_first);
                duck = new SetupDuck(firstFrame);
            }
            if (stickerView.getImageReceiver().getStaticThumb() != null) {
                stickerView.getImageReceiver().stopAnimation();
                stickerView.setImageDrawable(null);
            }
            stickerView.setBackground(duck);
            if (getVisibility() == VISIBLE) showSetupContents();
        } else {
            stickerView.setBackground(null);
            if (getVisibility() == VISIBLE) super.setSticker();
        }
        updatePlayback();
    }

    @Override
    protected void setSticker() {
        if (!setup) super.setSticker();
    }

    @Override
    public void setVisibility(int visibility, boolean animated) {
        boolean entering = setup && visibility == VISIBLE && getVisibility() != VISIBLE;
        super.setVisibility(visibility, !setup && animated);
        if (entering) showSetupContents();
    }

    private void showSetupContents() {
        showProgress(false, false);
        linearLayout.animate().cancel();
        linearLayout.setAlpha(1f);
        linearLayout.setScaleX(1f);
        linearLayout.setScaleY(1f);
        progressView.animate().setListener(null).cancel();
        progressView.setVisibility(GONE);
    }

    void setContentInsets(int top, int bottom, float regularTranslation) {
        setupLayout.setInsets(top, bottom, regularTranslation);
    }

    void setSetupActionText(CharSequence text) {
        setupLayout.setActionText(text);
    }

    void setViewportActive(boolean active) {
        if (viewportActive == active) return;
        viewportActive = active;
        updatePlayback();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updatePlayback();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (duck != null) duck.stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updatePlayback();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updatePlayback();
    }

    private void updatePlayback() {
        if (duck == null) return;
        if (setup && viewportActive && isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE
                && ContentPageMotion.enabled() && LiteMode.isEnabled(LiteMode.FLAGS_ANIMATED_STICKERS)) {
            duck.play();
        } else {
            duck.stop();
        }
    }

    private final class SetupDuck extends BitmapDrawable {
        private RLottieDrawable animation;

        SetupDuck(BitmapDrawable firstFrame) {
            super(FeedSearchEmptyView.this.getResources(), firstFrame.getBitmap());
            setFilterBitmap(true);
        }

        void play() {
            if (animation == null) {
                animation = new RLottieDrawable(R.raw.utyan_empty, dp(130), dp(130));
                animation.setMasterParent(stickerView);
                animation.setAutoRepeat(1);
            }
            animation.start();
        }

        void stop() {
            if (animation != null) animation.stop();
        }

        @Override
        public void draw(Canvas canvas) {
            if (animation != null && animation.hasBitmap()) {
                animation.setBounds(getBounds());
                animation.draw(canvas);
            } else {
                super.draw(canvas);
            }
        }
    }
}
