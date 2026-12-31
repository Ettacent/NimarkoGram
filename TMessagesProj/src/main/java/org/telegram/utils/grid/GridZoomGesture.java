package org.telegram.utils.grid;

import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;

public class GridZoomGesture implements RecyclerView.OnItemTouchListener {

    public interface Callback {
        boolean canStartPinch(float focusX, float focusY);

        void onPinchCandidate();

        boolean onPinchBegin(float focusX, float focusY);

        void onPinch(float scale, float focusX, float focusY);

        void onPinchEnd(float velocity);

        boolean onTouchDown();

        void onTouchReleased();
    }

    private static final int IDLE = 0, CANDIDATE = 1, PINCHING = 2, DROPPING = 3;

    private final RecyclerView list;
    private final Callback callback;
    private final float touchSlop;
    private final float minSpan;

    private int state = IDLE;
    private int pointerA = -1, pointerB = -1;
    private float candidateSpan;
    private float startSpan;

    private static final int SAMPLES = 6;
    private final long[] sampleTimes = new long[SAMPLES];
    private final float[] sampleValues = new float[SAMPLES];
    private int sampleCount, sampleNext;

    public GridZoomGesture(@NonNull RecyclerView list, @NonNull Callback callback) {
        this.list = list;
        this.callback = callback;
        touchSlop = ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        minSpan = AndroidUtilities.dp(48);
    }

    public boolean isTracking() {
        return state == CANDIDATE || state == PINCHING;
    }

    @Override
    public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                state = IDLE;
                if (callback.onTouchDown()) {
                    state = DROPPING;
                    return true;
                }
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
                if (state == IDLE && e.getPointerCount() == 2) {
                    final float x = (e.getX(0) + e.getX(1)) / 2f, y = (e.getY(0) + e.getY(1)) / 2f;
                    if (callback.canStartPinch(x, y)) {
                        pointerA = e.getPointerId(0);
                        pointerB = e.getPointerId(1);
                        candidateSpan = span(e, 0, 1);
                        state = CANDIDATE;
                        disallowParentIntercept();
                        callback.onPinchCandidate();
                        return true;
                    }
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                state = IDLE;
                return false;
        }
        return false;
    }

    @Override
    public void onTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
        if (state == CANDIDATE || state == PINCHING) {
            disallowParentIntercept();
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                if (state != CANDIDATE && state != PINCHING) {
                    return;
                }
                final int a = e.findPointerIndex(pointerA), b = e.findPointerIndex(pointerB);
                if (a < 0 || b < 0) {
                    end();
                    return;
                }
                final float span = span(e, a, b);
                final float x = (e.getX(a) + e.getX(b)) / 2f, y = (e.getY(a) + e.getY(b)) / 2f;
                if (state == CANDIDATE) {
                    final float threshold = Math.max(touchSlop, candidateSpan * 0.04f);
                    if (Math.abs(span - candidateSpan) > threshold && !begin(span, x, y)) {
                        state = DROPPING;
                    }
                    return;
                }
                final float scale = Math.max(span, minSpan) / startSpan;
                addSample((float) Math.log(scale));
                callback.onPinch(scale, x, y);
                break;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                final int id = e.getPointerId(e.getActionIndex());
                if (id == pointerA || id == pointerB) {
                    end();
                }
                break;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                end();
                callback.onTouchReleased();
                break;
        }
    }

    private void end() {
        if (state == CANDIDATE) {
            state = DROPPING;
            return;
        }
        if (state != PINCHING) {
            return;
        }
        state = DROPPING;
        pointerA = pointerB = -1;
        callback.onPinchEnd(velocity());
    }

    @Override
    public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
    }

    private void disallowParentIntercept() {
        final ViewParent parent = list.getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(true);
        }
    }

    private boolean begin(float span, float x, float y) {
        if (!callback.onPinchBegin(x, y)) {
            state = IDLE;
            return false;
        }
        state = PINCHING;
        startSpan = Math.max(span, minSpan);
        sampleCount = 0;
        sampleNext = 0;
        addSample(0f);
        return true;
    }

    public void reset() {
        if (state == PINCHING) {
            state = DROPPING;
            pointerA = pointerB = -1;
        }
    }

    private float span(MotionEvent e, int a, int b) {
        return (float) Math.hypot(e.getX(a) - e.getX(b), e.getY(a) - e.getY(b));
    }

    private void addSample(float value) {
        sampleTimes[sampleNext] = System.nanoTime();
        sampleValues[sampleNext] = value;
        sampleNext = (sampleNext + 1) % SAMPLES;
        sampleCount = Math.min(SAMPLES, sampleCount + 1);
    }

    private float velocity() {
        if (sampleCount < 2) {
            return 0f;
        }
        final int last = (sampleNext - 1 + SAMPLES) % SAMPLES;
        final long now = sampleTimes[last];
        int oldest = last;
        for (int i = 1; i < sampleCount; i++) {
            final int index = (last - i + SAMPLES) % SAMPLES;
            if (now - sampleTimes[index] > 100_000_000L) {
                break;
            }
            oldest = index;
        }
        final long dt = now - sampleTimes[oldest];
        if (dt < 8_000_000L || System.nanoTime() - now > 100_000_000L) {
            return 0f;
        }
        return (sampleValues[last] - sampleValues[oldest]) / (dt / 1e9f);
    }
}
