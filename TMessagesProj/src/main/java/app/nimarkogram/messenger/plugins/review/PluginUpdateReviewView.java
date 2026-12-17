/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.review;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.RadialProgressView;

import java.text.NumberFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import app.nimarkogram.messenger.plugins.review.PluginReviewSections.Group;
import app.nimarkogram.messenger.plugins.review.PluginReviewSections.Row;
import app.nimarkogram.messenger.plugins.review.PluginUpdateReview.Category;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.LayoutHelper.createLinear;

public final class PluginUpdateReviewView extends BottomSheet {
    private static final int BACKGROUND = Theme.key_dialogBackground;
    private static final int TEXT = Theme.key_dialogTextBlack;
    private static final int ACCENT = Theme.key_dialogTextBlue2;
    private static final ThemeBind.Spec PRIMARY = ThemeBind.of(TEXT);
    private static final ThemeBind.Spec SECONDARY = ThemeBind.blend(BACKGROUND, TEXT, .76f);
    private final boolean rtl = LocaleController.isRTL;
    private final ReportScrollView scroll;
    private final LinearLayout panel;
    private boolean hasSections;
    private int startHeight;
    private float heightProgress = 1f;
    private boolean opened;
    private ValueAnimator resize;
    private final LinearLayout body;
    private final LinearLayout loading;
    private final Runnable revealLoading;
    private final NumberFormat numbers;

    public PluginUpdateReviewView(Context context, Theme.ResourcesProvider resources) {
        super(context, true, resources);
        fixNavigationBarKey(BACKGROUND);
        setCanDismissWithSwipe(false);
        setShowWithoutAnimation(!ContentPageMotion.enabled());
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        numbers = NumberFormat.getIntegerInstance(locale == null ? Locale.getDefault() : locale);

        panel = new LinearLayout(context) {
            @Override
            protected void onMeasure(int width, int height) {
                if (MeasureSpec.getMode(height) == MeasureSpec.AT_MOST) {
                    int available = MeasureSpec.getSize(height);
                    int gap = Math.max(Math.min(dp(16), available / 15), (available - dp(280)) / 4);
                    int limit = available - Math.min(dp(96), gap);
                    int target = limit;
                    if (!hasSections) {
                        super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
                        if (heightProgress == 1f) return;
                        target = getMeasuredHeight();
                    }
                    int initial = Math.min(startHeight, limit);
                    int actual = initial + Math.round((target - initial) * heightProgress);
                    height = MeasureSpec.makeMeasureSpec(actual, MeasureSpec.EXACTLY);
                }
                super.onMeasure(width, height);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        scroll = new ReportScrollView(context);
        scroll.setNestedScrollingEnabled(false);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(14));
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        panel.addView(scroll, createLinear(-1, 0, 1f));
        LinearLayout content = column();
        content.setPadding(dp(16), dp(10), dp(16), dp(12));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        String title = getString(R.string.NM_PluginReviewTitle);
        ViewCompat.setAccessibilityPaneTitle(panel, title);
        heading(content, title, 20, 0);
        body = column();
        content.addView(body, createLinear(-1, -2));

        loading = column();
        loading.setGravity(Gravity.CENTER_HORIZONTAL);
        loading.setVisibility(View.INVISIBLE);
        RadialProgressView indicator = new RadialProgressView(context, resourcesProvider);
        indicator.setSize(dp(26));
        indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        loading.addView(indicator, createLinear(36, 36));
        label(loading, getString(R.string.NM_PluginReviewLoading), 15, 8, SECONDARY).setGravity(Gravity.CENTER);
        body.addView(loading, createLinear(-1, -2, 0, 0, 10, 0, 0));
        revealLoading = () -> {
            if (loading.isAttachedToWindow()) loading.setVisibility(View.VISIBLE);
        };
        scroll.postDelayed(revealLoading, 200);

        TextView close = new TextView(context) {
            @Override
            public CharSequence getAccessibilityClassName() {
                return Button.class.getName();
            }
        };
        close.setText(getString(R.string.Close));
        close.setTypeface(AndroidUtilities.bold());
        close.setGravity(Gravity.CENTER);
        close.setTextSize(16);
        close.setMinHeight(dp(48));
        close.setPadding(dp(12), dp(8), dp(12), dp(8));
        close.setFocusable(true);
        close.setOnClickListener(v -> dismiss());
        ThemeBind.textColor(close, TEXT, resourcesProvider);
        bindButton(close, resourcesProvider);
        panel.addView(close, createLinear(-1, -2, 0, 16, 8, 16, 8));
        setNativeCustomView(panel);
    }

    public static void bindButton(View view, Theme.ResourcesProvider resources) {
        int base = Theme.getColor(BACKGROUND, resources);
        int color = ColorUtils.blendARGB(base, Theme.getColor(ACCENT, resources), .15f);
        int ripple = Theme.getColor(Theme.key_dialogButtonSelector, resources);
        ThemeBind.selectorBackground(view, Theme.createSimpleSelectorRoundRectDrawable(dp(12), color, ripple),
                ThemeBind.blend(BACKGROUND, ACCENT, .15f), ThemeBind.of(Theme.key_dialogButtonSelector), resources);
    }

    @Override
    public void onOpenAnimationEnd() {
        super.onOpenAnimationEnd();
        if (isDismissed()) return;
        getContainerView().setVisibility(View.VISIBLE);
        opened = true;
        updateHeight();
    }

    @Override
    public void onDismissAnimationStart() {
        super.onDismissAnimationStart();
        stopMotion();
        if (!ContentPageMotion.enabled()) skipDismissAnimation();
    }

    private void stopMotion() {
        scroll.removeCallbacks(revealLoading);
        if (resize != null) resize.cancel();
        body.animate().cancel();
        scroll.follow(null);
    }

    private void updateHeight() {
        if (!opened || heightProgress == 1f) return;
        resize = ValueAnimator.ofFloat(0f, 1f);
        resize.setDuration(240);
        resize.setInterpolator(CubicBezierInterpolator.EASE_BOTH);
        resize.addUpdateListener(value -> {
            heightProgress = (float) value.getAnimatedValue();
            panel.requestLayout();
        });
        resize.start();
    }

    public void setReport(PluginUpdateReview.Report report) {
        scroll.removeCallbacks(revealLoading);
        if (resize != null) resize.cancel();
        boolean visible = panel.isLaidOut() && panel.isShown() && ContentPageMotion.enabled();
        boolean fade = visible && loading.isShown();
        startHeight = panel.getHeight();
        scroll.follow(null);
        scroll.scrollTo(0, 0);
        body.animate().cancel();
        body.setAlpha(1f);
        body.removeAllViews();
        PluginReviewSections sections = new PluginReviewSections(report);
        if (report.status == PluginUpdateReview.Status.BUSY) {
            label(body, getString(R.string.NM_PluginReviewBusy), 16, 12, PRIMARY);
        } else if (report.status == PluginUpdateReview.Status.UNAVAILABLE) {
            label(body, getString(R.string.NM_PluginReviewUnavailable), 16, 12, PRIMARY);
        } else {
            showSections(sections);
        }
        scroll.getChildAt(0).requestLayout();
        hasSections = !sections.groups.isEmpty();
        heightProgress = visible ? 0f : 1f;
        panel.requestLayout();
        updateHeight();
        if (fade) {
            body.setAlpha(0f);
            body.animate().alpha(1f).setDuration(150).start();
        }
    }

    private void showSections(PluginReviewSections sections) {
        boolean onlyUnchanged = sections.groups.size() == 1 && sections.groups.containsKey(Group.UNCHANGED);
        if (!sections.groups.isEmpty() && (!onlyUnchanged || sections.incomplete)) {
            int intro = sections.first ? R.string.NM_PluginReviewFirstInstall : R.string.NM_PluginReviewCompare;
            label(body, getString(intro), 15, 6, PRIMARY);
        }
        if (sections.incomplete) {
            int problem = sections.first ? R.string.NM_PluginReviewFirstIncomplete : R.string.NM_PluginReviewIncomplete;
            LinearLayout warning = column();
            warning.setPadding(dp(12), dp(12), dp(12), dp(12));
            surface(warning, Theme.key_text_RedRegular, .09f);
            body.addView(warning, createLinear(-1, -2, 0, 0, 12, 0, 0));
            heading(warning, getString(problem), 15, 0);
            for (Category category : sections.omitted) {
                label(warning, "• " + getString(PluginReviewSections.title(category)), 14, 6, PRIMARY);
            }
        } else if (sections.groups.isEmpty()) {
            label(body, getString(R.string.NM_PluginReviewNothing), 16, 12, PRIMARY);
        } else if (onlyUnchanged) {
            label(body, getString(R.string.NM_PluginReviewNoChanges), 15, 10, PRIMARY);
        }
        label(body, getString(R.string.NM_PluginReviewLimits), 14, 10, SECONDARY);
        for (Map.Entry<Group, List<Row>> group : sections.groups.entrySet()) {
            String name = getString(groupLabel(group.getKey()));
            heading(body, name, 16, 20);
            LinearLayout card = column();
            surface(card, TEXT, .055f);
            body.addView(card, createLinear(-1, -2, 0, 0, 8, 0, 0));
            for (Row row : group.getValue()) {
                if (card.getChildCount() > 0) {
                    View divider = new View(getContext());
                    ThemeBind.backgroundColor(divider, ThemeBind.blend(BACKGROUND, TEXT, .14f), resourcesProvider);
                    LinearLayout.LayoutParams params = createLinear(-1, 1, 0, rtl ? 12 : 48, 0, rtl ? 48 : 12, 0);
                    params.height = 1;
                    card.addView(divider, params);
                }
                addRow(card, name, row);
            }
        }
    }

    private void surface(View view, int key, float ratio) {
        int color = ColorUtils.blendARGB(getThemedColor(BACKGROUND), getThemedColor(key), ratio);
        ThemeBind.fillBackground(view, Theme.createRoundRectDrawable(dp(16), color),
                ThemeBind.blend(BACKGROUND, key, ratio), resourcesProvider);
    }

    private static int groupLabel(Group group) {
        switch (group) {
            case FOUND: return R.string.NM_PluginReviewFound;
            case ADDED: return R.string.NM_PluginReviewAdded;
            case CHANGED: return R.string.NM_PluginReviewChanged;
            case REMOVED: return R.string.NM_PluginReviewRemoved;
            case UNCHANGED: return R.string.NM_PluginReviewUnchanged;
        }
        throw new AssertionError(group);
    }

    private String preview(Row row) {
        Set<String> lines = new LinkedHashSet<>();
        for (int i = 0; i < row.facts.size(); i++) {
            String fact = row.facts.get(i);
            String line = getString(PluginReviewSections.description(row.category, fact));
            if (row.category == Category.HOST_REQUIREMENTS) {
                String value = fact.substring(fact.indexOf(' ') + 1);
                if (row.previous != null) {
                    String old = row.previous.get(i);
                    value = old.substring(old.indexOf(' ') + 1) + "\u00a0→\u00a0" + value;
                }
                line += " \u2066" + value + "\u2069";
            }
            lines.add(line);
        }
        if (row.category == Category.DEPENDENCIES || row.category == Category.NETWORK) {
            String names = briefNames(row.facts);
            if (row.previous != null) {
                String old = briefNames(row.previous);
                if (!old.equals(names)) names = old + " → " + names;
            }
            lines.add("\u2066" + names + "\u2069");
        }
        return TextUtils.join("\n", lines);
    }

    private static String briefNames(List<String> values) {
        StringBuilder text = new StringBuilder();
        for (String value : values) {
            if (!value.contains("===")) value = value.replace("==", " ");
            value = value.replace(">=", " ≥ ").replace("<=", " ≤ ").replace("!=", " ≠ ");
            if (text.length() > 0) {
                if (text.length() + value.length() + 2 > 38) return text.append('…').toString();
                text.append(", ");
            }
            if (value.length() > 38) {
                text.append(value, 0, 17).append('…').append(value.substring(value.length() - 13));
            } else {
                text.append(value);
            }
        }
        return text.toString();
    }

    private void addRow(LinearLayout card, String group, Row row) {
        LinearLayout action = new LinearLayout(getContext()) {
            @Override
            public CharSequence getAccessibilityClassName() {
                return Button.class.getName();
            }
        };
        action.setGravity(Gravity.CENTER_VERTICAL);
        action.setMinimumHeight(dp(56));
        action.setPadding(dp(12), dp(12), dp(12), dp(12));
        action.setFocusable(true);
        action.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int ripple = getThemedColor(Theme.key_dialogButtonSelector);
        ThemeBind.selectorBackground(action, Theme.createSimpleSelectorRoundRectDrawable(dp(14), 0, ripple),
                null, ThemeBind.of(Theme.key_dialogButtonSelector), resourcesProvider);
        String title = getString(PluginReviewSections.title(row.category));
        String summary = preview(row);
        LinearLayout labels = column();
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        label(labels, title, 16, 0, PRIMARY).setTypeface(AndroidUtilities.bold());
        label(labels, summary, 14, 3, SECONDARY).setLineSpacing(dp(2), 1f);
        ImageView icon = image(PluginReviewSections.icon(row.category), ThemeBind.of(ACCENT));
        ImageView arrow = image(R.drawable.arrow_more, SECONDARY);
        action.addView(icon, createLinear(24, 24, Gravity.CENTER_VERTICAL));
        action.addView(labels, rtl ? 0 : 1, createLinear(0, -2, 1f, 10, 0, 10, 0));
        action.addView(arrow, rtl ? 0 : 2, createLinear(18, 18, Gravity.CENTER_VERTICAL));
        action.setContentDescription(group + "\n" + title + "\n" + summary);
        card.addView(action, createLinear(-1, -2));
        Details details = new Details(action, arrow, row);
        card.addView(details, createLinear(-1, -2));
        action.setOnClickListener(v -> details.toggle());
    }

    private ImageView image(int drawable, ThemeBind.Spec color) {
        ImageView view = new ImageView(getContext());
        view.setImageResource(drawable);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ThemeBind.colorFilter(view, color, resourcesProvider, PorterDuff.Mode.SRC_IN);
        return view;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(getContext());
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private void heading(LinearLayout parent, String text, int size, int top) {
        TextView view = label(parent, text, size, top, PRIMARY);
        view.setTypeface(AndroidUtilities.bold());
        ViewCompat.setAccessibilityHeading(view, true);
    }

    private TextView label(LinearLayout parent, CharSequence text, int size, int top, ThemeBind.Spec color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        view.setGravity(rtl ? Gravity.RIGHT : Gravity.LEFT);
        ThemeBind.textColor(view, color, resourcesProvider);
        parent.addView(view, createLinear(-1, -2, 0, 0, top, 0, 0));
        return view;
    }

    private final class Details extends LinearLayout {
        private final View action;
        private final ImageView arrow;
        private final Row row;
        private boolean expanded;
        private float fraction;
        private int fullHeight;
        private ValueAnimator animator;

        Details(View action, ImageView arrow, Row row) {
            super(action.getContext());
            this.action = action;
            this.arrow = arrow;
            this.row = row;
            setOrientation(VERTICAL);
            setVisibility(GONE);
            setPadding(dp(14), 0, dp(14), dp(12));
            bindAccessibility();
        }

        private void bindAccessibility() {
            AccessibilityActionCompat open = AccessibilityActionCompat.ACTION_EXPAND;
            AccessibilityActionCompat close = AccessibilityActionCompat.ACTION_COLLAPSE;
            ViewCompat.setStateDescription(action, getString(expanded ? R.string.AccDescrExpanded : R.string.AccDescrCollapsed));
            ViewCompat.removeAccessibilityAction(action, (expanded ? open : close).getId());
            ViewCompat.replaceAccessibilityAction(action, expanded ? close : open, null, (view, args) -> view.performClick());
        }

        private void populate() {
            if (getChildCount() != 0) return;
            if (row.previous == null) {
                String caption = getString(R.string.NM_PluginReviewDetails) + " (" + numbers.format(row.facts.size()) + ")";
                label(this, caption, 14, 0, SECONDARY).setTypeface(AndroidUtilities.bold());
            } else {
                label(this, getString(R.string.NM_PluginReviewPrevious), 14, 0, SECONDARY).setTypeface(AndroidUtilities.bold());
                code(TextUtils.join("\n", row.previous));
                label(this, getString(R.string.NM_PluginReviewCurrent), 14, 8, SECONDARY).setTypeface(AndroidUtilities.bold());
            }
            code(TextUtils.join("\n", row.facts));
        }

        private void code(String value) {
            TextView text = label(this, value, 14, 4, PRIMARY);
            text.setTextDirection(TEXT_DIRECTION_LTR);
            text.setGravity(Gravity.LEFT);
            text.setTypeface(Typeface.MONOSPACE);
            text.setLineSpacing(dp(2), 1f);
            text.setTextIsSelectable(true);
        }

        void toggle() {
            cancelAnimation();
            expanded = !expanded;
            if (expanded) populate();
            if (hasFocus()) action.requestFocus();
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setVisibility(VISIBLE);
            bindAccessibility();
            scroll.follow(this);
            float target = expanded ? 1f : 0f;
            if (fraction == target || !action.isLaidOut() || !ContentPageMotion.enabled()) {
                finish();
                return;
            }
            animator = ValueAnimator.ofFloat(fraction, target);
            animator.setDuration(Math.max(100, Math.round(240 * Math.abs(target - fraction))));
            animator.setInterpolator(CubicBezierInterpolator.EASE_BOTH);
            animator.addUpdateListener(value -> apply((float) value.getAnimatedValue()));
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator owner) {
                    if (animator != owner) return;
                    animator = null;
                    finish();
                }
            });
            animator.start();
        }

        private void apply(float value) {
            fraction = value;
            arrow.setRotation(180f * value);
            setAlpha(value);
            requestLayout();
        }

        private void finish() {
            apply(expanded ? 1f : 0f);
            setVisibility(expanded ? VISIBLE : GONE);
            setImportantForAccessibility(expanded ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setDescendantFocusability(expanded ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
        }

        private void cancelAnimation() {
            ValueAnimator previous = animator;
            animator = null;
            if (previous != null) previous.cancel();
        }

        @Override
        protected void onMeasure(int width, int height) {
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            fullHeight = getMeasuredHeight();
            setMeasuredDimension(getMeasuredWidth(), Math.round(fullHeight * fraction));
        }

        @Override
        protected void onDetachedFromWindow() {
            if (animator != null) {
                cancelAnimation();
                finish();
            }
            super.onDetachedFromWindow();
        }
    }

    private final class ReportScrollView extends ScrollView {
        private final Rect bounds = new Rect();
        private Details moving;
        private float startFraction;
        private int initialY;

        ReportScrollView(Context context) {
            super(context);
        }

        void follow(Details details) {
            moving = details;
            startFraction = details == null ? 0f : details.fraction;
            initialY = getScrollY();
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) moving = null;
            return super.dispatchTouchEvent(event);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (moving == null) return;
            int target;
            if (moving.expanded) {
                moving.getDrawingRect(bounds);
                offsetDescendantRectToMyCoords(moving, bounds);
                int reveal = Math.min(moving.fullHeight, Math.min(dp(112), getHeight() / 2));
                target = Math.max(initialY, bounds.top + reveal - getHeight());
            } else {
                int extra = moving.getVisibility() == VISIBLE ? moving.getHeight() : 0;
                int range = Math.max(0, getChildAt(0).getHeight() - extra - getHeight());
                target = Math.min(initialY, range);
            }
            float distance = (moving.expanded ? 1f : 0f) - startFraction;
            float progress = distance == 0 ? 1f : (moving.fraction - startFraction) / distance;
            scrollTo(0, initialY + Math.round((target - initialY) * progress));
            if (moving.animator == null) moving = null;
        }

        @Override
        protected void onDetachedFromWindow() {
            stopMotion();
            super.onDetachedFromWindow();
        }
    }
}
