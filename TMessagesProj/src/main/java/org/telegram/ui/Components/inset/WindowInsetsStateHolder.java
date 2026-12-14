/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.inset;

import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.ui.ActionBar.AdjustPanLayoutHelper;

import me.vkryl.android.animator.FactorAnimator;
import me.vkryl.android.animator.VariableFloat;
import me.vkryl.android.animator.VariableRect;

public class WindowInsetsStateHolder implements WindowInsetsProvider, WindowInsetsInAppController, WindowAnimatedInsetsProvider.Listener {
    private final FactorAnimator insetsAnimator;
    private final VariableFloat keyboardVisibility = new VariableFloat(0);
    private final VariableRect insetsMaxRect = new VariableRect();
    private final VariableRect insetsImeRect = new VariableRect();
    private final AnimationNotificationsLocker locker = new AnimationNotificationsLocker();

    private final KeyboardState keyboardState = new KeyboardState(this::onKeyboardStateChanged);
    private final Runnable onUpdateListener;

    public WindowInsetsStateHolder(Runnable onUpdateListener) {
        this.onUpdateListener = onUpdateListener;
        this.insetsAnimator = new FactorAnimator(0, new FactorAnimator.Target() {
            @Override
            public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
                if (released) return;
                insetsMaxRect.applyAnimation(factor);
                insetsImeRect.applyAnimation(factor);
                keyboardVisibility.applyAnimation(factor);
                onUpdateListener.run();
            }

            @Override
            public void onFactorChangeFinished(int id, float finalFactor, FactorAnimator callee) {
                if (released) return;
                boolean changed = false;
                if (getAnimatedImeBottomInset() == 0 && inAppKeyboardState == IN_APP_IME_STATE_HIDE_AFTER_ANIMATION_END || inAppKeyboardState == IN_APP_IME_STATE_HIDE_AFTER_KEYBOARD_OPEN) {
                    inAppKeyboardState = IN_APP_IME_STATE_HIDDEN;
                    changed = true;
                }
                if (finalFactor == 1f) {
                    if (inAppKeyboardViewHeight != inAppKeyboardHeight) {
                        inAppKeyboardViewHeight = inAppKeyboardHeight;
                        changed = true;
                    }
                }
                if (changed) {
                    onUpdateListener.run();
                }
                checkAnimationsLocker();
            }
        }, AdjustPanLayoutHelper.keyboardInterpolator, AdjustPanLayoutHelper.keyboardDuration);
    }

    private boolean released;

    public final void release() {
        if (released) return;
        released = true;
        if (animatedInsetsProvider != null) animatedInsetsProvider.unsubscribeFromWindowInsetsAnimation(this);
        if (pendingFinalInsets != null && animatedInsetsProviderTarget != null) {
            animatedInsetsProviderTarget.removeCallbacks(pendingFinalInsets);
        }
        pendingFinalInsets = null;
        animatedInsetsProvider = null;
        animatedInsetsProviderTarget = null;
        AndroidUtilities.cancelRunOnUIThread(closeInAppKeyboard);
        keyboardState.setKeyboardVisibility(false, true, false);
        insetsAnimator.cancel();
        if (locked) {
            locked = false;
            locker.unlock();
        }
        lastInsets = null;
    }

    private boolean locked;

    private void checkAnimationsLocker() {
        if (released) return;
        final boolean animating = insetsAnimator.isAnimating();
        if (!locked && animating) {
            locked = true;
            locker.lock();
        }
        if (locked && !animating) {
            locked = false;
            locker.unlock();
        }
    }

    private void onKeyboardStateChanged(KeyboardState.State state) {
        if (released) return;
        if (state == KeyboardState.State.STATE_FULLY_VISIBLE && (inAppKeyboardState == IN_APP_IME_STATE_HIDE_AFTER_ANIMATION_END || inAppKeyboardState == IN_APP_IME_STATE_HIDE_AFTER_KEYBOARD_OPEN)) {
            inAppKeyboardState = IN_APP_IME_STATE_HIDDEN;
        }

        onUpdateListener.run();
    }

    private WindowInsetsCompat lastInsets;

    public void setInsets(@Nullable WindowInsetsCompat insets) {
        setInsets(insets, lastInsets != null);
    }

    public float getHolderAnimatedImeBottomInset() {
        return insetsImeRect.getBottom();
    }

    public boolean isSystemImeAnimating() {
        return animatedInsetsProvider != null && animatedInsetsProvider.hasActiveAnimations();
    }

    public float getSystemAnimatedImeBottomInset() {
        return animatedImeInset;
    }

    public boolean isAnimating() {
        return insetsAnimator.isAnimating();
    }

    public void setInsetsWithoutAnimation(@Nullable WindowInsetsCompat insets) {
        setInsets(insets, false);
    }

    @Nullable
    protected WindowInsetsCompat filterInsets(@Nullable WindowInsetsCompat insets) {
        return insets;
    }
    private void setInsets(@Nullable WindowInsetsCompat insets, boolean animated) {
        if (released) return;
        insets = filterInsets(insets);
        this.lastInsets = insets;

        final int insetsType = org.telegram.messenger.WindowInsetsCompatibility.systemBars() | WindowInsetsCompat.Type.displayCutout();
        final Insets systemInsets = insets != null ? Insets.max(
            insets.getInsets(insetsType),
            insets.getInsetsIgnoringVisibility(insetsType)
        ) : Insets.NONE;
        final Insets imeInsets = insets != null ? insets.getInsets(WindowInsetsCompat.Type.ime()) : Insets.NONE;

        final KeyboardState.State oldKeyboardState = keyboardState.getState();
        final KeyboardState.State newKeyboardState = keyboardState.setKeyboardVisibility(imeInsets.bottom > 0, !animated, false);

        if (inAppKeyboardState == IN_APP_IME_STATE_HIDE_AFTER_ANIMATION_END) {
            inAppKeyboardHeight = 0;
        }
        if (inAppKeyboardState == IN_APP_IME_STATE_HIDE_AFTER_KEYBOARD_OPEN && imeInsets.bottom > 0) {
            inAppKeyboardHeight = 0;
        }

        final Insets inAppInsets = Insets.of(0, 0, 0, inAppKeyboardHeight);
        final Insets inputInsets = Insets.max(imeInsets, inAppInsets);
        final Insets maxInsets = Insets.max(systemInsets, inputInsets);

        if (animated) {
            final boolean changed = keyboardVisibility.differs(inputInsets.bottom > 0 ? 1f : 0f)
                || insetsMaxRect.differs(maxInsets.left, maxInsets.top, maxInsets.right, maxInsets.bottom)
                || insetsImeRect.differs(inputInsets.left, inputInsets.top, inputInsets.right, inputInsets.bottom);

            if (changed) {
                insetsAnimator.cancel();
                keyboardVisibility.finishAnimation(false);
                insetsMaxRect.finishAnimation(false);
                insetsImeRect.finishAnimation(false);

                keyboardVisibility.setTo(inputInsets.bottom > 0 ? 1f : 0f);
                insetsMaxRect.setTo(maxInsets.left, maxInsets.top, maxInsets.right, maxInsets.bottom);
                insetsImeRect.setTo(inputInsets.left, inputInsets.top, inputInsets.right, inputInsets.bottom);

                insetsAnimator.forceFactor(0);
                insetsAnimator.animateTo(1);
            } else {
                if (oldKeyboardState != newKeyboardState) {
                    onUpdateListener.run();
                }
            }
        } else {
            insetsAnimator.cancel();

            keyboardVisibility.set(inputInsets.bottom > 0 ? 1 : 0);
            insetsMaxRect.set(maxInsets.left, maxInsets.top, maxInsets.right, maxInsets.bottom);
            insetsImeRect.set(inputInsets.left, inputInsets.top, inputInsets.right, inputInsets.bottom);
            onUpdateListener.run();
        }

        checkAnimationsLocker();
    }



    @Override
    public boolean inAppViewIsVisible() {
        return inAppKeyboardState != IN_APP_IME_STATE_HIDDEN;
    }

    @Override
    public int getInAppKeyboardRecommendedViewHeight() {
        return inAppKeyboardViewHeight;
    }


    @Override
    public int getCurrentNavigationBarInset() {
        return lastInsets != null ?
            lastInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom : 0;
    }

    @Override
    public Insets getInsets(int type) {
        return lastInsets != null ? lastInsets.getInsets(type) : Insets.NONE;
    }

    @Override
    public float getAnimatedMaxBottomInset() {
        if (usesAnimatedInsets()) {
            return Math.max(animatedImeInset, insetsMaxRect.getBottom());
        }

        return insetsMaxRect.getBottom();
    }

    @Override
    public int getCurrentMaxBottomInset() {
        if (usesAnimatedInsets()) {
            return Math.max(animatedImeInset, Math.max(getInsets(WindowInsetsCompat.Type.ime() | org.telegram.messenger.WindowInsetsCompatibility.systemBars()).bottom, inAppKeyboardHeight));
        }

        return Math.max(getInsets(WindowInsetsCompat.Type.ime() | org.telegram.messenger.WindowInsetsCompatibility.systemBars()).bottom, inAppKeyboardHeight);
    }

    @Override
    public float getAnimatedImeBottomInset() {
        if (usesAnimatedInsets()) {
            return Math.max(animatedImeInset, insetsImeRect.getBottom());
        }

        return insetsImeRect.getBottom();
    }

    @Override
    public float getAnimatedKeyboardVisibility() {
        return keyboardVisibility.get();
    }



    private static final int IN_APP_IME_STATE_VISIBLE = 0;
    private static final int IN_APP_IME_STATE_HIDDEN = 1;
    private static final int IN_APP_IME_STATE_HIDE_AFTER_ANIMATION_END = 2; // wait when insets animate to zero
    private static final int IN_APP_IME_STATE_HIDE_AFTER_KEYBOARD_OPEN = 3; // wait keyboard fully visible

    private int inAppKeyboardState = IN_APP_IME_STATE_HIDDEN;
    private int inAppKeyboardHeight;
    private int inAppKeyboardViewHeight;

    @Override
    public void requestInAppKeyboardHeight(int inAppKeyboardHeight) {
        if (released) return;
        if (this.inAppKeyboardHeight != inAppKeyboardHeight || inAppKeyboardState != IN_APP_IME_STATE_VISIBLE) {
            AndroidUtilities.cancelRunOnUIThread(closeInAppKeyboard);

            inAppKeyboardViewHeight = Math.max(this.inAppKeyboardHeight, inAppKeyboardHeight);

            this.inAppKeyboardHeight = inAppKeyboardHeight;
            this.inAppKeyboardState = IN_APP_IME_STATE_VISIBLE;

            setInsets(lastInsets);
        }
    }

    private final Runnable closeInAppKeyboard = () -> {
        if (inAppKeyboardHeight != 0) {
            resetInAppKeyboardHeight(false);
        }
    };

    public int getInAppKeyboardHeight() {
        return inAppKeyboardHeight;
    }

    @Override
    public void resetInAppKeyboardHeight(boolean waitKeyboardOpen) {
        if (released) return;
        if (inAppKeyboardHeight == 0) {
            return;
        }

        AndroidUtilities.cancelRunOnUIThread(closeInAppKeyboard);

        this.inAppKeyboardState = waitKeyboardOpen ?
            IN_APP_IME_STATE_HIDE_AFTER_KEYBOARD_OPEN :
            IN_APP_IME_STATE_HIDE_AFTER_ANIMATION_END;

        setInsets(lastInsets);

        if (waitKeyboardOpen) {
            AndroidUtilities.runOnUIThread(closeInAppKeyboard, 1000);
        }

    }
    
    private @Nullable WindowAnimatedInsetsProvider animatedInsetsProvider;
    private @Nullable View animatedInsetsProviderTarget;
    private int animatedImeInset;
    private @Nullable Runnable pendingFinalInsets;

    public void setupAnimatedInsetsProvider(WindowAnimatedInsetsProvider provider, View target) {
        if (released) return;
        if (animatedInsetsProvider == provider && animatedInsetsProviderTarget == target) {
            return;
        }
        if (animatedInsetsProvider != null && animatedInsetsProvider != provider) {
            animatedInsetsProvider.unsubscribeFromWindowInsetsAnimation(this);
        }
        if (animatedInsetsProviderTarget != null && pendingFinalInsets != null) {
            animatedInsetsProviderTarget.removeCallbacks(pendingFinalInsets);
        }
        pendingFinalInsets = null;
        animatedInsetsProvider = provider;
        animatedInsetsProviderTarget = target;
        animatedImeInset = 0;
        provider.subscribeToWindowInsetsAnimation(this);
    }

    @Override
    public View getAnimatedInsetsTargetView() {
        return animatedInsetsProviderTarget;
    }

    @Override
    public void onAnimatedInsetsChanged(View view, WindowInsetsCompat insets) {
        if (released || view != animatedInsetsProviderTarget) return;
        insets = filterInsets(insets);
        animatedImeInset = insets != null ? insets.getInsets(WindowInsetsCompat.Type.ime()).bottom : 0;
        onUpdateListener.run();
    }

    private boolean usesAnimatedInsets() {
        return animatedInsetsProvider != null && (pendingFinalInsets != null || animatedInsetsProvider.hasActiveAnimations());
    }

    public void reset() {
        AndroidUtilities.cancelRunOnUIThread(closeInAppKeyboard);
        inAppKeyboardState = IN_APP_IME_STATE_HIDDEN;
        inAppKeyboardHeight = 0;
        inAppKeyboardViewHeight = 0;
        animatedImeInset = 0;
        lastInsets = null;
        setInsets(null, false);
    }

    private boolean useLastInsetsOnAnimationEnd;

    public void setUseLastInsetsOnAnimationEnd(boolean value) {
        useLastInsetsOnAnimationEnd = value;
    }

    @Override
    public void onAnimatedInsetsFinished() {
        final View target = animatedInsetsProviderTarget;
        final WindowAnimatedInsetsProvider provider = animatedInsetsProvider;
        if (target == null || provider == null || pendingFinalInsets != null) {
            return;
        }
        final Runnable request = new Runnable() {
            @Override public void run() {
                if (pendingFinalInsets != this) return;
                pendingFinalInsets = null;
                if (!provider.hasActiveAnimations()) {
                    animatedImeInset = 0;
                    setInsets(useLastInsetsOnAnimationEnd ? lastInsets : WindowAnimatedInsetsProvider.calculateWindowInsets(target), false);
                }
            }
        };
        pendingFinalInsets = request;
        target.postOnAnimation(request);
    }
}
