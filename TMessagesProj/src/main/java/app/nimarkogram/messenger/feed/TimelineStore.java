// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.messenger.MessageObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;

public final class TimelineStore {

    private final ArrayList<MessageObject> messages = new ArrayList<>();
    private final PostIdentityIndex identityMap = new PostIdentityIndex();
    private final HashSet<Long> hiddenDialogIds = new HashSet<>();

    private final ChannelHistoryLoader.Cursor oldestCursor = new ChannelHistoryLoader.Cursor();
    private final ChannelHistoryLoader.Cursor newestCursor = new ChannelHistoryLoader.Cursor();
    private boolean endReached;
    private int count;

    public ArrayList<MessageObject> getMessages() {
        return messages;
    }

    public ArrayList<MessageObject> getVisibleMessages() {
        if (hiddenDialogIds.isEmpty()) {
            return new ArrayList<>(messages);
        }
        ArrayList<MessageObject> visible = new ArrayList<>(messages.size());
        for (int i = 0; i < messages.size(); i++) {
            MessageObject msg = messages.get(i);
            if (msg != null && !hiddenDialogIds.contains(msg.getDialogId())) {
                visible.add(msg);
            }
        }
        return visible;
    }

    boolean matchesVisiblePostOrder(ArrayList<MessageObject> displayed) {
        int position = 0;
        for (MessageObject row : messages) {
            if (!hiddenDialogIds.isEmpty() && (row == null || hiddenDialogIds.contains(row.getDialogId()))) continue;
            while (position < displayed.size() && !TimelinePosts.isPostRow(displayed.get(position))) position++;
            if (position == displayed.size() || displayed.get(position++) != row) return false;
        }
        while (position < displayed.size() && !TimelinePosts.isPostRow(displayed.get(position))) position++;
        return position == displayed.size();
    }

    public boolean isEmpty() {
        return messages.isEmpty();
    }

    public int getVisibleCount() {
        if (hiddenDialogIds.isEmpty()) {
            return messages.size();
        }
        int visible = 0;
        for (int i = 0; i < messages.size(); i++) {
            MessageObject msg = messages.get(i);
            if (msg != null && !hiddenDialogIds.contains(msg.getDialogId())) {
                visible++;
            }
        }
        return visible;
    }

    public boolean hasMessagesForDialog(long dialogId) {
        for (int i = 0; i < messages.size(); i++) {
            MessageObject messageObject = messages.get(i);
            if (messageObject != null && messageObject.getDialogId() == dialogId) {
                return true;
            }
        }
        return false;
    }

    public HashSet<Long> getLoadedDialogIds() {
        HashSet<Long> ids = new HashSet<>();
        for (int i = 0; i < messages.size(); i++) {
            MessageObject msg = messages.get(i);
            if (msg != null) {
                ids.add(msg.getDialogId());
            }
        }
        return ids;
    }

    public boolean isHidden(long dialogId) {
        return hiddenDialogIds.contains(dialogId);
    }

    public HashSet<Long> getHiddenSnapshot() {
        return new HashSet<>(hiddenDialogIds);
    }

    public boolean setHidden(long dialogId, boolean hidden) {
        boolean changed = hidden ? hiddenDialogIds.add(dialogId) : hiddenDialogIds.remove(dialogId);
        if (changed) {
            updateCount();
        }
        return changed;
    }

    public boolean applyIncludedDialogs(HashSet<Long> includedDialogIds) {
        boolean changed = false;
        HashSet<Long> loaded = getLoadedDialogIds();
        for (Long dialogId : loaded) {
            if (!includedDialogIds.contains(dialogId)) {
                changed |= hiddenDialogIds.add(dialogId);
            }
        }
        for (Iterator<Long> it = hiddenDialogIds.iterator(); it.hasNext(); ) {
            Long dialogId = it.next();
            if (includedDialogIds.contains(dialogId) || !loaded.contains(dialogId)) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            updateCount();
        }
        return changed;
    }

    ChannelHistoryLoader.Cursor getOldestCursor() {
        return oldestCursor;
    }

    ChannelHistoryLoader.Cursor getNewestCursor() {
        return newestCursor;
    }

    public boolean isEndReached() {
        return endReached;
    }

    void setEndReached(boolean value) {
        endReached = value;
        updateCount();
    }

    public int getCount() {
        return count;
    }

    private void updateCount() {
        int visible = getVisibleCount();
        count = visible == 0 ? 0 : visible + (endReached ? 0 : 3);
    }

    public void clear() {
        messages.clear();
        identityMap.clear();
        hiddenDialogIds.clear();
        endReached = false;
        count = 0;
        oldestCursor.set(0, 0, 0);
        newestCursor.set(0, 0, 0);
    }

    ArrayList<MessageObject> appendMessages(ArrayList<MessageObject> rows, boolean toFront) {
        return mergeRows(rows);
    }

    private record AlbumKey(long dialog, long group) {}

    private static AlbumKey albumKey(MessageObject row) {
        return row.hasValidGroupId() ? new AlbumKey(row.getDialogId(), row.getGroupId()) : null;
    }

    public static int compareRows(MessageObject a, MessageObject b) {
        return compareTimeline(a.messageOwner.date, a.getDialogId(), a.getRealId(),
                b.messageOwner.date, b.getDialogId(), b.getRealId());
    }

    ArrayList<MessageObject> mergeRows(ArrayList<MessageObject> rows) {
        ArrayList<MessageObject> added = new ArrayList<>(rows.size());
        for (MessageObject row : rows) {
            if (identityMap.register(row)) added.add(row);
        }
        if (!added.isEmpty()) {
            final boolean alreadyOrdered = isOrderedAppend(added);
            messages.addAll(added);
            if (!alreadyOrdered) sortAlbums();
        }
        updateCount();
        return added;
    }

    private boolean isOrderedAppend(ArrayList<MessageObject> added) {
        MessageObject previous = messages.isEmpty() ? null : messages.get(messages.size() - 1);
        for (MessageObject row : added) {
            if (row.hasValidGroupId() || previous != null && compareRows(previous, row) < 0) return false;
            previous = row;
        }
        return true;
    }

    private void sortAlbums() {
        HashMap<AlbumKey, MessageObject> anchors = new HashMap<>();
        java.util.IdentityHashMap<MessageObject, AlbumKey> keys = new java.util.IdentityHashMap<>();
        for (MessageObject row : messages) {
            AlbumKey key = albumKey(row);
            if (key != null) {
                keys.put(row, key);
                anchors.merge(key, row, (left, right) -> compareRows(left, right) >= 0 ? left : right);
            }
        }
        messages.sort((a, b) -> {
            AlbumKey ka = keys.get(a), kb = keys.get(b);
            if (ka != null && ka.equals(kb)) return Integer.compare(b.getRealId(), a.getRealId());
            MessageObject aa = ka == null ? a : anchors.get(ka);
            MessageObject bb = kb == null ? b : anchors.get(kb);
            return compareRows(bb, aa);
        });
    }

    public void replaceMessage(MessageObject oldMessage, MessageObject newMessage) {
        if (oldMessage == null || newMessage == null) {
            return;
        }
        int index = messages.indexOf(oldMessage);
        if (index < 0 || oldMessage.getDialogId() != newMessage.getDialogId()
                || oldMessage.getRealId() != newMessage.getRealId() || oldMessage.getId() != newMessage.getId()) return;
        messages.set(index, newMessage);
        identityMap.replace(newMessage);
        if (oldMessage.getGroupId() != newMessage.getGroupId() || oldMessage.messageOwner.date != newMessage.messageOwner.date) sortAlbums();
    }

    ArrayList<Integer> deleteMessages(long dialogId, ArrayList<Integer> realIds, boolean[] removedAny) {
        ArrayList<Integer> deletedIds = new ArrayList<>();
        if (realIds == null) {
            return deletedIds;
        }
        HashSet<Integer> realIdsSet = new HashSet<>(realIds);
        HashSet<Integer> deletedSyntheticIds = new HashSet<>();
        boolean removed = false;
        for (int i = 0; i < realIds.size(); i++) {
            MessageObject msg = identityMap.getByRealId(dialogId, realIds.get(i));
            if (msg == null) {
                continue;
            }
            messages.remove(msg);
            removed = true;
            purgeRow(msg, deletedIds, deletedSyntheticIds);
        }
        for (int i = messages.size() - 1; i >= 0; i--) {
            MessageObject msg = messages.get(i);
            if (msg == null || msg.getDialogId() != dialogId || !realIdsSet.contains(msg.getRealId())) {
                continue;
            }
            removed = true;
            messages.remove(i);
            purgeRow(msg, deletedIds, deletedSyntheticIds);
        }
        if (removed) {
            if (!hasMessagesForDialog(dialogId)) {
                hiddenDialogIds.remove(dialogId);
            }
            onRowsRemoved();
        }
        removedAny[0] = removed;
        return deletedIds;
    }

    ArrayList<Integer> deleteHistory(long dialogId, int maxId, boolean[] removedAny) {
        ArrayList<Integer> deletedIds = new ArrayList<>();
        HashSet<Integer> deletedSyntheticIds = new HashSet<>();
        boolean removed = false;
        for (int i = messages.size() - 1; i >= 0; i--) {
            MessageObject msg = messages.get(i);
            if (msg == null || msg.getDialogId() != dialogId || msg.getRealId() <= 0 || msg.getRealId() > maxId) {
                continue;
            }
            removed = true;
            messages.remove(i);
            purgeRow(msg, deletedIds, deletedSyntheticIds);
        }
        if (removed) {
            if (!hasMessagesForDialog(dialogId)) {
                hiddenDialogIds.remove(dialogId);
            }
            onRowsRemoved();
        }
        removedAny[0] = removed;
        return deletedIds;
    }

    boolean trim(int cap) {
        if (cap <= 0 || messages.size() <= cap) return false;
        int keep = cap;
        AlbumKey cut = albumKey(messages.get(keep - 1));
        if (cut != null) {
            while (keep < messages.size() && cut.equals(albumKey(messages.get(keep)))) keep++;
        }
        if (keep == messages.size()) return false;
        MessageObject boundary = messages.get(keep - 1);
        if (cut != null) {
            for (int i = keep - 2; i >= 0 && cut.equals(albumKey(messages.get(i))); i--) {
                if (compareRows(messages.get(i), boundary) > 0) boundary = messages.get(i);
            }
        }
        for (int i = messages.size() - 1; i >= keep; i--) identityMap.purge(messages.remove(i));
        if (!oldestCursor.isEmpty() && compareTimeline(boundary.messageOwner.date, boundary.getDialogId(),
                boundary.getRealId(), oldestCursor.date, oldestCursor.uid, oldestCursor.mid) > 0) {
            oldestCursor.set(boundary.messageOwner.date, boundary.getDialogId(), boundary.getRealId());
        }
        endReached = false;
        updateCount();
        return true;
    }

    private void onRowsRemoved() {
        if (messages.isEmpty()) {
            oldestCursor.set(0, 0, 0);
            newestCursor.set(0, 0, 0);
            endReached = false;
        } else {
            sortAlbums();
        }
        updateCount();
    }

    static int compareTimeline(int date, long uid, int mid, int otherDate, long otherUid, int otherMid) {
        if (date != otherDate) {
            return Integer.compare(date, otherDate);
        }
        if (uid != otherUid) {
            return Long.compare(uid, otherUid);
        }
        return Integer.compare(mid, otherMid);
    }

    private void purgeRow(MessageObject msg, ArrayList<Integer> deletedIds, HashSet<Integer> deletedSyntheticIds) {
        identityMap.purge(msg);
        if (deletedSyntheticIds.add(msg.getId())) {
            deletedIds.add(msg.getId());
        }
    }

    public boolean hasNoSyntheticIds() {
        return identityMap.isEmpty();
    }

    public MessageObject getMessage(long dialogId, int messageId) {
        return identityMap.getByAnyId(dialogId, messageId);
    }

    public int resolveRealMessageId(long dialogId, int messageId) {
        return identityMap.resolveRealMessageId(dialogId, messageId);
    }

    public long resolveRealDialogId(int messageId) {
        return identityMap.resolveRealDialogId(messageId);
    }
}
