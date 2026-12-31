/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.os.Build;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.CharacterStyle;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.messenger.utils.tlutils.TlUtils;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.ServiceType;
import org.telegram.ui.ActionBar.ServiceFill;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.Messages.ChatBirthdayActionCell;
import org.telegram.ui.Cells.Messages.ChatGiftActionCell;
import org.telegram.ui.Cells.Messages.ChatItemType;
import org.telegram.ui.Cells.Messages.ChatNoticeActionCell;
import org.telegram.ui.Cells.Messages.ChatOfferActionCell;
import org.telegram.ui.Cells.Messages.ChatPhotoActionCell;
import org.telegram.ui.Cells.Messages.ChatPostApprovalActionCell;
import org.telegram.ui.Cells.Messages.ChatUniqueGiftActionCell;
import org.telegram.ui.Cells.Messages.ChatWalletActionCell;
import org.telegram.ui.Cells.Messages.ServiceMessageLayout;
import org.telegram.ui.ChannelAdminLogActivity;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.ButtonBounce;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.Forum.ForumUtilities;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.TopicSeparator;
import org.telegram.ui.Components.URLSpanNoUnderline;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.Stories.StoriesUtilities;
import org.telegram.ui.Stories.recorder.HintView2;
import org.telegram.utils.glass.source.GlassSourcePaint;

public class ChatActionCell extends BaseCell implements NotificationCenter.NotificationCenterDelegate, IMessageCell {
    protected final ButtonBounce bounce = new ButtonBounce(this);

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.startSpoilers) {
            setSpoilersSuppressed(false);
        } else if (id == NotificationCenter.emojiLoaded) {
            invalidate();
        } else if (id == NotificationCenter.stopSpoilers) {
            setSpoilersSuppressed(true);
        }
    }

    public void setSpoilersSuppressed(boolean s) {
        serviceText.setSpoilersSuppressed(s);
    }

    private boolean canDrawInParent;
    private View invalidateWithParent;

    public void setInvalidateWithParent(View viewToInvalidate) {
        invalidateWithParent = viewToInvalidate;
    }

    public boolean hasButton() {
        return false;
    }

    public interface ChatActionCellDelegate {
        default void didClickImage(ChatActionCell cell) {
        }

        default void didClickButton(ChatActionCell cell) {
        }

        default void didOpenPremiumGift(ChatActionCell cell, TLRPC.TL_premiumGiftOption giftOption, String slug, boolean animateConfetti) {
        }

        default void didOpenPremiumGiftChannel(ChatActionCell cell, String slug, boolean animateConfetti) {
        }

        default boolean didLongPress(ChatActionCell cell, float x, float y) {
            return false;
        }

        default void needOpenUserProfile(long uid) {
        }

        default void didPressBotButton(MessageObject messageObject, TL_keyboard.KeyboardButtonProto button) {
        }

        default void didPressReplyMessage(ChatActionCell cell, int id) {
        }

        default void didPressTaskLink(ChatActionCell cell, int id, int taskId) {
        }

        default void didPressReaction(ChatActionCell cell, TLRPC.ReactionCount reaction, boolean longpress, float x, float y) {
        }

        default void needOpenInviteLink(TLGen_ExportedChatInvite invite) {
        }

        default void needShowEffectOverlay(ChatActionCell cell, TLRPC.Document document, TLRPC.VideoSize videoSize) {
        }

        default void onTopicClick(ChatActionCell cell) {

        }

        default BaseFragment getBaseFragment() {
            return null;
        }

        default long getDialogId() {
            return 0;
        }

        default long getTopicId() {
            return 0;
        }

        default boolean canDrawOutboundsContent() {
            return true;
        }

        default void forceUpdate(ChatActionCell cell, boolean anchorScroll) {}

        default void rebindCell(ChatActionCell cell) {}
    }

    public interface ThemeDelegate extends Theme.ResourcesProvider {

        int getCurrentColor();
    }

    private URLSpan pressedLink;
    private boolean textPressed;
    private boolean actionPressed;
    private int currentAccount = UserConfig.selectedAccount;
    private final ServiceMessageLayout serviceText = new ServiceMessageLayout(this);
    private int previousWidth;
    public boolean isAllChats;
    public boolean isForum;
    public boolean isMonoForum;
    public boolean isBotForum;
    public boolean isSideMenued;
    public int sideMenuWidth;
    public boolean firstInChat;
    private int topicSeparatorTopPadding;
    public boolean showTopicSeparator = true;
    public TopicSeparator topicSeparator;

    public void setShowTopic(boolean show) {
        if (showTopicSeparator != show) {
            showTopicSeparator = show;
            invalidateOutbounds();
            invalidate();
        }
    }


    private float viewTop;
    private float viewTranslationX;
    private int backgroundHeight;
    private int dateBackgroundWidth;
    private final boolean allowGiftParticles;
    private boolean visiblePartSet;

    private float lastTouchX;
    private float lastTouchY;

    private boolean wasLayout;

    private boolean hasReplyMessage;

    private final ServiceFill serviceFill = new ServiceFill(null);
    public final ReactionsLayoutInBubble reactionsLayoutInBubble = new ReactionsLayoutInBubble(this, serviceFill);
    private boolean alwaysVisibleToUser;
    @Nullable
    private PaintsOverride paintsOverride;

    private MessageObject currentMessageObject;
    @Nullable
    private MessageObject rebindRequested;
    private boolean showsOwnKind;
    private int customDate;
    private CharSequence customText;

    private int overrideBackground = -1;
    @Nullable
    private Paint overrideBackgroundPaint;
    private boolean invalidateColors = false;

    private ChatActionCellDelegate delegate;
    private Theme.ResourcesProvider themeDelegate;

    @NonNull
    public static ChatActionCell create(@NonNull Context context, @NonNull ChatItemType type, boolean canDrawInParent, @Nullable Theme.ResourcesProvider resourcesProvider) {
        switch (type) {
            case ACTION_GIFT: return new ChatGiftActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_OFFER: return new ChatOfferActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_NOTICE: return new ChatNoticeActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_UNIQUE_GIFT: return new ChatUniqueGiftActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_WALLET: return new ChatWalletActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_BIRTHDAY: return new ChatBirthdayActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_PHOTO: return new ChatPhotoActionCell(context, canDrawInParent, resourcesProvider);
            case ACTION_POST_APPROVAL: return new ChatPostApprovalActionCell(context, canDrawInParent, resourcesProvider);
            default: return new ChatActionCell(context, canDrawInParent, resourcesProvider);
        }
    }

    public interface PaintsOverride {
        @Nullable
        Paint getThemedPaint(@NonNull String paintKey);

        @Nullable
        Paint getServicePaint(@NonNull ServiceType type, float alpha);
    }

    public void setPaintsOverride(@Nullable PaintsOverride paintsOverride) {
        this.paintsOverride = paintsOverride;
    }

    public void setAlwaysVisibleToUser(boolean alwaysVisibleToUser) {
        this.alwaysVisibleToUser = alwaysVisibleToUser;
    }

    @NonNull
    public ChatItemType getItemType() {
        return ChatItemType.ACTION;
    }

    private void requestRebind(@NonNull MessageObject messageObject) {
        if (rebindRequested == messageObject || delegate == null) {
            return;
        }
        rebindRequested = messageObject;
        post(() -> {
            if (currentMessageObject == messageObject && delegate != null) {
                delegate.rebindCell(this);
            }
        });
    }

    protected boolean showsOwnKind() {
        return showsOwnKind;
    }

    protected void bindCard(@NonNull MessageObject messageObject, boolean ownKind, boolean messageIdChanged) {
    }

    protected boolean hasCard() {
        return false;
    }

    protected boolean cardReplacesText() {
        return false;
    }

    @Nullable
    protected CharSequence getCardText(@NonNull MessageObject messageObject) {
        return null;
    }

    protected void buildCard(@Nullable CharSequence text) {
    }

    protected void prepareCardMeasure() {
    }

    protected int measureCard() {
        return -1;
    }

    protected int getCardExtraHeight() {
        return 0;
    }

    protected void drawCard(@NonNull Canvas canvas) {
    }

    protected void drawCardBackground(@NonNull Canvas canvas, @NonNull Paint background, boolean fromParent) {
    }

    protected void drawCardOutbounds(@NonNull Canvas canvas) {
    }

    protected boolean onCardTouchEvent(@NonNull MotionEvent event, boolean afterReactions) {
        return false;
    }

    @NonNull
    protected TextPaint getTextLayoutPaint() {
        final MessageObject messageObject = currentMessageObject;
        if (messageObject != null && messageObject.drawServiceWithDefaultTypeface) {
            return (TextPaint) getThemedPaint(Theme.key_paint_chatActionText2);
        }
        return (TextPaint) getThemedPaint(Theme.key_paint_chatActionText);
    }

    protected int getTextMaxWidth(int maxWidth) {
        return maxWidth;
    }

    @NonNull
    protected StaticLayout createTextLayout(@NonNull CharSequence text, @NonNull TextPaint paint, int maxWidth) {
        return new StaticLayout(text, paint, maxWidth, Layout.Alignment.ALIGN_CENTER, 1.0f, 0.0f, false);
    }

    protected int getTextTopOffset() {
        return 0;
    }

    @Nullable
    protected RectF getBackgroundBox(int top) {
        return null;
    }

    private boolean isEmojiDrawnInParent() {
        return canDrawInParent && delegate != null && !delegate.canDrawOutboundsContent();
    }

    @Nullable
    private ColorFilter getTextEmojiColorFilter() {
        final StaticLayout textLayout = serviceText.getLayout();
        return textLayout != null ? getAdaptiveEmojiColorFilter(textLayout.getPaint().getColor()) : null;
    }

    protected int getTextY() {
        return serviceText.getY();
    }

    protected int getTextWidth() {
        return serviceText.getWidth();
    }

    protected int getLayoutWidth() {
        return previousWidth;
    }

    protected int getTextHeight() {
        return serviceText.getHeight();
    }

    protected int getTextBottom() {
        return serviceText.getBottom();
    }

    protected int getPillLeft() {
        return serviceText.getPillLeft();
    }

    protected int getPillRight() {
        return serviceText.getPillRight();
    }

    protected void invalidateTextLayout() {
        accessibilityText = null;
        wasLayout = false;
    }

    protected boolean areSpoilersSuppressed() {
        return serviceText.areSpoilersSuppressed();
    }

    public int getCurrentAccount() {
        return currentAccount;
    }

    @Nullable
    protected Theme.ResourcesProvider getResourcesProvider() {
        return themeDelegate;
    }

    public ChatActionCell(Context context) {
        this(context, false, null);
    }

    public ChatActionCell(Context context, boolean canDrawInParent, Theme.ResourcesProvider resourcesProvider) {
        this(context, canDrawInParent, resourcesProvider, true);
    }

    public ChatActionCell(Context context, boolean canDrawInParent, Theme.ResourcesProvider resourcesProvider, boolean enableGiftParticles) {
        super(context);
        allowGiftParticles = enableGiftParticles;
        this.canDrawInParent = canDrawInParent;
        this.themeDelegate = resourcesProvider;
        serviceFill.setResourcesProvider(resourcesProvider);
    }

    public boolean areGiftParticlesEnabled() {
        return allowGiftParticles;
    }

    public void setDelegate(ChatActionCellDelegate delegate) {
        this.delegate = delegate;
    }

    public ChatActionCellDelegate getDelegate() {
        return delegate;
    }

    public void setCustomDate(int date, boolean scheduled, boolean inLayout) {
        if (customDate == date) return;
        if (customDate / 3600 == date / 3600 && customDate != 0x7ffffffe && date != 0x7ffffffe) {
            java.util.TimeZone zone = java.util.TimeZone.getDefault();
            long previous = customDate * 1000L;
            long next = date * 1000L;
            if (Math.floorDiv(previous + zone.getOffset(previous), 86400000L)
                    == Math.floorDiv(next + zone.getOffset(next), 86400000L)) return;
        }
        CharSequence newText;
        if (scheduled) {
            if (date == 0x7ffffffe) {
                newText = getString("MessageScheduledUntilOnline", R.string.MessageScheduledUntilOnline);
            } else {
                newText = formatString("MessageScheduledOn", R.string.MessageScheduledOn, LocaleController.formatDateChat(date));
            }
        } else {
            newText = LocaleController.formatDateChatWeekday(date);
        }
        customDate = date;
        if (customText != null && TextUtils.equals(newText, customText)) {
            return;
        }
        customText = newText;
        accessibilityText = null;
        updateTextInternal(inLayout);
    }

    private void updateTextInternal(boolean inLayout) {
        if (getMeasuredWidth() != 0) {
            createLayout(customText, getMeasuredWidth());
            invalidate();
        }
        if (!wasLayout) {
            if (inLayout) {
                AndroidUtilities.runOnUIThread(this::requestLayout);
            } else {
                requestLayout();
            }
        } else {
            buildLayout();
        }
    }

    public void setCustomText(CharSequence text) {
        customText = text;
        if (customText != null) {
            updateTextInternal(false);
        }
    }

    public void setOverrideBackgroundColor(int colorKey) {
        overrideBackground = colorKey;
    }

    public void setMessageObject(MessageObject messageObject) {
        setMessageObject(messageObject, false);
    }

    public void setMessageObject(MessageObject messageObject, boolean force) {
        if (messageObject == null) return;
        final boolean reactionsChanged = messageObject.reactionsChanged
                || !reactionsLayoutInBubble.isBoundTo(messageObject.shouldDrawReactions() ? messageObject : null);
        if (!reactionsChanged && currentMessageObject == messageObject && (serviceText.getLayout() == null || TextUtils.equals(serviceText.getLayout().getText(), messageObject.messageText)) && (hasReplyMessage || messageObject.replyMessageObject == null) && !force && !messageObject.forceUpdate) {
            return;
        }
        if (BuildVars.DEBUG_PRIVATE_VERSION && Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
            FileLog.e(new IllegalStateException("Wrong thread!!!"));
        }

        accessibilityText = null;
        boolean messageIdChanged = currentMessageObject == null || currentMessageObject.stableId != messageObject.stableId;
        if (!messageIdChanged) {
            messageObject.playedGiftAnimation = currentMessageObject.playedGiftAnimation;
        }
        currentMessageObject = messageObject;
        messageObject.forceUpdate = false;
        hasReplyMessage = messageObject.replyMessageObject != null;
        wasLayout = false;
        if (messageIdChanged || reactionsChanged) {
            messageObject.reactionsChanged = false;
            final boolean isTag = messageObject.messageOwner != null && messageObject.messageOwner.reactions != null && messageObject.messageOwner.reactions.reactions_as_tags;
            if (messageObject.shouldDrawReactions()) {
                final boolean isSmall = !messageObject.shouldDrawReactionsInLayout();
                reactionsLayoutInBubble.setMessage(messageObject, isSmall, isTag, themeDelegate);
            } else {
                reactionsLayoutInBubble.setMessage(null, false, false, themeDelegate);
            }
        }
        if (messageObject.actionDeleteGroupEventId != -1) {
            ScaleStateListAnimator.apply(this, .02f, 1.2f);
            overriddenMaxWidth = Math.max(dp(250), HintView2.cutInFancyHalf(messageObject.messageText, (TextPaint) getThemedPaint(Theme.key_paint_chatActionText)));
            ProfileActivity.ShowDrawable showDrawable = ChannelAdminLogActivity.findDrawable(messageObject.messageText);
            if (showDrawable != null) {
                showDrawable.setView(this);
            }
        } else {
            ScaleStateListAnimator.reset(this);
            overriddenMaxWidth = 0;
        }
        final ChatItemType kind = messageObject.contentType == ChatItemType.ACTION ? ChatItemType.actionCard(messageObject) : ChatItemType.ACTION;
        showsOwnKind = kind == getItemType();
        if (showsOwnKind) {
            rebindRequested = null;
        } else {
            requestRebind(messageObject);
        }
        bindCard(messageObject, showsOwnKind, messageIdChanged);
        if (firstInChat && isAllChats && isSideMenued && (isForum || isMonoForum || isBotForum)) {
            topicSeparatorTopPadding = dp(33);
            if (topicSeparator == null) {
                topicSeparator = new TopicSeparator(currentAccount, this, themeDelegate, serviceFill, true);
                topicSeparator.setOnClickListener(() -> {
                    if (delegate != null) {
                        delegate.onTopicClick(this);
                    }
                });
            }
            if (!topicSeparator.update(currentMessageObject)) {
                topicSeparator.detach();
                topicSeparator = null;
                topicSeparatorTopPadding = 0;
            } else if (attachedToWindow) {
                topicSeparator.attach();
            }
        } else {
            if (topicSeparator != null) {
                topicSeparator.detach();
                topicSeparator = null;
            }
            topicSeparatorTopPadding = 0;
        }
        if (getPaddingTop() != topicSeparatorTopPadding) {
            setPadding(0, topicSeparatorTopPadding, 0, 0);
        }
        ForumUtilities.applyTopicToMessage(messageObject);
        requestLayout();
    }

    public MessageObject getMessageObject() {
        return currentMessageObject;
    }

    @Override
    public ReactionsLayoutInBubble getReactionsLayout() {
        return reactionsLayoutInBubble;
    }

    @Override
    public void didPressReactionFromLayout(TLRPC.ReactionCount reaction, boolean longpress, float x, float y) {
        if (delegate != null) {
            delegate.didPressReaction(this, reaction, longpress, x, y);
        }
    }

    @Nullable
    public ImageReceiver getPhotoImage() {
        return null;
    }

    public boolean hasPendingStaticPreviewMedia() {
        ImageReceiver imageReceiver = getPhotoImage();
        if (imageReceiver == null) return false;
        boolean hasTarget = imageReceiver.getImageKey() != null
                || imageReceiver.getMediaKey() != null
                || imageReceiver.getThumbKey() != null
                || imageReceiver.getImageLocation() != null
                || imageReceiver.getMediaLocation() != null
                || imageReceiver.getThumbLocation() != null;
        return (imageReceiver.hasPendingImageRequest() || hasTarget)
                && imageReceiver.getBitmap() == null
                && !imageReceiver.hasNotThumbOrOnlyStaticThumb();
    }

    public void prepareStaticPreviewMediaForBitmap() {
        ImageReceiver imageReceiver = getPhotoImage();
        if (imageReceiver != null && imageReceiver.getDrawable() != null) {
            imageReceiver.setCurrentAlpha(1f);
        }
    }

    public void setDateBackgroundPosition(int width, int height, float x, float y) {
        dateBackgroundWidth = width;
        setVisiblePartInternal(y, x, height);
    }

    public void setVisiblePart(float visibleTop, int parentH) {
        setVisiblePartInternal(visibleTop, 0, parentH);
    }

    protected float dimAmount;
    protected final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    public void setVisiblePart(float visibleTop, float tx, int parentH, float dimAmount) {
        setVisiblePartInternal(visibleTop, tx, parentH);
        this.dimAmount = dimAmount;
        dimPaint.setColor(ColorUtils.setAlphaComponent(Color.BLACK, (int) (0xFF * dimAmount)));
        invalidate();
    }

    public boolean isVisiblePart(float visibleTop, float tx, int parentH) {
        return visiblePartSet && viewTop == visibleTop && viewTranslationX == tx && backgroundHeight == parentH;
    }

    private void setVisiblePartInternal(float visibleTop, float tx, int parentH) {
        visiblePartSet = true;
        backgroundHeight = parentH;
        viewTop = visibleTop;
        viewTranslationX = tx;
    }

    @Override
    protected boolean onLongPress() {
        if (delegate == null) {
            return false;
        }
        if (delegate.didLongPress(this, lastTouchX, lastTouchY)) {
            return true;
        }
        final MotionEvent cancel = MotionEvent.obtain(0, 0, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        onTouchEvent(cancel);
        cancel.recycle();
        return false;
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attachedToWindow = false;
        wasLayout = false;
        serviceText.detach();

        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.emojiLoaded);

        transitionParams.onDetach();
        reactionsLayoutInBubble.onDetachFromWindow();
        if (topicSeparator != null) {
            topicSeparator.detach();
        }
    }

    protected boolean hasNoPill() {
        return serviceText.getLayout() == null || currentMessageObject != null && currentMessageObject.isRepostPreview;
    }

    private boolean attachedToWindow;
    public boolean isCellAttachedToWindow() {
        return attachedToWindow;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attachedToWindow = true;

        serviceText.attach(isEmojiDrawnInParent());
        NotificationCenter.getGlobalInstance().addWeakObserver(this, NotificationCenter.emojiLoaded);

        reactionsLayoutInBubble.onAttachToWindow();
        if (topicSeparator != null) {
            topicSeparator.attach();
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        MessageObject messageObject = currentMessageObject;

        lastTouchX = event.getX() - sideMenuWidth / 2f;
        lastTouchY = event.getY();
        final float x = lastTouchX;
        final float y = event.getY() - getPaddingTop();
        boolean result = false;

        if (messageObject == null) {
            if (onActionClick != null) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    if (x >= serviceText.getPillLeft() && x <= serviceText.getPillRight()) {
                        actionPressed = true;
                        result = true;
                    }
                } else if (actionPressed) {
                    if (event.getAction() == MotionEvent.ACTION_UP) {
                        onActionClick.onClick(this);
                        actionPressed = false;
                    } else if (event.getAction() == MotionEvent.ACTION_CANCEL) {
                        actionPressed = false;
                    }
                }
            }
            if (result) return true;
            return super.onTouchEvent(event);
        }

        if (topicSeparator != null && topicSeparator.onTouchEvent(event, false)) {
            return true;
        }

        if (onCardTouchEvent(event, false)) {
            return true;
        }

        if (reactionsLayoutInBubble.checkTouchEvent(event)) {
            return true;
        }

        if (onCardTouchEvent(event, true)) {
            return true;
        }

        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            if (delegate != null && messageObject.messageOwner != null && TlUtils.isInstance(messageObject.messageOwner.action, TLGen_MessageAction_messageActionSuggestedPostApproval.class, TLGen_MessageAction_messageActionSuggestedPostRefund.class, TLGen_MessageAction_messageActionSuggestedPostSuccess.class)) {
                textPressed = true;
                result = true;
                startCheckLongPress();
            }
        } else {
            if (event.getAction() != MotionEvent.ACTION_MOVE) {
                cancelCheckLongPress();
            }
            if (actionPressed) {
                if (event.getAction() == MotionEvent.ACTION_MOVE) {
                    if (!(x >= serviceText.getPillLeft() && x <= serviceText.getPillRight())) {
                        actionPressed = false;
                        result = false;
                    }
                } else if (event.getAction() == MotionEvent.ACTION_UP) {
                    if (onActionClick != null) {
                        onActionClick.onClick(this);
                    }
                    actionPressed = false;
                } else if (event.getAction() == MotionEvent.ACTION_CANCEL) {
                    actionPressed = false;
                }
            } else if (textPressed) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_UP:
                        textPressed = false;
                        bounce.setPressed(false);
                        if (delegate != null && messageObject != null && messageObject.replyMessageObject != null && messageObject.messageOwner != null && (TlUtils.isInstance(messageObject.messageOwner.action, TLGen_MessageAction_messageActionTodoAppendTasks.class, TLGen_MessageAction_messageActionTodoCompletions.class, TLGen_MessageAction_messageActionSuggestedPostApproval.class, TLGen_MessageAction_messageActionSuggestedPostRefund.class, TLGen_MessageAction_messageActionSuggestedPostSuccess.class))) {
                            delegate.didPressReplyMessage(this, currentMessageObject.getReplyMsgId());
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        textPressed = false;
                        bounce.setPressed(false);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        textPressed = false;
                        result = true;
                        break;
                }
            }
        }
        if (!result) {
            if (event.getAction() == MotionEvent.ACTION_DOWN || pressedLink != null && event.getAction() == MotionEvent.ACTION_UP) {
                final int offset = serviceText.getOffsetAt(x, y);
                if (offset >= 0 && messageObject.messageText instanceof Spannable) {
                    final URLSpan[] link = ((Spannable) messageObject.messageText).getSpans(offset, offset, URLSpan.class);
                    if (link.length == 0) {
                        pressedLink = null;
                    } else if (event.getAction() == MotionEvent.ACTION_DOWN) {
                        pressedLink = link[0];
                        result = true;
                    } else if (link[0] == pressedLink) {
                        openLink(pressedLink);
                        result = true;
                    }
                } else {
                    pressedLink = null;
                }
            }
        }

        if (!result) {
            result = super.onTouchEvent(event);
        }

        return result;
    }

    private OnClickListener onActionClick;
    public void setOnActionClickListener(@Nullable OnClickListener l) {
        this.onActionClick = l;
    }

    private void openLink(CharacterStyle link) {
        if (delegate != null && link instanceof URLSpan) {
            String url = ((URLSpan) link).getURL();
            if (url.startsWith("task")) {
                final int taskId = Integer.parseInt(url.substring(5));
                delegate.didPressTaskLink(this, currentMessageObject.getReplyMsgId(), taskId);
            } else if (url.startsWith("topic") && pressedLink instanceof URLSpanNoUnderline) {
                URLSpanNoUnderline spanNoUnderline = (URLSpanNoUnderline) pressedLink;
                TLObject object = spanNoUnderline.getObject();
                if (object instanceof TLRPC.TL_forumTopic) {
                    TLRPC.TL_forumTopic forumTopic = (TLRPC.TL_forumTopic) object;
                    ForumUtilities.openTopic(delegate.getBaseFragment(), -delegate.getDialogId(), forumTopic, 0);
                }
            } else if (url.startsWith("invite") && pressedLink instanceof URLSpanNoUnderline) {
                URLSpanNoUnderline spanNoUnderline = (URLSpanNoUnderline) pressedLink;
                TLObject object = spanNoUnderline.getObject();
                if (object instanceof TLGen_ExportedChatInvite) {
                    TLGen_ExportedChatInvite invite = (TLGen_ExportedChatInvite) object;
                    delegate.needOpenInviteLink(invite);
                }
            } else if (url.startsWith("game")) {
                delegate.didPressReplyMessage(this, currentMessageObject.getReplyMsgId());
                /*TLRPC.KeyboardButton gameButton = null;
                MessageObject messageObject = currentMessageObject.replyMessageObject;
                if (messageObject != null && messageObject.messageOwner.reply_markup != null) {
                    for (int a = 0; a < messageObject.messageOwner.reply_markup.rows.size(); a++) {
                        TLRPC.TL_keyboardButtonRow row = messageObject.messageOwner.reply_markup.rows.get(a);
                        for (int b = 0; b < row.buttons.size(); b++) {
                            TLRPC.KeyboardButton button = row.buttons.get(b);
                            if (button instanceof TLRPC.TL_keyboardButtonGame && button.game_id == currentMessageObject.messageOwner.action.game_id) {
                                gameButton = button;
                                break;
                            }
                        }
                        if (gameButton != null) {
                            break;
                        }
                    }
                }
                if (gameButton != null) {
                    delegate.didPressBotButton(messageObject, gameButton);
                }*/
            } else if (url.startsWith("http")) {
                Browser.openUrl(getContext(), url);
            } else {
                delegate.needOpenUserProfile(Long.parseLong(url));
            }
        }
    }

    private int overriddenMaxWidth;
    public void setOverrideTextMaxWidth(int width) {
        overriddenMaxWidth = width;
    }

    private void createLayout(CharSequence text, int width) {
        int maxWidth = width - dp(30);
        if (isSideMenued) {
            maxWidth -= dp(64);
        }
        maxWidth = getTextMaxWidth(maxWidth);
        if (maxWidth < 0) {
            return;
        }
        if (overriddenMaxWidth > 0) {
            maxWidth = Math.min(overriddenMaxWidth, maxWidth);
        }
        final TextPaint paint = getTextLayoutPaint();
        paint.linkColor = paint.getColor();
        final boolean measure = currentMessageObject == null || !currentMessageObject.isRepostPreview;
        final StaticLayout layout = createTextLayout(text, paint, Math.max(1, maxWidth));
        serviceText.set(layout, text, width, dp(7) + getTextTopOffset(), maxWidth, measure, isEmojiDrawnInParent());
    }


    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        MessageObject messageObject = currentMessageObject;
        if (messageObject == null && customText == null) {
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), topicSeparatorTopPadding + serviceText.getHeight() + dp(14));
            return;
        }
        prepareCardMeasure();
        int width = Math.max(dp(30), MeasureSpec.getSize(widthMeasureSpec));
        if (!wasLayout || previousWidth != width) {
            wasLayout = true;
            previousWidth = width;
            buildLayout();
        }
        int additionalHeight = messageObject != null ? getCardExtraHeight() : 0;

        int exactlyHeight = measureCard();
        if (exactlyHeight >= 0) {
            if (!reactionsLayoutInBubble.isEmpty) {
                reactionsLayoutInBubble.totalHeight = reactionsLayoutInBubble.height + dp(8);
                exactlyHeight += reactionsLayoutInBubble.totalHeight;
            }
        }
        if (currentMessageObject != null && !reactionsLayoutInBubble.isEmpty) {
            reactionsLayoutInBubble.totalHeight = reactionsLayoutInBubble.height + dp(8);
            additionalHeight += reactionsLayoutInBubble.totalHeight;
        }

        if (exactlyHeight >= 0) {
            setMeasuredDimension(width, topicSeparatorTopPadding + exactlyHeight);
        } else {
            setMeasuredDimension(width, topicSeparatorTopPadding + serviceText.getHeight() + additionalHeight + dp(14));
        }
        reactionsLayoutInBubble.y = getMeasuredHeight() - getPaddingTop() - reactionsLayoutInBubble.totalHeight;
    }

    private void buildLayout() {
        CharSequence text = null;
        MessageObject messageObject = currentMessageObject;
        if (messageObject != null) {
            text = getCardText(messageObject);
            if (text == null && messageObject.isExpiredStory()) {
                long dialogId = messageObject.messageOwner.media.user_id;
                if (dialogId != UserConfig.getInstance(currentAccount).getClientUserId()) {
                    text = StoriesUtilities.createExpiredStoryString(true, R.string.ExpiredStoryMention);
                } else {
                    text = StoriesUtilities.createExpiredStoryString(true, R.string.ExpiredStoryMentioned, MessagesController.getInstance(currentAccount).getUser(messageObject.getDialogId()).first_name);
                }
            } else if (text == null && delegate != null && delegate.getTopicId() == 0 && MessageObject.isTopicActionMessage(messageObject)) {
                TLRPC.TL_forumTopic topic = MessagesController.getInstance(currentAccount).getTopicsController().findTopic(-messageObject.getDialogId(), MessageObject.getTopicId(currentAccount, messageObject.messageOwner, true));
                text = ForumUtilities.createActionTextWithTopic(topic, messageObject);
            }
            if (text == null) {
                if (messageObject.messageOwner != null && messageObject.messageOwner.media != null && messageObject.messageOwner.media.ttl_seconds != 0) {
                    if (messageObject.messageOwner.media.photo != null) {
                        text = getString(R.string.AttachPhotoExpired);
                    } else if (messageObject.messageOwner.media.document instanceof TLRPC.TL_documentEmpty || messageObject.messageOwner.media instanceof TLRPC.TL_messageMediaDocument && messageObject.messageOwner.media.document == null) {
                        if (messageObject.messageOwner.media.voice) {
                            text = getString(R.string.AttachVoiceExpired);
                        } else if (messageObject.messageOwner.media.round) {
                            text = getString(R.string.AttachRoundExpired);
                        } else {
                            text = getString(R.string.AttachVideoExpired);
                        }
                    } else {
                        text = AnimatedEmojiSpan.cloneSpans(messageObject.messageText);
                    }
                } else {
                    text = AnimatedEmojiSpan.cloneSpans(messageObject.messageText);
                }
            }
        } else {
            text = customText;
        }
        if (currentMessageObject != null && currentMessageObject.isRepostPreview) {
            text = "";
        }
        if (currentMessageObject != null && currentMessageObject.messageOwner != null && currentMessageObject.messageOwner.action != null) {
            int iconResId = 0;
            if (currentMessageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionTodoAppendTasks) {
                iconResId = R.drawable.mini_checklist_add;
            } else if (currentMessageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionTodoCompletions) {
                final TLGen_MessageAction_messageActionTodoCompletions action = (TLGen_MessageAction_messageActionTodoCompletions) currentMessageObject.messageOwner.action;
                if (action.incompleted.size() > action.completed.size()) {
                    iconResId = R.drawable.mini_checklist_undone;
                } else {
                    iconResId = R.drawable.mini_checklist_done;
                }
            }
            if (iconResId != 0) {
                text = new SpannableStringBuilder(text);
                ((SpannableStringBuilder) text).insert(0, "i ");
                ((SpannableStringBuilder) text).setSpan(new ColoredImageSpan(iconResId), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        createLayout(text, previousWidth);
        if (cardReplacesText()) {
            serviceText.clear();
        }
        if (messageObject != null) {
            buildCard(text);
        }
        reactionsLayoutInBubble.x = dp(12);
        reactionsLayoutInBubble.measure(previousWidth - dp(24), Gravity.CENTER_HORIZONTAL);
    }

    public boolean showingCancelButton() {
        return false;
    }

    public int getCustomDate() {
        return customDate;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.translate(sideMenuWidth / 2f, getPaddingTop());

        drawBackground(canvas, false);
        drawCard(canvas);

        final StaticLayout textLayout = serviceText.getLayout();
        if (textLayout != null && textLayout.getPaint() != getTextLayoutPaint()) {
            buildLayout();
        }
        serviceText.drawText(canvas, delegate == null || delegate.canDrawOutboundsContent(), getTextEmojiColorFilter());

        drawReactions(canvas, false, null);

        transitionParams.recordDrawingState();
        canvas.restore();
    }

    public void drawBackground(Canvas canvas, boolean fromParent) {
        if (canDrawInParent) {
            if (hasGradientService() && !fromParent) {
                return;
            }
            if (!hasGradientService() && fromParent) {
                return;
            }
        }
        if (serviceText.buildPathIfDirty(getWidth(), getMeasuredWidth() / 2)) {
            final RectF box = getBackgroundBox(serviceText.getPathTop());
            if (box != null) {
                serviceText.setBox(box, dp(15));
            }
        }
        if (!visiblePartSet) {
            backgroundHeight = getParent() instanceof View parent ? parent.getMeasuredHeight() : getMeasuredHeight();
        }
        setServiceFillOrigin(0, 0);

        final float backgroundAlpha = fromParent ? getAlpha() : 1f;
        final Paint background;
        if (overrideBackground >= 0) {
            final int color = Theme.getColor(overrideBackground, themeDelegate);
            if (overrideBackgroundPaint == null) {
                overrideBackgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            }
            overrideBackgroundPaint.setColor(color);
            overrideBackgroundPaint.setAlpha(GlassSourcePaint.alpha(Color.alpha(color), backgroundAlpha));
            background = overrideBackgroundPaint;
        } else {
            background = getServicePaint(ServiceType.ACTION, backgroundAlpha);
        }
        if (currentMessageObject == null || !currentMessageObject.isRepostPreview) {
            final int wasDimAlpha = dimPaint.getAlpha();
            if (dimAmount > 0 && fromParent) {
                dimPaint.setAlpha((int) (wasDimAlpha * getAlpha()));
            }
            serviceText.drawBackground(canvas, background, dimAmount > 0 ? dimPaint : null);
            dimPaint.setAlpha(wasDimAlpha);
        }

        drawCardBackground(canvas, background, fromParent);
    }

    public void drawReactions(Canvas canvas, boolean fromParent, Integer only) {
        if (canDrawInParent) {
            if (hasGradientService() && !fromParent) {
                return;
            }
            if (!hasGradientService() && fromParent) {
                return;
            }
        }
        drawReactionsLayout(canvas, fromParent, only);
    }

    public void drawReactionsLayout(Canvas canvas, boolean fromParent, Integer only) {
        drawReactionsLayout(canvas, fromParent, false, only);
    }

    public void drawReactionsLayoutOverlay(Canvas canvas, boolean fromParent) {
        drawReactionsLayout(canvas, fromParent, true, null);
    }

    private void drawReactionsLayout(Canvas canvas, boolean fromParent, boolean overlay, Integer only) {
        final float alpha = fromParent ? getAlpha() : 1.0f;
        if (alpha <= 0) {
            return;
        }
        setServiceFillOrigin(0, 0);
        if (currentMessageObject == null || !currentMessageObject.shouldDrawReactions() || reactionsLayoutInBubble.isSmall && !(transitionParams.animateChange && reactionsLayoutInBubble.animateHeight)) {
            return;
        }
        reactionsLayoutInBubble.drawServiceShaderBackground = 1.0f;
        if (alpha < 1) {
            canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (0xFF * alpha), Canvas.ALL_SAVE_FLAG);
        }
        final float progress = transitionParams.animateChange ? transitionParams.animateChangeProgress : 1f;
        if (overlay) {
            reactionsLayoutInBubble.drawOverlay(canvas, progress);
        } else {
            reactionsLayoutInBubble.draw(canvas, progress, only);
        }
        if (alpha < 1) {
            canvas.restore();
        }
    }

    @Override
    public int getBoundsLeft() {
        return sideMenuWidth / 2 + serviceText.getPillLeft();
    }

    @Override
    public int getBoundsRight() {
        return sideMenuWidth / 2 + serviceText.getPillRight();
    }

    public boolean hasGradientService() {
        return overrideBackground < 0 && (themeDelegate != null ? themeDelegate.hasGradientService() : Theme.hasGradientService());
    }

    private SpannableStringBuilder accessibilityText;

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (alwaysVisibleToUser) {
            info.setVisibleToUser(true);
        }
        MessageObject messageObject = currentMessageObject;
        if (TextUtils.isEmpty(customText) && messageObject == null) {
            return;
        }
        if (accessibilityText == null) {
            CharSequence text = !TextUtils.isEmpty(customText) ? customText : messageObject.messageText;
            SpannableStringBuilder sb = new SpannableStringBuilder(text);
            CharacterStyle[] links = sb.getSpans(0, sb.length(), ClickableSpan.class);
            for (CharacterStyle link : links) {
                int start = sb.getSpanStart(link);
                int end = sb.getSpanEnd(link);
                sb.removeSpan(link);

                ClickableSpan underlineSpan = new ClickableSpan() {
                    @Override
                    public void onClick(View view) {
                        if (delegate != null) {
                            openLink(link);
                        }
                    }
                };
                sb.setSpan(underlineSpan, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            accessibilityText = sb;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            info.setContentDescription(accessibilityText.toString());
        } else {
            info.setText(accessibilityText);
        }
        info.setEnabled(true);
    }

    public void setInvalidateColors(boolean invalidate) {
        if (invalidateColors == invalidate) {
            return;
        }
        invalidateColors = invalidate;
        invalidate();
    }

    public Paint getThemedPaint(String paintKey) {
        if (paintsOverride != null) {
            final Paint paint = paintsOverride.getThemedPaint(paintKey);
            if (paint != null) {
                return paint;
            }
        }
        Paint paint = themeDelegate != null ? themeDelegate.getPaint(paintKey) : null;
        return paint != null ? paint : Theme.getThemePaint(paintKey);
    }

    public void setServiceFillOrigin(float dx, float dy) {
        int width = isFloating() && dateBackgroundWidth > 0 ? dateBackgroundWidth : getMeasuredWidth();
        serviceFill.setPosition(width, backgroundHeight, viewTranslationX + sideMenuWidth / 2f + dx, viewTop + getPaddingTop() + dy);
    }

    public Paint getServicePaint(ServiceType type, float alpha) {
        if (paintsOverride != null) {
            final Paint paint = paintsOverride.getServicePaint(type, alpha);
            if (paint != null) {
                return paint;
            }
        }
        return serviceFill.getPaint(type, alpha);
    }

    public void drawOutboundsContent(Canvas canvas) {
        canvas.save();
        canvas.translate(sideMenuWidth / 2f, getPaddingTop());

        serviceText.drawEmoji(canvas, getTextEmojiColorFilter());

        drawCardOutbounds(canvas);
        canvas.restore();

        if (topicSeparator != null) {
            serviceFill.setPosition(getMeasuredWidth(), backgroundHeight, viewTranslationX, viewTop);
            topicSeparator.draw(canvas, getWidth(), sideMenuWidth, 0, 1.0f, getAlpha(), showTopicSeparator);
        }
    }

    private boolean invalidatesParent;
    public void setInvalidatesParent(boolean value) {
        invalidatesParent = value;
    }

    private Runnable invalidateListener;
    public void setInvalidateListener(Runnable listener) {
        invalidateListener = listener;
    }

    @Override
    public void invalidate() {
        super.invalidate();
        invalidateLinkedViews();
        if (invalidateListener != null) {
            invalidateListener.run();
        }
    }

    public void invalidateOutbounds() {
        if (delegate == null || !delegate.canDrawOutboundsContent()) {
            if (getParent() instanceof View) {
                ((View) getParent()).invalidate();
            }
        } else {
            super.invalidate();
        }
    }

    @Override
    public void invalidate(Rect dirty) {
        super.invalidate(dirty);
        invalidateLinkedViews();
    }

    @Override
    public void invalidate(int l, int t, int r, int b) {
        super.invalidate(l, t, r, b);
        invalidateLinkedViews();
    }

    private void invalidateLinkedViews() {
        if (invalidateWithParent != null) {
            invalidateWithParent.invalidate();
        }
        if (invalidatesParent && getParent() != null) {
            View parent = (View) getParent();
            if (parent.getParent() != null) {
                parent.invalidate();
                parent = (View) parent.getParent();
                parent.invalidate();
            }
        }
    }

    public boolean isFloating() {
        return false;
    }

    private ColorFilter adaptiveEmojiColorFilter;
    private int adaptiveEmojiColor;
    public ColorFilter getAdaptiveEmojiColorFilter(int color) {
        if (color != adaptiveEmojiColor || adaptiveEmojiColorFilter == null) {
            adaptiveEmojiColorFilter = new PorterDuffColorFilter(adaptiveEmojiColor = color, PorterDuff.Mode.SRC_IN);
        }
        return adaptiveEmojiColorFilter;
    }

    public ReactionsLayoutInBubble.ReactionButton getReactionButton(ReactionsLayoutInBubble.VisibleReaction visibleReaction) {
        return reactionsLayoutInBubble.getReactionButton(visibleReaction);
    }

    public final TransitionParams transitionParams = new TransitionParams();
    public class TransitionParams {

        public boolean wasDraw;

        public boolean animateChange;
        public float animateChangeProgress = 1f;

        public void recordDrawingState() {
            wasDraw = true;
            reactionsLayoutInBubble.recordDrawingState();
        }

        public boolean animateChange() {
            return wasDraw && reactionsLayoutInBubble.animateChange();
        }

        public void onDetach() {
            wasDraw = false;
        }

        public boolean supportChangeAnimation() {
            return true;
        }

        public void resetAnimation() {
            animateChange = false;
            animateChangeProgress = 1f;
        }
    }

    public TransitionParams getTransitionParams() {
        return transitionParams;
    }

    public float getDeltaTop() { return 0; }
    public float getDeltaLeft() { return 0; }
    public float getDeltaRight() { return 0; }
    public float getDeltaBottom() { return 0; }

    public void setScrimReaction(Integer scrimViewReaction) {
        reactionsLayoutInBubble.setScrimReaction(scrimViewReaction);
    }

    public void drawScrimReaction(Canvas canvas, Integer scrimViewReaction, float progress, boolean direction) {
        if (!reactionsLayoutInBubble.isSmall) {
            setServiceFillOrigin(0, 0);
            reactionsLayoutInBubble.setScrimProgress(progress, direction);
            reactionsLayoutInBubble.draw(canvas, transitionParams.animateChangeProgress, scrimViewReaction);
        }
    }

    public void drawScrimReactionPreview(View view, Canvas canvas, int offset, Integer scrimViewReaction, float progress) {
        if (!reactionsLayoutInBubble.isSmall) {
            setServiceFillOrigin(0, 0);
            reactionsLayoutInBubble.setScrimProgress(progress);
            reactionsLayoutInBubble.drawPreview(view, canvas, offset, scrimViewReaction);
        }
    }

    public MessageObject getReactionOwner() {
        return currentMessageObject != null && currentMessageObject.shouldDrawReactions()
                && !reactionsLayoutInBubble.isEmpty && reactionsLayoutInBubble.isBoundTo(currentMessageObject)
                ? currentMessageObject : null;
    }

    public boolean isReactionVisible(float clipTop, int clipBottom) {
        return attachedToWindow && getReactionOwner() != null
                && (!reactionsLayoutInBubble.isSmall || transitionParams.animateChange && reactionsLayoutInBubble.animateHeight)
                && reactionsLayoutInBubble.isReactionVisible(clipTop, clipBottom,
                    transitionParams.animateChange ? transitionParams.animateChangeProgress : 1f);
    }

    public boolean checkUnreadReactions(float clipTop, int clipBottom) {
        return isReactionVisible(clipTop, clipBottom) && reactionsLayoutInBubble.hasUnreadReactions;
    }

    public boolean clearUnreadReactions(MessageObject expectedOwner) {
        if (expectedOwner == null || getReactionOwner() != expectedOwner) {
            return false;
        }
        reactionsLayoutInBubble.hasUnreadReactions = false;
        return expectedOwner.clearUnreadReactionFlags();
    }

    public void markReactionsAsRead() {
        MessageObject owner = getReactionOwner();
        if (owner != null) {
            reactionsLayoutInBubble.hasUnreadReactions = false;
            owner.markReactionsAsRead();
        }
    }
}
