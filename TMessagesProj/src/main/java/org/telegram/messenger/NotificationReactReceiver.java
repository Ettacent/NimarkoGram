/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import org.telegram.tlgen.*;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.telegram.tgnet.TLRPC;

public class NotificationReactReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) {
            return;
        }
        ApplicationLoader.postInitApplication();
        long dialogId = intent.getLongExtra("dialog_id", 0);
        int maxId = intent.getIntExtra("max_id", 0);
        int currentAccount = intent.getIntExtra("currentAccount", 0);
        String reaction = intent.getStringExtra("reaction");
        if (dialogId == 0 || maxId == 0 || reaction == null || reaction.isEmpty()
                || !NotificationsController.NotificationTarget.canAct(intent)) {
            return;
        }

        final AccountInstance acc = AccountInstance.getInstance(currentAccount);

        TLMethod_messages_sendReaction req = new TLMethod_messages_sendReaction();
        req.peer = acc.getMessagesController().getInputPeer(dialogId);
        req.msg_id = maxId;
        if (reaction.startsWith("animated_")) {
            try {
                TLRPC.TL_reactionCustomEmoji r = new TLRPC.TL_reactionCustomEmoji();
                r.document_id = Long.parseLong(reaction.substring("animated_".length()));
                req.reaction.add(r);
                req.flags |= 1;
            } catch (Exception e) {
                return;
            }
        } else {
            TLRPC.TL_reactionEmoji r = new TLRPC.TL_reactionEmoji();
            r.emoticon = reaction;
            req.reaction.add(r);
            req.flags |= 1;
        }

        acc.getConnectionsManager().sendRequest(req, (response, error) -> {
            if (response instanceof TLGen_Updates && NotificationsController.NotificationTarget.isCurrentNotification(intent)) {
                acc.getMessagesController().processUpdates((TLGen_Updates) response, false);
            }
        });

        try {
            NotificationsController.markNotificationRead(currentAccount, dialogId, intent.getLongExtra("topic_id", 0), maxId, false);
        } catch (Throwable ignore) {}
    }
}
