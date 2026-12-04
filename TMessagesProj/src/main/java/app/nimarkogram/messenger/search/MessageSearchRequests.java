/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.search;

import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tgnet.TLRPC;

import java.util.function.BooleanSupplier;

public final class MessageSearchRequests {
    public static final int PAGE_LIMIT = 21;
    public static final int EMPTY_HISTORY_FOLLOWUPS = 2;

    private MessageSearchRequests() {}

    public static TLRPC.TL_messages_search search(TLRPC.InputPeer peer, String query,
            TLRPC.MessagesFilter filter, MessageSearchDateRange dates, TLRPC.InputPeer from, int offset, int limit) {
        TLRPC.TL_messages_search request = new TLRPC.TL_messages_search();
        request.peer = peer;
        request.q = query;
        request.filter = filter;
        request.min_date = dates.getMinDate();
        request.max_date = dates.getMaxDate();
        request.offset_id = offset;
        request.limit = limit;
        if (from != null) {
            request.from_id = from;
            request.flags |= 1;
        }
        return request;
    }

    public static TLRPC.TL_messages_getHistory history(TLRPC.InputPeer peer, int offset, int date,
            int addOffset, int limit) {
        TLRPC.TL_messages_getHistory request = new TLRPC.TL_messages_getHistory();
        request.peer = peer;
        request.offset_id = offset;
        request.offset_date = date;
        request.add_offset = addOffset;
        request.limit = limit;
        return request;
    }

    public static int consumed(int rawCount, int limit, boolean history) {
        return history ? rawCount : Math.min(rawCount, limit - 1);
    }

    public static boolean endReached(int rawCount, int limit, boolean dateFloor, boolean stalled) {
        return !stalled && (rawCount < limit || dateFloor);
    }

    public static boolean canContinueEmptyDateHistory(boolean emptyHistoryPage, boolean stalled, boolean endReached) {
        return emptyHistoryPage && !stalled && !endReached;
    }

    public static boolean cachePagePeers(int account, TLRPC.messages_Messages page, BooleanSupplier current) {
        if (!current.getAsBoolean()) return false;
        if (page.users.isEmpty() && page.chats.isEmpty()) return true;
        MessagesStorage.getInstance(account).putUsersAndChats(page.users, page.chats, true, true);
        if (!current.getAsBoolean()) return false;
        MessagesController controller = MessagesController.getInstance(account);
        controller.putUsers(page.users, false);
        if (!current.getAsBoolean()) return false;
        controller.putChats(page.chats, false);
        return current.getAsBoolean();
    }
}
