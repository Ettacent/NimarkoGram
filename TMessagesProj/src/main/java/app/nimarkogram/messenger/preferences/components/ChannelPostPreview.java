/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UnreadCounterTextView;

import app.nimarkogram.messenger.AppConfig;

public final class ChannelPostPreview extends SettingsPreview {
    private final Theme.ResourcesProvider colors;
    private final UnreadCounterTextView bar;

    public ChannelPostPreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout(), post(context, owner));
        colors = owner.getResourceProvider();
        setPadding(dp(6), dp(10), dp(6), dp(10));
        bar = new UnreadCounterTextView(context) {
            @Override protected Theme.ResourcesProvider getResourceProvider() {
                return colors;
            }
        };
        bar.setTextColorKey(Theme.key_glass_defaultText);
        bar.setText(getString(R.string.ChannelMuteNoCaps));
        bar.setContentDescription(getString(R.string.ChannelMuteNoCaps));
        addView(bar, LayoutHelper.createLinear(-1, 44, 2, 6, 2, 0));
        updateColors();
        refresh(false);
    }

    private static PreviewMessageCell post(Context context, BaseFragment owner) {
        int account = owner.getCurrentAccount();
        PreviewMessageCell cell = new PreviewMessageCell(context, account, owner.getResourceProvider());
        cell.bind(account, PreviewMessageCell.text(1, PreviewMessageCell.evening(), false, getString(R.string.NM_CP_Concert)), false);
        return cell;
    }

    public void refresh(boolean animated) {
        invalidate();
        updateWallpaper(animated);
        int target = AppConfig.hideMuteUnmuteButton ? GONE : VISIBLE;
        boolean motion = animated && canTransition();
        if (!motion) {
            finishTransition();
            ((PreviewMessageCell) getCells()[0]).refresh();
        }
        if (bar.getVisibility() == target) return;
        if (motion) prepareTransition();
        bar.setVisibility(target);
        if (motion) startTransition();
    }

    @Override public void updateColors() {
        super.updateColors();
        if (bar == null) return;
        bar.setBackground(Theme.createRoundRectDrawable(dp(22), Theme.getColor(Theme.key_chat_messagePanelBackground, colors)));
        bar.invalidate();
    }
}
