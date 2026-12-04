/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import android.view.View;

import java.util.function.Supplier;

import app.nimarkogram.messenger.infocards.InfoCardBackPhysics;
import app.nimarkogram.messenger.infocards.InfoCardBackSwipe.DetailMotion;

public final class InfoCardSystemBack {
    public interface Renderer extends DetailMotion {
        boolean beginSystem(int direction);
        void moveSystem(float translationPx, float touchWindowY, boolean hasProgress);
        void finishSystem(boolean commit);
        void abortSystem();
    }

    private final Object page;
    private Supplier<?> eligiblePage;
    private Renderer renderer;
    private boolean hasTouchY;
    private float touchWindowY;

    static InfoCardSystemBack start(View view, int direction, Supplier<?> eligiblePage, Renderer renderer) {
        Object page = eligiblePage.get();
        if (page == null || view.getWidth() <= 0 || !renderer.beginSystem(direction)) {
            return null;
        }
        return new InfoCardSystemBack(page, eligiblePage, renderer);
    }

    private InfoCardSystemBack(Object page, Supplier<?> eligiblePage, Renderer renderer) {
        this.page = page;
        this.eligiblePage = eligiblePage;
        this.renderer = renderer;
    }

    public void move(float progress, float touchY) {
        if (!isCurrent()) return;
        final boolean hasProgress = progress > 0f;
        if (!hasTouchY) {
            if (!hasProgress) return;
            hasTouchY = true;
            touchWindowY = touchY;
        }
        renderer.moveSystem(InfoCardBackPhysics.predictiveDistance(progress), touchWindowY, hasProgress);
    }

    public void invoke() {
        if (!isCurrent()) return;
        release().finishSystem(true);
    }

    public void cancelFromSystem() {
        if (isCurrent()) release().finishSystem(false);
    }

    public void cancel() {
        if (renderer != null) release().abortSystem();
    }

    private boolean isCurrent() {
        if (renderer == null) return false;
        if (eligiblePage.get() == page) return renderer != null;
        cancel();
        return false;
    }

    private Renderer release() {
        Renderer current = renderer;
        renderer = null;
        eligiblePage = null;
        return current;
    }
}
