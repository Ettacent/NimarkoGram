/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import org.telegram.tlgen.*;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Reactions.ReactionsEffectOverlay;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;
import org.telegram.ui.Components.ReactionsContainerLayout;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class ReactionsPreview extends SettingsPreview {
    private static final String HEART = "❤";
    private final ReactionsContainerLayout strip;
    private final PreviewMessageCell cell;
    private final Runnable timeout = () -> ReactionsEffectOverlay.removeCurrent(fragment, true);
    private boolean fromStrip;
    private final GlassSourceColor backdrop = new GlassSourceColor();
    private boolean modern;

    public ReactionsPreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout(), new PreviewMessageCell(
                context, owner.getCurrentAccount(), owner.getResourceProvider()) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) { return handleReactionTouch(event); }
        });
        cell = (PreviewMessageCell) getCells()[0];
        enableReactionTransitions();
        cell.setDelegate(new ChatMessageCell.ChatMessageCellDelegate() {
            @Override public void didPressReaction(ChatMessageCell row, TLRPC.ReactionCount reaction,
                                                   boolean longPress, float x, float y) {
                if (!longPress) choose(row, VisibleReaction.fromTL(reaction.reaction), false);
            }
        });
        cell.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setPadding(dp(6), dp(6), dp(6), dp(10));
        setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        strip = new ReactionsContainerLayout(ReactionsContainerLayout.TYPE_DEFAULT, owner, context,
                owner.getCurrentAccount(), owner.getResourceProvider());
        strip.setPadding(dp(4), dp(4), dp(4), dp(14));
        strip.setMirrorX(true);
        updatePickerBackground();
        addView(strip, 0, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 66, Gravity.LEFT));
        strip.setDelegate((source, reaction, longPress, addToRecent) -> choose(source, reaction, longPress));
        setContentDescription(getString(R.string.NM_CP_Concert) + ". " + getString(R.string.Reactions));
        bind();
        strip.setPreviewMessage(cell.getMessageObject());
        refresh(false);
    }

    private void bind() {
        TLRPC.TL_message message = PreviewMessageCell.text(1, PreviewMessageCell.evening(), false, getString(R.string.NM_CP_Concert));
        message.reactions = new TLGen_MessageReactions_messageReactions();
        TLRPC.TL_reactionCount count = new TLRPC.TL_reactionCount();
        count.reaction = VisibleReaction.fromEmojicon(HEART).toTLReaction();
        count.count = 2;
        message.reactions.results.add(count);
        MessageObject local = PreviewMessageCell.sample(fragment.getCurrentAccount(), message);
        cell.setMessageObject(local, null, false, false, false);
        cell.requestLayout();
    }

    private void updatePickerBackground() {
        modern = AppConfig.telegramPlusMessageMenu;
        var colors = fragment.getResourceProvider();
        backdrop.setColor(Theme.getColor(Theme.key_chat_wallpaper, colors));
        strip.setBackgroundFactory(new BlurredBackgroundDrawableViewFactory(backdrop),
                modern ? BlurredBackgroundProviderImpl.messageMenuReactionsBackground(colors)
                        : BlurredBackgroundProviderImpl.opaqueMessageMenuBackground(colors));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int room = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                : Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
        strip.getLayoutParams().width = strip.fitPreviewWidth(room);
        super.onMeasure(widthSpec, heightSpec);
    }

    private void choose(View source, VisibleReaction reaction, boolean longPress) {
        if (!isAttachedToWindow() || reaction == null || reaction.isStar
                || reaction.emojicon == null && reaction.documentId == 0) return;
        boolean chip = source == cell;
        if (fragment.isPaused() || !chip && (AppConfig.disableReactionsOverlay || !strip.isShown())) return;
        MessageObject local = cell.getMessageObject();
        if (local == null || !local.isSettingsPreview()) return;
        boolean motion = canTransition();
        if (motion) cell.interruptReactionChange();
        else cell.stopReactionChange();
        cancelOverlay(!motion);
        fromStrip = !chip;
        strip.reset();
        boolean added = local.selectReaction(reaction, longPress, false);
        strip.updatePreviewSelection(motion);
        cell.setMessageObject(local, null, false, false, false);
        cell.requestLayout();
        if (motion) {
            cell.animateReactionChange(fragment, chip ? null : strip, chip ? null : source, added ? reaction : null, longPress);
            if (added && !AppConfig.disableReactionAnim) postDelayed(timeout, 4000);
        }
    }

    private void endEffects(boolean instant) {
        cell.stopReactionChange();
        cancelOverlay(instant);
    }

    private void cancelOverlay(boolean instant) {
        strip.cancelSettingsPress();
        removeCallbacks(timeout);
        ReactionsEffectOverlay.removeCurrent(fragment, instant);
    }

    public void stopEffects() {
        endEffects(true);
    }

    public void refresh(boolean animated) {
        if (modern != AppConfig.telegramPlusMessageMenu) updatePickerBackground();
        int visibility = AppConfig.disableReactionsOverlay ? GONE : VISIBLE;
        if (!animated) {
            stopEffects();
            finishTransition();
            cell.refresh();
        } else if (AppConfig.disableReactionAnim) {
            endEffects(true);
        } else if (visibility != strip.getVisibility()) {
            if (fromStrip) endEffects(!canTransition());
            else strip.cancelSettingsPress();
        }
        if (strip.getVisibility() == visibility) return;
        if (animated) prepareTransition();
        strip.setVisibility(visibility);
        if (animated) startTransition();
    }

    @Override protected boolean allowLocalPreviewTouches() { return true; }

    @Override public void updateColors() {
        super.updateColors();
        if (strip != null) {
            backdrop.setColor(Theme.getColor(Theme.key_chat_wallpaper, fragment.getResourceProvider()));
            strip.updateColors();
        }
    }

    @Override protected void onDetachedFromWindow() {
        stopEffects();
        super.onDetachedFromWindow();
    }
}
