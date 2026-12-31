/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.chat;

import android.graphics.PointF;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

public final class ViewPositionWatcher implements
        ViewTreeObserver.OnPreDrawListener,
        View.OnAttachStateChangeListener {

    public interface OnChangedListener {
        void onPositionChanged(@NonNull View view, @NonNull RectF rectInParent);
    }

    private final View anchorView;
    private ViewTreeObserver vto;
    private boolean listening;

    private static final class ListenerRegistration {
        OnChangedListener listener;
        final TrackedView owner;
        final RectF callbackRect = new RectF();
        boolean hasPosition;

        ListenerRegistration(TrackedView owner, @NonNull OnChangedListener listener) {
            this.owner = owner;
            this.listener = listener;
        }
    }

    private static final class TrackedGeometry {

        final WeakReference<ViewGroup> parent;
        final boolean multiwindow;
        final List<ListenerRegistration> listeners = new ArrayList<>(1);
        final RectF last = new RectF();
        boolean hasLast;
        boolean needsInitialDispatch;

        TrackedGeometry(@NonNull ViewGroup parent, boolean multiwindow) {
            this.parent = new WeakReference<>(parent);
            this.multiwindow = multiwindow;
        }

        void addListener(TrackedView owner, @NonNull OnChangedListener listener) {
            listeners.add(new ListenerRegistration(owner, listener));
            needsInitialDispatch = true;
        }
    }

    private static final class TrackedView extends WeakReference<View> {
        TrackedView(View view) {
            super(view);
        }

        final List<TrackedGeometry> geometries = new ArrayList<>(1);
        View.OnAttachStateChangeListener windowListener;
    }

    private final ArrayList<ListenerRegistration> pending = new ArrayList<>();
    private final WeakHashMap<View, TrackedView> tracked = new WeakHashMap<>();
    private final RectF tmpRect = new RectF();
    private static final int[] tmpCords = new int[2];

    public ViewPositionWatcher(@NonNull View anchorView) {
        this.anchorView = anchorView;
        anchorView.addOnAttachStateChangeListener(this);
        attachIfPossible();
    }

    public void subscribe(@NonNull View view,
                          @NonNull ViewGroup parentView,
                          @NonNull OnChangedListener listener) {
        subscribe(view, parentView, listener, false);
    }

    public void subscribe(@NonNull View view,
                          @NonNull ViewGroup parentView,
                          @NonNull OnChangedListener listener,
                          boolean multiwindow) {
        TrackedView trackedView = tracked.get(view);
        if (trackedView == null) {
            trackedView = new TrackedView(view);
            tracked.put(view, trackedView);
        }

        TrackedGeometry geometry = null;
        for (TrackedGeometry candidate : trackedView.geometries) {
            if (candidate.parent.get() == parentView && candidate.multiwindow == multiwindow) {
                geometry = candidate;
                break;
            }
        }
        if (geometry == null) {
            geometry = new TrackedGeometry(parentView, multiwindow);
            trackedView.geometries.add(geometry);
        }
        geometry.addListener(trackedView, listener);

        ensureListening();

        if (multiwindow) {
            ensureMultiwindowListening(view, trackedView);
        }
    }

    public void unsubscribe(@NonNull View view) {
        TrackedView state = tracked.remove(view);
        if (state != null) state.clear();
        stopMultiwindowListening(view, state);
    }

    public void unsubscribe(@NonNull View view, @NonNull OnChangedListener listener) {
        removeListeners(view, listener);
    }

    private void removeListeners(View view, OnChangedListener listener) {
        TrackedView state = tracked.get(view);
        if (state == null) return;
        boolean multiwindow = false;
        for (int i = state.geometries.size() - 1; i >= 0; i--) {
            TrackedGeometry geometry = state.geometries.get(i);
            if (listener != null || geometry.multiwindow) {
                for (int j = geometry.listeners.size() - 1; j >= 0; j--) {
                    ListenerRegistration registration = geometry.listeners.get(j);
                    if (listener == null || registration.listener == listener) {
                        registration.listener = null;
                        geometry.listeners.remove(j);
                    }
                }
            }
            if (geometry.listeners.isEmpty()) state.geometries.remove(i);
            else multiwindow |= geometry.multiwindow;
        }
        if (state.geometries.isEmpty()) tracked.remove(view);
        if (!multiwindow) stopMultiwindowListening(view, state);
    }

    public void clear() {
        for (Map.Entry<View, TrackedView> entry : tracked.entrySet()) {
            entry.getValue().clear();
            View view = entry.getKey();
            if (view != null) {
                stopMultiwindowListening(view, entry.getValue());
            }
        }
        tracked.clear();
    }

    public void shutdown() {
        detachIfListening();
        anchorView.removeOnAttachStateChangeListener(this);
        clear();
    }

    private void ensureMultiwindowListening(@NonNull View view, @NonNull TrackedView trackedView) {
        if (trackedView.windowListener != null) return;

        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) return;

        observer.addOnPreDrawListener(this);
        trackedView.windowListener = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                if (trackedView.windowListener == this) removeListeners(v, null);
            }
        };
        view.addOnAttachStateChangeListener(trackedView.windowListener);
    }

    private void stopMultiwindowListening(@NonNull View view, TrackedView trackedView) {
        if (trackedView == null || trackedView.windowListener == null) return;

        View.OnAttachStateChangeListener listener = trackedView.windowListener;
        trackedView.windowListener = null;
        view.removeOnAttachStateChangeListener(listener);
        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer != null && observer.isAlive()) {
            observer.removeOnPreDrawListener(this);
        }
    }

    private void attachIfPossible() {
        if (!anchorView.isAttachedToWindow()) return;
        ViewTreeObserver newVto = anchorView.getViewTreeObserver();
        if (newVto != null && newVto.isAlive()) {
            vto = newVto;
            if (!listening) {
                vto.addOnPreDrawListener(this);
                listening = true;
            }
        }
    }

    private void ensureListening() {
        if (!listening) attachIfPossible();
    }

    private void detachIfListening() {
        if (listening && vto != null && vto.isAlive()) {
            vto.removeOnPreDrawListener(this);
        }
        listening = false;
        vto = null;
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View v) {
        attachIfPossible();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View v) {
        if (v == anchorView) {
            detachIfListening();
        }
    }

    @Override
    public boolean onPreDraw() {

        ViewTreeObserver current = anchorView.getViewTreeObserver();
        if (current != vto) {
            detachIfListening();
            attachIfPossible();
        }

        if (tracked.isEmpty() || !pending.isEmpty()) return true;

        try {
            collectChanges();
            for (int i = 0; i < pending.size(); i++) {
                ListenerRegistration registration = pending.get(i);
                View view = registration.owner.get();
                if (view == null || registration.listener == null) continue;
                try {
                    registration.listener.onPositionChanged(view, registration.callbackRect);
                } catch (Throwable ignored) {
                }
            }
        } finally {
            pending.clear();
        }
        return true;
    }

    private void collectChanges() {

        for (Map.Entry<View, TrackedView> e : tracked.entrySet()) {
            View view = e.getKey();
            TrackedView trackedView = e.getValue();
            if (view == null || trackedView == null) continue;

            for (TrackedGeometry geometry : trackedView.geometries) {
                ViewGroup parent = geometry.parent.get();
                if (parent == null) continue;
                if (geometry.multiwindow) {
                    view.getLocationOnScreen(tmpCords);
                    tmpRect.set(tmpCords[0], tmpCords[1], tmpCords[0] + view.getWidth(), tmpCords[1] + view.getHeight());

                    parent.getLocationOnScreen(tmpCords);
                    tmpRect.offset(-tmpCords[0], -tmpCords[1]);
                } else {
                    if (!computeRectInParent(view, parent, tmpRect)) continue;
                }

                final boolean changed = !geometry.hasLast || !tmpRect.equals(geometry.last);
                if (changed) {
                    geometry.last.set(tmpRect);
                    geometry.hasLast = true;
                }
                if (changed || geometry.needsInitialDispatch) {

                    geometry.needsInitialDispatch = false;
                    final int listenerCount = geometry.listeners.size();
                    for (int i = 0; i < listenerCount; i++) {
                        ListenerRegistration registration = geometry.listeners.get(i);
                        if (!changed && registration.hasPosition) continue;

                        registration.callbackRect.set(geometry.last);
                        registration.hasPosition = true;
                        pending.add(registration);
                    }
                }
            }
        }
    }

    public static float computeYCoordinateInParent(@NonNull View view, @NonNull ViewGroup parentView) {
        computeRectInParent(view, parentView, tmpRectF2);
        return tmpRectF2.top;
    }

    public static float computeXCoordinateInParent(@NonNull View view, @NonNull ViewGroup parentView) {
        computeRectInParent(view, parentView, tmpRectF2);
        return tmpRectF2.left;
    }

    private static RectF tmpRectF2 = new RectF();
    public static boolean computeCoordinatesInParent(@NonNull View view,
                                                   @NonNull ViewGroup parentView, PointF out) {
        final boolean result = computeRectInParent(view, parentView, tmpRectF2);
        if (result) {
            out.x = tmpRectF2.left;
            out.y = tmpRectF2.top;
        }

        return result;
    }

    private static final float[] tmpOffset = new float[2];

    private static boolean computeOffsetInRoot(@NonNull View view, @NonNull View root, float[] out) {
        float left = 0f, top = 0f;
        View current = view;
        while (current != root) {
            left += current.getX();
            top += current.getY();
            final ViewParent vp = current.getParent();
            if (!(vp instanceof View)) {
                return false;
            }
            final View parent = (View) vp;
            left -= parent.getScrollX();
            top -= parent.getScrollY();
            current = parent;
        }
        out[0] = left;
        out[1] = top;
        return true;
    }
    public interface GlassSourceCorrection {
        float getGlassSourceCorrectionX();
    }

    public static float glassSourceCorrectionX(View view) {
        if (view instanceof GlassSourceCorrection own) return own.getGlassSourceCorrectionX();
        if (view.getParent() instanceof GlassSourceCorrection parent) return parent.getGlassSourceCorrectionX();
        return 0f;
    }

    public static boolean computeRectInParent(@NonNull View view,
                                               @NonNull View parentView,
                                               @NonNull RectF out) {
        float left = 0f;
        float top = 0f;

        View current = view;
        while (current != null && current != parentView) {
            left += current.getX();
            top  += current.getY();

            ViewParent vp = current.getParent();
            if (!(vp instanceof View)) {
                break;
            }
            View parent = (View) vp;
            left -= parent.getScrollX();
            top  -= parent.getScrollY();

            current = parent;
        }

        if (current != parentView) {

            if (current == null || !computeOffsetInRoot(parentView, current, tmpOffset)) {
            return false;
            }
            left -= tmpOffset[0];
            top -= tmpOffset[1];
        }

        final float l = left;
        final float t = top;
        final float r = l + view.getWidth();
        final float b = t + view.getHeight();
        out.set(l, t, r, b);
        return true;
    }
    private static class ViewOnPreDraw {
        private final View view;
        private final ViewTreeObserver.OnPreDrawListener listener;
        private ViewTreeObserver viewTreeObserver;
        public ViewOnPreDraw(
                @NonNull View view,
                @NonNull ViewTreeObserver.OnPreDrawListener listener
        ) {
            this.view = view;
            this.listener = listener;
            view.addOnAttachStateChangeListener(attachStateChangeListener);
            if (view.isAttachedToWindow()) {
                attach();
            }
        }
        private final View.OnAttachStateChangeListener attachStateChangeListener =
                new View.OnAttachStateChangeListener() {
                    @Override
                    public void onViewAttachedToWindow(@NonNull View v) {
                        attach();
                    }
                    @Override
                    public void onViewDetachedFromWindow(@NonNull View v) {
                        detach();
                    }
                };
        private void attach() {
            ViewTreeObserver observer = view.getViewTreeObserver();
            if (viewTreeObserver == observer) {
                return;
            }
            detach();
            viewTreeObserver = observer;
            if (observer.isAlive()) {
                observer.addOnPreDrawListener(listener);
            }
        }
        private void detach() {
            if (viewTreeObserver == null) {
                return;
            }
            if (viewTreeObserver.isAlive()) {
                viewTreeObserver.removeOnPreDrawListener(listener);
            }
            viewTreeObserver = null;
        }
        public void destroy() {
            detach();
            view.removeOnAttachStateChangeListener(attachStateChangeListener);
        }
    }
}
