// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import androidx.collection.LongSparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;

import java.util.ArrayList;
import java.util.HashSet;

public class TimelineChatBinding {

    public interface Host {
        ArrayList<MessageObject> getMessages();

        boolean isListReady();

        default boolean canPositionPausedViewport() { return false; }

        void notifyMessageRemoved(int messageIndex);

        void notifyMessageInserted(int messageIndex);

        void notifyAllMessagesChanged();

        void scrollToMessage(int messageIndex, int offsetPx);

        void scrollToMessageAnimated(int messageIndex, int offsetPx);

        int getLastVisibleMessageIndex();

        int getNewestVisibleMessageIndex();

        boolean canScrollToNewer();

        int getDistanceToNewerPx();

        boolean isListScrollIdle();

        boolean isScrollAnimationRunning();

        void setPagedownCount(int count);

        void setPagedownButtonVisible(boolean visible);

        boolean isPagedownButtonVisible();

        void invalidateVisiblePart();

        int nextStableId();

        boolean isFirstLoadComplete();

        void reloadFeed();

        void requestOlderFeedPage();

        ScrollAnchor captureScrollAnchor();

        void restoreScrollAnchor(ScrollAnchor anchor);

        void materializeRow(MessageObject row);

        void dematerializeRow(MessageObject row);

        void deleteRows(ArrayList<Integer> syntheticIds);

        int stableIdForDateHeader(int dateKeyInt);

        void onFeedListChanged();

        void showEmptyFeedState();

        void showEmptyFeedProgress();

        BaseFragment getFragment();
    }

    public static final class ScrollAnchor {
        public final MessageObject row;
        public final int offsetTop;

        public ScrollAnchor(MessageObject row, int offsetTop) {
            this.row = row;
            this.offsetTop = offsetTop;
        }
    }

    private final int currentAccount;
    private final Host host;
    private final boolean restoreDrawerScrollPosition;
    private boolean restoreSavedScrollPosition;

    private static final int PAGEDOWN_SCROLL_THRESHOLD = AndroidUtilities.dp(100);
    private static final int NEAR_NEWEST_THRESHOLD = AndroidUtilities.dp(160);

    private boolean viewportActive;
    private boolean initialScrollApplied;
    private boolean readyToMarkAsRead;
    private boolean pendingDividerScroll;
    private ScrollAnchor pendingInitialScrollRestore;
    private boolean scrollPreservedNewerToUnread;
    private int preserveScrollLoadIndex = -1;
    private MessageObject unreadDivider;
    private int lastPagedownCount = -1;
    private int unreadPrefixEnd, unreadPrefixCount, unreadPrefixRows = -1;
    private long unreadPrefixRevision;
    private boolean pagedownShownByScroll;
    private int totalScrollDy;
    private Runnable channelsChangedCallback;

    private boolean settleAtNewestScheduled;
    private boolean destroyed;
    private final Runnable settleAtNewestRunnable = this::settleAtNewestNow;

    private void settleAtNewestNow() {
        settleAtNewestScheduled = false;
        if (!destroyed && viewportActive && host.isListReady()
                && !host.isScrollAnimationRunning() && !host.canScrollToNewer()) {
            settleUnreadDivider();
        }
    }

    public TimelineChatBinding(int currentAccount, Host host, boolean restoreDrawerScrollPosition) {
        this.currentAccount = currentAccount;
        this.host = host;
        this.restoreDrawerScrollPosition = restoreDrawerScrollPosition;
    }

    public void setChannelsChangedCallback(Runnable callback) {
        channelsChangedCallback = callback;
    }

    public void notifyChannelsChanged() {
        if (channelsChangedCallback != null) {
            channelsChangedCallback.run();
        }
    }

    public void resetUiState() {
        resetUiState(false);
    }

    public void resetUiState(boolean restoreSavedScrollPosition) {
        unreadPrefixRows = -1;
        this.restoreSavedScrollPosition = restoreSavedScrollPosition;
        initialScrollApplied = false;
        readyToMarkAsRead = false;
        pendingDividerScroll = false;
        pendingInitialScrollRestore = null;
        scrollPreservedNewerToUnread = false;
        preserveScrollLoadIndex = -1;
        unreadDivider = null;
        lastPagedownCount = -1;
        pagedownShownByScroll = false;
        totalScrollDy = 0;
        if (settleAtNewestScheduled) {
            AndroidUtilities.cancelRunOnUIThread(settleAtNewestRunnable);
            settleAtNewestScheduled = false;
        }
    }

    private boolean hasMaterializedPostRows() {
        ArrayList<MessageObject> messages = host.getMessages();
        for (int i = 0; i < messages.size(); i++) {
            if (TimelinePosts.isPostRow(messages.get(i))) {
                return true;
            }
        }
        return false;
    }

    public void onMessagesLoaded() {
        unreadPrefixRows = -1;
        if (!canPositionViewport() || !hasMaterializedPostRows()) {
            return;
        }
        if (!initialScrollApplied) {
            initialScrollApplied = true;
            TimelineController feedController = TimelineController.getInstance(currentAccount);
            boolean initialUnreadScroll = feedController.consumeInitialUnreadScroll();
            TimelineController.SavedScrollPosition savedPosition = restoreDrawerScrollPosition || restoreSavedScrollPosition
                    ? feedController.getSavedScrollPosition() : null;
            restoreSavedScrollPosition = false;
            MessageObject savedRow = savedPosition == null ? null
                    : feedController.getMessage(savedPosition.dialogId, savedPosition.messageId);
            if (savedRow != null && host.getMessages().contains(savedRow)) {
                applyUnreadDivider(false);
                pendingInitialScrollRestore = new ScrollAnchor(savedRow, savedPosition.offsetTop);
                requestPendingInitialPosition();
            } else {
                boolean scrollToDivider = initialUnreadScroll;
                if (!scrollToDivider && host.getDistanceToNewerPx() <= NEAR_NEWEST_THRESHOLD) {
                    scrollToDivider = true;
                }
                applyUnreadDivider(scrollToDivider);
            }
        } else if (hasPendingInitialPosition()) {
            requestPendingInitialPosition();
        }
    }

    public void onHostResumed() {
        if (!host.getMessages().isEmpty()) {
            onMessagesLoaded();
        }
        requestPendingInitialPosition();
    }

    private boolean hasPendingInitialPosition() {
        return pendingInitialScrollRestore != null || pendingDividerScroll;
    }

    private boolean canPositionViewport() {
        return host.isListReady() && (!host.getFragment().isPaused() || host.canPositionPausedViewport());
    }

    private void requestPendingInitialPosition() {
        if (!canPositionViewport()) {
            return;
        }
        if (pendingInitialScrollRestore != null) {
            host.restoreScrollAnchor(pendingInitialScrollRestore);
            return;
        }
        if (!pendingDividerScroll) {
            return;
        }
        int index = unreadDivider == null ? -1 : host.getMessages().indexOf(unreadDivider);
        if (index < 0) {
            pendingDividerScroll = false;
            readyToMarkAsRead = true;
            return;
        }
        host.scrollToMessage(index, AndroidUtilities.dp(48));
    }

    public void setViewportActive(boolean active) {
        if (viewportActive == active) {
            return;
        }
        viewportActive = active;
        if (!active) {
            if (settleAtNewestScheduled) {
                AndroidUtilities.cancelRunOnUIThread(settleAtNewestRunnable);
                settleAtNewestScheduled = false;
            }
            return;
        }
        onHostResumed();
        if (!host.getMessages().isEmpty()) {
            onVisiblePartInvalidated();
        }
    }

    public boolean canMarkVisibleAsRead() {
        return !destroyed && viewportActive && !host.getFragment().isPaused()
                && !TimelineController.getInstance(currentAccount).hasSearchWindow(host.getFragment().getClassGuid())
                && initialScrollApplied && readyToMarkAsRead
                && !pendingDividerScroll && pendingInitialScrollRestore == null
                && !BaseFragment.hasSheets(host.getFragment());
    }

    public void onPostCellVisible(MessageObject messageObject, boolean scrolledPast, boolean atNewest) {
        if (messageObject == null || messageObject.isSponsored()) {
            return;
        }
        if (!canMarkVisibleAsRead() || !scrolledPast && !atNewest) {
            return;
        }
        if (host.getFragment() instanceof org.telegram.ui.ChatActivity chat) {
            android.view.View list = chat.getChatListView();
            if (list == null || !list.isShown() || list.getWindowVisibility() != android.view.View.VISIBLE || list.getAlpha() <= 0f) {
                return;
            }
        }
        TimelineController.getInstance(currentAccount).onPostSeen(messageObject);
    }


    public void markAllRead() {
        TimelineController.getInstance(currentAccount).markAllRead();
        applyUnreadDivider(false);
        requestPendingInitialPosition();
        host.invalidateVisiblePart();
    }

    public void settleUnreadDivider() {
        if (!canMarkVisibleAsRead() || !host.isListReady()) {
            return;
        }
        host.invalidateVisiblePart();
        applyUnreadDivider(false);
        requestPendingInitialPosition();
        updatePagedownCounter();
    }

    public void onScrollAnimationFinished() {
        if (!destroyed && viewportActive && !settleAtNewestScheduled) {
            settleAtNewestScheduled = true;
            AndroidUtilities.runOnUIThread(settleAtNewestRunnable);
        }
    }

    public void destroy() {
        destroyed = true;
        if (settleAtNewestScheduled) {
            AndroidUtilities.cancelRunOnUIThread(settleAtNewestRunnable);
            settleAtNewestScheduled = false;
        }
        pendingInitialScrollRestore = null;
    }

    public void saveScrollPosition(int timelineId) {
        if (destroyed || !initialScrollApplied || hasPendingInitialPosition() || host.isScrollAnimationRunning()) return;
        if (TimelineController.getInstance(currentAccount).hasSearchWindow(host.getFragment().getClassGuid())) return;
        if (!host.isListReady()) {
            return;
        }
        ScrollAnchor anchor = host.captureScrollAnchor();
        if (anchor != null && anchor.row != null) {
            TimelineController.getInstance(currentAccount).saveScrollPosition(timelineId,
                    anchor.row.getDialogId(), anchor.row.getRealId(), anchor.offsetTop);
        }
    }

    public void applyUnreadDivider() {
        applyUnreadDivider(true);
    }

    public void onReadStateRefreshed() {
        ScrollAnchor anchor = host.captureScrollAnchor();
        boolean preservePendingInitialPosition = hasPendingInitialPosition();
        applyUnreadDivider(false);
        requestPendingInitialPosition();
        if (!preservePendingInitialPosition || !hasPendingInitialPosition()) {
            host.restoreScrollAnchor(anchor);
        }
        lastPagedownCount = -1;
        updatePagedownCounter();
        host.invalidateVisiblePart();
    }

    public void onPreserveScrollLoadStarted(int loadIndex) {
        preserveScrollLoadIndex = loadIndex;
    }

    public boolean consumePreserveScrollLoad(int loadIndex) {
        if (preserveScrollLoadIndex != loadIndex) {
            return false;
        }
        preserveScrollLoadIndex = -1;
        return true;
    }

    public void beforePreservedNewerMessagesInserted() {
        scrollPreservedNewerToUnread = viewportActive && !hasPendingInitialPosition()
                && host.isListScrollIdle() && !host.isScrollAnimationRunning()
                && host.getDistanceToNewerPx() <= NEAR_NEWEST_THRESHOLD;
    }

    public boolean afterPreservedNewerMessagesInserted() {
        boolean scrollToUnread = scrollPreservedNewerToUnread;
        applyUnreadDivider(scrollToUnread, true);
        scrollPreservedNewerToUnread = false;
        return scrollToUnread;
    }

    public void applyUnreadDivider(boolean scrollToDivider) {
        applyUnreadDivider(scrollToDivider, false);
    }

    private void applyUnreadDivider(boolean scrollToDivider, boolean itemizeScrollChanges) {
        unreadPrefixRows = -1;
        if (!host.isListReady()) {
            return;
        }
        ArrayList<MessageObject> messages = host.getMessages();
        if (messages.isEmpty()) {
            unreadDivider = null;
            readyToMarkAsRead = false;
            return;
        }
        int oldIndex = unreadDivider == null ? -1 : messages.indexOf(unreadDivider);
        MessageObject existing = oldIndex >= 0 ? unreadDivider : null;
        if (oldIndex >= 0) {
            messages.remove(oldIndex);
        }
        unreadDivider = null;

        int index = TimelineController.getInstance(currentAccount).findFirstUnreadIndex(messages);
        if (index < 0) {
            pendingDividerScroll = false;
            if (oldIndex >= 0) {
                if (scrollToDivider && !itemizeScrollChanges) {
                    host.notifyAllMessagesChanged();
                } else {
                    host.notifyMessageRemoved(oldIndex);
                    host.invalidateVisiblePart();
                }
            }
            readyToMarkAsRead = true;
            return;
        }
        index = findDividerInsertIndex(messages, index);
        MessageObject divider = existing != null ? existing : TimelinePosts.createUnreadDivider(currentAccount, host.nextStableId());
        messages.add(index, divider);
        unreadDivider = divider;

        if (scrollToDivider) {
            readyToMarkAsRead = false;
            if (itemizeScrollChanges) {
                if (oldIndex < 0) {
                    host.notifyMessageInserted(index);
                } else if (oldIndex != index) {
                    host.notifyMessageRemoved(oldIndex);
                    host.notifyMessageInserted(index);
                }
            } else {
                host.notifyAllMessagesChanged();
            }
            pendingDividerScroll = true;
            requestPendingInitialPosition();
            host.invalidateVisiblePart();
            return;
        }
        readyToMarkAsRead = true;
        if (oldIndex < 0) {
            host.notifyMessageInserted(index);
            host.invalidateVisiblePart();
        } else if (oldIndex != index) {
            host.notifyMessageRemoved(oldIndex);
            host.notifyMessageInserted(index);
            host.invalidateVisiblePart();
        }
    }

    public boolean scrollToUnreadDividerIfAbove() {
        if (!host.isListReady()) {
            return false;
        }
        ArrayList<MessageObject> messages = host.getMessages();
        if (unreadDivider == null || !messages.contains(unreadDivider)) {
            applyUnreadDivider(false);
            requestPendingInitialPosition();
            messages = host.getMessages();
        }
        int dividerIndex = messages.indexOf(unreadDivider);
        if (dividerIndex < 0) {
            return false;
        }
        int newestVisibleIndex = host.getNewestVisibleMessageIndex();
        if (newestVisibleIndex == Integer.MIN_VALUE || dividerIndex >= newestVisibleIndex) {
            return false;
        }
        host.scrollToMessageAnimated(dividerIndex, AndroidUtilities.dp(48));
        host.invalidateVisiblePart();
        return true;
    }

    private static int findDividerInsertIndex(ArrayList<MessageObject> messages, int index) {
        MessageObject messageObject = messages.get(index);
        long groupId = messageObject.getGroupId();
        if (groupId == 0) {
            return index + 1;
        }
        long dialogId = messageObject.getDialogId();
        int insertIndex = index + 1;
        while (insertIndex < messages.size()) {
            MessageObject groupedMessage = messages.get(insertIndex);
            if (groupedMessage == null || groupedMessage.getGroupId() != groupId || groupedMessage.getDialogId() != dialogId) {
                break;
            }
            insertIndex++;
        }
        return insertIndex;
    }

    public void onVisiblePartInvalidated() {
        if (!viewportActive || host.getFragment().isPaused()) {
            return;
        }
        if (pendingInitialScrollRestore != null) {
            host.restoreScrollAnchor(pendingInitialScrollRestore);
            pendingInitialScrollRestore = null;
        }
        maybeScrollToDivider();
        updatePagedownCounter();
    }

    private void maybeScrollToDivider() {
        if (!pendingDividerScroll) {
            return;
        }
        if (!host.isListReady() || unreadDivider == null) {
            pendingDividerScroll = false;
            readyToMarkAsRead = true;
            return;
        }
        int lastVisible = host.getLastVisibleMessageIndex();
        if (lastVisible == Integer.MIN_VALUE) {
            return;
        }
        int targetIndex = host.getMessages().indexOf(unreadDivider);
        if (targetIndex >= 0 && targetIndex > lastVisible) {
            host.scrollToMessage(targetIndex, AndroidUtilities.dp(48));
        }
        pendingDividerScroll = false;
        readyToMarkAsRead = true;
    }

    private void updatePagedownCounter() {
        if (!host.isListReady()) {
            return;
        }
        if (host.isScrollAnimationRunning()) {
            return;
        }
        int newestVisibleIndex = host.getNewestVisibleMessageIndex();
        final ArrayList<MessageObject> rows = host.getMessages();
        final TimelineController controller = TimelineController.getInstance(currentAccount);
        final long revision = controller.getUnreadRevision();
        if (unreadPrefixRows != rows.size() || revision != unreadPrefixRevision) {
            unreadPrefixEnd = unreadPrefixCount = 0;
            unreadPrefixRows = rows.size();
            unreadPrefixRevision = revision;
        }
        final int end = Math.max(0, Math.min(newestVisibleIndex, rows.size()));
        if (end > unreadPrefixEnd) {
            unreadPrefixCount += controller.countUnreadInRange(rows, unreadPrefixEnd, end);
        } else if (end < unreadPrefixEnd) {
            unreadPrefixCount -= controller.countUnreadInRange(rows, end, unreadPrefixEnd);
        }
        unreadPrefixEnd = end;
        final int count = unreadPrefixCount;
        if (count != lastPagedownCount) {
            lastPagedownCount = count;
            host.setPagedownCount(count);
        }
        if (count > 0) {
            pagedownShownByScroll = false;
            host.setPagedownButtonVisible(true);
        } else if (!host.canScrollToNewer()) {
            pagedownShownByScroll = false;
            host.setPagedownButtonVisible(false);
        }
    }

    public void onScrolled(int dy) {
        if (!viewportActive || !host.isListReady() || host.isScrollAnimationRunning()) {
            return;
        }
        if (!host.canScrollToNewer()) {
            totalScrollDy = 0;
            pagedownShownByScroll = false;
            host.setPagedownButtonVisible(false);
            if (dy > 0 && !settleAtNewestScheduled) {
                settleAtNewestScheduled = true;
                AndroidUtilities.runOnUIThread(settleAtNewestRunnable);
            }
            return;
        }
        if (lastPagedownCount > 0) {
            return;
        }
        boolean visible = host.isPagedownButtonVisible();
        if (dy > 0) {
            if (!visible) {
                totalScrollDy += dy;
                if (totalScrollDy > PAGEDOWN_SCROLL_THRESHOLD) {
                    totalScrollDy = 0;
                    pagedownShownByScroll = true;
                    host.setPagedownButtonVisible(true);
                }
            }
        } else if (dy < 0) {
            if (pagedownShownByScroll && visible) {
                totalScrollDy += dy;
                if (totalScrollDy < -PAGEDOWN_SCROLL_THRESHOLD) {
                    totalScrollDy = 0;
                    host.setPagedownButtonVisible(false);
                }
            }
        }
    }

    public void onMessagesDeleted() {
        unreadPrefixRows = -1;
        if (unreadDivider == null) {
            return;
        }
        ArrayList<MessageObject> messages = host.getMessages();
        int dividerIndex = messages.indexOf(unreadDivider);
        boolean hasNewerMessage = false;
        for (int i = 0; i < dividerIndex; i++) {
            MessageObject m = messages.get(i);
            if (TimelinePosts.isPostRow(m)) {
                hasNewerMessage = true;
                break;
            }
        }
        if (!hasNewerMessage) {
            unreadDivider = null;
            if (dividerIndex >= 0 && host.isListReady()) {
                messages.remove(dividerIndex);
                host.notifyMessageRemoved(dividerIndex);
            }
        }
    }

    private record PendingReply(MessageObject owner, long peer, int id, TimelineController.PostVersion version) {}

    public void loadReplyMessages(ArrayList<MessageObject> feedMessages, int chatMode, int classGuid) {
        if (feedMessages == null || feedMessages.isEmpty()) {
            return;
        }
        LongSparseArray<ArrayList<MessageObject>> byDialog = new LongSparseArray<>();
        java.util.IdentityHashMap<MessageObject, PendingReply> originals = new java.util.IdentityHashMap<>();
        TimelineController controller = TimelineController.getInstance(currentAccount);
        for (MessageObject row : feedMessages) {
            if (row == null || row.messageOwner == null || row.messageOwner.reply_to == null
                    || row.replyMessageObject != null || !TimelinePosts.isCurrentPost(currentAccount, row)) continue;
            TLRPC.MessageReplyHeader header = row.messageOwner.reply_to;
            long target = header.reply_to_peer_id == null ? row.getDialogId() :
                    org.telegram.messenger.DialogObject.getPeerDialogId(header.reply_to_peer_id);
            int targetId = header.reply_to_msg_id;
            if (!controller.canUsePost(target, targetId)) continue;
            TLRPC.Message owner = TimelinePosts.copyMessage(row.messageOwner);
            owner.id = row.getRealId();
            owner.realId = 0;
            owner.replyMessage = null;
            MessageObject copy = new MessageObject(currentAccount, owner, false, false);
            ArrayList<MessageObject> batch = byDialog.get(row.getDialogId());
            if (batch == null) byDialog.put(row.getDialogId(), batch = new ArrayList<>());
            batch.add(copy);
            originals.put(copy, new PendingReply(row, target, targetId, controller.postVersion(target, targetId, false)));
        }
        for (int i = 0; i < byDialog.size(); i++) {
            ArrayList<MessageObject> batch = byDialog.valueAt(i);
            MediaDataController.getInstance(currentAccount).loadReplyMessagesForMessages(batch, byDialog.keyAt(i), chatMode, 0, () -> {
                if (destroyed) return;
                java.util.HashSet<TimelineController.PostKey> changed = new java.util.HashSet<>();
                for (MessageObject copy : batch) {
                    PendingReply pending = originals.get(copy);
                    MessageObject row = pending.owner();
                    MessageObject reply = copy.replyMessageObject;
                    if (reply == null || !TimelinePosts.isCurrentPost(currentAccount, row)
                            || !controller.isPostVersionCurrent(pending.peer(), pending.id(), pending.version(), false)) continue;
                    TLRPC.MessageReplyHeader header = row.messageOwner.reply_to;
                    if (header == null || header.reply_to_msg_id != pending.id()) continue;
                    long target = header.reply_to_peer_id == null ? row.getDialogId() :
                            org.telegram.messenger.DialogObject.getPeerDialogId(header.reply_to_peer_id);
                    if (target == pending.peer() && reply.getRealId() == pending.id() && TimelinePosts.admits(currentAccount, target, reply)) {
                        row.replyMessageObject = reply;
                        row.applyTimestampsHighlightForReplyMsg();
                        changed.add(new TimelineController.PostKey(row.getDialogId(), row.getRealId()));
                    }
                }
                controller.notifyRepliesResolved(changed);
            }, classGuid, null);
        }
    }

    public void reconcileWithStore() {
        reconcileWithStore(false);
    }

    private static boolean postOrderMatches(ArrayList<MessageObject> local, ArrayList<MessageObject> target) {
        int index = 0;
        for (MessageObject row : local) {
            if (!TimelinePosts.isPostRow(row)) continue;
            if (index >= target.size() || row != target.get(index++)) return false;
        }
        return index == target.size();
    }

    public void reconcilePageOrder() {
        if (!host.isListReady()) return;
        ArrayList<MessageObject> displayed = host.getMessages();
        if (displayed.isEmpty()) return;
        TimelineController controller = TimelineController.getInstance(currentAccount);
        TimelineStore store = controller.getDisplayedStore(host.getFragment().getClassGuid());
        if (store.getCount() > 0 && !store.matchesVisiblePostOrder(displayed)) reconcileWithStore();
    }

    public ScrollAnchor captureViewport() {
        return host.captureScrollAnchor();
    }

    public void restoreViewport(ScrollAnchor anchor) {
        host.restoreScrollAnchor(anchor);
    }

    public void reconcileWithStore(boolean replaceWindow) {
        unreadPrefixRows = -1;
        if (!host.isListReady()) {
            return;
        }
        TimelineController controller = TimelineController.getInstance(currentAccount);
        int guid = host.getFragment().getClassGuid();
        TimelineStore store = controller.getDisplayedStore(guid);
        boolean isolated = controller.hasSearchWindow(guid);
        ArrayList<MessageObject> messages = host.getMessages();
        if (store.getCount() > 0 && store.matchesVisiblePostOrder(messages)) return;
        int localPostCount = 0;
        for (int i = 0; i < messages.size(); i++) {
            if (TimelinePosts.isPostRow(messages.get(i))) {
                localPostCount++;
            }
        }
        ArrayList<MessageObject> target = store.getVisibleMessages();
        if (!replaceWindow && !isolated && localPostCount == 0) {
            if (!target.isEmpty() && host.isFirstLoadComplete()) {
                host.reloadFeed();
            } else if (!store.isEmpty() && !store.isEndReached()) {
                host.requestOlderFeedPage();
            }
            return;
        }
        if (!replaceWindow && !isolated && store.isEmpty()) {
            host.reloadFeed();
            return;
        }
        HashSet<MessageObject> targetSet = new HashSet<>(target);

        ArrayList<Integer> purgedIds = null;
        ArrayList<MessageObject> detachedRows = null;
        for (int i = 0; i < messages.size(); i++) {
            MessageObject row = messages.get(i);
            if (!TimelinePosts.isPostRow(row) || targetSet.contains(row)) {
                continue;
            }
            if (replaceWindow || store.getMessage(row.getDialogId(), row.getId()) == row) {
                if (detachedRows == null) {
                    detachedRows = new ArrayList<>();
                }
                detachedRows.add(row);
            } else {
                if (purgedIds == null) {
                    purgedIds = new ArrayList<>();
                }
                purgedIds.add(row.getId());
            }
        }
        int removals = (purgedIds == null ? 0 : purgedIds.size()) + (detachedRows == null ? 0 : detachedRows.size());
        if (removals == 0 && localPostCount == target.size() && postOrderMatches(messages, target)) {
            return;
        }

        ScrollAnchor anchor = host.captureScrollAnchor();
        boolean preservePendingInitialPosition = hasPendingInitialPosition();
        if (purgedIds != null) {
            host.deleteRows(purgedIds);
        }
        if (detachedRows != null) {
            for (int a = 0; a < detachedRows.size(); a++) {
                int index = messages.indexOf(detachedRows.get(a));
                if (index >= 0) {
                    messages.remove(index);
                    host.dematerializeRow(detachedRows.get(a));
                    host.notifyMessageRemoved(index);
                }
            }
        }

        HashSet<MessageObject> localSet = new HashSet<>();
        for (int i = 0; i < messages.size(); i++) {
            if (TimelinePosts.isPostRow(messages.get(i))) {
                localSet.add(messages.get(i));
            }
        }
        boolean inserted = false;
        int localIndex = 0;
        for (int t = 0; t < target.size(); t++) {
            MessageObject row = target.get(t);
            if (localSet.contains(row)) {
                while (localIndex < messages.size() && messages.get(localIndex) != row) {
                    localIndex++;
                }
                if (localIndex < messages.size()) {
                    localIndex++;
                }
                continue;
            }
            host.materializeRow(row);
            int insertIndex = getInsertIndex(messages, row, target, t, localIndex);
            messages.add(insertIndex, row);
            host.notifyMessageInserted(insertIndex);
            localIndex = insertIndex + 1;
            inserted = true;
        }

        boolean orderChanged = !postOrderMatches(messages, target);
        if (orderChanged) {
            int index = 0;
            for (int i = 0; i < messages.size() && index < target.size(); i++) {
                if (TimelinePosts.isPostRow(messages.get(i))) messages.set(i, target.get(index++));
            }
            host.notifyAllMessagesChanged();
        }
        boolean changed = removals > 0 || inserted || orderChanged;
        changed |= normalizeDateHeaders(messages);
        if (!changed) {
            return;
        }
        host.onFeedListChanged();
        if (!isolated) {
            applyUnreadDivider(false);
            requestPendingInitialPosition();
            onFeedExclusionsChanged();
        }
        if (!replaceWindow && (!preservePendingInitialPosition || !hasPendingInitialPosition())) {
            host.restoreScrollAnchor(anchor);
        }
        host.invalidateVisiblePart();
        if (!isolated && store.getVisibleCount() == 0) {
            if (store.isEndReached()) {
                host.showEmptyFeedState();
            } else {
                host.showEmptyFeedProgress();
                host.requestOlderFeedPage();
            }
        }
    }

    private static int getInsertIndex(ArrayList<MessageObject> messages, MessageObject row, ArrayList<MessageObject> target, int targetIndex, int localIndex) {
        int index = Math.min(localIndex, messages.size());
        if (targetIndex > 0 && index < messages.size()) {
            MessageObject previousTarget = target.get(targetIndex - 1);
            MessageObject item = messages.get(index);
            if (previousTarget != null && item != null && item.isDateObject
                    && previousTarget.dateKeyInt != row.dateKeyInt
                    && item.dateKeyInt == previousTarget.dateKeyInt) {
                index++;
            }
        }
        return index;
    }

    private boolean normalizeDateHeaders(ArrayList<MessageObject> messages) {
        boolean changed = false;
        boolean seenPostsSinceHeader = false;
        MessageObject lastPost = null;
        int i = 0;
        while (i < messages.size()) {
            MessageObject item = messages.get(i);
            if (item == null || item.type == MessageObject.TYPE_LOADING || item.isSponsored()) {
                i++;
                continue;
            }
            if (item.isDateObject) {
                MessageObject next = i + 1 < messages.size() ? messages.get(i + 1) : null;
                if (lastPost != null && next != null && TimelinePosts.isPostRow(next)
                        && lastPost.hasValidGroupId() && next.hasValidGroupId()
                        && lastPost.getGroupId() == next.getGroupId() && lastPost.getDialogId() == next.getDialogId()) {
                    messages.remove(i);
                    host.notifyMessageRemoved(i);
                    changed = true;
                    continue;
                }
                if (!seenPostsSinceHeader) {
                    messages.remove(i);
                    host.notifyMessageRemoved(i);
                    changed = true;
                    continue;
                }
                if (lastPost.dateKeyInt != item.dateKeyInt) {
                    messages.add(i, createDateHeader(lastPost));
                    host.notifyMessageInserted(i);
                    changed = true;
                    seenPostsSinceHeader = false;
                    lastPost = null;
                    i++;
                    continue;
                }
                seenPostsSinceHeader = false;
                lastPost = null;
                i++;
                continue;
            }
            if (lastPost != null && lastPost.dateKeyInt != item.dateKeyInt
                    && !(lastPost.hasValidGroupId() && item.hasValidGroupId()
                            && lastPost.getGroupId() == item.getGroupId() && lastPost.getDialogId() == item.getDialogId())) {
                messages.add(i, createDateHeader(lastPost));
                host.notifyMessageInserted(i);
                changed = true;
                seenPostsSinceHeader = false;
                lastPost = null;
                i++;
                continue;
            }
            seenPostsSinceHeader = true;
            lastPost = item;
            i++;
        }
        if (seenPostsSinceHeader) {
            messages.add(createDateHeader(lastPost));
            host.notifyMessageInserted(messages.size() - 1);
            changed = true;
        }
        return changed;
    }

    private MessageObject createDateHeader(MessageObject baseMsg) {
        return TimelinePosts.createDateHeader(currentAccount, baseMsg, host.stableIdForDateHeader(baseMsg.dateKeyInt));
    }

    public ArrayList<Integer> collectLocalRowIds(long dialogId, ArrayList<Integer> realIds, int maxId) {
        ArrayList<Integer> ids = new ArrayList<>();
        HashSet<Integer> realIdSet = realIds != null ? new HashSet<>(realIds) : null;
        ArrayList<MessageObject> messages = host.getMessages();
        for (int i = 0; i < messages.size(); i++) {
            MessageObject row = messages.get(i);
            if (!TimelinePosts.isPostRow(row) || row.getDialogId() != dialogId) {
                continue;
            }
            int realId = row.getRealId();
            boolean match = realIdSet != null ? realIdSet.contains(realId) : realId > 0 && realId <= maxId;
            if (match) {
                ids.add(row.getId());
            }
        }
        return ids;
    }

    public void onFeedExclusionsChanged() {
        unreadPrefixRows = -1;
        lastPagedownCount = -1;
        updatePagedownCounter();
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE);
    }
}
