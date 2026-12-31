/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.Reactions;

import app.nimarkogram.messenger.utils.AppMotionBlur;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.IMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ArticleViewer;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.ReactionsContainerLayout;
import org.telegram.ui.Components.conference.message.GroupCallMessageCell;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import java.util.ArrayList;
import java.util.Random;

public class ReactionsEffectOverlay {

    public final static int LONG_ANIMATION = 0;
    public final static int SHORT_ANIMATION = 1;
    public final static int ONLY_MOVE_ANIMATION = 2;

    private final int animationType;
    @SuppressLint("StaticFieldLeak")
    public static ReactionsEffectOverlay currentOverlay;
    @SuppressLint("StaticFieldLeak")
    public static ReactionsEffectOverlay currentShortOverlay;

    private final AnimationView effectImageView;
    private final AnimationView emojiImageView;
    private final AnimationView emojiStaticImageView;
    private final FrameLayout container;
    private final int currentAccount;
    private final BaseFragment ownerFragment;
    private ReactionsEffectOverlay nextReactionOverlay;
    boolean animateIn;
    float animateInProgress;
    float animateOutProgress;

    public FrameLayout windowView;
    BackupImageView backupImageView;
    private static int uniqPrefix;

    int[] loc = new int[2];
    private WindowManager windowManager;
    private boolean dismissed;
    private boolean viewRemoved;
    private float dismissProgress;
    private final int messageId;
    private final long groupId;
    private final long dialogId;
    private final boolean targetsMessageCell;
    private final boolean hasMessageTarget;
    private final MessageObject previewMessage;
    private boolean removalPosted;
    private boolean previewPositioned;
    private final boolean startsAtButton;
    private static final long MAX_ANCHOR_WAIT_MS = 1000L;
    private long firstAnchorWait = -1L;
    private float lastButtonHeight;
    private boolean pendingButtonAnimation;
    private boolean incomingCompanion;
    private final RectF incomingAnchor = new RectF();
    private final RectF candidateAnchor = new RectF();
    private final Rect visibleListBounds = new Rect();
    private final ReactionsLayoutInBubble.VisibleReaction reaction;
    private float lastDrawnToX;
    private float lastDrawnToY;
    public boolean started;
    private ReactionsContainerLayout.ReactionHolderView holderView = null;
    private SelectAnimatedEmojiDialog.ImageViewEmoji holderView2 = null;
    private boolean wasScrolled;
    private View cell;
    private boolean useWindow;
    private ViewGroup decorView;
    private static long lastHapticTime;
    ArrayList<AvatarParticle> avatars = new ArrayList<>();
    public long startTime;
    public boolean isStories;
    boolean isFinished;

    public ReactionsEffectOverlay(Context context, BaseFragment fragment, ReactionsContainerLayout reactionsLayout, View cell, View fromAnimationView, float x, float y, ReactionsLayoutInBubble.VisibleReaction visibleReaction, int currentAccount, int animationType, boolean isStories) {
        this(context, fragment, reactionsLayout, cell, fromAnimationView, x, y, visibleReaction, currentAccount, animationType, isStories, false);
    }

    private ReactionsEffectOverlay(Context context, BaseFragment fragment, ReactionsContainerLayout reactionsLayout, View cell, View fromAnimationView, float x, float y, ReactionsLayoutInBubble.VisibleReaction visibleReaction, int currentAccount, int animationType, boolean isStories, boolean incoming) {
        this.isStories = isStories;
        this.ownerFragment = fragment;
        this.targetsMessageCell = cell instanceof ChatMessageCell || cell instanceof ChatActionCell;
        final MessageObject messageObject;
        if (cell instanceof ChatMessageCell) {
            messageObject = ((ChatMessageCell) cell).getMessageObject();
            this.messageId = messageObject == null ? 0 : messageObject.getId();
            this.groupId = messageObject == null ? 0 : messageObject.getGroupId();
        } else if (cell instanceof ChatActionCell) {
            messageObject = ((ChatActionCell) cell).getMessageObject();
            this.messageId = messageObject == null ? 0 : messageObject.getId();
            this.groupId = 0;
        } else {
            messageObject = null;
            this.messageId = 0;
            this.groupId = 0;
        }
        previewMessage = messageObject != null && messageObject.isSettingsPreview() ? messageObject : null;
        this.hasMessageTarget = messageObject != null;
        startsAtButton = incoming;
        this.dialogId = messageObject == null ? 0 : messageObject.getDialogId();
        this.reaction = visibleReaction;
        this.animationType = animationType;
        this.currentAccount = currentAccount;
        this.cell = cell;
        ReactionsLayoutInBubble.ReactionButton reactionButton = null;
        if (cell instanceof ChatMessageCell) {
            reactionButton = ((ChatMessageCell) cell).getReactionButton(visibleReaction);
        } else if (cell instanceof ChatActionCell) {
            reactionButton = ((ChatActionCell) cell).getReactionButton(visibleReaction);
        }
        if (isStories && animationType == ONLY_MOVE_ANIMATION) {
            ReactionsEffectOverlay.currentShortOverlay = nextReactionOverlay = new ReactionsEffectOverlay(context, fragment, reactionsLayout, cell, fromAnimationView, x, y, visibleReaction, currentAccount, SHORT_ANIMATION, true);
        }
        float fromX, fromY, fromHeight;
        ChatActivity chatActivity = (fragment instanceof ChatActivity) ? (ChatActivity) fragment : null;
        if (reactionsLayout != null) {
            for (int i = 0; i < reactionsLayout.recyclerListView.getChildCount(); i++) {
                if (reactionsLayout.recyclerListView.getChildAt(i) instanceof ReactionsContainerLayout.ReactionHolderView) {
                    if (((ReactionsContainerLayout.ReactionHolderView) reactionsLayout.recyclerListView.getChildAt(i)).currentReaction.equals(reaction)) {
                        holderView = ((ReactionsContainerLayout.ReactionHolderView) reactionsLayout.recyclerListView.getChildAt(i));
                        break;
                    }
                }
            }
        }

        if (animationType == SHORT_ANIMATION) {
            Random random = new Random();
            ArrayList<TLGen_MessagePeerReaction> recentReactions = null;
            if (messageObject != null && messageObject.messageOwner.reactions != null) {
                recentReactions = messageObject.messageOwner.reactions.recent_reactions;
            }
            if (recentReactions != null && chatActivity != null && chatActivity.getDialogId() < 0) {
                for (int i = 0; i < recentReactions.size(); i++) {
                    if (reaction.equals(recentReactions.get(i).reaction) && recentReactions.get(i).unread) {
                        TLGen_User user;
                        TLGen_Chat chat;

                        AvatarDrawable avatarDrawable = new AvatarDrawable();
                        ImageReceiver imageReceiver = new ImageReceiver();
                        imageReceiver.setCurrentAccount(currentAccount);
                        long peerId = MessageObject.getPeerId(recentReactions.get(i).peer_id);
                        if (peerId < 0) {
                            chat = MessagesController.getInstance(currentAccount).getChat(-peerId);
                            if (chat == null) {
                                continue;
                            }
                            avatarDrawable.setInfo(currentAccount, chat);
                            imageReceiver.setForUserOrChat(chat, avatarDrawable);
                        } else {
                            user = MessagesController.getInstance(currentAccount).getUser(peerId);
                            if (user == null) {
                                continue;
                            }
                            avatarDrawable.setInfo(currentAccount, user);
                            imageReceiver.setForUserOrChat(user, avatarDrawable);
                        }

                        AvatarParticle avatarParticle = new AvatarParticle();
                        avatarParticle.imageReceiver = imageReceiver;
                        avatarParticle.fromX = 0.5f;
                        avatarParticle.fromY = 0.5f;
                        avatarParticle.jumpY = 0.3f + Math.abs(random.nextInt() % 100) / 100f * 0.1f;
                        avatarParticle.randomScale = 0.8f + Math.abs(random.nextInt() % 100) / 100f * 0.4f;
                        avatarParticle.randomRotation = 60 * Math.abs(random.nextInt() % 100) / 100f;
                        avatarParticle.leftTime = (int) (400 + Math.abs(random.nextInt() % 100) / 100f * 200);

                        if (avatars.isEmpty()) {
                            avatarParticle.toX = 0.2f + 0.6f * Math.abs(random.nextInt() % 100) / 100f;
                            avatarParticle.toY = 0.4f * Math.abs(random.nextInt() % 100) / 100f;
                        } else {
                            float bestDistance = 0;
                            float bestX = 0;
                            float bestY = 0;
                            for (int k = 0; k < 10; k++) {
                                float randX = 0.2f + 0.6f * Math.abs(random.nextInt() % 100) / 100f;
                                float randY = 0.2f + 0.4f * Math.abs(random.nextInt() % 100) / 100f;
                                float minDistance = Integer.MAX_VALUE;
                                for (int j = 0; j < avatars.size(); j++) {
                                    float rx = avatars.get(j).toX - randX;
                                    float ry = avatars.get(j).toY - randY;
                                    float distance = rx * rx + ry * ry;
                                    if (distance < minDistance) {
                                        minDistance = distance;
                                    }
                                }
                                if (minDistance > bestDistance) {
                                    bestDistance = minDistance;
                                    bestX = randX;
                                    bestY = randY;
                                }
                            }
                            avatarParticle.toX = bestX;
                            avatarParticle.toY = bestY;
                        }

                        avatars.add(avatarParticle);
                    }
                }
            }
        }

        boolean fromHolder = holderView != null || (x != 0 && y != 0);
        if (fromAnimationView != null) {
            fromAnimationView.getLocationOnScreen(loc);
            float viewX = loc[0];
            float viewY = loc[1];
            float viewSize = fromAnimationView.getWidth() * fromAnimationView.getScaleX();

            if (fromAnimationView instanceof SelectAnimatedEmojiDialog.ImageViewEmoji) {
                SelectAnimatedEmojiDialog.ImageViewEmoji imageViewEmoji = (SelectAnimatedEmojiDialog.ImageViewEmoji) fromAnimationView;
                if (imageViewEmoji.bigReactionSelectedProgress > 0) {
                    float scale = 1 + 2 * imageViewEmoji.bigReactionSelectedProgress;
                    viewSize = fromAnimationView.getWidth() * scale;
                    viewX -= (viewSize - fromAnimationView.getWidth()) / 2f;
                    viewY -= (viewSize - fromAnimationView.getWidth());
                }
            }
            fromX = viewX;
            fromY = viewY;
            fromHeight = viewSize;
        } else if (holderView != null) {
            holderView.getLocationOnScreen(loc);
            fromX = loc[0] + holderView.loopImageView.getX();
            fromY = loc[1] + holderView.loopImageView.getY();
            fromHeight = holderView.loopImageView.getWidth() * holderView.getScaleX();
        } else if (startsAtButton) {
            fromX = fromY = fromHeight = 0;
        } else if (cell instanceof ChatMessageCell preview && messageObject != null && messageObject.isSettingsPreview()
                && resolvePreviewTarget(preview, reaction, visibleListBounds, candidateAnchor)) {
            cell.getLocationInWindow(loc);
            fromX = loc[0] + candidateAnchor.left;
            fromY = loc[1] + candidateAnchor.top;
            fromHeight = candidateAnchor.height();
        } else if (reactionButton != null) {
            cell.getLocationInWindow(loc);
            fromX = loc[0] + reactionButton.drawingImageRect.left;
            final int pinnedOffset = cell instanceof ChatMessageCell && ((ChatMessageCell) cell).drawPinnedBottom
                    && !((ChatMessageCell) cell).shouldDrawTimeOnMedia() ? AndroidUtilities.dp(2) : 0;
            fromY = loc[1] + reactionButton.drawingImageRect.top + cell.getPaddingTop() + pinnedOffset;
            fromHeight = reactionButton.drawingImageRect.height();
        } else if (cell != null && cell.getParent() instanceof View) {
            ((View) cell.getParent()).getLocationInWindow(loc);
            fromX = loc[0] + x;
            fromY = loc[1] + y + (cell instanceof ChatMessageCell ? ((ChatMessageCell) cell).starsPriceTopPadding : 0);
            fromHeight = 0;
        } else {
            fromX = x;
            fromY = y;
            fromHeight = 0;
        }

        int size;
        int sizeForFilter;
        if (animationType == ONLY_MOVE_ANIMATION) {
            size = (isStories && SharedConfig.deviceIsHigh()) ? AndroidUtilities.dp(60) : AndroidUtilities.dp(34);
            sizeForFilter = (int) (2f * size / AndroidUtilities.density);
        } else if (animationType == SHORT_ANIMATION) {
            if (isStories) {
                size = SharedConfig.deviceIsHigh() ? AndroidUtilities.dp(240) : AndroidUtilities.dp(140);
                sizeForFilter = SharedConfig.deviceIsHigh() ? (int) (2f * AndroidUtilities.dp(80) / AndroidUtilities.density) : sizeForAroundReaction();
            } else {
                size = AndroidUtilities.dp(80);
                sizeForFilter = sizeForAroundReaction();
            }

        } else {
            size = Math.round(Math.min(AndroidUtilities.dp(350), Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y)) * 0.8f);
            sizeForFilter = sizeForBigReaction();
        }

        int emojiSize = size >> 1;
        int emojiSizeForFilter = sizeForFilter >> 1;

        float fromScale = fromHeight / (float) emojiSize;
        animateInProgress = 0f;
        animateOutProgress = 0f;

        container = new FrameLayout(context);
        windowView = new FrameLayout(context) {

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (viewRemoved || removalPosted) return;
                if (dismissIfChatCovered()) return;
                if (startsAtButton && !dismissed && lastButtonHeight == 0f
                        && (animationType == SHORT_ANIMATION ? currentShortOverlay : currentOverlay) != ReactionsEffectOverlay.this) {
                    discardUnanchored();
                    return;
                }
                if (previewMessage != null && dismissed && !previewPositioned) {
                    discardUnanchored();
                    return;
                }
                if (dismissed) {
                    if (dismissProgress != 1f) {
                        dismissProgress += AndroidUtilities.screenRefreshTime / 150f;
                        if (dismissProgress >= 1f) {
                            dismissProgress = 1f;
                            AndroidUtilities.runOnUIThread(() -> {
                                removeCurrentView();
                            });
                        }
                    }
                    if (dismissProgress != 1f && (!startsAtButton || lastButtonHeight > 0f)) {
                        setAlpha(1f - dismissProgress);
                        super.dispatchDraw(canvas);
                    }
                    invalidate();
                    return;
                }
                if (!started) {
                    invalidate();
                    return;
                } else {
                    if (holderView != null) {
                        holderView.enterImageView.setAlpha(0);
                        holderView.pressedBackupImageView.setAlpha(0);
                    }
                }
                View drawingCell = findTargetCell();
                float toX, toY, toH;

                if (isStories) {
                    toH = SharedConfig.deviceIsHigh() ? AndroidUtilities.dp(120) : AndroidUtilities.dp(50);
                } else if (messageObject != null && messageObject.shouldDrawReactionsInLayout()) {
                    toH = AndroidUtilities.dp(20);
                } else {
                    toH = AndroidUtilities.dp(14);
                }
                if (startsAtButton) {
                    if (drawingCell != null) {
                        if (lastButtonHeight == 0f) {
                            startTime = System.currentTimeMillis();
                            if (!incomingCompanion) performStartHaptic();
                        }
                        lastDrawnToX = toX = incomingAnchor.left;
                        lastDrawnToY = toY = incomingAnchor.top;
                        lastButtonHeight = toH = incomingAnchor.height();
                        if (pendingButtonAnimation) {
                            pendingButtonAnimation = false;
                            ((IMessageCell) drawingCell).getReactionsLayout().animateReaction(reaction);
                        }
                    } else if (lastButtonHeight > 0f) {
                        toX = lastDrawnToX;
                        toY = lastDrawnToY;
                        toH = lastButtonHeight;
                    } else {
                        final long now = SystemClock.uptimeMillis();
                        if (firstAnchorWait < 0L) firstAnchorWait = now;
                        if (now - firstAnchorWait >= MAX_ANCHOR_WAIT_MS) discardUnanchored();
                        else postInvalidateOnAnimation();
                        return;
                    }
                } else if (messageObject != null && messageObject.isSettingsPreview()) {
                    if (!(drawingCell instanceof ChatMessageCell preview) || preview.getMessageObject() != previewMessage
                            || !resolvePreviewTarget(preview, reaction, visibleListBounds, candidateAnchor)) {
                        discardUnanchored();
                        return;
                    }
                    drawingCell.getLocationInWindow(loc);
                    toX = loc[0] + candidateAnchor.left;
                    toY = loc[1] + candidateAnchor.top;
                    toH = candidateAnchor.height();
                } else if (drawingCell != null) {
                    drawingCell.getLocationInWindow(loc);

                    toX = loc[0];
                    toY = loc[1];
                    ReactionsLayoutInBubble.ReactionButton reactionButton = null;
                    if (drawingCell instanceof ChatMessageCell) {
                        ChatMessageCell messageCell = (ChatMessageCell) drawingCell;
                        reactionButton = messageCell.getReactionButton(reaction);
                        if (messageCell.drawPinnedBottom && !messageCell.shouldDrawTimeOnMedia()) {
                            toY += AndroidUtilities.dp(2);
                        }
                        toY += messageCell.getPaddingTop();
                    } else if (drawingCell instanceof ChatActionCell) {
                        reactionButton = ((ChatActionCell) drawingCell).getReactionButton(reaction);
                        toY += drawingCell.getPaddingTop();
                    } else if (drawingCell instanceof GroupCallMessageCell) {
                        toX += ((GroupCallMessageCell) drawingCell).getReactionCenterX();
                        toY += drawingCell.getMeasuredHeight() / 2f;
                    }
                    if (reactionButton != null) {
                        toX += reactionButton.drawingImageRect.left;
                        toY += reactionButton.drawingImageRect.top;
                        if (!isStories && !reactionButton.drawingImageRect.isEmpty()) {
                            toH = reactionButton.drawingImageRect.height();
                        }
                    }
                    if (chatActivity != null) {
                        toY += chatActivity.drawingChatListViewYoffset;
                    }
                    lastDrawnToX = toX;
                    lastDrawnToY = toY;
                } else if (isStories) {
                    toX = getMeasuredWidth() / 2f - toH / 2f;
                    toY = getMeasuredHeight() / 2f - toH / 2f;
                } else {
                    toX = lastDrawnToX;
                    toY = lastDrawnToY;
                }

                if (fragment != null && fragment.getParentActivity() != null && fragment.getFragmentView() != null && fragment.getFragmentView().getParent() != null && fragment.getFragmentView().getVisibility() == View.VISIBLE && fragment.getFragmentView() != null) {
                    fragment.getFragmentView().getLocationOnScreen(loc);
                    setAlpha(((View) fragment.getFragmentView().getParent()).getAlpha());
                } else if (!isStories && !(drawingCell instanceof GroupCallMessageCell)){
                    return;
                }
                float previewX, previewY;
                if (drawingCell instanceof GroupCallMessageCell) {
                    previewX = toX - emojiSize / 2f;
                    previewY = toY - emojiSize / 2f;
                } else {
                    previewX = toX - (emojiSize - toH) / 2f;
                    previewY = toY - (emojiSize - toH) / 2f;
                }
                if (isStories && animationType == LONG_ANIMATION) {
                    previewX += AndroidUtilities.dp(40);
                }

                if (animationType != SHORT_ANIMATION && !isStories) {
                    if (previewX < loc[0]) {
                        previewX = loc[0];
                    }
                    if (previewX + emojiSize > loc[0] + getMeasuredWidth()) {
                        previewX = loc[0] + getMeasuredWidth() - emojiSize;
                    }
                }

                float animateInProgressX, animateInProgressY;
                float animateOutProgress = CubicBezierInterpolator.DEFAULT.getInterpolation(ReactionsEffectOverlay.this.animateOutProgress);
                if (animationType == ONLY_MOVE_ANIMATION) {
                    animateInProgressX = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(animateOutProgress);
                    animateInProgressY = CubicBezierInterpolator.DEFAULT.getInterpolation(animateOutProgress);
                } else if (fromHolder) {
                    animateInProgressX = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(animateInProgress);
                    animateInProgressY = CubicBezierInterpolator.DEFAULT.getInterpolation(animateInProgress);
                } else {
                    animateInProgressX = animateInProgressY = animateInProgress;
                }


                float toScale = toH / (float) emojiSize;

                final float originX = startsAtButton ? toX : fromX;
                final float originY = startsAtButton ? toY : fromY;
                final float originScale = startsAtButton ? toScale : fromScale;
                float scale = animateInProgressX + (1f - animateInProgressX) * originScale;
                float x;
                float y;
                if (animationType == SHORT_ANIMATION) {
                    x = previewX;
                    y = previewY;
                    scale = 1f;
                } else {
                    x = originX * (1f - animateInProgressX) + previewX * animateInProgressX;
                    y = originY * (1f - animateInProgressY) + previewY * animateInProgressY;
                }


                effectImageView.setTranslationX(x);
                effectImageView.setTranslationY(y);
                effectImageView.setAlpha((1f - animateOutProgress));
                effectImageView.setScaleX(scale);
                effectImageView.setScaleY(scale);

                if (animationType == ONLY_MOVE_ANIMATION) {
                    scale = originScale * (1f - animateInProgressX) + toScale * animateInProgressX;
                    x = originX * (1f - animateInProgressX) + toX * animateInProgressX;
                    y = originY * (1f - animateInProgressY) + toY * animateInProgressY;
                } else {
                    if (animateOutProgress != 0) {
                        scale = scale * (1f - animateOutProgress) + toScale * animateOutProgress;
                        x = x * (1f - animateOutProgress) + toX * animateOutProgress;
                        y = y * (1f - animateOutProgress) + toY * animateOutProgress;
                    }
                }

                if (animationType != SHORT_ANIMATION) {
                    if (!isStories) {
                        emojiStaticImageView.setAlpha(animateOutProgress > 0.7f ? (animateOutProgress - 0.7f) / 0.3f : 0);
                    } else {
                        emojiStaticImageView.setAlpha(1f);
                    }
                }
                if (animationType == LONG_ANIMATION && isStories) {
                    emojiImageView.setAlpha(1f - animateOutProgress);
                }
                container.setTranslationX(x);
                container.setTranslationY(y);

                container.setScaleX(scale);
                container.setScaleY(scale);

                if (previewMessage != null) previewPositioned = true;
                super.dispatchDraw(canvas);

                if ((animationType == SHORT_ANIMATION || emojiImageView.wasPlaying) && animateInProgress != 1f) {
                    if (fromHolder) {
                        animateInProgress += AndroidUtilities.screenRefreshTime / 350f;
                    } else {
                        animateInProgress += AndroidUtilities.screenRefreshTime / 220f;
                    }
                    if (animateInProgress > 1f) {
                        animateInProgress = 1f;
                    }
                }

                if (animationType == ONLY_MOVE_ANIMATION || (wasScrolled && animationType == LONG_ANIMATION) || (animationType != SHORT_ANIMATION && (emojiImageView.wasPlaying && emojiImageView.getImageReceiver().getLottieAnimation() != null && !emojiImageView.getImageReceiver().getLottieAnimation().isRunning()) || (visibleReaction.documentId != 0 && System.currentTimeMillis() - startTime > 2000)) ||
                        (animationType == SHORT_ANIMATION && (effectImageView.wasPlaying && (effectImageView.getImageReceiver().getLottieAnimation() != null && !effectImageView.getImageReceiver().getLottieAnimation().isRunning())) || (visibleReaction.documentId != 0 && System.currentTimeMillis() - startTime > 2000))) {
                    if (ReactionsEffectOverlay.this.animateOutProgress != 1f) {
                        if (animationType == SHORT_ANIMATION) {
                            ReactionsEffectOverlay.this.animateOutProgress = 1f;
                        } else {
                            float duration = animationType == ONLY_MOVE_ANIMATION ? 350f : 220f;
                            ReactionsEffectOverlay.this.animateOutProgress += AndroidUtilities.screenRefreshTime / duration;
                        }
                        if (ReactionsEffectOverlay.this.animateOutProgress > 0.7f) {
                            if (isStories && animationType == ONLY_MOVE_ANIMATION) {
                                if (!isFinished) {
                                    isFinished = true;
                                    try {
                                        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                                    } catch (Exception ignored) {}

                                    ViewGroup viewGroup = (ViewGroup) getParent();
                                    viewGroup.addView(nextReactionOverlay.windowView);
                                    nextReactionOverlay.isStories = true;
                                    nextReactionOverlay.started = true;
                                    nextReactionOverlay.startTime = System.currentTimeMillis();
                                    nextReactionOverlay.windowView.setTag(R.id.parent_tag, 1);
                                    animate().scaleX(0).scaleY(0).setStartDelay(1000).setDuration(150).setListener(new AnimatorListenerAdapter() {
                                        @Override
                                        public void onAnimationEnd(Animator animation) {
                                            removeCurrentView();
                                        }
                                    });
                                }
                            } else if (previewMessage != null || startsAtButton) {
                                if (nextReactionOverlay != null) {
                                    if (nextReactionOverlay == currentShortOverlay) nextReactionOverlay.beginAnimation();
                                    else if (!nextReactionOverlay.started && !nextReactionOverlay.dismissed) nextReactionOverlay.discardUnanchored();
                                }
                            } else {
                                startShortAnimation();
                            }
                        }
                        if (ReactionsEffectOverlay.this.animateOutProgress >= 1f) {
                            if (animationType == LONG_ANIMATION || animationType == ONLY_MOVE_ANIMATION) {
                                animateTargetReaction();
                            }
                            ReactionsEffectOverlay.this.animateOutProgress = 1f;
                            if (animationType == SHORT_ANIMATION) {
                                if (currentShortOverlay == ReactionsEffectOverlay.this) {
                                    currentShortOverlay = null;
                                }
                            } else {
                                if (currentOverlay == ReactionsEffectOverlay.this) {
                                    currentOverlay = null;
                                }
                            }
                            if (cell != null) {
                                cell.invalidate();
                                if (cell instanceof ChatMessageCell && ((ChatMessageCell) cell).getCurrentMessagesGroup() != null && cell.getParent() != null) {
                                    ((View) cell.getParent()).invalidate();
                                }
                            }
                            if (isStories && animationType == ONLY_MOVE_ANIMATION) {

                            } else {
                                AndroidUtilities.runOnUIThread(() -> {
                                    removeCurrentView();
                                });
                            }
                        }
                    }
                }


                if (!avatars.isEmpty() && effectImageView.wasPlaying) {
                    RLottieDrawable animation = effectImageView.getImageReceiver().getLottieAnimation();

                    for (int i = 0; i < avatars.size(); i++) {
                        AvatarParticle particle = avatars.get(i);
                        float progress = particle.progress;
                        boolean isLeft;
                        if (animation != null && animation.isRunning()) {
                            long duration = effectImageView.getImageReceiver().getLottieAnimation().getDuration();
                            int totalFramesCount = effectImageView.getImageReceiver().getLottieAnimation().getFramesCount();
                            int currentFrame = effectImageView.getImageReceiver().getLottieAnimation().getCurrentFrame();
                            int timeLeft = (int) (duration - duration * (currentFrame / (float) totalFramesCount));
                            isLeft = timeLeft < particle.leftTime;
                        } else {
                            isLeft = true;
                        }

                        if (isLeft && particle.outProgress != 1f) {
                            particle.outProgress += AndroidUtilities.screenRefreshTime / 150f;
                            if (particle.outProgress > 1f) {
                                particle.outProgress = 1f;
                                avatars.remove(i);
                                i--;
                                continue;
                            }
                        }
                        float jumpProgress = progress < 0.5f ? (progress / 0.5f) : (1f - ((progress - 0.5f) / 0.5f));
                        float avatarX = particle.fromX * (1f - progress) + particle.toX * progress;
                        float avatarY = particle.fromY * (1f - progress) + particle.toY * progress - particle.jumpY * jumpProgress;

                        float s = progress * particle.randomScale * (1f - particle.outProgress);
                        float cx = effectImageView.getX() + (effectImageView.getWidth() * effectImageView.getScaleX()) * avatarX;
                        float cy = effectImageView.getY() + (effectImageView.getHeight() * effectImageView.getScaleY()) * avatarY;
                        int size = AndroidUtilities.dp(16);
                        avatars.get(i).imageReceiver.setImageCoords(cx - size / 2f, cy - size / 2f, size, size);
                        avatars.get(i).imageReceiver.setRoundRadius(size >> 1);
                        canvas.save();
                        canvas.translate(0, particle.globalTranslationY);
                        canvas.scale(s, s, cx, cy);
                        canvas.rotate(particle.currentRotation, cx, cy);

                        avatars.get(i).imageReceiver.draw(canvas);
                        canvas.restore();

                        if (particle.progress < 1f) {
                            particle.progress += AndroidUtilities.screenRefreshTime / 350f;
                            if (particle.progress > 1f) {
                                particle.progress = 1f;
                            }
                        }
                        if (progress >= 1f) {
                            particle.globalTranslationY += AndroidUtilities.dp(20) * 16f / 500f;
                        }

                        if (particle.incrementRotation) {
                            particle.currentRotation += particle.randomRotation / 250f;
                            if (particle.currentRotation > particle.randomRotation) {
                                particle.incrementRotation = false;
                            }
                        } else {
                            particle.currentRotation -= particle.randomRotation / 250f;
                            if (particle.currentRotation < -particle.randomRotation) {
                                particle.incrementRotation = true;
                            }
                        }
                    }
                }

                invalidate();
            }

            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                for (int i = 0; i < avatars.size(); i++) {
                    avatars.get(i).imageReceiver.onAttachedToWindow();
                }
            }

            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                for (int i = 0; i < avatars.size(); i++) {
                    avatars.get(i).imageReceiver.onDetachedFromWindow();
                }
            }
        };
        effectImageView = new AnimationView(context);
        emojiImageView = new AnimationView(context);
        emojiStaticImageView = new AnimationView(context);
        TLGen_AvailableReaction availableReaction = null;
        if (visibleReaction.emojicon != null) {
            availableReaction = MediaDataController.getInstance(currentAccount).getReactionsMap().get(reaction.emojicon);
        }
        if (availableReaction != null || visibleReaction.documentId != 0) {
            if (availableReaction != null) {
                if (animationType != ONLY_MOVE_ANIMATION) {
                    if ((animationType == SHORT_ANIMATION && LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_CHAT)) || animationType == LONG_ANIMATION)  {
                        TLRPC.Document document = animationType == SHORT_ANIMATION ? availableReaction.around_animation : availableReaction.effect_animation;
                        String filer = animationType == SHORT_ANIMATION ? getFilterForAroundAnimation() : sizeForFilter + "_" + sizeForFilter;
                        effectImageView.getImageReceiver().setUniqKeyPrefix((uniqPrefix++) + "_" + messageId + "_");
                        effectImageView.setImage(ImageLocation.getForDocument(document), filer, null, null, 0, null);

                        effectImageView.getImageReceiver().setAutoRepeat(0);
                        effectImageView.getImageReceiver().setAllowStartAnimation(false);
                    }

                    if (effectImageView.getImageReceiver().getLottieAnimation() != null) {
                        effectImageView.getImageReceiver().getLottieAnimation().setCurrentFrame(0, false);
                        effectImageView.getImageReceiver().getLottieAnimation().start();
                    }
                }

                if (animationType == ONLY_MOVE_ANIMATION) {
                    TLRPC.Document document = isStories ? availableReaction.select_animation : availableReaction.appear_animation;
                    emojiImageView.getImageReceiver().setUniqKeyPrefix((uniqPrefix++) + "_" + messageId + "_");
                    emojiImageView.setImage(ImageLocation.getForDocument(document), emojiSizeForFilter + "_" + emojiSizeForFilter, null, null, 0, null);
                } else if (animationType == LONG_ANIMATION) {
                    TLRPC.Document document = availableReaction.activate_animation;
                    emojiImageView.getImageReceiver().setUniqKeyPrefix((uniqPrefix++) + "_" + messageId + "_");
                    emojiImageView.setImage(ImageLocation.getForDocument(document), emojiSizeForFilter + "_" + emojiSizeForFilter, null, null, 0, null);
                }
            } else {
                if (animationType == LONG_ANIMATION) {
                    emojiImageView.setAnimatedReactionDrawable(new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES_LARGE, currentAccount, visibleReaction.documentId));
                } else if (animationType == ONLY_MOVE_ANIMATION) {
                    emojiImageView.setAnimatedReactionDrawable(new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD, currentAccount, visibleReaction.documentId));
                }
                if (animationType == LONG_ANIMATION || animationType == SHORT_ANIMATION) {
                    AnimatedEmojiDrawable animatedEmojiDrawable = new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD, currentAccount, visibleReaction.documentId);
                    int color;
                    if (messageObject != null) {
                        color = Theme.getColor(
                            messageObject.shouldDrawWithoutBackground() ?
                                messageObject.isOutOwner() ? Theme.key_chat_outReactionButtonBackground : Theme.key_chat_inReactionButtonBackground :
                                messageObject.isOutOwner() ? Theme.key_chat_outReactionButtonTextSelected : Theme.key_chat_inReactionButtonTextSelected,
                            fragment != null ? fragment.getResourceProvider() : null
                        );
                    } else {
                        color = Color.WHITE;
                    }
                    animatedEmojiDrawable.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                    boolean longAnimation = animationType == LONG_ANIMATION;
                    effectImageView.setAnimatedEmojiEffect(AnimatedEmojiEffect.createFrom(animatedEmojiDrawable, longAnimation, !longAnimation));
                    windowView.setClipChildren(false);
                }
            }

            emojiImageView.getImageReceiver().setAutoRepeat(0);
            emojiImageView.getImageReceiver().setAllowStartAnimation(false);

            if (emojiImageView.getImageReceiver().getLottieAnimation() != null) {
                if (animationType == ONLY_MOVE_ANIMATION) {
                    emojiImageView.getImageReceiver().getLottieAnimation().setCurrentFrame(emojiImageView.getImageReceiver().getLottieAnimation().getFramesCount() - 1, false);
                } else {
                    emojiImageView.getImageReceiver().getLottieAnimation().setCurrentFrame(0, false);
                    emojiImageView.getImageReceiver().getLottieAnimation().start();
                }
            }

            int topOffset = (size - emojiSize) >> 1;
            int leftOffset;
            if (animationType == SHORT_ANIMATION) {
                leftOffset = topOffset;
            } else {
                leftOffset = size - emojiSize;
            }
            container.addView(emojiImageView);
            emojiImageView.getLayoutParams().width = emojiSize;
            emojiImageView.getLayoutParams().height = emojiSize;
            ((FrameLayout.LayoutParams) emojiImageView.getLayoutParams()).topMargin = topOffset;
            ((FrameLayout.LayoutParams) emojiImageView.getLayoutParams()).leftMargin = leftOffset;

            if (animationType != SHORT_ANIMATION && !isStories) {
                if (availableReaction != null) {
                    emojiStaticImageView.getImageReceiver().setImage(ImageLocation.getForDocument(availableReaction.center_icon), "40_40_lastreactframe", null, "webp", availableReaction, 1);
                }
                container.addView(emojiStaticImageView);
                emojiStaticImageView.getLayoutParams().width = emojiSize;
                emojiStaticImageView.getLayoutParams().height = emojiSize;
                ((FrameLayout.LayoutParams) emojiStaticImageView.getLayoutParams()).topMargin = topOffset;
                ((FrameLayout.LayoutParams) emojiStaticImageView.getLayoutParams()).leftMargin = leftOffset;
            }

            windowView.addView(container);
            container.getLayoutParams().width = size;
            container.getLayoutParams().height = size;
            ((FrameLayout.LayoutParams) container.getLayoutParams()).topMargin = -topOffset;
            ((FrameLayout.LayoutParams) container.getLayoutParams()).leftMargin = -leftOffset;

                windowView.addView(effectImageView);
                effectImageView.getLayoutParams().width = size;
                effectImageView.getLayoutParams().height = size;

                effectImageView.getLayoutParams().width = size;
                effectImageView.getLayoutParams().height = size;
                ((FrameLayout.LayoutParams) effectImageView.getLayoutParams()).topMargin = -topOffset;
                ((FrameLayout.LayoutParams) effectImageView.getLayoutParams()).leftMargin = -leftOffset;

            container.setPivotX(leftOffset);
            container.setPivotY(topOffset);
        } else {
            dismissed = true;
        }
    }

    public static String getFilterForAroundAnimation() {
        return sizeForAroundReaction() + "_" + sizeForAroundReaction() + "_nolimit_pcache";
    }

    private boolean matchesTargetCell(View target) {
        if (!targetsMessageCell) return target == cell;
        if (!hasMessageTarget) return false;
        MessageObject object = target instanceof ChatMessageCell ? ((ChatMessageCell) target).getMessageObject()
                : target instanceof ChatActionCell ? ((ChatActionCell) target).getMessageObject() : null;
        return object != null && object.currentAccount == currentAccount && object.getDialogId() == dialogId
                && (object.getId() == messageId || groupId != 0 && object.getGroupId() == groupId);
    }

    private boolean readIncomingAnchor(ChatActivity chat, View view) {
        if (!(view instanceof IMessageCell) || !view.isShown() || view.getAlpha() <= 0f) return false;
        ReactionsLayoutInBubble layout = ((IMessageCell) view).getReactionsLayout();
        ReactionsLayoutInBubble.ReactionButton chip = layout == null ? null : layout.getDrawnEffectButton(reaction);
        if (chip == null) return false;
        candidateAnchor.set(chip.effectBounds);
        boolean inParent = false;
        if (view instanceof ChatMessageCell) {
            ChatMessageCell row = (ChatMessageCell) view;
            if (row.drawPinnedBottom && !row.shouldDrawTimeOnMedia()) candidateAnchor.offset(0, AndroidUtilities.dp(2));
            MessageObject.GroupedMessagePosition position = row.getCurrentPosition();
            if (!layout.isSmall && position != null && (position.flags & (MessageObject.POSITION_FLAG_BOTTOM | MessageObject.POSITION_FLAG_LEFT))
                    != (MessageObject.POSITION_FLAG_BOTTOM | MessageObject.POSITION_FLAG_LEFT)) return false;
            if (!layout.isSmall && (position != null || row.getTransitionParams().animateBackgroundBoundsInner
                    || row.getTransitionParams().transformGroupToSingleMessage)) {
                candidateAnchor.offset(row.getLeft() + row.getNonAnimationTranslationX(false), row.getY() + row.getPaddingTop());
                inParent = true;
            }
        } else if (view instanceof ChatActionCell) {
            candidateAnchor.offset(((ChatActionCell) view).sideMenuWidth / 2f, 0);
        }
        if (!inParent) {
            candidateAnchor.offset(0, view.getPaddingTop());
            view.getMatrix().mapRect(candidateAnchor);
            candidateAnchor.offset(view.getLeft(), view.getTop());
        }
        candidateAnchor.offset(0, chat.drawingChatListViewYoffset);
        if (!candidateAnchor.intersects(visibleListBounds.left, visibleListBounds.top, visibleListBounds.right, visibleListBounds.bottom)) return false;
        chat.getChatListView().getLocationInWindow(loc);
        incomingAnchor.set(candidateAnchor);
        incomingAnchor.offset(loc[0] - chat.getChatListView().getScrollX(), loc[1] - chat.getChatListView().getScrollY());
        return true;
    }
    private View findTargetCell() {
        if (viewRemoved || dismissed) return null;
        if (targetsMessageCell && ownerFragment instanceof ChatActivity) {
            ChatActivity chat = (ChatActivity) ownerFragment;
            if (chat.getCurrentAccount() != currentAccount || chat.getChatListView() == null) return null;
            if (startsAtButton && (!chat.getChatListView().getLocalVisibleRect(visibleListBounds)
                    || !visibleListBounds.intersect(0, (int) Math.ceil(chat.getChatListViewPadding() - chat.chatListViewPaddingVisibleOffset - AndroidUtilities.dp(4)),
                            chat.getChatListView().getWidth(), chat.getChatListView().getHeight() - chat.blurredViewBottomOffset))) return null;
            View groupTarget = null;
            for (int i = 0; i < chat.getChatListView().getChildCount(); i++) {
                View target = chat.getChatListView().getChildAt(i);
                if (!matchesTargetCell(target)) continue;
                if (startsAtButton && !readIncomingAnchor(chat, target)) continue;
                MessageObject object = target instanceof ChatMessageCell ? ((ChatMessageCell) target).getMessageObject()
                        : ((ChatActionCell) target).getMessageObject();
                if (object.getId() == messageId) return target;
                if (startsAtButton) {
                    groupTarget = target;
                    continue;
                }
                ReactionsLayoutInBubble.ReactionButton button = target instanceof ChatMessageCell
                        ? ((ChatMessageCell) target).getReactionButton(reaction) : ((ChatActionCell) target).getReactionButton(reaction);
                if (button != null && !button.drawingImageRect.isEmpty()) groupTarget = target;
            }
            return groupTarget;
        }
        return matchesTargetCell(cell) ? cell : null;
    }

    private void animateTargetReaction() {
        View target = findTargetCell();
        if (startsAtButton && target == null && lastButtonHeight == 0f) {
            pendingButtonAnimation = true;
            return;
        }
        if (target instanceof ChatMessageCell) {
            ((ChatMessageCell) target).reactionsLayoutInBubble.animateReaction(reaction);
        } else if (target instanceof ChatActionCell) {
            ((ChatActionCell) target).reactionsLayoutInBubble.animateReaction(reaction);
        }
    }
    private void removeCurrentView() {
        if (viewRemoved) {
            return;
        }
        viewRemoved = true;
        if (startsAtButton || previewMessage != null) {
            if (currentOverlay == this) currentOverlay = null;
            if (currentShortOverlay == this) currentShortOverlay = null;
            if (nextReactionOverlay != null && !nextReactionOverlay.started && !nextReactionOverlay.viewRemoved) {
                nextReactionOverlay.discardUnanchored();
            }
        }
        try {
            if (useWindow) {
                windowManager.removeView(windowView);
            } else {
                AndroidUtilities.removeFromParent(windowView);
            }
        } catch (Exception e) {

        }
    }

    private void discardUnanchored() {
        if (removalPosted || viewRemoved) return;
        removalPosted = true;
        dismissed = true;
        if (currentOverlay == this) currentOverlay = null;
        if (currentShortOverlay == this) currentShortOverlay = null;
        AndroidUtilities.runOnUIThread(this::removeCurrentView);
    }

    private boolean dismissIfChatCovered() {
        if (isStories || !(ownerFragment instanceof ChatActivity)
                || !ArticleViewer.isShowingOver(ownerFragment.getParentActivity())) return false;
        dismissed = true;
        if (currentOverlay == this) currentOverlay = null;
        if (currentShortOverlay == this) currentShortOverlay = null;
        AndroidUtilities.runOnUIThread(this::removeCurrentView);
        return true;
    }

    public static void dismissChatEffects(Activity activity) {
        if (activity == null) return;
        ReactionsEffectOverlay first = currentOverlay;
        ReactionsEffectOverlay second = currentShortOverlay;
        if (first != null && !first.isStories && first.ownerFragment instanceof ChatActivity
                && first.ownerFragment.getParentActivity() == activity) {
            ((ChatActivity) first.ownerFragment).onBrowserVisibilityChanged(true);
        }
        if (second != null && !second.isStories && second.ownerFragment instanceof ChatActivity
                && second.ownerFragment.getParentActivity() == activity
                && (first == null || first.ownerFragment != second.ownerFragment)) {
            ((ChatActivity) second.ownerFragment).onBrowserVisibilityChanged(true);
        }
    }
    public static void show(BaseFragment baseFragment, ReactionsContainerLayout reactionsLayout, View cell, View fromAnimationView, float x, float y, ReactionsLayoutInBubble.VisibleReaction visibleReaction, int currentAccount, int animationType) {
        create(baseFragment, reactionsLayout, cell, fromAnimationView, x, y, visibleReaction, currentAccount, animationType, false);
    }

    public static boolean hasPreviewTarget(ChatMessageCell cell, ReactionsLayoutInBubble.VisibleReaction reaction) {
        return resolvePreviewTarget(cell, reaction, new Rect(), null);
    }

    private static boolean resolvePreviewTarget(ChatMessageCell cell, ReactionsLayoutInBubble.VisibleReaction reaction,
                                                Rect visible, RectF result) {
        if (!cell.isShown() || cell.getAlpha() <= 0f || cell.getMessageObject() == null
                || !cell.getMessageObject().isSettingsPreview() || !cell.getLocalVisibleRect(visible)) return false;
        ReactionsLayoutInBubble.ReactionButton chip = cell.getReactionsLayout().getDrawnEffectButton(reaction);
        if (chip == null) return false;
        RectF image = chip.effectBounds;
        int offset = cell.getPaddingTop() + (cell.drawPinnedBottom && !cell.shouldDrawTimeOnMedia() ? AndroidUtilities.dp(2) : 0);
        if (!image.intersects(visible.left, visible.top - offset, visible.right, visible.bottom - offset)) return false;
        if (result != null) {
            result.set(image);
            result.offset(0, offset);
        }
        return true;
    }

    public static void playSettingsPreview(BaseFragment owner, ReactionsContainerLayout strip, ChatMessageCell cell,
                                           View source, ReactionsLayoutInBubble.VisibleReaction reaction, boolean large) {
        if (owner == null || owner.isPaused() || cell.getMessageObject() == null
                || !cell.getMessageObject().isSettingsPreview() || !cell.isShown()
                || currentOverlay != null || currentShortOverlay != null) return;
        int type = strip == null ? SHORT_ANIMATION : large ? LONG_ANIMATION : ONLY_MOVE_ANIMATION;
        ReactionsEffectOverlay preview = create(owner, strip, cell, source, 0, 0, reaction,
                owner.getCurrentAccount(), type, false);
        if (preview != null) {
            preview.beginAnimation();
            if (type == SHORT_ANIMATION) preview.animateTargetReaction();
        }
    }

    public static void playIncoming(ChatActivity chat, View cell, ReactionsLayoutInBubble.VisibleReaction reaction, int currentAccount, int animationType) {
        if (!(cell instanceof ChatMessageCell || cell instanceof ChatActionCell)
                || animationType != SHORT_ANIMATION && animationType != LONG_ANIMATION) return;
        ReactionsEffectOverlay overlay = create(chat, null, cell, null, 0, 0, reaction, currentAccount, animationType, true);
        if (overlay == null) return;
        overlay.beginAnimation();
        if (animationType == SHORT_ANIMATION) overlay.animateTargetReaction();
    }

    private static ReactionsEffectOverlay create(BaseFragment baseFragment, ReactionsContainerLayout reactionsLayout, View cell, View fromAnimationView, float x, float y, ReactionsLayoutInBubble.VisibleReaction visibleReaction, int currentAccount, int animationType, boolean incoming) {
        if (app.nimarkogram.messenger.AppConfig.disableReactionAnim) {
            return null;
        }
        if (cell == null || visibleReaction == null || baseFragment == null || baseFragment.getParentActivity() == null) {
            return null;
        }
        if (baseFragment instanceof ChatActivity && ArticleViewer.isShowingOver(baseFragment.getParentActivity())) {
            return null;
        }
        boolean animationEnabled = MessagesController.getGlobalMainSettings().getBoolean("view_animations", true);
        if (!animationEnabled) {
            return null;
        }
        final boolean standard = visibleReaction.emojicon != null && !visibleReaction.isStar && !visibleReaction.isEffect;
        if (standard && animationType == SHORT_ANIMATION && !LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_CHAT)
                && cell instanceof ChatMessageCell preview && preview.getMessageObject() != null
                && preview.getMessageObject().isSettingsPreview()) return null;
        TLGen_AvailableReaction available = standard ? MediaDataController.getInstance(currentAccount).getReactionsMap().get(visibleReaction.emojicon) : null;
        if (standard && (available == null || !ReactionsUtils.hasReactionMedia(animationType == SHORT_ANIMATION
                ? available.around_animation : animationType == ONLY_MOVE_ANIMATION ? available.appear_animation : available.activate_animation))) return null;
        ReactionsEffectOverlay companion = null;
        if ((animationType == ONLY_MOVE_ANIMATION || animationType == LONG_ANIMATION)
                && (!standard || ReactionsUtils.hasReactionMedia(available.around_animation))) {
            companion = create(baseFragment, null, cell, fromAnimationView, 0, 0, visibleReaction, currentAccount, SHORT_ANIMATION, incoming);
        }

        ReactionsEffectOverlay reactionsEffectOverlay = new ReactionsEffectOverlay(baseFragment.getParentActivity(), baseFragment, reactionsLayout, cell, fromAnimationView, x, y, visibleReaction, currentAccount, animationType, false, incoming);
        if (companion != null) companion.incomingCompanion = incoming;
        reactionsEffectOverlay.nextReactionOverlay = companion;
        if (animationType == SHORT_ANIMATION) {
            currentShortOverlay = reactionsEffectOverlay;
        } else {
            currentOverlay = reactionsEffectOverlay;
        }

        boolean useWindow = false;
        if (baseFragment instanceof ChatActivity) {
            ChatActivity chatActivity = (ChatActivity) baseFragment;
            if ((animationType == LONG_ANIMATION || animationType == ONLY_MOVE_ANIMATION) && chatActivity.scrimPopupWindow != null && chatActivity.scrimPopupWindow.isShowing()) {
                useWindow = true;
            }
        }

        reactionsEffectOverlay.useWindow = useWindow;
        if (useWindow) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams();
            lp.width = lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL;
            lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR;
            lp.format = PixelFormat.TRANSLUCENT;

            reactionsEffectOverlay.windowManager = baseFragment.getParentActivity().getWindowManager();
            AndroidUtilities.setPreferredMaxRefreshRate(reactionsEffectOverlay.windowManager, reactionsEffectOverlay.windowView, lp);
            reactionsEffectOverlay.windowManager.addView(reactionsEffectOverlay.windowView, lp);
            AppMotionBlur.attachRoot(reactionsEffectOverlay.windowView);
        } else {
            reactionsEffectOverlay.decorView = (FrameLayout) baseFragment.getParentActivity().getWindow().getDecorView();
            reactionsEffectOverlay.decorView.addView(reactionsEffectOverlay.windowView);
        }
        cell.invalidate();
        if (cell instanceof ChatMessageCell && ((ChatMessageCell) cell).getCurrentMessagesGroup() != null && cell.getParent() != null) {
            ((View) cell.getParent()).invalidate();
        }

        return reactionsEffectOverlay;
    }

    public static void startAnimation() {
        if (app.nimarkogram.messenger.AppConfig.disableReactionAnim) {
            return;
        }
        if (currentOverlay != null) {
            currentOverlay.beginAnimation(true);
        } else {
            startShortAnimation();
            if (currentShortOverlay != null) {
                currentShortOverlay.animateTargetReaction();
            }
        }
    }

    public static void startShortAnimation() {
        if (currentShortOverlay != null) currentShortOverlay.beginAnimation();
    }

    private void beginAnimation() {
        beginAnimation(false);
    }

    private void beginAnimation(boolean restart) {
        if (started && !restart || dismissed || viewRemoved) return;
        started = true;
        startTime = System.currentTimeMillis();
        if (!startsAtButton) performStartHaptic();
    }

    private void performStartHaptic() {
        long now = System.currentTimeMillis();
        if (cell != null && animationType != ONLY_MOVE_ANIMATION && now - lastHapticTime > 200
                && app.nimarkogram.messenger.utils.VibrateUtils.performHaptic(cell, HapticFeedbackConstants.KEYBOARD_TAP)) {
            lastHapticTime = now;
        }
    }

    private void dismiss(boolean instant) {
        if (previewMessage != null && (instant || !previewPositioned)) {
            discardUnanchored();
        } else if (instant) {
            removeCurrentView();
        } else {
            dismissed = true;
            windowView.invalidate();
        }
    }

    public static void removeCurrent(boolean instant) {
        removeCurrent(null, instant);
    }

    public static void removeCurrent(BaseFragment ownerFragment, boolean instant) {
        if (currentOverlay != null && (ownerFragment == null || currentOverlay.ownerFragment == ownerFragment)) {
            currentOverlay.dismiss(instant);
            currentOverlay = null;
        }
        if (currentShortOverlay != null && (ownerFragment == null || currentShortOverlay.ownerFragment == ownerFragment)) {
            currentShortOverlay.dismiss(instant);
            currentShortOverlay = null;
        }
    }

    public static boolean isPlaying(MessageObject messageObject, ReactionsLayoutInBubble.VisibleReaction reaction) {
        return messageObject != null && currentOverlay != null
                && !currentOverlay.dismissed && !currentOverlay.viewRemoved
                && (!currentOverlay.startsAtButton || currentOverlay.lastButtonHeight > 0f)
                && currentOverlay.hasMessageTarget
                && currentOverlay.currentAccount == messageObject.currentAccount
                && currentOverlay.dialogId == messageObject.getDialogId()
                && isPlaying(messageObject.getId(), messageObject.getGroupId(), reaction);
    }
    public static boolean isPlaying(int messageId, long groupId, ReactionsLayoutInBubble.VisibleReaction reaction) {
        if (currentOverlay != null && (currentOverlay.animationType == ONLY_MOVE_ANIMATION || currentOverlay.animationType == LONG_ANIMATION)) {
            return ((currentOverlay.groupId != 0 && groupId == currentOverlay.groupId) || messageId == currentOverlay.messageId) && currentOverlay.reaction.equals(reaction);
        }
        return false;
    }

    public static boolean isPlayingForMessage(BaseFragment owner,
            int messageId, long groupId) {
        return belongsToMessage(currentOverlay, owner, messageId, groupId)
                || belongsToMessage(currentShortOverlay, owner, messageId,
                        groupId);
    }

    private static boolean belongsToMessage(
            ReactionsEffectOverlay overlay, BaseFragment owner,
            int messageId, long groupId) {
        return overlay != null && !overlay.dismissed && !overlay.viewRemoved
                && (owner == null || overlay.ownerFragment == owner)
                && (messageId == overlay.messageId
                        || groupId != 0 && overlay.groupId == groupId);
    }


    private class AnimationView extends BackupImageView {

        public AnimationView(Context context) {
            super(context);
            getImageReceiver().setCurrentAccount(currentAccount);
            getImageReceiver().setFileLoadingPriority(FileLoader.PRIORITY_HIGH);
        }

        boolean wasPlaying;
        AnimatedEmojiDrawable animatedEmojiDrawable;
        AnimatedEmojiEffect emojiEffect;
        boolean attached;

        @Override
        protected void onDraw(Canvas canvas) {
            if (animatedEmojiDrawable != null) {
                animatedEmojiDrawable.setBounds(0, 0, getMeasuredWidth(), getMeasuredHeight());
                animatedEmojiDrawable.setAlpha(255);
                animatedEmojiDrawable.draw(canvas);
                wasPlaying = true;
                return;
            }
            if (emojiEffect != null) {
                emojiEffect.setBounds(0, 0, getMeasuredWidth(), getMeasuredHeight());
                emojiEffect.draw(canvas);
                wasPlaying = true;
                return;
            }
            if (getImageReceiver().getLottieAnimation() != null && getImageReceiver().getLottieAnimation().isRunning()) {
                wasPlaying = true;
            }
            if (!wasPlaying && getImageReceiver().getLottieAnimation() != null && !getImageReceiver().getLottieAnimation().isRunning()) {
                if (animationType == ONLY_MOVE_ANIMATION && !isStories) {
                    getImageReceiver().getLottieAnimation().setCurrentFrame(getImageReceiver().getLottieAnimation().getFramesCount() - 1, false);
                } else {
                    getImageReceiver().getLottieAnimation().setCurrentFrame(0, false);
                    getImageReceiver().getLottieAnimation().start();
                }
            }
            super.onDraw(canvas);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attached = true;
            if (animatedEmojiDrawable != null) {
                animatedEmojiDrawable.addView(this);
            }
            if (emojiEffect != null) {
                emojiEffect.setView(this);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            attached = false;
            if (animatedEmojiDrawable != null) {
                animatedEmojiDrawable.removeView(this);
            }
            if (emojiEffect != null) {
                emojiEffect.removeView(this);
            }
        }

        public void setAnimatedReactionDrawable(AnimatedEmojiDrawable animatedEmojiDrawable) {
            if (animatedEmojiDrawable != null) {
                animatedEmojiDrawable.removeView(this);
            }
            this.animatedEmojiDrawable = animatedEmojiDrawable;
            if (attached && animatedEmojiDrawable != null) {
                animatedEmojiDrawable.addView(this);
            }
        }

        public void setAnimatedEmojiEffect(AnimatedEmojiEffect effect) {
            emojiEffect = effect;
        }
    }

    public static void onScrolled(int dy) {
        if (currentOverlay != null) {
            currentOverlay.lastDrawnToY -= dy;
            if (dy != 0) {
                currentOverlay.wasScrolled = true;
            }
        }
        if (currentShortOverlay != null && currentShortOverlay.startsAtButton && currentShortOverlay.lastButtonHeight > 0f) {
            currentShortOverlay.lastDrawnToY -= dy;
        }
    }

    public static int sizeForBigReaction() {
        return (int) (Math.round(Math.min(AndroidUtilities.dp(350), Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y)) * 0.7f) / AndroidUtilities.density);
    }

    public static int sizeForAroundReaction() {
        int size = AndroidUtilities.dp(40);
        return (int) (2f * size / AndroidUtilities.density);
    }

    public static void dismissAll() {
        if (currentOverlay != null) {
            currentOverlay.dismissed = true;
        }
        if (currentShortOverlay != null) {
            currentShortOverlay.dismissed = true;
        }
    }

    private class AvatarParticle {
        ImageReceiver imageReceiver;

        public int leftTime;
        float progress;
        float outProgress;
        float jumpY;
        float fromX;
        float fromY;
        float toX;
        float toY;
        float randomScale;
        float randomRotation;
        float currentRotation;
        boolean incrementRotation;
        float globalTranslationY;
    }
}
