/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import org.telegram.tlgen.*;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.PreReformRussian;

public final class InputExamples extends SettingsPreview {
    private final int time = PreviewMessageCell.evening();
    private final TLRPC.TL_message question;
    private final PreviewMessageCell answer;
    private boolean quote, spelling, formula;

    public InputExamples(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout(),
                new PreviewMessageCell(context, owner.getCurrentAccount(), owner.getResourceProvider()),
                new PreviewMessageCell(context, owner.getCurrentAccount(), owner.getResourceProvider()));
        question = PreviewMessageCell.text(1, time, false, getString(R.string.NM_PV_EquationQuestion));
        ((PreviewMessageCell) getCells()[0]).bind(owner.getCurrentAccount(), question, false);
        answer = (PreviewMessageCell) getCells()[1];
        refresh(false);
    }

    public void refresh(boolean animated) {
        if (animated && quote == AppConfig.autoQuoteReplies && spelling == AppConfig.preReformRussian
                && formula == AppConfig.latexRenderingEnabled) return;
        if (animated) prepareTransition();
        else finishTransition();
        quote = AppConfig.autoQuoteReplies;
        spelling = AppConfig.preReformRussian;
        formula = AppConfig.latexRenderingEnabled;
        String sample = getString(R.string.NM_PV_EquationAnswer);
        if (spelling) {
            sample = PreReformRussian.convert("Вот ответ", null).text;
        }
        TLRPC.TL_message response = PreviewMessageCell.text(2, time + 60, true, sample + "\n$S = \\pi r^2$");
        response.flags |= TLRPC.MESSAGE_FLAG_REPLY;
        response.replyMessage = question;
        TLRPC.TL_messageReplyHeader header = new TLRPC.TL_messageReplyHeader();
        response.reply_to = header;
        header.flags = 16;
        header.reply_to_msg_id = question.id;
        if (quote) {
            ChatActivity.ReplyQuote selection = ChatActivity.ReplyQuote.from(getCells()[0].getMessageObject());
            if (selection != null) {
                header.reply_from = new TLGen_MessageFwdHeader_messageFwdHeader();
                header.reply_from.flags = 32;
                header.reply_from.from_name = getString(R.string.AppName);
                header.flags |= 32;
                header.quote = true;
                header.flags |= 64 | 1024;
                header.quote_text = selection.getText();
                header.quote_offset = selection.getQuoteOffset();
            }
        }
        MessageObject local = PreviewMessageCell.sample(fragment.getCurrentAccount(), response);
        local.customReplyName = getString(R.string.AppName);
        local.forceUpdate = true;
        answer.setMessageObject(local, null, false, false, false);
        answer.requestLayout();
        if (animated) startTransition();
    }
}
