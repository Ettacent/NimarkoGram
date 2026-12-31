/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import android.content.Context;
import android.widget.FrameLayout;
import android.view.View;

import java.util.ArrayList;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import app.nimarkogram.messenger.preferences.components.PreviewLayout;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.preferences.folders.cells.FoldersPreviewCell;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;

public class FoldersPreferencesActivity extends BasePreferencesActivity {
    private static final int ID_HIDE_ALL_CHATS = 1;
    private static final int ID_HIDE_COUNTER = 2;
    private static final int ID_TAB_ICON_TYPE = 3;
    private static final int ID_ADD_STROKE = 4;

    private static final int ID_FOLDER_NAME_HEADER = 5;
    private static final int ID_FOLDERS_AT_BOTTOM = 6;

    private FoldersPreviewCell previewCell;

    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.NM_AP_Folders);
    }

    @Override public View createView(Context context) {
        FrameLayout root = (FrameLayout) super.createView(context);
        previewCell = new FoldersPreviewCell(context, this);
        PreviewLayout.attach(root, listView, previewCell);
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (previewCell != null) previewCell.refresh();
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(LocaleController.getString(R.string.NM_SettingsSectionFolderTabs)));
        items.add(UItem.asCheck(ID_HIDE_ALL_CHATS, LocaleController.getString(R.string.NM_FO_TabsHideAllChats))
                .setChecked(AppConfig.tabsHideAllChats));
        items.add(UItem.asCheck(ID_HIDE_COUNTER, LocaleController.getString(R.string.NM_FO_TabsNoCounter))
                .setChecked(AppConfig.tabsNoUnread));
        UItem tabStyle = asSettingsValue(ID_TAB_ICON_TYPE, IconBackgroundColors.BLUE,
                R.drawable.msg_customize,
                LocaleController.getString(R.string.NM_FO_TabStyle),
                safeAt(tabModeOptions(), AppConfig.tabMode));
        SettingsActivity.SettingCell.Factory.keepValueBelowDescription(tabStyle);
        items.add(tabStyle);
        items.add(SettingsHelper.asSwitchCG(ID_ADD_STROKE,
                        LocaleController.getString(R.string.NM_FO_TabStyleStroke),
                        LocaleController.getString(R.string.NM_FO_TabStyleStroke_Desc))
                .setChecked(AppConfig.tabStyleStroke));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NM_SettingsSectionFolderLayout)));
        items.add(SettingsHelper.asSwitchCG(ID_FOLDER_NAME_HEADER,
                LocaleController.getString(R.string.NM_FO_FolderNameInHeader))
                .setChecked(AppConfig.folderNameInHeader));
        items.add(SettingsHelper.asSwitchCG(ID_FOLDERS_AT_BOTTOM,
                        LocaleController.getString(R.string.NM_FO_FoldersAtBottom),
                        LocaleController.getString(R.string.NM_FO_FoldersAtBottom_Desc))
                .setChecked(AppConfig.foldersAtBottom));
        items.add(UItem.asShadow(null));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (isFinished || view != null && (fragmentView == null || view.getParent() != listView)) return;
        int id = item.id;
        if (id != ID_TAB_ICON_TYPE && previewCell != null) previewCell.prepareChange();
        if (id == ID_HIDE_ALL_CHATS) {
            AppConfig.toggleTabsHideAllChats();
            applyCheck(item, view, AppConfig.tabsHideAllChats);
            if (previewCell != null) previewCell.refresh();
            if (getParentLayout() != null) getParentLayout().rebuildAllFragmentViews(false, false);
            getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
            getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
        } else if (id == ID_HIDE_COUNTER) {
            AppConfig.toggleTabsNoUnread();
            applyCheck(item, view, AppConfig.tabsNoUnread);
            if (previewCell != null) previewCell.refresh();
            if (getParentLayout() != null) getParentLayout().rebuildAllFragmentViews(false, false);
            getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
        } else if (id == ID_TAB_ICON_TYPE) {
            PopupHelper.showSimpleAlert(this,
                    LocaleController.getString(R.string.NM_FO_TabStyle),
                    tabModeOptions(),
                    AppConfig.tabMode,
                    sel -> {
                        if (sel == AppConfig.tabMode) return;
                        if (previewCell != null) previewCell.prepareChange();
                        AppConfig.setTabMode(sel);
                        refreshValueCell(safeAt(tabModeOptions(), sel));
                        if (previewCell != null) previewCell.refresh();
                        if (getParentLayout() != null) getParentLayout().rebuildAllFragmentViews(false, false);
                        getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
                    });
        } else if (id == ID_ADD_STROKE) {
            AppConfig.toggleTabStyleStroke();
            applyCheck(item, view, AppConfig.tabStyleStroke);
            if (previewCell != null) previewCell.refresh();
            if (getParentLayout() != null) getParentLayout().rebuildAllFragmentViews(false, false);
        } else if (id == ID_FOLDER_NAME_HEADER) {
            AppConfig.toggleFolderNameInHeader();
            applyCheck(item, view, AppConfig.folderNameInHeader);
            if (previewCell != null) previewCell.refresh();
            if (getParentLayout() != null) getParentLayout().rebuildAllFragmentViews(false, false);
            getNotificationCenter().postNotificationName(NotificationCenter.dialogFiltersUpdated);
        } else if (id == ID_FOLDERS_AT_BOTTOM) {
            AppConfig.toggleFoldersAtBottom();
            applyCheck(item, view, AppConfig.foldersAtBottom);
            if (previewCell != null) previewCell.refresh();
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.folderPlacementChanged);
        }
    }

    private void applyCheck(UItem item, View view, boolean value) {
        item.checked = value;
        updateCheckState(view, value);
    }

    private void refreshValueCell(String newValue) {
        if (listView == null || listView.adapter == null) return;
        UItem item = listView.findItemByItemId(ID_TAB_ICON_TYPE);
        if (item != null) item.textValue = newValue;
        View current = listView.findViewByItemId(ID_TAB_ICON_TYPE);
        if (current instanceof SettingsActivity.SettingCell cell) cell.setValue(newValue);
    }

    private String[] tabModeOptions() {
        return new String[]{
                LocaleController.getString(R.string.NM_FO_TabModeMix),
                LocaleController.getString(R.string.NM_FO_TabModeText),
                LocaleController.getString(R.string.NM_FO_TabModeIcon),
        };
    }

    private static String safeAt(String[] arr, int i) {
        if (arr == null || arr.length == 0) return "";
        if (i < 0 || i >= arr.length) return arr[0];
        return arr[i];
    }
}
