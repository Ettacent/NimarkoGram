// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.ui.Cells.Messages.ChatItemType;
import org.telegram.tlgen.*;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.Calendar;

public final class TimelinePosts {

    private TimelinePosts() {
    }

    public static boolean admits(int account, long did, MessageObject row) {
        return row != null && !row.deleted && !row.deletedByThanos
                && row.currentAccount == account && row.getDialogId() == did
                && PostAdmission.allows(account, row.messageOwner, did) && PostAdmission.visible(row);
    }

    public static boolean canRetainTransitionPost(int account, MessageObject row) {
        if (row == null || row.currentAccount != account || row.deleted || row.deletedByThanos || row.messageOwner == null) return false;
        long dialogId = row.getDialogId();
        if (dialogId >= 0) return false;
        MessagesController controller = MessagesController.getInstance(account);
        TLGen_Dialog dialog = controller.getDialog(dialogId);
        if (dialog == null && app.nimarkogram.messenger.AppConfig.askBiometricsToOpenArchive) return false;
        return row.getRealId() > controller.deletedHistory.get(dialogId, 0)
                && PostAdmission.channel(account, controller.getChat(-dialogId), dialog != null && dialog.folder_id == 1)
                && PostAdmission.allowsPost(controller, row.messageOwner, dialogId) && PostAdmission.visible(row);
    }

    public static boolean isCurrentPost(int account, MessageObject row) {
        TimelineController controller = TimelineController.peekInstance(account);
        return controller != null && row != null && row.searchType == ChatActivity.SEARCH_FEED
                && controller.ownsFeedRow(row)
                && controller.canUsePost(row.getDialogId(), row.getRealId())
                && admits(account, row.getDialogId(), row);
    }

    public static boolean isPostRow(MessageObject row) {
        return row != null && !row.isDateObject && row.type != MessageObject.TYPE_LOADING && !row.isSponsored();
    }

    public static boolean canSeeReactionUsers(int account, MessageObject row) {
        return isCurrentPost(account, row) && row.messageOwner.reactions != null && row.messageOwner.reactions.can_see_list;
    }

    public static boolean hasNavigableReplyPointer(MessageObject row) {
        if (row == null || row.searchType != ChatActivity.SEARCH_FEED || row.messageOwner == null
                || !(row.messageOwner.reply_to instanceof TLRPC.TL_messageReplyHeader header)
                || !isCurrentPost(row.currentAccount, row)) return false;
        long peer = header.reply_to_peer_id == null ? row.getDialogId() : DialogObject.getPeerDialogId(header.reply_to_peer_id);
        TimelineController controller = TimelineController.peekInstance(row.currentAccount);
        return controller != null && controller.canNavigateReplyPost(peer, header.reply_to_msg_id);
    }

    public static TLGen_Chat resolveDisplayChannel(MessageObject messageObject) {
        if (messageObject == null
                || messageObject.messageOwner == null
                || messageObject.searchType != ChatActivity.SEARCH_FEED
                || messageObject.preview
                || messageObject.isSponsored()
                || messageObject.type == MessageObject.TYPE_JOINED_CHANNEL
                || !messageObject.messageOwner.post
                || messageObject.messageOwner.action != null
                || messageObject.messageOwner.peer_id == null
                || messageObject.messageOwner.peer_id.channel_id == 0) {
            return null;
        }
        TLGen_Chat channel = MessagesController.getInstance(messageObject.currentAccount)
                .getChat(messageObject.messageOwner.peer_id.channel_id);
        return ChatObject.isChannelAndNotMegaGroup(channel) ? channel : null;
    }

    public static boolean hasProfileSignature(MessageObject messageObject) {
        TLGen_Chat channel = resolveDisplayChannel(messageObject);
        return channel != null && channel.signature_profiles;
    }

    public static boolean shouldMergePosts(
            MessageObject upper,
            TLGen_Chat upperChannel,
            MessageObject lower,
            TLGen_Chat lowerChannel
    ) {
        return upperChannel != null
                && lowerChannel != null
                && upperChannel.id == lowerChannel.id
                && upper.contentType == lower.contentType
                && !(upper.messageOwner.reply_markup instanceof TLRPC.TL_replyInlineMarkup)
                && upper.isOutOwner() == lower.isOutOwner()
                && Math.abs(upper.messageOwner.date - lower.messageOwner.date) <= 5 * 60
                && lower.messageOwner.paid_message_stars <= 0
                && DialogObject.getPeerDialogId(upper.messageOwner.guestchat_via_from)
                    == DialogObject.getPeerDialogId(lower.messageOwner.guestchat_via_from);
    }

    public static MessageObject createUnreadDivider(int currentAccount, int stableId) {
        TLRPC.Message dateMsg = new TLRPC.TL_message();
        dateMsg.message = "";
        dateMsg.id = 0;
        MessageObject dateObj = new MessageObject(currentAccount, dateMsg, false, false);
        dateObj.type = MessageObject.TYPE_LOADING;
        dateObj.contentType = ChatItemType.UNREAD;
        dateObj.stableId = stableId;
        return dateObj;
    }

    public static MessageObject createDateHeader(int currentAccount, MessageObject baseMsg, int stableId) {
        TLRPC.Message dateMsg = new TLRPC.TL_message();
        dateMsg.message = LocaleController.formatDateChat(baseMsg.messageOwner.date);
        dateMsg.id = 0;
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(((long) baseMsg.messageOwner.date) * 1000);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        dateMsg.date = (int) (calendar.getTimeInMillis() / 1000);
        MessageObject dateObj = new MessageObject(currentAccount, dateMsg, false, false);
        dateObj.type = MessageObject.TYPE_DATE;
        dateObj.contentType = ChatItemType.ACTION;
        dateObj.isDateObject = true;
        dateObj.stableId = stableId;
        return dateObj;
    }

    public static TLGen_InputPeer getInputPeerForMessageRequest(MessagesController messagesController, long dialogId, boolean feedSearch, MessageObject messageObject) {
        return messagesController.getInputPeer(feedSearch && messageObject != null ? messageObject.getDialogId() : dialogId);
    }

    public static boolean matchesPlaybackNotification(int currentAccount, MessageObject messageObject, int messageId) {
        if (messageObject == null || messageObject.currentAccount != currentAccount) {
            return false;
        }
        if (messageObject.getId() == messageId) {
            return true;
        }
        TimelineController feedController = TimelineController.peekInstance(currentAccount);
        if (feedController == null) {
            return false;
        }
        long dialogId = feedController.resolveRealDialogId(messageId);
        return dialogId != 0 && dialogId == messageObject.getDialogId() && feedController.resolveRealMessageId(dialogId, messageId) == messageObject.getFeedRealId();
    }

    public static int getPlaybackScrollMessageId(boolean feedSearch, long dialogId, MessageObject messageObject) {
        if (messageObject != null && messageObject.searchType == ChatActivity.SEARCH_FEED && !feedSearch && messageObject.getDialogId() == dialogId) {
            return messageObject.getRealId();
        }
        return messageObject != null ? messageObject.getId() : 0;
    }

    public static MessageObject getForwardingMessageObject(int currentAccount, boolean feedSearch, MessageObject messageObject) {
        if (!feedSearch || messageObject == null || messageObject.getId() == messageObject.getRealId()) {
            return messageObject;
        }
        TLRPC.Message message = copyMessage(messageObject.messageOwner);
        message.id = messageObject.getRealId();
        message.realId = 0;
        message.dialog_id = messageObject.getDialogId();
        MessageObject result = new MessageObject(currentAccount, message, messageObject.replyMessageObject, null, null, null, null, false, true, 0, false, false, false);
        result.isPrimaryGroupMessage = messageObject.isPrimaryGroupMessage;
        result.copyStableParams(messageObject);
        return result;
    }

    static MessageObject createReplacementFor(int currentAccount, MessageObject old, MessageObject source) {
        TLRPC.Message msg = copyMessage(source.messageOwner);
        PostAdmission.prepareReply(currentAccount, msg);
        msg.id = old.getId();
        msg.realId = old.getRealId();
        msg.dialog_id = old.getDialogId();
        msg.views = Math.max(old.messageOwner.views, msg.views);
        msg.forwards = Math.max(old.messageOwner.forwards, msg.forwards);
        msg.replies = org.telegram.messenger.ChatMessagesMetadataController.copyReplyCounters(
                org.telegram.messenger.ChatMessagesMetadataController.mergeReplyCounters(old.messageOwner.replies, msg.replies, false));
        MessageObject replacement = new MessageObject(currentAccount, msg, null, null, null, null, null, true, true, 0, false, false, false, ChatActivity.SEARCH_FEED);
        replacement.isPrimaryGroupMessage = old.isPrimaryGroupMessage;
        replacement.localGroupId = msg.grouped_id == old.messageOwner.grouped_id ? old.localGroupId : 0;
        replacement.copyStableParams(old);
        return replacement;
    }

    public static TLGen_MessageReactions_messageReactions copyReactions(TLGen_MessageReactions source) {
        TLGen_MessageReactions_messageReactions copy = new TLGen_MessageReactions_messageReactions();
        copy.flags = source.flags;
        copy.min = source.min;
        copy.can_see_list = source.can_see_list;
        copy.reactions_as_tags = source.reactions_as_tags;
        if (source.recent_reactions != null) copy.recent_reactions.addAll(source.recent_reactions);
        if (source.top_reactors != null) copy.top_reactors.addAll(source.top_reactors);
        for (TLRPC.ReactionCount entry : source.results) {
            TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
            count.flags = entry.flags;
            count.chosen = entry.chosen;
            count.chosen_order = entry.chosen_order;
            count.lastDrawnPosition = entry.lastDrawnPosition;
            count.reaction = entry.reaction;
            count.count = entry.count;
            copy.results.add(count);
        }
        return copy;
    }

    public static boolean isAllowedFeedOption(int option) {
        return switch (option) {
            case ChatActivity.OPTION_REPLY, ChatActivity.OPTION_FORWARD, ChatActivity.OPTION_COPY, ChatActivity.OPTION_COPY_LINK,
                 ChatActivity.OPTION_COPY_PHONE_NUMBER,
                 ChatActivity.OPTION_SAVE_TO_GALLERY, ChatActivity.OPTION_SAVE_TO_GALLERY2,
                 ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC, ChatActivity.OPTION_SHARE,
                 ChatActivity.OPTION_TRANSLATE,
                 ChatActivity.OPTION_STATISTICS, ChatActivity.OPTION_UNVOTE,
                 ChatActivity.OPTION_VIEW_STATISTICS -> true;
            default -> false;
        };
    }

    public static void filterAllowedOptions(
            ArrayList<CharSequence> items,
            ArrayList<Integer> options,
            ArrayList<Integer> icons
    ) {
        for (int i = options.size() - 1; i >= 0; i--) {
            if (!isAllowedFeedOption(options.get(i))) {
                icons.remove(i);
                items.remove(i);
                options.remove(i);
            }
        }
    }

    public static void copyFeedPostLink(ChatActivity fragment, MessageObject messageObject) {
        if (fragment == null || !isCurrentPost(fragment.getCurrentAccount(), messageObject)) {
            return;
        }
        TLGen_Chat channel = fragment.getMessagesController().getChat(-messageObject.getDialogId());
        if (!ChatObject.isChannel(channel)) {
            return;
        }
        TLMethod_channels_exportMessageLink req = new TLMethod_channels_exportMessageLink();
        req.id = messageObject.getId();
        req.channel = MessagesController.getInputChannel(channel);
        fragment.getConnectionsManager().sendRequest(ScopedPostRequests.bind(fragment.getCurrentAccount(), req, messageObject), (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (isCurrentPost(fragment.getCurrentAccount(), messageObject) && response instanceof TLGen_ExportedMessageLink) {
                String link = ((TLGen_ExportedMessageLink) response).link;
                if (AndroidUtilities.addToClipboard(link) && BulletinFactory.canShowBulletin(fragment)) {
                    BulletinFactory.of(fragment).createCopyLinkBulletin(link.contains("/c/")).show();
                }
            }
        }));
    }

    public static void copyTranslationState(MessageObject source, MessageObject target) {
        if (source == null || target == null || source == target || source.messageOwner == null || target.messageOwner == null) {
            return;
        }
        target.messageOwner.translatedText = source.messageOwner.translatedText;
        target.messageOwner.translatedRichMessage = source.messageOwner.translatedRichMessage;
        target.messageOwner.translatedToLanguage = source.messageOwner.translatedToLanguage;
        target.messageOwner.translatedVoiceTranscription = source.messageOwner.translatedVoiceTranscription;
        target.messageOwner.translatedPoll = source.messageOwner.translatedPoll;
        target.messageOwner.summaryText = source.messageOwner.summaryText;
        target.messageOwner.summarizedOpen = source.messageOwner.summarizedOpen;
        target.messageOwner.translatedSummaryText = source.messageOwner.translatedSummaryText;
        target.messageOwner.translatedSummaryLanguage = source.messageOwner.translatedSummaryLanguage;
    }

    public static TLRPC.TL_message copyMessage(TLRPC.Message source) {
        TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = source.id;
        message.from_id = source.from_id;
        message.from_boosts_applied = source.from_boosts_applied;
        message.peer_id = source.peer_id;
        message.saved_peer_id = source.saved_peer_id;
        message.date = source.date;
        message.expire_date = source.expire_date;
        message.action = source.action;
        message.message = source.message;
        message.media = source.media;
        message.flags = source.flags;
        message.flags2 = source.flags2;
        message.mentioned = source.mentioned;
        message.media_unread = source.media_unread;
        message.out = source.out;
        message.unread = source.unread;
        message.entities = source.entities;
        message.via_bot_name = source.via_bot_name;
        message.reply_markup = source.reply_markup;
        message.views = source.views;
        message.forwards = source.forwards;
        message.replies = source.replies;
        message.edit_date = source.edit_date;
        message.silent = source.silent;
        message.post = source.post;
        message.from_scheduled = source.from_scheduled;
        message.legacy = source.legacy;
        message.edit_hide = source.edit_hide;
        message.pinned = source.pinned;
        message.fwd_from = source.fwd_from;
        message.via_bot_id = source.via_bot_id;
        message.via_business_bot_id = source.via_business_bot_id;
        message.reply_to = source.reply_to;
        message.post_author = source.post_author;
        message.grouped_id = source.grouped_id;
        message.reactions = source.reactions;
        message.restriction_reason = source.restriction_reason;
        message.ttl_period = source.ttl_period;
        message.quick_reply_shortcut_id = source.quick_reply_shortcut_id;
        message.effect = source.effect;
        message.noforwards = source.noforwards;
        message.invert_media = source.invert_media;
        message.offline = source.offline;
        message.factcheck = source.factcheck;
        message.send_state = source.send_state;
        message.fwd_msg_id = source.fwd_msg_id;
        message.params = source.params;
        message.random_id = source.random_id;
        message.local_id = source.local_id;
        message.attachPath = source.attachPath;
        message.dialog_id = source.dialog_id;
        message.ttl = source.ttl;
        message.destroyTime = source.destroyTime;
        message.destroyTimeMillis = source.destroyTimeMillis;
        message.layer = source.layer;
        message.seq_in = source.seq_in;
        message.seq_out = source.seq_out;
        message.with_my_score = source.with_my_score;
        message.replyMessage = source.replyMessage;
        message.reqId = source.reqId;
        message.realId = source.realId;
        message.stickerVerified = source.stickerVerified;
        message.isThreadMessage = source.isThreadMessage;
        message.voiceTranscription = source.voiceTranscription;
        message.voiceTranscriptionOpen = source.voiceTranscriptionOpen;
        message.voiceTranscriptionRated = source.voiceTranscriptionRated;
        message.voiceTranscriptionFinal = source.voiceTranscriptionFinal;
        message.voiceTranscriptionForce = source.voiceTranscriptionForce;
        message.voiceTranscriptionId = source.voiceTranscriptionId;
        message.premiumEffectWasPlayed = source.premiumEffectWasPlayed;
        message.originalLanguage = source.originalLanguage;
        message.translatedToLanguage = source.translatedToLanguage;
        message.translatedText = source.translatedText;
        message.replyStory = source.replyStory;
        message.quick_reply_shortcut = source.quick_reply_shortcut;
        message.reactions_are_possible = source.reactions_are_possible;
        message.video_processing_pending = source.video_processing_pending;
        message.report_delivery_until_date = source.report_delivery_until_date;
        message.paid_message_stars = source.paid_message_stars;
        message.suggested_post = source.suggested_post;
        message.paid_suggested_post_stars = source.paid_suggested_post_stars;
        message.paid_suggested_post_ton = source.paid_suggested_post_ton;
        message.schedule_repeat_period = source.schedule_repeat_period;
        message.from_rank = source.from_rank;
        message.guestchat_via_from = source.guestchat_via_from;
        message.rich_message = source.rich_message;
        message.summary_from_language = source.summary_from_language;
        message.translatedRichMessage = source.translatedRichMessage;
        message.pollMediaAttachPaths = source.pollMediaAttachPaths;
        message.ephemeralReceiverBotId = source.ephemeralReceiverBotId;
        message.ephemeralAnchorMsgId = source.ephemeralAnchorMsgId;
        message.translatedVoiceTranscription = source.translatedVoiceTranscription;
        message.translatedPoll = source.translatedPoll;
        message.summaryText = source.summaryText;
        message.summarizedOpen = source.summarizedOpen;
        message.translatedSummaryText = source.translatedSummaryText;
        message.translatedSummaryLanguage = source.translatedSummaryLanguage;
        return message;
    }
}
