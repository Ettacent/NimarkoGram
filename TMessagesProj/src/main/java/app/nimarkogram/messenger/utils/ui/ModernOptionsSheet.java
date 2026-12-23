/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadioButton;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

public final class ModernOptionsSheet {

    private static final int HORIZONTAL_INSET_DP = 10;
    private static final int CARD_RADIUS_DP = 14;

    private ModernOptionsSheet() {
    }

    public static BottomSheet createWrappingChoices(
            Context context, Theme.ResourcesProvider provider, CharSequence title, CharSequence[] items,
            int[] icons, int selected, int selectableCount, IntFunction<Drawable> swatch, IntConsumer onSelected) {
        return createWrappingChoices(context, provider, title, items, icons, selected, 0, selectableCount, swatch, onSelected);
    }

    public static BottomSheet createWrappingChoices(
            Context context, Theme.ResourcesProvider provider, CharSequence title, CharSequence[] items,
            int[] icons, int selected, int firstChoice, int selectableCount, IntFunction<Drawable> swatch, IntConsumer onSelected) {
        return createWrappingChoices(context, provider, title, items, icons, selected, firstChoice,
                selectableCount, swatch, onSelected, false);
    }

    public static BottomSheet createWrappingChoices(
            Context context, Theme.ResourcesProvider provider, CharSequence title, CharSequence[] items,
            int[] icons, int selected, int firstChoice, int selectableCount, IntFunction<Drawable> swatch, IntConsumer onSelected,
            boolean cancelRowTapOnDrag) {
        return createWrappingChoices(context, provider, title, items, icons,
                i -> i >= firstChoice && i - firstChoice < selectableCount,
                i -> i == selected, i -> firstChoice > 0 && selectableCount > 0 && i == firstChoice, swatch, onSelected, cancelRowTapOnDrag);
    }

    public static BottomSheet createWrappingChoices(
            Context context, Theme.ResourcesProvider provider, CharSequence title, CharSequence[] items,
            int[] icons, IntPredicate checkableRows, IntPredicate checkedRows,
            IntPredicate beginsGroup, IntFunction<Drawable> swatch, IntConsumer onSelected) {
        return createWrappingChoices(context, provider, title, items, icons, checkableRows, checkedRows,
                beginsGroup, swatch, onSelected, false);
    }

    private static BottomSheet createWrappingChoices(
            Context context, Theme.ResourcesProvider provider, CharSequence title, CharSequence[] items,
            int[] icons, IntPredicate checkableRows, IntPredicate checkedRows,
            IntPredicate beginsGroup, IntFunction<Drawable> swatch, IntConsumer onSelected, boolean cancelRowTapOnDrag) {
        if (context == null || items == null || items.length == 0) return null;
        LinearLayout rows = createRowsContainer(context);
        final boolean rtl = LocaleController.isRTL;
        final boolean frameworkRtl = (context.getApplicationInfo().flags & ApplicationInfo.FLAG_SUPPORTS_RTL) != 0;
        rows.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        BottomSheet[] owner = new BottomSheet[1];
        boolean[] consumed = {false};
        for (int i = 0; i < items.length; i++) {
            if (items[i] == null) continue;
            final int index = i;
            boolean checkable = checkableRows.test(i);
            WrappingChoiceCell row = new WrappingChoiceCell(context, provider, checkable, checkable && checkedRows.test(i));
            int icon = icons != null && i < icons.length ? icons[i] : 0;
            row.setTextAndIcon(items[i], icon);
            row.setFocusable(true);
            TextView label = row.getTextView();
            label.setSingleLine(false);
            label.setMaxLines(Integer.MAX_VALUE);
            label.setEllipsize(null);
            label.setTextSize(16);
            label.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
            label.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            final int start = AndroidUtilities.dp(icon == 0 ? 16 : 56);
            final int end = AndroidUtilities.dp(checkable ? 48 : 16);
            final int vertical = AndroidUtilities.dp(9);
            label.setPadding(rtl ? end : start, vertical, rtl ? start : end, vertical);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) label.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            label.setLayoutParams(lp);
            if (swatch != null) {
                final Drawable leading = swatch.apply(i);
                if (rtl && !frameworkRtl) {
                    label.setCompoundDrawables(null, null, leading, null);
                } else {
                    label.setCompoundDrawablesRelative(leading, null, null, null);
                }
                label.setCompoundDrawablePadding(AndroidUtilities.dp(10));
            }
            row.setOnClickListener(v -> {
                BottomSheet sheet = owner[0];
                if (sheet == null || !sheet.isShowing() || sheet.isDismissed() || consumed[0]) return;
                consumed[0] = true;
                sheet.dismiss();
                if (onSelected != null) onSelected.accept(index);
            });
            LinearLayout.LayoutParams rowParams = createCardParams(ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0 && beginsGroup.test(i)) {
                rowParams.topMargin += AndroidUtilities.dp(8);
            }
            rows.addView(row, rowParams);
        }
        owner[0] = buildSheet(context, provider, title, createResponsiveScroll(context, rows, cancelRowTapOnDrag));
        return owner[0];
    }

    private static ScrollView createResponsiveScroll(Context context, LinearLayout rows, boolean cancelRowTapOnDrag) {
        ScrollView scroll = new ScrollView(context) {
            private boolean shrinking;
            private View resizeFocus;
            private final Rect rowBounds = new Rect();
            private final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            private float downX, downY;

            @Override public boolean onInterceptTouchEvent(MotionEvent event) {
                boolean intercept = super.onInterceptTouchEvent(event);
                if (intercept || !cancelRowTapOnDrag) return intercept;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getX();
                        downY = event.getY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                    case MotionEvent.ACTION_UP:
                        float dx = Math.abs(event.getX() - downX);
                        return dx > touchSlop && dx > Math.abs(event.getY() - downY);
                }
                return false;
            }


            @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                shrinking = h < oldh;
                resizeFocus = null;
                View focused = findFocus();
                if (shrinking && !isInTouchMode() && focused != null && focused.getParent() == rows) {
                    focused.getDrawingRect(rowBounds);
                    offsetDescendantRectToMyCoords(focused, rowBounds);
                    if (rowBounds.bottom > getScrollY() && rowBounds.top < getScrollY() + oldh) {
                        resizeFocus = focused;
                    }
                }
                super.onSizeChanged(w, h, oldw, oldh);
                shrinking = false;
            }

            @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
                return shrinking ? 0 : super.computeScrollDeltaToGetChildRectOnScreen(rect);
            }

            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                View row = resizeFocus;
                resizeFocus = null;
                if (row == null || !row.isFocused() || isInTouchMode() || row.getHeight() > getHeight()) return;
                row.getDrawingRect(rowBounds);
                offsetDescendantRectToMyCoords(row, rowBounds);
                if (rowBounds.top < getScrollY()) {
                    scrollTo(getScrollX(), rowBounds.top);
                } else if (rowBounds.bottom > getScrollY() + getHeight()) {
                    scrollTo(getScrollX(), rowBounds.bottom - getHeight());
                }
            }

            @Override protected void onMeasure(int width, int height) {
                int available = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                        ? getResources().getDisplayMetrics().heightPixels : MeasureSpec.getSize(height);
                int preferred = Math.max(AndroidUtilities.dp(96),
                        getResources().getDisplayMetrics().heightPixels - AndroidUtilities.dp(176));
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(Math.min(available, preferred), MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.addView(rows, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        return scroll;
    }

    private static final class WrappingChoiceCell extends BottomSheet.BottomSheetCell implements Theme.Colorable {
        private final boolean checkable;
        private final CardBackground card;

        WrappingChoiceCell(Context context, Theme.ResourcesProvider provider, boolean checkable, boolean checked) {
            super(context, 0, provider);
            this.checkable = checkable;
            setChecked(checked);
            isSelected = checked;
            card = new CardBackground(this, this::isChecked, provider);
        }

        @Override public void updateColors() {
            card.updateColors();
        }

        @Override public void addColorKeys(HashSet<Integer> colors) {
            card.addColorKeys(colors);
        }

        @Override protected void onMeasure(int width, int height) {
            super.onMeasure(width, height);
            int size = getMeasuredWidth();
            TextView label = getTextView();
            label.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(size, Math.max(AndroidUtilities.dp(48), label.getMeasuredHeight()));
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(checkable ? android.widget.RadioButton.class.getName() : android.widget.Button.class.getName());
            info.setCheckable(checkable);
            info.setChecked(isChecked());
            info.setText(getTextView().getText());
        }
    }

    public static BottomSheet showChoices(
            Context context,
            Theme.ResourcesProvider resourcesProvider,
            CharSequence title,
            CharSequence[] items,
            int[] icons,
            int selected,
            boolean showSelection,
            IntConsumer listener
    ) {
        final int selectableCount = showSelection && items != null ? items.length : 0;
        BottomSheet sheet = createWrappingChoices(context, resourcesProvider, title, items,
                icons, selected, selectableCount, null, listener);
        if (sheet != null) {
            sheet.show();
        }
        return sheet;
    }

    public static BottomSheet showChoicesWithDescriptions(
            Context context,
            Theme.ResourcesProvider resourcesProvider,
            CharSequence title,
            List<String> labels,
            List<String> descriptions,
            int selected,
            IntConsumer listener
    ) {
        if (context == null || labels == null || descriptions == null) {
            return null;
        }
        int count = Math.min(labels.size(), descriptions.size());
        if (count == 0) {
            return null;
        }

        CardRows rows = new CardRows(context);
        final BottomSheet[] sheet = new BottomSheet[1];
        for (int i = 0; i < count; i++) {
            final int index = i;
            RadioColorCell cell = new RadioColorCell(context, resourcesProvider);
            cell.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
            for (int child = 0; child < cell.getChildCount(); child++) {
                if (cell.getChildAt(child) instanceof RadioButton) {
                    ThemeBind.radioColors((RadioButton) cell.getChildAt(child), Theme.key_radioBackground,
                            Theme.key_dialogRadioBackgroundChecked, resourcesProvider);
                    break;
                }
            }
            cell.setTextAndText2AndValue(labels.get(i), descriptions.get(i), selected == i);
            rows.applyCardBackground(cell, cell::isChecked, resourcesProvider);
            cell.setOnClickListener(v -> {
                if (sheet[0] != null) {
                    sheet[0].dismiss();
                }
                if (listener != null) {
                    listener.accept(index);
                }
            });
            rows.addView(cell, createCardParams(64));
        }

        sheet[0] = createSheet(context, resourcesProvider, title, rows, count, 68);
        sheet[0].show();
        return sheet[0];
    }

    public static BottomSheet showSwitches(
            Context context,
            Theme.ResourcesProvider resourcesProvider,
            CharSequence title,
            List<String> labels,
            List<Integer> icons,
            List<Boolean> initialChecks,
            List<Boolean> checkInvisible,
            List<Boolean> dividers,
            List<Runnable> listeners,
            Runnable dismissRunnable
    ) {
        if (context == null || labels == null || initialChecks == null || listeners == null) {
            return null;
        }
        int count = Math.min(labels.size(), Math.min(initialChecks.size(), listeners.size()));
        if (count == 0) {
            return null;
        }

        CardRows rows = new CardRows(context);
        final BottomSheet[] owner = new BottomSheet[1];
        for (int i = 0; i < count; i++) {
            final int index = i;
            TextCell cell = new WrappingSwitchCell(context, resourcesProvider);
            int icon = icons != null && i < icons.size() && icons.get(i) != null ? icons.get(i) : 0;
            boolean divider = dividers != null && i < dividers.size() && Boolean.TRUE.equals(dividers.get(i));
            cell.setTextAndCheckAndIcon(labels.get(i), Boolean.TRUE.equals(initialChecks.get(i)), icon, divider);
            if (checkInvisible != null && i < checkInvisible.size() && Boolean.TRUE.equals(checkInvisible.get(i)) && cell.getCheckBox() != null) {
                cell.getCheckBox().setVisibility(View.INVISIBLE);
            }
            CardBackground card = rows.applyCardBackground(cell, cell::isChecked, resourcesProvider);
            cell.setOnClickListener(v -> {
                BottomSheet sheet = owner[0];
                if (sheet == null || !sheet.isShowing() || sheet.isDismissed()) return;
                cell.setChecked(!cell.isChecked());
                card.updateColors();
                Runnable action = listeners.get(index);
                if (action != null) {
                    action.run();
                }
            });
            rows.addView(cell, createCardParams(ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        BottomSheet sheet = owner[0] = buildSheet(context, resourcesProvider, title, createResponsiveScroll(context, rows, false));
        if (dismissRunnable != null) {
            sheet.setOnDismissListener(dialog -> dismissRunnable.run());
        }
        sheet.show();
        return sheet;
    }

    private static final class WrappingSwitchCell extends TextCell {
        WrappingSwitchCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context, 23, false, true, resourcesProvider);
            getTextView().setMaxLines(Integer.MAX_VALUE);
            setFocusable(true);
        }

        @Override protected void onMeasure(int width, int height) {
            getTextView().setTextSizePx(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,
                    16, getResources().getDisplayMetrics())));
            super.onMeasure(width, height);
            final int start = AndroidUtilities.dp(imageView.getVisibility() == VISIBLE ? offsetFromImage : leftPadding);
            final int end = AndroidUtilities.dp(22 + 8) + getCheckBox().getMeasuredWidth();
            final int available = Math.max(0, getMeasuredWidth() - start - end);
            getTextView().measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(getMeasuredWidth(),
                    Math.max(getMeasuredHeight(), getTextView().getMeasuredHeight() + AndroidUtilities.dp(16)));
        }
    }

    private static LinearLayout createRowsContainer(Context context) {
        LinearLayout rows = new LinearLayout(context);
        configureRows(rows);
        return rows;
    }

    private static void configureRows(LinearLayout rows) {
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, AndroidUtilities.dp(2), 0, AndroidUtilities.dp(10));
    }

    private static LinearLayout.LayoutParams createCardParams(int heightDp) {
        return LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                heightDp,
                Gravity.FILL_HORIZONTAL,
                HORIZONTAL_INSET_DP,
                2,
                HORIZONTAL_INSET_DP,
                2);
    }

    private static final class CardRows extends LinearLayout implements Theme.Colorable {
        private final ArrayList<CardBackground> cards = new ArrayList<>();

        CardRows(Context context) {
            super(context);
            configureRows(this);
        }

        CardBackground applyCardBackground(View view, BooleanSupplier checked, Theme.ResourcesProvider provider) {
            CardBackground card = new CardBackground(view, checked, provider);
            cards.add(card);
            return card;
        }

        @Override public void updateColors() {
            for (CardBackground card : cards) card.updateColors();
        }

        @Override public void addColorKeys(HashSet<Integer> colors) {
            for (CardBackground card : cards) card.addColorKeys(colors);
        }
    }

    private static final class CardBackground implements Theme.Colorable {
        private final BooleanSupplier checked;
        private final Theme.ResourcesProvider provider;
        private final ShapeDrawable fill;
        private final RippleDrawable ripple;
        private int rippleColor;

        CardBackground(View view, BooleanSupplier checked, Theme.ResourcesProvider provider) {
            this.checked = checked;
            this.provider = provider;
            int background = cardBackgroundColor(checked.getAsBoolean(), provider);
            fill = Theme.createRoundRectDrawable(AndroidUtilities.dp(CARD_RADIUS_DP), background);
            ripple = (RippleDrawable) Theme.AdaptiveRipple.filledRect(fill, background, CARD_RADIUS_DP);
            rippleColor = Theme.AdaptiveRipple.calcRippleColor(background);
            view.setBackground(ripple);
        }

        @Override public void updateColors() {
            int background = cardBackgroundColor(checked.getAsBoolean(), provider);
            if (fill.getPaint().getColor() != background) {
                fill.getPaint().setColor(background);
                fill.invalidateSelf();
            }
            int color = Theme.AdaptiveRipple.calcRippleColor(background);
            if (rippleColor != color) {
                rippleColor = color;
                ripple.setColor(ColorStateList.valueOf(color));
            }
        }

        @Override public void addColorKeys(HashSet<Integer> colors) {
            colors.add(Theme.key_dialogBackgroundGray);
            if (checked.getAsBoolean()) colors.add(Theme.key_dialogRadioBackgroundChecked);
        }
    }

    private static int cardBackgroundColor(boolean selected, Theme.ResourcesProvider resourcesProvider) {
        int background = Theme.getColor(Theme.key_dialogBackgroundGray, resourcesProvider);
        if (selected) {
            background = ColorUtils.blendARGB(
                    background,
                    Theme.getColor(Theme.key_dialogRadioBackgroundChecked, resourcesProvider),
                    0.12f);
        }
        return background;
    }

    private static BottomSheet createSheet(
            Context context,
            Theme.ResourcesProvider resourcesProvider,
            CharSequence title,
            LinearLayout rows,
            int rowCount,
            int rowHeightDp
    ) {
        int displayHeight = Math.max(AndroidUtilities.dp(320), AndroidUtilities.displaySize.y);
        int maxHeight = Math.max(AndroidUtilities.dp(144), displayHeight - AndroidUtilities.dp(176));
        int contentHeight = Math.min(AndroidUtilities.dp(rowCount * rowHeightDp + 12), maxHeight);

        ScrollView scrollView = new ScrollView(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int available = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                        ? contentHeight : Math.min(contentHeight, MeasureSpec.getSize(heightMeasureSpec));
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY));
            }
        };
        scrollView.setFillViewport(false);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setOverScrollMode(rowCount * rowHeightDp > contentHeight ? View.OVER_SCROLL_IF_CONTENT_SCROLLS : View.OVER_SCROLL_NEVER);
        scrollView.addView(rows, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        return buildSheet(context, resourcesProvider, title, scrollView);
    }

    private static BottomSheet buildSheet(Context context, Theme.ResourcesProvider resourcesProvider, CharSequence title, ScrollView scrollView) {
        BottomSheet.Builder builder = new BottomSheet.Builder(context, false, resourcesProvider)
                .setApplyTopPadding(false)
                .setApplyBottomPadding(false)
                .setCustomView(scrollView);
        if (!TextUtils.isEmpty(title)) {
            builder.setTitle(title, true).setTitleMultipleLines(true);
        }
        return builder.create();
    }
}
