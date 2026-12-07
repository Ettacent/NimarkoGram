/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Layout;
import android.text.Spannable;
import android.text.Selection;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewStructure;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.textclassifier.TextClassifier;
import android.widget.Button;
import android.widget.Checkable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ui.RowPressFeedback;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.Predicate;

import static org.telegram.messenger.AndroidUtilities.dp;

final class QuotePrivacyEditor {
    private final Context context;
    private final Theme.ResourcesProvider theme;
    private final String[] visibleBodies;
    private final String maskedLabel;
    private final int[] detailOffsets;
    private final int[] unmaskedOffsets;
    private Utilities.Callback<java.util.function.IntUnaryOperator> onCompactDetail;
    private final java.util.function.IntUnaryOperator compactContentHeight = this::finalDetailHeight;
    private int cardStartHeight = -1;
    private float cardSizeProgress = 1f;
    private Predicate<QuotePrivacy> onEdit;
    private IntFunction<String> bodyForRevision;
    private QuotePrivacy privacy;
    private FrameLayout viewport;
    private PageScroll listScroll;
    private PageScroll detailScroll;
    private View[] messageRows;
    private PrivateText[] snippets;
    private TextView detailTitle;
    private LinearLayout detailCard;
    private LinearLayout detailActions;
    private View selectionDivider;
    private BodyText body;
    private Button hint;
    private Button maskSelection;
    private Button maskMessage;
    private final ContentPageMotion.LivePair pageMotion = new ContentPageMotion.LivePair();
    private BooleanSupplier sourceGuard;
    private ValueAnimator motion;
    private View restoredContent;
    private int message = -1;
    private int leavingMessage = -1;
    private int listOffset, listAnchor = -1, listAnchorInset;
    private boolean listAtBottom, restoreListAnchor;
    private final OptionRow[] optionsByFlag = new OptionRow[3];
    private boolean editingEnabled = true;
    private boolean routeActive = true;
    private Runnable maskApplied;

    void setOnMaskApplied(Runnable action) {
        maskApplied = action;
    }

    void setOnCompactDetail(Utilities.Callback<java.util.function.IntUnaryOperator> listener) {
        onCompactDetail = listener;
    }

    private void updateCompactDetail() {
        if (onCompactDetail != null) {
            boolean compact = routeActive && message >= 0 && privacy.isWholeMessageMasked(message);
            onCompactDetail.run(compact ? compactContentHeight : null);
        }
    }

    private int finalDetailHeight(int pageWidth) {
        final View reading = detailScroll.getChildAt(0);
        final int width = Math.max(0, pageWidth - detailScroll.getPaddingLeft() - detailScroll.getPaddingRight()
                - reading.getPaddingLeft() - reading.getPaddingRight());
        final LinearLayout.LayoutParams card = (LinearLayout.LayoutParams) detailCard.getLayoutParams();
        final int bodyWidth = Math.max(0, width - card.leftMargin - card.rightMargin
                - detailCard.getPaddingLeft() - detailCard.getPaddingRight());
        return detailScroll.getPaddingTop() + detailScroll.getPaddingBottom()
                + reading.getPaddingTop() + reading.getPaddingBottom() + wrappedHeight(detailTitle, width)
                + card.topMargin + card.bottomMargin + detailCard.getPaddingTop() + detailCard.getPaddingBottom()
                + wrappedHeight(body, bodyWidth);
    }

    private static int wrappedHeight(View child, int width) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) child.getLayoutParams();
        int widthSpec = android.view.ViewGroup.getChildMeasureSpec(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                params.leftMargin + params.rightMargin, params.width);
        child.measure(widthSpec, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return params.topMargin + child.getMeasuredHeight() + params.bottomMargin;
    }

    void setSourceGuard(BooleanSupplier guard) {
        sourceGuard = guard;
    }

    void setRouteActive(boolean active) {
        if (viewport == null || routeActive == active) return;
        routeActive = active;
        if (!active) finishCardMotion();
        updateCompactDetail();
        viewport.setImportantForAccessibility(active ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        viewport.setDescendantFocusability(active ? android.view.ViewGroup.FOCUS_BEFORE_DESCENDANTS
                : android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (!active) {
            viewport.cancelPendingInputEvents();
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            try { viewport.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
            if (viewport.hasFocus()) viewport.clearFocus();
        }
    }

    void setEditingEnabled(boolean enabled) {
        if (editingEnabled == enabled) return;
        if (!enabled) finishMotion();
        editingEnabled = enabled;
        for (OptionRow option : optionsByFlag) if (option != null) option.setEnabled(enabled);
        if (message >= 0) {
            body.setSelectionAllowed(enabled && hasSelectableText());
            updateDetailActions();
        }
    }

    QuotePrivacyEditor(Context context, Theme.ResourcesProvider theme, int count, IntFunction<String> bodyForRevision,
                       QuotePrivacy privacy, Predicate<QuotePrivacy> onEdit) {
        this.context = context;
        this.theme = theme;
        this.privacy = privacy;
        this.onEdit = onEdit;
        this.bodyForRevision = bodyForRevision;
        maskedLabel = string(R.string.NM_Quote_Masked);
        visibleBodies = new String[count];
        detailOffsets = new int[count];
        unmaskedOffsets = new int[count];
        Arrays.fill(unmaskedOffsets, -1);
        for (int i = 0; i < count; i++) refreshBody(i);
    }

    private void refreshBody(int index) {
        if (privacy.isWholeMessageMasked(index)) {
            visibleBodies[index] = maskedLabel;
        } else {
            String body = bodyForRevision.apply(index);
            visibleBodies[index] = body.isEmpty() ? "" : privacy.displayText(index, body, maskedLabel);
        }
        if (snippets != null && snippets[index] != null) {
            String display = displayText(index);
            if (!TextUtils.equals(snippets[index].getText(), display)) snippets[index].setText(display);
        }
    }

    View createView() {
        if (viewport != null) return viewport;
        viewport = new FrameLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                return (routeActive || e.getActionMasked() == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(e);
            }
            @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return routeActive && super.dispatchGenericMotionEvent(e); }
            @Override public boolean dispatchHoverEvent(MotionEvent e) { return routeActive && super.dispatchHoverEvent(e); }
            @Override public boolean dispatchKeyEvent(KeyEvent e) { return routeActive && super.dispatchKeyEvent(e); }
            @Override public boolean onRequestSendAccessibilityEvent(View child, AccessibilityEvent event) {
                return routeActive && super.onRequestSendAccessibilityEvent(child, event);
            }
            @Override
            public void dispatchProvideStructure(ViewStructure structure) {}

            @Override
            protected void onDetachedFromWindow() {
                finishMotion();
                super.onDetachedFromWindow();
            }
        };
        viewport.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        viewport.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) {
            viewport.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            viewport.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }
        if (onEdit != null) buildList();
        return viewport;
    }

    void restoreRevision(QuotePrivacy restored) {
        if (onEdit == null || restored == privacy) return;
        final int oldHeight = message >= 0 ? detailCard.getHeight() : 0;
        final int oldScroll = message >= 0 ? detailScroll.getScrollY() : 0;
        final int reading = message >= 0 ? detailScroll.readingOffset() : 0;
        final float priorAlpha = cardStartHeight >= 0 ? body.getAlpha() : 0f;
        if (message < 0 && listScroll != null && routeActive && ContentPageMotion.enabled()) {
            rememberListAnchor();
            restoreListAnchor = true;
            beginListReflow();
        }
        finishMotion();
        QuotePrivacy previous = privacy;
        privacy = restored;
        View reveal = null;
        for (int i = 0; i < visibleBodies.length; i++) {
            int offset = i == message ? reading : detailOffsets[i];
            detailOffsets[i] = reviseOffset(i, previous.isWholeMessageMasked(i), offset);
            String previousBody = visibleBodies[i];
            refreshBody(i);
            if (previous.isMasked(i) && (!TextUtils.equals(previousBody, visibleBodies[i])
                    || previous.isWholeMessageMasked(i) && !restored.isWholeMessageMasked(i))) {
                if (message == i) reveal = detailCard;
                else if (message < 0 && snippets != null) reveal = snippets[i];
            }
        }
        for (int i = 0; i < optionsByFlag.length; i++) {
            if (optionsByFlag[i] != null) optionsByFlag[i].setChecked(restored.hides(1 << i));
        }
        if (message >= 0) {
            boolean keyboardFocus = detailActions.hasFocus();
            boolean accessibilityFocus = actionsHaveAccessibilityFocus();
            updateDetail();
            restoreFocus(body, keyboardFocus, accessibilityFocus);
            if (reveal == detailCard) {
                reflowDetail(oldHeight, oldScroll, detailOffsets[message], priorAlpha, true);
                return;
            }
            detailScroll.restoreScroll(detailOffsets[message]);
        }
        if (reveal != null && routeActive && editingEnabled && reveal.isLaidOut() && reveal.isShown()
                && reveal.isAttachedToWindow() && ContentPageMotion.enabled()) {
            View target = reveal;
            restoredContent = target;
            animate(progress -> {
                float t = Math.max(0f, Math.min(1f, progress));
                target.setAlpha(t);
                target.setTranslationY(dp(4) * (1f - t));
            });
        }
    }

    boolean onBackPressed() {
        if (!routeActive || message < 0) return false;
        if (!sourceAvailable()) return true;
        int index = message;
        boolean keyboardFocus = !detailScroll.isInTouchMode();
        boolean accessibilityFocus = touchExplorationEnabled() || body.isAccessibilityFocused()
                || detailTitle.isAccessibilityFocused() || actionsHaveAccessibilityFocus();
        detailOffsets[index] = detailScroll.readingOffset();
        finishCardMotion();
        detailScroll.setPageActive(false);
        if (!privacy.isWholeMessageMasked(index)) {
            body.setMinHeight(body.getHeight());
            body.setBody("", false);
        }
        leavingMessage = index;
        message = -1;
        updateCompactDetail();
        listScroll.setPageActive(true);
        movePages(false);
        restoreFocus(messageRows[index], keyboardFocus, accessibilityFocus);
        restoreListAnchor = true;
        listScroll.restoreScroll(listOffset);
        return true;
    }

    void dismiss() {
        finishMotion();
        onEdit = null;
        bodyForRevision = null;
        maskApplied = null;
        sourceGuard = null;
        Arrays.fill(optionsByFlag, null);
        message = -1;
        listOffset = 0;
        Arrays.fill(visibleBodies, null);
        Arrays.fill(detailOffsets, 0);
        Arrays.fill(unmaskedOffsets, -1);
        if (routeActive) updateCompactDetail();
        onCompactDetail = null;
        if (viewport == null) return;
        if (listScroll != null) android.transition.TransitionManager.endTransitions(listScroll);
        showPage(viewport, false);
        if (body != null) body.setBody("", false);
        if (snippets != null) {
            for (PrivateText snippet : snippets) snippet.setText("");
        }
        viewport.removeAllViews();
        viewport = null;
        listScroll = null;
        detailScroll = null;
        messageRows = null;
        snippets = null;
        detailTitle = null;
        detailCard = null;
        detailActions = null;
        selectionDivider = null;
        hint = null;
        body = null;
        maskSelection = null;
        maskMessage = null;
    }

    private void buildList() {
        listScroll = new PageScroll();
        viewport.addView(listScroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout content = column();
        content.setPaddingRelative(dp(12), dp(8), dp(12), dp(16));
        listScroll.addView(content, new ScrollView.LayoutParams(-1, -2));

        LinearLayout options = section(content, R.string.NM_SettingsWholeQuote, true);
        addOption(options, R.string.NM_Quote_HideAvatars, QuotePrivacy.AVATARS);
        divider(options);
        addOption(options, R.string.NM_Quote_HideDates, QuotePrivacy.DATES);
        divider(options);
        addOption(options, R.string.NM_Quote_HideReplies, QuotePrivacy.REPLIES);

        snippets = new PrivateText[visibleBodies.length];
        messageRows = new View[visibleBodies.length];
        if (visibleBodies.length == 0) return;
        LinearLayout messages = section(content, R.string.NM_SettingsQuoteMessages, false);
        for (int i = 0; i < visibleBodies.length; i++) {
            if (i > 0) divider(messages);
            addMessage(messages, i);
        }
    }

    private LinearLayout section(LinearLayout parent, int title, boolean first) {
        LinearLayout group = column();
        group.setBackground(Theme.createRoundRectDrawable(dp(16), color(Theme.key_dialogBackground)));
        group.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = first ? 0 : dp(12);
        parent.addView(group, params);
        TextView heading = label(string(title), 14, Theme.key_dialogTextBlue2);
        heading.setTypeface(AndroidUtilities.bold());
        heading.setPaddingRelative(dp(16), dp(12), dp(16), dp(3));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        group.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        return group;
    }

    private View divider(LinearLayout group) {
        View line = new View(context);
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.setBackgroundColor(color(Theme.key_divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        if (LocaleController.isRTL) lp.rightMargin = dp(16); else lp.leftMargin = dp(16);
        group.addView(line, lp);
        return line;
    }

    private void addOption(LinearLayout group, int text, int flag) {
        OptionRow row = new OptionRow(text, flag);
        optionsByFlag[Integer.numberOfTrailingZeros(flag)] = row;
        group.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private final class OptionRow extends QuoteStudioLayout.ControlRow implements Checkable {
        private final int flag;
        private final String title;
        private final org.telegram.ui.Components.Switch indicator;

        OptionRow(int text, int flag) {
            super(QuotePrivacyEditor.this.context);
            this.flag = flag;
            title = string(text);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(50));
            setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
            setFocusable(true);
            RowPressFeedback.apply(this, theme, 12);
            TextView name = label(title, 16, Theme.key_dialogTextBlack);
            name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            name.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
            addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            indicator = new org.telegram.ui.Components.Switch(context, theme);
            indicator.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked,
                    Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
            indicator.setClickable(false);
            indicator.setFocusable(false);
            indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams toggle = new LinearLayout.LayoutParams(dp(37), dp(22));
            toggle.setMarginStart(dp(12));
            addView(indicator, toggle);
            indicator.setChecked(privacy.hides(flag), false);
            setEnabled(editingEnabled);
            setOnClickListener(v -> toggle());
        }

        @Override public boolean isChecked() { return indicator.isChecked(); }

        @Override public void setChecked(boolean checked) {
            displayChecked(checked, true);
        }

        private void displayChecked(boolean checked, boolean notifyRestore) {
            if (indicator.isChecked() != checked) {
                boolean motion = isLaidOut() && isShown() && org.telegram.messenger.SharedConfig.animationsEnabled()
                        && (Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled());
                indicator.setChecked(checked, motion);
                if (notifyRestore && isAttachedToWindow() && isShown()) {
                    AccessibilityManager am = context.getSystemService(AccessibilityManager.class);
                    if (am != null && am.isEnabled()) {
                        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
                        if (Build.VERSION.SDK_INT >= 30) event.setContentChangeTypes(AccessibilityEvent.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION);
                        sendAccessibilityEventUnchecked(event);
                    }
                }
            }
        }

        @Override public void toggle() {
            if (!routeActive || onEdit == null || !editingEnabled || !isEnabled() || message >= 0) return;
            QuotePrivacy next = privacy.toggle(flag);
            if (!onEdit.test(next)) return;
            finishMotion();
            privacy = next;
            for (int i = 0; i < visibleBodies.length; i++) refreshBody(i);
            displayChecked(next.hides(flag), false);
        }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            setAlpha(enabled ? 1f : .55f);
        }

        @Override public CharSequence getAccessibilityClassName() { return android.widget.Switch.class.getName(); }

        @Override public void onInitializeAccessibilityEvent(AccessibilityEvent event) {
            super.onInitializeAccessibilityEvent(event);
            event.setChecked(isChecked());
            if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_CLICKED) event.setContentDescription(title);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setText(title);
            info.setCheckable(true);
            info.setChecked(isChecked());
        }
    }

    private void addMessage(LinearLayout messages, int index) {
        String title = messageTitle(index);
        PrivateText snippet = new PrivateText(context);
        styleText(snippet, 14, Theme.key_dialogTextGray2);
        snippet.setText(displayText(index));
        snippet.setMaxLines(2);
        snippet.setEllipsize(TextUtils.TruncateAt.END);
        snippets[index] = snippet;
        LinearLayout row = new QuoteStudioLayout.ControlRow(context) {
            @Override
            public CharSequence getAccessibilityClassName() {
                return Button.class.getName();
            }

            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                CharSequence summary = snippet.getText();
                Layout layout = snippet.getLayout();
                if (layout != null && layout.getText().length() == summary.length() && layout.getLineCount() > 0) {
                    int line = layout.getLineCount() - 1;
                    int ellipsis = layout.getEllipsisCount(line);
                    if (ellipsis > 0) {
                        summary = summary.subSequence(0, layout.getLineStart(line) + layout.getEllipsisStart(line));
                    }
                }
                info.setText(TextUtils.concat(title, "\n", summary));
            }
        };
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(16), dp(9), dp(16), dp(9));
        row.setMinimumHeight(dp(56));
        RowPressFeedback.apply(row, theme, 12);
        row.setFocusable(true);
        row.setOnClickListener(view -> openMessage(index));
        messageRows[index] = row;

        LinearLayout labels = column();
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        TextView name = label(title, 16, Theme.key_dialogTextBlack);
        name.setTypeface(AndroidUtilities.bold());
        labels.addView(name, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams subline = new LinearLayout.LayoutParams(-1, -2);
        subline.topMargin = dp(2);
        labels.addView(snippet, subline);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.msg_arrowright);
        arrow.setColorFilter(color(Theme.key_dialogTextGray2));
        arrow.setScaleType(ImageView.ScaleType.FIT_CENTER);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        arrow.setScaleX(LocaleController.isRTL ? -1 : 1);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(16), dp(16));
        icon.setMarginStart(dp(12));
        row.addView(arrow, icon);
        messages.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void openMessage(int index) {
        if (!routeActive || !editingEnabled || message >= 0 || !sourceAvailable()) return;
        if (leavingMessage >= 0 && leavingMessage != index) pageMotion.finish();
        finishCardMotion();
        View row = messageRows[index];
        boolean keyboardFocus = row.hasFocus() && !row.isInTouchMode();
        boolean accessibilityFocus = touchExplorationEnabled() || row.isAccessibilityFocused();
        if (detailScroll == null) buildDetail();
        rememberListAnchor();
        listScroll.setPageActive(false);
        leavingMessage = -1;
        message = index;
        body.setMinHeight(0);
        detailTitle.setText(messageTitle(index));
        updateDetail();
        detailScroll.setPageActive(true);
        movePages(true);
        restoreFocus(detailOffsets[index] > 0 ? body : detailTitle, keyboardFocus, accessibilityFocus);
        detailScroll.restoreScroll(detailOffsets[index]);
    }

    private void buildDetail() {
        detailScroll = new PageScroll();
        detailScroll.setVerticalScrollBarEnabled(true);
        LinearLayout reading = column();
        reading.setPaddingRelative(dp(12), dp(8), dp(12), dp(16));
        detailScroll.addView(reading, new ScrollView.LayoutParams(-1, -2));
        detailTitle = label("", 16, Theme.key_dialogTextBlue2);
        detailTitle.setTypeface(AndroidUtilities.bold());
        detailTitle.setFocusable(true);
        detailTitle.setPaddingRelative(dp(4), dp(4), dp(4), 0);
        if (Build.VERSION.SDK_INT >= 28) detailTitle.setAccessibilityHeading(true);
        reading.addView(detailTitle, new LinearLayout.LayoutParams(-1, -2));

        detailCard = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                final int naturalCardHeight = getMeasuredHeight();
                if (cardStartHeight >= 0) {
                    int shown = cardStartHeight + Math.round((naturalCardHeight - cardStartHeight) * cardSizeProgress);
                    setMeasuredDimension(getMeasuredWidth(), resolveSize(shown, heightSpec));
                }
            }
        };
        detailCard.setOrientation(LinearLayout.VERTICAL);
        detailCard.setBackground(Theme.createRoundRectDrawable(dp(16), color(Theme.key_dialogBackground)));
        detailCard.setClipToOutline(true);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(-1, -2);
        cardParams.topMargin = dp(8);
        reading.addView(detailCard, cardParams);

        body = new BodyText();
        body.setPaddingRelative(dp(16), dp(10), dp(16), dp(10));
        detailCard.addView(body, new LinearLayout.LayoutParams(-1, -2));

        detailActions = column();
        detailCard.addView(detailActions, new LinearLayout.LayoutParams(-1, -2));
        divider(detailActions);
        maskMessage = action(R.string.NM_Quote_MaskMessage, false, view -> {
            if (message >= 0 && !privacy.isWholeMessageMasked(message)) mask(privacy.maskMessage(message));
        });
        detailActions.addView(maskMessage, new LinearLayout.LayoutParams(-1, -2));
        selectionDivider = divider(detailActions);
        hint = action(R.string.NM_Quote_SelectHint, true, this::focusMessageText);
        detailActions.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        maskSelection = action(R.string.NM_Quote_MaskSelection, false, view -> maskSelectedText());
        detailActions.addView(maskSelection, new LinearLayout.LayoutParams(-1, -2));

        showPage(detailScroll, false);
        viewport.addView(detailScroll, new FrameLayout.LayoutParams(-1, -1));
    }

    private boolean hasSelectableText() {
        return privacy.canMaskRange(message, visibleBodies[message], 0, visibleBodies[message].length());
    }

    private void updateDetail() {
        body.setBody(displayText(message), editingEnabled && hasSelectableText());
        updateDetailActions();
        updateCompactDetail();
    }

    private void updateDetailActions() {
        boolean canMask = !privacy.isWholeMessageMasked(message);
        boolean hasText = hasSelectableText();
        boolean hasSelection = body.hasMaskSelection();
        showPage(detailActions, canMask);
        setActionVisible(maskMessage, canMask);
        setActionVisible(hint, hasText && !hasSelection);
        boolean canMaskSelection = hasSelection && privacy.canMaskRange(message, visibleBodies[message],
                body.selectionStart, body.selectionEnd);
        setActionVisible(maskSelection, hasText && hasSelection);
        if (hasText && hasSelection && !canMaskSelection) {
            maskSelection.setEnabled(false);
            maskSelection.setClickable(false);
            maskSelection.setFocusable(false);
        }
        maskSelection.setAlpha(canMaskSelection ? 1f : .5f);
        selectionDivider.setVisibility(hasText ? View.VISIBLE : View.GONE);
    }

    private void setActionVisible(Button action, boolean visible) {
        boolean active = visible && editingEnabled;
        action.setVisibility(visible ? View.VISIBLE : View.GONE);
        action.setEnabled(active);
        action.setClickable(active);
        action.setFocusable(active);
    }

    private void focusMessageText(View row) {
        if (!routeActive || message < 0 || !editingEnabled || !hasSelectableText() || body.hasMaskSelection()) return;
        restoreFocus(body, !row.isInTouchMode(), touchExplorationEnabled() || row.isAccessibilityFocused());
        detailScroll.restoreScroll(Math.min(detailScroll.readingOffset(), Math.max(0, detailCard.getTop() - dp(8))));
    }

    private boolean actionsHaveAccessibilityFocus() {
        return maskSelection.isAccessibilityFocused() || maskMessage.isAccessibilityFocused() || hint.isAccessibilityFocused();
    }

    private int reviseOffset(int index, boolean wasWhole, int offset) {
        if (wasWhole == privacy.isWholeMessageMasked(index)) return offset;
        if (wasWhole) {
            int saved = unmaskedOffsets[index];
            unmaskedOffsets[index] = -1;
            return saved >= 0 ? saved : offset;
        }
        unmaskedOffsets[index] = offset;
        if (index != message) return 0;
        return Math.min(offset, Math.max(0, detailCard.getTop() - dp(8)));
    }

    private void maskSelectedText() {
        if (message < 0 || !body.hasMaskSelection()) return;
        mask(privacy.maskRange(message, visibleBodies[message], body.selectionStart, body.selectionEnd));
    }

    private void mask(QuotePrivacy next) {
        if (!routeActive || onEdit == null || !editingEnabled || message < 0) return;
        boolean keyboardFocus = detailActions.hasFocus();
        boolean accessibilityFocus = actionsHaveAccessibilityFocus();
        if (next == privacy) {
            body.clearSelection();
            restoreFocus(body, keyboardFocus, accessibilityFocus);
            return;
        }
        final int cardHeight = detailCard.getHeight();
        final int oldScroll = detailScroll.getScrollY();
        final float priorAlpha = Math.min(body.getAlpha(), .8f);
        int offset = detailScroll.readingOffset();
        if (!onEdit.test(next)) return;
        finishMotion();
        int index = message;
        boolean wasWhole = privacy.isWholeMessageMasked(index);
        privacy = next;
        offset = reviseOffset(index, wasWhole, offset);
        visibleBodies[index] = privacy.displayText(index, visibleBodies[index], maskedLabel);
        snippets[index].setText(displayText(index));
        updateDetail();
        restoreFocus(body, keyboardFocus, accessibilityFocus);
        reflowDetail(cardHeight, oldScroll, offset, priorAlpha, false);
        if (maskApplied != null) maskApplied.run();
    }

    private boolean sourceAvailable() {
        return onEdit != null && (sourceGuard == null || sourceGuard.getAsBoolean());
    }

    private void movePages(boolean opening) {
        pageMotion.move(listScroll, detailScroll, opening, this::sourceAvailable, () -> {
            if (body != null && message < 0 && detailScroll.getVisibility() != View.VISIBLE) {
                body.setBody("", false);
                leavingMessage = -1;
            }
        });
    }

    private int listRowTop(View row) {
        int top = row.getTop();
        for (android.view.ViewParent parent = row.getParent(); parent instanceof View && parent != listScroll; parent = parent.getParent()) {
            top += ((View) parent).getTop();
        }
        return top;
    }

    private void rememberListAnchor() {
        listOffset = listScroll.readingOffset();
        listAtBottom = listOffset > 0 && !listScroll.canScrollVertically(1);
        listAnchor = -1;
        if (listOffset <= 0 || listAtBottom || messageRows == null) return;
        for (int i = 0; i < messageRows.length; i++) {
            View row = messageRows[i];
            int top = listRowTop(row);
            if (top <= listOffset && top + row.getHeight() > listOffset) {
                listAnchor = i;
                listAnchorInset = listOffset - top;
                break;
            }
        }
    }

    private void beginListReflow() {
        if (messageRows == null || messageRows.length == 0 || !listScroll.isShown() || !listScroll.isLaidOut() || !listScroll.isAttachedToWindow()) return;
        android.transition.ChangeBounds bounds = new android.transition.ChangeBounds();
        for (View row : messageRows) bounds.addTarget(row);
        bounds.setDuration(180);
        bounds.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        android.transition.TransitionManager.beginDelayedTransition(listScroll, bounds);
    }

    private void reflowDetail(int oldHeight, int oldScroll, int newScroll, float fromAlpha, boolean revealing) {
        if (oldHeight <= 0 || !editingEnabled || !routeActive || !detailCard.isShown()
                || !detailCard.isAttachedToWindow() || !ContentPageMotion.enabled()) {
            detailScroll.restoreScroll(newScroll);
            return;
        }
        final int scrollIntent = detailScroll.scrollIntent;
        cardStartHeight = oldHeight;
        detailScroll.animationOffset = newScroll;
        animate(progress -> {
            cardSizeProgress = Math.max(0f, Math.min(1f, progress));
            body.setAlpha(fromAlpha + (1f - fromAlpha) * cardSizeProgress);
            if (!revealing && message >= 0 && privacy.isWholeMessageMasked(message)) {
                body.setTranslationY(Math.max(0, oldScroll - detailCard.getTop()) * (1f - cardSizeProgress));
            }
            if (revealing) detailActions.setAlpha(cardSizeProgress);
            if (detailScroll.scrollIntent == scrollIntent) {
                detailScroll.restoreScroll(oldScroll + Math.round((newScroll - oldScroll) * cardSizeProgress));
            }
            detailCard.requestLayout();
        });
    }

    private void animate(Utilities.Callback<Float> frame) {
        ValueAnimator owner = ValueAnimator.ofFloat(0f, 1f);
        if (AppConfig.isMaterialAnimationEnabled()) {
            owner.setDuration(220);
            owner.setInterpolator(CubicBezierInterpolator.Emphasized);
        } else if (AppConfig.isSpringAnimationEnabled()) {
            AndroidUtilities.applySpring(owner, 72f, 16.9f, 1f, 250L);
        } else {
            owner.setDuration(150);
            owner.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        }
        motion = owner;
        frame.run(0f);
        owner.addUpdateListener(value -> frame.run((float) value.getAnimatedValue()));
        owner.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (motion == owner) finishCardMotion();
            }
        });
        owner.start();
    }

    private void finishMotion() {
        pageMotion.finish();
        finishCardMotion();
    }

    private void finishCardMotion() {
        if (motion == null) return;
        ValueAnimator owner = motion;
        motion = null;
        owner.removeAllUpdateListeners();
        owner.removeAllListeners();
        owner.cancel();
        if (restoredContent != null) {
            restoredContent.setAlpha(1f);
            restoredContent.setTranslationY(0f);
            restoredContent = null;
        }
        if (cardStartHeight >= 0) {
            cardStartHeight = -1;
            cardSizeProgress = 1f;
            detailScroll.animationOffset = -1;
            body.setAlpha(1f);
            body.setTranslationY(0f);
            detailActions.setAlpha(1f);
            detailCard.requestLayout();
        }
    }

    private static void showPage(View page, boolean visible) {
        page.setImportantForAccessibility(visible ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        page.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private static void restoreFocus(View target, boolean keyboard, boolean accessibility) {
        if (keyboard) target.requestFocus();
        if (accessibility) target.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
    }

    private boolean touchExplorationEnabled() {
        AccessibilityManager accessibility = context.getSystemService(AccessibilityManager.class);
        return accessibility != null && accessibility.isTouchExplorationEnabled();
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView label(String value, int size, int colorKey) {
        TextView text = new TextView(context);
        styleText(text, size, colorKey);
        text.setText(value);
        return text;
    }

    private void styleText(TextView text, int size, int colorKey) {
        text.setTextSize(size);
        text.setTextColor(color(colorKey));
        text.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
    }

    private Button action(int title, boolean guidance, View.OnClickListener click) {
        Button button = new Button(context);
        button.setAllCaps(false);
        button.setText(string(title));
        button.setTextSize(guidance ? 14 : 15);
        if (!guidance) button.setTypeface(AndroidUtilities.bold());
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{color(Theme.key_dialogTextGray2), color(guidance ? Theme.key_dialogTextGray2 : Theme.key_dialogTextBlue2)}));
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setBackground(null);
        button.setStateListAnimator(null);
        button.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        button.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        RowPressFeedback.apply(button, theme, 12);
        button.setOnClickListener(click);
        return button;
    }

    private int color(int key) {
        return Theme.getColor(key, theme);
    }

    private String displayText(int index) {
        String display = visibleBodies[index];
        return display.isEmpty() ? string(R.string.NM_Quote_Attachment) : display;
    }

    private static String messageTitle(int index) {
        return LocaleController.formatString(R.string.NM_Quote_Message, index + 1);
    }

    private static String string(int res) {
        return LocaleController.getString(res);
    }

    private final class PageScroll extends ScrollView {
        private int restoredOffset = -1, animationOffset = -1;
        private int scrollIntent;

        private void userScroll() {
            if (this == listScroll) restoreListAnchor = false;
            if (animationOffset >= 0) {
                animationOffset = -1;
                restoredOffset = -1;
                scrollIntent++;
            }
        }
        private boolean active = true;

        PageScroll() {
            super(context);
            setLayoutDirection(viewport.getLayoutDirection());
            setBackgroundColor(color(Theme.key_dialogBackgroundGray));
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
            if (Build.VERSION.SDK_INT >= 29) setEdgeEffectColor(color(Theme.key_dialogScrollGlow));
        }

        void setPageActive(boolean value) {
            active = value;
            setImportantForAccessibility(value ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setDescendantFocusability(value ? FOCUS_AFTER_DESCENDANTS : FOCUS_BLOCK_DESCENDANTS);
            setFocusable(value);
            if (value) {
                setVisibility(VISIBLE);
            } else {
                cancelPendingInputEvents();
                long now = SystemClock.uptimeMillis();
                MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
                try { dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
                fling(0);
                if (hasFocus()) clearFocus();
            }
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            if (active && event.getActionMasked() == MotionEvent.ACTION_DOWN) userScroll();
            return (active || event.getActionMasked() == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(event);
        }
        @Override public boolean dispatchHoverEvent(MotionEvent event) {
            return active && super.dispatchHoverEvent(event);
        }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
            if (active && event.getActionMasked() == MotionEvent.ACTION_SCROLL) userScroll();
            return active && super.dispatchGenericMotionEvent(event);
        }
        @Override public boolean dispatchKeyEvent(KeyEvent event) {
            if (active && event.getAction() == KeyEvent.ACTION_DOWN) userScroll();
            return active && super.dispatchKeyEvent(event);
        }
        @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (active && routeActive && (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    || action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD || action == android.R.id.accessibilityActionScrollDown
                    || action == android.R.id.accessibilityActionScrollUp)) userScroll();
            return active && routeActive && super.performAccessibilityAction(action, arguments);
        }
        @Override public boolean onRequestSendAccessibilityEvent(View child, AccessibilityEvent event) {
            return active && super.onRequestSendAccessibilityEvent(child, event);
        }

        int readingOffset() {
            return animationOffset >= 0 ? animationOffset : restoredOffset >= 0 ? restoredOffset : getScrollY();
        }

        void restoreScroll(int offset) {
            restoredOffset = offset;
            scrollTo(0, offset);
            requestLayout();
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (this == listScroll && restoreListAnchor) {
                restoreListAnchor = false;
                restoredOffset = listAtBottom ? getChildAt(0).getHeight() : listOffset;
                if (listAnchor >= 0 && messageRows != null) {
                    View row = messageRows[listAnchor];
                    restoredOffset = listRowTop(row) + Math.min(listAnchorInset, Math.max(0, row.getHeight() - 1));
                }
            }
            if (restoredOffset >= 0) {
                scrollTo(0, restoredOffset);
                restoredOffset = -1;
            }
        }
    }

    private static class PrivateText extends TextView {
        PrivateText(Context context) {
            super(context);
            setSaveEnabled(false);
            if (Build.VERSION.SDK_INT >= 26) setTextClassifier(TextClassifier.NO_OP);
        }

        @Override
        public void sendAccessibilityEventUnchecked(AccessibilityEvent event) {
            if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                event.setBeforeText(null);
            }
            super.sendAccessibilityEventUnchecked(event);
        }
    }

    private final class BodyText extends PrivateText {
        private final GestureDetector gestures;
        private final BackgroundColorSpan highlight = new BackgroundColorSpan(color(Theme.key_chat_textSelectBackground));
        private boolean selectable;
        private boolean dragging;
        private int anchorStart;
        private int anchorEnd;
        private final android.graphics.Paint caretPaint = new android.graphics.Paint();
        private int selectionStart = -1;
        private int selectionEnd = -1;

        BodyText() {
            super(context);
            styleText(this, 16, Theme.key_dialogTextBlack);
            setFocusable(true);
            setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
            gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent event) {
                    return true;
                }

                @Override
                public void onLongPress(MotionEvent event) {
                    if (!selectable || message < 0) return;
                    String text = visibleBodies[message];
                    int offset = Math.min(offsetAt(event), text.length() - 1);
                    int[] range = QuotePrivacyText.characterRange(text, offset, offset + 1);
                    android.icu.text.BreakIterator words = android.icu.text.BreakIterator.getWordInstance();
                    words.setText(text);
                    int end = words.following(offset);
                    if (words.getRuleStatus() >= android.icu.text.BreakIterator.WORD_NUMBER) {
                        int start = words.previous();
                        if (start != android.icu.text.BreakIterator.DONE && end >= range[1]) {
                            range = QuotePrivacyText.characterRange(text, start, end);
                        }
                    }
                    anchorStart = range[0];
                    anchorEnd = range[1];
                    setRange(anchorStart, anchorEnd);
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }

                @Override
                public boolean onSingleTapUp(MotionEvent event) {
                    if (hasMaskSelection()) {
                        int offset = offsetAt(event);
                        if (Math.abs(offset - selectionStart) < Math.abs(offset - selectionEnd)) {
                            setRange(offset, selectionEnd);
                        } else {
                            setRange(selectionStart, offset);
                        }
                    }
                    performClick();
                    return true;
                }
            });
        }

        void setBody(String value, boolean selectable) {
            this.selectable = selectable;
            resetSelection();
            setText(value, BufferType.SPANNABLE);
        }

        void setSelectionAllowed(boolean selectable) {
            this.selectable = selectable;
            if (!selectable) resetSelection();
        }

        private void resetSelection() {
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            gestures.onTouchEvent(cancel);
            cancel.recycle();
            stopDragging();
            selectionStart = selectionEnd = -1;
            if (getText() instanceof android.text.Spannable) {
                android.text.Spannable projection = (android.text.Spannable) getText();
                projection.removeSpan(highlight);
                android.text.Selection.removeSelection(projection);
            }
            invalidate();
        }

        private void stopDragging() {
            if (dragging && getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            dragging = false;
        }

        void clearSelection() {
            setRange(-1, -1);
        }

        boolean hasMaskSelection() {
            return selectionStart >= 0 && selectionEnd > selectionStart;
        }

        private void setRange(int start, int end) {
            if (!routeActive || onEdit == null) return;
            boolean backwards = start > end;
            if (selectable && message >= 0 && start >= 0 && end >= 0) {
                String text = visibleBodies[message];
                boolean collapsed = start == end;
                int[] range = QuotePrivacyText.characterRange(text, Math.min(start, text.length()),
                        Math.min(end, text.length()));
                start = range[0];
                end = collapsed ? start : range[1];
            } else {
                start = end = -1;
            }
            selectionStart = start;
            selectionEnd = end;
            if (getText() instanceof Spannable text) {
                text.removeSpan(highlight);
                if (start < 0) Selection.removeSelection(text);
                else Selection.setSelection(text, backwards ? end : start, backwards ? start : end);
                if (hasMaskSelection()) text.setSpan(highlight, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            updateDetailActions();
            invalidate();
        }

        private int offsetAt(MotionEvent event) {
            return Math.max(0, getOffsetForPosition(event.getX(), event.getY()));
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (!routeActive || !selectable) return false;
            gestures.onTouchEvent(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    if (dragging) {
                        int offset = offsetAt(event);
                        setRange(Math.min(offset, anchorStart), Math.max(offset, anchorEnd));
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    stopDragging();
                    break;
            }
            return true;
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (routeActive && selectable && message >= 0) {
                if (keyCode == KeyEvent.KEYCODE_A && event.isCtrlPressed()) {
                    setRange(0, length());
                    return true;
                }
                boolean left = keyCode == KeyEvent.KEYCODE_DPAD_LEFT;
                if ((left || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) && !event.isCtrlPressed() && !event.isAltPressed()
                        && getLayout() != null && getText() instanceof Spannable text) {
                    if (getSelectionEnd() < 0) Selection.setSelection(text, 0);
                    if (event.isShiftPressed()) {
                        if (left) Selection.extendLeft(text, getLayout()); else Selection.extendRight(text, getLayout());
                    } else {
                        if (left) Selection.moveLeft(text, getLayout()); else Selection.moveRight(text, getLayout());
                    }
                    setRange(getSelectionStart(), getSelectionEnd());
                    bringPointIntoView(getSelectionEnd());
                    return true;
                }
            }
            return super.onKeyDown(keyCode, event);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (isInTouchMode() || !hasFocus() || !selectable || selectionStart < 0
                    || hasMaskSelection() || getLayout() == null) return;
            Layout layout = getLayout();
            int line = layout.getLineForOffset(selectionStart);
            float x = getCompoundPaddingLeft() + layout.getPrimaryHorizontal(selectionStart);
            caretPaint.setColor(color(Theme.key_dialogTextBlue2));
            canvas.drawRect(x, getTotalPaddingTop() + layout.getLineTop(line), x + dp(1),
                    getTotalPaddingTop() + layout.getLineBottom(line), caretPaint);
        }

        @Override
        public boolean onTextContextMenuItem(int id) {
            return false;
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (Build.VERSION.SDK_INT >= 33) info.setTextSelectable(routeActive && selectable);
            if (routeActive && selectable) {
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_SELECTION);
                info.setTextSelection(getSelectionStart(), getSelectionEnd());
            } else {
                info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_SELECTION);
                info.setTextSelection(-1, -1);
            }
        }

        @Override
        public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (!routeActive || onEdit == null || message < 0) return false;
            if (action == AccessibilityNodeInfo.ACTION_SET_SELECTION) {
                if (!routeActive || !selectable || message < 0 || arguments == null) return false;
                int start = arguments.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, -1);
                int end = arguments.getInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, -1);
                if (start < 0 || end < 0 || start > length() || end > length()) return false;
                setRange(start, end);
                return true;
            }
            if ((action == AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
                    || action == AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY) && selectable && message >= 0) {
                boolean handled = super.performAccessibilityAction(action, arguments);
                if (handled) setRange(getSelectionStart(), getSelectionEnd());
                return handled;
            }
            return super.performAccessibilityAction(action, arguments);
        }
    }
}
