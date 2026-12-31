/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.preferences.components;

import org.telegram.tlgen.*;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.drawable.Drawable;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.Emoji;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;

import java.lang.ref.WeakReference;

import app.nimarkogram.messenger.AppConfig;

public class StickerSizePreviewCell extends SettingsPreview {
    private static final String PACK = "pack7_by_Pascal_Stickers_bot";
    private static final int INDEX = 32;
    private static final String ROCKET = "🚀";
    private static final String AUTHOR = "Elon Musk";
    private final int account;
    private final long ownerId;
    private final StickerCell sticker;
    private final PreviewMessageCell answer;
    private final int date = PreviewMessageCell.evening();
    private boolean requested;
    private int attempts;
    private long currentId;
    private TLRPC.Document pending;

    public StickerSizePreviewCell(Context context, BaseFragment owner, INavigationLayout layout) {
        super(context, owner, layout, rows(context, owner));
        account = owner == null ? UserConfig.selectedAccount : owner.getCurrentAccount();
        ownerId = UserConfig.getInstance(account).getClientUserId();
        sticker = (StickerCell) getCells()[0];
        answer = (PreviewMessageCell) getCells()[1];
        bindSticker(document(MediaDataController.getInstance(account).getStickerSetByName(PACK)), false);
    }

    private static ChatMessageCell[] rows(Context context, BaseFragment owner) {
        int account = owner == null ? UserConfig.selectedAccount : owner.getCurrentAccount();
        Theme.ResourcesProvider colors = owner == null ? null : owner.getResourceProvider();
        return new ChatMessageCell[]{
                new StickerCell(context, account, colors), new PreviewMessageCell(context, account, colors)
        };
    }

    private static TLRPC.Document document(TLRPC.TL_messages_stickerSet set) {
        if (set == null || set.documents == null || set.documents.size() <= INDEX) return null;
        TLRPC.Document doc = set.documents.get(INDEX);
        if (doc == null || doc.id == 0) return null;
        return MessageObject.isStickerDocument(doc) || MessageObject.isAnimatedStickerDocument(doc, true)
                || MessageObject.isVideoSticker(doc) ? doc : null;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (ownerId != UserConfig.getInstance(account).getClientUserId()) return;
        if (pending != null) {
            bindSticker(pending, false);
            pending = null;
        }
        if (currentId != 0) return;
        MediaDataController controller = MediaDataController.getInstance(account);
        TLRPC.Document cachedDoc = document(controller.getStickerSetByName(PACK));
        if (cachedDoc != null) {
            bindSticker(cachedDoc, false);
            return;
        }
        if (requested || attempts >= 2) return;
        attempts++;
        requested = true;
        TLGen_InputStickerSet_inputStickerSetShortName pack = new TLGen_InputStickerSet_inputStickerSetShortName();
        pack.short_name = PACK;
        WeakReference<StickerSizePreviewCell> ref = new WeakReference<>(this);
        TLRPC.TL_messages_stickerSet cached = controller.getStickerSet(pack, null, false, set -> {
            StickerSizePreviewCell cell = ref.get();
            if (cell != null) {
                cell.requested = false;
                cell.accept(document(set));
            }
        });
        accept(document(cached));
    }

    private void accept(TLRPC.Document doc) {
        if (doc == null || doc.id == currentId || ownerId != UserConfig.getInstance(account).getClientUserId()) return;
        if (isAttachedToWindow()) bindSticker(doc, true);
        else pending = doc;
    }

    private TLRPC.Document fallbackDocument() {
        TLRPC.TL_document doc = new TLRPC.TL_document();
        doc.date = date;
        doc.mime_type = "image/webp";
        doc.file_reference = new byte[0];
        TLRPC.TL_documentAttributeSticker attr = new TLRPC.TL_documentAttributeSticker();
        attr.alt = ROCKET;
        doc.attributes.add(attr);
        TLRPC.TL_documentAttributeImageSize size = new TLRPC.TL_documentAttributeImageSize();
        size.w = size.h = 512;
        doc.attributes.add(size);
        return doc;
    }

    private static TLRPC.TL_messageReplyHeader replyTo(int id) {
        TLRPC.TL_messageReplyHeader reply = new TLRPC.TL_messageReplyHeader();
        reply.flags = 16;
        reply.reply_to_msg_id = id;
        return reply;
    }

    private void bindSticker(TLRPC.Document doc, boolean animated) {
        if (animated) prepareTransition();
        currentId = doc == null ? 0 : doc.id;
        TLRPC.TL_message original = PreviewMessageCell.text(1, date, false, getString(R.string.NM_StickerSizePreviewReply));
        TLRPC.TL_message media = PreviewMessageCell.text(2, date + 10, true, "");
        media.media = new TLRPC.TL_messageMediaDocument();
        media.media.flags = 1;
        media.media.document = doc == null ? fallbackDocument() : doc;
        media.flags |= TLRPC.MESSAGE_FLAG_REPLY;
        media.reply_to = replyTo(original.id);
        media.replyMessage = original;
        MessageObject sent = PreviewMessageCell.sample(account, media);
        sent.customReplyName = AUTHOR;
        sent.useCustomPhoto = doc == null;
        sticker.setMessageObject(sent, null, false, false, false);
        TLRPC.TL_message reply = PreviewMessageCell.text(3, date + 120, false, getString(R.string.NM_StickerSizePreviewText));
        reply.flags |= TLRPC.MESSAGE_FLAG_REPLY;
        reply.reply_to = replyTo(media.id);
        MessageObject received = PreviewMessageCell.sample(account, reply);
        received.customReplyName = AUTHOR;
        received.replyMessageObject = sent;
        answer.setMessageObject(received, null, false, false, false);
        if (animated) startTransition();
    }

    private static final class StickerCell extends PreviewMessageCell {
        private final Drawable rocket;
        private float size = AppConfig.stickerSize;

        StickerCell(Context context, int account, Theme.ResourcesProvider colors) {
            super(context, account, colors);
            Drawable emoji = Emoji.getEmojiDrawable(ROCKET);
            rocket = emoji != null ? emoji : ContextCompat.getDrawable(context, R.drawable.ads_info_rocket);
        }

        @Override protected int getStickerSide() {
            int width = getParentWidth();
            int side = stickerSideForWidth(width, size);
            int largest = stickerSideForWidth(width, AppConfig.STICKER_SIZE_MAX);
            int limit = Math.max(1, width - dp(28));
            return Math.max(1, largest > limit ? Math.round(side * (limit / (float) largest)) : side);
        }

        void setSize(float value) {
            int before = getStickerSide();
            size = value;
            if (getStickerSide() != before) refresh();
        }

        @Override protected Drawable localMediaThumbnail() {
            return rocket;
        }
    }

    void setSize(float value) {
        if (sticker.size != value && transitioning()) finishTransition();
        sticker.setSize(value);
    }

    public void update() {
        sticker.invalidate();
        startTransition();
    }
}
