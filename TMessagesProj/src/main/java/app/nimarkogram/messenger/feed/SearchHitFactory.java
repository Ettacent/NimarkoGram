// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;

public final class SearchHitFactory {
    private SearchHitFactory() {}
    public static MessageObject materialize(int account, long dialog, TLRPC.Message raw) {
        if (raw == null || raw.ephemeralAnchorMsgId != 0 || raw.realId != 0 && raw.realId != raw.id
                || raw.id <= org.telegram.messenger.MessagesController.getInstance(account).deletedHistory.get(dialog, 0)
                || !PostAdmission.allows(account, raw, dialog)) return null;
        raw.dialog_id = dialog;
        PostAdmission.prepareReply(account, raw);
        MessageObject row = new MessageObject(account, raw, false, false);
        return PostAdmission.visible(row) ? row : null;
    }
}
