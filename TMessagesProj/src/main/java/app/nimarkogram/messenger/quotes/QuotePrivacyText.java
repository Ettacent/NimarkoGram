/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import org.telegram.tlgen.*;
import android.icu.text.BreakIterator;
import android.text.TextUtils;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.List;

import app.nimarkogram.messenger.AppConfig;

final class QuotePrivacyText {
    private QuotePrivacyText() {}

    static String body(MessageObject message) {
        return body(message, 0);
    }

    static String body(MessageObject message, boolean hideDates) {
        return body(message, hideDates ? QuotePrivacy.DATES : 0);
    }

    static String body(MessageObject message, int hidden) {
        TLRPC.Message owner = message.messageOwner;
        boolean hideDates = (hidden & QuotePrivacy.DATES) != 0;
        if (message.isRestrictedMessage || owner.action != null
                || owner.restriction_reason != null && !owner.restriction_reason.isEmpty()) return "";
        if (owner.rich_message != null) return QuoteRichMessage.body(owner, hidden);
        String caption = redactEntities(owner.message, owner.entities, hideDates);
        if (!(owner.media instanceof TLRPC.TL_messageMediaPoll)) return caption;
        TLGen_Poll poll = ((TLRPC.TL_messageMediaPoll) owner.media).poll;
        if (poll == null || !canProjectMedia(message)) return caption;

        StringBuilder text = new StringBuilder(caption);
        appendPollLine(text, poll.question, hideDates);
        if (poll.answers != null) {
            for (TLRPC.PollAnswer answer : poll.answers) {
                if (answer != null) appendPollLine(text, answer.text, hideDates);
            }
        }
        return text.toString();
    }

    private static void appendPollLine(StringBuilder text, TLRPC.TL_textWithEntities line, boolean hideDates) {
        if (line == null || TextUtils.isEmpty(line.text)) return;
        if (text.length() > 0) text.append('\n');
        text.append(redactEntities(line.text, line.entities, hideDates));
    }

    static boolean validTextEntities(String text, List<TLRPC.MessageEntity> entities, boolean allowSpoilers) {
        if (entities == null) return true;
        int length = text == null ? 0 : text.length();
        for (TLRPC.MessageEntity entity : entities) {
            if (entity == null || entity.offset < 0 || entity.length <= 0
                    || entity.offset > length - entity.length
                    || !allowSpoilers && entity instanceof TLRPC.TL_messageEntitySpoiler) return false;
        }
        return true;
    }

    static String excerptSource(MessageObject target) {
        return target.messageOwner.rich_message == null ? target.messageOwner.message : body(target);
    }

    static String redactEntities(String text, List<TLRPC.MessageEntity> entities, boolean hideDates) {
        if (TextUtils.isEmpty(text)) return "";
        if (entities == null || entities.isEmpty()) return text;
        char[] display = null;
        for (TLRPC.MessageEntity entity : entities) {
            if (!(entity instanceof TLRPC.TL_messageEntitySpoiler
                    || hideDates && entity instanceof TLRPC.TL_messageEntityFormattedDate) || entity.length <= 0) continue;
            int start = Math.max(0, entity.offset);
            int end = (int) Math.min(text.length(), (long) entity.offset + entity.length);
            if (start >= end) continue;
            if (display == null) display = text.toCharArray();
            int[] range = characterRange(text, start, end);
            QuotePrivacy.redact(display, range[0], range[1]);
        }
        return display == null ? text : new String(display);
    }

    static int replyExcerptStart(TLRPC.MessageReplyHeader header, String original) {
        if (header == null || TextUtils.isEmpty(header.quote_text)) return 0;
        String excerpt = header.quote_text;
        if (TextUtils.isEmpty(original) || excerpt.length() > original.length()) return -1;
        int offset = header.quote_offset;
        boolean suppliedOffset = (header.flags & TLObject.FLAG_10) != 0;
        if (!suppliedOffset || offset < 0 || !original.startsWith(excerpt, offset)) {
            offset = original.indexOf(excerpt);
            if (offset < 0 || original.indexOf(excerpt, offset + 1) >= 0) return -1;
        }
        int end = offset + excerpt.length();
        int[] range = characterRange(original, offset, end);
        return range[0] == offset && range[1] == end ? offset : -1;
    }

    static String replyExcerpt(TLRPC.MessageReplyHeader header, String safeBody, int offset) {
        if (offset < 0 || safeBody.isEmpty()) return "";
        if (header == null || TextUtils.isEmpty(header.quote_text)) return safeBody;
        if (offset > safeBody.length() - header.quote_text.length()) return "";
        String snippet = safeBody.substring(offset, offset + header.quote_text.length());
        return redactEntities(snippet, header.quote_entities, false);
    }

    static String commonSafeText(String a, String b) {
        if (a.equals(b)) return a;
        if (a.length() != b.length()) return "";
        char[] result = a.toCharArray();
        for (int i = 0; i < result.length; i++) {
            char other = b.charAt(i);
            if (other == result[i]) continue;
            if (other != '\u2588' && result[i] != '\u2588') return "";
            result[i] = '\u2588';
        }
        return new String(result);
    }

    static int selectedReplyIndex(List<MessageObject> messages, MessageObject reply) {
        for (int i = 0; i < messages.size(); i++) {
            MessageObject candidate = messages.get(i);
            if (candidate.currentAccount == reply.currentAccount && candidate.getId() == reply.getId()
                    && QuoteCreator.dialogId(candidate.messageOwner) == QuoteCreator.dialogId(reply.messageOwner)) return i;
        }
        return -1;
    }

    static int[] characterRange(String text, int start, int end) {
        int left = Math.min(start, end);
        int right = Math.max(start, end);
        BreakIterator characters = BreakIterator.getCharacterInstance();
        characters.setText(text);
        if (!characters.isBoundary(left)) left = characters.preceding(left);
        if (!characters.isBoundary(right)) right = characters.following(right);
        return new int[]{left, right};
    }

    static boolean showReply(TLRPC.MessageReplyHeader header, MessageObject reply) {
        if (header == null) return reply != null;
        if (header.reply_to_ephemeral) return false;
        if (header.story_id != 0) return true;
        if (header.forum_topic && (header.reply_to_msg_id == header.reply_to_top_id
                || header.reply_to_top_id == 0)) return false;
        return reply != null || header.reply_to_msg_id != 0 || header.reply_to_random_id != 0
                || header.reply_from != null || header.reply_media != null || header.quote || !TextUtils.isEmpty(header.quote_text)
                || header.poll_option != null || header.todo_item_id != 0
                || header.quote_rich != null && !header.quote_rich.isEmpty();
    }

    static boolean sameQuoteTurn(MessageObject first, MessageObject second, QuotePrivacy privacy) {
        long dialog = QuoteCreator.dialogId(first.messageOwner);
        if (first.currentAccount != second.currentAccount || first.isOutOwner() != second.isOutOwner()
                || dialog != QuoteCreator.dialogId(second.messageOwner)
                || first.messageOwner.action != null || second.messageOwner.action != null
                || first.messageOwner.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
            return false;
        }
        long sender = first.getFromChatId();
        if (sender == 0 || sender != second.getFromChatId()
                || !TextUtils.equals(first.messageOwner.post_author, second.messageOwner.post_author)) return false;
        if (DialogObject.getPeerDialogId(first.messageOwner.guestchat_via_from)
                != DialogObject.getPeerDialogId(second.messageOwner.guestchat_via_from)
                || quoteTopic(first) != quoteTopic(second)) return false;
        if ((dialog == UserConfig.getInstance(first.currentAccount).getClientUserId() || UserObject.isReplyUser(dialog))
                && (first.isPrivateForward() || second.isPrivateForward() || first.getSenderId() != second.getSenderId())) return false;
        long group = first.getGroupIdForUse();
        if (group != 0 || second.getGroupIdForUse() != 0) return group != 0 && group == second.getGroupIdForUse();
        if (sender < 0 && dialog < 0 && ChatObject.isMegagroup(first.currentAccount, -dialog)) return false;
        if (first.isImportedForward() || second.isImportedForward()) return false;
        return privacy.hides(QuotePrivacy.DATES) || first.dateKeyInt == second.dateKeyInt
                && Math.abs((long) first.messageOwner.date - second.messageOwner.date) <= 5 * 60;
    }

    private static long quoteTopic(MessageObject message) {
        return message.replyToForumTopic != null ? message.replyToForumTopic.id
                : message.getTopicId();
    }

    static boolean canProjectMedia(MessageObject message) {
        TLRPC.Message owner = message.messageOwner;
        TLRPC.MessageMedia media = owner.media;
        if (media == null && owner.rich_message == null
                || media != null && (media.spoiler || media.ttl_seconds != 0 || media.storyItem != null || !media.extended_media.isEmpty())
                || owner.noforwards || message.isRestrictedMessage
                || message.isSecret() || message.isSecretMedia() || message.isEphemeral() || message.needDrawBluredPreview()
                || owner.restriction_reason != null && !owner.restriction_reason.isEmpty()
                || AppConfig.isMsgFiltersHideAll() || AppConfig.isMsgFiltersHideFromBlocked()) return false;
        long dialog = QuoteCreator.dialogId(owner);
        if (DialogObject.isEncryptedDialog(dialog)) return false;
        MessagesController controller = MessagesController.getInstance(message.currentAccount);
        TLGen_Chat chat = dialog < 0 ? controller.getChat(-dialog) : null;
        return !controller.isPeerNoForwards(dialog) && (chat == null || chat.restriction_reason == null
                || chat.restriction_reason.isEmpty()) && !message.hasMediaSpoilers();
    }
}
