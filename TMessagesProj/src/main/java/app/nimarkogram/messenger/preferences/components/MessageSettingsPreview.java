/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import org.telegram.tlgen.*;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;

import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.ChatMessageCell;

public final class MessageSettingsPreview extends SettingsPreview {

    public static final int TIME = -1;
    public static final int DATE = 0;
    public static final int REPLY = 1;
    public static final int EDIT = 2;
    private int pending = TIME;
    private boolean resize;

    public MessageSettingsPreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout(), createRows(context, owner));
    }

    private static ChatMessageCell[] createRows(Context context, BaseFragment owner) {
        int account = owner.getCurrentAccount();
        int hour = PreviewMessageCell.evening();
        PreviewMessageCell forward = new PreviewMessageCell(context, account, owner.getResourceProvider());
        TLRPC.TL_message concert = PreviewMessageCell.text(1, hour + 42 * 60 + 53, true, getString(R.string.NM_CP_Concert));
        concert.fwd_from = new TLGen_MessageFwdHeader_messageFwdHeader();
        concert.fwd_from.flags = 32;
        concert.fwd_from.from_name = getString(R.string.NM_CP_Park);
        concert.fwd_from.date = concert.date - 79 * 60;
        concert.flags |= TLRPC.MESSAGE_FLAG_FWD;
        forward.bind(account, concert, false);

        PreviewMessageCell reply = new PreviewMessageCell(context, account, owner.getResourceProvider());
        TLRPC.TL_message answer = PreviewMessageCell.text(3, hour + 44 * 60 + 12, false, getString(R.string.NM_CP_Answer));
        answer.replyMessage = PreviewMessageCell.text(2, hour + 43 * 60 + 43, true, getString(R.string.NM_CP_Question));
        answer.reply_to = new TLRPC.TL_messageReplyHeader();
        answer.reply_to.flags = 16;
        answer.reply_to.reply_to_msg_id = answer.replyMessage.id;
        answer.flags |= TLRPC.MESSAGE_FLAG_REPLY;
        TLGen_WebPage_webPage page = new TLGen_WebPage_webPage();
        page.flags = 2 | 4 | 8;
        page.site_name = getString(R.string.NM_CP_Map);
        page.title = getString(R.string.NM_CP_Stage);
        page.description = getString(R.string.NM_CP_Entrance);
        page.url = page.display_url = "";
        answer.media = new TLRPC.TL_messageMediaWebPage();
        answer.media.webpage = page;
        reply.bind(account, answer, true);

        PreviewMessageCell outgoing = new PreviewMessageCell(context, account, owner.getResourceProvider());
        outgoing.bind(account, PreviewMessageCell.outgoing(hour), false);
        return new ChatMessageCell[] {forward, reply, outgoing};
    }

    public void beforeChange(int target) {
        pending = target;
        resize = target != REPLY || transitioning();
        if (resize) {
            prepareTransition();
        } else if (canTransition()) {
            ((PreviewMessageCell) getCells()[target]).captureChange();
        }
    }

    public void refresh(boolean animated) {
        if (!animated) {
            finishTransition();
            resize = false;
        }
        ChatMessageCell[] cells = getCells();
        for (int i = 0; i < cells.length; i++) {
            if (animated && pending != TIME && pending != i) continue;
            PreviewMessageCell cell = (PreviewMessageCell) cells[i];
            if (!animated || resize) cell.finishChange();
            cell.refresh();
        }
        if (resize) startTransition();
        resize = false;
        pending = TIME;
    }
}
