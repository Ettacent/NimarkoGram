package org.telegram.ui.Cells;

import android.view.View;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;

public final class ChatCells {

    private ChatCells() {
    }

    public static boolean isMessageCell(View view) {
        return view instanceof ChatMessageCell || view instanceof ChatActionCell;
    }

    public static boolean isUngroupedMessageCell(View view) {
        if (view instanceof ChatMessageCell) {
            return ((ChatMessageCell) view).getCurrentMessagesGroup() == null;
        }
        return view instanceof ChatActionCell;
    }

    public static MessageObject getMessageObject(View view) {
        if (view instanceof ChatMessageCell) {
            return ((ChatMessageCell) view).getMessageObject();
        }
        if (view instanceof ChatActionCell) {
            return ((ChatActionCell) view).getMessageObject();
        }
        return null;
    }

    public static MessageObject getPrimaryMessageObject(View view) {
        if (view instanceof ChatMessageCell) {
            return ((ChatMessageCell) view).getPrimaryMessageObject();
        }
        if (view instanceof ChatActionCell) {
            return ((ChatActionCell) view).getMessageObject();
        }
        return null;
    }

    public static ReactionsLayoutInBubble getReactionsLayout(View view) {
        if (view instanceof ChatMessageCell) {
            return ((ChatMessageCell) view).reactionsLayoutInBubble;
        }
        if (view instanceof ChatActionCell) {
            return ((ChatActionCell) view).reactionsLayoutInBubble;
        }
        return null;
    }

    public static void setShowTopic(View view, boolean show) {
        if (view instanceof ChatMessageCell) {
            ((ChatMessageCell) view).setShowTopic(show);
        } else if (view instanceof ChatActionCell) {
            ((ChatActionCell) view).setShowTopic(show);
        }
    }
}
