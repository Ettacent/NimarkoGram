/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components.chat;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Components.chat.layouts.ChatActivityFadeView;

@SuppressLint("ViewConstructor")
public class ChatActivitySearchContainer extends FrameLayout {
    private final ChatActivityFadeView fadeView;
    private Drawable resultsBackground;
    private boolean resultsSurface = true;

    public ChatActivitySearchContainer(@NonNull Context context) {
        super(context);
        fadeView = new ChatActivityFadeView(context);
        addView(fadeView, LayoutHelper.createFrameMatchParent());
    }

    public void setFade(int top, int bottom) {
        fadeView.setFadeZoneTop(top);
        fadeView.setFadeZoneBottom(bottom);
    }

    public void setup(BlurredBackgroundDrawableViewFactory factory, BlurredBackgroundColorProvider colorProvider) {
        fadeView.setup(factory, colorProvider);
        fadeView.setIgnoreFastWay(true);
        fadeView.setFadeHeightTop(dp(48));
        fadeView.setFadeHeightBottom(dp(48));
        resultsBackground = factory.create(this).setColorProvider(colorProvider);
        updateResultsSurface();
    }

    public boolean setResultsSurface(boolean enabled) {
        if (resultsSurface == enabled) return false;
        resultsSurface = enabled;
        updateResultsSurface();
        return true;
    }

    public boolean isResultsSurface() {
        return resultsSurface;
    }

    private void updateResultsSurface() {
        setBackground(resultsSurface ? resultsBackground : null);
        fadeView.setVisibility(resultsSurface ? VISIBLE : INVISIBLE);
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        bringChildToFront(fadeView);
    }

}
