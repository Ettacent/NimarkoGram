// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import app.nimarkogram.messenger.feed.NativeFeedSources;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;

final class ChannelBackfillCoordinator {

    private static final int CHANNEL_BATCH_SIZE = 4;
    private static final int MESSAGES_PER_CHANNEL = 20;
    private static final long TIMEOUT_MS = 10_000L;

    private final int currentAccount;
    private final Runnable onRoundFinished;
    private int guid;

    private final HashSet<Long> pending = new HashSet<>();
    private final java.util.HashMap<Long, NativeFeedSources.AccessStamp> access = new java.util.HashMap<>();
    private final HashSet<Long> exhausted = new HashSet<>();
    private boolean running;
    private boolean roundFailed, roundOffline;
    private int roundId;
    private int loadIndex;

    ChannelBackfillCoordinator(int currentAccount, Runnable onRoundFinished) {
        this.currentAccount = currentAccount;
        this.onRoundFinished = onRoundFinished;
    }

    HashSet<Long> getExhaustedSnapshot() {
        return new HashSet<>(exhausted);
    }

    void clearExhausted() {
        exhausted.clear();
    }

    boolean roundFailed() {
        return roundFailed;
    }

    boolean roundOffline() {
        return roundOffline;
    }

    boolean finishIfOffline() {
        if (!running || !TimelineController.isFeedNetworkOffline(currentAccount)) return false;
        roundFailed = roundOffline = true;
        finishRound();
        return true;
    }

    void cancel() {
        running = false;
        roundFailed = roundOffline = false;
        roundId++;
        pending.clear();
        access.clear();
        if (guid != 0) ConnectionsManager.getInstance(currentAccount).cancelRequestsForGuid(guid);
    }

    void startRound(ArrayList<long[]> candidates) {
        running = true;
        roundFailed = roundOffline = false;
        final int startedRoundId = ++roundId;
        pending.clear();
        access.clear();
        candidates.removeIf(candidate -> {
            if (TimelineController.getInstance(currentAccount).isIncludedChannelPost(candidate[0])) return false;
            return true;
        });
        if (candidates.isEmpty()) {
            finishRound();
            return;
        }
        if (finishIfOffline()) return;
        guid = ConnectionsManager.generateClassGuid();
        int batch = Math.min(CHANNEL_BATCH_SIZE, candidates.size());
        for (int i = 0; i < batch; i++) {
            long dialog = candidates.get(i)[0];
            pending.add(dialog);
            access.put(dialog, NativeFeedSources.accessStamp(currentAccount, dialog));
        }
        MessagesController messagesController = MessagesController.getInstance(currentAccount);
        for (int i = 0; i < batch; i++) {
            long dialogId = candidates.get(i)[0];
            int offsetMid = (int) candidates.get(i)[1];
            messagesController.loadMessages(dialogId, 0, false, MESSAGES_PER_CHANNEL, offsetMid, 0, false, 0, guid, 0, 0, 0, 0, 0, loadIndex++, false);
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (startedRoundId == roundId && running) {
                roundFailed = true;
                finishRound();
            }
        }, TIMEOUT_MS);
    }

    void onMessagesDidLoad(Object... args) {
        if (!running || args.length <= 10 || !Integer.valueOf(guid).equals(args[10])
                || !(args[0] instanceof Long dialogId) || !pending.contains(dialogId) || !(args[2] instanceof ArrayList<?> objects)) {
            return;
        }
        if (objects.size() < MESSAGES_PER_CHANNEL) {
            exhausted.add(dialogId);
        }
        onResult(dialogId);
    }

    void onLoadingMessagesFailed(Object... args) {
        if (!running || args.length < 2 || !Integer.valueOf(guid).equals(args[0])) {
            return;
        }
        long dialogId = 0;
        if (args[1] instanceof TLMethod_messages_getHistory) {
            TLGen_InputPeer peer = ((TLMethod_messages_getHistory) args[1]).peer;
            if (peer != null) {
                dialogId = peer.channel_id != 0 ? -peer.channel_id : -peer.chat_id;
            }
        }
        if (pending.contains(dialogId)) {
            TimelineController controller = TimelineController.getInstance(currentAccount);
            if (args.length > 2 && args[2] instanceof TLRPC.TL_error error) {
                controller.onScopedChannelFailure(dialogId, error, access.get(dialogId));
            }
            if (controller.isIncludedChannelPost(dialogId)) roundFailed = true;
            onResult(dialogId);
        }
    }

    private void onResult(long dialogId) {
        if (!running || !pending.remove(dialogId)) {
            return;
        }
        if (pending.isEmpty()) {
            finishRound();
        }
    }

    private void finishRound() {
        running = false;
        roundId++;
        pending.clear();
        access.clear();
        if (guid != 0) ConnectionsManager.getInstance(currentAccount).cancelRequestsForGuid(guid);
        guid = 0;
        onRoundFinished.run();
    }
}
