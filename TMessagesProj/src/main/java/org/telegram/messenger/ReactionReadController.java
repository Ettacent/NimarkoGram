/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import org.telegram.tgnet.TLMethod;
import org.telegram.tlgen.*;
import android.os.SystemClock;
import android.util.SparseArray;
import android.util.SparseBooleanArray;

import androidx.core.util.Consumer;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ReactionReadController {
    private static final int PAGE_SIZE = 20;
    private static final int MAX_IDLE_SCOPES = 48;
    private static final int MAX_RECEIPTS = 128;
    private static final int MAX_BATCH = 100;
    private final MessagesController messages;
    private boolean closed;
    private final ConcurrentHashMap<MessagesStorage.TopicKey, AtomicBoolean> queries = new ConcurrentHashMap<>();
    private final LinkedHashMap<MessagesStorage.TopicKey, Scope> scopes = new LinkedHashMap<>(16, .75f, true);

    ReactionReadController(MessagesController messages) {
        this.messages = messages;
    }

    private record Version(long peer, int date, String emoji, long document, boolean paid) {}
    private record ReactionEffect(long dialogId, int messageId, Version version) {}
    private final LinkedHashMap<ReactionEffect, Boolean> recentEffects = new LinkedHashMap<>(16, .75f, true);

    private static Version version(TLGen_MessagePeerReaction r) {
        String emoji = r.reaction instanceof TLRPC.TL_reactionEmoji e ? e.emoticon : null;
        long document = r.reaction instanceof TLRPC.TL_reactionCustomEmoji e ? e.document_id : 0;
        return new Version(MessageObject.getPeerId(r.peer_id), r.date, emoji, document, r.reaction instanceof TLRPC.TL_reactionPaid);
    }

    private static Set<Version> versions(TLGen_MessageReactions reactions) {
        Set<Version> result = new HashSet<>();
        if (reactions != null) {
            for (TLGen_MessagePeerReaction r : reactions.recent_reactions) {
                if (r == null || !r.unread) continue;
                result.add(version(r));
            }
        }
        return result;
    }

    public TLGen_MessagePeerReaction takeUnreadEffect(MessageObject owner) {
        if (closed || owner == null || owner.currentAccount != messages.currentAccount || owner.messageOwner == null
                || owner.messageOwner.reactions == null || owner.messageOwner.reactions.recent_reactions == null) return null;
        final long dialogId = owner.getDialogId();
        final int messageId = owner.getId();
        TLGen_MessagePeerReaction next = null;
        for (TLGen_MessagePeerReaction r : owner.messageOwner.reactions.recent_reactions) {
            if (r == null || !r.unread || r.reaction == null) continue;
            Version value = version(r);
            if (!value.paid && value.document == 0 && (value.emoji == null || value.emoji.isEmpty())) continue;
            ReactionEffect key = new ReactionEffect(dialogId, messageId, value);
            boolean fresh = recentEffects.put(key, Boolean.TRUE) == null;
            if (fresh && next == null) next = r;
        }
        while (recentEffects.size() > MAX_RECEIPTS) {
            recentEffects.remove(recentEffects.keySet().iterator().next());
        }
        return next;
    }

    private final class Scope {
        final MessagesStorage.TopicKey key;
        final LinkedHashMap<Integer, Set<Version>> seen = new LinkedHashMap<>();
        final SparseArray<TLGen_MessageReactions> confirmed = new SparseArray<>();
        final SparseArray<TLGen_MessageReactions> metadata = new SparseArray<>();
        final ArrayList<Integer> pending = new ArrayList<>();
        final LinkedHashMap<Integer, Set<Version>> verifyBeforeRead = new LinkedHashMap<>();
        final HashMap<Integer, Set<Version>> failed = new HashMap<>();
        final HashSet<Long> relatedTopics = new HashSet<>();
        final Runnable send = () -> sendReads(this);
        final Runnable sync = () -> synchronizeCount(this);
        AtomicBoolean valid;
        int revision, inFlight;
        int lastCount = -1;
        long lastCheck;
        boolean requested, scheduled, loading, checkingDetails, complete, retry, clearing;
        Consumer<Integer> jump;

        Scope(MessagesStorage.TopicKey key) {
            this.key = key;
        }

        boolean busy() {
            return loading || requested || inFlight != 0 || !pending.isEmpty();
        }
    }

    private Scope scope(long dialogId, long topicId) {
        MessagesStorage.TopicKey key = MessagesStorage.TopicKey.of(dialogId, topicId);
        Scope scope = scopes.get(key);
        if (scope == null) {
            Iterator<Scope> it = scopes.values().iterator();
            while (scopes.size() >= MAX_IDLE_SCOPES && it.hasNext()) {
                if (!it.next().busy()) it.remove();
            }
            scopes.put(key, scope = new Scope(key));
        }
        return scope;
    }

    public int getUnreadCount(long dialogId, long topicId, int fallback) {
        if (topicId == 0) {
            TLGen_Dialog dialog = messages.getDialog(dialogId);
            if (dialog != null) return Math.max(0, dialog.unread_reactions_count);
        } else {
            TLRPC.TL_forumTopic topic = messages.getTopicsController().findTopic(-dialogId, topicId);
            if (topic != null) return Math.max(0, topic.unread_reactions_count);
        }
        Scope state = scopes.get(MessagesStorage.TopicKey.of(dialogId, topicId));
        return state != null && state.lastCount >= 0 ? state.lastCount : fallback;
    }

    public boolean isConfirmedUnread(long dialogId, long topicId, int mid) {
        Scope state = scopes.get(MessagesStorage.TopicKey.of(dialogId, topicId));
        return state != null && state.confirmed.indexOfKey(mid) >= 0;
    }

    public TLGen_MessageReactions getConfirmedReactions(long dialogId, long topicId, int mid) {
        Scope state = scopes.get(MessagesStorage.TopicKey.of(dialogId, topicId));
        if (state == null) return null;
        TLGen_MessageReactions payload = state.metadata.get(mid);
        return payload != null ? payload : state.confirmed.get(mid);
    }

    public static boolean needsRebind(MessageObject owner, TLGen_MessageReactions payload) {
        return needsRebind(owner.messageOwner, payload);
    }

    static boolean needsRebind(TLRPC.Message owner, TLGen_MessageReactions payload) {
        if (payload == null || owner.reactions == payload) return false;
        if (owner.reactions == null || owner.reactions.results.isEmpty()) return true;
        return MessageObject.hasUnreadReactions(payload) && !versions(payload).equals(versions(owner.reactions));
    }

    void invalidateQuery(long dialogId, long topicId) {
        if (queries.isEmpty()) return;
        AtomicBoolean valid = queries.get(MessagesStorage.TopicKey.of(dialogId, topicId));
        if (valid != null) valid.set(false);
        if (topicId != 0) {
            AtomicBoolean all = queries.get(MessagesStorage.TopicKey.of(dialogId, 0));
            if (all != null) all.set(false);
        }
    }

    public boolean needsRetry(long dialogId, long topicId) {
        Scope state = scopes.get(MessagesStorage.TopicKey.of(dialogId, topicId));
        return state != null && state.retry;
    }

    private void publish(Scope state, int count, boolean persist, ArrayList<Integer> ids) {
        long dialogId = state.key.dialogId, topicId = state.key.topicId;
        count = Math.max(0, count);
        state.lastCount = count;
        if (topicId == 0) {
            TLGen_Dialog dialog = messages.getDialog(dialogId);
            if (dialog != null) dialog.unread_reactions_count = count;
        } else {
            messages.getTopicsController().updateReactionsUnread(dialogId, topicId, count, false);
        }
        if (count == 0) state.confirmed.clear();
        if (persist) messages.getMessagesStorage().setReactionCounter(dialogId, topicId, count);
        messages.getNotificationCenter().postNotificationName(NotificationCenter.dialogsUnreadReactionsCounterChanged, dialogId, topicId, count, ids);
    }

    public int markRead(long dialogId, long topicId, MessageObject owner, int fallback) {
        int mid = owner.getId();
        int count = getUnreadCount(dialogId, topicId, fallback);
        if (owner.currentAccount != messages.currentAccount || owner.getDialogId() != dialogId || mid <= 0
                || DialogObject.isEncryptedDialog(dialogId) || owner.isEphemeral() || mid != owner.messageOwner.id
                || !owner.isOut() && owner.isContentUnread()) return -1;
        Scope state = scope(dialogId, topicId);
        Set<Version> version = versions(owner.messageOwner.reactions);
        boolean confirmed = state.confirmed.indexOfKey(mid) >= 0;
        if (!confirmed && (state.complete || version.isEmpty() || version.equals(state.seen.get(mid)))) return -1;
        if (version.equals(state.failed.get(mid)) || needsRebind(owner, state.metadata.get(mid))) return -1;
        if (confirmed && state.confirmed.get(mid) != null) {
            Set<Version> current = versions(state.confirmed.get(mid));
            if (!current.isEmpty() && !version.equals(current)) return -1;
        }
        long sourceTopic = topicId;
        if (sourceTopic == 0) {
            if (messages.isMonoForumWithManageRights(dialogId)) {
                sourceTopic = MessageObject.getMonoForumTopicId(owner.messageOwner);
            } else if (messages.isForum(dialogId)) {
                sourceTopic = MessageObject.getTopicId(messages.currentAccount, owner.messageOwner, true);
            }
        }
        boolean verify = !confirmed && state.metadata.get(mid) == null && (state.requested || state.loading);
        if (!verify || state.checkingDetails) state.revision++;
        state.confirmed.remove(mid);
        state.metadata.remove(mid);
        remember(state, mid, version);
        state.verifyBeforeRead.remove(mid);
        state.failed.remove(mid);
        int remaining = Math.max(0, count - 1);
        if (sourceTopic != 0) {
            long other = topicId == 0 ? sourceTopic : 0;
            mirrorRead(state, other, mid, version);
        }
        if (verify) {
            state.verifyBeforeRead.put(mid, version);
        } else {
            messages.getMessagesStorage().markMessageReactionsAsRead(dialogId, sourceTopic, mid);
            if (state.loading || remaining == 0 && !state.complete) state.requested = true;
            queueRead(state, mid);
        }
        publish(state, remaining, !verify && remaining > 0, null);
        return remaining;
    }

    private void mirrorRead(Scope source, long topicId, int mid, Set<Version> version) {
        long dialogId = source.key.dialogId;
        int otherCount = getUnreadCount(dialogId, topicId, -1);
        if (otherCount < 0 && !scopes.containsKey(MessagesStorage.TopicKey.of(dialogId, topicId))) return;
        Scope related = scope(dialogId, topicId);
        source.relatedTopics.add(topicId);
        boolean known = related.confirmed.indexOfKey(mid) >= 0;
        if (!known && (related.complete || version.equals(related.seen.get(mid)))) return;
        related.revision++;
        related.confirmed.remove(mid);
        related.metadata.remove(mid);
        remember(related, mid, version);
        if (otherCount > 0) publish(related, otherCount - 1, false, null);
    }

    private void refreshRelated(Scope source) {
        if (source.inFlight != 0 || !source.pending.isEmpty() || !source.verifyBeforeRead.isEmpty()) return;
        for (long topicId : source.relatedTopics) {
            request(scope(source.key.dialogId, topicId));
        }
        source.relatedTopics.clear();
    }

    private void refreshForum(long dialogId) {
        Scope all = scopes.get(MessagesStorage.TopicKey.of(dialogId, 0));
        if (all != null) {
            all.revision++;
            all.complete = false;
            request(all);
        }
    }

    private void remember(Scope state, int mid, Set<Version> version) {
        state.seen.put(mid, version);
        if (state.seen.size() > MAX_RECEIPTS) {
            state.seen.remove(state.seen.keySet().iterator().next());
            state.requested = true;
        }
    }

    private void queueRead(Scope state, int mid) {
        if (state.pending.contains(mid)) return;
        state.pending.add(mid);
        if (state.pending.size() == 1) AndroidUtilities.runOnUIThread(state.send, 32);
        if (state.pending.size() >= MAX_BATCH) sendReads(state);
    }

    private void sendReads(Scope state) {
        AndroidUtilities.cancelRunOnUIThread(state.send);
        if (state.pending.isEmpty() || scopes.get(state.key) != state) return;
        long dialogId = state.key.dialogId;
        ArrayList<Integer> ids = new ArrayList<>(state.pending);
        state.pending.clear();
        HashMap<Integer, Set<Version>> sent = new HashMap<>();
        for (int id : ids) sent.put(id, state.seen.get(id));
        TLGen_Chat chat = dialogId < 0 ? messages.getChat(-dialogId) : null;
        if (dialogId < 0 && chat == null) {
            state.failed.putAll(sent);
            request(state);
            return;
        }
        boolean channel = ChatObject.isChannel(chat);
        TLMethod<?> request;
        if (channel) {
            TLMethod_channels_readMessageContents req = new TLMethod_channels_readMessageContents();
            if (chat.access_hash == 0 && chat.fromMessageDialogId != 0 && chat.fromMessageDialogId != dialogId && chat.fromMessageId != 0) {
                TLGen_InputChannel_inputChannelFromMessage from = new TLGen_InputChannel_inputChannelFromMessage();
                from.channel_id = chat.id;
                from.peer = messages.getInputPeer(chat.fromMessageDialogId);
                from.msg_id = chat.fromMessageId;
                req.channel = from;
            } else {
                req.channel = messages.getInputChannel(-dialogId);
            }
            if (req.channel == null || req.channel instanceof TLGen_InputChannel_inputChannelEmpty) {
                state.failed.putAll(sent);
                request(state);
                return;
            }
            req.id = ids;
            request = req;
        } else {
            TLMethod_messages_readMessageContents req = new TLMethod_messages_readMessageContents();
            req.id = ids;
            request = req;
        }
        state.inFlight++;
        messages.getConnectionsManager().sendRequest(request, (result, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (closed) return;
            if (error == null && !channel && result instanceof TLGen_messages_AffectedMessages response) {
                messages.processNewDifferenceParams(-1, response.pts, -1, response.pts_count);
            }
            if (scopes.get(state.key) != state) return;
            state.inFlight--;
            if (error != null || !(channel ? TLGen_Bool.boolTrue.is(result) : result instanceof TLGen_messages_AffectedMessages)) {
                state.failed.putAll(sent);
                state.requested = true;
            }
            if (state.lastCount == 0 && state.pending.isEmpty() && state.inFlight == 0
                    && state.failed.isEmpty() && state.verifyBeforeRead.isEmpty()) {
                messages.getMessagesStorage().setReactionCounter(state.key.dialogId, state.key.topicId, 0);
            }
            if (state.requested) request(state);
            refreshRelated(state);
        }));
    }

    void onMetadata(long dialogId, long topicId, int mid, TLGen_MessageReactions reactions) {
        if (!MessageObject.hasUnreadReactions(reactions)) return;
        Scope state = scope(dialogId, topicId);
        Set<Version> current = versions(reactions);
        if (current.equals(state.seen.get(mid))) {
            messages.getMessagesStorage().markMessageReactionsAsRead(dialogId, topicId, mid);
            return;
        }
        noteVersion(state, mid, reactions, current);
        if (topicId != 0) {
            Scope all = scopes.get(MessagesStorage.TopicKey.of(dialogId, 0));
            if (all != null && !current.equals(all.seen.get(mid))) noteVersion(all, mid, reactions, current);
        }
    }

    private void noteVersion(Scope state, int mid, TLGen_MessageReactions reactions, Set<Version> current) {
        if (!current.equals(state.failed.get(mid))) state.failed.remove(mid);
        TLGen_MessageReactions previous = state.metadata.get(mid);
        if (previous == null) previous = state.confirmed.get(mid);
        if (previous != null && current.equals(versions(previous))) return;
        state.verifyBeforeRead.remove(mid);
        if (state.metadata.size() >= MAX_RECEIPTS) state.metadata.remove(state.metadata.keyAt(0));
        state.metadata.put(mid, reactions);
        state.confirmed.remove(mid);
        state.revision++;
        state.complete = false;
        if (state.seen.containsKey(mid) || state.loading) {
            state.pending.remove((Integer) mid);
            request(state);
        }
    }

    void onUpdate(long dialogId, long topicId, boolean needReload, boolean changed, int delta, SparseBooleanArray changes) {
        Scope state = scope(dialogId, topicId);
        if (topicId != 0 && (changed || needReload)) refreshForum(dialogId);
        state.revision++;
        state.complete = false;
        boolean missing = false;
        for (int i = 0; i < changes.size(); i++) {
            int mid = changes.keyAt(i);
            state.confirmed.remove(mid);
            if (!changes.valueAt(i)) {
                state.metadata.remove(mid);
                state.seen.remove(mid);
                state.pending.remove((Integer) mid);
                state.verifyBeforeRead.remove(mid);
                state.failed.remove(mid);
            } else if (state.seen.containsKey(mid)) {
                if (state.pending.remove((Integer) mid)) state.verifyBeforeRead.put(mid, state.seen.get(mid));
                needReload = true;
            } else if (state.metadata.get(mid) == null) {
                missing = true;
            }
        }
        int count = getUnreadCount(dialogId, topicId, -1);
        if (needReload || count < 0 || state.loading || state.requested || state.retry || state.inFlight > 0) {
            request(state);
        } else if (changed) {
            publish(state, count + delta, true, null);
            if (missing) request(state);
        }
    }

    void updateDialogCount(TLGen_Dialog dialog, int count) {
        Scope state = scopes.get(MessagesStorage.TopicKey.of(dialog.id, 0));
        if (state != null) {
            state.revision++;
            state.complete = false;
            if (state.busy() || !state.seen.isEmpty()) {
                request(state);
                return;
            }
            state.confirmed.clear();
            state.lastCount = count;
        }
        dialog.unread_reactions_count = count;
        if (count == 0) messages.getMessagesStorage().updateUnreadReactionsCount(dialog.id, 0, 0);
        messages.getNotificationCenter().postNotificationName(NotificationCenter.dialogsUnreadReactionsCounterChanged, dialog.id, 0L, count, null);
    }

    public void refresh(long dialogId, long topicId) {
        if (DialogObject.isEncryptedDialog(dialogId) || dialogId == 0) return;
        Scope state = scope(dialogId, topicId);
        if (state.loading || state.requested || !state.retry && state.lastCheck > 0 && SystemClock.elapsedRealtime() - state.lastCheck < 2000) return;
        state.failed.clear();
        request(state);
    }

    Consumer<Integer> navigation(long dialogId, long topicId, Consumer<Integer> callback) {
        Scope state = scope(dialogId, topicId);
        return mid -> {
            if (scopes.get(state.key) != state || getUnreadCount(dialogId, topicId, 1) <= 0) return;
            if (!state.busy() && !state.retry) {
                if (state.confirmed.size() > 0) {
                    int target = state.confirmed.keyAt(0);
                    state.failed.remove(target);
                    callback.accept(target);
                    return;
                }
                if (mid > 0 && !state.seen.containsKey(mid)) {
                    state.failed.remove(mid);
                    if (state.metadata.get(mid) == null) request(state);
                    callback.accept(mid);
                    return;
                }
            }
            state.jump = callback;
            if (!state.loading) request(state);
        };
    }

    private void request(Scope state) {
        state.requested = true;
        if (!state.pending.isEmpty() || state.inFlight != 0 || state.loading) return;
        if (state.scheduled) return;
        if (state.key.topicId != 0) {
            Scope all = scopes.get(MessagesStorage.TopicKey.of(state.key.dialogId, 0));
            if (all != null && all.clearing) return;
        }
        state.scheduled = true;
        AndroidUtilities.runOnUIThread(state.sync, state.jump != null ? 0 : 80);
    }

    private void synchronizeCount(Scope state) {
        state.scheduled = false;
        if (scopes.get(state.key) != state || !state.requested || state.loading || !state.pending.isEmpty() || state.inFlight > 0) return;
        long dialogId = state.key.dialogId, topicId = state.key.topicId;
        if (dialogId < 0 && messages.getChat(-dialogId) == null) {
            state.retry = true;
            state.requested = false;
            state.jump = null;
            return;
        }
        TLMethod_messages_getUnreadReactions req = new TLMethod_messages_getUnreadReactions();
        req.peer = messages.getInputPeer(dialogId);
        req.limit = PAGE_SIZE;
        if (topicId != 0) {
            if (messages.isMonoForum(dialogId)) {
                req.saved_peer_id = messages.getInputPeer(topicId);
                req.flags |= 2;
            } else {
                req.top_msg_id = (int) topicId;
                req.flags |= 1;
            }
        }
        state.requested = false;
        state.loading = true;
        state.lastCheck = SystemClock.elapsedRealtime();
        int revision = state.revision;
        state.valid = new AtomicBoolean(true);
        queries.put(state.key, state.valid);
        messages.getConnectionsManager().sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, error) -> {
            if (!current(state, revision)) return;
            if (error != null || res == null || res instanceof TLGen_messages_Messages_messagesNotModified
                    || res.inexact && res.messages.isEmpty()) {
                finishQuery(state);
                state.retry = true;
                return;
            }
            int count = Math.max(res.count, res.messages.size());
            SparseArray<TLGen_MessageReactions> known = new SparseArray<>();
            for (TLRPC.Message message : res.messages) {
                if (message == null || message.id <= 0 || message instanceof TLRPC.TL_messageEmpty) continue;
                if (message.peer_id != null && MessageObject.getPeerId(message.peer_id) != dialogId) continue;
                known.put(message.id, message.reactions);
            }
            boolean complete = !res.inexact && known.size() == count;
            if (res.inexact) count = Math.max(count, getUnreadCount(dialogId, topicId, 0));
            ArrayList<Integer> missing = new ArrayList<>();
            if (!complete) {
                for (int mid : state.verifyBeforeRead.keySet()) {
                    if (known.indexOfKey(mid) < 0) missing.add(mid);
                }
            }
            state.retry = false;
            if (missing.isEmpty()) {
                applyList(state, revision, count, known, complete);
            } else {
                state.checkingDetails = true;
                verifyMissing(state, revision, count, known, missing, 0);
            }
        });
    }

    private boolean current(Scope state, int revision) {
        if (scopes.get(state.key) != state) return false;
        if (state.valid.get() && revision == state.revision && !state.requested) return true;
        queries.remove(state.key, state.valid);
        state.loading = state.checkingDetails = false;
        request(state);
        return false;
    }

    private Consumer<Integer> finishQuery(Scope state) {
        queries.remove(state.key, state.valid);
        state.loading = state.checkingDetails = false;
        Consumer<Integer> jump = state.jump;
        state.jump = null;
        return jump;
    }

    private void verifyMissing(Scope state, int revision, int count, SparseArray<TLGen_MessageReactions> known,
                               ArrayList<Integer> missing, int from) {
        long dialogId = state.key.dialogId, topicId = state.key.topicId;
        TLMethod_messages_getMessagesReactions req = new TLMethod_messages_getMessagesReactions();
        req.peer = messages.getInputPeer(dialogId);
        int end = Math.min(from + MAX_BATCH, missing.size());
        req.id.addAll(missing.subList(from, end));
        messages.getConnectionsManager().sendRequest(req, (result, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!current(state, revision)) return;
            if (error == null && result instanceof TLGen_Updates updates) {
                for (TLGen_Update value : updates.updates) {
                    if (!(value instanceof TLGen_Update_updateMessageReactions update)
                            || MessageObject.getPeerId(update.peer) != dialogId || !req.id.contains(update.msg_id)) continue;
                    if (topicId != 0 && (messages.isMonoForum(dialogId)
                            ? DialogObject.getPeerDialogId(update.saved_peer_id) != topicId
                            : update.top_msg_id != 0 && update.top_msg_id != topicId)) continue;
                    if (MessageObject.hasUnreadReactions(update.reactions)) {
                        known.put(update.msg_id, update.reactions);
                    } else {
                        state.verifyBeforeRead.remove(update.msg_id);
                    }
                }
                if (end < missing.size()) {
                    verifyMissing(state, revision, count, known, missing, end);
                    return;
                }
            } else {
                state.retry = true;
            }
            applyList(state, revision, count, known, false);
        }));
    }

    private void applyList(Scope state, int revision, int count, SparseArray<TLGen_MessageReactions> known, boolean complete) {
        long dialogId = state.key.dialogId, topicId = state.key.topicId;
        ArrayList<Integer> verified = new ArrayList<>();
        for (int mid : state.verifyBeforeRead.keySet()) {
            Set<Version> version = state.verifyBeforeRead.get(mid);
            if (known.get(mid) != null && version != null && !version.isEmpty() && versions(known.get(mid)).equals(version)) {
                known.remove(mid);
                verified.add(mid);
                count = Math.max(0, count - 1);
            }
        }
        if (count > 0 || complete) {
            messages.getMessagesStorage().syncUnreadReactions(dialogId, topicId, known, complete, state.valid);
        }
        if (!current(state, revision)) return;
        Consumer<Integer> jump = finishQuery(state);
        state.complete = complete;
        if (complete) state.metadata.clear();
        for (int mid : verified) {
            remember(state, mid, state.verifyBeforeRead.remove(mid));
            messages.getMessagesStorage().markMessageReactionsAsRead(dialogId, topicId, mid);
            queueRead(state, mid);
        }
        state.confirmed.clear();
        ArrayList<Integer> ids = new ArrayList<>(known.size());
        for (int i = 0; i < known.size(); i++) {
            int mid = known.keyAt(i);
            ids.add(mid);
            state.confirmed.put(mid, known.valueAt(i));
            state.metadata.remove(mid);
            state.seen.remove(mid);
            state.verifyBeforeRead.remove(mid);
        }
        if (complete) state.verifyBeforeRead.clear();
        if (!state.verifyBeforeRead.isEmpty()) state.retry = true;
        publish(state, count, count > 0 || verified.isEmpty(), ids);
        refreshRelated(state);
        if (jump != null) {
            int target = state.confirmed.size() == 0 ? 0 : state.confirmed.keyAt(0);
            state.failed.remove(target);
            jump.accept(target);
        }
    }

    Consumer<Boolean> readAll(long dialogId, long topicId) {
        Iterator<Scope> iterator = scopes.values().iterator();
        while (iterator.hasNext()) {
            Scope state = iterator.next();
            if (dialogId == state.key.dialogId && (topicId == 0 || state.key.topicId == topicId)) {
                AndroidUtilities.cancelRunOnUIThread(state.sync);
                AndroidUtilities.cancelRunOnUIThread(state.send);
                if (state.valid != null) state.valid.set(false);
                queries.remove(state.key);
                iterator.remove();
            }
        }
        Scope barrier = scope(dialogId, topicId);
        barrier.lastCount = 0;
        barrier.inFlight++;
        barrier.clearing = true;
        return success -> {
            if (scopes.get(barrier.key) != barrier) return;
            barrier.inFlight--;
            barrier.clearing = false;
            if (!success || barrier.requested) request(barrier);
            if (topicId != 0) {
                refreshForum(dialogId);
            } else {
                for (Scope topic : new ArrayList<>(scopes.values())) {
                    if (topic.key.dialogId == dialogId && topic.key.topicId != 0) request(topic);
                }
            }
        };
    }

    void cleanup() {
        closed = true;
        recentEffects.clear();
        queries.clear();
        for (Scope state : scopes.values()) {
            if (state.valid != null) state.valid.set(false);
            AndroidUtilities.cancelRunOnUIThread(state.sync);
            AndroidUtilities.cancelRunOnUIThread(state.send);
        }
        scopes.clear();
    }
}
