/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import org.telegram.tlgen.*;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

import static org.telegram.messenger.AndroidUtilities.dp;

final class QuoteAttributionHeader {
    private QuoteAttributionHeader() {}

    static ImageReceiver addTo(LinearLayout card, ChatActivity chatActivity,
            Theme.ResourcesProvider resourcesProvider, int wallpaperColor,
            boolean hideIdentity, boolean hideDate, String dateLabel) {
        Context context = card.getContext();
        int serviceBackground = Theme.getColor(Theme.key_chat_serviceBackground, resourcesProvider);
        int accentColor = Theme.getColor(Theme.key_chat_serviceLink, resourcesProvider);
        int textColor = Theme.getColor(Theme.key_chat_serviceText, resourcesProvider);
        boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        int bubbleColor = ColorUtils.compositeColors(serviceBackground, wallpaperColor);
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{
                        ColorUtils.blendARGB(bubbleColor, accentColor, dark ? 0.20f : 0.11f),
                        bubbleColor,
                        ColorUtils.blendARGB(bubbleColor, wallpaperColor, dark ? 0.06f : 0.03f)
                }
        );
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), ColorUtils.setAlphaComponent(accentColor, dark ? 72 : 44));

        View stripe = new View(context);
        stripe.setBackground(Theme.createRoundRectDrawable(dp(2), accentColor));
        stripe.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        String sourceTitle;
        BackupImageView avatar = null;
        ImageReceiver receiver = null;
        if (hideIdentity) {
            sourceTitle = LocaleController.getString(R.string.NM_Quote_Label);
        } else {
            TLGen_Chat chat = chatActivity.getCurrentChat();
            TLGen_User user = chat == null ? chatActivity.getCurrentUser() : null;
            TLObject peer = chat != null ? chat : user;
            sourceTitle = chat != null ? chat.title : user != null
                    ? UserObject.getUserName(user) : LocaleController.getString(R.string.AppName);
            avatar = new BackupImageView(context);
            avatar.setRoundRadius(dp(21));
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            AvatarDrawable fallback = new AvatarDrawable(resourcesProvider);
            if (peer != null) {
                int account = chatActivity.getCurrentAccount();
                receiver = avatar.getImageReceiver();
                receiver.setCurrentAccount(account);
                receiver.setCrossfadeOnReady(false);
                receiver.setCrossfadeAlpha((byte) 0);
                fallback.setInfo(account, peer);
                avatar.setForUserOrChat(peer, fallback);
            } else {
                fallback.setInfo(0, sourceTitle, null);
                avatar.setImageDrawable(fallback);
            }
        }

        TextView source = label(context, sourceTitle, 16, textColor);
        source.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
        TextView date = label(context, hideDate ? "" : dateLabel, 13,
                ColorUtils.setAlphaComponent(textColor, 184));
        if (hideDate) date.setVisibility(View.GONE);

        ImageView quoteIcon = new ImageView(context);
        quoteIcon.setImageResource(R.drawable.ng_create_quote);
        quoteIcon.setScaleType(ImageView.ScaleType.CENTER);
        quoteIcon.setColorFilter(accentColor);
        quoteIcon.setBackground(Theme.createCircleDrawable(dp(32),
                ColorUtils.setAlphaComponent(accentColor, dark ? 40 : 26)));
        quoteIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        FrameLayout header = new HeaderLayout(context, stripe, avatar, source, date, quoteIcon);
        header.setBackground(background);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(8);
        card.addView(header, params);
        return receiver;
    }

    private static TextView label(Context context, String text, int size, int color) {
        TextView label = new AttributionLabel(context);
        label.setText(text);
        label.setTextColor(color);
        label.setTextSize(size);
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        label.setEllipsize(TextUtils.TruncateAt.END);
        return label;
    }

    private static final class AttributionLabel extends TextView {
        private float layoutStart;
        private float fitScale = 1f;

        AttributionLabel(Context context) {
            super(context);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            layoutStart = 0;
            fitScale = 1f;
            Layout layout = getLayout();
            if (getMaxLines() == 1 || layout == null || getWidth() == 0) {
                return;
            }
            float layoutEnd = getWidth();
            for (int line = 0; line < layout.getLineCount(); line++) {
                layoutStart = Math.min(layoutStart, layout.getLineLeft(line));
                layoutEnd = Math.max(layoutEnd, layout.getLineRight(line));
            }
            fitScale = getWidth() / (layoutEnd - layoutStart);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            Layout layout = getLayout();
            if (fitScale == 1f || layout == null) {
                super.onDraw(canvas);
                return;
            }
            layout.getPaint().setColor(getCurrentTextColor());
            int save = canvas.save();
            canvas.scale(fitScale, 1f);
            canvas.translate(-layoutStart, 0);
            layout.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private static final class HeaderLayout extends FrameLayout {
        private final View stripe;
        private final BackupImageView avatar;
        private final TextView source;
        private final TextView date;
        private final ImageView quoteIcon;
        private final LinearLayout labels;

        HeaderLayout(Context context, View stripe, BackupImageView avatar, TextView source,
                TextView date, ImageView quoteIcon) {
            super(context);
            this.stripe = stripe;
            this.avatar = avatar;
            this.source = source;
            this.date = date;
            this.quoteIcon = quoteIcon;
            setMinimumHeight(dp(68));

            labels = new LinearLayout(context);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setGravity(Gravity.CENTER_VERTICAL);
            labels.addView(source, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            labels.addView(date, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            addView(stripe, new LayoutParams(dp(3), dp(40)));
            if (avatar != null) {
                addView(avatar, new LayoutParams(dp(42), dp(42)));
            }
            addView(labels, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
            addView(quoteIcon, new LayoutParams(dp(32), dp(32)));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                    ? Integer.MAX_VALUE : MeasureSpec.getSize(widthMeasureSpec);
            int labelsStart = dp(avatar == null ? 17 : 69);
            int labelsEnd = dp(49);
            boolean titleOnly = date.getVisibility() == View.GONE;
            int minimumTextWidth = Math.round((titleOnly ? 3 : 6) * source.getTextSize());
            int labelWidth = width - labelsStart - labelsEnd;
            boolean stacked = labelWidth < minimumTextWidth;
            boolean wrap = stacked || getResources().getConfiguration().fontScale > 1f;
            boolean wrapDate = !titleOnly && (wrap || Layout.getDesiredWidth(date.getText(), date.getPaint()) > labelWidth);
            setMultiline(source, wrap);
            setMultiline(date, wrapDate);

            int stripeWidth = Math.min(dp(3), width);
            int stripeStart = width < dp(59) ? 0 : dp(8);
            int avatarStart = width < dp(59) ? Math.min(dp(5), width) : dp(17);
            int avatarSize = Math.min(dp(42), width - avatarStart);
            int iconSize = Math.min(dp(32), width);
            int iconEnd = Math.min(dp(10), width - iconSize);
            int leadingEdge = avatar == null ? stripeStart + stripeWidth : avatarStart + avatarSize;
            boolean separateIcon = stacked && leadingEdge + dp(7) > width - iconEnd - iconSize;
            int glyphRowHeight = dp(56);
            int verticalGravity = stacked ? Gravity.TOP : Gravity.CENTER_VERTICAL;

            position(stripe, stripeWidth, dp(40), Gravity.START | verticalGravity,
                    stripeStart, 0, stacked ? (glyphRowHeight - dp(40)) / 2 : 0, 0);
            if (avatar != null) {
                position(avatar, avatarSize, avatarSize, Gravity.START | verticalGravity,
                        avatarStart, 0, stacked ? (glyphRowHeight - avatarSize) / 2 : 0, 0);
            }
            quoteIcon.setScaleType(iconSize < dp(24) ? ImageView.ScaleType.CENTER_INSIDE : ImageView.ScaleType.CENTER);
            int iconTop = separateIcon ? glyphRowHeight
                    : stacked ? (glyphRowHeight - iconSize) / 2 : 0;
            position(quoteIcon, iconSize, iconSize, Gravity.END | verticalGravity, 0, iconEnd, iconTop, 0);

            int textPadding = wrap || wrapDate ? dp(8) : 0;
            int labelsTop = textPadding;
            if (stacked) {
                int roomForLetters = Math.round(2 * source.getTextSize());
                labelsStart = labelsEnd = Math.min(dp(12), Math.max(0, (width - roomForLetters) / 2));
                labelsTop = separateIcon ? iconTop + iconSize + dp(6) : glyphRowHeight;
            }
            position(labels, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
                    Gravity.START | (wrapDate ? Gravity.TOP : verticalGravity), labelsStart, labelsEnd, labelsTop, textPadding);
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        private static void setMultiline(TextView label, boolean multiline) {
            if ((label.getMaxLines() != 1) == multiline) return;
            label.setSingleLine(!multiline);
            label.setIncludeFontPadding(multiline);
            label.setEllipsize(multiline ? null : TextUtils.TruncateAt.END);
        }

        private void position(View child, int width, int height, int gravity,
                int start, int end, int top, int bottom) {
            LayoutParams params = (LayoutParams) child.getLayoutParams();
            params.width = width;
            params.height = height;
            params.gravity = gravity;
            params.setMarginStart(start);
            params.setMarginEnd(end);
            params.topMargin = top;
            params.bottomMargin = bottom;
            params.resolveLayoutDirection(getLayoutDirection());
        }
    }
}
