// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.chats.ChatsPasswordHelper;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;

public final class PostAdmission {
    private PostAdmission() {}

    private static final java.util.Map<TLRPC.Message, TLRPC.TL_messageReplyHeader> replyNavigation =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    public static TLRPC.MessageReplyHeader navigationReplyHeader(TLRPC.Message message) {
        TLRPC.MessageReplyHeader original = replyNavigation.get(message);
        TLRPC.MessageReplyHeader pointer = message.reply_to;
        if (original == null || pointer == null || original.reply_to_msg_id != pointer.reply_to_msg_id
                || org.telegram.messenger.DialogObject.getPeerDialogId(original.reply_to_peer_id)
                        != org.telegram.messenger.DialogObject.getPeerDialogId(pointer.reply_to_peer_id)) return pointer;
        return original;
    }

    public static boolean channel(int account, TLGen_Chat chat, boolean archived) {
        MessagesController mc = MessagesController.getInstance(account);
        return TimelineController.isEligibleChannel(chat) && !app.nimarkogram.messenger.feed.NativeFeedSources.isServerDenied(account, -chat.id)
                && (!archived || !AppConfig.askBiometricsToOpenArchive)
                && !mc.isPromoDialog(-chat.id, true) && !mc.isUntrustedDialog(-chat.id)
                && !ChatsPasswordHelper.isChatLocked(account, -chat.id)
                && !mc.isChatNoForwards(chat) && !restricted(mc, chat.restriction_reason);
    }

    static boolean allows(int account, TLRPC.Message raw, long did) {
        MessagesController mc = MessagesController.getInstance(account);
        TLGen_Dialog dialog = mc.dialogs_dict.get(did);
        if (!TimelineSourceConfig.getInstance(account).isShownInFeed(did)
                || !channel(account, mc.getChat(-did), dialog != null && dialog.folder_id == 1)
                || dialog == null && AppConfig.askBiometricsToOpenArchive) return false;
        return allowsPost(mc, raw, did);
    }

    static boolean allowsPost(MessagesController mc, TLRPC.Message raw, long did) {
        if (did >= 0 || !(raw instanceof TLRPC.TL_message) || raw instanceof TLRPC.TL_message_secret
                || raw instanceof TLRPC.TL_message_secret_layer72 || raw.action != null || !raw.post
                || raw.id <= 0 || raw.date <= 0 || !(raw.peer_id instanceof TLGen_Peer_peerChannel)
                || raw.peer_id.channel_id != -did || raw.peer_id.user_id != 0 || raw.peer_id.chat_id != 0
                || raw.dialog_id != 0 && raw.dialog_id != did || raw.noforwards || restricted(mc, raw.restriction_reason)
                || raw.destroyTime != 0 || raw.destroyTimeMillis != 0 || raw.ttl != 0 || raw.ttl_period != 0
                || raw.expire_date != 0 || raw.video_processing_pending || MessageObject.isEphemeral(raw)
                || MessageObject.isQuickReply(raw) || raw.quick_reply_shortcut_id != 0
                || raw.paid_message_stars > 0 || raw.paid_suggested_post_stars || raw.paid_suggested_post_ton
                || raw.entities != null && (raw.entities.size() > 1024 || raw.entities.contains(null))) return false;
        TLRPC.MessageMedia media = raw.media;
        if (media instanceof TLRPC.TL_messageMediaStory || media instanceof TLRPC.TL_messageMediaStory_layer162) return false;
        if (media instanceof TLRPC.TL_messageMediaGame && (media.game == null || media.game.title == null)
                || media instanceof TLRPC.TL_messageMediaToDo todo && (todo.todo == null || todo.todo.title == null)) return false;
        return media == null || media.ttl_seconds == 0 && !(media instanceof TLRPC.TL_messageMediaPaidMedia)
                && media.extended_media != null && media.extended_media.isEmpty()
                && !(media.photo instanceof TLRPC.TL_photoEmpty) && !(media.document instanceof TLRPC.TL_documentEmpty)
                && !encrypted(media.document) && (media.photo == null || !unsafeSizes(media.photo.sizes))
                && (media.document == null || !unsafeSizes(media.document.thumbs))
                && (!hasVideoExtras(media) || safeVideoExtras(media));
    }

    static void prepareReply(int account, TLRPC.Message message) {
        message.replyMessage = null;
        message.replyStory = null;
        TLRPC.MessageReplyHeader header = message.reply_to;
        if (header == null) return;
        long target = header.reply_to_peer_id == null ? message.dialog_id :
                org.telegram.messenger.DialogObject.getPeerDialogId(header.reply_to_peer_id);
        if (!(header instanceof TLRPC.TL_messageReplyHeader) || header.reply_to_msg_id <= 0
                || !TimelineController.getInstance(account).canNavigateReplyPost(target, header.reply_to_msg_id)) {
            replyNavigation.remove(message);
            message.reply_to = null;
            message.flags &= ~TLRPC.MESSAGE_FLAG_REPLY;
            return;
        }
        TLRPC.TL_messageReplyHeader pointer = new TLRPC.TL_messageReplyHeader();
        pointer.flags = 16;
        pointer.reply_to_msg_id = header.reply_to_msg_id;
        if (header.reply_to_peer_id != null) {
            pointer.flags |= 1;
            pointer.reply_to_peer_id = header.reply_to_peer_id;
        }
        boolean task = (header.flags & 2048) != 0;
        boolean option = header.poll_option != null && header.poll_option.length <= 256;
        boolean quote = header.quote && header.quote_text != null && header.quote_text.length() <= 4096;
        if (task || option || quote) {
            TLRPC.TL_messageReplyHeader navigation = new TLRPC.TL_messageReplyHeader();
            navigation.flags = pointer.flags | (header.flags & (1024 | 2048));
            navigation.reply_to_msg_id = pointer.reply_to_msg_id;
            navigation.reply_to_peer_id = pointer.reply_to_peer_id;
            navigation.todo_item_id = header.todo_item_id;
            navigation.poll_option = option ? header.poll_option.clone() : null;
            navigation.quote = quote;
            navigation.quote_text = quote ? header.quote_text : null;
            navigation.quote_offset = header.quote_offset;
            replyNavigation.put(message, navigation);
        }
        message.reply_to = pointer;
    }

    static boolean visible(MessageObject row) {
        return !row.isSponsored() && !row.isRestrictedMessage && (!AppConfig.isEnableMsgFilters() || !row.shouldBlockMessage());
    }

    static boolean restricted(MessagesController controller, ArrayList<TLGen_RestrictionReason> reasons) {
        if (reasons == null) return true;
        for (TLGen_RestrictionReason reason : reasons) {
            if (reason == null || "sensitive".equals(reason.reason)) return true;
        }
        return controller.getRestrictionReason(reasons) != null;
    }

    private static boolean encrypted(TLRPC.Document doc) {
        return doc != null && (doc.key != null || doc.iv != null || doc instanceof TLRPC.TL_documentEncrypted
                || doc instanceof TLRPC.TL_documentEncrypted_old);
    }

    static boolean unsafeSizes(ArrayList<TLRPC.PhotoSize> sizes) {
        if (sizes == null || sizes.size() > 32) return true;
        for (TLRPC.PhotoSize size : sizes) {
            if (size == null) continue;
            TLRPC.FileLocation loc = size.location;
            if (loc != null && (loc.key != null || loc.iv != null || loc instanceof TLRPC.TL_fileEncryptedLocation)) return true;
        }
        return false;
    }

    static boolean hasVideoExtras(TLRPC.MessageMedia media) {
        return media.live_photo || media instanceof TLRPC.TL_messageMediaPhoto && media.document != null
                || media.video_cover != null || media.alt_documents == null || !media.alt_documents.isEmpty();
    }

    private static boolean videoDocument(TLRPC.Document d) {
        return d instanceof TLRPC.TL_document && !(d instanceof TLRPC.TL_documentEncrypted_old)
                && d.id != 0 && d.key == null && d.iv == null && d.attributes != null && d.attributes.size() <= 32
                && !d.attributes.contains(null) && !unsafeSizes(d.thumbs)
                && d.video_thumbs != null && d.video_thumbs.isEmpty();
    }

    private static boolean still(TLRPC.Photo photo) {
        if (!(photo instanceof TLRPC.TL_photo) || photo.id == 0 || unsafeSizes(photo.sizes)
                || photo.video_sizes == null || !photo.video_sizes.isEmpty()) return false;
        for (TLRPC.PhotoSize size : photo.sizes) {
            if ((size instanceof TLRPC.TL_photoSize || size instanceof TLRPC.TL_photoCachedSize
                    || size instanceof TLRPC.TL_photoSizeProgressive) && size.w > 0 && size.h > 0
                    && size.location != null && !(size.location instanceof TLRPC.TL_fileLocationUnavailable)) return true;
        }
        return false;
    }

    static boolean safeVideoExtras(TLRPC.MessageMedia media) {
        if (media.webpage != null || !videoDocument(media.document) || !MessageObject.isVideoDocument(media.document)
                || media.alt_documents == null || media.alt_documents.size() > 16) return false;
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return media.live_photo && still(media.photo) && media.video_cover == null && media.alt_documents.isEmpty();
        }
        if (!(media instanceof TLRPC.TL_messageMediaDocument) || media.video_cover != null && !still(media.video_cover)
                || media.live_photo && media.video_cover == null) return false;
        for (TLRPC.Document alt : media.alt_documents) {
            if (!videoDocument(alt) || !(MessageObject.isVideoDocument(alt)
                    || "application/x-mpegurl".equals(alt.mime_type)
                    || "application/x-tgstoryboard".equals(alt.mime_type)
                    || "application/x-tgstoryboardmap".equals(alt.mime_type))) return false;
        }
        return true;
    }

}
