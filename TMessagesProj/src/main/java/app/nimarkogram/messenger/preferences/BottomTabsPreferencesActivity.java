/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import android.view.ViewGroup;

import android.view.View;

import java.util.ArrayList;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.preferences.tabs.MainTabsPreviewCell;
import app.nimarkogram.messenger.utils.ui.MainTabsManager;

public class BottomTabsPreferencesActivity extends BasePreferencesActivity implements NotificationCenter.NotificationCenterDelegate {
    private static final int ID_SHOW_TABS = 1;
    private static final int ID_SHOW_TITLE = 2;
    private static final int ID_FORCE_OPEN_CHATS = 4;
    private static final int ID_SHOW_SEARCH_IN_TABS = 5;
    private static final int ID_RESET_ORDER = 6;
    static final int ID_SHOW_FEED = 7;
    static final int ID_SHOW_SOURCE = 8;
    private long ownerId = -1;

    private MainTabsPreviewCell editorCell;

    private final ArrayList<MainTabsManager.Tab> tabs = new ArrayList<>();

    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.NM_MainTabs_Header);
    }

    @Override
    public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        ownerId = getUserConfig().getClientUserId();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.activeAccountChanged);
        getNotificationCenter().addObserver(this, NotificationCenter.appDidLogout);
        getNotificationCenter().addObserver(this, NotificationCenter.appConfigUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.currentUserPremiumStatusChanged);
        return true;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.activeAccountChanged || id == NotificationCenter.appDidLogout) {
            dismissIfOwnerChanged();
            return;
        }
        if (account == currentAccount && isCurrentOwner() && listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean diffItemsOnResume() {
        return true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!isCurrentOwner()) dismissIfOwnerChanged();
    }

    private void dismissIfOwnerChanged() {
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
            if (!isFinished && !isCurrentOwner() && getParentLayout() != null
                    && getParentLayout().getLastFragment() == this) finishFragment(false);
        });
    }

    private boolean isCurrentOwner() {
        return currentAccount == org.telegram.messenger.UserConfig.selectedAccount && ownerId == getUserConfig().getClientUserId();
    }

    private void releaseEditor() {
        if (editorCell != null) {
            editorCell.releaseEditor();
            editorCell = null;
        }
    }

    @Override
    public void clearViews() {
        releaseEditor();
        super.clearViews();
    }

    @Override
    public View createView(android.content.Context context) {
        releaseEditor();
        return super.createView(context);
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.activeAccountChanged);
        getNotificationCenter().removeObserver(this, NotificationCenter.appDidLogout);
        getNotificationCenter().removeObserver(this, NotificationCenter.appConfigUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.currentUserPremiumStatusChanged);
        releaseEditor();
        super.onFragmentDestroy();
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (isFinished || ownerId != -1 && !isCurrentOwner()) return;
        items.add(OrganizerToggleCell.Factory.of(ID_SHOW_TABS, R.string.NM_BT_ShowTabs,
                R.string.NM_SettingsDesc_BottomTabs, AppConfig.showMainTabs));

        if (AppConfig.showMainTabs) {
            tabs.clear();
            tabs.addAll(MainTabsManager.INSTANCE.getAllTabs(currentAccount));
            items.add(UItem.asShadow(-2, null));
            if (editorCell == null && getContext() != null) {
                editorCell = new MainTabsPreviewCell(getContext());
                editorCell.setEditMode(true);
                editorCell.setTabs(getContext(), getResourceProvider(), currentAccount, tabs);

                editorCell.setOnReorderCommitted(() -> {
                    if (!isCurrentOwner()) return;
                    if (listView != null && listView.adapter != null) {
                        UItem row = listView.adapter.findItem(ID_SHOW_SOURCE);
                        boolean visible = MainTabsManager.INSTANCE.isSourceTabEnabled(currentAccount);
                        if (row != null && row.checked != visible) {
                            applyCheck(row, listView.findViewByItemId(ID_SHOW_SOURCE), visible);
                        }
                    }
                    postCgTabsUpdated();
                });
            } else if (editorCell != null) {
                editorCell.refresh();
            }
            if (editorCell != null) {
                items.add(UItem.asCustom(editorCell,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                items.add(UItem.asShadow(-3, LocaleController.getString(R.string.NM_BT_EditorFooter)));
            }

            String sourceTitle = LocaleController.getString(MainTabsManager.INSTANCE.sourceTabTitle(currentAccount));
            String hint = MainTabsManager.INSTANCE.hasNewsSource(currentAccount)
                    ? LocaleController.getString(R.string.NM_CP_Sources)
                    : LocaleController.getString(R.string.NM_BT_NoSourcesHint);
            items.add(UItem.asHeader(-1, sourceTitle));
            items.add(OrganizerToggleCell.Factory.of(ID_SHOW_SOURCE,
                    LocaleController.formatString(R.string.NM_BT_ShowSourceButton, sourceTitle), hint,
                    MainTabsManager.INSTANCE.isSourceTabEnabled(currentAccount)));
            items.add(OrganizerToggleCell.Factory.of(ID_SHOW_FEED, R.string.NM_Feed_Title,
                    R.string.NM_BT_Feed_Desc, MainTabsManager.INSTANCE.isFeedEnabled(currentAccount)));

            items.add(UItem.asShadow(-6, null));
            items.add(UItem.asHeader(-4, LocaleController.getString(R.string.NM_SettingsSectionDisplay)));
            items.add(OrganizerToggleCell.Factory.of(ID_SHOW_TITLE, R.string.NM_BT_ShowTabsTitle,
                    R.string.NM_SettingsDesc_BottomTabsTitle, AppConfig.showMainTabsTitle));
            items.add(OrganizerToggleCell.Factory.of(ID_SHOW_SEARCH_IN_TABS, R.string.NM_BT_ShowSearchInTabs,
                    R.string.NM_BT_ShowSearchInTabs_Desc, AppConfig.showSearchInTabs));
            items.add(OrganizerToggleCell.Factory.of(ID_FORCE_OPEN_CHATS, R.string.NM_BT_ForceOpenChats,
                    R.string.NM_MainTabs_ForceOpenChats_Desc, AppConfig.mainTabsForceOpenChats));
            items.add(asSettingsLink(ID_RESET_ORDER, IconBackgroundColors.ORANGE,
                    R.drawable.msg_reset, LocaleController.getString(R.string.Reset)));
        }
        items.add(SettingsFooterItem.of(-5, AppConfig.showMainTabs
                ? LocaleController.getString(R.string.NM_SettingsSummaryBottomTabs) : null));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (isFinished || !isCurrentOwner()
                || view != null && (fragmentView == null || view.getParent() != listView)) return;
        int id = item.id;
        if (id != ID_SHOW_TABS && !AppConfig.showMainTabs) return;
        if (id == ID_SHOW_TABS) {
            AppConfig.toggleShowMainTabs();
            applyCheck(item, view, AppConfig.showMainTabs);
            updateItemsAfterToggle();

            postCgTabsUpdated();
        } else if (id == ID_SHOW_TITLE) {
            AppConfig.toggleShowMainTabsTitle();
            applyCheck(item, view, AppConfig.showMainTabsTitle);
            if (editorCell != null) {
                editorCell.refresh();
            }
            postCgTabsUpdated();
        } else if (id == ID_SHOW_SOURCE) {
            boolean visible = !MainTabsManager.INSTANCE.isSourceTabEnabled(currentAccount);
            MainTabsManager.INSTANCE.setSourceTabEnabled(currentAccount, visible);
            applyCheck(item, view, visible);
            if (listView != null && listView.adapter != null) listView.adapter.update(true);
            postCgTabsUpdated();
        } else if (id == ID_SHOW_FEED) {
            boolean enabled = !MainTabsManager.INSTANCE.isFeedEnabled(currentAccount);
            MainTabsManager.INSTANCE.setFeedEnabled(currentAccount, enabled);
            applyCheck(item, view, enabled);
            if (listView != null && listView.adapter != null) listView.adapter.update(true);
            postCgTabsUpdated();
        } else if (id == ID_SHOW_SEARCH_IN_TABS) {
            AppConfig.toggleShowSearchInTabs();
            applyCheck(item, view, AppConfig.showSearchInTabs);
            if (editorCell != null) {
                editorCell.refresh();
            }
            postCgTabsUpdated();
        } else if (id == ID_FORCE_OPEN_CHATS) {
            AppConfig.toggleMainTabsForceOpenChats();
            applyCheck(item, view, AppConfig.mainTabsForceOpenChats);
        } else if (id == ID_RESET_ORDER) {
            MainTabsManager.INSTANCE.resetOrder(currentAccount);
            if (listView != null && listView.adapter != null) {
                listView.adapter.update(true);
            }
            postCgTabsUpdated();
        }
    }

    private void postCgTabsUpdated() {
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.cgTabsUpdated);
    }

    private void applyCheck(UItem item, View view, boolean value) {
        item.checked = value;
        if (view instanceof OrganizerToggleCell cell) cell.setChecked(value);
    }
}
