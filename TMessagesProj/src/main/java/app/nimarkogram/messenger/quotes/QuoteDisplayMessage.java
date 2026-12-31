/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import org.telegram.tlgen.*;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

final class QuoteDisplayMessage {
    private static final String MASK = "███";

    private QuoteDisplayMessage() {}

    static MessageObject build(MessageObject source, int index, String[] bodies, QuotePrivacy privacy) {
        TLRPC.Message original = source.messageOwner;
        boolean anonymous = privacy.hides(QuotePrivacy.AVATARS);
        boolean hideDates = privacy.hides(QuotePrivacy.DATES);
        boolean masked = index >= 0 && privacy.isMasked(index);
        boolean whole = index >= 0 && privacy.isWholeMessageMasked(index);
        boolean service = !whole && original.action != null;
        TLRPC.Message copy = service ? new TLRPC.TL_messageService() : new TLRPC.TL_message();
        MessageObject reader = readOnlySource(source);
        boolean outgoing = reader.isOutOwner();
        copy.id = anonymous ? Integer.signum(original.id) * (index < 0 ? Integer.MAX_VALUE : index + 1) : original.id;
        copy.dialog_id = anonymous ? DialogObject.makeFolderDialogId(0) : QuoteCreator.dialogId(original);
        copy.from_id = anonymous ? new TLGen_Peer_peerUser() : QuoteDateCopy.peer(original.from_id);
        copy.peer_id = anonymous ? null : QuoteDateCopy.peer(original.peer_id);
        if (copy.peer_id == null) copy.peer_id = new TLGen_Peer_peerUser();
        copy.out = anonymous ? outgoing : original.out;
        copy.unread = original.unread;
        copy.media_unread = original.media_unread;
        copy.send_state = original.send_state;
        if (copy.from_id != null) copy.flags |= TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        if (!hideDates) {
            copy.date = original.date;
            copy.edit_date = original.edit_date;
            copy.edit_hide = original.edit_hide;
            copy.flags |= original.flags & (TLRPC.MESSAGE_FLAG_EDITED | TLObject.FLAG_21);
        } else if (source.scheduled && original.id > 0 && !source.isSendError()) {
            copy.date = QuoteCreator.SCHEDULE_WHEN_ONLINE;
        }
        if (!anonymous) copyAttribution(original, copy, hideDates);
        copy.message = "";
        if (whole || original.noforwards || reader.isSecret() || reader.isRestrictedMessage || reader.isEphemeral()
                || source.isSponsored() || original.restriction_reason != null && !original.restriction_reason.isEmpty()
                || DialogObject.isEncryptedDialog(QuoteCreator.dialogId(original))
                || MessagesController.getInstance(source.currentAccount).isPeerNoForwards(QuoteCreator.dialogId(original))
                || original.media instanceof TLRPC.TL_messageMediaPaidMedia) {
            copy.message = LocaleController.getString(R.string.NM_Quote_Masked);
            if (service) copy.action = serviceLabel(copy.message);
        } else if (service) {
            if (!anonymous && !masked) {
                try {
                    copy.action = serviceAction(original.action, hideDates);
                } catch (RuntimeException malformedAction) {
                }
            }
            if (copy.action == null) copy.action = serviceLabel(LocaleController.getString(R.string.NM_Quote_ServiceMessage));
        } else {
            copyContent(reader, copy, index, bodies, privacy, masked);
            copyFooter(original, copy);
            if (original.reactions != null) {
                try {
                    copy.reactions = QuoteDateCopy.reactions(original.reactions, anonymous, hideDates);
                    copy.flags |= TLObject.FLAG_20;
                } catch (RuntimeException malformedReactions) {
                }
            }
        }

        MessageObject display = new MessageObject(source.currentAccount, copy, false, false);
        display.isOutOwnerCached = outgoing;
        display.notime = hideDates;
        display.scheduled = source.scheduled;
        display.localSupergroup = source.localSupergroup || anonymous && original.peer_id != null
                && original.peer_id.channel_id != 0 && ChatObject.isMegagroup(source.currentAccount, original.peer_id.channel_id);
        if (copy.media != null) display.applyMediaExistanceFlags(source.getMediaExistanceFlags());
        return display;
    }

    private static void copyFooter(TLRPC.Message src, TLRPC.Message dst) {
        dst.views = src.views;
        dst.forwards = src.forwards;
        dst.edit_hide = src.edit_hide;
        dst.pinned = src.pinned;
        dst.effect = src.effect;
        dst.video_processing_pending = src.video_processing_pending;
        dst.schedule_repeat_period = src.schedule_repeat_period;
        dst.flags |= src.flags & (TLRPC.MESSAGE_FLAG_HAS_VIEWS | TLRPC.MESSAGE_FLAG_EDITED
                | TLObject.FLAG_21 | TLObject.FLAG_24);
        dst.flags2 |= src.flags2 & (TLObject.FLAG_2 | TLObject.FLAG_4 | TLObject.FLAG_10);
        if (QuoteCreator.dialogId(src) < 0) {
            dst.paid_message_stars = src.paid_message_stars;
            dst.flags2 |= src.flags2 & TLObject.FLAG_6;
        }
        if (src.replies != null) {
            TLGen_MessageReplies_messageReplies replies = new TLGen_MessageReplies_messageReplies();
            replies.replies = src.replies.replies;
            replies.comments = src.replies.comments;
            if (replies.comments) replies.flags |= TLObject.FLAG_0;
            if (src.replies.read_max_id != 0 && src.replies.read_max_id < src.replies.max_id) {
                replies.read_max_id = 1;
                replies.max_id = 2;
                replies.flags |= TLObject.FLAG_2 | TLObject.FLAG_3;
            }
            dst.replies = replies;
            dst.flags |= TLObject.FLAG_23;
        }
    }

    private static MessageObject readOnlySource(MessageObject source) {
        if (source.messageOwner.dialog_id != 0 || source.messageOwner.peer_id == null) return source;
        MessageObject reader = new MessageObject(source.currentAccount, source.messageOwner, "", "", "",
                false, false, false, false) {
            @Override public long getDialogId() { return QuoteCreator.dialogId(messageOwner); }
        };
        reader.type = source.type;
        reader.isRepostPreview = source.isRepostPreview;
        reader.isRestrictedMessage = source.isRestrictedMessage;
        reader.isSaved = source.isSaved;
        reader.previewForward = source.previewForward;
        reader.isOutOwnerCached = source.isOutOwnerCached;
        reader.isSensitiveCached = source.isSensitiveCached;
        reader.localSentGroupId = source.localSentGroupId;
        return reader;
    }

    private static void copyAttribution(TLRPC.Message src, TLRPC.Message dst, boolean hideDates) {
        dst.post = src.post;
        dst.post_author = src.post_author;
        dst.from_rank = src.from_rank;
        dst.from_boosts_applied = src.from_boosts_applied;
        if (dst.from_boosts_applied != 0) dst.flags |= TLObject.FLAG_29;
        dst.saved_peer_id = QuoteDateCopy.peer(src.saved_peer_id);
        dst.guestchat_via_from = QuoteDateCopy.peer(src.guestchat_via_from);
        dst.via_bot_id = src.via_bot_id;
        dst.via_bot_name = src.via_bot_name;
        dst.via_business_bot_id = src.via_business_bot_id;
        if (dst.post_author != null) dst.flags |= TLObject.FLAG_16;
        if (dst.saved_peer_id != null) dst.flags |= TLObject.FLAG_28;
        if (dst.via_bot_id != 0) dst.flags |= TLRPC.MESSAGE_FLAG_HAS_BOT_ID;
        if (dst.via_business_bot_id != 0) dst.flags2 |= TLObject.FLAG_0;
        if (dst.from_rank != null) dst.flags2 |= TLObject.FLAG_12;
        if (dst.guestchat_via_from != null) dst.flags2 |= TLObject.FLAG_19;
        if (src.fwd_from == null) return;
        TLGen_MessageFwdHeader f = src.fwd_from;
        TLGen_MessageFwdHeader_messageFwdHeader copy = new TLGen_MessageFwdHeader_messageFwdHeader();
        copy.from_id = QuoteDateCopy.peer(f.from_id);
        copy.from_name = f.from_name;
        copy.post_author = f.post_author;
        copy.imported = f.imported;
        copy.saved_out = f.saved_out;
        copy.channel_post = f.channel_post;
        copy.saved_from_peer = QuoteDateCopy.peer(f.saved_from_peer);
        copy.saved_from_msg_id = f.saved_from_msg_id;
        copy.saved_from_id = QuoteDateCopy.peer(f.saved_from_id);
        copy.saved_from_name = f.saved_from_name;
        copy.psa_type = f.psa_type;
        copy.flags = f.flags & (TLObject.FLAG_0 | TLObject.FLAG_2 | TLObject.FLAG_3 | TLObject.FLAG_4
                | TLObject.FLAG_5 | TLObject.FLAG_6 | TLObject.FLAG_7 | TLObject.FLAG_8 | TLObject.FLAG_9 | TLObject.FLAG_11);
        if (!hideDates) {
            copy.date = f.date;
            copy.saved_date = f.saved_date;
            copy.flags |= f.flags & TLObject.FLAG_10;
        }
        dst.fwd_from = copy;
        dst.flags |= TLRPC.MESSAGE_FLAG_FWD;
    }

    private static TLGen_MessageAction serviceLabel(String text) {
        TLGen_MessageAction_messageActionCustomAction action = new TLGen_MessageAction_messageActionCustomAction();
        action.message = text;
        return action;
    }

    private static TLGen_MessageAction serviceAction(TLGen_MessageAction action, boolean hideDates) {
        if (action instanceof TLGen_MessageAction_messageActionChatEditPhoto && action.photo instanceof TLRPC.TL_photo) {
            TLGen_MessageAction_messageActionChatEditPhoto copy = new TLGen_MessageAction_messageActionChatEditPhoto();
            copy.photo = QuoteDateCopy.copyPhoto(action.photo, hideDates);
            return copy;
        }
        if (action instanceof TLGen_MessageAction_messageActionChatAddUser || action instanceof TLGen_MessageAction_messageActionChatDeleteUser
                || action instanceof TLGen_MessageAction_messageActionChatCreate || action instanceof TLGen_MessageAction_messageActionChannelCreate
                || action instanceof TLGen_MessageAction_messageActionChatEditTitle || action instanceof TLGen_MessageAction_messageActionChatDeletePhoto
                || action instanceof TLGen_MessageAction_messageActionChatJoinedByLink || action instanceof TLGen_MessageAction_messageActionChatJoinedByRequest
                || action instanceof TLGen_MessageAction_messageActionContactSignUp || action instanceof TLGen_MessageAction_messageActionScreenshotTaken
                || action instanceof TLGen_MessageAction_messageActionPinMessage || action instanceof TLGen_MessageAction_messageActionHistoryClear) {
            return QuoteDateCopy.leaf(action, TLGen_MessageAction::TLdeserialize);
        }
        return null;
    }

    private static void copyContent(MessageObject source, TLRPC.Message copy, int index, String[] bodies,
                                    QuotePrivacy privacy, boolean masked) {
        TLRPC.Message src = source.messageOwner;
        boolean dates = privacy.hides(QuotePrivacy.DATES);
        boolean names = privacy.hides(QuotePrivacy.AVATARS);
        try {
            String current = QuotePrivacyText.body(source, privacy.hiddenFields());
            String safe = index < 0 ? current : QuotePrivacyText.commonSafeText(bodies[index], current);
            require(safe.length() == current.length() && (index < 0 || bodies[index].length() == current.length()));
            if (masked) safe = privacy.displayText(index, safe, "");
            if (src.rich_message != null) {
                copy.rich_message = QuoteRichMessage.copy(source, privacy.hiddenFields(), safe);
                if (copy.rich_message != null) copy.flags2 |= TLObject.FLAG_13;
                else copy.message = LocaleController.getString(R.string.NM_Quote_Masked);
                return;
            }
            Fields fields = new Fields(safe, names, dates, masked);
            TLRPC.TL_textWithEntities caption = fields.take(src.message == null ? "" : src.message, src.entities);
            copy.message = caption.text;
            copy.entities = caption.entities;
            if (!copy.entities.isEmpty()) copy.flags |= TLRPC.MESSAGE_FLAG_HAS_ENTITIES;
            if (src.media != null && QuotePrivacyText.canProjectMedia(source)) {
                if (src.media instanceof TLRPC.TL_messageMediaPoll) {
                    copy.media = poll((TLRPC.TL_messageMediaPoll) src.media, fields);
                } else {
                    boolean derivedText = src.media instanceof TLRPC.TL_messageMediaWebPage
                            || src.media instanceof TLRPC.TL_messageMediaContact || src.media instanceof TLRPC.TL_messageMediaVenue
                            || src.media instanceof TLRPC.TL_messageMediaVenue_layer71;
                    if (!derivedText || !masked && safe.indexOf('█') < 0 && !caption.text.equals(MASK)) {
                        copy.media = QuoteDateCopy.visualMedia(src.media, dates, fields.hideLabels);
                    }
                }
            }
            if (copy.media != null) {
                require(fields.offset == safe.length());
                copy.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA;
                copy.invert_media = src.invert_media;
                if (copy.invert_media) copy.flags |= TLObject.FLAG_27;
                if (copy.media instanceof TLRPC.TL_messageMediaPhoto || copy.media instanceof TLRPC.TL_messageMediaDocument) {
                    copy.grouped_id = source.getGroupIdForUse();
                    copy.attachPath = src.attachPath;
                    if (copy.grouped_id != 0) copy.flags |= TLObject.FLAG_17;
                }
            }
        } catch (RuntimeException malformed) {
            copy.media = null;
            copy.flags &= ~TLRPC.MESSAGE_FLAG_HAS_MEDIA;
        }
        if (copy.media == null && copy.message.isEmpty()) {
            copy.message = LocaleController.getString(src.media == null || src.media instanceof TLRPC.TL_messageMediaEmpty
                    ? R.string.NM_Quote_Masked : R.string.NM_Quote_Attachment);
        }
    }

    static String fixedMaskText(String safe) {
        if (safe.indexOf('█') < 0) return safe;
        StringBuilder text = new StringBuilder(safe.length());
        for (int i = 0; i < safe.length(); i++) {
            if (safe.charAt(i) != '█') text.append(safe.charAt(i));
            else if (i == 0 || safe.charAt(i - 1) != '█') text.append(MASK);
        }
        return text.toString();
    }

    private static final class Fields {
        final String body;
        final boolean names, dates;
        boolean hideLabels;
        int offset;

        Fields(String body, boolean names, boolean dates, boolean masked) {
            this.body = body;
            this.names = names;
            this.dates = dates;
            hideLabels = names || masked || body.indexOf('█') >= 0;
        }

        TLRPC.TL_textWithEntities take(String original, List<TLRPC.MessageEntity> entities) {
            require(original != null);
            if (offset > 0 && !original.isEmpty()) {
                require(offset < body.length() && body.charAt(offset) == '\n');
                offset++;
            }
            require(original.length() <= body.length() - offset);
            String safe = QuotePrivacyText.commonSafeText(body.substring(offset, offset + original.length()),
                    QuotePrivacyText.redactEntities(original, entities, dates));
            require(safe.length() == original.length());
            offset += original.length();
            TLRPC.TL_textWithEntities field = new TLRPC.TL_textWithEntities();
            field.text = fixedMaskText(safe);
            if (entities == null || entities.isEmpty()) return field;
            int[] positions = null;
            if (safe.indexOf('█') >= 0) {
                positions = new int[safe.length() + 1];
                for (int i = 0; i < safe.length(); i++) {
                    int advance = 1;
                    if (safe.charAt(i) == '█') {
                        advance = i == 0 || safe.charAt(i - 1) != '█' ? MASK.length() : 0;
                    }
                    positions[i + 1] = positions[i] + advance;
                }
            }
            for (TLRPC.MessageEntity e : entities) {
                if (e == null || e.offset < 0 || e.length <= 0 || e.offset > original.length() - e.length) {
                    field.text = MASK;
                    hideLabels = true;
                    field.entities.clear();
                    break;
                }
                if (positions != null) {
                    int block = safe.indexOf('█', e.offset);
                    if (block >= 0 && block < e.offset + e.length) continue;
                }
                TLRPC.MessageEntity copy = entity(e, dates, names);
                if (copy != null) {
                    if (positions != null) copy.offset = positions[e.offset];
                    field.entities.add(copy);
                }
            }
            return field;
        }
    }

    private static TLRPC.MessageEntity entity(TLRPC.MessageEntity e, boolean dates, boolean names) {
        if (e instanceof TLRPC.TL_messageEntityPre) {
            TLRPC.TL_messageEntityPre copy = new TLRPC.TL_messageEntityPre();
            copy.offset = e.offset;
            copy.length = e.length;
            copy.language = "";
            return copy;
        }
        if (e instanceof TLRPC.TL_messageEntityBlockquote) {
            TLRPC.TL_messageEntityBlockquote copy = new TLRPC.TL_messageEntityBlockquote();
            copy.offset = e.offset;
            copy.length = e.length;
            copy.collapsed = e.collapsed;
            return copy;
        }
        if (e instanceof TLRPC.TL_messageEntityFormattedDate) {
            if (dates) return null;
            TLRPC.TL_messageEntityFormattedDate date = (TLRPC.TL_messageEntityFormattedDate) e;
            TLRPC.TL_messageEntityFormattedDate copy = new TLRPC.TL_messageEntityFormattedDate();
            copy.offset = e.offset;
            copy.length = e.length;
            copy.date = date.date;
            copy.relative = date.relative;
            copy.short_time = date.short_time;
            copy.long_time = date.long_time;
            copy.short_date = date.short_date;
            copy.long_date = date.long_date;
            copy.day_of_week = date.day_of_week;
            return copy;
        }
        if (e instanceof TLRPC.TL_messageEntityBold || e instanceof TLRPC.TL_messageEntityItalic
                || e instanceof TLRPC.TL_messageEntityStrike || e instanceof TLRPC.TL_messageEntityUnderline
                || e instanceof TLRPC.TL_messageEntityCode || e instanceof TLRPC.TL_messageEntityCustomEmoji
                || e instanceof TLRPC.TL_messageEntityUrl || e instanceof TLRPC.TL_messageEntityHashtag
                || e instanceof TLRPC.TL_messageEntityEmail || e instanceof TLRPC.TL_messageEntityBotCommand
                || e instanceof TLRPC.TL_messageEntityCashtag || e instanceof TLRPC.TL_messageEntityMention
                || !names && e instanceof TLRPC.TL_messageEntityMentionName) {
            return QuoteDateCopy.leaf(e, TLRPC.MessageEntity::TLdeserialize);
        }
        return null;
    }

    private static TLRPC.MessageMedia poll(TLRPC.TL_messageMediaPoll src, Fields fields) {
        TLGen_Poll poll = src.poll;
        require(poll != null && poll.question != null && poll.question.text != null && !poll.question.text.isEmpty()
                && poll.answers != null && !poll.answers.isEmpty() && src.results != null);
        TLGen_Poll_poll copy = new TLGen_Poll_poll();
        copy.id = poll.id;
        copy.hash = poll.hash;
        copy.closed = poll.closed;
        copy.public_voters = poll.public_voters;
        copy.multiple_choice = poll.multiple_choice;
        copy.open_answers = poll.open_answers;
        copy.revoting_disabled = poll.revoting_disabled;
        copy.shuffle_answers = poll.shuffle_answers;
        copy.hide_results_until_close = poll.hide_results_until_close;
        copy.creator = !fields.names && poll.creator;
        copy.subscribers_only = poll.subscribers_only;
        copy.quiz = poll.quiz;
        if (!fields.dates) {
            copy.close_date = poll.close_date;
            copy.close_period = poll.close_period;
            copy.flags |= poll.flags & (TLObject.FLAG_4 | TLObject.FLAG_5);
        }
        copy.question = fields.take(poll.question.text, poll.question.entities);
        HashMap<ByteBuffer, byte[]> options = new HashMap<>();
        for (TLRPC.PollAnswer answer : poll.answers) {
            require(answer != null && answer.option != null && answer.option.length > 0
                    && answer.input_media == null && answer.text != null && answer.text.text != null && !answer.text.text.isEmpty());
            TLRPC.TL_pollAnswer item = new TLRPC.TL_pollAnswer();
            item.text = fields.take(answer.text.text, answer.text.entities);
            int ordinal = copy.answers.size();
            item.option = ordinal <= 255 ? new byte[]{(byte) ordinal} : ByteBuffer.allocate(4).putInt(ordinal).array();
            require(options.put(ByteBuffer.wrap(answer.option), item.option) == null);
            if (!fields.names && !fields.dates && answer.added_by != null) {
                item.added_by = QuoteDateCopy.peer(answer.added_by);
                item.date = answer.date;
                item.flags |= TLObject.FLAG_1;
            }
            item.media = pollAttachment(answer.media, fields);
            if (item.media != null) item.flags |= TLObject.FLAG_0;
            copy.answers.add(item);
        }

        TLGen_PollResults_pollResults results = new TLGen_PollResults_pollResults();
        results.flags = src.results.flags & (TLObject.FLAG_0 | TLObject.FLAG_1 | TLObject.FLAG_2);
        results.min = src.results.min;
        results.total_voters = src.results.total_voters;
        for (TLGen_PollAnswerVoters votes : src.results.results) {
            require(votes != null && votes.option != null);
            byte[] option = options.get(ByteBuffer.wrap(votes.option));
            require(option != null);
            TLGen_PollAnswerVoters_pollAnswerVoters item = new TLGen_PollAnswerVoters_pollAnswerVoters();
            item.option = option.clone();
            item.chosen = votes.chosen;
            item.correct = votes.correct;
            item.voters = votes.voters;
            if ((votes.flags & TLObject.FLAG_2) != 0) {
                item.flags |= TLObject.FLAG_2;
                item.recent_voters = new ArrayList<>();
            }
            results.results.add(item);
        }
        TLRPC.TL_messageMediaPoll media = new TLRPC.TL_messageMediaPoll();
        media.attached_media = pollAttachment(src.attached_media, fields);
        if (media.attached_media != null) media.flags |= TLObject.FLAG_0;
        media.poll = copy;
        media.results = results;
        return media;
    }

    private static TLRPC.MessageMedia pollAttachment(TLRPC.MessageMedia media, Fields fields) {
        if (!(media instanceof TLRPC.TL_messageMediaPhoto || media instanceof TLRPC.TL_messageMediaDocument)) return null;
        try {
            return QuoteDateCopy.visualMedia(media, fields.dates, fields.hideLabels);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    static byte[] replyPollOption(MessageObject target, MessageObject visible, byte[] originalOption) {
        if (originalOption == null || !(target.messageOwner.media instanceof TLRPC.TL_messageMediaPoll)
                || !(visible.messageOwner.media instanceof TLRPC.TL_messageMediaPoll)) return null;
        TLGen_Poll original = ((TLRPC.TL_messageMediaPoll) target.messageOwner.media).poll;
        TLGen_Poll display = ((TLRPC.TL_messageMediaPoll) visible.messageOwner.media).poll;
        if (original == null || display == null || original.answers.size() != display.answers.size()) return null;
        for (int i = 0; i < original.answers.size(); i++) {
            TLRPC.PollAnswer answer = original.answers.get(i);
            if (answer != null && Arrays.equals(answer.option, originalOption)) {
                return display.answers.get(i).option.clone();
            }
        }
        return null;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid quote display field");
    }
}
