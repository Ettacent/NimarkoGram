// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import android.view.View;
import androidx.core.view.OneShotPreDrawListener;

final class FeedOpeningGate {
    private final Runnable release;
    private boolean ready, waiting, started;
    private OneShotPreDrawListener nextFrame;

    FeedOpeningGate(Runnable release) { this.release = release; }

    boolean shouldWait(boolean eligible) {
        return waiting = eligible && !ready && !started;
    }

    void pageReady(View child) {
        if (ready) return;
        ready = true;
        if (!waiting || !child.isAttachedToWindow()) return;
        nextFrame = OneShotPreDrawListener.add(child, () -> {
            nextFrame = null;
            if (waiting && !started && child.isAttachedToWindow()) {
                waiting = false;
                release.run();
            }
        });
        child.invalidate();
    }

    void started() {
        waiting = false;
        started = true;
        if (nextFrame != null) {
            nextFrame.removeListener();
            nextFrame = null;
        }
    }

    void reset() {
        started();
        started = ready = false;
    }
}
