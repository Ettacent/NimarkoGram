/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.review;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

public final class PluginUpdateReviewView extends BottomSheet {
    private final ReportScrollView scroll;
    private final Runnable revealLoading;

    public PluginUpdateReviewView(Context context, Theme.ResourcesProvider resources) {
        super(context, true, resources);
        fixNavigationBarKey(Theme.key_dialogBackground);
        setCanDismissWithSwipe(false);

        LinearLayout panel = new LinearLayout(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
                    int available = MeasureSpec.getSize(heightMeasureSpec);
                    int height = available - Math.min(available / 5, AndroidUtilities.dp(96));
                    heightMeasureSpec = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        int textColor = getThemedColor(Theme.key_dialogTextBlack);
        TextView title = addText(panel, LocaleController.getString(R.string.NM_PluginReviewTitle),
                textColor, 0, true);
        title.setTextSize(20);
        title.setPaddingRelative(AndroidUtilities.dp(16), AndroidUtilities.dp(8),
                AndroidUtilities.dp(16), AndroidUtilities.dp(12));

        scroll = new ReportScrollView(context);
        scroll.setNestedScrollingEnabled(false);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        panel.addView(scroll, LayoutHelper.createLinear(-1, 0, 1f));
        RadialProgressView loading = new RadialProgressView(context, resources);
        loading.setSize(AndroidUtilities.dp(24));
        loading.setContentDescription(LocaleController.getString(R.string.NM_PluginReviewLoading));
        loading.setVisibility(View.INVISIBLE);
        scroll.addView(loading, new ScrollView.LayoutParams(-1, AndroidUtilities.dp(48)));
        revealLoading = () -> {
            if (loading.isAttachedToWindow()) loading.setVisibility(View.VISIBLE);
        };
        scroll.postDelayed(revealLoading, 250);

        Button close = new Button(context);
        close.setAllCaps(false);
        close.setText(LocaleController.getString(R.string.Close));
        close.setTextColor(getThemedColor(Theme.key_dialogTextBlue2));
        close.setTextSize(16);
        close.setMinHeight(AndroidUtilities.dp(48));
        close.setPaddingRelative(AndroidUtilities.dp(12), AndroidUtilities.dp(8),
                AndroidUtilities.dp(12), AndroidUtilities.dp(8));
        close.setBackground(Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(10),
                getThemedColor(Theme.key_dialogBackgroundGray), getThemedColor(Theme.key_dialogButtonSelector)));
        close.setOnClickListener(view -> dismiss());
        panel.addView(close, LayoutHelper.createLinear(-1, -2, 0, 16, 8, 16, 8));
        setNativeCustomView(panel);
    }

    public void setReport(PluginUpdateReview.Report report) {
        scroll.removeCallbacks(revealLoading);
        LinearLayout contents = createContents(getContext(), resourcesProvider, report);
        scroll.removeAllViews();
        scroll.addView(contents, new ScrollView.LayoutParams(-1, -2));
        if (scroll.isLaidOut() && SharedConfig.animationsEnabled()) {
            contents.setAlpha(0f);
            contents.animate().alpha(1f).setDuration(150).start();
        }
    }

    private static LinearLayout createBody(Context context) {
        LinearLayout contents = new LinearLayout(context);
        contents.setOrientation(LinearLayout.VERTICAL);
        contents.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        contents.setPaddingRelative(AndroidUtilities.dp(16), 0, AndroidUtilities.dp(16),
                AndroidUtilities.dp(12));
        return contents;
    }

    private LinearLayout createContents(Context context, Theme.ResourcesProvider resources,
            PluginUpdateReview.Report report) {
        LinearLayout contents = createBody(context);
        int textColor = Theme.getColor(Theme.key_dialogTextBlack, resources);
        int secondaryColor = Theme.getColor(Theme.key_dialogTextGray2, resources);
        if (report.status == PluginUpdateReview.Status.UNAVAILABLE) {
            addText(contents, LocaleController.getString(R.string.NM_PluginReviewUnavailable), textColor, 0, false);
            addLimits(contents, secondaryColor);
            return contents;
        }

        boolean first = report.status == PluginUpdateReview.Status.FIRST_INSTALL
                || report.status == PluginUpdateReview.Status.FIRST_INCOMPLETE;
        boolean incomplete = report.status == PluginUpdateReview.Status.INCOMPLETE
                || report.status == PluginUpdateReview.Status.FIRST_INCOMPLETE;
        if (incomplete) {
            int warning = first ? R.string.NM_PluginReviewFirstIncomplete : R.string.NM_PluginReviewIncomplete;
            addText(contents, LocaleController.getString(warning), textColor, 0, true);
        }
        if (first) {
            addText(contents, LocaleController.getString(R.string.NM_PluginReviewFirstInstall),
                    textColor, incomplete ? 8 : 0, false);
        }
        addLimits(contents, secondaryColor);

        Locale locale = LocaleController.getInstance().getCurrentLocale();
        NumberFormat numbers = NumberFormat.getIntegerInstance(locale != null ? locale : Locale.getDefault());
        int panelColor = Theme.getColor(Theme.key_dialogBackgroundGray, resources);
        int addedColor = Theme.getColor(Theme.key_windowBackgroundWhiteGreenText, resources);
        int removedColor = Theme.getColor(Theme.key_text_RedRegular, resources);
        if (!first) {
            LinearLayout summary = new LinearLayout(context);
            summary.setOrientation(LinearLayout.VERTICAL);
            summary.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(12), panelColor));
            summary.setPaddingRelative(AndroidUtilities.dp(12), AndroidUtilities.dp(6),
                    AndroidUtilities.dp(12), AndroidUtilities.dp(6));
            summary.setContentDescription(LocaleController.formatString(R.string.NM_PluginReviewSummary,
                    report.added, report.removed, report.unchanged));
            ViewCompat.setScreenReaderFocusable(summary, true);
            contents.addView(summary, LayoutHelper.createLinear(-1, -2, 0, 0, 12, 0, 0));
            addCount(summary, R.string.NM_PluginReviewAdded, numbers.format(report.added), textColor, addedColor, 0);
            addCount(summary, R.string.NM_PluginReviewRemoved, numbers.format(report.removed), textColor, removedColor, 2);
            addCount(summary, R.string.NM_PluginReviewUnchanged, numbers.format(report.unchanged), textColor, secondaryColor, 2);
            for (int i = 0; i < summary.getChildCount(); i++) {
                summary.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
        }
        addText(contents, LocaleController.getString(R.string.Details), textColor, 20, true).setTextSize(18);

        for (PluginUpdateReview.Category category : PluginUpdateReview.Category.values()) {
            PluginUpdateReview.Changes changes = report.changes.get(category);
            if (!changes.incomplete && changes.added.isEmpty() && changes.removed.isEmpty()) continue;
            String name = LocaleController.getString(title(category));
            addText(contents, name, textColor, 12, true);
            if (changes.incomplete) {
                int warning = first ? R.string.NM_PluginReviewFirstCategoryIncomplete
                        : R.string.NM_PluginReviewCategoryIncomplete;
                addText(contents, LocaleController.getString(warning), secondaryColor, 4, false);
            } else if (first) {
                addFindings(contents, changes.added, textColor);
            } else {
                addFacts(contents, R.string.NM_PluginReviewAdded, changes.added, numbers, textColor, addedColor);
                addFacts(contents, R.string.NM_PluginReviewRemoved, changes.removed, numbers, textColor, removedColor);
                if (!changes.unchanged.isEmpty()) {
                    addUnchanged(contents, name, changes.unchanged, numbers, textColor, secondaryColor);
                }
            }
        }
        for (PluginUpdateReview.Category category : PluginUpdateReview.Category.values()) {
            PluginUpdateReview.Changes changes = report.changes.get(category);
            if (changes.incomplete || changes.unchanged.isEmpty()
                    || !changes.added.isEmpty() || !changes.removed.isEmpty()) continue;
            String name = LocaleController.getString(title(category));
            addText(contents, name, textColor, 12, true);
            addUnchanged(contents, name, changes.unchanged, numbers, textColor, secondaryColor);
        }
        if (report.added == 0 && report.removed == 0 && report.unchanged == 0) {
            addText(contents, LocaleController.getString(R.string.NoResult), secondaryColor, 4, false);
        }
        return contents;
    }

    private static void addLimits(LinearLayout contents, int color) {
        addText(contents, LocaleController.getString(R.string.NM_PluginReviewLimits), color, 8, false);
    }

    private void addUnchanged(LinearLayout contents, String category, List<String> facts,
            NumberFormat numbers, int textColor, int secondaryColor) {
        Context context = contents.getContext();
        int label = R.string.NM_PluginReviewUnchanged;
        String count = numbers.format(facts.size());
        int actionColor = getThemedColor(Theme.key_dialogTextBlue2);
        LinearLayout action = addCount(contents, label, count, textColor, secondaryColor, 8);
        action.setMinimumHeight(AndroidUtilities.dp(48));
        action.setFocusable(true);
        action.setBackground(Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(8),
                getThemedColor(Theme.key_dialogBackgroundGray), getThemedColor(Theme.key_dialogButtonSelector)));
        action.setPaddingRelative(AndroidUtilities.dp(12), AndroidUtilities.dp(6),
                AndroidUtilities.dp(12), AndroidUtilities.dp(6));
        action.setContentDescription(category + "\n" + LocaleController.getString(label) + " " + count);
        ViewCompat.setAccessibilityDelegate(action, new AccessibilityDelegateCompat() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.arrow_more);
        arrow.setColorFilter(actionColor);
        LinearLayout.LayoutParams arrowParams = LayoutHelper.createLinear(16, 16);
        arrowParams.setMarginStart(AndroidUtilities.dp(8));
        action.addView(arrow, arrowParams);
        for (int i = 0; i < action.getChildCount(); i++) {
            action.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        LinearLayout details = new LinearLayout(context);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPaddingRelative(AndroidUtilities.dp(12), 0, AndroidUtilities.dp(12), 0);
        action.setOnClickListener(view -> {
            scroll.keepPositionOnLayout();
            boolean expand = details.getParent() == null;
            if (expand) {
                if (details.getChildCount() == 0) addFindings(details, facts, textColor);
                contents.addView(details, contents.indexOfChild(action) + 1, LayoutHelper.createLinear(-1, -2));
            } else {
                if (details.hasFocus()) action.requestFocus();
                contents.removeView(details);
            }
            arrow.setRotation(expand ? 180 : 0);
            setDisclosureAccessibility(action, expand);
        });
        setDisclosureAccessibility(action, false);
    }

    private static void setDisclosureAccessibility(View action, boolean expanded) {
        AccessibilityActionCompat expand = AccessibilityActionCompat.ACTION_EXPAND;
        AccessibilityActionCompat collapse = AccessibilityActionCompat.ACTION_COLLAPSE;
        ViewCompat.setStateDescription(action, LocaleController.getString(
                expanded ? R.string.AccDescrExpanded : R.string.AccDescrCollapsed));
        ViewCompat.removeAccessibilityAction(action, (expanded ? expand : collapse).getId());
        ViewCompat.replaceAccessibilityAction(action, expanded ? collapse : expand, null,
                (view, args) -> view.performClick());
    }

    private static final class ReportScrollView extends ScrollView {
        private int pendingScrollY = -1;

        ReportScrollView(Context context) {
            super(context);
        }

        void keepPositionOnLayout() {
            pendingScrollY = getScrollY();
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (pendingScrollY >= 0) {
                scrollTo(0, pendingScrollY);
                pendingScrollY = -1;
            }
        }
    }

    private static void addFacts(LinearLayout contents, int label, List<String> facts,
            NumberFormat numbers, int textColor, int color) {
        if (facts.isEmpty()) return;
        View row = addCount(contents, label, numbers.format(facts.size()), textColor, color, 8);
        ViewCompat.setAccessibilityHeading(row, true);
        ViewCompat.setScreenReaderFocusable(row, true);
        addFindings(contents, facts, textColor);
    }

    private static void addFindings(LinearLayout contents, List<String> facts, int textColor) {
        for (String finding : facts) {
            TextView view = addText(contents, finding, textColor, 4, false);
            view.setTextDirection(View.TEXT_DIRECTION_LTR);
            view.setTextIsSelectable(true);
        }
    }

    private static LinearLayout addCount(LinearLayout contents, int label, String number,
            int textColor, int color, int top) {
        LinearLayout row = new LinearLayout(contents.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        contents.addView(row, LayoutHelper.createLinear(-1, -2, 0, 0, top, 0, 0));

        TextView name = new TextView(row.getContext());
        name.setText(LocaleController.getString(label));
        name.setTextSize(14);
        name.setTextColor(textColor);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setGravity(Gravity.START);
        name.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        LinearLayout.LayoutParams nameParams = LayoutHelper.createLinear(0, -2, 1f);
        nameParams.setMarginEnd(AndroidUtilities.dp(8));
        row.addView(name, nameParams);

        TextView count = new TextView(row.getContext());
        count.setText(number);
        count.setTextSize(14);
        count.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        count.setFontFeatureSettings("tnum");
        count.setTextColor(textColor);
        count.setGravity(Gravity.CENTER);
        count.setSingleLine(true);
        count.setTextDirection(View.TEXT_DIRECTION_LTR);
        count.setMinWidth(AndroidUtilities.dp(32));
        count.setPaddingRelative(AndroidUtilities.dp(8), AndroidUtilities.dp(2),
                AndroidUtilities.dp(8), AndroidUtilities.dp(2));
        count.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(8),
                AndroidUtilities.multiplyAlphaComponent(color, 0.15f)));
        row.addView(count, LayoutHelper.createLinear(-2, -2));
        return row;
    }

    private static TextView addText(LinearLayout contents, CharSequence text, int color,
            int top, boolean heading) {
        TextView view = new TextView(contents.getContext());
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(heading ? 16 : 14);
        view.setLineSpacing(0, 1.15f);
        view.setGravity(Gravity.START);
        view.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        if (heading) {
            view.setTypeface(AndroidUtilities.bold());
            ViewCompat.setAccessibilityHeading(view, true);
        }
        contents.addView(view, LayoutHelper.createLinear(-1, -2, 0, 0, top, 0, 0));
        return view;
    }

    private static int title(PluginUpdateReview.Category category) {
        switch (category) {
            case HOST_REQUIREMENTS: return R.string.NM_PluginReviewHost;
            case DEPENDENCIES: return R.string.NM_PluginReviewDependencies;
            case DECLARED_APIS: return R.string.NM_PluginReviewDeclaredApis;
            case TELEGRAM: return R.string.NM_PluginReviewTelegram;
            case HANDLERS: return R.string.NM_PluginReviewHandlers;
            case INTERFACE: return R.string.NM_PluginReviewInterface;
            case STORAGE: return R.string.NM_PluginReviewStorage;
            case NETWORK: return R.string.NM_PluginReviewNetwork;
            case JAVA_BRIDGE: return R.string.NM_PluginReviewJavaBridge;
        }
        throw new AssertionError(category);
    }
}
