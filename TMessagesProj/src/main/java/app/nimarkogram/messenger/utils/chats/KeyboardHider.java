/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.utils.chats;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.Components.ChatActivityEnterView;

import app.nimarkogram.messenger.AppConfig;

public final class KeyboardHider {

    private KeyboardHider() {}

    public abstract static class SwipeListener extends RecyclerView.SimpleOnItemTouchListener {
        private VelocityTracker tracker;
        private float startX, startY;

        protected abstract void hide(int intensity);

        @Override
        public final boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    recycle();
                    if (AppConfig.hideKeyboardOnScrollIntensity <= 0) break;
                    startX = event.getX();
                    startY = event.getY();
                    tracker = VelocityTracker.obtain();
                    tracker.addMovement(event);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (tracker != null) tracker.addMovement(event);
                    break;
                case MotionEvent.ACTION_UP:
                    if (tracker == null) break;
                    int intensity = AppConfig.hideKeyboardOnScrollIntensity;
                    float distance = Math.abs(event.getY() - startY);
                    boolean vertical = distance > ViewConfiguration.get(rv.getContext()).getScaledTouchSlop()
                            && distance > Math.abs(event.getX() - startX);
                    boolean dismiss = false;
                    if (vertical && intensity > 0) {
                        tracker.addMovement(event);
                        tracker.computeCurrentVelocity(1000);
                        int threshold = dp(10000) - dp(Math.min(10, intensity) * 1000) + 1;
                        dismiss = Math.abs(tracker.getYVelocity()) > threshold;
                    }
                    recycle();
                    if (dismiss) hide(intensity);
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_POINTER_UP:
                    recycle();
                    break;
            }
            return false;
        }

        private void recycle() {
            if (tracker != null) {
                tracker.recycle();
                tracker = null;
            }
        }
    }

    public static void attachTo(
            @NonNull RecyclerView recyclerView,
            @NonNull View contentView,
            @NonNull ChatActivityEnterView chatActivityEnterView
    ) {
        recyclerView.addOnItemTouchListener(new SwipeListener() {
            @Override
            protected void hide(int intensity) {
                chatActivityEnterView.hidePopup(true);
                AndroidUtilities.hideKeyboard(contentView);
            }
        });
    }
}
