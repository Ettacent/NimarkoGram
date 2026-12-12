/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;

import java.util.ArrayList;

@SuppressLint("ViewConstructor")
public class MessageEnterTransitionContainer extends View {

    private ArrayList<Transition> transitions = new ArrayList<>();
    private final int currentAccount;
    private final ViewGroup parent;

    private boolean hidePending;
    private final Runnable hideRunnable = () -> {
        hidePending = false;
        if (transitions.isEmpty()) {
            setVisibility(View.GONE);
        }
    };

    public MessageEnterTransitionContainer(ViewGroup parent, int currentAccount) {
        super(parent.getContext());
        this.parent = parent;
        this.currentAccount = currentAccount;
    }

    public interface Transition {
        void onDraw(Canvas canvas);
    }

    void addTransition(Transition transition) {
        transitions.add(transition);
        checkVisibility();
        parent.invalidate();
    }

    void removeTransition(Transition transition) {
        transitions.remove(transition);
        checkVisibility();
        parent.invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (transitions.isEmpty()) {
            return;
        }
        for (int i = 0; i < transitions.size(); i++) {
            transitions.get(i).onDraw(canvas);
        }
    }

    private void cancelPendingHide() {
        if (hidePending) {
            hidePending = false;
            NotificationCenter.getInstance(currentAccount).removeDelayed(hideRunnable);
            AndroidUtilities.cancelRunOnUIThread(hideRunnable);
        }
    }

    private void checkVisibility() {
        if (!transitions.isEmpty()) {
            cancelPendingHide();
            if (getVisibility() != View.VISIBLE) {
                setVisibility(View.VISIBLE);
            }
        } else if (!isAttachedToWindow()) {
            setVisibility(View.GONE);
        } else if (!hidePending && getVisibility() != View.GONE) {
            hidePending = true;
            NotificationCenter.getInstance(currentAccount).doOnIdle(hideRunnable);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPendingHide();
        if (transitions.isEmpty()) {
            setVisibility(View.GONE);
        }
        super.onDetachedFromWindow();
    }

    public boolean isRunning() {
        return transitions.size() > 0;
    }
}
