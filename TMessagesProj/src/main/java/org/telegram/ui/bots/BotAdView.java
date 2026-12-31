/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.bots;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.net.Uri;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AnimatedLinearLayout;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.ForegroundColorSpanThemable;

import app.nimarkogram.messenger.icons.IconResources;

public class BotAdView extends FrameLayout implements AnimatedLinearLayout.ClippedPanel {

    private final LinearLayout layout;
    private final LinearLayout titleLayout;
    private CharSequence adLabel;
    private CharSequence combinedTitle;
    private boolean separateName;
    private MessageObject boundMessage;
    private String boundTitle, boundUrl;
    private boolean touching;
    private int panelHeight = -1;
    private final Rect visibleBounds = new Rect();
    private long iconGeneration = Long.MIN_VALUE;
    private final Theme.ResourcesProvider resourcesProvider;
    public final BackupImageView imageView;
    public final ImageView closeView;
    public final TextView titleView;
    public final TextView channelTitleView;
    public final TextView removeView;
    public final LinkSpanDrawable.LinksTextView textView;

    public BotAdView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setBaselineAligned(false);
        final boolean rtl = LocaleController.isRTL;
        layout.setPadding(dp(rtl ? 8 : 16), dp(5), dp(rtl ? 16 : 8), dp(5));
        ScaleStateListAnimator.apply(layout, .025f, 1.4f);
        addView(layout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));

        ThemeBind.selectorBackground(this, Theme.createRadSelectorDrawable(Theme.multAlpha(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider), .1f), 0, 0), null, ThemeBind.multAlpha(Theme.key_featuredStickers_addButton, .1f), resourcesProvider);

        LinearLayout textLayout = new LinearLayout(context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
                    fitTitle(MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        textLayout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(textLayout, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1, Gravity.TOP));

        titleLayout = new LinearLayout(context);
        titleLayout.setBaselineAligned(false);
        titleLayout.setGravity(LayoutHelper.getAbsoluteGravityStart() | Gravity.CENTER_VERTICAL);
        titleLayout.setOrientation(LinearLayout.HORIZONTAL);
        textLayout.addView(titleLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, Gravity.LEFT | Gravity.TOP, 0, 0, 0, 0));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        titleView.setTypeface(AndroidUtilities.bold());
        titleLayout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, Gravity.CENTER_VERTICAL));
        NotificationCenter.listenEmojiLoading(titleView);

        removeView = new TextView(context);
        removeView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        ThemeBind.textColor(removeView, Theme.key_featuredStickers_addButton, resourcesProvider);
        ScaleStateListAnimator.apply(removeView, .1f, 1.5f);
        removeView.setPadding(dp(6.33f), 0, dp(6.33f), 0);
        ThemeBind.fillBackground(removeView, Theme.createRoundRectDrawable(dp(9), Theme.multAlpha(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider), .10f)), ThemeBind.multAlpha(Theme.key_featuredStickers_addButton, .10f), resourcesProvider);
        removeView.setText(LocaleController.getString(R.string.BotAdWhat));
        removeView.setGravity(Gravity.CENTER);
        removeView.setMinHeight(dp(17));
        titleLayout.addView(removeView, rtl ? 0 : -1,
                LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                        LayoutHelper.getAbsoluteGravityStart() | Gravity.CENTER_VERTICAL, rtl ? 0 : 5, 0, rtl ? 5 : 0, 0));

        channelTitleView = new TextView(context);
        channelTitleView.setGravity(LayoutHelper.getAbsoluteGravityStart());
        channelTitleView.setVisibility(View.GONE);
        channelTitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        ThemeBind.textColor(channelTitleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        channelTitleView.setTypeface(AndroidUtilities.bold());
        textLayout.addView(channelTitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 2));
        NotificationCenter.listenEmojiLoading(channelTitleView);

        textView = new LinkSpanDrawable.LinksTextView(context);
        textView.setGravity(LayoutHelper.getAbsoluteGravityStart());
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        ThemeBind.linkTextColor(textView, Theme.key_chat_messageLinkIn, resourcesProvider);
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        textLayout.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 0));
        NotificationCenter.listenEmojiLoading(textView);

        imageView = new BackupImageView(context);
        imageView.setRoundRadius(dp(4));
        imageView.setVisibility(View.GONE);
        layout.addView(imageView, rtl ? 0 : -1, LayoutHelper.createLinear(48, 48, Gravity.TOP, rtl ? 2 : 10, 0, rtl ? 10 : 2, 2));

        closeView = new ImageView(context);
        ThemeBind.selectorBackground(closeView, Theme.createSelectorDrawable(
                Theme.multAlpha(Theme.getColor(Theme.key_dialogEmptyImage, resourcesProvider), .20f),
                Theme.RIPPLE_MASK_CIRCLE_20DP), null, ThemeBind.multAlpha(Theme.key_dialogEmptyImage, .20f), resourcesProvider);
        ScaleStateListAnimator.apply(closeView);
        updateCloseIcon();
        closeView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        closeView.setContentDescription(LocaleController.getString(R.string.Close));
        ThemeBind.colorFilter(closeView, ThemeBind.blend(Theme.key_chat_topPanelClose,
                Theme.key_windowBackgroundWhiteBlackText, .35f), resourcesProvider, PorterDuff.Mode.SRC_IN);
        closeView.setVisibility(View.GONE);
        layout.addView(closeView, rtl ? 0 : -1, LayoutHelper.createLinear(40, 40, Gravity.TOP, rtl ? 0 : 2, 0, rtl ? 2 : 0, 0));
    }

    private void updateCloseIcon() {
        long generation = closeView.getResources() instanceof IconResources icons ? icons.getReplacementGeneration() : 0L;
        if (generation == iconGeneration) return;
        closeView.setImageResource(R.drawable.msg_close);
        iconGeneration = generation;
    }

    private void fitTitle(int width) {
        if (width <= 0 || combinedTitle == null) return;
        removeView.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        int room = width - removeView.getMeasuredWidth() - dp(5) - titleView.getCompoundPaddingLeft() - titleView.getCompoundPaddingRight();
        boolean stack = Layout.getDesiredWidth(adLabel, titleView.getPaint()) > room;
        if (stack != (titleLayout.getOrientation() == LinearLayout.VERTICAL)) {
            titleLayout.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams info = (LinearLayout.LayoutParams) removeView.getLayoutParams();
            boolean rtl = LocaleController.isRTL;
            info.setMargins(!stack && !rtl ? dp(5) : 0, stack && !rtl ? dp(2) : 0,
                    !stack && rtl ? dp(5) : 0, stack && rtl ? dp(2) : 0);
            removeView.setLayoutParams(info);
        }
        boolean split = !TextUtils.isEmpty(channelTitleView.getText()) && (stack
                || TextUtils.indexOf(combinedTitle, '\n') >= 0
                || Layout.getDesiredWidth(combinedTitle, titleView.getPaint()) > room);
        if (split != separateName) {
            separateName = split;
            titleView.setText(split ? adLabel : combinedTitle);
            channelTitleView.setVisibility(split ? VISIBLE : GONE);
        }
    }

    @Override
    public void updatePanelBounds(int requestedHeight, boolean visible) {
        if (visible) panelHeight = requestedHeight;
        else if (touching) cancelTouch();
        if (panelHeight < 0) return;
        final float scale = getScaleY();
        int height = panelHeight;
        if (scale > 0 && getAlpha() < 1f) {
            float pivot = getPivotY();
            height = (int) (pivot + (height * getAlpha() - pivot) / scale);
        }
        if (height >= getHeight()) {
            if (visibleBounds.right > 0) {
                visibleBounds.setEmpty();
                setClipBounds(null);
            }
        } else {
            visibleBounds.set(0, 0, getWidth(), Math.max(0, height));
            setClipBounds(visibleBounds);
        }
    }

    private boolean panelVisible() {
        return !(getParent() instanceof AnimatedLinearLayout panel) || panel.isViewVisible(this);
    }

    private boolean cancelTouch() {
        touching = false;
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try {
            return super.dispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP) {
            float y = event.getY();
            if (!panelVisible() || y < 0 || y >= getHeight() || event.getX() < 0 || event.getX() >= getWidth()
                    || visibleBounds.right > 0 && y >= visibleBounds.bottom
                    || getParent() instanceof AnimatedLinearLayout && y >= getHeight() * getAlpha()) {
                return touching && cancelTouch();
            }
            touching = action == MotionEvent.ACTION_DOWN;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            touching = false;
        }
        return super.dispatchTouchEvent(event);
    }

    public void set(ChatActivity chatActivity, MessageObject messageObject, Runnable onRemoveListener, Runnable onCloseListener) {
        if (messageObject == null) return;
        if (boundMessage != null && (boundMessage != messageObject
                || !TextUtils.equals(boundTitle, messageObject.sponsoredTitle)
                || !TextUtils.equals(boundUrl, messageObject.sponsoredUrl))) {
            if (touching) cancelTouch();
            cancelPendingInputEvents();
            setPressed(false);
        }
        boundMessage = messageObject;
        boundTitle = messageObject.sponsoredTitle;
        boundUrl = messageObject.sponsoredUrl;

        String info = LocaleController.getString(R.string.BotAdWhat);
        if (!TextUtils.equals(removeView.getText(), info)) removeView.setText(info);
        closeView.setContentDescription(LocaleController.getString(R.string.Close));

        CharSequence channel = messageObject.sponsoredTitle;
        channel = Emoji.replaceEmoji(channel, titleView.getPaint().getFontMetricsInt(), false);
        CharSequence text = messageObject.messageText;
        text = Emoji.replaceEmoji(text, textView.getPaint().getFontMetricsInt(), false);
        final String url = messageObject.sponsoredUrl;

        boolean hasImage = messageObject.sponsoredMedia != null
                ? messageObject.sponsoredMedia.document != null || messageObject.sponsoredMedia.photo != null
                : messageObject.sponsoredPhoto != null;
        if (!hasImage && imageView.getVisibility() == VISIBLE) {
            var receiver = imageView.getImageReceiver();
            if (receiver.hasImageSet() || receiver.hasPendingImageRequest()) imageView.setImageDrawable(null);
        }
        if (messageObject.sponsoredMedia != null) {
            imageView.setVisibility(View.VISIBLE);
            closeView.setVisibility(View.GONE);
            if (messageObject.sponsoredMedia.document != null) {
                TLRPC.PhotoSize thumbSize = FileLoader.getClosestPhotoSizeWithSize(messageObject.sponsoredMedia.document.thumbs, 48);
                imageView.setImage(
                    ImageLocation.getForDocument(messageObject.sponsoredMedia.document), "48_48",
                    ImageLocation.getForDocument(thumbSize, messageObject.sponsoredMedia.document), "48_48",
                    null, 0, 0, thumbSize instanceof TLRPC.TL_photoStrippedSize
                            ? "bot_ad_doc_" + messageObject.sponsoredMedia.document.dc_id + "_" + messageObject.sponsoredMedia.document.id : null
                );
            } else if (messageObject.sponsoredMedia.photo != null) {
                TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(messageObject.sponsoredMedia.photo.sizes, 48, true, null, true);
                TLRPC.PhotoSize thumbSize = FileLoader.getClosestPhotoSizeWithSize(messageObject.sponsoredMedia.photo.sizes, 48, true, photoSize, false);
                imageView.setImage(
                    ImageLocation.getForPhoto(photoSize, messageObject.sponsoredMedia.photo), "48_48",
                    ImageLocation.getForPhoto(thumbSize, messageObject.sponsoredMedia.photo), "48_48",
                    null, 0, 0, null
                );
            }
        } else if (messageObject.sponsoredPhoto != null) {
            TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(messageObject.sponsoredPhoto.sizes, 48, true, null, true);
            TLRPC.PhotoSize thumbSize = FileLoader.getClosestPhotoSizeWithSize(messageObject.sponsoredPhoto.sizes, 48, true, photoSize, false);
            imageView.setImage(
                ImageLocation.getForPhoto(photoSize, messageObject.sponsoredPhoto), "48_48",
                ImageLocation.getForPhoto(thumbSize, messageObject.sponsoredPhoto), "48_48",
                null, 0, 0, null
            );
            imageView.setVisibility(View.VISIBLE);
            closeView.setVisibility(View.GONE);
        } else {
            imageView.setVisibility(View.GONE);
            updateCloseIcon();
            closeView.setVisibility(View.VISIBLE);
        }

        SpannableStringBuilder title = new SpannableStringBuilder(LocaleController.getString(R.string.SponsoredMessageAd));
        title.setSpan(new ForegroundColorSpanThemable(Theme.key_featuredStickers_addButton, resourcesProvider), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        adLabel = title;
        combinedTitle = TextUtils.isEmpty(channel) ? title : new SpannableStringBuilder(title).append("  ").append(channel);
        channelTitleView.setText(channel);
        titleView.setText(separateName ? adLabel : combinedTitle);
        textView.setText(text);

        textView.setOnLinkPressListener(span -> {
            if (chatActivity != null) {
                chatActivity.logSponsoredClicked(messageObject, false, false);
            }
            if (span instanceof URLSpan) {
                String spanUrl = ((URLSpan) span).getURL();
                if (spanUrl != null) spanUrl = spanUrl.trim();
                if (chatActivity != null && spanUrl != null && (spanUrl.startsWith("$") || spanUrl.startsWith("#"))) {
                    chatActivity.openHashtagSearch(spanUrl, true);
                    return;
                }
            }
            span.onClick(textView);
        });
        removeView.setOnClickListener(v -> {
            if (panelVisible() && onRemoveListener != null) {
                onRemoveListener.run();
            }
        });
        setOnClickListener(v -> {
            if (!panelVisible()) return;
            if (chatActivity != null) {
                chatActivity.logSponsoredClicked(messageObject, false, false);
            }
            Browser.openUrl(getContext(), Uri.parse(url), true, false, false, null, null, false, MessagesController.getInstance(UserConfig.selectedAccount).config.sponsoredLinksInappAllow.get(), false);
        });

        closeView.setOnClickListener(v -> {
            if (panelVisible() && onCloseListener != null) {
                onCloseListener.run();
            }
        });
    }
}
