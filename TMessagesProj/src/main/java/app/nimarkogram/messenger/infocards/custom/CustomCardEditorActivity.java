/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.BidiFormatter;
import android.text.Editable;
import android.text.InputType;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.RoundedCorner;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.fragment.app.FragmentActivity;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedLinearLayout;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.LaunchActivity;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.infocards.InfoCardBackPhysics;
import app.nimarkogram.messenger.infocards.InfoCardBackSwipe;
import app.nimarkogram.messenger.infocards.InfoCardRegistry;
import app.nimarkogram.messenger.infocards.preferences.InfoCardsPreferencesActivity;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import app.nimarkogram.messenger.notifications.NotificationInlinePanel;
import app.nimarkogram.messenger.notifications.NotificationListGlassSource;
import app.nimarkogram.messenger.utils.ui.ModernOptionsSheet;
import app.nimarkogram.messenger.utils.ui.RowPressFeedback;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

public class CustomCardEditorActivity extends BaseFragment {
    private enum Page {
        MAIN(R.string.NM_CARDS_EditorEdit),
        SOURCE(R.string.NM_CARDS_EditorSource),
        UNIT(R.string.NM_SettingsUnit),
        RULE(R.string.NM_SettingsMatchingRule);

        final int title;

        Page(int title) {
            this.title = title;
        }
    }

    private static final int[] PALETTE_NAMES = {
            R.string.NM_CARDS_EditorBlue, R.string.NM_CARDS_EditorTeal,
            R.string.NM_CARDS_EditorGreen, R.string.NM_CARDS_EditorAmber,
            R.string.NM_CARDS_EditorViolet
    };
    private static final int TEXT = Theme.key_windowBackgroundWhiteBlackText;
    private static final int HINT = Theme.key_windowBackgroundWhiteGrayText2;
    private static final int ACCENT = Theme.key_windowBackgroundWhiteBlueHeader;
    private static final int SURFACE = Theme.key_windowBackgroundWhite;
    private static final int BACKGROUND = Theme.key_windowBackgroundGray;
    private static final int DANGER = Theme.key_text_RedRegular;

    private final int id;
    private FragmentActivity draftHost;
    private int draftAccount, quickInfoGuid;
    private long draftUid, draftSession;
    private float draftFontScale;
    private boolean stableAtPause;
    private CardDraftHandoff.Draft initialDraft;
    private final CardEditorState state = new CardEditorState();
    private UserCard original;
    private int palette;
    private int matchPalette;
    private boolean replacingFields;
    private boolean matchingExample;
    private boolean closing;
    private boolean writing, destroyed;
    private final java.util.ArrayList<View> writeLocked = new java.util.ArrayList<>();
    private CardSource.Handle testHandle;

    private Page page = Page.MAIN;
    private Page returnFocusPage;
    private boolean returnKeyboardFocus, returnAccessibilityFocus;
    private final int[] pageOffsets = new int[Page.values().length];
    private final LinearLayout[] pages = new LinearLayout[Page.values().length];
    private EditorLayout layout;
    private LinearLayout toolbar;
    private ToolbarTitle toolbarTitle;
    private ImageButton saveButton;
    private ProgressBar saveProgress;
    private ControlFade savingFade, retryFade;
    private ScrollView scroll;
    private InlineEditText titleField, urlField, pathField, suffixField, matchField;
    private InlineEditText[] fields;
    private FieldFocus retainedFocus;
    private Page retainedLauncher;
    private FieldFocus writeFocus;
    private RuntimeException pendingWriteError;
    private final Runnable retryWriteError = this::reportWriteError;
    private FrameLayout testRow;
    private LinearLayout mainSource, sourceFields;
    private SummaryValue sourceSummary, unitSummary, ruleSummary;
    private PaletteSummary paletteSummary, matchPaletteSummary;
    private final ValueAnimator paletteMotion = ValueAnimator.ofFloat(0f, 1f);
    private TestButton testButton;
    private ImageButton retryButton;
    private MatchPreviewSwitch sampleMode;
    private LinearLayout previewStrip;
    private FrameLayout sampleSlot;
    private SampleValue sampleValue;
    private int samplePalette = -1, sampleIcon;

    private static final class FieldFocus {
        final int index, start, end;

        FieldFocus(int index, EditTextBoldCursor field) {
            this.index = index;
            start = field.getSelectionStart();
            end = field.getSelectionEnd();
        }
    }

    public CustomCardEditorActivity(int id) {
        this.id = id;
    }

    public static CustomCardEditorActivity fromQuickInfo(BaseFragment caller) {
        return fromQuickInfo(caller, null);
    }

    public static CustomCardEditorActivity fromQuickInfo(BaseFragment caller, IntConsumer rejected) {
        Activity activity = caller == null ? null : caller.getParentActivity();
        if (!(activity instanceof FragmentActivity)) return null;
        FragmentActivity host = (FragmentActivity) activity;
        int account = caller.getCurrentAccount();
        if (host.isDestroyed() || host.isFinishing() || host.isChangingConfigurations()
                || !(caller instanceof InfoCardsPreferencesActivity) || caller.isPaused()
                || caller.isRemovingFromStack() || caller.isFinished || !caller.isLastFragment()
                || caller.getFragmentView() == null || !caller.getFragmentView().isAttachedToWindow()
                || !caller.getFragmentView().isShown() || caller.getVisibleDialog() != null
                || caller.hasShownSheet() || !stableNavigation(caller.getParentLayout())
                || account != UserConfig.selectedAccount || !UserConfig.isValidAccount(account)
                || draftLocked()) {
            CardDraftHandoff.clear(host);
            return null;
        }
        long uid = UserConfig.getInstance(account).getClientUserId();
        long session = InAppNotifications.session(account);
        if (!InAppNotifications.isCurrent(account, uid, session)) {
            CardDraftHandoff.clear(host);
            return null;
        }
        if (InfoCardRegistry.isCustomStoreUnavailable()) {
            if (rejected != null) rejected.accept(R.string.NM_CARDS_EditorStorageError);
            return null;
        }
        try {
            if (UserCards.isAtCapacity()) {
                if (rejected != null) rejected.accept(R.string.NM_CARDS_EditorLimitError);
                return null;
            }
        } catch (UserCards.StorageException unavailable) {
            if (rejected != null) rejected.accept(R.string.NM_CARDS_EditorStorageError);
            return null;
        }
        CustomCardEditorActivity editor = new CustomCardEditorActivity(0);
        editor.setCurrentAccount(account);
        INavigationLayout pane = caller.getParentLayout();
        if (AndroidUtilities.isTablet() || pane.isLayersLayout() || pane.isRightLayout()
                || host instanceof LaunchActivity && ((LaunchActivity) host).getActionBarLayout() != pane) {
            CardDraftHandoff.clear(host);
            return editor;
        }
        editor.draftHost = host;
        editor.quickInfoGuid = caller.getClassGuid();
        editor.draftAccount = account;
        editor.draftUid = uid;
        editor.draftSession = session;
        editor.draftFontScale = host.getResources().getConfiguration().fontScale;
        editor.initialDraft = CardDraftHandoff.take(host, account, uid, session, editor.draftFontScale);
        return editor;
    }

    private static boolean stableNavigation(INavigationLayout pane) {
        return pane != null && pane.canRebuildFragmentViewsNow()
                && !pane.isInPreviewMode() && !pane.isInPassivePreviewMode() && !pane.isInBubbleMode();
    }

    private static boolean draftLocked() {
        return SharedConfig.appLocked || SharedConfig.isWaitingForPasscodeEnter || AndroidUtilities.needShowPasscode();
    }

    private boolean currentDraftOwner() {
        return currentAccount == draftAccount && UserConfig.selectedAccount == draftAccount
                && !draftLocked()
                && InAppNotifications.isCurrent(draftAccount, draftUid, draftSession);
    }

    private boolean sameQuickInfo(BaseFragment source) {
        return source instanceof InfoCardsPreferencesActivity && source.getClassGuid() == quickInfoGuid
                && source.getCurrentAccount() == draftAccount;
    }

    @Override
    public boolean onFragmentCreate() {
        if (!super.onFragmentCreate() || draftHost != null && !currentDraftOwner()) {
            return false;
        }
        try {
            original = id == 0 ? new UserCard(0, "", "", "", "", 0, "", 0) : UserCards.get(id);
        } catch (IllegalStateException e) {
            original = null;
        }
        return true;
    }

    @Override
    public ActionBar createActionBar(Context context) {
        ActionBar bar = super.createActionBar(context);
        bar.setAddToContainer(false);
        return bar;
    }

    @Override
    public AnimatedLinearLayout getInAppNotificationPanel() {
        if (layout == null || layout != fragmentView || isPaused() || closing || destroyed
                || !layout.isAttachedToWindow() || !layout.isShown() || !(layout.getParent() instanceof FrameLayout)) return null;
        FrameLayout host = (FrameLayout) layout.getParent();
        if (notificationInlinePanel == null || notificationInlinePanel.getParent() != host) {
            releaseInAppNotificationPanel();
            notificationInlinePanel = new NotificationInlinePanel(this, host)
                    .withOverlayPositionListener(this::positionNotification);
        }
        return notificationInlinePanel;
    }

    private void positionNotification(int anchor) {
        if (anchor < 0 || notificationInlinePanel == null) return;
        int top = Math.round(layout.getY());
        int toolbarBottom = top + toolbar.getBottom();
        int latestTop = top + layout.getHeight() - (int) Math.ceil(notificationInlinePanel.getAnimatedHeightWithPadding());
        int desired = Math.max(top, Math.min(toolbarBottom, latestTop));
        notificationInlinePanel.offsetTopAndBottom(desired - Math.round(notificationInlinePanel.getY()));
    }

    @Override
    public void onRemoveFromParent() {
        releaseInAppNotificationPanel();
        super.onRemoveFromParent();
    }

    @Override
    protected void releaseInAppNotificationPanel() {
        if (layout != null) layout.notificationGlass = null;
        super.releaseInAppNotificationPanel();
    }

    @Override
    public BlurredBackgroundDrawableViewFactory getNotificationGlassFactory() {
        if (Build.VERSION.SDK_INT < 31 || layout == null || layout != fragmentView || notificationInlinePanel == null
                || !notificationInlinePanel.isAttachedToWindow() || layout.getParent() != notificationInlinePanel.getParent()
                || !SharedConfig.chatBlurEnabled()) return null;
        if (layout.notificationGlass == null) {
            layout.notificationGlass = new NotificationListGlassSource((FrameLayout) layout.getParent(), new View[]{layout});
        }
        return layout.notificationGlass.update(notificationInlinePanel, getResourceProvider());
    }

    @Override
    public View createView(Context context) {
        UserCard draft = titleField == null ? original : readDraft();
        if (initialDraft != null) {
            if (titleField == null && getParentActivity() == draftHost && currentDraftOwner()
                    && sameQuickInfo(parentLayout.getLastFragment())) {
                page = Page.valueOf(initialDraft.page);
                draft = initialDraft.raw;
            }
            initialDraft = null;
        }
        InlineEditText[] previousFields = fields;
        FieldFocus focus = currentFieldFocus();
        if (focus == null) {
            focus = retainedFocus;
        }
        retainedFocus = null;
        Page launcherFocus = fragmentView == null ? retainedLauncher : focusedLauncher();
        retainedLauncher = null;
        if (scroll != null) {
            layout.finishPageMotion();
            finishEditorMotion();
            pageOffsets[page.ordinal()] = layout.scrollPosition();
        }

        EditorLayout root = new EditorLayout(context);
        root.setSaveFromParentEnabled(false);
        layout = root;
        root.setLayoutDirection(direction());
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        ThemeBind.backgroundColor(root, BACKGROUND, getResourceProvider());
        setHasOwnBackground(true);
        fragmentView = root;
        writeLocked.clear();
        createToolbar(root);

        scroll = new ScrollView(context) {
            @Override protected void dispatchDraw(Canvas canvas) {
                if (root.panelPage == null) {
                    super.dispatchDraw(canvas);
                } else {
                    int save = canvas.save();
                    canvas.translate(0, getScrollY() - root.panelScroll);
                    root.drawPanelBody(canvas);
                    canvas.restoreToCount(save);
                }
            }

            @Override protected int computeVerticalScrollRange() {
                return root.panelPage == null ? super.computeVerticalScrollRange() : root.panelRange;
            }

            @Override protected int computeVerticalScrollOffset() {
                return root.panelPage == null ? super.computeVerticalScrollOffset() : root.panelScroll;
            }
        };
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        LinearLayout body = column(context);
        body.setPaddingRelative(0, 0, 0, dp(16));
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (draft == null) {
            TextView missing = addText(body, R.string.NM_CARDS_EditorMissing, 16, TEXT, 16);
            missing.setPaddingRelative(dp(16), 0, dp(16), 0);
            return root;
        }

        createPreview(body);
        SourcePageHost pageHost = root.pageHost;
        add(body, pageHost, 0);
        LinearLayout main = editorPage(pageHost, Page.MAIN);
        LinearLayout name = section(main, 0);
        titleField = field(name, R.string.NM_CARDS_EditorTitle, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, false);

        mainSource = section(main, R.string.NM_SettingsData);
        sourceSummary = summaryRow(mainSource, R.string.NM_CARDS_EditorSource, false, () -> openPage(Page.SOURCE));
        sourceSummary.setTextDirection(View.TEXT_DIRECTION_LTR);
        sourceSummary.setMaxLines(3);
        sourceSummary.setEllipsize(TextUtils.TruncateAt.END);
        ((LinearLayout.LayoutParams) sourceSummary.getLayoutParams()).weight = 1.5f;
        createTestControl(mainSource);

        LinearLayout appearance = section(main, R.string.NM_CARDS_EditorAppearance);
        paletteSummary = paletteRow(appearance, R.string.NM_CARDS_EditorPalette, false);
        unitSummary = summaryRow(appearance, R.string.NM_SettingsUnit, true, () -> openPage(Page.UNIT));
        ruleSummary = summaryRow(appearance, R.string.NM_SettingsMatchingRule, true, () -> openPage(Page.RULE));

        TextView template = summaryRow(section(main, 0), R.string.NM_SettingsTemplate, false, this::showTemplateOptions);
        template.setText(getString(R.string.NM_SettingsTemplateOptions));
        if (id != 0) {
            Button delete = button(context, R.string.NM_CARDS_EditorDelete, DANGER, SURFACE);
            delete.setGravity(editorGravity(Gravity.START | Gravity.CENTER_VERTICAL));
            delete.setPaddingRelative(dp(20), dp(8), dp(20), dp(8));
            delete.setOnClickListener(v -> confirmDelete());
            add(section(main, 0), delete, 0);
        }

        sourceFields = section(editorPage(pageHost, Page.SOURCE), 0);
        urlField = field(sourceFields, R.string.NM_CARDS_EditorUrl, InputType.TYPE_TEXT_VARIATION_URI, true);
        pathField = field(sourceFields, R.string.NM_CARDS_EditorPath, InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, true);
        pathField.addCaption(0, R.string.NM_CARDS_EditorPathHelp);

        suffixField = field(section(editorPage(pageHost, Page.UNIT), 0), R.string.NM_CARDS_EditorSuffix, 0, false);

        LinearLayout rule = section(editorPage(pageHost, Page.RULE), 0);
        matchField = field(rule, R.string.NM_CARDS_EditorMatch, 0, false);
        sectionNote(rule, R.string.NM_CARDS_EditorMatchHelp, 6, 12);
        matchPaletteSummary = paletteRow(rule, R.string.NM_CARDS_EditorMatchPalette, true);
        createMatchPreviewControl(rule);
        fields = new InlineEditText[]{titleField, urlField, pathField, suffixField, matchField};
        nextField(urlField, pathField);

        root.setEditorContent(toolbar, toolbarTitle, scroll, body, previewStrip);
        applyDraft(draft, false);
        if (previousFields != null) {
            for (int i = 0; i < fields.length; i++) {
                fields[i].setInlineError(previousFields[i].inlineError);
            }
        }
        showPage();
        if (focus != null) {
            restoreFieldFocus(focus);
        } else {
            root.pendingLauncher = launcherFocus;
        }
        renderTest(PreviewChange.BIND);
        if (writing) {
            renderSaving();
            lockInputs(root);
        }
        return root;
    }

    private LinearLayout editorPage(FrameLayout host, Page page) {
        LinearLayout content = column(host.getContext());
        pages[page.ordinal()] = content;
        host.addView(content, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return content;
    }

    private void openPage(Page target) {
        if (target == page || writing || closing) {
            return;
        }
        layout.cancelSystemBack();
        if (layout.pageHost.interactive) {
            if (target == Page.MAIN) {
                layout.pageHost.completeDrag(true);
                return;
            }
            layout.pageHost.cancel();
        }
        Page previousPage = page;
        if (previousPage == Page.MAIN) {
            View launcher = pageLauncher(target);
            returnKeyboardFocus = launcher != null && launcher.hasFocus() && !launcher.isInTouchMode();
            returnAccessibilityFocus = launcher != null && launcher.isAccessibilityFocused();
            returnFocusPage = returnKeyboardFocus || returnAccessibilityFocus ? target : null;
        }
        boolean sourcePair = (previousPage == Page.MAIN && target == Page.SOURCE)
                || (previousPage == Page.SOURCE && target == Page.MAIN);
        layout.stopFormMotion();
        if (!sourcePair) layout.pageHost.finish(false);
        pageOffsets[page.ordinal()] = layout.scrollPosition();
        hideKeyboard();
        layout.requestFocus();
        page = target;
        if (sourcePair && layout.pageHost.prepare(previousPage)) {
            showPage();
            toolbarTitle.setPage(target, true);
            layout.pageHost.start();
        } else {
            layout.pageHost.finish(true);
            showPage();
            if (sourcePair) toolbarTitle.setPage(target, false);
            else layout.enterAfterLayout(target, pages[target.ordinal()]);
        }
        if (target == Page.MAIN) restoreLauncher(previousPage);
    }

    private void restoreLauncher(Page previousPage) {
        View launcher = returnFocusPage == previousPage ? pageLauncher(previousPage) : null;
        if (launcher != null && launcher.isShown()) {
            if (returnKeyboardFocus && !launcher.isInTouchMode()) launcher.requestFocus();
            if (returnAccessibilityFocus) launcher.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        }
        returnFocusPage = null;
    }

    private View pageLauncher(Page child) {
        TextView summary = child == Page.SOURCE ? sourceSummary
                : child == Page.UNIT ? unitSummary : child == Page.RULE ? ruleSummary : null;
        return summary != null && summary.getParent() instanceof View ? (View) summary.getParent() : null;
    }

    private boolean canRestoreLauncher() {
        return page == Page.MAIN && !writing && !closing && !destroyed && getVisibleDialog() == null;
    }

    private Page focusedLauncher() {
        if (!canRestoreLauncher() || fragmentView.isInTouchMode()) return null;
        View focused = fragmentView.findFocus();
        if (focused != null) {
            for (Page child : Page.values()) {
                if (focused == pageLauncher(child)) return child;
            }
        }
        return null;
    }

    private void showPage() {
        for (Page option : Page.values()) {
            final ViewGroup form = pages[option.ordinal()];
            final boolean current = page == option;
            boolean behind = layout.pageHost.active && (option == Page.MAIN || option == Page.SOURCE);
            form.setDescendantFocusability(current ? ViewGroup.FOCUS_BEFORE_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            form.setVisibility(current ? View.VISIBLE : behind ? View.INVISIBLE : View.GONE);
        }
        LinearLayout testParent = page == Page.SOURCE ? sourceFields : mainSource;
        if (testRow.getParent() != testParent) {
            LinearLayout old = (LinearLayout) testRow.getParent();
            old.removeView(testRow);
            if (layout.pageHost.active) layout.pageHost.keepTestRowVisible(old);
            add(testParent, testRow, 0);
        }
        layout.restoreScroll(pageOffsets[page.ordinal()]);
    }

    private FieldFocus currentFieldFocus() {
        if (fields != null) {
            for (int i = 0; i < fields.length; i++) {
                if (fields[i].isFocused()) {
                    return new FieldFocus(i, fields[i]);
                }
            }
        }
        return null;
    }

    private void restoreFieldFocus(FieldFocus focus) {
        if (focus == null) {
            return;
        }
        EditTextBoldCursor field = fields[focus.index];
        if (field.requestFocus() && focus.start >= 0 && focus.end >= 0) {
            field.setSelection(Math.min(focus.start, field.length()), Math.min(focus.end, field.length()));
        }
    }

    private void createToolbar(EditorLayout root) {
        Context context = root.getContext();
        toolbar = new EditorRow(context) {
            @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
                if (root.panelPage != null && child == root.toolbarTitle) {
                    int save = canvas.save();
                    canvas.translate(child.getLeft(), child.getTop());
                    root.toolbarTitle.drawPanelTitle(canvas, root.panelPage);
                    canvas.restoreToCount(save);
                    return false;
                }
                return super.drawChild(canvas, child, drawingTime);
            }
        };
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBaselineAligned(false);
        add(root, toolbar, 0);
        updateStatusInset();

        ImageButton back = toolbarButton(context, R.drawable.ic_ab_back, R.string.Back, TEXT);
        back.setScaleX(LocaleController.isRTL ? -1 : 1);
        back.setOnClickListener(v -> {
            if (onBackPressed(true)) {
                closeEditor();
            }
        });
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        setEditorMargins(backParams, dp(4), 0);
        toolbar.addView(back, backParams);

        toolbarTitle = new ToolbarTitle(context, root.pageMotion, page, id == 0);
        ThemeBind.textColor(toolbarTitle, TEXT, getResourceProvider());
        toolbar.addView(toolbarTitle, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        FrameLayout saveSlot = new FrameLayout(context);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        setEditorMargins(saveParams, 0, dp(4));
        toolbar.addView(saveSlot, saveParams);
        saveButton = toolbarButton(context, R.drawable.ic_ab_done, R.string.NM_CARDS_EditorSave, ACCENT);
        saveButton.setOnClickListener(v -> save());
        saveSlot.addView(saveButton, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        saveSlot.setVisibility(original == null ? View.INVISIBLE : View.VISIBLE);

        saveProgress = new ProgressBar(context);
        ThemeBind.custom(saveProgress, ACCENT, ACCENT, getResourceProvider(),
                bar -> bar.getIndeterminateTintList().getDefaultColor(),
                (bar, color) -> bar.setIndeterminateTintList(ColorStateList.valueOf(color)));
        saveProgress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        saveProgress.setVisibility(View.INVISIBLE);
        saveSlot.addView(saveProgress, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        ImageButton check = saveButton;
        ProgressBar progress = saveProgress;
        savingFade = new ControlFade(saveSlot, amount -> {
            check.setImageAlpha(Math.round(255 * (1f - amount)));
            progress.setAlpha(amount);
            progress.setVisibility(amount > 0f || writing ? View.VISIBLE : View.INVISIBLE);
        });
    }

    private ImageButton toolbarButton(Context context, int icon, int label, int tint) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(icon);
        button.setScaleType(ImageButton.ScaleType.CENTER);
        button.setContentDescription(getString(label));
        int ripple = Theme.key_listSelector;
        ThemeBind.selectorBackground(button, Theme.createSelectorDrawable(getThemedColor(ripple)),
                null, ThemeBind.of(ripple), getResourceProvider());
        ThemeBind.colorFilter(button, tint, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        return button;
    }

    private void renderSaving() {
        savingFade.setShown(writing);
        if (Build.VERSION.SDK_INT >= 30) {
            saveButton.setStateDescription(writing ? getString(R.string.Loading) : null);
        } else {
            saveButton.setContentDescription(getString(writing ? R.string.Loading : R.string.NM_CARDS_EditorSave));
        }
    }

    private void updateStatusInset() {
        if (toolbar != null) {
            int inset = actionBar != null && actionBar.getOccupyStatusBar()
                    && (parentLayout == null || !parentLayout.isLayersLayout()) ? AndroidUtilities.statusBarHeight : 0;
            toolbar.setPaddingRelative(0, inset, 0, 0);
            toolbar.setMinimumHeight(dp(56) + inset);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        if (layout != null) {
            layout.cancelBackTracking();
            layout.pageHost.cancel();
        }
        super.onConfigurationChanged(configuration);
        updateStatusInset();
        if (layout != null) {
            layout.requestLayout();
        }
    }

    @Override
    public boolean isLightStatusBar() {
        return ColorUtils.calculateLuminance(getThemedColor(BACKGROUND)) > .7f;
    }

    @Override
    public void clearViews() {
        if (layout != null) layout.finishPageMotion();
        if (fragmentView != null) retainedLauncher = focusedLauncher();
        retainedFocus = currentFieldFocus();
        finishEditorMotion();
        dismissCurrentDialog();
        super.clearViews();
    }

    private void createPreview(LinearLayout body) {
        Context context = body.getContext();
        previewStrip = column(context);
        previewStrip.setPaddingRelative(dp(12), dp(4), dp(12), 0);
        add(body, previewStrip, 0);

        TextView heading = addText(previewStrip, R.string.NM_SettingsChatSample, 13, HINT, 0);
        heading.setPaddingRelative(dp(8), 0, dp(8), dp(4));
        markHeading(heading);

        LinearLayout row = new EditorRow(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        row.setMinimumHeight(dp(48));
        setEditorPadding(row, dp(14), dp(5), dp(8), dp(5));
        fill(row, SURFACE, 28);
        add(previewStrip, row, 0);

        TextView hint = text(context, 15, HINT);
        hint.setText(getString(R.string.NM_SettingsChatSearch));
        Drawable search = sizedIcon(hint, R.drawable.msg_search, 18);
        ThemeBind.drawableColorFilter(hint, search, Theme.key_windowBackgroundWhiteGrayIcon,
                getResourceProvider(), PorterDuff.Mode.SRC_IN);
        setEditorStartDrawable(hint, search);
        hint.setCompoundDrawablePadding(dp(8));
        hint.setMaxLines(2);
        hint.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        setEditorMargins(hintParams, 0, dp(8));
        row.addView(hint, hintParams);

        sampleSlot = new FrameLayout(context);
        sampleSlot.setMinimumHeight(dp(28));
        row.addView(sampleSlot, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        sampleValue = new SampleValue(context);
        sampleValue.setTextSize(14);
        sampleValue.setGravity(editorGravity(Gravity.START | Gravity.CENTER_VERTICAL));
        sampleValue.setTextColor(Color.WHITE);
        sampleValue.setTypeface(AndroidUtilities.bold());
        sampleValue.setFontFeatureSettings("tnum");
        sampleValue.setMinimumHeight(dp(28));
        sampleValue.setPaddingRelative(dp(9), dp(3), dp(9), dp(3));
        sampleValue.setCompoundDrawablePadding(dp(4));
        singleLine(sampleValue);
        sampleValue.setHorizontallyScrolling(false);
        sampleSlot.addView(sampleValue, new FrameLayout.LayoutParams(
                WRAP_CONTENT, WRAP_CONTENT, editorGravity(Gravity.END | Gravity.CENTER_VERTICAL)));
        samplePalette = -1;
        sampleIcon = 0;
    }

    private enum PreviewChange { BIND, RESET, STATE, APPEAR, DELETE, PALETTE }

    private static boolean canAnimate(View view) {
        return view.isAttachedToWindow() && view.isShown()
                && view.getWindowVisibility() == View.VISIBLE && ContentPageMotion.enabled();
    }

    private interface FadeFrame {
        void apply(float fraction);
    }

    private static final class EditorFade {
        private final ValueAnimator clock = ValueAnimator.ofFloat(0f, 1f);
        private final FadeFrame draw;

        EditorFade(View owner, FadeFrame draw) {
            this.draw = draw;
            clock.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            clock.addUpdateListener(a -> {
                if (canAnimate(owner)) draw.apply(a.getAnimatedFraction());
                else finish();
            });
        }

        void start(long duration) {
            draw.apply(0f);
            clock.setDuration(duration);
            clock.start();
        }

        void cancel() {
            clock.cancel();
        }

        void finish() {
            cancel();
            draw.apply(1f);
        }
    }

    private static final class ControlFade {
        private final View owner;
        private final EditorFade fade;
        private float start, amount, target;

        ControlFade(View owner, FadeFrame render) {
            this.owner = owner;
            fade = new EditorFade(owner, f -> {
                amount = AndroidUtilities.lerp(start, target, f);
                render.apply(amount);
            });
        }

        void setShown(boolean shown) {
            float end = shown ? 1f : 0f;
            if (end == target && canAnimate(owner)) return;
            fade.cancel();
            start = amount;
            target = end;
            if (start == target || !owner.isLaidOut() || !canAnimate(owner)) {
                fade.finish();
            } else {
                fade.start(Math.max(80, Math.round(180 * Math.abs(target - start))));
            }
        }

        void finish() {
            fade.finish();
        }
    }

    private static final class TextFade {
        private final TextView view;
        private final Consumer<Canvas> drawText;
        private final EditorFade fade;
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final boolean resize;
        private Bitmap previous, spare;
        private float progress = 1f, paintedProgress = 1f;
        private boolean drewText;

        TextFade(TextView view, Consumer<Canvas> drawText, boolean resize) {
            this.view = view;
            this.drawText = drawText;
            this.resize = resize;
            fade = new EditorFade(view, f -> {
                if (progress == f) return;
                progress = f;
                if (resize) view.requestLayout();
                view.invalidate();
            });
        }

        void bind(CharSequence text, Runnable colors) {
            if (TextUtils.equals(text, view.getText())) {
                if (colors != null) colors.run();
                if (!canAnimate(view)) finish();
                return;
            }
            boolean animate = canAnimate(view) && capture();
            fade.cancel();
            view.setText(text);
            if (colors != null) colors.run();
            drewText = false;
            if (animate) fade.start(180);
            else finish();
        }

        private boolean capture() {
            int w = view.getWidth(), h = view.getHeight();
            if (w <= 0 || h <= 0 || (long) w * h > 512 * 1024) return false;
            if (!drewText) return progress < 1f && previous != null && previous.getWidth() == w;
            if (spare == null || spare.getWidth() != w || spare.getHeight() != h) {
                spare = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                spare.setDensity(view.getResources().getDisplayMetrics().densityDpi);
            }
            spare.eraseColor(Color.TRANSPARENT);
            paint(new Canvas(spare), paintedProgress);
            Bitmap old = previous;
            previous = spare;
            spare = old;
            return true;
        }

        int height(int measured) {
            return previous != null && progress < 1f
                    ? Math.round(AndroidUtilities.lerp(previous.getHeight(), measured, progress)) : measured;
        }

        void draw(Canvas canvas) {
            if (progress < 1f && (previous.getWidth() != view.getWidth() || !ContentPageMotion.enabled())) finish();
            paint(canvas, progress);
            drewText = true;
            paintedProgress = progress;
        }

        private void paint(Canvas canvas, float fraction) {
            if (fraction < 1f && previous != null) {
                float travel = dp(4);
                float y = (view.getHeight() - previous.getHeight()) / 2f;
                ink.setAlpha(Math.round(255 * Math.max(0f, 1f - 1.5f * fraction)));
                canvas.drawBitmap(previous, 0, y - travel * fraction, ink);
                if (fraction == 0f) return;
                int alpha = Math.round(255 * Math.min(1f, 1.2f * fraction));
                int save = canvas.saveLayerAlpha(0, 0, view.getWidth(), view.getHeight(), alpha);
                canvas.translate(0, travel * (1f - fraction));
                drawText.accept(canvas);
                canvas.restoreToCount(save);
            } else {
                drawText.accept(canvas);
            }
        }

        void finish() {
            fade.finish();
            previous = spare = null;
            if (paintedProgress < 1f) drewText = false;
        }
    }

    private void finishEditorMotion() {
        if (savingFade != null) savingFade.finish();
        if (retryFade != null) retryFade.finish();
        if (testButton != null) testButton.labelFade.finish();
        if (sourceSummary != null) {
            sourceSummary.fade.finish();
            unitSummary.fade.finish();
            ruleSummary.fade.finish();
        }
        if (sampleMode != null) sampleMode.availabilityFade.finish();
        if (sampleValue != null) sampleValue.resetMotion();
        if (titleField != null && titleField.importFade != null) titleField.importFade.finish();
    }

    private final class SampleValue extends TextView {
        private final ValueAnimator motion = ValueAnimator.ofFloat(0f, 1f);
        private int startWidth, targetWidth, paintedWidth, snapshotWidth;
        private Bitmap snapshot, spare;
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path pillClip = new Path();
        private final Rect pixels = new Rect(), destination = new Rect();
        private boolean prepared, drewTarget, requireFreshDraw;
        private PreviewChange change;
        private float progress = 1f, lastDrawnProgress = 1f;

        SampleValue(Context context) {
            super(context);
            motion.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            motion.addUpdateListener(a -> {
                if (!canAnimate()) {
                    finishMotion();
                    return;
                }
                progress = a.getAnimatedFraction();
                if (progress == 1f) requestLayout();
                invalidate();
            });
        }

        private boolean canAnimate() {
            return (change == PreviewChange.STATE || AppConfig.nimarkoTextAnim
                    && (change == PreviewChange.DELETE ? AppConfig.nimarkoTextAnimDelete : AppConfig.nimarkoTextAnimAppear))
                    && isLaidOut() && CustomCardEditorActivity.canAnimate(this);
        }

        void prepare(String value, PreviewChange reason, boolean styleChanged) {
            prepared = false;
            change = reason;
            if (!animatesPreview(reason) || (!styleChanged && TextUtils.equals(getText(), value))
                    || !canAnimate() || requireFreshDraw) return;
            if (!drewTarget && snapshot != null && progress < 1f) {
                prepared = true;
                return;
            }
            int width = drewTarget ? paintedWidth : getWidth(), h = getHeight();
            if (width <= 0 || h <= 0 || getLayout() == null) return;
            int capacity = Math.max(width, sampleSlot.getWidth());
            if ((long) capacity * h > 256 * 1024) return;
            if (spare == null || spare.getWidth() < capacity || spare.getHeight() != h) {
                spare = Bitmap.createBitmap(capacity, h, Bitmap.Config.ARGB_8888);
                spare.setDensity(getResources().getDisplayMetrics().densityDpi);
            }
            spare.eraseColor(Color.TRANSPARENT);
            Canvas frame = new Canvas(spare);
            int left = LocaleController.isRTL ? 0 : getWidth() - width;
            frame.translate(-left, 0);
            paintFrame(frame, width, drewTarget ? lastDrawnProgress : 1f);
            Bitmap previous = snapshot;
            snapshot = spare;
            spare = previous;
            snapshotWidth = width;
            prepared = true;
        }

        private boolean animatesPreview(PreviewChange reason) {
            return reason == PreviewChange.STATE || reason == PreviewChange.APPEAR || reason == PreviewChange.DELETE;
        }

        void bind(String value, PreviewChange reason) {
            boolean changed = !TextUtils.equals(getText(), value);
            if (animatesPreview(reason) && !changed && !prepared && canAnimate()) return;
            change = reason;
            if (prepared && canAnimate()) {
                startWidth = snapshotWidth;
                boolean retarget = motion.isStarted();
                motion.cancel();
                motion.setDuration(reason == PreviewChange.STATE ? 180 : retarget ? 96 : 144);
                drewTarget = false;
                progress = 0f;
                if (changed) setText(value);
                requestLayout();
                motion.start();
            } else {
                if (reason == PreviewChange.RESET || !animatesPreview(reason) && (changed || motion.isStarted())) {
                    requireFreshDraw = getLayout() != null;
                    snapshot = spare = null;
                }
                finishMotion();
                if (changed) setText(value);
            }
        }

        private void finishMotion() {
            if (motion.isStarted()) motion.cancel();
            if (progress == 1f) return;
            progress = 1f;
            requestLayout();
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            targetWidth = getMeasuredWidth();
            if (progress < 1f && startWidth > targetWidth) {
                int width = resolveSize(startWidth, widthSpec);
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        }

        @Override
        public void draw(Canvas canvas) {
            requireFreshDraw = false;
            drewTarget = true;
            lastDrawnProgress = progress;
            if (progress < 1f && !ContentPageMotion.enabled()) finishMotion();
            if (progress == 1f) {
                paintedWidth = getWidth();
                getBackground().setBounds(0, 0, paintedWidth, getHeight());
                super.draw(canvas);
                return;
            }
            paintedWidth = Math.min(getWidth(), Math.round(startWidth + (targetWidth - startWidth) * progress));
            paintFrame(canvas, paintedWidth, progress);
        }

        private void paintFrame(Canvas canvas, int width, float t) {
            boolean rtl = LocaleController.isRTL;
            int left = rtl ? 0 : getWidth() - width;
            if (t < 1f && snapshot != null) {
                int x = rtl ? width - snapshotWidth : left;
                pixels.set(0, 0, snapshotWidth, snapshot.getHeight());
                destination.set(x, 0, x + snapshotWidth, getHeight());
                if (t <= 0f) {
                    canvas.drawBitmap(snapshot, pixels, destination, bitmapPaint);
                    return;
                }
            }
            Drawable fill = getBackground();
            fill.setBounds(left, 0, left + width, getHeight());
            fill.draw(canvas);
            int save = canvas.save();
            if (t < 1f && snapshot != null) {
                pillClip.rewind();
                pillClip.addRoundRect(left, 0, left + width, getHeight(), dp(48), dp(48), Path.Direction.CW);
                canvas.clipPath(pillClip);
                canvas.drawBitmap(snapshot, pixels, destination, bitmapPaint);
                canvas.saveLayerAlpha(left, 0, left + width, getHeight(), Math.round(255 * t));
                fill.draw(canvas);
            }
            canvas.clipRect(left + (rtl ? getPaddingEnd() : 0), 0,
                    left + width - (rtl ? 0 : getPaddingEnd()), getHeight());
            canvas.translate(rtl ? width - getWidth() : left, 0);
            super.onDraw(canvas);
            canvas.restoreToCount(save);
        }

        void resetMotion() {
            finishMotion();
            snapshot = spare = null;
            drewTarget = prepared = false;
            requireFreshDraw = true;
        }

        @Override
        protected void onDetachedFromWindow() {
            resetMotion();
            if (this == sampleValue) finishPaletteMotion();
            super.onDetachedFromWindow();
        }
    }

    private void createMatchPreviewControl(LinearLayout appearance) {
        sampleMode = new MatchPreviewSwitch(appearance.getContext());
        sampleMode.setText(getString(R.string.NM_CARDS_EditorShowMatch));
        sampleMode.setTextSize(14);
        sampleMode.setShowText(false);
        sampleMode.setSwitchPadding(dp(12));
        sampleMode.setMinimumHeight(dp(48));
        sampleMode.setGravity(editorGravity(Gravity.START | Gravity.CENTER_VERTICAL));
        setEditorPadding(sampleMode, dp(14), dp(8), dp(12), dp(8));
        ThemeBind.textColor(sampleMode, TEXT, getResourceProvider());
        sampleMode.setBackground(null);
        RowPressFeedback.apply(sampleMode, getResourceProvider(), 16);
        sampleMode.setOnCheckedChangeListener((button, checked) -> {
            if (sampleMode.isEnabled() && matchingExample != checked) {
                matchingExample = checked;
                renderPreview(PreviewChange.STATE);
            }
        });
        add(appearance, sampleMode, 0);
    }

    private final class MatchPreviewSwitch extends Switch implements Theme.Colorable {
        private final ControlFade availabilityFade;
        private float availability;

        MatchPreviewSwitch(Context context) {
            super(context);
            availabilityFade = new ControlFade(this, amount -> {
                availability = amount;
                updateColors();
            });
            updateColors();
        }

        void bind(boolean available, boolean checked) {
            setEnabled(available);
            if (isChecked() != checked) setChecked(checked);
            availabilityFade.setShown(available);
        }

        @Override public int getLayoutDirection() { return direction(); }

        @Override public void setChecked(boolean checked) {
            super.setChecked(checked);
            if (!ContentPageMotion.enabled()) jumpDrawablesToCurrentState();
        }

        @Override
        public void updateColors() {
            setTrackTintList(switchTint(Theme.key_switchTrackBlue, Theme.key_switchTrackBlueChecked));
            setThumbTintList(switchTint(Theme.key_switchTrackBlueThumb, Theme.key_switchTrackBlueThumbChecked));
        }

        @Override
        public void addColorKeys(java.util.HashSet<Integer> colors) {
            colors.add(Theme.key_switchTrackBlue);
            colors.add(Theme.key_switchTrackBlueChecked);
            colors.add(Theme.key_switchTrackBlueThumb);
            colors.add(Theme.key_switchTrackBlueThumbChecked);
        }

        private ColorStateList switchTint(int off, int on) {
            float alpha = AndroidUtilities.lerp(.45f, 1f, availability);
            float enabledAlpha = isEnabled() ? alpha : 1f;
            float disabledAlpha = isEnabled() ? .45f : alpha;
            int base = getThemedColor(off);
            return new ColorStateList(new int[][]{
                    {-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}
            }, new int[]{Theme.multAlpha(base, disabledAlpha),
                    Theme.multAlpha(getThemedColor(on), enabledAlpha), Theme.multAlpha(base, enabledAlpha)});
        }
    }

    private GradientDrawable renderPreview(PreviewChange change) {
        boolean tested = state.testStatus == CardEditorState.TestStatus.VALUE;
        String match = value(matchField);
        final boolean failed = state.testStatus == CardEditorState.TestStatus.ERROR;
        boolean canPreviewMatch = !match.isEmpty() && !tested && !failed;
        sampleMode.bind(canPreviewMatch && !writing, canPreviewMatch && matchingExample);
        String example = getString(R.string.NM_CARDS_EditorExampleNumber);
        if (match.equals(example)) {
            example = getString(R.string.NM_CARDS_EditorAlternateExampleNumber);
        }
        String raw = tested ? state.result : matchingExample && !match.isEmpty() ? match : example;
        boolean matched = !failed && CardEditorState.matches(match, raw);
        int selected = matched ? matchPalette : palette;
        int icon = matched ? R.drawable.msg_text_check : R.drawable.msg_stats;
        String displayed = raw == null || raw.isEmpty() ? getString(R.string.NM_CARDS_EditorEmptyResult) : raw;
        String suffix = value(suffixField);
        BidiFormatter bidi = BidiFormatter.getInstance(LocaleController.isRTL);
        String next = failed ? bidi.unicodeWrap("N/A")
                : bidi.unicodeWrap(displayed) + (suffix.isEmpty() ? "" : " " + bidi.unicodeWrap(suffix));
        sampleValue.setContentDescription(failed ? getString(R.string.NM_CardsCustom_Unavailable) : null);
        boolean styleChanged = samplePalette != selected || sampleIcon != icon;
        if (!styleChanged && TextUtils.equals(sampleValue.getText(), next) && change != PreviewChange.RESET) {
            if (!canAnimate(sampleValue)) sampleValue.finishMotion();
            return null;
        }
        sampleValue.prepare(next, change, styleChanged);
        GradientDrawable fill = null;
        if (samplePalette != selected) {
            if (change == PreviewChange.PALETTE && samplePalette >= 0 && sampleValue.isShown()) {
                fill = (GradientDrawable) sampleValue.getBackground();
            } else {
                sampleValue.setBackground(gradient(UserCardStyle.top(selected), UserCardStyle.bottom(selected), 48));
            }
            samplePalette = selected;
        }
        if (sampleIcon != icon) {
            sampleIcon = icon;
            Drawable drawable = sizedIcon(sampleValue, icon, 16);
            drawable.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
            setEditorStartDrawable(sampleValue, drawable);
        }
        sampleValue.bind(next, change);
        return fill;
    }

    private static final class ToolbarTitle extends TextView {
        private static final class Title {
            final String text;
            StaticLayout layout;
            float alpha, x, startAlpha, startX;

            Title(String text) {
                this.text = text;
            }
        }

        private final ContentPageMotion pageMotion;
        private final Title[] titles;
        private Title destination;
        private View movingPage;
        private float pageStartX, pageStartAlpha, slide;
        private Title upperSurface;
        private boolean fullSourceBackdrop;
        private int sourceBackdropColor;
        private int textWidth, layoutDirection, lineLimit, titleHeight;
        private float textSize;

        ToolbarTitle(Context context, ContentPageMotion pageMotion, Page page, boolean newCard) {
            super(context);
            this.pageMotion = pageMotion;
            Page[] routes = Page.values();
            titles = new Title[routes.length];
            for (Page route : routes) {
                titles[route.ordinal()] = new Title(getString(route == Page.MAIN && newCard
                        ? R.string.NM_CARDS_EditorNew : route.title));
            }
            setTextSize(20);
            setTypeface(AndroidUtilities.bold());
            setGravity(Gravity.CENTER);
            setPaddingRelative(dp(4), dp(8), dp(4), dp(8));
            setEllipsize(TextUtils.TruncateAt.END);
            markHeading(this);
            setPage(page, false);
        }

        void setPage(Page page, boolean animate) {
            destination = titles[page.ordinal()];
            setText(destination.text);
            if (animate) {
                movingPage = null;
                for (Title title : titles) {
                    title.startAlpha = title.alpha;
                    title.startX = title.x;
                }
                invalidate();
            } else {
                finishMotion();
            }
        }

        void follow(View form) {
            pageStartX = form.getTranslationX();
            pageStartAlpha = form.getAlpha();
            if (!pageMotion.isRunning() || pageStartX == 0f || pageStartAlpha >= 1f) {
                finishMotion();
                return;
            }
            slide = Math.copySign(Math.min(getPaddingLeft(), getPaddingRight()), pageStartX);
            movingPage = form;
            invalidate();
        }

        void finishMotion() {
            movingPage = null;
            upperSurface = null;
            for (Title title : titles) {
                title.alpha = title == destination ? 1f : 0f;
                title.x = 0f;
            }
            invalidate();
        }

        void surfaceFrame(Page detail, float mainX, float detailX, float opacity, boolean fullBackdrop, int background) {
            movingPage = null;
            upperSurface = titles[detail.ordinal()];
            fullSourceBackdrop = fullBackdrop;
            sourceBackdropColor = background;
            Title main = titles[Page.MAIN.ordinal()];
            main.x = mainX;
            main.alpha = 1f;
            upperSurface.x = detailX;
            upperSurface.alpha = opacity;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            int width = getMeasuredWidth() - getPaddingLeft() - getPaddingRight();
            if (width <= 0) {
                return;
            }
            if (width != textWidth || direction() != layoutDirection
                    || getTextSize() != textSize || getMaxLines() != lineLimit) {
                textWidth = width;
                layoutDirection = direction();
                textSize = getTextSize();
                lineLimit = getMaxLines();
                titleHeight = 0;
                for (Title title : titles) {
                    StaticLayout.Builder builder = StaticLayout.Builder
                            .obtain(title.text, 0, title.text.length(), getPaint(), width)
                            .setAlignment(Layout.Alignment.ALIGN_CENTER)
                            .setTextDirection(layoutDirection == LAYOUT_DIRECTION_RTL
                                    ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR)
                            .setIncludePad(getIncludeFontPadding())
                            .setBreakStrategy(getBreakStrategy())
                            .setHyphenationFrequency(getHyphenationFrequency())
                            .setEllipsize(TextUtils.TruncateAt.END)
                            .setMaxLines(lineLimit);
                    if (Build.VERSION.SDK_INT >= 28) {
                        builder.setUseLineSpacingFromFallbacks(isFallbackLineSpacing());
                    }
                    title.layout = builder.build();
                    titleHeight = Math.max(titleHeight, title.layout.getHeight());
                }
            }
            int height = titleHeight + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(getMeasuredWidthAndState(), resolveSizeAndState(height, heightSpec, 0));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (movingPage != null) {
                if (pageMotion.isRunning()) {
                    float position = 1f - movingPage.getTranslationX() / pageStartX;
                    float mix = (movingPage.getAlpha() - pageStartAlpha) / (1f - pageStartAlpha);
                    for (Title title : titles) {
                        boolean incoming = title == destination;
                        title.alpha = AndroidUtilities.lerp(title.startAlpha, incoming ? 1f : 0f, mix);
                        float start = incoming && title.startAlpha == 0f ? slide : title.startX;
                        title.x = AndroidUtilities.lerp(start, incoming ? 0f : -slide, position);
                    }
                    postInvalidateOnAnimation();
                } else {
                    finishMotion();
                }
            }

            TextPaint paint = getPaint();
            int previousColor = paint.getColor();
            int color = getCurrentTextColor();
            paint.setColor(color);
            for (Title title : titles) {
                if (title.alpha <= 0f || title.layout == null) {
                    continue;
                }
                boolean surface = title == upperSurface;
                int layer = canvas.save();
                if (surface) {
                    if (!fullSourceBackdrop) {
                        canvas.clipRect(title.x - getLeft(), 0,
                                title.x - getLeft() + ((View) getParent()).getWidth(), getHeight());
                    }
                    if (title.alpha < 1f) canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * title.alpha));
                    canvas.drawColor(sourceBackdropColor);
                }
                paint.setAlpha(Math.round((surface ? 1f : title.alpha) * Color.alpha(color)));
                drawLabel(canvas, title, title.x);
                canvas.restoreToCount(layer);
            }
            paint.setColor(previousColor);
        }

        private void drawPanelTitle(Canvas canvas, Page page) {
            Title title = titles[page.ordinal()];
            if (title.layout == null) return;
            TextPaint paint = getPaint();
            int previousColor = paint.getColor();
            paint.setColor(getCurrentTextColor());
            drawLabel(canvas, title, 0f);
            paint.setColor(previousColor);
        }

        private void drawLabel(Canvas canvas, Title title, float x) {
            int top = getPaddingTop()
                    + (getHeight() - getPaddingTop() - getPaddingBottom() - title.layout.getHeight()) / 2;
            canvas.translate(getPaddingLeft() + x, top);
            title.layout.draw(canvas);
        }
    }

    private final class SourcePageHost extends FrameLayout implements InfoCardSystemBack.Renderer {
        private final DecelerateInterpolator classicCurve = new DecelerateInterpolator(1.5f);
        private boolean active, material, spring, interactive, settling;
        private Page detail = Page.SOURCE;
        private int dragDirection, detailScroll;
        private boolean system, systemHasProgress;
        private float innerTravel, pivotWindowY;
        private float depth, opacity, startDepth, startOpacity, target;
        private ValueAnimator pageAnimator;
        private SpringAnimation springClock;
        private Runnable classicClock;
        private View testEcho;

        SourcePageHost(Context context) { super(context); }

        @Override public boolean start(int direction) {
            return beginDrag(direction, false);
        }

        @Override public boolean beginSystem(int direction) {
            return beginDrag(direction, true);
        }

        private boolean beginDrag(int direction, boolean system) {
            if (active || interactive || page == Page.MAIN || layout.pageHost != this
                    || layout.enteringPage != null || layout.pageMotion.isRunning()
                    || !canInteractWithEditor(layout) || !isShown() || getWidth() <= 0) {
                return false;
            }
            toolbarTitle.finishMotion();
            detail = page;
            detailScroll = layout.scrollPosition();
            dragDirection = direction;
            this.system = system;
            systemHasProgress = false;
            innerTravel = 0f;
            interactive = true;
            active = ContentPageMotion.enabled();
            if (!active) return true;
            layout.preparePanelEdges();
            pages[Page.MAIN.ordinal()].setVisibility(INVISIBLE);
            if (detail == Page.SOURCE) keepTestRowVisible(mainSource);
            layout.invalidate();
            return true;
        }

        @Override public void move(float progress) {
            if (!interactive || !active || settling || system) return;
            float distance = layout.getWidth() * Math.max(0f, Math.min(1f, progress));
            dragFrame(distance, distance);
        }

        @Override public void moveSystem(float translationPx, float touchWindowY, boolean hasProgress) {
            if (!interactive || !active || settling || !system) return;
            systemHasProgress = hasProgress;
            pivotWindowY = touchWindowY;
            dragFrame(translationPx, translationPx);
        }

        private void dragFrame(float travel, float reveal) {
            innerTravel = reveal;
            pages[detail.ordinal()].setTranslationX(system ? travel : dragDirection * travel);
            layout.invalidate();
        }

        @Override public void finish(boolean commit, float velocityTowardBack) {
            if (!system) settleDrag(commit);
        }

        @Override public void finishSystem(boolean commit) {
            if (system) settleDrag(commit);
        }

        private void settleDrag(boolean commit) {
            if (!interactive || settling) return;
            settling = true;
            if (!active || !ContentPageMotion.enabled()) {
                completeDrag(commit);
                return;
            }
            int width = layout.getWidth();
            float start = Math.abs(pages[detail.ordinal()].getTranslationX());
            float startInner = innerTravel;
            float endInner = commit ? width : 0f;
            float end = commit && system ? width + dp(56) : endInner;
            boolean predictiveFrame = system && systemHasProgress;
            ValueAnimator clock = pageAnimator = ValueAnimator.ofFloat(0f, 1f);
            clock.setDuration(InfoCardBackPhysics.settleDuration(width, start, commit, predictiveFrame));
            clock.setInterpolator(InfoCardBackPhysics.settleInterpolator(predictiveFrame));
            clock.addUpdateListener(a -> {
                if (pageAnimator == a) {
                    float t = (float) a.getAnimatedValue();
                    dragFrame(AndroidUtilities.lerp(start, end, t), AndroidUtilities.lerp(startInner, endInner, t));
                }
            });
            clock.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator a) {
                    if (pageAnimator == a) completeDrag(commit);
                }
            });
            clock.start();
        }

        @Override public void cancel() {
            if (interactive) completeDrag(false);
        }

        @Override public void abortSystem() {
            if (system) cancel();
        }

        private void completeDrag(boolean commit) {
            Page previous = detail;
            boolean current = layout.pageHost == this && fragmentView == layout && page == previous;
            commit = commit && current && canInteractWithEditor(layout)
                    && isShown() && getWindowVisibility() == VISIBLE && getVisibleDialog() == null && !hasShownSheet();
            if (commit) {
                pageOffsets[previous.ordinal()] = detailScroll;
                hideKeyboard();
                layout.requestFocus();
                page = Page.MAIN;
            }
            finish(true);
            if (commit) {
                toolbarTitle.setPage(Page.MAIN, false);
                showPage();
                restoreLauncher(previous);
            } else if (current) {
                layout.restoreScroll(detailScroll);
                layout.keepRestoredScroll = true;
            }
        }

        boolean prepare(Page previous) {
            if (!isShown() || !isAttachedToWindow() || getWidth() == 0 || !ContentPageMotion.enabled()) return false;
            cancelClock();
            removeEcho();
            detail = Page.SOURCE;
            if (!active) {
                toolbarTitle.finishMotion();
                material = AppConfig.isMaterialAnimationEnabled();
                spring = AppConfig.isSpringAnimationEnabled();
                depth = previous == Page.SOURCE ? 1f : 0f;
                opacity = spring ? 1f : depth;
            }
            active = true;
            startDepth = depth;
            startOpacity = opacity;
            target = page == Page.SOURCE ? 1f : 0f;
            return true;
        }

        void start() {
            frame(0f, 0f);
            if (startDepth == target && (spring || startOpacity == target)) {
                finish(true);
            } else if (material) {
                pageAnimator = ContentPageMotion.materialNavigationAnimator(this::frame);
                pageAnimator.addListener(new AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(Animator a) {
                        if (pageAnimator == a) finish(true);
                    }
                });
                pageAnimator.start();
            } else if (spring) {
                startSpring();
            } else {
                classicClock = new Runnable() {
                    long last = SystemClock.uptimeMillis();
                    int elapsed;
                    boolean first = true;

                    @Override public void run() {
                        if (classicClock != this) return;
                        long now = SystemClock.uptimeMillis();
                        long dt = now - last;
                        elapsed += first && dt > 40 ? 0 : (int) Math.min(18, dt);
                        last = now;
                        first = false;
                        float progress = classicCurve.getInterpolation(Math.min(1f, elapsed / 150f));
                        frame(progress, progress);
                        if (elapsed < 150) postOnAnimation(this);
                        else finish(true);
                    }
                };
                postOnAnimation(classicClock);
            }
        }

        private void startSpring() {
            SpringAnimation clock = springClock = new SpringAnimation(new FloatValueHolder(depth * 1000f));
            clock.setSpring(new SpringForce(target * 1000f).setStiffness(700f).setDampingRatio(1f));
            clock.setMinValue(0f);
            clock.setMaxValue(1000f);
            clock.setMinimumVisibleChange(500f / getWidth());
            clock.addUpdateListener((a, value, velocity) -> {
                if (springClock == a) {
                    depth = Math.max(0f, Math.min(1f, value / 1000f));
                    paintFrame();
                }
            });
            clock.addEndListener((a, cancelled, value, velocity) -> {
                if (springClock != a) return;
                finish(true);
            });
            clock.start();
        }

        private void frame(float travel, float blend) {
            depth = AndroidUtilities.lerp(startDepth, target, travel);
            opacity = spring ? 1f : AndroidUtilities.lerp(startOpacity, target, blend);
            paintFrame();
        }

        private void paintFrame() {
            float width = getWidth();
            float direction = LocaleController.isRTL ? -1f : 1f;
            float mainX = -direction * (material ? width * .25f : spring ? width * .35f : 0f) * depth;
            float detailX = direction * (material ? width * .25f : spring ? width : dp(48)) * (1f - depth);
            pages[Page.MAIN.ordinal()].setTranslationX(mainX);
            pages[detail.ordinal()].setTranslationX(detailX);
            toolbarTitle.surfaceFrame(detail, mainX, detailX, opacity, material, getThemedColor(BACKGROUND));
            invalidate();
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (interactive && w != oldw) cancel();
            else if (active && w != oldw) paintFrame();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (!active) {
                super.dispatchDraw(canvas);
                return;
            }
            drawForm(canvas, Page.MAIN);
            View source = pages[Page.SOURCE.ordinal()];
            int layer = canvas.save();
            if (!material) {
                float shift = source.getTranslationX();
                canvas.clipRect(Math.max(0f, shift), 0, Math.min(getWidth(), getWidth() + shift), getHeight());
            }
            if (opacity < 1f) canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), Math.round(255 * opacity));
            canvas.drawColor(getThemedColor(BACKGROUND));
            drawForm(canvas, Page.SOURCE);
            canvas.restoreToCount(layer);
        }

        private void drawForm(Canvas canvas, Page form) {
            int save = canvas.save();
            if (page != form) canvas.translate(0, scroll.getScrollY() - pageOffsets[form.ordinal()]);
            drawChild(canvas, pages[form.ordinal()], getDrawingTime());
            canvas.restoreToCount(save);
        }

        void keepTestRowVisible(LinearLayout oldSection) {
            testEcho = new FrameLayout(getContext()) {
                @Override protected void dispatchDraw(Canvas canvas) {
                    int save = canvas.save();
                    canvas.translate(-testRow.getLeft(), -testRow.getTop());
                    drawChild(canvas, testRow, getDrawingTime());
                    canvas.restoreToCount(save);
                }
            };
            testEcho.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            oldSection.addView(testEcho, MATCH_PARENT, testRow.getHeight());
        }

        private void removeEcho() {
            if (testEcho == null) return;
            ((ViewGroup) testEcho.getParent()).removeView(testEcho);
            testEcho = null;
        }

        private void cancelClock() {
            if (pageAnimator != null) {
                pageAnimator.removeAllListeners();
                pageAnimator.removeAllUpdateListeners();
                pageAnimator.cancel();
                pageAnimator = null;
            }
            if (springClock != null) {
                SpringAnimation owner = springClock;
                springClock = null;
                owner.cancel();
            }
            if (classicClock != null) {
                removeCallbacks(classicClock);
                classicClock = null;
            }
        }

        void finish(boolean settleTitle) {
            if (!active && !interactive) return;
            if (interactive) layout.invalidate();
            system = systemHasProgress = active = interactive = settling = false;
            cancelClock();
            removeEcho();
            for (Page form : new Page[]{Page.MAIN, detail}) {
                View view = pages[form.ordinal()];
                view.setTranslationX(0f);
                view.setVisibility(form == page ? View.VISIBLE : View.GONE);
            }
            if (settleTitle) toolbarTitle.finishMotion();
            invalidate();
        }
    }

    private final class EditorLayout extends LinearLayout {
        private final InfoCardBackSwipe backSwipe;
        private InfoCardSystemBack systemBack;
        private NotificationListGlassSource notificationGlass;
        private final ContentPageMotion pageMotion = new ContentPageMotion();
        private final SourcePageHost pageHost;
        private boolean keepRestoredScroll;
        private Page panelPage;
        private int panelScroll, panelRange;
        private final Path panelClip = new Path();
        private final float[] radii = new float[8];
        private final int[] windowOrigin = new int[2];
        private boolean useWindowCorners;
        private Drawable edgeShadow;
        private View toolbar, preview;
        private ToolbarTitle toolbarTitle;
        private ScrollView scroll;
        private LinearLayout body;
        private int pendingScroll = -1;
        private Page pendingLauncher;
        private View enteringPage;
        private boolean enterForward;

        EditorLayout(Context context) {
            super(context);
            setOrientation(VERTICAL);
            pageHost = new SourcePageHost(context);
            backSwipe = new InfoCardBackSwipe(CustomCardEditorActivity.this,
                    () -> fragmentView == this && !writing && !closing && !destroyed ? page : null,
                    () -> page != Page.MAIN, pageHost);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            return pageHost.settling || backSwipe.intercept(this, event) || super.onInterceptTouchEvent(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return pageHost.settling || backSwipe.touch(this, event) || super.onTouchEvent(event);
        }

        @Override
        public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if (disallowIntercept) backSwipe.disallowIntercept();
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }

        void setEditorContent(View toolbar, ToolbarTitle toolbarTitle, ScrollView scroll, LinearLayout body, View preview) {
            this.toolbar = toolbar;
            this.toolbarTitle = toolbarTitle;
            this.scroll = scroll;
            this.body = body;
            this.preview = preview;
        }

        private void preparePanelEdges() {
            boolean sheet = parentLayout != null && parentLayout.isSheet();
            useWindowCorners = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !sheet;
            if (useWindowCorners) {
                WindowInsets insets = getRootWindowInsets();
                for (int i = 0; i < 4; i++) {
                    RoundedCorner corner = insets == null ? null : insets.getRoundedCorner(i);
                    radii[2 * i] = radii[2 * i + 1] = corner == null ? 0f : corner.getRadius();
                }
            } else if (edgeShadow == null) {
                edgeShadow = getContext().getDrawable(R.drawable.layer_shadow).mutate();
            }
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (!pageHost.interactive || !pageHost.active) {
                super.dispatchDraw(canvas);
                return;
            }
            int width = getWidth(), height = getHeight();
            int inner = (int) pageHost.innerTravel;
            int sign = pageHost.system ? 1 : pageHost.dragDirection;
            int edge = sign > 0 ? inner : width - inner;
            boolean predictive = pageHost.systemHasProgress && useWindowCorners && getRootWindowInsets() != null;
            int rear = canvas.save();
            if (!predictive) {
                float overlap = dp(1);
                if (useWindowCorners) overlap += sign > 0 ? Math.max(radii[0], radii[6]) : Math.max(radii[2], radii[4]);
                if (sign > 0) canvas.clipRect(0, 0, edge + overlap, height);
                else canvas.clipRect(edge - overlap, 0, width, height);
            }
            drawPanel(canvas, Page.MAIN);
            if (inner != 0) {
                float dim = Math.max(0f, Math.min(.8f, (width - inner) / (float) width));
                canvas.drawColor(Color.argb((int) (120 * dim), 0, 0, 0));
            }
            canvas.restoreToCount(rear);

            int front = canvas.save();
            float offset = 0f;
            if (predictive && inner != 0) {
                offset = InfoCardBackPhysics.predictiveCanvasOffset(inner, pageHost.settling);
                getLocationInWindow(windowOrigin);
                float scale = InfoCardBackPhysics.predictiveScale(inner, 1f);
                canvas.translate(-offset, 0f);
                canvas.scale(scale, scale, InfoCardBackPhysics.predictivePivotX(width, inner, pageHost.dragDirection),
                        pageHost.pivotWindowY - windowOrigin[1]);
            }
            if (inner != 0 && useWindowCorners) {
                panelClip.rewind();
                panelClip.addRoundRect(sign * inner, 0, sign * inner + width, height, radii, Path.Direction.CW);
                canvas.clipPath(panelClip);
            }
            if (sign > 0) canvas.clipRect(inner, 0, width + offset, height);
            else canvas.clipRect(0, 0, edge, height);
            canvas.translate(pages[pageHost.detail.ordinal()].getTranslationX(), 0f);
            canvas.clipRect(0, 0, width, height);
            drawPanel(canvas, pageHost.detail);
            canvas.restoreToCount(front);

            if (!useWindowCorners && inner > 0 && inner < width) {
                int shadow = canvas.save();
                canvas.translate(edge, 0f);
                canvas.scale(sign, 1f);
                edgeShadow.setBounds(-edgeShadow.getIntrinsicWidth(), 0, 0, height);
                edgeShadow.setAlpha(Math.min(255, 255 * (width - inner) / dp(20)));
                edgeShadow.draw(canvas);
                canvas.restoreToCount(shadow);
            }
        }

        private void drawPanel(Canvas canvas, Page route) {
            canvas.drawColor(getThemedColor(BACKGROUND) | 0xff000000);
            View form = pages[route.ordinal()];
            panelRange = Math.max(scroll.getHeight(), pageHost.getTop() + form.getHeight() + body.getPaddingBottom());
            int offset = route == Page.MAIN ? pageOffsets[route.ordinal()] : pageHost.detailScroll;
            panelScroll = Math.min(offset, panelRange - scroll.getHeight());
            panelPage = route;
            int panel = canvas.save();
            try {
                int header = canvas.save();
                canvas.translate(toolbar.getLeft(), toolbar.getTop());
                toolbar.draw(canvas);
                canvas.restoreToCount(header);
                if (preview.getParent() == this) drawChild(canvas, preview, getDrawingTime());

                canvas.clipRect(scroll.getLeft(), scroll.getTop(), scroll.getRight(), scroll.getBottom());
                canvas.translate(scroll.getLeft() - scroll.getScrollX(), scroll.getTop() - scroll.getScrollY());
                scroll.draw(canvas);
            } finally {
                panelPage = null;
                canvas.restoreToCount(panel);
            }
        }

        private void drawPanelBody(Canvas canvas) {
            View form = pages[panelPage.ordinal()];
            canvas.translate(body.getLeft(), body.getTop());
            if (preview.getParent() == body) {
                int sample = canvas.save();
                canvas.translate(preview.getLeft(), preview.getTop());
                preview.draw(canvas);
                canvas.restoreToCount(sample);
            }
            canvas.translate(pageHost.getLeft() + form.getLeft(), pageHost.getTop() + form.getTop());
            form.draw(canvas);
        }

        int scrollPosition() {
            return pendingScroll >= 0 ? pendingScroll : scroll == null ? 0 : scroll.getScrollY();
        }

        void restoreScroll(int position) {
            keepRestoredScroll = false;
            pendingScroll = position;
            requestLayout();
        }

        void enterAfterLayout(Page page, View destination) {
            boolean animate = isAttachedToWindow() && isShown() && ContentPageMotion.enabled();
            toolbarTitle.setPage(page, animate);
            if (animate) {
                enteringPage = destination;
                enterForward = page != Page.MAIN;
            }
        }

        void stopFormMotion() {
            pendingLauncher = null;
            if (fragmentView == this) finishPaletteMotion();
            enteringPage = null;
            pageMotion.finish();
        }

        void cancelBackTracking() {
            backSwipe.cancelDetailTracking();
            cancelSystemBack();
        }

        void finishPageMotion() {
            cancelBackTracking();
            stopFormMotion();
            pageHost.cancel();
            pageHost.finish(true);
            if (toolbarTitle != null) {
                toolbarTitle.finishMotion();
            }
        }

        void cancelSystemBack() {
            if (systemBack != null) {
                systemBack.cancel();
                systemBack = null;
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (fragmentView == this) {
                postWriteError();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            finishPageMotion();
            notificationGlass = null;
            if (fragmentView == this) {
                finishEditorMotion();
                dismissCurrentDialog();
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            if (preview != null && MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                int naturalHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                int available = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
                int formRoom = dp(160);
                int belowStatusBar = available - toolbar.getPaddingTop();
                boolean compact = belowStatusBar < dp(216);
                int padding = compact ? 0 : dp(8);
                int titleRoom = belowStatusBar - formRoom - 2 * padding;
                int titleLines = compact ? 1 : Math.max(1, titleRoom / Math.max(1, toolbarTitle.getLineHeight()));
                if (toolbarTitle.getMaxLines() != titleLines) {
                    toolbarTitle.setMaxLines(titleLines);
                }
                if (toolbarTitle.getPaddingTop() != padding) {
                    toolbarTitle.setPaddingRelative(dp(4), padding, dp(4), padding);
                }
                measureChildWithMargins(toolbar, widthSpec, 0, naturalHeight, 0);
                measureChildWithMargins(preview, widthSpec, 0, naturalHeight, 0);
                int belowToolbar = available - toolbar.getMeasuredHeight();
                boolean pin = belowToolbar - preview.getMeasuredHeight() >= formRoom;
                if (pin && preview.getParent() == body) {
                    pendingScroll = scrollPosition();
                    body.removeView(preview);
                    addView(preview, indexOfChild(scroll));
                } else if (!pin && preview.getParent() == this) {
                    pendingScroll = scrollPosition();
                    removeView(preview);
                    body.addView(preview, 0);
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int previousOffset = scrollPosition();
            super.onLayout(changed, left, top, right, bottom);
            if (pendingLauncher != null && isAttachedToWindow()) {
                Page target = pendingLauncher;
                pendingLauncher = null;
                if (fragmentView == this && isFocused() && !isInTouchMode() && canRestoreLauncher()) {
                    pageLauncher(target).requestFocus();
                }
            }
            boolean restore = pendingScroll >= 0;
            if (scroll != null && (changed || restore)) {
                if (restore) {
                    scroll.scrollTo(0, previousOffset);
                    pendingScroll = -1;
                }
                View focused = scroll.findFocus();
                if (focused != null && !keepRestoredScroll && !pageHost.interactive) {
                    Rect rect = new Rect();
                    focused.getDrawingRect(rect);
                    focused.requestRectangleOnScreen(rect, true);
                }
                if (restore) scroll.fling(0);
                keepRestoredScroll = false;
            }
            if (enteringPage != null) {
                View destination = enteringPage;
                enteringPage = null;
                pageMotion.enter(destination, enterForward);
                toolbarTitle.follow(destination);
            }
        }
    }

    private void createTestControl(LinearLayout source) {
        Context context = source.getContext();
        testRow = new FrameLayout(context);
        add(source, testRow, 0);
        testButton = new TestButton(context);
        styleButton(testButton, R.string.NM_CARDS_EditorTest, ACCENT, SURFACE);
        testButton.setTypeface(android.graphics.Typeface.DEFAULT);
        testButton.setGravity(editorGravity(Gravity.START | Gravity.CENTER_VERTICAL));
        setEditorPadding(testButton, dp(20), dp(8), dp(12) + dp(48), dp(8));
        testButton.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        testButton.setOnClickListener(v -> {
            if (state.testStatus == CardEditorState.TestStatus.IDLE) {
                confirmTest();
            } else {
                showTestResult();
            }
        });
        testRow.addView(testButton, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        retryButton = new ImageButton(context);
        retryButton.setImageResource(R.drawable.msg_retry);
        retryButton.setScaleType(ImageButton.ScaleType.CENTER);
        retryButton.setContentDescription(getString(R.string.Retry));
        ThemeBind.colorFilter(retryButton, ACCENT, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        retryButton.setBackground(null);
        RowPressFeedback.apply(retryButton, getResourceProvider(), 10);
        retryButton.setOnClickListener(v -> {
            if (hasTestResult()) confirmTest();
        });
        testRow.addView(retryButton, new FrameLayout.LayoutParams(dp(48), dp(48),
                editorGravity(Gravity.END | Gravity.CENTER_VERTICAL)));
        ImageButton retry = retryButton;
        retry.setAlpha(0f);
        retry.setVisibility(View.INVISIBLE);
        retryFade = new ControlFade(testRow, amount -> {
            retry.setAlpha(amount);
            retry.setVisibility(amount > 0f || retry.isClickable() ? View.VISIBLE : View.INVISIBLE);
        });
    }

    private static final class TestButton extends Button {
        private final TextFade labelFade = new TextFade(this, super::onDraw, false);
        private final String[] labels = {
                getString(R.string.NM_CARDS_EditorTest), getString(R.string.NM_CARDS_EditorTesting),
                getString(R.string.NM_CARDS_EditorTestResult), getString(R.string.NM_CARDS_EditorTestFailed)
        };
        private int measuredLabelWidth = -1;
        private float measuredLabelSize;
        private int measuredLabelDirection = -1;

        TestButton(Context context) {
            super(context);
            if (Build.VERSION.SDK_INT >= 28) {
                setFallbackLineSpacing(false);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            labelFade.draw(canvas);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec) - getCompoundPaddingLeft() - getCompoundPaddingRight();
            int direction = direction();
            float textSize = getTextSize();
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && width > 0
                    && (measuredLabelWidth != width || measuredLabelSize != textSize || measuredLabelDirection != direction)) {
                measuredLabelWidth = width;
                measuredLabelSize = textSize;
                measuredLabelDirection = direction;
                int lines = 1;
                for (String label : labels) {
                    StaticLayout layout = StaticLayout.Builder.obtain(label, 0, label.length(), getPaint(), width)
                            .setTextDirection(direction == View.LAYOUT_DIRECTION_RTL
                                    ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR)
                            .setBreakStrategy(getBreakStrategy())
                            .setHyphenationFrequency(getHyphenationFrequency())
                            .build();
                    lines = Math.max(lines, layout.getLineCount());
                }
                if (getMinLines() != lines) {
                    setMinLines(lines);
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private void renderTest(PreviewChange previewChange) {
        CardEditorState.TestStatus status = state.testStatus;
        boolean running = status == CardEditorState.TestStatus.RUNNING;
        boolean failed = status == CardEditorState.TestStatus.ERROR;
        boolean complete = hasTestResult();
        int color = failed ? DANGER : running ? HINT : ACCENT;
        testButton.labelFade.bind(getString(running ? R.string.NM_CARDS_EditorTesting
                : complete ? resultHeading() : R.string.NM_CARDS_EditorTest),
                () -> ThemeBind.textColor(testButton, color, getResourceProvider()));
        testButton.setEnabled(!running && !writing);
        if (!complete) {
            retryButton.clearFocus();
            if (retryButton.isAccessibilityFocused()) {
                retryButton.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null);
            }
        }
        retryButton.setClickable(complete);
        retryButton.setFocusable(complete);
        retryButton.setImportantForAccessibility(complete ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        retryButton.setEnabled(complete && !writing);
        retryFade.setShown(complete);
        renderPreview(previewChange);
    }

    private boolean hasTestResult() {
        return state.testStatus == CardEditorState.TestStatus.VALUE || state.testStatus == CardEditorState.TestStatus.ERROR;
    }

    private int resultHeading() {
        return state.testStatus == CardEditorState.TestStatus.ERROR
                ? R.string.NM_CARDS_EditorTestFailed : R.string.NM_CARDS_EditorTestResult;
    }

    private void showTestResult() {
        if (!hasTestResult() || writing || closing || destroyed) {
            return;
        }
        hideKeyboard();
        Context context = fragmentView.getContext();
        int empty = state.testStatus == CardEditorState.TestStatus.ERROR
                ? R.string.NM_CARDS_EditorNoErrorDetails : R.string.NM_CARDS_EditorEmptyResult;
        LinearLayout content = column(context);
        content.setLayoutDirection(direction());
        content.setPaddingRelative(dp(16), dp(8), dp(16), 0);
        TextView heading = addText(content, resultHeading(), 18, Theme.key_dialogTextBlack, 0);
        heading.setTypeface(AndroidUtilities.bold());
        markHeading(heading);
        TextView result = text(context, 16, Theme.key_dialogTextBlack);
        result.setText(TextUtils.isEmpty(state.result) ? getString(empty) : state.result);
        result.setTextIsSelectable(true);
        result.setPaddingRelative(0, dp(8), 0, dp(8));
        ScrollView values = new ScrollView(context);
        values.addView(result, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        content.addView(values, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        Button close = button(context, R.string.Close, ACCENT, Theme.key_dialogBackground);
        add(content, close, 0);
        BottomSheet sheet = new BottomSheet.Builder(context, true, getResourceProvider())
                .setNativeCustomView(content)
                .create();
        close.setOnClickListener(v -> sheet.dismiss());
        sheet.setCanDismissWithSwipe(false);
        showDialog(sheet);
    }

    private void confirmTest() {
        if (writing || closing || destroyed || state.testStatus == CardEditorState.TestStatus.RUNNING) {
            return;
        }
        UserCard draft = readDraft();
        String host;
        try {
            host = CardEditorState.sourceHost(CardEndpoint.normalize(draft.url));
            CardData.path(draft.path);
        } catch (UserCards.ValidationException problem) {
            showValidationError(problem);
            return;
        }
        hideKeyboard();
        showDialog(dialog(R.string.NM_CARDS_EditorTestConfirm)
                .setView(hostNotice(host, R.string.NM_CARDS_EditorTestNotice))
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.NM_CARDS_EditorTest), (d, which) -> {
                    if (draft.url.equals(value(urlField)) && draft.path.equals(value(pathField))) {
                        runTest(draft);
                    }
                }).create());
    }

    private void runTest(UserCard draft) {
        if (writing || closing || destroyed || state.testStatus == CardEditorState.TestStatus.RUNNING) {
            return;
        }
        clearTest();
        int generation = state.beginTest();
        renderTest(PreviewChange.STATE);
        CardSource.Handle handle = CardSource.test(draft, (value, failed) -> {
            if (state.finishTest(generation, value, failed)) {
                testHandle = null;
                renderTest(PreviewChange.STATE);
            }
        });
        if (state.testStatus == CardEditorState.TestStatus.RUNNING) {
            testHandle = handle;
        }
    }

    private void clearTest() {
        state.clearTest();
        if (testHandle != null) {
            testHandle.cancel();
            testHandle = null;
        }
    }

    private void save() {
        if (original == null || closing || writing || destroyed) {
            return;
        }
        layout.cancelSystemBack();
        layout.pageHost.cancel();
        if (page != Page.MAIN && focusMissingUrl()) {
            return;
        }
        UserCard draft = readDraft();
        try {
            CardData.normalize(draft, draft.id);
            if (checkOriginal()) {
                persist(draft, false);
            }
        } catch (UserCards.ValidationException problem) {
            showValidationError(problem);
        } catch (IllegalStateException e) {
            showMessage(R.string.NM_CARDS_EditorStorageError);
        }
    }

    private void confirmDelete() {
        showDialog(dialog(R.string.NM_CARDS_EditorDelete)
                .setMessage(getString(R.string.NM_CARDS_EditorDeleteNotice))
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.Delete), (d, which) -> {
                    try {
                        if (checkOriginal()) {
                            persist(original, true);
                        }
                    } catch (IllegalStateException e) {
                        showMessage(R.string.NM_CARDS_EditorStorageError);
                    }
                }).create());
    }

    private void persist(UserCard value, boolean delete) {
        if (writing || closing || destroyed) return;
        if (pendingWriteError != null) {
            deliverWriteError();
            return;
        }
        writeFocus = currentFieldFocus();
        writing = true;
        if (state.testStatus == CardEditorState.TestStatus.RUNNING) {
            clearTest();
        }
        renderTest(PreviewChange.STATE);
        renderSaving();
        lockInputs(fragmentView);
        UserCardActions.writeAsync(value, delete, (created, error) -> {
            if (destroyed || closing) return;
            if (error == null) {
                if (created != 0 && parentLayout != null && isLastFragment()) {
                    BaseFragment previous = parentLayout.getBackgroundFragment();
                    if (previous instanceof InfoCardsPreferencesActivity && previous.getCurrentAccount() == currentAccount) {
                        ((InfoCardsPreferencesActivity) previous).onCardCreated(created);
                    }
                }
                closeEditor();
                return;
            }
            writing = false;
            for (View view : writeLocked) view.setEnabled(true);
            writeLocked.clear();
            renderSaving();
            renderTest(PreviewChange.STATE);
            pendingWriteError = error;
            deliverWriteError();
        });
    }

    private void deliverWriteError() {
        reportWriteError();
        postWriteError();
    }

    private void postWriteError() {
        if (pendingWriteError != null) {
            AndroidUtilities.cancelRunOnUIThread(retryWriteError);
            AndroidUtilities.runOnUIThread(retryWriteError);
        }
    }

    private void reportWriteError() {
        if (pendingWriteError == null || !canInteractWithEditor(layout) || !layout.isShown()) {
            return;
        }
        restoreFieldFocus(writeFocus);
        writeFocus = null;
        boolean delivered = pendingWriteError instanceof UserCards.ValidationException
                ? showValidationError((UserCards.ValidationException) pendingWriteError)
                : showMessage(R.string.NM_CARDS_EditorStorageError);
        if (delivered) {
            pendingWriteError = null;
            AndroidUtilities.cancelRunOnUIThread(retryWriteError);
        }
    }

    private void discardWriteError() {
        pendingWriteError = null;
        writeFocus = null;
        AndroidUtilities.cancelRunOnUIThread(retryWriteError);
    }

    private void lockInputs(View view) {
        if (view == null) return;
        if (view.isEnabled() && (view.isClickable() || view instanceof android.widget.EditText)) {
            view.setEnabled(false);
            writeLocked.add(view);
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) lockInputs(group.getChildAt(i));
        }
    }

    private boolean checkOriginal() {
        if (id == 0 || CardEditorState.sameDefinition(original, UserCards.get(id))) {
            return true;
        }
        showMessage(R.string.NM_CARDS_EditorChanged);
        return false;
    }

    private void showTemplateOptions() {
        showOptions(R.string.NM_SettingsTemplate,
                new CharSequence[]{getString(R.string.NM_CARDS_EditorImport), getString(R.string.NM_CARDS_EditorShare)},
                new int[]{R.drawable.msg_download, R.drawable.msg_share}, -1, index -> {
                    if (index == 0) {
                        showImportInput();
                    } else {
                        confirmShare();
                    }
                });
    }

    private void showOptions(int title, CharSequence[] choices, int[] icons, int selected, IntConsumer action) {
        EditorLayout owner = layout;
        if (!canInteractWithEditor(owner) || getVisibleDialog() != null) {
            return;
        }
        hideKeyboard();
        Page origin = page;
        int[] chosen = {-1};
        BottomSheet sheet = ModernOptionsSheet.createWrappingChoices(owner.getContext(), getResourceProvider(),
                getString(title), choices, icons, selected, 0, selected < 0 ? 0 : choices.length,
                selected < 0 ? null : CustomCardEditorActivity::swatch, index -> chosen[0] = index, true);
        if (sheet == null || showDialog(sheet, dialog -> {
            if (getVisibleDialog() != sheet) return;
            setVisibleDialog(null);
            if (chosen[0] != -1 && page == origin && canInteractWithEditor(owner)) action.accept(chosen[0]);
        }) == null) return;
        TextView heading = sheet.getTitleView();
        if (heading != null) {
            heading.setLayoutDirection(direction());
            heading.setTextSize(20);
            markHeading(heading);
        }
    }

    private boolean canInteractWithEditor(EditorLayout owner) {
        return owner != null && owner == fragmentView && owner.isAttachedToWindow() && !writing && !closing && !destroyed
                && (parentLayout == null || !isPaused() && parentLayout.getLastFragment() == this
                        && !parentLayout.isTransitionAnimationInProgress() && !parentLayout.isSwipeInProgress()
                        && !parentLayout.checkTransitionAnimation());
    }

    private void showImportInput() {
        EditorLayout owner = layout;
        LinearLayout content = column(owner.getContext());
        content.setPadding(dp(24), 0, dp(24), dp(8));
        content.setFocusableInTouchMode(true);

        InlineEditText input = new InlineEditText(content.getContext(), 0);
        input.setId(View.generateViewId());
        input.setTextSize(16);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setGravity(Gravity.LEFT | Gravity.TOP);
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setPadding(0, dp(4), 0, dp(9));
        input.setMinHeight(dp(36));
        input.setMaxLines(5);
        input.setVerticalScrollBarEnabled(true);
        input.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && (v.canScrollVertically(-1) || v.canScrollVertically(1))) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        input.setBackground(null);
        ThemeBind.textColor(input, Theme.key_dialogTextBlack, getResourceProvider());
        ThemeBind.lineColors(input, Theme.key_dialogInputField, Theme.key_dialogInputFieldActivated,
                Theme.key_text_RedBold, getResourceProvider());
        ThemeBind.cursorColor(input, Theme.key_dialogInputFieldActivated, getResourceProvider());
        ThemeBind.editHandlesColor(input, Theme.key_dialogInputFieldActivated, getResourceProvider());
        add(content, input, 0);
        content.requestFocus();

        Runnable[] afterReview = {null};
        AlertDialog entry = dialog(R.string.NM_CARDS_EditorImport)
                .setMessage(getString(R.string.NM_CARDS_EditorTemplateHelp))
                .setView(content)
                .setCustomViewOffset(8)
                .setCompactButtons()
                .setNeutralButton(getString(R.string.Paste), (d, which) -> pasteTemplate(input))
                .setNegativeButton(getString(R.string.Cancel), (d, which) -> d.dismiss())
                .setPositiveButton(getString(R.string.NM_CARDS_EditorReview), (d, which) -> {
                    if (afterReview[0] != null) return;
                    UserCard imported;
                    try {
                        imported = UserCards.importDraft(value(input));
                    } catch (IllegalArgumentException e) {
                        input.focusError(R.string.NM_CARDS_EditorImportError);
                        return;
                    }
                    String host = CardEditorState.sourceHost(imported.url);
                    if (host == null) {
                        input.focusError(R.string.NM_CARDS_EditorUrlError);
                        return;
                    }
                    afterReview[0] = () -> confirmImport(imported, host);
                    d.dismiss();
                })
                .setOnPreDismissListener(d -> AndroidUtilities.hideKeyboard(input))
                .create();
        entry.setDismissDialogByButtons(false);
        input.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE && entry.isShowing()) {
                return entry.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            }
            return false;
        });
        if (showDialog(entry, d -> {
            if (afterReview[0] != null && finishTemplateDialog(entry, owner)) afterReview[0].run();
        }) != null && entry.isShowing()) {
            entry.getMessageTextView().setLabelFor(input.getId());
        }
    }

    private void pasteTemplate(InlineEditText input) {
        ClipboardManager clipboard = (ClipboardManager) input.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
        CharSequence text = clip != null && clip.getItemCount() == 1 ? clip.getItemAt(0).getText() : null;
        if (TextUtils.isEmpty(text)) {
            input.focusError(R.string.NM_CARDS_EditorClipboardEmpty);
            return;
        }
        input.setText(text.toString());
        input.setSelection(input.length());
    }

    private boolean finishTemplateDialog(AlertDialog dialog, EditorLayout owner) {
        if (getVisibleDialog() != dialog || page != Page.MAIN || !canInteractWithEditor(owner)) return false;
        setVisibleDialog(null);
        return true;
    }

    private void confirmImport(UserCard imported, String host) {
        EditorLayout owner = layout;
        int notice = hasChanges() ? R.string.NM_CARDS_EditorImportReplace : R.string.NM_CARDS_EditorImportNotice;
        showDialog(dialog(R.string.NM_CARDS_EditorReviewImport)
                .setMessage(getString(notice))
                .setView(templatePreview(imported, host))
                .setCustomViewOffset(4)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.NM_CARDS_EditorUseTemplate), (d, which) -> {
                    if (!canInteractWithEditor(owner) || page != Page.MAIN) return;
                    boolean invalidatesTest = state.testStatus != CardEditorState.TestStatus.IDLE;
                    clearTest();
                    applyDraft(imported, true);
                    renderTest(invalidatesTest ? PreviewChange.RESET : PreviewChange.STATE);
                    layout.restoreScroll(0);
                }).create());
    }

    private void confirmShare() {
        EditorLayout owner = layout;
        UserCard draft = readDraft();
        try {
            String template = UserCards.share(draft);
            UserCard shared = UserCards.importDraft(template);
            boolean[] confirmed = {false};
            AlertDialog confirmation = dialog(R.string.NM_CARDS_EditorShare)
                    .setMessage(getString(R.string.NM_CARDS_EditorShareNotice))
                    .setView(templatePreview(shared, CardEditorState.sourceHost(shared.url)))
                    .setCustomViewOffset(4)
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .setPositiveButton(getString(R.string.NM_CARDS_EditorShareNow), (d, which) -> confirmed[0] = true)
                    .create();
            showDialog(confirmation, d -> {
                if (confirmed[0] && finishTemplateDialog(confirmation, owner)) share(template);
            });
        } catch (UserCards.ValidationException problem) {
            showValidationError(problem);
        } catch (IllegalArgumentException e) {
            showMessage(R.string.NM_CARDS_EditorShareError);
        }
    }

    private void share(String template) {
        if (getParentActivity() == null) {
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, template);
        try {
            getParentActivity().startActivity(Intent.createChooser(send, getString(R.string.NM_CARDS_EditorShare)));
        } catch (ActivityNotFoundException e) {
            showMessage(R.string.NM_CARDS_EditorShareError);
        }
    }

    private LinearLayout templatePreview(UserCard draft, String host) {
        LinearLayout content = column(fragmentView.getContext());
        content.setPadding(dp(24), 0, dp(24), dp(8));
        detail(content, R.string.NM_CARDS_EditorHost, host, true);
        detail(content, R.string.NM_CARDS_EditorTitle, draft.title, false);
        detail(content, R.string.NM_CARDS_EditorUrl, draft.url, true);
        boolean root = draft.path.isEmpty();
        detail(content, R.string.NM_CARDS_EditorPath, root ? getString(R.string.NM_CARDS_EditorRootValue) : draft.path, !root);
        if (!TextUtils.isEmpty(draft.suffix)) {
            detail(content, R.string.NM_CARDS_EditorSuffix, draft.suffix, false);
        }
        detail(content, R.string.NM_CARDS_EditorPalette, paletteName(draft.palette), false);
        if (!TextUtils.isEmpty(draft.match)) {
            detail(content, R.string.NM_CARDS_EditorMatch, draft.match, false);
            detail(content, R.string.NM_CARDS_EditorMatchPalette, paletteName(draft.matchPalette), false);
        }
        return content;
    }

    private LinearLayout hostNotice(String host, int notice) {
        LinearLayout content = dialogContent();
        detail(content, R.string.NM_CARDS_EditorHost, host, true);
        addText(content, notice, 16, TEXT, 12);
        return content;
    }

    private void detail(LinearLayout content, int name, String value, boolean ltr) {
        TextView label = addText(content, name, 14, Theme.key_dialogTextGray2, 8);
        TextView detail = text(content.getContext(), 16, Theme.key_dialogTextBlack);
        detail.setText(value);
        if (ltr) {
            detail.setTextDirection(View.TEXT_DIRECTION_LTR);
        }
        detail.setId(View.generateViewId());
        label.setLabelFor(detail.getId());
        add(content, detail, 2);
    }

    private void applyDraft(UserCard draft, boolean imported) {
        finishPaletteMotion();
        replacingFields = true;
        if (imported) titleField.importFade.bind(draft.title, null);
        else titleField.setText(draft.title);
        suffixField.setText(draft.suffix);
        urlField.setText(draft.url);
        pathField.setText(draft.path);
        matchField.setText(draft.match);
        for (InlineEditText field : fields) {
            field.setInlineError(0);
        }
        replacingFields = false;
        palette = draft.palette;
        matchPalette = draft.matchPalette;
        paletteSummary.bind(palette);
        matchPaletteSummary.bind(matchPalette);
        matchPaletteSummary.setFraction(1f);
        if (imported && paletteSummary.isLaidOut() && canAnimate(paletteSummary)) {
            animatePalette(paletteSummary, null);
        } else {
            paletteSummary.setFraction(1f);
        }
        updateSummaries();
    }

    private UserCard readDraft() {
        return original.withChanges(value(titleField), value(urlField), value(pathField),
                value(suffixField), palette, value(matchField), matchPalette);
    }

    private boolean showValidationError(UserCards.ValidationException problem) {
        switch (problem.problem) {
            case TITLE:
                fieldError(Page.MAIN, titleField, value(titleField).trim().isEmpty()
                        ? R.string.NM_CARDS_EditorTitleError : R.string.NM_CARDS_EditorSaveError);
                break;
            case URL:
                if (!focusMissingUrl()) {
                    fieldError(Page.SOURCE, urlField, R.string.NM_CARDS_EditorUrlError);
                }
                break;
            case PATH:
                fieldError(Page.SOURCE, pathField, R.string.NM_CARDS_EditorPathError);
                break;
            case SUFFIX:
                fieldError(Page.UNIT, suffixField, R.string.NM_CARDS_EditorSaveError);
                break;
            case MATCH:
                fieldError(Page.RULE, matchField, R.string.NM_CARDS_EditorSaveError);
                break;
            case STALE:
                return showMessage(R.string.NM_CARDS_EditorChanged);
            case DUPLICATE:
                return showMessage(R.string.NM_CARDS_EditorDuplicateError);
            case LIMIT:
                return showMessage(R.string.NM_CARDS_EditorLimitError);
            default:
                return showMessage(R.string.NM_CARDS_EditorSaveError);
        }
        return true;
    }

    private boolean focusMissingUrl() {
        if (!value(urlField).trim().isEmpty()) {
            return false;
        }
        openPage(Page.SOURCE);
        urlField.setInlineError(0);
        urlField.requestFocus();
        urlField.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
        urlField.revealAfterLayout();
        urlField.requestLayout();
        return true;
    }

    private void fieldError(Page target, InlineEditText field, int error) {
        openPage(target);
        field.focusError(error);
    }

    private boolean hasChanges() {
        return original != null && titleField != null && !CardEditorState.sameDefinition(original, readDraft());
    }

    @Override
    public boolean isSwipeBackEnabled(MotionEvent event) {
        return page == Page.MAIN && !writing && !closing && !hasChanges() && super.isSwipeBackEnabled(event);
    }

    public InfoCardSystemBack startSystemBack(int direction, BooleanSupplier windowAllowsBack) {
        EditorLayout owner = layout;
        if (owner == null || page == Page.MAIN) return null;
        final int width = owner.getWidth();
        owner.cancelSystemBack();
        owner.systemBack = InfoCardSystemBack.start(owner, direction, () -> {
            if (page == Page.MAIN || !canInteractWithEditor(owner) || !stableNavigation(parentLayout)
                    || !parentLayout.allowSwipe() || isFinished || isRemovingFromStack()
                    || owner.getWidth() != width || !owner.isShown() || !owner.hasWindowFocus()
                    || owner.getWindowVisibility() != View.VISIBLE || currentAccount != UserConfig.selectedAccount
                    || getVisibleDialog() != null || hasShownSheet() || closeOpenMenuOverlay(false)) {
                return null;
            }
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(owner);
            if (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime())) return null;
            View focus = owner.findFocus();
            if (focus instanceof TextView && ((TextView) focus).hasSelection()) return null;
            return windowAllowsBack.getAsBoolean() ? page : null;
        }, owner.pageHost);
        return owner.systemBack;
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (writing || closing || !super.onBackPressed(invoked)) {
            return false;
        }
        if (page != Page.MAIN) {
            if (invoked) {
                openPage(Page.MAIN);
            }
            return false;
        }
        if (!hasChanges()) {
            return true;
        }
        if (invoked) {
            hideKeyboard();
            showDialog(dialog(R.string.DiscardChanges)
                    .setMessage(getString(R.string.NM_CARDS_EditorDiscardNotice))
                    .setNegativeButton(getString(R.string.NM_CARDS_EditorKeepEditing), null)
                    .setPositiveButton(getString(R.string.NM_CARDS_EditorDiscard), (d, which) -> closeEditor())
                    .create());
        }
        return false;
    }

    @Override
    public void onTransitionAnimationStart(boolean isOpen, boolean backward) {
        super.onTransitionAnimationStart(isOpen, backward);
        if (!isOpen && backward) {
            beginClose();
        }
    }

    @Override
    public void onResume() {
        stableAtPause = false;
        super.onResume();
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
        updateStatusInset();
        deliverWriteError();
    }

    @Override
    public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        deliverWriteError();
    }

    @Override
    public void onPause() {
        if (layout != null) {
            layout.cancelBackTracking();
            layout.pageHost.cancel();
        }
        if (draftHost != null && !isPaused()) {
            stableAtPause = getParentActivity() == draftHost && currentDraftOwner() && stableDraftForm()
                    && isLastFragment() && stableNavigation(parentLayout) && fragmentView == layout
                    && layout.isAttachedToWindow() && layout.isShown();
        }
        if (layout != null) {
            layout.finishPageMotion();
        }
        finishEditorMotion();
        AndroidUtilities.removeAdjustResize(getParentActivity(), classGuid);
        super.onPause();
    }

    @Override
    public void onFragmentDestroy() {
        if (draftHost != null) {
            finishDraftHandoff();
            draftHost = null;
            initialDraft = null;
        }
        destroyed = true;
        discardWriteError();
        writeLocked.clear();
        clearTest();
        if (layout != null) layout.finishPageMotion();
        finishEditorMotion();
        dismissCurrentDialog();
        super.onFragmentDestroy();
    }

    private boolean stableDraftForm() {
        return id == 0 && original != null && fields != null && layout != null
                && !destroyed && !closing && !finishing && !isRemovingFromStack() && !isFinished
                && !writing && pendingWriteError == null && getVisibleDialog() == null && !hasShownSheet()
                && state.testStatus != CardEditorState.TestStatus.RUNNING && testHandle == null
                && layout.enteringPage == null && !layout.pageMotion.isRunning()
                && !layout.pageHost.active
                && pages[page.ordinal()].getVisibility() == View.VISIBLE;
    }

    private void finishDraftHandoff() {
        INavigationLayout pane = draftHost instanceof LaunchActivity
                ? ((LaunchActivity) draftHost).getActionBarLayout() : parentLayout;
        if (draftHost.isChangingConfigurations() && !draftHost.isFinishing() && stableAtPause
                && currentDraftOwner() && stableDraftForm() && stableNavigation(pane)
                && pane.getParentActivity() == draftHost && (parentLayout == null || parentLayout == pane)
                && pane.getLastFragment() == this) {
            if (sameQuickInfo(pane.getBackgroundFragment())) {
                UserCard raw = readDraft();
                if (!CardEditorState.sameDefinition(original, raw)) {
                    CardDraftHandoff.offer(draftHost, draftAccount, draftUid, draftSession, draftFontScale, raw, page.name());
                    return;
                }
            }
        }
        CardDraftHandoff.clear(draftHost);
    }

    private boolean beginClose() {
        if (closing) {
            return false;
        }
        closing = true;
        if (draftHost != null) CardDraftHandoff.clear(draftHost);
        discardWriteError();
        clearTest();
        if (layout != null) layout.finishPageMotion();
        return true;
    }

    private void closeEditor() {
        if (!beginClose()) {
            return;
        }
        hideKeyboard();
        if (parentLayout != null && !isLastFragment()) {
            removeSelfFromStack();
        } else {
            finishFragment();
        }
    }

    private void hideKeyboard() {
        if (fragmentView != null) {
            View focused = fragmentView.findFocus();
            if (focused != null) {
                AndroidUtilities.hideKeyboard(focused);
            }
        }
    }

    private LinearLayout section(LinearLayout parent, int title) {
        LinearLayout section = column(parent.getContext());
        fill(section, SURFACE, 16);
        section.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMarginStart(dp(12));
        params.setMarginEnd(dp(12));
        params.topMargin = dp(12);
        parent.addView(section, params);
        if (title != 0) {
            TextView heading = sectionHeading(parent.getContext(), title);
            heading.setPaddingRelative(dp(20), dp(14), dp(20), dp(8));
            add(section, heading, 0);
        }
        return section;
    }

    private TextView sectionNote(LinearLayout section, int label, int top, int bottom) {
        TextView note = addText(section, label, 14, HINT, 0);
        note.setPaddingRelative(dp(20), dp(top), dp(20), dp(bottom));
        return note;
    }

    private SummaryValue summaryRow(LinearLayout parent, int title, boolean compactValue, Runnable action) {
        SummaryValue value = new SummaryValue(parent.getContext(), title == R.string.NM_CARDS_EditorSource);
        ThemeBind.textColor(value, ACCENT, getResourceProvider());
        summaryRow(parent, title, compactValue, action, value);
        return value;
    }

    private void summaryRow(LinearLayout parent, int title, boolean compactValue, Runnable action, TextView summary) {
        Context context = parent.getContext();
        TextView label = text(context, 16, TEXT);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        setEditorMargins(labelParams, 0, dp(8));
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(12), dp(12));
        setEditorMargins(iconParams, dp(4), 0);
        boolean sourceRow = title == R.string.NM_CARDS_EditorSource;
        boolean balanceTextWidths = sourceRow || compactValue || title == R.string.NM_SettingsTemplate;
        LinearLayout row = new EditorRow(context) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                if (balanceTextWidths && MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) {
                    int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight()
                            - labelParams.leftMargin - labelParams.rightMargin
                            - iconParams.width - iconParams.leftMargin - iconParams.rightMargin;
                    available = Math.max(0, available);
                    int labelWidth = sourceRow ? available * 2 / 5 : available / 2;
                    int labelNeed = (int) Math.ceil(Layout.getDesiredWidth(label.getText(), label.getPaint()));
                    int summaryNeed = (int) Math.ceil(Layout.getDesiredWidth(summary.getText(), summary.getPaint()));
                    if (labelNeed > labelWidth) {
                        labelWidth = Math.min(labelNeed, Math.max(labelWidth, available - summaryNeed));
                    } else {
                        labelWidth = Math.max(labelNeed, Math.min(labelWidth, available - summaryNeed));
                    }
                    labelParams.width = labelWidth;
                    labelParams.weight = 0;
                } else {
                    labelParams.width = 0;
                    labelParams.weight = 1;
                }
                super.onMeasure(widthSpec, heightSpec);
            }

            @Override
            public CharSequence getAccessibilityClassName() {
                return Button.class.getName();
            }

            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                BidiFormatter bidi = BidiFormatter.getInstance(LocaleController.isRTL);
                info.setText(label.getText() + ", " + bidi.unicodeWrap(summary.getText()));
            }
        };
        row.setMinimumHeight(dp(51));
        setEditorPadding(row, dp(20), dp(8), dp(12), dp(8));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        row.setFocusable(true);
        RowPressFeedback.apply(row, getResourceProvider(), 16);
        row.setOnClickListener(v -> action.run());

        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        label.setText(getString(title));
        row.addView(label, labelParams);

        summary.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        summary.setGravity(editorGravity(Gravity.END | Gravity.CENTER_VERTICAL));
        summary.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
        if (compactValue) {
            singleLine(summary);
        }
        row.addView(summary, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        android.widget.ImageView chevron = new android.widget.ImageView(context);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        chevron.setImageResource(R.drawable.msg_arrowright);
        chevron.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        chevron.setScaleX(LocaleController.isRTL ? -1 : 1);
        ThemeBind.colorFilter(chevron, HINT, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        row.addView(chevron, iconParams);
        add(parent, row, 0);
    }

    private static final class SummaryValue extends TextView {
        private final TextFade fade;
        private final boolean resize;

        SummaryValue(Context context, boolean resize) {
            super(context);
            this.resize = resize;
            setTextSize(16);
            fade = new TextFade(this, super::onDraw, resize);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            if (resize) setMeasuredDimension(getMeasuredWidthAndState(), fade.height(getMeasuredHeight()));
        }

        @Override protected void onDraw(Canvas canvas) {
            fade.draw(canvas);
        }
    }

    private TextView sectionHeading(Context context, int title) {
        TextView heading = text(context, 14, ACCENT);
        heading.setText(getString(title));
        heading.setTypeface(AndroidUtilities.bold());
        markHeading(heading);
        return heading;
    }

    private InlineEditText field(LinearLayout parent, int label, int inputType, boolean ltr) {
        boolean name = label == R.string.NM_CARDS_EditorTitle;
        boolean source = label == R.string.NM_CARDS_EditorUrl || label == R.string.NM_CARDS_EditorPath;
        TextView title = null;
        if (!name) {
            title = sectionHeading(parent.getContext(), label);
            int top = source ? (label == R.string.NM_CARDS_EditorUrl ? 10 : 8) : 14;
            title.setPaddingRelative(dp(20), dp(top), dp(20), 0);
            add(parent, title, 0);
        }
        InlineEditText field = editorInput(parent, inputType, ltr, 18, name ? 4 : 0, source ? 0 : 5);
        field.setSingleLine(!ltr);
        if (ltr) {
            field.setRawInputType(InputType.TYPE_CLASS_TEXT | inputType);
            field.setMaxLines(4);
            field.animateSourceWrap = source;
            if (source) {
                field.setMinHeight(dp(36));
                field.setPaddingRelative(dp(2), dp(3), dp(2), dp(6));
                field.setGravity(editorGravity(Gravity.START | Gravity.BOTTOM));
                title.setOnClickListener(v -> {
                    if (field.requestFocus()) AndroidUtilities.showKeyboard(field);
                });
                title.setFocusable(false);
            } else {
                field.setGravity(editorGravity(Gravity.START | Gravity.TOP));
            }
        }
        if (Build.VERSION.SDK_INT >= 28) {
            field.setFallbackLineSpacing(false);
        }
        if (title != null) {
            title.setLabelFor(field.getId());
        } else {
            field.importFade = new TextFade(field, field::drawField, false);
            field.setMinimumHeight(dp(48));
            field.setHint(getString(label));
            ThemeBind.hintTextColor(field, HINT, getResourceProvider());
        }
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.addTextChangedListener(new TextWatcher() {
            private PreviewChange change;

            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                change = count < before ? PreviewChange.DELETE : PreviewChange.APPEAR;
            }

            @Override
            public void afterTextChanged(Editable editable) {
                if (replacingFields) {
                    return;
                }
                if (field == urlField || field == pathField) {
                    if (state.testStatus != CardEditorState.TestStatus.IDLE) {
                        layout.finishPageMotion();
                        clearTest();
                        renderTest(PreviewChange.RESET);
                    }
                } else if (field == suffixField || field == matchField) {
                    renderPreview(change);
                }
                updateSummaries();
            }
        });
        return field;
    }

    private InlineEditText editorInput(LinearLayout parent, int inputType, boolean ltr, int inset, int top, int bottom) {
        Context context = parent.getContext();
        InlineEditText input = new InlineEditText(context, inset + 2);
        input.setId(View.generateViewId());
        input.setTextSize(16);
        input.setInputType(InputType.TYPE_CLASS_TEXT | inputType);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setGravity(editorGravity(Gravity.START | Gravity.CENTER_VERTICAL));
        input.setTextDirection(ltr ? View.TEXT_DIRECTION_LTR : View.TEXT_DIRECTION_FIRST_STRONG);
        int line = Theme.key_windowBackgroundWhiteInputField;
        int active = Theme.key_windowBackgroundWhiteInputFieldActivated;
        input.setBackground(null);
        ThemeBind.lineColors(input, line, active, DANGER, getResourceProvider());
        input.setPaddingRelative(dp(2), dp(8), dp(2), dp(9));
        input.setMinHeight(dp(48));
        ThemeBind.textColor(input, TEXT, getResourceProvider());
        ThemeBind.cursorColor(input, active, getResourceProvider());
        ThemeBind.editHandlesColor(input, active, getResourceProvider());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMarginStart(dp(inset));
        params.setMarginEnd(dp(inset));
        params.topMargin = dp(top);
        params.bottomMargin = dp(bottom);
        parent.addView(input, params);
        return input;
    }

    private static final class InlineCaption extends TextView {
        float startAlpha;

        InlineCaption(Context context) {
            super(context);
            setTextSize(14);
            setGravity(editorGravity(Gravity.START | Gravity.TOP));
        }

        void reveal(float amount) {
            setVisibility(amount == 0f ? GONE : VISIBLE);
            if (amount != getAlpha()) {
                setAlpha(amount);
                requestLayout();
            }
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            setMeasuredDimension(getMeasuredWidth(), Math.round(getMeasuredHeight() * getAlpha()));
        }
    }

    private final class InlineEditText extends EditTextBoldCursor {
        private final SparseArray<InlineCaption> captions = new SparseArray<>();
        private final int captionInset;
        private boolean animateSourceWrap, editedSinceMeasure;
        private int wrapTarget = -1, wrapHeight, wrapWidth;
        private ValueAnimator wrapMotion;
        private ValueAnimator errorMotion;
        private TextFade importFade;
        private ColorDrawable errorLine;
        private int inlineError;
        private ScrollView viewport;
        private final OnLayoutChangeListener viewportLayout = (view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            if (inlineError != 0 && isFocused()
                    && (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)) {
                revealAfterLayout();
            }
        };

        InlineEditText(Context context, int captionInset) {
            super(context);
            this.captionInset = captionInset;
        }

        private void drawField(Canvas canvas) {
            super.onDraw(canvas);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (importFade == null) drawField(canvas);
            else importFade.draw(canvas);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            if (!animateSourceWrap) return;
            final int width = getMeasuredWidth();
            final int target = getMeasuredHeight();
            final boolean canAnimate = MeasureSpec.getMode(heightSpec) != MeasureSpec.EXACTLY
                    && width == wrapWidth && isLaidOut() && isAttachedToWindow() && isShown()
                    && getWindowVisibility() == VISIBLE && ContentPageMotion.enabled();
            if (target != wrapTarget || !canAnimate) {
                if (wrapMotion != null) {
                    wrapMotion.cancel();
                    wrapMotion = null;
                }
                boolean transition = canAnimate && editedSinceMeasure && wrapTarget > 0;
                wrapTarget = target;
                if (transition && wrapHeight != target) {
                    wrapMotion = ValueAnimator.ofInt(wrapHeight, target);
                    wrapMotion.setDuration(160);
                    wrapMotion.setInterpolator(CubicBezierInterpolator.EASE_OUT);
                    wrapMotion.addUpdateListener(animation -> {
                        int height = (int) animation.getAnimatedValue();
                        if (height != wrapHeight) {
                            wrapHeight = height;
                            requestLayout();
                        }
                    });
                    wrapMotion.start();
                } else {
                    wrapHeight = target;
                }
            }
            wrapWidth = width;
            editedSinceMeasure = false;
            if (wrapHeight != target) {
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(wrapHeight, MeasureSpec.EXACTLY));
            }
        }

        private void addCaption(int key, int label) {
            InlineCaption caption = new InlineCaption(getContext());
            caption.setText(getString(label));
            ThemeBind.textColor(caption, key == 0 ? HINT : DANGER, getResourceProvider());
            caption.setPaddingRelative(dp(captionInset), dp(key == 0 ? 4 : 2),
                    dp(captionInset), dp(key == 0 ? 8 : 6));
            caption.reveal(key == inlineError ? 1f : 0f);
            captions.put(key, caption);
            LinearLayout parent = (LinearLayout) getParent();
            parent.addView(caption, parent.indexOfChild(this) + 1,
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            ViewParent parent = getParent();
            while (parent instanceof View && !(parent instanceof ScrollView)) {
                parent = parent.getParent();
            }
            if (parent instanceof ScrollView) {
                viewport = (ScrollView) parent;
                viewport.addOnLayoutChangeListener(viewportLayout);
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (wrapMotion != null) {
                wrapMotion.cancel();
                wrapMotion = null;
            }
            wrapTarget = -1;
            editedSinceMeasure = false;
            finishErrorMotion();
            if (viewport != null) {
                viewport.removeOnLayoutChangeListener(viewportLayout);
                viewport = null;
            }
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility != VISIBLE) finishErrorMotion();
        }

        private void finishErrorMotion() {
            if (errorMotion != null) errorMotion.end();
        }

        void setInlineError(int message) {
            if (inlineError == message) {
                if (errorMotion != null && !ContentPageMotion.enabled()) finishErrorMotion();
                return;
            }
            if (errorMotion != null) {
                errorMotion.removeAllListeners();
                errorMotion.cancel();
                errorMotion = null;
            }
            if (message != 0 && captions.get(message) == null) addCaption(message, message);
            inlineError = message;
            float distance = 0f;
            for (int i = 0; i < captions.size(); i++) {
                InlineCaption caption = captions.valueAt(i);
                caption.startAlpha = caption.getAlpha();
                distance = Math.max(distance, Math.abs((captions.keyAt(i) == message ? 1f : 0f) - caption.startAlpha));
                caption.setImportantForAccessibility(captions.keyAt(i) == 0 && message == 0
                        ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO);
            }
            sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
            if (distance == 0f || !isAttachedToWindow() || !isShown() || !ContentPageMotion.enabled()) {
                renderError(1f);
                return;
            }
            errorMotion = ValueAnimator.ofFloat(0f, 1f);
            if (AppConfig.isSpringAnimationEnabled()) {
                AndroidUtilities.applySpring(errorMotion, 72f, 16.9f, 1f, 250L);
            } else if (AppConfig.isMaterialAnimationEnabled()) {
                errorMotion.setDuration(220);
                errorMotion.setInterpolator(CubicBezierInterpolator.DEFAULT);
            } else {
                errorMotion.setDuration(160);
                errorMotion.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            }
            errorMotion.setDuration(Math.max(48, Math.round(distance * errorMotion.getDuration())));
            errorMotion.addUpdateListener(a -> {
                if (isShown() && getWindowVisibility() == VISIBLE && ContentPageMotion.enabled()) {
                    renderError((float) a.getAnimatedValue());
                } else {
                    a.cancel();
                }
            });
            errorMotion.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animator) {
                    errorMotion = null;
                    renderError(1f);
                    if (inlineError != 0 && isAttachedToWindow() && isFocused() && isShown()) revealAfterLayout();
                }
            });
            errorMotion.start();
        }

        private void renderError(float t) {
            float errorAmount = 0f;
            for (int i = 0; i < captions.size(); i++) {
                InlineCaption caption = captions.valueAt(i);
                float target = captions.keyAt(i) == inlineError ? 1f : 0f;
                float amount = t == 1f ? target : AndroidUtilities.lerp(caption.startAlpha, target, t);
                caption.reveal(amount);
                if (captions.keyAt(i) != 0) errorAmount += amount;
            }
            if (errorAmount > 0f) {
                if (errorLine == null) {
                    errorLine = new ColorDrawable(getErrorLineColor());
                    updateErrorLineBounds();
                    getOverlay().add(errorLine);
                }
                errorLine.setAlpha(Math.round(255 * Math.min(1f, errorAmount)));
            } else if (errorLine != null) {
                getOverlay().remove(errorLine);
                errorLine = null;
            }
        }

        @Override
        public boolean hasErrorText() {
            return inlineError != 0;
        }

        @Override
        public void setErrorLineColor(int color) {
            super.setErrorLineColor(color);
            if (errorLine != null) {
                int alpha = errorLine.getAlpha();
                errorLine.setColor(color);
                errorLine.setAlpha(alpha);
            }
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            updateErrorLineBounds();
        }

        @Override
        protected void onScrollChanged(int x, int y, int oldX, int oldY) {
            super.onScrollChanged(x, y, oldX, oldY);
            updateErrorLineBounds();
        }

        private void updateErrorLineBounds() {
            if (errorLine == null) return;
            int overflow = getLayout() == null ? 0 : getLayout().getHeight() + getPaddingTop()
                    + getPaddingBottom() - getHeight() - getScrollY();
            int bottom = (int) getLineY() + Math.max(0, Math.min(overflow, dp(2))) + getScrollY();
            errorLine.setBounds(getScrollX(), bottom - dp(2), getScrollX() + getWidth(), bottom);
        }

        void focusError(int message) {
            setInlineError(message);
            if (isFocused()) {
                revealAfterLayout();
            } else {
                requestFocus();
            }
            requestLayout();
            announceForAccessibility(getString(message));
        }

        @Override
        protected void onFocusChanged(boolean focused, int direction, Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            if (focused && inlineError != 0) {
                revealAfterLayout();
            }
        }

        @Override
        protected void onTextChanged(CharSequence text, int start, int before, int count) {
            super.onTextChanged(text, start, before, count);
            editedSinceMeasure = animateSourceWrap && isFocused() && !replacingFields;
            if (!replacingFields && importFade != null) importFade.finish();
            if (inlineError != 0) {
                setInlineError(0);
                if (isFocused()) {
                    revealAfterLayout();
                }
            }
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (inlineError != 0) {
                info.setContentInvalid(true);
                info.setError(getString(inlineError));
            }
        }

        private void revealAfterLayout() {
            OneShotPreDrawListener.add(this, () -> post(() -> {
                if (isAttachedToWindow() && isFocused() && isShown()) {
                    revealInViewport();
                }
            }));
        }

        private void revealInViewport() {
            Rect bounds = new Rect();
            InlineCaption errorView = captions.get(inlineError);
            if (inlineError == 0 || !errorView.isLaidOut() || !errorView.isShown()) {
                getDrawingRect(bounds);
                requestRectangleOnScreen(bounds, true);
                return;
            }
            errorView.getDrawingRect(bounds);
            bounds.top = getTop() - errorView.getTop();
            if (viewport != null) {
                int available = viewport.getHeight() - viewport.getPaddingTop() - viewport.getPaddingBottom()
                        - 2 * viewport.getVerticalFadingEdgeLength();
                if (available > 0) {
                    bounds.bottom = Math.min(bounds.bottom, available);
                    bounds.top = Math.max(bounds.top, bounds.bottom - available);
                }
            }
            errorView.requestRectangleOnScreen(bounds, true);
        }
    }

    private void nextField(EditTextBoldCursor field, EditTextBoldCursor next) {
        field.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setNextFocusForwardId(next.getId());
        field.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_NEXT) {
                next.requestFocus();
                return true;
            }
            return false;
        });
    }

    private PaletteSummary paletteRow(LinearLayout parent, int label, boolean forMatch) {
        PaletteSummary summary = new PaletteSummary(parent.getContext());
        ThemeBind.textColor(summary, ACCENT, getResourceProvider());
        summaryRow(parent, label, false, () -> choosePalette(label, forMatch), summary);
        return summary;
    }

    private void choosePalette(int label, boolean forMatch) {
        CharSequence[] choices = new CharSequence[PALETTE_NAMES.length];
        for (int i = 0; i < PALETTE_NAMES.length; i++) {
            choices[i] = paletteName(i);
        }
        showOptions(label, choices, null, forMatch ? matchPalette : palette, index -> selectPalette(forMatch, index));
    }

    private void selectPalette(boolean forMatch, int index) {
        if (index == (forMatch ? matchPalette : palette)) return;
        PaletteSummary summary = forMatch ? matchPaletteSummary : paletteSummary;
        boolean animate = page == (forMatch ? Page.RULE : Page.MAIN) && summary.isLaidOut()
                && summary.isAttachedToWindow() && summary.isShown() && summary.getWindowVisibility() == View.VISIBLE
                && ContentPageMotion.enabled();

        if (animate) {
            paletteMotion.removeAllUpdateListeners();
            paletteMotion.cancel();
        } else {
            finishPaletteMotion();
        }
        if (forMatch) matchPalette = index;
        else palette = index;
        summary.bind(index);
        updateSummaries();
        GradientDrawable fill = renderPreview(animate ? PreviewChange.PALETTE : PreviewChange.BIND);
        if (!animate) {
            summary.setFraction(1f);
            return;
        }

        animatePalette(summary, fill);
    }

    private void animatePalette(PaletteSummary summary, GradientDrawable fill) {
        int[] start = fill == null ? null : fill.getColors();
        int[] colors = fill == null ? null : new int[2];
        int top = UserCardStyle.top(samplePalette), bottom = UserCardStyle.bottom(samplePalette);
        paletteMotion.setDuration(180);
        paletteMotion.addUpdateListener(a -> {
            boolean running = canAnimate(summary);
            float f = running ? a.getAnimatedFraction() : 1f;
            summary.setFraction(f);
            if (fill != null && sampleValue.getBackground() == fill) {
                colors[0] = ColorUtils.blendARGB(start[0], top, f);
                colors[1] = ColorUtils.blendARGB(start[1], bottom, f);
                fill.setColors(colors);
            }
            if (f == 1f) {
                a.removeAllUpdateListeners();
                if (!running) a.cancel();
            }
        });
        paletteMotion.start();
    }

    private void finishPaletteMotion() {
        if (paletteMotion.isStarted()) paletteMotion.end();
        paletteMotion.removeAllUpdateListeners();
    }

    private void updateSummaries() {
        String notSet = getString(R.string.NM_SettingsNotSet);
        String host = CardEditorState.sourceHost(value(urlField));
        String unit = value(suffixField);
        String match = value(matchField);
        BidiFormatter bidi = BidiFormatter.getInstance(LocaleController.isRTL);
        sourceSummary.fade.bind(host == null ? notSet : host, null);
        unitSummary.fade.bind(unit.trim().isEmpty() ? notSet : unit, null);
        ruleSummary.fade.bind(match.isEmpty() ? notSet
                : bidi.unicodeWrap(match) + " · " + bidi.unicodeWrap(paletteName(matchPalette)), null);
    }

    private static final class PaletteSummary extends TextView {
        private final StaticLayout[] names = new StaticLayout[PALETTE_NAMES.length];
        private final float[] widths = new float[names.length];
        private final float[] alpha = new float[names.length], startAlpha = new float[names.length];
        private int selected, swatchColor, startColor;
        private int measuredForWidth = -1, measuredDirection, nameHeight;
        private float measuredTextSize;

        PaletteSummary(Context context) {
            super(context);
            setTextSize(16);
        }

        void bind(int index) {
            selected = index;
            setText(paletteName(index));
            startColor = swatchColor;
            System.arraycopy(alpha, 0, startAlpha, 0, alpha.length);
        }

        void setFraction(float f) {
            for (int i = 0; i < alpha.length; i++) {
                alpha[i] = AndroidUtilities.lerp(startAlpha[i], i == selected ? 1f : 0f, f);
            }
            swatchColor = ColorUtils.blendARGB(startColor, UserCardStyle.top(selected), f);
            invalidate();
        }

        @Override
        protected void onConfigurationChanged(Configuration configuration) {
            super.onConfigurationChanged(configuration);
            measuredForWidth = -1;
            setText(paletteName(selected));
            requestLayout();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            int available = Math.max(1, getMeasuredWidth() - dp(18));
            int direction = direction();
            if (available != measuredForWidth || direction != measuredDirection || measuredTextSize != getTextSize()) {
                measuredForWidth = available;
                measuredDirection = direction;
                measuredTextSize = getTextSize();
                nameHeight = dp(10);
                for (int i = 0; i < names.length; i++) {
                    String name = paletteName(i);
                    StaticLayout.Builder builder = StaticLayout.Builder.obtain(name, 0, name.length(), getPaint(), available)
                            .setAlignment(Layout.Alignment.ALIGN_OPPOSITE)
                            .setTextDirection(direction == LAYOUT_DIRECTION_RTL ? TextDirectionHeuristics.RTL : TextDirectionHeuristics.LTR)
                            .setIncludePad(getIncludeFontPadding());
                    if (Build.VERSION.SDK_INT >= 28) builder.setUseLineSpacingFromFallbacks(isFallbackLineSpacing());
                    StaticLayout layout = builder.build();
                    names[i] = layout;
                    float width = 0f;
                    for (int line = 0; line < layout.getLineCount(); line++) {
                        width = Math.max(width, layout.getLineMax(line));
                    }
                    widths[i] = Math.min(width, available);
                    nameHeight = Math.max(nameHeight, layout.getHeight());
                }
            }
            setMeasuredDimension(getMeasuredWidthAndState(), resolveSizeAndState(nameHeight, heightSpec, 0));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            boolean rtl = LocaleController.isRTL;
            float width = 0f;
            for (int i = 0; i < names.length; i++) width += widths[i] * alpha[i];
            float edge = rtl ? width : getWidth() - width;
            TextPaint paint = getPaint();
            int savedColor = paint.getColor();
            paint.setColor(swatchColor);
            canvas.drawCircle(edge + (rtl ? dp(12) : -dp(12)), getHeight() / 2f, dp(5), paint);
            int ink = getCurrentTextColor();
            canvas.save();
            canvas.clipRect(rtl ? 0f : edge - dp(1), 0f, rtl ? edge + dp(1) : getWidth(), getHeight());
            for (int i = 0; i < names.length; i++) {
                if (alpha[i] <= 0 || names[i] == null) continue;
                paint.setColor(ink);
                paint.setAlpha(Math.round(Color.alpha(ink) * alpha[i]));
                canvas.save();
                canvas.translate(rtl ? 0 : getWidth() - names[i].getWidth(), (getHeight() - names[i].getHeight()) / 2);
                names[i].draw(canvas);
                canvas.restore();
            }
            canvas.restore();
            paint.setColor(savedColor);
        }
    }

    private static String paletteName(int palette) {
        return getString(PALETTE_NAMES[palette]);
    }

    private static GradientDrawable swatch(int palette) {
        GradientDrawable swatch = gradient(UserCardStyle.top(palette), UserCardStyle.bottom(palette), 10);
        swatch.setBounds(0, 0, dp(20), dp(20));
        return swatch;
    }

    private static GradientDrawable gradient(int top, int bottom, int radius) {
        GradientDrawable drawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private static Drawable sizedIcon(View view, int res, int size) {
        Drawable icon = view.getContext().getDrawable(res).mutate();
        icon.setBounds(0, 0, dp(size), dp(size));
        return icon;
    }

    private static void singleLine(TextView view) {
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) {
            view.setFallbackLineSpacing(false);
        }
    }

    private AlertDialog.Builder dialog(int title) {
        return new AlertDialog.Builder(fragmentView.getContext(), getResourceProvider())
                .setTitle(getString(title))
                .twoRowsButtonsWhenNeeded();
    }

    private LinearLayout dialogContent() {
        LinearLayout content = column(fragmentView.getContext());
        content.setLayoutDirection(direction());
        content.setPaddingRelative(dp(20), 0, dp(20), dp(12));
        return content;
    }

    private boolean showMessage(int message) {
        AlertDialog alert = new AlertDialog.Builder(fragmentView.getContext(), getResourceProvider())
                .setMessage(getString(message)).setPositiveButton(getString(R.string.OK), null).create();
        return showDialog(alert) != null && alert.isShowing();
    }

    private Button button(Context context, int label, int text, int fill) {
        Button button = new Button(context);
        styleButton(button, label, text, fill);
        return button;
    }

    private void styleButton(Button button, int label, int text, int fill) {
        button.setStateListAnimator(null);
        button.setText(getString(label));
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setTypeface(AndroidUtilities.bold());
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        ThemeBind.textColor(button, text, getResourceProvider());
        fill(button, fill, 10);
        RowPressFeedback.apply(button, getResourceProvider(), 10);
        button.setPaddingRelative(dp(14), dp(8), dp(14), dp(8));
    }

    private void fill(View view, int key, int radius) {
        ThemeBind.fillBackground(view, Theme.createRoundRectDrawable(dp(radius), getThemedColor(key)),
                ThemeBind.of(key), getResourceProvider());
    }

    private TextView text(Context context, int size, int color) {
        TextView text = new TextView(context);
        text.setTextSize(size);
        text.setGravity(editorGravity(Gravity.START));
        ThemeBind.textColor(text, color, getResourceProvider());
        return text;
    }

    private TextView addText(LinearLayout column, int label, int size, int color, int topMargin) {
        TextView text = text(column.getContext(), size, color);
        text.setText(getString(label));
        add(column, text, topMargin);
        return text;
    }

    private static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static void add(LinearLayout column, View view, int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(topMargin);
        column.addView(view, params);
    }

    private static void markHeading(View view) {
        if (Build.VERSION.SDK_INT >= 28) {
            view.setAccessibilityHeading(true);
        }
    }

    private static class EditorRow extends LinearLayout {
        EditorRow(Context context) { super(context); }
        @Override public int getLayoutDirection() { return direction(); }
    }

    private static int editorGravity(int gravity) {
        return Gravity.getAbsoluteGravity(gravity, direction());
    }

    private static void setEditorPadding(View view, int start, int top, int end, int bottom) {
        view.setPadding(LocaleController.isRTL ? end : start, top, LocaleController.isRTL ? start : end, bottom);
    }

    private static void setEditorMargins(LinearLayout.LayoutParams params, int start, int end) {
        params.leftMargin = LocaleController.isRTL ? end : start;
        params.rightMargin = LocaleController.isRTL ? start : end;
    }

    private static void setEditorStartDrawable(TextView view, Drawable drawable) {
        view.setCompoundDrawables(LocaleController.isRTL ? null : drawable, null,
                LocaleController.isRTL ? drawable : null, null);
    }

    private static int direction() {
        return LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR;
    }

    private static String value(EditTextBoldCursor input) {
        return input.getText().toString();
    }
}
