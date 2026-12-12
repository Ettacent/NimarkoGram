// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import app.nimarkogram.messenger.feed.PostAdmission;

final class FeedData {
    static final class Subscription {
        final TLRPC.Chat chat;
        final boolean archived;

        Subscription(TLRPC.Chat chat, boolean archived) {
            this.chat = chat;
            this.archived = archived;
        }
    }

    interface CatalogCallback {
        void loaded(Map<Long, Subscription> chats, boolean failed);
    }

    private FeedData() {}

    static boolean loadCatalog(MessagesStorage storage, Collection<Long> selected, CatalogCallback callback) {
        StringBuilder query = new StringBuilder(
                "SELECT c.data, d.folder_id FROM dialogs d JOIN chats c ON c.uid = -d.did WHERE d.did < 0");
        if (selected != null) {
            query.append(" AND d.did IN (0");
            for (long peer : selected) {
                query.append(',').append(-peer);
            }
            query.append(')');
        }
        String sql = query.toString();
        return storage.getStorageQueue().postRunnable(() -> {
            Map<Long, Subscription> chats = new HashMap<>();
            boolean failed = false;
            SQLiteCursor cursor = null;
            try {
                cursor = storage.getDatabase().queryFinalized(sql);
                while (cursor.next()) {
                    NativeByteBuffer data = cursor.byteBufferValue(0);
                    if (data == null) {
                        continue;
                    }
                    try {
                        TLRPC.Chat chat = TLRPC.Chat.TLdeserialize(data, data.readInt32(false), false);
                        if (isBroadcast(chat)) {
                            chats.put(chat.id, new Subscription(chat, cursor.intValue(1) == 1));
                        }
                    } finally {
                        data.reuse();
                    }
                }
            } catch (Exception ignored) {
                failed = true;
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                }
            }
            boolean error = failed;
            AndroidUtilities.runOnUIThread(() -> callback.loaded(chats, error));
        });
    }

    static void mergeLiveDialogs(Map<Long, Subscription> chats, MessagesController controller,
                                 Collection<Long> selected) {
        for (TLRPC.Dialog dialog : controller.getAllDialogs()) {
            if (DialogObject.isChatDialog(dialog.id) && !controller.isPromoDialog(dialog.id, true)
                    && (selected == null || selected.contains(-dialog.id))) {
                TLRPC.Chat chat = controller.getChat(-dialog.id);
                if (isBroadcast(chat)) {
                    chats.put(chat.id, new Subscription(chat, dialog.folder_id == 1));
                }
            }
        }
        for (Map.Entry<Long, Subscription> entry : chats.entrySet()) {
            TLRPC.Chat live = controller.getChat(entry.getKey());
            Subscription cached = entry.getValue();
            if (live != null && !live.min && live != cached.chat) {
                entry.setValue(new Subscription(live, cached.archived));
            }
        }
    }

    private static boolean isBroadcast(TLRPC.Chat chat) {
        return chat != null && !chat.min && chat.broadcast && ChatObject.isChannelAndNotMegaGroup(chat)
                && !chat.monoforum && chat.access_hash != 0;
    }

    static boolean eligible(MessagesController controller, int account, TLRPC.Chat chat, boolean archived) {
        return canUseCachedChat(controller, chat) && PostAdmission.channel(account, chat, archived);
    }

    private static boolean canUseCachedChat(MessagesController controller, TLRPC.Chat chat) {
        if (chat == null) return false;
        TLRPC.Chat live = controller.getChat(chat.id);
        return live == null || live == chat || (!live.left && !ChatObject.isKickedFromChat(live)
                && !live.noforwards && !live.restricted && !PostAdmission.restricted(controller, live.restriction_reason));
    }

    static void putCachedChats(MessagesController controller, java.util.ArrayList<TLRPC.Chat> chats) {
        if (chats == null) return;
        for (TLRPC.Chat chat : chats) {
            if (canUseCachedChat(controller, chat)) controller.putChat(chat, true);
        }
    }

    static boolean mayAffectChannels(Object[] args) {
        if (args.length == 0 || !(args[0] instanceof Integer)) {
            return true;
        }
        int mask = (Integer) args[0];
        return mask == 0 || (mask & (MessagesController.UPDATE_MASK_CHAT | MessagesController.UPDATE_MASK_CHAT_NAME
                | MessagesController.UPDATE_MASK_CHAT_MEMBERS)) != 0;
    }

}
