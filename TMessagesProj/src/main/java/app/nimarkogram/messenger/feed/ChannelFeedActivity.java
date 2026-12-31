// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;

import app.nimarkogram.messenger.feed.TimelineController;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ChatActivityContainer;
import org.telegram.ui.MainTabsActivity;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.Components.ItemOptions;

import app.nimarkogram.messenger.utils.ui.ModernOptionsSheet;

public final class ChannelFeedActivity extends FeedFragment implements MainTabsActivity.TabFragmentDelegate {
    private static final int CATEGORIES = 0x4e4601, EDIT = 0x4e4602;
    private ChatActivityContainer chat;
    private FeedCategoryTransition categoryMotion;
    private final ChatActivity.FeedPullHost categoryPull = new CategoryPull();
    private final FeedOpeningGate opening = new FeedOpeningGate(this::resumeDelayedFragmentAnimation);
    private boolean initialized, resumed, fullyVisible, observing;
    private TimelineController activeController, resumedController;
    private long generation;
    private BottomSheet choices;
    private ItemOptions feedOptions;
    private ActionBarMenuItem edit;
    private long tabMenuKeyTicket = -1;
    private MainTabsActivity mainTabsHost;
    private final Rect tabViewport = new Rect();
    private boolean nativeHeaderCovered;
    private int mainTabsBottomInset;
    private boolean newerScheduled, newerPending;
    private final Runnable newer = () -> {
        newerScheduled = false;
        if (!newerPending || !resumed || !fullyVisible || !isOwner() || !initialized || isChannelSearchOpen()) return;
        if (mainTabsHost != null && (mainTabsHost.isPageTransitionRunning()
                || mainTabsHost.isNewsSourceTransitionRunningForNotifications())) return;
        TimelineController controller = TimelineController.peekInstance(currentAccount);
        if (controller != null && controller.isLoading()) return;
        newerPending = false;
        chat.chatActivity.loadNewerFeed(true);
    };

    public ChannelFeedActivity(int account) { super(account); }

    public void setMainTabsHost(MainTabsActivity host) {
        if (mainTabsHost != host) closeFeedOptions();
        mainTabsHost = host;
        if (initialized && chat != null) {
            chat.chatActivity.getActionBar().setBackButtonOnlyInContext(host != null);
            refreshNewsModeSelector();
            updateHeader();
        }
    }

    public boolean hasNoConfiguredCategory() {
        return isOwner() && NativeFeedSources.selectedId(currentAccount).isEmpty();
    }

    public boolean needsSourceSelection() {
        return isOwner() && NativeFeedSources.needsSourceSelection(currentAccount);
    }

    public int feedSetupActionLabel() {
        return hasNoConfiguredCategory() ? R.string.NM_Feed_NewCategory : R.string.NM_Feed_EditCategory;
    }

    public void openFeedSetup() {
        if (initialized && foreground() && needsSourceSelection() && !nativeHeaderCovered) {
            FeedGroups state = FeedStore.load(getUserConfig());
            openEditor(state.find(state.selected));
        }
    }

    public boolean isFeedCategoryTransitionRunning() {
        return categoryMotion != null && categoryMotion.isSwitching();
    }

    public void setMainTabsBottomInset(int inset) {
        mainTabsBottomInset = inset;
        if (chat != null) chat.chatActivity.setFeedTabBottomInset(inset);
    }

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        TimelineController.getInstance(currentAccount).activateSelectedTimeline();
        generation = NativeFeedSources.generation(currentAccount);
        getNotificationCenter().addObserver(this, NotificationCenter.feedNeedReload);
        getNotificationCenter().addObserver(this, NotificationCenter.didReceiveNewMessages);
        observing = true;
        return true;
    }

    @Override public View createView(Context context) {
        destroyChild();
        actionBar.setAddToContainer(false);
        actionBar.setVisibility(View.GONE);
        FrameLayout root = new FrameLayout(context);
        fragmentView = root;
        if (!isOwner()) {
            root.setVisibility(View.INVISIBLE);
            return root;
        }
        Bundle args = new Bundle();
        args.putInt("chatMode", ChatActivity.MODE_SEARCH);
        args.putInt("searchType", ChatActivity.SEARCH_FEED);
        chat = new ChatActivityContainer(context, getParentLayout(), args) {
            @Override protected void initChatActivity() {
                if (!isOwner() || this != chat || initialized) return;
                chatActivity.setFeedPageReadyListener(hasPosts -> {
                    if (this != chat || !isOwner()) return;
                    opening.pageReady(this);
                    if (categoryMotion != null) categoryMotion.pageReady(hasPosts);
                });
                super.initChatActivity();
                if (chatActivity.getFragmentView() == null || chatActivity.getChatListView() == null) return;
                initialized = true;
                categoryMotion = new FeedCategoryTransition(chatActivity.getChatListView(), chatActivity);
                chatActivity.setFeedPullHost(categoryPull);
                installChatHeader();
                refreshNewsModeSelector();
                chatActivity.setFeedViewportActive(resumed && fullyVisible);
                if (fullyVisible) chatActivity.completeEmbeddedFeedOpen();
                if (mainTabsHost != null) OneShotPreDrawListener.add(this, () -> {
                    if (this == chat && initialized && mainTabsHost != null && isOwner()) {
                        mainTabsHost.onFeedTabViewReady(ChannelFeedActivity.this);
                    }
                });
            }
        };
        chat.chatActivity.setCurrentAccount(currentAccount);
        chat.chatActivity.setFeedStackOwner(this);
        chat.chatActivity.setFeedTabBottomInset(mainTabsBottomInset);
        chat.chatActivity.setResourceProvider(getResourceProvider());
        chat.chatActivity.isInsideContainer = false;
        if (!resumed) chat.onPause();
        activeController = TimelineController.getInstance(currentAccount);
        activeController.setUiActive(true);
        root.addView(chat, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        return root;
    }

    public boolean isOutsideTabViewport() {
        return mainTabsHost != null && mainTabsHost.isPageTransitionRunning()
                && fragmentView != null && !fragmentView.getLocalVisibleRect(tabViewport);
    }

    public boolean prepareCachedReader() {
        if (!canPrepareDetachedReader()) return false;
        if (!initialized) chat.prepareDetachedFeedReader();
        return initialized;
    }

    private boolean canPrepareDetachedReader() {
        View root = getFragmentView();
        return !resumed && isOwner() && chat != null && root != null && root.getParent() == null;
    }

    private void installChatHeader() {
        ChatActivity child = chat.chatActivity;
        ActionBar bar = child.getActionBar();
        bar.setBackButtonOnlyInContext(mainTabsHost != null);
        if (getParentLayout() != null && getParentLayout().isLayersLayout()) {
            bar.setOccupyStatusBar(false);
            if (child.avatarContainer != null) child.avatarContainer.setOccupyStatusBar(false);
            if (child.contentView != null) child.contentView.setOccupyStatusBar(false);
        }
        bar.createMenu();
        updateTitleActions(child, mainTabsHost != null);
        final ActionBar.ActionBarMenuOnItemClick nativeItems = bar.getActionBarMenuOnItemClick();
        bar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == CATEGORIES || id == EDIT) {
                    if (isChannelSearchOpen() || bar.isActionModeShowed() || nativeHeaderCovered
                            || !foreground() || isFeedCategoryTransitionRunning()) return;
                    if (id == EDIT) openEditor(selected());
                    else chooseCategory();
                } else if (id == -1 && !bar.isActionModeShowed()) {
                    if (foreground() && onBackPressed(true)) {
                        if (mainTabsHost != null) mainTabsHost.returnFromFeedTab(ChannelFeedActivity.this);
                        else finishFragment();
                    }
                } else if (nativeItems != null) nativeItems.onItemClick(id);
            }
            @Override public boolean canOpenMenu() { return nativeItems == null || nativeItems.canOpenMenu(); }
        });
        updateHeader();
    }

    private FeedGroups.Group selected() {
        FeedGroups state = FeedStore.load(getUserConfig());
        return state.find(state.selected);
    }

    private boolean isChannelSearchOpen() {
        return initialized && chat != null && chat.chatActivity.getActionBar().isSearchFieldVisible();
    }

    private boolean openHeaderSearch(ChatActivity child) {
        if (!initialized || chat == null || chat.chatActivity != child || !child.isFeedSearch()
                || !resumed || !fullyVisible || !foreground() || choices != null || feedOptions != null || getVisibleDialog() != null
                || categoryMotion != null && categoryMotion.isSwitching()
                || child.getActionBar().isActionModeShowed() || isChannelSearchOpen()) return false;
        child.openFreshChatSearch();
        return isChannelSearchOpen();
    }

    private void closeHeaderSearch() {
        if (chat != null && chat.chatActivity.avatarContainer != null)
            chat.chatActivity.avatarContainer.cancelPendingInputEvents();
        if (isChannelSearchOpen()) chat.chatActivity.finishScopedSearch();
    }

    private boolean foreground() {
        if (!resumed || !canInteract() || getParentLayout() == null) return false;
        if (mainTabsHost == null) return getParentLayout().getLastFragment() == this;
        return fullyVisible && isSelectedMainTab() && !mainTabsHost.isPageTransitionRunning();
    }

    private boolean isSelectedMainTab() {
        return mainTabsHost != null && getParentLayout() != null && getParentLayout().getLastFragment() == mainTabsHost
                && mainTabsHost.getCurrentVisibleFragment() == this;
    }


    private boolean canUseFeedControls() {
        return initialized && foreground() && choices == null && feedOptions == null && getVisibleDialog() == null
                && !nativeHeaderCovered && !isChannelSearchOpen() && !isFeedCategoryTransitionRunning();
    }

    public boolean canChangeNewsMode() {
        return canUseFeedControls() && chat.chatActivity.onBackPressed(false);
    }

    private void updateTitleActions(ChatActivity child, boolean hosted) {
        if (child.avatarContainer == null) return;
        child.avatarContainer.setOnClickListener(hosted ? null : v -> {
            if (!isChannelSearchOpen() && chat != null && chat.chatActivity == child) chooseCategory();
        });
        child.avatarContainer.setClickable(!hosted);
        child.avatarContainer.setOnLongClickListener(hosted ? null : v -> openHeaderSearch(child));
        child.avatarContainer.setLongClickable(!hosted);
        child.avatarContainer.setFocusable(!hosted);
    }

    public boolean canOpenTabOptions(View anchor) {
        return mainTabsHost != null && mainTabsHost.isFeedMenuAnchor(this, anchor)
                && canUseFeedControls() && !chat.chatActivity.getActionBar().isActionModeShowed();
    }

    public boolean onTabOptionsKey(View anchor, int code, KeyEvent event) {
        boolean contextKey = code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_F10
                && (event.isShiftPressed() || event.getAction() == KeyEvent.ACTION_UP && tabMenuKeyTicket >= 0);
        if (!anchor.isFocused() || !contextKey && code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER
                && code != KeyEvent.KEYCODE_DPAD_CENTER) return false;
        KeyEvent.DispatcherState keys = anchor.getKeyDispatcherState();
        if (keys == null) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                tabMenuKeyTicket = -1;
                if (!canOpenTabOptions(anchor)) return false;
                tabMenuKeyTicket = lifetime.ticket();
                keys.startTracking(event, anchor);
            }
            return tabMenuKeyTicket >= 0 && keys.isTracking(event);
        }
        if (event.getAction() != KeyEvent.ACTION_UP || tabMenuKeyTicket < 0 || !keys.isTracking(event)) return false;
        keys.handleUpEvent(event);
        long ticket = tabMenuKeyTicket;
        tabMenuKeyTicket = -1;
        if (!event.isCanceled() && accepts(ticket)) showTabOptions(anchor);
        return true;
    }

    public void refreshNewsModeSelector() {
        if (!initialized || chat == null || !isOwner()) return;
        ChatActivity child = chat.chatActivity;
        boolean hosted = mainTabsHost != null;
        ActionBar bar = child.getActionBar();
        ActionBarMenu menu = bar.createMenu();
        if (child.avatarContainer != null && child.avatarContainer.hasHostedFeedHeader() != hosted) {
            child.avatarContainer.setHostedFeedHeader(hosted);
            updateTitleActions(child, hosted);
        }
        child.setFeedBrowseHeaderHidden(hosted && !nativeHeaderCovered);
        if (!hosted && edit == null) {
            if (child.avatarContainer == null && menu.getItem(CATEGORIES) == null) {
                menu.addItem(CATEGORIES, R.drawable.msg_folders).setBrowseOnly(true)
                        .setContentDescription(getString(R.string.NM_Feed_ChooseCategory));
            }
            edit = menu.getItem(EDIT);
            if (edit == null) edit = menu.addItem(EDIT, R.drawable.msg_edit);
            edit.setBrowseOnly(true);
            updateHeader();
        }
        boolean changed = edit != null && edit.setBrowseVisible(!hosted);
        ActionBarMenuItem categories = menu.getItem(CATEGORIES);
        if (categories != null) changed |= categories.setBrowseVisible(!hosted);
        if (changed) bar.checkMenuItemsWidth();
    }

    public boolean openTabSearch() {
        return mainTabsHost != null && chat != null && openHeaderSearch(chat.chatActivity);
    }

    public void onNativeHeaderModeChanged(ChatActivity source, boolean covered) {
        if (chat == null || chat.chatActivity != source) return;
        nativeHeaderCovered = covered;
        if (covered) closeFeedOptions();
        if (!covered && newerPending) scheduleNewerFeedRefresh();
        refreshNewsModeSelector();
        if (mainTabsHost != null && chat != null && chat.chatActivity == source && resumed && isOwner()) {
            mainTabsHost.onFeedTabOverlayChanged(this, covered);
        }
    }

    public void onNativeBottomPanelProgress(ChatActivity source, float progress) {
        if (mainTabsHost != null && chat != null && chat.chatActivity == source && resumed && isOwner()) {
            mainTabsHost.onFeedBottomPanelProgress(this, progress);
        }
    }

    private void updateMainTabsPresentation() {
        if (mainTabsHost == null || !initialized || !resumed || !isOwner()) return;
        final ChatActivity child = chat.chatActivity;
        mainTabsHost.onFeedTabOverlayChanged(this, isChannelSearchOpen() || child.getActionBar().isActionModeShowed());
        mainTabsHost.onFeedBottomPanelProgress(this, child.getFeedBottomPanelProgress());
    }

    public void setNewsTransitionSnow(boolean active, float visibleFraction) {
        SizeNotifierFrameLayout content = chat == null ? null : chat.chatActivity.getContentView();
        if (content != null) content.setSnowTransition(active, visibleFraction);
    }

    @Override public View getNewsSourceToolbar() {
        return chat == null ? null : chat.chatActivity.getActionBar();
    }

    @Override public void setNewsSourceToolbarDrawnByHost(boolean enabled) {
        if (chat != null) chat.chatActivity.setFeedSourceToolbarDrawnByHost(enabled);
    }

    @Override public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        return resumed && fullyVisible && isSelectedMainTab() && canSlideSourceContent(event);
    }

    public boolean canSlideSourceContent(MotionEvent event) {
        return isOwner() && choices == null && feedOptions == null && getVisibleDialog() == null && !isChannelSearchOpen()
                && initialized && !chat.chatActivity.getActionBar().isActionModeShowed()
                && chat.chatActivity.isSwipeBackEnabled(event) && chat.chatActivity.canBeginSlide()
                && chat.chatActivity.onBackPressed(false);
    }

    @Override public void onParentScrollToTop() {
        if (initialized && foreground() && !isChannelSearchOpen() && !chat.chatActivity.getActionBar().isActionModeShowed()) {
            chat.chatActivity.onPageDownClicked();
        }
    }

    @Override public GlassSourceRenderNode getGlassSource() {
        return initialized ? chat.chatActivity.getFeedTabGlassSource(false) : null;
    }

    @Override public GlassSourceRenderNode getFrostedGlassSource() {
        return initialized ? chat.chatActivity.getFeedTabGlassSource(true) : null;
    }

    @Override public void setParentGlass(RectF position, Runnable onCaptured) {
        if (initialized) chat.chatActivity.setFeedTabGlass(position, onCaptured);
    }

    private void updateHeader() {
        if (!initialized || !isOwner()) return;
        NativeFeedSources.Snapshot sources = NativeFeedSources.snapshot(currentAccount);
        bindHeader(sources.name(), sources.name().isEmpty() ? getString(R.string.NM_Feed_NewCategory)
                : LocaleController.formatPluralString("Channels", sources.dialogs().size()));
    }

    private void bindHeader(String title, String subtitle) {
        chat.chatActivity.setFeedSearchCategoryName(title);
        boolean empty = title.isEmpty();
        if (chat.chatActivity.avatarContainer != null) {
            String label = empty ? getString(R.string.NM_Feed_Title) : title;
            if (!android.text.TextUtils.equals(chat.chatActivity.avatarContainer.getTitleTextView().getText(), label)) {
                chat.chatActivity.avatarContainer.setTitle(label);
            }
            chat.chatActivity.avatarContainer.setSubtitle(subtitle);
        } else {
            chat.chatActivity.getActionBar().setTitle(empty ? getString(R.string.NM_Feed_Title) : title);
        }
        if (edit != null) {
            edit.setIcon(empty ? R.drawable.msg_add : R.drawable.msg_edit);
            edit.setContentDescription(getString(empty ? R.string.NM_Feed_NewCategory : R.string.NM_Feed_EditCategory));
        }
    }

    private void openEditor(FeedGroups.Group group) {
        if (!foreground()) return;
        FeedEditorActivity editor = new FeedEditorActivity(currentAccount, group);
        editor.setResourceProvider(getResourceProvider());
        presentFragment(editor);
    }

    public boolean showTabOptions(View anchor) {
        if (!canOpenTabOptions(anchor)) return false;
        MainTabsActivity host = mainTabsHost;
        FeedGroups state = FeedStore.load(getUserConfig());
        FeedGroups.Group current = state.find(state.selected);
        long ticket = lifetime.ticket();
        View overlay = host.getParentLayout().getOverlayContainerView();
        if (!(overlay instanceof android.view.ViewGroup container) || container.getWidth() == 0) return false;
        final float[] point = new float[2];
        ItemOptions.getPointOnScreen(anchor, container, point);
        int topInset = host.getParentLayout().isLayersLayout() ? 0 : AndroidUtilities.statusBarHeight;
        int roomAbove = (int) point[1] - topInset - AndroidUtilities.dp(4);
        ItemOptions options = ItemOptions.makeOptions(host, anchor, false, false, true)
                .setDrawScrim(false).forceTop(true).setGravity(Gravity.LEFT)
                .setMaxWidth(container.getWidth()).setMaxHeight(Math.max(1, roomAbove));
        host.applyDockMenuBackdrop(options);
        TextView title = (TextView) options.addText(current == null ? getString(R.string.NM_Feed_Title) : current.name,
                TypedValue.COMPLEX_UNIT_SP, 15, AndroidUtilities.bold(), AndroidUtilities.dp(240)).getLastView();
        int leading = LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT;
        title.setGravity(leading);
        ViewCompat.setAccessibilityHeading(title, true);
        Runnable[] selected = {null};
        java.util.function.Consumer<Runnable> choose = action -> {
            if (feedOptions == options && selected[0] == null) selected[0] = action;
        };
        options.add(R.drawable.msg_search, getString(R.string.Search), () -> choose.accept(this::openTabSearch));
        if (current != null) {
            options.add(R.drawable.msg_folders, getString(R.string.NM_Feed_ChooseCategory),
                    () -> choose.accept(this::chooseCategory));
            options.addGap();
            options.add(R.drawable.msg_edit, getString(R.string.NM_Feed_EditCategory), () -> choose.accept(() -> {
                FeedGroups.Group latest = selected();
                if (latest != null && latest.id.equals(current.id)) openEditor(latest);
            }));
        }
        if (state.groups.size() < FeedGroups.MAX_GROUPS) {
            options.add(R.drawable.news_plus, getString(R.string.NM_Feed_NewCategory), () -> choose.accept(() -> {
                if (FeedStore.load(getUserConfig()).groups.size() < FeedGroups.MAX_GROUPS) openEditor(null);
            }));
        }
        for (int i = 1; i < options.getItemsCount(); i++) {
            if (options.getItemAt(i) instanceof ActionBarMenuSubItem row) {
                TextView label = row.getTextView();
                label.setTextSize(16);
                label.setSingleLine(false);
                label.setGravity(leading | Gravity.CENTER_VERTICAL);
                label.setPadding(label.getPaddingLeft(), AndroidUtilities.dp(6), label.getPaddingRight(), AndroidUtilities.dp(6));
                row.setMinimumHeight(AndroidUtilities.dp(48));
                row.setItemHeight(LayoutHelper.WRAP_CONTENT);
            }
        }
        View menu = options.getLayout();
        menu.measure(View.MeasureSpec.makeMeasureSpec(container.getWidth(), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(container.getHeight(), View.MeasureSpec.AT_MOST));
        final float anchorX = point[0] - (AndroidUtilities.isTablet() ? container.getPaddingLeft() : 0);
        final float centered = anchorX + (anchor.getWidth() - menu.getMeasuredWidth()) / 2f;
        final float windowX = Math.max(0, Math.min(centered, container.getWidth() - menu.getMeasuredWidth()));
        options.translate(windowX - anchorX, -AndroidUtilities.dp(4));
        feedOptions = options;
        options.setOnDismiss(() -> {
            if (feedOptions != options) return;
            feedOptions = null;
            if (selected[0] != null && fragmentView != null) fragmentView.post(() -> {
                if (mainTabsHost == host && accepts(ticket) && canOpenTabOptions(anchor)) {
                    selected[0].run();
                }
            });
        }).show();
        if (feedOptions == options && !options.isShown()) feedOptions = null;
        return feedOptions == options;
    }

    private void closeFeedOptions() {
        ItemOptions options = feedOptions;
        feedOptions = null;
        if (options != null) options.dismiss();
    }

    private void chooseCategory() {
        if (!foreground() || choices != null || getVisibleDialog() != null) return;
        FeedGroups state = FeedStore.load(getUserConfig());
        if (state.groups.isEmpty()) {
            openEditor(null);
            return;
        }
        int count = state.groups.size();
        boolean canCreate = count < FeedGroups.MAX_GROUPS;
        CharSequence[] names = new CharSequence[count + (canCreate ? 1 : 0)];
        int[] icons = new int[names.length];
        int selected = -1;
        for (int i = 0; i < count; i++) {
            FeedGroups.Group group = state.groups.get(i);
            names[i] = group.name;
            if (group.id.equals(state.selected)) selected = i;
        }
        if (canCreate) {
            names[count] = getString(R.string.NM_Feed_NewCategory);
            icons[count] = R.drawable.msg_add;
        }
        long ticket = lifetime.ticket();
        Runnable[] afterDismiss = {null};
        BottomSheet sheet = ModernOptionsSheet.createWrappingChoices(getParentActivity(), getResourceProvider(),
                getString(R.string.NM_Feed_ChooseCategory), names, icons, selected, count, null, row -> {
                    if (!accepts(ticket) || !foreground() || row < 0 || row >= names.length) return;
                    if (row < count) {
                        selectCategory(FeedStore.load(getUserConfig()), state.groups.get(row).id, ticket, null, 0f);
                    } else {
                        afterDismiss[0] = () -> {
                            if (accepts(ticket) && foreground()
                                    && FeedStore.load(getUserConfig()).groups.size() < FeedGroups.MAX_GROUPS) openEditor(null);
                        };
                        if (choices == null && fragmentView != null) fragmentView.post(afterDismiss[0]);
                    }
                });
        if (showDialog(sheet, closed -> {
            if (choices != closed) return;
            choices = null;
            if (afterDismiss[0] != null && fragmentView != null) fragmentView.post(afterDismiss[0]);
        }) != null) choices = sheet;
    }

    private boolean selectCategory(FeedGroups latest, String id, long ticket, ChatActivity.FeedPullTarget pulled, float pullOffset) {
        FeedGroups.Group target = latest.find(id);
        if (target == null || !accepts(ticket)) return false;
        if (id.equals(latest.selected)) return false;
        final String source = latest.selected;
        int direction = latest.groups.indexOf(target) >= latest.groups.indexOf(latest.find(source)) ? 1 : -1;
        FeedCategoryTransition.Commit commit = beforeReload -> {
            if (!accepts(ticket)) return false;
            FeedGroups current = FeedStore.load(getUserConfig());
            if (!current.selected.equals(source) || current.find(id) == null) return false;
            if (pulled != null && !stillNext(current, pulled)) return false;
            if (FeedStore.save(getUserConfig(), lifetime, current.select(id),
                    initialized ? chat.chatActivity::canKeepVisibleFeedScope : null, beforeReload)) return true;
            showMessage(R.string.NM_Feed_SaveError);
            return false;
        };
        if (initialized) {
            chat.chatActivity.getChatListView().stopScroll();
            if (categoryMotion == null || !categoryMotion.isSwitching()) {
                chat.chatActivity.saveFeedScrollPosition();
                TimelineController.getInstance(currentAccount).rememberCategoryScroll(source);
            }
        }
        if (categoryMotion == null) return commit.apply(null);
        return pulled != null ? categoryMotion.selectFromPull(pullOffset, resumed && fullyVisible, commit)
                : categoryMotion.select(LocaleController.isRTL ? -direction : direction, resumed && fullyVisible, commit);
    }

    private boolean stillNext(FeedGroups current, ChatActivity.FeedPullTarget target) {
        FeedGroups.Group next = current.nextGroup();
        return next != null && next.id.equals(target.targetId)
                && target.generation == NativeFeedSources.generation(currentAccount);
    }

    private final class CategoryPull implements ChatActivity.FeedPullHost {
        private ChatActivity.FeedPullTarget offered;
        private long ticket;

        private boolean enabled() {
            return !isChannelSearchOpen() && initialized && resumed && fullyVisible && foreground() && choices == null && feedOptions == null && getVisibleDialog() == null
                    && categoryMotion != null && !categoryMotion.isSwitching();
        }

        @Override public boolean canStretchAtTop() {
            return enabled();
        }

        @Override public boolean canStretchAtBottom() { return enabled(); }

        @Override public ChatActivity.FeedPullTarget nextTarget() {
            offered = null;
            if (!enabled()) return null;
            FeedGroups.Group next = FeedStore.load(getUserConfig()).nextGroup();
            if (next == null) return null;
            ticket = lifetime.ticket();
            return offered = new ChatActivity.FeedPullTarget(next.id, next.name, NativeFeedSources.generation(currentAccount));
        }

        @Override public boolean switchTo(ChatActivity.FeedPullTarget target, float pullOffset) {
            if (target == null || target != offered) return false;
            offered = null;
            if (!enabled() || !accepts(ticket)) return false;
            FeedGroups current = FeedStore.load(getUserConfig());
            if (!stillNext(current, target)) return false;
            return selectCategory(current, target.targetId, ticket, target, pullOffset);
        }
    }

    @Override public void didReceivedNotification(int event, int account, Object... args) {
        super.didReceivedNotification(event, account, args);
        if (account != currentAccount || !isOwner()) return;
        if (event == NotificationCenter.feedNeedReload) {
            if (categoryMotion != null && args.length > 1 && Boolean.TRUE.equals(args[1])) categoryMotion.retainedViewportReady();
            long activeGeneration = NativeFeedSources.generation(currentAccount);
            boolean replacedScope = generation != activeGeneration || args.length == 0 || Boolean.TRUE.equals(args[0]);
            if (replacedScope) closeHeaderSearch();
            generation = activeGeneration;
            if (resumed) NativeFeedSources.warmSelected(currentAccount);
            if (replacedScope && initialized && chat.chatActivity.getActionBar().isActionModeShowed()) {
                chat.chatActivity.clearSelectionMode();
            }
            updateHeader();
        } else if (event == NotificationCenter.didReceiveNewMessages && args.length > 2
                && !Boolean.TRUE.equals(args[2]) && args[0] instanceof Long did
                && NativeFeedSources.dialogs(account).contains(did)) {
            scheduleNewerFeedRefresh();
        }
    }

    public void onFeedHistoryPageDelivered(ChatActivity source) {
        if (newerPending && initialized && chat != null && source == chat.chatActivity) scheduleNewerFeedRefresh();
    }

    public void onFeedNavigationSettled() {
        ChatActivity visibleChat = getVisibleNativeChat();
        if (visibleChat != null) visibleChat.reattachCurrentFeedVideoTexture();
        if (newerPending && isSelectedMainTab()) scheduleNewerFeedRefresh();
    }

    private void scheduleNewerFeedRefresh() {
        newerPending = true;
        if (newerScheduled || !resumed || !fullyVisible || !initialized || isChannelSearchOpen()) return;
        newerScheduled = true;
        AndroidUtilities.runOnUIThread(newer, 1000);
    }

    @Override public void onResume() {
        super.onResume();
        if (!isOwner()) return;
        if (!resumed) {
            resumed = true;
            resumedController = TimelineController.getInstance(currentAccount);
            resumedController.setUiResumed(true);
        }
        if (generation != NativeFeedSources.generation(currentAccount)) TimelineController.sourcesChanged(currentAccount);
        NativeFeedSources.warmSelected(currentAccount);
        if (fullyVisible && resumedController != null) resumedController.onFeedEditorClosed();
        if (chat != null) chat.onResume();
        if (initialized) {
            chat.chatActivity.setFeedViewportActive(fullyVisible);
            updateMainTabsPresentation();
            chat.chatActivity.reconcileFeedList();
            if (newerPending || resumedController != null && !resumedController.getStore().isEmpty()) scheduleNewerFeedRefresh();
        }
        updateHeader();
    }

    @Override public void onBecomeFullyVisible() {
        fullyVisible = true;
        super.onBecomeFullyVisible();
        opening.started();
        if (resumedController != null && isOwner()) resumedController.onFeedEditorClosed();
        if (mainTabsHost != null) mainTabsHost.prepareAdjacentNewsSourceAfterDraw(this);
        if (newerPending) scheduleNewerFeedRefresh();
        if (initialized && isOwner()) {
            chat.chatActivity.completeEmbeddedFeedOpen();
            chat.chatActivity.setFeedViewportActive(resumed);
            updateMainTabsPresentation();
            onNativeHeaderModeChanged(chat.chatActivity, isChannelSearchOpen() || chat.chatActivity.getActionBar().isActionModeShowed());
        }
    }

    @Override public void onBecomeFullyHidden() {
        super.onBecomeFullyHidden();
        fullyVisible = false;
        closeFeedOptions();
        closeHeaderSearch();
        if (initialized) chat.chatActivity.setFeedViewportActive(false);
    }

    @Override public void onPause() {
        pauseChild();
        super.onPause();
    }

    private void pauseChild() {
        closeFeedOptions();
        closeHeaderSearch();
        opening.started();
        if (categoryMotion != null) categoryMotion.finish();
        AndroidUtilities.cancelRunOnUIThread(newer);
        newerScheduled = false;
        if (initialized) chat.chatActivity.setFeedViewportActive(false);
        if (chat != null) chat.onPause();
        if (resumed) {
            resumed = false;
            if (resumedController != null) resumedController.setUiResumed(false);
            resumedController = null;
        }
    }

    @Override public boolean onBackPressed(boolean invoked) {
        if (feedOptions != null) {
            if (invoked) closeFeedOptions();
            return false;
        }
        if (initialized && !chat.chatActivity.onBackPressed(invoked)) return false;
        return super.onBackPressed(invoked);
    }

    @Override public boolean isSwipeBackEnabled(android.view.MotionEvent event) {
        return !isChannelSearchOpen() && super.isSwipeBackEnabled(event) && (!initialized || chat.chatActivity.isSwipeBackEnabled(event));
    }

    @Override public boolean canBeginSlide() {
        return !isChannelSearchOpen() && super.canBeginSlide() && (!initialized
                || chat.chatActivity.onBackPressed(false) && chat.chatActivity.canBeginSlide());
    }

    @Override public org.telegram.ui.Components.AnimatedLinearLayout getInAppNotificationPanel() {
        if (isFinished || isInPreviewMode() || mainTabsHost != null && mainTabsHost.isNewsSourceTransitionRunningForNotifications()) return null;
        ChatActivity child = getVisibleNativeChat();
        return child == null ? null : child.getInAppNotificationPanel();
    }

    public ChatActivity getVisibleNativeChat() {
        return initialized && resumed && fullyVisible && isOwner() && chat != null
                && (mainTabsHost == null || isSelectedMainTab() && !mainTabsHost.isPageTransitionRunning())
                && chat.isAttachedToWindow() && chat.isShown() ? chat.chatActivity : null;
    }

    @Override public org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory getNotificationGlassFactory() {
        ChatActivity child = getVisibleNativeChat();
        return child == null ? super.getNotificationGlassFactory() : child.getNotificationGlassFactory();
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        closeFeedOptions();
        if (categoryMotion != null) categoryMotion.finish();
        if (initialized && isOwner() && chat != null) chat.chatActivity.onConfigurationChanged(newConfig);
    }

    @Override public boolean isLightStatusBar() {
        return initialized ? chat.chatActivity.isLightStatusBar() : super.isLightStatusBar();
    }

    @Override public boolean isSupportEdgeToEdge() { return true; }

    @Override public org.telegram.ui.ActionBar.EdgeToEdgeSupportMode getEdgeToEdgeSupportMode() {
        return org.telegram.ui.ActionBar.EdgeToEdgeSupportMode.FULL;
    }

    @Override public boolean drawEdgeNavigationBar() { return false; }

    private void destroyChild() {
        closeFeedOptions();
        closeHeaderSearch();
        nativeHeaderCovered = false;
        opening.reset();
        if (chat != null) {
            chat.chatActivity.setFeedPullHost(null);
            chat.chatActivity.setFeedTabGlass(null, null);
        }
        if (chat != null) chat.chatActivity.setFeedPageReadyListener(null);
        if (categoryMotion != null) {
            categoryMotion.finish();
            categoryMotion = null;
        }
        if (chat != null) {
            if (initialized && chat.hasBeenAttached() && isOwner()) chat.chatActivity.saveFeedScrollPosition();
            initialized = false;
            chat.onDestroy();
            chat = null;
            edit = null;
        }
        if (activeController != null) {
            activeController.setUiActive(false);
            activeController = null;
        }
    }

    @Override public void clearViews() {
        destroyChild();
        super.clearViews();
    }

    @Override void onSessionEnded() {
        pauseChild();
        destroyChild();
        MainTabsActivity host = mainTabsHost;
        if (host != null) AndroidUtilities.runOnUIThread(() -> {
            if (mainTabsHost == host && !isOwner()) host.returnFromFeedTab(this);
        });
    }

    @Override public boolean needDelayOpenAnimation() {
        return opening.shouldWait(resumed && isOwner() && chat != null && getParentLayout() != null
                && getParentLayout().getLastFragment() == this);
    }

    @Override public void onTransitionAnimationStart(boolean isOpen, boolean backward) {
        opening.started();
        super.onTransitionAnimationStart(isOpen, backward);
    }

    @Override public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && initialized && isOwner()) chat.chatActivity.completeEmbeddedFeedOpen();
    }

    @Override public void onFragmentDestroy() {
        if (observing) {
            observing = false;
            getNotificationCenter().removeObserver(this, NotificationCenter.feedNeedReload);
            getNotificationCenter().removeObserver(this, NotificationCenter.didReceiveNewMessages);
        }
        pauseChild();
        destroyChild();
        mainTabsHost = null;
        super.onFragmentDestroy();
    }
}
