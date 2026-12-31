/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ManageChatUserCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class NewsHiddenChannelsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int PAGE = 50;

    private final org.telegram.messenger.Utilities.Callback<Integer> onChanged;
    private final ArrayList<Long> hidden = new ArrayList<>();
    private int count;
    private String nextOffset = "";
    private boolean loading, endReached, loaded;
    private int requestId, pageGeneration;
    private final java.util.HashSet<Long> restoring = new java.util.HashSet<>();
    private Runnable searchRunnable;
    private String query;
    private org.telegram.ui.ActionBar.ActionBarMenuItem searchItem;
    private boolean searching, loadFailed;
    private String displayedQuery;
    private static final int RETRY = -3;
    private static final int SEARCH_FROM = 7;

    private void updateSearchVisibility() {
        if (searchItem == null || searching) return;
        searchItem.setVisibility(count >= SEARCH_FROM ? View.VISIBLE : View.GONE);
    }

    public NewsHiddenChannelsActivity(org.telegram.messenger.Utilities.Callback<Integer> onChanged) {
        this(-1, onChanged);
    }

    NewsHiddenChannelsActivity(int initialCount, org.telegram.messenger.Utilities.Callback<Integer> onChanged) {
        count = initialCount;
        this.onChanged = onChanged;
    }

    private NewsSettings.Owner settingsOwner;

    @Override
    public boolean onFragmentCreate() {
        settingsOwner = NewsSettings.Owner.capture(currentAccount);
        hidden.addAll(NewsSettings.getHiddenChannels(currentAccount));
        if (count < 0) count = hidden.size();
        ArrayList<Long> missing = new ArrayList<>();
        for (Long chatId : hidden) {
            if (getMessagesController().getChat(chatId) == null) missing.add(chatId);
        }
        if (!missing.isEmpty()) {
            int account = currentAccount;
            NewsSettings.Owner owner = settingsOwner;
            org.telegram.messenger.MessagesStorage storage = getMessagesStorage();
            storage.getStorageQueue().postRunnable(() -> {
                if (!owner.current(account)) return;
                ArrayList<TLGen_Chat> cached = new ArrayList<>();
                try {
                    storage.getChatsInternal(TextUtils.join(",", missing), cached);
                } catch (Exception error) {
                    org.telegram.messenger.FileLog.e(error);
                    return;
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (isFinished || isFinishing() || settingsOwner != owner || !owner.current(currentAccount)) return;
                    boolean changed = false;
                    for (TLGen_Chat chat : cached) {
                        if (hidden.contains(chat.id) && getMessagesController().getChat(chat.id) == null) {
                            getMessagesController().putChat(chat, true);
                            changed = true;
                        }
                    }
                    if (changed && listView != null) listView.adapter.update(false);
                });
            });
        }
        getNotificationCenter().addObserver(this, NotificationCenter.newsSettingsUpdated);
        load(true);
        return super.onFragmentCreate();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id != NotificationCenter.newsSettingsUpdated || account != currentAccount
                || isFinished || isFinishing() || !settingsOwner.current(account)
                || args.length < 3 || args[0] != NewsSettings.HIDDEN_CHANGED) return;
        long chatId = (Long) args[1];
        if (restoring.contains(chatId)) return;
        if ((boolean) args[2]) {
            load(true);
        } else {
            hidden.remove(chatId);
            int total = NewsSettings.hiddenTotal(account);
            count = total >= 0 ? total : Math.max(0, count - 1);
            if (listView != null) listView.adapter.update(true);
            updateSearchVisibility();
        }
    }

    private void load(boolean reset) {
        if (isFinished || !settingsOwner.current(currentAccount)) return;
        if (reset) {
            if (requestId != 0) getConnectionsManager().cancelRequest(requestId, true);
            requestId = 0;
            loading = false;
            nextOffset = "";
            endReached = false;
        }
        if (loading || endReached || searchRunnable != null) return;
        final int generation = ++pageGeneration;
        final long version = NewsSettings.hiddenVersion(currentAccount);
        loading = true;
        final String q = TextUtils.isEmpty(query) ? null : query;
        TLMethod_feed_getHiddenChannels req = new TLMethod_feed_getHiddenChannels();
        req.query = q;
        req.offset = nextOffset == null ? "" : nextOffset;
        req.limit = PAGE;
        final boolean first = TextUtils.isEmpty(req.offset);
        requestId = getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (isFinished || isFinishing() || generation != pageGeneration || !settingsOwner.current(currentAccount)) return;
            requestId = 0;
            loading = false;
            if (!TextUtils.equals(q, TextUtils.isEmpty(query) ? null : query)) return;
            if (version != NewsSettings.hiddenVersion(currentAccount)) {
                load(true);
                return;
            }
            if (error != null || !(response instanceof TLGen_feed_HiddenChannels)) {
                if (first && !TextUtils.equals(displayedQuery, q)) hidden.clear();
                loadFailed = true;
                endReached = true;
                if (listView != null) listView.adapter.update(true);
                return;
            }
            loadFailed = false;
            displayedQuery = q;
            TLGen_feed_HiddenChannels result = (TLGen_feed_HiddenChannels) response;
            getMessagesController().putUsers(result.users, false);
            getMessagesController().putChats(result.chats, false);
            if (first) hidden.clear();
            for (TLGen_feed_HiddenChannel item : result.items) {
                long chatId = item.peer == null ? 0 : -DialogObject.getPeerDialogId(item.peer);
                if (chatId > 0 && !hidden.contains(chatId)) hidden.add(chatId);
            }
            nextOffset = result.next_offset;
            endReached = TextUtils.isEmpty(result.next_offset);
            loaded = true;
            if (q == null) {
                count = result.count;
                NewsSettings.acceptHiddenTotal(currentAccount, count);
                if (endReached && hidden.size() == count) NewsSettings.setHiddenChannels(currentAccount, hidden);
            }
            if (listView != null) listView.adapter.update(true);
            updateSearchVisibility();
        }));
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        org.telegram.ui.ActionBar.SimpleActionBarMenu menu = simpleActionBar.createMenu();
        searchItem = menu.addItem(0, R.drawable.outline_header_search).setIsSearchField(true).setActionBarMenuItemSearchListener(new org.telegram.ui.ActionBar.ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onSearchExpand() {
                searching = true;
            }

            @Override
            public void onSearchCollapse() {
                searching = false;
                setQuery(null);
                updateSearchVisibility();
            }

            @Override
            public void onTextChanged(android.widget.EditText editText) {
                setQuery(editText.getText().toString().trim());
            }
        });
        searchItem.setSearchFieldHint(getString(R.string.Search));
        updateSearchVisibility();
        listView.addOnScrollListener(new androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@androidx.annotation.NonNull androidx.recyclerview.widget.RecyclerView recyclerView, int dx, int dy) {
                if (loading || endReached || !loaded) return;
                int last = listView.layoutManager.findLastVisibleItemPosition();
                if (last >= listView.adapter.getItemCount() - 6) load(false);
            }
        });
        return fragmentView;
    }

    private void setQuery(String text) {
        String q = TextUtils.isEmpty(text) ? null : text;
        if (TextUtils.equals(q, query)) return;
        query = q;
        loadFailed = false;
        pageGeneration++;
        if (searchRunnable != null) AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        searchRunnable = () -> {
            searchRunnable = null;
            load(true);
        };
        AndroidUtilities.runOnUIThread(searchRunnable, q == null ? 0 : 300);
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.newsSettingsUpdated);
        pageGeneration++;
        if (searchRunnable != null) AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        if (requestId != 0) getConnectionsManager().cancelRequest(requestId, true);
        super.onFragmentDestroy();
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.NewsSettingsHidden);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (count == 0 && TextUtils.isEmpty(query)) {
            if (!leavingEmpty && loaded) items.add(UItem.asButton(-1, getString(R.string.NewsSettingsHiddenEmpty)).setEnabled(false));
        } else {
            for (Long chatId : hidden) items.add(ChannelRow.of(chatId, this::showRowMenu));
            if (!loadFailed && hidden.isEmpty() && loaded && !loading) items.add(UItem.asButton(-1, getString(R.string.NoResult)).setEnabled(false));
            if (!endReached && loaded) items.add(UItem.asFlicker(-2, org.telegram.ui.Components.FlickerLoadingView.USERS_TYPE));
        }
        if (loadFailed) items.add(UItem.asButton(RETRY, getString(R.string.Retry)));
        items.add(UItem.asShadow(getString(R.string.NewsSettingsHiddenInfo)));
    }

    private void showRowMenu(long chatId, View anchor) {
        org.telegram.ui.Components.ItemOptions.makeOptions(this, anchor)
            .setScrimViewBackground(org.telegram.ui.ActionBar.Theme.createRoundRectDrawable(AndroidUtilities.dp(16), getThemedColor(org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhite)))
            .setDimAlpha(0x33)
            .setGravity(android.view.Gravity.RIGHT)
            .add(R.drawable.msg_message, getString(R.string.NewsSettingsShowInNews), () -> unhide(chatId))
            .add(R.drawable.msg_viewintopic, getString(R.string.OpenChannel2), () -> openChannel(chatId))
            .show();
    }

    private void openChannel(long chatId) {
        if (isFinished || isFinishing() || !settingsOwner.current(currentAccount)) return;
        android.os.Bundle args = new android.os.Bundle();
        args.putLong("chat_id", chatId);
        if (getMessagesController().checkCanOpenChat(args, this)) presentFragment(new ChatActivity(args));
    }

    private boolean leavingEmpty;

    private void unhide(long chatId) {
        if (isFinished || isFinishing() || !settingsOwner.current(currentAccount)
                || !hidden.contains(chatId) || !restoring.add(chatId)) return;
        NewsSettings.setChannelHidden(currentAccount, chatId, false, error -> {
            if (!settingsOwner.current(currentAccount) || !restoring.remove(chatId)) return;
            if (error != null) {
                if (!isFinished && !isFinishing()) BulletinFactory.of(this).showForError(error);
                return;
            }
            onUnhidden(chatId);
        });
    }

    private void onUnhidden(long chatId) {
        hidden.remove(chatId);
        int total = NewsSettings.hiddenTotal(currentAccount);
        count = total >= 0 ? total : Math.max(0, count - 1);
        if (count == 0) leavingEmpty = true;
        if (onChanged != null) onChanged.run(count);
        if (isFinished || isFinishing()) return;
        if (listView != null) listView.adapter.update(true);
        updateSearchVisibility();
        TLGen_Chat chat = getMessagesController().getChat(chatId);
        final CharSequence toast = chat == null ? null :
            AndroidUtilities.replaceTags(LocaleController.formatString(R.string.NewsSettingsUnhidden, chat.title));
        if (count == 0) {
            final org.telegram.ui.ActionBar.BaseFragment previous = getParentLayout() != null && getParentLayout().getFragmentStack().size() > 1
                ? getParentLayout().getFragmentStack().get(getParentLayout().getFragmentStack().size() - 2) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished || isFinishing() || !leavingEmpty || count != 0 || !settingsOwner.current(currentAccount)) return;
                finishFragment();
                if (previous != null && toast != null) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!previous.isFinished && settingsOwner.current(currentAccount)) NewsIcons.showFeedback(previous, true, toast);
                    }, 60);
                }
            }, 300);
            return;
        }
        if (toast != null) NewsIcons.showFeedback(this, true, toast);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == RETRY && loadFailed) {
            loadFailed = endReached = false;
            load(false);
            if (listView != null) listView.adapter.update(true);
        } else if (item.dialogId != 0) openChannel(item.dialogId);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    public static class ChannelRow extends UItem.UItemFactory<ManageChatUserCell> {
        static { setup(new ChannelRow()); }

        @Override
        public ManageChatUserCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            ManageChatUserCell cell = new ManageChatUserCell(context, 6, 2, true, resourcesProvider);
            for (int i = 0; i < cell.getChildCount(); i++) {
                View child = cell.getChildAt(i);
                if (child instanceof android.widget.ImageView && getString(R.string.AccDescrUserOptions).contentEquals(String.valueOf(child.getContentDescription()))) {
                    android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) child.getLayoutParams();
                    lp.width = AndroidUtilities.dp(50);
                    child.setLayoutParams(lp);
                    child.setTranslationX(LocaleController.isRTL ? AndroidUtilities.dp(2.7f) : -AndroidUtilities.dp(2.7f));
                    child.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
                }
            }
            return cell;
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ManageChatUserCell cell = (ManageChatUserCell) view;
            final long chatId = item.dialogId;
            @SuppressWarnings("unchecked") final org.telegram.messenger.Utilities.Callback2<Long, View> menu = (org.telegram.messenger.Utilities.Callback2<Long, View>) item.object;
            cell.setDelegate((c, click) -> {
                if (click) menu.run(chatId, c);
                return true;
            });
            TLGen_Chat chat = org.telegram.messenger.MessagesController.getInstance(adapter.currentAccount).getChat(chatId);
            CharSequence status = chat != null && chat.participants_count > 0
                ? LocaleController.formatPluralStringComma("Subscribers", chat.participants_count)
                : getString(R.string.ChannelPublic);
            cell.setData(chat, chat != null ? chat.title : "", status, divider);
        }

        public static UItem of(long chatId, org.telegram.messenger.Utilities.Callback2<Long, View> menu) {
            UItem item = UItem.ofFactory(ChannelRow.class);
            item.dialogId = chatId;
            item.object = menu;
            return item;
        }

        @Override
        public boolean isClickable() {
            return true;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.dialogId == b.dialogId;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.dialogId == b.dialogId;
        }
    }
}
