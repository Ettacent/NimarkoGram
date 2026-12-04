/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;

final class QuoteStudioLayout extends LinearLayout {
    interface Actions {
        void back();
        void privacy();
        void undo();
        void primary();
        void save();
        void share();
    }

    final FrameLayout viewport, stage;
    private java.util.function.IntUnaryOperator compactDetail;
    private int resizeStartHeight;
    private int safeTopInset = AndroidUtilities.statusBarHeight;
    private final ValueAnimator detailResize = ValueAnimator.ofFloat(0f, 1f);
    private final boolean canSend, compact;
    private final ImageButton back, undo, privacy, save, share;
    private final TextView previewTitle, editorTitle;
    private final BackDrawable navigationGlyph = new BackDrawable(false);
    private final Track routeTrack = new Track(), undoTrack = new Track(), accentTrack = new Track();
    private final FrameLayout primary;
    private final LinearLayout dock;
    private final TextView sendLabel, doneLabel, cancelLabel, loadingLabel;
    private final View[] primaryFaces;
    private View primaryFace;
    private final Theme.ResourcesProvider colors;
    private boolean editing, canUndoNow, detaching, retiring;
    private float exportAlpha;
    private float lastGlyph = -1f;
    private int lastUndoTint;
    private boolean hasUndoTint;
    private final Runnable feedbackTimeout = this::clearMaskFeedback;
    private int primaryLabel;
    private boolean guardDone, primaryIsExport, primaryActive, exportActionsActive;
    private boolean guardSave, guardShare;

    void setRepeatExportGuard(boolean saveLocked, boolean shareLocked) {
        if (guardSave && !saveLocked) cancelActivation(save);
        if (guardShare && !shareLocked) {
            cancelActivation(share);
            if (!canSend && primaryIsExport) cancelActivation(primary);
        }
        guardSave = saveLocked;
        guardShare = shareLocked;
    }
    private final Runnable unlockAfterDone = this::unlockAfterDone;

    private void unlockAfterDone() {
        guardDone = false;
        if (!retiring && primaryIsExport) {
            cancelActivation(primary);
            primary.setEnabled(primaryActive);
            cancelActivation(save);
            cancelActivation(share);
            save.setEnabled(exportActionsActive && !guardSave);
            share.setEnabled(canSend && exportActionsActive && !guardShare);
        }
    }

    QuoteStudioLayout(Context ctx, Theme.ResourcesProvider colors, boolean canSend, boolean compact, Actions actions) {
        super(ctx);
        this.colors = colors;
        this.canSend = canSend;
        this.compact = compact;
        setOrientation(VERTICAL);
        setLayoutDirection(LocaleController.isRTL ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        float radius = dp(18);
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(color(Theme.key_dialogBackground));
        surface.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        setBackground(surface);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight() + dp(18), radius);
            }
        });
        setClipToOutline(true);

        View handle = new View(ctx);
        handle.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        handle.setBackground(Theme.createRoundRectDrawable(dp(2), color(Theme.key_sheet_scrollUp)));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = dp(8);
        addView(handle, hp);

        LinearLayout bar = row(ctx, 8, 3, 8, 5);
        back = icon(ctx, bar, R.drawable.msg_close, R.string.Close, actions::back);
        cancelActivation(back);
        back.clearColorFilter();
        navigationGlyph.setColor(color(Theme.key_dialogIcon));
        navigationGlyph.setRotatedColor(color(Theme.key_dialogIcon));
        navigationGlyph.setRotation(1f, false);
        back.setImageDrawable(navigationGlyph);
        back.setScaleX(LocaleController.isRTL ? -1f : 1f);
        FrameLayout titles = new FrameLayout(ctx);
        LinearLayout.LayoutParams titleSlot = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        titleSlot.setMarginStart(dp(5));
        bar.addView(titles, titleSlot);
        previewTitle = title(ctx, titles, R.string.NM_QC_Create);
        editorTitle = title(ctx, titles, R.string.NM_Quote_Privacy);
        editorTitle.setVisibility(INVISIBLE);
        undo = icon(ctx, bar, R.drawable.nm_quote_undo, R.string.NM_Quote_Undo, actions::undo);
        undo.setScaleX(LocaleController.isRTL ? -1f : 1f);
        privacy = icon(ctx, bar, R.drawable.nm_quote_privacy, R.string.NM_Quote_Privacy, actions::privacy);
        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        viewport = new FrameLayout(ctx);
        stage = new FrameLayout(ctx);
        detailResize.setDuration(220);
        detailResize.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        detailResize.addUpdateListener(animation -> requestLayout());
        stage.setBackgroundColor(color(Theme.key_dialogBackgroundGray));
        viewport.addView(stage, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(viewport, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        dock = row(ctx, 12, 8, 12, 8);
        save = icon(ctx, dock, R.drawable.msg_gallery, R.string.SaveToGallery, actions::save);
        share = icon(ctx, dock, R.drawable.msg_share, R.string.ShareFile, actions::share);
        primary = new FrameLayout(ctx) {
            @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName(android.widget.Button.class.getName());
            }
        };
        primary.setFocusable(true);
        primary.setMinimumHeight(dp(48));
        primary.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16),
                color(Theme.key_featuredStickers_addButton), color(Theme.key_featuredStickers_addButtonPressed)));
        primary.setOnClickListener(v -> {
            if (!v.isEnabled() || !v.isShown()) return;
            if (editing) {
                guardDone = true;
                removeCallbacks(unlockAfterDone);
                postDelayed(unlockAfterDone, android.view.ViewConfiguration.getDoubleTapTimeout());
            }
            actions.primary();
        });
        LayoutParams pp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
        pp.setMarginStart(dp(8));
        dock.addView(primary, pp);
        sendLabel = actionLabel(ctx, canSend ? R.string.NM_QC_SendHere : R.string.ShareFile);
        doneLabel = actionLabel(ctx, R.string.Done);
        cancelLabel = actionLabel(ctx, R.string.NM_Quote_CancelExport);
        loadingLabel = actionLabel(ctx, R.string.Loading);
        primaryFaces = new View[]{sendLabel, doneLabel, cancelLabel, loadingLabel};
        addView(dock, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        render(false, false, false, false, false, false, false);
    }

    static class ControlRow extends LinearLayout {
        ControlRow(Context context) { super(context); }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (LocaleController.isRTL == (getLayoutDirection() == LAYOUT_DIRECTION_RTL)) return;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() != GONE) child.offsetLeftAndRight(getWidth() - child.getRight() - child.getLeft());
            }
        }
    }

    private LinearLayout row(Context context, int start, int top, int end, int bottom) {
        LinearLayout result = new ControlRow(context);
        result.setBaselineAligned(false);
        result.setGravity(Gravity.CENTER_VERTICAL);
        result.setPaddingRelative(dp(start), dp(top), dp(end), dp(bottom));
        return result;
    }

    private ImageButton icon(Context context, LinearLayout row, int drawable, int description, Runnable click) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(drawable);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setPadding(0, 0, 0, 0);
        button.setColorFilter(color(Theme.key_dialogIcon));
        button.setBackground(Theme.createSelectorDrawable(color(Theme.key_dialogButtonSelector), 1));
        button.setContentDescription(string(description));
        button.setOnClickListener(v -> {
            if (v.isEnabled() && v.isShown()) click.run();
        });
        if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(string(description));
        row.addView(button, new LayoutParams(dp(48), dp(48)));
        return button;
    }

    private TextView title(Context context, FrameLayout slot, int key) {
        TextView title = new TextView(context);
        title.setText(string(key));
        title.setTextColor(color(Theme.key_dialogTextBlack));
        title.setTextSize(18);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        title.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        slot.addView(title, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        return title;
    }

    private TextView actionLabel(Context context, int key) {
        TextView text = new TextView(context);
        text.setText(string(key));
        text.setTextSize(16);
        text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        text.setTextColor(color(Theme.key_featuredStickers_buttonText));
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(8), dp(6), dp(8), dp(6));
        text.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        primary.addView(text, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return text;
    }

    void render(boolean inspector, boolean ready, boolean previewShown, boolean busy,
                boolean showBusyFeedback, boolean cancellable, boolean hasUndo) {
        if (retiring) return;
        if (editing != inspector) {
            cancelActivation(back);
            cancelActivation(undo);
            ContentPageMotion.beginControlResize(dock, primary);
            editing = inspector;
            back.setContentDescription(string(editing ? R.string.Back : R.string.Close));
            if (Build.VERSION.SDK_INT >= 26) back.setTooltipText(back.getContentDescription());
            LayoutParams primaryParams = (LayoutParams) primary.getLayoutParams();
            primaryParams.setMarginStart(editing ? 0 : dp(8));
            primary.setLayoutParams(primaryParams);
        }
        boolean canExportNow = !editing && ready && !busy;
        exportActionsActive = canExportNow;
        exportAlpha = previewShown ? 1f : .46f;
        canUndoNow = hasUndo && !busy;
        if (!editing || !canUndoNow) clearMaskFeedback();
        setAction(undo, R.string.NM_Quote_Undo, hasUndo, canUndoNow);
        setAction(privacy, R.string.NM_Quote_Privacy, !editing, canExportNow);
        editorTitle.setImportantForAccessibility(editing ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
        previewTitle.setImportantForAccessibility(editing ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_YES);
        save.setVisibility(editing ? GONE : VISIBLE);
        enabled(save, canExportNow && !guardDone && !guardSave, exportAlpha);
        share.setVisibility(!editing && canSend ? VISIBLE : GONE);
        enabled(share, canSend && canExportNow && !guardDone && !guardShare, exportAlpha);
        boolean cancelVisible = showBusyFeedback && cancellable;
        int nextLabel = cancelVisible ? R.string.NM_Quote_CancelExport : busy ? R.string.Loading
                : editing ? R.string.Done : canSend ? R.string.NM_QC_SendHere : R.string.ShareFile;
        if (primaryLabel != nextLabel) {
            cancelActivation(primary);
            primaryLabel = nextLabel;
            primary.setContentDescription(string(primaryLabel));
        }
        primaryActive = editing && !busy || canExportNow && (canSend || !guardShare) || cancelVisible;
        primaryIsExport = !editing && !busy;
        enabled(primary, primaryActive && !(primaryIsExport && guardDone), editing ? 1f : exportAlpha);
        showPrimaryFace(showBusyFeedback ? (cancelVisible ? cancelLabel : loadingLabel) : (editing ? doneLabel : sendLabel));
        routeTrack.to(editing ? 1f : 0f, 230);
        undoTrack.to(hasUndo ? 1f : 0f, 160);
        applyChrome();
    }

    private void showPrimaryFace(View next) {
        final boolean animate = !detaching && isAttachedToWindow() && isLaidOut() && ContentPageMotion.enabled();
        if (primaryFace == next && animate) return;
        final boolean changing = primaryFace != null && primaryFace != next;
        primaryFace = next;
        for (View face : primaryFaces) {
            final float target = face == next ? 1f : 0f;
            face.animate().cancel();
            if (!animate || !changing) {
                face.setAlpha(target);
                face.setVisibility(face == next ? VISIBLE : INVISIBLE);
            } else if (face == next || face.getVisibility() == VISIBLE) {
                if (face.getVisibility() != VISIBLE) face.setAlpha(0f);
                face.setVisibility(VISIBLE);
                face.animate().alpha(target)
                        .setDuration(Math.max(40L, Math.round(160f * Math.abs(target - face.getAlpha()))))
                        .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                        .withEndAction(() -> {
                            if (face != primaryFace) face.setVisibility(INVISIBLE);
                        }).start();
            }
        }
    }

    private void settlePrimaryFace() {
        for (View face : primaryFaces) {
            face.animate().cancel();
            face.setAlpha(face == primaryFace ? 1f : 0f);
            face.setVisibility(face == primaryFace ? VISIBLE : INVISIBLE);
        }
    }

    void retirePrimary() {
        if (retiring) return;
        retiring = true;
        removeCallbacks(unlockAfterDone);
        resizeStartHeight = getHeight();
        detailResize.cancel();
        compactDetail = null;
        cancelActivation(primary);
        primary.setEnabled(false);
        settlePrimaryFace();
    }

    void showMaskFeedback() {
        if (!editing || !undo.isEnabled() || !isAttachedToWindow()) return;
        removeCallbacks(feedbackTimeout);
        accentTrack.to(1f, 170);
        int timeout = 2500;
        android.view.accessibility.AccessibilityManager accessibility =
                getContext().getSystemService(android.view.accessibility.AccessibilityManager.class);
        if (accessibility != null) {
            if (accessibility.isEnabled()) announceForAccessibility(string(R.string.NM_SettingsMaskApplied));
            if (Build.VERSION.SDK_INT >= 29) timeout = accessibility.getRecommendedTimeoutMillis(timeout,
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT | android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS);
            else if (accessibility.isTouchExplorationEnabled()) timeout = 5000;
        }
        postDelayed(feedbackTimeout, timeout);
    }

    void clearMaskFeedback() {
        removeCallbacks(feedbackTimeout);
        accentTrack.to(0f, 160);
    }

    private void setAction(ImageButton button, int label, boolean present, boolean active) {
        if (button.isEnabled() && !active) cancelActivation(button);
        button.setEnabled(active);
        button.setClickable(active);
        button.setFocusable(active);
        button.setImportantForAccessibility(present ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
        CharSequence description = present ? string(label) : null;
        if (!android.text.TextUtils.equals(button.getContentDescription(), description)) {
            button.setContentDescription(description);
            if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(description);
        }
    }

    private void applyChrome() {
        float t = routeTrack.value;
        if (lastGlyph != t) {
            lastGlyph = t;
            navigationGlyph.setRotation(1f - t, false);
        }
        float outgoing = 1f - Math.min(1f, t / .50f);
        float incoming = Math.max(0f, (t - .40f) / .60f);
        paintState(previewTitle, !editing, outgoing);
        paintState(editorTitle, editing, incoming);
        paintState(privacy, !editing, (1f - t) * (editing ? 1f : exportAlpha));
        paintState(undo, canUndoNow, undoTrack.value);
        undo.setTranslationX((LocaleController.isRTL ? -1 : 1) * dp(48) * t);
        int tint = androidx.core.graphics.ColorUtils.blendARGB(color(Theme.key_dialogIcon), color(Theme.key_dialogTextBlue2), accentTrack.value);
        if (!hasUndoTint || lastUndoTint != tint) {
            undo.setColorFilter(tint);
            hasUndoTint = true;
            lastUndoTint = tint;
        }
    }

    private static void paintState(View view, boolean destination, float amount) {
        view.setAlpha(amount);
        view.setVisibility(destination || amount > 0f ? VISIBLE : INVISIBLE);
    }

    private final class Track {
        float value, target;
        ValueAnimator owner;

        void to(float next, long duration) {
            boolean animate = !detaching && isLaidOut() && isAttachedToWindow() && ContentPageMotion.enabled();
            if (next == target && (value == next || owner != null && animate)) return;
            cancel();
            target = next;
            if (!animate || value == next) {
                value = next;
                applyChrome();
                return;
            }
            ValueAnimator clock = ValueAnimator.ofFloat(value, next);
            owner = clock;
            clock.setDuration(Math.max(48L, Math.round(duration * Math.abs(value - next))));
            clock.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            clock.addUpdateListener(a -> {
                if (owner == a) {
                    value = (float) a.getAnimatedValue();
                    applyChrome();
                }
            });
            clock.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    if (owner == a) { owner = null; value = next; applyChrome(); }
                }
            });
            clock.start();
        }

        void cancel() {
            if (owner != null) {
                owner.removeAllListeners();
                owner.removeAllUpdateListeners();
                owner.cancel();
                owner = null;
            }
        }

        void finish() { cancel(); value = target; }
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(unlockAfterDone);
        if (guardDone) unlockAfterDone();
        detailResize.cancel();
        detaching = true;
        settlePrimaryFace();
        android.transition.TransitionManager.endTransitions(dock);
        clearMaskFeedback();
        routeTrack.finish();
        undoTrack.finish();
        accentTrack.finish();
        applyChrome();
        super.onDetachedFromWindow();
        detaching = false;
    }

    private static void cancelActivation(View view) {
        view.cancelPendingInputEvents();
        view.setPressed(false);
        CommandPress press = new CommandPress();
        view.setOnKeyListener(press);
        view.setOnTouchListener(press);
        view.setOnFocusChangeListener(press);
    }

    private static final class CommandPress implements View.OnKeyListener, View.OnTouchListener, View.OnFocusChangeListener {
        private int heldKey = KeyEvent.KEYCODE_UNKNOWN;
        private int heldDeviceId;
        private long heldDownTime;
        private boolean touching;

        @Override public void onFocusChange(View view, boolean hasFocus) {
            if (!hasFocus) heldKey = KeyEvent.KEYCODE_UNKNOWN;
        }

        @Override public boolean onKey(View view, int code, KeyEvent event) {
            if (code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER
                    && code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_SPACE) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                if (heldKey != KeyEvent.KEYCODE_UNKNOWN && view.isPressed()) return true;
                heldKey = code;
                heldDeviceId = event.getDeviceId();
                heldDownTime = event.getDownTime();
            } else if (code != heldKey || event.getDeviceId() != heldDeviceId || event.getDownTime() < heldDownTime) {
                return true;
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                heldKey = KeyEvent.KEYCODE_UNKNOWN;
            }
            return false;
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) touching = true;
            if (!touching) return true;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touching = false;
            return false;
        }
    }

    private static void enabled(View view, boolean active, float alpha) {
        if (view.isEnabled() && !active) cancelActivation(view);
        view.setEnabled(active);
        view.setAlpha(alpha);
    }

    void setCompactDetail(java.util.function.IntUnaryOperator reading) {
        if (retiring || compactDetail == reading) return;
        compactDetail = reading;
        detailResize.cancel();
        if (!detaching && isAttachedToWindow() && isLaidOut() && isShown() && ContentPageMotion.enabled()) {
            resizeStartHeight = getHeight();
            detailResize.start();
        }
        requestLayout();
    }

    void setSafeTopInset(int inset) {
        if (safeTopInset == inset) return;
        safeTopInset = inset;
        requestLayout();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (retiring && resizeStartHeight > 0) {
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(resolveSize(resizeStartHeight, heightSpec), MeasureSpec.EXACTLY));
            return;
        }
        int available = MeasureSpec.getSize(heightSpec);
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) {
            available = getResources().getDisplayMetrics().heightPixels;
        }
        int target = available;
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY && available > dp(480)) {
            int baseline = compact ? Math.min(dp(520), Math.max(dp(360), Math.round(available * .55f)))
                    : Math.min(dp(720), Math.max(dp(440), Math.round(available * .74f)));
            float growth = Math.max(0f, Math.min(1f, getResources().getConfiguration().fontScale - 1f));
            int roomy = Math.max(baseline, Math.min(dp(860), Math.round(available * .92f)));
            target = baseline + Math.round((roomy - baseline) * growth);
        }
        final int limit = MeasureSpec.getMode(heightSpec) == MeasureSpec.EXACTLY ? available
                : Math.min(Math.max(0, available - safeTopInset), target);
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY && compactDetail != null) {
            int chrome = getPaddingTop() + getPaddingBottom();
            final int heightLimit = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                LayoutParams params = (LayoutParams) child.getLayoutParams();
                chrome += params.topMargin + params.bottomMargin;
                if (child == viewport) continue;
                measureChildWithMargins(child, widthSpec, 0, heightLimit, 0);
                chrome += child.getMeasuredHeight();
            }
            final int pageWidth = Math.max(0, MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight());
            target = Math.min(limit, chrome + compactDetail.applyAsInt(pageWidth));
        }
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY && detailResize.isStarted()) {
            int start = Math.min(limit, resizeStartHeight);
            target = start + Math.round((target - start) * detailResize.getAnimatedFraction());
        }
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(Math.min(limit, target), MeasureSpec.EXACTLY));
    }

    private int color(int key) { return Theme.getColor(key, colors); }
    private static String string(int key) { return LocaleController.getString(key); }
    private static int dp(float value) { return AndroidUtilities.dp(value); }
}
