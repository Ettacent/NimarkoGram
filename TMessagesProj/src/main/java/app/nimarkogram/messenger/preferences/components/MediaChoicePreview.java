/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.messenger.BuildConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.media.MediaDownloader;
import app.nimarkogram.messenger.media.MediaSendChoiceView;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class MediaChoicePreview extends SettingsPreview {
    private final MediaSendChoiceView choices;

    public MediaChoicePreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        choices = new MediaSendChoiceView(context, owner.getResourceProvider());
        choices.bind(BuildConfig.NIMARKO_PLAY ? MediaDownloader.Platform.TIKTOK : MediaDownloader.Platform.YOUTUBE,
                BuildConfig.NIMARKO_PLAY ? MediaSendChoiceView.MEDIA : MediaSendChoiceView.VIDEO,
                selection -> choices.setSelection(selection, MessageMenuTelegramPlus.shouldAnimate()));
        updateColors();
        choices.setReveal(1f);
        addView(choices, LayoutHelper.createLinear(-1, -2, 8, 0, 8, 0));
    }

    @Override protected boolean allowLocalPreviewTouches() { return true; }

    @Override public void updateColors() {
        super.updateColors();
        if (choices != null) {
            choices.setBackground(Theme.createRoundRectDrawable(dp(18), Theme.getColor(
                    Theme.key_chat_messagePanelBackground, fragment.getResourceProvider())));
            choices.updateColors();
        }
    }
}
