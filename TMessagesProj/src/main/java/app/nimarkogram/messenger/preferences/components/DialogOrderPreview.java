/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.widget.LinearLayout;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public final class DialogOrderPreview extends LinearLayout implements Theme.Colorable {
    private final AnimatedFloat order = new AnimatedFloat(this, 0, 250, CubicBezierInterpolator.EASE_OUT_QUINT);
    private final DialogCell recent;
    private final DialogCell unread;

    public DialogOrderPreview(Context context, BaseFragment owner) {
        super(context);
        setOrientation(VERTICAL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        Theme.createDialogsResources(context);
        int now = (int) (System.currentTimeMillis() / 1000);
        row(owner, 5, "Luna", getString(R.string.NM_CP_Concert), now, 0, true);
        recent = row(owner, 4, "Alex", getString(R.string.NM_CP_Early), now - 60, 0, false);
        unread = row(owner, 3, "Sam", getString(R.string.NM_CP_Question), now - 300, 2, false);
        refresh(false);
    }

    private DialogCell row(BaseFragment owner, int id, String title, String body, int date, int count, boolean pinned) {
        DialogCell.CustomDialog dialog = new DialogCell.CustomDialog();
        dialog.settingsPreview = true;
        dialog.id = id;
        dialog.name = title;
        dialog.message = body;
        dialog.unread_count = count;
        dialog.pinned = pinned;
        dialog.date = date;
        dialog.sent = DialogCell.SENT_STATE_NOTHING;
        DialogCell cell = new DialogCell(null, getContext(), false, false, owner.getCurrentAccount(), owner.getResourceProvider());
        cell.setDialog(dialog);
        ThemeBind.backgroundColor(cell, Theme.key_windowBackgroundWhite, owner.getResourceProvider());
        addView(cell, LayoutHelper.createLinear(-1, -2));
        return cell;
    }

    public void refresh(boolean animated) {
        boolean motion = animated && isAttachedToWindow() && isShown() && MessageMenuTelegramPlus.shouldAnimate();
        order.set(AppConfig.sortByUnread, !motion);
        invalidate();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) { return false; }

    @Override protected void dispatchDraw(Canvas canvas) {
        float t = order.set(AppConfig.sortByUnread);
        recent.setAlpha(1f - .25f * (1f - Math.abs(2f * t - 1f)));
        recent.setTranslationY(t * unread.getHeight());
        unread.setTranslationY(-t * recent.getHeight());
        super.dispatchDraw(canvas);
    }

    @Override public void updateColors() {
        for (int i = 0; i < getChildCount(); i++) getChildAt(i).invalidate();
        invalidate();
    }
}
