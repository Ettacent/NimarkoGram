/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.Reactions;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import app.nimarkogram.messenger.utils.ui.SystemTextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import org.telegram.ui.recyclerview.ChatListItemAnimator;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.ServiceFill;
import org.telegram.ui.ActionBar.ServiceType;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Cells.IMessageCell;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.AvatarsDrawable;
import org.telegram.ui.Components.ButtonBounce;
import org.telegram.ui.Components.CounterView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Stars.StarsReactionsSheet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;

public class ReactionsLayoutInBubble {

    private static final int COMPACT_REACTION_EMOJI_SHRINK = 2;

    private static boolean isCompact(View parentView) {
        return parentView instanceof ChatMessageCell && ((ChatMessageCell) parentView).isCompactMode();
    }

    private final static int ANIMATION_TYPE_IN = 1;
    private final static int ANIMATION_TYPE_OUT = 2;
    private final static int ANIMATION_TYPE_MOVE = 3;
    public float drawServiceShaderBackground;

    private static final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint tagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint cutTagPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);

    public static void initPaints(Theme.ResourcesProvider resourcesProvider) {
        paint.setColor(Theme.getColor(Theme.key_chat_inLoader, resourcesProvider));
        textPaint.setColor(Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider));
        textPaint.setTextSize(dp(12));
        textPaint.setTypeface(AndroidUtilities.bold());
        cutTagPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }
    public boolean isSmall;

    public int x;
    public int y;
    private float fromX;
    private float fromY;
    private float lastDrawnX;
    private float lastDrawnY;
    private boolean wasDrawn;
    private boolean animateMove;
    private boolean animateWidth;
    public boolean animateHeight;
    public int positionOffsetY;
    int currentAccount;
    public int height;
    public int totalHeight;
    public int width;
    public int fromWidth;
    public boolean isEmpty;
    private float touchSlop;
    public int lastLineX;
    public ArrayList<ReactionButton> reactionButtons = new ArrayList<>();
    ArrayList<ReactionButton> outButtons = new ArrayList<>();
    HashMap<String, ReactionButton> lastDrawingReactionButtons = new HashMap<>();
    HashMap<String, ReactionButton> lastDrawingReactionButtonsTmp = new HashMap<>();
    View parentView;
    MessageObject messageObject;
    private TLGen_MessageReactions boundReactions;
    Theme.ResourcesProvider resourcesProvider;
    private Integer scrimViewReaction;
    private float scrimProgress;
    private boolean scrimDirection;

    int availableWidth;
    private int lastDrawnWidth;
    boolean attached;
    private static int animationUniq;

    private final static ButtonsComparator comparator = new ButtonsComparator();
    final HashMap<VisibleReaction, ImageReceiver> animatedReactions = new HashMap<>();
    private int lastDrawTotalHeight;
    private int animateFromTotalHeight;
    public boolean hasUnreadReactions;
    public boolean hasPaidReaction;

    private static int pointer = 1;

    private final static Comparator<TLObject> usersComparator = (user1, user2) -> (int) (getPeerId(user1) - getPeerId(user2));

    private static long getPeerId(TLObject object) {
        if (object instanceof TLGen_User) {
            return ((TLGen_User) object).id;
        }
        if (object instanceof TLGen_Chat) {
            return ((TLGen_Chat) object).id;
        }
        return 0;
    }

    public boolean staticQuote;
    public boolean tags;
    private final @Nullable ServiceFill serviceFill;

    public ReactionsLayoutInBubble(View parentView, @Nullable ServiceFill serviceFill) {
        this.parentView = parentView;
        this.serviceFill = serviceFill;
        currentAccount = UserConfig.selectedAccount;
        initPaints(resourcesProvider);
        touchSlop = ViewConfiguration.get(ApplicationLoader.applicationContext).getScaledTouchSlop();
    }

    public static boolean equalsTLReaction(TLRPC.Reaction reaction, TLRPC.Reaction reaction1) {
        if (reaction instanceof TLRPC.TL_reactionEmoji && reaction1 instanceof TLRPC.TL_reactionEmoji) {
            return TextUtils.equals(((TLRPC.TL_reactionEmoji) reaction).emoticon, ((TLRPC.TL_reactionEmoji) reaction1).emoticon);
        }
        if (reaction instanceof TLRPC.TL_reactionCustomEmoji && reaction1 instanceof TLRPC.TL_reactionCustomEmoji) {
            return ((TLRPC.TL_reactionCustomEmoji) reaction).document_id == ((TLRPC.TL_reactionCustomEmoji) reaction1).document_id;
        }
        return false;
    }

    public boolean isBoundTo(MessageObject owner) {
        return messageObject == owner && (owner == null || owner.messageOwner != null && boundReactions == owner.messageOwner.reactions);
    }

    public void setMessage(MessageObject messageObject, boolean isSmall, boolean isTag, Theme.ResourcesProvider resourcesProvider) {
        final boolean sameMessage = this.messageObject != null && messageObject != null
                && this.messageObject.currentAccount == messageObject.currentAccount
                && this.messageObject.getDialogId() == messageObject.getDialogId()
                && (this.messageObject == messageObject || this.messageObject.getId() != 0
                    && this.messageObject.getId() == messageObject.getId());
        if (!sameMessage) {
            resetForAccount(messageObject == null ? currentAccount : messageObject.currentAccount);
        } else if (this.isSmall != isSmall || this.tags != isTag) {
            cancelPress();
        }
        this.resourcesProvider = resourcesProvider;
        this.isSmall = isSmall;
        this.tags = isTag;
        this.messageObject = messageObject;
        boundReactions = messageObject == null ? null : messageObject.messageOwner.reactions;
        ArrayList<ReactionButton> oldButtons = new ArrayList<>(reactionButtons);
        hasUnreadReactions = false;
        hasPaidReaction = false;
        reactionButtons.clear();
        if (messageObject != null) {
            boolean forceLikeDislikeReactions = false;

            if (forceLikeDislikeReactions && messageObject.messageOwner.reactions == null) {
                messageObject.messageOwner.reactions = new TLGen_MessageReactions_messageReactions();
            }

            comparator.dialogId = messageObject.getDialogId();
            if (messageObject.messageOwner.reactions != null && messageObject.messageOwner.reactions.results != null) {
                final TLGen_Peer peer = messageObject.messageOwner.peer_id;
                final boolean showAvatars = !staticQuote || peer != null && (peer.user_id != 0 || peer.chat_id != 0
                        || peer.channel_id != 0 && messageObject.isSupergroup());
                int totalCount = 0;
                for (int i = 0; i < messageObject.messageOwner.reactions.results.size(); i++) {
                    totalCount += messageObject.messageOwner.reactions.results.get(i).count;
                }
                boolean includeEmptyStarButton = false;
                boolean includeEmptyLikeButton = forceLikeDislikeReactions;
                boolean includeEmptyDislikeButton = forceLikeDislikeReactions;

                final TLGen_ChatFull chatInfo = MessagesController.getInstance(currentAccount).getChatFull(-messageObject.getDialogId());
                if (!isSmall && !messageObject.messageOwner.reactions.results.isEmpty() && chatInfo != null && chatInfo.paid_reactions_available) {
                    boolean hasPaidReaction = false;
                    for (int i = 0; i < messageObject.messageOwner.reactions.results.size(); i++) {
                        TLRPC.ReactionCount reactionCount = messageObject.messageOwner.reactions.results.get(i);
                        if (reactionCount.reaction instanceof TLRPC.TL_reactionPaid) {
                            hasPaidReaction = true;
                        }
                        if (reactionCount.reaction instanceof TLRPC.TL_reactionEmoji) {
                            String emoji = ((TLRPC.TL_reactionEmoji) reactionCount.reaction).emoticon;
                            if (TextUtils.equals("\uD83D\uDC4D", emoji)) {
                                includeEmptyLikeButton = false;
                            }
                            if (TextUtils.equals("\uD83D\uDC4E", emoji)) {
                                includeEmptyDislikeButton = false;
                            }
                        }
                    }
                    if (!hasPaidReaction) {
                        includeEmptyStarButton = true;
                    }
                }

                ArrayList<TLRPC.Reaction> forcedReactions = new ArrayList<>();
                if (includeEmptyStarButton) {
                    forcedReactions.add(new TLRPC.TL_reactionPaid());
                }
                if (includeEmptyLikeButton) {
                    TLRPC.TL_reactionEmoji emoji = new TLRPC.TL_reactionEmoji();
                    emoji.emoticon = "\uD83D\uDC4D";
                    forcedReactions.add(emoji);
                }
                if (includeEmptyDislikeButton) {
                    TLRPC.TL_reactionEmoji emoji = new TLRPC.TL_reactionEmoji();
                    emoji.emoticon = "\uD83D\uDC4E";
                    forcedReactions.add(emoji);
                }

                for (int i = (-forcedReactions.size()); i < messageObject.messageOwner.reactions.results.size(); i++) {
                    TLRPC.ReactionCount reactionCount;
                    if (i < 0) {
                        reactionCount = new TLRPC.TL_reactionCount();
                        reactionCount.reaction = forcedReactions.get(forcedReactions.size() + i);
                        reactionCount.chosen = false;
                        reactionCount.count = 0;
                    } else {
                        reactionCount = messageObject.messageOwner.reactions.results.get(i);
                    }
                    ReactionButton old = null;
                    for (int j = 0; j < oldButtons.size(); ++j) {
                        ReactionButton btn = oldButtons.get(j);
                        if (reactionCount.reaction instanceof TLRPC.TL_reactionPaid
                                ? sameMessage && btn.paid && btn.currentAccount == currentAccount
                                    && btn.isSmall == isSmall && btn.isTag == isTag
                                : btn.reaction.equals(reactionCount.reaction)) {
                            old = btn;
                            break;
                        }
                    }
                    if (!sameMessage && reactionCount.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                        old = null;
                    }
                    ReactionButton button = new ReactionLayoutButton(old, reactionCount, isSmall, isTag);
                    button.inGroup = messageObject.hasValidGroupId();
                    reactionButtons.add(button);
                    hasPaidReaction = hasPaidReaction || button.paid;
                    if (showAvatars && !isSmall && !isTag && messageObject.messageOwner.reactions.recent_reactions != null) {
                        ArrayList<TLObject> users = null;

                        if (messageObject.getDialogId() > 0 && !UserObject.isReplyUser(messageObject.getDialogId())) {
                            users = new ArrayList<>();
                            TLGen_User me = UserConfig.getInstance(currentAccount).getCurrentUser();
                            TLGen_User dialogUser = MessagesController.getInstance(currentAccount).getUser(messageObject.getDialogId());
                            if (reactionCount.count == 2) {
                                if (me != null) {
                                    users.add(me);
                                }
                                if (dialogUser != null) {
                                    users.add(dialogUser);
                                }
                            } else {
                                if (reactionCount.chosen) {
                                    if (me != null) {
                                        users.add(me);
                                    }
                                } else {
                                    if (dialogUser != null) {
                                        users.add(dialogUser);
                                    }
                                }
                            }
                            button.setUsers(users);
                            if (users != null && !users.isEmpty()) {
                                button.count = 0;
                                button.counterDrawable.setCount(0, false);
                            }
                        } else if (reactionCount.count <= 3 && totalCount <= 3) {
                            for (int j = 0; j < messageObject.messageOwner.reactions.recent_reactions.size(); j++) {
                                TLGen_MessagePeerReaction recent = messageObject.messageOwner.reactions.recent_reactions.get(j);
                                VisibleReaction visibleReactionPeer = VisibleReaction.fromTL(recent.reaction);
                                VisibleReaction visibleReactionCount = VisibleReaction.fromTL(reactionCount.reaction);
                                TLObject object = MessagesController.getInstance(currentAccount).getUserOrChat(MessageObject.getPeerId(recent.peer_id));
                                if (visibleReactionPeer.equals(visibleReactionCount) && object != null) {
                                    if (users == null) {
                                        users = new ArrayList<>();
                                    }
                                    users.add(object);
                                }
                            }
                            button.setUsers(users);
                            if (users != null && !users.isEmpty()) {
                                button.count = 0;
                                button.counterDrawable.setCount(0, false);
                            }
                        }
                    }
                    if (isSmall && reactionCount.count > 1 && reactionCount.chosen) {
                        ReactionButton button2 = new ReactionLayoutButton(null, reactionCount, isSmall, isTag);
                        button2.inGroup = messageObject.hasValidGroupId();
                        reactionButtons.add(button2);
                        reactionButtons.get(0).isSelected = false;
                        reactionButtons.get(1).isSelected = true;
                        reactionButtons.get(0).realCount = 1;
                        reactionButtons.get(1).realCount = 1;
                        reactionButtons.get(1).key = reactionButtons.get(1).key + "_";
                        break;
                    }
                    if (isSmall && i == 2) {
                        break;
                    }
                    if (attached) {
                        button.attach();
                    }
                }
            }
            if (!isSmall && !reactionButtons.isEmpty()) {
                comparator.currentAccount = currentAccount;
                Collections.sort(reactionButtons, comparator);
                if (!staticQuote) {
                    for (int i = 0; i < reactionButtons.size(); i++) {
                        reactionButtons.get(i).reactionCount.lastDrawnPosition = pointer++;
                    }
                }
            }
            hasUnreadReactions = MessageObject.hasUnreadReactions(messageObject.messageOwner);
        }
        for (int i = 0; i < oldButtons.size(); i++) {
            oldButtons.get(i).detach();
        }
        isEmpty = reactionButtons.isEmpty();
        if (lastSelectedButton != null) {
            ReactionButton replacement = null;
            for (ReactionButton button : reactionButtons) {
                if (TextUtils.equals(button.key, lastSelectedButton.key)) {
                    replacement = button;
                    break;
                }
            }
            if (replacement == null) {
                cancelPress();
            } else if (replacement != lastSelectedButton) {
                lastSelectedButton.bounce.setPressed(false);
                lastSelectedButton = replacement;
                replacement.bounce.setPressed(pressed);
            }
        }
    }

    private void resetForAccount(int account) {
        cancelPress();
        HashSet<ReactionButton> retired = new HashSet<>(reactionButtons);
        retired.addAll(outButtons);
        retired.addAll(lastDrawingReactionButtons.values());
        retired.addAll(lastDrawingReactionButtonsTmp.values());
        for (ReactionButton button : retired) button.detach();
        reactionButtons.clear();
        outButtons.clear();
        lastDrawingReactionButtons.clear();
        lastDrawingReactionButtonsTmp.clear();
        for (ImageReceiver receiver : animatedReactions.values()) receiver.onDetachedFromWindow();
        animatedReactions.clear();
        wasDrawn = false;
        animateMove = animateWidth = animateHeight = false;
        lastDrawnX = lastDrawnY = fromX = fromY = 0;
        lastDrawnWidth = lastDrawTotalHeight = animateFromTotalHeight = 0;
        fromWidth = 0;
        scrimViewReaction = null;
        scrimProgress = 0f;
        scrimDirection = false;
        currentAccount = account;
    }

    private final ArrayList<Integer> reactionLineWidths = new ArrayList<>();
    public void measure(int availableWidth, int gravity) {
        height = 0;
        width = 0;
        positionOffsetY = 0;
        totalHeight = 0;
        if (isEmpty) {
            return;
        }
        this.availableWidth = availableWidth;
        reactionLineWidths.clear();
        final int chipHeight = parentView instanceof ChatMessageCell ? ((ChatMessageCell) parentView).getReactionHeight() : dp(26);
        int maxWidth = 0;
        int currentX = 0;
        int currentY = 0;
        int lineOffset = 0;
        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton button = reactionButtons.get(i);
            if (button.isSmall) {
                button.width = dp(14);
                button.height = dp(14);
            } else if (button.isTag) {
                button.width = dp(42);
                button.height = dp(26);
                if (button.hasName) {
                    button.width += button.textDrawable.getAnimateToWidth() + dp(8);
                } else if (button.counterDrawable != null && button.count > 1) {
                    button.width += button.counterDrawable.getCurrentWidth() + dp(8);
                }
            } else {
                button.width = (int) (dp(8) + dp(20) + dp(button.animatedEmojiDrawable != null ? 6 : 4));
                if (button.avatarsDrawable != null && button.users.size() > 0) {
                    button.users.size();
                    int c1 = 1;
                    int c2 = button.users.size() > 1 ? button.users.size() - 1 : 0;
                    button.width += dp(2) + c1 * dp(20) + c2 * dp(20) * 0.8f + dp(1);
                    button.avatarsDrawable.height = chipHeight;
                } else if (button.hasName) {
                    button.width += button.textDrawable.getAnimateToWidth() + dp(8);
                } else if (button.counterDrawable.getCurrentWidth() > 0) {
                    button.width += button.counterDrawable.getCurrentWidth() + dp(isCompact(parentView) ? 9 : 8);
                } else {
                    button.width -= dp(1);
                }
                button.height = chipHeight;
                button.counterDrawable.setSize(chipHeight, dp(100));
            }

            if (currentX > 0 && currentX + button.width > availableWidth) {
                reactionLineWidths.add(currentX);
                currentX = 0;
                currentY += button.height + dp(4);
                lineOffset++;
            }
            button.x = currentX;
            button.y = currentY;
            button.top = lineOffset;
            currentX += button.width + dp(4);
            if (currentX > maxWidth) {
                maxWidth = currentX;
            }
        }
        reactionLineWidths.add(currentX);
        if (gravity == Gravity.RIGHT && !reactionButtons.isEmpty()) {
            int fromP = 0;
            int startY = reactionButtons.get(0).y;
            for (int i = 0; i < reactionButtons.size(); i++) {
                if (reactionButtons.get(i).y != startY) {
                    final int thisLineOffset = availableWidth - (reactionButtons.get(i - 1).x + reactionButtons.get(i - 1).width);
                    for (int k = fromP; k < i; k++) {
                        reactionButtons.get(k).x += thisLineOffset;
                    }
                    fromP = i;
                    startY = reactionButtons.get(i).y;
                }
            }
            int last = reactionButtons.size() - 1;
            final int thisLineOffset = availableWidth - (reactionButtons.get(last).x + reactionButtons.get(last).width);
            for (int k = fromP; k <= last; k++) {
                reactionButtons.get(k).x += thisLineOffset;
            }
        } else if (gravity == Gravity.CENTER_HORIZONTAL && !reactionButtons.isEmpty()) {
            for (int i = 0; i < reactionButtons.size(); i++) {
                final ReactionButton btn = reactionButtons.get(i);
                final float rowWidth = btn.top < 0 || btn.top >= reactionLineWidths.size() ? 0 : reactionLineWidths.get(btn.top);
                btn.x += (availableWidth - rowWidth) / 2.0f;
            }
        }
        lastLineX = currentX;
        if (gravity == Gravity.RIGHT || gravity == Gravity.CENTER_HORIZONTAL) {
            width = availableWidth;
        } else {
            width = maxWidth;
        }
        height = currentY + (reactionButtons.size() == 0 ? 0 : reactionButtons.get(0).isTag ? dp(26) : chipHeight);
        drawServiceShaderBackground = 0f;
    }

    private final RectF scrimRect = new RectF();
    private final Rect scrimRect2 = new Rect();

    public float getCurrentY(float animationProgress) {
        if (isEmpty) return lastDrawnY;
        return animateMove ? y * animationProgress + fromY * (1f - animationProgress) : y;
    }

    private boolean hasUnreadReaction(TLRPC.Reaction reaction) {
        for (int i = 0; i < boundReactions.recent_reactions.size(); i++) {
            TLGen_MessagePeerReaction recent = boundReactions.recent_reactions.get(i);
            if (recent != null && recent.unread && (reaction.equals(recent.reaction)
                    || reaction instanceof TLRPC.TL_reactionPaid && recent.reaction instanceof TLRPC.TL_reactionPaid)) {
                return true;
            }
        }
        return false;
    }

    public boolean isReactionVisible(float clipTop, int clipBottom, float progress) {
        if (isEmpty || boundReactions == null || height <= 0 || !parentView.isLaidOut() || parentView.isLayoutRequested()
                || !parentView.isShown() || parentView.getWindowVisibility() != View.VISIBLE || parentView.getAlpha() <= 0f
                || parentView.getWidth() <= 0 || parentView.getHeight() <= 0
                || parentView.getScaleX() == 0f || parentView.getScaleY() == 0f) {
            return false;
        }
        if (!(parentView.getParent() instanceof View list) || !list.getLocalVisibleRect(scrimRect2)) return false;
        if (list.getClipBounds(AndroidUtilities.rectTmp2) && !scrimRect2.intersect(AndroidUtilities.rectTmp2)) return false;
        final float sx = parentView.getScaleX(), sy = parentView.getScaleY();
        final float x0 = parentView.getX() + (1f - sx) * parentView.getPivotX();
        final float y0 = parentView.getY() + (1f - sy) * parentView.getPivotY();
        float left = (scrimRect2.left - x0) / sx, right = (scrimRect2.right - x0) / sx;
        float top = (Math.max(clipTop, scrimRect2.top) - y0) / sy;
        float bottom = (Math.min(clipBottom, scrimRect2.bottom) - y0) / sy;
        if (sx < 0f) { float swap = left; left = right; right = swap; }
        if (sy < 0f) { float swap = top; top = bottom; bottom = swap; }
        scrimRect2.set(0, 0, parentView.getWidth(), parentView.getHeight());
        if (parentView.getClipBounds(AndroidUtilities.rectTmp2) && !scrimRect2.intersect(AndroidUtilities.rectTmp2)) return false;
        left = Math.max(left, scrimRect2.left);
        right = Math.min(right, scrimRect2.right);
        top = Math.max(top, scrimRect2.top);
        bottom = Math.min(bottom, scrimRect2.bottom);
        if (bottom <= top || right <= left) return false;
        hasUnreadReactions = MessageObject.hasUnreadReactions(boundReactions);
        final float layoutTop = parentView.getPaddingTop() + getCurrentY(progress);
        final float layoutX = (animateMove ? x * progress + fromX * (1f - progress) : x)
                + (parentView instanceof ChatActionCell action ? action.sideMenuWidth / 2f : 0f);
        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton button = reactionButtons.get(i);
            if (button.realCount <= 0 || button.height <= 0 || button.width <= 0
                    || button.animationType == ANIMATION_TYPE_IN && progress <= 0f) {
                continue;
            }
            float y = button.y, bx = button.x, width = button.width;
            if (button.animationType == ANIMATION_TYPE_MOVE && progress != 1f) {
                y = button.y * progress + button.animateFromY * (1f - progress);
                bx = button.x * progress + button.animateFromX * (1f - progress);
                width = button.width * progress + button.animateFromWidth * (1f - progress);
            }
            float inset = button.animationType == ANIMATION_TYPE_IN ? width * .25f * (1f - progress) : 0f;
            if (layoutX + bx + inset >= right || layoutX + bx + width - inset <= left) continue;
            final float center = layoutTop + y + button.height * .5f;
            final float half = button.height * (button.animationType == ANIMATION_TYPE_IN ? .25f * (1f + progress) : .5f);
            final float visible = Math.min(bottom, center + half) - Math.max(top, center - half);
            if (visible >= Math.min(dp(10) / Math.abs(sy), half) && (!hasUnreadReactions || hasUnreadReaction(button.reaction))) {
                return true;
            }
        }
        return false;
    }

    public boolean isVisible(float top, float bottom, float animationProgress) {
        if (isEmpty && outButtons.isEmpty()) return false;
        final float currentY = getCurrentY(animationProgress);
        final float currentHeight = isEmpty ? lastDrawTotalHeight
                : Math.max(height, getCurrentTotalHeight(animationProgress));
        if (currentY <= bottom && currentY + currentHeight >= top) return true;
        if (animationProgress == 1f) return false;

        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton button = reactionButtons.get(i);
            float buttonY = button.y;
            float scale = 1f;
            if (button.animationType == ANIMATION_TYPE_MOVE) {
                buttonY = button.y * animationProgress + button.animateFromY * (1f - animationProgress);
            } else if (button.animationType == ANIMATION_TYPE_IN) {
                if (animationProgress <= 0f) continue;
                scale = 0.5f + 0.5f * animationProgress;
            }
            final float buttonTop = currentY + buttonY + button.height * (1f - scale) / 2f;
            if (buttonTop <= bottom && buttonTop + button.height * scale >= top) return true;
        }
        if (animationProgress < 1f) {
            final float scale = 0.5f + 0.5f * (1f - animationProgress);
            for (int i = 0; i < outButtons.size(); i++) {
                ReactionButton button = outButtons.get(i);
                final float buttonTop = currentY + button.y + button.height * (1f - scale) / 2f;
                if (buttonTop <= bottom && buttonTop + button.height * scale >= top) return true;
            }
        }
        return false;
    }

    public void draw(Canvas canvas, float animationProgress, Integer drawOnlyReaction) {
        if (isEmpty && outButtons.isEmpty()) {
            return;
        }
        float totalX = this.x;
        float totalY = getCurrentY(animationProgress);
        if (isEmpty) {
            totalX = lastDrawnX;
        } else if (animateMove) {
            totalX = totalX * (animationProgress) + fromX * (1f - animationProgress);
        }
        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton reactionButton = reactionButtons.get(i);
            if (scrimViewReaction == null && drawOnlyReaction == null && scrimProgress < .5f) {
                reactionButton.detachPreview();
            }
            if (Objects.equals(reactionButton.reaction.hashCode(), scrimViewReaction)) {
                if (drawOnlyReaction == null) reactionButton.effectBounds.setEmpty();
                continue;
            }
            if (drawOnlyReaction != null && reactionButton.reaction.hashCode() != drawOnlyReaction) {
                continue;
            }
            canvas.save();
            float x = reactionButton.x;
            float y = reactionButton.y;
            if (animationProgress != 1f && reactionButton.animationType == ANIMATION_TYPE_MOVE) {
                x = reactionButton.x * animationProgress + reactionButton.animateFromX * (1f - animationProgress);
                y = reactionButton.y * animationProgress + reactionButton.animateFromY * (1f - animationProgress);
            }
            float alpha = reactionButton.animationType == ANIMATION_TYPE_IN ? animationProgress : 1f;
            if (reactionButton.previewStartAlpha >= 0f) {
                alpha = AndroidUtilities.lerp(reactionButton.previewStartAlpha, 1f, animationProgress);
            }
            float scale = 0.5f + 0.5f * alpha;
            if (alpha != 1f) {
                canvas.scale(scale, scale, totalX + x + reactionButton.width / 2f, totalY + y + reactionButton.height / 2f);
            }
            reactionButton.draw(canvas, totalX + x, totalY + y, reactionButton.animationType == ANIMATION_TYPE_MOVE ? animationProgress : 1f, alpha, drawOnlyReaction != null, scrimDirection, scrimProgress);
            if (drawOnlyReaction == null) reactionButton.recordEffectBounds(totalX + x, totalY + y, scale, alpha);
            canvas.restore();
            if (drawOnlyReaction == null && messageObject != null && messageObject.isSettingsPreview()) {
                previewDrawnX = totalX;
                previewDrawnY = totalY;
                reactionButton.previewAlpha = alpha;
                reactionButton.previewX = x;
                reactionButton.previewY = y;
                reactionButton.previewWidth = reactionButton.animationType == ANIMATION_TYPE_MOVE
                        ? AndroidUtilities.lerp((float) reactionButton.animateFromWidth, reactionButton.width, animationProgress)
                        : reactionButton.width;
                reactionButton.recordPreviewHit(canvas, totalX + x, totalY + y, scale);
            }
        }

        for (int i = 0; i < outButtons.size(); i++) {
            ReactionButton reactionButton = outButtons.get(i);
            float alpha = 1f - animationProgress;
            if (reactionButton.previewStartAlpha >= 0f) alpha *= reactionButton.previewStartAlpha;
            if (drawOnlyReaction == null && messageObject != null && messageObject.isSettingsPreview()) {
                previewDrawnX = totalX;
                previewDrawnY = totalY;
                reactionButton.previewAlpha = alpha;
                reactionButton.previewX = reactionButton.x;
                reactionButton.previewY = reactionButton.y;
                reactionButton.previewWidth = reactionButton.width;
            }
            float s = 0.5f + 0.5f * alpha;
            canvas.save();
            canvas.scale(s, s, totalX + reactionButton.x + reactionButton.width / 2f, totalY + reactionButton.y + reactionButton.height / 2f);
            outButtons.get(i).draw(canvas, totalX + reactionButton.x, totalY + reactionButton.y, 1f, alpha, false, scrimDirection, scrimProgress);
            canvas.restore();
        }
    }

    public boolean hasOverlay() {
        return hasPaidReaction && !(isEmpty && outButtons.isEmpty())
            && LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_REACTIONS)
            && LiteMode.isEnabled(LiteMode.FLAG_PARTICLES);
    }

    public boolean drawOverlay(Canvas canvas, float animationProgress) {
        if (isEmpty && outButtons.isEmpty()) {
            return false;
        }
        float totalX = this.x;
        float totalY = getCurrentY(animationProgress);
        if (isEmpty) {
            totalX = lastDrawnX;
        } else if (animateMove) {
            totalX = totalX * (animationProgress) + fromX * (1f - animationProgress);
        }
        boolean needsInvalidate = false;
        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton reactionButton = reactionButtons.get(i);
            if (!reactionButton.paid) continue;
            canvas.save();
            float x = reactionButton.x;
            float y = reactionButton.y;
            if (animationProgress != 1f && reactionButton.animationType == ANIMATION_TYPE_MOVE) {
                x = reactionButton.x * animationProgress + reactionButton.animateFromX * (1f - animationProgress);
                y = reactionButton.y * animationProgress + reactionButton.animateFromY * (1f - animationProgress);
            }
            float alpha = reactionButton.animationType == ANIMATION_TYPE_IN ? animationProgress : 1f;
            if (alpha != 1f) {
                float s = 0.5f + 0.5f * alpha;
                canvas.scale(s, s, totalX + x + reactionButton.width / 2f, totalY + y + reactionButton.height / 2f);
            }
            needsInvalidate = reactionButton.drawOverlay(canvas, totalX + x, totalY + y, reactionButton.animationType == ANIMATION_TYPE_MOVE ? animationProgress : 1f, alpha, false) || needsInvalidate;
            canvas.restore();
        }
        for (int i = 0; i < outButtons.size(); i++) {
            ReactionButton reactionButton = outButtons.get(i);
            if (!reactionButton.paid) continue;
            float s = 0.5f + 0.5f * (1f - animationProgress);
            canvas.save();
            canvas.scale(s, s, totalX + reactionButton.x + reactionButton.width / 2f, totalY + reactionButton.y + reactionButton.height / 2f);
            needsInvalidate = reactionButton.drawOverlay(canvas, totalX + reactionButton.x, totalY + reactionButton.y, 1f, (1f - animationProgress), false) || needsInvalidate;
            canvas.restore();
        }
        return needsInvalidate;
    }

    public void drawPreview(View view, Canvas canvas, int offset, Integer drawOnlyReaction) {
        if (isEmpty && outButtons.isEmpty()) {
            return;
        }
        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton reactionButton = reactionButtons.get(i);
            if (drawOnlyReaction != null && reactionButton.reaction.hashCode() != drawOnlyReaction) {
                continue;
            }
            if (drawOnlyReaction != null) {
                AndroidUtilities.rectTmp.set(reactionButton.drawingImageRect);
                final float scrimSize = dp(140), p = dp(14);
                final int parentWidth = getParentWidth();
                final float left = Utilities.clamp(AndroidUtilities.rectTmp.left - dp(12), parentWidth - scrimSize - dp(24), dp(24));
                scrimRect.set(left, AndroidUtilities.rectTmp.top - p - scrimSize + offset, left + scrimSize, AndroidUtilities.rectTmp.top - p + offset);

                final float progress = CubicBezierInterpolator.EASE_OUT_QUINT.getInterpolation(scrimProgress);
                AndroidUtilities.lerp(AndroidUtilities.rectTmp, scrimRect, progress, scrimRect);

                reactionButton.attachPreview(view);
                scrimRect2.set((int) scrimRect.left, (int) scrimRect.top, (int) scrimRect.right, (int) scrimRect.bottom);
                reactionButton.drawPreview(view, canvas, scrimRect, progress);
            }
        }
    }

    private int getParentWidth() {
        if (parentView instanceof ChatMessageCell) {
            return ((ChatMessageCell) parentView).getParentWidth();
        }
        return AndroidUtilities.displaySize.x;
    }

    private void didPressReaction(TLRPC.ReactionCount reaction, boolean longpress, float x, float y) {
        if (parentView instanceof IMessageCell) {
            ((IMessageCell) parentView).didPressReactionFromLayout(reaction, longpress, x, y);
        }
    }

    public void recordDrawingState() {
        lastDrawingReactionButtons.clear();
        for (int i = 0; i < reactionButtons.size(); i++) {
            lastDrawingReactionButtons.put(reactionButtons.get(i).key, reactionButtons.get(i));
        }
        wasDrawn = !isEmpty;
        lastDrawnX = x;
        lastDrawnY = y;
        lastDrawnWidth = width;
        lastDrawTotalHeight = totalHeight;
    }

    private float previewDrawnX, previewDrawnY;

    public void releasePreviewReceivers(boolean all) {
        if (animatedReactions.isEmpty() || messageObject == null || !messageObject.isSettingsPreview()) return;
        var iterator = animatedReactions.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!all) {
                boolean active = false;
                for (ReactionButton button : reactionButtons) {
                    if (entry.getKey().isSame(button.reaction)) {
                        active = true;
                        break;
                    }
                }
                if (active) continue;
            }
            entry.getValue().onDetachedFromWindow();
            iterator.remove();
        }
    }

    public void capturePreviewButtons(HashMap<String, ReactionButton> snapshot) {
        if (messageObject == null || !messageObject.isSettingsPreview()) return;
        for (ReactionButton button : outButtons) {
            if (button.wasDrawn && button.previewAlpha > 0) snapshot.put(button.key, button);
        }
        for (ReactionButton button : reactionButtons) {
            if (button.wasDrawn && button.previewAlpha > 0) snapshot.put(button.key, button);
        }
    }

    public void resumePreviewButtons(HashMap<String, ReactionButton> snapshot) {
        if (messageObject == null || !messageObject.isSettingsPreview()) return;
        if (!snapshot.isEmpty()) {
            fromX = lastDrawnX = previewDrawnX;
            fromY = lastDrawnY = previewDrawnY;
            animateMove = true;
        }
        for (ReactionButton button : reactionButtons) {
            ReactionButton previous = snapshot.remove(button.key);
            button.previewStartAlpha = previous != null ? previous.previewAlpha : 0f;
            if (previous != null) {
                button.animateFromX = Math.round(previous.previewX);
                button.animateFromY = Math.round(previous.previewY);
                button.animateFromWidth = Math.round(previous.previewWidth);
                if (button.animationType != ANIMATION_TYPE_MOVE && (button.animateFromX != button.x
                        || button.animateFromY != button.y || button.animateFromWidth != button.width)) {
                    button.fromBackgroundColor = previous.lastDrawnBackgroundColor;
                    button.fromTextColor = previous.lastDrawnTextColor;
                    button.fromTagDotColor = previous.lastDrawnTagDotColor;
                    button.animationType = ANIMATION_TYPE_MOVE;
                }
            }
        }
        for (ReactionButton button : outButtons) {
            ReactionButton previous = snapshot.remove(button.key);
            button.previewStartAlpha = previous != null ? previous.previewAlpha : 0f;
            if (previous != null) {
                button.x = Math.round(previous.previewX);
                button.y = Math.round(previous.previewY);
                button.width = Math.round(previous.previewWidth);
            }
        }
        for (ReactionButton button : snapshot.values()) {
            if (button.previewAlpha <= 0f) continue;
            button.previewStartAlpha = button.previewAlpha;
            button.x = Math.round(button.previewX);
            button.y = Math.round(button.previewY);
            button.width = Math.round(button.previewWidth);
            button.drawImage = button.lastImageDrawn;
            button.attach();
            outButtons.add(button);
        }
    }

    public boolean animateChange() {
        if (messageObject == null) {
            return false;
        }
        boolean changed = false;
        lastDrawingReactionButtonsTmp.clear();
        for (int i = 0; i < outButtons.size(); i++) {
            outButtons.get(i).detach();
        }
        outButtons.clear();
        lastDrawingReactionButtonsTmp.putAll(lastDrawingReactionButtons);
        for (int i = 0; i < reactionButtons.size(); i++) {
            ReactionButton button = reactionButtons.get(i);
            ReactionButton lastButton = lastDrawingReactionButtonsTmp.get(button.key);
            if (lastButton != null && button.isSmall != lastButton.isSmall) {
                lastButton = null;
            }
            if (lastButton != null) {
                lastDrawingReactionButtonsTmp.remove(button.key);
                if (button.x != lastButton.x || button.y != lastButton.y || button.width != lastButton.width || button.count != lastButton.count || button.choosen != lastButton.choosen || button.avatarsDrawable != null || lastButton.avatarsDrawable != null) {
                    button.animateFromX = lastButton.x;
                    button.animateFromY = lastButton.y;
                    button.animateFromWidth = lastButton.width;

                    button.fromTextColor = lastButton.lastDrawnTextColor;
                    button.fromBackgroundColor = lastButton.lastDrawnBackgroundColor;
                    button.fromTagDotColor = lastButton.lastDrawnTagDotColor;
                    button.animationType = ANIMATION_TYPE_MOVE;

                    if (button.count != lastButton.count && button.counterDrawable != null) {
                        button.counterDrawable.setCount(lastButton.count, false);
                        button.counterDrawable.setCount(button.count, true);
                    }
                    if (button.avatarsDrawable != null || lastButton.avatarsDrawable != null) {
                        if (button.avatarsDrawable == null) {
                            button.setUsers(new ArrayList<>());
                        }
                        if (lastButton.avatarsDrawable == null) {
                            lastButton.setUsers(new ArrayList<>());
                        }
                        if (!equalsUsersList(lastButton.users, button.users) && button.avatarsDrawable != null) {
                            button.avatarsDrawable.animateFromState(lastButton.avatarsDrawable, currentAccount, false);
                        }
                    }
                    changed = true;
                } else {
                    button.animationType = 0;
                }
            } else {
                changed = true;
                button.animationType = ANIMATION_TYPE_IN;
            }
        }
        if (!lastDrawingReactionButtonsTmp.isEmpty()) {
            changed = true;
            outButtons.addAll(lastDrawingReactionButtonsTmp.values());
            for (int i = 0; i < outButtons.size(); i++) {
                outButtons.get(i).drawImage = outButtons.get(i).lastImageDrawn;
                outButtons.get(i).attach();
            }
        }

        if (wasDrawn && (lastDrawnX != x || lastDrawnY != y)) {
            animateMove = true;
            fromX = lastDrawnX;
            fromY = lastDrawnY;
            changed = true;
        }

        if (lastDrawnWidth != width) {
            animateWidth = true;
            fromWidth = lastDrawnWidth;
            changed = true;
        }

        if (lastDrawTotalHeight != totalHeight) {
            animateHeight = true;
            animateFromTotalHeight = lastDrawTotalHeight;
            changed = true;
        }

        return changed;
    }

    private boolean equalsUsersList(ArrayList<TLObject> users, ArrayList<TLObject> users1) {
        if (users == null || users1 == null || users.size() != users1.size()) {
            return false;
        }
        for (int i = 0; i < users.size(); i++) {
            TLObject user1 = users.get(i);
            TLObject user2 = users1.get(i);
            if (user1 == null || user2 == null || getPeerId(user1) != getPeerId(user2)) {
                return false;
            }
        }
        return true;
    }

    public void resetAnimation() {
        for (int i = 0; i < outButtons.size(); i++) {
            outButtons.get(i).detach();
        }
        outButtons.clear();
        animateMove = false;
        animateWidth = false;
        animateHeight = false;
        for (int i = 0; i < reactionButtons.size(); i++) {
            reactionButtons.get(i).animationType = 0;
            reactionButtons.get(i).previewStartAlpha = -1f;
        }
    }

    public ReactionButton getReactionButton(VisibleReaction visibleReaction) {
        String hash;
        if (visibleReaction.isStar) {
            hash = "stars";
        } else if (visibleReaction.emojicon != null) {
            hash = visibleReaction.emojicon;
        } else {
            hash = Long.toString(visibleReaction.documentId);
        }
        return getReactionButton(hash);
    }

    public ReactionButton getReactionButton(String hash) {
        if (isSmall) {
            ReactionButton button = lastDrawingReactionButtons.get(hash + "_");
            if (button != null) {
                return button;
            }
        }
        return lastDrawingReactionButtons.get(hash);
    }

    ReactionButton getDrawnEffectButton(VisibleReaction reaction) {
        for (int i = reactionButtons.size() - 1; i >= 0; i--) {
            ReactionButton button = reactionButtons.get(i);
            if (!button.effectBounds.isEmpty() && (button.paid ? reaction.isStar : reaction.isSame(button.reaction))) {
                return button;
            }
        }
        return null;
    }

    public void setScrimReaction(Integer scrimViewReaction) {
        this.scrimViewReaction = scrimViewReaction;
    }

    public void setScrimProgress(float scrimProgress) {
        this.scrimProgress = scrimProgress;
    }

    public void setScrimProgress(float scrimProgress, boolean direction) {
        this.scrimProgress = scrimProgress;
        this.scrimDirection = direction;
    }

    public class ReactionLayoutButton extends ReactionButton {
        public ReactionLayoutButton(ReactionButton reuseFrom, TLRPC.ReactionCount reactionCount, boolean isSmall, boolean isTag) {
            super(reuseFrom, currentAccount, parentView, reactionCount, isSmall, isTag, resourcesProvider);
        }

        @Override
        protected boolean isPlaying() {
            return ReactionsEffectOverlay.isPlaying(messageObject, visibleReaction);
        }

        @Override
        protected boolean isOutOwner() {
            return messageObject.isOutOwner();
        }

        @Override
        protected float getDrawServiceShaderBackground() {
            return drawServiceShaderBackground;
        }

        @Override
        protected @Nullable ServiceFill getServiceFill() {
            return serviceFill;
        }

        @Override
        protected boolean supportsImageReceiverCache() {
            return true;
        }

        @Override
        protected ImageReceiver getImageReceiver() {
            return animatedReactions.get(visibleReaction);
        }

        @Override
        protected void removeImageReceiver() {
            animatedReactions.remove(visibleReaction);
        }
    }

    public boolean verifyDrawable(Drawable drawable) {
        if (drawable instanceof AnimatedTextView.AnimatedTextDrawable) {
            return true;
        }
        return false;
    }

    private static class EmojiPresentation {
        final AnimatedEmojiDrawable drawable;
        final View parent;
        final boolean animatedReactions = LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_REACTIONS);
        final boolean animatedKeyboard = LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_KEYBOARD);
        final float density = AndroidUtilities.density;
        int attachedButtons;
        int color;
        boolean hasColor;

        EmojiPresentation(AnimatedEmojiDrawable drawable, View parent) {
            this.drawable = drawable;
            this.parent = parent;
        }

        boolean isCurrentConfig() {
            return animatedReactions == LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_REACTIONS)
                    && animatedKeyboard == LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_KEYBOARD)
                    && density == AndroidUtilities.density;
        }

        void attach() {
            if (attachedButtons++ == 0) drawable.addView(parent);
        }

        void detach() {
            if (attachedButtons > 0 && --attachedButtons == 0) drawable.removeView(parent);
        }

        void setColor(int color, PorterDuffColorFilter filter) {
            if (!hasColor || this.color != color) {
                this.color = color;
                hasColor = true;
                drawable.setColorFilter(filter);
            }
        }
    }

    public static class ReactionButton {

        private final TLRPC.ReactionCount reactionCount;
        private final boolean isSmall;
        public int animationType;
        public int animateFromX;
        public int animateFromY;
        public int animateFromWidth;
        public int fromBackgroundColor;
        public int fromTagDotColor;
        public int fromTextColor;
        public int realCount;
        public int choosenOrder;
        public boolean drawImage = true;
        public boolean paid;
        public boolean lastImageDrawn;
        public boolean wasDrawn;
        public String key;
        public boolean choosen;
        public boolean drawBgOnlyIfChosen;

        public String countText;
        public TLRPC.Reaction reaction;
        VisibleReaction visibleReaction;
        android.graphics.Rect drawingImageRect = new Rect();
        private float previewStartAlpha = -1f;
        private float previewAlpha;
        private float previewX, previewY, previewWidth;
        private RectF previewHitBounds;
        final RectF effectBounds = new RectF();
        private float paintedBounceScale = 1f;
        private int paintedWidth;

        public boolean hasName;
        public String name;

        public int count;
        public int x;
        public int y;
        public int top;
        public int width;
        public int height;
        public ImageReceiver imageReceiver;
        public AnimatedEmojiDrawable animatedEmojiDrawable;
        private EmojiPresentation emojiPresentation;
        private EmojiPresentation attachedEmojiPresentation;
        private AnimatedEmojiDrawable attachedEmojiDrawable;
        int animatedEmojiDrawableColor;
        private PorterDuffColorFilter animatedEmojiColorFilter;
        public CounterView.CounterDrawable counterDrawable;
        public AnimatedTextView.AnimatedTextDrawable textDrawable;
        public AnimatedTextView.AnimatedTextDrawable scrimPreviewCounterDrawable;
        private boolean lastScrimProgressDirection;
        int backgroundColor;
        int textColor;
        int serviceBackgroundColor;
        int serviceTextColor;

        public int lastDrawnTextColor;
        public int lastDrawnBackgroundColor;
        public int lastDrawnTagDotColor;
        boolean isSelected;

        public boolean inGroup;
        public boolean isTag;
        AvatarsDrawable avatarsDrawable;
        ArrayList<TLObject> users;

        private final int currentAccount;
        private final View parentView;
        private final Theme.ResourcesProvider resourcesProvider;

        public final ButtonBounce bounce;
        private StarsReactionsSheet.Particles particles;

        private RLottieDrawable starDrawable;

        protected int getCacheType() {
            if (isTag) {
                return AnimatedEmojiDrawable.CACHE_TYPE_SAVED_REACTION;
            }
            return AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW;
        }

        public ReactionButton(ReactionButton reuseFrom, int currentAccount, View parentView, TLRPC.ReactionCount reactionCount, boolean isSmall, boolean isTag, Theme.ResourcesProvider resourcesProvider) {
            if (reuseFrom != null && reuseFrom.currentAccount != currentAccount) reuseFrom = null;
            this.currentAccount = currentAccount;
            this.parentView = parentView;
            this.bounce = new ButtonBounce(parentView);
            this.resourcesProvider = resourcesProvider;
            this.isTag = isTag;
            if (reuseFrom != null) {
                counterDrawable = reuseFrom.counterDrawable;
            }
            if (imageReceiver == null) {
                imageReceiver = new ImageReceiver();
                imageReceiver.setCurrentAccount(currentAccount);
                imageReceiver.setCrossfadeOnReady(true);
            }
            if (counterDrawable == null) {
                counterDrawable = new CounterView.CounterDrawable(parentView, false, null);
            }
            if (textDrawable == null) {
                textDrawable = new AnimatedTextView.AnimatedTextDrawable(true, true, true);
                textDrawable.ignoreRTL = true;
                textDrawable.setAnimationProperties(.4f, 0, 320, CubicBezierInterpolator.EASE_OUT_QUINT);
                textDrawable.setTextSize(dp(13));
                textDrawable.setCallback(supercallback);
                textDrawable.setTypeface(AndroidUtilities.bold());
                textDrawable.setOverrideFullWidth(AndroidUtilities.displaySize.x);
            }
            if (scrimPreviewCounterDrawable == null) {
                scrimPreviewCounterDrawable = new AnimatedTextView.AnimatedTextDrawable(false, false, false, true);
                scrimPreviewCounterDrawable.setTextSize(dp(12));
                scrimPreviewCounterDrawable.setCallback(supercallback);
                scrimPreviewCounterDrawable.setTypeface(AndroidUtilities.bold());
                scrimPreviewCounterDrawable.setOverrideFullWidth(AndroidUtilities.displaySize.x);
                scrimPreviewCounterDrawable.setScaleProperty(.35f);
            }
            this.reactionCount = reactionCount;
            this.reaction = reactionCount.reaction;
            this.visibleReaction = VisibleReaction.fromTL(reactionCount.reaction);
            this.count = reactionCount.count;
            this.choosen = reactionCount.chosen;
            this.realCount = reactionCount.count;
            this.choosenOrder = reactionCount.chosen_order;
            this.isSmall = isSmall;
            if (this.reaction instanceof TLRPC.TL_reactionPaid) {
                this.key = "stars";
            } else if (this.reaction instanceof TLRPC.TL_reactionEmoji) {
                this.key = ((TLRPC.TL_reactionEmoji) this.reaction).emoticon;
            } else if (this.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                this.key = Long.toString(((TLRPC.TL_reactionCustomEmoji) this.reaction).document_id);
            } else {
                throw new RuntimeException("unsupported");
            }
            imageReceiver.setParentView(parentView);
            isSelected = reactionCount.chosen;
            counterDrawable.updateVisibility = false;
            counterDrawable.shortFormat = true;

            if (reaction != null) {
                if (visibleReaction.isStar) {
                    paid = true;
                    if (LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_REACTIONS)) {
                        if (reuseFrom != null && reuseFrom.starDrawable != null) {
                            starDrawable = reuseFrom.starDrawable;
                        } else {
                            starDrawable = new RLottieDrawable(R.raw.star_reaction_click, dp(40), dp(40));
                        }
                        imageReceiver.setImageBitmap(starDrawable);
                    } else {
                        imageReceiver.setImageBitmap(ApplicationLoader.applicationContext.getResources().getDrawable(R.drawable.star_reaction).mutate());
                    }
                    particles = reuseFrom != null && reuseFrom.particles != null ? reuseFrom.particles : new StarsReactionsSheet.Particles(StarsReactionsSheet.Particles.TYPE_RADIAL, SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_HIGH ? 18 : 8);
                } else if (visibleReaction.emojicon != null) {
                    ReactionsUtils.bindStandardReactionIcon(imageReceiver, currentAccount, visibleReaction.emojicon, false);
                } else if (visibleReaction.documentId != 0) {
                    if (reuseFrom != null && reuseFrom.emojiPresentation != null && reuseFrom.emojiPresentation.isCurrentConfig()
                            && reuseFrom.parentView == parentView && reuseFrom.isSmall == isSmall && reuseFrom.isTag == isTag
                            && reuseFrom.animatedEmojiDrawable == reuseFrom.emojiPresentation.drawable
                            && reuseFrom.animatedEmojiDrawable.isSameEmoji(currentAccount, getCacheType(), visibleReaction.documentId)) {
                        emojiPresentation = reuseFrom.emojiPresentation;
                    } else {
                        emojiPresentation = new EmojiPresentation(
                                new AnimatedEmojiDrawable(getCacheType(), currentAccount, visibleReaction.documentId), parentView);
                    }
                    animatedEmojiDrawable = emojiPresentation.drawable;
                }
            }

            counterDrawable.setSize(dp(26), dp(100));
            counterDrawable.textPaint = textPaint;
            if (isTag) {
                name = MessagesController.getInstance(currentAccount).getSavedTagName(reaction);
                hasName = !TextUtils.isEmpty(name);
            }
            if (hasName) {
                textDrawable.setText(Emoji.replaceEmoji(name, textDrawable.getPaint().getFontMetricsInt(), false), !LocaleController.isRTL);
                if (drawTextWithCounter()) {
                    countText = Integer.toString(reactionCount.count);
                    counterDrawable.setCount(count, false);
                } else {
                    countText = "";
                    counterDrawable.setCount(0, false);
                }
            } else {
                if (textDrawable != null) {
                    textDrawable.setText("", false);
                }
                countText = Integer.toString(reactionCount.count);
                counterDrawable.setCount(count, false);
            }
            counterDrawable.setType(CounterView.CounterDrawable.TYPE_CHAT_REACTIONS);
            counterDrawable.gravity = Gravity.LEFT;
        }

        private final RectF bounds = new RectF(), rect2 = new RectF();
        private final Path tagPath = new Path();
        private void drawRoundRect(Canvas canvas, RectF rectF, float r, Paint paint) {
            if (isTag) {
                if (bounds.left != rectF.left || bounds.top != rectF.top || bounds.right != rectF.right || bounds.bottom != rectF.bottom) {
                    bounds.set(rectF);
                    fillTagPath(bounds, rect2, tagPath);
                }
                canvas.drawPath(tagPath, paint);
            } else {
                canvas.drawRoundRect(rectF, r, r, paint);
            }
        }

        protected boolean isOutOwner() {
            return false;
        }

        protected boolean drawCounter() {
            return count != 0 && (!isTag || hasName || count != 1) || counterDrawable.countChangeProgress != 1f;
        }

        protected boolean drawTextWithCounter() {
            return false;
        }

        public boolean drawOverlay(Canvas canvas, float x, float y, float progress, float alpha, boolean drawOverlayScrim) {
            if (particles == null || alpha <= 0f) return false;
            if (!LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_REACTIONS) || !LiteMode.isEnabled(LiteMode.FLAG_PARTICLES)) return false;

            final float drawnWidth = animationType == ANIMATION_TYPE_MOVE
                    ? width * progress + animateFromWidth * (1f - progress) : width;
            final int save = canvas.save();
            canvas.translate(x, y);
            final float bounceScale = bounce.getScale(0.1f);
            canvas.scale(bounceScale, bounceScale, drawnWidth / 2f, height / 2f);
            AndroidUtilities.rectTmp.set(0, 0, drawnWidth, height);
            float rad = height / 2f;

            particles.bounds.set(AndroidUtilities.rectTmp);
            particles.bounds.inset(-dp(4), -dp(4));
            particles.setBounds(particles.bounds);
            final boolean needsPostInvalidate = particles.process();
            particles.draw(canvas, ColorUtils.blendARGB(ColorUtils.setAlphaComponent(backgroundColor, 0xFF), ColorUtils.blendARGB(serviceTextColor, ColorUtils.setAlphaComponent(backgroundColor, 0xFF), .4f), getDrawServiceShaderBackground()), alpha);

            if (isSelected) {
                tagPath.rewind();
                tagPath.addRoundRect(AndroidUtilities.rectTmp, rad, rad, Path.Direction.CW);

                canvas.save();
                canvas.clipPath(tagPath);
                particles.draw(canvas, textColor, alpha);
                canvas.restore();
            }

            canvas.restoreToCount(save);
            return needsPostInvalidate;
        }

        public void draw(Canvas canvas, float x, float y, float progress, float alpha, boolean drawOverlayScrim, boolean scrimProgressDirection, float scrimProgress) {
            wasDrawn = true;
            updateImageBounds(x, y);
            ImageReceiver imageReceiver = animatedEmojiDrawable != null ? animatedEmojiDrawable.getImageReceiver() : this.imageReceiver;
            if (isSmall) {
                if (imageReceiver != null) {
                    imageReceiver.setAlpha(alpha);
                    imageReceiver.setRoundRadius(0);
                }
                drawImage(canvas, drawingImageRect, alpha);
                return;
            }

            if (choosen) {
                if (paid) {
                    backgroundColor = 0xFFE8AB02;
                    textColor = 0xFFFFFFFF;
                    serviceTextColor = 0xFFFFFFFF;
                    serviceBackgroundColor = 0xFFE8AB02;
                } else {
                    backgroundColor = Theme.getColor(isOutOwner() ? Theme.key_chat_outReactionButtonBackground : Theme.key_chat_inReactionButtonBackground, resourcesProvider);
                    textColor = Theme.getColor(isOutOwner() ? Theme.key_chat_outReactionButtonTextSelected : Theme.key_chat_inReactionButtonTextSelected, resourcesProvider);
                    if (parentView instanceof ChatActionCell) {
                        serviceTextColor = Theme.getColor(Theme.key_chat_reactionServiceButtonTextSelected, resourcesProvider);
                        serviceBackgroundColor = Theme.getColor(Theme.key_chat_reactionServiceButtonBackgroundSelected, resourcesProvider);
                    } else {
                        serviceTextColor = Theme.getColor(isOutOwner() ? Theme.key_chat_outReactionButtonBackground : Theme.key_chat_inReactionButtonBackground, resourcesProvider);
                        serviceBackgroundColor = Theme.getColor(isOutOwner() ? Theme.key_chat_outBubble : Theme.key_chat_inBubble, resourcesProvider);
                    }
                }
            } else {
                if (paid) {
                    textColor = 0xFFE8AB02;
                    backgroundColor = 0x40E8AB02;
                    serviceTextColor = 0xFFFFFFFF;
                    serviceBackgroundColor = Color.TRANSPARENT;
                } else {
                    textColor = Theme.getColor(isOutOwner() ? Theme.key_chat_outReactionButtonText : Theme.key_chat_inReactionButtonText, resourcesProvider);
                    backgroundColor = Theme.getColor(isOutOwner() ? Theme.key_chat_outReactionButtonBackground : Theme.key_chat_inReactionButtonBackground, resourcesProvider);
                    backgroundColor = ColorUtils.setAlphaComponent(backgroundColor, (int) (Color.alpha(backgroundColor) * 0.156f));
                    serviceTextColor = Theme.getColor(Theme.key_chat_serviceText, resourcesProvider);
                    serviceBackgroundColor = Color.TRANSPARENT;
                }
            }

            if (!paid && isCompact(parentView)) {
                if (choosen) {
                    backgroundColor = Theme.getColor(Theme.key_chat_messagePanelSend, resourcesProvider) | 0xFF000000;
                    textColor = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider);
                } else {
                    final int under = isOutOwner() ? Theme.getCompactOutBubbleColor(resourcesProvider) : Theme.getColor(Theme.key_chat_compact_background, resourcesProvider);
                    backgroundColor = ColorUtils.compositeColors(Theme.getColor(Theme.key_chat_compact_reactionBackground, resourcesProvider), under);
                    final boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
                    textColor = dark ? Theme.getColor(Theme.key_chat_compact_reactionText, resourcesProvider) : Theme.getColor(Theme.key_chat_compact_botButtonText, resourcesProvider) | 0xFF000000;
                }
                serviceTextColor = textColor;
                serviceBackgroundColor = backgroundColor;
            }
            if (drawBgOnlyIfChosen) {
                backgroundColor = 0;
                serviceBackgroundColor = 0;
            }

            updateColors(progress);
            textPaint.setColor(lastDrawnTextColor);
            if (textDrawable != null) {
                textDrawable.setTextColor(lastDrawnTextColor);
            }
            paint.setColor(lastDrawnBackgroundColor);
            final boolean cutTagCircle = isTag && drawTagDot() && Color.alpha(lastDrawnTagDotColor) == 0;

            if (alpha != 1f) {
                textPaint.setAlpha((int) (textPaint.getAlpha() * alpha));
                paint.setAlpha((int) (paint.getAlpha() * alpha));
            }
            if (imageReceiver != null) {
                imageReceiver.setAlpha(alpha);
            }

            if (scrimProgress > 0 && lastScrimProgressDirection != scrimProgressDirection) {
                if (scrimProgressDirection) {
                    scrimPreviewCounterDrawable.setAnimationProperties(.6f, 0, 650, 1.6f, CubicBezierInterpolator.EASE_OUT_BACK);
                    scrimPreviewCounterDrawable.setText(AndroidUtilities.formatWholeNumber(count, 0), false);
                    scrimPreviewCounterDrawable.setText(LocaleController.formatNumber(count, ','), true);
                } else {
                    scrimPreviewCounterDrawable.setAnimationProperties(.6f, 0, 320, 1.6f, CubicBezierInterpolator.EASE_OUT_QUINT);
                    scrimPreviewCounterDrawable.setText(AndroidUtilities.formatWholeNumber(count, 0), true);
                }
                lastScrimProgressDirection = scrimProgressDirection;
            }

            final float bounceScale = bounce.getScale(0.1f);
            boolean restore = false;
            int w = width;
            if (scrimProgress > 0 && !isTag && scrimPreviewCounterDrawable != null && avatarsDrawable == null) {
                w = (int) (dp(8) + dp(20) + dp(animatedEmojiDrawable != null ? 6 : 4) + scrimPreviewCounterDrawable.getCurrentWidth() + dp(8));
                scrimPreviewCounterDrawable.setTextColor(lastDrawnTextColor);
            } else if (progress != 1f && animationType == ANIMATION_TYPE_MOVE) {
                w = (int) (width * progress + animateFromWidth * (1f - progress));
            }
            AndroidUtilities.rectTmp.set(x, y, x + w, y + height);
            paintedBounceScale = bounceScale;
            paintedWidth = w;
            if (bounceScale != 1f) {
                restore = true;
                canvas.save();
                canvas.scale(bounceScale, bounceScale, x + w / 2f, y + height / 2f);
            }
            float rad = height / 2f;
            final ServiceFill serviceFill = getServiceFill();
            if (getDrawServiceShaderBackground() > 0 && serviceFill != null && !drawBgOnlyIfChosen) {
                drawRoundRect(canvas, AndroidUtilities.rectTmp, rad, serviceFill.getPaint(ServiceType.ACTION, alpha * getDrawServiceShaderBackground()));
            }
            if (drawOverlayScrim && getDrawServiceShaderBackground() < 1 && parentView instanceof ChatMessageCell) {
                MessageDrawable messageBackground = ((ChatMessageCell) parentView).getCurrentBackgroundDrawable(false);
                if (messageBackground != null && !isTag) {
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, rad, rad, messageBackground.getPaint());
                }
            }
            if (cutTagCircle) {
                AndroidUtilities.rectTmp.right += dp(4);
                canvas.saveLayerAlpha(AndroidUtilities.rectTmp, 0xFF, Canvas.ALL_SAVE_FLAG);
                AndroidUtilities.rectTmp.right -= dp(4);
            }
            final boolean particlesEnabled = particles != null && LiteMode.isEnabled(LiteMode.FLAG_ANIMATED_EMOJI_REACTIONS);
            drawRoundRect(canvas, AndroidUtilities.rectTmp, rad, paint);
            if (isTag && drawTagDot()) {
                Paint paint;
                if (cutTagCircle) {
                    paint = cutTagPaint;
                } else {
                    tagPaint.setColor(lastDrawnTagDotColor);
                    tagPaint.setAlpha((int) (tagPaint.getAlpha() * alpha));
                    paint = tagPaint;
                }
                canvas.drawCircle(AndroidUtilities.rectTmp.right - dp(8.4f), AndroidUtilities.rectTmp.centerY(), dp(2.66f), paint);
            }
            if (cutTagCircle) {
                canvas.restore();
            }

            if (imageReceiver != null) {
                if (!paid) {
                    imageReceiver.setRoundRadius(animatedEmojiDrawable != null ? dp(6) : 0);
                }
                drawImage(canvas, drawingImageRect, alpha);
            }

            float tx = 0;
            if (textDrawable != null && textDrawable.isNotEmpty() > 0) {
                canvas.save();
                canvas.translate(x + dp(hasName && !drawTagDot() ? 10 : (hasName ? 9 : 8)) + dp(20) + dp(2), y);
                textDrawable.setBounds(0, 0, width, height);
                textDrawable.draw(canvas);
                textDrawable.setAlpha((int) (0xFF * alpha));
                canvas.restore();
                tx = textDrawable.getCurrentWidth() + dp(4) * textDrawable.isNotEmpty();
            }
            if (scrimProgress > 0.0f && !isTag && scrimPreviewCounterDrawable != null && avatarsDrawable == null) {
                final float counterOffset = Math.max(0, (dp(12) - scrimPreviewCounterDrawable.getCurrentWidth()) / 2f);
                canvas.save();
                canvas.translate(x + dp(hasName && !drawTagDot() ? 10 : (hasName ? 9 : 8)) + dp(20) + dp(animatedEmojiDrawable != null ? 5 : 2) + counterOffset, y - dp(1));
                scrimPreviewCounterDrawable.setBounds(0, 0, width, height);
                scrimPreviewCounterDrawable.draw(canvas);
                scrimPreviewCounterDrawable.setAlpha((int) (0xFF * alpha));
                canvas.restore();
            } else if (counterDrawable != null && drawCounter()) {
                canvas.save();
                canvas.translate(x + dp(hasName && !drawTagDot() ? 10 : (hasName ? 9 : 8)) + dp(20) + dp(animatedEmojiDrawable != null ? 5 : 2) + tx + (paid ? -dp(1) : 0), y);
                counterDrawable.draw(canvas);
                canvas.restore();
            }

            if (!isTag) {
                if (avatarsDrawable != null) {
                    canvas.save();
                    canvas.translate(x + dp(10) + dp(20) + dp(2), y);
                    avatarsDrawable.setAlpha(alpha);
                    avatarsDrawable.setTransitionProgress(progress);
                    avatarsDrawable.onDraw(canvas);
                    canvas.restore();
                }
            }

            if (restore) {
                canvas.restore();
            }
        }

        protected void updateColors(float progress) {
            lastDrawnTextColor = ColorUtils.blendARGB(fromTextColor, ColorUtils.blendARGB(textColor, serviceTextColor, getDrawServiceShaderBackground()), progress);
            lastDrawnBackgroundColor = ColorUtils.blendARGB(fromBackgroundColor, ColorUtils.blendARGB(backgroundColor, serviceBackgroundColor, getDrawServiceShaderBackground()), progress);
            lastDrawnTagDotColor = ColorUtils.blendARGB(fromTagDotColor, AndroidUtilities.computePerceivedBrightness(lastDrawnBackgroundColor) > .8f ? 0 : 0x5affffff, progress);
        }

        protected boolean isPlaying() {
            return false;
        }

        protected ImageReceiver getImageReceiver() {
            return null;
        }

        protected void removeImageReceiver() {

        }

        protected boolean supportsImageReceiverCache() {
            return false;
        }

        protected float getDrawServiceShaderBackground() {
            return 0;
        }

        protected @Nullable ServiceFill getServiceFill() {
            return null;
        }

        protected boolean drawTagDot() {
            return true;
        }

        private void updateImageBounds(float x, float y) {
            final int shrink = !isSmall && isCompact(parentView) ? COMPACT_REACTION_EMOJI_SHRINK : 0;
            final int size = dp(isSmall ? 14 : (paid ? 22 : animatedEmojiDrawable != null ? 24 : 20) - shrink);
            final int inset = isSmall ? 0 : dp(paid ? 4 : animatedEmojiDrawable != null ? 6 : 8) + dp(shrink) / 2 - (isTag ? dp(2) : 0);
            final int left = (int) x + inset;
            final int top = (int) y + (isSmall ? 0 : (int) ((height - size) / 2f));
            drawingImageRect.set(left, top, left + size, top + size);
        }

        private void recordEffectBounds(float x, float y, float entryScale, float alpha) {
            if (alpha <= 0f) {
                effectBounds.setEmpty();
                return;
            }
            effectBounds.set(drawingImageRect);
            final float cy = y + height / 2f;
            if (!isSmall && paintedBounceScale != 1f) scaleEffectBounds(x + paintedWidth / 2f, cy, paintedBounceScale);
            if (entryScale != 1f) scaleEffectBounds(x + width / 2f, cy, entryScale);
        }

        private void recordPreviewHit(Canvas canvas, float x, float y, float scale) {
            if (previewHitBounds == null) previewHitBounds = new RectF();
            Rect clip = AndroidUtilities.rectTmp2;
            if (effectBounds.isEmpty() || !canvas.getClipBounds(clip)
                    || !clip.contains((int) effectBounds.centerX(), (int) effectBounds.centerY())) {
                effectBounds.setEmpty();
                previewHitBounds.setEmpty();
                return;
            }
            float cx = x + paintedWidth * .5f;
            float cy = y + height * .5f;
            float dx = paintedWidth * .5f * paintedBounceScale * scale;
            float dy = height * .5f * paintedBounceScale * scale;
            previewHitBounds.set(cx - dx, cy - dy, cx + dx, cy + dy);
            if (!previewHitBounds.intersect(clip.left, clip.top, clip.right, clip.bottom)) previewHitBounds.setEmpty();
        }

        private void scaleEffectBounds(float cx, float cy, float scale) {
            effectBounds.set(cx + (effectBounds.left - cx) * scale, cy + (effectBounds.top - cy) * scale,
                    cx + (effectBounds.right - cx) * scale, cy + (effectBounds.bottom - cy) * scale);
        }

        private void drawImage(Canvas canvas, Rect bounds, float alpha) {
            ImageReceiver imageReceiver = animatedEmojiDrawable != null && animatedEmojiDrawable.getImageReceiver() != null ? animatedEmojiDrawable.getImageReceiver() : this.imageReceiver;
            if (imageReceiver != null && bounds != null) {
                imageReceiver.setImageCoords(bounds);
            }
            if (animatedEmojiDrawable != null) {
                final boolean colorChanged = animatedEmojiColorFilter == null || animatedEmojiDrawableColor != lastDrawnTextColor;
                if (colorChanged) {
                    animatedEmojiColorFilter = new PorterDuffColorFilter(animatedEmojiDrawableColor = lastDrawnTextColor, PorterDuff.Mode.SRC_IN);
                }
                if (emojiPresentation != null && animatedEmojiDrawable == emojiPresentation.drawable) {
                    emojiPresentation.setColor(lastDrawnTextColor, animatedEmojiColorFilter);
                } else {
                    animatedEmojiDrawable.setColorFilter(animatedEmojiColorFilter);
                }
            }
            if (drawImage && (paid || realCount > 1 || !isPlaying() || !isSelected)) {
                ImageReceiver imageReceiver2 = getImageReceiver();
                boolean drawStaticImage = true;
                if (imageReceiver2 != null) {
                    if (imageReceiver2.getLottieAnimation() != null && imageReceiver2.getLottieAnimation().hasBitmap()) {
                        drawStaticImage = false;
                    }
                    if (alpha != 1f) {
                        imageReceiver2.setAlpha(alpha);
                        if (alpha <= 0) {
                            imageReceiver2.onDetachedFromWindow();
                            removeImageReceiver();
                        }
                    } else {
                        if (imageReceiver2.getLottieAnimation() != null && !imageReceiver2.getLottieAnimation().isRunning()) {
                            drawStaticImage = true;
                            float alpha1 = imageReceiver2.getAlpha() - 16f / 200;
                            if (alpha1 <= 0) {
                                imageReceiver2.onDetachedFromWindow();
                                removeImageReceiver();
                            } else {
                                imageReceiver2.setAlpha(alpha1);
                            }
                            parentView.invalidate();
                        }
                    }
                    final float x2 = imageReceiver.getImageX() - imageReceiver.getImageWidth() / 2;
                    final float y2 = imageReceiver.getImageY() - imageReceiver.getImageHeight() / 2;
                    final int ix2 = (int) Math.floor(x2), iy2 = (int) Math.floor(y2);
                    imageReceiver2.setImageCoords(ix2, iy2, imageReceiver.getImageWidth() * 2, imageReceiver.getImageHeight() * 2);
                    canvas.save();
                    canvas.translate(x2 - ix2, y2 - iy2);
                    imageReceiver2.draw(canvas);
                    canvas.restore();
                }
                if (drawStaticImage) {
                    imageReceiver.setAlpha(alpha);
                    if (alpha > 0f) {
                        if (animatedEmojiDrawable != null) {
                            animatedEmojiDrawable.markMissingDocumentPresented();
                        }
                        imageReceiver.markLoadingPlaceholderPresented();
                    }
                    if (alpha > 0f || !imageReceiver.hasReadyImage()) {
                        imageReceiver.draw(canvas);
                    }
                }
                lastImageDrawn = true;
            } else {
                imageReceiver.setAlpha(0);
                imageReceiver.draw(canvas);
                lastImageDrawn = false;
            }
        }

        public void setUsers(ArrayList<TLObject> users) {
            this.users = users;
            if (users != null) {
                Collections.sort(users, usersComparator);
                if (avatarsDrawable == null) {
                    avatarsDrawable = new AvatarsDrawable(parentView, false);
                    avatarsDrawable.transitionDuration = ChatListItemAnimator.DEFAULT_DURATION;
                    avatarsDrawable.transitionInterpolator = ChatListItemAnimator.DEFAULT_INTERPOLATOR;
                    avatarsDrawable.setSize(dp(20));
                    avatarsDrawable.width = dp(100);
                    avatarsDrawable.height = height;
                    avatarsDrawable.setAvatarsTextSize(dp(22));
                }
                if (attached) {
                    avatarsDrawable.onAttachedToWindow();
                }
                for (int i = 0; i < users.size(); i++) {
                    if (i == 3) {
                        break;
                    }
                    avatarsDrawable.setObject(i, currentAccount, users.get(i));
                }
                avatarsDrawable.commitTransition(false);
            }
        }

        public boolean attached;
        private void releaseEmojiAttachment() {
            if (attachedEmojiPresentation != null) {
                attachedEmojiPresentation.detach();
            } else if (attachedEmojiDrawable != null) {
                attachedEmojiDrawable.removeView(parentView);
            }
            attachedEmojiPresentation = null;
            attachedEmojiDrawable = null;
        }

        public void attach() {
            attached = true;
            if (imageReceiver != null) {
                imageReceiver.onAttachedToWindow();
            }
            if (avatarsDrawable != null) {
                avatarsDrawable.onAttachedToWindow();
            }
            final EmojiPresentation presentation = emojiPresentation != null && animatedEmojiDrawable == emojiPresentation.drawable
                    ? emojiPresentation : null;
            if (attachedEmojiDrawable != animatedEmojiDrawable || attachedEmojiPresentation != presentation) {
                releaseEmojiAttachment();
                attachedEmojiPresentation = presentation;
                attachedEmojiDrawable = animatedEmojiDrawable;
                if (presentation != null) presentation.attach();
                else if (attachedEmojiDrawable != null) attachedEmojiDrawable.addView(parentView);
            }
        }

        public void detach() {
            attached = false;
            if (imageReceiver != null) {
                imageReceiver.onDetachedFromWindow();
            }
            if (avatarsDrawable != null) {
                avatarsDrawable.onDetachedFromWindow();
            }
            releaseEmojiAttachment();
            detachPreview();
        }

        public void startAnimation() {
            ImageReceiver imageReceiver;
            if (animatedEmojiDrawable != null && animatedEmojiDrawable.getImageReceiver() != null) {
                imageReceiver = animatedEmojiDrawable.getImageReceiver();
            } else {
                imageReceiver = this.imageReceiver;
            }
            if (imageReceiver != null) {
                RLottieDrawable rLottieDrawable = imageReceiver.getLottieAnimation();
                if (rLottieDrawable != null) {
                    rLottieDrawable.restart(true);
                } else {
                    AnimatedFileDrawable animatedFileDrawable = imageReceiver.getAnimation();
                    if (animatedFileDrawable != null) {
                        animatedFileDrawable.start();
                    }
                }
            }
        }

        public void stopAnimation() {
            ImageReceiver imageReceiver;
            if (animatedEmojiDrawable != null && animatedEmojiDrawable.getImageReceiver() != null) {
                imageReceiver = animatedEmojiDrawable.getImageReceiver();
            } else {
                imageReceiver = this.imageReceiver;
            }
            if (imageReceiver != null) {
                RLottieDrawable rLottieDrawable = imageReceiver.getLottieAnimation();
                if (rLottieDrawable != null) {
                    rLottieDrawable.stop();
                } else {
                    AnimatedFileDrawable animatedFileDrawable = imageReceiver.getAnimation();
                    if (animatedFileDrawable != null) {
                        animatedFileDrawable.stop();
                    }
                }
            }
        }

        public ImageReceiver previewImageReceiver;
        public AnimatedEmojiDrawable previewAnimatedEmojiDrawable;

        public void attachPreview(View view) {
            if (previewImageReceiver != null || previewAnimatedEmojiDrawable != null) return;
            View parent = parentView != null && parentView.getParent() instanceof View ? (View) parentView.getParent() : parentView;
            if (reaction != null) {
                if (visibleReaction.isStar) {

                } else if (visibleReaction.emojicon != null) {
                    ImageReceiver receiver = new ImageReceiver(parent);
                    receiver.setCurrentAccount(currentAccount);
                    receiver.setLayerNum(7);
                    receiver.setRoundRadius(dp(14));
                    receiver.setAllowStartLottieAnimation(true);
                    receiver.setAllowStartAnimation(true);
                    receiver.setAutoRepeat(1);
                    receiver.setAllowDecodeSingleFrame(true);
                    if (ReactionsUtils.bindStandardReactionIcon(receiver, currentAccount, visibleReaction.emojicon, true)) {
                        previewImageReceiver = receiver;
                        receiver.onAttachedToWindow();
                    }
                } else if (visibleReaction.documentId != 0) {
                    previewAnimatedEmojiDrawable = new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_LARGE_140, currentAccount, visibleReaction.documentId);
                    previewAnimatedEmojiDrawable.addView(parent);
                }
            }
        }

        public void drawPreview(View view, Canvas canvas, RectF rect, float alpha) {
            if (alpha <= 0) return;
            if (previewImageReceiver != null) {
                previewImageReceiver.setImageCoords(rect);
                previewImageReceiver.setAlpha(alpha);
                previewImageReceiver.draw(canvas);
            } else if (previewAnimatedEmojiDrawable != null) {
                previewAnimatedEmojiDrawable.setBounds((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom);
                previewAnimatedEmojiDrawable.setAlpha((int) (0xFF * alpha));
                previewAnimatedEmojiDrawable.draw(canvas);
            }
            if (view != null) {
                view.invalidate();
            }
        }

        public void detachPreview() {
            if (previewImageReceiver == null && previewAnimatedEmojiDrawable == null) return;
            if (previewImageReceiver != null) {
                previewImageReceiver.onDetachedFromWindow();
                previewImageReceiver = null;
            } else if (previewAnimatedEmojiDrawable != null) {
                View parent = parentView != null && parentView.getParent() instanceof View ? (View) parentView.getParent() : parentView;
                previewAnimatedEmojiDrawable.removeView(parent);
                previewAnimatedEmojiDrawable = null;
            }
        }

        private final Drawable.Callback supercallback = new Drawable.Callback() {
            @Override
            public void invalidateDrawable(@NonNull Drawable who) {
                if (parentView != null) {
                    parentView.invalidate();
                    if (inGroup && parentView.getParent() != null && parentView.getParent().getParent() instanceof View) {
                        ((View) parentView.getParent().getParent()).invalidate();
                    }
                }
            }

            @Override
            public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
                if (parentView != null) {
                    parentView.scheduleDrawable(who, what, when);
                }
            }

            @Override
            public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
                if (parentView != null) {
                    parentView.unscheduleDrawable(who, what);
                }
            }
        };
    }

    float lastX;
    float lastY;
    ReactionButton lastSelectedButton;
    boolean pressed;
    Runnable longPressRunnable;
    private long pressGeneration;

    private void cancelPress() {
        pressGeneration++;
        Runnable pending = longPressRunnable;
        longPressRunnable = null;
        if (pending != null) AndroidUtilities.cancelRunOnUIThread(pending);
        ReactionButton selected = lastSelectedButton;
        lastSelectedButton = null;
        pressed = false;
        if (selected != null) selected.bounce.setPressed(false);
    }

    public boolean checkTouchEvent(MotionEvent event) {
        if (isEmpty || isSmall || messageObject == null || messageObject.messageOwner == null || messageObject.messageOwner.reactions == null) {
            cancelPress();
            return false;
        }
        float eventX = event.getX();
        float eventY = event.getY();
        if (parentView instanceof org.telegram.ui.Cells.IMessageCell) {
            eventY -= parentView.getPaddingTop();
            if (parentView instanceof ChatActionCell) {
                eventX -= ((ChatActionCell) parentView).sideMenuWidth / 2f;
            }
        }
        float x = eventX - this.x;
        float y = eventY - this.y;
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            cancelPress();
            for (int i = 0, n = reactionButtons.size(); i < n; i++) {
                ReactionButton button = reactionButtons.get(i);
                boolean hit = messageObject.isSettingsPreview()
                        ? button.previewHitBounds != null && button.previewHitBounds.contains(eventX, eventY)
                        : x > button.x && x < button.x + button.width && y > button.y && y < button.y + button.height;
                if (hit) {
                    lastX = event.getX();
                    lastY = eventY;
                    lastSelectedButton = reactionButtons.get(i);
                    lastSelectedButton.bounce.setPressed(true);

                    final String selectedKey = lastSelectedButton.key;
                    final long owner = pressGeneration;
                    AndroidUtilities.runOnUIThread(longPressRunnable = () -> {
                        if (owner != pressGeneration || !pressed || !attached || lastSelectedButton == null
                                || !TextUtils.equals(selectedKey, lastSelectedButton.key)) return;
                        ReactionButton selected = lastSelectedButton;
                        cancelPress();
                        didPressReaction(selected.reactionCount, true, 0, 0);
                    }, ViewConfiguration.getLongPressTimeout());
                    pressed = true;
                    break;
                }
            }
        } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
            if (pressed && (Math.abs(event.getX() - lastX) > touchSlop || Math.abs(eventY - lastY) > touchSlop)) {
                cancelPress();
            }
        } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
            ReactionButton selected = lastSelectedButton;
            boolean click = pressed && selected != null && event.getAction() == MotionEvent.ACTION_UP;
            cancelPress();
            if (click) didPressReaction(selected.reactionCount, false, event.getX(), eventY);
        }
        return pressed;
    }

    private boolean hasGradientService() {
        return resourcesProvider != null ? resourcesProvider.hasGradientService() : Theme.hasGradientService();
    }

    private Paint getThemedPaint(String paintKey) {
        Paint paint = resourcesProvider != null ? resourcesProvider.getPaint(paintKey) : null;
        return paint != null ? paint : Theme.getThemePaint(paintKey);
    }

    public float getCurrentWidth(float transitionProgress) {
        if (animateWidth) {
            return fromWidth * (1f - transitionProgress) + width * transitionProgress;
        }
        return width;
    }

    public float getCurrentTotalHeight(float transitionProgress) {
        if (animateHeight) {
            return animateFromTotalHeight * (1f - transitionProgress) + totalHeight * transitionProgress;
        }
        return totalHeight;
    }

    private static class ButtonsComparator implements Comparator<ReactionButton> {

        int currentAccount;
        long dialogId;

        @Override
        public int compare(ReactionButton o1, ReactionButton o2) {
            if (dialogId >= 0) {
                if (o1.paid != o2.paid) {
                    return o1.paid ? -1 : 1;
                } else if (o1.isSelected != o2.isSelected) {
                    return o1.isSelected ? -1 : 1;
                } else if (o1.isSelected) {
                    if (o1.choosenOrder != o2.choosenOrder) {
                        return o1.choosenOrder - o2.choosenOrder;
                    }
                }
                return o1.reactionCount.lastDrawnPosition - o2.reactionCount.lastDrawnPosition;
            } else {
                if (o1.paid != o2.paid) {
                    return o1.paid ? -1 : 1;
                } else if (o1.realCount != o2.realCount) {
                    return o2.realCount - o1.realCount;
                }
            }
            return o1.reactionCount.lastDrawnPosition - o2.reactionCount.lastDrawnPosition;
        }
    }

    public void onAttachToWindow() {
        attached = true;
        for (int i = 0; i < reactionButtons.size(); i++) {
            reactionButtons.get(i).attach();
        }
        for (int i = 0; i < outButtons.size(); i++) {
            outButtons.get(i).attach();
        }
    }

    public void onDetachFromWindow() {
        cancelPress();
        attached = false;
        for (int i = 0; i < reactionButtons.size(); i++) {
            reactionButtons.get(i).detach();
        }
        for (int i = 0; i < outButtons.size(); i++) {
            outButtons.get(i).detach();
        }
        if (!animatedReactions.isEmpty()) {
            for (ImageReceiver imageReceiver : animatedReactions.values()) {
                imageReceiver.onDetachedFromWindow();
            }
        }
        animatedReactions.clear();
    }

    public void animateReaction(VisibleReaction reaction) {
        if (reaction.documentId == 0 && animatedReactions.get(reaction) == null) {
            TLGen_AvailableReaction r = MediaDataController.getInstance(currentAccount).getReactionsMap().get(reaction.emojicon);
            if (r == null || !ReactionsUtils.hasReactionMedia(r.center_icon)) return;
            ImageReceiver imageReceiver = new ImageReceiver();
            imageReceiver.setCurrentAccount(currentAccount);
            imageReceiver.setParentView(parentView);
            imageReceiver.setUniqKeyPrefix(Integer.toString(animationUniq++));
            imageReceiver.setImage(ImageLocation.getForDocument(r.center_icon), "40_40_nolimit", null, "tgs", r, 1);
            imageReceiver.setAutoRepeat(0);
            imageReceiver.onAttachedToWindow();
            animatedReactions.put(reaction, imageReceiver);
        } else if (tags && reaction.documentId != 0) {
            for (int i = 0; i < reactionButtons.size(); ++i) {
                if (reaction.isSame(reactionButtons.get(i).reaction)) {
                    reactionButtons.get(i).startAnimation();
                    return;
                }
            }
        }
    }

    public static class VisibleReaction {

        public boolean isStar;
        public boolean isEffect;
        public long effectId;
        public boolean premium;
        public boolean sticker;

        public String emojicon;
        public long documentId;

        public long hash;

        public static VisibleReaction asStar() {
            VisibleReaction visibleReaction = new VisibleReaction();
            visibleReaction.isStar = true;
            return visibleReaction;
        }

        public static VisibleReaction fromTL(TLRPC.Reaction reaction) {
            VisibleReaction visibleReaction = new VisibleReaction();
            if (reaction instanceof TLRPC.TL_reactionPaid) {
                visibleReaction.isStar = true;
            } else if (reaction instanceof TLRPC.TL_reactionEmoji) {
                visibleReaction.emojicon = ((TLRPC.TL_reactionEmoji) reaction).emoticon;
                visibleReaction.hash = visibleReaction.emojicon.hashCode();
            } else if (reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                visibleReaction.documentId = ((TLRPC.TL_reactionCustomEmoji) reaction).document_id;
                visibleReaction.hash = visibleReaction.documentId;
            }

            return visibleReaction;
        }

        public static VisibleReaction fromTL(TLGen_AvailableEffect effect) {
            VisibleReaction visibleReaction = new VisibleReaction();
            visibleReaction.isEffect = true;
            visibleReaction.effectId = effect.id;
            visibleReaction.sticker = effect.effect_animation_id == 0;
            visibleReaction.documentId = effect.effect_sticker_id;
            visibleReaction.hash = effect.id;
            visibleReaction.premium = effect.premium_required;
            visibleReaction.emojicon = effect.emoticon;
            return visibleReaction;
        }

        public TLRPC.Reaction toTLReaction() {
            if (isStar) {
                return new TLRPC.TL_reactionPaid();
            }
            if (emojicon != null) {
                TLRPC.TL_reactionEmoji r = new TLRPC.TL_reactionEmoji();
                r.emoticon = emojicon;
                return r;
            }
            TLRPC.TL_reactionCustomEmoji r = new TLRPC.TL_reactionCustomEmoji();
            r.document_id = documentId;
            return r;
        }

        public static VisibleReaction fromEmojicon(TLGen_AvailableReaction reaction) {
            VisibleReaction visibleReaction = new VisibleReaction();
            visibleReaction.emojicon = reaction.reaction;
            visibleReaction.hash = visibleReaction.emojicon.hashCode();
            return visibleReaction;
        }

        public static VisibleReaction fromEmojicon(String reaction) {
            if (reaction == null) {
                reaction = "";
            }

            VisibleReaction visibleReaction = new VisibleReaction();
            if (reaction.startsWith("animated_")) {
                try {
                    visibleReaction.documentId = Long.parseLong(reaction.substring(9));
                    visibleReaction.hash = visibleReaction.documentId;
                } catch (Exception ignore) {
                    visibleReaction.emojicon = reaction;
                    visibleReaction.hash = visibleReaction.emojicon.hashCode();
                }
            } else {
                visibleReaction.emojicon = reaction;
                visibleReaction.hash = visibleReaction.emojicon.hashCode();
            }
            return visibleReaction;
        }

        public static VisibleReaction fromCustomEmoji(Long documentId) {
            VisibleReaction visibleReaction = new VisibleReaction();
            visibleReaction.documentId = documentId;
            visibleReaction.hash = visibleReaction.documentId;
            return visibleReaction;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            VisibleReaction that = (VisibleReaction) o;
            return documentId == that.documentId && Objects.equals(emojicon, that.emojicon);
        }

        @Override
        public int hashCode() {
            return Objects.hash(emojicon, documentId);
        }

        public boolean isSame(TLRPC.Reaction reaction) {
            if (reaction instanceof TLRPC.TL_reactionEmoji) {
                return TextUtils.equals(((TLRPC.TL_reactionEmoji) reaction).emoticon, emojicon);
            } else if (reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                return ((TLRPC.TL_reactionCustomEmoji) reaction).document_id == documentId;
            }
            return false;
        }

        public VisibleReaction flatten() {
            if (documentId != 0) {
                TLRPC.Document document = AnimatedEmojiDrawable.findDocument(UserConfig.selectedAccount, documentId);
                String emoji = MessageObject.findAnimatedEmojiEmoticon(document, null);
                if (emoji != null) {
                    return VisibleReaction.fromEmojicon(emoji);
                }
            }
            return this;
        }

        @NonNull
        @Override
        public String toString() {
            if (!TextUtils.isEmpty(emojicon))
                return emojicon;
            if (documentId != 0) {
                TLRPC.Document document = AnimatedEmojiDrawable.findDocument(UserConfig.selectedAccount, documentId);
                if (document != null) {
                    return MessageObject.findAnimatedEmojiEmoticon(document, null);
                }
            }
            return "VisibleReaction{" + documentId + ", " + emojicon + "}";
        }

        public CharSequence toCharSequence(Paint.FontMetricsInt fontMetrics, int cacheType) {
            if (!TextUtils.isEmpty(emojicon)) {
                return emojicon;
            }
            SpannableString string = new SpannableString("😀");
            AnimatedEmojiSpan emojiSpan = new AnimatedEmojiSpan(documentId, fontMetrics);
            emojiSpan.cacheType = cacheType;
            string.setSpan(emojiSpan, 0, string.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
            return string;
        }

        public CharSequence toCharSequence(Paint.FontMetricsInt fontMetrics) {
            if (!TextUtils.isEmpty(emojicon)) {
                return emojicon;
            }
            SpannableString string = new SpannableString("😀");
            AnimatedEmojiSpan emojiSpan = new AnimatedEmojiSpan(documentId, fontMetrics);
            string.setSpan(emojiSpan, 0, string.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
            return string;
        }

        public CharSequence toCharSequence(int textSizeDp) {
            TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
            textPaint.setTextSize(AndroidUtilities.dp(textSizeDp));
            if (!TextUtils.isEmpty(emojicon)) {
                CharSequence string = emojicon;
                string = Emoji.replaceEmoji(string, textPaint.getFontMetricsInt(), false);
                return string;
            }
            SpannableString string = new SpannableString("😀");
            AnimatedEmojiSpan emojiSpan = new AnimatedEmojiSpan(documentId, textPaint.getFontMetricsInt());
            string.setSpan(emojiSpan, 0, string.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
            return string;
        }
    }

    public static boolean reactionsEqual(TLRPC.Reaction a, TLRPC.Reaction b) {
        if (a instanceof TLRPC.TL_reactionEmoji) {
            if (!(b instanceof TLRPC.TL_reactionEmoji))
                return false;
            return TextUtils.equals(((TLRPC.TL_reactionEmoji) a).emoticon, ((TLRPC.TL_reactionEmoji) b).emoticon);
        } else if (a instanceof TLRPC.TL_reactionCustomEmoji) {
            if (!(b instanceof TLRPC.TL_reactionCustomEmoji))
                return false;
            return ((TLRPC.TL_reactionCustomEmoji) a).document_id == ((TLRPC.TL_reactionCustomEmoji) b).document_id;
        }
        return false;
    }

    public static void fillTagPath(RectF bounds, Path path) {
        fillTagPath(bounds, AndroidUtilities.rectTmp, path);
    }
    public static void fillTagPath(RectF bounds, RectF tempRect, Path path) {
        path.rewind();
        tempRect.set(bounds.left, bounds.top, bounds.left + dp(12), bounds.top + dp(12));
        path.arcTo(tempRect, -90, -90, false);
        tempRect.set(bounds.left, bounds.bottom - dp(12), bounds.left + dp(12), bounds.bottom);
        path.arcTo(tempRect, -180, -90, false);

        float arrowRound = bounds.height() > dp(26) ? 1.4f : 0f;
        float x = bounds.right - dpf2(9.09f);
        float x1 = x - dpf2(0.056f);
        float x1a = x + dpf2(1.22f);
        float x2 = x + dpf2(3.07f);
        float x2a = x + dpf2(2.406f);
        float x3 = x + dpf2(8.27f + arrowRound);
        float x3a = x + dpf2(8.923f + arrowRound);
        float ty2 = bounds.top + dpf2(1.753f);
        float by2 = bounds.bottom - dpf2(1.753f);
        float ty2a = bounds.top + dpf2(0.663f);
        float by2a = bounds.bottom - dpf2(0.663f);
        float ty3 = bounds.top + dpf2(10.263f + arrowRound);
        float by3 = bounds.bottom - dpf2(10.263f + arrowRound);
        float ty3a = bounds.top + dpf2(11.333f + arrowRound);
        float by3a = bounds.bottom - dpf2(11.333f + arrowRound);
        path.lineTo(x1, bounds.bottom);
        path.cubicTo(x1a, bounds.bottom, x2a, by2a, x2, by2);
        path.lineTo(x3, by3);
        path.cubicTo(x3a, by3a, x3a, ty3a, x3, ty3);
        path.lineTo(x2, ty2);
        path.cubicTo(x2a, ty2a, x1a, bounds.top, x1, bounds.top);
        path.close();
    }
}
