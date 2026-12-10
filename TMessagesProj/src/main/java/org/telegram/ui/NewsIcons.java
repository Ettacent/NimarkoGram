/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.content.Context;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.icons.IconResources;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

public final class NewsIcons {
    private NewsIcons() {}

    static void showFeedback(BaseFragment owner, boolean positive, CharSequence text) {
        Context context = owner.getContext();
        if (context == null) return;
        BulletinFactory.of(owner).createSimpleBulletin(animation(selection(context), positive), text).show();
    }

    static int selection(Context context) {
        IconResources icons = context == null ? null : IconResources.forCallButton(context);
        return icons == null ? AppConfig.ICON_REPLACE_NONE : icons.getAppliedSelection();
    }

    public static int solar(Context context, int stock, int solar) {
        return selection(context) == AppConfig.ICON_REPLACE_SOLAR ? solar : stock;
    }

    static int animation(int pack, boolean positive) {
        switch (pack) {
            case AppConfig.ICON_REPLACE_SOLAR:
                return positive ? R.raw.news_thumb_up_solar : R.raw.news_thumb_down_solar;
            case AppConfig.ICON_REPLACE_LIQUID_GLASS:
                return positive ? R.raw.news_thumb_up_liquid : R.raw.news_thumb_down_liquid;
            case AppConfig.ICON_REPLACE_PLUMPY:
                return positive ? R.raw.news_thumb_up_plumpy : R.raw.news_thumb_down_plumpy;
            default:
                return positive ? R.raw.news_thumb_up : R.raw.news_thumb_down;
        }
    }
}
