/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components;

import android.content.Context;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.SimpleActionBarMenuItem;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class NewsModeSelector {
    private static final int MENU_ID = 0x4e4d7a01;

    public interface Delegate {
        void select(boolean officialNews);
    }

    private final BaseFragment owner;
    private final boolean officialSelected;
    private final BooleanSupplier canSelect;
    private final Delegate delegate;
    private ActionBarMenuItem button;
    private ItemOptions popup;
    private Supplier<CharSequence> extraLabel;
    private Runnable extraAction;

    public NewsModeSelector(BaseFragment owner, boolean officialSelected,
                            BooleanSupplier canSelect, Delegate delegate) {
        this.owner = owner;
        this.officialSelected = officialSelected;
        this.canSelect = canSelect;
        this.delegate = delegate;
    }

    public void bind(ActionBarMenu menu) {
        if (button == null || button.getParent() != menu) {
            configure(menu.addItem(MENU_ID, R.drawable.news_menu_arrow, owner.getResourceProvider()));
        }
    }

    public void bind(SimpleActionBarMenu menu) {
        if (button == null || button.getParent() != menu) {
            configure(menu.addItem(MENU_ID, R.drawable.news_menu_arrow));
        }
    }

    public void addDisplayAction(Supplier<CharSequence> label, Runnable action) {
        extraLabel = label;
        extraAction = action;
    }

    private void configure(ActionBarMenuItem item) {
        close();
        button = item.setBrowseOnly(true);
        updateLabel();
        item.setOnClickListener(this::open);
    }

    private String label(boolean news) {
        return LocaleController.getString(news ? R.string.NM_NewsModeTelegram : R.string.NM_NewsModeMyFeed);
    }

    private void updateLabel() {
        if (button == null) return;
        final String description = label(false) + " / " + label(true);
        button.setContentDescription(description);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) button.setTooltipText(description);
    }

    public boolean setShown(boolean value) {
        if (button == null) return false;
        if (!value) close();
        if (button instanceof SimpleActionBarMenuItem item) {
            final boolean changed = item.isItemShown() != value;
            item.setShown(value, false);
            return changed;
        }
        return button.setBrowseVisible(value);
    }

    private void open(View anchor) {
        if (anchor != button || !anchor.isShown() || owner.getParentLayout() == null
                || !canSelect.getAsBoolean() || popup != null) return;
        final boolean[] display = {false};
        final ItemOptions options = ItemOptions.makeOptions(owner, anchor)
                .setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT)
                .setDimAlpha(0);
        addOption(options, label(false), true, !officialSelected, () -> selectSource(options, anchor, false));
        addOption(options, label(true), true, officialSelected, () -> selectSource(options, anchor, true));
        if (extraLabel != null && extraAction != null) {
            addOption(options, extraLabel.get(), false, false, () -> display[0] = true);
        }
        popup = options;
        options.setOnDismiss(() -> {
            if (popup != options) return;
            popup = null;
            if (button == anchor && anchor.isShown() && canSelect.getAsBoolean()) {
                if (display[0] && extraAction != null) extraAction.run();
            }
        }).show();
        if (popup == options && !options.isShown()) popup = null;
    }

    private void addOption(ItemOptions options, CharSequence label, boolean choice, boolean selected, Runnable click) {
        MenuRow row = new MenuRow(button.getContext(), owner.getResourceProvider(), choice);
        row.setText(label);
        row.setContentDescription(label);
        row.setChecked(selected);
        options.add(row);
        row.setOnClickListener(v -> {
            click.run();
            options.dismiss();
        });
    }

    private static final class MenuRow extends ActionBarMenuSubItem {
        MenuRow(Context context, Theme.ResourcesProvider resources, boolean choice) {
            super(context, choice, false, false, resources);
            TextView label = getTextView();
            label.setSingleLine(false);
            label.setMaxLines(Integer.MAX_VALUE);
            label.setEllipsize(null);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            label.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (checkView != null) checkView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            TextView label = getTextView();
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) label.getLayoutParams();
            int sides = getPaddingLeft() + getPaddingRight() + lp.leftMargin + lp.rightMargin;
            label.measure(getChildMeasureSpec(widthSpec, sides, lp.width), MeasureSpec.UNSPECIFIED);
            float density = getResources().getDisplayMetrics().density;
            setItemHeight(Math.max(48, (int) Math.ceil((label.getMeasuredHeight() + AndroidUtilities.dp(12)) / density)));
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (checkView != null) {
                info.setClassName("android.widget.RadioButton");
                info.setCheckable(true);
                info.setChecked(checkView.isChecked());
            }
        }
    }

    private void selectSource(ItemOptions options, View anchor, boolean news) {
        if (popup != options || button != anchor || !anchor.isShown() || officialSelected == news) return;
        popup = null;
        options.setHeaderMenuOverlayEnabled(false);
        if (button == anchor && anchor.isShown() && canSelect.getAsBoolean()) delegate.select(news);
    }

    public void close() {
        final ItemOptions options = popup;
        popup = null;
        if (options != null) options.dismiss();
    }
}
