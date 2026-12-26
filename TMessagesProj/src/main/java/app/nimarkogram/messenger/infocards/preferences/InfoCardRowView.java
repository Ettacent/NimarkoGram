/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.preferences;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.view.accessibility.AccessibilityNodeInfo;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Switch;

import app.nimarkogram.messenger.icons.IconResources;
import app.nimarkogram.messenger.icons.SettingsIcon;
import app.nimarkogram.messenger.infocards.InfoCardRegistry;
import app.nimarkogram.messenger.utils.ui.MonetHelper;

public class InfoCardRowView extends FrameLayout implements Theme.Colorable {

    public interface Listener {
        void onToggle(int pillId, boolean active);
        void onBodyTap(int pillId);
    }

    private final Theme.ResourcesProvider rp;
    private final FrameLayout badge;
    private final ImageView badgeIcon;
    private final TextView title;
    private final Switch switchView;
    private final Rect switchHitArea = new Rect();

    private InfoCardRegistry.CardInfo boundInfo;
    private int lastIconRes;
    private Resources lastIconResources;
    private long lastIconGeneration;
    private boolean bodyClickable;
    private GradientDrawable badgeGradient;
    private int badgeTopColor, badgeBottomColor;
    private int pillId = -1;
    private boolean active;
    private Listener listener;

    public InfoCardRowView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.rp = resourcesProvider;
        setMinimumHeight(dp(56));
        setClipChildren(false);

        badge = new FrameLayout(context);
        addView(badge, LayoutHelper.createFrame(38, 38, Gravity.CENTER_VERTICAL));
        badgeIcon = new ImageView(context);
        badgeIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        badgeIcon.setColorFilter(MonetHelper.getSettingsIconForegroundColor(0xffffffff));
        badge.addView(badgeIcon, LayoutHelper.createFrame(20, 20, Gravity.CENTER));

        title = new TextView(context);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setPadding(0, dp(8), 0, dp(8));
        addView(title, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL));

        switchView = new Switch(context, rp) {
            @Override
            public void setProgress(float value) {
                super.setProgress(value);
                updateContentAlpha(value);
            }
        };
        switchView.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked,
                Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
        addView(switchView, LayoutHelper.createFrame(37, 20, Gravity.CENTER_VERTICAL));
        switchView.setOnClickListener(v -> {
            if (listener != null) listener.onToggle(pillId, !active);
        });

        setOnClickListener(v -> {
            if (listener != null) listener.onBodyTap(pillId);
        });
        updateRowDirection();
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void bind(InfoCardRegistry.CardInfo info, boolean active, boolean clickable) {
        updateRowDirection();
        final boolean rebindCheckedState = this.pillId != info.id || this.active != active;
        this.pillId = info.id;
        this.active = active;

        this.boundInfo = info;
        this.bodyClickable = clickable;
        setClickable(clickable);
        updateColors();
        CharSequence name = info.getName();
        if (!TextUtils.equals(title.getText(), name)) {
            title.setText(name);
            switchView.setContentDescription(name);
            setContentDescription(name);
        }
        if (rebindCheckedState) switchView.setChecked(active, false);
    }

    private void updateContentAlpha(float progress) {
        float alpha = 0.55f + 0.45f * Math.max(0f, Math.min(1f, progress));
        badge.setAlpha(alpha);
        title.setAlpha(alpha);
    }

    private void updateRowDirection() {
        final boolean rtl = LocaleController.isRTL;
        final int start = rtl ? Gravity.RIGHT : Gravity.LEFT;
        final int end = rtl ? Gravity.LEFT : Gravity.RIGHT;
        placeFromLogicalEdges(badge, rtl, start, 16, 0);
        placeFromLogicalEdges(title, rtl, start, 66, 68);
        placeFromLogicalEdges(switchView, rtl, end, 0, 22);
        title.setGravity(Gravity.CENTER_VERTICAL | start);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int hitLeft = switchView.getLeft() - dp(6);
        int hitTop = switchView.getTop() - dp(14);
        int hitRight = switchView.getRight() + dp(6);
        int hitBottom = switchView.getBottom() + dp(14);
        if (switchHitArea.left != hitLeft || switchHitArea.top != hitTop
                || switchHitArea.right != hitRight || switchHitArea.bottom != hitBottom) {
            switchHitArea.set(hitLeft, hitTop, hitRight, hitBottom);
            setTouchDelegate(new TouchDelegate(switchHitArea, switchView));
        }
    }

    private static void placeFromLogicalEdges(View child, boolean rtl, int horizontalGravity,
                                              int startMargin, int endMargin) {
        final LayoutParams params = (LayoutParams) child.getLayoutParams();
        final int gravity = Gravity.CENTER_VERTICAL | horizontalGravity;
        final int left = dp(rtl ? endMargin : startMargin);
        final int right = dp(rtl ? startMargin : endMargin);
        if (params.gravity == gravity && params.leftMargin == left && params.rightMargin == right) return;
        params.gravity = gravity;
        params.leftMargin = left;
        params.rightMargin = right;
        child.setLayoutParams(params);
    }

    void animateAcceptedToggle(boolean active) {
        this.active = active;
        switchView.setChecked(active, ContentPageMotion.enabled());
    }

    @Override
    public void updateColors() {
        InfoCardRegistry.CardInfo info = boundInfo;
        if (info == null) return;

        Resources resources = getContext().getResources();
        long generation = resources instanceof IconResources
                ? ((IconResources) resources).getReplacementGeneration() : -1L;
        if (info.iconRes != lastIconRes || resources != lastIconResources || generation != lastIconGeneration) {
            badgeIcon.setImageDrawable(resources.getDrawable(info.iconRes, getContext().getTheme()));
            SettingsIcon.fit(badgeIcon, info.iconRes, SettingsIcon.appliedPack(resources), 20);
            lastIconRes = info.iconRes;
            lastIconResources = resources;
            lastIconGeneration = generation;
        }

        int badgeTop = MonetHelper.getSettingsIconBackgroundColor(info.colorTop);
        int badgeBottom = MonetHelper.getSettingsIconBackgroundColor(info.colorBottom);
        if (badgeGradient == null) {
            badgeGradient = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM, new int[]{badgeTop, badgeBottom});
            badgeGradient.setCornerRadius(dp(11));
            badge.setBackground(badgeGradient);
        } else if (badgeTopColor != badgeTop || badgeBottomColor != badgeBottom) {
            badgeGradient.setColors(new int[]{badgeTop, badgeBottom});
        }
        badgeTopColor = badgeTop;
        badgeBottomColor = badgeBottom;
        badgeIcon.setColorFilter(MonetHelper.getSettingsIconForegroundColor(0xffffffff));
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, rp));
        if (bodyClickable) {
            if (getBackground() == null) setBackground(Theme.getSelectorDrawable(false, rp));
            else Theme.setSelectorDrawableColor(getBackground(), Theme.getColor(Theme.key_listSelector, rp), true);
        } else {
            setBackground(null);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateColors();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (isClickable()) info.setClassName("android.widget.Button");
    }

}
