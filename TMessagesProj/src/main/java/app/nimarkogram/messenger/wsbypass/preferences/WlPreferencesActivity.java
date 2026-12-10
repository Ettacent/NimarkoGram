/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.wsbypass.preferences;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.core.view.ViewCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.TopViewCell;

public final class WlPreferencesActivity extends BaseFragment {
    @Override
    public View createView(Context context) {
        actionBar.setBackButtonDrawable(new BackDrawable(false));
        actionBar.setAllowOverlayTitle(false);
        actionBar.setAllowWideSettingsTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.NM_WL_Title));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        TopViewCell notice = new TopViewCell(context, getResourceProvider());
        notice.titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        notice.textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        notice.setText(LocaleController.getString(R.string.NM_WL_MaintenanceTitle),
                LocaleController.getString(R.string.NM_WL_MaintenanceBody));
        notice.setEmoji(R.raw.sandclock);
        notice.setGravity(Gravity.CENTER);
        int margin = AndroidUtilities.dp(16);
        notice.setPadding(0, margin, 0, margin);
        LinearLayout.LayoutParams bodyParams = (LinearLayout.LayoutParams) notice.textView.getLayoutParams();
        bodyParams.bottomMargin = 0;
        notice.textView.setLayoutParams(bodyParams);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(notice, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        ThemeBind.backgroundColor(scroll, Theme.key_windowBackgroundGray, getResourceProvider());
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundGray, getResourceProvider());
        fragmentView = scroll;
        ViewCompat.setOnApplyWindowInsetsListener(scroll, this::onInsetsInternal);
        ViewCompat.requestApplyInsets(scroll);
        return scroll;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        if (fragmentView != null) fragmentView.setPadding(left, 0, right, bottom);
    }
}
