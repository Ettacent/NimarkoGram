/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.ActionBar;

import android.graphics.Canvas;
import org.telegram.ui.Components.chat.ViewPositionWatcher;

public interface NewsSourceToolbar extends ViewPositionWatcher.GlassSourceCorrection {
    void drawSourceChrome(Canvas canvas);
    void drawSourceTitle(Canvas canvas);
    void setSourceCaptureCorrectionX(float correction);
}
