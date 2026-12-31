/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Cells.Messages;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.tl.TL_wallet;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Wallet.GramWallet;
import org.telegram.ui.Wallet.WalletActionLayout;
import org.telegram.ui.Wallet.WalletActivity;

public class ChatWalletActionCell extends ChatCardActionCell {

    public WalletActionLayout walletActionLayout;
    private int walletSendState = -1;
    private float walletSlidingOffset;

    public ChatWalletActionCell(Context context, boolean canDrawInParent, @Nullable Theme.ResourcesProvider resourcesProvider) {
        super(context, canDrawInParent, resourcesProvider);
    }

    @NonNull
    @Override
    public ChatItemType getItemType() {
        return ChatItemType.ACTION_WALLET;
    }

    private boolean hasWalletActionLayout() {
        return card != null && card == walletActionLayout;
    }

    @Override
    public void setMessageObject(MessageObject messageObject, boolean force) {
        if (messageObject == null) return;
        final MessageObject current = getMessageObject();
        if (current != messageObject && walletSlidingOffset != 0) setWalletSlidingOffset(0);
        final boolean walletStateChanged = messageObject.messageOwner != null
                && messageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionGramTransfer
                && walletSendState != messageObject.messageOwner.send_state;
        if (current != null && current != messageObject && current.stableId == messageObject.stableId && hasWalletActionLayout()) {
            messageObject.messageOwner.premiumEffectWasPlayed |= current.messageOwner.premiumEffectWasPlayed;
        }
        super.setMessageObject(messageObject, force || walletStateChanged);
    }

    @NonNull
    @Override
    ActionCardLayout bindCardLayout(@NonNull MessageObject messageObject, boolean messageIdChanged) {
        if (walletActionLayout == null) {
            walletActionLayout = new WalletActionLayout(this, getResourcesProvider());
            walletActionLayout.setOnClickListener(this::openGramTransaction);
            walletActionLayout.setSpoilersSuppressed(areSpoilersSuppressed());
        }
        final MessagesController messagesController = MessagesController.getInstance(getCurrentAccount());
        final long peerDialogId = DialogObject.getPeerDialogId(messageObject.messageOwner.peer_id);
        final String peerUsername = UserObject.isService(peerDialogId)
            ? LocaleController.getString(R.string.WalletUnknownUser)
            : messageObject.messageOwner.peer_id == null ? null : DialogObject.getName(messagesController.getUserOrChat(peerDialogId));
        walletActionLayout.set(
            messageObject.isOutOwner(),
            (TLGen_MessageAction_messageActionGramTransfer) messageObject.messageOwner.action,
            peerUsername,
            messageObject.messageOwner.send_state,
            messageIdChanged,
            !messageObject.messageOwner.premiumEffectWasPlayed
        );
        walletSendState = messageObject.messageOwner.send_state;
        return walletActionLayout;
    }

    @Override
    protected void bindCard(@NonNull MessageObject messageObject, boolean ownKind, boolean messageIdChanged) {
        super.bindCard(messageObject, ownKind, messageIdChanged);
        if (walletActionLayout != null) {
            walletActionLayout.setSurfaceEnabled(ownKind);
        }
    }

    @Nullable
    @Override
    protected CharSequence getCardText(@NonNull MessageObject messageObject) {
        if (!hasWalletActionLayout()) {
            return null;
        }
        final TLGen_MessageAction_messageActionGramTransfer action = (TLGen_MessageAction_messageActionGramTransfer) messageObject.messageOwner.action;
        final CharSequence worth = GramWallet.getInstance(getCurrentAccount()).formatCurrency(action.amount);
        if (TextUtils.isEmpty(worth)) {
            return null;
        }
        return LocaleController.formatSpannable(R.string.WalletTransferWorth, AnimatedEmojiSpan.cloneSpans(messageObject.messageText), worth);
    }

    @Override
    protected int measureCard() {
        return -1;
    }

    @Override
    protected int getCardExtraHeight() {
        return hasWalletActionLayout() ? dp(8) + (int) walletActionLayout.getHeight() : 0;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final View diamond = walletActionLayout == null ? null : walletActionLayout.getDiamondSurface();
        if (diamond != null) {
            final int spec = MeasureSpec.makeMeasureSpec(dp(42), MeasureSpec.EXACTLY);
            diamond.measure(spec, spec);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        final View diamond = walletActionLayout == null ? null : walletActionLayout.getDiamondSurface();
        if (diamond != null) diamond.layout(0, 0, dp(42), dp(42));
    }

    @Override
    protected void drawCard(@NonNull Canvas canvas) {
        if (hasWalletActionLayout()) {
            placeCard();
            walletActionLayout.setSurfaceOrigin(cardX + sideMenuWidth / 2f, cardY + getPaddingTop());
        }
        super.drawCard(canvas);
    }

    @Override
    protected boolean onCardTouchEvent(@NonNull MotionEvent event, boolean afterReactions) {
        if (!super.onCardTouchEvent(event, afterReactions)) {
            return false;
        }
        if (walletActionLayout.isDiamondDragging()) {
            cancelCheckLongPress();
        }
        return true;
    }

    @Override
    public void setSpoilersSuppressed(boolean s) {
        super.setSpoilersSuppressed(s);
        if (walletActionLayout != null) {
            walletActionLayout.setSpoilersSuppressed(s);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getInstance(getCurrentAccount()).addWeakObserver(this, NotificationCenter.walletUpdate);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        NotificationCenter.getInstance(getCurrentAccount()).removeObserver(this, NotificationCenter.walletUpdate);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.walletUpdate) {
            if (hasWalletActionLayout()) {
                invalidateTextLayout();
                requestLayout();
                invalidate();
            }
        } else {
            super.didReceivedNotification(id, account, args);
        }
    }

    public boolean canSwipeGramTransferReply(float x, float y) {
        return hasWalletActionLayout() && !walletActionLayout.isDiamondTouch(
                x - cardX - sideMenuWidth / 2f,
                y - cardY - getPaddingTop());
    }

    public float getWalletSlidingOffset() {
        return walletSlidingOffset;
    }

    public void setWalletSlidingOffset(float offset) {
        setTranslationX(getTranslationX() - walletSlidingOffset + offset);
        walletSlidingOffset = offset;
    }

    public boolean playWalletReceiveAnimation(float visibleTop, float visibleBottom, Runnable onEnd) {
        final MessageObject messageObject = getMessageObject();
        if (!hasWalletActionLayout() || messageObject.isOutOwner()
                || messageObject.messageOwner.premiumEffectWasPlayed) return false;
        final float cardTop = getY() + getPaddingTop() + walletActionLayout.getTop(getTextBottom());
        if (cardTop < visibleTop || cardTop + dp(140) > visibleBottom) return false;
        if (!walletActionLayout.playReceiveAnimation(onEnd)) return false;
        messageObject.messageOwner.premiumEffectWasPlayed = true;
        MessagesStorage.getInstance(getCurrentAccount()).updateMessageCustomParams(
            messageObject.getDialogId(), messageObject.messageOwner);
        return true;
    }

    public void animateWalletActionHighlight() {
        if (hasWalletActionLayout()) {
            walletActionLayout.animateHighlight();
        }
    }

    private void openGramTransaction() {
        if (!hasWalletActionLayout()) return;
        final MessageObject msg = getMessageObject();
        if (msg == null || msg.messageOwner == null) return;
        final int walletAccount = msg.currentAccount;
        final GramWallet wallet = GramWallet.getInstance(walletAccount);
        final TLGen_MessageAction_messageActionGramTransfer action = (TLGen_MessageAction_messageActionGramTransfer) msg.messageOwner.action;
        final boolean failed = msg.isOutOwner() && msg.messageOwner.send_state == MessageObject.MESSAGE_SEND_STATE_SEND_ERROR;
        final boolean sending = msg.isOutOwner() && msg.messageOwner.send_state == MessageObject.MESSAGE_SEND_STATE_SENDING;
        playSoundEffect(SoundEffectConstants.CLICK);
        TL_wallet.walletTransaction t = wallet.findTransaction(msg);
        if (t == null) {
            if ((sending || TextUtils.isEmpty(action.transaction_id)) && !action.comment_encrypted_preparing) return;
            t = new TL_wallet.walletTransaction();
            t.id = action.transaction_id;
            t.failed = failed;
            t.pending = sending;
            t.incoming = !msg.isOutOwner();
            t.comment = action.comment;
            t.comment_encrypted = action.comment_encrypted;
            t.comment_encrypted_preparing = action.comment_encrypted_preparing;
            t.amount = action.amount;
            if (!TextUtils.isEmpty(action.onramp_provider_name) && UserObject.isService(msg.getDialogId())) {
                final TL_wallet.walletTransactionPeerOnramp onramp = new TL_wallet.walletTransactionPeerOnramp();
                onramp.provider_name = action.onramp_provider_name;
                onramp.address = action.peer_address;
                t.peer = onramp;
            } else {
                t.peer = new TL_wallet.walletTransactionPeerUser();
                t.peer.address = action.peer_address;
                t.peer.user_id = msg.getDialogId();
            }
            t.preview = true;
            t.date = msg.messageOwner.date;
        }
        BaseFragment owner = getDelegate() != null ? getDelegate().getBaseFragment() : null;
        if (owner == null) owner = LaunchActivity.getSafeLastFragment();
        final BaseFragment walletOwner = owner;
        final org.telegram.ui.ActionBar.INavigationLayout walletLayout = walletOwner == null ? null : walletOwner.getParentLayout();
        final long walletUserId = UserConfig.getInstance(walletAccount).getClientUserId();
        final int walletSelectedAccount = UserConfig.selectedAccount;
        final java.util.function.BooleanSupplier navigationCurrent = () -> walletOwner != null
                && !walletOwner.isFinished && walletOwner.getCurrentAccount() == walletAccount
                && walletLayout != null && walletOwner.getParentLayout() == walletLayout
                && walletLayout.getLastFragment() == walletOwner
                && UserConfig.selectedAccount == walletSelectedAccount
                && UserConfig.getInstance(walletAccount).getClientUserId() == walletUserId;
        final Runnable openWallet = () -> {
            if (!navigationCurrent.getAsBoolean()) return;
            walletOwner.presentFragment(new WalletActivity(walletAccount));
        };
        final TL_wallet.walletTransaction transaction = t;
        if (!msg.isOutOwner() && MessagesController.getInstance(walletAccount).pendingSuggestions.contains("WALLET_FIRST_INCOMING_TRANSFER")) {
            MessagesController.getInstance(walletAccount).removeSuggestion(0, "WALLET_FIRST_INCOMING_TRANSFER");
            WalletActivity.openWalletFirstGramsAlert(getContext(), walletAccount, getResourcesProvider()).setOnDismissListener(() -> {
                if (!navigationCurrent.getAsBoolean()) return;
                WalletActivity.openTransactionSheet(getContext(), walletAccount, transaction, null, null, null, openWallet, getResourcesProvider());
            });
        } else {
            WalletActivity.openTransactionSheet(getContext(), walletAccount, transaction, null, null, null, openWallet, getResourcesProvider());
        }
    }
}
