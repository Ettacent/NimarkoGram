/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils;

import org.telegram.tlgen.*;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

import java.util.ArrayList;
import java.util.HashSet;

import app.nimarkogram.messenger.AppConfig;

public final class LocalEmoji {

    private LocalEmoji() {}

    private static final String PREFIX = "tg://emoji?id=";
    public static boolean isLocalEmojiLink(CharSequence text, TLRPC.MessageEntity entity) {
        if (text == null || !(entity instanceof TLRPC.TL_messageEntityTextUrl)
                || entity.url == null || !entity.url.startsWith(PREFIX)) return false;
        try {
            Long.parseLong(entity.url.substring(PREFIX.length()));
            int off = entity.offset, len = entity.length;
            if (off < 0 || len <= 0 || off > text.length() || len > text.length() - off) return false;
            int[] emojiOnly = new int[1];
            ArrayList<Emoji.EmojiSpanRange> emojis =
                    Emoji.parseEmojis(text.subSequence(off, off + len).toString(), emojiOnly);
            return emojiOnly[0] > 0 && emojis.size() == 1;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    public static boolean canUse(int account) {
        try {
            return AppConfig.localPremiumEmojis
                    && !UserConfig.getInstance(account).isPremium();
        } catch (Throwable t) {
            return false;
        }
    }

    public static void replaceCustomEmojis(int account, long dialogId,
                                           ArrayList<TLRPC.MessageEntity> entities) {
        replaceCustomEmojis(account, dialogId, entities, false);
    }

    public static void replaceCustomEmojis(int account, long dialogId,
                                           ArrayList<TLRPC.MessageEntity> entities, boolean force) {
        if ((!canUse(account) && !force) || entities == null || entities.isEmpty()) {
            return;
        }
        try {
            if (!force && dialogId > 0 && dialogId == UserConfig.getInstance(account).getClientUserId()) {
                return;
            }
        } catch (Throwable ignored) {}

        HashSet<Long> groupSetIds = new HashSet<>();
        try {
            if (!force && dialogId < 0) {
                TLGen_ChatFull chatFull = MessagesController.getInstance(account).getChatFull(-dialogId);
                if (chatFull != null && chatFull.emojiset != null) {
                    TLRPC.TL_messages_stickerSet set =
                            MediaDataController.getInstance(account).getGroupStickerSetById(chatFull.emojiset);
                    if (set != null && set.documents != null) {
                        for (TLRPC.Document d : set.documents) {
                            if (d != null) groupSetIds.add(d.id);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        HashSet<String> links = null;
        for (TLRPC.MessageEntity entity : entities) {
            if (entity instanceof TLRPC.TL_messageEntityTextUrl && entity.url != null && entity.url.startsWith(PREFIX)) {
                if (links == null) links = new HashSet<>();
                links.add(linkKey(entity, entity.url));
            }
        }
        for (int i = 0; i < entities.size(); i++) {
            TLRPC.MessageEntity e = entities.get(i);
            if (e instanceof TLRPC.TL_messageEntityCustomEmoji) {
                TLRPC.TL_messageEntityCustomEmoji ce = (TLRPC.TL_messageEntityCustomEmoji) e;
                if (force && !ce.local) continue;
                if (groupSetIds.contains(ce.document_id)) continue;
                if (!force) {
                    TLRPC.Document document = ce.document;
                    if (document == null || document.id != ce.document_id) {
                        document = AnimatedEmojiDrawable.findDocument(account, ce.document_id);
                    }
                    if (MessageObject.isFreeEmoji(document)) continue;
                }
                TLRPC.TL_messageEntityTextUrl url = new TLRPC.TL_messageEntityTextUrl();
                url.offset = ce.offset;
                url.length = ce.length;
                url.url = PREFIX + ce.document_id;
                if (ce.local && links != null && links.contains(linkKey(ce, url.url))) {
                    entities.remove(i--);
                } else {
                    entities.set(i, url);
                }
            }
        }
    }

    public static void removeDisplayCopies(CharSequence text, ArrayList<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.size() < 2) return;
        HashSet<String> links = null;
        for (TLRPC.MessageEntity e : entities) {
            if (!isLocalEmojiLink(text, e)) continue;
            if (links == null) links = new HashSet<>();
            links.add(linkKey(e, PREFIX + Long.parseLong(e.url.substring(PREFIX.length()))));
        }
        if (links == null) return;
        for (int i = entities.size() - 1; i >= 0; i--) {
            if (entities.get(i) instanceof TLRPC.TL_messageEntityCustomEmoji ce
                    && links.contains(linkKey(ce, PREFIX + ce.document_id))) {
                entities.remove(i);
            }
        }
    }

    private static String linkKey(TLRPC.MessageEntity e, String url) {
        return e.offset + ":" + e.length + ":" + url;
    }

    public static boolean parseCustomEmojis(CharSequence text,
                                            ArrayList<TLRPC.MessageEntity> entities, long msgId) {
        if (text == null || entities == null || entities.isEmpty()) {
            return false;
        }
        HashSet<String> local = null;
        boolean changed = false;
        for (int i = 0; i < entities.size(); i++) {
            if (entities.get(i) instanceof TLRPC.TL_messageEntityCustomEmoji ce && (ce.local || msgId <= 0)) {
                if (local == null) local = new HashSet<>();
                if (!local.add(linkKey(ce, PREFIX + ce.document_id)) && msgId <= 0) {
                    entities.remove(i--);
                    changed = true;
                }
            }
        }

        for (int i = 0; i < entities.size(); i++) {
            TLRPC.MessageEntity url = entities.get(i);
            if (!isLocalEmojiLink(text, url)) continue;
            long docId = Long.parseLong(url.url.substring(PREFIX.length()));
            String key = linkKey(url, PREFIX + docId);
            if (local != null && local.contains(key)) {
                if (msgId > 0) {
                    entities.remove(i--);
                    changed = true;
                }
                continue;
            }
            TLRPC.TL_messageEntityCustomEmoji ce = new TLRPC.TL_messageEntityCustomEmoji();
            ce.document_id = docId;
            ce.offset = url.offset;
            ce.length = url.length;
            ce.local = true;
            if (msgId > 0) {
                entities.set(i, ce);
            } else {
                entities.add(i++, ce);
            }
            if (local == null) local = new HashSet<>();
            local.add(key);
            changed = true;
        }
        return changed;
    }
}
