/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import org.telegram.tlgen.*;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.recyclerview.ChatListItemAnimator;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.Reactions.ReactionsEffectOverlay;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.ReactionButton;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;
import org.telegram.ui.Components.ReactionsContainerLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.ReplyMessageLine;
import org.telegram.ui.Components.MessagePreviewCrossfade;

import java.util.Calendar;

import app.nimarkogram.messenger.AppConfig;

class PreviewMessageCell extends ChatMessageCell {

    private final Theme.ResourcesProvider colors;
    private MessagePreviewCrossfade transition;
    private int contentWidth;
    private Drawable status;
    private Drawable replyPattern;
    private Drawable linkPattern;

    PreviewMessageCell(Context context, int account, Theme.ResourcesProvider provider) {
        super(context, account, false, null, provider);
        colors = provider;
        setFullyDraw(true);
        setDelegate(new ChatMessageCellDelegate() {});
    }

    static int evening() {
        Calendar clock = Calendar.getInstance();
        clock.set(Calendar.HOUR_OF_DAY, 18);
        clock.set(Calendar.MINUTE, 0);
        clock.set(Calendar.SECOND, 0);
        return (int) (clock.getTimeInMillis() / 1000);
    }

    static TLRPC.TL_message text(int id, int date, boolean outgoing, String text) {
        TLRPC.TL_message message = new TLRPC.TL_message();
        message.id = id;
        message.date = date;
        message.flags = TLRPC.MESSAGE_FLAG_HAS_FROM_ID | TLRPC.MESSAGE_FLAG_HAS_MEDIA;
        message.from_id = new TLGen_Peer_peerUser();
        message.peer_id = new TLGen_Peer_peerUser();
        message.media = new TLRPC.TL_messageMediaEmpty();
        message.message = text;
        message.out = outgoing;
        return message;
    }

    void bindReaction(TLRPC.TL_message message, VisibleReaction choice) {
        if (choice != null) {
            message.reactions = new TLGen_MessageReactions_messageReactions();
            TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
            count.reaction = choice.toTLReaction();
            count.count = 1;
            count.chosen = true;
            message.reactions.results.add(count);
        }
        bind(currentAccount, message, false);
    }

    static TLRPC.TL_message outgoing(int hour) {
        TLRPC.TL_message message = text(4, hour + 45 * 60 + 26, true, getString(R.string.NM_CP_Early));
        message.unread = true;
        message.flags |= TLRPC.MESSAGE_FLAG_EDITED;
        message.edit_date = message.date + 17;
        return message;
    }

    static MessageObject sample(int account, TLRPC.Message message) {
        TLRPC.Message reply = message.replyMessage;
        message.replyMessage = null;
        MessageObject sample = new MessageObject(account, message, true, false) {
            @Override protected void checkBigAnimatedEmoji() {}
            @Override public boolean isSettingsPreview() { return true; }
            @Override public boolean isCompactMode() { return org.telegram.messenger.SharedConfig.compactMode; }
            @Override public boolean shouldBlockMessage() { return false; }
            @Override public boolean shouldCollapseFilteredMessage() { return false; }

            @Override
            public boolean isOutOwner() {
                return messageOwner != null && messageOwner.out;
            }
        };
        sample.mediaExists = true;
        if (reply != null) {
            sample.replyMessageObject = sample(account, reply);
            message.replyMessage = reply;
        }
        sample.resetLayout();
        return sample;
    }

    void bind(int account, TLRPC.Message source, boolean showAuthor) {
        MessageObject message = sample(account, source);
        if (showAuthor) {
            message.forceAvatar = true;
            message.customName = getString(R.string.AppName);
            AvatarDrawable avatar = new AvatarDrawable();
            avatar.setInfo(5, message.customName.toString(), null);
            message.customAvatarDrawable = avatar;
            message.customReplyName = getString(R.string.NM_CP_You);
            message.overrideLinkEmoji = 0;
            status = ContextCompat.getDrawable(getContext(), R.drawable.msg_premium_liststar);
            if (source.replyMessage != null) {
                replyLine = new ReplyMessageLine(this);
                linkLine = new ReplyMessageLine(this);
                replyPattern = ContextCompat.getDrawable(getContext(), R.drawable.search_music_filled);
                linkPattern = ContextCompat.getDrawable(getContext(), R.drawable.search_music_filled);
            }
            applyStyle(message);
        }
        setMessageObject(message, null, false, false, false);
    }

    private void applyStyle(MessageObject message) {
        if (message.customName == null) return;
        message.overrideLinkColor = AppConfig.replyCustomColors ? (Theme.isCurrentThemeDark() ? 4 : 2) : 5;
        if (message.replyMessageObject != null) {
            message.replyMessageObject.overrideLinkColor = message.overrideLinkColor;
        }
        applyLine(replyLine, message, replyPattern, ReplyMessageLine.TYPE_REPLY);
        applyLine(linkLine, message, linkPattern, ReplyMessageLine.TYPE_LINK);
    }

    private void applyLine(ReplyMessageLine line, MessageObject message, Drawable pattern, int type) {
        if (line == null) return;
        line.setLocalEmoji(AppConfig.replyBackgroundEmoji ? pattern : null);
        line.check(message, null, null, colors, type);
        line.resetAnimation();
    }

    private boolean reactionTouch;
    private float drawnReactionHeight;
    private java.util.HashMap<String, ReactionButton> interruptedReaction;

    boolean handleReactionTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            reactionTouch = getReactionsLayout().checkTouchEvent(event);
            return reactionTouch;
        }
        if (!reactionTouch) return false;
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            getReactionsLayout().checkTouchEvent(cancel);
            cancel.recycle();
        } else {
            getReactionsLayout().checkTouchEvent(event);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) reactionTouch = false;
        return true;
    }

    float reactionHeightOffset() {
        if (beforeReaction != null && drawnReactionHeight > 0) return drawnReactionHeight - getMeasuredHeight();
        return reactionChange != null ? getTransitionParams().deltaBottom : 0f;
    }

    private ValueAnimator reactionChange;
    private ViewTreeObserver.OnPreDrawListener beforeReaction;
    private Runnable idleReaction;
    private Runnable pendingReaction;

    private int effectGeneration;

    void cancelPendingEffect() {
        effectGeneration++;
        if (idleReaction != null) {
            NotificationCenter.getInstance(currentAccount).removeDelayed(idleReaction);
            idleReaction = null;
        }
        if (pendingReaction != null) {
            removeCallbacks(pendingReaction);
            pendingReaction = null;
        }
    }

    void interruptReactionChange() {
        if (reactionChange != null && interruptedReaction == null) {
            interruptedReaction = new java.util.HashMap<>();
            getReactionsLayout().capturePreviewButtons(interruptedReaction);
        }
        cancelReactionAnimator();
    }

    void stopReactionChange() {
        boolean moving = beforeReaction != null || reactionChange != null;
        cancelReactionAnimator();
        interruptedReaction = null;
        getReactionsLayout().releasePreviewReceivers(true);
        if (moving) {
            drawnReactionHeight = 0;
            updateBubbleOffset();
        }
    }

    private void cancelReactionAnimator() {
        if (beforeReaction != null) {
            if (getViewTreeObserver().isAlive()) getViewTreeObserver().removeOnPreDrawListener(beforeReaction);
            beforeReaction = null;
        }
        cancelPendingEffect();
        if (reactionChange != null) reactionChange.cancel();
    }

    private void updateBubbleOffset() {
        if (getParent() instanceof SettingsPreview sample) sample.onBubbleFrame();
    }

    void animateBubbleChange(BaseFragment owner) {
        animateReactionChange(owner, null, null, null, false);
    }

    void animateReactionChange(BaseFragment owner, ReactionsContainerLayout strip,
                               View source, VisibleReaction target, boolean large) {
        cancelReactionAnimator();
        if (!isAttachedToWindow() || owner.isPaused() || !isShown()
                || !app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate()) {
            interruptedReaction = null;
            return;
        }
        MessageObject local = getMessageObject();
        int generation = effectGeneration;
        final long started = android.os.SystemClock.uptimeMillis();
        beforeReaction = () -> {
            getViewTreeObserver().removeOnPreDrawListener(beforeReaction);
            beforeReaction = null;
            if (getMessageObject() != local || !isAttachedToWindow() || !isShown() || owner.isPaused()
                    || !app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate()) {
                interruptedReaction = null;
                cancelPendingEffect();
                updateBubbleOffset();
                return true;
            }
            var params = getTransitionParams();
            params.resetAnimation();
            Rect previous = params.lastDrawingBackgroundRect;
            boolean hasBounds = params.wasDraw && !previous.isEmpty();
            int left = hasBounds && local.isOutOwner() ? previous.left - getBackgroundDrawableLeft() : 0;
            int right = hasBounds && !local.isOutOwner() ? previous.right - getBackgroundDrawableRight() : 0;
            int top = hasBounds ? previous.top - getBackgroundDrawableTop() : 0;
            float bottom = drawnReactionHeight > 0 ? drawnReactionHeight - getHeight()
                    : hasBounds ? previous.bottom - getBackgroundDrawableBottom() : 0f;
            params.animateBackgroundWidth = left != 0 || right != 0;
            params.animateBackgroundBoundsInner = params.animateBackgroundWidth || top != 0 || bottom != 0;
            params.deltaLeft = params.toDeltaLeft = left;
            params.deltaRight = params.toDeltaRight = right;
            params.deltaTop = top;
            params.deltaBottom = bottom;
            params.animateChange();
            if (interruptedReaction != null) {
                getReactionsLayout().resumePreviewButtons(new java.util.HashMap<>(interruptedReaction));
            }
            params.animateChange = true;
            params.animateChangeProgress = 0f;
            reactionChange = ValueAnimator.ofFloat(0, 1f);
            reactionChange.setDuration(ChatListItemAnimator.DEFAULT_DURATION);
            reactionChange.setInterpolator(ChatListItemAnimator.DEFAULT_INTERPOLATOR);
            reactionChange.addUpdateListener(value -> {
                params.animateChangeProgress = (float) value.getAnimatedValue();
                float remaining = 1f - params.animateChangeProgress;
                params.deltaTop = top * remaining;
                int previousOffset = Math.round(params.deltaBottom);
                params.deltaBottom = bottom * remaining;
                params.deltaLeft = left * remaining;
                params.deltaRight = right * remaining;
                if (previousOffset != Math.round(params.deltaBottom)) updateBubbleOffset();
                invalidate();
            });
            reactionChange.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator animation) {
                    if (animation != reactionChange) return;
                    getReactionsLayout().releasePreviewReceivers(false);
                    reactionChange = null;
                    params.resetAnimation();
                    params.animateChange = false;
                    params.animateChangeProgress = 1f;
                    if (bottom != 0) updateBubbleOffset();
                    invalidate();
                }
            });
            reactionChange.start();
            app.nimarkogram.messenger.utils.UiAnimationClock.track(reactionChange);
            return false;
        };
        if (target != null && generation == effectGeneration && !AppConfig.disableReactionAnim) {
            pendingReaction = new Runnable() {
                private final long deadline = started + 500;

                @Override public void run() {
                    if (this != pendingReaction) return;
                    pendingReaction = null;
                    if (android.os.SystemClock.uptimeMillis() > deadline || generation != effectGeneration || !isAttachedToWindow() || !isShown() || owner.isPaused() || getMessageObject() != local
                            || strip != null && (!strip.isAttachedToWindow() || !strip.isShown())
                            || source != null && (!source.isAttachedToWindow() || !source.isShown())
                            || AppConfig.disableReactionAnim
                            || !app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate()) return;
                    if (beforeReaction == null && ReactionsEffectOverlay.hasPreviewTarget(PreviewMessageCell.this, target)) {
                        ReactionsEffectOverlay.playSettingsPreview(owner, strip, PreviewMessageCell.this, source, target, large);
                    } else if (android.os.SystemClock.uptimeMillis() < deadline) {
                        pendingReaction = this;
                        postOnAnimation(this);
                    }
                }
            };
            if (strip == null) {
                NotificationCenter.getInstance(currentAccount).doOnIdle(idleReaction = () -> {
                    if (generation != effectGeneration || pendingReaction == null) return;
                    idleReaction = null;
                    postDelayed(pendingReaction, 50);
                });
            } else {
                postOnAnimation(pendingReaction);
            }
        }
        getViewTreeObserver().addOnPreDrawListener(beforeReaction);
        requestLayout();
    }

    void captureChange() {
        if (!isAttachedToWindow() || !isShown() || !isLaidOut() || !getLocalVisibleRect(new Rect())
                || (long) getWidth() * getHeight() > 1_500_000L) {
            finishChange();
            return;
        }
        if (transition == null) transition = new MessagePreviewCrossfade(this);
        transition.capture(super::draw, false);
    }

    void finishChange() {
        if (transition != null) transition.finish();
    }

    @Override public void draw(Canvas canvas) {
        if (transition != null && transition.isRunning()) transition.draw(canvas, super::draw);
        else super.draw(canvas);
    }

    @Override protected void onDetachedFromWindow() {
        stopReactionChange();
        finishChange();
        reactionTouch = false;
        interruptedReaction = null;
        drawnReactionHeight = 0;
        super.onDetachedFromWindow();
    }

    void refresh() {
        MessageObject message = getMessageObject();
        if (message == null) return;
        applyStyle(message);
        forceResetMessageObject();
        if (currentNameStatusDrawable != null) currentNameStatusDrawable.resetAnimation();
        if (transition != null) transition.start();
        requestLayout();
        invalidate();
    }

    @Override
    public boolean shouldBypassPluginHooks() {
        return true;
    }

    @Override
    protected Drawable getCustomNameStatus() {
        return AppConfig.disablePremiumStatuses ? null : status;
    }

    @Override
    public int getParentWidth() {
        return contentWidth > 0 ? contentWidth : super.getParentWidth();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        if (width > 0 && width != contentWidth) {
            finishChange();
            contentWidth = width;
            MessageObject message = getMessageObject();
            if (message != null) {
                message.setLayoutParentWidth(width);
                forceResetMessageObject();
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (beforeReaction == null) interruptedReaction = null;
        drawnReactionHeight = getHeight() + reactionHeightOffset();
        if (reactionChange != null && getTransitionParams().animateBackgroundBoundsInner) {
            drawReactionsLayout(canvas, 1f, null);
            drawNamesLayout(canvas, 1f);
            drawTime(canvas, 1f, true);
            drawOverlays(canvas);
        }
        ImageReceiver avatar = getAvatarImage();
        if (!isCompactMode() && getMessageObject() != null && getMessageObject().customAvatarDrawable != null
                && avatar != null && avatar.getImageHeight() > 0) {
            int side = (int) avatar.getImageHeight();
            avatar.setImageCoords(avatar.getImageX(), getHeight() - side - dp(4), avatar.getImageWidth(), side);
            int radius = Math.min(side / 2, AppConfig.getAvatarCorners(side, true));
            if (avatar.getRoundRadius()[0] != radius) avatar.setRoundRadius(radius);
            avatar.draw(canvas);
        }
        super.dispatchDraw(canvas);
    }
}
