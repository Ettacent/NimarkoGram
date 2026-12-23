/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;

public class AvatarCornersPreviewCell extends PreviewSliderCell {

    private final BaseFragment fragment;
    private final Portrait portrait;
    private final Portrait forum;
    private float corners = AppConfig.avatarCorners;
    private boolean needDivider;

    public AvatarCornersPreviewCell(Context context, BaseFragment owner) {
        super(context, R.string.NM_AvatarCorners, R.string.NM_AvatarCornersSquare, R.string.NM_AvatarCornersCircle,
                AppConfig.AVATAR_CORNERS_MIN, AppConfig.AVATAR_CORNERS_MAX, AppConfig.avatarCorners);
        fragment = owner;
        LinearLayout row = new LinearLayout(context);
        row.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        row.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.setPadding(dp(12), dp(4), dp(12), dp(12));
        portrait = addPortrait(row, false, getString(R.string.FilterContacts));
        forum = addPortrait(row, true, getString(R.string.NM_PV_Forum));
        addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    private Portrait addPortrait(LinearLayout row, boolean group, String name) {
        LinearLayout item = new LinearLayout(getContext());
        item.setGravity(Gravity.CENTER_HORIZONTAL);
        item.setOrientation(VERTICAL);
        Portrait image = new Portrait(getContext(), group);
        item.addView(image, LayoutHelper.createLinear(56, 56));
        TextView label = new TextView(getContext());
        label.setGravity(Gravity.CENTER);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        label.setText(name);
        ThemeBind.textColor(label, Theme.key_windowBackgroundWhiteBlackText);
        item.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 6, 4, 0));
        row.addView(item, LocaleController.isRTL ? 0 : -1, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        return image;
    }

    private final class Portrait extends View {
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final AnimatedFloat shown;
        private final AvatarDrawable image = new AvatarDrawable() {
            @Override protected int getBackgroundRadius(int size) {
                return radius;
            }
        };
        private final boolean group;
        private int radius = -1;
        private boolean animate;

        Portrait(Context context, boolean group) {
            super(context);
            shown = group ? new AnimatedFloat(this, 0, 170, CubicBezierInterpolator.EASE_OUT_QUINT)
                    : new AnimatedFloat(this, 0, 300, CubicBezierInterpolator.EASE_OUT);
            this.group = group;
            image.setAvatarType(group ? AvatarDrawable.AVATAR_TYPE_FILTER_GROUPS : AvatarDrawable.AVATAR_TYPE_FILTER_CONTACTS);
            image.setCallback(this);
        }

        @Override protected void onDraw(Canvas canvas) {
            float t = shown.set(!group ? AppConfig.onlineIndicatorInGroups : AppConfig.forumAvatarsLikeChats, !animate);
            float side = !group ? getWidth() : getWidth() * (0.65f + 0.35f * t);
            radius = Math.min(getWidth() / 2, AppConfig.getAvatarCorners(side, true, corners));
            image.setBounds(0, 0, getWidth(), getHeight());
            image.draw(canvas);
            if (!group && t > 0) {
                ChatMessageCell.drawOnlineIndicator(canvas, dot, getWidth(), getHeight(), getWidth() / (float) dp(42),
                        t, 1f, fragment == null ? null : fragment.getResourceProvider());
            }
        }
    }

    public void refreshPreview(boolean animate) {
        portrait.animate = forum.animate = animate && isShown() && MessageMenuTelegramPlus.shouldAnimate();
        portrait.invalidate();
        forum.invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        refreshPreview(false);
    }

    @Override float storedValue() { return AppConfig.avatarCorners; }

    @Override void storeValue(float value) {
        AppConfig.setAvatarCorners(value);
        if (fragment != null && fragment.getParentLayout() != null) {
            fragment.getParentLayout().rebuildAllFragmentViews(false, false);
        }
    }

    @Override void applyPreview(float value) {
        corners = value;
        portrait.invalidate();
        forum.invalidate();
    }

    public void setNeedDivider(boolean value) {
        needDivider = value;
        invalidate();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (needDivider && !AppConfig.disableDividers) {
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(21), getHeight() - 1,
                    getWidth() - (LocaleController.isRTL ? dp(21) : 0), getHeight() - 1, Theme.dividerPaint);
        }
    }
}
