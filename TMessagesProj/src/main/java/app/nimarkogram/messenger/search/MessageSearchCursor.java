// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.search;

import org.telegram.tlgen.*;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

public abstract class MessageSearchCursor {
    public record Key(int account, long dialog, int message) {
        public Key(MessageObject row) { this(row.currentAccount, row.getDialogId(), row.getRealId()); }
        public boolean matches(MessageObject row) {
            return row != null && account == row.currentAccount && dialog == row.getDialogId() && message == row.getRealId();
        }
    }

    public static final class DistinctRows {
        private final HashSet<Key> messages = new HashSet<>();
        private final HashMap<Integer, HashMap<Long, HashSet<Long>>> albumsByAccount = new HashMap<>();

        public boolean add(MessageObject row) {
            boolean grouped = row.hasValidGroupId();
            if (grouped && !row.isPrimaryGroupMessage) return false;
            if (!messages.add(new Key(row))) return false;
            if (!grouped) return true;
            HashMap<Long, HashSet<Long>> dialogs = albumsByAccount.get(row.currentAccount);
            if (dialogs == null) {
                dialogs = new HashMap<>();
                albumsByAccount.put(row.currentAccount, dialogs);
            }
            final long dialogId = row.getDialogId();
            HashSet<Long> groups = dialogs.get(dialogId);
            if (groups == null) {
                groups = new HashSet<>();
                dialogs.put(dialogId, groups);
            }
            return groups.add(row.getGroupId());
        }
    }

    public record Count(int value, boolean exact) {
        public static Count forPeer(int loaded, int total, boolean exhausted) {
            return total >= loaded ? new Count(total, true) : new Count(loaded, exhausted);
        }
        public Count plus(Count other) {
            long sum = (long) value + other.value;
            return new Count((int) Math.min(Integer.MAX_VALUE, sum), exact && other.exact && sum <= Integer.MAX_VALUE);
        }
    }

    public static int serverTotal(TLGen_messages_Messages page, long minimum) {
        if (page.inexact || page.count < minimum) return -1;
        return page instanceof TLGen_messages_Messages_messagesSlice || page instanceof TLGen_messages_Messages_channelMessages
                ? page.count : -1;
    }

    public static void prepareResult(MessageObject row, String query) {
        if (row.hasValidGroupId()) row.isPrimaryGroupMessage = true;
        String trimmed = query.trim();
        row.setQuery(query, !trimmed.startsWith("#") && !trimmed.startsWith("$"));
    }

    public abstract List<MessageObject> rows();
    public abstract Count count();
    public abstract boolean hasMore();
    public abstract boolean loading();
    public abstract int action();
    protected abstract void load(int target, boolean jump);
    protected abstract void publish(boolean jump);
    protected abstract boolean validateSource();
    protected boolean canPrefetch() { return action() == 0; }

    public final void loadMore(boolean explicit, boolean jumpToFirst) {
        if (!open || !validateSource() || loading() || !hasMore() || !explicit && !canPrefetch()) return;
        load(position, jumpToFirst && rows().isEmpty());
    }

    private boolean open = true;
    private int position;
    private Key selection;
    private long revision;

    public final boolean isOpen() { return open; }
    public final void close() {
        if (!open) return;
        open = false;
        position = 0;
        selection = null;
        onClose();
    }
    protected void onClose() {}

    public final int position() { return position; }
    public final MessageObject selected() {
        List<MessageObject> rows = rows();
        if (!open || position >= rows.size()) return null;
        MessageObject row = rows.get(position);
        return selection != null && selection.matches(row) ? row : null;
    }
    public final int mask() {
        int size = rows().size();
        return (position + 1 < size || hasMore() ? 1 : 0) | (size > 0 && position > 0 ? 2 : 0);
    }

    public final void positionAt(int target) {
        positionAt(target, rows());
    }

    private void positionAt(int target, List<MessageObject> rows) {
        position = Math.max(0, Math.min(target, rows.size() - 1));
        selection = rows.isEmpty() ? null : new Key(rows.get(position));
    }

    public final void rowsChanged() {
        rowsChanged(rows());
    }

    protected final void rowsChanged(List<MessageObject> rows) {
        if (selection != null) {
            if (position < rows.size() && selection.matches(rows.get(position))) return;
            for (int i = 0; i < rows.size(); i++) {
                if (selection.matches(rows.get(i))) { position = i; return; }
            }
        }
        positionAt(position, rows);
    }

    public final void select(int index, boolean notify) {
        if (!open || !validateSource()) return;
        List<MessageObject> rows = rows();
        if (index < 0 || index >= rows.size()) return;
        ++revision;
        positionAt(index, rows);
        if (notify) publish(true);
    }

    public final void move(boolean older, boolean jump) {
        if (!open || !validateSource()) return;
        ++revision;
        List<MessageObject> rows = rows();
        int target = older ? (rows.isEmpty() ? 0 : position + 1) : Math.max(0, position - 1);
        if (older && target >= rows.size()) {
            if (hasMore()) load(target, jump);
        } else {
            positionAt(target, rows);
            publish(jump);
        }
    }

    public final class Page {
        private final long atRevision = revision;
        private final Key anchor = selection;
        private final int start = position, requested;
        public final boolean jump;
        public Page(int requested, boolean jump) { this.requested = requested; this.jump = jump; }
        public boolean current() { return open && atRevision == revision; }
        public int target() {
            if (!current()) return position;
            if (anchor == null) return requested;
            return anchor.equals(selection) ? position + (requested - start) : position;
        }
        public boolean apply(boolean allowEmptyJump) {
            List<MessageObject> rows = rows();
            int target = target();
            boolean reveal = current() && jump && (target >= 0 && target < rows.size() || allowEmptyJump && rows.isEmpty());
            positionAt(target, rows);
            return reveal;
        }
    }
}
