/**
 * This is the source code of Nimarko for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Ettacent, 2022-2026.
 */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences;

import static org.telegram.messenger.LocaleController.getString;

import android.view.View;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;

import app.nimarkogram.messenger.preferences.components.PreviewLayout;
import app.nimarkogram.messenger.preferences.components.MessageMenuPreview;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;
import app.nimarkogram.messenger.utils.VibrateUtils;

public class MessageMenuPreferencesActivity extends UniversalPreferencesActivity {

    private boolean returningFromEditor;
    private MessageMenuPreview preview;
    static final int SETTING_ITEMS = 1;
    static final int SETTING_ORDER = 2;
    static final int SETTING_MODERN_MENU = 3;
    static final int SETTING_COMPACT_LAYOUT = 4;
    static final int SETTING_HAPTIC = 5;

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.NM_MessageMenu);
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.NM_Cat_Appearance)));
        items.add(SettingsHelper.asSwitchCG(SETTING_MODERN_MENU,
                getString(R.string.NM_CP_Modern), getString(R.string.NM_CP_ModernHint))
                .setChecked(AppConfig.telegramPlusMessageMenu));
        items.add(SettingsHelper.asSwitchCG(SETTING_COMPACT_LAYOUT,
                getString(R.string.NM_CP_Compact), getString(R.string.NM_CP_CompactHint))
                .setChecked(AppConfig.msgMenuItemsCompactView));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionActions)));
        items.add(asSettingsLink(SETTING_ITEMS, IconBackgroundColors.BLUE,
                R.drawable.msg_settings, getString(R.string.NM_MM_MessageMenuItems),
                getString(R.string.NM_SettingsDesc_MenuItems)));
        items.add(asSettingsLink(SETTING_ORDER, IconBackgroundColors.PURPLE,
                R.drawable.msg_reorder, getString(R.string.NM_Menu_Reorder),
                getString(R.string.NM_SettingsDesc_MenuOrder)));
        items.add(UItem.asShadow(getString(R.string.NM_PV_MenuScope)));
        if (VibrateUtils.hasVibrator()) {
            items.add(SettingsHelper.asSwitchCG(SETTING_HAPTIC, getString(R.string.NM_Menu_Haptic),
                    getString(R.string.NM_CP_VibrationHint)).setChecked(AppConfig.messageMenuHaptic));
            items.add(UItem.asShadow(null));
        }
    }

    @Override
    public View createView(android.content.Context context) {
        returningFromEditor = false;
        View root = super.createView(context);
        preview = new MessageMenuPreview(context, this);
        PreviewLayout.attach(contentView, listView, preview);
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (preview != null && !returningFromEditor && !preview.hasPendingReturn()) preview.refresh(false);
    }

    private void openEditor(BaseFragment editor) {
        returningFromEditor = true;
        preview.holdForNavigation(true);
        if (!presentFragment(editor)) {
            returningFromEditor = false;
            preview.holdForNavigation(false);
        }
    }

    @Override public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        if (preview == null || !returningFromEditor && !preview.hasPendingReturn()) return;
        returningFromEditor = false;
        preview.animateReturn();
    }

    @Override
    public void onFragmentDestroy() {
        preview = null;
        super.onFragmentDestroy();
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item == null) {
            return;
        }
        switch (item.id) {
            case SETTING_ITEMS -> openEditor(new MessageMenuItemsPreferencesActivity());
            case SETTING_ORDER -> openEditor(new MessageMenuOrderPreferencesActivity());
            case SETTING_HAPTIC -> {
                AppConfig.toggleMessageMenuHaptic();
                SettingsHelper.updateCheckState(item, view, AppConfig.messageMenuHaptic);
            }
            case SETTING_MODERN_MENU -> {
                AppConfig.toggleTelegramPlusMessageMenu();
                SettingsHelper.updateCheckState(item, view, AppConfig.telegramPlusMessageMenu);
                if (preview != null) preview.refresh(true);
            }
            case SETTING_COMPACT_LAYOUT -> {
                AppConfig.toggleMsgMenuItemsCompactView();
                SettingsHelper.updateCheckState(item, view, AppConfig.msgMenuItemsCompactView);
                if (preview != null) preview.refresh(true);
            }
        }
    }

    @Override
    public boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return SettingsLinks.share(this, item, view);
    }
}
