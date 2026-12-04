/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.icu.text.BreakIterator;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

import java.util.ArrayList;
import java.util.List;

import app.nimarkogram.messenger.AppConfig;

final class QuotePrivacyView {
    private static final int AVATAR_SIZE = 42;
    private static final int AVATAR_GAP = 6;

    private QuotePrivacyView() {}

    static String body(MessageObject message) {
        String text = message.messageOwner.message;
        if (TextUtils.isEmpty(text) || message.isRestrictedMessage || message.messageOwner.action != null) {
            return "";
        }
        return redactSpoilers(text, message.messageOwner.entities);
    }

    private static String redactSpoilers(String text, List<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.isEmpty()) return text;
        char[] display = null;
        for (TLRPC.MessageEntity entity : entities) {
            if (!(entity instanceof TLRPC.TL_messageEntitySpoiler) || entity.length <= 0) continue;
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
        return redactSpoilers(snippet, header.quote_entities);
    }

    private static String commonSafeText(String a, String b) {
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

    static void addRow(LinearLayout card, Theme.ResourcesProvider theme,
                       List<MessageObject> messages, String[] bodies, QuotePrivacy privacy, int index,
                       MessageObject reply, ArrayList<ImageReceiver> receivers) {
        Context context = card.getContext();
        MessageObject message = messages.get(index);
        boolean hideIdentity = privacy.hides(QuotePrivacy.AVATARS);
        boolean outgoing = !hideIdentity && message.isOutOwner();
        long sender = hideIdentity ? 0 : senderId(message);
        boolean joinsAbove = !hideIdentity && joinsAlbum(messages, index, -1, sender, outgoing);
        boolean joinsBelow = !hideIdentity && joinsAlbum(messages, index, 1, sender, outgoing);
        int textColor = Theme.getColor(outgoing ? Theme.key_chat_messageTextOut
                : Theme.key_chat_messageTextIn, theme);
        int detailColor = Theme.getColor(outgoing ? Theme.key_chat_outTimeText
                : Theme.key_chat_inTimeText, theme);
        int accent = Theme.getColor(outgoing ? Theme.key_chat_outReplyLine
                : Theme.key_chat_inReplyLine, theme);
        int fill = Theme.getColor(outgoing ? Theme.key_chat_outBubble : Theme.key_chat_inBubble, theme);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.START | Gravity.BOTTOM);
        row.setBaselineAligned(false);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.gravity = outgoing ? Gravity.END : Gravity.START;
        if (outgoing) rowParams.setMarginStart(dp(8));
        else rowParams.setMarginEnd(dp(8));
        rowParams.bottomMargin = dp(joinsBelow ? 0 : 4);

        CaptionBubble bubble = new CaptionBubble(context);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setGravity(Gravity.START);
        boolean tailOnRight = LocaleController.isRTL ? !outgoing : outgoing;
        bubble.setPadding(dp(tailOnRight ? 9 : 15), dp(8), dp(tailOnRight ? 15 : 9), dp(9));
        LinearLayout.LayoutParams bubbleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        if (sender != 0 && (!outgoing || message.isFromGroup())) {
            MessagesController controller = MessagesController.getInstance(message.currentAccount);
            TLObject peer = sender > 0 ? controller.getUser(sender) : controller.getChat(-sender);
            if (peer != null) {
                if (!outgoing && message.needDrawAvatar()) {
                    if (joinsBelow) {
                        bubbleParams.setMarginStart(dp(AVATAR_SIZE) + dp(AVATAR_GAP));
                    } else {
                        addAvatar(row, theme, message.currentAccount, peer, receivers);
                    }
                }
                if (!joinsAbove) {
                    addSenderName(bubble, theme, controller, peer, outgoing);
                }
            }
        }

        if (reply != null && !privacy.hides(QuotePrivacy.REPLIES) && !privacy.isWholeMessageMasked(index)) {
            TLRPC.MessageReplyHeader header = message.messageOwner.reply_to;
            int excerptStart = replyExcerptStart(header, reply.messageOwner.message);
            String snippet = replyExcerpt(header, body(reply), excerptStart);
            int referencedIndex = selectedReplyIndex(messages, reply);
            if (referencedIndex >= 0 && !snippet.isEmpty()) {
                MessageObject selected = messages.get(referencedIndex);
                excerptStart = replyExcerptStart(header, selected.messageOwner.message);
                String selectedBody = commonSafeText(body(selected),
                        privacy.displayText(referencedIndex, bodies[referencedIndex], ""));
                snippet = commonSafeText(snippet, replyExcerpt(header, selectedBody, excerptStart));
            }
            if (!snippet.isEmpty()) {
                int ink = Theme.getColor(outgoing ? Theme.key_chat_outReplyMessageText : Theme.key_chat_inReplyMessageText, theme);
                TextView replyView = new TextView(context) {
                    private final Drawable stripe = Theme.createRoundRectDrawable(dp(2), accent);

                    @Override protected void onDraw(Canvas canvas) {
                        final int inset = dp(2), width = dp(3), top = dp(3);
                        final int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? getWidth() - inset - width : inset;
                        stripe.setBounds(left, top, left + width, getHeight() - top);
                        stripe.draw(canvas);
                        super.onDraw(canvas);
                    }
                };
                replyView.setText(snippet);
                replyView.setTextColor(ink);
                replyView.setTextSize(13);
                if (referencedIndex >= 0) applyMaskInk(replyView, snippet, privacy, referencedIndex, excerptStart);
                replyView.setMaxLines(2);
                replyView.setEllipsize(TextUtils.TruncateAt.END);
                replyView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                replyView.setPaddingRelative(dp(10), dp(5), dp(8), dp(5));
                replyView.setBackground(Theme.createRoundRectDrawable(dp(7),
                        ColorUtils.blendARGB(fill, accent, .09f)));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.bottomMargin = dp(5);
                bubble.addView(replyView, rp);
            }
        }

        boolean thumbnail = !privacy.isMasked(index) && addThumbnail(bubble, message, receivers);
        String body = privacy.isWholeMessageMasked(index)
                ? LocaleController.getString(R.string.NM_Quote_Masked)
                : privacy.displayText(index, bodies[index], "");
        if (body.isEmpty() && !thumbnail) body = LocaleController.getString(R.string.NM_Quote_Attachment);
        if (!body.isEmpty()) {
            TextView paragraph = text(context, body, privacy.isWholeMessageMasked(index) ? detailColor : textColor, SharedConfig.fontSize);
            applyMaskInk(paragraph, body, privacy, index, 0);
            paragraph.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            paragraph.setTextAlignment(View.TEXT_ALIGNMENT_TEXT_START);
            paragraph.setLineSpacing(0, 1.08f);
            bubble.hasMediaCaption = thumbnail;
            boolean captionAbove = thumbnail && captionAboveMedia(messages, message);
            if (thumbnail) paragraph.setPadding(0, captionAbove ? 0 : dp(5), 0, captionAbove ? dp(5) : 0);
            int position = captionAbove ? bubble.getChildCount() - 1 : -1;
            bubble.addView(paragraph, position, new LinearLayout.LayoutParams(-1, -2));
        }

        if (!privacy.hides(QuotePrivacy.DATES) && message.messageOwner.date > 0) {
            TextView time = text(context, LocaleController.getInstance().getFormatterDay()
                    .format(message.messageOwner.date * 1000L), detailColor, 12);
            time.setFontFeatureSettings("tnum");
            time.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
            LinearLayout.LayoutParams footer = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            footer.topMargin = dp(2);
            bubble.addView(time, footer);
        }

        boolean roundBottom = joinsBelow || thumbnail && (joinsAbove || body.isEmpty());
        bubble.setBackground(new BubbleBackground(outgoing, joinsAbove, joinsBelow, roundBottom, fill));
        row.addView(bubble, bubbleParams);
        card.addView(row, rowParams);
    }

    private static final class CaptionBubble extends LinearLayout {
        private boolean hasMediaCaption;

        CaptionBubble(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            if (hasMediaCaption && MeasureSpec.getMode(widthSpec) != MeasureSpec.EXACTLY) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY), heightSpec);
            }
        }
    }

    private static boolean captionAboveMedia(List<MessageObject> selected, MessageObject message) {
        if (message.messageOwner.invert_media) return true;
        long group = message.getGroupIdForUse();
        if (group == 0) return false;
        long dialog = QuoteCreator.dialogId(message.messageOwner);
        for (MessageObject member : selected) {
            if (member.currentAccount == message.currentAccount && member.messageOwner.invert_media
                    && member.getGroupIdForUse() == group && QuoteCreator.dialogId(member.messageOwner) == dialog) {
                return true;
            }
        }
        return false;
    }

    private static long senderId(MessageObject message) {
        long sender = message.getFromChatId();
        return sender != 0 ? sender : QuoteCreator.dialogId(message.messageOwner);
    }

    private static boolean joinsAlbum(List<MessageObject> messages, int index, int direction,
                                      long sender, boolean outgoing) {
        MessageObject message = messages.get(index);
        long group = message.getGroupIdForUse();
        if (group == 0) return false;

        long dialog = QuoteCreator.dialogId(message.messageOwner);
        for (int i = index + direction; i >= 0 && i < messages.size(); i += direction) {
            MessageObject neighbor = messages.get(i);
            if (neighbor.currentAccount == message.currentAccount && neighbor.getGroupIdForUse() == group
                    && QuoteCreator.dialogId(neighbor.messageOwner) == dialog) {
                return neighbor.isOutOwner() == outgoing && senderId(neighbor) == sender;
            }
        }
        return false;
    }

    private static void addAvatar(LinearLayout row, Theme.ResourcesProvider theme, int account,
                                  TLObject peer, ArrayList<ImageReceiver> receivers) {
        BackupImageView avatar = new BackupImageView(row.getContext());
        avatar.setRoundRadius(dp(AVATAR_SIZE / 2));
        avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ImageReceiver receiver = avatar.getImageReceiver();
        receiver.setCurrentAccount(account);
        receiver.setCrossfadeOnReady(false);
        receivers.add(receiver);
        AvatarDrawable fallback = new AvatarDrawable(theme);
        fallback.setInfo(account, peer);
        avatar.setForUserOrChat(peer, fallback);
        LinearLayout.LayoutParams gutter = new LinearLayout.LayoutParams(dp(AVATAR_SIZE), dp(AVATAR_SIZE));
        gutter.setMarginEnd(dp(AVATAR_GAP));
        gutter.bottomMargin = dp(2);
        row.addView(avatar, gutter);
    }

    private static void addSenderName(LinearLayout bubble, Theme.ResourcesProvider theme,
                                      MessagesController controller, TLObject peer, boolean outgoing) {
        String name;
        int colorId;
        if (peer instanceof TLRPC.User) {
            TLRPC.User user = (TLRPC.User) peer;
            name = UserObject.getUserName(user);
            colorId = UserObject.getColorId(user);
        } else {
            TLRPC.Chat chat = (TLRPC.Chat) peer;
            name = chat.title;
            colorId = ChatObject.getColorId(chat);
        }
        if (TextUtils.isEmpty(name)) return;
        int nameKey = outgoing ? Theme.key_chat_outForwardedNameText : Theme.key_chat_inForwardedNameText;
        int ink = Theme.getColor(nameKey, theme);
        if (!outgoing && colorId >= 0 && colorId < Theme.keys_avatar_nameInMessage.length) {
            ink = Theme.getColor(Theme.keys_avatar_nameInMessage[colorId], theme);
        } else if (!outgoing && controller.peerColors != null) {
            MessagesController.PeerColor color = controller.peerColors.getColor(colorId);
            if (color != null) ink = color.getColor(0, theme);
        }
        TextView label = text(bubble.getContext(), name, ink, 13);
        label.setTypeface(AndroidUtilities.bold());
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        LinearLayout.LayoutParams header = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        header.bottomMargin = dp(4);
        bubble.addView(label, header);
    }

    private static final class BubbleBackground extends Drawable {
        private final MessageDrawable shape;
        private final boolean outgoing;
        private final int tailInset;

        BubbleBackground(boolean outgoing, boolean topNear, boolean bottomNear, boolean roundBottom, int fill) {
            this.outgoing = outgoing;
            tailInset = roundBottom ? dp(8) - dp(2) : 0;
            shape = new MessageDrawable(roundBottom ? MessageDrawable.TYPE_MEDIA : MessageDrawable.TYPE_TEXT,
                    outgoing, false);
            shape.overrideColor = fill;
            shape.paint.setColor(fill);
            shape.setTopBottomNear(topNear, bottomNear);
        }

        @Override protected void onBoundsChange(Rect bounds) {
            shape.setBounds(bounds.left + (outgoing ? 0 : tailInset), bounds.top,
                    bounds.right - (outgoing ? tailInset : 0), bounds.bottom);
        }

        @Override public void draw(Canvas canvas) {
            int save = canvas.save();
            if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
                canvas.translate(getBounds().left + getBounds().right, 0);
                canvas.scale(-1, 1);
            }
            shape.draw(canvas, shape.paint);
            canvas.restoreToCount(save);
        }

        @Override public boolean onLayoutDirectionChanged(int layoutDirection) {
            return true;
        }

        @Override public void setAlpha(int alpha) {
            shape.paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter colorFilter) {
            shape.paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static void applyMaskInk(TextView view, String safe, QuotePrivacy privacy, int index, int sourceStart) {
        if (!privacy.isMasked(index) || privacy.isWholeMessageMasked(index)) return;
        android.text.SpannableString projected = new android.text.SpannableString(safe);
        privacy.forEachPartialRange(index, (sourceA, sourceB) -> {
            int a = Math.max(0, sourceA - sourceStart);
            int b = Math.min(safe.length(), sourceB - sourceStart);
            for (int i = a; i < Math.min(b, safe.length()); ) {
                if (safe.charAt(i) != '\u2588') { i++; continue; }
                int end = i + 1;
                while (end < b && end < safe.length() && safe.charAt(end) == '\u2588') end++;
                MaskInk ink = new MaskInk();
                if (android.os.Build.VERSION.SDK_INT >= 30) ink.setContentDescription(LocaleController.getString(R.string.NM_Quote_Masked));
                projected.setSpan(ink, i, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = end;
            }
        });
        view.setText(projected);
    }

    private static final class MaskInk extends android.text.style.ReplacementSpan {
        @Override public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end,
                                     android.graphics.Paint.FontMetricsInt metrics) {
            if (metrics != null) paint.getFontMetricsInt(metrics);
            return (int) Math.ceil(paint.getTextSize() * 2.15f);
        }

        @Override public void draw(android.graphics.Canvas canvas, CharSequence text, int start, int end, float x,
                                   int top, int baseline, int bottom, android.graphics.Paint paint) {
            float em = paint.getTextSize();
            int saved = paint.getAlpha();
            paint.setAlpha(Math.round(saved * .72f));
            canvas.drawRoundRect(x, baseline - em * .73f, x + (float) Math.ceil(em * 2.15f), baseline - em * .04f,
                    em * .17f, em * .17f, paint);
            paint.setAlpha(saved);
        }
    }

    private static boolean addThumbnail(LinearLayout bubble, MessageObject message,
                                        ArrayList<ImageReceiver> receivers) {
        TLRPC.MessageMedia media = message.messageOwner.media;
        long dialog = QuoteCreator.dialogId(message.messageOwner);
        TLRPC.Chat chat = dialog < 0 ? MessagesController.getInstance(message.currentAccount).getChat(-dialog) : null;
        if (media == null || media.spoiler || message.messageOwner.restriction_reason != null && !message.messageOwner.restriction_reason.isEmpty()
                || chat != null && chat.restriction_reason != null && !chat.restriction_reason.isEmpty()
                || AppConfig.isMsgFiltersHideAll() || AppConfig.isMsgFiltersHideFromBlocked()
                || !media.extended_media.isEmpty()) return false;
        TLObject asset;
        TLRPC.PhotoSize size;
        if (media instanceof TLRPC.TL_messageMediaPhoto && media.photo != null) {
            return addPhoto(bubble, message, media.photo, receivers);
        } else if (media instanceof TLRPC.TL_messageMediaDocument && media.document != null
                && (message.isVideo() || message.isGif() || MessageObject.isRoundVideoMessage(message.messageOwner))) {
            asset = media.document;
            size = FileLoader.getClosestPhotoSizeWithSize(media.document.thumbs, 640, false, null, true);
        } else {
            return false;
        }
        if (size == null || size.w <= 0 || size.h <= 0) return false;
        ImageLocation location = ImageLocation.getForObject(size, asset);
        if (location == null) return false;
        BackupImageView thumbnail = new BackupImageView(bubble.getContext());
        ImageReceiver receiver = thumbnail.getImageReceiver();
        receiver.setCurrentAccount(message.currentAccount);
        receiver.setCrossfadeOnReady(false);
        receivers.add(receiver);
        thumbnail.setRoundRadius(dp(6));
        thumbnail.setImage(location, "320_320", (Drawable) null, asset);
        bubble.addView(thumbnail, new LinearLayout.LayoutParams(dp(184),
                dp(Math.max(64, Math.min(184, (int) (184f * size.h / size.w))))));
        return true;
    }

    private static boolean addPhoto(LinearLayout bubble, MessageObject message, TLRPC.Photo photo,
                                    ArrayList<ImageReceiver> receivers) {
        List<TLRPC.PhotoSize> sizes = message.photoThumbsObject == photo && message.photoThumbs != null
                && !message.photoThumbs.isEmpty() ? message.photoThumbs : photo.sizes;
        if (sizes == null) return false;
        ArrayList<TLRPC.PhotoSize> regular = new ArrayList<>();
        TLRPC.PhotoSize strip = null;
        for (TLRPC.PhotoSize s : sizes) {
            if (s instanceof TLRPC.TL_photoStrippedSize) {
                if (s.bytes != null && s.bytes.length > 3 && s.bytes.length <= 65536
                        && s.bytes[0] == 1 && s.bytes[1] != 0 && s.bytes[2] != 0) strip = s;
            } else if (s != null && s.location != null && s.w > 0 && s.h > 0) {
                regular.add(s);
            }
        }
        TLRPC.PhotoSize main = FileLoader.getClosestPhotoSizeWithSize(regular,
                message.mediaExists ? AndroidUtilities.getPhotoSize(true) : 640, false, null, true);
        Bitmap embedded = strip == null ? null : ImageLoader.getStrippedPhotoBitmap(strip.bytes, null);
        if (embedded != null && (embedded.getWidth() <= 1 || embedded.getHeight() <= 1)) embedded = null;
        if (main == null && embedded == null) return false;
        BackupImageView view = new BackupImageView(bubble.getContext());
        ImageReceiver image = view.getImageReceiver();
        image.setCurrentAccount(message.currentAccount);
        image.setCrossfadeOnReady(false);
        view.setRoundRadius(dp(6));
        if (main == null) {
            view.setImageBitmap(embedded);
        } else {
            TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(regular, 40, false, main, true);
            if (small != null && Math.max(small.w, small.h) >= Math.max(main.w, main.h)) small = null;
            image.setImage(ImageLocation.getForPhoto(main, photo), "320_320", ImageLocation.getForPhoto(small, photo),
                    "80_80_b", embedded == null ? null : new BitmapDrawable(view.getResources(), embedded),
                    main.size, null, message, message.shouldEncryptPhotoOrVideo() ? ImageLoader.CACHE_TYPE_ENCRYPTED : ImageLoader.CACHE_TYPE_NONE);
        }
        receivers.add(image);
        int w = main != null ? main.w : embedded.getWidth();
        int h = main != null ? main.h : embedded.getHeight();
        bubble.addView(view, new LinearLayout.LayoutParams(dp(184), dp(Math.max(64, Math.min(184, (int) (184f * h / w))))));
        return true;
    }

    private static TextView text(Context context, String value, int color, int size) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        return view;
    }

    private static int dp(int value) {
        return AndroidUtilities.dp(value);
    }
}
