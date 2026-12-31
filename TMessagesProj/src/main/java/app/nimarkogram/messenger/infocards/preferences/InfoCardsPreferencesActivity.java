/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.preferences;

import android.content.Context;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.SparseArray;
import android.view.KeyEvent;
import android.view.View;

import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

import androidx.recyclerview.widget.LinearSmoothScroller;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.RecyclerListView;

import app.nimarkogram.messenger.preferences.BasePreferencesActivity;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.infocards.InfoCardBackSwipe;
import app.nimarkogram.messenger.infocards.InfoCardRegistry;
import app.nimarkogram.messenger.infocards.custom.CustomCardEditorActivity;
import app.nimarkogram.messenger.infocards.custom.UserCards;
import app.nimarkogram.messenger.infocards.InfoCardType;
import app.nimarkogram.messenger.infocards.InfoCardsConfig;

public class InfoCardsPreferencesActivity extends BasePreferencesActivity
        implements InfoCardRowView.Listener, NotificationCenter.NotificationCenterDelegate {

    private static final int ID_ENABLED            = 100;
    private static final int ID_INFINITE_SCROLL    = 101;
    private static final int ID_AUTO_SCROLL        = 102;

    private static final int ID_SIDE               = 103;
    private static final int ID_CARD_BASE          = 1000;
    private static final int ID_CREATE_CUSTOM      = 104;

    private int activeReorderSectionId = -1;
    private boolean waitingForCatalog, createWhenReady;
    private final Runnable retryCatalog = this::retryCatalog;
    private int createdCardId;
    private final Runnable revealCreatedCard = this::revealCreatedCard;

    private static final String[] CURRENCIES = {
            "AUTO", "USD", "EUR", "RUB", "GBP", "UAH", "KZT", "PLN", "TRY", "CNY", "JPY", "BYN", "INR"
    };

    private final SparseArray<InfoCardRowView> rows = new SparseArray<>();

    private final Runnable refreshOverlayColors = this::refreshOverlayColors;

    @Override
    public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewTheme);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.infoCardsLayoutChanged);
        return true;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.infoCardsLayoutChanged) {
            if ((waitingForCatalog || createWhenReady) && listView != null && InfoCardRegistry.prepareForDisplay()) {
                if (waitingForCatalog) listView.adapter.update(true);
                if (createWhenReady) createCard();
            }
            return;
        }
        if (id != NotificationCenter.didSetNewTheme || fragmentView == null || Theme.isAnimatingColor()) return;
        AndroidUtilities.cancelRunOnUIThread(refreshOverlayColors);
        AndroidUtilities.runOnUIThread(refreshOverlayColors);
    }

    private void refreshOverlayColors() {
        if (fragmentView == null || listView == null) return;
        for (ThemeDescription description : getThemeDescriptions()) {
            description.setColor(Theme.getColor(description.getCurrentKey(), getResourceProvider()), false, false);
        }
        actionBar.updateColors();
        for (int i = 0; i < rows.size(); i++) rows.valueAt(i).updateColors();
        refreshAttachedColors(listView);
        listView.invalidate();
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> descriptions = super.getThemeDescriptions();
        descriptions.add(new ThemeDescription(listView, 0, new Class[]{HeaderCell.class},
                new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlueHeader));
        descriptions.add(new ThemeDescription(listView, 0, new Class[]{TextInfoPrivacyCell.class},
                new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayText4));
        descriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class},
                new String[]{"textView"}, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        descriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class},
                new String[]{"valueTextView"}, null, null, null, Theme.key_windowBackgroundWhiteGrayText2));
        descriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class},
                new String[]{"checkBox"}, null, null, null, Theme.key_switchTrack));
        descriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell.class},
                new String[]{"checkBox"}, null, null, null, Theme.key_switchTrackChecked));
        return descriptions;
    }

    private static void refreshAttachedColors(View view) {
        if (view instanceof Theme.Colorable && !(view instanceof InfoCardRowView)) {
            ((Theme.Colorable) view).updateColors();
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) refreshAttachedColors(group.getChildAt(i));
        }
    }
    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.NM_CARDS_Title);
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        listView.listenReorder(this::onReordered);
        listView.allowReorder(true);
        listView.addOnItemTouchListener(new InfoCardBackSwipe(this,
                () -> fragmentView == view && !listView.isReordering()
                        && listView.getScrollState() == RecyclerListView.SCROLL_STATE_IDLE ? view : null));
        return view;
    }

    @Override
    protected boolean overlaysInAppNotifications() {
        return true;
    }

    @Override
    protected boolean diffItemsOnResume() {
        return true;
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        if (listView != null) {
            listView.setPadding(listView.getPaddingLeft(), listView.getPaddingTop(), listView.getPaddingRight(), bottom);
            listView.setClipToPadding(false);
        }
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewTheme);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.infoCardsLayoutChanged);
        cancelPendingCardActions();
        AndroidUtilities.cancelRunOnUIThread(refreshOverlayColors);
        rows.clear();
        super.onFragmentDestroy();
    }

    private InfoCardRowView getRow(InfoCardRegistry.CardInfo info, boolean active) {
        InfoCardRowView row = rows.get(info.id);
        if (row == null) {
            row = new InfoCardRowView(getParentActivity(), getResourceProvider());
            row.setListener(this);
            rows.put(info.id, row);
        }

        row.bind(info, active, InfoCardRegistry.isUserCard(info.id) || active && hasOptions(info.id));
        return row;
    }

    private static boolean hasOptions(int id) {
        return id == InfoCardType.TON.id || id == InfoCardType.USD.id;
    }

    private void retryCatalog() {
        if (!waitingForCatalog || isPaused() || isFinished || listView == null) return;
        long delay = InfoCardRegistry.customStoreRetryDelay();
        if (delay > 0) {
            AndroidUtilities.runOnUIThread(retryCatalog, delay);
        } else {
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean awaitingSearchItem(int itemId) {
        return itemId > ID_CARD_BASE && waitingForCatalog && !isFinished
                && InfoCardsConfig.isEnabled() && !InfoCardRegistry.isCustomStoreUnavailable();
    }

    private boolean layoutReady() {
        return !waitingForCatalog && UserCards.isLoaded() && InfoCardsConfig.isEnabled();
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean enabled = InfoCardsConfig.isEnabled();
        AndroidUtilities.cancelRunOnUIThread(retryCatalog);
        boolean prepared = InfoCardRegistry.prepareForDisplay();
        waitingForCatalog = !prepared || !UserCards.isLoaded();
        activeReorderSectionId = -1;
        if (prepared && waitingForCatalog && !isPaused() && !isFinished) {
            AndroidUtilities.runOnUIThread(retryCatalog, Math.max(1L, InfoCardRegistry.customStoreRetryDelay()));
        }
        for (int i = rows.size() - 1; !waitingForCatalog && i >= 0; i--) {
            if (!InfoCardRegistry.isRegistered(rows.keyAt(i))) rows.removeAt(i);
        }

        items.add(UItem.asHeader(-1, LocaleController.getString(R.string.NM_CARDS_GeneralHeader)));
        items.add(UItem.asCheck(ID_ENABLED, LocaleController.getString(R.string.NM_CARDS_Enable))
                .setChecked(enabled));

        if (enabled) {
            items.add(UItem.asCheck(ID_INFINITE_SCROLL,
                            LocaleController.getString(R.string.NM_CARDS_InfiniteScroll))
                    .setChecked(InfoCardsConfig.isInfiniteScrolling()));

            items.add(UItem.asCheck(ID_AUTO_SCROLL,
                            LocaleController.getString(R.string.NM_CARDS_AutoScroll))
                    .setChecked(InfoCardsConfig.isAutoScroll()));

        }

        UItem sideItem = SettingsActivity.SettingCell.Factory.of(ID_SIDE, 0, 0, 0,
                LocaleController.getString(R.string.NM_CARDS_Side),
                LocaleController.getString(R.string.NM_SettingsDesc_CardsSide),
                LocaleController.getString(InfoCardsConfig.isOnLeft()
                        ? R.string.NM_CARDS_SideLeft : R.string.NM_CARDS_SideRight));
        items.add(SettingsActivity.SettingCell.Factory.withDividers(sideItem));

        items.add(UItem.asShadow(-7, null));
        items.add(UItem.asHeader(-8, LocaleController.getString(R.string.NM_CardsCustom_MyCards)));
        UItem lastCardAction = SettingsActivity.SettingCell.Factory.of(ID_CREATE_CUSTOM, 0, 0, R.drawable.msg_add,
                LocaleController.getString(R.string.NM_CardsCustom_Create), LocaleController.getString(R.string.NM_PV_CardNew));
        items.add(lastCardAction);
        if (!enabled && !waitingForCatalog) {
            for (InfoCardRegistry.CardInfo card : InfoCardRegistry.all()) {
                if (InfoCardRegistry.isUserCard(card.id)) {
                    lastCardAction = CardActionCell.Factory.item(ID_CARD_BASE + card.id,
                            R.drawable.msg_stats, card.getName());
                    items.add(lastCardAction);
                }
            }
        }
        lastCardAction.hideDivider = true;

        if (waitingForCatalog) {
            items.add(UItem.asShadow(-6, LocaleController.getString(prepared
                    ? R.string.NM_CARDS_EditorStorageError : R.string.Loading)));
            return;
        }

        if (enabled) {
            final List<Integer> active = InfoCardsConfig.getActiveCards();
            final List<Integer> hidden = InfoCardsConfig.getHiddenCards();

            items.add(UItem.asShadow(-2, null));
            items.add(UItem.asHeader(-3, LocaleController.getString(R.string.NM_CARDS_ActiveHeader)));

            activeReorderSectionId = adapter.reorderSectionStart();
            for (int pillId : active) {
                InfoCardRegistry.CardInfo info = InfoCardRegistry.get(pillId);
                if (info == null) continue;
                items.add(UItem.asCustom(ID_CARD_BASE + pillId, getRow(info, true)));
            }
            adapter.reorderSectionEnd();

            if (!hidden.isEmpty()) {
                items.add(UItem.asShadow(-4, null));
                items.add(UItem.asHeader(-5, LocaleController.getString(R.string.NM_CARDS_HiddenHeader)));
                for (int pillId : hidden) {
                    InfoCardRegistry.CardInfo info = InfoCardRegistry.get(pillId);
                    if (info == null) continue;
                    items.add(UItem.asCustom(ID_CARD_BASE + pillId, getRow(info, false)));
                }
            }
        }

        items.add(UItem.asShadow(-6, enabled && InfoCardsConfig.getActiveCards().size() > 1
                ? LocaleController.getString(R.string.NM_PV_CardHelp) : null));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item == null) return;
        final int id = item.id;

        if (id == ID_CREATE_CUSTOM) {
            createCard();
        } else if (id >= ID_CARD_BASE + UserCards.FIRST_ID && !waitingForCatalog
                && UserCards.isLoaded() && InfoCardRegistry.isUserCard(id - ID_CARD_BASE)) {
            openSavedCard(id - ID_CARD_BASE);
        } else if (id == ID_ENABLED) {
            InfoCardsConfig.setEnabled(!InfoCardsConfig.isEnabled());
            item.setChecked(InfoCardsConfig.isEnabled());
            updateCheckState(view, item.checked);
            reload();
        } else if (id == ID_SIDE) {
            ArrayList<String> labels = new ArrayList<>();
            labels.add(LocaleController.getString(R.string.NM_CARDS_SideRight));
            labels.add(LocaleController.getString(R.string.NM_CARDS_SideLeft));
            PopupHelper.show(labels, LocaleController.getString(R.string.NM_CARDS_Side),
                    InfoCardsConfig.getSide(), getParentActivity(), i -> {
                        InfoCardsConfig.setSide(i);
                        reload();
                    }, getResourceProvider());
        } else if (id == ID_INFINITE_SCROLL) {
            boolean v = !InfoCardsConfig.isInfiniteScrolling();
            InfoCardsConfig.setInfiniteScrolling(v);
            item.setChecked(v);
            updateCheckState(view, v);
        } else if (id == ID_AUTO_SCROLL) {
            boolean v = !InfoCardsConfig.isAutoScroll();
            InfoCardsConfig.setAutoScroll(v);
            item.setChecked(v);
            updateCheckState(view, v);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.infoCardsSettingsChanged);
        }
    }

    @Override
    public void onToggle(int pillId, boolean active) {
        if (!layoutReady()) return;
        if (!(active ? moveToActive(pillId) : moveToHidden(pillId))) return;
        InfoCardRowView row = rows.get(pillId);
        if (row != null) row.animateAcceptedToggle(active);
        reload();
    }

    @Override
    public void onBodyTap(int pillId) {
        if (!layoutReady()) return;
        if (InfoCardRegistry.isUserCard(pillId)) {
            openSavedCard(pillId);
            return;
        }

        if (!InfoCardsConfig.isCardActive(pillId) || !hasOptions(pillId)) return;
        showCurrencyPicker(pillId);
    }

    private void createCard() {
        if (!InfoCardRegistry.prepareForDisplay()) {
            waitingForCatalog = true;
            createWhenReady = true;
            return;
        }
        createWhenReady = false;
        if (!UserCards.isLoaded()) {
            showCreateCardRejection(R.string.NM_CARDS_EditorStorageError);
            return;
        }
        CustomCardEditorActivity editor = CustomCardEditorActivity.fromQuickInfo(this, this::showCreateCardRejection);
        if (editor != null) presentFragment(editor);
    }

    public void onCardCreated(int id) {
        createdCardId = id;
    }

    @Override public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        if (createdCardId != 0 && listView != null) listView.postOnAnimation(revealCreatedCard);
    }

    private void revealCreatedCard() {
        int id = createdCardId;
        createdCardId = 0;
        if (id == 0 || isPaused() || !isLastFragment() || listView == null || !listView.isAttachedToWindow()) return;
        int position = listView.findPositionByItemId(ID_CARD_BASE + id);
        if (position < 0 || position >= layoutManager.findFirstCompletelyVisibleItemPosition()
                && position <= layoutManager.findLastCompletelyVisibleItemPosition()) return;
        if (!ContentPageMotion.enabled()) {
            layoutManager.scrollToPosition(position);
            return;
        }
        LinearSmoothScroller scroller = new LinearSmoothScroller(listView.getContext()) {
            @Override
            protected float calculateSpeedPerPixel(DisplayMetrics metrics) {
                return 55f / metrics.densityDpi;
            }
        };
        scroller.setTargetPosition(position);
        layoutManager.startSmoothScroll(scroller);
    }

    @Override public void onPause() {
        cancelPendingCardActions();
        super.onPause();
    }

    private void cancelPendingCardActions() {
        AndroidUtilities.cancelRunOnUIThread(retryCatalog);
        createWhenReady = false;
        createdCardId = 0;
        if (listView != null) listView.removeCallbacks(revealCreatedCard);
    }

    private void showCreateCardRejection(int message) {
        Context context = getContext();
        if (context == null) return;
        showDialog(new AlertDialog.Builder(context, getResourceProvider())
                .setTitle(LocaleController.getString(R.string.NM_CardsCustom_Create))
                .setMessage(LocaleController.getString(message))
                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                .create());
    }

    private static final class CardActionCell extends TextCell {
        private UniversalRecyclerView list;
        private int itemId;

        CardActionCell(Context context, Theme.ResourcesProvider resources) {
            super(context, 21, false, false, resources);
            useSettingsIcons();
            setFocusable(true);
        }

        private int currentActionPosition() {
            if (list == null || getParent() != list || !isAttachedToWindow() || !isShown()
                    || getWindowVisibility() != View.VISIBLE || !isEnabled()) return -1;
            int position = list.getChildAdapterPosition(this);
            UItem item = list.adapter.getItem(position);
            return item != null && item.id == itemId && item.enabled ? position : -1;
        }

        private boolean activateCardAction() {
            int position = currentActionPosition();
            if (position < 0) return false;
            list.clickItem(this, position);
            return true;
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            boolean available = currentActionPosition() >= 0;
            info.setClassName(Button.class.getName());
            info.setClickable(available);
            if (!available) info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (action == AccessibilityNodeInfo.ACTION_CLICK) return activateCardAction();
            return super.performAccessibilityAction(action, arguments);
        }

        private static boolean isActivationKey(int keyCode) {
            return keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_SPACE
                    || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER;
        }

        @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (isActivationKey(keyCode) && event.hasNoModifiers() && currentActionPosition() >= 0) return true;
            return super.onKeyDown(keyCode, event);
        }

        @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
            if (isActivationKey(keyCode) && event.hasNoModifiers() && !event.isCanceled()) return activateCardAction();
            return super.onKeyUp(keyCode, event);
        }

        private static final class Factory extends UItem.UItemFactory<CardActionCell> {
            static { setup(new Factory()); }

            static UItem item(int id, int icon, CharSequence label) {
                UItem item = UItem.ofFactory(Factory.class);
                item.id = id;
                item.text = label;
                item.iconResId = icon;
                return item;
            }

            @Override public boolean equals(UItem a, UItem b) {
                return a.id == b.id;
            }

            @Override public boolean contentsEquals(UItem a, UItem b) {
                return a.enabled == b.enabled && a.itemEquals(b);
            }

            @Override public CardActionCell createView(Context context, RecyclerListView recycler, int account,
                    int guid, Theme.ResourcesProvider resources) {
                return new CardActionCell(context, resources);
            }

            @Override public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter,
                    UniversalRecyclerView recycler) {
                CardActionCell cell = (CardActionCell) view;
                cell.list = recycler;
                cell.itemId = item.id;
                cell.setTextAndIcon(item.text, item.iconResId, divider);
                cell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                cell.setEnabled(item.enabled, true);
            }
        }
    }

    private void openSavedCard(int pillId) {
        CustomCardEditorActivity editor = new CustomCardEditorActivity(pillId);
        editor.setCurrentAccount(getCurrentAccount());
        presentFragment(editor);
    }

    private void showCurrencyPicker(int pillId) {
        ArrayList<String> currencies = new ArrayList<>();
        for (String currency : CURRENCIES) {
            if (InfoCardsConfig.isTargetCurrencyAllowed(pillId, currency)) currencies.add(currency);
        }
        ArrayList<String> labels = new ArrayList<>(currencies);
        labels.set(0, LocaleController.getString(R.string.Default));
        int selected = Math.max(0, currencies.indexOf(InfoCardsConfig.getTargetCurrency(pillId)));
        PopupHelper.show(labels, LocaleController.getString(R.string.NM_CARDS_Title), selected, getParentActivity(), i -> {
            InfoCardsConfig.setTargetCurrency(pillId, currencies.get(i));
            reload();
        });
    }

    private boolean moveToHidden(int pillId) {
        List<Integer> active = InfoCardsConfig.getActiveCards();
        List<Integer> hidden = InfoCardsConfig.getHiddenCards();
        if (active.size() <= 1 || !active.remove((Integer) pillId)) return false;
        if (!hidden.contains(pillId)) hidden.add(pillId);
        InfoCardsConfig.setLayout(active, hidden);
        return true;
    }

    private boolean moveToActive(int pillId) {
        List<Integer> active = InfoCardsConfig.getActiveCards();
        List<Integer> hidden = InfoCardsConfig.getHiddenCards();
        if (!hidden.remove((Integer) pillId)) return false;
        if (!active.contains(pillId)) active.add(pillId);
        InfoCardsConfig.setLayout(active, hidden);
        return true;
    }

    private void onReordered(int sectionId, ArrayList<UItem> reordered) {
        if (sectionId < 0 || sectionId != activeReorderSectionId || !layoutReady()) return;
        List<Integer> currentActive = InfoCardsConfig.getActiveCards();
        HashSet<Integer> remaining = new HashSet<>(currentActive);
        ArrayList<Integer> newActive = new ArrayList<>();
        for (UItem it : reordered) {
            if (it.id >= ID_CARD_BASE && remaining.remove(it.id - ID_CARD_BASE)) {
                newActive.add(it.id - ID_CARD_BASE);
            }
        }
        if (newActive.isEmpty()) return;
        for (int id : currentActive) {
            if (remaining.contains(id)) newActive.add(id);
        }
        if (!currentActive.equals(newActive)) {
            InfoCardsConfig.setLayout(newActive, InfoCardsConfig.getHiddenCards());
        }
    }

    private void reload() {
        if (listView == null) return;
        listView.adapter.reorderDone();
        updateItemsAfterToggle();
    }

}
