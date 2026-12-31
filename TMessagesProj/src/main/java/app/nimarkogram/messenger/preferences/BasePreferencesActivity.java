/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import app.nimarkogram.messenger.ui.RestartBulletin;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import app.nimarkogram.messenger.utils.AppRestartHelper;
import android.widget.EditText;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.core.view.ViewCompat;
import app.nimarkogram.messenger.utils.ui.PopupUtils;
import androidx.core.util.Consumer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.DialogRadioCell;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

public abstract class BasePreferencesActivity extends BaseFragment {
    protected LinearLayoutManager layoutManager;
    protected UniversalRecyclerView listView;
    private Integer initialSearchItemId;
    private SettingsSearchHighlight searchHighlight;
    private int listWorkGeneration;
    private Runnable initialSearchScroll;
    private boolean toggleRowsRefreshPending;
    private final Runnable toggleRowsRefresh = () -> {
        toggleRowsRefreshPending = false;
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    };

    private record SearchPosition(Object key, int index, int offset) {}
    private SearchPosition restoredPosition;
    private int searchAccount = -1;
    private long searchUser;
    private int searchLogin;

    protected final void bindSearchSession() {
        restoredPosition = null;
        searchAccount = currentAccount;
        searchUser = getUserConfig().getClientUserId();
        searchLogin = getUserConfig().loginTime;
    }

    protected final boolean isSearchSessionCurrent() {
        return !isFinished && currentAccount == searchAccount && currentAccount == UserConfig.selectedAccount
                && searchUser != 0 && searchUser == getUserConfig().getClientUserId() && searchLogin == getUserConfig().loginTime;
    }

    protected final class SavedSearch {
        public final String text;
        private final boolean focused;
        private final int start, end;
        private final Function<UItem, Object> key;
        private SearchPosition position;

        public SavedSearch(EditText field, UniversalRecyclerView results, int top, Function<UItem, Object> key) {
            text = field.getText().toString();
            focused = field.hasFocus();
            start = field.getSelectionStart();
            end = field.getSelectionEnd();
            this.key = key;
            if (results == null) return;
            LinearLayoutManager layout = results.layoutManager;
            if (restoredPosition != null && layout.hasPendingScrollPosition(restoredPosition.index(), restoredPosition.offset())) {
                position = restoredPosition;
                return;
            }
            if (results.hasPendingAdapterUpdates()) return;
            int first = layout.findFirstVisibleItemPosition();
            UItem item = results.adapter.getItem(first);
            View row = item == null ? null : layout.findViewByPosition(first);
            if (row == null) return;
            int offset = layout.getDecoratedTop(row) - ((RecyclerView.LayoutParams) row.getLayoutParams()).topMargin;
            offset += results.canScrollVertically(-1) ? top : -results.getPaddingTop();
            position = new SearchPosition(key.apply(item), first, offset);
        }

        public void restore(ActionBarMenuItem item, UniversalRecyclerView results, String query) {
            item.openSearch(false);
            item.setSearchFieldText(query, false);
            EditText field = item.getSearchField();
            if (!focused) {
                if (field.isAttachedToWindow()) {
                    field.clearFocus();
                } else {
                    field.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                        @Override public void onViewAttachedToWindow(View view) {
                            view.removeOnAttachStateChangeListener(this);
                            view.clearFocus();
                        }

                        @Override public void onViewDetachedFromWindow(View view) {}
                    });
                }
            }
            if (!text.equals(query)) field.selectAll();
            else if (start >= 0 && end >= 0) {
                field.setSelection(Math.min(start, field.length()), Math.min(end, field.length()));
            }
            if (position == null || position.key() == null) return;
            int index = position.index();
            UItem previous = results.adapter.getItem(index);
            if (previous == null || !position.key().equals(key.apply(previous))) {
                index = 0;
                while (index < results.adapter.getItemCount()) {
                    UItem row = results.adapter.getItem(index);
                    if (row != null && position.key().equals(key.apply(row))) break;
                    index++;
                }
                if (index == results.adapter.getItemCount()) return;
            }
            restoredPosition = new SearchPosition(position.key(), index, position.offset());
            results.layoutManager.scrollToPositionWithOffset(index, position.offset(), false);
        }
    }

    protected boolean isSamePreferenceTarget(UItem before, UItem now) {
        return before.id == now.id && before.viewType == now.viewType
                && (before.id != 0 || TextUtils.equals(before.text, now.text));
    }

    private final class PreferenceList extends UniversalRecyclerView {
        private final android.os.Handler taps = new android.os.Handler(android.os.Looper.getMainLooper());
        private final java.util.IdentityHashMap<View, UItem> displayed = new java.util.IdentityHashMap<>();
        private UItem downItem;
        private float downX, downY;

        PreferenceList() {
            super(BasePreferencesActivity.this, BasePreferencesActivity.this::fillItemsWithDescriptions, null, null);
            setInstantClick(true);
            useLayoutPositionOnClick = true;
            setOnItemClickListener((v, pos, x, y) -> {
                if (getPressedChildView() == v) {
                    UItem target = downItem;
                    float startX = downX;
                    float startY = downY;
                    taps.postDelayed(() -> {
                        View row = currentTarget(v, pos, target, startX, startY);
                        if (row != null) deliver(row, target, false, x, y);
                    }, android.view.ViewConfiguration.getPressedStateDuration());
                } else {
                    deliver(v, adapter.getItem(pos), false, x, y);
                }
            });
            setOnItemLongClickListener((v, pos) -> getPressedChildView() == v
                    ? deliver(v, downItem, true, downX - v.getX(), downY - v.getY())
                    : deliver(v, adapter.getItem(pos), true, 0, 0));
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            super.onWindowFocusChanged(hasFocus);
            if (!hasFocus) cancelClickRunnables(true);
        }

        @Override
        public void onChildAttachedToWindow(View child) {
            super.onChildAttachedToWindow(child);
            displayed.put(child, adapter.getItem(getChildAdapterPosition(child)));
        }

        @Override
        public void onChildDetachedFromWindow(View child) {
            displayed.remove(child);
            super.onChildDetachedFromWindow(child);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            boolean rebinding = hasPendingAdapterUpdates();
            super.onLayout(changed, l, t, r, b);
            if (rebinding && !hasPendingAdapterUpdates()) {
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    displayed.put(child, adapter.getItem(getChildAdapterPosition(child)));
                }
            }
        }

        private boolean canUsePage() {
            if (isPaused() || isFinished || hasShownSheet() || visibleDialog != null && visibleDialog.isShowing()) return false;
            if (isLastFragment()) return true;
            BaseFragment top = getParentLayout() == null ? null : getParentLayout().getLastFragment();
            return top instanceof org.telegram.ui.ViewPagerActivity pager && !pager.isPaused() && !pager.isFinished
                    && !pager.isPageTransitionRunning() && pager.getCurrentVisibleFragment() == BasePreferencesActivity.this
                    && pager.hasExposedPage(BasePreferencesActivity.this) && !pager.hasShownSheet()
                    && (pager.visibleDialog == null || !pager.visibleDialog.isShowing());
        }

        @Override
        protected boolean allowSelectChildAtPosition(float x, float y) {
            downX = x;
            downY = y;
            return super.allowSelectChildAtPosition(x, y);
        }

        @Override
        protected boolean allowSelectChildAtPosition(View child) {
            int position = getChildAdapterPosition(child);
            downItem = position == NO_POSITION ? displayed.get(child) : adapter.getItem(position);
            return downItem != null && downItem.enabled && child.isEnabled() && super.allowSelectChildAtPosition(child);
        }

        private View currentTarget(View original, int position, UItem target, float x, float y) {
            if (original.getParent() == this && original.isAttachedToWindow()) return original;
            if (target == null || target.id == 0 || hasPendingAdapterUpdates()) return null;
            View child = findChildViewUnder(x, y);
            return child != null && getChildAdapterPosition(child) == position ? child : null;
        }

        private boolean deliver(View v, UItem target, boolean held, float x, float y) {
            if (this != listView || !canUsePage()
                    || target == null || v == null || v.getParent() != this || !v.isAttachedToWindow()
                    || !v.isShown() || !v.isEnabled()) return false;
            int pos = getChildAdapterPosition(v);
            if (pos == NO_POSITION && hasPendingAdapterUpdates()) pos = getChildLayoutPosition(v);
            UItem item = adapter.getItem(pos);
            if (item == null || !item.enabled || !isSamePreferenceTarget(target, item)) return false;
            if (held) return BasePreferencesActivity.this.onLongClick(item, v, pos, x, y);
            BasePreferencesActivity.this.onClick(item, v, pos, x, y);
            return true;
        }

        @Override
        public void cancelClickRunnables(boolean uncheck) {
            super.cancelClickRunnables(uncheck);
            taps.removeCallbacksAndMessages(null);
            downItem = null;
        }

        @Override
        protected void onDetachedFromWindow() {
            cancelClickRunnables(true);
            super.onDetachedFromWindow();
        }
    }

    @Override
    public View createView(Context context) {
        cancelPendingListWork();
        initializeOptionStrings();
        this.actionBar.setBackButtonDrawable(new BackDrawable(false));
        this.actionBar.setAllowOverlayTitle(false);
        this.actionBar.setAllowWideSettingsTitle(true);
        this.actionBar.setTitle(hasHeaderCell() ? null : getTitle());
        this.actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int i) {
                if (i == -1) {
                    finishFragment();
                }
            }
        });
        FrameLayout frameLayout = new FrameLayout(context);
        frameLayout.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        if (this.actionBar.menu == null) {
            this.actionBar.createMenu();
        }
        UniversalRecyclerView universalRecyclerView = new PreferenceList();
        this.listView = universalRecyclerView;
        prepareListCallbacks();
        universalRecyclerView.setAccessibleItemClicks(true);
        universalRecyclerView.setTranslateSelector(true);
        universalRecyclerView.setSections(true);
        this.listView.adapter.setApplyBackground(false);
        if (hasHeaderCell()) {
            actionBar.setCastShadows(false);
            actionBar.setShadowAlpha(0);
            actionBar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        } else {
            actionBar.setAdaptiveBackground(listView);
        }
        this.layoutManager = universalRecyclerView.layoutManager;
        frameLayout.addView(this.listView, LayoutHelper.createFrame(-1, -1.0f));
        if (initialSearchItemId != null) {
            initialSearchScroll.run();
        }
        this.fragmentView = frameLayout;
        ViewCompat.setOnApplyWindowInsetsListener(frameLayout, this::onInsetsInternal);
        ViewCompat.requestApplyInsets(frameLayout);
        return frameLayout;
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> descriptions = super.getThemeDescriptions();
        if (descriptions == null) descriptions = new ArrayList<>();
        descriptions.add(new ThemeDescription(fragmentView, ThemeDescription.FLAG_BACKGROUND,
                null, null, null, null, Theme.key_windowBackgroundGray));
        descriptions.add(new ThemeDescription(actionBar, ThemeDescription.FLAG_BACKGROUND,
                null, null, null, null, hasHeaderCell() ? Theme.key_windowBackgroundGray : Theme.key_actionBarDefault));
        descriptions.add(new ThemeDescription(actionBar, ThemeDescription.FLAG_AB_TITLECOLOR,
                null, null, null, null, Theme.key_actionBarDefaultTitle));
        descriptions.add(new ThemeDescription(actionBar, ThemeDescription.FLAG_AB_ITEMSCOLOR,
                null, null, null, null, Theme.key_actionBarDefaultIcon));
        descriptions.add(new ThemeDescription(actionBar, ThemeDescription.FLAG_AB_SELECTORCOLOR,
                null, null, null, null, Theme.key_actionBarDefaultSelector));
        return descriptions;
    }
    public abstract void fillItems(ArrayList<UItem> arrayList, UniversalAdapter universalAdapter);

    private void fillItemsWithDescriptions(ArrayList<UItem> items, UniversalAdapter adapter) {
        fillItems(items, adapter);
        SettingsSearchIndex.applyDescriptions(this, items);
    }

    public abstract String getTitle();

    public boolean hasHeaderCell() {
        return false;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    public abstract void onClick(UItem uItem, View view, int i, float f, float f2);

    @Override
    public void onInsets(int i, int i2, int i3, int i4) {
        if (this.listView != null) {
            listView.setPadding(listView.getPaddingLeft(), listView.getPaddingTop(), listView.getPaddingRight(), i4);
            this.listView.setClipToPadding(false);
        }
    }

    public boolean onLongClick(UItem uItem, View view, int i, float f, float f2) {
        return SettingsLinks.share(this, uItem, view);
    }

    @Override
    public void onPause() {
        cancelRowActions();
        super.onPause();
        Bulletin.removeDelegate(this);
    }

    protected boolean diffItemsOnResume() {
        return false;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (this.listView != null) {
            this.listView.adapter.update(diffItemsOnResume());
        }
        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int i) {
                return getBottomInset();
            }

            @Override
            public int getTopOffset(int i) {
                if (hasHeaderCell()) {
                    return AndroidUtilities.statusBarHeight;
                }
                return 0;
            }
        });
    }

    public void scrollToItem(final int i) {
        if (searchHighlight != null) searchHighlight.run();
        searchHighlight = null;
        if (listView == null || listView.adapter == null || layoutManager == null) {
            return;
        }
        searchHighlight = new SettingsSearchHighlight(listView, i, () -> awaitingSearchItem(i));
    }

    protected boolean awaitingSearchItem(int itemId) {
        return false;
    }
    protected void updateItemsAfterToggle() {
        if (toggleRowsRefreshPending || listView == null) return;
        toggleRowsRefreshPending = true;
        listView.postOnAnimation(toggleRowsRefresh);
    }
    private void prepareListCallbacks() {
        final int generation = listWorkGeneration;
        initialSearchScroll = () -> {
            if (generation == listWorkGeneration && initialSearchItemId != null) scrollToItem(initialSearchItemId);
        };
    }
    private void cancelRowActions() {
        if (listView != null) {
            listView.cancelClickRunnables(true);
            listView.removeCallbacks(toggleRowsRefresh);
        }
        toggleRowsRefreshPending = false;
    }

    private void cancelPendingListWork() {
        ++listWorkGeneration;
        if (searchHighlight != null) {
            searchHighlight.run();
            searchHighlight = null;
        }
        cancelRowActions();
        if (listView != null) listView.removeCallbacks(initialSearchScroll);
        initialSearchScroll = null;
    }
    @Override
    public void clearViews() {
        cancelPendingListWork();
        listView = null;
        layoutManager = null;
        super.clearViews();
    }

    @Override
    public void onFragmentDestroy() {
        cancelPendingListWork();
        super.onFragmentDestroy();
    }

    public BasePreferencesActivity openAtSetting(int itemId) {
        prepareSettingsSearch(itemId);
        initialSearchItemId = itemId;
        return this;
    }

    protected void prepareSettingsSearch(int itemId) {
    }

    public void showCopyLinkOptions(View view, final String str) {
        showCopyLinkOptions(this, view, str);
    }

    static void showCopyLinkOptions(BaseFragment owner, View view, String str) {
        ItemOptions.makeOptions(owner, view)
                .add(R.drawable.msg_copy, LocaleController.getString(R.string.CopyLink), () -> {
                    if (AndroidUtilities.addToClipboard(str)) {
                        BulletinFactory.of(owner).createCopyBulletin(LocaleController.getString(R.string.LinkCopied)).show();
                    }
                })
                .add(R.drawable.msg_share, LocaleController.getString(R.string.ShareLink), () -> {
                    owner.showDialog(new ShareAlert(owner.getContext(), null, str, false, str, false, owner.getResourceProvider()));
                })
                .setLongPressSelectionEnabled(!(view.getParent() instanceof RecyclerListView))
                .setDrawScrim(false)
                .show();
    }

    public void showListDialog(final UItem uItem, final CharSequence[] charSequenceArr, int[] iArr, String str, final int i, final PopupUtils.OnItemClickListener onItemClickListener, boolean z, final boolean z2) {
        if (getParentActivity() == null) {
            return;
        }
        PopupUtils.showDialog(charSequenceArr, iArr, str, i, getContext(), (int i2) -> {
            if (z2 && i == i2) {
                return;
            }
            onItemClickListener.onClick(i2);
            View viewFindViewByItemId = listView.findViewByItemId(uItem.id);
            if (viewFindViewByItemId instanceof TextCell) {
                ((TextCell) viewFindViewByItemId).setValue(charSequenceArr[i2], true);
            } else if (viewFindViewByItemId instanceof SettingsActivity.SettingCell) {
                ((SettingsActivity.SettingCell) viewFindViewByItemId).setValue(charSequenceArr[i2]);
            }
            listView.adapter.update(true);
        }, getResourceProvider(), z);
    }

    public void showRestartBulletin() {
        RestartBulletin.show(this);
    }

    public void toggleBooleanSettingAndRefresh(UItem uItem, Consumer<Boolean> consumer) {
        boolean z = !uItem.checked;
        consumer.accept(Boolean.valueOf(z));
        uItem.setChecked(z);
        View viewFindViewByItemId = this.listView.findViewByItemId(uItem.id);
        if (viewFindViewByItemId instanceof CheckBoxCell) {
            ((CheckBoxCell) viewFindViewByItemId).setChecked(z, true);
        } else if (viewFindViewByItemId instanceof NotificationsCheckCell) {
            ((NotificationsCheckCell) viewFindViewByItemId).setChecked(z);
        } else if (viewFindViewByItemId instanceof TextCheckCell) {
            ((TextCheckCell) viewFindViewByItemId).setChecked(z);
        }
        updateItemsAfterToggle();
    }

    public static void updateCheckState(View view, boolean isChecked) {
        if (view instanceof NotificationsCheckCell) {
            ((NotificationsCheckCell) view).setChecked(isChecked);
        } else if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(isChecked);
        } else if (view instanceof DialogRadioCell) {
            ((DialogRadioCell) view).setChecked(isChecked, true);
        }
    }

    public int[] unBox(Collection<Integer> collection) {
        return collection.stream().mapToInt((ToIntFunction<Integer>) Integer::intValue).toArray();
    }

    public void initializeOptionStrings() {
    }

    protected UItem asPlainSettingsRow(int id, CharSequence title) {
        return UItem.asButton(id, title);
    }

    protected UItem asPlainSettingsRow(int id, CharSequence title, CharSequence value) {
        return UItem.asButton(id, title, value);
    }

    protected UItem asPlainSettingsRowWithSubtitle(int id, CharSequence title, CharSequence subtitle) {
        return SettingsActivity.SettingCell.Factory.of(id, 0, 0, 0, title, subtitle, null);
    }

    protected UItem asSettingsLink(int id, IconBackgroundColors colors, int icon, CharSequence title) {
        return SettingsActivity.SettingCell.Factory.of(id, colors.top, colors.bottom, icon, title);
    }

    protected UItem asSettingsLink(int id, IconBackgroundColors colors, int icon,
                                   CharSequence title, CharSequence subtitle) {
        return SettingsActivity.SettingCell.Factory.of(
                id, colors.top, colors.bottom, icon, title, subtitle, null);
    }

    protected UItem asSettingsValue(int id, IconBackgroundColors colors, int icon,
                                    CharSequence title, CharSequence value) {
        return SettingsActivity.SettingCell.Factory.of(
                id, colors.top, colors.bottom, icon, title, null, value);
    }

    public void showListDialog(UItem uItem, CharSequence[] charSequenceArr, int[] iArr, String str, int i, PopupUtils.OnItemClickListener onItemClickListener) {
        showListDialog(uItem, charSequenceArr, iArr, str, i, onItemClickListener, iArr == null, true);
    }

    public void showListDialog(UItem uItem, CharSequence[] charSequenceArr, String str, int i, PopupUtils.OnItemClickListener onItemClickListener) {
        showListDialog(uItem, charSequenceArr, null, str, i, onItemClickListener);
    }
}
