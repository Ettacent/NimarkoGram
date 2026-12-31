package org.telegram.ui.Cells.Messages;

import androidx.annotation.NonNull;

import org.telegram.messenger.MessageObject;
import org.telegram.tlgen.*;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.ChatUnreadCell;
import org.telegram.ui.Components.SuggestBirthdayActionLayout;
import org.telegram.ui.Stars.StarGiftUniqueActionLayout;
import org.telegram.ui.Wallet.WalletActionLayout;

public enum ChatItemType {
    MESSAGE,
    ACTION,
    UNREAD,
    BOT_INFO,
    LOADING,
    SPACER,
    USER_INFO,
    USER_NAME_TIME,
    BOT_ASK,
    UNSUPPORTED,
    BACKGROUND_BUTTONS,
    MESSAGES_BUTTONS,
    HIDDEN,
    ACTION_GIFT,
    ACTION_OFFER,
    ACTION_NOTICE,
    ACTION_UNIQUE_GIFT,
    ACTION_WALLET,
    ACTION_BIRTHDAY,
    ACTION_PHOTO,
    ACTION_POST_APPROVAL;

    private static final ChatItemType[] values = values();

    public int viewType() {
        return ordinal();
    }

    public static ChatItemType of(int viewType) {
        return values[viewType];
    }

    public boolean isAction() {
        return this == ACTION || this == ACTION_GIFT || this == ACTION_OFFER || this == ACTION_NOTICE
            || this == ACTION_UNIQUE_GIFT || this == ACTION_WALLET || this == ACTION_BIRTHDAY || this == ACTION_PHOTO
            || this == ACTION_POST_APPROVAL;
    }

    @NonNull
    public static ChatItemType of(@NonNull MessageObject messageObject) {
        return messageObject.contentType == ACTION ? actionCard(messageObject) : messageObject.contentType;
    }

    @NonNull
    public static ChatItemType actionCard(@NonNull MessageObject messageObject) {
        if (messageObject.messageOwner != null && messageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionGramTransfer) {
            return ACTION_WALLET;
        } else if (messageObject.type == MessageObject.TYPE_SUGGEST_BIRTHDAY) {
            return ACTION_BIRTHDAY;
        } else if (StarGiftUniqueActionLayout.has(messageObject)) {
            return ACTION_UNIQUE_GIFT;
        } else if (GiftCardActionLayout.has(messageObject)) {
            return ACTION_GIFT;
        } else if (OfferCardActionLayout.has(messageObject)) {
            return ACTION_OFFER;
        } else if (NoticeCardActionLayout.has(messageObject)) {
            return ACTION_NOTICE;
        } else if (messageObject.type == MessageObject.TYPE_ACTION_PHOTO) {
            return ACTION_PHOTO;
        } else if (messageObject.messageOwner != null && messageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionSuggestedPostApproval) {
            return ACTION_POST_APPROVAL;
        }
        return ACTION;
    }
}
