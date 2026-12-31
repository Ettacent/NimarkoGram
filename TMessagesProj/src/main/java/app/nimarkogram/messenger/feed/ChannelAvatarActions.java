// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import android.view.Gravity;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.ItemOptions;

import java.util.ArrayList;
import java.util.function.Consumer;

public final class ChannelAvatarActions {

    private ChannelAvatarActions() {
    }

    public static boolean canLeave(TLGen_Chat chat) {
        return chat != null && !chat.creator && !ChatObject.isNotInChat(chat);
    }

    public static void showAvatarMenu(ChatActivity fragment, ChatMessageCell cell, TLGen_Chat chat,
                                      Runnable openChannel, Runnable onFeedChanged,
                                      Consumer<ArrayList<Integer>> onDeletedRows) {
        if (fragment == null || cell == null || chat == null || !TimelinePosts.isCurrentPost(fragment.getCurrentAccount(), cell.getMessageObject()) || cell.getMessageObject().getDialogId() != -chat.id) {
            return;
        }
        ItemOptions.makeOptions(fragment, cell)
                .add(chat.broadcast ? R.drawable.msg_channel : R.drawable.msg_discussion,
                        LocaleController.getString(chat.broadcast ? R.string.OpenChannel2 : R.string.OpenGroup2),
                        () -> {
                            if (TimelinePosts.isCurrentPost(fragment.getCurrentAccount(), cell.getMessageObject())
                                    && cell.getMessageObject().getDialogId() == -chat.id) openChannel.run();
                        })
                .addIf(canLeave(chat), R.drawable.msg_leave,
                        LocaleController.getString(chat.broadcast ? R.string.LeaveChannelMenu : R.string.LeaveMegaMenu),
                        true, () -> leaveChannel(fragment, chat, onFeedChanged, onDeletedRows))
                .setDrawScrim(false)
                .setGravity(Gravity.LEFT)
                .forceBottom(true)
                .show();
    }

    public static void leaveChannel(BaseFragment fragment, TLGen_Chat chat,
                                    Runnable onFeedChanged,
                                    Consumer<ArrayList<Integer>> onDeletedRows) {
        if (fragment == null || chat == null || fragment.getParentActivity() == null) {
            return;
        }
        AlertsCreator.createClearOrDeleteDialogAlert(fragment, false, chat, null, false, true, false, false, param -> {
            long dialogId = -chat.id;
            if (!TimelineController.getInstance(fragment.getCurrentAccount()).isIncludedChannelPost(dialogId)) return;
            if (ChatObject.isNotInChat(chat)) {
                fragment.getMessagesController().deleteDialog(dialogId, 0, param);
            } else {
                fragment.getMessagesController().deleteParticipantFromChat(
                        chat.id,
                        fragment.getMessagesController().getUser(fragment.getUserConfig().getClientUserId()),
                        null,
                        param,
                        param);
            }
            deleteFeedRows(fragment, dialogId, onDeletedRows);
            if (onFeedChanged != null) {
                onFeedChanged.run();
            }
        });
    }

    private static void deleteFeedRows(BaseFragment fragment, long dialogId,
                                       Consumer<ArrayList<Integer>> onDeletedRows) {
        ArrayList<Integer> deletedIds = TimelineController.getInstance(fragment.getCurrentAccount()).deleteHistory(dialogId, Integer.MAX_VALUE);
        if (onDeletedRows != null) {
            onDeletedRows.accept(deletedIds);
        }
    }
}
