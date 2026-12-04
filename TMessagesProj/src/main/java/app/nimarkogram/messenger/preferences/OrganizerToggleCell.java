/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.preferences;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Build;
import android.text.Layout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.Switch;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import static org.telegram.messenger.AndroidUtilities.dp;

final class OrganizerToggleCell extends LinearLayout {
    private final TextView title, summary;
    private final Switch toggle;
    private boolean drawDivider;
    private int boundId = Integer.MIN_VALUE;

    OrganizerToggleCell(Context context, Theme.ResourcesProvider resources) {
        super(context);
        boolean rtl = LocaleController.isRTL;
        int start = rtl ? Gravity.RIGHT : Gravity.LEFT;
        setOrientation(VERTICAL);
        setPadding(dp(20), dp(10), dp(20), dp(10));
        setMinimumHeight(dp(50));
        setGravity(Gravity.CENTER_VERTICAL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        FrameLayout line = new FrameLayout(context);
        line.setMinimumHeight(dp(30));
        addView(line, new LayoutParams(-1, -2));

        title = label(context, 16, start, Theme.key_windowBackgroundWhiteBlackText, resources);
        FrameLayout.LayoutParams labelParams = new FrameLayout.LayoutParams(-1, -2, start | Gravity.CENTER_VERTICAL);
        if (rtl) labelParams.leftMargin = dp(50); else labelParams.rightMargin = dp(50);
        line.addView(title, labelParams);
        toggle = new Switch(context, resources);
        toggle.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked,
                Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
        toggle.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        toggle.setFocusable(false);
        line.addView(toggle, new FrameLayout.LayoutParams(dp(37), dp(24),
                (rtl ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL));
        summary = label(context, 14, start, Theme.key_windowBackgroundWhiteGrayText2, resources);
        LayoutParams detailParams = new LayoutParams(-1, -2);
        detailParams.topMargin = dp(2);
        addView(summary, detailParams);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) {
            widthMeasureSpec = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private static TextView label(Context context, int size, int gravity, int color, Theme.ResourcesProvider resources) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setGravity(gravity | Gravity.CENTER_VERTICAL);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            view.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
            view.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        }
        ThemeBind.textColor(view, color, resources);
        return view;
    }

    void bind(UItem item, boolean divider) {
        title.setText(item.text);
        summary.setText(item.subtext);
        summary.setVisibility(TextUtils.isEmpty(item.subtext) ? GONE : VISIBLE);
        toggle.setChecked(item.checked, boundId == item.id && isAttachedToWindow());
        boundId = item.id;
        drawDivider = divider && !item.hideDivider;
        setWillNotDraw(!drawDivider);
        invalidate();
    }

    void setChecked(boolean value) {
        toggle.setChecked(value, true);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (drawDivider && !app.nimarkogram.messenger.AppConfig.disableDividers) {
            canvas.drawRect(LocaleController.isRTL ? 0 : getPaddingLeft(), getHeight() - 1,
                    LocaleController.isRTL ? getWidth() - getPaddingRight() : getWidth(), getHeight(), Theme.dividerPaint);
        }
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.Switch");
        info.setCheckable(true);
        info.setChecked(toggle.isChecked());
        info.setText(summary.getVisibility() == VISIBLE
                ? TextUtils.concat(title.getText(), "\n", summary.getText()) : title.getText());
    }

    static final class Factory extends UItem.UItemFactory<OrganizerToggleCell> {
        static { setup(new Factory()); }

        static UItem of(int id, int title, int summary, boolean checked) {
            return of(id, LocaleController.getString(title),
                    summary == 0 ? null : LocaleController.getString(summary), checked);
        }

        static UItem of(int id, CharSequence title, CharSequence summary, boolean checked) {
            UItem item = UItem.ofFactory(Factory.class);
            item.id = id;
            item.text = title;
            item.subtext = summary;
            return item.setChecked(checked);
        }

        @Override public boolean equals(UItem oldItem, UItem newItem) {
            return oldItem.id == newItem.id;
        }

        @Override public boolean contentsEquals(UItem oldItem, UItem newItem) {
            return oldItem.checked == newItem.checked && oldItem.hideDivider == newItem.hideDivider
                    && TextUtils.equals(oldItem.text, newItem.text)
                    && TextUtils.equals(oldItem.subtext, newItem.subtext);
        }

        @Override public OrganizerToggleCell createView(Context context, RecyclerListView list,
                int account, int guid, Theme.ResourcesProvider resources) {
            return new OrganizerToggleCell(context, resources);
        }

        @Override public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter,
                UniversalRecyclerView list) {
            ((OrganizerToggleCell) view).bind(item, divider);
        }
    }
}
