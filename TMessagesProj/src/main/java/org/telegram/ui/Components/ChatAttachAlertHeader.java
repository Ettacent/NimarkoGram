package org.telegram.ui.Components;

import android.view.View;

import androidx.annotation.NonNull;

import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleActionBar;

public class ChatAttachAlertHeader {

    public interface Listener {
        void onHeaderAlphaChanged(float oldAlpha, float alpha);
    }

    public static final AnimationProperties.FloatProperty<ChatAttachAlertHeader> ALPHA = new AnimationProperties.FloatProperty<ChatAttachAlertHeader>("headerAlpha") {
        @Override
        public void setValue(ChatAttachAlertHeader object, float value) {
            object.setAlpha(value);
        }

        @Override
        public Float get(ChatAttachAlertHeader object) {
            return object.alpha;
        }
    };

    private final ActionBar legacyBar;
    private final SimpleActionBar simpleBar;
    private final Listener listener;

    private float alpha;
    private float halfShown;
    private boolean pinned;
    private boolean available = true;
    private boolean simple = true;
    private float translationY;

    public ChatAttachAlertHeader(@NonNull ActionBar legacyBar, @NonNull SimpleActionBar simpleBar, @NonNull Listener listener) {
        this.legacyBar = legacyBar;
        this.simpleBar = simpleBar;
        this.listener = listener;
        apply();
    }

    public float getAlpha() {
        return alpha;
    }

    public void setAlpha(float alpha) {
        if (this.alpha == alpha) {
            return;
        }
        final float oldAlpha = this.alpha;
        this.alpha = alpha;
        apply();
        listener.onHeaderAlphaChanged(oldAlpha, alpha);
    }

    public void setHalfShown(float halfShown) {
        if (this.halfShown != halfShown) {
            this.halfShown = halfShown;
            apply();
        }
    }

    public boolean isPinned() {
        return pinned;
    }

    public void setPinned(boolean pinned) {
        this.pinned = pinned;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        if (this.available != available) {
            this.available = available;
            apply();
        }
    }

    public boolean isSimple() {
        return simple;
    }

    public void setSimple(boolean simple) {
        if (this.simple != simple) {
            this.simple = simple;
            apply();
        }
    }

    public float getSimpleAlpha() {
        return simple && available ? alpha : 0f;
    }

    public float getTranslationY() {
        return translationY;
    }

    public void setTranslationY(float translationY) {
        if (this.translationY != translationY) {
            this.translationY = translationY;
            legacyBar.setTranslationY(translationY);
            simpleBar.setTranslationY(translationY);
        }
    }

    private void apply() {
        final float legacyAlpha = !simple && available ? alpha : 0f;
        final float simpleAlpha = simple && available ? Math.max(alpha, halfShown) : 0f;
        legacyBar.setAlpha(legacyAlpha);
        legacyBar.setVisibility(legacyAlpha > 0 ? View.VISIBLE : View.INVISIBLE);
        simpleBar.setAlpha(simpleAlpha);
        simpleBar.setVisibility(simpleAlpha > 0 ? View.VISIBLE : View.INVISIBLE);
    }
}
