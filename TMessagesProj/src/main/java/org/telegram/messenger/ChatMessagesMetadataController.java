/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import app.nimarkogram.messenger.feed.NativeFeedSources;
import app.nimarkogram.messenger.feed.TimelineController;
import app.nimarkogram.messenger.feed.TimelinePosts;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.tgnet.tl.TL_update;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Stories.StoriesStorage;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

public class ChatMessagesMetadataController {

    private static final int MAX_REACTIONS_REQUESTS = 5;
    private static final int MAX_MEDIA_REQUESTS = 10;

    final ChatActivity chatActivity;
    private final ArrayList<MessageObject> storiesToCheck = new ArrayList<>(10);

    private ChatActivity.ChatActivityAdapter lastCheckedAdapter;
    private int lastCheckedFrom = -1;
    private int lastCheckedTo = -1;
    private int lastCheckedMessagesCount = -1;
    private int lastCheckedFirstId;
    private int lastCheckedLastId;
    private long lastCheckedFirstDialogId;
    private long lastCheckedLastDialogId;
    private long lastCheckedTime;

    private final ArrayDeque<PendingRequest> reactionsRequests = new ArrayDeque<>();
    private final ArrayDeque<PendingRequest> mediaRequests = new ArrayDeque<>();
    private volatile boolean destroyed;

    public ChatMessagesMetadataController(ChatActivity chatActivity) {
        this.chatActivity = chatActivity;
    }

    public static TLRPC.MessageReplies mergeReplyCounters(TLRPC.MessageReplies stored, TLRPC.MessageReplies update, boolean increment) {
        if (update == null) return stored;
        if (!increment && stored != null && update.replies_pts <= stored.replies_pts
                && update.read_max_id <= stored.read_max_id && update.max_id <= stored.max_id) return stored;
        TLRPC.MessageReplies next = copyReplyCounters(increment ? stored : update);
        if (next == null) next = new TLRPC.TL_messageReplies();
        if (increment) {
            next.replies += update.replies;
            if (update.recent_repliers != null) {
                next.recent_repliers.removeAll(update.recent_repliers);
                next.recent_repliers.addAll(0, update.recent_repliers);
                while (next.recent_repliers.size() > 3) next.recent_repliers.remove(0);
            }
        } else if (stored != null) {
            next.read_max_id = Math.max(stored.read_max_id, next.read_max_id);
        }
        return next;
    }

    public static TLRPC.MessageReplies copyReplyCounters(TLRPC.MessageReplies source) {
        if (source == null) return null;
        TLRPC.MessageReplies copy = new TLRPC.TL_messageReplies();
        copy.flags = source.flags;
        copy.comments = source.comments;
        copy.replies = source.replies;
        copy.replies_pts = source.replies_pts;
        copy.channel_id = source.channel_id;
        copy.max_id = source.max_id;
        copy.read_max_id = source.read_max_id;
        if (source.recent_repliers != null) copy.recent_repliers.addAll(source.recent_repliers);
        return copy;
    }

    public void checkMessages(ChatActivity.ChatActivityAdapter chatAdapter, int maxAdapterPosition, int minAdapterPosition, long currentTime) {
        if (destroyed || chatActivity.isInScheduleMode() || maxAdapterPosition < 0 || minAdapterPosition < 0) {
            return;
        }
        ArrayList<MessageObject> messages = chatAdapter.getMessages();
        int from = Math.max(0, minAdapterPosition - chatAdapter.messagesStartRow - 10);
        int to = Math.min(messages.size(), maxAdapterPosition - chatAdapter.messagesStartRow + 10);
        if (from >= to) {
            lastCheckedAdapter = null;
            return;
        }
        MessageObject firstMessage = messages.get(from);
        MessageObject lastMessage = messages.get(to - 1);
        int firstId = firstMessage.getRealId();
        int lastId = lastMessage.getRealId();
        long firstDialogId = firstMessage.getDialogId();
        long lastDialogId = lastMessage.getDialogId();
        boolean sameWindow = lastCheckedAdapter == chatAdapter
                && lastCheckedFrom == from
                && lastCheckedTo == to
                && lastCheckedMessagesCount == messages.size()
                && lastCheckedFirstId == firstId
                && lastCheckedLastId == lastId
                && lastCheckedFirstDialogId == firstDialogId
                && lastCheckedLastDialogId == lastDialogId;
        if (sameWindow && currentTime >= lastCheckedTime && currentTime - lastCheckedTime < 1000L) {
            return;
        }
        lastCheckedAdapter = chatAdapter;
        lastCheckedFrom = from;
        lastCheckedTo = to;
        lastCheckedMessagesCount = messages.size();
        lastCheckedFirstId = firstId;
        lastCheckedLastId = lastId;
        lastCheckedFirstDialogId = firstDialogId;
        lastCheckedLastDialogId = lastDialogId;
        lastCheckedTime = currentTime;

        Map<Long, LinkedHashSet<Integer>> reactionsToCheck = new LinkedHashMap<>();
        Map<Long, LinkedHashSet<Integer>> extendedMediaToCheck = new LinkedHashMap<>();
        boolean feed = chatActivity.isFeedSearch();
        storiesToCheck.clear();
        MessageObject threadMessage = chatActivity.getThreadMessage();
        for (int i = from; i < to; i++) {
            MessageObject messageObject = messages.get(i);
            if (feed && !TimelinePosts.isCurrentPost(chatActivity.getCurrentAccount(), messageObject)) continue;
            int messageId = messageObject.getRealId();
            long dialogId = messageObject.getDialogId();
            if (threadMessage != messageObject && messageObject.getId() > 0 && messageId > 0 && dialogId != 0 && !DialogObject.isEncryptedDialog(dialogId)) {
                if ((messageObject.messageOwner.action == null || messageObject.canSetReaction()) && currentTime - messageObject.reactionsLastCheckTime > 15000L) {
                    messageObject.reactionsLastCheckTime = currentTime;
                    reactionsToCheck.computeIfAbsent(dialogId, key -> new LinkedHashSet<>()).add(messageId);
                }
                if (!feed && (messageObject.hasExtendedMediaPreview() || messageObject.hasPaidMediaPreview()) && currentTime - messageObject.extendedMediaLastCheckTime > 30000L) {
                    messageObject.extendedMediaLastCheckTime = currentTime;
                    extendedMediaToCheck.computeIfAbsent(dialogId, key -> new LinkedHashSet<>()).add(messageId);
                }
            }
            if (!feed && (messageObject.type == MessageObject.TYPE_STORY || messageObject.type == MessageObject.TYPE_STORY_MENTION || messageObject.messageOwner.replyStory != null)) {
                TL_stories.StoryItem storyItem = messageObject.type == MessageObject.TYPE_STORY || messageObject.type == MessageObject.TYPE_STORY_MENTION ? messageObject.messageOwner.media.storyItem : messageObject.messageOwner.replyStory;
                if (storyItem == null || storyItem instanceof TL_stories.TL_storyItemDeleted) {
                    continue;
                }
                if (currentTime - storyItem.lastUpdateTime > 1000 * 5 * 60) {
                    storyItem.lastUpdateTime = currentTime;
                    storiesToCheck.add(messageObject);
                }
            }
        }
        for (Map.Entry<Long, LinkedHashSet<Integer>> group : reactionsToCheck.entrySet()) {
            loadReactionsForMessages(group.getKey(), group.getValue());
        }
        for (Map.Entry<Long, LinkedHashSet<Integer>> group : extendedMediaToCheck.entrySet()) {
            loadExtendedMediaForMessages(group.getKey(), group.getValue());
        }
        loadStoriesForMessages(storiesToCheck);
    }

    private void loadStoriesForMessages(ArrayList<MessageObject> visibleObjects) {
        for (int i = 0; i < visibleObjects.size(); i++) {
            TL_stories.TL_stories_getStoriesByID req = new TL_stories.TL_stories_getStoriesByID();
            MessageObject messageObject = visibleObjects.get(i);
            TL_stories.StoryItem storyItem = new TL_stories.TL_storyItem();
            if (messageObject.type == MessageObject.TYPE_STORY || messageObject.type == MessageObject.TYPE_STORY_MENTION) {
                storyItem = messageObject.messageOwner.media.storyItem;
                storyItem.dialogId = messageObject.messageOwner.media.user_id;
            } else if (messageObject.messageOwner.reply_to != null) {
                storyItem = messageObject.messageOwner.replyStory;
                storyItem.dialogId = DialogObject.getPeerDialogId(messageObject.messageOwner.reply_to.peer);
            } else {
                continue;
            }
            long storyDialogId = storyItem.dialogId;
            req.peer = chatActivity.getMessagesController().getInputPeer(storyDialogId);
            req.id.add(storyItem.id);
            int storyId = storyItem.id;
            sendRequest(req, mediaRequests, MAX_MEDIA_REQUESTS, false, (response, error) -> {
                TL_stories.StoryItem newStoryItem = null;
                if (response != null) {
                    TL_stories.TL_stories_stories stories = (TL_stories.TL_stories_stories) response;
                    if (stories.stories.size() > 0) {
                        newStoryItem = stories.stories.get(0);
                    }
                    if (newStoryItem == null) {
                        newStoryItem = new TL_stories.TL_storyItemDeleted();
                    }
                    newStoryItem.lastUpdateTime = System.currentTimeMillis();
                    newStoryItem.id = storyId;
                    TL_stories.StoryItem finalNewStoryItem = newStoryItem;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (destroyed) {
                            return;
                        }
                        boolean wasExpired = messageObject.isExpiredStory();
                        StoriesStorage.applyStory(chatActivity.getCurrentAccount(), storyDialogId, messageObject, finalNewStoryItem);
                        ArrayList<MessageObject> messageObjects = new ArrayList<>();
                        messageObject.forceUpdate = true;
                        messageObjects.add(messageObject);
                        chatActivity.getMessagesStorage().getStorageQueue().postRunnable(() -> {
                            chatActivity.getMessagesController().getStoriesController().getStoriesStorage().updateMessagesWithStories(messageObjects);
                        });
                        if (!wasExpired && messageObject.isExpiredStory() && messageObject.type == MessageObject.TYPE_STORY_MENTION) {
                            chatActivity.updateMessages(messageObjects, true);
                        } else {
                            chatActivity.updateMessages(messageObjects, false);
                        }
                    });
                }
            });
        }
    }

    public void loadReactionsForMessages(long dialogId, ArrayList<MessageObject> visibleObjects) {
        requestVisible(dialogId, visibleObjects, false);
    }

    public void loadExtendedMediaForMessages(long dialogId, ArrayList<MessageObject> visibleObjects) {
        requestVisible(dialogId, visibleObjects, true);
    }

    private void requestVisible(long fallbackDialogId, ArrayList<MessageObject> rows, boolean extended) {
        if (destroyed || rows == null || rows.isEmpty()) return;
        Map<Long, LinkedHashSet<Integer>> batches = new LinkedHashMap<>();
        for (MessageObject row : rows) {
            if (row == null || row.messageOwner == null || row.getRealId() <= 0) continue;
            long peer = row.getDialogId();
            if (peer == 0) peer = fallbackDialogId;
            if (peer != 0 && !DialogObject.isEncryptedDialog(peer)) {
                batches.computeIfAbsent(peer, ignored -> new LinkedHashSet<>()).add(row.getRealId());
            }
        }
        for (Map.Entry<Long, LinkedHashSet<Integer>> batch : batches.entrySet()) {
            if (extended) loadExtendedMediaForMessages(batch.getKey(), batch.getValue());
            else loadReactionsForMessages(batch.getKey(), batch.getValue());
        }
    }

    private void loadReactionsForMessages(long dialogId, LinkedHashSet<Integer> messageIds) {
        TLRPC.TL_messages_getMessagesReactions req = new TLRPC.TL_messages_getMessagesReactions();
        req.peer = chatActivity.getMessagesController().getInputPeer(dialogId);
        if (chatActivity.isFeedSearch()) {
            loadScopedReactions(dialogId, messageIds, req);
            return;
        }
        req.id.addAll(messageIds);
        sendRequest(req, reactionsRequests, MAX_REACTIONS_REQUESTS, true, (response, error) -> {
            if (error == null && response instanceof TLRPC.Updates) {
                TLRPC.Updates updates = (TLRPC.Updates) response;
                for (int i = 0; i < updates.updates.size(); i++) {
                    if (updates.updates.get(i) instanceof TL_update.TL_updateMessageReactions) {
                        ((TL_update.TL_updateMessageReactions) updates.updates.get(i)).updateUnreadState = false;
                    }
                }
                chatActivity.getMessagesController().processUpdates(updates, false);
            }
        });
    }

    private void loadScopedReactions(long dialog, LinkedHashSet<Integer> ids, TLRPC.TL_messages_getMessagesReactions request) {
        int account = chatActivity.getCurrentAccount();
        if (!(request.peer instanceof TLRPC.TL_inputPeerChannel) || request.peer.channel_id != -dialog
                || request.peer.access_hash == 0) return;
        int guid = chatActivity.getClassGuid();
        TimelineController controller = TimelineController.getInstance(account);
        var displayed = controller.getDisplayedStore(guid);
        NativeFeedSources.AccessStamp access = NativeFeedSources.accessStamp(account, dialog);
        Map<Integer, TimelineController.PostVersion> versions = new LinkedHashMap<>();
        for (int id : ids) {
            MessageObject row = displayed.getMessage(dialog, id);
            if (!TimelinePosts.isCurrentPost(account, row) || !controller.canUsePost(dialog, id)) continue;
            request.id.add(id);
            versions.put(id, controller.postVersion(dialog, id, true));
        }
        if (request.id.isEmpty()) return;
        sendRequest(request, reactionsRequests, MAX_REACTIONS_REQUESTS, true, (response, error) -> {
            if (error != null) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (!destroyed && chatActivity.getCurrentAccount() == account && TimelineController.peekInstance(account) == controller) {
                        controller.onScopedChannelFailure(dialog, error, access);
                    }
                });
                return;
            }
            if (destroyed || chatActivity.getCurrentAccount() != account || TimelineController.peekInstance(account) != controller
                    || controller.getDisplayedStore(guid) != displayed) return;
            if (!(response instanceof TLRPC.Updates updates)) return;
            updates.updates.removeIf(item -> {
                if (!(item instanceof TL_update.TL_updateMessageReactions update) || DialogObject.getPeerDialogId(update.peer) != dialog
                        || !versions.containsKey(update.msg_id)
                        || !controller.isPostVersionCurrent(dialog, update.msg_id, versions.get(update.msg_id), true)) return true;
                update.updateUnreadState = false;
                return false;
            });
            if (!updates.updates.isEmpty()) chatActivity.getMessagesController().processUpdates(updates, false);
        });
    }

    public void cancelFeedReactionRefresh() {
        if (chatActivity.isFeedSearch()) {
            cancelRequests(reactionsRequests);
            lastCheckedAdapter = null;
        }
    }

    private void loadExtendedMediaForMessages(long dialogId, LinkedHashSet<Integer> messageIds) {
        TLRPC.TL_messages_getExtendedMedia req = new TLRPC.TL_messages_getExtendedMedia();
        req.peer = chatActivity.getMessagesController().getInputPeer(dialogId);
        req.id.addAll(messageIds);
        sendRequest(req, mediaRequests, MAX_MEDIA_REQUESTS, false, (response, error) -> {
            if (error == null && response instanceof TLRPC.Updates) {
                chatActivity.getMessagesController().processUpdates((TLRPC.Updates) response, false);
            }
        });
    }

    public void onFragmentDestroy() {
        destroyed = true;
        cancelRequests(reactionsRequests);
        cancelRequests(mediaRequests);
        storiesToCheck.clear();
        lastCheckedAdapter = null;
    }

    private void sendRequest(TLObject request, ArrayDeque<PendingRequest> requests, int limit, boolean notifyServer, RequestDelegate callback) {
        PendingRequest pending = new PendingRequest(requests, callback);
        PendingRequest oldest;
        synchronized (requests) {
            oldest = requests.size() == limit ? requests.removeFirst() : null;
            requests.addLast(pending);
        }
        ConnectionsManager connectionsManager = chatActivity.getConnectionsManager();
        if (oldest != null) {
            connectionsManager.cancelRequest(oldest.id, notifyServer);
        }
        try {
            pending.id = connectionsManager.sendRequest(request, pending);
        } catch (RuntimeException e) {
            pending.onCancelled();
            throw e;
        }
    }

    private void cancelRequests(ArrayDeque<PendingRequest> requests) {
        ArrayList<PendingRequest> pending;
        synchronized (requests) {
            pending = new ArrayList<>(requests);
            requests.clear();
        }
        for (PendingRequest request : pending) {
            chatActivity.getConnectionsManager().cancelRequest(request.id, false);
        }
    }

    private final class PendingRequest implements ConnectionsManager.RequestDelegateWithCancellation {
        private final ArrayDeque<PendingRequest> requests;
        private final RequestDelegate callback;
        private int id;

        private PendingRequest(ArrayDeque<PendingRequest> requests, RequestDelegate callback) {
            this.requests = requests;
            this.callback = callback;
        }

        @Override
        public void run(TLObject response, TLRPC.TL_error error) {
            synchronized (requests) {
                if (!requests.remove(this) || destroyed) {
                    return;
                }
            }
            callback.run(response, error);
        }

        @Override
        public void onCancelled() {
            synchronized (requests) {
                requests.remove(this);
            }
        }
    }
}
