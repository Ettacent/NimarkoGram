// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import android.text.TextUtils;

import androidx.collection.LongSparseArray;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

final class ChannelHistoryLoader {

    static final int PAGE_SIZE = 30;
    private static final int NEWER_LIMIT = 50;
    private static final int WINDOW_LIMIT = 500;
    private static final int DEPTH_CHANNEL_BATCH_SIZE = 64;
    private static final int ALBUMS_PER_QUERY = 80;
    private static final int MAX_ALBUM_MEMBERS = 10;
    private static final int ALBUM_GROUP_ID_COLUMN = 13;
    private static final int UNREAD_BOUNDARY_MAX_MESSAGES = 200;
    private static final int MAX_ENUMERATION_REBUILDS = 3;

    private final int currentAccount;
    private final AtomicInteger channelCacheEpoch = new AtomicInteger();
    private volatile ChannelSet channelSetCache;

    ChannelHistoryLoader(int currentAccount) {
        this.currentAccount = currentAccount;
    }

    static final class Cursor {
        int date;
        long uid;
        int mid;

        boolean isEmpty() {
            return date == 0;
        }

        void set(int date, long uid, int mid) {
            this.date = date;
            this.uid = uid;
            this.mid = mid;
        }
    }

    static final class ChannelSnapshot {
        final long dialogId;
        final int readInboxMax;
        final int unreadCount;
        final int topMessage;

        int depthMid;
        int depthDate;
        int holeEnd;
        boolean hasHole;
        boolean hasStartMarker;
        boolean hasCached;
        boolean localStartReached;
        boolean incomplete;

        ChannelSnapshot(long dialogId, int readInboxMax, int unreadCount, int topMessage) {
            this.dialogId = dialogId;
            this.readInboxMax = readInboxMax;
            this.unreadCount = unreadCount;
            this.topMessage = topMessage;
        }
    }

    static final class ChannelEnumeration {
        final ArrayList<ChannelSnapshot> included = new ArrayList<>();
        final ArrayList<TLGen_Chat> channels = new ArrayList<>();
        boolean hasChannels;
        boolean failed;
        int configGeneration;
        int cacheEpoch;
        TimelineSourceConfig.Snapshot config;
    }

    static final class OlderPage {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final ArrayList<TLGen_User> users = new ArrayList<>();
        final ArrayList<TLGen_Chat> chats = new ArrayList<>();
        final ArrayList<long[]> backfillCandidates = new ArrayList<>();
        final ArrayList<long[]> unreadBackfillCandidates = new ArrayList<>();
        final HashMap<Long, Cursor> unreadStarts = new HashMap<>();
        final HashSet<Long> unreadStartUnknown = new HashSet<>();
        boolean hasIncomplete;
        boolean failed;
        boolean localPreview;
        boolean rewindCoveredWindow;
        Cursor replayNext;
        TimelineController.SavedScrollPosition restored;
        int lastChunkRowCount;
        final Cursor last = new Cursor();
        final Cursor first = new Cursor();
    }

    static final class NewerPage {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final ArrayList<TLGen_User> users = new ArrayList<>();
        final ArrayList<TLGen_Chat> chats = new ArrayList<>();
        final Cursor first = new Cursor();
        boolean hasMore;
        boolean failed;
    }

    static final class WindowPage {
        final ArrayList<TLRPC.Message> messages = new ArrayList<>();
        final ArrayList<TLGen_User> users = new ArrayList<>();
        final ArrayList<TLGen_Chat> chats = new ArrayList<>();
        boolean truncated;
        boolean failed;
    }

    private static final class ChannelSet {
        final ArrayList<long[]> channelRows = new ArrayList<>();
        final ArrayList<TLGen_Chat> channels = new ArrayList<>();
        boolean hasChannels;
        boolean failed;
        final int cacheSession;
        final int baseGen;

        ChannelSet(int cacheSession, int baseGen) {
            this.cacheSession = cacheSession;
            this.baseGen = baseGen;
        }
    }

    synchronized void invalidateChannelCache() {
        channelCacheEpoch.incrementAndGet();
        channelSetCache = null;
    }

    ChannelEnumeration enumerateChannels(TimelineSourceConfig config, int cacheSession, boolean forceRefresh) {
        ChannelSet set;
        int cacheEpoch;
        TimelineSourceConfig.Snapshot snapshot;
        boolean refresh = forceRefresh;
        for (int attempt = 0; ; attempt++) {
            synchronized (this) {
                set = channelSetCache;
                cacheEpoch = channelCacheEpoch.get();
            }
            snapshot = config.snapshot();
            if (refresh || set == null || set.cacheSession != cacheSession || set.baseGen != snapshot.getBaseGeneration()) {
                set = buildChannelSet(snapshot.getCategoryChannels(), cacheSession, snapshot.getBaseGeneration());
                if (!set.failed) {
                    synchronized (this) {
                        if (cacheEpoch == channelCacheEpoch.get()) {
                            channelSetCache = set;
                        }
                    }
                }
            }
            if (set.failed || attempt >= MAX_ENUMERATION_REBUILDS) {
                break;
            }
            synchronized (this) {
                if (cacheEpoch == channelCacheEpoch.get()) {
                    break;
                }
            }
            refresh = true;
        }
        return describeChannels(set, snapshot, cacheEpoch);
    }

    ChannelEnumeration enumerateCachedChannels(Set<Long> dialogs) {
        return describeChannels(buildChannelSet(dialogs, 0, 0), null, 0);
    }

    private ChannelEnumeration describeChannels(ChannelSet set, TimelineSourceConfig.Snapshot snapshot, int cacheEpoch) {
        ChannelEnumeration result = new ChannelEnumeration();
        result.hasChannels = set.hasChannels;
        result.failed = set.failed;
        result.config = snapshot;
        result.configGeneration = snapshot == null ? 0 : snapshot.getGeneration();
        result.cacheEpoch = cacheEpoch;
        result.channels.addAll(set.channels);
        for (int i = 0; i < set.channelRows.size(); i++) {
            long[] row = set.channelRows.get(i);
            if (snapshot != null && !snapshot.isIncluded(row[0])) {
                continue;
            }
            result.included.add(new ChannelSnapshot(row[0], (int) row[1], (int) row[2], (int) row[3]));
        }
        return result;
    }

    synchronized int getChannelCacheEpoch() {
        return channelCacheEpoch.get();
    }

    synchronized boolean isEnumerationCurrent(ChannelEnumeration enumeration) {
        return enumeration != null && enumeration.cacheEpoch == channelCacheEpoch.get();
    }

    private ChannelSet buildChannelSet(Set<Long> dialogs, int cacheSession, int generation) {
        ChannelSet set = new ChannelSet(cacheSession, generation);
        if (dialogs.isEmpty()) return set;
        MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
        ArrayList<long[]> rows = new ArrayList<>();
        ArrayList<Long> chatIds = new ArrayList<>();
        try {
            SQLiteCursor cursor = storage.getDatabase().queryFinalized("SELECT did, inbox_max, unread_count, last_mid, folder_id FROM dialogs WHERE did IN ("
                    + TextUtils.join(",", dialogs) + ")");
            while (cursor.next()) {
                long did = cursor.longValue(0);
                if (!DialogObject.isChatDialog(did)) {
                    continue;
                }
                rows.add(new long[]{did, cursor.intValue(1), cursor.intValue(2), cursor.intValue(3), cursor.intValue(4)});
                chatIds.add(-did);
            }
            cursor.dispose();
        } catch (Exception e) {
            FileLog.e(e);
            set.failed = true;
            return set;
        }
        if (rows.isEmpty()) {
            return set;
        }
        ArrayList<TLGen_Chat> chats = new ArrayList<>();
        try {
            storage.getChatsInternal(TextUtils.join(",", chatIds), chats);
        } catch (Exception e) {
            FileLog.e(e);
            set.failed = true;
            return set;
        }
        LongSparseArray<TLGen_Chat> chatById = new LongSparseArray<>();
        for (int i = 0; i < chats.size(); i++) {
            chatById.put(chats.get(i).id, chats.get(i));
        }
        for (int i = 0; i < rows.size(); i++) {
            long[] row = rows.get(i);
            long did = row[0];
            TLGen_Chat chat = chatById.get(-did);
            if (!TimelineController.isEligibleChannel(chat) || PostAdmission.restricted(
                    org.telegram.messenger.MessagesController.getInstance(currentAccount), chat.restriction_reason)) {
                continue;
            }
            if (row[4] == 1 && app.nimarkogram.messenger.AppConfig.askBiometricsToOpenArchive) {
                continue;
            }
            set.hasChannels = true;
            set.channels.add(chat);
            set.channelRows.add(new long[]{did, row[1], row[2], row[3]});
        }
        return set;
    }

    OlderPage loadLocalViewport(ArrayList<ChannelSnapshot> channels, TimelineController.SavedScrollPosition anchor) {
        OlderPage page = new OlderPage();
        ArrayList<Long> ids = new ArrayList<>(channels.size());
        for (ChannelSnapshot channel : channels) {
            ids.add(channel.dialogId);
            page.unreadStartUnknown.add(channel.dialogId);
        }
        if (ids.isEmpty()) return null;
        try {
            MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
            if (anchor != null && ids.contains(anchor.dialogId)
                    && positionNearAnchor(storage, ids, anchor, page.last)) page.restored = anchor;
            ArrayList<Long> users = new ArrayList<>(), chats = new ArrayList<>();
            page.lastChunkRowCount = loadChunk(storage, ids, 0, page, users, chats);
            if (page.messages.isEmpty() || page.first.isEmpty() || page.last.isEmpty()) return null;
            completeTouchedAlbums(storage, page.messages, users, chats);
            for (long id : ids) if (!chats.contains(-id)) chats.add(-id);
            if (!users.isEmpty()) storage.getUsersInternal(users, page.users);
            if (!chats.isEmpty()) storage.getChatsInternal(TextUtils.join(",", chats), page.chats);
            clusterGroupedMessages(page.messages, false);
            page.localPreview = true;
            return page;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private boolean positionNearAnchor(MessagesStorage storage, ArrayList<Long> ids,
            TimelineController.SavedScrollPosition anchor, Cursor exclusive) throws Exception {
        Cursor at = new Cursor();
        SQLiteCursor row = storage.getDatabase().queryFinalized("SELECT date FROM messages_v2 WHERE uid = "
                + anchor.dialogId + " AND mid = " + anchor.messageId);
        try {
            if (!row.next() || row.intValue(0) <= 0) return false;
            at.set(row.intValue(0), anchor.dialogId, anchor.messageId);
        } finally {
            row.dispose();
        }
        StringBuilder q = new StringBuilder("SELECT date, uid, mid FROM messages_v2 WHERE mid > 0 AND uid IN (")
                .append(TextUtils.join(",", ids)).append(") AND date >= ").append(at.date);
        appendCursorBound(q, at, false, false);
        q.append(" ORDER BY date, uid, mid LIMIT 1 OFFSET ").append(PAGE_SIZE / 2);
        row = storage.getDatabase().queryFinalized(q.toString());
        try {
            if (row.next()) exclusive.set(row.intValue(0), row.longValue(1), row.intValue(2));
        } finally {
            row.dispose();
        }
        return true;
    }

    OlderPage loadOlderPage(ArrayList<ChannelSnapshot> channels, Cursor cursor, HashSet<Long> backfillExhausted) {
        return loadOlderPage(channels, cursor, backfillExhausted, false, null, null);
    }

    OlderPage loadOlderPage(ArrayList<ChannelSnapshot> channels, Cursor cursor, HashSet<Long> backfillExhausted,
            boolean verifyLocalWindow, Cursor replayFrom, Cursor newest) {
        OlderPage page = new OlderPage();
        boolean firstPage = cursor.isEmpty();
        page.last.set(cursor.date, cursor.uid, cursor.mid);
        if (channels.isEmpty()) return page;
        try {
            ArrayList<Long> ids = new ArrayList<>(channels.size());
            for (ChannelSnapshot channel : channels) {
                ids.add(channel.dialogId);
            }
            String idList = TextUtils.join(",", ids);
            MessagesStorage storage = MessagesStorage.getInstance(currentAccount);

            int safeDate = prepareCoverage(storage, channels, idList, backfillExhausted, page);
            boolean replay = verifyLocalWindow && (replayFrom != null || safeDate > 0 && safeDate >= cursor.date
                    || !readCompletedWindow(ids, newest, cursor, page));
            if (replay) {
                if (replayFrom == null) page.last.set(0, 0, 0);
                else page.last.set(replayFrom.date, replayFrom.uid, replayFrom.mid);
            }
            Cursor unreadBoundary = loadUnreadStarts(storage, channels, page);
            if (firstPage) {
                collectUnreadBackfillCandidates(page, unreadBoundary, safeDate);
            } else {
                unreadBoundary = null;
            }

            if (!replay && safeDate == Integer.MAX_VALUE) {
                return page;
            }
            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            int totalRows = 0;
            while (true) {
                int bound = replay && safeDate > 0 && safeDate < Integer.MAX_VALUE ? safeDate + 1 : safeDate;
                page.lastChunkRowCount = bound == Integer.MAX_VALUE ? 0
                        : loadChunk(storage, ids, bound, page, usersToLoad, chatsToLoad);
                totalRows += page.lastChunkRowCount;
                if (page.lastChunkRowCount < PAGE_SIZE || unreadBoundary == null || totalRows >= UNREAD_BOUNDARY_MAX_MESSAGES) {
                    break;
                }
                if (compareDesc(page.last, unreadBoundary) >= 0) {
                    break;
                }
            }
            if (replay && (page.last.isEmpty() || compareDesc(page.last, cursor) < 0)) {
                boolean certifiedToEnd = !page.hasIncomplete && page.lastChunkRowCount < PAGE_SIZE;
                if (!certifiedToEnd) {
                    int certifiedRows = page.lastChunkRowCount;
                    page.replayNext = new Cursor();
                    page.replayNext.set(page.last.date, page.last.uid, page.last.mid);
                    page.last.set(cursor.date, cursor.uid, cursor.mid);
                    int offlineRows = loadChunk(storage, ids, 0, page, usersToLoad, chatsToLoad);
                    page.lastChunkRowCount = Math.max(offlineRows, certifiedRows);
                } else {
                    page.last.set(cursor.date, cursor.uid, cursor.mid);
                }
            }
            completeTouchedAlbums(storage, page.messages, usersToLoad, chatsToLoad);
            for (long did : ids) {
                if (!chatsToLoad.contains(-did)) {
                    chatsToLoad.add(-did);
                }
            }
            if (!usersToLoad.isEmpty()) {
                storage.getUsersInternal(usersToLoad, page.users);
            }
            if (!chatsToLoad.isEmpty()) {
                storage.getChatsInternal(TextUtils.join(",", chatsToLoad), page.chats);
            }
        } catch (Exception e) {
            FileLog.e(e);
            page.failed = true;
        }
        clusterGroupedMessages(page.messages, false);
        return page;
    }

    private static int prepareCoverage(MessagesStorage storage, ArrayList<ChannelSnapshot> channels,
            String idList, HashSet<Long> backfillExhausted, OlderPage page) throws Exception {
        loadChannelCoverage(storage, channels, idList);

        int safeDate = 0;
        for (ChannelSnapshot channel : channels) {
            channel.incomplete = !(channel.localStartReached || backfillExhausted.contains(channel.dialogId));
            if (channel.incomplete) {
                page.hasIncomplete = true;
                safeDate = Math.max(safeDate, channel.depthDate);
                long offsetMid;
                if (channel.hasCached) {
                    offsetMid = channel.depthMid;
                } else {
                    int top = Math.max(channel.holeEnd, channel.topMessage);
                    offsetMid = top > 0 ? top + 1 : 0;
                }
                page.backfillCandidates.add(new long[]{channel.dialogId, offsetMid, channel.depthDate});
            }
        }
        page.backfillCandidates.sort((a, b) -> Long.compare(b[2], a[2]));
        return safeDate;
    }

    OlderPage verifyLocalViewport(ArrayList<ChannelSnapshot> channels, Cursor oldest, Cursor newest, HashSet<Long> exhausted) {
        OlderPage result = new OlderPage();
        try {
            ArrayList<Long> ids = new ArrayList<>(channels.size());
            for (ChannelSnapshot channel : channels) ids.add(channel.dialogId);
            MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
            int safeDate = prepareCoverage(storage, channels, TextUtils.join(",", ids), exhausted, result);
            result.rewindCoveredWindow = safeDate > 0 && safeDate >= oldest.date
                    || !readCompletedWindow(ids, newest, oldest, result);
            loadUnreadStarts(storage, channels, result);
        } catch (Exception e) {
            FileLog.e(e);
            result.failed = true;
        }
        return result;
    }

    private boolean readCompletedWindow(ArrayList<Long> ids, Cursor newest, Cursor oldest, OlderPage result) {
        if (newest == null || newest.isEmpty() || oldest.isEmpty()) return false;
        WindowPage current = loadChannelWindow(ids, newest, oldest, PAGE_SIZE * 2);
        if (current.failed || current.truncated) return false;
        result.messages.addAll(current.messages);
        result.users.addAll(current.users);
        result.chats.addAll(current.chats);
        return true;
    }

    private static String orderPageKeys(boolean older) {
        return older ? " ORDER BY page_date DESC, page_uid DESC, page_mid DESC"
                : " ORDER BY page_date, page_uid, page_mid";
    }

    private static String selectPageKeys(ArrayList<Long> ids, int safeDate, boolean older, int limit) {
        StringBuilder q = new StringBuilder("SELECT page_date, page_uid, page_mid FROM (");
        final String order = older ? " ORDER BY date DESC, mid DESC" : " ORDER BY date, mid";
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) q.append(" UNION ALL ");
            q.append("SELECT * FROM (SELECT date AS page_date, uid AS page_uid, mid AS page_mid")
                    .append(" FROM messages_v2 WHERE uid = ").append(ids.get(i)).append(" AND mid > 0");
            if (safeDate > 0) q.append(" AND date >= ").append(safeDate);
            q.append(order).append(" LIMIT ").append(limit).append(')');
        }
        return q.append(')').append(orderPageKeys(older)).append(" LIMIT ").append(limit).toString();
    }

    private static SQLiteCursor readPage(MessagesStorage storage, ArrayList<Long> ids, int safeDate,
            Cursor cursor, boolean older, int limit) throws Exception {
        if (!cursor.isEmpty()) {
            StringBuilder query = new StringBuilder("SELECT ").append(MessagesStorage.FEED_MESSAGE_ROW_COLUMNS)
                    .append(" FROM messages_v2 WHERE uid IN (").append(TextUtils.join(",", ids)).append(") AND mid > 0");
            if (safeDate > 0) query.append(" AND date >= ").append(safeDate);
            query.append(older ? " AND date <= " : " AND date >= ").append(cursor.date);
            appendCursorBound(query, cursor, older, false);
            query.append(older ? " ORDER BY date DESC, uid DESC, mid DESC" : " ORDER BY date, uid, mid")
                    .append(" LIMIT ").append(limit);
            return storage.getDatabase().queryFinalized(query.toString());
        }
        String keys = selectPageKeys(ids, safeDate, older, limit);
        return storage.getDatabase().queryFinalized("SELECT " + MessagesStorage.FEED_MESSAGE_ROW_COLUMNS
                + " FROM (" + keys + ") CROSS JOIN messages_v2 AS message"
                + " ON message.uid = page_uid AND message.mid = page_mid" + orderPageKeys(older));
    }

    private int loadChunk(MessagesStorage storage, ArrayList<Long> ids, int safeDate, OlderPage page,
            ArrayList<Long> usersToLoad, ArrayList<Long> chatsToLoad) throws Exception {
        int rawCount = 0;
        SQLiteCursor cursor = readPage(storage, ids, safeDate, page.last, true, PAGE_SIZE);
        try {
            while (cursor.next()) {
                rawCount++;
                page.last.set(cursor.intValue(2), cursor.longValue(3), cursor.intValue(1));
                if (page.first.isEmpty()) {
                    page.first.set(page.last.date, page.last.uid, page.last.mid);
                }
                TLRPC.Message message = readMessage(cursor);
                if (message != null) {
                    page.messages.add(message);
                    MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
                }
            }
        } finally {
            cursor.dispose();
        }
        return rawCount;
    }

    static int getEffectiveReadInboxMax(int readInboxMax, int unreadCount, int topMessage) {
        return readInboxMax <= 0 && unreadCount <= 0 ? topMessage : readInboxMax;
    }

    private Cursor loadUnreadStarts(MessagesStorage storage, ArrayList<ChannelSnapshot> channels, OlderPage page) {
        Cursor boundary = null;
        StringBuilder query = new StringBuilder();
        int termCount = 0;
        for (int i = 0; i < channels.size(); i++) {
            ChannelSnapshot channel = channels.get(i);
            int readMax = getEffectiveReadInboxMax(channel.readInboxMax, channel.unreadCount, channel.topMessage);
            if (channel.topMessage > readMax) {
                if (channel.incomplete && (!channel.hasCached || channel.depthMid > readMax + 1)) {
                    page.unreadStartUnknown.add(channel.dialogId);
                } else {
                    if (query.length() > 0) {
                        query.append(" UNION ALL ");
                    }
                    query.append("SELECT uid, mid, date FROM (SELECT uid, mid, date FROM messages_v2 WHERE uid = ")
                            .append(channel.dialogId)
                            .append(" AND mid > ")
                            .append(readMax)
                            .append(" ORDER BY mid ASC LIMIT 1)");
                    termCount++;
                }
            }
            if (termCount > 0 && (termCount == DEPTH_CHANNEL_BATCH_SIZE || i == channels.size() - 1)) {
                SQLiteCursor cursor = null;
                try {
                    cursor = storage.getDatabase().queryFinalized(query.toString());
                    while (cursor.next()) {
                        Cursor start = new Cursor();
                        start.set(cursor.intValue(2), cursor.longValue(0), cursor.intValue(1));
                        page.unreadStarts.put(start.uid, start);
                        if (boundary == null || compareDesc(start, boundary) > 0) {
                            boundary = start;
                        }
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                } finally {
                    if (cursor != null) {
                        cursor.dispose();
                    }
                }
                query.setLength(0);
                termCount = 0;
            }
        }
        return boundary;
    }

    private static void collectUnreadBackfillCandidates(OlderPage page, Cursor unreadBoundary, int safeDate) {
        if (!page.unreadStartUnknown.isEmpty()) {
            for (long[] candidate : page.backfillCandidates) {
                if (page.unreadStartUnknown.contains(candidate[0])) {
                    page.unreadBackfillCandidates.add(candidate);
                }
            }
            return;
        }
        if (unreadBoundary == null || unreadBoundary.date >= safeDate) {
            return;
        }
        for (long[] candidate : page.backfillCandidates) {
            if (candidate[2] > unreadBoundary.date) {
                page.unreadBackfillCandidates.add(candidate);
            }
        }
    }

    private static void appendCursorBound(StringBuilder query, Cursor cursor, boolean older, boolean inclusive) {
        String cmp = older ? "<" : ">";
        query.append(" AND (date ").append(cmp).append(' ').append(cursor.date)
                .append(" OR date = ").append(cursor.date)
                .append(" AND (uid ").append(cmp).append(' ').append(cursor.uid)
                .append(" OR uid = ").append(cursor.uid)
                .append(" AND mid ").append(cmp).append(inclusive ? "= " : " ").append(cursor.mid).append("))");
    }

    private static int compareDesc(Cursor a, Cursor b) {
        if (a.date != b.date) {
            return a.date > b.date ? -1 : 1;
        }
        if (a.uid != b.uid) {
            return a.uid > b.uid ? -1 : 1;
        }
        return -Integer.compare(a.mid, b.mid);
    }

    NewerPage loadNewerPage(ArrayList<ChannelSnapshot> channels, Cursor cursor) {
        NewerPage page = new NewerPage();
        page.first.set(cursor.date, cursor.uid, cursor.mid);
        if (channels.isEmpty()) return page;
        try {
            ArrayList<Long> ids = new ArrayList<>(channels.size());
            for (ChannelSnapshot channel : channels) {
                ids.add(channel.dialogId);
            }
            MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            SQLiteCursor sqlCursor = readPage(storage, ids, 0, cursor, false, NEWER_LIMIT);
            int rawRowCount = 0;
            try {
                while (sqlCursor.next()) {
                    rawRowCount++;
                    page.first.set(sqlCursor.intValue(2), sqlCursor.longValue(3), sqlCursor.intValue(1));
                    TLRPC.Message message = readMessage(sqlCursor);
                    if (message != null) {
                        page.messages.add(message);
                        MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
                    }
                }
            } finally {
                sqlCursor.dispose();
            }
            page.hasMore = rawRowCount == NEWER_LIMIT;
            completeTouchedAlbums(storage, page.messages, usersToLoad, chatsToLoad);
            if (!usersToLoad.isEmpty()) {
                storage.getUsersInternal(usersToLoad, page.users);
            }
            if (!chatsToLoad.isEmpty()) {
                storage.getChatsInternal(TextUtils.join(",", chatsToLoad), page.chats);
            }
        } catch (Exception e) {
            FileLog.e(e);
            page.failed = true;
        }
        clusterGroupedMessages(page.messages, true);
        return page;
    }

    WindowPage loadChannelWindow(ArrayList<Long> dialogIds, Cursor newest, Cursor oldest) {
        return loadChannelWindow(dialogIds, newest, oldest, WINDOW_LIMIT);
    }

    private WindowPage loadChannelWindow(ArrayList<Long> dialogIds, Cursor newest, Cursor oldest, int limit) {
        WindowPage page = new WindowPage();
        if (dialogIds.isEmpty() || newest.isEmpty() || oldest.isEmpty()) {
            return page;
        }
        try {
            MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            StringBuilder query = new StringBuilder("SELECT " + MessagesStorage.FEED_MESSAGE_ROW_COLUMNS + " FROM messages_v2 WHERE uid IN (");
            query.append(TextUtils.join(",", dialogIds)).append(") AND mid > 0");
            appendCursorBound(query, newest, true, true);
            appendCursorBound(query, oldest, false, true);
            query.append(" ORDER BY date DESC, uid DESC, mid DESC LIMIT ").append(limit + 1);
            int rawCount = 0;
            SQLiteCursor cursor = storage.getDatabase().queryFinalized(query.toString());
            while (cursor.next()) {
                rawCount++;
                if (rawCount > limit) {
                    page.truncated = true;
                    break;
                }
                TLRPC.Message message = readMessage(cursor);
                if (message != null) {
                    page.messages.add(message);
                    MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, null);
                }
            }
            cursor.dispose();
            if (!page.truncated) completeTouchedAlbums(storage, page.messages, usersToLoad, chatsToLoad);
            if (!usersToLoad.isEmpty()) {
                storage.getUsersInternal(usersToLoad, page.users);
            }
            if (!chatsToLoad.isEmpty()) {
                storage.getChatsInternal(TextUtils.join(",", chatsToLoad), page.chats);
            }
        } catch (Exception e) {
            FileLog.e(e);
            page.failed = true;
            page.messages.clear();
            page.users.clear();
            page.chats.clear();
        }
        clusterGroupedMessages(page.messages, false);
        return page;
    }

    private void completeTouchedAlbums(MessagesStorage storage, ArrayList<TLRPC.Message> messages,
            ArrayList<Long> usersToLoad, ArrayList<Long> chatsToLoad) throws Exception {
        HashMap<Album, HashSet<Integer>> members = new HashMap<>();
        for (TLRPC.Message row : messages) {
            if (row.grouped_id != 0) members.computeIfAbsent(new Album(row.dialog_id, row.grouped_id), key -> new HashSet<>()).add(row.id);
        }
        ArrayList<Album> pending = new ArrayList<>();
        for (java.util.Map.Entry<Album, HashSet<Integer>> entry : members.entrySet()) {
            if (entry.getValue().size() < MAX_ALBUM_MEMBERS) pending.add(entry.getKey());
        }
        for (int start = 0; start < pending.size(); start += ALBUMS_PER_QUERY) {
            int end = Math.min(pending.size(), start + ALBUMS_PER_QUERY);
            HashMap<Long, AlbumLookup> groupsByDialog = new HashMap<>();
            for (int i = start; i < end; i++) {
                Album album = pending.get(i);
                AlbumLookup lookup = groupsByDialog.computeIfAbsent(album.dialogId, key -> new AlbumLookup());
                lookup.groups.add(album.groupId);
                lookup.loadedIds.addAll(members.get(album));
            }
            SQLiteCursor cursor = storage.getDatabase().queryFinalized(selectAlbumRows(groupsByDialog));
            try {
                while (cursor.next()) {
                    final long groupId = cursor.longValue(ALBUM_GROUP_ID_COLUMN);
                    HashSet<Integer> known = members.get(new Album(cursor.longValue(3), groupId));
                    if (known == null || known.size() >= MAX_ALBUM_MEMBERS || known.contains(cursor.intValue(1))) continue;
                    TLRPC.Message row = readMessage(cursor);
                    if (row == null || row.grouped_id != groupId || !known.add(row.id)) continue;
                    messages.add(row);
                    MessagesStorage.addUsersAndChatsFromMessage(row, usersToLoad, chatsToLoad, null);
                }
            } finally {
                cursor.dispose();
            }
        }
    }

    private static final class AlbumLookup {
        final ArrayList<Long> groups = new ArrayList<>();
        final ArrayList<Integer> loadedIds = new ArrayList<>();
    }

    private static String selectAlbumRows(HashMap<Long, AlbumLookup> groupsByDialog) {
        StringBuilder criteria = new StringBuilder();
        for (java.util.Map.Entry<Long, AlbumLookup> channel : groupsByDialog.entrySet()) {
            if (criteria.length() > 0) criteria.append(" OR ");
            AlbumLookup lookup = channel.getValue();
            criteria.append("(uid = ").append(channel.getKey()).append(" AND group_id IN (")
                    .append(TextUtils.join(",", lookup.groups)).append(") AND mid NOT IN (")
                    .append(TextUtils.join(",", lookup.loadedIds)).append("))");
        }
        return "WITH album_keys AS MATERIALIZED (SELECT uid AS album_uid, mid AS album_mid FROM messages_v2"
                + " WHERE mid > 0 AND (" + criteria + ")) SELECT " + MessagesStorage.FEED_MESSAGE_ROW_COLUMNS
                + ", group_id FROM album_keys CROSS JOIN messages_v2 AS message"
                + " ON message.uid = album_uid AND message.mid = album_mid ORDER BY date DESC, uid DESC, mid DESC";
    }

    private TLRPC.Message readMessage(SQLiteCursor cursor) throws Exception {
        NativeByteBuffer data = cursor.byteBufferValue(0);
        if (data == null) {
            return null;
        }
        final TLRPC.Message message;
        try {
            message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
            if (message == null) return null;
            message.readAttachPath(data, UserConfig.getInstance(currentAccount).clientUserId);
        } finally {
            data.reuse();
        }
        if (message instanceof TLRPC.TL_messageEmpty || message.action != null) {
            return null;
        }
        if (message.peer_id == null || message.peer_id.channel_id != -cursor.longValue(3)
                || message.id != cursor.intValue(1)) return null;
        message.id = cursor.intValue(1);
        message.date = cursor.intValue(2);
        message.dialog_id = cursor.longValue(3);
        MessagesStorage.restoreFeedMessageRowMetadata(cursor, message);
        return message;
    }

    boolean coversEditedWindow(ArrayList<ChannelSnapshot> included, ArrayList<Long> fillIds, Cursor oldest) {
        if (fillIds.isEmpty()) return true;
        ArrayList<ChannelSnapshot> added = new ArrayList<>();
        for (ChannelSnapshot channel : included) {
            if (fillIds.contains(channel.dialogId)) added.add(channel);
        }
        try {
            loadChannelCoverage(MessagesStorage.getInstance(currentAccount), added, TextUtils.join(",", fillIds));
            for (ChannelSnapshot channel : added) {
                if (!channel.localStartReached && (!channel.hasCached || channel.depthDate >= oldest.date)) return false;
            }
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private static void loadChannelCoverage(MessagesStorage storage, ArrayList<ChannelSnapshot> channels,
                                            String idList) throws Exception {
        HashMap<Long, Integer> holes = new HashMap<>();
        SQLiteCursor holesCursor = storage.getDatabase().queryFinalized(
                "SELECT uid, max(CASE WHEN start = 1 AND end = 1 THEN 0 ELSE end END) FROM messages_holes WHERE uid IN ("
                        + idList + ") GROUP BY uid");
        try {
            while (holesCursor.next()) {
                holes.put(holesCursor.longValue(0), holesCursor.intValue(1));
            }
        } finally {
            holesCursor.dispose();
        }
        for (ChannelSnapshot channel : channels) {
            Integer hole = holes.get(channel.dialogId);
            channel.hasStartMarker = hole != null && hole == 0;
            channel.hasHole = hole != null && hole > 0;
            channel.holeEnd = channel.hasHole ? hole : 0;
        }
        loadChannelDepths(storage, channels);
    }

    private static void loadChannelDepths(MessagesStorage storage, ArrayList<ChannelSnapshot> channels) throws Exception {
        LongSparseArray<ChannelSnapshot> channelByDialogId = new LongSparseArray<>(channels.size());
        for (int i = 0; i < channels.size(); i++) {
            ChannelSnapshot channel = channels.get(i);
            channel.depthMid = 0;
            channel.depthDate = Integer.MAX_VALUE;
            channel.hasCached = false;
            channel.localStartReached = false;
            channelByDialogId.put(channel.dialogId, channel);
        }
        for (int start = 0; start < channels.size(); start += DEPTH_CHANNEL_BATCH_SIZE) {
            int end = Math.min(start + DEPTH_CHANNEL_BATCH_SIZE, channels.size());
            StringBuilder query = new StringBuilder();
            for (int i = start; i < end; i++) {
                if (query.length() > 0) {
                    query.append(" UNION ALL ");
                }
                ChannelSnapshot channel = channels.get(i);
                int bound = Math.max(channel.holeEnd, 1);
                query.append("SELECT uid, mid, date FROM (SELECT uid, mid, date FROM messages_v2 WHERE uid = ")
                        .append(channel.dialogId)
                        .append(" AND mid >= ")
                        .append(bound)
                        .append(" ORDER BY date ASC, mid ASC LIMIT 1)");
            }
            SQLiteCursor cursor = storage.getDatabase().queryFinalized(query.toString());
            try {
                while (cursor.next()) {
                    ChannelSnapshot channel = channelByDialogId.get(cursor.longValue(0));
                    if (channel == null) {
                        continue;
                    }
                    channel.depthMid = cursor.intValue(1);
                    channel.depthDate = cursor.intValue(2);
                    channel.hasCached = true;
                }
            } finally {
                cursor.dispose();
            }
        }
        for (int i = 0; i < channels.size(); i++) {
            ChannelSnapshot channel = channels.get(i);
            channel.localStartReached = !channel.hasHole && (channel.hasCached || channel.hasStartMarker);
        }
    }

    private record Album(long dialogId, long groupId) {}

    private static void clusterGroupedMessages(ArrayList<TLRPC.Message> list, boolean ascending) {
        if (list.size() < 2) {
            return;
        }
        HashMap<Album, ArrayList<TLRPC.Message>> groups = new HashMap<>();
        boolean anyMultiMemberGroup = false;
        for (int i = 0; i < list.size(); i++) {
            long groupedId = list.get(i).grouped_id;
            if (groupedId == 0) {
                continue;
            }
            Album key = new Album(list.get(i).dialog_id, groupedId);
            ArrayList<TLRPC.Message> members = groups.get(key);
            if (members == null) {
                members = new ArrayList<>();
                groups.put(key, members);
            } else {
                anyMultiMemberGroup = true;
            }
            members.add(list.get(i));
        }
        if (!anyMultiMemberGroup) {
            return;
        }
        final int direction = ascending ? 1 : -1;
        list.sort((a, b) -> direction * TimelineStore.compareTimeline(a.date, a.dialog_id, a.id, b.date, b.dialog_id, b.id));
        for (ArrayList<TLRPC.Message> members : groups.values()) {
            members.sort((a, b) -> direction * Integer.compare(a.id, b.id));
        }
        ArrayList<TLRPC.Message> ordered = new ArrayList<>(list.size());
        HashSet<Album> emitted = new HashSet<>();
        for (int i = 0; i < list.size(); i++) {
            TLRPC.Message message = list.get(i);
            long groupedId = message.grouped_id;
            if (groupedId == 0) {
                ordered.add(message);
            } else {
                Album key = new Album(message.dialog_id, groupedId);
                if (emitted.add(key)) ordered.addAll(groups.get(key));
            }
        }
        list.clear();
        list.addAll(ordered);
    }
}
