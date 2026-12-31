// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import android.util.SparseArray;
import android.util.SparseIntArray;

import androidx.collection.LongSparseArray;

import app.nimarkogram.messenger.feed.NativeFeedSources;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class TimelineController implements NotificationCenter.NotificationCenterDelegate {

    private static final int MAX_BACKFILL_ROUNDS_PER_LOAD = 3;
    private static final int MAX_UNREAD_BACKFILL_ROUNDS = 8;
    private static final int MAX_STALE_ENUMERATION_RETRIES = 3;
    private static final int MAX_PAGE_PREPARATION_RETRIES = 3;
    private static final int MAX_TIMELINES = 3;

    private static final TimelineController[] Instance = new TimelineController[UserConfig.MAX_ACCOUNT_COUNT];
    private static final Object[] lockObjects = new Object[UserConfig.MAX_ACCOUNT_COUNT];

    static {
        for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
            lockObjects[i] = new Object();
        }
    }

    public static boolean isFeedNetworkOffline(int account) {
        return ConnectionsManager.getInstance(account).getConnectionState() == ConnectionsManager.ConnectionStateWaitingForNetwork
                && !ApplicationLoader.isNetworkOnline();
    }

    public static TimelineController peekInstance(int num) {
        synchronized (lockObjects[num]) {
            return Instance[num];
        }
    }

    public static TimelineController getInstance(int num) {
        synchronized (lockObjects[num]) {
            if (Instance[num] == null) Instance[num] = new TimelineController(num);
            return Instance[num];
        }
    }

    public static void warmStartupPages(int account) {
        warmStartupPages(account, null);
    }

    public static void warmStartupPages(int account, Runnable onSelectedPageReady) {
        if (account == UserConfig.selectedAccount && UserConfig.getInstance(account).isClientActivated()) {
            FeedStartupCache cache = getInstance(account).startupCache;
            cache.start();
            if (onSelectedPageReady != null) cache.whenSelectedReady(onSelectedPageReady);
        }
    }

    public static boolean hasReadyStartupPage(int account) {
        TimelineController controller = peekInstance(account);
        return controller != null && controller.startupCache.hasReadySelectedPage();
    }

    public static void releaseStartupPages(int account) {
        TimelineController controller = peekInstance(account);
        if (controller != null) controller.startupCache.clear();
    }

    public final int currentAccount;

    private final LinkedHashMap<Integer, Timeline> timelines = new LinkedHashMap<>(MAX_TIMELINES + 1, 0.75f, true);
    private Timeline activeTimeline;
    private final LinkedHashMap<String, SavedScrollPosition> categoryScroll = new LinkedHashMap<>();
    private long scrollUser, scrollSession;
    private int scrollLogin;
    private volatile TimelineStore store;
    private final ChannelReadTracker unreadTracker;
    private final ChannelHistoryLoader loader;
    private final FeedStartupCache startupCache;
    private final ChannelBackfillCoordinator backfill;
    private final HashMap<Integer, SearchWindowLoad> searchLoads = new HashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Integer, SearchWindow> searchWindows = new java.util.concurrent.ConcurrentHashMap<>();

    private boolean loading;
    private boolean loadingNewer;
    private boolean pendingEditorRefresh;
    private boolean keepEditedOlderViewport, keepEditedNewerViewport;
    private boolean moreNewerPages;
    private boolean olderPagingBoundsDirty;
    private boolean newerPagingBoundsDirty;
    private boolean hasChannels;
    private boolean hasIncludedChannels;
    private int cachedIncludedChannelCount = -1;
    private int uiActiveClients;
    private int resumedUiClients;
    private volatile int sessionGeneration;
    private volatile int channelCacheSession;
    private int badgeConfigGeneration;

    private long initialNetworkStartedAt = -1;
    private int heldGuid;
    private int heldLoadIndex;
    private int attemptRounds;
    private int unreadBackfillRounds;
    private int staleEnumerationRetries;
    private int olderPagePreparationRetries;
    private boolean tryLocalViewport;
    private SavedScrollPosition initialViewport;
    private boolean initialUnreadScrollPending = true;
    private final ArrayList<int[]> initialLoadWaiters = new ArrayList<>();

    private final ChannelSubscriptionRegistry.Listener channelListener = this::onFeedChannelsChanged;
    private static final int[] FEED_EVENTS = {
            NotificationCenter.appDidLogout, NotificationCenter.didUpdateConnectionState, NotificationCenter.replaceMessagesObjects,
            NotificationCenter.updateMessageMedia, NotificationCenter.messagesDidLoad,
            NotificationCenter.loadingMessagesFailed, NotificationCenter.messagesDeleted, NotificationCenter.historyCleared,
            NotificationCenter.removeAllMessagesFromDialog, NotificationCenter.chatInfoCantLoad,
            NotificationCenter.didUpdateMessagesViews, NotificationCenter.didUpdateReactions
    };

    public static final class SavedScrollPosition {
        public final long dialogId;
        public final int messageId;
        public final int offsetTop;

        SavedScrollPosition(long dialogId, int messageId, int offsetTop) {
            this.dialogId = dialogId;
            this.messageId = messageId;
            this.offsetTop = offsetTop;
        }
    }

    private static final class Timeline {
        final int categoryId;
        final TimelineStore store = new TimelineStore();
        TimelineSourceConfig.Snapshot appliedConfig;
        SavedScrollPosition scrollPosition;
        boolean verifyLocalWindow;
        ChannelHistoryLoader.Cursor replayOlderFrom;
        HashMap<Long, ChannelHistoryLoader.Cursor> unreadStarts = new HashMap<>();
        HashSet<Long> unreadStartUnknown = new HashSet<>();

        Timeline(int categoryId, TimelineSourceConfig.Snapshot appliedConfig) {
            this.categoryId = categoryId;
            this.appliedConfig = appliedConfig;
        }
    }

    private TimelineController(int currentAccount) {
        this.currentAccount = currentAccount;
        activeTimeline = obtainTimeline(TimelineSourceConfig.getInstance(currentAccount).getSelectedCategoryId(), null);
        store = activeTimeline.store;
        badgeConfigGeneration = TimelineSourceConfig.getInstance(currentAccount).getGeneration();
        unreadTracker = new ChannelReadTracker(currentAccount, store.getMessages());
        loader = new ChannelHistoryLoader(currentAccount);
        startupCache = new FeedStartupCache(this, loader);
        backfill = new ChannelBackfillCoordinator(currentAccount, this::onBackfillRoundFinished);
    }

    private void observe(boolean active) {
        NotificationCenter center = NotificationCenter.getInstance(currentAccount);
        for (int event : FEED_EVENTS) {
            if (active) center.addObserver(this, event);
            else center.removeObserver(this, event);
        }
        ChannelSubscriptionRegistry registry = ChannelSubscriptionRegistry.getInstance(currentAccount);
        if (active) registry.addListener(channelListener);
        else registry.removeListener(channelListener);
    }

    private void onFeedChannelsChanged(HashSet<Long> added, HashSet<Long> removed) {
        loader.invalidateChannelCache();
        for (Long dialogId : removed) {
            deleteHistory(dialogId, Integer.MAX_VALUE);
        }
        if (!added.isEmpty()) {
            for (Timeline timeline : timelines.values()) {
                if (timeline != activeTimeline) {
                    timeline.appliedConfig = null;
                }
            }
        }
        if (added.isEmpty()) {
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, false);
        } else {
            reconcileChannelSet(needsReload -> NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, needsReload));
        }
    }

    public TimelineStore getStore() {
        return store;
    }

    public int getActiveTimelineId() {
        return activeTimeline.categoryId;
    }

    private Timeline obtainTimeline(int categoryId, Timeline keep) {
        Timeline timeline = timelines.get(categoryId);
        if (timeline != null) {
            return timeline;
        }
        timeline = new Timeline(categoryId, TimelineSourceConfig.getInstance(currentAccount).snapshot());
        timelines.put(categoryId, timeline);
        Iterator<Timeline> iterator = timelines.values().iterator();
        while (timelines.size() > MAX_TIMELINES && iterator.hasNext()) {
            Timeline candidate = iterator.next();
            if (candidate != timeline && candidate != keep && candidate != activeTimeline) {
                iterator.remove();
                candidate.store.clear();
            }
        }
        return timeline;
    }

    public boolean activateSelectedTimeline() {
        TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        int categoryId = config.getSelectedCategoryId();
        if (activeTimeline.categoryId == categoryId) {
            return false;
        }
        cancelLoads();
        Timeline previous = activeTimeline;
        activeTimeline = obtainTimeline(categoryId, previous);
        store = activeTimeline.store;
        unreadTracker.setTimeline(store.getMessages());
        trimInactiveTimeline(previous);
        TimelineSourceConfig.Snapshot snapshot = config.snapshot();
        if (snapshot.hasSameFilter(activeTimeline.appliedConfig)) {
            activeTimeline.appliedConfig = snapshot;
        }
        pruneTimelines();
        return true;
    }

    private void pruneTimelines() {
        TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        Iterator<Timeline> iterator = timelines.values().iterator();
        while (iterator.hasNext()) {
            Timeline timeline = iterator.next();
            if (timeline == activeTimeline || timeline.categoryId == 0) {
                continue;
            }
            TimelineSourceConfig.Category category = config.getCategory(timeline.categoryId);
            if (category == null || category.isHidden()) {
                iterator.remove();
                timeline.store.clear();
            }
        }
    }

    private void trimInactiveTimeline(Timeline timeline) {
        int cap = getInactiveCacheCap() / 2;
        SavedScrollPosition position = timeline.scrollPosition;
        if (position != null) {
            MessageObject row = timeline.store.getMessage(position.dialogId, position.messageId);
            int index = row == null ? -1 : timeline.store.getMessages().indexOf(row);
            if (index >= cap && index + ChannelHistoryLoader.PAGE_SIZE <= cap * 2) {
                cap = index + ChannelHistoryLoader.PAGE_SIZE;
            }
        }
        timeline.store.trim(cap);
    }

    private boolean isTimelineSelected() {
        return activeTimeline.categoryId == TimelineSourceConfig.getInstance(currentAccount).getSelectedCategoryId();
    }

    private boolean isConfigApplied() {
        TimelineSourceConfig.Snapshot applied = activeTimeline.appliedConfig;
        return applied != null && applied.getGeneration() == TimelineSourceConfig.getInstance(currentAccount).getGeneration();
    }

    public ArrayList<MessageObject> getMessages() {
        return store.getMessages();
    }

    public boolean isLoading() {
        return loading || loadingNewer;
    }

    public boolean hasPendingNewerPages() {
        return loadingNewer || moreNewerPages;
    }

    public boolean hasMessagesForDialog(long dialogId) {
        return store.hasMessagesForDialog(dialogId);
    }

    public boolean hasChannels() {
        return hasChannels;
    }

    public boolean hasIncludedChannels() {
        return hasIncludedChannels;
    }

    public int getIncludedChannelCount() {
        return cachedIncludedChannelCount;
    }

    public static void sourcesChanged(int account) {
        applySourceChange(account, null, null, false);
    }

    static void sourcesChanged(int account, java.util.function.Predicate<java.util.Set<Long>> visibleScope,
                               Runnable beforeReload) {
        applySourceChange(account, visibleScope, beforeReload, visibleScope == null && beforeReload == null);
    }

    private static void applySourceChange(int account, java.util.function.Predicate<java.util.Set<Long>> visibleScope,
                                          Runnable beforeReload, boolean savedInEditor) {
        TimelineController controller = peekInstance(account);
        if (controller == null) return;
        TimelineSourceConfig config = TimelineSourceConfig.getInstance(account);
        final NativeFeedSources.Snapshot target = NativeFeedSources.snapshot(account);
        if (savedInEditor && config.adoptRename(target)) return;
        boolean coveredReader = savedInEditor && controller.uiActiveClients == 1 && !controller.hasResumedUi()
                && config.currentSession();
        if (coveredReader
                && controller.isTimelineSelected() && controller.isConfigApplied()
                && !controller.store.getOldestCursor().isEmpty() && !controller.store.getNewestCursor().isEmpty()
                && !controller.store.isEmpty() && controller.store.getHiddenSnapshot().isEmpty()
                && controller.searchLoads.isEmpty() && controller.searchWindows.isEmpty()
                && config.adoptEditedExpansion(target, controller::rowsAreCurrent)) {
            controller.cancelLoads();
            controller.loader.invalidateChannelCache();
            ChannelSubscriptionRegistry.getInstance(account).reset();
            controller.activeTimeline.appliedConfig = config.snapshot();
            controller.pendingEditorRefresh = true;
            controller.keepEditedNewerViewport = true;
            controller.notifyCategoriesChanged();
            NotificationCenter.getInstance(account).postNotificationNameInternal(NotificationCenter.feedNeedReload, true, false, true, target);
            return;
        }
        final boolean sameVisibleAnchor = visibleScope == null
                || !target.dialogs().isEmpty() && visibleScope.test(target.dialogs()) && controller.matchesCategoryAnchor(target);
        if (controller.isUiActive() && controller.isTimelineSelected() && controller.isConfigApplied()
                && sameVisibleAnchor && !controller.store.isEmpty()) {
            if (config.adoptEquivalentSelection(controller::rowsAreCurrent)) {
                controller.activeTimeline.appliedConfig = config.snapshot();
                NotificationCenter.getInstance(account).postNotificationNameInternal(NotificationCenter.feedNeedReload, true, false, true);
                return;
            }
            if (visibleScope != null && !controller.isLoading() && controller.hasCurrentRowsIn(target.dialogs())
                    && config.adoptNarrowedSelection(target)) {
                controller.cancelLoads();
                boolean changed = controller.store.applyIncludedDialogs(new HashSet<>(target.dialogs()));
                controller.activeTimeline.appliedConfig = config.snapshot();
                NotificationCenter center = NotificationCenter.getInstance(account);
                center.postNotificationNameInternal(NotificationCenter.feedNeedReload, true, false, true, changed);
                controller.reconcileChannelSet(needsReload -> center.postNotificationName(NotificationCenter.feedNeedReload, needsReload));
                return;
            }
        }
        boolean returningFromEditor = savedInEditor && config.currentSession() && !target.dialogs().isEmpty()
                && target.id() != null && !target.id().equals(config.getSelectedSourceId());
        final boolean retainedAccount = visibleScope != null && config.currentSession();
        if (beforeReload != null) beforeReload.run();
        config.refresh();
        controller.clear(retainedAccount);
        controller.activateSelectedTimeline();
        controller.notifyCategoriesChanged();
        NotificationCenter center = NotificationCenter.getInstance(account);
        if (returningFromEditor) {
            center.postNotificationName(NotificationCenter.feedNeedReload, true, target);
        } else {
            center.postNotificationName(NotificationCenter.feedNeedReload, true);
        }
    }

    void onFeedEditorClosed() {
        if (!pendingEditorRefresh || !hasResumedUi()) return;
        pendingEditorRefresh = false;
        NativeFeedSources.Snapshot scope = NativeFeedSources.snapshot(currentAccount);
        reconcileChannelSet(needsReload -> {
            NativeFeedSources.Snapshot current = NativeFeedSources.snapshot(currentAccount);
            if (scope.generation() != current.generation() || !scope.id().equals(current.id())
                    || !scope.dialogs().equals(current.dialogs())) return;
            NotificationCenter center = NotificationCenter.getInstance(currentAccount);
            if (!TimelineSourceConfig.getInstance(currentAccount).currentSession() || !rowsAreCurrent()
                    || store.isEmpty()) {
                clear(true);
                center.postNotificationName(NotificationCenter.feedNeedReload, true);
                return;
            }
            if (needsReload) {
                activeTimeline.verifyLocalWindow = true;
                activeTimeline.replayOlderFrom = null;
                store.setEndReached(false);
                if (loading) olderPagingBoundsDirty = true;
                keepEditedOlderViewport = true;
            }
            keepEditedNewerViewport = true;
            center.postNotificationNameInternal(NotificationCenter.feedNeedReload, true, false, current, needsReload);
        }, true);
    }

    public void notifyCategoriesChanged() {
        pruneTimelines();
        int generation = TimelineSourceConfig.getInstance(currentAccount).getGeneration();
        if (badgeConfigGeneration != generation) {
            badgeConfigGeneration = generation;
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE);
        }
    }

    public void setUiActive(boolean active) {
        if (active) {
            uiActiveClients++;
            if (uiActiveClients > 1) {
                return;
            }
            if (TimelineSourceConfig.getInstance(currentAccount).refresh()) clear();
            activateSelectedTimeline();
            if (activeTimeline.scrollPosition == null) {
                activeTimeline.scrollPosition = rememberedCategoryScroll();
            }
            observe(true);
            if (loadingNewer) {
                cancelLoads();
            }
        } else {
            if (uiActiveClients == 0) {
                return;
            }
            uiActiveClients--;
            if (uiActiveClients == 0) {
                observe(false);
                SavedScrollPosition position = activeTimeline.scrollPosition;
                TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
                if (position != null && config.currentSession() && !config.refresh()
                        && isTimelineSelected() && isConfigApplied() && !store.isHidden(position.dialogId)
                        && canUsePost(position.dialogId, position.messageId)
                        && store.getMessage(position.dialogId, position.messageId) != null) {
                    rememberCategoryScroll(NativeFeedSources.selectedId(currentAccount));
                }
                clear();
            }
        }
    }

    private boolean isUiActive() {
        return uiActiveClients > 0;
    }

    public void setUiResumed(boolean resumed) {
        if (resumed) {
            resumedUiClients++;
            TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
            if (config.refresh() || !rowsAreCurrent()) sourcesChanged(currentAccount);
        } else if (resumedUiClients > 0) {
            resumedUiClients--;
        }
    }

    private boolean rowsAreCurrent() {
        for (MessageObject row : store.getVisibleMessages()) {
            if (!rowIsCurrent(row)) return false;
            MessageObject reply = row.replyMessageObject;
            if (reply != null && !rowIsCurrent(reply)) return false;
        }
        return true;
    }

    private boolean rowIsCurrent(MessageObject row) {
        long did = row.getDialogId();
        return !row.deleted && !row.deletedByThanos
                && row.getRealId() > MessagesController.getInstance(currentAccount).deletedHistory.get(did, 0)
                && TimelinePosts.admits(currentAccount, did, row);
    }

    public boolean hasResumedUi() {
        return resumedUiClients > 0;
    }

    public void clear() {
        clear(false);
    }

    private void clear(boolean keepAccountPostVersions) {
        pendingEditorRefresh = false;
        keepEditedOlderViewport = keepEditedNewerViewport = false;
        retireSearchWindows();
        metadataEpoch++;
        if (!keepAccountPostVersions) {
            postRevisions.clear();
            reactionRevisions.clear();
            mediaEditDates.clear();
            dialogRevisions.clear();
            clearedHistory.clear();
            recentlyDeleted.clear();
        }
        sessionGeneration++;
        channelCacheSession++;
        loader.invalidateChannelCache();
        ChannelSubscriptionRegistry.getInstance(currentAccount).reset();
        for (Timeline timeline : timelines.values()) timeline.store.clear();
        timelines.clear();
        timelines.put(activeTimeline.categoryId, activeTimeline);
        hasChannels = false;
        hasIncludedChannels = false;
        cachedIncludedChannelCount = -1;
        initialUnreadScrollPending = true;
        activeTimeline.appliedConfig = TimelineSourceConfig.getInstance(currentAccount).snapshot();
        unreadTracker.clear();
        activeTimeline.scrollPosition = null;
        activeTimeline.unreadStarts = new HashMap<>();
        activeTimeline.unreadStartUnknown = new HashSet<>();
        loading = false;
        loadingNewer = false;
        moreNewerPages = false;
        olderPagingBoundsDirty = false;
        newerPagingBoundsDirty = false;
        attemptRounds = 0;
        staleEnumerationRetries = 0;
        initialLoadWaiters.clear();
        backfill.cancel();
        backfill.clearExhausted();
    }

    public void cancelLoads() {
        pendingEditorRefresh = false;
        keepEditedOlderViewport = keepEditedNewerViewport = false;
        retireSearchWindows();
        sessionGeneration++;
        loading = false;
        loadingNewer = false;
        moreNewerPages = false;
        olderPagingBoundsDirty = false;
        newerPagingBoundsDirty = false;
        attemptRounds = 0;
        staleEnumerationRetries = 0;
        initialLoadWaiters.clear();
        backfill.cancel();
    }

    private static int getInactiveCacheCap() {
        return switch (SharedConfig.getDevicePerformanceClass()) {
            case SharedConfig.PERFORMANCE_CLASS_LOW -> 300;
            case SharedConfig.PERFORMANCE_CLASS_HIGH -> 1000;
            default -> 600;
        };
    }

    public void trimForInactiveCache() {
        if (isUiActive()) {
            return;
        }
        Iterator<Timeline> iterator = timelines.values().iterator();
        while (iterator.hasNext()) {
            Timeline timeline = iterator.next();
            if (timeline != activeTimeline) {
                iterator.remove();
                timeline.store.clear();
            }
        }
        if (!store.isEmpty()) {
            store.trim(getInactiveCacheCap());
        }
    }

    public boolean isIncludedChannelPost(long dialogId) {
        if (!DialogObject.isChatDialog(dialogId) || !TimelineSourceConfig.getInstance(currentAccount).isShownInFeed(dialogId)) {
            return false;
        }
        MessagesController controller = MessagesController.getInstance(currentAccount);
        TLGen_Dialog dialog = controller.dialogs_dict.get(dialogId);
        return (dialog != null || !app.nimarkogram.messenger.AppConfig.askBiometricsToOpenArchive)
                && PostAdmission.channel(currentAccount, controller.getChat(-dialogId), dialog != null && dialog.folder_id == 1);
    }

    static boolean isEligibleChannel(TLGen_Chat chat) {
        return chat != null && !chat.min && chat.id > 0 && !chat.restricted && chat.access_hash != 0 && chat.broadcast && !chat.monoforum
                && !chat.noforwards && ChatObject.isChannelAndNotMegaGroup(chat) && !ChatObject.isCommunity(chat)
                && !chat.left && !ChatObject.isKickedFromChat(chat);
    }

    public boolean consumeInitialUnreadScroll() {
        boolean pending = initialUnreadScrollPending;
        initialUnreadScrollPending = false;
        return pending;
    }

    public int getUnreadCount() {
        return unreadTracker.getUnreadCount();
    }

    public void onPostSeen(MessageObject messageObject) {
        if (!TimelinePosts.isCurrentPost(currentAccount, messageObject)) return;
        long dialogId = messageObject.getDialogId();
        int realId = messageObject.getRealId();
        if (store.getMessage(dialogId, realId) != messageObject) return;
        if (!isUnreadStartLoaded(dialogId)) {
            return;
        }
        ChannelHistoryLoader.Cursor start = activeTimeline.unreadStarts.get(dialogId);
        if (start != null && realId > start.mid) {
            start.set(messageObject.messageOwner.date, dialogId, realId);
        }
        unreadTracker.onPostSeen(dialogId, realId);
    }

    private boolean isUnreadStartLoaded(long dialogId) {
        if (activeTimeline.unreadStartUnknown.contains(dialogId)) {
            return false;
        }
        ChannelHistoryLoader.Cursor start = activeTimeline.unreadStarts.get(dialogId);
        if (start == null || store.isEndReached()) {
            return true;
        }
        ChannelHistoryLoader.Cursor oldest = store.getOldestCursor();
        return oldest.isEmpty() || TimelineStore.compareTimeline(start.date, start.uid, start.mid, oldest.date, oldest.uid, oldest.mid) >= 0;
    }

    public void markAllRead() {
        unreadTracker.markAllRead();
    }

    public int findFirstUnreadIndex(ArrayList<MessageObject> messages) {
        return unreadTracker.findFirstUnreadIndex(messages);
    }

    public int countUnreadBelow(ArrayList<MessageObject> messages, int fromIndexExclusive) {
        return countUnreadInRange(messages, 0, fromIndexExclusive);
    }

    long getUnreadRevision() {
        return unreadTracker.getRevision();
    }

    int countUnreadInRange(ArrayList<MessageObject> messages, int startInclusive, int endExclusive) {
        return unreadTracker.countUnreadInRange(messages, startInclusive, endExclusive);
    }

    public void saveScrollPosition(int timelineId, long dialogId, int messageId, int offsetTop) {
        Timeline timeline = timelines.get(timelineId);
        TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        if (timeline == null || timeline != activeTimeline || !config.currentSession() || !isTimelineSelected()
                || !isConfigApplied() || store.isHidden(dialogId) || !canUsePost(dialogId, messageId)
                || store.getMessage(dialogId, messageId) == null) return;
        timeline.scrollPosition = new SavedScrollPosition(dialogId, messageId, offsetTop);
        FeedViewportCheckpoint.save(UserConfig.getInstance(currentAccount), config.getSelectedSourceId(),
                config.snapshot().getCategoryChannels(), timeline.scrollPosition);
    }

    public SavedScrollPosition getSavedScrollPosition() {
        if (!TimelineSourceConfig.getInstance(currentAccount).currentSession()) return null;
        return activeTimeline.scrollPosition != null ? activeTimeline.scrollPosition : rememberedCategoryScroll();
    }

    private void validateCategoryScrollOwner() {
        UserConfig user = UserConfig.getInstance(currentAccount);
        long session = app.nimarkogram.messenger.notifications.InAppNotifications.session(currentAccount);
        if (scrollUser != user.getClientUserId() || scrollLogin != user.loginTime || scrollSession != session) {
            categoryScroll.clear();
            scrollUser = user.getClientUserId();
            scrollLogin = user.loginTime;
            scrollSession = session;
        }
    }

    public void rememberCategoryScroll(String category) {
        validateCategoryScrollOwner();
        if (category == null || category.isEmpty() || scrollUser == 0 || !TimelineSourceConfig.getInstance(currentAccount).currentSession()
                || activeTimeline.scrollPosition == null) return;
        categoryScroll.remove(category);
        categoryScroll.put(category, activeTimeline.scrollPosition);
        if (categoryScroll.size() > 16) categoryScroll.remove(categoryScroll.keySet().iterator().next());
    }

    private boolean matchesCategoryAnchor(NativeFeedSources.Snapshot target) {
        validateCategoryScrollOwner();
        SavedScrollPosition requested = categoryScroll.get(target.id());
        if (requested == null) {
            requested = FeedViewportCheckpoint.read(UserConfig.getInstance(currentAccount), target.id(), target.dialogs());
            if (requested != null && !isCurrentPostId(requested.dialogId, requested.messageId)) return true;
        }
        if (requested == null || !target.dialogs().contains(requested.dialogId)) return true;
        SavedScrollPosition mounted = activeTimeline.scrollPosition;
        return mounted != null && mounted.dialogId == requested.dialogId
                && mounted.messageId == requested.messageId && mounted.offsetTop == requested.offsetTop;
    }

    private boolean hasCurrentRowsIn(java.util.Set<Long> dialogs) {
        boolean any = false;
        for (MessageObject row : store.getVisibleMessages()) {
            if (!dialogs.contains(row.getDialogId())) continue;
            if (!rowIsCurrent(row)) return false;
            MessageObject reply = row.replyMessageObject;
            if (reply != null && (!dialogs.contains(reply.getDialogId()) || !rowIsCurrent(reply))) return false;
            any = true;
        }
        return any;
    }

    public boolean hasRememberedCategoryScroll() {
        return rememberedCategoryScroll() != null;
    }

    private SavedScrollPosition rememberedCategoryScroll() {
        validateCategoryScrollOwner();
        SavedScrollPosition position = categoryScroll.get(NativeFeedSources.selectedId(currentAccount));
        return position != null && canUsePost(position.dialogId, position.messageId) ? position : null;
    }

    public static int storageMessageId(int account, long did, int id, TLRPC.Message owner) {
        if (!PostIdentityIndex.owns(owner)) return id;
        TimelineController controller = peekInstance(account);
        if (controller == null || !TimelineSourceConfig.getInstance(account).currentSession()
                || (id != owner.id && id != owner.realId) || owner.dialog_id != did) return 0;
        MessageObject row = controller.getMessage(did, owner.realId);
        if (row == null || row.messageOwner != owner) {
            for (Integer guid : controller.searchWindows.keySet()) {
                SearchWindow window = controller.searchWindow(guid);
                if (window == null) continue;
                row = window.rows.getMessage(did, owner.realId);
                if (row != null && row.messageOwner == owner) break;
            }
        }
        return row != null && row.messageOwner == owner ? owner.realId : 0;
    }

    public boolean hasNoSyntheticIds() {
        return store.hasNoSyntheticIds();
    }

    public MessageObject getMessage(long dialogId, int messageId) {
        return store.getMessage(dialogId, messageId);
    }

    private record SearchWindow(TimelineStore rows, TimelineStore timeline, int generation,
            NativeFeedSources.Snapshot sources) {}

    private SearchWindow searchWindow(int guid) {
        SearchWindow window = searchWindows.get(guid);
        return window != null && window.timeline == store && window.generation == sessionGeneration
                && window.sources.sameDataScope(NativeFeedSources.snapshot(currentAccount)) ? window : null;
    }

    public TimelineStore getDisplayedStore(int guid) {
        SearchWindow window = searchWindow(guid);
        return window == null ? store : window.rows;
    }

    public boolean hasSearchWindow(int guid) {
        return searchWindow(guid) != null;
    }

    public boolean ownsFeedRow(MessageObject row) {
        if (row == null || row.currentAccount != currentAccount || !TimelineSourceConfig.getInstance(currentAccount).currentSession()) return false;
        if (getMessage(row.getDialogId(), row.getRealId()) == row) return true;
        for (Integer guid : searchWindows.keySet()) {
            SearchWindow window = searchWindow(guid);
            if (window != null && window.rows.getMessage(row.getDialogId(), row.getRealId()) == row) return true;
        }
        return false;
    }

    public void cancelSearchWindowLoad(int guid) {
        SearchWindowLoad load = searchLoads.remove(guid);
        if (load != null) load.dispose();
    }

    public boolean discardSearchWindow(int guid) {
        cancelSearchWindowLoad(guid);
        return searchWindows.remove(guid) != null;
    }

    private void retireSearchWindows() {
        for (SearchWindowLoad load : searchLoads.values()) load.dispose();
        searchLoads.clear();
        searchWindows.clear();
    }

    public void resolveSearchWindow(MessageObject hit, int guid, java.util.function.BooleanSupplier current,
            java.util.function.Consumer<MessageObject> ready) {
        cancelSearchWindowLoad(guid);
        if (hit == null || hit.currentAccount != currentAccount || !current.getAsBoolean()) return;
        long dialog = hit.getDialogId();
        int realId = hit.getRealId();
        if (!isIncludedChannelPost(dialog) || !TimelinePosts.admits(currentAccount, dialog, hit) || realId <= 0) {
            ready.accept(null);
            return;
        }
        MessageObject existing = getDisplayedStore(guid).getMessage(dialog, realId);
        if (isAdmissibleSearchRow(existing, dialog)) {
            ready.accept(existing);
            return;
        }
        existing = store.getMessage(dialog, realId);
        if (isAdmissibleSearchRow(existing, dialog)) {
            discardSearchWindow(guid);
            ready.accept(existing);
            return;
        }
        MessagesController messages = MessagesController.getInstance(currentAccount);
        TLGen_InputPeer peer = messages.getInputPeer(dialog);
        if (!(peer instanceof TLGen_InputPeer_inputPeerChannel) || peer.channel_id != -dialog || peer.access_hash == 0) {
            ready.accept(null);
            return;
        }
        SearchWindowLoad load = new SearchWindowLoad(guid, dialog, realId, current, ready);
        searchLoads.put(guid, load);
        load.start(messages);
    }

    private boolean isAdmissibleSearchRow(MessageObject row, long dialog) {
        return row != null && !row.deleted && !row.deletedByThanos
                && canUsePost(dialog, row.getRealId())
                && TimelinePosts.admits(currentAccount, dialog, row);
    }

    private final class SearchWindowLoad implements NotificationCenter.NotificationCenterDelegate {
        private final int ownerGuid;
        private final int historyGuid = ConnectionsManager.generateClassGuid();
        private final long dialog;
        private final int realId;
        private final TimelineStore timeline = store;
        private final int generation = sessionGeneration;
        private final NativeFeedSources.Snapshot sources = NativeFeedSources.snapshot(currentAccount);
        private final NativeFeedSources.AccessStamp access;
        private final java.util.function.BooleanSupplier current;
        private final java.util.function.Consumer<MessageObject> ready;
        private final Runnable timeout = () -> finish(null);

        private SearchWindowLoad(int ownerGuid, long dialog, int realId, java.util.function.BooleanSupplier current,
                java.util.function.Consumer<MessageObject> ready) {
            this.ownerGuid = ownerGuid;
            this.dialog = dialog;
            this.access = NativeFeedSources.accessStamp(currentAccount, dialog);
            this.realId = realId;
            this.current = current;
            this.ready = ready;
        }

        private void start(MessagesController messages) {
            NotificationCenter center = NotificationCenter.getInstance(currentAccount);
            center.addObserver(this, NotificationCenter.messagesDidLoad);
            center.addObserver(this, NotificationCenter.loadingMessagesFailed);
            AndroidUtilities.runOnUIThread(timeout, 12_000);
            TLGen_Dialog sourceDialog = messages.getDialog(dialog);
            messages.loadMessages(dialog, 0, false, 32, realId, 0, true, 0,
                    historyGuid, MessagesController.LOAD_AROUND_MESSAGE, sourceDialog == null ? 0 : sourceDialog.top_message,
                    ChatActivity.MODE_DEFAULT, 0, 0, 1, false);
        }

        private boolean isCurrent() {
            return timeline == store && generation == sessionGeneration && current.getAsBoolean()
                    && sources.sameDataScope(NativeFeedSources.snapshot(currentAccount)) && isIncludedChannelPost(dialog);
        }

        private void finish(TimelineStore window) {
            if (searchLoads.get(ownerGuid) != this) return;
            cancelSearchWindowLoad(ownerGuid);
            if (!isCurrent()) return;
            if (window != null) {
                searchWindows.put(ownerGuid, new SearchWindow(window, timeline, generation, sources));
            }
            ready.accept(window == null ? null : window.getMessage(dialog, realId));
        }

        private void dispose() {
            NotificationCenter center = NotificationCenter.getInstance(currentAccount);
            center.removeObserver(this, NotificationCenter.messagesDidLoad);
            center.removeObserver(this, NotificationCenter.loadingMessagesFailed);
            AndroidUtilities.cancelRunOnUIThread(timeout);
            ConnectionsManager.getInstance(currentAccount).cancelRequestsForGuid(historyGuid);
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (account != currentAccount || searchLoads.get(ownerGuid) != this) return;
            if (id == NotificationCenter.loadingMessagesFailed) {
                if (args.length > 0 && Integer.valueOf(historyGuid).equals(args[0])) {
                    if (args.length > 2 && args[2] instanceof TLRPC.TL_error error) onScopedChannelFailure(dialog, error, access);
                    finish(null);
                }
                return;
            }
            if (id != NotificationCenter.messagesDidLoad || args.length < 15
                    || !Long.valueOf(dialog).equals(args[0]) || !Integer.valueOf(historyGuid).equals(args[10])
                    || !Integer.valueOf(1).equals(args[11]) || !Integer.valueOf(MessagesController.LOAD_AROUND_MESSAGE).equals(args[8])
                    || !Integer.valueOf(ChatActivity.MODE_DEFAULT).equals(args[14]) || !(args[2] instanceof ArrayList<?> page)) return;
            if (!isCurrent()) {
                cancelSearchWindowLoad(ownerGuid);
                return;
            }
            ArrayList<MessageObject> rows = new ArrayList<>(page.size());
            boolean found = false;
            for (Object item : page) {
                if (!(item instanceof MessageObject original) || !isAdmissibleSearchRow(original, dialog)) continue;
                MessageObject row = SearchHitFactory.materialize(currentAccount, dialog, TimelinePosts.copyMessage(original.messageOwner));
                if (row == null) continue;
                row.searchType = ChatActivity.SEARCH_FEED;
                rows.add(row);
                found |= row.getRealId() == realId;
            }
            if (!found) {
                if (!Boolean.TRUE.equals(args[3])) finish(null);
                return;
            }
            TimelineStore window = new TimelineStore();
            window.mergeRows(rows);
            window.setEndReached(true);
            finish(window);
        }
    }

    public int resolveRealMessageId(long dialogId, int messageId) {
        if (store.resolveRealDialogId(messageId) == dialogId) return store.resolveRealMessageId(dialogId, messageId);
        for (Integer guid : searchWindows.keySet()) {
            SearchWindow window = searchWindow(guid);
            if (window != null && window.rows.resolveRealDialogId(messageId) == dialogId) {
                return window.rows.resolveRealMessageId(dialogId, messageId);
            }
        }
        return store.resolveRealMessageId(dialogId, messageId);
    }

    public long resolveRealDialogId(int messageId) {
        long dialog = store.resolveRealDialogId(messageId);
        if (dialog != 0) return dialog;
        for (Integer guid : searchWindows.keySet()) {
            SearchWindow window = searchWindow(guid);
            if (window != null && (dialog = window.rows.resolveRealDialogId(messageId)) != 0) return dialog;
        }
        return 0;
    }

    public boolean loadInitial(int guid, int loadIndex) {
        if (!ensureCurrentConfig()) {
            return false;
        }
        final TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        final int expectedConfigGeneration = config.getGeneration();
        final int expectedCacheEpoch = loader.getChannelCacheEpoch();
        if (store.isEmpty()) {
            if (!loadMore(guid, loadIndex)) {
                initialLoadWaiters.add(new int[]{guid, loadIndex});
            }
            return false;
        }
        ArrayList<MessageObject> cachedMessages = store.getVisibleMessages();
        cachedMessages.removeIf(row -> !TimelinePosts.admits(currentAccount, row.getDialogId(), row));
        for (MessageObject messageObject : cachedMessages) {
            messageObject.viewsReloaded = false;
        }
        if (cachedMessages.isEmpty() && !store.isEndReached()) {
            if (!loadMore(guid, loadIndex)) {
                initialLoadWaiters.add(new int[]{guid, loadIndex});
            }
            return false;
        }
        if (!cachedMessages.isEmpty() && isConfigApplied()) {
            applyReadStateFromDialogs();
            postFeedResults(guid, loadIndex, cachedMessages, MessagesController.LOAD_BACKWARD, true, false);
            postFeedCount(guid);
            return true;
        }
        final int generation = sessionGeneration;
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            final ChannelHistoryLoader.ChannelEnumeration enumeration = loader.enumerateChannels(config, channelCacheSession, true);
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != sessionGeneration) {
                    return;
                }
                if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                    postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_BACKWARD, false, true);
                    postFeedCount(guid);
                    return;
                }
                applyEnumeration(enumeration);
                postFeedResults(guid, loadIndex, cachedMessages, MessagesController.LOAD_BACKWARD, false, enumeration.failed);
                postFeedCount(guid);
            });
        });
        return true;
    }

    private void applyReadStateFromDialogs() {
        LongSparseArray<TLGen_Dialog> dialogs = MessagesController.getInstance(currentAccount).dialogs_dict;
        for (Long dialogId : store.getLoadedDialogIds()) {
            applyLiveDialogReadState(dialogId, dialogs.get(dialogId));
        }
    }

    private void applyLiveDialogReadState(long dialogId, TLGen_Dialog dialog) {
        if (dialog == null) return;
        int readInboxMax = ChannelHistoryLoader.getEffectiveReadInboxMax(
                dialog.read_inbox_max_id, dialog.unread_count, dialog.top_message);
        unreadTracker.applyReadInboxMax(dialogId, readInboxMax);
    }

    private boolean ensureCurrentConfig() {
        if (pendingEditorRefresh) return false;
        if (!isTimelineSelected()) {
            if (isUiActive()) {
                return false;
            }
            activateSelectedTimeline();
        }
        if (!isConfigApplied()) {
            applyConfigChange(needsReload -> NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, needsReload));
        }
        return true;
    }

    public void markConfigApplied() {
        activeTimeline.appliedConfig = TimelineSourceConfig.getInstance(currentAccount).snapshot();
    }

    public void applyConfigChange(Utilities.Callback<Boolean> onApplied) {
        reconcileChannelSet(onApplied);
    }

    private void reconcileChannelSet(Utilities.Callback<Boolean> onApplied) {
        reconcileChannelSet(onApplied, false);
    }

    private void reconcileChannelSet(Utilities.Callback<Boolean> onApplied, boolean editedExpansion) {
        if (!isTimelineSelected()) {
            if (onApplied != null) {
                onApplied.run(false);
            }
            return;
        }
        final int generation = sessionGeneration;
        final Timeline timeline = activeTimeline;
        final TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        final int expectedConfigGeneration = config.getGeneration();
        final int expectedCacheEpoch = loader.getChannelCacheEpoch();
        if (store.isEmpty()) {
            loadChannels((channels, includedCount, failed, appliedConfig) -> {
                if (!failed && timeline == activeTimeline) {
                    timeline.appliedConfig = appliedConfig;
                }
                if (onApplied != null) {
                    onApplied.run(false);
                }
            });
            return;
        }
        final PageRevision editorRead = editedExpansion ? pageRevision() : null;
        final HashSet<Long> loadedBefore = store.getLoadedDialogIds();
        final HashSet<Long> hiddenBefore = store.getHiddenSnapshot();
        final ChannelHistoryLoader.Cursor newest = new ChannelHistoryLoader.Cursor();
        final ChannelHistoryLoader.Cursor oldest = new ChannelHistoryLoader.Cursor();
        newest.set(store.getNewestCursor().date, store.getNewestCursor().uid, store.getNewestCursor().mid);
        oldest.set(store.getOldestCursor().date, store.getOldestCursor().uid, store.getOldestCursor().mid);
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            final ChannelHistoryLoader.ChannelEnumeration enumeration = loader.enumerateChannels(config, channelCacheSession, true);
            if (enumeration.failed) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != sessionGeneration) {
                        return;
                    }
                    if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                        if (!canRetryStaleEnumeration()) {
                            if (onApplied != null) onApplied.run(editedExpansion);
                            return;
                        }
                        reconcileChannelSet(onApplied, editedExpansion);
                        return;
                    }
                    if (onApplied != null) {
                        onApplied.run(editedExpansion);
                    }
                });
                return;
            }
            ArrayList<Long> fillIds = new ArrayList<>();
            for (ChannelHistoryLoader.ChannelSnapshot channel : enumeration.included) {
                if (!loadedBefore.contains(channel.dialogId) || hiddenBefore.contains(channel.dialogId)) {
                    fillIds.add(channel.dialogId);
                }
            }
            boolean verifyWindow = editedExpansion && (enumeration.included.size() != enumeration.config.getCategoryChannels().size()
                    || !loader.coversEditedWindow(enumeration.included, fillIds, oldest));
            final ChannelHistoryLoader.WindowPage page = fillIds.isEmpty() ? null : loader.loadChannelWindow(fillIds, newest, oldest);
            if (page != null && page.failed) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != sessionGeneration) {
                        return;
                    }
                    if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                        if (!canRetryStaleEnumeration()) {
                            if (onApplied != null) onApplied.run(editedExpansion);
                            return;
                        }
                        reconcileChannelSet(onApplied, editedExpansion);
                        return;
                    }
                    if (onApplied != null) {
                        onApplied.run(editedExpansion);
                    }
                });
                return;
            }
            final boolean channelSetGrew = !fillIds.isEmpty();
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != sessionGeneration) {
                    return;
                }
                if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                    if (!canRetryStaleEnumeration()) {
                        if (onApplied != null) onApplied.run(editedExpansion);
                        return;
                    }
                    reconcileChannelSet(onApplied, editedExpansion);
                    return;
                }
                if (editorRead != null && !editorRead.equals(pageRevision())) {
                    onApplied.run(true);
                    return;
                }
                applyEnumeration(enumeration);
                timeline.appliedConfig = enumeration.config;
                HashSet<Long> includedSet = new HashSet<>();
                for (ChannelHistoryLoader.ChannelSnapshot channel : enumeration.included) {
                    includedSet.add(channel.dialogId);
                }
                store.applyIncludedDialogs(includedSet);
                boolean truncated = page != null && page.truncated;
                if (page != null && !truncated && !page.messages.isEmpty()) {
                    MessagesController messagesController = MessagesController.getInstance(currentAccount);
                    messagesController.putUsers(page.users, true);
                    FeedData.putCachedChats(messagesController, page.chats);
                    if (editedExpansion && page.messages.size() > ChannelHistoryLoader.PAGE_SIZE) {
                        preparePageRows(editorRead, page.messages, page.users, page.chats,
                                () -> isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch),
                                () -> onApplied.run(true), prepared -> {
                                    store.mergeRows(prepared);
                                    finishChannelSetChange(channelSetGrew, verifyWindow, onApplied);
                                });
                        return;
                    }
                    store.mergeRows(createMessageObjects(page.messages, page.users, page.chats));
                }
                finishChannelSetChange(channelSetGrew, truncated || verifyWindow, onApplied);
            });
        });
    }

    private void finishChannelSetChange(boolean grew, boolean truncated, Utilities.Callback<Boolean> onApplied) {
        if (grew) {
            store.setEndReached(false);
            if (loading) olderPagingBoundsDirty = true;
            if (loadingNewer) newerPagingBoundsDirty = true;
        }
        if (onApplied != null) onApplied.run(truncated);
    }

    public void refreshReadState(Runnable onDone) {
        final int generation = sessionGeneration;
        final TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        if (config.snapshot().getCategoryChannels().isEmpty()) {
            if (onDone != null) onDone.run();
            return;
        }
        final int expectedConfigGeneration = config.getGeneration();
        final int expectedCacheEpoch = loader.getChannelCacheEpoch();
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            final ChannelHistoryLoader.ChannelEnumeration enumeration = loader.enumerateChannels(config, channelCacheSession, true);
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != sessionGeneration) {
                    return;
                }
                if (isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                    applyEnumeration(enumeration);
                }
                if (onDone != null) {
                    onDone.run();
                }
            });
        });
    }

    public boolean loadMore(int guid, int loadIndex) {
        if (hasSearchWindow(guid) || !ensureCurrentConfig()) {
            return false;
        }
        if (loading || store.isEndReached() && !store.getOldestCursor().isEmpty()) {
            return false;
        }
        loading = true;
        initialNetworkStartedAt = -1;
        heldGuid = guid;
        heldLoadIndex = loadIndex;
        attemptRounds = 0;
        unreadBackfillRounds = 0;
        olderPagePreparationRetries = 0;
        tryLocalViewport = store.isEmpty() && store.getOldestCursor().isEmpty();
        initialViewport = null;
        if (tryLocalViewport) {
            TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
            initialViewport = activeTimeline.scrollPosition;
            if (initialViewport == null) initialViewport = FeedViewportCheckpoint.read(UserConfig.getInstance(currentAccount),
                    config.getSelectedSourceId(), config.snapshot().getCategoryChannels());
            if (initialViewport != null && (!config.snapshot().isIncluded(initialViewport.dialogId)
                    || !isCurrentPostId(initialViewport.dialogId, initialViewport.messageId))) initialViewport = null;
        }
        runAttempt();
        return true;
    }

    private void runAttempt() {
        final int guid = heldGuid;
        final int loadIndex = heldLoadIndex;
        final int generation = sessionGeneration;
        final TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        final int expectedConfigGeneration = config.getGeneration();
        final int expectedCacheEpoch = loader.getChannelCacheEpoch();
        if (config.snapshot().getCategoryChannels().isEmpty() || !config.currentSession()) {
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != sessionGeneration) return;
                loading = false;
                hasChannels = hasIncludedChannels = false;
                cachedIncludedChannelCount = 0;
                unreadTracker.clear();
                store.setEndReached(true);
                postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD);
                postFeedCount(guid);
                flushInitialLoadWaiters();
            });
            return;
        }
        final boolean firstPage = store.getOldestCursor().isEmpty();
        final boolean readLocal = firstPage && tryLocalViewport;
        final SavedScrollPosition anchor = initialViewport;
        final boolean verifyLocal = !firstPage && activeTimeline.verifyLocalWindow;
        final ChannelHistoryLoader.Cursor replayFrom = verifyLocal ? activeTimeline.replayOlderFrom : null;
        final ChannelHistoryLoader.Cursor localNewest = new ChannelHistoryLoader.Cursor();
        localNewest.set(store.getNewestCursor().date, store.getNewestCursor().uid, store.getNewestCursor().mid);
        final PageRevision olderRead = pageRevision();
        final ChannelHistoryLoader.Cursor cursor = new ChannelHistoryLoader.Cursor();
        cursor.set(store.getOldestCursor().date, store.getOldestCursor().uid, store.getOldestCursor().mid);
        final HashSet<Long> exhausted = backfill.getExhaustedSnapshot();
        if (readLocal && startupCache.takeOrWait(config.getSelectedSourceId(), anchor, ready -> {
            if (generation != sessionGeneration) return;
            if (ready != null && isTimelineSelected() && config.currentSession() && !olderPagingBoundsDirty
                    && expectedConfigGeneration == config.getGeneration()
                    && expectedCacheEpoch == loader.getChannelCacheEpoch() && olderRead.equals(pageRevision())
                    && useStartupPage(config.snapshot(), ready, guid, loadIndex)) return;
            runAttempt();
        })) return;
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            final ChannelHistoryLoader.ChannelEnumeration enumeration = loader.enumerateChannels(config, channelCacheSession, false);
            final ArrayList<ChannelHistoryLoader.ChannelSnapshot> channels = enumeration.included;
            if (enumeration.failed) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != sessionGeneration) {
                        return;
                    }
                    if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                        if (!canRetryStaleEnumeration()) {
                            loading = false;
                            postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true);
                            flushInitialLoadWaiters(true);
                            return;
                        }
                        attemptRounds = 0;
                        runAttempt();
                        return;
                    }
                    loading = false;
                    postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true);
                    postFeedCount(guid);
                    flushInitialLoadWaiters(true);
                });
                return;
            }
            if (channels.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != sessionGeneration) {
                        return;
                    }
                    if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                        if (canRetryStaleEnumeration()) {
                            olderPagingBoundsDirty = false;
                            attemptRounds = 0;
                            runAttempt();
                            return;
                        }
                        loading = false;
                        postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true);
                        postFeedCount(guid);
                        flushInitialLoadWaiters(true);
                        return;
                    }
                    applyEnumeration(enumeration);
                    olderPagingBoundsDirty = false;
                    unreadTracker.clear();
                    loading = false;
                    store.setEndReached(true);
                    postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD);
                    postFeedCount(guid);
                    flushInitialLoadWaiters();
                });
                return;
            }
            ChannelHistoryLoader.OlderPage local = readLocal ? loader.loadLocalViewport(channels, anchor) : null;
            final ChannelHistoryLoader.OlderPage page = local != null ? local : loader.loadOlderPage(channels, cursor, exhausted, verifyLocal, replayFrom, localNewest);
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != sessionGeneration) {
                    return;
                }
                if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                    if (!canRetryStaleEnumeration()) {
                        loading = false;
                        postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true);
                        flushInitialLoadWaiters(true);
                        return;
                    }
                    olderPagingBoundsDirty = false;
                    attemptRounds = 0;
                    runAttempt();
                    return;
                }
                if (olderPagingBoundsDirty || !page.failed && !olderRead.equals(pageRevision())) {
                    retryOlderPagePreparation(guid, loadIndex);
                    return;
                }
                applyEnumeration(enumeration);
                MessagesController messagesController = MessagesController.getInstance(currentAccount);

                if (page.failed) {
                    loading = false;
                    postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true);
                    postFeedCount(guid);
                    flushInitialLoadWaiters(true);
                    return;
                }

                activeTimeline.unreadStarts = page.unreadStarts;
                activeTimeline.unreadStartUnknown = page.unreadStartUnknown;
                if (keepEditedOlderViewport && attemptRounds == 0 && !page.backfillCandidates.isEmpty()) {
                    ArrayList<long[]> uncached = new ArrayList<>();
                    for (long[] candidate : page.backfillCandidates) {
                        if (candidate[2] == Integer.MAX_VALUE) uncached.add(candidate);
                    }
                    if (!uncached.isEmpty()) {
                        attemptRounds++;
                        activeTimeline.replayOlderFrom = new ChannelHistoryLoader.Cursor();
                        backfill.startRound(uncached);
                        return;
                    }
                }
                if (firstPage && !page.unreadBackfillCandidates.isEmpty() && unreadBackfillRounds < MAX_UNREAD_BACKFILL_ROUNDS) {
                    unreadBackfillRounds++;
                    startHistoryBackfill(page.unreadBackfillCandidates);
                    return;
                }

                messagesController.putUsers(page.users, true);
                FeedData.putCachedChats(messagesController, page.chats);
                if (!page.messages.isEmpty()) {
                    preparePagingRows(firstPage ? null : store, olderRead, page.messages, page.users, page.chats,
                            () -> !olderPagingBoundsDirty && isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch),
                            () -> retryOlderPagePreparation(guid, loadIndex),
                            rows -> finishOlderPage(page, firstPage, guid, loadIndex, rows));
                } else {
                    finishOlderPage(page, firstPage, guid, loadIndex, new ArrayList<>());
                }
            });
        });
    }

    private boolean useStartupPage(TimelineSourceConfig.Snapshot config, FeedStartupCache.Ready ready,
                                   int guid, int loadIndex) {
        for (ChannelHistoryLoader.ChannelSnapshot channel : ready.channels().included) {
            if (!config.isIncluded(channel.dialogId)) return false;
        }
        ArrayList<MessageObject> rows = ready.rows();
        if (!preparedRowsAreCurrent(rows, ready.access(), null)) return false;
        rows.removeIf(row -> !PostAdmission.visible(row));
        if (rows.isEmpty()) return false;
        applyEnumeration(ready.channels());
        ChannelHistoryLoader.OlderPage page = ready.page();
        MessagesController controller = MessagesController.getInstance(currentAccount);
        for (ChannelHistoryLoader.ChannelSnapshot channel : ready.channels().included) {
            applyLiveDialogReadState(channel.dialogId, controller.getDialog(channel.dialogId));
        }
        controller.putUsers(page.users, true);
        activeTimeline.unreadStarts = page.unreadStarts;
        activeTimeline.unreadStartUnknown = page.unreadStartUnknown;
        finishOlderPage(page, true, guid, loadIndex, rows);
        return true;
    }

    private void retryOlderPagePreparation(int guid, int loadIndex) {
        if (olderPagePreparationRetries++ >= MAX_PAGE_PREPARATION_RETRIES) {
            loading = false;
            postFeedResults(guid, loadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true);
            postFeedCount(guid);
            flushInitialLoadWaiters(true);
            return;
        }
        olderPagingBoundsDirty = false;
        attemptRounds = 0;
        runAttempt();
    }

    private void finishOlderPage(ChannelHistoryLoader.OlderPage page, boolean firstPage, int guid, int loadIndex,
                                 ArrayList<MessageObject> rows) {
        if (page.localPreview) {
            boolean foundAnchor = page.restored == null;
            for (MessageObject row : rows) {
                if (!foundAnchor && row.getDialogId() == page.restored.dialogId
                        && row.getRealId() == page.restored.messageId) foundAnchor = true;
            }
            if (!foundAnchor || rows.isEmpty()) {
                tryLocalViewport = page.restored != null;
                initialViewport = null;
                runAttempt();
                return;
            }
            activeTimeline.scrollPosition = page.restored;
        }
        activeTimeline.verifyLocalWindow = page.localPreview || page.replayNext != null;
        activeTimeline.replayOlderFrom = page.replayNext;
        store.getOldestCursor().set(page.last.date, page.last.uid, page.last.mid);
        if (firstPage && !page.first.isEmpty()) {
            store.getNewestCursor().set(page.first.date, page.first.uid, page.first.mid);
        }

        ArrayList<MessageObject> addedObjects = store.appendMessages(rows, false);

        if (page.localPreview) {
            loading = false;
            store.setEndReached(false);
            moreNewerPages = true;
            postFeedResults(guid, loadIndex, addedObjects, MessagesController.LOAD_FROM_UNREAD, true);
            postFeedCount(guid);
            flushInitialLoadWaiters();
            return;
        }
        if (addedObjects.isEmpty() && page.lastChunkRowCount == ChannelHistoryLoader.PAGE_SIZE) {
            runAttempt();
            return;
        }

        boolean isEnd = page.replayNext == null && !page.hasIncomplete && page.lastChunkRowCount < ChannelHistoryLoader.PAGE_SIZE;
        if (!addedObjects.isEmpty() || isEnd || page.backfillCandidates.isEmpty() || attemptRounds >= MAX_BACKFILL_ROUNDS_PER_LOAD) {
            loading = false;
            store.setEndReached(isEnd);
            postFeedResults(guid, loadIndex, addedObjects, MessagesController.LOAD_FROM_UNREAD);
            postFeedCount(guid);
            flushInitialLoadWaiters();
        } else {
            attemptRounds++;
            startHistoryBackfill(page.backfillCandidates);
        }
    }

    private void startHistoryBackfill(ArrayList<long[]> candidates) {
        backfill.startRound(candidates);
        if (loading && store.getVisibleCount() == 0 && initialNetworkStartedAt < 0) {
            initialNetworkStartedAt = android.os.SystemClock.uptimeMillis();
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedInitialNetworkWait);
        }
    }

    public long getInitialNetworkStart(int guid) {
        if (!loading || initialNetworkStartedAt < 0 || store.getVisibleCount() != 0) return -1;
        if (heldGuid == guid) return initialNetworkStartedAt;
        for (int[] waiter : initialLoadWaiters) {
            if (waiter[0] == guid) return initialNetworkStartedAt;
        }
        return -1;
    }

    private void postFeedResults(int guid, int loadIndex, ArrayList<MessageObject> messages, int loadType) {
        postFeedResults(guid, loadIndex, messages, loadType, false, false);
    }

    private void postFeedResults(int guid, int loadIndex, ArrayList<MessageObject> messages, int loadType, boolean hasMoreNewer) {
        postFeedResults(guid, loadIndex, messages, loadType, hasMoreNewer, false);
    }

    private void postFeedResults(int guid, int loadIndex, ArrayList<MessageObject> messages, int loadType, boolean hasMoreNewer, boolean failed) {
        postFeedResults(guid, loadIndex, messages, loadType, hasMoreNewer, failed, false);
    }

    private void postFeedResults(int guid, int loadIndex, ArrayList<MessageObject> messages, int loadType, boolean hasMoreNewer, boolean failed, boolean offline) {
        boolean keepViewport = loadType == MessagesController.LOAD_FROM_UNREAD && keepEditedOlderViewport;
        if (keepViewport && !failed) keepEditedOlderViewport = false;
        postFeedResults(guid, loadIndex, messages, loadType, hasMoreNewer, failed, offline, keepViewport);
    }

    private void postFeedResults(int guid, int loadIndex, ArrayList<MessageObject> messages, int loadType, boolean hasMoreNewer, boolean failed, boolean offline, boolean keepViewport) {
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.messagesDidLoad, 0L, messages.size(), messages, false, 0, 0, 0, 0, loadType, true, guid, loadIndex, 0, 0, ChatActivity.MODE_SEARCH, hasMoreNewer, failed, offline, keepViewport);
    }

    private void postFeedCount(int guid) {
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.hashtagSearchUpdated, guid, store.getCount(), store.isEndReached(), 0, 0, 0);
    }

    private boolean isEnumerationCurrent(ChannelHistoryLoader.ChannelEnumeration enumeration, TimelineSourceConfig config, int expectedConfigGeneration, int expectedCacheEpoch) {
        final boolean current = (enumeration.included.isEmpty() || config.currentSession())
                && loader.isEnumerationCurrent(enumeration)
                && enumeration.configGeneration == config.getGeneration()
                && enumeration.configGeneration == expectedConfigGeneration
                && enumeration.cacheEpoch == expectedCacheEpoch;
        if (current) {
            staleEnumerationRetries = 0;
        }
        return current;
    }

    private boolean canRetryStaleEnumeration() {
        if (staleEnumerationRetries >= MAX_STALE_ENUMERATION_RETRIES) {
            staleEnumerationRetries = 0;
            return false;
        }
        staleEnumerationRetries++;
        return true;
    }

    private void applyEnumeration(ChannelHistoryLoader.ChannelEnumeration enumeration) {
        if (enumeration.failed) {
            return;
        }
        FeedData.putCachedChats(MessagesController.getInstance(currentAccount), enumeration.channels);
        hasChannels = enumeration.hasChannels;
        hasIncludedChannels = !enumeration.included.isEmpty();
        cachedIncludedChannelCount = enumeration.included.size();
        for (ChannelHistoryLoader.ChannelSnapshot channel : enumeration.included) {
            int readInboxMax = channel.readInboxMax;
            if (readInboxMax <= 0 && channel.unreadCount <= 0) {
                readInboxMax = channel.topMessage;
            }
            unreadTracker.applyReadInboxMax(channel.dialogId, readInboxMax);
        }
    }

    private void flushInitialLoadWaiters() {
        flushInitialLoadWaiters(false);
    }

    private void flushInitialLoadWaiters(boolean failed) {
        flushInitialLoadWaiters(failed, false);
    }

    private void flushInitialLoadWaiters(boolean failed, boolean offline) {
        if (initialLoadWaiters.isEmpty()) {
            return;
        }
        ArrayList<int[]> waiters = new ArrayList<>(initialLoadWaiters);
        initialLoadWaiters.clear();
        ArrayList<MessageObject> cachedMessages = store.getVisibleMessages();
        cachedMessages.removeIf(row -> !TimelinePosts.admits(currentAccount, row.getDialogId(), row));
        for (int[] waiter : waiters) {
            postFeedResults(waiter[0], waiter[1], cachedMessages, MessagesController.LOAD_BACKWARD, false, failed, offline);
            postFeedCount(waiter[0]);
        }
    }

    private void onBackfillRoundFinished() {
        if (!loading) return;
        if (!backfill.roundFailed()) {
            runAttempt();
            return;
        }
        loading = false;
        boolean offline = backfill.roundOffline();
        postFeedResults(heldGuid, heldLoadIndex, new ArrayList<>(), MessagesController.LOAD_FROM_UNREAD, false, true, offline);
        postFeedCount(heldGuid);
        flushInitialLoadWaiters(true, offline);
    }

    public boolean loadNewer(int guid, int loadIndex) {
        if (hasSearchWindow(guid) || !ensureCurrentConfig()) {
            return false;
        }
        if (loadingNewer || store.getNewestCursor().isEmpty()) {
            return false;
        }
        loadingNewer = true;
        runLoadNewer(guid, loadIndex, 0);
        return true;
    }

    private void runLoadNewer(int guid, int loadIndex, int preparationRetries) {
        final int generation = sessionGeneration;
        final TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        final int expectedConfigGeneration = config.getGeneration();
        final int expectedCacheEpoch = loader.getChannelCacheEpoch();
        final ChannelHistoryLoader.Cursor cursor = new ChannelHistoryLoader.Cursor();
        cursor.set(store.getNewestCursor().date, store.getNewestCursor().uid, store.getNewestCursor().mid);
        final boolean verifyLocal = activeTimeline.verifyLocalWindow;
        final boolean firstVerification = activeTimeline.replayOlderFrom == null;
        final PageRevision read = pageRevision();
        final ChannelHistoryLoader.Cursor oldest = new ChannelHistoryLoader.Cursor();
        oldest.set(store.getOldestCursor().date, store.getOldestCursor().uid, store.getOldestCursor().mid);
        final HashSet<Long> exhausted = verifyLocal ? backfill.getExhaustedSnapshot() : null;
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            final ChannelHistoryLoader.ChannelEnumeration enumeration = loader.enumerateChannels(config, channelCacheSession, false);
            final ArrayList<ChannelHistoryLoader.ChannelSnapshot> channels = enumeration.included;
            if (enumeration.failed) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != sessionGeneration) {
                        return;
                    }
                    if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                        if (!canRetryStaleEnumeration()) {
                            loadingNewer = false;
                            postNewerMessagesLoaded(guid, loadIndex, null, false, true);
                            return;
                        }
                        runLoadNewer(guid, loadIndex, preparationRetries);
                        return;
                    }
                    loadingNewer = false;
                    postNewerMessagesLoaded(guid, loadIndex, null, false, true);
                });
                return;
            }
            if (channels.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != sessionGeneration) {
                        return;
                    }
                    if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                        if (!canRetryStaleEnumeration()) {
                            loadingNewer = false;
                            postNewerMessagesLoaded(guid, loadIndex, null, false, true);
                            return;
                        }
                        newerPagingBoundsDirty = false;
                        runLoadNewer(guid, loadIndex, preparationRetries);
                        return;
                    }
                    newerPagingBoundsDirty = false;
                    loadingNewer = false;
                    postNewerMessagesLoaded(guid, loadIndex, null, false);
                    postFeedCount(guid);
                });
                return;
            }
            final ChannelHistoryLoader.NewerPage page = loader.loadNewerPage(channels, cursor);
            final ChannelHistoryLoader.OlderPage coverage = verifyLocal && !page.failed && (firstVerification || !page.hasMore)
                    ? loader.verifyLocalViewport(channels, oldest, cursor, exhausted) : null;
            AndroidUtilities.runOnUIThread(() -> {
                if (generation != sessionGeneration) {
                    return;
                }
                if (!isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                    if (!canRetryStaleEnumeration()) {
                        loadingNewer = false;
                        postNewerMessagesLoaded(guid, loadIndex, null, false, true);
                        return;
                    }
                    newerPagingBoundsDirty = false;
                    runLoadNewer(guid, loadIndex, preparationRetries);
                    return;
                }
                if (newerPagingBoundsDirty) {
                    newerPagingBoundsDirty = false;
                    if (store.getNewestCursor().isEmpty()) {
                        loadingNewer = false;
                        postNewerMessagesLoaded(guid, loadIndex, null, false);
                        postFeedCount(guid);
                    } else {
                        retryNewerPagePreparation(guid, loadIndex, preparationRetries);
                    }
                    return;
                }
                if (page.failed) {
                    loadingNewer = false;
                    postNewerMessagesLoaded(guid, loadIndex, null, false, true);
                    return;
                }
                applyEnumeration(enumeration);
                final boolean includeCoverage = isNewerCoverageCurrent(coverage, oldest);
                final java.util.function.BooleanSupplier valid = () -> !newerPagingBoundsDirty
                        && (!includeCoverage || isNewerCoverageCurrent(coverage, oldest))
                        && isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch);
                final Runnable retry = () -> retryNewerPagePreparation(guid, loadIndex, preparationRetries);
                ArrayList<TLRPC.Message> messages = page.messages;
                ArrayList<TLGen_User> users = page.users;
                ArrayList<TLGen_Chat> chats = page.chats;
                if (includeCoverage && !coverage.messages.isEmpty()) {
                    messages = new ArrayList<>(page.messages);
                    HashSet<PostKey> pending = new HashSet<>();
                    for (TLRPC.Message row : page.messages) pending.add(new PostKey(row.dialog_id, row.id));
                    for (TLRPC.Message row : coverage.messages) {
                        if (!hasMaterializedPost(store, row)
                                && pending.add(new PostKey(row.dialog_id, row.id))) messages.add(row);
                    }
                    if (messages.size() > page.messages.size()) {
                        users = new ArrayList<>(page.users);
                        users.addAll(coverage.users);
                        chats = new ArrayList<>(page.chats);
                        chats.addAll(coverage.chats);
                    }
                }
                MessagesController messagesController = MessagesController.getInstance(currentAccount);
                messagesController.putUsers(users, true);
                FeedData.putCachedChats(messagesController, chats);
                preparePagingRows(store, read, messages, users, chats, valid, retry,
                        rows -> finishNewerPage(page, includeCoverage ? coverage : null, rows, guid, loadIndex));
            });
        });
    }

    private void retryNewerPagePreparation(int guid, int loadIndex, int retries) {
        if (retries >= MAX_PAGE_PREPARATION_RETRIES) {
            loadingNewer = false;
            postNewerMessagesLoaded(guid, loadIndex, null, false, true);
        } else {
            newerPagingBoundsDirty = false;
            runLoadNewer(guid, loadIndex, retries + 1);
        }
    }

    private boolean isNewerCoverageCurrent(ChannelHistoryLoader.OlderPage coverage, ChannelHistoryLoader.Cursor oldest) {
        ChannelHistoryLoader.Cursor current = store.getOldestCursor();
        return coverage != null && !coverage.failed && activeTimeline.verifyLocalWindow
                && oldest.date == current.date && oldest.uid == current.uid && oldest.mid == current.mid;
    }

    private void finishNewerPage(ChannelHistoryLoader.NewerPage page, ChannelHistoryLoader.OlderPage coverage,
            ArrayList<MessageObject> rows, int guid, int loadIndex) {
        loadingNewer = false;
        store.getNewestCursor().set(page.first.date, page.first.uid, page.first.mid);
        ArrayList<MessageObject> added = rows.isEmpty() ? null : store.appendMessages(rows, true);
        if (coverage != null) {
            activeTimeline.unreadStarts = coverage.unreadStarts;
            activeTimeline.unreadStartUnknown = coverage.unreadStartUnknown;
            if (!coverage.rewindCoveredWindow) {
                activeTimeline.replayOlderFrom = null;
            } else if (activeTimeline.replayOlderFrom == null) {
                activeTimeline.replayOlderFrom = new ChannelHistoryLoader.Cursor();
            }
            activeTimeline.verifyLocalWindow = coverage.rewindCoveredWindow;
        }
        postNewerMessagesLoaded(guid, loadIndex, added, page.hasMore);
        if (!page.hasMore) postFeedCount(guid);
        if (added != null) trimForInactiveCache();
    }

    private void postNewerMessagesLoaded(int guid, int loadIndex, ArrayList<MessageObject> addedObjects, boolean hasMore) {
        postNewerMessagesLoaded(guid, loadIndex, addedObjects, hasMore, false);
    }

    private void postNewerMessagesLoaded(int guid, int loadIndex, ArrayList<MessageObject> addedObjects, boolean hasMore, boolean failed) {
        if (!failed) moreNewerPages = hasMore;
        ArrayList<MessageObject> notifyObjects = new ArrayList<>();
        int loadType = MessagesController.LOAD_BACKWARD;
        if (addedObjects != null && !addedObjects.isEmpty()) {
            notifyObjects.addAll(addedObjects);
            Collections.reverse(notifyObjects);
            loadType = MessagesController.LOAD_FORWARD;
        }
        boolean keepViewport = keepEditedNewerViewport;
        if (!failed && !hasMore) keepEditedNewerViewport = false;
        postFeedResults(guid, loadIndex, notifyObjects, loadType, hasMore, failed, false, keepViewport);
    }

    private record PageRevision(int session, long epoch, long changes) {}

    private PageRevision pageRevision() {
        return new PageRevision(sessionGeneration, metadataEpoch, metadataClock);
    }

    void prepareStartupRows(ChannelHistoryLoader.ChannelEnumeration channels, ChannelHistoryLoader.OlderPage page,
                            Map<Long, NativeFeedSources.AccessStamp> access,
                            BooleanSupplier validPage, Runnable discard, Consumer<ArrayList<MessageObject>> publish) {
        MessagesController controller = MessagesController.getInstance(currentAccount);
        Set<Long> scope = new HashSet<>();
        for (TLGen_Chat chat : channels.channels) {
            TLGen_Chat known = controller.getChat(chat.id);
            TLGen_Dialog dialog = controller.getDialog(-chat.id);
            if (dialog == null && app.nimarkogram.messenger.AppConfig.askBiometricsToOpenArchive) {
                discard.run();
                return;
            }
            boolean archived = dialog != null && dialog.folder_id == 1;
            if (!FeedData.eligible(controller, currentAccount, known == null || known.min ? chat : known, archived)) {
                discard.run();
                return;
            }
            if (known == null || known.min) controller.putChat(chat, true);
            scope.add(-chat.id);
        }
        preparePageRows(null, scope, access, page.messages, page.users, page.chats, validPage, discard, publish);
    }

    private void preparePageRows(PageRevision revision, ArrayList<TLRPC.Message> messages,
                                 ArrayList<TLGen_User> users, ArrayList<TLGen_Chat> chats,
                                 BooleanSupplier validPage, Runnable retry, Consumer<ArrayList<MessageObject>> publish) {
        preparePageRows(revision, null, new HashMap<>(), messages, users, chats, validPage, retry, publish);
    }

    private void preparePagingRows(TimelineStore timeline, PageRevision revision, ArrayList<TLRPC.Message> messages,
                                   ArrayList<TLGen_User> users, ArrayList<TLGen_Chat> chats,
                                   BooleanSupplier validPage, Runnable retry, Consumer<ArrayList<MessageObject>> publish) {
        if (timeline == null || timeline.isEmpty() || messages.isEmpty()) {
            preparePageRows(revision, messages, users, chats, validPage, retry, publish);
            return;
        }
        ArrayList<TLRPC.Message> pending = new ArrayList<>(messages.size());
        ArrayList<TLRPC.Message> existing = new ArrayList<>();
        for (TLRPC.Message message : messages) {
            if (hasMaterializedPost(timeline, message)) existing.add(message);
            else pending.add(message);
        }
        preparePageRows(revision, pending, users, chats,
                () -> validPage.getAsBoolean() && store == timeline
                        && existing.stream().allMatch(message -> hasMaterializedPost(timeline, message)),
                retry, publish);
    }

    private static boolean hasMaterializedPost(TimelineStore timeline, TLRPC.Message message) {
        MessageObject row = timeline.getMessage(message.dialog_id, message.id);
        return row != null && row.getRealId() == message.id;
    }

    private void preparePageRows(PageRevision revision, Set<Long> startupScope, Map<Long, NativeFeedSources.AccessStamp> access,
                                 ArrayList<TLRPC.Message> messages,
                                 ArrayList<TLGen_User> users, ArrayList<TLGen_Chat> chats,
                                 BooleanSupplier validPage, Runnable retry, Consumer<ArrayList<MessageObject>> publish) {
        if (!canPreparePage(revision)) return;
        if ((revision != null && !revision.equals(pageRevision())) || !validPage.getAsBoolean()) {
            retry.run();
            return;
        }
        ArrayList<TLRPC.Message> admitted = new ArrayList<>(messages.size());
        for (TLRPC.Message message : messages) {
            long did = message.dialog_id;
            if (!canMaterializePagePost(did, message.id, message, startupScope)) continue;
            PostAdmission.prepareReply(currentAccount, message);
            access.computeIfAbsent(did, peer -> NativeFeedSources.accessStamp(currentAccount, peer));
            if (message.reply_to != null && message.reply_to.reply_to_peer_id != null) {
                long peer = DialogObject.getPeerDialogId(message.reply_to.reply_to_peer_id);
                access.computeIfAbsent(peer, id -> NativeFeedSources.accessStamp(currentAccount, id));
            }
            admitted.add(message);
        }
        if (admitted.isEmpty()) {
            publish.accept(new ArrayList<>());
            return;
        }
        HashMap<Long, TLGen_User> userMap = new HashMap<>();
        for (TLGen_User user : users) userMap.put(user.id, user);
        HashMap<Long, TLGen_Chat> chatMap = new HashMap<>();
        for (TLGen_Chat chat : chats) chatMap.put(chat.id, chat);
        ArrayList<MessageObject> rows = new ArrayList<>(admitted.size());
        Runnable retryOnUi = () -> AndroidUtilities.runOnUIThread(() -> {
            if (canPreparePage(revision)) retry.run();
        });
        Runnable publishOnUi = () -> AndroidUtilities.runOnUIThread(() -> {
            if (!canPreparePage(revision)) return;
            if ((revision != null && !revision.equals(pageRevision())) || !validPage.getAsBoolean()
                    || !preparedRowsAreCurrent(rows, access, startupScope)) {
                retry.run();
                return;
            }
            if (startupScope == null) rows.removeIf(row -> !PostAdmission.visible(row));
            publish.accept(rows);
        });
        Runnable build = new Runnable() {
            private int index;
            @Override public void run() {
                if (!canPreparePage(revision)) return;
                try {
                    int end = Math.min(index + ChannelHistoryLoader.PAGE_SIZE, admitted.size());
                    for (; index < end; index++) {
                        rows.add(makeFeedRow(admitted.get(index), userMap, chatMap, false));
                    }
                    if (index < admitted.size()) {
                        if (!Utilities.stageQueue.postRunnable(this)) retryOnUi.run();
                        return;
                    }
                    if (!canPreparePage(revision)) return;
                    ArrayList<MessageObject> media = null;
                    for (MessageObject row : rows) {
                        if (isPlainTextRow(row)) continue;
                        if (media == null) media = new ArrayList<>();
                        media.add(row);
                    }
                    if (media == null) {
                        publishOnUi.run();
                    } else if (!org.telegram.messenger.FileLoader.getInstance(currentAccount)
                            .checkMediaExistanceAsync(media, publishOnUi)) {
                        retryOnUi.run();
                    }
                } catch (RuntimeException error) {
                    org.telegram.messenger.FileLog.e(error);
                    retryOnUi.run();
                }
            }
        };
        if (!Utilities.stageQueue.postRunnable(build)) retry.run();
    }

    private boolean canPreparePage(PageRevision revision) {
        return revision == null || revision.session == sessionGeneration;
    }

    private static boolean isPlainTextRow(MessageObject row) {
        TLRPC.MessageMedia media = row.messageOwner.media;
        return row.type == MessageObject.TYPE_TEXT && (media == null || media instanceof TLRPC.TL_messageMediaEmpty)
                && !row.isAnimatedEmoji() && (row.photoThumbs == null || row.photoThumbs.isEmpty());
    }

    private boolean canMaterializePagePost(long dialog, int id, TLRPC.Message message) {
        return DialogObject.isChatDialog(dialog) && isCurrentPostId(dialog, id)
                && PostAdmission.allows(currentAccount, message, dialog);
    }

    private boolean canMaterializePagePost(long dialog, int id, TLRPC.Message message, Set<Long> startupScope) {
        if (startupScope == null) return canMaterializePagePost(dialog, id, message);
        return startupScope.contains(dialog) && canNavigateReplyPost(dialog, id)
                && PostAdmission.allowsPost(MessagesController.getInstance(currentAccount), message, dialog);
    }

    private boolean preparedRowsAreCurrent(ArrayList<MessageObject> rows,
                                           Map<Long, NativeFeedSources.AccessStamp> access, Set<Long> startupScope) {
        for (NativeFeedSources.AccessStamp stamp : access.values()) {
            if (!stamp.equals(NativeFeedSources.accessStamp(currentAccount, stamp.dialog()))) return false;
        }
        for (MessageObject row : rows) {
            long did = row.getDialogId();
            if (!canMaterializePagePost(did, row.getRealId(), row.messageOwner, startupScope)) return false;
            TLRPC.MessageReplyHeader reply = row.messageOwner.reply_to;
            if (reply != null) {
                long peer = reply.reply_to_peer_id == null ? did : DialogObject.getPeerDialogId(reply.reply_to_peer_id);
                if (!canNavigateReplyPost(peer, reply.reply_to_msg_id)) return false;
            }
        }
        return true;
    }

    private MessageObject makeFeedRow(TLRPC.Message message, HashMap<Long, TLGen_User> users,
                                      HashMap<Long, TLGen_Chat> chats, boolean checkMedia) {
        return new MessageObject(currentAccount, message, null, users, chats, null, null,
                true, checkMedia, 0, false, false, false, ChatActivity.SEARCH_FEED);
    }

    private ArrayList<MessageObject> createMessageObjects(ArrayList<TLRPC.Message> loadedMessages, ArrayList<TLGen_User> users, ArrayList<TLGen_Chat> chats) {
        HashMap<Long, TLGen_User> usersDict = new HashMap<>();
        HashMap<Long, TLGen_Chat> chatsDict = new HashMap<>();
        for (TLGen_User user : users) {
            usersDict.put(user.id, user);
        }
        for (TLGen_Chat chat : chats) {
            chatsDict.put(chat.id, chat);
        }
        ArrayList<MessageObject> messageObjects = new ArrayList<>(loadedMessages.size());
        for (TLRPC.Message msg : loadedMessages) {
            if (!canMaterializePagePost(msg.dialog_id, msg.id, msg)) continue;
            PostAdmission.prepareReply(currentAccount, msg);
            MessageObject row = makeFeedRow(msg, usersDict, chatsDict, true);
            if (PostAdmission.visible(row)) messageObjects.add(row);
        }
        return messageObjects;
    }

    public void loadChannels(ChannelsCallback callback) {
        loadChannels(false, callback);
    }

    public void loadChannels(boolean forceRefresh, ChannelsCallback callback) {
        final TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        final int sessionGen = sessionGeneration;
        final int expectedConfigGeneration = config.getGeneration();
        final int expectedCacheEpoch = loader.getChannelCacheEpoch();
        MessagesStorage.getInstance(currentAccount).getStorageQueue().postRunnable(() -> {
            ChannelHistoryLoader.ChannelEnumeration enumeration = loader.enumerateChannels(config, channelCacheSession, forceRefresh);
            AndroidUtilities.runOnUIThread(() -> {
                if (sessionGen != sessionGeneration
                        || !isEnumerationCurrent(enumeration, config, expectedConfigGeneration, expectedCacheEpoch)) {
                    if (callback != null) {
                        callback.onChannels(new ArrayList<>(), 0, true, enumeration.config);
                    }
                    return;
                }
                applyEnumeration(enumeration);
                if (!enumeration.failed) {
                    FeedData.putCachedChats(MessagesController.getInstance(currentAccount), enumeration.channels);
                }
                if (callback != null) {
                    callback.onChannels(enumeration.channels, enumeration.included.size(), enumeration.failed, enumeration.config);
                }
            });
        });
    }

    public interface ChannelsCallback {
        void onChannels(ArrayList<TLGen_Chat> channels, int includedCount, boolean failed, TimelineSourceConfig.Snapshot config);
    }

    void removeIneligible(long did, int realId) {
        if (!deleteMessages(did, new ArrayList<>(Collections.singletonList(realId))).isEmpty()) {
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, false);
        }
    }

    private void invalidateReplies(long dialogId, java.util.Set<Integer> ids, int maxId) {
        if (ids == null) dialogRevisions.put(dialogId, ++metadataClock);
        else for (int id : ids) bumpPostVersion(dialogId, id, false);
        HashSet<PostKey> changed = new HashSet<>();
        for (TimelineStore active : allStores()) {
            for (MessageObject row : active.getMessages()) {
                TLRPC.MessageReplyHeader header = row.messageOwner.reply_to;
                if (header == null || header.reply_to_msg_id <= 0) continue;
                long target = header.reply_to_peer_id == null ? row.getDialogId() : DialogObject.getPeerDialogId(header.reply_to_peer_id);
                if (target != dialogId) continue;
                int id = header.reply_to_msg_id;
                if (ids == null ? id <= maxId : ids.contains(id)) {
                    row.replyMessageObject = null;
                    row.applyTimestampsHighlightForReplyMsg();
                    changed.add(new PostKey(row.getDialogId(), row.getRealId()));
                }
            }
        }
        publish(ChangeKind.REPLIES, changed);
    }

    public ArrayList<Integer> deleteMessages(long dialogId, ArrayList<Integer> realIds) {
        if (realIds != null) invalidateReplies(dialogId, new HashSet<>(realIds), 0);
        boolean[] removedAny = new boolean[1];
        ArrayList<Integer> deletedIds = store.deleteMessages(dialogId, realIds, removedAny);
        if (removedAny[0] || realIds != null && !realIds.isEmpty() && isIncludedChannelPost(dialogId)) {
            onFeedRowsRemoved();
        }
        for (Timeline timeline : timelines.values()) {
            if (timeline != activeTimeline) {
                timeline.store.deleteMessages(dialogId, realIds, removedAny);
            }
        }
        for (SearchWindow window : searchWindows.values()) {
            deletedIds.addAll(window.rows.deleteMessages(dialogId, realIds, removedAny));
        }
        return deletedIds;
    }

    public ArrayList<Integer> deleteHistory(long dialogId, int maxId) {
        invalidateReplies(dialogId, null, maxId);
        boolean[] removedAny = new boolean[1];
        ArrayList<Integer> deletedIds = store.deleteHistory(dialogId, maxId, removedAny);
        if (removedAny[0] || maxId > 0 && isIncludedChannelPost(dialogId)) {
            onFeedRowsRemoved();
        }
        for (Timeline timeline : timelines.values()) {
            if (timeline != activeTimeline) {
                timeline.store.deleteHistory(dialogId, maxId, removedAny);
            }
        }
        for (SearchWindow window : searchWindows.values()) {
            deletedIds.addAll(window.rows.deleteHistory(dialogId, maxId, removedAny));
        }
        return deletedIds;
    }

    private void onFeedRowsRemoved() {
        if (loading) {
            olderPagingBoundsDirty = true;
        }
        if (loadingNewer) {
            newerPagingBoundsDirty = true;
        }
    }

    public enum ChangeKind { EDIT, MEDIA, COUNTERS, REACTIONS, REPLIES, REPLY_READY, DELETE }
    public record PostKey(long dialog, int id) {}
    public record RowsChange(ChangeKind kind, java.util.Set<PostKey> keys, long dialog,
            java.util.Set<Integer> deletedIds, int through) {}
    public record PostVersion(int session, long epoch, long dialog, long post, long reactions) {}

    private final java.util.concurrent.ConcurrentHashMap<PostKey, Long> postRevisions = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<PostKey, Long> reactionRevisions = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Long> dialogRevisions = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, Integer> clearedHistory = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<PostKey, Boolean> recentlyDeleted = Collections.synchronizedMap(new LinkedHashMap<>());
    private long metadataClock;
    private volatile long metadataEpoch;
    private final LinkedHashMap<PostKey, Integer> mediaEditDates = new LinkedHashMap<>();

    private ArrayList<TimelineStore> allStores() {
        ArrayList<TimelineStore> result = new ArrayList<>();
        for (Timeline timeline : timelines.values()) result.add(timeline.store);
        for (SearchWindow window : searchWindows.values()) result.add(window.rows);
        return result;
    }

    public boolean canUsePost(long dialog, int id) {
        return isIncludedChannelPost(dialog) && isCurrentPostId(dialog, id);
    }

    private boolean isCurrentPostId(long dialog, int id) {
        return id > 0 && !recentlyDeleted.containsKey(new PostKey(dialog, id))
                && id > clearedHistory.getOrDefault(dialog, 0)
                && id > MessagesController.getInstance(currentAccount).deletedHistory.get(dialog, 0);
    }

    public boolean canNavigateReplyPost(long dialog, int id) {
        if (!DialogObject.isChatDialog(dialog) || !TimelineSourceConfig.getInstance(currentAccount).currentSession()
                || !isCurrentPostId(dialog, id)) return false;
        MessagesController controller = MessagesController.getInstance(currentAccount);
        TLGen_Dialog row = controller.dialogs_dict.get(dialog);
        return (row != null || !app.nimarkogram.messenger.AppConfig.askBiometricsToOpenArchive)
                && PostAdmission.channel(currentAccount, controller.getChat(-dialog), row != null && row.folder_id == 1);
    }

    public PostVersion postVersion(long dialog, int id, boolean withReactions) {
        PostKey key = new PostKey(dialog, id);
        return new PostVersion(sessionGeneration, metadataEpoch, dialogRevisions.getOrDefault(dialog, 0L),
                postRevisions.getOrDefault(key, 0L), withReactions ? reactionRevisions.getOrDefault(key, 0L) : 0L);
    }

    public boolean isPostVersionCurrent(long dialog, int id, PostVersion version, boolean withReactions) {
        return canUsePost(dialog, id) && postVersion(dialog, id, withReactions).equals(version);
    }

    private void bumpPostVersion(long dialog, int id, boolean reactions) {
        var map = reactions ? reactionRevisions : postRevisions;
        map.put(new PostKey(dialog, id), ++metadataClock);
        if (map.size() > 4096) {
            metadataEpoch++;
            postRevisions.clear();
            reactionRevisions.clear();
        }
    }

    private void rememberDeletion(long dialog, int id) {
        synchronized (recentlyDeleted) {
            recentlyDeleted.put(new PostKey(dialog, id), true);
            if (recentlyDeleted.size() > 4096) {
                recentlyDeleted.remove(recentlyDeleted.keySet().iterator().next());
                metadataEpoch++;
            }
        }
    }

    private void publish(ChangeKind kind, java.util.Set<PostKey> keys) {
        if (!keys.isEmpty()) NotificationCenter.getInstance(currentAccount).postNotificationName(
                NotificationCenter.feedRowsChanged, new RowsChange(kind, java.util.Set.copyOf(keys), 0, java.util.Set.of(), 0));
    }

    void notifyRepliesResolved(java.util.Set<PostKey> keys) {
        publish(ChangeKind.REPLY_READY, keys);
    }

    private void publishDeletion(long dialog, java.util.Set<Integer> ids, int through) {
        NotificationCenter.getInstance(currentAccount).postNotificationNameInternal(NotificationCenter.feedRowsChanged, true,
                new RowsChange(ChangeKind.DELETE, java.util.Set.of(), dialog, java.util.Set.copyOf(ids), through));
    }

    private void applyNativeMedia(TLRPC.Message raw) {
        long dialog = MessageObject.getDialogId(raw);
        int id = raw.realId == 0 ? raw.id : raw.realId;
        if (!(raw instanceof TLRPC.TL_message) || !DialogObject.isChatDialog(dialog)
                || !(raw.peer_id instanceof TLGen_Peer_peerChannel) || raw.peer_id.channel_id != -dialog
                || !isCurrentPostId(dialog, id)) return;
        PostKey key = new PostKey(dialog, id);
        if (raw.edit_date < mediaEditDates.getOrDefault(key, 0)) return;

        var rows = Collections.newSetFromMap(new java.util.IdentityHashMap<MessageObject, Boolean>());
        for (TimelineStore target : allStores()) {
            MessageObject row = target.getMessage(dialog, id);
            if (row == null) continue;
            if (raw.edit_date < row.messageOwner.edit_date) return;
            rows.add(row);
        }
        boolean included = isIncludedChannelPost(dialog);
        if (included || !rows.isEmpty()) onFeedRowsRemoved();
        if (!canNavigateReplyPost(dialog, id)
                || !PostAdmission.allowsPost(MessagesController.getInstance(currentAccount), raw, dialog)) {
            if (rows.isEmpty()) invalidateReplies(dialog, Collections.singleton(id), 0);
            else removeIneligible(dialog, id);
            return;
        }
        if (included || !rows.isEmpty()) {
            mediaEditDates.remove(key);
            mediaEditDates.put(key, raw.edit_date);
            if (mediaEditDates.size() > 4096) mediaEditDates.remove(mediaEditDates.keySet().iterator().next());
        }
        for (MessageObject row : rows) {
            patchRowMedia(row, raw.media, raw.attachPath);
            if (!PostAdmission.allowsPost(MessagesController.getInstance(currentAccount), row.messageOwner, dialog)
                    || !PostAdmission.visible(row)) {
                removeIneligible(dialog, id);
                return;
            }
        }
        invalidateReplies(dialog, Collections.singleton(id), 0);
        if (!rows.isEmpty()) publish(ChangeKind.MEDIA, Collections.singleton(key));
    }

    private static void patchRowMedia(MessageObject row, TLRPC.MessageMedia media, String attachPath) {
        TLRPC.Message owner = row.messageOwner;
        TLRPC.MessageMedia before = owner.media;
        if (!java.util.Objects.equals(owner.attachPath, attachPath)) row.attachPathExists = false;
        boolean sameFile = before == media || before != null && media != null
                && (before.document != null && media.document != null && before.document.id == media.document.id
                || before.photo != null && media.photo != null && before.photo.id == media.photo.id);
        if (!sameFile) row.mediaExists = false;
        owner.media = media;
        owner.attachPath = attachPath;
        if (media == null) owner.flags &= ~TLRPC.MESSAGE_FLAG_HAS_MEDIA;
        else owner.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA;
        row.photoThumbs = row.photoThumbs2 = null;
        row.photoThumbsObject = row.photoThumbsObject2 = null;
        row.strippedThumb = null;
        int previousType = row.type;
        row.setType();
        if (previousType == row.type || row.type == MessageObject.TYPE_EMOJIS) row.generateThumbs(false);
        if (previousType != row.type) {
            row.caption = null;
            row.generateCaption();
            row.resetLayout();
        }
    }

    private void applyNativeEdits(long dialog, ArrayList<?> replacements) {
        HashSet<PostKey> edited = new HashSet<>();
        HashSet<Integer> affected = new HashSet<>();
        HashSet<Integer> removed = new HashSet<>();
        for (Object item : replacements) {
            if (!(item instanceof MessageObject source) || source.currentAccount != currentAccount
                    || source.getDialogId() != dialog || source.getRealId() <= 0) continue;
            int id = source.getRealId();
            if (!canUsePost(dialog, id)) continue;
            affected.add(id);
            if (!TimelinePosts.admits(currentAccount, dialog, source)) {
                removed.add(id);
                continue;
            }
            PostKey key = new PostKey(dialog, id);
            int mediaRevision = mediaEditDates.getOrDefault(key, -1);
            for (TimelineStore target : allStores()) {
                MessageObject existing = target.getMessage(dialog, id);
                if (existing == null || existing.messageOwner.edit_date > source.messageOwner.edit_date) continue;
                MessageObject replacement = TimelinePosts.createReplacementFor(currentAccount, existing, source);
                if (source.messageOwner.edit_date <= mediaRevision) {
                    patchRowMedia(replacement, existing.messageOwner.media, existing.messageOwner.attachPath);
                    replacement.attachPathExists = existing.attachPathExists;
                    replacement.mediaExists = existing.mediaExists;
                    if (!TimelinePosts.admits(currentAccount, dialog, replacement)) {
                        removed.add(id);
                        break;
                    }
                }
                target.replaceMessage(existing, replacement);
                edited.add(key);
            }
        }
        if (!affected.isEmpty()) {
            onFeedRowsRemoved();
            invalidateReplies(dialog, affected, 0);
        }
        if (!removed.isEmpty()) {
            deleteMessages(dialog, new ArrayList<>(removed));
            publishDeletion(dialog, removed, 0);
        }
        publish(ChangeKind.EDIT, edited);
    }

    private void applyNativeViews(LongSparseArray<SparseIntArray> channelViews, LongSparseArray<SparseIntArray> channelForwards,
            LongSparseArray<SparseArray<TLGen_MessageReplies>> channelReplies, boolean addingReplies) {
        HashSet<PostKey> updated = new HashSet<>();
        for (TimelineStore target : allStores()) {
            updateCounters(target, channelViews, true, updated);
            updateCounters(target, channelForwards, false, updated);
            if (channelReplies == null) continue;
            for (int i = 0; i < channelReplies.size(); i++) {
                long dialog = channelReplies.keyAt(i);
                SparseArray<TLGen_MessageReplies> values = channelReplies.valueAt(i);
                if (values == null) continue;
                for (int j = 0; j < values.size(); j++) {
                    int mid = values.keyAt(j);
                    MessageObject row = target.getMessage(dialog, mid);
                    if (row == null || !canUsePost(dialog, mid)) continue;
                    TLGen_MessageReplies current = row.messageOwner.replies;
                    TLGen_MessageReplies merged = org.telegram.messenger.ChatMessagesMetadataController.mergeReplyCounters(current, values.valueAt(j), addingReplies);
                    if (current == merged) continue;
                    row.messageOwner.replies = merged;
                    row.animateComments = true;
                    updated.add(new PostKey(dialog, mid));
                }
            }
        }
        publish(ChangeKind.COUNTERS, updated);
    }

    private void updateCounters(TimelineStore target, LongSparseArray<SparseIntArray> counters, boolean views,
            HashSet<PostKey> updated) {
        if (counters == null) return;
        for (int i = 0; i < counters.size(); i++) {
            long dialog = counters.keyAt(i);
            SparseIntArray values = counters.valueAt(i);
            if (values == null) continue;
            for (int j = 0; j < values.size(); j++) {
                int mid = values.keyAt(j);
                MessageObject row = target.getMessage(dialog, mid);
                if (row == null || !canUsePost(dialog, mid)) continue;
                int count = values.valueAt(j);
                if (views && count > row.messageOwner.views) row.messageOwner.views = count;
                else if (!views && count > row.messageOwner.forwards) row.messageOwner.forwards = count;
                else continue;
                updated.add(new PostKey(dialog, mid));
            }
        }
    }

    private void applyNativeReactions(long dialog, int id, TLGen_MessageReactions_messageReactions reactions) {
        if (resolveRealDialogId(id) == dialog) id = resolveRealMessageId(dialog, id);
        if (!canUsePost(dialog, id)) return;
        bumpPostVersion(dialog, id, true);
        boolean changed = false;
        for (TimelineStore target : allStores()) {
            MessageObject row = target.getMessage(dialog, id);
            if (row == null) continue;
            MessageObject.updateReactions(row.messageOwner, TimelinePosts.copyReactions(reactions));
            changed = true;
        }
        if (changed) publish(ChangeKind.REACTIONS, java.util.Set.of(new PostKey(dialog, id)));
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount) return;
        if (id == NotificationCenter.appDidLogout) {
            startupCache.clear();
            categoryScroll.clear();
            if (isUiActive()) observe(false);
            clear();
            TimelineSourceConfig.getInstance(account).refresh();
            uiActiveClients = resumedUiClients = 0;
            synchronized (lockObjects[currentAccount]) {
                if (Instance[currentAccount] == this) Instance[currentAccount] = null;
            }
            return;
        }
        if (!TimelineSourceConfig.getInstance(currentAccount).currentSession()) return;
        if (id == NotificationCenter.chatInfoCantLoad && args.length > 1 && args[0] instanceof Long channelId
                && channelId > 0 && args[1] instanceof Integer reason && reason >= 0 && reason <= 2) {
            if (args.length > 2 && args[2] instanceof NativeFeedSources.AccessStamp stamp
                    && !NativeFeedSources.accessStamp(currentAccount, -channelId).equals(stamp)) return;
            denyChannelAccess(channelId, false, NativeFeedSources.selectedContains(currentAccount, channelId), false);
        } else if (id == NotificationCenter.didUpdateMessagesViews && args.length >= 4 && args[3] instanceof Boolean adding) {
            applyNativeViews((LongSparseArray<SparseIntArray>) args[0], (LongSparseArray<SparseIntArray>) args[1],
                    (LongSparseArray<SparseArray<TLGen_MessageReplies>>) args[2], adding);
        } else if (id == NotificationCenter.didUpdateReactions && args.length >= 3 && args[0] instanceof Long dialog
                && args[1] instanceof Integer mid && args[2] instanceof TLGen_MessageReactions_messageReactions reactions) {
            applyNativeReactions(dialog, mid, reactions);
        } else if (id == NotificationCenter.updateMessageMedia && args.length > 0 && args[0] instanceof TLRPC.Message raw) {
            applyNativeMedia(raw);
        } else if (id == NotificationCenter.replaceMessagesObjects && args.length >= 2 && args[0] instanceof Long did
                && args[1] instanceof ArrayList<?> replacements && (args.length < 3 || !Boolean.TRUE.equals(args[2]))) {
            applyNativeEdits(did, replacements);
        } else if (id == NotificationCenter.didUpdateConnectionState) {
            backfill.finishIfOffline();
        } else if (id == NotificationCenter.messagesDidLoad) {
            backfill.onMessagesDidLoad(args);
        } else if (id == NotificationCenter.loadingMessagesFailed) {
            backfill.onLoadingMessagesFailed(args);
        } else if (id == NotificationCenter.messagesDeleted) {
            if ((Boolean) args[2]) {
                return;
            }
            long channelId = (Long) args[1];
            if (channelId == 0) {
                return;
            }
            long dialogId = channelId > 0 ? -channelId : channelId;
            if (!isIncludedChannelPost(dialogId) && !store.hasMessagesForDialog(dialogId)) return;
            ArrayList<Integer> ids = (ArrayList<Integer>) args[0];
            for (int mid : ids) rememberDeletion(dialogId, mid);
            deleteMessages(dialogId, ids);
            publishDeletion(dialogId, new HashSet<>(ids), 0);
        } else if (id == NotificationCenter.historyCleared) {
            long did = (Long) args[0];
            if (!DialogObject.isChatDialog(did)) {
                return;
            }
            int through = (Integer) args[1];
            if (!isIncludedChannelPost(did) && !store.hasMessagesForDialog(did)) return;
            clearedHistory.merge(did, through, Math::max);
            deleteHistory(did, through);
            publishDeletion(did, java.util.Set.of(), through);
        } else if (id == NotificationCenter.removeAllMessagesFromDialog && args.length > 0 && args[0] instanceof Long did
                && DialogObject.isChatDialog(did) && isIncludedChannelPost(did)) {
            onFeedRowsRemoved();
            loader.invalidateChannelCache();
            deleteHistory(did, Integer.MAX_VALUE);
            publishDeletion(did, java.util.Set.of(), Integer.MAX_VALUE);
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, false);
        }
    }

    public static void onChannelAccessLost(int account, long channelId, NativeFeedSources.AccessStamp stamp) {
        updateChannelAccess(account, channelId, stamp, false, false);
    }

    public static void onChannelMembershipEnded(int account, long channelId, NativeFeedSources.AccessStamp stamp) {
        updateChannelAccess(account, channelId, stamp, true, true);
    }

    public static void onChannelMembershipUnavailable(int account, long channelId, NativeFeedSources.AccessStamp stamp) {
        updateChannelAccess(account, channelId, stamp, false, true);
    }

    private static void updateChannelAccess(int account, long channelId, NativeFeedSources.AccessStamp stamp, boolean left, boolean membershipOnly) {
        long dialog = -channelId;
        if (channelId <= 0 || stamp == null) return;
        NativeFeedSources.AccessStamp now = NativeFeedSources.accessStamp(account, dialog);
        if (!now.equals(stamp) && (left || membershipOnly
                || !NativeFeedSources.acceptsReadDenial(account, dialog, stamp))) return;
        boolean selectedSource = NativeFeedSources.selectedContains(account, channelId);
        boolean removed = left && FeedStore.removeChannel(UserConfig.getInstance(account), stamp, channelId);
        TimelineController feed = peekInstance(account);
        if (feed != null && TimelineSourceConfig.getInstance(account).currentSession()) {
            feed.denyChannelAccess(channelId, removed, selectedSource, membershipOnly);
        } else if (removed || NativeFeedSources.configured(account, dialog) || hasCatalogCandidate(account, channelId)) {
            NativeFeedSources.denyServerAccess(account, dialog, membershipOnly);
        }
        if (left) {
            FeedEditorActivity.onChannelRemoved(account, channelId);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.feedChannelAccessChanged);
        }
    }

    private static boolean hasCatalogCandidate(int account, long channelId) {
        TLGen_Chat chat = MessagesController.getInstance(account).getChat(channelId);
        return (chat == null && FeedEditorActivity.hasDraftChannel(account, channelId))
                || (chat != null && chat.broadcast && ChatObject.isChannelAndNotMegaGroup(chat));
    }

    public static void onChannelInfoReceived(int account, long channelId, List<TLGen_Chat> chats,
                                              NativeFeedSources.AccessStamp stamp) {
        long dialog = -channelId;
        if (stamp == null) return;
        for (TLGen_Chat chat : chats) {
            if (chat.id != channelId) continue;
            if (chat instanceof TLGen_Chat_channel && !chat.min && (chat.left || chat.kicked)) {
                updateChannelAccess(account, channelId, stamp, true, !ChatObject.isKickedFromChat(chat));
                return;
            }
            if (chat.left || ChatObject.isKickedFromChat(chat)) {
                updateChannelAccess(account, channelId, stamp, false, !ChatObject.isKickedFromChat(chat));
                return;
            }
            if (!(chat instanceof TLGen_Chat_channel) || chat.min || !chat.broadcast || chat.megagroup
                    || chat.monoforum || chat.restricted || chat.access_hash == 0 || ChatObject.isCommunity(chat)
                    || !NativeFeedSources.isServerDenied(account, dialog)) return;
            TimelineController feed = peekInstance(account);
            if (feed != null) {
                feed.onScopedChannelRecovered(dialog, stamp);
            } else if (NativeFeedSources.restoreServerAccess(account, dialog, stamp)) {
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.feedNeedReload, false);
            }
            return;
        }
    }

    private void denyChannelAccess(long channelId, boolean removed, boolean selectedSource, boolean membershipOnly) {
        long dialog = -channelId;
        TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        boolean affected = selectedSource || config.isShownInFeed(dialog) || store.hasMessagesForDialog(dialog);
        if (!affected && !removed && !NativeFeedSources.configured(currentAccount, dialog)) {
            if (hasCatalogCandidate(currentAccount, channelId)) NativeFeedSources.denyServerAccess(currentAccount, dialog, membershipOnly);
            return;
        }
        if (!NativeFeedSources.denyServerAccess(currentAccount, dialog, membershipOnly) && !removed) return;
        for (SearchWindowLoad request : new ArrayList<>(searchLoads.values())) {
            if (request.dialog == dialog) cancelSearchWindowLoad(request.ownerGuid);
        }
        loader.invalidateChannelCache();
        deleteHistory(dialog, Integer.MAX_VALUE);
        config.refresh();
        activeTimeline.appliedConfig = config.snapshot();
        for (Timeline timeline : timelines.values()) if (timeline != activeTimeline) timeline.appliedConfig = null;
        publishDeletion(dialog, java.util.Set.of(), Integer.MAX_VALUE);
        notifyCategoriesChanged();
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, affected && store.isEmpty());
    }

    public void onScopedChannelFailure(long dialog, TLRPC.TL_error error, NativeFeedSources.AccessStamp access) {
        onScopedChannelFailure(currentAccount, dialog, error, access);
    }

    public static void onScopedChannelFailure(int account, long dialog, TLRPC.TL_error error, NativeFeedSources.AccessStamp access) {
        if (dialog >= 0 || error == null || access == null) return;
        if ("CHANNEL_PRIVATE".equals(error.text) || "CHANNEL_PUBLIC_GROUP_NA".equals(error.text)
                || "USER_BANNED_IN_CHANNEL".equals(error.text)) onChannelAccessLost(account, -dialog, access);
    }

    public void onScopedChannelRecovered(long dialog, NativeFeedSources.AccessStamp access) {
        if (!NativeFeedSources.restoreServerAccess(currentAccount, dialog, access)) return;
        TimelineSourceConfig config = TimelineSourceConfig.getInstance(currentAccount);
        if (!config.refresh() || !config.isShownInFeed(dialog)) return;
        dialogRevisions.put(dialog, ++metadataClock);
        loader.invalidateChannelCache();
        if (isUiActive()) {
            reconcileChannelSet(needsReload -> NotificationCenter.getInstance(currentAccount).postNotificationName(
                    NotificationCenter.feedNeedReload, needsReload));
        } else {
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedNeedReload, false);
        }
    }

}
