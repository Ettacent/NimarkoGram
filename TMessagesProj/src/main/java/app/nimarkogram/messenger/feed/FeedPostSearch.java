// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tgnet.TLMethod;
import org.telegram.tlgen.*;
import app.nimarkogram.messenger.search.MessageSearchCursor;
import app.nimarkogram.messenger.search.MessageSearchDateRange;
import app.nimarkogram.messenger.search.MessageSearchRequests;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;

public final class FeedPostSearch extends MessageSearchCursor implements NotificationCenter.NotificationCenterDelegate {
    private static final int LIMIT = MessageSearchRequests.PAGE_LIMIT, PARALLEL = 3;
    private static final int[] EVENTS = { NotificationCenter.replaceMessagesObjects, NotificationCenter.updateMessageMedia,
            NotificationCenter.messagesDeleted, NotificationCenter.historyCleared, NotificationCenter.removeAllMessagesFromDialog,
            NotificationCenter.feedNeedReload, NotificationCenter.feedChannelAccessChanged,
            NotificationCenter.didUpdateConnectionState, NotificationCenter.appDidLogout };

    private static final long PAGE_TIMEOUT_MS = 30_000L;
    private final Runnable pageTimeout = this::interruptPage;

    private final class Request implements ConnectionsManager.RequestDelegateWithCancellation {
        final Peer peer;
        final NativeFeedSources.AccessStamp access;
        int token;

        Request(Peer peer) {
            this.peer = peer;
            access = NativeFeedSources.accessStamp(account, peer.dialog);
        }

        @Override public void run(TLObject response, TLRPC.TL_error error) {
            AndroidUtilities.runOnUIThread(() -> receive(peer, this, response, error));
        }

        @Override public void onCancelled() {
            run(null, null);
        }
    }
    private static final class Peer {
        final long dialog;
        final HashMap<Integer, MessageObject> hits = new HashMap<>();
        final HashSet<Integer> invalidIds = new HashSet<>();
        int offset, clearedThrough, emptyHistoryFollowups;
        boolean done, failed, pausedOnEmptyHistory;
        Request request;
        Peer(long dialog) { this.dialog = dialog; }
    }

    private final int account;
    private final String query;
    private final TLGen_MessagesFilter filter;
    private final MessageSearchDateRange dates;
    private final boolean history;
    private final NativeFeedSources.Snapshot scope;
    private Consumer<Boolean> listener;
    private final LinkedHashMap<Long, Peer> peers = new LinkedHashMap<>();
    private final ArrayDeque<Peer> pending = new ArrayDeque<>();
    private List<MessageObject> visible = Collections.emptyList();
    private Count found = new Count(0, false);
    private Page navigation;
    private boolean observing;

    public FeedPostSearch(int account, String query, TLGen_MessagesFilter filter, MessageSearchDateRange dates, Consumer<Boolean> listener) {
        this.account = account;
        this.query = query == null ? "" : query;
        this.filter = filter;
        this.dates = dates;
        this.listener = listener;
        history = this.query.isEmpty() && dates.isActive() && filter instanceof TLGen_MessagesFilter_inputMessagesFilterEmpty;
        scope = NativeFeedSources.snapshot(account);
        for (long did : scope.dialogs()) if (did < 0 && did != Long.MIN_VALUE) peers.put(did, new Peer(did));
    }

    public boolean hasCurrentScope() {
        if (!isOpen()) return false;
        NativeFeedSources.Snapshot now = NativeFeedSources.snapshot(account);
        return scope.generation() == now.generation() && scope.id().equals(now.id()) && scope.dialogs().equals(now.dialogs());
    }

    public boolean matches(String query, TLGen_MessagesFilter filter, MessageSearchDateRange dates) {
        return this.query.equals(query) && this.filter.getClass() == filter.getClass() && this.dates.equals(dates) && hasCurrentScope();
    }

    public void submit(boolean jump) {
        if (!isOpen()) return;
        if (!observing) {
            observing = true;
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.activeAccountChanged);
            for (int event : EVENTS) NotificationCenter.getInstance(account).addObserver(this, event);
            load(0, jump);
        } else if (jump && selected() == null && loading()) {
            navigation = new Page(0, true);
        } else {
            refresh();
            if (jump && selected() != null) select(position(), true);
            else if (isOpen()) publish(false);
        }
    }

    public void suppressPendingReveal() {
        if (navigation != null && navigation.jump) navigation = new Page(navigation.target(), false);
    }

    @Override public List<MessageObject> rows() {
        if (!hasCurrentScope()) return Collections.emptyList();
        revalidate();
        return visible;
    }
    @Override public Count count() {
        if (!hasCurrentScope()) return new Count(0, false);
        revalidate();
        return found;
    }
    @Override public boolean hasMore() {
        if (hasCurrentScope()) for (Peer p : peers.values()) if (!p.done) return true;
        return false;
    }
    @Override public boolean loading() { return navigation != null; }
    private boolean hasFailure() {
        for (Peer p : peers.values()) if (p.failed) return true;
        return false;
    }
    @Override public int action() {
        if (loading() || !hasCurrentScope()) return 0;
        if (hasFailure()) return R.string.Retry;
        for (Peer p : peers.values()) if (p.pausedOnEmptyHistory) return R.string.Continue;
        return visible.isEmpty() && hasMore() ? R.string.NM_Feed_LoadOlder : 0;
    }

    @Override protected boolean validateSource() {
        if (hasCurrentScope()) return true;
        invalidate();
        return false;
    }

    @Override protected void load(int target, boolean jump) {
        if (!validateSource()) return;
        if (loading()) {
            if (jump) navigation = new Page(target, true);
            return;
        }
        boolean retry = hasFailure();
        for (Peer p : peers.values()) if (!p.done && (!retry || p.failed)) {
            p.failed = false;
            p.pausedOnEmptyHistory = false;
            p.emptyHistoryFollowups = history ? MessageSearchRequests.EMPTY_HISTORY_FOLLOWUPS : 0;
            pending.add(p);
        }
        if (pending.isEmpty()) { rebuild(); publish(false); return; }
        navigation = new Page(target, jump);
        AndroidUtilities.runOnUIThread(pageTimeout, PAGE_TIMEOUT_MS);
        rebuild();
        publish(false);
        pump(false);
    }

    @Override protected void publish(boolean jump) {
        if (listener != null) listener.accept(jump);
    }

    private void interruptPage() {
        if (!loading() || !validateSource()) return;
        for (Peer peer : pending) peer.failed = true;
        pending.clear();
        for (Peer peer : peers.values()) {
            if (peer.request != null) {
                peer.failed = true;
                cancel(peer);
            }
        }
        finishPage();
    }

    private void finishPage() {
        AndroidUtilities.cancelRunOnUIThread(pageTimeout);
        Page page = navigation;
        navigation = null;
        rebuild();
        publish(page.apply(false));
    }

    private void pump(boolean changed) {
        if (!isOpen() || !loading()) return;
        if (!validateSource()) return;
        if (TimelineController.isFeedNetworkOffline(account)) {
            interruptPage();
            return;
        }
        int running = 0;
        for (Peer p : peers.values()) if (p.request != null) running++;
        while (running < PARALLEL && !pending.isEmpty()) {
            Peer p = pending.remove();
            if (send(p)) running++;
        }
        if (running == 0) {
            finishPage();
        } else if (changed) {
            rebuild();
            publish(false);
        }
    }

    private boolean send(Peer p) {
        TLGen_InputPeer peer = MessagesController.getInstance(account).getInputPeer(p.dialog);
        if (!(peer instanceof TLGen_InputPeer_inputPeerChannel) || peer.channel_id != -p.dialog || peer.access_hash == 0) {
            p.failed = true;
            return false;
        }
        TLMethod<?> request = history
                ? MessageSearchRequests.history(peer, p.offset, p.offset == 0 ? dates.getMaxDate() : 0, 0, LIMIT)
                : MessageSearchRequests.search(peer, query, filter, dates, null, p.offset, LIMIT);
        Request flight = p.request = new Request(p);
        try {
            flight.token = ConnectionsManager.getInstance(account).sendRequest(request, flight,
                    ConnectionsManager.RequestFlagFailOnServerErrors);
            if (flight.token > 0) return true;
        } catch (RuntimeException failure) {
            FileLog.e(failure);
        }
        p.request = null;
        p.failed = true;
        return false;
    }

    private void receive(Peer p, Request flight, TLObject response, TLRPC.TL_error error) {
        final NativeFeedSources.AccessStamp access = flight.access;
        if (error != null) {
            TimelineController.onScopedChannelFailure(account, p.dialog, error, access);
        }
        if (p.request != flight || !validateSource()) return;
        TLGen_messages_Messages page = error == null && response instanceof TLGen_messages_Messages result
                && !(result instanceof TLGen_messages_Messages_messagesNotModified) ? result : null;
        boolean currentAccess = access.equals(NativeFeedSources.accessStamp(account, p.dialog));
        if (page != null && currentAccess) {
            currentAccess = MessageSearchRequests.cachePagePeers(account, page,
                    () -> p.request == flight && hasCurrentScope()
                            && access.equals(NativeFeedSources.accessStamp(account, p.dialog)));
        }
        if (p.request != flight || !validateSource()) return;
        p.request = null;
        if (page != null && currentAccess) {
            merge(p, page);
        } else {
            p.failed = true;
        }
        if (!isOpen()) return;
        if (!validateSource()) return;
        pump(true);
    }

    private void merge(Peer p, TLGen_messages_Messages page) {
        int size = page.messages.size();
        int consumed = MessageSearchRequests.consumed(size, LIMIT, history);
        int previousSize = p.hits.size();
        int oldest = p.offset;
        boolean dated = false, entirelyBefore = true, entirelyAfter = true;
        for (int i = 0; i < consumed; i++) {
            TLRPC.Message raw = page.messages.get(i);
            if (raw == null || raw.id <= 0 || !belongsToPage(raw, p.dialog)
                    || raw.dialog_id != 0 && raw.dialog_id != p.dialog
                    || p.offset != 0 && raw.id >= p.offset) continue;
            oldest = oldest == 0 ? raw.id : Math.min(oldest, raw.id);
            if (raw instanceof TLRPC.TL_messageEmpty) continue;
            if (history && raw.date > 0) {
                dated = true;
                entirelyBefore &= raw.date <= dates.getMinDate();
                entirelyAfter &= raw.date >= dates.getMaxDate();
            }
            if (dates.isActive() && (raw.date <= dates.getMinDate() || raw.date >= dates.getMaxDate())) continue;
            if (raw.id <= p.clearedThrough || p.invalidIds.contains(raw.id) || p.hits.containsKey(raw.id)) continue;
            MessageObject row = SearchHitFactory.materialize(account, p.dialog, raw);
            if (row == null) continue;
            prepareResult(row, query);
            p.hits.put(raw.id, row);
        }
        boolean progress = oldest != p.offset;
        p.failed = size > 0 && !progress || dated && entirelyAfter;
        p.done = MessageSearchRequests.endReached(size, LIMIT, dated && entirelyBefore, p.failed);
        p.offset = oldest;
        if (MessageSearchRequests.canContinueEmptyDateHistory(history && p.hits.size() == previousSize,
                p.failed, p.done)) {
            if (p.emptyHistoryFollowups > 0) {
                p.emptyHistoryFollowups--;
                pending.add(p);
            } else {
                p.pausedOnEmptyHistory = true;
            }
        }
    }

    private static boolean belongsToPage(TLRPC.Message raw, long dialog) {
        if (raw.peer_id instanceof TLGen_Peer_peerChannel peer) return peer.channel_id == -dialog;
        return raw instanceof TLRPC.TL_messageEmpty && (raw.flags & 1) == 0
                && (raw.peer_id == null || raw.peer_id instanceof TLGen_Peer_peerUser peer && peer.user_id == 0);
    }

    private boolean admits(Peer p, MessageObject row) {
        return !row.deleted && row.getRealId() > MessagesController.getInstance(account).deletedHistory.get(p.dialog, 0)
                && TimelinePosts.admits(account, p.dialog, row);
    }

    public boolean isCurrentResult(MessageObject row) {
        if (row == null || row.currentAccount != account || !hasCurrentScope()) return false;
        Peer p = peers.get(row.getDialogId());
        return p != null && p.hits.get(row.getRealId()) == row && admits(p, row);
    }

    public String highlightQuery(MessageObject row) {
        if (query.isEmpty() || row == null || row.currentAccount != account || row.deleted || row.deletedByThanos) return null;
        Peer p = peers.get(row.getDialogId());
        return p != null && isCurrentResult(p.hits.get(row.getRealId())) ? query : null;
    }

    private boolean revalidate() {
        boolean changed = false;
        for (Peer p : peers.values()) {
            changed |= p.hits.values().removeIf(row -> !admits(p, row));
        }
        if (changed) rebuild();
        return changed;
    }

    public void refresh() {
        if (validateSource() && revalidate()) publish(false);
    }

    private void rebuild() {
        ArrayList<MessageObject> merged = new ArrayList<>();
        Count sum = new Count(0, true);
        for (Peer p : peers.values()) {
            ArrayList<MessageObject> hits = new ArrayList<>(p.hits.values());
            hits.sort(ORDER);
            DistinctRows distinct = new DistinctRows();
            hits.removeIf(row -> !distinct.add(row));
            merged.addAll(hits);
            sum = sum.plus(new Count(hits.size(), p.done && !p.failed));
        }
        merged.sort(ORDER);
        visible = Collections.unmodifiableList(merged);
        found = sum;
        rowsChanged(visible);
    }

    private static final Comparator<MessageObject> ORDER = (a, b) -> TimelineStore.compareRows(b, a);

    @Override public void didReceivedNotification(int event, int eventAccount, Object... args) {
        if (!isOpen()) return;
        if (event == NotificationCenter.activeAccountChanged) {
            validateSource();
            return;
        }
        if (eventAccount != account) return;
        if (event == NotificationCenter.didUpdateConnectionState) {
            if (loading() && TimelineController.isFeedNetworkOffline(account)) interruptPage();
            return;
        }
        if (event == NotificationCenter.appDidLogout) { invalidate(); return; }
        if (!validateSource()) return;
        if (event == NotificationCenter.feedNeedReload || event == NotificationCenter.feedChannelAccessChanged) {
            refresh();
            return;
        }
        long dialog;
        if (event == NotificationCenter.messagesDeleted) {
            if (args.length < 3 || !(args[0] instanceof List<?>) || !(args[1] instanceof Long channel)
                    || !Boolean.FALSE.equals(args[2])) return;
            dialog = channel > 0 ? -channel : channel;
        } else if (event == NotificationCenter.updateMessageMedia) {
            if (args.length == 0 || !(args[0] instanceof TLRPC.Message raw)) return;
            dialog = MessageObject.getDialogId(raw);
        } else {
            if (args.length == 0 || !(args[0] instanceof Long did)) return;
            dialog = did;
        }
        Peer p = peers.get(dialog);
        if (p == null) return;
        if (event == NotificationCenter.messagesDeleted) {
            for (Object key : (List<?>) args[0]) if (key instanceof Integer id && id > 0) p.invalidIds.add(id);
        } else if (event == NotificationCenter.updateMessageMedia) {
            TLRPC.Message raw = (TLRPC.Message) args[0];
            int id = raw.realId != 0 ? raw.realId : raw.id;
            if (id <= 0) return;
            p.invalidIds.add(id);
        } else if (event == NotificationCenter.replaceMessagesObjects) {
            if (args.length < 2 || !(args[1] instanceof List<?> list) || args.length > 2 && Boolean.TRUE.equals(args[2])) return;
            for (Object obj : list) if (obj instanceof MessageObject row && row.currentAccount == account
                    && row.getDialogId() == dialog && row.getRealId() > 0) p.invalidIds.add(row.getRealId());
        } else if (event == NotificationCenter.historyCleared) {
            if (args.length < 2 || !(args[1] instanceof Integer max) || max <= 0) return;
            p.clearedThrough = Math.max(p.clearedThrough, max);
        } else if (event == NotificationCenter.removeAllMessagesFromDialog) {
            p.done = args.length < 3 || !Boolean.TRUE.equals(args[1]) || args[2] == null;
            p.failed = false;
            p.pausedOnEmptyHistory = false;
            p.offset = 0;
            p.hits.clear();
            pending.remove(p);
            cancel(p);
        }
        p.hits.keySet().removeIf(id -> id <= p.clearedThrough || p.invalidIds.contains(id));
        if (loading()) pump(true);
        else { rebuild(); publish(false); }
    }

    private void cancel(Peer p) {
        Request flight = p.request;
        p.request = null;
        if (flight != null && flight.token > 0) ConnectionsManager.getInstance(account).cancelRequest(flight.token, true);
    }
    private void invalidate() {
        if (!isOpen()) return;
        final Consumer<Boolean> notify = listener;
        close();
        if (notify != null) notify.accept(false);
    }
    @Override protected void onClose() {
        listener = null;
        AndroidUtilities.cancelRunOnUIThread(pageTimeout);
        if (observing) {
            NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.activeAccountChanged);
            for (int event : EVENTS) NotificationCenter.getInstance(account).removeObserver(this, event);
        }
        navigation = null;
        pending.clear();
        for (Peer p : peers.values()) {
            p.hits.clear();
            p.invalidIds.clear();
            cancel(p);
        }
        peers.clear();
        visible = Collections.emptyList();
    }
}
