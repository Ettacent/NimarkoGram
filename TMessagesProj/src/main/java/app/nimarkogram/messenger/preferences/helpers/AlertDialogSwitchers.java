/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences.helpers;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.widget.ScrollView;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.preferences.RecentEmojisStickersPreferencesActivity;
import app.nimarkogram.messenger.preferences.components.MessageSizeControls;

public class AlertDialogSwitchers {

    public static void showMessageSize(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();

        MessageSizeControls content = new MessageSizeControls(context, fragment);
        ScrollView scrollView = new MessageSizeControls.Viewport(context);
        scrollView.setFillViewport(false);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.addView(content, LayoutHelper.createScroll(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT,
                Gravity.TOP));

        BottomSheet.Builder builder = new BottomSheet.Builder(context, false,
                MessageSizeControls.mediaColors(Theme.getWindowsProvider(resourcesProvider)))
                .setTitle(getString(R.string.NM_PV_MediaTitle), true)
                .setTitleMultipleLines(true)
                .setApplyTopPadding(false)
                .setApplyBottomPadding(false)
                .setCustomView(scrollView);
        fragment.showDialog(builder.create());
    }

    public static void showRecentEmojisAndStickers(BaseFragment fragment) {
        if (fragment != null && fragment.getParentActivity() != null) {
            fragment.presentFragment(new RecentEmojisStickersPreferencesActivity());
        }
    }
}
