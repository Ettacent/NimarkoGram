package org.telegram.ui.Cells.Messages;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.ui.Cells.ChatActionCell;

public interface ActionCardLayout {

    float getWidth();

    float getHeight();

    void attach();

    void detach();

    void draw(@NonNull Canvas canvas);

    default void drawOutbounds(@NonNull Canvas canvas) {}

    boolean onTouchEvent(float x, float y, @NonNull MotionEvent event);

    default float getTop(int textBottom) {
        return textBottom + dp(16);
    }

    default int getBottomPadding() {
        return dp(8);
    }

    default boolean replacesText() {
        return false;
    }

    default void getBackgroundRect(@NonNull RectF rect) {
        rect.set(0, 0, getWidth(), getHeight());
    }

    default void drawBackground(@NonNull Canvas canvas, @NonNull RectF rect, @NonNull Paint background, @Nullable Paint dim) {
        canvas.drawRoundRect(rect, dp(16), dp(16), background);
    }
}
