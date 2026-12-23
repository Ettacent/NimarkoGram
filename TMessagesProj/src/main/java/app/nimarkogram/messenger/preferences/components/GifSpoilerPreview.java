/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.MotionEvent;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class GifSpoilerPreview extends SettingsPreview {
    private final MessageSizeControls.MediaCell cell;

    private float revealX = Float.NaN, revealY;
    private boolean tracking;
    private final Runnable stateChanged;

    public GifSpoilerPreview(Context context, BaseFragment owner, Runnable stateChanged) {
        super(context, owner, owner.getParentLayout(),
                new MessageSizeControls.MediaCell(context, owner, MessageObject.TYPE_GIF));
        this.stateChanged = stateChanged;
        setPadding(dp(6), dp(6), dp(6), dp(6));
        cell = (MessageSizeControls.MediaCell) getCells()[0];
        cell.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setOnClickListener(v -> {
            MessageObject message = cell.getMessageObject();
            if (!message.hasMediaSpoilers() || message.isMediaSpoilersRevealed) return;
            if (MessageMenuTelegramPlus.shouldAnimate()) {
                if (Float.isNaN(revealX)) cell.startRevealMedia();
                else cell.startRevealMedia(revealX, revealY);
            } else {
                cell.finishSettingsReveal();
            }
            setContentDescription(getString(R.string.AccDescrGIFs));
            setClickable(false);
            if (isAttachedToWindow()) post(stateChanged);
        });
        refresh(false);
    }

    public void refresh(boolean animated) {
        if (!animated && cell.getMessageObject().isMediaSpoilersRevealed && AppConfig.gifSpoilers) return;
        if (animated) prepareTransition();
        else finishTransition();
        tracking = false;
        boolean covered = AppConfig.gifSpoilers;
        TLRPC.Message source = cell.getMessageObject().messageOwner;
        source.media.spoiler = covered;
        MessageObject local = PreviewMessageCell.sample(fragment.getCurrentAccount(), source);
        local.useCustomPhoto = true;
        local.forceUpdate = true;
        cell.setMessageObject(local, null, false, false, false);
        setContentDescription(getString(covered ? R.string.NM_PV_TapSpoiler : R.string.AccDescrGIFs));
        setClickable(covered);
        if (animated) startTransition();
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        tracking = false;
        removeCallbacks(stateChanged);
        super.onDetachedFromWindow();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (!isClickable()) return false;
        int action = event.getActionMasked();
        float x = event.getX() - cell.getX();
        float y = event.getY() - cell.getY() - cell.getPaddingTop();
        boolean inside = cell.getPhotoImage().isInsideImage(x, y);
        if (action == MotionEvent.ACTION_DOWN) return tracking = inside;
        if (!tracking) return false;
        if (!inside || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            tracking = false;
        } else if (action == MotionEvent.ACTION_UP) {
            tracking = false;
            revealX = x;
            revealY = y;
            try {
                performClick();
            } finally {
                revealX = Float.NaN;
            }
        }
        return true;
    }
}
